package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Validated surface hold discovered from live UI geometry ([SurfaceRegistry]).
 */
data class ClimbTarget(
    val surfaceId: String,
    val surface: SurfaceData,
    val gripPointWorld: Offset,
    val footSupportPointWorld: Offset? = null,
    val isTopEdge: Boolean = false,
    val isSideEdge: Boolean = false,
    val isReachable: Boolean = true,
    val suitScore: Float = 0.8f
)

/**
 * Tracks independent limb-by-limb surface contact state during climbing & hanging.
 */
data class ClimbContactState(
    val leftHandTarget: Offset? = null,
    val rightHandTarget: Offset? = null,
    val leftHandContact: Offset? = null,
    val rightHandContact: Offset? = null,
    val leftFootContact: Offset? = null,
    val rightFootContact: Offset? = null,
    val leftHandLocked: Boolean = false,
    val rightHandLocked: Boolean = false,
    val leftFootLocked: Boolean = false,
    val rightFootLocked: Boolean = false,
    val leftHandGripStrength: Float = 1f,
    val rightHandGripStrength: Float = 1f,
    val activeLimbTransition: String = "NONE", // LEFT_HAND, RIGHT_HAND, LEFT_FOOT, RIGHT_FOOT, NONE
    val limbTransitionProgress: Float = 1f
) {
    val activeHandSupportCount: Int
        get() = (if (leftHandLocked) 1 else 0) + (if (rightHandLocked) 1 else 0)

    val activeFootSupportCount: Int
        get() = (if (leftFootLocked) 1 else 0) + (if (rightFootLocked) 1 else 0)

    val totalSupportContacts: Int
        get() = activeHandSupportCount + activeFootSupportCount

    val isSupportStable: Boolean
        get() = (leftHandLocked && rightHandLocked) || (activeHandSupportCount >= 1 && activeFootSupportCount >= 1)
}

/**
 * Distributes the character's weight across active gripping hands and bracing feet, shifting CoM
 * toward the load-bearing side before releasing an unloaded limb to reach the next hold.
 */
data class BodyWeightDistribution(
    val leftHandLoadFraction: Float = 0.5f,
    val rightHandLoadFraction: Float = 0.5f,
    val footSupportLoadFraction: Float = 0f,
    val comShiftX: Float = 0f,
    val comShiftY: Float = 0f,
    val supportCenterWorldX: Float = 0f
) {
    companion object {
        fun compute(contact: ClimbContactState, characterX: Float): BodyWeightDistribution {
            val lHandW = if (contact.leftHandLocked) 1.0f else 0.0f
            val rHandW = if (contact.rightHandLocked) 1.0f else 0.0f
            val feetW = (if (contact.leftFootLocked) 0.55f else 0f) + (if (contact.rightFootLocked) 0.55f else 0f)
            val totalW = (lHandW + rHandW + feetW).coerceAtLeast(0.01f)

            val lHandFrac = lHandW / totalW
            val rHandFrac = rHandW / totalW
            val footFrac = feetW / totalW

            var weightedX = 0f
            var weightSum = 0f
            contact.leftHandContact?.takeIf { contact.leftHandLocked }?.let {
                weightedX += it.x * lHandFrac
                weightSum += lHandFrac
            }
            contact.rightHandContact?.takeIf { contact.rightHandLocked }?.let {
                weightedX += it.x * rHandFrac
                weightSum += rHandFrac
            }
            contact.leftFootContact?.takeIf { contact.leftFootLocked }?.let {
                weightedX += it.x * (footFrac * 0.5f)
                weightSum += footFrac * 0.5f
            }
            contact.rightFootContact?.takeIf { contact.rightFootLocked }?.let {
                weightedX += it.x * (footFrac * 0.5f)
                weightSum += footFrac * 0.5f
            }

            val supportCenter = if (weightSum > 0.01f) weightedX / weightSum else characterX
            val comShift = KinematicsSanitizer.sanitizeFloat(supportCenter - characterX, 0f, -14f, 14f)
            return BodyWeightDistribution(
                leftHandLoadFraction = lHandFrac,
                rightHandLoadFraction = rHandFrac,
                footSupportLoadFraction = footFrac,
                comShiftX = comShift,
                comShiftY = if (footFrac > 0.2f) 1.5f else -2.0f,
                supportCenterWorldX = supportCenter
            )
        }
    }
}

data class ClimbForceResult(
    val appliedPullForceX: Float = 0f,
    val appliedPullForceY: Float = 0f, // upward pull is negative Y
    val gravityForceY: Float = 980f,   // downward gravity is positive Y
    val netForceX: Float = 0f,
    val netForceY: Float = 0f,
    val canOvercomeWeight: Boolean = true,
    val effortRatio: Float = 0.5f,     // 0..1 muscle strain -> visible exertion lean & tremor
    val speedMultiplier: Float = 1.0f
)

/**
 * Solves climbing acceleration & motion strictly from pulling force vs body weight & friction.
 * If applied upward pull + foot push-off does not exceed gravity (`bodyMass * gravity`),
 * upward lift slows, stalls, or slips rather than moving magically at constant speed.
 */
class ClimbForceSolver(
    private val maxArmPullAcceleration: Float = 1380f, // upward pull capacity (px/s^2 per unit mass)
    private val legPushAssistAcceleration: Float = 460f
) {
    fun solveClimbForces(
        bodyMass: Float,
        gravity: Float,
        gripSuitability: Float,
        staminaRatio: Float,
        contact: ClimbContactState,
        desiredMoveX: Float,
        desiredMoveY: Float,
        isPullingUpEdge: Boolean,
        isStruggleReducedForce: Boolean = false
    ): ClimbForceResult {
        val m = bodyMass.coerceIn(0.4f, 20f)
        val gForce = m * gravity
        val handFactor = when {
            contact.leftHandLocked && contact.rightHandLocked -> 1.0f
            contact.leftHandLocked || contact.rightHandLocked -> 0.72f
            else -> 0.0f
        }
        val footBoost = if (contact.activeFootSupportCount > 0) legPushAssistAcceleration * 0.5f * contact.activeFootSupportCount else 0f
        val fatigueScale = (0.55f + 0.45f * staminaRatio.coerceIn(0f, 1f))
        val surfaceGrip = gripSuitability.coerceIn(0.25f, 1.0f)

        val capacity = (maxArmPullAcceleration * handFactor * surfaceGrip * fatigueScale + footBoost) *
            (if (isStruggleReducedForce) 0.52f else 1.0f)

        val wantsUp = desiredMoveY < -0.05f || isPullingUpEdge
        val desiredUpFactor = when {
            isPullingUpEdge -> 1.0f
            wantsUp -> abs(desiredMoveY).coerceIn(0.2f, 1.0f)
            else -> 0f
        }

        val pullUpMagnitude = m * (gravity + (capacity - gravity).coerceAtLeast(-gravity * 0.25f) * desiredUpFactor)
        val upwardForceY = if (wantsUp && handFactor > 0f) {
            -pullUpMagnitude.coerceAtMost(m * capacity)
        } else if (handFactor > 0f) {
            // Static hang / support counteracts gravity up to grip limit
            -(gForce * (surfaceGrip * fatigueScale * 1.15f).coerceAtMost(1.0f))
        } else {
            0f
        }

        val netY = upwardForceY + gForce
        val lateralCap = m * (480f * handFactor * surfaceGrip * fatigueScale)
        val appliedX = desiredMoveX.coerceIn(-1f, 1f) * lateralCap
        val canLift = !wantsUp || (-upwardForceY > gForce * 1.01f)
        val effort = ((abs(upwardForceY) / (m * maxArmPullAcceleration).coerceAtLeast(1f)) + (if (!canLift) 0.25f else 0f))
            .coerceIn(0.15f, 1f)

        val speedScale = if (wantsUp && !canLift) {
            0f
        } else if (wantsUp) {
            ((-upwardForceY - gForce) / (m * 420f)).coerceIn(0.22f, 1.25f)
        } else {
            (0.45f + 0.55f * surfaceGrip * fatigueScale).coerceIn(0.25f, 1.1f)
        }

        return ClimbForceResult(
            appliedPullForceX = appliedX,
            appliedPullForceY = upwardForceY,
            gravityForceY = gForce,
            netForceX = appliedX,
            netForceY = netY,
            canOvercomeWeight = canLift,
            effortRatio = effort,
            speedMultiplier = speedScale
        )
    }
}

/**
 * Plans alternating left vs right reachable handholds on real [SurfaceData] geometry.
 */
class HandReachPlanner(private val maxReachRadiusPx: Float = 62f) {
    fun planNextHandHold(
        characterX: Float,
        characterY: Float,
        moveX: Float,
        moveY: Float,
        surface: SurfaceData,
        moveLeftHandNext: Boolean
    ): Offset? {
        val bounds = surface.bounds
        if (!KinematicsSanitizer.isValidRect(bounds, minSizePx = 8f)) return null
        val sideSign = if (moveLeftHandNext) -1f else 1f
        val reachLeadY = when {
            moveY < -0.05f -> -14f
            moveY > 0.05f -> 10f
            else -> -4f
        }
        val reachLeadX = moveX * 14f + sideSign * 13f
        val gripY = (characterY - 38f + reachLeadY).coerceIn(bounds.top, bounds.bottom)
        val gripX = (characterX + reachLeadX).coerceIn(bounds.left + 2f, (bounds.right - 2f).coerceAtLeast(bounds.left + 2f))
        val dist = hypot(gripX - characterX, gripY - (characterY - 34f))
        return if (dist <= maxReachRadiusPx * 1.35f) Offset(gripX, gripY) else null
    }
}

/**
 * Enforces sequential hand transition rules: never releases the load-bearing hand
 * until the reaching hand makes physical contact and locks a stable grip.
 */
class HandGripController {
    var reachNextIsLeft: Boolean = false
        private set
    private var stepReachProgress: Float = 1f
    private var stepAccumPx: Float = 0f

    fun reset(charX: Float, charY: Float, surface: SurfaceData): ClimbContactState {
        reachNextIsLeft = false
        stepReachProgress = 1f
        stepAccumPx = 0f
        val gripY = (charY - 38f).coerceIn(surface.bounds.top, surface.bounds.bottom)
        val lPos = Offset((charX - 13f).coerceIn(surface.bounds.left, surface.bounds.right), gripY)
        val rPos = Offset((charX + 13f).coerceIn(surface.bounds.left, surface.bounds.right), gripY)
        return ClimbContactState(
            leftHandTarget = lPos,
            rightHandTarget = rPos,
            leftHandContact = lPos,
            rightHandContact = rPos,
            leftHandLocked = true,
            rightHandLocked = true,
            leftHandGripStrength = surface.material.gripSuitability,
            rightHandGripStrength = surface.material.gripSuitability,
            activeLimbTransition = "NONE",
            limbTransitionProgress = 1f
        )
    }

    fun stepAlternatingGrips(
        currentState: ClimbContactState,
        dtSec: Float,
        displacementDeltaPx: Float,
        characterX: Float,
        characterY: Float,
        moveX: Float,
        moveY: Float,
        surface: SurfaceData,
        reachPlanner: HandReachPlanner
    ): ClimbContactState {
        val gripBaseY = (characterY - 38f).coerceIn(surface.bounds.top, surface.bounds.bottom)
        val fallbackL = Offset((characterX - 13f).coerceIn(surface.bounds.left, surface.bounds.right), gripBaseY)
        val fallbackR = Offset((characterX + 13f).coerceIn(surface.bounds.left, surface.bounds.right), gripBaseY)

        if (abs(displacementDeltaPx) < 0.08f && stepReachProgress >= 1f) {
            return currentState.copy(
                leftHandContact = (currentState.leftHandContact ?: fallbackL).let {
                    Offset(it.x.coerceIn(surface.bounds.left, surface.bounds.right), it.y.coerceIn(surface.bounds.top, surface.bounds.bottom))
                },
                rightHandContact = (currentState.rightHandContact ?: fallbackR).let {
                    Offset(it.x.coerceIn(surface.bounds.left, surface.bounds.right), it.y.coerceIn(surface.bounds.top, surface.bounds.bottom))
                }
            )
        }

        stepAccumPx += abs(displacementDeltaPx)
        // Trigger alternating hand step every ~14px of actual climb displacement, never releasing both hands
        if (stepReachProgress >= 1f && stepAccumPx >= 14f) {
            val canReleaseTargetHand = if (reachNextIsLeft) currentState.rightHandLocked else currentState.leftHandLocked
            if (canReleaseTargetHand) {
                stepAccumPx = 0f
                val nextTarget = reachPlanner.planNextHandHold(characterX, characterY, moveX, moveY, surface, reachNextIsLeft)
                if (nextTarget != null) {
                    stepReachProgress = 0.05f
                    return if (reachNextIsLeft) {
                        currentState.copy(
                            leftHandTarget = nextTarget,
                            leftHandLocked = false,       // Opposite hand stays locked while left hand reaches!
                            rightHandLocked = true,
                            activeLimbTransition = "LEFT_HAND",
                            limbTransitionProgress = 0.05f
                        )
                    } else {
                        currentState.copy(
                            rightHandTarget = nextTarget,
                            rightHandLocked = false,
                            leftHandLocked = true,
                            activeLimbTransition = "RIGHT_HAND",
                            limbTransitionProgress = 0.05f
                        )
                    }
                }
            }
        }

        if (stepReachProgress < 1f) {
            stepReachProgress = (stepReachProgress + dtSec * 4.8f).coerceAtMost(1f)
            val movingLeft = currentState.activeLimbTransition == "LEFT_HAND"
            val target = if (movingLeft) (currentState.leftHandTarget ?: fallbackL) else (currentState.rightHandTarget ?: fallbackR)
            val origin = if (movingLeft) (currentState.leftHandContact ?: fallbackL) else (currentState.rightHandContact ?: fallbackR)
            val interp = Offset(
                origin.x + (target.x - origin.x) * stepReachProgress,
                origin.y + (target.y - origin.y) * stepReachProgress
            )
            val lockedNow = stepReachProgress >= 0.98f
            if (lockedNow) {
                reachNextIsLeft = !reachNextIsLeft
            }
            return if (movingLeft) {
                currentState.copy(
                    leftHandContact = if (lockedNow) target else interp,
                    leftHandLocked = lockedNow,
                    limbTransitionProgress = stepReachProgress,
                    activeLimbTransition = if (lockedNow) "NONE" else "LEFT_HAND"
                )
            } else {
                currentState.copy(
                    rightHandContact = if (lockedNow) target else interp,
                    rightHandLocked = lockedNow,
                    limbTransitionProgress = stepReachProgress,
                    activeLimbTransition = if (lockedNow) "NONE" else "RIGHT_HAND"
                )
            }
        }

        return currentState
    }
}

/**
 * Computes alternating foot bracing holds along a climbable surface or ledge wall.
 */
class FootPlacementController {
    fun updateFootContacts(
        current: ClimbContactState,
        characterX: Float,
        characterY: Float,
        surface: SurfaceData,
        body: CollisionBody,
        moveLeftFootUp: Boolean
    ): ClimbContactState {
        val bounds = surface.bounds
        val footZoneY = (characterY - 2f).coerceIn(bounds.top + 8f, bounds.bottom + 24f)
        val hasWallFootHold = footZoneY <= bounds.bottom + 8f && surface.isClimbable
        if (!hasWallFootHold) {
            return current.copy(
                leftFootContact = null,
                rightFootContact = null,
                leftFootLocked = false,
                rightFootLocked = false
            )
        }
        val strideShift = if (moveLeftFootUp) -5f else 5f
        val leftX = (characterX - body.width * 0.28f).coerceIn(bounds.left, bounds.right)
        val rightX = (characterX + body.width * 0.28f).coerceIn(bounds.left, bounds.right)
        val lY = (footZoneY + strideShift).coerceIn(bounds.top + 4f, bounds.bottom)
        val rY = (footZoneY - strideShift).coerceIn(bounds.top + 4f, bounds.bottom)
        return current.copy(
            leftFootContact = Offset(leftX, lY),
            rightFootContact = Offset(rightX, rY),
            leftFootLocked = true,
            rightFootLocked = true
        )
    }
}

data class ClimbPathPlan(
    val isFeasible: Boolean,
    val primaryTarget: ClimbTarget? = null,
    val reason: String = "ok"
)

/**
 * Checks whether a climbable or grabbable surface edge in [SurfaceRegistry] can genuinely be
 * climbed or traversed from the character's position—never fabricating fake grips.
 */
class ClimbingPathPlanner(private val maxReachRadiusPx: Float = 62f) {
    fun planClimbPath(
        characterX: Float,
        characterY: Float,
        desiredDirY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry
    ): ClimbPathPlan {
        if (!characterX.isFinite() || !characterY.isFinite()) {
            return ClimbPathPlan(isFeasible = false, reason = "invalid_coordinates")
        }
        val (_, midHandY) = body.leftHandContactPoint(characterX, characterY)
        val solids = registry.getSolidSurfaces().filter { !it.isOneWay }
        val candidates = registry.getAllSurfaces()
            .filter { s ->
                KinematicsSanitizer.isValidRect(s.bounds, minSizePx = 12f) &&
                    s.material.surfaceType != SurfaceType.DECORATIVE &&
                    (s.isClimbable || s.isGrabbable)
            }
            .mapNotNull { surf ->
                val gx = characterX.coerceIn(surf.bounds.left, surf.bounds.right)
                val gy = midHandY.coerceIn(surf.bounds.top, surf.bounds.bottom)
                val dist = hypot(gx - characterX, gy - midHandY)
                if (dist <= maxReachRadiusPx * 1.15f) {
                    // Reject holds blocked by an unrelated solid collider between shoulder and hold point
                    var occluded = false
                    for (sample in 1..6) {
                        val t = sample / 7f
                        val px = characterX + (gx - characterX) * t
                        val py = midHandY + (gy - midHandY) * t
                        if (solids.any { it.id != surf.id && it.bounds.contains(Offset(px, py)) }) {
                            occluded = true
                            break
                        }
                    }
                    if (occluded) return@mapNotNull null
                    val footPt = if (surf.isClimbable) {
                        Offset(gx, (characterY).coerceIn(surf.bounds.top, surf.bounds.bottom))
                    } else null
                    val score = surf.material.gripSuitability * 2f - dist * 0.015f +
                        if (desiredDirY < 0f && surf.isClimbable) 0.5f else 0f
                    ClimbTarget(
                        surfaceId = surf.id,
                        surface = surf,
                        gripPointWorld = Offset(gx, gy),
                        footSupportPointWorld = footPt,
                        isTopEdge = abs(gy - surf.bounds.top) < 12f,
                        isSideEdge = abs(gx - surf.bounds.left) < 12f || abs(gx - surf.bounds.right) < 12f,
                        isReachable = true,
                        suitScore = score
                    )
                } else null
            }
            .sortedByDescending { it.suitScore }

        val best = candidates.firstOrNull()
            ?: return ClimbPathPlan(isFeasible = false, reason = "no_reachable_surface_hold")

        return ClimbPathPlan(isFeasible = true, primaryTarget = best, reason = "valid_real_surface")
    }
}

class ClimbStabilityController {
    fun evaluateStability(contact: ClimbContactState, gripStamina: Float, surface: SurfaceData): Float {
        val limbScore = when {
            contact.leftHandLocked && contact.rightHandLocked -> 0.72f
            contact.activeHandSupportCount == 1 -> 0.45f
            else -> 0.05f
        }
        val footBonus = contact.activeFootSupportCount * 0.14f
        val gripFactor = (0.5f + 0.5f * surface.material.gripSuitability) * gripStamina.coerceIn(0f, 1f)
        return ((limbScore + footBonus) * gripFactor).coerceIn(0f, 1f)
    }
}

class ClimbRecoveryController {
    fun evaluateRecovery(
        stability: Float,
        gripStamina: Float,
        surfaceExists: Boolean,
        contact: ClimbContactState
    ): Pair<Boolean, String> { // (shouldReleaseToFall, reason)
        if (!surfaceExists) return true to "surface_vanished"
        if (gripStamina <= 0.01f) return true to "grip_exhausted"
        if (contact.activeHandSupportCount == 0 && contact.activeLimbTransition == "NONE") {
            return true to "no_hand_contact"
        }
        if (stability < 0.08f) return true to "lost_climb_stability"
        return false to "stable"
    }
}
