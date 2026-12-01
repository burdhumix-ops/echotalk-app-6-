package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User

/**
 * Matches normalized public interests against Crew bios/roles and public room topics.
 * Never inspects private DM content.
 */
object InterestCompatibilityEngine {

    fun findSharedInterests(
        selectedInterests: List<String>,
        user: User
    ): List<String> {
        if (selectedInterests.isEmpty()) return emptyList()
        val haystack = buildString {
            append(user.bio)
            append(' ')
            append(user.audioPreviewTitle)
            append(' ')
            append(user.role)
        }.lowercase()
        if (haystack.isBlank()) return emptyList()
        return selectedInterests
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 2 && haystack.contains(it.lowercase()) }
            .distinctBy { it.lowercase() }
            .toList()
    }

    fun findMatchingRoomTopics(
        selectedInterests: List<String>,
        room: ChatRoom
    ): List<String> {
        if (selectedInterests.isEmpty()) return emptyList()
        val haystack = "${room.name} ${room.subtitle} ${room.description} ${room.badge}".lowercase()
        return selectedInterests
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 2 && haystack.contains(it.lowercase()) }
            .distinctBy { it.lowercase() }
            .toList()
    }
}
