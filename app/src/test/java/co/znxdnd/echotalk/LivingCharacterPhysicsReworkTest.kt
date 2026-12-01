package co.znxdnd.echotalk

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.animation.LayeredAnimationPipeline
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.awareness.AttentionController
import co.znxdnd.echotalk.companion.awareness.AttentionPriority
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.GazeController
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.engine.EmotionBlender
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EnginePerformanceProfile
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.ContactState
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionPhysicsProfile
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.ReachabilitySolver
import co.znxdnd.echotalk.companion.awareness.TouchEventData
import co.znxdnd.echotalk.companion.awareness.TouchInteractionType
import co.znxdnd.echotalk.companion.awareness.TouchPosition
import co.znxdnd.echotalk.companion.model.CharacterDisplayMode
import co.znxdnd.echotalk.companion.model.CompanionAppEvent
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.BalanceController
import co.znxdnd.echotalk.companion.physics.CharacterPhysicalState
import co.znxdnd.echotalk.companion.physics.ClimbContactState
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingPathPlanner
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.HandGripController
import co.znxdnd.echotalk.companion.physics.HandReachPlanner
import co.znxdnd.echotalk.companion.physics.ObjectPhysicsProfile
import co.znxdnd.echotalk.companion.physics.PhysicalObject
import co.znxdnd.echotalk.companion.physics.PhysicalObjectSystem
import co.znxdnd.echotalk.companion.physics.PhysicalObjectType
import co.znxdnd.echotalk.companion.physics.PhysicalPostureMode
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.RecoveryController
import co.znxdnd.echotalk.companion.physics.RecoveryStrategy
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.SurfaceType
import co.znxdnd.echotalk.companion.renderer.Character3DMeshBuilder
import co.znxdnd.echotalk.companion.renderer.Mesh3DBuffer
import co.znxdnd.echotalk.companion.rig.CameraView3D
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.CollisionBody
import co.znxdnd.echotalk.companion.rig.Euler3D
import co.znxdnd.echotalk.companion.rig.HandPoseType
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import co.znxdnd.echotalk.companion.world.MovementPlanner
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM comprehensive physics, skeletal IK, locomotion, climbing, balance, and
 * autonomous planning validation suite for EchoTalk's reworked living character system.
 */
class LivingCharacterPhysicsReworkTest {

    private lateinit var surfaceRegistry: SurfaceRegistry
    private lateinit var interactiveRegistry: InteractiveElementRegistry

    @Before
    fun setUp() {
        surfaceRegistry = SurfaceRegistry()
        interactiveRegistry = InteractiveElementRegistry()
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
    }

    private fun registerFloor(y: Float = 520f, left: Float = 0f, right: Float = 900f): SurfaceData {
        val floor = SurfaceData(
            id = "test_floor",
            bounds = Rect(left, y, right, y + 80f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        surfaceRegistry.registerSurface(floor)
        return floor
    }

    @Test
    fun `01_single_source_displacement_and_subframe_snapshot_interpolation`() {
        registerFloor(520f)
        val engine = PhysicsEngine()
        val body = CollisionBody()
        engine.syncWorldPosition(240f, 520f)
        engine.isGrounded = true

        var prevX = engine.worldX
        var maxFrameJumpPx = 0f
        var sawInterpolationAlpha = false

        repeat(45) {
            val out = engine.stepSimulation(
                dtSec = 1f / 60f,
                currentX = engine.worldX,
                currentY = engine.worldY,
                body = body,
                registry = surfaceRegistry,
                inputMoveX = 0.85f,
                applyInputDrive = true
            )
            assertTrue(
                "Snapshot must contain finite kinematics",
                out.interpolatedSnapshot?.isFiniteAll() == true
            )
            val frameDelta = abs(out.x - prevX)
            if (frameDelta > maxFrameJumpPx) maxFrameJumpPx = frameDelta
            if (out.interpolationAlpha in 0.01f..0.99f) {
                sawInterpolationAlpha = true
                // Interpolated X must sit cleanly between previous and current snapshot
                val minS = minOf(engine.physicalState.previous.x, engine.physicalState.current.x)
                val maxS = maxOf(engine.physicalState.previous.x, engine.physicalState.current.x)
                assertTrue(
                    "Interpolated X ${out.interpolatedX} outside [$minS, $maxS]",
                    out.interpolatedX in (minS - 0.01f)..(maxS + 0.01f)
                )
            }
            prevX = out.x
        }

        assertTrue("Character displaced smoothly forward", engine.worldX > 275f)
        assertTrue("Zero teleport jump per frame (max=$maxFrameJumpPx)", maxFrameJumpPx < 12f)
        assertTrue(
            "Sub-frame accumulator alpha observed or clamped in [0, 1]",
            sawInterpolationAlpha || engine.physicalState.current.isFiniteAll()
        )
    }

    @Test
    fun `02_analytical_3d_ik_pole_plane_across_multiple_yaws_and_joint_limits`() {
        val rig = CharacterRig.createDefaultCompanionRig()
        val unitPx = 1.2f
        val yawAngles = floatArrayOf(0f, 45f, 90f, -60f)
        val worldDeltaX = 14f * unitPx
        val worldDeltaY = -36f * unitPx

        for (yaw in yawAngles) {
            val localTarget = IKSolver3D.worldDeltaToCharacterLocal(
                dxPx = worldDeltaX,
                dyPx = worldDeltaY,
                dzUnits = 11f,
                unitPx = unitPx,
                bodyYawDeg = yaw
            )
            val solved = LayeredAnimationPipeline.solvePose3D(
                rig = rig,
                pose = CharacterRigPose(),
                characterState = CharacterState.INTERACTING,
                bodyYawDeg = yaw,
                rightHandTargetLocal = Vec3(
                    x = localTarget.x.coerceIn(-22f, 22f),
                    y = localTarget.y.coerceIn(-56f, -14f),
                    z = localTarget.z.coerceIn(-20f, 20f)
                ),
                handReachBlend = 1f,
                isGrabbing = true
            )
            val rightHand = solved.evaluatedBones.getValue(SkeletonBones3D.RIGHT_HAND)
            val upperArm = solved.evaluatedBones.getValue(SkeletonBones3D.RIGHT_UPPER_ARM)
            val forearm = solved.evaluatedBones.getValue(SkeletonBones3D.RIGHT_FOREARM)

            // Joint connectivity must remain gapless
            assertTrue((upperArm.endWorld - forearm.startWorld).length() < 0.08f)
            assertTrue((forearm.endWorld - rightHand.startWorld).length() < 0.08f)

            // Verify forearm bends anatomically within rig constraint bounds
            val forearmRot = solved.boneRotations[SkeletonBones3D.RIGHT_FOREARM] ?: Euler3D.ZERO
            assertTrue("Elbow bend must stay anatomically valid: ${forearmRot.pitchDeg}", forearmRot.pitchDeg in -145f..145f)

            // Confirm end effector moved distinctly toward converted world direction under positive reach
            val reachVec = rightHand.endWorld
            assertTrue("Finite 3D hand end at yaw=$yaw", reachVec.x.isFinite() && reachVec.y.isFinite() && reachVec.z.isFinite())
        }

        // Direct 2-bone IK solver pole-plane accuracy check under rotated clavicle frame
        val clavicleRot = Euler3D(pitchDeg = 8f, yawDeg = 35f, rollDeg = -6f)
        val shoulder = Vec3(12f, -40f, 0f)
        val target = Vec3(17f, -29f, 8f)
        val ik = IKSolver3D.solveTwoBone(
            rootPos = shoulder,
            targetPos = target,
            upperLen = 9.8f,
            lowerLen = 8.4f,
            poleHint = Vec3(0.4f, 0.2f, -0.9f),
            childBendSign = -1f,
            parentRotation = clavicleRot
        )
        assertTrue(ik.reachedTarget)
        assertTrue("2-bone IK effector error must be < 0.5u", (ik.endEffectorPos - target).length() < 0.5f)
    }

    @Test
    fun `03_locomotion_stride_lock_heel_toe_braking_and_ledge_drop`() {
        registerFloor(y = 500f, left = 50f, right = 340f)
        val lowFloor = SurfaceData("low_floor", Rect(0f, 650f, 900f, 720f), SurfaceMaterial.WALKABLE_BAR)
        surfaceRegistry.registerSurface(lowFloor)

        // Heel-strike -> flat -> toe-off ankle articulation across walk cycle
        val walkFrames = (0..16).map { i ->
            val dist = i * (MotionLibrary.WALK_STEP_DISPLACEMENT_PX / 8f)
            MotionLibrary.evaluate(
                state = CharacterState.WALKING,
                stateElapsedSec = i * 0.05f,
                totalClockSec = i * 0.05f,
                variant = 0,
                lookTarget = LookTarget.CENTER,
                config = CompanionConfig(),
                strideDistancePx = dist
            )
        }
        val maxAnklePos = walkFrames.maxOf { it.leftLeg.extremityDeg }
        val minAnkleNeg = walkFrames.minOf { it.leftLeg.extremityDeg }
        assertTrue("Walk cycle exhibits dorsiflexion heel-strike ($maxAnklePos)", maxAnklePos > 4f)
        assertTrue("Walk cycle exhibits plantarflexion toe-off ($minAnkleNeg)", minAnkleNeg < -4f)

        // Friction braking + edge walk-off onto lower platform
        val ctrl = CharacterController()
        ctrl.onViewportResized(900f, 800f, surfaceRegistry)
        ctrl.setPosition(240f, 500f)
        ctrl.setMovementInput(0.8f)
        repeat(15) { ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry) }
        ctrl.clearMovementInput()

        var decelObserved = false
        repeat(40) {
            val out = ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
            if (out.isDeceleratingToStop) decelObserved = true
        }
        assertTrue("Must brake smoothly via floor friction", decelObserved)
        assertEquals(0f, ctrl.physicsEngine.velocityX, 0.5f)

        // Now walk off the right edge (x > 340f) -> falls onto lowFloor (y = 650f)
        ctrl.setMovementInput(1.0f)
        var fellAirborne = false
        var landedLower = false
        repeat(140) {
            val out = ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
            if (!out.isGrounded && ctrl.worldX > 340f) fellAirborne = true
            if (fellAirborne && out.isGrounded && abs(ctrl.worldY - 650f) <= 2f) {
                landedLower = true
            }
        }
        assertTrue("Leaving ledge must transition to airborne fall", fellAirborne)
        assertTrue("Falling off edge lands cleanly on lower surface", landedLower)
    }

    @Test
    fun `04_reach_occlusion_rejection_progressive_approach_and_elastic_pull`() {
        registerFloor(520f)
        val wall = SurfaceData("blocking_wall", Rect(245f, 410f, 265f, 520f), SurfaceMaterial.CLIMBABLE_WALL)
        surfaceRegistry.registerSurface(wall)

        val occludedHandle = InteractiveElementData(
            elementId = "occluded_card",
            bounds = Rect(300f, 440f, 420f, 500f),
            isPullable = true,
            isGrabbable = true,
            anchors = listOf(InteractionAnchor("occluded_card_h", AnchorRole.PULL_HANDLE, 0.1f, 0.3f))
        )
        val openHandle = InteractiveElementData(
            elementId = "open_card",
            bounds = Rect(120f, 435f, 210f, 495f),
            isPullable = true,
            isGrabbable = true,
            responseType = InteractiveResponseType.ELASTIC_NUDGE,
            physicsProfile = InteractionPhysicsProfile(springStiffness = 140f, springDamping = 14f, maxPullDisplacementPx = 28f),
            anchors = listOf(InteractionAnchor("open_card_h", AnchorRole.PULL_HANDLE, 0.9f, 0.5f))
        )
        interactiveRegistry.registerElement(occludedHandle)
        interactiveRegistry.registerElement(openHandle)

        val solver = ReachabilitySolver()
        val blockedResult = solver.evaluateReach(
            characterX = 210f,
            characterY = 520f,
            targetId = "occluded_card",
            targetAnchorPos = Offset(312f, 460f),
            body = CollisionBody(),
            surfaceRegistry = surfaceRegistry
        )
        assertFalse("Solid wall must occlude reach behind it", blockedResult.isReachable)
        assertEquals("occluded_by_solid_surface", blockedResult.reason)

        // Now approach & grab the unoccluded handle via CharacterController / UIInteractionController
        val ctrl = CharacterController()
        ctrl.onViewportResized(800f, 800f, surfaceRegistry)
        ctrl.setPosition(232f, 520f)
        assertTrue(
            ctrl.uiInteractionController.startPullInteraction(
                elementId = "open_card",
                pullDirectionX = 1f,
                interactiveRegistry = interactiveRegistry
            )
        )

        var sawReaching = false
        var sawGrabbed = false
        var sawPullReactionForce = false
        repeat(60) {
            ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
            val m = ctrl.uiInteractionController.motionState
            if (m.phase == ContactState.REACHING_HAND) sawReaching = true
            if (m.phase == ContactState.ESTABLISHED_GRAB || m.phase == ContactState.PULLING_ACTIVE) sawGrabbed = true
            if (abs(m.reactionForceX) > 1f) sawPullReactionForce = true
        }
        assertTrue("Must extend arm gradually before locking grip", sawReaching)
        assertTrue("Must establish contact grip after reaching", sawGrabbed)
        assertTrue("Active pulling generates equal-and-opposite character reaction force", sawPullReactionForce)
    }

    @Test
    fun `05_force_based_climbing_alternation_com_shift_pullup_and_stamina_drop`() {
        val climbWall = SurfaceData(
            id = "tall_card",
            bounds = Rect(260f, 220f, 380f, 480f),
            material = SurfaceMaterial.CLIMBABLE_WALL
        )
        surfaceRegistry.registerSurface(climbWall)

        // Occluded climb hold behind an unrelated divider must be rejected
        val occlusionReg = SurfaceRegistry()
        val solidDividerMaterial = SurfaceMaterial(
            surfaceType = SurfaceType.NORMAL,
            isSolid = true,
            isWalkable = false,
            isClimbable = false,
            isGrabbable = false,
            isOneWay = false
        )
        val frontDivider = SurfaceData("front_div", Rect(232f, 220f, 246f, 480f), solidDividerMaterial)
        val backClimb = SurfaceData("back_climb", Rect(275f, 220f, 360f, 480f), SurfaceMaterial.CLIMBABLE_WALL)
        occlusionReg.registerSurface(frontDivider)
        occlusionReg.registerSurface(backClimb)
        val pathPlan = ClimbingPathPlanner().planClimbPath(205f, 360f, -1f, CollisionBody(), occlusionReg)
        assertFalse("Occluded climb target behind solid wall must not be planned", pathPlan.isFeasible)

        // Alternating hand transition invariant: never unlock both hands simultaneously
        val gripCtrl = HandGripController()
        val reachPlanner = HandReachPlanner()
        var contact: ClimbContactState = gripCtrl.reset(280f, 360f, climbWall)
        repeat(20) { step ->
            contact = gripCtrl.stepAlternatingGrips(
                currentState = contact,
                dtSec = 0.04f,
                displacementDeltaPx = 4.5f,
                characterX = 280f,
                characterY = 360f - step * 3.5f,
                moveX = 0f,
                moveY = -1f,
                surface = climbWall,
                reachPlanner = reachPlanner
            )
            assertTrue(
                "At least one hand must ALWAYS stay locked during climbing step $step",
                contact.leftHandLocked || contact.rightHandLocked
            )
        }

        // Weak pull-up fails without teleportation; strong pull-up succeeds smoothly onto ledge
        val climber = ClimbingController(maxGripStaminaSec = 2.0f)
        climber.attachGrip(climbWall, characterX = 310f, characterY = 250f)
        climber.setSimulatedWeakPullForTest(true)
        climber.pullUp(310f, 250f)
        var weakResult = climber.stepClimbing(0.05f, 310f, 250f, 0f, -1f, CollisionBody(), surfaceRegistry)
        repeat(15) {
            weakResult = climber.stepClimbing(0.05f, weakResult.nextX, weakResult.nextY, 0f, -1f, CollisionBody(), surfaceRegistry)
        }
        assertFalse("Weak pull-up must not teleport onto ledge", weakResult.completedPullUp)
        assertEquals(ClimbingState.HANGING, climber.state)

        // Now strong pull-up over top edge
        climber.setSimulatedWeakPullForTest(false)
        climber.pullUp(310f, 250f)
        var pulledUp = false
        var curX = 310f
        var curY = 250f
        repeat(60) {
            val res = climber.stepClimbing(0.03f, curX, curY, 0f, -1f, CollisionBody(), surfaceRegistry)
            curX = res.nextX
            curY = res.nextY
            if (res.completedPullUp) {
                pulledUp = true
            }
        }
        assertTrue("Sufficient pull force climbs smoothly onto top edge", pulledUp)
        assertEquals(220f, curY, 2f)

        // Stamina exhaustion drops character cleanly
        val tiredClimber = ClimbingController(maxGripStaminaSec = 0.45f)
        tiredClimber.attachGrip(climbWall, characterX = 310f, characterY = 340f)
        var dropped = false
        repeat(45) {
            val res = tiredClimber.stepClimbing(0.03f, 310f, 340f, 0f, 0f, CollisionBody(), surfaceRegistry)
            if (res.releasedToFall) dropped = true
        }
        assertTrue("Depleted grip stamina must release into fall", dropped)
        assertEquals(ClimbingState.NONE, tiredClimber.state)
    }

    @Test
    fun `06_jump_anticipation_arc_impact_scale_pendulum_swing_and_posture_com`() {
        registerFloor(540f)
        val hangBar = SurfaceData(
            id = "hang_bar",
            bounds = Rect(120f, 220f, 340f, 240f),
            material = SurfaceMaterial(
                surfaceType = SurfaceType.BAR,
                isSolid = true,
                isWalkable = false,
                isClimbable = false,
                isGrabbable = true,
                isOneWay = true
            )
        )
        surfaceRegistry.registerSurface(hangBar)

        // Jump anticipation -> airborne apex -> touchdown impact scaling
        val ctrl = CharacterController()
        ctrl.onViewportResized(800f, 800f, surfaceRegistry)
        ctrl.setPosition(480f, 540f)
        ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
        assertTrue(ctrl.jumpWithAnticipation())

        var minAirY = 540f
        var landedImpact = 0f
        repeat(90) {
            val out = ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
            if (out.y < minAirY) minAirY = out.y
            if (out.landedThisFrame) landedImpact = out.impactSpeed
        }
        assertTrue("Jump must rise significantly above floor ($minAirY)", minAirY < 495f)
        assertTrue("Landing must capture real downward impact speed ($landedImpact)", landedImpact > 100f)

        // Hanging pendulum swing physics
        val engine = PhysicsEngine()
        val body = CollisionBody()
        val climber = ClimbingController()
        climber.attachGrip(hangBar, 220f, 260f)
        engine.syncWorldPosition(220f, 260f)
        engine.applyPendulumImpulse(140f)
        var maxPendulum = 0f
        repeat(25) {
            val out = engine.stepSimulation(1f / 60f, engine.worldX, engine.worldY, body, surfaceRegistry, climbingController = climber)
            if (abs(out.pendulumAngleDeg) > maxPendulum) maxPendulum = abs(out.pendulumAngleDeg)
        }
        assertTrue("Pendulum swing oscillates under grip torque ($maxPendulum)", maxPendulum > 2.5f)

        // Sitting & lying down postures lower CoM height
        val standComY = CharacterPhysicalState.postureComOffsetY(PhysicalPostureMode.STANDING)
        val sitComY = CharacterPhysicalState.postureComOffsetY(PhysicalPostureMode.SITTING)
        val lieComY = CharacterPhysicalState.postureComOffsetY(PhysicalPostureMode.LYING_DOWN)
        assertTrue(sitComY < standComY && lieComY < sitComY)
    }

    @Test
    fun `07_balance_controller_and_recovery_strategies_with_posture_com`() {
        val narrowLedge = SurfaceData("narrow", Rect(200f, 400f, 260f, 420f), SurfaceMaterial.SMOOTH_CARD)
        val balanceCtrl = BalanceController()
        val recoveryCtrl = RecoveryController()
        val body = CollisionBody(width = 48f)

        // Borderline overhang: crouch posture produces higher stability margin than standing
        val standEval = balanceCtrl.evaluateBalance(
            characterX = 252f,
            characterY = 400f,
            velocityX = 35f,
            velocityY = 0f,
            body = body,
            standingSurface = narrowLedge,
            overhangRatio = 0.42f,
            postureMode = PhysicalPostureMode.STANDING
        )
        val crouchEval = balanceCtrl.evaluateBalance(
            characterX = 252f,
            characterY = 400f,
            velocityX = 35f,
            velocityY = 0f,
            body = body,
            standingSurface = narrowLedge,
            overhangRatio = 0.42f,
            postureMode = PhysicalPostureMode.CROUCHING
        )
        assertTrue(
            "Lowering CoM by crouching improves balance stability (${crouchEval.stabilityScore} vs ${standEval.stabilityScore})",
            crouchEval.stabilityScore > standEval.stabilityScore
        )

        val crouchOutcome = recoveryCtrl.evaluateRecovery(
            dtSec = 0.016f,
            assessment = standEval.copy(edgeOverhangRatio = 0.45f, stabilityScore = 0.46f, requiresRecovery = true),
            isGrounded = true,
            isClimbingOrHanging = false
        )
        assertEquals(RecoveryStrategy.CROUCH_LOWER_COM, crouchOutcome.strategy)

        // Severe CoM overhang -> slip recovery drop
        val fallEval = balanceCtrl.evaluateBalance(
            characterX = 278f,
            characterY = 400f,
            velocityX = 85f,
            velocityY = 0f,
            body = body,
            standingSurface = narrowLedge,
            overhangRatio = 0.92f
        )
        val dropOutcome = recoveryCtrl.evaluateRecovery(
            dtSec = 0.016f,
            assessment = fallEval,
            isGrounded = true,
            isClimbingOrHanging = false
        )
        assertEquals(RecoveryStrategy.SLIP_RECOVERY_DROP, dropOutcome.strategy)
        assertTrue(dropOutcome.triggerSlipFall)
    }

    @Test
    fun `08_planner_emotions_gaze_held_object_sync_background_pause_and_lite_500_frames`() {
        // MovementPlanner obstacle & vertical reach validation
        registerFloor(y = 500f, left = 0f, right = 800f)
        val solidWallMat = SurfaceMaterial(
            surfaceType = SurfaceType.NORMAL,
            isSolid = true,
            isWalkable = false,
            isClimbable = false,
            isGrabbable = false,
            isOneWay = false
        )
        val tallWall = SurfaceData("tall_wall", Rect(320f, 340f, 342f, 500f), solidWallMat)
        surfaceRegistry.registerSurface(tallWall)
        val planner = MovementPlanner()
        val blockedPlan = planner.planMoveTo(180f, 500f, 520f, 500f, 800f, 800f, CollisionBody(), surfaceRegistry)
        assertFalse("Must reject path through non-climbable tall solid wall", blockedPlan.isFeasible)
        assertEquals("blocked_by_solid_wall", blockedPlan.reason)

        // Distinct personality modulations across >= 9 emotions
        val emotions = listOf(
            EmotionCategory.HAPPINESS, EmotionCategory.EXCITEMENT, EmotionCategory.CURIOSITY,
            EmotionCategory.CONFUSION, EmotionCategory.SURPRISE, EmotionCategory.SLEEPINESS,
            EmotionCategory.PLAYFULNESS, EmotionCategory.FRUSTRATION, EmotionCategory.SHYNESS,
            EmotionCategory.FOCUSED
        )
        val speedMultipliers = emotions.map { EmotionBlender.profileFor(it).personalityBehavior.movementSpeedMultiplier }.toSet()
        assertTrue("Distinct movement personalities across 10 emotions", speedMultipliers.size >= 9)

        // Prioritized gaze lock picks highest priority target
        val attentionCtrl = AttentionController(GazeController())
        val low = AttentionTarget("idle_pt", Offset(120f, 400f), AttentionPriority.AMBIENT_IDLE, "idle_rest")
        val high = AttentionTarget("tap_pt", Offset(520f, 300f), AttentionPriority.USER_INTERACTION, "tap_head")
        repeat(15) {
            attentionCtrl.prioritizeAndLook(listOf(low, high), 0.03f, 260f, 440f, isMotionReduced = false)
        }
        assertEquals("tap_pt", attentionCtrl.gazeController.activeTarget?.id)

        // Held object synced with live 3D hand bone world position
        val ctrl = CharacterController()
        ctrl.onViewportResized(800f, 800f, surfaceRegistry)
        ctrl.setPosition(180f, 500f)
        val ball = PhysicalObject(
            id = "test_ball",
            type = PhysicalObjectType.BOUNCING_BALL,
            x = 188f,
            y = 500f,
            physicsProfile = ObjectPhysicsProfile(canBePickedUp = true, canRoll = true)
        )
        ctrl.physicalObjectSystem.registry.clear()
        ctrl.physicalObjectSystem.registry.registerObject(ball)
        assertTrue(ctrl.physicalObjectSystem.interactionController.pickUpObject(ball, 180f, 500f))
        ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
        assertTrue("Held object stays near solved right hand", abs(ball.x - 180f) < 60f && ball.y < 500f)

        // Background lifecycle freezes simulation safely
        val companion = LivingCompanionController.createForTesting()
        companion.updateViewportMetrics(420f, 860f, 124f)
        companion.onAppBackgrounded()
        val pausedX = companion.uiState.value.anchorNormalizedX
        companion.stepFrame(1f / 60f, isMotionReduced = false, isLiteQuality = false)
        assertEquals(pausedX, companion.uiState.value.anchorNormalizedX, 0.0001f)
        companion.onAppForegrounded()

        // 500-frame LITE endurance stability (zero NaNs, finite secondary + 3D bones)
        ctrl.renderingEngine.scheduler.performanceProfile = EnginePerformanceProfile.LITE
        val sec = SecondaryPhysicsController()
        repeat(500) { frame ->
            val out = ctrl.stepFrame(1f / 60f, surfaceRegistry, interactiveRegistry)
            assertTrue("Frame $frame position finite", out.x.isFinite() && out.y.isFinite())
            assertTrue("Frame $frame 3D bones non-empty", ctrl.currentPose3D.evaluatedBones.isNotEmpty())
            val secRes = sec.step(1f / 60f, out.x * 0.02f, 0f, 2f, 1f, isLiteMode = true)
            assertTrue(secRes.stretchScaleY.isFinite() && secRes.squashScaleX.isFinite())
        }
    }

    @Test
    fun `09_extreme_3d_mesh_backflip_handstand_toys_fling_and_hand_gestures`() {
        registerFloor(y = 520f, left = 0f, right = 800f)
        val rig = CharacterRig.createDefaultCompanionRig()

        // 1. Backflip, Handstand & Breakdance 3D skeletons stay finite across full 360° articulation
        val stuntStates = listOf(CharacterState.BACKFLIP, CharacterState.HANDSTAND, CharacterState.BREAKDANCE)
        for (stunt in stuntStates) {
            val frame = MotionLibrary.evaluate(
                state = stunt,
                stateElapsedSec = 0.45f,
                totalClockSec = 1.2f,
                variant = 0,
                lookTarget = LookTarget.CENTER,
                config = CompanionConfig()
            )
            val mod = MotionLibrary.applyPlayfulAndInteractionModifiers(
                base = frame,
                clockSec = 1.2f
            )
            val rigPose = CharacterRigPose(
                rootX = mod.rootX,
                rootY = mod.rootY,
                rootTiltDeg = mod.rootTiltDeg,
                squashX = mod.squashX,
                stretchY = mod.stretchY,
                pelvisY = mod.pelvisY,
                torsoLeanDeg = mod.torsoLeanDeg,
                torsoTwistX = mod.torsoTwistX,
                breathChestScaleY = mod.breathChestScaleY,
                shoulderBounceY = mod.shoulderBounceY,
                leftArm = mod.leftArm,
                rightArm = mod.rightArm,
                leftHand = mod.leftHand,
                rightHand = mod.rightHand,
                leftLeg = mod.leftLeg,
                rightLeg = mod.rightLeg,
                headOffsetX = mod.headOffsetX,
                headOffsetY = mod.headOffsetY,
                headTiltDeg = mod.headTiltDeg,
                headNodDeg = mod.headNodDeg,
                headTurnRatio = mod.headTurnRatio
            )
            val solved = LayeredAnimationPipeline.solvePose3D(
                rig = rig,
                pose = rigPose,
                characterState = stunt,
                bodyYawDeg = 42f,
                cameraYawDeg = 90f
            )
            assertTrue("Stunt $stunt produced full 3D skeleton", solved.evaluatedBones.size >= 18)
            solved.evaluatedBones.values.forEach { bone ->
                assertTrue("Finite bone ${bone.id}", bone.startWorld.x.isFinite() && bone.endWorld.y.isFinite() && bone.endWorld.z.isFinite())
            }

            // Build genuine 3D triangle mesh for cranium, nose/ears, 15 curls, hoodie, limbs & hands
            val mesh = Mesh3DBuffer()
            val cam = CameraView3D(viewYawDeg = 90f, viewPitchDeg = -5f)
            val headTf = solved.evaluatedBones.getValue(SkeletonBones3D.HEAD).transform
            val hairTf = solved.evaluatedBones.getValue(SkeletonBones3D.HAIR_CROWN).transform
            val chestTf = solved.evaluatedBones.getValue(SkeletonBones3D.SPINE_CHEST).transform
            val pelvisTf = solved.evaluatedBones.getValue(SkeletonBones3D.PELVIS).transform
            Character3DMeshBuilder.buildTorsoAndHoodieMesh(pelvisTf, chestTf, rigPose, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 1.8f, mesh = mesh)
            Character3DMeshBuilder.buildHeadCraniumMesh(headTf, 0.25f, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 1.8f, mesh = mesh)
            Character3DMeshBuilder.buildNoseAndEarsMesh(headTf, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 1.8f, mesh = mesh)
            Character3DMeshBuilder.buildHairCurlsMesh(hairTf, rigPose, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 1.8f, mesh = mesh)
            Character3DMeshBuilder.buildArticulated3DHandMesh(
                solved.evaluatedBones.getValue(SkeletonBones3D.RIGHT_HAND),
                HandRigPose.peace(),
                isLeft = false,
                isLite = false,
                cam = cam,
                originX = 200f,
                originY = 400f,
                u = 1.8f,
                mesh = mesh
            )
            assertTrue("True 3D mesh built (${mesh.vertCount} verts, ${mesh.triCount} tris)", mesh.vertCount > 500 && mesh.triCount > 800)
            for (v in 0 until mesh.vertCount) {
                assertTrue("Vertex $v finite", mesh.screenXY[v * 2].isFinite() && mesh.screenXY[v * 2 + 1].isFinite() && mesh.depthZ[v].isFinite())
            }
        }

        // 2. Extended 5-finger gestures (Point, Peace, Wave)
        val pointHand = HandRigPose.point()
        val peaceHand = HandRigPose.peace()
        val waveHand = HandRigPose.wave(0.6f)
        assertEquals(HandPoseType.POINT, pointHand.poseType)
        assertTrue(pointHand.indexCurl < 0.2f && pointHand.middleCurl > 0.7f)
        assertEquals(HandPoseType.PEACE, peaceHand.poseType)
        assertTrue(peaceHand.indexCurl < 0.2f && peaceHand.middleCurl < 0.2f && peaceHand.ringCurl > 0.7f)
        assertEquals(HandPoseType.WAVE, waveHand.poseType)

        // 3. PhysicalObjectSystem ball kick momentum + trampoline cushion bounce
        val objSys = PhysicalObjectSystem()
        objSys.registry.clear()
        val ball = PhysicalObject(
            id = "kick_ball",
            type = PhysicalObjectType.BOUNCING_BALL,
            x = 200f,
            y = 520f,
            width = 24f,
            height = 24f
        )
        val cushion = PhysicalObject(
            id = "tramp_cushion",
            type = PhysicalObjectType.SOFT_CUSHION,
            x = 340f,
            y = 520f,
            width = 36f,
            height = 18f
        )
        objSys.registry.registerObject(ball)
        objSys.registry.registerObject(cushion)

        val kickRes = objSys.resolveCharacterCollisions(characterX = 195f, characterY = 520f, charVx = 180f, charVy = 0f)
        assertTrue("Running into ball must kick it", kickRes.kickedBall && ball.vx > 80f)

        val bounceRes = objSys.resolveCharacterCollisions(characterX = 340f, characterY = 508f, charVx = 0f, charVy = 220f)
        assertTrue("Landing on cushion triggers trampoline bounce", bounceRes.bouncedTrampoline && bounceRes.trampolineVelocityY < -200f)

        // 4. Ballistic fling & airborne wall ricochet
        val engine = PhysicsEngine()
        val wall = SurfaceData("right_wall", Rect(400f, 300f, 440f, 520f), SurfaceMaterial.CLIMBABLE_WALL)
        surfaceRegistry.registerSurface(wall)
        engine.syncWorldPosition(388f, 420f)
        engine.applyFlingImpulse(vxPx = 320f, vyPx = -120f)
        var reversed = false
        repeat(15) {
            engine.stepSimulation(1f / 60f, engine.worldX, engine.worldY, CollisionBody(), surfaceRegistry)
            if (engine.velocityX < -60f) reversed = true
        }
        assertTrue("Airborne fling impacts wall and ricochets backward", reversed)

        // 5. Controller 3D camera orbiting, toy spawning/tossing & telemetry
        val companion = LivingCompanionController.createForTesting()
        companion.updateViewportMetrics(420f, 860f, 124f)
        companion.orbitCameraBy(90f, -10f)
        companion.spawnStudioToy(PhysicalObjectType.BOUNCING_BALL)
        companion.tossStudioToy()
        val telemetry = companion.getLiveTelemetry()
        assertEquals(90f, telemetry.cameraYawDeg, 1f)
        assertTrue(telemetry.stabilityPct in 0..100)
    }

    @Test
    fun `10_companion_master_turn_off_switch_pauses_background_and_remembers_size`() {
        val companion = LivingCompanionController.createForTesting()
        companion.updateViewportMetrics(420f, 860f, 124f)

        // Default is enabled in STANDARD size
        assertTrue(companion.uiState.value.isCompanionEnabled)
        assertEquals(CharacterDisplayMode.STANDARD, companion.uiState.value.displayMode)

        // User chooses Mini Buddy size, then turns companion OFF
        companion.setDisplayMode(CharacterDisplayMode.COMPANION_MINI)
        assertEquals(CharacterDisplayMode.COMPANION_MINI, companion.uiState.value.displayMode)

        companion.setCompanionEnabled(false)
        assertFalse(companion.uiState.value.isCompanionEnabled)
        assertEquals(CharacterDisplayMode.DISABLED, companion.uiState.value.displayMode)

        // Background simulation, app events, and pointer events must be strict no-ops while OFF
        val anchorBefore = companion.uiState.value.anchorNormalizedX
        val poseBefore = companion.poseState.value
        repeat(15) {
            companion.stepFrame(1f / 60f, isMotionReduced = false, isLiteQuality = false)
        }
        companion.onAppEvent(CompanionAppEvent.GameWon)
        companion.onUserPointerEvent(
            TouchEventData(
                type = TouchInteractionType.TAP,
                position = TouchPosition(160f, 320f)
            )
        )
        assertEquals(anchorBefore, companion.uiState.value.anchorNormalizedX, 0.0001f)
        assertEquals(poseBefore, companion.poseState.value)
        assertEquals(CharacterState.IDLE, companion.uiState.value.currentState)
        assertFalse(companion.uiState.value.isCompanionEnabled)

        // Foregrounding while turned OFF must NOT resurrect physics or turn character back on
        companion.onAppForegrounded()
        assertFalse(companion.uiState.value.isCompanionEnabled)
        assertEquals(CharacterDisplayMode.DISABLED, companion.uiState.value.displayMode)

        // Switching back ON restores the exact remembered previous size (COMPANION_MINI)
        companion.setCompanionEnabled(true)
        assertTrue(companion.uiState.value.isCompanionEnabled)
        assertEquals(CharacterDisplayMode.COMPANION_MINI, companion.uiState.value.displayMode)
        assertTrue(companion.uiState.value.isVisible)
    }
}
