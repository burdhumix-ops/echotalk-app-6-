package co.znxdnd.echotalk.companion.physics

import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

enum class SurfaceType {
    NORMAL,
    SMOOTH,
    ROUGH,
    ONE_WAY,
    DECORATIVE,
    BAR,
    CARD_EDGE,
    LADDER
}

enum class SurfaceShape {
    RECTANGLE,
    ROUNDED_BAR,
    LEDGE
}

data class SurfaceMaterial(
    val surfaceType: SurfaceType = SurfaceType.NORMAL,
    val friction: Float = 0.8f,
    val isSolid: Boolean = true,
    val isWalkable: Boolean = true,
    val isClimbable: Boolean = false,
    val isGrabbable: Boolean = false,
    val isOneWay: Boolean = false,
    val gripSuitability: Float = 1.0f,
    val restitution: Float = 0.0f
) {
    companion object {
        val DECORATIVE = SurfaceMaterial(
            surfaceType = SurfaceType.DECORATIVE,
            friction = 0f,
            isSolid = false,
            isWalkable = false,
            isClimbable = false,
            isGrabbable = false,
            isOneWay = false,
            gripSuitability = 0f
        )

        val WALKABLE_BAR = SurfaceMaterial(
            surfaceType = SurfaceType.BAR,
            friction = 0.85f,
            isSolid = true,
            isWalkable = true,
            isClimbable = false,
            isGrabbable = true,
            isOneWay = true,
            gripSuitability = 0.9f
        )

        val CLIMBABLE_WALL = SurfaceMaterial(
            surfaceType = SurfaceType.ROUGH,
            friction = 0.95f,
            isSolid = true,
            isWalkable = true,
            isClimbable = true,
            isGrabbable = true,
            isOneWay = false,
            gripSuitability = 1.0f
        )

        val SMOOTH_CARD = SurfaceMaterial(
            surfaceType = SurfaceType.SMOOTH,
            friction = 0.25f,
            isSolid = true,
            isWalkable = true,
            isClimbable = false,
            isGrabbable = true,
            isOneWay = true,
            gripSuitability = 0.65f
        )

        val INTERACTIVE_CARD = SurfaceMaterial(
            surfaceType = SurfaceType.CARD_EDGE,
            friction = 0.82f,
            isSolid = true,
            isWalkable = true,
            isClimbable = true,
            isGrabbable = true,
            isOneWay = true,
            gripSuitability = 0.92f
        )
    }
}

interface SurfaceComponent {
    val surfaceId: String
    val bounds: Rect
    val material: SurfaceMaterial

    val isSolid: Boolean get() = material.isSolid && material.surfaceType != SurfaceType.DECORATIVE
    val isWalkable: Boolean get() = material.isWalkable && material.surfaceType != SurfaceType.DECORATIVE
    val isClimbable: Boolean get() = material.isClimbable && material.surfaceType != SurfaceType.DECORATIVE
    val isGrabbable: Boolean get() = material.isGrabbable && material.surfaceType != SurfaceType.DECORATIVE
    val isOneWay: Boolean get() = material.isOneWay
    val surfaceType: SurfaceType get() = material.surfaceType
    val friction: Float get() = material.friction
}

/**
 * Registers an explicitly configured Compose UI element in [SurfaceRegistry] in root-viewport
 * screen coordinates, updating automatically on layout/scroll/resize and unregistering on dispose.
 */
fun Modifier.registerPhysicsSurface(
    surfaceId: String,
    material: SurfaceMaterial,
    shape: SurfaceShape = SurfaceShape.RECTANGLE,
    enabled: Boolean = true,
    registry: SurfaceRegistry = SurfaceRegistry.instance
): Modifier = composed {
    if (!enabled) return@composed this

    DisposableEffect(surfaceId, material, shape, registry) {
        onDispose {
            registry.unregisterSurface(surfaceId)
        }
    }

    this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            val rootRect = coords.boundsInRoot()
            if (rootRect.width > 1f && rootRect.height > 1f) {
                registry.registerSurface(
                    SurfaceData(
                        id = surfaceId,
                        bounds = rootRect,
                        material = material,
                        shape = shape
                    )
                )
            }
        }
    }
}
