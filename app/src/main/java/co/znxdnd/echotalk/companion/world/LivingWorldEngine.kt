package co.znxdnd.echotalk.companion.world

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.EnvironmentSnapshot
import co.znxdnd.echotalk.companion.awareness.EnvironmentalAdaptationController
import co.znxdnd.echotalk.companion.awareness.SurfaceAwareness
import co.znxdnd.echotalk.companion.awareness.TouchReactionOutput
import co.znxdnd.echotalk.companion.behaviour.BehaviourPreference
import co.znxdnd.echotalk.companion.behaviour.PersonalityEngine
import co.znxdnd.echotalk.companion.engine.ActivityState
import co.znxdnd.echotalk.companion.engine.ActivityTransition
import co.znxdnd.echotalk.companion.engine.BehaviourInterruptHandler
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionEvent
import co.znxdnd.echotalk.companion.engine.MoodState
import co.znxdnd.echotalk.companion.engine.isCompatibleWithPhysics
import co.znxdnd.echotalk.companion.interaction.ContactState
import co.znxdnd.echotalk.companion.interaction.InteractionDiscoveryEngine
import co.znxdnd.echotalk.companion.interaction.InteractionOpportunity
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.OpportunityKind
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.ObjectRegistry
import co.znxdnd.echotalk.companion.physics.PhysicalObject
import co.znxdnd.echotalk.companion.physics.PhysicalObjectSystem
import co.znxdnd.echotalk.companion.physics.ScrollAdaptationController
import co.znxdnd.echotalk.companion.physics.ScrollDecisionResult
import co.znxdnd.echotalk.companion.physics.ScrollPhysicsMath
import co.znxdnd.echotalk.companion.physics.ScrollReactionAction
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.random.Random

data class LivingWorldState(
    val currentActivity: ActivityState = ActivityState.IDLE,
    val worldTimeSec: Float = 0f,
    val energyLevel: Float = 0.85f,          // 0 (sleepy) .. 1 (fresh)
    val activeDurationSec: Float = 0f,
    val inactiveDurationSec: Float = 0f,
    val activeTargetPoint: Offset? = null,
    val activeTargetId: String? = null,
    val activeOpportunityKind: OpportunityKind? = null,
    val activeObjectId: String? = null,
    val moveDirectionX: Float = 0f,
    val moveDirectionY: Float = 0f,
    val legSwingBoost: Float = 0f,
    val stretchFactor: Float = 0f,
    val peekLeanDeg: Float = 0f,
    val suggestedEmotion: EmotionCategory? = null,
    val attentionTarget: AttentionTarget? = null,
    val activeMovementStyle: MovementStyle = MovementStyle.WALK,
    val desiredYawDeg: Float = 0f,
    val scrollReaction: ScrollReactionAction = ScrollReactionAction.KEEP_RIDING
)

data class RoutineProfile(
    val preferredActivities: List<ActivityState> = listOf(
        ActivityState.EXPLORING,
        ActivityState.SITTING,
        ActivityState.PLAYING_OBJECT,
        ActivityState.INTERACTING_UI,
        ActivityState.RESTING
    ),
    val minActivityDurationSec: Float = 1.8f,
    val maxActivityDurationSec: Float = 4.6f,
    val napEnergyThreshold: Float = 0.22f,
    val restEnergyThreshold: Float = 0.38f,
    val stretchAfterInactivitySec: Float = 7.0f
)

data class EnvironmentContext(
    val characterX: Float,
    val characterY: Float,
    val viewportWidth: Float,
    val viewportHeight: Float,
    val isGrounded: Boolean,
    val climbingState: ClimbingState,
    val currentSupport: SurfaceData?,
    val snapshot: EnvironmentSnapshot,
    val surfaceAwareness: SurfaceAwareness,
    val opportunities: List<InteractionOpportunity>,
    val nearbyObjects: List<PhysicalObject>,
    val touchReaction: TouchReactionOutput,
    val moodState: MoodState,
    val personalityPreference: BehaviourPreference,
    val userHasPriority: Boolean,
    val staminaRatio: Float = 1.0f
)

/**
 * Prevents repetitive routine sequences by tracking recent activity history, per-activity
 * cooldowns, and computing repetition penalty multipliers.
 */
class ActivityScheduler(
    private val maxHistorySize: Int = 10
) {
    private val lock = Any()
    private val recentHistory = ArrayDeque<ActivityState>(maxHistorySize + 1)
    private val cooldownUntilMs = linkedMapOf<ActivityState, Long>()

    fun recordStarted(activity: ActivityState, cooldownMs: Long, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (recentHistory.size >= maxHistorySize) recentHistory.removeFirst()
            recentHistory.addLast(activity)
            if (cooldownMs > 0L) {
                cooldownUntilMs[activity] = nowMs + cooldownMs
            }
            val it = cooldownUntilMs.entries.iterator()
            while (it.hasNext()) {
                if (nowMs >= it.next().value) it.remove()
            }
        }
    }

    fun isCoolingDown(activity: ActivityState, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val until = cooldownUntilMs[activity] ?: return@synchronized false
        if (nowMs >= until) {
            cooldownUntilMs.remove(activity)
            return@synchronized false
        }
        true
    }

    fun repetitionPenalty(activity: ActivityState): Float = synchronized(lock) {
        val recentCount = recentHistory.count { it == activity }
        val consecutive = if (recentHistory.lastOrNull() == activity) 1.6f else 1f
        (1f / (1f + recentCount * 1.4f)) / consecutive
    }

    fun recentSnapshot(): List<ActivityState> = synchronized(lock) {
        recentHistory.toList()
    }
}

data class ScheduledActivityChoice(
    val activity: ActivityState,
    val durationSec: Float,
    val opportunity: InteractionOpportunity? = null,
    val targetPoint: Offset? = null,
    val targetObject: PhysicalObject? = null,
    val movementStyle: MovementStyle? = null
)

/**
 * Opportunity-driven, personality-weighted selector balancing curiosity, rest, exploration,
 * UI interactions, and object play without fixed timetables or target fixation.
 */
class ActivitySelector(
    private val random: Random = Random.Default,
    val uniqueDecision: UniqueDecisionEngine = UniqueDecisionEngine(random)
) {
    fun selectNext(
        context: EnvironmentContext,
        routineProfile: RoutineProfile,
        scheduler: ActivityScheduler,
        energyLevel: Float,
        inactiveSec: Float,
        nowMs: Long = System.currentTimeMillis()
    ): ScheduledActivityChoice {
        val pref = context.personalityPreference
        val list = mutableListOf<Pair<ScheduledActivityChoice, Float>>()
        val safeVpW = KinematicsSanitizer.sanitizeFloat(context.viewportWidth, 420f, 120f, 5000f)
        val safeVpH = KinematicsSanitizer.sanitizeFloat(context.viewportHeight, 860f, 120f, 5000f)
        val safeCharX = KinematicsSanitizer.sanitizeFloat(context.characterX, safeVpW * 0.5f, 0f, safeVpW)
        val safeCharY = KinematicsSanitizer.sanitizeFloat(context.characterY, safeVpH * 0.7f, 0f, safeVpH)

        val durMin = routineProfile.minActivityDurationSec
        val durSpan = (routineProfile.maxActivityDurationSec - durMin).coerceAtLeast(0.5f)
        fun pickDur(scale: Float = 1f) = (durMin + random.nextFloat() * durSpan) * scale

        fun add(choice: ScheduledActivityChoice, rawWeight: Float) {
            if (!choice.activity.isCompatibleWithPhysics(context.isGrounded, context.climbingState)) return
            if (scheduler.isCoolingDown(choice.activity, nowMs)) return
            val prefBoost = if (choice.activity in routineProfile.preferredActivities) 1.15f else 1.0f
            val noveltyMult = uniqueDecision.scoreActivityNovelty(choice.activity)
            val targetId = choice.opportunity?.targetId ?: choice.targetObject?.id
            val targetNovelty = uniqueDecision.scoreTargetNovelty(targetId, choice.targetPoint, safeVpW, safeVpH, nowMs)
            val weight = (rawWeight * scheduler.repetitionPenalty(choice.activity) * noveltyMult * targetNovelty * prefBoost)
                .coerceAtLeast(0.01f)
            list += choice to weight
        }

        // Tiredness / rest / short nap cycle
        if (context.isGrounded && energyLevel <= routineProfile.napEnergyThreshold) {
            add(ScheduledActivityChoice(ActivityState.SLEEPING, pickDur(1.35f)), 1.95f * pref.preferredRestWeight)
        } else if (context.isGrounded && energyLevel <= routineProfile.restEnergyThreshold) {
            add(ScheduledActivityChoice(ActivityState.RESTING, pickDur(1.1f)), 1.45f * pref.preferredRestWeight)
        }

        if (context.isGrounded && inactiveSec >= routineProfile.stretchAfterInactivitySec) {
            add(ScheduledActivityChoice(ActivityState.STRETCHING, 1.9f, movementStyle = MovementStyle.STRETCH), 1.55f)
        }

        if (context.isGrounded) {
            add(ScheduledActivityChoice(ActivityState.IDLE, pickDur(0.95f)), 0.78f * pref.preferredRestWeight)
            if (context.surfaceAwareness.sitSpots.isNotEmpty() || context.currentSupport != null) {
                add(ScheduledActivityChoice(ActivityState.SITTING, pickDur(1.2f)), 0.92f * pref.preferredRestWeight)
            }
        }

        // Diverse UI interaction opportunities (BottomBar, profile cards, DM boxes, text bubbles)
        val uiInteractOpps = context.opportunities.filter { opp ->
            (opp.kind == OpportunityKind.PULL_BOTTOM_BAR ||
                opp.kind == OpportunityKind.GRAB_UI_EDGE ||
                opp.kind == OpportunityKind.SAFE_UI_NUDGE ||
                opp.kind == OpportunityKind.PEEK_UI_CORNER) &&
                !uniqueDecision.isTargetBlocked(opp.targetId, nowMs)
        }
        val pickedUiOpp = uniqueDecision.pickWeightedDiverse(
            uiInteractOpps.map { opp ->
                opp to (opp.baseScore * uniqueDecision.scoreTargetNovelty(opp.targetId, opp.targetPoint, safeVpW, safeVpH, nowMs))
            }
        )
        if (pickedUiOpp != null && context.isGrounded) {
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.INTERACTING_UI,
                    durationSec = pickDur(0.95f),
                    opportunity = pickedUiOpp,
                    targetPoint = pickedUiOpp.targetPoint
                ),
                1.28f * pref.preferredUiInteractionWeight
            )
        }

        // Diverse UI platforms to stand on / walk across (excluding current support when alternatives exist)
        val standOnOpps = context.opportunities.filter { opp ->
            opp.kind == OpportunityKind.STAND_ON_ELEMENT &&
                opp.targetId != context.currentSupport?.id &&
                !uniqueDecision.isTargetBlocked(opp.targetId, nowMs)
        }.ifEmpty {
            context.opportunities.filter { it.kind == OpportunityKind.STAND_ON_ELEMENT && !uniqueDecision.isTargetBlocked(it.targetId, nowMs) }
        }
        val pickedStandOpp = uniqueDecision.pickWeightedDiverse(
            standOnOpps.map { opp ->
                opp to (opp.baseScore * uniqueDecision.scoreTargetNovelty(opp.targetId, opp.targetPoint, safeVpW, safeVpH, nowMs))
            }
        )
        if (pickedStandOpp != null && context.isGrounded) {
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.MOVING_TO_LOCATION,
                    durationSec = pickDur(0.9f),
                    opportunity = pickedStandOpp,
                    targetPoint = pickedStandOpp.targetPoint
                ),
                1.08f * pref.preferredExplorationWeight
            )
        }

        // Diverse interactive physical objects
        val objOpps = context.opportunities.filter { opp ->
            opp.kind == OpportunityKind.PLAY_PHYSICAL_OBJECT &&
                !uniqueDecision.isTargetBlocked(opp.targetId, nowMs)
        }
        val pickedObjOpp = uniqueDecision.pickWeightedDiverse(
            objOpps.map { opp ->
                opp to (opp.baseScore * uniqueDecision.scoreTargetNovelty(opp.targetId, opp.targetPoint, safeVpW, safeVpH, nowMs))
            }
        )
        val fallbackObj = if (pickedObjOpp == null) {
            uniqueDecision.pickWeightedDiverse(
                context.nearbyObjects.map { obj ->
                    obj to uniqueDecision.scoreTargetNovelty("obj_${obj.id}", Offset(obj.x, obj.y), safeVpW, safeVpH, nowMs)
                }
            )
        } else null
        val nearObj = pickedObjOpp?.physicalObject ?: fallbackObj
        if (nearObj != null && context.isGrounded) {
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.PLAYING_OBJECT,
                    durationSec = pickDur(1.0f),
                    opportunity = pickedObjOpp,
                    targetPoint = Offset(nearObj.x, nearObj.y),
                    targetObject = nearObj
                ),
                1.18f * pref.preferredObjectPlayWeight
            )
        }

        // Diverse climbable edges above current position
        val climbCandidates = context.surfaceAwareness.climbableEdges.filter { surf ->
            surf.bounds.top < safeCharY - 10f && !uniqueDecision.isTargetBlocked(surf.id, nowMs)
        }
        val climbSurf = uniqueDecision.pickWeightedDiverse(
            climbCandidates.map { surf ->
                surf to uniqueDecision.scoreTargetNovelty(surf.id, surf.bounds.center, safeVpW, safeVpH, nowMs)
            }
        )
        if (climbSurf != null && energyLevel > 0.45f && context.staminaRatio >= ScrollPhysicsMath.LOW_STAMINA_CLIMB_THRESHOLD) {
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.CLIMBING,
                    durationSec = 2.0f,
                    targetPoint = climbSurf.bounds.center
                ),
                0.76f * pref.preferredExplorationWeight
            )
        }

        // Diverse walkable platforms across the screen + fresh spatial wander target
        val otherPlatforms = context.surfaceAwareness.walkablePlatforms.filter {
            it.id != context.currentSupport?.id && !uniqueDecision.isTargetBlocked(it.id, nowMs)
        }
        val exploreSurf = uniqueDecision.pickWeightedDiverse(
            otherPlatforms.map { surf ->
                surf to uniqueDecision.scoreTargetNovelty(surf.id, Offset(surf.bounds.center.x, surf.bounds.top), safeVpW, safeVpH, nowMs)
            }
        )
        if (exploreSurf != null && context.isGrounded) {
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.MOVING_TO_LOCATION,
                    durationSec = pickDur(0.95f),
                    targetPoint = Offset(exploreSurf.bounds.center.x, exploreSurf.bounds.top)
                ),
                1.02f * pref.preferredExplorationWeight
            )
        }
        if (context.isGrounded) {
            val wanderPt = uniqueDecision.pickUniqueExplorePoint(safeCharX, safeCharY, safeVpW, safeVpH)
            add(
                ScheduledActivityChoice(
                    activity = ActivityState.EXPLORING,
                    durationSec = pickDur(0.9f),
                    targetPoint = wanderPt
                ),
                0.92f * pref.preferredExplorationWeight
            )
        }

        if (list.isEmpty()) {
            return ScheduledActivityChoice(ActivityState.IDLE, 1.8f)
        }

        return uniqueDecision.pickWeightedDiverse(list, noiseJitter = 0.20f) ?: list.last().first
    }
}

class BehaviourTransitionManager {
    fun transition(
        from: ActivityState,
        to: ActivityState,
        isGrounded: Boolean,
        climbingState: ClimbingState,
        force: Boolean = false
    ): ActivityTransition {
        if (!force && !to.isCompatibleWithPhysics(isGrounded, climbingState)) {
            return ActivityTransition(from, from, accepted = false, reason = "incompatible_physics")
        }
        return ActivityTransition(from, to, accepted = true)
    }
}

/**
 * Governs daily living rhythms: stretch -> explore -> object/UI play -> sit/rest -> short nap ->
 * gradual wake-up -> return to exploring, driven by opportunities & personality rather than a clock.
 */
class DailyRoutineController(
    val profile: RoutineProfile = RoutineProfile(),
    val scheduler: ActivityScheduler = ActivityScheduler(),
    val selector: ActivitySelector = ActivitySelector()
) {
    var energyLevel: Float = 0.86f
        private set

    fun updateEnergy(activity: ActivityState, dtSec: Float) {
        val delta = when (activity) {
            ActivityState.SLEEPING -> +0.085f * dtSec
            ActivityState.RESTING, ActivityState.SITTING, ActivityState.IDLE -> +0.025f * dtSec
            ActivityState.CLIMBING, ActivityState.PLAYING_OBJECT -> -0.045f * dtSec
            ActivityState.EXPLORING, ActivityState.MOVING_TO_LOCATION, ActivityState.INTERACTING_UI -> -0.028f * dtSec
            else -> -0.008f * dtSec
        }
        energyLevel = (energyLevel + delta).coerceIn(0.05f, 1.0f)
    }

    fun chooseNextActivity(
        context: EnvironmentContext,
        inactiveSec: Float,
        previousActivity: ActivityState,
        nowMs: Long = System.currentTimeMillis()
    ): ScheduledActivityChoice {
        if (previousActivity == ActivityState.SLEEPING) {
            return ScheduledActivityChoice(ActivityState.WAKING_UP, durationSec = 1.4f)
        }
        return selector.selectNext(
            context = context,
            routineProfile = profile,
            scheduler = scheduler,
            energyLevel = energyLevel,
            inactiveSec = inactiveSec,
            nowMs = nowMs
        )
    }
}

/**
 * Central Living World Coordinator uniting [DailyRoutineController], [PersonalityEngine],
 * [EnvironmentalAdaptationController], [InteractionDiscoveryEngine], [PhysicalObjectSystem],
 * [BehaviourTransitionManager], and [BehaviourInterruptHandler] inside the shared frame tick.
 */
class LivingWorldEngine(
    val personalityEngine: PersonalityEngine = PersonalityEngine(),
    val routineController: DailyRoutineController = DailyRoutineController(),
    val adaptationController: EnvironmentalAdaptationController = EnvironmentalAdaptationController(),
    val discoveryEngine: InteractionDiscoveryEngine = InteractionDiscoveryEngine(),
    val transitionManager: BehaviourTransitionManager = BehaviourTransitionManager(),
    val interruptHandler: BehaviourInterruptHandler = BehaviourInterruptHandler(),
    val movementPlanner: MovementPlanner = MovementPlanner(),
    val scrollAdaptation: ScrollAdaptationController = ScrollAdaptationController()
) {
    val uniqueDecision: UniqueDecisionEngine
        get() = routineController.selector.uniqueDecision

    var state: LivingWorldState = LivingWorldState()
        private set

    var lastScrollDecision: ScrollDecisionResult = ScrollDecisionResult()
        private set

    private var activityRemainingSec: Float = 0f
    private var decisionEvalAccumSec: Float = 0f
    private var lastIdleSec: Float = 0f
    private var cachedChoice: ScheduledActivityChoice? = null

    fun step(
        dtSec: Float,
        characterX: Float,
        characterY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        isGrounded: Boolean,
        climbingState: ClimbingState,
        currentSupport: SurfaceData?,
        envSnapshot: EnvironmentSnapshot,
        touchReaction: TouchReactionOutput,
        moodState: MoodState,
        surfaceRegistry: SurfaceRegistry,
        interactiveRegistry: InteractiveElementRegistry,
        objectSystem: PhysicalObjectSystem,
        uiInteractionController: UIInteractionController,
        priorityManager: InteractionPriorityManager,
        isVisible: Boolean = true,
        isLiteMode: Boolean = false,
        onEmotionEvent: ((EmotionEvent) -> Unit)? = null,
        nowMs: Long = System.currentTimeMillis(),
        staminaRatio: Float = 1.0f,
        viewportTopPx: Float = -1f,
        viewportBottomPx: Float = -1f
    ): LivingWorldState {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        if (!isVisible) {
            return state.copy(moveDirectionX = 0f, moveDirectionY = 0f)
        }

        val safeVpW = KinematicsSanitizer.sanitizeFloat(viewportWidth, 420f, 60f, 10_000f)
        val safeVpH = KinematicsSanitizer.sanitizeFloat(viewportHeight, 860f, 60f, 10_000f)
        val safeCharX = KinematicsSanitizer.sanitizeFloat(characterX, safeVpW * 0.5f, 0f, safeVpW)
        val safeCharY = KinematicsSanitizer.sanitizeFloat(characterY, safeVpH * 0.72f, -400f, safeVpH + 400f)
        val vpTop = if (viewportTopPx >= 0f) viewportTopPx else safeVpH * 0.14f
        val vpBottom = if (viewportBottomPx > vpTop + 40f) viewportBottomPx else safeVpH * 0.92f

        val surfaceAwareness = adaptationController.evaluateAdaptation(
            characterX = safeCharX,
            characterY = safeCharY,
            viewportWidth = safeVpW,
            viewportHeight = safeVpH,
            snapshot = envSnapshot,
            surfaceRegistry = surfaceRegistry,
            events = envSnapshot.recentInterfaceEvents
        )

        val evalInterval = if (isLiteMode) 0.45f else 0.18f
        decisionEvalAccumSec += safeDt
        val userPriorityActive = !priorityManager.isAutonomousInteractionAllowed(nowMs = nowMs)

        // 1. User priority or physics state incompatibility interrupts autonomous activity safely
        if (interruptHandler.shouldInterruptForUser(
                userInteractingWithCharacter = priorityManager.isUserDraggingCharacter,
                userTouchedActiveUiTarget = userPriorityActive && state.currentActivity == ActivityState.INTERACTING_UI
            ) || !state.currentActivity.isCompatibleWithPhysics(isGrounded, climbingState)
        ) {
            val resolved = interruptHandler.resolveInterruptedActivity(
                current = state.currentActivity,
                isGrounded = isGrounded,
                isClimbing = climbingState != ClimbingState.NONE
            )
            activityRemainingSec = if (resolved == ActivityState.WATCHING_ACTIVITY) 1.5f else 0f
            cachedChoice = null
            state = state.copy(
                currentActivity = resolved,
                moveDirectionX = KinematicsSanitizer.sanitizeFloat(touchReaction.dodgeMoveX, 0f, -1f, 1f),
                moveDirectionY = 0f,
                attentionTarget = touchReaction.attentionTarget ?: envSnapshot.suggestedAttentionTarget,
                suggestedEmotion = touchReaction.suggestedEmotion,
                activeMovementStyle = MovementStyle.WALK
            )
            return state
        }

        // 2. React gently to nearby touch even when not actively overriding
        if (touchReaction.dodgeMoveX != 0f || touchReaction.isFollowingActiveTouch) {
            state = state.copy(
                currentActivity = ActivityState.WATCHING_ACTIVITY,
                moveDirectionX = KinematicsSanitizer.sanitizeFloat(touchReaction.dodgeMoveX, 0f, -1f, 1f),
                moveDirectionY = 0f,
                attentionTarget = touchReaction.attentionTarget ?: state.attentionTarget,
                suggestedEmotion = touchReaction.suggestedEmotion
            )
            activityRemainingSec = maxOf(activityRemainingSec, 1.1f)
            return state
        }

        routineController.updateEnergy(state.currentActivity, safeDt)
        if (state.currentActivity == ActivityState.IDLE || state.currentActivity == ActivityState.RESTING) {
            lastIdleSec += safeDt
        } else {
            lastIdleSec = 0f
        }

        // 2.5 Human-paced scrolling awareness, stamina-limited keep-up planning & off-screen safety
        val scrollDecision = scrollAdaptation.step(
            dtSec = safeDt,
            characterX = safeCharX,
            characterY = safeCharY,
            viewportTop = vpTop,
            viewportBottom = vpBottom,
            currentSurface = currentSupport,
            isGrounded = isGrounded,
            isClimbingOrHanging = climbingState != ClimbingState.NONE,
            surfaceRegistry = surfaceRegistry,
            moodState = moodState,
            energyLevel = routineController.energyLevel,
            staminaRatio = staminaRatio,
            baseClimbSpeedPx = 60f
        )
        lastScrollDecision = scrollDecision
        when (scrollDecision.action) {
            ScrollReactionAction.WAITING_REACTION -> {
                // Human-paced delay: keep riding calmly instead of snapping on frame 1 of scroll
                state = state.copy(
                    worldTimeSec = state.worldTimeSec + safeDt,
                    energyLevel = routineController.energyLevel,
                    moveDirectionX = 0f,
                    moveDirectionY = 0f,
                    scrollReaction = ScrollReactionAction.WAITING_REACTION
                )
                return state
            }
            ScrollReactionAction.OFFSCREEN_RECOVER_IDLE -> {
                activityRemainingSec = 0f
                cachedChoice = null
                state = state.copy(
                    currentActivity = ActivityState.IDLE,
                    worldTimeSec = state.worldTimeSec + safeDt,
                    energyLevel = routineController.energyLevel,
                    activeTargetPoint = scrollDecision.targetPoint,
                    activeTargetId = scrollDecision.targetSurfaceId,
                    moveDirectionX = 0f,
                    moveDirectionY = 0f,
                    scrollReaction = ScrollReactionAction.OFFSCREEN_RECOVER_IDLE
                )
                return state
            }
            ScrollReactionAction.CLIMB_UP,
            ScrollReactionAction.CLIMB_DOWN,
            ScrollReactionAction.DROP_AND_LAND,
            ScrollReactionAction.SLIP_DOWN -> {
                val mappedAct = when (scrollDecision.action) {
                    ScrollReactionAction.CLIMB_UP, ScrollReactionAction.CLIMB_DOWN ->
                        if (staminaRatio >= ScrollPhysicsMath.LOW_STAMINA_CLIMB_THRESHOLD) ActivityState.CLIMBING else ActivityState.IDLE
                    ScrollReactionAction.DROP_AND_LAND -> ActivityState.MOVING_TO_LOCATION
                    else -> ActivityState.IDLE
                }
                state = state.copy(
                    currentActivity = mappedAct,
                    worldTimeSec = state.worldTimeSec + safeDt,
                    energyLevel = routineController.energyLevel,
                    activeTargetPoint = scrollDecision.targetPoint,
                    activeTargetId = scrollDecision.targetSurfaceId,
                    moveDirectionX = scrollDecision.moveDirectionX,
                    moveDirectionY = scrollDecision.moveDirectionY,
                    suggestedEmotion = EmotionCategory.CURIOSITY,
                    scrollReaction = scrollDecision.action
                )
                return state
            }
            ScrollReactionAction.KEEP_RIDING -> {
                if (scrollDecision.reason != "stationary") {
                    state = state.copy(
                        worldTimeSec = state.worldTimeSec + safeDt,
                        energyLevel = routineController.energyLevel,
                        moveDirectionX = 0f,
                        moveDirectionY = 0f,
                        scrollReaction = ScrollReactionAction.KEEP_RIDING
                    )
                    return state
                }
            }
            ScrollReactionAction.CLING_HOLD -> {
                state = state.copy(
                    worldTimeSec = state.worldTimeSec + safeDt,
                    energyLevel = routineController.energyLevel,
                    moveDirectionX = 0f,
                    moveDirectionY = 0f,
                    scrollReaction = ScrollReactionAction.CLING_HOLD
                )
                return state
            }
        }

        // 3. Relocation reflex if UI moved/vanished and character has no support spot nearby
        val relocSpot = adaptationController.suggestedRelocationSpot
        if (isGrounded && envSnapshot.latestDisappearedElementId != null && relocSpot != null &&
            relocSpot.x.isFinite() && abs(relocSpot.x - safeCharX) > 18f
        ) {
            val dir = sign(relocSpot.x - safeCharX)
            state = state.copy(
                currentActivity = ActivityState.MOVING_TO_LOCATION,
                activeTargetPoint = relocSpot,
                moveDirectionX = dir * 0.72f,
                moveDirectionY = 0f,
                suggestedEmotion = EmotionCategory.CURIOSITY,
                activeMovementStyle = MovementStyle.HOP,
                scrollReaction = ScrollReactionAction.KEEP_RIDING
            )
            activityRemainingSec = 1.4f
            return state
        }

        // 4. Advance active routine activity or schedule next weighted behaviour
        if (activityRemainingSec > 0f) {
            activityRemainingSec = (activityRemainingSec - safeDt).coerceAtLeast(0f)
            val activeChoice = cachedChoice
            var stepMoveX = 0f
            var stepMoveY = 0f
            var legSwing = 0f
            var stretch = 0f
            var peekLean = 0f

            when (state.currentActivity) {
                ActivityState.EXPLORING, ActivityState.MOVING_TO_LOCATION -> {
                    val target = activeChoice?.targetPoint ?: state.activeTargetPoint
                    if (target != null && target.x.isFinite()) {
                        val dx = target.x - safeCharX
                        if (abs(dx) > 18f) {
                            val speedFactor = when (state.activeMovementStyle) {
                                MovementStyle.TIPTOE -> 0.42f
                                MovementStyle.SLIDE -> 0.88f
                                MovementStyle.HOP -> 0.78f
                                else -> 0.65f
                            }
                            stepMoveX = sign(dx) * speedFactor
                            if (isGrounded && target.y.isFinite() && target.y < safeCharY - 34f && abs(dx) < 90f) {
                                stepMoveY = -1f
                            }
                        } else {
                            // Clean arrival on target point
                            stepMoveX = 0f
                            activityRemainingSec = minOf(activityRemainingSec, 0.15f)
                        }
                    }
                }
                ActivityState.PLAYING_OBJECT -> {
                    val obj = activeChoice?.targetObject ?: state.activeObjectId?.let { objectSystem.registry.getObject(it) }
                    if (obj != null && obj.x.isFinite() && obj.y.isFinite()) {
                        val dx = obj.x - safeCharX
                        if (abs(dx) > 48f) {
                            stepMoveX = sign(dx) * 0.72f
                        } else if (obj.isSettled && abs(dx) <= 48f) {
                            discoveryEngine.planner.executeOpportunity(
                                opportunity = activeChoice?.opportunity ?: InteractionOpportunity(
                                    id = "play_${obj.id}",
                                    targetId = obj.id,
                                    kind = OpportunityKind.PLAY_PHYSICAL_OBJECT,
                                    targetPoint = Offset(obj.x, obj.y),
                                    baseScore = 1f,
                                    physicalObject = obj
                                ),
                                characterX = safeCharX,
                                characterY = safeCharY,
                                uiInteractionController = uiInteractionController,
                                objectRegistry = objectSystem.registry,
                                objectInteractionController = objectSystem.interactionController,
                                interactiveRegistry = interactiveRegistry,
                                cooldown = discoveryEngine.cooldown,
                                nowMs = nowMs
                            )
                            onEmotionEvent?.invoke(
                                EmotionEvent("object_play_success", EmotionCategory.PLAYFULNESS, 0.8f, nowMs)
                            )
                        }
                    }
                }
                ActivityState.SITTING -> legSwing = 1.0f
                ActivityState.STRETCHING -> stretch = 1.0f
                ActivityState.INTERACTING_UI -> {
                    peekLean = if ((state.activeTargetPoint?.x ?: safeCharX) >= safeCharX) 10f else -10f
                    val failReason = uiInteractionController.lastFailureReason
                    val targetId = state.activeTargetId
                    if ((failReason == "approach_timeout" || failReason == "surface_unreachable") && targetId != null) {
                        uniqueDecision.markTargetTemporarilyBlocked(targetId, 9_000L, nowMs)
                        activityRemainingSec = 0f
                    }
                }
                else -> {}
            }

            if (activityRemainingSec == 0f) {
                if (state.currentActivity == ActivityState.SLEEPING) {
                    onEmotionEvent?.invoke(EmotionEvent("nap_finished", EmotionCategory.SLEEPINESS, 0.6f, nowMs))
                } else if (state.currentActivity == ActivityState.PLAYING_OBJECT || state.currentActivity == ActivityState.INTERACTING_UI) {
                    onEmotionEvent?.invoke(EmotionEvent("routine_completed", EmotionCategory.CONTENTMENT, 0.7f, nowMs))
                }
                cachedChoice = null
            }

            val targetYaw = when {
                state.currentActivity == ActivityState.CLIMBING -> if (stepMoveX >= 0f) 84f else -84f
                state.currentActivity == ActivityState.PLAYING_OBJECT -> if (stepMoveX > 0.05f) 46f else if (stepMoveX < -0.05f) -46f else 22f
                state.activeMovementStyle == MovementStyle.TWIRL -> ((state.worldTimeSec * 240f) % 360f) - 180f
                abs(stepMoveX) > 0.78f -> if (stepMoveX > 0f) 74f else -74f
                abs(stepMoveX) > 0.05f -> if (stepMoveX > 0f) 40f else -40f
                state.currentActivity == ActivityState.WATCHING_ACTIVITY -> (peekLean * 2.2f).coerceIn(-35f, 35f)
                else -> 0f
            }

            state = state.copy(
                worldTimeSec = state.worldTimeSec + safeDt,
                energyLevel = routineController.energyLevel,
                moveDirectionX = stepMoveX,
                moveDirectionY = stepMoveY,
                legSwingBoost = legSwing,
                stretchFactor = stretch,
                peekLeanDeg = peekLean,
                desiredYawDeg = targetYaw
            )
            return state
        }

        if (decisionEvalAccumSec < evalInterval) {
            return state.copy(worldTimeSec = state.worldTimeSec + safeDt, moveDirectionX = 0f, moveDirectionY = 0f)
        }
        decisionEvalAccumSec = 0f

        val opportunities = discoveryEngine.discoverOpportunities(
            characterX = safeCharX,
            characterY = safeCharY,
            interactiveRegistry = interactiveRegistry,
            surfaceRegistry = surfaceRegistry,
            objectRegistry = objectSystem.registry,
            priorityManager = priorityManager,
            adaptationController = adaptationController,
            nowMs = nowMs
        )

        val envCtx = EnvironmentContext(
            characterX = safeCharX,
            characterY = safeCharY,
            viewportWidth = safeVpW,
            viewportHeight = safeVpH,
            isGrounded = isGrounded,
            climbingState = climbingState,
            currentSupport = currentSupport,
            snapshot = envSnapshot,
            surfaceAwareness = surfaceAwareness,
            opportunities = opportunities,
            nearbyObjects = objectSystem.registry.getAllObjects(),
            touchReaction = touchReaction,
            moodState = moodState,
            personalityPreference = personalityEngine.preference,
            userHasPriority = false,
            staminaRatio = staminaRatio
        )

        val picked = routineController.chooseNextActivity(
            context = envCtx,
            inactiveSec = lastIdleSec,
            previousActivity = state.currentActivity,
            nowMs = nowMs
        )
        val trans = transitionManager.transition(
            from = state.currentActivity,
            to = picked.activity,
            isGrounded = isGrounded,
            climbingState = climbingState
        )
        if (!trans.accepted) return state

        val pickedTargetId = picked.opportunity?.targetId ?: picked.targetObject?.id
        val targetPt = picked.targetPoint
        if (targetPt != null && (
                picked.activity == ActivityState.MOVING_TO_LOCATION ||
                    picked.activity == ActivityState.EXPLORING ||
                    picked.activity == ActivityState.CLIMBING ||
                    picked.activity == ActivityState.PLAYING_OBJECT
                )
        ) {
            val plan = movementPlanner.planMoveTo(
                startX = safeCharX,
                startY = safeCharY,
                targetX = targetPt.x,
                targetY = targetPt.y,
                viewportW = safeVpW,
                viewportH = safeVpH,
                body = co.znxdnd.echotalk.companion.rig.CollisionBody(),
                surfaceRegistry = surfaceRegistry,
                allowClimbing = true
            )
            if (!plan.isFeasible) {
                uniqueDecision.markTargetTemporarilyBlocked(
                    pickedTargetId ?: "blocked_${targetPt.x.toInt()}_${targetPt.y.toInt()}",
                    9_000L,
                    nowMs
                )
                activityRemainingSec = 0.85f
                cachedChoice = null
                state = state.copy(
                    currentActivity = ActivityState.WATCHING_ACTIVITY,
                    moveDirectionX = 0f,
                    moveDirectionY = 0f,
                    activeTargetPoint = null,
                    activeTargetId = null,
                    suggestedEmotion = EmotionCategory.CURIOSITY
                )
                return state
            }
        }

        val travelDist = picked.targetPoint?.let { hypot(it.x - safeCharX, it.y - safeCharY) } ?: 60f
        val balanceStability = if (currentSupport != null && abs(currentSupport.bounds.center.x - safeCharX) > currentSupport.bounds.width * 0.36f) {
            0.5f
        } else {
            1.0f
        }
        val chosenStyle = picked.movementStyle ?: uniqueDecision.pickUniqueMovementStyle(
            activity = picked.activity,
            energyLevel = routineController.energyLevel,
            isLowFrictionSurface = (currentSupport?.friction ?: 0.8f) < 0.45f,
            balanceStability = balanceStability,
            hasNearbyEdge = surfaceAwareness.climbableEdges.isNotEmpty(),
            travelDistPx = travelDist
        )

        uniqueDecision.recordDecision(
            activity = picked.activity,
            movementStyle = chosenStyle,
            targetId = pickedTargetId,
            targetPoint = picked.targetPoint,
            viewportW = safeVpW,
            viewportH = safeVpH,
            nowMs = nowMs
        )

        cachedChoice = picked
        activityRemainingSec = picked.durationSec
        routineController.scheduler.recordStarted(picked.activity, cooldownMs = 6_500L, nowMs = nowMs)

        if (picked.opportunity != null &&
            picked.activity == ActivityState.INTERACTING_UI &&
            uiInteractionController.motionState.phase == ContactState.NO_CONTACT
        ) {
            val res = discoveryEngine.planner.executeOpportunity(
                opportunity = picked.opportunity,
                characterX = safeCharX,
                characterY = safeCharY,
                uiInteractionController = uiInteractionController,
                objectRegistry = objectSystem.registry,
                objectInteractionController = objectSystem.interactionController,
                interactiveRegistry = interactiveRegistry,
                cooldown = discoveryEngine.cooldown,
                nowMs = nowMs
            )
            if (res.reason == "surface_unreachable" || res.reason == "blocked_by_user") {
                uniqueDecision.markTargetTemporarilyBlocked(picked.opportunity.targetId, 8_000L, nowMs)
                if (res.reason == "surface_unreachable") {
                    onEmotionEvent?.invoke(EmotionEvent("surface_unreachable", EmotionCategory.FRUSTRATION, 0.5f, nowMs))
                }
            }
        }

        if (picked.activity == ActivityState.SLEEPING) {
            onEmotionEvent?.invoke(EmotionEvent("nap_started", EmotionCategory.SLEEPINESS, 0.65f, nowMs))
        } else if (picked.activity == ActivityState.WAKING_UP) {
            onEmotionEvent?.invoke(EmotionEvent("woke_up", EmotionCategory.SLEEPINESS, 0.55f, nowMs))
        }

        val suggestedEmotion = when (picked.activity) {
            ActivityState.EXPLORING, ActivityState.MOVING_TO_LOCATION -> EmotionCategory.CURIOSITY
            ActivityState.PLAYING_OBJECT -> EmotionCategory.PLAYFULNESS
            ActivityState.INTERACTING_UI -> EmotionCategory.MISCHIEF
            ActivityState.SITTING -> EmotionCategory.CONTENTMENT
            ActivityState.RESTING -> EmotionCategory.CALMNESS
            ActivityState.SLEEPING, ActivityState.WAKING_UP, ActivityState.STRETCHING -> EmotionCategory.SLEEPINESS
            else -> null
        }

        state = LivingWorldState(
            currentActivity = picked.activity,
            worldTimeSec = state.worldTimeSec + safeDt,
            energyLevel = routineController.energyLevel,
            activeTargetPoint = picked.targetPoint,
            activeTargetId = picked.opportunity?.targetId,
            activeOpportunityKind = picked.opportunity?.kind,
            activeObjectId = picked.targetObject?.id,
            suggestedEmotion = suggestedEmotion,
            attentionTarget = envSnapshot.suggestedAttentionTarget,
            activeMovementStyle = chosenStyle
        )
        return state
    }

    fun abortCurrentTargetAndBlock(
        targetId: String? = state.activeTargetId,
        blockDurationMs: Long = 8_000L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (targetId != null) {
            uniqueDecision.markTargetTemporarilyBlocked(targetId, blockDurationMs, nowMs)
        }
        activityRemainingSec = 0f
        cachedChoice = null
        state = state.copy(
            currentActivity = ActivityState.IDLE,
            moveDirectionX = 0f,
            moveDirectionY = 0f,
            activeTargetPoint = null,
            activeTargetId = null,
            activeMovementStyle = MovementStyle.WALK
        )
    }

    fun restoreActivityState(activity: ActivityState) {
        state = state.copy(currentActivity = activity)
    }

    fun pauseAndRecoverSafe(): LivingWorldState {
        activityRemainingSec = 0f
        cachedChoice = null
        scrollAdaptation.reset()
        state = state.copy(
            currentActivity = ActivityState.IDLE,
            moveDirectionX = 0f,
            moveDirectionY = 0f,
            stretchFactor = 0f,
            peekLeanDeg = 0f,
            activeMovementStyle = MovementStyle.WALK,
            scrollReaction = ScrollReactionAction.KEEP_RIDING
        )
        return state
    }
}
