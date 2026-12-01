package co.znxdnd.echotalk.data.experience

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local storage bridge complementing PersonalizationManager for suggestion cooldowns,
 * experience refresh timestamps, and saved personalization metadata.
 * Respects PersonalizationManager.personalizationEnabled and clearPersonalizationData().
 */
class PersonalizationRepository private constructor(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "echotalk_experience_prefs"
        private const val KEY_DISMISSED_COOLDOWNS = "dismissed_cooldowns_json"
        private const val KEY_LAST_BACKGROUND_REFRESH = "last_background_refresh_ms"
        private const val KEY_INDEXED_INTEREST_COUNT = "indexed_interest_count"
        const val DEFAULT_DISMISS_COOLDOWN_MS = 24L * 60L * 60L * 1000L

        @Volatile
        private var instance: PersonalizationRepository? = null

        fun getInstance(context: Context): PersonalizationRepository {
            return instance ?: synchronized(this) {
                instance ?: PersonalizationRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val personalizationManager: PersonalizationManager = PersonalizationManager.getInstance(context)

    val personalizationConfig: StateFlow<PersonalizationConfig> = personalizationManager.config

    private val _cooldowns = MutableStateFlow(loadCooldowns())
    val cooldowns: StateFlow<Map<String, Long>> = _cooldowns.asStateFlow()

    private val _lastRefreshAtMillis = MutableStateFlow(prefs.getLong(KEY_LAST_BACKGROUND_REFRESH, 0L))
    val lastRefreshAtMillis: StateFlow<Long> = _lastRefreshAtMillis.asStateFlow()

    private fun loadCooldowns(): Map<String, Long> {
        val raw = prefs.getString(KEY_DISMISSED_COOLDOWNS, null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val now = System.currentTimeMillis()
            val map = LinkedHashMap<String, Long>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("id", "")
                val until = obj.optLong("until", 0L)
                if (key.isNotBlank() && until > now) {
                    map[key] = until
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun persistCooldowns(map: Map<String, Long>) {
        val arr = JSONArray()
        map.forEach { (id, until) ->
            arr.put(
                JSONObject().apply {
                    put("id", id)
                    put("until", until)
                }
            )
        }
        prefs.edit { putString(KEY_DISMISSED_COOLDOWNS, arr.toString()) }
    }

    fun dismissSuggestion(
        suggestionKey: String,
        ttlMillis: Long = DEFAULT_DISMISS_COOLDOWN_MS,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!personalizationManager.config.value.personalizationEnabled || suggestionKey.isBlank()) return
        val updated = _cooldowns.value.toMutableMap()
        updated[suggestionKey] = nowMillis + ttlMillis.coerceAtLeast(60_000L)
        _cooldowns.value = updated
        persistCooldowns(updated)
    }

    fun clearSuggestionDismissal(suggestionKey: String) {
        val updated = _cooldowns.value.toMutableMap()
        if (updated.remove(suggestionKey) != null) {
            _cooldowns.value = updated
            persistCooldowns(updated)
        }
    }

    fun pruneExpiredCooldowns(nowMillis: Long = System.currentTimeMillis()): Int {
        val current = _cooldowns.value
        val active = current.filterValues { it > nowMillis }
        val removed = current.size - active.size
        if (removed > 0) {
            _cooldowns.value = active
            persistCooldowns(active)
        }
        return removed
    }

    fun recordBackgroundRefresh(timestampMillis: Long, indexedInterestCount: Int) {
        _lastRefreshAtMillis.value = timestampMillis
        prefs.edit {
            putLong(KEY_LAST_BACKGROUND_REFRESH, timestampMillis)
            putInt(KEY_INDEXED_INTEREST_COUNT, indexedInterestCount)
        }
    }

    fun clearAllPersonalizationSignals() {
        _cooldowns.value = emptyMap()
        _lastRefreshAtMillis.value = 0L
        prefs.edit {
            remove(KEY_DISMISSED_COOLDOWNS)
            remove(KEY_LAST_BACKGROUND_REFRESH)
            remove(KEY_INDEXED_INTEREST_COUNT)
        }
        personalizationManager.clearPersonalizationData()
    }

    fun reloadForTesting() {
        _cooldowns.value = loadCooldowns()
        _lastRefreshAtMillis.value = prefs.getLong(KEY_LAST_BACKGROUND_REFRESH, 0L)
    }
}
