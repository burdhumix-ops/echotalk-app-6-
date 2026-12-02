package co.znxdnd.echotalk.ui.components

import android.app.Activity
import android.media.MediaPlayer
import android.net.Uri
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import co.znxdnd.echotalk.data.model.StoryItem
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.repository.StoriesRepository
import co.znxdnd.echotalk.data.storage.DriveAuthOutcome
import co.znxdnd.echotalk.data.storage.StoriesDriveClient
import co.znxdnd.echotalk.media.PreparedStoryMedia
import co.znxdnd.echotalk.media.StoryMediaProcessor
import kotlinx.coroutines.launch
import java.io.File

/**
 * Full-screen Story creation flow:
 * - Zero-permission photo/video picker
 * - Photo Studio editing integration
 * - Image compression (<=1080px JPEG 85) and Video validation (<=30s, <=25MB) BEFORE upload
 * - On-demand Google Drive `drive.file` consent ONLY when posting
 * - Resumable upload progress + honest error/retry UI (success shown only after Drive + DB succeed)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StoryComposerSheet(
    storiesRepository: StoriesRepository,
    currentUser: User,
    knownUsers: List<User>,
    onPosted: (StoryItem) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val captionRequester = remember { BringIntoViewRequester() }

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var preparedMedia by remember { mutableStateOf<PreparedStoryMedia?>(null) }
    var isPreparing by remember { mutableStateOf(false) }
    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var caption by remember { mutableStateOf("") }
    var showPhotoEditor by remember { mutableStateOf(false) }

    fun cleanPreparedFile() {
        runCatching { preparedMedia?.file?.delete() }
        preparedMedia = null
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            errorMessage = null
            selectedUri = uri
            isPreparing = true
            cleanPreparedFile()
            scope.launch {
                val res = StoryMediaProcessor.prepareImageFromUri(context, uri)
                isPreparing = false
                res.onSuccess { media ->
                    preparedMedia = media
                }.onFailure { err ->
                    errorMessage = err.message ?: "Unable to prepare selected image."
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            errorMessage = null
            selectedUri = uri
            isPreparing = true
            cleanPreparedFile()
            scope.launch {
                val res = StoryMediaProcessor.prepareVideoFromUri(context, uri)
                isPreparing = false
                res.onSuccess { media ->
                    preparedMedia = media
                }.onFailure { err ->
                    errorMessage = err.message ?: "Video does not meet Story requirements (max 30s, 25 MB)."
                }
            }
        }
    }

    fun executePublish() {
        val media = preparedMedia ?: return
        if (isUploading) return
        isUploading = true
        uploadProgress = 0.02f
        errorMessage = null
        scope.launch {
            val res = storiesRepository.publishStory(
                prepared = media,
                caption = caption,
                knownUsers = knownUsers,
                currentUser = currentUser,
                onProgress = { progress -> uploadProgress = progress }
            )
            isUploading = false
            res.onSuccess { item ->
                preparedMedia = null
                onPosted(item)
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to publish Story. Please retry."
            }
        }
    }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val driveClient = storiesRepository.driveClient as? StoriesDriveClient
        if (result.resultCode == Activity.RESULT_OK && driveClient != null) {
            val tokenRes = driveClient.handleAuthorizationResultIntent(result.data)
            tokenRes.onSuccess {
                executePublish()
            }.onFailure { err ->
                isUploading = false
                errorMessage = err.message ?: "Google Drive permission is required to host your Story."
            }
        } else {
            isUploading = false
            errorMessage = "Google Drive authorization canceled. Tap Post Story to try again."
        }
    }

    fun startPostFlow() {
        val media = preparedMedia ?: return
        if (isUploading || isPreparing) return
        errorMessage = null
        val driveClient = storiesRepository.driveClient as? StoriesDriveClient
        if (driveClient == null) {
            executePublish()
            return
        }
        scope.launch {
            when (val auth = driveClient.requestOrCheckAuthorization()) {
                is DriveAuthOutcome.Authorized -> executePublish()
                is DriveAuthOutcome.NeedsConsent -> {
                    driveAuthLauncher.launch(IntentSenderRequest.Builder(auth.intentSender).build())
                }
                is DriveAuthOutcome.Failed -> {
                    errorMessage = auth.message
                }
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!isUploading) {
                cleanPreparedFile()
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (!isUploading) {
                                cleanPreparedFile()
                                onDismiss()
                            }
                        },
                        enabled = !isUploading,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("story_composer_close")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Story composer")
                    }

                    Text(
                        text = "New Story",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    if (preparedMedia != null && preparedMedia?.isVideo == false) {
                        IconButton(
                            onClick = { showPhotoEditor = true },
                            enabled = !isUploading && !isPreparing,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("story_composer_edit_photo")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit photo in Studio",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.size(48.dp))
                    }
                }

                // Body (scrollable so caption & preview stay comfortable with keyboard open)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Media Preview Surface
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF0A0F1C)),
                        contentAlignment = Alignment.Center
                    ) {
                        val ready = preparedMedia
                        when {
                            isPreparing -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Preparing media...",
                                        color = Color.White.copy(alpha = 0.8f),
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            ready != null && !ready.isVideo -> {
                                AsyncImage(
                                    model = ready.file,
                                    contentDescription = "Story photo preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            ready != null && ready.isVideo -> {
                                StoryLocalVideoPreview(
                                    file = ready.file,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            else -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(24.dp)
                                ) {
                                    Text(
                                        text = "Share a photo or short video",
                                        color = Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Photos up to 1080px • Videos up to 30s (25 MB)\nStored in your Google Drive, expires in 24h",
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    // Photo / Video Picker Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isUploading && !isPreparing,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("story_pick_photo_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Photo", fontWeight = FontWeight.SemiBold)
                        }

                        OutlinedButton(
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            enabled = !isUploading && !isPreparing,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("story_pick_video_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Video (<=30s)", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Optional Caption (max 200 chars)
                    OutlinedTextField(
                        value = caption,
                        onValueChange = { if (it.length <= 200) caption = it },
                        label = { Text("Caption (optional)") },
                        supportingText = { Text("${caption.length}/200") },
                        enabled = !isUploading,
                        maxLines = 3,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(captionRequester)
                            .onFocusChanged {
                                if (it.isFocused) scope.launch { captionRequester.bringIntoView() }
                            }
                            .testTag("story_caption_input")
                    )

                    if (errorMessage != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = errorMessage!!,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (isUploading) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { uploadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            Text(
                                text = "Uploading to Google Drive & publishing... ${(uploadProgress * 100).toInt()}%",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Bottom Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { startPostFlow() },
                        enabled = preparedMedia != null && !isPreparing && !isUploading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("story_post_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (isUploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Posting...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (errorMessage != null) "Retry Post Story" else "Post Story",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPhotoEditor && selectedUri != null) {
        val currentPrepared = preparedMedia
        val editUri = if (currentPrepared != null && !currentPrepared.isVideo && currentPrepared.file.exists()) {
            Uri.fromFile(currentPrepared.file)
        } else {
            selectedUri
        }
        PhotoEditorDialog(
            initialImageUri = editUri,
            onSend = { _ -> showPhotoEditor = false },
            onSendRendered = { _, renderedPath ->
                showPhotoEditor = false
                if (!renderedPath.isNullOrBlank()) {
                    isPreparing = true
                    scope.launch {
                        val res = StoryMediaProcessor.prepareImageFromFile(context, File(renderedPath))
                        isPreparing = false
                        res.onSuccess { updatedMedia ->
                            cleanPreparedFile()
                            preparedMedia = updatedMedia
                            errorMessage = null
                        }.onFailure { err ->
                            errorMessage = err.message ?: "Could not apply edited image."
                        }
                    }
                }
            },
            onDismiss = { showPhotoEditor = false },
            primaryActionLabel = "Use Photo",
            allowViewOnceToggle = false
        )
    }
}

@Composable
private fun StoryLocalVideoPreview(
    file: File,
    modifier: Modifier = Modifier
) {
    var mediaPlayer by remember(file.absolutePath) { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        surface: android.graphics.SurfaceTexture,
                        width: Int,
                        height: Int
                    ) {
                        val player = MediaPlayer().apply {
                            setSurface(android.view.Surface(surface))
                            setDataSource(file.absolutePath)
                            isLooping = true
                            setOnPreparedListener { it.start() }
                            prepareAsync()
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
}
