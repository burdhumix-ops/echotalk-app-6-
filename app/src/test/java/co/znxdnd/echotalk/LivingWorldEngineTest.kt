package co.znxdnd.echotalk

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.test.core.app.ApplicationProvider
import co.znxdnd.echotalk.companion.awareness.AttentionPriority
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.EnvironmentAwarenessController
import co.znxdnd.echotalk.companion.awareness.EnvironmentSnapshot
import co.znxdnd.echotalk.companion.awareness.EnvironmentalAdaptationController
import co.znxdnd.echotalk.companion.interaction.InterfaceChangeEvent
import co.znxdnd.echotalk.companion.awareness.TouchAwarenessController
import co.znxdnd.echotalk.companion.awareness.TouchEventData
import co.znxdnd.echotalk.companion.awareness.TouchInteractionType
import co.znxdnd.echotalk.companion.awareness.TouchPosition
import co.znxdnd.echotalk.companion.awareness.TouchReactionOutput
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.behaviour.BehaviourContext
import co.znxdnd.echotalk.companion.behaviour.PersonalityEngine
import co.znxdnd.echotalk.companion.behaviour.PersonalityProfile
import co.znxdnd.echotalk.companion.behaviour.PersonalityTrait
import co.znxdnd.echotalk.companion.controller.CompanionAnimationStateMachine
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.ActivityState
import co.znxdnd.echotalk.companion.engine.AnimationPose
import co.znxdnd.echotalk.companion.engine.AnimationRecoveryController
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.CharacterState as EngineCharacterState
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionEvent
import co.znxdnd.echotalk.companion.engine.EmotionalContinuityEngine
import co.znxdnd.echotalk.companion.engine.MoodState
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.ElasticInteractionController
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractionDiscoveryEngine
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementData
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.OpportunityKind
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.ObjectPhysicsProfile
import co.znxdnd.echotalk.companion.physics.ObjectRegistry
import co.znxdnd.echotalk.companion.physics.PhysicalObject
import co.znxdnd.echotalk.companion.physics.PhysicalObjectSystem
import co.znxdnd.echotalk.companion.physics.PhysicalObjectType
import co.znxdnd.echotalk.companion.physics.PhysicsConfig
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.RecoveryAction
import co.znxdnd.echotalk.companion.physics.SafetyWatchdog
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import co.znxdnd.echotalk.companion.world.ActivityScheduler
import co.znxdnd.echotalk.companion.world.ActivitySelector
import co.znxdnd.echotalk.companion.world.EnvironmentContext
import co.znxdnd.echotalk.companion.world.LivingWorldEngine
import co.znxdnd.echotalk.companion.world.MovementStyle
import co.znxdnd.echotalk.companion.world.RoutineProfile
import co.znxdnd.echotalk.companion.world.UniqueDecisionEngine
import kotlin.math.abs
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LivingWorldEngineTest {

    @Before
    fun setUp() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
        ElasticInteractionController.instance.clear()
        InteractionPriorityManager.instance.clear()
        ObjectRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
        InteractiveElementRegistry.instance.clear()
        ElasticInteractionController.instance.clear()
        InteractionPriorityManager.instance.clear()
        ObjectRegistry.instance.clear()
    }

    private fun registerInteractiveSurface(
        id: String,
        rect: Rect,
        isPullable: Boolean = true,
        isGrabbable: Boolean = true,
        isSittable: Boolean = true
    ) {
        SurfaceRegistry.instance.registerSurface(
            SurfaceData(
                id = id,
                bounds = rect,
                material = SurfaceMaterial.INTERACTIVE_CARD,
                shape = SurfaceShape.RECTANGLE
            )
        )
        InteractiveElementRegistry.instance.registerElement(
            InteractiveElementData(
                elementId = id,
                bounds = rect,
                isInteractive = true,
                isGrabbable = isGrabbable,
                isPullable = isPullable,
                isSittable = isSittable,
                anchors = listOf(
                    InteractionAnchor("${id}_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                    InteractionAnchor("${id}_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                    InteractionAnchor("${id}_peek", AnchorRole.PEEK_CORNER, 0.88f, 0f),
                    InteractionAnchor("${id}_pull", AnchorRole.PULL_HANDLE, 0.84f, 0f)
                ),
                responseType = InteractiveResponseType.ELASTIC_NUDGE,
                isSafeForAutonomousPlay = true
            )
        )
    }

    @Test
    fun `living_world_engine_switches_autonomously_and_avoids_immediate_repeats`() {
        val floor = SurfaceData("floor", Rect(0f, 600f, 420f, 660f), SurfaceMaterial.WALKABLE_BAR)
        SurfaceRegistry.instance.registerSurface(floor)
        registerInteractiveSurface("discover_profile_card_u1", Rect(40f, 480f, 360f, 590f))

        val controller = CharacterController()
        controller.onViewportResized(420f, 800f, SurfaceRegistry.instance)
        controller.setPosition(200f, 600f)

        val observed = mutableListOf<ActivityState>()
        repeat(240) {
            controller.stepFrame(0.05f, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
            val act = controller.lastWorldState.currentActivity
            if (observed.lastOrNull() != act) {
                observed += act
            }
        }

        assertTrue("Expected autonomous routine activity transitions, got $observed", observed.size >= 2)
        val scheduler = ActivityScheduler()
        scheduler.recordStarted(ActivityState.EXPLORING, cooldownMs = 6_000L, nowMs = 1_000L)
        assertTrue(scheduler.isCoolingDown(ActivityState.EXPLORING, nowMs = 2_000L))
        assertFalse(scheduler.isCoolingDown(ActivityState.EXPLORING, nowMs = 8_000L))
        assertTrue(scheduler.repetitionPenalty(ActivityState.EXPLORING) < scheduler.repetitionPenalty(ActivityState.SITTING))
    }

    @Test
    fun `physical_objects_obey_gravity_collide_with_surfaces_and_respond_to_push_pull_pickup_drop_and_tap`() {
        val floor = SurfaceData("card_platform", Rect(40f, 520f, 380f, 560f), SurfaceMaterial.INTERACTIVE_CARD)
        SurfaceRegistry.instance.registerSurface(floor)

        val objectSystem = PhysicalObjectSystem()
        val physics = PhysicsEngine(PhysicsConfig())
        val ball = PhysicalObject(
            id = "test_ball",
            type = PhysicalObjectType.BOUNCING_BALL,
            x = 180f,
            y = 320f,
            physicsProfile = ObjectPhysicsProfile(
                mass = 0.8f,
                friction = 0.25f,
                restitution = 0.72f,
                canBePickedUp = true,
                canRoll = true
            )
        )
        objectSystem.registry.registerObject(ball)

        repeat(260) {
            objectSystem.step(
                dtSec = 0.016f,
                viewportWidth = 420f,
                viewportHeight = 800f,
                characterX = 120f,
                characterY = 520f,
                facingRight = true,
                physicsEngine = physics,
                surfaceRegistry = SurfaceRegistry.instance,
                spawnDefaultsIfEmpty = false
            )
        }
        assertTrue("Ball should fall and settle onto platform surface under gravity", ball.y >= floor.bounds.top - 2f)
        assertEquals("card_platform", ball.supportSurfaceId)

        // Push & bounce
        assertTrue(objectSystem.interactionController.pushObject(ball, pushImpulseX = 160f, liftImpulseY = -120f))
        assertTrue(abs(ball.vx) > 50f)

        // Tap impulse near ball
        ball.vx = 0f
        ball.vy = 0f
        ball.y = floor.bounds.top
        val tapped = objectSystem.handleUserTapNearObject(Offset(ball.x - 10f, ball.y - 10f))
        assertNotNull(tapped)
        assertTrue(ball.vx > 0f)

        // Pull, pickup, sync carry, and drop
        assertTrue(objectSystem.interactionController.pullObjectToward(ball, characterX = 120f))
        ball.x = 140f
        ball.y = 520f
        assertTrue(objectSystem.interactionController.pickUpObject(ball, characterX = 120f, characterY = 520f))
        assertTrue(ball.isHeldByCharacter)
        objectSystem.interactionController.syncHeldObjectWithCharacter(objectSystem.registry, 210f, 520f, true)
        assertEquals(230f, ball.x, 0.5f)
        val dropped = objectSystem.interactionController.dropHeldObject(objectSystem.registry)
        assertNotNull(dropped)
        assertFalse(ball.isHeldByCharacter)
    }

    @Test
    fun `touch_awareness_triggers_gaze_personal_space_dodge_curiosity_on_repeated_taps_and_user_priority`() {
        val priorityMgr = InteractionPriorityManager()
        val touchController = TouchAwarenessController(priorityManager = priorityMgr)

        val nearReaction = touchController.onPointerEvent(
            TouchEventData(TouchInteractionType.PRESS, TouchPosition(240f, 480f), timestampMs = 1_000L),
            characterX = 200f,
            characterY = 500f
        )
        assertNotNull(nearReaction.attentionTarget)
        assertTrue(nearReaction.dodgeMoveX != 0f)
        assertFalse(priorityMgr.isAutonomousInteractionAllowed(nowMs = 1_200L))

        touchController.onPointerEvent(
            TouchEventData(TouchInteractionType.TAP, TouchPosition(260f, 480f), timestampMs = 1_400L),
            characterX = 200f,
            characterY = 500f
        )
        val thirdReaction = touchController.onPointerEvent(
            TouchEventData(TouchInteractionType.TAP, TouchPosition(265f, 480f), timestampMs = 1_800L),
            characterX = 200f,
            characterY = 500f
        )
        assertEquals(EmotionCategory.CURIOSITY, thirdReaction.suggestedEmotion)
        assertTrue(thirdReaction.repeatedNearbyCount >= 3)
    }

    @Test
    fun `emotional_continuity_persists_in_behaviour_context_across_screen_navigation_and_rest_decay`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val emotionEngine = EmotionalContinuityEngine()
        val elevated = emotionEngine.recordEvent(
            EmotionEvent("pull_success", EmotionCategory.EXCITEMENT, intensity = 0.9f, timestampMs = 2_000L)
        )
        assertTrue(elevated.valence > 0.3f)

        val behaviourCtx = BehaviourContext.create(context)
        behaviourCtx.updateRuntimeState(
            activity = ActivityState.PLAYING_OBJECT,
            moodState = elevated,
            activeScreenId = "dms"
        )
        behaviourCtx.persistIfNeeded(force = true, nowMs = 10_000L)

        val reloadedCtx = BehaviourContext.create(context)
        assertEquals(ActivityState.PLAYING_OBJECT, reloadedCtx.snapshot.currentActivity)
        assertEquals(elevated.valence, reloadedCtx.snapshot.moodState.valence, 0.02f)

        var decayed = elevated
        repeat(40) {
            decayed = emotionEngine.stepDecay(0.5f)
        }
        assertTrue("Valence should settle smoothly toward rest baseline", decayed.valence < elevated.valence)
    }

    @Test
    fun `personality_engine_modifies_routine_selection_weights_for_curious_vs_calm_companion`() {
        val floor = SurfaceData("bar", Rect(0f, 620f, 420f, 660f), SurfaceMaterial.WALKABLE_BAR)
        SurfaceRegistry.instance.registerSurface(floor)
        registerInteractiveSurface("discover_profile_card_u1", Rect(40f, 500f, 360f, 600f))

        val curiousPref = PersonalityEngine(
            PersonalityProfile(curiosity = 0.98f, playfulness = 0.95f, calmness = 0.1f, activityLevel = 0.95f)
        )
        val calmPref = PersonalityEngine(
            PersonalityProfile(curiosity = 0.1f, playfulness = 0.15f, calmness = 0.98f, activityLevel = 0.15f)
        )

        assertTrue(curiousPref.preference.preferredExplorationWeight > calmPref.preference.preferredExplorationWeight)
        assertTrue(curiousPref.preference.preferredUiInteractionWeight > calmPref.preference.preferredUiInteractionWeight)
        assertTrue(calmPref.preference.preferredRestWeight > curiousPref.preference.preferredRestWeight)

        val selectorCurious = ActivitySelector(Random(42))
        val selectorCalm = ActivitySelector(Random(42))
        val discovery = InteractionDiscoveryEngine()
        val opps = discovery.discoverOpportunities(200f, 620f, InteractiveElementRegistry.instance, SurfaceRegistry.instance)
        val aware = EnvironmentalAdaptationController().evaluateAdaptation(
            200f, 620f, 420f, 800f, EnvironmentSnapshot(), SurfaceRegistry.instance
        )

        val baseCtx = EnvironmentContext(
            characterX = 200f,
            characterY = 620f,
            viewportWidth = 420f,
            viewportHeight = 800f,
            isGrounded = true,
            climbingState = ClimbingState.NONE,
            currentSupport = floor,
            snapshot = EnvironmentSnapshot(),
            surfaceAwareness = aware,
            opportunities = opps,
            nearbyObjects = emptyList(),
            touchReaction = TouchReactionOutput(),
            moodState = MoodState(),
            personalityPreference = curiousPref.preference,
            userHasPriority = false
        )

        var curiousActiveCount = 0
        var calmRestCount = 0
        val routine = RoutineProfile()
        repeat(30) {
            val c1 = selectorCurious.selectNext(baseCtx, routine, ActivityScheduler(), 0.9f, 0f)
            if (c1.activity == ActivityState.INTERACTING_UI ||
                c1.activity == ActivityState.EXPLORING ||
                c1.activity == ActivityState.MOVING_TO_LOCATION
            ) {
                curiousActiveCount++
            }
            val c2 = selectorCalm.selectNext(
                baseCtx.copy(personalityPreference = calmPref.preference),
                routine,
                ActivityScheduler(),
                0.35f,
                0f
            )
            if (c2.activity == ActivityState.RESTING ||
                c2.activity == ActivityState.SITTING ||
                c2.activity == ActivityState.IDLE
            ) {
                calmRestCount++
            }
        }
        assertTrue("Curious personality should favor active exploration/UI", curiousActiveCount >= 18)
        assertTrue("Calm low-energy personality should favor resting/sitting", calmRestCount >= 12)
    }

    @Test
    fun `environmental_adaptation_relocates_when_supporting_surface_vanishes`() {
        val disappearingCard = SurfaceData("profile_main_card_surface", Rect(60f, 380f, 300f, 520f), SurfaceMaterial.INTERACTIVE_CARD)
        val bottomBar = SurfaceData("bottom_nav_bar", Rect(0f, 700f, 420f, 780f), SurfaceMaterial.WALKABLE_BAR)
        SurfaceRegistry.instance.registerSurface(disappearingCard)
        SurfaceRegistry.instance.registerSurface(bottomBar)

        val awarenessCtrl = EnvironmentAwarenessController()
        awarenessCtrl.evaluateEnvironment(180f, 380f, disappearingCard, false, SurfaceRegistry.instance)

        SurfaceRegistry.instance.unregisterSurface("profile_main_card_surface")
        val snapAfter = awarenessCtrl.evaluateEnvironment(
            characterX = 180f,
            characterY = 380f,
            currentSupport = null,
            lostSupportThisFrame = true,
            surfaceRegistry = SurfaceRegistry.instance
        )

        val adapter = EnvironmentalAdaptationController()
        val result = adapter.evaluateAdaptation(
            characterX = 180f,
            characterY = 380f,
            viewportWidth = 420f,
            viewportHeight = 800f,
            snapshot = snapAfter,
            surfaceRegistry = SurfaceRegistry.instance,
            events = listOf(InterfaceChangeEvent.ElementDisappeared("profile_main_card_surface", disappearingCard.bounds))
        )
        assertNotNull("Safe relocation spot on bottom bar should be suggested", adapter.suggestedRelocationSpot)
        assertTrue(result.walkablePlatforms.any { it.id == "bottom_nav_bar" })
    }

    @Test
    fun `animation_recovery_smoothly_recovers_after_user_interruption`() {
        val recovery = AnimationRecoveryController()
        val extremePose = AnimationPose(
            partTransforms = mapOf(
                CharacterRig.PART_RIGHT_ARM to RigTransform2D(rotationDeg = -95f),
                CharacterRig.PART_TORSO to RigTransform2D(rotationDeg = 18f)
            )
        )
        val calmPose = AnimationPose(
            partTransforms = mapOf(
                CharacterRig.PART_RIGHT_ARM to RigTransform2D(rotationDeg = 0f),
                CharacterRig.PART_TORSO to RigTransform2D(rotationDeg = 0f)
            )
        )
        recovery.beginRecovery(extremePose)
        assertTrue(recovery.isRecovering())
        val mid = recovery.stepRecovery(calmPose, 0.08f)
        val midArm = mid.partTransforms[CharacterRig.PART_RIGHT_ARM]?.rotationDeg ?: 0f
        assertTrue("Arm rotation should smoothly blend from -95 toward 0", midArm < -5f && midArm > -95f)
        repeat(10) { recovery.stepRecovery(calmPose, 0.05f) }
        assertFalse(recovery.isRecovering())
    }

    @Test
    fun `character_can_stand_grab_climb_and_interact_with_profile_cards_dm_box_and_text_bubbles`() {
        // 1. Profile card (Discover / Profile)
        registerInteractiveSurface("discover_profile_card_u1", Rect(30f, 340f, 360f, 520f))
        // 2. DM text bubble
        registerInteractiveSurface("dm_text_bubble_m1", Rect(110f, 540f, 370f, 610f))
        // 3. DM input box
        registerInteractiveSurface("dm_box_input_surface", Rect(40f, 680f, 380f, 735f))

        val discovery = InteractionDiscoveryEngine()
        val profileOpps = discovery.discoverOpportunities(190f, 340f)
        assertTrue(profileOpps.any { it.targetId == "discover_profile_card_u1" && it.kind == OpportunityKind.STAND_ON_ELEMENT })
        assertTrue(profileOpps.any { it.targetId == "discover_profile_card_u1" && it.kind == OpportunityKind.GRAB_UI_EDGE })
        assertTrue(profileOpps.any { it.targetId == "discover_profile_card_u1" && it.kind == OpportunityKind.SAFE_UI_NUDGE })

        // Verify falling & standing stably on Profile Card top edge
        val ctrl = CharacterController()
        ctrl.onViewportResized(420f, 800f, SurfaceRegistry.instance)
        ctrl.setPosition(190f, 310f)
        repeat(35) {
            ctrl.stepFrame(0.016f, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        }
        assertTrue("Character should stand stably on Profile Card top edge", ctrl.physicsEngine.isGrounded)
        assertEquals("discover_profile_card_u1", ctrl.physicsEngine.standingSurface?.id)

        // Verify grabbing & climbing DM Box edge
        ctrl.setPosition(85f, 708f)
        assertTrue("Character should be able to grab DM Box edge", ctrl.grabNearestSurface(SurfaceRegistry.instance))
        assertEquals("dm_box_input_surface", ctrl.climbingController.activeGripSurface?.id)
        assertTrue("Character should be able to pull up onto DM Box", ctrl.pullUpFromGrip())
        assertTrue(ctrl.physicsEngine.isGrounded)

        // Verify interacting/pulling Text Bubble edge via UIInteractionController
        val uiCtrl = UIInteractionController()
        val pulled = uiCtrl.startPullInteraction(
            elementId = "dm_text_bubble_m1",
            preferredAnchorRole = AnchorRole.PEEK_CORNER,
            pullDirectionX = 1f,
            durationSec = 1.0f,
            interactiveRegistry = InteractiveElementRegistry.instance
        )
        assertTrue("Character should successfully grab/nudge DM text bubble", pulled)
        val motion = uiCtrl.step(0.04f, 320f, 540f, 0f, ctrl.collisionBody, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        assertTrue("Expected arm reach toward DM text bubble anchor", motion.armReachProgress > 0f)
        val afterReach = uiCtrl.step(0.04f, 320f, 540f, 0f, ctrl.collisionBody, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        assertTrue("Arm reach should advance toward DM text bubble", afterReach.armReachProgress > motion.armReachProgress)
    }

    @Test
    fun `living_companion_controller_supports_viewport_physics_and_personality_without_remote_sync`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val profileCardRect = Rect(40f, 460f, 360f, 620f)
        registerInteractiveSurface("profile_main_card_surface", profileCardRect)

        val controller = LivingCompanionController.getInstance(context)
        controller.setPersonalityTrait(PersonalityTrait.CURIOSITY, 0.92f)
        controller.updateViewportMetrics(400f, 800f, 92f)

        val attention = controller.attentionController.prioritizeAndLook(
            candidates = listOf(
                AttentionTarget("dm_bubble", Offset(300f, 300f), AttentionPriority.INTERACTIVE_DISCOVERY, "bubble", 1f)
            ),
            dtSec = 0.016f,
            characterX = 200f,
            characterHeadY = 420f
        )
        assertTrue(abs(attention.headTurnRatio) > 0f)

        controller.onAppBackgrounded()
        assertEquals(ActivityState.IDLE, controller.livingWorldEngine.state.currentActivity)
        controller.onAppForegrounded()
    }

    @Test
    fun `expanded_movements_evaluate_smoothly_and_support_hop_glide_wall_slide_and_ledge_vault`() {
        val expandedStates = listOf(
            CharacterState.HOPPING,
            CharacterState.SLIDING,
            CharacterState.TIPTOEING,
            CharacterState.STRETCHING,
            CharacterState.PEEKING,
            CharacterState.TWIRLING,
            CharacterState.BALANCING,
            CharacterState.GLIDING
        )
        val cfg = CompanionConfig()
        expandedStates.forEach { st ->
            val pose = MotionLibrary.evaluate(
                state = st,
                stateElapsedSec = 0.25f,
                totalClockSec = 1.4f,
                variant = 2,
                lookTarget = LookTarget.LEFT,
                config = cfg
            )
            val sanitized = KinematicsSanitizer.sanitizePose(pose.toCharacterRigPose())
            assertTrue("State $st rootX must be finite", sanitized.rootX.isFinite())
            assertTrue("State $st rootY must be finite", sanitized.rootY.isFinite())
        }

        // Verify jump crouch-to-airborne boundary has no abrupt discontinuity
        val preLaunch = MotionLibrary.evaluate(CharacterState.JUMPING, stateElapsedSec = 0.27f * 1.15f, totalClockSec = 0.3f, variant = 0, lookTarget = LookTarget.CENTER, config = cfg)
        val postLaunch = MotionLibrary.evaluate(CharacterState.JUMPING, stateElapsedSec = 0.29f * 1.15f, totalClockSec = 0.32f, variant = 0, lookTarget = LookTarget.CENTER, config = cfg)
        assertTrue(
            "Jump launch rootY should transition smoothly without a snap jump",
            abs(postLaunch.rootY - preLaunch.rootY) < 4.5f
        )

        // Verify CharacterController ballistic hop, ledge vault & wall slide physics
        val highShelf = SurfaceData("high_shelf", Rect(60f, 360f, 340f, 410f), SurfaceMaterial.INTERACTIVE_CARD)
        val floor = SurfaceData("main_floor", Rect(0f, 520f, 420f, 580f), SurfaceMaterial.WALKABLE_BAR)
        SurfaceRegistry.instance.registerSurface(highShelf)
        SurfaceRegistry.instance.registerSurface(floor)
        val ctrl = CharacterController()
        ctrl.onViewportResized(420f, 820f, SurfaceRegistry.instance)
        ctrl.setPosition(180f, 520f)
        ctrl.stepFrame(0.016f, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        assertTrue(ctrl.hopTo(targetX = 290f, targetY = 360f))
        assertEquals(EngineCharacterState.HOPPING, ctrl.currentState)
        assertTrue(ctrl.physicsEngine.velocityY < 0f)

        // Ledge vault candidate detection near low card edge
        ctrl.setPosition(48f, 386f)
        val vaultTarget = ctrl.climbingController.attemptLedgeVault(ctrl.worldX, ctrl.worldY, 1f, ctrl.collisionBody, SurfaceRegistry.instance)
        assertNotNull("Character should detect vaultable card top edge", vaultTarget)
        assertEquals("high_shelf", vaultTarget?.id)

        // Wall slide along climbable vertical edge
        ctrl.physicsEngine.isGrounded = false
        assertTrue(ctrl.climbingController.startWallSlide(highShelf, characterX = 60f, characterY = 390f))
        assertEquals(ClimbingState.WALL_SLIDING, ctrl.climbingController.state)
    }

    @Test
    fun `unique_decision_engine_prevents_repetition_and_rotates_ui_targets_and_styles`() {
        registerInteractiveSurface("discover_profile_card_1", Rect(24f, 220f, 360f, 350f))
        registerInteractiveSurface("dm_text_bubble_2", Rect(90f, 410f, 370f, 480f))
        registerInteractiveSurface("dm_input_box_3", Rect(24f, 540f, 380f, 610f))
        registerInteractiveSurface("expandable_bottom_bar", Rect(0f, 700f, 420f, 780f))

        val selector = ActivitySelector(Random(42))
        val scheduler = ActivityScheduler()
        val discovery = InteractionDiscoveryEngine()
        val envAwareness = EnvironmentAwarenessController()
        val snap = envAwareness.evaluateEnvironment(180f, 690f, null, false, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        val opps = discovery.discoverOpportunities(180f, 690f)
        val ctx = EnvironmentContext(
            characterX = 180f,
            characterY = 690f,
            viewportWidth = 420f,
            viewportHeight = 820f,
            isGrounded = true,
            climbingState = ClimbingState.NONE,
            currentSupport = null,
            snapshot = snap,
            surfaceAwareness = EnvironmentalAdaptationController().evaluateAdaptation(180f, 690f, 420f, 820f, snap, SurfaceRegistry.instance),
            opportunities = opps,
            nearbyObjects = emptyList(),
            touchReaction = TouchReactionOutput(),
            moodState = MoodState(),
            personalityPreference = PersonalityEngine().preference,
            userHasPriority = false
        )

        val chosenTargets = mutableSetOf<String>()
        val chosenStyles = mutableSetOf<MovementStyle>()
        var consecutiveStyleRepeats = 0
        var prevStyle: MovementStyle? = null

        var now = 1_000L
        repeat(16) {
            val pick = selector.selectNext(ctx, RoutineProfile(), scheduler, energyLevel = 0.85f, inactiveSec = 1f, nowMs = now)
            val style = selector.uniqueDecision.pickUniqueMovementStyle(
                activity = pick.activity,
                energyLevel = 0.85f,
                isLowFrictionSurface = false,
                balanceStability = 0.65f,
                hasNearbyEdge = true,
                travelDistPx = 140f
            )
            if (prevStyle == style) consecutiveStyleRepeats++
            prevStyle = style
            chosenStyles += style
            pick.opportunity?.targetId?.let { chosenTargets += it }
            selector.uniqueDecision.recordDecision(
                activity = pick.activity,
                movementStyle = style,
                targetId = pick.opportunity?.targetId,
                targetPoint = pick.targetPoint,
                viewportW = 420f,
                viewportH = 820f,
                nowMs = now
            )
            scheduler.recordStarted(pick.activity, cooldownMs = 2_000L, nowMs = now)
            now += 2_200L
        }

        assertTrue("Expected multiple unique movement styles chosen across 16 steps, got $chosenStyles", chosenStyles.size >= 3)
        assertEquals("UniqueDecisionEngine should avoid consecutive duplicate styles", 0, consecutiveStyleRepeats)
        if (chosenTargets.isNotEmpty()) {
            assertTrue("Expected companion to visit multiple unique UI targets, got $chosenTargets", chosenTargets.size >= 2)
        }

        val engine = UniqueDecisionEngine(Random(7))
        val tapReactions = (0 until 12).map { engine.pickUniqueTapReaction(7) }
        assertTrue(tapReactions.distinct().size >= 4)
        for (i in 1 until tapReactions.size) {
            assertFalse("Tap reactions should never repeat back-to-back", tapReactions[i] == tapReactions[i - 1])
        }
    }

    @Test
    fun `safety_systems_prevent_and_recover_from_nan_invalid_surfaces_timeouts_and_stalls`() {
        // 1. SurfaceRegistry rejects non-finite or degenerate rectangles
        SurfaceRegistry.instance.registerSurface(
            SurfaceData("nan_surface", Rect(Float.NaN, 100f, 200f, 140f), SurfaceMaterial.INTERACTIVE_CARD)
        )
        assertTrue(SurfaceRegistry.instance.getAllSurfaces().isEmpty())

        // 2. KinematicsSanitizer guards NaN/Infinity pose values
        val dirtyPose = CharacterRigPose(rootX = Float.NaN, rootY = Float.POSITIVE_INFINITY, groundShadowScale = Float.NaN)
        val cleanPose = KinematicsSanitizer.sanitizePose(dirtyPose)
        assertTrue(cleanPose.rootX.isFinite() && cleanPose.rootY.isFinite() && cleanPose.groundShadowScale >= 0.35f)

        // 3. UIInteractionController aborts stalled unreachable UI approach cleanly after timeout
        registerInteractiveSurface("far_ui_card", Rect(2600f, 200f, 2900f, 260f))
        val uiCtrl = UIInteractionController()
        val ctrl = CharacterController()
        uiCtrl.startPullInteraction("far_ui_card", AnchorRole.PULL_HANDLE, 1f, 1.2f, InteractiveElementRegistry.instance)
        repeat(100) {
            uiCtrl.step(0.045f, 40f, 220f, 0f, ctrl.collisionBody, SurfaceRegistry.instance, InteractiveElementRegistry.instance)
        }
        assertEquals("approach_timeout", uiCtrl.lastFailureReason)

        // 4. SafetyWatchdog recovers from NaN kinematics, wall stalls, and prolonged freefall
        SurfaceRegistry.instance.clear()
        val floor = SurfaceData("safe_floor", Rect(0f, 700f, 420f, 760f), SurfaceMaterial.WALKABLE_BAR)
        SurfaceRegistry.instance.registerSurface(floor)
        val watchdog = SafetyWatchdog()

        val nanRecovery = watchdog.evaluate(0.016f, Float.NaN, 300f, 420f, 800f, 0.5f, true, false, SurfaceRegistry.instance)
        assertEquals(RecoveryAction.RESET_NON_FINITE_KINEMATICS, nanRecovery.action)
        assertNotNull(nanRecovery.suggestedSafePoint)

        // Wall stuck detection while driving right without progress
        var stuckAssessment = watchdog.evaluate(0.045f, 120f, 700f, 420f, 800f, 0.8f, true, false, SurfaceRegistry.instance)
        repeat(24) {
            if (stuckAssessment.action == RecoveryAction.NONE) {
                stuckAssessment = watchdog.evaluate(0.045f, 120f, 700f, 420f, 800f, 0.8f, true, false, SurfaceRegistry.instance)
            }
        }
        assertEquals(RecoveryAction.HOP_OVER_OBSTACLE, stuckAssessment.action)

        // Prolonged freefall recovery
        var fallAssessment = watchdog.evaluate(0.045f, 200f, 200f, 420f, 800f, 0f, false, false, SurfaceRegistry.instance)
        repeat(60) {
            if (fallAssessment.action == RecoveryAction.NONE) {
                fallAssessment = watchdog.evaluate(0.045f, 200f, 220f, 420f, 800f, 0f, false, false, SurfaceRegistry.instance)
            }
        }
        assertEquals(RecoveryAction.GLIDE_TO_SAFE_SUPPORT, fallAssessment.action)

        // CharacterController self-heals injected NaN position cleanly
        ctrl.setPosition(Float.NaN, Float.NaN)
        assertTrue(ctrl.worldX.isFinite() && ctrl.worldY.isFinite())

        // CompanionAnimationStateMachine handles NaN dt gracefully
        val fsm = CompanionAnimationStateMachine()
        val res = fsm.step(Float.NaN, 1f, 0L, isVisible = true)
        assertTrue(res.pose.rootX.isFinite() && res.pose.rootY.isFinite())
    }
}

private fun co.znxdnd.echotalk.companion.animation.PrimaryMotionFrame.toCharacterRigPose(): CharacterRigPose =
    CharacterRigPose(
        rootX = rootX,
        rootY = rootY,
        rootTiltDeg = rootTiltDeg,
        squashX = squashX,
        stretchY = stretchY,
        groundShadowScale = groundShadowScale,
        groundShadowAlpha = groundShadowAlpha,
        pelvisY = pelvisY,
        torsoLeanDeg = torsoLeanDeg,
        torsoTwistX = torsoTwistX,
        breathChestScaleY = breathChestScaleY,
        shoulderBounceY = shoulderBounceY,
        leftArm = leftArm,
        rightArm = rightArm,
        leftLeg = leftLeg,
        rightLeg = rightLeg,
        headOffsetX = headOffsetX,
        headOffsetY = headOffsetY,
        headTiltDeg = headTiltDeg,
        headNodDeg = headNodDeg,
        headTurnRatio = headTurnRatio,
        eyeLookX = eyeLookX,
        eyeLookY = eyeLookY
    )
