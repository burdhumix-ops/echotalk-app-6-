package co.znxdnd.echotalk.companion.model

/**
 * Priority tiers governing animation layer arbitration and interruption safety.
 * Higher priority states can preempt lower priority ones cleanly without freezing poses.
 */
enum class AnimationPriority(val level: Int) {
    AMBIENT_IDLE(0),
    LOW_LOCOMOTION(1),
    SOCIAL_REACTION(2),
    HIGH_ACTION(3),
    OVERRIDE_RECOVERY(4)
}

/**
 * Finite state machine states for the EchoTalks living companion.
 */
enum class CharacterState(
    val displayName: String,
    val priority: AnimationPriority,
    val defaultDurationSec: Float?, // null = looping until transitioned
    val allowsBlinking: Boolean = true,
    val allowsExpressionBlend: Boolean = true,
    val allowsSecondaryPhysics: Boolean = true
) {
    IDLE("Idle", AnimationPriority.AMBIENT_IDLE, null),
    OBSERVING("Observing", AnimationPriority.AMBIENT_IDLE, 2.0f),
    APPROACHING("Approaching", AnimationPriority.LOW_LOCOMOTION, 2.2f),
    TURNING("Turning", AnimationPriority.LOW_LOCOMOTION, 0.35f),
    REACHING("Reaching", AnimationPriority.HIGH_ACTION, 0.8f),
    HOLDING("Holding", AnimationPriority.HIGH_ACTION, null),
    PULLING("Pulling", AnimationPriority.HIGH_ACTION, null),
    SWINGING("Swinging", AnimationPriority.HIGH_ACTION, null),
    PULLING_UP("Pulling Up", AnimationPriority.HIGH_ACTION, 0.9f),
    RECOVERING_BALANCE("Recovering Balance", AnimationPriority.HIGH_ACTION, 0.7f),
    LYING_DOWN("Lying Down", AnimationPriority.LOW_LOCOMOTION, null, allowsBlinking = true),
    RETREATING("Retreating", AnimationPriority.LOW_LOCOMOTION, 1.4f),
    SLEEPING("Sleeping", AnimationPriority.SOCIAL_REACTION, null, allowsBlinking = false),
    WAKING_UP("Waking Up", AnimationPriority.HIGH_ACTION, 1.15f),
    LOOKING_AROUND("Looking Around", AnimationPriority.LOW_LOCOMOTION, 2.2f),
    WALKING("Walking", AnimationPriority.LOW_LOCOMOTION, 2.4f),
    RUNNING("Running", AnimationPriority.LOW_LOCOMOTION, 1.9f),
    HOPPING("Hopping", AnimationPriority.LOW_LOCOMOTION, 1.55f),
    SLIDING("Sliding", AnimationPriority.LOW_LOCOMOTION, 1.35f),
    TIPTOEING("Tiptoeing", AnimationPriority.LOW_LOCOMOTION, 2.0f),
    STRETCHING("Stretching", AnimationPriority.LOW_LOCOMOTION, 1.85f),
    JUMPING("Jumping", AnimationPriority.HIGH_ACTION, 1.05f),
    LANDING("Landing", AnimationPriority.HIGH_ACTION, 0.35f),
    SITTING("Sitting", AnimationPriority.LOW_LOCOMOTION, null),
    STANDING_UP("Standing", AnimationPriority.HIGH_ACTION, 0.55f),
    DANCING("Dancing", AnimationPriority.SOCIAL_REACTION, 3.2f),
    TWIRLING("Twirling", AnimationPriority.SOCIAL_REACTION, 1.45f),
    WAVING("Waving", AnimationPriority.SOCIAL_REACTION, 2.0f),
    PLAYING("Playing", AnimationPriority.SOCIAL_REACTION, 2.6f),
    PEEKING("Peeking", AnimationPriority.SOCIAL_REACTION, 1.9f),
    REACTING("Reacting", AnimationPriority.SOCIAL_REACTION, 1.2f),
    LAUGHING("Laughing", AnimationPriority.SOCIAL_REACTION, 2.0f),
    SURPRISED("Surprised", AnimationPriority.HIGH_ACTION, 1.25f),
    CONFUSED("Confused", AnimationPriority.SOCIAL_REACTION, 2.1f),
    ANNOYED("Annoyed", AnimationPriority.SOCIAL_REACTION, 1.8f),
    EXCITED("Excited", AnimationPriority.SOCIAL_REACTION, 2.2f),
    SHY("Shy", AnimationPriority.SOCIAL_REACTION, 2.2f),
    RESTING("Resting", AnimationPriority.LOW_LOCOMOTION, null),
    BALANCING("Balancing", AnimationPriority.HIGH_ACTION, 1.8f),
    INTERACTING("Interacting", AnimationPriority.HIGH_ACTION, null),
    CLIMBING("Climbing", AnimationPriority.HIGH_ACTION, null),
    HANGING("Hanging", AnimationPriority.HIGH_ACTION, null),
    GLIDING("Gliding", AnimationPriority.HIGH_ACTION, null),
    BACKFLIP("Backflip", AnimationPriority.HIGH_ACTION, 0.95f),
    HANDSTAND("Handstand", AnimationPriority.SOCIAL_REACTION, 2.6f),
    BREAKDANCE("Breakdance", AnimationPriority.SOCIAL_REACTION, 2.8f),
    FALLING("Stumbling", AnimationPriority.OVERRIDE_RECOVERY, 0.95f),
    RECOVERING("Recovering", AnimationPriority.OVERRIDE_RECOVERY, 0.75f);

    val defaultNextState: CharacterState
        get() = when (this) {
            SLEEPING -> SLEEPING
            LYING_DOWN -> LYING_DOWN
            JUMPING, HOPPING, BACKFLIP, HANDSTAND -> LANDING
            SITTING -> SITTING
            RESTING -> RESTING
            CLIMBING -> CLIMBING
            HANGING, HOLDING, PULLING -> this
            SWINGING -> HANGING
            PULLING_UP -> LANDING
            GLIDING -> LANDING
            FALLING -> RECOVERING
            else -> IDLE
        }
}

/**
 * Look direction presets used by LOOKING_AROUND and UI-awareness gaze shifts.
 */
enum class LookTarget(val eyeOffsetX: Float, val eyeOffsetY: Float, val headTurnDeg: Float, val headNodDeg: Float) {
    CENTER(0f, 0f, 0f, 0f),
    LEFT(-1f, 0f, -12f, 1f),
    RIGHT(1f, 0f, 12f, 1f),
    UP(0f, -1f, 0f, -9f),
    DOWN(0f, 0.85f, 0f, 9f),
    BEHIND(-1.1f, -0.1f, -18f, -3f),
    USER(0f, -0.15f, 0f, -2f),
    NOTIFICATION_AREA(0.85f, -0.85f, 10f, -7f)
}

/**
 * Target facial parameters used for smooth multi-channel expression interpolation.
 */
data class ExpressionProfile(
    val leftEyeOpenness: Float = 1.0f,
    val rightEyeOpenness: Float = 1.0f,
    val eyeSquint: Float = 0.0f,
    val pupilScale: Float = 1.0f,
    val leftBrowLift: Float = 0.0f,      // + up, - down (-1..1)
    val rightBrowLift: Float = 0.0f,
    val leftBrowTilt: Float = 0.0f,      // + outer raised / happy, - furrowed (-1..1)
    val rightBrowTilt: Float = 0.0f,
    val mouthCurve: Float = 0.25f,       // + smile, - frown (-1..1)
    val mouthOpen: Float = 0.0f,         // 0..1
    val mouthWidth: Float = 1.0f,        // 0.6..1.35
    val mouthSkew: Float = 0.0f,         // -1..1 for smirk / confused wave
    val cheekBlush: Float = 0.22f,       // 0..1
    val sparkleEyes: Boolean = false
)

/**
 * All 16 expressive emotions supported by the FacialExpressionController.
 */
enum class FacialExpression(val label: String, val profile: ExpressionProfile) {
    NEUTRAL(
        "Neutral",
        ExpressionProfile(mouthCurve = 0.24f, cheekBlush = 0.24f, pupilScale = 1.02f)
    ),
    HAPPY(
        "Happy",
        ExpressionProfile(
            leftEyeOpenness = 0.20f, rightEyeOpenness = 0.20f, eyeSquint = 0.72f,
            leftBrowLift = 0.34f, rightBrowLift = 0.34f, leftBrowTilt = 0.26f, rightBrowTilt = 0.26f,
            mouthCurve = 0.94f, mouthOpen = 0.56f, mouthWidth = 1.18f, cheekBlush = 0.54f,
            sparkleEyes = true
        )
    ),
    EXCITED(
        "Excited",
        ExpressionProfile(
            leftEyeOpenness = 1.15f, rightEyeOpenness = 1.15f, pupilScale = 1.16f,
            leftBrowLift = 0.68f, rightBrowLift = 0.68f, leftBrowTilt = 0.35f, rightBrowTilt = 0.35f,
            mouthCurve = 0.96f, mouthOpen = 0.68f, mouthWidth = 1.20f, cheekBlush = 0.62f,
            sparkleEyes = true
        )
    ),
    SLEEPY(
        "Sleepy",
        ExpressionProfile(
            leftEyeOpenness = 0.34f, rightEyeOpenness = 0.34f, eyeSquint = 0.30f, pupilScale = 0.90f,
            leftBrowLift = -0.25f, rightBrowLift = -0.25f, leftBrowTilt = 0.15f, rightBrowTilt = 0.15f,
            mouthCurve = 0.05f, mouthOpen = 0.18f, mouthWidth = 0.72f, cheekBlush = 0.32f
        )
    ),
    CURIOUS(
        "Curious",
        ExpressionProfile(
            leftEyeOpenness = 1.10f, rightEyeOpenness = 0.98f, pupilScale = 1.10f,
            leftBrowLift = 0.58f, rightBrowLift = 0.22f, leftBrowTilt = 0.28f, rightBrowTilt = 0.06f,
            mouthCurve = 0.42f, mouthOpen = 0.06f, mouthWidth = 0.88f, mouthSkew = 0.32f,
            cheekBlush = 0.34f, sparkleEyes = true
        )
    ),
    CONFUSED(
        "Confused",
        ExpressionProfile(
            leftEyeOpenness = 0.98f, rightEyeOpenness = 0.80f,
            leftBrowLift = 0.50f, rightBrowLift = -0.35f, leftBrowTilt = 0.32f, rightBrowTilt = -0.48f,
            mouthCurve = -0.28f, mouthOpen = 0.04f, mouthWidth = 0.80f, mouthSkew = -0.58f,
            cheekBlush = 0.24f
        )
    ),
    SURPRISED(
        "Surprised",
        ExpressionProfile(
            leftEyeOpenness = 1.24f, rightEyeOpenness = 1.24f, pupilScale = 0.86f,
            leftBrowLift = 0.88f, rightBrowLift = 0.88f, leftBrowTilt = 0.28f, rightBrowTilt = 0.28f,
            mouthCurve = 0.0f, mouthOpen = 0.84f, mouthWidth = 0.64f, cheekBlush = 0.38f
        )
    ),
    ANNOYED(
        "Annoyed",
        ExpressionProfile(
            leftEyeOpenness = 0.60f, rightEyeOpenness = 0.60f, eyeSquint = 0.42f,
            leftBrowLift = -0.45f, rightBrowLift = -0.45f, leftBrowTilt = -0.68f, rightBrowTilt = -0.68f,
            mouthCurve = -0.45f, mouthOpen = 0.0f, mouthWidth = 0.90f, mouthSkew = 0.25f,
            cheekBlush = 0.28f
        )
    ),
    PLAYFULLY_ANGRY(
        "Playfully Grumpy",
        ExpressionProfile(
            leftEyeOpenness = 0.70f, rightEyeOpenness = 0.70f, eyeSquint = 0.28f,
            leftBrowLift = -0.58f, rightBrowLift = -0.58f, leftBrowTilt = -0.88f, rightBrowTilt = -0.88f,
            mouthCurve = -0.64f, mouthOpen = 0.08f, mouthWidth = 0.82f, cheekBlush = 0.64f
        )
    ),
    EMBARRASSED(
        "Embarrassed",
        ExpressionProfile(
            leftEyeOpenness = 0.82f, rightEyeOpenness = 0.82f, eyeSquint = 0.22f, pupilScale = 1.05f,
            leftBrowLift = 0.22f, rightBrowLift = 0.22f, leftBrowTilt = 0.55f, rightBrowTilt = 0.55f,
            mouthCurve = 0.12f, mouthOpen = 0.05f, mouthWidth = 0.78f, mouthSkew = 0.40f, cheekBlush = 0.92f
        )
    ),
    SHY(
        "Shy",
        ExpressionProfile(
            leftEyeOpenness = 0.78f, rightEyeOpenness = 0.78f, eyeSquint = 0.18f,
            leftBrowLift = 0.20f, rightBrowLift = 0.20f, leftBrowTilt = 0.50f, rightBrowTilt = 0.50f,
            mouthCurve = 0.45f, mouthOpen = 0.02f, mouthWidth = 0.84f, cheekBlush = 0.85f
        )
    ),
    SAD(
        "Sad",
        ExpressionProfile(
            leftEyeOpenness = 0.74f, rightEyeOpenness = 0.74f,
            leftBrowLift = -0.14f, rightBrowLift = -0.14f, leftBrowTilt = 0.74f, rightBrowTilt = 0.74f,
            mouthCurve = -0.68f, mouthOpen = 0.02f, mouthWidth = 0.76f, cheekBlush = 0.18f
        )
    ),
    PROUD(
        "Proud",
        ExpressionProfile(
            leftEyeOpenness = 0.86f, rightEyeOpenness = 0.86f, eyeSquint = 0.34f,
            leftBrowLift = 0.36f, rightBrowLift = 0.36f, leftBrowTilt = 0.16f, rightBrowTilt = 0.16f,
            mouthCurve = 0.80f, mouthOpen = 0.10f, mouthWidth = 1.08f, cheekBlush = 0.42f,
            sparkleEyes = true
        )
    ),
    SMUG(
        "Smug",
        ExpressionProfile(
            leftEyeOpenness = 0.34f, rightEyeOpenness = 0.86f, eyeSquint = 0.36f,
            leftBrowLift = 0.42f, rightBrowLift = -0.16f, leftBrowTilt = 0.24f, rightBrowTilt = -0.28f,
            mouthCurve = 0.68f, mouthOpen = 0.04f, mouthWidth = 1.02f, mouthSkew = 0.72f, cheekBlush = 0.38f,
            sparkleEyes = true
        )
    ),
    LAUGHING(
        "Laughing",
        ExpressionProfile(
            leftEyeOpenness = 0.18f, rightEyeOpenness = 0.18f, eyeSquint = 0.84f,
            leftBrowLift = 0.48f, rightBrowLift = 0.48f, leftBrowTilt = 0.32f, rightBrowTilt = 0.32f,
            mouthCurve = 1.0f, mouthOpen = 0.78f, mouthWidth = 1.24f, cheekBlush = 0.65f
        )
    ),
    FOCUSED(
        "Focused",
        ExpressionProfile(
            leftEyeOpenness = 0.92f, rightEyeOpenness = 0.92f, eyeSquint = 0.18f, pupilScale = 0.98f,
            leftBrowLift = -0.22f, rightBrowLift = -0.22f, leftBrowTilt = -0.32f, rightBrowTilt = -0.32f,
            mouthCurve = 0.04f, mouthOpen = 0.0f, mouthWidth = 0.84f, cheekBlush = 0.18f
        )
    )
}

/**
 * Display modes for adaptive integration across EchoTalks screens.
 */
enum class CharacterDisplayMode(val label: String) {
    STANDARD("Companion"),
    COMPANION_MINI("Mini Buddy"),
    MINIMIZED("Tucked"),
    DISABLED("Hidden")
}

/**
 * Externalized tuning parameters for motion timing, blinks, physics, and interaction cooldowns.
 */
data class CompanionConfig(
    val breathingCycleSec: Float = 3.4f,
    val blinkMinIntervalSec: Float = 2.4f,
    val blinkMaxIntervalSec: Float = 5.6f,
    val doubleBlinkProbability: Float = 0.18f,
    val autoSleepDelayMs: Long = 32_000L,
    val interactionCooldownMs: Long = 280L,
    val eventReactionCooldownMs: Long = 2_400L,
    val hairSpringOmega: Float = 15.5f,
    val hairSpringDamping: Float = 0.52f,
    val clothingSpringOmega: Float = 13.0f,
    val clothingSpringDamping: Float = 0.58f,
    val squashSpringOmega: Float = 18.0f,
    val squashSpringDamping: Float = 0.55f
)

/**
 * Sound cues synchronized with specific animation frames.
 */
enum class CompanionSoundEvent {
    TAP_BOUNCE,
    WAVE_CHIME,
    LANDING,
    FOOTSTEP,
    SURPRISE_POP,
    GIGGLE_CHIME,
    SLEEPY_SIGH,
    FLING_WHOOSH,
    TRAMPOLINE_BOING,
    VICTORY_FANFARE,
    HEART_CHIME
}

/**
 * Meaningful EchoTalks application events dispatched to the companion.
 */
sealed class CompanionAppEvent {
    data object AppOpened : CompanionAppEvent()
    data class ScreenChanged(val tabId: String) : CompanionAppEvent()
    data class MessageSent(val isRoom: Boolean) : CompanionAppEvent()
    data class MessageFailed(val reason: String?) : CompanionAppEvent()
    data class NotificationReceived(val title: String) : CompanionAppEvent()
    data class RoomJoined(val roomName: String) : CompanionAppEvent()
    data object CallConnected : CompanionAppEvent()
    data class OperationLoading(val isLoading: Boolean) : CompanionAppEvent()
    data class OperationError(val summary: String?) : CompanionAppEvent()
    data object GameWon : CompanionAppEvent()
}
