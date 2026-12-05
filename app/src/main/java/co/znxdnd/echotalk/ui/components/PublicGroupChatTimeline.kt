package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.ui.motion.GestureSafetyPhysics
import co.znxdnd.echotalk.ui.motion.springOverscroll
import co.znxdnd.echotalk.utils.EchoHapticManager
import co.znxdnd.echotalk.utils.MessageTimelineUtils
import co.znxdnd.echotalk.utils.PoliteSoundSynthesizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

/**
 * Deterministically generates a subtle, tasteful sender identity color
 * to distinguish participants without loud or distracting bubbles.
 */
fun getSenderIdentityColor(senderName: String): Color {
    val palette = listOf(
        Color(0xFF38BDF8), // Sky Blue
        Color(0xFF34D399), // Mint Green
        Color(0xFFF472B6), // Soft Rose
        Color(0xFFA78BFA), // Lavender Purple
        Color(0xFFFBBF24), // Amber Gold
        Color(0xFF818CF8), // Indigo
        Color(0xFF2DD4BF), // Teal
        Color(0xFFFB923C)  // Peach
    )
    val hash = senderName.fold(0) { acc, c -> acc * 31 + c.code }
    return palette[hash.absoluteValue % palette.size]
}

/**
 * Dedicated Public Group Chat Message Component.
 * Visually distinct from private DMs:
 * - Left-aligned clean community timeline.
 * - Consecutively sent messages grouped together (single avatar & header).
 * - Subtle sender accents, neutral theme-aware surfaces.
 * - Full swipe-to-reply and long-press action menu support.
 * - Inline quotes referencing parent message with tap-to-scroll & flash highlight.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PublicGroupChatMessageItem(
    message: ChatMessage,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    isHighlighted: Boolean,
    allMessages: List<ChatMessage>,
    currentUserName: String,
    onReply: (ChatMessage) -> Unit,
    onReact: (ChatMessage, String) -> Unit,
    onDelete: (ChatMessage) -> Unit,
    onJumpToMessage: (String) -> Unit,
    onCopySuccess: () -> Unit = {},
    onRetryFailed: () -> Unit = {},
    onSaveMoment: ((ChatMessage) -> Unit)? = null,
    onReportMessage: ((ChatMessage) -> Unit)? = null,
    messageTextSizeSp: Float = 13.5f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()

    var showActionMenu by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val swipeOffsetAnim = remember(message.id) { Animatable(0f) }
    var rowWidthPx by remember { mutableFloatStateOf(0f) }
    val replyCommitPx = remember(density) { with(density) { 56.dp.toPx() } }
    val maxReplyPullPx = remember(density) { with(density) { 82.dp.toPx() } }
    val edgeGuardPx = remember(density) { with(density) { 24.dp.toPx() } }
    val isMe = message.sender == currentUserName
    val senderColor = remember(message.sender) { getSenderIdentityColor(message.sender) }
    val snapSpring = remember { spring<Float>(dampingRatio = 0.70f, stiffness = Spring.StiffnessMediumLow) }

    // Animated highlight flash when user jumps to this message
    val animatedHighlightAlpha by animateColorAsState(
        targetValue = if (isHighlighted) Color(0x44FBBF24) else Color.Transparent,
        animationSpec = tween(durationMillis = EchoAnimations.scaledDuration(350)),
        label = "highlightFlash"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width.toFloat() }
            .background(animatedHighlightAlpha)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Reply") {
                        onReply(message)
                        true
                    }
                )
            }
            .pointerInput(message.id, replyCommitPx, edgeGuardPx) {
                val slop = maxOf(viewConfiguration.touchSlop, with(density) { 12.dp.toPx() })
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (GestureSafetyPhysics.isWithinEdgeExclusionZone(down.position.x, rowWidthPx, edgeGuardPx)) {
                        return@awaitEachGesture
                    }
                    var totalDx = 0f
                    var totalDy = 0f
                    var locked = false
                    var crossedDetent = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.position - change.previousPosition
                        totalDx += delta.x
                        totalDy += delta.y
                        if (!locked) {
                            if (GestureSafetyPhysics.shouldCancelForVerticalScroll(totalDx, totalDy, slop)) {
                                break
                            }
                            if (totalDx > 0f && GestureSafetyPhysics.shouldLockHorizontalSwipe(totalDx, totalDy, slop)) {
                                locked = true
                                change.consume()
                                val initialOffset = totalDx.coerceIn(0f, maxReplyPullPx)
                                coroutineScope.launch { swipeOffsetAnim.snapTo(initialOffset) }
                            }
                        } else {
                            change.consume()
                            val next = (swipeOffsetAnim.value + delta.x).coerceIn(0f, maxReplyPullPx)
                            val crossedNow = next >= replyCommitPx
                            if (crossedNow && !crossedDetent) {
                                EchoHapticManager.getInstance(context).performPixelClick(view)
                            }
                            crossedDetent = crossedNow
                            coroutineScope.launch { swipeOffsetAnim.snapTo(next) }
                        }
                    }
                    if (locked) {
                        val committed = swipeOffsetAnim.value >= replyCommitPx
                        if (committed) {
                            PoliteSoundSynthesizer.playPopSound()
                            onReply(message)
                        }
                        coroutineScope.launch {
                            if (EchoAnimations.isMotionReduced()) swipeOffsetAnim.snapTo(0f)
                            else swipeOffsetAnim.animateTo(0f, animationSpec = snapSpring)
                        }
                    }
                }
            }
            .combinedClickable(
                onClick = { showActionMenu = !showActionMenu },
                onDoubleClick = {
                    onReact(message, "❤️")
                    EchoHapticManager.getInstance(context).performMessengerEmojiSelect(view, "❤️")
                },
                onLongClick = {
                    showActionMenu = true
                    EchoHapticManager.getInstance(context).performTelegramDmContextMenu(view)
                }
            )
            .padding(
                start = 12.dp,
                end = 12.dp,
                top = if (isFirstInGroup) 6.dp else 1.5.dp,
                bottom = if (isLastInGroup) 6.dp else 1.5.dp
            )
            .testTag("public_msg_${message.id}")
    ) {
        val currentSwipeOffset = swipeOffsetAnim.value
        // Swipe to reply indicator visible when dragging
        if (currentSwipeOffset > 4f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .graphicsLayer {
                        translationX = currentSwipeOffset * 0.4f
                        val scale = if (currentSwipeOffset >= replyCommitPx) 1.15f else 0.9f
                        scaleX = scale
                        scaleY = scale
                    }
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(senderColor.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Reply,
                    contentDescription = "Swipe Reply",
                    tint = senderColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = currentSwipeOffset },
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            // Group Avatar: Shown only for the first message in consecutive group
            if (isFirstInGroup) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(senderColor.copy(alpha = 0.2f))
                        .border(1.dp, senderColor.copy(alpha = 0.45f), CircleShape)
                        .testTag("public_avatar_${message.sender}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = message.sender.take(1).uppercase(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = senderColor
                    )
                }
            } else {
                // Spacer reserving avatar column width for aligned indentation
                Spacer(modifier = Modifier.size(34.dp))
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Main Message Content Block
            Column(modifier = Modifier.weight(1f)) {
                // Header (Sender Name + Role Badge + Timestamp) - only for first message in group
                if (isFirstInGroup) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 2.dp)
                    ) {
                        Text(
                            text = message.sender,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = senderColor,
                            maxLines = 1
                        )
                        if (isMe) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "YOU",
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = if (message.status == "sending") "Sending..." else message.timestamp,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                        )
                    }
                }

                // Quoted Parent Message Snippet (if this message is a reply)
                if (!message.replyToId.isNullOrBlank()) {
                    val parentMsg = remember(message.replyToId, allMessages) {
                        allMessages.find { it.id == message.replyToId }
                    }
                    val replyAuthor = message.replyToSender ?: parentMsg?.sender ?: "Someone"
                    val replyText = parentMsg?.text ?: message.replyToText ?: "[Original message unavailable]"
                    val quoteColor = remember(replyAuthor) { getSenderIdentityColor(replyAuthor) }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                message.replyToId?.let { targetId ->
                                    onJumpToMessage(targetId)
                                }
                            }
                            .testTag("quoted_reply_snippet_${message.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Vertical accent line
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(1.5.dp))
                                    .background(quoteColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = replyAuthor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = quoteColor,
                                    maxLines = 1
                                )
                                Text(
                                    text = replyText,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Message Body Surface (Neutral, theme-aware, restrained)
                Surface(
                    shape = RoundedCornerShape(
                        topStart = if (isFirstInGroup) 4.dp else 12.dp,
                        topEnd = 14.dp,
                        bottomStart = if (isLastInGroup) 14.dp else 4.dp,
                        bottomEnd = 14.dp
                    ),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .registerPhysicsSurface(
                            surfaceId = "room_text_bubble_${message.id}",
                            material = SurfaceMaterial.INTERACTIVE_CARD,
                            shape = SurfaceShape.RECTANGLE
                        )
                        .registerInteractiveElement(
                            elementId = "room_text_bubble_${message.id}",
                            isInteractive = true,
                            isGrabbable = true,
                            isPullable = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor("room_bubble_${message.id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                InteractionAnchor("room_bubble_${message.id}_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                                InteractionAnchor("room_bubble_${message.id}_peek", AnchorRole.PEEK_CORNER, 0.88f, 0f)
                            ),
                            responseType = InteractiveResponseType.ELASTIC_NUDGE,
                            isSafeForAutonomousPlay = true
                        )
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        if (message.safetyRemoved) {
                            Text(
                                text = "[Media removed by Safety Review]",
                                fontSize = messageTextSizeSp.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("room_safety_removed_text")
                            )
                        } else if ((message.isDoodle || !message.mediaUrl.isNullOrBlank()) && !message.mediaUrl.isNullOrBlank()) {
                            var recipientRevealedRoomMedia by remember(message.id) { mutableStateOf(false) }
                            val shouldBlurRoomMedia = message.safetyBlurred && !isMe && !recipientRevealedRoomMedia
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 180.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = if (message.mediaUrl.startsWith("/")) java.io.File(message.mediaUrl) else message.mediaUrl,
                                    contentDescription = message.text.ifBlank { "Shared room media" },
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = if (shouldBlurRoomMedia) {
                                        Modifier.fillMaxSize().blur(24.dp)
                                    } else {
                                        Modifier.fillMaxSize()
                                    }
                                )
                                if (shouldBlurRoomMedia) {
                                    Button(
                                        onClick = { recipientRevealedRoomMedia = true },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("room_safety_view_button")
                                    ) {
                                        Text("View")
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        if (message.isChallenge && message.challengeData != null) {
                            val challenge = message.challengeData
                            var acceptStatus by remember(message.id, challenge.status) { mutableStateOf(challenge.status) }
                            var acceptBusy by remember { mutableStateOf(false) }
                            var acceptError by remember { mutableStateOf<String?>(null) }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFBBF24)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("♟️", fontSize = 15.sp)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Open Chess Challenge • ${challenge.timeControlLabel}",
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Hosted by ${challenge.challenger} • First to accept plays",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (!acceptError.isNullOrBlank()) {
                                    Text(
                                        text = acceptError!!,
                                        fontSize = 10.5.sp,
                                        color = Color(0xFFEF4444)
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (acceptBusy) return@Button
                                        if (challenge.challengeId.isBlank()) {
                                            acceptError = "Online room challenge requires a live backend session."
                                            return@Button
                                        }
                                        acceptBusy = true
                                        acceptError = null
                                        coroutineScope.launch {
                                            val onlineRepo = co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                                            val res = onlineRepo.acceptOrDeclineChallenge(
                                                challengeId = challenge.challengeId,
                                                action = "accept"
                                            )
                                            acceptBusy = false
                                            res.onSuccess { (_, gameDto) ->
                                                acceptStatus = "accepted"
                                                onlineRepo.setPendingNavigation(
                                                    co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                                                        challengeId = challenge.challengeId,
                                                        gameId = gameDto?.id,
                                                        opponentName = challenge.challenger
                                                    )
                                                )
                                            }.onFailure { err ->
                                                acceptError = err.message ?: "Already accepted or expired"
                                            }
                                        }
                                    },
                                    enabled = !acceptBusy && acceptStatus == "pending" && !isMe,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = when {
                                            isMe -> "Waiting for opponent..."
                                            acceptBusy -> "Joining..."
                                            acceptStatus != "pending" -> "Match Started"
                                            else -> "Accept Open Challenge"
                                        },
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else if (message.isAudio) {
                            AudioWaveformBar(
                                duration = message.audioDuration ?: "0:05",
                                isSentByMe = false,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        } else {
                            Text(
                                text = message.text,
                                fontSize = messageTextSizeSp.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = (messageTextSizeSp + 5.5f).sp
                            )
                        }

                        // Subtle right-aligned timestamp for subsequent messages in a group
                        if (!isFirstInGroup) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Text(
                                    text = if (message.status == "sending") "Sending..." else message.timestamp,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                )
                            }
                        }
                    }
                }

                if (isMe && message.status == "failed") {
                    Spacer(modifier = Modifier.height(3.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRetryFailed() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Retry sending message",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "Failed • Tap to retry",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // Tasteful Compact Reaction Badges
                if (message.reactions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.testTag("reactions_row_${message.id}")
                    ) {
                        message.reactions.forEach { (emoji, count) ->
                            if (count > 0) {
                                val hasReacted = message.userReactions[emoji]?.contains(currentUserName) == true
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (hasReacted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                    border = if (hasReacted) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onReact(message, emoji) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(text = emoji, fontSize = 11.sp)
                                        Text(
                                            text = "$count",
                                            fontSize = 10.sp,
                                            fontWeight = if (hasReacted) FontWeight.Bold else FontWeight.Medium,
                                            color = if (hasReacted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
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

    // iOS-Style Long-Press Action Menu with Messenger Emoji Bar
    if (showActionMenu) {
        MessengerFloatingTray(
            message = message,
            isMe = isMe,
            onReactionSelect = { emoji ->
                onReact(message, emoji)
                showActionMenu = false
            },
            onReply = {
                showActionMenu = false
                onReply(message)
            },
            onCopy = {
                clipboardManager.setText(AnnotatedString(message.text))
                onCopySuccess()
                showActionMenu = false
            },
            onUnsend = {
                showActionMenu = false
                onDelete(message)
            },
            onDelete = {
                showActionMenu = false
                onDelete(message)
            },
            onTranslate = {
                showActionMenu = false
            },
            onSaveMoment = onSaveMoment?.let { saveCb ->
                { saveCb(message) }
            },
            onReport = if (!isMe && onReportMessage != null) {
                {
                    showActionMenu = false
                    onReportMessage(message)
                }
            } else null,
            onDismiss = {
                showActionMenu = false
            }
        )
    }
}

/**
 * Dedicated Public Room Message Composer.
 * Fixed at bottom with smooth input, emoji shortcut, reply preview banner, and send button.
 */
@Composable
fun PublicGroupChatComposer(
    text: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    replyingTo: ChatMessage?,
    onCancelReply: () -> Unit,
    isLocked: Boolean,
    onOpenDoodle: (() -> Unit)? = null,
    onTapQuoted: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val isAuroraPulse = co.znxdnd.echotalk.ui.theme.ThemeManager.colors.isAuroraPulse
    val swipeDismissOffsetAnim = remember(replyingTo?.id) { Animatable(0f) }
    val dismissThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }
    val maxBannerSwipePx = remember(density) { with(density) { 140.dp.toPx() } }

    val roomPhysicsModifier = Modifier
        .registerPhysicsSurface(
            surfaceId = "room_composer_box_surface",
            material = SurfaceMaterial.WALKABLE_BAR,
            shape = SurfaceShape.RECTANGLE
        )
        .registerInteractiveElement(
            elementId = "room_composer_box_surface",
            isInteractive = true,
            isGrabbable = true,
            isPullable = true,
            isSittable = true,
            anchors = listOf(
                InteractionAnchor("room_composer_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                InteractionAnchor("room_composer_hang", AnchorRole.HANG_EDGE, 0.15f, 0f),
                InteractionAnchor("room_composer_pull", AnchorRole.PULL_HANDLE, 0.85f, 0f)
            ),
            responseType = InteractiveResponseType.ELASTIC_NUDGE,
            isSafeForAutonomousPlay = true
        )

    MinimalAdaptiveChatPill(
        text = text,
        onTextChange = onTextChange,
        onSend = onSend,
        placeholder = if (isLocked) "Room is locked by administrator" else "Message room...",
        enabled = !isLocked,
        canSend = text.isNotBlank() && !isLocked,
        alwaysShowSendButton = true,
        leadingActionIcon = Icons.Default.Brush,
        leadingActionContentDescription = androidx.compose.ui.res.stringResource(R.string.room_doodle_open),
        onLeadingActionClick = onOpenDoodle,
        toolsToggleTestTag = if (onOpenDoodle != null) "public_room_doodle_btn" else null,
        inputTestTag = "public_room_input_field",
        sendTestTag = "public_room_send_btn",
        contextBannerContent = if (replyingTo != null) {
            {
                val authorColor = remember(replyingTo.sender) { getSenderIdentityColor(replyingTo.sender) }
                Surface(
                    color = if (isAuroraPulse) {
                        co.znxdnd.echotalk.ui.theme.auroraGlassColor(co.znxdnd.echotalk.ui.theme.AuroraGlassTint.VIOLET)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                    },
                    border = if (isAuroraPulse) co.znxdnd.echotalk.ui.theme.auroraGlassBorder(0.75f, co.znxdnd.echotalk.ui.theme.AuroraGlassTint.VIOLET) else null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val currentOffset = swipeDismissOffsetAnim.value
                            translationX = currentOffset
                            alpha = (1f - (abs(currentOffset) / (maxBannerSwipePx * 0.9f))).coerceIn(0.2f, 1f)
                        }
                        .pointerInput(replyingTo.id, dismissThresholdPx) {
                            val slop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var totalDx = 0f
                                var totalDy = 0f
                                var locked = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val delta = change.position - change.previousPosition
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (!locked) {
                                        if (GestureSafetyPhysics.shouldCancelForVerticalScroll(totalDx, totalDy, slop)) {
                                            break
                                        }
                                        if (GestureSafetyPhysics.shouldLockHorizontalSwipe(totalDx, totalDy, slop)) {
                                            locked = true
                                            change.consume()
                                            scope.launch {
                                                swipeDismissOffsetAnim.snapTo(totalDx.coerceIn(-maxBannerSwipePx, maxBannerSwipePx))
                                            }
                                        }
                                    } else {
                                        change.consume()
                                        val next = (swipeDismissOffsetAnim.value + delta.x).coerceIn(-maxBannerSwipePx, maxBannerSwipePx)
                                        scope.launch { swipeDismissOffsetAnim.snapTo(next) }
                                    }
                                }
                                if (locked) {
                                    if (abs(swipeDismissOffsetAnim.value) >= dismissThresholdPx) {
                                        EchoHapticManager.getInstance(context).performPixelClick(view)
                                        PoliteSoundSynthesizer.playPopSound()
                                        onCancelReply()
                                    }
                                    scope.launch {
                                        swipeDismissOffsetAnim.animateTo(
                                            0f,
                                            animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
                                        )
                                    }
                                }
                            }
                        }
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            onTapQuoted?.invoke(replyingTo.id)
                        }
                        .testTag("quoted_reply_preview_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(14.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(authorColor)
                            )
                            Text(
                                text = "${replyingTo.sender}: ",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = authorColor,
                                maxLines = 1
                            )
                            Text(
                                text = replyingTo.text,
                                fontSize = 11.sp,
                                color = if (isAuroraPulse) co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        IconButton(
                            onClick = onCancelReply,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cancel Reply",
                                modifier = Modifier.size(14.dp),
                                tint = if (isAuroraPulse) co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else null,
        dockSurfaceModifier = roomPhysicsModifier,
        applyNavigationBarPadding = false,
        applyImePadding = true,
        modifier = modifier
    )
}

/**
 * Tasteful subtle date separator for the public group chat timeline.
 */
@Composable
fun PublicRoomDateDivider(dateText: String, modifier: Modifier = Modifier) {
    val isAuroraPulse = co.znxdnd.echotalk.ui.theme.ThemeManager.colors.isAuroraPulse
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.5.dp)
                .background(
                    if (isAuroraPulse) Color.White.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor(
                tint = co.znxdnd.echotalk.ui.theme.AuroraGlassTint.BLUE,
                fallback = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ),
            border = if (isAuroraPulse) co.znxdnd.echotalk.ui.theme.auroraGlassBorder(0.75f, co.znxdnd.echotalk.ui.theme.AuroraGlassTint.BLUE) else null,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Text(
                text = dateText,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isAuroraPulse) co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(0.5.dp)
                .background(
                    if (isAuroraPulse) Color.White.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
        )
    }
}

/**
 * Complete Public Group Chat Timeline with Message List and Integrated Composer.
 * Visually distinct from private DMs, with consecutive message grouping, swipe-to-reply,
 * parent reference quotes, reactions, tap-to-scroll & flash highlight.
 */
@Composable
fun PublicGroupChatTimelineView(
    messages: List<ChatMessage>,
    currentUserName: String,
    messageText: String,
    onMessageTextChange: (String) -> Unit,
    onSendMessage: (replyTo: ChatMessage?) -> Unit,
    onReactMessage: (ChatMessage, String) -> Unit,
    onDeleteMessage: (ChatMessage) -> Unit,
    isLocked: Boolean,
    roomKey: String = "",
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onScrollPositionChanged: (Int, Int) -> Unit = { _, _ -> },
    lastReadMessageId: String? = null,
    onMarkRead: (String) -> Unit = {},
    onCopySuccess: () -> Unit = {},
    onRetryFailed: (ChatMessage) -> Unit = {},
    onOpenDoodle: (() -> Unit)? = null,
    onSaveMoment: ((ChatMessage) -> Unit)? = null,
    onReportMessage: ((ChatMessage) -> Unit)? = null,
    messageTextSizeSp: Float = 13.5f,
    modifier: Modifier = Modifier
) {
    val startIndex = remember(roomKey) {
        when {
            initialScrollIndex > 0 -> initialScrollIndex.coerceAtMost(messages.size.coerceAtLeast(0))
            messages.isNotEmpty() -> messages.size
            else -> 0
        }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = startIndex,
        initialFirstVisibleItemScrollOffset = if (initialScrollIndex > 0) initialScrollOffset else 0
    )
    val coroutineScope = rememberCoroutineScope()
    var replyingToMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }

    val isNearBottom by remember(messages.size) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            if (totalItems <= 1) true
            else {
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= totalItems - 2
            }
        }
    }

    var unreadWhileScrolledUp by remember(roomKey) { mutableIntStateOf(0) }
    var previousMessageCount by remember(roomKey) { mutableIntStateOf(messages.size) }

    val newMessagesDividerIndex = remember(messages, lastReadMessageId) {
        if (lastReadMessageId.isNullOrBlank()) -1
        else {
            val idx = messages.indexOfFirst { it.id == lastReadMessageId }
            if (idx >= 0 && idx < messages.lastIndex) idx + 1 else -1
        }
    }

    // Save scroll position on dispose or change
    DisposableEffect(roomKey) {
        onDispose {
            onScrollPositionChanged(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset
            )
            messages.lastOrNull()?.id?.let { onMarkRead(it) }
        }
    }

    LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
        onScrollPositionChanged(
            listState.firstVisibleItemIndex,
            listState.firstVisibleItemScrollOffset
        )
        if (isNearBottom) {
            unreadWhileScrolledUp = 0
        }
    }

    // Only auto-scroll if user is already near bottom or sent the latest message
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            val latest = messages.last()
            val addedCount = (messages.size - previousMessageCount).coerceAtLeast(0)
            previousMessageCount = messages.size
            if (isNearBottom || latest.sender == currentUserName) {
                if (EchoAnimations.isMotionReduced()) {
                    listState.scrollToItem(messages.size)
                } else {
                    listState.animateScrollToItem(messages.size)
                }
                unreadWhileScrolledUp = 0
            } else if (addedCount > 0) {
                unreadWhileScrolledUp += addedCount
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Timeline LazyColumn + Jump-to-latest overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val timelineItems = remember(messages, newMessagesDividerIndex) {
                MessageTimelineUtils.computeTimelineItems(
                    messages = messages,
                    unreadDividerIndex = newMessagesDividerIndex
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .springOverscroll(
                        orientation = Orientation.Vertical,
                        canScroll = { listState.canScrollForward || listState.canScrollBackward }
                    )
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                itemsIndexed(
                    items = timelineItems,
                    key = { _, item -> item.message.id }
                ) { index, grouped ->
                    val msg = grouped.message
                    Column(modifier = Modifier.fillMaxWidth().animateItem()) {
                        if (grouped.dateDividerLabel != null) {
                            PublicRoomDateDivider(dateText = grouped.dateDividerLabel)
                        }
                        if (index == newMessagesDividerIndex) {
                            ChatNewMessagesDivider()
                        }
                        PublicGroupChatMessageItem(
                            message = msg,
                            isFirstInGroup = grouped.isFirstInGroup,
                            isLastInGroup = grouped.isLastInGroup,
                            isHighlighted = msg.id == highlightedMessageId,
                            allMessages = messages,
                            currentUserName = currentUserName,
                            onReply = { targetMsg ->
                                replyingToMessage = targetMsg
                            },
                            onReact = { targetMsg, emoji ->
                                onReactMessage(targetMsg, emoji)
                            },
                            onDelete = { targetMsg ->
                                onDeleteMessage(targetMsg)
                            },
                            onJumpToMessage = { targetId ->
                                val targetIndex = messages.indexOfFirst { it.id == targetId }
                                if (targetIndex >= 0) {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(index = targetIndex, scrollOffset = -220)
                                        highlightedMessageId = targetId
                                        delay(1600)
                                        highlightedMessageId = null
                                    }
                                }
                            },
                            onCopySuccess = onCopySuccess,
                            onRetryFailed = { onRetryFailed(msg) },
                            onSaveMoment = onSaveMoment,
                            onReportMessage = onReportMessage,
                            messageTextSizeSp = messageTextSizeSp
                        )
                    }
                }
            }

            JumpToLatestButton(
                visible = !isNearBottom && messages.isNotEmpty(),
                unreadCount = unreadWhileScrolledUp,
                onClick = {
                    coroutineScope.launch {
                        if (messages.isNotEmpty()) {
                            if (EchoAnimations.isMotionReduced()) {
                                listState.scrollToItem(messages.size)
                            } else {
                                listState.animateScrollToItem(messages.size)
                            }
                            unreadWhileScrolledUp = 0
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 10.dp)
            )
        }

        // Dedicated Public Chat Composer with swipe-to-dismiss & tap-to-scroll
        PublicGroupChatComposer(
            text = messageText,
            onTextChange = onMessageTextChange,
            onSend = {
                if (messageText.isNotBlank()) {
                    onSendMessage(replyingToMessage)
                    replyingToMessage = null
                }
            },
            replyingTo = replyingToMessage,
            onCancelReply = { replyingToMessage = null },
            isLocked = isLocked,
            onOpenDoodle = onOpenDoodle,
            onTapQuoted = { targetId ->
                val targetIndex = messages.indexOfFirst { it.id == targetId }
                if (targetIndex >= 0) {
                    coroutineScope.launch {
                        // Smoothly animate and center the original quoted message in the viewport
                        listState.animateScrollToItem(index = targetIndex, scrollOffset = -220)
                        highlightedMessageId = targetId
                        delay(1600)
                        highlightedMessageId = null
                    }
                }
            }
        )
    }
}
