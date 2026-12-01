package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.ClothingRigPose
import co.znxdnd.echotalk.companion.rig.HairRigPose
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Guards every companion math, physics, and rendering value against NaN, +-Infinity,
 * divide-by-zero, and degenerate screen rectangles before Compose or Physics integrates them.
 */
object KinematicsSanitizer {

    fun sanitizeFloat(
        value: Float,
        fallback: Float = 0f,
        min: Float = -10_000f,
        max: Float = 10_000f
    ): Float {
        if (!value.isFinite()) return fallback.coerceIn(min, max)
        return value.coerceIn(min, max)
    }

    fun sanitizeDt(dtSec: Float, min: Float = 0.001f, max: Float = 0.045f): Float {
        if (!dtSec.isFinite()) return min
        return dtSec.coerceIn(min, max)
    }

    fun safeDivide(numerator: Float, denominator: Float, fallback: Float = 0f): Float {
        if (!numerator.isFinite() || !denominator.isFinite() || abs(denominator) < 1e-5f) {
            return fallback
        }
        val res = numerator / denominator
        return if (res.isFinite()) res else fallback
    }

    fun sanitizeOffset(
        offset: Offset,
        minX: Float = -20_000f,
        maxX: Float = 20_000f,
        minY: Float = -20_000f,
        maxY: Float = 20_000f,
        fallback: Offset = Offset.Zero
    ): Offset {
        val x = if (offset.x.isFinite()) offset.x.coerceIn(minX, maxX) else fallback.x
        val y = if (offset.y.isFinite()) offset.y.coerceIn(minY, maxY) else fallback.y
        return Offset(x, y)
    }

    fun isValidRect(rect: Rect, minSizePx: Float = 2f): Boolean {
        return rect.left.isFinite() &&
            rect.top.isFinite() &&
            rect.right.isFinite() &&
            rect.bottom.isFinite() &&
            rect.width >= minSizePx &&
            rect.height >= minSizePx
    }

    fun sanitizeRect(rect: Rect, minSizePx: Float = 2f): Rect? {
        if (!rect.left.isFinite() || !rect.top.isFinite() || !rect.right.isFinite() || !rect.bottom.isFinite()) {
            return null
        }
        if (rect.width < minSizePx || rect.height < minSizePx) return null
        return rect
    }

    fun clampNormalizedAnchorX(x: Float, fallback: Float = 0.88f): Float =
        sanitizeFloat(x, fallback, 0.08f, 0.92f)

    fun clampNormalizedAnchorY(y: Float, fallback: Float = 0.78f): Float =
        sanitizeFloat(y, fallback, 0.14f, 0.92f)

    fun sanitizeTransform(transform: RigTransform2D): RigTransform2D {
        return RigTransform2D(
            tx = sanitizeFloat(transform.tx, 0f, -2000f, 2000f),
            ty = sanitizeFloat(transform.ty, 0f, -2000f, 2000f),
            rotationDeg = sanitizeFloat(transform.rotationDeg, 0f, -360f, 360f),
            scaleX = sanitizeFloat(transform.scaleX, 1f, 0.25f, 3.0f),
            scaleY = sanitizeFloat(transform.scaleY, 1f, 0.25f, 3.0f)
        )
    }

    fun sanitizeLimb(limb: LimbRigPose): LimbRigPose = LimbRigPose(
        upperDeg = sanitizeFloat(limb.upperDeg, 0f, -180f, 180f),
        lowerDeg = sanitizeFloat(limb.lowerDeg, 0f, -170f, 170f),
        extremityDeg = sanitizeFloat(limb.extremityDeg, 0f, -120f, 120f),
        liftY = sanitizeFloat(limb.liftY, 0f, -24f, 24f)
    )

    fun sanitizeHand(hand: HandRigPose): HandRigPose = HandRigPose(
        poseType = hand.poseType,
        openness = sanitizeFloat(hand.openness, 0.7f, 0f, 1f),
        grabAmount = sanitizeFloat(hand.grabAmount, 0f, 0f, 1f),
        thumbCurl = sanitizeFloat(hand.thumbCurl, 0.24f, 0f, 1f),
        indexCurl = sanitizeFloat(hand.indexCurl, 0.18f, 0f, 1f),
        middleCurl = sanitizeFloat(hand.middleCurl, 0.22f, 0f, 1f),
        ringCurl = sanitizeFloat(hand.ringCurl, 0.28f, 0f, 1f),
        pinkyCurl = sanitizeFloat(hand.pinkyCurl, 0.36f, 0f, 1f),
        fingerSpread = sanitizeFloat(hand.fingerSpread, 0.35f, 0f, 1f),
        palmFacing = sanitizeFloat(hand.palmFacing, 0.2f, -1f, 1f)
    )

    fun sanitizePose(pose: CharacterRigPose): CharacterRigPose = pose.copy(
        rootX = sanitizeFloat(pose.rootX, 0f, -80f, 80f),
        rootY = sanitizeFloat(pose.rootY, 0f, -80f, 60f),
        rootTiltDeg = sanitizeFloat(pose.rootTiltDeg, 0f, -360f, 360f),
        squashX = sanitizeFloat(pose.squashX, 1f, 0.75f, 1.32f),
        stretchY = sanitizeFloat(pose.stretchY, 1f, 0.75f, 1.32f),
        groundShadowScale = sanitizeFloat(pose.groundShadowScale, 1f, 0.35f, 1.5f),
        groundShadowAlpha = sanitizeFloat(pose.groundShadowAlpha, 0.28f, 0f, 0.65f),
        pelvisY = sanitizeFloat(pose.pelvisY, 0f, -20f, 20f),
        torsoLeanDeg = sanitizeFloat(pose.torsoLeanDeg, 0f, -38f, 38f),
        torsoTwistX = sanitizeFloat(pose.torsoTwistX, 0f, -1.2f, 1.2f),
        breathChestScaleY = sanitizeFloat(pose.breathChestScaleY, 1f, 0.85f, 1.15f),
        shoulderBounceY = sanitizeFloat(pose.shoulderBounceY, 0f, -12f, 12f),
        leftArm = sanitizeLimb(pose.leftArm),
        rightArm = sanitizeLimb(pose.rightArm),
        leftHand = sanitizeHand(pose.leftHand),
        rightHand = sanitizeHand(pose.rightHand),
        leftLeg = sanitizeLimb(pose.leftLeg),
        rightLeg = sanitizeLimb(pose.rightLeg),
        headOffsetX = sanitizeFloat(pose.headOffsetX, 0f, -20f, 20f),
        headOffsetY = sanitizeFloat(pose.headOffsetY, 0f, -20f, 20f),
        headTiltDeg = sanitizeFloat(pose.headTiltDeg, 0f, -38f, 38f),
        headNodDeg = sanitizeFloat(pose.headNodDeg, 0f, -25f, 25f),
        headTurnRatio = sanitizeFloat(pose.headTurnRatio, 0f, -1f, 1f),
        eyeLookX = sanitizeFloat(pose.eyeLookX, 0f, -1.3f, 1.3f),
        eyeLookY = sanitizeFloat(pose.eyeLookY, 0f, -1.2f, 1.2f),
        blinkClosure = sanitizeFloat(pose.blinkClosure, 0f, 0f, 1f),
        hair = HairRigPose(
            backMassOffsetX = sanitizeFloat(pose.hair.backMassOffsetX, 0f, -14f, 14f),
            backMassOffsetY = sanitizeFloat(pose.hair.backMassOffsetY, 0f, -14f, 14f),
            backMassTiltDeg = sanitizeFloat(pose.hair.backMassTiltDeg, 0f, -25f, 25f),
            topCurlsOffsetX = sanitizeFloat(pose.hair.topCurlsOffsetX, 0f, -12f, 12f),
            topCurlsOffsetY = sanitizeFloat(pose.hair.topCurlsOffsetY, 0f, -12f, 12f),
            topCurlsBounceScale = sanitizeFloat(pose.hair.topCurlsBounceScale, 1f, 0.82f, 1.2f),
            leftCurlsOffsetX = sanitizeFloat(pose.hair.leftCurlsOffsetX, 0f, -10f, 10f),
            leftCurlsOffsetY = sanitizeFloat(pose.hair.leftCurlsOffsetY, 0f, -10f, 10f),
            leftCurlsRotDeg = sanitizeFloat(pose.hair.leftCurlsRotDeg, 0f, -28f, 28f),
            rightCurlsOffsetX = sanitizeFloat(pose.hair.rightCurlsOffsetX, 0f, -10f, 10f),
            rightCurlsOffsetY = sanitizeFloat(pose.hair.rightCurlsOffsetY, 0f, -10f, 10f),
            rightCurlsRotDeg = sanitizeFloat(pose.hair.rightCurlsRotDeg, 0f, -28f, 28f),
            frontBangsOffsetX = sanitizeFloat(pose.hair.frontBangsOffsetX, 0f, -8f, 8f),
            frontBangsOffsetY = sanitizeFloat(pose.hair.frontBangsOffsetY, 0f, -5f, 3.2f),
            frontBangsTiltDeg = sanitizeFloat(pose.hair.frontBangsTiltDeg, 0f, -18f, 18f)
        ),
        clothing = ClothingRigPose(
            hoodieHemLagY = sanitizeFloat(pose.clothing.hoodieHemLagY, 0f, -10f, 10f),
            hoodieHemSwayDeg = sanitizeFloat(pose.clothing.hoodieHemSwayDeg, 0f, -20f, 20f),
            hoodieFoldCompression = sanitizeFloat(pose.clothing.hoodieFoldCompression, 0f, 0f, 1.2f),
            leftDrawstringDeg = sanitizeFloat(pose.clothing.leftDrawstringDeg, 0f, -35f, 35f),
            rightDrawstringDeg = sanitizeFloat(pose.clothing.rightDrawstringDeg, 0f, -35f, 35f),
            hoodRimLiftY = sanitizeFloat(pose.clothing.hoodRimLiftY, 0f, -8f, 8f)
        ),
        sleepCueIntensity = sanitizeFloat(pose.sleepCueIntensity, 0f, 0f, 1f),
        excitementSparkleIntensity = sanitizeFloat(pose.excitementSparkleIntensity, 0f, 0f, 1f),
        heartCueIntensity = sanitizeFloat(pose.heartCueIntensity, 0f, 0f, 1f),
        musicCueIntensity = sanitizeFloat(pose.musicCueIntensity, 0f, 0f, 1f),
        chestWave0 = sanitizeFloat(pose.chestWave0, 0.45f, 0.15f, 1.35f),
        chestWave1 = sanitizeFloat(pose.chestWave1, 1.00f, 0.15f, 1.35f),
        chestWave2 = sanitizeFloat(pose.chestWave2, 0.68f, 0.15f, 1.35f),
        chestWave3 = sanitizeFloat(pose.chestWave3, 0.85f, 0.15f, 1.35f),
        speedMagnitudePx = sanitizeFloat(pose.speedMagnitudePx, 0f, 0f, 2500f),
        landingImpactKick = sanitizeFloat(pose.landingImpactKick, 0f, 0f, 1.5f),
        voiceActivity = sanitizeFloat(pose.voiceActivity, 0f, 0f, 1f)
    )
}

enum class RecoveryAction {
    NONE,
    HOP_OVER_OBSTACLE,
    ABORT_BLOCKED_TARGET,
    GLIDE_TO_SAFE_SUPPORT,
    RESET_NON_FINITE_KINEMATICS
}

data class SafetyAssessment(
    val action: RecoveryAction = RecoveryAction.NONE,
    val reason: String = "",
    val suggestedSafePoint: Offset? = null,
    val hopDirectionX: Float = 1f
)

/**
 * Runtime self-healing watchdog that monitors companion kinematics, detects stuck approach loops,
 * ping-pong oscillation, prolonged freefalls, or corrupt NaN states, and executes non-jarring
 * recovery actions (hop-over obstacle, abort target, glide onto nearest safe surface, or soft reset).
 */
class SafetyWatchdog {
    var faultCount: Int = 0
        private set
    var recoveryCount: Int = 0
        private set
    var lastRecoveryReason: String = ""
        private set

    private var driveStuckAccumSec: Float = 0f
    private var lastSampleX: Float = Float.NaN
    private var lastSampleY: Float = Float.NaN
    private var airborneDurationSec: Float = 0f
    private var climbStuckSec: Float = 0f
    private var lastDriveSign: Float = 0f
    private var oscillationFlipCount: Int = 0
    private var oscillationWindowSec: Float = 0f

    fun recordFault(reason: String) {
        faultCount++
        lastRecoveryReason = reason
    }

    fun resetTracking() {
        driveStuckAccumSec = 0f
        airborneDurationSec = 0f
        climbStuckSec = 0f
        lastDriveSign = 0f
        oscillationFlipCount = 0
        oscillationWindowSec = 0f
        lastSampleX = Float.NaN
        lastSampleY = Float.NaN
    }

    fun evaluate(
        dtSec: Float,
        x: Float,
        y: Float,
        viewportW: Float,
        viewportH: Float,
        desiredMoveX: Float,
        isGrounded: Boolean,
        isClimbing: Boolean,
        surfaceRegistry: SurfaceRegistry
    ): SafetyAssessment {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec)

        // 1. Corrupt non-finite kinematics -> immediate safe self-heal
        if (!x.isFinite() || !y.isFinite() || !desiredMoveX.isFinite()) {
            faultCount++
            recoveryCount++
            lastRecoveryReason = "non_finite_kinematics"
            resetTracking()
            val safeSpot = surfaceRegistry.findNearestSafePlatform(
                x = if (viewportW.isFinite() && viewportW > 10f) viewportW * 0.5f else 200f,
                y = if (viewportH.isFinite() && viewportH > 10f) viewportH * 0.72f else 520f,
                viewportW = if (viewportW.isFinite() && viewportW > 10f) viewportW else 420f,
                viewportH = if (viewportH.isFinite() && viewportH > 10f) viewportH else 860f
            )
            return SafetyAssessment(
                action = RecoveryAction.RESET_NON_FINITE_KINEMATICS,
                reason = "non_finite_kinematics",
                suggestedSafePoint = safeSpot
            )
        }

        // 2. Out-of-viewport escape or prolonged ungrounded freefall (> 2.3s)
        if (!isGrounded && !isClimbing) {
            airborneDurationSec += safeDt
        } else {
            airborneDurationSec = 0f
        }
        val outOfViewportBottom = viewportH > 40f && y > viewportH + 40f
        val outOfViewportTop = viewportH > 40f && y < -40f
        if (airborneDurationSec > 2.3f || outOfViewportBottom || outOfViewportTop) {
            recoveryCount++
            airborneDurationSec = 0f
            lastRecoveryReason = if (outOfViewportBottom || outOfViewportTop) "out_of_viewport" else "prolonged_freefall"
            val safeSpot = surfaceRegistry.findNearestSafePlatform(x, y.coerceIn(80f, viewportH.coerceAtLeast(160f) - 24f), viewportW, viewportH)
            return SafetyAssessment(
                action = RecoveryAction.GLIDE_TO_SAFE_SUPPORT,
                reason = lastRecoveryReason,
                suggestedSafePoint = safeSpot
            )
        }

        // 3. Prolonged climb hang stall
        if (isClimbing) {
            climbStuckSec += safeDt
            if (climbStuckSec > 6.5f) {
                recoveryCount++
                climbStuckSec = 0f
                lastRecoveryReason = "climb_timeout"
                return SafetyAssessment(
                    action = RecoveryAction.ABORT_BLOCKED_TARGET,
                    reason = "climb_timeout"
                )
            }
        } else {
            climbStuckSec = 0f
        }

        // 4. Ping-pong oscillation detection (rapid sign flips within 1.4s window)
        val driveSign = if (abs(desiredMoveX) > 0.12f) sign(desiredMoveX) else 0f
        if (oscillationWindowSec > 0f) {
            oscillationWindowSec -= safeDt
            if (oscillationWindowSec <= 0f) oscillationFlipCount = 0
        }
        if (driveSign != 0f && lastDriveSign != 0f && driveSign != lastDriveSign) {
            oscillationFlipCount++
            oscillationWindowSec = 1.4f
            if (oscillationFlipCount >= 4) {
                oscillationFlipCount = 0
                recoveryCount++
                lastRecoveryReason = "direction_oscillation"
                return SafetyAssessment(
                    action = RecoveryAction.ABORT_BLOCKED_TARGET,
                    reason = "direction_oscillation"
                )
            }
        }
        if (driveSign != 0f) lastDriveSign = driveSign

        // 5. Wall / ledge stuck detection while actively driving horizontally
        if (lastSampleX.isFinite() && lastSampleY.isFinite() && abs(desiredMoveX) > 0.12f && isGrounded && !isClimbing) {
            val netDist = hypot(x - lastSampleX, y - lastSampleY)
            if (netDist < 1.2f * (safeDt / 0.016f).coerceAtLeast(0.5f)) {
                driveStuckAccumSec += safeDt
                if (driveStuckAccumSec > 0.85f) {
                    driveStuckAccumSec = 0f
                    recoveryCount++
                    lastRecoveryReason = "wall_or_obstacle_stuck"
                    return SafetyAssessment(
                        action = RecoveryAction.HOP_OVER_OBSTACLE,
                        reason = "wall_or_obstacle_stuck",
                        hopDirectionX = if (driveSign != 0f) driveSign else 1f
                    )
                }
            } else {
                driveStuckAccumSec = (driveStuckAccumSec - safeDt * 0.5f).coerceAtLeast(0f)
            }
        } else {
            driveStuckAccumSec = 0f
        }

        lastSampleX = x
        lastSampleY = y
        return SafetyAssessment()
    }
}

fun SurfaceRegistry.findNearestSafePlatform(
    x: Float,
    y: Float,
    viewportW: Float,
    viewportH: Float
): Offset {
    val safeW = if (viewportW.isFinite() && viewportW > 60f) viewportW else 420f
    val safeH = if (viewportH.isFinite() && viewportH > 120f) viewportH else 860f
    val walkable = getWalkableSurfaces().filter { s ->
        KinematicsSanitizer.isValidRect(s.bounds, minSizePx = 36f) &&
            s.bounds.top in (safeH * 0.14f)..(safeH * 0.94f)
    }
    val best = walkable.minByOrNull { s ->
        val cx = x.coerceIn(s.bounds.left + 16f, (s.bounds.right - 16f).coerceAtLeast(s.bounds.left + 16f))
        hypot(cx - x, s.bounds.top - y)
    }
    return if (best != null) {
        val clampedX = x.coerceIn(best.bounds.left + 18f, (best.bounds.right - 18f).coerceAtLeast(best.bounds.left + 18f))
        Offset(clampedX.coerceIn(safeW * 0.08f, safeW * 0.92f), best.bounds.top)
    } else {
        Offset(x.coerceIn(safeW * 0.14f, safeW * 0.86f), safeH * 0.78f)
    }
}
