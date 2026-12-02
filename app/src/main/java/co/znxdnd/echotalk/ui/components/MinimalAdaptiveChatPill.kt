package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseCyan
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassBrush
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.utils.EchoHapticManager

/**
 * Lightweight action descriptor for MinimalAdaptiveChatPill expandable tools and trailing slots.
 */
data class ChatPillAction(
    val id: String,
    val icon: ImageVector,
    val label: String,
    val tint: Color? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val testTag: String? = null,
    val onClick: () -> Unit
)

/**
 * MinimalAdaptiveChatPill:
 * Slim, floating, pill-shaped adaptive chat composer designed across all EchoTalks chat surfaces
 * (DMs, Rooms, iOS Chats, EchoBot AI).
 *
 * - Collapsed by default into a compact floating capsule with refined stroke icons and short placeholder.
 * - Expands smoothly with spring physics when focused or typing multiline messages.
 * - Houses secondary actions in an expandable glass tools pill tray to prevent visual clutter.
 * - Adapts automatically to Aurora Pulse and every active EchoTalks theme.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MinimalAdaptiveChatPill(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    placeholder: String = "Message...",
    enabled: Boolean = true,
    canSend: Boolean = text.isNotBlank(),
    alwaysShowSendButton: Boolean = false,
    leadingActionIcon: ImageVector = Icons.Rounded.Add,
    leadingActionContentDescription: String = "More actions",
    leadingActionActive: Boolean = false,
    onLeadingActionClick: (() -> Unit)? = null,
    expandableTools: List<ChatPillAction> = emptyList(),
    expandedToolsVisible: Boolean? = null,
    onExpandedToolsChange: ((Boolean) -> Unit)? = null,
    inlinePillAction: ChatPillAction? = null,
    trailingIdleActions: List<ChatPillAction> = emptyList(),
    persistentTrailingAction: ChatPillAction? = null,
    contextBannerContent: (@Composable ColumnScope.() -> Unit)? = null,
    extraOverlayContent: (@Composable ColumnScope.() -> Unit)? = null,
    inputTestTag: String? = null,
    sendTestTag: String? = null,
    toolsToggleTestTag: String? = null,
    toolsTrayTestTag: String? = null,
    dockSurfaceModifier: Modifier = Modifier,
    pillSurfaceModifier: Modifier = Modifier,
    applyNavigationBarPadding: Boolean = true,
    applyImePadding: Boolean = false,
    bottomExtraPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val coroutineScope = rememberCoroutineScope()

    var isFocused by remember { mutableStateOf(false) }
    var internalToolsOpen by remember { mutableStateOf(false) }
    val isToolsOpen = expandedToolsVisible ?: internalToolsOpen

    fun setToolsOpen(open: Boolean) {
        if (onExpandedToolsChange != null) {
            onExpandedToolsChange(open)
        } else {
            internalToolsOpen = open
        }
    }

    val isComposerExpanded = isFocused || text.isNotEmpty() || leadingActionActive || isToolsOpen

    val toggleRotation by animateFloatAsState(
        targetValue = if (isToolsOpen || leadingActionActive) 45f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pillToolsRotate"
    )

    val pillShape = RoundedCornerShape(26.dp)
    val inkPrimary = if (isAuroraPulse) AuroraPulseInkPrimary else MaterialTheme.colorScheme.onSurface
    val inkSecondary = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant
    val accentColor = if (isAuroraPulse) AuroraPulseElectricBlue else MaterialTheme.colorScheme.primary

    val pillBorderColor by animateColorAsState(
        targetValue = when {
            isAuroraPulse && isFocused -> AuroraPulseCyan.copy(alpha = 0.85f)
            isAuroraPulse -> Color.White.copy(alpha = 0.72f)
            isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillBorderColor"
    )

    val pillBgColor by animateColorAsState(
        targetValue = when {
            isAuroraPulse -> auroraGlassColor(if (isFocused) AuroraGlassTint.BLUE else AuroraGlassTint.CYAN)
            isFocused -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.74f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillBgColor"
    )

    val sendButtonBg by animateColorAsState(
        targetValue = when {
            canSend && isAuroraPulse -> AuroraPulseRoyalBlue
            canSend -> MaterialTheme.colorScheme.primary
            isAuroraPulse -> Color.White.copy(alpha = 0.48f)
            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pillSendBg"
    )

    val rootContainerModifier = modifier
        .fillMaxWidth()
        .then(if (applyNavigationBarPadding) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier)
        .then(if (applyImePadding) Modifier.imePadding() else Modifier)
        .then(dockSurfaceModifier)

    Box(
        modifier = rootContainerModifier,
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .bringIntoViewRequester(bringIntoViewRequester)
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp + bottomExtraPadding)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Optional extra overlay (e.g., pending photo preview card, live voice meter)
            if (extraOverlayContent != null) {
                extraOverlayContent()
            }

            // Optional slim context banner (e.g., reply preview, edit strip, view-once badge)
            if (contextBannerContent != null) {
                contextBannerContent()
            }

            // Expandable floating tools tray (secondary actions tucked cleanly above the pill)
            AnimatedVisibility(
                visible = isToolsOpen && expandableTools.isNotEmpty(),
                enter = expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
                exit = shrinkVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) + fadeOut()
            ) {
                val trayModifier = Modifier
                    .fillMaxWidth()
                    .then(if (toolsTrayTestTag != null) Modifier.testTag(toolsTrayTestTag) else Modifier)
                Surface(
                    modifier = trayModifier,
                    shape = RoundedCornerShape(22.dp),
                    color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.DIALOG) else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.CYAN) else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    shadowElevation = if (isAuroraPulse) 6.dp else 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        expandableTools.forEach { tool ->
                            val itemTint = tool.tint ?: accentColor
                            val tileModifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .then(if (tool.testTag != null) Modifier.testTag(tool.testTag) else Modifier)
                                .clickable(enabled = tool.enabled) {
                                    haptic.performPixelClick(view)
                                    setToolsOpen(false)
                                    tool.onClick()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = tileModifier
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (tool.selected) itemTint.copy(alpha = 0.24f)
                                            else itemTint.copy(alpha = if (isAuroraPulse) 0.14f else 0.15f)
                                        )
                                        .then(
                                            if (tool.selected) Modifier.border(1.dp, itemTint.copy(alpha = 0.7f), CircleShape)
                                            else Modifier
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = tool.icon,
                                        contentDescription = tool.label,
                                        tint = itemTint,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = tool.label,
                                    fontSize = 10.5.sp,
                                    fontWeight = if (tool.selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (tool.selected) itemTint else inkPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Main Compact Floating Pill Bar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(pillSurfaceModifier),
                shape = pillShape,
                color = if (isAuroraPulse) Color.Transparent else pillBgColor,
                border = BorderStroke(0.85.dp, pillBorderColor),
                shadowElevation = if (isAuroraPulse) 4.dp else 2.dp
            ) {
                val pillInnerBgModifier = if (isAuroraPulse) {
                    Modifier.background(
                        brush = auroraGlassBrush(if (isFocused) AuroraGlassTint.BLUE else AuroraGlassTint.CYAN),
                        shape = pillShape
                    )
                } else {
                    Modifier
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(pillInnerBgModifier)
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = if (isComposerExpanded && text.contains('\n')) Alignment.Bottom else Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // 1. Minimal Leading Action / Expandable Tools Toggle
                    if (expandableTools.isNotEmpty() || onLeadingActionClick != null) {
                        val hasCustomActionOnly = expandableTools.isEmpty() && onLeadingActionClick != null
                        val toggleModifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .then(if (toolsToggleTestTag != null) Modifier.testTag(toolsToggleTestTag) else Modifier)
                            .clickable(
                                enabled = enabled,
                                role = Role.Button
                            ) {
                                haptic.performPixelClick(view)
                                if (hasCustomActionOnly) {
                                    onLeadingActionClick?.invoke()
                                } else {
                                    setToolsOpen(!isToolsOpen)
                                }
                            }
                            .semantics {
                                contentDescription = leadingActionContentDescription
                            }

                        Box(
                            modifier = toggleModifier,
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isToolsOpen || leadingActionActive -> accentColor.copy(alpha = 0.16f)
                                            isAuroraPulse -> Color.White.copy(alpha = 0.45f)
                                            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = leadingActionIcon,
                                    contentDescription = null,
                                    tint = if (isToolsOpen || leadingActionActive) accentColor else inkSecondary,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .then(
                                            if (!hasCustomActionOnly) Modifier.rotate(toggleRotation)
                                            else Modifier
                                        )
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.size(8.dp))
                    }

                    // 2. Slim Adaptive Text Field (single line collapsed -> grows smoothly up to 5 lines)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = if (isComposerExpanded) 6.dp else 5.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                text = placeholder,
                                fontSize = 14.sp,
                                color = inkSecondary.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val fieldModifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                isFocused = focusState.isFocused
                                if (focusState.isFocused) {
                                    coroutineScope.launch {
                                        bringIntoViewRequester.bringIntoView()
                                    }
                                }
                            }
                            .then(if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier)

                        BasicTextField(
                            value = text,
                            onValueChange = onTextChange,
                            enabled = enabled,
                            textStyle = TextStyle(
                                color = inkPrimary,
                                fontSize = 14.sp,
                                lineHeight = 19.sp
                            ),
                            cursorBrush = SolidColor(accentColor),
                            maxLines = if (isComposerExpanded) 5 else 2,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Default
                            ),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (canSend && enabled) onSend()
                                }
                            ),
                            modifier = fieldModifier
                        )
                    }

                    // 3. Optional subtle inline indicator/toggle (e.g., View-Once flame)
                    if (inlinePillAction != null) {
                        val inlineTint = inlinePillAction.tint ?: if (inlinePillAction.selected) accentColor else inkSecondary.copy(alpha = 0.65f)
                        val inlineMod = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .then(if (inlinePillAction.testTag != null) Modifier.testTag(inlinePillAction.testTag) else Modifier)
                            .clickable(enabled = inlinePillAction.enabled, role = Role.Button) {
                                haptic.performPixelClick(view)
                                inlinePillAction.onClick()
                            }
                            .semantics { contentDescription = inlinePillAction.label }

                        Box(
                            modifier = inlineMod,
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = inlinePillAction.icon,
                                contentDescription = null,
                                tint = inlineTint,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // 4. Optional persistent trailing action (e.g., iOS Voice Mic hidden cleanly when typing)
                    if (persistentTrailingAction != null && !canSend) {
                        PillIconActionSlot(action = persistentTrailingAction, defaultTint = inkSecondary, haptic = haptic)
                    }

                    // 5. Trailing Morph: Send Pill vs Idle Actions
                    if (alwaysShowSendButton) {
                        val sendModifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .then(if (sendTestTag != null) Modifier.testTag(sendTestTag) else Modifier)
                            .clickable(enabled = canSend && enabled, role = Role.Button) {
                                haptic.performMessageSent(view)
                                onSend()
                            }
                            .semantics { contentDescription = "Send message" }

                        Box(
                            modifier = sendModifier,
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (canSend && isAuroraPulse) {
                                            Modifier.background(
                                                Brush.linearGradient(
                                                    listOf(AuroraPulseRoyalBlue, AuroraPulseViolet)
                                                )
                                            )
                                        } else {
                                            Modifier.background(sendButtonBg)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = null,
                                    tint = if (canSend) Color.White else inkSecondary.copy(alpha = 0.45f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        AnimatedContent(
                            targetState = canSend,
                            transitionSpec = {
                                (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + scaleIn(initialScale = 0.85f)) togetherWith
                                    (fadeOut() + scaleOut(targetScale = 0.85f))
                            },
                            label = "pillSendMorph"
                        ) { showSend ->
                            if (showSend) {
                                val sendModifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .then(if (sendTestTag != null) Modifier.testTag(sendTestTag) else Modifier)
                                    .clickable(enabled = enabled, role = Role.Button) {
                                        haptic.performMessageSent(view)
                                        onSend()
                                    }
                                    .semantics { contentDescription = "Send message" }

                                Box(
                                    modifier = sendModifier,
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .then(
                                                if (isAuroraPulse) {
                                                    Modifier.background(
                                                        Brush.linearGradient(
                                                            listOf(AuroraPulseRoyalBlue, AuroraPulseViolet)
                                                        )
                                                    )
                                                } else {
                                                    Modifier.background(MaterialTheme.colorScheme.primary)
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    trailingIdleActions.forEach { action ->
                                        PillIconActionSlot(
                                            action = action,
                                            defaultTint = inkSecondary,
                                            haptic = haptic
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillIconActionSlot(
    action: ChatPillAction,
    defaultTint: Color,
    haptic: EchoHapticManager
) {
    val view = LocalView.current
    val resolvedTint = action.tint ?: if (action.selected) MaterialTheme.colorScheme.primary else defaultTint
    val mod = Modifier
        .size(40.dp)
        .clip(CircleShape)
        .then(if (action.testTag != null) Modifier.testTag(action.testTag) else Modifier)
        .clickable(enabled = action.enabled, role = Role.Button) {
            haptic.performPixelClick(view)
            action.onClick()
        }
        .semantics { contentDescription = action.label }

    Box(
        modifier = mod,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    if (action.selected) resolvedTint.copy(alpha = 0.22f)
                    else Color.Transparent
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
