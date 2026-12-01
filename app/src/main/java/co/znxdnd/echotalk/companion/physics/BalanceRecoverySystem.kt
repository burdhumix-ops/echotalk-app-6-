package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.sign

enum class RecoveryStrategy {
    NONE,
    TORSO_COUNTERWEIGHT,
    CORRECTIVE_STEP,
    ARM_WINDMILL_CATCH,
    CROUCH_LOWER_COM,
    SLIP_RECOVERY_DROP
}

data class SupportPolygon(
    val minX: Float,
    val maxX: Float,
    val centerX: Float,
    val supportWidth: Float,
    val hasLeftFoot: Boolean,
    val hasRightFoot: Boolean,
    val hasHandSupport: Boolean
)

data class BalanceAssessment(
    val stabilityScore: Float = 1.0f, // 1.0 = rock solid, <0.55 = wobbling, <0.2 = falling
    val comWorldX: Float = 0f,
    val comMarginPx: Float = 20f,
    val edgeOverhangRatio: Float = 0f,
    val overturnMoment: Float = 0f,
    val torsoCounterweightDeg: Float = 0f,
    val correctiveStepImpulseX: Float = 0f,
    val armCounterbalanceReach: Float = 0f,
    val requiresRecovery: Boolean = false,
    val criticalLossOfBalance: Boolean = false,
    val supportPolygon: SupportPolygon = SupportPolygon(0f, 0f, 0f, 24f, true, true, false)
)

data class RecoveryOutcome(
    val strategy: RecoveryStrategy = RecoveryStrategy.NONE,
    val appliedImpulseX: Float = 0f,
    val appliedImpulseY: Float = 0f,
    val torsoLeanCorrectionDeg: Float = 0f,
    val recoveryCrouchAmount: Float = 0f,
    val armWindmillIntensity: Float = 0f,
    val triggerSlipFall: Boolean = false
)

/**
 * Evaluates full-body balance by comparing Center of Mass (CoM) projection, horizontal momentum,
 * and surface friction against the active foot/hand support polygon.
 */
class BalanceController {

    fun evaluateBalance(
        characterX: Float,
        characterY: Float,
        velocityX: Float,
        velocityY: Float,
        body: CollisionBody,
        standingSurface: SurfaceData?,
        overhangRatio: Float,
        leftHandAnchor: Offset? = null,
        rightHandAnchor: Offset? = null,
        externalReactionForceX: Float = 0f,
        postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING
    ): BalanceAssessment {
        val safeX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeVx = KinematicsSanitizer.sanitizeFloat(velocityX, 0f, -1200f, 1200f)
        val halfFootStance = body.width * 0.42f

        val rawLeftFoot = safeX - halfFootStance
        val rawRightFoot = safeX + halfFootStance

        val (polyMinX, polyMaxX) = if (standingSurface != null) {
            val sLeft = standingSurface.bounds.left
            val sRight = standingSurface.bounds.right
            val clippedL = rawLeftFoot.coerceIn(sLeft, sRight)
            val clippedR = rawRightFoot.coerceIn(sLeft, sRight)
            val minSupport = minOf(clippedL, clippedR)
            val maxSupport = maxOf(clippedL, clippedR)
            val finalMin = if (leftHandAnchor != null) minOf(minSupport, leftHandAnchor.x) else minSupport
            val finalMax = if (rightHandAnchor != null) maxOf(maxSupport, rightHandAnchor.x) else maxSupport
            finalMin to finalMax
        } else {
            val handMin = minOf(leftHandAnchor?.x ?: safeX, rightHandAnchor?.x ?: safeX)
            val handMax = maxOf(leftHandAnchor?.x ?: safeX, rightHandAnchor?.x ?: safeX)
            handMin to handMax
        }

        val hasHands = leftHandAnchor != null || rightHandAnchor != null
        val supportWidth = (polyMaxX - polyMinX).coerceAtLeast(2f)
        val polyCenterX = (polyMinX + polyMaxX) * 0.5f

        val postureHeightRatio = when (postureMode) {
            PhysicalPostureMode.CROUCHING -> 0.72f
            PhysicalPostureMode.SITTING -> 0.58f
            PhysicalPostureMode.LYING_DOWN -> 0.35f
            else -> 1.0f
        }

        // Dynamic CoM leads horizontal velocity slightly + reacts to external pull/push forces
        val comLeadX = (safeVx * 0.032f + (externalReactionForceX * 0.0045f).coerceIn(-10f, 10f)) * postureHeightRatio
        val comWorldX = safeX + comLeadX

        val leftDist = comWorldX - polyMinX
        val rightDist = polyMaxX - comWorldX
        val comMarginPx = minOf(leftDist, rightDist)

        val friction = standingSurface?.material?.friction ?: 0.8f
        val slipFactor = (1.15f - friction).coerceIn(0.15f, 0.95f)
        val normMargin = (comMarginPx / (halfFootStance.coerceAtLeast(8f))).coerceIn(-1.5f, 1.5f)
        val overhangPenalty = overhangRatio.coerceIn(0f, 1f) * 0.65f * postureHeightRatio
        val overturnMoment = (((comWorldX - polyCenterX) / (supportWidth * 0.5f).coerceAtLeast(4f)) +
            safeVx * 0.0018f * slipFactor) * postureHeightRatio

        val rawStability = when {
            standingSurface == null && !hasHands -> 1.0f // Pure airborne flight is governed by ballistic arc
            else -> (0.55f + normMargin * 0.48f - overhangPenalty - abs(overturnMoment) * 0.14f)
                .coerceIn(0.05f, 1.0f)
        }

        val requiresRecovery = (standingSurface != null) && (rawStability < 0.64f || comMarginPx < 2.5f)
        val criticalLoss = (standingSurface != null) && !hasHands &&
            (comMarginPx < -body.width * 0.20f || (comMarginPx < -1.0f && rawStability < 0.22f))

        // Torso pitches smoothly opposite the overturn direction to bring CoM back over support
        val cwSign = -(sign(overturnMoment).takeIf { abs(overturnMoment) > 0.08f } ?: 0f)
        val counterweightDeg = if (standingSurface != null) {
            (cwSign * (1f - rawStability) * 24f).coerceIn(-18f, 18f)
        } else {
            (-safeVx * 0.035f - velocityY * 0.015f).coerceIn(-16f, 16f)
        }

        val correctiveImpulseX = if (requiresRecovery && !criticalLoss) {
            val backTowardSafeCenter = polyCenterX - comWorldX
            sign(backTowardSafeCenter) * (1f - rawStability) * 180f
        } else {
            0f
        }

        return BalanceAssessment(
            stabilityScore = rawStability,
            comWorldX = comWorldX,
            comMarginPx = comMarginPx,
            edgeOverhangRatio = overhangRatio.coerceIn(0f, 1f),
            overturnMoment = KinematicsSanitizer.sanitizeFloat(overturnMoment, 0f, -3f, 3f),
            torsoCounterweightDeg = KinematicsSanitizer.sanitizeFloat(counterweightDeg, 0f, -20f, 20f),
            correctiveStepImpulseX = KinematicsSanitizer.sanitizeFloat(correctiveImpulseX, 0f, -260f, 260f),
            armCounterbalanceReach = if (standingSurface != null && rawStability < 0.72f) {
                ((0.72f - rawStability) / 0.52f).coerceIn(0f, 1f)
            } else {
                0f
            },
            requiresRecovery = requiresRecovery,
            criticalLossOfBalance = criticalLoss,
            supportPolygon = SupportPolygon(
                minX = polyMinX,
                maxX = polyMaxX,
                centerX = polyCenterX,
                supportWidth = supportWidth,
                hasLeftFoot = standingSurface != null && rawLeftFoot >= standingSurface.bounds.left - 2f,
                hasRightFoot = standingSurface != null && rawRightFoot <= standingSurface.bounds.right + 2f,
                hasHandSupport = hasHands
            )
        )
    }
}

/**
 * Generates plausible physical balance recoveries (corrective step, counterweight lean,
 * arm windmill stabilization, crouch CoM drop, or controlled slip/fall when unrecoverable).
 */
class RecoveryController {
    private var recoveryCooldownSec: Float = 0f

    fun evaluateRecovery(
        dtSec: Float,
        assessment: BalanceAssessment,
        isGrounded: Boolean,
        isClimbingOrHanging: Boolean,
        currentGripStamina: Float = 1f,
        hasHorizontalDrive: Boolean = false
    ): RecoveryOutcome {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        if (recoveryCooldownSec > 0f) {
            recoveryCooldownSec = (recoveryCooldownSec - safeDt).coerceAtLeast(0f)
        }

        if (isClimbingOrHanging) {
            if (currentGripStamina <= 0.14f) {
                return RecoveryOutcome(
                    strategy = RecoveryStrategy.SLIP_RECOVERY_DROP,
                    armWindmillIntensity = 0.85f,
                    triggerSlipFall = currentGripStamina <= 0.02f
                )
            }
            return RecoveryOutcome(strategy = RecoveryStrategy.NONE)
        }

        if (!isGrounded) {
            return RecoveryOutcome(
                strategy = RecoveryStrategy.NONE,
                torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg * 0.5f
            )
        }

        if (assessment.criticalLossOfBalance && !hasHorizontalDrive) {
            recoveryCooldownSec = 0.35f
            val pushOffDir = sign(assessment.overturnMoment).takeIf { it != 0f } ?: 1f
            return RecoveryOutcome(
                strategy = RecoveryStrategy.SLIP_RECOVERY_DROP,
                appliedImpulseX = pushOffDir * 52f,
                appliedImpulseY = -20f,
                torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg,
                armWindmillIntensity = 1.0f,
                triggerSlipFall = true
            )
        }

        if (!assessment.requiresRecovery) {
            return RecoveryOutcome(strategy = RecoveryStrategy.NONE)
        }

        return when {
            assessment.stabilityScore < 0.38f && !hasHorizontalDrive && recoveryCooldownSec <= 0f -> {
                recoveryCooldownSec = 0.28f
                RecoveryOutcome(
                    strategy = RecoveryStrategy.CORRECTIVE_STEP,
                    appliedImpulseX = assessment.correctiveStepImpulseX,
                    torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg,
                    recoveryCrouchAmount = 0.35f,
                    armWindmillIntensity = assessment.armCounterbalanceReach
                )
            }
            assessment.edgeOverhangRatio in 0.25f..0.75f && assessment.stabilityScore in 0.38f..0.58f -> {
                RecoveryOutcome(
                    strategy = RecoveryStrategy.CROUCH_LOWER_COM,
                    appliedImpulseX = assessment.correctiveStepImpulseX * 0.25f,
                    torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg * 0.8f,
                    recoveryCrouchAmount = 0.55f,
                    armWindmillIntensity = assessment.armCounterbalanceReach * 0.7f
                )
            }
            assessment.stabilityScore < 0.52f -> {
                RecoveryOutcome(
                    strategy = RecoveryStrategy.ARM_WINDMILL_CATCH,
                    appliedImpulseX = assessment.correctiveStepImpulseX * 0.35f,
                    torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg,
                    recoveryCrouchAmount = 0.22f,
                    armWindmillIntensity = assessment.armCounterbalanceReach
                )
            }
            else -> {
                RecoveryOutcome(
                    strategy = RecoveryStrategy.TORSO_COUNTERWEIGHT,
                    torsoLeanCorrectionDeg = assessment.torsoCounterweightDeg,
                    recoveryCrouchAmount = 0.10f,
                    armWindmillIntensity = assessment.armCounterbalanceReach * 0.5f
                )
            }
        }
    }
}
