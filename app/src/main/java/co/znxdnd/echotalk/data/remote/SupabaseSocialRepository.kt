package co.znxdnd.echotalk.data.remote

import android.content.Context
import android.net.Uri
import android.util.Log
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.ArcadeGameState
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.GameChallengeData
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.remote.SupabaseMappers.toDomain
import co.znxdnd.echotalk.utils.ResilienceGuardian
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.functions.functions
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Presence
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Base64
import co.znxdnd.echotalk.auth.AuthConstants
import co.znxdnd.echotalk.auth.UsernameValidator
import co.znxdnd.echotalk.ui.screens.vault.ImageIntakeResult
import co.znxdnd.echotalk.ui.screens.vault.VaultCaseDetail
import co.znxdnd.echotalk.ui.screens.vault.VaultListResponse
import co.znxdnd.echotalk.ui.screens.vault.VaultRevealResult
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import co.znxdnd.echotalk.ui.components.countryNameForCode
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * Supabase Free-Tier Backend Repository.
 * Handles PostgreSQL queries, Zero-Trust RLS-compliant writes, Realtime Postgres Changes + Presence,
 * Storage uploads (compressed <=300 KB), FCM device token registration, and push Edge Function invocation.
 */
class SupabaseSocialRepository private constructor() {

    companion object {
        private const val TAG = "SupabaseSocialRepo"

        internal val FORBIDDEN_CLIENT_PROFILE_FIELDS = setOf(
            "is_verified",
            "verification_status",
            "role",
            "likes_count",
            "country_verification",
            "country_verified_at",
            "age_declared",
            "country_declared"
        )

        @Volatile
        private var instance: SupabaseSocialRepository? = null

        fun getInstance(): SupabaseSocialRepository =
            instance ?: synchronized(this) {
                instance ?: SupabaseSocialRepository().also { instance = it }
            }

        fun mapIdentitySaveError(throwable: Throwable): String =
            mapIdentitySaveErrorMessage(throwable.message)

        fun mapIdentitySaveErrorMessage(rawMessage: String?): String {
            val msg = rawMessage.orEmpty()
            return when {
                msg.contains("AGE_CHANGE_LIMIT_REACHED", ignoreCase = true) ->
                    "You've used your 2 age changes. Contact support to correct it."
                msg.contains("COUNTRY_CHANGE_LIMIT_REACHED", ignoreCase = true) ->
                    "You've used your 2 country changes. Contact support to correct it."
                msg.contains("Age must be between 18 and 120", ignoreCase = true) ->
                    "You must be 18 or older to use EchoTalks."
                msg.contains("Country code must be two letters", ignoreCase = true) ->
                    "Pick a country from the list."
                msg.isNotBlank() -> msg
                else -> "Could not save profile changes. Please try again."
            }
        }

        internal fun buildProfileSavePayload(
            uid: String,
            user: User,
            settings: EchoSettings? = null,
            changedAge: Int? = null,
            changedCountryCode: String? = null
        ): JsonObject {
            val cleanUsername = user.handle.removePrefix("@").trim().lowercase()
                .replace(Regex("[^a-z0-9._]"), "")
                .take(20)
                .takeIf { it.length >= 3 }
            val resolvedPhotos = user.photos.ifEmpty {
                if (user.avatarUrl.isNotBlank()) listOf(user.avatarUrl) else emptyList()
            }
            return buildJsonObject {
                put("id", uid)
                if (cleanUsername != null) {
                    put("username", cleanUsername)
                }
                put("display_name", user.name.ifBlank { "EchoTalker" })
                put("avatar_url", user.avatarUrl)
                put("banner_url", user.bannerUrl)
                put("photos", JsonArray(resolvedPhotos.map { JsonPrimitive(it) }))
                put("bio", user.bio)
                put("gender", user.gender.ifBlank { "Non-Binary" })
                put("visibility_public", settings?.profileVisibility ?: true)
                put("show_online_status", settings?.onlineStatus ?: true)
                put("ghost_mode", settings?.ghostMode ?: false)
                put("dm_permissions", SupabaseMappers.dmPermissionsToDb(settings?.dmPermissions))
                put("is_online", user.online && !(settings?.ghostMode ?: false))
                put("audio_preview_title", user.audioPreviewTitle)
                put("profile_completed", user.profileCompleted)
                put("onboarding_completed", user.onboardingCompleted)

                if (changedAge != null) {
                    put("age", changedAge)
                }
                if (!changedCountryCode.isNullOrBlank()) {
                    val code = changedCountryCode.trim().uppercase(Locale.US)
                    put("country_code", code)
                    val derivedCountryName = countryNameForCode(code)
                    if (!derivedCountryName.isNullOrBlank()) {
                        put("country", derivedCountryName)
                    }
                }
            }
        }
    }

    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler(TAG)
    )

    private val _onlineUserIds = MutableStateFlow<Set<String>>(emptySet())
    val onlineUserIds: StateFlow<Set<String>> = _onlineUserIds.asStateFlow()

    private val _profilePresenceSnapshots = MutableStateFlow<Map<String, ProfilePresenceSnapshot>>(emptyMap())
    val profilePresenceSnapshots: StateFlow<Map<String, ProfilePresenceSnapshot>> = _profilePresenceSnapshots.asStateFlow()

    // Tracks active Realtime Presence refs per userId so multi-device joins/leaves stay exact
    private val userPresenceRefs = ConcurrentHashMap<String, MutableSet<String>>()

    @Volatile
    private var lastPresenceHeartbeatMs: Long = 0L

    @Volatile
    private var lastRoomCleanupMs: Long = 0L

    @Volatile
    private var lastDmCleanupMs: Long = 0L

    private var presenceChannel: RealtimeChannel? = null
    private var presenceJob: Job? = null
    private var profilesRealtimeChannel: RealtimeChannel? = null
    private var profilesRealtimeJob: Job? = null
    private var roomRealtimeChannel: RealtimeChannel? = null
    private var roomRealtimeJob: Job? = null
    private var dmRealtimeChannel: RealtimeChannel? = null
    private var dmRealtimeJob: Job? = null

    @Volatile
    private var observedRoomId: String? = null
    @Volatile
    private var roomUpsertCallback: ((ChatMessage) -> Unit)? = null
    @Volatile
    private var roomDeleteCallback: ((String) -> Unit)? = null
    @Volatile
    private var observedConvId: String? = null
    @Volatile
    private var dmUpsertCallback: ((ChatMessage) -> Unit)? = null
    @Volatile
    private var dmDeleteCallback: ((String) -> Unit)? = null

    fun currentUid(): String? {
        val client = SupabaseClientProvider.getClientOrNull() ?: return null
        return try {
            client.auth.currentUserOrNull()?.id
        } catch (_: Exception) {
            null
        }
    }

    // =========================================================================
    // 1. PROFILES & CREW DISCOVERY
    // =========================================================================

    suspend fun fetchCurrentProfile(): Result<User?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchCurrentProfile") {
            val profile = client.postgrest.from("profiles")
                .select {
                    filter { eq("id", uid) }
                    limit(1)
                }
                .decodeSingleOrNull<ProfileDto>()
            profile?.toDomain(isFriend = true, friendStatus = "accepted")
        }
    }

    suspend fun checkUsernameAvailability(username: String, currentUserId: String?): Result<Boolean> = withContext(Dispatchers.IO) {
        val clean = username.removePrefix("@").trim().lowercase()
        if (clean.length < 3) return@withContext Result.success(false)
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured"))
        return@withContext try {
            val rpcResult = runCatching {
                client.postgrest.rpc(
                    function = "check_username_available",
                    parameters = buildJsonObject { put("candidate", clean) }
                ).decodeAs<Boolean>()
            }
            if (rpcResult.isSuccess) {
                Result.success(rpcResult.getOrThrow())
            } else {
                // Fallback when migration 0008 is not yet deployed: escape LIKE wildcards and verify exact lower match
                val escapedLike = clean.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
                val matches = client.postgrest.from("profiles")
                    .select {
                        filter { ilike("username", escapedLike) }
                        limit(10)
                    }
                    .decodeList<ProfileDto>()
                val takenByOther = matches.any {
                    it.username?.equals(clean, ignoreCase = true) == true && it.id != currentUserId
                }
                val allowedIfReserved = if (UsernameValidator.isReserved(clean)) {
                    matches.any {
                        it.id == currentUserId && it.isOfficialOwner && it.role == "owner"
                    }
                } else true
                Result.success(!takenByOther && allowedIfReserved)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Username availability check error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun isUsernameAvailable(username: String, currentUserId: String?): Boolean =
        checkUsernameAvailability(username, currentUserId).getOrDefault(true)

    suspend fun fetchProfileIdentityLimits(): Result<ProfileIdentityLimits?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchProfileIdentityLimits", maxTransientRetries = 1) {
            val dto = client.postgrest.from("profile_identity_limits")
                .select {
                    filter { eq("user_id", uid) }
                    limit(1)
                }
                .decodeSingleOrNull<ProfileIdentityLimitsDto>()
            if (dto == null) {
                ProfileIdentityLimits()
            } else {
                ProfileIdentityLimits(
                    ageSetAt = dto.ageSetAt,
                    ageChangeCount = dto.ageChangeCount,
                    countrySetAt = dto.countrySetAt,
                    countryChangeCount = dto.countryChangeCount
                )
            }
        }
    }

    suspend fun upsertProfile(user: User, settings: EchoSettings? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        val payload = buildProfileSavePayload(
            uid = uid,
            user = user,
            settings = settings,
            changedAge = null,
            changedCountryCode = null
        )
        ResilienceGuardian.executeSupabaseCall("upsertProfile") {
            client.postgrest.from("profiles").upsert(payload)
            Unit
        }
    }

    suspend fun saveProfileEdits(
        user: User,
        settings: EchoSettings? = null,
        changedAge: Int? = null,
        changedCountryCode: String? = null
    ): Result<User?> = withContext(Dispatchers.IO) {
        if (changedAge != null && changedAge !in 18..120) {
            return@withContext Result.failure(
                IllegalArgumentException(mapIdentitySaveErrorMessage("Age must be between 18 and 120"))
            )
        }
        val normalizedCountryCode = changedCountryCode?.trim()?.uppercase(Locale.US)
        if (normalizedCountryCode != null &&
            (normalizedCountryCode.length != 2 || countryNameForCode(normalizedCountryCode) == null)
        ) {
            return@withContext Result.failure(
                IllegalArgumentException(mapIdentitySaveErrorMessage("Country code must be two letters"))
            )
        }
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        val payload = buildProfileSavePayload(
            uid = uid,
            user = user,
            settings = settings,
            changedAge = changedAge,
            changedCountryCode = normalizedCountryCode
        )
        val rawResult = ResilienceGuardian.executeSupabaseCall("saveProfileEdits", maxTransientRetries = 0) {
            val savedDto = client.postgrest.from("profiles")
                .upsert(payload) {
                    select()
                }
                .decodeSingleOrNull<ProfileDto>()
            savedDto?.toDomain(isFriend = true, friendStatus = "accepted")
        }
        rawResult.fold(
            onSuccess = { Result.success(it) },
            onFailure = { err ->
                Result.failure(IllegalStateException(mapIdentitySaveError(err), err))
            }
        )
    }

    suspend fun fetchDiscoverCrew(): Result<List<User>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchDiscoverCrew") {
            val profiles = client.postgrest.from("profiles")
                .select {
                    order("is_online", Order.DESCENDING)
                    order("last_seen_at", Order.DESCENDING)
                    limit(120)
                }
                .decodeList<ProfileDto>()

            val friendships = client.postgrest.from("friendships")
                .select {
                    filter {
                        or {
                            eq("user_a", uid)
                            eq("user_b", uid)
                        }
                    }
                }
                .decodeList<FriendshipDto>()

            val likes = client.postgrest.from("profile_likes")
                .select {
                    filter { eq("liker_id", uid) }
                }
                .decodeList<ProfileLikeDto>()
            val likedIds = likes.map { it.likedId }.toSet()

            val friendMap = friendships.associateBy { f ->
                if (f.userA == uid) f.userB else f.userA
            }

            val snapshotMap = mutableMapOf<String, ProfilePresenceSnapshot>()
            val mapped = profiles.map { dto ->
                val f = friendMap[dto.id]
                val status = f?.status ?: "none"
                val isFriend = dto.id == uid || status == "accepted"
                val privacyAllowed = dto.showOnlineStatus && !dto.ghostMode
                val isRealtimeOnline = privacyAllowed && _onlineUserIds.value.contains(dto.id)
                val lastSeenMillis = if (privacyAllowed) SupabaseMappers.parseIsoMillis(dto.lastSeenAt) else null
                snapshotMap[dto.id] = ProfilePresenceSnapshot(
                    userId = dto.id,
                    isOnline = dto.isOnline || isRealtimeOnline,
                    showOnlineStatus = dto.showOnlineStatus,
                    ghostMode = dto.ghostMode,
                    lastSeenAtMillis = lastSeenMillis
                )
                dto.copy(isOnline = dto.isOnline || isRealtimeOnline).toDomain(
                    isFriend = isFriend,
                    friendStatus = status,
                    isLiked = likedIds.contains(dto.id)
                )
            }
            _profilePresenceSnapshots.update { it + snapshotMap }
            mapped
        }
    }

    suspend fun toggleProfileLike(targetUserId: String, currentlyLiked: Boolean): Result<Boolean> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("toggleProfileLike", maxTransientRetries = 1) {
            if (currentlyLiked) {
                client.postgrest.from("profile_likes").delete {
                    filter {
                        eq("liker_id", uid)
                        eq("liked_id", targetUserId)
                    }
                }
                false
            } else {
                client.postgrest.from("profile_likes").upsert(
                    ProfileLikeDto(likerId = uid, likedId = targetUserId)
                )
                true
            }
        }
    }

    suspend fun sendOrAcceptFriendship(partnerId: String): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("sendOrAcceptFriendship", maxTransientRetries = 1) {
            val (a, b) = if (uid < partnerId) uid to partnerId else partnerId to uid
            val fId = "${a}_$b"
            val existing = client.postgrest.from("friendships")
                .select {
                    filter { eq("id", fId) }
                    limit(1)
                }
                .decodeSingleOrNull<FriendshipDto>()

            if (existing == null) {
                client.postgrest.from("friendships").upsert(
                    FriendshipDto(
                        id = fId,
                        userA = a,
                        userB = b,
                        requesterId = uid,
                        status = "pending"
                    )
                )
                dispatchPushNotification(
                    recipientId = partnerId,
                    previewText = "Sent you a connection request",
                    notificationType = "conn_req"
                )
                "pending"
            } else {
                client.postgrest.from("friendships").update(
                    buildJsonObject { put("status", "accepted") }
                ) {
                    filter { eq("id", fId) }
                }
                "accepted"
            }
        }
    }

    suspend fun respondToFriendship(partnerId: String, accept: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isUuid(partnerId)) return@withContext Result.success(if (accept) "accepted" else "declined")
        val (a, b) = if (uid < partnerId) uid to partnerId else partnerId to uid
        val fId = "${a}_$b"
        val nextStatus = if (accept) "accepted" else "declined"
        ResilienceGuardian.executeSupabaseCall("respondToFriendship") {
            val existing = client.postgrest.from("friendships")
                .select {
                    filter { eq("id", fId) }
                    limit(1)
                }
                .decodeSingleOrNull<FriendshipDto>()
            if (existing != null) {
                client.postgrest.from("friendships").update(
                    buildJsonObject { put("status", nextStatus) }
                ) {
                    filter { eq("id", fId) }
                }
            } else if (accept) {
                client.postgrest.from("friendships").upsert(
                    FriendshipDto(
                        id = fId,
                        userA = a,
                        userB = b,
                        requesterId = partnerId,
                        status = "accepted"
                    )
                )
            }
            nextStatus
        }
    }

    suspend fun fetchBlockedUserIds(): Result<Set<String>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchBlockedUserIds") {
            client.postgrest.from("user_blocks")
                .select {
                    filter { eq("blocker_id", uid) }
                }
                .decodeList<UserBlockDto>()
                .map { it.blockedId }
                .toSet()
        }
    }

    suspend fun blockUser(targetId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isUuid(targetId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("blockUser", maxTransientRetries = 1) {
            client.postgrest.from("user_blocks").upsert(UserBlockDto(blockerId = uid, blockedId = targetId))
            Unit
        }
    }

    suspend fun unblockUser(targetId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isUuid(targetId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("unblockUser", maxTransientRetries = 1) {
            client.postgrest.from("user_blocks").delete {
                filter {
                    eq("blocker_id", uid)
                    eq("blocked_id", targetId)
                }
            }
            Unit
        }
    }

    suspend fun deactivateOwnProfile(): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("deactivateOwnProfile", maxTransientRetries = 1) {
            client.postgrest.rpc(function = "deactivate_own_profile")
            Unit
        }
    }

    suspend fun reactivateOwnProfileIfDeactivated(): Result<Boolean> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.success(false)
        currentUid() ?: return@withContext Result.success(false)
        try {
            val reactivated = client.postgrest.rpc(function = "reactivate_own_profile")
                .decodeAs<Boolean>()
            Result.success(reactivated)
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (msg.contains("unavailable", ignoreCase = true) ||
                msg.contains("42501", ignoreCase = true) ||
                msg.contains("disabled", ignoreCase = true) ||
                msg.contains("blocked", ignoreCase = true)
            ) {
                return@withContext Result.failure(SecurityException(AuthConstants.ACCOUNT_UNAVAILABLE_MESSAGE, e))
            }
            Log.w(TAG, "Reactivate profile RPC check skipped: ${e.message}")
            Result.success(false)
        }
    }

    suspend fun deleteAccountOnServer(): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated. Sign in again to delete your account."))
        try {
            val response = client.functions.invoke(function = SupabaseConfig.EDGE_FN_DELETE_ACCOUNT)
            val bodyText = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val errMsg = runCatching {
                    SupabaseClientProvider.json.parseToJsonElement(bodyText)
                        .jsonObject["error"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: "Account deletion failed on server (HTTP ${response.status.value})."
                return@withContext Result.failure(IllegalStateException(errMsg))
            }
            val deleted = runCatching {
                SupabaseClientProvider.json.parseToJsonElement(bodyText)
                    .jsonObject["deleted"]?.jsonPrimitive?.booleanOrNull == true
            }.getOrDefault(false)
            if (!deleted) {
                return@withContext Result.failure(IllegalStateException("Server did not confirm account deletion."))
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(e.message ?: "Could not delete account on server. Please try again.", e))
        }
    }

    // =========================================================================
    // 2. PRESENCE & PREFERENCES
    // =========================================================================

    internal fun applyPresenceDiff(
        joins: Map<String, Presence>,
        leaves: Map<String, Presence>
    ) {
        leaves.forEach { (presenceKey, presence) ->
            val userId = extractPresenceUserId(presenceKey, presence)
            val ref = presence.presenceRef.ifBlank { presenceKey }
            userPresenceRefs[userId]?.let { refs ->
                refs.remove(ref)
                if (refs.isEmpty()) {
                    userPresenceRefs.remove(userId)
                }
            }
        }
        joins.forEach { (presenceKey, presence) ->
            val userId = extractPresenceUserId(presenceKey, presence)
            val ref = presence.presenceRef.ifBlank { presenceKey }
            val refs = userPresenceRefs.getOrPut(userId) { java.util.Collections.synchronizedSet(mutableSetOf()) }
            refs.add(ref)
        }
        _onlineUserIds.value = userPresenceRefs.keys.toSet()
    }

    internal fun clearPresenceTrackerForTesting() {
        userPresenceRefs.clear()
        _onlineUserIds.value = emptySet()
        _profilePresenceSnapshots.value = emptyMap()
    }

    private fun extractPresenceUserId(presenceKey: String, presence: Presence): String {
        val stateUserId = presence.state["user_id"]?.toString()?.trim('"')?.takeIf { it.isNotBlank() && it != "null" }
        return stateUserId ?: presenceKey
    }

    suspend fun updatePresenceHeartbeat(online: Boolean, ghostMode: Boolean, force: Boolean = false) = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext
        val uid = currentUid() ?: return@withContext
        if (ResilienceGuardian.isSchemaCircuitOpen()) return@withContext
        val nowMs = System.currentTimeMillis()
        if (!force && (nowMs - lastPresenceHeartbeatMs) < SupabaseConfig.PRESENCE_HEARTBEAT_MIN_INTERVAL_MS) {
            return@withContext
        }
        lastPresenceHeartbeatMs = nowMs
        val visibleOnline = online && !ghostMode
        ResilienceGuardian.executeSupabaseCall("updatePresenceHeartbeat", maxTransientRetries = 0) {
            client.postgrest.from("profiles").update(
                ProfilePresencePatchDto(
                    isOnline = visibleOnline,
                    lastSeenAt = SupabaseMappers.formatIsoTimestamp(nowMs)
                )
            ) {
                filter { eq("id", uid) }
            }
            setPresenceSharingEnabled(visibleOnline)
        }
    }

    suspend fun setPresenceSharingEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        val uid = currentUid() ?: return@withContext
        val ch = presenceChannel ?: return@withContext
        try {
            if (enabled) {
                ch.track(buildJsonObject {
                    put("user_id", uid)
                    put("online_at", SupabaseMappers.formatIsoTimestamp())
                })
            } else {
                ch.untrack()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Presence track/untrack warning: ${e.message}")
        }
    }

    fun ensureRealtimePresenceConnected(ghostMode: Boolean, showOnlineStatus: Boolean = true) {
        val isHealthy = presenceChannel != null &&
            presenceJob?.isActive == true &&
            profilesRealtimeChannel != null &&
            profilesRealtimeJob?.isActive == true
        if (isHealthy) {
            ioScope.launch { setPresenceSharingEnabled(showOnlineStatus && !ghostMode) }
            return
        }
        if (presenceChannel != null && presenceJob?.isActive != true) {
            presenceChannel = null
        }
        if (profilesRealtimeChannel != null && profilesRealtimeJob?.isActive != true) {
            profilesRealtimeChannel = null
        }
        startGlobalPresence(ghostMode = ghostMode, showOnlineStatus = showOnlineStatus)
    }

    fun startGlobalPresence(ghostMode: Boolean, showOnlineStatus: Boolean = true) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        val uid = currentUid() ?: return
        val visibleOnline = showOnlineStatus && !ghostMode

        if (presenceChannel != null && presenceJob?.isActive == true) {
            ioScope.launch { setPresenceSharingEnabled(visibleOnline) }
            if (profilesRealtimeChannel == null || profilesRealtimeJob?.isActive != true) {
                startProfilesPresenceRealtime()
            }
            return
        }

        presenceJob?.cancel()
        presenceJob = ioScope.launch {
            try {
                val ch = client.realtime.channel("global-crew-presence") {
                    presence {
                        key = uid
                    }
                }
                presenceChannel = ch
                val presenceFlow = ch.presenceChangeFlow()
                launch {
                    presenceFlow.collect { action ->
                        applyPresenceDiff(action.joins, action.leaves)
                    }
                }
                ch.subscribe(blockUntilSubscribed = true)
                if (visibleOnline) {
                    ch.track(buildJsonObject {
                        put("user_id", uid)
                        put("online_at", SupabaseMappers.formatIsoTimestamp())
                    })
                }
            } catch (e: Exception) {
                Log.w(TAG, "Global presence setup warning: ${e.message}")
            }
        }

        startProfilesPresenceRealtime()
    }

    private fun startProfilesPresenceRealtime() {
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        if (profilesRealtimeChannel != null) return

        profilesRealtimeJob?.cancel()
        profilesRealtimeJob = ioScope.launch {
            try {
                val ch = client.realtime.channel("profiles-presence-stream")
                profilesRealtimeChannel = ch
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "profiles"
                }
                launch {
                    flow.collect { action ->
                        val record = when (action) {
                            is PostgresAction.Insert -> action.record
                            is PostgresAction.Update -> action.record
                            else -> null
                        } ?: return@collect

                        runCatching {
                            val dto = SupabaseClientProvider.json.decodeFromString(
                                ProfileDto.serializer(),
                                record.toString()
                            )
                            val privacyAllowed = dto.showOnlineStatus && !dto.ghostMode
                            val snapshot = ProfilePresenceSnapshot(
                                userId = dto.id,
                                isOnline = dto.isOnline,
                                showOnlineStatus = dto.showOnlineStatus,
                                ghostMode = dto.ghostMode,
                                lastSeenAtMillis = if (privacyAllowed) SupabaseMappers.parseIsoMillis(dto.lastSeenAt) else null
                            )
                            _profilePresenceSnapshots.update { it + (dto.id to snapshot) }
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "Profiles realtime presence warning: ${e.message}")
            }
        }
    }

    fun stopGlobalPresence() {
        presenceJob?.cancel()
        presenceJob = null
        val ch = presenceChannel
        presenceChannel = null
        profilesRealtimeJob?.cancel()
        profilesRealtimeJob = null
        val profilesCh = profilesRealtimeChannel
        profilesRealtimeChannel = null
        userPresenceRefs.clear()
        _onlineUserIds.value = emptySet()

        if (ch != null || profilesCh != null) {
            ioScope.launch {
                runCatching {
                    ch?.untrack()
                    ch?.unsubscribe()
                }
                runCatching {
                    profilesCh?.unsubscribe()
                }
            }
        }
    }

    fun reconnectActiveChannels(ghostMode: Boolean, showOnlineStatus: Boolean = true) {
        if (currentUid() == null) return
        ensureRealtimePresenceConnected(ghostMode = ghostMode, showOnlineStatus = showOnlineStatus)

        val rId = observedRoomId
        val rUpsert = roomUpsertCallback
        val rDelete = roomDeleteCallback
        if (!rId.isNullOrBlank() && rUpsert != null && rDelete != null &&
            (roomRealtimeChannel == null || roomRealtimeJob?.isActive != true)
        ) {
            observeRoomRealtime(rId, rUpsert, rDelete)
        }

        val cId = observedConvId
        val dUpsert = dmUpsertCallback
        val dDelete = dmDeleteCallback
        if (!cId.isNullOrBlank() && dUpsert != null && dDelete != null &&
            (dmRealtimeChannel == null || dmRealtimeJob?.isActive != true)
        ) {
            observeDirectConversationRealtime(cId, dUpsert, dDelete)
        }
    }

    fun stopAllRealtimeAndReset() {
        stopGlobalPresence()
        stopRoomRealtime()
        stopDirectConversationRealtime()
    }

    suspend fun syncPreferences(settings: EchoSettings): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        val dto = UserPreferencesDto(
            userId = uid,
            themeId = settings.theme.id,
            chatWallpaper = settings.chatWallpaper,
            chatTextSize = settings.chatTextSize,
            notifyDirectMessages = settings.notifyDirectMessages,
            notifyMessageRequests = settings.notifyMessageRequests,
            notifyConnectionRequests = settings.notifyConnectionRequests,
            notifyRoomInvitations = settings.notifyRoomInvitations,
            notifyRoomMentions = settings.notifyRoomMentions,
            notifyIncomingCalls = settings.notifyIncomingCalls,
            notifyMissedCalls = settings.notifyMissedCalls,
            notifySystem = settings.notifySystem,
            notificationSound = settings.notificationSound,
            notificationVibration = settings.notificationVibration,
            readReceipts = settings.readReceipts,
            typingIndicators = settings.typingIndicators,
            allowIncomingCalls = settings.allowIncomingCalls
        )
        ResilienceGuardian.executeSupabaseCall("syncPreferences") {
            client.postgrest.from("user_preferences").upsert(dto)
            Unit
        }
    }

    suspend fun fetchUserPreferences(): Result<UserPreferencesDto?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchUserPreferences") {
            client.postgrest.from("user_preferences")
                .select {
                    filter { eq("user_id", uid) }
                    limit(1)
                }
                .decodeSingleOrNull<UserPreferencesDto>()
        }
    }

    suspend fun fetchCurrentProfilePrivacy(): Result<ProfileDto?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchCurrentProfilePrivacy") {
            client.postgrest.from("profiles")
                .select {
                    filter { eq("id", uid) }
                    limit(1)
                }
                .decodeSingleOrNull<ProfileDto>()
        }
    }

    // =========================================================================
    // 3. PUBLIC ROOMS, REALTIME & 24h / 48h LAZY EXPIRATION
    // =========================================================================

    suspend fun fetchRoomsAndActiveMessages(): Result<List<ChatRoom>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("fetchRoomsAndActiveMessages") {
            maybePruneExpiredRoomMessages()
            val roomDtos = client.postgrest.from("rooms")
                .select { order("id", Order.ASCENDING) }
                .decodeList<RoomDto>()

            val nowIso = SupabaseMappers.formatIsoTimestamp()
            val nowMillis = System.currentTimeMillis()
            roomDtos.map { r ->
                val msgs = client.postgrest.from("room_messages")
                    .select {
                        filter {
                            eq("room_id", r.id)
                            gt("expires_at", nowIso)
                        }
                        order("created_at", Order.DESCENDING)
                        limit(SupabaseConfig.ROOM_PAGE_SIZE.toLong())
                    }
                    .decodeList<RoomMessageDto>()
                    .reversed()
                    .filterNot { SupabaseMappers.isExpired(it.expiresAt, nowMillis) }
                    .map { it.toDomain() }
                r.toDomain(messages = msgs)
            }
        }
    }

    suspend fun maybePruneExpiredRoomMessages() {
        val now = System.currentTimeMillis()
        if ((now - lastRoomCleanupMs) < SupabaseConfig.ROOM_CLEANUP_MIN_INTERVAL_MS) return
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        lastRoomCleanupMs = now
        try {
            client.postgrest.rpc(
                function = "prune_expired_room_messages",
                parameters = buildJsonObject { put("max_batch", 200) }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Lazy room message prune skipped: ${e.message}")
        }
    }

    suspend fun sendRoomMessage(
        roomId: String,
        clientMsgId: String,
        senderName: String,
        text: String,
        isAudio: Boolean = false,
        duration: String? = null,
        isDoodle: Boolean = false,
        mediaUrl: String? = null,
        safetyCaseId: String? = null,
        safetyBlurred: Boolean = false,
        replyToId: String? = null,
        replyToSender: String? = null,
        replyToText: String? = null
    ): Result<ChatMessage> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Sign in required to post in rooms"))
        ResilienceGuardian.executeSupabaseCall("sendRoomMessage", maxTransientRetries = 1) {
            val msgType = when {
                isAudio -> "audio"
                isDoodle || !mediaUrl.isNullOrBlank() -> "image"
                else -> "text"
            }
            val dto = RoomMessageDto(
                clientMsgId = clientMsgId,
                roomId = roomId,
                senderId = uid,
                senderName = senderName,
                content = text,
                messageType = msgType,
                mediaUrl = mediaUrl,
                audioDuration = duration,
                replyToId = replyToId?.takeIf { isUuid(it) },
                replyToSender = replyToSender,
                replyToText = replyToText,
                safetyCaseId = safetyCaseId?.takeIf { isUuid(it) },
                safetyBlurred = safetyBlurred
            )
            val inserted = client.postgrest.from("room_messages")
                .upsert(dto) {
                    onConflict = "sender_id,room_id,client_msg_id"
                    select()
                }
                .decodeSingle<RoomMessageDto>()
            if (!safetyCaseId.isNullOrBlank() && !inserted.id.isNullOrBlank()) {
                linkSafetyCaseMessage(safetyCaseId, inserted.id)
            }
            inserted.toDomain()
        }
    }

    suspend fun updateRoomModeration(roomId: String, locked: Boolean? = null, isOpen: Boolean? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("updateRoomModeration", maxTransientRetries = 1) {
            client.postgrest.from("rooms").update(
                RoomModerationPatchDto(isLocked = locked, isOpen = isOpen)
            ) {
                filter { eq("id", roomId) }
            }
            Unit
        }
    }

    suspend fun cleanupRoomMessagesAdmin(roomId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("cleanupRoomMessagesAdmin", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "cleanup_room_messages",
                parameters = buildJsonObject { put("target_room_id", roomId) }
            )
            Unit
        }
    }

    suspend fun adminSetProfileVerification(targetUserId: String, approved: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(targetUserId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("adminSetProfileVerification", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "admin_set_profile_verification",
                parameters = buildJsonObject {
                    put("target_user_id", targetUserId)
                    put("approved", approved)
                }
            )
            Unit
        }
    }

    suspend fun updateRoomMessageReactions(
        messageId: String,
        reactions: Map<String, Int>,
        userReactions: Map<String, List<String>>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("updateRoomMessageReactions", maxTransientRetries = 1) {
            client.postgrest.from("room_messages").update(
                RoomMessageReactionsPatchDto(
                    reactions = reactions,
                    userReactions = userReactions
                )
            ) {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    suspend fun kickUserFromRoom(roomId: String, targetUserId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isUuid(targetUserId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("kickUserFromRoom", maxTransientRetries = 1) {
            client.postgrest.from("room_kicks").upsert(
                RoomKickDto(
                    roomId = roomId,
                    userId = targetUserId,
                    kickedBy = uid,
                    kickedUntil = SupabaseMappers.formatIsoTimestamp(System.currentTimeMillis() + 24 * 3600_000L)
                )
            ) {
                onConflict = "room_id,user_id"
            }
            Unit
        }
    }

    suspend fun deleteRoomMessage(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("deleteRoomMessage", maxTransientRetries = 1) {
            client.postgrest.from("room_messages").delete {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    fun observeRoomRealtime(roomId: String, onMessageUpsert: (ChatMessage) -> Unit, onMessageDelete: (String) -> Unit) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        stopRoomRealtime()
        observedRoomId = roomId
        roomUpsertCallback = onMessageUpsert
        roomDeleteCallback = onMessageDelete
        roomRealtimeJob = ioScope.launch {
            try {
                val ch = client.realtime.channel("room-stream-$roomId")
                roomRealtimeChannel = ch
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "room_messages"
                    filter("room_id", FilterOperator.EQ, roomId)
                }
                launch {
                    flow.collect { action ->
                        when (action) {
                            is PostgresAction.Insert -> {
                                runCatching {
                                    val dto = SupabaseClientProvider.json.decodeFromString(
                                        RoomMessageDto.serializer(),
                                        action.record.toString()
                                    )
                                    if (!SupabaseMappers.isExpired(dto.expiresAt)) {
                                        onMessageUpsert(dto.toDomain())
                                    }
                                }
                            }
                            is PostgresAction.Update -> {
                                runCatching {
                                    val dto = SupabaseClientProvider.json.decodeFromString(
                                        RoomMessageDto.serializer(),
                                        action.record.toString()
                                    )
                                    onMessageUpsert(dto.toDomain())
                                }
                            }
                            is PostgresAction.Delete -> {
                                val deletedId = action.oldRecord["id"]?.toString()?.trim('"')
                                if (!deletedId.isNullOrBlank()) {
                                    onMessageDelete(deletedId)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "Room realtime warning: ${e.message}")
            }
        }
    }

    fun stopRoomRealtime() {
        observedRoomId = null
        roomUpsertCallback = null
        roomDeleteCallback = null
        roomRealtimeJob?.cancel()
        roomRealtimeJob = null
        val ch = roomRealtimeChannel
        roomRealtimeChannel = null
        if (ch != null) {
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }

    // =========================================================================
    // 4. DIRECT MESSAGES, PAGINATION, REALTIME & IDEMPOTENCY
    // =========================================================================

    suspend fun getOrCreateConversationId(partnerId: String): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        ResilienceGuardian.executeSupabaseCall("getOrCreateConversationId", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "get_or_create_direct_conversation",
                parameters = buildJsonObject { put("partner_id", partnerId) }
            ).decodeAs<String>().trim('"')
        }
    }

    suspend fun maybePruneExpiredDirectMessages() {
        val now = System.currentTimeMillis()
        if ((now - lastDmCleanupMs) < SupabaseConfig.ROOM_CLEANUP_MIN_INTERVAL_MS) return
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        lastDmCleanupMs = now
        try {
            client.postgrest.rpc(
                function = "prune_expired_direct_messages",
                parameters = buildJsonObject { put("max_batch", 200) }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Lazy DM message prune skipped: ${e.message}")
        }
    }

    suspend fun fetchDirectMessagesPage(
        partnerId: String,
        beforeIso: String? = null,
        limit: Int = SupabaseConfig.DM_PAGE_SIZE
    ): Result<Pair<String, List<ChatMessage>>> = withContext(Dispatchers.IO) {
        val convResult = getOrCreateConversationId(partnerId)
        val convId = convResult.getOrElse { return@withContext Result.failure(it) }
        val client = SupabaseClientProvider.requireClient()
        maybePruneExpiredDirectMessages()
        ResilienceGuardian.executeSupabaseCall("fetchDirectMessagesPage", maxTransientRetries = 1) {
            val nowMs = System.currentTimeMillis()
            val nowIso = SupabaseMappers.formatIsoTimestamp(nowMs)
            val dtos = client.postgrest.from("direct_messages")
                .select {
                    filter {
                        eq("conversation_id", convId)
                        gt("expires_at", nowIso)
                        if (!beforeIso.isNullOrBlank()) {
                            lt("created_at", beforeIso)
                        }
                    }
                    order("created_at", Order.DESCENDING)
                    limit(limit.toLong())
                }
                .decodeList<DirectMessageDto>()
            val ordered = dtos.reversed()
                .filterNot { SupabaseMappers.isExpired(it.expiresAt, nowMs) }
                .map { it.toDomain() }
            convId to ordered
        }
    }

    suspend fun sendDirectMessage(
        partnerId: String,
        senderName: String,
        message: ChatMessage,
        clientMsgId: String = message.id.ifBlank { UUID.randomUUID().toString() }
    ): Result<ChatMessage> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Sign in required to send messages"))
        val convId = getOrCreateConversationId(partnerId)
            .getOrElse { return@withContext Result.failure(it) }

        val msgType = when {
            message.isAudio -> "audio"
            message.isDoodle -> "doodle"
            message.isSticker -> "sticker"
            message.isGif -> "gif"
            message.isChallenge -> "challenge"
            !message.mediaUrl.isNullOrBlank() -> "image"
            else -> "text"
        }

        return@withContext ResilienceGuardian.executeSupabaseCall("sendDirectMessage", maxTransientRetries = 1) {
            val dto = DirectMessageDto(
                clientMsgId = clientMsgId,
                conversationId = convId,
                senderId = uid,
                senderName = senderName,
                content = message.text.ifBlank { " " },
                messageType = msgType,
                mediaUrl = message.mediaUrl,
                audioDuration = message.audioDuration,
                audioWaveform = message.audioWaveform,
                challengeData = message.challengeData?.let {
                    ChallengePayloadDto(
                        gameId = it.gameId,
                        gameTitle = it.gameTitle,
                        challenger = it.challenger,
                        opponent = it.opponent,
                        status = it.status,
                        challengeId = it.challengeId,
                        challengeCode = it.challengeCode,
                        timeControlLabel = it.timeControlLabel,
                        preferredColor = it.preferredColor,
                        expiresAtMs = it.expiresAtMs,
                        kind = it.kind
                    )
                },
                stickerPackId = message.stickerPackId,
                replyToId = message.replyToId?.takeIf { isUuid(it) },
                replyToSender = message.replyToSender,
                replyToText = message.replyToText,
                isViewOnce = message.isViewOnce,
                viewed = message.viewed,
                isForwarded = message.isForwarded,
                forwardedFrom = message.forwardedFrom,
                deliveryStatus = "sent",
                safetyCaseId = message.safetyCaseId?.takeIf { isUuid(it) },
                safetyBlurred = message.safetyBlurred
            )
            val saved = client.postgrest.from("direct_messages")
                .upsert(dto) {
                    onConflict = "sender_id,conversation_id,client_msg_id"
                    select()
                }
                .decodeSingle<DirectMessageDto>()

            if (!message.safetyCaseId.isNullOrBlank() && !saved.id.isNullOrBlank()) {
                linkSafetyCaseMessage(message.safetyCaseId, saved.id)
            }

            val domainMsg = saved.toDomain()
            dispatchPushNotification(
                recipientId = partnerId,
                conversationId = convId,
                messageId = domainMsg.id,
                clientMsgId = clientMsgId,
                previewText = if (message.isViewOnce) "Sent a view-once photo" else message.text.take(120),
                notificationType = "dm"
            )
            domainMsg
        }
    }

    suspend fun unsendDirectMessage(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("unsendDirectMessage", maxTransientRetries = 1) {
            client.postgrest.from("direct_messages").update(
                buildJsonObject { put("unsent_at", SupabaseMappers.formatIsoTimestamp()) }
            ) {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    suspend fun editDirectMessage(messageId: String, newText: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("editDirectMessage", maxTransientRetries = 1) {
            client.postgrest.from("direct_messages").update(
                buildJsonObject {
                    put("content", newText)
                    put("edited_at", SupabaseMappers.formatIsoTimestamp())
                }
            ) {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    suspend fun markDirectMessageViewed(messageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("markDirectMessageViewed", maxTransientRetries = 1) {
            client.postgrest.from("direct_messages").update(
                buildJsonObject { put("viewed", true) }
            ) {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    suspend fun updateDirectMessageReactions(
        messageId: String,
        reactions: Map<String, Int>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (!isUuid(messageId)) return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("updateDirectMessageReactions", maxTransientRetries = 1) {
            client.postgrest.from("direct_messages").update(
                DirectMessageReactionsPatchDto(reactions = reactions)
            ) {
                filter { eq("id", messageId) }
            }
            Unit
        }
    }

    suspend fun fetchConversationFlags(): Result<Pair<Set<String>, Set<String>>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("fetchConversationFlags", maxTransientRetries = 1) {
            val participantRows = client.postgrest.from("conversation_participants")
                .select {
                    filter { eq("user_id", uid) }
                }
                .decodeList<ConversationParticipantDto>()

            val flaggedRows = participantRows.filter { it.pinned || it.archived }
            if (flaggedRows.isEmpty()) {
                return@executeSupabaseCall emptySet<String>() to emptySet<String>()
            }

            val flaggedConvIds = flaggedRows.map { it.conversationId }.distinct()
            val conversations = client.postgrest.from("direct_conversations")
                .select {
                    filter {
                        isIn("id", flaggedConvIds)
                    }
                }
                .decodeList<DirectConversationDto>()
            val convToPartner = conversations.mapNotNull { conv ->
                val parts = conv.canonicalKey.split("_")
                val partner = parts.firstOrNull { it != uid && it.isNotBlank() }
                if (partner != null) conv.id to partner else null
            }.toMap()

            val pinned = mutableSetOf<String>()
            val archived = mutableSetOf<String>()
            flaggedRows.forEach { row ->
                val partnerId = convToPartner[row.conversationId] ?: return@forEach
                if (row.pinned) pinned.add(partnerId)
                if (row.archived) archived.add(partnerId)
            }
            pinned.toSet() to archived.toSet()
        }
    }

    suspend fun updateConversationFlags(
        partnerId: String,
        pinned: Boolean? = null,
        archived: Boolean? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (pinned == null && archived == null) return@withContext Result.success(Unit)
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        if (!isUuid(partnerId)) return@withContext Result.success(Unit)
        val convId = getOrCreateConversationId(partnerId)
            .getOrElse { return@withContext Result.failure(it) }
        ResilienceGuardian.executeSupabaseCall("updateConversationFlags", maxTransientRetries = 1) {
            val patch = buildJsonObject {
                if (pinned != null) put("pinned", pinned)
                if (archived != null) put("archived", archived)
            }
            client.postgrest.from("conversation_participants").update(patch) {
                filter {
                    eq("conversation_id", convId)
                    eq("user_id", uid)
                }
            }
            Unit
        }
    }

    fun observeDirectConversationRealtime(
        conversationId: String,
        onMessageUpsert: (ChatMessage) -> Unit,
        onMessageUnsentOrDeleted: (String) -> Unit
    ) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        stopDirectConversationRealtime()
        observedConvId = conversationId
        dmUpsertCallback = onMessageUpsert
        dmDeleteCallback = onMessageUnsentOrDeleted
        dmRealtimeJob = ioScope.launch {
            try {
                val ch = client.realtime.channel("dm-conv-$conversationId")
                dmRealtimeChannel = ch
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "direct_messages"
                    filter("conversation_id", FilterOperator.EQ, conversationId)
                }
                launch {
                    flow.collect { action ->
                        when (action) {
                            is PostgresAction.Insert -> {
                                runCatching {
                                    val dto = SupabaseClientProvider.json.decodeFromString(
                                        DirectMessageDto.serializer(),
                                        action.record.toString()
                                    )
                                    if (dto.unsentAt == null && !SupabaseMappers.isExpired(dto.expiresAt)) {
                                        onMessageUpsert(dto.toDomain())
                                    }
                                }
                            }
                            is PostgresAction.Update -> {
                                runCatching {
                                    val dto = SupabaseClientProvider.json.decodeFromString(
                                        DirectMessageDto.serializer(),
                                        action.record.toString()
                                    )
                                    if ((dto.unsentAt != null || SupabaseMappers.isExpired(dto.expiresAt)) && dto.id != null) {
                                        onMessageUnsentOrDeleted(dto.id)
                                    } else if (!SupabaseMappers.isExpired(dto.expiresAt)) {
                                        onMessageUpsert(dto.toDomain())
                                    }
                                }
                            }
                            is PostgresAction.Delete -> {
                                val deletedId = action.oldRecord["id"]?.toString()?.trim('"')
                                if (!deletedId.isNullOrBlank()) {
                                    onMessageUnsentOrDeleted(deletedId)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "DM realtime warning: ${e.message}")
            }
        }
    }

    fun stopDirectConversationRealtime() {
        observedConvId = null
        dmUpsertCallback = null
        dmDeleteCallback = null
        dmRealtimeJob?.cancel()
        dmRealtimeJob = null
        val ch = dmRealtimeChannel
        dmRealtimeChannel = null
        if (ch != null) {
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }

    // =========================================================================
    // 5. STORAGE UPLOAD (COMPRESSED PHOTO PICKER -> profile-images/{uid}/...)
    // =========================================================================

    suspend fun uploadCompressedProfileImage(
        context: Context,
        uri: Uri,
        folderTag: String = "avatar"
    ): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException("Configure Supabase first to upload photos to cloud storage.")
            )
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Sign in required before uploading photos."))

        val compressed = ImageCompressor.compressUri(context, uri)
            .getOrElse { return@withContext Result.failure(it) }

        val objectPath = "$uid/${folderTag}_${System.currentTimeMillis()}.${compressed.extension}"
        ResilienceGuardian.executeSupabaseCall("uploadProfileImage", bypassSchemaCircuit = true) {
            val bucket = client.storage.from(SupabaseConfig.STORAGE_BUCKET_PROFILE_IMAGES)
            bucket.upload(objectPath, compressed.bytes) {
                upsert = true
            }
            bucket.publicUrl(objectPath)
        }
    }

    // =========================================================================
    // 6. FCM DEVICE TOKENS & EDGE FUNCTION PUSH DISPATCH
    // =========================================================================

    suspend fun registerDeviceToken(fcmToken: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (fcmToken.isBlank()) return@withContext Result.success(Unit)
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext Result.success(Unit)
        val uid = currentUid() ?: return@withContext Result.success(Unit)
        ResilienceGuardian.executeSupabaseCall("registerDeviceToken", maxTransientRetries = 1) {
            client.postgrest.from("device_tokens").upsert(
                DeviceTokenUpsertDto(
                    userId = uid,
                    token = fcmToken.trim(),
                    platform = "android",
                    updatedAt = SupabaseMappers.formatIsoTimestamp()
                )
            ) {
                onConflict = "user_id,token"
            }
            Unit
        }
    }

    suspend fun unregisterDeviceToken(fcmToken: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext Result.success(Unit)
        val uid = currentUid() ?: return@withContext Result.success(Unit)
        return@withContext try {
            client.postgrest.from("device_tokens").delete {
                filter {
                    eq("user_id", uid)
                    if (!fcmToken.isNullOrBlank()) {
                        eq("token", fcmToken.trim())
                    }
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Unregister device token warning: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun dispatchPushNotification(
        recipientId: String,
        previewText: String,
        conversationId: String? = null,
        roomId: String? = null,
        messageId: String? = null,
        clientMsgId: String? = null,
        callId: String? = null,
        callType: String? = null,
        notificationType: String = "dm"
    ) = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext
        currentUid() ?: return@withContext
        if (!isUuid(recipientId)) return@withContext
        try {
            client.functions.invoke(
                function = SupabaseConfig.EDGE_FN_SEND_PUSH,
                body = PushNotificationRequest(
                    recipientId = recipientId,
                    conversationId = conversationId,
                    roomId = roomId,
                    messageId = messageId,
                    clientMsgId = clientMsgId,
                    callId = callId,
                    callType = callType,
                    previewText = previewText,
                    notificationType = notificationType
                )
            )
        } catch (e: Exception) {
            Log.w(TAG, "Push dispatch skipped: ${e.message}")
        }
    }

    // =========================================================================
    // 7. ARCADE MULTIPLAYER SESSIONS
    // =========================================================================

    suspend fun upsertArcadeSession(
        gameState: ArcadeGameState,
        challengerId: String? = null,
        opponentId: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Not authenticated"))
        ResilienceGuardian.executeSupabaseCall("upsertArcadeSession", maxTransientRetries = 1) {
            val dto = ArcadeSessionDto(
                id = gameState.gameId,
                gameType = gameState.gameType.ifBlank { "chess" },
                challengerId = challengerId?.takeIf { isUuid(it) },
                opponentId = opponentId?.takeIf { isUuid(it) },
                challengerName = gameState.challenger,
                opponentName = gameState.opponent,
                currentTurn = gameState.currentTurn,
                chessBoard = gameState.chessBoard,
                capturedWhite = gameState.capturedWhite,
                capturedBlack = gameState.capturedBlack,
                lastMoveDescription = gameState.lastMoveDescription,
                winner = gameState.winner,
                currentFen = gameState.currentFen,
                moveHistory = gameState.moveHistory,
                whiteTimeMs = gameState.whiteTimeMs,
                blackTimeMs = gameState.blackTimeMs,
                lastMoveFromRow = gameState.lastMoveFromRow,
                lastMoveFromCol = gameState.lastMoveFromCol,
                lastMoveToRow = gameState.lastMoveToRow,
                lastMoveToCol = gameState.lastMoveToCol
            )
            client.postgrest.from("arcade_sessions").upsert(dto)
            Unit
        }
    }

    suspend fun fetchArcadeSession(gameId: String): Result<ArcadeGameState?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Supabase not configured"))
        if (currentUid() == null) return@withContext Result.success(null)
        ResilienceGuardian.executeSupabaseCall("fetchArcadeSession", maxTransientRetries = 1) {
            client.postgrest.from("arcade_sessions")
                .select {
                    filter { eq("id", gameId) }
                    limit(1)
                }
                .decodeSingleOrNull<ArcadeSessionDto>()
                ?.toDomain()
        }
    }

    fun observeArcadeSessionRealtime(gameId: String): Flow<ArcadeGameState?> = callbackFlow {
        val client = SupabaseClientProvider.getClientOrNull()
        if (client == null || gameId.isBlank() || currentUid() == null) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }

        // Emit initial persisted snapshot
        val initial = fetchArcadeSession(gameId).getOrNull()
        if (initial != null) {
            trySend(initial)
        }

        val ch = client.realtime.channel("arcade-session-$gameId")
        val collectorJob = launch {
            try {
                val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "arcade_sessions"
                    filter("id", FilterOperator.EQ, gameId)
                }
                launch {
                    flow.collect { action ->
                        val record = when (action) {
                            is PostgresAction.Insert -> action.record
                            is PostgresAction.Update -> action.record
                            else -> null
                        } ?: return@collect
                        runCatching {
                            val dto = SupabaseClientProvider.json.decodeFromString(
                                ArcadeSessionDto.serializer(),
                                record.toString()
                            )
                            trySend(dto.toDomain())
                        }
                    }
                }
                ch.subscribe()
            } catch (e: Exception) {
                Log.w(TAG, "Arcade session realtime warning: ${e.message}")
            }
        }

        awaitClose {
            collectorJob.cancel()
            ioScope.launch { runCatching { ch.unsubscribe() } }
        }
    }

    // =========================================================================
    // 8. ECHOTALKS SAFETY VAULT (ACCOUNT STATES, IMAGE INTAKE, REPORTS, REVIEW)
    // =========================================================================

    suspend fun checkMyAccountState(): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.success("active")
        currentUid() ?: return@withContext Result.success("active")
        return@withContext try {
            val raw = client.postgrest.rpc(function = "check_my_account_state")
                .data
                .trim()
                .trim('"')
                .ifBlank { "active" }
            Result.success(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Account state check warning: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun fetchSafetyReviewerRole(): Result<String?> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.success(null)
        currentUid() ?: return@withContext Result.success(null)
        return@withContext try {
            val raw = client.postgrest.rpc(function = "vault_current_reviewer_role")
                .data
                .trim()
                .trim('"')
            val role = raw.takeIf { it.isNotBlank() && it != "null" }
            Result.success(role)
        } catch (e: Exception) {
            Log.w(TAG, "Reviewer role lookup skipped: ${e.message}")
            Result.success(null)
        }
    }

    suspend fun linkSafetyCaseMessage(caseId: String, messageId: String) {
        val client = SupabaseClientProvider.getClientOrNull() ?: return
        if (!isUuid(caseId) || !isUuid(messageId)) return
        runCatching {
            client.postgrest.rpc(
                function = "vault_link_case_message",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                    put("p_message_id", messageId)
                }
            )
        }
    }

    suspend fun resolveProfileIdByHandleOrName(query: String): String? = withContext(Dispatchers.IO) {
        val clean = query.trim().removePrefix("@").lowercase()
        if (clean.isBlank()) return@withContext null
        if (isUuid(clean)) return@withContext clean
        val client = SupabaseClientProvider.getClientOrNull() ?: return@withContext null
        return@withContext runCatching {
            client.postgrest.from("profiles")
                .select {
                    filter { eq("username", clean) }
                    limit(1)
                }
                .decodeSingleOrNull<ProfileDto>()
                ?.id
        }.getOrNull()
    }

    suspend fun uploadChatImageWithSafetyIntake(
        context: Context,
        localPathOrUri: String,
        sourceKind: String,
        partnerId: String? = null,
        roomId: String? = null
    ): Result<ImageIntakeResult> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        val uid = currentUid()
            ?: return@withContext Result.failure(IllegalStateException("Sign in required."))

        val resolvedUri = if (localPathOrUri.startsWith("/")) {
            Uri.fromFile(File(localPathOrUri))
        } else {
            Uri.parse(localPathOrUri)
        }
        val compressed = ImageCompressor.compressUri(context, resolvedUri)
            .getOrElse { return@withContext Result.failure(it) }

        val convId = if (sourceKind == "dm" && !partnerId.isNullOrBlank()) {
            getOrCreateConversationId(partnerId).getOrNull()?.takeIf { isUuid(it) }
        } else null

        val b64 = Base64.encodeToString(compressed.bytes, Base64.NO_WRAP)
        return@withContext try {
            val response = client.functions.invoke(
                function = SupabaseConfig.EDGE_FN_VAULT_IMAGE_INTAKE,
                body = buildJsonObject {
                    put("bytes_base64", b64)
                    put("mime_type", compressed.mimeType)
                    put("source_kind", sourceKind)
                    if (convId != null) put("conversation_id", convId) else put("conversation_id", JsonNull)
                    if (!roomId.isNullOrBlank()) put("room_id", roomId) else put("room_id", JsonNull)
                }
            )
            val bodyText = response.bodyAsText()
            if (!response.status.isSuccess()) {
                val err = runCatching {
                    SupabaseClientProvider.json.parseToJsonElement(bodyText)
                        .jsonObject["error"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: "Safety image check failed (${response.status.value})."
                return@withContext Result.failure(IllegalStateException(err))
            }

            val parsed = SupabaseClientProvider.json.decodeFromString(
                ImageIntakeResult.serializer(),
                bodyText
            )

            // Rule 7 CSAM block: never store copy anywhere, delete any temporary local render, block delivery
            if (parsed.blocked) {
                if (localPathOrUri.startsWith("/")) {
                    runCatching { File(localPathOrUri).delete() }
                }
                return@withContext Result.success(parsed)
            }

            // Classifier not configured (missing IMAGE_VENDOR secret): do nothing & allow direct upload
            if (parsed.decision == "unconfigured" || parsed.mediaUrl.isNullOrBlank()) {
                val objectPath = "$uid/chat_${System.currentTimeMillis()}.${compressed.extension}"
                val bucket = client.storage.from(SupabaseConfig.STORAGE_BUCKET_PROFILE_IMAGES)
                bucket.upload(objectPath, compressed.bytes) {
                    upsert = true
                }
                return@withContext Result.success(
                    parsed.copy(
                        mediaUrl = bucket.publicUrl(objectPath),
                        storagePath = objectPath,
                        blurred = false,
                        blocked = false
                    )
                )
            }

            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun submitSafetyReport(
        subjectUserId: String,
        reasonCode: String,
        itemKind: String = "text",
        itemRef: String = "",
        itemText: String = "",
        contextKind: String = "profile",
        messageId: String? = null,
        partnerId: String? = null,
        roomId: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Sign in required to submit a report."))
        if (!isUuid(subjectUserId)) {
            return@withContext Result.failure(IllegalArgumentException("Valid member profile is required."))
        }

        val convId = if (contextKind == "dm" && !partnerId.isNullOrBlank()) {
            getOrCreateConversationId(partnerId).getOrNull()?.takeIf { isUuid(it) }
        } else null

        ResilienceGuardian.executeSupabaseCall("submitSafetyReport", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "vault_submit_report",
                parameters = buildJsonObject {
                    put("p_subject_user_id", subjectUserId)
                    put("p_reason_code", reasonCode)
                    put("p_item_kind", itemKind)
                    put("p_item_ref", itemRef)
                    put("p_item_text", itemText.take(1000))
                    put("p_context_kind", contextKind)
                    if (isUuid(messageId)) put("p_message_id", messageId) else put("p_message_id", JsonNull)
                    if (convId != null) put("p_conversation_id", convId) else put("p_conversation_id", JsonNull)
                    if (!roomId.isNullOrBlank()) put("p_room_id", roomId) else put("p_room_id", JsonNull)
                }
            ).data.trim().trim('"')
        }
    }

    suspend fun vaultListCases(
        status: String? = "pending",
        category: String? = null,
        page: Int = 0
    ): Result<VaultListResponse> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultListCases", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "vault_list_cases",
                parameters = buildJsonObject {
                    if (!status.isNullOrBlank()) put("p_status", status) else put("p_status", JsonNull)
                    if (!category.isNullOrBlank()) put("p_category", category) else put("p_category", JsonNull)
                    put("p_page", page)
                }
            ).decodeAs<VaultListResponse>()
        }
    }

    suspend fun vaultGetCase(caseId: String): Result<VaultCaseDetail> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultGetCase", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "vault_get_case",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                }
            ).decodeAs<VaultCaseDetail>()
        }
    }

    suspend fun vaultRevealItem(caseId: String): Result<VaultRevealResult> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultRevealItem", maxTransientRetries = 0) {
            val base = client.postgrest.rpc(
                function = "vault_reveal_item",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                }
            ).decodeAs<VaultRevealResult>()

            val signedUrl = when {
                !base.vaultMediaPath.isNullOrBlank() -> {
                    runCatching {
                        client.storage.from(SupabaseConfig.STORAGE_BUCKET_REVIEW_VAULT)
                            .createSignedUrl(path = base.vaultMediaPath, expiresIn = 120.seconds)
                    }.getOrNull()
                }
                base.itemRef.startsWith("http://") || base.itemRef.startsWith("https://") -> base.itemRef
                base.itemKind == "image" && base.itemRef.isNotBlank() && !base.itemRef.startsWith("[") -> {
                    runCatching {
                        client.storage.from(SupabaseConfig.STORAGE_BUCKET_PROFILE_IMAGES)
                            .publicUrl(base.itemRef)
                    }.getOrNull()
                }
                else -> null
            }
            base.copy(signedMediaUrl = signedUrl)
        }
    }

    suspend fun vaultDecide(
        caseId: String,
        action: String,
        reasonCode: String,
        note: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultDecide", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "vault_decide",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                    put("p_action", action)
                    put("p_reason_code", reasonCode)
                    put("p_note", note)
                }
            )
            Unit
        }
    }

    suspend fun vaultRequestBlock(
        caseId: String,
        reasonCode: String,
        note: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultRequestBlock", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "vault_request_block",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                    put("p_reason_code", reasonCode)
                    put("p_note", note)
                }
            )
            Unit
        }
    }

    suspend fun vaultApproveBlock(
        caseId: String,
        note: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultApproveBlock", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "vault_approve_block",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                    put("p_note", note)
                }
            )
            Unit
        }
    }

    suspend fun vaultReverseDisable(
        caseId: String,
        note: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("vaultReverseDisable", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "vault_reverse_disable",
                parameters = buildJsonObject {
                    put("p_case_id", caseId)
                    put("p_note", note)
                }
            )
            Unit
        }
    }

    suspend fun ownerListPreviewUsers(): Result<List<User>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("ownerListPreviewUsers", maxTransientRetries = 1) {
            val rows = client.postgrest.rpc(function = "owner_list_preview_users")
                .decodeList<ProfileDto>()
            rows.map { with(SupabaseMappers) { it.toDomain() } }
        }
    }

    suspend fun ownerLogPreviewAction(
        targetUserId: String?,
        action: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("ownerLogPreviewAction", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "owner_log_preview_action",
                parameters = buildJsonObject {
                    if (isUuid(targetUserId)) put("p_target_user_id", targetUserId) else put("p_target_user_id", JsonNull)
                    put("p_action", action)
                }
            )
            Unit
        }
    }

    suspend fun ownerFetchAuditLog(limit: Int = 50): Result<List<OwnerAuditLogEntry>> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        ResilienceGuardian.executeSupabaseCall("ownerFetchAuditLog", maxTransientRetries = 1) {
            client.postgrest.rpc(
                function = "owner_fetch_audit_log",
                parameters = buildJsonObject {
                    put("p_limit", limit.coerceIn(1, 200))
                }
            ).decodeList<OwnerAuditLogEntry>()
        }
    }

    suspend fun ownerTransferOwnership(targetUserId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val client = SupabaseClientProvider.getClientOrNull()
            ?: return@withContext Result.failure(IllegalStateException("Backend is not configured."))
        currentUid() ?: return@withContext Result.failure(IllegalStateException("Authentication required."))
        if (!isUuid(targetUserId)) {
            return@withContext Result.failure(IllegalArgumentException("Valid target user ID required."))
        }
        ResilienceGuardian.executeSupabaseCall("ownerTransferOwnership", maxTransientRetries = 0) {
            client.postgrest.rpc(
                function = "owner_transfer_ownership",
                parameters = buildJsonObject {
                    put("p_target_user_id", targetUserId)
                }
            )
            Unit
        }
    }

    private fun isUuid(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return runCatching { UUID.fromString(value) }.isSuccess
    }
}
