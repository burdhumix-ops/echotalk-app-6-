package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

enum class PhysicalObjectType(val displayTag: String) {
    BOUNCING_BALL("bouncing_ball"),
    SMALL_PILLOW("small_pillow"),
    SOFT_CUSHION("soft_cushion"),
    DESK_BLOCK("desk_block")
}

data class ObjectPhysicsProfile(
    val mass: Float = 1.0f,
    val friction: Float = 0.65f,
    val restitution: Float = 0.55f,
    val gravityScale: Float = 1.0f,
    val airDrag: Float = 0.04f,
    val rollFactor: Float = 0.8f,
    val canBePickedUp: Boolean = true,
    val canRoll: Boolean = false
)

/**
 * Interactive physical object obeying EchoTalks screen-space coordinates and [PhysicsEngine] gravity/collisions.
 */
data class PhysicalObject(
    val id: String,
    val type: PhysicalObjectType,
    var x: Float,
    var y: Float, // Bottom-center contact point in screen space
    var vx: Float = 0f,
    var vy: Float = 0f,
    val width: Float = 26f,
    val height: Float = 26f,
    val physicsProfile: ObjectPhysicsProfile = ObjectPhysicsProfile(),
    var rotationDeg: Float = 0f,
    var isHeldByCharacter: Boolean = false,
    var isSettled: Boolean = false,
    var supportSurfaceId: String? = null,
    val canPush: Boolean = true,
    val canPull: Boolean = true,
    val canPickup: Boolean = physicsProfile.canBePickedUp
) {
    fun bounds(): Rect = Rect(
        left = x - width * 0.5f,
        top = y - height,
        right = x + width * 0.5f,
        bottom = y
    )
}

/**
 * Resolves collisions of [PhysicalObject] instances against [SurfaceRegistry] platforms, walls, and viewport bounds.
 */
class ObjectCollider {
    fun evaluateGroundSupport(obj: PhysicalObject, registry: SurfaceRegistry): SurfaceData? {
        val surfaces = registry.getWalkableSurfaces()
        return surfaces
            .filter { s ->
                obj.x + obj.width * 0.35f >= s.bounds.left &&
                    obj.x - obj.width * 0.35f <= s.bounds.right &&
                    obj.y >= s.bounds.top - 4f &&
                    obj.y <= s.bounds.top + 14f
            }
            .minByOrNull { abs(it.bounds.top - obj.y) }
    }

    fun stepCollision(
        obj: PhysicalObject,
        dtSec: Float,
        gravityPxSec2: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        registry: SurfaceRegistry
    ) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        if (!obj.x.isFinite() || !obj.y.isFinite() || !obj.vx.isFinite() || !obj.vy.isFinite()) {
            obj.x = (viewportWidth.takeIf { it.isFinite() && it > 20f } ?: 420f) * 0.5f
            obj.y = (viewportHeight.takeIf { it.isFinite() && it > 20f } ?: 860f) * 0.78f
            obj.vx = 0f
            obj.vy = 0f
        }
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.05f)
        if (obj.isHeldByCharacter) {
            obj.vx = 0f
            obj.vy = 0f
            obj.isSettled = false
            obj.supportSurfaceId = null
            return
        }

        val currentSupport = evaluateGroundSupport(obj, registry)
        val groundedOnSurface = currentSupport != null && obj.vy >= 0f
        val effectiveFloorY = (viewportHeight - 8f).coerceAtLeast(80f)
        val groundedOnViewportFloor = obj.y >= effectiveFloorY - 0.5f && obj.vy >= 0f

        if (!groundedOnSurface && !groundedOnViewportFloor) {
            obj.vy = (obj.vy + gravityPxSec2 * obj.physicsProfile.gravityScale * safeDt).coerceAtMost(980f)
            obj.isSettled = false
        }

        val prevY = obj.y
        obj.x += obj.vx * safeDt
        obj.y += obj.vy * safeDt

        // Roll rotation for spheres/balls when moving horizontally
        if (obj.physicsProfile.canRoll) {
            obj.rotationDeg = (obj.rotationDeg + obj.vx * safeDt * obj.physicsProfile.rollFactor * 2.2f) % 360f
        }

        // Solid horizontal walls & viewport edges
        val halfW = obj.width * 0.5f
        if (viewportWidth > obj.width + 16f) {
            if (obj.x - halfW < 10f) {
                obj.x = 10f + halfW
                obj.vx = abs(obj.vx) * obj.physicsProfile.restitution
            } else if (obj.x + halfW > viewportWidth - 10f) {
                obj.x = viewportWidth - 10f - halfW
                obj.vx = -abs(obj.vx) * obj.physicsProfile.restitution
            }
        }

        val solidWalls = registry.getSolidSurfaces()
        val rect = obj.bounds()
        for (wall in solidWalls) {
            if (!wall.isOneWay && wall.bounds.overlaps(rect)) {
                if (obj.y > wall.bounds.top + 8f && obj.y - obj.height < wall.bounds.bottom - 4f) {
                    if (obj.x < wall.bounds.center.x) {
                        obj.x = wall.bounds.left - halfW
                        obj.vx = -abs(obj.vx) * obj.physicsProfile.restitution
                    } else {
                        obj.x = wall.bounds.right + halfW
                        obj.vx = abs(obj.vx) * obj.physicsProfile.restitution
                    }
                }
            }
        }

        // Check surface landing
        val landedSurface = registry.getWalkableSurfaces()
            .filter { s ->
                obj.x + halfW * 0.7f >= s.bounds.left &&
                    obj.x - halfW * 0.7f <= s.bounds.right &&
                    prevY <= s.bounds.top + 12f &&
                    obj.y >= s.bounds.top - 0.5f
            }
            .minByOrNull { abs(it.bounds.top - obj.y) }

        if (landedSurface != null && obj.vy >= 0f) {
            obj.y = landedSurface.bounds.top
            obj.supportSurfaceId = landedSurface.id
            if (obj.vy > 75f && obj.physicsProfile.restitution > 0.2f) {
                obj.vy = -obj.vy * obj.physicsProfile.restitution
            } else {
                obj.vy = 0f
            }
            val frictionDamp = (1f - (obj.physicsProfile.friction * landedSurface.friction).coerceIn(0.1f, 0.98f) * dtSec * 6.5f)
                .coerceIn(0f, 1f)
            obj.vx *= frictionDamp
        } else if (obj.y >= effectiveFloorY) {
            obj.y = effectiveFloorY
            obj.supportSurfaceId = null
            if (obj.vy > 75f && obj.physicsProfile.restitution > 0.2f) {
                obj.vy = -obj.vy * obj.physicsProfile.restitution
            } else {
                obj.vy = 0f
            }
            val floorDamp = (1f - obj.physicsProfile.friction * dtSec * 6.5f).coerceIn(0f, 1f)
            obj.vx *= floorDamp
        } else {
            obj.supportSurfaceId = null
            val drag = (1f - obj.physicsProfile.airDrag * dtSec * 4f).coerceIn(0.85f, 1f)
            obj.vx *= drag
        }

        if (abs(obj.vx) < 4f) obj.vx = 0f
        if (abs(obj.vy) < 4f && (landedSurface != null || obj.y >= effectiveFloorY - 0.5f)) {
            obj.vy = 0f
        }
        obj.isSettled = (obj.vx == 0f && obj.vy == 0f && !obj.isHeldByCharacter)
    }
}

/**
 * Local registry cataloging lightweight physical companion objects.
 */
class ObjectRegistry {
    private val lock = Any()
    private val objects = linkedMapOf<String, PhysicalObject>()

    fun registerObject(obj: PhysicalObject) {
        synchronized(lock) {
            objects[obj.id] = obj
        }
    }

    fun unregisterObject(id: String) {
        synchronized(lock) {
            objects.remove(id)
        }
    }

    fun getObject(id: String): PhysicalObject? = synchronized(lock) { objects[id] }

    fun getAllObjects(): List<PhysicalObject> = synchronized(lock) { objects.values.toList() }

    fun findNearestReachable(
        x: Float,
        y: Float,
        maxRadiusPx: Float = 220f
    ): PhysicalObject? {
        return getAllObjects()
            .map { obj -> obj to hypot(obj.x - x, obj.y - y) }
            .filter { it.second <= maxRadiusPx }
            .minByOrNull { it.second }
            ?.first
    }

    fun clear() {
        synchronized(lock) {
            objects.clear()
        }
    }

    /**
     * Spawns the initial lightweight object set at valid resting positions away from the
     * character's immediate face/spawn point so objects never pop awkwardly in front of him.
     */
    fun ensureDefaultObjects(
        viewportWidth: Float,
        viewportHeight: Float,
        characterX: Float,
        characterY: Float,
        registry: SurfaceRegistry
    ) {
        if (viewportWidth <= 120f || viewportHeight <= 160f) return
        synchronized(lock) {
            if (objects.isNotEmpty()) return
        }

        val floorY = (viewportHeight * 0.84f).coerceIn(140f, viewportHeight - 18f)
        val walkable = registry.getWalkableSurfaces().firstOrNull {
            it.bounds.width >= 90f && it.bounds.top in (viewportHeight * 0.35f)..(viewportHeight * 0.88f)
        }

        val leftSafeX = if (abs(characterX - viewportWidth * 0.24f) > 56f) viewportWidth * 0.24f else viewportWidth * 0.72f
        val ballX = walkable?.let { (it.bounds.left + 38f).coerceIn(32f, viewportWidth - 32f) } ?: leftSafeX
        val ballY = walkable?.bounds?.top ?: floorY

        val pillowX = (viewportWidth * 0.76f).let { candidate ->
            if (abs(candidate - characterX) < 52f && abs(candidate - ballX) < 52f) viewportWidth * 0.36f else candidate
        }
        val pillowY = if (abs(pillowX - ballX) < 40f) floorY else (walkable?.bounds?.top ?: floorY)

        registerObject(
            PhysicalObject(
                id = "prop_bouncing_ball",
                type = PhysicalObjectType.BOUNCING_BALL,
                x = ballX,
                y = ballY,
                width = 24f,
                height = 24f,
                physicsProfile = ObjectPhysicsProfile(
                    mass = 0.75f,
                    friction = 0.28f,
                    restitution = 0.76f,
                    rollFactor = 1.15f,
                    canBePickedUp = true,
                    canRoll = true
                )
            )
        )

        registerObject(
            PhysicalObject(
                id = "prop_small_pillow",
                type = PhysicalObjectType.SMALL_PILLOW,
                x = pillowX,
                y = pillowY,
                width = 34f,
                height = 20f,
                physicsProfile = ObjectPhysicsProfile(
                    mass = 1.25f,
                    friction = 0.86f,
                    restitution = 0.14f,
                    canBePickedUp = true,
                    canRoll = false
                )
            )
        )
    }

    fun spawnToy(
        type: PhysicalObjectType,
        x: Float,
        y: Float,
        vx: Float = 0f,
        vy: Float = 0f,
        maxObjects: Int = 6
    ): PhysicalObject {
        val safeX = KinematicsSanitizer.sanitizeFloat(x, 200f, 24f, 4000f)
        val safeY = KinematicsSanitizer.sanitizeFloat(y, 400f, 40f, 4000f)
        val (w, h, profile) = when (type) {
            PhysicalObjectType.BOUNCING_BALL -> Triple(
                24f, 24f,
                ObjectPhysicsProfile(mass = 0.72f, friction = 0.24f, restitution = 0.80f, rollFactor = 1.25f, canBePickedUp = true, canRoll = true)
            )
            PhysicalObjectType.SMALL_PILLOW -> Triple(
                34f, 20f,
                ObjectPhysicsProfile(mass = 1.25f, friction = 0.86f, restitution = 0.16f, canBePickedUp = true, canRoll = false)
            )
            PhysicalObjectType.SOFT_CUSHION -> Triple(
                42f, 22f,
                ObjectPhysicsProfile(mass = 1.45f, friction = 0.82f, restitution = 0.22f, canBePickedUp = true, canRoll = false)
            )
            PhysicalObjectType.DESK_BLOCK -> Triple(
                26f, 26f,
                ObjectPhysicsProfile(mass = 1.65f, friction = 0.74f, restitution = 0.32f, rollFactor = 0.55f, canBePickedUp = true, canRoll = true)
            )
        }
        val obj = PhysicalObject(
            id = "prop_${type.displayTag}_${System.nanoTime() and 0xFFFF}",
            type = type,
            x = safeX,
            y = safeY,
            vx = KinematicsSanitizer.sanitizeFloat(vx, 0f, -600f, 600f),
            vy = KinematicsSanitizer.sanitizeFloat(vy, 0f, -600f, 600f),
            width = w,
            height = h,
            physicsProfile = profile
        )
        synchronized(lock) {
            if (objects.size >= maxObjects) {
                val oldestKey = objects.keys.firstOrNull { !objects[it]!!.isHeldByCharacter }
                if (oldestKey != null) objects.remove(oldestKey)
            }
            objects[obj.id] = obj
        }
        return obj
    }

    companion object {
        val instance = ObjectRegistry()
    }
}

/**
 * Orchestrates pushing, pulling, picking up, carrying, dropping, and bouncing physical objects.
 */
class ObjectInteractionController {
    var heldObjectId: String? = null
        private set

    fun pushObject(obj: PhysicalObject, pushImpulseX: Float, liftImpulseY: Float = -140f): Boolean {
        if (!obj.canPush || obj.isHeldByCharacter) return false
        val safePush = KinematicsSanitizer.sanitizeFloat(pushImpulseX, 0f, -600f, 600f)
        val safeLift = KinematicsSanitizer.sanitizeFloat(liftImpulseY, -140f, -500f, 0f)
        val safeMass = obj.physicsProfile.mass.coerceAtLeast(0.4f)
        obj.vx = (obj.vx + safePush / safeMass).coerceIn(-420f, 420f)
        obj.vy = minOf(obj.vy, safeLift / obj.physicsProfile.mass.coerceAtLeast(0.5f))
        obj.isSettled = false
        return true
    }

    fun pullObjectToward(obj: PhysicalObject, characterX: Float, pullSpeedPx: Float = 155f): Boolean {
        if (!obj.canPull || obj.isHeldByCharacter || !characterX.isFinite()) return false
        val dir = sign(characterX - obj.x).let { if (abs(it) < 0.01f) 1f else it }
        obj.vx = dir * KinematicsSanitizer.sanitizeFloat(pullSpeedPx, 155f, 10f, 420f)
        obj.isSettled = false
        return true
    }

    fun pickUpObject(obj: PhysicalObject, characterX: Float, characterY: Float): Boolean {
        if (!obj.canPickup) return false
        val dist = hypot(obj.x - characterX, obj.y - characterY)
        if (dist > 88f) return false
        heldObjectId = obj.id
        obj.isHeldByCharacter = true
        obj.vx = 0f
        obj.vy = 0f
        obj.isSettled = false
        return true
    }

    fun dropHeldObject(
        registry: ObjectRegistry,
        throwVx: Float = 75f,
        throwVy: Float = -110f
    ): PhysicalObject? {
        val id = heldObjectId ?: return null
        heldObjectId = null
        val obj = registry.getObject(id) ?: return null
        obj.isHeldByCharacter = false
        obj.vx = throwVx
        obj.vy = throwVy
        obj.isSettled = false
        return obj
    }

    fun syncHeldObjectWithCharacter(
        registry: ObjectRegistry,
        characterX: Float,
        characterY: Float,
        facingRight: Boolean
    ) {
        val id = heldObjectId ?: return
        val obj = registry.getObject(id) ?: run {
            heldObjectId = null
            return
        }
        obj.x = characterX + if (facingRight) 20f else -20f
        obj.y = characterY - 26f
        obj.isSettled = false
    }

    fun syncHeldObjectToHand(
        registry: ObjectRegistry,
        handX: Float,
        handY: Float
    ) {
        val id = heldObjectId ?: return
        val obj = registry.getObject(id) ?: run {
            heldObjectId = null
            return
        }
        val safeX = KinematicsSanitizer.sanitizeFloat(handX, obj.x, -2000f, 12000f)
        val safeY = KinematicsSanitizer.sanitizeFloat(handY, obj.y, -2000f, 12000f)
        obj.x = safeX
        obj.y = safeY + obj.height * 0.5f
        obj.vx = 0f
        obj.vy = 0f
        obj.isSettled = false
    }
}

/**
 * Unifies [ObjectRegistry], [ObjectCollider], and [ObjectInteractionController] on the fixed
 * physics timestep of [PhysicsEngine].
 */
class PhysicalObjectSystem(
    val registry: ObjectRegistry = ObjectRegistry.instance,
    val collider: ObjectCollider = ObjectCollider(),
    val interactionController: ObjectInteractionController = ObjectInteractionController()
) {
    private var accumulatorSec: Float = 0f
    private var hasExactHandSyncThisFrame: Boolean = false

    val heldObjectId: String?
        get() = interactionController.heldObjectId

    fun syncHeldObjectHandPosition(handX: Float, handY: Float) {
        interactionController.syncHeldObjectToHand(registry, handX, handY)
        hasExactHandSyncThisFrame = true
    }

    fun step(
        dtSec: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        characterX: Float,
        characterY: Float,
        facingRight: Boolean,
        physicsEngine: PhysicsEngine,
        surfaceRegistry: SurfaceRegistry = SurfaceRegistry.instance,
        spawnDefaultsIfEmpty: Boolean = true,
        isPaused: Boolean = false
    ) {
        if (isPaused || physicsEngine.isPaused || dtSec <= 0f) return
        if (spawnDefaultsIfEmpty) {
            registry.ensureDefaultObjects(viewportWidth, viewportHeight, characterX, characterY, surfaceRegistry)
        }

        if (!hasExactHandSyncThisFrame) {
            interactionController.syncHeldObjectWithCharacter(registry, characterX, characterY, facingRight)
        }
        hasExactHandSyncThisFrame = false

        val objects = registry.getAllObjects()
        if (objects.isEmpty()) return

        val clampedDt = dtSec.coerceIn(0.001f, 0.05f)
        accumulatorSec += clampedDt
        val fixedDt = physicsEngine.config.fixedTimestepSec
        var steps = 0

        while (accumulatorSec >= fixedDt && steps < physicsEngine.config.maxSubsteps) {
            steps++
            accumulatorSec -= fixedDt
            for (obj in objects) {
                collider.stepCollision(
                    obj = obj,
                    dtSec = fixedDt,
                    gravityPxSec2 = physicsEngine.gravity,
                    viewportWidth = viewportWidth.coerceAtLeast(360f),
                    viewportHeight = viewportHeight.coerceAtLeast(640f),
                    registry = surfaceRegistry
                )
            }
        }
        if (accumulatorSec > fixedDt * 2f) accumulatorSec = 0f
    }

    data class CharacterObjectInteractionResult(
        val kickedBall: Boolean = false,
        val bouncedTrampoline: Boolean = false,
        val trampolineVelocityY: Float = 0f,
        val contactedObject: PhysicalObject? = null
    )

    /**
     * Resolves real physical character-vs-toy collisions: running/walking kicks rolling balls
     * naturally across the stage, while landing atop a pillow/cushion rebounds him upward like a trampoline.
     */
    fun resolveCharacterCollisions(
        characterX: Float,
        characterY: Float,
        charVx: Float,
        charVy: Float
    ): CharacterObjectInteractionResult {
        val all = registry.getAllObjects()
        if (all.isEmpty()) return CharacterObjectInteractionResult()
        var kickedBall = false
        var bouncedTrampoline = false
        var trampolineVy = 0f
        var hitObj: PhysicalObject? = null

        for (obj in all) {
            if (obj.isHeldByCharacter) continue
            val dx = obj.x - characterX
            val dy = obj.y - characterY
            val overlapX = abs(dx) < (obj.width * 0.62f + 16f)
            val overlapY = abs(dy) < (obj.height * 0.8f + 18f)
            if (!overlapX || !overlapY) continue

            if ((obj.type == PhysicalObjectType.SMALL_PILLOW || obj.type == PhysicalObjectType.SOFT_CUSHION) &&
                charVy > 65f &&
                characterY <= obj.y + 8f &&
                characterY >= obj.bounds().top - 12f
            ) {
                bouncedTrampoline = true
                trampolineVy = if (obj.type == PhysicalObjectType.SOFT_CUSHION) -375f else -315f
                obj.vy = 60f
                obj.isSettled = false
                hitObj = obj
            } else if (obj.canPush && abs(charVx) > 22f) {
                val kickDir = if (abs(dx) > 1f) sign(dx) else sign(charVx)
                val impulseX = kickDir * (140f + abs(charVx) * 0.95f).coerceAtMost(380f)
                val liftY = if (obj.type == PhysicalObjectType.BOUNCING_BALL) -165f else -60f
                interactionController.pushObject(obj, pushImpulseX = impulseX, liftImpulseY = liftY)
                kickedBall = true
                hitObj = obj
            }
        }
        return CharacterObjectInteractionResult(
            kickedBall = kickedBall,
            bouncedTrampoline = bouncedTrampoline,
            trampolineVelocityY = trampolineVy,
            contactedObject = hitObj
        )
    }

    fun spawnPlayToy(
        type: PhysicalObjectType,
        viewportWidth: Float,
        viewportHeight: Float,
        characterX: Float,
        characterY: Float
    ): PhysicalObject {
        val vpW = viewportWidth.coerceAtLeast(360f)
        val vpH = viewportHeight.coerceAtLeast(640f)
        val offsetDir = if (characterX > vpW * 0.5f) -1f else 1f
        val spawnX = (characterX + offsetDir * 64f).coerceIn(32f, vpW - 32f)
        val spawnY = (characterY - 80f).coerceIn(80f, vpH - 40f)
        return registry.spawnToy(
            type = type,
            x = spawnX,
            y = spawnY,
            vx = -offsetDir * 55f,
            vy = -120f
        )
    }

    fun tossToyTowardCharacter(characterX: Float, characterY: Float): PhysicalObject? {
        val target = registry.getAllObjects().firstOrNull { !it.isHeldByCharacter } ?: return null
        val dir = sign(characterX - target.x).let { if (abs(it) < 0.01f) 1f else it }
        interactionController.pushObject(target, pushImpulseX = dir * 240f, liftImpulseY = -260f)
        return target
    }

    fun handleUserTapNearObject(
        tapPoint: Offset,
        registrySnapshot: List<PhysicalObject> = registry.getAllObjects()
    ): PhysicalObject? {
        val hit = registrySnapshot.firstOrNull { obj ->
            val r = obj.bounds()
            tapPoint.x in (r.left - 18f)..(r.right + 18f) &&
                tapPoint.y in (r.top - 18f)..(r.bottom + 18f)
        } ?: return null
        val pushDir = if (hit.x >= tapPoint.x) 180f else -180f
        interactionController.pushObject(hit, pushImpulseX = pushDir, liftImpulseY = -210f)
        return hit
    }
}
