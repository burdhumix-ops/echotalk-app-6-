package co.znxdnd.echotalk.companion.facial

import kotlin.math.exp

private fun smoothToward(current: Float, target: Float, rate: Float, dtSec: Float): Float {
    val alpha = (1f - exp(-rate.coerceIn(1f, 35f) * dtSec.coerceIn(0.001f, 0.05f))).coerceIn(0f, 1f)
    return current + (target - current) * alpha
}

/**
 * Controls eye gaze tracking, micro-saccade offsets, pupil dilation, and iris highlight sparkle.
 */
class EyeController {
    var state: EyeState = EyeState()
        private set

    fun step(
        dtSec: Float,
        target: EyeState,
        immediate: Boolean = false,
        responseRate: Float = 16f
    ): EyeState {
        val clamped = target.clamped()
        state = if (immediate) {
            clamped
        } else {
            EyeState(
                gazeX = smoothToward(state.gazeX, clamped.gazeX, responseRate, dtSec),
                gazeY = smoothToward(state.gazeY, clamped.gazeY, responseRate, dtSec),
                pupilScale = smoothToward(state.pupilScale, clamped.pupilScale, responseRate * 0.65f, dtSec),
                irisBrightness = smoothToward(state.irisBrightness, clamped.irisBrightness, responseRate * 0.6f, dtSec),
                sparkle = clamped.sparkle,
                saccadeX = smoothToward(state.saccadeX, clamped.saccadeX, responseRate * 1.3f, dtSec),
                saccadeY = smoothToward(state.saccadeY, clamped.saccadeY, responseRate * 1.3f, dtSec)
            ).clamped()
        }
        return state
    }
}

/**
 * Controls asymmetric upper-lid aperture, lower-lid squint lift, blinking, and crescent happy eyes.
 */
class EyelidController {
    var state: EyelidState = EyelidState()
        private set

    fun step(
        dtSec: Float,
        target: EyelidState,
        immediate: Boolean = false,
        responseRate: Float = 14f
    ): EyelidState {
        val clamped = target.clamped()
        state = if (immediate) {
            clamped
        } else {
            EyelidState(
                leftUpperOpenness = smoothToward(state.leftUpperOpenness, clamped.leftUpperOpenness, responseRate, dtSec),
                rightUpperOpenness = smoothToward(state.rightUpperOpenness, clamped.rightUpperOpenness, responseRate, dtSec),
                leftLowerRaise = smoothToward(state.leftLowerRaise, clamped.leftLowerRaise, responseRate * 0.9f, dtSec),
                rightLowerRaise = smoothToward(state.rightLowerRaise, clamped.rightLowerRaise, responseRate * 0.9f, dtSec),
                leftHappyArc = smoothToward(state.leftHappyArc, clamped.leftHappyArc, responseRate * 0.85f, dtSec),
                rightHappyArc = smoothToward(state.rightHappyArc, clamped.rightHappyArc, responseRate * 0.85f, dtSec),
                blinkClosure = clamped.blinkClosure
            ).clamped()
        }
        return state
    }
}

/**
 * Controls independent left/right eyebrow lift, tilt/arch, inner furrow, and thickness emphasis.
 */
class EyebrowController {
    var state: EyebrowState = EyebrowState()
        private set

    fun step(
        dtSec: Float,
        target: EyebrowState,
        immediate: Boolean = false,
        responseRate: Float = 13f
    ): EyebrowState {
        val clamped = target.clamped()
        state = if (immediate) {
            clamped
        } else {
            EyebrowState(
                leftLift = smoothToward(state.leftLift, clamped.leftLift, responseRate, dtSec),
                rightLift = smoothToward(state.rightLift, clamped.rightLift, responseRate, dtSec),
                leftTilt = smoothToward(state.leftTilt, clamped.leftTilt, responseRate, dtSec),
                rightTilt = smoothToward(state.rightTilt, clamped.rightTilt, responseRate, dtSec),
                innerFurrow = smoothToward(state.innerFurrow, clamped.innerFurrow, responseRate * 0.9f, dtSec),
                thicknessScale = smoothToward(state.thicknessScale, clamped.thicknessScale, responseRate * 0.7f, dtSec)
            ).clamped()
        }
        return state
    }
}

/**
 * Controls sculpted mouth width, smile/frown curvature, jaw opening, pout, and corner asymmetry.
 */
class MouthController {
    var state: MouthState = MouthState()
        private set

    fun step(
        dtSec: Float,
        target: MouthState,
        immediate: Boolean = false,
        responseRate: Float = 11.5f
    ): MouthState {
        val clamped = target.clamped()
        state = if (immediate) {
            clamped
        } else {
            MouthState(
                smileCurve = smoothToward(state.smileCurve, clamped.smileCurve, responseRate, dtSec),
                jawOpen = smoothToward(state.jawOpen, clamped.jawOpen, responseRate * 1.1f, dtSec),
                widthScale = smoothToward(state.widthScale, clamped.widthScale, responseRate, dtSec),
                skew = smoothToward(state.skew, clamped.skew, responseRate, dtSec),
                lipPout = smoothToward(state.lipPout, clamped.lipPout, responseRate * 0.85f, dtSec),
                lipFullness = smoothToward(state.lipFullness, clamped.lipFullness, responseRate * 0.7f, dtSec),
                teethVisibility = smoothToward(state.teethVisibility, clamped.teethVisibility, responseRate, dtSec),
                cornerLiftLeft = smoothToward(state.cornerLiftLeft, clamped.cornerLiftLeft, responseRate, dtSec),
                cornerLiftRight = smoothToward(state.cornerLiftRight, clamped.cornerLiftRight, responseRate, dtSec)
            ).clamped()
        }
        return state
    }
}

/**
 * Controls rosy subsurface cheek blush, smile cheek elevation, and playful/grumpy puff.
 */
class CheekController {
    var state: CheekState = CheekState()
        private set

    fun step(
        dtSec: Float,
        target: CheekState,
        immediate: Boolean = false,
        responseRate: Float = 9.5f
    ): CheekState {
        val clamped = target.clamped()
        state = if (immediate) {
            clamped
        } else {
            CheekState(
                blush = smoothToward(state.blush, clamped.blush, responseRate * 0.65f, dtSec),
                leftRaise = smoothToward(state.leftRaise, clamped.leftRaise, responseRate, dtSec),
                rightRaise = smoothToward(state.rightRaise, clamped.rightRaise, responseRate, dtSec),
                puff = smoothToward(state.puff, clamped.puff, responseRate, dtSec)
            ).clamped()
        }
        return state
    }
}
