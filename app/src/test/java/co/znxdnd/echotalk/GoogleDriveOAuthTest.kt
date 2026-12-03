package co.znxdnd.echotalk

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.auth.FirebaseAuthManager
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.data.repository.StoriesRepository
import co.znxdnd.echotalk.data.storage.DriveAuthorizationRequiredException
import co.znxdnd.echotalk.data.storage.DriveBackupPayload
import co.znxdnd.echotalk.data.storage.DriveManager
import co.znxdnd.echotalk.data.storage.GoogleDriveConfig
import co.znxdnd.echotalk.data.storage.GoogleDriveVaultService
import co.znxdnd.echotalk.data.storage.StoriesDriveClient
import co.znxdnd.echotalk.data.storage.UserPreferencesBackup
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoogleDriveOAuthTest {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DriveManager.getInstance(context).apply {
            setHttpClientForTesting(null)
            clearSessionToken()
        }
        (StoriesRepository.getInstance(context).driveClient as? StoriesDriveClient)?.apply {
            setHttpClientForTesting(null)
            clearSessionToken()
        }
    }

    @Test
    fun `oauth scopes match drive_file and drive_appdata specifications`() {
        assertEquals("https://www.googleapis.com/auth/drive.file", StoriesDriveClient.SCOPE_DRIVE_FILE)
        assertEquals("https://www.googleapis.com/auth/drive.appdata", DriveManager.SCOPE_DRIVE_APPDATA)
    }

    @Test
    fun `drive manager fails cleanly without mock_oauth_token when unauthorized`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val driveManager = DriveManager.getInstance(context)
        driveManager.clearSessionToken()

        val seenHeaders = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                seenHeaders.add(chain.request().header("Authorization").orEmpty())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body("{}".toResponseBody(jsonMediaType))
                    .build()
            }
            .build()
        driveManager.setHttpClientForTesting(client)

        val saveRes = driveManager.saveBackup(
            DriveBackupPayload(
                backupVersion = 1,
                timestamp = 1_000L,
                lastUpdatedIso = "2026-12-01T00:00:00.000Z",
                userPreferences = UserPreferencesBackup(),
                chatHistory = emptyMap(),
                driveFileId = "unauth-test"
            )
        )
        assertTrue("Unauthorized Drive backup must fail, not fake success", saveRes.isFailure)
        assertTrue(seenHeaders.none { it.contains("mock_oauth_token") })
    }

    @Test
    fun `drive manager clears cached token on 401 and supports update and delete in appDataFolder`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val driveManager = DriveManager.getInstance(context)
        var return401 = false
        var remoteContent = ""
        val seenMethods = mutableListOf<String>()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenMethods.add("${req.method}:$url")
                if (return401) {
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(401)
                        .message("Unauthorized")
                        .body("""{"error":{"code":401}}""".toResponseBody(jsonMediaType))
                        .build()
                }
                val body = when {
                    url.contains("/upload/drive/v3/files") && req.method == "POST" -> {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        val raw = buf.readUtf8()
                        remoteContent = raw.substring(raw.indexOf("{\"backupVersion\""), raw.lastIndexOf('}') + 1)
                        """{"id":"appdata-1","name":"echotalk_chat_history_backup.json","mimeType":"application/json"}"""
                    }
                    url.contains("/upload/drive/v3/files/appdata-1") && req.method == "PATCH" -> {
                        val buf = Buffer()
                        req.body?.writeTo(buf)
                        remoteContent = buf.readUtf8()
                        """{"id":"appdata-1","name":"echotalk_chat_history_backup.json","mimeType":"application/json"}"""
                    }
                    url.contains("spaces=appDataFolder") && req.method == "GET" -> {
                        if (remoteContent.isBlank()) """{"files":[]}"""
                        else """{"files":[{"id":"appdata-1","name":"echotalk_chat_history_backup.json","mimeType":"application/json"}]}"""
                    }
                    url.contains("/drive/v3/files/appdata-1") && url.contains("alt=media") -> remoteContent
                    url.contains("/drive/v3/files/appdata-1") && req.method == "DELETE" -> {
                        remoteContent = ""
                        ""
                    }
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(jsonMediaType))
                    .build()
            }
            .build()

        driveManager.setHttpClientForTesting(client)
        driveManager.setAccessToken("oauth_appdata_token_1")

        // Create then update existing backup in appDataFolder
        val firstSave = driveManager.saveBackup(
            DriveBackupPayload(
                backupVersion = 1,
                timestamp = 1_000L,
                lastUpdatedIso = "2026-12-01T00:00:00.000Z",
                userPreferences = UserPreferencesBackup(themeId = "aurora_glass"),
                chatHistory = mapOf("p-1" to listOf(ChatMessage(id = "m1", sender = "A", text = "hi", status = "seen"))),
                driveFileId = "local-1"
            )
        )
        assertTrue(firstSave.isSuccess)
        assertEquals("appdata-1", firstSave.getOrNull()?.id)

        val secondSave = driveManager.saveBackup(
            DriveBackupPayload(
                backupVersion = 1,
                timestamp = 2_000L,
                lastUpdatedIso = "2026-12-01T00:05:00.000Z",
                userPreferences = UserPreferencesBackup(themeId = "velvet_rose_gold"),
                chatHistory = mapOf("p-1" to listOf(ChatMessage(id = "m2", sender = "A", text = "hello", status = "seen"))),
                driveFileId = "local-2"
            )
        )
        assertTrue(secondSave.isSuccess)
        assertTrue(seenMethods.any { it.startsWith("PATCH:") && it.contains("/upload/drive/v3/files/appdata-1") })

        // Verify vault service backupToDrive and restoreFromDrive hit DriveManager
        val vaultService = GoogleDriveVaultService.getInstance(context)
        EchoTalkRepository.getInstance().setDMsDirect(
            mapOf("p-2" to listOf(ChatMessage(id = "m3", sender = "B", text = "vault roundtrip", status = "seen")))
        )
        val committed = vaultService.backupToDrive()
        assertEquals("appdata-1", committed.driveFileId)
        val restored = vaultService.restoreFromDrive()
        assertTrue(restored.mergedChatHistory.containsKey("p-2"))

        // Simulate 401 -> token must be cleared and saveBackup must fail with DriveAuthorizationRequiredException
        return401 = true
        val failedSave = driveManager.saveBackup(committed)
        assertTrue(failedSave.isFailure)
        assertTrue(failedSave.exceptionOrNull() is DriveAuthorizationRequiredException)
        assertNull(driveManager.accessToken.value)
    }

    @Test
    fun `stories drive client uploads with drive_file token revokes permission deletes and clears token on 401`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storiesDrive = StoriesDriveClient(context)
        var return401 = false
        val requests = mutableListOf<String>()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requests.add("${req.method}:$url")
                if (return401) {
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(401)
                        .message("Unauthorized")
                        .body("{}".toResponseBody(jsonMediaType))
                        .build()
                }
                when {
                    req.method == "GET" && url.contains("mimeType+%3D+%27application%2Fvnd.google-apps.folder%27") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("""{"files":[{"id":"folder-stories-1","name":"EchoTalks Stories"}]}""".toResponseBody(jsonMediaType))
                            .build()
                    }
                    req.method == "POST" && url.contains("uploadType=resumable") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .header("Location", "https://www.googleapis.com/upload/drive/v3/files?upload_id=session-1")
                            .body("".toResponseBody(jsonMediaType))
                            .build()
                    }
                    req.method == "PUT" && url.contains("upload_id=session-1") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("""{"id":"story-drive-1"}""".toResponseBody(jsonMediaType))
                            .build()
                    }
                    req.method == "POST" && url.contains("/story-drive-1/permissions") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("""{"id":"anyoneWithLink"}""".toResponseBody(jsonMediaType))
                            .build()
                    }
                    req.method == "DELETE" && url.contains("/permissions/anyoneWithLink") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(204).message("No Content")
                            .body("".toResponseBody(jsonMediaType))
                            .build()
                    }
                    req.method == "DELETE" && url.endsWith("/files/story-drive-1") -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(204).message("No Content")
                            .body("".toResponseBody(jsonMediaType))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("{}".toResponseBody(jsonMediaType))
                            .build()
                    }
                }
            }
            .build()

        storiesDrive.setHttpClientForTesting(client)
        storiesDrive.cacheAuthorizedToken("oauth_drive_file_token_1")

        val tempFile = File.createTempFile("story_upload_", ".jpg").apply {
            writeBytes(ByteArray(1024) { 7 })
        }
        try {
            val uploadRes = storiesDrive.uploadStoryFile(
                file = tempFile,
                mimeType = "image/jpeg",
                fileName = "story_1.jpg",
                onProgress = {}
            )
            assertTrue(uploadRes.isSuccess)
            assertEquals("story-drive-1", uploadRes.getOrNull()?.fileId)
            assertEquals("anyoneWithLink", uploadRes.getOrNull()?.permissionId)

            val revokeRes = storiesDrive.revokePublicPermission("story-drive-1", "anyoneWithLink")
            assertTrue(revokeRes.isSuccess)

            val deleteRes = storiesDrive.deleteFile("story-drive-1")
            assertTrue(deleteRes.isSuccess)

            return401 = true
            val expiredDelete = storiesDrive.deleteFile("story-drive-1")
            assertTrue(expiredDelete.isFailure)
            assertNull(storiesDrive.getAccessTokenSilently())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `signOut clears both drive_appdata and stories drive_file tokens`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val driveManager = DriveManager.getInstance(context)
        val storiesDrive = StoriesRepository.getInstance(context).driveClient as StoriesDriveClient
        val authManager = FirebaseAuthManager.getInstance(context)

        driveManager.setAccessToken("token_appdata_live")
        storiesDrive.cacheAuthorizedToken("token_drive_file_live")
        assertTrue(driveManager.isConfigured())
        assertEquals("token_drive_file_live", storiesDrive.getAccessTokenSilently())

        authManager.signOut()

        assertFalse(driveManager.isConfigured())
        assertNull(driveManager.accessToken.value)
        assertNull(storiesDrive.getAccessTokenSilently())
    }

    @Test
    fun `buildDriveMediaUrl supports api key and friend public fallback cleanly`() {
        assertEquals(
            "https://www.googleapis.com/drive/v3/files/abc123?alt=media&key=my_key",
            GoogleDriveConfig.buildDriveMediaUrl("abc123", overrideApiKey = "my_key")
        )
        assertEquals(
            "https://drive.google.com/uc?export=download&id=abc123",
            GoogleDriveConfig.buildDriveMediaUrl("abc123", overrideApiKey = "", usePublicExportFallback = true)
        )
        assertEquals(
            "https://www.googleapis.com/drive/v3/files/abc123?alt=media",
            GoogleDriveConfig.buildDriveMediaUrl("abc123", overrideApiKey = "", usePublicExportFallback = false)
        )
    }
}
