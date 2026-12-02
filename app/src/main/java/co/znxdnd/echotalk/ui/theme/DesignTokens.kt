package co.znxdnd.echotalk.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shared design tokens for spacing, corner radii, borders, elevation, and touch targets.
 * Complements MaterialTheme.colorScheme and ThemeManager without altering theme identities.
 */
object EchoSpacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 20.dp
    val xxl: Dp = 24.dp

    val screenHorizontal: Dp = 16.dp
    val inboxRowHeight: Dp = 72.dp
    val inboxAvatarSize: Dp = 52.dp
    val chatHeaderAvatarSize: Dp = 38.dp
    val minTouchTarget: Dp = 48.dp
    val bubbleGroupGap: Dp = 2.dp
    val bubbleInterGroupGap: Dp = 10.dp
}

object EchoRadius {
    val xs: Dp = 5.dp
    val sm: Dp = 10.dp
    val md: Dp = 14.dp
    val lg: Dp = 18.dp
    val xl: Dp = 24.dp
    val pill: Dp = 26.dp

    val cardShape = RoundedCornerShape(lg)
    val sheetShape = RoundedCornerShape(topStart = xl, topEnd = xl)
    val dialogShape = RoundedCornerShape(xl)
    val chipShape = RoundedCornerShape(md)
    val pillShape = RoundedCornerShape(pill)
}

object EchoElevation {
    val none: Dp = 0.dp
    val subtle: Dp = 1.dp
    val card: Dp = 2.dp
    val floating: Dp = 4.dp
    val modal: Dp = 6.dp
}

object EchoBorder {
    val hairline: Dp = 0.5.dp
    val subtle: Dp = 0.85.dp

    @Composable
    fun subtleStroke(alpha: Float = 0.24f): BorderStroke {
        val color: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha)
        return BorderStroke(hairline, color)
    }

    @Composable
    fun dividerColor(alpha: Float = 0.18f): Color {
        return MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha)
    }
}
