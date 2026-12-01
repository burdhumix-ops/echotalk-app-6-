package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom

/**
 * Generates low-pressure, optional social activity prompts derived strictly from
 * real public rooms and built-in Arcade games (never forced streaks or urgency).
 */
class ActivityRepository {

    fun buildOptionalActivities(
        rooms: List<ChatRoom>,
        selectedInterests: List<String>
    ): List<SocialActivityPrompt> {
        val prompts = ArrayList<SocialActivityPrompt>(4)

        val openVoiceRoom = rooms.firstOrNull { it.type == "voice" && it.isOpen && !it.locked }
        if (openVoiceRoom != null) {
            prompts.add(
                SocialActivityPrompt(
                    id = "activity-voice-${openVoiceRoom.id}",
                    title = "Drop into ${openVoiceRoom.name}",
                    subtitle = SocialActivityAnalyzer.buildChapterHint(openVoiceRoom),
                    actionType = SocialActivityAction.OPEN_ROOM,
                    targetId = openVoiceRoom.id
                )
            )
        }

        val topicRoom = if (selectedInterests.isNotEmpty()) {
            rooms.firstOrNull { room ->
                room.isOpen && !room.locked &&
                    InterestCompatibilityEngine.findMatchingRoomTopics(selectedInterests, room).isNotEmpty()
            }
        } else {
            rooms.firstOrNull { it.type == "text" && it.isOpen && !it.locked }
        }
        if (topicRoom != null && topicRoom.id != openVoiceRoom?.id) {
            prompts.add(
                SocialActivityPrompt(
                    id = "activity-room-${topicRoom.id}",
                    title = "Explore ${topicRoom.name}",
                    subtitle = topicRoom.subtitle.ifBlank { SocialActivityAnalyzer.buildChapterHint(topicRoom) },
                    actionType = SocialActivityAction.OPEN_ROOM,
                    targetId = topicRoom.id
                )
            )
        }

        prompts.add(
            SocialActivityPrompt(
                id = "activity-chess",
                title = "Play a relaxed Chess match",
                subtitle = "Turn-based strategy with optional quick invites",
                actionType = SocialActivityAction.OPEN_GAME,
                targetId = "chess"
            )
        )
        prompts.add(
            SocialActivityPrompt(
                id = "activity-mafia",
                title = "Host a Mafia party round",
                subtitle = "Social deduction for groups in the Arcade",
                actionType = SocialActivityAction.OPEN_GAME,
                targetId = "mafia"
            )
        )

        return prompts.take(3)
    }
}
