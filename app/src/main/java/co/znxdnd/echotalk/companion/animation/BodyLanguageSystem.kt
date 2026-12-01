package co.znxdnd.echotalk.companion.animation

import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionPersonalityBehavior
import co.znxdnd.echotalk.companion.engine.EmotionProfile
import co.znxdnd.echotalk.companion.homeostasis.InternalState
import kotlin.math.exp

data class BodyLanguageFrame(
    val spineSlouchDeg: Float = 0f,
    val chestOpenness: Float = 0.6f,
    val shoulderTension: Float = 0f,
    val headTiltDeg: Float = 0f,
    val headNodDeg: Float = 0f,
    val torsoLeanDeg: Float = 0f,
    val armGestureDeg: Float = 0f,
    val speedScale: Float = 1.0f,
    val cadenceScale: Float = 1.0f,
    val strideScale: Float = 1.0f,
    val bounceScale: Float = 1.0f
)

/**
 * Translates continuous internal drives (energy, comfort, confidence, frustration) into
 * resting spine curvature, shoulder posture, and torso openness.
 */
class PostureController {
    fun evaluatePosture(
        internalState: InternalState,
        emotionBehavior: EmotionPersonalityBehavior
    ): BodyLanguageFrame {
        val fatigue = (1f - internalState.energy).coerceIn(0f, 1f)
        val confidenceDelta = (internalState.confidence - 0.55f).coerceIn(-0.5f, 0.45f)
        val tensionBoost = (internalState.frustration * 0.55f + (1f - internalState.comfort) * 0.35f).coerceIn(0f, 1f)

        val slouch = (emotionBehavior.spineSlouchDeg + fatigue * 7.5f - confidenceDelta * 8.0f).coerceIn(-10f, 16f)
        val openness = (emotionBehavior.postureOpenness + confidenceDelta * 0.32f - tensionBoost * 0.25f).coerceIn(0.15f, 1f)
        val shoulder = (emotionBehavior.shoulderTension + tensionBoost * 0.45f - fatigue * 0.25f).coerceIn(-0.8f, 0.9f)

        return BodyLanguageFrame(
            spineSlouchDeg = slouch,
            chestOpenness = openness,
            shoulderTension = shoulder
        )
    }
}

/**
 * Blends full-body motion dynamics (cadence, bounce, head tilt, arm expressiveness)
 * from emotional blend + internal homeostasis.
 */
class EmotionMotionController(
    private val postureController: PostureController = PostureController()
) {
    var currentBodyLanguage: BodyLanguageFrame = BodyLanguageFrame()
        private set

    fun step(
        dtSec: Float,
        emotionProfile: EmotionProfile,
        secondaryEmotion: EmotionCategory? = null,
        secondaryWeight: Float = 0f,
        internalState: InternalState = InternalState(),
        bodyStageGain: Float = 1f
    ): BodyLanguageFrame {
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        val emoB = emotionProfile.personalityBehavior
        val posture = postureController.evaluatePosture(internalState, emoB)

        val energyScale = (0.68f + internalState.energy * 0.44f).coerceIn(0.58f, 1.18f)
        val cautionDamp = if (secondaryEmotion == EmotionCategory.SHYNESS || secondaryEmotion == EmotionCategory.CONFUSION) {
            1f - secondaryWeight.coerceIn(0f, 0.6f) * 0.28f
        } else 1f

        val target = posture.copy(
            headTiltDeg = (emotionProfile.headTiltDeg * bodyStageGain).coerceIn(-22f, 22f),
            headNodDeg = (if (internalState.energy < 0.3f) 5.5f else 0f) + (emotionProfile.bodyLeanDeg * 0.35f),
            torsoLeanDeg = (emotionProfile.bodyLeanDeg * bodyStageGain).coerceIn(-14f, 14f),
            armGestureDeg = (emotionProfile.armGestureDeg * bodyStageGain).coerceIn(-36f, 28f),
            speedScale = (emoB.movementSpeedMultiplier * energyScale * cautionDamp).coerceIn(0.48f, 1.55f),
            cadenceScale = (emoB.cadenceMultiplier * energyScale).coerceIn(0.50f, 1.50f),
            strideScale = (emoB.strideScale * (0.85f + internalState.confidence * 0.25f)).coerceIn(0.65f, 1.25f),
            bounceScale = (emoB.bounceScale * (0.72f + internalState.energy * 0.35f)).coerceIn(0.45f, 1.55f)
        )

        val alpha = (1f - exp(-8.5f * safeDt)).coerceIn(0f, 1f)
        fun l(a: Float, b: Float) = a + (b - a) * alpha
        currentBodyLanguage = BodyLanguageFrame(
            spineSlouchDeg = l(currentBodyLanguage.spineSlouchDeg, target.spineSlouchDeg),
            chestOpenness = l(currentBodyLanguage.chestOpenness, target.chestOpenness),
            shoulderTension = l(currentBodyLanguage.shoulderTension, target.shoulderTension),
            headTiltDeg = l(currentBodyLanguage.headTiltDeg, target.headTiltDeg),
            headNodDeg = l(currentBodyLanguage.headNodDeg, target.headNodDeg),
            torsoLeanDeg = l(currentBodyLanguage.torsoLeanDeg, target.torsoLeanDeg),
            armGestureDeg = l(currentBodyLanguage.armGestureDeg, target.armGestureDeg),
            speedScale = l(currentBodyLanguage.speedScale, target.speedScale),
            cadenceScale = l(currentBodyLanguage.cadenceScale, target.cadenceScale),
            strideScale = l(currentBodyLanguage.strideScale, target.strideScale),
            bounceScale = l(currentBodyLanguage.bounceScale, target.bounceScale)
        )
        return currentBodyLanguage
    }
}

/**
 * Facade exposing smooth full-body expressive modulation for the companion rig.
 */
class BodyLanguageSystem(
    val motionController: EmotionMotionController = EmotionMotionController()
) {
    val currentFrame: BodyLanguageFrame get() = motionController.currentBodyLanguage

    fun update(
        dtSec: Float,
        emotionProfile: EmotionProfile,
        secondaryEmotion: EmotionCategory? = null,
        secondaryWeight: Float = 0f,
        internalState: InternalState = InternalState(),
        bodyStageGain: Float = 1f
    ): BodyLanguageFrame {
        return motionController.step(
            dtSec = dtSec,
            emotionProfile = emotionProfile,
            secondaryEmotion = secondaryEmotion,
            secondaryWeight = secondaryWeight,
            internalState = internalState,
            bodyStageGain = bodyStageGain
        )
    }
}
