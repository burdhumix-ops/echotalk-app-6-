package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

enum class ClimbingState {
    NONE,
    REACHING,
    HANGING,
    CLIMBING_VERTICAL,
    CLIMBING_SIDEWAYS,
    WALL_SLIDING,
    PULLING_UP
}

data class ClimbingStepResult(
    val nextX: Float,
    val nextY: Float,
    val state: ClimbingState,
    val releasedToFall: Boolean = false,
    val completedPullUp: Boolean = false,
    val appliedForceY: Float = 0f,
    val effortRatio: Float = 0f,
    val climbStability: Float = 1f,
    val comShiftX: Float = 0f,
    val failureReason: String? = null,
    val pendulumKickDegPerSec: Float = 0f,
    val releaseVelocityX: Float? = null,
    val releaseVelocityY: Float? = null
)

/**
 * Force-driven physical climbing & surface traversal controller backed by real UI surfaces
 * ([SurfaceRegistry]). Coordinates [HandReachPlanner], [HandGripController], [FootPlacementController],
 * [ClimbingPathPlanner], [ClimbForceSolver], [BodyWeightDistribution], [ClimbStabilityController],
 * and [ClimbRecoveryController].
 */
class ClimbingController(
    val maxReachRadius: Float = 58f,
    val climbSpeedPxPerSec: Float = 96f,
    val sidewaysHangSpeedPxPerSec: Float = 78f,
    val maxGripStaminaSec: Float = 8.0f,
    val bodyMass: Float = 1.0f
) {
    val reachPlanner = HandReachPlanner(maxReachRadius)
    val handGripController = HandGripController()
    val footPlacementController = FootPlacementController()
    val pathPlanner = ClimbingPathPlanner(maxReachRadius)
    val forceSolver = ClimbForceSolver()
    val stabilityController = ClimbStabilityController()
    val recoveryController = ClimbRecoveryController()

    var state: ClimbingState = ClimbingState.NONE
        private set
    var activeGripSurface: SurfaceData? = null
        private set
    var leftHandAnchor: Offset? = null
        private set
    var rightHandAnchor: Offset? = null
        private set
    var leftFootAnchor: Offset? = null
        private set
    var rightFootAnchor: Offset? = null
        private set
    var gripStamina: Float = 1.0f // 1.0 = full grip, 0.0 = exhausted -> drop
        private set
    var handOverHandPhase: Float = 0f
        private set
    var contactState: ClimbContactState = ClimbContactState()
        private set
    var weightDistribution: BodyWeightDistribution = BodyWeightDistribution()
        private set
    var lastForceResult: ClimbForceResult = ClimbForceResult()
        private set
    var climbStability: Float = 1.0f
        private set
    var isStruggling: Boolean = false
        private set

    var climbVelocityX: Float = 0f
        private set
    var climbVelocityY: Float = 0f
        private set

    private var pullUpProgress: Float = 0f
    private var pullUpElapsedSec: Float = 0f
    private var pullUpStartX: Float = 0f
    private var pullUpStartY: Float = 0f
    private var simulatedWeakPull: Boolean = false

    fun setSimulatedWeakPullForTest(weak: Boolean) {
        simulatedWeakPull = weak
    }

    fun isActivelyHolding(): Boolean = state != ClimbingState.NONE

    fun startWallSlide(surface: SurfaceData, characterX: Float, characterY: Float): Boolean {
        if (!KinematicsSanitizer.isValidRect(surface.bounds, minSizePx = 12f)) return false
        if (surface.material.surfaceType == SurfaceType.DECORATIVE) return false
        if (!surface.isSolid && !surface.isClimbable && !surface.isGrabbable) return false
        activeGripSurface = surface
        state = ClimbingState.WALL_SLIDING
        gripStamina = (0.55f + 0.35f * surface.material.gripSuitability).coerceIn(0.3f, 1.0f)
        climbVelocityX = 0f
        climbVelocityY = 30f
        contactState = handGripController.reset(characterX, characterY, surface)
        contactState = footPlacementController.updateFootContacts(contactState, characterX, characterY, surface, CollisionBody(), false)
        weightDistribution = BodyWeightDistribution.compute(contactState, characterX)
        syncPublicAnchors()
        return true
    }

    fun attemptLedgeVault(
        x: Float,
        y: Float,
        moveDirX: Float,
        body: CollisionBody,
        registry: SurfaceRegistry
    ): SurfaceData? {
        if (!x.isFinite() || !y.isFinite() || abs(moveDirX) < 0.05f) return null
        val probeX = x + sign(moveDirX) * (body.width * 0.65f + 10f)
        return registry.getWalkableSurfaces().firstOrNull { s ->
            KinematicsSanitizer.isValidRect(s.bounds, minSizePx = 18f) &&
                probeX in (s.bounds.left - 8f)..(s.bounds.right + 8f) &&
                s.bounds.top < y - 6f &&
                s.bounds.top >= y - 52f
        }
    }

    fun evaluateReach(x: Float, y: Float, registry: SurfaceRegistry): SurfaceData? {
        return evaluateReach(x, y, CollisionBody(), registry)
    }

    fun evaluateReach(
        x: Float,
        y: Float,
        body: CollisionBody,
        registry: SurfaceRegistry
    ): SurfaceData? {
        if (!x.isFinite() || !y.isFinite()) return null
        val plan = pathPlanner.planClimbPath(x, y, desiredDirY = -1f, body = body, registry = registry)
        if (plan.isFeasible && plan.primaryTarget != null) {
            return plan.primaryTarget.surface
        }
        val (lx, ly) = body.leftHandContactPoint(x, y)
        val (rx, ry) = body.rightHandContactPoint(x, y)
        val midX = (lx + rx) * 0.5f
        val midY = (ly + ry) * 0.5f
        return registry.findNearestGrabbable(midX, midY, maxDist = maxReachRadius)
            ?: registry.findNearestGrabbable(lx, ly, maxDist = maxReachRadius)
            ?: registry.findNearestGrabbable(rx, ry, maxDist = maxReachRadius)
            ?: registry.getClimbableSurfaces().firstOrNull { surface ->
                distanceToSurface(midX, midY, surface) <= maxReachRadius
            }
    }

    fun canCatchLedge(
        x: Float,
        y: Float,
        velocityY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry
    ): SurfaceData? {
        if (!x.isFinite() || !y.isFinite() || !velocityY.isFinite() || velocityY < 0f) return null
        val (_, handY) = body.leftHandContactPoint(x, y)
        return registry.getAllSurfaces().firstOrNull { surface ->
            KinematicsSanitizer.isValidRect(surface.bounds, minSizePx = 12f) &&
                (surface.isGrabbable || surface.isClimbable) &&
                surface.material.surfaceType != SurfaceType.DECORATIVE &&
                abs(handY - surface.bounds.top) <= maxReachRadius * 0.55f &&
                x >= surface.bounds.left - body.width &&
                x <= surface.bounds.right + body.width
        }
    }

    fun restoreStamina(
        dtSec: Float,
        isResting: Boolean = false,
        isStandingOrIdle: Boolean = true,
        energyLevel: Float = 0.85f
    ) {
        if (state != ClimbingState.NONE) return
        gripStamina = ScrollPhysicsMath.stepStamina(
            currentStamina = gripStamina,
            dtSec = dtSec,
            isClimbing = false,
            isHanging = false,
            isPullingUp = false,
            isClingingFastScroll = false,
            isResting = isResting,
            isIdleOrStanding = isStandingOrIdle,
            energyLevel = energyLevel
        )
    }

    fun attachGrip(surface: SurfaceData, characterX: Float? = null, characterY: Float? = null) {
        if (!KinematicsSanitizer.isValidRect(surface.bounds, minSizePx = 12f)) return
        if (surface.material.surfaceType == SurfaceType.DECORATIVE) return
        if (!surface.isGrabbable && !surface.isClimbable) return
        activeGripSurface = surface
        state = if (surface.isClimbable) ClimbingState.CLIMBING_VERTICAL else ClimbingState.HANGING
        val maxAttachCap = (0.75f + 0.25f * surface.material.gripSuitability).coerceIn(0.35f, 1.0f)
        gripStamina = minOf(gripStamina.coerceIn(0.05f, 1.0f), maxAttachCap)
        pullUpElapsedSec = 0f
        climbVelocityX = 0f
        climbVelocityY = 0f
        val sx = KinematicsSanitizer.sanitizeFloat(characterX ?: surface.bounds.center.x, surface.bounds.center.x)
        val sy = KinematicsSanitizer.sanitizeFloat(characterY ?: (surface.bounds.top + 34f), surface.bounds.top + 34f)
        contactState = handGripController.reset(sx, sy, surface)
        contactState = footPlacementController.updateFootContacts(contactState, sx, sy, surface, CollisionBody(), false)
        weightDistribution = BodyWeightDistribution.compute(contactState, sx)
        climbStability = stabilityController.evaluateStability(contactState, gripStamina, surface)
        syncPublicAnchors()
    }

    fun releaseGrip() {
        activeGripSurface = null
        leftHandAnchor = null
        rightHandAnchor = null
        leftFootAnchor = null
        rightFootAnchor = null
        contactState = ClimbContactState()
        weightDistribution = BodyWeightDistribution()
        climbVelocityX = 0f
        climbVelocityY = 0f
        pullUpProgress = 0f
        pullUpElapsedSec = 0f
        isStruggling = false
        climbStability = 1f
        state = ClimbingState.NONE
    }

    fun startReaching() {
        if (state == ClimbingState.NONE) {
            state = ClimbingState.REACHING
        }
    }

    fun pullUp(currentX: Float? = null, currentY: Float? = null): Pair<Float, Float>? {
        val surface = activeGripSurface ?: return null
        if (!surface.isWalkable || surface.bounds.width < 12f) return null
        if (state == ClimbingState.HANGING || state == ClimbingState.CLIMBING_VERTICAL ||
            state == ClimbingState.CLIMBING_SIDEWAYS || state == ClimbingState.WALL_SLIDING
        ) {
            state = ClimbingState.PULLING_UP
            pullUpProgress = 0f
            pullUpElapsedSec = 0f
            climbVelocityX = 0f
            climbVelocityY = 0f
            pullUpStartX = KinematicsSanitizer.sanitizeFloat(currentX ?: surface.bounds.center.x, surface.bounds.center.x)
            pullUpStartY = KinematicsSanitizer.sanitizeFloat(currentY ?: (surface.bounds.top + 34f), surface.bounds.top + 34f)
            val safeLeft = surface.bounds.left + 8f
            val safeRight = (surface.bounds.right - 8f).coerceAtLeast(safeLeft)
            return Pair(
                pullUpStartX.coerceIn(safeLeft, safeRight),
                surface.bounds.top
            )
        }
        return null
    }

    fun stepClimbing(
        dtSec: Float,
        currentX: Float,
        currentY: Float,
        inputMoveX: Float,
        inputMoveY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry,
        energyLevel: Float = 1.0f,
        variationSeed: Float = 0f
    ): ClimbingStepResult {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        val rawSafeX = KinematicsSanitizer.sanitizeFloat(currentX, 200f)
        val rawSafeY = KinematicsSanitizer.sanitizeFloat(currentY, 300f)
        val safeEnergy = KinematicsSanitizer.sanitizeFloat(energyLevel, 1f, 0.05f, 1f)
        val surfaceRef = activeGripSurface ?: return ClimbingStepResult(rawSafeX, rawSafeY, ClimbingState.NONE)

        // Live UI geometry verification
        val liveSurface = registry.getAllSurfaces().find { it.id == surfaceRef.id }
        val surfaceValid = liveSurface != null && KinematicsSanitizer.isValidRect(liveSurface.bounds, minSizePx = 12f) &&
            (liveSurface.isGrabbable || liveSurface.isClimbable || state == ClimbingState.WALL_SLIDING)
        if (!surfaceValid) {
            releaseGrip()
            return ClimbingStepResult(rawSafeX, rawSafeY, ClimbingState.NONE, releasedToFall = true, failureReason = "surface_vanished")
        }
        activeGripSurface = liveSurface!!

        // Moving-platform velocity transfer for hanging / climbing grips
        val surfaceMotion = registry.getSurfaceMotion(liveSurface.id)
        val carryDx = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vx * safeDt, 0f, -34f, 34f)
        val carryDy = KinematicsSanitizer.sanitizeFloat(surfaceMotion.vy * safeDt, 0f, -34f, 34f)
        val safeX = KinematicsSanitizer.sanitizeFloat(rawSafeX + carryDx, rawSafeX)
        val safeY = KinematicsSanitizer.sanitizeFloat(rawSafeY + carryDy, rawSafeY)
        if (abs(carryDx) > 0.001f || abs(carryDy) > 0.001f) {
            pullUpStartX += carryDx
            pullUpStartY += carryDy
            contactState = contactState.copy(
                leftHandTarget = contactState.leftHandTarget?.let { Offset(it.x + carryDx, it.y + carryDy) },
                rightHandTarget = contactState.rightHandTarget?.let { Offset(it.x + carryDx, it.y + carryDy) },
                leftHandContact = contactState.leftHandContact?.let { Offset(it.x + carryDx, it.y + carryDy) },
                rightHandContact = contactState.rightHandContact?.let { Offset(it.x + carryDx, it.y + carryDy) },
                leftFootContact = contactState.leftFootContact?.let { Offset(it.x + carryDx, it.y + carryDy) },
                rightFootContact = contactState.rightFootContact?.let { Offset(it.x + carryDx, it.y + carryDy) }
            )
        }

        // Fast-fling cling vs knock-off resolution while gripping a moving surface
        var flingPendulumKick = 0f
        var clingExtraDrain = 0f
        if (surfaceMotion.isScrolling) {
            val flingRes = ScrollPhysicsMath.resolveFastFling(
                surfaceMotion = surfaceMotion,
                material = liveSurface.material,
                staminaRatio = gripStamina,
                massKg = bodyMass,
                isGrabbable = liveSurface.isGrabbable || liveSurface.isClimbable,
                variationSeed = variationSeed
            )
            when (flingRes.type) {
                FastFlingResultType.KNOCKED_OFF -> {
                    gripStamina = (gripStamina - flingRes.staminaDrain).coerceAtLeast(0f)
                    releaseGrip()
                    return ClimbingStepResult(
                        nextX = safeX,
                        nextY = safeY,
                        state = ClimbingState.NONE,
                        releasedToFall = true,
                        failureReason = "fast_fling_knockoff",
                        releaseVelocityX = flingRes.releaseVx,
                        releaseVelocityY = flingRes.releaseVy
                    )
                }
                FastFlingResultType.CLING_AND_HOLD -> {
                    flingPendulumKick = flingRes.pendulumKickDegPerSec
                    clingExtraDrain = flingRes.staminaDrain * (safeDt / 0.16f).coerceIn(0.08f, 0.5f)
                }
                FastFlingResultType.NONE -> {}
            }
        }

        val safeLeft = liveSurface.bounds.left + 8f
        val safeRight = (liveSurface.bounds.right - 8f).coerceAtLeast(safeLeft)
        val gravity = 980f

        // 1. Pull-up over ledge driven by vertical pulling force exceeding body weight
        if (state == ClimbingState.PULLING_UP) {
            pullUpElapsedSec += safeDt
            val pullForce = forceSolver.solveClimbForces(
                bodyMass = bodyMass,
                gravity = gravity,
                gripSuitability = liveSurface.material.gripSuitability,
                staminaRatio = gripStamina,
                contact = contactState,
                desiredMoveX = 0f,
                desiredMoveY = -1f,
                isPullingUpEdge = true,
                isStruggleReducedForce = simulatedWeakPull
            )
            lastForceResult = pullForce
            isStruggling = !pullForce.canOvercomeWeight || pullForce.effortRatio > 0.78f

            val targetX = pullUpStartX.coerceIn(safeLeft, safeRight)
            val targetY = liveSurface.bounds.top
            if (!pullForce.canOvercomeWeight && pullUpElapsedSec > 0.45f) {
                // Insufficient pull force -> fail pull-up cleanly into hang/slip instead of teleporting up!
                state = ClimbingState.HANGING
                climbVelocityY = 0f
                return ClimbingStepResult(
                    safeX, safeY, ClimbingState.HANGING,
                    appliedForceY = pullForce.appliedPullForceY,
                    effortRatio = pullForce.effortRatio,
                    climbStability = climbStability,
                    failureReason = "insufficient_pull_force"
                )
            }

            // Force-derived upward acceleration + damping toward top surface
            val netPullSpeedY = ((pullForce.netForceY / bodyMass) * safeDt)
            val desiredUpSpeed = -(climbSpeedPxPerSec * 0.85f * pullForce.speedMultiplier).coerceIn(28f, 115f)
            climbVelocityY = (climbVelocityY + netPullSpeedY).coerceIn(desiredUpSpeed, 40f)
            if (pullForce.canOvercomeWeight && climbVelocityY > -28f) {
                climbVelocityY = (climbVelocityY - 220f * safeDt).coerceAtLeast(desiredUpSpeed)
            }
            val nextY = (safeY + climbVelocityY * safeDt).coerceAtLeast(targetY)
            val horizDelta = targetX - safeX
            climbVelocityX = (horizDelta * 3.8f).coerceIn(-sidewaysHangSpeedPxPerSec, sidewaysHangSpeedPxPerSec)
            val nextX = (safeX + climbVelocityX * safeDt).coerceIn(safeLeft, safeRight)
            pullUpProgress = (1f - ((nextY - targetY) / (pullUpStartY - targetY).coerceAtLeast(8f))).coerceIn(0f, 1f)

            contactState = contactState.copy(
                leftHandContact = Offset((nextX - 12f).coerceIn(liveSurface.bounds.left, liveSurface.bounds.right), liveSurface.bounds.top),
                rightHandContact = Offset((nextX + 12f).coerceIn(liveSurface.bounds.left, liveSurface.bounds.right), liveSurface.bounds.top),
                leftHandLocked = true,
                rightHandLocked = true
            )
            weightDistribution = BodyWeightDistribution.compute(contactState, nextX)
            syncPublicAnchors()

            if (nextY <= targetY + 1.5f) {
                releaseGrip()
                return ClimbingStepResult(
                    targetX, targetY, ClimbingState.NONE,
                    completedPullUp = true,
                    appliedForceY = pullForce.appliedPullForceY,
                    effortRatio = pullForce.effortRatio
                )
            }
            if (pullUpElapsedSec > 2.4f) {
                // Exhausted pull-up -> slip back down cleanly to HANGING
                state = ClimbingState.HANGING
                climbVelocityY = 0f
            }
            return ClimbingStepResult(
                nextX, nextY, ClimbingState.PULLING_UP,
                appliedForceY = pullForce.appliedPullForceY,
                effortRatio = pullForce.effortRatio,
                climbStability = climbStability,
                comShiftX = weightDistribution.comShiftX
            )
        }

        // 2. Controlled friction wall-slide
        if (state == ClimbingState.WALL_SLIDING) {
            val frictionDecel = liveSurface.material.gripSuitability * 680f
            val netSlideAccelY = (gravity * 0.55f - frictionDecel).coerceIn(60f, 360f)
            climbVelocityY = (climbVelocityY + netSlideAccelY * safeDt).coerceIn(32f, 120f)
            val nextSlideY = safeY + climbVelocityY * safeDt
            contactState = footPlacementController.updateFootContacts(contactState, safeX, nextSlideY, liveSurface, body, false)
            weightDistribution = BodyWeightDistribution.compute(contactState, safeX)
            syncPublicAnchors()

            if (nextSlideY >= liveSurface.bounds.bottom + body.height * 0.4f) {
                releaseGrip()
                return ClimbingStepResult(safeX, nextSlideY, ClimbingState.NONE, releasedToFall = true)
            }
            if (inputMoveY < -0.2f && liveSurface.isWalkable) {
                pullUp(safeX, nextSlideY)
                return ClimbingStepResult(safeX, nextSlideY, ClimbingState.PULLING_UP)
            }
            return ClimbingStepResult(safeX, nextSlideY, ClimbingState.WALL_SLIDING)
        }

        // 3. Stamina & ClimbRecoveryController validation
        val drainFactor = (1.35f - liveSurface.material.gripSuitability * 0.7f).coerceAtLeast(0.25f)
        val baseDrain = (safeDt / maxGripStaminaSec.coerceAtLeast(0.1f)) * drainFactor
        gripStamina = (gripStamina - baseDrain - clingExtraDrain).coerceAtLeast(0f)
        climbStability = stabilityController.evaluateStability(contactState, gripStamina, liveSurface)

        val (shouldDrop, dropReason) = recoveryController.evaluateRecovery(
            stability = climbStability,
            gripStamina = gripStamina,
            surfaceExists = true,
            contact = contactState
        )
        if (shouldDrop) {
            releaseGrip()
            return ClimbingStepResult(
                nextX = safeX,
                nextY = safeY,
                state = ClimbingState.NONE,
                releasedToFall = true,
                failureReason = dropReason,
                releaseVelocityX = surfaceMotion.vx * 0.6f,
                releaseVelocityY = surfaceMotion.vy * 0.45f
            )
        }

        val safeMoveX = KinematicsSanitizer.sanitizeFloat(inputMoveX, 0f, -1f, 1f)
        val safeMoveY = KinematicsSanitizer.sanitizeFloat(inputMoveY, 0f, -1f, 1f)

        // 4. Solve physical pulling vs body weight forces
        val forceRes = forceSolver.solveClimbForces(
            bodyMass = bodyMass,
            gravity = gravity,
            gripSuitability = liveSurface.material.gripSuitability,
            staminaRatio = gripStamina,
            contact = contactState,
            desiredMoveX = safeMoveX,
            desiredMoveY = if (liveSurface.isClimbable) safeMoveY else 0f,
            isPullingUpEdge = false,
            isStruggleReducedForce = simulatedWeakPull
        )
        lastForceResult = forceRes
        isStruggling = !forceRes.canOvercomeWeight || forceRes.effortRatio > 0.76f

        var nextX = safeX
        var nextY = safeY

        val energyClimbCap = if (safeEnergy < 0.99f || gripStamina < 0.99f) {
            ScrollPhysicsMath.computeEffectiveClimbSpeed(climbSpeedPxPerSec, safeEnergy, gripStamina)
        } else {
            climbSpeedPxPerSec
        }
        val effectiveSideSpeed = if (safeEnergy < 0.99f || gripStamina < 0.99f) {
            minOf(sidewaysHangSpeedPxPerSec, energyClimbCap * 0.9f)
        } else {
            sidewaysHangSpeedPxPerSec
        }

        when {
            abs(safeMoveY) > 0.05f && liveSurface.isClimbable -> {
                val minClimbY = liveSurface.bounds.top + body.height * 0.45f
                val maxClimbY = (liveSurface.bounds.bottom + body.height).coerceAtLeast(minClimbY + 4f)
                if (safeMoveY < 0f && !forceRes.canOvercomeWeight) {
                    // Pulling force cannot overcome gravity -> character hangs/strains in place rather than faking climb
                    state = ClimbingState.HANGING
                    climbVelocityY = (climbVelocityY * 0.8f).coerceAtLeast(-2f)
                } else {
                    state = ClimbingState.CLIMBING_VERTICAL
                    val targetVelY = safeMoveY * energyClimbCap * forceRes.speedMultiplier
                    val accelY = ((forceRes.netForceY / bodyMass) + (targetVelY - climbVelocityY) * 8.5f)
                    climbVelocityY = (climbVelocityY + accelY * safeDt).coerceIn(-energyClimbCap * 1.15f, energyClimbCap * 1.15f)
                    nextY = (safeY + climbVelocityY * safeDt).coerceIn(minClimbY, maxClimbY)
                }

                val dispY = abs(nextY - safeY)
                handOverHandPhase = (handOverHandPhase + dispY * 0.14f) % 6.28318f

                if (safeMoveY < 0f && forceRes.canOvercomeWeight &&
                    nextY <= liveSurface.bounds.top + body.height * 0.5f && liveSurface.isWalkable
                ) {
                    pullUp(nextX, nextY)
                    return ClimbingStepResult(
                        nextX, nextY, ClimbingState.PULLING_UP,
                        appliedForceY = forceRes.appliedPullForceY,
                        effortRatio = forceRes.effortRatio,
                        climbStability = climbStability,
                        comShiftX = weightDistribution.comShiftX,
                        pendulumKickDegPerSec = flingPendulumKick
                    )
                }
                if (safeMoveY > 0f && nextY >= liveSurface.bounds.bottom + body.height - 2f) {
                    releaseGrip()
                    return ClimbingStepResult(
                        nextX, nextY, ClimbingState.NONE,
                        releasedToFall = true,
                        releaseVelocityX = surfaceMotion.vx * 0.55f,
                        releaseVelocityY = surfaceMotion.vy * 0.45f
                    )
                }
            }
            abs(safeMoveY) > 0.05f && safeMoveY < 0f && liveSurface.isWalkable && liveSurface.isGrabbable -> {
                if (forceRes.canOvercomeWeight) {
                    pullUp(safeX, safeY)
                    return ClimbingStepResult(safeX, safeY, ClimbingState.PULLING_UP, pendulumKickDegPerSec = flingPendulumKick)
                } else {
                    state = ClimbingState.HANGING
                }
            }
            abs(safeMoveY) > 0.05f && safeMoveY > 0f -> {
                releaseGrip()
                return ClimbingStepResult(
                    safeX, safeY + 6f, ClimbingState.NONE,
                    releasedToFall = true,
                    releaseVelocityX = surfaceMotion.vx * 0.55f,
                    releaseVelocityY = surfaceMotion.vy * 0.45f
                )
            }
            abs(safeMoveX) > 0.05f -> {
                state = ClimbingState.CLIMBING_SIDEWAYS
                val targetVelX = safeMoveX * effectiveSideSpeed * forceRes.speedMultiplier
                val accelX = (forceRes.netForceX / bodyMass) * 0.4f + (targetVelX - climbVelocityX) * 7.5f
                climbVelocityX = (climbVelocityX + accelX * safeDt).coerceIn(-effectiveSideSpeed * 1.15f, effectiveSideSpeed * 1.15f)
                nextX = safeX + climbVelocityX * safeDt
                handOverHandPhase = (handOverHandPhase + abs(nextX - safeX) * 0.16f) % 6.28318f

                if (nextX < liveSurface.bounds.left - 8f || nextX > liveSurface.bounds.right + 8f) {
                    releaseGrip()
                    return ClimbingStepResult(
                        nextX, nextY, ClimbingState.NONE,
                        releasedToFall = true,
                        releaseVelocityX = surfaceMotion.vx * 0.55f,
                        releaseVelocityY = surfaceMotion.vy * 0.45f
                    )
                }
            }
            else -> {
                climbVelocityX *= (1f - 9f * safeDt).coerceIn(0f, 1f)
                climbVelocityY *= (1f - 9f * safeDt).coerceIn(0f, 1f)
                state = if (liveSurface.isClimbable && state == ClimbingState.CLIMBING_VERTICAL) {
                    ClimbingState.CLIMBING_VERTICAL
                } else {
                    ClimbingState.HANGING
                }
            }
        }

        // 5. Update alternating hand grips, feet, & weight distribution based ONLY on actual displacement
        val displacementDelta = hypot(nextX - safeX, nextY - safeY)
        contactState = handGripController.stepAlternatingGrips(
            currentState = contactState,
            dtSec = safeDt,
            displacementDeltaPx = displacementDelta,
            characterX = nextX,
            characterY = nextY,
            moveX = safeMoveX,
            moveY = safeMoveY,
            surface = liveSurface,
            reachPlanner = reachPlanner
        )
        contactState = footPlacementController.updateFootContacts(
            current = contactState,
            characterX = nextX,
            characterY = nextY,
            surface = liveSurface,
            body = body,
            moveLeftFootUp = handGripController.reachNextIsLeft
        )
        weightDistribution = BodyWeightDistribution.compute(contactState, nextX)
        syncPublicAnchors()

        return ClimbingStepResult(
            nextX = KinematicsSanitizer.sanitizeFloat(nextX, safeX),
            nextY = KinematicsSanitizer.sanitizeFloat(nextY, safeY),
            state = state,
            appliedForceY = forceRes.appliedPullForceY,
            effortRatio = forceRes.effortRatio,
            climbStability = climbStability,
            comShiftX = weightDistribution.comShiftX,
            pendulumKickDegPerSec = flingPendulumKick
        )
    }

    private fun syncPublicAnchors() {
        leftHandAnchor = contactState.leftHandContact
        rightHandAnchor = contactState.rightHandContact
        leftFootAnchor = contactState.leftFootContact
        rightFootAnchor = contactState.rightFootContact
    }

    private fun distanceToSurface(x: Float, y: Float, surface: SurfaceData): Float {
        val clampedX = x.coerceIn(surface.bounds.left, surface.bounds.right)
        val clampedY = y.coerceIn(surface.bounds.top, surface.bounds.bottom)
        return hypot(x - clampedX, y - clampedY)
    }
}
