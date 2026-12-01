package co.znxdnd.echotalk.companion.awareness

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.InterfaceChangeEvent
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

enum class AttentionPriority(val level: Int) {
    AMBIENT_IDLE(0),
    NEARBY_SURFACE(1),
    INTERACTIVE_DISCOVERY(2),
    UI_MOVEMENT(3),
    PANEL_CHANGE(4),
    USER_INTERACTION(5),
    LOST_SUPPORT_ALERT(6)
}

data class AttentionTarget(
    val id: String,
    val worldPoint: Offset,
    val priority: AttentionPriority,
    val reason: String,
    val holdDurationSec: Float = 2.2f
)

data class TrackedElementDelta(
    val elementId: String,
    val deltaX: Float,
    val deltaY: Float,
    val center: Offset
)

data class EnvironmentSnapshot(
    val currentSupport: SurfaceData? = null,
    val nearbySurfaces: List<SurfaceData> = emptyList(),
    val nearbyInteractives: List<InteractiveElementData> = emptyList(),
    val movingElements: List<TrackedElementDelta> = emptyList(),
    val sitSpots: List<SurfaceData> = emptyList(),
    val climbableNearby: SurfaceData? = null,
    val latestAppearedElementId: String? = null,
    val latestDisappearedElementId: String? = null,
    val suggestedAttentionTarget: AttentionTarget? = null,
    val recentInterfaceEvents: List<InterfaceChangeEvent> = emptyList()
)

/**
 * Observes [SurfaceRegistry], [InteractiveElementRegistry], and user touch events to give
 * the living companion continuous spatial awareness of platforms, edges, moving bars,
 * new panels, and disappearing surfaces.
 */
class EnvironmentAwarenessController(
    private val reachRadiusPx: Float = 220f,
    private val awarenessRadiusPx: Float = 360f
) {
    var lastSnapshot: EnvironmentSnapshot = EnvironmentSnapshot()
        private set

    fun isReachable(characterX: Float, characterY: Float, point: Offset, maxDistPx: Float = reachRadiusPx): Boolean {
        return hypot(point.x - characterX, point.y - characterY) <= maxDistPx
    }

    fun evaluateEnvironment(
        characterX: Float,
        characterY: Float,
        currentSupport: SurfaceData?,
        lostSupportThisFrame: Boolean = false,
        surfaceRegistry: SurfaceRegistry = SurfaceRegistry.instance,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
        priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance,
        nowMs: Long = System.currentTimeMillis()
    ): EnvironmentSnapshot {
        val safeX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeY = KinematicsSanitizer.sanitizeFloat(characterY, 300f)
        val allSurfaces = surfaceRegistry.getAllSurfaces().filter {
            KinematicsSanitizer.isValidRect(it.bounds, minSizePx = 2f) && (it.isSolid || it.isWalkable || it.isClimbable)
        }
        val nearbySurfaces = allSurfaces.filter { s ->
            val cx = safeX.coerceIn(s.bounds.left, s.bounds.right)
            val cy = safeY.coerceIn(s.bounds.top, s.bounds.bottom)
            hypot(cx - safeX, cy - safeY) <= awarenessRadiusPx
        }

        val allSafeInteractives = interactiveRegistry.getSafeInteractiveElements()
            .filter { KinematicsSanitizer.isValidRect(it.bounds, minSizePx = 2f) }
        val nearbyInteractives = allSafeInteractives.filter { el ->
            val cx = safeX.coerceIn(el.bounds.left, el.bounds.right)
            val cy = safeY.coerceIn(el.bounds.top, el.bounds.bottom)
            hypot(cx - safeX, cy - safeY) <= awarenessRadiusPx
        }

        val sitSpots = nearbySurfaces.filter { it.isWalkable && it.bounds.width >= 44f }
        val climbable = nearbySurfaces.firstOrNull { s ->
            s.isClimbable &&
                hypot(s.bounds.center.x - safeX, s.bounds.center.y - safeY) <= reachRadiusPx
        }

        val events = interactiveRegistry.drainRecentEvents()
        val movedDeltas = mutableListOf<TrackedElementDelta>()
        var appearedTarget: AttentionTarget? = null
        var disappearedTarget: AttentionTarget? = null
        var expansionTarget: AttentionTarget? = null

        for (evt in events) {
            when (evt) {
                is InterfaceChangeEvent.ElementAppeared -> {
                    appearedTarget = AttentionTarget(
                        id = evt.elementId,
                        worldPoint = evt.bounds.center,
                        priority = AttentionPriority.PANEL_CHANGE,
                        reason = "new_ui_element",
                        holdDurationSec = 2.1f
                    )
                }
                is InterfaceChangeEvent.ElementDisappeared -> {
                    disappearedTarget = AttentionTarget(
                        id = evt.elementId,
                        worldPoint = Offset(evt.lastBounds.center.x, evt.lastBounds.bottom),
                        priority = AttentionPriority.LOST_SUPPORT_ALERT,
                        reason = "surface_vanished",
                        holdDurationSec = 1.7f
                    )
                }
                is InterfaceChangeEvent.ElementMoved -> {
                    movedDeltas += TrackedElementDelta(evt.elementId, evt.deltaX, evt.deltaY, evt.newBounds.center)
                }
                is InterfaceChangeEvent.ElementExpansionChanged -> {
                    interactiveRegistry.getElement(evt.elementId)?.let { el ->
                        expansionTarget = AttentionTarget(
                            id = evt.elementId,
                            worldPoint = el.bounds.center,
                            priority = AttentionPriority.PANEL_CHANGE,
                            reason = "panel_expanded",
                            holdDurationSec = 2.0f
                        )
                    }
                }
            }
        }

        val recentTap = priorityManager.recentUserTap(withinMs = 2_200L, nowMs = nowMs)

        val chosenTarget: AttentionTarget? = when {
            lostSupportThisFrame -> AttentionTarget(
                id = "ground_below",
                worldPoint = Offset(characterX, characterY + 120f),
                priority = AttentionPriority.LOST_SUPPORT_ALERT,
                reason = "surface_vanished",
                holdDurationSec = 1.5f
            )
            disappearedTarget != null -> disappearedTarget
            recentTap != null && hypot(recentTap.x - characterX, recentTap.y - characterY) <= awarenessRadiusPx * 1.4f ->
                AttentionTarget(
                    id = "user_tap",
                    worldPoint = recentTap,
                    priority = AttentionPriority.USER_INTERACTION,
                    reason = "user_tap_near",
                    holdDurationSec = 1.9f
                )
            expansionTarget != null -> expansionTarget
            appearedTarget != null -> appearedTarget
            movedDeltas.isNotEmpty() -> {
                val first = movedDeltas.first()
                AttentionTarget(
                    id = first.elementId,
                    worldPoint = first.center,
                    priority = AttentionPriority.UI_MOVEMENT,
                    reason = "ui_moving",
                    holdDurationSec = 1.8f
                )
            }
            nearbyInteractives.isNotEmpty() -> {
                val nearest = nearbyInteractives.minByOrNull { el ->
                    hypot(el.bounds.center.x - characterX, el.bounds.center.y - characterY)
                }!!
                AttentionTarget(
                    id = nearest.elementId,
                    worldPoint = nearest.bounds.center,
                    priority = AttentionPriority.INTERACTIVE_DISCOVERY,
                    reason = "nearby_interactive",
                    holdDurationSec = 2.0f
                )
            }
            else -> null
        }

        val snapshot = EnvironmentSnapshot(
            currentSupport = currentSupport,
            nearbySurfaces = nearbySurfaces,
            nearbyInteractives = nearbyInteractives,
            movingElements = movedDeltas,
            sitSpots = sitSpots,
            climbableNearby = climbable,
            latestAppearedElementId = appearedTarget?.id,
            latestDisappearedElementId = disappearedTarget?.id,
            suggestedAttentionTarget = chosenTarget,
            recentInterfaceEvents = events
        )
        lastSnapshot = snapshot
        return snapshot
    }
}

data class GazeOutput(
    val eyeLookX: Float = 0f,
    val eyeLookY: Float = 0f,
    val headTurnRatio: Float = 0f,
    val headNodDeg: Float = 0f,
    val headTiltDeg: Float = 0f,
    val activeTargetId: String? = null
)

/**
 * Directs eyes and head rotation smoothly toward prioritized UI targets with natural
 * dwell holds and pauses between shifts to avoid mechanical twitching.
 */
class GazeController {
    var activeTarget: AttentionTarget? = null
        private set
    var currentOutput: GazeOutput = GazeOutput()
        private set

    private var targetHoldRemainingSec: Float = 0f
    private var shiftCooldownSec: Float = 0f

    fun submitTarget(target: AttentionTarget): Boolean {
        val current = activeTarget
        if (current != null && targetHoldRemainingSec > 0f) {
            if (target.id == current.id) {
                activeTarget = target
                targetHoldRemainingSec = maxOf(targetHoldRemainingSec, target.holdDurationSec * 0.6f)
                return true
            }
            if (target.priority.level <= current.priority.level && shiftCooldownSec > 0f) {
                return false
            }
            if (target.priority.level < current.priority.level) {
                return false
            }
        } else if (shiftCooldownSec > 0f && target.priority.level < AttentionPriority.USER_INTERACTION.level) {
            return false
        }

        activeTarget = target
        targetHoldRemainingSec = target.holdDurationSec
        shiftCooldownSec = 1.15f
        return true
    }

    fun clearTarget() {
        activeTarget = null
        targetHoldRemainingSec = 0f
    }

    fun step(
        dtSec: Float,
        characterX: Float,
        characterHeadY: Float,
        isMotionReduced: Boolean = false
    ): GazeOutput {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        val safeX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeHeadY = KinematicsSanitizer.sanitizeFloat(characterHeadY, 260f)
        if (shiftCooldownSec > 0f) {
            shiftCooldownSec = (shiftCooldownSec - safeDt).coerceAtLeast(0f)
        }
        if (targetHoldRemainingSec > 0f) {
            targetHoldRemainingSec = (targetHoldRemainingSec - safeDt).coerceAtLeast(0f)
            if (targetHoldRemainingSec == 0f) {
                activeTarget = null
            }
        }

        val target = activeTarget
        val desiredEyeX: Float
        val desiredEyeY: Float
        val desiredTurn: Float
        val desiredNod: Float
        val desiredTilt: Float

        if (target != null && target.worldPoint.x.isFinite() && target.worldPoint.y.isFinite()) {
            val dx = target.worldPoint.x - safeX
            val dy = target.worldPoint.y - safeHeadY
            desiredEyeX = KinematicsSanitizer.sanitizeFloat(dx / 180f, 0f, -0.95f, 0.95f)
            desiredEyeY = KinematicsSanitizer.sanitizeFloat(dy / 180f, 0f, -0.85f, 0.85f)
            desiredTurn = KinematicsSanitizer.sanitizeFloat(dx / 240f, 0f, -0.85f, 0.85f)
            desiredNod = KinematicsSanitizer.sanitizeFloat(desiredEyeY * 10f, 0f, -9f, 10f)
            desiredTilt = if (abs(dx) > 25f) KinematicsSanitizer.sanitizeFloat(desiredEyeX * 8f, 0f, -12f, 12f) else 0f
        } else {
            desiredEyeX = 0f
            desiredEyeY = 0f
            desiredTurn = 0f
            desiredNod = 0f
            desiredTilt = 0f
        }

        if (isMotionReduced) {
            currentOutput = GazeOutput(desiredEyeX, desiredEyeY, desiredTurn, desiredNod, desiredTilt, target?.id)
        } else {
            val alpha = KinematicsSanitizer.sanitizeFloat(1f - exp(-7.5f * safeDt), 0.12f, 0f, 1f)
            fun l(a: Float, b: Float) = KinematicsSanitizer.sanitizeFloat(a + (b - a) * alpha, b, -20f, 20f)
            currentOutput = GazeOutput(
                eyeLookX = l(currentOutput.eyeLookX, desiredEyeX),
                eyeLookY = l(currentOutput.eyeLookY, desiredEyeY),
                headTurnRatio = l(currentOutput.headTurnRatio, desiredTurn),
                headNodDeg = l(currentOutput.headNodDeg, desiredNod),
                headTiltDeg = l(currentOutput.headTiltDeg, desiredTilt),
                activeTargetId = target?.id
            )
        }
        return currentOutput
    }
}

data class SurfaceAwareness(
    val walkablePlatforms: List<SurfaceData> = emptyList(),
    val sitSpots: List<SurfaceData> = emptyList(),
    val climbableEdges: List<SurfaceData> = emptyList(),
    val floorSupportBelow: SurfaceData? = null
)

class EnvironmentScanner {
    fun scan(
        characterX: Float,
        characterY: Float,
        surfaceRegistry: SurfaceRegistry,
        radiusPx: Float = 380f
    ): SurfaceAwareness {
        val all = surfaceRegistry.getAllSurfaces()
        val walkable = all.filter { s ->
            s.isWalkable &&
                s.bounds.width >= 36f &&
                hypot(characterX.coerceIn(s.bounds.left, s.bounds.right) - characterX, s.bounds.top - characterY) <= radiusPx
        }
        val sitSpots = walkable.filter { it.bounds.width >= 48f }
        val climbable = all.filter { s ->
            s.isClimbable &&
                hypot(s.bounds.center.x - characterX, s.bounds.center.y - characterY) <= radiusPx
        }
        val below = surfaceRegistry.findSupport(characterX, characterY, toleranceY = 24f)
            ?: all.filter { it.isWalkable && characterX in it.bounds.left..it.bounds.right && it.bounds.top >= characterY - 6f }
                .minByOrNull { it.bounds.top - characterY }
        return SurfaceAwareness(
            walkablePlatforms = walkable,
            sitSpots = sitSpots,
            climbableEdges = climbable,
            floorSupportBelow = below
        )
    }
}

class ReachabilityEvaluator(
    private val maxHorizontalReachPx: Float = 240f,
    private val maxVerticalReachPx: Float = 210f
) {
    fun isReachable(characterX: Float, characterY: Float, bounds: androidx.compose.ui.geometry.Rect): Boolean {
        val nearestX = characterX.coerceIn(bounds.left, bounds.right)
        val nearestY = characterY.coerceIn(bounds.top, bounds.bottom)
        return abs(nearestX - characterX) <= maxHorizontalReachPx &&
            abs(nearestY - characterY) <= maxVerticalReachPx
    }

    fun filterReachable(
        characterX: Float,
        characterY: Float,
        elements: List<InteractiveElementData>
    ): List<InteractiveElementData> = elements.filter { it.isSafeForAutonomousPlay && isReachable(characterX, characterY, it.bounds) }
}

class SafePositionFinder {
    fun findSafeRestingSpot(
        characterX: Float,
        characterY: Float,
        surfaceAwareness: SurfaceAwareness,
        viewportWidth: Float,
        viewportHeight: Float
    ): Offset? {
        val candidates = surfaceAwareness.walkablePlatforms
            .filter { s ->
                s.bounds.width >= 56f &&
                    s.bounds.top in (viewportHeight * 0.14f)..(viewportHeight * 0.94f) &&
                    s.bounds.left < viewportWidth - 24f &&
                    s.bounds.right > 24f
            }
        val best = candidates.minByOrNull { s ->
            val clampedX = characterX.coerceIn(s.bounds.left + 20f, s.bounds.right - 20f)
            hypot(clampedX - characterX, s.bounds.top - characterY)
        } ?: return null
        val targetX = characterX.coerceIn(best.bounds.left + 22f, (best.bounds.right - 22f).coerceAtLeast(best.bounds.left + 22f))
        return Offset(targetX, best.bounds.top)
    }
}

interface EnvironmentChangeListener {
    fun onEnvironmentChanged(events: List<InterfaceChangeEvent>, relocationTarget: Offset?)
}

/**
 * Extends [EnvironmentAwarenessController] with layout scanning, reachability filtering,
 * safe perch relocation, and change listeners using strictly existing Compose geometry.
 */
class EnvironmentalAdaptationController(
    private val scanner: EnvironmentScanner = EnvironmentScanner(),
    val reachabilityEvaluator: ReachabilityEvaluator = ReachabilityEvaluator(),
    private val safePositionFinder: SafePositionFinder = SafePositionFinder()
) {
    private val listenerLock = Any()
    private val listeners = mutableListOf<EnvironmentChangeListener>()
    var latestSurfaceAwareness: SurfaceAwareness = SurfaceAwareness()
        private set
    var suggestedRelocationSpot: Offset? = null
        private set

    fun addChangeListener(listener: EnvironmentChangeListener) {
        synchronized(listenerLock) {
            if (listener !in listeners) listeners.add(listener)
        }
    }

    fun removeChangeListener(listener: EnvironmentChangeListener) {
        synchronized(listenerLock) {
            listeners.remove(listener)
        }
    }

    fun evaluateAdaptation(
        characterX: Float,
        characterY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        snapshot: EnvironmentSnapshot,
        surfaceRegistry: SurfaceRegistry = SurfaceRegistry.instance,
        events: List<InterfaceChangeEvent> = emptyList()
    ): SurfaceAwareness {
        val safeX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeY = KinematicsSanitizer.sanitizeFloat(characterY, 300f)
        val safeW = KinematicsSanitizer.sanitizeFloat(viewportWidth, 420f, 360f, 10_000f)
        val safeH = KinematicsSanitizer.sanitizeFloat(viewportHeight, 800f, 640f, 10_000f)
        val awareness = scanner.scan(safeX, safeY, surfaceRegistry)
        latestSurfaceAwareness = awareness

        val hasDisappearedOrMovedEvent = snapshot.latestDisappearedElementId != null ||
            events.any { it is InterfaceChangeEvent.ElementDisappeared || it is InterfaceChangeEvent.ElementMoved }
        suggestedRelocationSpot = if (awareness.floorSupportBelow == null || hasDisappearedOrMovedEvent) {
            safePositionFinder.findSafeRestingSpot(
                characterX = safeX,
                characterY = safeY,
                surfaceAwareness = awareness,
                viewportWidth = safeW,
                viewportHeight = safeH
            )
        } else {
            null
        }

        if (events.isNotEmpty() || snapshot.movingElements.isNotEmpty()) {
            val snapshotListeners = synchronized(listenerLock) { listeners.toList() }
            snapshotListeners.forEach { it.onEnvironmentChanged(events, suggestedRelocationSpot) }
        }
        return awareness
    }
}

class GazeTransition {
    fun interpolate(current: Float, target: Float, speed: Float, dtSec: Float): Float {
        val safeCur = KinematicsSanitizer.sanitizeFloat(current, 0f)
        val safeTgt = KinematicsSanitizer.sanitizeFloat(target, 0f)
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        val alpha = KinematicsSanitizer.sanitizeFloat(1f - exp(-speed.coerceIn(2f, 16f) * safeDt), 0.15f, 0f, 1f)
        return KinematicsSanitizer.sanitizeFloat(safeCur + (safeTgt - safeCur) * alpha, safeTgt)
    }
}

class HeadOrientationController(
    private val transition: GazeTransition = GazeTransition()
) {
    var turnRatio: Float = 0f
        private set
    var nodDeg: Float = 0f
        private set
    var tiltDeg: Float = 0f
        private set

    fun step(desiredTurn: Float, desiredNod: Float, desiredTilt: Float, dtSec: Float): Triple<Float, Float, Float> {
        turnRatio = transition.interpolate(turnRatio, KinematicsSanitizer.sanitizeFloat(desiredTurn, 0f, -0.85f, 0.85f), 6.8f, dtSec)
        nodDeg = transition.interpolate(nodDeg, KinematicsSanitizer.sanitizeFloat(desiredNod, 0f, -10f, 10f), 7.2f, dtSec)
        tiltDeg = transition.interpolate(tiltDeg, KinematicsSanitizer.sanitizeFloat(desiredTilt, 0f, -12f, 12f), 6.2f, dtSec)
        return Triple(turnRatio, nodDeg, tiltDeg)
    }
}

/**
 * Coordinates attention targets across [GazeController], touch events, objects, and UI changes.
 */
class AttentionController(
    val gazeController: GazeController = GazeController(),
    val headOrientationController: HeadOrientationController = HeadOrientationController()
) {
    fun prioritizeAndLook(
        candidates: List<AttentionTarget>,
        dtSec: Float,
        characterX: Float,
        characterHeadY: Float,
        isMotionReduced: Boolean = false
    ): GazeOutput {
        val highest = candidates.maxByOrNull { it.priority.level }
        if (highest != null) {
            gazeController.submitTarget(highest)
        }
        val baseOut = gazeController.step(dtSec, characterX, characterHeadY, isMotionReduced)
        val (smoothTurn, smoothNod, smoothTilt) = headOrientationController.step(
            baseOut.headTurnRatio,
            baseOut.headNodDeg,
            baseOut.headTiltDeg,
            dtSec
        )
        return baseOut.copy(
            headTurnRatio = smoothTurn,
            headNodDeg = smoothNod,
            headTiltDeg = smoothTilt
        )
    }
}
