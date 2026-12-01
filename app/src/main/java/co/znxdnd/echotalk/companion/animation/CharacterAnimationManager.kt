package co.znxdnd.echotalk.companion.animation

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf

enum class CharacterAnimState {
    IDLE,
    WAVE,
    BLINK,
    AIRBORNE,
    WALK,
    CLIMB,
    HANG
}

data class CharacterRigState(
    val state: CharacterAnimState = CharacterAnimState.IDLE,
    val animProgress: Float = 0f,
    val blinkProgress: Float = 0f,
    val waveArmAngle: Float = 0f,
    val worldX: Float = 200f,
    val worldY: Float = 300f
)

class CharacterAnimationManager {
    private val _rigState = mutableStateOf(CharacterRigState())
    val rigState: State<CharacterRigState> = _rigState

    private var currentState: CharacterAnimState = CharacterAnimState.IDLE
    private var stateTimer: Float = 0f
    private var blinkTimer: Float = 0f
    private var lastX: Float = 200f
    private var lastY: Float = 300f

    fun transitionTo(newState: CharacterAnimState) {
        if (currentState != newState) {
            currentState = newState
            stateTimer = 0f
            _rigState.value = _rigState.value.copy(state = newState, animProgress = 0f)
        }
    }

    fun updatePosition(x: Float, y: Float) {
        lastX = x
        lastY = y
        _rigState.value = _rigState.value.copy(worldX = x, worldY = y)
    }

    fun update(dtSec: Float) {
        stateTimer += dtSec
        blinkTimer += dtSec

        val isBlinking = blinkTimer > 3.2f &&
            currentState != CharacterAnimState.AIRBORNE &&
            currentState != CharacterAnimState.CLIMB
        if (isBlinking && currentState != CharacterAnimState.BLINK) {
            transitionTo(CharacterAnimState.BLINK)
            blinkTimer = 0f
        }

        val progress = when (currentState) {
            CharacterAnimState.IDLE -> (stateTimer * 2f) % 6.28318f
            CharacterAnimState.WAVE -> {
                val p = (stateTimer * 4f).coerceAtMost(1f)
                if (stateTimer > 1.2f) {
                    transitionTo(CharacterAnimState.IDLE)
                }
                p
            }
            CharacterAnimState.BLINK -> {
                val p = (stateTimer * 8f).coerceAtMost(1f)
                if (stateTimer > 0.3f) {
                    transitionTo(CharacterAnimState.IDLE)
                }
                p
            }
            CharacterAnimState.AIRBORNE,
            CharacterAnimState.WALK,
            CharacterAnimState.CLIMB,
            CharacterAnimState.HANG -> stateTimer
        }

        val waveAngle = if (currentState == CharacterAnimState.WAVE) {
            kotlin.math.sin(stateTimer * 20f) * 38f
        } else {
            0f
        }

        val blinkVal = if (currentState == CharacterAnimState.BLINK) {
            kotlin.math.sin(stateTimer * 10.47f).coerceAtLeast(0f)
        } else {
            0f
        }

        _rigState.value = CharacterRigState(
            state = currentState,
            animProgress = progress,
            blinkProgress = blinkVal,
            waveArmAngle = waveAngle,
            worldX = lastX,
            worldY = lastY
        )
    }

    fun triggerWave() {
        transitionTo(CharacterAnimState.WAVE)
    }
}
