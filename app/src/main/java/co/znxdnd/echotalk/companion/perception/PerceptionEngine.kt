package co.znxdnd.echotalk.companion.perception

import kotlin.math.abs
import kotlin.math.hypot

enum class SensoryEventType {
    UI_ELEMENT_APPEARED,
    UI_ELEMENT_MOVED,
    UI_ELEMENT_DISAPPEARED,
    USER_TAP,
    USER_DRAG,
    USER_SCROLL,
    SURFACE_CONTACT,
    SUPPORT_LOST,
    OBJECT_NEARBY,
    APP_NOTIFICATION,
    APP_SCREEN_CHANGED,
    ACTION_OUTCOME
}

data class SensoryEvent(
    val type: SensoryEventType,
    val sourceId: String,
    val targetX: Float = 0f,
    val targetY: Float = 0f,
    val rawIntensity: Float = 0.7f,
    val timestampMs: Long = System.currentTimeMillis(),
    val metadataTag: String = ""
)

data class PerceivedStimulus(
    val sourceId: String,
    val type: SensoryEventType,
    val targetX: Float,
    val targetY: Float,
    val distance: Float,
    val directionX: Float,
    val directionY: Float,
    val novelty: Float,       // 0..1 higher for unseen/rare events
    val persistence: Float,   // 0..1 how enduring vs transient
    val importance: Float,    // 0..1 behavioral value
    val confidence: Float,    // 0..1 sensory reliability
    val urgency: Float,       // 0..1 need for prompt attention
    val shouldIgnore: Boolean = false,
    val shouldDelay: Boolean = false,
    val timestampMs: Long = 0L
) {
    val compositeSalience: Float
        get() = ((novelty * 0.34f + importance * 0.36f + urgency * 0.30f) * confidence).coerceIn(0f, 1f)
}

/**
 * Bounded short-window memory tracking recent perceived stimuli and habituation counts.
 */
class SensoryMemory(private val maxEntries: Int = 24) {
    private val recent = ArrayDeque<PerceivedStimulus>(maxEntries + 1)
    private val seenCounts = LinkedHashMap<String, Int>()
    private val lastSeenMs = LinkedHashMap<String, Long>()

    fun record(stimulus: PerceivedStimulus) {
        if (recent.size >= maxEntries) {
            recent.removeFirst()
        }
        recent.addLast(stimulus)
        seenCounts[stimulus.sourceId] = (seenCounts[stimulus.sourceId] ?: 0) + 1
        lastSeenMs[stimulus.sourceId] = stimulus.timestampMs
        if (seenCounts.size > 48) {
            val oldest = seenCounts.keys.firstOrNull()
            if (oldest != null) {
                seenCounts.remove(oldest)
                lastSeenMs.remove(oldest)
            }
        }
    }

    fun habituationFor(sourceId: String, nowMs: Long): Float {
        val count = seenCounts[sourceId] ?: return 0f
        val ageMs = (nowMs - (lastSeenMs[sourceId] ?: nowMs)).coerceAtLeast(0L)
        val recencyBoost = if (ageMs < 6_000L) 1.0f else if (ageMs < 20_000L) 0.55f else 0.15f
        return ((count / 5f).coerceIn(0f, 0.85f) * recencyBoost).coerceIn(0f, 0.9f)
    }

    fun recentStimuli(): List<PerceivedStimulus> = recent.toList()
}

/**
 * Low-level event collector filtering micro-noise and normalizing local sensory inputs.
 */
class SensorySystem {
    private val pendingEvents = ArrayDeque<SensoryEvent>(32)

    fun push(event: SensoryEvent) {
        if (pendingEvents.size >= 32) {
            pendingEvents.removeFirst()
        }
        pendingEvents.addLast(event)
    }

    fun drain(): List<SensoryEvent> {
        if (pendingEvents.isEmpty()) return emptyList()
        val list = pendingEvents.toList()
        pendingEvents.clear()
        return list
    }

    fun pendingCount(): Int = pendingEvents.size
}

data class PerceptionSnapshot(
    val topStimulus: PerceivedStimulus? = null,
    val activeStimuli: List<PerceivedStimulus> = emptyList(),
    val peakNovelty: Float = 0f,
    val peakUrgency: Float = 0f,
    val uiActivityLevel: Float = 0f,
    val touchIntensity: Float = 0f,
    val hazardSignal: Float = 0f
)

/**
 * Evaluates raw UI, physics, and interaction events into weighted perceptions with distance,
 * direction, novelty, persistence, importance, confidence, and selective filtering.
 */
class PerceptionEngine(
    val sensorySystem: SensorySystem = SensorySystem(),
    val sensoryMemory: SensoryMemory = SensoryMemory()
) {
    private var uiActivityAccumulator: Float = 0f
    private var touchDecayLevel: Float = 0f
    private var lastSnapshot: PerceptionSnapshot = PerceptionSnapshot()

    fun ingest(event: SensoryEvent) {
        sensorySystem.push(event)
    }

    fun step(
        dtSec: Float,
        characterX: Float,
        characterY: Float,
        stageWidth: Float,
        isUserDraggingOrBusy: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): PerceptionSnapshot {
        val safeDt = dtSec.coerceIn(0.001f, 0.5f)
        uiActivityAccumulator = (uiActivityAccumulator - safeDt * 0.45f).coerceAtLeast(0f)
        touchDecayLevel = (touchDecayLevel - safeDt * 0.85f).coerceAtLeast(0f)

        val raw = sensorySystem.drain()
        val perceivedList = ArrayList<PerceivedStimulus>(raw.size)

        val normRange = stageWidth.coerceAtLeast(280f)

        for (ev in raw) {
            val dx = ev.targetX - characterX
            val dy = ev.targetY - characterY
            val dist = hypot(dx, dy)
            val dirX = if (dist > 1f) dx / dist else 0f
            val dirY = if (dist > 1f) dy / dist else 0f
            val distAtten = (1f - (dist / (normRange * 1.45f))).coerceIn(0.25f, 1.0f)

            val habituation = sensoryMemory.habituationFor(ev.sourceId, nowMs)
            val baseNovelty = when (ev.type) {
                SensoryEventType.UI_ELEMENT_APPEARED, SensoryEventType.APP_SCREEN_CHANGED -> 0.88f
                SensoryEventType.OBJECT_NEARBY, SensoryEventType.APP_NOTIFICATION -> 0.78f
                SensoryEventType.SUPPORT_LOST -> 0.92f
                SensoryEventType.USER_TAP, SensoryEventType.USER_DRAG -> 0.72f
                SensoryEventType.UI_ELEMENT_MOVED -> 0.55f
                SensoryEventType.USER_SCROLL -> 0.40f
                else -> 0.50f
            }
            val novelty = (baseNovelty * (1f - habituation * 0.65f)).coerceIn(0.05f, 1f)

            val urgency = when (ev.type) {
                SensoryEventType.SUPPORT_LOST -> 0.98f
                SensoryEventType.USER_DRAG, SensoryEventType.USER_TAP -> 0.88f
                SensoryEventType.UI_ELEMENT_DISAPPEARED -> 0.76f
                SensoryEventType.APP_NOTIFICATION -> 0.68f
                SensoryEventType.UI_ELEMENT_MOVED -> 0.52f
                else -> 0.35f
            } * ev.rawIntensity.coerceIn(0.3f, 1f)

            val importance = when (ev.type) {
                SensoryEventType.SUPPORT_LOST, SensoryEventType.USER_TAP, SensoryEventType.USER_DRAG -> 0.92f
                SensoryEventType.OBJECT_NEARBY, SensoryEventType.UI_ELEMENT_APPEARED -> 0.74f
                SensoryEventType.SURFACE_CONTACT, SensoryEventType.ACTION_OUTCOME -> 0.68f
                SensoryEventType.USER_SCROLL -> 0.38f
                else -> 0.55f
            } * distAtten

            val persistence = when (ev.type) {
                SensoryEventType.UI_ELEMENT_APPEARED, SensoryEventType.OBJECT_NEARBY -> 0.85f
                SensoryEventType.APP_SCREEN_CHANGED -> 0.90f
                SensoryEventType.USER_TAP, SensoryEventType.SUPPORT_LOST -> 0.28f
                else -> 0.50f
            }

            val confidence = when {
                ev.rawIntensity < 0.08f -> 0.25f
                ev.type == SensoryEventType.UI_ELEMENT_MOVED && abs(dx) < 4f && abs(dy) < 4f -> 0.30f
                else -> 0.88f
            }

            val ignore = confidence < 0.32f || (novelty < 0.14f && urgency < 0.25f)
            val delay = !ignore && isUserDraggingOrBusy && urgency < 0.78f

            val stimulus = PerceivedStimulus(
                sourceId = ev.sourceId,
                type = ev.type,
                targetX = ev.targetX,
                targetY = ev.targetY,
                distance = dist,
                directionX = dirX,
                directionY = dirY,
                novelty = novelty,
                persistence = persistence,
                importance = importance.coerceIn(0f, 1f),
                confidence = confidence,
                urgency = urgency.coerceIn(0f, 1f),
                shouldIgnore = ignore,
                shouldDelay = delay,
                timestampMs = nowMs
            )

            if (!ignore) {
                sensoryMemory.record(stimulus)
                perceivedList.add(stimulus)
                if (ev.type == SensoryEventType.UI_ELEMENT_MOVED ||
                    ev.type == SensoryEventType.UI_ELEMENT_APPEARED ||
                    ev.type == SensoryEventType.USER_SCROLL
                ) {
                    uiActivityAccumulator = (uiActivityAccumulator + 0.35f).coerceIn(0f, 1f)
                }
                if (ev.type == SensoryEventType.USER_TAP || ev.type == SensoryEventType.USER_DRAG) {
                    touchDecayLevel = (touchDecayLevel + 0.75f).coerceIn(0f, 1f)
                }
            }
        }

        val active = if (perceivedList.isNotEmpty()) {
            perceivedList.sortedByDescending { it.compositeSalience }
        } else {
            emptyList()
        }
        val top = active.firstOrNull { !it.shouldDelay } ?: active.firstOrNull()
        val peakNov = active.maxOfOrNull { it.novelty } ?: (lastSnapshot.peakNovelty * 0.82f)
        val peakUrg = active.maxOfOrNull { it.urgency } ?: (lastSnapshot.peakUrgency * 0.78f)
        val hazard = active.filter {
            it.type == SensoryEventType.SUPPORT_LOST || it.type == SensoryEventType.UI_ELEMENT_DISAPPEARED
        }.maxOfOrNull { it.urgency } ?: (lastSnapshot.hazardSignal * 0.72f)

        lastSnapshot = PerceptionSnapshot(
            topStimulus = top,
            activeStimuli = active,
            peakNovelty = peakNov.coerceIn(0f, 1f),
            peakUrgency = peakUrg.coerceIn(0f, 1f),
            uiActivityLevel = uiActivityAccumulator,
            touchIntensity = touchDecayLevel,
            hazardSignal = hazard.coerceIn(0f, 1f)
        )
        return lastSnapshot
    }
}
