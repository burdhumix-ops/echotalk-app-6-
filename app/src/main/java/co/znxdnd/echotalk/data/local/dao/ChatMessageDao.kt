package co.znxdnd.echotalk.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import co.znxdnd.echotalk.data.local.entity.LocalChatMessageEntity
import kotlinx.coroutines.flow.Flow

/**
 * ChatMessageDao: Data Access Object for local chat message caching,
 * providing reactive Flow queries and offline-first message persistence.
 */
@Dao
interface ChatMessageDao {

    @Query(
        "SELECT * FROM chat_messages " +
            "WHERE ownerAccountId = :ownerAccountId AND conversationId = :conversationId " +
            "AND (expiresAtMillis <= 0 OR expiresAtMillis > :nowMs) " +
            "ORDER BY timestampMillis ASC"
    )
    fun getMessagesForConversationFlow(
        ownerAccountId: String,
        conversationId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Flow<List<LocalChatMessageEntity>>

    @Query(
        "SELECT * FROM chat_messages " +
            "WHERE ownerAccountId = :ownerAccountId AND conversationId = :conversationId " +
            "AND (expiresAtMillis <= 0 OR expiresAtMillis > :nowMs) " +
            "ORDER BY timestampMillis ASC"
    )
    suspend fun getMessagesForConversation(
        ownerAccountId: String,
        conversationId: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<LocalChatMessageEntity>

    @Query(
        "SELECT * FROM chat_messages " +
            "WHERE ownerAccountId = :ownerAccountId " +
            "AND (expiresAtMillis <= 0 OR expiresAtMillis > :nowMs) " +
            "ORDER BY timestampMillis ASC"
    )
    fun getAllMessagesForOwnerFlow(
        ownerAccountId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Flow<List<LocalChatMessageEntity>>

    @Query(
        "SELECT * FROM chat_messages " +
            "WHERE ownerAccountId = :ownerAccountId " +
            "AND (expiresAtMillis <= 0 OR expiresAtMillis > :nowMs) " +
            "ORDER BY timestampMillis ASC"
    )
    suspend fun getAllMessagesForOwner(
        ownerAccountId: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<LocalChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE id = :id AND ownerAccountId = :ownerAccountId LIMIT 1")
    suspend fun getMessageByIdForOwner(id: String, ownerAccountId: String): LocalChatMessageEntity?

    @Query(
        "SELECT COUNT(*) FROM chat_messages " +
            "WHERE ownerAccountId = :ownerAccountId AND conversationId = :conversationId " +
            "AND (expiresAtMillis <= 0 OR expiresAtMillis > :nowMs)"
    )
    suspend fun getMessageCountForOwner(
        ownerAccountId: String,
        conversationId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: LocalChatMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<LocalChatMessageEntity>)

    @Query("UPDATE chat_messages SET status = :status WHERE id = :messageId AND ownerAccountId = :ownerAccountId")
    suspend fun updateMessageStatusForOwner(messageId: String, ownerAccountId: String, status: String)

    @Query("UPDATE chat_messages SET viewed = 1 WHERE id = :messageId AND ownerAccountId = :ownerAccountId")
    suspend fun markViewOnceBurnedForOwner(messageId: String, ownerAccountId: String)

    @Query("DELETE FROM chat_messages WHERE id = :messageId AND ownerAccountId = :ownerAccountId")
    suspend fun deleteMessageByIdForOwner(messageId: String, ownerAccountId: String)

    @Query("DELETE FROM chat_messages WHERE ownerAccountId = :ownerAccountId AND conversationId = :conversationId")
    suspend fun deleteConversationForOwner(ownerAccountId: String, conversationId: String)

    @Query("DELETE FROM chat_messages WHERE ownerAccountId = :ownerAccountId")
    suspend fun clearAllMessagesForOwner(ownerAccountId: String)

    @Query("DELETE FROM chat_messages WHERE expiresAtMillis > 0 AND expiresAtMillis <= :nowMs")
    suspend fun pruneExpiredMessages(nowMs: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM chat_messages WHERE ownerAccountId = :ownerAccountId AND expiresAtMillis > 0 AND expiresAtMillis <= :nowMs")
    suspend fun pruneExpiredMessagesForOwner(
        ownerAccountId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int

    @Query("SELECT COUNT(*) FROM chat_messages")
    suspend fun countAllRaw(): Int

    @Query("SELECT COUNT(*) FROM chat_messages WHERE ownerAccountId = :ownerAccountId")
    suspend fun countAllForOwnerRaw(ownerAccountId: String): Int
}
