package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatMessage
import kotlinx.coroutines.flow.StateFlow

/**
 * User-controlled manager for bookmarking meaningful conversation or room highlights
 * and managing personal memories cleanly.
 */
class PersonalMomentsManager(
    private val repository: SavedExperiencesRepository
) {
    val savedMoments: StateFlow<List<SavedMoment>> = repository.moments

    fun saveMessageMoment(
        message: ChatMessage,
        sourceLabel: String,
        targetRoomId: String? = null,
        targetUserId: String? = null
    ): SavedMoment {
        val cleanSnippet = message.text.trim().ifBlank { "Shared media moment" }.take(220)
        val moment = SavedMoment(
            id = "moment-${message.id.ifBlank { System.currentTimeMillis().toString() }}",
            title = message.sender.ifBlank { sourceLabel },
            snippet = cleanSnippet,
            sourceLabel = sourceLabel,
            category = if (targetRoomId != null) "Room Moment" else "Chat Moment",
            savedAtMillis = System.currentTimeMillis(),
            targetRoomId = targetRoomId,
            targetUserId = targetUserId
        )
        repository.saveMoment(moment)
        return moment
    }

    fun saveCustomReflection(title: String, note: String): SavedMoment? {
        val cleanTitle = title.trim().ifBlank { "Personal Note" }
        val cleanNote = note.trim()
        if (cleanNote.isBlank()) return null
        val moment = SavedMoment(
            id = "note-${System.currentTimeMillis()}",
            title = cleanTitle.take(60),
            snippet = cleanNote.take(220),
            sourceLabel = "My Space",
            category = "Reflection",
            savedAtMillis = System.currentTimeMillis()
        )
        repository.saveMoment(moment)
        return moment
    }

    fun removeMoment(momentId: String) {
        repository.removeMoment(momentId)
    }

    fun clearAll() {
        repository.clearAllMoments()
    }
}
