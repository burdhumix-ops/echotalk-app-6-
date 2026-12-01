package co.znxdnd.echotalk.companion.engine

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import co.znxdnd.echotalk.companion.animation.LayeredAnimationPipeline
import co.znxdnd.echotalk.companion.physics.PhysicalObject
import co.znxdnd.echotalk.companion.physics.PhysicalObjectType
import co.znxdnd.echotalk.companion.physics.PhysicsStepOutcome
import co.znxdnd.echotalk.companion.renderer.Character3DRenderer
import co.znxdnd.echotalk.companion.renderer.CharacterDrawCache
import co.znxdnd.echotalk.companion.renderer.drawArticulated5FingerHand
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import co.znxdnd.echotalk.companion.rig.RigTransform2D
import co.znxdnd.echotalk.companion.rig.SolvedCharacter3DPose

enum class EnginePerformanceProfile(val targetFps: Int, val allowHeavyEffects: Boolean) {
    HIGH(60, true),
    BALANCED(60, true),
    LITE(30, false)
}

class FrameScheduler(
    var performanceProfile: EnginePerformanceProfile = EnginePerformanceProfile.BALANCED
) {
    var isPaused: Boolean = false
        private set
    var totalElapsedSec: Float = 0f
        private set
    var lastDeltaSec: Float = 0f
        private set

    fun pause() {
        isPaused = true
    }

    fun resume() {
        isPaused = false
    }

    fun advance(rawDeltaSec: Float): Float {
        if (isPaused) return 0f
        val safeDt = rawDeltaSec.coerceIn(0f, 0.05f)
        lastDeltaSec = safeDt
        totalElapsedSec += safeDt
        return safeDt
    }
}

class ResourceManager {
    val scratchPath: Path = Path()
    internal val pixarCache: CharacterDrawCache = CharacterDrawCache()
    val hoodieColor = Color(0xFF1C2233)
    val skinColor = Color(0xFFF6C6AD)
    val hairColor = Color(0xFF231A2B)
    val eyeColor = Color(0xFF241729)
    val accentColor = Color(0xFFE85D9E)

    fun resetScratch() {
        scratchPath.reset()
    }
}

class LifecycleHandler(
    private val onPauseCallback: () -> Unit,
    private val onResumeCallback: () -> Unit
) {
    var isAppForegrounded: Boolean = true
        private set

    fun onAppBackgrounded() {
        isAppForegrounded = false
        onPauseCallback()
    }

    fun onAppForegrounded() {
        isAppForegrounded = true
        onResumeCallback()
    }
}

class CharacterRenderer(
    private val resourceManager: ResourceManager = ResourceManager()
) {
    fun drawCharacter(
        drawScope: DrawScope,
        rig: CharacterRig,
        pose: AnimationPose,
        worldX: Float,
        worldY: Float,
        physics: PhysicsStepOutcome?,
        blinkAmount: Float = 0f,
        scaleUnit: Float = 1f,
        pose3D: SolvedCharacter3DPose? = null
    ) {
        val cache = resourceManager.pixarCache
        val torsoTf = pose.partTransforms[CharacterRig.PART_TORSO] ?: RigTransform2D()
        val headTf = pose.partTransforms[CharacterRig.PART_HEAD] ?: RigTransform2D()
        val lArmTf = pose.partTransforms[CharacterRig.PART_LEFT_ARM] ?: RigTransform2D()
        val rArmTf = pose.partTransforms[CharacterRig.PART_RIGHT_ARM] ?: RigTransform2D()
        val lLegTf = pose.partTransforms[CharacterRig.PART_LEFT_LEG] ?: RigTransform2D()
        val rLegTf = pose.partTransforms[CharacterRig.PART_RIGHT_LEG] ?: RigTransform2D()

        val rigPose = CharacterRigPose(
            rootX = 0f,
            rootY = 0f,
            squashX = physics?.secondaryMotion?.squashScaleX ?: 1f,
            stretchY = physics?.secondaryMotion?.stretchScaleY ?: 1f,
            torsoLeanDeg = torsoTf.rotationDeg,
            leftArm = LimbRigPose(upperDeg = lArmTf.rotationDeg, lowerDeg = 14f),
            rightArm = LimbRigPose(upperDeg = rArmTf.rotationDeg, lowerDeg = -14f),
            leftLeg = LimbRigPose(upperDeg = lLegTf.rotationDeg, lowerDeg = 12f),
            rightLeg = LimbRigPose(upperDeg = rLegTf.rotationDeg, lowerDeg = 12f),
            headTiltDeg = headTf.rotationDeg,
            blinkClosure = blinkAmount.coerceIn(0f, 1f),
            hair = physics?.secondaryMotion?.hair ?: co.znxdnd.echotalk.companion.rig.HairRigPose(),
            clothing = physics?.secondaryMotion?.clothing ?: co.znxdnd.echotalk.companion.rig.ClothingRigPose()
        )
        val resolved3D = pose3D ?: LayeredAnimationPipeline.solvePose3D(
            rig = rig,
            pose = rigPose,
            bodyYawDeg = physics?.bodyYawDeg ?: 0f,
            isGrounded = physics?.isGrounded ?: true,
            secondaryMotion = physics?.secondaryMotion
        )
        Character3DRenderer.drawSolved3DCharacter(
            drawScope = drawScope,
            pose = rigPose,
            pose3D = resolved3D,
            originX = worldX,
            originY = worldY,
            u = scaleUnit,
            cache = cache,
            isLite = false,
            showCues = false
        )
    }

    @Suppress("UNUSED_PARAMETER")
    private fun drawCharacterLegacyUnused(
        drawScope: DrawScope,
        rig: CharacterRig,
        pose: AnimationPose,
        worldX: Float,
        worldY: Float,
        physics: PhysicsStepOutcome?,
        blinkAmount: Float = 0f,
        scaleUnit: Float = 1f
    ) {
        val cache = resourceManager.pixarCache
        val base = RigTransform2D(
            tx = worldX,
            ty = worldY,
            scaleX = (physics?.secondaryMotion?.squashScaleX ?: 1f) * scaleUnit,
            scaleY = (physics?.secondaryMotion?.stretchScaleY ?: 1f) * scaleUnit
        )
        val torso = rig.evaluateWorldTransform(CharacterRig.PART_TORSO, base, pose)
        val head = rig.evaluateWorldTransform(CharacterRig.PART_HEAD, base, pose)
        val leftArm = rig.evaluateWorldTransform(CharacterRig.PART_LEFT_ARM, base, pose)
        val rightArm = rig.evaluateWorldTransform(CharacterRig.PART_RIGHT_ARM, base, pose)
        val hairLagX = physics?.secondaryMotion?.hair?.topCurlsOffsetX ?: 0f
        val hairLagY = physics?.secondaryMotion?.hair?.topCurlsOffsetY ?: 0f
        val u = scaleUnit * 0.9f
        val poseLower = pose.name.lowercase()
        val handPose = when {
            poseLower.contains("climb") || poseLower.contains("hang") || poseLower.contains("grab") -> co.znxdnd.echotalk.companion.rig.HandRigPose.grabbing()
            poseLower.contains("jump") || poseLower.contains("react") || poseLower.contains("glide") -> co.znxdnd.echotalk.companion.rig.HandRigPose.open()
            poseLower.contains("run") -> co.znxdnd.echotalk.companion.rig.HandRigPose.closed()
            else -> co.znxdnd.echotalk.companion.rig.HandRigPose.relaxed()
        }

        drawScope.apply {
            // Soft ambient ground shadow
            val shadowAlpha = if (physics?.isGrounded != false) 0.24f else 0.09f
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color.Black.copy(alpha = shadowAlpha), Color.Transparent),
                    center = Offset(worldX, worldY + 1f * scaleUnit),
                    radius = 20f * scaleUnit
                ),
                topLeft = Offset(worldX - 20f * scaleUnit, worldY - 3.5f * scaleUnit),
                size = Size(40f * scaleUnit, 8f * scaleUnit)
            )

            // Tapered legs & sneakers
            withTransform({
                translate(torso.tx, torso.ty + 11f * scaleUnit)
                rotate(torso.rotationDeg * 0.35f, pivot = Offset.Zero)
            }) {
                for (side in listOf(-1f, 1f)) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(listOf(cache.pantsBase, cache.pantsDeep)),
                        topLeft = Offset((side * 5.2f - 3.4f) * scaleUnit, -2f * scaleUnit),
                        size = Size(6.8f * scaleUnit, 12f * scaleUnit),
                        cornerRadius = CornerRadius(3.2f * scaleUnit)
                    )
                    drawRoundRect(
                        color = cache.sneakerUpper,
                        topLeft = Offset((side * 5.2f - 3.8f) * scaleUnit, 8.2f * scaleUnit),
                        size = Size(8.4f * scaleUnit, 4.4f * scaleUnit),
                        cornerRadius = CornerRadius(2.2f * scaleUnit)
                    )
                    drawRoundRect(
                        color = cache.sneakerSole,
                        topLeft = Offset((side * 5.2f - 4.0f) * scaleUnit, 11.4f * scaleUnit),
                        size = Size(8.8f * scaleUnit, 1.9f * scaleUnit),
                        cornerRadius = CornerRadius(1.0f * scaleUnit)
                    )
                }
            }

            // Sculpted Oversized Bell Hoodie Torso & Hood Collar
            withTransform({
                translate(torso.tx, torso.ty)
                rotate(torso.rotationDeg, pivot = Offset.Zero)
            }) {
                val hoodie = cache.hoodieBodyPath
                hoodie.reset()
                hoodie.moveTo(-11f * scaleUnit, -15f * scaleUnit)
                hoodie.cubicTo(
                    -15.5f * scaleUnit, -6f * scaleUnit,
                    -16.5f * scaleUnit, 7f * scaleUnit,
                    -14.2f * scaleUnit, 14f * scaleUnit
                )
                hoodie.quadraticTo(0f, 17f * scaleUnit, 14.2f * scaleUnit, 14f * scaleUnit)
                hoodie.cubicTo(
                    16.5f * scaleUnit, 7f * scaleUnit,
                    15.5f * scaleUnit, -6f * scaleUnit,
                    11f * scaleUnit, -15f * scaleUnit
                )
                hoodie.close()
                drawPath(
                    path = hoodie,
                    brush = Brush.radialGradient(
                        colors = listOf(cache.hoodieSpec, cache.hoodieLight, cache.hoodieBase, cache.hoodieDeep),
                        center = Offset(-4f * scaleUnit, -8f * scaleUnit),
                        radius = 24f * scaleUnit
                    )
                )
            }

            // Articulated Hoodie Sleeves + 5-Finger Open/Close/Grab Hands
            withTransform({
                translate(leftArm.tx, leftArm.ty)
                rotate(leftArm.rotationDeg, pivot = Offset.Zero)
            }) {
                drawRoundRect(
                    color = cache.hoodieBase,
                    topLeft = Offset(-3.2f * scaleUnit, -1f * scaleUnit),
                    size = Size(6.4f * scaleUnit, 11.5f * scaleUnit),
                    cornerRadius = CornerRadius(3.2f * scaleUnit)
                )
                withTransform({
                    translate(left = 0f, top = 11.2f * scaleUnit)
                }) {
                    drawArticulated5FingerHand(hand = handPose, isLeft = true, u = u, cache = cache, isLite = false)
                }
            }
            withTransform({
                translate(rightArm.tx, rightArm.ty)
                rotate(rightArm.rotationDeg, pivot = Offset.Zero)
            }) {
                drawRoundRect(
                    color = cache.hoodieBase,
                    topLeft = Offset(-3.2f * scaleUnit, -1f * scaleUnit),
                    size = Size(6.4f * scaleUnit, 11.5f * scaleUnit),
                    cornerRadius = CornerRadius(3.2f * scaleUnit)
                )
                withTransform({
                    translate(left = 0f, top = 11.2f * scaleUnit)
                }) {
                    drawArticulated5FingerHand(hand = handPose, isLeft = false, u = u, cache = cache, isLite = false)
                }
            }

            // Sculpted Pixar-style Chibi Head, Subsurface Skin & Fluffy Curls
            withTransform({
                translate(head.tx, head.ty)
                rotate(head.rotationDeg, pivot = Offset.Zero)
            }) {
                // Back curl volume
                drawCircle(
                    color = cache.hairDeep,
                    radius = 19.5f * scaleUnit,
                    center = Offset(hairLagX * scaleUnit, (-18f + hairLagY) * scaleUnit)
                )
                // Ears
                drawCircle(color = cache.skinMid, radius = 3.2f * scaleUnit, center = Offset(-15.5f * scaleUnit, -13.5f * scaleUnit))
                drawCircle(color = cache.skinMid, radius = 3.2f * scaleUnit, center = Offset(15.5f * scaleUnit, -13.5f * scaleUnit))

                // Sculpted cheek/chin head silhouette
                val hx = 0f
                val hy = -14.5f * scaleUnit
                val hp = cache.headPath
                hp.reset()
                hp.moveTo(hx, hy - 14.5f * scaleUnit)
                hp.cubicTo(
                    hx + 10.5f * scaleUnit, hy - 14.5f * scaleUnit,
                    hx + 16.5f * scaleUnit, hy - 8.5f * scaleUnit,
                    hx + 16.5f * scaleUnit, hy + 0.5f * scaleUnit
                )
                hp.cubicTo(
                    hx + 16.5f * scaleUnit, hy + 8.5f * scaleUnit,
                    hx + 11.0f * scaleUnit, hy + 13.8f * scaleUnit,
                    hx, hy + 14.4f * scaleUnit
                )
                hp.cubicTo(
                    hx - 11.0f * scaleUnit, hy + 13.8f * scaleUnit,
                    hx - 16.5f * scaleUnit, hy + 8.5f * scaleUnit,
                    hx - 16.5f * scaleUnit, hy + 0.5f * scaleUnit
                )
                hp.cubicTo(
                    hx - 16.5f * scaleUnit, hy - 8.5f * scaleUnit,
                    hx - 10.5f * scaleUnit, hy - 14.5f * scaleUnit,
                    hx, hy - 14.5f * scaleUnit
                )
                hp.close()

                drawPath(
                    path = hp,
                    brush = Brush.radialGradient(
                        colors = listOf(cache.skinSpec, cache.skinLight, cache.skinMid, cache.skinShadow),
                        center = Offset(-3.5f * scaleUnit, hy - 5f * scaleUnit),
                        radius = 22f * scaleUnit
                    )
                )

                // Layered Pixar Eyes with Catchlights
                val eyeOpen = (1f - blinkAmount.coerceIn(0f, 1f)).coerceAtLeast(0.14f)
                val eyeH = 5.4f * scaleUnit * eyeOpen
                val eyeW = 4.6f * scaleUnit
                for (ex in listOf(-6.0f * scaleUnit, 6.0f * scaleUnit)) {
                    val ey = -15.5f * scaleUnit
                    drawOval(
                        color = cache.eyeWhite,
                        topLeft = Offset(ex - eyeW * 0.5f, ey - eyeH * 0.5f),
                        size = Size(eyeW, eyeH)
                    )
                    if (eyeOpen > 0.2f) {
                        val ir = 1.9f * scaleUnit.coerceAtLeast(1f)
                        drawCircle(color = cache.irisDark, radius = ir, center = Offset(ex, ey))
                        drawCircle(color = Color.White, radius = ir * 0.35f, center = Offset(ex - ir * 0.3f, ey - ir * 0.3f))
                    }
                }

                // Soft Smile
                val smile = cache.mouthPath
                smile.reset()
                smile.moveTo(-2.6f * scaleUnit, -8.5f * scaleUnit)
                smile.quadraticTo(0f, -6.6f * scaleUnit, 2.6f * scaleUnit, -8.5f * scaleUnit)
                drawPath(
                    path = smile,
                    color = cache.mouthDark,
                    style = Stroke(width = 1.1f * scaleUnit, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Top Fluffy Curl Clusters
                val curlCenterY = (-29f + hairLagY * 0.5f) * scaleUnit
                val curlOffsets = listOf(-8.5f to -2.2f, -2.5f to -4.8f, 4.2f to -4.2f, 9.5f to -1.8f)
                for ((cx, cy) in curlOffsets) {
                    val r = 5.6f * scaleUnit
                    val pos = Offset((cx + hairLagX * 0.4f) * scaleUnit, curlCenterY + cy * scaleUnit)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(cache.hairSheen, cache.hairHighlight, cache.hairBase),
                            center = Offset(pos.x - r * 0.25f, pos.y - r * 0.25f),
                            radius = r * 1.1f
                        ),
                        radius = r,
                        center = pos
                    )
                }
            }
        }
    }

    fun drawPhysicalObjects(
        drawScope: DrawScope,
        objects: List<PhysicalObject>
    ) {
        if (objects.isEmpty()) return
        val cache = resourceManager.pixarCache
        drawScope.apply {
            for (obj in objects) {
                val cx = obj.x
                val cy = obj.y - obj.height * 0.5f
                drawOval(
                    color = Color.Black.copy(alpha = 0.22f),
                    topLeft = Offset(cx - obj.width * 0.46f, obj.y - 3.5f),
                    size = Size(obj.width * 0.92f, 5.5f)
                )
                when (obj.type) {
                    PhysicalObjectType.BOUNCING_BALL -> {
                        val r = minOf(obj.width, obj.height) * 0.5f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFFDA4AF), resourceManager.accentColor, Color(0xFF9D174D)),
                                center = Offset(cx - r * 0.32f, cy - r * 0.34f),
                                radius = r * 1.35f
                            ),
                            radius = r,
                            center = Offset(cx, cy)
                        )
                        val spinRad = obj.rotationDeg * (kotlin.math.PI.toFloat() / 180f)
                        val seamScaleX = kotlin.math.cos(spinRad)
                        val p = cache.highlightArcPath
                        p.reset()
                        p.moveTo(cx, cy - r * 0.96f)
                        p.quadraticTo(cx + seamScaleX * r * 0.95f, cy, cx, cy + r * 0.96f)
                        drawPath(
                            path = p,
                            color = Color(0xFF38BDF8).copy(alpha = 0.72f),
                            style = Stroke(width = (r * 0.16f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.65f),
                            radius = r * 0.22f,
                            center = Offset(cx - r * 0.35f, cy - r * 0.38f)
                        )
                    }
                    PhysicalObjectType.SMALL_PILLOW, PhysicalObjectType.SOFT_CUSHION -> {
                        withTransform({
                            rotate(obj.rotationDeg * 0.28f, pivot = Offset(cx, cy))
                        }) {
                            val left = obj.x - obj.width * 0.5f
                            val top = obj.y - obj.height
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color(0xFFC4B5FD), Color(0xFF8B5CF6), Color(0xFF5B21B6)),
                                    startY = top,
                                    endY = obj.y
                                ),
                                topLeft = Offset(left, top),
                                size = Size(obj.width, obj.height),
                                cornerRadius = CornerRadius(obj.height * 0.44f, obj.height * 0.44f)
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.28f),
                                topLeft = Offset(left + obj.width * 0.14f, top + obj.height * 0.16f),
                                size = Size(obj.width * 0.72f, obj.height * 0.28f),
                                cornerRadius = CornerRadius(obj.height * 0.2f, obj.height * 0.2f)
                            )
                            // Center tufted 3D cushion button dimple
                            drawCircle(
                                color = Color(0xFF4C1D95).copy(alpha = 0.45f),
                                radius = minOf(obj.width, obj.height) * 0.11f,
                                center = Offset(cx, cy)
                            )
                        }
                    }
                    PhysicalObjectType.DESK_BLOCK -> {
                        // Rotating 3D isometric/perspective cube with shaded top, left, and front faces
                        val hs = minOf(obj.width, obj.height) * 0.44f
                        val yaw = (26f + obj.rotationDeg) * (kotlin.math.PI.toFloat() / 180f)
                        val cyaw = kotlin.math.cos(yaw)
                        val syaw = kotlin.math.sin(yaw)
                        val tiltY = 0.34f
                        val path = cache.hoodieBodyPath

                        // Top bright face
                        val topY = cy - hs * 0.85f
                        val fx = cyaw * hs; val fz = syaw * hs
                        val rx = -syaw * hs; val rz = cyaw * hs
                        path.reset()
                        path.moveTo(cx - fx - rx, topY + (fz + rz) * tiltY)
                        path.lineTo(cx + fx - rx, topY + (-fz + rz) * tiltY)
                        path.lineTo(cx + fx + rx, topY + (-fz - rz) * tiltY)
                        path.lineTo(cx - fx + rx, topY + (fz - rz) * tiltY)
                        path.close()
                        drawPath(path = path, color = Color(0xFF475569))

                        // Visible vertical side faces
                        val botY = cy + hs * 0.85f
                        val p0x = cx - fx - rx; val p0y = topY + (fz + rz) * tiltY
                        val p1x = cx + fx - rx; val p1y = topY + (-fz + rz) * tiltY
                        val p2x = cx + fx + rx; val p2y = topY + (-fz - rz) * tiltY
                        val p3x = cx - fx + rx; val p3y = topY + (fz - rz) * tiltY

                        if ((p1y - p0y) * 0f + (p1x - p0x) > 0f) {
                            path.reset()
                            path.moveTo(p0x, p0y); path.lineTo(p1x, p1y)
                            path.lineTo(p1x, p1y + (botY - topY)); path.lineTo(p0x, p0y + (botY - topY))
                            path.close()
                            drawPath(path = path, color = Color(0xFF334155))
                        }
                        if ((p2x - p1x) > 0f) {
                            path.reset()
                            path.moveTo(p1x, p1y); path.lineTo(p2x, p2y)
                            path.lineTo(p2x, p2y + (botY - topY)); path.lineTo(p1x, p1y + (botY - topY))
                            path.close()
                            drawPath(path = path, color = Color(0xFF1E293B))
                        }
                        if ((p3x - p2x) > 0f) {
                            path.reset()
                            path.moveTo(p2x, p2y); path.lineTo(p3x, p3y)
                            path.lineTo(p3x, p3y + (botY - topY)); path.lineTo(p2x, p2y + (botY - topY))
                            path.close()
                            drawPath(path = path, color = Color(0xFF283548))
                        }
                        if ((p0x - p3x) > 0f) {
                            path.reset()
                            path.moveTo(p3x, p3y); path.lineTo(p0x, p0y)
                            path.lineTo(p0x, p0y + (botY - topY)); path.lineTo(p3x, p3y + (botY - topY))
                            path.close()
                            drawPath(path = path, color = Color(0xFF1A2233))
                        }
                    }
                }
            }
        }
    }
}

class RenderingEngineSystem(
    val scheduler: FrameScheduler = FrameScheduler(),
    val resourceManager: ResourceManager = ResourceManager(),
    val renderer: CharacterRenderer = CharacterRenderer(resourceManager),
    onPause: () -> Unit = {},
    onResume: () -> Unit = {}
) {
    val lifecycleHandler: LifecycleHandler = LifecycleHandler(onPause, onResume)
}
