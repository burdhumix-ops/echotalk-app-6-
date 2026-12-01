package co.znxdnd.echotalk.companion.renderer

import co.znxdnd.echotalk.companion.facial.FaceShape
import co.znxdnd.echotalk.companion.facial.FacialGeometry
import co.znxdnd.echotalk.companion.facial.FacialGeometryParams
import co.znxdnd.echotalk.companion.rig.CameraView3D
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.EvaluatedBone3D
import co.znxdnd.echotalk.companion.rig.HandRigPose
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time procedural 3D triangle-mesh builder and per-vertex Blinn-Phong + Fresnel rim +
 * subsurface wrap shader writing into a pre-allocated [Mesh3DBuffer] with zero heap churn.
 */
internal object Character3DMeshBuilder {

    // Normalized studio key light direction in camera/view space (upper-left-front)
    private const val KEY_X = -0.402f
    private const val KEY_Y = -0.562f
    private const val KEY_Z = 0.723f

    // Halfway vector normalize(L_key + (0, 0, 1))
    private const val HALF_X = -0.217f
    private const val HALF_Y = -0.303f
    private const val HALF_Z = 0.928f

    private const val TWO_PI = (2.0 * PI).toFloat()
    private const val HALF_PI = (0.5 * PI).toFloat()
    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    // Reusable tousled layered chestnut hair locks & sweeping bangs in HAIR_CROWN local space
    // 0..6: Back & nape layered volume | 7..11: Crown waves | 12..15: Temple & sideburn locks | 16..21: Swept front bangs
    private const val BANGS_START_INDEX = 16

    private val curlCenters = arrayOf(
        // 0..6: Back & nape layered volume (-Z) creating full organic Side-View profile
        Vec3(0f, -5.6f, -15.4f),
        Vec3(-10.2f, -3.4f, -13.8f),
        Vec3(10.2f, -3.4f, -13.8f),
        Vec3(-8.2f, 5.8f, -13.0f),
        Vec3(8.2f, 5.8f, -13.0f),
        Vec3(0f, 7.6f, -14.2f),
        Vec3(-1.4f, 12.2f, -11.4f),
        // 7..11: Voluminous asymmetrical tousled crown waves (-Y)
        Vec3(-8.6f, -16.8f, -3.4f),
        Vec3(8.4f, -16.6f, -3.2f),
        Vec3(-1.4f, -20.2f, -0.4f),
        Vec3(4.6f, -18.8f, 3.8f),
        Vec3(-5.8f, -18.2f, 4.4f),
        // 12..15: Temple curls & subtle sideburn wisps framing ears (±X)
        Vec3(-17.4f, -6.4f, -1.0f),
        Vec3(17.4f, -6.4f, -1.0f),
        Vec3(-17.2f, 0.2f, 1.4f),
        Vec3(17.2f, 0.2f, 1.4f),
        // 16..21: Sweeping asymmetrical front bangs (LAYER_FRONT_HAIR, safely above brow line)
        Vec3(-11.4f, -11.8f, 10.6f),
        Vec3(-4.8f, -13.4f, 13.4f),
        Vec3(2.4f, -14.0f, 13.6f),
        Vec3(9.8f, -12.4f, 11.2f),
        Vec3(-1.2f, -16.6f, 10.2f),
        Vec3(6.2f, -15.4f, 10.6f)
    )

    private val curlRadii = floatArrayOf(
        11.2f, 8.6f, 8.6f, 7.6f, 7.6f, 8.2f, 6.0f,
        8.6f, 8.4f, 9.2f, 6.8f, 6.8f,
        6.4f, 6.4f, 3.8f, 3.8f,
        4.9f, 5.6f, 5.5f, 4.9f, 5.4f, 5.0f
    )

    // Strand-oriented stretch (rxScale, ryScale, rzScale) so locks sweep like sculpted waves
    private val curlScaleXYZ = arrayOf(
        Vec3(1.10f, 0.96f, 1.00f),
        Vec3(0.98f, 1.06f, 0.98f),
        Vec3(0.98f, 1.06f, 0.98f),
        Vec3(0.96f, 1.08f, 0.96f),
        Vec3(0.96f, 1.08f, 0.96f),
        Vec3(1.06f, 0.96f, 0.98f),
        Vec3(1.12f, 0.78f, 0.92f),
        Vec3(1.16f, 0.86f, 1.02f),
        Vec3(1.16f, 0.86f, 1.02f),
        Vec3(1.18f, 0.86f, 1.06f),
        Vec3(1.16f, 0.82f, 1.04f),
        Vec3(1.14f, 0.82f, 1.04f),
        Vec3(0.84f, 1.24f, 0.96f),
        Vec3(0.84f, 1.24f, 0.96f),
        Vec3(0.76f, 1.28f, 0.86f),
        Vec3(0.76f, 1.28f, 0.86f),
        Vec3(1.16f, 0.74f, 0.92f),
        Vec3(1.24f, 0.68f, 0.90f),
        Vec3(1.18f, 0.70f, 0.88f),
        Vec3(1.10f, 0.76f, 0.90f),
        Vec3(1.20f, 0.74f, 0.96f),
        Vec3(1.14f, 0.76f, 0.92f)
    )

    private val fingerKnuckleX = floatArrayOf(1.85f, 0.62f, -0.58f, -1.75f)
    private val fingerLengths = floatArrayOf(3.05f, 3.45f, 3.12f, 2.45f)
    private val fingerRadii = floatArrayOf(0.58f, 0.60f, 0.56f, 0.49f)
    private val fingerFans = floatArrayOf(14f, 4f, -5f, -15f)

    fun shadeAndPushVertex(
        worldPos: Vec3,
        worldNormal: Vec3,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        specStrength: Float,
        specTightness: Int,
        rimStrength: Float,
        subsurface: Float,
        cheekBlush: Float,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ): Int {
        val idx = mesh.vertCount
        if (idx >= Mesh3DBuffer.MAX_VERTS) return -1
        mesh.vertCount = idx + 1

        val viewPos = cam.rotateIntoView(worldPos)
        val vn = cam.rotateIntoView(worldNormal).normalized(Vec3.FORWARD)

        val dist = (cam.focalDistance - viewPos.z).coerceAtLeast(48f)
        val persp = (cam.focalDistance / dist).coerceIn(0.65f, 1.48f)
        mesh.screenXY[idx * 2] = originX + viewPos.x * persp * u
        mesh.screenXY[idx * 2 + 1] = originY + viewPos.y * persp * u
        mesh.depthZ[idx] = viewPos.z

        // Studio 3-point lighting
        val ndotl = vn.x * KEY_X + vn.y * KEY_Y + vn.z * KEY_Z
        val diff = if (subsurface > 0f) {
            ((ndotl + subsurface) / (1f + subsurface)).coerceIn(0f, 1f)
        } else {
            ndotl.coerceAtLeast(0f)
        }
        val fill = (vn.x * 0.48f + vn.y * 0.24f + vn.z * 0.35f).coerceAtLeast(0f) * 0.24f
        val skyHemisphere = (-vn.y * 0.5f + 0.5f).coerceIn(0f, 1f)
        val ambient = 0.30f + skyHemisphere * 0.14f

        val ndoth = (vn.x * HALF_X + vn.y * HALF_Y + vn.z * HALF_Z).coerceAtLeast(0f)
        val n2 = ndoth * ndoth
        val n4 = n2 * n2
        val specCurve = when (specTightness) {
            4 -> n4
            8 -> n4 * n4
            16 -> (n4 * n4) * (n4 * n4)
            else -> n4 * n4 * n2
        }
        val spec = specCurve * specStrength

        val fres = (1f - abs(vn.z)).coerceIn(0f, 1f)
        val rim = fres * fres * fres * rimStrength

        val litR = baseR * (ambient + diff * 0.72f + fill)
        val litG = baseG * (ambient + diff * 0.70f + fill)
        val litB = baseB * (ambient + diff * 0.74f + fill)

        // Subsurface coral scatter near shadow terminator
        val sssTerm = if (subsurface > 0f) (1f - abs(ndotl)).coerceIn(0f, 1f) * subsurface * 0.36f else 0f

        var outR = litR + spec * 0.98f + rim * 0.58f + sssTerm * 0.38f
        var outG = litG + spec * 0.96f + rim * 0.77f + sssTerm * 0.12f
        var outB = litB + spec * 1.00f + rim * 0.99f + sssTerm * 0.06f

        if (cheekBlush > 0f) {
            val w = cheekBlush.coerceIn(0f, 0.35f)
            outR = outR * (1f - w) + 0.96f * w
            outG = outG * (1f - w) + 0.48f * w
            outB = outB * (1f - w) + 0.66f * w
        }

        val rInt = (outR * 255f).toInt().coerceIn(0, 255)
        val gInt = (outG * 255f).toInt().coerceIn(0, 255)
        val bInt = (outB * 255f).toInt().coerceIn(0, 255)
        mesh.vertColors[idx] = (0xFF shl 24) or (rInt shl 16) or (gInt shl 8) or bInt
        return idx
    }

    private fun pushTri(
        v0: Int,
        v1: Int,
        v2: Int,
        mesh: Mesh3DBuffer,
        layer: Int = Mesh3DBuffer.LAYER_BODY
    ) {
        if (v0 < 0 || v1 < 0 || v2 < 0) return
        val t = mesh.triCount
        if (t >= Mesh3DBuffer.MAX_TRIS) return
        mesh.triCount = t + 1
        mesh.triV0[t] = v0
        mesh.triV1[t] = v1
        mesh.triV2[t] = v2
        mesh.triLayer[t] = layer
    }

    fun buildHeadCraniumMesh(
        headTf: Transform3D,
        blushStrength: Float,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer,
        geometry: FacialGeometryParams = FacialGeometry.paramsFor(FaceShape.OVAL)
    ) {
        val g = geometry.clamped()
        val latSteps = if (isLite) 9 else 16
        val lonSteps = if (isLite) 12 else 22
        val startVert = mesh.vertCount
        val stride = lonSteps + 1

        // Warm Pixar peach skin base (normalized RGB)
        val baseR = 0.98f
        val baseG = 0.79f
        val baseB = 0.66f

        for (i in 0..latSteps) {
            val lat = -HALF_PI + (PI.toFloat() * i / latSteps)
            val sinLat = sin(lat)
            val cosLat = cos(lat)

            // Deform sphere into sculpted cheeks, jaw contour, brow ridge, eye sockets, and chin
            val cheekFlare = if (sinLat > -0.10f && sinLat < 0.60f) {
                val t = ((sinLat + 0.10f) / 0.70f).coerceIn(0f, 1f)
                1f + 0.25f * g.cheekFullness * sin(t * PI.toFloat())
            } else 1f
            val jawInfluence = if (sinLat > 0.24f) {
                val jT = ((sinLat - 0.24f) / 0.76f).coerceIn(0f, 1f)
                (1f - jT) + jT * g.jawWidthScale
            } else 1f
            val chinTaper = if (sinLat > 0.52f) {
                1f - (sinLat - 0.52f) * g.chinTaper * (1f - g.chinSquareness * 0.50f)
            } else 1f
            val rx = 19.0f * g.headWidthScale * cheekFlare * jawInfluence * chinTaper
            val ry = 18.0f * g.headHeightScale
            val rz = 17.2f * (0.98f + (cheekFlare - 1f) * 0.45f)

            for (j in 0..lonSteps) {
                val lon = (TWO_PI * j / lonSteps)
                val sinLon = sin(lon)
                val cosLon = cos(lon)

                // Subtle organic brow ridge swell + very gentle under-eye socket recess on front hemisphere
                val browRidge = if (sinLat in -0.38f..-0.14f && cosLon > 0.25f) {
                    val bt = 1f - abs(sinLat + 0.26f) / 0.12f
                    bt.coerceIn(0f, 1f) * cosLon * 0.52f
                } else 0f
                val eyeSocket = if (sinLat in -0.10f..0.12f && cosLon > 0.35f && abs(sinLon) in 0.18f..0.55f) {
                    val et = 1f - abs(sinLat) / 0.11f
                    -et.coerceIn(0f, 1f) * 0.38f * cosLon
                } else 0f

                // Square jaw mandibular corner fullness vs smooth chin projection
                val jawAngle = if (sinLat > 0.34f && sinLat < 0.76f && abs(sinLon) > 0.28f) {
                    g.chinSquareness * 0.65f * sin(((sinLat - 0.34f) / 0.42f) * PI.toFloat())
                } else 0f
                val chinForward = if (sinLat > 0.42f && cosLon > 0f) {
                    (sinLat - 0.42f) * (1.50f + g.chinSquareness * 0.50f) * cosLon
                } else 0f

                val lx = cosLat * sinLon * (rx + jawAngle)
                val ly = sinLat * ry
                val lz = cosLat * cosLon * rz + chinForward + browRidge + eyeSocket

                val nLocal = Vec3(cosLat * sinLon / rx, sinLat / ry, cosLat * cosLon / rz).normalized()
                val worldPos = headTf.transformPoint(Vec3(lx, ly, lz))
                val worldNorm = headTf.rotation.rotateVec(nLocal).normalized()

                // Subsurface warm coral cheek blush + subtle under-chin occlusion shading
                val cheekDot = (cosLat * abs(sinLon) * 0.58f + (1f - abs(sinLat - 0.18f)) * 0.42f) *
                    cosLon.coerceAtLeast(0f)
                val blushAmt = if (cheekDot > 0.65f && sinLat > -0.05f && sinLat < 0.52f) {
                    ((cheekDot - 0.65f) / 0.35f) * (0.17f + blushStrength * 0.22f)
                } else 0f
                val chinShade = if (sinLat > 0.72f) (1f - (sinLat - 0.72f) * 0.36f).coerceIn(0.86f, 1f) else 1f

                shadeAndPushVertex(
                    worldPos = worldPos,
                    worldNormal = worldNorm,
                    baseR = baseR * chinShade,
                    baseG = baseG * chinShade,
                    baseB = baseB * chinShade,
                    specStrength = 0.24f,
                    specTightness = 16,
                    rimStrength = 0.28f,
                    subsurface = 0.42f,
                    cheekBlush = blushAmt,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }

        for (i in 0 until latSteps) {
            for (j in 0 until lonSteps) {
                val v00 = startVert + i * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v10, v01, mesh, Mesh3DBuffer.LAYER_HEAD_BASE)
                pushTri(v10, v11, v01, mesh, Mesh3DBuffer.LAYER_HEAD_BASE)
            }
        }
    }

    fun buildNoseAndEarsMesh(
        headTf: Transform3D,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer,
        geometry: FacialGeometryParams = FacialGeometry.paramsFor(FaceShape.OVAL)
    ) {
        val g = geometry.clamped()
        val lat = if (isLite) 4 else 6
        val lon = if (isLite) 6 else 10
        // Soft sculpted protruding 3D bridge + upturned rounded button tip + subtle nostrils (LAYER_NOSE)
        buildEllipsoidMesh(
            parentTf = headTf,
            localCenter = Vec3(0f, 0.20f, 17.55f),
            rx = 1.05f,
            ry = 2.00f,
            rz = 1.60f,
            latSteps = if (isLite) 3 else 4,
            lonSteps = if (isLite) 5 else 8,
            baseR = 0.98f,
            baseG = 0.77f,
            baseB = 0.64f,
            specStrength = 0.28f,
            specTightness = 16,
            rimStrength = 0.20f,
            subsurface = 0.42f,
            bumpSeed = -1f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            layer = Mesh3DBuffer.LAYER_NOSE
        )
        buildEllipsoidMesh(
            parentTf = headTf,
            localCenter = Vec3(0f, 2.02f, 19.25f),
            rx = 1.90f,
            ry = 1.38f,
            rz = 2.48f,
            latSteps = lat,
            lonSteps = lon,
            baseR = 0.99f,
            baseG = 0.73f,
            baseB = 0.60f,
            specStrength = 0.38f,
            specTightness = 16,
            rimStrength = 0.24f,
            subsurface = 0.52f,
            bumpSeed = -1f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            layer = Mesh3DBuffer.LAYER_NOSE
        )
        if (!isLite) {
            // Subtle nostril wing contours visible in Front, 3/4, and Side views
            for (sign in intArrayOf(-1, 1)) {
                buildEllipsoidMesh(
                    parentTf = headTf,
                    localCenter = Vec3(sign * 1.28f, 2.48f, 18.0f),
                    rx = 0.90f,
                    ry = 0.70f,
                    rz = 1.05f,
                    latSteps = 3,
                    lonSteps = 5,
                    baseR = 0.94f,
                    baseG = 0.69f,
                    baseB = 0.56f,
                    specStrength = 0.16f,
                    specTightness = 8,
                    rimStrength = 0.16f,
                    subsurface = 0.46f,
                    bumpSeed = -1f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh,
                    layer = Mesh3DBuffer.LAYER_NOSE
                )
            }
        }
        // Left & right sculpted 3D ears + warm coral inner concha (LAYER_HEAD_BASE)
        val earX = (18.4f + 1.8f * g.cheekFullness) * g.headWidthScale
        for (sign in intArrayOf(-1, 1)) {
            buildEllipsoidMesh(
                parentTf = headTf,
                localCenter = Vec3(sign * earX, 0.9f, -1.2f),
                rx = 3.05f,
                ry = 4.35f,
                rz = 2.35f,
                latSteps = lat,
                lonSteps = lon,
                baseR = 0.96f,
                baseG = 0.71f,
                baseB = 0.58f,
                specStrength = 0.16f,
                specTightness = 8,
                rimStrength = 0.24f,
                subsurface = 0.52f,
                bumpSeed = -1f,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh,
                layer = Mesh3DBuffer.LAYER_HEAD_BASE
            )
            if (!isLite) {
                buildEllipsoidMesh(
                    parentTf = headTf,
                    localCenter = Vec3(sign * (earX + 0.65f), 1.0f, -0.45f),
                    rx = 1.65f,
                    ry = 2.55f,
                    rz = 1.25f,
                    latSteps = 3,
                    lonSteps = 5,
                    baseR = 0.89f,
                    baseG = 0.56f,
                    baseB = 0.45f,
                    specStrength = 0.08f,
                    specTightness = 8,
                    rimStrength = 0.10f,
                    subsurface = 0.62f,
                    bumpSeed = -1f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh,
                    layer = Mesh3DBuffer.LAYER_HEAD_BASE
                )
            }
        }
    }

    fun buildHairCurlsMesh(
        hairTf: Transform3D,
        pose: CharacterRigPose,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        val lat = if (isLite) 4 else 5
        val lon = if (isLite) 6 else 8
        val h = pose.hair
        val g = (pose.facialRig?.geometry ?: FacialGeometry.paramsFor(pose.faceShape)).clamped()
        for (i in curlCenters.indices) {
            val lag = when {
                i < 7 -> Vec3(h.backMassOffsetX * 0.5f, h.backMassOffsetY * 0.5f, 0f)
                i < 12 -> Vec3(h.topCurlsOffsetX * 0.45f, h.topCurlsOffsetY * 0.45f, 0f)
                i == 12 || i == 14 -> Vec3(h.leftCurlsOffsetX * 0.5f, h.leftCurlsOffsetY * 0.5f, 0f)
                i == 13 || i == 15 -> Vec3(h.rightCurlsOffsetX * 0.5f, h.rightCurlsOffsetY * 0.5f, 0f)
                else -> Vec3(h.frontBangsOffsetX * 0.35f, h.frontBangsOffsetY * 0.35f, 0f)
            }
            val r = curlRadii[i]
            val sc = curlScaleXYZ[i]
            val isBackNape = i < 7
            val isFrontBang = i >= BANGS_START_INDEX
            val hairR = when {
                isFrontBang || (i in 7..11) -> 0.32f
                isBackNape -> 0.21f
                else -> 0.27f
            }
            val hairG = when {
                isFrontBang || (i in 7..11) -> 0.19f
                isBackNape -> 0.12f
                else -> 0.16f
            }
            val hairB = when {
                isFrontBang || (i in 7..11) -> 0.12f
                isBackNape -> 0.08f
                else -> 0.10f
            }
            val center = curlCenters[i]
            buildEllipsoidMesh(
                parentTf = hairTf,
                localCenter = Vec3(center.x * g.headWidthScale, center.y * g.headHeightScale, center.z) + lag,
                rx = r * sc.x * g.headWidthScale,
                ry = r * sc.y,
                rz = r * sc.z,
                latSteps = lat,
                lonSteps = lon,
                baseR = hairR,
                baseG = hairG,
                baseB = hairB,
                specStrength = if (!isBackNape) 0.38f else 0.24f,
                specTightness = 16,
                rimStrength = 0.38f,
                subsurface = 0f,
                bumpSeed = (i * 1.43f) + 0.65f,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh,
                layer = if (isFrontBang) Mesh3DBuffer.LAYER_FRONT_HAIR else Mesh3DBuffer.LAYER_HEAD_BASE
            )
        }
    }

    fun buildTorsoAndHoodieMesh(
        pelvisTf: Transform3D,
        chestTf: Transform3D,
        pose: CharacterRigPose,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        val rings = if (isLite) 5 else 7
        val radSteps = if (isLite) 10 else 16
        val hemLag = pose.clothing.hoodieHemLagY
        val compress = pose.clothing.hoodieFoldCompression
        val startVert = mesh.vertCount
        val stride = radSteps + 1

        val cUp = chestTf.upVector()
        val pUp = pelvisTf.upVector()
        val cRight = chestTf.rightVector()
        val pRight = pelvisTf.rightVector()
        val cFwd = chestTf.forwardVector()
        val pFwd = pelvisTf.forwardVector()

        // Lathe from collar base down to oversized hoodie hem
        val topAnchor = chestTf.position + cUp * 3.6f
        val botAnchor = pelvisTf.position - pUp * (3.6f + hemLag)

        for (i in 0..rings) {
            val t = i.toFloat() / rings
            val center = Vec3.lerp(topAnchor, botAnchor, t)
            val axRight = Vec3.lerp(cRight, pRight, t).normalized(Vec3.RIGHT)
            val axFwd = Vec3.lerp(cFwd, pFwd, t).normalized(Vec3.FORWARD)

            // Pear/bell hoodie profile: snug shoulder -> plush belly -> slightly tapered knit hem
            val profile = when {
                t < 0.22f -> 0.80f + (t / 0.22f) * 0.22f
                t < 0.80f -> 1.02f + sin(((t - 0.22f) / 0.58f) * PI.toFloat()) * 0.14f
                else -> 1.02f - ((t - 0.80f) / 0.20f) * 0.08f
            }
            val rx = (11.6f + compress * 0.9f) * profile
            val rz = 9.4f * profile

            // Bottom ring darkens slightly for ribbed hem cuff
            val isHem = t >= 0.82f
            val colR = if (isHem) 0.11f else 0.16f
            val colG = if (isHem) 0.13f else 0.19f
            val colB = if (isHem) 0.20f else 0.29f

            for (j in 0..radSteps) {
                val a = (TWO_PI * j / radSteps)
                val ca = cos(a); val sa = sin(a)
                val offset = axRight * (ca * rx) + axFwd * (sa * rz)
                val n = (axRight * (ca / rx) + axFwd * (sa / rz)).normalized()
                shadeAndPushVertex(
                    worldPos = center + offset,
                    worldNormal = n,
                    baseR = colR,
                    baseG = colG,
                    baseB = colB,
                    specStrength = 0.18f,
                    specTightness = 8,
                    rimStrength = 0.28f,
                    subsurface = 0f,
                    cheekBlush = 0f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }
        for (i in 0 until rings) {
            for (j in 0 until radSteps) {
                val v00 = startVert + i * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v01, v10, mesh)
                pushTri(v10, v01, v11, mesh)
            }
        }

        // 3D Sculpted Hood Cowl Torus wrapping behind & around neck/shoulders
        buildHoodCowlTorus(chestTf, pose.clothing.hoodRimLiftY, isLite, cam, originX, originY, u, mesh)

        // 3D Raised Front Kangaroo Pocket
        buildEllipsoidMesh(
            parentTf = pelvisTf,
            localCenter = Vec3(0f, 1.0f + hemLag * 0.45f, 7.6f),
            rx = 7.2f,
            ry = 3.2f,
            rz = 2.2f,
            latSteps = if (isLite) 3 else 4,
            lonSteps = if (isLite) 6 else 8,
            baseR = 0.12f,
            baseG = 0.15f,
            baseB = 0.23f,
            specStrength = 0.16f,
            specTightness = 8,
            rimStrength = 0.20f,
            subsurface = 0f,
            bumpSeed = -1f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )
    }

    private fun buildHoodCowlTorus(
        chestTf: Transform3D,
        hoodLiftY: Float,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        val majorSteps = if (isLite) 10 else 14
        val minorSteps = if (isLite) 5 else 6
        val startVert = mesh.vertCount
        val stride = minorSteps + 1

        for (i in 0..majorSteps) {
            val theta = (TWO_PI * i / majorSteps)
            val cosT = cos(theta); val sinT = sin(theta)
            // Thicker & draped lower in the rear (-Z, when sinT < 0)
            val backWeight = (-sinT).coerceAtLeast(0f)
            val majorR = 10.2f + backWeight * 2.0f
            val minorR = 3.1f + backWeight * 1.9f
            val centerY = 4.0f + hoodLiftY - backWeight * 2.2f

            val ringX = cosT * majorR
            val ringZ = sinT * majorR - 1.4f
            val radOut = Vec3(cosT, 0f, sinT)

            for (j in 0..minorSteps) {
                val phi = (TWO_PI * j / minorSteps)
                val cosP = cos(phi); val sinP = sin(phi)
                val localPt = Vec3(ringX, centerY, ringZ) + radOut * (cosP * minorR) + Vec3(0f, -sinP * minorR * 0.9f, 0f)
                val localNorm = (radOut * cosP + Vec3(0f, -sinP, 0f)).normalized()
                shadeAndPushVertex(
                    worldPos = chestTf.transformPoint(localPt),
                    worldNormal = chestTf.rotation.rotateVec(localNorm).normalized(),
                    baseR = 0.17f,
                    baseG = 0.20f,
                    baseB = 0.31f,
                    specStrength = 0.22f,
                    specTightness = 8,
                    rimStrength = 0.30f,
                    subsurface = 0f,
                    cheekBlush = 0f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }
        for (i in 0 until majorSteps) {
            for (j in 0 until minorSteps) {
                val v00 = startVert + i * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v01, v10, mesh)
                pushTri(v10, v01, v11, mesh)
            }
        }
    }

    fun buildLimbTubeMesh(
        p0: Vec3,
        p1: Vec3,
        r0: Float,
        r1: Float,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer,
        capStart: Boolean = true,
        capEnd: Boolean = true,
        subsurface: Float = 0f
    ) {
        val diff = p1 - p0
        val len = diff.length()
        if (len < 0.08f) return
        val axis = diff / len
        val helper = if (abs(axis.x) < 0.85f) Vec3.RIGHT else Vec3.FORWARD
        val sideU = axis.cross(helper).normalized(Vec3.RIGHT)
        val sideV = axis.cross(sideU).normalized(Vec3.FORWARD)
        // Verify sideU x sideV == axis (if dot < 0, flip sideV)
        val orientedV = if (sideU.cross(sideV).dot(axis) < 0f) sideV * -1f else sideV

        val stacks = if (isLite) 2 else 3
        val radial = if (isLite) 8 else 10
        val startVert = mesh.vertCount
        val stride = radial + 1

        for (s in 0..stacks) {
            val t = s.toFloat() / stacks
            val c = Vec3.lerp(p0, p1, t)
            val bulge = sin(t * PI.toFloat()) * 0.15f
            val r = (r0 + (r1 - r0) * t) + bulge
            for (j in 0..radial) {
                val a = (TWO_PI * j / radial)
                val n = (sideU * cos(a) + orientedV * sin(a)).normalized()
                shadeAndPushVertex(
                    worldPos = c + n * r,
                    worldNormal = n,
                    baseR = baseR,
                    baseG = baseG,
                    baseB = baseB,
                    specStrength = 0.16f,
                    specTightness = 8,
                    rimStrength = 0.25f,
                    subsurface = subsurface,
                    cheekBlush = 0f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }
        for (s in 0 until stacks) {
            for (j in 0 until radial) {
                val v00 = startVert + s * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v10, v01, mesh)
                pushTri(v10, v11, v01, mesh)
            }
        }

        if (capStart) {
            val capC = shadeAndPushVertex(
                worldPos = p0 - axis * (r0 * 0.45f),
                worldNormal = axis * -1f,
                baseR = baseR,
                baseG = baseG,
                baseB = baseB,
                specStrength = 0.12f,
                specTightness = 8,
                rimStrength = 0.18f,
                subsurface = subsurface,
                cheekBlush = 0f,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
            for (j in 0 until radial) {
                pushTri(capC, startVert + j + 1, startVert + j, mesh)
            }
        }
        if (capEnd) {
            val endRow = startVert + stacks * stride
            val capC = shadeAndPushVertex(
                worldPos = p1 + axis * (r1 * 0.45f),
                worldNormal = axis,
                baseR = baseR,
                baseG = baseG,
                baseB = baseB,
                specStrength = 0.12f,
                specTightness = 8,
                rimStrength = 0.18f,
                subsurface = subsurface,
                cheekBlush = 0f,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
            for (j in 0 until radial) {
                pushTri(capC, endRow + j, endRow + j + 1, mesh)
            }
        }
    }

    fun buildSneaker3DMesh(
        foot: EvaluatedBone3D?,
        toe: EvaluatedBone3D?,
        isLeft: Boolean,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        if (foot == null) return
        val footTf = foot.transform
        val fwd = footTf.forwardVector()
        val up = footTf.upVector()
        val right = footTf.rightVector()
        val lengthZ = (toe?.endWorld?.minus(foot.startWorld)?.dot(fwd) ?: 5.6f).coerceIn(4.2f, 8.2f)
        val center = foot.startWorld + fwd * (lengthZ * 0.36f)
        val soleDrop = up * -2.1f

        val lat = if (isLite) 3 else 4
        val lon = if (isLite) 6 else 8

        // Sculpted crisp off-white chunky outsole
        buildOrientedEllipsoidMesh(
            center = center + soleDrop,
            axisX = right,
            axisY = up,
            axisZ = fwd,
            rx = 3.9f,
            ry = 1.6f,
            rz = lengthZ * 0.68f,
            latSteps = lat,
            lonSteps = lon,
            baseR = 0.94f,
            baseG = 0.96f,
            baseB = 0.99f,
            specStrength = 0.25f,
            specTightness = 8,
            rimStrength = 0.20f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )
        // Navy sneaker upper dome + tongue
        buildOrientedEllipsoidMesh(
            center = center - up * 0.35f,
            axisX = right,
            axisY = up,
            axisZ = fwd,
            rx = 3.6f,
            ry = 2.4f,
            rz = lengthZ * 0.62f,
            latSteps = lat,
            lonSteps = lon,
            baseR = 0.14f,
            baseG = 0.18f,
            baseB = 0.28f,
            specStrength = 0.34f,
            specTightness = 16,
            rimStrength = 0.28f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )
        // Side EchoTalk speed badge stripe (Rose on Left, Cyan on Right)
        val sideSign = if (isLeft) -1f else 1f
        buildOrientedEllipsoidMesh(
            center = center + right * (sideSign * 3.15f) - up * 0.35f,
            axisX = right,
            axisY = up,
            axisZ = fwd,
            rx = 0.65f,
            ry = 0.55f,
            rz = lengthZ * 0.38f,
            latSteps = 2,
            lonSteps = 4,
            baseR = if (isLeft) 0.91f else 0.22f,
            baseG = if (isLeft) 0.36f else 0.74f,
            baseB = if (isLeft) 0.62f else 0.97f,
            specStrength = 0.45f,
            specTightness = 16,
            rimStrength = 0.15f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )
    }

    fun buildArticulated3DHandMesh(
        handBone: EvaluatedBone3D,
        handPose: HandRigPose,
        isLeft: Boolean,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        val tf = handBone.transform
        val thumbDir = if (isLeft) 1f else -1f
        val skinR = 0.98f; val skinG = 0.79f; val skinB = 0.66f
        val spread = handPose.fingerSpread.coerceIn(0f, 1f)
        val grab = handPose.grabAmount.coerceIn(0f, 1f)

        // 1. 3D Sculpted Palm Dome
        buildEllipsoidMesh(
            parentTf = tf,
            localCenter = Vec3(0f, 1.35f, 0f),
            rx = 2.45f + handPose.openness * 0.32f,
            ry = 2.15f,
            rz = 1.28f,
            latSteps = if (isLite) 3 else 4,
            lonSteps = if (isLite) 5 else 6,
            baseR = skinR,
            baseG = skinG,
            baseB = skinB,
            specStrength = 0.22f,
            specTightness = 8,
            rimStrength = 0.24f,
            subsurface = 0.35f,
            bumpSeed = -1f,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )

        // 2. 4 Articulated 2-Phalanx 3D Fingers (Index, Middle, Ring, Pinky)
        for (i in 0 until 4) {
            val curl = when (i) {
                0 -> handPose.indexCurl
                1 -> handPose.middleCurl
                2 -> handPose.ringCurl
                else -> handPose.pinkyCurl
            }.coerceIn(0f, 1f)

            val kx = fingerKnuckleX[i] * thumbDir * (0.92f + handPose.openness * 0.14f)
            val ky = 2.65f - abs(fingerKnuckleX[i]) * 0.12f
            val basePt = Vec3(kx, ky, 0f)
            val fanRad = (fingerFans[i] * thumbDir) * (0.4f + spread * 0.8f) * DEG_TO_RAD
            val dirX = sin(fanRad)
            val proxAngle = curl * 1.15f
            val distAngle = proxAngle + curl * 1.1f

            val proxLen = fingerLengths[i] * 0.56f
            val distLen = fingerLengths[i] * 0.44f
            val midPt = Vec3(
                basePt.x + dirX * proxLen * cos(proxAngle * 0.5f),
                basePt.y + cos(fanRad) * proxLen * cos(proxAngle),
                basePt.z + proxLen * sin(proxAngle) * (0.85f + grab * 0.2f)
            )
            val tipPt = Vec3(
                midPt.x + dirX * distLen * cos(distAngle * 0.4f),
                midPt.y + cos(fanRad) * distLen * cos(distAngle),
                midPt.z + distLen * sin(distAngle)
            )

            val r = fingerRadii[i]
            buildLimbTubeMesh(
                p0 = tf.transformPoint(basePt),
                p1 = tf.transformPoint(midPt),
                r0 = r,
                r1 = r * 0.88f,
                baseR = skinR,
                baseG = skinG,
                baseB = skinB,
                isLite = true,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh,
                capStart = false,
                capEnd = true,
                subsurface = 0.32f
            )
            buildLimbTubeMesh(
                p0 = tf.transformPoint(midPt),
                p1 = tf.transformPoint(tipPt),
                r0 = r * 0.86f,
                r1 = r * 0.70f,
                baseR = 0.99f,
                baseG = 0.84f,
                baseB = 0.72f,
                isLite = true,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh,
                capStart = false,
                capEnd = true,
                subsurface = 0.35f
            )
        }

        // 3. Opposable 3D Thumb
        val tCurl = handPose.thumbCurl.coerceIn(0f, 1f)
        val tBase = Vec3(thumbDir * 2.15f, 0.55f, 0.35f)
        val tMid = Vec3(
            thumbDir * (2.95f - tCurl * 0.7f),
            1.45f + tCurl * 0.35f,
            0.75f + tCurl * 0.65f
        )
        val tTip = Vec3(
            thumbDir * (3.65f - tCurl * 2.4f),
            2.15f + tCurl * 0.45f,
            0.95f + tCurl * 1.35f
        )
        buildLimbTubeMesh(
            p0 = tf.transformPoint(tBase),
            p1 = tf.transformPoint(tMid),
            r0 = 0.72f,
            r1 = 0.64f,
            baseR = skinR,
            baseG = skinG,
            baseB = skinB,
            isLite = true,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            capStart = false,
            capEnd = true,
            subsurface = 0.35f
        )
        buildLimbTubeMesh(
            p0 = tf.transformPoint(tMid),
            p1 = tf.transformPoint(tTip),
            r0 = 0.62f,
            r1 = 0.52f,
            baseR = 0.99f,
            baseG = 0.84f,
            baseB = 0.72f,
            isLite = true,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            capStart = false,
            capEnd = true,
            subsurface = 0.35f
        )
    }

    private fun buildEllipsoidMesh(
        parentTf: Transform3D,
        localCenter: Vec3,
        rx: Float,
        ry: Float,
        rz: Float,
        latSteps: Int,
        lonSteps: Int,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        specStrength: Float,
        specTightness: Int,
        rimStrength: Float,
        subsurface: Float,
        bumpSeed: Float,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer,
        layer: Int = Mesh3DBuffer.LAYER_BODY
    ) {
        val startVert = mesh.vertCount
        val stride = lonSteps + 1

        for (i in 0..latSteps) {
            val lat = -HALF_PI + (PI.toFloat() * i / latSteps)
            val sinLat = sin(lat); val cosLat = cos(lat)
            for (j in 0..lonSteps) {
                val lon = (TWO_PI * j / lonSteps)
                val sinLon = sin(lon); val cosLon = cos(lon)

                val nx = cosLat * sinLon
                val ny = sinLat
                val nz = cosLat * cosLon
                val bump = if (bumpSeed >= 0f) {
                    1f + 0.16f * sin(nx * 5.6f + bumpSeed) * cos(ny * 4.8f - bumpSeed) +
                        0.09f * sin((nx * 0.7f + nz * 0.7f) * 6.4f + bumpSeed * 1.7f)
                } else 1f
                // Warm copper-chestnut hair sheen toward upper crest of sculpted curls
                val tipWarmth = if (bumpSeed >= 0f && ny < -0.10f) 1f + (-ny - 0.10f) * 0.28f else 1f

                val lp = Vec3(
                    localCenter.x + nx * rx * bump,
                    localCenter.y + ny * ry * bump,
                    localCenter.z + nz * rz * bump
                )
                val ln = Vec3(nx / rx, ny / ry, nz / rz).normalized()

                shadeAndPushVertex(
                    worldPos = parentTf.transformPoint(lp),
                    worldNormal = parentTf.rotation.rotateVec(ln).normalized(),
                    baseR = (baseR * tipWarmth).coerceAtMost(1f),
                    baseG = (baseG * (0.96f + (tipWarmth - 1f) * 0.7f)).coerceAtMost(1f),
                    baseB = (baseB * (0.94f + (tipWarmth - 1f) * 0.4f)).coerceAtMost(1f),
                    specStrength = specStrength,
                    specTightness = specTightness,
                    rimStrength = rimStrength,
                    subsurface = subsurface,
                    cheekBlush = 0f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }
        for (i in 0 until latSteps) {
            for (j in 0 until lonSteps) {
                val v00 = startVert + i * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v10, v01, mesh, layer)
                pushTri(v10, v11, v01, mesh, layer)
            }
        }
    }

    private fun buildOrientedEllipsoidMesh(
        center: Vec3,
        axisX: Vec3,
        axisY: Vec3,
        axisZ: Vec3,
        rx: Float,
        ry: Float,
        rz: Float,
        latSteps: Int,
        lonSteps: Int,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        specStrength: Float,
        specTightness: Int,
        rimStrength: Float,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        val startVert = mesh.vertCount
        val stride = lonSteps + 1

        for (i in 0..latSteps) {
            val lat = -HALF_PI + (PI.toFloat() * i / latSteps)
            val sinLat = sin(lat); val cosLat = cos(lat)
            for (j in 0..lonSteps) {
                val lon = (TWO_PI * j / lonSteps)
                val sinLon = sin(lon); val cosLon = cos(lon)

                val nx = cosLat * sinLon
                val ny = sinLat
                val nz = cosLat * cosLon

                val worldPos = center + axisX * (nx * rx) + axisY * (ny * ry) + axisZ * (nz * rz)
                val worldNorm = (axisX * (nx / rx) + axisY * (ny / ry) + axisZ * (nz / rz)).normalized()

                shadeAndPushVertex(
                    worldPos = worldPos,
                    worldNormal = worldNorm,
                    baseR = baseR,
                    baseG = baseG,
                    baseB = baseB,
                    specStrength = specStrength,
                    specTightness = specTightness,
                    rimStrength = rimStrength,
                    subsurface = 0f,
                    cheekBlush = 0f,
                    cam = cam,
                    originX = originX,
                    originY = originY,
                    u = u,
                    mesh = mesh
                )
            }
        }
        for (i in 0 until latSteps) {
            for (j in 0 until lonSteps) {
                val v00 = startVert + i * stride + j
                val v10 = v00 + 1
                val v01 = v00 + stride
                val v11 = v01 + 1
                pushTri(v00, v10, v01, mesh)
                pushTri(v10, v11, v01, mesh)
            }
        }
    }
}
