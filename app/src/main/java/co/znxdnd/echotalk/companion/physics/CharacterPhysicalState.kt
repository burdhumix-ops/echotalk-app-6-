package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.rig.Euler3D
import kotlin.math.abs

/**
 * High-level physical posture mode tracked alongside rigid-body kinematics so height,
 * CoM, support transitions, and animation state remain physically consistent.
 */
enum class PhysicalPostureMode {
    STANDING,
    CROUCHING,
    SITTING,
    LYING_DOWN,
    AIRBORNE,
    CLIMBING,
    HANGING
}

/**
 * Immutable snapshot of the character's simulated physical state at a fixed simulation tick.
 * Used as the single source of truth for displacement, velocity, orientation, CoM, support,
 * active limb contacts, and sub-frame render interpolation.
 */
data class PhysicsSnapshot(
    val x: Float = 200f,
    val y: Float = 300f,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val ax: Float = 0f,
    val ay: Float = 0f,
    val bodyYawDeg: Float = 0f,
    val angularYawVelDeg: Float = 0f,
    val bodyPitchDeg: Float = 0f,
    val angularPitchVelDeg: Float = 0f,
    val bodyRollDeg: Float = 0f,
    val angularRollVelDeg: Float = 0f,
    val massKg: Float = 1.0f,
    val comWorldX: Float = 200f,
    val comWorldY: Float = 274f,
    val supportSurfaceId: String? = null,
    val isGrounded: Boolean = true,
    val isAirborne: Boolean = false,
    val isClimbing: Boolean = false,
    val isHanging: Boolean = false,
    val isSitting: Boolean = false,
    val isLyingDown: Boolean = false,
    val isCrouching: Boolean = false,
    val postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING,
    val leftHandContact: Offset? = null,
    val rightHandContact: Offset? = null,
    val leftFootContact: Offset? = null,
    val rightFootContact: Offset? = null,
    val moveIntentX: Float = 0f,
    val moveIntentY: Float = 0f,
    val actionState: String = "IDLE",
    val emotionWeights: Map<String, Float> = emptyMap(),
    val timestampSec: Float = 0f,
    val tickIndex: Long = 0L
) {
    fun isFiniteAll(): Boolean =
        x.isFinite() && y.isFinite() &&
            vx.isFinite() && vy.isFinite() &&
            ax.isFinite() && ay.isFinite() &&
            bodyYawDeg.isFinite() && angularYawVelDeg.isFinite() &&
            bodyPitchDeg.isFinite() && angularPitchVelDeg.isFinite() &&
            bodyRollDeg.isFinite() && angularRollVelDeg.isFinite() &&
            massKg.isFinite() && comWorldX.isFinite() && comWorldY.isFinite() &&
            moveIntentX.isFinite() && moveIntentY.isFinite() &&
            timestampSec.isFinite()

    fun sanitized(fallbackX: Float = 200f, fallbackY: Float = 300f): PhysicsSnapshot {
        val sx = KinematicsSanitizer.sanitizeFloat(x, fallbackX, -4000f, 8000f)
        val sy = KinematicsSanitizer.sanitizeFloat(y, fallbackY, -4000f, 8000f)
        return copy(
            x = sx,
            y = sy,
            vx = KinematicsSanitizer.sanitizeFloat(vx, 0f, -2000f, 2000f),
            vy = KinematicsSanitizer.sanitizeFloat(vy, 0f, -2500f, 2500f),
            ax = KinematicsSanitizer.sanitizeFloat(ax, 0f, -30_000f, 30_000f),
            ay = KinematicsSanitizer.sanitizeFloat(ay, 0f, -30_000f, 30_000f),
            bodyYawDeg = KinematicsSanitizer.sanitizeFloat(bodyYawDeg, 0f, -360f, 360f),
            angularYawVelDeg = KinematicsSanitizer.sanitizeFloat(angularYawVelDeg, 0f, -1200f, 1200f),
            bodyPitchDeg = KinematicsSanitizer.sanitizeFloat(bodyPitchDeg, 0f, -45f, 45f),
            angularPitchVelDeg = KinematicsSanitizer.sanitizeFloat(angularPitchVelDeg, 0f, -600f, 600f),
            bodyRollDeg = KinematicsSanitizer.sanitizeFloat(bodyRollDeg, 0f, -45f, 45f),
            angularRollVelDeg = KinematicsSanitizer.sanitizeFloat(angularRollVelDeg, 0f, -600f, 600f),
            massKg = KinematicsSanitizer.sanitizeFloat(massKg, 1f, 0.35f, 25f),
            comWorldX = KinematicsSanitizer.sanitizeFloat(comWorldX, sx, -4000f, 8000f),
            comWorldY = KinematicsSanitizer.sanitizeFloat(comWorldY, sy - 26f, -4000f, 8000f),
            moveIntentX = KinematicsSanitizer.sanitizeFloat(moveIntentX, 0f, -1f, 1f),
            moveIntentY = KinematicsSanitizer.sanitizeFloat(moveIntentY, 0f, -1f, 1f),
            timestampSec = KinematicsSanitizer.sanitizeFloat(timestampSec, 0f, 0f, 1_000_000f)
        )
    }

    companion object {
        fun interpolate(prev: PhysicsSnapshot, cur: PhysicsSnapshot, alpha: Float): PhysicsSnapshot {
            val t = KinematicsSanitizer.sanitizeFloat(alpha, 1f, 0f, 1f)
            if (t >= 0.999f) return cur
            if (t <= 0.001f) return prev

            fun lerp(a: Float, b: Float): Float = a + (b - a) * t
            fun lerpOptOffset(a: Offset?, b: Offset?): Offset? = when {
                a != null && b != null -> Offset(lerp(a.x, b.x), lerp(a.y, b.y))
                else -> b ?: a
            }

            // Guard against large teleport/reset discontinuities by snapping interpolation cleanly
            val distSq = (cur.x - prev.x) * (cur.x - prev.x) + (cur.y - prev.y) * (cur.y - prev.y)
            if (distSq > 120f * 120f) return cur

            return cur.copy(
                x = lerp(prev.x, cur.x),
                y = lerp(prev.y, cur.y),
                vx = lerp(prev.vx, cur.vx),
                vy = lerp(prev.vy, cur.vy),
                ax = lerp(prev.ax, cur.ax),
                ay = lerp(prev.ay, cur.ay),
                bodyYawDeg = prev.bodyYawDeg + Euler3D.shortestAngleDelta(prev.bodyYawDeg, cur.bodyYawDeg) * t,
                angularYawVelDeg = lerp(prev.angularYawVelDeg, cur.angularYawVelDeg),
                bodyPitchDeg = lerp(prev.bodyPitchDeg, cur.bodyPitchDeg),
                angularPitchVelDeg = lerp(prev.angularPitchVelDeg, cur.angularPitchVelDeg),
                bodyRollDeg = lerp(prev.bodyRollDeg, cur.bodyRollDeg),
                angularRollVelDeg = lerp(prev.angularRollVelDeg, cur.angularRollVelDeg),
                comWorldX = lerp(prev.comWorldX, cur.comWorldX),
                comWorldY = lerp(prev.comWorldY, cur.comWorldY),
                leftHandContact = lerpOptOffset(prev.leftHandContact, cur.leftHandContact),
                rightHandContact = lerpOptOffset(prev.rightHandContact, cur.rightHandContact),
                leftFootContact = lerpOptOffset(prev.leftFootContact, cur.leftFootContact),
                rightFootContact = lerpOptOffset(prev.rightFootContact, cur.rightFootContact),
                timestampSec = lerp(prev.timestampSec, cur.timestampSec)
            )
        }
    }
}

/**
 * Maintains previous and current fixed-timestep [PhysicsSnapshot] states for deterministic
 * integration and jitter-free sub-frame render interpolation.
 */
class CharacterPhysicalState(
    initialX: Float = 200f,
    initialY: Float = 300f,
    massKg: Float = 1.0f
) {
    var previous: PhysicsSnapshot = PhysicsSnapshot(x = initialX, y = initialY, comWorldX = initialX, comWorldY = initialY - 26f, massKg = massKg)
        private set
    var current: PhysicsSnapshot = previous
        private set

    fun commitSubstep(next: PhysicsSnapshot) {
        previous = current
        current = next.sanitized(previous.x, previous.y)
    }

    fun syncPositionImmediately(x: Float, y: Float) {
        val sx = KinematicsSanitizer.sanitizeFloat(x, current.x, -4000f, 8000f)
        val sy = KinematicsSanitizer.sanitizeFloat(y, current.y, -4000f, 8000f)
        val updated = current.copy(
            x = sx,
            y = sy,
            comWorldX = sx,
            comWorldY = sy - postureComOffsetY(current.postureMode)
        )
        previous = updated
        current = updated
    }

    fun updatePostureAndIntent(
        postureMode: PhysicalPostureMode? = null,
        moveIntentX: Float? = null,
        moveIntentY: Float? = null,
        actionState: String? = null,
        emotionWeights: Map<String, Float>? = null
    ) {
        val mode = postureMode ?: current.postureMode
        current = current.copy(
            postureMode = mode,
            isSitting = mode == PhysicalPostureMode.SITTING,
            isLyingDown = mode == PhysicalPostureMode.LYING_DOWN,
            isCrouching = mode == PhysicalPostureMode.CROUCHING,
            isClimbing = mode == PhysicalPostureMode.CLIMBING,
            isHanging = mode == PhysicalPostureMode.HANGING,
            moveIntentX = moveIntentX ?: current.moveIntentX,
            moveIntentY = moveIntentY ?: current.moveIntentY,
            actionState = actionState ?: current.actionState,
            emotionWeights = emotionWeights ?: current.emotionWeights
        )
    }

    fun interpolated(alpha: Float): PhysicsSnapshot =
        PhysicsSnapshot.interpolate(previous, current, alpha)

    fun reset(x: Float = 200f, y: Float = 300f, massKg: Float = 1.0f) {
        val base = PhysicsSnapshot(
            x = x,
            y = y,
            comWorldX = x,
            comWorldY = y - 26f,
            massKg = massKg
        )
        previous = base
        current = base
    }

    companion object {
        fun postureComOffsetY(mode: PhysicalPostureMode): Float = when (mode) {
            PhysicalPostureMode.STANDING, PhysicalPostureMode.AIRBORNE -> 26f
            PhysicalPostureMode.CROUCHING -> 19f
            PhysicalPostureMode.SITTING -> 16f
            PhysicalPostureMode.LYING_DOWN -> 10f
            PhysicalPostureMode.CLIMBING, PhysicalPostureMode.HANGING -> 28f
        }
    }
}
