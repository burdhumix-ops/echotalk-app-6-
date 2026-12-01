package co.znxdnd.echotalk.companion.renderer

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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.LimbRigPose
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared pre-allocated palette & reusable vector Path buffers so frame-rate Pixar-style
 * rendering creates zero per-frame heap allocations inside Compose DrawScope.
 */
internal class CharacterDrawCache {
    val mouthPath = Path()
    val browPath = Path()
    val hoodieBodyPath = Path()
    val hoodCollarPath = Path()
    val pocketPath = Path()
    val cordPath = Path()
    val headPath = Path()
    val earPath = Path()
    val limbPath = Path()
    val sneakerPath = Path()
    val solePath = Path()
    val handPath = Path()
    val fingerPath = Path()
    val eyelashPath = Path()
    val highlightArcPath = Path()
    val eyeClipPath = Path()
    val lipPath = Path()

    // Warm subsurface Pixar-inspired Chibi skin tones
    val skinSpec = Color(0xFFFFF4EC)
    val skinLight = Color(0xFFFFE2CF)
    val skinMid = Color(0xFFF5BF9F)
    val skinShadow = Color(0xFFD69072)
    val skinDeepAO = Color(0xFFB56B52)
    val earSubsurface = Color(0xFFF49884)
    val rimCool = Color(0xFF93C5FD)

    // Warm chestnut tousled hair palette
    val hairSheen = Color(0xFF926247)
    val hairHighlight = Color(0xFF6E442E)
    val hairBase = Color(0xFF3E2418)
    val hairDeep = Color(0xFF22120C)
    val hairOutline = Color(0xFF140905)

    // Oversized Hoodie & Knitwear
    val hoodieSpec = Color(0xFF3B4664)
    val hoodieLight = Color(0xFF2D354C)
    val hoodieBase = Color(0xFF1C2233)
    val hoodieDeep = Color(0xFF101420)
    val hoodieHem = Color(0xFF151A28)
    val hoodieCord = Color(0xFFE8EEF5)

    // Tapered Joggers
    val pantsHighlight = Color(0xFF34405B)
    val pantsBase = Color(0xFF242D41)
    val pantsDeep = Color(0xFF141A29)

    // Sculpted 3D Sneakers
    val sneakerHighlight = Color(0xFF2E3852)
    val sneakerUpper = Color(0xFF1C2336)
    val sneakerDeep = Color(0xFF101421)
    val sneakerSole = Color(0xFFF8FAFC)
    val sneakerSoleShade = Color(0xFFCBD5E1)
    val sneakerAccent = Color(0xFFE85D9E) // EchoTalk Rose Accent
    val accentCyan = Color(0xFF38BDF8)

    // Soulful Warm Chestnut-Brown Eyes & Sculpted Mouth
    val eyeWhite = Color(0xFFFCFDFE)
    val eyeUpperShade = Color(0xFFDCE3EE)
    val irisLimbal = Color(0xFF1E1008)
    val irisDark = Color(0xFF3E1F0D)
    val irisWarm = Color(0xFF6E3B1B)
    val irisBounce = Color(0xFF9C5C2D)
    val blushPink = Color(0xFFF48980)
    val lipUpper = Color(0xFFD68572)
    val lipLower = Color(0xFFE59D8A)
    val lipShadow = Color(0xFF9E5A4C)
    val mouthDark = Color(0xFF471E22)
    val tonguePink = Color(0xFFFB7185)
    val toothWhite = Color(0xFFFFF8F6)

    // Pre-allocated color stop lists reused across frames (zero DrawScope heap churn)
    val hoodieColors = listOf(hoodieSpec, hoodieLight, hoodieBase, hoodieDeep)
    val hoodieBackColors = listOf(hoodieLight, hoodieBase, hoodieDeep)
    val collarColors = listOf(hoodieSpec, hoodieBase, hoodieDeep)
    val skinHeadColors = listOf(skinSpec, skinLight, skinMid, skinShadow)
    val skinEarColors = listOf(skinLight, skinMid, skinShadow)
    val neckColors = listOf(skinDeepAO, skinShadow, skinMid)
    val pantsColors = listOf(pantsHighlight, pantsBase, pantsDeep)
    val pantsLowerColors = listOf(pantsBase, pantsDeep)
    val hairBackColors = listOf(hairHighlight, hairBase, hairDeep)
    val hairFrontColors = listOf(hairSheen, hairHighlight, hairBase, hairDeep)
    val sneakerColors = listOf(sneakerHighlight, sneakerUpper, sneakerDeep)
    val soleColors = listOf(sneakerSole, sneakerSoleShade)
    val eyeScleraColors = listOf(eyeUpperShade, eyeWhite, eyeWhite)
    val irisColors = listOf(irisDark, irisWarm, irisBounce)
    val sleeveForearmColors = listOf(hoodieLight.copy(alpha = 0.85f), hoodieBase, hoodieDeep)
    val tongueColors = listOf(tonguePink, mouthDark.copy(alpha = 0.75f))
    val blushCenterColor = blushPink.copy(alpha = 0.36f)
    val blushEdgeColor = blushPink.copy(alpha = 0f)
    val blushColors = listOf(blushCenterColor, blushEdgeColor)
    val fingerKnuckleOffsets = floatArrayOf(1.95f, 0.68f, -0.62f, -1.85f)
    val fingerLengthsU = floatArrayOf(3.15f, 3.55f, 3.20f, 2.55f)
    val fingerRadiiU = floatArrayOf(0.66f, 0.68f, 0.64f, 0.56f)
    val fingerFanDegs = floatArrayOf(15f, 4.5f, -6.0f, -17f)
    val waveformRatios = floatArrayOf(0.45f, 1.0f, 0.68f, 0.85f)

    // Sculpted eye lid shading & warm lip tints
    val eyeLidShadow = Color(0x581C100B)
    val irisGoldRing = Color(0xFFA86532)
    val waterlinePink = Color(0xFFEDA894)
    val mouthInteriorDeep = Color(0xFF280D11)

    // Pre-allocated true 3D triangle mesh scratch buffers (zero heap allocations per frame)
    val mesh3D = Mesh3DBuffer()
    val fxParticles = CompanionFxParticlePool()
    val androidPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    var lastRenderNanos: Long = 0L
}

internal class Mesh3DBuffer {
    companion object {
        const val MAX_VERTS = 8192
        const val MAX_TRIS = 12288
        const val MAX_SLICE_INDICES = MAX_TRIS * 3

        const val LAYER_BODY = 0
        const val LAYER_HEAD_BASE = 1
        const val LAYER_NOSE = 2
        const val LAYER_FRONT_HAIR = 3

        const val MASK_BODY = 1 shl LAYER_BODY
        const val MASK_HEAD_BASE = 1 shl LAYER_HEAD_BASE
        const val MASK_NOSE = 1 shl LAYER_NOSE
        const val MASK_FRONT_HAIR = 1 shl LAYER_FRONT_HAIR
        const val MASK_ALL = MASK_BODY or MASK_HEAD_BASE or MASK_NOSE or MASK_FRONT_HAIR
    }

    var vertCount = 0
    var triCount = 0
    var visibleTriCount = 0

    // Projected screen positions (x0, y0, x1, y1, ...)
    val screenXY = FloatArray(MAX_VERTS * 2)
    val depthZ = FloatArray(MAX_VERTS)
    val vertColors = IntArray(MAX_VERTS)

    // Raw triangles (indices into vertex pool + semantic layer)
    val triV0 = IntArray(MAX_TRIS)
    val triV1 = IntArray(MAX_TRIS)
    val triV2 = IntArray(MAX_TRIS)
    val triLayer = IntArray(MAX_TRIS)
    val triDepth = FloatArray(MAX_TRIS)
    val visibleOrder = IntArray(MAX_TRIS)
    val triFlushed = BooleanArray(MAX_TRIS)
    val sortedIndices = ShortArray(MAX_SLICE_INDICES)

    fun reset() {
        vertCount = 0
        triCount = 0
        visibleTriCount = 0
    }
}

internal class CompanionFxParticlePool {
    companion object {
        const val MAX_PARTICLES = 36
        const val KIND_SPARKLE = 0
        const val KIND_HEART = 1
        const val KIND_DUST = 2
        const val KIND_NOTE = 3
        const val KIND_SLEEP_ORB = 4
        const val KIND_STREAK = 5
    }

    private val active = BooleanArray(MAX_PARTICLES)
    private val px = FloatArray(MAX_PARTICLES)
    private val py = FloatArray(MAX_PARTICLES)
    private val vx = FloatArray(MAX_PARTICLES)
    private val vy = FloatArray(MAX_PARTICLES)
    private val life = FloatArray(MAX_PARTICLES)
    private val maxLife = FloatArray(MAX_PARTICLES)
    private val sizeU = FloatArray(MAX_PARTICLES)
    private val kind = IntArray(MAX_PARTICLES)
    private var cursor = 0
    private var stepSeq = 0
    private var lastDustCooldown = 0f
    private var lastSparkCooldown = 0f
    private var lastHeartCooldown = 0f
    private var lastNoteCooldown = 0f
    private var lastSleepCooldown = 0f

    private fun spawn(x: Float, y: Float, dx: Float, dy: Float, dur: Float, s: Float, k: Int) {
        val idx = cursor
        cursor = (cursor + 1) % MAX_PARTICLES
        active[idx] = true
        px[idx] = x
        py[idx] = y
        vx[idx] = dx
        vy[idx] = dy
        life[idx] = 0f
        maxLife[idx] = dur
        sizeU[idx] = s
        kind[idx] = k
    }

    fun stepAndEmit(
        dtSec: Float,
        footX: Float,
        footY: Float,
        headX: Float,
        headY: Float,
        u: Float,
        pose: CharacterRigPose
    ) {
        val dt = dtSec.coerceIn(0.001f, 0.045f)
        lastDustCooldown = (lastDustCooldown - dt).coerceAtLeast(0f)
        lastSparkCooldown = (lastSparkCooldown - dt).coerceAtLeast(0f)
        lastHeartCooldown = (lastHeartCooldown - dt).coerceAtLeast(0f)
        lastNoteCooldown = (lastNoteCooldown - dt).coerceAtLeast(0f)
        lastSleepCooldown = (lastSleepCooldown - dt).coerceAtLeast(0f)

        for (i in 0 until MAX_PARTICLES) {
            if (!active[i]) continue
            life[i] += dt
            if (life[i] >= maxLife[i]) {
                active[i] = false
                continue
            }
            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            vy[i] -= if (kind[i] == KIND_DUST) 10f * dt else 4f * dt
        }

        stepSeq++
        val pseudo = ((stepSeq * 73) % 100) / 100f - 0.5f

        if (pose.landingImpactKick > 0.45f && lastDustCooldown <= 0f) {
            lastDustCooldown = 0.24f
            spawn(footX - 6f * u, footY - 1f * u, -24f * u, -12f * u, 0.45f, 3.2f, KIND_DUST)
            spawn(footX + 6f * u, footY - 1f * u, 24f * u, -12f * u, 0.45f, 3.2f, KIND_DUST)
        } else if (pose.speedMagnitudePx > 140f && lastDustCooldown <= 0f) {
            lastDustCooldown = 0.16f
            spawn(footX + pseudo * 10f * u, footY - 2f * u, -pose.torsoTwistX * 18f * u, -14f * u, 0.36f, 2.2f, KIND_STREAK)
        }

        if (pose.excitementSparkleIntensity > 0.28f && lastSparkCooldown <= 0f) {
            lastSparkCooldown = 0.18f
            spawn(
                headX + pseudo * 36f * u,
                headY - 12f * u + (pseudo * 10f * u),
                pseudo * 20f * u,
                -22f * u,
                0.75f,
                2.8f,
                KIND_SPARKLE
            )
        }

        if (pose.heartCueIntensity > 0.28f && lastHeartCooldown <= 0f) {
            lastHeartCooldown = 0.24f
            spawn(headX + pseudo * 24f * u, headY - 16f * u, pseudo * 12f * u, -26f * u, 0.90f, 3.2f, KIND_HEART)
        }

        if (pose.musicCueIntensity > 0.35f && lastNoteCooldown <= 0f) {
            lastNoteCooldown = 0.36f
            spawn(headX + (if (stepSeq % 2 == 0) 20f else -20f) * u, headY - 10f * u, pseudo * 10f * u, -24f * u, 1.05f, 3.4f, KIND_NOTE)
        }

        if (pose.sleepCueIntensity > 0.32f && lastSleepCooldown <= 0f) {
            lastSleepCooldown = 0.55f
            spawn(headX + 18f * u, headY - 14f * u, 8f * u, -18f * u, 1.35f, 2.6f, KIND_SLEEP_ORB)
        }
    }

    fun draw(drawScope: DrawScope, u: Float, cache: CharacterDrawCache) {
        for (i in 0 until MAX_PARTICLES) {
            if (!active[i]) continue
            val t = (life[i] / maxLife[i]).coerceIn(0f, 1f)
            val alpha = (sin(t * PI.toFloat())).coerceIn(0f, 1f)
            val r = sizeU[i] * u * (0.7f + 0.5f * t)
            val x = px[i]
            val y = py[i]
            when (kind[i]) {
                KIND_SPARKLE -> {
                    val c = if (i % 2 == 0) Color(0xFFFBBF24).copy(alpha = alpha) else cache.accentCyan.copy(alpha = alpha)
                    drawScope.drawLine(c, Offset(x - r, y), Offset(x + r, y), strokeWidth = r * 0.34f, cap = StrokeCap.Round)
                    drawScope.drawLine(c, Offset(x, y - r), Offset(x, y + r), strokeWidth = r * 0.34f, cap = StrokeCap.Round)
                }
                KIND_HEART -> {
                    val c = cache.sneakerAccent.copy(alpha = alpha * 0.92f)
                    drawScope.drawCircle(c, radius = r * 0.48f, center = Offset(x - r * 0.36f, y - r * 0.2f))
                    drawScope.drawCircle(c, radius = r * 0.48f, center = Offset(x + r * 0.36f, y - r * 0.2f))
                    val p = cache.highlightArcPath
                    p.reset()
                    p.moveTo(x - r * 0.82f, y - r * 0.05f)
                    p.lineTo(x, y + r * 0.85f)
                    p.lineTo(x + r * 0.82f, y - r * 0.05f)
                    p.close()
                    drawScope.drawPath(p, color = c)
                }
                KIND_DUST -> {
                    drawScope.drawCircle(Color(0xFFE2E8F0).copy(alpha = alpha * 0.48f), radius = r, center = Offset(x, y))
                }
                KIND_STREAK -> {
                    drawScope.drawLine(
                        cache.accentCyan.copy(alpha = alpha * 0.65f),
                        Offset(x - r * 2.2f, y),
                        Offset(x + r * 2.2f, y),
                        strokeWidth = (r * 0.42f).coerceAtLeast(1f),
                        cap = StrokeCap.Round
                    )
                }
                KIND_NOTE -> {
                    val c = cache.accentCyan.copy(alpha = alpha)
                    drawScope.drawCircle(c, radius = r * 0.44f, center = Offset(x, y + r * 0.55f))
                    drawScope.drawLine(c, Offset(x + r * 0.38f, y + r * 0.55f), Offset(x + r * 0.38f, y - r * 0.75f), strokeWidth = r * 0.25f, cap = StrokeCap.Round)
                    drawScope.drawLine(c, Offset(x + r * 0.38f, y - r * 0.75f), Offset(x + r * 0.95f, y - r * 0.42f), strokeWidth = r * 0.32f, cap = StrokeCap.Round)
                }
                KIND_SLEEP_ORB -> {
                    drawScope.drawCircle(cache.accentCyan.copy(alpha = alpha * 0.65f), radius = r * 0.75f, center = Offset(x, y))
                }
            }
        }
    }
}

internal fun DrawScope.drawPixarLegAndSneaker(
    leg: LimbRigPose,
    isLeft: Boolean,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val side = if (isLeft) -1f else 1f
    val hipPivot = Offset(side * 6.0f * u, (0.8f + leg.liftY) * u)

    withTransform({
        translate(left = hipPivot.x, top = hipPivot.y)
        rotate(degrees = leg.hipDeg, pivot = Offset.Zero)
    }) {
        // Tapered upper trouser thigh silhouette (replaces box drawRoundRect)
        val upper = cache.limbPath
        upper.reset()
        upper.moveTo(-4.6f * u, -0.5f * u)
        upper.cubicTo(-4.9f * u, 4.5f * u, -4.4f * u, 9.5f * u, -3.7f * u, 12.2f * u)
        upper.quadraticTo(0f, 13.0f * u, 3.7f * u, 12.2f * u)
        upper.cubicTo(4.4f * u, 9.5f * u, 4.9f * u, 4.5f * u, 4.6f * u, -0.5f * u)
        upper.quadraticTo(0f, -2.0f * u, -4.6f * u, -0.5f * u)
        upper.close()

        drawPath(
            path = upper,
            brush = Brush.horizontalGradient(
                colors = cache.pantsColors,
                startX = -4.6f * u,
                endX = 4.6f * u
            )
        )

        // Knee joint -> Tapered Lower Cuff & Stylized 3D Sneaker
        val kneePivot = Offset(0f, 11.2f * u)
        withTransform({
            translate(left = kneePivot.x, top = kneePivot.y)
            rotate(degrees = if (isLeft) leg.kneeDeg else -leg.kneeDeg, pivot = Offset.Zero)
        }) {
            val lower = cache.limbPath
            lower.reset()
            lower.moveTo(-3.8f * u, -0.5f * u)
            lower.cubicTo(-4.0f * u, 3.2f * u, -3.5f * u, 6.2f * u, -3.0f * u, 8.2f * u)
            lower.quadraticTo(0f, 9.0f * u, 3.0f * u, 8.2f * u)
            lower.cubicTo(3.5f * u, 6.2f * u, 4.0f * u, 3.2f * u, 3.8f * u, -0.5f * u)
            lower.quadraticTo(0f, -1.5f * u, -3.8f * u, -0.5f * u)
            lower.close()

            drawPath(
                path = lower,
                brush = Brush.horizontalGradient(
                    colors = cache.pantsLowerColors,
                    startX = -3.8f * u,
                    endX = 3.8f * u
                )
            )
            // Tapered jogger ankle rib band
            drawRoundRect(
                color = cache.hoodieDeep,
                topLeft = Offset(-3.2f * u, 6.4f * u),
                size = Size(6.4f * u, 2.0f * u),
                cornerRadius = CornerRadius(1.0f * u)
            )

            // Stylized Sculpted Chibi Sneaker
            val anklePivot = Offset(0f, 8.6f * u)
            withTransform({
                translate(left = anklePivot.x, top = anklePivot.y)
                rotate(degrees = leg.extremityDeg, pivot = Offset.Zero)
            }) {
                // Curved upper sneaker profile (heel counter -> collar -> arched tongue -> rounded toe box)
                val shoe = cache.sneakerPath
                shoe.reset()
                shoe.moveTo(-4.8f * u, 2.5f * u)
                shoe.cubicTo(-5.3f * u, 0.2f * u, -4.8f * u, -1.8f * u, -2.5f * u, -1.9f * u)
                shoe.quadraticTo(-0.2f * u, -2.6f * u, 1.8f * u, -1.8f * u) // raised tongue crest
                shoe.cubicTo(4.6f * u, -1.4f * u, 6.8f * u, -0.2f * u, 6.7f * u, 2.5f * u) // sculpted toe box
                shoe.close()

                drawPath(
                    path = shoe,
                    brush = Brush.verticalGradient(
                        colors = cache.sneakerColors,
                        startY = -2.4f * u,
                        endY = 2.6f * u
                    )
                )

                // Sculpted chunky rocker outsole with curved toe bumper
                val sole = cache.solePath
                sole.reset()
                sole.moveTo(-5.2f * u, 2.1f * u)
                sole.quadraticTo(0.8f * u, 2.3f * u, 7.0f * u, 1.8f * u)
                sole.cubicTo(7.3f * u, 3.2f * u, 6.8f * u, 4.5f * u, 5.2f * u, 4.6f * u)
                sole.quadraticTo(0.5f * u, 5.0f * u, -4.4f * u, 4.6f * u)
                sole.cubicTo(-5.4f * u, 4.4f * u, -5.5f * u, 3.1f * u, -5.2f * u, 2.1f * u)
                sole.close()

                drawPath(
                    path = sole,
                    brush = Brush.verticalGradient(
                        colors = cache.soleColors,
                        startY = 2.0f * u,
                        endY = 4.9f * u
                    )
                )

                // EchoTalk Curved Speed Swoosh Accent + Crisp Laces
                val swoosh = cache.highlightArcPath
                swoosh.reset()
                swoosh.moveTo(-3.6f * u, 1.2f * u)
                swoosh.quadraticTo(1.2f * u, 0.2f * u, 4.8f * u, 1.1f * u)
                drawPath(
                    path = swoosh,
                    color = if (isLeft) cache.sneakerAccent else cache.accentCyan,
                    style = Stroke(width = 1.25f * u, cap = StrokeCap.Round)
                )

                if (!isLite) {
                    // Two sculpted curved laces over tongue
                    drawLine(
                        color = cache.sneakerSole.copy(alpha = 0.92f),
                        start = Offset(-0.6f * u, -1.5f * u),
                        end = Offset(1.5f * u, -1.0f * u),
                        strokeWidth = 0.9f * u,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = cache.sneakerSole.copy(alpha = 0.92f),
                        start = Offset(0.9f * u, -1.0f * u),
                        end = Offset(2.8f * u, -0.4f * u),
                        strokeWidth = 0.9f * u,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawPixarArmAnd5FingerHand(
    arm: LimbRigPose,
    hand: HandRigPose,
    isLeft: Boolean,
    u: Float,
    shoulderOffsetY: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val side = if (isLeft) -1f else 1f
    val shoulderPivot = Offset(side * 12.2f * u, (-17.5f + shoulderOffsetY) * u)

    withTransform({
        translate(left = shoulderPivot.x, top = shoulderPivot.y)
        rotate(degrees = arm.upperDeg, pivot = Offset.Zero)
    }) {
        // Tapered contoured upper sleeve (shoulder cap flaring softly to gathered elbow drape)
        val upperSleeve = cache.limbPath
        upperSleeve.reset()
        upperSleeve.moveTo(-3.8f * u, -0.6f * u)
        upperSleeve.cubicTo(-4.3f * u, 3.2f * u, -4.1f * u, 7.6f * u, -3.5f * u, 10.2f * u)
        upperSleeve.quadraticTo(0f, 11.2f * u, 3.5f * u, 10.2f * u)
        upperSleeve.cubicTo(4.1f * u, 7.6f * u, 4.3f * u, 3.2f * u, 3.8f * u, -0.6f * u)
        upperSleeve.cubicTo(2.4f * u, -3.4f * u, -2.4f * u, -3.4f * u, -3.8f * u, -0.6f * u)
        upperSleeve.close()

        drawPath(
            path = upperSleeve,
            brush = Brush.horizontalGradient(
                colors = cache.hoodieBackColors,
                startX = -4.2f * u,
                endX = 4.2f * u
            )
        )

        val elbowPivot = Offset(0f, 9.6f * u)
        withTransform({
            translate(left = elbowPivot.x, top = elbowPivot.y)
            rotate(degrees = arm.lowerDeg, pivot = Offset.Zero)
        }) {
            // Contoured gathered forearm sleeve widening nicely above knit cuff
            val forearm = cache.limbPath
            forearm.reset()
            forearm.moveTo(-3.6f * u, -0.5f * u)
            forearm.cubicTo(-4.0f * u, 2.6f * u, -4.1f * u, 5.4f * u, -3.3f * u, 7.2f * u)
            forearm.quadraticTo(0f, 8.0f * u, 3.3f * u, 7.2f * u)
            forearm.cubicTo(4.1f * u, 5.4f * u, 4.0f * u, 2.6f * u, 3.6f * u, -0.5f * u)
            forearm.quadraticTo(0f, -1.6f * u, -3.6f * u, -0.5f * u)
            forearm.close()

            drawPath(
                path = forearm,
                brush = Brush.horizontalGradient(
                    colors = cache.sleeveForearmColors,
                    startX = -4.0f * u,
                    endX = 4.0f * u
                )
            )
            // Soft ribbed cuff band + dark sleeve rim opening
            drawRoundRect(
                color = cache.hoodieDeep,
                topLeft = Offset(-3.3f * u, 5.9f * u),
                size = Size(6.6f * u, 2.2f * u),
                cornerRadius = CornerRadius(1.2f * u)
            )

            // Articulated 5-Finger Pixar Hand at Wrist
            val wristPivot = Offset(0f, 8.7f * u)
            withTransform({
                translate(left = wristPivot.x, top = wristPivot.y)
                rotate(degrees = arm.extremityDeg, pivot = Offset.Zero)
            }) {
                drawArticulated5FingerHand(
                    hand = hand,
                    isLeft = isLeft,
                    u = u,
                    cache = cache,
                    isLite = isLite
                )
            }
        }
    }
}

/**
 * Renders an expressive sculpted 5-finger hand (anatomical palm + opposable thumb + index, middle,
 * ring, and pinky fingers with 2-segment flexion) responding smoothly to Open, Closed Fist,
 * Grab, Wave, and Relaxed poses.
 */
internal fun DrawScope.drawArticulated5FingerHand(
    hand: HandRigPose,
    isLeft: Boolean,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    // Inner thumb side (+1 for left arm, -1 for right arm) so thumb opposes naturally toward center/UI edges
    val thumbDir = if (isLeft) 1f else -1f
    val grab = hand.grabAmount.coerceIn(0f, 1f)
    val spread = hand.fingerSpread.coerceIn(0f, 1f)

    // 1. Draw back/tucked thumb behind palm when fist-closed? No, in closed fist thumb wraps OVER front!
    // When open/grabbing, thumb originates lower/side of palm.
    if (hand.thumbCurl < 0.55f) {
        drawThumbDigit(
            thumbDir = thumbDir,
            curl = hand.thumbCurl,
            grab = grab,
            u = u,
            cache = cache
        )
    }

    // 2. Sculpted anatomical rounded-trapezoid palm (wider across knuckles, tapered at wrist)
    val palmWidthScale = 0.92f + hand.openness * 0.14f
    val palm = cache.handPath
    palm.reset()
    palm.moveTo(-2.1f * u * palmWidthScale, -1.0f * u)
    palm.cubicTo(
        -3.2f * u * palmWidthScale, 0.2f * u,
        -3.3f * u * palmWidthScale, 2.1f * u,
        -2.7f * u * palmWidthScale, 3.0f * u
    )
    palm.quadraticTo(0f, 3.65f * u, 2.7f * u * palmWidthScale, 3.0f * u)
    palm.cubicTo(
        3.3f * u * palmWidthScale, 2.1f * u,
        3.2f * u * palmWidthScale, 0.2f * u,
        2.1f * u * palmWidthScale, -1.0f * u
    )
    palm.quadraticTo(0f, -1.6f * u, -2.1f * u * palmWidthScale, -1.0f * u)
    palm.close()

    drawPath(
        path = palm,
        brush = Brush.radialGradient(
            colors = cache.skinHeadColors,
            center = Offset(-0.6f * u, 0.6f * u),
            radius = 4.6f * u
        )
    )

    if (!isLite) {
        // Subtle warm palm center crease / depth shadow when slightly cupped or grabbing
        val cupAlpha = (0.14f + grab * 0.22f + (1f - hand.openness) * 0.12f).coerceIn(0f, 0.45f)
        drawOval(
            color = cache.skinShadow.copy(alpha = cupAlpha),
            topLeft = Offset(-1.5f * u, 0.5f * u),
            size = Size(3.0f * u, 1.9f * u)
        )
    }

    // 3. Draw all 4 fingers cleanly across the knuckle arch (zero array/heap allocation)
    for (idx in 0 until 4) {
        val rawOffset = cache.fingerKnuckleOffsets[idx] * thumbDir
        val baseX = rawOffset * palmWidthScale * u
        val baseY = (2.65f - kotlin.math.abs(rawOffset) * 0.14f) * u
        val totalLen = cache.fingerLengthsU[idx] * u
        val radius = cache.fingerRadiiU[idx] * u
        val fanDeg = (cache.fingerFanDegs[idx] * thumbDir) * (0.42f + spread * 0.85f)
        val curl = when (idx) {
            0 -> hand.indexCurl
            1 -> hand.middleCurl
            2 -> hand.ringCurl
            else -> hand.pinkyCurl
        }.coerceIn(0f, 1f)

        drawArticulatedFinger(
            knucklePos = Offset(baseX, baseY),
            fanAngleDeg = fanDeg,
            totalLength = totalLen,
            radius = radius,
            curl = curl,
            grab = grab,
            thumbDir = thumbDir,
            cache = cache
        )
    }

    // 4. In closed fist / heavy curl, thumb crosses firmly OVER front of curled index/middle fingers!
    if (hand.thumbCurl >= 0.55f) {
        drawThumbDigit(
            thumbDir = thumbDir,
            curl = hand.thumbCurl,
            grab = grab,
            u = u,
            cache = cache
        )
    }
}

private fun DrawScope.drawArticulatedFinger(
    knucklePos: Offset,
    fanAngleDeg: Float,
    totalLength: Float,
    radius: Float,
    curl: Float,
    grab: Float,
    thumbDir: Float,
    cache: CharacterDrawCache
) {
    // Curl foreshortens outward extension & bends distal segment inward toward palm/object edge
    val rad = fanAngleDeg * (PI.toFloat() / 180f)
    val dirX = sin(rad)
    val dirY = cos(rad)

    // When curl=0: extends full totalLength. When curl=1 (closed fist): tucks sharply back over palm.
    // When grab is high: forms a hooked C-clamp shape instead of tucking flat into palm.
    val extensionScale = (1f - curl * (0.72f - grab * 0.18f)).coerceIn(0.24f, 1f)
    val proxLen = totalLength * 0.56f * (0.65f + 0.35f * extensionScale)
    val distLen = totalLength * 0.44f * extensionScale

    val midPos = Offset(
        knucklePos.x + dirX * proxLen,
        knucklePos.y + dirY * proxLen - curl * totalLength * 0.18f
    )
    val hookBendX = if (grab > 0.25f) -thumbDir * grab * totalLength * 0.32f else -dirX * curl * totalLength * 0.12f
    val tipPos = if (curl > 0.78f && grab < 0.3f) {
        // Closed fist folds fingertips tucked neatly onto knuckle/palm ridge
        Offset(
            knucklePos.x + dirX * radius * 0.45f,
            knucklePos.y + totalLength * 0.14f
        )
    } else {
        Offset(
            midPos.x + dirX * distLen + hookBendX,
            midPos.y + dirY * distLen - curl * totalLength * 0.34f
        )
    }

    // Shadow border / occlusion between adjacent fingers
    drawLine(
        color = cache.skinShadow.copy(alpha = 0.85f),
        start = knucklePos,
        end = midPos,
        strokeWidth = radius * 2.15f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = cache.skinShadow.copy(alpha = 0.85f),
        start = midPos,
        end = tipPos,
        strokeWidth = radius * 1.95f,
        cap = StrokeCap.Round
    )

    // Proximal & distal phalanx skin fill
    drawLine(
        color = cache.skinMid,
        start = knucklePos,
        end = midPos,
        strokeWidth = radius * 1.85f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = cache.skinLight,
        start = midPos,
        end = tipPos,
        strokeWidth = radius * 1.68f,
        cap = StrokeCap.Round
    )
    // Soft knuckle / fingertip specular cushion
    drawCircle(
        color = cache.skinSpec.copy(alpha = 0.72f),
        radius = radius * 0.56f,
        center = Offset(tipPos.x - radius * 0.15f, tipPos.y - radius * 0.15f)
    )
}

private fun DrawScope.drawThumbDigit(
    thumbDir: Float,
    curl: Float,
    grab: Float,
    u: Float,
    cache: CharacterDrawCache
) {
    val base = Offset(thumbDir * 2.35f * u, 0.35f * u)
    val openOutX = thumbDir * (2.65f - curl * 2.25f) * u
    val openOutY = (0.95f + grab * 0.9f + curl * 0.75f) * u
    val mid = Offset(
        base.x + openOutX * 0.56f,
        base.y + openOutY * 0.45f
    )
    val tip = Offset(
        base.x + openOutX - curl * thumbDir * 1.55f * u,
        base.y + openOutY + (1f - curl) * 0.7f * u
    )
    val radius = 0.78f * u

    drawLine(
        color = cache.skinShadow.copy(alpha = 0.88f),
        start = base,
        end = mid,
        strokeWidth = radius * 2.12f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = cache.skinShadow.copy(alpha = 0.88f),
        start = mid,
        end = tip,
        strokeWidth = radius * 1.92f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = cache.skinMid,
        start = base,
        end = mid,
        strokeWidth = radius * 1.82f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = cache.skinLight,
        start = mid,
        end = tip,
        strokeWidth = radius * 1.66f,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = cache.skinSpec.copy(alpha = 0.75f),
        radius = radius * 0.52f,
        center = tip
    )
}

internal fun DrawScope.drawPixarFacialFeatures(
    pose: CharacterRigPose,
    headCenter: Offset,
    u: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val expr = pose.expression
    val faceX = headCenter.x + pose.headTurnRatio * 4.5f * u
    val faceY = headCenter.y + pose.headNodDeg * 0.42f * u

    // Soft Sculpted Rosy Cheek Subsurface Blush
    val rig = pose.facialRig
    val blushVal = rig?.cheek?.blush ?: expr.cheekBlush
    val blushAlpha = (0.18f + blushVal * 0.36f).coerceIn(0.14f, 0.56f)
    val eyeSpacingScale = rig?.geometry?.eyeSpacingScale ?: 1f
    val eyeScale = rig?.geometry?.eyeScale ?: 1f
    drawOval(
        color = cache.blushPink.copy(alpha = blushAlpha * 0.55f),
        topLeft = Offset(faceX - 16.0f * u, faceY + (2.0f - (rig?.cheek?.leftRaise ?: 0f) * 0.8f) * u),
        size = Size(8.8f * u, 4.6f * u)
    )
    drawOval(
        color = cache.blushPink.copy(alpha = blushAlpha * 0.55f),
        topLeft = Offset(faceX + 7.2f * u, faceY + (2.0f - (rig?.cheek?.rightRaise ?: 0f) * 0.8f) * u),
        size = Size(8.8f * u, 4.6f * u)
    )

    // Deep Layered Pixar Eyes (sclera clipping + upper-lid cast shadow + chestnut radial iris + catchlights)
    val lOpen = (rig?.eyelid?.effectiveLeftOpenness ?: (expr.leftEyeOpenness * (1f - pose.blinkClosure))).coerceIn(0f, 1.25f)
    val rOpen = (rig?.eyelid?.effectiveRightOpenness ?: (expr.rightEyeOpenness * (1f - pose.blinkClosure))).coerceIn(0f, 1.25f)
    val lSquint = rig?.eyelid?.leftLowerRaise ?: expr.eyeSquint
    val rSquint = rig?.eyelid?.rightLowerRaise ?: expr.eyeSquint
    val lHappyArc = rig?.eyelid?.leftHappyArc ?: (if (expr.mouthCurve > 0.72f && expr.eyeSquint > 0.45f) expr.eyeSquint else 0f)
    val rHappyArc = rig?.eyelid?.rightHappyArc ?: lHappyArc
    val lookX = rig?.eye?.gazeX ?: pose.eyeLookX
    val lookY = rig?.eye?.gazeY ?: pose.eyeLookY
    val lBrowLift = rig?.eyebrow?.leftLift ?: expr.leftBrowLift
    val rBrowLift = rig?.eyebrow?.rightLift ?: expr.rightBrowLift
    val lBrowTilt = rig?.eyebrow?.leftTilt ?: expr.leftBrowTilt
    val rBrowTilt = rig?.eyebrow?.rightTilt ?: expr.rightBrowTilt
    val browThick = rig?.eyebrow?.thicknessScale ?: 1f
    val innerFurrow = rig?.eyebrow?.innerFurrow ?: (-(lBrowTilt + rBrowTilt) * 0.5f).coerceIn(0f, 1f)

    withTransform({ translate(left = faceX - 7.7f * eyeSpacingScale * u, top = faceY - 1.3f * u) }) {
        drawSculptedPixarEye(
            s = u * eyeScale,
            isLeft = true,
            openness = lOpen,
            squint = lSquint,
            happyArc = lHappyArc,
            browTilt = lBrowTilt,
            pupilScale = rig?.eye?.pupilScale ?: expr.pupilScale,
            lookX = lookX,
            lookY = lookY,
            sparkle = rig?.eye?.sparkle ?: expr.sparkleEyes,
            visZ = 1f,
            cache = cache,
            isLite = isLite
        )
    }
    withTransform({ translate(left = faceX + 7.7f * eyeSpacingScale * u, top = faceY - 1.3f * u) }) {
        drawSculptedPixarEye(
            s = u * eyeScale,
            isLeft = false,
            openness = rOpen,
            squint = rSquint,
            happyArc = rHappyArc,
            browTilt = rBrowTilt,
            pupilScale = rig?.eye?.pupilScale ?: expr.pupilScale,
            lookX = lookX,
            lookY = lookY,
            sparkle = rig?.eye?.sparkle ?: expr.sparkleEyes,
            visZ = 1f,
            cache = cache,
            isLite = isLite
        )
    }

    // Thick Tapered Organic Dark-Brown Eyebrows
    val browEyeClearance = (eyeScale - 1f).coerceAtLeast(0f) * 3.6f
    withTransform({ translate(left = faceX - 7.7f * eyeSpacingScale * u, top = faceY - (9.0f + browEyeClearance + lBrowLift * 2.4f) * u) }) {
        drawSculptedPixarBrow(
            s = u,
            tilt = lBrowTilt,
            lift = lBrowLift,
            innerFurrow = innerFurrow,
            thicknessScale = browThick,
            isLeft = true,
            cache = cache,
            isLite = isLite
        )
    }
    withTransform({ translate(left = faceX + 7.7f * eyeSpacingScale * u, top = faceY - (9.0f + browEyeClearance + rBrowLift * 2.4f) * u) }) {
        drawSculptedPixarBrow(
            s = u,
            tilt = rBrowTilt,
            lift = rBrowLift,
            innerFurrow = innerFurrow,
            thicknessScale = browThick,
            isLeft = false,
            cache = cache,
            isLite = isLite
        )
    }

    // Sculpted 3D Nose Bridge + Rounded Tip + Soft Underside Shadow
    drawOval(
        color = cache.skinShadow.copy(alpha = 0.62f),
        topLeft = Offset(faceX - 1.55f * u, faceY + 2.4f * u),
        size = Size(3.1f * u, 1.50f * u)
    )
    drawCircle(
        color = cache.skinSpec.copy(alpha = 0.85f),
        radius = 0.72f * u,
        center = Offset(faceX - 0.35f * u, faceY + 2.20f * u)
    )

    // Sculpted Mouth with Cupid's-Bow Upper Lip, Warm Lower Lip, Teeth & Tongue
    withTransform({ translate(left = faceX, top = faceY + 7.7f * u) }) {
        drawSculptedPixarMouth(
            s = u,
            expr = expr,
            mouthState = rig?.mouth,
            cache = cache,
            isLite = isLite
        )
    }
}

internal fun DrawScope.drawSculptedPixarEye(
    s: Float,
    isLeft: Boolean,
    openness: Float,
    squint: Float,
    happyArc: Float,
    browTilt: Float,
    pupilScale: Float,
    lookX: Float,
    lookY: Float,
    sparkle: Boolean,
    visZ: Float,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val eyeW = 6.95f * s
    val eyeH = (7.95f * openness.coerceIn(0.08f, 1.26f) * (1f - squint * 0.34f)).coerceAtLeast(0.95f * s)

    // Happy joyful crescent eyes (as seen in reference "Happy" & "Playful")
    if (openness < 0.22f || happyArc > 0.65f) {
        val isHappyCrescent = squint > 0.40f || happyArc > 0.45f
        val arcDir = if (isHappyCrescent) -2.15f * s else 1.55f * s
        if (!isLite && isHappyCrescent) {
            drawOval(
                color = cache.blushPink.copy(alpha = 0.20f),
                topLeft = Offset(-eyeW * 0.48f, 0.25f * s),
                size = Size(eyeW * 0.96f, 2.2f * s)
            )
        }
        val path = cache.eyelashPath
        path.reset()
        val tailOut = if (isLeft) -0.45f * s else 0.45f * s
        path.moveTo(-eyeW * 0.56f + tailOut, 0.38f * s)
        path.quadraticTo(0f, arcDir, eyeW * 0.56f + tailOut, 0.38f * s)
        drawPath(
            path = path,
            color = cache.hairDeep,
            style = Stroke(width = 1.95f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        if (!isLite && isHappyCrescent) {
            // Subtle outer corner happy lash flick
            val wingX = if (isLeft) -eyeW * 0.54f else eyeW * 0.54f
            val dir = if (isLeft) -1f else 1f
            drawLine(
                color = cache.hairDeep,
                start = Offset(wingX, 0.25f * s),
                end = Offset(wingX + dir * 0.78f * s, -0.35f * s),
                strokeWidth = 1.05f * s,
                cap = StrokeCap.Round
            )
        }
        return
    }

    // Soft eyelid crease fold above sclera
    if (!isLite) {
        val crease = cache.highlightArcPath
        crease.reset()
        crease.moveTo(-eyeW * 0.44f, -eyeH * 0.57f)
        crease.quadraticTo(0f, -eyeH * 0.72f, eyeW * 0.44f, -eyeH * 0.55f)
        drawPath(
            path = crease,
            color = cache.skinShadow.copy(alpha = 0.48f),
            style = Stroke(width = 0.72f * s, cap = StrokeCap.Round)
        )
    }

    // Compute expressive upper-lid slant from brow tilt (angry inner drop vs sad outer droop)
    val side = if (isLeft) -1f else 1f
    val lidSlant = (browTilt * 0.62f * s).coerceIn(-0.95f * s, 0.95f * s)
    val innerLidY = -eyeH * 0.30f - lidSlant
    val outerLidY = -eyeH * 0.30f + lidSlant
    val topControlY = -eyeH * 0.68f - lidSlant * 0.15f
    val halfW = eyeW * 0.5f

    val clip = cache.eyeClipPath
    clip.reset()
    clip.moveTo(-halfW, 0.04f * s)
    clip.cubicTo(
        -halfW * 0.84f, if (isLeft) outerLidY else innerLidY,
        -halfW * 0.35f, topControlY,
        0f, topControlY
    )
    clip.cubicTo(
        halfW * 0.35f, topControlY,
        halfW * 0.84f, if (isLeft) innerLidY else outerLidY,
        halfW, 0.04f * s
    )
    clip.cubicTo(
        halfW * 0.78f, eyeH * 0.56f,
        -halfW * 0.78f, eyeH * 0.56f,
        -halfW, 0.04f * s
    )
    clip.close()

    val gazeDx = (lookX.coerceIn(-1.1f, 1.1f) * 1.35f +
        if (visZ < 0.72f) (if (isLeft) 0.36f else -0.36f) * (1f - visZ) else 0f) * s
    val gazeDy = lookY.coerceIn(-1.0f, 1.0f) * 1.05f * s
    // Keep iris circular instead of squashing when eyelids narrow!
    val irisR = (2.92f * pupilScale.coerceIn(0.75f, 1.24f) * s)
    val irisCenter = Offset(gazeDx, gazeDy + (if (squint > 0.2f) -0.15f * s else 0f))

    clipPath(clip) {
        // 1. Sclera base with warm upper ambient shading
        drawRect(
            brush = Brush.verticalGradient(
                colors = cache.eyeScleraColors,
                startY = -eyeH * 0.55f,
                endY = eyeH * 0.55f
            ),
            topLeft = Offset(-halfW * 1.05f, -eyeH * 0.6f),
            size = Size(eyeW * 1.1f, eyeH * 1.2f)
        )

        // 2. Deep Chestnut-Amber Multi-Ring Iris
        drawCircle(color = cache.irisLimbal, radius = irisR, center = irisCenter)
        drawCircle(
            brush = Brush.radialGradient(
                colors = cache.irisColors,
                center = Offset(irisCenter.x + irisR * 0.12f, irisCenter.y + irisR * 0.34f),
                radius = irisR * 0.92f
            ),
            radius = irisR * 0.88f,
            center = irisCenter
        )
        if (!isLite) {
            // Subtle warm amber inner iris sheen ring
            drawCircle(
                color = cache.irisGoldRing.copy(alpha = 0.32f),
                radius = irisR * 0.66f,
                center = irisCenter,
                style = Stroke(width = irisR * 0.14f)
            )
        }
        // Deep pupil
        drawCircle(color = Color(0xFF090402), radius = irisR * 0.46f, center = irisCenter)

        // 3. Soft Upper Eyelid Cast Shadow across top of sclera + iris (true 3D socket depth)
        if (!isLite) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(cache.eyeLidShadow, Color.Transparent),
                    startY = -eyeH * 0.54f,
                    endY = -eyeH * 0.08f
                ),
                topLeft = Offset(-halfW * 1.05f, -eyeH * 0.58f),
                size = Size(eyeW * 1.1f, eyeH * 0.54f)
            )
        }

        // 4. Crisp Dual Cornea Catchlights (primary top-left + subtle lower-right bounce)
        drawCircle(
            color = Color.White,
            radius = (irisR * 0.34f).coerceAtLeast(0.72f * s),
            center = Offset(irisCenter.x - irisR * 0.32f, irisCenter.y - irisR * 0.34f)
        )
        drawCircle(
            color = Color.White.copy(alpha = if (sparkle) 0.92f else 0.60f),
            radius = (irisR * if (sparkle) 0.21f else 0.14f).coerceAtLeast(0.42f * s),
            center = Offset(irisCenter.x + irisR * 0.31f, irisCenter.y + irisR * 0.28f)
        )
    }

    // Warm Lower Waterline Rim + Optional Squint Under-Eye Crease
    if (!isLite) {
        val lower = cache.eyelashPath
        lower.reset()
        lower.moveTo(-halfW * 0.82f, eyeH * 0.40f)
        lower.quadraticTo(0f, eyeH * 0.58f, halfW * 0.82f, eyeH * 0.40f)
        drawPath(
            path = lower,
            color = cache.waterlinePink.copy(alpha = 0.62f),
            style = Stroke(width = 0.72f * s, cap = StrokeCap.Round)
        )
        if (squint > 0.24f) {
            lower.reset()
            lower.moveTo(-halfW * 0.65f, eyeH * 0.62f)
            lower.quadraticTo(0f, eyeH * 0.74f, halfW * 0.65f, eyeH * 0.62f)
            drawPath(
                path = lower,
                color = cache.skinShadow.copy(alpha = 0.42f),
                style = Stroke(width = 0.62f * s, cap = StrokeCap.Round)
            )
        }
    }

    // Thick Tapered Dark Upper Eyelash Curve + Subtle Outer Wing
    val lash = cache.eyelashPath
    lash.reset()
    val tailOut = side * 0.44f * s
    val startX = if (isLeft) -halfW * 1.06f + tailOut else -halfW * 1.02f
    val endX = if (isLeft) halfW * 1.02f else halfW * 1.06f + tailOut
    val startY = if (isLeft) -eyeH * 0.16f + lidSlant * 0.55f else -eyeH * 0.16f - lidSlant * 0.55f
    val endY = if (isLeft) -eyeH * 0.16f - lidSlant * 0.55f else -eyeH * 0.16f + lidSlant * 0.55f
    lash.moveTo(startX, startY)
    lash.quadraticTo(0f, topControlY * 0.96f, endX, endY)
    drawPath(
        path = lash,
        color = cache.hairDeep,
        style = Stroke(width = 1.68f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

internal fun DrawScope.drawSculptedPixarBrow(
    s: Float,
    tilt: Float,
    lift: Float,
    innerFurrow: Float,
    thicknessScale: Float = 1f,
    isLeft: Boolean,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val halfW = 3.72f * s
    val side = if (isLeft) -1f else 1f
    val innerX = -side * halfW * (1f - innerFurrow * 0.08f)
    val outerX = side * halfW
    val innerY = -tilt * 1.62f * s
    val outerY = tilt * 1.25f * s
    val archLift = (1.28f + lift.coerceAtLeast(0f) * 0.45f) * s
    val midX = side * halfW * 0.10f
    val midY = -archLift
    val thick = 1.08f * thicknessScale * s

    val p = cache.browPath
    p.reset()
    // Thick organic tapered brow silhouette matching reference Eye & Brow Area
    p.moveTo(innerX, innerY - thick * 0.98f)
    p.quadraticTo(midX, midY - thick * 0.88f, outerX, outerY - thick * 0.26f)
    p.quadraticTo(outerX + side * thick * 0.36f, outerY, outerX, outerY + thick * 0.26f)
    p.quadraticTo(midX, midY + thick * 0.56f, innerX, innerY + thick * 0.94f)
    p.quadraticTo(innerX - side * thick * 0.58f, innerY, innerX, innerY - thick * 0.98f)
    p.close()
    drawPath(path = p, color = cache.hairBase)

    if (!isLite) {
        // Subtle warm highlight ridge along upper eyebrow curve
        val sheen = cache.highlightArcPath
        sheen.reset()
        sheen.moveTo(innerX + side * 0.55f * s, innerY - thick * 0.62f)
        sheen.quadraticTo(midX, midY - thick * 0.56f, outerX - side * 0.65f * s, outerY - thick * 0.16f)
        drawPath(
            path = sheen,
            color = cache.hairHighlight.copy(alpha = 0.42f),
            style = Stroke(width = 0.52f * s, cap = StrokeCap.Round)
        )
        // Subtle inner glabella crease when brows are furrowed
        if (innerFurrow > 0.38f) {
            drawLine(
                color = cache.skinShadow.copy(alpha = (innerFurrow - 0.35f) * 0.72f),
                start = Offset(innerX - side * 0.45f * s, innerY - thick * 0.3f),
                end = Offset(innerX - side * 0.55f * s, innerY + thick * 1.15f),
                strokeWidth = 0.55f * s,
                cap = StrokeCap.Round
            )
        }
    }
}

internal fun DrawScope.drawSculptedPixarMouth(
    s: Float,
    expr: co.znxdnd.echotalk.companion.model.ExpressionProfile,
    mouthState: co.znxdnd.echotalk.companion.facial.MouthState?,
    cache: CharacterDrawCache,
    isLite: Boolean
) {
    val curve = mouthState?.smileCurve ?: expr.mouthCurve
    val open = mouthState?.jawOpen ?: expr.mouthOpen
    val width = mouthState?.widthScale ?: expr.mouthWidth
    val skew = mouthState?.skew ?: expr.mouthSkew
    val pout = mouthState?.lipPout ?: (if (curve < -0.25f && open < 0.2f) 0.5f else 0f)
    val lipFull = mouthState?.lipFullness ?: 1.0f

    val halfW = 4.25f * width * s
    val curveOffset = curve * 3.4f * s
    val openH = open * 4.5f * s
    val skewOffset = skew * 1.35f * s

    val mouthPath = cache.mouthPath
    mouthPath.reset()
    if (openH > 0.72f * s) {
        // Open mouth (Surprised O/D cavity, Happy/Laughing grin)
        mouthPath.moveTo(-halfW, 0f)
        mouthPath.quadraticTo(skewOffset, -curveOffset * 0.28f, halfW, 0f)
        mouthPath.cubicTo(
            halfW * 0.78f, openH + curveOffset * 0.85f,
            -halfW * 0.78f, openH + curveOffset * 0.85f,
            -halfW, 0f
        )
        mouthPath.close()
        drawPath(path = mouthPath, color = cache.mouthInteriorDeep)

        // Upper teeth row (shown on wide smiles AND subtly under top lip on Surprised Open Mouth)
        val showTeeth = (curve > 0.20f && openH > 1.20f * s) || openH > 2.20f * s
        if (showTeeth) {
            val teethH = if (curve > 0.20f) (openH * 0.30f).coerceAtMost(1.38f * s) else (openH * 0.18f).coerceAtMost(0.95f * s)
            drawRoundRect(
                color = cache.toothWhite,
                topLeft = Offset(-halfW * 0.56f, 0.10f * s),
                size = Size(halfW * 1.12f, teethH),
                cornerRadius = CornerRadius(0.55f * s)
            )
        }
        // Sculpted rosy tongue resting along lower oral cavity
        if (openH > 1.65f * s) {
            drawOval(
                brush = Brush.verticalGradient(
                    colors = cache.tongueColors,
                    startY = openH * 0.30f,
                    endY = openH * 0.88f
                ),
                topLeft = Offset(-halfW * 0.48f, openH * 0.38f),
                size = Size(halfW * 0.96f, openH * 0.45f)
            )
        }
        // Soft sculpted Cupid's-bow upper & lower lip border around open cavity
        if (!isLite) {
            drawOval(
                color = cache.lipLower.copy(alpha = 0.48f),
                topLeft = Offset(-halfW * 0.54f, openH * 0.82f + curveOffset * 0.45f),
                size = Size(halfW * 1.08f, 1.05f * lipFull * s)
            )
        }
        drawPath(
            path = mouthPath,
            color = cache.lipUpper.copy(alpha = 0.78f),
            style = Stroke(width = 0.78f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    } else {
        // Sculpted closed lips (Smile, Pout, Neutral) matching reference Mouth & Lips panels
        if (!isLite) {
            // Subtle Cupid's-bow upper lip cushion
            val upper = cache.lipPath
            upper.reset()
            upper.moveTo(-halfW * 0.72f, -skewOffset * 0.22f)
            upper.quadraticTo(-halfW * 0.25f, -1.05f * lipFull * s + curveOffset * 0.20f, 0f, -0.58f * lipFull * s + curveOffset * 0.25f)
            upper.quadraticTo(halfW * 0.25f, -1.05f * lipFull * s + curveOffset * 0.20f, halfW * 0.72f, skewOffset * 0.22f)
            upper.quadraticTo(skewOffset * 0.5f, curveOffset * 0.82f, -halfW * 0.72f, -skewOffset * 0.22f)
            upper.close()
            drawPath(path = upper, color = cache.lipUpper.copy(alpha = 0.42f + pout * 0.20f))

            // Pillowy warm-peach lower lip (extra full & central on Pout)
            val lipH = (0.98f + pout * 0.72f) * lipFull * s
            val lipW = halfW * (1.24f - pout * 0.22f)
            drawOval(
                color = cache.lipLower.copy(alpha = 0.58f + pout * 0.24f),
                topLeft = Offset(-lipW * 0.5f, curveOffset * 0.34f + 0.18f * s),
                size = Size(lipW, lipH * 1.28f)
            )
        }

        // Tapered mouth parting line
        mouthPath.moveTo(-halfW, -skewOffset * 0.34f)
        mouthPath.quadraticTo(skewOffset * 0.5f, curveOffset, halfW, skewOffset * 0.34f)
        drawPath(
            path = mouthPath,
            color = cache.mouthDark,
            style = Stroke(width = 1.38f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        if (!isLite) {
            // Subtle smile corner dimples when smiling
            if (curve > 0.32f) {
                val dimpleAlpha = ((curve - 0.32f) * 0.75f).coerceIn(0f, 0.45f)
                drawLine(
                    color = cache.skinShadow.copy(alpha = dimpleAlpha),
                    start = Offset(-halfW - 0.45f * s, -0.32f * s - skewOffset * 0.3f),
                    end = Offset(-halfW - 0.85f * s, 0.48f * s - skewOffset * 0.3f),
                    strokeWidth = 0.55f * s,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = cache.skinShadow.copy(alpha = dimpleAlpha),
                    start = Offset(halfW + 0.45f * s, -0.32f * s + skewOffset * 0.3f),
                    end = Offset(halfW + 0.85f * s, 0.48f * s + skewOffset * 0.3f),
                    strokeWidth = 0.55f * s,
                    cap = StrokeCap.Round
                )
            }
            // Under-lip chin dimple shadow
            drawOval(
                color = cache.skinShadow.copy(alpha = 0.44f + pout * 0.14f),
                topLeft = Offset(-1.55f * s, curveOffset * 0.48f + (1.42f + pout * 0.35f) * s),
                size = Size(3.1f * s, 0.84f * s)
            )
        }
    }
}
