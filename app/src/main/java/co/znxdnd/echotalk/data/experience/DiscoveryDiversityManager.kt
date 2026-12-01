package co.znxdnd.echotalk.data.experience

import co.znxdnd.echotalk.data.model.User

/**
 * Applies diversity balancing independently within online and offline Crew buckets
 * so online-before-offline priority is strictly preserved.
 */
object DiscoveryDiversityManager {

    fun balanceCrew(
        onlineCandidates: List<RecommendationCandidate<User>>,
        offlineCandidates: List<RecommendationCandidate<User>>
    ): List<RecommendationCandidate<User>> {
        val balancedOnline = DiversityController.diversify(
            ranked = onlineCandidates,
            maxConsecutiveSameKey = 1,
            lookAheadWindow = 4,
            maxScoreGap = 16.0
        )
        val balancedOffline = DiversityController.diversify(
            ranked = offlineCandidates,
            maxConsecutiveSameKey = 1,
            lookAheadWindow = 4,
            maxScoreGap = 16.0
        )
        return balancedOnline + balancedOffline
    }
}
