package co.znxdnd.echotalk.companion.rig

import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Output of a two-bone analytical 3D inverse kinematics solve for arms or legs.
 */
data class TwoBoneIKResult(
    val rootPos: Vec3,
    val midJointPos: Vec3,
    val endEffectorPos: Vec3,
    val upperEuler: Euler3D,
    val lowerBendDeg: Float,
    val reachedTarget: Boolean
)

/**
 * Anatomical 2-bone analytical 3D IK solver for feet (hip -> knee -> ankle) and
 * hands (shoulder -> elbow -> wrist), plus Center-of-Mass (CoM) balance evaluation
 * and foot ground-locking adjustments.
 */
object IKSolver3D {

    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

    /**
     * Solves exact 3D triangle geometry for a two-bone limb from [rootPos] toward [targetPos],
     * bending the mid joint (knee or elbow) along [poleHint] and aligning the upper bone's twist
     * around its long axis so the child bone's pitch bend ([childBendSign]) lies strictly inside
     * the IK triangle plane (within [parentRotation] local frame).
     */
    fun solveTwoBone(
        rootPos: Vec3,
        targetPos: Vec3,
        upperLen: Float,
        lowerLen: Float,
        poleHint: Vec3,
        minBendDeg: Float = 4f,
        maxBendDeg: Float = 142f,
        childBendSign: Float = 1f,
        parentRotation: Euler3D = Euler3D.ZERO
    ): TwoBoneIKResult {
        val safeU = upperLen.coerceAtLeast(1f)
        val safeL = lowerLen.coerceAtLeast(1f)
        val toTarget = (targetPos - rootPos).sanitized()
        val rawDist = toTarget.length()
        val minReach = (abs(safeU - safeL) + 1.2f).coerceAtLeast(1.5f)
        val maxReach = (safeU + safeL) * 0.992f
        val clampedDist = rawDist.coerceIn(minReach, maxReach)
        val dir = toTarget.normalized(Vec3(0f, 1f, 0f))

        // Project pole hint orthogonal to root->target axis
        val poleRaw = (poleHint - dir * poleHint.dot(dir))
        val orthoFallback = if (abs(dir.z) < 0.85f) Vec3(0f, 0f, 1f) else Vec3(1f, 0f, 0f)
        val poleDir = poleRaw.normalized((orthoFallback - dir * orthoFallback.dot(dir)).normalized(Vec3.FORWARD))

        // Law of cosines for triangle sides (safeU, safeL, clampedDist)
        val cosAlpha = ((safeU * safeU + clampedDist * clampedDist - safeL * safeL) /
            (2f * safeU * clampedDist)).coerceIn(-0.998f, 0.998f)
        val sinAlpha = sqrt((1f - cosAlpha * cosAlpha).coerceAtLeast(0f))

        val midPos = rootPos + dir * (safeU * cosAlpha) + poleDir * (safeU * sinAlpha)
        val endPos = rootPos + dir * clampedDist

        val uVec = (midPos - rootPos).normalized(Vec3(0f, 1f, 0f))
        val lVec = (endPos - midPos).normalized(Vec3(0f, 1f, 0f))
        val dotUL = uVec.dot(lVec).coerceIn(-0.998f, 0.998f)
        val rawBendDeg = acos(dotUL) * RAD_TO_DEG
        val clampedBend = rawBendDeg.coerceIn(minBendDeg, maxBendDeg)

        val uLocal = inverseRotateVec(parentRotation, uVec).normalized(Vec3(0f, 1f, 0f))
        val lLocal = inverseRotateVec(parentRotation, lVec).normalized(Vec3(0f, 1f, 0f))
        val poleLocal = inverseRotateVec(parentRotation, poleDir).normalized(Vec3.FORWARD)
        val upperEuler = eulerFromDownAxisAndPole(
            uDir = uLocal,
            lDir = lLocal,
            childBendSign = childBendSign,
            poleFallback = poleLocal
        )

        return TwoBoneIKResult(
            rootPos = rootPos,
            midJointPos = midPos,
            endEffectorPos = endPos,
            upperEuler = upperEuler,
            lowerBendDeg = KinematicsSanitizer.sanitizeFloat(clampedBend, 0f, minBendDeg, maxBendDeg),
            reachedTarget = rawDist <= maxReach * 1.03f
        )
    }

    /**
     * Exact orthonormal basis -> Euler solve aligning the limb down axis (+Y_local) to [uDir]
     * and twisting around +Y_local so child's pitch axis (+X_local) is normal to the IK bend plane,
     * landing the lower segment strictly on [lDir] when child pitch is `childBendSign * lowerBendDeg`.
     */
    fun eulerFromDownAxisAndPole(
        uDir: Vec3,
        lDir: Vec3,
        childBendSign: Float = 1f,
        poleFallback: Vec3 = Vec3.FORWARD
    ): Euler3D {
        val yAxis = uDir.normalized(Vec3(0f, 1f, 0f))
        val perpL = lDir - yAxis * lDir.dot(yAxis)
        val zCandidate = if (perpL.lengthSquared() > 1e-5f) {
            // Child rotates R_x(bendSign * bend): local Y maps to (0, cos(b), +sin(b)*bendSign)
            (perpL * (if (childBendSign >= 0f) 1f else -1f)).normalized()
        } else {
            val perpPole = poleFallback - yAxis * poleFallback.dot(yAxis)
            val chosen = if (perpPole.lengthSquared() > 1e-5f) perpPole.normalized() else {
                val arb = if (abs(yAxis.z) < 0.85f) Vec3(0f, 0f, 1f) else Vec3(1f, 0f, 0f)
                (arb - yAxis * arb.dot(yAxis)).normalized()
            }
            // Pole points opposite child bend on knees/elbows when nearly straight
            chosen * (if (childBendSign >= 0f) -1f else 1f)
        }
        val xAxis = yAxis.cross(zCandidate).normalized(Vec3.RIGHT)
        val zAxis = xAxis.cross(yAxis).normalized(Vec3.FORWARD)
        return Transform3D.extractEulerFromColumns(col0 = xAxis, col1 = yAxis, col2 = zAxis)
    }

    /**
     * Exact inverse of [Euler3D.rotateVec] applied to local down-axis `Vec3(0f, 1f, 0f)`
     * so IK-solved shoulder and hip bones orient identically inside [Transform3D].
     */
    fun eulerFromDownAxis(dir: Vec3): Euler3D {
        val d = dir.normalized(Vec3(0f, 1f, 0f))
        val rollRad = atan2(-d.x, hypot(d.y, d.z).coerceAtLeast(1e-5f))
        val pitchRad = atan2(d.z, d.y)
        return Euler3D(
            pitchDeg = KinematicsSanitizer.sanitizeFloat(pitchRad * RAD_TO_DEG, 0f, -175f, 175f),
            yawDeg = 0f,
            rollDeg = KinematicsSanitizer.sanitizeFloat(rollRad * RAD_TO_DEG, 0f, -175f, 175f)
        )
    }

    fun inverseRotateVec(euler: Euler3D, v: Vec3): Vec3 {
        if (abs(euler.pitchDeg) < 1e-3f && abs(euler.yawDeg) < 1e-3f && abs(euler.rollDeg) < 1e-3f) return v
        val rx = Euler3D.toRad(-euler.pitchDeg)
        val ry = Euler3D.toRad(-euler.yawDeg)
        val rz = Euler3D.toRad(-euler.rollDeg)

        // Inverse of (R_y * R_x * R_z) = R_z(-roll) * R_x(-pitch) * R_y(-yaw)
        val cy = kotlin.math.cos(ry); val sy = kotlin.math.sin(ry)
        val x1 = v.x * cy + v.z * sy
        val y1 = v.y
        val z1 = -v.x * sy + v.z * cy

        val cx = kotlin.math.cos(rx); val sx = kotlin.math.sin(rx)
        val x2 = x1
        val y2 = y1 * cx - z1 * sx
        val z2 = y1 * sx + z1 * cx

        val cz = kotlin.math.cos(rz); val sz = kotlin.math.sin(rz)
        val x3 = x2 * cz - y2 * sz
        val y3 = x2 * sz + y2 * cz
        return Vec3(x3, y3, z2)
    }

    /**
     * Converts a world-space pixel delta relative to character feet into un-yawed character-local
     * 3D rig units (rotating by `-bodyYawDeg`) so 3D Pass-2 body rotation lands limbs accurately on targets.
     */
    fun worldDeltaToCharacterLocal(
        dxPx: Float,
        dyPx: Float,
        dzUnits: Float,
        unitPx: Float = 1f,
        bodyYawDeg: Float = 0f
    ): Vec3 {
        val safeScale = unitPx.coerceAtLeast(0.05f)
        val wx = KinematicsSanitizer.sanitizeFloat(dxPx / safeScale, 0f, -60f, 60f)
        val wy = KinematicsSanitizer.sanitizeFloat(dyPx / safeScale, -26f, -90f, 40f)
        val wz = KinematicsSanitizer.sanitizeFloat(dzUnits, 0f, -60f, 60f)
        val invRad = Euler3D.toRad(-bodyYawDeg)
        val c = kotlin.math.cos(invRad)
        val s = kotlin.math.sin(invRad)
        return Vec3(
            x = wx * c + wz * s,
            y = wy,
            z = -wx * s + wz * c
        ).sanitized()
    }

    /**
     * Evaluates leg stance IK against optional ground height deltas so feet stay firmly
     * planted on flat or stepped UI surfaces without hovering or interpenetrating.
     */
    fun solveFootStanceTarget(
        hipPos: Vec3,
        desiredFootWorld: Vec3,
        supportFloorLocalY: Float,
        isLiftActive: Boolean
    ): Vec3 {
        val groundedY = if (isLiftActive) {
            minOf(desiredFootWorld.y, supportFloorLocalY)
        } else {
            supportFloorLocalY
        }
        return Vec3(
            x = KinematicsSanitizer.sanitizeFloat(desiredFootWorld.x, hipPos.x, -45f, 45f),
            y = KinematicsSanitizer.sanitizeFloat(groundedY, hipPos.y + 20f, -12f, 12f),
            z = KinematicsSanitizer.sanitizeFloat(desiredFootWorld.z, 0f, -24f, 24f)
        )
    }

    /**
     * Computes 3D mass-weighted Center of Mass across all active skeletal bones and evaluates
     * how centered it is over the ground support base.
     */
    fun computeCenterOfMassAndBalance(
        evaluatedBones: Map<String, EvaluatedBone3D>,
        hierarchy: Map<String, RigBone3D>,
        leftFootPos: Vec3,
        rightFootPos: Vec3,
        isGrounded: Boolean
    ): Pair<Vec3, Float> {
        var totalMass = 0f
        var wx = 0f
        var wy = 0f
        var wz = 0f
        for ((id, evalBone) in evaluatedBones) {
            val weight = hierarchy[id]?.massWeight ?: 0.5f
            if (weight <= 0f) continue
            val mid = (evalBone.startWorld + evalBone.endWorld) * 0.5f
            wx += mid.x * weight
            wy += mid.y * weight
            wz += mid.z * weight
            totalMass += weight
        }
        if (totalMass <= 0.001f) {
            return Vec3(0f, -26f, 0f) to 1f
        }
        val com = Vec3(wx / totalMass, wy / totalMass, wz / totalMass).sanitized()
        if (!isGrounded) {
            return com to 1f
        }
        val supportCenterX = (leftFootPos.x + rightFootPos.x) * 0.5f
        val supportHalfSpan = (abs(rightFootPos.x - leftFootPos.x) * 0.5f).coerceAtLeast(7.5f)
        val offsetRatio = abs(com.x - supportCenterX) / supportHalfSpan
        val stability = (1f - (offsetRatio - 0.5f).coerceAtLeast(0f) * 0.55f).coerceIn(0.15f, 1f)
        return com to stability
    }
}
