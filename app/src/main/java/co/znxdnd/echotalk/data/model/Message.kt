package co.znxdnd.echotalk.data.model
 
import com.google.firebase.firestore.IgnoreExtraProperties

@IgnoreExtraProperties
data class GameChallengeData(
    val gameId: String = "", // chess, mafia
    val gameTitle: String = "",
    val challenger: String = "",
    val opponent: String = "",
    val status: String = "pending", // pending, accepted, declined, expired
    val challengeId: String = "",
    val challengeCode: String = "",
    val timeControlLabel: String = "5+0 Blitz",
    val preferredColor: String = "random",
    val expiresAtMs: Long = 0L,
    val kind: String = "friend"
)

@IgnoreExtraProperties
data class ChatMessage(
    val id: String = "",
    val sender: String = "",
    val text: String = "",
    val timestamp: String = "",
    val status: String = "seen", // sent, delivered, seen
    val isViewOnce: Boolean = false,
    val viewed: Boolean = false,
    val isDoodle: Boolean = false,
    val mediaUrl: String? = null,
    val isAudio: Boolean = false,
    val audioDuration: String? = null,
    val audioWaveform: List<Float> = emptyList(),
    val isChallenge: Boolean = false,
    val challengeData: GameChallengeData? = null,
    val reactions: Map<String, Int> = emptyMap(),
    val isSticker: Boolean = false,
    val isGif: Boolean = false,
    val stickerPackId: String? = null,
    val isForwarded: Boolean = false,
    val forwardedFrom: String? = null,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val userReactions: Map<String, List<String>> = emptyMap(),
    val timestampMillis: Long = 0L,
    val expiresAtMillis: Long = 0L,
    val safetyCaseId: String? = null,
    val safetyBlurred: Boolean = false,
    val safetyRemoved: Boolean = false
)
