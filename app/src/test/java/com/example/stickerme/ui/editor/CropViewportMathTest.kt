package com.example.stickerme.ui.editor

import com.example.stickerme.ui.editor.shared.CropViewportMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CropViewportMathTest {

    @Test
    fun portraitCenterCropCoversFullWidthAndIsSquareInPixelSpace() {
        val boxSize = CropViewportMath.computeBoxSizePx(viewportW = 1080f, viewportH = 1600f)
        assertEquals(1080f * 0.82f, boxSize, 0.001f)

        val crop = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = boxSize,
            mediaW = 1080,
            mediaH = 1920,
            userScale = 1.0f,
            panX = 0f,
            panY = 0f
        )

        assertEquals(0f, crop.left, 0.001f)
        assertEquals(1f, crop.right, 0.001f)
        val expectedTop = (1920f - 1080f) / 2f / 1920f
        assertEquals(expectedTop, crop.top, 0.001f)
        assertEquals(1f - expectedTop, crop.bottom, 0.001f)
        assertEquals(crop.width * 1080f, crop.height * 1920f, 0.5f)
    }

    @Test
    fun landscapeCenterAndEdgePanStaySquareAndInBounds() {
        val boxSize = 800f
        val center = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = boxSize,
            mediaW = 1920,
            mediaH = 1080,
            userScale = 1.0f,
            panX = 0f,
            panY = 0f
        )
        assertEquals(0f, center.top, 0.001f)
        assertEquals(1f, center.bottom, 0.001f)
        assertEquals(center.width * 1920f, center.height * 1080f, 0.5f)

        // Pan maximally left (positive panX moves media right, revealing left edge of media)
        val leftEdge = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = boxSize,
            mediaW = 1920,
            mediaH = 1080,
            userScale = 1.0f,
            panX = 99999f,
            panY = -99999f
        )
        assertEquals(0f, leftEdge.left, 0.001f)
        assertEquals(1080f / 1920f, leftEdge.right, 0.001f)
        assertEquals(0f, leftEdge.top, 0.001f)
        assertEquals(1f, leftEdge.bottom, 0.001f)

        // Pan maximally right (negative panX moves media left, revealing right edge of media)
        val rightEdge = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = boxSize,
            mediaW = 1920,
            mediaH = 1080,
            userScale = 1.0f,
            panX = -99999f,
            panY = 99999f
        )
        assertEquals(1f - 1080f / 1920f, rightEdge.left, 0.001f)
        assertEquals(1f, rightEdge.right, 0.001f)
        assertEquals(0f, rightEdge.top, 0.001f)
        assertEquals(1f, rightEdge.bottom, 0.001f)
    }

    @Test
    fun squareMediaAtOneAndTwoXZoomMatchesExactRect() {
        val oneX = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = 600f,
            mediaW = 1000,
            mediaH = 1000,
            userScale = 1.0f,
            panX = 0f,
            panY = 0f
        )
        assertEquals(0f, oneX.left, 0.001f)
        assertEquals(0f, oneX.top, 0.001f)
        assertEquals(1f, oneX.right, 0.001f)
        assertEquals(1f, oneX.bottom, 0.001f)

        val twoX = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = 600f,
            mediaW = 1000,
            mediaH = 1000,
            userScale = 2.0f,
            panX = 0f,
            panY = 0f
        )
        assertEquals(0.25f, twoX.left, 0.001f)
        assertEquals(0.25f, twoX.top, 0.001f)
        assertEquals(0.75f, twoX.right, 0.001f)
        assertEquals(0.75f, twoX.bottom, 0.001f)
    }

    @Test
    fun clampTransformPreventsScaleBelowOneAndBlackGapPanning() {
        val clampedLow = CropViewportMath.clampTransform(
            boxSizePx = 500f,
            mediaW = 1080,
            mediaH = 1920,
            userScale = 0.25f,
            panX = 5000f,
            panY = -5000f
        )
        assertEquals(1.0f, clampedLow.userScale, 0.0001f)
        assertEquals(0f, clampedLow.maxPanX, 0.001f)
        assertEquals(0f, clampedLow.panX, 0.001f)
        assertTrue(clampedLow.displayedW >= 499.9f)
        assertTrue(clampedLow.displayedH >= 499.9f)
        assertEquals(-clampedLow.maxPanY, clampedLow.panY, 0.001f)

        val clampedHigh = CropViewportMath.clampTransform(
            boxSizePx = 500f,
            mediaW = 1080,
            mediaH = 1920,
            userScale = 12f,
            panX = 0f,
            panY = 0f
        )
        assertEquals(5.0f, clampedHigh.userScale, 0.0001f)
    }

    @Test
    fun zoomInInverseTransformRoundTripsToViewportCorners() {
        val boxSize = 720f
        val mediaW = 1080
        val mediaH = 1920
        val userScale = 2.5f
        val panX = -140f
        val panY = 310f

        val t = CropViewportMath.clampTransform(boxSize, mediaW, mediaH, userScale, panX, panY)
        val crop = CropViewportMath.computeNormalizedCropRect(boxSize, mediaW, mediaH, userScale, panX, panY)

        assertTrue(crop.left in 0f..1f && crop.right in 0f..1f && crop.left < crop.right)
        assertTrue(crop.top in 0f..1f && crop.bottom in 0f..1f && crop.top < crop.bottom)
        assertEquals(crop.width * mediaW, crop.height * mediaH, 0.5f)

        // Forward-project crop corners back into the 1:1 viewport box and assert exact alignment.
        val mediaLeftInBox = (boxSize - t.displayedW) / 2f + t.panX
        val mediaTopInBox = (boxSize - t.displayedH) / 2f + t.panY
        val projLeft = mediaLeftInBox + (crop.left * mediaW) * t.effectiveScale
        val projTop = mediaTopInBox + (crop.top * mediaH) * t.effectiveScale
        val projRight = mediaLeftInBox + (crop.right * mediaW) * t.effectiveScale
        val projBottom = mediaTopInBox + (crop.bottom * mediaH) * t.effectiveScale

        assertEquals(0f, projLeft, 0.01f)
        assertEquals(0f, projTop, 0.01f)
        assertEquals(boxSize, projRight, 0.01f)
        assertEquals(boxSize, projBottom, 0.01f)
    }

    @Test
    fun orientedVideoSizeHandlesAllRotations() {
        assertEquals(1920 to 1080, CropViewportMath.getOrientedVideoSize(1920, 1080, 0))
        assertEquals(1080 to 1920, CropViewportMath.getOrientedVideoSize(1920, 1080, 90))
        assertEquals(1920 to 1080, CropViewportMath.getOrientedVideoSize(1920, 1080, 180))
        assertEquals(1080 to 1920, CropViewportMath.getOrientedVideoSize(1920, 1080, 270))
        assertEquals(1080 to 1920, CropViewportMath.getOrientedVideoSize(1920, 1080, -90))
        assertEquals(1080 to 1920, CropViewportMath.getOrientedVideoSize(1920, 1080, 450))
        assertEquals(0 to 0, CropViewportMath.getOrientedVideoSize(0, 1080, 90))
    }

    @Test
    fun degenerateInputsNeverProduceNaNOrInvalidBounds() {
        val zeroMedia = CropViewportMath.computeNormalizedCropRect(500f, 0, 0, 2f, 10f, 10f)
        assertEquals(0f, zeroMedia.left, 0f)
        assertEquals(1f, zeroMedia.right, 0f)
        assertEquals(0f, zeroMedia.top, 0f)
        assertEquals(1f, zeroMedia.bottom, 0f)

        val zeroBox = CropViewportMath.computeNormalizedCropRect(0f, 1000, 1000, 1f, 0f, 0f)
        assertEquals(0f, zeroBox.left, 0f)
        assertEquals(1f, zeroBox.right, 0f)

        val nanInputs = CropViewportMath.computeNormalizedCropRect(
            boxSizePx = 500f,
            mediaW = 1000,
            mediaH = 1000,
            userScale = Float.NaN,
            panX = Float.POSITIVE_INFINITY,
            panY = Float.NEGATIVE_INFINITY
        )
        assertFalse(nanInputs.left.isNaN() || nanInputs.right.isNaN())
        assertFalse(nanInputs.top.isNaN() || nanInputs.bottom.isNaN())
        assertEquals(0f, nanInputs.left, 0.001f)
        assertEquals(1f, nanInputs.right, 0.001f)

        val onePixel = CropViewportMath.computeNormalizedCropRect(500f, 1, 1, 5f, 0f, 0f)
        assertTrue(onePixel.left >= 0f && onePixel.left < onePixel.right && onePixel.right <= 1f)
        assertTrue(onePixel.top >= 0f && onePixel.top < onePixel.bottom && onePixel.bottom <= 1f)

        assertEquals(0f, CropViewportMath.computeBoxSizePx(0f, 1000f), 0f)
        assertEquals(0f, CropViewportMath.computeBoxSizePx(Float.NaN, 1000f), 0f)
        assertEquals(1f, CropViewportMath.computeBaseFillScale(0f, 1000, 1000), 0f)
    }
}
