package org.positronicbrain.robbie.wear

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.positronicbrain.robbie.wearlink.NoteTransport
import org.positronicbrain.robbie.wearlink.SendOutcome
import org.positronicbrain.robbie.wearlink.WatchFrame
import org.positronicbrain.robbie.wearlink.WatchLink
import org.positronicbrain.robbie.wearlink.WatchQueue

/**
 * The Wearable Data Layer side of the hand-over: find the phone, stream the note over a
 * channel, and wait for the phone's acknowledgement (see [WatchLink] for the protocol).
 */
class WearTransport(context: Context) : NoteTransport {

    private val capabilities = Wearable.getCapabilityClient(context)
    private val channels = Wearable.getChannelClient(context)
    private val messages = Wearable.getMessageClient(context)

    override suspend fun send(entry: WatchQueue.Entry): SendOutcome {
        val node = findPhone() ?: return SendOutcome.NO_PHONE

        val ack = CompletableDeferred<Unit>()
        val listener = MessageClient.OnMessageReceivedListener { event ->
            if (event.path == WatchLink.PATH_ACK && WatchLink.ackedId(event.data) == entry.header.id) {
                ack.complete(Unit)
            }
        }
        // Registered before the channel opens: the phone may ack the moment it has the bytes.
        messages.addListener(listener).await()

        return try {
            val channel = channels.openChannel(node.id, WatchLink.PATH_NOTE).await()
            try {
                val out = channels.getOutputStream(channel).await()
                withContext(Dispatchers.IO) {
                    out.use { WatchFrame.write(it, entry.header, entry.audio) }
                }
                withTimeout(ACK_TIMEOUT_MS) { ack.await() }
                SendOutcome.ACKED
            } finally {
                runCatching { channels.close(channel).await() }
            }
        } catch (error: TimeoutCancellationException) {
            SendOutcome.FAILED
        } catch (error: IOException) {
            SendOutcome.FAILED
        } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            SendOutcome.FAILED
        } finally {
            runCatching { messages.removeListener(listener).await() }
        }
    }

    /** A connected phone advertising the receiver capability; the nearby one if several. */
    private suspend fun findPhone(): Node? = try {
        val info = capabilities
            .getCapability(WatchLink.CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .await()
        info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
    } catch (error: Exception) {
        if (error is kotlinx.coroutines.CancellationException) throw error
        null
    }

    private companion object {
        const val ACK_TIMEOUT_MS = 30_000L
    }
}
