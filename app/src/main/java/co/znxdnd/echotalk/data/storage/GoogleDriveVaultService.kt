package co.znxdnd.echotalk.data.storage

import android.content.Context
import android.util.Log
import co.znxdnd.echotalk.data.local.OfflineQueueManager
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.repository.AppTheme
import co.znxdnd.echotalk.data.repository.EchoTalkRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * GoogleDriveVaultService: Manages user's private Google Account Vault (appDataFolder)
 * sync, backup, and restore without touching central app servers.
 */
class GoogleDriveVaultService private constructor(
    private val context: Context,
    private val repository: EchoTalkRepository
) {
    companion object {
        const val TAG = "GoogleDriveVault"
        const val DRIVE_APP_DATA_ENDPOINT = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder"

        @Volatile
        private var instance: GoogleDriveVaultService? = null

        fun getInstance(context: Context): GoogleDriveVaultService {
            return instance ?: synchronized(this) {
                instance ?: GoogleDriveVaultService(
                    context.applicationContext,
                    EchoTalkRepository.getInstance()
                ).also { instance = it }
            }
        }
    }

    private val _lastBackupPayload = MutableStateFlow<DriveBackupPayload?>(null)
    val lastBackupPayload: StateFlow<DriveBackupPayload?> = _lastBackupPayload.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncStatusMessage = MutableStateFlow<String?>(null)
    val syncStatusMessage: StateFlow<String?> = _syncStatusMessage.asStateFlow()

    /**
     * Backup to Google Drive appDataFolder.
     * Enforces Zero Cross-Syncing: chat history and personal settings are packaged
     * strictly for the user's private appDataFolder and never stored on public server tables.
     */
    suspend fun backupToDrive(): DriveBackupPayload = withContext(Dispatchers.IO) {
        _isSyncing.value = true
        _syncStatusMessage.value = "Preparing private backup for appDataFolder..."

        try {
            val nowMs = System.currentTimeMillis()
            val dms = repository.dms.value
                .mapValues { (_, msgs) ->
                    msgs.filter { it.expiresAtMillis <= 0L || it.expiresAtMillis > nowMs }
                }
                .filterValues { it.isNotEmpty() }
            val currentTheme = repository.theme.value
            val currentUser = repository.currentUser.value

            val prefs = UserPreferencesBackup(
                themeId = currentTheme.id,
                bubbleAccentId = "default",
                soundscapePreset = "rain",
                notificationsEnabled = true,
                lastUpdatedIso = UserPreferencesBackup.getCurrentIsoTimestamp()
            )

            val initialPayload = DriveBackupPayload(
                backupVersion = 1,
                timestamp = nowMs,
                lastUpdatedIso = prefs.lastUpdatedIso,
                userPreferences = prefs,
                chatHistory = dms,
                offlineQueue = emptyList(),
                gameAchievements = emptyMap(),
                secondaryPhotos = currentUser.photos.drop(1),
                driveFileId = "drive-vault-$nowMs"
            )

            val metadata = DriveManager.getInstance(context).saveBackup(initialPayload).getOrElse { err ->
                _syncStatusMessage.value = err.message ?: "Google Drive backup failed."
                throw err
            }
            val committed = initialPayload.copy(driveFileId = metadata.id)
            _lastBackupPayload.value = committed
            _syncStatusMessage.value = "Backup committed to Google Drive ($DRIVE_APP_DATA_ENDPOINT)"
            Log.i(TAG, "Private Drive Backup successful: ${committed.driveFileId}")
            committed
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * Restore from Google Drive appDataFolder.
     * Restores user settings and chat logs without touching central app servers,
     * executing full conflict resolution and preserving any pending offline queue items.
     */
    suspend fun restoreFromDrive(simulatedPayload: DriveBackupPayload? = null): MergeResult =
        withContext(Dispatchers.IO) {
            _isSyncing.value = true
            _syncStatusMessage.value = "Querying $DRIVE_APP_DATA_ENDPOINT..."

            try {
                val drivePayload = simulatedPayload ?: run {
                    val fetched = DriveManager.getInstance(context).fetchLatestBackup().getOrElse { err ->
                        _syncStatusMessage.value = err.message ?: "Failed to fetch Google Drive backup."
                        throw err
                    }
                    fetched ?: throw IllegalStateException("No Google Drive backup found in appDataFolder.")
                }
                _lastBackupPayload.value = drivePayload

                // 1. Gather local snapshot (filtering expired DMs and scoping queue to active owner)
                val nowMs = System.currentTimeMillis()
                val localDms = repository.dms.value
                    .mapValues { (_, msgs) ->
                        msgs.filter { it.expiresAtMillis <= 0L || it.expiresAtMillis > nowMs }
                    }
                    .filterValues { it.isNotEmpty() }
                val localMessages = localDms.values.flatten()
                val localPrefs = UserPreferencesBackup(
                    themeId = repository.theme.value.id,
                    lastUpdatedIso = UserPreferencesBackup.getCurrentIsoTimestamp()
                )

                // Retrieve unsent pending messages strictly for active canonical owner
                val offlineManager = OfflineQueueManager.getInstance(context)
                val ownerId = repository.resolveCanonicalAccountId()
                val pendingList = if (!ownerId.isNullOrBlank()) {
                    offlineManager.getPendingTasksForOwner(ownerId)
                } else {
                    emptyList()
                }
                val pendingMessages = pendingList.map {
                    ChatMessage(
                        id = it.id,
                        sender = it.senderName,
                        text = it.text,
                        status = "sent",
                        timestampMillis = it.timestamp
                    )
                }

                val localSnapshot = LocalDataSnapshot(
                    messages = localMessages,
                    chatHistory = localDms,
                    preferences = localPrefs,
                    offlineQueue = pendingMessages
                )

                // 2. Execute Conflict Resolution Engine
                val mergeResult = ConflictResolutionEngine.resolveDataConflict(
                    localData = localSnapshot,
                    driveData = drivePayload,
                    nowMillis = nowMs
                )

                // 3. Apply merged results to repository
                repository.setDMsDirect(mergeResult.mergedChatHistory)

                // 4. Apply preference if newer
                val targetTheme = AppTheme.entries.find { it.id == mergeResult.mergedPreferences.themeId }
                if (targetTheme != null && targetTheme != repository.theme.value) {
                    repository.setTheme(targetTheme)
                }

                _syncStatusMessage.value = "Restored ${mergeResult.mergedChatHistory.values.sumOf { it.size }} messages with offline queue protected."
                Log.i(TAG, "Drive Restore complete: added ${mergeResult.addedCount}, updated ${mergeResult.updatedCount}")
                mergeResult
            } finally {
                _isSyncing.value = false
            }
        }
}
