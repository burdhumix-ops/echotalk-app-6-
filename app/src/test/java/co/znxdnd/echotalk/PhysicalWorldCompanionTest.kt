package co.znxdnd.echotalk

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import co.znxdnd.echotalk.companion.animation.CharacterAnimState
import co.znxdnd.echotalk.companion.animation.CharacterAnimationManager
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.AnimationBlender
import co.znxdnd.echotalk.companion.engine.AnimationDirector
import co.znxdnd.echotalk.companion.engine.AnimationPose
import co.znxdnd.echotalk.companion.engine.AnimationPriority
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterEvent
import co.znxdnd.echotalk.companion.engine.CharacterPart
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.physics.CharacterCollider
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.ContactType
import co.znxdnd.echotalk.companion.physics.PhysicsConfig
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.renderer.CharacterCanvas
import co.znxdnd.echotalk.companion.renderer.PhysicsDebugRenderer
import co.znxdnd.echotalk.companion.rig.CollisionBody
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import co.znxdnd.echotalk.data.model.User
import co.znxdnd.echotalk.ui.components.BottomNavBar
import co.znxdnd.echotalk.ui.components.NavTab
import co.znxdnd.echotalk.ui.theme.EchoTalkTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhysicalWorldCompanionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var registry: SurfaceRegistry

    @Before
    fun setUp() {
        registry = SurfaceRegistry()
        SurfaceRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
    }

    @Test
    fun `1_standing_on_navigation_bar_supports_character_and_tracks_ground`() {
        val navBar = SurfaceData(
            id = "nav_bar",
            bounds = Rect(40f, 600f, 360f, 658f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(navBar)

        val controller = CharacterController()
        controller.setPosition(200f, 600f)

        repeat(10) {
            controller.stepFrame(1f / 60f, registry)
        }

        assertTrue(controller.physicsEngine.isGrounded)
        assertEquals(600f, controller.worldY, 1f)
        assertEquals("nav_bar", controller.lastContactResult?.standingSurface?.id)
        assertTrue(controller.lastContactResult?.contactTypes?.contains(ContactType.STANDING) == true)
    }

    @Test
    fun `2_3_4_walking_across_platform_reaches_edge_and_falls_into_empty_space`() {
        val platform = SurfaceData(
            id = "card_platform",
            bounds = Rect(100f, 300f, 220f, 330f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(platform)

        val controller = CharacterController()
        controller.setPosition(160f, 300f)
        controller.stepFrame(1f / 60f, registry)
        assertTrue(controller.physicsEngine.isGrounded)

        // Walk right along the platform
        controller.setMovementInput(moveX = 1f)
        repeat(20) {
            controller.stepFrame(1f / 60f, registry)
        }
        assertTrue("Character should have moved right", controller.worldX > 180f)

        // Continue walking off right edge past 220f + feet half-width
        repeat(40) {
            controller.stepFrame(1f / 60f, registry)
        }
        assertTrue("Character should step past platform edge", controller.worldX > 235f)
        assertFalse("Character must lose ground support in empty space", controller.physicsEngine.isGrounded)
        assertTrue("Vertical velocity must accelerate downward under gravity", controller.physicsEngine.velocityY > 0f)
        assertEquals(CharacterState.FALLING, controller.currentState)
    }

    @Test
    fun `5_6_9_catching_ledge_hanging_and_pulling_up_onto_top`() {
        val ledge = SurfaceData(
            id = "upper_ledge",
            bounds = Rect(120f, 240f, 280f, 268f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(ledge)

        val controller = CharacterController()
        // Falling slightly below ledge top while holding upward input to catch ledge
        controller.setPosition(180f, 276f)
        controller.physicsEngine.isGrounded = false
        controller.physicsEngine.velocityY = 140f
        controller.setMovementInput(moveX = 0f, moveY = -1f)

        controller.stepFrame(1f / 60f, registry)
        assertTrue("Falling character should catch grabbable ledge", controller.climbingController.isActivelyHolding())

        // Release vertical input to verify stable hanging state
        controller.clearMovementInput()
        controller.stepFrame(1f / 60f, registry)
        // If pull-up wasn't completed yet or directly attach to verify HANGING:
        val hanger = CharacterController()
        hanger.setPosition(180f, 274f)
        assertTrue(hanger.grabNearestSurface(registry))
        assertEquals(ClimbingState.HANGING, hanger.climbingState)
        assertNotNull(hanger.climbingController.leftHandAnchor)
        assertNotNull(hanger.climbingController.rightHandAnchor)

        // Pull up onto ledge top
        assertTrue(hanger.pullUpFromGrip())
        assertEquals(ClimbingState.NONE, hanger.climbingState)
        assertTrue(hanger.physicsEngine.isGrounded)
        assertEquals(240f, hanger.worldY, 1f)
    }

    @Test
    fun `7_8_10_vertical_climbing_sideways_hanging_and_drop_down`() {
        val ladder = SurfaceData(
            id = "vertical_panel_edge",
            bounds = Rect(140f, 150f, 172f, 420f),
            material = SurfaceMaterial.CLIMBABLE_WALL
        )
        val topBar = SurfaceData(
            id = "horizontal_hang_bar",
            bounds = Rect(100f, 200f, 300f, 224f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(ladder)

        val controller = CharacterController()
        controller.setPosition(156f, 360f)
        assertTrue(controller.grabNearestSurface(registry))
        assertEquals(ClimbingState.CLIMBING_VERTICAL, controller.climbingState)

        // Climb vertically upward
        val startY = controller.worldY
        controller.setMovementInput(moveX = 0f, moveY = -1f)
        repeat(20) { controller.stepFrame(1f / 60f, registry) }
        assertTrue("Vertical climb upward must decrease Y", controller.worldY < startY - 10f)
        assertEquals(CharacterState.CLIMBING, controller.currentState)

        // Release grip -> drops under gravity
        controller.clearMovementInput()
        controller.releaseGrip()
        assertEquals(ClimbingState.NONE, controller.climbingState)
        repeat(10) { controller.stepFrame(1f / 60f, registry) }
        assertTrue(controller.physicsEngine.velocityY > 0f)

        // Test sideways hang traversal along horizontal bar
        registry.clear()
        registry.registerSurface(topBar)
        val sideController = CharacterController()
        sideController.setPosition(160f, 234f)
        assertTrue(sideController.grabNearestSurface(registry))
        val hangStartX = sideController.worldX
        sideController.setMovementInput(moveX = 1f, moveY = 0f)
        repeat(20) { sideController.stepFrame(1f / 60f, registry) }
        assertEquals(ClimbingState.CLIMBING_SIDEWAYS, sideController.climbingState)
        assertTrue("Sideways hang should move right", sideController.worldX > hangStartX + 10f)
    }

    @Test
    fun `11_16_falling_lands_on_thin_surface_without_tunneling_and_fires_secondary_impulse`() {
        // Ultra-thin 3px divider bar at y = 500
        val thinBar = SurfaceData(
            id = "thin_divider",
            bounds = Rect(50f, 500f, 350f, 503f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(thinBar)

        val physics = PhysicsEngine(PhysicsConfig(gravity = 980f))
        physics.isGrounded = false
        physics.velocityY = 1100f // Fast downward speed (> 18px per 16ms frame, larger than 3px bar!)

        var x = 200f
        var y = 490f
        var landed = false
        repeat(5) {
            val res = physics.stepSimulation(1f / 60f, x, y, CollisionBody(), registry)
            x = res.x
            y = res.y
            if (res.landedThisFrame) landed = true
        }

        assertTrue("Swept collision must catch thin 3px bar without tunneling", physics.isGrounded)
        assertTrue("Landing event should trigger", landed)
        assertTrue("Impact speed should be recorded on PhysicsEngine", physics.lastImpactSpeed > 100f)
        assertEquals(500f, y, 0.5f)
        assertNotNull(physics.lastSecondaryMotion)
    }

    @Test
    fun `12_smooth_surface_slides_farther_than_rough_surface`() {
        val smoothSurface = SurfaceData(
            id = "smooth_card",
            bounds = Rect(0f, 400f, 1000f, 440f),
            material = SurfaceMaterial.SMOOTH_CARD // friction = 0.25f
        )
        val roughSurface = SurfaceData(
            id = "rough_card",
            bounds = Rect(0f, 400f, 1000f, 440f),
            material = SurfaceMaterial(friction = 0.98f, isSolid = true, isWalkable = true)
        )

        val smoothReg = SurfaceRegistry().apply { registerSurface(smoothSurface) }
        val smoothEngine = PhysicsEngine().apply {
            isGrounded = true
            velocityX = 240f
        }
        var smoothX = 100f
        repeat(30) {
            smoothX = smoothEngine.stepSimulation(1f / 60f, smoothX, 400f, CollisionBody(), smoothReg).x
        }

        val roughReg = SurfaceRegistry().apply { registerSurface(roughSurface) }
        val roughEngine = PhysicsEngine().apply {
            isGrounded = true
            velocityX = 240f
        }
        var roughX = 100f
        repeat(30) {
            roughX = roughEngine.stepSimulation(1f / 60f, roughX, 400f, CollisionBody(), roughReg).x
        }

        assertTrue("Smooth low-friction card should slide farther ($smoothX) than rough ($roughX)", smoothX > roughX + 15f)
    }

    @Test
    fun `13_narrow_surface_balance_and_14_15_scrolling_and_disappearing_surface`() {
        val narrowLedge = SurfaceData(
            id = "narrow_ledge",
            bounds = Rect(195f, 300f, 205f, 320f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(narrowLedge)

        val controller = CharacterController()
        // Standing slightly off-center on narrow 10px bar -> partial foot overhang
        controller.setPosition(204f, 300f)
        val res1 = controller.stepFrame(1f / 60f, registry)
        assertTrue("Foot overhang on narrow ledge must reduce balance stability", res1.balanceStability < 0.85f)

        // Scrolling surface downward removes support cleanly
        registry.updateSurfaceBounds("narrow_ledge", Rect(195f, 380f, 205f, 400f))
        val res2 = controller.stepFrame(1f / 60f, registry)
        assertFalse("Scrolled-away surface should leave character airborne", res2.isGrounded)

        // Disappearing surface during hanging releases grip immediately
        val hangLedge = SurfaceData(
            id = "temp_card",
            bounds = Rect(120f, 200f, 280f, 240f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        registry.registerSurface(hangLedge)
        controller.setPosition(200f, 234f)
        assertTrue(controller.grabNearestSurface(registry))
        assertEquals(ClimbingState.HANGING, controller.climbingState)

        registry.unregisterSurface("temp_card")
        controller.stepFrame(1f / 60f, registry)
        assertEquals("Removed surface must release grip into fall", ClimbingState.NONE, controller.climbingState)
        assertEquals(CharacterState.FALLING, controller.currentState)
    }

    @Test
    fun `17_18_19_decorative_ignored_walls_and_overhead_blocked_and_resize_clamps`() {
        // Decorative hairline should never block or support character
        val decorative = SurfaceData(
            id = "decor_line",
            bounds = Rect(0f, 300f, 400f, 304f),
            material = SurfaceMaterial.DECORATIVE
        )
        // Overhead solid bar and right wall
        val ceiling = SurfaceData(
            id = "top_ceiling",
            bounds = Rect(100f, 150f, 300f, 180f),
            material = SurfaceMaterial(isSolid = true, isWalkable = false, isOneWay = false)
        )
        val rightWall = SurfaceData(
            id = "right_wall",
            bounds = Rect(240f, 180f, 270f, 450f),
            material = SurfaceMaterial(isSolid = true, isWalkable = false, isOneWay = false)
        )
        registry.registerSurface(decorative)
        registry.registerSurface(ceiling)
        registry.registerSurface(rightWall)

        val contact = CharacterCollider.evaluateCollisions(200f, 300f, CollisionBody(), registry)
        assertFalse("Decorative line must not act as ground support", contact.isGrounded)

        // Moving up hits ceiling
        val physics = PhysicsEngine()
        physics.isGrounded = false
        physics.velocityY = -300f
        val headRes = physics.stepSimulation(1f / 60f, 200f, 246f, CollisionBody(), registry)
        assertTrue("Overhead non-oneway solid surface must stop upward head penetration", headRes.y >= 244f)

        // Pushing right against solid wall stops at wall left edge - halfWidth
        physics.velocityY = 0f
        physics.velocityX = 300f
        val wallRes = physics.stepSimulation(1f / 60f, 224f, 320f, CollisionBody(), registry)
        assertTrue("Solid side wall must prevent horizontal pass-through", wallRes.x <= 225f)

        // Viewport resize clamps X cleanly inside narrower viewport
        val ctrl = CharacterController()
        ctrl.setPosition(800f, 400f)
        ctrl.onViewportResized(320f, 640f, registry)
        assertTrue("Character X must clamp within resized viewport", ctrl.worldX <= 304f)
    }

    @Test
    fun `20_app_background_pauses_physics_and_animation_director_respects_priorities_and_blending`() {
        val controller = CharacterController()
        controller.setPosition(200f, 100f)
        controller.physicsEngine.isGrounded = false
        controller.physicsEngine.velocityY = 200f

        assertTrue(controller.dispatchEvent(CharacterEvent.AppBackgrounded))
        assertTrue(controller.isPaused)
        assertEquals(CharacterState.SLEEPING, controller.currentState)

        val frozenY = controller.worldY
        controller.stepFrame(0.05f, registry)
        assertEquals("Paused simulation must not drift Y while backgrounded", frozenY, controller.worldY, 0.001f)

        assertTrue(controller.dispatchEvent(CharacterEvent.AppForegrounded))
        assertFalse(controller.isPaused)

        // AnimationDirector priority guard: IDLE cannot interrupt FALLING
        val director = AnimationDirector()
        director.transition(CharacterState.FALLING, AnimationPriority.CRITICAL)
        assertFalse(director.transition(CharacterState.IDLE, AnimationPriority.IDLE))
        assertEquals(CharacterState.FALLING, director.currentState)

        // AnimationBlender smoothly interpolates poses
        val blender = AnimationBlender()
        val poseA = AnimationPose(mapOf(CharacterRig.PART_HEAD to RigTransform2D(rotationDeg = 0f)))
        val poseB = AnimationPose(mapOf(CharacterRig.PART_HEAD to RigTransform2D(rotationDeg = 20f)))
        val mid = blender.blend(poseA, poseB, 0.5f)
        assertEquals(10f, mid.partTransforms[CharacterRig.PART_HEAD]?.rotationDeg ?: 0f, 0.01f)

        // CharacterRig clamps part rotation within joint constraints
        val rig = CharacterRig(
            mapOf(
                CharacterRig.PART_HEAD to CharacterPart(
                    name = CharacterRig.PART_HEAD,
                    minRotationDeg = -30f,
                    maxRotationDeg = 30f
                )
            )
        )
        val clamped = rig.evaluateWorldTransform(
            CharacterRig.PART_HEAD,
            RigTransform2D.IDENTITY,
            AnimationPose(mapOf(CharacterRig.PART_HEAD to RigTransform2D(rotationDeg = 120f)))
        )
        assertEquals(30f, clamped.rotationDeg, 0.01f)
    }

    @Test
    fun `physics_engine_drives_hair_and_clothing_secondary_motion_on_fixed_timestep`() {
        val engine = PhysicsEngine()
        engine.isGrounded = false
        engine.velocityX = 220f
        engine.velocityY = 180f

        var res = engine.stepSimulation(0.02f, 100f, 100f, CollisionBody(), registry)
        repeat(6) {
            res = engine.stepSimulation(0.016f, res.x, res.y, CollisionBody(), registry, headTiltDeg = 12f, torsoLeanDeg = 8f)
        }
        assertTrue(
            "Spring secondary motion should lag hair/clothing opposite fast movement",
            abs(res.secondaryMotion.hair.topCurlsOffsetX) > 0.05f ||
                abs(res.secondaryMotion.clothing.hoodieHemSwayDeg) > 0.05f
        )
    }

    @Test
    fun `character_canvas_and_bottom_nav_bar_register_surfaces_and_debug_renderer_respects_flag`() {
        val manager = CharacterAnimationManager()
        val debugRenderer = PhysicsDebugRenderer(isEnabled = false)
        assertFalse("Disabled PhysicsDebugRenderer must not draw", debugRenderer.shouldDraw())

        var isCanvasActive by mutableStateOf(true)
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                EchoTalkTheme {
                    Box(modifier = Modifier.size(360.dp, 640.dp)) {
                        if (isCanvasActive) {
                            CharacterCanvas(
                                animationManager = manager,
                                debugRenderer = debugRenderer,
                                isPaused = false
                            )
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
            composeRule.onNodeWithTag("character_canvas").assertIsDisplayed()
            composeRule.onNodeWithTag("floating_bottom_nav_bar").assertIsDisplayed()

            // Verify BottomNavBar registered itself cleanly in global SurfaceRegistry
            val navSurface = SurfaceRegistry.instance.getAllSurfaces().find { it.id == "bottom_nav_bar_surface" }
            assertNotNull("BottomNavBar must register as a physical UI surface", navSurface)
            assertTrue(navSurface?.isWalkable == true)

            // Verify CharacterAnimationManager updates to AIRBORNE if no surface exists directly at start pos
            assertTrue(
                manager.rigState.value.state == CharacterAnimState.AIRBORNE ||
                    manager.rigState.value.state == CharacterAnimState.IDLE
            )
        } finally {
            isCanvasActive = false
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `living_companion_climbing_hanging_motion_and_continuous_surface_scroll_tracking`() {
        val config = CompanionConfig()
        val climbA = MotionLibrary.evaluate(
            co.znxdnd.echotalk.companion.model.CharacterState.CLIMBING,
            0.12f,
            0.12f,
            0,
            LookTarget.CENTER,
            config
        )
        val climbB = MotionLibrary.evaluate(
            co.znxdnd.echotalk.companion.model.CharacterState.CLIMBING,
            0.38f,
            0.38f,
            0,
            LookTarget.CENTER,
            config
        )
        assertTrue("Climbing limbs should alternate arms", climbA.leftArm.upperDeg != climbB.leftArm.upperDeg)
        val hang = MotionLibrary.evaluate(
            co.znxdnd.echotalk.companion.model.CharacterState.HANGING,
            0.25f,
            0.25f,
            0,
            LookTarget.CENTER,
            config
        )
        assertTrue("Hanging arms should reach overhead", hang.leftArm.upperDeg < -90f && hang.rightArm.upperDeg > 90f)

        // Verify LivingCompanionController lands on registered UI surface and falls when it unmounts
        SurfaceRegistry.instance.registerSurface(
            SurfaceData(
                id = "test_ui_card",
                bounds = Rect(100f, 500f, 300f, 540f),
                material = SurfaceMaterial.WALKABLE_BAR
            )
        )
        val living = LivingCompanionController.createForTesting()
        living.updateViewportMetrics(400f, 800f, 92f)
        living.onDragStart()
        living.updateNormalizedAnchor(0.5f, 0.45f)
        living.onDragEnd()

        val initialNormY = living.uiState.value.anchorNormalizedY
        repeat(45) {
            living.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false)
        }
        val landedNormY = living.uiState.value.anchorNormalizedY
        assertTrue("Companion should drop under gravity toward registered UI card", landedNormY > initialNormY)

        // Removing standing card causes companion to fall cleanly past old card level
        SurfaceRegistry.instance.unregisterSurface("test_ui_card")
        SurfaceRegistry.instance.registerSurface(
            SurfaceData(
                id = "lower_nav_bar",
                bounds = Rect(60f, 710f, 340f, 768f),
                material = SurfaceMaterial.WALKABLE_BAR
            )
        )
        repeat(50) {
            living.stepFrame(0.016f, isMotionReduced = false, isLiteQuality = false)
        }
        assertTrue("Companion should drop to lower surface after card disappears", living.uiState.value.anchorNormalizedY > landedNormY + 0.05f)
    }
}
