package co.znxdnd.echotalk.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import co.znxdnd.echotalk.ai.*
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.GeminiModel
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.components.JumpToLatestButton
import co.znxdnd.echotalk.ui.components.LocalFloatingBottomBarClearance
import co.znxdnd.echotalk.ui.components.MinimalAdaptiveChatPill
import co.znxdnd.echotalk.ui.components.NavTab
import co.znxdnd.echotalk.ui.components.viewportFadeIn
import co.znxdnd.echotalk.ui.layout.rememberAdaptiveLayoutState
import kotlinx.coroutines.launch
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseElectricBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.ui.theme.echoScreenBackground

/**
 * Modern iOS-Style ChatScreen Composable with message list and sleek MinimalAdaptiveChatPill dock,
 * integrating with the existing Gemini EchoBot ViewModel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosChatScreen(
    modifier: Modifier = Modifier,
    viewModel: EchoBotViewModel = viewModel(),
    onNavigateToTab: (NavTab) -> Unit = {},
    onStartDMWithDraft: (userId: String, draft: String) -> Unit = { _, _ -> },
    onOpenSoundscapes: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onLaunchGame: (gameId: String) -> Unit = {},
    aiService: GeminiChatService? = null
) {
    val context = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedModel by viewModel.selectedModel.collectAsStateWithLifecycle()
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    val headerTextPrimary = if (isAuroraPulse) AuroraPulseInkPrimary else Color.White
    val headerTextSecondary = if (isAuroraPulse) AuroraPulseInkSecondary else Color.White.copy(alpha = 0.7f)
    val accentBlue = if (isAuroraPulse) AuroraPulseElectricBlue else Color(0xFF0A84FF)

    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val aiScope = rememberCoroutineScope()
    val adaptiveLayout = rememberAdaptiveLayoutState()
    val repository = remember { EchoTalkRepository.getInstance() }

    LaunchedEffect(Unit) {
        repository.scrollToTopEvents.collect { tabId ->
            if (tabId == NavTab.AI.id && messages.isNotEmpty()) {
                listState.animateScrollToItem(0)
            }
        }
    }

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }

    // Auto-scroll only when near bottom or user just sent a prompt
    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) {
            val latest = messages.last()
            if (isNearBottom || latest.role == "user") {
                listState.animateScrollToItem(messages.size - 1)
            }
        }
    }

    val isGenerating = uiState is EchoBotUiState.Loading || uiState is EchoBotUiState.Streaming

    val floatingBottomClearance = LocalFloatingBottomBarClearance.current
    val imeBottomInset = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .echoScreenBackground(fallback = Color(0xFF000000))
    ) {
        // Slim borderless Top Navigation Bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .registerPhysicsSurface(
                    surfaceId = "ai_header_bar_surface",
                    material = SurfaceMaterial.WALKABLE_BAR,
                    shape = SurfaceShape.RECTANGLE
                )
                .registerInteractiveElement(
                    elementId = "ai_header_bar_surface",
                    isInteractive = true,
                    isGrabbable = true,
                    isSittable = true,
                    anchors = listOf(
                        InteractionAnchor("ai_header_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                        InteractionAnchor("ai_header_hang", AnchorRole.HANG_EDGE, 0.2f, 1f),
                        InteractionAnchor("ai_header_peek", AnchorRole.PEEK_CORNER, 0.88f, 1f)
                    ),
                    responseType = InteractiveResponseType.PEEK_EDGE,
                    isSafeForAutonomousPlay = true
                )
                .background(
                    if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.CYAN)
                    else Color(0xE6121214)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(modifier = Modifier.size(30.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            if (isAuroraPulse) listOf(AuroraPulseRoyalBlue, AuroraPulseViolet)
                                            else listOf(Color(0xFF007AFF), Color(0xFF5856D6))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = "\uD83E\uDD16", fontSize = 15.sp)
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .align(Alignment.BottomEnd)
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759))
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "EchoBot",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = headerTextPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0x2600A37E))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "AI Wingman",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isAuroraPulse) Color(0xFF007A60) else Color(0xFF34C759)
                                )
                            }
                        }
                    }

                    if (messages.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearConversation() }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Clear Chat",
                                tint = headerTextSecondary
                            )
                        }
                    }
                }

                // Segmented Model Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.BLUE)
                            else Color(0xFF1C1C1E)
                        )
                        .padding(2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GeminiModel.entries.forEach { gm ->
                        val isSelected = selectedModel == gm
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    when {
                                        isSelected && isAuroraPulse -> Color.White.copy(alpha = 0.85f)
                                        isSelected -> Color(0xFF2C2C2E)
                                        else -> Color.Transparent
                                    }
                                )
                                .clickable { viewModel.setModel(gm) }
                                .padding(vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (gm) {
                                    GeminiModel.FLASH -> "3.8 Flash"
                                    GeminiModel.ARGON -> "4 Argon"
                                    GeminiModel.FLASH_LITE -> "3.5 Lite"
                                },
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) accentBlue else headerTextSecondary
                            )
                        }
                    }
                }
            }
        }

        // Quick Task Prompt Carousel
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (isAuroraPulse) Color.Transparent else Color(0xFF0B0B0D)
        ) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(EchoQuickTask.entries) { task ->
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(enabled = !isGenerating) {
                                viewModel.runQuickTask(task)
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.VIOLET) else Color(0xFF1C1C1E),
                        border = if (isAuroraPulse) auroraGlassBorder(0.85f, AuroraGlassTint.CYAN) else BorderStroke(1.dp, Color(0x1AFFFFFF))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(text = task.icon, fontSize = 13.sp)
                            Text(
                                text = task.title,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = headerTextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Scrollable Messages List
        Box(modifier = Modifier.weight(1f)) {
            if (messages.isEmpty()) {
                // Starter Welcome View
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    if (isAuroraPulse) listOf(AuroraPulseRoyalBlue, AuroraPulseViolet)
                                    else listOf(Color(0xFF007AFF), Color(0xFF5856D6))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = "\uD83E\uDD1D", fontSize = 32.sp)
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "Talk to EchoBot",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isAuroraPulse) Color.White else headerTextPrimary
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Your genuine best friend & texting wingman. Need help texting a friend, checking your tone, or finding active voice rooms? I've got you.",
                        fontSize = 13.sp,
                        color = if (isAuroraPulse) Color.White.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.7f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 18.sp
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    // Starter Cards
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EchoQuickTask.entries.take(3).forEachIndexed { index, task ->
                            val tint = when (index % 3) {
                                0 -> AuroraGlassTint.CYAN
                                1 -> AuroraGlassTint.BLUE
                                else -> AuroraGlassTint.VIOLET
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { viewModel.runQuickTask(task) },
                                shape = RoundedCornerShape(14.dp),
                                color = echoAdaptiveSurfaceColor(tint, Color(0xFF1C1C1E)),
                                border = if (isAuroraPulse) auroraGlassBorder(0.9f, tint) else BorderStroke(1.dp, Color(0x14FFFFFF))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(text = task.icon, fontSize = 20.sp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = task.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = headerTextPrimary)
                                        Text(text = task.description, fontSize = 11.sp, color = headerTextSecondary)
                                    }
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = accentBlue, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        val isUser = msg.role == "user"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .viewportFadeIn(key = msg.id, slideOffsetDp = 12f),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                        ) {
                            // Timestamp / Sender label
                            Text(
                                text = if (isUser) "Delivered • ${msg.timestamp}" else "EchoBot • ${msg.timestamp}",
                                fontSize = 10.sp,
                                color = if (isAuroraPulse) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.5f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )

                            val bubbleShape = RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 18.dp,
                                bottomStart = if (isUser) 18.dp else 4.dp,
                                bottomEnd = if (isUser) 4.dp else 18.dp
                            )

                            // Message Bubble
                            Surface(
                                shape = bubbleShape,
                                color = when {
                                    isUser && isAuroraPulse -> Color.Transparent
                                    isUser -> Color(0xFF007AFF)
                                    isAuroraPulse -> auroraGlassColor(AuroraGlassTint.DIALOG)
                                    else -> Color(0xFF26252A)
                                },
                                border = if (!isUser && isAuroraPulse) auroraGlassBorder(0.85f, AuroraGlassTint.CYAN) else null,
                                modifier = Modifier
                                    .widthIn(max = adaptiveLayout.maxBubbleWidth)
                                    .then(
                                        if (isUser && isAuroraPulse) {
                                            Modifier.background(
                                                brush = Brush.linearGradient(listOf(AuroraPulseRoyalBlue, AuroraPulseViolet)),
                                                shape = bubbleShape
                                            )
                                        } else Modifier
                                    )
                                    .registerPhysicsSurface(
                                        surfaceId = "ai_text_bubble_${msg.id}",
                                        material = SurfaceMaterial.INTERACTIVE_CARD,
                                        shape = SurfaceShape.RECTANGLE
                                    )
                                    .registerInteractiveElement(
                                        elementId = "ai_text_bubble_${msg.id}",
                                        isInteractive = true,
                                        isGrabbable = true,
                                        isPullable = true,
                                        isSittable = true,
                                        anchors = listOf(
                                            InteractionAnchor("ai_bubble_${msg.id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                            InteractionAnchor("ai_bubble_${msg.id}_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                                            InteractionAnchor("ai_bubble_${msg.id}_peek", AnchorRole.PEEK_CORNER, 0.88f, 0f)
                                        ),
                                        responseType = InteractiveResponseType.ELASTIC_NUDGE,
                                        isSafeForAutonomousPlay = true
                                    )
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    Text(
                                        text = msg.text,
                                        fontSize = 14.sp,
                                        color = if (isUser || !isAuroraPulse) Color.White else AuroraPulseInkPrimary,
                                        lineHeight = 20.sp
                                    )

                                    if (msg.isStreaming) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(2.dp),
                                            color = accentBlue,
                                            trackColor = if (isAuroraPulse && !isUser) AuroraPulseInkPrimary.copy(alpha = 0.15f) else Color(0x33FFFFFF)
                                        )
                                    }
                                }
                            }

                            // Interactive Action Cards attached to bot response
                            if (!isUser && msg.actions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier.widthIn(max = adaptiveLayout.maxBubbleWidth),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    msg.actions.forEach { action ->
                                        IosActionCard(
                                            action = action,
                                            onNavigateToTab = onNavigateToTab,
                                            onStartDMWithDraft = onStartDMWithDraft,
                                            onOpenSoundscapes = onOpenSoundscapes,
                                            onOpenVault = onOpenVault,
                                            onLaunchGame = onLaunchGame,
                                            onCopyText = { textToCopy ->
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                val clip = ClipData.newPlainText("EchoBot Draft", textToCopy)
                                                clipboard.setPrimaryClip(clip)
                                                Toast.makeText(context, "Copied draft to clipboard!", Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                JumpToLatestButton(
                    visible = !isNearBottom && messages.isNotEmpty(),
                    unreadCount = 0,
                    onClick = {
                        aiScope.launch {
                            if (messages.isNotEmpty()) {
                                listState.animateScrollToItem(messages.lastIndex)
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 10.dp)
                )
            }
        }

        // Slim Single-Line Error Strip if state is Error
        if (uiState is EchoBotUiState.Error) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.PINK) else Color(0x33FF453A))
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(13.dp))
                Text(
                    text = (uiState as EchoBotUiState.Error).message,
                    fontSize = 11.sp,
                    color = if (isAuroraPulse) Color(0xFF991B1B) else Color(0xFFFF453A),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (adaptiveLayout.isTabletop && adaptiveLayout.hinge.hasHinge) {
            Spacer(modifier = Modifier.height(adaptiveLayout.hinge.hingeThicknessDp.coerceAtLeast(12.dp)))
        }

        // Minimal Adaptive Chat Pill Dock positioned cleanly above floating BottomNavBar
        val aiDockModifier = Modifier
            .registerPhysicsSurface(
                surfaceId = "ai_input_dock_surface",
                material = SurfaceMaterial.WALKABLE_BAR,
                shape = SurfaceShape.RECTANGLE
            )
            .registerInteractiveElement(
                elementId = "ai_input_dock_surface",
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isSittable = true,
                anchors = listOf(
                    InteractionAnchor("ai_dock_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                    InteractionAnchor("ai_dock_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                    InteractionAnchor("ai_dock_pull", AnchorRole.PULL_HANDLE, 0.85f, 0f)
                ),
                responseType = InteractiveResponseType.ELASTIC_NUDGE,
                isSafeForAutonomousPlay = true
            )

        val aiPillPhysicsModifier = Modifier
            .registerPhysicsSurface(
                surfaceId = "ai_text_box_surface",
                material = SurfaceMaterial.INTERACTIVE_CARD,
                shape = SurfaceShape.ROUNDED_BAR
            )
            .registerInteractiveElement(
                elementId = "ai_text_box_surface",
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isSittable = true,
                anchors = listOf(
                    InteractionAnchor("ai_box_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                    InteractionAnchor("ai_box_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                    InteractionAnchor("ai_box_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                ),
                responseType = InteractiveResponseType.ELASTIC_NUDGE,
                isSafeForAutonomousPlay = true
            )

        val canSend = inputText.isNotBlank() && !isGenerating
        MinimalAdaptiveChatPill(
            text = inputText,
            onTextChange = { inputText = it },
            onSend = {
                if (canSend) {
                    viewModel.sendMessage(inputText)
                    inputText = ""
                }
            },
            placeholder = "Message EchoBot...",
            enabled = !isGenerating,
            canSend = canSend,
            alwaysShowSendButton = true,
            leadingActionIcon = Icons.Rounded.Add,
            leadingActionContentDescription = "Quick wingman tip",
            onLeadingActionClick = {
                co.znxdnd.echotalk.utils.EchoHapticManager.getInstance(context).performMessageSent(view)
                viewModel.sendMessage("Hey EchoBot, give me a quick text wingman tip!")
            },
            dockSurfaceModifier = aiDockModifier,
            pillSurfaceModifier = aiPillPhysicsModifier,
            applyNavigationBarPadding = false,
            applyImePadding = false,
            bottomExtraPadding = maxOf(floatingBottomClearance, imeBottomInset)
        )
    }
}

/**
 * Backward compatibility wrapper for GeminiChatScreen invoking IosChatScreen
 */
@Composable
fun GeminiChatScreen(
    modifier: Modifier = Modifier,
    viewModel: EchoBotViewModel = viewModel(),
    onNavigateToTab: (NavTab) -> Unit = {},
    onStartDMWithDraft: (userId: String, draft: String) -> Unit = { _, _ -> },
    onOpenSoundscapes: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onLaunchGame: (gameId: String) -> Unit = {},
    aiService: GeminiChatService? = null
) {
    IosChatScreen(
        modifier = modifier,
        viewModel = viewModel,
        onNavigateToTab = onNavigateToTab,
        onStartDMWithDraft = onStartDMWithDraft,
        onOpenSoundscapes = onOpenSoundscapes,
        onOpenVault = onOpenVault,
        onLaunchGame = onLaunchGame,
        aiService = aiService
    )
}

@Composable
private fun IosActionCard(
    action: EchoAction,
    onNavigateToTab: (NavTab) -> Unit,
    onStartDMWithDraft: (userId: String, draft: String) -> Unit,
    onOpenSoundscapes: () -> Unit,
    onOpenVault: () -> Unit,
    onLaunchGame: (gameId: String) -> Unit,
    onCopyText: (String) -> Unit
) {
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val titleColor = if (isAuroraPulse) AuroraPulseInkPrimary else Color.White
    val subtitleColor = if (isAuroraPulse) AuroraPulseInkSecondary else Color.White.copy(alpha = 0.7f)
    val accent = if (isAuroraPulse) AuroraPulseElectricBlue else Color(0xFF007AFF)

    when (action) {
        is EchoAction.CopyText -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onCopyText(action.text) },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.BLUE) else Color(0x33007AFF),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.BLUE) else BorderStroke(1.dp, Color(0x4D007AFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = accent, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Copy Suggested Message", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor)
                        Text("\"${action.preview}\"", fontSize = 10.sp, color = subtitleColor, maxLines = 1)
                    }
                    Text("1-Tap Copy", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
        }

        is EchoAction.DmUser -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onStartDMWithDraft(action.userId, action.draftText) },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.CYAN) else Color(0x3334C759),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.CYAN) else BorderStroke(1.dp, Color(0x4D34C759))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Send, contentDescription = "Send", tint = Color(0xFF009E7A), modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Send Message to ${action.userName}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor)
                        Text(if (action.draftText.length > 35) action.draftText.take(32) + "..." else action.draftText, fontSize = 10.sp, color = subtitleColor)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = Color(0xFF009E7A), modifier = Modifier.size(14.dp))
                }
            }
        }

        is EchoAction.Navigate -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onNavigateToTab(action.tab) },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.VIOLET) else Color(0x26FFFFFF),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.VIOLET) else BorderStroke(1.dp, Color(0x1AFFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(action.tab.icon, contentDescription = action.title, tint = accent, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(action.title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor)
                        Text(action.subtitle, fontSize = 10.sp, color = subtitleColor)
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                }
            }
        }

        is EchoAction.OpenSoundscape -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenSoundscapes() },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.CYAN) else Color(0x26FFFFFF),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.CYAN) else BorderStroke(1.dp, Color(0x1AFFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Headphones, contentDescription = "Soundscape", tint = accent, modifier = Modifier.size(16.dp))
                    Text(action.title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor, modifier = Modifier.weight(1f))
                    Text("Play", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
        }

        is EchoAction.OpenVault -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenVault() },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.PINK) else Color(0x26FFFFFF),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.PINK) else BorderStroke(1.dp, Color(0x1AFFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "Vault", tint = accent, modifier = Modifier.size(16.dp))
                    Text(action.title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor, modifier = Modifier.weight(1f))
                    Text("Open", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = accent)
                }
            }
        }

        is EchoAction.LaunchArcadeGame -> {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onLaunchGame(action.gameId) },
                shape = RoundedCornerShape(12.dp),
                color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.VIOLET) else Color(0x26FFFFFF),
                border = if (isAuroraPulse) auroraGlassBorder(0.9f, AuroraGlassTint.VIOLET) else BorderStroke(1.dp, Color(0x1AFFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.SportsEsports, contentDescription = "Arcade", tint = accent, modifier = Modifier.size(16.dp))
                    Text("Play ${action.gameName} in Arcade", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = titleColor, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}
