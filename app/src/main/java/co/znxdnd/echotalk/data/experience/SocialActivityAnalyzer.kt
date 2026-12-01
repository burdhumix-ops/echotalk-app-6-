package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom

/**
 * Derives real, non-fabricated activity state and catch-up chapter hints from public room state.
 */
object SocialActivityAnalyzer {

    fun classifyRoomActivity(room: ChatRoom): RoomActivityState {
        if (room.locked || !room.isOpen) return RoomActivityState.QUIET
        val activityMagnitude = room.memberCount + (room.speakers.size * 2) + (room.messages.size / 4)
        return when {
            activityMagnitude >= 16 || room.speakers.size >= 2 -> RoomActivityState.LIVELY
            activityMagnitude >= 5 || room.messages.isNotEmpty() -> RoomActivityState.ACTIVE
            else -> RoomActivityState.QUIET
        }
    }

    fun buildChapterHint(room: ChatRoom): String {
        if (room.locked || !room.isOpen) return "Invite or passkey required"
        return when {
            room.type == "voice" && room.speakers.isNotEmpty() ->
                "${room.speakers.size} speaking • ${room.memberCount} listening"
            room.type == "voice" ->
                "${room.memberCount} in audio lounge"
            room.messages.isNotEmpty() ->
                "${room.messages.size} recent messages • ${room.memberCount} members"
            else ->
                "${room.memberCount} members"
        }
    }
}
