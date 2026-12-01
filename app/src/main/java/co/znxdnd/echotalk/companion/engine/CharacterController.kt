package co.znxdnd.echotalk.companion.engine

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import co.znxdnd.echotalk.companion.awareness.AttentionController
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.EnvironmentAwarenessController
import co.znxdnd.echotalk.companion.awareness.GazeController
import co.znxdnd.echotalk.companion.awareness.TouchAwarenessController
import co.znxdnd.echotalk.companion.awareness.TouchEventData
import co.znxdnd.echotalk.companion.awareness.TouchInteractionType
import co.znxdnd.echotalk.companion.awareness.TouchReactionOutput
import co.znxdnd.echotalk.companion.behaviour.PersonalityTrait
import co.znxdnd.echotalk.companion.behaviour.PlayBehaviourController
import co.znxdnd.echotalk.companion.interaction.ElasticInteractionController
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.physics.CharacterCollider
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.PhysicalObjectSystem
import co.znxdnd.echotalk.companion.physics.PhysicalPostureMode
import co.znxdnd.echotalk.companion.physics.PhysicsConfig
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome
import co.znxdnd.echotalk.companion.physics.RecoveryAction
import co.znxdnd.echotalk.companion.physics.SafetyWatchdog
import co.znxdnd.echotalk.companion.physics.ScrollPhysicsMath
import co.znxdnd.echotalk.companion.physics.ScrollReactionAction
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.findNearestSafePlatform
import co.znxdnd.echotalk.companion.animation.LayeredAnimationPipeline
import co.znxdnd.echotalk.companion.model.CharacterState as RigModelCharacterState
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.CollisionBody
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import co.znxdnd.echotalk.companion.rig.SolvedCharacter3DPose
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.Vec3
import co.znxdnd.echotalk.companion.world.LivingWorldEngine
import co.znxdnd.echotalk.companion.world.LivingWorldState
import co.znxdnd.echotalk.companion.world.MovementStyle
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Central coordinator uniting the local engines:
 * 1. Rig & Model ([CharacterRig], [CharacterModel], [CollisionBody])
 * 2. Behaviour, Emotion, Personality & Living World ([BehaviourEngine], [AnimationDirector], [AnimationBlender], [EmotionController], [GazeController], [PlayBehaviourController], [LivingWorldEngine])
 * 3. Physics, Objects, Climbing & UI Interaction ([PhysicsEngine], [PhysicalObjectSystem], [ClimbingController], [SecondaryPhysicsController], [UIInteractionController], [ElasticInteractionController])
 * 4. Environmental/Touch Awareness & Rendering ([EnvironmentAwarenessController], [TouchAwarenessController], [AttentionController], [RenderingEngineSystem])
 *
 * Executes 100% locally on device without any server dependency.
 */
class CharacterController(
    val model: CharacterModel = CharacterModel(),
    val rig: CharacterRig = CharacterRig.createDefaultCompanionRig(),
    val collisionBody: CollisionBody = CollisionBody(),
    val behaviourEngine: BehaviourEngine = BehaviourEngine(),
    val physicsEngine: PhysicsEngine = PhysicsEngine(PhysicsConfig()),
    val climbingController: ClimbingController = ClimbingController(climbSpeedPxPerSec = model.climbSpeed),
    val renderingEngine: RenderingEngineSystem = RenderingEngineSystem(),
    val emotionController: EmotionController = EmotionController(),
    val environmentAwareness: EnvironmentAwarenessController = EnvironmentAwarenessController(),
    val gazeController: GazeController = GazeController(),
    val uiInteractionController: UIInteractionController = UIInteractionController(),
    val playBehaviourController: PlayBehaviourController = PlayBehaviourController(),
    val priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance,
    val touchAwarenessController: TouchAwarenessController = TouchAwarenessController(priorityManager = priorityManager),
    val physicalObjectSystem: PhysicalObjectSystem = PhysicalObjectSystem(),
    val livingWorldEngine: LivingWorldEngine = LivingWorldEngine(),
    val attentionController: AttentionController = AttentionController(gazeController = gazeController),
    val animationRecovery: AnimationRecoveryController = AnimationRecoveryController(behaviourEngine.blender),
    val safetyWatchdog: SafetyWatchdog = SafetyWatchdog()
) {
    var worldX: Float = 200f
        private set
    var worldY: Float = 300f
        private set

    var lastPhysicsOutcome: PhysicsStepOutcome? = null
        private set
    var lastContactResult: ContactResult? = null
        private set
    var currentPose: AnimationPose = AnimationPose()
        private set
    var currentPose3D: SolvedCharacter3DPose = SolvedCharacter3DPose()
        private set
    var lastWorldState: LivingWorldState = LivingWorldState()
        private set
    var cameraYawDeg: Float = 0f
        private set
    var cameraPitchDeg: Float = -5f
        private set

    private var blendFromPose: AnimationPose = AnimationPose()
    private var blendAlpha: Float = 1f
    private var inputMoveX: Float = 0f
    private var inputMoveY: Float = 0f
    private var hasActiveDrive: Boolean = false
    private var viewportWidth: Float = 0f
    private var viewportHeight: Float = 0f
    private var locomotionStrideAccumPx: Float = 0f
    private var manualReleaseCoastSec: Float = 0f
    private var simClockSec: Float = 0f
    private val attentionCandidatesScratch = ArrayList<AttentionTarget>(3)
    private val pullUpScratchRegistry = SurfaceRegistry()

    val currentState: CharacterState get() = behaviourEngine.director.currentState
    val climbingState: ClimbingState get() = climbingController.state
    val isPaused: Boolean get() = physicsEngine.isPaused || renderingEngine.scheduler.isPaused

    fun setCameraViewAngle(yawDeg: Float, pitchDeg: Float = -5f) {
        cameraYawDeg = KinematicsSanitizer.sanitizeFloat(yawDeg, 0f, -180f, 180f)
        cameraPitchDeg = KinematicsSanitizer.sanitizeFloat(pitchDeg, -5f, -45f, 45f)
    }

    fun setPosition(x: Float, y: Float) {
        worldX = KinematicsSanitizer.sanitizeFloat(x, 200f, -4000f, 8000f)
        worldY = KinematicsSanitizer.sanitizeFloat(y, 300f, -4000f, 8000f)
        physicsEngine.velocityX = 0f
        physicsEngine.velocityY = 0f
        physicsEngine.syncWorldPosition(worldX, worldY)
    }

    fun setMovementInput(moveX: Float, moveY: Float = 0f) {
        inputMoveX = KinematicsSanitizer.sanitizeFloat(moveX, 0f, -1f, 1f)
        inputMoveY = KinematicsSanitizer.sanitizeFloat(moveY, 0f, -1f, 1f)
        hasActiveDrive = abs(inputMoveX) > 0.01f || abs(inputMoveY) > 0.01f
        if (hasActiveDrive) {
            manualReleaseCoastSec = 0f
        }
    }

    fun clearMovementInput() {
        if (hasActiveDrive) {
            manualReleaseCoastSec = 1.0f
            livingWorldEngine.pauseAndRecoverSafe()
        }
        inputMoveX = 0f
        inputMoveY = 0f
        hasActiveDrive = false
    }

    fun setPersonalityTrait(trait: PersonalityTrait, value: Float) {
        livingWorldEngine.personalityEngine.setTrait(trait, value)
    }

    fun dispatchTouchEvent(event: TouchEventData): TouchReactionOutput {
        val reaction = touchAwarenessController.onPointerEvent(event, worldX, worldY)
        if (event.type == TouchInteractionType.TAP || event.type == TouchInteractionType.PRESS) {
            val hitObj = physicalObjectSystem.handleUserTapNearObject(Offset(event.position.x, event.position.y))
            if (hitObj != null) {
                emotionController.recordEmotionEvent(
                    EmotionEvent("object_play_success", EmotionCategory.PLAYFULNESS, 0.75f, event.timestampMs)
                )
            }
            if (uiInteractionController.motionState.phase != co.znxdnd.echotalk.companion.interaction.ContactState.NO_CONTACT) {
                uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
                animationRecovery.beginRecovery(currentPose)
            }
        }
        reaction.suggestedEmotion?.let { emo ->
            emotionController.setEmotion(emo, intensity = 0.75f, holdDurationSec = 1.6f, priority = 3)
        }
        return reaction
    }

    fun jump(): Boolean {
        if (climbingController.isActivelyHolding()) {
            climbingController.releaseGrip()
        } else if (!physicsEngine.isGrounded) {
            return false
        }
        physicsEngine.applyJumpImpulse()
        behaviourEngine.director.transition(CharacterState.JUMPING, AnimationPriority.CRITICAL)
        emotionController.processTrigger(EmotionTriggerContext("tap_body"))
        return true
    }

    fun jumpWithAnticipation(): Boolean {
        if (climbingController.isActivelyHolding()) {
            climbingController.releaseGrip()
        } else if (!physicsEngine.isGrounded) {
            return false
        }
        val started = physicsEngine.startJumpWithAnticipation()
        if (started) {
            behaviourEngine.director.transition(CharacterState.JUMPING, AnimationPriority.CRITICAL)
            emotionController.processTrigger(EmotionTriggerContext("tap_body"))
        }
        return started
    }

    fun hopTo(targetX: Float, targetY: Float = worldY): Boolean {
        if (!physicsEngine.isGrounded || climbingController.isActivelyHolding()) return false
        val dx = KinematicsSanitizer.sanitizeFloat(targetX - worldX, 60f, -500f, 500f)
        val dy = KinematicsSanitizer.sanitizeFloat(targetY - worldY, 0f, -300f, 300f)
        val hopVelY = if (dy < -12f) -310f else -245f
        physicsEngine.applyHopImpulse(targetDx = dx, hopHeightVel = hopVelY, forwardSpeed = 165f)
        behaviourEngine.director.transition(CharacterState.HOPPING, AnimationPriority.CRITICAL)
        return true
    }

    fun grabNearestSurface(registry: SurfaceRegistry = SurfaceRegistry.instance): Boolean {
        val candidate = climbingController.evaluateReach(worldX, worldY, collisionBody, registry) ?: return false
        climbingController.attachGrip(candidate, worldX, worldY)
        physicsEngine.velocityX = 0f
        physicsEngine.velocityY = 0f
        physicsEngine.isGrounded = false
        val targetState = if (candidate.isClimbable) CharacterState.CLIMBING else CharacterState.HANGING
        behaviourEngine.director.transition(targetState, AnimationPriority.CRITICAL)
        emotionController.setEmotion(EmotionCategory.FOCUSED, intensity = 0.78f, holdDurationSec = 1.6f)
        return true
    }

    fun releaseGrip() {
        climbingController.releaseGrip()
        behaviourEngine.director.transition(CharacterState.FALLING, AnimationPriority.CRITICAL)
    }

    fun startPullUp(): Boolean {
        val preview = climbingController.pullUp(worldX, worldY) ?: return false
        if (!preview.first.isFinite() || !preview.second.isFinite()) return false
        physicsEngine.setPostureMode(PhysicalPostureMode.CLIMBING)
        behaviourEngine.director.transition(CharacterState.PULLING_UP, AnimationPriority.CRITICAL)
        return true
    }

    fun pullUpFromGrip(): Boolean {
        val gripSurface = climbingController.activeGripSurface ?: return false
        climbingController.pullUp(worldX, worldY) ?: return false
        pullUpScratchRegistry.clear()
        pullUpScratchRegistry.registerSurface(gripSurface)

        var curX = worldX
        var curY = worldY
        var completed = false
        for (i in 0 until 40) {
            val step = climbingController.stepClimbing(
                dtSec = 0.04f,
                currentX = curX,
                currentY = curY,
                inputMoveX = 0f,
                inputMoveY = -1f,
                body = collisionBody,
                registry = pullUpScratchRegistry
            )
            curX = step.nextX
            curY = step.nextY
            if (step.completedPullUp) {
                completed = true
                break
            }
            if (step.state != ClimbingState.PULLING_UP) {
                break
            }
        }
        if (!completed) return false

        worldX = curX
        worldY = curY
        physicsEngine.syncWorldPosition(worldX, worldY)
        physicsEngine.isGrounded = true
        physicsEngine.velocityX = 0f
        physicsEngine.velocityY = 0f
        physicsEngine.setPostureMode(PhysicalPostureMode.STANDING)
        behaviourEngine.director.transition(CharacterState.LANDING, AnimationPriority.MOVEMENT)
        emotionController.processTrigger(EmotionTriggerContext("pull_success"))
        return true
    }

    fun dispatchEvent(event: CharacterEvent): Boolean {
        return when (event) {
            is CharacterEvent.AppBackgrounded -> {
                pause()
                animationRecovery.beginRecovery(currentPose)
                livingWorldEngine.pauseAndRecoverSafe()
                uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
                behaviourEngine.handleEvent(event)
            }
            is CharacterEvent.AppForegrounded -> {
                resume()
                behaviourEngine.handleEvent(event)
            }
            is CharacterEvent.UserTap -> {
                emotionController.processTrigger(
                    EmotionTriggerContext(if (event.isHead) "tap_head" else "tap_body", nearUserTap = true)
                )
                animationRecovery.beginRecovery(currentPose)
                uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
                behaviourEngine.handleEvent(event)
            }
            is CharacterEvent.LostSupport -> {
                emotionController.processTrigger(EmotionTriggerContext("surface_vanished"))
                behaviourEngine.handleEvent(event)
            }
            else -> behaviourEngine.handleEvent(event)
        }
    }

    fun onViewportResized(width: Float, height: Float, registry: SurfaceRegistry = SurfaceRegistry.instance) {
        if (!width.isFinite() || !height.isFinite() || width <= 1f || height <= 1f) return
        viewportWidth = width
        viewportHeight = height
        worldX = KinematicsSanitizer.sanitizeFloat(
            worldX,
            width * 0.5f,
            collisionBody.width * 0.5f,
            (width - collisionBody.width * 0.5f).coerceAtLeast(collisionBody.width * 0.5f)
        )
        worldY = KinematicsSanitizer.sanitizeFloat(worldY, height * 0.75f, 0f, height)
        // Step zero-drive collision evaluation so character drops cleanly if surface shifted out from under them
        stepFrame(0.016f, registry)
    }

    fun pause() {
        physicsEngine.pause()
        renderingEngine.scheduler.pause()
    }

    fun resume() {
        physicsEngine.resume()
        renderingEngine.scheduler.resume()
    }

    fun stepFrame(
        dtSec: Float,
        registry: SurfaceRegistry = SurfaceRegistry.instance,
        interactiveRegistry: InteractiveElementRegistry = InteractiveElementRegistry.instance
    ): PhysicsStepOutcome {
        val safeInputDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.08f)
        val scheduledDt = renderingEngine.scheduler.advance(safeInputDt)
        val effectiveDt = if (isPaused) 0f else KinematicsSanitizer.sanitizeFloat(scheduledDt, 0f, 0f, 0.08f)
        val isLite = renderingEngine.scheduler.performanceProfile == EnginePerformanceProfile.LITE
        val safeW = if (viewportWidth.isFinite() && viewportWidth > 10f) viewportWidth else 420f
        val safeH = if (viewportHeight.isFinite() && viewportHeight > 10f) viewportHeight else 860f

        // Sanitize position if corrupt before any engine reads it
        if (!worldX.isFinite() || !worldY.isFinite()) {
            safetyWatchdog.recordFault("non_finite_position")
            val safeSpot = registry.findNearestSafePlatform(safeW * 0.5f, safeH * 0.72f, safeW, safeH)
            worldX = safeSpot.x
            worldY = safeSpot.y
            physicsEngine.reset()
        }

        if (effectiveDt > 0f) {
            simClockSec += effectiveDt
            registry.advanceFrameMotion(effectiveDt)
            if (climbingController.state == ClimbingState.NONE) {
                val curAct = lastWorldState.currentActivity
                climbingController.restoreStamina(
                    dtSec = effectiveDt,
                    isResting = curAct == ActivityState.SLEEPING || curAct == ActivityState.RESTING || curAct == ActivityState.SITTING,
                    isStandingOrIdle = physicsEngine.isGrounded && !hasActiveDrive,
                    energyLevel = livingWorldEngine.routineController.energyLevel
                )
            }
        }

        // 0. Step lightweight interactive physical objects on shared gravity & collision registry
        if (effectiveDt > 0f) {
            physicalObjectSystem.step(
                dtSec = effectiveDt,
                viewportWidth = if (viewportWidth > 0f) viewportWidth else 420f,
                viewportHeight = if (viewportHeight > 0f) viewportHeight else 860f,
                characterX = worldX,
                characterY = worldY,
                facingRight = physicsEngine.velocityX >= 0f,
                physicsEngine = physicsEngine,
                surfaceRegistry = registry,
                spawnDefaultsIfEmpty = viewportWidth > 120f && viewportHeight > 160f,
                isPaused = isPaused
            )
        }

        // 1. Evaluate spatial awareness, touch awareness + interactive UI changes
        val envSnapshot = if (effectiveDt > 0f) {
            environmentAwareness.evaluateEnvironment(
                characterX = worldX,
                characterY = worldY,
                currentSupport = physicsEngine.standingSurface,
                lostSupportThisFrame = lastPhysicsOutcome?.lostSupportThisFrame == true,
                surfaceRegistry = registry,
                interactiveRegistry = interactiveRegistry,
                priorityManager = priorityManager
            )
        } else {
            environmentAwareness.lastSnapshot
        }

        val touchReaction = if (effectiveDt > 0f) {
            touchAwarenessController.step(effectiveDt, worldX, worldY)
        } else {
            touchAwarenessController.lastReaction
        }

        // 2. Step playful behaviours, living-world daily routine & elastic UI interaction
        val worldState = if (effectiveDt > 0f && !hasActiveDrive) {
            livingWorldEngine.step(
                dtSec = effectiveDt,
                characterX = worldX,
                characterY = worldY,
                viewportWidth = if (viewportWidth > 0f) viewportWidth else 420f,
                viewportHeight = if (viewportHeight > 0f) viewportHeight else 860f,
                isGrounded = physicsEngine.isGrounded,
                climbingState = climbingController.state,
                currentSupport = physicsEngine.standingSurface,
                envSnapshot = envSnapshot,
                touchReaction = touchReaction,
                moodState = emotionController.moodState,
                surfaceRegistry = registry,
                interactiveRegistry = interactiveRegistry,
                objectSystem = physicalObjectSystem,
                uiInteractionController = uiInteractionController,
                priorityManager = priorityManager,
                isVisible = true,
                isLiteMode = isLite,
                onEmotionEvent = { evt -> emotionController.recordEmotionEvent(evt) },
                staminaRatio = climbingController.gripStamina,
                viewportTopPx = 0f,
                viewportBottomPx = safeH
            )
        } else {
            lastWorldState
        }
        lastWorldState = worldState

        if (effectiveDt > 0f && !hasActiveDrive) {
            when (worldState.scrollReaction) {
                ScrollReactionAction.OFFSCREEN_RECOVER_IDLE -> {
                    climbingController.releaseGrip()
                    uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                    val safeSpot = worldState.activeTargetPoint ?: registry.findNearestSafePlatform(worldX, worldY, safeW, safeH)
                    worldX = safeSpot.x
                    worldY = safeSpot.y
                    physicsEngine.velocityX = 0f
                    physicsEngine.velocityY = 0f
                    physicsEngine.syncWorldPosition(worldX, worldY)
                    physicsEngine.isGrounded = true
                    behaviourEngine.director.transition(CharacterState.IDLE, AnimationPriority.CRITICAL)
                }
                ScrollReactionAction.SLIP_DOWN -> {
                    if (climbingController.isActivelyHolding()) {
                        val surfMotion = registry.getSurfaceMotion(climbingController.activeGripSurface?.id)
                        climbingController.releaseGrip()
                        physicsEngine.velocityX = (surfMotion.vx * 0.5f).coerceIn(-260f, 260f)
                        physicsEngine.velocityY = maxOf(40f, surfMotion.vy * 0.4f)
                        physicsEngine.isGrounded = false
                    }
                }
                else -> {}
            }
        }

        if (effectiveDt > 0f && !hasActiveDrive &&
            worldState.currentActivity == ActivityState.CLIMBING &&
            !climbingController.isActivelyHolding() &&
            climbingController.gripStamina >= ScrollPhysicsMath.LOW_STAMINA_CLIMB_THRESHOLD
        ) {
            grabNearestSurface(registry)
        }

        attentionCandidatesScratch.clear()
        touchReaction.attentionTarget?.let { attentionCandidatesScratch.add(it) }
        worldState.attentionTarget?.let { attentionCandidatesScratch.add(it) }
        envSnapshot.suggestedAttentionTarget?.let { attentionCandidatesScratch.add(it) }
        val gazeOut = attentionController.prioritizeAndLook(
            candidates = attentionCandidatesScratch,
            dtSec = effectiveDt,
            characterX = worldX,
            characterHeadY = worldY - collisionBody.height * 0.72f
        )

        if (effectiveDt > 0f) {
            gazeController.activeTarget?.let { target ->
                playBehaviourController.personalityState.updateEmotionAndAttention(
                    emotionController.currentEmotion,
                    target.id
                )
            }
        }

        val playDirective = if (effectiveDt > 0f && !hasActiveDrive) {
            playBehaviourController.step(
                dtSec = effectiveDt,
                characterX = worldX,
                characterY = worldY,
                isGrounded = physicsEngine.isGrounded,
                snapshot = envSnapshot,
                uiInteractionController = uiInteractionController,
                priorityManager = priorityManager,
                interactiveRegistry = interactiveRegistry
            )
        } else {
            playBehaviourController.activeDirective
        }

        val uiMotion = if (effectiveDt > 0f) {
            uiInteractionController.step(
                dtSec = effectiveDt,
                characterX = worldX,
                characterY = worldY,
                characterVelocityX = physicsEngine.velocityX,
                body = collisionBody,
                surfaceRegistry = registry,
                interactiveRegistry = interactiveRegistry
            )
        } else {
            uiInteractionController.motionState
        }

        uiInteractionController.lastInteractionEvent?.let { evt ->
            emotionController.processTrigger(EmotionTriggerContext(evt))
        }
        (worldState.suggestedEmotion ?: playDirective.emotionToExpress)?.let { emotion ->
            if (effectiveDt > 0f) {
                emotionController.setEmotion(
                    emotion,
                    intensity = (0.72f * livingWorldEngine.personalityEngine.expressivenessMultiplier()).coerceIn(0.4f, 0.95f),
                    holdDurationSec = 1.6f,
                    priority = 1
                )
            }
        }
        val emotionProfile = emotionController.step(effectiveDt)

        // 2.5 Arbitrate autonomous locomotion cleanly so playBehaviourController never fights LivingWorldEngine
        val isCoastingAfterManualRelease = manualReleaseCoastSec > 0f
        if (effectiveDt > 0f && manualReleaseCoastSec > 0f) {
            manualReleaseCoastSec = (manualReleaseCoastSec - effectiveDt).coerceAtLeast(0f)
        }
        val worldDrivingLocomotion = abs(worldState.moveDirectionX) > 0.01f
        val uiDrivingLocomotion = uiInteractionController.motionState.phase != co.znxdnd.echotalk.companion.interaction.ContactState.NO_CONTACT
        val rawAutonomousX = when {
            isCoastingAfterManualRelease -> 0f
            uiDrivingLocomotion -> uiMotion.desiredMoveX
            worldDrivingLocomotion -> worldState.moveDirectionX
            else -> playDirective.moveDirectionX
        }
        val combinedDriveX = KinematicsSanitizer.sanitizeFloat(
            if (hasActiveDrive) inputMoveX else rawAutonomousX,
            0f,
            -1f,
            1f
        )
        val combinedDriveY = KinematicsSanitizer.sanitizeFloat(
            if (hasActiveDrive) {
                inputMoveY
            } else if (isCoastingAfterManualRelease) {
                0f
            } else if (climbingController.isActivelyHolding() && worldState.currentActivity == ActivityState.CLIMBING) {
                -0.55f
            } else {
                worldState.moveDirectionY
            },
            0f,
            -1f,
            1f
        )
        val shouldDrive = hasActiveDrive || (!isCoastingAfterManualRelease && abs(combinedDriveX) > 0.01f)

        // 2.6 Self-recovery & stuck-obstacle watchdog evaluation
        if (effectiveDt > 0f && !hasActiveDrive) {
            when (val safety = safetyWatchdog.evaluate(
                dtSec = effectiveDt,
                x = worldX,
                y = worldY,
                viewportW = safeW,
                viewportH = safeH,
                desiredMoveX = combinedDriveX,
                isGrounded = physicsEngine.isGrounded,
                isClimbing = climbingController.isActivelyHolding(),
                surfaceRegistry = registry
            )) {
                else -> {
                    when (safety.action) {
                        RecoveryAction.RESET_NON_FINITE_KINEMATICS -> {
                            val spot = safety.suggestedSafePoint ?: Offset(safeW * 0.5f, safeH * 0.72f)
                            worldX = spot.x
                            worldY = spot.y
                            physicsEngine.reset()
                            climbingController.releaseGrip()
                            livingWorldEngine.pauseAndRecoverSafe()
                        }
                        RecoveryAction.GLIDE_TO_SAFE_SUPPORT -> {
                            climbingController.releaseGrip()
                            uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                            val spot = safety.suggestedSafePoint
                            if (spot != null && (worldY > safeH + 80f || worldY < -80f)) {
                                worldX = spot.x
                                worldY = safeH * 0.25f
                                physicsEngine.syncWorldPosition(worldX, worldY)
                                physicsEngine.velocityY = 40f
                                physicsEngine.isGliding = true
                            } else if (spot != null) {
                                physicsEngine.isGliding = true
                                physicsEngine.velocityY = minOf(physicsEngine.velocityY, 95f)
                                val steerDir = kotlin.math.sign(spot.x - worldX)
                                if (abs(spot.x - worldX) > 6f) {
                                    physicsEngine.addExternalForce(steerDir * 420f, -120f)
                                }
                            }
                        }
                        RecoveryAction.ABORT_BLOCKED_TARGET -> {
                            climbingController.releaseGrip()
                            uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                            worldState.activeTargetId?.let {
                                livingWorldEngine.uniqueDecision.markTargetTemporarilyBlocked(it, 9_000L)
                            }
                            livingWorldEngine.pauseAndRecoverSafe()
                        }
                        RecoveryAction.HOP_OVER_OBSTACLE -> {
                            val vault = climbingController.attemptLedgeVault(worldX, worldY, safety.hopDirectionX, collisionBody, registry)
                            if (vault != null) {
                                physicsEngine.applyHopImpulse(targetDx = safety.hopDirectionX * 64f, hopHeightVel = -290f, forwardSpeed = 165f)
                            } else {
                                physicsEngine.applyHopImpulse(targetDx = safety.hopDirectionX * 56f, hopHeightVel = -245f, forwardSpeed = 155f)
                            }
                            behaviourEngine.director.transition(CharacterState.HOPPING, AnimationPriority.CRITICAL)
                        }
                        RecoveryAction.NONE -> {}
                    }
                }
            }
        }

        // Auto ledge-vault when walking into a low UI card edge
        if (effectiveDt > 0f && physicsEngine.isGrounded && shouldDrive && !climbingController.isActivelyHolding()) {
            val wallCheck = CharacterCollider.evaluateCollisions(worldX, worldY, collisionBody, registry, physicsEngine.velocityY)
            if ((combinedDriveX > 0.1f && wallCheck.rightWallSurface != null) ||
                (combinedDriveX < -0.1f && wallCheck.leftWallSurface != null)
            ) {
                val vault = climbingController.attemptLedgeVault(worldX, worldY, combinedDriveX, collisionBody, registry)
                if (vault != null) {
                    physicsEngine.applyHopImpulse(targetDx = combinedDriveX * 60f, hopHeightVel = -280f, forwardSpeed = 160f)
                    behaviourEngine.director.transition(CharacterState.HOPPING, AnimationPriority.CRITICAL)
                }
            }
        }

        // Auto ledge-catch if falling past a grabbable edge while holding grab / vertical climb input
        if (!physicsEngine.isGrounded &&
            !climbingController.isActivelyHolding() &&
            physicsEngine.velocityY > 20f &&
            combinedDriveY < 0f
        ) {
            val ledge = climbingController.canCatchLedge(worldX, worldY, physicsEngine.velocityY, collisionBody, registry)
            if (ledge != null) {
                climbingController.attachGrip(ledge, worldX, worldY)
            }
        }

        val previousState = currentState
        val prevWorldX = worldX
        behaviourEngine.director.setEmotionTimeScale(emotionProfile.personalityBehavior.cadenceMultiplier)
        if (abs(uiMotion.reactionForceX) > 0.05f || abs(uiMotion.reactionForceY) > 0.05f) {
            physicsEngine.addExternalForce(uiMotion.reactionForceX, uiMotion.reactionForceY)
        }
        val emoForceScale = emotionProfile.personalityBehavior.forceMultiplier.coerceIn(0.45f, 1.65f)
        val emoMaxDriveSpeed = physicsEngine.config.maxHorizontalSpeed *
            emotionProfile.personalityBehavior.movementSpeedMultiplier.coerceIn(0.45f, 1.65f)
        val leaningSurfId = when {
            climbingController.isActivelyHolding() -> null
            uiInteractionController.motionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.ESTABLISHED_GRAB ||
                uiInteractionController.motionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.PULLING_ACTIVE ->
                uiInteractionController.motionState.targetElementId
            else -> lastContactResult?.leftWallSurface?.id ?: lastContactResult?.rightWallSurface?.id
        }
        val outcome = physicsEngine.stepSimulation(
            dtSec = effectiveDt,
            currentX = worldX,
            currentY = worldY,
            body = collisionBody,
            registry = registry,
            headTiltDeg = emotionProfile.headTiltDeg + gazeOut.headTiltDeg,
            torsoLeanDeg = emotionProfile.bodyLeanDeg + uiMotion.counterbalanceLeanDeg + emotionProfile.personalityBehavior.spineSlouchDeg * 0.4f,
            isLiteMode = isLite,
            climbingController = climbingController,
            inputMoveX = combinedDriveX * emoForceScale,
            inputMoveY = combinedDriveY,
            applyInputDrive = shouldDrive,
            desiredYawDeg = if (!hasActiveDrive && abs(combinedDriveX) < 0.05f) worldState.desiredYawDeg else null,
            maxDriveSpeedPx = emoMaxDriveSpeed,
            leaningSurfaceId = leaningSurfId,
            staminaRatio = climbingController.gripStamina,
            energyLevel = livingWorldEngine.routineController.energyLevel,
            flingVariationSeed = sin(simClockSec * 7.3f) * 0.22f
        )
        if (outcome.flungOffThisFrame) {
            behaviourEngine.director.transition(CharacterState.FALLING, AnimationPriority.CRITICAL)
        }

        worldX = outcome.x
        worldY = outcome.y
        if (viewportWidth > 0f) {
            worldX = KinematicsSanitizer.sanitizeFloat(
                worldX,
                safeW * 0.5f,
                collisionBody.width * 0.5f,
                (viewportWidth - collisionBody.width * 0.5f).coerceAtLeast(collisionBody.width * 0.5f)
            )
        }
        val actualHorizontalDispPx = abs(worldX - prevWorldX)
        if (actualHorizontalDispPx > 0.01f && outcome.isGrounded) {
            locomotionStrideAccumPx += actualHorizontalDispPx
        }
        lastPhysicsOutcome = outcome
        lastContactResult = outcome.contactResult

        behaviourEngine.director.synchronizeWithPhysics(outcome, climbingController.state)
        if (!hasActiveDrive && climbingController.state == ClimbingState.NONE && outcome.isGrounded) {
            val styleState = when (worldState.activeMovementStyle) {
                MovementStyle.HOP -> if (worldDrivingLocomotion) CharacterState.HOPPING else null
                MovementStyle.SLIDE -> if (worldDrivingLocomotion) CharacterState.SLIDING else null
                MovementStyle.TIPTOE -> if (worldDrivingLocomotion) CharacterState.TIPTOEING else null
                MovementStyle.TWIRL -> if (worldState.currentActivity == ActivityState.PLAYING_OBJECT || worldState.currentActivity == ActivityState.EXPLORING) CharacterState.TWIRLING else null
                MovementStyle.PEEK -> if (worldState.currentActivity == ActivityState.INTERACTING_UI || worldState.currentActivity == ActivityState.WATCHING_ACTIVITY) CharacterState.PEEKING else null
                MovementStyle.BALANCE -> if (outcome.balanceStability < 0.72f) CharacterState.BALANCING else null
                else -> null
            }
            val mappedActivityState = styleState ?: worldState.currentActivity.toCharacterState()
            if (mappedActivityState != CharacterState.WALKING && mappedActivityState != currentState) {
                behaviourEngine.director.transition(mappedActivityState, AnimationPriority.IDLE)
            }
        }
        // Prevent walking or running in place when horizontally blocked / zero displacement
        if (outcome.isGrounded &&
            (currentState == CharacterState.WALKING || currentState == CharacterState.RUNNING || currentState == CharacterState.TIPTOEING) &&
            actualHorizontalDispPx < 0.05f && abs(physicsEngine.velocityX) < 12f
        ) {
            behaviourEngine.director.transition(CharacterState.IDLE, AnimationPriority.CRITICAL)
        }
        behaviourEngine.stepIdleBehaviour(effectiveDt, outcome.isGrounded)

        if (currentState != previousState) {
            blendFromPose = currentPose
            blendAlpha = 0f
        }
        blendAlpha = (blendAlpha + effectiveDt * 8f).coerceAtMost(1f)
        val isDisplacementLockedGait = currentState == CharacterState.WALKING ||
            currentState == CharacterState.RUNNING ||
            currentState == CharacterState.TIPTOEING
        val posePhaseArg = if (isDisplacementLockedGait) {
            // 1 stride cycle per ~28px displaced so steps strictly correspond to distance moved
            locomotionStrideAccumPx * 0.0112f
        } else {
            renderingEngine.scheduler.totalElapsedSec
        }
        val baseTargetPose = behaviourEngine.generateTargetPose(
            currentState,
            posePhaseArg
        )
        val articulatedPose = applyInteractionAndEmotionToPose(
            basePose = baseTargetPose,
            emotion = emotionProfile,
            headTiltExtra = gazeOut.headTiltDeg + maxOf(playDirective.peekLeanDeg, worldState.peekLeanDeg) * 0.4f,
            counterbalanceLeanDeg = uiMotion.counterbalanceLeanDeg,
            armReach = uiMotion.armReachProgress,
            stretchFactor = maxOf(playDirective.stretchFactor, worldState.stretchFactor)
        )
        val targetOrTransition = if (blendAlpha < 1f) {
            behaviourEngine.blender.blend(blendFromPose, articulatedPose, blendAlpha)
        } else {
            // Smooth micro-filter even within states so gaze/emotion shifts stay silky
            val smoothAlpha = if (effectiveDt > 0f) (1f - exp(-22f * effectiveDt)).coerceIn(0.25f, 1f) else 1f
            behaviourEngine.blender.blend(currentPose, articulatedPose, smoothAlpha)
        }
        currentPose = if (effectiveDt > 0f) {
            animationRecovery.stepRecovery(targetOrTransition, effectiveDt)
        } else {
            targetOrTransition
        }

        val torsoTf = currentPose.partTransforms[CharacterRig.PART_TORSO] ?: RigTransform2D()
        val lArmTf = currentPose.partTransforms[CharacterRig.PART_LEFT_ARM] ?: RigTransform2D()
        val rArmTf = currentPose.partTransforms[CharacterRig.PART_RIGHT_ARM] ?: RigTransform2D()
        val lLegTf = currentPose.partTransforms[CharacterRig.PART_LEFT_LEG] ?: RigTransform2D()
        val rLegTf = currentPose.partTransforms[CharacterRig.PART_RIGHT_LEG] ?: RigTransform2D()
        val headTf = currentPose.partTransforms[CharacterRig.PART_HEAD] ?: RigTransform2D()
        val rootTf = currentPose.partTransforms[CharacterRig.PART_ROOT] ?: RigTransform2D()

        val rigUnitPx = 1f / 0.65f
        val handTargetLocal: Vec3? = uiMotion.targetHandWorldPos?.let { target ->
            val converted = IKSolver3D.worldDeltaToCharacterLocal(
                dxPx = target.x - worldX,
                dyPx = target.y - worldY,
                dzUnits = 12f,
                unitPx = rigUnitPx,
                bodyYawDeg = outcome.bodyYawDeg
            )
            Vec3(
                x = KinematicsSanitizer.sanitizeFloat(converted.x, 12f, -26f, 26f),
                y = KinematicsSanitizer.sanitizeFloat(converted.y, -32f, -64f, -8f),
                z = KinematicsSanitizer.sanitizeFloat(converted.z, 12f, -24f, 24f)
            )
        }
        val reachRightSide = (uiMotion.targetHandWorldPos?.x ?: worldX) >= worldX
        val isClimbingActive = climbingController.isActivelyHolding()
        val finalLeftHandLocal = if (isClimbingActive) {
            climbingController.leftHandAnchor?.let { anchor ->
                val c = IKSolver3D.worldDeltaToCharacterLocal(
                    dxPx = anchor.x - worldX,
                    dyPx = anchor.y - worldY,
                    dzUnits = 11f,
                    unitPx = rigUnitPx,
                    bodyYawDeg = outcome.bodyYawDeg
                )
                Vec3(
                    x = KinematicsSanitizer.sanitizeFloat(c.x, -10f, -24f, 24f),
                    y = KinematicsSanitizer.sanitizeFloat(c.y, -48f, -64f, -10f),
                    z = KinematicsSanitizer.sanitizeFloat(c.z, 11f, -22f, 22f)
                )
            }
        } else if (!reachRightSide) handTargetLocal else null
        val finalRightHandLocal = if (isClimbingActive) {
            climbingController.rightHandAnchor?.let { anchor ->
                val c = IKSolver3D.worldDeltaToCharacterLocal(
                    dxPx = anchor.x - worldX,
                    dyPx = anchor.y - worldY,
                    dzUnits = 11f,
                    unitPx = rigUnitPx,
                    bodyYawDeg = outcome.bodyYawDeg
                )
                Vec3(
                    x = KinematicsSanitizer.sanitizeFloat(c.x, 10f, -24f, 24f),
                    y = KinematicsSanitizer.sanitizeFloat(c.y, -48f, -64f, -10f),
                    z = KinematicsSanitizer.sanitizeFloat(c.z, 11f, -22f, 22f)
                )
            }
        } else if (reachRightSide) handTargetLocal else null
        val climbLeftFootLocal = if (isClimbingActive) {
            climbingController.leftFootAnchor?.let { anchor ->
                val c = IKSolver3D.worldDeltaToCharacterLocal(
                    dxPx = anchor.x - worldX,
                    dyPx = anchor.y - worldY,
                    dzUnits = 7f,
                    unitPx = rigUnitPx,
                    bodyYawDeg = outcome.bodyYawDeg
                )
                Vec3(
                    x = KinematicsSanitizer.sanitizeFloat(c.x, -6f, -20f, 20f),
                    y = KinematicsSanitizer.sanitizeFloat(c.y, -6f, -28f, 4f),
                    z = KinematicsSanitizer.sanitizeFloat(c.z, 7f, -18f, 18f)
                )
            }
        } else null
        val climbRightFootLocal = if (isClimbingActive) {
            climbingController.rightFootAnchor?.let { anchor ->
                val c = IKSolver3D.worldDeltaToCharacterLocal(
                    dxPx = anchor.x - worldX,
                    dyPx = anchor.y - worldY,
                    dzUnits = 7f,
                    unitPx = rigUnitPx,
                    bodyYawDeg = outcome.bodyYawDeg
                )
                Vec3(
                    x = KinematicsSanitizer.sanitizeFloat(c.x, 6f, -20f, 20f),
                    y = KinematicsSanitizer.sanitizeFloat(c.y, -6f, -28f, 4f),
                    z = KinematicsSanitizer.sanitizeFloat(c.z, 7f, -18f, 18f)
                )
            }
        } else null
        val mappedModelState = when (currentState) {
            CharacterState.WALKING, CharacterState.APPROACHING, CharacterState.RETREATING -> RigModelCharacterState.WALKING
            CharacterState.RUNNING -> RigModelCharacterState.RUNNING
            CharacterState.HOPPING -> RigModelCharacterState.HOPPING
            CharacterState.SLIDING -> RigModelCharacterState.SLIDING
            CharacterState.TIPTOEING -> RigModelCharacterState.TIPTOEING
            CharacterState.SITTING -> RigModelCharacterState.SITTING
            CharacterState.SLEEPING -> RigModelCharacterState.SLEEPING
            CharacterState.LYING_DOWN -> RigModelCharacterState.LYING_DOWN
            CharacterState.CLIMBING -> RigModelCharacterState.CLIMBING
            CharacterState.PULLING_UP -> RigModelCharacterState.PULLING_UP
            CharacterState.REACHING -> RigModelCharacterState.REACHING
            CharacterState.HOLDING -> RigModelCharacterState.HOLDING
            CharacterState.PULLING -> RigModelCharacterState.PULLING
            CharacterState.SWINGING -> RigModelCharacterState.SWINGING
            CharacterState.HANGING, CharacterState.GRABBING -> RigModelCharacterState.HANGING
            CharacterState.BALANCING -> RigModelCharacterState.BALANCING
            CharacterState.RECOVERING_BALANCE -> RigModelCharacterState.RECOVERING_BALANCE
            CharacterState.TURNING -> RigModelCharacterState.TURNING
            CharacterState.OBSERVING -> RigModelCharacterState.OBSERVING
            CharacterState.FALLING -> RigModelCharacterState.FALLING
            CharacterState.LANDING -> RigModelCharacterState.LANDING
            CharacterState.JUMPING -> RigModelCharacterState.JUMPING
            CharacterState.GLIDING -> RigModelCharacterState.GLIDING
            else -> RigModelCharacterState.IDLE
        }
        val stateElbowBend = when (currentState) {
            CharacterState.RUNNING -> 54f
            CharacterState.CLIMBING, CharacterState.PULLING_UP -> 42f
            CharacterState.SITTING, CharacterState.SLEEPING, CharacterState.LYING_DOWN -> 32f
            else -> 16f + abs(lArmTf.rotationDeg) * 0.14f
        }
        val stateKneeBend = when (currentState) {
            CharacterState.SITTING, CharacterState.SLEEPING, CharacterState.LYING_DOWN -> 52f
            CharacterState.JUMPING, CharacterState.LANDING -> 28f
            else -> (abs(lLegTf.rotationDeg) * 0.85f).coerceIn(8f, 48f)
        }
        val bridgeRigPose = CharacterRigPose(
            rootX = rootTf.tx,
            rootY = rootTf.ty,
            rootTiltDeg = rootTf.rotationDeg,
            squashX = outcome.secondaryMotion.squashScaleX,
            stretchY = outcome.secondaryMotion.stretchScaleY,
            torsoLeanDeg = torsoTf.rotationDeg,
            leftArm = LimbRigPose(upperDeg = lArmTf.rotationDeg, lowerDeg = stateElbowBend),
            rightArm = LimbRigPose(upperDeg = rArmTf.rotationDeg, lowerDeg = -stateElbowBend),
            leftLeg = LimbRigPose(upperDeg = lLegTf.rotationDeg, lowerDeg = stateKneeBend),
            rightLeg = LimbRigPose(upperDeg = rLegTf.rotationDeg, lowerDeg = stateKneeBend),
            headTiltDeg = headTf.rotationDeg,
            headTurnRatio = gazeOut.headTurnRatio,
            eyeLookX = gazeOut.eyeLookX,
            eyeLookY = gazeOut.eyeLookY,
            expression = emotionProfile.facialConfig,
            hair = outcome.secondaryMotion.hair,
            clothing = outcome.secondaryMotion.clothing
        )
        val impactCompression = if (outcome.landingCompression > 0.01f) {
            (1f - outcome.landingCompression).coerceIn(0.78f, 1f)
        } else if (currentState == CharacterState.LANDING && outcome.impactSpeed > 60f) {
            (1f - (outcome.impactSpeed / 1800f)).coerceIn(0.82f, 1f)
        } else 1f
        val effectivePosture = when {
            climbingController.state == ClimbingState.HANGING -> PhysicalPostureMode.HANGING
            climbingController.isActivelyHolding() -> PhysicalPostureMode.CLIMBING
            !outcome.isGrounded -> PhysicalPostureMode.AIRBORNE
            currentState == CharacterState.SITTING -> PhysicalPostureMode.SITTING
            currentState == CharacterState.LYING_DOWN || currentState == CharacterState.SLEEPING -> PhysicalPostureMode.LYING_DOWN
            outcome.isJumpAnticipating -> PhysicalPostureMode.CROUCHING
            else -> outcome.postureMode
        }
        currentPose3D = LayeredAnimationPipeline.solvePose3D(
            rig = rig,
            pose = bridgeRigPose,
            characterState = mappedModelState,
            emotionProfile = emotionProfile,
            bodyYawDeg = outcome.bodyYawDeg,
            cameraYawDeg = cameraYawDeg,
            cameraPitchDeg = cameraPitchDeg,
            isGrounded = outcome.isGrounded,
            leftHandTargetLocal = finalLeftHandLocal,
            rightHandTargetLocal = finalRightHandLocal,
            handReachBlend = if (isClimbingActive) 1f else uiMotion.armReachProgress,
            isGrabbing = isClimbingActive ||
                uiInteractionController.motionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.ESTABLISHED_GRAB ||
                uiInteractionController.motionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.PULLING_ACTIVE,
            secondaryMotion = outcome.secondaryMotion,
            leftFootTargetLocal = climbLeftFootLocal,
            rightFootTargetLocal = climbRightFootLocal,
            footReachBlend = if (isClimbingActive) 0.9f else 0f,
            balanceComShiftX = climbingController.weightDistribution.comShiftX + outcome.centerOfMassOffsetX,
            bodyPitchDeg = outcome.bodyPitchDeg,
            bodyRollDeg = outcome.bodyRollDeg,
            impactSquashScale = impactCompression,
            postureMode = effectivePosture,
            pendulumAngleDeg = outcome.pendulumAngleDeg
        )

        // Synchronize carried/held objects with live solved 3D hand world position
        val rightHandSolved = currentPose3D.evaluatedBones[SkeletonBones3D.RIGHT_HAND]
        if (physicalObjectSystem.heldObjectId != null && rightHandSolved != null) {
            val heldWorldX = worldX + rightHandSolved.endWorld.x / 0.65f
            val heldWorldY = worldY + rightHandSolved.endWorld.y / 0.65f
            physicalObjectSystem.syncHeldObjectHandPosition(heldWorldX, heldWorldY)
        }

        return outcome
    }

    private fun applyInteractionAndEmotionToPose(
        basePose: AnimationPose,
        emotion: EmotionProfile,
        headTiltExtra: Float,
        counterbalanceLeanDeg: Float,
        armReach: Float,
        stretchFactor: Float = 0f
    ): AnimationPose {
        val updated = basePose.partTransforms.toMutableMap()
        val existingHead = updated[CharacterRig.PART_HEAD] ?: rig.head?.localTransform ?: RigTransform2D()
        updated[CharacterRig.PART_HEAD] = existingHead.copy(
            rotationDeg = existingHead.rotationDeg + emotion.headTiltDeg + headTiltExtra
        )
        val existingTorso = updated[CharacterRig.PART_TORSO] ?: rig.torso?.localTransform ?: RigTransform2D()
        updated[CharacterRig.PART_TORSO] = existingTorso.copy(
            rotationDeg = existingTorso.rotationDeg + emotion.bodyLeanDeg + counterbalanceLeanDeg
        )
        val existingRightArm = updated[CharacterRig.PART_RIGHT_ARM] ?: rig.rightArm?.localTransform ?: RigTransform2D()
        val stretchArmLift = if (stretchFactor > 0.05f) -105f * stretchFactor else 0f
        val reachAngle = -92f * armReach
        updated[CharacterRig.PART_RIGHT_ARM] = existingRightArm.copy(
            rotationDeg = existingRightArm.rotationDeg + emotion.armGestureDeg + reachAngle + stretchArmLift
        )
        if (stretchFactor > 0.05f) {
            val existingLeftArm = updated[CharacterRig.PART_LEFT_ARM] ?: rig.leftArm?.localTransform ?: RigTransform2D()
            updated[CharacterRig.PART_LEFT_ARM] = existingLeftArm.copy(
                rotationDeg = existingLeftArm.rotationDeg + 105f * stretchFactor
            )
        }
        return basePose.copy(partTransforms = updated)
    }

    fun draw(drawScope: DrawScope, blinkAmount: Float = 0f, scaleUnit: Float = 1f) {
        renderingEngine.renderer.drawCharacter(
            drawScope = drawScope,
            rig = rig,
            pose = currentPose,
            worldX = worldX,
            worldY = worldY,
            physics = lastPhysicsOutcome,
            blinkAmount = blinkAmount,
            scaleUnit = scaleUnit,
            pose3D = currentPose3D
        )
    }
}


