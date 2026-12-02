package co.znxdnd.echotalk.data.repository

import android.content.Context
import android.content.SharedPreferences
import co.znxdnd.echotalk.data.model.PendingStoryCleanup
import co.znxdnd.echotalk.data.model.StoryItem
import co.znxdnd.echotalk.data.model.StoryMediaType
import co.znxdnd.echotalk.data.model.StoryViewerInfo
import co.znxdnd.echotalk.data.model.TrackedOwnStory
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.model.UserStoryGroup
import co.znxdnd.echotalk.data.remote.ProfileDto
import co.znxdnd.echotalk.data.remote.StoryDto
import co.znxdnd.echotalk.data.remote.StoryInsertDto
import co.znxdnd.echotalk.data.remote.StoryViewDto
import co.znxdnd.echotalk.data.remote.SupabaseClientProvider
import co.znxdnd.echotalk.data.remote.SupabaseMappers
import co.znxdnd.echotalk.data.remote.SupabaseMappers.toDomain
import co.znxdnd.echotalk.data.storage.StoriesDriveApi
import co.znxdnd.echotalk.data.storage.StoriesDriveClient
import co.znxdnd.echotalk.media.PreparedStoryMedia
import co.znxdnd.echotalk.utils.ResilienceGuardian
import co.znxdnd.echotalk.worker.StoryExpiryCleanupWorker
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

interface StoriesBackendApi {
    fun currentUid(): String?
    suspend fun fetchActiveStories(nowMillis: Long): Result<List<StoryDto>>
    suspend fun fetchExpiredOwnStories(ownerId: String, nowMillis: Long): Result<List<StoryDto>>
    suspend fun fetchViewerViewedStoryIds(viewerId: String): Result<Set<String>>
    suspend fun fetchViewCountsForStories(storyIds: List<String>): Result<Map<String, Int>>
    suspend fun countActiveOwnStories(ownerId: String, nowMillis: Long): Result<Int>
    suspend fun insertStory(dto: StoryInsertDto): Result<StoryDto>
    suspend fun insertStoryView(storyId: String, viewerId: String): Result<Unit>
    suspend fun deleteStoryRow(storyId: String): Result<Unit>
    suspend fun fetchStoryViewers(storyId: String): Result<List<StoryViewerInfo>>
    suspend fun fetchUsersByIds(ids: List<String>): Result<Map<String, User>>
}

interface StoryCleanupQueueStore {
    fun loadPending(): List<PendingStoryCleanup>
    fun savePending(items: List<PendingStoryCleanup>)
    fun loadTrackedOwn(): List<TrackedOwnStory>
    fun saveTrackedOwn(items: List<TrackedOwnStory>)
}

fun interface StoryCleanupScheduler {
    fun scheduleAt(storyId: String, expiresAtMillis: Long)
}

class SharedPrefsStoryCleanupQueueStore(context: Context) : StoryCleanupQueueStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("echotalk_stories_cleanup", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadPending(): List<PendingStoryCleanup> {
        val raw = prefs.getString("pending_cleanups_json", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PendingStoryCleanup>>(raw) }.getOrDefault(emptyList())
    }

    override fun savePending(items: List<PendingStoryCleanup>) {
        val raw = json.encodeToString(items)
        prefs.edit().putString("pending_cleanups_json", raw).apply()
    }

    override fun loadTrackedOwn(): List<TrackedOwnStory> {
        val raw = prefs.getString("tracked_own_stories_json", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<TrackedOwnStory>>(raw) }.getOrDefault(emptyList())
    }

    override fun saveTrackedOwn(items: List<TrackedOwnStory>) {
        val raw = json.encodeToString(items)
        prefs.edit().putString("tracked_own_stories_json", raw).apply()
    }
}

class SupabaseStoriesBackendApi : StoriesBackendApi {
    override fun currentUid(): String? {
        val client = SupabaseClientProvider.getClientOrNull() ?: return null
        return runCatching { client.auth.currentUserOrNull()?.id }.getOrNull()
    }

    override suspend fun fetchActiveStories(nowMillis: Long): Result<List<StoryDto>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val nowIso = SupabaseMappers.formatIsoTimestamp(nowMillis)
        ResilienceGuardian.executeSupabaseCall("fetchActiveStories") {
            client.postgrest.from("stories")
                .select {
                    filter { gt("expires_at", nowIso) }
                    order("created_at", Order.ASCENDING)
                }
                .decodeList<StoryDto>()
        }
    }

    override suspend fun fetchExpiredOwnStories(ownerId: String, nowMillis: Long): Result<List<StoryDto>> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            val nowIso = SupabaseMappers.formatIsoTimestamp(nowMillis)
            ResilienceGuardian.executeSupabaseCall("fetchExpiredOwnStories") {
                client.postgrest.from("stories")
                    .select {
                        filter {
                            eq("owner_id", ownerId)
                            lte("expires_at", nowIso)
                        }
                    }
                    .decodeList<StoryDto>()
            }
        }

    override suspend fun fetchViewerViewedStoryIds(viewerId: String): Result<Set<String>> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            ResilienceGuardian.executeSupabaseCall("fetchViewerViewedStoryIds") {
                client.postgrest.from("story_views")
                    .select {
                        filter { eq("viewer_id", viewerId) }
                    }
                    .decodeList<StoryViewDto>()
                    .map { it.storyId }
                    .toSet()
            }
        }

    override suspend fun fetchViewCountsForStories(storyIds: List<String>): Result<Map<String, Int>> =
        withContext(Dispatchers.IO) {
            if (storyIds.isEmpty()) return@withContext Result.success(emptyMap())
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            ResilienceGuardian.executeSupabaseCall("fetchViewCountsForStories") {
                val views = client.postgrest.from("story_views")
                    .select {
                        filter { isIn("story_id", storyIds) }
                    }
                    .decodeList<StoryViewDto>()
                views.groupingBy { it.storyId }.eachCount()
            }
        }

    override suspend fun countActiveOwnStories(ownerId: String, nowMillis: Long): Result<Int> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            val nowIso = SupabaseMappers.formatIsoTimestamp(nowMillis)
            ResilienceGuardian.executeSupabaseCall("countActiveOwnStories") {
                client.postgrest.from("stories")
                    .select {
                        filter {
                            eq("owner_id", ownerId)
                            gt("expires_at", nowIso)
                        }
                    }
                    .decodeList<StoryDto>()
                    .size
            }
        }

    override suspend fun insertStory(dto: StoryInsertDto): Result<StoryDto> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("insertStory") {
            client.postgrest.from("stories")
                .insert(dto) { select() }
                .decodeSingle<StoryDto>()
        }
    }

    override suspend fun insertStoryView(storyId: String, viewerId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            val attempt = ResilienceGuardian.executeSupabaseCall("insertStoryView") {
                client.postgrest.from("story_views")
                    .insert(StoryViewDto(storyId = storyId, viewerId = viewerId))
                Unit
            }
            if (attempt.isSuccess) return@withContext Result.success(Unit)
            val msg = attempt.exceptionOrNull()?.message.orEmpty().lowercase()
            if (msg.contains("duplicate") || msg.contains("23505") || msg.contains("unique")) {
                Result.success(Unit)
            } else {
                attempt
            }
        }

    override suspend fun deleteStoryRow(storyId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("deleteStoryRow") {
            client.postgrest.from("stories")
                .delete { filter { eq("id", storyId) } }
            Unit
        }
    }

    override suspend fun fetchStoryViewers(storyId: String): Result<List<StoryViewerInfo>> =
        withContext(Dispatchers.IO) {
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            ResilienceGuardian.executeSupabaseCall("fetchStoryViewers") {
                val views = client.postgrest.from("story_views")
                    .select {
                        filter { eq("story_id", storyId) }
                        order("viewed_at", Order.DESCENDING)
                    }
                    .decodeList<StoryViewDto>()
                if (views.isEmpty()) return@executeSupabaseCall emptyList()
                val viewerIds = views.map { it.viewerId }.distinct()
                val profiles = client.postgrest.from("profiles")
                    .select {
                        filter { isIn("id", viewerIds) }
                    }
                    .decodeList<ProfileDto>()
                    .associateBy { it.id }

                views.mapNotNull { view ->
                    val profile = profiles[view.viewerId]
                    val user = profile?.toDomain()
                    StoryViewerInfo(
                        viewerId = view.viewerId,
                        name = user?.name ?: "EchoTalker",
                        handle = user?.handle ?: "@user",
                        avatarUrl = user?.avatarUrl.orEmpty(),
                        isVerified = user?.isVerified == true,
                        viewedAtMillis = SupabaseMappers.parseIsoMillis(view.viewedAt) ?: 0L
                    )
                }
            }
        }

    override suspend fun fetchUsersByIds(ids: List<String>): Result<Map<String, User>> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext Result.success(emptyMap())
            val client = SupabaseClientProvider.getClientOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
            ResilienceGuardian.executeSupabaseCall("fetchUsersByIds") {
                client.postgrest.from("profiles")
                    .select {
                        filter { isIn("id", ids.distinct()) }
                    }
                    .decodeList<ProfileDto>()
                    .associate { it.id to it.toDomain() }
            }
        }
}

class StoriesRepository(
    val driveClient: StoriesDriveApi,
    private val backendApi: StoriesBackendApi,
    private val queueStore: StoryCleanupQueueStore,
    private val scheduler: StoryCleanupScheduler,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val MAX_ACTIVE_STORIES_PER_USER = 30
        const val STORY_TTL_MS = 24L * 60L * 60L * 1000L

        @Volatile
        private var instance: StoriesRepository? = null

        fun getInstance(context: Context): StoriesRepository {
            return instance ?: synchronized(this) {
                instance ?: StoriesRepository(
                    driveClient = StoriesDriveClient(context.applicationContext),
                    backendApi = SupabaseStoriesBackendApi(),
                    queueStore = SharedPrefsStoryCleanupQueueStore(context.applicationContext),
                    scheduler = StoryCleanupScheduler { storyId, expiresAt ->
                        StoryExpiryCleanupWorker.scheduleCleanupAt(
                            context.applicationContext,
                            storyId,
                            expiresAt
                        )
                    }
                ).also { instance = it }
            }
        }
    }

    private val sweepMutex = Mutex()
    private val queueLock = Any()

    private val _storyGroups = MutableStateFlow<List<UserStoryGroup>>(emptyList())
    val storyGroups: StateFlow<List<UserStoryGroup>> = _storyGroups.asStateFlow()

    private val _isLoadingStories = MutableStateFlow(false)
    val isLoadingStories: StateFlow<Boolean> = _isLoadingStories.asStateFlow()

    private val _pendingCleanupCount = MutableStateFlow(queueStore.loadPending().size)
    val pendingCleanupCount: StateFlow<Int> = _pendingCleanupCount.asStateFlow()

    private val _lastStoriesError = MutableStateFlow<String?>(null)
    val lastStoriesError: StateFlow<String?> = _lastStoriesError.asStateFlow()

    fun getCurrentUserId(): String? = backendApi.currentUid()

    suspend fun refreshStories(
        knownUsers: List<User>,
        currentUser: User
    ): Result<List<UserStoryGroup>> {
        _isLoadingStories.value = true
        return try {
            val now = nowProvider()
            val uid = backendApi.currentUid() ?: currentUser.id.takeIf { it.isNotBlank() }
            val dtosResult = backendApi.fetchActiveStories(now)
            if (dtosResult.isFailure) {
                val err = dtosResult.exceptionOrNull() ?: IllegalStateException("Unable to load stories.")
                _lastStoriesError.value = err.message
                return Result.failure(err)
            }
            val activeDtos = dtosResult.getOrThrow()
                .filter { dto ->
                    val exp = SupabaseMappers.parseIsoMillis(dto.expiresAt) ?: (now + STORY_TTL_MS)
                    exp > now
                }

            val viewedIds = if (!uid.isNullOrBlank()) {
                backendApi.fetchViewerViewedStoryIds(uid).getOrDefault(emptySet())
            } else emptySet()

            val ownStoryIds = activeDtos.filter { it.ownerId == uid }.map { it.id }
            val viewCounts = if (ownStoryIds.isNotEmpty()) {
                backendApi.fetchViewCountsForStories(ownStoryIds).getOrDefault(emptyMap())
            } else emptyMap()

            val knownMap = knownUsers.associateBy { it.id }.toMutableMap()
            if (uid != null && !knownMap.containsKey(uid)) {
                knownMap[uid] = currentUser
            }
            val missingIds = activeDtos.map { it.ownerId }.distinct().filter { !knownMap.containsKey(it) }
            if (missingIds.isNotEmpty()) {
                backendApi.fetchUsersByIds(missingIds).getOrNull()?.let { fetched ->
                    knownMap.putAll(fetched)
                }
            }

            val grouped = activeDtos.groupBy { it.ownerId }.mapNotNull { (ownerId, list) ->
                val isMine = ownerId == uid
                val owner = if (isMine) currentUser else knownMap[ownerId]
                    ?: return@mapNotNull null

                val items = list.map { dto ->
                    val created = SupabaseMappers.parseIsoMillis(dto.createdAt) ?: now
                    val expires = SupabaseMappers.parseIsoMillis(dto.expiresAt) ?: (created + STORY_TTL_MS)
                    StoryItem(
                        id = dto.id,
                        ownerId = dto.ownerId,
                        driveFileId = dto.driveFileId,
                        mediaType = StoryMediaType.fromWire(dto.mediaType),
                        mimeType = dto.mimeType,
                        width = dto.width,
                        height = dto.height,
                        durationMs = dto.durationMs,
                        caption = dto.caption?.take(200),
                        createdAtMillis = created,
                        expiresAtMillis = expires,
                        hasViewed = isMine || viewedIds.contains(dto.id),
                        viewCount = viewCounts[dto.id] ?: 0
                    )
                }.sortedBy { it.createdAtMillis }

                if (items.isEmpty()) return@mapNotNull null

                UserStoryGroup(
                    owner = owner,
                    stories = items,
                    isCurrentUser = isMine,
                    hasUnseen = !isMine && items.any { !it.hasViewed },
                    latestCreatedAtMillis = items.maxOf { it.createdAtMillis }
                )
            }.sortedWith(
                compareByDescending<UserStoryGroup> { it.isCurrentUser }
                    .thenByDescending { it.hasUnseen }
                    .thenByDescending { it.latestCreatedAtMillis }
            )

            _storyGroups.value = grouped
            _lastStoriesError.value = null
            Result.success(grouped)
        } finally {
            _isLoadingStories.value = false
        }
    }

    suspend fun publishStory(
        prepared: PreparedStoryMedia,
        caption: String?,
        knownUsers: List<User> = emptyList(),
        currentUser: User,
        onProgress: (Float) -> Unit
    ): Result<StoryItem> {
        val ownerId = backendApi.currentUid()
            ?: return Result.failure(IllegalStateException("Please sign in to post a Story."))
        val now = nowProvider()

        val activeCountResult = backendApi.countActiveOwnStories(ownerId, now)
        if (activeCountResult.isFailure) {
            return Result.failure(activeCountResult.exceptionOrNull() ?: IllegalStateException("Could not verify active stories."))
        }
        val activeCount = activeCountResult.getOrThrow()
        if (activeCount >= MAX_ACTIVE_STORIES_PER_USER) {
            return Result.failure(
                IllegalStateException("You have reached the limit of $MAX_ACTIVE_STORIES_PER_USER active stories. Wait for one to expire or remove an older story.")
            )
        }

        val cleanCaption = caption?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
        val ext = if (prepared.isVideo) "mp4" else "jpg"
        val storyId = UUID.randomUUID().toString()
        val expiresAtMs = now + STORY_TTL_MS
        val driveFileName = "echotalk_story_${storyId}.$ext"

        val uploadResult = driveClient.uploadStoryFile(
            file = prepared.file,
            mimeType = prepared.mimeType,
            fileName = driveFileName,
            onProgress = onProgress
        )
        if (uploadResult.isFailure) {
            runCatching { prepared.file.delete() }
            return Result.failure(uploadResult.exceptionOrNull() ?: IllegalStateException("Google Drive upload failed."))
        }

        val uploaded = uploadResult.getOrThrow()
        val insertDto = StoryInsertDto(
            id = storyId,
            ownerId = ownerId,
            driveFileId = uploaded.fileId,
            mediaType = if (prepared.isVideo) StoryMediaType.VIDEO.wireValue else StoryMediaType.IMAGE.wireValue,
            mimeType = prepared.mimeType,
            width = prepared.width,
            height = prepared.height,
            durationMs = prepared.durationMs.coerceIn(1000, 60_000),
            caption = cleanCaption,
            expiresAt = SupabaseMappers.formatIsoTimestamp(expiresAtMs)
        )

        val insertResult = backendApi.insertStory(insertDto)
        runCatching { prepared.file.delete() }

        if (insertResult.isFailure) {
            // Roll back Drive file + permission immediately so no orphan remains if DB insert fails
            runCatching { driveClient.revokePublicPermission(uploaded.fileId, uploaded.permissionId) }
            runCatching { driveClient.deleteFile(uploaded.fileId) }
            return Result.failure(
                insertResult.exceptionOrNull() ?: IllegalStateException("Failed to publish Story metadata. Upload was rolled back.")
            )
        }

        val insertedDto = insertResult.getOrThrow()
        val resolvedId = insertedDto.id.ifBlank { storyId }
        val resolvedExp = SupabaseMappers.parseIsoMillis(insertedDto.expiresAt) ?: expiresAtMs
        val resolvedCreated = SupabaseMappers.parseIsoMillis(insertedDto.createdAt) ?: now

        synchronized(queueLock) {
            val tracked = queueStore.loadTrackedOwn().toMutableList()
            tracked.removeAll { it.storyId == resolvedId }
            tracked.add(
                TrackedOwnStory(
                    storyId = resolvedId,
                    driveFileId = uploaded.fileId,
                    permissionId = uploaded.permissionId,
                    expiresAtMillis = resolvedExp
                )
            )
            queueStore.saveTrackedOwn(tracked)
        }

        scheduler.scheduleAt(resolvedId, resolvedExp)

        // Opportunistic sweep + refresh
        sweepExpiredStories()
        refreshStories(knownUsers = knownUsers, currentUser = currentUser)

        val item = StoryItem(
            id = resolvedId,
            ownerId = ownerId,
            driveFileId = uploaded.fileId,
            mediaType = if (prepared.isVideo) StoryMediaType.VIDEO else StoryMediaType.IMAGE,
            mimeType = prepared.mimeType,
            width = prepared.width,
            height = prepared.height,
            durationMs = insertDto.durationMs,
            caption = cleanCaption,
            createdAtMillis = resolvedCreated,
            expiresAtMillis = resolvedExp,
            hasViewed = true,
            viewCount = 0
        )
        return Result.success(item)
    }

    /**
     * Strict 3-step cleanup order:
     * 1) Revoke Drive link permission
     * 2) Delete Drive file
     * 3) Delete Supabase stories row
     *
     * On any failure (e.g., offline or expired Drive auth), queues for retry and preserves pending count.
     */
    suspend fun cleanupStory(
        storyId: String,
        driveFileId: String,
        permissionId: String? = null,
        expiresAtMillis: Long = nowProvider()
    ): Result<Unit> {
        val resolvedPermId = permissionId ?: synchronized(queueLock) {
            queueStore.loadTrackedOwn().firstOrNull { it.storyId == storyId }?.permissionId
                ?: queueStore.loadPending().firstOrNull { it.storyId == storyId }?.permissionId
        }

        val revokeRes = driveClient.revokePublicPermission(driveFileId, resolvedPermId)
        if (revokeRes.isFailure) {
            val err = revokeRes.exceptionOrNull() ?: IllegalStateException("Failed to revoke Drive permission.")
            enqueuePendingCleanup(storyId, driveFileId, resolvedPermId, expiresAtMillis, err.message)
            return Result.failure(err)
        }

        val deleteDriveRes = driveClient.deleteFile(driveFileId)
        if (deleteDriveRes.isFailure) {
            val err = deleteDriveRes.exceptionOrNull() ?: IllegalStateException("Failed to delete Drive file.")
            enqueuePendingCleanup(storyId, driveFileId, resolvedPermId, expiresAtMillis, err.message)
            return Result.failure(err)
        }

        val deleteRowRes = backendApi.deleteStoryRow(storyId)
        if (deleteRowRes.isFailure) {
            val err = deleteRowRes.exceptionOrNull() ?: IllegalStateException("Failed to delete story row.")
            enqueuePendingCleanup(storyId, driveFileId, resolvedPermId, expiresAtMillis, err.message)
            return Result.failure(err)
        }

        removePendingAndTracked(storyId)
        driveClient.clearEphemeralCache()
        _storyGroups.value = _storyGroups.value.mapNotNull { group ->
            val remaining = group.stories.filterNot { it.id == storyId }
            if (remaining.isEmpty()) null
            else group.copy(
                stories = remaining,
                hasUnseen = !group.isCurrentUser && remaining.any { !it.hasViewed },
                latestCreatedAtMillis = remaining.maxOf { it.createdAtMillis }
            )
        }
        return Result.success(Unit)
    }

    /**
     * Sweeps all expired stories owned by the current poster plus any queued pending cleanups.
     * Safe to invoke on app start, resume, after post, and from WorkManager.
     */
    suspend fun sweepExpiredStories(): Int = sweepMutex.withLock {
        val now = nowProvider()
        val uid = backendApi.currentUid()

        val candidates = linkedMapOf<String, PendingStoryCleanup>()
        synchronized(queueLock) {
            queueStore.loadPending().forEach { item ->
                candidates[item.storyId] = item
            }
            queueStore.loadTrackedOwn()
                .filter { it.expiresAtMillis <= now }
                .forEach { tracked ->
                    if (!candidates.containsKey(tracked.storyId)) {
                        candidates[tracked.storyId] = PendingStoryCleanup(
                            storyId = tracked.storyId,
                            driveFileId = tracked.driveFileId,
                            permissionId = tracked.permissionId,
                            expiresAtMillis = tracked.expiresAtMillis
                        )
                    }
                }
        }

        if (!uid.isNullOrBlank()) {
            val remoteExpired = backendApi.fetchExpiredOwnStories(uid, now).getOrDefault(emptyList())
            remoteExpired.forEach { dto ->
                if (!candidates.containsKey(dto.id)) {
                    val exp = SupabaseMappers.parseIsoMillis(dto.expiresAt) ?: now
                    candidates[dto.id] = PendingStoryCleanup(
                        storyId = dto.id,
                        driveFileId = dto.driveFileId,
                        permissionId = null,
                        expiresAtMillis = exp
                    )
                }
            }
        }

        var cleaned = 0
        for (item in candidates.values) {
            val res = cleanupStory(
                storyId = item.storyId,
                driveFileId = item.driveFileId,
                permissionId = item.permissionId,
                expiresAtMillis = item.expiresAtMillis
            )
            if (res.isSuccess) cleaned++
        }
        driveClient.clearEphemeralCache()
        cleaned
    }

    suspend fun recordStoryView(story: StoryItem) {
        val uid = backendApi.currentUid() ?: return
        if (story.ownerId == uid) return
        backendApi.insertStoryView(story.id, uid)
        _storyGroups.value = _storyGroups.value.map { group ->
            if (group.owner.id != story.ownerId) group
            else {
                val updated = group.stories.map { item ->
                    if (item.id == story.id) item.copy(hasViewed = true) else item
                }
                group.copy(
                    stories = updated,
                    hasUnseen = !group.isCurrentUser && updated.any { !it.hasViewed }
                )
            }
        }
    }

    suspend fun fetchViewers(storyId: String): Result<List<StoryViewerInfo>> {
        return backendApi.fetchStoryViewers(storyId)
    }

    fun clearEphemeralMediaCache() {
        driveClient.clearEphemeralCache()
    }

    private fun enqueuePendingCleanup(
        storyId: String,
        driveFileId: String,
        permissionId: String?,
        expiresAtMillis: Long,
        errorMsg: String?
    ) {
        synchronized(queueLock) {
            val current = queueStore.loadPending().toMutableList()
            val idx = current.indexOfFirst { it.storyId == storyId }
            val updated = if (idx >= 0) {
                current[idx].copy(
                    permissionId = permissionId ?: current[idx].permissionId,
                    attempts = current[idx].attempts + 1,
                    lastError = errorMsg
                )
            } else {
                PendingStoryCleanup(
                    storyId = storyId,
                    driveFileId = driveFileId,
                    permissionId = permissionId,
                    expiresAtMillis = expiresAtMillis,
                    attempts = 1,
                    lastError = errorMsg
                )
            }
            if (idx >= 0) current[idx] = updated else current.add(updated)
            queueStore.savePending(current)
            _pendingCleanupCount.value = current.size
        }
    }

    private fun removePendingAndTracked(storyId: String) {
        synchronized(queueLock) {
            val pending = queueStore.loadPending().filterNot { it.storyId == storyId }
            queueStore.savePending(pending)
            _pendingCleanupCount.value = pending.size

            val tracked = queueStore.loadTrackedOwn().filterNot { it.storyId == storyId }
            queueStore.saveTrackedOwn(tracked)
        }
    }
}
