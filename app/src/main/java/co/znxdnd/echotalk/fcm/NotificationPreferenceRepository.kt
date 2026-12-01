package co.znxdnd.echotalk.fcm

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import co.znxdnd.echotalk.data.experience.QuietHoursConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists quiet-hours and active-thread notification suppression preferences locally.
 */
class NotificationPreferenceRepository private constructor(context: Context) {

    companion object {
        private const val PREFS_NAME = "echotalk_notification_prefs"
        private const val KEY_QUIET_ENABLED = "quiet_hours_enabled"
        private const val KEY_QUIET_START = "quiet_hours_start_hour"
        private const val KEY_QUIET_END = "quiet_hours_end_hour"
        private const val KEY_ACTIVE_SUPPRESS = "active_conversation_suppression"

        @Volatile
        private var instance: NotificationPreferenceRepository? = null

        fun getInstance(context: Context): NotificationPreferenceRepository {
            return instance ?: synchronized(this) {
                instance ?: NotificationPreferenceRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _quietHours = MutableStateFlow(loadConfig())
    val quietHours: StateFlow<QuietHoursConfig> = _quietHours.asStateFlow()

    private fun loadConfig(): QuietHoursConfig {
        return QuietHoursConfig(
            enabled = prefs.getBoolean(KEY_QUIET_ENABLED, false),
            startHour = prefs.getInt(KEY_QUIET_START, 23).coerceIn(0, 23),
            endHour = prefs.getInt(KEY_QUIET_END, 7).coerceIn(0, 23),
            activeConversationSuppression = prefs.getBoolean(KEY_ACTIVE_SUPPRESS, true)
        )
    }

    fun setQuietHoursEnabled(enabled: Boolean) {
        val updated = _quietHours.value.copy(enabled = enabled)
        _quietHours.value = updated
        prefs.edit { putBoolean(KEY_QUIET_ENABLED, enabled) }
    }

    fun setQuietHoursWindow(startHour: Int, endHour: Int) {
        val safeStart = ((startHour % 24) + 24) % 24
        val safeEnd = ((endHour % 24) + 24) % 24
        val updated = _quietHours.value.copy(startHour = safeStart, endHour = safeEnd)
        _quietHours.value = updated
        prefs.edit {
            putInt(KEY_QUIET_START, safeStart)
            putInt(KEY_QUIET_END, safeEnd)
        }
    }

    fun setActiveConversationSuppression(enabled: Boolean) {
        val updated = _quietHours.value.copy(activeConversationSuppression = enabled)
        _quietHours.value = updated
        prefs.edit { putBoolean(KEY_ACTIVE_SUPPRESS, enabled) }
    }

    fun reloadForTesting() {
        _quietHours.value = loadConfig()
    }
}
