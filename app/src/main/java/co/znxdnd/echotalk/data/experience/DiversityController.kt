package co.znxdnd.echotalk.data.experience

/**
 * Reorders ranked candidates with a bounded look-ahead window to prevent monotonous runs
 * of identical diversity keys (such as the same country or room format) while keeping
 * relevance competitive.
 */
object DiversityController {

    fun <T> diversify(
        ranked: List<RecommendationCandidate<T>>,
        maxConsecutiveSameKey: Int = 1,
        lookAheadWindow: Int = 4,
        maxScoreGap: Double = 18.0
    ): List<RecommendationCandidate<T>> {
        if (ranked.size <= 2 || maxConsecutiveSameKey < 1) return ranked

        val remaining = ranked.toMutableList()
        val result = ArrayList<RecommendationCandidate<T>>(ranked.size)
        var lastKey: String? = null
        var runLength = 0

        while (remaining.isNotEmpty()) {
            val head = remaining.first()
            val mustSwap = lastKey != null &&
                head.diversityKey.equals(lastKey, ignoreCase = true) &&
                runLength >= maxConsecutiveSameKey

            var chosenIndex = 0
            if (mustSwap) {
                val windowEnd = minOf(remaining.size, lookAheadWindow + 1)
                for (i in 1 until windowEnd) {
                    val alt = remaining[i]
                    val keyDiffers = !alt.diversityKey.equals(lastKey, ignoreCase = true)
                    val competitive = (head.score - alt.score) <= maxScoreGap
                    if (keyDiffers && competitive) {
                        chosenIndex = i
                        break
                    }
                }
            }

            val picked = remaining.removeAt(chosenIndex)
            result.add(picked)
            if (lastKey != null && picked.diversityKey.equals(lastKey, ignoreCase = true)) {
                runLength += 1
            } else {
                lastKey = picked.diversityKey
                runLength = 1
            }
        }

        return result
    }
}
