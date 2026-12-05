package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.ElasticInteractionController
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionPhysicsProfile
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.ui.theme.AuroraPulseCyan
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseMagenta
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PoliteSoundSynthesizer
import kotlinx.coroutines.launch

/**
 * Bottom padding clearance provided to scrollable screens so their last items/controls
 * remain comfortably reachable above the overlapping frosted bottom navigation pill.
 */
val LocalFloatingBottomBarClearance = compositionLocalOf { 0.dp }

/**
 * NavTab: Core navigation destinations for EchoTalk.
 * The bar displays exactly 3 prominent main tabs in the visible window:
 * Profile, Chats, and Discover.
 * The remaining tabs (Rooms, Arcade, EchoBot AI) appear smoothly after horizontal scroll.
 */
enum class NavTab(val id: String, val label: String, val icon: ImageVector) {
    PROFILE("profile", "Profile", Icons.Default.Person),
    DMS("dms", "Chats", Icons.Default.Forum),
    DISCOVER("discover", "Discover", Icons.Default.Explore),
    ROOMS("rooms", "Rooms", Icons.Default.Radio),
    ARCADE("arcade", "Arcade", Icons.Default.SportsEsports),
    AI("ai", "EchoBot", Icons.Default.AutoAwesome);

    companion object {
        val mainTabs = listOf(PROFILE, DMS, DISCOVER)
        val scrollableTabs = listOf(ROOMS, ARCADE, AI)
        val allTabs = listOf(PROFILE, DMS, DISCOVER, ROOMS, ARCADE, AI)
        val primaryTabs = allTabs
        val CHATS = DMS
    }
}

/**
 * NavTabItem: Renders a single navigation tab with generous touch targets,
 * live user avatar, active pill background highlight, and zero icon or label cropping.
 */
@Composable
private fun NavTabItem(
    tab: NavTab,
    tabWidth: Dp,
    isSelected: Boolean,
    currentUser: User?,
    dmBadgeCount: Int,
    activePillBg: Color,
    activeColor: Color,
    inactiveIconColor: Color,
    inactiveTextColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val animatedPillBrush = if (isAuroraPulse && isSelected) {
        Brush.horizontalGradient(
            listOf(
                AuroraPulseCyan.copy(alpha = 0.28f),
                AuroraPulseViolet.copy(alpha = 0.28f)
            )
        )
    } else null
    val animatedPillColor by animateColorAsState(
        targetValue = if (isSelected) activePillBg else Color.Transparent,
        animationSpec = tween(durationMillis = 200),
        label = "activePillColor_${tab.id}"
    )
    val animatedContentColor by animateColorAsState(
        targetValue = if (isSelected) activeColor else inactiveIconColor,
        animationSpec = tween(durationMillis = 200),
        label = "contentColor_${tab.id}"
    )

    Box(
        modifier = modifier
            .width(tabWidth)
            .fillMaxHeight()
            .springButton(pressedScale = 0.90f, onClick = onClick)
            .testTag("nav_tab_${tab.id}"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .let { baseMod ->
                    if (animatedPillBrush != null) {
                        baseMod.background(animatedPillBrush, RoundedCornerShape(22.dp))
                    } else {
                        baseMod.background(animatedPillColor, RoundedCornerShape(22.dp))
                    }
                }
                .padding(horizontal = 13.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier.size(26.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (tab == NavTab.PROFILE) {
                        val avatarUrl = currentUser?.avatarUrl ?: ""
                        if (avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = tab.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(25.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.5.dp,
                                        color = if (isSelected) activeColor else Color.White.copy(alpha = 0.45f),
                                        shape = CircleShape
                                    )
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(25.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> activeColor
                                            isAuroraPulse -> AuroraPulseElectricBlue
                                            else -> Color(0xFF475569)
                                        }
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.5.dp,
                                        color = if (isSelected) activeColor else Color.White.copy(alpha = 0.65f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = (currentUser?.name?.take(1) ?: "U").uppercase(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    } else {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = animatedContentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (tab == NavTab.DMS && dmBadgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 6.dp, y = (-4).dp)
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF229ED9)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (dmBadgeCount > 99) "99+" else "$dmBadgeCount",
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(1.dp))

                Text(
                    text = tab.label,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) activeColor else inactiveTextColor,
                    letterSpacing = 0.15.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Frosted Glass Translucent Floating Pill Bottom Navigation Bar:
 * Floats cleanly above scrolling content so lists move seamlessly underneath.
 * Displays 3 main tabs (Profile, Chats, Discover) with horizontal scroll for Rooms, Arcade, EchoBot.
 */
@Composable
fun BottomNavBar(
    activeTab: NavTab,
    onTabSelected: (NavTab) -> Unit,
    dmBadgeCount: Int = 0,
    currentUser: User?,
    modifier: Modifier = Modifier,
    tourFocusTab: NavTab? = null,
    onTabBoundsChanged: (NavTab, Rect) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    // Smooth translucent frosted glass surface that lets scrolling items show softly underneath
    val frostSurfaceBrush = when {
        isAuroraPulse -> Brush.horizontalGradient(
            listOf(
                Color(0xCCE6FBFF),
                Color(0xC7E5EEFF),
                Color(0xC9F1E4FF)
            )
        )
        isDarkTheme -> Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.54f)
            )
        )
        else -> Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.64f)
            )
        )
    }

    val specularBorder = if (isAuroraPulse) {
        BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(
                    Color.White.copy(alpha = 0.92f),
                    AuroraPulseCyan.copy(alpha = 0.55f),
                    AuroraPulseViolet.copy(alpha = 0.50f),
                    AuroraPulseMagenta.copy(alpha = 0.40f)
                )
            )
        )
    } else {
        BorderStroke(
            width = 0.8.dp,
            brush = Brush.verticalGradient(
                listOf(
                    if (isDarkTheme) Color.White.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.85f),
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                    if (isDarkTheme) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)
                )
            )
        )
    }

    val activePillBg = when {
        isAuroraPulse -> AuroraPulseViolet.copy(alpha = 0.18f)
        isDarkTheme -> MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    }
    val activeColor = if (isAuroraPulse) AuroraPulseRoyalBlue else MaterialTheme.colorScheme.primary
    val inactiveIconColor = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.90f)
    val inactiveTextColor = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.90f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        val elasticController = ElasticInteractionController.instance
        val priorityManager = InteractionPriorityManager.instance
        val companionPullProgress by elasticController.barPullProgress.collectAsState()
        val companionDisplacementPx by elasticController.barDisplacementPx.collectAsState()

        LaunchedEffect(scrollState.isScrollInProgress) {
            if (scrollState.isScrollInProgress) {
                priorityManager.notifyUserTouchedElement(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
                elasticController.cancelImmediate(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
            }
        }

        var companionScrollDriven by remember { mutableStateOf(false) }
        val isSliding = !companionScrollDriven && (scrollState.isScrollInProgress || scrollState.value > 10)
        val compactBarWidth = 250.dp
        val expandedBarWidth = minOf(maxWidth, 368.dp)
        val companionTargetWidth = compactBarWidth + (expandedBarWidth - compactBarWidth) * companionPullProgress.coerceIn(0f, 1f)

        val animatedBarWidth by animateDpAsState(
            targetValue = if (isSliding) expandedBarWidth else companionTargetWidth,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            ),
            label = "navBarDynamicWidth"
        )

        val tabWidth = 78.dp
        val barInnerPadding = 8.dp

        LaunchedEffect(companionPullProgress) {
            if (!scrollState.isScrollInProgress &&
                priorityManager.isAutonomousInteractionAllowed(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
            ) {
                if (companionPullProgress > 0.02f) {
                    companionScrollDriven = true
                    val pullPx = with(density) { (tabWidth * 1.35f).toPx() } * companionPullProgress
                    scrollState.scrollTo(pullPx.toInt().coerceAtLeast(0))
                } else if (companionScrollDriven) {
                    companionScrollDriven = false
                    val backTarget = when {
                        NavTab.allTabs.indexOf(activeTab) < 3 -> 0
                        else -> ((NavTab.allTabs.indexOf(activeTab) - 2) * with(density) { tabWidth.toPx() }).toInt()
                    }
                    scrollState.animateScrollTo(backTarget.coerceAtLeast(0))
                }
            } else {
                companionScrollDriven = false
            }
        }

        val scrollTargetTab = tourFocusTab ?: activeTab
        LaunchedEffect(scrollTargetTab) {
            val index = NavTab.allTabs.indexOf(scrollTargetTab)
            if (index >= 0) {
                coroutineScope.launch {
                    val tabWidthPx = with(density) { tabWidth.toPx() }
                    val targetScrollPx = if (index < 3) {
                        0
                    } else {
                        ((index - 2) * tabWidthPx).toInt()
                    }
                    scrollState.animateScrollTo(targetScrollPx.coerceAtLeast(0))
                }
            }
        }

        val barAnchors = remember {
            listOf(
                InteractionAnchor("nav_pull_right", AnchorRole.PULL_HANDLE, normalizedX = 0.94f, normalizedY = 0.3f),
                InteractionAnchor("nav_pull_left", AnchorRole.PULL_HANDLE, normalizedX = 0.06f, normalizedY = 0.3f),
                InteractionAnchor("nav_sit_center", AnchorRole.SIT_SPOT, normalizedX = 0.50f, normalizedY = 0.0f),
                InteractionAnchor("nav_peek_corner", AnchorRole.PEEK_CORNER, normalizedX = 0.86f, normalizedY = 0.0f)
            )
        }
        val barPhysicsProfile = remember {
            InteractionPhysicsProfile(
                springStiffness = 120f,
                springDamping = 16f,
                maxPullDisplacementPx = 92f,
                pullSensitivity = 1.0f,
                mass = 1.0f
            )
        }

        Surface(
            shape = RoundedCornerShape(30.dp),
            color = Color.Transparent,
            border = specularBorder,
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .width(animatedBarWidth)
                .height(58.dp)
                .graphicsLayer {
                    translationX = (companionDisplacementPx * 0.14f).coerceIn(-16f, 16f)
                }
                .pointerInput(elasticController, priorityManager) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.any { it.pressed }) {
                                priorityManager.notifyUserTouchedElement(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
                                elasticController.cancelImmediate(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
                            }
                        }
                    }
                }
                .clip(RoundedCornerShape(30.dp))
                .background(frostSurfaceBrush)
                .registerPhysicsSurface(
                    surfaceId = "bottom_nav_bar_surface",
                    material = SurfaceMaterial.WALKABLE_BAR,
                    shape = SurfaceShape.ROUNDED_BAR
                )
                .registerInteractiveElement(
                    elementId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                    isInteractive = true,
                    isGrabbable = true,
                    isPullable = true,
                    isExpandable = true,
                    isSittable = true,
                    anchors = barAnchors,
                    responseType = InteractiveResponseType.EXPAND_BAR,
                    physicsProfile = barPhysicsProfile,
                    expansionProgress = if (isSliding) 1f else companionPullProgress,
                    isSafeForAutonomousPlay = true
                )
                .testTag("floating_bottom_nav_bar")
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Subtle top frost sheen line for realistic glass edge highlight
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (isDarkTheme) 0.08f else 0.30f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalScroll(scrollState)
                        .padding(horizontal = barInnerPadding, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NavTab.allTabs.forEach { tab ->
                        NavTabItem(
                            tab = tab,
                            tabWidth = tabWidth,
                            isSelected = activeTab == tab,
                            currentUser = currentUser,
                            dmBadgeCount = dmBadgeCount,
                            activePillBg = activePillBg,
                            activeColor = activeColor,
                            inactiveIconColor = inactiveIconColor,
                            inactiveTextColor = inactiveTextColor,
                            modifier = Modifier.onGloballyPositioned { coords ->
                                onTabBoundsChanged(tab, coords.boundsInRoot())
                            },
                            onClick = {
                                EchoHapticManager.getInstance(context).performPixelClick(view)
                                PoliteSoundSynthesizer.playPopSound()
                                if (activeTab != tab) {
                                    onTabSelected(tab)
                                } else {
                                    co.znxdnd.echotalk.data.repository.EchoTalkRepository.getInstance().triggerScrollToTop(tab.id)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
