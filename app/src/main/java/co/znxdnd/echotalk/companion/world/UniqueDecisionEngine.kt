package co.znxdnd.echotalk.companion.world

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.engine.ActivityState
import co.znxdnd.echotalk.companion.model.LookTarget
import kotlin.math.abs
import kotlin.random.Random

/**
 * Distinct locomotion and expressive movement styles chosen dynamically by [UniqueDecisionEngine]
 * so autonomous traversal and micro-behaviors constantly feel varied and playful.
 */
enum class MovementStyle {
    WALK,
    HOP,
    TIPTOE,
    SLIDE,
    PEEK,
    TWIRL,
    STRETCH,
    BALANCE,
    GLIDE
}

/**
 * Thread-safe, multi-dimensional novelty & anti-repetition engine ensuring the companion
 * constantly picks fresh combinations of activities, UI targets, screen zones, locomotion styles,
 * idle variants, and gaze directions rather than looping or getting fixated on a single element.
 */
class UniqueDecisionEngine(
    private val random: Random = Random.Default
) {
    private val lock = Any()

    private val recentActivities = ArrayDeque<ActivityState>(16)
    private val recentBigrams = ArrayDeque<Pair<ActivityState, ActivityState>>(12)
    private val recentTargetIds = ArrayDeque<String>(12)
    private val targetLastVisitedMs = linkedMapOf<String, Long>()
    private val recentMovementStyles = ArrayDeque<MovementStyle>(10)
    private val recentScreenZones = ArrayDeque<Int>(10)
    private val recentVariants = ArrayDeque<Int>(6)
    private val recentTapReactions = ArrayDeque<Int>(6)
    private val recentLookTargets = ArrayDeque<LookTarget>(6)
    private val blockedTargetsUntilMs = linkedMapOf<String, Long>()

    fun markTargetTemporarilyBlocked(targetId: String, blockDurationMs: Long = 9_000L, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            blockedTargetsUntilMs[targetId] = nowMs + blockDurationMs
            pruneExpiredLocked(nowMs)
        }
    }

    fun isTargetBlocked(targetId: String, nowMs: Long = System.currentTimeMillis()): Boolean = synchronized(lock) {
        val until = blockedTargetsUntilMs[targetId] ?: return@synchronized false
        if (nowMs >= until) {
            blockedTargetsUntilMs.remove(targetId)
            return@synchronized false
        }
        true
    }

    fun recordDecision(
        activity: ActivityState,
        movementStyle: MovementStyle? = null,
        targetId: String? = null,
        targetPoint: Offset? = null,
        viewportW: Float = 420f,
        viewportH: Float = 860f,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            val prev = recentActivities.lastOrNull()
            if (prev != null) {
                if (recentBigrams.size >= 10) recentBigrams.removeFirst()
                recentBigrams.addLast(prev to activity)
            }
            if (recentActivities.size >= 14) recentActivities.removeFirst()
            recentActivities.addLast(activity)

            if (movementStyle != null) {
                if (recentMovementStyles.size >= 8) recentMovementStyles.removeFirst()
                recentMovementStyles.addLast(movementStyle)
            }

            if (targetId != null) {
                if (recentTargetIds.size >= 10) recentTargetIds.removeFirst()
                recentTargetIds.addLast(targetId)
                targetLastVisitedMs[targetId] = nowMs
            }

            if (targetPoint != null && viewportW > 10f && viewportH > 10f) {
                val zone = computeZoneId(targetPoint, viewportW, viewportH)
                if (recentScreenZones.size >= 8) recentScreenZones.removeFirst()
                recentScreenZones.addLast(zone)
            }
        }
    }

    /**
     * Multiplier (0.04f .. 1.35f) penalizing repeated back-to-back activities AND A-B-A-B ping-pong cycles.
     */
    fun scoreActivityNovelty(activity: ActivityState): Float = synchronized(lock) {
        val last = recentActivities.lastOrNull()
        val secondLast = if (recentActivities.size >= 2) recentActivities[recentActivities.size - 2] else null

        val immediatePenalty = if (last == activity) 0.04f else 1.0f
        val pingPongPenalty = if (secondLast == activity && last != activity) 0.16f else 1.0f
        val bigramRepeat = if (last != null && recentBigrams.any { it.first == last && it.second == activity }) 0.35f else 1.0f
        val freqCount = recentActivities.count { it == activity }
        val freqPenalty = 1f / (1f + freqCount * 0.85f)
        val unvisitedBonus = if (freqCount == 0) 1.32f else 1.0f

        (immediatePenalty * pingPongPenalty * bigramRepeat * freqPenalty * unvisitedBonus).coerceIn(0.03f, 1.45f)
    }

    /**
     * Scores candidate UI targets, physical objects, or walkable platforms so previously visited targets
     * and recently occupied screen quadrants receive strong novelty decay while fresh targets surge ahead.
     */
    fun scoreTargetNovelty(
        targetId: String?,
        targetPoint: Offset?,
        viewportW: Float,
        viewportH: Float,
        nowMs: Long = System.currentTimeMillis()
    ): Float = synchronized(lock) {
        if (targetId != null && (blockedTargetsUntilMs[targetId] ?: 0L) > nowMs) {
            return@synchronized 0.01f
        }

        var score = 1.0f
        if (targetId != null) {
            if (recentTargetIds.lastOrNull() == targetId) {
                score *= 0.06f
            } else {
                val targetFreq = recentTargetIds.count { it == targetId }
                if (targetFreq == 0) {
                    score *= 1.42f
                } else {
                    score *= (1f / (1f + targetFreq * 1.15f))
                }
            }
            val lastVisit = targetLastVisitedMs[targetId]
            if (lastVisit != null) {
                val ageSec = ((nowMs - lastVisit).coerceAtLeast(0L)) / 1000f
                val recencyScale = (ageSec / 14f).coerceIn(0.12f, 1.15f)
                score *= recencyScale
            }
        }

        if (targetPoint != null && viewportW > 10f && viewportH > 10f) {
            val zone = computeZoneId(targetPoint, viewportW, viewportH)
            val zoneCount = recentScreenZones.count { it == zone }
            score *= if (zoneCount == 0) 1.35f else (1f / (1f + zoneCount * 0.55f))
        }

        score.coerceIn(0.01f, 2.0f)
    }

    /**
     * Selects a weighted item using controlled stochastic sampling across top candidates
     * instead of greedy `.firstOrNull()` determinism.
     */
    fun <T> pickWeightedDiverse(
        items: List<Pair<T, Float>>,
        noiseJitter: Float = 0.18f
    ): T? {
        if (items.isEmpty()) return null
        if (items.size == 1) return items.first().first

        val jittered = items.map { (item, baseW) ->
            val factor = 1f + (random.nextFloat() * 2f - 1f) * noiseJitter.coerceIn(0f, 0.5f)
            item to (baseW.coerceAtLeast(0.005f) * factor).coerceAtLeast(0.005f)
        }
        val total = jittered.sumOf { it.second.toDouble() }.toFloat()
        if (!total.isFinite() || total <= 0f) return jittered.first().first

        var roll = random.nextFloat() * total
        for ((item, w) in jittered) {
            roll -= w
            if (roll <= 0f) return item
        }
        return jittered.last().first
    }

    /**
     * Picks a unique [MovementStyle] tailored to terrain & distance while strictly avoiding back-to-back repeats.
     */
    fun pickUniqueMovementStyle(
        activity: ActivityState,
        energyLevel: Float,
        isLowFrictionSurface: Boolean,
        balanceStability: Float,
        hasNearbyEdge: Boolean,
        travelDistPx: Float
    ): MovementStyle = synchronized(lock) {
        val lastStyle = recentMovementStyles.lastOrNull()
        val candidates = mutableListOf<Pair<MovementStyle, Float>>()

        when (activity) {
            ActivityState.STRETCHING -> {
                if (recentMovementStyles.size >= 8) recentMovementStyles.removeFirst()
                recentMovementStyles.addLast(MovementStyle.STRETCH)
                return@synchronized MovementStyle.STRETCH
            }
            ActivityState.INTERACTING_UI -> {
                candidates += MovementStyle.TIPTOE to 1.25f
                candidates += MovementStyle.PEEK to (if (hasNearbyEdge) 1.45f else 0.7f)
                candidates += MovementStyle.HOP to 0.75f
                candidates += MovementStyle.WALK to 0.85f
            }
            ActivityState.EXPLORING, ActivityState.MOVING_TO_LOCATION, ActivityState.PLAYING_OBJECT -> {
                candidates += MovementStyle.WALK to 0.95f
                candidates += MovementStyle.HOP to (if (energyLevel > 0.4f) 1.15f else 0.35f)
                candidates += MovementStyle.TIPTOE to (if (travelDistPx < 130f) 0.9f else 0.55f)
                candidates += MovementStyle.SLIDE to (if (isLowFrictionSurface) 1.6f else 0.72f)
                candidates += MovementStyle.TWIRL to (if (energyLevel > 0.58f) 0.85f else 0.25f)
                if (balanceStability < 0.72f || hasNearbyEdge) {
                    candidates += MovementStyle.BALANCE to 1.05f
                }
            }
            else -> {
                candidates += MovementStyle.WALK to 0.8f
                candidates += MovementStyle.TWIRL to 0.65f
                candidates += MovementStyle.PEEK to 0.65f
                candidates += MovementStyle.STRETCH to 0.55f
            }
        }

        val nonRepeating = if (candidates.size > 1 && lastStyle != null) {
            candidates.filter { it.first != lastStyle }.ifEmpty { candidates }
        } else {
            candidates
        }
        val scored = nonRepeating.map { (style, w) ->
            val freqMult = 1f / (1f + recentMovementStyles.count { it == style } * 0.85f)
            style to (w * freqMult)
        }
        val chosen = pickWeightedDiverse(scored, noiseJitter = 0.22f) ?: MovementStyle.WALK
        if (recentMovementStyles.size >= 8) recentMovementStyles.removeFirst()
        recentMovementStyles.addLast(chosen)
        chosen
    }

    /**
     * Generates a spatially novel exploration point away from recently visited screen quadrants.
     */
    fun pickUniqueExplorePoint(
        characterX: Float,
        characterY: Float,
        viewportW: Float,
        viewportH: Float
    ): Offset = synchronized(lock) {
        val safeW = viewportW.coerceAtLeast(240f)
        val safeH = viewportH.coerceAtLeast(320f)
        val minX = (safeW * 0.11f).coerceAtLeast(36f)
        val maxX = (safeW * 0.89f).coerceAtLeast(minX + 40f)
        val anchorsX = listOf(0.14f, 0.28f, 0.44f, 0.58f, 0.74f, 0.86f).map { (safeW * it).coerceIn(minX, maxX) }

        val candidates = anchorsX.filter { abs(it - characterX) > 42f }.ifEmpty { anchorsX }
        val weighted = candidates.map { cx ->
            val pt = Offset(cx, characterY.coerceIn(safeH * 0.18f, safeH * 0.90f))
            val zone = computeZoneId(pt, safeW, safeH)
            val zonePenalty = 1f / (1f + recentScreenZones.count { it == zone } * 1.1f)
            val distBonus = (abs(cx - characterX) / safeW).coerceIn(0.3f, 1.25f)
            pt to (zonePenalty * distBonus)
        }
        pickWeightedDiverse(weighted, noiseJitter = 0.30f)
            ?: Offset(((characterX + safeW * 0.35f) % (maxX - minX)) + minX, characterY)
    }

    fun pickUniqueVariant(variantCount: Int = 6): Int = synchronized(lock) {
        val safeCount = variantCount.coerceAtLeast(2)
        val last = recentVariants.lastOrNull()
        val choices = (0 until safeCount).filter { it != last }
        val scored = choices.map { v -> v to (1f / (1f + recentVariants.count { it == v })) }
        val picked = pickWeightedDiverse(scored, noiseJitter = 0.25f) ?: random.nextInt(safeCount)
        if (recentVariants.size >= 6) recentVariants.removeFirst()
        recentVariants.addLast(picked)
        picked
    }

    fun pickUniqueTapReaction(optionCount: Int = 7): Int = synchronized(lock) {
        val safeCount = optionCount.coerceAtLeast(2)
        val last = recentTapReactions.lastOrNull()
        val choices = (0 until safeCount).filter { it != last }
        val scored = choices.map { idx -> idx to (1f / (1f + recentTapReactions.count { it == idx } * 1.2f)) }
        val picked = pickWeightedDiverse(scored, noiseJitter = 0.25f) ?: ((last ?: 0) + 1) % safeCount
        if (recentTapReactions.size >= 6) recentTapReactions.removeFirst()
        recentTapReactions.addLast(picked)
        picked
    }

    fun pickUniqueLookTarget(preferredPool: List<LookTarget> = defaultLookPool): LookTarget = synchronized(lock) {
        val pool = preferredPool.ifEmpty { defaultLookPool }
        val last = recentLookTargets.lastOrNull()
        val filtered = pool.filter { it != last }.ifEmpty { pool }
        val scored = filtered.map { lt -> lt to (1f / (1f + recentLookTargets.count { it == lt } * 1.1f)) }
        val picked = pickWeightedDiverse(scored, noiseJitter = 0.22f) ?: pool.first()
        if (recentLookTargets.size >= 5) recentLookTargets.removeFirst()
        recentLookTargets.addLast(picked)
        picked
    }

    private fun computeZoneId(point: Offset, viewportW: Float, viewportH: Float): Int {
        val col = ((point.x / viewportW.coerceAtLeast(1f)) * 3f).toInt().coerceIn(0, 2)
        val row = ((point.y / viewportH.coerceAtLeast(1f)) * 4f).toInt().coerceIn(0, 3)
        return row * 3 + col
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val it = blockedTargetsUntilMs.entries.iterator()
        while (it.hasNext()) {
            if (nowMs >= it.next().value) it.remove()
        }
    }

    companion object {
        private val defaultLookPool = listOf(
            LookTarget.LEFT,
            LookTarget.RIGHT,
            LookTarget.UP,
            LookTarget.DOWN,
            LookTarget.USER,
            LookTarget.NOTIFICATION_AREA,
            LookTarget.BEHIND
        )
    }
}
