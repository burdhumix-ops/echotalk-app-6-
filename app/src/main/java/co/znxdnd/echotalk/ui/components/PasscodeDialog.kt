package co.znxdnd.echotalk.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.auth.FirebaseAuthManager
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
import kotlinx.coroutines.launch

/**
 * Administrative authorization gateway dialog.
 * Verifies role authorization strictly against trusted backend profile state
 * with zero client-side PINs or role self-selection.
 */
@Composable
fun PasscodeDialog(
    onDismiss: () -> Unit,
    onRoleGranted: (String) -> Unit,
    repository: EchoTalkRepository = EchoTalkRepository.getInstance(),
    isCurrentlyUnlocked: Boolean = false,
    serverRole: String = "member"
) {
    val view = LocalView.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var errorMessage by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }

    val authManager = remember(context) { FirebaseAuthManager.getInstance(context) }
    val isSignedIn by authManager.isSignedIn.collectAsState()
    val isPreviewSession by repository.isPreSignInPreviewSession.collectAsState()
    val ownerPreviewSession by repository.ownerPreviewSession.collectAsState()

    val hasVerifiedAdminSession = isCurrentlyUnlocked && (serverRole == "owner" || serverRole == "admin")
    val canChangePasswordInGateway = !isPreviewSession &&
        ownerPreviewSession == null &&
        (hasVerifiedAdminSession || isSignedIn || !repository.resolveCanonicalAccountId().isNullOrBlank())

    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val accentColor = if (isAuroraPulse) AuroraPulseViolet else Color(0xFFE8A5C8)
    val titleColor = if (isAuroraPulse) AuroraPulseInkPrimary else Color.White
    val subtitleColor = if (isAuroraPulse) AuroraPulseInkSecondary else Color(0xFFC4A1B3)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .width(330.dp)
                .wrapContentHeight(),
            shape = RoundedCornerShape(28.dp),
            color = if (isAuroraPulse) auroraGlassColor(AuroraGlassTint.DIALOG) else Color(0xF21A1822),
            border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
            else androidx.compose.foundation.BorderStroke(1.dp, Color(0x33E8A5C8)),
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
                                imageVector = if (hasVerifiedAdminSession) Icons.Default.Shield else Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = if (hasVerifiedAdminSession) "Verified Gateway" else "Admin Verification",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = titleColor
                            )
                            Text(
                                text = if (hasVerifiedAdminSession) {
                                    "Server-verified access active"
                                } else {
                                    "Trusted backend role check"
                                },
                                fontSize = 10.sp,
                                color = subtitleColor
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gateway_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = subtitleColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (!hasVerifiedAdminSession) {
                    Text(
                        text = if (isVerifying) {
                            "Checking server role authorization..."
                        } else {
                            "Administrative and moderation tools require an authenticated account with a server-assigned admin or owner role."
                        },
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = subtitleColor,
                        textAlign = TextAlign.Center
                    )

                    if (errorMessage.isNotEmpty()) {
                        Text(
                            text = errorMessage,
                            fontSize = 11.sp,
                            color = if (isAuroraPulse) Color(0xFFBE123C) else Color(0xFFFB7185),
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                    }

                    Button(
                        enabled = !isVerifying,
                        onClick = {
                            isVerifying = true
                            errorMessage = ""
                            coroutineScope.launch {
                                val result = repository.verifyAndUnlockRoleGateway()
                                isVerifying = false
                                result.onSuccess { verifiedRole ->
                                    view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                                    onRoleGranted(verifiedRole)
                                    onDismiss()
                                }.onFailure { err ->
                                    view.performHapticFeedback(EchoHapticManager.HAPTIC_REJECT)
                                    EchoHapticManager.getInstance(context).performAlertReceived(view)
                                    errorMessage = err.message ?: "Admin or owner account role required."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAuroraPulse) AuroraPulseRoyalBlue else Color(0xFFE8A5C8)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("gateway_verify_role_button")
                    ) {
                        val btnContentTint = if (isAuroraPulse) Color.White else Color(0xFF0F0E17)
                        if (isVerifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = btnContentTint
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = btnContentTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isVerifying) "Verifying..." else "Verify Admin Session",
                            color = btnContentTint,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    Text(
                        text = "Server-verified ${serverRole.uppercase()} privileges are active for this session. Lock to hide all elevated controls immediately.",
                        fontSize = 12.sp,
                        color = subtitleColor,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center
                    )

                    Button(
                        onClick = {
                            view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                            repository.lockRoleGateway()
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAuroraPulse) AuroraPulseRoyalBlue else Color(0xFFE8A5C8)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("gateway_lock_button")
                    ) {
                        val btnContentTint = if (isAuroraPulse) Color.White else Color(0xFF0F0E17)
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = btnContentTint,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Lock & Hide Privileges",
                            color = btnContentTint,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }

                if (canChangePasswordInGateway) {
                    OutlinedButton(
                        enabled = !isVerifying,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            showChangePasswordDialog = true
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            accentColor.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("gateway_change_password_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockReset,
                            contentDescription = null,
                            tint = titleColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_change_password),
                            color = titleColor,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            onDismiss = { showChangePasswordDialog = false },
            onPasswordUpdated = { showChangePasswordDialog = false }
        )
    }
}
