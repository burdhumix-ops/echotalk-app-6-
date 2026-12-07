package co.znxdnd.echotalk.companion.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import co.znxdnd.echotalk.companion.animation.CharacterAnimState
import co.znxdnd.echotalk.companion.animation.CharacterAnimationManager
import co.znxdnd.echotalk.companion.engine.CharacterController
import co.znxdnd.echotalk.companion.engine.CharacterState
import co.znxdnd.echotalk.companion.interaction.InteractionPriorityManager
import co.znxdnd.echotalk.companion.physics.CharacterCollider
import co.znxdnd.echotalk.companion.physics.ClimbingState
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.utils.AppRuntimeMode

/**
 * Interactive local-first Compose Canvas integrating [CharacterController], fixed-timestep
 * [PhysicsEngine], explicit [CharacterCollider] bounds/contact tracking against [SurfaceRegistry],
 * [ClimbingController], and optional [PhysicsDebugRenderer].
 */
@Composable
fun CharacterCanvas(
    animationManager: CharacterAnimationManager,
    modifier: Modifier = Modifier,
    controller: CharacterController = remember { CharacterController() },
    registry: SurfaceRegistry = SurfaceRegistry.instance,
    debugRenderer: PhysicsDebugRenderer? = null,
    isPaused: Boolean = false,
    onColliderContact: ((Rect, ContactResult) -> Unit)? = null
) {
    var viewportInitialized by remember { mutableStateOf(false) }
    var latestColliderBounds by remember { mutableStateOf(Rect.Zero) }
    var latestColliderContact by remember { mutableStateOf<ContactResult?>(null) }

    val isAutomatedTestRuntime = AppRuntimeMode.isAutomatedTestRuntime()
    LaunchedEffect(animationManager, controller, registry, isPaused, isAutomatedTestRuntime) {
        if (isPaused || isAutomatedTestRuntime) {
            controller.pause()
            return@LaunchedEffect
        }
        controller.resume()
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    val outcome = controller.stepFrame(dt, registry)
                    val bodyBounds = controller.collisionBody.bodyRect(outcome.x, outcome.y)
                    val colliderContact = CharacterCollider.evaluateCollisions(
                        characterX = outcome.x,
                        characterY = outcome.y,
                        body = controller.collisionBody,
                        registry = registry,
                        velocityY = outcome.velocity.vy
                    )
                    latestColliderBounds = bodyBounds
                    latestColliderContact = colliderContact
                    onColliderContact?.invoke(bodyBounds, colliderContact)
                    animationManager.updatePosition(outcome.x, outcome.y)

                    when (controller.climbingState) {
                        ClimbingState.CLIMBING_VERTICAL, ClimbingState.CLIMBING_SIDEWAYS ->
                            animationManager.transitionTo(CharacterAnimState.CLIMB)
                        ClimbingState.HANGING, ClimbingState.PULLING_UP ->
                            animationManager.transitionTo(CharacterAnimState.HANG)
                        else -> {
                            if (!outcome.isGrounded) {
                                animationManager.transitionTo(CharacterAnimState.AIRBORNE)
                            } else if (controller.currentState == CharacterState.WALKING ||
                                controller.currentState == CharacterState.RUNNING
                            ) {
                                animationManager.transitionTo(CharacterAnimState.WALK)
                            } else if (animationManager.rigState.value.state == CharacterAnimState.AIRBORNE ||
                                animationManager.rigState.value.state == CharacterAnimState.CLIMB ||
                                animationManager.rigState.value.state == CharacterAnimState.HANG
                            ) {
                                animationManager.transitionTo(CharacterAnimState.IDLE)
                            }
                        }
                    }
                    animationManager.update(dt)
                }
                lastNanos = frameNanos
            }
        }
    }

    val rigState = animationManager.rigState.value

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { intSize ->
                val w = intSize.width.toFloat()
                val h = intSize.height.toFloat()
                if (!viewportInitialized && w > 0f && h > 0f) {
                    viewportInitialized = true
                    controller.setPosition(w * 0.5f, h * 0.5f)
                    animationManager.updatePosition(w * 0.5f, h * 0.5f)
                }
                if (w > 0f && h > 0f) {
                    controller.onViewportResized(w, h, registry)
                }
            }
            .pointerInput(animationManager, controller) {
                detectTapGestures(
                    onTap = { tapOffset ->
                        InteractionPriorityManager.instance.notifyUserUiActivity(tapOffset)
                        if (!controller.jump()) {
                            animationManager.triggerWave()
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        InteractionPriorityManager.instance.notifyUserUiActivity(tapOffset)
                        if (controller.climbingController.isActivelyHolding()) {
                            controller.pullUpFromGrip()
                        } else {
                            controller.grabNearestSurface(registry)
                        }
                    }
                )
            }
            .pointerInput(controller, registry) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        InteractionPriorityManager.instance.notifyUserUiActivity(startOffset)
                    },
                    onDragEnd = { controller.clearMovementInput() },
                    onDragCancel = { controller.clearMovementInput() }
                ) { change, dragAmount ->
                    change.consume()
                    val mx = (dragAmount.x / 18f).coerceIn(-1f, 1f)
                    val my = (dragAmount.y / 18f).coerceIn(-1f, 1f)
                    controller.setMovementInput(mx, my)
                    if (kotlin.math.abs(my) > 0.35f && !controller.climbingController.isActivelyHolding()) {
                        controller.grabNearestSurface(registry)
                    }
                }
            }
            .testTag("character_canvas")
    ) {
        controller.draw(
            drawScope = this,
            blinkAmount = rigState.blinkProgress,
            scaleUnit = (size.minDimension / 176f).coerceIn(0.8f, 2.6f)
        )

        debugRenderer?.render(
            drawScope = this,
            characterX = controller.worldX,
            characterY = controller.worldY,
            registry = registry,
            collisionBody = controller.collisionBody,
            contactResult = latestColliderContact ?: controller.lastContactResult,
            climbingController = controller.climbingController
        )
    }
}

