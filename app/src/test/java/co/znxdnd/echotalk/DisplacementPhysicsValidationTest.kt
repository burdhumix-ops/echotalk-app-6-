package co.znxdnd.echotalk

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterEvent
import co.znxdnd.echotalk.companion.engine.CharacterState
import co.znxdnd.echotalk.companion.engine.EnginePerformanceProfile
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.ContactState
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionPhysicsProfile
import co.znxdnd.echotalk.companion.interaction.ReachabilitySolver
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.BalanceController
import co.znxdnd.echotalk.companion.physics.BodyWeightDistribution
import co.znxdnd.echotalk.companion.physics.ClimbContactState
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.RecoveryController
import co.znxdnd.echotalk.companion.physics.RecoveryStrategy
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.rig.CollisionBody
import co.znxdnd.echotalk.companion.world.MovementPlanner
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DisplacementPhysicsValidationTest {

    private lateinit var registry: SurfaceRegistry
    private lateinit var interactiveRegistry: InteractiveElementRegistry

    @Before
    fun setUp() {
        registry = SurfaceRegistry()
        interactiveRegistry = InteractiveElementRegistry()
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
    }

    private fun registerWideFloor(y: Float = 500f): SurfaceData {
        val floor = SurfaceData(
            id = "wide_floor",
            bounds = Rect(0f, y, 800f, y + 80f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(floor)
        return floor
    }

    @Test
    fun `scenario_01_and_02_idle_walk_displacement_and_friction_stop`() {
        registerWideFloor(500f)
        val controller = CharacterController()
        controller.onViewportResized(800f, 1000f, registry)
        controller.setPosition(200f, 500f)

        // Scenario 1: Idle -> Walk generates real displacement & speed
        val startX = controller.worldX
        controller.setMovementInput(0.75f)
        repeat(28) {
            controller.stepFrame(1f / 60f, registry, interactiveRegistry)
        }
        val walkEndX = controller.worldX
        assertTrue("Walking must displace horizontally", walkEndX > startX + 20f)
        assertTrue(controller.physicsEngine.velocityX > 40f)

        // Scenario 2: Walk -> Stop decelerates via friction until stationary with zero drift
        controller.clearMovementInput()
        var sawDeceleration = false
        repeat(45) {
            val out = controller.stepFrame(1f / 60f, registry, interactiveRegistry)
            if (out.isDeceleratingToStop) sawDeceleration = true
        }
        assertTrue("Stopping must show grounded deceleration", sawDeceleration)
        assertEquals(0f, controller.physicsEngine.velocityX, 0.5f)
        val settledX = controller.worldX
        repeat(10) {
            controller.stepFrame(1f / 60f, registry, interactiveRegistry)
        }
        assertEquals("Zero residual drift after friction stop", settledX, controller.worldX, 0.05f)
    }

    @Test
    fun `scenario_03_and_04_direction_reversal_yaw_turn_and_walk_vs_run`() {
        registerWideFloor(500f)
        val controller = CharacterController()
        controller.onViewportResized(800f, 1000f, registry)
        controller.setPosition(350f, 500f)

        // Walk right
        controller.setMovementInput(0.65f)
        repeat(20) { controller.stepFrame(1f / 60f, registry, interactiveRegistry) }
        val walkYaw = controller.currentPose3D.bodyYawDeg
        val walkSpeed = abs(controller.physicsEngine.velocityX)
        assertTrue("Walking right turns yaw positive ($walkYaw)", walkYaw > 12f)

        // Reverse left -> angular velocity swings yaw smoothly through front toward negative
        controller.setMovementInput(-1f)
        var maxNegYawVel = 0f
        repeat(35) {
            val out = controller.stepFrame(1f / 60f, registry, interactiveRegistry)
            if (out.angularYawVelDeg < maxNegYawVel) maxNegYawVel = out.angularYawVelDeg
        }
        assertTrue("Direction reversal must drive angular yaw velocity", maxNegYawVel < -60f)
        assertTrue("Running left must flip body yaw negative", controller.currentPose3D.bodyYawDeg < -20f)
        val runSpeed = abs(controller.physicsEngine.velocityX)
        assertTrue("Running ($runSpeed) exceeds slow walk ($walkSpeed)", runSpeed > walkSpeed)
        assertTrue("Running produces forward pitch angle", controller.lastPhysicsOutcome!!.bodyPitchDeg > 0.5f)
    }

    @Test
    fun `scenario_05_06_07_jump_anticipation_ledge_fall_and_impact_scaling`() {
        val highLedge = SurfaceData(
            id = "high_ledge",
            bounds = Rect(100f, 300f, 260f, 330f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        val lowFloor = SurfaceData(
            id = "low_floor",
            bounds = Rect(0f, 560f, 600f, 620f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(highLedge)
        registry.registerSurface(lowFloor)

        // Scenario 5: Jump with anticipation crouch -> upward arc -> landing
        val controller = CharacterController()
        controller.onViewportResized(600f, 800f, registry)
        controller.setPosition(180f, 300f)
        controller.stepFrame(1f / 60f, registry, interactiveRegistry)
        assertTrue(controller.jumpWithAnticipation())

        var sawAnticipation = false
        var minY = 300f
        repeat(60) {
            val out = controller.stepFrame(1f / 60f, registry, interactiveRegistry)
            if (out.isJumpAnticipating) sawAnticipation = true
            if (out.y < minY) minY = out.y
        }
        assertTrue("Jump must pass through anticipation crouch phase", sawAnticipation)
        assertTrue("Jump must elevate above ledge top", minY < 245f)

        // Scenario 6: Walk off ledge edge -> Fall -> Land on lowFloor
        controller.setPosition(230f, 300f)
        controller.setMovementInput(1f)
        repeat(75) {
            controller.stepFrame(1f / 60f, registry, interactiveRegistry)
        }
        assertTrue("Must land on lower floor after walking off edge", controller.worldY >= 558f)
        assertTrue(controller.physicsEngine.isGrounded)

        // Scenario 7: High fall vs low drop landing squash scaling in MotionLibrary
        val lowLand = MotionLibrary.evaluate(
            state = CharacterState.LANDING.let { co.znxdnd.echotalk.companion.model.CharacterState.LANDING },
            stateElapsedSec = 0.08f,
            totalClockSec = 0.08f,
            variant = 0,
            lookTarget = LookTarget.CENTER,
            config = CompanionConfig(),
            landingImpactSpeedPx = 140f
        )
        val highLand = MotionLibrary.evaluate(
            state = co.znxdnd.echotalk.companion.model.CharacterState.LANDING,
            stateElapsedSec = 0.08f,
            totalClockSec = 0.08f,
            variant = 0,
            lookTarget = LookTarget.CENTER,
            config = CompanionConfig(),
            landingImpactSpeedPx = 680f
        )
        assertTrue("High-speed fall must compress squash more than gentle drop", highLand.stretchY < lowLand.stretchY)
    }

    @Test
    fun `scenario_08_09_10_reach_grab_pull_and_release_ui_element`() {
        val navSurface = SurfaceData(
            id = "bottom_nav",
            bounds = Rect(80f, 650f, 400f, 700f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        val interactiveBtn = InteractiveElementData(
            elementId = "nav_tab_chat",
            bounds = Rect(240f, 615f, 300f, 645f),
            isInteractive = true,
            isGrabbable = true,
            isPullable = true,
            anchors = listOf(InteractionAnchor("nav_tab_chat_handle", AnchorRole.PULL_HANDLE, normalizedX = 0.2f, normalizedY = 0.5f)),
            responseType = InteractiveResponseType.ELASTIC_NUDGE,
            physicsProfile = InteractionPhysicsProfile(maxPullDisplacementPx = 14f, pullSensitivity = 0.8f)
        )
        registry.registerSurface(navSurface)
        interactiveRegistry.registerElement(interactiveBtn)

        val controller = CharacterController()
        controller.onViewportResized(500f, 800f, registry)
        controller.setPosition(185f, 650f)

        val uiCtrl = controller.uiInteractionController
        assertTrue(uiCtrl.startPullInteraction("nav_tab_chat", pullDirectionX = 1f, interactiveRegistry = interactiveRegistry))
        assertEquals(ContactState.APPROACHING, uiCtrl.motionState.phase)

        var sawGrab = false
        var maxReactionX = 0f
        repeat(90) {
            controller.stepFrame(1f / 60f, registry, interactiveRegistry)
            if (uiCtrl.motionState.phase == ContactState.ESTABLISHED_GRAB ||
                uiCtrl.motionState.phase == ContactState.PULLING_ACTIVE
            ) {
                sawGrab = true
            }
            maxReactionX = maxOf(maxReactionX, abs(uiCtrl.motionState.reactionForceX))
        }
        assertTrue("Character must approach, reach, verify contact, and grab UI element", sawGrab)
        assertTrue("Pulling UI element must generate physical reaction force", maxReactionX > 1f)

        // Scenario 10: Releasing springs back cleanly to NO_CONTACT
        uiCtrl.releaseCurrentInteraction(cancelledByUser = false)
        repeat(35) {
            uiCtrl.step(1f / 60f, controller.worldX, controller.worldY, 0f, controller.collisionBody, registry, interactiveRegistry)
        }
        assertEquals(ContactState.NO_CONTACT, uiCtrl.motionState.phase)
    }

    @Test
    fun `scenario_11_12_13_14_climbing_com_shift_pullup_and_stamina_drop`() {
        val climbWall = SurfaceData(
            id = "tall_card_edge",
            bounds = Rect(150f, 180f, 260f, 460f),
            material = SurfaceMaterial.CLIMBABLE_WALL
        )
        registry.registerSurface(climbWall)

        val climber = ClimbingController()
        val body = CollisionBody()
        climber.attachGrip(climbWall, 200f, 380f)

        // Scenario 11a: Stationary climb frame must NOT advance handOverHandPhase
        val resStill = climber.stepClimbing(0.02f, 200f, 380f, 0f, 0f, body, registry)
        assertEquals(0f, climber.handOverHandPhase, 0.001f)

        // Scenario 11b: Moving upward advances alternating hands, feet, and world Y
        var curY = resStill.nextY
        var sawLeftSwap = false
        repeat(25) {
            val step = climber.stepClimbing(0.02f, 200f, curY, 0f, -1f, body, registry)
            curY = step.nextY
            if (!climber.contactState.leftHandLocked || !climber.contactState.rightHandLocked) {
                sawLeftSwap = true
            }
        }
        assertTrue("Active vertical climbing must decrease Y", curY < 365f)
        assertTrue("Displacement during climbing updates alternating grips", sawLeftSwap || climber.handOverHandPhase > 0.2f)

        // Scenario 12: CoM weight distribution shifts toward locked support hand
        val leftHoldOnly = ClimbContactState(
            leftHandContact = Offset(180f, 260f),
            rightHandContact = Offset(220f, 240f),
            leftHandLocked = true,
            rightHandLocked = false
        )
        val dist = BodyWeightDistribution.compute(leftHoldOnly, 200f)
        assertTrue("CoM must shift toward locked left hand when right reaches", dist.comShiftX < -2f)

        // Scenario 13a: Weak pull fails ledge pull-up cleanly instead of teleporting up
        val weakClimber = ClimbingController()
        weakClimber.attachGrip(climbWall, 200f, 212f)
        weakClimber.setSimulatedWeakPullForTest(true)
        weakClimber.pullUp(200f, 212f)
        var weakStep = weakClimber.stepClimbing(0.1f, 200f, 212f, 0f, -1f, body, registry)
        repeat(8) {
            weakStep = weakClimber.stepClimbing(0.08f, weakStep.nextX, weakStep.nextY, 0f, -1f, body, registry)
        }
        assertNotEquals(ClimbingState.PULLING_UP, weakStep.state)
        assertFalse("Weak pull-up must not teleport to completion", weakStep.completedPullUp)

        // Scenario 13b: Full-strength pull-up climbs over the ledge smoothly
        val strongClimber = ClimbingController()
        strongClimber.attachGrip(climbWall, 200f, 212f)
        strongClimber.pullUp(200f, 212f)
        var strongY = 212f
        var completed = false
        repeat(30) {
            val r = strongClimber.stepClimbing(0.04f, 200f, strongY, 0f, -1f, body, registry)
            strongY = r.nextY
            if (r.completedPullUp) completed = true
        }
        assertTrue("Force-driven pull-up should eventually clear the ledge top", completed)

        // Scenario 14: Stamina depletion or vanishing climb surface releases to fall
        val tiredClimber = ClimbingController(maxGripStaminaSec = 0.35f)
        tiredClimber.attachGrip(climbWall, 200f, 300f)
        var dropped = false
        repeat(40) {
            val r = tiredClimber.stepClimbing(0.03f, 200f, 300f, 0f, 0f, body, registry)
            if (r.releasedToFall) dropped = true
        }
        assertTrue("Grip stamina depletion must release grip into fall", dropped)
    }

    @Test
    fun `scenario_15_narrow_ledge_balance_and_slip_recovery`() {
        val narrow = SurfaceData(
            id = "thin_pillar",
            bounds = Rect(194f, 400f, 206f, 440f),
            material = SurfaceMaterial(friction = 0.25f, isSolid = true, isWalkable = true)
        )
        val balanceCtrl = BalanceController()
        val recCtrl = RecoveryController()
        val body = CollisionBody()

        val stableEval = balanceCtrl.evaluateBalance(200f, 400f, 0f, 0f, body, narrow, overhangRatio = 0.1f)
        val edgeEval = balanceCtrl.evaluateBalance(210f, 400f, 90f, 0f, body, narrow, overhangRatio = 0.85f)

        assertTrue("Pushing CoM over narrow ledge reduces stability score", edgeEval.stabilityScore < stableEval.stabilityScore)
        assertTrue(edgeEval.requiresRecovery)
        val recovery = recCtrl.evaluateRecovery(0.016f, edgeEval, isGrounded = true, isClimbingOrHanging = false)
        assertTrue(
            "Extreme overhang must trigger counterweight, windmill, corrective step, or slip",
            recovery.strategy != RecoveryStrategy.NONE
        )
    }

    @Test
    fun `scenario_16_spatial_planner_and_reachability_reject_impossible_targets`() {
        val solidWall = SurfaceData(
            id = "blocking_wall",
            bounds = Rect(240f, 320f, 270f, 520f),
            material = SurfaceMaterial(isSolid = true, isWalkable = false, isClimbable = false, isGrabbable = false)
        )
        registry.registerSurface(solidWall)

        val planner = MovementPlanner()
        val blockedPlan = planner.planMoveTo(
            startX = 160f,
            startY = 500f,
            targetX = 340f,
            targetY = 500f,
            viewportW = 500f,
            viewportH = 800f,
            body = CollisionBody(),
            surfaceRegistry = registry
        )
        assertFalse("Path through solid non-climbable wall must be rejected", blockedPlan.isFeasible)

        val tooHighPlan = planner.planMoveTo(
            startX = 160f,
            startY = 500f,
            targetX = 160f,
            targetY = 90f,
            viewportW = 500f,
            viewportH = 800f,
            body = CollisionBody(),
            surfaceRegistry = registry
        )
        assertFalse("Arbitrary sky-high target with no climbable route must be rejected", tooHighPlan.isFeasible)

        val solver = ReachabilitySolver()
        val reach = solver.evaluateReach(
            characterX = 160f,
            characterY = 500f,
            targetId = "far_btn",
            targetAnchorPos = Offset(400f, 120f),
            body = CollisionBody(),
            surfaceRegistry = registry
        )
        assertFalse("Out-of-reach vertical UI target must not allow standing fake grab", reach.isReachable)
    }

    @Test
    fun `scenario_17_18_19_20_resize_live_card_scroll_background_resume_and_lite_fixed_timestep`() {
        // Scenario 18: LivingCompanionController tracks scrolling card & drops when it disappears
        SurfaceRegistry.instance.registerSurface(
            SurfaceData("moving_card", Rect(80f, 450f, 320f, 490f), SurfaceMaterial.WALKABLE_BAR)
        )
        val live = LivingCompanionController.createForTesting()
        live.updateViewportMetrics(400f, 800f, 124f)
        live.updateNormalizedAnchor(0.5f, (450f - 124f * 0.37f) / 800f)
        repeat(6) { live.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false) }
        val beforeScrollY = live.uiState.value.anchorNormalizedY

        // Card scrolls smoothly down by 14px -> companion follows card top
        SurfaceRegistry.instance.updateSurfaceBounds("moving_card", Rect(80f, 464f, 320f, 504f))
        repeat(15) { live.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false) }
        assertTrue("Companion must follow scrolled card", live.uiState.value.anchorNormalizedY > beforeScrollY)

        // Scenario 17: Viewport resize clamps safely inside bounds without NaN
        val ctrl = CharacterController()
        ctrl.onViewportResized(500f, 900f, registry)
        ctrl.setPosition(480f, 500f)
        ctrl.onViewportResized(280f, 640f, registry)
        assertTrue(ctrl.worldX in 0f..280f && ctrl.worldX.isFinite() && ctrl.worldY.isFinite())

        // Scenario 19: Background freezes physics kinematics; foreground resumes cleanly
        registerWideFloor(600f)
        ctrl.setPosition(140f, 400f)
        ctrl.physicsEngine.isGrounded = false
        ctrl.physicsEngine.velocityY = 180f
        ctrl.dispatchEvent(CharacterEvent.AppBackgrounded)
        val pausedY = ctrl.worldY
        repeat(5) { ctrl.stepFrame(0.02f, registry, interactiveRegistry) }
        assertEquals(pausedY, ctrl.worldY, 0.001f)
        ctrl.dispatchEvent(CharacterEvent.AppForegrounded)
        repeat(5) { ctrl.stepFrame(0.02f, registry, interactiveRegistry) }
        assertTrue("Foreground resume continues falling under gravity", ctrl.worldY > pausedY + 2f)

        // Scenario 20: Fixed-timestep LITE mode remains fast, finite, and bounded over 300 frames
        ctrl.renderingEngine.scheduler.performanceProfile = EnginePerformanceProfile.LITE
        repeat(300) {
            val out = ctrl.stepFrame(0.016f, registry, interactiveRegistry)
            assertTrue(out.x.isFinite() && out.y.isFinite() && out.bodyYawDeg.isFinite())
        }
    }
}
