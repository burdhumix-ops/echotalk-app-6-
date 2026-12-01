package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sign

data class SurfaceData(
    val id: String,
    override val bounds: Rect,
    override val material: SurfaceMaterial = SurfaceMaterial(),
    val shape: SurfaceShape = SurfaceShape.RECTANGLE,
    val zLayer: Int = 0
) : SurfaceComponent {
    override val surfaceId: String get() = id
}

data class Velocity(
    val vx: Float = 0f,
    val vy: Float = 0f
)

data class PhysicsConfig(
    val gravity: Float = 980f,             // px / sec^2
    val fixedTimestepSec: Float = 1f / 60f,
    val maxSubsteps: Int = 6,
    val terminalVelocity: Float = 1200f,
    val maxHorizontalSpeed: Float = 360f,
    val walkAcceleration: Float = 720f,
    val airDrag: Float = 0.04f,
    val defaultFriction: Float = 0.8f,
    val jumpVelocity: Float = -430f,
    val sweptMaxStepPx: Float = 6f,
    val balanceEdgeThreshold: Float = 0.55f,
    val bodyMassKg: Float = 1.0f,
    val jumpAnticipationSec: Float = 0.11f
)

data class PhysicsStepOutcome(
    val x: Float,
    val y: Float,
    val velocity: Velocity,
    val isGrounded: Boolean,
    val landedThisFrame: Boolean,
    val impactSpeed: Float,
    val lostSupportThisFrame: Boolean,
    val balanceStability: Float, // 1.0 = centered & stable, <0.45 = wobbling on narrow ledge
    val contactResult: ContactResult,
    val secondaryMotion: SecondaryPhysicsController.SecondaryMotionResult,
    val bodyYawDeg: Float = 0f,
    val angularYawVelDeg: Float = 0f,
    val centerOfMassOffsetX: Float = 0f,
    val accelerationX: Float = 0f,
    val accelerationY: Float = 0f,
    val bodyPitchDeg: Float = 0f,
    val bodyRollDeg: Float = 0f,
    val interpolatedX: Float = x,
    val interpolatedY: Float = y,
    val isDeceleratingToStop: Boolean = false,
    val balanceAssessment: BalanceAssessment = BalanceAssessment(),
    val recoveryOutcome: RecoveryOutcome = RecoveryOutcome(),
    val isJumpAnticipating: Boolean = false,
    val pendulumAngleDeg: Float = 0f,
    val postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING,
    val interpolationAlpha: Float = 1f,
    val interpolatedSnapshot: PhysicsSnapshot? = null,
    val frictionOutcome: FrictionGripOutcome = FrictionGripOutcome.HOLD_FOOTING,
    val flungOffThisFrame: Boolean = false,
    val landingCompression: Float = 0f
)

class SurfaceRegistry {
    private val lock = Any()
    private val surfaces = linkedMapOf<String, SurfaceData>()
    private val committedBounds = linkedMapOf<String, Rect>()
    private val surfaceMotions = linkedMapOf<String, SurfaceMotion>()
    private var motionSteppedExternally = false

    fun registerSurface(surface: SurfaceData) {
        if (!KinematicsSanitizer.isValidRect(surface.bounds, minSizePx = 2f)) return
        synchronized(lock) {
            if (!surfaces.containsKey(surface.id)) {
                committedBounds[surface.id] = surface.bounds
                surfaceMotions[surface.id] = SurfaceMotion.ZERO
            }
            surfaces[surface.id] = surface
        }
    }

    fun registerSurface(component: SurfaceComponent) {
        registerSurface(
            SurfaceData(
                id = component.surfaceId,
                bounds = component.bounds,
                material = component.material
            )
        )
    }

    fun unregisterSurface(id: String) {
        synchronized(lock) {
            surfaces.remove(id)
            committedBounds.remove(id)
            surfaceMotions.remove(id)
        }
    }

    fun clear() {
        synchronized(lock) {
            surfaces.clear()
            committedBounds.clear()
            surfaceMotions.clear()
            motionSteppedExternally = false
        }
    }

    fun updateSurfaceBounds(id: String, newBounds: Rect) {
        if (!KinematicsSanitizer.isValidRect(newBounds, minSizePx = 2f)) return
        synchronized(lock) {
            surfaces[id]?.let {
                surfaces[id] = it.copy(bounds = newBounds)
            }
        }
    }

    /**
     * Computes velocity & acceleration for every registered surface from its bounds delta over [dtSec].
     */
    fun advanceFrameMotion(dtSec: Float, externalCall: Boolean = true) {
        if (!dtSec.isFinite() || dtSec <= 1e-4f) return
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.002f, 0.1f)
        synchronized(lock) {
            for ((id, surface) in surfaces) {
                val prevRect = committedBounds[id] ?: surface.bounds
                val prevMotion = surfaceMotions[id] ?: SurfaceMotion.ZERO
                val nextMotion = ScrollPhysicsMath.computeSurfaceMotion(
                    prevBounds = prevRect,
                    nextBounds = surface.bounds,
                    prevVx = prevMotion.vx,
                    prevVy = prevMotion.vy,
                    dtSec = safeDt
                )
                surfaceMotions[id] = nextMotion
                committedBounds[id] = surface.bounds
            }
            if (externalCall) {
                motionSteppedExternally = true
            }
        }
    }

    fun consumeExternalMotionStepped(): Boolean = synchronized(lock) {
        val wasStepped = motionSteppedExternally
        motionSteppedExternally = false
        wasStepped
    }

    fun getSurfaceMotion(id: String?): SurfaceMotion = synchronized(lock) {
        if (id == null) SurfaceMotion.ZERO else surfaceMotions[id] ?: SurfaceMotion.ZERO
    }

    fun getAllSurfaceMotions(): Map<String, SurfaceMotion> = synchronized(lock) {
        surfaceMotions.toMap()
    }

    fun getAllSurfaces(): List<SurfaceData> = synchronized(lock) { surfaces.values.toList() }

    fun getSolidSurfaces(): List<SurfaceData> = synchronized(lock) {
        surfaces.values.filter { it.isSolid }
    }

    fun getWalkableSurfaces(): List<SurfaceData> = synchronized(lock) {
        surfaces.values.filter { it.isWalkable }
    }

    fun getClimbableSurfaces(): List<SurfaceData> = synchronized(lock) {
        surfaces.values.filter { it.isClimbable }
    }

    fun getGrabbableSurfaces(): List<SurfaceData> = synchronized(lock) {
        surfaces.values.filter { it.isGrabbable }
    }

    fun getSurfaceAtPoint(x: Float, y: Float): SurfaceData? = synchronized(lock) {
        surfaces.values.find { it.bounds.contains(Offset(x, y)) }
    }

    fun getIntersectingSurfaces(rect: Rect): List<SurfaceData> = synchronized(lock) {
        surfaces.values.filter { it.bounds.overlaps(rect) }
    }

    fun findNearestGrabbable(x: Float, y: Float, maxDist: Float = 55f): SurfaceData? {
        return synchronized(lock) { surfaces.values.filter { it.isGrabbable } }
            .map { surface ->
                val clampedX = x.coerceIn(surface.bounds.left, surface.bounds.right)
                val clampedY = y.coerceIn(surface.bounds.top, surface.bounds.bottom)
                surface to hypot(clampedX - x, clampedY - y)
            }
            .filter { it.second <= maxDist }
            .minByOrNull { it.second }
            ?.first
    }

    fun findSupport(x: Float, y: Float, toleranceY: Float = 16f): SurfaceData? {
        val snapshot = synchronized(lock) { surfaces.values.toList() }
        return snapshot
            .filter { surface ->
                surface.isWalkable &&
                    x >= surface.bounds.left && x <= surface.bounds.right &&
                    y >= surface.bounds.top - toleranceY &&
                    y <= surface.bounds.top + maxOf(toleranceY, minOf(surface.bounds.height, 26f))
            }
            .minByOrNull { abs(it.bounds.top - y) }
    }

    companion object {
        val instance = SurfaceRegistry()
    }
}

/**
 * Single authoritative fixed-timestep physics simulation governing displacement, velocity,
 * acceleration, gravity, external/reaction forces, swept collisions, CoM balance,
 * slip recovery, and damped secondary dynamics.
 */
class PhysicsEngine(
    val config: PhysicsConfig = PhysicsConfig(),
    val secondaryPhysics: SecondaryPhysicsController = SecondaryPhysicsController(),
    val balanceController: BalanceController = BalanceController(),
    val recoveryController: RecoveryController = RecoveryController()
) {
    constructor(gravity: Float) : this(PhysicsConfig(gravity = gravity))

    val gravity: Float get() = config.gravity
    val mass: Float get() = config.bodyMassKg.coerceAtLeast(0.4f)

    var velocity: Velocity = Velocity()
        private set

    var velocityY: Float
        get() = velocity.vy
        set(value) {
            velocity = velocity.copy(
                vy = KinematicsSanitizer.sanitizeFloat(value, 0f, -config.terminalVelocity, config.terminalVelocity)
            )
        }

    var velocityX: Float
        get() = velocity.vx
        set(value) {
            velocity = velocity.copy(
                vx = KinematicsSanitizer.sanitizeFloat(value, 0f, -config.maxHorizontalSpeed, config.maxHorizontalSpeed)
            )
        }

    var worldX: Float = 200f
        private set
    var worldY: Float = 300f
        private set
    var prevWorldX: Float = 200f
        private set
    var prevWorldY: Float = 300f
        private set
    var linearAccelerationX: Float = 0f
        private set
    var linearAccelerationY: Float = 0f
        private set

    var isGrounded: Boolean = true
    var isPaused: Boolean = false
        private set
    var isGliding: Boolean = false
    var standingSurface: SurfaceData? = null
        private set
    var lastImpactSpeed: Float = 0f
        private set
    var balanceStability: Float = 1.0f
        private set
    var lastBalanceAssessment: BalanceAssessment = BalanceAssessment()
        private set
    var lastRecoveryOutcome: RecoveryOutcome = RecoveryOutcome()
        private set
    var lastFrictionOutcome: FrictionGripOutcome = FrictionGripOutcome.HOLD_FOOTING
        private set
    var lastLandingCompression: Float = 0f
        private set

    var bodyYawDeg: Float = 0f
        private set
    var angularYawVelDeg: Float = 0f
        private set
    var bodyPitchDeg: Float = 0f
        private set
    var angularPitchVelDeg: Float = 0f
        private set
    var bodyRollDeg: Float = 0f
        private set
    var angularRollVelDeg: Float = 0f
        private set
    var lastSecondaryMotion: SecondaryPhysicsController.SecondaryMotionResult? = null
        private set

    val physicalState: CharacterPhysicalState = CharacterPhysicalState(massKg = config.bodyMassKg)
    var postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING
        private set
    var pendulumAngleDeg: Float = 0f
        private set
    var pendulumAngularVelDeg: Float = 0f
        private set

    private var simTimeSec: Float = 0f
    private var tickCount: Long = 0L
    private var accumulatorSec: Float = 0f
    private var queuedExternalForceX: Float = 0f
    private var queuedExternalForceY: Float = 0f
    private var jumpAnticipationRemainingSec: Float = 0f
    private var pendingJumpImpulseVy: Float = 0f
    private var hasPendingJump: Boolean = false
    private var stepLandedThisFrame: Boolean = false

    fun setPostureMode(mode: PhysicalPostureMode) {
        postureMode = mode
        physicalState.updatePostureAndIntent(postureMode = mode)
    }

    fun applyPendulumImpulse(angularImpulseDegPerSec: Float) {
        pendulumAngularVelDeg = KinematicsSanitizer.sanitizeFloat(
            pendulumAngularVelDeg + angularImpulseDegPerSec,
            0f,
            -360f,
            360f
        )
    }

    fun bindStandingSurface(surface: SurfaceData?) {
        standingSurface = surface
        if (surface != null) {
            isGrounded = true
        }
    }

    fun syncWorldPosition(x: Float, y: Float) {
        worldX = KinematicsSanitizer.sanitizeFloat(x, 200f, -4000f, 8000f)
        worldY = KinematicsSanitizer.sanitizeFloat(y, 300f, -4000f, 8000f)
        prevWorldX = worldX
        prevWorldY = worldY
        physicalState.syncPositionImmediately(worldX, worldY)
    }

    fun pause() {
        isPaused = true
    }

    fun resume() {
        isPaused = false
        accumulatorSec = 0f
    }

    fun addExternalForce(forceX: Float, forceY: Float) {
        val fx = KinematicsSanitizer.sanitizeFloat(forceX, 0f, -15_000f, 15_000f)
        val fy = KinematicsSanitizer.sanitizeFloat(forceY, 0f, -15_000f, 15_000f)
        queuedExternalForceX = (queuedExternalForceX + fx).coerceIn(-15_000f, 15_000f)
        queuedExternalForceY = (queuedExternalForceY + fy).coerceIn(-15_000f, 15_000f)
    }

    fun applyLinearImpulse(impulseX: Float, impulseY: Float) {
        val ix = KinematicsSanitizer.sanitizeFloat(impulseX, 0f, -2000f, 2000f)
        val iy = KinematicsSanitizer.sanitizeFloat(impulseY, 0f, -2000f, 2000f)
        velocityX = (velocityX + ix / mass).coerceIn(-config.maxHorizontalSpeed, config.maxHorizontalSpeed)
        velocityY = (velocityY + iy / mass).coerceIn(-config.terminalVelocity, config.terminalVelocity)
        if (iy < -25f) {
            isGrounded = false
            isGliding = false
            standingSurface = null
        }
    }

    fun applyGravity(dtSec: Float) {
        if (!dtSec.isFinite() || dtSec <= 0f || isGrounded) return
        val effectiveMaxFall = if (isGliding) 210f else config.terminalVelocity
        val gravScale = if (isGliding) 0.42f else 1.0f
        val ay = config.gravity * gravScale
        linearAccelerationY += ay
        velocityY = (velocityY + ay * dtSec).coerceAtMost(effectiveMaxFall)
    }

    fun applyForce(forceX: Float, forceY: Float, dtSec: Float) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        val fx = KinematicsSanitizer.sanitizeFloat(forceX, 0f, -15_000f, 15_000f)
        val fy = KinematicsSanitizer.sanitizeFloat(forceY, 0f, -15_000f, 15_000f)
        val ax = fx / mass
        val ay = fy / mass
        linearAccelerationX += ax
        linearAccelerationY += ay
        velocityX = (velocityX + ax * dtSec).coerceIn(-config.maxHorizontalSpeed, config.maxHorizontalSpeed)
        velocityY = (velocityY + ay * dtSec).coerceIn(-config.terminalVelocity, config.terminalVelocity)
    }

    fun startJumpWithAnticipation(impulseVy: Float = config.jumpVelocity): Boolean {
        if (!isGrounded) return false
        hasPendingJump = true
        jumpAnticipationRemainingSec = config.jumpAnticipationSec
        pendingJumpImpulseVy = KinematicsSanitizer.sanitizeFloat(impulseVy, config.jumpVelocity, -config.terminalVelocity, -60f)
        secondaryPhysics.applyImpulse(verticalVel = 18f, squashKick = -0.85f)
        return true
    }

    fun applyJumpImpulse(impulseVy: Float = config.jumpVelocity) {
        hasPendingJump = false
        jumpAnticipationRemainingSec = 0f
        isGrounded = false
        isGliding = false
        standingSurface = null
        velocityY = KinematicsSanitizer.sanitizeFloat(impulseVy, config.jumpVelocity, -config.terminalVelocity, 0f)
        secondaryPhysics.applyImpulse(verticalVel = -24f, squashKick = 1.2f)
    }

    fun applyHopImpulse(
        targetDx: Float,
        hopHeightVel: Float = -255f,
        forwardSpeed: Float = 170f
    ) {
        hasPendingJump = false
        jumpAnticipationRemainingSec = 0f
        isGrounded = false
        isGliding = false
        standingSurface = null
        val dir = if (abs(targetDx) < 1f) 1f else sign(targetDx)
        velocityX = (dir * forwardSpeed).coerceIn(-config.maxHorizontalSpeed, config.maxHorizontalSpeed)
        velocityY = KinematicsSanitizer.sanitizeFloat(hopHeightVel, -255f, -config.terminalVelocity, -60f)
        secondaryPhysics.applyImpulse(verticalVel = -16f, horizontalVel = dir * 10f, squashKick = 0.85f)
    }

    fun applyFlingImpulse(vxPx: Float, vyPx: Float) {
        hasPendingJump = false
        jumpAnticipationRemainingSec = 0f
        isGrounded = false
        isGliding = false
        standingSurface = null
        postureMode = PhysicalPostureMode.AIRBORNE
        velocityX = KinematicsSanitizer.sanitizeFloat(vxPx, 0f, -config.maxHorizontalSpeed * 1.45f, config.maxHorizontalSpeed * 1.45f)
        velocityY = KinematicsSanitizer.sanitizeFloat(vyPx, -120f, -config.terminalVelocity, config.terminalVelocity)
        angularYawVelDeg = (velocityX * 0.85f).coerceIn(-380f, 380f)
        secondaryPhysics.applyImpulse(
            verticalVel = (velocityY * 0.08f).coerceIn(-28f, 28f),
            horizontalVel = (velocityX * 0.06f).coerceIn(-22f, 22f),
            squashKick = 1.15f
        )
    }

    fun updateVelocity(dtSec: Float, surfaceFriction: Float = config.defaultFriction) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        if (isGrounded) {
            val safeFriction = KinematicsSanitizer.sanitizeFloat(surfaceFriction, config.defaultFriction, 0.05f, 1.0f)
            val prevVx = velocityX
            val dampingFactor = (1f - safeFriction * dtSec * 8.5f).coerceIn(0f, 1f)
            velocityX *= dampingFactor
            if (abs(velocityX) < 1.5f) velocityX = 0f
            linearAccelerationX += (velocityX - prevVx) / dtSec
        } else {
            val prevVx = velocityX
            val dragFactor = (1f - config.airDrag * dtSec * 6f).coerceIn(0.9f, 1f)
            velocityX *= dragFactor
            linearAccelerationX += (velocityX - prevVx) / dtSec
        }
    }

    fun resolveCollision(
        startX: Float,
        startY: Float,
        targetX: Float,
        targetY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry
    ): Pair<Pair<Float, Float>, ContactResult> {
        val dx = targetX - startX
        val dy = targetY - startY
        val dist = hypot(dx, dy)
        val steps = maxOf(1, ceil(dist / config.sweptMaxStepPx).toInt()).coerceAtMost(24)

        var x = startX
        var y = startY
        var finalContact = CharacterCollider.evaluateCollisions(x, y, body, registry, velocityY)

        for (s in 1..steps) {
            val stepX = dx / steps
            val stepY = dy / steps

            x += stepX
            val xContact = CharacterCollider.evaluateCollisions(x, y, body, registry, velocityY)
            if (stepX < 0f && xContact.leftWallSurface != null && !xContact.leftWallSurface.isOneWay) {
                x = xContact.leftWallSurface.bounds.right + body.width * 0.5f - body.offsetX
                velocityX = if (!isGrounded && abs(velocityX) > 130f) abs(velocityX) * 0.62f else 0f
            } else if (stepX > 0f && xContact.rightWallSurface != null && !xContact.rightWallSurface.isOneWay) {
                x = xContact.rightWallSurface.bounds.left - body.width * 0.5f - body.offsetX
                velocityX = if (!isGrounded && abs(velocityX) > 130f) -abs(velocityX) * 0.62f else 0f
            }

            val prevY = y
            y += stepY
            val yContact = CharacterCollider.evaluateCollisions(x, y, body, registry, velocityY)

            if (velocityY < 0f && yContact.headHit && yContact.overheadSurface != null) {
                y = yContact.overheadSurface.bounds.bottom + body.height
                velocityY = 0f
            }

            val floor = yContact.standingSurface
            if (floor != null && velocityY >= 0f) {
                val crossedFromAbove = prevY <= floor.bounds.top + body.contactMargin * 2.5f
                if (!floor.isOneWay || crossedFromAbove) {
                    y = floor.bounds.top
                    finalContact = yContact
                    break
                }
            }
            finalContact = yContact
        }

        return Pair(Pair(x, y), finalContact)
    }

    fun step(
        dtSec: Float,
        currentY: Float,
        currentX: Float,
        registry: SurfaceRegistry
    ): Triple<Float, Float, Boolean> {
        val outcome = stepSimulation(
            dtSec = dtSec,
            currentX = currentX,
            currentY = currentY,
            body = CollisionBody(),
            registry = registry
        )
        return Triple(outcome.x, outcome.y, outcome.isGrounded)
    }

    fun setBodyYaw(yawDeg: Float) {
        bodyYawDeg = KinematicsSanitizer.sanitizeFloat(yawDeg, 0f, -180f, 180f)
        angularYawVelDeg = 0f
    }

    private fun stepYawSpring(targetYawDeg: Float, dtSec: Float) {
        val safeTarget = KinematicsSanitizer.sanitizeFloat(targetYawDeg, bodyYawDeg, -180f, 180f)
        var diff = (safeTarget - bodyYawDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        val omega = 9.5f
        val zeta = 0.78f
        val accel = omega * omega * diff - 2f * zeta * omega * angularYawVelDeg
        angularYawVelDeg = (angularYawVelDeg + accel * dtSec).coerceIn(-480f, 480f)
        bodyYawDeg = KinematicsSanitizer.sanitizeFloat(bodyYawDeg + angularYawVelDeg * dtSec, 0f, -180f, 180f)
        if (abs(diff) < 0.25f && abs(angularYawVelDeg) < 1.5f) {
            bodyYawDeg = safeTarget
            angularYawVelDeg = 0f
        }
    }

    private fun stepPitchAndRollSprings(targetPitch: Float, targetRoll: Float, dtSec: Float) {
        val omega = 10.5f
        val zeta = 0.76f
        val pAcc = omega * omega * (targetPitch - bodyPitchDeg) - 2f * zeta * omega * angularPitchVelDeg
        angularPitchVelDeg = (angularPitchVelDeg + pAcc * dtSec).coerceIn(-240f, 240f)
        bodyPitchDeg = KinematicsSanitizer.sanitizeFloat(bodyPitchDeg + angularPitchVelDeg * dtSec, 0f, -30f, 30f)

        val rAcc = omega * omega * (targetRoll - bodyRollDeg) - 2f * zeta * omega * angularRollVelDeg
        angularRollVelDeg = (angularRollVelDeg + rAcc * dtSec).coerceIn(-240f, 240f)
        bodyRollDeg = KinematicsSanitizer.sanitizeFloat(bodyRollDeg + angularRollVelDeg * dtSec, 0f, -26f, 26f)
    }

    fun stepSimulation(
        dtSec: Float,
        currentX: Float,
        currentY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry,
        headTiltDeg: Float = 0f,
        torsoLeanDeg: Float = 0f,
        isLiteMode: Boolean = false,
        climbingController: ClimbingController? = null,
        inputMoveX: Float = 0f,
        inputMoveY: Float = 0f,
        applyInputDrive: Boolean = false,
        desiredYawDeg: Float? = null,
        externalForceX: Float = 0f,
        externalForceY: Float = 0f,
        maxDriveSpeedPx: Float = config.maxHorizontalSpeed,
        leaningSurfaceId: String? = null,
        staminaRatio: Float = climbingController?.gripStamina ?: 1.0f,
        energyLevel: Float = 0.85f,
        flingVariationSeed: Float = 0f
    ): PhysicsStepOutcome {
        val clampedDt = if (dtSec.isFinite()) dtSec.coerceIn(0f, 0.08f) else 0f
        val safeCurX = KinematicsSanitizer.sanitizeFloat(currentX, 200f, -4000f, 8000f)
        val safeCurY = KinematicsSanitizer.sanitizeFloat(currentY, 300f, -4000f, 8000f)
        if (!velocity.vx.isFinite() || !velocity.vy.isFinite()) {
            velocity = Velocity(0f, 0f)
        }
        if (clampedDt > 0f && !registry.consumeExternalMotionStepped()) {
            registry.advanceFrameMotion(clampedDt, externalCall = false)
        }
        val frameReactionForceX = KinematicsSanitizer.sanitizeFloat(queuedExternalForceX + externalForceX, 0f, -15_000f, 15_000f)
        val frameReactionForceY = KinematicsSanitizer.sanitizeFloat(queuedExternalForceY + externalForceY, 0f, -15_000f, 15_000f)
        queuedExternalForceX = 0f
        queuedExternalForceY = 0f

        if (isPaused || clampedDt <= 0f) {
            val contact = CharacterCollider.evaluateCollisions(safeCurX, safeCurY, body, registry, velocityY)
            val sec = lastSecondaryMotion ?: secondaryPhysics.step(
                dtSec = 0.016f,
                rootX = safeCurX,
                rootY = safeCurY,
                headTiltDeg = KinematicsSanitizer.sanitizeFloat(headTiltDeg, 0f, -40f, 40f),
                torsoLeanDeg = KinematicsSanitizer.sanitizeFloat(torsoLeanDeg, 0f, -40f, 40f),
                isLiteMode = true
            )
            return PhysicsStepOutcome(
                x = safeCurX,
                y = safeCurY,
                velocity = velocity,
                isGrounded = isGrounded,
                landedThisFrame = false,
                impactSpeed = 0f,
                lostSupportThisFrame = false,
                balanceStability = balanceStability,
                contactResult = contact,
                secondaryMotion = sec,
                bodyYawDeg = bodyYawDeg,
                angularYawVelDeg = angularYawVelDeg,
                bodyPitchDeg = bodyPitchDeg,
                bodyRollDeg = bodyRollDeg,
                interpolatedX = safeCurX,
                interpolatedY = safeCurY,
                balanceAssessment = lastBalanceAssessment,
                recoveryOutcome = lastRecoveryOutcome,
                isJumpAnticipating = hasPendingJump,
                pendulumAngleDeg = pendulumAngleDeg,
                postureMode = postureMode,
                interpolationAlpha = 1f,
                interpolatedSnapshot = physicalState.current,
                frictionOutcome = lastFrictionOutcome,
                flungOffThisFrame = false,
                landingCompression = lastLandingCompression
            )
        }

        val wasGrounded = isGrounded
        var simX = safeCurX
        var simY = safeCurY

        var landedThisFrame = false
        var impactSpeed = 0f
        var lostSupportThisFrame = false
        var flungOffThisFrame = false
        var frameLandingCompression = 0f
        var frameFrictionOutcome = FrictionGripOutcome.HOLD_FOOTING
        var latestContact = CharacterCollider.evaluateCollisions(simX, simY, body, registry, velocityY)

        // Smoothly adjust if caller changed external world anchor before substepping
        if (abs(simX - worldX) > 0.05f || abs(simY - worldY) > 0.05f) {
            worldX = simX
            worldY = simY
            physicalState.syncPositionImmediately(simX, simY)
        }

        accumulatorSec += clampedDt
        var substeps = 0
        val fixedDt = config.fixedTimestepSec
        val safeHeadTilt = KinematicsSanitizer.sanitizeFloat(headTiltDeg, 0f, -40f, 40f)
        val safeTorsoLean = KinematicsSanitizer.sanitizeFloat(torsoLeanDeg, 0f, -40f, 40f)

        while (accumulatorSec >= fixedDt && substeps < config.maxSubsteps) {
            substeps++
            accumulatorSec -= fixedDt
            simTimeSec += fixedDt
            tickCount++
            prevWorldX = simX
            prevWorldY = simY
            linearAccelerationX = 0f
            linearAccelerationY = 0f

            // Deferred jump anticipation crouch -> launch
            if (hasPendingJump) {
                jumpAnticipationRemainingSec -= fixedDt
                if (jumpAnticipationRemainingSec <= 0f) {
                    applyJumpImpulse(pendingJumpImpulseVy)
                }
            }

            // Climbing / Hanging handles forces and displacement through ClimbForceSolver + surface carry & pendulum excitation
            if (climbingController != null && climbingController.isActivelyHolding()) {
                val gripSurfaceBefore = climbingController.activeGripSurface
                val gripMotion = registry.getSurfaceMotion(gripSurfaceBefore?.id)
                val climbRes = climbingController.stepClimbing(
                    dtSec = fixedDt,
                    currentX = simX,
                    currentY = simY,
                    inputMoveX = inputMoveX,
                    inputMoveY = inputMoveY,
                    body = body,
                    registry = registry,
                    energyLevel = energyLevel,
                    variationSeed = flingVariationSeed
                )
                simX = climbRes.nextX
                simY = climbRes.nextY
                velocity = Velocity(
                    (climbingController.climbVelocityX + gripMotion.vx).coerceIn(-config.maxHorizontalSpeed * 1.4f, config.maxHorizontalSpeed * 1.4f),
                    (climbingController.climbVelocityY + gripMotion.vy).coerceIn(-config.terminalVelocity, config.terminalVelocity)
                )
                linearAccelerationY = climbRes.appliedForceY / mass
                isGrounded = climbRes.completedPullUp
                latestContact = CharacterCollider.evaluateCollisions(simX, simY, body, registry, 0f)

                if (abs(climbRes.pendulumKickDegPerSec) > 0.5f) {
                    applyPendulumImpulse(climbRes.pendulumKickDegPerSec)
                }

                // Driven pendulum swing while hanging under a moving or stationary grip anchor
                if (climbRes.state == ClimbingState.HANGING) {
                    val pend = ScrollPhysicsMath.stepHangingPendulum(
                        angleDeg = pendulumAngleDeg,
                        angularVelDeg = pendulumAngularVelDeg,
                        surfaceMotion = gripMotion,
                        gravity = config.gravity,
                        ropeLenPx = 36f,
                        inputTorqueX = inputMoveX,
                        dtSec = fixedDt
                    )
                    pendulumAngleDeg = pend.angleDeg
                    pendulumAngularVelDeg = pend.angularVelDeg
                } else {
                    pendulumAngularVelDeg *= (1f - 8f * fixedDt).coerceIn(0f, 1f)
                    pendulumAngleDeg *= (1f - 8f * fixedDt).coerceIn(0f, 1f)
                }

                if (climbRes.completedPullUp) {
                    landedThisFrame = true
                    standingSurface = latestContact.standingSurface
                    velocity = Velocity(gripMotion.vx * 0.45f, gripMotion.vy * 0.45f)
                    postureMode = PhysicalPostureMode.STANDING
                } else if (climbRes.releasedToFall) {
                    isGrounded = false
                    standingSurface = null
                    lostSupportThisFrame = true
                    postureMode = PhysicalPostureMode.AIRBORNE
                    if (climbRes.failureReason == "fast_fling_knockoff" || gripMotion.isScrolling) {
                        flungOffThisFrame = true
                        velocityX = climbRes.releaseVelocityX ?: (gripMotion.vx * 0.65f)
                        velocityY = climbRes.releaseVelocityY ?: (gripMotion.vy * 0.50f - 45f)
                        angularYawVelDeg = (velocityX * 0.65f).coerceIn(-320f, 320f)
                    }
                } else {
                    postureMode = if (climbRes.state == ClimbingState.HANGING) PhysicalPostureMode.HANGING else PhysicalPostureMode.CLIMBING
                }

                val secClimb = secondaryPhysics.step(
                    dtSec = fixedDt,
                    rootX = simX,
                    rootY = simY,
                    headTiltDeg = safeHeadTilt,
                    torsoLeanDeg = safeTorsoLean + pendulumAngleDeg * 0.35f,
                    isLiteMode = isLiteMode
                )
                lastSecondaryMotion = secClimb

                val climbYawTarget = desiredYawDeg ?: if (abs(inputMoveX) > 0.1f) {
                    if (inputMoveX >= 0f) 76f else -76f
                } else {
                    0f
                }
                stepYawSpring(climbYawTarget, fixedDt)
                stepPitchAndRollSprings(
                    targetPitch = if (climbRes.state == ClimbingState.PULLING_UP) 12f else 6f,
                    targetRoll = (pendulumAngleDeg * 0.45f).coerceIn(-22f, 22f),
                    dtSec = fixedDt
                )

                physicalState.commitSubstep(
                    PhysicsSnapshot(
                        x = simX,
                        y = simY,
                        vx = velocity.vx,
                        vy = velocity.vy,
                        ax = linearAccelerationX,
                        ay = linearAccelerationY,
                        bodyYawDeg = bodyYawDeg,
                        angularYawVelDeg = angularYawVelDeg,
                        bodyPitchDeg = bodyPitchDeg,
                        angularPitchVelDeg = angularPitchVelDeg,
                        bodyRollDeg = bodyRollDeg,
                        angularRollVelDeg = angularRollVelDeg,
                        massKg = mass,
                        comWorldX = simX + climbRes.comShiftX,
                        comWorldY = simY - CharacterPhysicalState.postureComOffsetY(postureMode),
                        supportSurfaceId = climbingController.activeGripSurface?.id,
                        isGrounded = isGrounded,
                        isAirborne = !isGrounded && !climbingController.isActivelyHolding(),
                        isClimbing = climbRes.state == ClimbingState.CLIMBING_VERTICAL || climbRes.state == ClimbingState.CLIMBING_SIDEWAYS || climbRes.state == ClimbingState.PULLING_UP,
                        isHanging = climbRes.state == ClimbingState.HANGING,
                        postureMode = postureMode,
                        leftHandContact = climbingController.leftHandAnchor,
                        rightHandContact = climbingController.rightHandAnchor,
                        leftFootContact = climbingController.leftFootAnchor,
                        rightFootContact = climbingController.rightFootAnchor,
                        moveIntentX = inputMoveX,
                        moveIntentY = inputMoveY,
                        actionState = climbRes.state.name,
                        timestampSec = simTimeSec,
                        tickIndex = tickCount
                    )
                )
                continue
            }

            // Reset pendulum state cleanly when not hanging
            if (abs(pendulumAngleDeg) > 0.01f || abs(pendulumAngularVelDeg) > 0.01f) {
                pendulumAngleDeg *= (1f - 10f * fixedDt).coerceIn(0f, 1f)
                pendulumAngularVelDeg *= (1f - 10f * fixedDt).coerceIn(0f, 1f)
            }

            // Moving-platform velocity transfer, static friction check & fast-fling breakaway
            var carriedThisSubstep = false
            val currentSupportSurface = standingSurface
            if (isGrounded && currentSupportSurface != null) {
                val liveTracked = registry.getWalkableSurfaces().find { it.id == currentSupportSurface.id }
                val surfMotion = registry.getSurfaceMotion(currentSupportSurface.id)
                val oldTopEstimate = if (liveTracked != null) liveTracked.bounds.top - surfMotion.deltaY else simY
                val alignedHorizontally = liveTracked != null &&
                    simX >= liveTracked.bounds.left - body.feetWidth * 0.45f &&
                    simX <= liveTracked.bounds.right + body.feetWidth * 0.45f
                val withinPlatformWindow = liveTracked != null &&
                    (abs(liveTracked.bounds.top - simY) <= 28f || abs(oldTopEstimate - simY) <= 28f)

                if (liveTracked != null && alignedHorizontally && withinPlatformWindow) {
                    val flingRes = ScrollPhysicsMath.resolveFastFling(
                        surfaceMotion = surfMotion,
                        material = liveTracked.material,
                        staminaRatio = staminaRatio,
                        massKg = mass,
                        isGrabbable = liveTracked.isGrabbable,
                        variationSeed = flingVariationSeed
                    )
                    val frictionRes = ScrollPhysicsMath.evaluateStaticFriction(
                        surfaceMotion = surfMotion,
                        material = liveTracked.material,
                        massKg = mass,
                        gravity = config.gravity,
                        staminaRatio = staminaRatio,
                        postureMode = postureMode,
                        characterVx = velocityX,
                        isLeaningOnly = false
                    )
                    frameFrictionOutcome = frictionRes.outcome

                    when {
                        flingRes.type == FastFlingResultType.KNOCKED_OFF || frictionRes.lostFooting -> {
                            isGrounded = false
                            standingSurface = null
                            lostSupportThisFrame = true
                            flungOffThisFrame = true
                            postureMode = PhysicalPostureMode.AIRBORNE
                            if (flingRes.type == FastFlingResultType.KNOCKED_OFF) {
                                velocityX = flingRes.releaseVx
                                velocityY = flingRes.releaseVy
                                angularYawVelDeg = flingRes.angularTumbleVelDeg
                            } else {
                                velocityX = frictionRes.slipVelocityX
                                velocityY = frictionRes.slipVelocityY
                                angularYawVelDeg = frictionRes.angularTumbleVelDeg
                                angularPitchVelDeg = (angularPitchVelDeg + frictionRes.pitchKickDeg * 4f).coerceIn(-240f, 240f)
                                angularRollVelDeg = (angularRollVelDeg + frictionRes.rollKickDeg * 4f).coerceIn(-240f, 240f)
                            }
                            secondaryPhysics.applyImpulse(
                                verticalVel = (velocityY * 0.08f).coerceIn(-24f, 24f),
                                horizontalVel = (velocityX * 0.08f).coerceIn(-24f, 24f),
                                squashKick = 0.65f
                            )
                        }
                        flingRes.type == FastFlingResultType.CLING_AND_HOLD && liveTracked.isGrabbable -> {
                            // Strong grip & stamina lets companion crouch-brace or cling & carry instead of getting flung off
                            postureMode = PhysicalPostureMode.CROUCHING
                            val carryDx = KinematicsSanitizer.sanitizeFloat(surfMotion.vx * fixedDt, 0f, -34f, 34f)
                            val carryDy = KinematicsSanitizer.sanitizeFloat(surfMotion.vy * fixedDt, 0f, -34f, 34f)
                            simX += carryDx
                            simY += carryDy
                            carriedThisSubstep = true
                            val followDelta = liveTracked.bounds.top - simY
                            if (abs(followDelta) <= 24f) {
                                simY += followDelta.coerceIn(-480f * fixedDt, 480f * fixedDt)
                            }
                            secondaryPhysics.applyImpulse(verticalVel = 14f, squashKick = -0.65f)
                        }
                        else -> {
                            val carryDx = KinematicsSanitizer.sanitizeFloat(surfMotion.vx * frictionRes.carryFactorX * fixedDt, 0f, -34f, 34f)
                            val carryDy = KinematicsSanitizer.sanitizeFloat(surfMotion.vy * frictionRes.carryFactorY * fixedDt, 0f, -34f, 34f)
                            simX += carryDx
                            simY += carryDy
                            carriedThisSubstep = true

                            if (frictionRes.outcome == FrictionGripOutcome.SLIP) {
                                velocityX = KinematicsSanitizer.sanitizeFloat(
                                    velocityX * 0.65f + frictionRes.slipVelocityX * 0.35f,
                                    0f,
                                    -config.maxHorizontalSpeed,
                                    config.maxHorizontalSpeed
                                )
                                angularRollVelDeg = (angularRollVelDeg + frictionRes.rollKickDeg * 3f).coerceIn(-200f, 200f)
                                balanceStability = (balanceStability * 0.65f).coerceIn(0.15f, 0.72f)
                            }

                            if (frictionRes.landingSquashKick < -0.1f) {
                                secondaryPhysics.applyImpulse(verticalVel = 10f, squashKick = frictionRes.landingSquashKick)
                            }

                            val surfaceTopDeltaY = liveTracked.bounds.top - simY
                            if (abs(surfaceTopDeltaY) > 0.25f && abs(surfaceTopDeltaY) <= 24f) {
                                val maxFollowStep = 480f * fixedDt
                                simY += surfaceTopDeltaY.coerceIn(-maxFollowStep, maxFollowStep)
                            } else if (surfaceTopDeltaY > 24f) {
                                isGrounded = false
                                standingSurface = null
                                lostSupportThisFrame = true
                            }
                        }
                    }
                }
            }

            // Leaning on a moving surface also transfers platform velocity cleanly
            if (!carriedThisSubstep && leaningSurfaceId != null) {
                val leanSurf = registry.getAllSurfaces().find { it.id == leaningSurfaceId }
                if (leanSurf != null) {
                    val leanMotion = registry.getSurfaceMotion(leaningSurfaceId)
                    if (leanMotion.isScrolling) {
                        val leanFriction = ScrollPhysicsMath.evaluateStaticFriction(
                            surfaceMotion = leanMotion,
                            material = leanSurf.material,
                            massKg = mass,
                            gravity = config.gravity,
                            staminaRatio = staminaRatio,
                            postureMode = postureMode,
                            characterVx = velocityX,
                            isLeaningOnly = true
                        )
                        frameFrictionOutcome = leanFriction.outcome
                        if (!leanFriction.lostFooting) {
                            simX += KinematicsSanitizer.sanitizeFloat(leanMotion.vx * leanFriction.carryFactorX * 0.90f * fixedDt, 0f, -30f, 30f)
                            simY += KinematicsSanitizer.sanitizeFloat(leanMotion.vy * leanFriction.carryFactorY * 0.90f * fixedDt, 0f, -30f, 30f)
                        } else {
                            velocityX = (velocityX + leanFriction.slipVelocityX * 0.55f).coerceIn(-config.maxHorizontalSpeed, config.maxHorizontalSpeed)
                            velocityY = (velocityY + leanFriction.slipVelocityY * 0.45f).coerceIn(-config.terminalVelocity, config.terminalVelocity)
                        }
                    }
                }
            }

            // Verify ground support before integrating
            val preContact = CharacterCollider.evaluateCollisions(simX, simY, body, registry, velocityY)
            if (isGrounded && preContact.standingSurface == null) {
                isGrounded = false
                standingSurface = null
                lostSupportThisFrame = true
            }

            // Input drive + queued external reaction force (e.g. pulling UI resistance)
            if (abs(frameReactionForceX) > 0.1f || abs(frameReactionForceY) > 0.1f) {
                applyForce(frameReactionForceX, frameReactionForceY, fixedDt)
            }

            val allowHorizontalDrive = postureMode != PhysicalPostureMode.SITTING &&
                postureMode != PhysicalPostureMode.LYING_DOWN
            if (applyInputDrive && allowHorizontalDrive && abs(inputMoveX) > 0.01f) {
                val crouchSpeedMul = if (postureMode == PhysicalPostureMode.CROUCHING) 0.58f else 1.0f
                val controlFactor = if (isGrounded) (preContact.standingSurface?.friction ?: config.defaultFriction).coerceIn(0.25f, 1f) else 0.55f
                applyForce(inputMoveX * config.walkAcceleration * controlFactor * crouchSpeedMul, 0f, fixedDt)
                val speedCap = maxOf(20f, minOf(config.maxHorizontalSpeed, maxDriveSpeedPx) * crouchSpeedMul)
                if (abs(velocityX) > speedCap && sign(velocityX) == sign(inputMoveX)) {
                    velocityX = sign(velocityX) * speedCap
                }
            } else {
                val friction = preContact.standingSurface?.friction ?: config.defaultFriction
                updateVelocity(fixedDt, surfaceFriction = friction)
            }

            // Evaluate BalanceController + RecoveryController while grounded
            val balanceEval = balanceController.evaluateBalance(
                characterX = simX,
                characterY = simY,
                velocityX = velocityX,
                velocityY = velocityY,
                body = body,
                standingSurface = preContact.standingSurface,
                overhangRatio = preContact.footOverhangRatio,
                externalReactionForceX = frameReactionForceX,
                postureMode = postureMode
            )
            lastBalanceAssessment = balanceEval
            val recovery = recoveryController.evaluateRecovery(
                dtSec = fixedDt,
                assessment = balanceEval,
                isGrounded = isGrounded,
                isClimbingOrHanging = false,
                hasHorizontalDrive = applyInputDrive && allowHorizontalDrive && abs(inputMoveX) > 0.05f
            )
            lastRecoveryOutcome = recovery
            if (recovery.triggerSlipFall && isGrounded) {
                isGrounded = false
                standingSurface = null
                lostSupportThisFrame = true
                postureMode = PhysicalPostureMode.AIRBORNE
                applyLinearImpulse(recovery.appliedImpulseX, recovery.appliedImpulseY)
            } else if (abs(recovery.appliedImpulseX) > 0.5f && isGrounded) {
                applyLinearImpulse(recovery.appliedImpulseX * fixedDt * 8f, 0f)
            }

            applyGravity(fixedDt)

            val prevVy = velocityY
            val targetX = simX + velocityX * fixedDt
            val targetY = simY + velocityY * fixedDt

            val (resolvedPos, resolvedContact) = resolveCollision(simX, simY, targetX, targetY, body, registry)
            simX = resolvedPos.first
            simY = resolvedPos.second
            latestContact = resolvedContact

            if (resolvedContact.standingSurface != null && velocityY >= 0f) {
                if (!isGrounded && prevVy > 10f) {
                    landedThisFrame = true
                    val floorMotion = registry.getSurfaceMotion(resolvedContact.standingSurface.id)
                    val relImpact = (prevVy - floorMotion.vy).coerceAtLeast(prevVy * 0.55f)
                    impactSpeed = maxOf(impactSpeed, relImpact)
                    lastImpactSpeed = impactSpeed
                    if (relImpact > 25f) {
                        val squashKick = (-relImpact * 0.0052f).coerceIn(-1.8f, -0.24f)
                        frameLandingCompression = maxOf(frameLandingCompression, (relImpact / 520f).coerceIn(0.06f, 0.34f))
                        secondaryPhysics.applyImpulse(
                            verticalVel = (relImpact * 0.085f).coerceAtMost(42f),
                            squashKick = squashKick
                        )
                    }
                    if (postureMode == PhysicalPostureMode.AIRBORNE) {
                        postureMode = PhysicalPostureMode.STANDING
                    }
                }
                isGrounded = true
                isGliding = false
                standingSurface = resolvedContact.standingSurface
                velocityY = 0f
                balanceStability = (1f - resolvedContact.footOverhangRatio).coerceIn(0f, 1f)
            } else {
                if (isGrounded) {
                    lostSupportThisFrame = true
                }
                isGrounded = false
                postureMode = PhysicalPostureMode.AIRBORNE
                if (velocityY > 720f && prevVy > 720f && (climbingController == null || !climbingController.isActivelyHolding())) {
                    isGliding = true
                }
                standingSurface = null
                balanceStability = if (recovery.triggerSlipFall) balanceEval.stabilityScore else 1.0f
            }

            // Secondary motion & 3D orientation springs integrated strictly at fixed physics timestep
            val secSub = secondaryPhysics.step(
                dtSec = fixedDt,
                rootX = simX,
                rootY = simY,
                headTiltDeg = safeHeadTilt,
                torsoLeanDeg = safeTorsoLean,
                isLiteMode = isLiteMode
            )
            lastSecondaryMotion = secSub

            val targetYaw = desiredYawDeg ?: when {
                abs(velocityX) > 150f -> if (velocityX > 0f) 72f else -72f
                abs(velocityX) > 16f -> if (velocityX > 0f) 38f else -38f
                abs(inputMoveX) > 0.1f -> if (inputMoveX > 0f) 34f else -34f
                else -> 0f
            }
            stepYawSpring(targetYaw, fixedDt)

            val targetPitch = when {
                hasPendingJump -> 12f
                !isGrounded -> (velocityY * 0.025f).coerceIn(-16f, 16f)
                else -> (abs(velocityX) * 0.035f).coerceIn(0f, 14f)
            }
            val targetRoll = (linearAccelerationX * 0.012f + lastRecoveryOutcome.torsoLeanCorrectionDeg * 0.45f)
                .coerceIn(-18f, 18f)
            stepPitchAndRollSprings(targetPitch, targetRoll, fixedDt)

            val halfFoot = body.feetWidth * 0.35f
            val comWorldX = KinematicsSanitizer.sanitizeFloat(
                simX + velocityX * 0.015f + (lastBalanceAssessment.comWorldX - simX) * 0.35f,
                simX,
                -4000f,
                8000f
            )
            physicalState.commitSubstep(
                PhysicsSnapshot(
                    x = simX,
                    y = simY,
                    vx = velocity.vx,
                    vy = velocity.vy,
                    ax = linearAccelerationX,
                    ay = linearAccelerationY,
                    bodyYawDeg = bodyYawDeg,
                    angularYawVelDeg = angularYawVelDeg,
                    bodyPitchDeg = bodyPitchDeg,
                    angularPitchVelDeg = angularPitchVelDeg,
                    bodyRollDeg = bodyRollDeg,
                    angularRollVelDeg = angularRollVelDeg,
                    massKg = mass,
                    comWorldX = comWorldX,
                    comWorldY = simY - CharacterPhysicalState.postureComOffsetY(postureMode),
                    supportSurfaceId = standingSurface?.id,
                    isGrounded = isGrounded,
                    isAirborne = !isGrounded,
                    isSitting = postureMode == PhysicalPostureMode.SITTING,
                    isLyingDown = postureMode == PhysicalPostureMode.LYING_DOWN,
                    isCrouching = postureMode == PhysicalPostureMode.CROUCHING || hasPendingJump,
                    postureMode = postureMode,
                    leftFootContact = if (isGrounded) Offset(simX - halfFoot, simY) else null,
                    rightFootContact = if (isGrounded) Offset(simX + halfFoot, simY) else null,
                    moveIntentX = inputMoveX,
                    moveIntentY = inputMoveY,
                    timestampSec = simTimeSec,
                    tickIndex = tickCount
                )
            )
        }

        if (accumulatorSec > fixedDt * 2f) {
            accumulatorSec = 0f
        }
        val interpAlpha = (accumulatorSec / fixedDt).coerceIn(0f, 1f)
        worldX = simX
        worldY = simY

        // Ensure valid secondary motion result even if substeps == 0 on very high refresh displays (e.g. 120Hz)
        val secResult = lastSecondaryMotion ?: secondaryPhysics.step(
            dtSec = clampedDt,
            rootX = simX,
            rootY = simY,
            headTiltDeg = safeHeadTilt,
            torsoLeanDeg = safeTorsoLean,
            isLiteMode = isLiteMode
        ).also { lastSecondaryMotion = it }

        val interpSnap = physicalState.interpolated(interpAlpha)

        if (!wasGrounded && isGrounded && !landedThisFrame) {
            landedThisFrame = true
        }

        val deceleratingStop = isGrounded && !applyInputDrive && abs(velocityX) > 14f
        lastFrictionOutcome = frameFrictionOutcome
        lastLandingCompression = frameLandingCompression

        return PhysicsStepOutcome(
            x = KinematicsSanitizer.sanitizeFloat(simX, safeCurX, -4000f, 8000f),
            y = KinematicsSanitizer.sanitizeFloat(simY, safeCurY, -4000f, 8000f),
            velocity = Velocity(
                vx = KinematicsSanitizer.sanitizeFloat(velocity.vx, 0f, -config.maxHorizontalSpeed, config.maxHorizontalSpeed),
                vy = KinematicsSanitizer.sanitizeFloat(velocity.vy, 0f, -config.terminalVelocity, config.terminalVelocity)
            ),
            isGrounded = isGrounded,
            landedThisFrame = landedThisFrame,
            impactSpeed = KinematicsSanitizer.sanitizeFloat(impactSpeed, 0f, 0f, config.terminalVelocity),
            lostSupportThisFrame = lostSupportThisFrame,
            balanceStability = KinematicsSanitizer.sanitizeFloat(balanceStability, 1f, 0f, 1f),
            contactResult = latestContact,
            secondaryMotion = secResult,
            bodyYawDeg = interpSnap.bodyYawDeg,
            angularYawVelDeg = interpSnap.angularYawVelDeg,
            centerOfMassOffsetX = KinematicsSanitizer.sanitizeFloat(
                interpSnap.comWorldX - interpSnap.x,
                0f,
                -10f,
                10f
            ),
            accelerationX = KinematicsSanitizer.sanitizeFloat(linearAccelerationX, 0f, -20_000f, 20_000f),
            accelerationY = KinematicsSanitizer.sanitizeFloat(linearAccelerationY, 0f, -20_000f, 20_000f),
            bodyPitchDeg = interpSnap.bodyPitchDeg,
            bodyRollDeg = interpSnap.bodyRollDeg,
            interpolatedX = KinematicsSanitizer.sanitizeFloat(interpSnap.x, simX, -4000f, 8000f),
            interpolatedY = KinematicsSanitizer.sanitizeFloat(interpSnap.y, simY, -4000f, 8000f),
            isDeceleratingToStop = deceleratingStop,
            balanceAssessment = lastBalanceAssessment,
            recoveryOutcome = lastRecoveryOutcome,
            isJumpAnticipating = hasPendingJump,
            pendulumAngleDeg = pendulumAngleDeg,
            postureMode = postureMode,
            interpolationAlpha = interpAlpha,
            interpolatedSnapshot = interpSnap,
            frictionOutcome = frameFrictionOutcome,
            flungOffThisFrame = flungOffThisFrame,
            landingCompression = frameLandingCompression
        )
    }

    fun reset() {
        velocity = Velocity(0f, 0f)
        linearAccelerationX = 0f
        linearAccelerationY = 0f
        queuedExternalForceX = 0f
        queuedExternalForceY = 0f
        hasPendingJump = false
        jumpAnticipationRemainingSec = 0f
        isGrounded = true
        isGliding = false
        isPaused = false
        standingSurface = null
        postureMode = PhysicalPostureMode.STANDING
        pendulumAngleDeg = 0f
        pendulumAngularVelDeg = 0f
        lastImpactSpeed = 0f
        balanceStability = 1.0f
        lastBalanceAssessment = BalanceAssessment()
        lastRecoveryOutcome = RecoveryOutcome()
        lastFrictionOutcome = FrictionGripOutcome.HOLD_FOOTING
        lastLandingCompression = 0f
        bodyYawDeg = 0f
        angularYawVelDeg = 0f
        bodyPitchDeg = 0f
        angularPitchVelDeg = 0f
        bodyRollDeg = 0f
        angularRollVelDeg = 0f
        accumulatorSec = 0f
        simTimeSec = 0f
        tickCount = 0L
        physicalState.reset(worldX, worldY, mass)
        secondaryPhysics.resetToRest()
        lastSecondaryMotion = null
    }
}
