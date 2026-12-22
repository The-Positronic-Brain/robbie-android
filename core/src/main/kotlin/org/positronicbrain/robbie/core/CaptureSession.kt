package org.positronicbrain.robbie.core

import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CapturePhase { IDLE, STARTING, RECORDING, CLOSING }

/** [startedAt] is on the session's monotonic clock, 0 until the microphone is open. */
data class CaptureState(
    val phase: CapturePhase = CapturePhase.IDLE,
    val spaceId: String? = null,
    val startedAt: Long = 0,
    /** The mission this take is for, when it was started from one. */
    val missionId: String? = null,
)

/**
 * The order of events around one microphone, and what a tap means while they happen.
 *
 * The owner is on disk before the microphone opens. Closing goes: "stopping" marker, recorder
 * stop, sidecar, row, event. Every method is called on the single thread [scope] runs on; disk
 * work runs on [io] and recorder shutdown, which can take seconds, on [shutdown].
 */
class CaptureSession(
    private val recordings: FinishedRecordings,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** One thread of its own. */
    private val shutdown: CoroutineDispatcher,
    /** Monotonic milliseconds, for the duration. */
    private val elapsed: () -> Long,
    private val onFiled: (File) -> Unit,
) {
    interface Microphone {
        /** False when it could not start. */
        fun start(file: File): Boolean

        /** Called on the shutdown thread. False when the file it leaves is not usable. */
        fun stop(): Boolean
    }

    /** Whoever keeps the process in the foreground while a take is open. */
    fun interface Listener {
        fun onIdle()
    }

    private class Take(
        val file: File,
        val to: CaptureTarget,
        val mediaType: String,
        val startedAtEpochMs: Long,
    ) {
        lateinit var microphone: Microphone
        var listener: Listener? = null
        var stopping = false
    }

    private var take: Take? = null
    private val _state = MutableStateFlow(CaptureState())
    val state: StateFlow<CaptureState> = _state.asStateFlow()
    val phase: CapturePhase get() = _state.value.phase

    /**
     * The one decision behind every record control: start when idle, stop when starting or
     * recording, nothing while the last file is closing. [start] is expected to call [request].
     */
    fun tap(title: String? = null, diarize: Boolean = false, start: () -> Unit) {
        when (phase) {
            // Said before the first word is kept, so that any way of stopping has it.
            CapturePhase.IDLE -> {
                start()
                describe(title, diarize)
            }
            CapturePhase.STARTING, CapturePhase.RECORDING -> {
                describe(title, diarize)
                stop()
            }
            CapturePhase.CLOSING -> Unit
        }
    }

    /**
     * Claim the microphone at once, so that the next tap already sees it taken. False unless
     * idle. [begin] follows as soon as the process may record.
     */
    fun request(file: File, to: CaptureTarget, mediaType: String, startedAtEpochMs: Long): Boolean {
        if (take != null) return false
        take = Take(file, to, mediaType, startedAtEpochMs)
        recordings.open(file)
        _state.value = CaptureState(CapturePhase.STARTING, to.spaceId, missionId = to.missionId)
        return true
    }

    /** False when nothing was waiting to begin. */
    fun begin(microphone: Microphone, listener: Listener): Boolean {
        val next = take?.takeIf { it.listener == null } ?: return false
        next.microphone = microphone
        next.listener = listener
        scope.launch {
            val owned = !next.stopping && runCatching {
                withContext(io) { recordings.begin(next.file, next.to, next.mediaType, next.startedAtEpochMs) }
            }.isSuccess
            if (owned && !next.stopping && microphone.start(next.file)) {
                _state.value = CaptureState(CapturePhase.RECORDING, next.to.spaceId, elapsed(), next.to.missionId)
            } else {
                withContext(io) { recordings.abandon(next.file) }
                done(next)
            }
        }
        return true
    }

    /** The claim could not be followed by a [begin]. */
    fun cancel() {
        take?.takeIf { it.listener == null }?.let(::done)
    }

    fun describe(title: String?, diarize: Boolean) {
        take?.takeIf { !it.stopping }?.let { recordings.describe(it.file, title, diarize) }
    }

    fun stop() {
        val current = take?.takeIf { !it.stopping } ?: return
        current.stopping = true
        val open = _state.value
        _state.value = CaptureState(CapturePhase.CLOSING)
        // Still starting: [begin] sees this and gives up.
        if (open.phase == CapturePhase.RECORDING) close(current, elapsed() - open.startedAt)
    }

    /** [listener] is going away: stop what it was keeping alive, and only that. */
    fun release(listener: Listener) {
        if (take?.listener === listener) stop()
    }

    private fun close(closing: Take, durationMs: Long) {
        scope.launch {
            // A failed marker must not leave the microphone open.
            runCatching { withContext(io) { recordings.stopping(closing.file) } }
            val usable = withContext(shutdown) { runCatching { closing.microphone.stop() }.getOrDefault(false) }
            // A failure here leaves the sidecar for recovery, and must not leave the session stuck.
            val filed = runCatching {
                withContext(io) {
                    if (usable && closing.file.length() > 0L) {
                        recordings.finish(closing.file, durationMs)
                        recordings.file(closing.file)
                    } else {
                        recordings.abandon(closing.file)
                        false
                    }
                }
            }.getOrDefault(false)
            done(closing)
            if (filed) onFiled(closing.file)
        }
    }

    private fun done(finished: Take) {
        take = null
        _state.value = CaptureState()
        finished.listener?.onIdle()
    }
}
