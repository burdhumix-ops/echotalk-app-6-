package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.ChatMessage
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig
import co.znxdnd.echotalk.utils.SmartReplyRanker

data class ConversationExperienceState(
    val restoredDraft: String = "",
    val sharedInterestLabel: String? = null,
    val optionalStarters: List<String> = emptyList(),
    val quickReplies: List<String> = emptyList(),
    val failedMessages: List<ChatMessage> = emptyList()
)

/**
 * Supplies privacy-safe conversation context (optional starters on empty threads,
 * smart reply chips, failed-message list, and shared public interests).
 * Never stores or profiles private message contents.
 */
class ConversationContextRepository {

    fun buildDmExperienceState(
        partner: User,
        thread: List<ChatMessage>,
        currentUserName: String,
        config: PersonalizationConfig,
        restoredDraft: String
    ): ConversationExperienceState {
        val shared = if (config.personalizationEnabled) {
            InterestCompatibilityEngine.findSharedInterests(config.selectedInterests, partner)
        } else {
            emptyList()
        }
        val sharedLabel = shared.firstOrNull()?.let { "Shared interest: $it" }
        val starters = if (thread.isEmpty()) {
            SmartReplyRanker.suggestConversationStarters(partner, shared)
        } else {
            emptyList()
        }
        val replies = if (thread.isNotEmpty()) {
            SmartReplyRanker.suggestReplies(thread, currentUserName, partner)
        } else {
            emptyList()
        }
        val failed = thread.filter { it.status == "failed" }
        return ConversationExperienceState(
            restoredDraft = restoredDraft,
            sharedInterestLabel = sharedLabel,
            optionalStarters = starters,
            quickReplies = replies,
            failedMessages = failed
        )
    }
}
