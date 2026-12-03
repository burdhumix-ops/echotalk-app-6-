package co.znxdnd.echotalk.data.storage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.min

data class DriveUploadedFile(
    val fileId: String,
    val permissionId: String?
)

sealed interface DriveAuthOutcome {
    data class Authorized(val accessToken: String) : DriveAuthOutcome
    data class NeedsConsent(val intentSender: IntentSender) : DriveAuthOutcome
    data class Failed(val message: String) : DriveAuthOutcome
}

/**
 * Abstraction for Google Drive file operations needed by Stories so cleanup ordering,
 * rollback, and retry logic are 100% deterministic and unit-testable.
 */
interface StoriesDriveApi {
    suspend fun getAccessTokenSilently(): String?
    suspend fun uploadStoryFile(
        file: File,
        mimeType: String,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Result<DriveUploadedFile>

    suspend fun revokePublicPermission(fileId: String, permissionId: String?): Result<Unit>
    suspend fun deleteFile(fileId: String): Result<Unit>
    fun clearEphemeralCache()
}

/**
 * Uses the modern Google Authorization API (Identity.getAuthorizationClient, NOT deprecated GoogleSignIn)
 * with least-privilege https://www.googleapis.com/auth/drive.file scope to upload Stories into
 * "EchoTalks Stories" folder in the poster's own Drive, share reader link, revoke permission, and delete.
 */
class StoriesDriveClient(private val context: Context) : StoriesDriveApi {

    companion object {
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val STORIES_FOLDER_NAME = "EchoTalks Stories"
        private const val CHUNK_SIZE_BYTES = 256 * 1024 // Drive resumable upload multiple of 256 KB
    }

    private val defaultHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var httpClientOverride: OkHttpClient? = null

    private val httpClient: OkHttpClient
        get() = httpClientOverride ?: defaultHttpClient

    internal fun setHttpClientForTesting(client: OkHttpClient?) {
        httpClientOverride = client
    }

    @Volatile
    private var cachedToken: String? = null

    @Volatile
    private var cachedTokenFetchedAtMs: Long = 0L

    fun cacheAuthorizedToken(token: String?) {
        if (!token.isNullOrBlank()) {
            cachedToken = token
            cachedTokenFetchedAtMs = System.currentTimeMillis()
        }
    }

    suspend fun requestOrCheckAuthorization(): DriveAuthOutcome {
        if ("robolectric".equals(android.os.Build.FINGERPRINT, ignoreCase = true)) {
            return DriveAuthOutcome.Failed("Google Drive authorization is unavailable in Robolectric.")
        }
        return kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            suspendCancellableCoroutine { cont ->
                val request = AuthorizationRequest.builder()
                    .setRequestedScopes(listOf(Scope(SCOPE_DRIVE_FILE)))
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
                                cacheAuthorizedToken(token)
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
            cacheAuthorizedToken(token)
            token
        }
    }

    fun clearSessionToken() {
        cachedToken = null
        cachedTokenFetchedAtMs = 0L
    }

    override suspend fun getAccessTokenSilently(): String? {
        val current = cachedToken
        val ageMs = System.currentTimeMillis() - cachedTokenFetchedAtMs
        if (!current.isNullOrBlank() && ageMs < 40L * 60L * 1000L) {
            return current
        }
        return when (val outcome = requestOrCheckAuthorization()) {
            is DriveAuthOutcome.Authorized -> outcome.accessToken
            else -> null
        }
    }

    private suspend fun resolveTokenOrThrow(missingMessage: String): String {
        val current = cachedToken
        val ageMs = System.currentTimeMillis() - cachedTokenFetchedAtMs
        if (!current.isNullOrBlank() && ageMs < 40L * 60L * 1000L) {
            return current
        }
        return when (val outcome = requestOrCheckAuthorization()) {
            is DriveAuthOutcome.Authorized -> outcome.accessToken
            is DriveAuthOutcome.NeedsConsent -> throw DriveAuthorizationRequiredException(
                missingMessage,
                outcome.intentSender
            )
            is DriveAuthOutcome.Failed -> throw DriveAuthorizationRequiredException(outcome.message)
        }
    }

    private suspend fun <T> executeWithAuthRetry(
        missingMessage: String,
        block: (token: String) -> T
    ): T {
        val initialToken = resolveTokenOrThrow(missingMessage)
        return try {
            block(initialToken)
        } catch (authEx: DriveAuthorizationRequiredException) {
            clearSessionToken()
            val refreshed = when (val outcome = requestOrCheckAuthorization()) {
                is DriveAuthOutcome.Authorized -> outcome.accessToken
                is DriveAuthOutcome.NeedsConsent -> throw DriveAuthorizationRequiredException(
                    authEx.message ?: missingMessage,
                    outcome.intentSender
                )
                is DriveAuthOutcome.Failed -> throw authEx
            }
            block(refreshed)
        }
    }

    override suspend fun uploadStoryFile(
        file: File,
        mimeType: String,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Result<DriveUploadedFile> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists() || file.length() <= 0L) {
                throw IllegalStateException("Story media file is missing.")
            }

            executeWithAuthRetry("Google Drive authorization is required before uploading a story.") { token ->
                onProgress(0.05f)
                val folderId = findOrCreateStoriesFolder(token)
                onProgress(0.12f)

                val sessionUri = initiateResumableUpload(
                    token = token,
                    folderId = folderId,
                    fileName = fileName,
                    mimeType = mimeType,
                    totalBytes = file.length()
                )

                val fileId = uploadFileInChunks(
                    sessionUri = sessionUri,
                    file = file,
                    mimeType = mimeType,
                    onProgress = { uploadFraction ->
                        onProgress(0.12f + uploadFraction * 0.78f)
                    }
                )

                onProgress(0.92f)
                val permissionId = setAnyoneReaderPermission(token, fileId)
                onProgress(1.0f)

                DriveUploadedFile(fileId = fileId, permissionId = permissionId)
            }
        }
    }

    override suspend fun revokePublicPermission(fileId: String, permissionId: String?): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                executeWithAuthRetry("Drive authorization required to revoke link permission.") { token ->
                    val targetIds: List<String> = if (!permissionId.isNullOrBlank()) {
                        listOf(permissionId)
                    } else {
                        listAnyonePermissionIds(token, fileId)
                    }

                    for (permId in targetIds) {
                        val encodedFile = URLEncoder.encode(fileId, "UTF-8")
                        val encodedPerm = URLEncoder.encode(permId, "UTF-8")
                        val req = Request.Builder()
                            .url("https://www.googleapis.com/drive/v3/files/$encodedFile/permissions/$encodedPerm")
                            .delete()
                            .addHeader("Authorization", "Bearer $token")
                            .build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (resp.code == 401) {
                                clearSessionToken()
                                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                            }
                            if (!resp.isSuccessful && resp.code != 404) {
                                throw IllegalStateException("Drive revoke permission failed (${resp.code})")
                            }
                        }
                    }
                }
            }
        }

    override suspend fun deleteFile(fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            executeWithAuthRetry("Drive authorization required to delete story file.") { token ->
                val encodedFile = URLEncoder.encode(fileId, "UTF-8")
                val req = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/$encodedFile")
                    .delete()
                    .addHeader("Authorization", "Bearer $token")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 401) {
                        clearSessionToken()
                        throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
                    }
                    if (!resp.isSuccessful && resp.code != 404) {
                        throw IllegalStateException("Drive file delete failed (${resp.code})")
                    }
                }
            }
        }
    }

    override fun clearEphemeralCache() {
        runCatching {
            File(context.cacheDir, "stories_ephemeral").deleteRecursively()
        }
    }

    private fun findOrCreateStoriesFolder(token: String): String {
        val query = "name = '$STORIES_FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val searchReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)&pageSize=1")
            .get()
            .addHeader("Authorization", "Bearer $token")
            .build()

        httpClient.newCall(searchReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                clearSessionToken()
                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive folder lookup failed (${resp.code})")
            }
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) {
                val id = files.getJSONObject(0).optString("id")
                if (id.isNotBlank()) return id
            }
        }

        val metadata = JSONObject()
            .put("name", STORIES_FOLDER_NAME)
            .put("mimeType", "application/vnd.google-apps.folder")
        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
            .post(metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addHeader("Authorization", "Bearer $token")
            .build()

        httpClient.newCall(createReq).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                clearSessionToken()
                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive folder creation failed (${resp.code})")
            }
            return JSONObject(body).getString("id")
        }
    }

    private fun initiateResumableUpload(
        token: String,
        folderId: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long
    ): String {
        val metadata = JSONObject()
            .put("name", fileName)
            .put("parents", JSONArray().put(folderId))

        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id")
            .post(metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addHeader("Authorization", "Bearer $token")
            .addHeader("X-Upload-Content-Type", mimeType)
            .addHeader("X-Upload-Content-Length", totalBytes.toString())
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401) {
                clearSessionToken()
                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Unable to start resumable Drive upload (${resp.code})")
            }
            return resp.header("Location")
                ?: throw IllegalStateException("Drive did not return resumable session URI.")
        }
    }

    private fun uploadFileInChunks(
        sessionUri: String,
        file: File,
        mimeType: String,
        onProgress: (Float) -> Unit
    ): String {
        val total = file.length()
        val mediaType = mimeType.toMediaType()
        val buffer = ByteArray(CHUNK_SIZE_BYTES)
        var offset = 0L

        FileInputStream(file).use { fis ->
            while (offset < total) {
                val toRead = min(CHUNK_SIZE_BYTES.toLong(), total - offset).toInt()
                var readTotal = 0
                while (readTotal < toRead) {
                    val r = fis.read(buffer, readTotal, toRead - readTotal)
                    if (r <= 0) break
                    readTotal += r
                }
                if (readTotal <= 0) break

                val endByte = offset + readTotal - 1L
                val chunkBody = buffer.copyOf(readTotal).toRequestBody(mediaType)
                val putReq = Request.Builder()
                    .url(sessionUri)
                    .put(chunkBody)
                    .addHeader("Content-Range", "bytes $offset-$endByte/$total")
                    .build()

                httpClient.newCall(putReq).execute().use { resp ->
                    when (resp.code) {
                        308 -> {
                            offset += readTotal
                            onProgress((offset.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                        200, 201 -> {
                            val body = resp.body?.string().orEmpty()
                            onProgress(1f)
                            val id = JSONObject(body).optString("id")
                            if (id.isBlank()) {
                                throw IllegalStateException("Drive upload succeeded without a file ID.")
                            }
                            return id
                        }
                        else -> {
                            throw IllegalStateException("Drive upload chunk failed (${resp.code})")
                        }
                    }
                }
            }
        }
        throw IllegalStateException("Drive upload finished unexpectedly without confirmation.")
    }

    private fun setAnyoneReaderPermission(token: String, fileId: String): String? {
        val encodedFile = URLEncoder.encode(fileId, "UTF-8")
        val payload = JSONObject()
            .put("role", "reader")
            .put("type", "anyone")
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$encodedFile/permissions?fields=id")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addHeader("Authorization", "Bearer $token")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 401) {
                clearSessionToken()
                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Failed to share Story media permission (${resp.code})")
            }
            return JSONObject(body).optString("id").takeIf { it.isNotBlank() }
        }
    }

    private fun listAnyonePermissionIds(token: String, fileId: String): List<String> {
        val encodedFile = URLEncoder.encode(fileId, "UTF-8")
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$encodedFile/permissions?fields=permissions(id,type)")
            .get()
            .addHeader("Authorization", "Bearer $token")
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401) {
                clearSessionToken()
                throw DriveAuthorizationRequiredException("Google Drive authorization expired (401).")
            }
            if (resp.code == 404) return emptyList()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive permission lookup failed (${resp.code})")
            }
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("permissions") ?: return emptyList()
            val ids = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("type") == "anyone") {
                    val pid = obj.optString("id")
                    if (pid.isNotBlank()) ids.add(pid)
                }
            }
            return ids
        }
    }
}
