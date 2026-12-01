package co.znxdnd.echotalk.companion.physics

import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.rig.ClothingRigPose
import co.znxdnd.echotalk.companion.rig.HairRigPose
import kotlin.math.abs

/**
 * Lightweight critically/under-damped 1D harmonic spring oscillator with velocity
 * clamping and NaN/Infinity self-healing. Drives organic overshoot and settling without
 * jitter or runaway instability.
 */
class DampedSpring1D(
    initialValue: Float = 0f,
    private val maxDisplacement: Float = 24f,
    private val maxVelocity: Float = 220f
) {
    var value: Float = initialValue
        private set
    var velocity: Float = 0f
        private set

    fun impulse(dv: Float) {
        if (!dv.isFinite()) return
        velocity = (velocity + dv).coerceIn(-maxVelocity, maxVelocity)
    }

    fun snap(target: Float) {
        value = if (target.isFinite()) target.coerceIn(-maxDisplacement, maxDisplacement) else 0f
        velocity = 0f
    }

    fun step(target: Float, dtSec: Float, omega: Float, dampingRatio: Float): Float {
        if (!target.isFinite() || !dtSec.isFinite() || dtSec <= 0f) return value
        val safeDt = dtSec.coerceIn(0.001f, 0.035f)
        val displacement = value - target
        val accel = -(omega * omega) * displacement - (2f * dampingRatio * omega) * velocity
        velocity = (velocity + accel * safeDt).coerceIn(-maxVelocity, maxVelocity)
        value = (value + velocity * safeDt).coerceIn(-maxDisplacement, maxDisplacement)
        if (!value.isFinite() || !velocity.isFinite()) {
            value = 0f
            velocity = 0f
        }
        // Settle tiny micro-tremors to zero for crisp resting stillness
        if (abs(value - target) < 0.002f && abs(velocity) < 0.02f) {
            value = target
            velocity = 0f
        }
        return value
    }
}

/**
 * Computes coordinated secondary motion (hair curl inertia, hoodie hem & drawstring sway,
 * and squash-and-stretch impulse response) from primary skeleton velocities and accelerations.
 */
class SecondaryPhysicsController(
    private var config: CompanionConfig = CompanionConfig()
) {
    // Head velocity/inertia springs
    private val headLagX = DampedSpring1D(maxDisplacement = 10f)
    private val headLagY = DampedSpring1D(maxDisplacement = 10f)

    // Layered hair curl cluster springs (distinct omegas prevent synchronized robotic motion)
    private val hairTopY = DampedSpring1D(maxDisplacement = 8f)
    private val hairTopX = DampedSpring1D(maxDisplacement = 8f)
    private val hairBackX = DampedSpring1D(maxDisplacement = 9f)
    private val hairBackY = DampedSpring1D(maxDisplacement = 9f)
    private val hairLeftRot = DampedSpring1D(maxDisplacement = 18f)
    private val hairRightRot = DampedSpring1D(maxDisplacement = 18f)
    private val hairFrontY = DampedSpring1D(maxDisplacement = 4.2f) // Clamped strictly so bangs never block eyes
    private val hairFrontX = DampedSpring1D(maxDisplacement = 5f)

    // Clothing secondary springs (oversized hoodie hem & drawstrings)
    private val hoodieHemY = DampedSpring1D(maxDisplacement = 5.5f)
    private val hoodieSwayDeg = DampedSpring1D(maxDisplacement = 12f)
    private val cordLeftDeg = DampedSpring1D(maxDisplacement = 24f)
    private val cordRightDeg = DampedSpring1D(maxDisplacement = 24f)

    // Squash & stretch secondary spring (delta around 0f -> scale = 1 + delta)
    private val squashDelta = DampedSpring1D(maxDisplacement = 0.22f, maxVelocity = 6f)

    private var prevRootX = 0f
    private var prevRootY = 0f
    private var prevHeadTilt = 0f
    private var hasPrevSample = false

    fun updateConfig(newConfig: CompanionConfig) {
        config = newConfig
    }

    /**
     * Applies an instantaneous physical velocity kick (e.g., jump takeoff, landing impact, tap bounce).
     */
    fun applyImpulse(
        verticalVel: Float = 0f,
        horizontalVel: Float = 0f,
        squashKick: Float = 0f
    ) {
        hairTopY.impulse(verticalVel * 0.45f)
        hairBackY.impulse(verticalVel * 0.55f)
        hairFrontY.impulse(verticalVel * 0.25f)
        hoodieHemY.impulse(verticalVel * 0.35f)

        hairTopX.impulse(horizontalVel * 0.35f)
        hairBackX.impulse(horizontalVel * 0.5f)
        hairLeftRot.impulse(-horizontalVel * 0.9f)
        hairRightRot.impulse(-horizontalVel * 0.8f)
        cordLeftDeg.impulse(-horizontalVel * 1.4f + verticalVel * 0.4f)
        cordRightDeg.impulse(-horizontalVel * 1.25f - verticalVel * 0.35f)

        squashDelta.impulse(squashKick)
    }

    fun resetToRest() {
        listOf(
            headLagX, headLagY, hairTopY, hairTopX, hairBackX, hairBackY,
            hairLeftRot, hairRightRot, hairFrontY, hairFrontX,
            hoodieHemY, hoodieSwayDeg, cordLeftDeg, cordRightDeg, squashDelta
        ).forEach { it.snap(0f) }
        hasPrevSample = false
    }

    data class SecondaryMotionResult(
        val headInertiaX: Float,
        val headInertiaY: Float,
        val hair: HairRigPose,
        val clothing: ClothingRigPose,
        val squashScaleX: Float,
        val stretchScaleY: Float
    )

    fun step(
        dtSec: Float,
        rootX: Float,
        rootY: Float,
        headTiltDeg: Float,
        torsoLeanDeg: Float,
        isLiteMode: Boolean
    ): SecondaryMotionResult {
        if (isLiteMode) {
            // Smoothly settle springs without heavy per-cluster oscillation in Lite/Reduced Motion mode
            val quickDt = dtSec.coerceAtLeast(0.016f)
            val sq = squashDelta.step(0f, quickDt, 22f, 0.85f)
            return SecondaryMotionResult(
                headInertiaX = 0f,
                headInertiaY = 0f,
                hair = HairRigPose(
                    leftCurlsRotDeg = headTiltDeg * 0.12f,
                    rightCurlsRotDeg = headTiltDeg * 0.12f
                ),
                clothing = ClothingRigPose(
                    hoodieHemSwayDeg = torsoLeanDeg * 0.15f
                ),
                squashScaleX = (1f - sq * 0.65f).coerceIn(0.84f, 1.18f),
                stretchScaleY = (1f + sq).coerceIn(0.84f, 1.20f)
            )
        }

        val safeDt = dtSec.coerceIn(0.004f, 0.035f)
        val vx = if (hasPrevSample) ((rootX - prevRootX) / safeDt).coerceIn(-120f, 120f) else 0f
        val vy = if (hasPrevSample) ((rootY - prevRootY) / safeDt).coerceIn(-140f, 140f) else 0f
        val vTilt = if (hasPrevSample) ((headTiltDeg - prevHeadTilt) / safeDt).coerceIn(-160f, 160f) else 0f
        prevRootX = rootX
        prevRootY = rootY
        prevHeadTilt = headTiltDeg
        hasPrevSample = true

        val hOmega = config.hairSpringOmega
        val hZeta = config.hairSpringDamping
        val cOmega = config.clothingSpringOmega
        val cZeta = config.clothingSpringDamping

        val hLagX = headLagX.step((-vx * 0.03f).coerceIn(-4f, 4f), safeDt, 14f, 0.72f)
        val hLagY = headLagY.step((-vy * 0.03f).coerceIn(-4f, 4f), safeDt, 14f, 0.72f)

        // Hair targets lag behind opposite velocity + gravity pull when tilted
        val topX = hairTopX.step((-vx * 0.055f + headTiltDeg * 0.08f).coerceIn(-6f, 6f), safeDt, hOmega * 0.96f, hZeta)
        val topY = hairTopY.step((-vy * 0.045f).coerceIn(-6f, 6f), safeDt, hOmega, hZeta * 0.95f)
        val backX = hairBackX.step((-vx * 0.07f - torsoLeanDeg * 0.08f).coerceIn(-7f, 7f), safeDt, hOmega * 0.85f, hZeta * 0.92f)
        val backY = hairBackY.step((-vy * 0.06f).coerceIn(-7f, 7f), safeDt, hOmega * 0.88f, hZeta)
        val leftR = hairLeftRot.step((headTiltDeg * 0.25f - vTilt * 0.03f - vx * 0.06f).coerceIn(-14f, 14f), safeDt, hOmega * 0.92f, hZeta)
        val rightR = hairRightRot.step((headTiltDeg * 0.25f - vTilt * 0.025f - vx * 0.055f).coerceIn(-14f, 14f), safeDt, hOmega * 1.04f, hZeta * 1.04f)
        // Strict collision boundary on front bangs: never drop more than 2.8f onto eyes
        val frontY = hairFrontY.step((-vy * 0.028f).coerceIn(-3.5f, 2.8f), safeDt, hOmega * 1.12f, hZeta * 1.08f).coerceIn(-3.6f, 2.8f)
        val frontX = hairFrontX.step((-vx * 0.035f + headTiltDeg * 0.05f).coerceIn(-4f, 4f), safeDt, hOmega * 1.08f, hZeta)

        // Clothing springs (hoodie hem & drawstrings)
        val hemY = hoodieHemY.step((-vy * 0.04f).coerceIn(-4.5f, 4.5f), safeDt, cOmega, cZeta)
        val swayDeg = hoodieSwayDeg.step((-vx * 0.06f - torsoLeanDeg * 0.3f).coerceIn(-10f, 10f), safeDt, cOmega * 0.92f, cZeta)
        val cordL = cordLeftDeg.step((-vx * 0.10f - torsoLeanDeg * 0.65f + headTiltDeg * 0.15f).coerceIn(-20f, 20f), safeDt, cOmega * 0.82f, cZeta * 0.84f)
        val cordR = cordRightDeg.step((-vx * 0.09f - torsoLeanDeg * 0.65f + headTiltDeg * 0.15f).coerceIn(-20f, 20f), safeDt, cOmega * 0.78f, cZeta * 0.88f)

        val sq = squashDelta.step(0f, safeDt, config.squashSpringOmega, config.squashSpringDamping)
        val stretchY = (1f + sq).coerceIn(0.84f, 1.18f)
        val squashX = (1f - sq * 0.72f).coerceIn(0.85f, 1.18f)

        return SecondaryMotionResult(
            headInertiaX = hLagX,
            headInertiaY = hLagY,
            hair = HairRigPose(
                backMassOffsetX = backX,
                backMassOffsetY = backY,
                backMassTiltDeg = (backX * 0.6f).coerceIn(-8f, 8f),
                topCurlsOffsetX = topX,
                topCurlsOffsetY = topY,
                topCurlsBounceScale = (1f - topY * 0.012f).coerceIn(0.92f, 1.10f),
                leftCurlsOffsetX = topX * 0.55f,
                leftCurlsOffsetY = topY * 0.65f,
                leftCurlsRotDeg = leftR,
                rightCurlsOffsetX = topX * 0.55f,
                rightCurlsOffsetY = topY * 0.65f,
                rightCurlsRotDeg = rightR,
                frontBangsOffsetX = frontX,
                frontBangsOffsetY = frontY,
                frontBangsTiltDeg = frontX * 0.8f
            ),
            clothing = ClothingRigPose(
                hoodieHemLagY = hemY,
                hoodieHemSwayDeg = swayDeg,
                hoodieFoldCompression = (abs(sq) * 2.5f).coerceIn(0f, 1f),
                leftDrawstringDeg = cordL,
                rightDrawstringDeg = cordR,
                hoodRimLiftY = topY * 0.35f
            ),
            squashScaleX = squashX,
            stretchScaleY = stretchY
        )
    }
}
