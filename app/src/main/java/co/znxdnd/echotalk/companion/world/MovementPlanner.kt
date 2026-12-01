package co.znxdnd.echotalk.companion.world

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.physics.ClimbingPathPlanner
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.ScrollDecisionResult
import co.znxdnd.echotalk.companion.physics.ScrollPhysicsMath
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.SurfaceType
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.sign

enum class MoveStepKind {
    WALK,
    HOP,
    CLIMB,
    DROP_TO_PLATFORM
}

data class PlannedMoveStep(
    val kind: MoveStepKind,
    val targetPoint: Offset,
    val targetSurfaceId: String? = null,
    val requiresClimbing: Boolean = false
)

data class MovementPlan(
    val isFeasible: Boolean,
    val steps: List<PlannedMoveStep> = emptyList(),
    val recommendedDirectionX: Float = 0f,
    val recommendedDirectionY: Float = 0f,
    val requiresClimb: Boolean = false,
    val reason: String = "ok"
)

/**
 * Spatial path and feasibility planner evaluating real [SurfaceRegistry] geometry:
 * rejects destinations blocked by solid non-climbable obstacles or out-of-reach vertical gaps,
 * rather than letting the companion walk blindly into walls or fabricate fake holds.
 */
class MovementPlanner(
    private val climbPlanner: ClimbingPathPlanner = ClimbingPathPlanner()
) {
    fun planMoveTo(
        startX: Float,
        startY: Float,
        targetX: Float,
        targetY: Float,
        viewportW: Float,
        viewportH: Float,
        body: CollisionBody,
        surfaceRegistry: SurfaceRegistry,
        allowClimbing: Boolean = true
    ): MovementPlan {
        if (!startX.isFinite() || !startY.isFinite() || !targetX.isFinite() || !targetY.isFinite()) {
            return MovementPlan(isFeasible = false, reason = "invalid_coordinates")
        }
        val safeW = KinematicsSanitizer.sanitizeFloat(viewportW, 420f, 60f, 10_000f)
        val safeH = KinematicsSanitizer.sanitizeFloat(viewportH, 860f, 60f, 10_000f)
        if (targetX < -16f || targetX > safeW + 16f || targetY < 8f || targetY > safeH + 16f) {
            return MovementPlan(isFeasible = false, reason = "out_of_bounds")
        }

        val solids = surfaceRegistry.getSolidSurfaces().filter {
            !it.isOneWay && it.material.surfaceType != SurfaceType.DECORATIVE
        }

        // Check torso-height line of sight for blocking solid obstacles between startX and targetX
        val torsoY = startY - body.height * 0.45f
        val blockingWall = (1..8).firstNotNullOfOrNull { step ->
            val t = step / 9f
            val px = startX + (targetX - startX) * t
            solids.firstOrNull { surf ->
                surf.bounds.contains(Offset(px, torsoY)) &&
                    !surf.bounds.contains(Offset(startX, startY)) &&
                    !surf.bounds.contains(Offset(targetX, targetY - 2f))
            }
        }
        if (blockingWall != null) {
            val wallHeightAboveFeet = startY - blockingWall.bounds.top
            val canHopOverWall = wallHeightAboveFeet in 0f..56f && targetY <= blockingWall.bounds.top + 8f
            val canClimbWall = allowClimbing && blockingWall.isClimbable &&
                climbPlanner.planClimbPath(startX, startY, -1f, body, surfaceRegistry).isFeasible
            if (!canHopOverWall && !canClimbWall) {
                return MovementPlan(isFeasible = false, reason = "blocked_by_solid_wall")
            }
        }

        // Check vertical elevation delta: reject impossible jumps/climbs with no intermediate holds
        val verticalRise = startY - targetY
        if (verticalRise > 58f) {
            val climbPlan = if (allowClimbing) {
                climbPlanner.planClimbPath(startX, startY, -1f, body, surfaceRegistry)
            } else {
                null
            }
            val hasSteppingPlatform = surfaceRegistry.getWalkableSurfaces().any { surf ->
                val midRise = startY - surf.bounds.top
                midRise in 12f..58f &&
                    abs(surf.bounds.center.x - startX) <= 180f &&
                    (surf.bounds.top - targetY) <= 68f
            }
            val climbableTarget = surfaceRegistry.getClimbableSurfaces().firstOrNull { surf ->
                targetX in (surf.bounds.left - 32f)..(surf.bounds.right + 32f) &&
                    surf.bounds.bottom >= startY - 64f
            }
            if ((climbPlan == null || !climbPlan.isFeasible) && !hasSteppingPlatform && climbableTarget == null) {
                return MovementPlan(isFeasible = false, reason = "unreachable_height")
            }
        }

        val dx = targetX - startX
        val dirX = if (abs(dx) > 4f) sign(dx) else 0f
        val requiresClimb = verticalRise > 54f
        val stepKind = when {
            requiresClimb -> MoveStepKind.CLIMB
            verticalRise > 22f -> MoveStepKind.HOP
            targetY - startY > 28f -> MoveStepKind.DROP_TO_PLATFORM
            else -> MoveStepKind.WALK
        }
        return MovementPlan(
            isFeasible = true,
            steps = listOf(
                PlannedMoveStep(
                    kind = stepKind,
                    targetPoint = Offset(targetX, targetY),
                    requiresClimbing = requiresClimb
                )
            ),
            recommendedDirectionX = dirX,
            recommendedDirectionY = if (requiresClimb || verticalRise > 34f) -1f else 0f,
            requiresClimb = requiresClimb,
            reason = "ok"
        )
    }

    fun planKeepUpMove(
        characterX: Float,
        characterY: Float,
        viewportTop: Float,
        viewportBottom: Float,
        currentSurface: SurfaceData?,
        isGrounded: Boolean,
        isClimbingOrHanging: Boolean,
        surfaceRegistry: SurfaceRegistry,
        staminaRatio: Float,
        energyLevel: Float,
        baseClimbSpeedPx: Float = 60f
    ): ScrollDecisionResult {
        return ScrollPhysicsMath.planScrollKeepUp(
            characterX = characterX,
            characterY = characterY,
            viewportTop = viewportTop,
            viewportBottom = viewportBottom,
            currentSurface = currentSurface,
            isGrounded = isGrounded,
            isClimbingOrHanging = isClimbingOrHanging,
            candidates = surfaceRegistry.getAllSurfaces(),
            surfaceMotions = surfaceRegistry.getAllSurfaceMotions(),
            staminaRatio = staminaRatio,
            energyLevel = energyLevel,
            baseClimbSpeedPx = baseClimbSpeedPx
        )
    }
}
