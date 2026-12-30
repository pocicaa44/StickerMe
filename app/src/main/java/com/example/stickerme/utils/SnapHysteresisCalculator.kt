package com.example.stickerme.utils

import kotlin.math.abs

object SnapHysteresisCalculator {
    const val ENTER_THRESHOLD = 10f
    const val ESCAPE_THRESHOLD = 22f

    fun calculateSnap(currentPos: Float, targetPos: Float, isCurrentlySnapped: Boolean): Pair<Float, Boolean> {
        val distance = abs(currentPos - targetPos)
        return if (isCurrentlySnapped) {
            if (distance <= ESCAPE_THRESHOLD) {
                targetPos to true
            } else {
                currentPos to false
            }
        } else {
            if (distance <= ENTER_THRESHOLD) {
                targetPos to true
            } else {
                currentPos to false
            }
        }
    }
}
