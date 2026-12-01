package co.znxdnd.echotalk.companion.facial

/**
 * Parametric Pixar-style face shape presets matching the companion's adjustable
 * silhouette proportions while keeping anatomical continuity across 3D views.
 */
enum class FaceShape(val label: String) {
    ROUND("Round"),
    OVAL("Oval"),
    SQUARE("Square"),
    HEART("Heart"),
    NARROW("Narrow"),
    WIDE("Wide"),
    CHIBI_KID("Chibi Kid")
}

/**
 * Articulated lower face & jaw contour styles.
 */
enum class JawStyle(val label: String) {
    SOFT("Soft Cheeks"),
    DEFINED("Defined Jaw"),
    SQUARE("Square Jaw"),
    SLIM("Slim Jaw")
}

/**
 * Bounded anatomical dimensions driving the 3D cranium mesh, ear placement,
 * cheek fullness, and jawline contour without breaking head-to-neck alignment.
 */
data class FacialGeometryParams(
    val faceShape: FaceShape = FaceShape.OVAL,
    val jawStyle: JawStyle = JawStyle.SOFT,
    val headWidthScale: Float = 1.0f,
    val headHeightScale: Float = 1.0f,
    val cheekFullness: Float = 1.0f,
    val jawWidthScale: Float = 1.0f,
    val chinTaper: Float = 0.16f,
    val chinSquareness: Float = 0.0f,
    val eyeSpacingScale: Float = 1.0f,
    val eyeScale: Float = 1.0f,
    val neckRadiusScale: Float = 1.0f
) {
    fun clamped(): FacialGeometryParams = copy(
        headWidthScale = headWidthScale.coerceIn(0.84f, 1.5f),
        headHeightScale = headHeightScale.coerceIn(0.86f, 1.5f),
        cheekFullness = cheekFullness.coerceIn(0.65f, 1.8f),
        jawWidthScale = jawWidthScale.coerceIn(0.75f, 1.35f),
        chinTaper = chinTaper.coerceIn(0.04f, 0.34f),
        chinSquareness = chinSquareness.coerceIn(0f, 1f),
        eyeSpacingScale = eyeSpacingScale.coerceIn(0.88f, 1.12f),
        eyeScale = eyeScale.coerceIn(0.84f, 1.7f),
        neckRadiusScale = neckRadiusScale.coerceIn(0.78f, 1.18f)
    )
}

object FacialGeometry {

    fun paramsFor(
        faceShape: FaceShape = FaceShape.OVAL,
        jawStyle: JawStyle = defaultJawFor(faceShape)
    ): FacialGeometryParams {
        val base = when (faceShape) {
            FaceShape.ROUND -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.07f,
                headHeightScale = 0.94f,
                cheekFullness = 1.24f,
                jawWidthScale = 1.06f,
                chinTaper = 0.12f,
                chinSquareness = 0.05f,
                eyeScale = 1.06f
            )
            FaceShape.OVAL -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.00f,
                headHeightScale = 1.02f,
                cheekFullness = 1.04f,
                jawWidthScale = 0.96f,
                chinTaper = 0.19f,
                chinSquareness = 0.08f,
                eyeScale = 1.04f
            )
            FaceShape.SQUARE -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.04f,
                headHeightScale = 0.99f,
                cheekFullness = 0.94f,
                jawWidthScale = 1.14f,
                chinTaper = 0.08f,
                chinSquareness = 0.72f,
                eyeScale = 1.00f
            )
            FaceShape.HEART -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.03f,
                headHeightScale = 1.02f,
                cheekFullness = 1.12f,
                jawWidthScale = 0.84f,
                chinTaper = 0.27f,
                chinSquareness = 0.02f,
                eyeScale = 1.08f
            )
            FaceShape.NARROW -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 0.91f,
                headHeightScale = 1.07f,
                cheekFullness = 0.85f,
                jawWidthScale = 0.86f,
                chinTaper = 0.22f,
                chinSquareness = 0.12f,
                eyeSpacingScale = 0.94f,
                eyeScale = 1.02f,
                neckRadiusScale = 0.92f
            )
            FaceShape.WIDE -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.12f,
                headHeightScale = 0.96f,
                cheekFullness = 1.18f,
                jawWidthScale = 1.12f,
                chinTaper = 0.11f,
                chinSquareness = 0.28f,
                eyeSpacingScale = 1.05f,
                eyeScale = 1.02f
            )
            FaceShape.CHIBI_KID -> FacialGeometryParams(
                faceShape = faceShape,
                headWidthScale = 1.35f,
                headHeightScale = 1.30f,
                cheekFullness = 1.6f,
                jawWidthScale = 1.15f,
                chinTaper = 0.08f,
                chinSquareness = 0.04f,
                eyeSpacingScale = 1.08f,
                eyeScale = 1.5f,
                neckRadiusScale = 1.1f
            )
        }
        return applyJawStyle(base, jawStyle).clamped()
    }

    fun applyJawStyle(base: FacialGeometryParams, jawStyle: JawStyle): FacialGeometryParams {
        return when (jawStyle) {
            JawStyle.SOFT -> base.copy(
                jawStyle = jawStyle,
                cheekFullness = (base.cheekFullness + 0.08f),
                chinSquareness = (base.chinSquareness * 0.45f)
            )
            JawStyle.DEFINED -> base.copy(
                jawStyle = jawStyle,
                cheekFullness = (base.cheekFullness - 0.06f),
                jawWidthScale = (base.jawWidthScale + 0.03f),
                chinSquareness = (base.chinSquareness + 0.22f)
            )
            JawStyle.SQUARE -> base.copy(
                jawStyle = jawStyle,
                jawWidthScale = (base.jawWidthScale + 0.10f),
                chinTaper = (base.chinTaper - 0.07f),
                chinSquareness = (base.chinSquareness + 0.55f)
            )
            JawStyle.SLIM -> base.copy(
                jawStyle = jawStyle,
                cheekFullness = (base.cheekFullness - 0.10f),
                jawWidthScale = (base.jawWidthScale - 0.10f),
                chinTaper = (base.chinTaper + 0.06f)
            )
        }.clamped()
    }

    fun defaultJawFor(shape: FaceShape): JawStyle = when (shape) {
        FaceShape.ROUND, FaceShape.WIDE, FaceShape.CHIBI_KID -> JawStyle.SOFT
        FaceShape.OVAL -> JawStyle.DEFINED
        FaceShape.SQUARE -> JawStyle.SQUARE
        FaceShape.HEART, FaceShape.NARROW -> JawStyle.SLIM
    }
}
