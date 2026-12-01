package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.engine.MoodState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sin

/**
 * Computed kinematic motion of a registered UI surface across frames.
 */
data class SurfaceMotion(
    val vx: Float = 0f,
    val vy: Float = 0f,
    val ax: Float = 0f,
    val ay: Float = 0f,
    val deltaX: Float = 0f,
    val deltaY: Float = 0f
) {
    val speedPxPerSec: Float get() = hypot(vx, vy)
    val accelMagnitude: Float get() = hypot(ax, ay)
    val isScrolling: Boolean get() = speedPxPerSec >= 18f || accelMagnitude >= 90f

    companion object {
        val ZERO = SurfaceMotion()
    }
}

enum class FrictionGripOutcome {
    HOLD_FOOTING,
    SLIP,
    STUMBLE,
    TUMBLE,
    THROWN_OFF
}

data class FrictionGripResult(
    val outcome: FrictionGripOutcome = FrictionGripOutcome.HOLD_FOOTING,
    val carryFactorX: Float = 1f,
    val carryFactorY: Float = 1f,
    val slipVelocityX: Float = 0f,
    val slipVelocityY: Float = 0f,
    val angularTumbleVelDeg: Float = 0f,
    val pitchKickDeg: Float = 0f,
    val rollKickDeg: Float = 0f,
    val landingSquashKick: Float = 0f,
    val overloadRatio: Float = 0f
) {
    val lostFooting: Boolean
        get() = outcome == FrictionGripOutcome.STUMBLE ||
            outcome == FrictionGripOutcome.TUMBLE ||
            outcome == FrictionGripOutcome.THROWN_OFF
}

enum class FastFlingResultType {
    NONE,
    CLING_AND_HOLD,
    KNOCKED_OFF
}

data class FastFlingResult(
    val type: FastFlingResultType = FastFlingResultType.NONE,
    val releaseVx: Float = 0f,
    val releaseVy: Float = 0f,
    val angularTumbleVelDeg: Float = 0f,
    val pendulumKickDegPerSec: Float = 0f,
    val staminaDrain: Float = 0f
)

enum class ScrollReactionAction {
    WAITING_REACTION,
    KEEP_RIDING,
    CLIMB_UP,
    CLIMB_DOWN,
    DROP_AND_LAND,
    SLIP_DOWN,
    CLING_HOLD,
    OFFSCREEN_RECOVER_IDLE
}

data class ScrollDecisionResult(
    val action: ScrollReactionAction = ScrollReactionAction.KEEP_RIDING,
    val targetSurfaceId: String? = null,
    val targetPoint: Offset? = null,
    val moveDirectionX: Float = 0f,
    val moveDirectionY: Float = 0f,
    val maxClimbSpeedPx: Float = 48f,
    val isUnhurriedRoute: Boolean = true,
    val reason: String = "steady"
)

data class PendulumStepResult(
    val angleDeg: Float,
    val angularVelDeg: Float
)

/**
 * Pure, deterministic scrolling physics, friction breakaway, pendulum excitation,
 * stamina dynamics, human reaction timing, predictive keep-up planning, and off-screen safety math.
 */
object ScrollPhysicsMath {
    const val MAX_SURFACE_SPEED_PX = 2800f
    const val MAX_SURFACE_ACCEL_PX = 22_000f
    const val MIN_REACTION_DELAY_SEC = 0.30f
    const val MAX_REACTION_DELAY_SEC = 0.90f
    const val LOW_STAMINA_CLIMB_THRESHOLD = 0.28f
    const val UNHURRIED_MAX_CLIMB_SPEED_PX = 64f

    fun computeSurfaceMotion(
        prevBounds: Rect,
        nextBounds: Rect,
        prevVx: Float,
        prevVy: Float,
        dtSec: Float
    ): SurfaceMotion {
        if (!KinematicsSanitizer.isValidRect(prevBounds, 1f) ||
            !KinematicsSanitizer.isValidRect(nextBounds, 1f) ||
            !dtSec.isFinite() || dtSec <= 1e-4f
        ) {
            return SurfaceMotion.ZERO
        }
        val safeDt = dtSec.coerceIn(0.002f, 0.1f)
        val dx = KinematicsSanitizer.sanitizeFloat(
            ((nextBounds.left - prevBounds.left) + (nextBounds.right - prevBounds.right)) * 0.5f,
            0f,
            -600f,
            600f
        )
        val dy = KinematicsSanitizer.sanitizeFloat(
            nextBounds.top - prevBounds.top,
            0f,
            -600f,
            600f
        )
        val vx = KinematicsSanitizer.sanitizeFloat(dx / safeDt, 0f, -MAX_SURFACE_SPEED_PX, MAX_SURFACE_SPEED_PX)
        val vy = KinematicsSanitizer.sanitizeFloat(dy / safeDt, 0f, -MAX_SURFACE_SPEED_PX, MAX_SURFACE_SPEED_PX)
        val safePrevVx = KinematicsSanitizer.sanitizeFloat(prevVx, 0f, -MAX_SURFACE_SPEED_PX, MAX_SURFACE_SPEED_PX)
        val safePrevVy = KinematicsSanitizer.sanitizeFloat(prevVy, 0f, -MAX_SURFACE_SPEED_PX, MAX_SURFACE_SPEED_PX)
        val ax = KinematicsSanitizer.sanitizeFloat((vx - safePrevVx) / safeDt, 0f, -MAX_SURFACE_ACCEL_PX, MAX_SURFACE_ACCEL_PX)
        val ay = KinematicsSanitizer.sanitizeFloat((vy - safePrevVy) / safeDt, 0f, -MAX_SURFACE_ACCEL_PX, MAX_SURFACE_ACCEL_PX)
        return SurfaceMotion(
            vx = vx,
            vy = vy,
            ax = ax,
            ay = ay,
            deltaX = dx,
            deltaY = dy
        )
    }

    /**
     * Evaluates static friction footing against platform acceleration and shear speed.
     * In screen coordinates +Y is downward, so positive [SurfaceMotion.ay] reduces normal force N = m(g - ay).
     */
    fun evaluateStaticFriction(
        surfaceMotion: SurfaceMotion,
        material: SurfaceMaterial,
        massKg: Float = 1.0f,
        gravity: Float = 980f,
        staminaRatio: Float = 1.0f,
        postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING,
        characterVx: Float = 0f,
        isLeaningOnly: Boolean = false
    ): FrictionGripResult {
        val safeMass = KinematicsSanitizer.sanitizeFloat(massKg, 1f, 0.4f, 10f)
        val safeGravity = KinematicsSanitizer.sanitizeFloat(gravity, 980f, 100f, 3000f)
        val safeFriction = KinematicsSanitizer.sanitizeFloat(material.friction, 0.8f, 0.05f, 1.2f)
        val safeStamina = KinematicsSanitizer.sanitizeFloat(staminaRatio, 1f, 0f, 1f)
        val safeCharVx = KinematicsSanitizer.sanitizeFloat(characterVx, 0f, -1500f, 1500f)

        val postureGripMul = when (postureMode) {
            PhysicalPostureMode.CROUCHING -> 1.24f
            PhysicalPostureMode.SITTING -> 1.15f
            PhysicalPostureMode.LYING_DOWN -> 1.10f
            else -> 1.0f
        }
        val leanMul = if (isLeaningOnly) 0.78f else 1.0f
        val staminaMul = 0.52f + 0.48f * safeStamina
        val effectiveMu = (safeFriction * postureGripMul * leanMul * staminaMul).coerceIn(0.05f, 1.65f)

        // Floor accelerates downward faster than gravity -> normal force drops to zero -> loses contact
        val normalAccel = (safeGravity - surfaceMotion.ay).coerceAtLeast(0f)
        if (normalAccel <= 28f) {
            val inheritVx = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vx * 0.65f + safeCharVx * 0.35f, 0f, -460f, 460f)
            val inheritVy = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vy * 0.42f - 40f, -40f, -380f, 360f)
            return FrictionGripResult(
                outcome = FrictionGripOutcome.THROWN_OFF,
                carryFactorX = 0f,
                carryFactorY = 0f,
                slipVelocityX = inheritVx,
                slipVelocityY = inheritVy,
                angularTumbleVelDeg = (inheritVx * 0.65f).coerceIn(-320f, 320f),
                pitchKickDeg = -14f,
                rollKickDeg = (sign(inheritVx) * 18f),
                overloadRatio = 3.0f
            )
        }

        val massFactor = (0.94f + 0.06f * safeMass).coerceIn(0.9f, 1.35f)
        val maxStaticAccel = (effectiveMu * normalAccel * massFactor).coerceAtLeast(35f)

        val opposingSpeedX = if (abs(safeCharVx) > 20f && sign(safeCharVx) != sign(surfaceMotion.vx)) {
            abs(safeCharVx) * 0.8f
        } else {
            0f
        }
        val highSpeedWindShear = ((surfaceMotion.speedPxPerSec - 480f).coerceAtLeast(0f) * 1.15f) * (1.28f - safeFriction).coerceIn(0.2f, 1.1f)
        val shearDemandAccel = abs(surfaceMotion.ax) + abs(surfaceMotion.ay) * 0.35f + opposingSpeedX + highSpeedWindShear
        val overload = shearDemandAccel / maxStaticAccel

        val landingComp = if (surfaceMotion.ay < -280f) {
            (surfaceMotion.ay / 1600f).coerceIn(-0.95f, -0.15f)
        } else {
            0f
        }

        val accelDirX = when {
            abs(surfaceMotion.ax) > 10f -> -sign(surfaceMotion.ax)
            abs(surfaceMotion.vx) > 10f -> -sign(surfaceMotion.vx)
            else -> 1f
        }

        return when {
            overload <= 1.0f -> FrictionGripResult(
                outcome = FrictionGripOutcome.HOLD_FOOTING,
                carryFactorX = 1.0f,
                carryFactorY = 1.0f,
                landingSquashKick = landingComp,
                overloadRatio = overload
            )
            overload <= 1.38f -> {
                val slipMag = ((overload - 1.0f) * 145f * (1.2f - safeFriction).coerceIn(0.2f, 1.0f))
                    .coerceIn(18f, 140f)
                FrictionGripResult(
                    outcome = FrictionGripOutcome.SLIP,
                    carryFactorX = 0.48f,
                    carryFactorY = 1.0f,
                    slipVelocityX = accelDirX * slipMag,
                    slipVelocityY = 0f,
                    rollKickDeg = accelDirX * 10f,
                    landingSquashKick = landingComp,
                    overloadRatio = overload
                )
            }
            overload <= 1.88f -> {
                val stumbleVx = KinematicsSanitizer.sanitizeFloat(
                    surfaceMotion.vx * 0.45f + accelDirX * 115f,
                    0f,
                    -320f,
                    320f
                )
                FrictionGripResult(
                    outcome = FrictionGripOutcome.STUMBLE,
                    carryFactorX = 0.25f,
                    carryFactorY = 0.72f,
                    slipVelocityX = stumbleVx,
                    slipVelocityY = (-55f - (overload - 1.38f) * 80f).coerceIn(-160f, -30f),
                    angularTumbleVelDeg = accelDirX * 135f,
                    pitchKickDeg = 14f,
                    rollKickDeg = accelDirX * 16f,
                    overloadRatio = overload
                )
            }
            overload <= 2.45f -> {
                val tumbleVx = KinematicsSanitizer.sanitizeFloat(
                    surfaceMotion.vx * 0.58f + accelDirX * 165f,
                    0f,
                    -420f,
                    420f
                )
                val tumbleVy = KinematicsSanitizer.sanitizeFloat(
                    surfaceMotion.vy * 0.40f - 115f,
                    -115f,
                    -360f,
                    240f
                )
                FrictionGripResult(
                    outcome = FrictionGripOutcome.TUMBLE,
                    carryFactorX = 0f,
                    carryFactorY = 0f,
                    slipVelocityX = tumbleVx,
                    slipVelocityY = tumbleVy,
                    angularTumbleVelDeg = accelDirX * 260f,
                    pitchKickDeg = 18f,
                    rollKickDeg = accelDirX * 22f,
                    overloadRatio = overload
                )
            }
            else -> {
                val thrownVx = KinematicsSanitizer.sanitizeFloat(
                    surfaceMotion.vx * 0.68f + accelDirX * 140f,
                    0f,
                    -480f,
                    480f
                )
                val thrownVy = KinematicsSanitizer.sanitizeFloat(
                    surfaceMotion.vy * 0.48f - 140f,
                    -140f,
                    -420f,
                    260f
                )
                FrictionGripResult(
                    outcome = FrictionGripOutcome.THROWN_OFF,
                    carryFactorX = 0f,
                    carryFactorY = 0f,
                    slipVelocityX = thrownVx,
                    slipVelocityY = thrownVy,
                    angularTumbleVelDeg = accelDirX * 330f,
                    pitchKickDeg = -16f,
                    rollKickDeg = accelDirX * 24f,
                    overloadRatio = overload
                )
            }
        }
    }

    /**
     * Driven damped pendulum equation excited by moving hang anchor acceleration.
     */
    fun stepHangingPendulum(
        angleDeg: Float,
        angularVelDeg: Float,
        surfaceMotion: SurfaceMotion,
        gravity: Float = 980f,
        ropeLenPx: Float = 36f,
        inputTorqueX: Float = 0f,
        dtSec: Float = 1f / 60f,
        maxAngleDeg: Float = 44f
    ): PendulumStepResult {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        val safeAngle = KinematicsSanitizer.sanitizeFloat(angleDeg, 0f, -maxAngleDeg, maxAngleDeg)
        val safeVel = KinematicsSanitizer.sanitizeFloat(angularVelDeg, 0f, -320f, 320f)
        val safeInput = KinematicsSanitizer.sanitizeFloat(inputTorqueX, 0f, -1f, 1f)

        val thetaRad = safeAngle * (PI.toFloat() / 180f)
        val omegaRad = safeVel * (PI.toFloat() / 180f)
        val effectiveLen = (ropeLenPx * 3.2f).coerceIn(48f, 320f)
        val effectiveG = (gravity - surfaceMotion.ay).coerceIn(gravity * 0.25f, gravity * 2.2f)

        val alphaRad = -(effectiveG / effectiveLen) * sin(thetaRad) -
            (surfaceMotion.ax / effectiveLen) * cos(thetaRad) +
            safeInput * 4.2f -
            omegaRad * 1.85f

        val nextVelDeg = KinematicsSanitizer.sanitizeFloat(
            safeVel + alphaRad * (180f / PI.toFloat()) * safeDt,
            0f,
            -300f,
            300f
        )
        var nextAngleDeg = KinematicsSanitizer.sanitizeFloat(
            safeAngle + nextVelDeg * safeDt,
            0f,
            -maxAngleDeg,
            maxAngleDeg
        )
        var clampedVel = nextVelDeg
        if (abs(nextAngleDeg) >= maxAngleDeg - 0.01f && sign(nextAngleDeg) == sign(clampedVel)) {
            clampedVel = -clampedVel * 0.25f
        }
        return PendulumStepResult(angleDeg = nextAngleDeg, angularVelDeg = clampedVel)
    }

    /**
     * Evaluates a fast UI scroll fling: depending on surface grip, stamina, mass, and variation seed,
     * either makes the companion cling and hold on (draining stamina & swinging) or knocks him off with momentum.
     */
    fun resolveFastFling(
        surfaceMotion: SurfaceMotion,
        material: SurfaceMaterial,
        staminaRatio: Float,
        massKg: Float = 1.0f,
        isGrabbable: Boolean = material.isGrabbable,
        variationSeed: Float = 0f
    ): FastFlingResult {
        val speed = surfaceMotion.speedPxPerSec
        val accel = surfaceMotion.accelMagnitude
        if (speed < 360f && (accel < 2200f || speed < 260f)) {
            return FastFlingResult(type = FastFlingResultType.NONE)
        }

        val safeStam = KinematicsSanitizer.sanitizeFloat(staminaRatio, 0.5f, 0f, 1f)
        val safeGrip = KinematicsSanitizer.sanitizeFloat(material.gripSuitability, 0.7f, 0.1f, 1.0f)
        val safeFric = KinematicsSanitizer.sanitizeFloat(material.friction, 0.7f, 0.1f, 1.0f)
        val safeMass = KinematicsSanitizer.sanitizeFloat(massKg, 1f, 0.4f, 10f)
        val varBias = KinematicsSanitizer.sanitizeFloat(variationSeed, 0f, -0.25f, 0.25f)

        val gripCapacity = (safeGrip * 0.58f + safeFric * 0.42f) *
            (0.32f + 0.68f * safeStam) *
            (if (isGrabbable) 1.10f else 0.72f)
        val flingLoad = ((accel / 3100f) + (speed / 1350f)) *
            (0.88f + 0.12f * safeMass) *
            (1f + varBias)

        return if (isGrabbable && safeStam >= 0.28f && gripCapacity >= flingLoad * 0.58f) {
            val drain = (0.12f + flingLoad * 0.16f).coerceIn(0.08f, 0.34f)
            val swingKick = if (abs(surfaceMotion.ax) > 10f) {
                (-surfaceMotion.ax * 0.045f).coerceIn(-185f, 185f)
            } else {
                (-surfaceMotion.vx * 0.18f).coerceIn(-160f, 160f)
            }
            FastFlingResult(
                type = FastFlingResultType.CLING_AND_HOLD,
                pendulumKickDegPerSec = swingKick,
                staminaDrain = drain
            )
        } else {
            val releaseVx = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vx * 0.62f, 0f, -460f, 460f)
            val releaseVy = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vy * 0.46f - 95f, -95f, -420f, 360f)
            val spin = KinematicsSanitizer.sanitizeFloat(
                (if (abs(releaseVx) > 25f) releaseVx * 0.65f else -sign(surfaceMotion.vy.takeIf { abs(it) > 1f } ?: 1f) * 180f),
                120f,
                -340f,
                340f
            )
            FastFlingResult(
                type = FastFlingResultType.KNOCKED_OFF,
                releaseVx = releaseVx,
                releaseVy = releaseVy,
                angularTumbleVelDeg = spin,
                staminaDrain = 0.08f
            )
        }
    }

    /**
     * Human reaction delay in [0.30s, 0.90s], modulated smoothly by mood arousal/sleepiness and energy/stamina.
     */
    fun computeReactionDelaySec(
        moodState: MoodState,
        energyLevel: Float,
        staminaRatio: Float = 1.0f
    ): Float {
        val safeEnergy = KinematicsSanitizer.sanitizeFloat(energyLevel, 0.7f, 0f, 1f)
        val safeStam = KinematicsSanitizer.sanitizeFloat(staminaRatio, 1f, 0f, 1f)
        val safeArousal = KinematicsSanitizer.sanitizeFloat(moodState.arousal, 0.35f, 0f, 1f)
        val safeCuriosity = KinematicsSanitizer.sanitizeFloat(moodState.curiosityBoost, 0.2f, 0f, 1f)
        val safeSleepy = KinematicsSanitizer.sanitizeFloat(moodState.sleepinessLevel, 0.1f, 0f, 1f)

        val alertness = (
            0.44f * safeEnergy +
                0.30f * safeArousal +
                0.16f * safeCuriosity +
                0.10f * safeStam -
                0.38f * safeSleepy
            ).coerceIn(0f, 1f)
        return (MAX_REACTION_DELAY_SEC - alertness * (MAX_REACTION_DELAY_SEC - MIN_REACTION_DELAY_SEC))
            .coerceIn(MIN_REACTION_DELAY_SEC, MAX_REACTION_DELAY_SEC)
    }

    /**
     * Updates climbing/gripping stamina: drains during climb/hang/fast-cling and restores on rest/idle/standing.
     */
    fun stepStamina(
        currentStamina: Float,
        dtSec: Float,
        isClimbing: Boolean = false,
        isHanging: Boolean = false,
        isPullingUp: Boolean = false,
        isClingingFastScroll: Boolean = false,
        isResting: Boolean = false,
        isIdleOrStanding: Boolean = false,
        energyLevel: Float = 0.85f
    ): Float {
        val safeStam = KinematicsSanitizer.sanitizeFloat(currentStamina, 1f, 0f, 1f)
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 2.0f)
        val safeEnergy = KinematicsSanitizer.sanitizeFloat(energyLevel, 0.85f, 0.05f, 1f)

        val drainRate = when {
            isPullingUp -> 0.17f
            isClimbing -> 0.135f
            isHanging -> 0.075f
            else -> 0f
        } + (if (isClingingFastScroll) 0.10f else 0f)

        val recoveryRate = when {
            drainRate > 0f -> 0f
            isResting -> 0.26f * (0.75f + 0.25f * safeEnergy)
            isIdleOrStanding -> 0.15f * (0.70f + 0.30f * safeEnergy)
            else -> 0.04f
        }
        return (safeStam + (recoveryRate - drainRate) * safeDt).coerceIn(0f, 1f)
    }

    /**
     * Caps climb speed deliberately unhurried based on energy and stamina.
     */
    fun computeEffectiveClimbSpeed(
        baseClimbSpeedPx: Float,
        energyLevel: Float,
        staminaRatio: Float
    ): Float {
        val safeBase = KinematicsSanitizer.sanitizeFloat(baseClimbSpeedPx, 64f, 24f, UNHURRIED_MAX_CLIMB_SPEED_PX)
        val safeEnergy = KinematicsSanitizer.sanitizeFloat(energyLevel, 0.8f, 0.05f, 1f)
        val safeStam = KinematicsSanitizer.sanitizeFloat(staminaRatio, 1f, 0f, 1f)
        val scale = (0.34f + 0.34f * safeEnergy + 0.32f * safeStam).coerceIn(0.32f, 1.0f)
        return (safeBase * scale).coerceIn(18f, UNHURRIED_MAX_CLIMB_SPEED_PX)
    }

    fun predictSurfaceBounds(
        surface: SurfaceData,
        motion: SurfaceMotion,
        horizonSec: Float
    ): Rect {
        val t = KinematicsSanitizer.sanitizeFloat(horizonSec, 0f, 0f, 2.4f)
        if (t <= 0f) return surface.bounds
        val damping = 1f / (1f + 0.35f * t)
        val shiftX = KinematicsSanitizer.sanitizeFloat(motion.vx * t * damping, 0f, -900f, 900f)
        val shiftY = KinematicsSanitizer.sanitizeFloat(motion.vy * t * damping, 0f, -900f, 900f)
        return surface.bounds.translate(shiftX, shiftY)
    }

    fun isSurfaceVisibleInViewport(
        bounds: Rect,
        viewportTop: Float,
        viewportBottom: Float,
        marginPx: Float = 16f
    ): Boolean {
        if (!KinematicsSanitizer.isValidRect(bounds, 2f)) return false
        return bounds.top >= viewportTop + marginPx && bounds.top <= viewportBottom - marginPx
    }

    fun isSurfaceLeavingViewport(
        surface: SurfaceData,
        motion: SurfaceMotion,
        viewportTop: Float,
        viewportBottom: Float,
        lookaheadSec: Float = 0.45f,
        marginPx: Float = 22f
    ): Boolean {
        val currentlyVisible = isSurfaceVisibleInViewport(surface.bounds, viewportTop, viewportBottom, marginPx = 8f)
        if (!currentlyVisible) return true
        val nearTopExiting = surface.bounds.top <= viewportTop + marginPx && motion.vy < -15f
        val nearBottomExiting = surface.bounds.top >= viewportBottom - marginPx && motion.vy > 15f
        val predicted = predictSurfaceBounds(surface, motion, lookaheadSec)
        val predictedOutside = !isSurfaceVisibleInViewport(predicted, viewportTop, viewportBottom, marginPx = 8f)
        return nearTopExiting || nearBottomExiting || predictedOutside
    }

    /**
     * Predictive keep-up planner for scrolling UIs: evaluates where surfaces will be by the time an
     * unhurried companion can reach them, prefers low-rush visible routes, respects low stamina limits,
     * and falls back to riding out, slipping down, or dropping rather than moving superhumanly.
     */
    fun planScrollKeepUp(
        characterX: Float,
        characterY: Float,
        viewportTop: Float,
        viewportBottom: Float,
        currentSurface: SurfaceData?,
        isGrounded: Boolean,
        isClimbingOrHanging: Boolean,
        candidates: List<SurfaceData>,
        surfaceMotions: Map<String, SurfaceMotion>,
        staminaRatio: Float,
        energyLevel: Float,
        baseClimbSpeedPx: Float = 60f,
        unhurriedWalkSpeedPx: Float = 96f
    ): ScrollDecisionResult {
        val safeX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeY = KinematicsSanitizer.sanitizeFloat(characterY, 400f)
        val safeStam = KinematicsSanitizer.sanitizeFloat(staminaRatio, 1f, 0f, 1f)
        val safeEnergy = KinematicsSanitizer.sanitizeFloat(energyLevel, 0.8f, 0.05f, 1f)
        val effectiveClimbSpeed = computeEffectiveClimbSpeed(baseClimbSpeedPx, safeEnergy, safeStam)
        val effectiveWalkSpeed = (unhurriedWalkSpeedPx * (0.55f + 0.45f * safeEnergy)).coerceIn(45f, 115f)

        val currentMotion = currentSurface?.let { surfaceMotions[it.id] ?: SurfaceMotion.ZERO } ?: SurfaceMotion.ZERO
        val currentWillStayVisible = currentSurface != null &&
            isSurfaceVisibleInViewport(
                predictSurfaceBounds(currentSurface, currentMotion, 0.55f),
                viewportTop,
                viewportBottom,
                marginPx = 12f
            )

        // If current surface stays comfortably visible and not in extreme low-stamina hang, prefer riding it out!
        val canHoldOnCurrent = currentWillStayVisible && (!isClimbingOrHanging || safeStam >= LOW_STAMINA_CLIMB_THRESHOLD)
        if (canHoldOnCurrent && currentMotion.speedPxPerSec < 540f) {
            return ScrollDecisionResult(
                action = ScrollReactionAction.KEEP_RIDING,
                targetSurfaceId = currentSurface?.id,
                targetPoint = currentSurface?.let { Offset(safeX.coerceIn(it.bounds.left + 12f, (it.bounds.right - 12f).coerceAtLeast(it.bounds.left + 12f)), it.bounds.top) },
                maxClimbSpeedPx = effectiveClimbSpeed,
                isUnhurriedRoute = true,
                reason = "current_surface_remains_visible"
            )
        }

        // Low stamina prohibits initiating climbs -> choose drop, slip down, or ride it out
        if (safeStam < LOW_STAMINA_CLIMB_THRESHOLD) {
            val lowerSafe = candidates
                .filter { it.id != currentSurface?.id && it.isWalkable && it.bounds.top > safeY + 8f }
                .mapNotNull { surf ->
                    val m = surfaceMotions[surf.id] ?: SurfaceMotion.ZERO
                    val pred = predictSurfaceBounds(surf, m, 0.45f)
                    if (isSurfaceVisibleInViewport(pred, viewportTop, viewportBottom, 16f) && abs(pred.center.x - safeX) <= 180f) {
                        surf to pred
                    } else null
                }
                .minByOrNull { (_, pred) -> pred.top - safeY }

            return if (lowerSafe != null) {
                val (surf, pred) = lowerSafe
                val tx = safeX.coerceIn(pred.left + 16f, (pred.right - 16f).coerceAtLeast(pred.left + 16f))
                ScrollDecisionResult(
                    action = if (isClimbingOrHanging) ScrollReactionAction.SLIP_DOWN else ScrollReactionAction.DROP_AND_LAND,
                    targetSurfaceId = surf.id,
                    targetPoint = Offset(tx, pred.top),
                    moveDirectionX = if (abs(tx - safeX) > 10f) sign(tx - safeX) * 0.45f else 0f,
                    moveDirectionY = 1f,
                    maxClimbSpeedPx = effectiveClimbSpeed,
                    isUnhurriedRoute = true,
                    reason = "low_stamina_drop_or_slip"
                )
            } else if (isClimbingOrHanging) {
                ScrollDecisionResult(
                    action = ScrollReactionAction.SLIP_DOWN,
                    targetSurfaceId = currentSurface?.id,
                    moveDirectionY = 1f,
                    maxClimbSpeedPx = effectiveClimbSpeed,
                    isUnhurriedRoute = true,
                    reason = "low_stamina_slip"
                )
            } else {
                ScrollDecisionResult(
                    action = ScrollReactionAction.KEEP_RIDING,
                    targetSurfaceId = currentSurface?.id,
                    maxClimbSpeedPx = effectiveClimbSpeed,
                    isUnhurriedRoute = true,
                    reason = "low_stamina_ride_out"
                )
            }
        }

        // Score reachable routes using predicted surface positions at estimated unhurried arrival time
        data class CandidateRoute(
            val surface: SurfaceData,
            val action: ScrollReactionAction,
            val predictedTarget: Offset,
            val score: Float
        )

        val routes = mutableListOf<CandidateRoute>()
        for (surf in candidates) {
            if (!KinematicsSanitizer.isValidRect(surf.bounds, 24f)) continue
            if (!surf.isWalkable && !surf.isClimbable && !surf.isGrabbable) continue
            if (surf.id == currentSurface?.id) continue

            val motion = surfaceMotions[surf.id] ?: SurfaceMotion.ZERO
            val approxDist = hypot(safeX.coerceIn(surf.bounds.left, surf.bounds.right) - safeX, surf.bounds.top - safeY)
            val requiresVerticalClimb = surf.bounds.top < safeY - 36f
            val travelSpeed = if (requiresVerticalClimb) effectiveClimbSpeed else effectiveWalkSpeed
            val estArrivalSec = (approxDist / travelSpeed.coerceAtLeast(18f)).coerceIn(0.08f, 3.0f)

            // Reject routes that require too much rush or exceed human reach window
            if (estArrivalSec > 2.2f) continue
            if (requiresVerticalClimb && (!surf.isClimbable && !surf.isGrabbable && abs(surf.bounds.top - safeY) > 140f)) continue

            val predictedAtArrival = predictSurfaceBounds(surf, motion, estArrivalSec)
            if (!isSurfaceVisibleInViewport(predictedAtArrival, viewportTop, viewportBottom, marginPx = 18f)) continue

            // If target surface is fleeing faster than human climb/step speed in vertical direction, skip superhuman chase
            val dyToTarget = predictedAtArrival.top - safeY
            if (dyToTarget < -20f && motion.vy < -effectiveClimbSpeed * 1.15f) continue

            val targetX = safeX.coerceIn(
                predictedAtArrival.left + 16f,
                (predictedAtArrival.right - 16f).coerceAtLeast(predictedAtArrival.left + 16f)
            )
            val action = when {
                predictedAtArrival.top < safeY - 26f -> ScrollReactionAction.CLIMB_UP
                predictedAtArrival.top > safeY + 26f -> {
                    if (isClimbingOrHanging && surf.isClimbable) ScrollReactionAction.CLIMB_DOWN else ScrollReactionAction.DROP_AND_LAND
                }
                else -> ScrollReactionAction.DROP_AND_LAND
            }

            val midViewportY = (viewportTop + viewportBottom) * 0.5f
            val centerMarginBonus = 1f - (abs(predictedAtArrival.top - midViewportY) / ((viewportBottom - viewportTop) * 0.5f).coerceAtLeast(100f)).coerceIn(0f, 1f)
            val unhurriedBonus = (2.2f - estArrivalSec).coerceAtLeast(0f) * 1.4f
            val stabilityBonus = surf.material.friction * 0.6f + surf.material.gripSuitability * 0.4f
            val score = unhurriedBonus + centerMarginBonus * 1.2f + stabilityBonus - abs(targetX - safeX) * 0.004f

            routes += CandidateRoute(
                surface = surf,
                action = action,
                predictedTarget = Offset(targetX, predictedAtArrival.top),
                score = score
            )
        }

        val bestRoute = routes.maxByOrNull { it.score }
        if (bestRoute != null) {
            val dx = bestRoute.predictedTarget.x - safeX
            val dirX = if (abs(dx) > 12f) sign(dx) * 0.58f else 0f
            val dirY = when (bestRoute.action) {
                ScrollReactionAction.CLIMB_UP -> -0.78f
                ScrollReactionAction.CLIMB_DOWN, ScrollReactionAction.DROP_AND_LAND -> 0.72f
                else -> 0f
            }
            return ScrollDecisionResult(
                action = bestRoute.action,
                targetSurfaceId = bestRoute.surface.id,
                targetPoint = bestRoute.predictedTarget,
                moveDirectionX = dirX,
                moveDirectionY = dirY,
                maxClimbSpeedPx = effectiveClimbSpeed,
                isUnhurriedRoute = true,
                reason = "predicted_reachable_surface"
            )
        }

        // Cannot keep up in time -> let go / slip down / ride out rather than snapping superhumanly
        return when {
            isClimbingOrHanging -> ScrollDecisionResult(
                action = ScrollReactionAction.SLIP_DOWN,
                targetSurfaceId = currentSurface?.id,
                moveDirectionY = 1f,
                maxClimbSpeedPx = effectiveClimbSpeed,
                isUnhurriedRoute = true,
                reason = "cannot_keep_up_let_go"
            )
            currentSurface != null && isSurfaceVisibleInViewport(currentSurface.bounds, viewportTop, viewportBottom, 4f) -> ScrollDecisionResult(
                action = ScrollReactionAction.KEEP_RIDING,
                targetSurfaceId = currentSurface.id,
                maxClimbSpeedPx = effectiveClimbSpeed,
                isUnhurriedRoute = true,
                reason = "cannot_keep_up_ride_out"
            )
            else -> ScrollDecisionResult(
                action = ScrollReactionAction.DROP_AND_LAND,
                moveDirectionY = 1f,
                maxClimbSpeedPx = effectiveClimbSpeed,
                isUnhurriedRoute = true,
                reason = "drop_from_untracked_scroll"
            )
        }
    }
}

/**
 * Coordinates human-paced scroll reaction delays, stamina-aware keep-up planning,
 * and timed off-screen safety recovery so the companion never teleports mid-scroll.
 */
class ScrollAdaptationController(
    val offScreenTimeoutSec: Float = 1.65f
) {
    var reactionTimerSec: Float = 0f
        private set
    var requiredReactionDelaySec: Float = 0.50f
        private set
    var isScrollReacting: Boolean = false
        private set
    var offScreenElapsedSec: Float = 0f
        private set
    var leaningSurfaceId: String? = null
        private set
    var lastDecision: ScrollDecisionResult = ScrollDecisionResult()
        private set

    fun setLeaningSurface(surfaceId: String?) {
        leaningSurfaceId = surfaceId
    }

    fun reset() {
        reactionTimerSec = 0f
        isScrollReacting = false
        offScreenElapsedSec = 0f
        lastDecision = ScrollDecisionResult()
    }

    fun step(
        dtSec: Float,
        characterX: Float,
        characterY: Float,
        viewportTop: Float,
        viewportBottom: Float,
        currentSurface: SurfaceData?,
        isGrounded: Boolean,
        isClimbingOrHanging: Boolean,
        surfaceRegistry: SurfaceRegistry,
        moodState: MoodState,
        energyLevel: Float,
        staminaRatio: Float,
        baseClimbSpeedPx: Float = 60f
    ): ScrollDecisionResult {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.08f)
        val motions = surfaceRegistry.getAllSurfaceMotions()
        val currentMotion = currentSurface?.let { motions[it.id] ?: SurfaceMotion.ZERO } ?: SurfaceMotion.ZERO
        val anyScrolling = currentMotion.isScrolling || motions.values.any { it.isScrolling }

        val surfaceLeaving = currentSurface != null && ScrollPhysicsMath.isSurfaceLeavingViewport(
            surface = currentSurface,
            motion = currentMotion,
            viewportTop = viewportTop,
            viewportBottom = viewportBottom
        )
        val characterOutOfView = characterY < viewportTop + 4f || characterY > viewportBottom + 20f
        val groundedOnVisibleSurface = isGrounded && currentSurface != null &&
            ScrollPhysicsMath.isSurfaceVisibleInViewport(currentSurface.bounds, viewportTop, viewportBottom, 6f) &&
            !characterOutOfView

        if (groundedOnVisibleSurface && !surfaceLeaving) {
            offScreenElapsedSec = 0f
        } else if (surfaceLeaving || characterOutOfView || (!isGrounded && !isClimbingOrHanging && anyScrolling)) {
            offScreenElapsedSec += safeDt
        } else {
            offScreenElapsedSec = (offScreenElapsedSec - safeDt * 0.5f).coerceAtLeast(0f)
        }

        // Timed off-screen safety: only settle to nearest safe surface in IDLE after escape attempts time out
        if (offScreenElapsedSec >= offScreenTimeoutSec && !groundedOnVisibleSurface) {
            offScreenElapsedSec = 0f
            reactionTimerSec = 0f
            isScrollReacting = false
            val allSurfaces = surfaceRegistry.getWalkableSurfaces()
            val visibleSafe = allSurfaces.filter {
                ScrollPhysicsMath.isSurfaceVisibleInViewport(it.bounds, viewportTop, viewportBottom, 16f)
            }.minByOrNull { s ->
                val cx = characterX.coerceIn(s.bounds.left + 16f, (s.bounds.right - 16f).coerceAtLeast(s.bounds.left + 16f))
                hypot(cx - characterX, s.bounds.top - characterY)
            }
            val safePoint = if (visibleSafe != null) {
                Offset(
                    characterX.coerceIn(visibleSafe.bounds.left + 16f, (visibleSafe.bounds.right - 16f).coerceAtLeast(visibleSafe.bounds.left + 16f)),
                    visibleSafe.bounds.top
                )
            } else {
                Offset(characterX, ((viewportTop + viewportBottom) * 0.55f))
            }
            val fallbackDecision = ScrollDecisionResult(
                action = ScrollReactionAction.OFFSCREEN_RECOVER_IDLE,
                targetSurfaceId = visibleSafe?.id,
                targetPoint = safePoint,
                maxClimbSpeedPx = ScrollPhysicsMath.computeEffectiveClimbSpeed(baseClimbSpeedPx, energyLevel, staminaRatio),
                reason = "offscreen_timeout_idle_recovery"
            )
            lastDecision = fallbackDecision
            return fallbackDecision
        }

        if (!anyScrolling && !surfaceLeaving && !characterOutOfView) {
            reactionTimerSec = 0f
            isScrollReacting = false
            lastDecision = ScrollDecisionResult(
                action = ScrollReactionAction.KEEP_RIDING,
                targetSurfaceId = currentSurface?.id,
                maxClimbSpeedPx = ScrollPhysicsMath.computeEffectiveClimbSpeed(baseClimbSpeedPx, energyLevel, staminaRatio),
                reason = "stationary"
            )
            return lastDecision
        }

        // Human-paced reaction delay (0.3s..0.9s depending on mood and energy) before actively responding
        if (!isScrollReacting) {
            if (reactionTimerSec == 0f) {
                requiredReactionDelaySec = ScrollPhysicsMath.computeReactionDelaySec(moodState, energyLevel, staminaRatio)
            }
            reactionTimerSec += safeDt
            if (reactionTimerSec < requiredReactionDelaySec) {
                lastDecision = ScrollDecisionResult(
                    action = ScrollReactionAction.WAITING_REACTION,
                    targetSurfaceId = currentSurface?.id,
                    maxClimbSpeedPx = ScrollPhysicsMath.computeEffectiveClimbSpeed(baseClimbSpeedPx, energyLevel, staminaRatio),
                    reason = "human_reaction_delay"
                )
                return lastDecision
            }
            isScrollReacting = true
        }

        val decision = ScrollPhysicsMath.planScrollKeepUp(
            characterX = characterX,
            characterY = characterY,
            viewportTop = viewportTop,
            viewportBottom = viewportBottom,
            currentSurface = currentSurface,
            isGrounded = isGrounded,
            isClimbingOrHanging = isClimbingOrHanging,
            candidates = surfaceRegistry.getAllSurfaces(),
            surfaceMotions = motions,
            staminaRatio = staminaRatio,
            energyLevel = energyLevel,
            baseClimbSpeedPx = baseClimbSpeedPx
        )
        lastDecision = decision
        return decision
    }
}
