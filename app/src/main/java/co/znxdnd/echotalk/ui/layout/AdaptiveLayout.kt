package co.znxdnd.echotalk.ui.layout

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

enum class WindowWidthClass {
    COMPACT, // < 600dp (phones, flip cover if very narrow, portrait fold)
    MEDIUM,  // 600dp .. 839dp (foldable unfolded, small tablets, landscape phones)
    EXPANDED // >= 840dp (tablets, large foldables, desktop)
}

enum class WindowHeightClass {
    COMPACT, // < 480dp (flip cover screens, landscape phones)
    MEDIUM,  // 480dp .. 899dp (standard phones, foldables)
    EXPANDED // >= 900dp (tall phones, large tablets)
}

enum class FoldPostureState {
    FLAT,
    HALF_OPENED, // Tabletop posture
    UNKNOWN
}

enum class HingeOrientation {
    NONE,
    HORIZONTAL,
    VERTICAL
}

enum class AdaptiveNavigationMode {
    BOTTOM_BAR,             // Compact phone width
    FLIP_SIDE_RAIL,         // Short & narrow flip cover (compact side icon rail)
    RAIL_COLLAPSED,         // Medium width (foldable unfolded, small tablet)
    RAIL_PERMANENT_LABELED  // Expanded width (tablet, large foldable)
}

data class HingeTelemetry(
    val hasHinge: Boolean = false,
    val orientation: HingeOrientation = HingeOrientation.NONE,
    val hingePositionDp: Dp = 0.dp,
    val hingeThicknessDp: Dp = 0.dp
)

data class AdaptiveLayoutState(
    val widthClass: WindowWidthClass,
    val heightClass: WindowHeightClass,
    val screenWidthDp: Dp,
    val screenHeightDp: Dp,
    val fontScale: Float,
    val isShortAndNarrow: Boolean, // Flip cover or very compact display (~260x300..300x340)
    val isLandscape: Boolean,
    val foldPosture: FoldPostureState,
    val isTabletop: Boolean,
    val hinge: HingeTelemetry,
    val navigationMode: AdaptiveNavigationMode,
    val gridColumns: Int,
    val maxBubbleWidth: Dp,
    val contentPadding: Dp,
    val isTwoPaneSplit: Boolean,
    val railWidth: Dp
)

/**
 * Pure calculation helper enabling deterministic testing for all device targets,
 * fold postures, and font scale variations.
 */
fun computeAdaptiveLayoutState(
    widthDp: Dp,
    heightDp: Dp,
    fontScale: Float = 1.0f,
    isLandscape: Boolean = widthDp > heightDp,
    hinge: HingeTelemetry = HingeTelemetry(),
    forcePosture: FoldPostureState? = null
): AdaptiveLayoutState {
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

    // Flip cover: ~260x300 to 300x340, or extremely narrow/short outer displays
    val isShortAndNarrow = (widthDp <= 320.dp && heightDp <= 420.dp) ||
        (widthDp <= 300.dp && heightDp <= 480.dp) ||
        (widthDp <= 340.dp && heightDp <= 340.dp)

    val posture = forcePosture ?: when {
        hinge.hasHinge -> FoldPostureState.HALF_OPENED
        // Heuristic tabletop for unfolded foldables in near-square portrait
        widthDp in 580.dp..780.dp && heightDp in 650.dp..860.dp && !isLandscape -> FoldPostureState.HALF_OPENED
        else -> FoldPostureState.FLAT
    }

    val isTabletop = posture == FoldPostureState.HALF_OPENED &&
        (hinge.orientation == HingeOrientation.HORIZONTAL || (!isLandscape && heightDp >= 600.dp))

    val navigationMode = when {
        isShortAndNarrow -> AdaptiveNavigationMode.FLIP_SIDE_RAIL
        widthClass == WindowWidthClass.COMPACT -> AdaptiveNavigationMode.BOTTOM_BAR
        widthClass == WindowWidthClass.MEDIUM -> AdaptiveNavigationMode.RAIL_COLLAPSED
        else -> AdaptiveNavigationMode.RAIL_PERMANENT_LABELED
    }

    val railWidth = when (navigationMode) {
        AdaptiveNavigationMode.FLIP_SIDE_RAIL -> 54.dp
        AdaptiveNavigationMode.RAIL_COLLAPSED -> 80.dp
        AdaptiveNavigationMode.RAIL_PERMANENT_LABELED -> 98.dp
        AdaptiveNavigationMode.BOTTOM_BAR -> 0.dp
    }

    val columns = when {
        isShortAndNarrow -> 1
        widthClass == WindowWidthClass.COMPACT -> 2
        widthClass == WindowWidthClass.MEDIUM -> 3
        else -> 4
    }

    // Pane width for chat bubble measurement
    val conversationPaneWidth = if (widthClass != WindowWidthClass.COMPACT && !isShortAndNarrow) {
        (widthDp - railWidth) * 0.62f
    } else {
        widthDp - railWidth
    }
    val maxBubble = maxBubbleWidthForPane(conversationPaneWidth)

    val padding = when (widthClass) {
        WindowWidthClass.COMPACT -> if (isShortAndNarrow) 8.dp else 16.dp
        WindowWidthClass.MEDIUM -> 24.dp
        WindowWidthClass.EXPANDED -> 32.dp
    }

    val twoPane = widthClass != WindowWidthClass.COMPACT && !isShortAndNarrow

    return AdaptiveLayoutState(
        widthClass = widthClass,
        heightClass = heightClass,
        screenWidthDp = widthDp,
        screenHeightDp = heightDp,
        fontScale = fontScale,
        isShortAndNarrow = isShortAndNarrow,
        isLandscape = isLandscape,
        foldPosture = posture,
        isTabletop = isTabletop,
        hinge = hinge,
        navigationMode = navigationMode,
        gridColumns = columns,
        maxBubbleWidth = maxBubble,
        contentPadding = padding,
        isTwoPaneSplit = twoPane,
        railWidth = railWidth
    )
}

/**
 * Bubble width rule: max width stays about 78 percent of the pane,
 * but never more than 560dp so bubbles are not overstretched on wide screens.
 */
fun maxBubbleWidthForPane(paneWidthDp: Dp): Dp {
    return minOf(paneWidthDp * 0.78f, 560.dp)
}

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

@Composable
fun rememberAdaptiveLayoutState(): AdaptiveLayoutState {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val widthDp = configuration.screenWidthDp.dp
    val heightDp = configuration.screenHeightDp.dp
    val fontScale = density.fontScale
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val activity = remember(context) { context.findActivityOrNull() }
    var hingeTelemetry by remember { mutableStateOf(HingeTelemetry()) }

    LaunchedEffect(activity) {
        if (activity == null) return@LaunchedEffect
        runCatching {
            WindowInfoTracker.getOrCreate(activity)
                .windowLayoutInfo(activity)
                .collect { layoutInfo ->
                    val fold = layoutInfo.displayFeatures
                        .filterIsInstance<FoldingFeature>()
                        .firstOrNull()
                    hingeTelemetry = if (fold != null && fold.state == FoldingFeature.State.HALF_OPENED) {
                        val orient = if (fold.orientation == FoldingFeature.Orientation.HORIZONTAL) {
                            HingeOrientation.HORIZONTAL
                        } else {
                            HingeOrientation.VERTICAL
                        }
                        val posDp = with(density) {
                            if (orient == HingeOrientation.HORIZONTAL) {
                                fold.bounds.centerY().toDp()
                            } else {
                                fold.bounds.centerX().toDp()
                            }
                        }
                        val thicknessDp = with(density) {
                            if (orient == HingeOrientation.HORIZONTAL) {
                                fold.bounds.height().toDp()
                            } else {
                                fold.bounds.width().toDp()
                            }
                        }
                        HingeTelemetry(
                            hasHinge = true,
                            orientation = orient,
                            hingePositionDp = posDp,
                            hingeThicknessDp = thicknessDp
                        )
                    } else {
                        HingeTelemetry()
                    }
                }
        }
    }

    return remember(widthDp, heightDp, fontScale, isLandscape, hingeTelemetry) {
        computeAdaptiveLayoutState(
            widthDp = widthDp,
            heightDp = heightDp,
            fontScale = fontScale,
            isLandscape = isLandscape,
            hinge = hingeTelemetry
        )
    }
}
