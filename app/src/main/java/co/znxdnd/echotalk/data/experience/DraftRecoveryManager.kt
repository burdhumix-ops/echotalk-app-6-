package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.personalization.PersonalizationManager

/**
 * Coordinates safe draft persistence, restoration, and cleanup across DM and Room composers.
 */
class DraftRecoveryManager(
    private val personalizationManager: PersonalizationManager
) {
    companion object {
        const val MAX_DRAFT_LENGTH = 2000
    }

    fun getDmDraft(partnerId: String): String {
        if (partnerId.isBlank()) return ""
        return personalizationManager.getDmDraft(partnerId)
    }

    fun saveDmDraft(partnerId: String, text: String) {
        if (partnerId.isBlank()) return
        personalizationManager.saveDmDraft(partnerId, text.take(MAX_DRAFT_LENGTH))
    }

    fun clearDmDraft(partnerId: String) {
        if (partnerId.isBlank()) return
        personalizationManager.saveDmDraft(partnerId, "")
    }

    fun getRoomDraft(roomId: String): String {
        if (roomId.isBlank()) return ""
        return personalizationManager.getRoomDraft(roomId)
    }

    fun saveRoomDraft(roomId: String, text: String) {
        if (roomId.isBlank()) return
        personalizationManager.saveRoomDraft(roomId, text.take(MAX_DRAFT_LENGTH))
    }

    fun clearRoomDraft(roomId: String) {
        if (roomId.isBlank()) return
        personalizationManager.saveRoomDraft(roomId, "")
    }

    /**
     * Prunes blank or whitespace-only drafts while keeping active user drafts intact.
     */
    fun pruneStaleDrafts(): Int {
        val config = personalizationManager.config.value
        var cleaned = 0
        config.dmDrafts.forEach { (id, text) ->
            if (text.isBlank()) {
                personalizationManager.saveDmDraft(id, "")
                cleaned++
            }
        }
        config.roomDrafts.forEach { (id, text) ->
            if (text.isBlank()) {
                personalizationManager.saveRoomDraft(id, "")
                cleaned++
            }
        }
        return cleaned
    }
}
