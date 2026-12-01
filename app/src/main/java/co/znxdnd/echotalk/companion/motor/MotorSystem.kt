package co.znxdnd.echotalk.companion.motor

import co.znxdnd.echotalk.companion.animation.BodyLanguageFrame
import co.znxdnd.echotalk.companion.behavior.BehaviorActionType
import co.znxdnd.echotalk.companion.behavior.BehaviorCandidate
import co.znxdnd.echotalk.companion.behavior.toCharacterState
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.reflex.ReflexCommand
import kotlin.math.abs

data class MotorAction(
    val desiredCharacterState: CharacterState,
    val moveDirectionX: Float = 0f,
    val speedScale: Float = 1f,
    val jumpImpulseVy: Float = 0f,
    val armReachProgress: Float = 0f,
    val climbIntentUp: Float = 0f,
    val lookOffsetX: Float = 0f,
    val lookOffsetY: Float = 0f,
    val isReflexOverride: Boolean = false
)

data class MotorPlan(
    val action: MotorAction,
    val targetX: Float? = null,
    val targetY: Float? = null
)

class MotorPlanner {
    fun plan(
        behavior: BehaviorCandidate,
        reflex: ReflexCommand,
        characterX: Float,
        characterY: Float,
        bodyLanguage: BodyLanguageFrame
    ): MotorPlan {
        if (reflex.active && reflex.priority >= 3) {
            return MotorPlan(
                action = MotorAction(
                    desiredCharacterState = reflex.overrideState ?: CharacterState.RECOVERING_BALANCE,
                    moveDirectionX = (reflex.correctiveVx / 140f).coerceIn(-1f, 1f),
                    speedScale = 1.0f,
                    jumpImpulseVy = reflex.correctiveVy,
                    armReachProgress = reflex.armBraceBoost.coerceIn(0f, 1f),
                    isReflexOverride = true
                )
            )
        }

        val dx = if (behavior.targetX != null) behavior.targetX - characterX else 0f
        val dy = if (behavior.targetY != null) behavior.targetY - characterY else 0f
        val dirX = when {
            abs(dx) > 16f -> if (dx > 0f) 1f else -1f
            else -> 0f
        }

        val baseState = behavior.action.toCharacterState()
        val motorAction = when (behavior.action) {
            BehaviorActionType.APPROACH, BehaviorActionType.WALK, BehaviorActionType.EXPLORE, BehaviorActionType.RETURN ->
                MotorAction(
                    desiredCharacterState = baseState,
                    moveDirectionX = if (dirX != 0f) dirX else 0.65f,
                    speedScale = bodyLanguage.speedScale,
                    lookOffsetX = dirX * 0.55f
                )
            BehaviorActionType.RUN ->
                MotorAction(
                    desiredCharacterState = CharacterState.RUNNING,
                    moveDirectionX = if (dirX != 0f) dirX else 1f,
                    speedScale = (bodyLanguage.speedScale * 1.45f).coerceIn(0.8f, 1.9f),
                    lookOffsetX = dirX * 0.7f
                )
            BehaviorActionType.RETREAT ->
                MotorAction(
                    desiredCharacterState = CharacterState.RETREATING,
                    moveDirectionX = if (dirX != 0f) -dirX else -0.7f,
                    speedScale = (bodyLanguage.speedScale * 0.9f),
                    lookOffsetX = dirX * 0.4f
                )
            BehaviorActionType.JUMP ->
                MotorAction(
                    desiredCharacterState = CharacterState.JUMPING,
                    moveDirectionX = dirX * 0.5f,
                    jumpImpulseVy = -340f
                )
            BehaviorActionType.CLIMB ->
                MotorAction(
                    desiredCharacterState = CharacterState.CLIMBING,
                    climbIntentUp = -1f,
                    armReachProgress = 0.85f
                )
            BehaviorActionType.REACH, BehaviorActionType.INTERACT ->
                MotorAction(
                    desiredCharacterState = baseState,
                    armReachProgress = 0.92f,
                    lookOffsetX = (dx / 120f).coerceIn(-0.85f, 0.85f),
                    lookOffsetY = (dy / 120f).coerceIn(-0.75f, 0.75f)
                )
            BehaviorActionType.OBSERVE, BehaviorActionType.INVESTIGATE ->
                MotorAction(
                    desiredCharacterState = baseState,
                    lookOffsetX = (dx / 120f).coerceIn(-0.85f, 0.85f),
                    lookOffsetY = (dy / 120f).coerceIn(-0.75f, 0.75f)
                )
            else ->
                MotorAction(
                    desiredCharacterState = baseState,
                    speedScale = bodyLanguage.speedScale
                )
        }

        return MotorPlan(action = motorAction, targetX = behavior.targetX, targetY = behavior.targetY)
    }
}

class MotorCoordination(
    private val planner: MotorPlanner = MotorPlanner()
) {
    var currentPlan: MotorPlan = MotorPlan(MotorAction(CharacterState.IDLE))
        private set

    fun coordinate(
        behavior: BehaviorCandidate,
        reflex: ReflexCommand,
        characterX: Float,
        characterY: Float,
        bodyLanguage: BodyLanguageFrame
    ): MotorPlan {
        currentPlan = planner.plan(behavior, reflex, characterX, characterY, bodyLanguage)
        return currentPlan
    }
}

/**
 * Translates high-level cognitive choices + fast reflex interrupts into unified motor commands.
 */
class MotorSystem(
    val coordination: MotorCoordination = MotorCoordination()
) {
    val activeAction: MotorAction get() = coordination.currentPlan.action

    fun step(
        behavior: BehaviorCandidate,
        reflex: ReflexCommand,
        characterX: Float,
        characterY: Float,
        bodyLanguage: BodyLanguageFrame
    ): MotorPlan = coordination.coordinate(behavior, reflex, characterX, characterY, bodyLanguage)
}
