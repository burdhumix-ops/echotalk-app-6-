package co.znxdnd.echotalk.ui.components

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.SubcomposeAsyncImage
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.ui.theme.AuroraPulseLivingBackground
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.ceil

const val VIEW_ONCE_DURATION_MS = 10_000L

/**
 * Computes remaining countdown milliseconds from an absolute wall-clock [deadlineEpochMs]
 * so recompositions or configuration changes never reset an active View-Once timer.
 */
fun computeViewOnceRemainingMs(
    deadlineEpochMs: Long,
    nowMs: Long = System.currentTimeMillis()
): Long = (deadlineEpochMs - nowMs).coerceIn(0L, VIEW_ONCE_DURATION_MS)

@Composable
fun ViewOnceViewerDialog(
    senderName: String,
    mediaUrl: String? = null,
    onBurned: () -> Unit,
    onDismiss: () -> Unit,
    durationMs: Long = VIEW_ONCE_DURATION_MS
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }

    val safeDurationMs = durationMs.coerceAtLeast(1_000L)
    val deadlineEpochMs = rememberSaveable(mediaUrl, senderName) {
        System.currentTimeMillis() + safeDurationMs
    }
    var remainingMs by remember(deadlineEpochMs) {
        mutableLongStateOf((deadlineEpochMs - System.currentTimeMillis()).coerceIn(0L, safeDurationMs))
    }
    var isBurning by remember { mutableStateOf(false) }
    var hasBurned by rememberSaveable(mediaUrl, senderName) { mutableStateOf(false) }

    fun triggerBurnOnce() {
        if (!hasBurned) {
            hasBurned = true
            haptic.performTelegramMediaDelete(view)
            onBurned()
        }
    }

    LaunchedEffect(Unit) {
        haptic.performTelegramMediaOpen(view)
    }

    LaunchedEffect(deadlineEpochMs) {
        while (true) {
            val left = (deadlineEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
            remainingMs = left
            if (left <= 0L) {
                isBurning = true
                delay(280)
                triggerBurnOnce()
                onDismiss()
                break
            }
            delay(50)
        }
    }

    val secondsLeft = ceil(remainingMs / 1000.0).toInt().coerceAtLeast(0)
    val targetFraction = (remainingMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 80),
        label = "viewOnceCountdown"
    )

    Dialog(
        onDismissRequest = {
            triggerBurnOnce()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            dialogWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        val isAuroraPulse = ThemeManager.colors.isAuroraPulse
        val reducedMotion = EchoAnimations.isMotionReduced()
        val accentColor = MaterialTheme.colorScheme.primary

        AnimatedVisibility(
            visible = !isBurning,
            exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.94f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF05070C))
            ) {
                if (isAuroraPulse) {
                    AuroraPulseLivingBackground(modifier = Modifier.matchParentSize())
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(Color(0xB805070C))
                    )
                }

                // Centered borderless full-screen media (always Fit, never cropped)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(top = 68.dp, bottom = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val hasRealMedia = !mediaUrl.isNullOrBlank() &&
                        (mediaUrl.startsWith("/") ||
                            mediaUrl.startsWith("http") ||
                            mediaUrl.startsWith("content://") ||
                            mediaUrl.startsWith("file://"))

                    if (hasRealMedia) {
                        SubcomposeAsyncImage(
                            model = if (mediaUrl!!.startsWith("/")) File(mediaUrl) else mediaUrl,
                            contentDescription = "View-once media from $senderName",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            loading = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(
                                        color = accentColor,
                                        strokeWidth = 2.5.dp
                                    )
                                }
                            },
                            error = {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_echotalk_logo_1792796066052),
                                    contentDescription = "View-once media unavailable",
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(48.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.ic_echotalk_logo_1792796066052),
                            contentDescription = "View-once media",
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(48.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                }

                // Minimal Top Bar + Integrated Countdown Progress
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f)
                    )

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
                            Surface(
                                shape = CircleShape,
                                color = accentColor.copy(alpha = 0.9f),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "1",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = senderName,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "View once • ${secondsLeft}s",
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.testTag("view_once_timer_label")
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                isBurning = true
                                triggerBurnOnce()
                                onDismiss()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .testTag("view_once_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close view-once media",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // Quiet Bottom Caption
                Text(
                    text = "Disappears when closed",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.56f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp)
                )
            }
        }
    }
}
