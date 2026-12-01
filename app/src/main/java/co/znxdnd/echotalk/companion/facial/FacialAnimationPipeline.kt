package co.znxdnd.echotalk.companion.facial

import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionProfile
import co.znxdnd.echotalk.companion.model.ExpressionProfile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * 8-stage staggered animation timing sequence so facial and postural reactions
 * feel alive rather than snapping all muscles simultaneously.
 */
enum class ReactionStage {
    STIMULUS,
    EYE_SACCADE,
    EYEBROW_LEAD,
    HEAD_NECK_LEAD,
    CHEEK_ADJUST,
    MOUTH_ADJUST,
    BODY_POSTURE,
    SETTLE_HOLD
}

data class StaggeredReactionMask(
    val stage: ReactionStage = ReactionStage.SETTLE_HOLD,
    val eyeGain: Float = 1f,
    val browGain: Float = 1f,
    val headGain: Float = 1f,
    val cheekGain: Float = 1f,
    val mouthGain: Float = 1f,
    val bodyGain: Float = 1f
)

/**
 * Tracks a timed 8-stage reaction envelope after a notable stimulus:
 * Stimulus -> Eye Saccade -> Brow Lead -> Head/Neck Lead -> Cheek -> Mouth -> Body Posture -> Settle.
 */
class ReactionTimingSystem {
    private var activeElapsedSec: Float = 99f
    private var reactionActive: Boolean = false
    var currentStage: ReactionStage = ReactionStage.SETTLE_HOLD
        private set

    fun triggerStimulus() {
        activeElapsedSec = 0f
        reactionActive = true
        currentStage = ReactionStage.STIMULUS
    }

    fun step(dtSec: Float, isMotionReduced: Boolean = false): StaggeredReactionMask {
        if (isMotionReduced || !reactionActive) {
            currentStage = ReactionStage.SETTLE_HOLD
            return StaggeredReactionMask()
        }
        activeElapsedSec += dtSec.coerceIn(0.001f, 0.05f)
        val t = activeElapsedSec

        currentStage = when {
            t < 0.02f -> ReactionStage.STIMULUS
            t < 0.06f -> ReactionStage.EYE_SACCADE
            t < 0.11f -> ReactionStage.EYEBROW_LEAD
            t < 0.17f -> ReactionStage.HEAD_NECK_LEAD
            t < 0.23f -> ReactionStage.CHEEK_ADJUST
            t < 0.29f -> ReactionStage.MOUTH_ADJUST
            t < 0.39f -> ReactionStage.BODY_POSTURE
            else -> {
                if (t > 0.65f) reactionActive = false
                ReactionStage.SETTLE_HOLD
            }
        }

        fun window(start: Float, span: Float): Float = ((t - start) / span).coerceIn(0.18f, 1f)

        return StaggeredReactionMask(
            stage = currentStage,
            eyeGain = window(0.00f, 0.07f),
            browGain = window(0.04f, 0.09f),
            headGain = window(0.08f, 0.11f),
            cheekGain = window(0.11f, 0.12f),
            mouthGain = window(0.14f, 0.13f),
            bodyGain = window(0.19f, 0.16f)
        )
    }
}

/**
 * Generates subtle involuntary micro-expressions (brief brow twitches, soft smile ripples,
 * or alert pupil pulses) layered smoothly over resting expressions.
 */
class MicroExpressionController {
    private var timerSec: Float = 2.4f
    private var activePulseSec: Float = 0f
    private var pulseDurationSec: Float = 0.36f
    private var pulseType: Int = 0
    private var seq: Int = 0

    data class MicroExpressionDelta(
        val leftBrowLiftDelta: Float = 0f,
        val rightBrowLiftDelta: Float = 0f,
        val smileDelta: Float = 0f,
        val pupilDelta: Float = 0f,
        val squintDelta: Float = 0f
    )

    fun step(dtSec: Float, isCalm: Boolean, curiosity: Float, isMotionReduced: Boolean): MicroExpressionDelta {
        if (isMotionReduced) {
            activePulseSec = 0f
            return MicroExpressionDelta()
        }
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        if (activePulseSec > 0f) {
            activePulseSec = (activePulseSec - safeDt).coerceAtLeast(0f)
            val norm = 1f - (activePulseSec / pulseDurationSec).coerceIn(0f, 1f)
            val env = sin(norm * PI.toFloat()).coerceIn(0f, 1f)
            return when (pulseType) {
                0 -> MicroExpressionDelta(leftBrowLiftDelta = 0.14f * env, pupilDelta = 0.04f * env)
                1 -> MicroExpressionDelta(smileDelta = 0.10f * env, squintDelta = 0.08f * env)
                else -> MicroExpressionDelta(
                    leftBrowLiftDelta = 0.08f * env,
                    rightBrowLiftDelta = -0.05f * env,
                    pupilDelta = 0.05f * env
                )
            }
        }
        timerSec -= safeDt * (0.85f + curiosity * 0.45f)
        if (timerSec <= 0f && isCalm) {
            seq++
            pulseType = seq % 3
            pulseDurationSec = 0.28f + (seq % 3) * 0.06f
            activePulseSec = pulseDurationSec
            timerSec = 3.0f + (seq % 4) * 0.9f
        } else if (!isCalm) {
            timerSec = timerSec.coerceAtLeast(1.2f)
        }
        return MicroExpressionDelta()
    }
}

/**
 * Coordinates eye gaze lead with gradual neck/head follow-through so eyes glance first
 * and the head smoothly catches up within safe ergonomic limits.
 */
class HeadNeckGazeCoordinator {
    var state: HeadNeckGazeState = HeadNeckGazeState()
        private set

    fun step(
        dtSec: Float,
        desiredLookX: Float,
        desiredLookY: Float,
        emotionHeadTiltDeg: Float,
        headLeadGain: Float,
        isMotionReduced: Boolean = false
    ): HeadNeckGazeState {
        val targetYaw = (desiredLookX * 0.52f).coerceIn(-0.90f, 0.90f) * headLeadGain
        val targetPitch = (desiredLookY * 9.5f).coerceIn(-16f, 16f) * headLeadGain
        val targetTilt = emotionHeadTiltDeg.coerceIn(-24f, 24f) * headLeadGain
        val targetNeckLean = (desiredLookY * 4.5f).coerceIn(-10f, 10f) * headLeadGain
        val targetNeckTwist = (desiredLookX * 0.24f).coerceIn(-0.45f, 0.45f) * headLeadGain

        state = if (isMotionReduced) {
            HeadNeckGazeState(
                headYawRatio = targetYaw,
                headPitchDeg = targetPitch,
                headTiltDeg = targetTilt,
                neckLeanDeg = targetNeckLean,
                neckTwistRatio = targetNeckTwist
            ).clamped()
        } else {
            val aHead = (1f - exp(-9.5f * dtSec.coerceIn(0.001f, 0.05f))).coerceIn(0f, 1f)
            val aNeck = (1f - exp(-6.8f * dtSec.coerceIn(0.001f, 0.05f))).coerceIn(0f, 1f)
            fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
            HeadNeckGazeState(
                headYawRatio = lerp(state.headYawRatio, targetYaw, aHead),
                headPitchDeg = lerp(state.headPitchDeg, targetPitch, aHead),
                headTiltDeg = lerp(state.headTiltDeg, targetTilt, aHead),
                neckLeanDeg = lerp(state.neckLeanDeg, targetNeckLean, aNeck),
                neckTwistRatio = lerp(state.neckTwistRatio, targetNeckTwist, aNeck)
            ).clamped()
        }
        return state
    }
}

/**
 * Translates continuous emotion profiles + expression targets + timing + micro-expressions
 * into a unified [FacialRigState] target.
 */
class FaceExpressionSystem {
    fun buildTargetRig(
        baseProfile: ExpressionProfile,
        emotionProfile: EmotionProfile,
        blinkClosure: Float,
        gazeX: Float,
        gazeY: Float,
        micro: MicroExpressionController.MicroExpressionDelta,
        mask: StaggeredReactionMask,
        geometry: FacialGeometryParams
    ): FacialRigState {
        val raw = FacialRigState.fromExpressionProfile(
            profile = baseProfile,
            blinkClosure = blinkClosure,
            gazeX = gazeX,
            gazeY = gazeY,
            geometry = geometry
        )
        val neutral = FacialRigState.fromExpressionProfile(
            profile = ExpressionProfile(),
            blinkClosure = blinkClosure,
            gazeX = gazeX,
            gazeY = gazeY,
            geometry = geometry
        )

        fun mix(neutralVal: Float, targetVal: Float, gain: Float) =
            neutralVal + (targetVal - neutralVal) * gain.coerceIn(0f, 1f)

        val arousalExcite = if (emotionProfile.category == EmotionCategory.SURPRISE ||
            emotionProfile.category == EmotionCategory.EXCITEMENT ||
            emotionProfile.category == EmotionCategory.CURIOSITY
        ) 1.08f else 1.0f

        return FacialRigState(
            geometry = geometry.clamped(),
            eye = raw.eye.copy(
                pupilScale = (mix(neutral.eye.pupilScale, raw.eye.pupilScale, mask.eyeGain) + micro.pupilDelta) * arousalExcite,
                irisBrightness = if (raw.eye.sparkle) 1.18f else 1.0f
            ),
            eyelid = raw.eyelid.copy(
                leftUpperOpenness = mix(neutral.eyelid.leftUpperOpenness, raw.eyelid.leftUpperOpenness, mask.eyeGain),
                rightUpperOpenness = mix(neutral.eyelid.rightUpperOpenness, raw.eyelid.rightUpperOpenness, mask.eyeGain),
                leftLowerRaise = (mix(neutral.eyelid.leftLowerRaise, raw.eyelid.leftLowerRaise, mask.cheekGain) + micro.squintDelta),
                rightLowerRaise = (mix(neutral.eyelid.rightLowerRaise, raw.eyelid.rightLowerRaise, mask.cheekGain) + micro.squintDelta)
            ),
            eyebrow = raw.eyebrow.copy(
                leftLift = mix(neutral.eyebrow.leftLift, raw.eyebrow.leftLift, mask.browGain) + micro.leftBrowLiftDelta,
                rightLift = mix(neutral.eyebrow.rightLift, raw.eyebrow.rightLift, mask.browGain) + micro.rightBrowLiftDelta,
                leftTilt = mix(neutral.eyebrow.leftTilt, raw.eyebrow.leftTilt, mask.browGain),
                rightTilt = mix(neutral.eyebrow.rightTilt, raw.eyebrow.rightTilt, mask.browGain),
                innerFurrow = mix(neutral.eyebrow.innerFurrow, raw.eyebrow.innerFurrow, mask.browGain)
            ),
            mouth = raw.mouth.copy(
                smileCurve = mix(neutral.mouth.smileCurve, raw.mouth.smileCurve, mask.mouthGain) + micro.smileDelta,
                jawOpen = mix(neutral.mouth.jawOpen, raw.mouth.jawOpen, mask.mouthGain),
                widthScale = mix(neutral.mouth.widthScale, raw.mouth.widthScale, mask.mouthGain),
                skew = mix(neutral.mouth.skew, raw.mouth.skew, mask.mouthGain),
                lipPout = mix(neutral.mouth.lipPout, raw.mouth.lipPout, mask.mouthGain)
            ),
            cheek = raw.cheek.copy(
                blush = mix(neutral.cheek.blush, raw.cheek.blush, mask.cheekGain),
                leftRaise = mix(neutral.cheek.leftRaise, raw.cheek.leftRaise, mask.cheekGain),
                rightRaise = mix(neutral.cheek.rightRaise, raw.cheek.rightRaise, mask.cheekGain),
                puff = mix(neutral.cheek.puff, raw.cheek.puff, mask.cheekGain)
            ),
            activeReactionStage = mask.stage.name
        ).clamped()
    }
}

/**
 * Full real-time facial rig pipeline coordinating eye, eyelid, eyebrow, mouth, cheek,
 * head/neck gaze, micro-expressions, and 8-stage staggered reaction appeal.
 */
class FacialAnimationPipeline(
    var geometry: FacialGeometryParams = FacialGeometry.paramsFor(FaceShape.OVAL)
) {
    val eyeController = EyeController()
    val eyelidController = EyelidController()
    val eyebrowController = EyebrowController()
    val mouthController = MouthController()
    val cheekController = CheekController()
    val reactionTiming = ReactionTimingSystem()
    val microExpressionController = MicroExpressionController()
    val headNeckGazeCoordinator = HeadNeckGazeCoordinator()
    private val expressionSystem = FaceExpressionSystem()

    var currentState: FacialRigState = FacialRigState(geometry = geometry)
        private set

    fun setFaceShape(faceShape: FaceShape, jawStyle: JawStyle = FacialGeometry.defaultJawFor(faceShape)) {
        geometry = FacialGeometry.paramsFor(faceShape, jawStyle)
        currentState = currentState.copy(geometry = geometry).clamped()
    }

    fun notifyStimulus() {
        reactionTiming.triggerStimulus()
    }

    fun step(
        dtSec: Float,
        targetProfile: ExpressionProfile,
        emotionProfile: EmotionProfile,
        blinkClosure: Float,
        gazeX: Float,
        gazeY: Float,
        isCalm: Boolean = true,
        curiosityLevel: Float = 0.5f,
        isMotionReduced: Boolean = false
    ): FacialRigState {
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        val mask = reactionTiming.step(safeDt, isMotionReduced)
        val micro = microExpressionController.step(safeDt, isCalm, curiosityLevel, isMotionReduced)
        val rigTarget = expressionSystem.buildTargetRig(
            baseProfile = targetProfile,
            emotionProfile = emotionProfile,
            blinkClosure = blinkClosure,
            gazeX = gazeX,
            gazeY = gazeY,
            micro = micro,
            mask = mask,
            geometry = geometry
        )

        val headGaze = headNeckGazeCoordinator.step(
            dtSec = safeDt,
            desiredLookX = gazeX,
            desiredLookY = gazeY,
            emotionHeadTiltDeg = emotionProfile.headTiltDeg,
            headLeadGain = mask.headGain,
            isMotionReduced = isMotionReduced
        )

        currentState = FacialRigState(
            geometry = geometry,
            eye = eyeController.step(safeDt, rigTarget.eye, isMotionReduced),
            eyelid = eyelidController.step(safeDt, rigTarget.eyelid, isMotionReduced),
            eyebrow = eyebrowController.step(safeDt, rigTarget.eyebrow, isMotionReduced),
            mouth = mouthController.step(safeDt, rigTarget.mouth, isMotionReduced),
            cheek = cheekController.step(safeDt, rigTarget.cheek, isMotionReduced),
            headNeckGaze = headGaze,
            activeReactionStage = mask.stage.name
        ).clamped()
        return currentState
    }
}
