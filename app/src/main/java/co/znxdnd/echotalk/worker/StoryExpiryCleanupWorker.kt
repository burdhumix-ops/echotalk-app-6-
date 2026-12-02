package co.znxdnd.echotalk.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import co.znxdnd.echotalk.data.repository.StoriesRepository
import java.util.concurrent.TimeUnit

/**
 * Runs 3-step Story cleanup (revoke Drive permission -> delete Drive file -> delete Supabase stories row)
 * around a story's 24h expiry timestamp on the poster's device.
 */
class StoryExpiryCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val repo = StoriesRepository.getInstance(applicationContext)
        repo.sweepExpiredStories()
        return if (repo.pendingCleanupCount.value > 0) Result.retry() else Result.success()
    }

    companion object {
        fun scheduleCleanupAt(context: Context, storyId: String, expiresAtMillis: Long) {
            val delayMs = (expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(1_000L)
            val request = OneTimeWorkRequestBuilder<StoryExpiryCleanupWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    "story_expiry_cleanup_$storyId",
                    ExistingWorkPolicy.REPLACE,
                    request
                )
        }
    }
}
