package co.znxdnd.echotalk.companion.animation

import co.znxdnd.echotalk.companion.engine.EmotionBlender
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionController
import co.znxdnd.echotalk.companion.engine.EmotionProfile
import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.FacialAnimationPipeline
import co.znxdnd.echotalk.companion.facial.FacialRigState
import co.znxdnd.echotalk.companion.facial.JawStyle
import co.znxdnd.echotalk.companion.facial.ReactionStage
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.ExpressionProfile
import co.znxdnd.echotalk.companion.model.FacialExpression
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Controls smooth interpolated transitions across all facial expressions & rich emotions,
 * irregular biological eye blinking (including double-blinks and sleepy slow blinks),
 * micro-eye saccades, staggered 8-stage reaction timing, and articulated facial sub-rigs.
 */
class FacialExpressionController(
    private var config: CompanionConfig = CompanionConfig(),
    val emotionController: EmotionController = EmotionController(),
    val facialPipeline: FacialAnimationPipeline = FacialAnimationPipeline()
) {
    private var targetExpression: FacialExpression = FacialExpression.NEUTRAL
    private var blendTargetOverride: ExpressionProfile? = null
    private var currentProfile: ExpressionProfile = FacialExpression.NEUTRAL.profile

    // Irregular biological blinking state
    private var nextBlinkCountdownSec: Float = 2.8f
    private var blinkTimerSec: Float = 0f
    private var isBlinking: Boolean = false
    private var blinkDurationSec: Float = 0.14f
    private var doubleBlinkQueued: Boolean = false

    // Saccade micro-glance timer
    private var nextSaccadeSec: Float = 3.2f
    private var saccadeX: Float = 0f
    private var saccadeY: Float = 0f

    var currentExpression: FacialExpression = FacialExpression.NEUTRAL
        private set

    fun updateConfig(newConfig: CompanionConfig) {
        config = newConfig
    }

    fun setFaceShape(faceShape: FaceShape, jawStyle: JawStyle? = null) {
        if (jawStyle != null) {
            facialPipeline.setFaceShape(faceShape, jawStyle)
        } else {
            facialPipeline.setFaceShape(faceShape)
        }
    }

    fun notifyStimulus() {
        facialPipeline.notifyStimulus()
    }

    fun setExpression(expression: FacialExpression, immediate: Boolean = false) {
        val changed = targetExpression != expression || blendTargetOverride != null
        blendTargetOverride = null
        targetExpression = expression
        currentExpression = expression
        emotionController.setEmotion(
            category = emotionCategoryFor(expression),
            intensity = 0.84f,
            holdDurationSec = 2.2f,
            immediate = immediate
        )
        if (changed && !immediate) {
            facialPipeline.notifyStimulus()
        }
        if (immediate) {
            currentProfile = expression.profile
        }
    }

    fun setEmotion(category: EmotionCategory, intensity: Float = 0.82f, holdDurationSec: Float = 2.1f, immediate: Boolean = false) {
        val changed = emotionController.currentEmotion != category || blendTargetOverride != null
        blendTargetOverride = null
        emotionController.setEmotion(
            category = category,
            intensity = intensity,
            holdDurationSec = holdDurationSec,
            immediate = immediate
        )
        targetExpression = category.mappedExpression
        currentExpression = category.mappedExpression
        if (changed && !immediate) {
            facialPipeline.notifyStimulus()
        }
        if (immediate) {
            currentProfile = emotionController.currentProfile.facialConfig
        }
    }

    fun setEmotionBlend(
        primary: EmotionCategory,
        secondary: EmotionCategory,
        secondaryWeight: Float = 0.58f,
        immediate: Boolean = false
    ) {
        val w = secondaryWeight.coerceIn(0.05f, 0.95f)
        emotionController.setEmotion(
            category = primary,
            intensity = 0.86f,
            holdDurationSec = 2.8f,
            priority = 3,
            immediate = immediate
        )
        emotionController.addEmotionBlend(secondary, w)
        targetExpression = primary.mappedExpression
        currentExpression = primary.mappedExpression
        val blended = lerpProfile(
            primary.mappedExpression.profile,
            secondary.mappedExpression.profile,
            (w * 0.65f).coerceIn(0.15f, 0.60f)
        ).copy(
            sparkleEyes = primary.mappedExpression.profile.sparkleEyes || secondary.mappedExpression.profile.sparkleEyes
        )
        blendTargetOverride = blended
        if (!immediate) {
            facialPipeline.notifyStimulus()
        } else {
            currentProfile = blended
        }
    }

    private fun emotionCategoryFor(expression: FacialExpression): EmotionCategory = when (expression) {
        FacialExpression.NEUTRAL -> EmotionCategory.CALMNESS
        FacialExpression.HAPPY -> EmotionCategory.HAPPINESS
        FacialExpression.EXCITED -> EmotionCategory.EXCITEMENT
        FacialExpression.SLEEPY -> EmotionCategory.SLEEPINESS
        FacialExpression.CURIOUS -> EmotionCategory.CURIOSITY
        FacialExpression.CONFUSED -> EmotionCategory.CONFUSION
        FacialExpression.SURPRISED -> EmotionCategory.SURPRISE
        FacialExpression.ANNOYED -> EmotionCategory.FRUSTRATION
        FacialExpression.PLAYFULLY_ANGRY -> EmotionCategory.FRUSTRATION
        FacialExpression.EMBARRASSED -> EmotionCategory.EMBARRASSMENT
        FacialExpression.SHY -> EmotionCategory.SHYNESS
        FacialExpression.SAD -> EmotionCategory.DISAPPOINTMENT
        FacialExpression.PROUD -> EmotionCategory.CONTENTMENT
        FacialExpression.SMUG -> EmotionCategory.MISCHIEF
        FacialExpression.LAUGHING -> EmotionCategory.PLAYFULNESS
        FacialExpression.FOCUSED -> EmotionCategory.FOCUSED
    }

    fun triggerManualBlink() {
        if (!isBlinking) {
            isBlinking = true
            blinkTimerSec = 0f
            blinkDurationSec = 0.14f
            doubleBlinkQueued = false
        }
    }

    data class FacialFrameOutput(
        val profile: ExpressionProfile,
        val blinkClosure: Float,
        val microEyeOffsetX: Float,
        val microEyeOffsetY: Float,
        val emotionProfile: EmotionProfile = EmotionBlender.profileFor(EmotionCategory.CALMNESS),
        val facialRig: FacialRigState = FacialRigState(),
        val reactionStage: ReactionStage = ReactionStage.SETTLE_HOLD
    )

    fun step(
        dtSec: Float,
        characterState: CharacterState,
        isMotionReduced: Boolean
    ): FacialFrameOutput {
        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        val emotionSnapshot = emotionController.step(safeDt, isMotionReduced)
        val baseTarget = blendTargetOverride ?: targetExpression.profile
        val target = blendTargetWithEmotion(baseTarget, emotionSnapshot.facialConfig)

        if (isMotionReduced) {
            currentProfile = target
        } else {
            val speed = emotionSnapshot.transitionSpeed.coerceIn(4f, 14f)
            val blend = 1f - exp(-speed * safeDt)
            currentProfile = lerpProfile(currentProfile, target, blend)
        }

        // Handle eye blinking according to current state
        val blinkClosure = when {
            !characterState.allowsBlinking || characterState == CharacterState.SLEEPING -> {
                isBlinking = false
                doubleBlinkQueued = false
                1.0f
            }
            isMotionReduced -> 0.0f
            else -> stepBlink(safeDt, targetExpression == FacialExpression.SLEEPY || emotionSnapshot.category == EmotionCategory.SLEEPINESS)
        }

        // Subtle involuntary eye darts during calm idle/looking states
        val isCalmState = characterState == CharacterState.IDLE || characterState == CharacterState.RESTING || characterState == CharacterState.SITTING
        if (!isMotionReduced && isCalmState) {
            nextSaccadeSec -= safeDt
            if (nextSaccadeSec <= 0f) {
                nextSaccadeSec = Random.nextFloat() * 3.4f + 2.2f
                saccadeX = (Random.nextFloat() * 2f - 1f) * 0.28f
                saccadeY = (Random.nextFloat() * 2f - 1f) * 0.16f
            }
        } else {
            saccadeX *= 0.85f
            saccadeY *= 0.85f
        }

        val gazeX = (saccadeX + emotionSnapshot.eyeDirectionX * 0.45f).coerceIn(-0.9f, 0.9f)
        val gazeY = (saccadeY + emotionSnapshot.eyeDirectionY * 0.45f).coerceIn(-0.9f, 0.9f)
        val rigState = facialPipeline.step(
            dtSec = safeDt,
            targetProfile = currentProfile,
            emotionProfile = emotionSnapshot,
            blinkClosure = blinkClosure,
            gazeX = gazeX,
            gazeY = gazeY,
            isCalm = isCalmState,
            curiosityLevel = emotionController.moodState.curiosityBoost,
            isMotionReduced = isMotionReduced
        )

        return FacialFrameOutput(
            profile = currentProfile,
            blinkClosure = blinkClosure,
            microEyeOffsetX = gazeX,
            microEyeOffsetY = gazeY,
            emotionProfile = emotionSnapshot,
            facialRig = rigState,
            reactionStage = facialPipeline.reactionTiming.currentStage
        )
    }

    private fun blendTargetWithEmotion(expr: ExpressionProfile, emo: ExpressionProfile): ExpressionProfile {
        return lerpProfile(expr, emo, 0.42f)
    }

    private fun stepBlink(dtSec: Float, isSleepy: Boolean): Float {
        if (isBlinking) {
            blinkTimerSec += dtSec
            val t = (blinkTimerSec / blinkDurationSec).coerceIn(0f, 1f)
            val closure = sin(t * PI.toFloat()).coerceIn(0f, 1f)
            if (t >= 1f) {
                isBlinking = false
                if (doubleBlinkQueued) {
                    doubleBlinkQueued = false
                    nextBlinkCountdownSec = 0.08f
                } else {
                    val span = (config.blinkMaxIntervalSec - config.blinkMinIntervalSec).coerceAtLeast(0.5f)
                    val base = config.blinkMinIntervalSec + Random.nextFloat() * span
                    nextBlinkCountdownSec = if (isSleepy) base * 0.65f else base
                }
            }
            return closure
        } else {
            nextBlinkCountdownSec -= dtSec
            if (nextBlinkCountdownSec <= 0f) {
                isBlinking = true
                blinkTimerSec = 0f
                blinkDurationSec = if (isSleepy) 0.24f else (0.12f + Random.nextFloat() * 0.05f)
                doubleBlinkQueued = !isSleepy && Random.nextFloat() < config.doubleBlinkProbability
            }
            return 0f
        }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun lerpProfile(a: ExpressionProfile, b: ExpressionProfile, t: Float): ExpressionProfile {
        return ExpressionProfile(
            leftEyeOpenness = lerp(a.leftEyeOpenness, b.leftEyeOpenness, t),
            rightEyeOpenness = lerp(a.rightEyeOpenness, b.rightEyeOpenness, t),
            eyeSquint = lerp(a.eyeSquint, b.eyeSquint, t),
            pupilScale = lerp(a.pupilScale, b.pupilScale, t),
            leftBrowLift = lerp(a.leftBrowLift, b.leftBrowLift, t),
            rightBrowLift = lerp(a.rightBrowLift, b.rightBrowLift, t),
            leftBrowTilt = lerp(a.leftBrowTilt, b.leftBrowTilt, t),
            rightBrowTilt = lerp(a.rightBrowTilt, b.rightBrowTilt, t),
            mouthCurve = lerp(a.mouthCurve, b.mouthCurve, t),
            mouthOpen = lerp(a.mouthOpen, b.mouthOpen, t),
            mouthWidth = lerp(a.mouthWidth, b.mouthWidth, t),
            mouthSkew = lerp(a.mouthSkew, b.mouthSkew, t),
            cheekBlush = lerp(a.cheekBlush, b.cheekBlush, t),
            sparkleEyes = if (t > 0.45f) b.sparkleEyes else a.sparkleEyes
        )
    }
}

