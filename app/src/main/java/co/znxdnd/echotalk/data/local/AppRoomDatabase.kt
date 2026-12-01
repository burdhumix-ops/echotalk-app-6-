package co.znxdnd.echotalk.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import co.znxdnd.echotalk.data.local.dao.ChatMessageDao
import co.znxdnd.echotalk.data.local.dao.PendingQueueDao
import co.znxdnd.echotalk.data.local.entity.LocalChatMessageEntity
import co.znxdnd.echotalk.data.local.entity.PendingQueueEntity

/**
 * AppRoomDatabase manages the SQLite database via Room for on-device persistence
 * of pending offline actions and local chat message caching, with non-destructive
 * versioned migrations preserving existing records safely.
 */
@Database(
    entities = [
        PendingQueueEntity::class,
        LocalChatMessageEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppRoomDatabase : RoomDatabase() {

    abstract fun pendingQueueDao(): PendingQueueDao
    abstract fun chatMessageDao(): ChatMessageDao

    companion object {
        const val LEGACY_UNASSIGNED_OWNER = "__legacy_unassigned__"

        @Volatile
        private var INSTANCE: AppRoomDatabase? = null

        private fun existingColumns(db: SupportSQLiteDatabase, table: String): Set<String> {
            val cols = HashSet<String>()
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0) {
                        cols.add(cursor.getString(nameIndex))
                    }
                }
            }
            return cols
        }

        private fun addColumnIfMissing(
            db: SupportSQLiteDatabase,
            table: String,
            existing: Set<String>,
            columnName: String,
            definition: String
        ) {
            if (!existing.contains(columnName)) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `$columnName` $definition")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chat_messages` (
                        `id` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `sender` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `timestamp` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL DEFAULT 0,
                        `status` TEXT NOT NULL DEFAULT 'seen',
                        `isViewOnce` INTEGER NOT NULL DEFAULT 0,
                        `viewed` INTEGER NOT NULL DEFAULT 0,
                        `isDoodle` INTEGER NOT NULL DEFAULT 0,
                        `mediaUrl` TEXT,
                        `isAudio` INTEGER NOT NULL DEFAULT 0,
                        `audioDuration` TEXT,
                        `audioWaveformCsv` TEXT NOT NULL DEFAULT '',
                        `isChallenge` INTEGER NOT NULL DEFAULT 0,
                        `challengeGameId` TEXT,
                        `challengeGameTitle` TEXT,
                        `challengeChallenger` TEXT,
                        `challengeOpponent` TEXT,
                        `challengeStatus` TEXT,
                        `challengeId` TEXT,
                        `challengeCode` TEXT,
                        `challengeTimeControl` TEXT,
                        `challengePreferredColor` TEXT,
                        `challengeExpiresAtMs` INTEGER NOT NULL DEFAULT 0,
                        `challengeKind` TEXT,
                        `reactionsRaw` TEXT NOT NULL DEFAULT '',
                        `isSticker` INTEGER NOT NULL DEFAULT 0,
                        `isGif` INTEGER NOT NULL DEFAULT 0,
                        `stickerPackId` TEXT,
                        `isForwarded` INTEGER NOT NULL DEFAULT 0,
                        `forwardedFrom` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_queue` (
                        `id` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL DEFAULT 'MESSAGE',
                        `recipientId` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL DEFAULT 0,
                        `isViewOnce` INTEGER NOT NULL DEFAULT 0,
                        `isDoodle` INTEGER NOT NULL DEFAULT 0,
                        `mediaUrl` TEXT,
                        `isAudio` INTEGER NOT NULL DEFAULT 0,
                        `audioDuration` TEXT,
                        `payloadJson` TEXT NOT NULL DEFAULT '',
                        `retryCount` INTEGER NOT NULL DEFAULT 0,
                        `status` TEXT NOT NULL DEFAULT 'PENDING',
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                val chatCols = existingColumns(db, "chat_messages")
                addColumnIfMissing(db, "chat_messages", chatCols, "conversationId", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "sender", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "text", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "timestamp", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "timestampMillis", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "status", "TEXT NOT NULL DEFAULT 'seen'")
                addColumnIfMissing(db, "chat_messages", chatCols, "isViewOnce", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "viewed", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "isDoodle", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "mediaUrl", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "isAudio", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "audioDuration", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "audioWaveformCsv", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "isChallenge", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeGameId", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeGameTitle", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeChallenger", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeOpponent", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeStatus", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeId", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeCode", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeTimeControl", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengePreferredColor", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeExpiresAtMs", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "challengeKind", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "reactionsRaw", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "chat_messages", chatCols, "isSticker", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "isGif", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "stickerPackId", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "isForwarded", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "forwardedFrom", "TEXT")

                val queueCols = existingColumns(db, "pending_queue")
                addColumnIfMissing(db, "pending_queue", queueCols, "taskType", "TEXT NOT NULL DEFAULT 'MESSAGE'")
                addColumnIfMissing(db, "pending_queue", queueCols, "recipientId", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "pending_queue", queueCols, "senderName", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "pending_queue", queueCols, "text", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "pending_queue", queueCols, "timestamp", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "isViewOnce", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "isDoodle", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "mediaUrl", "TEXT")
                addColumnIfMissing(db, "pending_queue", queueCols, "isAudio", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "audioDuration", "TEXT")
                addColumnIfMissing(db, "pending_queue", queueCols, "payloadJson", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "pending_queue", queueCols, "retryCount", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "status", "TEXT NOT NULL DEFAULT 'PENDING'")

                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_conversationId` ON `chat_messages` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_messages_timestampMillis` ON `chat_messages` (`timestampMillis`)")
            }
        }

        val MIGRATION_1_5 = object : Migration(1, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5.migrate(db)
            }
        }

        val MIGRATION_2_5 = object : Migration(2, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5.migrate(db)
            }
        }

        val MIGRATION_3_5 = object : Migration(3, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5.migrate(db)
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val chatCols = existingColumns(db, "chat_messages")
                addColumnIfMissing(
                    db,
                    "chat_messages",
                    chatCols,
                    "ownerAccountId",
                    "TEXT NOT NULL DEFAULT '$LEGACY_UNASSIGNED_OWNER'"
                )
                addColumnIfMissing(db, "chat_messages", chatCols, "expiresAtMillis", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "chat_messages", chatCols, "replyToId", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "replyToSender", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "replyToText", "TEXT")
                addColumnIfMissing(db, "chat_messages", chatCols, "userReactionsRaw", "TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE `chat_messages` SET `ownerAccountId` = '$LEGACY_UNASSIGNED_OWNER' " +
                        "WHERE `ownerAccountId` = '' OR `ownerAccountId` IS NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_conversationId` " +
                        "ON `chat_messages` (`conversationId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_timestampMillis` " +
                        "ON `chat_messages` (`timestampMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_ownerAccountId_conversationId_timestampMillis` " +
                        "ON `chat_messages` (`ownerAccountId`, `conversationId`, `timestampMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chat_messages_ownerAccountId_expiresAtMillis` " +
                        "ON `chat_messages` (`ownerAccountId`, `expiresAtMillis`)"
                )

                val queueCols = existingColumns(db, "pending_queue")
                addColumnIfMissing(
                    db,
                    "pending_queue",
                    queueCols,
                    "ownerAccountId",
                    "TEXT NOT NULL DEFAULT '$LEGACY_UNASSIGNED_OWNER'"
                )
                addColumnIfMissing(db, "pending_queue", queueCols, "idempotencyKey", "TEXT NOT NULL DEFAULT ''")
                addColumnIfMissing(db, "pending_queue", queueCols, "nextRetryAtMs", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "pending_queue", queueCols, "lastError", "TEXT")
                addColumnIfMissing(db, "pending_queue", queueCols, "claimToken", "TEXT")
                addColumnIfMissing(db, "pending_queue", queueCols, "claimedAtMs", "INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `pending_queue` SET `ownerAccountId` = '$LEGACY_UNASSIGNED_OWNER' " +
                        "WHERE `ownerAccountId` = '' OR `ownerAccountId` IS NULL"
                )
                db.execSQL(
                    "UPDATE `pending_queue` SET `idempotencyKey` = `id` " +
                        "WHERE `idempotencyKey` = '' OR `idempotencyKey` IS NULL"
                )
                // Any row interrupted mid-PROCESSING prior to upgrade returns cleanly to PENDING
                db.execSQL(
                    "UPDATE `pending_queue` SET `status` = 'PENDING', `claimToken` = NULL, `claimedAtMs` = 0 " +
                        "WHERE `status` = 'PROCESSING'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_queue_ownerAccountId_status_nextRetryAtMs` " +
                        "ON `pending_queue` (`ownerAccountId`, `status`, `nextRetryAtMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_queue_claimToken` " +
                        "ON `pending_queue` (`claimToken`)"
                )
            }
        }

        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_5,
            MIGRATION_2_5,
            MIGRATION_3_5,
            MIGRATION_4_5,
            MIGRATION_5_6
        )

        fun getInstance(context: Context): AppRoomDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppRoomDatabase::class.java,
                    "echotalk_room.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                INSTANCE = instance
                instance
            }
        }

        fun createInMemory(context: Context): AppRoomDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AppRoomDatabase::class.java
            )
                .allowMainThreadQueries()
                .build()
        }
    }
}
