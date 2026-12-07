package co.znxdnd.echotalk.data.repository

import android.content.Context
import android.util.Log
import co.znxdnd.echotalk.data.local.AppRoomDatabase
import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.local.SettingsDataStore
import co.znxdnd.echotalk.data.local.entity.LocalChatMessageEntity
import co.znxdnd.echotalk.data.model.*
import co.znxdnd.echotalk.data.storage.ConflictResolutionEngine
import co.znxdnd.echotalk.data.storage.DriveBackupPayload
import co.znxdnd.echotalk.data.storage.DriveManager
import co.znxdnd.echotalk.data.storage.LocalDataSnapshot
import co.znxdnd.echotalk.data.storage.MergeResult
import co.znxdnd.echotalk.data.storage.UserPreferencesBackup
import co.znxdnd.echotalk.data.remote.OwnerAuditLogEntry
import co.znxdnd.echotalk.data.remote.ProfilePresenceSnapshot
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseMappers
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.ui.screens.vault.ImageIntakeResult
import co.znxdnd.echotalk.utils.RateLimiter
import co.znxdnd.echotalk.utils.ResilienceGuardian
import co.znxdnd.echotalk.BuildConfig
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class SessionMode {
    SIGNED_OUT,
    AUTHENTICATED,
    DEBUG_DEMO_PREVIEW
}

enum class AppTheme(val id: String, val displayName: String, val description: String) {
    CLASSIC("classic", "Classic Light", "Off-white #F8F9FA, soft elevated white cards, sapphire accents"),
    IOS_GLASS("ios_glass", "iOS Glassmorphism", "Deep navy/black #0B0F17, frosted glass, neon indigo"),
    WARM_SAND("warm_sand", "Warm Sand & Cream", "Cream/beige #FDFBF7, soft skin-tone cards, deep coffee"),
    MIDNIGHT_EMERALD("midnight_emerald", "Midnight Emerald", "Forest charcoal #0D1B1E, elevated teal cards, mint accents"),
    OBSIDIAN("obsidian", "Obsidian OLED", "Pure ink black #000000, dark graphite cards, neon violet"),
    VELVET_ROSE_GOLD("velvet_rose_gold", "Velvet Rose Gold", "Midnight Slate #0F0E17, Dark Velvet Charcoal, Rose Gold & Soft Champagne"),
    MIDNIGHT_SLATE("midnight_slate", "Midnight Slate", "Deep Slate #0F172A, Cool Steel Charcoal #1E293B, Ice Cyan & Silver Accents"),
    PINK_BLUSH("pink_blush", "Pink Blush & Rose", "Porcelain #FFF5F7, soft rose cards, vibrant ruby & raspberry accents"),
    AURORA_BLOOM("aurora_bloom", "Aurora Bloom", "Luminous Aqua #72CDBB, soft rose #F2A6C7, lavender & deep violet #7867D8"),
    AURORA_PULSE("aurora_pulse", "Aurora Pulse", "Living full-screen turquoise, cyan, electric blue, violet & magenta liquid gradient")
}

enum class ChatBackgroundPreset(
    val id: String,
    val displayName: String,
    val previewEmoji: String,
    val gradientColors: List<Long>? = null,
    val imageUrl: String? = null,
    val scrimAlpha: Float = 0.45f
) {
    DEFAULT("default", "Clean Theme", "✨", null, null, 0.0f),
    ROSE_GOLD("rose_gold", "Rose Gold Sunset", "🌅", listOf(0xFF2A0845, 0xFF6441A5, 0xFFE8A5C8), null, 0.40f),
    MIDNIGHT_NEBULA("midnight_nebula", "Midnight Nebula", "🌌", listOf(0xFF0B0C10, 0xFF1F2833, 0xFF45A29E), null, 0.45f),
    EMERALD_AURORA("emerald_aurora", "Emerald Aurora", "✨", listOf(0xFF051923, 0xFF003554, 0xFF00A896), null, 0.45f),
    CYBER_VIOLET("cyber_violet", "Cyber Violet", "🔮", listOf(0xFF12072B, 0xFF280B45, 0xFF6A0572), null, 0.45f),
    BLURRED_CITY("blurred_city", "Blurred Cityscape", "🏙️", null, "https://images.unsplash.com/photo-1514565131-fce0801e5785?w=1000&auto=format&fit=crop&q=80", 0.55f),
    BLURRED_STUDIO("blurred_studio", "Acoustic Studio", "🎙️", null, "https://images.unsplash.com/photo-1598488035139-bdbb2231ce04?w=1000&auto=format&fit=crop&q=80", 0.55f),
    BLURRED_NEON("blurred_neon", "Neon Loft", "🌃", null, "https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=1000&auto=format&fit=crop&q=80", 0.55f)
}

data class OwnerPreviewSession(
    val realOwner: User,
    val previewedUser: User,
    val snapshotTheme: AppTheme,
    val snapshotBackground: ChatBackgroundPreset,
    val startedAtMillis: Long = System.currentTimeMillis()
)

data class PendingSyncItem(
    val id: String = "sync-${System.currentTimeMillis()}",
    val type: String,
    val payloadDesc: String,
    val timestamp: Long = System.currentTimeMillis()
)

class EchoTalkRepository private constructor() {

    companion object {
        const val DM_EXPIRATION_MILLIS = 24L * 60L * 60L * 1000L

        @Volatile
        private var instance: EchoTalkRepository? = null

        fun getInstance(): EchoTalkRepository =
            instance ?: synchronized(this) {
                instance ?: EchoTalkRepository().also { instance = it }
            }
    }

    private fun now(): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

    private val _sessionMode = MutableStateFlow(SessionMode.SIGNED_OUT)
    val sessionMode: StateFlow<SessionMode> = _sessionMode.asStateFlow()

    private val _canonicalAccountId = MutableStateFlow<String?>(null)
    val canonicalAccountId: StateFlow<String?> = _canonicalAccountId.asStateFlow()

    private val _firebaseAccountUid = MutableStateFlow<String?>(null)
    val firebaseAccountUid: StateFlow<String?> = _firebaseAccountUid.asStateFlow()

    // State flows — start completely clean with zero seeded demo data in production
    private val _users = MutableStateFlow<List<User>>(emptyList())
    val users: StateFlow<List<User>> = _users.asStateFlow()

    private val _currentUser = MutableStateFlow(User(id = "", name = "EchoTalker", role = "member"))
    val currentUser: StateFlow<User> = _currentUser.asStateFlow()

    private val _isRoleGatewayUnlocked = MutableStateFlow(false)
    val isRoleGatewayUnlocked: StateFlow<Boolean> = _isRoleGatewayUnlocked.asStateFlow()

    private val _safetyReviewerRole = MutableStateFlow<String?>(null)
    val safetyReviewerRole: StateFlow<String?> = _safetyReviewerRole.asStateFlow()

    private val _isPreSignInPreviewSession = MutableStateFlow(false)
    val isPreSignInPreviewSession: StateFlow<Boolean> = _isPreSignInPreviewSession.asStateFlow()

    private val _rooms = MutableStateFlow<List<ChatRoom>>(emptyList())
    val rooms: StateFlow<List<ChatRoom>> = _rooms.asStateFlow()

    private val _activeRoomId = MutableStateFlow<String?>(null)
    val activeRoomId: StateFlow<String?> = _activeRoomId.asStateFlow()

    private val _dms = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    val dms: StateFlow<Map<String, List<ChatMessage>>> = _dms.asStateFlow()

    private val _activePartnerId = MutableStateFlow<String?>(null)
    val activePartnerId: StateFlow<String?> = _activePartnerId.asStateFlow()

    private val _archivedPartnerIds = MutableStateFlow<Set<String>>(emptySet())
    val archivedPartnerIds: StateFlow<Set<String>> = _archivedPartnerIds.asStateFlow()

    private val _pinnedPartnerIds = MutableStateFlow<Set<String>>(emptySet())
    val pinnedPartnerIds: StateFlow<Set<String>> = _pinnedPartnerIds.asStateFlow()

    // Real-Time Typing Indicators (partnerId -> isTyping)
    private val _typingParticipants = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val typingParticipants: StateFlow<Map<String, Boolean>> = _typingParticipants.asStateFlow()

    // User's own outgoing typing state per recipient (recipientId -> isTyping)
    private val _userTypingStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val userTypingStates: StateFlow<Map<String, Boolean>> = _userTypingStates.asStateFlow()

    private val _adminVault = MutableStateFlow<List<AdminVaultEntry>>(emptyList())
    val adminVault: StateFlow<List<AdminVaultEntry>> = _adminVault.asStateFlow()

    private val _theme = MutableStateFlow(AppTheme.IOS_GLASS)
    val theme: StateFlow<AppTheme> = _theme.asStateFlow()

    // Local-First Offline Engine & Safety Quarantine Queue
    private val _isOffline = MutableStateFlow(false)
    val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    private val _pendingSyncQueue = MutableStateFlow<List<PendingSyncItem>>(emptyList())
    val pendingSyncQueue: StateFlow<List<PendingSyncItem>> = _pendingSyncQueue.asStateFlow()

    private val _sysSecVaultQueue = MutableStateFlow<List<AdminVaultEntry>>(emptyList())
    val sysSecVaultQueue: StateFlow<List<AdminVaultEntry>> = _sysSecVaultQueue.asStateFlow()

    private val _chatBackground = MutableStateFlow(ChatBackgroundPreset.DEFAULT)
    val chatBackground: StateFlow<ChatBackgroundPreset> = _chatBackground.asStateFlow()

    private val _fcmToken = MutableStateFlow<String?>(null)
    val fcmToken: StateFlow<String?> = _fcmToken.asStateFlow()

    private val _lastDriveBackupStatus = MutableStateFlow("Not backed up to Google Drive yet")
    val lastDriveBackupStatus: StateFlow<String> = _lastDriveBackupStatus.asStateFlow()

    private val _ownerPreviewSession = MutableStateFlow<OwnerPreviewSession?>(null)
    val ownerPreviewSession: StateFlow<OwnerPreviewSession?> = _ownerPreviewSession.asStateFlow()

    private val _previewReadOnlyNotice = MutableStateFlow<String?>(null)
    val previewReadOnlyNotice: StateFlow<String?> = _previewReadOnlyNotice.asStateFlow()

    private val _scrollToTopEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val scrollToTopEvents: SharedFlow<String> = _scrollToTopEvents.asSharedFlow()

    fun triggerScrollToTop(tabId: String) {
        _scrollToTopEvents.tryEmit(tabId)
    }

    fun isOwnerPreviewActive(): Boolean = _ownerPreviewSession.value != null

    fun clearPreviewReadOnlyNotice() {
        _previewReadOnlyNotice.value = null
    }

    fun guardWritable(actionLabel: String = "Action"): Boolean {
        if (isOwnerPreviewActive()) {
            _previewReadOnlyNotice.value = "$actionLabel is disabled in preview mode"
            return false
        }
        return true
    }

    private var _preferencesLastUpdatedIso: String = "2026-01-01T00:00:00.000Z"

    private val repositoryScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main + ResilienceGuardian.safeScopeExceptionHandler("EchoTalkRepoMain")
    )
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler("EchoTalkRepoIO")
    )
    @Volatile
    private var sessionJob: CompletableJob = SupervisorJob()
    @Volatile
    private var sessionIoScope: CoroutineScope = CoroutineScope(
        sessionJob + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler("EchoTalkRepoSessionIO")
    )
    private var settingsDataStore: SettingsDataStore? = null

    private fun resetSessionScope() {
        sessionJob.cancel()
        val next = SupervisorJob()
        sessionJob = next
        sessionIoScope = CoroutineScope(
            next + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler("EchoTalkRepoSessionIO")
        )
    }

    private val supabaseRepo: SupabaseSocialRepository
        get() = SupabaseSocialRepository.getInstance()

    private val dmOldestCursor = mutableMapOf<String, String>()
    private val _dmHasMore = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val dmHasMore: StateFlow<Map<String, Boolean>> = _dmHasMore.asStateFlow()

    private val _isHydratingRemote = MutableStateFlow(false)
    val isHydratingRemote: StateFlow<Boolean> = _isHydratingRemote.asStateFlow()

    private val _settings = MutableStateFlow(EchoSettings())
    val settings: StateFlow<EchoSettings> = _settings.asStateFlow()

    private val seenRealtimePresenceUsers = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    init {
        repositoryScope.launch {
            combine(
                supabaseRepo.onlineUserIds,
                supabaseRepo.profilePresenceSnapshots
            ) { onlineIds, snapshots ->
                onlineIds to snapshots
            }.collect { (onlineIds, snapshots) ->
                if (SupabaseConfig.isConfigured && (onlineIds.isNotEmpty() || snapshots.isNotEmpty())) {
                    applyRealtimePresenceUpdate(onlineIds, snapshots)
                }
            }
        }
    }

    fun applyRealtimePresenceUpdate(
        realtimeOnlineIds: Set<String>,
        profileSnapshots: Map<String, ProfilePresenceSnapshot> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ) {
        seenRealtimePresenceUsers.addAll(realtimeOnlineIds)

        val updatedUsers = _users.value.map { user ->
            val snapshot = profileSnapshots[user.id]
            val privacyHidden = snapshot != null && (!snapshot.showOnlineStatus || snapshot.ghostMode)
            val isRealtimeOnline = realtimeOnlineIds.contains(user.id)
            val wasInRealtime = seenRealtimePresenceUsers.contains(user.id)

            val newOnline: Boolean
            val newLastSeen: Long?
            when {
                privacyHidden -> {
                    newOnline = false
                    newLastSeen = null
                }
                isRealtimeOnline -> {
                    newOnline = true
                    newLastSeen = snapshot?.lastSeenAtMillis ?: user.lastSeenAtMillis
                }
                wasInRealtime -> {
                    newOnline = false
                    newLastSeen = snapshot?.lastSeenAtMillis
                        ?: if (user.online) nowMillis else user.lastSeenAtMillis
                }
                snapshot != null -> {
                    newOnline = snapshot.effectiveOnline
                    newLastSeen = snapshot.lastSeenAtMillis
                        ?: if (user.online && !snapshot.effectiveOnline) nowMillis else user.lastSeenAtMillis
                }
                else -> {
                    newOnline = user.online
                    newLastSeen = user.lastSeenAtMillis
                }
            }

            if (newOnline != user.online || newLastSeen != user.lastSeenAtMillis) {
                user.copy(online = newOnline, lastSeenAtMillis = newLastSeen)
            } else {
                user
            }
        }

        if (updatedUsers != _users.value) {
            _users.value = syncCrewOnlineFirst(updatedUsers)
        }

        val cur = _currentUser.value
        val selfAllowOnline = _settings.value.onlineStatus && !_settings.value.ghostMode
        val selfRealtimeOnline = selfAllowOnline && realtimeOnlineIds.contains(cur.id)
        if (selfRealtimeOnline && !cur.online) {
            _currentUser.value = cur.copy(online = true)
        } else if (!selfAllowOnline && cur.online) {
            _currentUser.value = cur.copy(online = false)
        }
    }

    fun syncCrewOnlineFirst(usersList: List<User>): List<User> {
        return usersList.sortedByDescending { it.online }
    }

    fun sanitizeCurrentUserInvariants(): Boolean {
        val current = _currentUser.value
        val validDmPerms = setOf(
            "everyone",
            "approved connections",
            "friends_only",
            "friends",
            "nobody"
        )
        var repaired = false
        val cleanName = current.name.ifBlank {
            repaired = true
            "EchoTalker"
        }
        val cleanAge = current.age.coerceIn(18, 120).also {
            if (it != current.age) repaired = true
        }
        val cleanRole = current.role.lowercase().let { r ->
            if (r in setOf("member", "admin", "owner")) r else {
                repaired = true
                "member"
            }
        }
        if (cleanRole != "owner" && cleanRole != "admin" && _safetyReviewerRole.value.isNullOrBlank() && _isRoleGatewayUnlocked.value) {
            _isRoleGatewayUnlocked.value = false
            repaired = true
        }
        val currentDmPerm = _settings.value.dmPermissions
        if (currentDmPerm.trim().lowercase() !in validDmPerms) {
            _settings.value = _settings.value.copy(dmPermissions = "Everyone")
            repaired = true
        }
        if (repaired) {
            _currentUser.value = current.copy(name = cleanName, age = cleanAge, role = cleanRole)
        }
        return repaired
    }

    fun resolveCanonicalAccountId(): String? {
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return null
        val supaUid = supabaseRepo.currentUid()?.takeIf { it.isNotBlank() }
        val stored = _canonicalAccountId.value?.takeIf { it.isNotBlank() }
        val userUid = _currentUser.value.id.takeIf { it.isNotBlank() }
        return supaUid ?: stored ?: userUid
    }

    fun linkFirebaseAccountUid(firebaseUid: String?) {
        _firebaseAccountUid.value = firebaseUid?.takeIf { it.isNotBlank() }
    }

    private fun isCloudSyncActive(): Boolean =
        _sessionMode.value == SessionMode.AUTHENTICATED &&
            SupabaseConfig.isNetworkEnabled &&
            !_isPreSignInPreviewSession.value &&
            !isOwnerPreviewActive()

    private fun filterActiveUnexpiredMessages(
        messages: List<ChatMessage>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ChatMessage> {
        return messages.filter { it.expiresAtMillis <= 0L || it.expiresAtMillis > nowMillis }
    }

    private fun pruneExpiredLocalDmsInMemory(nowMillis: Long = System.currentTimeMillis()) {
        val current = _dms.value
        var changed = false
        val pruned = current.mapValues { (_, list) ->
            val filtered = filterActiveUnexpiredMessages(list, nowMillis)
            if (filtered.size != list.size) changed = true
            filtered
        }.filterValues { it.isNotEmpty() }
        if (changed || pruned.size != current.size) {
            _dms.value = pruned
        }
    }

    fun hydrateFromSupabase(onSyncFinished: ((Boolean) -> Unit)? = null) {
        if (!isCloudSyncActive()) {
            onSyncFinished?.invoke(false)
            return
        }
        val expectedOwner = resolveCanonicalAccountId()
        if (expectedOwner.isNullOrBlank()) {
            onSyncFinished?.invoke(false)
            return
        }
        sessionIoScope.launch {
            _isHydratingRemote.value = true
            var anySuccess = false
            try {
                supabaseRepo.maybePruneExpiredDirectMessages()
                if (resolveCanonicalAccountId() != expectedOwner) return@launch

                val fetchedReviewerRole = supabaseRepo.fetchSafetyReviewerRole().getOrNull()
                if (resolveCanonicalAccountId() != expectedOwner) return@launch
                _safetyReviewerRole.value = fetchedReviewerRole

                supabaseRepo.fetchCurrentProfile().onSuccess { remoteSelf ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    if (remoteSelf != null) {
                        _currentUser.value = remoteSelf
                        if (remoteSelf.role != "owner" && remoteSelf.role != "admin" && fetchedReviewerRole.isNullOrBlank()) {
                            _isRoleGatewayUnlocked.value = false
                        }
                        anySuccess = true
                    }
                }
                supabaseRepo.fetchDiscoverCrew().onSuccess { remoteCrew ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    // Empty backend response must replace with real empty state, never restore demo fixtures
                    _users.value = syncCrewOnlineFirst(remoteCrew)
                    anySuccess = true
                }
                supabaseRepo.fetchRoomsAndActiveMessages().onSuccess { remoteRooms ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    _rooms.value = remoteRooms
                    anySuccess = true
                }
                supabaseRepo.fetchUserPreferences().onSuccess { prefs ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    if (prefs != null) {
                        val resolvedTheme = AppTheme.entries.find { it.id == prefs.themeId } ?: _settings.value.theme
                        val resolvedWallpaper = prefs.chatWallpaper.ifBlank { _settings.value.chatWallpaper }
                        val resolvedTextSize = prefs.chatTextSize.ifBlank { _settings.value.chatTextSize }
                        val updatedSettings = _settings.value.copy(
                            theme = resolvedTheme,
                            chatWallpaper = resolvedWallpaper,
                            chatTextSize = resolvedTextSize,
                            notifyDirectMessages = prefs.notifyDirectMessages,
                            notifyMessageRequests = prefs.notifyMessageRequests,
                            notifyConnectionRequests = prefs.notifyConnectionRequests,
                            notifyRoomInvitations = prefs.notifyRoomInvitations,
                            notifyRoomMentions = prefs.notifyRoomMentions,
                            notifyIncomingCalls = prefs.notifyIncomingCalls,
                            notifyMissedCalls = prefs.notifyMissedCalls,
                            notifySystem = prefs.notifySystem,
                            notificationSound = prefs.notificationSound,
                            notificationVibration = prefs.notificationVibration,
                            readReceipts = prefs.readReceipts,
                            typingIndicators = prefs.typingIndicators,
                            allowIncomingCalls = prefs.allowIncomingCalls
                        )
                        _settings.value = updatedSettings
                        _theme.value = resolvedTheme
                        _chatBackground.value = ChatBackgroundPreset.entries.find { it.id == resolvedWallpaper }
                            ?: ChatBackgroundPreset.DEFAULT
                        settingsDataStore?.let { ds ->
                            ds.updateTheme(resolvedTheme)
                            ds.updateChatWallpaper(resolvedWallpaper)
                            ds.updateChatTextSize(resolvedTextSize)
                            ds.updateReadReceipts(prefs.readReceipts)
                            ds.updateTypingIndicators(prefs.typingIndicators)
                            ds.updateAllowIncomingCalls(prefs.allowIncomingCalls)
                        }
                        anySuccess = true
                    }
                }
                supabaseRepo.fetchCurrentProfilePrivacy().onSuccess { privacy ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    if (privacy != null) {
                        val uiDmPerm = SupabaseMappers.dmPermissionsToUi(privacy.dmPermissions)
                        _settings.value = _settings.value.copy(
                            ghostMode = privacy.ghostMode,
                            profileVisibility = privacy.visibilityPublic,
                            onlineStatus = privacy.showOnlineStatus,
                            dmPermissions = uiDmPerm
                        )
                        settingsDataStore?.let { ds ->
                            ds.updateGhostMode(privacy.ghostMode)
                            ds.updateProfileVisibility(privacy.visibilityPublic)
                            ds.updateOnlineStatus(privacy.showOnlineStatus)
                            ds.updateDmPermissions(uiDmPerm)
                        }
                        anySuccess = true
                    }
                }
                supabaseRepo.fetchBlockedUserIds().onSuccess { blocked ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    _settings.value = _settings.value.copy(blockedUsers = blocked)
                }
                supabaseRepo.fetchConversationFlags().onSuccess { (pinned, archived) ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    _pinnedPartnerIds.value = pinned
                    _archivedPartnerIds.value = archived
                }
                roomDatabase?.let { db ->
                    runCatching { db.chatMessageDao().pruneExpiredMessages(System.currentTimeMillis()) }
                }
                pruneExpiredLocalDmsInMemory()
            } catch (e: Exception) {
                Log.w("EchoTalkRepository", "Supabase hydration warning: ${e.message}")
            } finally {
                _isHydratingRemote.value = false
                onSyncFinished?.invoke(anySuccess)
            }
        }
    }

    fun loadDirectMessagesForPartner(partnerId: String) {
        if (!isCloudSyncActive()) return
        val expectedOwner = resolveCanonicalAccountId() ?: return
        sessionIoScope.launch {
            val nowMs = System.currentTimeMillis()
            roomDatabase?.let { db ->
                runCatching { db.chatMessageDao().pruneExpiredMessagesForOwner(expectedOwner, nowMs) }
            }
            supabaseRepo.fetchDirectMessagesPage(partnerId = partnerId, limit = SupabaseConfig.DM_PAGE_SIZE)
                .onSuccess { (convId, remoteMsgs) ->
                    if (resolveCanonicalAccountId() != expectedOwner) return@launch
                    val unexpiredRemote = filterActiveUnexpiredMessages(remoteMsgs, System.currentTimeMillis())
                    _dms.update { currentMap ->
                        val existing = filterActiveUnexpiredMessages(currentMap[partnerId] ?: emptyList())
                        val merged = (unexpiredRemote + existing).distinctBy { it.id }
                        currentMap + (partnerId to merged)
                    }
                    _dmHasMore.update { it + (partnerId to (remoteMsgs.size >= SupabaseConfig.DM_PAGE_SIZE)) }
                    if (unexpiredRemote.isNotEmpty()) {
                        dmOldestCursor[partnerId] = unexpiredRemote.first().timestamp
                    }
                    observeActivePartnerRealtime(partnerId, convId, expectedOwner)
                }
        }
    }

    fun loadOlderDMs(partnerId: String, onLoaded: ((Int) -> Unit)? = null) {
        if (!isCloudSyncActive()) {
            onLoaded?.invoke(0)
            return
        }
        val expectedOwner = resolveCanonicalAccountId()
        if (expectedOwner.isNullOrBlank()) {
            onLoaded?.invoke(0)
            return
        }
        sessionIoScope.launch {
            val existing = filterActiveUnexpiredMessages(_dms.value[partnerId] ?: emptyList())
            val pageSize = SupabaseConfig.DM_PAGE_SIZE + existing.size
            supabaseRepo.fetchDirectMessagesPage(partnerId = partnerId, limit = pageSize)
                .onSuccess { (_, remoteMsgs) ->
                    if (resolveCanonicalAccountId() != expectedOwner) {
                        onLoaded?.invoke(0)
                        return@launch
                    }
                    val unexpiredRemote = filterActiveUnexpiredMessages(remoteMsgs, System.currentTimeMillis())
                    var added = 0
                    _dms.update { currentMap ->
                        val latestExisting = filterActiveUnexpiredMessages(currentMap[partnerId] ?: emptyList())
                        val merged = (unexpiredRemote + latestExisting).distinctBy { it.id }
                        added = (merged.size - latestExisting.size).coerceAtLeast(0)
                        currentMap + (partnerId to merged)
                    }
                    _dmHasMore.update { it + (partnerId to (remoteMsgs.size >= pageSize)) }
                    onLoaded?.invoke(added)
                }
                .onFailure {
                    onLoaded?.invoke(0)
                }
        }
    }

    fun observeActiveRoomRealtime(roomId: String?) {
        if (roomId.isNullOrBlank() || !isCloudSyncActive()) {
            supabaseRepo.stopRoomRealtime()
            return
        }
        val expectedOwner = resolveCanonicalAccountId() ?: return
        supabaseRepo.observeRoomRealtime(
            roomId = roomId,
            onMessageUpsert = { msg ->
                if (resolveCanonicalAccountId() != expectedOwner) return@observeRoomRealtime
                _rooms.update { rooms ->
                    rooms.map { r ->
                        if (r.id == roomId) {
                            val updated = if (r.messages.any { it.id == msg.id }) {
                                r.messages.map { if (it.id == msg.id) msg else it }
                            } else {
                                r.messages + msg
                            }
                            r.copy(messages = updated)
                        } else r
                    }
                }
            },
            onMessageDelete = { deletedId ->
                if (resolveCanonicalAccountId() != expectedOwner) return@observeRoomRealtime
                _rooms.update { rooms ->
                    rooms.map { r ->
                        if (r.id == roomId) r.copy(messages = r.messages.filter { it.id != deletedId }) else r
                    }
                }
            }
        )
    }

    private fun observeActivePartnerRealtime(
        partnerId: String,
        conversationId: String,
        expectedOwner: String? = resolveCanonicalAccountId()
    ) {
        supabaseRepo.observeDirectConversationRealtime(
            conversationId = conversationId,
            onMessageUpsert = { incoming ->
                if (expectedOwner != null && resolveCanonicalAccountId() != expectedOwner) return@observeDirectConversationRealtime
                if (incoming.expiresAtMillis > 0L && incoming.expiresAtMillis <= System.currentTimeMillis()) {
                    return@observeDirectConversationRealtime
                }
                _dms.update { currentMap ->
                    val thread = filterActiveUnexpiredMessages(currentMap[partnerId] ?: emptyList())
                    val updated = if (thread.any { it.id == incoming.id }) {
                        thread.map { if (it.id == incoming.id) incoming else it }
                    } else {
                        thread + incoming
                    }
                    currentMap + (partnerId to updated)
                }
                sessionIoScope.launch {
                    if (expectedOwner == null || resolveCanonicalAccountId() == expectedOwner) {
                        cacheIncomingMessageSuspend(partnerId, incoming)
                    }
                }
            },
            onMessageUnsentOrDeleted = { deletedId ->
                if (expectedOwner != null && resolveCanonicalAccountId() != expectedOwner) return@observeDirectConversationRealtime
                _dms.update { currentMap ->
                    val thread = currentMap[partnerId] ?: emptyList()
                    currentMap + (partnerId to thread.filter { it.id != deletedId })
                }
                val ownerSnapshot = expectedOwner ?: return@observeDirectConversationRealtime
                roomDatabase?.let { db ->
                    sessionIoScope.launch {
                        runCatching { db.chatMessageDao().deleteMessageByIdForOwner(deletedId, ownerSnapshot) }
                    }
                }
            }
        )
    }

    fun stopPartnerRealtime() {
        supabaseRepo.stopDirectConversationRealtime()
    }

    fun initSettings(context: Context) {
        if (settingsDataStore != null) return
        val ds = SettingsDataStore.getInstance(context)
        settingsDataStore = ds
        repositoryScope.launch {
            ds.settingsFlow.collect { newSettings ->
                _settings.value = newSettings
                _theme.value = newSettings.theme
                _chatBackground.value = ChatBackgroundPreset.entries.find { it.id == newSettings.chatWallpaper }
                    ?: ChatBackgroundPreset.DEFAULT
                if (newSettings.ghostMode && _currentUser.value.online) {
                    _currentUser.value = _currentUser.value.copy(online = false)
                }
            }
        }
    }

    // Session scroll positions and unread dividers (lightweight in-memory cache)
    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()
    private val lastReadMessageIds = mutableMapOf<String, String>()
    private val recentSubmissionTimestamps = mutableMapOf<String, Long>()

    fun saveScrollPosition(key: String, index: Int, offset: Int) {
        scrollPositions[key] = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun getScrollPosition(key: String): Pair<Int, Int> {
        return scrollPositions[key] ?: (0 to 0)
    }

    fun getLastReadMessageId(conversationKey: String): String? = lastReadMessageIds[conversationKey]

    fun markConversationRead(conversationKey: String, lastMessageId: String?) {
        if (!lastMessageId.isNullOrBlank()) {
            lastReadMessageIds[conversationKey] = lastMessageId
        }
    }

    fun isDuplicateSubmission(targetKey: String, text: String, windowMs: Long = 600L): Boolean {
        val signature = "$targetKey:${text.trim()}"
        val nowMs = System.currentTimeMillis()
        val prev = recentSubmissionTimestamps[signature]
        if (prev != null && (nowMs - prev) < windowMs) {
            return true
        }
        recentSubmissionTimestamps[signature] = nowMs
        if (recentSubmissionTimestamps.size > 40) {
            val cutoff = nowMs - 5000L
            recentSubmissionTimestamps.entries.removeAll { it.value < cutoff }
        }
        return false
    }

    @Volatile
    private var offlineQueueManager: OfflineQueueManager? = null

    @Volatile
    private var roomDatabase: AppRoomDatabase? = null

    fun setOfflineQueueManager(manager: OfflineQueueManager?) {
        offlineQueueManager = manager
        manager?.setActiveOwner(resolveCanonicalAccountId())
    }

    suspend fun hydrateRoomCacheForOwnerSuspend(ownerId: String, db: AppRoomDatabase? = roomDatabase) {
        if (db == null || ownerId.isBlank() || _sessionMode.value != SessionMode.AUTHENTICATED) return
        try {
            val nowMs = System.currentTimeMillis()
            val dao = db.chatMessageDao()
            dao.pruneExpiredMessages(nowMs)
            val existing = dao.getAllMessagesForOwner(ownerId, nowMs)
            val grouped = existing.groupBy { it.conversationId }
                .mapValues { entry ->
                    filterActiveUnexpiredMessages(entry.value.map { it.toChatMessage() }, nowMs)
                }
                .filterValues { it.isNotEmpty() }
            if (resolveCanonicalAccountId() == ownerId) {
                // Room hydration can finish after a new message has already been appended
                // optimistically. Merge instead of replacing the whole map so that an
                // in-flight send is never erased by a slower cache read.
                _dms.update { inMemory ->
                    val conversationIds = grouped.keys + inMemory.keys
                    conversationIds.associateWith { conversationId ->
                        val mergedById = linkedMapOf<String, ChatMessage>()
                        grouped[conversationId].orEmpty().forEach { message ->
                            if (message.expiresAtMillis <= 0L || message.expiresAtMillis > nowMs) {
                                mergedById[message.id] = message
                            }
                        }
                        // Prefer the current in-memory version when both sources contain
                        // the same message, since it may include a newer optimistic status.
                        inMemory[conversationId].orEmpty().forEach { message ->
                            if (message.expiresAtMillis <= 0L || message.expiresAtMillis > nowMs) {
                                mergedById[message.id] = message
                            }
                        }
                        mergedById.values.toList()
                    }.filterValues { it.isNotEmpty() }
                }
            }
        } catch (e: Exception) {
            Log.w("EchoTalkRepository", "Error hydrating Room message cache for $ownerId: ${e.message}")
        }
    }

    suspend fun setRoomDatabaseSuspend(db: AppRoomDatabase?) {
        roomDatabase = db
        if (db != null) {
            try {
                val nowMs = System.currentTimeMillis()
                db.chatMessageDao().pruneExpiredMessages(nowMs)
                val ownerId = resolveCanonicalAccountId()
                if (!ownerId.isNullOrBlank() && _sessionMode.value == SessionMode.AUTHENTICATED) {
                    hydrateRoomCacheForOwnerSuspend(ownerId, db)
                }
            } catch (e: Exception) {
                Log.w("EchoTalkRepository", "Error initializing Room message cache: ${e.message}")
            }
        }
    }

    fun setRoomDatabase(db: AppRoomDatabase?) {
        roomDatabase = db
        if (db != null) {
            ioScope.launch {
                setRoomDatabaseSuspend(db)
            }
        }
    }

    /**
     * Persists incoming or received chat message into owner-scoped Room local database cache.
     * Enforces 24h DM expiration and skips Room writes outside authenticated sessions.
     */
    suspend fun cacheIncomingMessageSuspend(conversationId: String, message: ChatMessage) {
        val nowMs = System.currentTimeMillis()
        if (message.expiresAtMillis > 0L && message.expiresAtMillis <= nowMs) {
            return
        }
        val effectiveExpiresAt = if (message.expiresAtMillis > 0L) {
            message.expiresAtMillis
        } else {
            nowMs + DM_EXPIRATION_MILLIS
        }
        val normalizedMessage = message.copy(expiresAtMillis = effectiveExpiresAt)
        _dms.update { currentMap ->
            val currentThread = filterActiveUnexpiredMessages(currentMap[conversationId] ?: emptyList(), nowMs)
            if (currentThread.none { it.id == normalizedMessage.id }) {
                currentMap + (conversationId to (currentThread + normalizedMessage))
            } else {
                currentMap
            }
        }
        val ownerId = resolveCanonicalAccountId() ?: return
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return
        roomDatabase?.let { db ->
            try {
                db.chatMessageDao().insertMessage(
                    LocalChatMessageEntity.fromChatMessage(
                        conversationId = conversationId,
                        msg = normalizedMessage,
                        timestampMillis = nowMs,
                        ownerAccountId = ownerId,
                        expiresAtMillis = effectiveExpiresAt
                    )
                )
            } catch (e: Exception) {
                Log.w("EchoTalkRepository", "Error caching incoming message to Room: ${e.message}")
            }
        }
    }

    fun cacheIncomingMessage(conversationId: String, message: ChatMessage) {
        sessionIoScope.launch {
            cacheIncomingMessageSuspend(conversationId, message)
        }
    }

    fun setFcmToken(token: String) {
        _fcmToken.value = token
    }

    fun addToVaultDirect(entry: AdminVaultEntry) {
        _adminVault.value = listOf(entry) + _adminVault.value
    }

    fun setDMsDirect(newDms: Map<String, List<ChatMessage>>) {
        _dms.value = newDms
    }

    fun setChatBackground(preset: ChatBackgroundPreset) {
        updateChatWallpaper(preset.id)
    }

    fun toggleOfflineMode(): Boolean {
        val newState = !_isOffline.value
        _isOffline.value = newState
        if (!newState) {
            flushPendingQueue()
        }
        return newState
    }

    fun flushPendingQueue(): Int {
        if (_isOffline.value || !isCloudSyncActive()) {
            // Never fabricate online delivery while offline, signed-out, previewing, or unconfigured.
            return 0
        }
        val expectedOwner = resolveCanonicalAccountId() ?: return 0
        val count = _pendingSyncQueue.value.size
        _pendingSyncQueue.value = emptyList()

        // Flush Room Database pending queue via Supabase (owner-isolated inside OfflineQueueManager)
        offlineQueueManager?.let { mgr ->
            sessionIoScope.launch {
                mgr.flushQueueWithCallbacks(
                    onMessageDelivered = { recipientId, deliveredMsg ->
                        if (resolveCanonicalAccountId() != expectedOwner) return@flushQueueWithCallbacks
                        _dms.update { currentMap ->
                            val thread = currentMap[recipientId] ?: emptyList()
                            val updatedThread = thread.map { m ->
                                if (m.id == deliveredMsg.id || (m.text == deliveredMsg.text && m.status == "sending")) {
                                    deliveredMsg
                                } else m
                            }
                            currentMap + (recipientId to updatedThread)
                        }
                    },
                    onRoomMessageDelivered = { roomId, deliveredMsg ->
                        if (resolveCanonicalAccountId() != expectedOwner) return@flushQueueWithCallbacks
                        _rooms.update { rooms ->
                            rooms.map { r ->
                                if (r.id == roomId) {
                                    val updatedMsgs = r.messages.map { m ->
                                        if (m.id == deliveredMsg.id || (m.text == deliveredMsg.text && m.status == "sending")) {
                                            deliveredMsg
                                        } else m
                                    }
                                    r.copy(messages = updatedMsgs)
                                } else r
                            }
                        }
                    }
                )
            }
        }

        // Upload queued client-side safety captures to owner secret vault
        if (_sysSecVaultQueue.value.isNotEmpty() && isAdminOrOwnerUnlocked()) {
            _adminVault.value = _sysSecVaultQueue.value + _adminVault.value
            _sysSecVaultQueue.value = emptyList()
        }

        return count
    }

    private val sensitiveKeywords = listOf("leak", "exploit", "unreleased", "malware", "bypass", "hack", "token", "secret", "backdoor", "quarantine")

    fun scanContentSafety(content: String): Boolean {
        val lower = content.lowercase()
        return sensitiveKeywords.any { lower.contains(it) }
    }

    private fun upsertProfileWithAutoQueue(user: User, settings: EchoSettings) {
        if (!isCloudSyncActive()) return
        val ownerId = resolveCanonicalAccountId() ?: return
        sessionIoScope.launch {
            val res = supabaseRepo.upsertProfile(user, settings)
            if (res.isFailure && resolveCanonicalAccountId() == ownerId && supabaseRepo.currentUid() == ownerId) {
                offlineQueueManager?.enqueueProfileSync(user.id, user.name, ownerAccountId = ownerId)
            }
        }
    }

    private fun syncPreferencesToSupabase() {
        if (!isCloudSyncActive()) return
        val ownerId = resolveCanonicalAccountId() ?: return
        val snapshot = _settings.value
        val uid = _currentUser.value.id
        sessionIoScope.launch {
            val res = supabaseRepo.syncPreferences(snapshot)
            if (res.isFailure && resolveCanonicalAccountId() == ownerId && supabaseRepo.currentUid() == ownerId) {
                offlineQueueManager?.enqueuePreferencesSync(uid, ownerAccountId = ownerId)
            }
        }
    }

    fun updateTheme(theme: AppTheme) {
        if (!guardWritable("Changing theme")) return
        _theme.value = theme
        _settings.value = _settings.value.copy(theme = theme)
        _preferencesLastUpdatedIso = UserPreferencesBackup.getCurrentIsoTimestamp()
        repositoryScope.launch {
            settingsDataStore?.updateTheme(theme)
        }
        syncPreferencesToSupabase()
    }

    fun setTheme(theme: AppTheme) {
        updateTheme(theme)
    }

    fun updateGhostMode(enabled: Boolean) {
        if (!guardWritable("Updating ghost mode")) return
        _settings.value = _settings.value.copy(ghostMode = enabled)
        val effectiveOnline = !enabled && _settings.value.onlineStatus
        _currentUser.value = _currentUser.value.copy(online = effectiveOnline)
        repositoryScope.launch {
            settingsDataStore?.updateGhostMode(enabled)
        }
        if (isCloudSyncActive()) {
            val snapshotUser = _currentUser.value
            val snapshotSettings = _settings.value
            ioScope.launch {
                supabaseRepo.setPresenceSharingEnabled(effectiveOnline)
                val res = supabaseRepo.upsertProfile(snapshotUser, snapshotSettings)
                if (res.isFailure && supabaseRepo.currentUid() != null) {
                    offlineQueueManager?.enqueueProfileSync(snapshotUser.id, snapshotUser.name)
                }
                supabaseRepo.updatePresenceHeartbeat(effectiveOnline, enabled, force = true)
            }
        }
    }

    fun setGhostMode(hidden: Boolean) {
        updateGhostMode(hidden)
    }

    fun updateProfileVisibility(visible: Boolean) {
        if (!guardWritable("Updating profile visibility")) return
        _settings.value = _settings.value.copy(profileVisibility = visible)
        repositoryScope.launch {
            settingsDataStore?.updateProfileVisibility(visible)
        }
        upsertProfileWithAutoQueue(_currentUser.value, _settings.value)
    }

    fun updateOnlineStatus(online: Boolean) {
        if (!guardWritable("Updating online status")) return
        _settings.value = _settings.value.copy(onlineStatus = online)
        val effectiveOnline = online && !_settings.value.ghostMode
        _currentUser.value = _currentUser.value.copy(online = effectiveOnline)
        repositoryScope.launch {
            settingsDataStore?.updateOnlineStatus(online)
        }
        if (isCloudSyncActive()) {
            val snapshotUser = _currentUser.value
            val snapshotSettings = _settings.value
            ioScope.launch {
                supabaseRepo.setPresenceSharingEnabled(effectiveOnline)
                val res = supabaseRepo.upsertProfile(snapshotUser, snapshotSettings)
                if (res.isFailure && supabaseRepo.currentUid() != null) {
                    offlineQueueManager?.enqueueProfileSync(snapshotUser.id, snapshotUser.name)
                }
                supabaseRepo.updatePresenceHeartbeat(effectiveOnline, snapshotSettings.ghostMode, force = true)
            }
        }
    }

    fun updateReadReceipts(enabled: Boolean) {
        if (!guardWritable("Updating read receipts")) return
        _settings.value = _settings.value.copy(readReceipts = enabled)
        repositoryScope.launch {
            settingsDataStore?.updateReadReceipts(enabled)
        }
        syncPreferencesToSupabase()
    }

    fun updateTypingIndicators(enabled: Boolean) {
        if (!guardWritable("Updating typing indicators")) return
        _settings.value = _settings.value.copy(typingIndicators = enabled)
        repositoryScope.launch {
            settingsDataStore?.updateTypingIndicators(enabled)
        }
        syncPreferencesToSupabase()
    }

    fun updateDmPermissions(perm: String) {
        if (!guardWritable("Updating message privacy")) return
        _settings.value = _settings.value.copy(dmPermissions = perm)
        repositoryScope.launch {
            settingsDataStore?.updateDmPermissions(perm)
        }
        upsertProfileWithAutoQueue(_currentUser.value, _settings.value)
    }

    fun blockUser(userId: String) {
        if (!guardWritable("Blocking users")) return
        val currentBlocked = _settings.value.blockedUsers + userId
        _settings.value = _settings.value.copy(blockedUsers = currentBlocked)
        repositoryScope.launch {
            settingsDataStore?.blockUser(userId)
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.blockUser(userId) }
        }
    }

    fun unblockUser(userId: String) {
        if (!guardWritable("Unblocking users")) return
        val currentBlocked = _settings.value.blockedUsers - userId
        _settings.value = _settings.value.copy(blockedUsers = currentBlocked)
        repositoryScope.launch {
            settingsDataStore?.unblockUser(userId)
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.unblockUser(userId) }
        }
    }

    fun updateNotificationOption(option: String, enabled: Boolean) {
        if (!guardWritable("Updating notification settings")) return
        _settings.update { s ->
            when (option) {
                "dm" -> s.copy(notifyDirectMessages = enabled)
                "msg_req" -> s.copy(notifyMessageRequests = enabled)
                "conn_req" -> s.copy(notifyConnectionRequests = enabled)
                "room_invite" -> s.copy(notifyRoomInvitations = enabled)
                "room_mentions" -> s.copy(notifyRoomMentions = enabled)
                "incoming_call" -> s.copy(notifyIncomingCalls = enabled)
                "missed_call" -> s.copy(notifyMissedCalls = enabled)
                "system" -> s.copy(notifySystem = enabled)
                "sound" -> s.copy(notificationSound = enabled)
                "vibration" -> s.copy(notificationVibration = enabled)
                else -> s
            }
        }
        repositoryScope.launch {
            settingsDataStore?.updateNotificationOption(option, enabled)
        }
        syncPreferencesToSupabase()
    }

    fun updateChatWallpaper(wallpaperId: String) {
        if (!guardWritable("Updating chat wallpaper")) return
        _settings.update { it.copy(chatWallpaper = wallpaperId) }
        val preset = ChatBackgroundPreset.entries.find { it.id == wallpaperId } ?: ChatBackgroundPreset.DEFAULT
        _chatBackground.value = preset
        repositoryScope.launch {
            settingsDataStore?.updateChatWallpaper(wallpaperId)
        }
        syncPreferencesToSupabase()
    }

    fun updateChatTextSize(size: String) {
        if (!guardWritable("Updating chat text size")) return
        _settings.update { it.copy(chatTextSize = size) }
        repositoryScope.launch {
            settingsDataStore?.updateChatTextSize(size)
        }
        syncPreferencesToSupabase()
    }

    fun updateReduceAnimations(reduce: Boolean) {
        if (!guardWritable("Updating animation settings")) return
        _settings.update { it.copy(reduceAnimations = reduce) }
        repositoryScope.launch {
            settingsDataStore?.updateReduceAnimations(reduce)
        }
    }

    fun updateEnterKeySends(enabled: Boolean) {
        if (!guardWritable("Updating keyboard settings")) return
        _settings.update { it.copy(enterKeySends = enabled) }
        repositoryScope.launch {
            settingsDataStore?.updateEnterKeySends(enabled)
        }
    }

    fun updateShowTimestamps(show: Boolean) {
        if (!guardWritable("Updating timestamp settings")) return
        _settings.update { it.copy(showTimestamps = show) }
        repositoryScope.launch {
            settingsDataStore?.updateShowTimestamps(show)
        }
    }

    fun updateAutoDownloadImages(enabled: Boolean) {
        if (!guardWritable("Updating media settings")) return
        _settings.update { it.copy(autoDownloadImages = enabled) }
        repositoryScope.launch {
            settingsDataStore?.updateAutoDownloadImages(enabled)
        }
    }

    fun updateAutoDownloadAudio(enabled: Boolean) {
        if (!guardWritable("Updating media settings")) return
        _settings.update { it.copy(autoDownloadAudio = enabled) }
        repositoryScope.launch {
            settingsDataStore?.updateAutoDownloadAudio(enabled)
        }
    }

    fun updateAllowRoomInvitations(allow: Boolean) {
        if (!guardWritable("Updating room invitation settings")) return
        _settings.update { it.copy(allowRoomInvitations = allow) }
        repositoryScope.launch {
            settingsDataStore?.updateAllowRoomInvitations(allow)
        }
    }

    fun updateAllowIncomingCalls(allow: Boolean) {
        if (!guardWritable("Updating call settings")) return
        _settings.update { it.copy(allowIncomingCalls = allow) }
        repositoryScope.launch {
            settingsDataStore?.updateAllowIncomingCalls(allow)
        }
        syncPreferencesToSupabase()
    }

    fun updateMuteRoomNotifications(mute: Boolean) {
        if (!guardWritable("Updating room notification settings")) return
        _settings.update { it.copy(muteRoomNotifications = mute) }
        repositoryScope.launch {
            settingsDataStore?.updateMuteRoomNotifications(mute)
        }
    }

    fun updateChessBoardMaterial(material: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessBoardMaterial = material) }
        repositoryScope.launch { settingsDataStore?.updateChessBoardMaterial(material) }
    }

    fun updateChessPieceSet(pieceSet: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessPieceSet = pieceSet) }
        repositoryScope.launch { settingsDataStore?.updateChessPieceSet(pieceSet) }
    }

    fun updateChessAnimationSpeed(speed: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessAnimationSpeed = speed) }
        repositoryScope.launch { settingsDataStore?.updateChessAnimationSpeed(speed) }
    }

    fun updateChessSoundsEnabled(enabled: Boolean) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessSoundsEnabled = enabled) }
        repositoryScope.launch { settingsDataStore?.updateChessSoundsEnabled(enabled) }
    }

    fun updateChessHapticsEnabled(enabled: Boolean) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessHapticsEnabled = enabled) }
        repositoryScope.launch { settingsDataStore?.updateChessHapticsEnabled(enabled) }
    }

    fun updateChessHapticsIntensity(intensity: Float) {
        if (!guardWritable("Updating chess preferences")) return
        val clamped = intensity.coerceIn(0f, 1.5f)
        _settings.update { it.copy(chessHapticsIntensity = clamped) }
        repositoryScope.launch { settingsDataStore?.updateChessHapticsIntensity(clamped) }
    }

    fun updateChessPremoveEnabled(enabled: Boolean) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessPremoveEnabled = enabled) }
        repositoryScope.launch { settingsDataStore?.updateChessPremoveEnabled(enabled) }
    }

    fun updateChessBreakRemindersEnabled(enabled: Boolean) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessBreakRemindersEnabled = enabled) }
        repositoryScope.launch { settingsDataStore?.updateChessBreakRemindersEnabled(enabled) }
    }

    fun updateChess960Enabled(enabled: Boolean) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chess960Enabled = enabled) }
        repositoryScope.launch { settingsDataStore?.updateChess960Enabled(enabled) }
    }

    fun updateChessAiLevel(level: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessAiLevel = level) }
        repositoryScope.launch { settingsDataStore?.updateChessAiLevel(level) }
    }

    fun updateChessAiPersonality(personality: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessAiPersonality = personality) }
        repositoryScope.launch { settingsDataStore?.updateChessAiPersonality(personality) }
    }

    fun updateChessClockPreset(presetId: String) {
        if (!guardWritable("Updating chess preferences")) return
        _settings.update { it.copy(chessClockPresetId = presetId) }
        repositoryScope.launch { settingsDataStore?.updateChessClockPreset(presetId) }
    }

    fun recordLocalChessResult(newRating: Int, won: Boolean?) {
        if (!guardWritable("Recording chess result")) return
        var nextStreakOut = 0
        var nextBestOut = 0
        _settings.update { prev ->
            val nextStreak = when (won) {
                true -> prev.chessWinStreak + 1
                false -> 0
                null -> prev.chessWinStreak
            }
            val nextBest = maxOf(prev.chessBestWinStreak, nextStreak)
            nextStreakOut = nextStreak
            nextBestOut = nextBest
            val hist = (prev.getChessRatingHistoryList() + newRating).takeLast(30)
            prev.copy(
                chessRatingHistoryCsv = hist.joinToString(","),
                chessWinStreak = nextStreak,
                chessBestWinStreak = nextBest
            )
        }
        repositoryScope.launch {
            settingsDataStore?.recordChessGameOutcome(newRating, won, nextStreakOut, nextBestOut)
        }
    }

    fun clearLocalChatCache(): Long {
        if (!guardWritable("Clearing chat cache")) return 0L
        val count = _dms.value.values.sumOf { it.size }
        _dms.value = emptyMap()
        val ownerId = resolveCanonicalAccountId()
        if (!ownerId.isNullOrBlank()) {
            roomDatabase?.let { db ->
                ioScope.launch {
                    try {
                        db.chatMessageDao().clearAllMessagesForOwner(ownerId)
                    } catch (e: Exception) {
                        Log.w("EchoTalkRepository", "Error clearing local chat cache: ${e.message}")
                    }
                }
            }
        }
        return count * 256L.coerceAtLeast(1024L)
    }

    suspend fun activateAuthenticatedSessionSuspend(
        canonicalUid: String,
        initialUser: User? = null,
        firebaseUid: String? = null
    ) {
        val cleanUid = canonicalUid.trim()
        if (cleanUid.isBlank()) return

        resetSessionScope()
        supabaseRepo.stopAllRealtimeAndReset()
        clearInMemorySessionCollectionsOnly()

        _sessionMode.value = SessionMode.AUTHENTICATED
        _isPreSignInPreviewSession.value = false
        _canonicalAccountId.value = cleanUid
        _firebaseAccountUid.value = firebaseUid?.takeIf { it.isNotBlank() }
        _isRoleGatewayUnlocked.value = false

        val normalizedRole = initialUser?.role?.lowercase()?.takeIf { it in setOf("member", "admin", "owner") } ?: "member"
        _currentUser.value = (initialUser ?: User(id = cleanUid, name = "EchoTalker", role = "member")).copy(
            id = cleanUid,
            role = normalizedRole
        )

        offlineQueueManager?.setActiveOwner(cleanUid)
        hydrateRoomCacheForOwnerSuspend(cleanUid)
    }

    fun activateAuthenticatedSession(
        canonicalUid: String,
        initialUser: User? = null,
        firebaseUid: String? = null
    ) {
        val cleanUid = canonicalUid.trim()
        if (cleanUid.isBlank()) return

        resetSessionScope()
        supabaseRepo.stopAllRealtimeAndReset()
        clearInMemorySessionCollectionsOnly()

        _sessionMode.value = SessionMode.AUTHENTICATED
        _isPreSignInPreviewSession.value = false
        _canonicalAccountId.value = cleanUid
        _firebaseAccountUid.value = firebaseUid?.takeIf { it.isNotBlank() }
        _isRoleGatewayUnlocked.value = false

        val normalizedRole = initialUser?.role?.lowercase()?.takeIf { it in setOf("member", "admin", "owner") } ?: "member"
        _currentUser.value = (initialUser ?: User(id = cleanUid, name = "EchoTalker", role = "member")).copy(
            id = cleanUid,
            role = normalizedRole
        )

        offlineQueueManager?.setActiveOwner(cleanUid)
        sessionIoScope.launch {
            hydrateRoomCacheForOwnerSuspend(cleanUid)
        }
    }

    fun setCurrentUser(user: User) {
        val sanitized = user.copy(role = "member", isOfficialOwner = false)
        if (sanitized.id.isNotBlank() &&
            (_sessionMode.value != SessionMode.AUTHENTICATED || _canonicalAccountId.value != sanitized.id)
        ) {
            activateAuthenticatedSession(sanitized.id, sanitized)
        } else {
            _isPreSignInPreviewSession.value = false
            _isRoleGatewayUnlocked.value = false
            _currentUser.value = sanitized
        }
    }

    fun setAuthoritativeCurrentUser(user: User) {
        if (user.id.isNotBlank() &&
            (_sessionMode.value != SessionMode.AUTHENTICATED || _canonicalAccountId.value != user.id)
        ) {
            activateAuthenticatedSession(user.id, user)
            return
        }
        _sessionMode.value = SessionMode.AUTHENTICATED
        _isPreSignInPreviewSession.value = false
        _canonicalAccountId.value = user.id.ifBlank { _canonicalAccountId.value }
        _currentUser.value = user
        if (user.role != "owner" && user.role != "admin") {
            _isRoleGatewayUnlocked.value = false
        }
    }

    fun setServerVerifiedUserForTesting(user: User) {
        _sessionMode.value = SessionMode.AUTHENTICATED
        _isPreSignInPreviewSession.value = false
        if (user.id.isNotBlank()) {
            _canonicalAccountId.value = user.id
            offlineQueueManager?.setActiveOwner(user.id)
        }
        _currentUser.value = user
        if (user.role != "owner" && user.role != "admin") {
            _isRoleGatewayUnlocked.value = false
        }
    }

    /**
     * Harmless debug-only UI preview mode. Locked strictly behind DEBUG builds, runs strictly as
     * a standard "member" with zero admin privileges, zero Room persistence, and zero backend writes.
     */
    fun enterDebugDemoPreview(isDebugBuild: Boolean = BuildConfig.DEBUG): Result<User> {
        if (!isDebugBuild) {
            return Result.failure(SecurityException("Demo preview mode is disabled in release builds."))
        }
        resetSessionScope()
        supabaseRepo.stopAllRealtimeAndReset()
        clearInMemorySessionCollectionsOnly()
        offlineQueueManager?.setActiveOwner(null)

        val previewUser = DemoFixtures.initialUsers.first().copy(
            id = "u-debug-preview",
            role = "member",
            profileCompleted = true,
            onboardingCompleted = true
        )
        _sessionMode.value = SessionMode.DEBUG_DEMO_PREVIEW
        _isPreSignInPreviewSession.value = true
        _isRoleGatewayUnlocked.value = false
        _safetyReviewerRole.value = null
        _canonicalAccountId.value = null
        _firebaseAccountUid.value = null
        _currentUser.value = previewUser
        _users.value = listOf(previewUser) + DemoFixtures.initialUsers.drop(1)
        _rooms.value = DemoFixtures.buildInitialRooms()
        _dms.value = DemoFixtures.initialDms
        _pinnedPartnerIds.value = setOf("u-lucas")
        _adminVault.value = emptyList()
        return Result.success(previewUser)
    }

    /**
     * Test helper that loads demo fixtures inside an explicit isolated test session.
     */
    internal fun loadDemoFixturesForTesting(asOwnerUid: String? = null) {
        val base = DemoFixtures.initialUsers.first()
        if (!asOwnerUid.isNullOrBlank()) {
            activateAuthenticatedSession(asOwnerUid, base.copy(id = asOwnerUid))
        }
        _users.value = DemoFixtures.initialUsers
        _rooms.value = DemoFixtures.buildInitialRooms()
        _dms.value = DemoFixtures.initialDms
        _pinnedPartnerIds.value = setOf("u-lucas")
    }

    fun clearPreSignInPreviewSession() {
        _isPreSignInPreviewSession.value = false
        _isRoleGatewayUnlocked.value = false
        if (_sessionMode.value == SessionMode.DEBUG_DEMO_PREVIEW) {
            clearSessionOnLogout()
        }
    }

    private fun clearInMemorySessionCollectionsOnly() {
        _activeRoomId.value = null
        _activePartnerId.value = null
        _pinnedPartnerIds.value = emptySet()
        _archivedPartnerIds.value = emptySet()
        _typingParticipants.value = emptyMap()
        _userTypingStates.value = emptyMap()
        _dmHasMore.value = emptyMap()
        dmOldestCursor.clear()
        scrollPositions.clear()
        lastReadMessageIds.clear()
        recentSubmissionTimestamps.clear()
        seenRealtimePresenceUsers.clear()
        _dms.value = emptyMap()
        _rooms.value = emptyList()
        _users.value = emptyList()
        _adminVault.value = emptyList()
        _sysSecVaultQueue.value = emptyList()
        _pendingSyncQueue.value = emptyList()
        _isHydratingRemote.value = false
        _fcmToken.value = null
    }

    fun clearSessionOnLogout() {
        resetSessionScope()
        runCatching {
            val callCtrl = co.znxdnd.echotalk.calling.CallController.getInstance()
            callCtrl.stopIncomingCallListener()
            val callState = callCtrl.uiState.value
            if (callState.callId != null && !callState.state.isTerminal) {
                callCtrl.endCall("logout")
            }
        }
        supabaseRepo.stopGlobalPresence()
        supabaseRepo.stopAllRealtimeAndReset()

        // Detach active owner from queue manager WITHOUT deleting Room pending_queue rows,
        // so unsynchronized messages remain recoverable when the owning account signs back in.
        offlineQueueManager?.setActiveOwner(null)

        clearInMemorySessionCollectionsOnly()
        _isOffline.value = false
        _isRoleGatewayUnlocked.value = false
        _safetyReviewerRole.value = null
        _isPreSignInPreviewSession.value = false
        _canonicalAccountId.value = null
        _firebaseAccountUid.value = null
        _ownerPreviewSession.value = null
        _previewReadOnlyNotice.value = null
        _sessionMode.value = SessionMode.SIGNED_OUT
        _currentUser.value = User(id = "", name = "EchoTalker", role = "member")
    }

    suspend fun loadOwnerPreviewUsers(): Result<List<User>> {
        val current = _currentUser.value
        if (!current.isOfficialOwner && current.role != "owner") {
            return Result.failure(SecurityException("Only the official owner can list preview users."))
        }
        if (SupabaseConfig.isConfigured && isCloudSyncActive()) {
            val result = supabaseRepo.ownerListPreviewUsers()
            result.onSuccess { fetched ->
                if (fetched.isNotEmpty()) {
                    val existingById = _users.value.associateBy { it.id }.toMutableMap()
                    fetched.forEach { u ->
                        val prev = existingById[u.id]
                        existingById[u.id] = if (prev != null) {
                            u.copy(isFriend = prev.isFriend, friendStatus = prev.friendStatus, isLiked = prev.isLiked)
                        } else u
                    }
                    _users.value = existingById.values.toList()
                }
            }
            return result
        }
        return Result.success(_users.value.filter { it.id != current.id })
    }

    suspend fun fetchOwnerAuditLogs(limit: Int = 50): Result<List<OwnerAuditLogEntry>> {
        val current = _currentUser.value
        if (!current.isOfficialOwner && current.role != "owner") {
            return Result.failure(SecurityException("Only the official owner can view owner audit logs."))
        }
        return if (SupabaseConfig.isConfigured && isCloudSyncActive()) {
            supabaseRepo.ownerFetchAuditLog(limit)
        } else {
            Result.success(emptyList())
        }
    }

    suspend fun ownerTransferOwnership(targetUserId: String): Result<Unit> {
        if (!guardWritable("Ownership transfer")) {
            return Result.failure(SecurityException("Ownership transfer is disabled in preview mode."))
        }
        val current = _currentUser.value
        if (!current.isOfficialOwner && current.role != "owner") {
            return Result.failure(SecurityException("Only the current official owner can transfer ownership."))
        }
        return supabaseRepo.ownerTransferOwnership(targetUserId)
    }

    fun startOwnerPreviewAsUser(
        target: User,
        targetTheme: AppTheme? = null,
        targetBackground: ChatBackgroundPreset? = null
    ): Result<Unit> {
        val current = _currentUser.value
        if (!current.isOfficialOwner && current.role != "owner") {
            return Result.failure(SecurityException("Only the official owner can initiate user preview."))
        }
        val session = OwnerPreviewSession(
            realOwner = current,
            previewedUser = target,
            snapshotTheme = _theme.value,
            snapshotBackground = _chatBackground.value
        )
        _ownerPreviewSession.value = session
        _currentUser.value = target.copy(
            role = "member",
            isOfficialOwner = false
        )
        if (targetTheme != null) {
            _theme.value = targetTheme
        }
        if (targetBackground != null) {
            _chatBackground.value = targetBackground
        }
        _dms.value = emptyMap()
        _activePartnerId.value = null
        _previewReadOnlyNotice.value = null
        if (SupabaseConfig.isConfigured && _sessionMode.value == SessionMode.AUTHENTICATED) {
            ioScope.launch { runCatching { supabaseRepo.ownerLogPreviewAction(target.id, "PREVIEW_STARTED") } }
        }
        return Result.success(Unit)
    }

    fun exitOwnerPreview() {
        val session = _ownerPreviewSession.value ?: return
        _currentUser.value = session.realOwner
        _theme.value = session.snapshotTheme
        _chatBackground.value = session.snapshotBackground
        _ownerPreviewSession.value = null
        _previewReadOnlyNotice.value = null
        if (SupabaseConfig.isConfigured && _sessionMode.value == SessionMode.AUTHENTICATED) {
            ioScope.launch { runCatching { supabaseRepo.ownerLogPreviewAction(session.previewedUser.id, "PREVIEW_ENDED") } }
        }
    }

    fun setUsersForTesting(users: List<User>) {
        _users.value = users
    }

    fun unlockRoleGatewayForTesting(reviewerRole: String? = null) {
        _isRoleGatewayUnlocked.value = true
        _safetyReviewerRole.value = reviewerRole
    }

    /**
     * Explicit user-initiated Log Out cleanup: clears the signed-in user's cached Room messages
     * and offline queue rows for that UID without touching device-wide settings or other accounts.
     */
    suspend fun clearSignedInUserLocalDataSuspend(ownerAccountId: String) {
        val cleanOwner = ownerAccountId.trim()
        if (cleanOwner.isBlank()) return
        withContext(Dispatchers.IO) {
            runCatching {
                roomDatabase?.chatMessageDao()?.clearAllMessagesForOwner(cleanOwner)
            }
            runCatching {
                roomDatabase?.pendingQueueDao()?.clearAllForOwner(cleanOwner)
            }
        }
    }

    /**
     * Wipes all Room database tables strictly after server-confirmed permanent account deletion.
     */
    suspend fun wipeAllDatabaseTablesForAccountDeletionSuspend() {
        withContext(Dispatchers.IO) {
            runCatching {
                roomDatabase?.clearAllTables()
            }.onFailure {
                runCatching { roomDatabase?.pendingQueueDao()?.clearAll() }
            }
        }
    }

    fun isAdminOrOwnerUnlocked(): Boolean {
        if (_sessionMode.value != SessionMode.AUTHENTICATED || _isPreSignInPreviewSession.value) {
            return false
        }
        val role = _currentUser.value.role
        return _isRoleGatewayUnlocked.value && (role == "owner" || role == "admin")
    }

    fun isOwnerUnlocked(): Boolean {
        if (_sessionMode.value != SessionMode.AUTHENTICATED || _isPreSignInPreviewSession.value) {
            return false
        }
        return _isRoleGatewayUnlocked.value && _currentUser.value.role == "owner"
    }

    fun lockRoleGateway() {
        _isRoleGatewayUnlocked.value = false
        _safetyReviewerRole.value = null
    }

    /**
     * Authorizes elevated moderation/admin gateway strictly against trusted backend role state.
     * Never uses hardcoded PINs or client-selected roles.
     */
    suspend fun verifyAndUnlockRoleGateway(@Suppress("UNUSED_PARAMETER") unusedInput: String = ""): Result<String> {
        val lockoutSec = RateLimiter.remainingPinLockoutSeconds("inapp_gateway")
        if (lockoutSec > 0) {
            return Result.failure(IllegalStateException("Too many attempts. Try again in ${lockoutSec}s."))
        }
        if (_sessionMode.value != SessionMode.AUTHENTICATED || _isPreSignInPreviewSession.value) {
            _isRoleGatewayUnlocked.value = false
            return Result.failure(
                SecurityException("Authentication required: preview or signed-out sessions cannot access admin controls.")
            )
        }

        if (isCloudSyncActive()) {
            val remoteResult = supabaseRepo.fetchCurrentProfile()
            val remoteProfile = remoteResult.getOrNull()
            if (remoteProfile == null) {
                _isRoleGatewayUnlocked.value = false
                _safetyReviewerRole.value = null
                return Result.failure(
                    SecurityException("Unable to verify server role right now. Please sign in and retry.")
                )
            }
            _currentUser.value = remoteProfile
            _safetyReviewerRole.value = supabaseRepo.fetchSafetyReviewerRole().getOrNull()
        }

        val authoritativeRole = _currentUser.value.role.lowercase()
        val hasReviewerAccess = !_safetyReviewerRole.value.isNullOrBlank()
        if (authoritativeRole != "owner" && authoritativeRole != "admin" && !hasReviewerAccess) {
            _isRoleGatewayUnlocked.value = false
            RateLimiter.recordFailedPinAttempt("inapp_gateway")
            return Result.failure(
                SecurityException("Access denied: server-verified admin, owner, or safety reviewer role required.")
            )
        }

        RateLimiter.recordSuccessfulPin("inapp_gateway")
        _isRoleGatewayUnlocked.value = true
        return Result.success(authoritativeRole)
    }

    fun updateUserRole(role: String) {
        // Client-side privilege escalation is prohibited: roles come only from backend profiles.
        if (role == "member") {
            _isRoleGatewayUnlocked.value = false
        }
    }

    fun toggleOnlineStatus(userId: String) {
        _users.value = _users.value.map {
            if (it.id == userId) it.copy(online = !it.online) else it
        }
        if (_currentUser.value.id == userId) {
            _currentUser.value = _currentUser.value.copy(online = !_currentUser.value.online)
        }
    }

    fun setActiveRoom(roomId: String?) {
        _activeRoomId.value = roomId
        observeActiveRoomRealtime(roomId)
    }

    fun setActivePartner(userId: String?) {
        _activePartnerId.value = userId
        if (userId != null) {
            loadDirectMessagesForPartner(userId)
        } else {
            stopPartnerRealtime()
        }
    }

    // Room operations
    fun sendRoomMessage(
        roomId: String,
        text: String,
        isAudio: Boolean = false,
        duration: String? = null,
        isDoodle: Boolean = false,
        mediaUrl: String? = null,
        isViewOnce: Boolean = false,
        safetyCaseId: String? = null,
        safetyBlurred: Boolean = false,
        replyToId: String? = null,
        replyToSender: String? = null,
        replyToText: String? = null
    ): Boolean {
        val room = _rooms.value.find { it.id == roomId } ?: return false
        if (room.locked || !room.isOpen) return false
        if (!guardWritable("Sending room messages")) return false
        if (!RateLimiter.allowAction("room_msg:$roomId", capacity = 8.0, refillPerSecond = 2.0)) return false

        val cloudActive = isCloudSyncActive()
        val ownerSnapshot = resolveCanonicalAccountId()
        val clientMsgId = UUID.randomUUID().toString()
        val msg = ChatMessage(
            id = if (cloudActive) clientMsgId else "rm-${System.currentTimeMillis()}",
            sender = _currentUser.value.name,
            text = text,
            timestamp = now(),
            status = when {
                _isOffline.value -> "sending"
                cloudActive -> "sending"
                else -> "sent"
            },
            isViewOnce = isViewOnce,
            isDoodle = isDoodle,
            mediaUrl = mediaUrl,
            isAudio = isAudio,
            audioDuration = duration,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText,
            safetyCaseId = safetyCaseId,
            safetyBlurred = safetyBlurred
        )
        _rooms.update { rooms ->
            rooms.map {
                if (it.id == roomId) it.copy(messages = it.messages + msg) else it
            }
        }

        if (_isOffline.value && cloudActive && !ownerSnapshot.isNullOrBlank()) {
            offlineQueueManager?.let { mgr ->
                val senderSnapshot = _currentUser.value.name
                sessionIoScope.launch {
                    mgr.enqueueRoomMessage(
                        roomId = roomId,
                        senderName = senderSnapshot,
                        message = msg,
                        ownerAccountId = ownerSnapshot
                    )
                }
            }
        } else if (cloudActive && !ownerSnapshot.isNullOrBlank()) {
            val senderName = _currentUser.value.name
            sessionIoScope.launch {
                supabaseRepo.sendRoomMessage(
                    roomId = roomId,
                    clientMsgId = clientMsgId,
                    senderName = senderName,
                    text = text,
                    isAudio = isAudio,
                    duration = duration,
                    isDoodle = isDoodle,
                    mediaUrl = mediaUrl,
                    safetyCaseId = safetyCaseId,
                    safetyBlurred = safetyBlurred,
                    replyToId = replyToId,
                    replyToSender = replyToSender,
                    replyToText = replyToText
                ).onSuccess { remoteMsg ->
                    if (resolveCanonicalAccountId() != ownerSnapshot) return@launch
                    _rooms.update { rooms ->
                        rooms.map { r ->
                            if (r.id == roomId && r.messages.any { it.id == msg.id }) {
                                r.copy(messages = r.messages.map { if (it.id == msg.id) remoteMsg else it })
                            } else r
                        }
                    }
                    co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                        .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageSent(isRoom = true))
                }.onFailure { err ->
                    if (resolveCanonicalAccountId() != ownerSnapshot) return@launch
                    val stillPresent = _rooms.value.find { it.id == roomId }?.messages?.any { it.id == msg.id } == true
                    if (!stillPresent) return@launch
                    val cat = co.znxdnd.echotalk.utils.ErrorRecoveryManager.classifyError(err)
                    if (offlineQueueManager != null &&
                        cat != co.znxdnd.echotalk.utils.ErrorCategory.PERMISSION &&
                        cat != co.znxdnd.echotalk.utils.ErrorCategory.VALIDATION &&
                        cat != co.znxdnd.echotalk.utils.ErrorCategory.AUTHENTICATION
                    ) {
                        offlineQueueManager?.enqueueRoomMessage(
                            roomId = roomId,
                            senderName = senderName,
                            message = msg,
                            ownerAccountId = ownerSnapshot
                        )
                    } else {
                        _rooms.update { rooms ->
                            rooms.map { r ->
                                if (r.id == roomId) {
                                    r.copy(messages = r.messages.map { if (it.id == msg.id) it.copy(status = "failed") else it })
                                } else r
                            }
                        }
                        co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                            .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageFailed(err.message))
                    }
                }
            }
        } else if (!_isOffline.value) {
            co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageSent(isRoom = true))
        }

        return true
    }

    fun toggleRoomMessageReaction(
        roomId: String,
        messageId: String,
        emoji: String,
        userName: String
    ): Boolean {
        if (!guardWritable("Reacting to messages")) return false
        var syncedReactions: Map<String, Int>? = null
        var syncedUserReactions: Map<String, List<String>>? = null
        var found = false

        _rooms.update { rooms ->
            rooms.map { r ->
                if (r.id != roomId) return@map r
                val msg = r.messages.find { it.id == messageId } ?: return@map r
                found = true
                val currentUsersForEmoji = msg.userReactions[emoji] ?: emptyList()
                val hasReacted = currentUsersForEmoji.contains(userName)
                val updatedUserList = if (hasReacted) currentUsersForEmoji - userName else currentUsersForEmoji + userName
                val updatedUserReactions = if (updatedUserList.isEmpty()) {
                    msg.userReactions - emoji
                } else {
                    msg.userReactions + (emoji to updatedUserList)
                }
                val updatedReactions = updatedUserReactions.mapValues { it.value.size }
                syncedReactions = updatedReactions
                syncedUserReactions = updatedUserReactions
                val updatedMsg = msg.copy(reactions = updatedReactions, userReactions = updatedUserReactions)
                r.copy(messages = r.messages.map { m -> if (m.id == messageId) updatedMsg else m })
            }
        }
        if (!found) return false

        val reactionsToSync = syncedReactions
        val userReactionsToSync = syncedUserReactions
        if (isCloudSyncActive() && reactionsToSync != null && userReactionsToSync != null) {
            ioScope.launch {
                supabaseRepo.updateRoomMessageReactions(messageId, reactionsToSync, userReactionsToSync)
            }
        }
        return true
    }

    fun deleteRoomMessage(roomId: String, messageId: String): Boolean {
        if (!guardWritable("Deleting room messages")) return false
        var roomFound = false
        _rooms.update { rooms ->
            rooms.map {
                if (it.id == roomId) {
                    roomFound = true
                    it.copy(messages = it.messages.filter { m -> m.id != messageId })
                } else it
            }
        }
        if (!roomFound) return false
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.deleteRoomMessage(messageId) }
        }
        return true
    }

    fun lockRoom(roomId: String): Boolean {
        if (!guardWritable("Locking rooms")) return false
        if (!isAdminOrOwnerUnlocked()) return false
        val room = _rooms.value.find { it.id == roomId } ?: return false
        if (!room.isSpecial) return false // Only special room can be locked
        _rooms.update { rooms ->
            rooms.map { if (it.id == roomId) it.copy(locked = true) else it }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateRoomModeration(roomId, locked = true) }
        }
        return true
    }

    fun unlockRoom(roomId: String): Boolean {
        if (!guardWritable("Unlocking rooms")) return false
        if (!isAdminOrOwnerUnlocked()) return false
        val room = _rooms.value.find { it.id == roomId } ?: return false
        if (!room.isSpecial) return false
        _rooms.update { rooms ->
            rooms.map { if (it.id == roomId) it.copy(locked = false) else it }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateRoomModeration(roomId, locked = false) }
        }
        return true
    }

    fun openRoom(roomId: String) {
        if (!guardWritable("Opening rooms")) return
        if (!isAdminOrOwnerUnlocked()) return
        _rooms.update { rooms ->
            rooms.map { if (it.id == roomId) it.copy(isOpen = true) else it }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateRoomModeration(roomId, isOpen = true) }
        }
    }

    fun closeRoom(roomId: String) {
        if (!guardWritable("Closing rooms")) return
        if (!isAdminOrOwnerUnlocked()) return
        _rooms.update { rooms ->
            rooms.map { if (it.id == roomId) it.copy(isOpen = false) else it }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateRoomModeration(roomId, isOpen = false) }
        }
    }

    fun cleanupRoomMessages(roomId: String) {
        if (!guardWritable("Cleaning room messages")) return
        if (!isAdminOrOwnerUnlocked()) return
        _rooms.update { rooms ->
            rooms.map {
                if (it.id == roomId) {
                    val cleanedNotice = ChatMessage(
                        id = "clean-${System.currentTimeMillis()}",
                        sender = "System",
                        text = "[Cleaned] All previous messages in ${it.name} have been cleaned up by administrator.",
                        timestamp = now()
                    )
                    it.copy(messages = listOf(cleanedNotice))
                } else it
            }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.cleanupRoomMessagesAdmin(roomId) }
        }
    }

    fun kickUserFromRoom(roomId: String, userName: String) {
        if (!guardWritable("Kicking room members")) return
        if (!isAdminOrOwnerUnlocked()) return
        val targetUser = _users.value.find { it.name.equals(userName, ignoreCase = true) }
        _rooms.update { rooms ->
            rooms.map {
                if (it.id == roomId) {
                    val sysNotice = ChatMessage(
                        id = "kick-${System.currentTimeMillis()}",
                        sender = "Admin",
                        text = "$userName was kicked from ${it.name} by administrator.",
                        timestamp = now()
                    )
                    it.copy(
                        participants = it.participants.filter { p -> p != userName },
                        messages = it.messages + sysNotice
                    )
                } else it
            }
        }
        if (isCloudSyncActive() && targetUser != null) {
            ioScope.launch { supabaseRepo.kickUserFromRoom(roomId, targetUser.id) }
        }
    }

    // Direct Messages operations
    fun sendDM(
        recipientId: String,
        text: String,
        isViewOnce: Boolean = false,
        isDoodle: Boolean = false,
        mediaUrl: String? = null,
        isAudio: Boolean = false,
        audioDuration: String? = null,
        audioWaveform: List<Float> = emptyList(),
        challengeData: GameChallengeData? = null,
        isSticker: Boolean = false,
        isGif: Boolean = false,
        stickerPackId: String? = null,
        isForwarded: Boolean = false,
        forwardedFrom: String? = null,
        replyToId: String? = null,
        replyToSender: String? = null,
        replyToText: String? = null,
        safetyCaseId: String? = null,
        safetyBlurred: Boolean = false
    ): Pair<Boolean, String?> {
        if (!guardWritable("Sending direct messages")) {
            return Pair(false, "Action disabled in preview mode")
        }
        val recipient = _users.value.find { it.id == recipientId }
            ?: return Pair(false, "User not found")

        // 3-Message Limit Cap Check for pending requests
        if (!recipient.isFriend) {
            val userThread = _dms.value[recipientId] ?: emptyList()
            val myConsecutive = userThread.takeLastWhile { it.sender == _currentUser.value.name }.size
            if (myConsecutive >= 3) {
                return Pair(false, "3-message limit reached. Senders cannot send more than 3 messages until recipient accepts the request.")
            }
        }

        if (!RateLimiter.allowAction("send_dm:$recipientId", capacity = 8.0, refillPerSecond = 2.0)) {
            return Pair(false, "Slow down slightly before sending another message.")
        }

        val cloudActive = isCloudSyncActive()
        val ownerSnapshot = resolveCanonicalAccountId()
        val nowMs = System.currentTimeMillis()
        val dmExpiresAtMs = nowMs + DM_EXPIRATION_MILLIS
        val isFlagged = scanContentSafety(text) || isViewOnce
        val clientMsgId = UUID.randomUUID().toString()
        val msgStatus = when {
            _isOffline.value -> "sending"
            cloudActive -> "sending"
            else -> "sent"
        }

        val newMsg = ChatMessage(
            id = if (cloudActive) clientMsgId else "dm-${nowMs}-${UUID.randomUUID().toString().take(6)}",
            sender = _currentUser.value.name,
            text = text,
            timestamp = now(),
            status = msgStatus,
            isViewOnce = isViewOnce,
            isDoodle = isDoodle,
            mediaUrl = mediaUrl,
            isAudio = isAudio,
            audioDuration = audioDuration,
            audioWaveform = audioWaveform,
            isChallenge = challengeData != null,
            challengeData = challengeData,
            isSticker = isSticker,
            isGif = isGif,
            stickerPackId = stickerPackId,
            isForwarded = isForwarded,
            forwardedFrom = forwardedFrom,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText,
            timestampMillis = nowMs,
            expiresAtMillis = dmExpiresAtMs,
            safetyCaseId = safetyCaseId,
            safetyBlurred = safetyBlurred
        )

        // Instant optimistic write to UI state and owner-isolated Room cache
        _dms.update { currentMap ->
            val currentThread = filterActiveUnexpiredMessages(currentMap[recipientId] ?: emptyList(), nowMs)
            currentMap + (recipientId to (currentThread + newMsg))
        }

        if (!ownerSnapshot.isNullOrBlank() && _sessionMode.value == SessionMode.AUTHENTICATED) {
            roomDatabase?.let { db ->
                sessionIoScope.launch {
                    try {
                        if (resolveCanonicalAccountId() == ownerSnapshot) {
                            db.chatMessageDao().insertMessage(
                                LocalChatMessageEntity.fromChatMessage(
                                    conversationId = recipientId,
                                    msg = newMsg,
                                    timestampMillis = nowMs,
                                    ownerAccountId = ownerSnapshot,
                                    expiresAtMillis = dmExpiresAtMs
                                )
                            )
                        }
                    } catch (e: Exception) {
                        Log.w("EchoTalkRepository", "Error caching outgoing message to Room: ${e.message}")
                    }
                }
            }
        }

        if (isFlagged && isAdminOrOwnerUnlocked()) {
            val quarantineEntry = AdminVaultEntry(
                id = "sec-${System.currentTimeMillis()}",
                originalMsgId = newMsg.id,
                timestamp = now(),
                sender = _currentUser.value.name,
                target = recipient.name,
                mediaUrl = mediaUrl ?: text,
                isDoodle = isDoodle,
                caption = if (isViewOnce) "Encrypted View-Once image payload" else "Client-side safety scan intercept: policy match",
                openedByRecipient = false
            )
            _sysSecVaultQueue.update { listOf(quarantineEntry) + it }
            if (!_isOffline.value) {
                _adminVault.update { listOf(quarantineEntry) + it }
            }
        }

        // Offline queuing or live Supabase dispatch — strictly owner-verified
        if (_isOffline.value && !ownerSnapshot.isNullOrBlank() && _sessionMode.value == SessionMode.AUTHENTICATED) {
            val syncItem = PendingSyncItem(
                type = "message",
                payloadDesc = "DM to ${recipient.name}: ${text.take(20)}"
            )
            _pendingSyncQueue.update { it + syncItem }

            val senderNameSnapshot = _currentUser.value.name
            offlineQueueManager?.let { mgr ->
                sessionIoScope.launch {
                    if (resolveCanonicalAccountId() == ownerSnapshot) {
                        mgr.enqueueDirectMessage(
                            recipientId = recipientId,
                            senderName = senderNameSnapshot,
                            message = newMsg,
                            ownerAccountId = ownerSnapshot
                        )
                    }
                }
            }
        } else if (cloudActive && !ownerSnapshot.isNullOrBlank()) {
            val senderNameSnapshot = _currentUser.value.name
            sessionIoScope.launch {
                supabaseRepo.sendDirectMessage(
                    partnerId = recipientId,
                    senderName = senderNameSnapshot,
                    message = newMsg,
                    clientMsgId = newMsg.id
                ).onSuccess { remoteMsg ->
                    if (resolveCanonicalAccountId() != ownerSnapshot) return@launch
                    val serverExpires = if (remoteMsg.expiresAtMillis > 0L) remoteMsg.expiresAtMillis else dmExpiresAtMs
                    val normalizedRemote = remoteMsg.copy(expiresAtMillis = serverExpires)
                    var stillPresent = false
                    _dms.update { currentMap ->
                        val latestThread = currentMap[recipientId] ?: emptyList()
                        if (latestThread.none { it.id == newMsg.id }) {
                            currentMap
                        } else {
                            stillPresent = true
                            val updatedThread = latestThread.map { m ->
                                if (m.id == newMsg.id) normalizedRemote else m
                            }
                            currentMap + (recipientId to updatedThread)
                        }
                    }
                    if (!stillPresent) return@launch
                    roomDatabase?.let { db ->
                        runCatching {
                            db.chatMessageDao().deleteMessageByIdForOwner(newMsg.id, ownerSnapshot)
                            db.chatMessageDao().insertMessage(
                                LocalChatMessageEntity.fromChatMessage(
                                    conversationId = recipientId,
                                    msg = normalizedRemote,
                                    timestampMillis = nowMs,
                                    ownerAccountId = ownerSnapshot,
                                    expiresAtMillis = serverExpires
                                )
                            )
                        }
                    }
                    co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                        .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageSent(isRoom = false))
                }.onFailure { err ->
                    if (resolveCanonicalAccountId() != ownerSnapshot) return@launch
                    val stillPresent = _dms.value[recipientId]?.any { it.id == newMsg.id } == true
                    if (!stillPresent) return@launch
                    val category = co.znxdnd.echotalk.utils.ErrorRecoveryManager.classifyError(err)
                    Log.w("EchoTalkRepository", "Remote DM send failed ($category): ${err.message}")
                    if (offlineQueueManager != null &&
                        category != co.znxdnd.echotalk.utils.ErrorCategory.PERMISSION &&
                        category != co.znxdnd.echotalk.utils.ErrorCategory.VALIDATION &&
                        category != co.znxdnd.echotalk.utils.ErrorCategory.AUTHENTICATION
                    ) {
                        offlineQueueManager?.enqueueDirectMessage(
                            recipientId = recipientId,
                            senderName = senderNameSnapshot,
                            message = newMsg,
                            ownerAccountId = ownerSnapshot
                        )
                    } else {
                        updateDMStatus(recipientId, newMsg.id, "failed")
                        co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                            .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageFailed(err.message))
                    }
                }
            }
        } else if (!_isOffline.value) {
            co.znxdnd.echotalk.companion.controller.LivingCompanionController.getInstance()
                .onAppEvent(co.znxdnd.echotalk.companion.model.CompanionAppEvent.MessageSent(isRoom = false))
        }

        return Pair(true, null)
    }

    /**
     * Records a local failed DM entry so users clearly see failed status and can tap Retry.
     */
    fun recordFailedDM(recipientId: String, text: String): ChatMessage {
        val failedMsg = ChatMessage(
            id = "dm-fail-${System.currentTimeMillis()}",
            sender = _currentUser.value.name,
            text = text,
            timestamp = now(),
            status = "failed"
        )
        if (!guardWritable("Recording failed message")) return failedMsg
        _dms.update { currentMap ->
            val currentThread = currentMap[recipientId] ?: emptyList()
            currentMap + (recipientId to (currentThread + failedMsg))
        }
        return failedMsg
    }

    /**
     * Retries sending a previously failed DM message, removing the failed placeholder on success.
     */
    fun retryFailedDM(recipientId: String, failedMsgId: String): Pair<Boolean, String?> {
        if (!guardWritable("Retrying messages")) return Pair(false, "Action disabled in preview mode")
        val thread = _dms.value[recipientId] ?: return Pair(false, "Conversation not found")
        val target = thread.find { it.id == failedMsgId } ?: return Pair(false, "Message not found")
        _dms.update { currentMap ->
            val latest = currentMap[recipientId] ?: emptyList()
            currentMap + (recipientId to latest.filter { it.id != failedMsgId })
        }
        val result = sendDM(
            recipientId = recipientId,
            text = target.text,
            isViewOnce = target.isViewOnce,
            isDoodle = target.isDoodle,
            mediaUrl = target.mediaUrl,
            isAudio = target.isAudio,
            audioDuration = target.audioDuration,
            challengeData = target.challengeData,
            isSticker = target.isSticker,
            isGif = target.isGif,
            stickerPackId = target.stickerPackId,
            isForwarded = target.isForwarded,
            forwardedFrom = target.forwardedFrom
        )
        if (!result.first) {
            // Keep failed entry so user can retry again after resolving cause
            _dms.update { currentMap ->
                val latestThread = currentMap[recipientId] ?: emptyList()
                currentMap + (recipientId to (latestThread + target.copy(status = "failed")))
            }
        }
        return result
    }

    fun updateDMStatus(recipientId: String, msgId: String, status: String) {
        _dms.update { currentMap ->
            val thread = currentMap[recipientId] ?: return@update currentMap
            currentMap + (recipientId to thread.map {
                if (it.id == msgId) it.copy(status = status) else it
            })
        }
    }

    fun restoreDMMessage(recipientId: String, msg: ChatMessage, index: Int = Int.MAX_VALUE) {
        if (!guardWritable("Restoring messages")) return
        val nowMs = System.currentTimeMillis()
        if (msg.expiresAtMillis > 0L && msg.expiresAtMillis <= nowMs) return
        _dms.update { currentMap ->
            val thread = filterActiveUnexpiredMessages(currentMap[recipientId] ?: emptyList(), nowMs)
            if (thread.any { it.id == msg.id }) return@update currentMap
            val mutable = thread.toMutableList()
            val insertAt = index.coerceIn(0, mutable.size)
            mutable.add(insertAt, msg)
            currentMap + (recipientId to mutable)
        }
    }

    fun recordFailedRoomMessage(
        roomId: String,
        text: String,
        replyToId: String? = null,
        replyToSender: String? = null,
        replyToText: String? = null
    ): ChatMessage? {
        if (!guardWritable("Recording failed room message")) return null
        if (_rooms.value.none { it.id == roomId }) return null
        val failedMsg = ChatMessage(
            id = "rm-fail-${System.currentTimeMillis()}",
            sender = _currentUser.value.name,
            text = text,
            timestamp = now(),
            status = "failed",
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText
        )
        _rooms.update { rooms ->
            rooms.map {
                if (it.id == roomId) it.copy(messages = it.messages + failedMsg) else it
            }
        }
        return failedMsg
    }

    fun retryFailedRoomMessage(roomId: String, failedMsgId: String): Boolean {
        if (!guardWritable("Retrying room messages")) return false
        val room = _rooms.value.find { it.id == roomId } ?: return false
        val target = room.messages.find { it.id == failedMsgId } ?: return false
        deleteRoomMessage(roomId, failedMsgId)
        val ok = sendRoomMessage(
            roomId = roomId,
            text = target.text,
            isAudio = target.isAudio,
            duration = target.audioDuration,
            replyToId = target.replyToId,
            replyToSender = target.replyToSender,
            replyToText = target.replyToText
        )
        if (!ok) {
            _rooms.update { rooms ->
                rooms.map {
                    if (it.id == roomId) it.copy(messages = it.messages + target.copy(status = "failed")) else it
                }
            }
        }
        return ok
    }

    fun restoreRoomMessage(roomId: String, msg: ChatMessage, index: Int = Int.MAX_VALUE) {
        if (!guardWritable("Restoring room messages")) return
        _rooms.update { rooms ->
            rooms.map { room ->
                if (room.id == roomId && room.messages.none { it.id == msg.id }) {
                    val mutable = room.messages.toMutableList()
                    mutable.add(index.coerceIn(0, mutable.size), msg)
                    room.copy(messages = mutable)
                } else room
            }
        }
    }

    /**
     * Forwards an existing message to another recipient, marking it as forwarded and attributing original author.
     */
    fun forwardMessage(
        targetRecipientId: String,
        originalMessage: ChatMessage
    ): Pair<Boolean, String?> {
        val originalAuthor = if (originalMessage.isForwarded && !originalMessage.forwardedFrom.isNullOrBlank()) {
            originalMessage.forwardedFrom
        } else {
            originalMessage.sender
        }
        return sendDM(
            recipientId = targetRecipientId,
            text = originalMessage.text,
            isViewOnce = originalMessage.isViewOnce,
            isDoodle = originalMessage.isDoodle,
            mediaUrl = originalMessage.mediaUrl,
            isAudio = originalMessage.isAudio,
            audioDuration = originalMessage.audioDuration,
            challengeData = originalMessage.challengeData,
            isSticker = originalMessage.isSticker,
            isGif = originalMessage.isGif,
            stickerPackId = originalMessage.stickerPackId,
            isForwarded = true,
            forwardedFrom = originalAuthor
        )
    }

    fun openViewOnce(recipientId: String, msgId: String) {
        if (!guardWritable("Opening view-once messages")) return
        var foundThread = false
        _dms.update { currentMap ->
            val thread = currentMap[recipientId] ?: return@update currentMap
            foundThread = true
            currentMap + (recipientId to thread.map {
                if (it.id == msgId) it.copy(viewed = true) else it
            })
        }
        if (!foundThread) return
        _adminVault.update { vault ->
            vault.map { if (it.originalMsgId == msgId) it.copy(openedByRecipient = true) else it }
        }
        val ownerId = resolveCanonicalAccountId()
        if (isCloudSyncActive()) {
            sessionIoScope.launch { supabaseRepo.markDirectMessageViewed(msgId) }
        }
        if (!ownerId.isNullOrBlank() && _sessionMode.value == SessionMode.AUTHENTICATED) {
            roomDatabase?.let { db ->
                sessionIoScope.launch {
                    try {
                        db.chatMessageDao().markViewOnceBurnedForOwner(msgId, ownerId)
                    } catch (e: Exception) {
                        Log.w("EchoTalkRepository", "Error updating view-once in Room: ${e.message}")
                    }
                }
            }
        }
    }

    fun acceptRequest(userId: String) {
        if (!guardWritable("Accepting message requests")) return
        _users.update { list ->
            list.map { if (it.id == userId) it.copy(isFriend = true, friendStatus = "accepted", reqCount = 0) else it }
        }
        val cloudActive = isCloudSyncActive()
        val ownerId = resolveCanonicalAccountId()
        val nowMs = System.currentTimeMillis()
        val clientMsgId = UUID.randomUUID().toString()
        val confirmationMsg = ChatMessage(
            id = if (cloudActive) clientMsgId else "dm-acc-${nowMs}",
            sender = _currentUser.value.name,
            text = "I accepted your message request! Unlimited messaging is now unlocked.",
            timestamp = now(),
            expiresAtMillis = nowMs + DM_EXPIRATION_MILLIS
        )
        _dms.update { currentMap ->
            val thread = currentMap[userId] ?: emptyList()
            currentMap + (userId to (thread + confirmationMsg))
        }
        if (cloudActive) {
            val senderName = _currentUser.value.name
            sessionIoScope.launch {
                supabaseRepo.respondToFriendship(userId, accept = true)
                supabaseRepo.sendDirectMessage(
                    partnerId = userId,
                    senderName = senderName,
                    message = confirmationMsg,
                    clientMsgId = clientMsgId
                )
            }
        }
        if (!ownerId.isNullOrBlank() && _sessionMode.value == SessionMode.AUTHENTICATED) {
            roomDatabase?.let { db ->
                sessionIoScope.launch {
                    try {
                        db.chatMessageDao().insertMessage(
                            LocalChatMessageEntity.fromChatMessage(
                                conversationId = userId,
                                msg = confirmationMsg,
                                timestampMillis = nowMs,
                                ownerAccountId = ownerId,
                                expiresAtMillis = confirmationMsg.expiresAtMillis
                            )
                        )
                    } catch (e: Exception) {
                        Log.w("EchoTalkRepository", "Error persisting acceptance message to Room: ${e.message}")
                    }
                }
            }
        }
    }

    fun declineRequest(userId: String) {
        if (!guardWritable("Declining message requests")) return
        _users.update { list -> list.filter { it.id != userId } }
        _dms.update { it - userId }
        if (isCloudSyncActive()) {
            sessionIoScope.launch { supabaseRepo.respondToFriendship(userId, accept = false) }
        }
    }

    fun deleteVaultEntry(vaultId: String) {
        if (!guardWritable("Deleting vault entries")) return
        if (!isAdminOrOwnerUnlocked()) return
        _adminVault.update { list -> list.filter { it.id != vaultId } }
    }

    fun clearVault() {
        if (!guardWritable("Clearing vault")) return
        if (!isAdminOrOwnerUnlocked()) return
        _adminVault.value = emptyList()
    }

    fun addReactionToDM(recipientId: String, msgId: String, emoji: String) {
        if (!guardWritable("Reacting to messages")) return
        var updatedReactions: Map<String, Int>? = null
        _dms.update { currentMap ->
            val thread = currentMap[recipientId] ?: return@update currentMap
            currentMap + (recipientId to thread.map { msg ->
                if (msg.id == msgId) {
                    val currentCount = msg.reactions[emoji] ?: 0
                    val newReactions = msg.reactions + (emoji to (currentCount + 1))
                    updatedReactions = newReactions
                    msg.copy(reactions = newReactions)
                } else msg
            })
        }
        val reactionsToSync = updatedReactions
        if (isCloudSyncActive() && reactionsToSync != null) {
            sessionIoScope.launch { supabaseRepo.updateDirectMessageReactions(msgId, reactionsToSync) }
        }
    }

    fun deleteDM(recipientId: String, msgId: String) {
        if (!guardWritable("Deleting messages")) return
        var threadPresent = false
        _dms.update { currentMap ->
            val thread = currentMap[recipientId] ?: return@update currentMap
            threadPresent = true
            currentMap + (recipientId to thread.filter { it.id != msgId })
        }
        if (!threadPresent) return
        if (isCloudSyncActive()) {
            sessionIoScope.launch { supabaseRepo.unsendDirectMessage(msgId) }
        }
        val ownerId = resolveCanonicalAccountId() ?: return
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return
        roomDatabase?.let { db ->
            sessionIoScope.launch {
                try {
                    db.chatMessageDao().deleteMessageByIdForOwner(msgId, ownerId)
                } catch (e: Exception) {
                    Log.w("EchoTalkRepository", "Error deleting DM from Room: ${e.message}")
                }
            }
        }
    }

    fun updateDMText(recipientId: String, msgId: String, newText: String) {
        if (!guardWritable("Editing messages")) return
        var threadPresent = false
        _dms.update { currentMap ->
            val thread = currentMap[recipientId] ?: return@update currentMap
            threadPresent = true
            currentMap + (recipientId to thread.map {
                if (it.id == msgId) it.copy(text = newText) else it
            })
        }
        if (!threadPresent) return
        if (isCloudSyncActive()) {
            sessionIoScope.launch { supabaseRepo.editDirectMessage(msgId, newText) }
        }
        val ownerId = resolveCanonicalAccountId() ?: return
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return
        roomDatabase?.let { db ->
            sessionIoScope.launch {
                try {
                    val entity = db.chatMessageDao().getMessageByIdForOwner(msgId, ownerId)
                    if (entity != null) {
                        db.chatMessageDao().insertMessage(entity.copy(text = newText))
                    }
                } catch (e: Exception) {
                    Log.w("EchoTalkRepository", "Error updating DM in Room: ${e.message}")
                }
            }
        }
    }

    fun clearDMs(recipientId: String) {
        if (!guardWritable("Clearing messages")) return
        _dms.update { it + (recipientId to emptyList()) }
        val ownerId = resolveCanonicalAccountId() ?: return
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return
        roomDatabase?.let { db ->
            sessionIoScope.launch {
                try {
                    db.chatMessageDao().deleteConversationForOwner(recipientId, ownerId)
                } catch (e: Exception) {
                    Log.w("EchoTalkRepository", "Error clearing conversation from Room: ${e.message}")
                }
            }
        }
    }

    fun archiveConversation(partnerId: String) {
        if (!guardWritable("Archiving conversations")) return
        _archivedPartnerIds.value = _archivedPartnerIds.value + partnerId
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, archived = true) }
        }
    }

    fun unarchiveConversation(partnerId: String) {
        if (!guardWritable("Unarchiving conversations")) return
        _archivedPartnerIds.value = _archivedPartnerIds.value - partnerId
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, archived = false) }
        }
    }

    fun isConversationArchived(partnerId: String): Boolean {
        return _archivedPartnerIds.value.contains(partnerId)
    }

    fun deleteConversation(partnerId: String): List<ChatMessage> {
        if (!guardWritable("Deleting conversations")) return emptyList()
        val deleted = _dms.value[partnerId] ?: emptyList()
        clearDMs(partnerId)
        _archivedPartnerIds.value = _archivedPartnerIds.value - partnerId
        _pinnedPartnerIds.value = _pinnedPartnerIds.value - partnerId
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, pinned = false, archived = false) }
        }
        if (_activePartnerId.value == partnerId) {
            _activePartnerId.value = null
        }
        return deleted
    }

    fun togglePinConversation(partnerId: String): Boolean {
        if (!guardWritable("Pinning conversations")) return _pinnedPartnerIds.value.contains(partnerId)
        val currentlyPinned = _pinnedPartnerIds.value.contains(partnerId)
        val nextPinned = !currentlyPinned
        _pinnedPartnerIds.value = if (currentlyPinned) {
            _pinnedPartnerIds.value - partnerId
        } else {
            _pinnedPartnerIds.value + partnerId
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, pinned = nextPinned) }
        }
        return nextPinned
    }

    fun pinConversation(partnerId: String) {
        if (!guardWritable("Pinning conversations")) return
        _pinnedPartnerIds.value = _pinnedPartnerIds.value + partnerId
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, pinned = true) }
        }
    }

    fun unpinConversation(partnerId: String) {
        if (!guardWritable("Unpinning conversations")) return
        _pinnedPartnerIds.value = _pinnedPartnerIds.value - partnerId
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.updateConversationFlags(partnerId, pinned = false) }
        }
    }

    fun isConversationPinned(partnerId: String): Boolean {
        return _pinnedPartnerIds.value.contains(partnerId)
    }

    /**
     * Broadcasts real-time typing status of another participant in a conversation.
     */
    fun setParticipantTyping(partnerId: String, isTyping: Boolean) {
        if (!_settings.value.typingIndicators && isTyping) return
        _typingParticipants.value = if (isTyping) {
            _typingParticipants.value + (partnerId to true)
        } else {
            _typingParticipants.value - partnerId
        }
    }

    /**
     * Checks if a specific participant is actively entering text into the input field.
     */
    fun isParticipantTyping(partnerId: String): Boolean {
        return _typingParticipants.value[partnerId] == true
    }

    /**
     * Updates the current user's outgoing typing status for a recipient.
     */
    fun setUserTyping(recipientId: String, isTyping: Boolean) {
        if (!_settings.value.typingIndicators && isTyping) return
        _userTypingStates.value = if (isTyping) {
            _userTypingStates.value + (recipientId to true)
        } else {
            _userTypingStates.value - recipientId
        }
    }

    /**
     * Checks if the current user is typing to a specific recipient.
     */
    fun isUserTypingTo(recipientId: String): Boolean {
        return _userTypingStates.value[recipientId] == true
    }

    /**
     * Triggers a realistic simulated typing session for testing and live demonstrations.
     */
    fun triggerSimulatedTyping(partnerId: String, durationMs: Long = 2500L, responseText: String? = null) {
        if (!_settings.value.typingIndicators) return
        val expectedOwner = resolveCanonicalAccountId()
        CoroutineScope(
            sessionJob + Dispatchers.Main + ResilienceGuardian.safeScopeExceptionHandler("EchoTalkRepoTyping")
        ).launch {
            setParticipantTyping(partnerId, true)
            kotlinx.coroutines.delay(durationMs)
            setParticipantTyping(partnerId, false)
            if (!responseText.isNullOrBlank() && resolveCanonicalAccountId() == expectedOwner) {
                val user = _users.value.find { it.id == partnerId }
                val partnerName = user?.name ?: "Partner"
                val nowMs = System.currentTimeMillis()
                val incoming = ChatMessage(
                    id = "msg-$nowMs",
                    sender = partnerName,
                    text = responseText,
                    timestamp = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()),
                    status = "delivered",
                    expiresAtMillis = nowMs + DM_EXPIRATION_MILLIS
                )
                cacheIncomingMessageSuspend(partnerId, incoming)
            }
        }
    }

    fun restoreConversation(partnerId: String, messages: List<ChatMessage>) {
        val nowMs = System.currentTimeMillis()
        val unexpired = filterActiveUnexpiredMessages(messages, nowMs)
        _dms.value = _dms.value + (partnerId to unexpired)
        val ownerId = resolveCanonicalAccountId() ?: return
        if (_sessionMode.value != SessionMode.AUTHENTICATED) return
        roomDatabase?.let { db ->
            sessionIoScope.launch {
                try {
                    val entities = unexpired.map {
                        LocalChatMessageEntity.fromChatMessage(
                            conversationId = partnerId,
                            msg = it,
                            timestampMillis = nowMs,
                            ownerAccountId = ownerId,
                            expiresAtMillis = if (it.expiresAtMillis > 0L) it.expiresAtMillis else nowMs + DM_EXPIRATION_MILLIS
                        )
                    }
                    db.chatMessageDao().insertMessages(entities)
                } catch (e: Exception) {
                    Log.w("EchoTalkRepository", "Error restoring conversation to Room: ${e.message}")
                }
            }
        }
    }

    /**
     * Toggles like state on a user with spring pop & like count adjustment
     */
    fun toggleLikeUser(userId: String): Boolean {
        if (!guardWritable("Liking users")) return false
        var isNowLiked = false
        var wasLiked = false
        _users.value = _users.value.map { u ->
            if (u.id == userId) {
                wasLiked = u.isLiked
                isNowLiked = !u.isLiked
                val newCount = if (isNowLiked) u.likesCount + 1 else (u.likesCount - 1).coerceAtLeast(0)
                u.copy(isLiked = isNowLiked, likesCount = newCount)
            } else {
                u
            }
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.toggleProfileLike(userId, currentlyLiked = wasLiked) }
        }
        return isNowLiked
    }

    /**
     * Sends or toggles friend request with instant status update
     */
    fun sendFriendRequest(userId: String) {
        if (!guardWritable("Friend requests")) return
        _users.value = _users.value.map { u ->
            if (u.id == userId) {
                when (u.friendStatus) {
                    "none" -> u.copy(friendStatus = "pending", isFriend = false)
                    "pending" -> u.copy(friendStatus = "accepted", isFriend = true)
                    else -> u
                }
            } else {
                u
            }
        }
        if (isCloudSyncActive()) {
            ioScope.launch {
                supabaseRepo.sendOrAcceptFriendship(userId).onSuccess { nextStatus ->
                    _users.value = _users.value.map { u ->
                        if (u.id == userId) {
                            u.copy(friendStatus = nextStatus, isFriend = nextStatus == "accepted")
                        } else u
                    }
                }
            }
        }
    }

    /**
     * Updates current user's profile across the app and in the users list
     */
    fun updateCurrentUserProfile(
        name: String,
        handle: String,
        bio: String,
        gender: String,
        age: Int,
        country: String,
        countryCode: String,
        photos: List<String>,
        bannerUrl: String,
        audioPreviewTitle: String
    ) {
        if (!guardWritable("Updating profile")) return
        val updated = _currentUser.value.copy(
            name = name,
            handle = if (handle.startsWith("@")) handle else "@$handle",
            bio = bio,
            gender = gender,
            age = age,
            country = country,
            countryCode = countryCode,
            avatarUrl = photos.firstOrNull() ?: _currentUser.value.avatarUrl,
            photos = photos,
            bannerUrl = bannerUrl,
            audioPreviewTitle = audioPreviewTitle
        )
        _currentUser.value = updated
        _users.update { list -> list.map { if (it.id == updated.id) updated else it } }
        upsertProfileWithAutoQueue(updated, _settings.value)
    }

    /**
     * Sends a virtual gift to a user (e.g. 💎 Diamond, 🌹 Rose, 🎧 Golden Headphones)
     */
    fun sendVirtualGift(recipientId: String, giftName: String, giftEmoji: String): Boolean {
        if (!guardWritable("Sending gifts")) return false
        _users.value.find { it.id == recipientId } ?: return false
        val giftMessage = ChatMessage(
            id = "gift-${System.currentTimeMillis()}",
            sender = _currentUser.value.name,
            text = "Sent you a virtual gift: $giftEmoji $giftName! \uD83C\uDF89",
            timestamp = now()
        )
        _dms.update { currentMap ->
            val currentThread = currentMap[recipientId] ?: emptyList()
            currentMap + (recipientId to (currentThread + giftMessage))
        }

        // Increment recipient likes count as gift appreciation
        _users.update { list ->
            list.map { if (it.id == recipientId) it.copy(likesCount = it.likesCount + 10) else it }
        }
        return true
    }

    // =========================================================================
    // Blue Tick Verification System (User Submission & Admin Manual Control)
    // =========================================================================

    /**
     * Submits a picture for blue tick verification.
     * Legitimacy verification: checks for valid non-empty photo.
     * When autoConfirm is enabled and the photo is valid/legit, automatically confirms verification.
     * Admin retains exclusive manual review access to approve or revoke verification.
     */
    fun submitVerificationRequest(userId: String, photoUrl: String, autoConfirm: Boolean = true): Boolean {
        if (!guardWritable("Submitting verification")) return false
        if (photoUrl.isBlank()) return false
        val isLegit = photoUrl.length > 5 && (photoUrl.startsWith("http") || photoUrl.startsWith("data:") || photoUrl.startsWith("content:") || photoUrl.startsWith("/"))
        val isAutoApproved = autoConfirm && isLegit
        val status = if (isAutoApproved) "approved" else "pending"
        val verified = isAutoApproved

        _users.update { list ->
            list.map { u ->
                if (u.id == userId) {
                    u.copy(
                        isVerified = verified,
                        verificationStatus = status,
                        verificationPhotoUrl = photoUrl,
                        verificationSubmittedAt = System.currentTimeMillis()
                    )
                } else u
            }
        }

        if (_currentUser.value.id == userId) {
            _currentUser.update {
                it.copy(
                    isVerified = verified,
                    verificationStatus = status,
                    verificationPhotoUrl = photoUrl,
                    verificationSubmittedAt = System.currentTimeMillis()
                )
            }
        }
        return true
    }

    /**
     * Admin manual verification: Only owner or admin can manually verify, approve, or reject.
     */
    fun adminSetVerification(adminUserId: String, targetUserId: String, approve: Boolean): Boolean {
        if (!guardWritable("Verification updates")) return false
        val admin = _users.value.find { it.id == adminUserId } ?: _currentUser.value
        if (!isAdminOrOwnerUnlocked() || (admin.role != "owner" && admin.role != "admin")) {
            return false // Unauthorized: requires both gateway unlock and server-verified admin/owner role
        }
        val target = _users.value.find { it.id == targetUserId }
        if (target != null && (target.isOfficialOwner || target.role == "owner") && !admin.isOfficialOwner && admin.role != "owner") {
            return false // Ordinary admins cannot modify or unverify the official owner account
        }

        val status = if (approve) "approved" else "rejected"
        val verified = approve

        _users.value = _users.value.map { u ->
            if (u.id == targetUserId) {
                u.copy(isVerified = verified, verificationStatus = status)
            } else u
        }

        if (_currentUser.value.id == targetUserId) {
            _currentUser.value = _currentUser.value.copy(isVerified = verified, verificationStatus = status)
        }
        if (isCloudSyncActive()) {
            ioScope.launch { supabaseRepo.adminSetProfileVerification(targetUserId, approve) }
        }
        return true
    }

    // =========================================================================
    // Google Drive Backup & Conflict Resolution Engine
    // =========================================================================

    /**
     * Resolves data conflict between local chat history and inbound Google Drive backup.
     * Merges message histories by ID (seen > delivered > sent), resolves preferences
     * (latest timestamp wins), and strictly protects un-sent local messages in offline queue.
     */
    fun resolveDataConflict(driveBackup: DriveBackupPayload): MergeResult {
        val currentDms = _dms.value
        val allLocalMessages = currentDms.values.flatten()
        val localPrefs = UserPreferencesBackup(
            themeId = _theme.value.id,
            lastUpdatedIso = _preferencesLastUpdatedIso
        )
        val offlineMessages = _pendingSyncQueue.value.map {
            ChatMessage(
                id = it.id,
                sender = _currentUser.value.name,
                text = it.payloadDesc,
                status = "sent"
            )
        }

        val localSnapshot = LocalDataSnapshot(
            messages = allLocalMessages,
            chatHistory = currentDms,
            preferences = localPrefs,
            offlineQueue = offlineMessages
        )

        val result = ConflictResolutionEngine.resolveDataConflict(localSnapshot, driveBackup)

        // Apply merged chat history to repository
        _dms.value = result.mergedChatHistory

        // Apply resolved preference if newer
        val targetTheme = AppTheme.entries.find { it.id == result.mergedPreferences.themeId }
        if (targetTheme != null && targetTheme != _theme.value) {
            _theme.value = targetTheme
            _preferencesLastUpdatedIso = result.mergedPreferences.lastUpdatedIso
        }

        return result
    }

    /**
     * Restores chat history and preferences from Google Drive backup payload.
     */
    fun restoreFromDriveBackup(driveBackup: DriveBackupPayload): MergeResult {
        return resolveDataConflict(driveBackup)
    }

    /**
     * Packages current chat messages, preferences, and secondary media for Google Drive appDataFolder backup.
     */
    fun createBackupPayload(): DriveBackupPayload {
        val currentDms = _dms.value
        val prefs = UserPreferencesBackup(
            themeId = _theme.value.id,
            bubbleAccentId = "default",
            soundscapePreset = "rain",
            notificationsEnabled = true,
            lastUpdatedIso = UserPreferencesBackup.getCurrentIsoTimestamp()
        )
        return DriveBackupPayload(
            backupVersion = 1,
            timestamp = System.currentTimeMillis(),
            lastUpdatedIso = prefs.lastUpdatedIso,
            userPreferences = prefs,
            chatHistory = currentDms,
            offlineQueue = emptyList(),
            gameAchievements = mapOf("chess_wins" to 14, "mafia_wins" to 8),
            secondaryPhotos = _currentUser.value.photos.drop(1),
            driveFileId = "drive-vault-${System.currentTimeMillis()}"
        )
    }

    /**
     * Commits current chat history and preferences directly to user's Google Drive appDataFolder
     * and returns the real Drive API outcome.
     */
    suspend fun backupToDriveResult(context: Context): Result<co.znxdnd.echotalk.data.storage.DriveFileMetadata> {
        val payload = createBackupPayload()
        val driveMgr = DriveManager.getInstance(context)
        val result = driveMgr.saveBackup(payload)
        if (result.isSuccess) {
            _lastDriveBackupStatus.value = driveMgr.lastBackupStatus.value
        }
        return result
    }

    /**
     * Silently commits current chat history and preferences directly to user's Google Drive appDataFolder.
     * Throws on authorization or network failure rather than returning a fake success.
     */
    suspend fun backupToDriveSilent(context: Context): DriveBackupPayload {
        val payload = createBackupPayload()
        val driveMgr = DriveManager.getInstance(context)
        val metadata = driveMgr.saveBackup(payload).getOrThrow()
        _lastDriveBackupStatus.value = driveMgr.lastBackupStatus.value
        return payload.copy(driveFileId = metadata.id)
    }

    /**
     * Restores chat history from Google Drive appDataFolder using conflict resolution,
     * surfacing real authorization or network failures via Result.
     */
    suspend fun restoreChatHistoryFromDriveResult(context: Context): Result<MergeResult?> {
        val driveMgr = DriveManager.getInstance(context)
        val backupResult = driveMgr.fetchLatestBackup()
        if (backupResult.isFailure) {
            return Result.failure(backupResult.exceptionOrNull() ?: IllegalStateException("Drive restore failed"))
        }
        val payload = backupResult.getOrNull() ?: return Result.success(null)
        val merged = resolveDataConflict(payload)
        _lastDriveBackupStatus.value = driveMgr.lastBackupStatus.value
        return Result.success(merged)
    }

    /**
     * Restores chat history from Google Drive appDataFolder using conflict resolution.
     */
    suspend fun restoreChatHistoryFromDrive(context: Context): MergeResult? {
        return restoreChatHistoryFromDriveResult(context).getOrNull()
    }

    /**
     * Records a user-submitted safety report into the moderation quarantine audit log.
     */
    fun submitSafetyReport(targetUser: String, reason: String): Boolean {
        if (!guardWritable("Submitting safety reports")) return false
        val cleanTarget = targetUser.trim()
        val cleanReason = reason.trim()
        if (cleanTarget.isEmpty() || cleanReason.isEmpty()) return false
        val entry = AdminVaultEntry(
            id = "report-${System.currentTimeMillis()}",
            originalMsgId = "user-report-${System.currentTimeMillis()}",
            timestamp = now(),
            sender = _currentUser.value.name,
            target = cleanTarget,
            mediaUrl = cleanReason,
            isDoodle = false,
            caption = "Safety Report: $cleanReason",
            openedByRecipient = false
        )
        _sysSecVaultQueue.update { listOf(entry) + it }
        _adminVault.update { listOf(entry) + it }
        Log.i("EchoTalkRepository", "Safety report submitted against $cleanTarget")
        return true
    }

    suspend fun uploadChatImageWithSafetyIntake(
        context: Context,
        localPathOrUri: String,
        sourceKind: String,
        partnerId: String? = null,
        roomId: String? = null
    ): Result<ImageIntakeResult> {
        if (!guardWritable("Uploading media")) {
            return Result.failure(SecurityException("Action disabled in preview mode"))
        }
        if (!isCloudSyncActive()) {
            return Result.success(
                ImageIntakeResult(
                    decision = "offline",
                    blurred = false,
                    blocked = false,
                    mediaUrl = localPathOrUri
                )
            )
        }
        return supabaseRepo.uploadChatImageWithSafetyIntake(
            context = context,
            localPathOrUri = localPathOrUri,
            sourceKind = sourceKind,
            partnerId = partnerId,
            roomId = roomId
        )
    }

    suspend fun submitSafetyVaultReport(
        subjectUserId: String?,
        subjectIdentifier: String = "",
        reasonCode: String,
        itemKind: String = "text",
        itemRef: String = "",
        itemText: String = "",
        contextKind: String = "profile",
        messageId: String? = null,
        partnerId: String? = null,
        roomId: String? = null
    ): Result<String> {
        if (!guardWritable("Submitting safety reports")) {
            return Result.failure(SecurityException("Action disabled in preview mode"))
        }
        if (!isCloudSyncActive()) {
            return Result.failure(IllegalStateException("Connect to the internet to submit a Safety Vault report."))
        }
        val cleanHandle = subjectIdentifier.trim().removePrefix("@")
        val resolvedUid = subjectUserId?.takeIf { it.isNotBlank() }
            ?: _users.value.find {
                it.id == cleanHandle ||
                    it.handle.removePrefix("@").equals(cleanHandle, ignoreCase = true) ||
                    it.name.equals(subjectIdentifier.trim(), ignoreCase = true)
            }?.id
            ?: supabaseRepo.resolveProfileIdByHandleOrName(subjectIdentifier)
            ?: return Result.failure(IllegalArgumentException("Member not found. Enter a valid handle or user ID."))

        return supabaseRepo.submitSafetyReport(
            subjectUserId = resolvedUid,
            reasonCode = reasonCode,
            itemKind = itemKind,
            itemRef = itemRef,
            itemText = itemText,
            contextKind = contextKind,
            messageId = messageId,
            partnerId = partnerId,
            roomId = roomId
        )
    }

    /**
     * Captures live system diagnostics (offline queue size, resilience state, user role) and persists an internal diagnostic entry.
     */
    fun submitDiagnosticReport(description: String): String? {
        val clean = description.trim()
        if (clean.isEmpty()) return null
        val schemaState = ResilienceGuardian.status.value.schemaState.name
        val queueSize = _pendingSyncQueue.value.size
        val summary = "schema=$schemaState, offline=${_isOffline.value}, queued=$queueSize, role=${_currentUser.value.role}"
        Log.i("EchoTalkDiagnostics", "Report: $clean | $summary")
        return summary
    }
}
