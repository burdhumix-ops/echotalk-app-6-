package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom

/**
 * Extracts natural topic tags and metadata for public rooms without exposing any internal scoring.
 */
object RoomTopicManager {

    private val topicKeywords = listOf(
        "Languages" to listOf("english", "spanish", "language", "practice", "speak", "translate"),
        "Voice" to listOf("voice", "audio", "mic", "chill", "lounge"),
        "Music" to listOf("music", "synth", "lofi", "beat", "song"),
        "Gaming" to listOf("chess", "mafia", "game", "arcade", "match"),
        "VIP" to listOf("vip", "special", "exclusive"),
        "Community" to listOf("main", "global", "crew", "chat", "welcome")
    )

    fun extractTopics(room: ChatRoom): List<String> {
        val haystack = "${room.name} ${room.subtitle} ${room.description} ${room.badge} ${room.type}".lowercase()
        val matched = topicKeywords.mapNotNull { (topic, keywords) ->
            if (keywords.any { haystack.contains(it) }) topic else null
        }.toMutableList()
        if (matched.isEmpty()) {
            matched.add(if (room.type == "voice") "Voice" else "Community")
        }
        return matched.distinct().take(3)
    }

    fun buildMetadata(room: ChatRoom): RoomTopicMetadata {
        return RoomTopicMetadata(
            roomId = room.id,
            topics = extractTopics(room),
            activityState = SocialActivityAnalyzer.classifyRoomActivity(room),
            chapterHint = SocialActivityAnalyzer.buildChapterHint(room)
        )
    }
}
