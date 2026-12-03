package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionPhysicsProfile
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

@Composable
fun AdaptiveNavigationRailOrBar(
    activeTab: NavTab,
    onTabSelected: (NavTab) -> Unit,
    dmBadgeCount: Int = 0,
    currentUser: User?,
    isExpandedOrMedium: Boolean,
    isShortAndNarrow: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    val frostSurfaceBrush = when {
        isAuroraPulse -> Brush.verticalGradient(
            listOf(
                Color(0xCCE6FBFF),
                Color(0xC7E5EEFF)
            )
        )
        isDarkTheme -> Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.74f)
            )
        )
        else -> Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.84f)
            )
        )
    }

    val activePillBg = when {
        isAuroraPulse -> AuroraPulseViolet.copy(alpha = 0.18f)
        isDarkTheme -> MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    }
    val activeColor = if (isAuroraPulse) AuroraPulseRoyalBlue else MaterialTheme.colorScheme.primary
    val inactiveColor = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.90f)

    if (isExpandedOrMedium && !isShortAndNarrow) {
        // Navigation Rail for medium & expanded widths (foldables unfolded, tablets)
        Surface(
            modifier = modifier
                .fillMaxHeight()
                .width(82.dp)
                .registerPhysicsSurface(
                    surfaceId = "adaptive_nav_rail_surface",
                    material = SurfaceMaterial.WALKABLE_BAR,
                    shape = SurfaceShape.RECTANGLE
                )
                .registerInteractiveElement(
                    elementId = "adaptive_nav_rail_surface",
                    isInteractive = true,
                    isGrabbable = true,
                    isSittable = true,
                    anchors = listOf(
                        InteractionAnchor("rail_sit", AnchorRole.SIT_SPOT, 0.5f, 0.1f),
                        InteractionAnchor("rail_hang", AnchorRole.HANG_EDGE, 0.5f, 0.9f)
                    ),
                    responseType = InteractiveResponseType.PEEK_EDGE,
                    isSafeForAutonomousPlay = true
                ),
            color = Color.Transparent,
            tonalElevation = 0.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(frostSurfaceBrush)
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    NavTab.allTabs.forEach { tab ->
                        val isSelected = activeTab == tab
                        val pillColor by animateColorAsState(
                            targetValue = if (isSelected) activePillBg else Color.Transparent,
                            animationSpec = tween(200),
                            label = "railPill_${tab.id}"
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) activeColor else inactiveColor,
                            animationSpec = tween(200),
                            label = "railContent_${tab.id}"
                        )

                        Surface(
                            modifier = Modifier
                                .size(64.dp, 52.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(pillColor)
                                .clickable {
                                    if (activeTab != tab) {
                                        EchoHapticManager.getInstance(context).performPixelClick(view)
                                        PoliteSoundSynthesizer.playPopSound()
                                        onTabSelected(tab)
                                    }
                                }
                                .testTag("nav_rail_tab_${tab.id}"),
                            color = Color.Transparent
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                    if (tab == NavTab.PROFILE) {
                                        val avatar = currentUser?.avatarUrl ?: ""
                                        if (avatar.isNotBlank()) {
                                            AsyncImage(
                                                model = avatar,
                                                contentDescription = tab.label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(22.dp).clip(CircleShape)
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSelected) activeColor else Color(0xFF475569)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = (currentUser?.name?.take(1) ?: "U").uppercase(),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                        }
                                    } else {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label,
                                            tint = contentColor,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    if (tab == NavTab.DMS && dmBadgeCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 6.dp, y = (-4).dp)
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF229ED9)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (dmBadgeCount > 99) "99+" else "$dmBadgeCount",
                                                fontSize = 8.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = contentColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        // Standard or short-and-narrow floating bottom navigation bar
        BottomNavBar(
            activeTab = activeTab,
            onTabSelected = onTabSelected,
            dmBadgeCount = dmBadgeCount,
            currentUser = currentUser,
            modifier = modifier
        )
    }
}
