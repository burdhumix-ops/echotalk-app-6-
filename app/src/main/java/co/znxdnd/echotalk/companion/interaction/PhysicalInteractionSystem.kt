package co.znxdnd.echotalk.companion.interaction

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Physical grip point on a live UI component or object.
 */
data class GripPoint(
    val elementId: String,
    val anchor: InteractionAnchor,
    val worldPosition: Offset,
    val surfaceFriction: Float = 0.78f,
    val wristOrientationDeg: Float = 0f,
    val isOverhead: Boolean = false
)

/**
 * Computes grip hold capacity, fatigue rate, and slip breakaway thresholds.
 */
class GripStrengthModel {
    fun evaluateHoldCapacity(
        friction: Float,
        staminaRatio: Float = 1f,
        tensionRatio: Float = 0f
    ): Float {
        val safeFric = KinematicsSanitizer.sanitizeFloat(friction, 0.75f, 0.15f, 1.0f)
        val safeStam = KinematicsSanitizer.sanitizeFloat(staminaRatio, 1f, 0f, 1f)
        val strainPenalty = (tensionRatio - 0.85f).coerceAtLeast(0f) * 0.6f
        return (safeFric * (0.55f + 0.45f * safeStam) - strainPenalty).coerceIn(0f, 1f)
    }

    fun isSlipTriggered(holdCapacity: Float, appliedForceMagnitude: Float): Boolean {
        if (holdCapacity <= 0.08f) return true
        val normalizedLoad = (appliedForceMagnitude / 14_500f).coerceIn(0f, 1.5f)
        return normalizedLoad > holdCapacity * 1.45f
    }
}

data class ReachabilityResult(
    val isReachable: Boolean,
    val requiresApproach: Boolean = false,
    val shoulderWorldPos: Offset = Offset.Zero,
    val distancePx: Float = 0f,
    val wristOrientationDeg: Float = 0f,
    val reason: String = "ok"
)

/**
 * Evaluates reachability from shoulder joints to real UI anchor bounds, rejecting
 * targets occluded by unrelated solid walls or beyond ergonomic vertical bounds.
 */
class ReachabilitySolver {
    fun evaluateReach(
        characterX: Float,
        characterY: Float,
        targetId: String,
        targetAnchorPos: Offset,
        body: CollisionBody,
        surfaceRegistry: SurfaceRegistry
    ): ReachabilityResult {
        if (!characterX.isFinite() || !characterY.isFinite() || !targetAnchorPos.x.isFinite() || !targetAnchorPos.y.isFinite()) {
            return ReachabilityResult(isReachable = false, reason = "invalid_coordinates")
        }
        val dx = targetAnchorPos.x - characterX
        val shoulderX = characterX + (if (dx >= 0f) 10f else -10f)
        val shoulderY = characterY - body.height * 0.56f
        val shoulderPos = Offset(shoulderX, shoulderY)
        val dist = hypot(targetAnchorPos.x - shoulderX, targetAnchorPos.y - shoulderY)
        val armReachThreshold = body.handSpanX + body.handReachMargin + 22f
        val wristDeg = KinematicsSanitizer.sanitizeFloat(
            Math.toDegrees(atan2((targetAnchorPos.y - shoulderY).toDouble(), (targetAnchorPos.x - shoulderX).toDouble())).toFloat(),
            0f, -180f, 180f
        )

        // Check if unrelated solid wall blocks intermediate line-of-sight between shoulder and grip point
        val solids = surfaceRegistry.getSolidSurfaces().filter { it.id != targetId && !it.isOneWay }
        for (sample in 1..8) {
            val t = sample / 9f
            val px = shoulderX + (targetAnchorPos.x - shoulderX) * t
            val py = shoulderY + (targetAnchorPos.y - shoulderY) * t
            if (solids.any { it.bounds.contains(Offset(px, py)) }) {
                return ReachabilityResult(
                    isReachable = false,
                    shoulderWorldPos = shoulderPos,
                    distancePx = dist,
                    wristOrientationDeg = wristDeg,
                    reason = "occluded_by_solid_surface"
                )
            }
        }

        val verticalTooHigh = abs(targetAnchorPos.y - shoulderY) > armReachThreshold * 2.4f
        if (verticalTooHigh) {
            return ReachabilityResult(
                isReachable = false,
                shoulderWorldPos = shoulderPos,
                distancePx = dist,
                wristOrientationDeg = wristDeg,
                reason = "vertical_unreachable"
            )
        }

        val withinGrabRadius = abs(dx) <= armReachThreshold * 0.88f && dist <= armReachThreshold + 24f
        return ReachabilityResult(
            isReachable = true,
            requiresApproach = !withinGrabRadius,
            shoulderWorldPos = shoulderPos,
            distancePx = dist,
            wristOrientationDeg = wristDeg,
            reason = if (withinGrabRadius) "in_reach" else "approach_needed"
        )
    }
}

/**
 * Verifies real physical contact before locking a [GrabConstraint].
 */
class ContactResolver {
    fun canEstablishGrip(
        targetId: String,
        armReachProgress: Float,
        handPos: Offset,
        anchorPos: Offset,
        grabReachThreshold: Float,
        contact: ContactResult
    ): Boolean {
        if (armReachProgress < 0.96f) return false
        val handToAnchorDist = hypot(anchorPos.x - handPos.x, anchorPos.y - handPos.y)
        val colliderMatched = contact.leftHandGrabbable?.id == targetId ||
            contact.rightHandGrabbable?.id == targetId ||
            contact.standingSurface?.id == targetId
        return colliderMatched || handToAnchorDist <= grabReachThreshold * 0.35f ||
            hypot(anchorPos.x - handPos.x, anchorPos.y - handPos.y) <= 14f
    }
}

data class PullActionResult(
    val appliedTargetForce: InteractionForce,
    val characterReactionForceX: Float,
    val characterReactionForceY: Float,
    val counterbalanceLeanDeg: Float,
    val elasticState: ElasticElementRuntimeState
)

/**
 * Applies pulling force to an interactive UI element and calculates the equal-and-opposite
 * reaction force & counterbalance lean acting on the character's physical body.
 */
class PullForceController(
    private val elasticController: ElasticInteractionController
) {
    fun applyPull(
        element: InteractiveElementData,
        pullDirectionSign: Float,
        characterVelocityX: Float,
        gripStrengthRatio: Float,
        dtSec: Float
    ): PullActionResult {
        val strengthScale = gripStrengthRatio.coerceIn(0.35f, 1.0f)
        val pullForce = InteractionForce.computePullForce(
            pullDirectionX = pullDirectionSign,
            pullDirectionY = -0.1f,
            characterVelocityX = characterVelocityX,
            pullStrength = 9600f * strengthScale,
            mass = element.physicsProfile.mass
        )
        val elastic = elasticController.applyForce(
            elementId = element.elementId,
            force = pullForce,
            dtSec = dtSec,
            profile = element.physicsProfile
        )
        // Reaction force opposes the pull effort and feeds subtle physical resistance into PhysicsEngine
        val resistanceFactor = (0.018f + elastic.expansionProgress * 0.032f) * element.physicsProfile.mass.coerceIn(0.5f, 3f)
        val reactionFx = KinematicsSanitizer.sanitizeFloat(-pullForce.forceX * resistanceFactor, 0f, -650f, 650f)
        val reactionFy = KinematicsSanitizer.sanitizeFloat(-pullForce.forceY * resistanceFactor * 0.5f, 0f, -200f, 200f)
        val counterbalanceLean = -pullDirectionSign * (8f + elastic.expansionProgress * 12f)
        return PullActionResult(
            appliedTargetForce = pullForce,
            characterReactionForceX = reactionFx,
            characterReactionForceY = reactionFy,
            counterbalanceLeanDeg = counterbalanceLean,
            elasticState = elastic
        )
    }
}

/**
 * Cleanly transitions an active grab into elastic release or user-override cancellation.
 */
class ReleaseController(
    private val elasticController: ElasticInteractionController
) {
    fun release(targetId: String?, cancelledByUser: Boolean, activePullElapsedSec: Float): Pair<String, String?> {
        if (targetId != null) {
            if (cancelledByUser) {
                elasticController.cancelImmediate(targetId)
                return "user_override" to "cancelled_by_user"
            } else {
                elasticController.release(targetId)
                return if (activePullElapsedSec >= 0.45f) {
                    "pull_success" to null
                } else {
                    "surface_unreachable" to "surface_unreachable"
                }
            }
        }
        return if (cancelledByUser) "user_override" to "cancelled_by_user" else "surface_unreachable" to "surface_unreachable"
    }
}

/**
 * Facade coordinating [ReachabilitySolver], [ContactResolver], [GripStrengthModel],
 * [PullForceController], and [ReleaseController].
 */
class InteractionForceManager(
    val elasticController: ElasticInteractionController,
    val reachabilitySolver: ReachabilitySolver = ReachabilitySolver(),
    val contactResolver: ContactResolver = ContactResolver(),
    val gripStrengthModel: GripStrengthModel = GripStrengthModel(),
    val pullForceController: PullForceController = PullForceController(elasticController),
    val releaseController: ReleaseController = ReleaseController(elasticController)
) {
    fun computeMaxReachRadius(body: CollisionBody): Float = body.handSpanX + body.handReachMargin + 22f

    fun buildGripPoint(
        element: InteractiveElementData,
        anchor: InteractionAnchor,
        reach: ReachabilityResult
    ): GripPoint = GripPoint(
        elementId = element.elementId,
        anchor = anchor,
        worldPosition = anchor.worldPosition(element.bounds),
        surfaceFriction = (element.physicsProfile.springDamping / 22f).coerceIn(0.55f, 0.98f),
        wristOrientationDeg = reach.wristOrientationDeg,
        isOverhead = reach.shoulderWorldPos.y > anchor.worldPosition(element.bounds).y + 12f
    )
}
