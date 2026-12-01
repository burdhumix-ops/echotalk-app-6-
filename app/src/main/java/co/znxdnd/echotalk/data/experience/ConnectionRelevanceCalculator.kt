package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.data.personalization.PersonalizationConfig

/**
 * Computes privacy-safe Crew relevance signals from explicit user interests,
 * existing connection state, shared region/country, and recent conversations.
 * Never uses likesCount, photo attributes, or private DM message contents.
 */
object ConnectionRelevanceCalculator {

    fun computeSignals(
        candidate: User,
        currentUser: User,
        config: PersonalizationConfig
    ): List<RelevanceSignal> {
        if (!config.personalizationEnabled) return emptyList()

        val signals = ArrayList<RelevanceSignal>(4)

        val recentIndex = config.recentConversationIds.indexOf(candidate.id)
        if (recentIndex >= 0) {
            signals.add(
                RelevanceSignal(
                    source = "recent_chat",
                    weight = maxOf(1, 10 - recentIndex) * 3.0,
                    subtleUserHint = "Recent chat"
                )
            )
        }

        if (candidate.isFriend || candidate.friendStatus == "accepted") {
            signals.add(
                RelevanceSignal(
                    source = "connection",
                    weight = 10.0,
                    subtleUserHint = "Connected"
                )
            )
        }

        if (currentUser.country.isNotBlank() &&
            candidate.country.equals(currentUser.country, ignoreCase = true)
        ) {
            signals.add(
                RelevanceSignal(
                    source = "region",
                    weight = 8.0,
                    subtleUserHint = "Same region"
                )
            )
        }

        val sharedInterests = InterestCompatibilityEngine.findSharedInterests(
            selectedInterests = config.selectedInterests,
            user = candidate
        )
        if (sharedInterests.isNotEmpty()) {
            val bonus = minOf(sharedInterests.size, 2) * 12.0
            signals.add(
                RelevanceSignal(
                    source = "interest",
                    weight = bonus,
                    subtleUserHint = "Likes ${sharedInterests.first()}"
                )
            )
        }

        return signals
    }
}
