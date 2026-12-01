package co.znxdnd.echotalk.companion.engine

import co.znxdnd.echotalk.companion.rig.Euler3D
import co.znxdnd.echotalk.companion.rig.EvaluatedBone3D
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.RigBone3D
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3

data class CharacterPart(
    val name: String,
    val localTransform: RigTransform2D = RigTransform2D(),
    val parent: String? = null,
    val minRotationDeg: Float = -180f,
    val maxRotationDeg: Float = 180f
) {
    val position: Pair<Float, Float> get() = Pair(localTransform.tx, localTransform.ty)
    val rotation: Float get() = localTransform.rotationDeg
    val scale: Pair<Float, Float> get() = Pair(localTransform.scaleX, localTransform.scaleY)

    fun clampTransform(transform: RigTransform2D): RigTransform2D {
        return transform.copy(
            rotationDeg = transform.rotationDeg.coerceIn(minRotationDeg, maxRotationDeg),
            scaleX = transform.scaleX.coerceIn(0.4f, 1.8f),
            scaleY = transform.scaleY.coerceIn(0.4f, 1.8f)
        )
    }
}

data class AnimationPose(
    val partTransforms: Map<String, RigTransform2D> = emptyMap(),
    val name: String = "pose"
)

data class CharacterModel(
    val personalityName: String = "Cheery Chibi",
    val movementSpeed: Float = 140f,
    val acceleration: Float = 520f,
    val bodyProportions: Float = 1f,
    val climbSpeed: Float = 96f,
    val gripStaminaSec: Float = 7.5f,
    val balanceStabilityThreshold: Float = 0.35f,
    val animationConfig: Map<String, Any> = emptyMap()
)

class CharacterRig(
    val parts: Map<String, CharacterPart> = defaultParts(),
    val bones3D: Map<String, RigBone3D> = SkeletonBones3D.createDefaultHierarchy()
) {
    val head: CharacterPart? get() = parts[PART_HEAD]
    val face: CharacterPart? get() = parts[PART_FACE]
    val hair: CharacterPart? get() = parts[PART_HAIR]
    val torso: CharacterPart? get() = parts[PART_TORSO]
    val leftArm: CharacterPart? get() = parts[PART_LEFT_ARM]
    val rightArm: CharacterPart? get() = parts[PART_RIGHT_ARM]
    val leftHand: CharacterPart? get() = parts[PART_LEFT_HAND]
    val rightHand: CharacterPart? get() = parts[PART_RIGHT_HAND]
    val leftLeg: CharacterPart? get() = parts[PART_LEFT_LEG]
    val rightLeg: CharacterPart? get() = parts[PART_RIGHT_LEG]
    val leftFoot: CharacterPart? get() = parts[PART_LEFT_FOOT]
    val rightFoot: CharacterPart? get() = parts[PART_RIGHT_FOOT]
    val clothing: CharacterPart? get() = parts[PART_CLOTHING]

    fun evaluateWorldTransform(
        partName: String,
        baseTransform: RigTransform2D,
        pose: AnimationPose
    ): RigTransform2D {
        return evaluateWorldTransformInternal(partName, baseTransform, pose, mutableSetOf())
    }

    private fun evaluateWorldTransformInternal(
        partName: String,
        baseTransform: RigTransform2D,
        pose: AnimationPose,
        visited: MutableSet<String>
    ): RigTransform2D {
        if (!visited.add(partName)) return baseTransform // Cycle guard
        val part = parts[partName] ?: return baseTransform
        val rawPoseTransform = pose.partTransforms[partName] ?: part.localTransform
        val constrainedTransform = part.clampTransform(rawPoseTransform)
        val parentTransform = part.parent?.let {
            evaluateWorldTransformInternal(it, baseTransform, pose, visited)
        } ?: baseTransform
        return parentTransform.composeChild(constrainedTransform)
    }

    fun evaluateAllWorldTransforms(
        baseTransform: RigTransform2D,
        pose: AnimationPose
    ): Map<String, RigTransform2D> {
        return parts.keys.associateWith { evaluateWorldTransform(it, baseTransform, pose) }
    }

    /**
     * Evaluates hierarchical 3D world-space transforms for all connected bones,
     * clamping every joint rotation against its anatomical [JointConstraint3D].
     */
    fun evaluateAllBones3D(
        rootTransform: Transform3D = Transform3D.IDENTITY,
        localRotations: Map<String, Euler3D> = emptyMap(),
        localOffsets: Map<String, Vec3> = emptyMap()
    ): Map<String, EvaluatedBone3D> {
        val worldTransforms = linkedMapOf<String, Transform3D>()
        val evaluated = linkedMapOf<String, EvaluatedBone3D>()

        fun resolve(boneId: String, visited: MutableSet<String>): Transform3D {
            worldTransforms[boneId]?.let { return it }
            if (!visited.add(boneId)) return rootTransform
            val bone = bones3D[boneId] ?: return rootTransform
            val parentTf = bone.parentId?.let { resolve(it, visited) } ?: rootTransform
            val clampedRot = bone.constraint.clamp(localRotations[boneId] ?: Euler3D.ZERO)
            val offsetDelta = localOffsets[boneId] ?: Vec3.ZERO
            val localTf = Transform3D(
                position = (bone.restOffset + offsetDelta).sanitized(),
                rotation = clampedRot
            )
            val worldTf = parentTf.composeChild(localTf)
            worldTransforms[boneId] = worldTf
            return worldTf
        }

        for ((id, bone) in bones3D) {
            val tf = resolve(id, mutableSetOf())
            val axisLocal = when (id) {
                SkeletonBones3D.LEFT_FOOT, SkeletonBones3D.RIGHT_FOOT -> Vec3(0f, 1.4f, bone.boneLength)
                SkeletonBones3D.LEFT_TOE, SkeletonBones3D.RIGHT_TOE -> Vec3(0f, 0f, bone.boneLength)
                SkeletonBones3D.PELVIS, SkeletonBones3D.SPINE_LOWER, SkeletonBones3D.SPINE_CHEST,
                SkeletonBones3D.NECK, SkeletonBones3D.HEAD, SkeletonBones3D.HAIR_CROWN -> Vec3(0f, -bone.boneLength, 0f)
                SkeletonBones3D.LEFT_CLAVICLE -> Vec3(-bone.boneLength, 0f, 0f)
                SkeletonBones3D.RIGHT_CLAVICLE -> Vec3(bone.boneLength, 0f, 0f)
                else -> Vec3(0f, bone.boneLength, 0f)
            }
            val startWorld = tf.position
            val endWorld = tf.transformPoint(axisLocal)
            evaluated[id] = EvaluatedBone3D(
                id = id,
                startWorld = startWorld,
                endWorld = endWorld,
                transform = tf,
                radius = bone.radius
            )
        }
        return evaluated
    }

    fun computeCenterOfMass3D(
        evaluatedBones: Map<String, EvaluatedBone3D>,
        isGrounded: Boolean = true
    ): Pair<Vec3, Float> {
        val leftFoot = evaluatedBones[SkeletonBones3D.LEFT_FOOT]?.endWorld ?: Vec3(-6f, 0f, 0f)
        val rightFoot = evaluatedBones[SkeletonBones3D.RIGHT_FOOT]?.endWorld ?: Vec3(6f, 0f, 0f)
        return IKSolver3D.computeCenterOfMassAndBalance(
            evaluatedBones = evaluatedBones,
            hierarchy = bones3D,
            leftFootPos = leftFoot,
            rightFootPos = rightFoot,
            isGrounded = isGrounded
        )
    }

    companion object {
        const val PART_ROOT = "root"
        const val PART_TORSO = "torso"
        const val PART_NECK = "neck"
        const val PART_HEAD = "head"
        const val PART_FACE = "face"
        const val PART_HAIR = "hair"
        const val PART_LEFT_ARM = "left_arm"
        const val PART_RIGHT_ARM = "right_arm"
        const val PART_LEFT_HAND = "left_hand"
        const val PART_RIGHT_HAND = "right_hand"
        const val PART_LEFT_LEG = "left_leg"
        const val PART_RIGHT_LEG = "right_leg"
        const val PART_LEFT_FOOT = "left_foot"
        const val PART_RIGHT_FOOT = "right_foot"
        const val PART_CLOTHING = "clothing"

        fun defaultParts(): Map<String, CharacterPart> = mapOf(
            PART_ROOT to CharacterPart(PART_ROOT, RigTransform2D(), null, -25f, 25f),
            PART_TORSO to CharacterPart(PART_TORSO, RigTransform2D(ty = -26f), PART_ROOT, -35f, 35f),
            PART_CLOTHING to CharacterPart(PART_CLOTHING, RigTransform2D(ty = 4f), PART_TORSO, -22f, 22f),
            PART_NECK to CharacterPart(PART_NECK, RigTransform2D(ty = -20f), PART_TORSO, -18f, 18f),
            PART_HEAD to CharacterPart(PART_HEAD, RigTransform2D(ty = -4f), PART_NECK, -35f, 35f),
            PART_FACE to CharacterPart(PART_FACE, RigTransform2D(ty = -20f), PART_HEAD, -15f, 15f),
            PART_HAIR to CharacterPart(PART_HAIR, RigTransform2D(ty = -28f), PART_HEAD, -24f, 24f),
            PART_LEFT_ARM to CharacterPart(PART_LEFT_ARM, RigTransform2D(tx = -14f, ty = -12f), PART_TORSO, -165f, 165f),
            PART_RIGHT_ARM to CharacterPart(PART_RIGHT_ARM, RigTransform2D(tx = 14f, ty = -12f), PART_TORSO, -165f, 165f),
            PART_LEFT_HAND to CharacterPart(PART_LEFT_HAND, RigTransform2D(tx = -4f, ty = 14f), PART_LEFT_ARM, -75f, 75f),
            PART_RIGHT_HAND to CharacterPart(PART_RIGHT_HAND, RigTransform2D(tx = 4f, ty = 14f), PART_RIGHT_ARM, -75f, 75f),
            PART_LEFT_LEG to CharacterPart(PART_LEFT_LEG, RigTransform2D(tx = -6f, ty = 6f), PART_TORSO, -110f, 110f),
            PART_RIGHT_LEG to CharacterPart(PART_RIGHT_LEG, RigTransform2D(tx = 6f, ty = 6f), PART_TORSO, -110f, 110f),
            PART_LEFT_FOOT to CharacterPart(PART_LEFT_FOOT, RigTransform2D(ty = 18f), PART_LEFT_LEG, -65f, 65f),
            PART_RIGHT_FOOT to CharacterPart(PART_RIGHT_FOOT, RigTransform2D(ty = 18f), PART_RIGHT_LEG, -65f, 65f)
        )

        fun createDefaultCompanionRig(): CharacterRig = CharacterRig(defaultParts())
    }
}
