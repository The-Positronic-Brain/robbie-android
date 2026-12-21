package org.positronicbrain.robbie.wear

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import org.positronicbrain.robbie.wearlink.flushQueue

/**
 * Offers queued recordings to the phone. No network constraint: the Data Layer goes over
 * Bluetooth, not the internet, and the watch may have no network of its own. Retried with
 * backoff while anything is left, so a phone that is out of range simply gets the notes later.
 * Run on completion of a recording and on every app start.
 */
class SendWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as WearApp
        val left = flushQueue(app.queue, WearTransport(applicationContext))
        app.refreshPending()
        return if (left > 0) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "robbie.watch-send"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SendWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build()
            // KEEP: a drain in flight already picks up everything queued by the time it looks.
            WorkManager.getInstance(context)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
