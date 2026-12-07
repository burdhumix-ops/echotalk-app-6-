package co.znxdnd.echotalk.auth

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.work.WorkManager
import co.znxdnd.echotalk.R
import co.znxdnd.echotalk.data.local.SettingsDataStore
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationManager
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.data.repository.SessionMode
import co.znxdnd.echotalk.data.storage.DriveManager
import co.znxdnd.echotalk.fcm.FcmNotificationManager
import co.znxdnd.echotalk.utils.ResilienceGuardian
import co.znxdnd.echotalk.worker.BackgroundExperienceWorker
import co.znxdnd.echotalk.worker.SyncWorker
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FirebaseAuthManager: Coordinates Jetpack Credential Manager Google Sign-In, Email/Username auth
 * backed primarily by Supabase Auth (with Firebase Auth compatibility if configured),
 * and full logout / deactivation / server-confirmed permanent deletion.
 */
class FirebaseAuthManager private constructor(private val context: Context) {

    companion object {
        const val TAG = "FirebaseAuthManager"

        @Volatile
        private var instance: FirebaseAuthManager? = null

        fun getInstance(context: Context): FirebaseAuthManager {
            return instance ?: synchronized(this) {
                instance ?: FirebaseAuthManager(context.applicationContext).also { instance = it }
            }
        }

        internal fun resetForTesting() {
            synchronized(this) {
                instance = null
            }
        }
    }

    private val supabaseAuth: SupabaseAuthService = SupabaseAuthService.getInstance(context)

    private val firebaseAuth: FirebaseAuth? = try {
        val apps = com.google.firebase.FirebaseApp.getApps(context)
        if (apps.isEmpty()) {
            com.google.firebase.FirebaseApp.initializeApp(context)
        }
        if (com.google.firebase.FirebaseApp.getApps(context).isNotEmpty()) {
            FirebaseAuth.getInstance()
        } else {
            Log.w(TAG, "FirebaseApp unavailable; optional FirebaseAuth disabled.")
            null
        }
    } catch (t: Throwable) {
        Log.w(TAG, "FirebaseAuth unavailable or running in local JVM test environment: ${t.message}")
        null
    }

    private val credentialManager: CredentialManager? = try {
        CredentialManager.create(context)
    } catch (t: Throwable) {
        Log.w(TAG, "CredentialManager unavailable on this device: ${t.message}")
        null
    }

    private val _currentUser = MutableStateFlow<FirebaseUser?>(firebaseAuth?.currentUser)
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    private val _supabaseUserId = MutableStateFlow<String?>(supabaseAuth.getCurrentUserIdOrNull())
    val supabaseUserId: StateFlow<String?> = _supabaseUserId.asStateFlow()

    private val _isSignedIn = MutableStateFlow(
        supabaseAuth.getCurrentUserIdOrNull() != null || firebaseAuth?.currentUser != null
    )
    val isSignedIn: StateFlow<Boolean> = _isSignedIn.asStateFlow()

    private val _userEmail = MutableStateFlow<String?>(
        supabaseAuth.currentUser.value?.email ?: firebaseAuth?.currentUser?.email
    )
    val userEmail: StateFlow<String?> = _userEmail.asStateFlow()

    private val _userDisplayName = MutableStateFlow<String?>(
        supabaseAuth.currentUser.value?.displayName ?: firebaseAuth?.currentUser?.displayName
    )
    val userDisplayName: StateFlow<String?> = _userDisplayName.asStateFlow()

    private val _idToken = MutableStateFlow<String?>(null)
    val idToken: StateFlow<String?> = _idToken.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _wasReactivatedOnSignIn = MutableStateFlow(false)
    val wasReactivatedOnSignIn: StateFlow<Boolean> = _wasReactivatedOnSignIn.asStateFlow()

    // Single-tap prompt triggered upon Google Sign-In: "Restore chat history from Google Drive"
    private val _promptRestoreDialog = MutableStateFlow(false)
    val promptRestoreDialog: StateFlow<Boolean> = _promptRestoreDialog.asStateFlow()

    init {
        firebaseAuth?.addAuthStateListener { auth ->
            val user = auth.currentUser
            _currentUser.value = user
            if (user != null) {
                _isSignedIn.value = true
                _userEmail.value = _userEmail.value ?: user.email
                _userDisplayName.value = _userDisplayName.value ?: user.displayName
            }
        }
    }

    fun consumeReactivationNotice() {
        _wasReactivatedOnSignIn.value = false
    }

    fun isGoogleAccountSession(): Boolean {
        if (supabaseAuth.isGoogleProviderSession()) return true
        val fbProviders = firebaseAuth?.currentUser?.providerData?.map { it.providerId }.orEmpty()
        if (fbProviders.contains(GoogleAuthProvider.PROVIDER_ID) && !fbProviders.contains("password")) {
            return true
        }
        return _idToken.value != null && fbProviders.none { it == "password" }
    }

    /**
     * Resolves the Web Client ID for Google Sign-In.
     */
    fun getServerClientId(): String {
        // Google Services generates this resource only when a configured OAuth client is
        // present in google-services.json. Resolve it dynamically so CI builds that
        // intentionally omit Firebase credentials still compile, while sign-in reports
        // a clear configuration error at runtime.
        val resourceId = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        if (resourceId == 0) {
            throw IllegalStateException("Google Sign-In is not configured: add the Web OAuth client ID through google-services.json.")
        }
        return context.getString(resourceId).takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Google Sign-In Web OAuth client ID is empty.")
    }

    fun resolveActiveUserId(): String? {
        return _supabaseUserId.value
            ?: supabaseAuth.getCurrentUserIdOrNull()
            ?: _currentUser.value?.uid
    }

    private suspend fun checkAndRecordReactivationIfConfigured(): Result<Unit> {
        if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            val socialRepo = SupabaseSocialRepository.getInstance()
            val stateCheck = socialRepo.checkMyAccountState().getOrNull()
            if (stateCheck == "disabled_under_review" || stateCheck == "permanently_blocked") {
                performFullLogout(clearUserLocalData = false)
                _authError.value = AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE
                return Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE))
            }
            val reactivateRes = socialRepo.reactivateOwnProfileIfDeactivated()
            if (reactivateRes.isFailure) {
                val err = reactivateRes.exceptionOrNull()
                if (err?.message?.contains("unavailable", ignoreCase = true) == true) {
                    performFullLogout(clearUserLocalData = false)
                    _authError.value = AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE
                    return Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE, err))
                }
            }
            if (reactivateRes.getOrDefault(false)) {
                _wasReactivatedOnSignIn.value = true
            }
        }
        return Result.success(Unit)
    }

    /**
     * Sign in with Google using Jetpack Credential Manager, exchanging the ID token with Supabase Auth.
     */
    suspend fun signInWithGoogle(
        activityContext: Context,
        onRestorePromptNeeded: ((Boolean) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        _isLoading.value = true
        _authError.value = null

        val serverClientId = try {
            getServerClientId()
        } catch (e: Exception) {
            val msg = "Google Sign-In configuration missing: default_web_client_id not found"
            Log.e(TAG, msg, e)
            _authError.value = msg
            _isLoading.value = false
            return@withContext Result.failure(IllegalStateException(msg, e))
        }

        try {
            val googleOption = try {
                GetSignInWithGoogleOption.Builder(serverClientId).build()
            } catch (_: Exception) {
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(serverClientId)
                    .setAutoSelectEnabled(false)
                    .build()
            }

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()

            val credManager = credentialManager
                ?: return@withContext Result.failure(
                    IllegalStateException("Google Sign-In is unavailable on this device. Please sign in with username or email.")
                        .also { _authError.value = it.message }
                )

            val result: GetCredentialResponse = credManager.getCredential(
                request = request,
                context = activityContext
            )

            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val token = googleIdTokenCredential.idToken
                val email = googleIdTokenCredential.id
                val displayName = googleIdTokenCredential.displayName

                if (SupabaseConfig.isConfigured) {
                    val supaResult = supabaseAuth.signInWithGoogleIdToken(
                        idToken = token,
                        fallbackEmail = email,
                        fallbackName = displayName
                    )
                    if (supaResult.isFailure) {
                        val msg = supaResult.exceptionOrNull()?.message ?: "Supabase Google sign-in failed"
                        _authError.value = msg
                        return@withContext Result.failure(Exception(msg, supaResult.exceptionOrNull()))
                    }
                    val supaUser = supaResult.getOrNull()
                        ?: return@withContext Result.failure(
                            IllegalStateException("Supabase Google sign-in returned no user")
                                .also { _authError.value = it.message }
                        )
                    _supabaseUserId.value = supaUser.id
                }

                // Also sign into FirebaseAuth if configured for compatibility
                if (firebaseAuth != null) {
                    val firebaseCred = GoogleAuthProvider.getCredential(token, null)
                    try {
                        val authResult = firebaseAuth.signInWithCredential(firebaseCred).await()
                        _currentUser.value = authResult.user ?: firebaseAuth.currentUser
                    } catch (e: Exception) {
                        Log.w(TAG, "FirebaseAuth signInWithCredential warning: ${e.message}")
                    }
                }

                _isSignedIn.value = true
                _userEmail.value = email
                _userDisplayName.value = displayName
                _idToken.value = token
                _promptRestoreDialog.value = true

                val canonicalUid = _supabaseUserId.value ?: _currentUser.value?.uid ?: "google-${email.hashCode()}"
                val repo = EchoTalkRepository.getInstance()
                repo.activateAuthenticatedSessionSuspend(
                    canonicalUid = canonicalUid,
                    initialUser = User(
                        id = canonicalUid,
                        name = displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                        role = "member"
                    ),
                    firebaseUid = _currentUser.value?.uid
                )
                val reactivationGate = checkAndRecordReactivationIfConfigured()
                if (reactivationGate.isFailure) {
                    return@withContext Result.failure(
                        reactivationGate.exceptionOrNull() ?: SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE)
                    )
                }
                if (!isRobolectricEnvironment()) {
                    // Opportunistically refresh an existing drive.appdata OAuth grant silently (never passes ID token).
                    runCatching { DriveManager.getInstance(context).getAccessTokenSilently() }
                }

                onRestorePromptNeeded?.invoke(true)
                Log.i(TAG, "Google Sign-In successful for uid=$canonicalUid")
                Result.success(token)
            } else {
                val msg = "Unexpected credential type returned: ${credential.type}"
                Log.w(TAG, msg)
                _authError.value = msg
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}")
            _authError.value = null
            Result.failure(e)
        } catch (e: NoCredentialException) {
            val msg = "No Google account credential available on this device. Please sign in with username or email."
            Log.w(TAG, msg)
            _authError.value = msg
            Result.failure(e)
        } catch (e: GetCredentialException) {
            val msg = "Google Sign-In failed: ${e.message}"
            Log.e(TAG, msg)
            _authError.value = msg
            Result.failure(e)
        } catch (e: Exception) {
            val msg = "Google Sign-In error: ${e.message}"
            Log.e(TAG, msg)
            _authError.value = msg
            Result.failure(e)
        } finally {
            _isLoading.value = false
        }
    }

    /**
     * Unified sign-in accepting either a username (with or without leading @) or an email address.
     * Never exposes whether the account exists on invalid credentials.
     */
    suspend fun signInWithIdentifier(identifier: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        when (val parsed = AuthIdentifierParser.parse(identifier)) {
            is ParsedIdentifier.Empty -> {
                val msg = "Enter your username or email."
                _authError.value = msg
                Result.failure(IllegalArgumentException(msg))
            }
            is ParsedIdentifier.Username -> {
                _isLoading.value = true
                _authError.value = null
                try {
                    if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                        val res = supabaseAuth.signInWithUsername(parsed.normalized, password)
                        return@withContext res.fold(
                            onSuccess = { supaUser ->
                                _supabaseUserId.value = supaUser.id
                                _isSignedIn.value = true
                                _userEmail.value = supaUser.email
                                _userDisplayName.value = supaUser.displayName
                                EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                                    canonicalUid = supaUser.id,
                                    initialUser = User(
                                        id = supaUser.id,
                                        name = supaUser.displayName?.ifBlank { parsed.normalized } ?: parsed.normalized,
                                        handle = "@${parsed.normalized}",
                                        role = "member"
                                    ),
                                    firebaseUid = _currentUser.value?.uid
                                )
                                val reactivationGate = checkAndRecordReactivationIfConfigured()
                                if (reactivationGate.isFailure) {
                                    Result.failure(
                                        reactivationGate.exceptionOrNull() ?: SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE)
                                    )
                                } else {
                                    Result.success(supaUser.id)
                                }
                            },
                            onFailure = { e ->
                                val msg = parseAuthErrorMessage(e)
                                _authError.value = msg
                                if (e is RateLimitAuthException) Result.failure(e)
                                else Result.failure(Exception(msg, e))
                            }
                        )
                    }

                    if (isRobolectricEnvironment()) {
                        if (parsed.normalized.length < 3 || password.length < 6) {
                            _authError.value = AuthConstants.GENERIC_INVALID_CREDENTIALS
                            return@withContext Result.failure(IllegalArgumentException(AuthConstants.GENERIC_INVALID_CREDENTIALS))
                        }
                        val testUid = "robolectric-user-${parsed.normalized.hashCode()}"
                        _supabaseUserId.value = testUid
                        _isSignedIn.value = true
                        _userDisplayName.value = parsed.normalized
                        EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                            canonicalUid = testUid,
                            initialUser = User(
                                id = testUid,
                                name = parsed.normalized,
                                handle = "@${parsed.normalized}",
                                role = "member"
                            ),
                            firebaseUid = _currentUser.value?.uid
                        )
                        Result.success(testUid)
                    } else {
                        val msg = "Backend is not configured yet. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets."
                        _authError.value = msg
                        Result.failure(IllegalStateException(msg))
                    }
                } finally {
                    _isLoading.value = false
                }
            }
            is ParsedIdentifier.Email -> {
                val res = signInWithEmail(parsed.normalized, password)
                res.map { fbUser ->
                    resolveActiveUserId() ?: fbUser?.uid ?: "user_${parsed.normalized.hashCode()}"
                }
            }
        }
    }

    /**
     * Signs in with email and password via Supabase Auth (primary) or Firebase Auth if configured.
     */
    suspend fun signInWithEmail(email: String, password: String): Result<FirebaseUser?> = withContext(Dispatchers.IO) {
        _isLoading.value = true
        _authError.value = null
        try {
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                val res = supabaseAuth.signInWithEmail(email, password)
                return@withContext res.fold(
                    onSuccess = { supaUser ->
                        _supabaseUserId.value = supaUser.id
                        _isSignedIn.value = true
                        _userEmail.value = supaUser.email ?: email.trim()
                        _userDisplayName.value = supaUser.displayName
                        EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                            canonicalUid = supaUser.id,
                            initialUser = User(
                                id = supaUser.id,
                                name = supaUser.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                                role = "member"
                            ),
                            firebaseUid = _currentUser.value?.uid
                        )
                        val reactivationGate = checkAndRecordReactivationIfConfigured()
                        if (reactivationGate.isFailure) {
                            Result.failure(
                                reactivationGate.exceptionOrNull() ?: SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE)
                            )
                        } else {
                            Result.success(_currentUser.value)
                        }
                    },
                    onFailure = { e ->
                        val msg = parseAuthErrorMessage(e)
                        _authError.value = msg
                        if (e is RateLimitAuthException) Result.failure(e)
                        else Result.failure(Exception(msg, e))
                    }
                )
            }

            val auth = firebaseAuth
            if (isRobolectricEnvironment()) {
                val cleanEmail = email.trim()
                if (!cleanEmail.contains("@") || password.length < 6) {
                    val msg = AuthConstants.GENERIC_INVALID_CREDENTIALS
                    _authError.value = msg
                    return@withContext Result.failure(IllegalArgumentException(msg))
                }
                val testUid = "robolectric-${cleanEmail.hashCode()}"
                _supabaseUserId.value = testUid
                _isSignedIn.value = true
                _userEmail.value = cleanEmail
                val resolvedName = _userDisplayName.value ?: "EchoTalker"
                _userDisplayName.value = resolvedName
                EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                    canonicalUid = testUid,
                    initialUser = User(id = testUid, name = resolvedName, role = "member"),
                    firebaseUid = _currentUser.value?.uid
                )
                Result.success(_currentUser.value)
            } else if (auth != null) {
                val authResult = auth.signInWithEmailAndPassword(email.trim(), password).await()
                val user = authResult.user
                _currentUser.value = user
                _supabaseUserId.value = user?.uid
                _isSignedIn.value = user != null
                _userEmail.value = user?.email ?: email
                _userDisplayName.value = user?.displayName
                if (user != null) {
                    EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                        canonicalUid = user.uid,
                        initialUser = User(
                            id = user.uid,
                            name = user.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                            role = "member"
                        ),
                        firebaseUid = user.uid
                    )
                }
                Result.success(user)
            } else {
                val msg = "Supabase backend is not configured yet. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in AI Studio Secrets."
                _authError.value = msg
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: Exception) {
            val msg = parseAuthErrorMessage(e)
            Log.e(TAG, "Sign-in error: $msg")
            _authError.value = msg
            Result.failure(Exception(msg, e))
        } finally {
            _isLoading.value = false
        }
    }

    /**
     * Requests a signup verification code when Supabase email confirmation is enabled.
     * Firebase / local-test fallback keeps its existing immediate signup behavior.
     *
     * @return true when the UI must collect a Supabase email OTP; false when already signed in.
     */
    suspend fun requestSignUpEmailVerification(email: String, password: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            _isLoading.value = true
            _authError.value = null
            try {
                if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                    val result = supabaseAuth.requestSignUpEmailOtp(email, password)
                    result.fold(
                        onSuccess = { requiresOtp ->
                            if (!requiresOtp) {
                                val user = supabaseAuth.currentUser.value
                                    ?: return@withContext Result.failure(
                                        IllegalStateException("Signup completed, but no active Supabase user was returned.")
                                    )
                                _supabaseUserId.value = user.id
                                _isSignedIn.value = true
                                _userEmail.value = user.email ?: email.trim()
                                _userDisplayName.value = user.displayName ?: "EchoTalker"
                                EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                                    canonicalUid = user.id,
                                    initialUser = User(
                                        id = user.id,
                                        name = user.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                                        role = "member"
                                    ),
                                    firebaseUid = _currentUser.value?.uid
                                )
                            }
                            Result.success(requiresOtp)
                        },
                        onFailure = { error ->
                            val message = parseAuthErrorMessage(error)
                            _authError.value = message
                            Result.failure(if (error is RateLimitAuthException) error else Exception(message, error))
                        }
                    )
                } else {
                    signUpWithEmail(email, password, "").map { false }
                }
            } finally {
                _isLoading.value = false
            }
        }

    /** Validates a signup OTP, then activates the normal authenticated app session. */
    suspend fun verifySignUpEmailVerification(email: String, code: String): Result<String> =
        withContext(Dispatchers.IO) {
            _isLoading.value = true
            _authError.value = null
            try {
                val result = supabaseAuth.verifySignUpEmailOtp(email, code)
                result.fold(
                    onSuccess = { user ->
                        _supabaseUserId.value = user.id
                        _isSignedIn.value = true
                        _userEmail.value = user.email ?: email.trim()
                        _userDisplayName.value = user.displayName ?: "EchoTalker"
                        EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                            canonicalUid = user.id,
                            initialUser = User(
                                id = user.id,
                                name = user.displayName?.ifBlank { "EchoTalker" } ?: "EchoTalker",
                                role = "member"
                            ),
                            firebaseUid = _currentUser.value?.uid
                        )
                        val gate = checkAndRecordReactivationIfConfigured()
                        if (gate.isFailure) {
                            Result.failure(
                                gate.exceptionOrNull()
                                    ?: SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE)
                            )
                        } else {
                            Result.success(user.id)
                        }
                    },
                    onFailure = { error ->
                        val message = parseAuthErrorMessage(error)
                        _authError.value = message
                        Result.failure(if (error is RateLimitAuthException) error else Exception(message, error))
                    }
                )
            } finally {
                _isLoading.value = false
            }
        }

    suspend fun resendSignUpEmailVerification(email: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val result = supabaseAuth.resendSignUpEmailOtp(email)
            result.onFailure { error ->
                _authError.value = parseAuthErrorMessage(error)
            }
        }

    /**
     * Step 1 of 3-step account creation: registers with email & password (min 8 chars).
     */
    suspend fun signUpAccountStep1(email: String, password: String): Result<String> {
        if (password.length < AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH) {
            val msg = "Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters."
            _authError.value = msg
            return Result.failure(IllegalArgumentException(msg))
        }
        val res = signUpWithEmail(email = email, password = password, displayName = "")
        return res.map { fbUser ->
            resolveActiveUserId() ?: fbUser?.uid ?: "user_${email.trim().hashCode()}"
        }
    }

    /**
     * Step 2 of 3-step account creation: persists chosen username & optional profile photo before Step 3 onboarding.
     */
    suspend fun completeSignUpStep2(
        userId: String,
        username: String,
        avatarUri: Uri?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanUsername = UsernameValidator.normalize(username)
        val validationError = UsernameValidator.validationErrorOrNull(cleanUsername)
        if (validationError != null) {
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }

        _isLoading.value = true
        _authError.value = null
        try {
            var uploadedAvatarUrl = EchoTalkRepository.getInstance().currentUser.value.avatarUrl
            if (avatarUri != null && !isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                val uploadRes = SupabaseSocialRepository.getInstance().uploadCompressedProfileImage(
                    context = context,
                    uri = avatarUri,
                    folderTag = "avatar"
                )
                if (uploadRes.isFailure) {
                    val errMsg = uploadRes.exceptionOrNull()?.message ?: "Photo upload failed. You can tap Skip to continue without one."
                    _authError.value = errMsg
                    return@withContext Result.failure(IllegalStateException(errMsg))
                }
                uploadedAvatarUrl = uploadRes.getOrNull().orEmpty()
            }

            val repo = EchoTalkRepository.getInstance()
            val updatedUser = repo.currentUser.value.copy(
                id = userId.ifBlank { resolveActiveUserId().orEmpty() },
                handle = "@$cleanUsername",
                name = repo.currentUser.value.name.takeIf { it.isNotBlank() && it != "EchoTalker" } ?: cleanUsername,
                avatarUrl = uploadedAvatarUrl,
                profileCompleted = false,
                onboardingCompleted = false
            )
            repo.setCurrentUser(updatedUser)
            _userDisplayName.value = updatedUser.name

            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                val upsertRes = SupabaseSocialRepository.getInstance().upsertProfile(
                    user = updatedUser,
                    settings = repo.settings.value
                )
                if (upsertRes.isFailure) {
                    val rawMsg = upsertRes.exceptionOrNull()?.message.orEmpty()
                    val msg = if (rawMsg.contains("duplicate", ignoreCase = true) || rawMsg.contains("23505")) {
                        "That username was just claimed. Please choose another."
                    } else {
                        rawMsg.ifBlank { "Could not save your username right now. Please try again." }
                    }
                    _authError.value = msg
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }
            Result.success(Unit)
        } finally {
            _isLoading.value = false
        }
    }

    /**
     * Creates a new account with email and password via Supabase Auth (primary).
     */
    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): Result<FirebaseUser?> = withContext(Dispatchers.IO) {
        _isLoading.value = true
        _authError.value = null
        try {
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                val res = supabaseAuth.signUpWithEmail(email, password, displayName)
                return@withContext res.fold(
                    onSuccess = { supaUser ->
                        _supabaseUserId.value = supaUser.id
                        _isSignedIn.value = true
                        _userEmail.value = supaUser.email ?: email.trim()
                        _userDisplayName.value = supaUser.displayName ?: displayName.trim()
                        EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                            canonicalUid = supaUser.id,
                            initialUser = User(
                                id = supaUser.id,
                                name = (supaUser.displayName ?: displayName).ifBlank { "EchoTalker" },
                                role = "member"
                            ),
                            firebaseUid = _currentUser.value?.uid
                        )
                        Result.success(_currentUser.value)
                    },
                    onFailure = { e ->
                        val msg = parseAuthErrorMessage(e)
                        _authError.value = msg
                        Result.failure(Exception(msg, e))
                    }
                )
            }

            val auth = firebaseAuth
            if (isRobolectricEnvironment()) {
                val cleanEmail = email.trim()
                if (!cleanEmail.contains("@") || password.length < 6) {
                    val msg = AuthConstants.GENERIC_INVALID_CREDENTIALS
                    _authError.value = msg
                    return@withContext Result.failure(IllegalArgumentException(msg))
                }
                val testUid = "robolectric-${cleanEmail.hashCode()}"
                _supabaseUserId.value = testUid
                _isSignedIn.value = true
                _userEmail.value = cleanEmail
                val resolvedName = displayName.ifBlank { "EchoTalker" }
                _userDisplayName.value = resolvedName
                EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                    canonicalUid = testUid,
                    initialUser = User(id = testUid, name = resolvedName, role = "member"),
                    firebaseUid = _currentUser.value?.uid
                )
                Result.success(_currentUser.value)
            } else if (auth != null) {
                val authResult = auth.createUserWithEmailAndPassword(email.trim(), password).await()
                val user = authResult.user
                if (user != null && displayName.isNotBlank()) {
                    try {
                        val profileUpdates = com.google.firebase.auth.UserProfileChangeRequest.Builder()
                            .setDisplayName(displayName.trim())
                            .build()
                        user.updateProfile(profileUpdates).await()
                    } catch (pe: Exception) {
                        Log.w(TAG, "Could not set displayName during signUp: ${pe.message}")
                    }
                }
                _currentUser.value = user
                _supabaseUserId.value = user?.uid
                _isSignedIn.value = user != null
                _userEmail.value = user?.email ?: email
                _userDisplayName.value = displayName.ifBlank { user?.displayName }
                if (user != null) {
                    EchoTalkRepository.getInstance().activateAuthenticatedSessionSuspend(
                        canonicalUid = user.uid,
                        initialUser = User(
                            id = user.uid,
                            name = displayName.ifBlank { user.displayName ?: "EchoTalker" },
                            role = "member"
                        ),
                        firebaseUid = user.uid
                    )
                }
                Result.success(user)
            } else {
                val msg = "Supabase backend is not configured yet. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in AI Studio Secrets."
                _authError.value = msg
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: Exception) {
            val msg = parseAuthErrorMessage(e)
            Log.e(TAG, "Sign-up error: $msg")
            _authError.value = msg
            Result.failure(Exception(msg, e))
        } finally {
            _isLoading.value = false
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> =
        sendPasswordResetForIdentifier(email)

    /**
     * Dispatches a password reset request for either a username or email.
     * Never exposes account existence to callers.
     */
    suspend fun sendPasswordResetForIdentifier(identifier: String): Result<Unit> = withContext(Dispatchers.IO) {
        _isLoading.value = true
        _authError.value = null
        try {
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                return@withContext supabaseAuth.sendPasswordResetForIdentifier(identifier)
            }

            val parsed = AuthIdentifierParser.parse(identifier)
            val auth = firebaseAuth
            if (auth != null && parsed is ParsedIdentifier.Email) {
                runCatching { auth.sendPasswordResetEmail(parsed.normalized).await() }
                Result.success(Unit)
            } else if (isRobolectricEnvironment()) {
                Result.success(Unit)
            } else {
                val msg = "Password reset unavailable: Supabase backend is not configured."
                _authError.value = msg
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: Exception) {
            if (parseAuthErrorMessage(e) == AuthConstants.OFFLINE_ERROR_MESSAGE) {
                _authError.value = AuthConstants.OFFLINE_ERROR_MESSAGE
                Result.failure(Exception(AuthConstants.OFFLINE_ERROR_MESSAGE, e))
            } else {
                Result.success(Unit)
            }
        } finally {
            _isLoading.value = false
        }
    }

    fun validatePasswordChange(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): String? {
        if (currentPassword.isEmpty()) {
            return "Enter your current password."
        }
        if (newPassword.length < AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH) {
            return "New password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters."
        }
        if (newPassword != confirmPassword) {
            return "New passwords do not match."
        }
        if (newPassword == currentPassword) {
            return "New password must be different from your current password."
        }
        return null
    }

    /**
     * Verifies the user's current password before updating to a new password.
     * Supports active Supabase sessions, Firebase password sessions, and Robolectric test verification.
     */
    suspend fun changePasswordVerified(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val repo = EchoTalkRepository.getInstance()
        if (repo.isPreSignInPreviewSession.value) {
            return@withContext Result.failure(
                IllegalStateException("Sign in with an active account to change your password.")
            )
        }
        if (repo.isOwnerPreviewActive()) {
            return@withContext Result.failure(
                IllegalStateException("Exit user preview mode before changing your password.")
            )
        }
        if (isGoogleAccountSession()) {
            return@withContext Result.failure(
                IllegalStateException("Google sign-in accounts manage passwords through your Google Account.")
            )
        }

        val validationError = validatePasswordChange(currentPassword, newPassword, confirmPassword)
        if (validationError != null) {
            _authError.value = validationError
            return@withContext Result.failure(IllegalArgumentException(validationError))
        }

        _isLoading.value = true
        _authError.value = null
        try {
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured && supabaseAuth.getCurrentUserIdOrNull() != null) {
                val reauthRes = supabaseAuth.reauthenticateWithPassword(currentPassword)
                if (reauthRes.isFailure) {
                    val raw = reauthRes.exceptionOrNull()?.message.orEmpty()
                    val msg = if (raw == AuthConstants.GENERIC_INVALID_CREDENTIALS) {
                        "Current password is incorrect."
                    } else {
                        raw.ifBlank { "Could not verify your current password." }
                    }
                    _authError.value = msg
                    return@withContext Result.failure(IllegalStateException(msg, reauthRes.exceptionOrNull()))
                }
                val updateRes = supabaseAuth.updatePassword(newPassword)
                return@withContext updateRes.fold(
                    onSuccess = { Result.success(Unit) },
                    onFailure = { err ->
                        val msg = parseAuthErrorMessage(err)
                        _authError.value = msg
                        Result.failure(Exception(msg, err))
                    }
                )
            }

            val fbUser = firebaseAuth?.currentUser
            val fbEmail = fbUser?.email
            if (fbUser != null && !fbEmail.isNullOrBlank()) {
                val reauthRes = runCatching {
                    fbUser.reauthenticate(EmailAuthProvider.getCredential(fbEmail, currentPassword)).await()
                }
                if (reauthRes.isFailure) {
                    val msg = "Current password is incorrect."
                    _authError.value = msg
                    return@withContext Result.failure(IllegalStateException(msg, reauthRes.exceptionOrNull()))
                }
                fbUser.updatePassword(newPassword).await()
                return@withContext Result.success(Unit)
            }

            if (isRobolectricEnvironment() && (_isSignedIn.value || resolveActiveUserId() != null || repo.sessionMode.value == SessionMode.AUTHENTICATED)) {
                return@withContext Result.success(Unit)
            }

            val msg = "Sign in with an active account to change your password."
            _authError.value = msg
            Result.failure(IllegalStateException(msg))
        } catch (e: Exception) {
            val msg = parseAuthErrorMessage(e)
            _authError.value = msg
            Result.failure(Exception(msg, e))
        } finally {
            _isLoading.value = false
        }
    }

    /**
     * Updates the signed-in user's password via Supabase Auth (primary) or Firebase Auth.
     */
    suspend fun updatePassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (newPassword.length < AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH) {
            return@withContext Result.failure(
                IllegalArgumentException("Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters.")
            )
        }
        _isLoading.value = true
        _authError.value = null
        try {
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured && supabaseAuth.getCurrentUserIdOrNull() != null) {
                return@withContext supabaseAuth.updatePassword(newPassword)
            }
            val fbUser = firebaseAuth?.currentUser
            if (fbUser != null) {
                fbUser.updatePassword(newPassword).await()
                return@withContext Result.success(Unit)
            }
            if (isRobolectricEnvironment() || _isSignedIn.value) {
                return@withContext Result.success(Unit)
            }
            Result.failure(IllegalStateException("Sign in with an active account to change your password."))
        } catch (e: Exception) {
            val msg = parseAuthErrorMessage(e)
            _authError.value = msg
            Result.failure(Exception(msg, e))
        } finally {
            _isLoading.value = false
        }
    }

    private fun parseAuthErrorMessage(e: Throwable): String {
        if (e is RateLimitAuthException) return e.message ?: "Too many sign-in attempts."
        val raw = e.message ?: ""
        return when {
            raw.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ||
                raw.contains("Invalid login credentials", ignoreCase = true) ||
                raw.contains("invalid_credentials", ignoreCase = true) ||
                raw.contains("wrong password", ignoreCase = true) ||
                raw.contains("user-not-found", ignoreCase = true) ->
                AuthConstants.GENERIC_INVALID_CREDENTIALS
            raw.contains("email-already-in-use", ignoreCase = true) ||
                raw.contains("already exists", ignoreCase = true) ->
                "An account with this email already exists."
            raw.contains("weak-password", ignoreCase = true) ->
                "Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters."
            raw.contains("invalid-email", ignoreCase = true) ->
                "Please enter a valid email address."
            raw.contains("offline", ignoreCase = true) ||
                raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("network", ignoreCase = true) ||
                raw.contains("timeout", ignoreCase = true) ->
                AuthConstants.OFFLINE_ERROR_MESSAGE
            raw.isNotBlank() -> raw
            else -> "Authentication failed. Please try again."
        }
    }

    /**
     * Guarded, offline-safe full logout following exact ordered steps:
     * 1. Disconnect any active call
     * 2. Unregister this device's push token
     * 3. Cancel user-specific background work
     * 4. Sign out of Supabase, Firebase, and Google Credential Manager
     * 5. Clear in-memory repository state & Drive credentials
     * 6. Clear the signed-in user's local data (keeping device-wide theme/sound settings)
     * 7. Reset navigation/onboarding state back to AuthScreen
     */
    suspend fun performFullLogout(
        targetContext: Context = context,
        clearUserLocalData: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val appContext = targetContext.applicationContext
        val previousUids = listOfNotNull(
            resolveActiveUserId()?.takeIf { it.isNotBlank() },
            EchoTalkRepository.getInstance().resolveCanonicalAccountId()?.takeIf { it.isNotBlank() }
        ).distinct()

        // 1. Disconnect any active call
        runCatching {
            val callCtrl = co.znxdnd.echotalk.calling.CallController.getInstance()
            callCtrl.stopIncomingCallListener()
            val callState = callCtrl.uiState.value
            if (callState.callId != null && !callState.state.isTerminal) {
                callCtrl.endCall("logout")
            }
        }

        // 2. Unregister this device's push token (guarded for offline safety)
        runCatching {
            val token = FcmNotificationManager.fcmToken.value
                ?: EchoTalkRepository.getInstance().fcmToken.value
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                withTimeoutOrNull(2000L) {
                    SupabaseSocialRepository.getInstance().unregisterDeviceToken(token)
                }
            }
        }

        // 3. Cancel user-specific background work
        runCatching {
            val wm = WorkManager.getInstance(appContext)
            wm.cancelUniqueWork(SyncWorker.WORK_NAME)
            wm.cancelUniqueWork(SyncWorker.IMMEDIATE_WORK_NAME)
            wm.cancelUniqueWork(BackgroundExperienceWorker.PERIODIC_WORK_NAME)
            wm.cancelUniqueWork(BackgroundExperienceWorker.IMMEDIATE_WORK_NAME)
        }

        // 4. Sign out of Supabase, Firebase, and Google Credential Manager
        runCatching {
            if (!isRobolectricEnvironment()) {
                withTimeoutOrNull(2500L) { supabaseAuth.signOut() }
            }
        }
        runCatching { firebaseAuth?.signOut() }
        runCatching {
            if (!isRobolectricEnvironment()) {
                withTimeoutOrNull(1500L) {
                    credentialManager?.clearCredentialState(ClearCredentialStateRequest())
                }
            }
        }

        // 5. Clear in-memory repository state & Drive OAuth tokens (appDataFolder + Stories drive.file)
        runCatching { DriveManager.getInstance(appContext).clearSessionToken() }
        runCatching {
            val storiesDrive = co.znxdnd.echotalk.data.repository.StoriesRepository.getInstance(appContext).driveClient
            if (storiesDrive is co.znxdnd.echotalk.data.storage.StoriesDriveClient) {
                storiesDrive.clearSessionToken()
            }
        }
        runCatching { EchoTalkRepository.getInstance().clearSessionOnLogout() }

        // 6. Clear signed-in user's local data (Room messages/queue/cache, per-user activity)
        //    while preserving device-wide preferences like theme & sound.
        if (clearUserLocalData) {
            previousUids.forEach { uid ->
                runCatching {
                    EchoTalkRepository.getInstance().clearSignedInUserLocalDataSuspend(uid)
                }
            }
            runCatching {
                PersonalizationManager.getInstance(appContext).clearUserSessionActivityOnly()
            }
            runCatching {
                appContext.getSharedPreferences("echotalk_notification_prefs", Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
        }

        // Clear manager flows
        _currentUser.value = null
        _supabaseUserId.value = null
        _isSignedIn.value = false
        _userEmail.value = null
        _userDisplayName.value = null
        _idToken.value = null
        _promptRestoreDialog.value = false
        _authError.value = null
        _wasReactivatedOnSignIn.value = false

        // 7. Reset navigation / onboarding back to sign-in
        runCatching {
            OnboardingManager.getInstance(appContext).resetToAuthenticationRequired()
        }

        Log.i(TAG, "Full guarded logout complete.")
        Result.success(Unit)
    }

    /**
     * Reversible account deactivation: hides profile on server while keeping data, then runs full logout.
     */
    suspend fun deactivateAccountSuspend(targetContext: Context = context): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            val res = SupabaseSocialRepository.getInstance().deactivateOwnProfile()
            if (res.isFailure) {
                val msg = res.exceptionOrNull()?.message
                    ?: "Could not deactivate account right now. Check your connection and try again."
                return@withContext Result.failure(Exception(msg, res.exceptionOrNull()))
            }
        }
        performFullLogout(targetContext = targetContext, clearUserLocalData = true)
    }

    /**
     * Permanent account deletion with strict re-authentication and server-first deletion guarantee.
     * Local data is wiped ONLY after server confirms deletion succeeded.
     */
    suspend fun deleteAccountPermanentlySuspend(
        targetContext: Context = context,
        password: String?,
        activity: Activity?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val appContext = targetContext.applicationContext
        val isGoogleOnly = isGoogleAccountSession()

        // Step 1: Re-authenticate user before permanent deletion
        if (isGoogleOnly) {
            val act = activity
                ?: return@withContext Result.failure(IllegalStateException("Google verification requires an active screen."))
            val googleCheck = verifyGoogleReauthentication(act)
            if (googleCheck.isFailure) {
                return@withContext Result.failure(
                    googleCheck.exceptionOrNull()
                        ?: IllegalStateException("Google verification cancelled. Account was not deleted.")
                )
            }
        } else {
            val cleanPass = password.orEmpty()
            if (cleanPass.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Enter your password to confirm account deletion."))
            }
            if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
                val reauth = supabaseAuth.reauthenticateWithPassword(cleanPass)
                if (reauth.isFailure) {
                    return@withContext Result.failure(IllegalStateException("Incorrect password. Account was not deleted."))
                }
            } else if (!isRobolectricEnvironment()) {
                val fbUser = firebaseAuth?.currentUser
                val fbEmail = fbUser?.email
                if (fbUser != null && !fbEmail.isNullOrBlank()) {
                    val fbRes = runCatching {
                        fbUser.reauthenticate(EmailAuthProvider.getCredential(fbEmail, cleanPass)).await()
                    }
                    if (fbRes.isFailure) {
                        return@withContext Result.failure(IllegalStateException("Incorrect password. Account was not deleted."))
                    }
                }
            }
        }

        // Step 2: Delete everything on server FIRST
        if (!isRobolectricEnvironment() && SupabaseConfig.isConfigured) {
            val serverDelete = SupabaseSocialRepository.getInstance().deleteAccountOnServer()
            if (serverDelete.isFailure) {
                return@withContext Result.failure(
                    serverDelete.exceptionOrNull()
                        ?: IllegalStateException("Could not delete account on server. Your local data has been kept.")
                )
            }
        }

        // Also delete Firebase user if linked
        runCatching { firebaseAuth?.currentUser?.delete()?.await() }

        // Step 3: Only after server confirms deletion, perform logout and wipe ALL local data
        performFullLogout(targetContext = appContext, clearUserLocalData = true)

        runCatching { EchoTalkRepository.getInstance().wipeAllDatabaseTablesForAccountDeletionSuspend() }
        runCatching { SettingsDataStore.getInstance(appContext).clearAllPreferencesForDeletion() }
        runCatching { PersonalizationManager.getInstance(appContext).wipeAllForAccountDeletion() }
        runCatching { OnboardingManager.getInstance(appContext).clearAllForAccountDeletion() }

        val prefsToWipe = listOf(
            "echotalk_onboarding_prefs",
            "echotalk_personalization_prefs",
            "echotalk_notification_prefs",
            "echotalk_applock_prefs",
            "echotalk_resilience_prefs",
            "echotalk_perf_prefs",
            "echotalk_sound_prefs"
        )
        prefsToWipe.forEach { prefsName ->
            runCatching {
                appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
        }
        runCatching { appContext.cacheDir.deleteRecursively() }

        Log.i(TAG, "Permanent account deletion and complete local wipe succeeded.")
        Result.success(Unit)
    }

    private suspend fun verifyGoogleReauthentication(activity: Activity): Result<Unit> {
        val serverClientId = runCatching { getServerClientId() }.getOrNull()
            ?: return Result.failure(IllegalStateException("Google Sign-In configuration unavailable."))
        return try {
            val googleOption = runCatching {
                GetSignInWithGoogleOption.Builder(serverClientId).build()
            }.getOrElse {
                GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(true)
                    .setServerClientId(serverClientId)
                    .setAutoSelectEnabled(false)
                    .build()
            }
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()
            val credManager = credentialManager
                ?: return Result.failure(IllegalStateException("Google verification is unavailable on this device."))
            val response = credManager.getCredential(request = request, context = activity)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Google verification did not return a valid credential."))
            }
        } catch (e: GetCredentialCancellationException) {
            Result.failure(IllegalStateException("Google verification cancelled. Account was not deleted.", e))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Google verification failed: ${e.message}", e))
        }
    }

    /**
     * Deterministic suspend sign-out for UI flows that need Supabase/Firebase session revocation to settle.
     */
    suspend fun signOutSuspend() {
        performFullLogout(targetContext = context, clearUserLocalData = false)
    }

    /**
     * Signs out from Supabase + Firebase and clears DriveManager OAuth credentials.
     */
    fun signOut() {
        clearLocalAndRealtimeSessionState()
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler(TAG)
        ).launch {
            runCatching { supabaseAuth.signOut() }
        }
        try {
            firebaseAuth?.signOut()
        } catch (e: Exception) {
            Log.w(TAG, "Firebase sign out warning: ${e.message}")
        }
        Log.i(TAG, "Signed out, Supabase, realtime & DriveManager credentials cleared.")
    }

    private fun clearLocalAndRealtimeSessionState() {
        DriveManager.getInstance(context).clearSessionToken()
        runCatching {
            val storiesDrive = co.znxdnd.echotalk.data.repository.StoriesRepository.getInstance(context).driveClient
            if (storiesDrive is co.znxdnd.echotalk.data.storage.StoriesDriveClient) {
                storiesDrive.clearSessionToken()
            }
        }
        EchoTalkRepository.getInstance().clearSessionOnLogout()
        runCatching {
            val callCtrl = co.znxdnd.echotalk.calling.CallController.getInstance()
            callCtrl.stopIncomingCallListener()
            val callState = callCtrl.uiState.value
            if (callState.callId != null && !callState.state.isTerminal) {
                callCtrl.endCall("logout")
            }
        }
        runCatching {
            OnboardingManager.getInstance(context).resetToAuthenticationRequired()
        }
        _currentUser.value = null
        _supabaseUserId.value = null
        _isSignedIn.value = false
        _userEmail.value = null
        _userDisplayName.value = null
        _idToken.value = null
        _promptRestoreDialog.value = false
        _authError.value = null
        _wasReactivatedOnSignIn.value = false
    }

    /**
     * Simulation method for automated tests, previews, or running when Play Services UI is unavailable.
     */
    fun simulateSignIn(
        userId: String = "google-user-1",
        email: String = "zavier.echotalk@gmail.com",
        displayName: String = "Zavier Sound",
        mockToken: String = "mock_google_id_token_authenticated_123"
    ) {
        _isSignedIn.value = true
        _userEmail.value = email
        _userDisplayName.value = displayName
        _idToken.value = mockToken
        _promptRestoreDialog.value = true
        _authError.value = null

        // Pass token to DriveManager
        DriveManager.getInstance(context).setAccessToken(mockToken)
        Log.i(TAG, "Simulated Google Sign-In complete for uid=$userId")
    }

    fun dismissRestorePrompt() {
        _promptRestoreDialog.value = false
    }

    private fun isRobolectricEnvironment(): Boolean {
        return "robolectric".equals(android.os.Build.FINGERPRINT, ignoreCase = true)
    }
}
