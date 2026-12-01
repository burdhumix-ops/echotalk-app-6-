package co.znxdnd.echotalk.companion.memory

data class ShortTermMemoryItem(
    val targetId: String,
    val actionTag: String,
    val x: Float,
    val y: Float,
    val success: Boolean,
    val salience: Float,
    val timestampMs: Long
)

data class SpatialZoneRecord(
    val surfaceId: String,
    var anchorX: Float,
    var anchorY: Float,
    var visitCount: Int = 0,
    var successCount: Int = 0,
    var failureCount: Int = 0,
    var comfortScore: Float = 0.5f,
    var hazardPenalty: Float = 0f,
    var lastVisitedMs: Long = 0L
) {
    val reliability: Float
        get() = ((successCount + 1f) / (successCount + failureCount + 2f)).coerceIn(0f, 1f)
}

data class ExperiencePreference(
    val key: String,
    var totalAttempts: Int = 0,
    var successes: Int = 0,
    var failures: Int = 0,
    var consecutiveFailures: Int = 0,
    var preferenceBias: Float = 0f // -0.85..+0.85
)

class ShortTermMemory(private val capacity: Int = 24) {
    private val items = ArrayDeque<ShortTermMemoryItem>(capacity + 1)

    fun push(item: ShortTermMemoryItem) {
        if (items.size >= capacity) {
            items.removeFirst()
        }
        items.addLast(item)
    }

    fun recent(): List<ShortTermMemoryItem> = items.toList()

    fun recentFailuresFor(targetId: String, withinMs: Long = 18_000L, nowMs: Long = System.currentTimeMillis()): Int {
        return items.count { it.targetId == targetId && !it.success && (nowMs - it.timestampMs) <= withinMs }
    }

    fun clear() = items.clear()
}

class SpatialMemory(private val maxZones: Int = 20) {
    private val zones = LinkedHashMap<String, SpatialZoneRecord>()

    fun recordVisit(
        surfaceId: String,
        x: Float,
        y: Float,
        success: Boolean,
        isCalmRest: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val rec = zones.getOrPut(surfaceId) {
            if (zones.size >= maxZones) {
                val oldestKey = zones.entries.minByOrNull { it.value.lastVisitedMs }?.key
                if (oldestKey != null) zones.remove(oldestKey)
            }
            SpatialZoneRecord(surfaceId = surfaceId, anchorX = x, anchorY = y)
        }
        rec.anchorX = x
        rec.anchorY = y
        rec.visitCount++
        rec.lastVisitedMs = nowMs
        if (success) {
            rec.successCount++
            rec.hazardPenalty = (rec.hazardPenalty * 0.7f).coerceAtLeast(0f)
            if (isCalmRest) rec.comfortScore = (rec.comfortScore + 0.14f).coerceIn(0f, 1f)
        } else {
            rec.failureCount++
            rec.hazardPenalty = (rec.hazardPenalty + 0.28f).coerceIn(0f, 1f)
            rec.comfortScore = (rec.comfortScore - 0.12f).coerceIn(0f, 1f)
        }
    }

    fun zone(surfaceId: String): SpatialZoneRecord? = zones[surfaceId]

    fun bestRestSpot(): SpatialZoneRecord? =
        zones.values.filter { it.hazardPenalty < 0.35f }.maxByOrNull { it.comfortScore + it.reliability * 0.3f }

    fun allZones(): List<SpatialZoneRecord> = zones.values.toList()
}

class ExperienceMemory(private val maxEntries: Int = 36) {
    private val experiences = LinkedHashMap<String, ExperiencePreference>()

    fun recordOutcome(actionTag: String, targetId: String, success: Boolean) {
        val key = "$actionTag:$targetId"
        val rec = experiences.getOrPut(key) {
            if (experiences.size >= maxEntries) {
                val first = experiences.keys.firstOrNull()
                if (first != null) experiences.remove(first)
            }
            ExperiencePreference(key = key)
        }
        rec.totalAttempts++
        if (success) {
            rec.successes++
            rec.consecutiveFailures = 0
            rec.preferenceBias = (rec.preferenceBias + 0.16f).coerceIn(-0.85f, 0.85f)
        } else {
            rec.failures++
            rec.consecutiveFailures++
            rec.preferenceBias = (rec.preferenceBias - (0.20f + rec.consecutiveFailures * 0.10f)).coerceIn(-0.85f, 0.85f)
        }
    }

    fun preferenceBias(actionTag: String, targetId: String): Float =
        experiences["$actionTag:$targetId"]?.preferenceBias ?: 0f

    fun consecutiveFailures(actionTag: String, targetId: String): Int =
        experiences["$actionTag:$targetId"]?.consecutiveFailures ?: 0
}

class MemoryConsolidation {
    fun consolidate(
        shortTerm: ShortTermMemory,
        spatial: SpatialMemory,
        experience: ExperienceMemory,
        nowMs: Long = System.currentTimeMillis()
    ) {
        for (item in shortTerm.recent()) {
            if ((nowMs - item.timestampMs) <= 10_000L && item.salience >= 0.45f) {
                // Boost spatial comfort softly for repeated calm successes
                val zone = spatial.zone(item.targetId)
                if (zone != null && item.success) {
                    zone.comfortScore = (zone.comfortScore + 0.02f).coerceIn(0f, 1f)
                }
            }
        }
    }
}

/**
 * Unified bounded local memory system driving failure avoidance, familiar rest spot selection,
 * and experience-shaped decision weighting.
 */
class MemorySystem(
    val shortTerm: ShortTermMemory = ShortTermMemory(),
    val spatial: SpatialMemory = SpatialMemory(),
    val experience: ExperienceMemory = ExperienceMemory(),
    private val consolidation: MemoryConsolidation = MemoryConsolidation()
) {
    fun recordOutcome(
        actionTag: String,
        targetId: String,
        x: Float,
        y: Float,
        success: Boolean,
        salience: Float = 0.7f,
        isCalmRest: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) {
        shortTerm.push(
            ShortTermMemoryItem(
                targetId = targetId,
                actionTag = actionTag,
                x = x,
                y = y,
                success = success,
                salience = salience.coerceIn(0f, 1f),
                timestampMs = nowMs
            )
        )
        spatial.recordVisit(surfaceId = targetId, x = x, y = y, success = success, isCalmRest = isCalmRest, nowMs = nowMs)
        experience.recordOutcome(actionTag = actionTag, targetId = targetId, success = success)
    }

    fun shouldAvoid(actionTag: String, targetId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val recentFails = shortTerm.recentFailuresFor(targetId, withinMs = 15_000L, nowMs = nowMs)
        val consec = experience.consecutiveFailures(actionTag, targetId)
        return consec >= 2 || recentFails >= 3
    }

    fun biasFor(actionTag: String, targetId: String): Float {
        val expBias = experience.preferenceBias(actionTag, targetId)
        val hazard = spatial.zone(targetId)?.hazardPenalty ?: 0f
        return (expBias - hazard * 0.55f).coerceIn(-1f, 0.85f)
    }

    fun preferredRestAnchor(): SpatialZoneRecord? = spatial.bestRestSpot()

    fun stepConsolidation(nowMs: Long = System.currentTimeMillis()) {
        consolidation.consolidate(shortTerm, spatial, experience, nowMs)
    }
}
