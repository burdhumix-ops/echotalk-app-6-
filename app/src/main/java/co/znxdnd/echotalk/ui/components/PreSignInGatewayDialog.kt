package co.znxdnd.echotalk.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.auroraGlassColor
import co.znxdnd.echotalk.utils.EchoHapticManager

/**
 * Debug-only local UI preview modal.
 * Strictly disabled in release builds and grants zero administrative privileges,
 * zero Room persistence, and zero backend writes.
 */
@Composable
fun PreSignInGatewayDialog(
    onDismiss: () -> Unit,
    onAccessGranted: (userId: String) -> Unit,
    repository: EchoTalkRepository = EchoTalkRepository.getInstance()
) {
    if (!BuildConfig.DEBUG) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val view = LocalView.current
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val accentColor = if (isAuroraPulse) AuroraPulseViolet else Color(0xFFE8A5C8)
    val titleColor = if (isAuroraPulse) AuroraPulseInkPrimary else Color.White
    val subtitleColor = if (isAuroraPulse) AuroraPulseInkSecondary else Color(0xFFC4A1B3)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(332.dp)
                .wrapContentHeight(),
            shape = RoundedCornerShape(28.dp),
            color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.DIALOG) else Color(0xF21A1822),
            border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
            else BorderStroke(1.dp, Color(0x33E8A5C8)),
            tonalElevation = if (isAuroraPulse) 0.dp else 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeveloperMode,
                                contentDescription = "Debug UI Preview",
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Debug UI Preview",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = titleColor
                            )
                            Text(
                                text = "Local sample session • Read-only member",
                                fontSize = 10.sp,
                                color = subtitleColor
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("presignin_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = subtitleColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = "Explore the EchoTalks interface with local sample data in debug mode. No cloud account actions, database persistence, or moderation privileges are active in preview.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = subtitleColor
                )

                Button(
                    onClick = {
                        view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                        val result = repository.enterDebugDemoPreview(isDebugBuild = BuildConfig.DEBUG)
                        result.onSuccess { previewUser ->
                            onAccessGranted(previewUser.id)
                            onDismiss()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAuroraPulse) AuroraPulseRoyalBlue else Color(0xFFE8A5C8)
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("presignin_enter_app_button")
                ) {
                    val btnTint = if (isAuroraPulse) Color.White else Color(0xFF0F0E17)
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = btnTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Enter Debug Preview",
                        color = btnTint,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
