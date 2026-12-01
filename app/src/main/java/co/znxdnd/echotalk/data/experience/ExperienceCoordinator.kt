package co.znxdnd.echotalk.data.experience

import android.content.Context
import co.znxdnd.echotalk.data.personalization.PersonalizationManager

/**
 * Unified entry point for EchoTalks' quiet background experience and personalization subsystems.
 */
class ExperienceCoordinator private constructor(context: Context) {

    companion object {
        @Volatile
        private var instance: ExperienceCoordinator? = null

        fun getInstance(context: Context): ExperienceCoordinator {
            return instance ?: synchronized(this) {
                instance ?: ExperienceCoordinator(context.applicationContext).also { instance = it }
            }
        }
    }

    val personalizationManager: PersonalizationManager = PersonalizationManager.getInstance(context)
    val personalizationRepository: PersonalizationRepository = PersonalizationRepository.getInstance(context)
    val feedbackManager: ExperienceFeedbackManager = ExperienceFeedbackManager(
        personalizationManager = personalizationManager,
        personalizationRepository = personalizationRepository
    )
    val interestGraphRepository: InterestGraphRepository = InterestGraphRepository(personalizationManager)
    val roomRecommendationRepository: RoomRecommendationRepository = RoomRecommendationRepository()
    val homeRecommendationRepository: HomeRecommendationRepository = HomeRecommendationRepository(
        interestGraphRepository = interestGraphRepository,
        roomRecommendationRepository = roomRecommendationRepository
    )
    val homeCoordinator: HomeExperienceCoordinator = HomeExperienceCoordinator(
        homeRecommendationRepository = homeRecommendationRepository,
        feedbackManager = feedbackManager
    )
    val draftRecoveryManager: DraftRecoveryManager = DraftRecoveryManager(personalizationManager)
    val conversationContextRepository: ConversationContextRepository = ConversationContextRepository()
    val conversationManager: ConversationExperienceManager = ConversationExperienceManager(
        draftRecoveryManager = draftRecoveryManager,
        contextRepository = conversationContextRepository
    )
    val savedExperiencesRepository: SavedExperiencesRepository = SavedExperiencesRepository.getInstance(context)
    val personalMomentsManager: PersonalMomentsManager = PersonalMomentsManager(savedExperiencesRepository)
    val activityRepository: ActivityRepository = ActivityRepository()
    val activityDiscoveryManager: ActivityDiscoveryManager = ActivityDiscoveryManager(activityRepository)
}
