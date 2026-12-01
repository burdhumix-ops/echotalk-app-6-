package co.znxdnd.echotalk.data.experience

/**
 * Generic recommendation pipeline combining candidate scoring, cooldown suppression,
 * and bounded diversity balancing.
 */
object RecommendationEngine {

    fun <T> rankAndDiversify(
        items: List<T>,
        itemId: (T) -> String,
        diversityKey: (T) -> String,
        cooldownUntilMap: Map<String, Long>,
        nowMillis: Long = System.currentTimeMillis(),
        applyDiversity: Boolean = true,
        scoreSignals: (T) -> List<RelevanceSignal>
    ): List<RecommendationCandidate<T>> {
        if (items.isEmpty()) return emptyList()

        val scored = items.withIndex().map { (index, item) ->
            val id = itemId(item)
            val signals = scoreSignals(item)
            val baseScore = RelevanceScoringEngine.aggregate(signals)
            val adjusted = if (ExperienceEligibilityGate.isSuggestionSuppressed(id, cooldownUntilMap, nowMillis)) {
                baseScore - 100.0
            } else {
                baseScore
            }
            Triple(
                index,
                RecommendationCandidate(
                    item = item,
                    score = adjusted,
                    diversityKey = diversityKey(item),
                    subtleHint = if (adjusted > 0.0) RelevanceScoringEngine.pickSubtleHint(signals) else null
                ),
                RelevanceScoringEngine.bucketScore(adjusted)
            )
        }

        val sorted = scored.sortedWith(
            compareByDescending<Triple<Int, RecommendationCandidate<T>, Int>> { it.third }
                .thenBy { it.first }
        ).map { it.second }

        return if (applyDiversity) {
            DiversityController.diversify(sorted)
        } else {
            sorted
        }
    }
}
