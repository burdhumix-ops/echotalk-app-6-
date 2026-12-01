package co.znxdnd.echotalk.companion.facial

import co.znxdnd.echotalk.companion.model.ExpressionProfile
import kotlin.math.abs

/**
 * Gaze direction, iris dilation, and bright cornea catchlights.
 */
data class EyeState(
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    val pupilScale: Float = 1.0f,
    val irisBrightness: Float = 1.0f,
    val sparkle: Boolean = false,
    val saccadeX: Float = 0f,
    val saccadeY: Float = 0f
) {
    fun clamped(): EyeState = copy(
        gazeX = gazeX.coerceIn(-1.15f, 1.15f),
        gazeY = gazeY.coerceIn(-1.05f, 1.05f),
        pupilScale = pupilScale.coerceIn(0.70f, 1.30f),
        irisBrightness = irisBrightness.coerceIn(0.65f, 1.35f),
        saccadeX = saccadeX.coerceIn(-0.45f, 0.45f),
        saccadeY = saccadeY.coerceIn(-0.35f, 0.35f)
    )
}

/**
 * Independent upper/lower lid articulation including blink closure and happy crescent cheek-squint.
 */
data class EyelidState(
    val leftUpperOpenness: Float = 1.0f,
    val rightUpperOpenness: Float = 1.0f,
    val leftLowerRaise: Float = 0.0f,
    val rightLowerRaise: Float = 0.0f,
    val leftHappyArc: Float = 0.0f,
    val rightHappyArc: Float = 0.0f,
    val blinkClosure: Float = 0.0f
) {
    val effectiveLeftOpenness: Float
        get() = (leftUpperOpenness * (1f - blinkClosure)).coerceIn(0f, 1.25f)

    val effectiveRightOpenness: Float
        get() = (rightUpperOpenness * (1f - blinkClosure)).coerceIn(0f, 1.25f)

    fun clamped(): EyelidState = copy(
        leftUpperOpenness = leftUpperOpenness.coerceIn(0.05f, 1.28f),
        rightUpperOpenness = rightUpperOpenness.coerceIn(0.05f, 1.28f),
        leftLowerRaise = leftLowerRaise.coerceIn(0f, 0.85f),
        rightLowerRaise = rightLowerRaise.coerceIn(0f, 0.85f),
        leftHappyArc = leftHappyArc.coerceIn(0f, 1.0f),
        rightHappyArc = rightHappyArc.coerceIn(0f, 1.0f),
        blinkClosure = blinkClosure.coerceIn(0f, 1.0f)
    )
}

/**
 * Per-side inner/outer eyebrow articulation enabling asymmetric curiosity, furrow, and raised surprise.
 */
data class EyebrowState(
    val leftLift: Float = 0f,
    val rightLift: Float = 0f,
    val leftTilt: Float = 0f,      // + inner lifted / outer arched, - angry furrow
    val rightTilt: Float = 0f,
    val innerFurrow: Float = 0f,   // 0..1 pinch toward glabella
    val thicknessScale: Float = 1.0f
) {
    fun clamped(): EyebrowState = copy(
        leftLift = leftLift.coerceIn(-1.0f, 1.0f),
        rightLift = rightLift.coerceIn(-1.0f, 1.0f),
        leftTilt = leftTilt.coerceIn(-1.0f, 1.0f),
        rightTilt = rightTilt.coerceIn(-1.0f, 1.0f),
        innerFurrow = innerFurrow.coerceIn(0f, 1.0f),
        thicknessScale = thicknessScale.coerceIn(0.8f, 1.25f)
    )
}

/**
 * Sculpted mouth & jaw articulation supporting soft smiles, toothy grins, open-mouth surprise,
 * sulky/thoughtful pouts, and asymmetric smirks.
 */
data class MouthState(
    val smileCurve: Float = 0.24f,
    val jawOpen: Float = 0.0f,
    val widthScale: Float = 1.0f,
    val skew: Float = 0.0f,
    val lipPout: Float = 0.0f,
    val lipFullness: Float = 1.0f,
    val teethVisibility: Float = 0.0f,
    val cornerLiftLeft: Float = 0.0f,
    val cornerLiftRight: Float = 0.0f
) {
    fun clamped(): MouthState = copy(
        smileCurve = smileCurve.coerceIn(-1.0f, 1.0f),
        jawOpen = jawOpen.coerceIn(0.0f, 1.0f),
        widthScale = widthScale.coerceIn(0.55f, 1.35f),
        skew = skew.coerceIn(-1.0f, 1.0f),
        lipPout = lipPout.coerceIn(0.0f, 1.0f),
        lipFullness = lipFullness.coerceIn(0.75f, 1.35f),
        teethVisibility = teethVisibility.coerceIn(0.0f, 1.0f),
        cornerLiftLeft = cornerLiftLeft.coerceIn(-1.0f, 1.0f),
        cornerLiftRight = cornerLiftRight.coerceIn(-1.0f, 1.0f)
    )
}

/**
 * Cheek volume puffing, smile lift, and warm rosy subsurface blush.
 */
data class CheekState(
    val blush: Float = 0.24f,
    val leftRaise: Float = 0.0f,
    val rightRaise: Float = 0.0f,
    val puff: Float = 0.0f
) {
    fun clamped(): CheekState = copy(
        blush = blush.coerceIn(0.0f, 1.0f),
        leftRaise = leftRaise.coerceIn(0.0f, 1.0f),
        rightRaise = rightRaise.coerceIn(0.0f, 1.0f),
        puff = puff.coerceIn(0.0f, 1.0f)
    )
}

/**
 * Coordinated head/neck attitude aligned with eye gaze so reactions feel alive before locomotion.
 */
data class HeadNeckGazeState(
    val headYawRatio: Float = 0.0f,
    val headPitchDeg: Float = 0.0f,
    val headTiltDeg: Float = 0.0f,
    val neckLeanDeg: Float = 0.0f,
    val neckTwistRatio: Float = 0.0f
) {
    fun clamped(): HeadNeckGazeState = copy(
        headYawRatio = headYawRatio.coerceIn(-0.95f, 0.95f),
        headPitchDeg = headPitchDeg.coerceIn(-22f, 22f),
        headTiltDeg = headTiltDeg.coerceIn(-28f, 28f),
        neckLeanDeg = neckLeanDeg.coerceIn(-16f, 16f),
        neckTwistRatio = neckTwistRatio.coerceIn(-0.6f, 0.6f)
    )
}

/**
 * Complete unified facial rig frame consumed by 3D + fallback renderers.
 */
data class FacialRigState(
    val geometry: FacialGeometryParams = FacialGeometry.paramsFor(FaceShape.OVAL),
    val eye: EyeState = EyeState(),
    val eyelid: EyelidState = EyelidState(),
    val eyebrow: EyebrowState = EyebrowState(),
    val mouth: MouthState = MouthState(),
    val cheek: CheekState = CheekState(),
    val headNeckGaze: HeadNeckGazeState = HeadNeckGazeState(),
    val activeReactionStage: String = "IDLE"
) {
    fun clamped(): FacialRigState = copy(
        geometry = geometry.clamped(),
        eye = eye.clamped(),
        eyelid = eyelid.clamped(),
        eyebrow = eyebrow.clamped(),
        mouth = mouth.clamped(),
        cheek = cheek.clamped(),
        headNeckGaze = headNeckGaze.clamped()
    )

    fun toExpressionProfile(): ExpressionProfile {
        val avgSquint = ((eyelid.leftLowerRaise + eyelid.rightLowerRaise) * 0.5f +
            (eyelid.leftHappyArc + eyelid.rightHappyArc) * 0.35f).coerceIn(0f, 1f)
        return ExpressionProfile(
            leftEyeOpenness = eyelid.leftUpperOpenness,
            rightEyeOpenness = eyelid.rightUpperOpenness,
            eyeSquint = avgSquint,
            pupilScale = eye.pupilScale,
            leftBrowLift = eyebrow.leftLift,
            rightBrowLift = eyebrow.rightLift,
            leftBrowTilt = eyebrow.leftTilt,
            rightBrowTilt = eyebrow.rightTilt,
            mouthCurve = mouth.smileCurve,
            mouthOpen = mouth.jawOpen,
            mouthWidth = mouth.widthScale,
            mouthSkew = mouth.skew,
            cheekBlush = cheek.blush,
            sparkleEyes = eye.sparkle
        )
    }

    companion object {
        fun fromExpressionProfile(
            profile: ExpressionProfile,
            blinkClosure: Float = 0f,
            gazeX: Float = 0f,
            gazeY: Float = 0f,
            geometry: FacialGeometryParams = FacialGeometry.paramsFor(FaceShape.OVAL)
        ): FacialRigState {
            val happyArc = if (profile.mouthCurve > 0.72f && profile.eyeSquint > 0.35f) {
                ((profile.eyeSquint - 0.3f) * 1.4f).coerceIn(0f, 1f)
            } else 0f
            val furrow = (-(profile.leftBrowTilt + profile.rightBrowTilt) * 0.5f).coerceIn(0f, 1f)
            val pout = when {
                profile.mouthCurve < -0.2f && profile.mouthOpen < 0.22f -> (-profile.mouthCurve * 0.75f).coerceIn(0f, 1f)
                profile.mouthWidth < 0.78f && profile.mouthOpen < 0.18f -> 0.45f
                else -> 0f
            }
            val teeth = if (profile.mouthOpen > 0.14f && profile.mouthCurve > 0.25f) {
                (profile.mouthCurve * 0.85f + profile.mouthOpen * 0.25f).coerceIn(0f, 1f)
            } else 0f
            val cheekLift = ((profile.mouthCurve.coerceAtLeast(0f)) * 0.75f + profile.eyeSquint * 0.35f).coerceIn(0f, 1f)

            return FacialRigState(
                geometry = geometry,
                eye = EyeState(
                    gazeX = gazeX,
                    gazeY = gazeY,
                    pupilScale = profile.pupilScale,
                    irisBrightness = if (profile.sparkleEyes) 1.18f else 1.0f,
                    sparkle = profile.sparkleEyes
                ),
                eyelid = EyelidState(
                    leftUpperOpenness = profile.leftEyeOpenness,
                    rightUpperOpenness = profile.rightEyeOpenness,
                    leftLowerRaise = (profile.eyeSquint * 0.85f).coerceIn(0f, 0.85f),
                    rightLowerRaise = (profile.eyeSquint * 0.85f).coerceIn(0f, 0.85f),
                    leftHappyArc = happyArc,
                    rightHappyArc = happyArc,
                    blinkClosure = blinkClosure
                ),
                eyebrow = EyebrowState(
                    leftLift = profile.leftBrowLift,
                    rightLift = profile.rightBrowLift,
                    leftTilt = profile.leftBrowTilt,
                    rightTilt = profile.rightBrowTilt,
                    innerFurrow = furrow,
                    thicknessScale = if (abs(profile.leftBrowTilt) > 0.4f) 1.08f else 1.0f
                ),
                mouth = MouthState(
                    smileCurve = profile.mouthCurve,
                    jawOpen = profile.mouthOpen,
                    widthScale = profile.mouthWidth,
                    skew = profile.mouthSkew,
                    lipPout = pout,
                    lipFullness = 1.0f + pout * 0.22f,
                    teethVisibility = teeth,
                    cornerLiftLeft = (profile.mouthCurve - profile.mouthSkew * 0.35f).coerceIn(-1f, 1f),
                    cornerLiftRight = (profile.mouthCurve + profile.mouthSkew * 0.35f).coerceIn(-1f, 1f)
                ),
                cheek = CheekState(
                    blush = profile.cheekBlush,
                    leftRaise = cheekLift,
                    rightRaise = cheekLift,
                    puff = if (profile.mouthCurve < -0.5f && profile.cheekBlush > 0.5f) 0.45f else 0f
                )
            ).clamped()
        }
    }
}
