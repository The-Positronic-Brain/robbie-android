package org.positronicbrain.robbie.phone.watch

import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.positronicbrain.robbie.phone.RobbieApp
import org.positronicbrain.robbie.phone.sync.UploadWorker
import org.positronicbrain.robbie.wearlink.WatchFrame
import org.positronicbrain.robbie.wearlink.WatchInbox
import org.positronicbrain.robbie.wearlink.WatchLink

/**
 * Receives a voice note from the watch (ADR 0017) and acknowledges it.
 *
 * Callbacks of a [WearableListenerService] run on a worker thread and the service stays alive
 * until they return, so the transfer is done synchronously rather than handed to a coroutine
 * the system could kill the moment this method returns.
 *
 * The acknowledgement is sent only once the audio is stored and verified (or recognised as
 * something already received). Anything else — a bad header, a short read, a digest mismatch —
 * gets no ack, and the watch keeps the file and offers it again.
 */
class WatchReceiverService : WearableListenerService() {

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != WatchLink.PATH_NOTE) return
        val app = applicationContext as RobbieApp
        val channels = Wearable.getChannelClient(this)

        try {
            runBlocking {
                val header = channels.getInputStream(channel).await().use { input ->
                    val header = WatchFrame.readHeader(input) ?: return@use null
                    val result = app.watchInbox.receive(header, input) { id ->
                        runBlocking { app.watchHandoff.isKnown(id) }
                    }
                    header.takeIf { result is WatchInbox.Result.Stored || result is WatchInbox.Result.Duplicate }
                }

                if (header != null) {
                    // Durable on this phone from here on; the watch may delete its copy.
                    Wearable.getMessageClient(this@WatchReceiverService)
                        .sendMessage(channel.nodeId, WatchLink.PATH_ACK, WatchLink.ackPayload(header.id))
                        .await()
                    // Adopt now if possible; whatever cannot be adopted yet waits in the inbox.
                    runCatching { app.watchHandoff.adopt() }
                    app.watchArrivals.value += 1
                    UploadWorker.enqueue(this@WatchReceiverService)
                }
            }
        } catch (error: Exception) {
            // No ack: the watch keeps the note and tries again.
        } finally {
            runCatching { runBlocking { channels.close(channel).await() } }
        }
    }
}
