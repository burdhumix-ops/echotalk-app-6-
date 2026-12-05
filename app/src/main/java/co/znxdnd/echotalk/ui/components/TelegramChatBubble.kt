package co.znxdnd.echotalk.ui.components

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import co.znxdnd.echotalk.audio.SoundEffectManager
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlinx.coroutines.launch

/**
 * Centered Telegram-style floating date divider capsule.
 */
@Composable
fun TelegramDateDivider(text: String, modifier: Modifier = Modifier) {
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = echoAdaptiveSurfaceColor(AuroraGlassTint.BLUE, Color.Black.copy(alpha = 0.38f)),
            border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.BLUE) else null
        ) {
            Text(
                text = text,
                color = if (isAuroraPulse) AuroraPulseInkPrimary else Color.White.copy(alpha = 0.92f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp)
            )
        }
    }
}

/**
 * Telegram status checkmarks indicator (✓ / ✓✓).
 */
@Composable
fun TelegramStatusTicks(
    status: String,
    isOutgoing: Boolean,
    tint: Color = if (status == "seen") Color(0xFF34B7F1) else Color.White.copy(alpha = 0.78f),
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        when (status) {
            "sending" -> {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = "Sending",
                    tint = tint,
                    modifier = Modifier.size(11.dp)
                )
            }
            "failed" -> {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Failed to send",
                    tint = Color(0xFFFCA5A5),
                    modifier = Modifier.size(12.dp)
                )
            }
            "seen" -> {
                Text(
                    text = "✓✓",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = tint,
                    letterSpacing = (-1.5).sp
                )
            }
            else -> {
                Text(
                    text = "✓",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = tint
                )
            }
        }
    }
}

/**
 * TelegramChatBubble:
 * Renders private messages with authentic Telegram visual geometry,
 * lower-right embedded timestamps, cyan status checkmarks,
 * and borderless sticker/GIF presentations.
 */
@Composable
fun TelegramChatBubble(
    message: ChatMessage,
    isMe: Boolean,
    bubbleColor: Color,
    displayedText: String,
    onLongPress: () -> Unit,
    onTap: () -> Unit,
    onViewOnceClick: () -> Unit,
    onLaunchGame: (String, String) -> Unit,
    onReactionClick: (String) -> Unit = {},
    messageTextSizeSp: Float = 14f,
    onRetryFailed: () -> Unit = {},
    isFirstInGroup: Boolean = true,
    isLastInGroup: Boolean = true,
    showMetadata: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current

    // Grouped bubble geometry: 18dp soft outer corners, 10dp stacked edge, 5dp tail corner on last-in-group
    val bubbleShape = RoundedCornerShape(
        topStart = if (!isMe && !isFirstInGroup) 10.dp else 18.dp,
        topEnd = if (isMe && !isFirstInGroup) 10.dp else 18.dp,
        bottomStart = when {
            isMe -> 18.dp
            isLastInGroup -> 5.dp
            else -> 10.dp
        },
        bottomEnd = when {
            !isMe -> 18.dp
            isLastInGroup -> 5.dp
            else -> 10.dp
        }
    )

    // Base background colors
    val finalBubbleColor = if (isMe) {
        bubbleColor
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)
    }

    val textColor = if (isMe) {
        Color.White
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val metaColor = if (isMe) {
        Color.White.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(message.id) {
                detectTapGestures(
                    onLongPress = {
                        EchoHapticManager.getInstance(context).performTelegramDmContextMenu(view)
                        onLongPress()
                    },
                    onTap = {
                        onTap()
                    }
                )
            },
        contentAlignment = if (isMe) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        val maxBubbleWidth = co.znxdnd.echotalk.ui.layout.maxBubbleWidthForPane(maxWidth)
        Column(
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = maxBubbleWidth)
        ) {

            // 1. STICKER MESSAGE (Telegram borderless sticker presentation)
            if (message.isSticker) {
                if (message.isForwarded) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(bottom = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Forwarded",
                            tint = metaColor,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = if (!message.forwardedFrom.isNullOrBlank()) "Forwarded from ${message.forwardedFrom}" else "Forwarded",
                            fontSize = 10.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            color = metaColor
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(140.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!message.mediaUrl.isNullOrBlank() && (message.mediaUrl.startsWith("http://") || message.mediaUrl.startsWith("https://"))) {
                        AsyncImage(
                            model = message.mediaUrl,
                            contentDescription = message.text,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // High quality fallback vector/emoji card
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            Color.White.copy(alpha = 0.15f),
                                            Color.Transparent
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = message.text.take(2).ifEmpty { "🦆" },
                                fontSize = 64.sp
                            )
                        }
                    }

                    // Floating Telegram micro-timestamp pill for stickers
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = Color.Black.copy(alpha = 0.45f),
                        border = null
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = message.timestamp,
                                fontSize = 9.sp,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            if (isMe) {
                                TelegramStatusTicks(
                                    status = message.status,
                                    isOutgoing = true,
                                    tint = if (message.status == "seen") Color(0xFF34B7F1) else Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }
            }

            // 2. GIF MESSAGE (Telegram animated looping GIF card)
            else if (message.isGif) {
                if (message.isForwarded) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(bottom = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Forwarded",
                            tint = metaColor,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = if (!message.forwardedFrom.isNullOrBlank()) "Forwarded from ${message.forwardedFrom}" else "Forwarded",
                            fontSize = 10.sp,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            fontWeight = FontWeight.Medium,
                            color = metaColor
                        )
                    }
                }
                Surface(
                    shape = bubbleShape,
                    color = finalBubbleColor,
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .width(220.dp)
                        .registerPhysicsSurface(
                            surfaceId = "dm_text_bubble_gif_${message.id}",
                            material = SurfaceMaterial.INTERACTIVE_CARD,
                            shape = SurfaceShape.RECTANGLE
                        )
                        .registerInteractiveElement(
                            elementId = "dm_text_bubble_gif_${message.id}",
                            isInteractive = true,
                            isGrabbable = true,
                            isPullable = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor("gif_bubble_${message.id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                InteractionAnchor("gif_bubble_${message.id}_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                                InteractionAnchor("gif_bubble_${message.id}_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                            ),
                            responseType = InteractiveResponseType.ELASTIC_NUDGE,
                            isSafeForAutonomousPlay = true
                        )
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        ) {
                            if (!message.mediaUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = message.mediaUrl,
                                    contentDescription = message.text,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.DarkGray),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = "🎬 GIF", color = Color.White, fontSize = 24.sp)
                                }
                            }

                            // Telegram "GIF" badge pill at top-left
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                border = null
                            ) {
                                Text(
                                    text = "GIF",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }

                            // Lower-right timestamp on GIF
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.55f),
                                border = null
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = message.timestamp,
                                        fontSize = 9.sp,
                                        color = Color.White
                                    )
                                    if (isMe) {
                                        TelegramStatusTicks(
                                            status = message.status,
                                            isOutgoing = true,
                                            tint = if (message.status == "seen") Color(0xFF34B7F1) else Color.White
                                        )
                                    }
                                }
                            }
                        }

                        if (message.text.isNotBlank() && !message.text.startsWith("GIF:")) {
                            Text(
                                text = message.text,
                                color = textColor,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // 3. STANDARD BUBBLE: TEXT, AUDIO, DOODLE, GAME, VIEW-ONCE
            else {
                Surface(
                    shape = bubbleShape,
                    color = finalBubbleColor,
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .wrapContentSize()
                        .registerPhysicsSurface(
                            surfaceId = "dm_text_bubble_${message.id}",
                            material = SurfaceMaterial.INTERACTIVE_CARD,
                            shape = SurfaceShape.RECTANGLE
                        )
                        .registerInteractiveElement(
                            elementId = "dm_text_bubble_${message.id}",
                            isInteractive = true,
                            isGrabbable = true,
                            isPullable = true,
                            isSittable = true,
                            anchors = listOf(
                                InteractionAnchor("dm_bubble_${message.id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                                InteractionAnchor("dm_bubble_${message.id}_hang", AnchorRole.HANG_EDGE, 0.15f, 0f),
                                InteractionAnchor("dm_bubble_${message.id}_peek", AnchorRole.PEEK_CORNER, 0.88f, 0f)
                            ),
                            responseType = InteractiveResponseType.ELASTIC_NUDGE,
                            isSafeForAutonomousPlay = true
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                    ) {

                        // FORWARDED HEADER
                        if (message.isForwarded) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(bottom = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Forwarded",
                                    tint = if (isMe) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = if (!message.forwardedFrom.isNullOrBlank()) "Forwarded from ${message.forwardedFrom}" else "Forwarded message",
                                    fontSize = 11.sp,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isMe) Color.White.copy(alpha = 0.90f) else MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // QUOTED REPLY PREVIEW (structured fields or legacy inline prefix fallback)
                        val legacyParsedReply = remember(displayedText, message.replyToSender) {
                            if (!message.replyToSender.isNullOrBlank()) {
                                Triple(message.replyToSender, message.replyToText.orEmpty(), displayedText)
                            } else if (displayedText.startsWith("Replying to ")) {
                                val newlineIdx = displayedText.indexOf('\n')
                                val header = if (newlineIdx > 0) displayedText.substring(0, newlineIdx) else ""
                                val rest = if (newlineIdx > 0 && newlineIdx + 1 < displayedText.length) displayedText.substring(newlineIdx + 1) else displayedText
                                val colonIdx = header.indexOf(':')
                                if (colonIdx > 12) {
                                    val senderLabel = header.substring(12, colonIdx).trim()
                                    val quoteSnippet = header.substring(colonIdx + 1).trim().trim('"')
                                    Triple(senderLabel, quoteSnippet, rest)
                                } else null
                            } else null
                        }
                        if (legacyParsedReply != null) {
                            val (rSender, rSnippet, _) = legacyParsedReply
                            Row(
                                modifier = Modifier
                                    .padding(bottom = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isMe) Color.White.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .height(26.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (isMe) Color.White else MaterialTheme.colorScheme.primary)
                                )
                                Column {
                                    Text(
                                        text = rSender,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isMe) Color.White else MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (rSnippet.isNotBlank()) {
                                        Text(
                                            text = rSnippet,
                                            fontSize = 11.sp,
                                            color = metaColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // VIEW-ONCE ENCRYPTED FLAME
                        if (message.isViewOnce) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onViewOnceClick() }
                                    .padding(vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(if (message.viewed) Color.Gray else Color(0xFFEF4444)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.LocalFireDepartment,
                                        contentDescription = "View Once",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = if (message.viewed) "Burned Photo" else "View Once Photo",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = textColor
                                    )
                                    Text(
                                        text = if (message.viewed) "Opened" else "Tap to reveal (self-destructs)",
                                        fontSize = 10.sp,
                                        color = metaColor
                                    )
                                }
                            }
                        }

                        // DOODLE CANVAS ARTWORK
                        else if (message.isDoodle) {
                            if (message.safetyRemoved) {
                                Text(
                                    text = "[Media removed by Safety Review]",
                                    color = metaColor,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .padding(vertical = 4.dp)
                                        .testTag("bubble_safety_removed_text")
                                )
                            } else {
                                var recipientRevealedDoodle by remember(message.id) { mutableStateOf(false) }
                                val shouldBlurDoodle = message.safetyBlurred && !isMe && !recipientRevealedDoodle
                                Column(
                                    modifier = Modifier.padding(bottom = 4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Brush,
                                            contentDescription = null,
                                            tint = if (isMe) Color.White else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "🎨 Studio Artwork",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = textColor
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val doodleUrl = message.mediaUrl
                                    val hasRealDoodle = !doodleUrl.isNullOrBlank() &&
                                        (doodleUrl.startsWith("/") || doodleUrl.startsWith("http") || doodleUrl.startsWith("content://") || doodleUrl.startsWith("file://"))
                                    Box(
                                        modifier = Modifier
                                            .size(width = 210.dp, height = 140.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color.Black.copy(alpha = 0.25f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (hasRealDoodle) {
                                            AsyncImage(
                                                model = if (doodleUrl!!.startsWith("/")) java.io.File(doodleUrl) else doodleUrl,
                                                contentDescription = message.text,
                                                contentScale = ContentScale.Crop,
                                                modifier = if (shouldBlurDoodle) {
                                                    Modifier.fillMaxSize().blur(22.dp)
                                                } else {
                                                    Modifier.fillMaxSize()
                                                }
                                            )
                                        } else {
                                            Text(
                                                text = "🖌️ Custom Drawing",
                                                color = Color.White.copy(alpha = 0.8f),
                                                fontSize = 11.sp
                                            )
                                        }
                                        if (shouldBlurDoodle) {
                                            Button(
                                                onClick = { recipientRevealedDoodle = true },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("bubble_safety_view_button")
                                            ) {
                                                Text("View")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 1v1 GAME CHALLENGE INLINE CARD
                        else if (message.isChallenge && message.challengeData != null) {
                            val challenge = message.challengeData
                            val challengeScope = rememberCoroutineScope()
                            var challengeActionState by remember(message.id, challenge.status) { mutableStateOf(challenge.status) }
                            var isBusy by remember { mutableStateOf(false) }
                            var challengeError by remember { mutableStateOf<String?>(null) }

                            Column(
                                modifier = Modifier
                                    .padding(vertical = 4.dp)
                                    .widthIn(min = 195.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFFBBF24)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("♟️", fontSize = 16.sp)
                                    }
                                    Column {
                                        Text(
                                            text = challenge.gameTitle.ifBlank { "Grandmaster Chess" },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = textColor
                                        )
                                        Text(
                                            text = "1v1 Casual • ${challenge.timeControlLabel.ifBlank { "5+0 Blitz" }} • ${challenge.preferredColor.replaceFirstChar { it.uppercase() }}",
                                            fontSize = 10.sp,
                                            color = metaColor
                                        )
                                    }
                                }

                                if (!challengeError.isNullOrBlank()) {
                                    Text(
                                        text = challengeError!!,
                                        fontSize = 10.sp,
                                        color = Color(0xFFFCA5A5)
                                    )
                                }

                                val isPendingRemote = !isMe && challenge.challengeId.isNotBlank() && challengeActionState == "pending"
                                if (isPendingRemote) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                isBusy = true
                                                challengeError = null
                                                challengeScope.launch {
                                                    val res = co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                                                        .acceptOrDeclineChallenge(challengeId = challenge.challengeId, action = "accept")
                                                    isBusy = false
                                                    res.onSuccess { (_, gameDto) ->
                                                        challengeActionState = "accepted"
                                                        if (gameDto != null) {
                                                            co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                                                                .setPendingNavigation(
                                                                    co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                                                                        challengeId = challenge.challengeId,
                                                                        gameId = gameDto.id,
                                                                        opponentName = challenge.challenger
                                                                    )
                                                                )
                                                        }
                                                        onLaunchGame(challenge.gameId.ifBlank { "chess" }, challenge.challenger)
                                                    }.onFailure { err ->
                                                        challengeError = err.message ?: "Challenge unavailable"
                                                    }
                                                }
                                            },
                                            enabled = !isBusy,
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(if (isBusy) "..." else "Accept", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                isBusy = true
                                                challengeError = null
                                                challengeScope.launch {
                                                    co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                                                        .acceptOrDeclineChallenge(challengeId = challenge.challengeId, action = "decline")
                                                    isBusy = false
                                                    challengeActionState = "declined"
                                                }
                                            },
                                            enabled = !isBusy,
                                            shape = RoundedCornerShape(10.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Decline", fontSize = 11.sp, color = textColor)
                                        }
                                    }
                                } else {
                                    val btnLabel = when (challengeActionState) {
                                        "declined" -> "Declined"
                                        "expired" -> "Expired"
                                        "accepted" -> "⚔️ Open Live Match"
                                        else -> "⚔️ Play Match"
                                    }
                                    Button(
                                        onClick = {
                                            if (challenge.challengeId.isNotBlank()) {
                                                co.znxdnd.echotalk.data.remote.ChessOnlineRepository.getInstance()
                                                    .setPendingNavigation(
                                                        co.znxdnd.echotalk.data.remote.PendingChessNavigation(
                                                            challengeId = challenge.challengeId,
                                                            opponentName = if (isMe) challenge.opponent else challenge.challenger
                                                        )
                                                    )
                                            }
                                            onLaunchGame(challenge.gameId.ifBlank { "chess" }, challenge.challenger)
                                        },
                                        enabled = challengeActionState != "declined" && challengeActionState != "expired",
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isMe) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.primary
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(btnLabel, fontSize = 12.sp, color = Color.White)
                                    }
                                }
                            }
                        }

                        // AUDIO WAVEFORM NOTE
                        else if (message.isAudio) {
                            VoiceNotePlayer(
                                duration = message.audioDuration ?: "0:12",
                                waveform = message.audioWaveform,
                                isSentByMe = isMe,
                                audioSeed = message.id,
                                audioFilePath = message.mediaUrl,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }

                        // STANDARD / STUDIO PHOTO + TEXT MESSAGE WITH EMBEDDED TIMESTAMP & TICKS
                        else {
                            if (message.safetyRemoved) {
                                Text(
                                    text = "[Media removed by Safety Review]",
                                    color = metaColor,
                                    fontSize = messageTextSizeSp.sp,
                                    lineHeight = (messageTextSizeSp + 5f).sp,
                                    modifier = Modifier
                                        .padding(bottom = 2.dp)
                                        .testTag("bubble_safety_removed_text")
                                )
                            } else {
                                val photoUrl = message.mediaUrl
                                val hasRealPhoto = !photoUrl.isNullOrBlank() &&
                                    (photoUrl.startsWith("/") || photoUrl.startsWith("http") || photoUrl.startsWith("content://") || photoUrl.startsWith("file://"))
                                if (hasRealPhoto) {
                                    var recipientRevealedPhoto by remember(message.id) { mutableStateOf(false) }
                                    val shouldBlurPhoto = message.safetyBlurred && !isMe && !recipientRevealedPhoto
                                    Box(
                                        modifier = Modifier
                                            .widthIn(max = 240.dp)
                                            .height(170.dp)
                                            .clip(RoundedCornerShape(12.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        SubcomposeAsyncImage(
                                            model = if (photoUrl!!.startsWith("/")) java.io.File(photoUrl) else photoUrl,
                                            contentDescription = message.text,
                                            contentScale = ContentScale.Crop,
                                            modifier = if (shouldBlurPhoto) {
                                                Modifier.fillMaxSize().blur(24.dp)
                                            } else {
                                                Modifier.fillMaxSize()
                                            },
                                            loading = {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.25f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(22.dp),
                                                        strokeWidth = 2.dp,
                                                        color = if (isMe) Color.White else MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            },
                                            error = {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.BrokenImage,
                                                        contentDescription = "Media unavailable",
                                                        tint = metaColor
                                                    )
                                                }
                                            }
                                        )
                                        if (shouldBlurPhoto) {
                                            Button(
                                                onClick = { recipientRevealedPhoto = true },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("bubble_safety_view_button")
                                            ) {
                                                Text("View")
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                                val renderedBodyText = if (message.replyToSender.isNullOrBlank() && displayedText.startsWith("Replying to ")) {
                                    val newlineIdx = displayedText.indexOf('\n')
                                    if (newlineIdx > 0 && newlineIdx + 1 < displayedText.length) {
                                        displayedText.substring(newlineIdx + 1)
                                    } else displayedText
                                } else displayedText
                                Text(
                                    text = renderedBodyText,
                                    color = textColor,
                                    fontSize = messageTextSizeSp.sp,
                                    lineHeight = (messageTextSizeSp + 5f).sp,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                        }

                        // Embedded Lower-Right Metadata (Timestamp + Checkmarks at end of group or urgent states)
                        if (showMetadata || message.status == "sending" || message.status == "failed" || message.isViewOnce) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (message.status == "sending") "Sending..." else message.timestamp,
                                    fontSize = 10.sp,
                                    color = metaColor
                                )
                                if (isMe) {
                                    TelegramStatusTicks(
                                        status = message.status,
                                        isOutgoing = true,
                                        tint = if (message.status == "seen") Color(0xFF34B7F1) else metaColor
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Accessible Retry Action when a message failed to send
            if (isMe && message.status == "failed") {
                Spacer(modifier = Modifier.height(3.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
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

            // Attached Emoji Reactions Row (Telegram bubble footer)
            if (message.reactions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    message.reactions.forEach { (emoji, count) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                            modifier = Modifier.clickable { onReactionClick(emoji) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(text = emoji, fontSize = 12.sp)
                                if (count > 1) {
                                    Text(
                                        text = "$count",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
