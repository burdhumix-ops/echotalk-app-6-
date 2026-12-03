package co.znxdnd.echotalk.ui.layout

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class WindowWidthClass {
    COMPACT, // < 600dp (phones, flip cover if very narrow, portrait fold)
    MEDIUM,  // 600dp .. 840dp (foldable unfolded, small tablets, landscape phones)
    EXPANDED // > 840dp (tablets, large foldables, desktop)
}

enum class WindowHeightClass {
    COMPACT, // < 480dp (flip cover screens, landscape phones)
    MEDIUM,  // 480dp .. 900dp (standard phones, foldables)
    EXPANDED // > 900dp (tall phones, large tablets)
}

enum class FoldPostureState {
    FLAT,
    HALF_OPENED, // Tabletop posture
    UNKNOWN
}

data class AdaptiveLayoutState(
    val widthClass: WindowWidthClass,
    val heightClass: WindowHeightClass,
    val screenWidthDp: Dp,
    val screenHeightDp: Dp,
    val isShortAndNarrow: Boolean, // Flip cover or very compact outer display
    val isLandscape: Boolean,
    val foldPosture: FoldPostureState,
    val gridColumns: Int,
    val maxBubbleWidth: Dp,
    val contentPadding: Dp,
    val isTwoPaneSplit: Boolean
)

@Composable
fun rememberAdaptiveLayoutState(): AdaptiveLayoutState {
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp.dp
    val heightDp = configuration.screenHeightDp.dp
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val widthClass = when {
        widthDp < 600.dp -> WindowWidthClass.COMPACT
        widthDp < 840.dp -> WindowWidthClass.MEDIUM
        else -> WindowWidthClass.EXPANDED
    }

    val heightClass = when {
        heightDp < 480.dp -> WindowHeightClass.COMPACT
        heightDp < 900.dp -> WindowHeightClass.MEDIUM
        else -> WindowHeightClass.EXPANDED
    }

    val isShortAndNarrow = widthDp <= 340.dp && heightDp <= 420.dp || (widthDp <= 320.dp && heightDp <= 600.dp)

    // Heuristic fold posture check based on near-square unfolded foldables or simulated posture
    val foldPosture = when {
        widthDp in 600.dp..780.dp && heightDp in 650.dp..840.dp && !isLandscape -> FoldPostureState.HALF_OPENED
        else -> FoldPostureState.FLAT
    }

    return remember(widthDp, heightDp, isLandscape, widthClass, heightClass, isShortAndNarrow, foldPosture) {
        val columns = when (widthClass) {
            WindowWidthClass.COMPACT -> if (isLandscape) 2 else 1
            WindowWidthClass.MEDIUM -> 2
            WindowWidthClass.EXPANDED -> if (isLandscape) 4 else 3
        }

        val maxBubble = when (widthClass) {
            WindowWidthClass.COMPACT -> minOf(widthDp * 0.78f, 560.dp)
            WindowWidthClass.MEDIUM -> 480.dp
            WindowWidthClass.EXPANDED -> 560.dp
        }

        val padding = when (widthClass) {
            WindowWidthClass.COMPACT -> if (isShortAndNarrow) 8.dp else 16.dp
            WindowWidthClass.MEDIUM -> 24.dp
            WindowWidthClass.EXPANDED -> 32.dp
        }

        val twoPane = widthClass != WindowWidthClass.COMPACT && !isShortAndNarrow

        AdaptiveLayoutState(
            widthClass = widthClass,
            heightClass = heightClass,
            screenWidthDp = widthDp,
            screenHeightDp = heightDp,
            isShortAndNarrow = isShortAndNarrow,
            isLandscape = isLandscape,
            foldPosture = foldPosture,
            gridColumns = columns,
            maxBubbleWidth = maxBubble,
            contentPadding = padding,
            isTwoPaneSplit = twoPane
        )
    }
}
