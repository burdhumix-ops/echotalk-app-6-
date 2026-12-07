package co.znxdnd.echotalk.data.remote

import android.content.Context
import android.util.Log
import co.znxdnd.echotalk.auth.AuthConstants
import co.znxdnd.echotalk.auth.AuthIdentifierParser
import co.znxdnd.echotalk.auth.ParsedIdentifier
import co.znxdnd.echotalk.auth.RateLimitAuthException
import co.znxdnd.echotalk.auth.UsernameValidator
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.functions.functions
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class SupabaseAuthUser(
    val id: String,
    val email: String?,
    val displayName: String?
)

/**
 * Coordinates Supabase Authentication (Email/Username + Password, Google ID Token, Session Restore, Password Reset).
 * Never stores service_role credentials, never logs/exposes full emails or passwords,
 * and never fabricates online success when unconfigured/offline.
 */
class SupabaseAuthService private constructor(private val context: Context) {

    companion object {
        private const val TAG = "SupabaseAuthService"

        @Volatile
        private var instance: SupabaseAuthService? = null

        fun getInstance(context: Context): SupabaseAuthService {
            return instance ?: synchronized(this) {
                instance ?: SupabaseAuthService(context.applicationContext).also { instance = it }
            }
        }
    }

    private val _currentUser = MutableStateFlow<SupabaseAuthUser?>(null)
    val currentUser: StateFlow<SupabaseAuthUser?> = _currentUser.asStateFlow()

    val isConfigured: Boolean
        get() = SupabaseConfig.isConfigured

    fun isGoogleProviderSession(): Boolean {
        val client = SupabaseClientProvider.getClientOrNull() ?: return false
        return try {
            val user = client.auth.currentUserOrNull() ?: return false
            val appProvider = user.appMetadata?.get("provider")?.toString()?.trim('"')?.lowercase()
            if (appProvider == "google") return true
            val providersRaw = user.appMetadata?.get("providers")?.toString()?.lowercase().orEmpty()
            if (providersRaw.contains("google") && !providersRaw.contains("email")) return true
            false
        } catch (_: Exception) {
            false
        }
    }

    suspend fun restoreSession(): SupabaseAuthUser? = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext null
        try {
            client.auth.awaitInitialization()
            val session = client.auth.currentSessionOrNull()
            val userInfo = session?.user ?: client.auth.currentUserOrNull()
            val mapped = userInfo?.let {
                SupabaseAuthUser(
                    id = it.id,
                    email = it.email,
                    displayName = it.userMetadata?.get("full_name")?.toString()?.trim('"')
                )
            }
            if (mapped != null) {
                val stateResult = runCatching {
                    SupabaseSocialRepository.getInstance().checkMyAccountState().getOrNull()
                }.getOrNull()
                if (stateResult == "disabled_under_review" || stateResult == "permanently_blocked") {
                    runCatching { client.auth.signOut() }
                    _currentUser.value = null
                    return@withContext null
                }
            }
            _currentUser.value = mapped
            mapped
        } catch (e: Exception) {
            Log.w(TAG, "Supabase session restore warning: ${e.message}")
            null
        }
    }

    fun getCurrentUserIdOrNull(): String? {
        val client = SupabaseClientProvider.getClientOrNull() ?: return _currentUser.value?.id
        return try {
            client.auth.currentUserOrNull()?.id ?: _currentUser.value?.id
        } catch (_: Exception) {
            _currentUser.value?.id
        }
    }

    suspend fun refreshSessionIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext false
        return@withContext try {
            client.auth.awaitInitialization()
            if (client.auth.currentSessionOrNull() == null) {
                false
            } else {
                client.auth.refreshCurrentSession()
                val user = client.auth.currentUserOrNull()
                if (user != null) {
                    _currentUser.value = SupabaseAuthUser(
                        id = user.id,
                        email = user.email,
                        displayName = user.userMetadata?.get("full_name")?.toString()?.trim('"')
                    )
                    true
                } else {
                    false
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Supabase session refresh skipped: ${e.message}")
            false
        }
    }

    suspend fun signInWithEmail(email: String, password: String): Result<SupabaseAuthUser> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets."))
        try {
            client.auth.signInWith(Email) {
                this.email = email.trim()
                this.password = password
            }
            val user = client.auth.currentUserOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Authentication completed without an active user session."))
            val mapped = SupabaseAuthUser(
                id = user.id,
                email = user.email,
                displayName = user.userMetadata?.get("full_name")?.toString()?.trim('"')
            )
            val stateCheck = SupabaseSocialRepository.getInstance().checkMyAccountState().getOrNull()
            if (stateCheck == "disabled_under_review" || stateCheck == "permanently_blocked") {
                runCatching { client.auth.signOut() }
                _currentUser.value = null
                return@withContext Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE))
            }
            _currentUser.value = mapped
            Result.success(mapped)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    suspend fun signInWithUsername(username: String, password: String): Result<SupabaseAuthUser> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets."))
        val cleanUsername = UsernameValidator.normalize(username)
        if (cleanUsername.isBlank() || password.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException(AuthConstants.GENERIC_INVALID_CREDENTIALS))
        }
        try {
            val response = client.functions.invoke(
                function = SupabaseConfig.EDGE_FN_LOGIN_WITH_USERNAME,
                body = buildJsonObject {
                    put("username", cleanUsername)
                    put("password", password)
                }
            )
            val bodyText = response.bodyAsText()
            if (!response.status.isSuccess()) {
                return@withContext Result.failure(parseEdgeFunctionFailure(response.status.value, bodyText))
            }

            val root = SupabaseClientProvider.json.parseToJsonElement(bodyText).jsonObject
            val sessionObj = root["session"]?.jsonObject
                ?: return@withContext Result.failure(Exception(AuthConstants.GENERIC_INVALID_CREDENTIALS))
            val accessToken = sessionObj["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val refreshToken = sessionObj["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val expiresIn = sessionObj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
            val tokenType = sessionObj["token_type"]?.jsonPrimitive?.contentOrNull ?: "bearer"

            if (accessToken.isBlank() || refreshToken.isBlank()) {
                return@withContext Result.failure(Exception(AuthConstants.GENERIC_INVALID_CREDENTIALS))
            }

            client.auth.importSession(
                UserSession(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresIn = expiresIn,
                    tokenType = tokenType,
                    user = null
                )
            )
            runCatching { client.auth.retrieveUserForCurrentSession(updateSession = true) }

            val userObj = root["user"]?.jsonObject
            val importedUser = client.auth.currentUserOrNull()
            val resolvedId = importedUser?.id
                ?: userObj?.get("id")?.jsonPrimitive?.contentOrNull
                ?: return@withContext Result.failure(IllegalStateException("Username sign-in succeeded without a user ID."))
            val resolvedDisplayName = importedUser?.userMetadata?.get("full_name")?.toString()?.trim('"')
                ?: userObj?.get("display_name")?.jsonPrimitive?.contentOrNull
                ?: cleanUsername

            val mapped = SupabaseAuthUser(
                id = resolvedId,
                email = importedUser?.email, // Never returned by Edge Function; populated only if session includes it
                displayName = resolvedDisplayName
            )
            val stateCheck = SupabaseSocialRepository.getInstance().checkMyAccountState().getOrNull()
            if (stateCheck == "disabled_under_review" || stateCheck == "permanently_blocked") {
                runCatching { client.auth.signOut() }
                _currentUser.value = null
                return@withContext Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE))
            }
            _currentUser.value = mapped
            Result.success(mapped)
        } catch (e: RestException) {
            Result.failure(parseRestExceptionFailure(e))
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    /**
     * Starts password-based signup and reports whether email verification is required.
     * A missing session is expected while Supabase email confirmation is enabled.
     */
    suspend fun requestSignUpEmailOtp(email: String, password: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets.")
                )
            val cleanEmail = email.trim()
            try {
                client.auth.signUpWith(Email) {
                    this.email = cleanEmail
                    this.password = password
                    data = buildJsonObject {
                        put("full_name", "EchoTalker")
                        put("name", "EchoTalker")
                    }
                }

                // Supabase creates no session until the signup OTP is verified when
                // Confirm email is enabled. If confirmation is disabled, keep the
                // existing immediate-sign-in behavior instead of trapping the user.
                val sessionUser = client.auth.currentSessionOrNull()?.user
                val alreadySignedIn = sessionUser?.email?.equals(cleanEmail, ignoreCase = true) == true
                if (alreadySignedIn && sessionUser != null) {
                    _currentUser.value = SupabaseAuthUser(
                        id = sessionUser.id,
                        email = sessionUser.email,
                        displayName = sessionUser.userMetadata?.get("full_name")?.toString()?.trim('"')
                    )
                }
                Result.success(!alreadySignedIn)
            } catch (e: Exception) {
                Result.failure(mapAuthThrowable(e))
            }
        }

    /** Verifies the six-digit signup code and establishes the Supabase session. */
    suspend fun verifySignUpEmailOtp(email: String, token: String): Result<SupabaseAuthUser> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets.")
                )
            try {
                client.auth.verifyEmailOtp(
                    type = OtpType.Email.SIGNUP,
                    email = email.trim(),
                    token = token.trim()
                )
                val user = client.auth.currentUserOrNull()
                    ?: return@withContext Result.failure(
                        IllegalStateException("Email code was accepted, but Supabase did not return an active session. Please try signing in.")
                    )
                val mapped = SupabaseAuthUser(
                    id = user.id,
                    email = user.email,
                    displayName = user.userMetadata?.get("full_name")?.toString()?.trim('"')
                )
                _currentUser.value = mapped
                Result.success(mapped)
            } catch (e: Exception) {
                Result.failure(mapAuthThrowable(e))
            }
        }

    /** Resends the original signup confirmation code; it never creates another account. */
    suspend fun resendSignUpEmailOtp(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets.")
            )
        try {
            client.auth.resendEmail(OtpType.Email.SIGNUP, email.trim())
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): Result<SupabaseAuthUser> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets."))
        try {
            val cleanName = displayName.trim().ifBlank { "EchoTalker" }
            client.auth.signUpWith(Email) {
                this.email = email.trim()
                this.password = password
                data = buildJsonObject {
                    put("full_name", cleanName)
                    put("name", cleanName)
                }
            }
            val user = client.auth.currentUserOrNull()
                ?: return@withContext Result.failure(
                    IllegalStateException("Check your email inbox to confirm your account before signing in.")
                )
            val mapped = SupabaseAuthUser(
                id = user.id,
                email = user.email,
                displayName = cleanName
            )
            _currentUser.value = mapped
            Result.success(mapped)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    suspend fun signInWithGoogleIdToken(
        idToken: String,
        fallbackEmail: String? = null,
        fallbackName: String? = null
    ): Result<SupabaseAuthUser> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured. Add SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in Secrets."))
        try {
            client.auth.signInWith(IDToken) {
                this.idToken = idToken
                this.provider = Google
            }
            val user = client.auth.currentUserOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Google sign-in did not establish a Supabase session."))
            val mapped = SupabaseAuthUser(
                id = user.id,
                email = user.email ?: fallbackEmail,
                displayName = user.userMetadata?.get("full_name")?.toString()?.trim('"') ?: fallbackName
            )
            val stateCheck = SupabaseSocialRepository.getInstance().checkMyAccountState().getOrNull()
            if (stateCheck == "disabled_under_review" || stateCheck == "permanently_blocked") {
                runCatching { client.auth.signOut() }
                _currentUser.value = null
                return@withContext Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE))
            }
            _currentUser.value = mapped
            Result.success(mapped)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Result<Unit> =
        sendPasswordResetForIdentifier(email)

    suspend fun sendPasswordResetForIdentifier(identifier: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Password reset requires a configured Supabase project with email delivery enabled.")
            )
        val parsed = AuthIdentifierParser.parse(identifier)
        if (parsed is ParsedIdentifier.Empty) {
            return@withContext Result.failure(IllegalArgumentException("Enter your username or email."))
        }
        try {
            when (parsed) {
                is ParsedIdentifier.Username -> {
                    val response = client.functions.invoke(
                        function = SupabaseConfig.EDGE_FN_REQUEST_PASSWORD_RESET,
                        body = buildJsonObject {
                            put("identifier", parsed.normalized)
                        }
                    )
                    if (response.status.isSuccess()) {
                        Result.success(Unit)
                    } else {
                        // Never enumerate accounts; only surface network/service issues
                        if (response.status.value >= 500) {
                            Result.failure(IllegalStateException("Unable to send reset request right now. Please try again."))
                        } else {
                            Result.success(Unit)
                        }
                    }
                }
                is ParsedIdentifier.Email -> {
                    runCatching {
                        client.auth.resetPasswordForEmail(parsed.normalized)
                    }.recoverCatching {
                        val fnResp = client.functions.invoke(
                            function = SupabaseConfig.EDGE_FN_REQUEST_PASSWORD_RESET,
                            body = buildJsonObject { put("identifier", parsed.normalized) }
                        )
                        if (!fnResp.status.isSuccess() && fnResp.status.value >= 500) {
                            throw IllegalStateException("Unable to send reset request right now.")
                        }
                    }
                    Result.success(Unit)
                }
                ParsedIdentifier.Empty -> Result.failure(IllegalArgumentException("Enter your username or email."))
            }
        } catch (e: Exception) {
            if (isNetworkError(e)) {
                Result.failure(Exception(AuthConstants.OFFLINE_ERROR_MESSAGE, e))
            } else {
                // Non-enumerating safety: unknown emails/usernames return success
                Result.success(Unit)
            }
        }
    }

    suspend fun updatePassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Backend is not configured. Password change requires an active Supabase session.")
            )
        if (isGoogleProviderSession()) {
            return@withContext Result.failure(
                IllegalStateException("Google sign-in accounts manage passwords through your Google Account.")
            )
        }
        try {
            client.auth.updateUser {
                password = newPassword
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    /**
     * Re-authenticates the active Supabase user by verifying their password before sensitive actions
     * like changing the password or permanent account deletion. Never logs or retains the password.
     */
    suspend fun reauthenticateWithPassword(password: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        if (isGoogleProviderSession()) {
            return@withContext Result.failure(
                IllegalStateException("Password verification is unavailable for Google sign-in accounts.")
            )
        }
        var user = client.auth.currentUserOrNull()
            ?: runCatching { client.auth.retrieveUserForCurrentSession(updateSession = true) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Sign in again to verify your password."))
        var email = user.email
        if (email.isNullOrBlank()) {
            user = runCatching { client.auth.retrieveUserForCurrentSession(updateSession = true) }.getOrNull()
                ?: user
            email = user.email
        }
        if (email.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Password verification unavailable for this account."))
        }
        try {
            client.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(mapAuthThrowable(e))
        }
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        try {
            SupabaseClientProvider.getClientOrNull()?.auth?.signOut()
        } catch (e: Exception) {
            Log.w(TAG, "Supabase signOut warning: ${e.message}")
        } finally {
            _currentUser.value = null
        }
    }

    internal fun parseEdgeFunctionFailure(statusCode: Int, bodyText: String): Exception {
        val parsed = runCatching {
            SupabaseClientProvider.json.parseToJsonElement(bodyText).jsonObject
        }.getOrNull()
        val code = parsed?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
        val errMsg = parsed?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (statusCode == 403 || code == "account_unavailable" || errMsg.contains("account_unavailable", ignoreCase = true) || errMsg.contains("This account is unavailable", ignoreCase = true)) {
            return SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE)
        }
        val retryAfter = parsed?.get("retry_after")?.jsonPrimitive?.longOrNull
        if (statusCode == 429 || (retryAfter != null && retryAfter > 0L)) {
            val sec = (retryAfter ?: 60L).coerceAtLeast(1L)
            return RateLimitAuthException(sec, "Too many sign-in attempts. Try again in ${sec}s.")
        }
        return Exception(AuthConstants.GENERIC_INVALID_CREDENTIALS)
    }

    private fun parseRestExceptionFailure(e: RestException): Exception {
        val raw = e.description ?: e.message.orEmpty()
        val statusCode = e.statusCode
        if (statusCode == 403 || raw.contains("account_unavailable", ignoreCase = true) || raw.contains("This account is unavailable", ignoreCase = true)) {
            return SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE, e)
        }
        if (statusCode == 429 || raw.contains("retry_after", ignoreCase = true) || raw.contains("Too many", ignoreCase = true)) {
            val retryMatch = Regex("\"retry_after\"\\s*:\\s*(\\d+)").find(raw)
            val sec = retryMatch?.groupValues?.getOrNull(1)?.toLongOrNull()?.coerceAtLeast(1L) ?: 60L
            return RateLimitAuthException(sec, "Too many sign-in attempts. Try again in ${sec}s.")
        }
        if (statusCode == 401 || statusCode == 400) {
            return Exception(AuthConstants.GENERIC_INVALID_CREDENTIALS, e)
        }
        return mapAuthThrowable(e)
    }

    private fun isNetworkError(e: Throwable): Boolean {
        val raw = e.message.orEmpty()
        return raw.contains("Unable to resolve host", ignoreCase = true) ||
            raw.contains("timeout", ignoreCase = true) ||
            raw.contains("Failed to connect", ignoreCase = true) ||
            raw.contains("ConnectException", ignoreCase = true) ||
            raw.contains("UnknownHostException", ignoreCase = true)
    }

    private fun mapAuthThrowable(e: Throwable): Exception {
        if (e is RateLimitAuthException) return e
        val raw = e.message.orEmpty()
        val mapped = when {
            raw.contains("Invalid login credentials", ignoreCase = true) ||
                raw.contains("invalid_credentials", ignoreCase = true) ||
                raw.contains("user not found", ignoreCase = true) ||
                raw.contains("wrong password", ignoreCase = true) ->
                AuthConstants.GENERIC_INVALID_CREDENTIALS
            raw.contains("Email not confirmed", ignoreCase = true) ->
                "Please confirm your email address before signing in."
            raw.contains("User already registered", ignoreCase = true) ->
                "An account with this email already exists."
            raw.contains("same_password", ignoreCase = true) ||
                raw.contains("different from the old password", ignoreCase = true) ->
                "New password must be different from your current password."
            raw.contains("weak_password", ignoreCase = true) ||
                raw.contains("should be at least", ignoreCase = true) ->
                "Password must be at least ${AuthConstants.MIN_SIGNUP_PASSWORD_LENGTH} characters."
            raw.contains("Auth session missing", ignoreCase = true) ||
                raw.contains("session_not_found", ignoreCase = true) ||
                raw.contains("JWT expired", ignoreCase = true) ->
                "Your session expired. Sign in again to continue."
            raw.contains("rate limit", ignoreCase = true) || raw.contains("over_email_send_rate_limit", ignoreCase = true) -> {
                return RateLimitAuthException(60L, "Too many attempts right now. Please wait 60s and try again.")
            }
            isNetworkError(e) -> AuthConstants.OFFLINE_ERROR_MESSAGE
            raw.isNotBlank() -> raw
            else -> "Authentication failed. Please try again."
        }
        return Exception(mapped, e)
    }
}
