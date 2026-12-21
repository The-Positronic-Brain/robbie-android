package org.positronicbrain.robbie.wear

import android.app.Application
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.positronicbrain.robbie.wearlink.WatchQueue

/**
 * Holds the transfer queue. The watch has no database, no credential and no network client:
 * a recording is a file in this directory until the phone acknowledges it (ADR 0017).
 */
class WearApp : Application() {

    val queue: WatchQueue by lazy { WatchQueue(File(filesDir, "outgoing")) }

    private val pending = MutableStateFlow(0)

    /** How many recordings are waiting to reach the phone. */
    val pendingCount: StateFlow<Int> = pending.asStateFlow()

    fun refreshPending() {
        pending.value = queue.count()
        RobbieTileService.requestRefresh(this)
    }

    override fun onCreate() {
        super.onCreate()
        // A crash mid-recording leaves debris; nothing is recording at process start.
        queue.sweep()
        refreshPending()
        SendWorker.enqueue(this)
    }
}
