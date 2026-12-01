package co.znxdnd.echotalk.companion.animation

import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.EmotionProfile
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.PhysicalPostureMode
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.Euler3D
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.SolvedCharacter3DPose
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unified procedural 3D layered animation solver uniting:
 * 1. Root locomotion, body yaw (`0°` viewer-facing, `±40°` 3/4, `±85°` side profile, `±180°` rear), and weight shift.
 * 2. Hierarchical spine -> chest -> neck -> head overlapping follow-through & anticipation.
 * 3. Emotion personality posture (`spineSlouchDeg`, `shoulderTension`, `bounceScale`, speed/cadence).
 * 4. Analytical 3D Two-Bone IK with parent-space pole-plane alignment for feet and hands.
 * 5. Mass-weighted 3D Center-of-Mass (CoM) evaluation & posture/pendulum compensation.
 */
object LayeredAnimationPipeline {

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    /**
     * Converts a continuous animation + physics frame into a fully connected 3D skeletal pose.
     * Coordinates are normalized character rig units (`y = 0` ground plane, `-y` = UP, `+z` = forward toward viewer).
     */
    fun solvePose3D(
        rig: CharacterRig = CharacterRig.createDefaultCompanionRig(),
        pose: CharacterRigPose,
        characterState: CharacterState? = null,
        emotionProfile: EmotionProfile = EmotionProfile(),
        bodyYawDeg: Float = 0f,
        cameraYawDeg: Float = 0f,
        cameraPitchDeg: Float = -5f,
        isGrounded: Boolean = true,
        leftFloorDeltaY: Float = 0f,
        rightFloorDeltaY: Float = 0f,
        leftHandTargetLocal: Vec3? = null,
        rightHandTargetLocal: Vec3? = null,
        handReachBlend: Float = 0f,
        isGrabbing: Boolean = false,
        secondaryMotion: SecondaryPhysicsController.SecondaryMotionResult? = null,
        leftFootTargetLocal: Vec3? = null,
        rightFootTargetLocal: Vec3? = null,
        footReachBlend: Float = 0f,
        balanceComShiftX: Float = 0f,
        bodyPitchDeg: Float = 0f,
        bodyRollDeg: Float = 0f,
        impactSquashScale: Float = 1f,
        postureMode: PhysicalPostureMode = PhysicalPostureMode.STANDING,
        pendulumAngleDeg: Float = 0f
    ): SolvedCharacter3DPose {
        val behavior = emotionProfile.personalityBehavior
        val safeBodyYaw = KinematicsSanitizer.sanitizeFloat(
            bodyYawDeg + pose.headTurnRatio * 10f,
            0f,
            -360f,
            360f
        )
        val safeCamYaw = KinematicsSanitizer.sanitizeFloat(cameraYawDeg, 0f, -360f, 360f)
        val safeCamPitch = KinematicsSanitizer.sanitizeFloat(cameraPitchDeg, -5f, -45f, 45f)

        val safeImpactSquash = KinematicsSanitizer.sanitizeFloat(impactSquashScale, 1f, 0.78f, 1.2f)
        val squash = Vec3(
            KinematicsSanitizer.sanitizeFloat(pose.squashX / safeImpactSquash.coerceAtLeast(0.8f), 1f, 0.78f, 1.25f),
            KinematicsSanitizer.sanitizeFloat(pose.stretchY * safeImpactSquash, 1f, 0.76f, 1.25f),
            KinematicsSanitizer.sanitizeFloat(pose.squashX / safeImpactSquash.coerceAtLeast(0.8f), 1f, 0.78f, 1.25f)
        )

        val postureDropY = when (postureMode) {
            PhysicalPostureMode.CROUCHING -> 4.2f
            PhysicalPostureMode.SITTING -> 7.5f
            PhysicalPostureMode.LYING_DOWN -> 10.5f
            else -> 0f
        }
        val safePendulum = KinematicsSanitizer.sanitizeFloat(pendulumAngleDeg, 0f, -40f, 40f)

        // Root transform carries global vertical hop/drop + lateral weight shift + body orientation yaw
        val pelvisLateralShift = (pose.torsoTwistX * 2.4f + pose.rootX * 0.25f + balanceComShiftX * 0.35f).coerceIn(-8f, 8f)
        val bounceMul = behavior.bounceScale.coerceIn(0.45f, 1.6f)
        val safeBodyPitch = KinematicsSanitizer.sanitizeFloat(bodyPitchDeg, 0f, -360f, 360f)
        val safeBodyRoll = KinematicsSanitizer.sanitizeFloat(bodyRollDeg, 0f, -360f, 360f)
        val isBackflip = characterState == CharacterState.BACKFLIP
        val isHandstand = characterState == CharacterState.HANDSTAND
        val resolvedRootY = when {
            isHandstand -> -61f + KinematicsSanitizer.sanitizeFloat(pose.rootY, 0f, -12f, 12f)
            isBackflip -> {
                // Pivot somersault smoothly around center of mass (~y = -32) while tucked in air
                val flipRad = pose.rootTiltDeg * DEG_TO_RAD
                val comY = -32f
                val pivotCompY = comY * (1f - cos(flipRad))
                KinematicsSanitizer.sanitizeFloat(pose.rootY * bounceMul + pivotCompY, 0f, -72f, 24f)
            }
            else -> KinematicsSanitizer.sanitizeFloat(pose.rootY * bounceMul, 0f, -44f, 18f)
        }
        val resolvedRootPitch = when {
            isBackflip -> KinematicsSanitizer.sanitizeFloat(pose.rootTiltDeg, 0f, -360f, 360f)
            else -> (safeBodyPitch * 0.25f).coerceIn(-12f, 12f)
        }
        val resolvedRootRoll = when {
            isHandstand -> KinematicsSanitizer.sanitizeFloat(pose.rootTiltDeg, 180f, -360f, 360f)
            isBackflip -> KinematicsSanitizer.sanitizeFloat(safeBodyRoll * 0.25f, 0f, -24f, 24f)
            else -> KinematicsSanitizer.sanitizeFloat(pose.rootTiltDeg + safeBodyRoll * 0.4f + safePendulum * 0.65f, 0f, -35f, 35f)
        }
        val rootTransform = Transform3D(
            position = Vec3(
                x = if (isHandstand) KinematicsSanitizer.sanitizeFloat(pose.rootX * 0.35f, 0f, -14f, 14f) else 0f,
                y = resolvedRootY,
                z = 0f
            ),
            rotation = Euler3D(
                pitchDeg = resolvedRootPitch,
                yawDeg = safeBodyYaw,
                rollDeg = resolvedRootRoll
            ),
            scale = squash
        )

        // Distribute torso lean + emotion slouch + breathing naturally across pelvis -> lower spine -> chest -> neck -> head
        val postureSlouch = when (postureMode) {
            PhysicalPostureMode.CROUCHING -> 9f
            PhysicalPostureMode.LYING_DOWN -> 12f
            else -> 0f
        }
        val combinedForwardLean = KinematicsSanitizer.sanitizeFloat(
            pose.torsoLeanDeg * 0.45f + behavior.spineSlouchDeg * 0.65f + safeBodyPitch * 0.35f + postureSlouch,
            0f,
            -30f,
            38f
        )
        val twistDeg = KinematicsSanitizer.sanitizeFloat(pose.torsoTwistX * 18f, 0f, -32f, 32f)
        val rollSwayDeg = KinematicsSanitizer.sanitizeFloat(pose.torsoLeanDeg * 0.35f + safeBodyRoll * 0.55f + safePendulum * 0.3f, 0f, -26f, 26f)
        val slouchPitch = behavior.spineSlouchDeg.coerceIn(-12f, 18f)

        val baseRotations = linkedMapOf<String, Euler3D>()
        val baseOffsets = linkedMapOf<String, Vec3>()

        baseOffsets[SkeletonBones3D.PELVIS] = Vec3(pelvisLateralShift, (pose.pelvisY + postureDropY).coerceAtMost(13f), 0f)
        baseRotations[SkeletonBones3D.PELVIS] = Euler3D(
            pitchDeg = combinedForwardLean * 0.30f,
            yawDeg = -twistDeg * 0.45f,
            rollDeg = rollSwayDeg * 0.30f
        )

        baseRotations[SkeletonBones3D.SPINE_LOWER] = Euler3D(
            pitchDeg = combinedForwardLean * 0.40f + slouchPitch * 0.45f,
            yawDeg = twistDeg * 0.55f,
            rollDeg = rollSwayDeg * 0.35f
        )

        baseRotations[SkeletonBones3D.SPINE_CHEST] = Euler3D(
            pitchDeg = combinedForwardLean * 0.30f + slouchPitch * 0.55f,
            yawDeg = twistDeg * 0.85f,
            rollDeg = rollSwayDeg * 0.35f
        )

        // Clavicles shrug/relax based on emotion shoulderTension & breathing bounce
        val clavicleLiftDeg = (behavior.shoulderTension * 10f - pose.shoulderBounceY * 2.2f).coerceIn(-14f, 18f)
        baseRotations[SkeletonBones3D.LEFT_CLAVICLE] = Euler3D(
            pitchDeg = -slouchPitch * 0.25f,
            yawDeg = -twistDeg * 0.2f,
            rollDeg = clavicleLiftDeg
        )
        baseRotations[SkeletonBones3D.RIGHT_CLAVICLE] = Euler3D(
            pitchDeg = -slouchPitch * 0.25f,
            yawDeg = -twistDeg * 0.2f,
            rollDeg = -clavicleLiftDeg
        )

        // Neck & Head counter-stabilize torso lean so eyes stay level on target (VOR reflex)
        val gazeHeadYawDeg = (pose.headTurnRatio * 34f).coerceIn(-55f, 55f)
        baseOffsets[SkeletonBones3D.NECK] = Vec3(
            x = pose.headOffsetX * 0.35f,
            y = pose.headOffsetY * 0.35f,
            z = 0f
        )
        baseRotations[SkeletonBones3D.NECK] = Euler3D(
            pitchDeg = -combinedForwardLean * 0.35f + pose.headNodDeg * 0.35f,
            yawDeg = gazeHeadYawDeg * 0.38f,
            rollDeg = pose.headTiltDeg * 0.35f
        )
        baseOffsets[SkeletonBones3D.HEAD] = Vec3(
            x = pose.headOffsetX * 0.65f,
            y = pose.headOffsetY * 0.65f,
            z = 0f
        )
        baseRotations[SkeletonBones3D.HEAD] = Euler3D(
            pitchDeg = -combinedForwardLean * 0.45f - slouchPitch * 0.45f + pose.headNodDeg * 0.65f,
            yawDeg = gazeHeadYawDeg * 0.62f,
            rollDeg = pose.headTiltDeg * 0.65f
        )

        val secHair = secondaryMotion?.hair ?: pose.hair
        baseOffsets[SkeletonBones3D.HAIR_CROWN] = Vec3(
            x = secHair.topCurlsOffsetX * 0.45f,
            y = secHair.topCurlsOffsetY * 0.45f,
            z = 0f
        )
        baseRotations[SkeletonBones3D.HAIR_CROWN] = Euler3D(
            pitchDeg = -secHair.backMassOffsetY * 0.9f,
            yawDeg = secHair.backMassTiltDeg * 0.5f,
            rollDeg = (secHair.leftCurlsRotDeg + secHair.rightCurlsRotDeg) * 0.25f
        )

        // Pass 1: Evaluate upper-body & pelvis world anchors in character-local 3D space (yaw=0 reference frame for clean IK)
        val charSpaceRoot = Transform3D(
            position = rootTransform.position,
            rotation = Euler3D(rootTransform.rotation.pitchDeg, 0f, rootTransform.rotation.rollDeg),
            scale = squash
        )
        val torsoPass = rig.evaluateAllBones3D(charSpaceRoot, baseRotations, baseOffsets)

        // Solve 3D Leg IK (grounded stance contact lock + swing lift + knee forward bend in pelvis parent frame)
        val hipLWorld = torsoPass[SkeletonBones3D.LEFT_THIGH]?.startWorld ?: Vec3(-6f, -23f, 0f)
        val hipRWorld = torsoPass[SkeletonBones3D.RIGHT_THIGH]?.startWorld ?: Vec3(6f, -23f, 0f)
        val pelvisWorldRot = torsoPass[SkeletonBones3D.PELVIS]?.transform?.rotation ?: Euler3D.ZERO
        val strideMul = behavior.strideScale.coerceIn(0.65f, 1.35f)

        val leftLegResult = solveLegIK(
            hipWorld = hipLWorld,
            pelvisRotation = pelvisWorldRot,
            limbPose = pose.leftLeg,
            isLeft = true,
            characterState = characterState,
            postureMode = postureMode,
            strideScale = strideMul,
            isGrounded = isGrounded,
            floorDeltaY = leftFloorDeltaY,
            footTargetLocal = leftFootTargetLocal,
            footReachBlend = footReachBlend
        )
        val rightLegResult = solveLegIK(
            hipWorld = hipRWorld,
            pelvisRotation = pelvisWorldRot,
            limbPose = pose.rightLeg,
            isLeft = false,
            characterState = characterState,
            postureMode = postureMode,
            strideScale = strideMul,
            isGrounded = isGrounded,
            floorDeltaY = rightFloorDeltaY,
            footTargetLocal = rightFootTargetLocal,
            footReachBlend = footReachBlend
        )
        baseRotations[SkeletonBones3D.LEFT_THIGH] = leftLegResult.first.upperEuler
        baseRotations[SkeletonBones3D.LEFT_SHIN] = Euler3D(
            pitchDeg = -leftLegResult.first.lowerBendDeg,
            yawDeg = 0f,
            rollDeg = 0f
        )
        baseRotations[SkeletonBones3D.LEFT_FOOT] = leftLegResult.second
        baseRotations[SkeletonBones3D.LEFT_TOE] = Euler3D(
            pitchDeg = (-leftLegResult.second.pitchDeg * 0.55f).coerceIn(-35f, 35f),
            yawDeg = 0f,
            rollDeg = 0f
        )

        baseRotations[SkeletonBones3D.RIGHT_THIGH] = rightLegResult.first.upperEuler
        baseRotations[SkeletonBones3D.RIGHT_SHIN] = Euler3D(
            pitchDeg = -rightLegResult.first.lowerBendDeg,
            yawDeg = 0f,
            rollDeg = 0f
        )
        baseRotations[SkeletonBones3D.RIGHT_FOOT] = rightLegResult.second
        baseRotations[SkeletonBones3D.RIGHT_TOE] = Euler3D(
            pitchDeg = (-rightLegResult.second.pitchDeg * 0.55f).coerceIn(-35f, 35f),
            yawDeg = 0f,
            rollDeg = 0f
        )

        // Solve 3D Arm IK inside respective clavicle parent rotation frame
        val shoulderLWorld = torsoPass[SkeletonBones3D.LEFT_UPPER_ARM]?.startWorld ?: Vec3(-12.5f, -43f, 0f)
        val shoulderRWorld = torsoPass[SkeletonBones3D.RIGHT_UPPER_ARM]?.startWorld ?: Vec3(12.5f, -43f, 0f)
        val leftClavicleRot = torsoPass[SkeletonBones3D.LEFT_CLAVICLE]?.transform?.rotation ?: Euler3D.ZERO
        val rightClavicleRot = torsoPass[SkeletonBones3D.RIGHT_CLAVICLE]?.transform?.rotation ?: Euler3D.ZERO

        val leftArmIk = solveArmIK(
            shoulderWorld = shoulderLWorld,
            clavicleRotation = leftClavicleRot,
            limbPose = pose.leftArm,
            isLeft = true,
            characterState = characterState,
            reachTargetLocal = leftHandTargetLocal,
            reachBlend = handReachBlend
        )
        val rightArmIk = solveArmIK(
            shoulderWorld = shoulderRWorld,
            clavicleRotation = rightClavicleRot,
            limbPose = pose.rightArm,
            isLeft = false,
            characterState = characterState,
            reachTargetLocal = rightHandTargetLocal,
            reachBlend = handReachBlend
        )

        baseRotations[SkeletonBones3D.LEFT_UPPER_ARM] = leftArmIk.first.upperEuler
        baseRotations[SkeletonBones3D.LEFT_FOREARM] = Euler3D(
            pitchDeg = leftArmIk.first.lowerBendDeg,
            yawDeg = 0f,
            rollDeg = 0f
        )
        baseRotations[SkeletonBones3D.LEFT_HAND] = leftArmIk.second

        baseRotations[SkeletonBones3D.RIGHT_UPPER_ARM] = rightArmIk.first.upperEuler
        baseRotations[SkeletonBones3D.RIGHT_FOREARM] = Euler3D(
            pitchDeg = rightArmIk.first.lowerBendDeg,
            yawDeg = 0f,
            rollDeg = 0f
        )
        baseRotations[SkeletonBones3D.RIGHT_HAND] = rightArmIk.second

        // Pass 2: Evaluate complete hierarchical 3D skeleton rotated by bodyYawDeg
        val evaluated = rig.evaluateAllBones3D(rootTransform, baseRotations, baseOffsets)
        val (com, stability) = rig.computeCenterOfMass3D(evaluated, isGrounded = isGrounded)

        val leftHandPose = if (isGrabbing && leftHandTargetLocal != null) HandRigPose.grabbing(0.95f) else pose.leftHand
        val rightHandPose = if (isGrabbing && rightHandTargetLocal != null) HandRigPose.grabbing(0.95f) else pose.rightHand

        return SolvedCharacter3DPose(
            bodyYawDeg = safeBodyYaw,
            cameraYawDeg = safeCamYaw,
            cameraPitchDeg = safeCamPitch,
            centerOfMass = com,
            boneRotations = baseRotations,
            boneOffsets = baseOffsets,
            evaluatedBones = evaluated,
            leftHandPose = leftHandPose,
            rightHandPose = rightHandPose,
            leftFootGrounded = isGrounded && abs(pose.leftLeg.liftY) < 1.2f,
            rightFootGrounded = isGrounded && abs(pose.rightLeg.liftY) < 1.2f,
            leftHandTargetWorld = leftHandTargetLocal,
            rightHandTargetWorld = rightHandTargetLocal,
            emotionSpeedMultiplier = behavior.movementSpeedMultiplier,
            squashScale = squash,
            balanceStability = stability,
            effectiveFacingYawDeg = safeBodyYaw
        )
    }

    private fun solveLegIK(
        hipWorld: Vec3,
        pelvisRotation: Euler3D,
        limbPose: LimbRigPose,
        isLeft: Boolean,
        characterState: CharacterState?,
        postureMode: PhysicalPostureMode,
        strideScale: Float,
        isGrounded: Boolean,
        floorDeltaY: Float,
        footTargetLocal: Vec3? = null,
        footReachBlend: Float = 0f
    ): Pair<co.znxdnd.echotalk.companion.rig.TwoBoneIKResult, Euler3D> {
        val side = if (isLeft) -1f else 1f
        val thighLen = 8.2f
        val shinLen = 6.8f

        val isSitting = characterState == CharacterState.SITTING ||
            characterState == CharacterState.SLEEPING ||
            characterState == CharacterState.LYING_DOWN ||
            postureMode == PhysicalPostureMode.SITTING ||
            postureMode == PhysicalPostureMode.LYING_DOWN
        val isClimbingOrHanging = characterState == CharacterState.CLIMBING ||
            characterState == CharacterState.HANGING ||
            characterState == CharacterState.PULLING_UP ||
            characterState == CharacterState.SWINGING ||
            characterState == CharacterState.HOLDING ||
            postureMode == PhysicalPostureMode.CLIMBING ||
            postureMode == PhysicalPostureMode.HANGING
        val swingAngle = KinematicsSanitizer.sanitizeFloat(limbPose.hipDeg, 0f, -85f, 85f) * strideScale
        val lift = (-limbPose.liftY).coerceAtLeast(0f)

        val baseTargetVec: Vec3 = when {
            isSitting -> {
                val swingRad = limbPose.extremityDeg * DEG_TO_RAD * 0.45f
                Vec3(
                    x = hipWorld.x + side * 0.5f,
                    y = (hipWorld.y + 9.8f).coerceAtMost(-1.8f),
                    z = 9.0f + sin(swingRad) * 2.8f
                )
            }
            isClimbingOrHanging -> {
                val climbRad = swingAngle * DEG_TO_RAD
                Vec3(
                    x = hipWorld.x + side * 0.8f,
                    y = (hipWorld.y + 12.2f - lift * 0.7f),
                    z = sin(climbRad) * 5.2f + 3.8f
                )
            }
            else -> {
                // Stance-locked grounded plane: flat at floor height while lift == 0, arcing smoothly while swinging
                val strideRad = swingAngle * DEG_TO_RAD
                val legReach = if (isGrounded && lift < 0.7f) 14.4f else (13.6f - lift * 0.65f).coerceAtLeast(8.5f)
                val forwardZ = sin(strideRad) * legReach * 0.70f
                val floorAnchorY = -2.2f + floorDeltaY
                val desiredY = if (isGrounded) {
                    if (lift < 0.65f) {
                        floorAnchorY.coerceAtLeast(hipWorld.y + 7.5f)
                    } else {
                        (floorAnchorY - lift).coerceIn(hipWorld.y + 7.0f, floorAnchorY)
                    }
                } else {
                    hipWorld.y + cos(strideRad) * legReach - lift * 0.45f
                }
                Vec3(
                    x = hipWorld.x + side * 0.35f + limbPose.extremityDeg * 0.03f,
                    y = desiredY,
                    z = forwardZ
                )
            }
        }

        val clampedFootBlend = footReachBlend.coerceIn(0f, 1f)
        val targetVec = if (footTargetLocal != null && clampedFootBlend > 0.02f) {
            Vec3.lerp(baseTargetVec, footTargetLocal, clampedFootBlend)
        } else {
            baseTargetVec
        }

        val groundedTarget = IKSolver3D.solveFootStanceTarget(
            hipPos = hipWorld,
            desiredFootWorld = targetVec,
            supportFloorLocalY = -2.2f + floorDeltaY,
            isLiftActive = !isGrounded || lift > 0.65f || isSitting || isClimbingOrHanging || clampedFootBlend > 0.25f
        )

        val ik = IKSolver3D.solveTwoBone(
            rootPos = hipWorld,
            targetPos = groundedTarget,
            upperLen = thighLen,
            lowerLen = shinLen,
            poleHint = Vec3(side * 0.16f, -0.05f, 1.0f),
            minBendDeg = 8f,
            maxBendDeg = 136f,
            childBendSign = -1f,
            parentRotation = pelvisRotation
        )

        // Heel-strike & toe-off ankle compensation when walking vs flat planted stance
        val heelToePitch = when {
            isGrounded && lift < 0.65f && !isSitting -> (-limbPose.ankleDeg * 0.22f).coerceIn(-12f, 12f)
            isSitting -> 14f
            else -> limbPose.ankleDeg.coerceIn(-40f, 40f)
        }
        val footEuler = Euler3D(
            pitchDeg = heelToePitch,
            yawDeg = side * 6f,
            rollDeg = 0f
        )
        return ik to footEuler
    }

    private fun solveArmIK(
        shoulderWorld: Vec3,
        clavicleRotation: Euler3D,
        limbPose: LimbRigPose,
        isLeft: Boolean,
        characterState: CharacterState?,
        reachTargetLocal: Vec3?,
        reachBlend: Float
    ): Pair<co.znxdnd.echotalk.companion.rig.TwoBoneIKResult, Euler3D> {
        val side = if (isLeft) -1f else 1f
        val upperLen = 7.2f
        val foreLen = 6.2f

        val isLocomotion = characterState == CharacterState.WALKING ||
            characterState == CharacterState.RUNNING ||
            characterState == CharacterState.TIPTOEING ||
            characterState == CharacterState.APPROACHING ||
            characterState == CharacterState.RETREATING

        val upperRad = limbPose.upperDeg * DEG_TO_RAD
        val lowerRad = limbPose.lowerDeg * DEG_TO_RAD

        val restX: Float
        val restY: Float
        val restZ: Float
        if (isLocomotion) {
            val swingZ = (limbPose.upperDeg - side * -12f) * DEG_TO_RAD
            val elbowForward = abs(limbPose.lowerDeg) * DEG_TO_RAD
            restX = shoulderWorld.x + side * (2.2f - elbowForward * 0.7f)
            restY = shoulderWorld.y + 10.6f - abs(sin(swingZ)) * 3.0f
            restZ = sin(swingZ) * 8.2f + 2.0f
        } else {
            val totalRad = upperRad + lowerRad * 0.62f
            val reachDist = 11.8f
            restX = shoulderWorld.x - sin(totalRad) * reachDist
            restY = shoulderWorld.y + cos(totalRad) * reachDist
            restZ = 2.8f + abs(sin(upperRad)) * 2.0f
        }

        val fkTarget = Vec3(restX, restY, restZ)
        val clampedReach = reachBlend.coerceIn(0f, 1f)
        val finalTarget = if (reachTargetLocal != null && clampedReach > 0.02f) {
            Vec3.lerp(fkTarget, reachTargetLocal, clampedReach)
        } else {
            fkTarget
        }

        // Elbow bends cleanly rearward (-Z) and slightly outward (side * +X)
        val elbowPole = Vec3(side * 0.45f, 0.15f, -0.88f)
        val ik = IKSolver3D.solveTwoBone(
            rootPos = shoulderWorld,
            targetPos = finalTarget,
            upperLen = upperLen,
            lowerLen = foreLen,
            poleHint = elbowPole,
            minBendDeg = 10f,
            maxBendDeg = 140f,
            childBendSign = 1f,
            parentRotation = clavicleRotation
        )

        val wristEuler = Euler3D(
            pitchDeg = KinematicsSanitizer.sanitizeFloat(limbPose.extremityDeg * 0.4f, 0f, -45f, 45f),
            yawDeg = side * 12f,
            rollDeg = KinematicsSanitizer.sanitizeFloat(limbPose.extremityDeg * 0.55f, 0f, -55f, 55f)
        )
        return ik to wristEuler
    }
}
