package co.znxdnd.echotalk.companion.renderer

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import co.znxdnd.echotalk.companion.facial.FacialGeometry
import co.znxdnd.echotalk.companion.rig.CameraView3D
import co.znxdnd.echotalk.companion.rig.CharacterRigPose
import co.znxdnd.echotalk.companion.rig.EvaluatedBone3D
import co.znxdnd.echotalk.companion.rig.SkeletonBones3D
import co.znxdnd.echotalk.companion.rig.SolvedCharacter3DPose
import co.znxdnd.echotalk.companion.rig.Transform3D
import co.znxdnd.echotalk.companion.rig.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * True real-time 3D triangle-mesh GPU-accelerated character renderer.
 * Constructs procedural 3D meshes (sculpted cheeks/chin cranium, protruding 3D nose,
 * 15 bumpy curly hair spheres, bell-profile hoodie lathe + cowl torus + pocket, tapered
 * cylindrical limbs, sculpted sneakers, and articulated 5-finger 3D hands), shades every
 * vertex with Blinn-Phong + Fresnel rim + subsurface wrap lighting, back-face culls and
 * Z-sorts visible triangles in pre-allocated primitive buffers, and interleaves 3D-surface
 * projected facial features, live chest audio equalizer, drawstrings, and FX particles.
 */
internal object Character3DRenderer {

    private const val RAD_TO_DEG = (180.0 / PI).toFloat()

    // Iterative quicksort stack reused on main UI DrawScope (zero heap allocation)
    private val qsLeft = IntArray(64)
    private val qsRight = IntArray(64)

    fun drawSolved3DCharacter(
        drawScope: DrawScope,
        pose: CharacterRigPose,
        pose3D: SolvedCharacter3DPose,
        originX: Float,
        originY: Float,
        u: Float,
        cache: CharacterDrawCache,
        isLite: Boolean,
        showCues: Boolean = true,
        dtSec: Float = 0.016f
    ) {
        val bones = pose3D.evaluatedBones
        if (bones.isEmpty()) return

        val cam = CameraView3D(
            viewYawDeg = pose3D.cameraYawDeg,
            viewPitchDeg = pose3D.cameraPitchDeg
        )

        fun toScreen(world: Vec3): CameraView3D.ProjectedPoint {
            val p = cam.project(world)
            return CameraView3D.ProjectedPoint(
                x = originX + p.x * u,
                y = originY + p.y * u,
                depthZ = p.depthZ,
                perspectiveScale = p.perspectiveScale
            )
        }

        // 1. Projected Ground Contact Shadow locked to floor plane (y = 1.6f)
        val pelvisMid = bones[SkeletonBones3D.PELVIS]?.startWorld ?: Vec3(0f, -24f, 0f)
        val rootElevation = (-((bones[SkeletonBones3D.ROOT]?.transform?.position?.y) ?: 0f)).coerceAtLeast(0f)
        val shadowProj = toScreen(Vec3(pelvisMid.x, 1.6f, pelvisMid.z))
        val elevationAtten = (1f - rootElevation * 0.022f).coerceIn(0.42f, 1.0f)
        val shadowScale = (pose.groundShadowScale * elevationAtten).coerceIn(0.38f, 1.45f) * shadowProj.perspectiveScale
        val shadowAlpha = (pose.groundShadowAlpha * elevationAtten).coerceIn(0.04f, 0.55f)
        val shadowR = (22f * u * shadowScale).coerceAtLeast(1f)
        drawScope.drawOval(
            color = Color.Black.copy(alpha = shadowAlpha * 0.58f),
            topLeft = Offset(shadowProj.x - shadowR, shadowProj.y - shadowR * 0.22f),
            size = Size(shadowR * 2f, shadowR * 0.44f)
        )
        if (!isLite) {
            drawScope.drawOval(
                color = Color.Black.copy(alpha = shadowAlpha * 0.35f),
                topLeft = Offset(shadowProj.x - shadowR * 0.7f, shadowProj.y - shadowR * 0.15f),
                size = Size(shadowR * 1.4f, shadowR * 0.30f)
            )
        }

        // 2. Build Complete 3D Character Triangle Mesh into pre-allocated Mesh3DBuffer
        val mesh = cache.mesh3D
        mesh.reset()

        val chestTf = bones[SkeletonBones3D.SPINE_CHEST]?.transform ?: Transform3D(Vec3(0f, -38f, 0f))
        val pelvisTf = bones[SkeletonBones3D.PELVIS]?.transform ?: Transform3D(Vec3(0f, -24f, 0f))
        val headTf = bones[SkeletonBones3D.HEAD]?.transform ?: Transform3D(Vec3(0f, -63f, 0f))
        val hairTf = bones[SkeletonBones3D.HAIR_CROWN]?.transform ?: headTf

        // Torso, Hood Cowl, Pocket
        Character3DMeshBuilder.buildTorsoAndHoodieMesh(
            pelvisTf = pelvisTf,
            chestTf = chestTf,
            pose = pose,
            isLite = isLite,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )

        // Neck (tapered natural boyish proportion entering hoodie cowl)
        val faceGeom = (pose.facialRig?.geometry ?: FacialGeometry.paramsFor(pose.faceShape)).clamped()
        val neckBone = bones[SkeletonBones3D.NECK]
        Character3DMeshBuilder.buildLimbTubeMesh(
            p0 = neckBone?.startWorld ?: chestTf.position,
            p1 = neckBone?.endWorld ?: (chestTf.position + Vec3(0f, -6f, 0f)),
            r0 = 3.85f * faceGeom.neckRadiusScale,
            r1 = 3.25f * faceGeom.neckRadiusScale,
            baseR = 0.90f,
            baseG = 0.67f,
            baseB = 0.54f,
            isLite = isLite,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            capStart = false,
            capEnd = false,
            subsurface = 0.36f
        )

        // Cranium, Ears, Protruding 3D Nose & Tousled Warm Chestnut Hair Locks
        Character3DMeshBuilder.buildHeadCraniumMesh(
            headTf = headTf,
            blushStrength = pose.facialRig?.cheek?.blush ?: pose.expression.cheekBlush,
            isLite = isLite,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            geometry = faceGeom
        )
        Character3DMeshBuilder.buildNoseAndEarsMesh(
            headTf = headTf,
            isLite = isLite,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh,
            geometry = faceGeom
        )
        Character3DMeshBuilder.buildHairCurlsMesh(
            hairTf = hairTf,
            pose = pose,
            isLite = isLite,
            cam = cam,
            originX = originX,
            originY = originY,
            u = u,
            mesh = mesh
        )

        // Legs & Sculpted 3D Sneakers
        addLegChainMesh(bones[SkeletonBones3D.LEFT_THIGH], bones[SkeletonBones3D.LEFT_SHIN], bones[SkeletonBones3D.LEFT_FOOT], bones[SkeletonBones3D.LEFT_TOE], true, isLite, cam, originX, originY, u, mesh)
        addLegChainMesh(bones[SkeletonBones3D.RIGHT_THIGH], bones[SkeletonBones3D.RIGHT_SHIN], bones[SkeletonBones3D.RIGHT_FOOT], bones[SkeletonBones3D.RIGHT_TOE], false, isLite, cam, originX, originY, u, mesh)

        // Arms & Articulated 5-Finger 3D Hands
        addArmChainMesh(bones[SkeletonBones3D.LEFT_UPPER_ARM], bones[SkeletonBones3D.LEFT_FOREARM], bones[SkeletonBones3D.LEFT_HAND], pose3D.leftHandPose, true, isLite, cam, originX, originY, u, mesh)
        addArmChainMesh(bones[SkeletonBones3D.RIGHT_UPPER_ARM], bones[SkeletonBones3D.RIGHT_FOREARM], bones[SkeletonBones3D.RIGHT_HAND], pose3D.rightHandPose, false, isLite, cam, originX, originY, u, mesh)

        // 3. Backface-Cull & Depth-Sort Visible Triangles Back-to-Front
        val visCount = cullAndSortTriangles(mesh)
        if (visCount == 0) return
        mesh.triFlushed.fill(false, 0, mesh.triCount)

        // 4. Determine Depth Hooks for Curved 3D Face, Layered Nose/Bangs & Reactive Hoodie Chest
        val viewHeadFwd = cam.rotateIntoView(headTf.forwardVector())
        val viewTorsoFwd = cam.rotateIntoView(chestTf.forwardVector())
        val hasChestHook = viewTorsoFwd.z > 0.14f
        val hasFaceHook = viewHeadFwd.z > -0.16f
        val chestHookZ = cam.rotateIntoView(chestTf.transformPoint(Vec3(0f, 0f, 10.1f))).z
        val headMidPlaneZ = cam.rotateIntoView(headTf.transformPoint(Vec3(0f, 0f, 12.0f))).z

        cache.androidPaint.reset()
        cache.androidPaint.isAntiAlias = true
        cache.androidPaint.color = android.graphics.Color.WHITE

        if (!hasFaceHook) {
            if (hasChestHook) {
                flushTrianglesFiltered(drawScope, mesh, cache, visCount, Mesh3DBuffer.MASK_ALL, chestHookZ)
                draw3DChestDetails(drawScope, chestTf, viewTorsoFwd, pose, cam, originX, originY, u, cache)
            }
            flushTrianglesFiltered(drawScope, mesh, cache, visCount, Mesh3DBuffer.MASK_ALL, Float.POSITIVE_INFINITY)
        } else {
            val chestFirst = !hasChestHook || chestHookZ <= headMidPlaneZ
            if (chestFirst) {
                if (hasChestHook) {
                    flushTrianglesFiltered(
                        drawScope, mesh, cache, visCount,
                        Mesh3DBuffer.MASK_BODY or Mesh3DBuffer.MASK_HEAD_BASE,
                        chestHookZ
                    )
                    draw3DChestDetails(drawScope, chestTf, viewTorsoFwd, pose, cam, originX, originY, u, cache)
                }
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_BODY or Mesh3DBuffer.MASK_HEAD_BASE,
                    headMidPlaneZ
                )
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_HEAD_BASE,
                    Float.POSITIVE_INFINITY
                )
                draw3DCurvedFaceDetails(drawScope, headTf, pose, cam, originX, originY, u, cache, isLite)
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_NOSE or Mesh3DBuffer.MASK_FRONT_HAIR,
                    Float.POSITIVE_INFINITY
                )
            } else {
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_BODY or Mesh3DBuffer.MASK_HEAD_BASE,
                    headMidPlaneZ
                )
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_HEAD_BASE,
                    Float.POSITIVE_INFINITY
                )
                draw3DCurvedFaceDetails(drawScope, headTf, pose, cam, originX, originY, u, cache, isLite)
                flushTrianglesFiltered(
                    drawScope, mesh, cache, visCount,
                    Mesh3DBuffer.MASK_NOSE or Mesh3DBuffer.MASK_FRONT_HAIR,
                    Float.POSITIVE_INFINITY
                )
                if (hasChestHook) {
                    flushTrianglesFiltered(drawScope, mesh, cache, visCount, Mesh3DBuffer.MASK_BODY, chestHookZ)
                    draw3DChestDetails(drawScope, chestTf, viewTorsoFwd, pose, cam, originX, originY, u, cache)
                }
            }
            // Flush remaining foreground limbs/hands in front of face/nose/bangs
            flushTrianglesFiltered(drawScope, mesh, cache, visCount, Mesh3DBuffer.MASK_ALL, Float.POSITIVE_INFINITY)
        }

        // 5. Real-Time Pooled FX Particles (Sparkles, Hearts, Speed Streaks, Landing Dust, Notes, Sleep Orbs)
        if (showCues) {
            val headScreen = toScreen(headTf.position)
            cache.fxParticles.stepAndEmit(
                dtSec = dtSec,
                footX = shadowProj.x,
                footY = shadowProj.y,
                headX = headScreen.x,
                headY = headScreen.y - 12f * u * headScreen.perspectiveScale,
                u = u,
                pose = pose
            )
            cache.fxParticles.draw(drawScope, u, cache)
        }
    }

    private fun addLegChainMesh(
        thigh: EvaluatedBone3D?,
        shin: EvaluatedBone3D?,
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
        if (thigh != null) {
            Character3DMeshBuilder.buildLimbTubeMesh(
                p0 = thigh.startWorld,
                p1 = thigh.endWorld,
                r0 = 5.4f,
                r1 = 4.6f,
                baseR = 0.16f,
                baseG = 0.20f,
                baseB = 0.28f,
                isLite = isLite,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
        }
        if (shin != null) {
            Character3DMeshBuilder.buildLimbTubeMesh(
                p0 = shin.startWorld,
                p1 = shin.endWorld,
                r0 = 4.5f,
                r1 = 3.8f,
                baseR = 0.14f,
                baseG = 0.17f,
                baseB = 0.25f,
                isLite = isLite,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
        }
        Character3DMeshBuilder.buildSneaker3DMesh(foot, toe, isLeft, isLite, cam, originX, originY, u, mesh)
    }

    private fun addArmChainMesh(
        upper: EvaluatedBone3D?,
        fore: EvaluatedBone3D?,
        hand: EvaluatedBone3D?,
        handPose: co.znxdnd.echotalk.companion.rig.HandRigPose,
        isLeft: Boolean,
        isLite: Boolean,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        mesh: Mesh3DBuffer
    ) {
        if (upper != null) {
            Character3DMeshBuilder.buildLimbTubeMesh(
                p0 = upper.startWorld,
                p1 = upper.endWorld,
                r0 = 4.6f,
                r1 = 4.2f,
                baseR = 0.16f,
                baseG = 0.19f,
                baseB = 0.29f,
                isLite = isLite,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
        }
        if (fore != null) {
            Character3DMeshBuilder.buildLimbTubeMesh(
                p0 = fore.startWorld,
                p1 = fore.endWorld,
                r0 = 4.2f,
                r1 = 3.7f,
                baseR = 0.15f,
                baseG = 0.18f,
                baseB = 0.27f,
                isLite = isLite,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
        }
        if (hand != null) {
            Character3DMeshBuilder.buildArticulated3DHandMesh(
                handBone = hand,
                handPose = handPose,
                isLeft = isLeft,
                isLite = isLite,
                cam = cam,
                originX = originX,
                originY = originY,
                u = u,
                mesh = mesh
            )
        }
    }

    private fun cullAndSortTriangles(mesh: Mesh3DBuffer): Int {
        val total = mesh.triCount
        var visCount = 0
        val xy = mesh.screenXY
        val z = mesh.depthZ
        val v0Arr = mesh.triV0
        val v1Arr = mesh.triV1
        val v2Arr = mesh.triV2
        val depths = mesh.triDepth
        val order = mesh.visibleOrder

        for (t in 0 until total) {
            val i0 = v0Arr[t]; val i1 = v1Arr[t]; val i2 = v2Arr[t]
            val x0 = xy[i0 * 2]; val y0 = xy[i0 * 2 + 1]
            val x1 = xy[i1 * 2]; val y1 = xy[i1 * 2 + 1]
            val x2 = xy[i2 * 2]; val y2 = xy[i2 * 2 + 1]
            // Screen-space cross product > 0 keeps outward front-facing triangles only
            val cross = (x1 - x0) * (y2 - y0) - (y1 - y0) * (x2 - x0)
            if (cross > 0.01f) {
                depths[t] = (z[i0] + z[i1] + z[i2]) * 0.33333334f
                order[visCount++] = t
            }
        }
        if (visCount > 1) {
            quicksortVisible(order, depths, visCount)
        }
        mesh.visibleTriCount = visCount
        return visCount
    }

    private fun quicksortVisible(order: IntArray, depths: FloatArray, count: Int) {
        var top = 0
        qsLeft[0] = 0
        qsRight[0] = count - 1
        while (top >= 0) {
            val lo = qsLeft[top]
            val hi = qsRight[top]
            top--
            if (hi - lo <= 16) {
                for (i in (lo + 1)..hi) {
                    val key = order[i]
                    val keyD = depths[key]
                    var j = i - 1
                    while (j >= lo && depths[order[j]] > keyD) {
                        order[j + 1] = order[j]
                        j--
                    }
                    order[j + 1] = key
                }
                continue
            }
            val pivotIdx = order[(lo + hi) ushr 1]
            val pivotD = depths[pivotIdx]
            var i = lo
            var j = hi
            while (i <= j) {
                while (depths[order[i]] < pivotD) i++
                while (depths[order[j]] > pivotD) j--
                if (i <= j) {
                    val tmp = order[i]; order[i] = order[j]; order[j] = tmp
                    i++; j--
                }
            }
            if (lo < j && top + 1 < qsLeft.size) {
                top++
                qsLeft[top] = lo
                qsRight[top] = j
            }
            if (i < hi && top + 1 < qsLeft.size) {
                top++
                qsLeft[top] = i
                qsRight[top] = hi
            }
        }
    }

    private fun flushTrianglesFiltered(
        drawScope: DrawScope,
        mesh: Mesh3DBuffer,
        cache: CharacterDrawCache,
        visCount: Int,
        layerMask: Int,
        maxDepthZ: Float
    ) {
        var idxCursor = 0
        val order = mesh.visibleOrder
        val depths = mesh.triDepth
        val layers = mesh.triLayer
        val flushed = mesh.triFlushed
        val v0 = mesh.triV0; val v1 = mesh.triV1; val v2 = mesh.triV2
        val out = mesh.sortedIndices

        for (cursor in 0 until visCount) {
            val t = order[cursor]
            if (depths[t] > maxDepthZ) break
            if (flushed[t]) continue
            if (((1 shl layers[t]) and layerMask) == 0) continue
            flushed[t] = true
            out[idxCursor++] = v0[t].toShort()
            out[idxCursor++] = v1[t].toShort()
            out[idxCursor++] = v2[t].toShort()
        }
        if (idxCursor > 0) {
            drawScope.drawContext.canvas.nativeCanvas.drawVertices(
                android.graphics.Canvas.VertexMode.TRIANGLES,
                mesh.vertCount * 2,
                mesh.screenXY,
                0,
                null,
                0,
                mesh.vertColors,
                0,
                out,
                0,
                idxCursor,
                cache.androidPaint
            )
        }
    }

    /**
     * Projects hoodie drawstring cords and reactive audio equalizer bars onto the 3D chest dome.
     */
    private fun draw3DChestDetails(
        drawScope: DrawScope,
        chestTf: Transform3D,
        viewTorsoFwd: Vec3,
        pose: CharacterRigPose,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        cache: CharacterDrawCache
    ) {
        val proj = cam.project(chestTf.transformPoint(Vec3(0f, 0.8f, 9.6f)))
        val cx = originX + proj.x * u
        val cy = originY + proj.y * u
        val sc = u * proj.perspectiveScale
        val viewUp = cam.rotateIntoView(chestTf.upVector())
        val rollDeg = atan2(-viewUp.x, -viewUp.y) * RAD_TO_DEG
        val foreshortenX = viewTorsoFwd.z.coerceIn(0.18f, 1.0f)

        drawScope.withTransform({
            translate(left = cx, top = cy)
            rotate(degrees = rollDeg, pivot = Offset.Zero)
            scale(scaleX = foreshortenX, scaleY = 1f, pivot = Offset.Zero)
        }) {
            // Reactive EchoTalks Audio Waveform Equalizer
            val barW = 1.05f * sc
            val gap = 1.05f * sc
            for (i in 0 until 4) {
                val ratio = when (i) {
                    0 -> pose.chestWave0
                    1 -> pose.chestWave1
                    2 -> pose.chestWave2
                    else -> pose.chestWave3
                }
                val bh = 4.4f * sc * ratio
                val bx = 2.6f * sc + i * (barW + gap)
                drawRoundRect(
                    color = if (i % 2 == 0) cache.sneakerAccent else cache.accentCyan,
                    topLeft = Offset(bx, 1.6f * sc - bh * 0.5f),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW * 0.5f)
                )
            }

            // Swinging drawstring cords with dual-tone aglets
            withTransform({
                translate(left = -3.6f * sc, top = -2.2f * sc)
                rotate(degrees = pose.clothing.leftDrawstringDeg, pivot = Offset.Zero)
            }) {
                val cord = cache.cordPath
                cord.reset()
                cord.moveTo(0f, 0f)
                cord.quadraticTo(-1.0f * sc, 3.8f * sc, -0.45f * sc, 7.6f * sc)
                drawPath(path = cord, color = cache.hoodieCord, style = Stroke(width = 1.05f * sc, cap = StrokeCap.Round))
                drawCircle(color = cache.sneakerAccent, radius = 0.85f * sc, center = Offset(-0.45f * sc, 7.9f * sc))
            }
            withTransform({
                translate(left = 3.6f * sc, top = -2.2f * sc)
                rotate(degrees = pose.clothing.rightDrawstringDeg, pivot = Offset.Zero)
            }) {
                val cord = cache.cordPath
                cord.reset()
                cord.moveTo(0f, 0f)
                cord.quadraticTo(1.0f * sc, 3.8f * sc, 0.45f * sc, 7.6f * sc)
                drawPath(path = cord, color = cache.hoodieCord, style = Stroke(width = 1.05f * sc, cap = StrokeCap.Round))
                drawCircle(color = cache.accentCyan, radius = 0.85f * sc, center = Offset(0.45f * sc, 7.9f * sc))
            }
        }
    }

    /**
     * Projects each eye, eyebrow, cheek blush, and mouth individually onto the true spherical
     * 3D head dome, smoothly foreshortening and wrapping around cheek curvature across Front, 3/4, and Side views.
     */
    private fun draw3DCurvedFaceDetails(
        drawScope: DrawScope,
        headTf: Transform3D,
        pose: CharacterRigPose,
        cam: CameraView3D,
        originX: Float,
        originY: Float,
        u: Float,
        cache: CharacterDrawCache,
        isLite: Boolean
    ) {
        val expr = pose.expression
        val rig = pose.facialRig
        val geom = (rig?.geometry ?: FacialGeometry.paramsFor(pose.faceShape)).clamped()
        val viewHeadUp = cam.rotateIntoView(headTf.upVector())
        val rollDeg = atan2(-viewHeadUp.x, -viewHeadUp.y) * RAD_TO_DEG
        val gazeShiftX = pose.headTurnRatio * 1.4f
        val gazeShiftY = pose.headNodDeg * 0.14f

        // Helper projecting a point on the 3D head surface along with its local outward visibility
        fun projectSurfaceFeature(lx: Float, ly: Float, lz: Float): Triple<Offset, Float, Float> {
            val localPos = Vec3(lx, ly, lz)
            val p = cam.project(headTf.transformPoint(localPos))
            val nView = cam.rotateIntoView(headTf.rotation.rotateVec(localPos.normalized()))
            return Triple(Offset(originX + p.x * u, originY + p.y * u), u * p.perspectiveScale, nView.z)
        }

        // Soft warm cheek subsurface blush ovals on curved malar mounds
        val blushVal = rig?.cheek?.blush ?: expr.cheekBlush
        val cheekRaiseL = rig?.cheek?.leftRaise ?: 0f
        val cheekRaiseR = rig?.cheek?.rightRaise ?: 0f
        if (blushVal > 0.04f) {
            val cheekX = 10.2f * geom.headWidthScale
            val (lCheekPos, lCheekScale, lCheekVis) = projectSurfaceFeature(-cheekX + gazeShiftX * 0.5f, 3.0f - cheekRaiseL * 0.7f + gazeShiftY, 15.2f)
            if (lCheekVis > 0.14f) {
                val fh = lCheekVis.coerceIn(0.24f, 1.0f)
                drawScope.withTransform({
                    translate(left = lCheekPos.x, top = lCheekPos.y)
                    rotate(degrees = rollDeg, pivot = Offset.Zero)
                    scale(scaleX = fh, scaleY = 1f, pivot = Offset.Zero)
                }) {
                    drawOval(
                        color = cache.blushPink.copy(alpha = (0.12f + blushVal * 0.22f) * lCheekVis),
                        topLeft = Offset(-3.8f * lCheekScale, -2.0f * lCheekScale),
                        size = Size(7.6f * lCheekScale, 4.0f * lCheekScale)
                    )
                }
            }
            val (rCheekPos, rCheekScale, rCheekVis) = projectSurfaceFeature(cheekX + gazeShiftX * 0.5f, 3.0f - cheekRaiseR * 0.7f + gazeShiftY, 15.2f)
            if (rCheekVis > 0.14f) {
                val fh = rCheekVis.coerceIn(0.24f, 1.0f)
                drawScope.withTransform({
                    translate(left = rCheekPos.x, top = rCheekPos.y)
                    rotate(degrees = rollDeg, pivot = Offset.Zero)
                    scale(scaleX = fh, scaleY = 1f, pivot = Offset.Zero)
                }) {
                    drawOval(
                        color = cache.blushPink.copy(alpha = (0.12f + blushVal * 0.22f) * rCheekVis),
                        topLeft = Offset(-3.8f * rCheekScale, -2.0f * rCheekScale),
                        size = Size(7.6f * rCheekScale, 4.0f * rCheekScale)
                    )
                }
            }
        }

        val eyeX = 7.5f * geom.eyeSpacingScale * geom.headWidthScale
        val eyeZ = 16.5f
        val lOpen = (rig?.eyelid?.effectiveLeftOpenness ?: (expr.leftEyeOpenness * (1f - pose.blinkClosure))).coerceIn(0f, 1.25f)
        val rOpen = (rig?.eyelid?.effectiveRightOpenness ?: (expr.rightEyeOpenness * (1f - pose.blinkClosure))).coerceIn(0f, 1.25f)
        val lSquint = rig?.eyelid?.leftLowerRaise ?: expr.eyeSquint
        val rSquint = rig?.eyelid?.rightLowerRaise ?: expr.eyeSquint
        val lHappyArc = rig?.eyelid?.leftHappyArc ?: (if (expr.mouthCurve > 0.72f && expr.eyeSquint > 0.45f) expr.eyeSquint else 0f)
        val rHappyArc = rig?.eyelid?.rightHappyArc ?: lHappyArc
        val pupilSc = (rig?.eye?.pupilScale ?: expr.pupilScale)
        val lookX = rig?.eye?.gazeX ?: pose.eyeLookX
        val lookY = rig?.eye?.gazeY ?: pose.eyeLookY
        val sparkle = rig?.eye?.sparkle ?: expr.sparkleEyes
        val lBrowLift = rig?.eyebrow?.leftLift ?: expr.leftBrowLift
        val rBrowLift = rig?.eyebrow?.rightLift ?: expr.rightBrowLift
        val lBrowTilt = rig?.eyebrow?.leftTilt ?: expr.leftBrowTilt
        val rBrowTilt = rig?.eyebrow?.rightTilt ?: expr.rightBrowTilt
        val browThick = rig?.eyebrow?.thicknessScale ?: 1f
        val innerFurrow = rig?.eyebrow?.innerFurrow ?: (-(lBrowTilt + rBrowTilt) * 0.5f).coerceIn(0f, 1f)

        // Left & Right 3D Curved Sculpted Eyes
        val (lEyePos, lEyeScale, lEyeVis) = projectSurfaceFeature(-eyeX + gazeShiftX, -1.2f + gazeShiftY, eyeZ)
        if (lEyeVis > 0.05f) {
            val foreshorten = lEyeVis.coerceIn(0.24f, 1.0f)
            drawScope.withTransform({
                translate(left = lEyePos.x, top = lEyePos.y)
                rotate(degrees = rollDeg, pivot = Offset.Zero)
                scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawSculptedPixarEye(
                    s = lEyeScale * geom.eyeScale,
                    isLeft = true,
                    openness = lOpen,
                    squint = lSquint,
                    happyArc = lHappyArc,
                    browTilt = lBrowTilt,
                    pupilScale = pupilSc,
                    lookX = lookX,
                    lookY = lookY,
                    sparkle = sparkle,
                    visZ = lEyeVis,
                    cache = cache,
                    isLite = isLite
                )
            }
        }

        val (rEyePos, rEyeScale, rEyeVis) = projectSurfaceFeature(eyeX + gazeShiftX, -1.2f + gazeShiftY, eyeZ)
        if (rEyeVis > 0.05f) {
            val foreshorten = rEyeVis.coerceIn(0.24f, 1.0f)
            drawScope.withTransform({
                translate(left = rEyePos.x, top = rEyePos.y)
                rotate(degrees = rollDeg, pivot = Offset.Zero)
                scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawSculptedPixarEye(
                    s = rEyeScale * geom.eyeScale,
                    isLeft = false,
                    openness = rOpen,
                    squint = rSquint,
                    happyArc = rHappyArc,
                    browTilt = rBrowTilt,
                    pupilScale = pupilSc,
                    lookX = lookX,
                    lookY = lookY,
                    sparkle = sparkle,
                    visZ = rEyeVis,
                    cache = cache,
                    isLite = isLite
                )
            }
        }

        // Thick Tapered Organic Dark-Brown Eyebrows wrapped on upper brow ridge
        val browEyeClearance = (geom.eyeScale - 1f).coerceAtLeast(0f) * 3.6f
        val (lBrowPos, lBrowScale, lBrowVis) = projectSurfaceFeature(-eyeX + gazeShiftX, -8.5f - browEyeClearance - lBrowLift * 2.3f + gazeShiftY, 15.1f)
        if (lBrowVis > 0.06f) {
            val foreshorten = lBrowVis.coerceIn(0.24f, 1.0f)
            drawScope.withTransform({
                translate(left = lBrowPos.x, top = lBrowPos.y)
                rotate(degrees = rollDeg, pivot = Offset.Zero)
                scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawSculptedPixarBrow(
                    s = lBrowScale,
                    tilt = lBrowTilt,
                    lift = lBrowLift,
                    innerFurrow = innerFurrow,
                    thicknessScale = browThick,
                    isLeft = true,
                    cache = cache,
                    isLite = isLite
                )
            }
        }

        val (rBrowPos, rBrowScale, rBrowVis) = projectSurfaceFeature(eyeX + gazeShiftX, -8.5f - browEyeClearance - rBrowLift * 2.3f + gazeShiftY, 15.1f)
        if (rBrowVis > 0.06f) {
            val foreshorten = rBrowVis.coerceIn(0.24f, 1.0f)
            drawScope.withTransform({
                translate(left = rBrowPos.x, top = rBrowPos.y)
                rotate(degrees = rollDeg, pivot = Offset.Zero)
                scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawSculptedPixarBrow(
                    s = rBrowScale,
                    tilt = rBrowTilt,
                    lift = rBrowLift,
                    innerFurrow = innerFurrow,
                    thicknessScale = browThick,
                    isLeft = false,
                    cache = cache,
                    isLite = isLite
                )
            }
        }

        // Sculpted 3D Mouth with Cupid's-Bow Upper Lip, Warm Lower Lip, Teeth & Tongue
        val (mouthPos, mouthScale, mouthVis) = projectSurfaceFeature(gazeShiftX * 0.6f, 7.6f * geom.headHeightScale + gazeShiftY, 16.3f)
        if (mouthVis > -0.08f) {
            val foreshorten = mouthVis.coerceIn(0.22f, 1.0f)
            drawScope.withTransform({
                translate(left = mouthPos.x, top = mouthPos.y)
                rotate(degrees = rollDeg, pivot = Offset.Zero)
                scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset.Zero)
            }) {
                drawSculptedPixarMouth(
                    s = mouthScale,
                    expr = expr,
                    mouthState = rig?.mouth,
                    cache = cache,
                    isLite = isLite
                )
            }
        }
    }
}
