package org.positronicbrain.robbie.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one lock around the cache, and the question every late answer must pass inside it: is
 * this still the same pairing, and can the person still see what they could when it was asked?
 */
class CacheFence(private val pairing: () -> Long, private val membership: () -> Long) {
    private val mutex = Mutex()

    /** [version] null for writes that do not depend on a space list. */
    fun holds(started: Long, version: Long? = null): Boolean =
        started == pairing() && (version == null || version == membership())

    suspend fun <T> locked(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun write(started: Long, version: Long? = null, block: suspend () -> Unit) {
        locked { if (holds(started, version)) block() }
    }
}
