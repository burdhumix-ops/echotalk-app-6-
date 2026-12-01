package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Central privacy, visibility, block-list, and cooldown eligibility boundary.
 */
object ExperienceEligibilityGate {

    fun canPersonalize(config: PersonalizationConfig): Boolean = config.personalizationEnabled

    fun isUserDiscoverable(
        candidate: User,
        currentUserId: String,
        settings: EchoSettings
    ): ExperienceEligibility {
        if (candidate.id == currentUserId) {
            return ExperienceEligibility(false, "self_excluded")
        }
        if (settings.blockedUsers.contains(candidate.id)) {
            return ExperienceEligibility(false, "blocked_user")
        }
        return ExperienceEligibility(true, "eligible")
    }

    fun isSelfDiscoverableToOthers(settings: EchoSettings): Boolean {
        return settings.profileVisibility && !settings.ghostMode
    }

    fun effectiveOnlineStatus(
        user: User,
        currentUserId: String,
        settings: EchoSettings
    ): Boolean {
        if (user.id == currentUserId && (!settings.onlineStatus || settings.ghostMode)) {
            return false
        }
        return user.online
    }

    fun isSuggestionSuppressed(
        itemId: String,
        cooldownUntilMap: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val until = cooldownUntilMap[itemId] ?: return false
        return until > nowMillis
    }

    fun isRoomEligibleForHighlight(
        room: ChatRoom,
        cooldownUntilMap: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis()
    ): ExperienceEligibility {
        if (isSuggestionSuppressed("room:${room.id}", cooldownUntilMap, nowMillis)) {
            return ExperienceEligibility(false, "cooldown_active")
        }
        if (room.locked || !room.isOpen) {
            return ExperienceEligibility(false, "room_restricted")
        }
        return ExperienceEligibility(true, "eligible")
    }
}
