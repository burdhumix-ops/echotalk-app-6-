package co.znxdnd.echotalk.data.experience

import kotlin.math.floor

/**
 * Pure, deterministic relevance signal aggregator with score bucketing to avoid jitter.
 */
object RelevanceScoringEngine {

    const val DEFAULT_BUCKET_SIZE = 5.0

    fun aggregate(signals: List<RelevanceSignal>): Double {
        if (signals.isEmpty()) return 0.0
        return signals.sumOf { it.weight }
    }

    fun bucketScore(score: Double, bucketSize: Double = DEFAULT_BUCKET_SIZE): Int {
        if (bucketSize <= 0.0) return score.toInt()
        return floor(score / bucketSize).toInt()
    }

    fun pickSubtleHint(signals: List<RelevanceSignal>): String? {
        return signals
            .asSequence()
            .filter { it.weight > 0.0 && !it.subtleUserHint.isNullOrBlank() }
            .maxByOrNull { it.weight }
            ?.subtleUserHint
    }
}
