package co.znxdnd.echotalk.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.auth.TourState
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PerformanceManager
import co.znxdnd.echotalk.utils.PerformanceProfile
import kotlinx.coroutines.delay

private data class TourCardSpec(
    val stepIndex: Int,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val badgeLabel: String
)

private val tourCards = listOf(
    TourCardSpec(
        stepIndex = 0,
        title = "Discover People",
        description = "Find friends nearby or globally, inspect profiles, and kick off new conversations.",
        icon = Icons.Default.Explore,
        badgeLabel = "Discover"
    ),
    TourCardSpec(
        stepIndex = 1,
        title = "Rooms",
        description = "Join topic-based public rooms where most messages fade after 24 hours.",
        icon = Icons.Default.Radio,
        badgeLabel = "Rooms"
    ),
    TourCardSpec(
        stepIndex = 2,
        title = "Chats & DMs",
        description = "Send private 1-on-1 messages, voice notes, photos, or start encrypted voice and video calls.",
        icon = Icons.Default.Forum,
        badgeLabel = "Chats"
    ),
    TourCardSpec(
        stepIndex = 3,
        title = "EchoBot & Arcade",
        description = "Chat with EchoBot AI or challenge friends in live Chess and quick Arcade games.",
        icon = Icons.Default.AutoAwesome,
        badgeLabel = "EchoBot & Arcade"
    ),
    TourCardSpec(
        stepIndex = 4,
        title = "Your Profile",
        description = "Customize your bio, photos, privacy preferences, and share your @handle with friends.",
        icon = Icons.Default.Person,
        badgeLabel = "Profile"
    )
)

/**
 * Returns the bottom navigation tab that should be scrolled into focus for a given tour step.
 */
fun tourFocusTabForStep(stepIndex: Int): NavTab? = when (stepIndex) {
    0 -> NavTab.DISCOVER
    1 -> NavTab.ROOMS
    2 -> NavTab.DMS
    3 -> NavTab.AI
    4 -> NavTab.PROFILE
    else -> null
}

/**
 * Computes the spotlight bounding rectangle in root coordinates for the active tour step.
 */
fun resolveTourTargetRect(stepIndex: Int, tabBounds: Map<NavTab, Rect>): Rect? = when (stepIndex) {
    0 -> tabBounds[NavTab.DISCOVER]
    1 -> tabBounds[NavTab.ROOMS]
    2 -> tabBounds[NavTab.DMS]
    3 -> {
        val arcade = tabBounds[NavTab.ARCADE]
        val ai = tabBounds[NavTab.AI]
        when {
            arcade != null && ai != null && !arcade.isEmpty && !ai.isEmpty -> Rect(
                left = minOf(arcade.left, ai.left),
                top = minOf(arcade.top, ai.top),
                right = maxOf(arcade.right, ai.right),
                bottom = maxOf(arcade.bottom, ai.bottom)
            )
            ai != null && !ai.isEmpty -> ai
            arcade != null && !arcade.isEmpty -> arcade
            else -> null
        }
    }
    4 -> tabBounds[NavTab.PROFILE]
    else -> null
}

/**
 * FirstTimeTourOverlay: Compact 5-step guided product tour with adaptive spotlight cutout
 * over the bottom navigation bar, motion-reduction / LITE-profile safety, Back/Next/Skip controls,
 * and a brief (< 1s) completion celebration.
 */
@Composable
fun FirstTimeTourOverlay(
    tourState: TourState,
    tabBounds: Map<NavTab, Rect>,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onFinishCelebration: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!tourState.isVisible) return

    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val haptics = remember(context) { EchoHapticManager.getInstance(context) }
    val perfProfile by PerformanceManager.getInstance(context).activeProfile.collectAsState()
    val reducedMotion = EchoAnimations.isMotionReduced() || perfProfile == PerformanceProfile.LITE

    BackHandler(enabled = true) {
        onSkip()
    }

    LaunchedEffect(tourState.showCelebration) {
        if (tourState.showCelebration) {
            haptics.performPixelClick(view)
            delay(750L)
            onFinishCelebration()
        }
    }

    val safeStep = tourState.stepIndex.coerceIn(0, OnboardingManager.TOUR_TOTAL_STEPS - 1)
    val currentCard = tourCards[safeStep]
    val targetRect = if (!tourState.showCelebration) resolveTourTargetRect(safeStep, tabBounds) else null

    val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.68f)
    val ringColor = MaterialTheme.colorScheme.primary
    val cardShape = remember { RoundedCornerShape(24.dp) }
    val cardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { /* Block background taps during tour */ }
            }
            .testTag("first_time_tour_overlay")
    ) {
        val rootWidthPx = with(density) { maxWidth.toPx() }
        val rootHeightPx = with(density) { maxHeight.toPx() }
        val spotlightPadPx = with(density) { 6.dp.toPx() }
        val spotlightRadiusPx = with(density) { 18.dp.toPx() }
        val strokeWidthPx = with(density) { 2.dp.toPx() }

        // Spotlight scrim layer (allocated only while tour overlay is visible)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            drawRect(color = scrimColor)

            if (targetRect != null && !targetRect.isEmpty && rootWidthPx > 0f && rootHeightPx > 0f) {
                val left = (targetRect.left - spotlightPadPx).coerceIn(0f, size.width)
                val top = (targetRect.top - spotlightPadPx).coerceIn(0f, size.height)
                val right = (targetRect.right + spotlightPadPx).coerceIn(left, size.width)
                val bottom = (targetRect.bottom + spotlightPadPx).coerceIn(top, size.height)
                val cutoutW = (right - left).coerceAtLeast(1f)
                val cutoutH = (bottom - top).coerceAtLeast(1f)
                val radius = CornerRadius(spotlightRadiusPx, spotlightRadiusPx)

                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(cutoutW, cutoutH),
                    cornerRadius = radius,
                    blendMode = BlendMode.Clear
                )
                drawRoundRect(
                    color = ringColor,
                    topLeft = Offset(left, top),
                    size = Size(cutoutW, cutoutH),
                    cornerRadius = radius,
                    style = Stroke(width = strokeWidthPx)
                )
            }
        }

        val targetInLowerHalf = targetRect != null && !targetRect.isEmpty && targetRect.center.y > rootHeightPx * 0.5f
        val containerAlignment = when {
            tourState.showCelebration -> Alignment.Center
            targetInLowerHalf -> Alignment.BottomCenter
            else -> Alignment.Center
        }
        val extraBottomClearance = if (targetInLowerHalf && !tourState.showCelebration) 104.dp else 20.dp

        AdaptiveContainer(
            maxWidth = 420.dp,
            modifier = Modifier
                .align(containerAlignment)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = extraBottomClearance)
        ) {
            if (tourState.showCelebration) {
                Surface(
                    shape = cardShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = cardBorder,
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tour_celebration_card")
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Tour completed",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "You're all set",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enjoy exploring EchoTalks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                AnimatedContent(
                    targetState = currentCard,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            fadeIn(
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            ) togetherWith fadeOut(tween(150))
                        }
                    },
                    label = "TourStepCard"
                ) { card ->
                    Surface(
                        shape = cardShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = cardBorder,
                        tonalElevation = 8.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tour_step_card_${card.stepIndex}")
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = card.icon,
                                            contentDescription = card.badgeLabel,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Step ${card.stepIndex + 1} of ${OnboardingManager.TOUR_TOTAL_STEPS}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = card.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }

                                TextButton(
                                    onClick = {
                                        haptics.performPixelClick(view)
                                        onSkip()
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("tour_skip_button")
                                ) {
                                    Text("Skip")
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            LinearProgressIndicator(
                                progress = { (card.stepIndex + 1).toFloat() / OnboardingManager.TOUR_TOTAL_STEPS.toFloat() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                            )

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = card.description,
                                style = MaterialTheme.typography.bodyLarge,
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (card.stepIndex > 0) {
                                    OutlinedButton(
                                        onClick = {
                                            haptics.performPixelClick(view)
                                            onBack()
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("tour_back_button")
                                    ) {
                                        Text("Back")
                                    }
                                } else {
                                    Spacer(modifier = Modifier.width(8.dp))
                                }

                                val isLast = card.stepIndex == OnboardingManager.TOUR_TOTAL_STEPS - 1
                                Button(
                                    onClick = {
                                        haptics.performPixelClick(view)
                                        onNext()
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("tour_next_button")
                                ) {
                                    Text(if (isLast) "Finish" else "Next")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
