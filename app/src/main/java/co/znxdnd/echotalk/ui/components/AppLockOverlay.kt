package co.znxdnd.echotalk.ui.components

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.security.AppLockManager
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.AuroraPulseLivingBackground
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.ui.theme.echoScaffoldContainerColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Full-screen Material 3 Privacy PIN lock overlay shown when App Lock is enabled.
 * Consumes system Back presses cleanly so the protected app cannot be bypassed.
 */
@Composable
fun AppLockScreenOverlay(
    appLockManager: AppLockManager,
    userName: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val expectedLength by appLockManager.pinLength.collectAsState()
    val lockoutUntilMs by appLockManager.lockoutUntilMs.collectAsState()

    var enteredPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var remainingCooldownSec by remember { mutableIntStateOf(0) }
    val shakeOffset = remember { Animatable(0f) }

    // Block back navigation while app is locked
    BackHandler(enabled = true) { }

    LaunchedEffect(lockoutUntilMs) {
        while (true) {
            val now = System.currentTimeMillis()
            if (lockoutUntilMs > now) {
                remainingCooldownSec = (((lockoutUntilMs - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
                delay(500L)
            } else {
                remainingCooldownSec = 0
                break
            }
        }
    }

    fun triggerErrorShake() {
        scope.launch {
            listOf(-18f, 18f, -12f, 12f, -6f, 0f).forEach { target ->
                shakeOffset.animateTo(target, animationSpec = tween(42))
            }
        }
    }

    fun submitDigit(digit: Char) {
        if (remainingCooldownSec > 0) return
        if (enteredPin.length >= expectedLength) return
        EchoHapticManager.getInstance(context).performPixelTick(view)
        val next = enteredPin + digit
        enteredPin = next
        errorMessage = null

        if (next.length == expectedLength) {
            when (val res = appLockManager.verifyPin(next)) {
                is AppLockManager.PinVerifyResult.Success -> {
                    view.performHapticFeedback(EchoHapticManager.HAPTIC_CONFIRM)
                    enteredPin = ""
                    errorMessage = null
                }
                is AppLockManager.PinVerifyResult.WrongPin -> {
                    EchoHapticManager.getInstance(context).performAlertReceived(view)
                    enteredPin = ""
                    errorMessage = context.getString(
                        R.string.app_lock_wrong_pin,
                        res.remainingAttempts
                    )
                    triggerErrorShake()
                }
                is AppLockManager.PinVerifyResult.LockedOut -> {
                    EchoHapticManager.getInstance(context).performAlertReceived(view)
                    enteredPin = ""
                    remainingCooldownSec = res.secondsRemaining
                    errorMessage = context.getString(
                        R.string.app_lock_cooldown,
                        res.secondsRemaining
                    )
                    triggerErrorShake()
                }
            }
        }
    }

    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("pin_lock_overlay")
    ) {
        if (isAuroraPulse) {
            AuroraPulseLivingBackground(modifier = Modifier.matchParentSize())
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = echoScaffoldContainerColor()
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top lock badge & title
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 18.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = stringResource(R.string.app_lock_title),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.app_lock_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Text(
                    text = if (userName.isNotBlank()) {
                        stringResource(R.string.app_lock_subtitle_user, userName)
                    } else {
                        stringResource(R.string.app_lock_subtitle)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                // PIN Dots Indicator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) }
                ) {
                    repeat(expectedLength) { index ->
                        val filled = index < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                        )
                    }
                }

                val statusText = when {
                    remainingCooldownSec > 0 -> stringResource(R.string.app_lock_cooldown, remainingCooldownSec)
                    else -> errorMessage
                }
                if (!statusText.isNullOrBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .testTag("pin_error_text")
                    )
                } else {
                    Spacer(modifier = Modifier.height(22.dp))
                }
            }

            // Keypad Grid (>= 56dp targets for comfortable reach & accessibility)
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .padding(bottom = 12.dp)
            ) {
                val rows = listOf(
                    listOf('1', '2', '3'),
                    listOf('4', '5', '6'),
                    listOf('7', '8', '9')
                )
                rows.forEach { rowDigits ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        rowDigits.forEach { digit ->
                            PinKeypadDigitButton(
                                digit = digit,
                                enabled = remainingCooldownSec <= 0,
                                onClick = { submitDigit(digit) }
                            )
                        }
                    }
                }

                // Bottom Row: Clear, 0, Backspace
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enteredPin.isNotEmpty()) {
                                EchoHapticManager.getInstance(context).performPixelTick(view)
                                enteredPin = ""
                                errorMessage = null
                            }
                            .testTag("pin_clear"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.action_clear),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (enteredPin.isNotEmpty()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }

                    PinKeypadDigitButton(
                        digit = '0',
                        enabled = remainingCooldownSec <= 0,
                        onClick = { submitDigit('0') }
                    )

                    IconButton(
                        onClick = {
                            if (enteredPin.isNotEmpty()) {
                                EchoHapticManager.getInstance(context).performPixelTick(view)
                                enteredPin = enteredPin.dropLast(1)
                            }
                        },
                        enabled = enteredPin.isNotEmpty(),
                        modifier = Modifier
                            .size(64.dp)
                            .testTag("pin_backspace")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = stringResource(R.string.app_lock_backspace),
                            tint = if (enteredPin.isNotEmpty()) MaterialTheme.colorScheme.onBackground
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun PinKeypadDigitButton(
    digit: Char,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val isAuroraPulse = ThemeManager.colors.isAuroraPulse
    Surface(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = "PIN digit $digit" }
            .testTag("pin_digit_$digit"),
        shape = CircleShape,
        color = echoAdaptiveSurfaceColor(AuroraGlassTint.CYAN, MaterialTheme.colorScheme.surfaceVariant),
        border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.CYAN) else null,
        tonalElevation = if (isAuroraPulse) 0.dp else 2.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit.toString(),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        }
    }
}

/**
 * Interactive Settings dialog to create, update, or remove the client-side Privacy App Lock PIN.
 */
@Composable
fun ConfigurePrivacyPinDialog(
    isPinCurrentlyEnabled: Boolean,
    onVerifyCurrentPin: (String) -> Boolean,
    onSaveNewPin: (String) -> Unit,
    onDisablePin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG, AlertDialogDefaults.containerColor),
        icon = {
            Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = if (isPinCurrentlyEnabled) {
                    stringResource(R.string.app_lock_manage_title)
                } else {
                    stringResource(R.string.app_lock_setup_title)
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.app_lock_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isPinCurrentlyEnabled) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { input ->
                            if (input.length <= AppLockManager.MAX_PIN_LENGTH && input.all { it.isDigit() }) {
                                currentPin = input
                                errorText = null
                            }
                        },
                        label = { Text(stringResource(R.string.app_lock_current_pin)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_current_input")
                    )
                }

                OutlinedTextField(
                    value = newPin,
                    onValueChange = { input ->
                        if (input.length <= AppLockManager.MAX_PIN_LENGTH && input.all { it.isDigit() }) {
                            newPin = input
                            errorText = null
                        }
                    },
                    label = { Text(stringResource(R.string.app_lock_new_pin)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_new_input")
                )

                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { input ->
                        if (input.length <= AppLockManager.MAX_PIN_LENGTH && input.all { it.isDigit() }) {
                            confirmPin = input
                            errorText = null
                        }
                    },
                    label = { Text(stringResource(R.string.app_lock_confirm_pin)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_confirm_input")
                )

                if (!errorText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                if (isPinCurrentlyEnabled) {
                    OutlinedButton(
                        onClick = {
                            if (!onVerifyCurrentPin(currentPin)) {
                                errorText = "Enter your current PIN first to disable App Lock."
                            } else {
                                onDisablePin(currentPin)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pin_disable_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.app_lock_disable_action))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isPinCurrentlyEnabled && !onVerifyCurrentPin(currentPin)) {
                        errorText = "Current PIN does not match."
                        return@Button
                    }
                    if (newPin.length !in AppLockManager.MIN_PIN_LENGTH..AppLockManager.MAX_PIN_LENGTH) {
                        errorText = "PIN must be 4 to 6 digits."
                        return@Button
                    }
                    if (newPin != confirmPin) {
                        errorText = "New PIN confirmation does not match."
                        return@Button
                    }
                    onSaveNewPin(newPin)
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("pin_save_btn")
            ) {
                Text(stringResource(R.string.app_lock_save_action))
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
