package co.znxdnd.echotalk.companion.behavior

import co.znxdnd.echotalk.companion.behaviour.PersonalityProfile
import co.znxdnd.echotalk.companion.homeostasis.InternalState
import co.znxdnd.echotalk.companion.homeostasis.MotivationState
import co.znxdnd.echotalk.companion.memory.MemorySystem
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.neural.NeuralNodeId
import co.znxdnd.echotalk.companion.neural.NeuralState
import co.znxdnd.echotalk.companion.perception.PerceptionSnapshot
import kotlin.math.abs

/**
 * Full repertoire of autonomous, reactive, locomotive, and restorative companion actions.
 */
enum class BehaviorActionType {
    EXPLORE,
    OBSERVE,
    APPROACH,
    INVESTIGATE,
    SIT,
    REST,
    SLEEP,
    WAKE,
    WALK,
    RUN,
    JUMP,
    CRAWL,
    CLIMB,
    HANG,
    REACH,
    RECOVER,
    INTERACT,
    PLAY,
    RETREAT,
    RETURN
}

fun BehaviorActionType.toCharacterState(): CharacterState = when (this) {
    BehaviorActionType.EXPLORE -> CharacterState.WALKING
    BehaviorActionType.OBSERVE -> CharacterState.OBSERVING
    BehaviorActionType.APPROACH -> CharacterState.APPROACHING
    BehaviorActionType.INVESTIGATE -> CharacterState.PEEKING
    BehaviorActionType.SIT -> CharacterState.SITTING
    BehaviorActionType.REST -> CharacterState.RESTING
    BehaviorActionType.SLEEP -> CharacterState.SLEEPING
    BehaviorActionType.WAKE -> CharacterState.WAKING_UP
    BehaviorActionType.WALK -> CharacterState.WALKING
    BehaviorActionType.RUN -> CharacterState.RUNNING
    BehaviorActionType.JUMP -> CharacterState.JUMPING
    BehaviorActionType.CRAWL -> CharacterState.TIPTOEING
    BehaviorActionType.CLIMB -> CharacterState.CLIMBING
    BehaviorActionType.HANG -> CharacterState.HANGING
    BehaviorActionType.REACH -> CharacterState.REACHING
    BehaviorActionType.RECOVER -> CharacterState.RECOVERING_BALANCE
    BehaviorActionType.INTERACT -> CharacterState.INTERACTING
    BehaviorActionType.PLAY -> CharacterState.PLAYING
    BehaviorActionType.RETREAT -> CharacterState.RETREATING
    BehaviorActionType.RETURN -> CharacterState.WALKING
}

data class BehaviorCandidate(
    val action: BehaviorActionType,
    val utility: Float,
    val minCommitSec: Float = 1.6f,
    val targetId: String? = null,
    val targetX: Float? = null,
    val targetY: Float? = null,
    val reason: String = ""
)

/**
 * Behavior-tree condition/gate node paired with continuous utility scoring.
 */
data class BehaviorNode(
    val action: BehaviorActionType,
    val baseWeight: Float,
    val minEnergyRequired: Float = 0f,
    val maxFrustrationAllowed: Float = 1f,
    val requiresGround: Boolean = false
)

/**
 * Bounded recent-action memory preventing repetitive loops and flip-flop thrashing.
 */
class BehaviorMemory(private val capacity: Int = 16) {
    private val history = ArrayDeque<BehaviorActionType>(capacity + 1)
    private val failureStreakByActionTarget = LinkedHashMap<String, Int>()
    private var lastSelected: BehaviorActionType = BehaviorActionType.OBSERVE

    fun recordSelected(action: BehaviorActionType) {
        if (history.size >= capacity) history.removeFirst()
        history.addLast(action)
        lastSelected = action
    }

    fun recordOutcome(action: BehaviorActionType, targetId: String?, success: Boolean) {
        val key = "${action.name}:${targetId ?: "none"}"
        if (success) {
            failureStreakByActionTarget.remove(key)
        } else {
            failureStreakByActionTarget[key] = (failureStreakByActionTarget[key] ?: 0) + 1
        }
    }

    fun failureCount(action: BehaviorActionType, targetId: String?): Int =
        failureStreakByActionTarget["${action.name}:${targetId ?: "none"}"] ?: 0

    fun recentCount(action: BehaviorActionType): Int = history.count { it == action }

    fun consecutiveRepeatPenalty(action: BehaviorActionType): Float {
        val freq = recentCount(action)
        val sameAsLast = if (action == lastSelected) 0.14f else 0f
        return (freq * 0.11f + sameAsLast).coerceIn(0f, 0.72f)
    }
}

/**
 * Computes normalized utility scores for every candidate action given homeostasis,
 * perception, personality, neural activations, and memory bias.
 */
class BehaviorUtility {
    fun scoreCandidate(
        node: BehaviorNode,
        internal: InternalState,
        motivation: MotivationState,
        personality: PersonalityProfile,
        neural: NeuralState,
        perception: PerceptionSnapshot,
        memory: MemorySystem,
        behaviorMemory: BehaviorMemory,
        isGrounded: Boolean,
        isSleepingNow: Boolean,
        targetId: String?
    ): Float {
        if (node.requiresGround && !isGrounded) return 0f
        if (internal.energy < node.minEnergyRequired && !isSleepingNow) return 0.02f
        if (internal.frustration > node.maxFrustrationAllowed) return 0.05f

        var score = node.baseWeight
        val topStim = perception.topStimulus

        score += when (node.action) {
            BehaviorActionType.SLEEP -> when {
                isSleepingNow && internal.energy < 0.85f -> 0.95f
                internal.energy < 0.24f || internal.restDesire > 0.74f -> 0.88f
                else -> (1f - internal.energy) * 0.22f
            }
            BehaviorActionType.WAKE -> if (isSleepingNow && (internal.energy > 0.84f || perception.peakUrgency > 0.72f)) 1.15f else 0f
            BehaviorActionType.REST, BehaviorActionType.SIT ->
                motivation.restMotivation * 0.72f + (1f - internal.energy) * 0.35f + (1f - personality.activityLevel) * 0.15f
            BehaviorActionType.EXPLORE, BehaviorActionType.WALK ->
                motivation.exploreMotivation * 0.65f + neural.activationOf(NeuralNodeId.EXPLORE_TENDENCY) * 0.32f +
                    (if (topStim != null && topStim.novelty > 0.45f) 0.22f else 0f)
            BehaviorActionType.RUN ->
                if (internal.energy > 0.55f) (motivation.playMotivation * 0.48f + personality.activityLevel * 0.25f) else 0.02f
            BehaviorActionType.OBSERVE ->
                neural.activationOf(NeuralNodeId.OBSERVE_TENDENCY) * 0.45f +
                    (if (topStim != null) topStim.importance * 0.42f else 0.12f) +
                    motivation.cautionMotivation * 0.28f
            BehaviorActionType.APPROACH, BehaviorActionType.INVESTIGATE, BehaviorActionType.REACH ->
                (if (topStim != null && !topStim.shouldIgnore) topStim.novelty * 0.48f + topStim.importance * 0.28f else 0f) +
                    motivation.exploreMotivation * 0.25f
            BehaviorActionType.INTERACT ->
                motivation.interactMotivation * 0.56f + neural.activationOf(NeuralNodeId.INTERACT_TENDENCY) * 0.34f
            BehaviorActionType.PLAY, BehaviorActionType.JUMP ->
                motivation.playMotivation * 0.66f + neural.activationOf(NeuralNodeId.PLAY_TENDENCY) * 0.35f
            BehaviorActionType.CLIMB ->
                if (internal.energy > 0.42f && motivation.cautionMotivation < 0.58f) {
                    neural.activationOf(NeuralNodeId.CLIMB_TENDENCY) * 0.52f + internal.confidence * 0.30f
                } else 0.04f
            BehaviorActionType.RETREAT ->
                motivation.cautionMotivation * 0.72f + neural.activationOf(NeuralNodeId.RETREAT_TENDENCY) * 0.44f
            BehaviorActionType.RETURN ->
                if (internal.restDesire > 0.50f && memory.preferredRestAnchor() != null) 0.46f else 0.10f
            BehaviorActionType.CRAWL ->
                if (motivation.cautionMotivation > 0.45f && internal.curiosity > 0.45f) 0.44f else 0.08f
            BehaviorActionType.HANG ->
                if (!isGrounded) 0.35f else 0.02f
            BehaviorActionType.RECOVER ->
                if (!isGrounded || internal.frustration > 0.6f) 0.40f else 0.02f
        }

        // Apply long-term experience memory bias + avoid repeated failed action-targets
        if (targetId != null) {
            score += memory.biasFor(node.action.name, targetId) * 0.45f
            val localFails = behaviorMemory.failureCount(node.action, targetId)
            if (localFails >= 2) {
                score -= (0.42f + localFails * 0.14f)
            }
        }
        // Loop breaker penalty for excessive repetition
        score -= behaviorMemory.consecutiveRepeatPenalty(node.action)
        return score.coerceIn(0f, 1.8f)
    }
}

class BehaviorVariationSystem {
    private var cycleSeed = 0

    fun applySubtleVariation(baseScore: Float, action: BehaviorActionType, recentFreq: Int): Float {
        cycleSeed++
        val jitter = (((cycleSeed * 37 + action.ordinal * 19) % 100) / 100f) * 0.06f
        val fatiguePenalty = if (recentFreq >= 3) 0.18f else 0f
        return (baseScore + jitter - fatiguePenalty).coerceAtLeast(0f)
    }
}

class BehaviorSelector(
    private val utility: BehaviorUtility = BehaviorUtility(),
    private val variation: BehaviorVariationSystem = BehaviorVariationSystem()
) {
    private val nodes = listOf(
        BehaviorNode(BehaviorActionType.WAKE, baseWeight = 0.0f),
        BehaviorNode(BehaviorActionType.SLEEP, baseWeight = 0.06f, requiresGround = true),
        BehaviorNode(BehaviorActionType.REST, baseWeight = 0.12f, requiresGround = true),
        BehaviorNode(BehaviorActionType.SIT, baseWeight = 0.14f, requiresGround = true),
        BehaviorNode(BehaviorActionType.OBSERVE, baseWeight = 0.22f),
        BehaviorNode(BehaviorActionType.EXPLORE, baseWeight = 0.20f, minEnergyRequired = 0.22f, requiresGround = true),
        BehaviorNode(BehaviorActionType.WALK, baseWeight = 0.16f, minEnergyRequired = 0.18f, requiresGround = true),
        BehaviorNode(BehaviorActionType.APPROACH, baseWeight = 0.14f, minEnergyRequired = 0.22f, requiresGround = true),
        BehaviorNode(BehaviorActionType.INVESTIGATE, baseWeight = 0.15f, minEnergyRequired = 0.24f),
        BehaviorNode(BehaviorActionType.INTERACT, baseWeight = 0.14f, minEnergyRequired = 0.26f),
        BehaviorNode(BehaviorActionType.PLAY, baseWeight = 0.16f, minEnergyRequired = 0.34f, maxFrustrationAllowed = 0.65f, requiresGround = true),
        BehaviorNode(BehaviorActionType.JUMP, baseWeight = 0.10f, minEnergyRequired = 0.44f, requiresGround = true),
        BehaviorNode(BehaviorActionType.CLIMB, baseWeight = 0.12f, minEnergyRequired = 0.42f, maxFrustrationAllowed = 0.55f),
        BehaviorNode(BehaviorActionType.CRAWL, baseWeight = 0.08f, minEnergyRequired = 0.24f, requiresGround = true),
        BehaviorNode(BehaviorActionType.RETREAT, baseWeight = 0.08f),
        BehaviorNode(BehaviorActionType.RETURN, baseWeight = 0.08f, requiresGround = true),
        BehaviorNode(BehaviorActionType.RUN, baseWeight = 0.09f, minEnergyRequired = 0.52f, requiresGround = true)
    )

    fun selectBest(
        internal: InternalState,
        motivation: MotivationState,
        personality: PersonalityProfile,
        neural: NeuralState,
        perception: PerceptionSnapshot,
        memory: MemorySystem,
        behaviorMemory: BehaviorMemory,
        isGrounded: Boolean,
        isSleepingNow: Boolean
    ): BehaviorCandidate {
        val topStim = perception.topStimulus
        var best: BehaviorCandidate? = null

        for (node in nodes) {
            val targetId = when (node.action) {
                BehaviorActionType.REST, BehaviorActionType.SLEEP, BehaviorActionType.RETURN ->
                    memory.preferredRestAnchor()?.surfaceId ?: topStim?.sourceId
                else -> topStim?.sourceId
            }
            val raw = utility.scoreCandidate(
                node = node,
                internal = internal,
                motivation = motivation,
                personality = personality,
                neural = neural,
                perception = perception,
                memory = memory,
                behaviorMemory = behaviorMemory,
                isGrounded = isGrounded,
                isSleepingNow = isSleepingNow,
                targetId = targetId
            )
            val finalScore = variation.applySubtleVariation(raw, node.action, behaviorMemory.recentCount(node.action))
            if (best == null || finalScore > best.utility) {
                val tx = if (node.action == BehaviorActionType.RETURN || node.action == BehaviorActionType.REST) {
                    memory.preferredRestAnchor()?.anchorX ?: topStim?.targetX
                } else topStim?.targetX
                val ty = if (node.action == BehaviorActionType.RETURN || node.action == BehaviorActionType.REST) {
                    memory.preferredRestAnchor()?.anchorY ?: topStim?.targetY
                } else topStim?.targetY

                val commitSec = when (node.action) {
                    BehaviorActionType.SLEEP -> 5.0f
                    BehaviorActionType.REST, BehaviorActionType.SIT -> 3.0f
                    BehaviorActionType.EXPLORE, BehaviorActionType.PLAY -> 2.4f
                    BehaviorActionType.CLIMB -> 2.0f
                    else -> 1.6f
                }
                best = BehaviorCandidate(
                    action = node.action,
                    utility = finalScore,
                    minCommitSec = commitSec,
                    targetId = targetId,
                    targetX = tx,
                    targetY = ty,
                    reason = "u=${"%.2f".format(finalScore)} E=${"%.2f".format(internal.energy)} C=${"%.2f".format(internal.curiosity)}"
                )
            }
        }
        return best ?: BehaviorCandidate(BehaviorActionType.OBSERVE, 0.25f)
    }
}

class BehaviorPlanner(
    val selector: BehaviorSelector = BehaviorSelector(),
    val memory: BehaviorMemory = BehaviorMemory()
) {
    var activeBehavior: BehaviorCandidate = BehaviorCandidate(BehaviorActionType.OBSERVE, 0.3f)
        private set
    private var commitRemainingSec: Float = 0f

    fun step(
        dtSec: Float,
        internal: InternalState,
        motivation: MotivationState,
        personality: PersonalityProfile,
        neural: NeuralState,
        perception: PerceptionSnapshot,
        memorySystem: MemorySystem,
        isGrounded: Boolean,
        isSleepingNow: Boolean,
        urgentInterrupt: Boolean = false
    ): BehaviorCandidate {
        commitRemainingSec = (commitRemainingSec - dtSec.coerceIn(0f, 0.5f)).coerceAtLeast(0f)

        val highUrgencyStim = (perception.peakUrgency > 0.78f) || urgentInterrupt
        if (commitRemainingSec > 0f && !highUrgencyStim) {
            return activeBehavior
        }

        val candidate = selector.selectBest(
            internal = internal,
            motivation = motivation,
            personality = personality,
            neural = neural,
            perception = perception,
            memory = memorySystem,
            behaviorMemory = memory,
            isGrounded = isGrounded,
            isSleepingNow = isSleepingNow
        )

        val transitionBonus = if (candidate.action == activeBehavior.action) 0.08f else 0f
        if (highUrgencyStim || candidate.utility > (activeBehavior.utility + transitionBonus) || commitRemainingSec <= 0f) {
            if (candidate.action != activeBehavior.action) {
                memory.recordSelected(candidate.action)
            }
            activeBehavior = candidate
            commitRemainingSec = candidate.minCommitSec
        }
        return activeBehavior
    }

    fun recordOutcome(action: BehaviorActionType, targetId: String?, success: Boolean) {
        memory.recordOutcome(action, targetId, success)
        if (!success) {
            // Release commitment promptly on failure so loop breaking switches away cleanly
            commitRemainingSec = minOf(commitRemainingSec, 0.15f)
        }
    }
}

/**
 * High-level hybrid decision system uniting behavior-tree safety/preconditions,
 * utility arbitration, commitment hysteresis, and loop breaking.
 */
class BehaviorSystem(
    val planner: BehaviorPlanner = BehaviorPlanner()
) {
    val activeDecision: BehaviorCandidate get() = planner.activeBehavior

    fun step(
        dtSec: Float,
        internal: InternalState,
        motivation: MotivationState,
        personality: PersonalityProfile,
        neural: NeuralState,
        perception: PerceptionSnapshot,
        memorySystem: MemorySystem,
        isGrounded: Boolean,
        isSleepingNow: Boolean,
        urgentInterrupt: Boolean = false
    ): BehaviorCandidate = planner.step(
        dtSec = dtSec,
        internal = internal,
        motivation = motivation,
        personality = personality,
        neural = neural,
        perception = perception,
        memorySystem = memorySystem,
        isGrounded = isGrounded,
        isSleepingNow = isSleepingNow,
        urgentInterrupt = urgentInterrupt
    )

    fun recordOutcome(action: BehaviorActionType, targetId: String?, success: Boolean) {
        planner.recordOutcome(action, targetId, success)
    }
}
