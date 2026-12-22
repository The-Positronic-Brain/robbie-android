package org.positronicbrain.robbie.core

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Blocking writes taken off the calling thread and kept in order. [write] returns at once;
 * [durable] returns once everything written before it is on disk, which is what a caller awaits
 * when something else must not happen first.
 */
class DurableWriter(
    private val thread: ExecutorService = Executors.newSingleThreadExecutor(),
    private val commit: (String) -> Unit,
) {
    fun write(value: String) {
        thread.execute { commit(value) }
    }

    suspend fun durable() {
        withContext(Dispatchers.IO) { thread.submit {}.get() }
    }
}
