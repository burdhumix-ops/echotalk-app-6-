package co.znxdnd.echotalk.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.GameChallengeData

/**
 * LocalChatMessageEntity: Room database entity defining the schema for local
 * chat message caching, ensuring incoming messages are persisted locally to
 * support an offline-first DM experience.
 */
@Entity(
    tableName = "chat_messages",
    indices = [
        Index(value = ["conversationId"]),
        Index(value = ["timestampMillis"]),
        Index(value = ["ownerAccountId", "conversationId", "timestampMillis"]),
        Index(value = ["ownerAccountId", "expiresAtMillis"])
    ]
)
data class LocalChatMessageEntity(
    @PrimaryKey
    val id: String,
    val ownerAccountId: String = "",
    val conversationId: String, // Recipient ID or conversation thread key
    val sender: String,
    val text: String,
    val timestamp: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val expiresAtMillis: Long = 0L,
    val status: String = "seen", // sent, delivered, seen
    val isViewOnce: Boolean = false,
    val viewed: Boolean = false,
    val isDoodle: Boolean = false,
    val mediaUrl: String? = null,
    val isAudio: Boolean = false,
    val audioDuration: String? = null,
    val audioWaveformCsv: String = "",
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
    val reactionsRaw: String = "", // format "emoji:count;emoji:count"
    val isSticker: Boolean = false,
    val isGif: Boolean = false,
    val stickerPackId: String? = null,
    val isForwarded: Boolean = false,
    val forwardedFrom: String? = null,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val userReactionsRaw: String = "" // format "emoji=u1,u2;emoji=u3"
) {
    /**
     * Converts Room database entity into domain ChatMessage model.
     */
    fun toChatMessage(): ChatMessage {
        val waveformList = if (audioWaveformCsv.isBlank()) {
            emptyList()
        } else {
            audioWaveformCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }
        }

        val challenge = if (isChallenge && !challengeGameId.isNullOrBlank()) {
            GameChallengeData(
                gameId = challengeGameId,
                gameTitle = challengeGameTitle ?: "",
                challenger = challengeChallenger ?: "",
                opponent = challengeOpponent ?: "",
                status = challengeStatus ?: "pending",
                challengeId = challengeId ?: "",
                challengeCode = challengeCode ?: "",
                timeControlLabel = challengeTimeControl ?: "5+0 Blitz",
                preferredColor = challengePreferredColor ?: "random",
                expiresAtMs = challengeExpiresAtMs,
                kind = challengeKind ?: "friend"
            )
        } else null

        val reactionMap = mutableMapOf<String, Int>()
        if (reactionsRaw.isNotBlank()) {
            reactionsRaw.split(";").forEach { item ->
                val parts = item.split(":")
                if (parts.size == 2) {
                    val count = parts[1].toIntOrNull() ?: 1
                    reactionMap[parts[0]] = count
                }
            }
        }

        val userReactionMap = mutableMapOf<String, List<String>>()
        if (userReactionsRaw.isNotBlank()) {
            userReactionsRaw.split(";").forEach { entry ->
                val eqIdx = entry.indexOf('=')
                if (eqIdx > 0) {
                    val emoji = entry.substring(0, eqIdx)
                    val users = entry.substring(eqIdx + 1)
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (users.isNotEmpty()) {
                        userReactionMap[emoji] = users
                    }
                }
            }
        }

        return ChatMessage(
            id = id,
            sender = sender,
            text = text,
            timestamp = timestamp,
            status = status,
            isViewOnce = isViewOnce,
            viewed = viewed,
            isDoodle = isDoodle,
            mediaUrl = mediaUrl,
            isAudio = isAudio,
            audioDuration = audioDuration,
            audioWaveform = waveformList,
            isChallenge = isChallenge,
            challengeData = challenge,
            reactions = reactionMap,
            isSticker = isSticker,
            isGif = isGif,
            stickerPackId = stickerPackId,
            isForwarded = isForwarded,
            forwardedFrom = forwardedFrom,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText,
            userReactions = userReactionMap,
            timestampMillis = timestampMillis,
            expiresAtMillis = expiresAtMillis
        )
    }

    companion object {
        /**
         * Converts domain ChatMessage into Room database entity scoped to an owning account.
         */
        fun fromChatMessage(
            conversationId: String,
            msg: ChatMessage,
            timestampMillis: Long = msg.timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            ownerAccountId: String = "",
            expiresAtMillis: Long = msg.expiresAtMillis
        ): LocalChatMessageEntity {
            val waveformCsv = msg.audioWaveform.joinToString(",")
            val reactionsStr = msg.reactions.entries.joinToString(";") { "${it.key}:${it.value}" }
            val userReactionsStr = msg.userReactions.entries.joinToString(";") { (emoji, users) ->
                "$emoji=${users.joinToString(",")}"
            }

            return LocalChatMessageEntity(
                id = msg.id,
                ownerAccountId = ownerAccountId,
                conversationId = conversationId,
                sender = msg.sender,
                text = msg.text,
                timestamp = msg.timestamp,
                timestampMillis = timestampMillis,
                expiresAtMillis = expiresAtMillis,
                status = msg.status,
                isViewOnce = msg.isViewOnce,
                viewed = msg.viewed,
                isDoodle = msg.isDoodle,
                mediaUrl = msg.mediaUrl,
                isAudio = msg.isAudio,
                audioDuration = msg.audioDuration,
                audioWaveformCsv = waveformCsv,
                isChallenge = msg.isChallenge,
                challengeGameId = msg.challengeData?.gameId,
                challengeGameTitle = msg.challengeData?.gameTitle,
                challengeChallenger = msg.challengeData?.challenger,
                challengeOpponent = msg.challengeData?.opponent,
                challengeStatus = msg.challengeData?.status,
                challengeId = msg.challengeData?.challengeId,
                challengeCode = msg.challengeData?.challengeCode,
                challengeTimeControl = msg.challengeData?.timeControlLabel,
                challengePreferredColor = msg.challengeData?.preferredColor,
                challengeExpiresAtMs = msg.challengeData?.expiresAtMs ?: 0L,
                challengeKind = msg.challengeData?.kind,
                reactionsRaw = reactionsStr,
                isSticker = msg.isSticker,
                isGif = msg.isGif,
                stickerPackId = msg.stickerPackId,
                isForwarded = msg.isForwarded,
                forwardedFrom = msg.forwardedFrom,
                replyToId = msg.replyToId,
                replyToSender = msg.replyToSender,
                replyToText = msg.replyToText,
                userReactionsRaw = userReactionsStr
            )
        }
    }
}
