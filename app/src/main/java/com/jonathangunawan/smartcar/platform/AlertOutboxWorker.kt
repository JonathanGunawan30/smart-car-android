package com.jonathangunawan.smartcar.platform

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jonathangunawan.smartcar.SmartCarApplication
import com.jonathangunawan.smartcar.data.repository.FlushOutcome
import java.util.concurrent.TimeUnit

/**
 * Worker background Jetpack WorkManager untuk mengirim ulang antrean error WhatsApp
 * secara otomatis saat koneksi internet tersedia meski aplikasi sempat ditutup.
 * Penjadwalan dilakukan manual lewat setInitialDelay agar jeda maksimal mentok di 60 detik
 * dan terus retry tanpa batas.
 */
class AlertOutboxWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SmartCarApplication ?: return Result.failure()
        val coordinator = app.container.alertDeliveryCoordinator
        val outcome = coordinator.flushPending(
            ignoreBackoffWindow = true,
            scheduleWorkerOnRetry = false
        )
        if (outcome == FlushOutcome.NEEDS_RETRY) {
            val nextDelayMs = coordinator.computeNextDelayMs()
            scheduleFlush(applicationContext, delayMs = nextDelayMs)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "smart_car_alert_outbox_flush"

        fun scheduleFlush(
            context: Context,
            delayMs: Long = 0L
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val builder = OneTimeWorkRequestBuilder<AlertOutboxWorker>()
                .setConstraints(constraints)
            if (delayMs > 0L) {
                builder.setInitialDelay(delayMs.coerceAtMost(60_000L), TimeUnit.MILLISECONDS)
            }

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, builder.build())
        }
    }
}
