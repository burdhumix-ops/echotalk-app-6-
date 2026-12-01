package co.znxdnd.echotalk.companion.controller

import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.animation.PrimaryMotionFrame
import co.znxdnd.echotalk.companion.engine.EmotionPersonalityBehavior
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import co.znxdnd.echotalk.companion.world.UniqueDecisionEngine
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

/**
 * Finite state machine governing EchoTalks living companion posture, priority-based
 * preemption, transition pose blending, auto-sleep inactivity decay, and completion flows.
 */
class CompanionAnimationStateMachine(
    private var config: CompanionConfig = CompanionConfig()
) {
    var currentState: CharacterState = CharacterState.IDLE
        private set

    var currentVariant: Int = 0
        private set

    var currentLookTarget: LookTarget = LookTarget.CENTER
        private set

    private var stateElapsedSec: Float = 0f
    private var gaitDistancePx: Float = 0f
    private var lastFramePose: PrimaryMotionFrame = PrimaryMotionFrame()
    private var blendFromPose: PrimaryMotionFrame? = null
    private var blendElapsedSec: Float = 0f
    private val blendDurationSec: Float = 0.24f

    private var nextIdleVariationCountdownSec: Float = 5.5f
    private var lastFootstepParity: Int = 0
    private var lastIdleActionWasLook: Boolean = false
    private val decisionMemory = UniqueDecisionEngine()

    // Optional queued followup after a multi-stage transition (e.g. WAKING_UP -> WAVING)
    private var queuedAfterWake: Pair<CharacterState, FacialExpression?>? = null

    fun updateConfig(newConfig: CompanionConfig) {
        config = newConfig
    }

    /**
     * Requests a transition to [targetState].
     * Enforces priority & state conflict rules unless [force] is true.
     * Returns the recommended companion FacialExpression if state carries one, or null.
     */
    fun transitionTo(
        targetState: CharacterState,
        force: Boolean = false,
        variant: Int = Random.nextInt(0, 6),
        lookTarget: LookTarget = LookTarget.CENTER,
        suggestedFollowUp: Pair<CharacterState, FacialExpression?>? = null
    ): TransitionOutcome {
        if (targetState == currentState && !force) {
            return TransitionOutcome(accepted = false, recommendedExpression = null)
        }

        // Guard against impossible/conflicting transitions unless explicitly overridden
        if (!force) {
            // Do not let low locomotion silently stomp sleeping without waking up first
            if (currentState == CharacterState.SLEEPING &&
                targetState != CharacterState.WAKING_UP &&
                targetState != CharacterState.IDLE
            ) {
                if (targetState.priority.level >= currentState.priority.level) {
                    queuedAfterWake = targetState to defaultExpressionFor(targetState)
                    return performTransition(CharacterState.WAKING_UP, variant, lookTarget)
                }
                return TransitionOutcome(accepted = false, recommendedExpression = null)
            }

            // Priority check: lower priority cannot interrupt active non-looping higher action
            if (currentState != CharacterState.IDLE &&
                currentState != CharacterState.RESTING &&
                currentState != CharacterState.SITTING &&
                targetState.priority.level < currentState.priority.level
            ) {
                return TransitionOutcome(accepted = false, recommendedExpression = null)
            }
        }

        queuedAfterWake = suggestedFollowUp
        return performTransition(targetState, variant, lookTarget)
    }

    private fun performTransition(
        targetState: CharacterState,
        variant: Int,
        lookTarget: LookTarget
    ): TransitionOutcome {
        blendFromPose = lastFramePose
        blendElapsedSec = 0f
        currentState = targetState
        currentVariant = variant
        currentLookTarget = lookTarget
        stateElapsedSec = 0f
        gaitDistancePx = 0f
        lastFootstepParity = 0
        if (targetState == CharacterState.IDLE) {
            nextIdleVariationCountdownSec = 4.5f + Random.nextFloat() * 4.5f
        }
        return TransitionOutcome(
            accepted = true,
            recommendedExpression = defaultExpressionFor(targetState)
        )
    }

    data class TransitionOutcome(
        val accepted: Boolean,
        val recommendedExpression: FacialExpression?
    )

    data class StateStepResult(
        val pose: PrimaryMotionFrame,
        val stateChangedTo: CharacterState?,
        val recommendedExpression: FacialExpression?,
        val triggeredFootstep: Boolean,
        val triggeredLanding: Boolean
    )

    fun step(
        dtSec: Float,
        totalClockSec: Float,
        inactivityMs: Long,
        isVisible: Boolean,
        horizontalDisplacementPx: Float = -1f,
        personalityBehavior: EmotionPersonalityBehavior = EmotionPersonalityBehavior(),
        landingImpactSpeedPx: Float = 0f,
        isJumpAnticipating: Boolean = false
    ): StateStepResult {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        stateElapsedSec += safeDt

        var stateChangedTo: CharacterState? = null
        var recExpr: FacialExpression? = null
        var triggeredLanding = false

        // 1. Check natural duration completion & chained exits
        val dur = currentState.defaultDurationSec
        if (dur != null && stateElapsedSec >= dur) {
            val prevState = currentState
            val next = if (prevState == CharacterState.WAKING_UP && queuedAfterWake != null) {
                val (follow, followExpr) = queuedAfterWake!!
                queuedAfterWake = null
                performTransition(follow, decisionMemory.pickUniqueVariant(6), currentLookTarget)
                recExpr = followExpr
                follow
            } else {
                val defaultNext = prevState.defaultNextState
                if ((prevState == CharacterState.JUMPING || prevState == CharacterState.HOPPING || prevState == CharacterState.GLIDING || prevState == CharacterState.BACKFLIP) &&
                    defaultNext == CharacterState.LANDING
                ) {
                    triggeredLanding = true
                }
                performTransition(defaultNext, decisionMemory.pickUniqueVariant(6), LookTarget.CENTER)
                recExpr = defaultExpressionFor(defaultNext)
                defaultNext
            }
            stateChangedTo = next
        } else if (isVisible && currentState == CharacterState.IDLE) {
            // 2. Auto-sleep if inactive beyond timeout
            if (inactivityMs >= config.autoSleepDelayMs) {
                performTransition(CharacterState.SLEEPING, 0, LookTarget.CENTER)
                stateChangedTo = CharacterState.SLEEPING
                recExpr = FacialExpression.SLEEPY
            } else {
                // 3. Organic idle micro-behaviors driven by anti-repetition decision memory
                nextIdleVariationCountdownSec -= safeDt
                if (nextIdleVariationCountdownSec <= 0f) {
                    nextIdleVariationCountdownSec = 4.6f + Random.nextFloat() * 4.4f
                    val uniqueVariant = decisionMemory.pickUniqueVariant(6)
                    val uniqueLook = decisionMemory.pickUniqueLookTarget()
                    val roll = Random.nextFloat()
                    when {
                        !lastIdleActionWasLook && roll < 0.44f -> {
                            lastIdleActionWasLook = true
                            performTransition(CharacterState.LOOKING_AROUND, uniqueVariant, uniqueLook)
                            stateChangedTo = CharacterState.LOOKING_AROUND
                            recExpr = FacialExpression.CURIOUS
                        }
                        roll < 0.62f -> {
                            lastIdleActionWasLook = false
                            performTransition(CharacterState.STRETCHING, uniqueVariant, LookTarget.UP)
                            stateChangedTo = CharacterState.STRETCHING
                            recExpr = FacialExpression.SLEEPY
                        }
                        roll < 0.78f -> {
                            lastIdleActionWasLook = false
                            performTransition(CharacterState.PEEKING, uniqueVariant, uniqueLook)
                            stateChangedTo = CharacterState.PEEKING
                            recExpr = FacialExpression.CURIOUS
                        }
                        else -> {
                            lastIdleActionWasLook = false
                            currentVariant = (currentVariant + 1) % 3
                        }
                    }
                }
            }
        }

        val isTranslationalGait = currentState == CharacterState.WALKING ||
            currentState == CharacterState.RUNNING ||
            currentState == CharacterState.TIPTOEING
        val strideDistParam = if (isTranslationalGait && horizontalDisplacementPx >= 0f && horizontalDisplacementPx.isFinite()) {
            gaitDistancePx += abs(horizontalDisplacementPx)
            gaitDistancePx
        } else {
            -1f
        }

        // 4. Evaluate primary procedural frame
        val rawPose = MotionLibrary.evaluate(
            state = currentState,
            stateElapsedSec = stateElapsedSec,
            totalClockSec = totalClockSec,
            variant = currentVariant,
            lookTarget = currentLookTarget,
            config = config,
            strideDistancePx = strideDistParam,
            personalityBehavior = personalityBehavior,
            landingImpactSpeedPx = landingImpactSpeedPx,
            isJumpAnticipating = isJumpAnticipating
        )

        val emitsFootstep = currentState == CharacterState.WALKING ||
            currentState == CharacterState.RUNNING ||
            currentState == CharacterState.HOPPING ||
            currentState == CharacterState.TIPTOEING
        val footstepFired = if (emitsFootstep) {
            val fired = rawPose.footstepPulseParity != lastFootstepParity && rawPose.footstepPulseParity > 0
            lastFootstepParity = rawPose.footstepPulseParity
            fired
        } else {
            lastFootstepParity = 0
            false
        }

        // 5. Cross-blend smoothly from prior interrupted pose + continuous exponential damping
        val blendedPose = if (blendFromPose != null) {
            blendElapsedSec += safeDt
            val alpha = (blendElapsedSec / blendDurationSec).coerceIn(0f, 1f)
            val smooth = alpha * alpha * (3f - 2f * alpha)
            val res = blendFrames(blendFromPose!!, rawPose, smooth)
            if (alpha >= 1f) {
                blendFromPose = null
            }
            res
        } else {
            val microFilterAlpha = (1f - exp(-28f * safeDt)).coerceIn(0.22f, 1f)
            blendFrames(lastFramePose, rawPose, microFilterAlpha)
        }

        lastFramePose = blendedPose
        return StateStepResult(
            pose = blendedPose,
            stateChangedTo = stateChangedTo,
            recommendedExpression = recExpr,
            triggeredFootstep = footstepFired,
            triggeredLanding = triggeredLanding
        )
    }

    fun defaultExpressionFor(state: CharacterState): FacialExpression = when (state) {
        CharacterState.IDLE -> FacialExpression.NEUTRAL
        CharacterState.OBSERVING -> FacialExpression.CURIOUS
        CharacterState.APPROACHING -> FacialExpression.FOCUSED
        CharacterState.TURNING -> FacialExpression.NEUTRAL
        CharacterState.REACHING -> FacialExpression.CURIOUS
        CharacterState.HOLDING -> FacialExpression.FOCUSED
        CharacterState.PULLING -> FacialExpression.FOCUSED
        CharacterState.SWINGING -> FacialExpression.EXCITED
        CharacterState.PULLING_UP -> FacialExpression.FOCUSED
        CharacterState.RECOVERING_BALANCE -> FacialExpression.SURPRISED
        CharacterState.LYING_DOWN -> FacialExpression.SLEEPY
        CharacterState.RETREATING -> FacialExpression.SHY
        CharacterState.SLEEPING -> FacialExpression.SLEEPY
        CharacterState.WAKING_UP -> FacialExpression.SLEEPY
        CharacterState.LOOKING_AROUND -> FacialExpression.CURIOUS
        CharacterState.WALKING -> FacialExpression.HAPPY
        CharacterState.RUNNING -> FacialExpression.EXCITED
        CharacterState.HOPPING -> FacialExpression.HAPPY
        CharacterState.SLIDING -> FacialExpression.EXCITED
        CharacterState.TIPTOEING -> FacialExpression.SMUG
        CharacterState.STRETCHING -> FacialExpression.SLEEPY
        CharacterState.JUMPING -> FacialExpression.EXCITED
        CharacterState.LANDING -> FacialExpression.HAPPY
        CharacterState.SITTING -> FacialExpression.NEUTRAL
        CharacterState.STANDING_UP -> FacialExpression.NEUTRAL
        CharacterState.DANCING -> FacialExpression.HAPPY
        CharacterState.TWIRLING -> FacialExpression.PROUD
        CharacterState.WAVING -> FacialExpression.HAPPY
        CharacterState.PLAYING -> FacialExpression.EXCITED
        CharacterState.PEEKING -> FacialExpression.CURIOUS
        CharacterState.REACTING -> FacialExpression.CURIOUS
        CharacterState.LAUGHING -> FacialExpression.LAUGHING
        CharacterState.SURPRISED -> FacialExpression.SURPRISED
        CharacterState.CONFUSED -> FacialExpression.CONFUSED
        CharacterState.ANNOYED -> FacialExpression.ANNOYED
        CharacterState.EXCITED -> FacialExpression.EXCITED
        CharacterState.SHY -> FacialExpression.SHY
        CharacterState.RESTING -> FacialExpression.SLEEPY
        CharacterState.BALANCING -> FacialExpression.FOCUSED
        CharacterState.INTERACTING -> FacialExpression.SURPRISED
        CharacterState.CLIMBING -> FacialExpression.FOCUSED
        CharacterState.HANGING -> FacialExpression.FOCUSED
        CharacterState.GLIDING -> FacialExpression.EXCITED
        CharacterState.BACKFLIP -> FacialExpression.PROUD
        CharacterState.HANDSTAND -> FacialExpression.SMUG
        CharacterState.BREAKDANCE -> FacialExpression.EXCITED
        CharacterState.FALLING -> FacialExpression.SURPRISED
        CharacterState.RECOVERING -> FacialExpression.EMBARRASSED
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun blendLimb(a: LimbRigPose, b: LimbRigPose, t: Float): LimbRigPose = LimbRigPose(
        upperDeg = lerp(a.upperDeg, b.upperDeg, t),
        lowerDeg = lerp(a.lowerDeg, b.lowerDeg, t),
        extremityDeg = lerp(a.extremityDeg, b.extremityDeg, t),
        liftY = lerp(a.liftY, b.liftY, t)
    )

    private fun blendHand(a: HandRigPose, b: HandRigPose, t: Float): HandRigPose = HandRigPose(
        poseType = if (t >= 0.5f) b.poseType else a.poseType,
        openness = lerp(a.openness, b.openness, t),
        grabAmount = lerp(a.grabAmount, b.grabAmount, t),
        thumbCurl = lerp(a.thumbCurl, b.thumbCurl, t),
        indexCurl = lerp(a.indexCurl, b.indexCurl, t),
        middleCurl = lerp(a.middleCurl, b.middleCurl, t),
        ringCurl = lerp(a.ringCurl, b.ringCurl, t),
        pinkyCurl = lerp(a.pinkyCurl, b.pinkyCurl, t),
        fingerSpread = lerp(a.fingerSpread, b.fingerSpread, t),
        palmFacing = lerp(a.palmFacing, b.palmFacing, t)
    )

    private fun blendFrames(a: PrimaryMotionFrame, b: PrimaryMotionFrame, t: Float): PrimaryMotionFrame {
        return PrimaryMotionFrame(
            rootX = lerp(a.rootX, b.rootX, t),
            rootY = lerp(a.rootY, b.rootY, t),
            rootTiltDeg = lerp(a.rootTiltDeg, b.rootTiltDeg, t),
            squashX = lerp(a.squashX, b.squashX, t),
            stretchY = lerp(a.stretchY, b.stretchY, t),
            groundShadowScale = lerp(a.groundShadowScale, b.groundShadowScale, t),
            groundShadowAlpha = lerp(a.groundShadowAlpha, b.groundShadowAlpha, t),
            pelvisY = lerp(a.pelvisY, b.pelvisY, t),
            torsoLeanDeg = lerp(a.torsoLeanDeg, b.torsoLeanDeg, t),
            torsoTwistX = lerp(a.torsoTwistX, b.torsoTwistX, t),
            breathChestScaleY = lerp(a.breathChestScaleY, b.breathChestScaleY, t),
            shoulderBounceY = lerp(a.shoulderBounceY, b.shoulderBounceY, t),
            leftArm = blendLimb(a.leftArm, b.leftArm, t),
            rightArm = blendLimb(a.rightArm, b.rightArm, t),
            leftHand = blendHand(a.leftHand, b.leftHand, t),
            rightHand = blendHand(a.rightHand, b.rightHand, t),
            leftLeg = blendLimb(a.leftLeg, b.leftLeg, t),
            rightLeg = blendLimb(a.rightLeg, b.rightLeg, t),
            headOffsetX = lerp(a.headOffsetX, b.headOffsetX, t),
            headOffsetY = lerp(a.headOffsetY, b.headOffsetY, t),
            headTiltDeg = lerp(a.headTiltDeg, b.headTiltDeg, t),
            headNodDeg = lerp(a.headNodDeg, b.headNodDeg, t),
            headTurnRatio = lerp(a.headTurnRatio, b.headTurnRatio, t),
            eyeLookX = lerp(a.eyeLookX, b.eyeLookX, t),
            eyeLookY = lerp(a.eyeLookY, b.eyeLookY, t),
            sleepCueIntensity = lerp(a.sleepCueIntensity, b.sleepCueIntensity, t),
            excitementSparkleIntensity = lerp(a.excitementSparkleIntensity, b.excitementSparkleIntensity, t),
            footstepPulseParity = b.footstepPulseParity
        )
    }
}
