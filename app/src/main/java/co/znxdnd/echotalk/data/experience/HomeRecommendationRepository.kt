package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.local.EchoSettings
import co.znxdnd.echotalk.data.model.ChatRoom
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

data class HomeExperienceSnapshot(
    val recentRoomToResume: ChatRoom? = null,
    val draftPartnersToResume: List<User> = emptyList(),
    val suggestedPeople: List<RecommendationCandidate<User>> = emptyList(),
    val suggestedRooms: List<RecommendationCandidate<ChatRoom>> = emptyList(),
    val interestBridges: List<InterestBridge> = emptyList()
)

/**
 * Builds cohesive "Continue" and "For You" highlights from existing rooms, Crew,
 * drafts, and opt-in interests without inventing fake social data.
 */
class HomeRecommendationRepository(
    private val interestGraphRepository: InterestGraphRepository,
    private val roomRecommendationRepository: RoomRecommendationRepository
) {

    fun buildSnapshot(
        users: List<User>,
        rooms: List<ChatRoom>,
        currentUser: User,
        settings: EchoSettings,
        config: PersonalizationConfig,
        cooldownUntilMap: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis()
    ): HomeExperienceSnapshot {
        val recentRoom = if (config.personalizationEnabled) {
            config.recentRoomIds.firstOrNull()?.let { id ->
                rooms.firstOrNull { it.id == id && !it.locked && it.isOpen }
            }
        } else {
            null
        }

        val draftPartners = if (config.personalizationEnabled) {
            config.dmDrafts.entries
                .filter { it.value.isNotBlank() }
                .mapNotNull { (partnerId, _) ->
                    users.firstOrNull {
                        it.id == partnerId &&
                            ExperienceEligibilityGate.isUserDiscoverable(it, currentUser.id, settings).allowed
                    }
                }
                .take(3)
        } else {
            emptyList()
        }

        val suggestedPeople = PeopleDiscoveryEngine.discoverCrew(
            candidates = users,
            currentUser = currentUser,
            settings = settings,
            config = config,
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis
        ).take(4)

        val suggestedRooms = roomRecommendationRepository.getRankedRooms(
            rooms = rooms.filter { ExperienceEligibilityGate.isRoomEligibleForHighlight(it, cooldownUntilMap, nowMillis).allowed },
            config = config,
            cooldownUntilMap = cooldownUntilMap,
            nowMillis = nowMillis
        ).take(3)

        val bridges = interestGraphRepository.buildInterestBridges(
            config = config,
            users = users,
            rooms = rooms,
            currentUserId = currentUser.id
        )

        return HomeExperienceSnapshot(
            recentRoomToResume = recentRoom,
            draftPartnersToResume = draftPartners,
            suggestedPeople = suggestedPeople,
            suggestedRooms = suggestedRooms,
            interestBridges = bridges
        )
    }
}
