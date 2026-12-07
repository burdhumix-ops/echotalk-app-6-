package co.znxdnd.echotalk.companion.renderer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import co.znxdnd.echotalk.companion.controller.LivingCompanionController
import co.znxdnd.echotalk.companion.physics.KinematicsSanitizer
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.ui.components.EchoAnimations
import co.znxdnd.echotalk.utils.AppRuntimeMode
import co.znxdnd.echotalk.utils.PerformanceManager
import co.znxdnd.echotalk.utils.PerformanceProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Isolated real-time Jetpack Compose Canvas renderer for the EchoTalks Curly-Haired Chibi Companion.
 * Drives frame advancement cleanly inside a scoped LaunchedEffect without triggering parent recompositions,
 * automatically pauses when hidden/backgrounded, and adapts shader/curl detail to PerformanceManager.
 */
@Composable
fun LivingCharacterCanvas(
    controller: LivingCompanionController,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
    showSpeechCues: Boolean = true
) {
    val context = LocalContext.current
    val perfManager = remember(context) { PerformanceManager.getInstance(context) }
    val drawCache = remember { CharacterDrawCache() }

    val isAutomatedTestRuntime = AppRuntimeMode.isAutomatedTestRuntime()
    LaunchedEffect(controller, isPaused, isAutomatedTestRuntime) {
        if (isPaused || isAutomatedTestRuntime) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                    val isReduced = EchoAnimations.isMotionReduced()
                    val isLite = perfManager.activeProfile.value == PerformanceProfile.LITE
                    controller.stepFrame(dtSec = dt, isMotionReduced = isReduced, isLiteQuality = isLite)
                }
                lastNanos = frameNanos
            }
        }
    }

    val activePerfProfile by perfManager.activeProfile.collectAsState()
    val isLiteMode = activePerfProfile == PerformanceProfile.LITE

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("living_companion_canvas")
    ) {
        try {
            val pose = KinematicsSanitizer.sanitizePose(controller.poseState.value)
            val minDim = size.minDimension
            if (!minDim.isFinite() || minDim <= 1f) return@Canvas

            // Enlarged Pixar-grade framing inside normalized 100-unit vertical coordinates with crown headroom
            val unit = minDim / 100f
            val groundOriginX = size.width * 0.5f
            val groundOriginY = size.height * 0.88f

            // Clamp horizontal excursion safely inside visible canvas
            val clampedRootX = KinematicsSanitizer.sanitizeFloat(pose.rootX * unit, 0f, -size.width * 0.24f, size.width * 0.24f)
            val clampedRootY = KinematicsSanitizer.sanitizeFloat(pose.rootY * unit, 0f, -size.height * 0.34f, size.height * 0.12f)
            val pose3D = pose.pose3D
            if (pose3D != null && !EchoAnimations.isMotionReduced()) {
                val nowNanos = System.nanoTime()
                val dtSec = if (drawCache.lastRenderNanos != 0L && !isPaused) {
                    ((nowNanos - drawCache.lastRenderNanos) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                } else 0.016f
                drawCache.lastRenderNanos = nowNanos
                Character3DRenderer.drawSolved3DCharacter(
                    drawScope = this,
                    pose = pose,
                    pose3D = pose3D,
                    originX = groundOriginX + clampedRootX,
                    originY = groundOriginY,
                    u = unit,
                    cache = drawCache,
                    isLite = isLiteMode,
                    showCues = showSpeechCues,
                    dtSec = dtSec
                )
            } else {
                val shadowScale = pose.groundShadowScale.coerceIn(0.35f, 1.5f)
                val shadowRadius = (23f * unit * shadowScale).coerceAtLeast(0.5f)
                val shadowWidth = (46f * unit * shadowScale).coerceAtLeast(1f)
                val shadowHeight = (9.5f * unit * shadowScale).coerceAtLeast(0.5f)

                // 1. Dynamic Ground Contact Shadow
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = pose.groundShadowAlpha.coerceIn(0f, 0.7f)),
                            Color.Black.copy(alpha = 0f)
                        ),
                        center = Offset(groundOriginX + clampedRootX, groundOriginY + 2.5f * unit),
                        radius = shadowRadius
                    ),
                    topLeft = Offset(
                        groundOriginX + clampedRootX - shadowRadius,
                        groundOriginY - 3.5f * unit
                    ),
                    size = Size(shadowWidth, shadowHeight)
                )

                // 2. Hierarchical Character Scene Graph Rendering (Reduced-motion fallback)
                withTransform({
                    translate(left = groundOriginX + clampedRootX, top = groundOriginY + clampedRootY)
                    rotate(degrees = pose.rootTiltDeg, pivot = Offset.Zero)
                    scale(scaleX = pose.squashX.coerceIn(0.75f, 1.32f), scaleY = pose.stretchY.coerceIn(0.75f, 1.32f), pivot = Offset.Zero)
                }) {
                    drawCharacterHierarchy(pose = pose, u = unit, cache = drawCache, isLite = isLiteMode, showCues = showSpeechCues)
                }
            }
        } catch (_: Throwable) {
            // Gracefully hide companion on rendering failure instead of crashing the app
        }
    }
}

private fun DrawScope.drawCharacterHierarchy(
    pose: CharacterRigPose,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean,
    showCues: Boolean
) {
    // Pelvis / Torso pivot sits 26 units above feet
    val pelvisPivot = Offset(pose.torsoTwistX * 2.0f * u, (-26f + pose.pelvisY) * u)

    withTransform({
        translate(left = pelvisPivot.x, top = pelvisPivot.y)
        rotate(degrees = pose.torsoLeanDeg, pivot = Offset.Zero)
    }) {
        // Tapered Joggers & Sculpted 3D Sneakers
        drawPixarLegAndSneaker(pose.leftLeg, isLeft = true, u = u, cache = cache, isLite = isLite)
        drawPixarLegAndSneaker(pose.rightLeg, isLeft = false, u = u, cache = cache, isLite = isLite)

        // Articulated Hoodie Sleeves + 5-Finger Open/Closed/Grabbing Hands
        drawPixarArmAnd5FingerHand(
            arm = pose.leftArm,
            hand = pose.leftHand,
            isLeft = true,
            u = u,
            shoulderOffsetY = pose.shoulderBounceY,
            cache = cache,
            isLite = isLite
        )
        drawPixarArmAnd5FingerHand(
            arm = pose.rightArm,
            hand = pose.rightHand,
            isLeft = false,
            u = u,
            shoulderOffsetY = pose.shoulderBounceY,
            cache = cache,
            isLite = isLite
        )

        // Oversized Cozy Sculpted Hoodie Torso
        withTransform({
            scale(scaleX = 1f, scaleY = pose.breathChestScaleY, pivot = Offset.Zero)
        }) {
            drawOversizedHoodie(pose = pose, u = u, cache = cache, isLite = isLite)
        }

        // Neck + Sculpted 3D Pixar Chibi Head + Layered Eyes + Curly Hair
        val neckPivot = Offset(
            (pose.headOffsetX + pose.headTurnRatio * 1.4f) * u,
            (-22f + pose.headOffsetY) * u
        )
        withTransform({
            translate(left = neckPivot.x, top = neckPivot.y)
            rotate(degrees = pose.headTiltDeg, pivot = Offset.Zero)
        }) {
            // Tapered Soft Neck with Deep Chin Ambient Occlusion
            val neck = cache.limbPath
            neck.reset()
            neck.moveTo(-3.6f * u, -5.8f * u)
            neck.cubicTo(-3.9f * u, -2.5f * u, -4.4f * u, 0.5f * u, -4.6f * u, 2.8f * u)
            neck.quadraticTo(0f, 3.8f * u, 4.6f * u, 2.8f * u)
            neck.cubicTo(4.4f * u, 0.5f * u, 3.9f * u, -2.5f * u, 3.6f * u, -5.8f * u)
            neck.close()
            drawPath(
                path = neck,
                brush = Brush.verticalGradient(
                    colors = listOf(cache.skinDeepAO, cache.skinShadow, cache.skinMid),
                    startY = -5.8f * u,
                    endY = 3.2f * u
                )
            )

            // Back Hair Curl Volume (behind head & ears)
            drawBackCurlVolume(pose = pose, u = u, cache = cache, isLite = isLite)

            // Sculpted 3D Ears with Warm Subsurface Coral Inner Glow
            drawSculptedEar(
                center = Offset((-19.6f + pose.headTurnRatio * 2.8f) * u, (-19.8f + pose.headNodDeg * 0.25f) * u),
                isLeft = true,
                u = u,
                cache = cache
            )
            drawSculptedEar(
                center = Offset((19.6f + pose.headTurnRatio * 2.8f) * u, (-19.8f + pose.headNodDeg * 0.25f) * u),
                isLeft = false,
                u = u,
                cache = cache
            )

            // Sculpted Pixar-style Chibi Head (temples, plump cheek apples, soft tapered chin)
            val headCenter = Offset(pose.headTurnRatio * 1.5f * u, -22f * u)
            val hx = headCenter.x
            val hy = headCenter.y
            val headPath = cache.headPath
            headPath.reset()
            headPath.moveTo(hx, hy - 18.8f * u)
            headPath.cubicTo(
                hx + 12.2f * u, hy - 18.8f * u,
                hx + 20.6f * u, hy - 11.4f * u,
                hx + 20.9f * u, hy - 0.5f * u
            )
            headPath.cubicTo(
                hx + 21.4f * u, hy + 8.6f * u,
                hx + 14.5f * u, hy + 16.6f * u,
                hx, hy + 17.8f * u
            )
            headPath.cubicTo(
                hx - 14.5f * u, hy + 16.6f * u,
                hx - 21.4f * u, hy + 8.6f * u,
                hx - 20.9f * u, hy - 0.5f * u
            )
            headPath.cubicTo(
                hx - 20.6f * u, hy - 11.4f * u,
                hx - 12.2f * u, hy - 18.8f * u,
                hx, hy - 18.8f * u
            )
            headPath.close()

            drawPath(
                path = headPath,
                brush = Brush.radialGradient(
                    colors = listOf(cache.skinSpec, cache.skinLight, cache.skinMid, cache.skinShadow),
                    center = Offset(hx - 4.8f * u, hy - 6.8f * u),
                    radius = 28.5f * u
                )
            )

            if (!isLite) {
                // Cool Rim Lighting Accent along right cheek & temple for 3D key-vs-rim separation
                val rim = cache.highlightArcPath
                rim.reset()
                rim.moveTo(hx + 16.8f * u, hy - 10.5f * u)
                rim.cubicTo(
                    hx + 21.2f * u, hy - 3.5f * u,
                    hx + 21.4f * u, hy + 6.0f * u,
                    hx + 14.2f * u, hy + 13.4f * u
                )
                drawPath(
                    path = rim,
                    color = cache.rimCool.copy(alpha = 0.28f),
                    style = Stroke(width = 1.45f * u, cap = StrokeCap.Round)
                )
            }

            // Soft Facial Edge Definition
            drawPath(
                path = headPath,
                color = cache.skinShadow.copy(alpha = 0.58f),
                style = Stroke(width = 0.95f * u, join = StrokeJoin.Round)
            )

            // 3-Layer Pixar Eyes, Curved Eyelashes, Tapered Brows, 3D Nose & Mouth
            drawPixarFacialFeatures(pose = pose, headCenter = headCenter, u = u, cache = cache, isLite = isLite)

            // Side & Crown & Front Curly Dark Hair Clusters (layered in depth around face)
            drawSideTopAndFrontCurls(pose = pose, u = u, cache = cache, isLite = isLite)

            // Optional floating sleep "z" or excitement sparkle indicators
            if (showCues) {
                if (pose.sleepCueIntensity > 0.2f) {
                    val alpha = pose.sleepCueIntensity.coerceIn(0f, 1f)
                    val zCenter = Offset(22f * u, -40f * u)
                    drawCircle(
                        color = cache.accentCyan.copy(alpha = alpha * 0.65f),
                        radius = 2.2f * u,
                        center = zCenter
                    )
                    drawCircle(
                        color = cache.sneakerAccent.copy(alpha = alpha * 0.55f),
                        radius = 1.4f * u,
                        center = Offset(zCenter.x + 4.5f * u, zCenter.y - 5f * u)
                    )
                }
                if (pose.excitementSparkleIntensity > 0.2f) {
                    val spAlpha = pose.excitementSparkleIntensity.coerceIn(0f, 1f)
                    drawSparkleStar(Offset(-25f * u, -42f * u), 3.4f * u, Color(0xFFFBBF24).copy(alpha = spAlpha))
                    drawSparkleStar(Offset(25f * u, -39f * u), 2.8f * u, cache.sneakerAccent.copy(alpha = spAlpha))
                }
            }
        }
    }
}

private fun DrawScope.drawSculptedEar(
    center: Offset,
    isLeft: Boolean,
    u: Float,
    cache: CharacterDrawCache
) {
    val side = if (isLeft) -1f else 1f
    val ear = cache.earPath
    ear.reset()
    ear.moveTo(center.x, center.y - 4.4f * u)
    ear.cubicTo(
        center.x + side * 4.8f * u, center.y - 4.8f * u,
        center.x + side * 5.2f * u, center.y + 2.8f * u,
        center.x + side * 0.6f * u, center.y + 4.3f * u
    )
    ear.cubicTo(
        center.x - side * 1.4f * u, center.y + 3.4f * u,
        center.x - side * 1.4f * u, center.y - 3.0f * u,
        center.x, center.y - 4.4f * u
    )
    ear.close()

    drawPath(
        path = ear,
        brush = Brush.radialGradient(
            colors = listOf(cache.skinLight, cache.skinMid, cache.skinShadow),
            center = Offset(center.x + side * 1.2f * u, center.y - 1.2f * u),
            radius = 5.4f * u
        )
    )
    // Translucent coral subsurface inner ear depth
    drawCircle(
        color = cache.earSubsurface.copy(alpha = 0.65f),
        radius = 2.0f * u,
        center = Offset(center.x + side * 0.8f * u, center.y + 0.3f * u)
    )
}

private fun DrawScope.drawOversizedHoodie(
    pose: CharacterRigPose,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val hemLagY = pose.clothing.hoodieHemLagY * u
    val sway = pose.clothing.hoodieHemSwayDeg
    val compress = pose.clothing.hoodieFoldCompression
    val hoodLift = pose.clothing.hoodRimLiftY

    // Soft Sculpted Cowl Hood Collar draped organically around shoulders
    val collar = cache.hoodCollarPath
    collar.reset()
    collar.moveTo(-16.2f * u, (-20.2f + hoodLift) * u)
    collar.cubicTo(
        -16.8f * u, (-26.4f + hoodLift) * u,
        -6.5f * u, (-26.8f + hoodLift) * u,
        0f, (-25.2f + hoodLift) * u
    )
    collar.cubicTo(
        6.5f * u, (-26.8f + hoodLift) * u,
        16.8f * u, (-26.4f + hoodLift) * u,
        16.2f * u, (-20.2f + hoodLift) * u
    )
    collar.cubicTo(
        13.2f * u, (-14.8f + hoodLift * 0.5f) * u,
        -13.2f * u, (-14.8f + hoodLift * 0.5f) * u,
        -16.2f * u, (-20.2f + hoodLift) * u
    )
    collar.close()

    drawPath(
        path = collar,
        brush = Brush.verticalGradient(
            colors = listOf(cache.hoodieSpec, cache.hoodieBase, cache.hoodieDeep),
            startY = (-26.5f + hoodLift) * u,
            endY = (-14.5f + hoodLift) * u
        )
    )

    // Oversized Sculpted Pear/Bell Hoodie Silhouette (no straight boxy edges)
    withTransform({
        rotate(degrees = sway * 0.35f, pivot = Offset(0f, -20f * u))
    }) {
        val body = cache.hoodieBodyPath
        body.reset()
        body.moveTo(-12.2f * u, -20.8f * u)
        body.cubicTo(
            -16.0f * u, -12.6f * u,
            -17.2f * u, -3.0f * u,
            (-15.6f - compress * 1.1f) * u, (3.2f * u) + hemLagY
        )
        body.quadraticTo(
            0f, (6.4f * u) + hemLagY,
            (15.6f + compress * 1.1f) * u, (3.2f * u) + hemLagY
        )
        body.cubicTo(
            17.2f * u, -3.0f * u,
            16.0f * u, -12.6f * u,
            12.2f * u, -20.8f * u
        )
        body.quadraticTo(0f, -18.2f * u, -12.2f * u, -20.8f * u)
        body.close()

        drawPath(
            path = body,
            brush = Brush.radialGradient(
                colors = listOf(cache.hoodieSpec, cache.hoodieLight, cache.hoodieBase, cache.hoodieDeep),
                center = Offset(-4.5f * u, -13.5f * u),
                radius = 25f * u
            )
        )
        drawPath(
            path = body,
            color = Color(0xFF0A0D16),
            style = Stroke(width = 0.95f * u, join = StrokeJoin.Round)
        )

        // Sculpted Curved Kangaroo Pocket with Rounded Entry Curves
        val pocket = cache.pocketPath
        pocket.reset()
        pocket.moveTo(-8.2f * u, -7.2f * u)
        pocket.quadraticTo(0f, -8.2f * u, 8.2f * u, -7.2f * u)
        pocket.cubicTo(9.8f * u, -4.4f * u, 11.4f * u, (-1.0f * u) + hemLagY * 0.4f, 10.6f * u, (1.4f * u) + hemLagY * 0.6f)
        pocket.quadraticTo(0f, (2.6f * u) + hemLagY * 0.6f, -10.6f * u, (1.4f * u) + hemLagY * 0.6f)
        pocket.cubicTo(-11.4f * u, (-1.0f * u) + hemLagY * 0.4f, -9.8f * u, -4.4f * u, -8.2f * u, -7.2f * u)
        pocket.close()

        drawPath(path = pocket, color = cache.hoodieHem)
        drawPath(
            path = pocket,
            color = Color(0xFF475578).copy(alpha = 0.48f),
            style = Stroke(width = 0.75f * u, join = StrokeJoin.Round)
        )

        if (!isLite) {
            // Curved knit drape fold along chest
            val fold = cache.highlightArcPath
            fold.reset()
            fold.moveTo(-7.2f * u, -15.4f * u)
            fold.quadraticTo(-5.6f * u, -12.0f * u, -4.4f * u, -9.2f * u)
            drawPath(
                path = fold,
                color = Color(0xFF475578).copy(alpha = 0.42f),
                style = Stroke(width = 0.85f * u, cap = StrokeCap.Round)
            )
        }

        // Signature EchoTalks Micro-Waveform Motif on Chest (live reactive)
        val barW = 1.15f * u
        val gap = 1.1f * u
        val startX = 2.8f * u
        for (i in 0 until 4) {
            val ratio = when (i) {
                0 -> pose.chestWave0
                1 -> pose.chestWave1
                2 -> pose.chestWave2
                else -> pose.chestWave3
            }
            val h = 4.6f * u * ratio
            val x = startX + i * (barW + gap)
            val y = -14.8f * u - h / 2f
            drawRoundRect(
                color = if (i % 2 == 0) cache.sneakerAccent else cache.accentCyan,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }

        // Swinging Curved Drawstrings with Dual-Tone Aglet Tips
        withTransform({
            translate(left = -3.8f * u, top = -19.2f * u)
            rotate(degrees = pose.clothing.leftDrawstringDeg, pivot = Offset.Zero)
        }) {
            val cord = cache.cordPath
            cord.reset()
            cord.moveTo(0f, 0f)
            cord.quadraticTo(-1.1f * u, 4.2f * u, -0.5f * u, 8.4f * u)
            drawPath(path = cord, color = cache.hoodieCord, style = Stroke(width = 1.15f * u, cap = StrokeCap.Round))
            drawCircle(color = cache.sneakerAccent, radius = 0.92f * u, center = Offset(-0.5f * u, 8.7f * u))
        }
        withTransform({
            translate(left = 3.8f * u, top = -19.2f * u)
            rotate(degrees = pose.clothing.rightDrawstringDeg, pivot = Offset.Zero)
        }) {
            val cord = cache.cordPath
            cord.reset()
            cord.moveTo(0f, 0f)
            cord.quadraticTo(1.1f * u, 4.2f * u, 0.5f * u, 8.4f * u)
            drawPath(path = cord, color = cache.hoodieCord, style = Stroke(width = 1.15f * u, cap = StrokeCap.Round))
            drawCircle(color = cache.accentCyan, radius = 0.92f * u, center = Offset(0.5f * u, 8.7f * u))
        }
    }
}

/**
 * Voluminous back curly hair layer forming the fluffy outer silhouette behind ears & shoulders.
 */
private fun DrawScope.drawBackCurlVolume(
    pose: CharacterRigPose,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val h = pose.hair
    withTransform({
        translate(left = h.backMassOffsetX * u, top = h.backMassOffsetY * u)
        rotate(degrees = h.backMassTiltDeg, pivot = Offset(0f, -24f * u))
    }) {
        drawCircle(
            color = cache.hairDeep,
            radius = 24.5f * u,
            center = Offset(pose.headTurnRatio * 1.2f * u, -25.5f * u)
        )
        val ringCount = if (isLite) 7 else 11
        for (i in 0 until ringCount) {
            val angle = (-165f + (150f / (ringCount - 1)) * i) * (PI.toFloat() / 180f)
            val dist = 22.8f + (i % 2) * 2.2f
            val cx = cos(angle) * dist * u
            val cy = (-24.5f + sin(angle) * dist * 0.92f) * u
            val r = (7.2f + (i % 3) * 1.1f) * u
            drawCircle(color = cache.hairDeep, radius = r, center = Offset(cx, cy))
        }
    }
}

/**
 * Side curls, voluminous curly top crown, and layered front curls / bangs with staggered spring lag.
 * Never obscures eyes due to physics collision bounds + positioned above the brow zone.
 */
private fun DrawScope.drawSideTopAndFrontCurls(
    pose: CharacterRigPose,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val h = pose.hair
    val turnX = pose.headTurnRatio * 2.2f

    // 1. Left & Right Fluffy Side Curl Clusters
    withTransform({
        translate(left = h.leftCurlsOffsetX * u, top = h.leftCurlsOffsetY * u)
        rotate(degrees = h.leftCurlsRotDeg, pivot = Offset(-18f * u, -26f * u))
    }) {
        drawCurlPuff(Offset((-19.2f + turnX) * u, -27.5f * u), 7.6f * u, cache, isLite)
        drawCurlPuff(Offset((-20.4f + turnX) * u, -19.0f * u), 6.2f * u, cache, isLite)
        drawCurlPuff(Offset((-17.5f + turnX) * u, -12.5f * u), 4.6f * u, cache, isLite)
    }

    withTransform({
        translate(left = h.rightCurlsOffsetX * u, top = h.rightCurlsOffsetY * u)
        rotate(degrees = h.rightCurlsRotDeg, pivot = Offset(18f * u, -26f * u))
    }) {
        drawCurlPuff(Offset((19.2f + turnX) * u, -27.5f * u), 7.6f * u, cache, isLite)
        drawCurlPuff(Offset((20.4f + turnX) * u, -19.0f * u), 6.2f * u, cache, isLite)
        drawCurlPuff(Offset((17.5f + turnX) * u, -12.5f * u), 4.6f * u, cache, isLite)
    }

    // 2. Crown Top Voluminous Curls
    withTransform({
        translate(left = h.topCurlsOffsetX * u, top = h.topCurlsOffsetY * u)
        scale(scaleX = 1f, scaleY = h.topCurlsBounceScale, pivot = Offset(0f, -38f * u))
    }) {
        drawCurlPuff(Offset((-11.5f + turnX) * u, -39.5f * u), 8.2f * u, cache, isLite)
        drawCurlPuff(Offset((11.5f + turnX) * u, -39.5f * u), 8.0f * u, cache, isLite)
        drawCurlPuff(Offset((-3.8f + turnX) * u, -44.2f * u), 9.4f * u, cache, isLite)
        drawCurlPuff(Offset((4.5f + turnX) * u, -42.8f * u), 8.4f * u, cache, isLite)
    }

    // 3. Signature Front Curly Fringe / Bangs framing forehead cleanly without blocking eyes
    withTransform({
        translate(left = h.frontBangsOffsetX * u, top = h.frontBangsOffsetY * u)
        rotate(degrees = h.frontBangsTiltDeg, pivot = Offset(0f, -33f * u))
    }) {
        drawCurlPuff(Offset((-11.8f + turnX) * u, -33.2f * u), 6.0f * u, cache, isLite)
        drawCurlPuff(Offset((-4.6f + turnX) * u, -35.6f * u), 6.6f * u, cache, isLite)
        drawCurlPuff(Offset((3.4f + turnX) * u, -35.0f * u), 6.4f * u, cache, isLite)
        drawCurlPuff(Offset((11.2f + turnX) * u, -32.8f * u), 5.8f * u, cache, isLite)

        if (!isLite) {
            // Subtle glossy spiral curl accents for sculpted 3D volume
            drawArc(
                color = cache.hairSheen.copy(alpha = 0.65f),
                startAngle = 190f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset((-7.5f + turnX) * u, -39.5f * u),
                size = Size(6.5f * u, 6.0f * u),
                style = Stroke(width = 1.15f * u, cap = StrokeCap.Round)
            )
            drawArc(
                color = cache.hairSheen.copy(alpha = 0.60f),
                startAngle = 200f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset((1.2f + turnX) * u, -38.8f * u),
                size = Size(6.0f * u, 5.5f * u),
                style = Stroke(width = 1.05f * u, cap = StrokeCap.Round)
            )
        }
    }
}

private fun DrawScope.drawCurlPuff(
    center: Offset,
    radius: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    if (isLite) {
        drawCircle(color = cache.hairBase, radius = radius, center = center)
        return
    }
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(cache.hairSheen, cache.hairHighlight, cache.hairBase, cache.hairDeep),
            center = Offset(center.x - radius * 0.30f, center.y - radius * 0.32f),
            radius = radius * 1.18f
        ),
        radius = radius,
        center = center
    )
    drawCircle(
        color = cache.hairOutline.copy(alpha = 0.38f),
        radius = radius,
        center = center,
        style = Stroke(width = radius * 0.08f)
    )
}

private fun DrawScope.drawSparkleStar(center: Offset, r: Float, color: Color) {
    drawLine(color = color, start = Offset(center.x - r, center.y), end = Offset(center.x + r, center.y), strokeWidth = r * 0.38f, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(center.x, center.y - r), end = Offset(center.x, center.y + r), strokeWidth = r * 0.38f, cap = StrokeCap.Round)
}
