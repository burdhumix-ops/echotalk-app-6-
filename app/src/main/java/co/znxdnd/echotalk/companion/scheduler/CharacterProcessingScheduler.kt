package co.znxdnd.echotalk.companion.scheduler

enum class ProcessingTier {
    FAST_PHYSICS_REFLEX,   // Every frame (~60Hz)
    MEDIUM_ANIMATION_FACE, // ~24-60Hz (scaled down if performance constrained)
    LOW_COGNITIVE_NEURAL   // ~4-8Hz (every ~0.16s, skips heavy reasoning on in-between frames)
}

data class TierExecutionPlan(
    val runFastTier: Boolean = false,
    val runMediumTier: Boolean = false,
    val runLowTier: Boolean = false,
    val mediumDtSec: Float = 0f,
    val lowDtSec: Float = 0f,
    val isReducedDetailMode: Boolean = false
)

/**
 * Monitors frame budgets and throttles optional detail tiers smoothly under sustained heavy frames.
 */
class CharacterPerformanceManager {
    private var avgFrameDtSec: Float = 0.016f
    var isLowPowerOrBusy: Boolean = false
        private set

    fun recordFrameDt(dtSec: Float) {
        val safe = dtSec.coerceIn(0.001f, 0.1f)
        avgFrameDtSec = avgFrameDtSec * 0.85f + safe * 0.15f
        isLowPowerOrBusy = avgFrameDtSec > 0.036f
    }

    fun reset() {
        avgFrameDtSec = 0.016f
        isLowPowerOrBusy = false
    }
}

/**
 * Multi-rate processing scheduler separating real-time physics/reflex safety from medium-rate
 * expression/posture blending and low-rate neural/homeostatic/behavioral reasoning.
 */
class CharacterProcessingScheduler(
    val performanceManager: CharacterPerformanceManager = CharacterPerformanceManager(),
    private val mediumIntervalSec: Float = 0.028f,
    private val lowIntervalSec: Float = 0.16f
) {
    private var mediumAccumSec: Float = 0f
    private var lowAccumSec: Float = 0f

    var fastTickCount: Long = 0L
        private set
    var mediumTickCount: Long = 0L
        private set
    var lowTickCount: Long = 0L
        private set

    fun reset() {
        mediumAccumSec = 0f
        lowAccumSec = 0f
        performanceManager.reset()
    }

    fun step(
        dtSec: Float,
        isCompanionEnabled: Boolean,
        isForegrounded: Boolean
    ): TierExecutionPlan {
        if (!isCompanionEnabled || !isForegrounded) {
            return TierExecutionPlan(
                runFastTier = false,
                runMediumTier = false,
                runLowTier = false
            )
        }

        val safeDt = dtSec.coerceIn(0.001f, 0.05f)
        performanceManager.recordFrameDt(safeDt)
        fastTickCount++

        val reduced = performanceManager.isLowPowerOrBusy
        val effMedInterval = if (reduced) mediumIntervalSec * 1.5f else mediumIntervalSec
        val effLowInterval = if (reduced) lowIntervalSec * 1.6f else lowIntervalSec

        mediumAccumSec += safeDt
        lowAccumSec += safeDt

        // Ensure first tick also runs promptly or whenever accumulator exceeds cadence
        val runMed = mediumAccumSec >= effMedInterval || mediumTickCount == 0L
        val medDt = if (runMed) {
            val v = mediumAccumSec.coerceAtLeast(safeDt)
            mediumAccumSec = 0f
            mediumTickCount++
            v
        } else 0f

        val runLow = lowAccumSec >= effLowInterval || lowTickCount == 0L
        val lowDt = if (runLow) {
            val v = lowAccumSec.coerceAtLeast(safeDt)
            lowAccumSec = 0f
            lowTickCount++
            v
        } else 0f

        return TierExecutionPlan(
            runFastTier = true,
            runMediumTier = runMed,
            runLowTier = runLow,
            mediumDtSec = medDt,
            lowDtSec = lowDt,
            isReducedDetailMode = reduced
        )
    }
}
