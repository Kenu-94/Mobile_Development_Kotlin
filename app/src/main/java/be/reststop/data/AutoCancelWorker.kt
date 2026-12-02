package be.reststop.data

import android.content.Context
import androidx.work.*
import be.reststop.container
import java.util.concurrent.TimeUnit

class AutoCancelWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val uid = applicationContext.container.auth.currentUser?.uid
            if (uid != null) {
                applicationContext.container.data.checkAndCancelExpiredForCustomer(uid)
                applicationContext.container.data.checkAndCancelExpiredForStore(uid)
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<AutoCancelWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "AutoCancelExpiredReservations",
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
