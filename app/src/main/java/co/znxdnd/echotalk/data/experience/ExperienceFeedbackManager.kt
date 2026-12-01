package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.personalization.PersonalizationManager

/**
 * Captures subtle, non-intrusive implicit user interactions (room visits, dismissing a suggestion,
 * updating interests) while respecting PersonalizationManager opt-in controls.
 */
class ExperienceFeedbackManager(
    private val personalizationManager: PersonalizationManager,
    private val personalizationRepository: PersonalizationRepository
) {

    fun onSuggestionDismissed(suggestionKey: String) {
        personalizationRepository.dismissSuggestion(suggestionKey)
    }

    fun onRoomVisited(roomId: String) {
        if (roomId.isBlank()) return
        personalizationRepository.clearSuggestionDismissal("room:$roomId")
        personalizationManager.recordRoomVisit(roomId)
    }

    fun onConversationOpened(partnerId: String) {
        if (partnerId.isBlank()) return
        personalizationRepository.clearSuggestionDismissal("user:$partnerId")
        personalizationManager.recordConversationOpened(partnerId)
    }

    fun onInterestsUpdated(interests: List<String>) {
        personalizationManager.setSelectedInterests(interests)
    }
}
