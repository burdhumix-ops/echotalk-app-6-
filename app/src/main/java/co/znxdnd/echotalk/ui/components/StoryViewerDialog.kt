package co.znxdnd.echotalk.ui.components

import android.app.Activity
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface as AndroidSurface
import android.view.TextureView
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import co.znxdnd.echotalk.data.model.StoryItem
import co.znxdnd.echotalk.data.model.StoryMediaType
import co.znxdnd.echotalk.data.model.StoryViewerInfo
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.model.UserStoryGroup
import co.znxdnd.echotalk.data.repository.StoriesRepository
import co.znxdnd.echotalk.data.storage.DriveAuthOutcome
import co.znxdnd.echotalk.data.storage.GoogleDriveConfig
import co.znxdnd.echotalk.data.storage.StoriesDriveClient
import co.znxdnd.echotalk.ui.motion.GestureSafetyPhysics
import co.znxdnd.echotalk.ui.motion.springOverscroll
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Full-screen edge-to-edge Story viewer:
 * - Segmented progress bars, tap left/right navigation, hold-to-pause, swipe-down dismiss
 * - 5s timer for images, full video playback duration for videos with range streaming support
 * - Clears ephemeral cache on close
 * - Records `story_views` (skipping owner)
 * - Owner controls: viewer list sheet + 3-step manual delete
 * - Friend controls: quick DM reply composer obeying DM privacy/permissions & IME insets
 * - Clean "This story is no longer available" fallback if deleted/expired
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewerDialog(
    groups: List<UserStoryGroup>,
    initialOwnerId: String,
    currentUser: User,
    storiesRepository: StoriesRepository,
    canReplyToOwner: (User) -> Boolean,
    replyBlockedReason: (User) -> String?,
    onSendReply: suspend (story: StoryItem, owner: User, replyText: String) -> Pair<Boolean, String?>,
    onAddOwnStory: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val startGroupIdx = remember(groups, initialOwnerId) {
        groups.indexOfFirst { it.owner.id == initialOwnerId }.coerceAtLeast(0)
    }
    var groupIdx by remember(groups, initialOwnerId) { mutableIntStateOf(startGroupIdx) }
    var storyIdx by remember(groups, initialOwnerId) {
        val g = groups.getOrNull(startGroupIdx)
        val firstUnseen = g?.stories?.indexOfFirst { !it.hasViewed } ?: 0
        mutableIntStateOf(if (firstUnseen >= 0) firstUnseen else 0)
    }

    val currentGroup = groups.getOrNull(groupIdx)
    val currentStory = currentGroup?.stories?.getOrNull(storyIdx)

    var isHoldPaused by remember { mutableStateOf(false) }
    var isReplyFocused by remember { mutableStateOf(false) }
    var showViewersSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }

    var viewersList by remember { mutableStateOf<List<StoryViewerInfo>>(emptyList()) }
    var isLoadingViewers by remember { mutableStateOf(false) }

    var replyText by remember(currentStory?.id) { mutableStateOf("") }
    var replyFeedback by remember(currentStory?.id) { mutableStateOf<String?>(null) }
    var isSendingReply by remember { mutableStateOf(false) }

    var mediaUnavailable by remember(currentStory?.id) { mutableStateOf(false) }
    var progressFraction by remember(currentStory?.id) { mutableFloatStateOf(0f) }
    var elapsedMs by remember(currentStory?.id) { mutableLongStateOf(0L) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    var ownerBearerToken by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            storiesRepository.clearEphemeralMediaCache()
        }
    }

    fun closeViewer() {
        storiesRepository.clearEphemeralMediaCache()
        onDismiss()
    }

    fun advanceStory() {
        val g = groups.getOrNull(groupIdx)
        if (g == null) {
            closeViewer()
            return
        }
        if (storyIdx < g.stories.lastIndex) {
            storyIdx += 1
        } else if (groupIdx < groups.lastIndex) {
            groupIdx += 1
            val nextGroup = groups[groupIdx]
            val unseen = nextGroup.stories.indexOfFirst { !it.hasViewed }
            storyIdx = if (unseen >= 0) unseen else 0
        } else {
            closeViewer()
        }
    }

    fun previousStory() {
        if (storyIdx > 0) {
            storyIdx -= 1
        } else if (groupIdx > 0) {
            groupIdx -= 1
            val prevGroup = groups[groupIdx]
            storyIdx = prevGroup.stories.lastIndex.coerceAtLeast(0)
        } else {
            elapsedMs = 0L
            progressFraction = 0f
        }
    }

    val isPaused = isHoldPaused || isReplyFocused || showViewersSheet || showDeleteConfirm || isDeleting

    // Record view & check expiry / fallback
    LaunchedEffect(currentStory?.id) {
        val story = currentStory ?: return@LaunchedEffect
        mediaUnavailable = story.isExpired()
        if (!mediaUnavailable) {
            storiesRepository.recordStoryView(story)
        }
        if (currentGroup?.isCurrentUser == true && !GoogleDriveConfig.hasApiKey) {
            ownerBearerToken = storiesRepository.driveClient.getAccessTokenSilently()
        }
    }

    // Image auto-advance timer (5s for images; videos driven by MediaPlayer progress)
    LaunchedEffect(currentStory?.id, isPaused, mediaUnavailable) {
        val story = currentStory ?: return@LaunchedEffect
        if (story.mediaType != StoryMediaType.IMAGE || mediaUnavailable) return@LaunchedEffect
        val totalMs = 5_000L
        var lastTick = System.currentTimeMillis()
        while (elapsedMs < totalMs) {
            delay(40)
            val now = System.currentTimeMillis()
            if (!isPaused) {
                elapsedMs += (now - lastTick).coerceIn(0L, 120L)
                progressFraction = (elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            }
            lastTick = now
        }
        advanceStory()
    }

    suspend fun performOwnerDelete() {
        val story = currentStory ?: return
        isDeleting = true
        deleteError = null
        val res = storiesRepository.cleanupStory(
            storyId = story.id,
            driveFileId = story.driveFileId,
            expiresAtMillis = story.expiresAtMillis
        )
        isDeleting = false
        res.onSuccess {
            showDeleteConfirm = false
            val remainingInGroup = (currentGroup?.stories?.size ?: 1) - 1
            if (remainingInGroup <= 0 && groups.size <= 1) {
                closeViewer()
            } else {
                advanceStory()
            }
        }.onFailure { err ->
            deleteError = err.message ?: "Failed to delete story."
        }
    }

    val deleteAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val driveClient = storiesRepository.driveClient as? StoriesDriveClient
        if (result.resultCode == Activity.RESULT_OK && driveClient != null) {
            driveClient.handleAuthorizationResultIntent(result.data)
            scope.launch { performOwnerDelete() }
        } else {
            deleteError = "Google Drive authorization is required to remove the Drive file."
        }
    }

    Dialog(
        onDismissRequest = { closeViewer() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val density = LocalDensity.current
        val dismissAnimY = remember(currentStory?.id) { Animatable(0f) }
        val dismissThresholdPx = remember(density) { with(density) { 120.dp.toPx() } }
        val flingThresholdPxPerSec = remember(density) { with(density) { 1100.dp.toPx() } }
        var predictiveProgress by remember { mutableFloatStateOf(0f) }

        PredictiveBackHandler(enabled = !showViewersSheet && !showDeleteConfirm) { progressFlow ->
            try {
                progressFlow.collect { backEvent ->
                    predictiveProgress = backEvent.progress
                }
                predictiveProgress = 0f
                closeViewer()
            } catch (_: CancellationException) {
                predictiveProgress = 0f
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .graphicsLayer {
                    val activeY = dismissAnimY.value
                    translationY = activeY
                    val scale = (1f - (predictiveProgress * 0.08f) - (activeY / 1800f)).coerceIn(0.88f, 1f)
                    scaleX = scale
                    scaleY = scale
                }
                .onSizeChanged { containerSize = it }
                .pointerInput(currentStory?.id, dismissThresholdPx) {
                    val slop = maxOf(viewConfiguration.touchSlop, with(density) { 12.dp.toPx() })
                    val velTracker = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        velTracker.resetTracking()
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
                                if (totalDy < 0f) break
                                if (GestureSafetyPhysics.shouldLockVerticalDrag(totalDx, totalDy, slop) && totalDy > 0f) {
                                    locked = true
                                    change.consume()
                                    velTracker.addPosition(change.uptimeMillis, change.position)
                                    val nextY = (dismissAnimY.value + delta.y).coerceAtLeast(0f)
                                    dragOffsetY = nextY
                                    scope.launch { dismissAnimY.snapTo(nextY) }
                                }
                            } else {
                                change.consume()
                                velTracker.addPosition(change.uptimeMillis, change.position)
                                val nextY = (dismissAnimY.value + delta.y).coerceAtLeast(0f)
                                dragOffsetY = nextY
                                scope.launch { dismissAnimY.snapTo(nextY) }
                            }
                        }
                        if (locked) {
                            val vy = velTracker.calculateVelocity().y
                            if (dismissAnimY.value >= dismissThresholdPx || (vy >= flingThresholdPxPerSec && dismissAnimY.value > 24f)) {
                                closeViewer()
                            } else {
                                dragOffsetY = 0f
                                scope.launch {
                                    dismissAnimY.animateTo(
                                        0f,
                                        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
                                    )
                                }
                            }
                        }
                    }
                }
        ) {
            if (currentGroup == null || currentStory == null) {
                StoryUnavailableView(onClose = { closeViewer() })
                return@Box
            }

            // Story Media Content + Tap/Hold Gesture Overlay
            val mediaUrl = remember(currentStory.driveFileId, currentGroup.isCurrentUser) {
                GoogleDriveConfig.buildDriveMediaUrl(
                    fileId = currentStory.driveFileId,
                    usePublicExportFallback = !currentGroup.isCurrentUser && !GoogleDriveConfig.hasApiKey
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(currentStory.id, containerSize.width) {
                        detectTapGestures(
                            onPress = {
                                isHoldPaused = true
                                tryAwaitRelease()
                                isHoldPaused = false
                            },
                            onTap = { pos ->
                                val w = containerSize.width.coerceAtLeast(1)
                                if (pos.x < w * 0.32f) {
                                    previousStory()
                                } else {
                                    advanceStory()
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                when {
                    mediaUnavailable || mediaUrl.isBlank() -> {
                        StoryUnavailableView(onClose = { closeViewer() })
                    }
                    currentStory.mediaType == StoryMediaType.VIDEO -> {
                        StoryStreamingVideoPlayer(
                            url = mediaUrl,
                            bearerToken = ownerBearerToken,
                            isPaused = isPaused,
                            onProgress = { progressFraction = it },
                            onCompleted = { advanceStory() },
                            onError = { mediaUnavailable = true },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        val reqBuilder = ImageRequest.Builder(context)
                            .data(mediaUrl)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .diskCachePolicy(CachePolicy.DISABLED)
                        if (!ownerBearerToken.isNullOrBlank() && currentGroup.isCurrentUser) {
                            reqBuilder.addHeader("Authorization", "Bearer $ownerBearerToken")
                        }
                        SubcomposeAsyncImage(
                            model = reqBuilder.build(),
                            contentDescription = "Story by ${currentGroup.owner.name}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            loading = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
                                }
                            },
                            error = {
                                LaunchedEffect(Unit) { mediaUnavailable = true }
                                StoryUnavailableView(onClose = { closeViewer() })
                            }
                        )
                    }
                }
            }

            // Subtle top & bottom gradient scrims for legibility
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent))
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xBB000000)))
                    )
            )

            // Top Segmented Progress + Author Header
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    currentGroup.stories.forEachIndexed { idx, _ ->
                        val segProgress = when {
                            idx < storyIdx -> 1f
                            idx == storyIdx -> progressFraction
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { segProgress },
                            modifier = Modifier
                                .weight(1f)
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.28f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (currentGroup.owner.avatarUrl.isNotBlank()) {
                            AsyncImage(
                                model = currentGroup.owner.avatarUrl,
                                contentDescription = currentGroup.owner.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = currentGroup.owner.name.take(1).uppercase(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentGroup.isCurrentUser) "Your story" else currentGroup.owner.name,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatStoryRelativeAge(currentStory.createdAtMillis),
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp
                            )
                        }
                    }

                    IconButton(
                        onClick = { closeViewer() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("story_viewer_close")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close story",
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom Overlay: Caption + Owner Controls OR Friend Quick Reply
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!currentStory.caption.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = currentStory.caption,
                            color = Color.White,
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                if (currentGroup.isCurrentUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = {
                                showViewersSheet = true
                                isLoadingViewers = true
                                scope.launch {
                                    viewersList = storiesRepository.fetchViewers(currentStory.id)
                                        .getOrDefault(emptyList())
                                    isLoadingViewers = false
                                }
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("story_seen_by_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = "Viewers",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Seen by ${currentStory.viewCount}",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = {
                                    closeViewer()
                                    onAddOwnStory()
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .testTag("story_viewer_add_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add another story", tint = Color.White)
                            }
                            IconButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .testTag("story_viewer_delete_button")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete story", tint = Color(0xFFFB7185))
                            }
                        }
                    }
                } else {
                    val canReply = canReplyToOwner(currentGroup.owner)
                    if (replyFeedback != null) {
                        Text(
                            text = replyFeedback!!,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                    if (canReply) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = replyText,
                                onValueChange = { if (it.length <= 240) replyText = it },
                                placeholder = {
                                    Text(
                                        text = "Reply to ${currentGroup.owner.name}...",
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 13.sp
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(24.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = Color.White.copy(alpha = 0.14f),
                                    unfocusedContainerColor = Color.White.copy(alpha = 0.12f),
                                    focusedBorderColor = Color.White.copy(alpha = 0.7f),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { isReplyFocused = it.isFocused }
                                    .testTag("story_reply_input")
                            )

                            IconButton(
                                enabled = replyText.isNotBlank() && !isSendingReply,
                                onClick = {
                                    val draft = replyText.trim()
                                    if (draft.isEmpty()) return@IconButton
                                    isSendingReply = true
                                    scope.launch {
                                        val (ok, err) = onSendReply(currentStory, currentGroup.owner, draft)
                                        isSendingReply = false
                                        if (ok) {
                                            replyText = ""
                                            replyFeedback = "Reply sent"
                                        } else {
                                            replyFeedback = err ?: "Could not send reply"
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (replyText.isNotBlank()) MaterialTheme.colorScheme.primary
                                        else Color.White.copy(alpha = 0.14f)
                                    )
                                    .testTag("story_reply_send")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send story reply",
                                    tint = Color.White
                                )
                            }
                        }
                    } else {
                        val reason = replyBlockedReason(currentGroup.owner)
                            ?: "Replies unavailable for this conversation"
                        Text(
                            text = reason,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && currentStory != null) {
        AlertDialog(
            onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
            title = { Text("Delete Story?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This removes your story from EchoTalks and deletes its file from your Google Drive.")
                    if (deleteError != null) {
                        Text(deleteError!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isDeleting,
                    onClick = {
                        val driveClient = storiesRepository.driveClient as? StoriesDriveClient
                        if (driveClient == null) {
                            scope.launch { performOwnerDelete() }
                        } else {
                            scope.launch {
                                when (val auth = driveClient.requestOrCheckAuthorization()) {
                                    is DriveAuthOutcome.Authorized -> performOwnerDelete()
                                    is DriveAuthOutcome.NeedsConsent -> {
                                        deleteAuthLauncher.launch(IntentSenderRequest.Builder(auth.intentSender).build())
                                    }
                                    is DriveAuthOutcome.Failed -> deleteError = auth.message
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(if (isDeleting) "Deleting..." else "Delete")
                }
            },
            dismissButton = {
                TextButton(enabled = !isDeleting, onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showViewersSheet) {
        ModalBottomSheet(onDismissRequest = { showViewersSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Viewers (${viewersList.size})",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                if (isLoadingViewers) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (viewersList.isEmpty()) {
                    Text(
                        text = "No viewers yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    val viewersListState = rememberLazyListState()
                    LazyColumn(
                        state = viewersListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .springOverscroll(
                                orientation = Orientation.Vertical,
                                canScroll = { viewersListState.canScrollForward || viewersListState.canScrollBackward }
                            ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(viewersList, key = { it.viewerId }) { viewer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (viewer.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = viewer.avatarUrl,
                                        contentDescription = viewer.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(viewer.name.take(1).uppercase(), fontWeight = FontWeight.Bold)
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(viewer.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(viewer.handle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                }
                                if (viewer.viewedAtMillis > 0L) {
                                    Text(
                                        text = formatStoryRelativeAge(viewer.viewedAtMillis),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp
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

@Composable
private fun StoryStreamingVideoPlayer(
    url: String,
    bearerToken: String?,
    isPaused: Boolean,
    onProgress: (Float) -> Unit,
    onCompleted: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var mediaPlayer by remember(url) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(url) { mutableStateOf(false) }

    LaunchedEffect(isPaused, isPrepared) {
        val player = mediaPlayer ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        runCatching {
            if (isPaused && player.isPlaying) {
                player.pause()
            } else if (!isPaused && !player.isPlaying) {
                player.start()
            }
        }
    }

    LaunchedEffect(url, isPrepared, isPaused) {
        if (!isPrepared) return@LaunchedEffect
        while (true) {
            delay(80)
            val player = mediaPlayer ?: break
            val duration = runCatching { player.duration }.getOrDefault(0)
            val position = runCatching { player.currentPosition }.getOrDefault(0)
            if (duration > 0) {
                onProgress((position.toFloat() / duration.toFloat()).coerceIn(0f, 1f))
            }
        }
    }

    DisposableEffect(url) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surface: android.graphics.SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            val player = MediaPlayer().apply {
                                setSurface(AndroidSurface(surface))
                                val headers = if (!bearerToken.isNullOrBlank()) {
                                    mapOf("Authorization" to "Bearer $bearerToken")
                                } else {
                                    emptyMap()
                                }
                                runCatching {
                                    setDataSource(context, Uri.parse(url), headers)
                                    setOnPreparedListener {
                                        isPrepared = true
                                        if (!isPaused) it.start()
                                    }
                                    setOnCompletionListener { onCompleted() }
                                    setOnErrorListener { _, _, _ ->
                                        onError()
                                        true
                                    }
                                    prepareAsync()
                                }.onFailure { onError() }
                            }
                            mediaPlayer = player
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surface: android.graphics.SurfaceTexture,
                            width: Int,
                            height: Int
                        ) = Unit

                        override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean {
                            runCatching {
                                mediaPlayer?.stop()
                                mediaPlayer?.release()
                            }
                            mediaPlayer = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) = Unit
                    }
                }
            }
        )

        if (!isPrepared) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
        }
    }
}

@Composable
private fun StoryUnavailableView(onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "This story is no longer available",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(14.dp))
        Button(onClick = onClose, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
            Text("Close")
        }
    }
}

private fun formatStoryRelativeAge(createdAtMillis: Long): String {
    if (createdAtMillis <= 0L) return "Just now"
    val diffMs = (System.currentTimeMillis() - createdAtMillis).coerceAtLeast(0L)
    val mins = diffMs / 60_000L
    val hours = mins / 60L
    return when {
        mins < 1L -> "Just now"
        mins < 60L -> "${mins}m ago"
        else -> "${hours}h ago"
    }
}
