package co.znxdnd.echotalk

import co.znxdnd.echotalk.data.model.PendingStoryCleanup
import co.znxdnd.echotalk.data.model.StoryItem
import co.znxdnd.echotalk.data.model.StoryMediaType
import co.znxdnd.echotalk.data.model.StoryViewerInfo
import co.znxdnd.echotalk.data.model.TrackedOwnStory
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.StoryDto
import co.znxdnd.echotalk.data.remote.StoryInsertDto
import co.znxdnd.echotalk.data.remote.SupabaseMappers
import co.znxdnd.echotalk.data.repository.StoriesBackendApi
import co.znxdnd.echotalk.data.repository.StoriesRepository
import co.znxdnd.echotalk.data.repository.StoryCleanupQueueStore
import co.znxdnd.echotalk.data.repository.StoryCleanupScheduler
import co.znxdnd.echotalk.data.storage.DriveUploadedFile
import co.znxdnd.echotalk.data.storage.StoriesDriveApi
import co.znxdnd.echotalk.media.PreparedStoryMedia
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StoriesCleanupAndRollbackTest {

    private class FakeDriveApi : StoriesDriveApi {
        val events = mutableListOf<String>()
        var failRevoke = false
        var failDelete = false
        var uploadResult = Result.success(DriveUploadedFile("drive-file-1", "perm-1"))

        override suspend fun getAccessTokenSilently(): String? = "fake-token"

        override suspend fun uploadStoryFile(
            file: File,
            mimeType: String,
            fileName: String,
            onProgress: (Float) -> Unit
        ): Result<DriveUploadedFile> {
            events.add("upload:$fileName")
            onProgress(1f)
            return uploadResult
        }

        override suspend fun revokePublicPermission(fileId: String, permissionId: String?): Result<Unit> {
            events.add("revoke:$fileId:$permissionId")
            return if (failRevoke) Result.failure(IllegalStateException("revoke failed"))
            else Result.success(Unit)
        }

        override suspend fun deleteFile(fileId: String): Result<Unit> {
            events.add("delete_drive:$fileId")
            return if (failDelete) Result.failure(IllegalStateException("delete failed"))
            else Result.success(Unit)
        }

        override fun clearEphemeralCache() {
            events.add("clear_cache")
        }
    }

    private class FakeBackendApi(val uid: String = "user-self") : StoriesBackendApi {
        val events = mutableListOf<String>()
        var activeOwnCount = 0
        var activeStories = mutableListOf<StoryDto>()
        var expiredOwnStories = mutableListOf<StoryDto>()
        var insertFailure: Throwable? = null
        var deleteRowFailure: Throwable? = null
        var viewedCalls = mutableListOf<Pair<String, String>>()

        override fun currentUid(): String = uid

        override suspend fun fetchActiveStories(nowMillis: Long): Result<List<StoryDto>> =
            Result.success(activeStories.toList())

        override suspend fun fetchExpiredOwnStories(ownerId: String, nowMillis: Long): Result<List<StoryDto>> =
            Result.success(expiredOwnStories.toList())

        override suspend fun fetchViewerViewedStoryIds(viewerId: String): Result<Set<String>> =
            Result.success(emptySet())

        override suspend fun fetchViewCountsForStories(storyIds: List<String>): Result<Map<String, Int>> =
            Result.success(emptyMap())

        override suspend fun countActiveOwnStories(ownerId: String, nowMillis: Long): Result<Int> =
            Result.success(activeOwnCount)

        override suspend fun insertStory(dto: StoryInsertDto): Result<StoryDto> {
            events.add("insert_db:${dto.id}")
            insertFailure?.let { return Result.failure(it) }
            val created = StoryDto(
                id = dto.id,
                ownerId = dto.ownerId,
                driveFileId = dto.driveFileId,
                mediaType = dto.mediaType,
                mimeType = dto.mimeType,
                width = dto.width,
                height = dto.height,
                durationMs = dto.durationMs,
                caption = dto.caption,
                createdAt = SupabaseMappers.formatIsoTimestamp(1_000_000L),
                expiresAt = dto.expiresAt
            )
            activeStories.add(created)
            return Result.success(created)
        }

        override suspend fun insertStoryView(storyId: String, viewerId: String): Result<Unit> {
            viewedCalls.add(storyId to viewerId)
            return Result.success(Unit)
        }

        override suspend fun deleteStoryRow(storyId: String): Result<Unit> {
            events.add("delete_db:$storyId")
            deleteRowFailure?.let { return Result.failure(it) }
            activeStories.removeAll { it.id == storyId }
            expiredOwnStories.removeAll { it.id == storyId }
            return Result.success(Unit)
        }

        override suspend fun fetchStoryViewers(storyId: String): Result<List<StoryViewerInfo>> =
            Result.success(emptyList())

        override suspend fun fetchUsersByIds(ids: List<String>): Result<Map<String, User>> =
            Result.success(emptyMap())
    }

    private class InMemoryQueueStore : StoryCleanupQueueStore {
        var pending = listOf<PendingStoryCleanup>()
        var tracked = listOf<TrackedOwnStory>()

        override fun loadPending(): List<PendingStoryCleanup> = pending
        override fun savePending(items: List<PendingStoryCleanup>) {
            pending = items.toList()
        }

        override fun loadTrackedOwn(): List<TrackedOwnStory> = tracked
        override fun saveTrackedOwn(items: List<TrackedOwnStory>) {
            tracked = items.toList()
        }
    }

    private val currentUser = User(id = "user-self", name = "Me", handle = "me")

    private fun tempMediaFile(): File = File.createTempFile("story_test_", ".jpg").apply {
        writeBytes(byteArrayOf(1, 2, 3))
    }

    @Test
    fun cleanupStory_executesStrictThreeStepOrderAndRemovesTrackedEntries() = runBlocking {
        val drive = FakeDriveApi()
        val backend = FakeBackendApi()
        val store = InMemoryQueueStore()
        store.tracked = listOf(
            TrackedOwnStory(storyId = "story-1", driveFileId = "drive-1", permissionId = "perm-1", expiresAtMillis = 500L)
        )
        val combinedEvents = mutableListOf<String>()
        val wrappedDrive = object : StoriesDriveApi by drive {
            override suspend fun revokePublicPermission(fileId: String, permissionId: String?): Result<Unit> {
                combinedEvents.add("step1_revoke:$fileId:$permissionId")
                return drive.revokePublicPermission(fileId, permissionId)
            }

            override suspend fun deleteFile(fileId: String): Result<Unit> {
                combinedEvents.add("step2_delete_drive:$fileId")
                return drive.deleteFile(fileId)
            }
        }
        val wrappedBackend = object : StoriesBackendApi by backend {
            override suspend fun deleteStoryRow(storyId: String): Result<Unit> {
                combinedEvents.add("step3_delete_db:$storyId")
                return backend.deleteStoryRow(storyId)
            }
        }

        val repo = StoriesRepository(
            driveClient = wrappedDrive,
            backendApi = wrappedBackend,
            queueStore = store,
            scheduler = StoryCleanupScheduler { _, _ -> },
            nowProvider = { 1_000_000L }
        )

        val result = repo.cleanupStory(storyId = "story-1", driveFileId = "drive-1")
        assertTrue(result.isSuccess)
        assertEquals(
            listOf(
                "step1_revoke:drive-1:perm-1",
                "step2_delete_drive:drive-1",
                "step3_delete_db:story-1"
            ),
            combinedEvents
        )
        assertEquals(0, repo.pendingCleanupCount.value)
        assertTrue(store.tracked.isEmpty())
    }

    @Test
    fun cleanupStory_failureQueuesRetryAndClearsOnSuccessfulSweep() = runBlocking {
        val drive = FakeDriveApi().apply { failDelete = true }
        val backend = FakeBackendApi()
        val store = InMemoryQueueStore()
        val repo = StoriesRepository(
            driveClient = drive,
            backendApi = backend,
            queueStore = store,
            scheduler = StoryCleanupScheduler { _, _ -> },
            nowProvider = { 2_000_000L }
        )

        val failedRes = repo.cleanupStory(storyId = "story-fail", driveFileId = "drive-fail", permissionId = "perm-fail")
        assertTrue(failedRes.isFailure)
        assertEquals(1, repo.pendingCleanupCount.value)
        assertEquals(1, store.pending.size)
        // Must NOT delete DB row when Drive delete fails
        assertTrue(backend.events.none { it.startsWith("delete_db:") })

        // Now network recovers -> sweep retries and clears queue
        drive.failDelete = false
        val cleaned = repo.sweepExpiredStories()
        assertEquals(1, cleaned)
        assertEquals(0, repo.pendingCleanupCount.value)
        assertTrue(store.pending.isEmpty())
        assertTrue(backend.events.contains("delete_db:story-fail"))
    }

    @Test
    fun publishStory_rollsBackDriveFileWhenSupabaseInsertFails() = runBlocking {
        val drive = FakeDriveApi()
        val backend = FakeBackendApi().apply {
            insertFailure = IllegalStateException("RLS error")
        }
        val store = InMemoryQueueStore()
        val repo = StoriesRepository(
            driveClient = drive,
            backendApi = backend,
            queueStore = store,
            scheduler = StoryCleanupScheduler { _, _ -> },
            nowProvider = { 1_000_000L }
        )

        val mediaFile = tempMediaFile()
        val res = repo.publishStory(
            prepared = PreparedStoryMedia(
                file = mediaFile,
                isVideo = false,
                mimeType = "image/jpeg",
                width = 1080,
                height = 1080,
                durationMs = 5000
            ),
            caption = "Hello",
            currentUser = currentUser,
            onProgress = {}
        )

        assertTrue(res.isFailure)
        assertTrue(drive.events.any { it.startsWith("revoke:drive-file-1:perm-1") })
        assertTrue(drive.events.any { it == "delete_drive:drive-file-1" })
    }

    @Test
    fun publishStory_enforcesMax30ActiveStoriesCap() = runBlocking {
        val drive = FakeDriveApi()
        val backend = FakeBackendApi().apply {
            activeOwnCount = StoriesRepository.MAX_ACTIVE_STORIES_PER_USER
        }
        val store = InMemoryQueueStore()
        val repo = StoriesRepository(
            driveClient = drive,
            backendApi = backend,
            queueStore = store,
            scheduler = StoryCleanupScheduler { _, _ -> },
            nowProvider = { 1_000_000L }
        )

        val mediaFile = tempMediaFile()
        try {
            val res = repo.publishStory(
                prepared = PreparedStoryMedia(
                    file = mediaFile,
                    isVideo = false,
                    mimeType = "image/jpeg",
                    width = 1080,
                    height = 1080,
                    durationMs = 5000
                ),
                caption = "Cap test",
                currentUser = currentUser,
                onProgress = {}
            )
            assertTrue(res.isFailure)
            assertTrue(drive.events.none { it.startsWith("upload:") })
        } finally {
            mediaFile.delete()
        }
    }

    @Test
    fun recordStoryView_skipsOwnerAndLogsFriendViews() = runBlocking {
        val drive = FakeDriveApi()
        val backend = FakeBackendApi(uid = "user-self")
        val repo = StoriesRepository(
            driveClient = drive,
            backendApi = backend,
            queueStore = InMemoryQueueStore(),
            scheduler = StoryCleanupScheduler { _, _ -> }
        )

        val ownStory = StoryItem(
            id = "s-own",
            ownerId = "user-self",
            driveFileId = "df-1",
            mediaType = StoryMediaType.IMAGE,
            mimeType = "image/jpeg",
            width = 1080,
            height = 1080,
            durationMs = 5000,
            caption = null,
            createdAtMillis = 1000L,
            expiresAtMillis = 90000L
        )
        repo.recordStoryView(ownStory)
        assertEquals(0, backend.viewedCalls.size)

        val friendStory = ownStory.copy(id = "s-friend", ownerId = "friend-2")
        repo.recordStoryView(friendStory)
        assertEquals(listOf("s-friend" to "user-self"), backend.viewedCalls)
    }
}
