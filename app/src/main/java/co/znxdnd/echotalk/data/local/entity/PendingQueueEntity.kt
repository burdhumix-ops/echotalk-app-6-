package co.znxdnd.echotalk.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Room Entity representing a pending task or chat message queued while offline,
 * isolated per owning account and protected by atomic claim tokens and idempotency keys.
 */
@Entity(
    tableName = "pending_queue",
    indices = [
        Index(value = ["ownerAccountId", "status", "nextRetryAtMs"]),
        Index(value = ["claimToken"])
    ]
)
data class PendingQueueEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val ownerAccountId: String = "",
    val idempotencyKey: String = id,
    val taskType: String = "MESSAGE", // MESSAGE, ROOM_MESSAGE, PROFILE_UPSERT, PREFERENCES_SYNC
    val recipientId: String,
    val senderName: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isViewOnce: Boolean = false,
    val isDoodle: Boolean = false,
    val mediaUrl: String? = null,
    val isAudio: Boolean = false,
    val audioDuration: String? = null,
    val payloadJson: String = "",
    val retryCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val lastError: String? = null,
    val claimToken: String? = null,
    val claimedAtMs: Long = 0L,
    val status: String = STATUS_PENDING // PENDING, PROCESSING, FAILED, DELIVERED, PERMANENTLY_REJECTED
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_PROCESSING = "PROCESSING"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_DELIVERED = "DELIVERED"
        const val STATUS_PERMANENTLY_REJECTED = "PERMANENTLY_REJECTED"
    }
}
