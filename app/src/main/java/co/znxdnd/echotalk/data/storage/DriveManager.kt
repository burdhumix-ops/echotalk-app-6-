package co.znxdnd.echotalk.data.storage

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.util.Log
import co.znxdnd.echotalk.data.model.ChatMessage
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class DriveFileMetadata(
    val id: String,
    val name: String,
    val mimeType: String,
    val modifiedTime: String,
    val size: Long = 0L
)

class DriveAuthorizationRequiredException(
    message: String,
    val intentSender: IntentSender? = null
) : IllegalStateException(message)

/**
 * DriveManager: Handles OAuth 2.0 authorization with Google Drive via Identity.getAuthorizationClient
 * for 'https://www.googleapis.com/auth/drive.appdata' and performs real CRUD operations against
 * 'appDataFolder' for private, user-owned chat history and settings backup.
 */
class DriveManager private constructor(private val context: Context) {

    companion object {
        const val TAG = "DriveManager"
        const val SCOPE_DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        const val SPACE_APP_DATA_FOLDER = "appDataFolder"
        const val DRIVE_FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
        const val DRIVE_UPLOAD_ENDPOINT = "https://www.googleapis.com/upload/drive/v3/files"
        const val BACKUP_FILENAME = "echotalk_chat_history_backup.json"
        private const val TOKEN_FRESHNESS_MS = 40L * 60L * 1000L

        @Volatile
        private var instance: DriveManager? = null

        fun getInstance(context: Context): DriveManager {
            return instance ?: synchronized(this) {
                instance ?: DriveManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val defaultHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var httpClientOverride: OkHttpClient? = null

    private fun client(): OkHttpClient = httpClientOverride ?: defaultHttpClient

    internal fun setHttpClientForTesting(client: OkHttpClient?) {
        httpClientOverride = client
    }

    private val _accessToken = MutableStateFlow<String?>(null)
    val accessToken: StateFlow<String?> = _accessToken.asStateFlow()

    @Volatile
    private var accessTokenFetchedAtMs: Long = 0L

    private val _lastBackupStatus = MutableStateFlow("Not backed up to Google Drive yet")
    val lastBackupStatus: StateFlow<String> = _lastBackupStatus.asStateFlow()

    private val _cachedPayload = MutableStateFlow<DriveBackupPayload?>(null)
    val cachedPayload: StateFlow<DriveBackupPayload?> = _cachedPayload.asStateFlow()

    fun setAccessToken(token: String?) {
        val clean = token?.takeIf { it.isNotBlank() }
        _accessToken.value = clean
        accessTokenFetchedAtMs = if (clean != null) System.currentTimeMillis() else 0L
        Log.d(TAG, if (clean != null) "DriveManager OAuth access token updated" else "DriveManager OAuth access token cleared")
    }

    fun clearSessionToken() {
        _accessToken.value = null
        accessTokenFetchedAtMs = 0L
        _cachedPayload.value = null
    }

    fun isConfigured(): Boolean = !_accessToken.value.isNullOrBlank()

    suspend fun requestOrCheckAuthorization(): DriveAuthOutcome {
        if ("robolectric".equals(android.os.Build.FINGERPRINT, ignoreCase = true)) {
            return DriveAuthOutcome.Failed("Google Drive authorization is unavailable in Robolectric.")
        }
        return kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine { cont ->
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(listOf(Scope(SCOPE_DRIVE_APPDATA)))
                    .build()
                Identity.getAuthorizationClient(context)
                    .authorize(request)
                    .addOnSuccessListener { result ->
                        if (result.hasResolution()) {
                            val pendingIntent = result.pendingIntent
                            if (pendingIntent != null) {
                                cont.resume(DriveAuthOutcome.NeedsConsent(pendingIntent.intentSender))
                            } else {
                                cont.resume(DriveAuthOutcome.Failed("Google Drive authorization required."))
                            }
                        } else {
                            val token = result.accessToken
                            if (!token.isNullOrBlank()) {
                                setAccessToken(token)
                                cont.resume(DriveAuthOutcome.Authorized(token))
                            } else {
                                cont.resume(DriveAuthOutcome.Failed("Google Drive returned no access token."))
                            }
                        }
                    }
                    .addOnFailureListener { err ->
                        cont.resume(
                            DriveAuthOutcome.Failed(
                                err.localizedMessage ?: "Google Drive authorization unavailable on this device."
                            )
                        )
                    }
            }
        } ?: DriveAuthOutcome.Failed("Google Drive authorization timed out.")
    }

    fun handleAuthorizationResultIntent(data: Intent?): Result<String> {
        return runCatching {
            val result: AuthorizationResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                throw IllegalStateException("Google Drive permission was not granted.")
            }
            setAccessToken(token)
            token
        }
    }

    suspend fun getAccessTokenSilently(): String? {
        val current = _accessToken.value
        val ageMs = System.currentTimeMillis() - accessTokenFetchedAtMs
        if (!current.isNullOrBlank() && ageMs < TOKEN_FRESHNESS_MS) {
            return current
        }
        return when (val outcome = requestOrCheckAuthorization()) {
            is DriveAuthOutcome.Authorized -> outcome.accessToken
            else -> null
        }
    }

    private suspend fun resolveTokenOrThrow(): String {
        val current = _accessToken.value
        val ageMs = System.currentTimeMillis() - accessTokenFetchedAtMs
        if (!current.isNullOrBlank() && ageMs < TOKEN_FRESHNESS_MS) {
            return current
        }
        return when (val outcome = requestOrCheckAuthorization()) {
            is DriveAuthOutcome.Authorized -> outcome.accessToken
            is DriveAuthOutcome.NeedsConsent -> throw DriveAuthorizationRequiredException(
                "Google Drive appDataFolder permission is required.",
                outcome.intentSender
            )
            is DriveAuthOutcome.Failed -> throw DriveAuthorizationRequiredException(outcome.message)
        }
    }

    private suspend fun <T> executeWithAuthRetry(block: (token: String) -> T): T {
        val initialToken = resolveTokenOrThrow()
        return try {
            block(initialToken)
        } catch (authEx: DriveAuthorizationRequiredException) {
            // Clear stale token and try one silent refresh before surfacing consent/error.
            _accessToken.value = null
            accessTokenFetchedAtMs = 0L
            val refreshed = when (val outcome = requestOrCheckAuthorization()) {
                is DriveAuthOutcome.Authorized -> outcome.accessToken
                is DriveAuthOutcome.NeedsConsent -> throw DriveAuthorizationRequiredException(
                    authEx.message ?: "Google Drive permission expired. Please authorize again.",
                    outcome.intentSender
                )
                is DriveAuthOutcome.Failed -> throw authEx
            }
            block(refreshed)
        }
    }

    // =========================================================================
    // CRUD OPERATIONS FOR appDataFolder
    // =========================================================================

    /**
     * CREATE: Upload a new file directly into 'appDataFolder'.
     */
    suspend fun createFile(
        name: String,
        content: String,
        mimeType: String = "application/json"
    ): DriveFileMetadata = withContext(Dispatchers.IO) {
        executeWithAuthRetry { token ->
            val boundary = "Boundary_${System.currentTimeMillis()}"

            val metadataJson = JSONObject().apply {
                put("name", name)
                put("parents", JSONArray().put(SPACE_APP_DATA_FOLDER))
                put("mimeType", mimeType)
            }.toString()

            val multipartBody = buildString {
                append("--$boundary\r\n")
                append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                append(metadataJson)
                append("\r\n--$boundary\r\n")
                append("Content-Type: $mimeType\r\n\r\n")
                append(content)
                append("\r\n--$boundary--\r\n")
            }

            val request = Request.Builder()
                .url("$DRIVE_UPLOAD_ENDPOINT?uploadType=multipart&fields=id,name,mimeType,modifiedTime,size")
                .header("Authorization", "Bearer $token")
                .post(multipartBody.toRequestBody("multipart/related; boundary=\"$boundary\"".toMediaType()))
                .build()

            client().newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (response.code == 401) {
                    throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                }
                if (!response.isSuccessful || responseBody.isEmpty()) {
                    throw IllegalStateException("Google Drive upload failed (${response.code}).")
                }
                val json = JSONObject(responseBody)
                DriveFileMetadata(
                    id = json.optString("id").ifBlank { throw IllegalStateException("Google Drive returned no file ID.") },
                    name = json.optString("name", name),
                    mimeType = json.optString("mimeType", mimeType),
                    modifiedTime = json.optString("modifiedTime", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())),
                    size = json.optLong("size", content.toByteArray(Charsets.UTF_8).size.toLong())
                )
            }
        }
    }

    /**
     * READ: Query all files stored inside the user's hidden 'appDataFolder'.
     */
    suspend fun listFiles(): List<DriveFileMetadata> = withContext(Dispatchers.IO) {
        executeWithAuthRetry { token ->
            val url = "$DRIVE_FILES_ENDPOINT?spaces=$SPACE_APP_DATA_FOLDER&fields=files(id,name,mimeType,modifiedTime,size)"

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client().newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401) {
                    throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Google Drive list failed (${response.code}).")
                }
                if (body.isEmpty()) return@executeWithAuthRetry emptyList()
                val json = JSONObject(body)
                val filesArray = json.optJSONArray("files") ?: JSONArray()
                val list = mutableListOf<DriveFileMetadata>()
                for (i in 0 until filesArray.length()) {
                    val f = filesArray.getJSONObject(i)
                    list.add(
                        DriveFileMetadata(
                            id = f.optString("id"),
                            name = f.optString("name"),
                            mimeType = f.optString("mimeType"),
                            modifiedTime = f.optString("modifiedTime"),
                            size = f.optLong("size", 0L)
                        )
                    )
                }
                list
            }
        }
    }

    /**
     * READ CONTENT: Download file content from 'appDataFolder'.
     */
    suspend fun getFileContent(fileId: String): String? = withContext(Dispatchers.IO) {
        executeWithAuthRetry { token ->
            val encodedId = URLEncoder.encode(fileId, "UTF-8")
            val url = "$DRIVE_FILES_ENDPOINT/$encodedId?alt=media"

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .get()
                .build()

            client().newCall(request).execute().use { response ->
                if (response.code == 401) {
                    throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                }
                if (response.code == 404) {
                    return@executeWithAuthRetry null
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Google Drive download failed (${response.code}).")
                }
                response.body?.string()
            }
        }
    }

    /**
     * UPDATE: Overwrite an existing backup file in 'appDataFolder'.
     */
    suspend fun updateFile(fileId: String, content: String): DriveFileMetadata = withContext(Dispatchers.IO) {
        executeWithAuthRetry { token ->
            val encodedId = URLEncoder.encode(fileId, "UTF-8")
            val url = "$DRIVE_UPLOAD_ENDPOINT/$encodedId?uploadType=media&fields=id,name,mimeType,modifiedTime,size"

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .patch(content.toRequestBody("application/json".toMediaType()))
                .build()

            client().newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401) {
                    throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                }
                if (!response.isSuccessful) {
                    throw IllegalStateException("Google Drive update failed (${response.code}).")
                }
                if (body.isNotEmpty()) {
                    val json = JSONObject(body)
                    DriveFileMetadata(
                        id = json.optString("id", fileId),
                        name = json.optString("name", BACKUP_FILENAME),
                        mimeType = json.optString("mimeType", "application/json"),
                        modifiedTime = json.optString("modifiedTime", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())),
                        size = json.optLong("size", content.toByteArray(Charsets.UTF_8).size.toLong())
                    )
                } else {
                    DriveFileMetadata(
                        id = fileId,
                        name = BACKUP_FILENAME,
                        mimeType = "application/json",
                        modifiedTime = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()),
                        size = content.toByteArray(Charsets.UTF_8).size.toLong()
                    )
                }
            }
        }
    }

    /**
     * DELETE: Delete a backup file from 'appDataFolder'.
     */
    suspend fun deleteFile(fileId: String): Boolean = withContext(Dispatchers.IO) {
        executeWithAuthRetry { token ->
            val encodedId = URLEncoder.encode(fileId, "UTF-8")
            val url = "$DRIVE_FILES_ENDPOINT/$encodedId"

            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .delete()
                .build()

            client().newCall(request).execute().use { response ->
                if (response.code == 401) {
                    throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                }
                if (!response.isSuccessful && response.code != 404) {
                    throw IllegalStateException("Google Drive delete failed (${response.code}).")
                }
                if (_cachedPayload.value?.driveFileId == fileId) {
                    _cachedPayload.value = null
                }
                true
            }
        }
    }

    // =========================================================================
    // HIGH-LEVEL BACKUP & RESTORE PIPELINES
    // =========================================================================

    suspend fun saveBackup(payload: DriveBackupPayload): Result<DriveFileMetadata> = withContext(Dispatchers.IO) {
        try {
            val serialized = serializeBackupPayload(payload)

            // Check if existing backup exists
            val existing = listFiles().find { it.name == BACKUP_FILENAME }
            val metadata = if (existing != null) {
                updateFile(existing.id, serialized)
            } else {
                createFile(BACKUP_FILENAME, serialized)
            }

            _cachedPayload.value = payload.copy(driveFileId = metadata.id)
            val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
            _lastBackupStatus.value = "Last backed up to Google Drive: Today ${timeFormat.format(Date())}"
            Log.i(TAG, "Drive backup successfully committed: ${metadata.id}")
            Result.success(metadata)
        } catch (e: Exception) {
            Log.e(TAG, "saveBackup failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLatestBackup(): Result<DriveBackupPayload?> = withContext(Dispatchers.IO) {
        try {
            val files = listFiles()
            val backupFile = files.find { it.name == BACKUP_FILENAME } ?: files.firstOrNull()

            if (backupFile != null) {
                val content = getFileContent(backupFile.id)
                if (!content.isNullOrBlank()) {
                    val parsed = parseBackupPayload(content).copy(driveFileId = backupFile.id)
                    _cachedPayload.value = parsed
                    return@withContext Result.success(parsed)
                }
            }

            Result.success(null)
        } catch (e: Exception) {
            Log.e(TAG, "fetchLatestBackup failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    // =========================================================================
    // SERIALIZATION & JSON HELPERS
    // =========================================================================

    private fun serializeBackupPayload(payload: DriveBackupPayload): String {
        val root = JSONObject().apply {
            put("backupVersion", payload.backupVersion)
            put("timestamp", payload.timestamp)
            put("lastUpdatedIso", payload.lastUpdatedIso)
            put("driveFileId", payload.driveFileId)

            val prefsObj = JSONObject().apply {
                put("themeId", payload.userPreferences.themeId)
                put("bubbleAccentId", payload.userPreferences.bubbleAccentId)
                put("soundscapePreset", payload.userPreferences.soundscapePreset)
                put("notificationsEnabled", payload.userPreferences.notificationsEnabled)
                put("lastUpdatedIso", payload.userPreferences.lastUpdatedIso)
            }
            put("userPreferences", prefsObj)

            val chatObj = JSONObject()
            payload.chatHistory.forEach { (partnerId, msgs) ->
                val arr = JSONArray()
                msgs.forEach { m ->
                    arr.put(JSONObject().apply {
                        put("id", m.id)
                        put("sender", m.sender)
                        put("text", m.text)
                        put("timestamp", m.timestamp)
                        put("status", m.status)
                        put("isViewOnce", m.isViewOnce)
                        put("isAudio", m.isAudio)
                        put("audioDuration", m.audioDuration)
                    })
                }
                chatObj.put(partnerId, arr)
            }
            put("chatHistory", chatObj)
        }
        return root.toString()
    }

    private fun parseBackupPayload(jsonStr: String): DriveBackupPayload {
        val root = JSONObject(jsonStr)
        val backupVersion = root.optInt("backupVersion", 1)
        val timestamp = root.optLong("timestamp", System.currentTimeMillis())
        val lastUpdatedIso = root.optString("lastUpdatedIso", UserPreferencesBackup.getCurrentIsoTimestamp())
        val driveFileId = root.optString("driveFileId", "drive-restored-${System.currentTimeMillis()}")

        val prefsObj = root.optJSONObject("userPreferences")
        val prefs = if (prefsObj != null) {
            UserPreferencesBackup(
                themeId = prefsObj.optString("themeId", "velvet_rose_gold"),
                bubbleAccentId = prefsObj.optString("bubbleAccentId", "default"),
                soundscapePreset = prefsObj.optString("soundscapePreset", "rain"),
                notificationsEnabled = prefsObj.optBoolean("notificationsEnabled", true),
                lastUpdatedIso = prefsObj.optString("lastUpdatedIso", lastUpdatedIso)
            )
        } else UserPreferencesBackup()

        val chatMap = mutableMapOf<String, List<ChatMessage>>()
        val chatObj = root.optJSONObject("chatHistory")
        if (chatObj != null) {
            val keys = chatObj.keys()
            while (keys.hasNext()) {
                val partnerId = keys.next()
                val arr = chatObj.optJSONArray(partnerId) ?: JSONArray()
                val msgs = mutableListOf<ChatMessage>()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    msgs.add(
                        ChatMessage(
                            id = m.optString("id"),
                            sender = m.optString("sender"),
                            text = m.optString("text"),
                            timestamp = m.optString("timestamp"),
                            status = m.optString("status", "seen"),
                            isViewOnce = m.optBoolean("isViewOnce", false),
                            isAudio = m.optBoolean("isAudio", false),
                            audioDuration = if (m.has("audioDuration") && !m.isNull("audioDuration")) m.optString("audioDuration") else null
                        )
                    )
                }
                chatMap[partnerId] = msgs
            }
        }

        return DriveBackupPayload(
            backupVersion = backupVersion,
            timestamp = timestamp,
            lastUpdatedIso = lastUpdatedIso,
            userPreferences = prefs,
            chatHistory = chatMap,
            driveFileId = driveFileId
        )
    }
}
