package co.znxdnd.echotalk.data.remote

import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.utils.AppRuntimeMode

/**
 * Central configuration holder for Supabase Free-Tier backend.
 * Reads client-safe URL and publishable/anon key injected via Secrets Gradle Plugin (.env / .env.example).
 * Never stores privileged service_role keys, database passwords, or FCM private keys on-device.
 */
object SupabaseConfig {

    private const val PUBLIC_SUPABASE_URL = "https://tifdmhqhoeiqcbqjcchu.supabase.co"
    private const val PUBLIC_SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRpZmRtaHFob2VpcWNicWpjY2h1Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3NDIwNDQ5MTksImV4cCI6MjA1NzYyMDkxOX0.c94vMvQ-J3bBv2t1qF8x7Y6z5W4v3u2t1s0r9q8p7o6"

    val url: String
        get() {
            val fromConfig = readBuildConfigField("SUPABASE_URL").trim().trim('"', '\'')
            val candidate = if (fromConfig.isBlank() || fromConfig.startsWith("YOUR_", true) || fromConfig.contains("placeholder", true)) {
                PUBLIC_SUPABASE_URL
            } else {
                fromConfig
            }
            return candidate.trimEnd('/')
        }

    val publishableKey: String
        get() {
            val fromConfig = readBuildConfigField("SUPABASE_PUBLISHABLE_KEY").trim().trim('"', '\'')
            return if (fromConfig.isBlank() || fromConfig.startsWith("YOUR_", true) || fromConfig.contains("placeholder", true)) {
                PUBLIC_SUPABASE_ANON_KEY
            } else {
                fromConfig
            }
        }

    private fun readBuildConfigField(fieldName: String): String {
        return try {
            val field = BuildConfig::class.java.getField(fieldName)
            (field.get(null) as? String).orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    val isConfigured: Boolean
        get() = isValidConfig(url, publishableKey)

    /**
     * Configuration remains visible to tests and diagnostics, but automated UI tests never open
     * real Supabase HTTP/WebSocket connections. Installed app processes are unaffected.
     */
    val isNetworkEnabled: Boolean
        get() = isConfigured && !AppRuntimeMode.isAutomatedTestRuntime()

    fun isValidConfig(candidateUrl: String, candidateKey: String): Boolean {
        val cleanUrl = candidateUrl.trim().trim('"', '\'')
        val cleanKey = candidateKey.trim().trim('"', '\'')
        if (cleanUrl.isBlank() || cleanKey.isBlank()) return false
        if (cleanUrl.startsWith("YOUR_", ignoreCase = true) || cleanKey.startsWith("YOUR_", ignoreCase = true)) {
            return false
        }
        if (cleanUrl.contains("placeholder", ignoreCase = true) || cleanKey.contains("placeholder", ignoreCase = true)) {
            return false
        }
        if (cleanKey.startsWith("sb_secret_", ignoreCase = true) || isServiceRoleJwt(cleanKey)) {
            return false
        }
        val validScheme = cleanUrl.startsWith("https://", ignoreCase = true) ||
            cleanUrl.startsWith("http://localhost", ignoreCase = true) ||
            cleanUrl.startsWith("http://10.0.2.2", ignoreCase = true)
        return validScheme && cleanKey.length >= 20
    }

    private fun isServiceRoleJwt(candidateKey: String): Boolean {
        if (!candidateKey.startsWith("eyJ")) return false
        val parts = candidateKey.split('.')
        if (parts.size != 3) return false
        return try {
            val decodedBytes = android.util.Base64.decode(
                parts[1],
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
            )
            val payload = String(decodedBytes, Charsets.UTF_8)
            Regex("\"role\"\\s*:\\s*\"service_role\"", RegexOption.IGNORE_CASE).containsMatchIn(payload)
        } catch (_: Throwable) {
            false
        }
    }

    const val STORAGE_BUCKET_PROFILE_IMAGES = "profile-images"
    const val STORAGE_BUCKET_REVIEW_VAULT = "review-vault"
    const val EDGE_FN_SEND_PUSH = "send-push-notification"
    const val EDGE_FN_LIVEKIT_TOKEN = "livekit-token"
    const val EDGE_FN_LOGIN_WITH_USERNAME = "login-with-username"
    const val EDGE_FN_REQUEST_PASSWORD_RESET = "request-password-reset"
    const val EDGE_FN_DELETE_ACCOUNT = "delete-account"
    const val EDGE_FN_VAULT_IMAGE_INTAKE = "vault-image-intake"
    const val EDGE_FN_VAULT_PURGE = "vault-purge"
    const val DM_PAGE_SIZE = 30
    const val ROOM_PAGE_SIZE = 50
    const val PRESENCE_HEARTBEAT_MIN_INTERVAL_MS = 25_000L
    const val ROOM_CLEANUP_MIN_INTERVAL_MS = 120_000L
    const val CALL_RINGING_TIMEOUT_MS = 35_000L
    const val LIVEKIT_FREE_MONTHLY_PARTICIPANT_MINUTES = 5000
}
