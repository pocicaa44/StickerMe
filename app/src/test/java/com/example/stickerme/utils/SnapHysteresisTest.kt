package com.example.stickerme.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapHysteresisTest {

    @Test
    fun entersSnapWithinEnterThresholdAndReportsEnteredOnce() {
        val calc = SnapHysteresisCalculator(enterThresholdPx = 16f, escapeThresholdPx = 36f)

        val enter = calc.evaluate(x = 10f, y = 100f, targetX = 0f, targetY = 0f)
        assertEquals(0f, enter.x, 0.001f)
        assertEquals(100f, enter.y, 0.001f)
        assertTrue(enter.snappedX)
        assertFalse(enter.snappedY)
        assertTrue(enter.enteredSnapX)
        assertFalse(enter.enteredSnapY)
        assertTrue(calc.isSnappedX)
        assertFalse(calc.isSnappedY)

        // Holding inside snap / escape deadzone MUST NOT re-fire enteredSnapX
        val hold = calc.evaluate(x = 24f, y = 100f, targetX = 0f, targetY = 0f)
        assertEquals(0f, hold.x, 0.001f)
        assertTrue(hold.snappedX)
        assertFalse(hold.enteredSnapX)
    }

    @Test
    fun escapesOnlyBeyondEscapeThresholdAndCanReenter() {
        val calc = SnapHysteresisCalculator(enterThresholdPx = 10f, escapeThresholdPx = 22f)

        calc.evaluate(x = 5f, y = 50f, targetX = 0f, targetY = 0f)
        assertTrue(calc.isSnappedX)

        // Inside escape threshold -> stays sticky
        val sticky = calc.evaluate(x = 22f, y = 50f, targetX = 0f, targetY = 0f)
        assertEquals(0f, sticky.x, 0.001f)
        assertTrue(sticky.snappedX)
        assertFalse(sticky.enteredSnapX)

        // Beyond escape threshold -> releases cleanly
        val escaped = calc.evaluate(x = 23f, y = 50f, targetX = 0f, targetY = 0f)
        assertEquals(23f, escaped.x, 0.001f)
        assertFalse(escaped.snappedX)
        assertFalse(escaped.enteredSnapX)
        assertFalse(calc.isSnappedX)

        // Between enter and escape after release -> stays unsnapped (true hysteresis!)
        val outsideEnter = calc.evaluate(x = 15f, y = 50f, targetX = 0f, targetY = 0f)
        assertEquals(15f, outsideEnter.x, 0.001f)
        assertFalse(outsideEnter.snappedX)

        // Re-enters -> fires enteredSnapX again
        val reentered = calc.evaluate(x = -8f, y = 50f, targetX = 0f, targetY = 0f)
        assertEquals(0f, reentered.x, 0.001f)
        assertTrue(reentered.snappedX)
        assertTrue(reentered.enteredSnapX)
    }

    @Test
    fun snapsXAndYIndependentlyForTextCentering() {
        val calc = SnapHysteresisCalculator.fromDensity(density = 2f) // 16px enter, 36px escape
        assertEquals(16f, calc.enterThresholdPx, 0.001f)
        assertEquals(36f, calc.escapeThresholdPx, 0.001f)

        val xOnly = calc.evaluate(x = 260f, y = 100f, targetX = 250f, targetY = 250f)
        assertTrue(xOnly.snappedX)
        assertTrue(xOnly.enteredSnapX)
        assertFalse(xOnly.snappedY)
        assertFalse(xOnly.enteredSnapY)
        assertEquals(250f, xOnly.x, 0.001f)
        assertEquals(100f, xOnly.y, 0.001f)

        val both = calc.evaluate(x = 270f, y = 242f, targetX = 250f, targetY = 250f)
        assertTrue(both.snappedX)
        assertFalse(both.enteredSnapX) // already snapped on X
        assertTrue(both.snappedY)
        assertTrue(both.enteredSnapY) // newly entered on Y
        assertEquals(250f, both.x, 0.001f)
        assertEquals(250f, both.y, 0.001f)
    }

    @Test
    fun resetClearsSnapFlagsAndHandlesNonFiniteInputs() {
        val calc = SnapHysteresisCalculator(enterThresholdPx = 10f, escapeThresholdPx = 20f)
        calc.evaluate(x = 0f, y = 0f, targetX = 0f, targetY = 0f)
        assertTrue(calc.isSnappedX)
        assertTrue(calc.isSnappedY)

        calc.reset()
        assertFalse(calc.isSnappedX)
        assertFalse(calc.isSnappedY)

        val bad = calc.evaluate(x = Float.NaN, y = Float.POSITIVE_INFINITY, targetX = 0f, targetY = 0f)
        assertFalse(bad.snappedX)
        assertFalse(bad.snappedY)
        assertFalse(bad.enteredSnapX)
        assertFalse(bad.enteredSnapY)
    }
}
