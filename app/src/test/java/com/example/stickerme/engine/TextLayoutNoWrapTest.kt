package com.example.stickerme.engine

import com.example.stickerme.ui.editor.TextLayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class TextLayoutNoWrapTest {

    @Test
    fun extremeScaledWideStringsNeverClampBelowNeededWidthForPreviewOrExport() {
        val maxScale = TextLayerState.MAX_SCALE
        val maxLetterSpacingEm = TextLayerState.MAX_LETTER_SPACING_EM
        val maxStroke512 = TextLayerState.MAX_STROKE_512
        val baseRatio = TextLayerState.DEFAULT_BASE_FONT_SIZE_RATIO
        val canvasSizes = listOf(1080f, TextLayerState.REFERENCE_CANVAS_SIZE_PX)
        val charCounts = listOf(32, 69, 100, 200)

        for (canvasSizePx in canvasSizes) {
            val fontSizePx = baseRatio * canvasSizePx * maxScale
            val scaleFactor = canvasSizePx / TextLayerState.REFERENCE_CANVAS_SIZE_PX
            val strokeWidthPx = maxStroke512 * scaleFactor
            // Conservative upper bound for wide glyphs ("M"/"W"/emoji) plus maximum tracking.
            val approxGlyphAdvancePx = fontSizePx * (1f + maxLetterSpacingEm)

            for (charCount in charCounts) {
                val desiredWidth = charCount * approxGlyphAdvancePx
                val layoutWidthPx = StickerTextRenderer.computeUnwrappedLayoutWidthPx(
                    fillDesiredWidth = desiredWidth,
                    strokeDesiredWidth = desiredWidth,
                    strokeWidthPx = strokeWidthPx
                )
                val expectedMin = ceil(desiredWidth.toDouble()).toInt() +
                    ceil(strokeWidthPx).toInt() +
                    StickerTextRenderer.LAYOUT_WIDTH_SAFETY_PADDING_PX.toInt()

                assertEquals(
                    "canvas=$canvasSizePx chars=$charCount should not clamp",
                    expectedMin,
                    layoutWidthPx
                )
                assertTrue(
                    "layoutWidthPx=$layoutWidthPx must be strictly below MAX_LAYOUT_WIDTH_PX",
                    layoutWidthPx < StickerTextRenderer.MAX_LAYOUT_WIDTH_PX
                )
            }
        }
    }

    @Test
    fun preview1080AndExport512DoNotDivergePastLegacy16384Limit() {
        // Previously 1080px preview hit MAX_LAYOUT_WIDTH_PX = 16_384 at ~34 wide chars while
        // 512px export stayed unwrapped until ~70 chars, causing silent preview/export wrap mismatch.
        val fontSize1080 = TextLayerState.DEFAULT_BASE_FONT_SIZE_RATIO * 1080f * TextLayerState.MAX_SCALE
        val fontSize512 = TextLayerState.DEFAULT_BASE_FONT_SIZE_RATIO * 512f * TextLayerState.MAX_SCALE
        val advanceFactor = 1f + TextLayerState.MAX_LETTER_SPACING_EM
        val charCount = 50

        val desired1080 = charCount * fontSize1080 * advanceFactor
        val desired512 = charCount * fontSize512 * advanceFactor
        val stroke1080 = TextLayerState.MAX_STROKE_512 * (1080f / 512f)
        val stroke512 = TextLayerState.MAX_STROKE_512

        val width1080 = StickerTextRenderer.computeUnwrappedLayoutWidthPx(desired1080, desired1080, stroke1080)
        val width512 = StickerTextRenderer.computeUnwrappedLayoutWidthPx(desired512, desired512, stroke512)

        assertTrue("1080px layout width ($width1080) must exceed legacy 16_384 cap", width1080 > 16_384)
        assertTrue("512px layout width ($width512) must fit full desired width", width512 > desired512)
        val expectedRatio = 1080f / 512f
        val actualRatio = width1080.toFloat() / width512.toFloat()
        assertEquals(expectedRatio, actualRatio, 0.01f)
    }

    @Test
    fun maxFontRatioAtMaxScaleAndSpacingFitsLongSingleLineAt1080Px() {
        val fontSizePx = TextLayerState.MAX_FONT_RATIO * 1080f * TextLayerState.MAX_SCALE
        val approxGlyphAdvancePx = fontSizePx * (1f + TextLayerState.MAX_LETTER_SPACING_EM)
        val desiredWidth = 60 * approxGlyphAdvancePx
        val strokeWidthPx = TextLayerState.MAX_STROKE_512 * (1080f / 512f)

        val layoutWidthPx = StickerTextRenderer.computeUnwrappedLayoutWidthPx(
            fillDesiredWidth = desiredWidth,
            strokeDesiredWidth = desiredWidth,
            strokeWidthPx = strokeWidthPx
        )
        val expected = ceil(desiredWidth.toDouble()).toInt() +
            ceil(strokeWidthPx).toInt() +
            StickerTextRenderer.LAYOUT_WIDTH_SAFETY_PADDING_PX.toInt()
        assertEquals(expected, layoutWidthPx)
    }

    @Test
    fun usesWiderOfFillOrStrokeDesiredWidth() {
        val width = StickerTextRenderer.computeUnwrappedLayoutWidthPx(
            fillDesiredWidth = 400f,
            strokeDesiredWidth = 425.2f,
            strokeWidthPx = 12.1f
        )
        assertEquals(426 + 13 + StickerTextRenderer.LAYOUT_WIDTH_SAFETY_PADDING_PX.toInt(), width)
    }

    @Test
    fun clampsOverflowingAndDegenerateInputsSafely() {
        assertEquals(
            StickerTextRenderer.MAX_LAYOUT_WIDTH_PX,
            StickerTextRenderer.computeUnwrappedLayoutWidthPx(Float.MAX_VALUE, 0f, 0f)
        )
        assertEquals(
            StickerTextRenderer.MAX_LAYOUT_WIDTH_PX,
            StickerTextRenderer.computeUnwrappedLayoutWidthPx(100f, Float.POSITIVE_INFINITY, Float.MAX_VALUE)
        )
        assertEquals(
            StickerTextRenderer.MAX_LAYOUT_WIDTH_PX,
            StickerTextRenderer.computeUnwrappedLayoutWidthPx(100f, 200f, Float.MAX_VALUE)
        )
        // Single-side NaN must not collapse valid measurement to 1px.
        assertEquals(
            500 + 8 + StickerTextRenderer.LAYOUT_WIDTH_SAFETY_PADDING_PX.toInt(),
            StickerTextRenderer.computeUnwrappedLayoutWidthPx(500f, Float.NaN, 8f)
        )
        // All-zero / negative / NaN inputs still return a valid positive layout width.
        val zeroWidth = StickerTextRenderer.computeUnwrappedLayoutWidthPx(-10f, Float.NaN, Float.NaN)
        assertTrue("Expected positive width, got $zeroWidth", zeroWidth >= 1)
    }
}
