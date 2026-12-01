package co.znxdnd.echotalk.companion.physics

import androidx.compose.ui.geometry.Rect
import co.znxdnd.echotalk.companion.rig.CollisionBody
import kotlin.math.abs

enum class ContactType {
    NONE,
    STANDING,
    SIDE_LEFT,
    SIDE_RIGHT,
    OVERHEAD,
    HAND_LEFT,
    HAND_RIGHT,
    CLIMBABLE_BODY
}

data class ContactResult(
    val isGrounded: Boolean,
    val standingSurface: SurfaceData?,
    val leftHandGrabbable: SurfaceData?,
    val rightHandGrabbable: SurfaceData?,
    val headHit: Boolean,
    val overheadSurface: SurfaceData? = null,
    val leftWallSurface: SurfaceData? = null,
    val rightWallSurface: SurfaceData? = null,
    val climbableSurface: SurfaceData? = null,
    val footOverhangRatio: Float = 0f,
    val contactTypes: Set<ContactType> = emptySet()
)

object CharacterCollider {

    fun evaluateCollisions(
        characterX: Float,
        characterY: Float,
        body: CollisionBody,
        registry: SurfaceRegistry,
        velocityY: Float = 0f
    ): ContactResult {
        val bodyBox = body.bodyRect(characterX, characterY)
        val feetBox = body.feetRect(characterX, characterY)
        val headBox = body.headRect(characterX, characterY)
        val leftHandBox = body.leftHandRect(characterX, characterY)
        val rightHandBox = body.rightHandRect(characterX, characterY)

        val (leftHandX, leftHandY) = body.leftHandContactPoint(characterX, characterY)
        val (rightHandX, rightHandY) = body.rightHandContactPoint(characterX, characterY)

        val candidates = registry.getIntersectingSurfaces(
            Rect(
                left = minOf(bodyBox.left, leftHandBox.left) - 12f,
                top = minOf(headBox.top, leftHandBox.top) - 12f,
                right = maxOf(bodyBox.right, rightHandBox.right) + 12f,
                bottom = feetBox.bottom + 18f
            )
        ).filter { it.material.surfaceType != SurfaceType.DECORATIVE }

        // 1. Standing / ground support check (feet overlapping walkable top edge when descending or resting)
        val standingSurface = if (velocityY >= -25f) {
            candidates
                .filter { surface ->
                    surface.isWalkable &&
                        feetBox.right > surface.bounds.left + 1f &&
                        feetBox.left < surface.bounds.right - 1f &&
                        characterY >= surface.bounds.top - body.contactMargin * 2f &&
                        characterY <= surface.bounds.top + maxOf(14f, minOf(surface.bounds.height, 26f))
                }
                .minByOrNull { abs(it.bounds.top - characterY) }
        } else {
            null
        }

        // Compute foot overhang ratio on standing surface (0 = fully supported, >0.5 = teetering on edge)
        val overhangRatio = if (standingSurface != null && body.feetWidth > 0f) {
            val overlapLeft = maxOf(feetBox.left, standingSurface.bounds.left)
            val overlapRight = minOf(feetBox.right, standingSurface.bounds.right)
            val supportedWidth = (overlapRight - overlapLeft).coerceAtLeast(0f)
            (1f - supportedWidth / body.feetWidth).coerceIn(0f, 1f)
        } else {
            0f
        }

        // 2. Overhead contact (head hits underside of solid non-one-way surfaces)
        val overheadSurface = candidates.firstOrNull { surface ->
            surface.isSolid && !surface.isOneWay &&
                headBox.overlaps(surface.bounds) &&
                surface.bounds.bottom <= bodyBox.top + body.headHeight &&
                surface.bounds.bottom >= bodyBox.top - body.contactMargin * 2f
        }

        // 3. Side wall contacts (horizontal penetration against non-one-way solid surfaces)
        val verticalBodySlice = Rect(
            left = bodyBox.left - body.contactMargin,
            top = bodyBox.top + 8f,
            right = bodyBox.right + body.contactMargin,
            bottom = bodyBox.bottom - 8f
        )
        val leftWallSurface = candidates.firstOrNull { surface ->
            surface.isSolid && !surface.isOneWay &&
                verticalBodySlice.overlaps(surface.bounds) &&
                surface.bounds.right <= characterX &&
                surface.bounds.right >= bodyBox.left - body.contactMargin
        }
        val rightWallSurface = candidates.firstOrNull { surface ->
            surface.isSolid && !surface.isOneWay &&
                verticalBodySlice.overlaps(surface.bounds) &&
                surface.bounds.left >= characterX &&
                surface.bounds.left <= bodyBox.right + body.contactMargin
        }

        // 4. Hand grabbable contacts (distinguishes left & right hand reach)
        val leftHandGrab = registry.findNearestGrabbable(
            x = leftHandX,
            y = leftHandY,
            maxDist = body.handRadius + body.handReachMargin + 16f
        ) ?: candidates.firstOrNull { it.isGrabbable && leftHandBox.overlaps(it.bounds) }

        val rightHandGrab = registry.findNearestGrabbable(
            x = rightHandX,
            y = rightHandY,
            maxDist = body.handRadius + body.handReachMargin + 16f
        ) ?: candidates.firstOrNull { it.isGrabbable && rightHandBox.overlaps(it.bounds) }

        // 5. Climbable body intersection
        val climbable = candidates.firstOrNull { surface ->
            surface.isClimbable && (bodyBox.overlaps(surface.bounds) ||
                leftHandBox.overlaps(surface.bounds) ||
                rightHandBox.overlaps(surface.bounds))
        }

        val contactTypes = buildSet {
            if (standingSurface != null) add(ContactType.STANDING)
            if (leftWallSurface != null) add(ContactType.SIDE_LEFT)
            if (rightWallSurface != null) add(ContactType.SIDE_RIGHT)
            if (overheadSurface != null) add(ContactType.OVERHEAD)
            if (leftHandGrab != null) add(ContactType.HAND_LEFT)
            if (rightHandGrab != null) add(ContactType.HAND_RIGHT)
            if (climbable != null) add(ContactType.CLIMBABLE_BODY)
            if (isEmpty()) add(ContactType.NONE)
        }

        return ContactResult(
            isGrounded = standingSurface != null,
            standingSurface = standingSurface,
            leftHandGrabbable = leftHandGrab,
            rightHandGrabbable = rightHandGrab,
            headHit = overheadSurface != null,
            overheadSurface = overheadSurface,
            leftWallSurface = leftWallSurface,
            rightWallSurface = rightWallSurface,
            climbableSurface = climbable,
            footOverhangRatio = overhangRatio,
            contactTypes = contactTypes
        )
    }
}
