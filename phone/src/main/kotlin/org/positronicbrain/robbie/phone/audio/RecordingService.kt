package org.positronicbrain.robbie.phone.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import java.io.File
import org.positronicbrain.robbie.core.CapturePhase
import org.positronicbrain.robbie.core.CaptureSession
import org.positronicbrain.robbie.core.CaptureTarget
import org.positronicbrain.robbie.phone.MainActivity
import org.positronicbrain.robbie.phone.R
import org.positronicbrain.robbie.phone.RobbieApp

/**
 * Recording, in a foreground service (spec §2.3, ADR 0010 criterion 2).
 *
 * A service rather than an activity because a voice note outlives the screen. Someone starts
 * talking, puts the phone in a pocket and keeps talking; if the recording lived in the UI it
 * would stop the moment the activity was backgrounded, and the part of the note that mattered
 * would be the part that was lost.
 *
 * From Android 14 a foreground service must declare a type and hold the matching permission or
 * the system kills it, so `foregroundServiceType="microphone"` in the manifest is what makes
 * this work at all rather than a formality.
 *
 * Started by an intent and not bound: binding is asynchronous, so a bound-service design has
 * a window right after launch where the record button does nothing — and the first tap is
 * exactly when someone is most likely to press it. An intent has no such window. The finished
 * recording comes back through the outbox instead of through a return value.
 *
 * The notification is not an annoyance to be minimised. A microphone that is open without
 * saying so is precisely what people are right to distrust.
 */
class RecordingService : Service() {

    private val app get() = applicationContext as RobbieApp

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // First and always: the system gives a few seconds, and disk may take longer.
                startForeground(NOTIFICATION_ID, notification())
                if (!app.capture.begin(Recorder(app), listener) && app.capture.phase == CapturePhase.IDLE) {
                    stopSelf()
                }
            }
        }
        // Not sticky: a recording the system had to kill cannot be resumed, and restarting the
        // service without the microphone would be worse than stopping.
        return START_NOT_STICKY
    }

    private val listener = CaptureSession.Listener {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * OGG/Opus at 24 kbps mono: speech-shaped, roughly 180 KB a minute, and what Whisper is
     * happiest with. AAC would work, but Opus at this bitrate is a third of the size for the
     * same intelligibility — and size is what a phone upload actually pays for.
     */
    private class Recorder(private val context: Context) : CaptureSession.Microphone {
        @Volatile
        private var media: MediaRecorder? = null

        override fun start(file: File): Boolean {
            val next = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            val started = runCatching {
                next.apply {
                    setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    setOutputFormat(MediaRecorder.OutputFormat.OGG)
                    setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                    setAudioChannels(1)
                    setAudioSamplingRate(SAMPLE_RATE)
                    setAudioEncodingBitRate(BIT_RATE)
                    setOutputFile(file.absolutePath)
                    prepare()
                    start()
                }
            }.isSuccess
            if (!started) {
                runCatching { next.release() }
                return false
            }
            media = next
            open = this
            return true
        }

        /** A recorder that never received audio throws here, and its file is not playable. */
        override fun stop(): Boolean {
            val closing = media ?: return false
            media = null
            if (open === this) open = null
            val ok = runCatching { closing.stop() }.isSuccess
            runCatching { closing.release() }
            return ok
        }

        fun amplitude(): Int = runCatching { media?.maxAmplitude ?: 0 }.getOrDefault(0)
    }

    override fun onDestroy() {
        app.capture.release(listener)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.recording_channel),
                // Low: it must be visible and must not interrupt. Someone recording a thought
                // does not need a sound telling them they are recording a thought.
                NotificationManager.IMPORTANCE_LOW,
            ),
        )

        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.recording_title))
            .setContentText(getString(R.string.recording_body))
            .setSmallIcon(android.R.drawable.presence_audio_online)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    companion object {
        /**
         * The open microphone, for the level reader alone. Cleared when it closes.
         */
        @Volatile
        private var open: Recorder? = null

        const val MEDIA_TYPE = "audio/ogg"

        private const val ACTION_START = "org.positronicbrain.robbie.START_RECORDING"
        private const val CHANNEL_ID = "robbie.recording"
        private const val NOTIFICATION_ID = 1
        private const val SAMPLE_RATE = 16_000
        private const val BIT_RATE = 24_000

        /**
         * The live level, for whoever is drawing it.
         *
         * Read on demand rather than pushed: `getMaxAmplitude` returns the peak since the last
         * call and resets it, so exactly one reader, the screen's animation loop, may ask.
         */
        fun currentAmplitude(): Int = open?.amplitude() ?: 0

        /**
         * What a press of any record control on this phone does: [CaptureSession.tap] decides.
         * [newTake] is only asked when this is a start, and may refuse.
         */
        fun toggle(
            context: Context,
            title: String? = null,
            diarize: Boolean = false,
            newTake: () -> Pair<File, CaptureTarget>?,
        ) {
            val app = context.applicationContext as RobbieApp
            app.capture.tap(title, diarize) {
                val (file, to) = newTake() ?: return@tap
                if (!app.capture.request(file, to, MEDIA_TYPE, System.currentTimeMillis())) return@tap
                runCatching {
                    context.startForegroundService(
                        Intent(context, RecordingService::class.java).setAction(ACTION_START),
                    )
                }.onFailure { app.capture.cancel() }
            }
        }
    }
}
