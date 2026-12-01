package co.znxdnd.echotalk.companion.controller

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.core.content.edit
import co.znxdnd.echotalk.companion.animation.BodyLanguageFrame
import co.znxdnd.echotalk.companion.animation.BodyLanguageSystem
import co.znxdnd.echotalk.companion.animation.FacialExpressionController
import co.znxdnd.echotalk.companion.animation.LayeredAnimationPipeline
import co.znxdnd.echotalk.companion.animation.MotionLibrary
import co.znxdnd.echotalk.companion.awareness.AttentionController
import co.znxdnd.echotalk.companion.awareness.AttentionTarget
import co.znxdnd.echotalk.companion.awareness.EnvironmentAwarenessController
import co.znxdnd.echotalk.companion.awareness.GazeController
import co.znxdnd.echotalk.companion.awareness.TouchAwarenessController
import co.znxdnd.echotalk.companion.awareness.TouchEventData
import co.znxdnd.echotalk.companion.awareness.TouchInteractionType
import co.znxdnd.echotalk.companion.awareness.TouchPosition
import co.znxdnd.echotalk.companion.behavior.BehaviorActionType
import co.znxdnd.echotalk.companion.behavior.BehaviorSystem
import co.znxdnd.echotalk.companion.behaviour.BehaviourContext
import co.znxdnd.echotalk.companion.behaviour.CharacterPersonalityState
import co.znxdnd.echotalk.companion.behaviour.PersonalitySystem
import co.znxdnd.echotalk.companion.behaviour.PersonalityTrait
import co.znxdnd.echotalk.companion.behaviour.PlayActivity
import co.znxdnd.echotalk.companion.behaviour.PlayBehaviourController
import co.znxdnd.echotalk.companion.behaviour.PlayDirective
import co.znxdnd.echotalk.companion.engine.ActivityState
import co.znxdnd.echotalk.companion.engine.CharacterRig
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.engine.EmotionController
import co.znxdnd.echotalk.companion.engine.EmotionEvent
import co.znxdnd.echotalk.companion.engine.EmotionTriggerContext
import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.FacialGeometry
import co.znxdnd.echotalk.companion.facial.JawStyle
import co.znxdnd.echotalk.companion.facial.ReactionStage
import co.znxdnd.echotalk.companion.homeostasis.HomeostasisSystem
import co.znxdnd.echotalk.companion.interaction.InteractionMotionState
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.interaction.InteractiveElementRegistry
import co.znxdnd.echotalk.companion.interaction.UIInteractionController
import co.znxdnd.echotalk.companion.memory.MemorySystem
import co.znxdnd.echotalk.companion.model.CharacterDisplayMode
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.CompanionAppEvent
import co.znxdnd.echotalk.companion.model.CompanionConfig
import co.znxdnd.echotalk.companion.model.CompanionSoundEvent
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.motor.MotorSystem
import co.znxdnd.echotalk.companion.neural.NeuralNodeId
import co.znxdnd.echotalk.companion.neural.NeuralSystem
import co.znxdnd.echotalk.companion.perception.PerceptionEngine
import co.znxdnd.echotalk.companion.perception.PerceptionSnapshot
import co.znxdnd.echotalk.companion.perception.SensoryEvent
import co.znxdnd.echotalk.companion.perception.SensoryEventType
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.ClimbingStepResult
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.FrictionGripOutcome
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.physics.PhysicalObjectSystem
import co.znxdnd.echotalk.companion.physics.PhysicalPostureMode
import co.znxdnd.echotalk.companion.physics.PhysicsEngine
import co.znxdnd.echotalk.companion.physics.RecoveryAction
import co.znxdnd.echotalk.companion.physics.SafetyWatchdog
import co.znxdnd.echotalk.companion.physics.ScrollPhysicsMath
import co.znxdnd.echotalk.companion.physics.ScrollReactionAction
import co.znxdnd.echotalk.companion.physics.SecondaryPhysicsController
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.findNearestSafePlatform
import co.znxdnd.echotalk.companion.reflex.ReflexCommand
import co.znxdnd.echotalk.companion.reflex.ReflexSystem
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.ClothingRigPose
import co.znxdnd.echotalk.companion.rig.CollisionBody
import co.znxdnd.echotalk.companion.rig.HairRigPose
import co.znxdnd.echotalk.companion.rig.HandPoseType
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.IKSolver3D
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.Vec3
import co.znxdnd.echotalk.companion.scheduler.CharacterProcessingScheduler
import co.znxdnd.echotalk.companion.world.LivingWorldEngine
import co.znxdnd.echotalk.companion.world.LivingWorldState
import co.znxdnd.echotalk.companion.world.MovementStyle
import co.znxdnd.echotalk.companion.world.UniqueDecisionEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

data class CompanionUiState(
    val currentState: CharacterState = CharacterState.IDLE,
    val currentExpression: FacialExpression = FacialExpression.NEUTRAL,
    val displayMode: CharacterDisplayMode = CharacterDisplayMode.STANDARD,
    val isCompanionEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val isVisible: Boolean = true,
    val isForegrounded: Boolean = true,
    val anchorNormalizedX: Float = 0.88f, // Bottom-right safe resting corner
    val anchorNormalizedY: Float = 0.78f,
    val statusCaption: String? = null,
    val isPhysicsDebugEnabled: Boolean = false,
    val handPoseOverride: HandPoseType? = null,
    val faceShape: FaceShape = FaceShape.OVAL,
    val jawStyle: JawStyle = JawStyle.DEFINED,
    val energyLevel: Float = 0.82f,
    val activeBehaviorAction: BehaviorActionType = BehaviorActionType.OBSERVE,
    val activeReactionStage: ReactionStage = ReactionStage.SETTLE_HOLD
)

/**
 * Central Nervous System for the EchoTalks Living Character System.
 * Coordinates the hierarchical scene graph pose, animation state machine,
 * facial expression controller, secondary spring physics, user interactions,
 * app lifecycle/events, and performance adaptation.
 */
class LivingCompanionController private constructor(context: Context?) {

    companion object {
        private const val TAG = "LivingCompanionCtrl"
        private const val PREFS_NAME = "echotalk_companion_prefs"
        private const val KEY_COMPANION_ENABLED = "companion_enabled"
        private const val KEY_DISPLAY_MODE = "companion_display_mode"
        private const val KEY_SOUND_ENABLED = "companion_sound_enabled"
        private const val KEY_ANCHOR_X = "companion_anchor_x"
        private const val KEY_ANCHOR_Y = "companion_anchor_y"
        private const val KEY_FACE_SHAPE = "companion_face_shape"
        private const val KEY_JAW_STYLE = "companion_jaw_style"

        @Volatile
        private var instance: LivingCompanionController? = null

        fun getInstance(context: Context? = null): LivingCompanionController {
            return instance ?: synchronized(this) {
                instance ?: LivingCompanionController(context?.applicationContext).also { instance = it }
            }
        }

        fun createForTesting(): LivingCompanionController = LivingCompanionController(null)
    }

    private val appContext: Context? = context?.applicationContext
    private val prefs: SharedPreferences? = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var config: CompanionConfig = CompanionConfig()
        private set

    private val stateMachine = CompanionAnimationStateMachine(config)
    val expressionController = FacialExpressionController(config)
    private val physicsController = SecondaryPhysicsController(config)
    private val uniqueDecisionEngine = UniqueDecisionEngine()
    val safetyWatchdog = SafetyWatchdog()
    val emotionController: EmotionController get() = expressionController.emotionController
    val worldPhysicsEngine = PhysicsEngine()
    val climbingController = ClimbingController()
    val collisionBody = CollisionBody()
    val environmentAwareness = EnvironmentAwarenessController()
    val gazeController = GazeController()
    val uiInteractionController = UIInteractionController()
    val personalityState = CharacterPersonalityState.create(appContext)
    val playBehaviourController = PlayBehaviourController(personalityState)
    val priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance
    val touchAwarenessController = TouchAwarenessController(priorityManager = priorityManager)
    val physicalObjectSystem = PhysicalObjectSystem()
    val livingWorldEngine = LivingWorldEngine()
    val attentionController = AttentionController(gazeController = gazeController)
    val behaviourContext = BehaviourContext.create(appContext)

    // Authoritative 100% On-Device Cognitive, Neural, Reflex, Homeostasis & Body-Language Subsystems
    val perceptionEngine = PerceptionEngine()
    val neuralSystem = NeuralSystem()
    val homeostasisSystem = HomeostasisSystem()
    val memorySystem = MemorySystem()
    val personalitySystem = PersonalitySystem()
    val reflexSystem = ReflexSystem()
    val behaviorSystem = BehaviorSystem()
    val motorSystem = MotorSystem()
    val bodyLanguageSystem = BodyLanguageSystem()
    val processingScheduler = CharacterProcessingScheduler()

    var lastContactResult: ContactResult? = null
        private set
    var lastPhysicsOutcome: co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome? = null
        private set
    var lastWorldState: LivingWorldState = LivingWorldState()
        private set
    var lastPerceptionSnapshot: PerceptionSnapshot = PerceptionSnapshot()
        private set
    var lastReflexCommand: ReflexCommand = ReflexCommand()
        private set
    var lastBodyLanguage: BodyLanguageFrame = BodyLanguageFrame()
        private set
    private var lastPlayDirective: PlayDirective = PlayDirective()
    private var lastUiMotionState: InteractionMotionState = InteractionMotionState()
    private val virtualFloorRegistry = SurfaceRegistry()

    private val _uiState = MutableStateFlow(loadInitialUiState())
    val uiState: StateFlow<CompanionUiState> = _uiState.asStateFlow()

    // Isolated Compose snapshot state read strictly inside the Character Canvas DrawScope
    private val _poseState = mutableStateOf(CharacterRigPose())
    val poseState: State<CharacterRigPose> = _poseState

    private val rig3D: CharacterRig = CharacterRig.createDefaultCompanionRig()
    private var clockSec: Float = 0f
    private var lastInteractionMs: Long = System.currentTimeMillis()
    private var lastTapMs: Long = 0L
    private var lastAppEventMs: Long = 0L
    private var consecutiveTapCount: Int = 0
    private var isDragging: Boolean = false
    private var isHolding: Boolean = false
    private var autonomousSitActive: Boolean = false
    private var isWorldGravityDropActive: Boolean = false
    private var standingSurfaceId: String? = null
    private var prevStandingSurfaceId: String? = null
    private var facingSign: Float = 1f
    private var manualGaitRemainingSec: Float = 0f
    private var currentScreenId: String = "discover"
    private var viewportW: Float = 0f
    private var viewportH: Float = 0f
    private var companionStagePx: Float = 124f
    private var lastFrameHorizontalDispPx: Float = 0f
    private var hasSyncedPhysicsOrigin: Boolean = false
    private val attentionCandidatesScratch = ArrayList<AttentionTarget>(3)
    private var dragTrackVelX: Float = 0f
    private var dragTrackVelY: Float = 0f
    private var lastDragSampleNanos: Long = 0L
    private var voicePulseIntensity: Float = 0f
    private var heartPulseIntensity: Float = 0f
    private var landingImpactPulse: Float = 0f
    private var landingCompressionScale: Float = 1f
    private var landingCompressionTimerSec: Float = 0f
    private var preferredActiveDisplayMode: CharacterDisplayMode = CharacterDisplayMode.STANDARD
    private var lastPerceivedEnvTargetId: String? = null
    private var lastReflexLoggedSec: Float = -10f
    private var lastCalmRestLoggedSec: Float = -10f
    private var activeReactionStage: ReactionStage = ReactionStage.SETTLE_HOLD

    var bodyYawDeg: Float = 0f
        private set
    private var angularYawVelDeg: Float = 0f
    var cameraPreviewYawDeg: Float = 0f
        private set
    var cameraPreviewPitchDeg: Float = -5f
        private set

    fun setCameraPreviewAngle(yawDeg: Float, pitchDeg: Float = -5f) {
        cameraPreviewYawDeg = KinematicsSanitizer.sanitizeFloat(yawDeg, 0f, -180f, 180f)
        cameraPreviewPitchDeg = KinematicsSanitizer.sanitizeFloat(pitchDeg, -5f, -45f, 45f)
    }

    fun orbitCameraBy(deltaYawDeg: Float, deltaPitchDeg: Float) {
        var nextYaw = (cameraPreviewYawDeg + deltaYawDeg) % 360f
        if (nextYaw > 180f) nextYaw -= 360f
        if (nextYaw < -180f) nextYaw += 360f
        cameraPreviewYawDeg = KinematicsSanitizer.sanitizeFloat(nextYaw, 0f, -180f, 180f)
        cameraPreviewPitchDeg = KinematicsSanitizer.sanitizeFloat(cameraPreviewPitchDeg + deltaPitchDeg, -5f, -42f, 42f)
    }

    fun setBodyYawAngle(yawDeg: Float) {
        bodyYawDeg = KinematicsSanitizer.sanitizeFloat(yawDeg, 0f, -180f, 180f)
        angularYawVelDeg = 0f
    }

    fun spawnStudioToy(type: co.znxdnd.echotalk.companion.physics.PhysicalObjectType) {
        val vpW = if (viewportW > 1f) viewportW else 420f
        val vpH = if (viewportH > 1f) viewportH else 860f
        val charX = _uiState.value.anchorNormalizedX * vpW
        val charY = _uiState.value.anchorNormalizedY * vpH + companionStagePx * 0.37f
        physicalObjectSystem.spawnPlayToy(type, vpW, vpH, charX, charY)
        CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.TAP_BOUNCE, _uiState.value.soundEnabled)
    }

    fun tossStudioToy() {
        val vpW = if (viewportW > 1f) viewportW else 420f
        val vpH = if (viewportH > 1f) viewportH else 860f
        val charX = _uiState.value.anchorNormalizedX * vpW
        val charY = _uiState.value.anchorNormalizedY * vpH + companionStagePx * 0.37f
        val tossed = physicalObjectSystem.tossToyTowardCharacter(charX, charY)
        if (tossed != null) {
            CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.FLING_WHOOSH, _uiState.value.soundEnabled)
            requestState(CharacterState.REACTING, FacialExpression.EXCITED, force = false)
        }
    }

    fun resetStudioToys() {
        physicalObjectSystem.registry.clear()
        val vpW = if (viewportW > 1f) viewportW else 420f
        val vpH = if (viewportH > 1f) viewportH else 860f
        val charX = _uiState.value.anchorNormalizedX * vpW
        val charY = _uiState.value.anchorNormalizedY * vpH + companionStagePx * 0.37f
        physicalObjectSystem.registry.ensureDefaultObjects(vpW, vpH, charX, charY, SurfaceRegistry.instance)
    }

    data class LiveTelemetrySnapshot(
        val speedPx: Float = 0f,
        val bodyYawDeg: Float = 0f,
        val cameraYawDeg: Float = 0f,
        val stabilityPct: Int = 100
    )

    fun getLiveTelemetry(): LiveTelemetrySnapshot {
        val speed = kotlin.math.hypot(worldPhysicsEngine.velocityX, worldPhysicsEngine.velocityY)
        val stab = ((lastPhysicsOutcome?.balanceStability ?: 1f) * 100f).toInt().coerceIn(0, 100)
        return LiveTelemetrySnapshot(
            speedPx = KinematicsSanitizer.sanitizeFloat(speed, 0f, 0f, 2000f),
            bodyYawDeg = KinematicsSanitizer.sanitizeFloat(bodyYawDeg, 0f, -180f, 180f),
            cameraYawDeg = KinematicsSanitizer.sanitizeFloat(cameraPreviewYawDeg, 0f, -180f, 180f),
            stabilityPct = stab
        )
    }

    init {
        val snap = behaviourContext.snapshot
        emotionController.restoreMood(snap.moodState)
        livingWorldEngine.personalityEngine.updateProfile(snap.personalityProfile)
        personalitySystem.engine.updateProfile(snap.personalityProfile)
        livingWorldEngine.restoreActivityState(snap.currentActivity)
        livingWorldEngine.discoveryEngine.cooldown.restoreMap(snap.cooldownsMs)
        currentScreenId = snap.activeScreenId
        expressionController.setFaceShape(_uiState.value.faceShape, _uiState.value.jawStyle)
        syncPoseFacialGeometry(_uiState.value.faceShape)
    }

    private fun loadInitialUiState(): CompanionUiState {
        val modeName = try {
            prefs?.getString(KEY_DISPLAY_MODE, CharacterDisplayMode.STANDARD.name)
        } catch (_: Exception) {
            null
        }
        val storedMode = CharacterDisplayMode.entries.find { it.name == modeName } ?: CharacterDisplayMode.STANDARD
        val activeMode = if (storedMode == CharacterDisplayMode.DISABLED) {
            CharacterDisplayMode.STANDARD
        } else {
            storedMode
        }
        preferredActiveDisplayMode = activeMode
        val enabled = try {
            if (prefs?.contains(KEY_COMPANION_ENABLED) == true) {
                prefs.getBoolean(KEY_COMPANION_ENABLED, true)
            } else {
                storedMode != CharacterDisplayMode.DISABLED
            }
        } catch (_: Exception) {
            true
        }
        val effectiveMode = if (enabled) activeMode else CharacterDisplayMode.DISABLED
        val sound = try {
            prefs?.getBoolean(KEY_SOUND_ENABLED, true) ?: true
        } catch (_: Exception) {
            true
        }
        val ax = try {
            KinematicsSanitizer.clampNormalizedAnchorX(prefs?.getFloat(KEY_ANCHOR_X, 0.88f) ?: 0.88f)
        } catch (_: Exception) {
            0.88f
        }
        val ay = try {
            KinematicsSanitizer.clampNormalizedAnchorY(prefs?.getFloat(KEY_ANCHOR_Y, 0.78f) ?: 0.78f)
        } catch (_: Exception) {
            0.78f
        }
        val shapeName = try {
            prefs?.getString(KEY_FACE_SHAPE, FaceShape.OVAL.name)
        } catch (_: Exception) {
            null
        }
        val loadedShape = FaceShape.entries.find { it.name == shapeName } ?: FaceShape.OVAL
        val jawName = try {
            prefs?.getString(KEY_JAW_STYLE, null)
        } catch (_: Exception) {
            null
        }
        val loadedJaw = JawStyle.entries.find { it.name == jawName } ?: FacialGeometry.defaultJawFor(loadedShape)
        return CompanionUiState(
            displayMode = effectiveMode,
            isCompanionEnabled = enabled,
            soundEnabled = sound,
            anchorNormalizedX = ax,
            anchorNormalizedY = ay,
            faceShape = loadedShape,
            jawStyle = loadedJaw
        )
    }

    fun setFaceShape(faceShape: FaceShape, jawStyle: JawStyle = FacialGeometry.defaultJawFor(faceShape)) {
        expressionController.setFaceShape(faceShape, jawStyle)
        prefs?.edit {
            putString(KEY_FACE_SHAPE, faceShape.name)
            putString(KEY_JAW_STYLE, jawStyle.name)
        }
        _uiState.update { it.copy(faceShape = faceShape, jawStyle = jawStyle) }
        syncPoseFacialGeometry(faceShape)
    }

    fun setJawStyle(jawStyle: JawStyle) {
        val currentShape = _uiState.value.faceShape
        expressionController.setFaceShape(currentShape, jawStyle)
        prefs?.edit { putString(KEY_JAW_STYLE, jawStyle.name) }
        _uiState.update { it.copy(jawStyle = jawStyle) }
        syncPoseFacialGeometry(currentShape)
    }

    private fun syncPoseFacialGeometry(faceShape: FaceShape) {
        val pipelineState = expressionController.facialPipeline.currentState
        val refreshedRig = (_poseState.value.facialRig ?: pipelineState)
            .copy(geometry = expressionController.facialPipeline.geometry)
            .clamped()
        _poseState.value = _poseState.value.copy(
            faceShape = faceShape,
            facialRig = refreshedRig
        )
    }

    fun updateConfig(newConfig: CompanionConfig) {
        config = newConfig
        stateMachine.updateConfig(newConfig)
        expressionController.updateConfig(newConfig)
        physicsController.updateConfig(newConfig)
    }

    // -------------------------------------------------------------
    // FRAME TICK (Called solely from isolated Character Canvas)
    // -------------------------------------------------------------

    fun stepFrame(
        dtSec: Float,
        isMotionReduced: Boolean,
        isLiteQuality: Boolean
    ) {
        val currentUi = _uiState.value
        if (!currentUi.isCompanionEnabled || currentUi.displayMode == CharacterDisplayMode.DISABLED) {
            return
        }
        try {
            val safeDt = KinematicsSanitizer.sanitizeDt(dtSec, 0.001f, 0.045f)
            val tierPlan = processingScheduler.step(
                dtSec = safeDt,
                isCompanionEnabled = currentUi.isCompanionEnabled,
                isForegrounded = currentUi.isForegrounded
            )
            clockSec += safeDt

            val rawAnchorX = _uiState.value.anchorNormalizedX
            val rawAnchorY = _uiState.value.anchorNormalizedY
            val safeNormX = KinematicsSanitizer.clampNormalizedAnchorX(rawAnchorX)
            val safeNormY = KinematicsSanitizer.clampNormalizedAnchorY(rawAnchorY)
            if (safeNormX != rawAnchorX || safeNormY != rawAnchorY) {
                safetyWatchdog.recordFault("corrupt_normalized_anchor")
                _uiState.update { it.copy(anchorNormalizedX = safeNormX, anchorNormalizedY = safeNormY) }
            }

            val inactivityMs = (System.currentTimeMillis() - lastInteractionMs).coerceAtLeast(0L)

            if (isMotionReduced) {
                val frame = stateMachine.step(safeDt, clockSec, inactivityMs, _uiState.value.isVisible)
                frame.recommendedExpression?.let { expressionController.setExpression(it, immediate = true) }
                val facial = expressionController.step(safeDt, stateMachine.currentState, isMotionReduced = true)
                activeReactionStage = facial.reactionStage
                _poseState.value = KinematicsSanitizer.sanitizePose(
                    CharacterRigPose(
                        rootY = 0f,
                        expression = facial.profile,
                        blinkClosure = facial.blinkClosure,
                        hair = HairRigPose(),
                        clothing = ClothingRigPose(),
                        faceShape = _uiState.value.faceShape,
                        facialRig = facial.facialRig
                    )
                )
                syncUiMetadataIfChanged(frame.stateChangedTo)
                return
            }

            val activePersonality = expressionController.emotionController.currentProfile.personalityBehavior
            val activeVpW = if (viewportW > 1f) viewportW else 420f
            val activeVpH = if (viewportH > 1f) viewportH else 860f
            val footOffset = companionStagePx * 0.37f
            var curAnchorX = safeNormX * activeVpW
            var curAnchorFootY = safeNormY * activeVpH + footOffset

            if (!hasSyncedPhysicsOrigin) {
                worldPhysicsEngine.syncWorldPosition(curAnchorX, curAnchorFootY)
                hasSyncedPhysicsOrigin = true
            }

            if (manualGaitRemainingSec > 0f) {
                manualGaitRemainingSec = (manualGaitRemainingSec - safeDt).coerceAtLeast(0f)
            }

            var autonomousMoveX = 0f
            var desiredVerticalMoveY = 0f

            // Evaluate environmental awareness, objects, touch awareness, living world & UI interactions when viewport is active
            if (viewportW > 1f && viewportH > 1f) {
                if (!isDragging) {
                    SurfaceRegistry.instance.advanceFrameMotion(safeDt)
                    if (climbingController.state == ClimbingState.NONE) {
                        val curSt = stateMachine.currentState
                        val isRest = curSt == CharacterState.SLEEPING || curSt == CharacterState.RESTING || curSt == CharacterState.SITTING
                        val isStandIdle = worldPhysicsEngine.isGrounded && !isWorldGravityDropActive &&
                            (curSt == CharacterState.IDLE || curSt == CharacterState.STANDING_UP || curSt == CharacterState.OBSERVING || curSt == CharacterState.LOOKING_AROUND)
                        climbingController.restoreStamina(
                            dtSec = safeDt,
                            isResting = isRest,
                            isStandingOrIdle = isStandIdle,
                            energyLevel = homeostasisSystem.state.energy
                        )
                    }
                }
                physicalObjectSystem.step(
                    dtSec = safeDt,
                    viewportWidth = viewportW,
                    viewportHeight = viewportH,
                    characterX = curAnchorX,
                    characterY = curAnchorFootY,
                    facingRight = facingSign >= 0f,
                    physicsEngine = worldPhysicsEngine,
                    surfaceRegistry = SurfaceRegistry.instance,
                    spawnDefaultsIfEmpty = true,
                    isPaused = !_uiState.value.isForegrounded
                )

                val lostSupportNow = (prevStandingSurfaceId != null && standingSurfaceId == null && isWorldGravityDropActive) ||
                    (prevStandingSurfaceId != null && SurfaceRegistry.instance.getWalkableSurfaces().none { it.id == prevStandingSurfaceId })
                prevStandingSurfaceId = standingSurfaceId

                val envSnapshot = environmentAwareness.evaluateEnvironment(
                    characterX = curAnchorX,
                    characterY = curAnchorFootY,
                    currentSupport = lastContactResult?.standingSurface,
                    lostSupportThisFrame = lostSupportNow,
                    surfaceRegistry = SurfaceRegistry.instance,
                    interactiveRegistry = InteractiveElementRegistry.instance,
                    priorityManager = priorityManager
                )
                val touchReaction = touchAwarenessController.step(safeDt, curAnchorX, curAnchorFootY)
                if (lostSupportNow) {
                    perceptionEngine.ingest(
                        SensoryEvent(
                            type = SensoryEventType.SUPPORT_LOST,
                            sourceId = prevStandingSurfaceId ?: "lost_support",
                            targetX = curAnchorX,
                            targetY = curAnchorFootY,
                            rawIntensity = 0.96f
                        )
                    )
                }
                if (touchReaction.isFollowingActiveTouch || touchReaction.repeatedNearbyCount > 0) {
                    perceptionEngine.ingest(
                        SensoryEvent(
                            type = SensoryEventType.USER_TAP,
                            sourceId = touchReaction.attentionTarget?.id ?: "touch_near",
                            targetX = touchReaction.attentionTarget?.worldPoint?.x ?: curAnchorX,
                            targetY = touchReaction.attentionTarget?.worldPoint?.y ?: curAnchorFootY,
                            rawIntensity = 0.85f
                        )
                    )
                }
                val envTarget = envSnapshot.suggestedAttentionTarget
                if (envTarget != null && envTarget.id != lastPerceivedEnvTargetId) {
                    lastPerceivedEnvTargetId = envTarget.id
                    perceptionEngine.ingest(
                        SensoryEvent(
                            type = SensoryEventType.UI_ELEMENT_APPEARED,
                            sourceId = envTarget.id,
                            targetX = envTarget.worldPoint.x,
                            targetY = envTarget.worldPoint.y,
                            rawIntensity = 0.72f
                        )
                    )
                }

                lastWorldState = if (!isDragging && !isWorldGravityDropActive && manualGaitRemainingSec <= 0f) {
                    livingWorldEngine.step(
                        dtSec = safeDt,
                        characterX = curAnchorX,
                        characterY = curAnchorFootY,
                        viewportWidth = viewportW,
                        viewportHeight = viewportH,
                        isGrounded = worldPhysicsEngine.isGrounded && !isWorldGravityDropActive,
                        climbingState = climbingController.state,
                        currentSupport = lastContactResult?.standingSurface,
                        envSnapshot = envSnapshot,
                        touchReaction = touchReaction,
                        moodState = emotionController.moodState,
                        surfaceRegistry = SurfaceRegistry.instance,
                        interactiveRegistry = InteractiveElementRegistry.instance,
                        objectSystem = physicalObjectSystem,
                        uiInteractionController = uiInteractionController,
                        priorityManager = priorityManager,
                        isVisible = _uiState.value.isVisible,
                        isLiteMode = isLiteQuality,
                        onEmotionEvent = { evt -> emotionController.recordEmotionEvent(evt) },
                        staminaRatio = climbingController.gripStamina,
                        viewportTopPx = activeVpH * 0.12f,
                        viewportBottomPx = activeVpH * 0.92f
                    )
                } else {
                    lastWorldState
                }

                if (!isDragging && manualGaitRemainingSec <= 0f) {
                    when (lastWorldState.scrollReaction) {
                        ScrollReactionAction.OFFSCREEN_RECOVER_IDLE -> {
                            climbingController.releaseGrip()
                            uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                            val safePt = lastWorldState.activeTargetPoint
                                ?: SurfaceRegistry.instance.findNearestSafePlatform(curAnchorX, curAnchorFootY, viewportW, viewportH)
                            val targetNormX = KinematicsSanitizer.clampNormalizedAnchorX(safePt.x / activeVpW)
                            val targetNormY = KinematicsSanitizer.clampNormalizedAnchorY((safePt.y - footOffset) / activeVpH)
                            isWorldGravityDropActive = false
                            standingSurfaceId = lastWorldState.activeTargetId
                            worldPhysicsEngine.velocityX = 0f
                            worldPhysicsEngine.velocityY = 0f
                            worldPhysicsEngine.syncWorldPosition(safePt.x, safePt.y)
                            worldPhysicsEngine.bindStandingSurface(
                                SurfaceRegistry.instance.getWalkableSurfaces().find { it.id == standingSurfaceId }
                            )
                            curAnchorX = safePt.x
                            curAnchorFootY = safePt.y
                            _uiState.update { it.copy(anchorNormalizedX = targetNormX, anchorNormalizedY = targetNormY) }
                            stateMachine.transitionTo(CharacterState.IDLE, force = true)
                        }
                        ScrollReactionAction.SLIP_DOWN -> {
                            if (climbingController.isActivelyHolding()) {
                                val surfMotion = SurfaceRegistry.instance.getSurfaceMotion(climbingController.activeGripSurface?.id)
                                climbingController.releaseGrip()
                                worldPhysicsEngine.velocityX = (surfMotion.vx * 0.5f).coerceIn(-260f, 260f)
                                worldPhysicsEngine.velocityY = maxOf(40f, surfMotion.vy * 0.4f)
                                worldPhysicsEngine.isGrounded = false
                                standingSurfaceId = null
                                isWorldGravityDropActive = true
                            }
                        }
                        else -> {}
                    }
                }

                // Initiate climbing or hanging when LivingWorld chooses CLIMBING near a climbable/grabbable surface
                if (!isDragging && !isWorldGravityDropActive &&
                    lastWorldState.currentActivity == ActivityState.CLIMBING &&
                    !climbingController.isActivelyHolding() &&
                    climbingController.gripStamina >= ScrollPhysicsMath.LOW_STAMINA_CLIMB_THRESHOLD
                ) {
                    val reachSurf = climbingController.evaluateReach(curAnchorX, curAnchorFootY, collisionBody, SurfaceRegistry.instance)
                    if (reachSurf != null) {
                        climbingController.attachGrip(reachSurf, curAnchorX, curAnchorFootY)
                        worldPhysicsEngine.isGrounded = false
                        worldPhysicsEngine.velocityX = 0f
                        worldPhysicsEngine.velocityY = 0f
                        stateMachine.transitionTo(
                            if (reachSurf.isClimbable) CharacterState.CLIMBING else CharacterState.HANGING,
                            force = false
                        )
                    }
                }

                lastPlayDirective = if (!isDragging && !isWorldGravityDropActive) {
                    playBehaviourController.step(
                        dtSec = safeDt,
                        characterX = curAnchorX,
                        characterY = curAnchorFootY,
                        isGrounded = worldPhysicsEngine.isGrounded && !isWorldGravityDropActive,
                        snapshot = envSnapshot,
                        uiInteractionController = uiInteractionController,
                        priorityManager = priorityManager
                    )
                } else {
                    PlayDirective()
                }
                lastUiMotionState = uiInteractionController.step(
                    dtSec = safeDt,
                    characterX = curAnchorX,
                    characterY = curAnchorFootY,
                    characterVelocityX = worldPhysicsEngine.velocityX,
                    body = collisionBody,
                    surfaceRegistry = SurfaceRegistry.instance,
                    interactiveRegistry = InteractiveElementRegistry.instance
                )
                uiInteractionController.lastInteractionEvent?.let { evt ->
                    emotionController.processTrigger(EmotionTriggerContext(evt))
                }
                (lastWorldState.suggestedEmotion ?: lastPlayDirective.emotionToExpress)?.let { emotion ->
                    emotionController.setEmotion(
                        emotion,
                        intensity = (0.75f * livingWorldEngine.personalityEngine.expressivenessMultiplier()).coerceIn(0.42f, 0.95f),
                        holdDurationSec = 1.6f,
                        priority = 1
                    )
                }

                val shouldSit = lastPlayDirective.activity == PlayActivity.SIT_AND_SWING_LEGS ||
                    lastWorldState.currentActivity == ActivityState.SITTING
                if (shouldSit && stateMachine.currentState == CharacterState.IDLE) {
                    if (stateMachine.transitionTo(CharacterState.SITTING, force = false).accepted) {
                        autonomousSitActive = true
                    }
                } else if (!shouldSit && autonomousSitActive && stateMachine.currentState == CharacterState.SITTING) {
                    autonomousSitActive = false
                    stateMachine.transitionTo(CharacterState.STANDING_UP, force = false)
                } else if (stateMachine.currentState != CharacterState.SITTING) {
                    autonomousSitActive = false
                }

                if (lastWorldState.currentActivity == ActivityState.SLEEPING && stateMachine.currentState == CharacterState.IDLE) {
                    stateMachine.transitionTo(CharacterState.SLEEPING, force = false)
                } else if (lastWorldState.currentActivity == ActivityState.WAKING_UP && stateMachine.currentState == CharacterState.SLEEPING) {
                    stateMachine.transitionTo(CharacterState.WAKING_UP, force = false)
                } else if (lastWorldState.currentActivity == ActivityState.STRETCHING && stateMachine.currentState == CharacterState.IDLE) {
                    stateMachine.transitionTo(CharacterState.STRETCHING, force = false)
                }

                // Low-tier (~6Hz) cognitive neural, homeostasis, behavior & memory consolidation tick
                if (tierPlan.runLowTier || lostSupportNow) {
                    val cogDt = tierPlan.lowDtSec.coerceAtLeast(safeDt)
                    lastPerceptionSnapshot = perceptionEngine.step(
                        dtSec = cogDt,
                        characterX = curAnchorX,
                        characterY = curAnchorFootY,
                        stageWidth = activeVpW,
                        isUserDraggingOrBusy = isDragging || isHolding
                    )
                    neuralSystem.feedSensoryInputs(
                        novelty = lastPerceptionSnapshot.peakNovelty,
                        urgency = lastPerceptionSnapshot.peakUrgency,
                        touchContact = lastPerceptionSnapshot.touchIntensity,
                        uiActivity = lastPerceptionSnapshot.uiActivityLevel,
                        obstacleHazard = if (lastContactResult?.leftWallSurface != null || lastContactResult?.rightWallSurface != null) 0.7f else 0.1f,
                        fallRisk = if (isWorldGravityDropActive || lostSupportNow) 0.85f else 0.05f
                    )
                    val curInt = homeostasisSystem.state
                    neuralSystem.feedDriveInputs(
                        energy = curInt.energy,
                        curiosity = curInt.curiosity,
                        restDesire = curInt.restDesire,
                        socialAttention = curInt.socialAttention,
                        confidence = curInt.confidence,
                        frustration = curInt.frustration,
                        boredom = homeostasisSystem.motivation.boredomLevel,
                        familiarity = curInt.familiarity
                    )
                    val neuralSnap = neuralSystem.step(cogDt, forceImmediate = true, lowPowerMode = isLiteQuality || tierPlan.isReducedDetailMode)
                    val curCharState = stateMachine.currentState
                    val isVigorous = curCharState == CharacterState.RUNNING ||
                        curCharState == CharacterState.JUMPING ||
                        curCharState == CharacterState.BACKFLIP ||
                        curCharState == CharacterState.CLIMBING ||
                        curCharState == CharacterState.BREAKDANCE
                    val isSleepingNow = curCharState == CharacterState.SLEEPING
                    val isRestingNow = curCharState == CharacterState.RESTING || curCharState == CharacterState.SITTING
                    val isPlayingNow = curCharState == CharacterState.PLAYING ||
                        curCharState == CharacterState.DANCING ||
                        lastUiMotionState.phase != co.znxdnd.echotalk.companion.interaction.ContactState.NO_CONTACT

                    val internalAfter = homeostasisSystem.step(
                        dtSec = cogDt,
                        isVigorousMovement = isVigorous,
                        isResting = isRestingNow,
                        isSleeping = isSleepingNow,
                        isPlayingOrInteracting = isPlayingNow,
                        stimulusNovelty = lastPerceptionSnapshot.peakNovelty,
                        stimulusUrgency = lastPerceptionSnapshot.peakUrgency,
                        personality = personalitySystem.profile,
                        neuralState = neuralSnap
                    )
                    val decision = behaviorSystem.step(
                        dtSec = cogDt,
                        internal = internalAfter,
                        motivation = homeostasisSystem.motivation,
                        personality = personalitySystem.profile,
                        neural = neuralSnap,
                        perception = lastPerceptionSnapshot,
                        memorySystem = memorySystem,
                        isGrounded = worldPhysicsEngine.isGrounded && !isWorldGravityDropActive,
                        isSleepingNow = isSleepingNow,
                        urgentInterrupt = lastPerceptionSnapshot.peakUrgency > 0.82f
                    )
                    memorySystem.stepConsolidation()

                    // Subtle continuous multi-emotion bias reflecting inner drives
                    if (internalAfter.curiosity > 0.64f) {
                        emotionController.addEmotionBlend(EmotionCategory.CURIOSITY, 0.14f)
                    }
                    if (internalAfter.energy < 0.25f) {
                        emotionController.addEmotionBlend(EmotionCategory.SLEEPINESS, 0.18f)
                        if (stateMachine.currentState == CharacterState.IDLE && worldPhysicsEngine.isGrounded) {
                            stateMachine.transitionTo(CharacterState.SLEEPING, force = false)
                        }
                    } else if (stateMachine.currentState == CharacterState.SLEEPING && internalAfter.energy > 0.85f) {
                        stateMachine.transitionTo(CharacterState.WAKING_UP, force = false)
                    } else if (decision.action == BehaviorActionType.REST && stateMachine.currentState == CharacterState.IDLE && worldPhysicsEngine.isGrounded) {
                        stateMachine.transitionTo(CharacterState.RESTING, force = false)
                    }
                }

                val uiEngaged = manualGaitRemainingSec <= 0f &&
                    lastUiMotionState.phase != co.znxdnd.echotalk.companion.interaction.ContactState.NO_CONTACT
                autonomousMoveX = if (manualGaitRemainingSec > 0f) {
                    0f
                } else {
                    KinematicsSanitizer.sanitizeFloat(
                        when {
                            uiEngaged && abs(lastUiMotionState.desiredMoveX) > 0.01f -> lastUiMotionState.desiredMoveX
                            abs(lastWorldState.moveDirectionX) > 0.01f -> lastWorldState.moveDirectionX
                            else -> lastPlayDirective.moveDirectionX
                        },
                        fallback = 0f,
                        min = -1f,
                        max = 1f
                    )
                }
                desiredVerticalMoveY = if (climbingController.isActivelyHolding() && lastWorldState.currentActivity == ActivityState.CLIMBING) {
                    -0.65f
                } else {
                    lastWorldState.moveDirectionY
                }
                if (manualGaitRemainingSec <= 0f && abs(autonomousMoveX) > 0.04f) {
                    facingSign = if (autonomousMoveX >= 0f) 1f else -1f
                }

                // Trigger upward hop when LivingWorld targets an elevated platform/card
                if (manualGaitRemainingSec <= 0f && !isDragging && !isWorldGravityDropActive && !climbingController.isActivelyHolding() &&
                    lastWorldState.moveDirectionY < -0.5f && stateMachine.currentState != CharacterState.HOPPING
                ) {
                    standingSurfaceId = null
                    worldPhysicsEngine.isGrounded = false
                    worldPhysicsEngine.applyHopImpulse(targetDx = facingSign * 85f, hopHeightVel = -290f, forwardSpeed = 135f)
                    isWorldGravityDropActive = true
                    stateMachine.transitionTo(CharacterState.HOPPING, force = false)
                }

                // Self-healing watchdog for wall stalls, direction oscillation, prolonged freefalls, and corrupt math
                val safety = safetyWatchdog.evaluate(
                    dtSec = safeDt,
                    x = curAnchorX,
                    y = curAnchorFootY,
                    viewportW = viewportW,
                    viewportH = viewportH,
                    desiredMoveX = autonomousMoveX,
                    isGrounded = worldPhysicsEngine.isGrounded && !isWorldGravityDropActive,
                    isClimbing = climbingController.isActivelyHolding(),
                    surfaceRegistry = SurfaceRegistry.instance
                )
                when (safety.action) {
                    RecoveryAction.RESET_NON_FINITE_KINEMATICS, RecoveryAction.GLIDE_TO_SAFE_SUPPORT -> {
                        val safePt = safety.suggestedSafePoint ?: SurfaceRegistry.instance.findNearestSafePlatform(curAnchorX, curAnchorFootY, viewportW, viewportH)
                        val isCorruptOrOffscreen = safety.action == RecoveryAction.RESET_NON_FINITE_KINEMATICS ||
                            !curAnchorX.isFinite() || !curAnchorFootY.isFinite() ||
                            curAnchorFootY > viewportH + 80f || curAnchorFootY < -80f
                        val waitingScrollReaction = lastWorldState.scrollReaction == ScrollReactionAction.WAITING_REACTION && !isCorruptOrOffscreen
                        if (!waitingScrollReaction) {
                            if (isCorruptOrOffscreen) {
                                val targetNormX = KinematicsSanitizer.clampNormalizedAnchorX(safePt.x / viewportW)
                                val targetNormY = KinematicsSanitizer.clampNormalizedAnchorY((safePt.y - footOffset) / viewportH)
                                isWorldGravityDropActive = false
                                standingSurfaceId = null
                                worldPhysicsEngine.velocityX = 0f
                                worldPhysicsEngine.velocityY = 0f
                                worldPhysicsEngine.syncWorldPosition(safePt.x, safePt.y)
                                curAnchorX = safePt.x
                                curAnchorFootY = safePt.y
                                _uiState.update { it.copy(anchorNormalizedX = targetNormX, anchorNormalizedY = targetNormY) }
                            } else {
                                // Engage smooth aerodynamic glide steer toward safe platform without snapping
                                val dxSafe = safePt.x - curAnchorX
                                val steerVelX = (dxSafe * 2.2f).coerceIn(-165f, 165f)
                                worldPhysicsEngine.velocityX = worldPhysicsEngine.velocityX * 0.6f + steerVelX * 0.4f
                                worldPhysicsEngine.velocityY = minOf(worldPhysicsEngine.velocityY * 0.72f, 120f)
                            }
                            livingWorldEngine.abortCurrentTargetAndBlock()
                            uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                            stateMachine.transitionTo(CharacterState.GLIDING, force = false)
                        }
                    }
                    RecoveryAction.ABORT_BLOCKED_TARGET -> {
                        livingWorldEngine.abortCurrentTargetAndBlock()
                        uiInteractionController.releaseCurrentInteraction(cancelledByUser = false)
                        stateMachine.transitionTo(CharacterState.IDLE, force = false)
                    }
                    RecoveryAction.HOP_OVER_OBSTACLE -> {
                        standingSurfaceId = null
                        worldPhysicsEngine.isGrounded = false
                        worldPhysicsEngine.applyHopImpulse(targetDx = safety.hopDirectionX * 90f, hopHeightVel = -255f, forwardSpeed = 140f)
                        isWorldGravityDropActive = true
                        stateMachine.transitionTo(CharacterState.HOPPING, force = false)
                    }
                    RecoveryAction.NONE -> {}
                }

                attentionCandidatesScratch.clear()
                touchReaction.attentionTarget?.let { attentionCandidatesScratch.add(it) }
                lastWorldState.attentionTarget?.let { attentionCandidatesScratch.add(it) }
                envSnapshot.suggestedAttentionTarget?.let { attentionCandidatesScratch.add(it) }
                attentionCandidatesScratch.maxByOrNull { it.priority.level }?.let { topTarget ->
                    if (abs(topTarget.worldPoint.x - curAnchorX) > 10f && abs(autonomousMoveX) < 0.05f) {
                        facingSign = if (topTarget.worldPoint.x >= curAnchorX) 1f else -1f
                    }
                    emotionController.processTrigger(EmotionTriggerContext(topTarget.reason))
                    personalityState.updateEmotionAndAttention(emotionController.currentEmotion, topTarget.id)
                }
            }

            // Single authoritative displacement & force simulation via worldPhysicsEngine
            val prevFootX = curAnchorX
            val curGait = stateMachine.currentState
            val isGaitRequested = curGait == CharacterState.WALKING ||
                curGait == CharacterState.RUNNING ||
                curGait == CharacterState.TIPTOEING ||
                curGait == CharacterState.HOPPING ||
                curGait == CharacterState.SLIDING
            val effectiveMoveDirX = when {
                abs(autonomousMoveX) > 0.05f -> autonomousMoveX
                isGaitRequested -> facingSign
                else -> 0f
            }
            val emoSpeedMul = activePersonality.movementSpeedMultiplier.coerceIn(0.45f, 1.65f)
            val emoForceMul = activePersonality.forceMultiplier.coerceIn(0.55f, 1.55f)
            val targetSpeedPx = when {
                curGait == CharacterState.RUNNING -> 195f
                curGait == CharacterState.TIPTOEING || lastWorldState.activeMovementStyle == MovementStyle.TIPTOE -> 66f
                curGait == CharacterState.SLIDING || lastWorldState.activeMovementStyle == MovementStyle.SLIDE -> 140f
                curGait == CharacterState.HOPPING || lastWorldState.activeMovementStyle == MovementStyle.HOP -> 122f
                else -> 112f
            } * emoSpeedMul

            val physicsOutcome = if (!isDragging) {
                val realSurfacesPresent = SurfaceRegistry.instance.getAllSurfaces().isNotEmpty()
                val activeRegistry = if (realSurfacesPresent && viewportW > 1f && viewportH > 1f) {
                    SurfaceRegistry.instance
                } else {
                    virtualFloorRegistry.clear()
                    virtualFloorRegistry.registerSurface(
                        co.znxdnd.echotalk.companion.physics.SurfaceData(
                            id = "virtual_viewport_floor",
                            bounds = androidx.compose.ui.geometry.Rect(-1000f, curAnchorFootY, activeVpW + 1000f, curAnchorFootY + 140f),
                            material = co.znxdnd.echotalk.companion.physics.SurfaceMaterial.WALKABLE_BAR
                        )
                    )
                    virtualFloorRegistry
                }

                // Synchronize grounded standingSurface membership while letting PhysicsEngine own smooth moving-platform carry
                if (realSurfacesPresent && !isWorldGravityDropActive && !climbingController.isActivelyHolding()) {
                    if (standingSurfaceId == null) {
                        val support = activeRegistry.findSupport(curAnchorX, curAnchorFootY, toleranceY = 18f)
                        if (support != null) {
                            standingSurfaceId = support.id
                            worldPhysicsEngine.bindStandingSurface(support)
                        }
                    } else {
                        val liveSurface = activeRegistry.getWalkableSurfaces().find { it.id == standingSurfaceId }
                        val surfMotion = activeRegistry.getSurfaceMotion(standingSurfaceId)
                        val carriedExpectedX = curAnchorX + surfMotion.deltaX
                        if (liveSurface != null &&
                            carriedExpectedX >= liveSurface.bounds.left - 8f &&
                            carriedExpectedX <= liveSurface.bounds.right + 8f
                        ) {
                            if (worldPhysicsEngine.standingSurface?.id != liveSurface.id) {
                                worldPhysicsEngine.bindStandingSurface(liveSurface)
                            }
                        } else {
                            val transfer = activeRegistry.findSupport(curAnchorX, curAnchorFootY, toleranceY = 20f)
                            if (transfer != null) {
                                standingSurfaceId = transfer.id
                                worldPhysicsEngine.bindStandingSurface(transfer)
                            } else {
                                standingSurfaceId = null
                                worldPhysicsEngine.isGrounded = false
                                isWorldGravityDropActive = true
                            }
                        }
                    }
                }

                val hasDrive = !climbingController.isActivelyHolding() && abs(effectiveMoveDirX) > 0.05f && !isWorldGravityDropActive
                val driveWeight = when {
                    !hasDrive -> 0f
                    curGait == CharacterState.RUNNING -> 1.2f
                    else -> KinematicsSanitizer.sanitizeFloat(abs(effectiveMoveDirX), 0.7f, 0.55f, 1.15f)
                }
                val desiredYaw = when {
                    stateMachine.currentState == CharacterState.TWIRLING -> ((clockSec * 220f) % 360f) - 180f
                    stateMachine.currentState == CharacterState.BREAKDANCE -> ((clockSec * 310f) % 360f) - 180f
                    climbingController.isActivelyHolding() -> facingSign * 76f
                    abs(lastWorldState.desiredYawDeg) > 1f && !hasDrive -> lastWorldState.desiredYawDeg
                    stateMachine.currentState == CharacterState.WAVING ||
                        stateMachine.currentState == CharacterState.REACTING ||
                        stateMachine.currentState == CharacterState.LAUGHING -> 0f
                    else -> null
                }

                val leaningSurfId = when {
                    climbingController.isActivelyHolding() -> null
                    lastUiMotionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.ESTABLISHED_GRAB ||
                        lastUiMotionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.PULLING_ACTIVE ->
                        lastUiMotionState.targetElementId
                    else -> lastContactResult?.leftWallSurface?.id ?: lastContactResult?.rightWallSurface?.id
                }
                val stepOut = worldPhysicsEngine.stepSimulation(
                    dtSec = safeDt,
                    currentX = curAnchorX,
                    currentY = curAnchorFootY,
                    body = collisionBody,
                    registry = activeRegistry,
                    headTiltDeg = facialHeadTiltFallback(),
                    torsoLeanDeg = lastUiMotionState.counterbalanceLeanDeg + activePersonality.spineSlouchDeg * 0.4f,
                    isLiteMode = isLiteQuality,
                    climbingController = climbingController,
                    inputMoveX = if (hasDrive) kotlin.math.sign(effectiveMoveDirX) * driveWeight * emoForceMul else 0f,
                    inputMoveY = desiredVerticalMoveY,
                    applyInputDrive = hasDrive,
                    desiredYawDeg = desiredYaw,
                    externalForceX = lastUiMotionState.reactionForceX,
                    externalForceY = lastUiMotionState.reactionForceY,
                    maxDriveSpeedPx = targetSpeedPx,
                    leaningSurfaceId = leaningSurfId,
                    staminaRatio = climbingController.gripStamina,
                    energyLevel = homeostasisSystem.state.energy,
                    flingVariationSeed = sin(clockSec * 7.3f) * 0.22f
                )
                lastContactResult = stepOut.contactResult
                lastPhysicsOutcome = stepOut
                bodyYawDeg = stepOut.bodyYawDeg
                angularYawVelDeg = stepOut.angularYawVelDeg

                if (stepOut.flungOffThisFrame) {
                    isWorldGravityDropActive = true
                    standingSurfaceId = null
                    stateMachine.transitionTo(CharacterState.FALLING, force = true)
                    expressionController.setExpression(FacialExpression.SURPRISED)
                } else if (stepOut.frictionOutcome == FrictionGripOutcome.SLIP && stepOut.isGrounded) {
                    stateMachine.transitionTo(CharacterState.BALANCING, force = false)
                }
                if (stepOut.landingCompression > 0.01f) {
                    landingCompressionScale = (1f - stepOut.landingCompression).coerceIn(0.78f, 1f)
                    landingCompressionTimerSec = 0.16f
                    physicsController.applyImpulse(
                        verticalVel = 20f,
                        squashKick = (-stepOut.landingCompression * 4.2f).coerceIn(-1.7f, -0.45f)
                    )
                } else if (landingCompressionTimerSec > 0f) {
                    landingCompressionTimerSec = (landingCompressionTimerSec - safeDt).coerceAtLeast(0f)
                    if (landingCompressionTimerSec == 0f) {
                        landingCompressionScale = 1f
                    } else {
                        landingCompressionScale = (landingCompressionScale + (1f - landingCompressionScale) * (safeDt * 12f)).coerceIn(0.78f, 1f)
                    }
                }

                // Fast-tier (~60Hz) protective reflex check & outcome reinforcement
                val climbSnap = ClimbingStepResult(
                    state = climbingController.state,
                    nextX = stepOut.x,
                    nextY = stepOut.y,
                    releasedToFall = !climbingController.isActivelyHolding() && climbingController.state == ClimbingState.WALL_SLIDING,
                    climbStability = if (climbingController.isActivelyHolding()) 0.9f else 1f
                )
                lastReflexCommand = reflexSystem.step(
                    dtSec = safeDt,
                    physics = stepOut,
                    climbing = climbSnap,
                    supportLostTriggered = stepOut.lostSupportThisFrame,
                    nearEdgeSlipping = stepOut.balanceStability < 0.44f
                )
                if (lastReflexCommand.active && lastReflexCommand.priority >= 3) {
                    if (abs(lastReflexCommand.correctiveVx) > 1f) {
                        worldPhysicsEngine.velocityX = (worldPhysicsEngine.velocityX + lastReflexCommand.correctiveVx * 0.35f)
                            .coerceIn(-360f, 360f)
                    }
                    if (clockSec - lastReflexLoggedSec > 1.2f) {
                        lastReflexLoggedSec = clockSec
                        expressionController.notifyStimulus()
                        lastReflexCommand.expressionHint?.let { hint ->
                            expressionController.setExpression(hint, immediate = false)
                        }
                        val incidentTargetId = standingSurfaceId ?: prevStandingSurfaceId ?: "stage_edge"
                        memorySystem.recordOutcome(
                            actionTag = behaviorSystem.activeDecision.action.name,
                            targetId = incidentTargetId,
                            x = stepOut.x,
                            y = stepOut.y,
                            success = false,
                            salience = 0.9f
                        )
                        behaviorSystem.recordOutcome(behaviorSystem.activeDecision.action, incidentTargetId, success = false)
                        homeostasisSystem.recordInteractionFailure(0.10f)
                        neuralSystem.recordOutcome(NeuralNodeId.CLIMB_TENDENCY, -0.45f)
                    }
                } else if (stepOut.isGrounded && (stateMachine.currentState == CharacterState.RESTING || stateMachine.currentState == CharacterState.SITTING) &&
                    clockSec - lastCalmRestLoggedSec > 4.5f
                ) {
                    lastCalmRestLoggedSec = clockSec
                    val calmSurfId = stepOut.contactResult.standingSurface?.id ?: "safe_floor"
                    memorySystem.recordOutcome(
                        actionTag = BehaviorActionType.REST.name,
                        targetId = calmSurfId,
                        x = stepOut.x,
                        y = stepOut.y,
                        success = true,
                        salience = 0.65f,
                        isCalmRest = true
                    )
                }

                val minMarginX = activeVpW * 0.08f
                val maxMarginX = activeVpW * 0.92f
                val hitBorder = stepOut.x <= minMarginX + 0.5f || stepOut.x >= maxMarginX - 0.5f
                if (hitBorder && abs(autonomousMoveX) <= 0.05f && hasDrive) {
                    facingSign = if (stepOut.x <= minMarginX + 0.5f) 1f else -1f
                    worldPhysicsEngine.velocityX = 0f
                }
                val clampedFootX = stepOut.x.coerceIn(minMarginX, maxMarginX)
                var nextNormX = KinematicsSanitizer.clampNormalizedAnchorX(clampedFootX / activeVpW)
                var nextNormY = KinematicsSanitizer.clampNormalizedAnchorY((stepOut.y - footOffset) / activeVpH)

                if (realSurfacesPresent && viewportW > 1f && viewportH > 1f) {
                    if (climbingController.isActivelyHolding()) {
                        isWorldGravityDropActive = false
                        standingSurfaceId = climbingController.activeGripSurface?.id
                    } else if (stepOut.isGrounded || (nextNormY >= 0.92f && stepOut.velocity.vy >= 0f)) {
                        if (isWorldGravityDropActive && (stepOut.landedThisFrame || nextNormY >= 0.92f)) {
                            val safeImpact = KinematicsSanitizer.sanitizeFloat(stepOut.impactSpeed, 150f, 0f, 1200f)
                            physicsController.applyImpulse(verticalVel = (safeImpact * 0.06f).coerceIn(8f, 26f), squashKick = -0.9f)
                            requestState(CharacterState.LANDING, FacialExpression.HAPPY, force = true)
                        }
                        isWorldGravityDropActive = false
                        standingSurfaceId = stepOut.contactResult.standingSurface?.id
                        if (nextNormY >= 0.92f) {
                            worldPhysicsEngine.isGrounded = true
                            worldPhysicsEngine.velocityY = 0f
                        }
                    } else {
                        standingSurfaceId = null
                        if (!isWorldGravityDropActive && stepOut.lostSupportThisFrame) {
                            isWorldGravityDropActive = true
                            stateMachine.transitionTo(CharacterState.FALLING, force = false)
                        } else if (!isWorldGravityDropActive && climbingController.state == ClimbingState.NONE) {
                            isWorldGravityDropActive = true
                        }
                    }
                } else {
                    // Virtual viewport floor stays anchored horizontally smoothly
                    nextNormY = _uiState.value.anchorNormalizedY
                    worldPhysicsEngine.syncWorldPosition(clampedFootX, curAnchorFootY)
                    worldPhysicsEngine.isGrounded = true
                    worldPhysicsEngine.velocityY = 0f
                    isWorldGravityDropActive = false
                }

                curAnchorX = clampedFootX
                curAnchorFootY = nextNormY * activeVpH + footOffset
                _uiState.update { it.copy(anchorNormalizedX = nextNormX, anchorNormalizedY = nextNormY) }

                if (viewportW > 1f && viewportH > 1f && !isDragging && !isWorldGravityDropActive) {
                    if (climbingController.state == ClimbingState.CLIMBING_VERTICAL || climbingController.state == ClimbingState.PULLING_UP) {
                        val targetSt = if (climbingController.state == ClimbingState.PULLING_UP) CharacterState.PULLING_UP else CharacterState.CLIMBING
                        if (stateMachine.currentState != targetSt) stateMachine.transitionTo(targetSt, force = false)
                    } else if (climbingController.state == ClimbingState.HANGING) {
                        if (stateMachine.currentState != CharacterState.HANGING) stateMachine.transitionTo(CharacterState.HANGING, force = false)
                    } else if (hasDrive) {
                        val desiredMoveState = when (lastWorldState.activeMovementStyle) {
                            MovementStyle.HOP -> CharacterState.HOPPING
                            MovementStyle.SLIDE -> CharacterState.SLIDING
                            MovementStyle.TIPTOE -> CharacterState.TIPTOEING
                            MovementStyle.TWIRL -> CharacterState.TWIRLING
                            MovementStyle.BALANCE -> CharacterState.BALANCING
                            else -> if (abs(effectiveMoveDirX) > 0.85f || curGait == CharacterState.RUNNING) {
                                CharacterState.RUNNING
                            } else {
                                CharacterState.WALKING
                            }
                        }
                        if (stateMachine.currentState == CharacterState.IDLE ||
                            (stateMachine.currentState == CharacterState.WALKING && desiredMoveState != CharacterState.WALKING && abs(autonomousMoveX) > 0.05f)
                        ) {
                            stateMachine.transitionTo(desiredMoveState, force = false)
                        }
                    } else {
                        val curSt = stateMachine.currentState
                        if (curSt == CharacterState.WALKING || curSt == CharacterState.RUNNING || curSt == CharacterState.SLIDING || curSt == CharacterState.TIPTOEING) {
                            stateMachine.transitionTo(CharacterState.IDLE, force = false)
                        } else if (lastWorldState.activeMovementStyle == MovementStyle.PEEK && curSt == CharacterState.IDLE) {
                            stateMachine.transitionTo(CharacterState.PEEKING, force = false)
                        }
                    }
                }
                stepOut
            } else {
                lastPhysicsOutcome
            }

            // Character vs Toy Physics: kick rolling balls & rebound off trampoline pillows/cushions
            if (!isDragging && viewportW > 1f && viewportH > 1f) {
                val objOutcome = physicalObjectSystem.resolveCharacterCollisions(
                    characterX = curAnchorX,
                    characterY = curAnchorFootY,
                    charVx = worldPhysicsEngine.velocityX,
                    charVy = worldPhysicsEngine.velocityY
                )
                if (objOutcome.bouncedTrampoline) {
                    standingSurfaceId = null
                    worldPhysicsEngine.isGrounded = false
                    worldPhysicsEngine.velocityY = objOutcome.trampolineVelocityY
                    isWorldGravityDropActive = true
                    physicsController.applyImpulse(verticalVel = -26f, squashKick = 1.4f)
                    CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.TRAMPOLINE_BOING, _uiState.value.soundEnabled)
                    stateMachine.transitionTo(CharacterState.JUMPING, force = true)
                    expressionController.setExpression(FacialExpression.EXCITED)
                } else if (objOutcome.kickedBall) {
                    CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.TAP_BOUNCE, _uiState.value.soundEnabled)
                }
            }

            // Record exact horizontal world displacement produced this frame so stride phase locks 1:1
            lastFrameHorizontalDispPx = abs(curAnchorX - prevFootX)

            if (viewportW > 1f && viewportH > 1f) {
                behaviourContext.updateRuntimeState(
                    activity = lastWorldState.currentActivity,
                    recentActivities = livingWorldEngine.routineController.scheduler.recentSnapshot(),
                    moodState = emotionController.moodState,
                    recentEmotionEvents = emotionController.emotionHistory.recentEvents(),
                    attentionTargetId = attentionController.gazeController.activeTarget?.id,
                    anchorX = _uiState.value.anchorNormalizedX,
                    anchorY = _uiState.value.anchorNormalizedY,
                    activeScreenId = currentScreenId,
                    cooldownsMs = livingWorldEngine.discoveryEngine.cooldown.exportMap(),
                    personalityProfile = livingWorldEngine.personalityEngine.profile
                )
                behaviourContext.persistIfNeeded(force = false)
            }

            val stepResult = stateMachine.step(
                dtSec = safeDt,
                totalClockSec = clockSec,
                inactivityMs = inactivityMs,
                isVisible = _uiState.value.isVisible,
                horizontalDisplacementPx = lastFrameHorizontalDispPx,
                personalityBehavior = activePersonality,
                landingImpactSpeedPx = physicsOutcome?.impactSpeed ?: 0f,
                isJumpAnticipating = physicsOutcome?.isJumpAnticipating ?: false
            )
            stepResult.recommendedExpression?.let { expressionController.setExpression(it) }

            attentionCandidatesScratch.clear()
            touchAwarenessController.lastReaction.attentionTarget?.let { attentionCandidatesScratch.add(it) }
            lastWorldState.attentionTarget?.let { attentionCandidatesScratch.add(it) }
            val gazeOut = attentionController.prioritizeAndLook(
                candidates = attentionCandidatesScratch,
                dtSec = safeDt,
                characterX = curAnchorX,
                characterHeadY = curAnchorFootY - companionStagePx * 0.5f,
                isMotionReduced = false
            )

            if (stepResult.triggeredFootstep) {
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.FOOTSTEP, _uiState.value.soundEnabled)
            }
            if (stepResult.triggeredLanding) {
                physicsController.applyImpulse(verticalVel = 22f, squashKick = -1.6f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.LANDING, _uiState.value.soundEnabled)
            }

            val facial = expressionController.step(safeDt, stateMachine.currentState, isMotionReduced = false)
            activeReactionStage = facial.reactionStage
            lastBodyLanguage = bodyLanguageSystem.update(
                dtSec = safeDt,
                emotionProfile = facial.emotionProfile,
                secondaryEmotion = emotionController.multiEmotionBlend.secondary,
                secondaryWeight = emotionController.multiEmotionBlend.secondaryWeight,
                internalState = homeostasisSystem.state,
                bodyStageGain = 1.0f
            )
            motorSystem.step(
                behavior = behaviorSystem.activeDecision,
                reflex = lastReflexCommand,
                characterX = curAnchorX,
                characterY = curAnchorFootY,
                bodyLanguage = lastBodyLanguage
            )
            val reachRight = (lastUiMotionState.targetHandWorldPos?.x ?: curAnchorX) >= curAnchorX
            val isGrabbingUiOrSurface = lastUiMotionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.ESTABLISHED_GRAB ||
                lastUiMotionState.phase == co.znxdnd.echotalk.companion.interaction.ContactState.PULLING_ACTIVE ||
                climbingController.isActivelyHolding()
            val combinedPeekDeg = if (abs(lastWorldState.peekLeanDeg) > abs(lastPlayDirective.peekLeanDeg)) {
                lastWorldState.peekLeanDeg
            } else {
                lastPlayDirective.peekLeanDeg
            }
            val primary = MotionLibrary.applyPlayfulAndInteractionModifiers(
                base = stepResult.pose,
                clockSec = clockSec,
                armReachProgress = maxOf(lastUiMotionState.armReachProgress, lastReflexCommand.armBraceBoost * 0.7f),
                reachRightHand = reachRight,
                isGrabbingActive = isGrabbingUiOrSurface,
                manualHandOverride = _uiState.value.handPoseOverride,
                counterbalanceLeanDeg = lastUiMotionState.counterbalanceLeanDeg + lastReflexCommand.counterbalanceLeanDeg * 0.45f,
                stretchFactor = maxOf(lastPlayDirective.stretchFactor, lastWorldState.stretchFactor),
                peekLeanDeg = combinedPeekDeg,
                legSwingBoost = maxOf(lastPlayDirective.legSwingPhaseBoost, lastWorldState.legSwingBoost),
                emotionHeadTiltDeg = (facial.emotionProfile.headTiltDeg * 0.35f + lastBodyLanguage.headTiltDeg * 0.30f),
                emotionBodyLeanDeg = (facial.emotionProfile.bodyLeanDeg * 0.50f + lastBodyLanguage.torsoLeanDeg * 0.50f + lastBodyLanguage.spineSlouchDeg * 0.25f),
                emotionArmGestureDeg = (facial.emotionProfile.armGestureDeg * 0.35f + lastBodyLanguage.armGestureDeg * 0.25f),
                gazeTurnRatio = gazeOut.headTurnRatio * 0.6f,
                gazeNodDeg = gazeOut.headNodDeg * 0.6f,
                gazeHeadTiltDeg = gazeOut.headTiltDeg * 0.5f,
                facingSign = facingSign
            )
            val secondary = physicsController.step(
                dtSec = safeDt,
                rootX = primary.rootX,
                rootY = primary.rootY,
                headTiltDeg = primary.headTiltDeg,
                torsoLeanDeg = primary.torsoLeanDeg,
                isLiteMode = isLiteQuality
            )

            val combinedSquashX = (primary.squashX * secondary.squashScaleX).coerceIn(0.84f, 1.18f)
            val combinedStretchY = (primary.stretchY * secondary.stretchScaleY).coerceIn(0.84f, 1.18f)

            voicePulseIntensity = (voicePulseIntensity - safeDt * 0.65f).coerceAtLeast(0f)
            heartPulseIntensity = (heartPulseIntensity - safeDt * 0.55f).coerceAtLeast(0f)
            landingImpactPulse = if (stepResult.triggeredLanding || physicsOutcome?.landedThisFrame == true) {
                1.0f
            } else {
                (landingImpactPulse - safeDt * 2.4f).coerceAtLeast(0f)
            }
            val curSpeedPx = kotlin.math.hypot(worldPhysicsEngine.velocityX, worldPhysicsEngine.velocityY)
            val energyAmp = (0.28f + (curSpeedPx / 260f).coerceIn(0f, 0.45f) + voicePulseIntensity * 0.52f +
                if (stateMachine.currentState == CharacterState.DANCING || stateMachine.currentState == CharacterState.BREAKDANCE) 0.42f else 0f)
                .coerceIn(0.22f, 1.25f)
            val wave0 = (0.35f + energyAmp * (0.42f + 0.42f * abs(sin(clockSec * 7.2f)))).coerceIn(0.22f, 1.28f)
            val wave1 = (0.48f + energyAmp * (0.50f + 0.48f * abs(sin(clockSec * 9.6f + 1.1f)))).coerceIn(0.26f, 1.32f)
            val wave2 = (0.38f + energyAmp * (0.46f + 0.44f * abs(sin(clockSec * 8.1f + 2.3f)))).coerceIn(0.22f, 1.28f)
            val wave3 = (0.42f + energyAmp * (0.48f + 0.45f * abs(sin(clockSec * 10.4f + 3.4f)))).coerceIn(0.24f, 1.30f)
            val isMusicState = stateMachine.currentState == CharacterState.DANCING ||
                stateMachine.currentState == CharacterState.BREAKDANCE ||
                stateMachine.currentState == CharacterState.WAVING

            val assembledPose = CharacterRigPose(
                rootX = primary.rootX,
                rootY = primary.rootY,
                rootTiltDeg = primary.rootTiltDeg,
                squashX = combinedSquashX,
                stretchY = combinedStretchY,
                groundShadowScale = primary.groundShadowScale,
                groundShadowAlpha = primary.groundShadowAlpha,
                pelvisY = primary.pelvisY,
                torsoLeanDeg = primary.torsoLeanDeg,
                torsoTwistX = primary.torsoTwistX,
                breathChestScaleY = primary.breathChestScaleY,
                shoulderBounceY = primary.shoulderBounceY,
                leftArm = primary.leftArm,
                rightArm = primary.rightArm,
                leftHand = primary.leftHand,
                rightHand = primary.rightHand,
                leftLeg = primary.leftLeg,
                rightLeg = primary.rightLeg,
                headOffsetX = primary.headOffsetX + secondary.headInertiaX,
                headOffsetY = primary.headOffsetY + secondary.headInertiaY,
                headTiltDeg = primary.headTiltDeg,
                headNodDeg = primary.headNodDeg,
                headTurnRatio = primary.headTurnRatio,
                eyeLookX = (primary.eyeLookX + gazeOut.eyeLookX * 0.5f + facial.microEyeOffsetX).coerceIn(-1.2f, 1.2f),
                eyeLookY = (primary.eyeLookY + gazeOut.eyeLookY * 0.5f + facial.microEyeOffsetY).coerceIn(-1.1f, 1.1f),
                blinkClosure = facial.blinkClosure,
                expression = facial.profile,
                hair = secondary.hair,
                clothing = secondary.clothing,
                sleepCueIntensity = primary.sleepCueIntensity,
                excitementSparkleIntensity = primary.excitementSparkleIntensity,
                heartCueIntensity = heartPulseIntensity.coerceIn(0f, 1f),
                musicCueIntensity = if (isMusicState) 0.92f else (voicePulseIntensity * 0.85f).coerceIn(0f, 1f),
                chestWave0 = wave0,
                chestWave1 = wave1,
                chestWave2 = wave2,
                chestWave3 = wave3,
                speedMagnitudePx = curSpeedPx,
                landingImpactKick = landingImpactPulse,
                voiceActivity = voicePulseIntensity,
                faceShape = _uiState.value.faceShape,
                facialRig = facial.facialRig
            )

            val rigUnitPx = (companionStagePx / 100f).coerceAtLeast(0.5f)
            val handReachTargetLocal: Vec3? = lastUiMotionState.targetHandWorldPos?.let { target ->
                val c = IKSolver3D.worldDeltaToCharacterLocal(
                    dxPx = target.x - curAnchorX,
                    dyPx = target.y - curAnchorFootY,
                    dzUnits = 11f,
                    unitPx = rigUnitPx,
                    bodyYawDeg = bodyYawDeg
                )
                Vec3(
                    x = KinematicsSanitizer.sanitizeFloat(c.x, 12f, -26f, 26f),
                    y = KinematicsSanitizer.sanitizeFloat(c.y, -32f, -64f, -8f),
                    z = KinematicsSanitizer.sanitizeFloat(c.z, 11f, -24f, 24f)
                )
            }
            val isClimbActive = climbingController.isActivelyHolding()
            val finalLeftHandLocal = if (isClimbActive) {
                climbingController.leftHandAnchor?.let { anchor ->
                    val c = IKSolver3D.worldDeltaToCharacterLocal(
                        dxPx = anchor.x - curAnchorX,
                        dyPx = anchor.y - curAnchorFootY,
                        dzUnits = 11f,
                        unitPx = rigUnitPx,
                        bodyYawDeg = bodyYawDeg
                    )
                    Vec3(
                        x = KinematicsSanitizer.sanitizeFloat(c.x, -10f, -24f, 24f),
                        y = KinematicsSanitizer.sanitizeFloat(c.y, -48f, -64f, -10f),
                        z = KinematicsSanitizer.sanitizeFloat(c.z, 11f, -22f, 22f)
                    )
                }
            } else if (!reachRight) handReachTargetLocal else null
            val finalRightHandLocal = if (isClimbActive) {
                climbingController.rightHandAnchor?.let { anchor ->
                    val c = IKSolver3D.worldDeltaToCharacterLocal(
                        dxPx = anchor.x - curAnchorX,
                        dyPx = anchor.y - curAnchorFootY,
                        dzUnits = 11f,
                        unitPx = rigUnitPx,
                        bodyYawDeg = bodyYawDeg
                    )
                    Vec3(
                        x = KinematicsSanitizer.sanitizeFloat(c.x, 10f, -24f, 24f),
                        y = KinematicsSanitizer.sanitizeFloat(c.y, -48f, -64f, -10f),
                        z = KinematicsSanitizer.sanitizeFloat(c.z, 11f, -22f, 22f)
                    )
                }
            } else if (reachRight) handReachTargetLocal else null
            val climbLeftFootLocal = if (isClimbActive) {
                climbingController.leftFootAnchor?.let { anchor ->
                    val c = IKSolver3D.worldDeltaToCharacterLocal(
                        dxPx = anchor.x - curAnchorX,
                        dyPx = anchor.y - curAnchorFootY,
                        dzUnits = 7f,
                        unitPx = rigUnitPx,
                        bodyYawDeg = bodyYawDeg
                    )
                    Vec3(
                        x = KinematicsSanitizer.sanitizeFloat(c.x, -6f, -20f, 20f),
                        y = KinematicsSanitizer.sanitizeFloat(c.y, -6f, -28f, 4f),
                        z = KinematicsSanitizer.sanitizeFloat(c.z, 7f, -18f, 18f)
                    )
                }
            } else null
            val climbRightFootLocal = if (isClimbActive) {
                climbingController.rightFootAnchor?.let { anchor ->
                    val c = IKSolver3D.worldDeltaToCharacterLocal(
                        dxPx = anchor.x - curAnchorX,
                        dyPx = anchor.y - curAnchorFootY,
                        dzUnits = 7f,
                        unitPx = rigUnitPx,
                        bodyYawDeg = bodyYawDeg
                    )
                    Vec3(
                        x = KinematicsSanitizer.sanitizeFloat(c.x, 6f, -20f, 20f),
                        y = KinematicsSanitizer.sanitizeFloat(c.y, -6f, -28f, 4f),
                        z = KinematicsSanitizer.sanitizeFloat(c.z, 7f, -18f, 18f)
                    )
                }
            } else null

            val effectivePosture = when {
                climbingController.state == ClimbingState.HANGING -> PhysicalPostureMode.HANGING
                isClimbActive -> PhysicalPostureMode.CLIMBING
                isWorldGravityDropActive || !(physicsOutcome?.isGrounded ?: true) -> PhysicalPostureMode.AIRBORNE
                stateMachine.currentState == CharacterState.SITTING -> PhysicalPostureMode.SITTING
                stateMachine.currentState == CharacterState.LYING_DOWN ||
                    stateMachine.currentState == CharacterState.SLEEPING -> PhysicalPostureMode.LYING_DOWN
                physicsOutcome?.isJumpAnticipating == true -> PhysicalPostureMode.CROUCHING
                else -> physicsOutcome?.postureMode ?: PhysicalPostureMode.STANDING
            }
            val stateImpactSquash = if (stateMachine.currentState == CharacterState.LANDING && (physicsOutcome?.impactSpeed ?: 0f) > 60f) {
                (1f - ((physicsOutcome?.impactSpeed ?: 0f) / 1800f)).coerceIn(0.82f, 1f)
            } else 1f
            val impactSquash = minOf(landingCompressionScale, stateImpactSquash)

            val solved3D = LayeredAnimationPipeline.solvePose3D(
                rig = rig3D,
                pose = assembledPose,
                characterState = stateMachine.currentState,
                emotionProfile = facial.emotionProfile,
                bodyYawDeg = bodyYawDeg,
                cameraYawDeg = cameraPreviewYawDeg,
                cameraPitchDeg = cameraPreviewPitchDeg,
                isGrounded = !isWorldGravityDropActive && (physicsOutcome?.isGrounded ?: true),
                leftHandTargetLocal = finalLeftHandLocal,
                rightHandTargetLocal = finalRightHandLocal,
                handReachBlend = if (isClimbActive) 1f else lastUiMotionState.armReachProgress,
                isGrabbing = isGrabbingUiOrSurface,
                secondaryMotion = secondary,
                leftFootTargetLocal = climbLeftFootLocal,
                rightFootTargetLocal = climbRightFootLocal,
                footReachBlend = if (isClimbActive) 0.9f else 0f,
                balanceComShiftX = climbingController.weightDistribution.comShiftX + (physicsOutcome?.centerOfMassOffsetX ?: 0f),
                bodyPitchDeg = physicsOutcome?.bodyPitchDeg ?: 0f,
                bodyRollDeg = physicsOutcome?.bodyRollDeg ?: 0f,
                impactSquashScale = impactSquash,
                postureMode = effectivePosture,
                pendulumAngleDeg = physicsOutcome?.pendulumAngleDeg ?: 0f
            )

            // Sync held physical objects with solved 3D hand bone world coordinates
            val rightHandSolved = solved3D.evaluatedBones[SkeletonBones3D.RIGHT_HAND]
            if (physicalObjectSystem.heldObjectId != null && rightHandSolved != null) {
                physicalObjectSystem.syncHeldObjectHandPosition(
                    handX = curAnchorX + rightHandSolved.endWorld.x * rigUnitPx,
                    handY = curAnchorFootY + rightHandSolved.endWorld.y * rigUnitPx
                )
            }

            _poseState.value = KinematicsSanitizer.sanitizePose(
                assembledPose.copy(pose3D = solved3D)
            )

            syncUiMetadataIfChanged(stepResult.stateChangedTo)
        } catch (t: Throwable) {
            Log.w(TAG, "Companion stepFrame recovered safely: ${t.message}")
            recoverToSafeIdle()
        }
    }

    private fun facialHeadTiltFallback(): Float =
        expressionController.emotionController.currentProfile.headTiltDeg

    private fun syncUiMetadataIfChanged(changedTo: CharacterState?) {
        val state = stateMachine.currentState
        val expr = expressionController.currentExpression
        val curUi = _uiState.value
        val curEnergy = homeostasisSystem.state.energy
        val curBehavior = behaviorSystem.activeDecision.action
        val curStage = activeReactionStage
        if (changedTo != null ||
            curUi.currentState != state ||
            curUi.currentExpression != expr ||
            curUi.activeBehaviorAction != curBehavior ||
            curUi.activeReactionStage != curStage ||
            abs(curUi.energyLevel - curEnergy) > 0.04f
        ) {
            _uiState.update {
                it.copy(
                    currentState = state,
                    currentExpression = expr,
                    energyLevel = curEnergy,
                    activeBehaviorAction = curBehavior,
                    activeReactionStage = curStage
                )
            }
        }
    }

    // -------------------------------------------------------------
    // DIRECT STATE / EXPRESSION CONTROLS (Motion Library & Studio)
    // -------------------------------------------------------------

    fun requestState(
        state: CharacterState,
        expression: FacialExpression? = null,
        lookTarget: LookTarget = LookTarget.CENTER,
        variant: Int = -1,
        force: Boolean = true,
        caption: String? = null
    ): Boolean {
        lastInteractionMs = System.currentTimeMillis()
        autonomousSitActive = false
        manualGaitRemainingSec = if (
            state == CharacterState.WALKING ||
            state == CharacterState.RUNNING ||
            state == CharacterState.TIPTOEING ||
            state == CharacterState.HOPPING ||
            state == CharacterState.SLIDING
        ) {
            state.defaultDurationSec ?: 2.4f
        } else {
            0f
        }
        val resolvedVariant = if (variant >= 0) variant else uniqueDecisionEngine.pickUniqueVariant(6)
        val outcome = stateMachine.transitionTo(
            targetState = state,
            force = force,
            variant = resolvedVariant,
            lookTarget = lookTarget
        )
        if (!outcome.accepted) return false

        val chosenExpr = expression ?: outcome.recommendedExpression ?: FacialExpression.NEUTRAL
        expressionController.setExpression(chosenExpr)

        when (state) {
            CharacterState.JUMPING, CharacterState.HOPPING -> {
                if (viewportW > 1f && viewportH > 1f && SurfaceRegistry.instance.getWalkableSurfaces().isNotEmpty() && worldPhysicsEngine.isGrounded) {
                    worldPhysicsEngine.startJumpWithAnticipation(
                        impulseVy = if (state == CharacterState.JUMPING) -350f else -270f
                    )
                }
                physicsController.applyImpulse(verticalVel = -26f, squashKick = 1.4f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.TAP_BOUNCE, _uiState.value.soundEnabled)
            }
            CharacterState.SITTING -> {
                worldPhysicsEngine.setPostureMode(PhysicalPostureMode.SITTING)
            }
            CharacterState.LYING_DOWN -> {
                worldPhysicsEngine.setPostureMode(PhysicalPostureMode.LYING_DOWN)
            }
            CharacterState.STANDING_UP, CharacterState.IDLE, CharacterState.WALKING, CharacterState.RUNNING -> {
                worldPhysicsEngine.setPostureMode(PhysicalPostureMode.STANDING)
            }
            CharacterState.TWIRLING, CharacterState.WAVING, CharacterState.BREAKDANCE -> {
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.WAVE_CHIME, _uiState.value.soundEnabled)
            }
            CharacterState.BACKFLIP -> {
                physicsController.applyImpulse(verticalVel = -28f, squashKick = 1.35f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.FLING_WHOOSH, _uiState.value.soundEnabled)
            }
            CharacterState.HANDSTAND -> {
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.TAP_BOUNCE, _uiState.value.soundEnabled)
            }
            CharacterState.LAUGHING -> {
                physicsController.applyImpulse(verticalVel = 8f, squashKick = -0.5f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.GIGGLE_CHIME, _uiState.value.soundEnabled)
            }
            CharacterState.SURPRISED -> {
                physicsController.applyImpulse(verticalVel = -16f, squashKick = 0.8f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.SURPRISE_POP, _uiState.value.soundEnabled)
            }
            CharacterState.SLEEPING -> {
                worldPhysicsEngine.setPostureMode(PhysicalPostureMode.LYING_DOWN)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.SLEEPY_SIGH, _uiState.value.soundEnabled)
            }
            else -> {}
        }

        _uiState.update {
            it.copy(
                currentState = stateMachine.currentState,
                currentExpression = expressionController.currentExpression,
                statusCaption = caption
            )
        }
        return true
    }

    fun requestExpression(expression: FacialExpression) {
        lastInteractionMs = System.currentTimeMillis()
        expressionController.setExpression(expression)
        _uiState.update { it.copy(currentExpression = expression) }
    }

    fun requestExpressionBlend(
        primary: EmotionCategory,
        secondary: EmotionCategory,
        secondaryWeight: Float = 0.58f
    ) {
        lastInteractionMs = System.currentTimeMillis()
        expressionController.setEmotionBlend(primary, secondary, secondaryWeight)
        _uiState.update { it.copy(currentExpression = expressionController.currentExpression) }
    }

    fun triggerBlink() {
        expressionController.triggerManualBlink()
    }

    // -------------------------------------------------------------
    // USER INTERACTION HANDLERS (With Cooldowns & Anti-Spam)
    // -------------------------------------------------------------

    fun onTapHead() {
        val now = System.currentTimeMillis()
        if (now - lastTapMs < config.interactionCooldownMs) return
        val deltaSincePrev = now - lastTapMs
        lastTapMs = now
        lastInteractionMs = now
        priorityManager.notifyUserUiActivity(nowMs = now)
        uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
        perceptionEngine.ingest(SensoryEvent(SensoryEventType.USER_TAP, "tap_head", rawIntensity = 0.9f, timestampMs = now))
        homeostasisSystem.recordSocialAttention(0.24f)
        personalitySystem.nudgeFromOutcome(isPositiveSocial = true, isExplorationSuccess = false)
        neuralSystem.recordOutcome(NeuralNodeId.SOCIAL_APPROACH_TENDENCY, 0.4f)

        if (stateMachine.currentState == CharacterState.SLEEPING) {
            emotionController.processTrigger(EmotionTriggerContext("tap_head", nearUserTap = true))
            requestState(CharacterState.WAKING_UP, FacialExpression.SURPRISED)
            return
        }

        consecutiveTapCount = if (deltaSincePrev < 1600L) consecutiveTapCount + 1 else 1

        when {
            consecutiveTapCount >= 5 -> {
                consecutiveTapCount = 0
                emotionController.processTrigger(EmotionTriggerContext("multi_tap", nearUserTap = true))
                requestState(CharacterState.SHY, FacialExpression.EMBARRASSED)
                physicsController.applyImpulse(horizontalVel = 14f, verticalVel = 10f, squashKick = -0.6f)
            }
            consecutiveTapCount % 3 == 0 -> {
                emotionController.processTrigger(EmotionTriggerContext("tap_head", nearUserTap = true))
                requestState(CharacterState.LAUGHING, FacialExpression.LAUGHING)
            }
            else -> {
                heartPulseIntensity = 1.0f
                emotionController.processTrigger(EmotionTriggerContext("tap_head", nearUserTap = true))
                requestState(CharacterState.REACTING, FacialExpression.HAPPY)
                physicsController.applyImpulse(verticalVel = 15f, horizontalVel = 8f, squashKick = -0.8f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.HEART_CHIME, _uiState.value.soundEnabled)
            }
        }
    }

    fun onTapBody() {
        val now = System.currentTimeMillis()
        if (now - lastTapMs < config.interactionCooldownMs) return
        lastTapMs = now
        lastInteractionMs = now
        priorityManager.notifyUserUiActivity(nowMs = now)
        uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
        perceptionEngine.ingest(SensoryEvent(SensoryEventType.USER_TAP, "tap_body", rawIntensity = 0.85f, timestampMs = now))
        homeostasisSystem.recordSocialAttention(0.20f)
        homeostasisSystem.recordInteractionSuccess(0.08f)

        if (stateMachine.currentState == CharacterState.SLEEPING) {
            emotionController.processTrigger(EmotionTriggerContext("tap_body", nearUserTap = true))
            requestState(CharacterState.WAKING_UP, FacialExpression.CURIOUS)
            return
        }

        emotionController.processTrigger(EmotionTriggerContext("tap_body", nearUserTap = true))
        when (uniqueDecisionEngine.pickUniqueTapReaction(7)) {
            0 -> requestState(CharacterState.WAVING, FacialExpression.HAPPY)
            1 -> requestState(CharacterState.JUMPING, FacialExpression.EXCITED)
            2 -> requestState(CharacterState.HOPPING, FacialExpression.EXCITED)
            3 -> requestState(CharacterState.DANCING, FacialExpression.HAPPY)
            4 -> requestState(CharacterState.TWIRLING, FacialExpression.EXCITED)
            5 -> requestState(CharacterState.PEEKING, FacialExpression.CURIOUS)
            else -> requestState(CharacterState.PLAYING, FacialExpression.PROUD)
        }
    }

    fun onLongPressStart() {
        isHolding = true
        lastInteractionMs = System.currentTimeMillis()
        priorityManager.notifyUserUiActivity()
        uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
        emotionController.processTrigger(EmotionTriggerContext("drag_start"))
        requestState(CharacterState.INTERACTING, FacialExpression.CURIOUS, force = true)
    }

    fun onLongPressRelease() {
        if (!isHolding) return
        isHolding = false
        lastInteractionMs = System.currentTimeMillis()
        physicsController.applyImpulse(verticalVel = 14f, squashKick = -0.9f)
        requestState(CharacterState.LANDING, FacialExpression.HAPPY, force = true)
    }

    fun onDragStart() {
        isDragging = true
        dragTrackVelX = 0f
        dragTrackVelY = 0f
        lastDragSampleNanos = System.nanoTime()
        lastInteractionMs = System.currentTimeMillis()
        priorityManager.setUserDraggingCharacter(true, lastInteractionMs)
        uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
        emotionController.processTrigger(EmotionTriggerContext("drag_start"))
        if (stateMachine.currentState != CharacterState.INTERACTING) {
            stateMachine.transitionTo(CharacterState.INTERACTING, force = true)
            expressionController.setExpression(FacialExpression.SURPRISED)
            _uiState.update {
                it.copy(currentState = CharacterState.INTERACTING, currentExpression = FacialExpression.SURPRISED)
            }
        }
    }

    fun updateNormalizedAnchor(normX: Float, normY: Float, dragDeltaPxX: Float = 0f, dragDeltaPxY: Float = 0f) {
        val clampedX = KinematicsSanitizer.clampNormalizedAnchorX(normX)
        val clampedY = KinematicsSanitizer.clampNormalizedAnchorY(normY)
        val vpW = if (viewportW > 1f) viewportW else 420f
        val vpH = if (viewportH > 1f) viewportH else 860f
        val newFootX = clampedX * vpW
        val newFootY = clampedY * vpH + companionStagePx * 0.37f
        worldPhysicsEngine.syncWorldPosition(newFootX, newFootY)
        hasSyncedPhysicsOrigin = true
        if (isDragging) {
            val nowNanos = System.nanoTime()
            val dtDrag = ((nowNanos - lastDragSampleNanos) / 1_000_000_000f).coerceIn(0.008f, 0.06f)
            lastDragSampleNanos = nowNanos
            val instVx = (dragDeltaPxX / dtDrag).coerceIn(-680f, 680f)
            val instVy = (dragDeltaPxY / dtDrag).coerceIn(-680f, 680f)
            dragTrackVelX = dragTrackVelX * 0.45f + instVx * 0.55f
            dragTrackVelY = dragTrackVelY * 0.45f + instVy * 0.55f

            standingSurfaceId = null
            isWorldGravityDropActive = false
            val vx = KinematicsSanitizer.sanitizeFloat(-dragDeltaPxX * 0.45f, 0f, -18f, 18f)
            val vy = KinematicsSanitizer.sanitizeFloat(-dragDeltaPxY * 0.35f, 0f, -15f, 15f)
            if (abs(dragDeltaPxX) > 1f) {
                facingSign = if (dragDeltaPxX >= 0f) 1f else -1f
            }
            physicsController.applyImpulse(horizontalVel = vx, verticalVel = vy)
        } else {
            worldPhysicsEngine.velocityX = 0f
            worldPhysicsEngine.velocityY = 0f
        }
        _uiState.update { it.copy(anchorNormalizedX = clampedX, anchorNormalizedY = clampedY) }
    }

    fun onDragEnd() {
        isDragging = false
        lastInteractionMs = System.currentTimeMillis()
        priorityManager.setUserDraggingCharacter(false, lastInteractionMs)
        prefs?.edit {
            putFloat(KEY_ANCHOR_X, _uiState.value.anchorNormalizedX)
            putFloat(KEY_ANCHOR_Y, _uiState.value.anchorNormalizedY)
        }
        val flingSpeed = kotlin.math.hypot(dragTrackVelX, dragTrackVelY)
        val hasSurfaces = viewportW > 1f && viewportH > 1f && SurfaceRegistry.instance.getWalkableSurfaces().isNotEmpty()
        if (flingSpeed > 155f && hasSurfaces) {
            standingSurfaceId = null
            worldPhysicsEngine.applyFlingImpulse(
                vxPx = dragTrackVelX * 0.92f,
                vyPx = (dragTrackVelY * 0.92f).coerceAtMost(-85f)
            )
            isWorldGravityDropActive = true
            CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.FLING_WHOOSH, _uiState.value.soundEnabled)
            val throwState = if (flingSpeed > 340f) CharacterState.BACKFLIP else CharacterState.GLIDING
            requestState(throwState, FacialExpression.EXCITED, force = true)
        } else {
            physicsController.applyImpulse(verticalVel = 16f, squashKick = -0.8f)
            if (hasSurfaces) {
                standingSurfaceId = null
                worldPhysicsEngine.isGrounded = false
                worldPhysicsEngine.velocityY = 0f
                isWorldGravityDropActive = true
            }
            requestState(CharacterState.LANDING, FacialExpression.HAPPY, force = true)
        }
        dragTrackVelX = 0f
        dragTrackVelY = 0f
    }

    fun setPersonalityTrait(trait: PersonalityTrait, value: Float) {
        livingWorldEngine.personalityEngine.setTrait(trait, value)
        personalitySystem.setTrait(trait, value)
        behaviourContext.updateRuntimeState(personalityProfile = livingWorldEngine.personalityEngine.profile)
        behaviourContext.persistIfNeeded(force = true)
    }

    fun onUserPointerEvent(event: TouchEventData) {
        if (!_uiState.value.isCompanionEnabled || _uiState.value.displayMode == CharacterDisplayMode.DISABLED) {
            return
        }
        val anchorX = _uiState.value.anchorNormalizedX * viewportW.coerceAtLeast(1f)
        val anchorFootY = _uiState.value.anchorNormalizedY * viewportH.coerceAtLeast(1f) + companionStagePx * 0.37f
        val reaction = touchAwarenessController.onPointerEvent(event, anchorX, anchorFootY)
        if (event.type == TouchInteractionType.TAP || event.type == TouchInteractionType.PRESS) {
            val hitObj = physicalObjectSystem.handleUserTapNearObject(Offset(event.position.x, event.position.y))
            if (hitObj != null) {
                emotionController.recordEmotionEvent(
                    EmotionEvent("object_play_success", EmotionCategory.PLAYFULNESS, 0.78f, event.timestampMs)
                )
            }
            if (uiInteractionController.motionState.phase != co.znxdnd.echotalk.companion.interaction.ContactState.NO_CONTACT) {
                uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
            }
        }
        reaction.suggestedEmotion?.let { emo ->
            emotionController.setEmotion(emo, intensity = 0.72f, holdDurationSec = 1.5f, priority = 2)
        }
    }

    fun onUserTapObserved(tapPoint: Offset) {
        onUserPointerEvent(
            TouchEventData(
                type = TouchInteractionType.TAP,
                position = TouchPosition(tapPoint.x, tapPoint.y)
            )
        )
    }

    fun updateViewportMetrics(widthPx: Float, heightPx: Float, stageSizePx: Float) {
        viewportW = KinematicsSanitizer.sanitizeFloat(widthPx, viewportW.coerceAtLeast(0f), 0f, 10_000f)
        viewportH = KinematicsSanitizer.sanitizeFloat(heightPx, viewportH.coerceAtLeast(0f), 0f, 10_000f)
        companionStagePx = KinematicsSanitizer.sanitizeFloat(stageSizePx, 124f, 32f, 600f)
    }

    fun setHandPoseMode(poseType: HandPoseType?) {
        lastInteractionMs = System.currentTimeMillis()
        _uiState.update { it.copy(handPoseOverride = poseType) }
    }

    fun toggleHandOpenClose() {
        val next = when (_uiState.value.handPoseOverride) {
            HandPoseType.OPEN -> HandPoseType.CLOSED
            HandPoseType.CLOSED -> HandPoseType.GRAB
            HandPoseType.GRAB -> null
            else -> HandPoseType.OPEN
        }
        setHandPoseMode(next)
    }

    fun setPhysicsDebugEnabled(enabled: Boolean) {
        _uiState.update { it.copy(isPhysicsDebugEnabled = enabled) }
    }

    fun resetPosition() {
        lastInteractionMs = System.currentTimeMillis()
        standingSurfaceId = null
        isWorldGravityDropActive = false
        worldPhysicsEngine.velocityX = 0f
        worldPhysicsEngine.velocityY = 0f
        val vpW = if (viewportW > 1f) viewportW else 420f
        val vpH = if (viewportH > 1f) viewportH else 860f
        worldPhysicsEngine.syncWorldPosition(0.88f * vpW, 0.78f * vpH + companionStagePx * 0.37f)
        hasSyncedPhysicsOrigin = true
        prefs?.edit {
            putFloat(KEY_ANCHOR_X, 0.88f)
            putFloat(KEY_ANCHOR_Y, 0.78f)
        }
        _uiState.update { it.copy(anchorNormalizedX = 0.88f, anchorNormalizedY = 0.78f) }
        requestState(CharacterState.WAVING, FacialExpression.HAPPY, force = true)
    }

    // -------------------------------------------------------------
    // APPLICATION AWARENESS (Debounced & Priority-Filtered)
    // -------------------------------------------------------------

    fun onAppEvent(event: CompanionAppEvent) {
        val ui = _uiState.value
        if (!ui.isCompanionEnabled || ui.displayMode == CharacterDisplayMode.DISABLED || !ui.isForegrounded) return
        val now = System.currentTimeMillis()

        // Critical error/sent/call reactions bypass low-frequency cooldown slightly, while screen changes respect debounce
        val minCooldown = when (event) {
            is CompanionAppEvent.ScreenChanged -> 3_200L
            is CompanionAppEvent.OperationLoading -> 1_800L
            else -> config.eventReactionCooldownMs
        }
        if (event !is CompanionAppEvent.AppOpened && now - lastAppEventMs < minCooldown) return
        lastAppEventMs = now

        when (event) {
            is CompanionAppEvent.AppOpened -> {
                perceptionEngine.ingest(SensoryEvent(SensoryEventType.APP_NOTIFICATION, "app_opened", rawIntensity = 0.8f, timestampMs = now))
                homeostasisSystem.recordSocialAttention(0.22f)
                requestState(CharacterState.WAVING, FacialExpression.HAPPY, force = false)
            }
            is CompanionAppEvent.ScreenChanged -> {
                currentScreenId = event.tabId
                standingSurfaceId = null
                perceptionEngine.ingest(SensoryEvent(SensoryEventType.APP_SCREEN_CHANGED, "screen_${event.tabId}", rawIntensity = 0.82f, timestampMs = now))
                behaviourContext.updateRuntimeState(
                    activeScreenId = currentScreenId,
                    moodState = emotionController.moodState,
                    activity = lastWorldState.currentActivity
                )
                behaviourContext.persistIfNeeded(force = false)
                // Subtle curious glance toward the UI when idle without wiping mood continuity
                if (stateMachine.currentState == CharacterState.IDLE) {
                    val look = when (event.tabId) {
                        "arcade" -> LookTarget.USER
                        "ai" -> LookTarget.UP
                        else -> LookTarget.RIGHT
                    }
                    stateMachine.transitionTo(
                        CharacterState.LOOKING_AROUND,
                        force = false,
                        lookTarget = look
                    ).recommendedExpression?.let { expressionController.setExpression(it) }
                }
            }
            is CompanionAppEvent.MessageSent -> {
                voicePulseIntensity = 1.0f
                perceptionEngine.ingest(SensoryEvent(SensoryEventType.ACTION_OUTCOME, "msg_sent", rawIntensity = 0.78f, timestampMs = now))
                homeostasisSystem.recordInteractionSuccess(0.12f)
                if (stateMachine.currentState.priority.level <= CharacterState.REACTING.priority.level) {
                    requestState(CharacterState.REACTING, FacialExpression.HAPPY, force = false)
                    physicsController.applyImpulse(verticalVel = -10f, squashKick = 0.5f)
                }
            }
            is CompanionAppEvent.MessageFailed, is CompanionAppEvent.OperationError -> {
                perceptionEngine.ingest(SensoryEvent(SensoryEventType.ACTION_OUTCOME, "op_error", rawIntensity = 0.90f, timestampMs = now))
                homeostasisSystem.recordInteractionFailure(0.14f)
                requestState(CharacterState.CONFUSED, FacialExpression.CONFUSED, force = true)
            }
            is CompanionAppEvent.NotificationReceived -> {
                voicePulseIntensity = 0.7f
                perceptionEngine.ingest(SensoryEvent(SensoryEventType.APP_NOTIFICATION, "app_notification", rawIntensity = 0.85f, timestampMs = now))
                stateMachine.transitionTo(
                    CharacterState.LOOKING_AROUND,
                    force = false,
                    lookTarget = LookTarget.NOTIFICATION_AREA
                )
                expressionController.setExpression(FacialExpression.CURIOUS)
            }
            is CompanionAppEvent.RoomJoined -> {
                voicePulseIntensity = 0.9f
                homeostasisSystem.recordSocialAttention(0.25f)
                requestState(CharacterState.WAVING, FacialExpression.EXCITED, force = false)
            }
            is CompanionAppEvent.CallConnected -> {
                voicePulseIntensity = 1.0f
                homeostasisSystem.recordSocialAttention(0.30f)
                requestState(CharacterState.EXCITED, FacialExpression.PROUD, force = false)
            }
            is CompanionAppEvent.OperationLoading -> {
                if (event.isLoading && stateMachine.currentState == CharacterState.IDLE) {
                    stateMachine.transitionTo(CharacterState.RESTING, force = false)
                    expressionController.setExpression(FacialExpression.FOCUSED)
                } else if (!event.isLoading && stateMachine.currentState == CharacterState.RESTING) {
                    stateMachine.transitionTo(CharacterState.IDLE, force = true)
                    expressionController.setExpression(FacialExpression.NEUTRAL)
                }
            }
            is CompanionAppEvent.GameWon -> {
                voicePulseIntensity = 1.0f
                heartPulseIntensity = 1.0f
                homeostasisSystem.recordInteractionSuccess(0.25f)
                neuralSystem.recordOutcome(NeuralNodeId.PLAY_TENDENCY, 0.7f)
                CompanionAudioBridge.playCue(appContext, CompanionSoundEvent.VICTORY_FANFARE, _uiState.value.soundEnabled)
                requestState(CharacterState.BACKFLIP, FacialExpression.EXCITED, force = true)
            }
        }
    }

    fun onMomentSavedContext() {
        val ui = _uiState.value
        if (!ui.isCompanionEnabled || ui.displayMode == CharacterDisplayMode.DISABLED || !ui.isForegrounded) return
        val now = System.currentTimeMillis()
        if (now - lastAppEventMs < config.eventReactionCooldownMs) return
        lastAppEventMs = now
        heartPulseIntensity = 0.85f
        homeostasisSystem.recordInteractionSuccess(0.14f)
        if (stateMachine.currentState.priority.level <= CharacterState.REACTING.priority.level) {
            requestState(CharacterState.REACTING, FacialExpression.HAPPY, force = false)
        }
    }

    fun onInterestsUpdatedContext() {
        val ui = _uiState.value
        if (!ui.isCompanionEnabled || ui.displayMode == CharacterDisplayMode.DISABLED || !ui.isForegrounded) return
        val now = System.currentTimeMillis()
        if (now - lastAppEventMs < 2_400L) return
        lastAppEventMs = now
        if (stateMachine.currentState == CharacterState.IDLE) {
            stateMachine.transitionTo(
                CharacterState.LOOKING_AROUND,
                force = false,
                lookTarget = LookTarget.USER
            ).recommendedExpression?.let { expressionController.setExpression(it) }
        }
    }

    // -------------------------------------------------------------
    // PREFERENCES, LIFECYCLE & SELF-RECOVERY
    // -------------------------------------------------------------

    fun setCompanionEnabled(enabled: Boolean) {
        prefs?.edit {
            putBoolean(KEY_COMPANION_ENABLED, enabled)
            putString(KEY_DISPLAY_MODE, preferredActiveDisplayMode.name)
        }
        if (!enabled) {
            isDragging = false
            isHolding = false
            isWorldGravityDropActive = false
            climbingController.releaseGrip()
            priorityManager.setUserDraggingCharacter(false)
            uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
            livingWorldEngine.pauseAndRecoverSafe()
            worldPhysicsEngine.pause()
            processingScheduler.reset()
            neuralSystem.scheduler.reset()
            _uiState.update {
                it.copy(
                    isCompanionEnabled = false,
                    displayMode = CharacterDisplayMode.DISABLED
                )
            }
            recoverToSafeIdle()
        } else {
            val restored = if (preferredActiveDisplayMode == CharacterDisplayMode.DISABLED) {
                CharacterDisplayMode.STANDARD
            } else {
                preferredActiveDisplayMode
            }
            preferredActiveDisplayMode = restored
            if (_uiState.value.isForegrounded) {
                worldPhysicsEngine.resume()
            }
            _uiState.update {
                it.copy(
                    isCompanionEnabled = true,
                    displayMode = restored,
                    isVisible = true
                )
            }
            requestState(CharacterState.WAVING, FacialExpression.HAPPY, force = true)
        }
    }

    fun setDisplayMode(mode: CharacterDisplayMode) {
        if (mode == CharacterDisplayMode.DISABLED) {
            setCompanionEnabled(false)
            return
        }
        preferredActiveDisplayMode = mode
        prefs?.edit {
            putBoolean(KEY_COMPANION_ENABLED, true)
            putString(KEY_DISPLAY_MODE, mode.name)
        }
        if (_uiState.value.isForegrounded) {
            worldPhysicsEngine.resume()
        }
        _uiState.update {
            it.copy(
                isCompanionEnabled = true,
                displayMode = mode,
                isVisible = true
            )
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        prefs?.edit { putBoolean(KEY_SOUND_ENABLED, enabled) }
        _uiState.update { it.copy(soundEnabled = enabled) }
    }

    fun setCharacterVisible(visible: Boolean) {
        _uiState.update { it.copy(isVisible = visible) }
        if (!visible) {
            recoverToSafeIdle()
        }
    }

    fun onAppBackgrounded() {
        _uiState.update { it.copy(isForegrounded = false) }
        isDragging = false
        isHolding = false
        isWorldGravityDropActive = false
        climbingController.releaseGrip()
        priorityManager.setUserDraggingCharacter(false)
        uiInteractionController.releaseCurrentInteraction(cancelledByUser = true)
        livingWorldEngine.pauseAndRecoverSafe()
        processingScheduler.reset()
        neuralSystem.scheduler.reset()
        behaviourContext.updateRuntimeState(
            activity = livingWorldEngine.state.currentActivity,
            moodState = emotionController.moodState,
            anchorX = _uiState.value.anchorNormalizedX,
            anchorY = _uiState.value.anchorNormalizedY,
            activeScreenId = currentScreenId,
            cooldownsMs = livingWorldEngine.discoveryEngine.cooldown.exportMap(),
            personalityProfile = livingWorldEngine.personalityEngine.profile
        )
        behaviourContext.persistIfNeeded(force = true)
        worldPhysicsEngine.pause()
        recoverToSafeIdle()
    }

    fun onAppForegrounded() {
        lastInteractionMs = System.currentTimeMillis()
        _uiState.update { it.copy(isForegrounded = true) }
        if (_uiState.value.isCompanionEnabled && _uiState.value.displayMode != CharacterDisplayMode.DISABLED) {
            worldPhysicsEngine.resume()
        } else {
            worldPhysicsEngine.pause()
        }
    }

    fun recoverToSafeIdle() {
        isDragging = false
        isHolding = false
        autonomousSitActive = false
        bodyYawDeg = 0f
        angularYawVelDeg = 0f
        lastPhysicsOutcome = null
        worldPhysicsEngine.reset()
        physicsController.resetToRest()
        stateMachine.transitionTo(CharacterState.IDLE, force = true)
        expressionController.setExpression(FacialExpression.NEUTRAL, immediate = true)
        _poseState.value = CharacterRigPose(
            faceShape = _uiState.value.faceShape,
            facialRig = expressionController.facialPipeline.currentState
        )
        _uiState.update {
            it.copy(
                currentState = CharacterState.IDLE,
                currentExpression = FacialExpression.NEUTRAL,
                statusCaption = null
            )
        }
    }
}
