package co.znxdnd.echotalk.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.companion.behaviour.PersonalityTrait
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.engine.CharacterRenderer
import co.znxdnd.echotalk.companion.engine.EmotionCategory
import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.JawStyle
import co.znxdnd.echotalk.companion.model.CharacterDisplayMode
import co.znxdnd.echotalk.companion.model.CharacterState
import co.znxdnd.echotalk.companion.model.FacialExpression
import co.znxdnd.echotalk.companion.model.LookTarget
import co.znxdnd.echotalk.companion.interaction.AnchorRole
import co.znxdnd.echotalk.companion.interaction.InteractionAnchor
import co.znxdnd.echotalk.companion.interaction.InteractiveResponseType
import co.znxdnd.echotalk.companion.interaction.registerInteractiveElement
import co.znxdnd.echotalk.companion.physics.ObjectRegistry
import co.znxdnd.echotalk.companion.physics.PhysicalObjectType
import co.znxdnd.echotalk.companion.physics.SurfaceMaterial
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.SurfaceShape
import co.znxdnd.echotalk.companion.physics.registerPhysicsSurface
import co.znxdnd.echotalk.companion.renderer.LivingCharacterCanvas
import co.znxdnd.echotalk.companion.renderer.PhysicsDebugRenderer
import co.znxdnd.echotalk.companion.rig.HandPoseType
import co.znxdnd.echotalk.ui.layout.AdaptiveNavigationMode
import co.znxdnd.echotalk.ui.layout.HingeOrientation
import co.znxdnd.echotalk.ui.layout.rememberAdaptiveLayoutState
import co.znxdnd.echotalk.ui.theme.AuroraGlassTint
import co.znxdnd.echotalk.ui.theme.ThemeManager
import co.znxdnd.echotalk.ui.theme.auroraGlassBorder
import co.znxdnd.echotalk.ui.theme.echoAdaptiveSurfaceColor
import co.znxdnd.echotalk.utils.EchoHapticManager
import kotlin.math.roundToInt

/**
 * Non-blocking, draggable floating companion overlay mounted in the root scaffold.
 * Strictly clamps position inside safe visual areas so TopBar, BottomNavBar, and
 * underlying scrollable content remain unobstructed and responsive.
 */
@Composable
fun FloatingLivingCompanionOverlay(
    controller: LivingCompanionController,
    isImmersiveScreen: Boolean,
    isPaused: Boolean,
    onOpenStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val uiState by controller.uiState.collectAsState()

    // Automatically hide when turned off, disabled, or hidden
    if (!uiState.isCompanionEnabled || uiState.displayMode == CharacterDisplayMode.DISABLED || !uiState.isVisible) {
        return
    }

    val effectiveMode = if (isImmersiveScreen && uiState.displayMode == CharacterDisplayMode.STANDARD) {
        CharacterDisplayMode.COMPANION_MINI
    } else {
        uiState.displayMode
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val adaptiveLayout = rememberAdaptiveLayoutState()

    var showQuickActions by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("living_companion_overlay_container")
    ) {
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()
        if (containerW <= 0f || containerH <= 0f) return@BoxWithConstraints

        val companionDp = when (effectiveMode) {
            CharacterDisplayMode.MINIMIZED -> 52.dp
            CharacterDisplayMode.COMPANION_MINI -> 88.dp
            CharacterDisplayMode.STANDARD -> 124.dp
            CharacterDisplayMode.DISABLED -> 0.dp
        }
        val companionPx = with(density) { companionDp.toPx() }
        controller.updateViewportMetrics(containerW, containerH, companionPx)

        val railClearanceDp = if (!isImmersiveScreen && adaptiveLayout.navigationMode != AdaptiveNavigationMode.BOTTOM_BAR) {
            adaptiveLayout.railWidth
        } else {
            0.dp
        }
        val bottomNavReserveDp = if (!isImmersiveScreen && adaptiveLayout.navigationMode == AdaptiveNavigationMode.BOTTOM_BAR) {
            64.dp
        } else {
            18.dp
        }
        val minTopPx = with(density) { (statusTop + if (isImmersiveScreen) 64.dp else 72.dp).toPx() }
        val maxBottomPx = containerH - with(density) { (navBottom + bottomNavReserveDp).toPx() } - companionPx * 0.87f
        val safeMaxBottomPx = maxBottomPx.coerceAtLeast(minTopPx + 1f)
        val minLeftPx = with(density) { (8.dp + railClearanceDp).toPx() }
        val maxRightPx = (containerW - companionPx - with(density) { 8.dp.toPx() }).coerceAtLeast(minLeftPx + 1f)

        val rawX = (uiState.anchorNormalizedX * containerW - companionPx * 0.5f)
            .coerceIn(minLeftPx, maxRightPx)
        val rawY = (uiState.anchorNormalizedY * containerH - companionPx * 0.5f)
            .coerceIn(minTopPx, safeMaxBottomPx)

        val hingeGapPx = if (adaptiveLayout.hinge.hasHinge && adaptiveLayout.hinge.hingePositionDp > 0.dp) {
            val hingeCenterPx = with(density) { adaptiveLayout.hinge.hingePositionDp.toPx() }
            val halfZonePx = with(density) { (adaptiveLayout.hinge.hingeThicknessDp * 0.5f + 12.dp).toPx() }
            hingeCenterPx to halfZonePx
        } else null

        val currentX = if (hingeGapPx != null && adaptiveLayout.hinge.orientation == HingeOrientation.VERTICAL) {
            val (center, halfZone) = hingeGapPx
            if (rawX + companionPx > center - halfZone && rawX < center + halfZone) {
                val pushLeft = (center - halfZone - companionPx)
                val pushRight = (center + halfZone)
                val preferLeft = uiState.anchorNormalizedX < 0.5f
                if (preferLeft && pushLeft >= minLeftPx) pushLeft.coerceIn(minLeftPx, maxRightPx)
                else if (pushRight <= maxRightPx) pushRight.coerceIn(minLeftPx, maxRightPx)
                else pushLeft.coerceIn(minLeftPx, maxRightPx)
            } else rawX
        } else rawX

        val currentY = if (hingeGapPx != null && adaptiveLayout.hinge.orientation == HingeOrientation.HORIZONTAL) {
            val (center, halfZone) = hingeGapPx
            if (rawY + companionPx > center - halfZone && rawY < center + halfZone) {
                val pushUp = (center - halfZone - companionPx)
                val pushDown = (center + halfZone)
                val preferUp = uiState.anchorNormalizedY < 0.5f
                if (preferUp && pushUp >= minTopPx) pushUp.coerceIn(minTopPx, safeMaxBottomPx)
                else if (pushDown <= safeMaxBottomPx) pushDown.coerceIn(minTopPx, safeMaxBottomPx)
                else pushUp.coerceIn(minTopPx, safeMaxBottomPx)
            } else rawY
        } else rawY

        val objectRenderer = remember { CharacterRenderer() }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("living_companion_objects_canvas")
        ) {
            // Read isolated snapshot pose state so the object canvas ticks smoothly with companion frames without recomposition
            controller.poseState.value
            objectRenderer.drawPhysicalObjects(this, ObjectRegistry.instance.getAllObjects())
        }

        if (BuildConfig.DEBUG && uiState.isPhysicsDebugEnabled) {
            val debugRenderer = remember { PhysicsDebugRenderer(isEnabled = true) }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("physics_debug_overlay")
            ) {
                debugRenderer.render(
                    drawScope = this,
                    characterX = currentX + companionPx * 0.5f,
                    characterY = currentY + companionPx * 0.87f,
                    registry = SurfaceRegistry.instance,
                    collisionBody = controller.collisionBody,
                    contactResult = controller.lastContactResult,
                    climbingController = controller.climbingController
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
        ) {
            // Optional compact quick actions pill triggered on long-press or quick toggle
            AnimatedVisibility(
                visible = showQuickActions,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                haptic.performPixelClick(view)
                                onOpenStudio()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("companion_quick_studio_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Open Companion Studio",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                haptic.performPixelClick(view)
                                val nextMode = if (uiState.displayMode == CharacterDisplayMode.MINIMIZED) {
                                    CharacterDisplayMode.STANDARD
                                } else {
                                    CharacterDisplayMode.MINIMIZED
                                }
                                controller.setDisplayMode(nextMode)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("companion_quick_minimize_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Minimize,
                                contentDescription = "Minimize or Expand Companion",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (BuildConfig.DEBUG) {
                            IconButton(
                                onClick = {
                                    showQuickActions = false
                                    controller.setPhysicsDebugEnabled(!uiState.isPhysicsDebugEnabled)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("companion_quick_debug_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BugReport,
                                    contentDescription = "Toggle Physics Debug Overlay",
                                    tint = if (uiState.isPhysicsDebugEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                controller.setCompanionEnabled(false)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("companion_quick_hide_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Hide Companion",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            if (effectiveMode == CharacterDisplayMode.MINIMIZED) {
                // Sleek 52.dp tucked companion badge (accessible touch target, single tap expands or wakes)
                Surface(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .clickable {
                            haptic.performPixelClick(view)
                            controller.setDisplayMode(CharacterDisplayMode.STANDARD)
                            controller.requestState(CharacterState.WAVING, FacialExpression.HAPPY)
                        }
                        .pointerInput(containerW, containerH) {
                            detectDragGestures(
                                onDragStart = { controller.onDragStart() },
                                onDragEnd = { controller.onDragEnd() },
                                onDragCancel = { controller.onDragEnd() }
                            ) { change, dragAmount ->
                                change.consume()
                                val liveState = controller.uiState.value
                                val curCenterX = liveState.anchorNormalizedX * containerW
                                val curCenterY = liveState.anchorNormalizedY * containerH
                                val nextNormX = ((curCenterX + dragAmount.x).coerceIn(minLeftPx + companionPx * 0.5f, maxRightPx + companionPx * 0.5f)) / containerW
                                val nextNormY = ((curCenterY + dragAmount.y).coerceIn(minTopPx + companionPx * 0.5f, safeMaxBottomPx + companionPx * 0.5f)) / containerH
                                controller.updateNormalizedAnchor(nextNormX, nextNormY, dragAmount.x, dragAmount.y)
                            }
                        }
                        .testTag("living_companion_minimized_badge"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    shadowElevation = 4.dp
                ) {
                    LivingCharacterCanvas(
                        controller = controller,
                        isPaused = isPaused,
                        showSpeechCues = false,
                        modifier = Modifier.padding(3.dp)
                    )
                }
            } else {
                // Full Floating Interactive Companion Stage
                Box(
                    modifier = Modifier
                        .size(companionDp)
                        .testTag("living_companion_stage")
                        .pointerInput(controller) {
                            detectTapGestures(
                                onTap = { offset ->
                                    showQuickActions = false
                                    haptic.performArcadeSelect(view)
                                    // Top ~56% targets the fluffy head/curls; lower ~44% targets torso/body
                                    if (offset.y < size.height * 0.56f) {
                                        controller.onTapHead()
                                    } else {
                                        controller.onTapBody()
                                    }
                                },
                                onDoubleTap = {
                                    showQuickActions = false
                                    haptic.performPixelClick(view)
                                    onOpenStudio()
                                },
                                onLongPress = {
                                    haptic.performPixelClick(view)
                                    controller.onLongPressStart()
                                    showQuickActions = !showQuickActions
                                }
                            )
                        }
                        .pointerInput(containerW, containerH) {
                            detectDragGestures(
                                onDragStart = {
                                    showQuickActions = false
                                    controller.onDragStart()
                                },
                                onDragEnd = { controller.onDragEnd() },
                                onDragCancel = { controller.onDragEnd() }
                            ) { change, dragAmount ->
                                change.consume()
                                val liveState = controller.uiState.value
                                val curCenterPxX = liveState.anchorNormalizedX * containerW
                                val curCenterPxY = liveState.anchorNormalizedY * containerH
                                val nextNormX = ((curCenterPxX + dragAmount.x).coerceIn(minLeftPx + companionPx * 0.5f, maxRightPx + companionPx * 0.5f)) / containerW
                                val nextNormY = ((curCenterPxY + dragAmount.y).coerceIn(minTopPx + companionPx * 0.5f, safeMaxBottomPx + companionPx * 0.5f)) / containerH
                                controller.updateNormalizedAnchor(nextNormX, nextNormY, dragAmount.x, dragAmount.y)
                            }
                        }
                ) {
                    LivingCharacterCanvas(
                        controller = controller,
                        isPaused = isPaused,
                        showSpeechCues = true
                    )
                }
            }
        }
    }
}

/**
 * Compact, inviting companion showcase card displayed on ProfileScreen so users can
 * always discover, interact with, configure, or re-enable their Living Companion.
 */
@Composable
fun ProfileCompanionCard(
    controller: LivingCompanionController,
    onOpenStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val uiState by controller.uiState.collectAsState()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .registerPhysicsSurface(
                surfaceId = "profile_companion_card_surface",
                material = SurfaceMaterial.INTERACTIVE_CARD,
                shape = SurfaceShape.RECTANGLE
            )
            .registerInteractiveElement(
                elementId = "profile_companion_card_surface",
                isInteractive = uiState.isCompanionEnabled,
                isGrabbable = uiState.isCompanionEnabled,
                isPullable = uiState.isCompanionEnabled,
                isSittable = uiState.isCompanionEnabled,
                anchors = listOf(
                    InteractionAnchor("companion_card_sit", AnchorRole.SIT_SPOT, 0.5f, 0f),
                    InteractionAnchor("companion_card_hang", AnchorRole.HANG_EDGE, 0.14f, 0f),
                    InteractionAnchor("companion_card_peek", AnchorRole.PEEK_CORNER, 0.9f, 0f)
                ),
                responseType = InteractiveResponseType.REST_PERCH,
                isSafeForAutonomousPlay = uiState.isCompanionEnabled
            )
            .clickable(onClick = onOpenStudio)
            .testTag("profile_companion_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(78.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(
                                    alpha = if (uiState.isCompanionEnabled) 0.18f else 0.06f
                                ),
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (uiState.isCompanionEnabled) {
                    LivingCharacterCanvas(
                        controller = controller,
                        isPaused = false,
                        showSpeechCues = true,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = "Echo Companion is turned off",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = if (uiState.isCompanionEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Echo Companion",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = if (uiState.isCompanionEnabled) {
                        "${uiState.currentState.displayName} • ${uiState.currentExpression.label} • ${uiState.displayMode.label}"
                    } else {
                        "Turned Off • Background motion paused"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (uiState.isCompanionEnabled) {
                        "Tap card for Studio, poses & expressions"
                    } else {
                        "Flip switch to wake your 3D companion"
                    },
                    fontSize = 10.sp,
                    color = if (uiState.isCompanionEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Switch(
                    checked = uiState.isCompanionEnabled,
                    onCheckedChange = { enabled ->
                        haptic.performPixelClick(view)
                        controller.setCompanionEnabled(enabled)
                    },
                    modifier = Modifier.testTag("profile_companion_power_switch")
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = "Studio",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full interactive Companion Studio modal allowing users to inspect the character close-up,
 * trigger every motion in the Movement Library, preview all 16 facial expressions,
 * toggle display mode / sound effects, and reset its floating screen position.
 */
@Composable
fun CompanionStudioDialog(
    controller: LivingCompanionController,
    isPaused: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val haptic = remember(context) { EchoHapticManager.getInstance(context) }
    val uiState by controller.uiState.collectAsState()

    val showcaseActions = remember {
        listOf(
            "Idle" to CharacterState.IDLE,
            "Walk" to CharacterState.WALKING,
            "Run" to CharacterState.RUNNING,
            "Jump" to CharacterState.JUMPING,
            "Backflip" to CharacterState.BACKFLIP,
            "Handstand" to CharacterState.HANDSTAND,
            "Breakdance" to CharacterState.BREAKDANCE,
            "Hop" to CharacterState.HOPPING,
            "Slide" to CharacterState.SLIDING,
            "Tiptoe" to CharacterState.TIPTOEING,
            "Stretch" to CharacterState.STRETCHING,
            "Peek" to CharacterState.PEEKING,
            "Twirl" to CharacterState.TWIRLING,
            "Balance" to CharacterState.BALANCING,
            "Glide" to CharacterState.GLIDING,
            "Sit" to CharacterState.SITTING,
            "Sleep" to CharacterState.SLEEPING,
            "Dance" to CharacterState.DANCING,
            "Wave" to CharacterState.WAVING,
            "Laugh" to CharacterState.LAUGHING,
            "Surprised" to CharacterState.SURPRISED,
            "Shy" to CharacterState.SHY,
            "Confused" to CharacterState.CONFUSED,
            "Rest" to CharacterState.RESTING,
            "Look" to CharacterState.LOOKING_AROUND,
            "Climb" to CharacterState.CLIMBING,
            "Hang" to CharacterState.HANGING,
            "Stumble" to CharacterState.FALLING
        )
    }

    val initialProfile = remember(controller) { controller.livingWorldEngine.personalityEngine.profile }
    var curiosityTrait by remember { mutableFloatStateOf(initialProfile.curiosity) }
    var playfulnessTrait by remember { mutableFloatStateOf(initialProfile.playfulness) }
    var activityTrait by remember { mutableFloatStateOf(initialProfile.activityLevel) }
    var socialTrait by remember { mutableFloatStateOf(initialProfile.socialResponsiveness) }

    val isAuroraPulse = ThemeManager.colors.isAuroraPulse

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .testTag("companion_studio_dialog"),
            shape = RoundedCornerShape(26.dp),
            color = echoAdaptiveSurfaceColor(AuroraGlassTint.DIALOG, MaterialTheme.colorScheme.surface),
            tonalElevation = if (isAuroraPulse) 0.dp else 8.dp,
            border = if (isAuroraPulse) auroraGlassBorder(1f, AuroraGlassTint.DIALOG)
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("companion_studio_scroll")
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Echo Companion Studio 3D",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (uiState.isCompanionEnabled) {
                                "State: ${uiState.currentState.displayName} • Mood: ${uiState.currentExpression.label}"
                            } else {
                                "Turned Off • Background motion paused"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Switch(
                            checked = uiState.isCompanionEnabled,
                            onCheckedChange = { enabled ->
                                haptic.performPixelClick(view)
                                controller.setCompanionEnabled(enabled)
                            },
                            modifier = Modifier.testTag("studio_companion_power_switch")
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close Companion Studio")
                        }
                    }
                }

                // True 360° Interactive 3D Turntable Showcase Stage
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(206.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                        1.dp,
                        if (uiState.isCompanionEnabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("studio_3d_turntable_stage")
                            .pointerInput(controller, uiState.isCompanionEnabled) {
                                if (!uiState.isCompanionEnabled) return@pointerInput
                                detectTapGestures(
                                    onTap = { offset ->
                                        haptic.performArcadeSelect(view)
                                        if (offset.y < size.height * 0.56f) {
                                            controller.onTapHead()
                                        } else {
                                            controller.onTapBody()
                                        }
                                    },
                                    onDoubleTap = {
                                        haptic.performPixelClick(view)
                                        controller.setCameraPreviewAngle(0f, -5f)
                                    }
                                )
                            }
                            .pointerInput(controller, uiState.isCompanionEnabled) {
                                if (!uiState.isCompanionEnabled) return@pointerInput
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    controller.orbitCameraBy(
                                        deltaYawDeg = dragAmount.x * 0.7f,
                                        deltaPitchDeg = -dragAmount.y * 0.45f
                                    )
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        LivingCharacterCanvas(
                            controller = controller,
                            isPaused = isPaused || !uiState.isCompanionEnabled,
                            showSpeechCues = uiState.isCompanionEnabled,
                            modifier = Modifier.size(188.dp)
                        )
                        if (uiState.isCompanionEnabled) {
                            val telemetry = controller.poseState.value.let { controller.getLiveTelemetry() }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .testTag("studio_telemetry_badge")
                            ) {
                                Text(
                                    text = "Yaw ${telemetry.cameraYawDeg.roundToInt()}° • ${telemetry.speedPx.roundToInt()} px/s • CoM ${telemetry.stabilityPct}%",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = "Drag 360° to orbit • Double-tap to reset camera • Tap to play",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 20.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Text(
                                        text = "Companion is Turned Off",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Flip the switch above to wake your 3D buddy & restore your last size.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 3D Camera Angle Presets
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val presets = listOf(
                        Triple("Front 0°", 0f, -5f),
                        Triple("3/4 L", 38f, -6f),
                        Triple("Side 90°", 90f, -4f),
                        Triple("Back 180°", 180f, -6f),
                        Triple("Top", 22f, -34f)
                    )
                    presets.forEach { (label, yaw, pitch) ->
                        FilterChip(
                            selected = false,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                controller.setCameraPreviewAngle(yaw, pitch)
                            },
                            label = { Text(label, fontSize = 11.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("studio_cam_${label.lowercase().replace(" ", "_").replace("/", "_")}")
                        )
                    }
                }

                // Interactive Toy & Prop Physics Bar
                Text(
                    text = "3D Toy Sandbox",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performPixelClick(view)
                            controller.spawnStudioToy(PhysicalObjectType.BOUNCING_BALL)
                        },
                        label = { Text("+ Ball", fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("studio_toy_ball")
                    )
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performPixelClick(view)
                            controller.spawnStudioToy(PhysicalObjectType.SOFT_CUSHION)
                        },
                        label = { Text("+ Cushion", fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("studio_toy_cushion")
                    )
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performPixelClick(view)
                            controller.spawnStudioToy(PhysicalObjectType.DESK_BLOCK)
                        },
                        label = { Text("+ Cube", fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("studio_toy_cube")
                    )
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performArcadeSelect(view)
                            controller.tossStudioToy()
                        },
                        label = { Text("Toss Toy", fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("studio_toy_toss")
                    )
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performPixelClick(view)
                            controller.resetStudioToys()
                        },
                        label = { Text("Reset Props", fontSize = 11.sp) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("studio_toy_reset")
                    )
                }

                // Movement Library Triggers (Includes Extreme Acrobatics)
                Text(
                    text = "Movements & Stunts",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    showcaseActions.forEach { (label, state) ->
                        val selected = uiState.currentState == state
                        FilterChip(
                            selected = selected,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                val look = if (state == CharacterState.LOOKING_AROUND) LookTarget.LEFT else LookTarget.CENTER
                                controller.requestState(state, lookTarget = look, force = true)
                            },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("studio_action_${state.name.lowercase()}")
                        )
                    }
                }

                // 6 Adjustable Face Shape Presets (Round, Oval, Square, Heart, Narrow, Wide)
                Text(
                    text = "Face Shape Structure",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FaceShape.entries.forEach { shape ->
                        FilterChip(
                            selected = uiState.faceShape == shape,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                controller.setFaceShape(shape)
                            },
                            label = { Text(shape.label, fontSize = 11.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("studio_face_shape_${shape.name.lowercase()}")
                        )
                    }
                }

                // 4 Cheeks & Jaw Contours (Soft Cheeks, Defined Jaw, Square Jaw, Slim Jaw)
                Text(
                    text = "Cheeks & Jaw",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JawStyle.entries.forEach { jaw ->
                        FilterChip(
                            selected = uiState.jawStyle == jaw,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                controller.setJawStyle(jaw)
                            },
                            label = { Text(jaw.label, fontSize = 11.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("studio_jaw_style_${jaw.name.lowercase()}")
                        )
                    }
                }

                // 16 Facial Expressions + Multi-Emotion Blend Showcase
                Text(
                    text = "Facial Expressions (16 + Blends)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performArcadeSelect(view)
                            controller.requestExpressionBlend(
                                primary = EmotionCategory.CURIOSITY,
                                secondary = EmotionCategory.HAPPINESS
                            )
                        },
                        label = { Text("Curiosity + Joy", fontSize = 11.sp) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("studio_expr_blend_curiosity_joy")
                    )
                    FacialExpression.entries.forEach { expr ->
                        FilterChip(
                            selected = uiState.currentExpression == expr,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                controller.requestExpression(expr)
                            },
                            label = { Text(expr.label, fontSize = 11.sp) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("studio_expr_${expr.name.lowercase()}")
                        )
                    }
                }

                // 5-Finger Articulated Hand Pose Controls (All 7 Modes)
                Text(
                    text = "Hands (5 Articulated Fingers)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val handOptions = listOf(
                        Triple("Auto", null, "studio_hand_auto"),
                        Triple("Open", HandPoseType.OPEN, "studio_hand_open"),
                        Triple("Fist", HandPoseType.CLOSED, "studio_hand_closed"),
                        Triple("Grab", HandPoseType.GRAB, "studio_hand_grab"),
                        Triple("Point", HandPoseType.POINT, "studio_hand_point"),
                        Triple("Peace", HandPoseType.PEACE, "studio_hand_peace"),
                        Triple("Wave", HandPoseType.WAVE, "studio_hand_wave")
                    )
                    handOptions.forEach { (label, poseMode, tag) ->
                        FilterChip(
                            selected = uiState.handPoseOverride == poseMode,
                            enabled = uiState.isCompanionEnabled,
                            onClick = {
                                haptic.performPixelClick(view)
                                controller.setHandPoseMode(poseMode)
                            },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag(tag)
                        )
                    }
                }

                // Live Personality Tuning Sliders
                Text(
                    text = "Personality Tuning",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    PersonalitySliderRow("Curiosity", curiosityTrait, "studio_trait_curiosity") { v ->
                        curiosityTrait = v
                        controller.setPersonalityTrait(PersonalityTrait.CURIOSITY, v)
                    }
                    PersonalitySliderRow("Playfulness", playfulnessTrait, "studio_trait_playfulness") { v ->
                        playfulnessTrait = v
                        controller.setPersonalityTrait(PersonalityTrait.PLAYFULNESS, v)
                    }
                    PersonalitySliderRow("Energy", activityTrait, "studio_trait_energy") { v ->
                        activityTrait = v
                        controller.setPersonalityTrait(PersonalityTrait.ACTIVITY_LEVEL, v)
                    }
                    PersonalitySliderRow("Expressive", socialTrait, "studio_trait_social") { v ->
                        socialTrait = v
                        controller.setPersonalityTrait(PersonalityTrait.SOCIAL_RESPONSIVENESS, v)
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // Display Mode Selector
                Text(
                    text = "Display Mode",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CharacterDisplayMode.entries.chunked(2).forEach { modePair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            modePair.forEach { mode ->
                                FilterChip(
                                    selected = uiState.displayMode == mode,
                                    onClick = {
                                        haptic.performPixelClick(view)
                                        controller.setDisplayMode(mode)
                                    },
                                    label = { Text(mode.label, fontSize = 11.sp, maxLines = 1) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("studio_mode_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                // Sound Toggle + Position Reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (uiState.soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Companion Sound Effects",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Switch(
                        checked = uiState.soundEnabled,
                        onCheckedChange = { controller.setSoundEnabled(it) },
                        modifier = Modifier.testTag("companion_sound_switch")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        enabled = uiState.isCompanionEnabled,
                        onClick = {
                            haptic.performPixelClick(view)
                            controller.resetPosition()
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset Spot", fontSize = 12.sp)
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Done", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalitySliderRow(
    label: String,
    value: Float,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(74.dp)
        )
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            valueRange = 0f..1f,
            modifier = Modifier
                .weight(1f)
                .testTag(testTag)
        )
        Text(
            text = "${(value * 100f).roundToInt()}%",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(34.dp)
        )
    }
}
