package co.znxdnd.echotalk.companion.interaction

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.hypot

enum class AnchorRole {
    PULL_HANDLE,
    SIT_SPOT,
    HANG_EDGE,
    PEEK_CORNER,
    TAP_TARGET,
    CLIMB_STEP
}

/**
 * Specific local-normalized interaction point inside an [InteractiveSurface]'s bounds.
 */
data class InteractionAnchor(
    val id: String,
    val role: AnchorRole,
    val normalizedX: Float = 0.5f,
    val normalizedY: Float = 0.0f
) {
    fun worldPosition(bounds: Rect): Offset = Offset(
        x = bounds.left + bounds.width * normalizedX.coerceIn(0f, 1f),
        y = bounds.top + bounds.height * normalizedY.coerceIn(0f, 1f)
    )
}

/**
 * Spring and resistance tuning parameters for physically manipulating a registered UI surface.
 */
data class InteractionPhysicsProfile(
    val springStiffness: Float = 180f,
    val springDamping: Float = 18f,
    val maxPullDisplacementPx: Float = 96f,
    val pullSensitivity: Float = 1.0f,
    val releaseSnapTolerancePx: Float = 1.2f,
    val mass: Float = 1.0f
)

enum class InteractiveResponseType {
    NONE,
    EXPAND_BAR,
    ELASTIC_NUDGE,
    SAFE_TOGGLE,
    PEEK_EDGE,
    REST_PERCH
}

/**
 * Explicit contract allowing existing UI components to expose safe physical
 * interaction capabilities without modifying their visual hierarchy.
 */
interface InteractiveSurface {
    val elementId: String
    val bounds: Rect
    val isInteractive: Boolean
    val isGrabbable: Boolean
    val isPushable: Boolean
    val isPullable: Boolean
    val isExpandable: Boolean
    val isMovable: Boolean
    val isSittable: Boolean
    val anchors: List<InteractionAnchor>
    val responseType: InteractiveResponseType
    val physicsProfile: InteractionPhysicsProfile
    val userHasPriority: Boolean
    val isSafeForAutonomousPlay: Boolean
}

data class InteractiveElementData(
    override val elementId: String,
    override val bounds: Rect,
    override val isInteractive: Boolean = true,
    override val isGrabbable: Boolean = false,
    override val isPushable: Boolean = false,
    override val isPullable: Boolean = false,
    override val isExpandable: Boolean = false,
    override val isMovable: Boolean = false,
    override val isSittable: Boolean = true,
    override val anchors: List<InteractionAnchor> = emptyList(),
    override val responseType: InteractiveResponseType = InteractiveResponseType.NONE,
    override val physicsProfile: InteractionPhysicsProfile = InteractionPhysicsProfile(),
    override val userHasPriority: Boolean = true,
    override val isSafeForAutonomousPlay: Boolean = true,
    val currentExpansionProgress: Float = 0f,
    val onSafeTap: (() -> Unit)? = null
) : InteractiveSurface

sealed class InterfaceChangeEvent {
    data class ElementAppeared(val elementId: String, val bounds: Rect) : InterfaceChangeEvent()
    data class ElementDisappeared(val elementId: String, val lastBounds: Rect) : InterfaceChangeEvent()
    data class ElementMoved(val elementId: String, val deltaX: Float, val deltaY: Float, val newBounds: Rect) : InterfaceChangeEvent()
    data class ElementExpansionChanged(val elementId: String, val expandedProgress: Float) : InterfaceChangeEvent()
}

/**
 * Central local registry tracking safe interactive UI components in screen-space coordinates.
 * Never exposes destructive actions, navigation, deletion, or purchases to autonomous play.
 */
class InteractiveElementRegistry {
    private val lock = Any()
    private val elements = linkedMapOf<String, InteractiveElementData>()
    private val previousBounds = linkedMapOf<String, Rect>()
    private val previousExpansions = linkedMapOf<String, Float>()
    private val recentEvents = ArrayDeque<InterfaceChangeEvent>(16)

    fun registerElement(element: InteractiveElementData) {
        synchronized(lock) {
            val prev = elements[element.elementId]
            if (prev == null) {
                enqueueEventLocked(InterfaceChangeEvent.ElementAppeared(element.elementId, element.bounds))
            } else {
                val dx = element.bounds.center.x - prev.bounds.center.x
                val dy = element.bounds.center.y - prev.bounds.center.y
                if (hypot(dx, dy) > 4f) {
                    enqueueEventLocked(InterfaceChangeEvent.ElementMoved(element.elementId, dx, dy, element.bounds))
                }
                val prevExp = previousExpansions[element.elementId] ?: prev.currentExpansionProgress
                if (kotlin.math.abs(element.currentExpansionProgress - prevExp) > 0.15f) {
                    enqueueEventLocked(
                        InterfaceChangeEvent.ElementExpansionChanged(
                            element.elementId,
                            element.currentExpansionProgress
                        )
                    )
                }
            }
            elements[element.elementId] = element
            previousBounds[element.elementId] = element.bounds
            previousExpansions[element.elementId] = element.currentExpansionProgress
        }
    }

    fun unregisterElement(elementId: String) {
        synchronized(lock) {
            val removed = elements.remove(elementId)
            previousBounds.remove(elementId)
            previousExpansions.remove(elementId)
            if (removed != null) {
                enqueueEventLocked(InterfaceChangeEvent.ElementDisappeared(elementId, removed.bounds))
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            elements.clear()
            previousBounds.clear()
            previousExpansions.clear()
            recentEvents.clear()
        }
    }

    fun getElement(elementId: String): InteractiveElementData? = synchronized(lock) { elements[elementId] }

    fun getAllElements(): List<InteractiveElementData> = synchronized(lock) { elements.values.toList() }

    fun getSafeInteractiveElements(): List<InteractiveElementData> = synchronized(lock) {
        elements.values.filter { it.isInteractive && it.isSafeForAutonomousPlay }
    }

    fun getPullableOrExpandableElements(): List<InteractiveElementData> = synchronized(lock) {
        elements.values.filter {
            it.isInteractive && it.isSafeForAutonomousPlay && (it.isPullable || it.isExpandable)
        }
    }

    fun getSittableElements(): List<InteractiveElementData> = synchronized(lock) {
        elements.values.filter { it.isSafeForAutonomousPlay && it.isSittable }
    }

    fun findNearestReachable(
        x: Float,
        y: Float,
        maxRadiusPx: Float = 180f,
        predicate: (InteractiveElementData) -> Boolean = { it.isSafeForAutonomousPlay && it.isInteractive }
    ): InteractiveElementData? {
        val snapshot = synchronized(lock) { elements.values.filter(predicate) }
        return snapshot.mapNotNull { el ->
            val cx = x.coerceIn(el.bounds.left, el.bounds.right)
            val cy = y.coerceIn(el.bounds.top, el.bounds.bottom)
            val dist = hypot(cx - x, cy - y)
            if (dist <= maxRadiusPx) el to dist else null
        }.minByOrNull { it.second }?.first
    }

    fun drainRecentEvents(): List<InterfaceChangeEvent> = synchronized(lock) {
        if (recentEvents.isEmpty()) return emptyList()
        val list = recentEvents.toList()
        recentEvents.clear()
        list
    }

    private fun enqueueEventLocked(event: InterfaceChangeEvent) {
        if (recentEvents.size >= 16) {
            recentEvents.removeFirst()
        }
        recentEvents.addLast(event)
    }

    companion object {
        val instance = InteractiveElementRegistry()
    }
}

/**
 * Registers an existing Compose UI component with [InteractiveElementRegistry] in root coordinates,
 * updating seamlessly across layout/scroll changes without altering UI layout or touch handling.
 */
fun Modifier.registerInteractiveElement(
    elementId: String,
    isInteractive: Boolean = true,
    isGrabbable: Boolean = false,
    isPushable: Boolean = false,
    isPullable: Boolean = false,
    isExpandable: Boolean = false,
    isMovable: Boolean = false,
    isSittable: Boolean = true,
    anchors: List<InteractionAnchor> = emptyList(),
    responseType: InteractiveResponseType = InteractiveResponseType.NONE,
    physicsProfile: InteractionPhysicsProfile = InteractionPhysicsProfile(),
    expansionProgress: Float = 0f,
    isSafeForAutonomousPlay: Boolean = true,
    enabled: Boolean = true,
    registry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
    onSafeTap: (() -> Unit)? = null
): Modifier = composed {
    if (!enabled) return@composed this

    DisposableEffect(elementId, registry) {
        onDispose {
            registry.unregisterElement(elementId)
        }
    }

    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rect = coords.boundsInRoot()
            if (rect.width > 1f && rect.height > 1f) {
                registry.registerElement(
                    InteractiveElementData(
                        elementId = elementId,
                        bounds = rect,
                        isInteractive = isInteractive,
                        isGrabbable = isGrabbable,
                        isPushable = isPushable,
                        isPullable = isPullable,
                        isExpandable = isExpandable,
                        isMovable = isMovable,
                        isSittable = isSittable,
                        anchors = anchors,
                        responseType = responseType,
                        physicsProfile = physicsProfile,
                        userHasPriority = true,
                        isSafeForAutonomousPlay = isSafeForAutonomousPlay,
                        currentExpansionProgress = expansionProgress,
                        onSafeTap = onSafeTap
                    )
                )
            }
        }
    }
}
