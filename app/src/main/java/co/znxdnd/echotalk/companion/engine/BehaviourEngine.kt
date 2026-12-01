package co.znxdnd.echotalk.companion.engine

import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

enum class CharacterState {
    IDLE,
    OBSERVING,
    APPROACHING,
    TURNING,
    REACHING,
    HOLDING,
    PULLING,
    SWINGING,
    PULLING_UP,
    RECOVERING_BALANCE,
    LYING_DOWN,
    RETREATING,
    WALKING,
    RUNNING,
    HOPPING,
    SLIDING,
    TIPTOEING,
    STRETCHING,
    PEEKING,
    TWIRLING,
    BALANCING,
    JUMPING,
    FALLING,
    GLIDING,
    LANDING,
    SITTING,
    CLIMBING,
    HANGING,
    WALL_SLIDING,
    REACTING,
    SLEEPING,
    AIRBORNE,
    GRABBING
}

data class StatePhysicsContract(
    val requiresGround: Boolean = true,
    val allowsHorizontalDrive: Boolean = true,
    val allowsGravity: Boolean = true,
    val activeLimbIk: Boolean = true
)

fun CharacterState.physicsContract(): StatePhysicsContract = when (this) {
    CharacterState.JUMPING, CharacterState.FALLING, CharacterState.GLIDING, CharacterState.AIRBORNE ->
        StatePhysicsContract(requiresGround = false, allowsHorizontalDrive = true, allowsGravity = true, activeLimbIk = true)
    CharacterState.CLIMBING, CharacterState.HANGING, CharacterState.WALL_SLIDING,
    CharacterState.SWINGING, CharacterState.PULLING_UP, CharacterState.GRABBING ->
        StatePhysicsContract(requiresGround = false, allowsHorizontalDrive = true, allowsGravity = false, activeLimbIk = true)
    CharacterState.SLEEPING, CharacterState.LYING_DOWN, CharacterState.SITTING, CharacterState.STRETCHING ->
        StatePhysicsContract(requiresGround = true, allowsHorizontalDrive = false, allowsGravity = true, activeLimbIk = false)
    else -> StatePhysicsContract()
}

enum class AnimationPriority(val level: Int) {
    IDLE(0),
    MOVEMENT(1),
    REACTION(2),
    CRITICAL(3)
}

sealed interface CharacterEvent {
    data class UserTap(val isHead: Boolean) : CharacterEvent
    data class UserSwipe(val dx: Float, val dy: Float) : CharacterEvent
    data class SurfaceContact(val surfaceId: String) : CharacterEvent
    object LostSupport : CharacterEvent
    object LandingDetected : CharacterEvent
    object GrabbedSurface : CharacterEvent
    object StartedClimbing : CharacterEvent
    object AppBackgrounded : CharacterEvent
    object AppForegrounded : CharacterEvent
}

data class BehaviourProfile(
    val personalityName: String = "Lively",
    val reactionProbability: Float = 0.8f,
    val idleTimeoutMs: Long = 8000L,
    val idleActionIntervalSec: Float = 4.5f
)

/**
 * Smoothly interpolates transforms between compatible [AnimationPose] instances
 * so state changes never cause abrupt snapping.
 */
class AnimationBlender {
    fun blend(from: AnimationPose, to: AnimationPose, alpha: Float): AnimationPose {
        val t = KinematicsSanitizer.sanitizeFloat(alpha, 1f, 0f, 1f)
        val smoothT = t * t * (3f - 2f * t) // Smoothstep easing
        val allKeys = (from.partTransforms.keys + to.partTransforms.keys)
        val blended = allKeys.associateWith { key ->
            val a = KinematicsSanitizer.sanitizeTransform(from.partTransforms[key] ?: RigTransform2D.IDENTITY)
            val b = KinematicsSanitizer.sanitizeTransform(to.partTransforms[key] ?: RigTransform2D.IDENTITY)
            KinematicsSanitizer.sanitizeTransform(
                RigTransform2D(
                    tx = a.tx + (b.tx - a.tx) * smoothT,
                    ty = a.ty + (b.ty - a.ty) * smoothT,
                    rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * smoothT,
                    scaleX = a.scaleX + (b.scaleX - a.scaleX) * smoothT,
                    scaleY = a.scaleY + (b.scaleY - a.scaleY) * smoothT
                )
            )
        }
        return AnimationPose(partTransforms = blended, name = "${from.name}->${to.name}")
    }
}

class AnimationDirector {
    var currentState: CharacterState = CharacterState.IDLE
        private set
    var previousState: CharacterState = CharacterState.IDLE
        private set
    var currentPriority: AnimationPriority = AnimationPriority.IDLE
        private set
    var stateElapsedSec: Float = 0f
        private set
    var transitionBlendAlpha: Float = 1f
        private set
    var anticipationPhase: Float = 0f
        private set
    var emotionTimeScale: Float = 1f
        private set

    fun setEmotionTimeScale(scale: Float) {
        emotionTimeScale = KinematicsSanitizer.sanitizeFloat(scale, 1f, 0.45f, 1.75f)
    }

    fun canTransitionTo(newState: CharacterState, newPriority: AnimationPriority): Boolean {
        if (newState == currentState) return true
        // Sleeping or active physics locks resist low-priority interruptions
        if ((currentState == CharacterState.FALLING || currentState == CharacterState.AIRBORNE || currentState == CharacterState.GLIDING) &&
            newState != CharacterState.LANDING &&
            newState != CharacterState.HANGING &&
            newState != CharacterState.CLIMBING &&
            newState != CharacterState.WALL_SLIDING &&
            newState != CharacterState.GLIDING &&
            newState != CharacterState.GRABBING &&
            newState != CharacterState.SLEEPING &&
            newPriority.level < AnimationPriority.CRITICAL.level
        ) {
            return false
        }
        if (newPriority.level >= currentPriority.level) return true
        if (currentState == CharacterState.JUMPING && (newState == CharacterState.FALLING || newState == CharacterState.AIRBORNE || newState == CharacterState.GLIDING)) return true
        if ((currentState == CharacterState.AIRBORNE || currentState == CharacterState.FALLING || currentState == CharacterState.GLIDING) && newState == CharacterState.LANDING) return true
        if (currentState == CharacterState.LANDING && stateElapsedSec >= 0.25f && newState == CharacterState.IDLE) return true
        if (currentState == CharacterState.REACTING && stateElapsedSec >= 0.9f && newState == CharacterState.IDLE) return true
        if ((currentState == CharacterState.CLIMBING || currentState == CharacterState.HANGING || currentState == CharacterState.WALL_SLIDING || currentState == CharacterState.GRABBING) &&
            (newState == CharacterState.IDLE || newState == CharacterState.LANDING || newState == CharacterState.FALLING)
        ) return true
        return false
    }

    fun transition(newState: CharacterState, newPriority: AnimationPriority): Boolean {
        if (canTransitionTo(newState, newPriority)) {
            if (currentState != newState) {
                previousState = currentState
                currentState = newState
                stateElapsedSec = 0f
                transitionBlendAlpha = 0f
                anticipationPhase = if (newState == CharacterState.JUMPING || newState == CharacterState.HOPPING || newState == CharacterState.RUNNING) 1f else 0f
            }
            currentPriority = if (newState == CharacterState.IDLE) AnimationPriority.IDLE else newPriority
            return true
        }
        return false
    }

    fun advanceTime(dtSec: Float) {
        val scaledDt = KinematicsSanitizer.sanitizeDt(dtSec, 0f, 0.1f) * emotionTimeScale
        stateElapsedSec += scaledDt
        transitionBlendAlpha = (transitionBlendAlpha + dtSec * 7.5f).coerceIn(0f, 1f)
        anticipationPhase = (anticipationPhase - dtSec * 6.5f).coerceAtLeast(0f)
        // Auto-settle transient LANDING / REACTING states smoothly into IDLE
        if (currentState == CharacterState.LANDING && stateElapsedSec >= 0.28f) {
            transition(CharacterState.IDLE, AnimationPriority.CRITICAL)
        } else if (currentState == CharacterState.REACTING && stateElapsedSec >= 1.1f) {
            transition(CharacterState.IDLE, AnimationPriority.CRITICAL)
        }
    }

    fun synchronizeWithPhysics(
        physics: PhysicsStepOutcome,
        climbingState: ClimbingState
    ) {
        when (climbingState) {
            ClimbingState.CLIMBING_VERTICAL, ClimbingState.CLIMBING_SIDEWAYS -> {
                transition(CharacterState.CLIMBING, AnimationPriority.CRITICAL)
                return
            }
            ClimbingState.WALL_SLIDING -> {
                transition(CharacterState.WALL_SLIDING, AnimationPriority.CRITICAL)
                return
            }
            ClimbingState.HANGING -> {
                transition(CharacterState.HANGING, AnimationPriority.CRITICAL)
                return
            }
            ClimbingState.PULLING_UP -> {
                transition(CharacterState.PULLING_UP, AnimationPriority.CRITICAL)
                return
            }
            ClimbingState.REACHING -> {
                transition(CharacterState.REACHING, AnimationPriority.REACTION)
            }
            ClimbingState.NONE -> {}
        }

        if (physics.landedThisFrame) {
            currentState = CharacterState.LANDING
            currentPriority = AnimationPriority.MOVEMENT
            stateElapsedSec = 0f
        } else if (!physics.isGrounded) {
            val targetAir = when {
                physics.velocity.vy < -15f && currentState == CharacterState.HOPPING -> CharacterState.HOPPING
                physics.velocity.vy < 0f -> CharacterState.JUMPING
                physics.velocity.vy > 720f -> CharacterState.GLIDING
                else -> CharacterState.FALLING
            }
            if (currentState != targetAir) {
                currentState = targetAir
                currentPriority = AnimationPriority.CRITICAL
                stateElapsedSec = 0f
            }
        } else {
            val speed = abs(physics.velocity.vx)
            when {
                physics.balanceStability < 0.45f -> transition(CharacterState.BALANCING, AnimationPriority.MOVEMENT)
                physics.recoveryOutcome.strategy != co.znxdnd.echotalk.companion.physics.RecoveryStrategy.NONE -> transition(CharacterState.RECOVERING_BALANCE, AnimationPriority.MOVEMENT)
                speed > 170f -> transition(CharacterState.RUNNING, AnimationPriority.MOVEMENT)
                speed > 12f -> {
                    if (currentState != CharacterState.TIPTOEING &&
                        currentState != CharacterState.SLIDING &&
                        currentState != CharacterState.HOPPING &&
                        currentState != CharacterState.APPROACHING &&
                        currentState != CharacterState.RETREATING
                    ) {
                        transition(CharacterState.WALKING, AnimationPriority.MOVEMENT)
                    }
                }
                abs(physics.angularYawVelDeg) > 45f && currentState == CharacterState.IDLE ->
                    transition(CharacterState.TURNING, AnimationPriority.MOVEMENT)
                currentState == CharacterState.FALLING || currentState == CharacterState.GLIDING ||
                    currentState == CharacterState.AIRBORNE || currentState == CharacterState.WALKING ||
                    currentState == CharacterState.RUNNING || currentState == CharacterState.SLIDING ||
                    currentState == CharacterState.TIPTOEING || currentState == CharacterState.HOPPING ||
                    currentState == CharacterState.BALANCING || currentState == CharacterState.WALL_SLIDING ||
                    currentState == CharacterState.RECOVERING_BALANCE || currentState == CharacterState.TURNING -> {
                    currentState = CharacterState.IDLE
                    currentPriority = AnimationPriority.IDLE
                    stateElapsedSec = 0f
                }
            }
        }
    }
}

class BehaviourEngine(
    val profile: BehaviourProfile = BehaviourProfile(),
    val director: AnimationDirector = AnimationDirector(),
    val blender: AnimationBlender = AnimationBlender()
) {
    private var idleTimerSec: Float = 0f
    private val random = Random(42)

    fun evaluateEvent(event: CharacterEvent): Pair<CharacterState, AnimationPriority> {
        return when (event) {
            is CharacterEvent.UserTap -> CharacterState.REACTING to AnimationPriority.REACTION
            is CharacterEvent.UserSwipe -> CharacterState.WALKING to AnimationPriority.MOVEMENT
            is CharacterEvent.SurfaceContact -> CharacterState.IDLE to AnimationPriority.IDLE
            is CharacterEvent.LostSupport -> CharacterState.FALLING to AnimationPriority.CRITICAL
            is CharacterEvent.LandingDetected -> CharacterState.LANDING to AnimationPriority.MOVEMENT
            is CharacterEvent.GrabbedSurface -> CharacterState.HANGING to AnimationPriority.CRITICAL
            is CharacterEvent.StartedClimbing -> CharacterState.CLIMBING to AnimationPriority.CRITICAL
            is CharacterEvent.AppBackgrounded -> CharacterState.SLEEPING to AnimationPriority.CRITICAL
            is CharacterEvent.AppForegrounded -> CharacterState.IDLE to AnimationPriority.CRITICAL
        }
    }

    fun handleEvent(event: CharacterEvent): Boolean {
        if (event is CharacterEvent.UserTap && random.nextFloat() > profile.reactionProbability) {
            return false
        }
        val (targetState, priority) = evaluateEvent(event)
        return director.transition(targetState, priority)
    }

    /**
     * Introduces controlled randomness during calm grounded IDLE periods without overriding
     * active physics states or higher-priority actions.
     */
    fun stepIdleBehaviour(dtSec: Float, isGrounded: Boolean) {
        director.advanceTime(dtSec)
        if (!isGrounded || director.currentState != CharacterState.IDLE) {
            idleTimerSec = 0f
            return
        }
        idleTimerSec += dtSec
        if (idleTimerSec >= profile.idleActionIntervalSec) {
            idleTimerSec = 0f
            val roll = random.nextFloat()
            if (roll < 0.25f) {
                director.transition(CharacterState.SITTING, AnimationPriority.IDLE)
            }
        }
    }

    fun generateTargetPose(state: CharacterState, phaseSec: Float): AnimationPose {
        val safePhase = KinematicsSanitizer.sanitizeFloat(phaseSec, 0f, -10_000f, 10_000f)
        val wave = sin(safePhase * 8f)
        val stride = sin(safePhase * 10f)
        return when (state) {
            CharacterState.WALKING, CharacterState.RUNNING, CharacterState.APPROACHING, CharacterState.RETREATING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -26f + abs(stride) * 2f, rotationDeg = if (state == CharacterState.RUNNING) 10f else if (state == CharacterState.RETREATING) -5f else 4f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = stride * 28f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = -stride * 28f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 6f, rotationDeg = -stride * 32f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = stride * 32f)
                )
            )
            CharacterState.OBSERVING, CharacterState.TURNING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -26f, rotationDeg = if (state == CharacterState.TURNING) 6f else 1.5f),
                    CharacterRig.PART_HEAD to RigTransform2D(ty = -4f, rotationDeg = if (state == CharacterState.OBSERVING) 5f else -4f)
                )
            )
            CharacterState.REACHING, CharacterState.HOLDING, CharacterState.PULLING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -25f, rotationDeg = if (state == CharacterState.PULLING) -12f else 8f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = -96f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = 28f)
                )
            )
            CharacterState.PULLING_UP -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -23f, rotationDeg = 14f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -14f, rotationDeg = -112f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -14f, rotationDeg = 112f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 4f, rotationDeg = -32f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 4f, rotationDeg = 32f)
                )
            )
            CharacterState.SWINGING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -26f, rotationDeg = wave * 12f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -14f, rotationDeg = -148f + wave * 10f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -14f, rotationDeg = 148f + wave * 10f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 6f, rotationDeg = wave * 24f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = wave * 20f)
                )
            )
            CharacterState.HOPPING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -28f - abs(wave) * 3f, rotationDeg = wave * 5f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -13f, rotationDeg = -75f + wave * 20f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -13f, rotationDeg = 75f - wave * 20f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 4f, rotationDeg = -22f + wave * 12f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 4f, rotationDeg = 22f - wave * 12f)
                )
            )
            CharacterState.SLIDING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -21f, rotationDeg = -14f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -15f, ty = -12f, rotationDeg = 42f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 15f, ty = -12f, rotationDeg = -52f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 6f, rotationDeg = -28f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = 34f)
                )
            )
            CharacterState.TIPTOEING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -28f + abs(stride) * 1.2f, rotationDeg = 5f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = 30f + stride * 12f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = -30f - stride * 12f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 5f, rotationDeg = -stride * 18f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 5f, rotationDeg = stride * 18f)
                )
            )
            CharacterState.STRETCHING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_ROOT to RigTransform2D(scaleX = 0.94f, scaleY = 1.07f),
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -28f, rotationDeg = -5f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -14f, rotationDeg = -142f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -14f, rotationDeg = 142f)
                )
            )
            CharacterState.PEEKING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(tx = 4f, ty = -24f, rotationDeg = 12f),
                    CharacterRig.PART_HEAD to RigTransform2D(tx = 3f, ty = -4f, rotationDeg = 11f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = 40f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = -85f)
                )
            )
            CharacterState.TWIRLING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -27f, rotationDeg = wave * 12f, scaleX = 0.85f + abs(wave) * 0.25f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = -85f + wave * 18f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = 85f - wave * 18f)
                )
            )
            CharacterState.BALANCING, CharacterState.RECOVERING_BALANCE -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -25f, rotationDeg = wave * 14f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -15f, ty = -12f, rotationDeg = -88f - wave * 24f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 15f, ty = -12f, rotationDeg = 88f - wave * 24f),
                    CharacterRig.PART_HEAD to RigTransform2D(ty = -4f, rotationDeg = -wave * 8f)
                )
            )
            CharacterState.WALL_SLIDING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -25f, rotationDeg = 7f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -14f, rotationDeg = -132f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -13f, rotationDeg = 74f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 5f, rotationDeg = -22f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = 14f)
                )
            )
            CharacterState.CLIMBING, CharacterState.HANGING, CharacterState.GRABBING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -14f, rotationDeg = -135f + wave * 18f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -14f, rotationDeg = 135f - wave * 18f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 6f, rotationDeg = wave * 16f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = -wave * 16f)
                )
            )
            CharacterState.GLIDING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -27f, rotationDeg = wave * 5f),
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -15f, ty = -13f, rotationDeg = -102f + wave * 12f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 15f, ty = -13f, rotationDeg = 102f - wave * 12f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 6f, rotationDeg = 12f + wave * 6f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 6f, rotationDeg = -12f - wave * 6f)
                )
            )
            CharacterState.FALLING, CharacterState.AIRBORNE, CharacterState.JUMPING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_LEFT_ARM to RigTransform2D(tx = -14f, ty = -12f, rotationDeg = -110f + wave * 15f),
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = 110f - wave * 15f),
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -26f, rotationDeg = wave * 4f)
                )
            )
            CharacterState.LANDING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_ROOT to RigTransform2D(scaleX = 1.12f, scaleY = 0.88f),
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -22f, rotationDeg = 6f)
                )
            )
            CharacterState.SITTING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -18f, rotationDeg = 4f),
                    CharacterRig.PART_LEFT_LEG to RigTransform2D(tx = -6f, ty = 8f, rotationDeg = -45f + wave * 14f),
                    CharacterRig.PART_RIGHT_LEG to RigTransform2D(tx = 6f, ty = 8f, rotationDeg = -45f - wave * 14f)
                )
            )
            CharacterState.SLEEPING, CharacterState.LYING_DOWN -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_TORSO to RigTransform2D(ty = -20f, rotationDeg = 5f),
                    CharacterRig.PART_HEAD to RigTransform2D(ty = -2f, rotationDeg = 14f)
                )
            )
            CharacterState.REACTING -> AnimationPose(
                name = state.name,
                partTransforms = mapOf(
                    CharacterRig.PART_RIGHT_ARM to RigTransform2D(tx = 14f, ty = -12f, rotationDeg = 125f + wave * 28f),
                    CharacterRig.PART_HEAD to RigTransform2D(ty = -4f, rotationDeg = wave * 8f)
                )
            )
            else -> AnimationPose(name = state.name)
        }
    }
}

enum class ActivityState {
    IDLE,
    EXPLORING,
    PLAYING_OBJECT,
    INTERACTING_UI,
    SITTING,
    RESTING,
    SLEEPING,
    WAKING_UP,
    CLIMBING,
    HANGING,
    FALLING,
    WATCHING_ACTIVITY,
    MOVING_TO_LOCATION,
    STRETCHING
}

data class ActivityTransition(
    val from: ActivityState,
    val to: ActivityState,
    val accepted: Boolean,
    val reason: String = ""
)

class BehaviourInterruptHandler {
    fun shouldInterruptForUser(
        userInteractingWithCharacter: Boolean,
        userTouchedActiveUiTarget: Boolean
    ): Boolean = userInteractingWithCharacter || userTouchedActiveUiTarget

    fun resolveInterruptedActivity(
        current: ActivityState,
        isGrounded: Boolean,
        isClimbing: Boolean
    ): ActivityState {
        return when {
            isClimbing -> ActivityState.CLIMBING
            !isGrounded -> ActivityState.FALLING
            else -> ActivityState.WATCHING_ACTIVITY
        }
    }
}

class AnimationRecoveryController(
    private val blender: AnimationBlender = AnimationBlender()
) {
    private var recoveringFromPose: AnimationPose? = null
    private var recoveryProgress: Float = 1f

    fun beginRecovery(interruptedPose: AnimationPose) {
        recoveringFromPose = interruptedPose
        recoveryProgress = 0f
    }

    fun stepRecovery(targetPose: AnimationPose, dtSec: Float): AnimationPose {
        val from = recoveringFromPose ?: return targetPose
        recoveryProgress = (recoveryProgress + dtSec * 4.5f).coerceAtMost(1f)
        val blended = blender.blend(from, targetPose, recoveryProgress)
        if (recoveryProgress >= 1f) {
            recoveringFromPose = null
        }
        return blended
    }

    fun isRecovering(): Boolean = recoveringFromPose != null && recoveryProgress < 1f
}

fun ActivityState.isCompatibleWithPhysics(
    isGrounded: Boolean,
    climbingState: ClimbingState
): Boolean {
    if (climbingState != ClimbingState.NONE) {
        return this == ActivityState.CLIMBING ||
            this == ActivityState.HANGING ||
            this == ActivityState.IDLE
    }
    if (!isGrounded) {
        return this == ActivityState.FALLING ||
            this == ActivityState.CLIMBING ||
            this == ActivityState.HANGING ||
            this == ActivityState.IDLE ||
            this == ActivityState.EXPLORING ||
            this == ActivityState.MOVING_TO_LOCATION
    }
    return true
}

fun ActivityState.toCharacterState(): CharacterState = when (this) {
    ActivityState.EXPLORING, ActivityState.MOVING_TO_LOCATION -> CharacterState.WALKING
    ActivityState.PLAYING_OBJECT, ActivityState.INTERACTING_UI -> CharacterState.REACTING
    ActivityState.SITTING -> CharacterState.SITTING
    ActivityState.RESTING -> CharacterState.IDLE
    ActivityState.STRETCHING -> CharacterState.STRETCHING
    ActivityState.SLEEPING -> CharacterState.SLEEPING
    ActivityState.WAKING_UP -> CharacterState.REACTING
    ActivityState.CLIMBING -> CharacterState.CLIMBING
    ActivityState.HANGING -> CharacterState.HANGING
    ActivityState.FALLING -> CharacterState.FALLING
    ActivityState.WATCHING_ACTIVITY, ActivityState.IDLE -> CharacterState.IDLE
}
