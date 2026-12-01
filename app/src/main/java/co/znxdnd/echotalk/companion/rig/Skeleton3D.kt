package co.znxdnd.echotalk.companion.rig

import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Lightweight 3D vector for connected anatomical skeletal math, IK solving,
 * depth sorting, and perspective projection.
 */
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun div(s: Float): Vec3 = if (abs(s) > 1e-6f) Vec3(x / s, y / s, z / s) else ZERO

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z

    fun length(): Float = sqrt(lengthSquared().coerceAtLeast(0f))

    fun normalized(fallback: Vec3 = UP): Vec3 {
        val len = length()
        return if (len.isFinite() && len > 1e-5f) Vec3(x / len, y / len, z / len) else fallback
    }

    fun sanitized(fallback: Vec3 = ZERO): Vec3 = Vec3(
        KinematicsSanitizer.sanitizeFloat(x, fallback.x, -5000f, 5000f),
        KinematicsSanitizer.sanitizeFloat(y, fallback.y, -5000f, 5000f),
        KinematicsSanitizer.sanitizeFloat(z, fallback.z, -5000f, 5000f)
    )

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UP = Vec3(0f, -1f, 0f)
        val FORWARD = Vec3(0f, 0f, 1f)
        val RIGHT = Vec3(1f, 0f, 0f)

        fun lerp(a: Vec3, b: Vec3, t: Float): Vec3 {
            val c = t.coerceIn(0f, 1f)
            return Vec3(
                a.x + (b.x - a.x) * c,
                a.y + (b.y - a.y) * c,
                a.z + (b.z - a.z) * c
            )
        }
    }
}

/**
 * 3D local Euler rotation in degrees:
 * - pitchDeg: rotation around X axis (+X tilts forward/down in rig space, -X tilts back/up)
 * - yawDeg:   rotation around Y axis (0 = facing viewer/+Z, +90 = profile right/+X, 180 = rear/-Z)
 * - rollDeg:  rotation around Z axis (lateral tilt)
 */
data class Euler3D(
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val rollDeg: Float = 0f
) {
    operator fun plus(o: Euler3D) = Euler3D(pitchDeg + o.pitchDeg, yawDeg + o.yawDeg, rollDeg + o.rollDeg)

    fun rotateVec(v: Vec3): Vec3 {
        val rx = pitchDeg * DEG_TO_RAD
        val ry = yawDeg * DEG_TO_RAD
        val rz = rollDeg * DEG_TO_RAD

        // Apply Z (roll) -> X (pitch) -> Y (yaw) for intuitive character joint articulation
        val cz = cos(rz); val sz = sin(rz)
        val x1 = v.x * cz - v.y * sz
        val y1 = v.x * sz + v.y * cz
        val z1 = v.z

        val cx = cos(rx); val sx = sin(rx)
        val x2 = x1
        val y2 = y1 * cx - z1 * sx
        val z2 = y1 * sx + z1 * cx

        val cy = cos(ry); val sy = sin(ry)
        val x3 = x2 * cy + z2 * sy
        val y3 = y2
        val z3 = -x2 * sy + z2 * cy

        return Vec3(x3, y3, z3)
    }

    companion object {
        private const val DEG_TO_RAD = (PI / 180.0).toFloat()
        val ZERO = Euler3D()

        fun lerp(a: Euler3D, b: Euler3D, t: Float): Euler3D {
            val c = t.coerceIn(0f, 1f)
            return Euler3D(
                pitchDeg = a.pitchDeg + (b.pitchDeg - a.pitchDeg) * c,
                yawDeg = a.yawDeg + shortestAngleDelta(a.yawDeg, b.yawDeg) * c,
                rollDeg = a.rollDeg + (b.rollDeg - a.rollDeg) * c
            )
        }

        internal fun toRad(deg: Float): Float = deg * DEG_TO_RAD

        fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
            var diff = (toDeg - fromDeg) % 360f
            if (diff > 180f) diff -= 360f
            if (diff < -180f) diff += 360f
            return diff
        }
    }
}

/**
 * 3D local-to-world orthonormal transform with hierarchical propagation and direction vectors.
 */
data class Transform3D(
    val position: Vec3 = Vec3.ZERO,
    val rotation: Euler3D = Euler3D.ZERO,
    val scale: Vec3 = Vec3(1f, 1f, 1f)
) {
    fun transformPoint(local: Vec3): Vec3 {
        val scaled = Vec3(local.x * scale.x, local.y * scale.y, local.z * scale.z)
        val rotated = rotation.rotateVec(scaled)
        return position + rotated
    }

    fun composeChild(child: Transform3D): Transform3D {
        val worldPos = transformPoint(child.position)
        val worldRot = composeEuler(rotation, child.rotation)
        return Transform3D(
            position = worldPos.sanitized(),
            rotation = worldRot,
            scale = Vec3(
                (scale.x * child.scale.x).coerceIn(0.45f, 1.85f),
                (scale.y * child.scale.y).coerceIn(0.45f, 1.85f),
                (scale.z * child.scale.z).coerceIn(0.45f, 1.85f)
            )
        )
    }

    fun forwardVector(): Vec3 = rotation.rotateVec(Vec3.FORWARD).normalized(Vec3.FORWARD)
    fun rightVector(): Vec3 = rotation.rotateVec(Vec3.RIGHT).normalized(Vec3.RIGHT)
    fun upVector(): Vec3 = rotation.rotateVec(Vec3.UP).normalized(Vec3.UP)

    companion object {
        val IDENTITY = Transform3D()

        internal fun extractEulerFromColumns(col0: Vec3, col1: Vec3, col2: Vec3): Euler3D {
            // Matrix M has columns [col0, col1, col2] corresponding to R = R_y(yaw) * R_x(pitch) * R_z(roll)
            val r12 = col2.y
            val rx = kotlin.math.asin((-r12).coerceIn(-1f, 1f))
            val cosX = cos(rx)
            val ry: Float
            val rz: Float
            if (abs(cosX) > 1e-3f) {
                ry = atan2(col2.x, col2.z)
                rz = atan2(col0.y, col1.y)
            } else {
                ry = atan2(-col0.z, col0.x)
                rz = 0f
            }
            val radToDeg = 180f / PI.toFloat()
            return Euler3D(
                pitchDeg = KinematicsSanitizer.sanitizeFloat(rx * radToDeg, 0f, -180f, 180f),
                yawDeg = KinematicsSanitizer.sanitizeFloat(ry * radToDeg, 0f, -180f, 180f),
                rollDeg = KinematicsSanitizer.sanitizeFloat(rz * radToDeg, 0f, -180f, 180f)
            )
        }

        private fun composeEuler(parent: Euler3D, child: Euler3D): Euler3D {
            val ax = Euler3D.toRad(parent.pitchDeg); val ay = Euler3D.toRad(parent.yawDeg); val az = Euler3D.toRad(parent.rollDeg)
            val bx = Euler3D.toRad(child.pitchDeg); val by = Euler3D.toRad(child.yawDeg); val bz = Euler3D.toRad(child.rollDeg)

            // R = R_y(yaw) * R_x(pitch) * R_z(roll)
            fun buildCols(rx: Float, ry: Float, rz: Float): FloatArray {
                val cx = cos(rx); val sx = sin(rx)
                val cy = cos(ry); val sy = sin(ry)
                val cz = cos(rz); val sz = sin(rz)
                return floatArrayOf(
                    cy * cz + sy * sx * sz, cx * sz, -sy * cz + cy * sx * sz, // col 0
                    -cy * sz + sy * sx * cz, cx * cz, sy * sz + cy * sx * cz, // col 1
                    cx * sy, -sx, cy * cx                                      // col 2
                )
            }

            val p = buildCols(ax, ay, az)
            val c = buildCols(bx, by, bz)

            // Only compute needed matrix entries of M = P * C
            fun m(row: Int, col: Int): Float =
                p[row] * c[col * 3] + p[3 + row] * c[col * 3 + 1] + p[6 + row] * c[col * 3 + 2]

            val r12 = m(1, 2)
            val rx = kotlin.math.asin((-r12).coerceIn(-1f, 1f))
            val cosX = cos(rx)
            val ry: Float
            val rz: Float
            if (abs(cosX) > 1e-3f) {
                ry = atan2(m(0, 2), m(2, 2))
                rz = atan2(m(1, 0), m(1, 1))
            } else {
                ry = atan2(-m(2, 0), m(0, 0))
                rz = 0f
            }
            val radToDeg = 180f / PI.toFloat()
            return Euler3D(
                pitchDeg = KinematicsSanitizer.sanitizeFloat(rx * radToDeg, parent.pitchDeg, -180f, 180f),
                yawDeg = KinematicsSanitizer.sanitizeFloat(ry * radToDeg, parent.yawDeg, -360f, 360f),
                rollDeg = KinematicsSanitizer.sanitizeFloat(rz * radToDeg, parent.rollDeg, -180f, 180f)
            )
        }
    }
}

/**
 * Anatomical 3D joint angular constraints preventing unnatural limb bending or gimbal flips.
 */
data class JointConstraint3D(
    val minPitchDeg: Float = -180f,
    val maxPitchDeg: Float = 180f,
    val minYawDeg: Float = -180f,
    val maxYawDeg: Float = 180f,
    val minRollDeg: Float = -180f,
    val maxRollDeg: Float = 180f
) {
    fun clamp(rot: Euler3D): Euler3D = Euler3D(
        pitchDeg = KinematicsSanitizer.sanitizeFloat(rot.pitchDeg, 0f, minPitchDeg, maxPitchDeg),
        yawDeg = KinematicsSanitizer.sanitizeFloat(rot.yawDeg, 0f, minYawDeg, maxYawDeg),
        rollDeg = KinematicsSanitizer.sanitizeFloat(rot.rollDeg, 0f, minRollDeg, maxRollDeg)
    )
}

/**
 * Single anatomical bone definition in the connected 3D skeletal hierarchy.
 */
data class RigBone3D(
    val id: String,
    val parentId: String?,
    val restOffset: Vec3,
    val boneLength: Float,
    val radius: Float,
    val massWeight: Float = 1f,
    val constraint: JointConstraint3D = JointConstraint3D()
)

/**
 * Perspective camera & depth projection converting world 3D character coordinates `(x, y, z)`
 * into screen coordinates `(screenX, screenY, depthZ, scale)`.
 * Negative `y` is UP in character rig space; `+z` faces the front viewer.
 */
data class CameraView3D(
    val viewYawDeg: Float = 0f,
    val viewPitchDeg: Float = -4f,
    val focalDistance: Float = 260f
) {
    data class ProjectedPoint(
        val x: Float,
        val y: Float,
        val depthZ: Float,
        val perspectiveScale: Float
    )

    fun rotateIntoView(worldPt: Vec3): Vec3 {
        val yawRad = viewYawDeg * (PI.toFloat() / 180f)
        val pitchRad = viewPitchDeg * (PI.toFloat() / 180f)
        val cy = cos(yawRad); val sy = sin(yawRad)
        val cp = cos(pitchRad); val sp = sin(pitchRad)

        val xYaw = worldPt.x * cy - worldPt.z * sy
        val zYaw = worldPt.x * sy + worldPt.z * cy
        val yYaw = worldPt.y

        val yPitch = yYaw * cp - zYaw * sp
        val zPitch = yYaw * sp + zYaw * cp
        return Vec3(xYaw, yPitch, zPitch)
    }

    fun project(worldPt: Vec3): ProjectedPoint {
        val v = rotateIntoView(worldPt)
        val dist = (focalDistance - v.z).coerceAtLeast(48f)
        val persp = (focalDistance / dist).coerceIn(0.65f, 1.48f)
        return ProjectedPoint(
            x = v.x * persp,
            y = v.y * persp,
            depthZ = v.z,
            perspectiveScale = persp
        )
    }

    companion object {
        val FRONT = CameraView3D(viewYawDeg = 0f, viewPitchDeg = -4f)
        val THREE_QUARTER_RIGHT = CameraView3D(viewYawDeg = -38f, viewPitchDeg = -6f)
        val THREE_QUARTER_LEFT = CameraView3D(viewYawDeg = 38f, viewPitchDeg = -6f)
        val SIDE_RIGHT = CameraView3D(viewYawDeg = -90f, viewPitchDeg = -3f)
        val SIDE_LEFT = CameraView3D(viewYawDeg = 90f, viewPitchDeg = -3f)
        val REAR = CameraView3D(viewYawDeg = 180f, viewPitchDeg = -5f)
    }
}

/**
 * Canonical 3D skeletal bone identifiers covering pelvis, spine, neck, head, hair,
 * clavicles, shoulders, forearms, hands, thighs, shins, feet, and toes.
 */
object SkeletonBones3D {
    const val ROOT = "root"
    const val PELVIS = "pelvis"
    const val SPINE_LOWER = "spine_lower"
    const val SPINE_CHEST = "spine_chest"
    const val NECK = "neck"
    const val HEAD = "head"
    const val HAIR_CROWN = "hair_crown"

    const val LEFT_CLAVICLE = "left_clavicle"
    const val RIGHT_CLAVICLE = "right_clavicle"
    const val LEFT_UPPER_ARM = "left_upper_arm"
    const val RIGHT_UPPER_ARM = "right_upper_arm"
    const val LEFT_FOREARM = "left_forearm"
    const val RIGHT_FOREARM = "right_forearm"
    const val LEFT_HAND = "left_hand"
    const val RIGHT_HAND = "right_hand"

    const val LEFT_THIGH = "left_thigh"
    const val RIGHT_THIGH = "right_thigh"
    const val LEFT_SHIN = "left_shin"
    const val RIGHT_SHIN = "right_shin"
    const val LEFT_FOOT = "left_foot"
    const val RIGHT_FOOT = "right_foot"
    const val LEFT_TOE = "left_toe"
    const val RIGHT_TOE = "right_toe"

    fun createDefaultHierarchy(): Map<String, RigBone3D> = linkedMapOf(
        ROOT to RigBone3D(
            id = ROOT, parentId = null, restOffset = Vec3.ZERO, boneLength = 0f, radius = 4f, massWeight = 0f,
            constraint = JointConstraint3D(-360f, 360f, -360f, 360f, -360f, 360f)
        ),
        PELVIS to RigBone3D(
            id = PELVIS, parentId = ROOT, restOffset = Vec3(0f, -18.5f, 0f), boneLength = 5.5f, radius = 10.5f, massWeight = 2.4f,
            constraint = JointConstraint3D(-36f, 42f, -45f, 45f, -26f, 26f)
        ),
        SPINE_LOWER to RigBone3D(
            id = SPINE_LOWER, parentId = PELVIS, restOffset = Vec3(0f, -4.6f, 0f), boneLength = 5.4f, radius = 11.0f, massWeight = 2.6f,
            constraint = JointConstraint3D(-28f, 38f, -32f, 32f, -22f, 22f)
        ),
        SPINE_CHEST to RigBone3D(
            id = SPINE_CHEST, parentId = SPINE_LOWER, restOffset = Vec3(0f, -5.6f, 0.2f), boneLength = 6.2f, radius = 10.4f, massWeight = 2.8f,
            constraint = JointConstraint3D(-24f, 32f, -36f, 36f, -22f, 22f)
        ),
        NECK to RigBone3D(
            id = NECK, parentId = SPINE_CHEST, restOffset = Vec3(0f, -5.2f, 0.3f), boneLength = 3.8f, radius = 4.2f, massWeight = 0.6f,
            constraint = JointConstraint3D(-28f, 32f, -40f, 40f, -24f, 24f)
        ),
        HEAD to RigBone3D(
            id = HEAD, parentId = NECK, restOffset = Vec3(0f, -17.5f, 0.8f), boneLength = 21.0f, radius = 19.5f, massWeight = 3.2f,
            constraint = JointConstraint3D(-35f, 35f, -72f, 72f, -34f, 34f)
        ),
        HAIR_CROWN to RigBone3D(
            id = HAIR_CROWN, parentId = HEAD, restOffset = Vec3(0f, -11.5f, -1.5f), boneLength = 14.0f, radius = 18.5f, massWeight = 0.7f,
            constraint = JointConstraint3D(-18f, 18f, -18f, 18f, -20f, 20f)
        ),
        LEFT_CLAVICLE to RigBone3D(
            id = LEFT_CLAVICLE, parentId = SPINE_CHEST, restOffset = Vec3(-4.2f, -4.0f, 0.2f), boneLength = 5.4f, radius = 4.2f, massWeight = 0.5f,
            constraint = JointConstraint3D(-20f, 25f, -25f, 25f, -24f, 24f)
        ),
        RIGHT_CLAVICLE to RigBone3D(
            id = RIGHT_CLAVICLE, parentId = SPINE_CHEST, restOffset = Vec3(4.2f, -4.0f, 0.2f), boneLength = 5.4f, radius = 4.2f, massWeight = 0.5f,
            constraint = JointConstraint3D(-20f, 25f, -25f, 25f, -24f, 24f)
        ),
        LEFT_UPPER_ARM to RigBone3D(
            id = LEFT_UPPER_ARM, parentId = LEFT_CLAVICLE, restOffset = Vec3(-5.6f, 0.5f, 0f), boneLength = 7.2f, radius = 4.6f, massWeight = 0.7f,
            constraint = JointConstraint3D(-175f, 175f, -180f, 180f, -180f, 180f)
        ),
        RIGHT_UPPER_ARM to RigBone3D(
            id = RIGHT_UPPER_ARM, parentId = RIGHT_CLAVICLE, restOffset = Vec3(5.6f, 0.5f, 0f), boneLength = 7.2f, radius = 4.6f, massWeight = 0.7f,
            constraint = JointConstraint3D(-175f, 175f, -180f, 180f, -180f, 180f)
        ),
        LEFT_FOREARM to RigBone3D(
            id = LEFT_FOREARM, parentId = LEFT_UPPER_ARM, restOffset = Vec3(0f, 7.2f, 0f), boneLength = 6.2f, radius = 4.2f, massWeight = 0.55f,
            constraint = JointConstraint3D(-10f, 148f, -45f, 45f, -145f, 145f)
        ),
        RIGHT_FOREARM to RigBone3D(
            id = RIGHT_FOREARM, parentId = RIGHT_UPPER_ARM, restOffset = Vec3(0f, 7.2f, 0f), boneLength = 6.2f, radius = 4.2f, massWeight = 0.55f,
            constraint = JointConstraint3D(-10f, 148f, -45f, 45f, -145f, 145f)
        ),
        LEFT_HAND to RigBone3D(
            id = LEFT_HAND, parentId = LEFT_FOREARM, restOffset = Vec3(0f, 6.2f, 0f), boneLength = 4.8f, radius = 3.0f, massWeight = 0.35f,
            constraint = JointConstraint3D(-75f, 75f, -45f, 45f, -65f, 65f)
        ),
        RIGHT_HAND to RigBone3D(
            id = RIGHT_HAND, parentId = RIGHT_FOREARM, restOffset = Vec3(0f, 6.2f, 0f), boneLength = 4.8f, radius = 3.0f, massWeight = 0.35f,
            constraint = JointConstraint3D(-75f, 75f, -45f, 45f, -65f, 65f)
        ),
        LEFT_THIGH to RigBone3D(
            id = LEFT_THIGH, parentId = PELVIS, restOffset = Vec3(-5.4f, 1.0f, 0f), boneLength = 8.2f, radius = 5.4f, massWeight = 1.1f,
            constraint = JointConstraint3D(-155f, 155f, -180f, 180f, -180f, 180f)
        ),
        RIGHT_THIGH to RigBone3D(
            id = RIGHT_THIGH, parentId = PELVIS, restOffset = Vec3(5.4f, 1.0f, 0f), boneLength = 8.2f, radius = 5.4f, massWeight = 1.1f,
            constraint = JointConstraint3D(-155f, 155f, -180f, 180f, -180f, 180f)
        ),
        LEFT_SHIN to RigBone3D(
            id = LEFT_SHIN, parentId = LEFT_THIGH, restOffset = Vec3(0f, 8.2f, 0f), boneLength = 6.8f, radius = 4.6f, massWeight = 0.75f,
            constraint = JointConstraint3D(-140f, 12f, -20f, 20f, -24f, 24f)
        ),
        RIGHT_SHIN to RigBone3D(
            id = RIGHT_SHIN, parentId = RIGHT_THIGH, restOffset = Vec3(0f, 8.2f, 0f), boneLength = 6.8f, radius = 4.6f, massWeight = 0.75f,
            constraint = JointConstraint3D(-140f, 12f, -20f, 20f, -24f, 24f)
        ),
        LEFT_FOOT to RigBone3D(
            id = LEFT_FOOT, parentId = LEFT_SHIN, restOffset = Vec3(0f, 6.8f, 0f), boneLength = 5.0f, radius = 3.6f, massWeight = 0.45f,
            constraint = JointConstraint3D(-55f, 55f, -35f, 35f, -30f, 30f)
        ),
        RIGHT_FOOT to RigBone3D(
            id = RIGHT_FOOT, parentId = RIGHT_SHIN, restOffset = Vec3(0f, 6.8f, 0f), boneLength = 5.0f, radius = 3.6f, massWeight = 0.45f,
            constraint = JointConstraint3D(-55f, 55f, -35f, 35f, -30f, 30f)
        ),
        LEFT_TOE to RigBone3D(
            id = LEFT_TOE, parentId = LEFT_FOOT, restOffset = Vec3(0f, 1.8f, 4.6f), boneLength = 2.8f, radius = 2.6f, massWeight = 0.2f,
            constraint = JointConstraint3D(-40f, 45f, -15f, 15f, -15f, 15f)
        ),
        RIGHT_TOE to RigBone3D(
            id = RIGHT_TOE, parentId = RIGHT_FOOT, restOffset = Vec3(0f, 1.8f, 4.6f), boneLength = 2.8f, radius = 2.6f, massWeight = 0.2f,
            constraint = JointConstraint3D(-40f, 45f, -15f, 15f, -15f, 15f)
        )
    )
}

/**
 * Evaluated world-space 3D endpoints and orientation basis for an articulated bone.
 */
data class EvaluatedBone3D(
    val id: String,
    val startWorld: Vec3,
    val endWorld: Vec3,
    val transform: Transform3D,
    val radius: Float
)

/**
 * Full evaluated 3D skeletal pose ready for multi-angle 3D rendering, physics CoM checks, and IK.
 */
data class SolvedCharacter3DPose(
    val bodyYawDeg: Float = 0f,
    val cameraYawDeg: Float = 0f,
    val cameraPitchDeg: Float = -4f,
    val centerOfMass: Vec3 = Vec3(0f, -26f, 0f),
    val boneRotations: Map<String, Euler3D> = emptyMap(),
    val boneOffsets: Map<String, Vec3> = emptyMap(),
    val evaluatedBones: Map<String, EvaluatedBone3D> = emptyMap(),
    val leftHandPose: HandRigPose = HandRigPose.relaxed(),
    val rightHandPose: HandRigPose = HandRigPose.relaxed(),
    val leftFootGrounded: Boolean = true,
    val rightFootGrounded: Boolean = true,
    val leftHandTargetWorld: Vec3? = null,
    val rightHandTargetWorld: Vec3? = null,
    val emotionSpeedMultiplier: Float = 1f,
    val squashScale: Vec3 = Vec3(1f, 1f, 1f),
    val balanceStability: Float = 1f,
    val effectiveFacingYawDeg: Float = 0f
)
