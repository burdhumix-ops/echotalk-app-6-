package co.znxdnd.echotalk.companion.renderer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import co.znxdnd.echotalk.BuildConfig
import co.znxdnd.echotalk.companion.physics.ClimbingController
import co.znxdnd.echotalk.companion.physics.ContactResult
import co.znxdnd.echotalk.companion.physics.SurfaceRegistry
import co.znxdnd.echotalk.companion.physics.SurfaceType
import co.znxdnd.echotalk.companion.rig.CollisionBody

/**
 * Debug-only visualizer for character collision bounds, hand/feet/head contact points,
 * climbing grip anchors, and registered UI surface rectangles.
 * Strictly guarded by [BuildConfig.DEBUG] and [isEnabled] so production builds incur zero work.
 */
class PhysicsDebugRenderer(
    var isEnabled: Boolean = BuildConfig.DEBUG
) {
    fun shouldDraw(): Boolean = isEnabled && BuildConfig.DEBUG

    fun render(
        drawScope: DrawScope,
        characterX: Float,
        characterY: Float,
        registry: SurfaceRegistry,
        collisionBody: CollisionBody = CollisionBody(),
        contactResult: ContactResult? = null,
        climbingController: ClimbingController? = null
    ) {
        if (!shouldDraw()) return

        drawScope.apply {
            // 1. Registered UI surface rectangles
            registry.getAllSurfaces().forEach { surface ->
                val color = when {
                    surface.material.surfaceType == SurfaceType.DECORATIVE -> Color.Gray.copy(alpha = 0.45f)
                    surface.isClimbable -> Color.Cyan
                    surface.isGrabbable -> Color.Magenta
                    surface.isOneWay -> Color.Yellow
                    surface.isWalkable -> Color.Green
                    else -> Color.Blue
                }
                drawRect(
                    color = color,
                    topLeft = surface.bounds.topLeft,
                    size = surface.bounds.size,
                    style = Stroke(width = 2.5f)
                )
            }

            // 2. Character body, head, feet, and hand reach bounding boxes
            val bodyBox = collisionBody.bodyRect(characterX, characterY)
            drawRect(
                color = Color.Red,
                topLeft = bodyBox.topLeft,
                size = bodyBox.size,
                style = Stroke(width = 2f)
            )

            val headBox = collisionBody.headRect(characterX, characterY)
            drawRect(
                color = if (contactResult?.headHit == true) Color(0xFFFF6D00) else Color(0xFFFFAB40),
                topLeft = headBox.topLeft,
                size = headBox.size,
                style = Stroke(width = 1.5f)
            )

            val feetBox = collisionBody.feetRect(characterX, characterY)
            drawRect(
                color = if (contactResult?.isGrounded == true) Color.Green else Color.Yellow,
                topLeft = feetBox.topLeft,
                size = feetBox.size,
                style = Stroke(width = 2f)
            )

            val leftHandBox = collisionBody.leftHandRect(characterX, characterY)
            drawRect(
                color = if (contactResult?.leftHandGrabbable != null) Color.Magenta else Color(0xFFBA68C8).copy(alpha = 0.55f),
                topLeft = leftHandBox.topLeft,
                size = leftHandBox.size,
                style = Stroke(width = 1.5f)
            )

            val rightHandBox = collisionBody.rightHandRect(characterX, characterY)
            drawRect(
                color = if (contactResult?.rightHandGrabbable != null) Color.Magenta else Color(0xFFBA68C8).copy(alpha = 0.55f),
                topLeft = rightHandBox.topLeft,
                size = rightHandBox.size,
                style = Stroke(width = 1.5f)
            )

            // 3. Exact contact points & active climbing anchors
            val (fx, fy) = collisionBody.feetContactPoint(characterX, characterY)
            drawCircle(
                color = if (contactResult?.isGrounded == true) Color.Green else Color.Yellow,
                radius = 5f,
                center = Offset(fx, fy)
            )

            val (lx, ly) = collisionBody.leftHandContactPoint(characterX, characterY)
            drawCircle(
                color = Color.Magenta,
                radius = 4f,
                center = Offset(lx, ly)
            )

            val (rx, ry) = collisionBody.rightHandContactPoint(characterX, characterY)
            drawCircle(
                color = Color.Magenta,
                radius = 4f,
                center = Offset(rx, ry)
            )

            climbingController?.leftHandAnchor?.let { anchor ->
                drawCircle(color = Color.Cyan, radius = 6f, center = anchor)
            }
            climbingController?.rightHandAnchor?.let { anchor ->
                drawCircle(color = Color.Cyan, radius = 6f, center = anchor)
            }
        }
    }
}
