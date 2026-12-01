package co.znxdnd.echotalk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.companion.animation.CharacterAnimationManager
import co.znxdnd.echotalk.companion.animation.FacialExpressionController
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.awareness.AttentionPriority
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.EnvironmentAwarenessController
import co.znxdnd.echotalk.companion.awareness.GazeController
import co.znxdnd.echotalk.companion.behaviour.CharacterPersonalityState
import co.znxdnd.echotalk.companion.behaviour.CuriosityEvaluator
import co.znxdnd.echotalk.companion.behaviour.IdleBehaviourScheduler
import co.znxdnd.echotalk.companion.behaviour.InteractionSelector
import co.znxdnd.echotalk.companion.behaviour.PersonalityProfile
import co.znxdnd.echotalk.companion.behaviour.PlayActivity
import co.znxdnd.echotalk.companion.behaviour.PlayBehaviourController
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.EmotionBlender
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionController
import co.znxdnd.echotalk.companion.engine.EmotionTriggerContext
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.ContactState
import co.znxdnd.echotalk.companion.interaction.ElasticInteractionController
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionForce
import co.znxdnd.echotalk.companion.interaction.InteractionPhysicsProfile
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.renderer.CharacterCanvas
import co.znxdnd.echotalk.ui.components.BottomNavBar
import co.znxdnd.echotalk.ui.components.NavTab
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LivingCharacterEmotionInteractionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setUp() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
        ElasticInteractionController.instance.clear()
        InteractionPriorityManager.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
        ElasticInteractionController.instance.clear()
        InteractionPriorityManager.instance.clear()
    }

    @Test
    fun `emotion_controller_blends_smoothly_and_coordinates_facial_plus_body_language`() {
        val emotionCtrl = EmotionController()
        emotionCtrl.setBaselineEmotion(EmotionCategory.CALMNESS)
        val initial = emotionCtrl.currentProfile

        val trigger = emotionCtrl.processTrigger(EmotionTriggerContext("pull_success"))
        assertNotNull(trigger)
        assertEquals(EmotionCategory.EXCITEMENT, emotionCtrl.currentEmotion)

        // First tiny step should interpolate smoothly (not jump straight to full excitement)
        val midStep = emotionCtrl.step(0.016f)
        val target = EmotionBlender.profileFor(EmotionCategory.EXCITEMENT, trigger!!.intensity)
        assertTrue(midStep.mouthShape > initial.mouthShape)
        assertTrue(midStep.mouthShape < target.mouthShape)

        // After settling, coordinated body posture (arm gesture & lean) should reflect excitement
        repeat(40) { emotionCtrl.step(0.016f) }
        val settled = emotionCtrl.currentProfile
        assertTrue("Excited emotion should raise playful arm gesture", abs(settled.armGestureDeg) > 10f)
        assertTrue("Excited emotion should open/perk mouth smile", settled.mouthShape > 0.7f)

        // Verify FacialExpressionController connects EmotionController smoothly
        val facialCtrl = FacialExpressionController(CompanionConfig())
        facialCtrl.emotionController.setEmotion(EmotionCategory.CURIOSITY, intensity = 0.85f, holdDurationSec = 2f)
        val facialResult = facialCtrl.step(0.05f, CharacterState.LOOKING_AROUND, isMotionReduced = false)
        assertTrue(facialResult.emotionProfile.headTiltDeg != 0f)
    }

    @Test
    fun `environment_awareness_and_gaze_controller_track_new_moving_and_vanishing_ui`() {
        val surfaces = SurfaceRegistry()
        val interactives = InteractiveElementRegistry()
        val priority = InteractionPriorityManager()
        val awareness = EnvironmentAwarenessController()
        val gaze = GazeController()

        surfaces.registerSurface(
            SurfaceData(
                id = "floor_card",
                bounds = Rect(80f, 500f, 320f, 540f),
                material = SurfaceMaterial.WALKABLE_BAR
            )
        )
        interactives.registerElement(
            InteractiveElementData(
                elementId = "new_chip",
                bounds = Rect(240f, 440f, 340f, 480f),
                isInteractive = true,
                isSafeForAutonomousPlay = true
            )
        )

        val snap1 = awareness.evaluateEnvironment(
            characterX = 160f,
            characterY = 500f,
            currentSupport = surfaces.getSurfaceAtPoint(160f, 520f),
            surfaceRegistry = surfaces,
            interactiveRegistry = interactives,
            priorityManager = priority
        )
        assertEquals("new_chip", snap1.latestAppearedElementId)
        assertEquals("new_ui_element", snap1.suggestedAttentionTarget?.reason)

        // Submit target to GazeController and step frames -> smooth gaze toward element right of character
        assertTrue(gaze.submitTarget(snap1.suggestedAttentionTarget!!))
        repeat(20) { gaze.step(0.02f, 160f, 440f) }
        assertTrue("Gaze should look toward chip to the right", gaze.currentOutput.eyeLookX > 0.1f)
        assertTrue("Head should turn subtly toward target", gaze.currentOutput.headTurnRatio > 0.05f)

        // Low priority idle shift is ignored during cooldown lock so character doesn't twitch
        assertFalse(
            gaze.submitTarget(
                AttentionTarget(
                    id = "other_ambient",
                    worldPoint = Offset(10f, 440f),
                    priority = AttentionPriority.AMBIENT_IDLE,
                    reason = "ambient"
                )
            )
        )

        // Element moving generates ElementMoved event & UI_MOVEMENT focus
        interactives.registerElement(
            InteractiveElementData(
                elementId = "new_chip",
                bounds = Rect(240f, 360f, 340f, 400f),
                isInteractive = true,
                isSafeForAutonomousPlay = true
            )
        )
        val snapMoved = awareness.evaluateEnvironment(160f, 500f, null, false, surfaces, interactives, priority)
        assertTrue("Moved UI element delta must be captured", snapMoved.movingElements.isNotEmpty())
        assertEquals("ui_moving", snapMoved.suggestedAttentionTarget?.reason)

        // Disappearing element triggers LOST_SUPPORT_ALERT awareness
        interactives.unregisterElement("new_chip")
        val snapRemoved = awareness.evaluateEnvironment(160f, 500f, null, false, surfaces, interactives, priority)
        assertEquals("new_chip", snapRemoved.latestDisappearedElementId)
        assertEquals(AttentionPriority.LOST_SUPPORT_ALERT, snapRemoved.suggestedAttentionTarget?.priority)
    }

    @Test
    fun `ui_interaction_controller_approaches_reaches_progressively_pulls_bottom_bar_and_releases_elastically`() {
        val surfaces = SurfaceRegistry()
        val interactives = InteractiveElementRegistry()
        val elastic = ElasticInteractionController()
        val priority = InteractionPriorityManager()
        val uiCtrl = UIInteractionController(elasticController = elastic, priorityManager = priority)
        val body = co.znxdnd.echotalk.companion.rig.CollisionBody()

        val barRect = Rect(120f, 640f, 370f, 698f)
        surfaces.registerSurface(
            SurfaceData(
                id = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                bounds = barRect,
                material = SurfaceMaterial.WALKABLE_BAR
            )
        )
        interactives.registerElement(
            InteractiveElementData(
                elementId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                bounds = barRect,
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isExpandable = true,
                isSittable = true,
                anchors = listOf(
                    InteractionAnchor("pull_r", AnchorRole.PULL_HANDLE, normalizedX = 0.94f, normalizedY = 0.35f)
                ),
                responseType = InteractiveResponseType.EXPAND_BAR,
                physicsProfile = InteractionPhysicsProfile(
                    springStiffness = 120f,
                    springDamping = 16f,
                    maxPullDisplacementPx = 92f
                ),
                isSafeForAutonomousPlay = true
            )
        )

        assertTrue(
            uiCtrl.startPullInteraction(
                elementId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                preferredAnchorRole = AnchorRole.PULL_HANDLE,
                pullDirectionX = 1f,
                durationSec = 0.9f,
                interactiveRegistry = interactives
            )
        )
        assertEquals(ContactState.APPROACHING, uiCtrl.motionState.phase)

        // Character starts far left (180f) from right pull handle (355f) -> walks toward bar first
        var charX = 180f
        val charY = 640f
        var sawApproaching = false
        var sawGradualReach = false
        var sawPulling = false
        var peakExpansion = 0f

        repeat(150) {
            val state = uiCtrl.step(
                dtSec = 0.016f,
                characterX = charX,
                characterY = charY,
                characterVelocityX = 95f,
                body = body,
                surfaceRegistry = surfaces,
                interactiveRegistry = interactives
            )
            charX += state.desiredMoveX * 140f * 0.016f
            if (state.phase == ContactState.APPROACHING) sawApproaching = true
            if (state.phase == ContactState.REACHING_HAND && state.armReachProgress in 0.06f..0.95f) {
                sawGradualReach = true
            }
            if (state.phase == ContactState.PULLING_ACTIVE) {
                sawPulling = true
                assertTrue("Counterbalance lean should oppose pull", state.counterbalanceLeanDeg < 0f)
                assertNotNull("Active grab constraint must exist while pulling", state.activeGrab)
                peakExpansion = maxOf(peakExpansion, elastic.barPullProgress.value)
            }
        }

        assertTrue("Character must physically approach bar before grabbing", sawApproaching)
        assertTrue("Arm must extend gradually instead of teleporting", sawGradualReach)
        assertTrue("Pull phase must engage spring physics", sawPulling)
        assertTrue("Elastic pull should noticeably expand bottom bar progress ($peakExpansion)", peakExpansion > 0.45f)

        // Step through elastic release -> returns cleanly back to rest (0f)
        repeat(110) {
            uiCtrl.step(0.016f, charX, charY, 0f, body, surfaces, interactives)
        }
        assertEquals(0f, elastic.barPullProgress.value, 0.03f)
        assertEquals(0f, elastic.barDisplacementPx.value, 1.5f)
    }

    @Test
    fun `user_priority_immediately_cancels_companion_pull_and_unsafe_elements_are_never_triggered`() {
        val interactives = InteractiveElementRegistry()
        val elastic = ElasticInteractionController()
        val priority = InteractionPriorityManager()
        val uiCtrl = UIInteractionController(elasticController = elastic, priorityManager = priority)
        val body = co.znxdnd.echotalk.companion.rig.CollisionBody()

        // Unsafe destructive button (e.g. Delete Account) must never appear in safe play or be interacted with
        var unsafeTriggered = false
        interactives.registerElement(
            InteractiveElementData(
                elementId = "delete_account_btn",
                bounds = Rect(100f, 300f, 220f, 348f),
                isInteractive = true,
                isPullable = true,
                responseType = InteractiveResponseType.SAFE_TOGGLE,
                isSafeForAutonomousPlay = false,
                onSafeTap = { unsafeTriggered = true }
            )
        )
        assertTrue(interactives.getSafeInteractiveElements().isEmpty())
        assertFalse(
            uiCtrl.startPullInteraction("delete_account_btn", interactiveRegistry = interactives)
        )
        assertFalse("Destructive / unsafe UI must never be triggered autonomously", unsafeTriggered)

        // Safe expandable bar pull yields immediately when user touches it
        val barRect = Rect(100f, 600f, 300f, 658f)
        interactives.registerElement(
            InteractiveElementData(
                elementId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                bounds = barRect,
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isExpandable = true,
                anchors = listOf(InteractionAnchor("h", AnchorRole.PULL_HANDLE, 0.9f, 0.3f)),
                isSafeForAutonomousPlay = true
            )
        )
        assertTrue(
            uiCtrl.startPullInteraction(
                ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                interactiveRegistry = interactives
            )
        )
        repeat(35) {
            uiCtrl.step(0.016f, 280f, 600f, 50f, body, interactiveRegistry = interactives)
        }
        assertTrue(elastic.barPullProgress.value > 0f)

        // User touches bottom bar -> immediate cancellation & yield
        priority.notifyUserTouchedElement(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID)
        val yieldedState = uiCtrl.step(0.016f, 280f, 600f, 0f, body, interactiveRegistry = interactives)
        assertEquals(ContactState.CANCELLED_BY_USER, yieldedState.phase)
        assertFalse(elastic.getState(ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID).isHeldByCompanion)
    }

    @Test
    fun `play_behaviour_and_personality_state_provide_variety_and_retain_continuity`() {
        val personalityState = CharacterPersonalityState.create(null)
        val evaluator = CuriosityEvaluator()
        val selector = InteractionSelector()
        val scheduler = IdleBehaviourScheduler(minIntervalSec = 0.2f, maxIntervalSec = 0.25f)
        val playCtrl = PlayBehaviourController(personalityState, evaluator, selector, scheduler)
        val uiCtrl = UIInteractionController()
        val priority = InteractionPriorityManager()
        val interactives = InteractiveElementRegistry()

        interactives.registerElement(
            InteractiveElementData(
                elementId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID,
                bounds = Rect(80f, 620f, 340f, 678f),
                isInteractive = true,
                isGrabbable = true,
                isPullable = true,
                isExpandable = true,
                isSittable = true,
                anchors = listOf(
                    InteractionAnchor("p", AnchorRole.PULL_HANDLE, 0.94f, 0.3f),
                    InteractionAnchor("c", AnchorRole.PEEK_CORNER, 0.1f, 0.0f)
                ),
                isSafeForAutonomousPlay = true,
                onSafeTap = {}
            )
        )
        val snapshot = EnvironmentAwarenessController().evaluateEnvironment(
            characterX = 200f,
            characterY = 620f,
            currentSupport = null,
            interactiveRegistry = interactives,
            priorityManager = priority
        )

        var clockMs = 1_000L
        repeat(16) {
            repeat(80) {
                clockMs += 16L
                playCtrl.step(
                    dtSec = 0.016f,
                    characterX = 200f,
                    characterY = 620f,
                    isGrounded = true,
                    snapshot = snapshot,
                    uiInteractionController = uiCtrl,
                    priorityManager = priority,
                    interactiveRegistry = interactives,
                    nowMs = clockMs
                )
            }
            clockMs += 6_000L
        }

        val distinctNonCalm = personalityState.recentActivitiesSnapshot().filter { it != PlayActivity.CALM_IDLE }.toSet()
        assertTrue("Companion should choose varied playful activities rather than looping one", distinctNonCalm.size >= 2)
        assertTrue(personalityState.totalPlayInteractions >= 2)
    }

    @Test
    fun `bottom_nav_bar_expands_on_elastic_pull_and_character_canvas_reports_collider_contacts`() {
        var reportedContact: ContactResult? = null
        var reportedBodyRect: Rect? = null
        val manager = CharacterAnimationManager()
        val controller = CharacterController()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                EchoTalkTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        CharacterCanvas(
                            animationManager = manager,
                            controller = controller,
                            onColliderContact = { rect, contact ->
                                reportedBodyRect = rect
                                reportedContact = contact
                            }
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .size(width = 400.dp, height = 86.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            BottomNavBar(
                                activeTab = NavTab.DISCOVER,
                                onTabSelected = {},
                                currentUser = null
                            )
                        }
                    }
                }
            }
            repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
            composeRule.onNodeWithTag("floating_bottom_nav_bar").assertIsDisplayed()
            val compactWidth = composeRule.onNodeWithTag("floating_bottom_nav_bar").getUnclippedBoundsInRoot().let {
                it.right - it.left
            }

            // Explicit CharacterCollider evaluation inside CharacterCanvas ran & returned contact/bounds
            assertNotNull("CharacterCanvas must invoke CharacterCollider bounds tracking", reportedBodyRect)
            assertNotNull("CharacterCanvas must invoke CharacterCollider contact reporting", reportedContact)

            // Apply elastic pull force on the registered BottomNavBar element
            val barId = ElasticInteractionController.BOTTOM_NAV_BAR_ELEMENT_ID
            repeat(18) {
                ElasticInteractionController.instance.applyForce(
                    elementId = barId,
                    force = InteractionForce(forceX = 9600f, forceY = 0f),
                    dtSec = 0.016f,
                    profile = InteractionPhysicsProfile(springStiffness = 120f, springDamping = 16f, maxPullDisplacementPx = 92f)
                )
            }
            repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
            val expandedWidth = composeRule.onNodeWithTag("floating_bottom_nav_bar").getUnclippedBoundsInRoot().let {
                it.right - it.left
            }
            assertTrue(
                "Companion elastic pull must visibly widen BottomNavBar (compact=$compactWidth -> expanded=$expandedWidth)",
                expandedWidth > compactWidth + 20.dp
            )

            // User touch immediately overrides & releases autonomous pull
            composeRule.onNodeWithTag("floating_bottom_nav_bar").performTouchInput { down(center); up() }
            assertFalse(InteractionPriorityManager.instance.isAutonomousInteractionAllowed(barId))
            assertFalse(ElasticInteractionController.instance.getState(barId).isHeldByCompanion)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `living_companion_controller_and_motion_library_coordinate_sitting_leg_swing_and_arm_reach`() {
        val sitting = MotionLibrary.evaluate(
            state = co.znxdnd.echotalk.companion.model.CharacterState.SITTING,
            stateElapsedSec = 0.4f,
            totalClockSec = 0.4f,
            variant = 0,
            lookTarget = LookTarget.CENTER,
            config = CompanionConfig()
        )
        val stretched = MotionLibrary.applyPlayfulAndInteractionModifiers(
            base = sitting,
            clockSec = 0.4f,
            armReachProgress = 0.7f,
            reachRightHand = true,
            counterbalanceLeanDeg = -10f,
            stretchFactor = 0.8f,
            peekLeanDeg = 12f,
            legSwingBoost = 1.0f,
            emotionHeadTiltDeg = 6f,
            emotionBodyLeanDeg = 3f,
            emotionArmGestureDeg = -8f,
            gazeTurnRatio = 0.25f,
            gazeNodDeg = 4f,
            gazeHeadTiltDeg = 3f
        )
        assertTrue("Reaching modifier must rotate reaching right arm", stretched.rightArm.upperDeg < sitting.rightArm.upperDeg)
        assertTrue("Head tilt should reflect combined gaze/emotion tilt", stretched.headTiltDeg > sitting.headTiltDeg)

        val living = LivingCompanionController.createForTesting()
        living.updateViewportMetrics(400f, 800f, 92f)
        assertTrue(living.requestState(co.znxdnd.echotalk.companion.model.CharacterState.SITTING))
        repeat(10) {
            living.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false)
        }
        assertEquals(co.znxdnd.echotalk.companion.model.CharacterState.SITTING, living.uiState.value.currentState)
        assertTrue(living.characterPartHeadTiltOrPosePresent(living))
    }

    private fun LivingCompanionController.characterPartHeadTiltOrPosePresent(ctrl: LivingCompanionController): Boolean {
        return ctrl.poseState.value.leftLeg.upperDeg <= -20f && CharacterRig.PART_HEAD.isNotBlank()
    }
}
