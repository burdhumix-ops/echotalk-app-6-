package co.znxdnd.echotalk.companion.reflex

import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.physics.ClimbingStepResult
import co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome
import co.znxdnd.echotalk.companion.physics.RecoveryStrategy
import kotlin.math.abs

enum class ReflexType {
    NONE,
    BALANCE,
    GRIP,
    FALLING,
    CONTACT,
    MOVEMENT
}

data class ReflexConfiguration(
    val balanceStabilityThreshold: Float = 0.42f,
    val fallingSpeedThreshold: Float = 180f,
    val hardContactImpactThreshold: Float = 260f,
    val gripStrengthWarningThreshold: Float = 0.30f,
    val stepBlockSpeedThreshold: Float = 45f,
    val cooldownSec: Float = 0.28f
)

data class ReflexCommand(
    val type: ReflexType = ReflexType.NONE,
    val active: Boolean = false,
    val priority: Int = 0,
    val correctiveVx: Float = 0f,
    val correctiveVy: Float = 0f,
    val counterbalanceLeanDeg: Float = 0f,
    val armBraceBoost: Float = 0f,
    val gripStabilizeBoost: Float = 0f,
    val overrideState: CharacterState? = null,
    val expressionHint: FacialExpression? = null
)

/**
 * Low-level reactive reflexes executing every fast physics frame (priority-gated)
 * to catch falls, prevent slips, brace on contact, and stabilize balance before slow reasoning runs.
 */
class ReflexController(
    val config: ReflexConfiguration = ReflexConfiguration()
) {
    private val lastTriggeredAt = FloatArray(ReflexType.entries.size) { -10f }
    private var clockSec: Float = 0f

    fun evaluate(
        dtSec: Float,
        physics: PhysicsStepOutcome,
        climbing: ClimbingStepResult,
        supportLostTriggered: Boolean = false,
        nearEdgeSlipping: Boolean = false
    ): ReflexCommand {
        clockSec += dtSec.coerceIn(0.001f, 0.05f)
        val isClimbingActive = climbing.state != co.znxdnd.echotalk.companion.physics.ClimbingState.NONE

        // 1. Highest priority: Falling / Sudden support loss
        if (supportLostTriggered || (!physics.isGrounded && !isClimbingActive && physics.velocity.vy > config.fallingSpeedThreshold)) {
            mark(ReflexType.FALLING)
            val braceLean = (-physics.velocity.vx * 0.05f).coerceIn(-16f, 16f)
            return ReflexCommand(
                type = ReflexType.FALLING,
                active = true,
                priority = 5,
                correctiveVx = -physics.velocity.vx * 0.08f,
                counterbalanceLeanDeg = braceLean,
                armBraceBoost = 1.0f,
                overrideState = CharacterState.FALLING,
                expressionHint = FacialExpression.SURPRISED
            )
        }

        // 2. Climb grip loss / wall slip
        if (climbing.releasedToFall || (isClimbingActive && climbing.climbStability < config.gripStrengthWarningThreshold)) {
            mark(ReflexType.GRIP)
            return ReflexCommand(
                type = ReflexType.GRIP,
                active = true,
                priority = 4,
                correctiveVy = -95f,
                gripStabilizeBoost = 1.0f,
                armBraceBoost = 0.7f,
                overrideState = CharacterState.HANGING,
                expressionHint = FacialExpression.SURPRISED
            )
        }

        // 3. Hard contact landing absorption
        if (physics.landedThisFrame && physics.impactSpeed > config.hardContactImpactThreshold) {
            mark(ReflexType.CONTACT)
            return ReflexCommand(
                type = ReflexType.CONTACT,
                active = true,
                priority = 4,
                counterbalanceLeanDeg = 10f,
                armBraceBoost = 0.65f,
                overrideState = CharacterState.LANDING,
                expressionHint = if (physics.impactSpeed > 440f) FacialExpression.SURPRISED else FacialExpression.NEUTRAL
            )
        }

        // 4. Balance recovery / edge wobble
        if (physics.isGrounded && (physics.balanceStability < config.balanceStabilityThreshold ||
                physics.recoveryOutcome.strategy != RecoveryStrategy.NONE || nearEdgeSlipping)
        ) {
            mark(ReflexType.BALANCE)
            val counterVx = if (abs(physics.velocity.vx) > 4f) -physics.velocity.vx * 0.25f else 0f
            return ReflexCommand(
                type = ReflexType.BALANCE,
                active = true,
                priority = 3,
                correctiveVx = counterVx,
                counterbalanceLeanDeg = (-physics.velocity.vx * 0.07f).coerceIn(-15f, 15f),
                armBraceBoost = 0.5f,
                overrideState = if (physics.recoveryOutcome.strategy != RecoveryStrategy.NONE) {
                    CharacterState.RECOVERING_BALANCE
                } else {
                    CharacterState.BALANCING
                },
                expressionHint = FacialExpression.CONFUSED
            )
        }

        // 5. Sudden boundary wall / obstacle deflection movement reflex
        val hitWall = physics.contactResult.leftWallSurface != null || physics.contactResult.rightWallSurface != null
        if (hitWall && abs(physics.velocity.vx) > config.stepBlockSpeedThreshold) {
            mark(ReflexType.MOVEMENT)
            return ReflexCommand(
                type = ReflexType.MOVEMENT,
                active = true,
                priority = 2,
                correctiveVx = -physics.velocity.vx * 0.45f,
                counterbalanceLeanDeg = if (physics.velocity.vx > 0f) -8f else 8f,
                overrideState = CharacterState.RECOVERING
            )
        }

        return ReflexCommand()
    }

    private fun mark(type: ReflexType) {
        lastTriggeredAt[type.ordinal] = clockSec
    }

    fun wasRecentlyTriggered(type: ReflexType, windowSec: Float = 0.5f): Boolean =
        (clockSec - lastTriggeredAt[type.ordinal]) <= windowSec
}

class ReflexSystem(
    val controller: ReflexController = ReflexController()
) {
    var lastCommand: ReflexCommand = ReflexCommand()
        private set

    fun step(
        dtSec: Float,
        physics: PhysicsStepOutcome,
        climbing: ClimbingStepResult,
        supportLostTriggered: Boolean = false,
        nearEdgeSlipping: Boolean = false
    ): ReflexCommand {
        lastCommand = controller.evaluate(
            dtSec = dtSec,
            physics = physics,
            climbing = climbing,
            supportLostTriggered = supportLostTriggered,
            nearEdgeSlipping = nearEdgeSlipping
        )
        return lastCommand
    }
}
