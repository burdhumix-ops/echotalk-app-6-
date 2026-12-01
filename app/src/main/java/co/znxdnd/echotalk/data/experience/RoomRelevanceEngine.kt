package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.data.personalization.SmartPersonalizationEngine
import kotlin.math.min

/**
 * Ranks public rooms softly by personal visit cadence, chosen topics, and live room energy
 * while preserving every room in the list when personalization is enabled or disabled.
 */
object RoomRelevanceEngine {

    fun rankRooms(
        rooms: List<ChatRoom>,
        config: PersonalizationConfig,
        cooldownUntilMap: Map<String, Long> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<RecommendationCandidate<ChatRoom>> {
        if (rooms.isEmpty()) return emptyList()
        if (!config.personalizationEnabled) {
            return SmartPersonalizationEngine.rankRooms(rooms, config).map { room ->
                val state = SocialActivityAnalyzer.classifyRoomActivity(room)
                RecommendationCandidate(
                    item = room,
                    score = 0.0,
                    diversityKey = room.type,
                    subtleHint = state.displayLabel
                )
            }
        }

        return RecommendationEngine.rankAndDiversify(
            items = rooms,
            itemId = { "room:${it.id}" },
            diversityKey = { it.type },
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis,
            applyDiversity = false
        ) { room ->
            computeSignals(room, config)
        }
    }

    private fun computeSignals(room: ChatRoom, config: PersonalizationConfig): List<RelevanceSignal> {
        val signals = ArrayList<RelevanceSignal>(4)

        val recentIdx = config.recentRoomIds.indexOf(room.id)
        if (recentIdx >= 0) {
            signals.add(
                RelevanceSignal(
                    source = "recent_room",
                    weight = maxOf(1, 10 - recentIdx) * 8.0,
                    subtleUserHint = "Visited recently"
                )
            )
        }

        val visits = (config.roomVisitCounts[room.id] ?: 0).coerceAtLeast(0)
        if (visits > 0) {
            signals.add(
                RelevanceSignal(
                    source = "visit_frequency",
                    weight = min(visits, 20) * 2.5,
                    subtleUserHint = "Frequent space"
                )
            )
        }

        val matchedTopics = InterestCompatibilityEngine.findMatchingRoomTopics(config.selectedInterests, room)
        if (matchedTopics.isNotEmpty()) {
            signals.add(
                RelevanceSignal(
                    source = "topic_interest",
                    weight = min(matchedTopics.size, 2) * 14.0,
                    subtleUserHint = "Matches ${matchedTopics.first()}"
                )
            )
        }

        if (room.isOpen && !room.locked) {
            val activity = SocialActivityAnalyzer.classifyRoomActivity(room)
            val activityWeight = when (activity) {
                RoomActivityState.LIVELY -> 9.0
                RoomActivityState.ACTIVE -> 5.0
                RoomActivityState.QUIET -> 1.0
            }
            signals.add(
                RelevanceSignal(
                    source = "room_activity",
                    weight = activityWeight,
                    subtleUserHint = activity.displayLabel
                )
            )
        }

        return signals
    }
}
