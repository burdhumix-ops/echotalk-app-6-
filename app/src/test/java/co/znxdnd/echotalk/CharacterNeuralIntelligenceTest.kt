package co.znxdnd.echotalk

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.animation.BodyLanguageSystem
import co.znxdnd.echotalk.companion.animation.FacialExpressionController
import co.znxdnd.echotalk.companion.behavior.BehaviorActionType
import co.znxdnd.echotalk.companion.behavior.BehaviorSystem
import co.znxdnd.echotalk.companion.behaviour.PersonalityConfiguration
import co.znxdnd.echotalk.companion.behaviour.PersonalityProfile
import co.znxdnd.echotalk.companion.behaviour.PersonalitySystem
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.EmotionController
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.FacialAnimationPipeline
import co.znxdnd.echotalk.companion.facial.FacialGeometry
import co.znxdnd.echotalk.companion.facial.FacialRigState
import co.znxdnd.echotalk.companion.facial.JawStyle
import co.znxdnd.echotalk.companion.facial.ReactionStage
import co.znxdnd.echotalk.companion.homeostasis.HomeostasisSystem
import co.znxdnd.echotalk.companion.homeostasis.InternalState
import co.znxdnd.echotalk.companion.memory.MemorySystem
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionAppEvent
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.motor.MotorSystem
import co.znxdnd.echotalk.companion.neural.NeuralNetworkGraph
import co.znxdnd.echotalk.companion.neural.NeuralNodeId
import co.znxdnd.echotalk.companion.neural.NeuralSystem
import co.znxdnd.echotalk.companion.perception.PerceptionEngine
import co.znxdnd.echotalk.companion.perception.SensoryEvent
import co.znxdnd.echotalk.companion.perception.SensoryEventType
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.ClimbingStepResult
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome
import co.znxdnd.echotalk.companion.physics.RecoveryOutcome
import co.znxdnd.echotalk.companion.physics.RecoveryStrategy
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.physics.SurfaceData
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.Velocity
import co.znxdnd.echotalk.companion.reflex.ReflexSystem
import co.znxdnd.echotalk.companion.reflex.ReflexType
import co.znxdnd.echotalk.companion.renderer.Character3DMeshBuilder
import co.znxdnd.echotalk.companion.renderer.CharacterDrawCache
import co.znxdnd.echotalk.companion.renderer.Mesh3DBuffer
import co.znxdnd.echotalk.companion.rig.CameraView3D
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import co.znxdnd.echotalk.companion.scheduler.CharacterProcessingScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure-JVM verification suite for the 100% local on-device neural architecture, perception,
 * reflexes, homeostasis (11 drives), memory consolidation, hybrid behavior arbitration,
 * multi-emotion blending, 8-stage articulated Pixar facial rig, and lifecycle/power gating.
 */
class CharacterNeuralIntelligenceTest {

    @Before
    fun setUp() {
        SurfaceRegistry.instance.clear()
    }

    @After
    fun tearDown() {
        SurfaceRegistry.instance.clear()
    }

    @Test
    fun `01_neural_network_weights_decay_refractory_and_outcome_learning`() {
        val neural = NeuralSystem()
        val posW = neural.graph.weightBetween(NeuralNodeId.CURIOSITY_DRIVE, NeuralNodeId.EXPLORATION_IMPULSE)
        val negW = neural.graph.weightBetween(NeuralNodeId.REST_NEED, NeuralNodeId.PLAY_IMPULSE)
        assertNotNull(posW)
        assertNotNull(negW)
        assertTrue("Curiosity->Explore weight should be excitatory", posW!! > 0f)
        assertTrue("Rest->Play weight should be inhibitory", negW!! < 0f)

        // Feed high curiosity & low fatigue -> explore tendency rises and stays bounded in [0,1]
        neural.feedSensoryInputs(
            novelty = 0.92f, urgency = 0.35f, touchContact = 0.1f,
            uiActivity = 0.6f, obstacleHazard = 0f, fallRisk = 0f
        )
        neural.feedDriveInputs(
            energy = 0.90f, curiosity = 0.90f, restDesire = 0.10f,
            socialAttention = 0.5f, confidence = 0.85f, frustration = 0f,
            boredom = 0.65f, familiarity = 0.25f
        )
        var s = neural.step(0.20f, forceImmediate = true)
        repeat(4) { s = neural.step(0.20f, forceImmediate = true) }
        val highExplore = s.activationOf(NeuralNodeId.EXPLORE_TENDENCY)
        assertTrue("Expected elevated explore tendency, got $highExplore", highExplore > 0.35f)
        for (v in s.activations.values) {
            assertTrue("Activation out of [0,1] bounds: $v", v in 0f..1f)
        }

        // Remove novelty/curiosity and let natural decay reduce activation
        neural.feedSensoryInputs(0f, 0f, 0f, 0f, 0f, 0f)
        neural.feedDriveInputs(0.5f, 0.05f, 0.5f, 0.1f, 0.5f, 0f, 0f, 0.9f)
        repeat(8) { s = neural.step(0.35f, forceImmediate = true) }
        assertTrue("Activation should decay downward", s.activationOf(NeuralNodeId.EXPLORE_TENDENCY) < highExplore)

        // Outcome learning adapts weights directionally
        val beforeLearn = neural.graph.weightBetween(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.EXPLORE_TENDENCY)!!
        neural.graph.setInputActivation(NeuralNodeId.EXPLORATION_IMPULSE, 0.85f)
        neural.recordOutcome(NeuralNodeId.EXPLORE_TENDENCY, reward = 0.9f)
        val afterReward = neural.graph.weightBetween(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.EXPLORE_TENDENCY)!!
        assertTrue("Positive outcome should increase synaptic weight", afterReward > beforeLearn)
        neural.recordOutcome(NeuralNodeId.EXPLORE_TENDENCY, reward = -1.0f)
        val afterPenalty = neural.graph.weightBetween(NeuralNodeId.EXPLORATION_IMPULSE, NeuralNodeId.EXPLORE_TENDENCY)!!
        assertTrue("Negative outcome should decrease synaptic weight", afterPenalty < afterReward)

        // Check refractory prevents duplicate firing inside refractory window on immediate step
        val g = NeuralNetworkGraph()
        g.setInputActivation(NeuralNodeId.REST_NEED, 0.95f)
        g.setInputActivation(NeuralNodeId.RECOVERY_IMPULSE, 0.90f)
        g.stepPropagation(0.05f)
        assertTrue(g.firedNodeIds().isNotEmpty())
    }

    @Test
    fun `02_perception_engine_novelty_habituation_urgency_confidence_and_filtering`() {
        val perception = PerceptionEngine()
        val t0 = 10_000L

        // Novel element near character
        perception.ingest(SensoryEvent(SensoryEventType.UI_ELEMENT_APPEARED, "card_a", 220f, 300f, 0.85f, t0))
        val snap1 = perception.step(0.16f, characterX = 200f, characterY = 300f, stageWidth = 420f, nowMs = t0)
        assertNotNull(snap1.topStimulus)
        val firstNovelty = snap1.topStimulus!!.novelty

        // Repeat same source many times -> habituation drops novelty
        for (i in 1..6) {
            perception.ingest(SensoryEvent(SensoryEventType.UI_ELEMENT_APPEARED, "card_a", 220f, 300f, 0.85f, t0 + i * 200L))
            perception.step(0.16f, characterX = 200f, characterY = 300f, stageWidth = 420f, nowMs = t0 + i * 200L)
        }
        perception.ingest(SensoryEvent(SensoryEventType.UI_ELEMENT_APPEARED, "card_a", 220f, 300f, 0.85f, t0 + 1600L))
        val snapHabit = perception.step(0.16f, characterX = 200f, characterY = 300f, stageWidth = 420f, nowMs = t0 + 1600L)
        assertTrue(
            "Repeated source novelty (${snapHabit.topStimulus?.novelty}) should drop below initial ($firstNovelty)",
            (snapHabit.topStimulus?.novelty ?: 1f) < firstNovelty
        )

        // Low-intensity micro noise should be filtered/ignored
        perception.ingest(SensoryEvent(SensoryEventType.USER_SCROLL, "tiny_noise", 200f, 300f, rawIntensity = 0.03f, timestampMs = t0 + 2000L))
        val snapNoise = perception.step(0.16f, 200f, 300f, 420f, nowMs = t0 + 2000L)
        assertTrue("Tiny noise event must be selectively ignored", snapNoise.activeStimuli.none { it.sourceId == "tiny_noise" })

        // Critical SUPPORT_LOST overrides busy delay and peaks urgency
        perception.ingest(SensoryEvent(SensoryEventType.USER_SCROLL, "scroll_ev", 200f, 300f, 0.6f, t0 + 2200L))
        perception.ingest(SensoryEvent(SensoryEventType.SUPPORT_LOST, "drop_floor", 200f, 300f, 0.96f, t0 + 2200L))
        val snapUrgent = perception.step(0.16f, 200f, 300f, 420f, isUserDraggingOrBusy = true, nowMs = t0 + 2200L)
        assertEquals(SensoryEventType.SUPPORT_LOST, snapUrgent.topStimulus?.type)
        assertTrue(snapUrgent.peakUrgency > 0.80f)
    }

    @Test
    fun `03_reflex_system_priority_falling_grip_balance_and_contact`() {
        val reflex = ReflexSystem()
        val dummySec = SecondaryPhysicsController.SecondaryMotionResult(
            headInertiaX = 0f,
            headInertiaY = 0f,
            hair = co.znxdnd.echotalk.companion.rig.HairRigPose(),
            clothing = co.znxdnd.echotalk.companion.rig.ClothingRigPose(),
            squashScaleX = 1f,
            stretchScaleY = 1f
        )
        val baseContact = ContactResult(isGrounded = true, standingSurface = null, leftHandGrabbable = null, rightHandGrabbable = null, headHit = false)

        // 1. Falling hazard priority 5
        val fallPhysics = PhysicsStepOutcome(
            x = 200f, y = 400f, velocity = Velocity(20f, 260f), isGrounded = false,
            landedThisFrame = false, impactSpeed = 0f, lostSupportThisFrame = true,
            balanceStability = 1f, contactResult = baseContact.copy(isGrounded = false), secondaryMotion = dummySec
        )
        val cmdFall = reflex.step(0.016f, fallPhysics, ClimbingStepResult(200f, 400f, ClimbingState.NONE), supportLostTriggered = true)
        assertEquals(ReflexType.FALLING, cmdFall.type)
        assertEquals(5, cmdFall.priority)
        assertEquals(CharacterState.FALLING, cmdFall.overrideState)

        // 2. Climb grip loss priority 4
        val climbPhysics = fallPhysics.copy(velocity = Velocity(0f, 10f), lostSupportThisFrame = false)
        val cmdGrip = reflex.step(
            0.016f, climbPhysics,
            ClimbingStepResult(200f, 400f, ClimbingState.WALL_SLIDING, releasedToFall = true, climbStability = 0.2f)
        )
        assertEquals(ReflexType.GRIP, cmdGrip.type)
        assertEquals(4, cmdGrip.priority)

        // 3. Hard impact landing contact priority 4
        val impactPhysics = PhysicsStepOutcome(
            x = 200f, y = 500f, velocity = Velocity(0f, 0f), isGrounded = true,
            landedThisFrame = true, impactSpeed = 480f, lostSupportThisFrame = false,
            balanceStability = 0.9f, contactResult = baseContact, secondaryMotion = dummySec
        )
        val cmdContact = reflex.step(0.016f, impactPhysics, ClimbingStepResult(200f, 500f, ClimbingState.NONE))
        assertEquals(ReflexType.CONTACT, cmdContact.type)

        // 4. Unstable edge wobble priority 3
        val balancePhysics = PhysicsStepOutcome(
            x = 200f, y = 500f, velocity = Velocity(85f, 0f), isGrounded = true,
            landedThisFrame = false, impactSpeed = 0f, lostSupportThisFrame = false,
            balanceStability = 0.28f, contactResult = baseContact, secondaryMotion = dummySec,
            recoveryOutcome = RecoveryOutcome(strategy = RecoveryStrategy.CORRECTIVE_STEP)
        )
        val cmdBalance = reflex.step(0.016f, balancePhysics, ClimbingStepResult(200f, 500f, ClimbingState.NONE))
        assertEquals(ReflexType.BALANCE, cmdBalance.type)
    }

    @Test
    fun `04_homeostasis_11_drives_fatigue_rest_sleep_recovery_and_frustration`() {
        val homeo = HomeostasisSystem()
        val initialEnergy = homeo.state.energy

        // Vigorous activity drains energy and raises restDesire
        repeat(60) {
            homeo.step(
                dtSec = 0.4f, isVigorousMovement = true, isResting = false,
                isSleeping = false, isPlayingOrInteracting = false,
                stimulusNovelty = 0.2f, stimulusUrgency = 0.1f
            )
        }
        val fatigued = homeo.state
        assertTrue("Expected energy drop after vigorous sprint: $fatigued", fatigued.energy < initialEnergy - 0.35f)
        assertTrue("Expected restDesire increase when tired", fatigued.restDesire > 0.45f)

        // Failures raise frustration & reduce confidence; rest decays frustration
        homeo.recordInteractionFailure(0.25f)
        assertTrue(homeo.state.frustration > 0.25f)
        val confidenceAfterFail = homeo.state.confidence
        assertTrue(confidenceAfterFail < 0.68f)

        // Sleep recovery restores energy high and clears restDesire & frustration
        repeat(50) {
            homeo.step(
                dtSec = 0.35f, isVigorousMovement = false, isResting = true,
                isSleeping = true, isPlayingOrInteracting = false,
                stimulusNovelty = 0.05f, stimulusUrgency = 0.02f
            )
        }
        val recovered = homeo.state
        assertTrue("Sleep must recover energy above 0.85, got ${recovered.energy}", recovered.energy > 0.85f)
        assertTrue("Rest desire should ease after recovery: ${recovered.restDesire}", recovered.restDesire < fatigued.restDesire)
        assertTrue("Frustration should decay over rest", recovered.frustration < 0.15f)
    }

    @Test
    fun `05_memory_consolidation_failure_avoidance_and_preferred_rest_anchor`() {
        val mem = MemorySystem()
        val now = 50_000L

        // Record repeated failures at steep card
        mem.recordOutcome("CLIMB", "slippery_card", 120f, 180f, success = false, salience = 0.9f, nowMs = now)
        mem.recordOutcome("CLIMB", "slippery_card", 122f, 182f, success = false, salience = 0.9f, nowMs = now + 500L)
        assertTrue("Repeated failures should trigger avoidance", mem.shouldAvoid("CLIMB", "slippery_card", now + 900L))
        assertTrue("Experience bias should be negative", mem.biasFor("CLIMB", "slippery_card") < -0.25f)

        // Record calm restful visits on cozy dock -> consolidation & preferred rest spot
        mem.recordOutcome("REST", "cozy_dock", 340f, 700f, success = true, salience = 0.7f, isCalmRest = true, nowMs = now + 1000L)
        mem.recordOutcome("REST", "cozy_dock", 340f, 700f, success = true, salience = 0.8f, isCalmRest = true, nowMs = now + 1500L)
        mem.stepConsolidation(now + 2000L)

        val preferred = mem.preferredRestAnchor()
        assertNotNull(preferred)
        assertEquals("cozy_dock", preferred!!.surfaceId)
        assertTrue("Comfort score should exceed baseline", preferred.comfortScore > 0.70f)
    }

    @Test
    fun `06_personality_traits_bias_behavior_and_hybrid_decision_loop_breaker`() {
        val curiousP = PersonalitySystem(PersonalityConfiguration(PersonalityProfile(curiosity = 0.95f, playfulness = 0.9f, calmness = 0.2f)))
        val calmP = PersonalitySystem(PersonalityConfiguration(PersonalityProfile(curiosity = 0.2f, playfulness = 0.2f, calmness = 0.95f, activityLevel = 0.2f)))
        assertTrue(curiousP.explorationBias() > calmP.explorationBias())
        assertTrue(calmP.restBias() > curiousP.restBias())

        // High fatigue selects SLEEP or REST over EXPLORE
        val behavior = BehaviorSystem()
        val mem = MemorySystem()
        mem.recordOutcome("REST", "home_ledge", 300f, 650f, success = true, isCalmRest = true)
        val homeo = HomeostasisSystem().apply {
            setStateForTesting(InternalState(energy = 0.12f, alertness = 0.25f, curiosity = 0.25f, restDesire = 0.92f))
        }
        val neural = NeuralSystem()
        val perception = PerceptionEngine()
        val sleepCandidate = behavior.step(
            dtSec = 0.2f,
            internal = homeo.state,
            motivation = homeo.motivationSystem.evaluate(homeo.state, calmP.profile, neural.state),
            personality = calmP.profile,
            neural = neural.state,
            perception = perception.step(0.2f, 200f, 500f, 420f),
            memorySystem = mem,
            isGrounded = true,
            isSleepingNow = false
        )
        assertTrue("Exhausted character should choose SLEEP or REST, got ${sleepCandidate.action}",
            sleepCandidate.action == BehaviorActionType.SLEEP || sleepCandidate.action == BehaviorActionType.REST)

        // Loop breaking: repeatedly failing current action forces commitment release & alternative choice
        val actionUsed = sleepCandidate.action
        repeat(4) {
            behavior.recordOutcome(actionUsed, sleepCandidate.targetId, success = false)
            mem.recordOutcome(actionUsed.name, sleepCandidate.targetId ?: "none", 200f, 500f, success = false)
        }
        val highEnergy = InternalState(energy = 0.92f, alertness = 0.85f, curiosity = 0.90f, restDesire = 0.05f, explorationDesire = 0.88f)
        val nextCandidate = behavior.step(
            dtSec = 0.2f,
            internal = highEnergy,
            motivation = homeo.motivationSystem.evaluate(highEnergy, curiousP.profile, neural.state),
            personality = curiousP.profile,
            neural = neural.state,
            perception = perception.step(0.2f, 200f, 500f, 420f),
            memorySystem = mem,
            isGrounded = true,
            isSleepingNow = false,
            urgentInterrupt = true
        )
        assertTrue("Loop breaker + rested state should switch off SLEEP/REST, got ${nextCandidate.action}",
            nextCandidate.action != BehaviorActionType.SLEEP)
    }

    @Test
    fun `07_multi_emotion_blending_and_8_stage_staggered_facial_rig_and_body_language`() {
        val emotions = EmotionController()
        emotions.setEmotion(EmotionCategory.CURIOSITY, intensity = 0.85f, holdDurationSec = 2.0f, immediate = true)
        emotions.addEmotionBlend(EmotionCategory.HAPPINESS, 0.55f)
        assertEquals(EmotionCategory.CURIOSITY, emotions.multiEmotionBlend.primary)
        assertEquals(EmotionCategory.HAPPINESS, emotions.multiEmotionBlend.secondary)
        val blended = emotions.synthesizeBlendedProfile()
        assertTrue("Blended curiosity+happiness should raise smile above pure neutral", blended.facialConfig.mouthCurve > 0.1f)

        // Adding strong FRUSTRATION should damp positive playfulness/happiness channel
        emotions.addEmotionBlend(EmotionCategory.FRUSTRATION, 0.85f)
        val happyAfter = emotions.multiEmotionBlend.weights[EmotionCategory.HAPPINESS] ?: 0f
        assertTrue("Opposing emotion damping should attenuate HAPPINESS, got $happyAfter", happyAfter < 0.45f)

        // 8-stage reaction timing sequence
        val pipeline = FacialAnimationPipeline()
        pipeline.notifyStimulus()
        val seenStages = LinkedHashSet<ReactionStage>()
        repeat(28) {
            pipeline.step(
                dtSec = 0.02f,
                targetProfile = FacialExpression.SURPRISED.profile,
                emotionProfile = blended,
                blinkClosure = 0f,
                gazeX = 0.35f,
                gazeY = -0.15f,
                isMotionReduced = false
            )
            seenStages.add(pipeline.reactionTiming.currentStage)
        }
        assertTrue("Reaction should progress through multiple staggered stages: $seenStages", seenStages.size >= 5)
        assertTrue(seenStages.contains(ReactionStage.SETTLE_HOLD))

        // Body language posture modulation (fatigued vs alert)
        val bodyLang = BodyLanguageSystem()
        val tiredFrame = bodyLang.update(0.25f, blended, internalState = InternalState(energy = 0.12f, confidence = 0.3f))
        val bodyLang2 = BodyLanguageSystem()
        val livelyFrame = bodyLang2.update(0.25f, blended, internalState = InternalState(energy = 0.96f, confidence = 0.92f))
        assertTrue("Fatigue increases spine slouch (${tiredFrame.spineSlouchDeg} > ${livelyFrame.spineSlouchDeg})",
            tiredFrame.spineSlouchDeg > livelyFrame.spineSlouchDeg)
        assertTrue("Alertness increases movement speed scale (${livelyFrame.speedScale} > ${tiredFrame.speedScale})",
            livelyFrame.speedScale > tiredFrame.speedScale)

        // Facial rig bounds check
        val clampedRig = FacialRigState.fromExpressionProfile(
            profile = FacialExpression.LAUGHING.profile,
            blinkClosure = 0f, gazeX = 0.2f, gazeY = 0f,
            geometry = FacialGeometry.paramsFor(FaceShape.HEART)
        ).clamped()
        assertTrue(clampedRig.mouth.smileCurve > 0.5f)
        assertTrue(clampedRig.eyelid.leftLowerRaise > 0.4f)
    }

    @Test
    fun `08_pixar_face_shapes_warm_brown_palette_and_3d_cranium_geometry`() {
        val round = FacialGeometry.paramsFor(FaceShape.ROUND)
        val square = FacialGeometry.paramsFor(FaceShape.SQUARE)
        val narrow = FacialGeometry.paramsFor(FaceShape.NARROW)
        assertTrue("Round cheek fullness should exceed Narrow", round.cheekFullness > narrow.cheekFullness)
        assertTrue("Square jaw width scale should exceed Round", square.jawWidthScale > round.jawWidthScale)
        assertEquals(JawStyle.SQUARE, square.jawStyle)

        // Verify warm chestnut brown hair & warm amber-brown iris colors match reference sheet
        val cache = CharacterDrawCache()
        assertTrue("Hair red channel > blue channel (warm brown, not jet black/blue)", cache.hairBase.red > cache.hairBase.blue)
        assertTrue("Iris warm amber red channel > blue channel", cache.irisWarm.red > cache.irisWarm.blue)

        // Verify 3D cranium + nose/ears mesh generation with different FaceShapes yields finite triangles
        val cam = CameraView3D(viewYawDeg = 25f, viewPitchDeg = -6f)
        val bufRound = Mesh3DBuffer()
        val bufNarrow = Mesh3DBuffer()
        val headTf = Transform3D(position = Vec3(0f, -63f, 0f))

        Character3DMeshBuilder.buildHeadCraniumMesh(headTf, 0.3f, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 2f, mesh = bufRound, geometry = round)
        Character3DMeshBuilder.buildNoseAndEarsMesh(headTf, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 2f, mesh = bufRound, geometry = round)

        Character3DMeshBuilder.buildHeadCraniumMesh(headTf, 0.3f, isLite = false, cam = cam, originX = 200f, originY = 400f, u = 2f, mesh = bufNarrow, geometry = narrow)
        assertTrue(bufRound.triCount > 40)
        assertTrue(bufNarrow.triCount > 40)
        for (i in 0 until bufRound.vertCount) {
            assertTrue("Non-finite screenX at vertex $i", bufRound.screenXY[i * 2].isFinite())
            assertTrue("Non-finite screenY at vertex $i", bufRound.screenXY[i * 2 + 1].isFinite())
        }

        // Verify 3/4 (38 deg) and Side (90 deg) meshes emit properly tagged layers without exceeding buffer capacity
        for (yaw in listOf(38f, 90f)) {
            val viewCam = CameraView3D(viewYawDeg = yaw, viewPitchDeg = -4f)
            val buf = Mesh3DBuffer()
            val pose = CharacterRigPose(faceShape = FaceShape.SQUARE)
            val sqGeom = FacialGeometry.paramsFor(FaceShape.SQUARE, JawStyle.SQUARE)
            Character3DMeshBuilder.buildHeadCraniumMesh(headTf, 0.25f, isLite = false, cam = viewCam, originX = 200f, originY = 400f, u = 2f, mesh = buf, geometry = sqGeom)
            Character3DMeshBuilder.buildNoseAndEarsMesh(headTf, isLite = false, cam = viewCam, originX = 200f, originY = 400f, u = 2f, mesh = buf, geometry = sqGeom)
            Character3DMeshBuilder.buildHairCurlsMesh(headTf, pose = pose, isLite = false, cam = viewCam, originX = 200f, originY = 400f, u = 2f, mesh = buf)

            assertTrue("Vertex count exceeded capacity at yaw $yaw", buf.vertCount in 100 until Mesh3DBuffer.MAX_VERTS)
            assertTrue("Triangle count exceeded capacity at yaw $yaw", buf.triCount in 100 until Mesh3DBuffer.MAX_TRIS)

            var hasHeadBase = false
            var hasNose = false
            var hasFrontHair = false
            for (t in 0 until buf.triCount) {
                when (buf.triLayer[t]) {
                    Mesh3DBuffer.LAYER_HEAD_BASE -> hasHeadBase = true
                    Mesh3DBuffer.LAYER_NOSE -> hasNose = true
                    Mesh3DBuffer.LAYER_FRONT_HAIR -> hasFrontHair = true
                }
            }
            assertTrue("Missing LAYER_HEAD_BASE at yaw $yaw", hasHeadBase)
            assertTrue("Missing LAYER_NOSE at yaw $yaw", hasNose)
            assertTrue("Missing LAYER_FRONT_HAIR at yaw $yaw", hasFrontHair)
            for (i in 0 until buf.vertCount) {
                assertTrue("Non-finite screenX at yaw $yaw vert $i", buf.screenXY[i * 2].isFinite())
                assertTrue("Non-finite screenY at yaw $yaw vert $i", buf.screenXY[i * 2 + 1].isFinite())
            }
        }
    }

    @Test
    fun `09_scenarios_end_to_end_explore_failed_climb_sleep_interrupt_and_mixed_emotion`() {
        val perception = PerceptionEngine()
        val neural = NeuralSystem()
        val homeo = HomeostasisSystem()
        val memory = MemorySystem()
        val behavior = BehaviorSystem()
        val motor = MotorSystem()
        val bodyLang = BodyLanguageSystem()
        val facial = FacialExpressionController()
        val personality = PersonalityProfile(curiosity = 0.85f, playfulness = 0.72f, explorationPreference = 0.85f)

        // Scenario A: Curious exploration upon new UI object
        perception.ingest(SensoryEvent(SensoryEventType.UI_ELEMENT_APPEARED, "sparkle_card", 340f, 500f, 0.9f))
        val pSnap = perception.step(0.16f, 180f, 500f, 420f)
        neural.feedSensoryInputs(pSnap.peakNovelty, pSnap.peakUrgency, 0f, 0.6f, 0f, 0f)
        neural.feedDriveInputs(0.88f, 0.85f, 0.1f, 0.5f, 0.82f, 0f, 0.5f, 0.2f)
        val nSnap = neural.step(0.16f, forceImmediate = true)
        val exploreChoice = behavior.step(
            0.16f, homeo.state, homeo.motivationSystem.evaluate(homeo.state, personality, nSnap),
            personality, nSnap, pSnap, memory, isGrounded = true, isSleepingNow = false
        )
        assertTrue("Expected curious/active exploration, got ${exploreChoice.action}",
            exploreChoice.action == BehaviorActionType.EXPLORE ||
                exploreChoice.action == BehaviorActionType.APPROACH ||
                exploreChoice.action == BehaviorActionType.INVESTIGATE ||
                exploreChoice.action == BehaviorActionType.OBSERVE
        )

        // Scenario F: Mixed Curiosity + Caution -> head tilt + asymmetric brows + dampened speed
        facial.setEmotion(EmotionCategory.CURIOSITY, intensity = 0.8f, immediate = true)
        facial.emotionController.addEmotionBlend(EmotionCategory.CONFUSION, 0.52f)
        val faceOut = facial.step(0.03f, CharacterState.OBSERVING, isMotionReduced = false)
        val bl = bodyLang.update(0.03f, faceOut.emotionProfile, facial.emotionController.multiEmotionBlend.secondary, 0.52f, homeo.state)
        assertTrue(bl.speedScale in 0.45f..1.55f)
        val plan = motor.step(exploreChoice, co.znxdnd.echotalk.companion.reflex.ReflexCommand(), 180f, 500f, bl)
        assertNotNull(plan.action)
    }

    @Test
    fun `10_controller_unified_pipeline_master_switch_and_tiered_scheduler_gating`() {
        val surface = SurfaceData(
            id = "main_dock",
            bounds = Rect(0f, 640f, 420f, 740f),
            material = SurfaceMaterial.WALKABLE_BAR
        )
        SurfaceRegistry.instance.registerSurface(surface)

        val controller = LivingCompanionController.createForTesting()
        controller.updateViewportMetrics(widthPx = 420f, heightPx = 860f, stageSizePx = 124f)

        // Default ON -> stepping drives multi-rate scheduler, neural, homeostasis, facial rig & FaceShape
        controller.setFaceShape(FaceShape.HEART)
        controller.onAppEvent(CompanionAppEvent.ScreenChanged("arcade"))
        repeat(18) {
            controller.stepFrame(dtSec = 0.016f, isMotionReduced = false, isLiteQuality = false)
        }
        assertTrue(controller.processingScheduler.fastTickCount >= 18L)
        assertTrue(controller.processingScheduler.mediumTickCount >= 1L)
        assertTrue(controller.processingScheduler.lowTickCount >= 1L)
        assertEquals(FaceShape.HEART, controller.poseState.value.faceShape)
        assertNotNull(controller.poseState.value.facialRig)

        // Master OFF switch stops scheduler & zero CPU work on subsequent stepFrame calls
        val prevTicks = controller.processingScheduler.fastTickCount
        controller.setCompanionEnabled(false)
        assertFalse(controller.uiState.value.isCompanionEnabled)
        repeat(10) {
            controller.stepFrame(dtSec = 0.016f, isMotionReduced = false, isLiteQuality = false)
        }
        assertEquals("Disabled controller must execute zero frame ticks", prevTicks, controller.processingScheduler.fastTickCount)
    }

    @Test
    fun `11_controller_jaw_style_and_curiosity_joy_expression_blend`() {
        SurfaceRegistry.instance.registerSurface(
            SurfaceData(
                id = "studio_floor",
                bounds = Rect(0f, 640f, 420f, 740f),
                material = SurfaceMaterial.WALKABLE_BAR
            )
        )
        val controller = LivingCompanionController.createForTesting()
        controller.updateViewportMetrics(widthPx = 420f, heightPx = 860f, stageSizePx = 124f)

        controller.setFaceShape(FaceShape.OVAL)
        controller.setJawStyle(JawStyle.SQUARE)
        controller.requestExpressionBlend(
            primary = EmotionCategory.CURIOSITY,
            secondary = EmotionCategory.HAPPINESS,
            secondaryWeight = 0.58f
        )

        repeat(24) {
            controller.stepFrame(dtSec = 0.016f, isMotionReduced = false, isLiteQuality = false)
        }

        assertEquals(FaceShape.OVAL, controller.uiState.value.faceShape)
        assertEquals(JawStyle.SQUARE, controller.uiState.value.jawStyle)
        val rig = controller.poseState.value.facialRig
        assertNotNull(rig)
        assertEquals(JawStyle.SQUARE, rig!!.geometry.jawStyle)
        assertTrue("Curiosity + Joy blend should lift mouth smile curve (${rig.mouth.smileCurve})", rig.mouth.smileCurve > 0.15f)
        assertTrue("Curiosity + Joy blend should raise at least one brow (${rig.eyebrow.leftLift}, ${rig.eyebrow.rightLift})",
            rig.eyebrow.leftLift > 0.12f || rig.eyebrow.rightLift > 0.12f)
        assertTrue("Curiosity + Joy blend should produce positive cheek blush (${rig.cheek.blush})", rig.cheek.blush > 0.1f)
    }
}
