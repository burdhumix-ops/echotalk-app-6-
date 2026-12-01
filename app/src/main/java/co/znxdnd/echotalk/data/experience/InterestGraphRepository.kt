package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.data.personalization.PersonalizationManager

/**
 * Manages explicit user-chosen interest tags and computes subtle Interest Bridges
 * connecting those interests to real public Crew profiles and active spaces.
 */
class InterestGraphRepository(
    private val personalizationManager: PersonalizationManager
) {
    companion object {
        val CURATED_TOPICS = listOf(
            "Music",
            "Gaming",
            "Languages",
            "Tech",
            "Design",
            "Cinema",
            "Travel",
            "Books",
            "Art",
            "Coffee"
        )
    }

    fun getSelectedInterests(): List<String> {
        val config = personalizationManager.config.value
        return if (config.personalizationEnabled) config.selectedInterests else emptyList()
    }

    fun toggleInterest(topic: String): List<String> {
        val current = personalizationManager.config.value.selectedInterests.toMutableList()
        val existingIdx = current.indexOfFirst { it.equals(topic, ignoreCase = true) }
        if (existingIdx >= 0) {
            current.removeAt(existingIdx)
        } else if (current.size < 8) {
            current.add(topic.trim())
        }
        personalizationManager.setSelectedInterests(current)
        return current
    }

    fun buildInterestBridges(
        config: PersonalizationConfig,
        users: List<User>,
        rooms: List<ChatRoom>,
        currentUserId: String
    ): List<InterestBridge> {
        if (!config.personalizationEnabled || config.selectedInterests.isEmpty()) return emptyList()
        return config.selectedInterests.mapNotNull { interest ->
            val needle = interest.trim().lowercase()
            if (needle.length < 2) return@mapNotNull null
            val userMatches = users.count { user ->
                user.id != currentUserId &&
                    (user.bio.contains(needle, ignoreCase = true) ||
                        user.audioPreviewTitle.contains(needle, ignoreCase = true) ||
                        user.role.contains(needle, ignoreCase = true))
            }
            val roomMatches = rooms.count { room ->
                room.name.contains(needle, ignoreCase = true) ||
                    room.subtitle.contains(needle, ignoreCase = true) ||
                    room.description.contains(needle, ignoreCase = true) ||
                    room.badge.contains(needle, ignoreCase = true)
            }
            InterestBridge(
                interest = interest.trim(),
                matchingUserCount = userMatches,
                matchingRoomCount = roomMatches
            )
        }
    }
}
