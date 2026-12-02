package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Global GPU-Accelerated Spring Physics Motion Engine.
 * Provides custom cubic-bezier spring curves and hardware-composited micro-interactions
 * across EchoTalk without triggering layout reflows, while respecting Reduce Animations and Lite mode.
 */
object SpringPhysics {
    val BounceCurve = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1.0f)
    val SoftCurve = CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f)
}

/**
 * Shared spring press-scale visual modifier driven by an existing [interactionSource]
 * so components keep their single Material ripple/click handler without duplicate ripples.
 */
fun Modifier.echoPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val reduced = EchoAnimations.isMotionReduced() || EchoAnimations.liteModeGlobal
    val target = if (isPressed && enabled && !reduced) pressedScale else 1.0f

    val scale by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduced) {
            tween(durationMillis = 0)
        } else if (isPressed) {
            tween(durationMillis = 90)
        } else {
            spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
        },
        label = "echoPressScale"
    )

    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * .spring-btn: Scales down smoothly on active touch press and
 * snaps back elastically upon release using spring physics.
 */
fun Modifier.springButton(
    enabled: Boolean = true,
    pressedScale: Float = 0.92f,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .echoPressScale(
            interactionSource = interactionSource,
            enabled = enabled,
            pressedScale = pressedScale
        )
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
            } else Modifier
        )
}

/**
 * .spring-card: Soft inward compression on touch press with elastic snap-back.
 */
fun Modifier.springCard(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .echoPressScale(
            interactionSource = interactionSource,
            enabled = enabled,
            pressedScale = pressedScale
        )
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
            } else Modifier
        )
}
