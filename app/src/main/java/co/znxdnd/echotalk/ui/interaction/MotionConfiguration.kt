package co.znxdnd.echotalk.ui.interaction

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import co.znxdnd.echotalk.data.personalization.PerformanceMode
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.ui.components.EchoAnimations

/**
 * Central motion configuration resolved from user reduced-motion preferences,
 * animation level, and battery-saver mode.
 */
data class MotionSpecSnapshot(
    val motionReduced: Boolean = false,
    val batterySaver: Boolean = false,
    val durationScale: Float = 1.0f,
    val pressScaleTarget: Float = 0.96f
) {
    fun <T> responsiveSpring(
        dampingRatio: Float = Spring.DampingRatioNoBouncy,
        stiffness: Float = Spring.StiffnessMediumLow
    ): SpringSpec<T> {
        return if (motionReduced) {
            spring(dampingRatio = 1f, stiffness = 50_000f)
        } else if (batterySaver || durationScale < 0.75f) {
            spring(dampingRatio = 1f, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = dampingRatio, stiffness = stiffness)
        }
    }
}

object MotionConfiguration {

    fun resolve(
        personalizationConfig: PersonalizationConfig,
        settings: EchoSettings
    ): MotionSpecSnapshot {
        val reduced = settings.reduceAnimations ||
            personalizationConfig.animationLevel == AnimationLevel.OFF
        val batterySaver = personalizationConfig.performanceMode == PerformanceMode.BATTERY_SAVER
        val scale = when {
            reduced -> 0f
            batterySaver -> 0.5f
            else -> personalizationConfig.animationLevel.durationScale
        }
        return MotionSpecSnapshot(
            motionReduced = reduced,
            batterySaver = batterySaver,
            durationScale = scale,
            pressScaleTarget = if (reduced) 1.0f else 0.965f
        )
    }

    fun syncGlobalMotionState(
        personalizationConfig: PersonalizationConfig,
        settings: EchoSettings
    ): MotionSpecSnapshot {
        val resolved = resolve(personalizationConfig, settings)
        EchoAnimations.reduceMotionGlobal = resolved.motionReduced
        EchoAnimations.liteModeGlobal = resolved.batterySaver
        EchoAnimations.animationLevelGlobal = if (resolved.motionReduced) {
            AnimationLevel.OFF
        } else if (resolved.batterySaver) {
            AnimationLevel.SUBTLE
        } else {
            personalizationConfig.animationLevel
        }
        return resolved
    }
}
