package co.znxdnd.echotalk.worker

import android.content.Context
import co.znxdnd.echotalk.data.experience.BackgroundRefreshResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Coordinates safe background scheduling without duplicate work or foreground UI jank.
 */
object BackgroundTaskCoordinator {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun initializeBackgroundSchedules(context: Context) {
        runCatching { SyncWorker.schedulePeriodicSync(context) }
        runCatching { ExperienceRefreshScheduler.schedulePeriodicRefresh(context) }
    }

    fun requestExperienceRefresh(context: Context) {
        runCatching { ExperienceRefreshScheduler.enqueueImmediateRefresh(context) }
    }

    fun runLocalCleanupNow(
        context: Context,
        onComplete: ((BackgroundRefreshResult) -> Unit)? = null
    ) {
        scope.launch {
            val result = BackgroundExperienceWorker.runMaintenancePass(context.applicationContext)
            onComplete?.invoke(result)
        }
    }
}
