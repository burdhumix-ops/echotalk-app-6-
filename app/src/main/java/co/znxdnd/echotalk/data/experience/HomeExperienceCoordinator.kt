package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Coordinates surface-specific entry highlights and suggestion dismissals cleanly.
 */
class HomeExperienceCoordinator(
    private val homeRecommendationRepository: HomeRecommendationRepository,
    private val feedbackManager: ExperienceFeedbackManager
) {

    fun getHomeHighlights(
        users: List<User>,
        rooms: List<ChatRoom>,
        currentUser: User,
        settings: EchoSettings,
        config: PersonalizationConfig,
        cooldownUntilMap: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis()
    ): HomeExperienceSnapshot {
        return homeRecommendationRepository.buildSnapshot(
            users = users,
            rooms = rooms,
            currentUser = currentUser,
            settings = settings,
            config = config,
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis
        )
    }

    fun dismissPersonSuggestion(userId: String) {
        feedbackManager.onSuggestionDismissed("user:$userId")
    }

    fun dismissRoomSuggestion(roomId: String) {
        feedbackManager.onSuggestionDismissed("room:$roomId")
    }
}
