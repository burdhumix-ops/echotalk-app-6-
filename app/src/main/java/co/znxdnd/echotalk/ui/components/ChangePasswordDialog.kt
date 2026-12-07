package co.znxdnd.echotalk.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.auth.PasswordStrengthEvaluator
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkPrimary
import co.znxdnd.echotalk.ui.theme.AuroraPulseInkSecondary
import co.znxdnd.echotalk.ui.theme.AuroraPulseRoyalBlue
import co.znxdnd.echotalk.ui.theme.AuroraPulseViolet
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlinx.coroutines.launch

/**
 * Reusable verified password-change dialog shared by the Access Gateway and Settings.
 * Verifies the user's current password, enforces 8+ character password policy and confirmation
 * match, and keeps the dialog open with inline feedback on error.
 */
@Composable
fun ChangePasswordDialog(
    onDismiss: () -> Unit,
    onPasswordUpdated: () -> Unit = onDismiss,
    isGoogleAccount: Boolean? = null,
    onSubmitPasswordChange: (suspend (currentPassword: String, newPassword: String, confirmPassword: String) -> Result<Unit>)? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val authManager = remember(context) { FirebaseAuthManager.getInstance(context) }

    val resolvedIsGoogleAccount = isGoogleAccount ?: remember(authManager) {
        authManager.isGoogleAccountSession()
    }

    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showCurrentPassword by remember { mutableStateOf(false) }
    var showNewPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isUpdating by remember { mutableStateOf(false) }

    val strength = remember(newPassword) { PasswordStrengthEvaluator.evaluate(newPassword) }

    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    val semanticTokens = remember { ThemeManager.getSemanticTokens() }
    val surfaceColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG)
    val accentColor = if (isAuroraPulse) AuroraPulseViolet else MaterialTheme.colorScheme.primary
    val titleColor = if (isAuroraPulse) AuroraPulseInkPrimary else MaterialTheme.colorScheme.onSurface
    val subtitleColor = if (isAuroraPulse) AuroraPulseInkSecondary else MaterialTheme.colorScheme.onSurfaceVariant
    val primaryBtnColor = if (isAuroraPulse) AuroraPulseRoyalBlue else MaterialTheme.colorScheme.primary
    val primaryBtnContent = if (isAuroraPulse) Color.White else MaterialTheme.colorScheme.onPrimary

    val successToastText = stringResource(R.string.change_password_success)
    val toggleVisibilityCd = stringResource(R.string.cd_toggle_password_visibility)

    fun submit() {
        if (isUpdating) return
        val localValidationError = authManager.validatePasswordChange(
            currentPassword = currentPassword,
            newPassword = newPassword,
            confirmPassword = confirmPassword
        )
        if (localValidationError != null) {
            errorMessage = localValidationError
            runCatching { view.performHapticFeedback(EchoHapticManager.HAPTIC_REJECT) }
            return
        }

        isUpdating = true
        errorMessage = null
        coroutineScope.launch {
            val result = onSubmitPasswordChange?.invoke(currentPassword, newPassword, confirmPassword)
                ?: authManager.changePasswordVerified(
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                    confirmPassword = confirmPassword
                )
            isUpdating = false
            result.onSuccess {
                // Non-essential device feedback must never block the successful account-state callback.
                runCatching { view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM) }
                onPasswordUpdated()
                runCatching { Toast.makeText(context, successToastText, Toast.LENGTH_SHORT).show() }
            }.onFailure { err ->
                runCatching { view.performHapticFeedback(EchoHapticManager.HAPTIC_REJECT) }
                errorMessage = err.message?.takeIf { it.isNotBlank() } ?: "Could not update password."
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isUpdating) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 380.dp)
                .wrapContentHeight()
                .imePadding()
                .testTag("change_password_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = surfaceColor,
            border = if (isAuroraPulse) {
                auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
            } else {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            },
            tonalElevation = if (isAuroraPulse) 0.dp else 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockReset,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.change_password_title),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = titleColor
                            )
                            Text(
                                text = "Account Security",
                                fontSize = 11.sp,
                                color = subtitleColor
                            )
                        }
                    }

                    IconButton(
                        enabled = !isUpdating,
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("change_password_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = subtitleColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (resolvedIsGoogleAccount) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = semanticTokens.info.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, semanticTokens.info.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.change_password_google_notice),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = titleColor,
                            modifier = Modifier
                                .padding(14.dp)
                                .testTag("change_password_google_notice")
                        )
                    }

                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryBtnColor,
                            contentColor = primaryBtnContent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("change_password_cancel_button")
                    ) {
                        Text("Close", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text(
                        text = stringResource(R.string.change_password_subtitle),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = subtitleColor
                    )

                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = {
                            currentPassword = it
                            errorMessage = null
                        },
                        enabled = !isUpdating,
                        label = { Text(stringResource(R.string.change_password_current_label)) },
                        singleLine = true,
                        visualTransformation = if (showCurrentPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = { showCurrentPassword = !showCurrentPassword },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showCurrentPassword) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = toggleVisibilityCd
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_password_current_input")
                    )

                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = {
                            newPassword = it
                            errorMessage = null
                        },
                        enabled = !isUpdating,
                        label = { Text(stringResource(R.string.change_password_new_label)) },
                        singleLine = true,
                        visualTransformation = if (showNewPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = { showNewPassword = !showNewPassword },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showNewPassword) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = toggleVisibilityCd
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_password_new_input")
                    )

                    if (newPassword.isNotEmpty()) {
                        val segmentColor = when (strength.segments) {
                            1 -> semanticTokens.error
                            2 -> semanticTokens.warning
                            3 -> semanticTokens.info
                            4 -> semanticTokens.success
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                repeat(4) { index ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                if (index < strength.segments) {
                                                    segmentColor
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                                }
                                            )
                                    )
                                }
                            }
                            Text(
                                text = if (strength.label.isNotBlank()) {
                                    "${strength.label} • ${strength.hint}"
                                } else {
                                    strength.hint
                                },
                                fontSize = 11.sp,
                                color = if (strength.meetsMinimum) subtitleColor else semanticTokens.error,
                                modifier = Modifier.testTag("change_password_strength_label")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = {
                            confirmPassword = it
                            errorMessage = null
                        },
                        enabled = !isUpdating,
                        label = { Text(stringResource(R.string.change_password_confirm_label)) },
                        singleLine = true,
                        visualTransformation = if (showConfirmPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                submit()
                            }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = { showConfirmPassword = !showConfirmPassword },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (showConfirmPassword) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = toggleVisibilityCd
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("change_password_confirm_input")
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = errorMessage.orEmpty(),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.testTag("change_password_error_text")
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isUpdating,
                            onClick = onDismiss,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("change_password_cancel_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        }

                        Button(
                            enabled = !isUpdating,
                            onClick = { submit() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = primaryBtnColor,
                                contentColor = primaryBtnContent
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .heightIn(min = 48.dp)
                                .testTag("change_password_submit_button")
                        ) {
                            if (isUpdating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = primaryBtnContent
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = stringResource(R.string.change_password_submit),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
