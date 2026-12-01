package co.znxdnd.echotalk.data.local

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import co.znxdnd.echotalk.data.local.dao.PendingQueueDao
import co.znxdnd.echotalk.data.local.entity.PendingQueueEntity
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.GameChallengeData
import co.znxdnd.echotalk.data.remote.SupabaseAuthService
import co.znxdnd.echotalk.data.remote.SupabaseClientProvider
import co.znxdnd.echotalk.data.remote.SupabaseConfig
import co.znxdnd.echotalk.data.remote.SupabaseSocialRepository
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import co.znxdnd.echotalk.utils.ErrorCategory
import co.znxdnd.echotalk.utils.ErrorRecoveryManager
import co.znxdnd.echotalk.utils.ResilienceGuardian
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class QueuedMessageMetadata(
    val audioWaveform: List<Float> = emptyList(),
    val isChallenge: Boolean = false,
    val challengeGameId: String? = null,
    val challengeGameTitle: String? = null,
    val challengeChallenger: String? = null,
    val challengeOpponent: String? = null,
    val challengeStatus: String? = null,
    val challengeId: String? = null,
    val challengeCode: String? = null,
    val challengeTimeControl: String? = null,
    val challengePreferredColor: String? = null,
    val challengeExpiresAtMs: Long = 0L,
    val challengeKind: String? = null,
    val isSticker: Boolean = false,
    val isGif: Boolean = false,
    val stickerPackId: String? = null,
    val isForwarded: Boolean = false,
    val forwardedFrom: String? = null,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null
)

/**
 * OfflineQueueManager: Persists outgoing DMs, room messages, profile updates, and preference syncs
 * in Room partitioned by owning account UID, claiming batches atomically and deleting tasks only
 * after confirmed server acceptance.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OfflineQueueManager private constructor(
    private val context: Context,
    private val dao: PendingQueueDao,
    private val isTestHarness: Boolean = false,
    private val activeOwnerProvider: () -> String? = {
        EchoTalkRepository.getInstance().resolveCanonicalAccountId()
    },
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val testDispatcher: (suspend (PendingQueueEntity) -> Result<ChatMessage?>)? = null
) {
    companion object {
        private const val TAG = "OfflineQueueManager"
        const val MAX_RETRY_ATTEMPTS = 8
        const val STALE_CLAIM_TIMEOUT_MS = 60_000L
        const val DEFAULT_CLAIM_BATCH_SIZE = 20
        const val TASK_MESSAGE = "MESSAGE"
        const val TASK_ROOM_MESSAGE = "ROOM_MESSAGE"
        const val TASK_PROFILE_UPSERT = "PROFILE_UPSERT"
        const val TASK_PREFERENCES_SYNC = "PREFERENCES_SYNC"

        @Volatile
        private var instance: OfflineQueueManager? = null

        fun getInstance(context: Context): OfflineQueueManager {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val db = AppRoomDatabase.getInstance(context)
                    OfflineQueueManager(context.applicationContext, db.pendingQueueDao(), isTestHarness = false).also {
                        instance = it
                    }
                }
            }
        }

        fun createForTesting(
            context: Context,
            dao: PendingQueueDao,
            activeOwnerProvider: () -> String? = {
                EchoTalkRepository.getInstance().resolveCanonicalAccountId() ?: "test-owner-default"
            },
            nowProvider: () -> Long = { System.currentTimeMillis() },
            dispatcher: (suspend (PendingQueueEntity) -> Result<ChatMessage?>)? = null
        ): OfflineQueueManager {
            return OfflineQueueManager(
                context = context,
                dao = dao,
                isTestHarness = true,
                activeOwnerProvider = activeOwnerProvider,
                nowProvider = nowProvider,
                testDispatcher = dispatcher
            )
        }

        internal fun encodeMessageMetadata(message: ChatMessage): String {
            val payload = QueuedMessageMetadata(
                audioWaveform = message.audioWaveform,
                isChallenge = message.isChallenge || message.challengeData != null,
                challengeGameId = message.challengeData?.gameId,
                challengeGameTitle = message.challengeData?.gameTitle,
                challengeChallenger = message.challengeData?.challenger,
                challengeOpponent = message.challengeData?.opponent,
                challengeStatus = message.challengeData?.status,
                challengeId = message.challengeData?.challengeId,
                challengeCode = message.challengeData?.challengeCode,
                challengeTimeControl = message.challengeData?.timeControlLabel,
                challengePreferredColor = message.challengeData?.preferredColor,
                challengeExpiresAtMs = message.challengeData?.expiresAtMs ?: 0L,
                challengeKind = message.challengeData?.kind,
                isSticker = message.isSticker,
                isGif = message.isGif,
                stickerPackId = message.stickerPackId,
                isForwarded = message.isForwarded,
                forwardedFrom = message.forwardedFrom,
                replyToId = message.replyToId,
                replyToSender = message.replyToSender,
                replyToText = message.replyToText
            )
            return runCatching {
                SupabaseClientProvider.json.encodeToString(QueuedMessageMetadata.serializer(), payload)
            }.getOrDefault("")
        }

        internal fun decodeMessageMetadata(payloadJson: String): QueuedMessageMetadata? {
            if (payloadJson.isBlank()) return null
            return runCatching {
                SupabaseClientProvider.json.decodeFromString(QueuedMessageMetadata.serializer(), payloadJson)
            }.getOrNull()
        }

        internal fun computeBackoffDelayMs(retryCount: Int): Long {
            val exponent = retryCount.coerceIn(0, 5)
            return (1_000L * (1L shl exponent)).coerceAtMost(32_000L)
        }

        internal fun isValidAccountOwner(ownerId: String?): Boolean {
            return !ownerId.isNullOrBlank() && ownerId != AppRoomDatabase.LEGACY_UNASSIGNED_OWNER
        }
    }

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + ResilienceGuardian.safeScopeExceptionHandler(TAG)
    )
    private val flushMutex = Mutex()
    private val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _isConnected = MutableStateFlow(checkInitialConnectivity())
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isFlushing = MutableStateFlow(false)
    val isFlushing: StateFlow<Boolean> = _isFlushing.asStateFlow()

    private val _activeOwnerId = MutableStateFlow<String?>(
        activeOwnerProvider()?.takeIf { isValidAccountOwner(it) }
    )
    val activeOwnerId: StateFlow<String?> = _activeOwnerId.asStateFlow()

    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

    val pendingTasks: Flow<List<PendingQueueEntity>> = _activeOwnerId.flatMapLatest { ownerId ->
        val validOwner = ownerId?.takeIf { isValidAccountOwner(it) }
        if (validOwner == null) {
            flowOf(emptyList())
        } else {
            dao.getPendingForOwnerFlow(validOwner)
        }
    }.catch { err ->
        Log.w(TAG, "Pending queue observation fallback: ${err.message}")
        emit(emptyList())
    }

    init {
        if (!isTestHarness) {
            registerNetworkCallback()
        }
    }

    fun setActiveOwner(ownerAccountId: String?) {
        _activeOwnerId.value = ownerAccountId?.takeIf { isValidAccountOwner(it) }
    }

    private fun resolveActiveOwnerId(): String? {
        val provided = activeOwnerProvider()?.takeIf { isValidAccountOwner(it) }
        if (provided != _activeOwnerId.value) {
            _activeOwnerId.value = provided
        }
        return provided
    }

    private fun checkInitialConnectivity(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val activeNetwork = cm?.activeNetwork
            val caps = cm?.getNetworkCapabilities(activeNetwork)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } catch (_: Throwable) {
            true
        }
    }

    private fun registerNetworkCallback() {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            connectivityManager?.registerNetworkCallback(
                request,
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        Log.i(TAG, "Network connection restored. Auto-healing realtime and pending queue...")
                        _isConnected.value = true
                        ResilienceGuardian.onNetworkRestored()
                        val ownerId = resolveActiveOwnerId()?.takeIf { isValidAccountOwner(it) }
                        if (ownerId != null && SupabaseConfig.isConfigured) {
                            scope.launch {
                                dao.clearRetryDelaysForOwner(ownerId)
                                flushQueue()
                            }
                        }
                    }

                    override fun onLost(network: Network) {
                        Log.w(TAG, "Network connection lost. Offline queuing active.")
                        _isConnected.value = false
                    }
                }
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register NetworkCallback: ${e.message}")
        }
    }

    suspend fun recoverStuckTasks(ownerAccountId: String? = resolveActiveOwnerId()): Int {
        val validOwner = ownerAccountId?.takeIf { isValidAccountOwner(it) } ?: return 0
        return try {
            val staleBefore = nowProvider() - STALE_CLAIM_TIMEOUT_MS
            dao.releaseStaleClaimsForOwner(validOwner, staleBefore)
        } catch (e: Exception) {
            Log.w(TAG, "Queue task recovery warning: ${e.message}")
            0
        }
    }

    suspend fun enqueueMessage(
        recipientId: String,
        senderName: String,
        text: String,
        isViewOnce: Boolean = false,
        isDoodle: Boolean = false,
        mediaUrl: String? = null,
        isAudio: Boolean = false,
        audioDuration: String? = null,
        clientMsgId: String = "offline-msg-${UUID.randomUUID()}",
        payloadJson: String = "",
        ownerAccountId: String? = null
    ): PendingQueueEntity {
        val resolvedOwner = (ownerAccountId ?: resolveActiveOwnerId())
            ?.takeIf { isValidAccountOwner(it) }
            ?: throw IllegalStateException("Cannot enqueue offline DM without an authenticated account owner.")

        val entity = PendingQueueEntity(
            id = clientMsgId,
            ownerAccountId = resolvedOwner,
            idempotencyKey = clientMsgId,
            taskType = TASK_MESSAGE,
            recipientId = recipientId,
            senderName = senderName,
            text = text,
            timestamp = nowProvider(),
            isViewOnce = isViewOnce,
            isDoodle = isDoodle,
            mediaUrl = mediaUrl,
            isAudio = isAudio,
            audioDuration = audioDuration,
            payloadJson = payloadJson,
            retryCount = 0,
            nextRetryAtMs = 0L,
            lastError = null,
            claimToken = null,
            claimedAtMs = 0L,
            status = PendingQueueEntity.STATUS_PENDING
        )
        dao.upsertNonProcessingTask(entity)
        Log.d(TAG, "Enqueued pending DM in Room for owner=$resolvedOwner: ${entity.id}")

        if (!isTestHarness && _isConnected.value && SupabaseConfig.isConfigured && !ResilienceGuardian.isSchemaCircuitOpen()) {
            scope.launch { flushQueue() }
        }

        return entity
    }

    suspend fun enqueueDirectMessage(
        recipientId: String,
        senderName: String,
        message: ChatMessage,
        ownerAccountId: String? = null
    ): PendingQueueEntity {
        return enqueueMessage(
            recipientId = recipientId,
            senderName = senderName,
            text = message.text,
            isViewOnce = message.isViewOnce,
            isDoodle = message.isDoodle,
            mediaUrl = message.mediaUrl,
            isAudio = message.isAudio,
            audioDuration = message.audioDuration,
            clientMsgId = message.id,
            payloadJson = encodeMessageMetadata(message),
            ownerAccountId = ownerAccountId
        )
    }

    suspend fun enqueueRoomMessage(
        roomId: String,
        senderName: String,
        message: ChatMessage,
        ownerAccountId: String? = null
    ): PendingQueueEntity {
        val resolvedOwner = (ownerAccountId ?: resolveActiveOwnerId())
            ?.takeIf { isValidAccountOwner(it) }
            ?: throw IllegalStateException("Cannot enqueue offline room message without an authenticated account owner.")

        val entity = PendingQueueEntity(
            id = message.id,
            ownerAccountId = resolvedOwner,
            idempotencyKey = message.id,
            taskType = TASK_ROOM_MESSAGE,
            recipientId = roomId,
            senderName = senderName,
            text = message.text,
            timestamp = nowProvider(),
            isAudio = message.isAudio,
            audioDuration = message.audioDuration,
            payloadJson = encodeMessageMetadata(message),
            retryCount = 0,
            nextRetryAtMs = 0L,
            lastError = null,
            claimToken = null,
            claimedAtMs = 0L,
            status = PendingQueueEntity.STATUS_PENDING
        )
        dao.upsertNonProcessingTask(entity)
        Log.d(TAG, "Enqueued pending room message in Room for owner=$resolvedOwner: ${entity.id}")

        if (!isTestHarness && _isConnected.value && SupabaseConfig.isConfigured && !ResilienceGuardian.isSchemaCircuitOpen()) {
            scope.launch { flushQueue() }
        }
        return entity
    }

    suspend fun enqueueProfileSync(userId: String, displayName: String, ownerAccountId: String? = userId) {
        val resolvedOwner = (ownerAccountId ?: resolveActiveOwnerId())
            ?.takeIf { isValidAccountOwner(it) } ?: return
        try {
            val taskId = "sync-profile-$resolvedOwner"
            val entity = PendingQueueEntity(
                id = taskId,
                ownerAccountId = resolvedOwner,
                idempotencyKey = taskId,
                taskType = TASK_PROFILE_UPSERT,
                recipientId = resolvedOwner,
                senderName = displayName,
                text = "profile_sync",
                timestamp = nowProvider(),
                status = PendingQueueEntity.STATUS_PENDING
            )
            dao.upsertNonProcessingTask(entity)
        } catch (e: Exception) {
            Log.w(TAG, "Could not enqueue profile sync: ${e.message}")
        }
    }

    suspend fun enqueuePreferencesSync(userId: String, ownerAccountId: String? = userId) {
        val resolvedOwner = (ownerAccountId ?: resolveActiveOwnerId())
            ?.takeIf { isValidAccountOwner(it) } ?: return
        try {
            val taskId = "sync-prefs-$resolvedOwner"
            val entity = PendingQueueEntity(
                id = taskId,
                ownerAccountId = resolvedOwner,
                idempotencyKey = taskId,
                taskType = TASK_PREFERENCES_SYNC,
                recipientId = resolvedOwner,
                senderName = "self",
                text = "preferences_sync",
                timestamp = nowProvider(),
                status = PendingQueueEntity.STATUS_PENDING
            )
            dao.upsertNonProcessingTask(entity)
        } catch (e: Exception) {
            Log.w(TAG, "Could not enqueue preferences sync: ${e.message}")
        }
    }

    internal fun buildDraftMessage(task: PendingQueueEntity): ChatMessage {
        val meta = decodeMessageMetadata(task.payloadJson)
        val challenge = if (meta != null && meta.isChallenge && !meta.challengeGameId.isNullOrBlank()) {
            GameChallengeData(
                gameId = meta.challengeGameId,
                gameTitle = meta.challengeGameTitle.orEmpty(),
                challenger = meta.challengeChallenger.orEmpty(),
                opponent = meta.challengeOpponent.orEmpty(),
                status = meta.challengeStatus ?: "pending",
                challengeId = meta.challengeId.orEmpty(),
                challengeCode = meta.challengeCode.orEmpty(),
                timeControlLabel = meta.challengeTimeControl ?: "5+0 Blitz",
                preferredColor = meta.challengePreferredColor ?: "random",
                expiresAtMs = meta.challengeExpiresAtMs,
                kind = meta.challengeKind ?: "friend"
            )
        } else null
        return ChatMessage(
            id = task.idempotencyKey.ifBlank { task.id },
            sender = task.senderName,
            text = task.text,
            timestamp = timeFormat.format(Date(task.timestamp)),
            status = if (isTestHarness && testDispatcher == null) "delivered" else "sent",
            isViewOnce = task.isViewOnce,
            isDoodle = task.isDoodle,
            mediaUrl = task.mediaUrl,
            isAudio = task.isAudio,
            audioDuration = task.audioDuration,
            audioWaveform = meta?.audioWaveform ?: emptyList(),
            isChallenge = challenge != null,
            challengeData = challenge,
            isSticker = meta?.isSticker ?: false,
            isGif = meta?.isGif ?: false,
            stickerPackId = meta?.stickerPackId,
            isForwarded = meta?.isForwarded ?: false,
            forwardedFrom = meta?.forwardedFrom,
            replyToId = meta?.replyToId,
            replyToSender = meta?.replyToSender,
            replyToText = meta?.replyToText
        )
    }

    suspend fun flushQueue(
        onMessageDelivered: ((String, ChatMessage) -> Unit)? = null
    ): Int = flushQueueWithCallbacks(
        onMessageDelivered = onMessageDelivered,
        onRoomMessageDelivered = null
    )

    suspend fun flushQueueWithCallbacks(
        onMessageDelivered: ((String, ChatMessage) -> Unit)? = null,
        onRoomMessageDelivered: ((String, ChatMessage) -> Unit)? = null
    ): Int {
        if (!isTestHarness && !_isConnected.value) {
            Log.d(TAG, "Offline: keeping queued items pending until connectivity returns.")
            return 0
        }
        if (!isTestHarness && !SupabaseConfig.isConfigured) {
            Log.d(TAG, "Supabase not configured: keeping queued items pending.")
            return 0
        }
        if (!isTestHarness && ResilienceGuardian.isSchemaCircuitOpen()) {
            Log.d(TAG, "Supabase schema cooldown active: keeping queued items pending.")
            return 0
        }

        val initialOwner = resolveActiveOwnerId()
        if (!isValidAccountOwner(initialOwner)) {
            Log.d(TAG, "No authenticated active owner: skipping offline queue flush.")
            return 0
        }

        return flushMutex.withLock {
            val activeOwnerAtStart = resolveActiveOwnerId()?.takeIf { isValidAccountOwner(it) }
                ?: return@withLock 0

            _isFlushing.value = true
            var dispatchedCount = 0
            try {
                val nowMs = nowProvider()
                val claimToken = UUID.randomUUID().toString()
                val claimedBatch = dao.claimNextBatch(
                    ownerAccountId = activeOwnerAtStart,
                    claimToken = claimToken,
                    nowMs = nowMs,
                    staleBeforeMs = nowMs - STALE_CLAIM_TIMEOUT_MS,
                    maxRetries = MAX_RETRY_ATTEMPTS,
                    limit = DEFAULT_CLAIM_BATCH_SIZE
                )
                Log.d(TAG, "Claimed ${claimedBatch.size} tasks for owner=$activeOwnerAtStart (token=${claimToken.take(8)})")

                for (task in claimedBatch) {
                    val currentOwner = resolveActiveOwnerId()
                    if (!isValidAccountOwner(currentOwner) || currentOwner != task.ownerAccountId) {
                        Log.w(
                            TAG,
                            "Ownership changed mid-flush (expected=${task.ownerAccountId}, actual=$currentOwner); " +
                                "reverting claim for task=${task.id} cleanly without sending."
                        )
                        dao.revertClaimToPending(
                            id = task.id,
                            ownerAccountId = task.ownerAccountId,
                            claimToken = claimToken,
                            nextRetryAtMs = 0L,
                            lastError = "Account switched before dispatch"
                        )
                        continue
                    }

                    val stableIdempotencyKey = task.idempotencyKey.ifBlank { task.id }
                    try {
                        when (task.taskType) {
                            TASK_PROFILE_UPSERT -> {
                                if (testDispatcher != null) {
                                    testDispatcher.invoke(task).getOrElse { err -> throw err }
                                } else if (!isTestHarness) {
                                    val repo = EchoTalkRepository.getInstance()
                                    if (repo.resolveCanonicalAccountId() != task.ownerAccountId) {
                                        throw SecurityException("Account owner mismatch before profile sync")
                                    }
                                    SupabaseSocialRepository.getInstance()
                                        .upsertProfile(repo.currentUser.value, repo.settings.value)
                                        .getOrElse { err -> throw err }
                                }
                                if (dao.confirmAcceptedAndDelete(task.id, task.ownerAccountId, claimToken)) {
                                    dispatchedCount++
                                }
                            }

                            TASK_PREFERENCES_SYNC -> {
                                if (testDispatcher != null) {
                                    testDispatcher.invoke(task).getOrElse { err -> throw err }
                                } else if (!isTestHarness) {
                                    val repo = EchoTalkRepository.getInstance()
                                    if (repo.resolveCanonicalAccountId() != task.ownerAccountId) {
                                        throw SecurityException("Account owner mismatch before preferences sync")
                                    }
                                    SupabaseSocialRepository.getInstance()
                                        .syncPreferences(repo.settings.value)
                                        .getOrElse { err -> throw err }
                                }
                                if (dao.confirmAcceptedAndDelete(task.id, task.ownerAccountId, claimToken)) {
                                    dispatchedCount++
                                }
                            }

                            TASK_ROOM_MESSAGE -> {
                                val draftMessage = buildDraftMessage(task)
                                val deliveredMessage = when {
                                    testDispatcher != null ->
                                        testDispatcher.invoke(task).getOrElse { err -> throw err } ?: draftMessage
                                    isTestHarness -> draftMessage
                                    else -> {
                                        if (SupabaseSocialRepository.getInstance().currentUid() != task.ownerAccountId) {
                                            throw SecurityException("Supabase session mismatch before room send")
                                        }
                                        SupabaseSocialRepository.getInstance().sendRoomMessage(
                                            roomId = task.recipientId,
                                            clientMsgId = stableIdempotencyKey,
                                            senderName = task.senderName,
                                            text = draftMessage.text,
                                            isAudio = draftMessage.isAudio,
                                            duration = draftMessage.audioDuration,
                                            replyToId = draftMessage.replyToId,
                                            replyToSender = draftMessage.replyToSender,
                                            replyToText = draftMessage.replyToText
                                        ).getOrElse { err -> throw err }
                                    }
                                }
                                if (dao.confirmAcceptedAndDelete(task.id, task.ownerAccountId, claimToken)) {
                                    onRoomMessageDelivered?.invoke(task.recipientId, deliveredMessage)
                                    dispatchedCount++
                                    Log.d(TAG, "Synced and deleted queued room message: ${task.id}")
                                }
                            }

                            else -> {
                                val draftMessage = buildDraftMessage(task)
                                val deliveredMessage = when {
                                    testDispatcher != null ->
                                        testDispatcher.invoke(task).getOrElse { err -> throw err } ?: draftMessage
                                    isTestHarness -> draftMessage
                                    else -> {
                                        if (SupabaseSocialRepository.getInstance().currentUid() != task.ownerAccountId) {
                                            throw SecurityException("Supabase session mismatch before DM send")
                                        }
                                        SupabaseSocialRepository.getInstance().sendDirectMessage(
                                            partnerId = task.recipientId,
                                            senderName = task.senderName,
                                            message = draftMessage,
                                            clientMsgId = stableIdempotencyKey
                                        ).getOrElse { err -> throw err }
                                    }
                                }
                                if (dao.confirmAcceptedAndDelete(task.id, task.ownerAccountId, claimToken)) {
                                    onMessageDelivered?.invoke(task.recipientId, deliveredMessage)
                                    dispatchedCount++
                                    Log.d(TAG, "Synced and deleted pending DM task: ${task.id}")
                                }
                            }
                        }
                    } catch (e: Exception) {
                        handleTaskDispatchFailure(task, claimToken, e)
                    }
                }
            } finally {
                _isFlushing.value = false
            }

            dispatchedCount
        }
    }

    private suspend fun handleTaskDispatchFailure(
        task: PendingQueueEntity,
        claimToken: String,
        e: Exception
    ) {
        val category = ErrorRecoveryManager.classifyError(e)
        val errorSummary = (e.message ?: category.name).take(240)
        val now = nowProvider()

        when (category) {
            ErrorCategory.AUTHENTICATION, ErrorCategory.SCHEMA_MISSING -> {
                dao.revertClaimToPending(
                    id = task.id,
                    ownerAccountId = task.ownerAccountId,
                    claimToken = claimToken,
                    nextRetryAtMs = now + computeBackoffDelayMs(task.retryCount),
                    lastError = errorSummary
                )
                ResilienceGuardian.reportNonFatal("OfflineQueue:${task.taskType}", e)
            }

            ErrorCategory.AUTH_EXPIRED -> {
                val refreshed = if (!isTestHarness) {
                    SupabaseAuthService.getInstance(context).refreshSessionIfNeeded()
                } else false
                if (refreshed) {
                    dao.revertClaimToPending(
                        id = task.id,
                        ownerAccountId = task.ownerAccountId,
                        claimToken = claimToken,
                        nextRetryAtMs = 0L,
                        lastError = null
                    )
                } else {
                    val nextRetries = task.retryCount + 1
                    val isPermanent = nextRetries >= MAX_RETRY_ATTEMPTS
                    dao.finishAttemptWithFailureIfClaimed(
                        id = task.id,
                        ownerAccountId = task.ownerAccountId,
                        claimToken = claimToken,
                        nextStatus = if (isPermanent) {
                            PendingQueueEntity.STATUS_PERMANENTLY_REJECTED
                        } else {
                            PendingQueueEntity.STATUS_FAILED
                        },
                        nextRetryCount = nextRetries,
                        nextRetryAtMs = now + computeBackoffDelayMs(task.retryCount),
                        lastError = errorSummary
                    )
                }
                ResilienceGuardian.reportNonFatal("OfflineQueue:${task.taskType}", e)
            }

            ErrorCategory.PERMISSION, ErrorCategory.VALIDATION -> {
                Log.w(TAG, "Permanently rejected queue task ${task.id} ($category): $errorSummary")
                dao.finishAttemptWithFailureIfClaimed(
                    id = task.id,
                    ownerAccountId = task.ownerAccountId,
                    claimToken = claimToken,
                    nextStatus = PendingQueueEntity.STATUS_PERMANENTLY_REJECTED,
                    nextRetryCount = task.retryCount + 1,
                    nextRetryAtMs = Long.MAX_VALUE,
                    lastError = errorSummary
                )
            }

            ErrorCategory.NETWORK, ErrorCategory.RATE_LIMITED, ErrorCategory.STORAGE, ErrorCategory.UNKNOWN -> {
                val nextRetries = task.retryCount + 1
                val isPermanent = nextRetries >= MAX_RETRY_ATTEMPTS
                val delayMs = computeBackoffDelayMs(task.retryCount)
                val nextAt = if (isPermanent) Long.MAX_VALUE else now + delayMs
                Log.w(TAG, "Deferred queue task ${task.id} ($category), retry=$nextRetries, backoff=${delayMs}ms: $errorSummary")
                dao.finishAttemptWithFailureIfClaimed(
                    id = task.id,
                    ownerAccountId = task.ownerAccountId,
                    claimToken = claimToken,
                    nextStatus = if (isPermanent) {
                        PendingQueueEntity.STATUS_PERMANENTLY_REJECTED
                    } else {
                        PendingQueueEntity.STATUS_FAILED
                    },
                    nextRetryCount = nextRetries,
                    nextRetryAtMs = nextAt,
                    lastError = errorSummary
                )
            }
        }
    }

    suspend fun clearQueueForOwner(ownerAccountId: String? = resolveActiveOwnerId()) {
        val validOwner = ownerAccountId?.takeIf { isValidAccountOwner(it) } ?: return
        dao.clearAllForOwner(validOwner)
    }

    suspend fun clearQueue() {
        val ownerId = resolveActiveOwnerId()?.takeIf { isValidAccountOwner(it) }
        if (ownerId != null) {
            dao.clearAllForOwner(ownerId)
        }
    }

    suspend fun getPendingCount(ownerAccountId: String? = resolveActiveOwnerId()): Int {
        val validOwner = ownerAccountId?.takeIf { isValidAccountOwner(it) } ?: return 0
        return dao.getPendingForOwnerList(validOwner).size
    }

    suspend fun getRetryableCount(ownerAccountId: String? = resolveActiveOwnerId()): Int {
        val validOwner = ownerAccountId?.takeIf { isValidAccountOwner(it) } ?: return 0
        return dao.countRetryableForOwner(validOwner, MAX_RETRY_ATTEMPTS)
    }

    suspend fun getPendingTasksForOwner(ownerAccountId: String? = resolveActiveOwnerId()): List<PendingQueueEntity> {
        val validOwner = ownerAccountId?.takeIf { isValidAccountOwner(it) } ?: return emptyList()
        return dao.getPendingForOwnerList(validOwner)
    }

    fun setSimulatedConnected(connected: Boolean) {
        _isConnected.value = connected
        if (connected) {
            val ownerId = resolveActiveOwnerId()?.takeIf { isValidAccountOwner(it) }
            if (ownerId != null) {
                scope.launch {
                    dao.clearRetryDelaysForOwner(ownerId)
                    if (!isTestHarness) {
                        flushQueue()
                    }
                }
            }
        }
    }
}
