package co.znxdnd.echotalk.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.ui.components.EchoAnimations
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Pure rubber-band resistance calculation used by [Modifier.springOverscroll].
 * Applies diminishing marginal travel as |currentOffset| approaches [maxOffsetPx] (~120dp),
 * and full 1:1 follow-back when pulling back toward 0.
 */
object SpringOverscrollPhysics {

    fun calculateRubberBandStep(
        currentOffsetPx: Float,
        rawDeltaPx: Float,
        maxOffsetPx: Float
    ): Float {
        if (maxOffsetPx <= 0f || rawDeltaPx == 0f) return currentOffsetPx

        // Pulling back toward zero tracks the finger 1:1 without over-shooting past 0 during pre-scroll
        val sameDirectionAsOffset = (currentOffsetPx == 0f) || ((currentOffsetPx > 0f) == (rawDeltaPx > 0f))
        if (!sameDirectionAsOffset) {
            val next = currentOffsetPx + rawDeltaPx
            return if ((currentOffsetPx > 0f && next < 0f) || (currentOffsetPx < 0f && next > 0f)) {
                0f
            } else {
                next
            }
        }

        // Diminishing resistance curve capped smoothly at maxOffsetPx
        val progress = (abs(currentOffsetPx) / maxOffsetPx).coerceIn(0f, 1f)
        val resistance = ((1f - progress) * (1f - progress) * 0.55f).coerceAtLeast(0f)
        val dampedDelta = rawDeltaPx * resistance
        return (currentOffsetPx + dampedDelta).coerceIn(-maxOffsetPx, maxOffsetPx)
    }

    /**
     * Computes a capped initial velocity for boundary fling bounce so a hard flick creates a
     * crisp overshoot bounce scaled by velocity without ever exceeding [maxOffsetPx].
     */
    fun clampBounceVelocity(
        velocityPxPerSec: Float,
        maxOffsetPx: Float
    ): Float {
        val maxVel = maxOffsetPx * 26f
        return velocityPxPerSec.coerceIn(-maxVel, maxVel)
    }
}

/**
 * Reusable spring rubber-band overscroll modifier for vertical and horizontal scrollables,
 * grids, rows, and pagers.
 *
 * Behavior:
 * - Absorbs unconsumed boundary drag with smooth progressive resistance capped at [maxOverscrollDp] (~120dp).
 * - Converts boundary fling velocity into a brief spring bounce and settles smoothly with
 *   dampingRatio ~ 0.7f and StiffnessMediumLow.
 * - Optional [canScroll] callback enables gentle rubber-band bounce even on short/unscrollable lists
 *   when content fits inside the viewport, without stealing orthogonal swipes or child taps.
 * - Zero per-frame allocations (uses GPU graphicsLayer translation only).
 * - Automatically disables custom stretch when Reduce Animations or Battery Saver / Lite mode is enabled.
 */
fun Modifier.springOverscroll(
    orientation: Orientation = Orientation.Vertical,
    enabled: Boolean = true,
    maxOverscrollDp: Dp = 120.dp,
    passThroughCrossAxis: Boolean = true,
    canScroll: (() -> Boolean)? = null
): Modifier = composed {
    val motionDisabled = !enabled || EchoAnimations.isMotionReduced() || EchoAnimations.liteModeGlobal
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val maxOffsetPx = remember(density, maxOverscrollDp) { with(density) { maxOverscrollDp.toPx() } }
    val overscrollOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(motionDisabled) {
        if (motionDisabled && overscrollOffset.value != 0f) {
            overscrollOffset.snapTo(0f)
        }
    }

    if (motionDisabled) {
        return@composed this
    }

    val snapSpring = remember {
        spring<Float>(
            dampingRatio = 0.70f,
            stiffness = Spring.StiffnessMediumLow
        )
    }

    val nestedConnection = remember(orientation, maxOffsetPx, passThroughCrossAxis) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val current = overscrollOffset.value
                if (abs(current) < 0.5f) return Offset.Zero

                val delta = if (orientation == Orientation.Vertical) available.y else available.x
                // Only intercept if user is pulling back toward neutral 0
                val pullingBack = (current > 0f && delta < 0f) || (current < 0f && delta > 0f)
                if (!pullingBack) return Offset.Zero

                val next = SpringOverscrollPhysics.calculateRubberBandStep(current, delta, maxOffsetPx)
                val consumedScalar = next - current
                scope.launch { overscrollOffset.snapTo(next) }
                return if (orientation == Orientation.Vertical) {
                    Offset(0f, consumedScalar)
                } else {
                    Offset(consumedScalar, 0f)
                }
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val leftover = if (orientation == Orientation.Vertical) available.y else available.x
                if (abs(leftover) < 0.5f) return Offset.Zero

                val next = SpringOverscrollPhysics.calculateRubberBandStep(
                    currentOffsetPx = overscrollOffset.value,
                    rawDeltaPx = leftover,
                    maxOffsetPx = maxOffsetPx
                )
                scope.launch { overscrollOffset.snapTo(next) }
                return if (orientation == Orientation.Vertical) {
                    Offset(if (passThroughCrossAxis) 0f else available.x, available.y)
                } else {
                    Offset(available.x, if (passThroughCrossAxis) 0f else available.y)
                }
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val current = overscrollOffset.value
                if (abs(current) < 0.5f) return Velocity.Zero

                val vel = if (orientation == Orientation.Vertical) available.y else available.x
                val clampedVel = SpringOverscrollPhysics.clampBounceVelocity(vel, maxOffsetPx)
                scope.launch {
                    overscrollOffset.animateTo(
                        targetValue = 0f,
                        animationSpec = snapSpring,
                        initialVelocity = clampedVel
                    )
                }
                return if (orientation == Orientation.Vertical) {
                    Velocity(0f, available.y)
                } else {
                    Velocity(available.x, 0f)
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val leftoverVel = if (orientation == Orientation.Vertical) available.y else available.x
                val current = overscrollOffset.value
                if (abs(current) >= 0.5f || abs(leftoverVel) > 180f) {
                    val clampedVel = SpringOverscrollPhysics.clampBounceVelocity(leftoverVel, maxOffsetPx)
                    scope.launch {
                        overscrollOffset.animateTo(
                            targetValue = 0f,
                            animationSpec = snapSpring,
                            initialVelocity = clampedVel
                        )
                    }
                    return if (orientation == Orientation.Vertical) {
                        Velocity(0f, available.y)
                    } else {
                        Velocity(available.x, 0f)
                    }
                }
                return Velocity.Zero
            }
        }
    }

    val shortListFallbackModifier = if (canScroll != null) {
        Modifier.pointerInput(orientation, maxOffsetPx, canScroll) {
            val touchSlop = viewConfig.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                if (canScroll()) return@awaitEachGesture

                var totalDx = 0f
                var totalDy = 0f
                var locked = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (change.isConsumed || canScroll()) break

                    val delta = change.position - change.previousPosition
                    totalDx += delta.x
                    totalDy += delta.y

                    if (!locked) {
                        val primary = if (orientation == Orientation.Vertical) abs(totalDy) else abs(totalDx)
                        val cross = if (orientation == Orientation.Vertical) abs(totalDx) else abs(totalDy)
                        if (cross > touchSlop && cross > primary * 0.85f) {
                            break
                        }
                        if (primary > touchSlop && primary >= 1.5f * cross) {
                            locked = true
                            change.consume()
                            val initDelta = if (orientation == Orientation.Vertical) totalDy else totalDx
                            val next = SpringOverscrollPhysics.calculateRubberBandStep(
                                currentOffsetPx = overscrollOffset.value,
                                rawDeltaPx = initDelta,
                                maxOffsetPx = maxOffsetPx
                            )
                            scope.launch { overscrollOffset.snapTo(next) }
                        }
                    } else {
                        change.consume()
                        val scalar = if (orientation == Orientation.Vertical) delta.y else delta.x
                        val next = SpringOverscrollPhysics.calculateRubberBandStep(
                            currentOffsetPx = overscrollOffset.value,
                            rawDeltaPx = scalar,
                            maxOffsetPx = maxOffsetPx
                        )
                        scope.launch { overscrollOffset.snapTo(next) }
                    }
                }
                if (abs(overscrollOffset.value) > 0.5f) {
                    scope.launch {
                        overscrollOffset.animateTo(0f, animationSpec = snapSpring)
                    }
                }
            }
        }
    } else {
        Modifier
    }

    this
        .then(shortListFallbackModifier)
        .nestedScroll(nestedConnection)
        .graphicsLayer {
            val clamped = overscrollOffset.value.coerceIn(-maxOffsetPx, maxOffsetPx)
            if (orientation == Orientation.Vertical) {
                translationY = clamped
            } else {
                translationX = clamped
            }
        }
}
