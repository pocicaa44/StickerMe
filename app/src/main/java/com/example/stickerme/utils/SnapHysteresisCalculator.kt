package com.example.stickerme.utils

import kotlin.math.abs

/**
 * Result of evaluating a 2D snap check with hysteresis.
 *
 * [enteredSnapX] and [enteredSnapY] are true ONLY on the frame that transitions
 * from unsnapped -> snapped so callers can trigger haptic feedback once per snap
 * instead of buzzing on every drag frame.
 */
data class SnapResult(
    val x: Float,
    val y: Float,
    val snappedX: Boolean,
    val snappedY: Boolean,
    val enteredSnapX: Boolean,
    val enteredSnapY: Boolean
)

/**
 * Pure-Kotlin magnetic center-snap calculator with enter/escape hysteresis.
 *
 * Use pixel coordinates (e.g. from [fromDensity]) for BOTH:
 * - Media panning (target = `(0f, 0f)`)
 * - Text center dragging (target = `(boxSizePx / 2f, boxSizePx / 2f)`)
 */
class SnapHysteresisCalculator(
    enterThresholdPx: Float,
    escapeThresholdPx: Float
) {
    val enterThresholdPx: Float = enterThresholdPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val escapeThresholdPx: Float = escapeThresholdPx
        .takeIf { it.isFinite() }
        ?.coerceAtLeast(this.enterThresholdPx)
        ?: this.enterThresholdPx

    var isSnappedX: Boolean = false
        private set

    var isSnappedY: Boolean = false
        private set

    fun evaluate(
        x: Float,
        y: Float,
        targetX: Float = 0f,
        targetY: Float = 0f
    ): SnapResult {
        val wasSnappedX = isSnappedX
        val wasSnappedY = isSnappedY

        val nextX = evaluateAxis(x, targetX, wasSnappedX)
        val nextY = evaluateAxis(y, targetY, wasSnappedY)

        isSnappedX = nextX.second
        isSnappedY = nextY.second

        return SnapResult(
            x = nextX.first,
            y = nextY.first,
            snappedX = isSnappedX,
            snappedY = isSnappedY,
            enteredSnapX = !wasSnappedX && isSnappedX,
            enteredSnapY = !wasSnappedY && isSnappedY
        )
    }

    fun reset() {
        isSnappedX = false
        isSnappedY = false
    }

    private fun evaluateAxis(
        current: Float,
        target: Float,
        currentlySnapped: Boolean
    ): Pair<Float, Boolean> {
        if (!current.isFinite() || !target.isFinite()) {
            return current to false
        }
        val distance = abs(current - target)
        val threshold = if (currentlySnapped) escapeThresholdPx else enterThresholdPx
        return if (distance <= threshold) {
            target to true
        } else {
            current to false
        }
    }

    companion object {
        const val DEFAULT_ENTER_DP = 8f
        const val DEFAULT_ESCAPE_DP = 18f

        fun fromDensity(
            density: Float,
            enterDp: Float = DEFAULT_ENTER_DP,
            escapeDp: Float = DEFAULT_ESCAPE_DP
        ): SnapHysteresisCalculator {
            val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
            val enterPx = (enterDp * safeDensity).coerceAtLeast(0f)
            val escapePx = (escapeDp * safeDensity).coerceAtLeast(enterPx)
            return SnapHysteresisCalculator(
                enterThresholdPx = enterPx,
                escapeThresholdPx = escapePx
            )
        }
    }
}
