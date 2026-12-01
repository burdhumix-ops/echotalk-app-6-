package co.znxdnd.echotalk.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import co.znxdnd.echotalk.data.experience.BackgroundRefreshResult
import co.znxdnd.echotalk.data.experience.ExperienceCoordinator
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.utils.ResilienceGuardian

/**
 * Battery-conscious background maintenance worker for experience readiness:
 * - Prunes expired dismissal cooldowns and whitespace-only drafts
 * - Updates local interest readiness timestamp
 * - Flushes bounded offline queue operations when connected and configured
 * Falls back safely when offline or backend-unconfigured.
 */
class BackgroundExperienceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val TAG = "BackgroundExpWorker"
        const val PERIODIC_WORK_NAME = "echotalk_experience_periodic_refresh"
        const val IMMEDIATE_WORK_NAME = "echotalk_experience_immediate_refresh"
        const val MAX_RETRY_ATTEMPTS = 3

        suspend fun runMaintenancePass(context: Context): BackgroundRefreshResult {
            val coordinator = ExperienceCoordinator.getInstance(context)
            val cleanedCooldowns = coordinator.personalizationRepository.pruneExpiredCooldowns()
            val cleanedDrafts = coordinator.draftRecoveryManager.pruneStaleDrafts()
            val interestCount = coordinator.interestGraphRepository.getSelectedInterests().size

            var flushed = 0
            var usedFallback = true
            val queueManager = OfflineQueueManager.getInstance(context)
            if (SupabaseConfig.isConfigured && queueManager.isConnected.value) {
                flushed = queueManager.flushQueue()
                usedFallback = false
            }

            val now = System.currentTimeMillis()
            coordinator.personalizationRepository.recordBackgroundRefresh(
                timestampMillis = now,
                indexedInterestCount = interestCount
            )
            return BackgroundRefreshResult(
                refreshedAtMillis = now,
                cleanedCooldownCount = cleanedCooldowns,
                cleanedDraftCount = cleanedDrafts,
                offlineFlushedCount = flushed,
                indexedInterestCount = interestCount,
                usedFallback = usedFallback
            )
        }
    }

    override suspend fun doWork(): Result {
        if (runAttemptCount >= MAX_RETRY_ATTEMPTS) {
            Log.w(TAG, "Max background refresh attempts reached; stopping cleanly.")
            return Result.failure()
        }
        if (ResilienceGuardian.isSchemaCircuitOpen()) {
            Log.w(TAG, "Schema circuit open; skipping background experience refresh.")
            return Result.success()
        }

        return try {
            val summary = runMaintenancePass(applicationContext)
            Log.d(
                TAG,
                "Background experience pass complete: cooldowns=${summary.cleanedCooldownCount}, " +
                    "drafts=${summary.cleanedDraftCount}, flushed=${summary.offlineFlushedCount}, " +
                    "fallback=${summary.usedFallback}"
            )
            Result.success()
        } catch (e: Exception) {
            ResilienceGuardian.reportNonFatal(TAG, e)
            Log.w(TAG, "Background experience refresh error (attempt=$runAttemptCount): ${e.message}")
            if (runAttemptCount + 1 >= MAX_RETRY_ATTEMPTS) Result.failure() else Result.retry()
        }
    }
}
