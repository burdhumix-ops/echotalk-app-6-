package co.znxdnd.echotalk.companion.behaviour

import android.content.Context
import androidx.core.content.edit
import co.znxdnd.echotalk.companion.awareness.EnvironmentSnapshot
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import kotlin.math.hypot
import kotlin.random.Random

enum class PlayActivity {
    CALM_IDLE,
    SIT_AND_SWING_LEGS,
    LOOK_AROUND_CURIOUS,
    STRETCH_AFTER_IDLE,
    PULL_BOTTOM_BAR,
    APPROACH_INTERACTIVE_SURFACE,
    PEEK_OVER_EDGE,
    REST_ON_PLATFORM,
    WATCH_USER_UI,
    SAFE_TAP_ELEMENT,
    CLIMB_NEARBY_SURFACE
}

data class PersonalityProfile(
    val traitName: String = "Curious Companion",
    val playfulness: Float = 0.78f,
    val curiosity: Float = 0.85f,
    val shyness: Float = 0.25f,
    val energy: Float = 0.72f,
    val calmness: Float = 0.65f,
    val activityLevel: Float = 0.72f,
    val explorationPreference: Float = 0.80f,
    val socialResponsiveness: Float = 0.78f,
    val preferredBehaviours: List<PlayActivity> = listOf(
        PlayActivity.SIT_AND_SWING_LEGS,
        PlayActivity.PULL_BOTTOM_BAR,
        PlayActivity.LOOK_AROUND_CURIOUS,
        PlayActivity.PEEK_OVER_EDGE
    )
)

/**
 * Lightweight local persistent continuity state tracking recent interactions, emotions,
 * preferred idle activities, cooldowns, attention focus, and active physical play.
 * Kept 100% local on device (never synced to Supabase).
 */
class CharacterPersonalityState private constructor(
    context: Context? = null,
    val profile: PersonalityProfile = PersonalityProfile()
) {
    private val lock = Any()
    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val activityHistory = ArrayDeque<PlayActivity>(12)
    private val recentTargetElementIds = ArrayDeque<String>(10)
    private val activityCooldownUntilMs = linkedMapOf<PlayActivity, Long>()

    @Volatile
    var currentEmotion: EmotionCategory = EmotionCategory.CALMNESS
        private set
    @Volatile
    var currentAttentionTargetId: String? = null
        private set
    @Volatile
    var currentActivity: PlayActivity = PlayActivity.CALM_IDLE
        private set
    @Volatile
    var totalPlayInteractions: Int = 0
        private set
    @Volatile
    var favoriteActivity: PlayActivity = PlayActivity.SIT_AND_SWING_LEGS
        private set

    init {
        loadFromPrefs()
    }

    private fun loadFromPrefs() {
        prefs ?: return
        try {
            val savedEmotion = prefs.getString(KEY_EMOTION, EmotionCategory.CALMNESS.name)
            currentEmotion = EmotionCategory.entries.find { it.name == savedEmotion } ?: EmotionCategory.CALMNESS
            val savedFav = prefs.getString(KEY_FAVORITE_ACTIVITY, PlayActivity.SIT_AND_SWING_LEGS.name)
            favoriteActivity = PlayActivity.entries.find { it.name == savedFav } ?: PlayActivity.SIT_AND_SWING_LEGS
            totalPlayInteractions = prefs.getInt(KEY_PLAY_COUNT, 0)
        } catch (_: Exception) {
        }
    }

    fun recordActivity(
        activity: PlayActivity,
        cooldownMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        targetElementId: String? = null
    ) {
        synchronized(lock) {
            currentActivity = activity
            if (activityHistory.size >= 10) {
                activityHistory.removeFirst()
            }
            activityHistory.addLast(activity)
            if (targetElementId != null) {
                if (recentTargetElementIds.size >= 10) {
                    recentTargetElementIds.removeFirst()
                }
                recentTargetElementIds.addLast(targetElementId)
            }
            if (cooldownMs > 0L) {
                activityCooldownUntilMs[activity] = nowMs + cooldownMs
            }
            val it = activityCooldownUntilMs.entries.iterator()
            while (it.hasNext()) {
                if (nowMs >= it.next().value) it.remove()
            }
            if (activity != PlayActivity.CALM_IDLE) {
                totalPlayInteractions++
                favoriteActivity = activityHistory
                    .filter { it != PlayActivity.CALM_IDLE }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key ?: favoriteActivity
            }
        }
        prefs?.edit {
            putString(KEY_FAVORITE_ACTIVITY, favoriteActivity.name)
            putInt(KEY_PLAY_COUNT, totalPlayInteractions)
        }
    }

    fun updateEmotionAndAttention(emotion: EmotionCategory, attentionId: String?) {
        synchronized(lock) {
            currentEmotion = emotion
            currentAttentionTargetId = attentionId
        }
        prefs?.edit {
            putString(KEY_EMOTION, emotion.name)
        }
    }

    fun recentCount(activity: PlayActivity): Int = synchronized(lock) {
        activityHistory.count { it == activity }
    }

    fun recentTargetCount(elementId: String?): Int = synchronized(lock) {
        if (elementId == null) 0 else recentTargetElementIds.count { it == elementId }
    }

    fun lastActivity(): PlayActivity? = synchronized(lock) {
        activityHistory.lastOrNull()
    }

    fun recentActivitiesSnapshot(): List<PlayActivity> = synchronized(lock) {
        activityHistory.toList()
    }

    fun isOnCooldown(activity: PlayActivity, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val until = activityCooldownUntilMs[activity] ?: return@synchronized false
        if (nowMs >= until) {
            activityCooldownUntilMs.remove(activity)
            return@synchronized false
        }
        true
    }

    fun resetSessionActivity() {
        synchronized(lock) {
            currentActivity = PlayActivity.CALM_IDLE
            currentAttentionTargetId = null
        }
    }

    companion object {
        private const val PREFS_NAME = "echotalk_companion_personality"
        private const val KEY_EMOTION = "personality_emotion"
        private const val KEY_FAVORITE_ACTIVITY = "personality_fav_activity"
        private const val KEY_PLAY_COUNT = "personality_play_count"

        fun create(context: Context? = null): CharacterPersonalityState = CharacterPersonalityState(context)
    }
}

data class CuriosityCandidate(
    val activity: PlayActivity,
    val score: Float,
    val targetElement: InteractiveElementData? = null
)

/**
 * Evaluates environmental layout, nearby interactive UI, and personality tendencies
 * to score contextually relevant curiosity candidates.
 */
class CuriosityEvaluator {
    fun evaluateCandidates(
        characterX: Float,
        characterY: Float,
        snapshot: EnvironmentSnapshot,
        personality: PersonalityProfile,
        idleElapsedSec: Float,
        isGrounded: Boolean
    ): List<CuriosityCandidate> {
        val list = mutableListOf<CuriosityCandidate>()

        // Always allow organic look around & calm rest
        list += CuriosityCandidate(PlayActivity.LOOK_AROUND_CURIOUS, 0.55f + personality.curiosity * 0.4f)

        if (isGrounded) {
            list += CuriosityCandidate(PlayActivity.SIT_AND_SWING_LEGS, 0.62f + personality.calmness * 0.35f)
            if (idleElapsedSec >= 7.5f) {
                list += CuriosityCandidate(PlayActivity.STRETCH_AFTER_IDLE, 0.92f + personality.energy * 0.2f)
            }
        }

        if (snapshot.sitSpots.isNotEmpty() && isGrounded) {
            list += CuriosityCandidate(PlayActivity.REST_ON_PLATFORM, 0.50f + personality.calmness * 0.4f)
        }

        if (snapshot.suggestedAttentionTarget?.reason == "user_tap_near") {
            list += CuriosityCandidate(PlayActivity.WATCH_USER_UI, 1.35f)
        }

        // Evaluate all eligible interactive elements (BottomBar, profile cards, DM boxes, bubbles) rather than fixing on the first
        snapshot.nearbyInteractives
            .filter { el ->
                el.isSafeForAutonomousPlay &&
                    KinematicsSanitizer.isValidRect(el.bounds, minSizePx = 2f) &&
                    (el.isExpandable || el.isPullable)
            }
            .take(5)
            .forEach { el ->
                val dist = hypot(el.bounds.center.x - characterX, el.bounds.center.y - characterY)
                val proximityBoost = (1f - (dist / 420f)).coerceIn(0.25f, 1f)
                list += CuriosityCandidate(
                    PlayActivity.PULL_BOTTOM_BAR,
                    (0.72f + personality.playfulness * 0.65f) * proximityBoost,
                    el
                )
            }

        snapshot.nearbyInteractives
            .filter { el ->
                el.isSafeForAutonomousPlay &&
                    KinematicsSanitizer.isValidRect(el.bounds, minSizePx = 2f) &&
                    (el.isInteractive || el.anchors.any { it.role == AnchorRole.PEEK_CORNER })
            }
            .take(6)
            .forEach { el ->
                list += CuriosityCandidate(
                    PlayActivity.PEEK_OVER_EDGE,
                    0.48f + personality.curiosity * 0.55f - personality.shyness * 0.1f,
                    el
                )
                if (el.onSafeTap != null) {
                    list += CuriosityCandidate(
                        PlayActivity.SAFE_TAP_ELEMENT,
                        0.52f + personality.playfulness * 0.45f,
                        el
                    )
                }
                list += CuriosityCandidate(
                    PlayActivity.APPROACH_INTERACTIVE_SURFACE,
                    0.44f + personality.curiosity * 0.38f,
                    el
                )
            }

        if (snapshot.climbableNearby != null && personality.energy > 0.45f) {
            list += CuriosityCandidate(PlayActivity.CLIMB_NEARBY_SURFACE, 0.45f + personality.energy * 0.45f)
        }

        return list
    }
}

/**
 * Weighted probabilistic selector applying repetition penalties, back-to-back activity blocks,
 * per-target novelty decay, and per-activity cooldowns so autonomous companion play continuously explores fresh choices.
 */
class InteractionSelector(
    private val random: Random = Random.Default
) {
    private val lock = Any()

    fun selectNext(
        candidates: List<CuriosityCandidate>,
        personalityState: CharacterPersonalityState,
        nowMs: Long = System.currentTimeMillis()
    ): CuriosityCandidate? = synchronized(lock) {
        val nonRepeatPool = candidates.filter {
            !personalityState.isOnCooldown(it.activity, nowMs) &&
                it.activity != personalityState.lastActivity()
        }
        val eligible = nonRepeatPool.ifEmpty {
            candidates.filter { !personalityState.isOnCooldown(it.activity, nowMs) }
        }
        if (eligible.isEmpty()) return@synchronized null

        val weighted = eligible.map { candidate ->
            val recentReps = personalityState.recentCount(candidate.activity)
            val repetitionPenalty = 1f / (1f + recentReps * 1.35f)
            val targetReps = personalityState.recentTargetCount(candidate.targetElement?.elementId)
            val targetNovelty = if (candidate.targetElement != null) 1f / (1f + targetReps * 1.25f) else 1.0f
            val favBonus = if (candidate.activity in personalityState.profile.preferredBehaviours) 1.18f else 1.0f
            val finalWeight = (candidate.score * repetitionPenalty * targetNovelty * favBonus).coerceAtLeast(0.02f)
            candidate to finalWeight
        }

        val totalWeight = weighted.sumOf { it.second.toDouble() }.toFloat()
        if (!totalWeight.isFinite() || totalWeight <= 0f) return@synchronized eligible.first()
        var roll = random.nextFloat() * totalWeight
        for ((candidate, w) in weighted) {
            roll -= w
            if (roll <= 0f) return@synchronized candidate
        }
        weighted.last().first
    }
}

/**
 * Schedules serene pauses between autonomous playful actions so the character stays
 * calming and unobtrusive during normal app use.
 */
class IdleBehaviourScheduler(
    private val minIntervalSec: Float = 4.2f,
    private val maxIntervalSec: Float = 8.8f,
    private val random: Random = Random.Default
) {
    private var countdownSec: Float = 3.5f
    var idleElapsedSec: Float = 0f
        private set

    fun step(dtSec: Float, isCalmAndGrounded: Boolean): Boolean {
        if (!isCalmAndGrounded) {
            idleElapsedSec = 0f
            return false
        }
        idleElapsedSec += dtSec
        countdownSec -= dtSec
        if (countdownSec <= 0f) {
            countdownSec = minIntervalSec + random.nextFloat() * (maxIntervalSec - minIntervalSec)
            return true
        }
        return false
    }

    fun resetDelay(delaySec: Float = 5.0f) {
        countdownSec = delaySec.coerceAtLeast(1.0f)
        idleElapsedSec = 0f
    }
}

data class PlayDirective(
    val activity: PlayActivity = PlayActivity.CALM_IDLE,
    val emotionToExpress: EmotionCategory? = null,
    val moveDirectionX: Float = 0f,
    val legSwingPhaseBoost: Float = 0f,
    val stretchFactor: Float = 0f,
    val peekLeanDeg: Float = 0f,
    val targetElementId: String? = null
)

/**
 * Orchestrates context-aware playful behaviours connecting environmental awareness,
 * personality continuity, emotion reactions, and physical UI interactions.
 */
class PlayBehaviourController(
    val personalityState: CharacterPersonalityState = CharacterPersonalityState.create(),
    private val evaluator: CuriosityEvaluator = CuriosityEvaluator(),
    private val selector: InteractionSelector = InteractionSelector(),
    private val scheduler: IdleBehaviourScheduler = IdleBehaviourScheduler()
) {
    var activeDirective: PlayDirective = PlayDirective()
        private set
    private var activityRemainingSec: Float = 0f

    fun step(
        dtSec: Float,
        characterX: Float,
        characterY: Float,
        isGrounded: Boolean,
        snapshot: EnvironmentSnapshot,
        uiInteractionController: UIInteractionController,
        priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
        nowMs: Long = System.currentTimeMillis()
    ): PlayDirective {
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)

        // Yield immediately if the user is interacting with the UI
        if (!priorityManager.isAutonomousInteractionAllowed(nowMs = nowMs)) {
            if (activeDirective.activity != PlayActivity.WATCH_USER_UI && activeDirective.activity != PlayActivity.CALM_IDLE) {
                activeDirective = PlayDirective(
                    activity = PlayActivity.WATCH_USER_UI,
                    emotionToExpress = EmotionCategory.INTEREST
                )
                activityRemainingSec = 1.4f
                scheduler.resetDelay(4.5f)
            }
            return activeDirective
        }

        if (activityRemainingSec > 0f) {
            activityRemainingSec = (activityRemainingSec - safeDt).coerceAtLeast(0f)
            if (activityRemainingSec == 0f) {
                activeDirective = PlayDirective(activity = PlayActivity.CALM_IDLE)
                personalityState.recordActivity(PlayActivity.CALM_IDLE, 0L, nowMs)
            }
            return activeDirective
        }

        val shouldTriggerNewBehaviour = scheduler.step(safeDt, isCalmAndGrounded = isGrounded)
        if (!shouldTriggerNewBehaviour) return activeDirective

        val candidates = evaluator.evaluateCandidates(
            characterX = characterX,
            characterY = characterY,
            snapshot = snapshot,
            personality = personalityState.profile,
            idleElapsedSec = scheduler.idleElapsedSec,
            isGrounded = isGrounded
        )
        val picked = selector.selectNext(candidates, personalityState, nowMs) ?: return activeDirective

        val targetEl = picked.targetElement
        when (picked.activity) {
            PlayActivity.PULL_BOTTOM_BAR -> {
                val id = targetEl?.elementId ?: return activeDirective
                val pullDir = if (targetEl.bounds.center.x >= characterX) 1f else -1f
                val started = uiInteractionController.startPullInteraction(
                    elementId = id,
                    preferredAnchorRole = AnchorRole.PULL_HANDLE,
                    pullDirectionX = pullDir,
                    durationSec = 1.4f,
                    interactiveRegistry = interactiveRegistry,
                    nowMs = nowMs
                )
                if (!started) return activeDirective
                activeDirective = PlayDirective(
                    activity = PlayActivity.PULL_BOTTOM_BAR,
                    emotionToExpress = EmotionCategory.MISCHIEF,
                    targetElementId = id
                )
                activityRemainingSec = 2.4f
                personalityState.recordActivity(PlayActivity.PULL_BOTTOM_BAR, 14_000L, nowMs, targetElementId = id)
            }
            PlayActivity.SIT_AND_SWING_LEGS -> {
                activeDirective = PlayDirective(
                    activity = PlayActivity.SIT_AND_SWING_LEGS,
                    emotionToExpress = EmotionCategory.CONTENTMENT,
                    legSwingPhaseBoost = 1.0f
                )
                activityRemainingSec = 4.0f
                personalityState.recordActivity(PlayActivity.SIT_AND_SWING_LEGS, 9_500L, nowMs)
            }
            PlayActivity.STRETCH_AFTER_IDLE -> {
                activeDirective = PlayDirective(
                    activity = PlayActivity.STRETCH_AFTER_IDLE,
                    emotionToExpress = EmotionCategory.SLEEPINESS,
                    stretchFactor = 1.0f
                )
                activityRemainingSec = 2.0f
                personalityState.recordActivity(PlayActivity.STRETCH_AFTER_IDLE, 16_000L, nowMs)
            }
            PlayActivity.PEEK_OVER_EDGE -> {
                val lean = if (targetEl != null && targetEl.bounds.center.x >= characterX) 14f else -14f
                activeDirective = PlayDirective(
                    activity = PlayActivity.PEEK_OVER_EDGE,
                    emotionToExpress = EmotionCategory.CURIOSITY,
                    peekLeanDeg = lean,
                    targetElementId = targetEl?.elementId
                )
                activityRemainingSec = 2.6f
                personalityState.recordActivity(PlayActivity.PEEK_OVER_EDGE, 11_000L, nowMs, targetElementId = targetEl?.elementId)
            }
            PlayActivity.APPROACH_INTERACTIVE_SURFACE -> {
                val dir = if (targetEl != null) {
                    val dx = targetEl.bounds.center.x - characterX
                    when {
                        dx > 24f -> 0.7f
                        dx < -24f -> -0.7f
                        else -> 0f
                    }
                } else 0f
                activeDirective = PlayDirective(
                    activity = PlayActivity.APPROACH_INTERACTIVE_SURFACE,
                    emotionToExpress = EmotionCategory.INTEREST,
                    moveDirectionX = dir,
                    targetElementId = targetEl?.elementId
                )
                activityRemainingSec = 1.8f
                personalityState.recordActivity(PlayActivity.APPROACH_INTERACTIVE_SURFACE, 10_000L, nowMs, targetElementId = targetEl?.elementId)
            }
            PlayActivity.SAFE_TAP_ELEMENT -> {
                val id = targetEl?.elementId
                if (id != null) {
                    uiInteractionController.startPullInteraction(
                        elementId = id,
                        preferredAnchorRole = AnchorRole.TAP_TARGET,
                        pullDirectionX = if (targetEl.bounds.center.x >= characterX) 1f else -1f,
                        durationSec = 0.7f,
                        interactiveRegistry = interactiveRegistry,
                        nowMs = nowMs
                    )
                }
                activeDirective = PlayDirective(
                    activity = PlayActivity.SAFE_TAP_ELEMENT,
                    emotionToExpress = EmotionCategory.PLAYFULNESS,
                    targetElementId = id
                )
                activityRemainingSec = 1.6f
                personalityState.recordActivity(PlayActivity.SAFE_TAP_ELEMENT, 13_000L, nowMs, targetElementId = id)
            }
            PlayActivity.WATCH_USER_UI -> {
                activeDirective = PlayDirective(
                    activity = PlayActivity.WATCH_USER_UI,
                    emotionToExpress = EmotionCategory.INTEREST
                )
                activityRemainingSec = 2.0f
                personalityState.recordActivity(PlayActivity.WATCH_USER_UI, 5_000L, nowMs)
            }
            else -> {
                activeDirective = PlayDirective(
                    activity = picked.activity,
                    emotionToExpress = EmotionCategory.CURIOSITY
                )
                activityRemainingSec = 2.4f
                personalityState.recordActivity(picked.activity, 7_500L, nowMs)
            }
        }
        return activeDirective
    }
}

enum class PersonalityTrait {
    CURIOSITY,
    PLAYFULNESS,
    CALMNESS,
    ACTIVITY_LEVEL,
    EXPLORATION_PREFERENCE,
    SOCIAL_RESPONSIVENESS
}

data class BehaviourPreference(
    val preferredExplorationWeight: Float = 1.0f,
    val preferredRestWeight: Float = 1.0f,
    val preferredPlayWeight: Float = 1.0f,
    val preferredUiInteractionWeight: Float = 1.0f,
    val preferredObjectPlayWeight: Float = 1.0f,
    val preferredWatchUserWeight: Float = 1.0f,
    val idleFrequencyMultiplier: Float = 1.0f
)

class PersonalityInfluenceController {
    fun computePreference(profile: PersonalityProfile): BehaviourPreference {
        val calmBias = profile.calmness.coerceIn(0f, 1f)
        val curBias = profile.curiosity.coerceIn(0f, 1f)
        val playBias = profile.playfulness.coerceIn(0f, 1f)
        val actBias = profile.activityLevel.coerceIn(0f, 1f)
        val expBias = profile.explorationPreference.coerceIn(0f, 1f)
        val socBias = profile.socialResponsiveness.coerceIn(0f, 1f)

        return BehaviourPreference(
            preferredExplorationWeight = 0.45f + curBias * 0.75f + expBias * 0.65f,
            preferredRestWeight = 0.40f + calmBias * 1.15f + (1f - actBias) * 0.45f,
            preferredPlayWeight = 0.40f + playBias * 0.90f + actBias * 0.40f,
            preferredUiInteractionWeight = 0.35f + curBias * 0.60f + playBias * 0.55f,
            preferredObjectPlayWeight = 0.40f + playBias * 0.85f + actBias * 0.35f,
            preferredWatchUserWeight = 0.45f + socBias * 0.85f,
            idleFrequencyMultiplier = (0.65f + (1f - actBias) * 0.7f).coerceIn(0.6f, 1.5f)
        )
    }

    fun expressivenessScale(profile: PersonalityProfile): Float {
        return (0.75f + profile.playfulness * 0.25f + profile.socialResponsiveness * 0.15f - profile.shyness * 0.15f)
            .coerceIn(0.6f, 1.25f)
    }
}

/**
 * Provides configurable companion personality traits influencing routine weights,
 * emotion intensity, exploration cadence, and social responsiveness without overriding physics or user input.
 */
class PersonalityEngine(
    initialProfile: PersonalityProfile = PersonalityProfile(),
    private val influenceController: PersonalityInfluenceController = PersonalityInfluenceController()
) {
    var profile: PersonalityProfile = initialProfile
        private set

    var preference: BehaviourPreference = influenceController.computePreference(initialProfile)
        private set

    fun updateProfile(updated: PersonalityProfile) {
        profile = updated
        preference = influenceController.computePreference(updated)
    }

    fun setTrait(trait: PersonalityTrait, value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        val next = when (trait) {
            PersonalityTrait.CURIOSITY -> profile.copy(curiosity = clamped)
            PersonalityTrait.PLAYFULNESS -> profile.copy(playfulness = clamped)
            PersonalityTrait.CALMNESS -> profile.copy(calmness = clamped)
            PersonalityTrait.ACTIVITY_LEVEL -> profile.copy(activityLevel = clamped, energy = clamped)
            PersonalityTrait.EXPLORATION_PREFERENCE -> profile.copy(explorationPreference = clamped)
            PersonalityTrait.SOCIAL_RESPONSIVENESS -> profile.copy(socialResponsiveness = clamped)
        }
        updateProfile(next)
    }

    fun expressivenessMultiplier(): Float = influenceController.expressivenessScale(profile)
}

data class PersonalityConfiguration(
    val baselineProfile: PersonalityProfile = PersonalityProfile(),
    val adaptationRate: Float = 0.035f
)

/**
 * Unified personality subsystem exposing behavioural, emotional, exploration,
 * and facial expressiveness weights modulated gently by long-term experience.
 */
class PersonalitySystem(
    val config: PersonalityConfiguration = PersonalityConfiguration(),
    val engine: PersonalityEngine = PersonalityEngine(config.baselineProfile)
) {
    val profile: PersonalityProfile get() = engine.profile
    val preference: BehaviourPreference get() = engine.preference

    fun setTrait(trait: PersonalityTrait, value: Float) = engine.setTrait(trait, value)

    fun explorationBias(): Float = preference.preferredExplorationWeight
    fun restBias(): Float = preference.preferredRestWeight
    fun playBias(): Float = preference.preferredPlayWeight
    fun socialBias(): Float = preference.preferredWatchUserWeight
    fun expressiveness(): Float = engine.expressivenessMultiplier()

    fun nudgeFromOutcome(isPositiveSocial: Boolean, isExplorationSuccess: Boolean) {
        val r = config.adaptationRate.coerceIn(0.005f, 0.1f)
        val p = engine.profile
        val next = p.copy(
            curiosity = (p.curiosity + if (isExplorationSuccess) r else -r * 0.4f).coerceIn(0.15f, 0.98f),
            socialResponsiveness = (p.socialResponsiveness + if (isPositiveSocial) r else 0f).coerceIn(0.15f, 0.98f)
        )
        engine.updateProfile(next)
    }
}

