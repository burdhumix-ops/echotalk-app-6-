package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Coordinates optional activity prompts across Rooms & Arcade without pressure or streaks.
 */
class ActivityDiscoveryManager(
    private val activityRepository: ActivityRepository
) {
    fun getOptionalActivities(
        rooms: List<ChatRoom>,
        config: PersonalizationConfig,
        cooldownUntilMap: Map<String, Long> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<SocialActivityPrompt> {
        val interests = if (config.personalizationEnabled) config.selectedInterests else emptyList()
        return activityRepository.buildOptionalActivities(rooms, interests)
            .filterNot { prompt ->
                ExperienceEligibilityGate.isSuggestionSuppressed(prompt.id, cooldownUntilMap, nowMillis)
            }
    }
}
