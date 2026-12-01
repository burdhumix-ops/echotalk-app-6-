package co.znxdnd.echotalk.companion.animation

import co.znxdnd.echotalk.companion.engine.EmotionPersonalityBehavior
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.rig.HandPoseType
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Primary skeletal pose evaluated by the reusable MotionLibrary before layering
 * facial expressions and secondary spring physics.
 */
data class PrimaryMotionFrame(
    val rootX: Float = 0f,
    val rootY: Float = 0f,
    val rootTiltDeg: Float = 0f,
    val squashX: Float = 1f,
    val stretchY: Float = 1f,
    val groundShadowScale: Float = 1f,
    val groundShadowAlpha: Float = 0.28f,

    val pelvisY: Float = 0f,
    val torsoLeanDeg: Float = 0f,
    val torsoTwistX: Float = 0f,
    val breathChestScaleY: Float = 1f,
    val shoulderBounceY: Float = 0f,

    val leftArm: LimbRigPose = LimbRigPose(upperDeg = 12f, lowerDeg = 10f),
    val rightArm: LimbRigPose = LimbRigPose(upperDeg = -12f, lowerDeg = -10f),
    val leftHand: HandRigPose = HandRigPose.relaxed(),
    val rightHand: HandRigPose = HandRigPose.relaxed(),
    val leftLeg: LimbRigPose = LimbRigPose(),
    val rightLeg: LimbRigPose = LimbRigPose(),

    val headOffsetX: Float = 0f,
    val headOffsetY: Float = 0f,
    val headTiltDeg: Float = 0f,
    val headNodDeg: Float = 0f,
    val headTurnRatio: Float = 0f,

    val eyeLookX: Float = 0f,
    val eyeLookY: Float = 0f,
    val sleepCueIntensity: Float = 0f,
    val excitementSparkleIntensity: Float = 0f,

    // Synchronized phase marker (e.g., stride foot-plant parity or landing frame)
    val footstepPulseParity: Int = 0
)

/**
 * Reusable, parameterized procedural animation library with organic easing curves,
 * anticipation/follow-through, contact-passing-lift gait cycles, and multi-variant behaviors.
 */
object MotionLibrary {

    private const val TAU = (PI * 2.0).toFloat()
    const val WALK_STEP_DISPLACEMENT_PX = 28f
    const val RUN_STEP_DISPLACEMENT_PX = 42f
    const val TIPTOE_STEP_DISPLACEMENT_PX = 20f

    private fun legPose(
        hipDeg: Float = 0f,
        kneeDeg: Float = 0f,
        ankleDeg: Float = 0f,
        liftY: Float = 0f
    ) = LimbRigPose(upperDeg = hipDeg, lowerDeg = kneeDeg, extremityDeg = ankleDeg, liftY = liftY)

    private fun smoothStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    private fun easeInQuad(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c
    }

    fun evaluate(
        state: CharacterState,
        stateElapsedSec: Float,
        totalClockSec: Float,
        variant: Int,
        lookTarget: LookTarget,
        config: CompanionConfig,
        strideDistancePx: Float = -1f,
        personalityBehavior: EmotionPersonalityBehavior = EmotionPersonalityBehavior(),
        landingImpactSpeedPx: Float = 0f,
        isJumpAnticipating: Boolean = false
    ): PrimaryMotionFrame {
        val cadence = KinematicsSanitizer.sanitizeFloat(personalityBehavior.cadenceMultiplier, 1f, 0.45f, 1.75f)
        val safeElapsed = KinematicsSanitizer.sanitizeFloat(stateElapsedSec * cadence, 0f, 0f, 3600f)
        val safeClock = KinematicsSanitizer.sanitizeFloat(totalClockSec, 0f, 0f, 100_000f)
        val dur = state.defaultDurationSec
        val rawElapsed = KinematicsSanitizer.sanitizeFloat(stateElapsedSec, 0f, 0f, 3600f)
        val tNorm = if (dur != null && dur > 0f) KinematicsSanitizer.sanitizeFloat(rawElapsed / dur, 0f, 0f, 1f) else 0f

        val raw = when (state) {
            CharacterState.IDLE -> if (isJumpAnticipating) evalJumping(0.14f) else evalIdle(safeClock, variant, config)
            CharacterState.OBSERVING -> evalObserving(tNorm, lookTarget, safeClock, config)
            CharacterState.APPROACHING -> evalWalking(safeElapsed, strideDistancePx)
            CharacterState.TURNING -> evalTurning(tNorm)
            CharacterState.REACHING -> evalReaching(tNorm)
            CharacterState.HOLDING -> evalHolding(safeClock)
            CharacterState.PULLING -> evalPulling(safeClock)
            CharacterState.SWINGING -> evalSwinging(safeClock)
            CharacterState.PULLING_UP -> evalPullingUp(tNorm)
            CharacterState.RECOVERING_BALANCE -> evalBalancing(safeElapsed, tNorm)
            CharacterState.LYING_DOWN -> evalLyingDown(safeElapsed, safeClock)
            CharacterState.RETREATING -> evalRetreating(safeElapsed, strideDistancePx)
            CharacterState.RESTING -> evalResting(safeClock, config)
            CharacterState.WALKING -> evalWalking(safeElapsed, strideDistancePx)
            CharacterState.RUNNING -> evalRunning(safeElapsed, strideDistancePx)
            CharacterState.HOPPING -> evalHopping(safeElapsed, tNorm)
            CharacterState.SLIDING -> evalSliding(safeElapsed, tNorm)
            CharacterState.TIPTOEING -> evalTiptoeing(safeElapsed, strideDistancePx)
            CharacterState.STRETCHING -> evalStretching(tNorm, safeElapsed)
            CharacterState.JUMPING -> evalJumping(tNorm)
            CharacterState.LANDING -> evalLanding(tNorm, landingImpactSpeedPx)
            CharacterState.SITTING -> evalSitting(safeElapsed, safeClock, variant, config)
            CharacterState.STANDING_UP -> evalStandingUp(tNorm)
            CharacterState.SLEEPING -> evalSleeping(safeElapsed, safeClock)
            CharacterState.WAKING_UP -> evalWakingUp(tNorm)
            CharacterState.DANCING -> evalDancing(safeElapsed, variant)
            CharacterState.TWIRLING -> evalTwirling(tNorm, safeElapsed)
            CharacterState.WAVING -> evalWaving(tNorm, safeElapsed)
            CharacterState.LOOKING_AROUND -> evalLookingAround(tNorm, lookTarget, safeClock, config)
            CharacterState.PLAYING -> evalPlaying(safeElapsed, safeClock)
            CharacterState.PEEKING -> evalPeeking(tNorm, safeElapsed, variant)
            CharacterState.REACTING -> evalReacting(tNorm)
            CharacterState.LAUGHING -> evalLaughing(safeElapsed, tNorm)
            CharacterState.SURPRISED -> evalSurprised(tNorm)
            CharacterState.CONFUSED -> evalConfused(tNorm, safeElapsed)
            CharacterState.ANNOYED -> evalAnnoyed(tNorm, safeElapsed)
            CharacterState.EXCITED -> evalExcited(safeElapsed, tNorm)
            CharacterState.SHY -> evalShy(tNorm, safeElapsed)
            CharacterState.BALANCING -> evalBalancing(safeElapsed, tNorm)
            CharacterState.INTERACTING -> evalInteracting(safeClock)
            CharacterState.CLIMBING -> evalClimbing(safeElapsed)
            CharacterState.HANGING -> evalHanging(safeClock)
            CharacterState.GLIDING -> evalGliding(safeClock)
            CharacterState.BACKFLIP -> evalBackflip(tNorm)
            CharacterState.HANDSTAND -> evalHandstand(tNorm, safeElapsed)
            CharacterState.BREAKDANCE -> evalBreakdance(tNorm, safeElapsed)
            CharacterState.FALLING -> evalFalling(tNorm)
            CharacterState.RECOVERING -> evalRecovering(tNorm)
        }
        val bounced = if (personalityBehavior.bounceScale != 1f || personalityBehavior.spineSlouchDeg != 0f) {
            raw.copy(
                rootY = raw.rootY * personalityBehavior.bounceScale.coerceIn(0.45f, 1.6f),
                torsoLeanDeg = (raw.torsoLeanDeg + personalityBehavior.spineSlouchDeg * 0.45f).coerceIn(-30f, 30f)
            )
        } else {
            raw
        }
        return sanitizeFrame(bounced)
    }

    /**
     * Multi-layered irregular idle breathing + subtle weight shift + hand poise + non-repetitive sway.
     */
    private fun evalIdle(clock: Float, variant: Int, config: CompanionConfig): PrimaryMotionFrame {
        val breathPhase = (clock / config.breathingCycleSec) * TAU
        // Asymmetric inhale/exhale breathing
        val breath = (sin(breathPhase) + 0.18f * sin(breathPhase * 2f - 0.6f))
        // Non-integer harmonic ratios avoid obvious short loops
        val swaySlow = sin(clock * 0.71f + variant * 1.1f)
        val microSway = cos(clock * 1.13f + variant * 0.5f)
        val weightHipShift = when (variant % 3) {
            1 -> 1.8f + swaySlow * 0.6f
            2 -> -1.8f + swaySlow * 0.6f
            else -> swaySlow * 1.1f
        }
        val hipTilt = when (variant % 3) {
            1 -> 2.4f
            2 -> -2.4f
            else -> swaySlow * 1.6f
        }

        return PrimaryMotionFrame(
            rootX = weightHipShift * 0.5f,
            pelvisY = breath * 0.55f,
            torsoLeanDeg = hipTilt,
            torsoTwistX = swaySlow * 0.18f,
            breathChestScaleY = 1f + breath * 0.022f,
            shoulderBounceY = -breath * 0.75f,
            leftArm = LimbRigPose(
                upperDeg = 13f + breath * 1.8f + microSway * 1.4f,
                lowerDeg = 14f + sin(clock * 0.9f) * 3.5f,
                extremityDeg = sin(clock * 1.3f) * 4f
            ),
            rightArm = LimbRigPose(
                upperDeg = -13f - breath * 1.8f - microSway * 1.2f,
                lowerDeg = -14f - sin(clock * 0.95f) * 3.5f,
                extremityDeg = -sin(clock * 1.25f) * 4f
            ),
            leftHand = HandRigPose.relaxed(breath),
            rightHand = HandRigPose.relaxed(-breath),
            leftLeg = legPose(hipDeg = if (variant % 3 == 1) -4f else 0f),
            rightLeg = legPose(hipDeg = if (variant % 3 == 2) 4f else 0f),
            headOffsetY = -breath * 0.45f,
            headTiltDeg = -hipTilt * 0.65f + sin(clock * 0.53f) * 3.2f,
            headNodDeg = sin(breathPhase - 0.45f) * 1.5f,
            headTurnRatio = sin(clock * 0.37f + variant) * 0.14f
        )
    }

    private fun evalResting(clock: Float, config: CompanionConfig): PrimaryMotionFrame {
        val base = evalIdle(clock, 0, config)
        return base.copy(
            pelvisY = base.pelvisY + 1.5f,
            torsoLeanDeg = 3.5f + sin(clock * 0.5f) * 1.2f,
            headNodDeg = 4f + sin(clock * 0.6f) * 1.5f,
            leftArm = LimbRigPose(upperDeg = 18f, lowerDeg = 28f),
            rightArm = LimbRigPose(upperDeg = -18f, lowerDeg = -28f)
        )
    }

    /**
     * Coordinated 4-phase walk cycle (contact, passing, lift, landing) with counter-swinging
     * arms, zero in-place moonwalk slip, head stabilization, and displacement-locked footstep phase.
     */
    private fun evalWalking(elapsed: Float, strideDistancePx: Float = -1f): PrimaryMotionFrame {
        val strideHz = 1.65f
        val phase = if (strideDistancePx >= 0f) {
            (strideDistancePx / WALK_STEP_DISPLACEMENT_PX) * PI.toFloat()
        } else {
            elapsed * strideHz * TAU
        }
        val lSwing = sin(phase)
        val rSwing = -lSwing
        val lCos = cos(phase)
        val rCos = -lCos
        // Double-frequency vertical bob (lowest at contact, highest at passing mid-stance)
        val bob = -abs(lCos) * 2.4f + 0.6f
        val leftLift = (-lCos).coerceAtLeast(0f) * 4.4f
        val rightLift = (-rCos).coerceAtLeast(0f) * 4.4f

        val lKnee = if (lCos < 0f) abs(lCos) * 34f else 6f
        val rKnee = if (rCos < 0f) abs(rCos) * 34f else 6f

        // Anatomical ankle cycle: heel-strike (+), flat mid-stance (~0), toe-off push (-), swing toe clearance
        fun walkAnkleDeg(swing: Float, cosVal: Float): Float = when {
            cosVal < 0f -> 8f * (-cosVal) + swing * 6f           // swing clearance
            swing > 0f -> 20f * swing * cosVal                    // heel-strike dorsiflexion
            else -> -24f * (-swing) * (0.4f + 0.6f * cosVal)      // toe-off plantarflexion push
        }

        val strideStepParity = if (strideDistancePx >= 0f) {
            (strideDistancePx / WALK_STEP_DISPLACEMENT_PX).toInt() + 1
        } else {
            (elapsed * strideHz * 2f).toInt() + 1
        }

        return PrimaryMotionFrame(
            rootX = 0f,
            rootY = bob,
            rootTiltDeg = lCos * 1.8f,
            squashX = 1f - (-bob * 0.012f),
            stretchY = 1f + (-bob * 0.012f),
            groundShadowScale = (1f + bob * 0.03f).coerceIn(0.84f, 1.04f),
            pelvisY = bob * 0.35f,
            torsoLeanDeg = 6.0f + lSwing * 2.2f,
            torsoTwistX = lSwing * 0.32f,
            shoulderBounceY = bob * 0.4f,
            leftArm = LimbRigPose(
                upperDeg = 12f + rSwing * 28f,
                lowerDeg = 18f + rSwing.coerceAtLeast(0f) * 16f,
                extremityDeg = rSwing * 8f
            ),
            rightArm = LimbRigPose(
                upperDeg = -12f + lSwing * 28f,
                lowerDeg = -18f - lSwing.coerceAtLeast(0f) * 16f,
                extremityDeg = -lSwing * 8f
            ),
            leftHand = HandRigPose.relaxed(rSwing * 0.5f),
            rightHand = HandRigPose.relaxed(lSwing * 0.5f),
            leftLeg = legPose(
                hipDeg = lSwing * 26f,
                kneeDeg = lKnee,
                ankleDeg = walkAnkleDeg(lSwing, lCos),
                liftY = -leftLift
            ),
            rightLeg = legPose(
                hipDeg = rSwing * 26f,
                kneeDeg = rKnee,
                ankleDeg = walkAnkleDeg(rSwing, rCos),
                liftY = -rightLift
            ),
            // Head subtly stabilizes against vertical bounce while following stride slightly
            headOffsetY = -bob * 0.25f,
            headTiltDeg = -lCos * 2.4f,
            headNodDeg = 1.5f + sin(phase * 2f) * 1.4f,
            headTurnRatio = sin(phase * 0.5f) * 0.16f,
            footstepPulseParity = strideStepParity
        )
    }

    /**
     * Energetic run cycle: deeper forward lean, higher suspension arc, closed athletic fists,
     * and stride phase strictly locked to horizontal displacement.
     */
    private fun evalRunning(elapsed: Float, strideDistancePx: Float = -1f): PrimaryMotionFrame {
        val runHz = 2.45f
        val phase = if (strideDistancePx >= 0f) {
            (strideDistancePx / RUN_STEP_DISPLACEMENT_PX) * PI.toFloat()
        } else {
            elapsed * runHz * TAU
        }
        val lSwing = sin(phase)
        val rSwing = -lSwing
        val lCos = cos(phase)
        val rCos = -lCos
        val flightBob = -abs(lSwing) * 5.2f - 1.0f
        val leftLift = (-lCos).coerceAtLeast(0f) * 6.8f
        val rightLift = (-rCos).coerceAtLeast(0f) * 6.8f
        fun runAnkleDeg(swing: Float, cosVal: Float): Float = when {
            cosVal < 0f -> 12f * (-cosVal) + swing * 6f
            swing > 0f -> 22f * swing * cosVal
            else -> -30f * (-swing) * (0.4f + 0.6f * cosVal)
        }
        val runParity = if (strideDistancePx >= 0f) {
            (strideDistancePx / RUN_STEP_DISPLACEMENT_PX).toInt() + 1
        } else {
            (elapsed * runHz * 2f).toInt() + 1
        }

        return PrimaryMotionFrame(
            rootX = 0f,
            rootY = flightBob,
            rootTiltDeg = lCos * 3.0f,
            squashX = 1f - abs(lSwing) * 0.04f,
            stretchY = 1f + abs(lSwing) * 0.05f,
            groundShadowScale = (1f + flightBob * 0.045f).coerceIn(0.72f, 1.0f),
            groundShadowAlpha = 0.22f,
            torsoLeanDeg = 12.0f + sin(phase * 2f) * 2.2f,
            torsoTwistX = lSwing * 0.45f,
            shoulderBounceY = flightBob * 0.2f,
            leftArm = LimbRigPose(
                upperDeg = 18f + rSwing * 42f,
                lowerDeg = 52f + rSwing * 14f,
                extremityDeg = 12f
            ),
            rightArm = LimbRigPose(
                upperDeg = -18f + lSwing * 42f,
                lowerDeg = -52f + lSwing * 14f,
                extremityDeg = -12f
            ),
            leftHand = HandRigPose.closed(),
            rightHand = HandRigPose.closed(),
            leftLeg = legPose(
                hipDeg = lSwing * 38f,
                kneeDeg = if (lCos < 0f) abs(lCos) * 48f else 12f,
                ankleDeg = runAnkleDeg(lSwing, lCos),
                liftY = -leftLift
            ),
            rightLeg = legPose(
                hipDeg = rSwing * 38f,
                kneeDeg = if (rCos < 0f) abs(rCos) * 48f else 12f,
                ankleDeg = runAnkleDeg(rSwing, rCos),
                liftY = -rightLift
            ),
            headOffsetY = -flightBob * 0.2f,
            headTiltDeg = -lCos * 3.5f,
            headNodDeg = -2f + sin(phase * 2f) * 2f,
            headTurnRatio = sin(phase * 0.5f) * 0.22f,
            footstepPulseParity = runParity
        )
    }

    /**
     * Full 6-phase Jump (1.05s) with continuous C0/C1 arm, leg, and root curves across
     * anticipation (0..0.18) -> airborne arc (0.18..0.82) -> touchdown absorb (0.82..1.00).
     */
    private fun evalJumping(tNorm: Float): PrimaryMotionFrame {
        return when {
            tNorm < 0.18f -> {
                val p = smoothStep(tNorm / 0.18f)
                PrimaryMotionFrame(
                    rootY = p * 3.2f,
                    squashX = 1f + p * 0.10f,
                    stretchY = 1f - p * 0.11f,
                    groundShadowScale = 1f + p * 0.10f,
                    pelvisY = p * 4.5f,
                    torsoLeanDeg = p * 9f,
                    leftArm = LimbRigPose(upperDeg = 14f + p * 34f, lowerDeg = 22f + p * 4f),
                    rightArm = LimbRigPose(upperDeg = -14f - p * 34f, lowerDeg = -22f - p * 4f),
                    leftLeg = legPose(hipDeg = -p * 24f, kneeDeg = p * 38f),
                    rightLeg = legPose(hipDeg = p * 24f, kneeDeg = p * 38f),
                    headNodDeg = p * 5f
                )
            }
            tNorm < 0.82f -> {
                val airT = ((tNorm - 0.18f) / 0.64f).coerceIn(0f, 1f)
                val arc = 4f * airT * (1f - airT) // 0 -> 1 -> 0
                val vel = (1f - 2f * airT)        // +1 at takeoff, -1 at landing
                val takeoffBlend = smoothStep((airT / 0.2f).coerceIn(0f, 1f))
                val crouchExit = 1f - takeoffBlend
                val stretch = 1f + (abs(vel) * 0.11f) * smoothStep(arc)
                val height = crouchExit * 3.2f - arc * 28f
                val armLift = 48f + arc * 68f
                PrimaryMotionFrame(
                    rootY = height,
                    squashX = (1f / stretch).coerceIn(0.88f, 1.10f),
                    stretchY = (stretch - crouchExit * 0.11f).coerceIn(0.89f, 1.14f),
                    groundShadowScale = (1f - arc * 0.42f + crouchExit * 0.10f).coerceIn(0.55f, 1.10f),
                    groundShadowAlpha = (0.28f - arc * 0.14f).coerceIn(0.10f, 0.28f),
                    pelvisY = crouchExit * 4.5f,
                    torsoLeanDeg = crouchExit * 9f - vel * 6.5f * takeoffBlend,
                    leftArm = LimbRigPose(
                        upperDeg = armLift,
                        lowerDeg = 26f - arc * 14f
                    ),
                    rightArm = LimbRigPose(
                        upperDeg = -armLift,
                        lowerDeg = -26f + arc * 14f
                    ),
                    leftLeg = legPose(
                        hipDeg = -crouchExit * 24f + (-12f * arc + vel * 8f) * takeoffBlend,
                        kneeDeg = crouchExit * 38f + 26f * arc * takeoffBlend,
                        ankleDeg = 18f * arc
                    ),
                    rightLeg = legPose(
                        hipDeg = crouchExit * 24f + (12f * arc - vel * 8f) * takeoffBlend,
                        kneeDeg = crouchExit * 38f + 26f * arc * takeoffBlend,
                        ankleDeg = -18f * arc
                    ),
                    headNodDeg = crouchExit * 5f - vel * 7f * takeoffBlend,
                    eyeLookY = -vel * 0.35f * takeoffBlend
                )
            }
            else -> {
                val p = easeInQuad((tNorm - 0.82f) / 0.18f)
                PrimaryMotionFrame(
                    rootY = p * 2.8f,
                    squashX = 1f + p * 0.08f,
                    stretchY = 1f - p * 0.09f,
                    groundShadowScale = 1f + p * 0.08f,
                    pelvisY = p * 3.5f,
                    torsoLeanDeg = 6.5f * (1f - p) + p * 6f,
                    leftArm = LimbRigPose(upperDeg = 48f - p * 34f, lowerDeg = 26f - p * 10f),
                    rightArm = LimbRigPose(upperDeg = -48f + p * 34f, lowerDeg = -26f + p * 10f),
                    leftLeg = legPose(hipDeg = -p * 18f, kneeDeg = p * 28f),
                    rightLeg = legPose(hipDeg = p * 18f, kneeDeg = p * 28f),
                    headNodDeg = 5f * (1f - p) + p * 4.5f
                )
            }
        }
    }

    /**
     * Phase 6 of Jump: Soft landing compression and spring recovery back to neutral stance.
     */
    /**
     * Phase 6 of Jump: Landing compression scaled by actual touchdown vertical impact speed.
     */
    private fun evalLanding(tNorm: Float, impactSpeedPx: Float = 0f): PrimaryMotionFrame {
        val impactScale = if (impactSpeedPx > 10f) {
            KinematicsSanitizer.sanitizeFloat(impactSpeedPx / 420f, 1f, 0.45f, 1.55f)
        } else {
            1.0f
        }
        val compress = (sin((1f - tNorm) * PI.toFloat()).coerceIn(0f, 1f)) * impactScale
        return PrimaryMotionFrame(
            rootY = compress * 3.4f,
            squashX = (1f + compress * 0.11f).coerceIn(0.84f, 1.22f),
            stretchY = (1f - compress * 0.12f).coerceIn(0.78f, 1.15f),
            groundShadowScale = 1f + compress * 0.10f,
            pelvisY = compress * 4f,
            torsoLeanDeg = compress * 6f,
            leftArm = LimbRigPose(upperDeg = 14f + compress * 20f, lowerDeg = 16f + compress * 12f),
            rightArm = LimbRigPose(upperDeg = -14f - compress * 20f, lowerDeg = -16f - compress * 12f),
            leftLeg = legPose(hipDeg = -compress * 16f, kneeDeg = compress * 26f),
            rightLeg = legPose(hipDeg = compress * 16f, kneeDeg = compress * 26f),
            headOffsetY = compress * 1.2f,
            headNodDeg = compress * 4.5f
        )
    }

    /**
     * Relaxed sit & curled-up cozy sit with natural lowering transition.
     */
    private fun evalSitting(elapsed: Float, clock: Float, variant: Int, config: CompanionConfig): PrimaryMotionFrame {
        val settle = easeOutCubic((elapsed / 0.42f).coerceIn(0f, 1f))
        val breath = sin((clock / (config.breathingCycleSec * 1.15f)) * TAU)
        val curled = (variant % 2 == 1)
        val dropY = settle * 9.5f

        val swing = if (curled) 0f else sin(clock * 2.6f) * settle * 12f
        return PrimaryMotionFrame(
            rootY = dropY,
            squashX = 1f + settle * 0.04f,
            stretchY = 1f - settle * 0.04f,
            groundShadowScale = 1f + settle * 0.16f,
            torsoLeanDeg = if (curled) 6f else -2f + sin(clock * 0.6f) * 1.2f,
            breathChestScaleY = 1f + breath * 0.02f,
            leftArm = LimbRigPose(
                upperDeg = if (curled) 24f else 18f,
                lowerDeg = if (curled) 42f else 28f + sin(clock * 0.8f) * 2f
            ),
            rightArm = LimbRigPose(
                upperDeg = if (curled) -24f else -18f,
                lowerDeg = if (curled) -42f else -28f - sin(clock * 0.8f) * 2f
            ),
            leftLeg = legPose(
                hipDeg = (if (curled) -58f else -48f) * settle + swing * 0.45f,
                kneeDeg = (if (curled) 82f else 45f) * settle + swing,
                ankleDeg = swing * 0.5f,
                liftY = -5f * settle
            ),
            rightLeg = legPose(
                hipDeg = (if (curled) 58f else 48f) * settle + swing * 0.45f,
                kneeDeg = (if (curled) 82f else 45f) * settle - swing,
                ankleDeg = -swing * 0.5f,
                liftY = -5f * settle
            ),
            headOffsetY = breath * 0.4f,
            headTiltDeg = sin(clock * 0.45f) * 3.5f,
            headNodDeg = if (curled) 3.5f else 1f
        )
    }

    private fun evalStandingUp(tNorm: Float): PrimaryMotionFrame {
        val rise = smoothStep(tNorm)
        val inv = 1f - rise
        return PrimaryMotionFrame(
            rootY = inv * 9.5f,
            squashX = 1f + sin(tNorm * PI.toFloat()) * 0.05f,
            stretchY = 1f - sin(tNorm * PI.toFloat()) * 0.05f,
            groundShadowScale = 1f + inv * 0.14f,
            torsoLeanDeg = sin(tNorm * PI.toFloat()) * 7f,
            leftLeg = legPose(hipDeg = -48f * inv, kneeDeg = 45f * inv, liftY = -5f * inv),
            rightLeg = legPose(hipDeg = 48f * inv, kneeDeg = 45f * inv, liftY = -5f * inv)
        )
    }

    /**
     * Cozy sleeping state: settled posture, slow deep breathing, soft head nod, gentle sleep pulse.
     */
    private fun evalSleeping(elapsed: Float, clock: Float): PrimaryMotionFrame {
        val settle = easeOutCubic((elapsed / 0.7f).coerceIn(0f, 1f))
        val sleepBreath = sin(clock * 1.15f)
        // Occasional subtle dream/sleep twitch every ~9s
        val twitchWave = sin(clock * 0.7f)
        val microTwitch = if (twitchWave > 0.96f) sin(clock * 14f) * 1.6f else 0f

        return PrimaryMotionFrame(
            rootY = settle * 8.5f,
            squashX = 1f + settle * 0.05f + sleepBreath * 0.012f,
            stretchY = 1f - settle * 0.05f - sleepBreath * 0.01f,
            groundShadowScale = 1f + settle * 0.14f,
            torsoLeanDeg = 6.5f * settle + sleepBreath * 1.0f,
            breathChestScaleY = 1f + sleepBreath * 0.032f,
            shoulderBounceY = -sleepBreath * 1.1f,
            leftArm = LimbRigPose(upperDeg = 20f, lowerDeg = 32f + sleepBreath * 2f),
            rightArm = LimbRigPose(upperDeg = -20f, lowerDeg = -32f - sleepBreath * 2f),
            leftLeg = legPose(hipDeg = -45f * settle, kneeDeg = 62f * settle, liftY = -4.5f * settle),
            rightLeg = legPose(hipDeg = 45f * settle, kneeDeg = 62f * settle, liftY = -4.5f * settle),
            headOffsetY = settle * 1.8f - sleepBreath * 0.5f,
            headTiltDeg = 7.5f * settle + sleepBreath * 1.8f + microTwitch,
            headNodDeg = 8.5f * settle + sleepBreath * 1.6f,
            sleepCueIntensity = settle
        )
    }

    private fun evalWakingUp(tNorm: Float): PrimaryMotionFrame {
        val wake = smoothStep(tNorm)
        val stretchArch = sin((tNorm * 1.1f).coerceIn(0f, 1f) * PI.toFloat())
        return PrimaryMotionFrame(
            rootY = (1f - wake) * 8.5f,
            squashX = 1f - stretchArch * 0.05f,
            stretchY = 1f + stretchArch * 0.06f,
            torsoLeanDeg = -stretchArch * 6f,
            leftArm = LimbRigPose(upperDeg = 20f + stretchArch * 85f, lowerDeg = 25f - stretchArch * 15f),
            rightArm = LimbRigPose(upperDeg = -20f - stretchArch * 85f, lowerDeg = -25f + stretchArch * 15f),
            leftLeg = legPose(hipDeg = -45f * (1f - wake), kneeDeg = 62f * (1f - wake), liftY = -4.5f * (1f - wake)),
            rightLeg = legPose(hipDeg = 45f * (1f - wake), kneeDeg = 62f * (1f - wake), liftY = -4.5f * (1f - wake)),
            headTiltDeg = (1f - wake) * 7f - stretchArch * 5f,
            headNodDeg = (1f - wake) * 8f - stretchArch * 6f
        )
    }

    /**
     * Multi-variant playful dance loops (side-step groove, rhythmic hop, arm wave celebration).
     */
    private fun evalDancing(elapsed: Float, variant: Int): PrimaryMotionFrame {
        val beat = elapsed * 2.4f * TAU
        val stepX = sin(beat * 0.5f) * 6.5f
        val bounce = -abs(sin(beat)) * 4.2f
        val style = variant % 3
        val armWave = sin(beat) * 34f
        return PrimaryMotionFrame(
            rootX = stepX,
            rootY = bounce,
            rootTiltDeg = sin(beat * 0.5f) * 4.5f,
            squashX = 1f - abs(sin(beat)) * 0.04f,
            stretchY = 1f + abs(sin(beat)) * 0.045f,
            groundShadowScale = (1f + bounce * 0.03f).coerceIn(0.78f, 1.04f),
            torsoLeanDeg = sin(beat * 0.5f) * 7.5f,
            torsoTwistX = cos(beat * 0.5f) * 0.42f,
            leftArm = when (style) {
                1 -> LimbRigPose(upperDeg = 88f + sin(beat) * 28f, lowerDeg = 24f + cos(beat) * 18f)
                else -> LimbRigPose(upperDeg = 45f + armWave, lowerDeg = 35f + sin(beat * 2f) * 14f)
            },
            rightArm = when (style) {
                1 -> LimbRigPose(upperDeg = -88f + sin(beat) * 28f, lowerDeg = -24f + cos(beat) * 18f)
                else -> LimbRigPose(upperDeg = -45f + armWave, lowerDeg = -35f - sin(beat * 2f) * 14f)
            },
            leftLeg = legPose(
                hipDeg = sin(beat * 0.5f) * 16f,
                kneeDeg = (-sin(beat)).coerceAtLeast(0f) * 24f,
                liftY = if (sin(beat * 0.5f) > 0f) -abs(sin(beat)) * 3.5f else 0f
            ),
            rightLeg = legPose(
                hipDeg = -sin(beat * 0.5f) * 16f,
                kneeDeg = (sin(beat)).coerceAtLeast(0f) * 24f,
                liftY = if (sin(beat * 0.5f) < 0f) -abs(sin(beat)) * 3.5f else 0f
            ),
            headTiltDeg = -sin(beat * 0.5f) * 8.5f,
            headNodDeg = sin(beat * 2f) * 3f,
            headTurnRatio = sin(beat * 0.5f) * 0.24f,
            excitementSparkleIntensity = 0.7f
        )
    }

    /**
     * Multi-joint friendly wave: shoulder lift -> elbow bend -> articulated wrist wave -> gentle lean.
     */
    private fun evalWaving(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val waveOsc = sin(elapsed * 8.5f)
        val armLift = smoothStep((tNorm / 0.22f).coerceIn(0f, 1f)) * smoothStep(((1f - tNorm) / 0.22f).coerceIn(0f, 1f))
        return PrimaryMotionFrame(
            rootY = -env * 1.4f,
            torsoLeanDeg = -armLift * 6f,
            leftArm = LimbRigPose(upperDeg = 14f + armLift * 6f, lowerDeg = 14f),
            rightArm = LimbRigPose(
                upperDeg = -14f - armLift * 98f,
                lowerDeg = -18f - armLift * (42f + waveOsc * 14f),
                extremityDeg = waveOsc * 26f * armLift
            ),
            leftHand = HandRigPose.relaxed(),
            rightHand = HandRigPose.open(spread = 0.90f, palmFacing = 0.92f).copy(poseType = HandPoseType.WAVE),
            headTiltDeg = armLift * 6.5f,
            headTurnRatio = armLift * 0.14f,
            headNodDeg = -armLift * 2f
        )
    }

    /**
     * Looking around with eyes leading ahead of the neck turn (realistic biological timing).
     */
    private fun evalLookingAround(tNorm: Float, target: LookTarget, clock: Float, config: CompanionConfig): PrimaryMotionFrame {
        val base = evalIdle(clock, 0, config)
        // Eyes lead ahead by ~14% of duration before head settles
        val eyeEase = sin((tNorm * 1.15f).coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
        val headDelayedT = ((tNorm - 0.10f) / 0.85f).coerceIn(0f, 1f)
        val headEase = sin(headDelayedT * PI.toFloat()).coerceIn(0f, 1f)

        return base.copy(
            headTurnRatio = (target.headTurnDeg / 20f).coerceIn(-1f, 1f) * headEase,
            headTiltDeg = base.headTiltDeg + (target.headTurnDeg * 0.35f) * headEase,
            headNodDeg = target.headNodDeg * headEase,
            eyeLookX = target.eyeOffsetX * eyeEase,
            eyeLookY = target.eyeOffsetY * eyeEase
        )
    }

    private fun evalPlaying(elapsed: Float, clock: Float): PrimaryMotionFrame {
        val hopPhase = elapsed * 2.2f * TAU
        val hop = -abs(sin(hopPhase)) * 4.5f
        return PrimaryMotionFrame(
            rootX = sin(clock * 1.7f) * 5f,
            rootY = hop,
            squashX = 1f - abs(sin(hopPhase)) * 0.04f,
            stretchY = 1f + abs(sin(hopPhase)) * 0.05f,
            groundShadowScale = (1f + hop * 0.03f).coerceIn(0.78f, 1.02f),
            torsoLeanDeg = sin(hopPhase * 0.5f) * 6f,
            leftArm = LimbRigPose(upperDeg = 50f + sin(hopPhase) * 28f, lowerDeg = 30f),
            rightArm = LimbRigPose(upperDeg = -50f + cos(hopPhase) * 28f, lowerDeg = -30f),
            leftLeg = legPose(hipDeg = sin(hopPhase) * 14f, kneeDeg = abs(sin(hopPhase)) * 20f),
            rightLeg = legPose(hipDeg = -sin(hopPhase) * 14f, kneeDeg = abs(cos(hopPhase)) * 20f),
            headTiltDeg = -sin(hopPhase * 0.5f) * 7f,
            excitementSparkleIntensity = 0.55f
        )
    }

    private fun evalReacting(tNorm: Float): PrimaryMotionFrame {
        val pop = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        return PrimaryMotionFrame(
            rootY = -pop * 3.5f,
            squashX = 1f - pop * 0.04f,
            stretchY = 1f + pop * 0.05f,
            headTiltDeg = pop * 6f,
            leftArm = LimbRigPose(upperDeg = 14f + pop * 28f, lowerDeg = 20f),
            rightArm = LimbRigPose(upperDeg = -14f - pop * 28f, lowerDeg = -20f)
        )
    }

    private fun evalLaughing(elapsed: Float, tNorm: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val chuckle = sin(elapsed * 16f) * env
        return PrimaryMotionFrame(
            rootY = -abs(chuckle) * 1.8f,
            squashX = 1f + chuckle * 0.03f,
            stretchY = 1f - chuckle * 0.03f,
            torsoLeanDeg = -env * 4f + chuckle * 2.5f,
            shoulderBounceY = chuckle * 1.8f,
            leftArm = LimbRigPose(upperDeg = 22f + env * 18f, lowerDeg = 45f + chuckle * 8f),
            rightArm = LimbRigPose(upperDeg = -22f - env * 18f, lowerDeg = -45f - chuckle * 8f),
            headTiltDeg = chuckle * 3.5f,
            headNodDeg = -env * 4f + chuckle * 3.5f,
            excitementSparkleIntensity = env * 0.45f
        )
    }

    private fun evalSurprised(tNorm: Float): PrimaryMotionFrame {
        val peak = sin((tNorm * 1.3f).coerceIn(0f, 1f) * PI.toFloat()).coerceIn(0f, 1f)
        return PrimaryMotionFrame(
            rootY = -peak * 7.5f,
            squashX = 1f - peak * 0.07f,
            stretchY = 1f + peak * 0.08f,
            groundShadowScale = 1f - peak * 0.14f,
            torsoLeanDeg = -peak * 6f,
            leftArm = LimbRigPose(upperDeg = 16f + peak * 62f, lowerDeg = 28f),
            rightArm = LimbRigPose(upperDeg = -16f - peak * 62f, lowerDeg = -28f),
            leftHand = HandRigPose.open(spread = 0.92f),
            rightHand = HandRigPose.open(spread = 0.92f),
            headNodDeg = -peak * 6f
        )
    }

    private fun evalConfused(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        return PrimaryMotionFrame(
            torsoLeanDeg = env * 3f,
            leftArm = LimbRigPose(upperDeg = 12f, lowerDeg = 16f),
            rightArm = LimbRigPose(upperDeg = -28f * env - 12f, lowerDeg = -78f * env - 12f),
            headTiltDeg = env * 14f + sin(elapsed * 2.5f) * 1.5f * env,
            headTurnRatio = env * 0.12f,
            eyeLookX = env * 0.45f,
            eyeLookY = -env * 0.35f
        )
    }

    private fun evalAnnoyed(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val huff = sin(elapsed * 6f) * env
        return PrimaryMotionFrame(
            squashX = 1f + env * 0.04f,
            stretchY = 1f - env * 0.03f,
            torsoLeanDeg = -env * 3f,
            leftArm = LimbRigPose(upperDeg = 24f * env + 12f, lowerDeg = 55f * env + 10f),
            rightArm = LimbRigPose(upperDeg = -24f * env - 12f, lowerDeg = -55f * env - 10f),
            leftHand = HandRigPose.closed(),
            rightHand = HandRigPose.closed(),
            headTiltDeg = -env * 5f + huff * 1.5f,
            headNodDeg = env * 4f
        )
    }

    private fun evalExcited(elapsed: Float, tNorm: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val hops = -abs(sin(elapsed * 11f)) * 7.5f * env
        return PrimaryMotionFrame(
            rootY = hops,
            squashX = 1f - abs(hops) * 0.008f,
            stretchY = 1f + abs(hops) * 0.01f,
            groundShadowScale = (1f + hops * 0.03f).coerceIn(0.74f, 1.0f),
            leftArm = LimbRigPose(upperDeg = 105f * env + 12f, lowerDeg = 18f),
            rightArm = LimbRigPose(upperDeg = -105f * env - 12f, lowerDeg = -18f),
            leftHand = HandRigPose.open(spread = 0.90f),
            rightHand = HandRigPose.open(spread = 0.90f),
            headTiltDeg = sin(elapsed * 9f) * 5f * env,
            excitementSparkleIntensity = env
        )
    }

    private fun evalShy(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val fidget = sin(elapsed * 4.2f) * env
        return PrimaryMotionFrame(
            rootY = env * 1.8f,
            squashX = 1f + env * 0.03f,
            stretchY = 1f - env * 0.03f,
            torsoLeanDeg = env * 4f,
            leftArm = LimbRigPose(upperDeg = 18f + env * 14f, lowerDeg = 32f + fidget * 5f),
            rightArm = LimbRigPose(upperDeg = -18f - env * 14f, lowerDeg = -32f - fidget * 5f),
            headTiltDeg = env * 9f,
            headNodDeg = env * 7f,
            headTurnRatio = -env * 0.22f,
            eyeLookX = env * 0.55f,
            eyeLookY = env * 0.25f
        )
    }

    private fun evalInteracting(clock: Float): PrimaryMotionFrame {
        val wiggle = sin(clock * 8.5f)
        return PrimaryMotionFrame(
            rootY = -3.5f + abs(wiggle) * 1.2f,
            rootTiltDeg = wiggle * 5.5f,
            squashX = 0.96f,
            stretchY = 1.05f,
            groundShadowScale = 0.86f,
            leftArm = LimbRigPose(upperDeg = 36f + wiggle * 10f, lowerDeg = 22f),
            rightArm = LimbRigPose(upperDeg = -36f + wiggle * 10f, lowerDeg = -22f),
            leftLeg = legPose(hipDeg = wiggle * 10f, kneeDeg = 14f),
            rightLeg = legPose(hipDeg = -wiggle * 10f, kneeDeg = 14f),
            headTiltDeg = -wiggle * 6f
        )
    }

    /**
     * Playful bounded stumble (never leaves container bounds).
     */
    private fun evalFalling(tNorm: Float): PrimaryMotionFrame {
        val trip = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val tilt = if (tNorm < 0.55f) smoothStep(tNorm / 0.55f) * 20f else 20f * (1f - (tNorm - 0.55f) / 0.45f)
        return PrimaryMotionFrame(
            rootX = trip * 4.5f,
            rootY = trip * 4.2f,
            rootTiltDeg = tilt,
            squashX = 1f + trip * 0.07f,
            stretchY = 1f - trip * 0.07f,
            leftArm = LimbRigPose(upperDeg = 14f + trip * 74f, lowerDeg = 24f),
            rightArm = LimbRigPose(upperDeg = -14f - trip * 52f, lowerDeg = -24f),
            leftLeg = legPose(hipDeg = -trip * 22f, kneeDeg = trip * 28f),
            rightLeg = legPose(hipDeg = trip * 16f, kneeDeg = trip * 18f),
            headTiltDeg = -tilt * 0.35f,
            headNodDeg = trip * 5f
        )
    }

    private fun evalClimbing(elapsed: Float): PrimaryMotionFrame {
        val climbHz = 1.95f
        val phase = elapsed * climbHz * TAU
        val cycle = sin(phase)
        val opp = -cycle
        return PrimaryMotionFrame(
            rootY = -4f + sin(phase * 2f) * 1.4f,
            torsoLeanDeg = 6f + cycle * 4.5f,
            torsoTwistX = cycle * 0.28f,
            leftArm = LimbRigPose(
                upperDeg = -132f + cycle * 32f,
                lowerDeg = -28f - cycle.coerceAtLeast(0f) * 20f
            ),
            rightArm = LimbRigPose(
                upperDeg = 132f + opp * 32f,
                lowerDeg = 28f + opp.coerceAtLeast(0f) * 20f
            ),
            leftHand = if (cycle < 0f) HandRigPose.grabbing(0.95f) else HandRigPose.open(0.65f),
            rightHand = if (opp < 0f) HandRigPose.grabbing(0.95f) else HandRigPose.open(0.65f),
            leftLeg = legPose(
                hipDeg = opp * 22f,
                kneeDeg = if (opp > 0f) opp * 38f else 10f,
                liftY = -opp.coerceAtLeast(0f) * 5.2f
            ),
            rightLeg = legPose(
                hipDeg = cycle * 22f,
                kneeDeg = if (cycle > 0f) cycle * 38f else 10f,
                liftY = -cycle.coerceAtLeast(0f) * 5.2f
            ),
            headNodDeg = -8f,
            headTiltDeg = cycle * 4f,
            eyeLookY = -0.55f,
            groundShadowAlpha = 0.08f
        )
    }

    private fun evalHanging(clock: Float): PrimaryMotionFrame {
        val sway = sin(clock * 2.1f)
        val dangle = sin(clock * 3.4f)
        return PrimaryMotionFrame(
            rootY = 2.5f + abs(sway) * 0.8f,
            rootTiltDeg = sway * 5.5f,
            stretchY = 1.04f,
            squashX = 0.96f,
            torsoLeanDeg = sway * 3.5f,
            leftArm = LimbRigPose(upperDeg = -148f + sway * 6f, lowerDeg = -12f),
            rightArm = LimbRigPose(upperDeg = 148f + sway * 6f, lowerDeg = 12f),
            leftHand = HandRigPose.grabbing(1f),
            rightHand = HandRigPose.grabbing(1f),
            leftLeg = legPose(hipDeg = 6f + dangle * 10f, kneeDeg = 18f),
            rightLeg = legPose(hipDeg = -6f - dangle * 10f, kneeDeg = 22f),
            headNodDeg = -6f,
            headTiltDeg = -sway * 4f,
            eyeLookY = -0.35f,
            groundShadowAlpha = 0.10f
        )
    }

    private fun evalRecovering(tNorm: Float): PrimaryMotionFrame {
        val inv = 1f - easeOutCubic(tNorm)
        val springWobble = sin(tNorm * 3.5f * PI.toFloat()) * inv
        return PrimaryMotionFrame(
            rootX = inv * 2.5f,
            rootY = inv * 2.2f,
            rootTiltDeg = springWobble * 8f,
            squashX = 1f + inv * 0.05f,
            stretchY = 1f - inv * 0.04f,
            leftArm = LimbRigPose(upperDeg = 14f + inv * 22f, lowerDeg = 14f),
            rightArm = LimbRigPose(upperDeg = -14f - inv * 22f, lowerDeg = -14f),
            headTiltDeg = -springWobble * 6f
        )
    }

    /**
     * Cheerful rhythmic bunny-hop locomotion cycle with soft pushoff, airborne tuck, and spring absorb.
     */
    private fun evalHopping(elapsed: Float, tNorm: Float): PrimaryMotionFrame {
        val hopHz = 1.95f
        val cycle = (elapsed * hopHz) % 1f
        val airArc = sin(cycle * PI.toFloat()).coerceIn(0f, 1f)
        val env = sin(tNorm * PI.toFloat()).coerceIn(0.25f, 1f)
        val height = -airArc * 13.5f * env
        val parity = (elapsed * hopHz).toInt() + 1
        return PrimaryMotionFrame(
            rootY = height,
            squashX = (1f - airArc * 0.06f).coerceIn(0.88f, 1.08f),
            stretchY = (1f + airArc * 0.08f).coerceIn(0.92f, 1.12f),
            groundShadowScale = (1f - airArc * 0.28f).coerceIn(0.66f, 1.04f),
            groundShadowAlpha = (0.28f - airArc * 0.10f).coerceIn(0.14f, 0.28f),
            torsoLeanDeg = 6.5f * env + cos(cycle * TAU) * 3f,
            leftArm = LimbRigPose(upperDeg = 28f + airArc * 46f, lowerDeg = 22f + airArc * 10f),
            rightArm = LimbRigPose(upperDeg = -28f - airArc * 46f, lowerDeg = -22f - airArc * 10f),
            leftLeg = legPose(hipDeg = -airArc * 18f, kneeDeg = airArc * 36f, liftY = -airArc * 3.5f),
            rightLeg = legPose(hipDeg = airArc * 18f, kneeDeg = airArc * 36f, liftY = -airArc * 3.5f),
            headTiltDeg = sin(elapsed * 4.5f) * 4.5f,
            headNodDeg = -airArc * 4.5f,
            excitementSparkleIntensity = 0.4f * airArc,
            footstepPulseParity = parity
        )
    }

    /**
     * Playful momentum surf-slide across low-friction cards/bars with leaning balance.
     */
    private fun evalSliding(elapsed: Float, tNorm: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val glideWave = sin(elapsed * 5.2f)
        return PrimaryMotionFrame(
            rootY = 3.2f * env,
            squashX = 1f + 0.05f * env,
            stretchY = 1f - 0.05f * env,
            groundShadowScale = 1f + 0.14f * env,
            torsoLeanDeg = -11f * env + glideWave * 2.2f,
            torsoTwistX = 0.35f * env,
            leftArm = LimbRigPose(upperDeg = 72f * env + glideWave * 8f, lowerDeg = 12f),
            rightArm = LimbRigPose(upperDeg = -84f * env - glideWave * 8f, lowerDeg = -14f),
            leftLeg = legPose(hipDeg = -28f * env, kneeDeg = 18f * env),
            rightLeg = legPose(hipDeg = 34f * env, kneeDeg = 42f * env, liftY = -2f * env),
            headTiltDeg = 7.5f * env,
            headTurnRatio = 0.25f * env,
            excitementSparkleIntensity = 0.35f * env
        )
    }

    /**
     * Mischievous sneaky tiptoe creep when approaching a bottom bar, bubble, or card edge.
     */
    private fun evalTiptoeing(elapsed: Float, strideDistancePx: Float = -1f): PrimaryMotionFrame {
        val stepHz = 1.35f
        val phase = if (strideDistancePx >= 0f) {
            (strideDistancePx / TIPTOE_STEP_DISPLACEMENT_PX) * PI.toFloat()
        } else {
            elapsed * stepHz * TAU
        }
        val lSwing = sin(phase)
        val rSwing = -lSwing
        val lCos = cos(phase)
        val rCos = -lCos
        val hoverBob = -2.8f - abs(lCos) * 1.4f
        val parity = if (strideDistancePx >= 0f) {
            (strideDistancePx / TIPTOE_STEP_DISPLACEMENT_PX).toInt() + 1
        } else {
            (elapsed * stepHz * 2f).toInt() + 1
        }
        return PrimaryMotionFrame(
            rootX = 0f,
            rootY = hoverBob,
            stretchY = 1.04f,
            squashX = 0.96f,
            groundShadowScale = 0.84f,
            torsoLeanDeg = 12.5f + lSwing * 2.0f,
            leftArm = LimbRigPose(upperDeg = 22f + rSwing * 14f, lowerDeg = 58f, extremityDeg = 18f),
            rightArm = LimbRigPose(upperDeg = -22f + lSwing * 14f, lowerDeg = -58f, extremityDeg = -18f),
            leftHand = HandRigPose.open(spread = 0.65f, palmFacing = -0.3f),
            rightHand = HandRigPose.open(spread = 0.65f, palmFacing = -0.3f),
            leftLeg = legPose(
                hipDeg = lSwing * 16f,
                kneeDeg = 22f + (-lCos).coerceAtLeast(0f) * 14f,
                ankleDeg = -22f - lSwing * 6f,
                liftY = -(-lCos).coerceAtLeast(0f) * 4.5f
            ),
            rightLeg = legPose(
                hipDeg = rSwing * 16f,
                kneeDeg = 22f + (-rCos).coerceAtLeast(0f) * 14f,
                ankleDeg = -22f - rSwing * 6f,
                liftY = -(-rCos).coerceAtLeast(0f) * 4.5f
            ),
            headNodDeg = 5f,
            headTurnRatio = sin(elapsed * 2.1f) * 0.26f,
            eyeLookX = sin(elapsed * 2.1f) * 0.65f,
            footstepPulseParity = parity
        )
    }

    /**
     * Big morning/post-rest full-body stretch with arms high overhead and spine arch.
     */
    private fun evalStretching(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val bell = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val ease = smoothStep(bell)
        val wiggle = sin(elapsed * 6.5f) * 0.25f * ease
        return PrimaryMotionFrame(
            rootY = -2.2f * ease,
            squashX = 1f - 0.06f * ease,
            stretchY = 1f + 0.09f * ease,
            groundShadowScale = 1f - 0.08f * ease,
            torsoLeanDeg = -7.5f * ease,
            breathChestScaleY = 1f + 0.045f * ease,
            leftArm = LimbRigPose(upperDeg = 14f + 132f * ease + wiggle * 18f, lowerDeg = 12f),
            rightArm = LimbRigPose(upperDeg = -14f - 132f * ease - wiggle * 18f, lowerDeg = -12f),
            leftHand = HandRigPose.open(spread = 0.90f),
            rightHand = HandRigPose.open(spread = 0.90f),
            headTiltDeg = -6f * ease + wiggle * 14f,
            headNodDeg = -9f * ease
        )
    }

    /**
     * Playful stealthy corner/edge peek toward nearby UI cards or chat bubbles.
     */
    private fun evalPeeking(tNorm: Float, elapsed: Float, variant: Int): PrimaryMotionFrame {
        val bell = smoothStep(sin(tNorm * PI.toFloat()).coerceIn(0f, 1f))
        val side = if (variant % 2 == 0) 1f else -1f
        val bob = sin(elapsed * 3.8f) * 1.4f * bell
        return PrimaryMotionFrame(
            rootX = side * 6.5f * bell,
            rootY = 2.4f * bell + bob,
            rootTiltDeg = side * 11f * bell,
            torsoLeanDeg = side * 12f * bell,
            leftArm = LimbRigPose(upperDeg = 18f + 35f * bell, lowerDeg = 42f * bell),
            rightArm = LimbRigPose(upperDeg = -18f - 35f * bell, lowerDeg = -42f * bell),
            headTiltDeg = side * 8f * bell,
            headTurnRatio = side * 0.45f * bell,
            eyeLookX = side * 0.72f * bell,
            eyeLookY = -0.15f * bell
        )
    }

    /**
     * Celebratory 360-style joyful twirl using pseudo-3D torso twist, flaring hoodie, and spinning head turn.
     */
    private fun evalTwirling(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        val spinPhase = tNorm * TAU * 1.5f
        val turnWave = sin(spinPhase)
        val bounce = -abs(sin(elapsed * 7.5f)) * 5.2f * env
        return PrimaryMotionFrame(
            rootY = bounce,
            squashX = 1f - 0.04f * env,
            stretchY = 1f + 0.06f * env,
            torsoTwistX = turnWave * 0.85f * env,
            torsoLeanDeg = turnWave * 7.5f * env,
            leftArm = LimbRigPose(upperDeg = 78f * env + turnWave * 16f, lowerDeg = 14f),
            rightArm = LimbRigPose(upperDeg = -78f * env + turnWave * 16f, lowerDeg = -14f),
            leftLeg = legPose(hipDeg = turnWave * 16f, kneeDeg = 18f * env),
            rightLeg = legPose(hipDeg = -turnWave * 16f, kneeDeg = 18f * env),
            headTurnRatio = (turnWave * 0.78f * env).coerceIn(-0.9f, 0.9f),
            headTiltDeg = -turnWave * 8f * env,
            excitementSparkleIntensity = 0.75f * env
        )
    }

    /**
     * Wobbly narrow-ledge balancing posture with windmilling arms and careful foot placement.
     */
    private fun evalBalancing(elapsed: Float, tNorm: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0.3f, 1f)
        val wobble = sin(elapsed * 6.8f)
        val counter = cos(elapsed * 4.9f)
        return PrimaryMotionFrame(
            rootTiltDeg = wobble * 8.5f * env,
            torsoLeanDeg = -wobble * 10f * env,
            leftArm = LimbRigPose(upperDeg = 76f + wobble * 26f, lowerDeg = 14f),
            rightArm = LimbRigPose(upperDeg = -76f + wobble * 26f, lowerDeg = -14f),
            leftLeg = legPose(hipDeg = -10f + counter * 6f, kneeDeg = 16f),
            rightLeg = legPose(hipDeg = 10f - counter * 6f, kneeDeg = 16f, liftY = if (wobble > 0.2f) -2.5f else 0f),
            headTiltDeg = wobble * 6.5f * env,
            eyeLookY = 0.45f
        )
    }

    /**
     * Soft airborne parachute/hoodie-flare glide during long controlled descents.
     */
    private fun evalGliding(clock: Float): PrimaryMotionFrame {
        val floatWave = sin(clock * 4.2f)
        val drift = cos(clock * 2.8f)
        return PrimaryMotionFrame(
            rootY = -3f + floatWave * 2.2f,
            rootTiltDeg = drift * 6.5f,
            squashX = 1.03f,
            stretchY = 0.98f,
            groundShadowScale = 0.68f,
            groundShadowAlpha = 0.14f,
            torsoLeanDeg = drift * 5f,
            leftArm = LimbRigPose(upperDeg = 108f + floatWave * 12f, lowerDeg = 12f),
            rightArm = LimbRigPose(upperDeg = -108f - floatWave * 12f, lowerDeg = -12f),
            leftHand = HandRigPose.open(spread = 0.85f),
            rightHand = HandRigPose.open(spread = 0.85f),
            leftLeg = legPose(hipDeg = -12f + drift * 8f, kneeDeg = 22f),
            rightLeg = legPose(hipDeg = 12f - drift * 8f, kneeDeg = 26f),
            headNodDeg = 5f,
            headTiltDeg = -drift * 5f,
            eyeLookY = 0.55f
        )
    }

    private fun evalObserving(tNorm: Float, lookTarget: LookTarget, clock: Float, config: CompanionConfig): PrimaryMotionFrame {
        val base = evalIdle(clock, 0, config)
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        return base.copy(
            headTiltDeg = base.headTiltDeg + 5.5f * env,
            headTurnRatio = (lookTarget.headTurnDeg / 22f).coerceIn(-0.8f, 0.8f) * env,
            eyeLookX = lookTarget.eyeOffsetX * env,
            eyeLookY = lookTarget.eyeOffsetY * env
        )
    }

    private fun evalTurning(tNorm: Float): PrimaryMotionFrame {
        val env = sin(tNorm * PI.toFloat()).coerceIn(0f, 1f)
        return PrimaryMotionFrame(
            rootY = -env * 1.8f,
            torsoTwistX = env * 0.42f,
            torsoLeanDeg = 3f * env,
            leftLeg = legPose(hipDeg = -env * 12f, kneeDeg = env * 20f, liftY = -env * 2.8f),
            rightLeg = legPose(hipDeg = env * 10f, kneeDeg = 8f),
            headTurnRatio = env * 0.35f
        )
    }

    private fun evalReaching(tNorm: Float): PrimaryMotionFrame {
        val reach = smoothStep(tNorm)
        return PrimaryMotionFrame(
            torsoLeanDeg = 8f * reach,
            rightArm = LimbRigPose(upperDeg = -85f * reach, lowerDeg = -12f * reach),
            rightHand = HandRigPose.open(spread = 0.84f, palmFacing = 0.7f),
            headNodDeg = -4f * reach,
            eyeLookX = 0.45f * reach
        )
    }

    private fun evalHolding(clock: Float): PrimaryMotionFrame {
        val sway = sin(clock * 2.2f)
        return PrimaryMotionFrame(
            torsoLeanDeg = 4f + sway * 1.5f,
            rightArm = LimbRigPose(upperDeg = -84f, lowerDeg = -14f),
            rightHand = HandRigPose.grabbing(0.95f),
            leftHand = HandRigPose.relaxed()
        )
    }

    private fun evalPulling(clock: Float): PrimaryMotionFrame {
        val tug = sin(clock * 5.2f)
        return PrimaryMotionFrame(
            rootY = 1.6f,
            torsoLeanDeg = -12f + tug * 2.2f,
            rightArm = LimbRigPose(upperDeg = -78f, lowerDeg = -28f),
            rightHand = HandRigPose.grabbing(0.98f),
            leftArm = LimbRigPose(upperDeg = 28f, lowerDeg = 32f),
            leftLeg = legPose(hipDeg = -18f, kneeDeg = 22f),
            rightLeg = legPose(hipDeg = 18f, kneeDeg = 24f)
        )
    }

    private fun evalSwinging(clock: Float): PrimaryMotionFrame {
        val swing = sin(clock * 3.4f)
        return PrimaryMotionFrame(
            rootTiltDeg = swing * 12f,
            torsoLeanDeg = swing * 8f,
            leftArm = LimbRigPose(upperDeg = -152f + swing * 10f, lowerDeg = -8f),
            rightArm = LimbRigPose(upperDeg = 152f + swing * 10f, lowerDeg = 8f),
            leftHand = HandRigPose.grabbing(1f),
            rightHand = HandRigPose.grabbing(1f),
            leftLeg = legPose(hipDeg = swing * 22f, kneeDeg = 24f),
            rightLeg = legPose(hipDeg = swing * 18f, kneeDeg = 28f),
            groundShadowAlpha = 0.08f
        )
    }

    private fun evalPullingUp(tNorm: Float): PrimaryMotionFrame {
        val rise = smoothStep(tNorm)
        return PrimaryMotionFrame(
            rootY = 2.5f - rise * 6.5f,
            torsoLeanDeg = 16f * (1f - rise * 0.5f),
            leftArm = LimbRigPose(upperDeg = -120f + rise * 78f, lowerDeg = -45f + rise * 20f),
            rightArm = LimbRigPose(upperDeg = 120f - rise * 78f, lowerDeg = 45f - rise * 20f),
            leftHand = HandRigPose.grabbing(0.96f),
            rightHand = HandRigPose.grabbing(0.96f),
            leftLeg = legPose(hipDeg = -32f * rise, kneeDeg = 46f * rise),
            rightLeg = legPose(hipDeg = 22f * rise, kneeDeg = 32f * rise),
            headNodDeg = -6f
        )
    }

    private fun evalLyingDown(elapsed: Float, clock: Float): PrimaryMotionFrame {
        val base = evalResting(clock, CompanionConfig())
        val settle = easeOutCubic((elapsed / 0.55f).coerceIn(0f, 1f))
        return base.copy(
            rootY = settle * 8.0f,
            squashX = 1f + settle * 0.06f,
            stretchY = 1f - settle * 0.06f,
            torsoLeanDeg = settle * 7.5f,
            leftLeg = legPose(hipDeg = -36f * settle, kneeDeg = 52f * settle, liftY = -4f * settle),
            rightLeg = legPose(hipDeg = 36f * settle, kneeDeg = 52f * settle, liftY = -4f * settle)
        )
    }

    private fun evalRetreating(elapsed: Float, strideDistancePx: Float = -1f): PrimaryMotionFrame {
        val w = evalWalking(elapsed, strideDistancePx)
        return w.copy(
            torsoLeanDeg = -5.5f,
            headTiltDeg = 6f,
            eyeLookX = -0.35f
        )
    }

    /**
     * Layers coordinated stretching, edge-peeking, leg swinging, emotional body language,
     * counterbalance lean, directional facing, progressive arm reach, and 5-finger grab/open/close poses.
     */
    fun applyPlayfulAndInteractionModifiers(
        base: PrimaryMotionFrame,
        clockSec: Float,
        armReachProgress: Float = 0f,
        reachRightHand: Boolean = true,
        isGrabbingActive: Boolean = false,
        manualHandOverride: HandPoseType? = null,
        counterbalanceLeanDeg: Float = 0f,
        stretchFactor: Float = 0f,
        peekLeanDeg: Float = 0f,
        legSwingBoost: Float = 0f,
        emotionHeadTiltDeg: Float = 0f,
        emotionBodyLeanDeg: Float = 0f,
        emotionArmGestureDeg: Float = 0f,
        gazeTurnRatio: Float = 0f,
        gazeNodDeg: Float = 0f,
        gazeHeadTiltDeg: Float = 0f,
        facingSign: Float = 0f
    ): PrimaryMotionFrame {
        val reach = KinematicsSanitizer.sanitizeFloat(armReachProgress, 0f, 0f, 1f)
        val safeClock = KinematicsSanitizer.sanitizeFloat(clockSec, 0f, 0f, 100_000f)
        val safeStretch = KinematicsSanitizer.sanitizeFloat(stretchFactor, 0f, 0f, 1.5f)
        val safeSwingBoost = KinematicsSanitizer.sanitizeFloat(legSwingBoost, 0f, 0f, 1.5f)
        val safeFacing = KinematicsSanitizer.sanitizeFloat(facingSign, 0f, -1f, 1f)

        val stretchWave = if (safeStretch > 0.01f) safeStretch * (0.6f + 0.4f * sin(safeClock * 2.4f)) else 0f
        val swingDelta = if (safeSwingBoost > 0.01f) sin(safeClock * 3.2f) * 14f * safeSwingBoost else 0f

        val nextLeftArm = when {
            stretchWave > 0.01f -> base.leftArm.copy(
                upperDeg = base.leftArm.upperDeg + 115f * stretchWave,
                lowerDeg = base.leftArm.lowerDeg + 12f * stretchWave
            )
            !reachRightHand && reach > 0.01f -> base.leftArm.copy(
                upperDeg = base.leftArm.upperDeg * (1f - reach) + 82f * reach,
                lowerDeg = base.leftArm.lowerDeg * (1f - reach) + 8f * reach
            )
            else -> base.leftArm.copy(upperDeg = base.leftArm.upperDeg - emotionArmGestureDeg * 0.5f)
        }

        val nextRightArm = when {
            stretchWave > 0.01f -> base.rightArm.copy(
                upperDeg = base.rightArm.upperDeg - 115f * stretchWave,
                lowerDeg = base.rightArm.lowerDeg - 12f * stretchWave
            )
            reachRightHand && reach > 0.01f -> base.rightArm.copy(
                upperDeg = base.rightArm.upperDeg * (1f - reach) + (-82f) * reach,
                lowerDeg = base.rightArm.lowerDeg * (1f - reach) - 8f * reach
            )
            else -> base.rightArm.copy(upperDeg = base.rightArm.upperDeg + emotionArmGestureDeg)
        }

        fun resolveOverrideHand(fallback: HandRigPose): HandRigPose = when (manualHandOverride) {
            HandPoseType.OPEN -> HandRigPose.open(spread = 0.88f, palmFacing = 0.88f)
            HandPoseType.WAVE -> HandRigPose.wave(safeClock * 9.5f)
            HandPoseType.CLOSED -> HandRigPose.closed()
            HandPoseType.GRAB -> HandRigPose.grabbing(0.95f)
            HandPoseType.POINT -> HandRigPose.point()
            HandPoseType.PEACE -> HandRigPose.peace()
            HandPoseType.RELAXED -> HandRigPose.relaxed()
            null -> fallback
        }

        val reachingOrGrabbingHand = when {
            isGrabbingActive -> HandRigPose.grabbing(0.96f)
            reach >= 0.88f -> HandRigPose.grabbing(0.75f)
            reach > 0.05f -> HandRigPose.open(spread = 0.82f, palmFacing = 0.72f)
            else -> null
        }

        val nextLeftHand = resolveOverrideHand(
            if (manualHandOverride == null && !reachRightHand && reachingOrGrabbingHand != null) reachingOrGrabbingHand else base.leftHand
        )
        val nextRightHand = resolveOverrideHand(
            if (manualHandOverride == null && reachRightHand && reachingOrGrabbingHand != null) reachingOrGrabbingHand else base.rightHand
        )

        val modified = base.copy(
            stretchY = (base.stretchY + stretchWave * 0.06f).coerceIn(0.84f, 1.18f),
            squashX = (base.squashX - stretchWave * 0.04f).coerceIn(0.84f, 1.18f),
            torsoLeanDeg = (base.torsoLeanDeg + counterbalanceLeanDeg + peekLeanDeg + emotionBodyLeanDeg + safeFacing * 2.5f)
                .coerceIn(-28f, 28f),
            torsoTwistX = (base.torsoTwistX + safeFacing * 0.14f).coerceIn(-0.95f, 0.95f),
            leftArm = nextLeftArm,
            rightArm = nextRightArm,
            leftHand = nextLeftHand,
            rightHand = nextRightHand,
            leftLeg = base.leftLeg.copy(
                lowerDeg = base.leftLeg.lowerDeg + swingDelta,
                extremityDeg = base.leftLeg.extremityDeg + swingDelta * 0.4f
            ),
            rightLeg = base.rightLeg.copy(
                lowerDeg = base.rightLeg.lowerDeg - swingDelta,
                extremityDeg = base.rightLeg.extremityDeg - swingDelta * 0.4f
            ),
            headTiltDeg = (base.headTiltDeg + emotionHeadTiltDeg + gazeHeadTiltDeg + peekLeanDeg * 0.35f).coerceIn(-28f, 28f),
            headNodDeg = (base.headNodDeg + gazeNodDeg).coerceIn(-18f, 18f),
            headTurnRatio = (base.headTurnRatio + gazeTurnRatio + safeFacing * 0.16f).coerceIn(-0.95f, 0.95f)
        )
        return sanitizeFrame(modified)
    }

    private fun evalBackflip(tNorm: Float): PrimaryMotionFrame {
        // Phase 0..0.18: crouch anticipation -> 0.18..0.85: tucked 360° backflip -> 0.85..1.0: extend to land
        return when {
            tNorm < 0.18f -> {
                val p = smoothStep(tNorm / 0.18f)
                PrimaryMotionFrame(
                    rootY = 4.2f * p,
                    squashX = 1f + 0.14f * p,
                    stretchY = 1f - 0.14f * p,
                    torsoLeanDeg = 18f * p,
                    leftArm = LimbRigPose(upperDeg = 42f * p, lowerDeg = 20f * p),
                    rightArm = LimbRigPose(upperDeg = -42f * p, lowerDeg = -20f * p),
                    leftLeg = legPose(hipDeg = -24f * p, kneeDeg = 44f * p),
                    rightLeg = legPose(hipDeg = 24f * p, kneeDeg = 44f * p),
                    headNodDeg = -8f * p
                )
            }
            tNorm < 0.85f -> {
                val flipNorm = (tNorm - 0.18f) / 0.67f
                val arc = sin(flipNorm * PI.toFloat())
                val tuck = sin(flipNorm * PI.toFloat())
                PrimaryMotionFrame(
                    rootY = -34f * arc,
                    rootTiltDeg = -360f * flipNorm,
                    squashX = 0.90f,
                    stretchY = 1.10f,
                    groundShadowScale = (1f - 0.52f * arc).coerceIn(0.45f, 1f),
                    groundShadowAlpha = 0.12f,
                    torsoLeanDeg = -18f * tuck,
                    leftArm = LimbRigPose(upperDeg = -140f, lowerDeg = -75f),
                    rightArm = LimbRigPose(upperDeg = 140f, lowerDeg = 75f),
                    leftHand = HandRigPose.closed(),
                    rightHand = HandRigPose.closed(),
                    leftLeg = legPose(hipDeg = -48f * tuck, kneeDeg = 92f * tuck, liftY = -8f * tuck),
                    rightLeg = legPose(hipDeg = 48f * tuck, kneeDeg = 92f * tuck, liftY = -8f * tuck),
                    excitementSparkleIntensity = 0.95f
                )
            }
            else -> {
                val land = smoothStep((tNorm - 0.85f) / 0.15f)
                PrimaryMotionFrame(
                    rootY = -6f * (1f - land) + 3.5f * land,
                    rootTiltDeg = 0f,
                    squashX = 1f + 0.12f * land,
                    stretchY = 1f - 0.12f * land,
                    leftArm = LimbRigPose(upperDeg = -55f * (1f - land) + 18f * land, lowerDeg = 12f),
                    rightArm = LimbRigPose(upperDeg = 55f * (1f - land) - 18f * land, lowerDeg = -12f),
                    leftHand = HandRigPose.peace(),
                    rightHand = HandRigPose.peace(),
                    excitementSparkleIntensity = 0.75f
                )
            }
        }
    }

    private fun evalHandstand(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val invertEase = when {
            tNorm < 0.16f -> smoothStep(tNorm / 0.16f)
            tNorm > 0.84f -> smoothStep((1f - tNorm) / 0.16f)
            else -> 1f
        }
        val sway = sin(elapsed * 3.1f)
        val legKick = sin(elapsed * 4.4f)
        return PrimaryMotionFrame(
            rootX = sway * 2.5f * invertEase,
            rootY = 2.0f * sin(elapsed * 3.1f) * invertEase,
            rootTiltDeg = 180f * invertEase + sway * 5.5f * invertEase,
            groundShadowScale = 0.92f,
            groundShadowAlpha = 0.30f,
            torsoLeanDeg = sway * 3.5f,
            leftArm = LimbRigPose(upperDeg = -168f * invertEase, lowerDeg = -4f),
            rightArm = LimbRigPose(upperDeg = 168f * invertEase, lowerDeg = 4f),
            leftHand = HandRigPose.open(spread = 0.9f, palmFacing = 0.2f),
            rightHand = HandRigPose.open(spread = 0.9f, palmFacing = 0.2f),
            leftLeg = legPose(hipDeg = legKick * 28f * invertEase, kneeDeg = 22f + abs(legKick) * 26f),
            rightLeg = legPose(hipDeg = -legKick * 28f * invertEase, kneeDeg = 22f + abs(legKick) * 26f),
            headNodDeg = -12f * invertEase,
            excitementSparkleIntensity = 0.55f
        )
    }

    private fun evalBreakdance(tNorm: Float, elapsed: Float): PrimaryMotionFrame {
        val groove = sin(elapsed * 8.5f)
        val cross = cos(elapsed * 4.25f)
        val spinPhase = (elapsed * 4.5f)
        val step = abs(sin(spinPhase))
        return PrimaryMotionFrame(
            rootY = 5.5f - step * 4.5f,
            rootTiltDeg = groove * 15f,
            squashX = 1.04f + step * 0.05f,
            stretchY = 0.96f - step * 0.04f,
            pelvisY = 4.2f,
            torsoLeanDeg = 16f + groove * 6f,
            torsoTwistX = cross * 0.72f,
            leftArm = LimbRigPose(upperDeg = -108f + groove * 38f, lowerDeg = -28f),
            rightArm = LimbRigPose(upperDeg = 118f - cross * 32f, lowerDeg = 32f),
            leftHand = HandRigPose.open(spread = 0.85f, palmFacing = 0.5f),
            rightHand = HandRigPose.peace(),
            leftLeg = legPose(
                hipDeg = -48f * abs(cross) - 10f,
                kneeDeg = 16f + (1f - abs(cross)) * 55f,
                liftY = -6.5f * abs(cross)
            ),
            rightLeg = legPose(
                hipDeg = 48f * abs(groove) + 10f,
                kneeDeg = 16f + (1f - abs(groove)) * 55f,
                liftY = -6.5f * abs(groove)
            ),
            headTiltDeg = -groove * 14f,
            headTurnRatio = cross * 0.45f,
            excitementSparkleIntensity = 0.90f,
            footstepPulseParity = if (sin(spinPhase) >= 0f) 1 else 2
        )
    }

    private fun sanitizeFrame(f: PrimaryMotionFrame): PrimaryMotionFrame = f.copy(
        rootX = KinematicsSanitizer.sanitizeFloat(f.rootX, 0f, -60f, 60f),
        rootY = KinematicsSanitizer.sanitizeFloat(f.rootY, 0f, -60f, 60f),
        rootTiltDeg = KinematicsSanitizer.sanitizeFloat(f.rootTiltDeg, 0f, -360f, 360f),
        squashX = KinematicsSanitizer.sanitizeFloat(f.squashX, 1f, 0.78f, 1.25f),
        stretchY = KinematicsSanitizer.sanitizeFloat(f.stretchY, 1f, 0.78f, 1.25f),
        groundShadowScale = KinematicsSanitizer.sanitizeFloat(f.groundShadowScale, 1f, 0.45f, 1.35f),
        groundShadowAlpha = KinematicsSanitizer.sanitizeFloat(f.groundShadowAlpha, 0.28f, 0.04f, 0.55f),
        pelvisY = KinematicsSanitizer.sanitizeFloat(f.pelvisY, 0f, -15f, 15f),
        torsoLeanDeg = KinematicsSanitizer.sanitizeFloat(f.torsoLeanDeg, 0f, -32f, 32f),
        torsoTwistX = KinematicsSanitizer.sanitizeFloat(f.torsoTwistX, 0f, -1f, 1f),
        breathChestScaleY = KinematicsSanitizer.sanitizeFloat(f.breathChestScaleY, 1f, 0.88f, 1.12f),
        shoulderBounceY = KinematicsSanitizer.sanitizeFloat(f.shoulderBounceY, 0f, -10f, 10f),
        leftArm = KinematicsSanitizer.sanitizeLimb(f.leftArm),
        rightArm = KinematicsSanitizer.sanitizeLimb(f.rightArm),
        leftHand = KinematicsSanitizer.sanitizeHand(f.leftHand),
        rightHand = KinematicsSanitizer.sanitizeHand(f.rightHand),
        leftLeg = KinematicsSanitizer.sanitizeLimb(f.leftLeg),
        rightLeg = KinematicsSanitizer.sanitizeLimb(f.rightLeg),
        headOffsetX = KinematicsSanitizer.sanitizeFloat(f.headOffsetX, 0f, -15f, 15f),
        headOffsetY = KinematicsSanitizer.sanitizeFloat(f.headOffsetY, 0f, -15f, 15f),
        headTiltDeg = KinematicsSanitizer.sanitizeFloat(f.headTiltDeg, 0f, -32f, 32f),
        headNodDeg = KinematicsSanitizer.sanitizeFloat(f.headNodDeg, 0f, -22f, 22f),
        headTurnRatio = KinematicsSanitizer.sanitizeFloat(f.headTurnRatio, 0f, -1f, 1f),
        eyeLookX = KinematicsSanitizer.sanitizeFloat(f.eyeLookX, 0f, -1.2f, 1.2f),
        eyeLookY = KinematicsSanitizer.sanitizeFloat(f.eyeLookY, 0f, -1.2f, 1.2f),
        sleepCueIntensity = KinematicsSanitizer.sanitizeFloat(f.sleepCueIntensity, 0f, 0f, 1f),
        excitementSparkleIntensity = KinematicsSanitizer.sanitizeFloat(f.excitementSparkleIntensity, 0f, 0f, 1f)
    )
}
