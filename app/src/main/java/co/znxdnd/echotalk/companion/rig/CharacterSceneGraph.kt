package co.znxdnd.echotalk.companion.rig

import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.FacialRigState
import co.znxdnd.echotalk.companion.model.ExpressionProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Immutable 2D affine transform helper (rotation + uniform/non-uniform scale + translation)
 * used by the hierarchical character scene graph so parent rotations and translations
 * propagate cleanly to all descendant body parts, eyes, hair clusters, and accessories.
 */
data class RigTransform2D(
    val tx: Float = 0f,
    val ty: Float = 0f,
    val rotationDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f
) {
    fun transformPoint(localX: Float, localY: Float): Pair<Float, Float> {
        val sx = localX * scaleX
        val sy = localY * scaleY
        val rad = rotationDeg * (PI.toFloat() / 180f)
        val c = cos(rad)
        val s = sin(rad)
        return Pair(
            tx + (sx * c - sy * s),
            ty + (sx * s + sy * c)
        )
    }

    fun composeChild(child: RigTransform2D): RigTransform2D {
        val (worldX, worldY) = transformPoint(child.tx, child.ty)
        return RigTransform2D(
            tx = worldX,
            ty = worldY,
            rotationDeg = rotationDeg + child.rotationDeg,
            scaleX = scaleX * child.scaleX,
            scaleY = scaleY * child.scaleY
        )
    }

    companion object {
        val IDENTITY = RigTransform2D()
    }
}

/**
 * Articulated hair cluster coordinates + individual curl secondary offsets.
 * Separating curls into layered groups (back, top, left side, right side, front bangs)
 * allows organic delayed inertia while keeping the signature fluffy silhouette intact.
 */
data class HairRigPose(
    val backMassOffsetX: Float = 0f,
    val backMassOffsetY: Float = 0f,
    val backMassTiltDeg: Float = 0f,
    val topCurlsOffsetX: Float = 0f,
    val topCurlsOffsetY: Float = 0f,
    val topCurlsBounceScale: Float = 1f,
    val leftCurlsOffsetX: Float = 0f,
    val leftCurlsOffsetY: Float = 0f,
    val leftCurlsRotDeg: Float = 0f,
    val rightCurlsOffsetX: Float = 0f,
    val rightCurlsOffsetY: Float = 0f,
    val rightCurlsRotDeg: Float = 0f,
    val frontBangsOffsetX: Float = 0f,
    val frontBangsOffsetY: Float = 0f,
    val frontBangsTiltDeg: Float = 0f
)

/**
 * Articulated three-segment limb pose (shoulder/hip -> elbow/knee -> wrist/ankle).
 */
data class LimbRigPose(
    val upperDeg: Float = 0f,     // Shoulder or Hip angle
    val lowerDeg: Float = 0f,     // Elbow or Knee bend relative to upper segment
    val extremityDeg: Float = 0f, // Wrist/Hand or Ankle/Sneaker pitch
    val liftY: Float = 0f         // Local vertical lift for stepping/sitting
) {
    val hipDeg: Float get() = upperDeg
    val kneeDeg: Float get() = lowerDeg
    val ankleDeg: Float get() = extremityDeg
}

/**
 * Semantic hand posture presets for the articulated 5-finger companion hands.
 */
enum class HandPoseType {
    RELAXED,
    OPEN,
    CLOSED,
    GRAB,
    POINT,
    WAVE,
    PEACE
}

/**
 * Articulated 5-finger hand rig parameters driving palm facing, overall openness,
 * active edge/UI grab wrap, finger spread, and individual curl ratios for thumb + 4 fingers.
 */
data class HandRigPose(
    val poseType: HandPoseType = HandPoseType.RELAXED,
    val openness: Float = 0.72f,     // 0f = tight closed fist, 1f = wide open splayed hand
    val grabAmount: Float = 0f,      // 0f = normal curl, 1f = deep C-clamp grip onto objects/UI
    val thumbCurl: Float = 0.24f,    // 0f = extended, 1f = tucked over palm
    val indexCurl: Float = 0.16f,
    val middleCurl: Float = 0.22f,
    val ringCurl: Float = 0.30f,
    val pinkyCurl: Float = 0.38f,
    val fingerSpread: Float = 0.35f, // 0f = closed together, 1f = wide spread
    val palmFacing: Float = 0.22f    // -1f = back of hand, +1f = palm facing viewer
) {
    companion object {
        fun relaxed(breathWave: Float = 0f): HandRigPose = HandRigPose(
            poseType = HandPoseType.RELAXED,
            openness = (0.68f + breathWave * 0.06f).coerceIn(0f, 1f),
            grabAmount = 0.06f,
            thumbCurl = 0.24f,
            indexCurl = (0.16f - breathWave * 0.04f).coerceIn(0f, 1f),
            middleCurl = (0.22f - breathWave * 0.04f).coerceIn(0f, 1f),
            ringCurl = (0.30f - breathWave * 0.04f).coerceIn(0f, 1f),
            pinkyCurl = (0.38f - breathWave * 0.04f).coerceIn(0f, 1f),
            fingerSpread = 0.34f,
            palmFacing = 0.25f
        )

        fun open(spread: Float = 0.80f, palmFacing: Float = 0.82f): HandRigPose = HandRigPose(
            poseType = HandPoseType.OPEN,
            openness = 1f,
            grabAmount = 0f,
            thumbCurl = 0.06f,
            indexCurl = 0.05f,
            middleCurl = 0.04f,
            ringCurl = 0.06f,
            pinkyCurl = 0.09f,
            fingerSpread = spread.coerceIn(0f, 1f),
            palmFacing = palmFacing.coerceIn(-1f, 1f)
        )

        fun closed(): HandRigPose = HandRigPose(
            poseType = HandPoseType.CLOSED,
            openness = 0f,
            grabAmount = 0f,
            thumbCurl = 0.86f,
            indexCurl = 0.94f,
            middleCurl = 0.96f,
            ringCurl = 0.96f,
            pinkyCurl = 0.96f,
            fingerSpread = 0.04f,
            palmFacing = 0.45f
        )

        fun grabbing(intensity: Float = 1f): HandRigPose {
            val g = intensity.coerceIn(0f, 1f)
            return HandRigPose(
                poseType = HandPoseType.GRAB,
                openness = (1f - g * 0.62f).coerceIn(0f, 1f),
                grabAmount = g,
                thumbCurl = 0.32f + g * 0.44f,
                indexCurl = 0.22f + g * 0.56f,
                middleCurl = 0.26f + g * 0.56f,
                ringCurl = 0.30f + g * 0.56f,
                pinkyCurl = 0.34f + g * 0.54f,
                fingerSpread = 0.44f - g * 0.18f,
                palmFacing = 0.35f
            )
        }

        fun point(): HandRigPose = HandRigPose(
            poseType = HandPoseType.POINT,
            openness = 0.42f,
            grabAmount = 0.18f,
            thumbCurl = 0.50f,
            indexCurl = 0.03f,
            middleCurl = 0.88f,
            ringCurl = 0.92f,
            pinkyCurl = 0.94f,
            fingerSpread = 0.24f,
            palmFacing = 0.52f
        )

        fun peace(): HandRigPose = HandRigPose(
            poseType = HandPoseType.PEACE,
            openness = 0.62f,
            grabAmount = 0.05f,
            thumbCurl = 0.62f,
            indexCurl = 0.04f,
            middleCurl = 0.04f,
            ringCurl = 0.92f,
            pinkyCurl = 0.94f,
            fingerSpread = 0.68f,
            palmFacing = 0.85f
        )

        fun wave(phase: Float = 0f): HandRigPose {
            val fWave = sin(phase) * 0.06f
            return HandRigPose(
                poseType = HandPoseType.WAVE,
                openness = 1f,
                grabAmount = 0f,
                thumbCurl = 0.08f,
                indexCurl = (0.05f + fWave).coerceIn(0f, 1f),
                middleCurl = (0.04f - fWave).coerceIn(0f, 1f),
                ringCurl = (0.06f + fWave).coerceIn(0f, 1f),
                pinkyCurl = (0.09f - fWave).coerceIn(0f, 1f),
                fingerSpread = 0.86f,
                palmFacing = 0.92f
            )
        }
    }
}

/**
 * Clothing (oversized hoodie & drawstring) secondary motion parameters.
 */
data class ClothingRigPose(
    val hoodieHemLagY: Float = 0f,
    val hoodieHemSwayDeg: Float = 0f,
    val hoodieFoldCompression: Float = 0f,
    val leftDrawstringDeg: Float = 0f,
    val rightDrawstringDeg: Float = 0f,
    val hoodRimLiftY: Float = 0f
)

/**
 * Complete evaluated frame pose of the Character Scene Graph hierarchy:
 * Root -> Pelvis/Torso -> Neck -> Head -> (Face + Eyes/Eyelids/Brows/Mouth + HairGroups)
 *                      -> Left/Right Arms -> Left/Right 5-Finger Hands
 *                      -> Left/Right Legs & Sneakers
 *                      -> Oversized Hoodie & Accessories
 */
data class CharacterRigPose(
    // Layer 1: Root Transform (world position inside stage, jump arc, squash/stretch)
    val rootX: Float = 0f,
    val rootY: Float = 0f,
    val rootTiltDeg: Float = 0f,
    val squashX: Float = 1f,
    val stretchY: Float = 1f,
    val groundShadowScale: Float = 1f,
    val groundShadowAlpha: Float = 0.28f,

    // Layer 2: Torso & Pelvis
    val pelvisY: Float = 0f,
    val torsoLeanDeg: Float = 0f,
    val torsoTwistX: Float = 0f, // slight horizontal perspective shift (-1..1)
    val breathChestScaleY: Float = 1f,
    val shoulderBounceY: Float = 0f,

    // Limbs & Articulated 5-Finger Hands (children of Torso)
    val leftArm: LimbRigPose = LimbRigPose(upperDeg = 12f, lowerDeg = 10f),
    val rightArm: LimbRigPose = LimbRigPose(upperDeg = -12f, lowerDeg = -10f),
    val leftHand: HandRigPose = HandRigPose.relaxed(),
    val rightHand: HandRigPose = HandRigPose.relaxed(),
    val leftLeg: LimbRigPose = LimbRigPose(),
    val rightLeg: LimbRigPose = LimbRigPose(),

    // Layer 3: Neck & Head (children of Torso -> Neck)
    val headOffsetX: Float = 0f,
    val headOffsetY: Float = 0f,
    val headTiltDeg: Float = 0f,   // Roll tilt (cute curiosity/confusion tilt)
    val headNodDeg: Float = 0f,    // Pitch look up/down offset on facial landmarks
    val headTurnRatio: Float = 0f, // Yaw pseudo-3D turn (-1 left .. +1 right)

    // Layer 4 & 5: Face, Gaze, Blink (children of Head)
    val eyeLookX: Float = 0f,
    val eyeLookY: Float = 0f,
    val blinkClosure: Float = 0f, // 0 = open, 1 = fully closed
    val expression: ExpressionProfile = ExpressionProfile(),

    // Layer 6: Hair Secondary Motion (child of Head)
    val hair: HairRigPose = HairRigPose(),

    // Layer 7: Clothing Secondary Motion (child of Torso)
    val clothing: ClothingRigPose = ClothingRigPose(),

    // Optional ambient sleep "Zzz" / sparkle / heart / music visual cue phase (0 = inactive)
    val sleepCueIntensity: Float = 0f,
    val excitementSparkleIntensity: Float = 0f,
    val heartCueIntensity: Float = 0f,
    val musicCueIntensity: Float = 0f,

    // Live reactive hoodie chest equalizer levels & kinetic motion channels
    val chestWave0: Float = 0.45f,
    val chestWave1: Float = 1.00f,
    val chestWave2: Float = 0.68f,
    val chestWave3: Float = 0.85f,
    val speedMagnitudePx: Float = 0f,
    val landingImpactKick: Float = 0f,
    val voiceActivity: Float = 0f,

    // Parametric face silhouette & articulated facial rig channels
    val faceShape: FaceShape = FaceShape.OVAL,
    val facialRig: FacialRigState? = null,

    // Unified 3D hierarchical skeleton & perspective pose evaluated each frame
    val pose3D: SolvedCharacter3DPose? = null
)

/**
 * Evaluates hierarchical world transforms for the core anatomical anchor joints
 * in normalized character space (unit height = 100f, feet resting around y = 0f,
 * center at x = 0f, upward is negative Y). Used both by the renderer and by
 * unit tests to verify strict parent -> child transform propagation.
 */
data class SceneGraphWorldAnchors(
    val root: RigTransform2D,
    val torso: RigTransform2D,
    val head: RigTransform2D,
    val faceCenter: Pair<Float, Float>,
    val leftEyeCenter: Pair<Float, Float>,
    val rightEyeCenter: Pair<Float, Float>,
    val topHairCenter: Pair<Float, Float>
)

object CharacterSceneGraphSolver {

    /**
     * Computes propagated world transforms from Character Root down through Torso, Head,
     * Face, Eyes, and Top Curls in normalized rig units (reference character height = 100f).
     */
    fun solveAnchors(pose: CharacterRigPose): SceneGraphWorldAnchors {
        val rootTransform = RigTransform2D(
            tx = pose.rootX,
            ty = pose.rootY,
            rotationDeg = pose.rootTiltDeg,
            scaleX = pose.squashX,
            scaleY = pose.stretchY
        )

        // Pelvis/Torso sits above feet (~26 units above ground)
        val torsoLocal = RigTransform2D(
            tx = pose.torsoTwistX * 2.2f,
            ty = -26f + pose.pelvisY,
            rotationDeg = pose.torsoLeanDeg,
            scaleX = 1f,
            scaleY = pose.breathChestScaleY
        )
        val torsoWorld = rootTransform.composeChild(torsoLocal)

        // Neck & Oversized Chibi Head sit at top of compact torso (-22 units from pelvis)
        val headLocal = RigTransform2D(
            tx = pose.headOffsetX + pose.headTurnRatio * 1.4f,
            ty = -22f + pose.headOffsetY,
            rotationDeg = pose.headTiltDeg
        )
        val headWorld = torsoWorld.composeChild(headLocal)

        // Facial plane center sits inside the head sphere (~22 units above neck pivot)
        val faceLocalOffsetY = -21f + pose.headNodDeg * 0.45f
        val faceLocalOffsetX = pose.headTurnRatio * 5.2f
        val faceCenter = headWorld.transformPoint(faceLocalOffsetX, faceLocalOffsetY)
        val leftEye = headWorld.transformPoint(faceLocalOffsetX - 7.8f, faceLocalOffsetY - 1.5f)
        val rightEye = headWorld.transformPoint(faceLocalOffsetX + 7.8f, faceLocalOffsetY - 1.5f)
        val topHair = headWorld.transformPoint(
            pose.hair.topCurlsOffsetX,
            -46f + pose.hair.topCurlsOffsetY
        )

        return SceneGraphWorldAnchors(
            root = rootTransform,
            torso = torsoWorld,
            head = headWorld,
            faceCenter = faceCenter,
            leftEyeCenter = leftEye,
            rightEyeCenter = rightEye,
            topHairCenter = topHair
        )
    }
}

/**
 * Physical bounding body representation for collision detection against SurfaceRegistry.
 * Origin `(0, 0)` represents the character's feet center on the ground, with upward as `-Y`.
 */
data class CollisionBody(
    val width: Float = 32f,
    val height: Float = 64f,
    val offsetX: Float = 0f,
    val offsetY: Float = -32f,
    val headHeight: Float = 22f,
    val headWidth: Float = 26f,
    val feetWidth: Float = 22f,
    val feetHeight: Float = 10f,
    val handRadius: Float = 8f,
    val handOffsetY: Float = -34f,
    val handSpanX: Float = 20f,
    val contactMargin: Float = 4f,
    val handReachMargin: Float = 18f
) {
    fun feetContactPoint(characterX: Float, characterY: Float): Pair<Float, Float> =
        Pair(characterX + offsetX, characterY)

    fun headContactPoint(characterX: Float, characterY: Float): Pair<Float, Float> =
        Pair(characterX + offsetX, characterY - height)

    fun leftHandContactPoint(characterX: Float, characterY: Float): Pair<Float, Float> =
        Pair(characterX + offsetX - handSpanX, characterY + handOffsetY)

    fun rightHandContactPoint(characterX: Float, characterY: Float): Pair<Float, Float> =
        Pair(characterX + offsetX + handSpanX, characterY + handOffsetY)

    fun bodyRect(characterX: Float, characterY: Float): androidx.compose.ui.geometry.Rect {
        val cx = characterX + offsetX
        val halfW = width * 0.5f
        return androidx.compose.ui.geometry.Rect(
            left = cx - halfW,
            top = characterY - height,
            right = cx + halfW,
            bottom = characterY
        )
    }

    fun feetRect(characterX: Float, characterY: Float): androidx.compose.ui.geometry.Rect {
        val cx = characterX + offsetX
        val halfW = feetWidth * 0.5f
        return androidx.compose.ui.geometry.Rect(
            left = cx - halfW,
            top = characterY - feetHeight,
            right = cx + halfW,
            bottom = characterY + contactMargin
        )
    }

    fun headRect(characterX: Float, characterY: Float): androidx.compose.ui.geometry.Rect {
        val cx = characterX + offsetX
        val halfW = headWidth * 0.5f
        return androidx.compose.ui.geometry.Rect(
            left = cx - halfW,
            top = characterY - height - contactMargin,
            right = cx + halfW,
            bottom = characterY - height + headHeight
        )
    }

    fun leftHandRect(characterX: Float, characterY: Float): androidx.compose.ui.geometry.Rect {
        val (hx, hy) = leftHandContactPoint(characterX, characterY)
        val r = handRadius + handReachMargin
        return androidx.compose.ui.geometry.Rect(hx - r, hy - r, hx + r, hy + r)
    }

    fun rightHandRect(characterX: Float, characterY: Float): androidx.compose.ui.geometry.Rect {
        val (hx, hy) = rightHandContactPoint(characterX, characterY)
        val r = handRadius + handReachMargin
        return androidx.compose.ui.geometry.Rect(hx - r, hy - r, hx + r, hy + r)
    }
}


