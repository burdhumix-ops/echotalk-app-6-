package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.layout.AdaptiveNavigationMode
import co.znxdnd.echotalk.ui.theme.*
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PoliteSoundSynthesizer

val ORDERED_NAV_TABS = listOf(
    NavTab.DISCOVER,
    NavTab.ROOMS,
    NavTab.DMS,
    NavTab.AI,
    NavTab.ARCADE,
    NavTab.PROFILE
)

@Composable
fun AdaptiveNavigationRail(
    activeTab: NavTab,
    onTabSelected: (NavTab) -> Unit,
    mode: AdaptiveNavigationMode,
    dmBadgeCount: Int,
    currentUser: User,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val repository = remember { EchoTalkRepository.getInstance() }
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val activeAccent = if (isAuroraPulse) AuroraPulseRoyalBlue else MaterialTheme.colorScheme.primary
    val inactiveColor = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.90f)

    val railWidth = when (mode) {
        AdaptiveNavigationMode.FLIP_SIDE_RAIL -> 54.dp
        AdaptiveNavigationMode.RAIL_COLLAPSED -> 80.dp
        AdaptiveNavigationMode.RAIL_PERMANENT_LABELED -> 98.dp
        AdaptiveNavigationMode.BOTTOM_BAR -> 0.dp
    }

    if (mode == AdaptiveNavigationMode.BOTTOM_BAR) return

    val showLabels = mode == AdaptiveNavigationMode.RAIL_PERMANENT_LABELED
    val isFlip = mode == AdaptiveNavigationMode.FLIP_SIDE_RAIL

    Surface(
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .testTag("adaptive_navigation_rail")
            .registerPhysicsSurface(
                surfaceId = "adaptive_nav_rail",
                material = SurfaceMaterial.WALKABLE_BAR,
                shape = SurfaceShape.ROUNDED_BAR
            ),
        color = echoAdaptiveSurfaceColor(
            tint = AuroraGlassTint.DIALOG,
            fallback = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        ),
        border = if (isAuroraPulse) {
            auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (isFlip) 4.dp else 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isFlip) 6.dp else 12.dp, Alignment.CenterVertically)
        ) {
            ORDERED_NAV_TABS.forEach { tab ->
                val isSelected = tab == activeTab
                val interactionSource = remember { MutableInteractionSource() }

                val backgroundColor by animateColorAsState(
                    targetValue = if (isSelected) activeAccent.copy(alpha = 0.20f) else Color.Transparent,
                    animationSpec = tween(220),
                    label = "RailTabBg"
                )

                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) activeAccent else inactiveColor,
                    animationSpec = tween(220),
                    label = "RailTabColor"
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(backgroundColor)
                        .testTag("nav_rail_tab_${tab.id}")
                        .semantics {
                            contentDescription = "${tab.label} tab"
                        }
                        .registerInteractiveElement(
                            elementId = "rail_tab_${tab.id}",
                            isInteractive = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor(
                                    id = "rail_tab_tap_${tab.id}",
                                    role = AnchorRole.TAP_TARGET,
                                    normalizedX = 0.5f,
                                    normalizedY = 0.5f
                                )
                            ),
                            responseType = InteractiveResponseType.ELASTIC_NUDGE
                        )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple()
                        ) {
                            EchoHapticManager.getInstance(context).performPixelClick(view)
                            PoliteSoundSynthesizer.playPopSound()
                            if (tab == activeTab) {
                                repository.triggerScrollToTop(tab.id)
                            } else {
                                onTabSelected(tab)
                            }
                        }
                        .padding(vertical = if (isFlip) 6.dp else 8.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        contentAlignment = Alignment.TopEnd
                    ) {
                        if (tab == NavTab.PROFILE && currentUser.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = currentUser.avatarUrl,
                                contentDescription = tab.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(if (isFlip) 24.dp else 28.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (isSelected) 1.5.dp else 0.dp,
                                        color = if (isSelected) activeAccent else Color.Transparent,
                                        shape = CircleShape
                                    )
                            )
                        } else {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(if (isFlip) 22.dp else 26.dp)
                            )
                        }

                        if (tab == NavTab.DMS && dmBadgeCount > 0) {
                            Badge(
                                containerColor = Color(0xFFFF3B30),
                                contentColor = Color.White,
                                modifier = Modifier
                                    .offset(x = 6.dp, y = (-4).dp)
                                    .size(if (isFlip) 14.dp else 16.dp)
                            ) {
                                Text(
                                    text = if (dmBadgeCount > 9) "9+" else "$dmBadgeCount",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (showLabels) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
