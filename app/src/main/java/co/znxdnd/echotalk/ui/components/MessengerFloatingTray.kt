package co.znxdnd.echotalk.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.SoundEffectConstants
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.PoliteSoundSynthesizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * MessengerFloatingTray: iOS-Style Frosted Long-Press Popup Window with Facebook Messenger Emoji Bar.
 *
 * Features:
 * 1. 100% Facebook Messenger Style Emoji Tray: Staggered pop-in spring entrance, touch & hold growth scaling.
 * 2. iOS-Style Frosted Glass Action Window: Compact rounded card with SF-style colored icons and hairline dividers.
 * 3. Dynamic Color Feedback:
 *    - Pressing any standard action (Edit, Copy, Translate, Reply, Forward) illuminates the icon and row **GREEN** (#10B981)
 *      with Google Pixel confirmation haptics.
 *    - Pressing **Unsend** illuminates the icon and row **RED** (#EF4444) with Google Pixel deletion thud haptics.
 * 4. Actions: Unsend (user messages only), Edit (user text messages), Copy, Translate, Reply, Forward.
 * 5. Strict adherence: Never mentions "vaporize" or "vaporizing" anywhere.
 */
@Composable
fun MessengerFloatingTray(
    message: ChatMessage,
    isMe: Boolean = false,
    onReactionSelect: (String) -> Unit,
    onReply: () -> Unit,
    onForward: () -> Unit = {},
    onCopy: () -> Unit,
    onEdit: () -> Unit = {},
    onUnsend: () -> Unit = {},
    onDelete: () -> Unit = {},
    onTranslate: () -> Unit,
    onSaveMoment: (() -> Unit)? = null,
    onReport: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val coroutineScope = rememberCoroutineScope()
    val hapticManager = remember { EchoHapticManager.getInstance(context) }
    val emojis = listOf("❤️", "😆", "😮", "😢", "😡", "👍", "+")
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    // Entrance Spring: cubic-bezier(0.175, 0.885, 0.32, 1.275) over 220ms
    val cubicEasing = CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f)
    var isEntering by remember { mutableStateOf(false) }
    var isClosing by remember { mutableStateOf(false) }

    // Staggered emoji launch count: 0 -> 7
    var revealedEmojiCount by remember { mutableIntStateOf(0) }

    // Active pressed action key for interactive green/red color flash
    var activePressedActionId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isEntering = true
        PoliteSoundSynthesizer.playPopSound()
        // Sequential staggered emoji pop-up: stagger 0.03s (30ms)
        for (i in 1..emojis.size) {
            revealedEmojiCount = i
            hapticManager.performPixelTick(view)
            try { view.playSoundEffect(SoundEffectConstants.CLICK) } catch (_: Exception) {}
            delay(30)
        }
    }

    val trayScale by animateFloatAsState(
        targetValue = if (isClosing) 0.82f else if (isEntering) 1.0f else 0.88f,
        animationSpec = if (isClosing) tween(150) else tween(220, easing = cubicEasing),
        finishedListener = {
            if (isClosing) onDismiss()
        },
        label = "trayScale"
    )

    val trayAlpha by animateFloatAsState(
        targetValue = if (isClosing) 0f else if (isEntering) 1.0f else 0f,
        animationSpec = tween(if (isClosing) 150 else 200),
        label = "trayAlpha"
    )

    fun dismissWithAnimation() {
        if (!isClosing) {
            isClosing = true
        }
    }

    // Handles action click with green/red visual transition and exact Google Pixel haptics
    fun handleActionClick(actionId: String, onExecute: () -> Unit) {
        if (activePressedActionId != null || isClosing) return
        activePressedActionId = actionId

        if (actionId == "unsend" || actionId == "delete") {
            // Unsend / Delete -> Red visual flash + Pixel Thud
            hapticManager.performPixelThud(view)
        } else {
            // Standard action -> Green visual flash + Pixel Confirm
            hapticManager.performPixelConfirm(view)
        }

        coroutineScope.launch {
            delay(120) // 120ms smooth visual feedback
            onExecute()
            dismissWithAnimation()
        }
    }

    Dialog(
        onDismissRequest = { dismissWithAnimation() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { dismissWithAnimation() },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = trayScale
                        scaleY = trayScale
                        alpha = trayAlpha
                    }
                    .padding(horizontal = 28.dp)
                    .widthIn(max = 280.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { /* prevent dismiss */ },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Tier 1: Messenger-style Frosted Glass Emoji Reaction Bar (100% copy)
                Surface(
                    shape = RoundedCornerShape(32.dp),
                    color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.DIALOG) else Color(0xF20F172A),
                    border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
                    else BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    shadowElevation = if (isAuroraPulse) 10.dp else 18.dp,
                    tonalElevation = if (isAuroraPulse) 0.dp else 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        emojis.forEachIndexed { index, emoji ->
                            val isRevealed = revealedEmojiCount > index
                            val emojiScale by animateFloatAsState(
                                targetValue = if (isRevealed) 1.0f else 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "emojiScale_$emoji"
                            )

                            val interactionSource = remember { MutableInteractionSource() }
                            val isPressed by interactionSource.collectIsPressedAsState()
                            val pressScale by animateFloatAsState(
                                targetValue = if (isPressed) 1.35f else 1.0f,
                                animationSpec = spring(dampingRatio = 0.5f),
                                label = "pressScale_$emoji"
                            )

                            LaunchedEffect(isPressed) {
                                if (isPressed) {
                                    hapticManager.performPixelTick(view)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .graphicsLayer {
                                        scaleX = emojiScale * pressScale
                                        scaleY = emojiScale * pressScale
                                        alpha = if (isRevealed) 1f else 0f
                                    }
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = null
                                    ) {
                                        hapticManager.performMessengerEmojiSelect(view, emoji)
                                        try { view.playSoundEffect(SoundEffectConstants.CLICK) } catch (_: Exception) {}
                                        onReactionSelect(emoji)
                                        dismissWithAnimation()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = emoji,
                                    fontSize = 19.sp
                                )
                            }
                        }
                    }
                }

                // Tier 2: iOS-Style Frosted Glass Action Window Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.BLUE) else Color(0xEB162032), // Deep frosted midnight slate
                    border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE)
                    else BorderStroke(1.dp, Color(0x3D38BDF8)), // Subtle glowing border
                    shadowElevation = if (isAuroraPulse) 12.dp else 24.dp,
                    tonalElevation = if (isAuroraPulse) 0.dp else 10.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        val isTextEditable = isMe && message.mediaUrl.isNullOrBlank() && !message.isSticker && !message.isAudio

                        // 1. Edit (Only for user text messages)
                        if (isTextEditable) {
                            IosActionRowItem(
                                actionId = "edit",
                                label = "Edit",
                                icon = Icons.Default.Edit,
                                defaultIconColor = if (isAuroraPulse) Color(0xFF0284C7) else Color(0xFF38BDF8),
                                defaultContainerColor = Color(0x2638BDF8),
                                isActionPressed = activePressedActionId == "edit",
                                isAuroraPulse = isAuroraPulse,
                                onClick = {
                                    handleActionClick("edit", onEdit)
                                }
                            )
                            IosActionDivider(isAuroraPulse)
                        }

                        // 2. Reply
                        IosActionRowItem(
                            actionId = "reply",
                            label = "Reply",
                            icon = Icons.AutoMirrored.Filled.Reply,
                            defaultIconColor = Color(0xFF0EA5E9),
                            defaultContainerColor = Color(0x260EA5E9),
                            isActionPressed = activePressedActionId == "reply",
                            isAuroraPulse = isAuroraPulse,
                            onClick = {
                                handleActionClick("reply", onReply)
                            }
                        )
                        IosActionDivider(isAuroraPulse)

                        // 3. Copy
                        IosActionRowItem(
                            actionId = "copy",
                            label = "Copy Text",
                            icon = Icons.Default.ContentCopy,
                            defaultIconColor = if (isAuroraPulse) Color(0xFF4F46E5) else Color(0xFF818CF8),
                            defaultContainerColor = Color(0x26818CF8),
                            isActionPressed = activePressedActionId == "copy",
                            isAuroraPulse = isAuroraPulse,
                            onClick = {
                                handleActionClick("copy") {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("DM", message.text))
                                    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                                    onCopy()
                                }
                            }
                        )
                        IosActionDivider(isAuroraPulse)

                        // 4. Translate
                        IosActionRowItem(
                            actionId = "translate",
                            label = "Translate",
                            icon = Icons.Default.Translate,
                            defaultIconColor = if (isAuroraPulse) Color(0xFF047857) else Color(0xFF10B981),
                            defaultContainerColor = Color(0x2610B981),
                            isActionPressed = activePressedActionId == "translate",
                            isAuroraPulse = isAuroraPulse,
                            onClick = {
                                handleActionClick("translate", onTranslate)
                            }
                        )
                        IosActionDivider(isAuroraPulse)

                        // 5. Forward
                        IosActionRowItem(
                            actionId = "forward",
                            label = "Forward",
                            icon = Icons.AutoMirrored.Filled.ArrowForward,
                            defaultIconColor = if (isAuroraPulse) Color(0xFF7C3AED) else Color(0xFFA78BFA),
                            defaultContainerColor = Color(0x26A78BFA),
                            isActionPressed = activePressedActionId == "forward",
                            isAuroraPulse = isAuroraPulse,
                            onClick = {
                                handleActionClick("forward", onForward)
                            }
                        )

                        if (onSaveMoment != null) {
                            IosActionDivider(isAuroraPulse)
                            IosActionRowItem(
                                actionId = "save_moment",
                                label = "Save Moment",
                                icon = Icons.Default.Star,
                                defaultIconColor = if (isAuroraPulse) Color(0xFF0284C7) else Color(0xFF38BDF8),
                                defaultContainerColor = Color(0x2638BDF8),
                                isActionPressed = activePressedActionId == "save_moment",
                                isAuroraPulse = isAuroraPulse,
                                onClick = {
                                    handleActionClick("save_moment", onSaveMoment)
                                }
                            )
                        }

                        // 6. Unsend (Only for messages sent by the user) or Delete
                        if (isMe) {
                            IosActionDivider(isAuroraPulse)
                            IosActionRowItem(
                                actionId = "unsend",
                                label = "Unsend Message",
                                icon = Icons.Default.Undo,
                                defaultIconColor = if (isAuroraPulse) Color(0xFFDC2626) else Color(0xFFEF4444),
                                defaultContainerColor = Color(0x26EF4444),
                                isActionPressed = activePressedActionId == "unsend",
                                isUnsend = true,
                                isAuroraPulse = isAuroraPulse,
                                onClick = {
                                    handleActionClick("unsend", onUnsend)
                                }
                            )
                        } else {
                            if (onReport != null) {
                                IosActionDivider(isAuroraPulse)
                                IosActionRowItem(
                                    actionId = "report",
                                    label = "Report Message",
                                    icon = Icons.Default.Flag,
                                    defaultIconColor = if (isAuroraPulse) Color(0xFFD97706) else Color(0xFFFBBF24),
                                    defaultContainerColor = Color(0x26F59E0B),
                                    isActionPressed = activePressedActionId == "report",
                                    isAuroraPulse = isAuroraPulse,
                                    onClick = {
                                        handleActionClick("report", onReport)
                                    }
                                )
                            }
                            IosActionDivider(isAuroraPulse)
                            IosActionRowItem(
                                actionId = "delete",
                                label = "Delete for Me",
                                icon = Icons.Default.DeleteOutline,
                                defaultIconColor = if (isAuroraPulse) Color(0xFFBE123C) else Color(0xFFFB7185),
                                defaultContainerColor = Color(0x26FB7185),
                                isActionPressed = activePressedActionId == "delete",
                                isUnsend = true,
                                isAuroraPulse = isAuroraPulse,
                                onClick = {
                                    handleActionClick("delete", onDelete)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hairline iOS Divider between action rows.
 */
@Composable
private fun IosActionDivider(isAuroraPulse: Boolean = false) {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        thickness = 0.5.dp,
        color = if (isAuroraPulse) AuroraPulseInkPrimary.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.08f)
    )
}

/**
 * iOS-Style Action Row Item with SF-style colored icon and dynamic GREEN/RED state shift.
 */
@Composable
private fun IosActionRowItem(
    actionId: String,
    label: String,
    icon: ImageVector,
    defaultIconColor: Color,
    defaultContainerColor: Color,
    isActionPressed: Boolean,
    isUnsend: Boolean = false,
    isAuroraPulse: Boolean = false,
    onClick: () -> Unit
) {
    // Dynamic color shift:
    // If user presses any normal action -> shifts to GREEN (#10B981)
    // If user presses unsend / delete -> shifts to RED (#EF4444)
    val targetIconColor = when {
        isActionPressed && isUnsend -> Color.White
        isActionPressed -> Color.White
        else -> defaultIconColor
    }

    val targetContainerColor = when {
        isActionPressed && isUnsend -> Color(0xFFEF4444) // Solid Vibrant Red
        isActionPressed -> Color(0xFF10B981) // Solid Luminous Green
        else -> defaultContainerColor
    }

    val targetRowBg = when {
        isActionPressed && isUnsend -> Color(0x33EF4444)
        isActionPressed -> Color(0x3310B981)
        else -> Color.Transparent
    }

    val targetTextColor = when {
        isActionPressed && isUnsend -> if (isAuroraPulse) Color(0xFF991B1B) else Color(0xFFFCA5A5)
        isActionPressed -> if (isAuroraPulse) Color(0xFF065F46) else Color(0xFF86EFAC)
        isUnsend -> if (isAuroraPulse) Color(0xFFB91C1C) else Color(0xFFF87171)
        isAuroraPulse -> AuroraPulseInkPrimary
        else -> Color.White
    }

    val animatedIconColor by animateColorAsState(targetValue = targetIconColor, animationSpec = tween(120), label = "iconColor_$actionId")
    val animatedContainerColor by animateColorAsState(targetValue = targetContainerColor, animationSpec = tween(120), label = "containerColor_$actionId")
    val animatedRowBg by animateColorAsState(targetValue = targetRowBg, animationSpec = tween(120), label = "rowBg_$actionId")
    val animatedTextColor by animateColorAsState(targetValue = targetTextColor, animationSpec = tween(120), label = "textColor_$actionId")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        color = animatedRowBg
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = if (isActionPressed || isUnsend) FontWeight.SemiBold else FontWeight.Medium,
                color = animatedTextColor
            )

            // SF-style colored icon badge
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(animatedContainerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = animatedIconColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}
