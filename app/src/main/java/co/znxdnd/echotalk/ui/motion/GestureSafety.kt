package co.znxdnd.echotalk.ui.motion

import kotlin.math.abs

/**
 * Pure, testable gesture safety physics for horizontal row swipes, vertical scroll arbitration,
 * system-edge exclusion zones, post-scroll cooldowns, and double-tap debouncing.
 */
enum class SwipeDecision {
    NONE,
    ARCHIVE_RIGHT,
    DELETE_LEFT
}

object GestureSafetyPhysics {

    /**
     * Returns true when the initial pointer down starts inside the left or right Android system
     * back-gesture edge exclusion zone (typically 24dp).
     */
    fun isWithinEdgeExclusionZone(
        startX: Float,
        containerWidthPx: Float,
        edgeExclusionPx: Float
    ): Boolean {
        if (edgeExclusionPx <= 0f) return false
        if (startX <= edgeExclusionPx) return true
        return containerWidthPx > 0f && startX >= (containerWidthPx - edgeExclusionPx)
    }

    /**
     * Requires clear horizontal intent: movement beyond [minHorizontalSlopPx] AND
     * horizontal displacement at least 2x vertical displacement.
     */
    fun shouldLockHorizontalSwipe(
        totalDx: Float,
        totalDy: Float,
        minHorizontalSlopPx: Float
    ): Boolean {
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        return absDx > minHorizontalSlopPx && absDx >= 2f * absDy
    }

    /**
     * Cancels horizontal swipe detection early if vertical scroll intent dominates.
     */
    fun shouldCancelForVerticalScroll(
        totalDx: Float,
        totalDy: Float,
        touchSlopPx: Float
    ): Boolean {
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        return absDy > touchSlopPx && absDy > absDx * 0.75f
    }

    /**
     * Requires clear vertical intent (e.g. vertical dismiss drags / pull sheets) without diagonal misfires.
     */
    fun shouldLockVerticalDrag(
        totalDx: Float,
        totalDy: Float,
        minVerticalSlopPx: Float
    ): Boolean {
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        return absDy > minVerticalSlopPx && absDy >= 1.5f * absDx
    }

    /**
     * Commit threshold: whichever is larger between 40% of row width and [minCommitPx] (120dp).
     */
    fun computeSwipeCommitThresholdPx(
        containerWidthPx: Float,
        minCommitPx: Float
    ): Float {
        if (containerWidthPx <= 0f) return minCommitPx
        return maxOf(containerWidthPx * 0.40f, minCommitPx)
    }

    /**
     * Evaluates whether a released horizontal row swipe should commit an action.
     * Commits only if either distance meets [computeSwipeCommitThresholdPx] OR deliberate horizontal
     * fling velocity exceeds [minFlingVelocityPxPerSec] (1200dp/s) in the same direction with
     * non-trivial displacement, and vertical scroll did not occur.
     */
    fun evaluateHorizontalRowSwipeCommit(
        offsetPx: Float,
        velocityXPxPerSec: Float,
        containerWidthPx: Float,
        minCommitPx: Float,
        minFlingVelocityPxPerSec: Float,
        wasVerticalScroll: Boolean = false
    ): SwipeDecision {
        if (wasVerticalScroll || containerWidthPx <= 0f) return SwipeDecision.NONE
        val threshold = computeSwipeCommitThresholdPx(containerWidthPx, minCommitPx)
        val absOffset = abs(offsetPx)
        val absVel = abs(velocityXPxPerSec)

        val distanceCommitted = absOffset >= threshold
        val sameDirection = (velocityXPxPerSec * offsetPx) > 0f
        val velocityCommitted = absVel >= minFlingVelocityPxPerSec &&
            absOffset >= minCommitPx * 0.25f &&
            sameDirection

        if (!distanceCommitted && !velocityCommitted) {
            return SwipeDecision.NONE
        }

        val resolvedSign = if (absOffset > 1f) offsetPx else velocityXPxPerSec
        return when {
            resolvedSign > 0f -> SwipeDecision.ARCHIVE_RIGHT
            resolvedSign < 0f -> SwipeDecision.DELETE_LEFT
            else -> SwipeDecision.NONE
        }
    }
}

/**
 * Tracks active list/grid scrolling plus a brief post-scroll cooldown window (~150ms)
 * so row swipes and accidental taps do not misfire immediately after a fling or scroll stop.
 */
class ScrollActivityTracker {
    var isScrolling: Boolean = false
        private set

    var lastScrollEndMs: Long = 0L
        private set

    fun updateScrolling(scrolling: Boolean, nowMs: Long) {
        if (isScrolling && !scrolling) {
            lastScrollEndMs = nowMs
        }
        isScrolling = scrolling
    }

    fun isWithinCooldownOrScrolling(nowMs: Long, cooldownMs: Long = 150L): Boolean {
        if (isScrolling) return true
        if (lastScrollEndMs <= 0L) return false
        val elapsed = nowMs - lastScrollEndMs
        return elapsed in 0L until cooldownMs
    }
}

/**
 * Lightweight 600ms tap debouncer to prevent accidental double-navigation or duplicate action sheets.
 */
class TapDebouncer(private val windowMs: Long = 600L) {
    private var lastTriggerMs: Long = 0L
    private var lastKey: Any? = null

    fun canTrigger(key: Any? = Unit, nowMs: Long): Boolean {
        val elapsed = nowMs - lastTriggerMs
        if (lastTriggerMs > 0L && elapsed in 0L until windowMs && lastKey == key) {
            return false
        }
        lastTriggerMs = nowMs
        lastKey = key
        return true
    }

    fun reset() {
        lastTriggerMs = 0L
        lastKey = null
    }
}
