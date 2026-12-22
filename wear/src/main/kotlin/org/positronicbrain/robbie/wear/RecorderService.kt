package org.positronicbrain.robbie.wear

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.net.Uri
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.positronicbrain.robbie.wearlink.WatchLink

/**
 * Recording on the wrist, in a foreground service of type `microphone` so it survives the
 * screen turning off (Android 14 kills an untyped one).
 *
 * Same container and codec as the phone's recorder — OGG/Opus, 16 kHz mono, 24 kbps — so the
 * server pipeline accepts the file unchanged. On stop the file is committed to the transfer
 * queue from here, not from the UI, so a note is never lost because the activity was gone.
 */
class RecorderService : Service() {

    private var recorder: MediaRecorder? = null
    private var output: File? = null
    private var noteId: String? = null
    private var startedAt: Long = 0
    private var ownerTag: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> begin()
            ACTION_STOP -> {
                end()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        // Always satisfy startForegroundService(), even when a second quick action arrives
        // while already recording: then this is a no-op beyond refreshing the notification.
        startForeground(
            NOTIFICATION_ID,
            notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        if (recorder != null) return

        val queue = (application as WearApp).queue
        val (id, target) = queue.newRecording()

        val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        val started = runCatching {
            media.apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.OGG)
                setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                setAudioChannels(1)
                setAudioSamplingRate(SAMPLE_RATE)
                setAudioEncodingBitRate(BIT_RATE)
                setOutputFile(target.absolutePath)
                prepare()
                start()
            }
        }.isSuccess

        if (!started) {
            runCatching { media.release() }
            target.delete()
            stopForeground(STOP_FOREGROUND_REMOVE)
            state.value = State()
            RobbieTileService.requestRefresh(this)
            stopSelf()
            return
        }

        recorder = media
        output = target
        noteId = id
        ownerTag = null
        readOwnerTag(id)
        startedAt = SystemClock.elapsedRealtime()
        state.value = State(recording = true, startedAtElapsed = startedAt)
        RobbieTileService.requestRefresh(this)
    }

    /**
     * Whose pairing this is being recorded under, as far as the watch has heard. Read from the
     * Data Layer's local copy; if it has not answered by the stop, the phone asks the person.
     */
    private fun readOwnerTag(forNote: String) {
        val items = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WatchLink.PATH_OWNER_TAG).build()
        Wearable.getDataClient(this).getDataItems(items).addOnSuccessListener { found ->
            val values = found.map { DataMapItem.fromDataItem(it).dataMap.getString(WatchLink.KEY_OWNER_TAG) }
            found.release()
            if (noteId == forNote) ownerTag = WatchLink.ownerTagFrom(values)
        }
    }

    private fun end() {
        val media = recorder ?: return
        val file = output
        val id = noteId
        val durationMs = SystemClock.elapsedRealtime() - startedAt

        val ok = runCatching { media.stop() }.isSuccess
        runCatching { media.release() }
        recorder = null
        output = null
        noteId = null
        state.value = State()
        RobbieTileService.requestRefresh(this)
        stopForeground(STOP_FOREGROUND_REMOVE)

        val app = application as WearApp
        if (ok && file != null && id != null) {
            app.queue.commit(id, file, durationMs, MEDIA_TYPE, ownerTag = ownerTag)
        } else {
            file?.delete()
        }
        app.refreshPending()
        SendWorker.enqueue(this)
    }

    override fun onDestroy() {
        end()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.recording_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 2,
            Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stop), getString(R.string.recording_stop), stop,
        ).build()
        return Notification.Builder(this, CHANNEL_ID)
            .addAction(stopAction)
            .setContentTitle(getString(R.string.recording_title))
            .setContentText(getString(R.string.recording_body))
            .setSmallIcon(android.R.drawable.presence_audio_online)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    data class State(val recording: Boolean = false, val startedAtElapsed: Long = 0)

    companion object {
        /** Must match what the phone recorder declares, so uploads are identical. */
        const val MEDIA_TYPE = "audio/ogg"

        private const val ACTION_START = "org.positronicbrain.robbie.wear.START"
        private const val ACTION_STOP = "org.positronicbrain.robbie.wear.STOP"
        private const val CHANNEL_ID = "robbie.recording"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 16_000
        private const val BIT_RATE = 24_000

        private val state = MutableStateFlow(State())
        val recordingState: StateFlow<State> = state.asStateFlow()

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, RecorderService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, RecorderService::class.java).setAction(ACTION_STOP))
        }
    }
}
