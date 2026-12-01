package co.znxdnd.echotalk.data.experience

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local persistent storage for user-saved moments and personal experience highlights.
 */
class SavedExperiencesRepository private constructor(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "echotalk_saved_moments_prefs"
        private const val KEY_MOMENTS = "saved_moments_json"
        private const val MAX_SAVED_MOMENTS = 40

        @Volatile
        private var instance: SavedExperiencesRepository? = null

        fun getInstance(context: Context): SavedExperiencesRepository {
            return instance ?: synchronized(this) {
                instance ?: SavedExperiencesRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _moments = MutableStateFlow(loadMoments())
    val moments: StateFlow<List<SavedMoment>> = _moments.asStateFlow()

    private fun loadMoments(): List<SavedMoment> {
        val raw = prefs.getString(KEY_MOMENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<SavedMoment>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val title = obj.optString("title", "")
                val snippet = obj.optString("snippet", "")
                if (id.isNotBlank() && (title.isNotBlank() || snippet.isNotBlank())) {
                    list.add(
                        SavedMoment(
                            id = id,
                            title = title,
                            snippet = snippet,
                            sourceLabel = obj.optString("sourceLabel", "Saved Moment"),
                            category = obj.optString("category", "Highlight"),
                            savedAtMillis = obj.optLong("savedAtMillis", 0L),
                            targetRoomId = obj.optString("targetRoomId", "").takeIf { it.isNotBlank() },
                            targetUserId = obj.optString("targetUserId", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(list: List<SavedMoment>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("title", m.title)
                    put("snippet", m.snippet)
                    put("sourceLabel", m.sourceLabel)
                    put("category", m.category)
                    put("savedAtMillis", m.savedAtMillis)
                    put("targetRoomId", m.targetRoomId ?: "")
                    put("targetUserId", m.targetUserId ?: "")
                }
            )
        }
        prefs.edit { putString(KEY_MOMENTS, arr.toString()) }
    }

    fun saveMoment(moment: SavedMoment): List<SavedMoment> {
        val deduped = _moments.value.filterNot {
            it.id == moment.id ||
                (it.snippet == moment.snippet && it.sourceLabel == moment.sourceLabel && moment.snippet.isNotBlank())
        }
        val updated = (listOf(moment) + deduped).take(MAX_SAVED_MOMENTS)
        _moments.value = updated
        persist(updated)
        return updated
    }

    fun removeMoment(momentId: String): List<SavedMoment> {
        val updated = _moments.value.filterNot { it.id == momentId }
        _moments.value = updated
        persist(updated)
        return updated
    }

    fun clearAllMoments() {
        _moments.value = emptyList()
        prefs.edit { remove(KEY_MOMENTS) }
    }

    fun reloadForTesting() {
        _moments.value = loadMoments()
    }
}
