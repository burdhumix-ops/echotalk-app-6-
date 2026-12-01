package co.znxdnd.echotalk.companion.awareness

import androidx.compose.ui.geometry.Offset
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

enum class TouchInteractionType {
    TAP,
    PRESS,
    DRAG_START,
    DRAG_MOVE,
    RELEASE,
    SCROLL
}

data class TouchPosition(
    val x: Float,
    val y: Float
) {
    fun toOffset(): Offset = Offset(x, y)
}

data class TouchEventData(
    val type: TouchInteractionType,
    val position: TouchPosition,
    val timestampMs: Long = System.currentTimeMillis(),
    val deltaX: Float = 0f,
    val deltaY: Float = 0f,
    val nearCharacter: Boolean = false,
    val targetElementId: String? = null
)

data class TouchResponseProfile(
    val lookAtTapRadiusPx: Float = 420f,
    val personalSpaceRadiusPx: Float = 72f,
    val dodgeStepSpeedWeight: Float = 0.85f,
    val repeatedTapWindowMs: Long = 3_600L,
    val repeatedTapThreshold: Int = 3
)

data class TouchReactionOutput(
    val attentionTarget: AttentionTarget? = null,
    val dodgeMoveX: Float = 0f,
    val suggestedEmotion: EmotionCategory? = null,
    val emotionReason: String? = null,
    val isFollowingActiveTouch: Boolean = false,
    val repeatedNearbyCount: Int = 0
)

/**
 * Observes existing Jetpack Compose pointer events cleanly without blocking or intercepting
 * user gestures. Always yields strict priority to user input while driving natural eye/head
 * tracking, curiosity on repeated taps, and stepping aside when touches crowd occupied space.
 */
class TouchAwarenessController(
    val profile: TouchResponseProfile = TouchResponseProfile(),
    private val priorityManager: InteractionPriorityManager = InteractionPriorityManager.instance
) {
    private val recentEvents = ArrayDeque<TouchEventData>(16)

    var lastTouchEvent: TouchEventData? = null
        private set
    var isTouchCurrentlyActive: Boolean = false
        private set
    var activeFollowPosition: TouchPosition? = null
        private set
    var lastReaction: TouchReactionOutput = TouchReactionOutput()
        private set

    fun onPointerEvent(
        event: TouchEventData,
        characterX: Float,
        characterY: Float
    ): TouchReactionOutput {
        val dist = hypot(event.position.x - characterX, event.position.y - characterY)
        val isNear = dist <= profile.personalSpaceRadiusPx * 1.6f
        val recorded = event.copy(nearCharacter = isNear)

        lastTouchEvent = recorded
        if (recentEvents.size >= 16) recentEvents.removeFirst()
        recentEvents.addLast(recorded)

        when (recorded.type) {
            TouchInteractionType.PRESS, TouchInteractionType.TAP -> {
                isTouchCurrentlyActive = true
                activeFollowPosition = recorded.position
                priorityManager.notifyUserUiActivity(recorded.position.toOffset(), recorded.timestampMs)
                recorded.targetElementId?.let { priorityManager.notifyUserTouchedElement(it, recorded.timestampMs) }
            }
            TouchInteractionType.DRAG_START, TouchInteractionType.DRAG_MOVE, TouchInteractionType.SCROLL -> {
                isTouchCurrentlyActive = true
                activeFollowPosition = recorded.position
                priorityManager.notifyUserUiActivity(recorded.position.toOffset(), recorded.timestampMs)
                recorded.targetElementId?.let { priorityManager.notifyUserTouchedElement(it, recorded.timestampMs) }
            }
            TouchInteractionType.RELEASE -> {
                isTouchCurrentlyActive = false
            }
        }

        val nearbyRecentCount = recentEvents.count {
            (it.type == TouchInteractionType.TAP || it.type == TouchInteractionType.PRESS) &&
                recorded.timestampMs - it.timestampMs <= profile.repeatedTapWindowMs &&
                hypot(it.position.x - characterX, it.position.y - characterY) <= profile.lookAtTapRadiusPx
        }

        val dodgeX = if (dist < profile.personalSpaceRadiusPx &&
            (recorded.type == TouchInteractionType.DRAG_MOVE || recorded.type == TouchInteractionType.PRESS || recorded.type == TouchInteractionType.TAP)
        ) {
            val away = sign(characterX - recorded.position.x).let { if (abs(it) < 0.01f) -1f else it }
            away * profile.dodgeStepSpeedWeight
        } else {
            0f
        }

        val withinLook = dist <= profile.lookAtTapRadiusPx
        val target = if (withinLook) {
            AttentionTarget(
                id = recorded.targetElementId ?: "touch_${recorded.timestampMs}",
                worldPoint = recorded.position.toOffset(),
                priority = AttentionPriority.USER_INTERACTION,
                reason = if (nearbyRecentCount >= profile.repeatedTapThreshold) "repeated_user_tap" else "user_tap_near",
                holdDurationSec = if (isTouchCurrentlyActive) 1.4f else 2.0f
            )
        } else {
            null
        }

        val emotion = when {
            nearbyRecentCount >= profile.repeatedTapThreshold -> EmotionCategory.CURIOSITY
            recorded.targetElementId != null -> EmotionCategory.INTEREST
            dodgeX != 0f -> EmotionCategory.SURPRISE
            withinLook -> EmotionCategory.INTEREST
            else -> null
        }

        val reaction = TouchReactionOutput(
            attentionTarget = target,
            dodgeMoveX = dodgeX,
            suggestedEmotion = emotion,
            emotionReason = target?.reason,
            isFollowingActiveTouch = isTouchCurrentlyActive && withinLook,
            repeatedNearbyCount = nearbyRecentCount
        )
        lastReaction = reaction
        return reaction
    }

    fun step(dtSec: Float, characterX: Float, characterY: Float): TouchReactionOutput {
        val active = activeFollowPosition ?: return TouchReactionOutput()
        val now = System.currentTimeMillis()
        val last = lastTouchEvent
        if (!isTouchCurrentlyActive && (last == null || now - last.timestampMs > 1_600L)) {
            activeFollowPosition = null
            lastReaction = TouchReactionOutput()
            return lastReaction
        }
        val dist = hypot(active.x - characterX, active.y - characterY)
        val within = dist <= profile.lookAtTapRadiusPx
        return lastReaction.copy(
            attentionTarget = if (within) {
                AttentionTarget(
                    id = last?.targetElementId ?: "active_touch",
                    worldPoint = active.toOffset(),
                    priority = AttentionPriority.USER_INTERACTION,
                    reason = "following_touch",
                    holdDurationSec = 0.6f
                )
            } else null,
            dodgeMoveX = if (isTouchCurrentlyActive && dist < profile.personalSpaceRadiusPx) {
                val away = sign(characterX - active.x).let { if (abs(it) < 0.01f) -1f else it }
                away * profile.dodgeStepSpeedWeight
            } else 0f,
            isFollowingActiveTouch = isTouchCurrentlyActive && within
        )
    }

    fun clear() {
        recentEvents.clear()
        lastTouchEvent = null
        isTouchCurrentlyActive = false
        activeFollowPosition = null
        lastReaction = TouchReactionOutput()
    }
}
