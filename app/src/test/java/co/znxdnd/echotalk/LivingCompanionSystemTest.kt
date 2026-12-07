package co.znxdnd.echotalk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.companion.animation.FacialExpressionController
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.controller.CompanionAnimationStateMachine
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterState as EngineCharacterState
import co.znxdnd.echotalk.companion.model.CharacterDisplayMode
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionAppEvent
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.renderer.LivingCharacterCanvas
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.CharacterSceneGraphSolver
import co.znxdnd.echotalk.companion.rig.HandPoseType
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.ui.CompanionStudioDialog
import co.znxdnd.echotalk.companion.ui.FloatingLivingCompanionOverlay
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LivingCompanionSystemTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `scene graph hierarchy propagates torso and head transforms while preserving facial geometry`() {
        val neutralPose = CharacterRigPose()
        val neutralAnchors = CharacterSceneGraphSolver.solveAnchors(neutralPose)

        // Measure rigid head-to-eye distance in neutral pose
        val eyeToFaceDistNeutral = hypot(
            neutralAnchors.leftEyeCenter.first - neutralAnchors.faceCenter.first,
            neutralAnchors.leftEyeCenter.second - neutralAnchors.faceCenter.second
        )

        // Apply combined root translation, torso lean, and head tilt
        val tiltedPose = CharacterRigPose(
            rootX = 12f,
            rootY = -18f,
            torsoLeanDeg = 14f,
            headTiltDeg = -22f
        )
        val tiltedAnchors = CharacterSceneGraphSolver.solveAnchors(tiltedPose)

        val eyeToFaceDistTilted = hypot(
            tiltedAnchors.leftEyeCenter.first - tiltedAnchors.faceCenter.first,
            tiltedAnchors.leftEyeCenter.second - tiltedAnchors.faceCenter.second
        )

        // Face, eyes, and top curls must move with head/torso transform without breaking rigid proportions
        assertTrue(tiltedAnchors.head.tx != neutralAnchors.head.tx)
        assertTrue(tiltedAnchors.topHairCenter.second < tiltedAnchors.faceCenter.second)
        assertEquals(eyeToFaceDistNeutral, eyeToFaceDistTilted, 0.05f)
    }

    @Test
    fun `state machine prevents sleeping conflict, completes multi-phase jump and stumble recovery`() {
        val sm = CompanionAnimationStateMachine()

        // Transition into Sleeping
        val sleepOutcome = sm.transitionTo(CharacterState.SLEEPING, force = true)
        assertTrue(sleepOutcome.accepted)
        assertEquals(CharacterState.SLEEPING, sm.currentState)

        // Low-priority WALKING cannot silently overwrite SLEEPING
        val blockedWalk = sm.transitionTo(CharacterState.WALKING, force = false)
        assertFalse(blockedWalk.accepted)
        assertEquals(CharacterState.SLEEPING, sm.currentState)

        // Higher-priority interaction wakes companion smoothly via WAKING_UP first
        val wakeOutcome = sm.transitionTo(CharacterState.SURPRISED, force = false)
        assertTrue(wakeOutcome.accepted)
        assertEquals(CharacterState.WAKING_UP, sm.currentState)

        // Advance through WAKING_UP -> queued SURPRISED -> IDLE
        var elapsed = 0f
        while (elapsed < 1.3f) {
            sm.step(0.03f, elapsed, inactivityMs = 0L, isVisible = true)
            elapsed += 0.03f
        }
        assertEquals(CharacterState.SURPRISED, sm.currentState)

        // Force jump and verify 6-phase JUMPING -> LANDING -> IDLE progression
        sm.transitionTo(CharacterState.JUMPING, force = true)
        assertEquals(CharacterState.JUMPING, sm.currentState)

        var sawLandingTrigger = false
        for (i in 0 until 60) {
            val step = sm.step(0.025f, elapsed + i * 0.025f, inactivityMs = 0L, isVisible = true)
            if (step.triggeredLanding) sawLandingTrigger = true
        }
        assertTrue("Jump completion must trigger LANDING impact", sawLandingTrigger)

        // Verify FALLING (stumble) recovers smoothly to IDLE and never leaves bounds
        sm.transitionTo(CharacterState.FALLING, force = true)
        var sawRecovering = false
        for (i in 0 until 85) {
            val step = sm.step(0.025f, elapsed + 2f + i * 0.025f, inactivityMs = 0L, isVisible = true)
            assertTrue(abs(step.pose.rootX) < 15f)
            assertTrue(abs(step.pose.rootY) < 15f)
            if (sm.currentState == CharacterState.RECOVERING) sawRecovering = true
        }
        assertTrue(sawRecovering)
        assertEquals(CharacterState.IDLE, sm.currentState)
    }

    @Test
    fun `walking and jumping motion library produces coordinated limbs, footsteps, and anticipation crouch`() {
        val config = CompanionConfig()

        // Anticipation phase at jump start lowers body (rootY > 0) before takeoff (rootY < 0)
        val jumpCrouch = MotionLibrary.evaluate(CharacterState.JUMPING, 0.12f, 1f, 0, LookTarget.CENTER, config)
        val jumpApex = MotionLibrary.evaluate(CharacterState.JUMPING, 0.48f, 1.36f, 0, LookTarget.CENTER, config)
        assertTrue("Jump anticipation should bend down cleanly", jumpCrouch.rootY > 0.5f)
        assertTrue("Jump apex should rise above ground", jumpApex.rootY < -15f)
        assertTrue(jumpApex.groundShadowScale < jumpCrouch.groundShadowScale)

        // Walking stride alternates left/right arms & legs and emits footstep parities
        val walkA = MotionLibrary.evaluate(CharacterState.WALKING, 0.15f, 0.15f, 0, LookTarget.CENTER, config)
        val walkB = MotionLibrary.evaluate(CharacterState.WALKING, 0.45f, 0.45f, 0, LookTarget.CENTER, config)
        assertTrue(walkA.leftLeg.hipDeg * walkB.leftLeg.hipDeg < 0f)
        assertTrue(walkA.leftArm.upperDeg != walkB.leftArm.upperDeg)
    }

    @Test
    fun `secondary physics controller delivers staggered bounded hair curl lag and settles in lite mode`() {
        val physics = SecondaryPhysicsController()
        physics.applyImpulse(verticalVel = -35f, horizontalVel = 24f, squashKick = 1.2f)

        val step1 = physics.step(0.016f, rootX = 5f, rootY = -12f, headTiltDeg = 8f, torsoLeanDeg = 6f, isLiteMode = false)
        // Front bangs must stay bounded so hair never obscures eyes
        assertTrue(step1.hair.frontBangsOffsetY in -3.6f..2.8f)
        // Left & right curl rotations should remain bounded
        assertTrue(abs(step1.hair.leftCurlsRotDeg) <= 18f)

        // Lite mode settles cleanly without erratic offsets
        val liteStep = physics.step(0.016f, rootX = 5f, rootY = -12f, headTiltDeg = 8f, torsoLeanDeg = 6f, isLiteMode = true)
        assertEquals(0f, liteStep.headInertiaX, 0.001f)
        assertEquals(0f, liteStep.hair.frontBangsOffsetX, 0.001f)
    }

    @Test
    fun `facial expression controller interpolates all 16 expressions and closes eyelids when sleeping`() {
        val exprCtrl = FacialExpressionController()
        FacialExpression.entries.forEach { expr ->
            exprCtrl.setExpression(expr, immediate = false)
            val frame = exprCtrl.step(0.016f, CharacterState.IDLE, isMotionReduced = false)
            assertEquals(expr, exprCtrl.currentExpression)
            assertTrue(frame.blinkClosure in 0f..1f)
        }

        val sleepFrame = exprCtrl.step(0.016f, CharacterState.SLEEPING, isMotionReduced = false)
        assertEquals(1.0f, sleepFrame.blinkClosure, 0.001f)
    }

    @Test
    fun `central companion controller enforces anchor bounds, app events, background pause, and recovery`() {
        val controller = LivingCompanionController.createForTesting()

        // Boundary clamping guarantees character never leaves visible display
        controller.onDragStart()
        controller.updateNormalizedAnchor(normX = 1.9f, normY = -0.5f, dragDeltaPxX = 200f, dragDeltaPxY = -200f)
        assertEquals(0.92f, controller.uiState.value.anchorNormalizedX, 0.001f)
        assertEquals(0.14f, controller.uiState.value.anchorNormalizedY, 0.001f)
        controller.onDragEnd()

        // App event reactions
        controller.onAppEvent(CompanionAppEvent.GameWon)
        assertEquals(CharacterState.BACKFLIP, controller.uiState.value.currentState)
        assertEquals(FacialExpression.EXCITED, controller.uiState.value.currentExpression)

        // Frame stepping remains stable under many iterations
        for (i in 0 until 30) {
            controller.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false)
        }

        // Backgrounding safely resets to calm IDLE without stuck mid-air transforms
        controller.onAppBackgrounded()
        assertFalse(controller.uiState.value.isForegrounded)
        assertEquals(CharacterState.IDLE, controller.uiState.value.currentState)
        assertEquals(0f, controller.poseState.value.rootY, 0.001f)
    }

    @Test
    fun `companion canvas, floating overlay, and studio dialog render and respond interactively`() {
        val controller = LivingCompanionController.createForTesting()
        controller.setDisplayMode(CharacterDisplayMode.STANDARD)

        composeRule.setContent {
            EchoTalkTheme {
                Box(modifier = Modifier.size(400.dp, 700.dp)) {
                    FloatingLivingCompanionOverlay(
                        controller = controller,
                        isImmersiveScreen = false,
                        isPaused = true,
                        onOpenStudio = {}
                    )
                    CompanionStudioDialog(
                        controller = controller,
                        isPaused = true,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("living_companion_overlay_container").assertIsDisplayed()
        composeRule.onNodeWithTag("living_companion_stage").assertIsDisplayed()
        composeRule.onNodeWithTag("companion_studio_dialog").assertIsDisplayed()

        // Scroll outer verticalScroll column so the horizontal chip rows are inside the viewport, then scroll horizontally
        composeRule.onNodeWithText("Face Shape Structure").performScrollTo()
        composeRule.onNodeWithTag("studio_action_dancing").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(CharacterState.DANCING, controller.uiState.value.currentState)

        composeRule.onNodeWithText("Hands (5 Articulated Fingers)").performScrollTo()
        composeRule.onNodeWithTag("studio_expr_excited").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(FacialExpression.EXCITED, controller.uiState.value.currentExpression)

        // Toggle mode to Disabled and confirm stage unmounts gracefully
        composeRule.onNodeWithTag("studio_mode_disabled").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(CharacterDisplayMode.DISABLED, controller.uiState.value.displayMode)
        composeRule.onNodeWithTag("living_companion_stage").assertDoesNotExist()
    }

    @Test
    fun `living character canvas advances frames via withFrameNanos when active`() {
        val controller = LivingCompanionController.createForTesting()
        controller.setDisplayMode(CharacterDisplayMode.STANDARD)
        controller.requestState(CharacterState.DANCING, FacialExpression.EXCITED)

        var isCanvasActive by mutableStateOf(true)
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                EchoTalkTheme {
                    Box(modifier = Modifier.size(160.dp)) {
                        if (isCanvasActive) {
                            LivingCharacterCanvas(
                                controller = controller,
                                isPaused = false
                            )
                        }
                    }
                }
            }
            repeat(6) { composeRule.mainClock.advanceTimeByFrame() }
            composeRule.onNodeWithTag("living_companion_canvas").assertExists()
            assertEquals(CharacterState.DANCING, controller.uiState.value.currentState)
        } finally {
            isCanvasActive = false
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `walking and running steps produce proportional horizontal displacement without moonwalking`() {
        val config = CompanionConfig()

        // 1. MotionLibrary locks stride phase strictly to strideDistancePx when provided
        val stillA = MotionLibrary.evaluate(
            state = CharacterState.WALKING, stateElapsedSec = 0.05f, totalClockSec = 0.05f, variant = 0,
            lookTarget = LookTarget.CENTER, config = config, strideDistancePx = 0f
        )
        val stillB = MotionLibrary.evaluate(
            state = CharacterState.WALKING, stateElapsedSec = 1.40f, totalClockSec = 1.40f, variant = 0,
            lookTarget = LookTarget.CENTER, config = config, strideDistancePx = 0f
        )
        assertEquals("Stationary walk frame must not swing leg in place", stillA.leftLeg.hipDeg, stillB.leftLeg.hipDeg, 0.001f)
        assertEquals(0f, stillA.rootX, 0.001f)

        // Half a stride displacement moves legs proportionally
        val movedHalf = MotionLibrary.evaluate(
            state = CharacterState.WALKING, stateElapsedSec = 0.40f, totalClockSec = 0.40f, variant = 0,
            lookTarget = LookTarget.CENTER, config = config,
            strideDistancePx = MotionLibrary.WALK_STEP_DISPLACEMENT_PX * 0.5f
        )
        assertTrue(movedHalf.leftLeg.hipDeg != stillA.leftLeg.hipDeg)

        // 2. LivingCompanionController advances anchorNormalizedX horizontally during WALKING & RUNNING
        SurfaceRegistry.instance.clear()
        co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry.instance.clear()
        val controller = LivingCompanionController.createForTesting()
        controller.updateViewportMetrics(widthPx = 1000f, heightPx = 2000f, stageSizePx = 124f)
        controller.updateNormalizedAnchor(0.50f, 0.78f)

        controller.requestState(CharacterState.WALKING, force = true)
        val walkStartX = controller.uiState.value.anchorNormalizedX
        repeat(18) {
            controller.stepFrame(0.03f, isMotionReduced = false, isLiteQuality = false)
        }
        val walkDisp = abs(controller.uiState.value.anchorNormalizedX - walkStartX)
        assertTrue("Walking must displace horizontally across screen, disp=$walkDisp", walkDisp > 0.03f)

        // Reset to center and verify RUNNING moves faster than WALKING over equal frames
        controller.updateNormalizedAnchor(0.50f, 0.78f)
        controller.requestState(CharacterState.RUNNING, force = true)
        val runStartX = controller.uiState.value.anchorNormalizedX
        repeat(18) {
            controller.stepFrame(0.03f, isMotionReduced = false, isLiteQuality = false)
        }
        val runDisp = abs(controller.uiState.value.anchorNormalizedX - runStartX)
        assertTrue("Running ($runDisp) must cover more distance than walking ($walkDisp)", runDisp > walkDisp * 1.25f)

        // 3. CharacterController halts in-place WALKING when horizontally blocked / stationary
        val charCtrl = CharacterController()
        SurfaceRegistry.instance.clear()
        charCtrl.physicsEngine.isGrounded = true
        charCtrl.clearMovementInput()
        charCtrl.behaviourEngine.director.transition(EngineCharacterState.WALKING, co.znxdnd.echotalk.companion.engine.AnimationPriority.MOVEMENT)
        charCtrl.stepFrame(0.016f, SurfaceRegistry.instance)
        assertEquals(EngineCharacterState.IDLE, charCtrl.currentState)
    }

    @Test
    fun `five-finger articulated hands support open, close, grab, sanitize, and studio controls`() {
        val config = CompanionConfig()

        // 1. State-driven 5-finger hand poses across MotionLibrary
        val wavePose = MotionLibrary.evaluate(CharacterState.WAVING, 0.3f, 0.3f, 0, LookTarget.CENTER, config)
        assertEquals(HandPoseType.WAVE, wavePose.rightHand.poseType)
        assertTrue(wavePose.rightHand.openness > 0.8f && wavePose.rightHand.indexCurl < 0.2f)

        val surprisedPose = MotionLibrary.evaluate(CharacterState.SURPRISED, 0.2f, 0.2f, 0, LookTarget.CENTER, config)
        assertEquals(HandPoseType.OPEN, surprisedPose.rightHand.poseType)

        val runPose = MotionLibrary.evaluate(CharacterState.RUNNING, 0.2f, 0.2f, 0, LookTarget.CENTER, config)
        assertEquals(HandPoseType.CLOSED, runPose.leftHand.poseType)
        assertTrue(runPose.leftHand.indexCurl > 0.75f && runPose.leftHand.thumbCurl > 0.7f)

        val climbPose = MotionLibrary.evaluate(CharacterState.CLIMBING, 0.25f, 0.25f, 0, LookTarget.CENTER, config)
        assertEquals(HandPoseType.GRAB, climbPose.rightHand.poseType)
        assertTrue(climbPose.rightHand.grabAmount > 0.7f)

        // Reaching open -> grab clamp modifier
        val reaching = MotionLibrary.applyPlayfulAndInteractionModifiers(
            base = MotionLibrary.evaluate(CharacterState.IDLE, 0.1f, 0.1f, 0, LookTarget.CENTER, config),
            clockSec = 0.5f,
            armReachProgress = 0.55f,
            peekLeanDeg = 0f,
            stretchFactor = 0f,
            isGrabbingActive = false
        )
        assertEquals(HandPoseType.OPEN, reaching.rightHand.poseType)

        val grabbing = MotionLibrary.applyPlayfulAndInteractionModifiers(
            base = MotionLibrary.evaluate(CharacterState.IDLE, 0.1f, 0.1f, 0, LookTarget.CENTER, config),
            clockSec = 0.8f,
            armReachProgress = 0.92f,
            peekLeanDeg = 0f,
            stretchFactor = 0f,
            isGrabbingActive = true
        )
        assertEquals(HandPoseType.GRAB, grabbing.rightHand.poseType)

        // 2. KinematicsSanitizer recovers from NaN/Infinity hand values
        val dirtyHand = HandRigPose(
            openness = Float.NaN,
            thumbCurl = Float.POSITIVE_INFINITY,
            indexCurl = -2f,
            grabAmount = Float.NaN
        )
        val cleanHand = KinematicsSanitizer.sanitizeHand(dirtyHand)
        assertTrue(cleanHand.openness in 0f..1f)
        assertTrue(cleanHand.thumbCurl in 0f..1f)
        assertTrue(cleanHand.indexCurl in 0f..1f)
        assertTrue(cleanHand.grabAmount in 0f..1f)

        // 3. Controller manual toggle & Studio chip UI wiring + enlarged stage verification
        val controller = LivingCompanionController.createForTesting()
        controller.setDisplayMode(CharacterDisplayMode.STANDARD)
        controller.toggleHandOpenClose()
        assertEquals(HandPoseType.OPEN, controller.uiState.value.handPoseOverride)
        controller.toggleHandOpenClose()
        assertEquals(HandPoseType.CLOSED, controller.uiState.value.handPoseOverride)

        composeRule.setContent {
            EchoTalkTheme {
                Box(modifier = Modifier.size(420.dp, 760.dp)) {
                    FloatingLivingCompanionOverlay(
                        controller = controller,
                        isImmersiveScreen = false,
                        isPaused = true,
                        onOpenStudio = {}
                    )
                    CompanionStudioDialog(
                        controller = controller,
                        isPaused = true,
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Verify enlarged stage meets new >= 120.dp size
        composeRule.onNodeWithTag("living_companion_stage").assertWidthIsAtLeast(120.dp)

        // Test all 5-finger Studio chips (scroll vertical section first, then horizontal chip row)
        composeRule.onNodeWithText("Personality Tuning").performScrollTo()
        composeRule.onNodeWithTag("studio_hand_grab").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(HandPoseType.GRAB, controller.uiState.value.handPoseOverride)

        composeRule.onNodeWithTag("studio_hand_open").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(HandPoseType.OPEN, controller.uiState.value.handPoseOverride)

        composeRule.onNodeWithTag("studio_hand_closed").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(HandPoseType.CLOSED, controller.uiState.value.handPoseOverride)

        composeRule.onNodeWithTag("studio_hand_auto").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(null, controller.uiState.value.handPoseOverride)
    }
}
