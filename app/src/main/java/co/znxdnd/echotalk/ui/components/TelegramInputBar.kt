package co.znxdnd.echotalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseCyan
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseMagenta
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.utils.EchoHapticManager

/**
 * TelegramInputBar:
 * Powered by MinimalAdaptiveChatPill — compact pill by default, smooth spring expansion on focus/typing,
 * secondary actions tucked cleanly inside the expandable glass tools tray, and automatic theme adaptation.
 */
@Composable
fun TelegramInputBar(
    messageText: String,
    onMessageChange: (String) -> Unit,
    onSendMessage: () -> Unit,
    onSendLike: () -> Unit,
    onOpenStickerDrawer: () -> Unit,
    isSendViewOnce: Boolean,
    onToggleViewOnce: () -> Unit,
    onOpenPhotoEditor: () -> Unit,
    onOpenDoodle: () -> Unit,
    onToggleVoiceRecording: () -> Unit,
    isRecording: Boolean,
    onOpenGameChallenge: () -> Unit,
    isInputBlocked: Boolean,
    placeholder: String = "Message...",
    replyingToText: String? = null,
    onCancelReply: () -> Unit = {},
    editingMessageText: String? = null,
    onCancelEdit: () -> Unit = {},
    surfaceIdPrefix: String = "dm",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val hapticManager = remember(context) { EchoHapticManager.getInstance(context) }
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val inkPrimary = if (isAuroraPulse) AuroraPulseInkPrimary else MaterialTheme.colorScheme.onSurface
    val inkSecondary = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant

    val toolsList = listOf(
        ChatPillAction(
            id = "dm_photo",
            icon = Icons.Rounded.PhotoCamera,
            label = "Photo",
            tint = if (isAuroraPulse) AuroraPulseElectricBlue else Color(0xFF3B82F6),
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onOpenPhotoEditor()
            }
        ),
        ChatPillAction(
            id = "dm_doodle",
            icon = Icons.Rounded.Brush,
            label = "Doodle",
            tint = if (isAuroraPulse) AuroraPulseMagenta else Color(0xFFEC4899),
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onOpenDoodle()
            }
        ),
        ChatPillAction(
            id = "dm_stickers",
            icon = Icons.Rounded.EmojiEmotions,
            label = "Stickers",
            tint = if (isAuroraPulse) AuroraPulseViolet else Color(0xFF8B5CF6),
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onOpenStickerDrawer()
            }
        ),
        ChatPillAction(
            id = "dm_game",
            icon = Icons.Rounded.SportsEsports,
            label = "Game 1v1",
            tint = Color(0xFFF59E0B),
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onOpenGameChallenge()
            }
        ),
        ChatPillAction(
            id = "dm_view_once",
            icon = Icons.Rounded.LocalFireDepartment,
            label = "View-Once",
            tint = if (isSendViewOnce) Color(0xFFEF4444) else if (isAuroraPulse) AuroraPulseCyan else Color(0xFF10B981),
            selected = isSendViewOnce,
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onToggleViewOnce()
            }
        ),
        ChatPillAction(
            id = "dm_like",
            icon = Icons.Rounded.ThumbUp,
            label = "Like",
            tint = if (isAuroraPulse) AuroraPulseElectricBlue else MaterialTheme.colorScheme.primary,
            onClick = {
                hapticManager.performTelegramDmContextMenu(view)
                onSendLike()
            }
        )
    )

    val dockModifier = Modifier
        .registerPhysicsSurface(
            surfaceId = "${surfaceIdPrefix}_input_dock_surface",
            material = SurfaceMaterial.WALKABLE_BAR,
            shape = SurfaceShape.RECTANGLE
        )
        .registerInteractiveElement(
            elementId = "${surfaceIdPrefix}_input_dock_surface",
            isInteractive = true,
            isGrabbable = true,
            isPullable = true,
            isSittable = true,
            anchors = listOf(
                InteractionAnchor("${surfaceIdPrefix}_dock_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                InteractionAnchor("${surfaceIdPrefix}_dock_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                InteractionAnchor("${surfaceIdPrefix}_dock_pull", AnchorRole.PULL_HANDLE, 0.85f, 0f)
            ),
            responseType = InteractiveResponseType.ELASTIC_NUDGE,
            isSafeForAutonomousPlay = true
        )

    val pillPhysicsModifier = Modifier
        .registerPhysicsSurface(
            surfaceId = "${surfaceIdPrefix}_box_input_surface",
            material = SurfaceMaterial.INTERACTIVE_CARD,
            shape = SurfaceShape.ROUNDED_BAR
        )
        .registerInteractiveElement(
            elementId = "${surfaceIdPrefix}_box_input_surface",
            isInteractive = true,
            isGrabbable = true,
            isPullable = true,
            isSittable = true,
            anchors = listOf(
                InteractionAnchor("${surfaceIdPrefix}_box_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                InteractionAnchor("${surfaceIdPrefix}_box_hang", AnchorRole.HANG_EDGE, 0.12f, 0f),
                InteractionAnchor("${surfaceIdPrefix}_box_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
            ),
            responseType = InteractiveResponseType.ELASTIC_NUDGE,
            isSafeForAutonomousPlay = true
        )

    MinimalAdaptiveChatPill(
        text = messageText,
        onTextChange = onMessageChange,
        onSend = onSendMessage,
        placeholder = if (isInputBlocked) "3-message limit reached..." else placeholder,
        enabled = !isInputBlocked,
        canSend = messageText.isNotBlank() && !isInputBlocked,
        leadingActionIcon = Icons.Rounded.Add,
        leadingActionContentDescription = "Attachments & Chat Tools",
        expandableTools = toolsList,
        inlinePillAction = if (isSendViewOnce) {
            ChatPillAction(
                id = "dm_view_once_badge",
                icon = Icons.Rounded.LocalFireDepartment,
                label = "Disable View-Once",
                tint = Color(0xFFEF4444),
                selected = true,
                onClick = onToggleViewOnce
            )
        } else null,
        trailingIdleActions = listOf(
            ChatPillAction(
                id = "dm_voice",
                icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                label = if (isRecording) "Stop Recording" else "Voice Note",
                tint = if (isRecording) Color(0xFFEF4444) else null,
                selected = isRecording,
                onClick = onToggleVoiceRecording
            )
        ),
        contextBannerContent = if (editingMessageText != null || replyingToText != null) {
            {
                if (editingMessageText != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.BLUE) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        border = if (isAuroraPulse) auroraGlassBorder(0.75f, AuroraGlassTint.BLUE) else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(14.dp)
                                        .background(if (isAuroraPulse) AuroraPulseElectricBlue else Color(0xFF38BDF8), RoundedCornerShape(1.dp))
                                )
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Editing",
                                    tint = if (isAuroraPulse) AuroraPulseElectricBlue else Color(0xFF38BDF8),
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "Edit: $editingMessageText",
                                    fontSize = 11.sp,
                                    color = inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = onCancelEdit, modifier = Modifier.size(22.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cancel Edit",
                                    tint = inkSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
                if (replyingToText != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.VIOLET) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        border = if (isAuroraPulse) auroraGlassBorder(0.75f, AuroraGlassTint.VIOLET) else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(14.dp)
                                        .background(if (isAuroraPulse) AuroraPulseViolet else MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp))
                                )
                                Text(
                                    text = "Reply • $replyingToText",
                                    fontSize = 11.sp,
                                    color = inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = onCancelReply, modifier = Modifier.size(22.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Cancel Reply",
                                    tint = inkSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else null,
        dockSurfaceModifier = dockModifier,
        pillSurfaceModifier = pillPhysicsModifier,
        applyNavigationBarPadding = false,
        applyImePadding = true,
        modifier = modifier
    )
}

