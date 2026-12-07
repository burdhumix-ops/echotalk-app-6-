package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import kotlinx.coroutines.delay

/**
 * EchoAnimations: Centralized spring physics, easing curves, viewport fade-ins, and tactile motion tokens
 * for EchoTalks, adhering to specifications and respecting Reduce Animations and AnimationLevel.
 */
object EchoAnimations {

    // Global toggle for accessibility (Reduce Motion) or Lite Performance Profile
    var reduceMotionGlobal: Boolean = false
    var liteModeGlobal: Boolean = false

    // Controlled personalization animation level (Off / Subtle / Normal)
    var animationLevelGlobal: AnimationLevel = AnimationLevel.NORMAL

    val SmoothEaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /**
     * CI/Robolectric tests disable continuous motion so Compose/Espresso can reach a stable idle
     * state. This property is injected only into Gradle's unit-test JVM; Android app processes do
     * not receive it, so normal in-app animations remain unchanged.
     */
    private fun isAutomatedTestRuntime(): Boolean =
        runCatching { System.getProperty("echotalk.testMode") == "true" }.getOrDefault(false)

    fun isMotionReduced(): Boolean =
        reduceMotionGlobal || animationLevelGlobal == AnimationLevel.OFF || isAutomatedTestRuntime()

    fun durationScale(): Float = when {
        isMotionReduced() -> 0f
        liteModeGlobal -> minOf(animationLevelGlobal.durationScale, 0.5f)
        else -> animationLevelGlobal.durationScale
    }

    fun scaledDuration(baseMs: Int): Int {
        val scale = durationScale()
        return if (scale <= 0f) 0 else (baseMs * scale).toInt().coerceAtLeast(16)
    }

    // Button Press Physics: Scale 1.0f -> 0.97f (100–150ms)
    val buttonPressSpec: AnimationSpec<Float>
        get() = tween(
            durationMillis = scaledDuration(120),
            easing = FastOutSlowInEasing
        )

    // Card Selection Physics: Spring stiffness 400f, damping ratio 0.8f
    val cardSelectionSpring: AnimationSpec<Float>
        get() = if (isMotionReduced()) {
            tween(durationMillis = 0)
        } else if (animationLevelGlobal == AnimationLevel.SUBTLE) {
            tween(durationMillis = 90, easing = FastOutSlowInEasing)
        } else {
            spring(dampingRatio = 0.8f, stiffness = 400f)
        }

    // Dialog Physics: Spring stiffness 350f, damping ratio 0.85f
    val dialogSpring: AnimationSpec<Float>
        get() = if (isMotionReduced()) {
            tween(durationMillis = 0)
        } else {
            spring(dampingRatio = 0.85f, stiffness = 350f)
        }

    // Smooth Content Expand / Collapse
    val contentExpandSpec: AnimationSpec<Float>
        get() = if (isMotionReduced()) {
            tween(durationMillis = 0)
        } else {
            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
        }

    // Subtle Selection Highlight Transition (180ms)
    val colorTransitionSpec: AnimationSpec<androidx.compose.ui.graphics.Color>
        get() = tween(
            durationMillis = scaledDuration(180),
            easing = LinearOutSlowInEasing
        )

    /**
     * Smooth directional + fade transition for top-level tabs and section views.
     */
    fun <T> smoothSwitchSpec(isForward: Boolean = true): AnimatedContentTransitionScope<T>.() -> ContentTransform = {
        if (isMotionReduced()) {
            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        } else {
            val enterMs = scaledDuration(280)
            val exitMs = scaledDuration(200)
            val slideDist: (Int) -> Int = { fullWidth ->
                val offset = (fullWidth * 0.055f).toInt().coerceAtLeast(12)
                if (isForward) offset else -offset
            }
            (fadeIn(tween(enterMs, easing = SmoothEaseOut)) +
                slideInHorizontally(tween(enterMs, easing = SmoothEaseOut), initialOffsetX = slideDist) +
                scaleIn(tween(enterMs, easing = SmoothEaseOut), initialScale = 0.985f))
                .togetherWith(
                    fadeOut(tween(exitMs, easing = SmoothEaseOut)) +
                        slideOutHorizontally(tween(exitMs, easing = SmoothEaseOut), targetOffsetX = { -slideDist(it) / 2 })
                )
        }
    }
}

/**
 * Modifier extension: GPU-composited viewport fade-in + subtle upward glide as sections or cards enter view.
 * Automatically respects Reduce Motion and AnimationLevel.
 */
fun Modifier.viewportFadeIn(
    staggerIndex: Int = 0,
    key: Any? = Unit,
    slideOffsetDp: Float = 16f
): Modifier = composed {
    val reduced = EchoAnimations.isMotionReduced()
    val progress = remember(key) { Animatable(if (reduced) 1f else 0f) }

    LaunchedEffect(key, reduced) {
        if (reduced) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            val baseDelay = (staggerIndex.coerceIn(0, 6)) * 42L
            val scaledDelay = (baseDelay * EchoAnimations.durationScale()).toLong()
            if (scaledDelay > 0L) delay(scaledDelay)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = EchoAnimations.scaledDuration(380),
                    easing = EchoAnimations.SmoothEaseOut
                )
            )
        }
    }

    val slidePx = with(LocalDensity.current) { slideOffsetDp.dp.toPx() }
    val t = progress.value
    val scale = 0.975f + 0.025f * t

    this.graphicsLayer {
        alpha = t
        translationY = (1f - t) * slidePx
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Modifier extension: Adds subtle tactile scale bounce on press (1.0 -> 0.97).
 * Automatically bypasses scaling if reduceMotion or AnimationLevel.OFF is active.
 */
fun Modifier.tactilePress(
    targetScale: Float = 0.97f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val effectiveTarget = if (isPressed && !EchoAnimations.isMotionReduced()) {
        if (EchoAnimations.animationLevelGlobal == AnimationLevel.SUBTLE) 0.985f else targetScale
    } else 1f

    val scale by animateFloatAsState(
        targetValue = effectiveTarget,
        animationSpec = EchoAnimations.buttonPressSpec,
        label = "tactile_press_scale"
    )

    this
        .scale(scale)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
}

/**
 * Modifier extension: Adds spring physics translation on selection or hover.
 */
fun Modifier.springCardElevation(
    isSelected: Boolean
): Modifier = composed {
    val scale by animateFloatAsState(
        targetValue = if (isSelected && !EchoAnimations.isMotionReduced()) 1.02f else 1.0f,
        animationSpec = EchoAnimations.cardSelectionSpring,
        label = "card_selection_spring"
    )

    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
