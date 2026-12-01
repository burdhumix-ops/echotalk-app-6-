package co.znxdnd.echotalk.companion.behaviour

import android.content.Context
import androidx.core.content.edit
import co.znxdnd.echotalk.companion.engine.ActivityState
import co.znxdnd.echotalk.companion.engine.EmotionEvent
import co.znxdnd.echotalk.companion.engine.MoodState
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer

data class BehaviourContextSnapshot(
    val currentActivity: ActivityState = ActivityState.IDLE,
    val recentActivities: List<ActivityState> = emptyList(),
    val moodState: MoodState = MoodState(),
    val recentEmotionEvents: List<EmotionEvent> = emptyList(),
    val currentAttentionTargetId: String? = null,
    val anchorNormalizedX: Float = 0.88f,
    val anchorNormalizedY: Float = 0.78f,
    val activeScreenId: String = "discover",
    val cooldownsMs: Map<String, Long> = emptyMap(),
    val personalityProfile: PersonalityProfile = PersonalityProfile()
)

/**
 * Lightweight local behaviour context maintaining seamless continuity across screen navigation
 * and app background/foreground lifecycle transitions.
 * Throttles disk writes to lifecycle pauses/meaningful transitions and never writes per-frame
 * physics data or syncs mood/behaviour state to Supabase.
 */
class BehaviourContext private constructor(context: Context?) {
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var lastPersistMs: Long = 0L

    var snapshot: BehaviourContextSnapshot = loadFromPrefs()
        private set

    fun updateRuntimeState(
        activity: ActivityState? = null,
        recentActivities: List<ActivityState>? = null,
        moodState: MoodState? = null,
        recentEmotionEvents: List<EmotionEvent>? = null,
        attentionTargetId: String? = null,
        anchorX: Float? = null,
        anchorY: Float? = null,
        activeScreenId: String? = null,
        cooldownsMs: Map<String, Long>? = null,
        personalityProfile: PersonalityProfile? = null
    ) {
        snapshot = snapshot.copy(
            currentActivity = activity ?: snapshot.currentActivity,
            recentActivities = recentActivities ?: snapshot.recentActivities,
            moodState = moodState ?: snapshot.moodState,
            recentEmotionEvents = recentEmotionEvents ?: snapshot.recentEmotionEvents,
            currentAttentionTargetId = attentionTargetId ?: snapshot.currentAttentionTargetId,
            anchorNormalizedX = KinematicsSanitizer.clampNormalizedAnchorX(anchorX ?: snapshot.anchorNormalizedX),
            anchorNormalizedY = KinematicsSanitizer.clampNormalizedAnchorY(anchorY ?: snapshot.anchorNormalizedY),
            activeScreenId = activeScreenId ?: snapshot.activeScreenId,
            cooldownsMs = cooldownsMs ?: snapshot.cooldownsMs,
            personalityProfile = personalityProfile ?: snapshot.personalityProfile
        )
    }

    fun persistIfNeeded(force: Boolean = false, nowMs: Long = System.currentTimeMillis()) {
        val store = prefs ?: return
        if (!force && nowMs - lastPersistMs < MIN_PERSIST_INTERVAL_MS) return
        lastPersistMs = nowMs
        store.edit {
            putString(KEY_ACTIVITY, snapshot.currentActivity.name)
            putFloat(KEY_MOOD_VALENCE, snapshot.moodState.valence)
            putFloat(KEY_MOOD_AROUSAL, snapshot.moodState.arousal)
            putFloat(KEY_MOOD_CURIOSITY, snapshot.moodState.curiosityBoost)
            putFloat(KEY_MOOD_CONTENTMENT, snapshot.moodState.contentment)
            putFloat(KEY_MOOD_SLEEPINESS, snapshot.moodState.sleepinessLevel)
            putFloat(KEY_ANCHOR_X, snapshot.anchorNormalizedX)
            putFloat(KEY_ANCHOR_Y, snapshot.anchorNormalizedY)
            putString(KEY_SCREEN, snapshot.activeScreenId)
            putFloat(KEY_TRAIT_CURIOSITY, snapshot.personalityProfile.curiosity)
            putFloat(KEY_TRAIT_PLAYFULNESS, snapshot.personalityProfile.playfulness)
            putFloat(KEY_TRAIT_CALMNESS, snapshot.personalityProfile.calmness)
            putFloat(KEY_TRAIT_ACTIVITY, snapshot.personalityProfile.activityLevel)
        }
    }

    private fun loadFromPrefs(): BehaviourContextSnapshot {
        val store = prefs ?: return BehaviourContextSnapshot()
        return try {
            val actName = store.getString(KEY_ACTIVITY, ActivityState.IDLE.name)
            val activity = ActivityState.entries.find { it.name == actName } ?: ActivityState.IDLE
            val mood = MoodState(
                valence = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_MOOD_VALENCE, 0.25f), 0.25f, -1f, 1f),
                arousal = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_MOOD_AROUSAL, 0.35f), 0.35f, 0f, 1f),
                curiosityBoost = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_MOOD_CURIOSITY, 0.20f), 0.20f, 0f, 1f),
                contentment = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_MOOD_CONTENTMENT, 0.40f), 0.40f, 0f, 1f),
                sleepinessLevel = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_MOOD_SLEEPINESS, 0.10f), 0.10f, 0f, 1f)
            )
            val profile = PersonalityProfile(
                curiosity = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_TRAIT_CURIOSITY, 0.85f), 0.85f, 0f, 1f),
                playfulness = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_TRAIT_PLAYFULNESS, 0.78f), 0.78f, 0f, 1f),
                calmness = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_TRAIT_CALMNESS, 0.65f), 0.65f, 0f, 1f),
                activityLevel = KinematicsSanitizer.sanitizeFloat(store.getFloat(KEY_TRAIT_ACTIVITY, 0.72f), 0.72f, 0f, 1f)
            )
            BehaviourContextSnapshot(
                currentActivity = activity,
                moodState = mood,
                anchorNormalizedX = KinematicsSanitizer.clampNormalizedAnchorX(store.getFloat(KEY_ANCHOR_X, 0.88f)),
                anchorNormalizedY = KinematicsSanitizer.clampNormalizedAnchorY(store.getFloat(KEY_ANCHOR_Y, 0.78f)),
                activeScreenId = store.getString(KEY_SCREEN, "discover") ?: "discover",
                personalityProfile = profile
            )
        } catch (_: Exception) {
            BehaviourContextSnapshot()
        }
    }

    companion object {
        private const val PREFS_NAME = "echotalk_companion_behaviour_context"
        private const val MIN_PERSIST_INTERVAL_MS = 6_000L
        private const val KEY_ACTIVITY = "ctx_activity"
        private const val KEY_MOOD_VALENCE = "ctx_mood_valence"
        private const val KEY_MOOD_AROUSAL = "ctx_mood_arousal"
        private const val KEY_MOOD_CURIOSITY = "ctx_mood_curiosity"
        private const val KEY_MOOD_CONTENTMENT = "ctx_mood_contentment"
        private const val KEY_MOOD_SLEEPINESS = "ctx_mood_sleepiness"
        private const val KEY_ANCHOR_X = "ctx_anchor_x"
        private const val KEY_ANCHOR_Y = "ctx_anchor_y"
        private const val KEY_SCREEN = "ctx_screen"
        private const val KEY_TRAIT_CURIOSITY = "ctx_trait_curiosity"
        private const val KEY_TRAIT_PLAYFULNESS = "ctx_trait_playfulness"
        private const val KEY_TRAIT_CALMNESS = "ctx_trait_calmness"
        private const val KEY_TRAIT_ACTIVITY = "ctx_trait_activity"

        fun create(context: Context? = null): BehaviourContext = BehaviourContext(context)
    }
}
