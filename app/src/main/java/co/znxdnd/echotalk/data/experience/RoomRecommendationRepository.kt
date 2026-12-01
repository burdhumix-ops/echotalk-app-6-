package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Facade serving ordered rooms, room topic metadata, and topic-filtered spaces.
 */
class RoomRecommendationRepository {

    fun getRankedRooms(
        rooms: List<ChatRoom>,
        config: PersonalizationConfig,
        topicFilter: String? = null,
        cooldownUntilMap: Map<String, Long> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<RecommendationCandidate<ChatRoom>> {
        val topicFiltered = if (topicFilter.isNullOrBlank() || topicFilter == "All") {
            rooms
        } else {
            rooms.filter { room ->
                RoomTopicManager.extractTopics(room).any { it.equals(topicFilter, ignoreCase = true) }
            }
        }
        return RoomRelevanceEngine.rankRooms(
            rooms = topicFiltered,
            config = config,
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis
        )
    }

    fun getMetadataMap(rooms: List<ChatRoom>): Map<String, RoomTopicMetadata> {
        return rooms.associate { it.id to RoomTopicManager.buildMetadata(it) }
    }

    fun getAvailableTopics(rooms: List<ChatRoom>): List<String> {
        val discovered = rooms.flatMap { RoomTopicManager.extractTopics(it) }.distinct()
        return listOf("All") + discovered
    }
}
