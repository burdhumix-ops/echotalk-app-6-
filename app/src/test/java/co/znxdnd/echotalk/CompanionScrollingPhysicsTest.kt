package co.znxdnd.echotalk

import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.MoodState
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.FastFlingResultType
import co.znxdnd.echotalk.companion.physics.FrictionGripOutcome
import co.znxdnd.echotalk.companion.physics.PhysicalPostureMode
import co.znxdnd.echotalk.companion.physics.PhysicsConfig
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.ScrollAdaptationController
import co.znxdnd.echotalk.companion.physics.ScrollPhysicsMath
import co.znxdnd.echotalk.companion.physics.ScrollReactionAction
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceMotion
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CompanionScrollingPhysicsTest {

    @Before
    fun setUp() {
        SurfaceRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
    }

    @Test
    fun `01_surface_velocity_and_moving_platform_carry_standing_hanging_and_leaning`() {
        val dt = 1f / 60f
        val prevRect = Rect(40f, 300f, 320f, 340f)
        val nextRect = Rect(42f, 297f, 322f, 337f) // vx = +120 px/s, vy = -180 px/s
        val motion = ScrollPhysicsMath.computeSurfaceMotion(prevRect, nextRect, 0f, 0f, dt)
        assertEquals(120f, motion.vx, 1.5f)
        assertEquals(-180f, motion.vy, 1.5f)
        assertTrue(motion.ax.isFinite() && motion.ay.isFinite())

        // A. Standing carry: moving platform carries companion horizontally & vertically instead of sliding away
        val standRegistry = SurfaceRegistry()
        var platform = SurfaceData("scroll_card", Rect(60f, 400f, 300f, 450f), SurfaceMaterial.WALKABLE_BAR)
        standRegistry.registerSurface(platform)
        val standPhysics = PhysicsEngine(PhysicsConfig())
        standPhysics.syncWorldPosition(180f, 400f)
        var sx = 180f
        var sy = 400f
        // Settle onto platform
        var out = standPhysics.stepSimulation(dt, sx, sy, CollisionBody(), standRegistry)
        sx = out.x
        sy = out.y
        assertTrue(out.isGrounded)

        // Smooth gentle scroll: +2 px/frame X, -2.5 px/frame Y (~120, -150 px/s) for 20 frames
        for (i in 1..20) {
            platform = platform.copy(bounds = platform.bounds.translate(2f, -2.5f))
            standRegistry.updateSurfaceBounds(platform.id, platform.bounds)
            out = standPhysics.stepSimulation(dt, sx, sy, CollisionBody(), standRegistry)
            sx = out.x
            sy = out.y
        }
        assertTrue("Companion should stay grounded on smoothly scrolling card", out.isGrounded)
        assertEquals("Companion Y should ride up with the scrolling surface", platform.bounds.top, sy, 3.0f)
        assertTrue("Companion X should advance with carried surface (sx=$sx)", sx > 205f)

        // B. Hanging carry: surface moving downward/sideways carries hanging companion + hand anchors
        val hangRegistry = SurfaceRegistry()
        var bar = SurfaceData("hang_bar", Rect(80f, 200f, 280f, 224f), SurfaceMaterial.INTERACTIVE_CARD)
        hangRegistry.registerSurface(bar)
        val climbCtrl = ClimbingController()
        climbCtrl.attachGrip(bar, 180f, 234f)
        val hangPhysics = PhysicsEngine(PhysicsConfig())
        hangPhysics.syncWorldPosition(180f, 234f)
        hangPhysics.isGrounded = false
        var hx = 180f
        var hy = 234f
        for (i in 1..15) {
            bar = bar.copy(bounds = bar.bounds.translate(1.5f, 2.0f))
            hangRegistry.updateSurfaceBounds(bar.id, bar.bounds)
            val hOut = hangPhysics.stepSimulation(dt, hx, hy, CollisionBody(), hangRegistry, climbingController = climbCtrl)
            hx = hOut.x
            hy = hOut.y
        }
        assertTrue("Hanging companion should still hold grip", climbCtrl.isActivelyHolding())
        assertTrue("Hanging X should follow moving bar (hx=$hx)", hx > 195f)
        assertTrue("Hanging Y should follow moving bar (hy=$hy)", hy > 252f)

        // C. Leaning carry: leaning against a vertically/horizontally moving surface transfers velocity
        val leanRegistry = SurfaceRegistry()
        val floor = SurfaceData("ground", Rect(0f, 500f, 400f, 560f), SurfaceMaterial.WALKABLE_BAR)
        var wall = SurfaceData("moving_wall", Rect(240f, 340f, 320f, 490f), SurfaceMaterial.CLIMBABLE_WALL)
        leanRegistry.registerSurface(floor)
        leanRegistry.registerSurface(wall)
        val leanPhysics = PhysicsEngine(PhysicsConfig())
        leanPhysics.syncWorldPosition(190f, 490f)
        leanPhysics.isGrounded = false // Leaning/airborne contact test
        var lx = 190f
        var ly = 490f
        for (i in 1..12) {
            wall = wall.copy(bounds = wall.bounds.translate(0f, -3.0f))
            leanRegistry.updateSurfaceBounds(wall.id, wall.bounds)
            val lOut = leanPhysics.stepSimulation(
                dtSec = dt,
                currentX = lx,
                currentY = ly,
                body = CollisionBody(),
                registry = leanRegistry,
                leaningSurfaceId = wall.id
            )
            lx = lOut.x
            ly = lOut.y
        }
        assertTrue("Leaning onto upward-moving surface should lift Y above gravity baseline (ly=$ly)", ly < 530f)
    }

    @Test
    fun `02_static_friction_slip_stumble_tumble_and_thrown_off_behavior`() {
        // Gentle acceleration stays within static friction -> HOLD_FOOTING
        val holdRes = ScrollPhysicsMath.evaluateStaticFriction(
            surfaceMotion = SurfaceMotion(vx = 90f, vy = 0f, ax = 220f, ay = 0f),
            material = SurfaceMaterial.WALKABLE_BAR,
            massKg = 1.0f,
            staminaRatio = 1.0f
        )
        assertEquals(FrictionGripOutcome.HOLD_FOOTING, holdRes.outcome)
        assertEquals(1.0f, holdRes.carryFactorX, 0.01f)

        // Smooth low-friction glass/card slips earlier than high-friction walkable bar at same acceleration
        val moderateAccel = SurfaceMotion(vx = 280f, vy = 0f, ax = 480f, ay = 0f)
        val barOnModerate = ScrollPhysicsMath.evaluateStaticFriction(moderateAccel, SurfaceMaterial.WALKABLE_BAR)
        val smoothOnModerate = ScrollPhysicsMath.evaluateStaticFriction(moderateAccel, SurfaceMaterial.SMOOTH_CARD)
        assertEquals(FrictionGripOutcome.HOLD_FOOTING, barOnModerate.outcome)
        assertTrue("Smooth low-friction card should slip/stumble where high-friction bar holds", smoothOnModerate.outcome != FrictionGripOutcome.HOLD_FOOTING)

        // Extreme horizontal jerk causes tumble or thrown-off with inherited momentum
        val extremeSnap = ScrollPhysicsMath.evaluateStaticFriction(
            surfaceMotion = SurfaceMotion(vx = 950f, vy = -220f, ax = 6800f, ay = 0f),
            material = SurfaceMaterial.SMOOTH_CARD,
            massKg = 1.0f,
            staminaRatio = 0.6f
        )
        assertTrue("Extreme jerk must lose footing", extremeSnap.lostFooting)
        assertTrue("Inherited momentum should be non-zero", abs(extremeSnap.slipVelocityX) > 60f)

        // Downward acceleration exceeding gravity (ay > g) reduces normal force to 0 -> THROWN_OFF
        val dropOutBelowFeet = ScrollPhysicsMath.evaluateStaticFriction(
            surfaceMotion = SurfaceMotion(vx = 0f, vy = 850f, ax = 0f, ay = 1450f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        assertEquals(FrictionGripOutcome.THROWN_OFF, dropOutBelowFeet.outcome)
        assertTrue(dropOutBelowFeet.lostFooting)

        // PhysicsEngine integration: sudden jerk detaches standing companion with momentum
        val reg = SurfaceRegistry()
        var surf = SurfaceData("jerk_card", Rect(40f, 400f, 360f, 440f), SurfaceMaterial.SMOOTH_CARD)
        reg.registerSurface(surf)
        val physics = PhysicsEngine(PhysicsConfig())
        physics.syncWorldPosition(200f, 400f)
        var outcome = physics.stepSimulation(1f / 60f, 200f, 400f, CollisionBody(), reg)
        assertTrue(outcome.isGrounded)

        surf = surf.copy(bounds = surf.bounds.translate(45f, 0f)) // sudden 2700 px/s, 162k px/s^2 spike
        reg.updateSurfaceBounds(surf.id, surf.bounds)
        outcome = physics.stepSimulation(1f / 60f, outcome.x, outcome.y, CollisionBody(), reg)
        assertTrue("Sharp jerk should fling companion off", outcome.flungOffThisFrame)
        assertFalse("Flung companion should no longer be grounded", outcome.isGrounded)
    }

    @Test
    fun `03_pendulum_swing_on_moving_hang_and_damping_recovery`() {
        var angle = 0f
        var angVel = 0f
        val accelLeft = SurfaceMotion(vx = -420f, vy = 0f, ax = -2600f, ay = 0f)
        for (i in 0 until 20) {
            val step = ScrollPhysicsMath.stepHangingPendulum(
                angleDeg = angle,
                angularVelDeg = angVel,
                surfaceMotion = accelLeft,
                dtSec = 1f / 60f
            )
            angle = step.angleDeg
            angVel = step.angularVelDeg
        }
        assertTrue("Accelerating hang pivot should swing pendulum measurably (angle=$angle)", abs(angle) > 4.0f)

        // Once surface stops accelerating, pendulum oscillates and damps toward rest
        val peakAbsAngle = abs(angle)
        for (i in 0 until 150) {
            val step = ScrollPhysicsMath.stepHangingPendulum(
                angleDeg = angle,
                angularVelDeg = angVel,
                surfaceMotion = SurfaceMotion.ZERO,
                dtSec = 1f / 60f
            )
            angle = step.angleDeg
            angVel = step.angularVelDeg
        }
        assertTrue("Pendulum angle should damp down over time ($angle < $peakAbsAngle)", abs(angle) < peakAbsAngle * 0.55f)

        // PhysicsEngine end-to-end pendulum swing while hanging on horizontally accelerated bar
        val reg = SurfaceRegistry()
        var bar = SurfaceData("pend_bar", Rect(80f, 180f, 280f, 204f), SurfaceMaterial.WALKABLE_BAR.copy(friction = 0.9f, gripSuitability = 0.95f))
        reg.registerSurface(bar)
        val climb = ClimbingController()
        climb.attachGrip(bar, 180f, 212f)
        val physics = PhysicsEngine(PhysicsConfig())
        physics.syncWorldPosition(180f, 212f)
        physics.isGrounded = false
        var x = 180f
        var y = 212f
        var maxPendulum = 0f
        for (i in 1..16) {
            val dx = if (i <= 8) 3.8f else 0f
            bar = bar.copy(bounds = bar.bounds.translate(dx, 0f))
            reg.updateSurfaceBounds(bar.id, bar.bounds)
            val res = physics.stepSimulation(1f / 60f, x, y, CollisionBody(), reg, climbingController = climb)
            x = res.x
            y = res.y
            maxPendulum = maxOf(maxPendulum, abs(res.pendulumAngleDeg))
        }
        assertTrue("Hanging on accelerating bar should excite 3D pendulum swing (max=$maxPendulum)", maxPendulum > 2.0f)
    }

    @Test
    fun `04_human_reaction_delay_mood_energy_modulation_and_wait_phase`() {
        val alertMood = MoodState(arousal = 0.92f, curiosityBoost = 0.85f, sleepinessLevel = 0.05f)
        val sleepyMood = MoodState(arousal = 0.12f, curiosityBoost = 0.08f, sleepinessLevel = 0.88f)

        val alertDelay = ScrollPhysicsMath.computeReactionDelaySec(alertMood, energyLevel = 0.95f, staminaRatio = 0.95f)
        val sleepyDelay = ScrollPhysicsMath.computeReactionDelaySec(sleepyMood, energyLevel = 0.18f, staminaRatio = 0.35f)

        assertTrue("Alert reaction delay ($alertDelay) must be in [0.30, 0.90]", alertDelay in 0.30f..0.90f)
        assertTrue("Sleepy reaction delay ($sleepyDelay) must be in [0.30, 0.90]", sleepyDelay in 0.30f..0.90f)
        assertTrue("Sleepy companion should react slower ($sleepyDelay) than alert ($alertDelay)", sleepyDelay > alertDelay + 0.15f)

        // Controller holds WAITING_REACTION for the delay before acting
        val reg = SurfaceRegistry()
        var current = SurfaceData("leaving_bar", Rect(40f, 700f, 280f, 740f), SurfaceMaterial.WALKABLE_BAR)
        val safeTarget = SurfaceData("safe_mid", Rect(40f, 480f, 280f, 520f), SurfaceMaterial.WALKABLE_BAR)
        reg.registerSurface(current)
        reg.registerSurface(safeTarget)
        val adapter = ScrollAdaptationController()

        // Frame 1: scroll begins downward
        current = current.copy(bounds = current.bounds.translate(0f, 3.5f))
        reg.updateSurfaceBounds(current.id, current.bounds)
        reg.advanceFrameMotion(1f / 60f)

        var sawWait = false
        var sawPostWaitAction = false
        for (i in 1..60) {
            current = current.copy(bounds = current.bounds.translate(0f, 3.0f))
            reg.updateSurfaceBounds(current.id, current.bounds)
            reg.advanceFrameMotion(1f / 60f)
            val decision = adapter.step(
                dtSec = 1f / 60f,
                characterX = 160f,
                characterY = current.bounds.top,
                viewportTop = 80f,
                viewportBottom = 760f,
                currentSurface = current,
                isGrounded = true,
                isClimbingOrHanging = false,
                surfaceRegistry = reg,
                moodState = alertMood,
                energyLevel = 0.9f,
                staminaRatio = 0.95f
            )
            if (decision.action == ScrollReactionAction.WAITING_REACTION) {
                sawWait = true
            } else if (sawWait && decision.action != ScrollReactionAction.WAITING_REACTION) {
                sawPostWaitAction = true
                break
            }
        }
        assertTrue("Should pause for human reaction delay first", sawWait)
        assertTrue("Should transition to active decision after delay", sawPostWaitAction)
    }

    @Test
    fun `05_stamina_drains_on_climb_restores_on_rest_and_low_stamina_blocks_climbing`() {
        val afterClimb = ScrollPhysicsMath.stepStamina(
            currentStamina = 0.9f,
            dtSec = 1.0f,
            isClimbing = true,
            isIdleOrStanding = false
        )
        assertTrue("Climbing must drain stamina ($afterClimb < 0.9)", afterClimb < 0.8f)

        val afterRest = ScrollPhysicsMath.stepStamina(
            currentStamina = 0.25f,
            dtSec = 1.0f,
            isResting = true,
            energyLevel = 0.9f
        )
        assertTrue("Resting must restore stamina ($afterRest > 0.25)", afterRest > 0.40f)

        val freshSpeed = ScrollPhysicsMath.computeEffectiveClimbSpeed(64f, energyLevel = 1.0f, staminaRatio = 1.0f)
        val tiredSpeed = ScrollPhysicsMath.computeEffectiveClimbSpeed(64f, energyLevel = 0.15f, staminaRatio = 0.15f)
        assertTrue("Climb speed must stay deliberately unhurried ($freshSpeed <= 64)", freshSpeed <= 64f)
        assertTrue("Low energy/stamina slows climbing ($tiredSpeed < $freshSpeed)", tiredSpeed < freshSpeed)

        // Low stamina chooses ride / slip / drop instead of climbing up
        val highShelf = SurfaceData("high_climb", Rect(80f, 320f, 300f, 355f), SurfaceMaterial.INTERACTIVE_CARD)
        val currentSurf = SurfaceData("cur_shelf", Rect(80f, 710f, 300f, 750f), SurfaceMaterial.WALKABLE_BAR)
        val lowerSafe = SurfaceData("lower_safe", Rect(80f, 770f, 300f, 800f), SurfaceMaterial.WALKABLE_BAR)
        val lowStamDecision = ScrollPhysicsMath.planScrollKeepUp(
            characterX = 180f,
            characterY = 710f,
            viewportTop = 80f,
            viewportBottom = 820f,
            currentSurface = currentSurf,
            isGrounded = true,
            isClimbingOrHanging = false,
            candidates = listOf(highShelf, currentSurf, lowerSafe),
            surfaceMotions = mapOf(currentSurf.id to SurfaceMotion(vy = 220f)),
            staminaRatio = 0.12f,
            energyLevel = 0.35f
        )
        assertTrue(
            "Low stamina must never pick CLIMB_UP (picked ${lowStamDecision.action})",
            lowStamDecision.action != ScrollReactionAction.CLIMB_UP
        )
        assertTrue(
            "Low stamina chooses drop, slip, or ride",
            lowStamDecision.action == ScrollReactionAction.DROP_AND_LAND ||
                lowStamDecision.action == ScrollReactionAction.SLIP_DOWN ||
                lowStamDecision.action == ScrollReactionAction.KEEP_RIDING
        )
    }

    @Test
    fun `06_predictive_keep_up_planning_and_unhurried_fallback_when_surface_flees`() {
        val currentLeaving = SurfaceData("leaving", Rect(40f, 730f, 280f, 760f), SurfaceMaterial.WALKABLE_BAR)
        // This platform is currently in bounds (680) but moving rapidly out below viewport (> 820) -> prediction rejects it!
        val badFuturePlatform = SurfaceData("fleeing_out", Rect(40f, 670f, 280f, 700f), SurfaceMaterial.WALKABLE_BAR)
        // This platform is slightly higher (635) and moving slowly inward -> prediction selects it!
        val goodPredictedPlatform = SurfaceData("steady_climb", Rect(40f, 645f, 280f, 680f), SurfaceMaterial.INTERACTIVE_CARD)

        val decision = ScrollPhysicsMath.planScrollKeepUp(
            characterX = 160f,
            characterY = 730f,
            viewportTop = 80f,
            viewportBottom = 790f,
            currentSurface = currentLeaving,
            isGrounded = true,
            isClimbingOrHanging = false,
            candidates = listOf(currentLeaving, badFuturePlatform, goodPredictedPlatform),
            surfaceMotions = mapOf(
                currentLeaving.id to SurfaceMotion(vy = 180f),
                badFuturePlatform.id to SurfaceMotion(vy = 420f),
                goodPredictedPlatform.id to SurfaceMotion(vy = -12f)
            ),
            staminaRatio = 0.90f,
            energyLevel = 0.85f
        )
        assertEquals(goodPredictedPlatform.id, decision.targetSurfaceId)
        assertEquals(ScrollReactionAction.CLIMB_UP, decision.action)
        assertTrue(decision.isUnhurriedRoute)

        // When candidate flees faster than human climb speed, companion refuses superhuman chase & lets go/drops
        val ultraFastClimb = SurfaceData("rocket", Rect(40f, 520f, 280f, 550f), SurfaceMaterial.INTERACTIVE_CARD)
        val cantKeepUp = ScrollPhysicsMath.planScrollKeepUp(
            characterX = 160f,
            characterY = 700f,
            viewportTop = 80f,
            viewportBottom = 790f,
            currentSurface = currentLeaving,
            isGrounded = false,
            isClimbingOrHanging = true,
            candidates = listOf(ultraFastClimb),
            surfaceMotions = mapOf(
                currentLeaving.id to SurfaceMotion(vy = 320f),
                ultraFastClimb.id to SurfaceMotion(vy = -650f)
            ),
            staminaRatio = 0.75f,
            energyLevel = 0.80f
        )
        assertEquals(ScrollReactionAction.SLIP_DOWN, cantKeepUp.action)
    }

    @Test
    fun `07_offscreen_safety_attempts_escape_first_then_recovers_idle_after_timeout`() {
        val reg = SurfaceRegistry()
        var goneCard = SurfaceData("scrolled_off", Rect(60f, 840f, 300f, 880f), SurfaceMaterial.WALKABLE_BAR)
        val visibleHome = SurfaceData("visible_home", Rect(60f, 440f, 300f, 480f), SurfaceMaterial.WALKABLE_BAR)
        reg.registerSurface(goneCard)
        reg.registerSurface(visibleHome)

        val adapter = ScrollAdaptationController(offScreenTimeoutSec = 1.2f)
        val alertMood = MoodState(arousal = 0.8f, curiosityBoost = 0.6f, sleepinessLevel = 0.1f)

        var poppedTooEarly = false
        var recoveredAfterTimeout = false
        var recoverDecisionTargetId: String? = null
        var elapsed = 0f
        while (elapsed < 2.0f) {
            goneCard = goneCard.copy(bounds = goneCard.bounds.translate(0f, 4f))
            reg.updateSurfaceBounds(goneCard.id, goneCard.bounds)
            reg.advanceFrameMotion(0.05f)
            val res = adapter.step(
                dtSec = 0.05f,
                characterX = 180f,
                characterY = goneCard.bounds.top,
                viewportTop = 80f,
                viewportBottom = 760f,
                currentSurface = goneCard,
                isGrounded = false,
                isClimbingOrHanging = false,
                surfaceRegistry = reg,
                moodState = alertMood,
                energyLevel = 0.85f,
                staminaRatio = 0.8f
            )
            elapsed += 0.05f
            if (elapsed < 0.8f && res.action == ScrollReactionAction.OFFSCREEN_RECOVER_IDLE) {
                poppedTooEarly = true
            }
            if (res.action == ScrollReactionAction.OFFSCREEN_RECOVER_IDLE) {
                recoveredAfterTimeout = true
                recoverDecisionTargetId = res.targetSurfaceId
                break
            }
        }
        assertFalse("Must NOT pop off-screen immediately before trying to keep up", poppedTooEarly)
        assertTrue("Must safely recover to IDLE after off-screen timeout", recoveredAfterTimeout)
        assertEquals(visibleHome.id, recoverDecisionTargetId)
    }

    @Test
    fun `08_fast_flings_vary_between_cling_and_knocked_off_by_grip_and_stamina`() {
        val fastMotion = SurfaceMotion(vx = 0f, vy = 980f, ax = 0f, ay = 2400f)

        // High-grip grabbable bar + strong stamina -> CLING_AND_HOLD with stamina drain
        val clingResult = ScrollPhysicsMath.resolveFastFling(
            surfaceMotion = fastMotion,
            material = SurfaceMaterial.INTERACTIVE_CARD.copy(friction = 0.92f, gripSuitability = 0.95f),
            staminaRatio = 0.95f,
            massKg = 1.0f,
            isGrabbable = true,
            variationSeed = -0.10f
        )
        assertEquals(FastFlingResultType.CLING_AND_HOLD, clingResult.type)
        assertTrue("Clinging fast fling should drain stamina", clingResult.staminaDrain > 0.05f)

        // Low stamina on exact same fast fling -> KNOCKED_OFF with inherited velocity
        val lowStaminaResult = ScrollPhysicsMath.resolveFastFling(
            surfaceMotion = fastMotion,
            material = SurfaceMaterial.INTERACTIVE_CARD.copy(friction = 0.92f, gripSuitability = 0.95f),
            staminaRatio = 0.14f,
            massKg = 1.0f,
            isGrabbable = true,
            variationSeed = -0.10f
        )
        assertEquals(FastFlingResultType.KNOCKED_OFF, lowStaminaResult.type)
        assertTrue("Knocked off result should carry release velocity", abs(lowStaminaResult.releaseVy) > 40f)

        // Smooth non-grabbable surface -> KNOCKED_OFF even with good stamina
        val smoothCardResult = ScrollPhysicsMath.resolveFastFling(
            surfaceMotion = fastMotion,
            material = SurfaceMaterial.SMOOTH_CARD,
            staminaRatio = 0.85f,
            massKg = 1.0f,
            isGrabbable = false
        )
        assertEquals(FastFlingResultType.KNOCKED_OFF, smoothCardResult.type)
    }

    @Test
    fun `09_landing_compression_and_continuous_scroll_never_stuck_finite_invariants`() {
        // Landing compression test
        val landReg = SurfaceRegistry()
        landReg.registerSurface(SurfaceData("land_floor", Rect(0f, 500f, 420f, 560f), SurfaceMaterial.WALKABLE_BAR))
        val landPhysics = PhysicsEngine(PhysicsConfig())
        landPhysics.syncWorldPosition(210f, 410f)
        landPhysics.isGrounded = false
        landPhysics.velocityY = 260f
        var lx = 210f
        var ly = 410f
        var peakCompression = 0f
        var minStretchY = 1f
        for (i in 1..40) {
            val step = landPhysics.stepSimulation(1f / 60f, lx, ly, CollisionBody(), landReg)
            lx = step.x
            ly = step.y
            peakCompression = maxOf(peakCompression, step.landingCompression)
            minStretchY = minOf(minStretchY, step.secondaryMotion.stretchScaleY)
        }
        assertTrue("High-speed landing must report compression ($peakCompression)", peakCompression > 0.1f)
        assertTrue("Landing must squash secondary motion Y scale ($minStretchY < 1.0)", minStretchY < 0.98f)

        // Long chaotic scroll run via CharacterController: zero NaNs, finite velocities, never stuck
        val reg = SurfaceRegistry.instance
        var topBar = SurfaceData("top_bar", Rect(0f, 40f, 420f, 100f), SurfaceMaterial.WALKABLE_BAR)
        var cardA = SurfaceData("card_a", Rect(30f, 260f, 360f, 360f), SurfaceMaterial.SMOOTH_CARD)
        var cardB = SurfaceData("card_b", Rect(30f, 500f, 360f, 620f), SurfaceMaterial.WALKABLE_BAR)
        var bottomNav = SurfaceData("bottom_nav", Rect(0f, 760f, 420f, 840f), SurfaceMaterial.WALKABLE_BAR)
        reg.registerSurface(topBar)
        reg.registerSurface(cardA)
        reg.registerSurface(cardB)
        reg.registerSurface(bottomNav)

        val ctrl = CharacterController()
        ctrl.onViewportResized(420f, 860f, reg)
        ctrl.setPosition(190f, 500f)

        for (frame in 1..240) {
            val scrollDeltaY = when {
                frame < 60 -> -3.5f
                frame < 110 -> 14.0f // fast downward fling
                frame < 170 -> -9.0f // upward fling
                else -> 1.5f         // gentle drift
            }
            cardA = cardA.copy(bounds = cardA.bounds.translate(0f, scrollDeltaY))
            cardB = cardB.copy(bounds = cardB.bounds.translate(0f, scrollDeltaY))
            reg.updateSurfaceBounds(cardA.id, cardA.bounds)
            reg.updateSurfaceBounds(cardB.id, cardB.bounds)
            val outcome = ctrl.stepFrame(1f / 60f, reg)
            assertTrue("X must stay finite at frame $frame", outcome.x.isFinite() && ctrl.worldX.isFinite())
            assertTrue("Y must stay finite at frame $frame", outcome.y.isFinite() && ctrl.worldY.isFinite())
            assertTrue("Velocity must stay bounded", abs(outcome.velocity.vx) <= 800f && abs(outcome.velocity.vy) <= 1300f)
            assertNotNull(ctrl.currentPose3D)
        }
    }
}
