package co.znxdnd.echotalk.companion.interaction

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.physics.CharacterCollider
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

/**
 * Spring constraint governing displacement, velocity, and restoring force for an interactive UI element.
 */
data class SpringConstraint(
    val stiffness: Float = 120f,
    val damping: Float = 16f,
    val maxDisplacement: Float = 96f,
    val restLength: Float = 0f
) {
    fun computeRestoringAcceleration(displacement: Float, velocity: Float): Float {
        val safeD = KinematicsSanitizer.sanitizeFloat(displacement, 0f, -1000f, 1000f)
        val safeV = KinematicsSanitizer.sanitizeFloat(velocity, 0f, -5000f, 5000f)
        val stretch = safeD - restLength
        return KinematicsSanitizer.sanitizeFloat(-stiffness * stretch - damping * safeV, 0f, -50_000f, 50_000f)
    }
}

/**
 * Maintains physical hand-to-anchor contact within arm joint limits and triggers
 * break-away if stretched beyond ergonomic reach or overridden by the user.
 */
data class GrabConstraint(
    val elementId: String,
    val anchor: InteractionAnchor,
    val anchorWorldPos: Offset,
    val handSide: String = "right",
    val maxArmLengthPx: Float = 56f,
    val currentHandPos: Offset = anchorWorldPos,
    val tensionRatio: Float = 0f,
    val isActive: Boolean = true
) {
    fun evaluateStrain(shoulderWorldPos: Offset, updatedAnchorPos: Offset): GrabConstraint {
        val dx = updatedAnchorPos.x - shoulderWorldPos.x
        val dy = updatedAnchorPos.y - shoulderWorldPos.y
        val dist = hypot(dx, dy)
        val tension = (dist / maxArmLengthPx.coerceAtLeast(16f)).coerceIn(0f, 1.5f)
        val clampedDist = dist.coerceAtMost(maxArmLengthPx)
        val clampedHand = if (dist > 0.001f) {
            Offset(
                shoulderWorldPos.x + (dx / dist) * clampedDist,
                shoulderWorldPos.y + (dy / dist) * clampedDist
            )
        } else {
            updatedAnchorPos
        }
        return copy(
            anchorWorldPos = updatedAnchorPos,
            currentHandPos = clampedHand,
            tensionRatio = tension,
            isActive = dist <= maxArmLengthPx * 1.35f
        )
    }
}

enum class ContactState {
    NO_CONTACT,
    APPROACHING,
    REACHING_HAND,
    ESTABLISHED_GRAB,
    PULLING_ACTIVE,
    RELEASING_ELASTIC,
    CANCELLED_BY_USER
}

data class InteractionMotionState(
    val phase: ContactState = ContactState.NO_CONTACT,
    val targetElementId: String? = null,
    val targetAnchor: InteractionAnchor? = null,
    val desiredMoveX: Float = 0f,
    val armReachProgress: Float = 0f,       // 0..1 smooth arm extension toward anchor
    val targetHandWorldPos: Offset? = null, // non-null when reaching/grabbing
    val counterbalanceLeanDeg: Float = 0f,
    val pullForceX: Float = 0f,
    val pullForceY: Float = 0f,
    val activeGrab: GrabConstraint? = null,
    val reactionForceX: Float = 0f,
    val reactionForceY: Float = 0f,
    val wristOrientationDeg: Float = 0f,
    val gripStrengthRatio: Float = 1f
)

/**
 * Computes physical pull/push force exerted by the companion from velocity, mass, and pull stance.
 */
data class InteractionForce(
    val forceX: Float = 0f,
    val forceY: Float = 0f
) {
    val magnitude: Float get() = hypot(forceX, forceY)

    companion object {
        fun computePullForce(
            pullDirectionX: Float,
            pullDirectionY: Float,
            characterVelocityX: Float,
            pullStrength: Float = 9600f,
            mass: Float = 1.0f
        ): InteractionForce {
            val safeDx = KinematicsSanitizer.sanitizeFloat(pullDirectionX, 1f, -10f, 10f)
            val safeDy = KinematicsSanitizer.sanitizeFloat(pullDirectionY, 0f, -10f, 10f)
            val safeVx = KinematicsSanitizer.sanitizeFloat(characterVelocityX, 0f, -1000f, 1000f)
            val safeStrength = KinematicsSanitizer.sanitizeFloat(pullStrength, 9600f, 0f, 50_000f)
            val safeMass = KinematicsSanitizer.sanitizeFloat(mass, 1.0f, 0.4f, 20f)
            val len = hypot(safeDx, safeDy).coerceAtLeast(0.001f)
            val nx = safeDx / len
            val ny = safeDy / len
            val momentumAssist = safeVx * 6.5f
            return InteractionForce(
                forceX = KinematicsSanitizer.sanitizeFloat((nx * safeStrength + momentumAssist) / safeMass, 0f, -50_000f, 50_000f),
                forceY = KinematicsSanitizer.sanitizeFloat((ny * safeStrength * 0.25f) / safeMass, 0f, -50_000f, 50_000f)
            )
        }
    }
}

data class ElasticElementRuntimeState(
    val elementId: String,
    val displacementX: Float = 0f,
    val displacementY: Float = 0f,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
    val expansionProgress: Float = 0f, // 0 = rest/compact, 1 = expanded
    val isHeldByCompanion: Boolean = false,
    val isReleasingElastic: Boolean = false
)

/**
 * Handles elastic spring recovery cleanly when the companion releases an interactive component.
 */
class ReleaseHandler {
    fun beginRelease(state: ElasticElementRuntimeState): ElasticElementRuntimeState {
        return state.copy(
            isHeldByCompanion = false,
            isReleasingElastic = true
        )
    }

    fun isSettled(state: ElasticElementRuntimeState, tolerancePx: Float = 0.6f): Boolean {
        return !state.isHeldByCompanion &&
            abs(state.displacementX) <= tolerancePx &&
            abs(state.displacementY) <= tolerancePx &&
            abs(state.velocityX) <= 3.0f &&
            abs(state.velocityY) <= 3.0f
    }
}

/**
 * Drives 1D/2D spring physics for interactive UI surfaces (such as the expandable BottomNavBar)
 * so companion pulling moves the bar smoothly through forces and release returns it elastically.
 */
class ElasticInteractionController(
    private val releaseHandler: ReleaseHandler = ReleaseHandler()
) {
    private val lock = Any()
    private val states = linkedMapOf<String, ElasticElementRuntimeState>()
    private val profiles = linkedMapOf<String, InteractionPhysicsProfile>()

    private val _barPullProgress = MutableStateFlow(0f)
    val barPullProgress: StateFlow<Float> = _barPullProgress.asStateFlow()

    private val _barDisplacementPx = MutableStateFlow(0f)
    val barDisplacementPx: StateFlow<Float> = _barDisplacementPx.asStateFlow()

    fun applyForce(
        elementId: String,
        force: InteractionForce,
        dtSec: Float,
        profile: InteractionPhysicsProfile = InteractionPhysicsProfile()
    ): ElasticElementRuntimeState {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.04f)
        val fx = KinematicsSanitizer.sanitizeFloat(force.forceX, 0f, -50_000f, 50_000f)
        val fy = KinematicsSanitizer.sanitizeFloat(force.forceY, 0f, -50_000f, 50_000f)
        return synchronized(lock) {
            profiles[elementId] = profile
            val cur = states[elementId] ?: ElasticElementRuntimeState(elementId)
            val spring = SpringConstraint(
                stiffness = profile.springStiffness,
                damping = profile.springDamping,
                maxDisplacement = profile.maxPullDisplacementPx
            )
            val mass = profile.mass.coerceAtLeast(0.4f)
            val ax = (fx * profile.pullSensitivity + spring.computeRestoringAcceleration(cur.displacementX, cur.velocityX)) / mass
            val ay = (fy * profile.pullSensitivity + spring.computeRestoringAcceleration(cur.displacementY, cur.velocityY)) / mass

            val nextVx = KinematicsSanitizer.sanitizeFloat(cur.velocityX + ax * safeDt, 0f, -5000f, 5000f)
            val nextVy = KinematicsSanitizer.sanitizeFloat(cur.velocityY + ay * safeDt, 0f, -5000f, 5000f)
            val nextDx = KinematicsSanitizer.sanitizeFloat(cur.displacementX + nextVx * safeDt, 0f, -profile.maxPullDisplacementPx, profile.maxPullDisplacementPx)
            val nextDy = KinematicsSanitizer.sanitizeFloat(cur.displacementY + nextVy * safeDt, 0f, -profile.maxPullDisplacementPx * 0.35f, profile.maxPullDisplacementPx * 0.35f)
            val expProg = KinematicsSanitizer.sanitizeFloat(abs(nextDx) / profile.maxPullDisplacementPx.coerceAtLeast(1f), 0f, 0f, 1f)

            val updated = cur.copy(
                displacementX = nextDx,
                displacementY = nextDy,
                velocityX = nextVx,
                velocityY = nextVy,
                expansionProgress = expProg,
                isHeldByCompanion = true,
                isReleasingElastic = false
            )
            states[elementId] = updated
            publishIfBottomBarLocked(updated)
            updated
        }
    }

    fun release(elementId: String): ElasticElementRuntimeState? {
        return synchronized(lock) {
            val cur = states[elementId] ?: return@synchronized null
            val released = releaseHandler.beginRelease(cur)
            states[elementId] = released
            publishIfBottomBarLocked(released)
            released
        }
    }

    fun cancelImmediate(elementId: String) {
        synchronized(lock) {
            val cur = states[elementId] ?: return
            val released = cur.copy(isHeldByCompanion = false, isReleasingElastic = true)
            states[elementId] = released
            publishIfBottomBarLocked(released)
        }
    }

    fun stepAll(dtSec: Float) {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.04f)
        synchronized(lock) {
            val keys = states.keys.toList()
            for (id in keys) {
                val cur = states[id] ?: continue
                if (cur.isHeldByCompanion) continue
                val profile = profiles[id] ?: InteractionPhysicsProfile()
                val spring = SpringConstraint(
                    stiffness = profile.springStiffness,
                    damping = profile.springDamping,
                    maxDisplacement = profile.maxPullDisplacementPx
                )
                val ax = spring.computeRestoringAcceleration(cur.displacementX, cur.velocityX)
                val ay = spring.computeRestoringAcceleration(cur.displacementY, cur.velocityY)
                val nextVx = KinematicsSanitizer.sanitizeFloat(cur.velocityX + ax * safeDt, 0f, -5000f, 5000f)
                val nextVy = KinematicsSanitizer.sanitizeFloat(cur.velocityY + ay * safeDt, 0f, -5000f, 5000f)
                val nextDx = KinematicsSanitizer.sanitizeFloat(cur.displacementX + nextVx * safeDt, 0f, -profile.maxPullDisplacementPx, profile.maxPullDisplacementPx)
                val nextDy = KinematicsSanitizer.sanitizeFloat(cur.displacementY + nextVy * safeDt, 0f, -profile.maxPullDisplacementPx, profile.maxPullDisplacementPx)

                var next = cur.copy(
                    displacementX = nextDx,
                    displacementY = nextDy,
                    velocityX = nextVx,
                    velocityY = nextVy,
                    expansionProgress = KinematicsSanitizer.sanitizeFloat(abs(nextDx) / profile.maxPullDisplacementPx.coerceAtLeast(1f), 0f, 0f, 1f)
                )
                if (releaseHandler.isSettled(next, profile.releaseSnapTolerancePx)) {
                    next = next.copy(
                        displacementX = 0f,
                        displacementY = 0f,
                        velocityX = 0f,
                        velocityY = 0f,
                        expansionProgress = 0f,
                        isReleasingElastic = false
                    )
                }
                states[id] = next
                publishIfBottomBarLocked(next)
            }
        }
    }

    fun getState(elementId: String): ElasticElementRuntimeState = synchronized(lock) {
        states[elementId] ?: ElasticElementRuntimeState(elementId)
    }

    fun clear() {
        synchronized(lock) {
            states.clear()
            profiles.clear()
            _barPullProgress.value = 0f
            _barDisplacementPx.value = 0f
        }
    }

    private fun publishIfBottomBarLocked(state: ElasticElementRuntimeState) {
        if (state.elementId == BOTTOM_NAV_BAR_ELEMENT_ID) {
            _barPullProgress.value = state.expansionProgress
            _barDisplacementPx.value = state.displacementX
        }
    }

    companion object {
        const val BOTTOM_NAV_BAR_ELEMENT_ID = "bottom_nav_bar_surface"
        val instance = ElasticInteractionController()
    }
}

/**
 * Guarantees user gestures and touches always take strict priority over autonomous character
 * behaviour, temporarily suspending autonomous UI play during user interaction.
 */
class InteractionPriorityManager(
    private val userPauseHoldMs: Long = 2_200L
) {
    private val lock = Any()
    private val elementLockUntilMs = linkedMapOf<String, Long>()
    private var globalUserSuppressionUntilMs: Long = 0L
    private var lastUserTapPoint: Offset? = null
    private var lastUserTapTimestampMs: Long = 0L

    @Volatile
    var isUserDraggingCharacter: Boolean = false
        private set

    fun notifyUserTouchedElement(elementId: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            elementLockUntilMs[elementId] = nowMs + userPauseHoldMs
            globalUserSuppressionUntilMs = maxOf(globalUserSuppressionUntilMs, nowMs + 1_100L)
            pruneExpiredLocked(nowMs)
        }
    }

    fun notifyUserUiActivity(tapPosition: Offset? = null, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            globalUserSuppressionUntilMs = maxOf(globalUserSuppressionUntilMs, nowMs + 950L)
            if (tapPosition != null && tapPosition.x.isFinite() && tapPosition.y.isFinite()) {
                lastUserTapPoint = tapPosition
                lastUserTapTimestampMs = nowMs
            }
        }
    }

    fun setUserDraggingCharacter(dragging: Boolean, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            isUserDraggingCharacter = dragging
            if (dragging) {
                globalUserSuppressionUntilMs = maxOf(globalUserSuppressionUntilMs, nowMs + 1_400L)
            }
        }
    }

    fun isAutonomousInteractionAllowed(elementId: String? = null, nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(lock) {
            if (isUserDraggingCharacter) return false
            if (nowMs < globalUserSuppressionUntilMs) return false
            if (elementId != null) {
                val lockedUntil = elementLockUntilMs[elementId] ?: 0L
                if (nowMs < lockedUntil) return false
            }
            return true
        }
    }

    fun shouldYieldActiveGrab(elementId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(lock) {
            if (isUserDraggingCharacter) return true
            val lockedUntil = elementLockUntilMs[elementId] ?: 0L
            return nowMs < lockedUntil
        }
    }

    fun recentUserTap(withinMs: Long = 2_400L, nowMs: Long = System.currentTimeMillis()): Offset? {
        synchronized(lock) {
            val pos = lastUserTapPoint ?: return null
            return if (nowMs - lastUserTapTimestampMs <= withinMs) pos else null
        }
    }

    fun clear() {
        synchronized(lock) {
            elementLockUntilMs.clear()
            globalUserSuppressionUntilMs = 0L
            isUserDraggingCharacter = false
            lastUserTapPoint = null
            lastUserTapTimestampMs = 0L
        }
    }

    private fun pruneExpiredLocked(nowMs: Long) {
        val it = elementLockUntilMs.entries.iterator()
        while (it.hasNext()) {
            if (nowMs >= it.next().value) it.remove()
        }
    }

    companion object {
        val instance = InteractionPriorityManager()
    }
}

/**
 * Orchestrates realistic physical UI interactions (approach -> arm reach -> Collider grip ->
 * spring pull force -> release -> elastic return) without hand teleportation or fighting the user.
 */
class UIInteractionController(
    val elasticController: ElasticInteractionController = ElasticInteractionController.instance,
    val priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance
) {
    private val forceManager: InteractionForceManager = InteractionForceManager(elasticController)

    var motionState: InteractionMotionState = InteractionMotionState()
        private set

    var currentGripPoint: GripPoint? = null
        private set

    var completedPullCount: Int = 0
        private set
    var lastInteractionEvent: String? = null
        private set
    var lastFailureReason: String? = null
        private set

    private var pullDirectionSign: Float = 1f
    private var activePullElapsedSec: Float = 0f
    private var approachElapsedSec: Float = 0f
    private var maxPullDurationSec: Float = 1.6f
    private var cooldownRemainingSec: Float = 0f
    private var gripStaminaRatio: Float = 1f

    fun startPullInteraction(
        elementId: String,
        preferredAnchorRole: AnchorRole = AnchorRole.PULL_HANDLE,
        pullDirectionX: Float = 1f,
        durationSec: Float = 1.45f,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!priorityManager.isAutonomousInteractionAllowed(elementId, nowMs)) return false
        if (cooldownRemainingSec > 0f && motionState.phase == ContactState.NO_CONTACT) return false
        val element = interactiveRegistry.getElement(elementId) ?: return false
        if (!element.isInteractive || !element.isSafeForAutonomousPlay || (!element.isPullable && !element.isGrabbable)) {
            return false
        }
        if (!KinematicsSanitizer.isValidRect(element.bounds, minSizePx = 2f)) return false
        val anchor = element.anchors.firstOrNull { it.role == preferredAnchorRole }
            ?: element.anchors.firstOrNull()
            ?: InteractionAnchor("${elementId}_handle", AnchorRole.PULL_HANDLE, normalizedX = 0.92f, normalizedY = 0.2f)

        pullDirectionSign = if (pullDirectionX >= 0f) 1f else -1f
        activePullElapsedSec = 0f
        approachElapsedSec = 0f
        maxPullDurationSec = KinematicsSanitizer.sanitizeFloat(durationSec, 1.45f, 0.6f, 2.5f)
        lastInteractionEvent = "noticed_${elementId}"
        lastFailureReason = null
        currentGripPoint = null
        motionState = InteractionMotionState(
            phase = ContactState.APPROACHING,
            targetElementId = elementId,
            targetAnchor = anchor,
            armReachProgress = 0f
        )
        return true
    }

    fun releaseCurrentInteraction(cancelledByUser: Boolean = false) {
        val targetId = motionState.targetElementId
        val (evt, err) = forceManager.releaseController.release(
            targetId = targetId,
            cancelledByUser = cancelledByUser,
            activePullElapsedSec = activePullElapsedSec
        )
        if (targetId != null) {
            lastInteractionEvent = evt
            if (cancelledByUser) {
                lastFailureReason = err
            } else if (activePullElapsedSec >= 0.45f) {
                lastFailureReason = null
                completedPullCount++
            } else {
                lastFailureReason = lastFailureReason ?: err
            }
        }
        approachElapsedSec = 0f
        cooldownRemainingSec = 1.6f
        currentGripPoint = null
        motionState = InteractionMotionState(
            phase = if (cancelledByUser) ContactState.CANCELLED_BY_USER else ContactState.RELEASING_ELASTIC,
            targetElementId = targetId,
            armReachProgress = 0f
        )
    }

    fun step(
        dtSec: Float,
        characterX: Float,
        characterY: Float,
        characterVelocityX: Float,
        body: CollisionBody,
        surfaceRegistry: SurfaceRegistry = SurfaceRegistry.instance,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance,
        nowMs: Long = System.currentTimeMillis()
    ): InteractionMotionState {
        val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.045f)
        val safeCharX = KinematicsSanitizer.sanitizeFloat(characterX, 200f)
        val safeCharY = KinematicsSanitizer.sanitizeFloat(characterY, 300f)
        val safeVelX = KinematicsSanitizer.sanitizeFloat(characterVelocityX, 0f, -1000f, 1000f)

        if (cooldownRemainingSec > 0f) {
            cooldownRemainingSec = (cooldownRemainingSec - safeDt).coerceAtLeast(0f)
        }

        // Always step elastic spring return across active elements
        elasticController.stepAll(safeDt)
        lastInteractionEvent = null

        val targetId = motionState.targetElementId
        if (motionState.phase == ContactState.RELEASING_ELASTIC || motionState.phase == ContactState.CANCELLED_BY_USER) {
            gripStaminaRatio = (gripStaminaRatio + safeDt * 0.35f).coerceAtMost(1f)
            val settled = targetId == null || !elasticController.getState(targetId).isReleasingElastic
            if (settled) {
                motionState = InteractionMotionState(phase = ContactState.NO_CONTACT)
            }
            return motionState
        }

        if (targetId == null || motionState.phase == ContactState.NO_CONTACT) {
            gripStaminaRatio = (gripStaminaRatio + safeDt * 0.35f).coerceAtMost(1f)
            return motionState
        }

        // 1. User priority preemption check
        if (priorityManager.shouldYieldActiveGrab(targetId, nowMs)) {
            releaseCurrentInteraction(cancelledByUser = true)
            return motionState
        }

        val liveElement = interactiveRegistry.getElement(targetId)
        val anchor = motionState.targetAnchor
        if (liveElement == null || anchor == null || !liveElement.isSafeForAutonomousPlay ||
            !KinematicsSanitizer.isValidRect(liveElement.bounds, minSizePx = 2f)
        ) {
            lastFailureReason = "surface_unreachable"
            releaseCurrentInteraction(cancelledByUser = false)
            return motionState
        }

        val anchorPos = KinematicsSanitizer.sanitizeOffset(anchor.worldPosition(liveElement.bounds))
        val distX = anchorPos.x - safeCharX
        val reach = forceManager.reachabilitySolver.evaluateReach(
            characterX = safeCharX,
            characterY = safeCharY,
            targetId = targetId,
            targetAnchorPos = anchorPos,
            body = body,
            surfaceRegistry = surfaceRegistry
        )
        val shoulderPos = reach.shoulderWorldPos
        val handContactDist = reach.distancePx
        val grabReachThreshold = forceManager.computeMaxReachRadius(body)

        // Evaluate CharacterCollider against SurfaceRegistry for physical hand/support verification
        val contact: ContactResult = CharacterCollider.evaluateCollisions(safeCharX, safeCharY, body, surfaceRegistry)

        when (motionState.phase) {
            ContactState.APPROACHING -> {
                approachElapsedSec += safeDt
                if (approachElapsedSec > 3.2f || !reach.isReachable) {
                    // Reject occluded or vertically unreachable targets instead of warping or chasing endlessly
                    lastFailureReason = if (!reach.isReachable &&
                        (reach.reason == "occluded_by_solid_surface" || reach.reason == "vertical_unreachable")
                    ) {
                        "surface_unreachable"
                    } else {
                        "approach_timeout"
                    }
                    releaseCurrentInteraction(cancelledByUser = false)
                    return motionState
                }
                if (!reach.requiresApproach) {
                    approachElapsedSec = 0f
                    currentGripPoint = forceManager.buildGripPoint(liveElement, anchor, reach)
                    motionState = motionState.copy(
                        phase = ContactState.REACHING_HAND,
                        desiredMoveX = 0f,
                        armReachProgress = 0.05f,
                        targetHandWorldPos = shoulderPos,
                        wristOrientationDeg = reach.wristOrientationDeg
                    )
                } else {
                    val moveDir = sign(distX).coerceIn(-1f, 1f)
                    motionState = motionState.copy(
                        phase = ContactState.APPROACHING,
                        desiredMoveX = moveDir * 0.8f,
                        armReachProgress = 0f,
                        targetHandWorldPos = null,
                        wristOrientationDeg = reach.wristOrientationDeg
                    )
                }
            }

            ContactState.REACHING_HAND -> {
                approachElapsedSec += safeDt
                if (approachElapsedSec > 1.5f) {
                    lastFailureReason = "approach_timeout"
                    releaseCurrentInteraction(cancelledByUser = false)
                    return motionState
                }
                // Gradually extend arm without teleporting
                val nextReach = (motionState.armReachProgress + safeDt * 3.2f).coerceAtMost(1f)
                val interpHand = Offset(
                    shoulderPos.x + (anchorPos.x - shoulderPos.x) * nextReach,
                    shoulderPos.y + (anchorPos.y - shoulderPos.y) * nextReach
                )
                val canGrip = forceManager.contactResolver.canEstablishGrip(
                    targetId = targetId,
                    armReachProgress = nextReach,
                    handPos = interpHand,
                    anchorPos = anchorPos,
                    grabReachThreshold = grabReachThreshold,
                    contact = contact
                )
                if (canGrip) {
                    approachElapsedSec = 0f
                    currentGripPoint = forceManager.buildGripPoint(liveElement, anchor, reach)
                    val grab = GrabConstraint(
                        elementId = targetId,
                        anchor = anchor,
                        anchorWorldPos = anchorPos,
                        handSide = if (distX >= 0f) "right" else "left",
                        maxArmLengthPx = grabReachThreshold + 18f,
                        currentHandPos = anchorPos
                    )
                    motionState = motionState.copy(
                        phase = ContactState.ESTABLISHED_GRAB,
                        desiredMoveX = 0f,
                        armReachProgress = 1f,
                        targetHandWorldPos = anchorPos,
                        activeGrab = grab,
                        wristOrientationDeg = reach.wristOrientationDeg
                    )
                } else if (handContactDist > grabReachThreshold * 1.9f) {
                    motionState = motionState.copy(phase = ContactState.APPROACHING, armReachProgress = 0f)
                } else {
                    motionState = motionState.copy(
                        armReachProgress = nextReach,
                        targetHandWorldPos = interpHand,
                        wristOrientationDeg = reach.wristOrientationDeg
                    )
                }
            }

            ContactState.ESTABLISHED_GRAB, ContactState.PULLING_ACTIVE -> {
                activePullElapsedSec += safeDt
                gripStaminaRatio = (gripStaminaRatio - safeDt * 0.10f).coerceIn(0f, 1f)
                val existingGrab = motionState.activeGrab ?: GrabConstraint(targetId, anchor, anchorPos)
                val strainedGrab = existingGrab.evaluateStrain(shoulderPos, anchorPos)
                if (!strainedGrab.isActive) {
                    lastFailureReason = "grip_strained"
                    releaseCurrentInteraction(cancelledByUser = false)
                    return motionState
                }

                // Trigger safe tap action if element is only tappable (no elastic pull)
                if (liveElement.responseType == InteractiveResponseType.SAFE_TOGGLE && !liveElement.isPullable) {
                    liveElement.onSafeTap?.invoke()
                    completedPullCount++
                    lastInteractionEvent = "pull_success"
                    releaseCurrentInteraction(cancelledByUser = false)
                    return motionState
                }

                val elemFriction = (liveElement.physicsProfile.springDamping / 22f).coerceIn(0.55f, 0.98f)
                val holdCapacity = forceManager.gripStrengthModel.evaluateHoldCapacity(
                    friction = elemFriction,
                    staminaRatio = gripStaminaRatio,
                    tensionRatio = strainedGrab.tensionRatio
                )

                val pullOutcome = forceManager.pullForceController.applyPull(
                    element = liveElement,
                    pullDirectionSign = pullDirectionSign,
                    characterVelocityX = safeVelX,
                    gripStrengthRatio = holdCapacity,
                    dtSec = safeDt
                )

                if (forceManager.gripStrengthModel.isSlipTriggered(holdCapacity, pullOutcome.appliedTargetForce.magnitude)) {
                    lastFailureReason = "grip_slipped"
                    releaseCurrentInteraction(cancelledByUser = false)
                    return motionState
                }

                motionState = motionState.copy(
                    phase = ContactState.PULLING_ACTIVE,
                    desiredMoveX = pullDirectionSign * 0.25f,
                    armReachProgress = 1f,
                    targetHandWorldPos = strainedGrab.currentHandPos,
                    counterbalanceLeanDeg = pullOutcome.counterbalanceLeanDeg,
                    pullForceX = pullOutcome.appliedTargetForce.forceX,
                    pullForceY = pullOutcome.appliedTargetForce.forceY,
                    activeGrab = strainedGrab,
                    reactionForceX = pullOutcome.characterReactionForceX,
                    reactionForceY = pullOutcome.characterReactionForceY,
                    wristOrientationDeg = reach.wristOrientationDeg,
                    gripStrengthRatio = holdCapacity
                )

                if (activePullElapsedSec >= maxPullDurationSec) {
                    releaseCurrentInteraction(cancelledByUser = false)
                }
            }

            else -> {}
        }

        return motionState
    }
}
