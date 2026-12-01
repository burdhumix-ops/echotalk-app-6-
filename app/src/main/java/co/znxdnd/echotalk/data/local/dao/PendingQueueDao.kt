package co.znxdnd.echotalk.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import co.znxdnd.echotalk.data.local.entity.PendingQueueEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for Room offline queue management with account isolation
 * and transactional atomic claiming.
 */
@Dao
interface PendingQueueDao {

    @Query(
        "SELECT * FROM pending_queue " +
            "WHERE ownerAccountId = :ownerAccountId " +
            "AND status NOT IN ('DELIVERED', 'PERMANENTLY_REJECTED') " +
            "ORDER BY timestamp ASC"
    )
    fun getPendingForOwnerFlow(ownerAccountId: String): Flow<List<PendingQueueEntity>>

    @Query(
        "SELECT * FROM pending_queue " +
            "WHERE ownerAccountId = :ownerAccountId " +
            "AND status NOT IN ('DELIVERED', 'PERMANENTLY_REJECTED') " +
            "ORDER BY timestamp ASC"
    )
    suspend fun getPendingForOwnerList(ownerAccountId: String): List<PendingQueueEntity>

    @Query("SELECT * FROM pending_queue WHERE ownerAccountId = :ownerAccountId ORDER BY timestamp ASC")
    suspend fun getAllForOwnerList(ownerAccountId: String): List<PendingQueueEntity>

    @Query("SELECT COUNT(*) FROM pending_queue WHERE ownerAccountId = :ownerAccountId AND status IN ('PENDING', 'FAILED', 'PROCESSING')")
    fun getPendingCountForOwnerFlow(ownerAccountId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_queue WHERE ownerAccountId = :ownerAccountId AND status IN ('PENDING', 'FAILED') AND retryCount < :maxRetries")
    suspend fun countRetryableForOwner(ownerAccountId: String, maxRetries: Int = 8): Int

    @Query("SELECT * FROM pending_queue WHERE id = :id AND ownerAccountId = :ownerAccountId LIMIT 1")
    suspend fun getByIdForOwner(id: String, ownerAccountId: String): PendingQueueEntity?

    @Query("SELECT * FROM pending_queue WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingQueueEntity?

    @Query("SELECT * FROM pending_queue WHERE claimToken = :claimToken ORDER BY timestamp ASC")
    suspend fun getByClaimToken(claimToken: String): List<PendingQueueEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(task: PendingQueueEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: PendingQueueEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<PendingQueueEntity>)

    @Update
    suspend fun update(task: PendingQueueEntity)

    @Query(
        "UPDATE pending_queue SET status = 'PENDING', claimToken = NULL, claimedAtMs = 0 " +
            "WHERE ownerAccountId = :ownerAccountId AND status = 'PROCESSING' AND claimedAtMs <= :staleBeforeMs"
    )
    suspend fun releaseStaleClaimsForOwner(ownerAccountId: String, staleBeforeMs: Long): Int

    @Query(
        "UPDATE pending_queue SET status = 'PENDING', claimToken = NULL, claimedAtMs = 0 " +
            "WHERE status = 'PROCESSING' AND claimedAtMs <= :staleBeforeMs"
    )
    suspend fun recoverStuckProcessingTasks(staleBeforeMs: Long = Long.MAX_VALUE): Int

    @Query(
        "UPDATE pending_queue SET status = 'PROCESSING', claimToken = :claimToken, claimedAtMs = :nowMs " +
            "WHERE id IN (" +
            "  SELECT id FROM pending_queue " +
            "  WHERE ownerAccountId = :ownerAccountId " +
            "  AND ownerAccountId != '' " +
            "  AND ownerAccountId != '__legacy_unassigned__' " +
            "  AND status IN ('PENDING', 'FAILED') " +
            "  AND retryCount < :maxRetries " +
            "  AND nextRetryAtMs <= :nowMs " +
            "  ORDER BY timestamp ASC LIMIT :limit" +
            ")"
    )
    suspend fun assignClaimBatch(
        ownerAccountId: String,
        claimToken: String,
        nowMs: Long,
        maxRetries: Int,
        limit: Int
    ): Int

    @Transaction
    suspend fun claimNextBatch(
        ownerAccountId: String,
        claimToken: String,
        nowMs: Long,
        staleBeforeMs: Long,
        maxRetries: Int,
        limit: Int
    ): List<PendingQueueEntity> {
        releaseStaleClaimsForOwner(ownerAccountId, staleBeforeMs)
        assignClaimBatch(
            ownerAccountId = ownerAccountId,
            claimToken = claimToken,
            nowMs = nowMs,
            maxRetries = maxRetries,
            limit = limit
        )
        return getByClaimToken(claimToken)
    }

    @Transaction
    suspend fun upsertNonProcessingTask(task: PendingQueueEntity): Boolean {
        val existing = getById(task.id)
        if (existing != null && existing.status == PendingQueueEntity.STATUS_PROCESSING) {
            return false
        }
        if (existing != null && existing.ownerAccountId.isNotBlank() && existing.ownerAccountId != task.ownerAccountId) {
            return false
        }
        insert(task)
        return true
    }

    @Query(
        "UPDATE pending_queue SET status = 'DELIVERED', claimToken = NULL, claimedAtMs = 0, lastError = NULL " +
            "WHERE id = :id AND ownerAccountId = :ownerAccountId AND claimToken = :claimToken"
    )
    suspend fun markDeliveredIfClaimed(id: String, ownerAccountId: String, claimToken: String): Int

    @Query(
        "DELETE FROM pending_queue WHERE id = :id AND ownerAccountId = :ownerAccountId AND status = 'DELIVERED'"
    )
    suspend fun deleteDeliveredById(id: String, ownerAccountId: String): Int

    @Transaction
    suspend fun confirmAcceptedAndDelete(id: String, ownerAccountId: String, claimToken: String): Boolean {
        val marked = markDeliveredIfClaimed(id, ownerAccountId, claimToken)
        if (marked <= 0) return false
        return deleteDeliveredById(id, ownerAccountId) > 0
    }

    @Query(
        "UPDATE pending_queue SET " +
            "status = :nextStatus, " +
            "retryCount = :nextRetryCount, " +
            "nextRetryAtMs = :nextRetryAtMs, " +
            "lastError = :lastError, " +
            "claimToken = NULL, " +
            "claimedAtMs = 0 " +
            "WHERE id = :id AND ownerAccountId = :ownerAccountId AND claimToken = :claimToken"
    )
    suspend fun finishAttemptWithFailureIfClaimed(
        id: String,
        ownerAccountId: String,
        claimToken: String,
        nextStatus: String,
        nextRetryCount: Int,
        nextRetryAtMs: Long,
        lastError: String?
    ): Int

    @Query(
        "UPDATE pending_queue SET " +
            "status = 'PENDING', " +
            "nextRetryAtMs = :nextRetryAtMs, " +
            "lastError = :lastError, " +
            "claimToken = NULL, " +
            "claimedAtMs = 0 " +
            "WHERE id = :id AND ownerAccountId = :ownerAccountId AND claimToken = :claimToken"
    )
    suspend fun revertClaimToPending(
        id: String,
        ownerAccountId: String,
        claimToken: String,
        nextRetryAtMs: Long = 0L,
        lastError: String? = null
    ): Int

    @Query("UPDATE pending_queue SET nextRetryAtMs = 0 WHERE ownerAccountId = :ownerAccountId AND status IN ('PENDING', 'FAILED')")
    suspend fun clearRetryDelaysForOwner(ownerAccountId: String)

    @Query("DELETE FROM pending_queue WHERE id = :id AND ownerAccountId = :ownerAccountId")
    suspend fun deleteByIdForOwner(id: String, ownerAccountId: String)

    @Query("DELETE FROM pending_queue WHERE ownerAccountId = :ownerAccountId")
    suspend fun clearAllForOwner(ownerAccountId: String)

    @Query("DELETE FROM pending_queue")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM pending_queue")
    suspend fun countAllRaw(): Int
}
