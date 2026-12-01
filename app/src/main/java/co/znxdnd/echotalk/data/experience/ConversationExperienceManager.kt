package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Coordinates DM & Room conversation continuity: draft recovery, optional starters,
 * quick reply suggestions, and failed-message retry lists.
 */
class ConversationExperienceManager(
    private val draftRecoveryManager: DraftRecoveryManager,
    private val contextRepository: ConversationContextRepository
) {
    fun loadDmDraft(partnerId: String): String = draftRecoveryManager.getDmDraft(partnerId)

    fun loadDmExperience(
        partner: User,
        thread: List<ChatMessage>,
        currentUserName: String,
        config: PersonalizationConfig
    ): ConversationExperienceState {
        val draft = draftRecoveryManager.getDmDraft(partner.id)
        return contextRepository.buildDmExperienceState(
            partner = partner,
            thread = thread,
            currentUserName = currentUserName,
            config = config,
            restoredDraft = draft
        )
    }

    fun onDmDraftChanged(partnerId: String, text: String) {
        draftRecoveryManager.saveDmDraft(partnerId, text)
    }

    fun onDmSent(partnerId: String) {
        draftRecoveryManager.clearDmDraft(partnerId)
    }

    fun loadRoomDraft(roomId: String): String = draftRecoveryManager.getRoomDraft(roomId)

    fun onRoomDraftChanged(roomId: String, text: String) {
        draftRecoveryManager.saveRoomDraft(roomId, text)
    }

    fun onRoomSent(roomId: String) {
        draftRecoveryManager.clearRoomDraft(roomId)
    }
}
