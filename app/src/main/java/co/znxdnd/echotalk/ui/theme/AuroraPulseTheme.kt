package co.znxdnd.echotalk.ui.theme

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.data.personalization.AnimationLevel
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import co.znxdnd.echotalk.ui.components.EchoAnimations
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AuroraGlassTint {
    CYAN,
    BLUE,
    VIOLET,
    PINK,
    DIALOG
}

/**
 * Full-screen living multicolor gradient for Aurora Pulse:
 * - Upper area: turquoise (#00CFC5), aqua, cyan (#00C8F4)
 * - Upper-left: royal blue (#394DFF) blending smoothly into cyan
 * - Center: bright cyan, sky blue, electric blue (#1689FF)
 * - Mid-to-lower: violet (#8245F5) & purple (#A12AFF)
 * - Lower-left & bottom: vibrant magenta (#E000D6), pink (#F000C8), purple
 *
 * Uses ultra-slow, zero-allocation GPU Canvas gradients that gracefully freeze into a rich
 * static composition whenever animations are reduced or disabled.
 */
@Composable
fun AuroraPulseLivingBackground(
    modifier: Modifier = Modifier,
    softVeilAlpha: Float = 0f
) {
    val context = LocalContext.current
    val personalizationManager = remember(context) { PersonalizationManager.getInstance(context) }
    val pConfig by personalizationManager.config.collectAsState()
    val motionEnabled = !EchoAnimations.reduceMotionGlobal &&
        pConfig.animationLevel != AnimationLevel.OFF &&
        pConfig.performanceMode != co.znxdnd.echotalk.data.personalization.PerformanceMode.BATTERY_SAVER

    val phaseA: Float
    val phaseB: Float
    if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "AuroraPulseLivingFlow")
        val animA by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 26_000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "AuroraPhaseA"
        )
        val animB by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 34_000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "AuroraPhaseB"
        )
        phaseA = animA
        phaseB = animB
    } else {
        phaseA = 0.25f
        phaseB = 0.25f
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val maxDim = maxOf(w, h).coerceAtLeast(1f)

        val angleA = (phaseA * 2f * PI).toFloat()
        val angleB = (phaseB * 2f * PI).toFloat()
        val driftX1 = cos(angleA) * w * 0.045f
        val driftY1 = sin(angleA) * h * 0.035f
        val driftX2 = sin(angleB) * w * 0.050f
        val driftY2 = cos(angleB) * h * 0.040f

        // 1. Seamless luminous full-screen diagonal base spectrum (zero dark/grey stops)
        drawRect(
            brush = Brush.linearGradient(
                0.00f to AuroraPulseCyan,
                0.24f to AuroraPulseTurquoise,
                0.48f to AuroraPulseElectricBlue,
                0.72f to AuroraPulseViolet,
                0.88f to AuroraPulsePurple,
                1.00f to AuroraPulseMagenta,
                start = Offset(w * 0.12f + driftX1 * 0.5f, 0f),
                end = Offset(w * 0.88f - driftX2 * 0.5f, h)
            )
        )

        // 2. Upper-left Royal Blue -> Electric Blue -> Cyan bloom (organic blend, no hard edge)
        drawRect(
            brush = Brush.radialGradient(
                0.00f to AuroraPulseRoyalBlue.copy(alpha = 0.82f),
                0.42f to AuroraPulseElectricBlue.copy(alpha = 0.45f),
                0.78f to AuroraPulseCyan.copy(alpha = 0.14f),
                1.00f to Color.Transparent,
                center = Offset(w * 0.06f + driftX1 * 0.4f, h * 0.07f + driftY1 * 0.4f),
                radius = maxDim * 0.68f
            )
        )

        // 3. Upper & Upper-Right Turquoise / Aqua / Cyan glow
        drawRect(
            brush = Brush.radialGradient(
                0.00f to AuroraPulseAqua.copy(alpha = 0.85f),
                0.40f to AuroraPulseTurquoise.copy(alpha = 0.55f),
                0.75f to AuroraPulseCyan.copy(alpha = 0.22f),
                1.00f to Color.Transparent,
                center = Offset(w * 0.78f - driftX2 * 0.6f, h * 0.09f + driftY2 * 0.5f),
                radius = maxDim * 0.75f
            )
        )

        // 4. Center bright Cyan -> Sky Blue -> Electric Blue liquid core
        drawRect(
            brush = Brush.radialGradient(
                0.00f to AuroraPulseCyan.copy(alpha = 0.72f),
                0.38f to AuroraPulseSkyBlue.copy(alpha = 0.46f),
                0.72f to AuroraPulseElectricBlue.copy(alpha = 0.22f),
                1.00f to Color.Transparent,
                center = Offset(w * 0.50f + driftX2 * 0.7f, h * 0.42f - driftY1 * 0.6f),
                radius = maxDim * 0.72f
            )
        )

        // 5. Mid-to-Lower Violet & Purple atmospheric wash
        drawRect(
            brush = Brush.radialGradient(
                0.00f to AuroraPulsePurple.copy(alpha = 0.74f),
                0.42f to AuroraPulseViolet.copy(alpha = 0.48f),
                0.78f to AuroraPulseRoyalBlue.copy(alpha = 0.18f),
                1.00f to Color.Transparent,
                center = Offset(w * 0.86f + driftX1 * 0.6f, h * 0.72f + driftY2 * 0.6f),
                radius = maxDim * 0.78f
            )
        )

        // 6. Lower-Left & Bottom Vibrant Magenta & Pink bloom
        drawRect(
            brush = Brush.radialGradient(
                0.00f to AuroraPulsePink.copy(alpha = 0.84f),
                0.36f to AuroraPulseMagenta.copy(alpha = 0.62f),
                0.68f to AuroraPulsePurple.copy(alpha = 0.28f),
                1.00f to Color.Transparent,
                center = Offset(w * 0.16f - driftX2 * 0.6f, h * 0.94f - driftY1 * 0.5f),
                radius = maxDim * 0.78f
            )
        )

        // 7. Gentle luminous highlight ribbon across top edge for crisp header contrast
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to Color(0x30EBFFFF),
                0.22f to Color(0x10DDF8FF),
                1.00f to Color.Transparent
            )
        )

        if (softVeilAlpha > 0f) {
            drawRect(color = Color(0xFFF0FCFF).copy(alpha = softVeilAlpha.coerceIn(0f, 0.9f)))
        }
    }
}

/**
 * Returns translucent, vibrant aurora-tinted glass surface color for cards, inputs, and dialogs.
 */
@Composable
fun auroraGlassColor(tint: AuroraGlassTint = AuroraGlassTint.CYAN): Color {
    return when (tint) {
        AuroraGlassTint.CYAN -> AuroraPulseSurfaceCyanGlass
        AuroraGlassTint.BLUE -> AuroraPulseSurfaceBlueGlass
        AuroraGlassTint.VIOLET -> AuroraPulseSurfaceVioletGlass
        AuroraGlassTint.PINK -> AuroraPulseSurfacePinkGlass
        AuroraGlassTint.DIALOG -> AuroraPulseDialogGlass
    }
}

/**
 * Returns a soft, multi-hue translucent glass brush for Aurora Pulse cards & containers.
 */
fun auroraGlassBrush(tint: AuroraGlassTint = AuroraGlassTint.CYAN): Brush {
    return when (tint) {
        AuroraGlassTint.CYAN -> Brush.linearGradient(
            listOf(Color(0xDDF0FEFF), Color(0xCCDCF5FF))
        )
        AuroraGlassTint.BLUE -> Brush.linearGradient(
            listOf(Color(0xD8E8F4FF), Color(0xC9E1EAFF))
        )
        AuroraGlassTint.VIOLET -> Brush.linearGradient(
            listOf(Color(0xD8F1EBFF), Color(0xCBE7DBFF))
        )
        AuroraGlassTint.PINK -> Brush.linearGradient(
            listOf(Color(0xD8FDE8FC), Color(0xCBF7DCFB))
        )
        AuroraGlassTint.DIALOG -> Brush.linearGradient(
            listOf(Color(0xF2F2FDFF), Color(0xECF0ECFF), Color(0xEBFCEEFF))
        )
    }
}

fun auroraGlassBorder(
    widthDp: Float = 1f,
    tint: AuroraGlassTint = AuroraGlassTint.CYAN
): BorderStroke {
    val accentEdge = when (tint) {
        AuroraGlassTint.CYAN -> AuroraPulseCyan.copy(alpha = 0.45f)
        AuroraGlassTint.BLUE -> AuroraPulseElectricBlue.copy(alpha = 0.42f)
        AuroraGlassTint.VIOLET -> AuroraPulseViolet.copy(alpha = 0.45f)
        AuroraGlassTint.PINK -> AuroraPulseMagenta.copy(alpha = 0.42f)
        AuroraGlassTint.DIALOG -> AuroraPulseViolet.copy(alpha = 0.38f)
    }
    return BorderStroke(
        width = widthDp.dp,
        brush = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.88f),
                accentEdge
            )
        )
    )
}

/**
 * Screen-level background helper:
 * - For Aurora Pulse, keeps the screen container transparent so the single root living gradient
 *   remains unbroken across tabs, headers, and transitions.
 * - For all other themes, paints the standard opaque MaterialTheme.colorScheme.background cleanly.
 */
fun Modifier.echoScreenBackground(
    fallback: Color? = null
): Modifier = composed {
    if (ThemeManager.colors.isAuroraPulse) {
        this
    } else {
        this.background(fallback ?: MaterialTheme.colorScheme.background)
    }
}

/**
 * Container color for Scaffolds so Aurora Pulse reveals the root living gradient continuously.
 */
@Composable
fun echoScaffoldContainerColor(
    fallback: Color = MaterialTheme.colorScheme.background
): Color {
    return if (ThemeManager.colors.isAuroraPulse) Color.Transparent else fallback
}

/**
 * Card/Panel surface color helper that cycles harmonious cyan/blue/violet/pink glass tints
 * when Aurora Pulse is active, while keeping existing themes identical.
 */
@Composable
fun echoAdaptiveSurfaceColor(
    tint: AuroraGlassTint = AuroraGlassTint.CYAN,
    fallback: Color = MaterialTheme.colorScheme.surface
): Color {
    return if (ThemeManager.colors.isAuroraPulse) auroraGlassColor(tint) else fallback
}
