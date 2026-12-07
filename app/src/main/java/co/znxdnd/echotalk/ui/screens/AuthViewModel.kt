package co.znxdnd.echotalk.ui.screens

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import co.znxdnd.echotalk.auth.AuthConstants
import co.znxdnd.echotalk.auth.AuthCooldownCalculator
import co.znxdnd.echotalk.auth.AuthIdentifierParser
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.auth.OnboardingManager
import co.znxdnd.echotalk.auth.OnboardingStep
import co.znxdnd.echotalk.auth.ParsedIdentifier
import co.znxdnd.echotalk.auth.PasswordStrengthEvaluator
import co.znxdnd.echotalk.auth.PasswordStrengthResult
import co.znxdnd.echotalk.auth.RateLimitAuthException
import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AuthScreenMode {
    SIGN_IN,
    CREATE_ACCOUNT
}

data class AuthUiState(
    val mode: AuthScreenMode = AuthScreenMode.SIGN_IN,
    // Sign-in state
    val identifier: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val identifierError: String? = null,
    val passwordError: String? = null,
    val bannerError: String? = null,
    val passwordShakeNonce: Int = 0,
    val failedAttempts: Int = 0,
    val cooldownRemainingSeconds: Int = 0,
    // Create account (Steps 1..3)
    val signUpStep: Int = 1,
    val signUpUid: String = "",
    val signUpEmail: String = "",
    val signUpPassword: String = "",
    val signUpPasswordVisible: Boolean = false,
    val signUpEmailError: String? = null,
    val signUpOtp: String = "",
    val signUpOtpError: String? = null,
    val signUpStatusMessage: String? = null,
    val signUpPasswordError: String? = null,
    val passwordStrength: PasswordStrengthResult = PasswordStrengthEvaluator.evaluate(""),
    val signUpUsername: String = "",
    val signUpUsernameError: String? = null,
    val isCheckingUsername: Boolean = false,
    val isUsernameAvailable: Boolean? = null,
    val usernameSuggestions: List<String> = emptyList(),
    val selectedPhotoUri: Uri? = null,
    // Shared operation state
    val isLoading: Boolean = false,
    val forgotPasswordStatusMessage: String? = null,
    val forgotPasswordIsError: Boolean = false
)

class AuthViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    companion object {
        private const val KEY_MODE = "auth_mode"
        private const val KEY_SIGNUP_STEP = "signup_step"
        private const val KEY_SIGNUP_UID = "signup_uid"
        private const val KEY_SIGNUP_EMAIL = "signup_email"
        private const val KEY_SIGNUP_OTP_PENDING = "signup_otp_pending"
        private const val KEY_SIGNUP_USERNAME = "signup_username"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_COOLDOWN_UNTIL_MS = "cooldown_until_ms"
    }

    private val authManager = FirebaseAuthManager.getInstance(application)
    private val onboardingManager = OnboardingManager.getInstance(application)

    private var usernameCheckJob: Job? = null
    private var cooldownTickerJob: Job? = null

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        val savedCooldownUntil = savedStateHandle.get<Long>(KEY_COOLDOWN_UNTIL_MS) ?: 0L
        val remaining = AuthCooldownCalculator.remainingSeconds(savedCooldownUntil, System.currentTimeMillis())
        if (remaining > 0) {
            _uiState.value = _uiState.value.copy(cooldownRemainingSeconds = remaining)
            startCooldownTicker(savedCooldownUntil)
        }
        val restoredUsername = _uiState.value.signUpUsername
        if (_uiState.value.mode == AuthScreenMode.CREATE_ACCOUNT &&
            _uiState.value.signUpStep == 3 &&
            UsernameValidator.isValid(restoredUsername)
        ) {
            scheduleUsernameAvailabilityCheck(restoredUsername, immediate = true)
        }
    }

    private fun loadInitialState(): AuthUiState {
        val modeName = savedStateHandle.get<String>(KEY_MODE)
        val initialMode = runCatching {
            if (modeName != null) AuthScreenMode.valueOf(modeName) else AuthScreenMode.SIGN_IN
        }.getOrDefault(AuthScreenMode.SIGN_IN)

        val step = (savedStateHandle.get<Int>(KEY_SIGNUP_STEP) ?: 1).coerceIn(1, 3)
        val uid = savedStateHandle.get<String>(KEY_SIGNUP_UID).orEmpty()
        val email = savedStateHandle.get<String>(KEY_SIGNUP_EMAIL).orEmpty()
        val username = savedStateHandle.get<String>(KEY_SIGNUP_USERNAME).orEmpty()
        val failed = (savedStateHandle.get<Int>(KEY_FAILED_ATTEMPTS) ?: 0).coerceAtLeast(0)

        return AuthUiState(
            mode = initialMode,
            signUpStep = if (uid.isBlank() && step == 3) 1 else step,
            signUpUid = uid,
            signUpEmail = email,
            signUpUsername = username,
            failedAttempts = failed
        )
    }

    fun switchMode(mode: AuthScreenMode) {
        if (_uiState.value.isLoading) return
        savedStateHandle[KEY_MODE] = mode.name
        _uiState.value = _uiState.value.copy(
            mode = mode,
            bannerError = null,
            identifierError = null,
            passwordError = null,
            signUpEmailError = null,
            signUpPasswordError = null,
            signUpUsernameError = null
        )
    }

    // -------------------------------------------------------------------------
    // Sign-In Field Updates & Focus-Loss Validation
    // -------------------------------------------------------------------------

    fun onIdentifierChanged(value: String) {
        _uiState.value = _uiState.value.copy(
            identifier = value,
            identifierError = null,
            bannerError = null
        )
    }

    fun onIdentifierFocusLost() {
        val raw = _uiState.value.identifier
        if (raw.isBlank()) return
        val error = when (val parsed = AuthIdentifierParser.parse(raw)) {
            ParsedIdentifier.Empty -> "Enter your username or email"
            is ParsedIdentifier.Username -> {
                if (!UsernameValidator.isValid(parsed.normalized)) {
                    "Enter a valid username (3-20 letters, numbers, dots, underscores)"
                } else null
            }
            is ParsedIdentifier.Email -> {
                if (!AuthIdentifierParser.isValidEmailFormat(parsed.normalized)) {
                    "Enter a valid email address"
                } else null
            }
        }
        _uiState.value = _uiState.value.copy(identifierError = error)
    }

    fun onPasswordChanged(value: String) {
        _uiState.value = _uiState.value.copy(
            password = value,
            passwordError = null,
            bannerError = null
        )
    }

    fun onPasswordFocusLost() {
        val pass = _uiState.value.password
        if (pass.isEmpty()) return
        val error = if (pass.length < 6) "Password must be at least 6 characters" else null
        _uiState.value = _uiState.value.copy(passwordError = error)
    }

    fun togglePasswordVisibility() {
        _uiState.value = _uiState.value.copy(passwordVisible = !_uiState.value.passwordVisible)
    }

    // -------------------------------------------------------------------------
    // Sign-In Submission + Cooldown + Shake
    // -------------------------------------------------------------------------

    fun submitSignIn(onAuthSuccess: (String) -> Unit) {
        val current = _uiState.value
        if (current.isLoading || current.cooldownRemainingSeconds > 0) return

        val parsed = AuthIdentifierParser.parse(current.identifier)
        val idError = when (parsed) {
            ParsedIdentifier.Empty -> "Enter your username or email"
            is ParsedIdentifier.Username -> if (!UsernameValidator.isValid(parsed.normalized)) {
                "Enter a valid username"
            } else null
            is ParsedIdentifier.Email -> if (!AuthIdentifierParser.isValidEmailFormat(parsed.normalized)) {
                "Enter a valid email address"
            } else null
        }
        val passError = if (current.password.isEmpty()) "Enter your password" else null

        if (idError != null || passError != null) {
            _uiState.value = current.copy(
                identifierError = idError,
                passwordError = passError
            )
            return
        }

        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                bannerError = null,
                identifierError = null,
                passwordError = null
            )

            val result = authManager.signInWithIdentifier(current.identifier, current.password)
            result.fold(
                onSuccess = { uid ->
                    savedStateHandle[KEY_FAILED_ATTEMPTS] = 0
                    savedStateHandle[KEY_COOLDOWN_UNTIL_MS] = 0L
                    cooldownTickerJob?.cancel()
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        password = "",
                        failedAttempts = 0,
                        cooldownRemainingSeconds = 0,
                        bannerError = null
                    )
                    onAuthSuccess(uid)
                },
                onFailure = { error ->
                    val now = System.currentTimeMillis()
                    val rateLimit = findRateLimitException(error)
                    val msgText = error.message.orEmpty()
                    val isOffline = msgText.contains("offline", ignoreCase = true)
                    val isConfigOrUnavailable = msgText.contains("not configured", ignoreCase = true) ||
                        msgText.contains("service unavailable", ignoreCase = true)
                    val isEmailNotConfirmed = msgText.contains("confirm your email", ignoreCase = true)
                    if (isOffline || isConfigOrUnavailable) {
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            bannerError = msgText.ifBlank { AuthConstants.OFFLINE_ERROR_MESSAGE }
                        )
                    } else if (rateLimit != null) {
                        val deadline = AuthCooldownCalculator.nextCooldownDeadline(
                            consecutiveFailures = AuthConstants.MAX_FAILED_SIGNIN_ATTEMPTS,
                            nowMs = now,
                            explicitRetryAfterSeconds = rateLimit.retryAfterSeconds
                        )
                        savedStateHandle[KEY_COOLDOWN_UNTIL_MS] = deadline
                        startCooldownTicker(deadline)
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            passwordShakeNonce = _uiState.value.passwordShakeNonce + 1,
                            bannerError = "Too many failed attempts. Try again in ${rateLimit.retryAfterSeconds}s."
                        )
                    } else {
                        val nextFailures = _uiState.value.failedAttempts + 1
                        savedStateHandle[KEY_FAILED_ATTEMPTS] = nextFailures
                        val deadline = AuthCooldownCalculator.nextCooldownDeadline(nextFailures, now)
                        if (deadline > now) {
                            savedStateHandle[KEY_COOLDOWN_UNTIL_MS] = deadline
                            startCooldownTicker(deadline)
                        }
                        val remaining = AuthCooldownCalculator.remainingSeconds(deadline, now)
                        val msg = when {
                            remaining > 0 -> "Too many failed attempts. Try again in ${remaining}s."
                            isEmailNotConfirmed -> msgText
                            else -> AuthConstants.GENERIC_INVALID_CREDENTIALS
                        }
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            failedAttempts = nextFailures,
                            cooldownRemainingSeconds = remaining,
                            passwordShakeNonce = _uiState.value.passwordShakeNonce + 1,
                            bannerError = msg
                        )
                    }
                }
            )
        }
    }

    fun signInWithGoogle(activity: Activity?, onAuthSuccess: (String) -> Unit) {
        val current = _uiState.value
        if (current.isLoading) return
        if (activity == null) {
            _uiState.value = current.copy(bannerError = "Google Sign-In requires an active window.")
            return
        }
        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
            val result = authManager.signInWithGoogle(activity)
            result.fold(
                onSuccess = {
                    val uid = authManager.resolveActiveUserId()
                        ?: authManager.currentUser.value?.uid
                        ?: "user_google"
                    _uiState.value = _uiState.value.copy(isLoading = false, bannerError = null)
                    onAuthSuccess(uid)
                },
                onFailure = { err ->
                    val cancelled = err is androidx.credentials.exceptions.GetCredentialCancellationException
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        bannerError = if (cancelled) null else (err.message ?: "Google Sign-In failed.")
                    )
                }
            )
        }
    }

    fun requestPasswordReset(identifier: String, onComplete: () -> Unit = {}) {
        if (_uiState.value.isLoading) return
        val clean = identifier.trim()
        if (clean.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                forgotPasswordStatusMessage = "Enter your username or email.",
                forgotPasswordIsError = true
            )
            return
        }
        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = _uiState.value.copy(
                forgotPasswordStatusMessage = AuthConstants.OFFLINE_ERROR_MESSAGE,
                forgotPasswordIsError = true
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                forgotPasswordStatusMessage = null,
                forgotPasswordIsError = false
            )
            val res = authManager.sendPasswordResetForIdentifier(clean)
            if (res.isFailure && res.exceptionOrNull()?.message == AuthConstants.OFFLINE_ERROR_MESSAGE) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    forgotPasswordStatusMessage = AuthConstants.OFFLINE_ERROR_MESSAGE,
                    forgotPasswordIsError = true
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    forgotPasswordStatusMessage = AuthConstants.FORGOT_PASSWORD_GENERIC_MESSAGE,
                    forgotPasswordIsError = false
                )
                onComplete()
            }
        }
    }

    fun clearForgotPasswordStatus() {
        _uiState.value = _uiState.value.copy(
            forgotPasswordStatusMessage = null,
            forgotPasswordIsError = false
        )
    }

    // -------------------------------------------------------------------------
    // Create Account (Steps 1, 2, 3)
    // -------------------------------------------------------------------------

    fun onSignUpEmailChanged(value: String) {
        val previousEmail = _uiState.value.signUpEmail.trim()
        if (previousEmail.isNotBlank() && !previousEmail.equals(value.trim(), ignoreCase = true)) {
            savedStateHandle[KEY_SIGNUP_OTP_PENDING] = false
        }
        savedStateHandle[KEY_SIGNUP_EMAIL] = value.trim()
        _uiState.value = _uiState.value.copy(
            signUpEmail = value,
            signUpEmailError = null,
            signUpOtpError = null,
            signUpStatusMessage = null,
            bannerError = null
        )
    }

    fun onSignUpOtpChanged(value: String) {
        val digits = value.filter(Char::isDigit).take(6)
        _uiState.value = _uiState.value.copy(
            signUpOtp = digits,
            signUpOtpError = null,
            signUpStatusMessage = null,
            bannerError = null
        )
    }

    fun onSignUpEmailFocusLost() {
        val email = _uiState.value.signUpEmail.trim()
        if (email.isEmpty()) return
        val err = if (!AuthIdentifierParser.isValidEmailFormat(email)) {
            "Enter a valid email address"
        } else null
        _uiState.value = _uiState.value.copy(signUpEmailError = err)
    }

    fun onSignUpPasswordChanged(value: String) {
        _uiState.value = _uiState.value.copy(
            signUpPassword = value,
            signUpPasswordError = null,
            bannerError = null,
            passwordStrength = PasswordStrengthEvaluator.evaluate(value)
        )
    }

    fun onSignUpPasswordFocusLost() {
        val pass = _uiState.value.signUpPassword
        if (pass.isEmpty()) return
        val err = if (pass.length < AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH) {
            "Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters"
        } else null
        _uiState.value = _uiState.value.copy(signUpPasswordError = err)
    }

    fun toggleSignUpPasswordVisibility() {
        _uiState.value = _uiState.value.copy(signUpPasswordVisible = !_uiState.value.signUpPasswordVisible)
    }

    fun submitCreateAccountStep1() {
        val current = _uiState.value
        if (current.isLoading) return

        val cleanEmail = current.signUpEmail.trim()
        val emailErr = if (!AuthIdentifierParser.isValidEmailFormat(cleanEmail)) {
            "Enter a valid email address"
        } else null
        val passErr = if (current.signUpPassword.length < AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH) {
            "Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters"
        } else null

        if (emailErr != null || passErr != null) {
            _uiState.value = current.copy(
                signUpEmailError = emailErr,
                signUpPasswordError = passErr
            )
            return
        }

        // A user who backed out of the OTP screen can request the code again
        // without attempting to create the same account a second time.
        val pendingEmail = savedStateHandle.get<Boolean>(KEY_SIGNUP_OTP_PENDING) == true
        if (pendingEmail) {
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
                val resend = authManager.resendSignUpEmailVerification(cleanEmail)
                resend.fold(
                    onSuccess = {
                        savedStateHandle[KEY_SIGNUP_STEP] = 2
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            signUpStep = 2,
                            signUpOtp = "",
                            signUpOtpError = null,
                            signUpStatusMessage = "A new verification code has been sent to $cleanEmail."
                        )
                    },
                    onFailure = { err ->
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            bannerError = err.message ?: "Could not resend the verification code."
                        )
                    }
                )
            }
            return
        }

        // If this account already has a verified session, resume the profile step.
        val activeUid = authManager.resolveActiveUserId()
        if (current.signUpUid.isNotBlank() && activeUid == current.signUpUid) {
            savedStateHandle[KEY_SIGNUP_STEP] = 3
            _uiState.value = current.copy(signUpStep = 3, bannerError = null)
            return
        }

        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
            val result = authManager.requestSignUpEmailVerification(cleanEmail, current.signUpPassword)
            result.fold(
                onSuccess = { requiresOtp ->
                    if (requiresOtp) {
                        savedStateHandle[KEY_SIGNUP_EMAIL] = cleanEmail
                        savedStateHandle[KEY_SIGNUP_OTP_PENDING] = true
                        savedStateHandle[KEY_SIGNUP_STEP] = 2
                        _uiState.value = _uiState.value.copy(
                            isLoading = false,
                            signUpEmail = cleanEmail,
                            signUpOtp = "",
                            signUpOtpError = null,
                            signUpStatusMessage = "We sent a six-digit verification code to $cleanEmail.",
                            signUpStep = 2,
                            bannerError = null
                        )
                    } else {
                        val uid = authManager.resolveActiveUserId().orEmpty()
                        if (uid.isBlank()) {
                            _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                bannerError = "Account creation completed without an active session. Please try again."
                            )
                        } else {
                            savedStateHandle[KEY_SIGNUP_UID] = uid
                            savedStateHandle[KEY_SIGNUP_OTP_PENDING] = false
                            savedStateHandle[KEY_SIGNUP_STEP] = 3
                            _uiState.value = _uiState.value.copy(
                                isLoading = false,
                                signUpUid = uid,
                                signUpEmail = cleanEmail,
                                signUpStep = 3,
                                bannerError = null
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        bannerError = err.message ?: "Could not create account."
                    )
                }
            )
        }
    }

    fun submitSignUpEmailOtp() {
        val current = _uiState.value
        if (current.isLoading) return
        val code = current.signUpOtp.trim()
        val codeError = if (code.length != 6) "Enter the six-digit code from your email." else null
        if (codeError != null) {
            _uiState.value = current.copy(signUpOtpError = codeError)
            return
        }
        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
            val result = authManager.verifySignUpEmailVerification(current.signUpEmail, code)
            result.fold(
                onSuccess = { uid ->
                    savedStateHandle[KEY_SIGNUP_UID] = uid
                    savedStateHandle[KEY_SIGNUP_OTP_PENDING] = false
                    savedStateHandle[KEY_SIGNUP_STEP] = 3
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        signUpUid = uid,
                        signUpStep = 3,
                        signUpOtp = "",
                        signUpOtpError = null,
                        signUpStatusMessage = null,
                        bannerError = null
                    )
                    val username = _uiState.value.signUpUsername
                    if (UsernameValidator.isValid(username)) {
                        scheduleUsernameAvailabilityCheck(username, immediate = true)
                    }
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        signUpOtpError = if (err.message?.contains("token", ignoreCase = true) == true ||
                            err.message?.contains("code", ignoreCase = true) == true
                        ) "That code is incorrect or expired. Check it and try again." else null,
                        bannerError = err.message ?: "Could not verify your email address."
                    )
                }
            )
        }
    }

    fun resendSignUpEmailOtp() {
        val current = _uiState.value
        if (current.isLoading) return
        val email = current.signUpEmail.trim()
        if (!AuthIdentifierParser.isValidEmailFormat(email)) {
            _uiState.value = current.copy(bannerError = "Enter a valid email address first.")
            return
        }
        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
            authManager.resendSignUpEmailVerification(email).fold(
                onSuccess = {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        signUpOtp = "",
                        signUpOtpError = null,
                        signUpStatusMessage = "A new verification code has been sent to $email."
                    )
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        bannerError = err.message ?: "Could not resend the verification code."
                    )
                }
            )
        }
    }

    fun onSignUpUsernameChanged(value: String) {
        val normalized = value.removePrefix("@").lowercase()
        savedStateHandle[KEY_SIGNUP_USERNAME] = normalized
        usernameCheckJob?.cancel()
        if (UsernameValidator.isReserved(normalized)) {
            _uiState.value = _uiState.value.copy(
                signUpUsername = normalized,
                signUpUsernameError = UsernameValidator.RESERVED_OWNER_ERROR,
                isUsernameAvailable = false,
                isCheckingUsername = false,
                usernameSuggestions = UsernameValidator.suggestAlternatives(normalized),
                bannerError = null
            )
            return
        }
        _uiState.value = _uiState.value.copy(
            signUpUsername = normalized,
            signUpUsernameError = null,
            isUsernameAvailable = null,
            isCheckingUsername = false,
            usernameSuggestions = emptyList(),
            bannerError = null
        )

        if (UsernameValidator.isValid(normalized)) {
            scheduleUsernameAvailabilityCheck(normalized, immediate = false)
        }
    }

    fun onSignUpUsernameFocusLost() {
        val username = _uiState.value.signUpUsername
        if (username.isEmpty()) return
        val err = UsernameValidator.validationErrorOrNull(username)
        if (err != null) {
            _uiState.value = _uiState.value.copy(signUpUsernameError = err)
        }
    }

    fun selectSuggestedUsername(suggestion: String) {
        onSignUpUsernameChanged(suggestion)
    }

    fun onPhotoSelected(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedPhotoUri = uri, bannerError = null)
    }

    fun clearSelectedPhoto() {
        _uiState.value = _uiState.value.copy(selectedPhotoUri = null, bannerError = null)
    }

    fun stepBackInSignUp() {
        val current = _uiState.value
        if (current.isLoading) return
        if (current.signUpStep == 2) {
            // Keep the pending request marker so Continue resends the code instead
            // of trying to register the same email again.
            savedStateHandle[KEY_SIGNUP_STEP] = 1
            _uiState.value = current.copy(signUpStep = 1, bannerError = null, signUpStatusMessage = null)
        } else if (current.signUpStep == 3) {
            savedStateHandle[KEY_SIGNUP_STEP] = 1
            _uiState.value = current.copy(signUpStep = 1, bannerError = null)
        } else {
            switchMode(AuthScreenMode.SIGN_IN)
        }
    }

    fun submitCreateAccountStep2(skipPhoto: Boolean, onHandOffToOnboarding: (String) -> Unit) {
        val current = _uiState.value
        if (current.isLoading) return

        val normalized = UsernameValidator.normalize(current.signUpUsername)
        val validationError = UsernameValidator.validationErrorOrNull(normalized)
        if (validationError != null) {
            _uiState.value = current.copy(signUpUsernameError = validationError)
            return
        }

        if (current.isUsernameAvailable == false) {
            _uiState.value = current.copy(signUpUsernameError = "Username is taken. Choose another or pick a suggestion.")
            return
        }

        if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            _uiState.value = current.copy(bannerError = AuthConstants.OFFLINE_ERROR_MESSAGE)
            return
        }

        val effectiveUid = current.signUpUid.ifBlank { authManager.resolveActiveUserId().orEmpty() }
        if (effectiveUid.isBlank()) {
            savedStateHandle[KEY_SIGNUP_STEP] = 1
            _uiState.value = current.copy(
                signUpStep = 1,
                bannerError = "Complete Step 1 first."
            )
            return
        }

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, bannerError = null)
            // Verify availability one last time before committing if still unknown
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured && current.isUsernameAvailable == null) {
                val availRes = SupabaseSocialRepository.getInstance()
                    .checkUsernameAvailability(normalized, effectiveUid)
                if (availRes.getOrNull() == false) {
                    val suggestions = findAvailableSuggestions(normalized, effectiveUid)
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isUsernameAvailable = false,
                        signUpUsernameError = "Username is already taken",
                        usernameSuggestions = suggestions
                    )
                    return@launch
                }
            }

            val photoToUpload = if (skipPhoto) null else current.selectedPhotoUri
            val res = authManager.completeSignUpStep2(
                userId = effectiveUid,
                username = normalized,
                avatarUri = photoToUpload
            )
            res.fold(
                onSuccess = {
                    savedStateHandle[KEY_SIGNUP_STEP] = 3
                    // Hand off seamlessly to existing OnboardingManager / OnboardingViewModel / OnboardingScreen
                    onboardingManager.setLocalProfileCompleted(effectiveUid, true)
                    onboardingManager.saveProgress(effectiveUid, OnboardingStep.BASIC_PROFILE)
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        signUpStep = 3,
                        signUpPassword = "",
                        password = "",
                        bannerError = null
                    )
                    onHandOffToOnboarding(effectiveUid)
                },
                onFailure = { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        bannerError = err.message ?: "Could not save profile step."
                    )
                }
            )
        }
    }

    private fun scheduleUsernameAvailabilityCheck(username: String, immediate: Boolean) {
        usernameCheckJob?.cancel()
        usernameCheckJob = viewModelScope.launch {
            if (!immediate) {
                delay(AuthConstants.USERNAME_DEBOUNCE_MS)
            }
            if (_uiState.value.signUpUsername != username) return@launch
            if (!isNetworkConnected() && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                _uiState.value = _uiState.value.copy(
                    isCheckingUsername = false,
                    isUsernameAvailable = null
                )
                return@launch
            }

            _uiState.value = _uiState.value.copy(isCheckingUsername = true)
            val uid = _uiState.value.signUpUid.ifBlank { authManager.resolveActiveUserId() }
            val result = if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                SupabaseSocialRepository.getInstance().checkUsernameAvailability(username, uid)
            } else {
                Result.success(true)
            }

            if (_uiState.value.signUpUsername != username) return@launch
            result.fold(
                onSuccess = { available ->
                    val suggestions = if (!available) {
                        findAvailableSuggestions(username, uid)
                    } else emptyList()
                    _uiState.value = _uiState.value.copy(
                        isCheckingUsername = false,
                        isUsernameAvailable = available,
                        signUpUsernameError = if (available) null else "Username is already taken",
                        usernameSuggestions = suggestions
                    )
                },
                onFailure = {
                    _uiState.value = _uiState.value.copy(
                        isCheckingUsername = false,
                        isUsernameAvailable = null
                    )
                }
            )
        }
    }

    private suspend fun findAvailableSuggestions(baseUsername: String, currentUserId: String?): List<String> {
        val candidates = UsernameValidator.suggestAlternatives(baseUsername)
        if (isRobolectricEnvironment() || !SupabaseConfig.isConfigured) {
            return candidates.take(3)
        }
        val repo = SupabaseSocialRepository.getInstance()
        val available = mutableListOf<String>()
        for (candidate in candidates) {
            if (available.size >= 3) break
            val check = repo.checkUsernameAvailability(candidate, currentUserId)
            if (check.getOrDefault(false)) {
                available.add(candidate)
            }
        }
        return if (available.isEmpty()) candidates.take(3) else available
    }

    private fun startCooldownTicker(deadlineMs: Long) {
        cooldownTickerJob?.cancel()
        cooldownTickerJob = viewModelScope.launch {
            while (true) {
                val remaining = AuthCooldownCalculator.remainingSeconds(deadlineMs, System.currentTimeMillis())
                _uiState.value = _uiState.value.copy(cooldownRemainingSeconds = remaining)
                if (remaining <= 0) {
                    savedStateHandle[KEY_COOLDOWN_UNTIL_MS] = 0L
                    savedStateHandle[KEY_FAILED_ATTEMPTS] = 0
                    _uiState.value = _uiState.value.copy(
                        failedAttempts = 0,
                        cooldownRemainingSeconds = 0
                    )
                    break
                }
                delay(1000L)
            }
        }
    }

    private fun findRateLimitException(throwable: Throwable?): RateLimitAuthException? {
        var cur = throwable
        while (cur != null) {
            if (cur is RateLimitAuthException) return cur
            cur = cur.cause
        }
        return null
    }

    private fun isNetworkConnected(): Boolean {
        return try {
            val cm = getApplication<Application>()
                .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    private fun isRobolectricEnvironment(): Boolean {
        return "robolectric".equals(Build.FINGERPRINT, ignoreCase = true)
    }
}
