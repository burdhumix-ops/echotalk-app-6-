package co.znxdnd.echotalk.companion.interaction

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.awareness.EnvironmentalAdaptationController
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.ObjectInteractionController
import co.znxdnd.echotalk.companion.physics.ObjectRegistry
import co.znxdnd.echotalk.companion.physics.PhysicalObject
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import kotlin.math.abs
import kotlin.math.hypot

enum class OpportunityKind {
    PULL_BOTTOM_BAR,
    GRAB_UI_EDGE,
    STAND_ON_ELEMENT,
    SAFE_UI_NUDGE,
    PEEK_UI_CORNER,
    EXPLORE_SURFACE,
    CLIMB_SURFACE,
    PLAY_PHYSICAL_OBJECT,
    CARRY_OBJECT,
    WATCH_CHANGED_ELEMENT
}

data class InteractionOpportunity(
    val id: String,
    val targetId: String,
    val kind: OpportunityKind,
    val targetPoint: Offset,
    val baseScore: Float,
    val anchor: InteractionAnchor? = null,
    val physicalObject: PhysicalObject? = null,
    val surface: SurfaceData? = null
)

data class InteractionResult(
    val opportunityId: String,
    val targetId: String,
    val kind: OpportunityKind,
    val succeeded: Boolean,
    val cancelledByUser: Boolean = false,
    val reason: String = ""
)

class InteractionEligibility {
    fun isElementEligible(
        element: InteractiveElementData,
        characterX: Float,
        characterY: Float,
        priorityManager: InteractionPriorityManager,
        adaptationController: EnvironmentalAdaptationController
    ): Boolean {
        if (!characterX.isFinite() || !characterY.isFinite()) return false
        if (!KinematicsSanitizer.isValidRect(element.bounds, minSizePx = 2f)) return false
        if (!element.isInteractive || !element.isSafeForAutonomousPlay) return false
        if (!priorityManager.isAutonomousInteractionAllowed(element.elementId)) return false
        return adaptationController.reachabilityEvaluator.isReachable(characterX, characterY, element.bounds)
    }

    fun isObjectEligible(obj: PhysicalObject, characterX: Float, characterY: Float): Boolean {
        if (!obj.x.isFinite() || !obj.y.isFinite() || !characterX.isFinite() || !characterY.isFinite()) return false
        if (!obj.canPush && !obj.canPull && !obj.canPickup) return false
        return hypot(obj.x - characterX, obj.y - characterY) <= 280f
    }
}

class InteractionCooldown {
    private val lock = Any()
    private val cooldownUntilMs = linkedMapOf<String, Long>()

    fun setCooldown(targetId: String, durationMs: Long, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            cooldownUntilMs[targetId] = nowMs + durationMs.coerceAtLeast(0L)
            pruneExpiredLocked(nowMs)
        }
    }

    fun isCoolingDown(targetId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(lock) {
            val until = cooldownUntilMs[targetId] ?: return false
            if (nowMs >= until) {
                cooldownUntilMs.remove(targetId)
                return false
            }
            return true
        }
    }

    fun exportMap(): Map<String, Long> = synchronized(lock) { cooldownUntilMs.toMap() }

    fun restoreMap(saved: Map<String, Long>) {
        synchronized(lock) {
            cooldownUntilMs.clear()
            cooldownUntilMs.putAll(saved)
        }
    }

    fun clear() = synchronized(lock) { cooldownUntilMs.clear() }

    private fun pruneExpiredLocked(nowMs: Long) {
        val it = cooldownUntilMs.entries.iterator()
        while (it.hasNext()) {
            if (nowMs >= it.next().value) it.remove()
        }
    }
}

class InteractionPlanner {
    fun executeOpportunity(
        opportunity: InteractionOpportunity,
        characterX: Float,
        characterY: Float,
        uiInteractionController: UIInteractionController,
        objectRegistry: ObjectRegistry,
        objectInteractionController: ObjectInteractionController,
        interactiveRegistry: InteractiveElementRegistry,
        cooldown: InteractionCooldown,
        nowMs: Long = System.currentTimeMillis()
    ): InteractionResult {
        when (opportunity.kind) {
            OpportunityKind.PULL_BOTTOM_BAR,
            OpportunityKind.GRAB_UI_EDGE,
            OpportunityKind.SAFE_UI_NUDGE,
            OpportunityKind.PEEK_UI_CORNER -> {
                val pullDir = if (opportunity.targetPoint.x >= characterX) 1f else -1f
                val preferredRole = when (opportunity.kind) {
                    OpportunityKind.PULL_BOTTOM_BAR -> AnchorRole.PULL_HANDLE
                    OpportunityKind.GRAB_UI_EDGE -> AnchorRole.HANG_EDGE
                    OpportunityKind.PEEK_UI_CORNER -> AnchorRole.PEEK_CORNER
                    else -> opportunity.anchor?.role ?: AnchorRole.PULL_HANDLE
                }
                val duration = if (opportunity.kind == OpportunityKind.PULL_BOTTOM_BAR) 1.4f else 1.15f
                val started = uiInteractionController.startPullInteraction(
                    elementId = opportunity.targetId,
                    preferredAnchorRole = preferredRole,
                    pullDirectionX = pullDir,
                    durationSec = duration,
                    interactiveRegistry = interactiveRegistry,
                    nowMs = nowMs
                )
                if (started) {
                    cooldown.setCooldown(opportunity.targetId, 11_000L, nowMs)
                }
                return InteractionResult(
                    opportunityId = opportunity.id,
                    targetId = opportunity.targetId,
                    kind = opportunity.kind,
                    succeeded = started,
                    reason = if (started) "pull_focus" else "surface_unreachable"
                )
            }
            OpportunityKind.PLAY_PHYSICAL_OBJECT -> {
                val obj = opportunity.physicalObject ?: objectRegistry.getObject(opportunity.targetId)
                if (obj != null && abs(obj.x - characterX) <= 78f) {
                    val pushDir = if (obj.x >= characterX) 190f else -190f
                    val pushed = objectInteractionController.pushObject(obj, pushImpulseX = pushDir, liftImpulseY = -175f)
                    if (pushed) cooldown.setCooldown(obj.id, 7_500L, nowMs)
                    return InteractionResult(
                        opportunityId = opportunity.id,
                        targetId = obj.id,
                        kind = opportunity.kind,
                        succeeded = pushed,
                        reason = if (pushed) "object_play_success" else "surface_unreachable"
                    )
                }
                return InteractionResult(
                    opportunityId = opportunity.id,
                    targetId = opportunity.targetId,
                    kind = opportunity.kind,
                    succeeded = false,
                    reason = "approach_needed"
                )
            }
            OpportunityKind.CARRY_OBJECT -> {
                val obj = opportunity.physicalObject ?: objectRegistry.getObject(opportunity.targetId)
                val picked = if (obj != null) objectInteractionController.pickUpObject(obj, characterX, characterY) else false
                if (picked) cooldown.setCooldown(opportunity.targetId, 9_500L, nowMs)
                return InteractionResult(
                    opportunityId = opportunity.id,
                    targetId = opportunity.targetId,
                    kind = opportunity.kind,
                    succeeded = picked,
                    reason = if (picked) "object_play_success" else "approach_needed"
                )
            }
            else -> {
                cooldown.setCooldown(opportunity.targetId, 8_000L, nowMs)
                return InteractionResult(
                    opportunityId = opportunity.id,
                    targetId = opportunity.targetId,
                    kind = opportunity.kind,
                    succeeded = true,
                    reason = "routine_completed"
                )
            }
        }
    }
}

/**
 * Discovers safe interaction opportunities across [InteractiveElementRegistry],
 * [SurfaceRegistry], and [ObjectRegistry] without ever triggering navigation, deletion,
 * account settings, or purchases.
 */
class InteractionDiscoveryEngine(
    val eligibility: InteractionEligibility = InteractionEligibility(),
    val cooldown: InteractionCooldown = InteractionCooldown(),
    val planner: InteractionPlanner = InteractionPlanner()
) {
    fun discoverOpportunities(
        characterX: Float,
        characterY: Float,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
        surfaceRegistry: SurfaceRegistry = SurfaceRegistry.instance,
        objectRegistry: ObjectRegistry = ObjectRegistry.instance,
        priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance,
        adaptationController: EnvironmentalAdaptationController = EnvironmentalAdaptationController(),
        nowMs: Long = System.currentTimeMillis()
    ): List<InteractionOpportunity> {
        if (!priorityManager.isAutonomousInteractionAllowed(nowMs = nowMs)) return emptyList()
        val found = mutableListOf<InteractionOpportunity>()

        // 1. Safe registered UI elements (bottom bar, profile cards, DM boxes, text bubbles, etc.)
        for (el in interactiveRegistry.getSafeInteractiveElements()) {
            if (cooldown.isCoolingDown(el.elementId, nowMs)) continue
            if (!eligibility.isElementEligible(el, characterX, characterY, priorityManager, adaptationController)) continue

            if (el.isExpandable || el.isPullable) {
                val anchor = el.anchors.firstOrNull { it.role == AnchorRole.PULL_HANDLE }
                    ?: el.anchors.firstOrNull()
                val pt = anchor?.worldPosition(el.bounds) ?: el.bounds.center
                val isBottomBar = el.elementId == ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID
                found += InteractionOpportunity(
                    id = "opp_pull_${el.elementId}",
                    targetId = el.elementId,
                    kind = if (isBottomBar) OpportunityKind.PULL_BOTTOM_BAR else OpportunityKind.SAFE_UI_NUDGE,
                    targetPoint = pt,
                    baseScore = if (isBottomBar) 1.15f else 0.96f,
                    anchor = anchor
                )
            }
            if (el.isGrabbable) {
                val grabAnchor = el.anchors.firstOrNull { it.role == AnchorRole.HANG_EDGE }
                    ?: el.anchors.firstOrNull { it.role == AnchorRole.PEEK_CORNER }
                val pt = grabAnchor?.worldPosition(el.bounds) ?: el.bounds.topCenter
                found += InteractionOpportunity(
                    id = "opp_grab_${el.elementId}",
                    targetId = el.elementId,
                    kind = OpportunityKind.GRAB_UI_EDGE,
                    targetPoint = pt,
                    baseScore = 0.94f,
                    anchor = grabAnchor
                )
            }
            if (el.isSittable) {
                val sitAnchor = el.anchors.firstOrNull { it.role == AnchorRole.SIT_SPOT }
                found += InteractionOpportunity(
                    id = "opp_stand_${el.elementId}",
                    targetId = el.elementId,
                    kind = OpportunityKind.STAND_ON_ELEMENT,
                    targetPoint = sitAnchor?.worldPosition(el.bounds) ?: Offset(el.bounds.center.x, el.bounds.top),
                    baseScore = 0.88f,
                    anchor = sitAnchor
                )
            }
            if (!el.isExpandable && !el.isPullable && !el.isGrabbable) {
                val peekAnchor = el.anchors.firstOrNull { it.role == AnchorRole.PEEK_CORNER }
                found += InteractionOpportunity(
                    id = "opp_peek_${el.elementId}",
                    targetId = el.elementId,
                    kind = OpportunityKind.PEEK_UI_CORNER,
                    targetPoint = peekAnchor?.worldPosition(el.bounds) ?: el.bounds.topCenter,
                    baseScore = 0.72f,
                    anchor = peekAnchor
                )
            }
        }

        // 2. Registered lightweight physical objects
        for (obj in objectRegistry.getAllObjects()) {
            if (cooldown.isCoolingDown(obj.id, nowMs)) continue
            if (!eligibility.isObjectEligible(obj, characterX, characterY)) continue
            found += InteractionOpportunity(
                id = "opp_obj_${obj.id}",
                targetId = obj.id,
                kind = OpportunityKind.PLAY_PHYSICAL_OBJECT,
                targetPoint = Offset(obj.x, obj.y),
                baseScore = 1.05f,
                physicalObject = obj
            )
        }

        // 3. Explorable walkable & climbable surfaces
        for (surface in surfaceRegistry.getWalkableSurfaces()) {
            if (cooldown.isCoolingDown(surface.id, nowMs)) continue
            if (!KinematicsSanitizer.isValidRect(surface.bounds, minSizePx = 52f)) continue
            if (adaptationController.reachabilityEvaluator.isReachable(characterX, characterY, surface.bounds)) {
                found += InteractionOpportunity(
                    id = "opp_surface_${surface.id}",
                    targetId = surface.id,
                    kind = if (surface.isClimbable) OpportunityKind.CLIMB_SURFACE else OpportunityKind.EXPLORE_SURFACE,
                    targetPoint = Offset(surface.bounds.center.x, surface.bounds.top),
                    baseScore = if (surface.isClimbable) 0.75f else 0.68f,
                    surface = surface
                )
            }
        }

        return found.sortedByDescending { it.baseScore }
    }
}
