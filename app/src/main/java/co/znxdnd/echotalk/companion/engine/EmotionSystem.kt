package co.znxdnd.echotalk.companion.engine

import co.znxdnd.echotalk.companion.model.ExpressionProfile
import co.znxdnd.echotalk.companion.model.FacialExpression
import kotlin.math.exp

/**
 * Rich emotional categories supporting nuanced facial & full-body expression synchronization.
 */
enum class EmotionCategory(val mappedExpression: FacialExpression) {
    NEUTRAL(FacialExpression.NEUTRAL),
    HAPPINESS(FacialExpression.HAPPY),
    EXCITEMENT(FacialExpression.EXCITED),
    CURIOSITY(FacialExpression.CURIOUS),
    INTEREST(FacialExpression.CURIOUS),
    CONFUSION(FacialExpression.CONFUSED),
    SURPRISE(FacialExpression.SURPRISED),
    SLEEPINESS(FacialExpression.SLEEPY),
    BOREDOM(FacialExpression.SLEEPY),
    PLAYFULNESS(FacialExpression.HAPPY),
    MISCHIEF(FacialExpression.SMUG),
    FRUSTRATION(FacialExpression.ANNOYED),
    DISAPPOINTMENT(FacialExpression.SAD),
    SHYNESS(FacialExpression.SHY),
    EMBARRASSMENT(FacialExpression.EMBARRASSED),
    CALMNESS(FacialExpression.NEUTRAL),
    CONTENTMENT(FacialExpression.PROUD),
    AFFECTIONATE(FacialExpression.HAPPY),
    FOCUSED(FacialExpression.FOCUSED)
}

/**
 * Distinct full-body movement personality parameters driven by each emotional state:
 * influences movement speed, animation cadence, spine posture, shoulder tension,
 * stride amplitude, head tilt/nod, and gaze stability.
 */
data class EmotionPersonalityBehavior(
    val movementSpeedMultiplier: Float = 1.0f,
    val cadenceMultiplier: Float = 1.0f,
    val strideScale: Float = 1.0f,
    val spineSlouchDeg: Float = 0f,      // + forward crouch/slump, - upright pride
    val shoulderTension: Float = 0f,     // + raised/inward tense, - loose relaxed
    val gazeStability: Float = 0.7f,     // 1.0 = locked alert attention, 0.2 = wandering/shy
    val bounceScale: Float = 1.0f,
    val forceMultiplier: Float = 1.0f,
    val accelerationScale: Float = 1.0f,
    val postureOpenness: Float = 0.55f,  // 0 = closed/protective, 1 = open/expansive
    val gestureFrequencyScale: Float = 1.0f
)

/**
 * Complete coordinated emotional snapshot combining facial geometry, gaze bias,
 * eyebrow/mouth posture, subtle body-language deltas, and full-body movement personality.
 */
data class EmotionProfile(
    val category: EmotionCategory = EmotionCategory.NEUTRAL,
    val intensity: Float = 0.7f,
    val transitionSpeed: Float = 8.5f,
    val facialConfig: ExpressionProfile = FacialExpression.NEUTRAL.profile,
    val eyeDirectionX: Float = 0f,
    val eyeDirectionY: Float = 0f,
    val eyebrowPosition: Float = 0f,     // combined vertical brow lift (-1..1)
    val mouthShape: Float = 0.2f,          // smile/frown + openness summary (-1..1)
    val headTiltDeg: Float = 0f,
    val headTurnRatio: Float = 0f,
    val bodyLeanDeg: Float = 0f,
    val torsoBobOffsetY: Float = 0f,
    val armGestureDeg: Float = 0f,
    val personalityBehavior: EmotionPersonalityBehavior = EmotionPersonalityBehavior()
)

data class EmotionStimulus(
    val category: EmotionCategory,
    val intensity: Float = 0.8f,
    val holdDurationSec: Float = 2.0f,
    val transitionSpeed: Float = 8.5f,
    val priority: Int = 1
)

data class EmotionTriggerContext(
    val eventType: String,
    val magnitude: Float = 1.0f,
    val idleSeconds: Float = 0f,
    val nearUserTap: Boolean = false
)

/**
 * Evaluates user interactions or environmental events to produce emotional stimuli.
 */
interface EmotionTrigger {
    fun evaluateTrigger(context: EmotionTriggerContext): EmotionStimulus?
}

class DefaultCompanionEmotionTrigger : EmotionTrigger {
    override fun evaluateTrigger(context: EmotionTriggerContext): EmotionStimulus? {
        return when (context.eventType) {
            "tap_head" -> EmotionStimulus(EmotionCategory.AFFECTIONATE, intensity = 0.9f, holdDurationSec = 2.2f, transitionSpeed = 10f, priority = 3)
            "tap_body" -> EmotionStimulus(EmotionCategory.PLAYFULNESS, intensity = 0.85f, holdDurationSec = 2.0f, transitionSpeed = 10f, priority = 3)
            "multi_tap" -> EmotionStimulus(EmotionCategory.SHYNESS, intensity = 0.95f, holdDurationSec = 2.6f, transitionSpeed = 9f, priority = 4)
            "drag_start" -> EmotionStimulus(EmotionCategory.SURPRISE, intensity = 0.85f, holdDurationSec = 1.1f, transitionSpeed = 13f, priority = 4)
            "pull_success" -> EmotionStimulus(EmotionCategory.EXCITEMENT, intensity = 0.9f, holdDurationSec = 2.2f, transitionSpeed = 9f, priority = 3)
            "pull_focus" -> EmotionStimulus(EmotionCategory.MISCHIEF, intensity = 0.78f, holdDurationSec = 1.8f, transitionSpeed = 7.5f, priority = 2)
            "grip_lost" -> EmotionStimulus(EmotionCategory.DISAPPOINTMENT, intensity = 0.75f, holdDurationSec = 1.6f, transitionSpeed = 9f, priority = 3)
            "user_override" -> EmotionStimulus(EmotionCategory.SHYNESS, intensity = 0.65f, holdDurationSec = 1.3f, transitionSpeed = 11f, priority = 3)
            "surface_vanished" -> EmotionStimulus(EmotionCategory.CONFUSION, intensity = 0.82f, holdDurationSec = 1.8f, transitionSpeed = 10f, priority = 3)
            "new_ui_element" -> EmotionStimulus(EmotionCategory.CURIOSITY, intensity = 0.8f, holdDurationSec = 2.3f, transitionSpeed = 7f, priority = 2)
            "ui_moving" -> EmotionStimulus(EmotionCategory.INTEREST, intensity = 0.75f, holdDurationSec = 1.8f, transitionSpeed = 8f, priority = 2)
            "idle_rest" -> EmotionStimulus(
                if (context.idleSeconds > 18f) EmotionCategory.SLEEPINESS else EmotionCategory.CALMNESS,
                intensity = 0.65f,
                holdDurationSec = 3.5f,
                transitionSpeed = 4.5f,
                priority = 1
            )
            "bored" -> EmotionStimulus(EmotionCategory.BOREDOM, intensity = 0.7f, holdDurationSec = 3.0f, transitionSpeed = 4.2f, priority = 1)
            "game_won" -> EmotionStimulus(EmotionCategory.EXCITEMENT, intensity = 1.0f, holdDurationSec = 3.0f, transitionSpeed = 10.5f, priority = 4)
            "message_failed" -> EmotionStimulus(EmotionCategory.FRUSTRATION, intensity = 0.72f, holdDurationSec = 1.8f, transitionSpeed = 8f, priority = 2)
            else -> null
        }
    }
}

/**
 * Smoothly blends two [EmotionProfile] snapshots including facial expression shapes,
 * gaze offsets, and coordinated head/torso/arm body language & movement personality.
 */
object EmotionBlender {

    fun profileFor(category: EmotionCategory, intensity: Float = 0.8f): EmotionProfile {
        val k = intensity.coerceIn(0.15f, 1.0f)
        val baseFacial = category.mappedExpression.profile
        return when (category) {
            EmotionCategory.HAPPINESS -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 9.0f,
                facialConfig = baseFacial, eyebrowPosition = 0.25f * k, mouthShape = 0.85f * k,
                headTiltDeg = 4f * k, bodyLeanDeg = -2f * k, torsoBobOffsetY = -1.2f * k, armGestureDeg = -14f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.12f, 1.15f, 1.06f, -2f * k, -0.2f, 0.78f, 1.15f, 1.10f, 1.12f, 0.78f, 1.25f)
            )
            EmotionCategory.EXCITEMENT -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 11.5f,
                facialConfig = baseFacial, eyebrowPosition = 0.65f * k, mouthShape = 0.95f * k,
                headTiltDeg = -5f * k, bodyLeanDeg = 4f * k, torsoBobOffsetY = -2.4f * k, armGestureDeg = -32f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.34f, 1.38f, 1.18f, -5f * k, -0.3f, 0.85f, 1.45f, 1.32f, 1.38f, 0.92f, 1.55f)
            )
            EmotionCategory.CURIOSITY -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 7.2f,
                facialConfig = baseFacial, eyeDirectionX = 0.35f * k, eyebrowPosition = 0.42f * k, mouthShape = 0.16f,
                headTiltDeg = 13f * k, headTurnRatio = 0.22f * k, bodyLeanDeg = 5f * k, armGestureDeg = -8f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.86f, 0.90f, 0.92f, 6f * k, 0.15f, 0.92f, 0.90f, 0.92f, 0.88f, 0.62f, 1.08f)
            )
            EmotionCategory.INTEREST -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 8.0f,
                facialConfig = FacialExpression.CURIOUS.profile.copy(cheekBlush = 0.28f),
                eyeDirectionX = 0.2f * k, eyebrowPosition = 0.32f * k, mouthShape = 0.3f * k,
                headTiltDeg = 7f * k, bodyLeanDeg = 4f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.96f, 1.05f, 0.98f, 3f * k, 0.1f, 0.96f, 1.0f, 0.98f, 0.96f, 0.65f, 1.05f)
            )
            EmotionCategory.CONFUSION -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 8.5f,
                facialConfig = baseFacial, eyebrowPosition = 0.15f, mouthShape = -0.25f * k,
                headTiltDeg = -14f * k, headTurnRatio = -0.15f * k, bodyLeanDeg = -3f * k, armGestureDeg = -18f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.68f, 0.74f, 0.78f, 4f * k, 0.35f, 0.42f, 0.72f, 0.74f, 0.68f, 0.44f, 0.85f)
            )
            EmotionCategory.SURPRISE -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 13.0f,
                facialConfig = baseFacial, eyebrowPosition = 0.85f * k, mouthShape = 0.6f * k,
                headTiltDeg = 0f, bodyLeanDeg = -6f * k, torsoBobOffsetY = -2f * k, armGestureDeg = -26f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.40f, 1.44f, 1.10f, -8f * k, 0.65f, 0.95f, 1.38f, 1.35f, 1.50f, 0.86f, 1.40f)
            )
            EmotionCategory.SLEEPINESS -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 4.2f,
                facialConfig = baseFacial, eyeDirectionY = 0.25f * k, eyebrowPosition = -0.25f * k, mouthShape = 0.05f,
                headTiltDeg = 9f * k, bodyLeanDeg = 3f * k, torsoBobOffsetY = 1.6f * k, armGestureDeg = 6f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.58f, 0.56f, 0.72f, 10f * k, -0.6f, 0.28f, 0.52f, 0.58f, 0.52f, 0.32f, 0.35f)
            )
            EmotionCategory.BOREDOM -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 4.5f,
                facialConfig = FacialExpression.SLEEPY.profile.copy(leftEyeOpenness = 0.56f, rightEyeOpenness = 0.56f),
                eyeDirectionX = -0.35f * k, eyeDirectionY = -0.15f, eyebrowPosition = -0.18f * k, mouthShape = -0.12f,
                headTiltDeg = -8f * k, bodyLeanDeg = -2f * k, torsoBobOffsetY = 1.2f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.64f, 0.62f, 0.78f, 8f * k, -0.5f, 0.25f, 0.58f, 0.65f, 0.60f, 0.35f, 0.45f)
            )
            EmotionCategory.PLAYFULNESS -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 9.5f,
                facialConfig = FacialExpression.HAPPY.profile.copy(mouthSkew = 0.35f * k, sparkleEyes = true),
                eyebrowPosition = 0.35f * k, mouthShape = 0.75f * k,
                headTiltDeg = 10f * k, headTurnRatio = 0.16f * k, bodyLeanDeg = 3f * k, armGestureDeg = -22f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.20f, 1.24f, 1.12f, 2f * k, -0.25f, 0.75f, 1.32f, 1.18f, 1.24f, 0.85f, 1.38f)
            )
            EmotionCategory.MISCHIEF -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 8.5f,
                facialConfig = baseFacial, eyeDirectionX = 0.4f * k, eyebrowPosition = 0.2f * k, mouthShape = 0.55f * k,
                headTiltDeg = -9f * k, headTurnRatio = 0.25f * k, bodyLeanDeg = 6f * k, armGestureDeg = -16f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.06f, 1.12f, 0.96f, 7f * k, 0.15f, 0.82f, 1.10f, 1.08f, 1.15f, 0.58f, 1.20f)
            )
            EmotionCategory.FRUSTRATION -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 9.0f,
                facialConfig = baseFacial, eyebrowPosition = -0.48f * k, mouthShape = -0.45f * k,
                headTiltDeg = -6f * k, bodyLeanDeg = -4f * k, torsoBobOffsetY = 0.8f * k, armGestureDeg = 10f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.14f, 1.18f, 1.04f, 4f * k, 0.7f, 0.65f, 0.88f, 1.22f, 1.28f, 0.38f, 1.12f)
            )
            EmotionCategory.DISAPPOINTMENT -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 6.5f,
                facialConfig = baseFacial, eyeDirectionY = 0.38f * k, eyebrowPosition = -0.15f * k, mouthShape = -0.62f * k,
                headTiltDeg = 6f * k, bodyLeanDeg = 5f * k, torsoBobOffsetY = 1.8f * k, armGestureDeg = 8f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.66f, 0.68f, 0.76f, 11f * k, 0.25f, 0.35f, 0.60f, 0.64f, 0.58f, 0.26f, 0.48f)
            )
            EmotionCategory.SHYNESS -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 7.5f,
                facialConfig = baseFacial, eyeDirectionX = -0.35f * k, eyeDirectionY = 0.2f * k, eyebrowPosition = 0.18f * k,
                mouthShape = 0.42f * k, headTiltDeg = 11f * k, headTurnRatio = -0.25f * k, bodyLeanDeg = -3f * k, armGestureDeg = 14f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.72f, 0.76f, 0.74f, 8f * k, 0.55f, 0.32f, 0.75f, 0.72f, 0.70f, 0.22f, 0.62f)
            )
            EmotionCategory.EMBARRASSMENT -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 8.8f,
                facialConfig = baseFacial, eyeDirectionX = 0.42f * k, eyebrowPosition = 0.22f * k,
                mouthShape = 0.12f, headTiltDeg = -10f * k, headTurnRatio = 0.28f * k, bodyLeanDeg = -4f * k, armGestureDeg = 18f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.78f, 0.84f, 0.80f, 6f * k, 0.58f, 0.35f, 0.82f, 0.78f, 0.76f, 0.24f, 0.70f)
            )
            EmotionCategory.CALMNESS -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 5.0f,
                facialConfig = FacialExpression.NEUTRAL.profile.copy(mouthCurve = 0.32f, cheekBlush = 0.24f),
                mouthShape = 0.32f * k, headTiltDeg = 2f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.80f, 0.82f, 0.92f, 0f, -0.45f, 0.68f, 0.84f, 0.82f, 0.78f, 0.64f, 0.68f)
            )
            EmotionCategory.CONTENTMENT -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 5.8f,
                facialConfig = baseFacial, eyebrowPosition = 0.25f * k, mouthShape = 0.7f * k,
                headTiltDeg = 5f * k, torsoBobOffsetY = -0.5f * k,
                personalityBehavior = EmotionPersonalityBehavior(0.84f, 0.85f, 0.94f, -2f * k, -0.50f, 0.72f, 0.90f, 0.88f, 0.84f, 0.70f, 0.75f)
            )
            EmotionCategory.AFFECTIONATE -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 8.5f,
                facialConfig = FacialExpression.HAPPY.profile.copy(cheekBlush = 0.72f, sparkleEyes = true),
                eyebrowPosition = 0.32f * k, mouthShape = 0.88f * k,
                headTiltDeg = 12f * k, bodyLeanDeg = 3f * k, armGestureDeg = -18f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.04f, 1.08f, 1.0f, 2f * k, -0.25f, 0.88f, 1.18f, 1.02f, 1.04f, 0.82f, 1.15f)
            )
            EmotionCategory.FOCUSED -> EmotionProfile(
                category = category, intensity = k, transitionSpeed = 9.0f,
                facialConfig = baseFacial, eyebrowPosition = -0.22f * k, mouthShape = 0.05f,
                headTiltDeg = -4f * k, bodyLeanDeg = 6f * k,
                personalityBehavior = EmotionPersonalityBehavior(1.10f, 1.12f, 1.02f, -3f * k, 0.20f, 1.00f, 0.95f, 1.16f, 1.18f, 0.55f, 0.85f)
            )
            EmotionCategory.NEUTRAL -> EmotionProfile(category = category, intensity = k)
        }
    }

    fun blend(from: EmotionProfile, to: EmotionProfile, alpha: Float): EmotionProfile {
        val t = alpha.coerceIn(0f, 1f)
        val s = t * t * (3f - 2f * t)
        fun l(a: Float, b: Float) = a + (b - a) * s
        val aF = from.facialConfig
        val bF = to.facialConfig
        val aP = from.personalityBehavior
        val bP = to.personalityBehavior
        return EmotionProfile(
            category = if (s > 0.5f) to.category else from.category,
            intensity = l(from.intensity, to.intensity),
            transitionSpeed = l(from.transitionSpeed, to.transitionSpeed),
            facialConfig = ExpressionProfile(
                leftEyeOpenness = l(aF.leftEyeOpenness, bF.leftEyeOpenness),
                rightEyeOpenness = l(aF.rightEyeOpenness, bF.rightEyeOpenness),
                eyeSquint = l(aF.eyeSquint, bF.eyeSquint),
                pupilScale = l(aF.pupilScale, bF.pupilScale),
                leftBrowLift = l(aF.leftBrowLift, bF.leftBrowLift),
                rightBrowLift = l(aF.rightBrowLift, bF.rightBrowLift),
                leftBrowTilt = l(aF.leftBrowTilt, bF.leftBrowTilt),
                rightBrowTilt = l(aF.rightBrowTilt, bF.rightBrowTilt),
                mouthCurve = l(aF.mouthCurve, bF.mouthCurve),
                mouthOpen = l(aF.mouthOpen, bF.mouthOpen),
                mouthWidth = l(aF.mouthWidth, bF.mouthWidth),
                mouthSkew = l(aF.mouthSkew, bF.mouthSkew),
                cheekBlush = l(aF.cheekBlush, bF.cheekBlush),
                sparkleEyes = if (s > 0.45f) bF.sparkleEyes else aF.sparkleEyes
            ),
            eyeDirectionX = l(from.eyeDirectionX, to.eyeDirectionX),
            eyeDirectionY = l(from.eyeDirectionY, to.eyeDirectionY),
            eyebrowPosition = l(from.eyebrowPosition, to.eyebrowPosition),
            mouthShape = l(from.mouthShape, to.mouthShape),
            headTiltDeg = l(from.headTiltDeg, to.headTiltDeg),
            headTurnRatio = l(from.headTurnRatio, to.headTurnRatio),
            bodyLeanDeg = l(from.bodyLeanDeg, to.bodyLeanDeg),
            torsoBobOffsetY = l(from.torsoBobOffsetY, to.torsoBobOffsetY),
            armGestureDeg = l(from.armGestureDeg, to.armGestureDeg),
            personalityBehavior = EmotionPersonalityBehavior(
                movementSpeedMultiplier = l(aP.movementSpeedMultiplier, bP.movementSpeedMultiplier),
                cadenceMultiplier = l(aP.cadenceMultiplier, bP.cadenceMultiplier),
                strideScale = l(aP.strideScale, bP.strideScale),
                spineSlouchDeg = l(aP.spineSlouchDeg, bP.spineSlouchDeg),
                shoulderTension = l(aP.shoulderTension, bP.shoulderTension),
                gazeStability = l(aP.gazeStability, bP.gazeStability),
                bounceScale = l(aP.bounceScale, bP.bounceScale),
                forceMultiplier = l(aP.forceMultiplier, bP.forceMultiplier),
                accelerationScale = l(aP.accelerationScale, bP.accelerationScale),
                postureOpenness = l(aP.postureOpenness, bP.postureOpenness),
                gestureFrequencyScale = l(aP.gestureFrequencyScale, bP.gestureFrequencyScale)
            )
        )
    }
}

/**
 * Coordinates smooth emotional state transitions, pause holds before decay,
 * continuous multi-emotion blending, trigger evaluation, and combined facial + physical expressiveness.
 */
data class MultiEmotionBlendState(
    val weights: Map<EmotionCategory, Float> = mapOf(EmotionCategory.CALMNESS to 0.7f),
    val primary: EmotionCategory = EmotionCategory.CALMNESS,
    val secondary: EmotionCategory? = null,
    val secondaryWeight: Float = 0f
)

class EmotionController(
    private val trigger: EmotionTrigger = DefaultCompanionEmotionTrigger()
) {
    var currentEmotion: EmotionCategory = EmotionCategory.CALMNESS
        private set
    var baselineEmotion: EmotionCategory = EmotionCategory.CALMNESS
        private set
    var currentProfile: EmotionProfile = EmotionBlender.profileFor(EmotionCategory.CALMNESS, 0.7f)
        private set
    var multiEmotionBlend: MultiEmotionBlendState = MultiEmotionBlendState()
        private set

    private val emotionChannelWeights = LinkedHashMap<EmotionCategory, Float>()
    private var targetProfile: EmotionProfile = currentProfile
    private var holdRemainingSec: Float = 0f
    private var activePriority: Int = 0
    private var settlePauseSec: Float = 0f

    init {
        emotionChannelWeights[EmotionCategory.CALMNESS] = 0.70f
    }

    fun setBaselineEmotion(category: EmotionCategory, intensity: Float = 0.65f) {
        baselineEmotion = category
        val clamped = intensity.coerceIn(0.1f, 1.0f)
        emotionChannelWeights[category] = maxOf(emotionChannelWeights[category] ?: 0f, clamped * 0.72f)
        if (holdRemainingSec <= 0f) {
            setEmotion(category, intensity = intensity, holdDurationSec = 0f, priority = 0)
        }
    }

    /**
     * Injects an additive continuous emotion contribution (e.g., blending Curiosity + Joy or Caution + Interest)
     * with opposing-emotion damping so mixed emotions coexist organically without jarring jumps.
     */
    fun addEmotionBlend(category: EmotionCategory, deltaWeight: Float) {
        val current = emotionChannelWeights[category] ?: 0f
        val next = (current + deltaWeight).coerceIn(0f, 1f)
        if (next <= 0.02f) {
            emotionChannelWeights.remove(category)
        } else {
            emotionChannelWeights[category] = next
            if (category != EmotionCategory.CALMNESS && category != baselineEmotion) {
                val calmW = emotionChannelWeights[EmotionCategory.CALMNESS]
                if (calmW != null) {
                    val dampedCalm = (calmW * (1f - next * 0.50f)).coerceIn(0f, 1f)
                    if (dampedCalm <= 0.03f) emotionChannelWeights.remove(EmotionCategory.CALMNESS)
                    else emotionChannelWeights[EmotionCategory.CALMNESS] = dampedCalm
                }
            }
            // Gently attenuate strongly contradictory polar opposites
            val opposites = opposingEmotions(category)
            for (opp in opposites) {
                val oppW = emotionChannelWeights[opp] ?: continue
                val damped = (oppW * (1f - next * 0.45f)).coerceIn(0f, 1f)
                if (damped <= 0.03f) emotionChannelWeights.remove(opp) else emotionChannelWeights[opp] = damped
            }
        }
        recomputeBlendSummary()
    }

    fun synthesizeBlendedProfile(): EmotionProfile {
        val sorted = emotionChannelWeights.entries
            .filter { it.value > 0.04f }
            .sortedByDescending { it.value }
        if (sorted.isEmpty()) return EmotionBlender.profileFor(baselineEmotion, 0.65f)
        val top = sorted.first()
        var blended = EmotionBlender.profileFor(top.key, top.value.coerceIn(0.2f, 1f))
        if (sorted.size >= 2) {
            val second = sorted[1]
            val ratio = (second.value / (top.value + second.value).coerceAtLeast(0.01f)).coerceIn(0f, 0.48f)
            val secProfile = EmotionBlender.profileFor(second.key, second.value.coerceIn(0.2f, 1f))
            blended = EmotionBlender.blend(blended, secProfile, ratio)
        }
        return blended
    }

    private fun opposingEmotions(category: EmotionCategory): List<EmotionCategory> = when (category) {
        EmotionCategory.HAPPINESS, EmotionCategory.EXCITEMENT, EmotionCategory.PLAYFULNESS ->
            listOf(EmotionCategory.DISAPPOINTMENT, EmotionCategory.FRUSTRATION, EmotionCategory.BOREDOM)
        EmotionCategory.SLEEPINESS ->
            listOf(EmotionCategory.EXCITEMENT, EmotionCategory.SURPRISE)
        EmotionCategory.FRUSTRATION, EmotionCategory.DISAPPOINTMENT, EmotionCategory.BOREDOM ->
            listOf(
                EmotionCategory.HAPPINESS,
                EmotionCategory.EXCITEMENT,
                EmotionCategory.PLAYFULNESS,
                EmotionCategory.CALMNESS,
                EmotionCategory.CONTENTMENT
            )
        EmotionCategory.SURPRISE ->
            listOf(EmotionCategory.BOREDOM, EmotionCategory.SLEEPINESS)
        else -> emptyList()
    }

    private fun recomputeBlendSummary() {
        val sorted = emotionChannelWeights.entries
            .filter { it.value > 0.03f }
            .sortedByDescending { it.value }
        val primary = sorted.firstOrNull()?.key ?: currentEmotion
        val secondary = sorted.getOrNull(1)?.key
        val secWeight = sorted.getOrNull(1)?.value ?: 0f
        multiEmotionBlend = MultiEmotionBlendState(
            weights = emotionChannelWeights.toMap(),
            primary = primary,
            secondary = secondary,
            secondaryWeight = secWeight
        )
    }

    fun setEmotion(
        category: EmotionCategory,
        intensity: Float = 0.82f,
        holdDurationSec: Float = 2.0f,
        transitionSpeed: Float? = null,
        priority: Int = 2,
        immediate: Boolean = false
    ): Boolean {
        if (!immediate && holdRemainingSec > 0.15f && priority < activePriority) {
            return false
        }
        val clampedIntensity = intensity.coerceIn(0.15f, 1.0f)
        addEmotionBlend(category, clampedIntensity * 0.85f)
        val built = EmotionBlender.profileFor(category, clampedIntensity)
        targetProfile = if (transitionSpeed != null) {
            built.copy(transitionSpeed = transitionSpeed)
        } else {
            built
        }
        currentEmotion = category
        holdRemainingSec = holdDurationSec.coerceAtLeast(0f)
        activePriority = priority
        settlePauseSec = 0.18f
        if (immediate) {
            currentProfile = targetProfile
        }
        return true
    }

    val continuityEngine: EmotionalContinuityEngine = EmotionalContinuityEngine()
    val moodState: MoodState get() = continuityEngine.moodState
    val emotionHistory: EmotionHistory get() = continuityEngine.history

    fun recordEmotionEvent(event: EmotionEvent): MoodState {
        val updatedMood = continuityEngine.recordEvent(event)
        setBaselineEmotion(updatedMood.suggestedBaselineEmotion(), updatedMood.intensity)
        if (event.immediateStimulus != null) {
            setEmotion(
                category = event.immediateStimulus,
                intensity = event.intensity.coerceIn(0.25f, 0.95f),
                holdDurationSec = 2.0f,
                priority = event.priority
            )
        }
        return updatedMood
    }

    fun restoreMood(snapshot: MoodState) {
        continuityEngine.restoreMood(snapshot)
        setBaselineEmotion(snapshot.suggestedBaselineEmotion(), snapshot.intensity)
    }

    fun processTrigger(context: EmotionTriggerContext): EmotionStimulus? {
        val stimulus = trigger.evaluateTrigger(context) ?: return null
        continuityEngine.recordEvent(
            EmotionEvent(
                eventType = context.eventType,
                category = stimulus.category,
                intensity = stimulus.intensity,
                priority = stimulus.priority
            )
        )
        setBaselineEmotion(continuityEngine.moodState.suggestedBaselineEmotion(), continuityEngine.moodState.intensity)
        setEmotion(
            category = stimulus.category,
            intensity = stimulus.intensity,
            holdDurationSec = stimulus.holdDurationSec,
            transitionSpeed = stimulus.transitionSpeed,
            priority = stimulus.priority
        )
        return stimulus
    }

    fun step(dtSec: Float, isMotionReduced: Boolean = false): EmotionProfile {
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        val updatedMood = continuityEngine.stepDecay(safeDt)
        if (baselineEmotion != updatedMood.suggestedBaselineEmotion() && holdRemainingSec <= 0f) {
            baselineEmotion = updatedMood.suggestedBaselineEmotion()
        }

        // Decay secondary continuous emotion channels smoothly toward baseline
        val keys = emotionChannelWeights.keys.toList()
        for (k in keys) {
            val w = emotionChannelWeights[k] ?: continue
            val targetFloor = if (k == baselineEmotion) updatedMood.intensity.coerceIn(0.35f, 0.72f) else 0f
            val next = w + (targetFloor - w) * (safeDt * 0.55f).coerceIn(0f, 0.25f)
            if (next < 0.03f && k != baselineEmotion) {
                emotionChannelWeights.remove(k)
            } else {
                emotionChannelWeights[k] = next.coerceIn(0f, 1f)
            }
        }
        recomputeBlendSummary()

        if (holdRemainingSec > 0f) {
            holdRemainingSec = (holdRemainingSec - safeDt).coerceAtLeast(0f)
            if (holdRemainingSec == 0f) {
                if (settlePauseSec > 0f) {
                    settlePauseSec = (settlePauseSec - safeDt).coerceAtLeast(0f)
                } else {
                    currentEmotion = baselineEmotion
                    targetProfile = EmotionBlender.profileFor(baselineEmotion, updatedMood.intensity.coerceIn(0.45f, 0.85f))
                    activePriority = 0
                }
            }
        } else if (currentEmotion != baselineEmotion) {
            if (settlePauseSec > 0f) {
                settlePauseSec = (settlePauseSec - safeDt).coerceAtLeast(0f)
            } else {
                currentEmotion = baselineEmotion
                targetProfile = EmotionBlender.profileFor(baselineEmotion, updatedMood.intensity.coerceIn(0.45f, 0.85f))
                activePriority = 0
            }
        }

        // Fold secondary blend gently into target profile when significant
        val effectiveTarget = if ((multiEmotionBlend.secondaryWeight) > 0.18f &&
            multiEmotionBlend.secondary != null &&
            multiEmotionBlend.secondary != targetProfile.category
        ) {
            val secProfile = EmotionBlender.profileFor(multiEmotionBlend.secondary!!, multiEmotionBlend.secondaryWeight)
            EmotionBlender.blend(targetProfile, secProfile, (multiEmotionBlend.secondaryWeight * 0.42f).coerceIn(0f, 0.36f))
        } else {
            targetProfile
        }

        if (isMotionReduced) {
            currentProfile = effectiveTarget
        } else {
            val alpha = (1f - exp(-effectiveTarget.transitionSpeed.coerceIn(2f, 16f) * safeDt)).coerceIn(0f, 1f)
            currentProfile = EmotionBlender.blend(currentProfile, effectiveTarget, alpha)
        }
        return currentProfile
    }
}

data class EmotionEvent(
    val eventType: String,
    val category: EmotionCategory,
    val intensity: Float = 0.65f,
    val timestampMs: Long = System.currentTimeMillis(),
    val priority: Int = 2,
    val immediateStimulus: EmotionCategory? = null
)

data class MoodState(
    val valence: Float = 0.25f,         // -1 (subdued/frustrated) .. +1 (cheerful/content)
    val arousal: Float = 0.35f,         // 0 (sleepy/resting) .. 1 (excited/energetic)
    val curiosityBoost: Float = 0.20f,  // 0..1
    val contentment: Float = 0.40f,     // 0..1
    val frustrationLevel: Float = 0f,   // 0..1 brief bounded frustration
    val sleepinessLevel: Float = 0.10f, // 0..1
    val intensity: Float = 0.65f
) {
    fun suggestedBaselineEmotion(): EmotionCategory = when {
        frustrationLevel >= 0.48f -> EmotionCategory.FRUSTRATION
        sleepinessLevel >= 0.55f -> EmotionCategory.SLEEPINESS
        curiosityBoost >= 0.52f -> EmotionCategory.CURIOSITY
        arousal >= 0.65f && valence >= 0.35f -> EmotionCategory.EXCITEMENT
        contentment >= 0.60f && valence >= 0.2f -> EmotionCategory.CONTENTMENT
        valence >= 0.28f -> EmotionCategory.HAPPINESS
        else -> EmotionCategory.CALMNESS
    }
}

/**
 * Bounded local ring buffer of recent behavioural emotion events (no private user content).
 */
class EmotionHistory(private val maxEntries: Int = 20) {
    private val events = ArrayDeque<EmotionEvent>(maxEntries + 1)

    fun record(event: EmotionEvent) {
        if (events.size >= maxEntries) {
            events.removeFirst()
        }
        events.addLast(event)
    }

    fun recentEvents(): List<EmotionEvent> = events.toList()

    fun countRecent(eventType: String, withinMs: Long = 15_000L, nowMs: Long = System.currentTimeMillis()): Int {
        return events.count { it.eventType == eventType && nowMs - it.timestampMs <= withinMs }
    }

    fun clear() = events.clear()
}

/**
 * Retains short-to-medium term mood biases derived from local interaction outcomes.
 */
class EmotionalMemory {
    var recentSuccessStreak: Int = 0
        private set
    var recentFailureCount: Int = 0
        private set
    var lastStimulusTimestampMs: Long = 0L
        private set

    fun integrateEvent(event: EmotionEvent, current: MoodState, history: EmotionHistory): MoodState {
        lastStimulusTimestampMs = event.timestampMs
        val delta = event.intensity.coerceIn(0.1f, 1.0f)
        return when (event.eventType) {
            "pull_success", "object_play_success", "routine_completed", "game_won" -> {
                recentSuccessStreak++
                recentFailureCount = 0
                current.copy(
                    valence = (current.valence + 0.18f * delta).coerceIn(-0.8f, 0.95f),
                    arousal = (current.arousal + 0.16f * delta).coerceIn(0.1f, 0.92f),
                    contentment = (current.contentment + 0.22f * delta).coerceIn(0f, 0.95f),
                    frustrationLevel = (current.frustrationLevel - 0.25f).coerceIn(0f, 0.8f),
                    sleepinessLevel = (current.sleepinessLevel - 0.15f).coerceIn(0f, 0.9f),
                    intensity = (0.6f + current.valence * 0.25f).coerceIn(0.45f, 0.92f)
                )
            }
            "new_ui_element", "unfamiliar_object", "ui_moving", "repeated_user_tap" -> {
                current.copy(
                    curiosityBoost = (current.curiosityBoost + 0.28f * delta).coerceIn(0f, 0.95f),
                    arousal = (current.arousal + 0.12f).coerceIn(0.15f, 0.88f),
                    sleepinessLevel = (current.sleepinessLevel - 0.2f).coerceIn(0f, 0.9f),
                    intensity = 0.72f
                )
            }
            "surface_unreachable", "grip_lost", "message_failed" -> {
                val repeats = history.countRecent(event.eventType, withinMs = 14_000L, nowMs = event.timestampMs)
                recentFailureCount++
                recentSuccessStreak = 0
                val frustBoost = (0.18f + repeats * 0.14f) * delta
                current.copy(
                    valence = (current.valence - 0.14f * delta).coerceIn(-0.65f, 0.9f),
                    frustrationLevel = (current.frustrationLevel + frustBoost).coerceIn(0f, 0.78f),
                    intensity = 0.68f
                )
            }
            "woke_up", "nap_finished" -> {
                current.copy(
                    arousal = 0.22f,
                    sleepinessLevel = 0.64f,
                    frustrationLevel = 0f,
                    intensity = 0.60f
                )
            }
            "idle_rest", "nap_started" -> {
                current.copy(
                    arousal = (current.arousal - 0.22f).coerceIn(0.05f, 0.85f),
                    sleepinessLevel = (current.sleepinessLevel + 0.25f).coerceIn(0f, 0.90f),
                    contentment = (current.contentment + 0.10f).coerceIn(0f, 0.95f),
                    intensity = 0.58f
                )
            }
            else -> current.copy(
                valence = (current.valence + if (event.category == EmotionCategory.AFFECTIONATE || event.category == EmotionCategory.PLAYFULNESS) 0.12f else 0f)
                    .coerceIn(-0.8f, 0.95f)
            )
        }
    }
}

class MoodTransitionController {
    fun decayTowardsRest(current: MoodState, dtSec: Float): MoodState {
        val k = (dtSec * 0.045f).coerceIn(0f, 0.2f)
        fun towards(v: Float, target: Float) = v + (target - v) * k
        return current.copy(
            valence = towards(current.valence, 0.22f),
            arousal = towards(current.arousal, 0.32f),
            curiosityBoost = towards(current.curiosityBoost, 0.18f),
            contentment = towards(current.contentment, 0.38f),
            frustrationLevel = (current.frustrationLevel - dtSec * 0.09f).coerceAtLeast(0f),
            sleepinessLevel = towards(current.sleepinessLevel, 0.12f),
            intensity = towards(current.intensity, 0.65f)
        )
    }
}

/**
 * Maintains bounded emotional continuity across UI interactions, objects, and screen navigation.
 */
class EmotionalContinuityEngine(
    val history: EmotionHistory = EmotionHistory(),
    val memory: EmotionalMemory = EmotionalMemory(),
    private val moodTransitions: MoodTransitionController = MoodTransitionController()
) {
    var moodState: MoodState = MoodState()
        private set

    fun recordEvent(event: EmotionEvent): MoodState {
        history.record(event)
        moodState = memory.integrateEvent(event, moodState, history)
        return moodState
    }

    fun stepDecay(dtSec: Float): MoodState {
        moodState = moodTransitions.decayTowardsRest(moodState, dtSec)
        return moodState
    }

    fun restoreMood(saved: MoodState) {
        moodState = saved
    }
}
