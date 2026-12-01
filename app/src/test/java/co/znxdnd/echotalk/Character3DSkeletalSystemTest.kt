package co.znxdnd.echotalk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.companion.animation.LayeredAnimationPipeline
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.EmotionBlender
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.renderer.LivingCharacterCanvas
import co.znxdnd.echotalk.companion.rig.CameraView3D
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.Euler3D
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Character3DSkeletalSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
    }

    @Test
    fun `hierarchical 3D skeleton connects joints continuously and clamps illegal angles`() {
        val rig = CharacterRig.createDefaultCompanionRig()
        val extremeRotations = mapOf(
            SkeletonBones3D.PELVIS to Euler3D(pitchDeg = 12f, yawDeg = 20f, rollDeg = 4f),
            SkeletonBones3D.SPINE_LOWER to Euler3D(pitchDeg = 15f, yawDeg = 10f, rollDeg = 2f),
            SkeletonBones3D.SPINE_CHEST to Euler3D(pitchDeg = 10f, yawDeg = 12f, rollDeg = 3f),
            SkeletonBones3D.LEFT_SHIN to Euler3D(pitchDeg = 90f, yawDeg = 0f, rollDeg = 0f), // illegally hyperextended knee
            SkeletonBones3D.LEFT_FOREARM to Euler3D(pitchDeg = -95f, yawDeg = 0f, rollDeg = 0f) // illegally backwards elbow
        )
        val bones = rig.evaluateAllBones3D(Transform3D.IDENTITY, extremeRotations)

        assertEquals(23, bones.size)
        bones.values.forEach { bone ->
            assertTrue("Expected finite start for ${bone.id}", bone.startWorld.x.isFinite() && bone.startWorld.y.isFinite() && bone.startWorld.z.isFinite())
            assertTrue("Expected finite end for ${bone.id}", bone.endWorld.x.isFinite() && bone.endWorld.y.isFinite() && bone.endWorld.z.isFinite())
        }

        // Verify continuous joint parent -> child attachment across limbs
        val thighEnd = bones.getValue(SkeletonBones3D.LEFT_THIGH).endWorld
        val shinStart = bones.getValue(SkeletonBones3D.LEFT_SHIN).startWorld
        assertTrue("Shin must attach continuously at knee", (thighEnd - shinStart).length() < 0.05f)

        val upperArmEnd = bones.getValue(SkeletonBones3D.LEFT_UPPER_ARM).endWorld
        val forearmStart = bones.getValue(SkeletonBones3D.LEFT_FOREARM).startWorld
        assertTrue("Forearm must attach continuously at elbow", (upperArmEnd - forearmStart).length() < 0.05f)

        // Verify joint constraints prevented inverted knee/elbow hyperextension
        val lShinBone = rig.bones3D.getValue(SkeletonBones3D.LEFT_SHIN)
        val clampedShin = lShinBone.constraint.clamp(Euler3D(pitchDeg = 90f))
        assertTrue("Knee cannot hyperextend forward past 12 deg", clampedShin.pitchDeg <= 12f)

        val lForearmBone = rig.bones3D.getValue(SkeletonBones3D.LEFT_FOREARM)
        val clampedElbow = lForearmBone.constraint.clamp(Euler3D(pitchDeg = -95f))
        assertTrue("Elbow cannot hyperextend backward past -10 deg", clampedElbow.pitchDeg >= -10f)
    }

    @Test
    fun `multi angle views project front, three quarter, side, and rear depth accurately`() {
        val rig = CharacterRig.createDefaultCompanionRig()
        val basePose = CharacterRigPose()

        val front = LayeredAnimationPipeline.solvePose3D(rig = rig, pose = basePose, bodyYawDeg = 0f)
        val threeQuarter = LayeredAnimationPipeline.solvePose3D(rig = rig, pose = basePose, bodyYawDeg = 38f)
        val sideRight = LayeredAnimationPipeline.solvePose3D(rig = rig, pose = basePose, bodyYawDeg = 90f)
        val rear = LayeredAnimationPipeline.solvePose3D(rig = rig, pose = basePose, bodyYawDeg = 180f)

        val camFront = CameraView3D.FRONT

        // Front faces +Z
        val frontHeadFwd = camFront.rotateIntoView(front.evaluatedBones.getValue(SkeletonBones3D.HEAD).transform.forwardVector())
        assertTrue("Front view face must point toward camera (+Z)", frontHeadFwd.z > 0.85f)

        // Three-quarter shifts face normal along +X while remaining visible
        val q3HeadFwd = camFront.rotateIntoView(threeQuarter.evaluatedBones.getValue(SkeletonBones3D.HEAD).transform.forwardVector())
        assertTrue("Three-quarter face has +X depth component and +Z visibility", q3HeadFwd.x > 0.45f && q3HeadFwd.z > 0.55f)

        // Side 90° places right arm closest to +X and separates left/right shoulder depth
        val sideLArm = sideRight.evaluatedBones.getValue(SkeletonBones3D.LEFT_UPPER_ARM).startWorld
        val sideRArm = sideRight.evaluatedBones.getValue(SkeletonBones3D.RIGHT_UPPER_ARM).startWorld
        assertTrue("In 90-deg turn, left & right shoulders separate cleanly in depth", abs(sideLArm.z - sideRArm.z) > 10f)

        // Rear 180° flips face away (-Z) so face mask culls while back curls remain visible
        val rearHeadFwd = camFront.rotateIntoView(rear.evaluatedBones.getValue(SkeletonBones3D.HEAD).transform.forwardVector())
        assertTrue("Rear view hides face front hemisphere (z < -0.7)", rearHeadFwd.z < -0.7f)
    }

    @Test
    fun `analytical 2 bone IK reaches arm targets and locks grounded feet cleanly`() {
        val shoulder = Vec3(12f, -40f, 0f)
        val target = Vec3(18f, -31f, 9f)
        val ik = IKSolver3D.solveTwoBone(
            rootPos = shoulder,
            targetPos = target,
            upperLen = 9.8f,
            lowerLen = 8.4f,
            poleHint = Vec3(0.4f, 0.2f, -0.9f)
        )
        assertTrue(ik.reachedTarget)
        assertTrue("IK effector should hit target cleanly", (ik.endEffectorPos - target).length() < 0.75f)

        val rig = CharacterRig.createDefaultCompanionRig()
        val reachTarget = Vec3(14f, -33f, 10f)
        val solvedGrab = LayeredAnimationPipeline.solvePose3D(
            rig = rig,
            pose = CharacterRigPose(),
            characterState = CharacterState.INTERACTING,
            isGrounded = true,
            rightHandTargetLocal = reachTarget,
            handReachBlend = 1f,
            isGrabbing = true
        )
        val rHandStart = solvedGrab.evaluatedBones.getValue(SkeletonBones3D.RIGHT_HAND).startWorld
        assertTrue("Right wrist should steer close to local reach target, dist=${(rHandStart - reachTarget).length()}", (rHandStart - reachTarget).length() < 4.5f)
        assertTrue("Grabbing must close fingers", solvedGrab.rightHandPose.grabAmount >= 0.8f)
        assertTrue("Feet must remain grounded", solvedGrab.leftFootGrounded && solvedGrab.rightFootGrounded)
    }

    @Test
    fun `all 9 emotion personalities modulate posture, cadence, speed, and CoM stability`() {
        val rig = CharacterRig.createDefaultCompanionRig()
        val nineEmotions = listOf(
            EmotionCategory.CURIOSITY,
            EmotionCategory.EXCITEMENT,
            EmotionCategory.SHYNESS,
            EmotionCategory.CALMNESS,
            EmotionCategory.CONFUSION,
            EmotionCategory.SURPRISE,
            EmotionCategory.PLAYFULNESS,
            EmotionCategory.SLEEPINESS,
            EmotionCategory.FOCUSED
        )

        val solvedByEmotion = nineEmotions.associateWith { cat ->
            val emoProfile = EmotionBlender.profileFor(cat, intensity = 0.9f)
            val motionFrame = MotionLibrary.evaluate(
                state = CharacterState.WALKING,
                stateElapsedSec = 0.5f,
                totalClockSec = 1.2f,
                variant = 0,
                lookTarget = LookTarget.CENTER,
                config = CompanionConfig(),
                strideDistancePx = 18f,
                personalityBehavior = emoProfile.personalityBehavior
            )
            val rigPose = CharacterRigPose(
                torsoLeanDeg = motionFrame.torsoLeanDeg + emoProfile.bodyLeanDeg,
                headTiltDeg = motionFrame.headTiltDeg + emoProfile.headTiltDeg,
                leftArm = motionFrame.leftArm,
                rightArm = motionFrame.rightArm,
                leftLeg = motionFrame.leftLeg,
                rightLeg = motionFrame.rightLeg,
                expression = emoProfile.facialConfig
            )
            emoProfile to LayeredAnimationPipeline.solvePose3D(
                rig = rig,
                pose = rigPose,
                characterState = CharacterState.WALKING,
                emotionProfile = emoProfile,
                isGrounded = true
            )
        }

        val exc = solvedByEmotion.getValue(EmotionCategory.EXCITEMENT)
        val slp = solvedByEmotion.getValue(EmotionCategory.SLEEPINESS)
        assertTrue(
            "Excitement must move faster and with brisker cadence than sleepiness",
            exc.first.personalityBehavior.movementSpeedMultiplier > slp.first.personalityBehavior.movementSpeedMultiplier &&
                exc.first.personalityBehavior.cadenceMultiplier > slp.first.personalityBehavior.cadenceMultiplier
        )

        val foc = solvedByEmotion.getValue(EmotionCategory.FOCUSED)
        assertTrue(
            "Sleepiness slouch exceeds focused upright chest pitch",
            slp.first.personalityBehavior.spineSlouchDeg > foc.first.personalityBehavior.spineSlouchDeg
        )

        solvedByEmotion.forEach { (cat, pair) ->
            val solved = pair.second
            assertTrue("CoM X finite for $cat", solved.centerOfMass.x.isFinite())
            assertTrue("CoM Y finite for $cat", solved.centerOfMass.y.isFinite())
            assertTrue("Stability in valid range for $cat", solved.balanceStability in 0.15f..1f)
        }
    }

    @Test
    fun `CharacterController and LivingCompanionController drive 3D poses smoothly without NaNs`() {
        SurfaceRegistry.instance.clear()
        SurfaceRegistry.instance.registerSurface(
            SurfaceData(
                id = "floor_surface",
                bounds = Rect(0f, 600f, 420f, 660f),
                material = SurfaceMaterial()
            )
        )

        // 1. Engine coordinator CharacterController check across camera angles
        val engineController = CharacterController()
        engineController.onViewportResized(420f, 860f, SurfaceRegistry.instance)
        engineController.setPosition(200f, 600f)
        engineController.setCameraViewAngle(yawDeg = -38f, pitchDeg = -6f)
        engineController.setMovementInput(moveX = 0.85f)
        repeat(20) {
            engineController.stepFrame(0.016f, SurfaceRegistry.instance)
        }
        assertEquals(23, engineController.currentPose3D.evaluatedBones.size)
        assertEquals(-38f, engineController.currentPose3D.cameraYawDeg, 0.01f)
        assertTrue(engineController.currentPose3D.centerOfMass.y.isFinite())

        // 2. Live Compose CompanionController + Canvas integration check
        val liveController = LivingCompanionController.createForTesting()
        liveController.updateViewportMetrics(420f, 860f, 124f)
        liveController.updateNormalizedAnchor(
            normX = 0.42f,
            normY = (600f - 124f * 0.37f) / 860f
        )
        liveController.requestState(CharacterState.WALKING, force = true)
        repeat(15) {
            liveController.stepFrame(dtSec = 0.02f, isMotionReduced = false, isLiteQuality = false)
        }
        val solved3D = liveController.poseState.value.pose3D
        assertNotNull("LivingCompanionController must attach solved 3D pose each frame", solved3D)
        assertEquals(23, solved3D!!.evaluatedBones.size)
        assertTrue("Walking turns 3D body yaw away from flat 0 deg (got ${solved3D.bodyYawDeg})", abs(solved3D.bodyYawDeg) > 5f)

        composeRule.setContent {
            Box(modifier = Modifier.size(160.dp)) {
                LivingCharacterCanvas(controller = liveController, isPaused = true)
            }
        }
        composeRule.waitForIdle()
    }
}
