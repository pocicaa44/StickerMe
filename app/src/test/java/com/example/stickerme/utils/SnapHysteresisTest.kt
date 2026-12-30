package com.example.stickerme.utils

import org.junit.Assert.*
import org.junit.Test

class SnapHysteresisTest {

    @Test
    fun testNotSnappedWithinEnterThreshold() {
        val (pos, snapped) = SnapHysteresisCalculator.calculateSnap(505f, 500f, false)
        assertEquals(500f, pos, 0.001f)
        assertTrue(snapped)
    }

    @Test
    fun testNotSnappedOutsideEnterThreshold() {
        val (pos, snapped) = SnapHysteresisCalculator.calculateSnap(515f, 500f, false)
        assertEquals(515f, pos, 0.001f)
        assertFalse(snapped)
    }

    @Test
    fun testStaySnappedWithinEscapeThreshold() {
        val (pos, snapped) = SnapHysteresisCalculator.calculateSnap(515f, 500f, true)
        assertEquals(500f, pos, 0.001f)
        assertTrue(snapped)
    }

    @Test
    fun testEscapeSnappedOutsideEscapeThreshold() {
        val (pos, snapped) = SnapHysteresisCalculator.calculateSnap(525f, 500f, true)
        assertEquals(525f, pos, 0.001f)
        assertFalse(snapped)
    }
}
