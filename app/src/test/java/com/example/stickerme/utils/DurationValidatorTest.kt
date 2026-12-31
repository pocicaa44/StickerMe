package com.example.stickerme.utils

import com.example.stickerme.utils.DurationValidator.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DurationValidatorTest {

    @Test
    fun sourceVideo_acceptsUpTo30Minutes_rejectsAboveAndNonPositive() {
        assertFalse(DurationValidator.isSourceVideoAllowed(0L))
        assertFalse(DurationValidator.isSourceVideoAllowed(-1_500L))
        assertEquals(
            DurationValidator.ValidationResult.InvalidDuration,
            DurationValidator.validate(0L)
        )
        assertEquals(
            DurationValidator.ValidationResult.InvalidDuration,
            DurationValidator.validate(-1L)
        )

        assertTrue(DurationValidator.isSourceVideoAllowed(1L))
        assertTrue(DurationValidator.isSourceVideoAllowed(10_000L))
        assertTrue(DurationValidator.isSourceVideoAllowed(59_000L))
        assertTrue(DurationValidator.isSourceVideoAllowed(65_000L))
        assertTrue(DurationValidator.isSourceVideoAllowed(1_799_000L))
        assertTrue(DurationValidator.isSourceVideoAllowed(1_800_000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(59_000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(65_000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(1_799_000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(1_800_000L))

        assertFalse(DurationValidator.isSourceVideoAllowed(1_800_001L))
        assertFalse(DurationValidator.isSourceVideoAllowed(2_400_000L))
        assertEquals(
            DurationValidator.ValidationResult.TooLong,
            DurationValidator.validate(1_800_001L)
        )
        assertEquals(
            "Maximum video duration is 30 minutes",
            DurationValidator.validationErrorMessage(DurationValidator.ValidationResult.TooLong)
        )
    }

    @Test
    fun sourceAudio_validatesBounds500msTo30Minutes() {
        assertEquals(
            DurationValidator.ValidationResult.InvalidDuration,
            DurationValidator.validateAudioDuration(0L)
        )
        assertEquals(
            DurationValidator.ValidationResult.InvalidDuration,
            DurationValidator.validateAudioDuration(-500L)
        )
        assertEquals(
            DurationValidator.ValidationResult.TooShort,
            DurationValidator.validateAudioDuration(499L)
        )
        assertEquals(
            DurationValidator.ValidationResult.Valid,
            DurationValidator.validateAudioDuration(500L)
        )
        assertEquals(
            DurationValidator.ValidationResult.Valid,
            DurationValidator.validateAudioDuration(1_799_000L)
        )
        assertEquals(
            DurationValidator.ValidationResult.Valid,
            DurationValidator.validateAudioDuration(1_800_000L)
        )
        assertEquals(
            DurationValidator.ValidationResult.TooLong,
            DurationValidator.validateAudioDuration(1_800_001L)
        )
        assertEquals(
            DurationValidator.MAX_SOURCE_AUDIO_ERROR_MESSAGE,
            DurationValidator.audioValidationErrorMessage(DurationValidator.ValidationResult.TooLong)
        )
        assertEquals(
            "Maximum audio duration is 30 minutes",
            DurationValidator.MAX_SOURCE_AUDIO_ERROR_MESSAGE
        )
        assertEquals(
            null,
            DurationValidator.audioValidationErrorMessage(DurationValidator.ValidationResult.Valid)
        )
    }

    @Test
    fun audioTrimClamping_enforces500To10000MsIncluding20MinuteOffset() {
        val thirtyMinutesMs = DurationValidator.MAX_SOURCE_AUDIO_DURATION_MS
        val twentyMinutesMs = 1_200_000L

        val exactTenSec = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 10_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_210_000L), exactTenSec)
        assertEquals(10_000L, exactTenSec.durationMs)

        val oversized = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 18_500L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_210_000L), oversized)
        assertEquals(10_000L, oversized.durationMs)

        val undersized = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 250L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_200_500L), undersized)
        assertEquals(500L, undersized.durationMs)

        val clampedAtEnd = DurationValidator.clampTrimRange(
            startMs = thirtyMinutesMs - 200L,
            endMs = thirtyMinutesMs + 5_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_799_500L, 1_800_000L), clampedAtEnd)
        assertEquals(500L, clampedAtEnd.durationMs)

        val draggedRight = DurationValidator.dragRightHandle(
            currentStartMs = twentyMinutesMs,
            newEndMs = twentyMinutesMs + 25_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_210_000L), draggedRight)

        val draggedLeft = DurationValidator.dragLeftHandle(
            newStartMs = twentyMinutesMs + 9_900L,
            currentEndMs = twentyMinutesMs + 10_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_209_500L, 1_210_000L), draggedLeft)

        val slid = DurationValidator.slideWindow(
            deltaMs = 30_000L,
            currentStartMs = twentyMinutesMs,
            currentEndMs = twentyMinutesMs + 5_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_230_000L, 1_235_000L), slid)
    }

    @Test
    fun trimClamping_worksAtTwentyMinuteOffsetInThirtyMinuteVideo() {
        val thirtyMinutesMs = 1_800_000L
        val twentyMinutesMs = 1_200_000L

        val exactTenSec = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 10_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_210_000L), exactTenSec)
        assertTrue(exactTenSec.durationMs in 500L..10_000L)

        val oversizedFifteenSec = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 15_000L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_210_000L), oversizedFifteenSec)
        assertEquals(10_000L, oversizedFifteenSec.durationMs)

        val undersized = DurationValidator.clampTrimRange(
            startMs = twentyMinutesMs,
            endMs = twentyMinutesMs + 100L,
            videoDurationMs = thirtyMinutesMs
        )
        assertEquals(TrimRange(1_200_000L, 1_200_500L), undersized)
        assertEquals(500L, undersized.durationMs)
    }

    @Test
    fun defaultTrimRange_handlesStandardShortAndDegenerateDurations() {
        assertEquals(TrimRange(0L, 0L), DurationValidator.defaultTrimRange(0L))
        assertEquals(TrimRange(0L, 0L), DurationValidator.defaultTrimRange(-500L))
        assertEquals(TrimRange(0L, 320L), DurationValidator.defaultTrimRange(320L))
        assertEquals(TrimRange(0L, 7_500L), DurationValidator.defaultTrimRange(7_500L))
        assertEquals(TrimRange(0L, 10_000L), DurationValidator.defaultTrimRange(45_000L))
    }

    @Test
    fun clampTrimRange_enforcesMin500AndMax10000Ms() {
        // Exceeds max 10s
        assertEquals(
            TrimRange(2_000L, 12_000L),
            DurationValidator.clampTrimRange(2_000L, 25_000L, 30_000L)
        )
        // Below min 500ms
        assertEquals(
            TrimRange(5_000L, 5_500L),
            DurationValidator.clampTrimRange(5_000L, 5_100L, 30_000L)
        )
        // Inverted range near end of video
        assertEquals(
            TrimRange(9_500L, 10_000L),
            DurationValidator.clampTrimRange(9_900L, 2_000L, 10_000L)
        )
        // Negative start & past-end end
        assertEquals(
            TrimRange(0L, 10_000L),
            DurationValidator.clampTrimRange(-3_000L, 99_000L, 20_000L)
        )
        // Ultra-short video (< 500ms)
        assertEquals(
            TrimRange(0L, 300L),
            DurationValidator.clampTrimRange(50L, 200L, 300L)
        )
        // Zero / negative video duration
        assertEquals(TrimRange(0L, 0L), DurationValidator.clampTrimRange(100L, 5_000L, 0L))
        assertEquals(TrimRange(0L, 0L), DurationValidator.clampTrimRange(100L, 5_000L, -10L))
    }

    @Test
    fun dragLeftHandle_anchorsEndAndClampsMinMax() {
        // Normal shrink
        assertEquals(
            TrimRange(4_000L, 10_000L),
            DurationValidator.dragLeftHandle(4_000L, 10_000L, 30_000L)
        )
        // Cannot cross closer than 500ms to end
        assertEquals(
            TrimRange(9_500L, 10_000L),
            DurationValidator.dragLeftHandle(12_000L, 10_000L, 30_000L)
        )
        // Cannot widen past 10s
        assertEquals(
            TrimRange(5_000L, 15_000L),
            DurationValidator.dragLeftHandle(0L, 15_000L, 30_000L)
        )
        // Cannot go below 0
        assertEquals(
            TrimRange(0L, 6_000L),
            DurationValidator.dragLeftHandle(-2_000L, 6_000L, 30_000L)
        )
        // Ultra-short video (< 500ms)
        assertEquals(
            TrimRange(0L, 250L),
            DurationValidator.dragLeftHandle(100L, 250L, 250L)
        )
    }

    @Test
    fun dragRightHandle_anchorsStartAndClampsMinMax() {
        // Normal shrink/grow
        assertEquals(
            TrimRange(2_000L, 8_000L),
            DurationValidator.dragRightHandle(2_000L, 8_000L, 30_000L)
        )
        // Cannot cross closer than 500ms to start
        assertEquals(
            TrimRange(2_000L, 2_500L),
            DurationValidator.dragRightHandle(2_000L, 1_000L, 30_000L)
        )
        // Cannot widen past 10s
        assertEquals(
            TrimRange(2_000L, 12_000L),
            DurationValidator.dragRightHandle(2_000L, 25_000L, 30_000L)
        )
        // Cannot exceed video duration
        assertEquals(
            TrimRange(3_000L, 7_000L),
            DurationValidator.dragRightHandle(3_000L, 12_000L, 7_000L)
        )
        // Zero duration safe
        assertEquals(
            TrimRange(0L, 0L),
            DurationValidator.dragRightHandle(100L, 500L, 0L)
        )
    }

    @Test
    fun slideWindow_preservesDurationAndClampsToVideoBounds() {
        // Slide forward
        assertEquals(
            TrimRange(5_000L, 10_000L),
            DurationValidator.slideWindow(3_000L, 2_000L, 7_000L, 30_000L)
        )
        // Clamp at start
        assertEquals(
            TrimRange(0L, 5_000L),
            DurationValidator.slideWindow(-10_000L, 2_000L, 7_000L, 30_000L)
        )
        // Clamp at end
        assertEquals(
            TrimRange(25_000L, 30_000L),
            DurationValidator.slideWindow(50_000L, 2_000L, 7_000L, 30_000L)
        )
        // Overflow safety
        assertEquals(
            TrimRange(25_000L, 30_000L),
            DurationValidator.slideWindow(Long.MAX_VALUE, 2_000L, 7_000L, 30_000L)
        )
        assertEquals(
            TrimRange(0L, 5_000L),
            DurationValidator.slideWindow(Long.MIN_VALUE, 2_000L, 7_000L, 30_000L)
        )
        // Short video (< 10s) where window fills entire video
        assertEquals(
            TrimRange(0L, 4_000L),
            DurationValidator.slideWindow(1_000L, 0L, 4_000L, 4_000L)
        )
        // Short video (< 500ms)
        assertEquals(
            TrimRange(0L, 400L),
            DurationValidator.slideWindow(200L, 0L, 400L, 400L)
        )
    }

    @Test
    fun fractionAndFormatting_neverProduceNaNOrNegative() {
        assertEquals(0f, DurationValidator.fractionForPosition(500L, 0L), 0.0001f)
        assertEquals(0f, DurationValidator.fractionForPosition(500L, -100L), 0.0001f)
        assertEquals(0f, DurationValidator.fractionForPosition(-10L, 10_000L), 0.0001f)
        assertEquals(0.25f, DurationValidator.fractionForPosition(2_500L, 10_000L), 0.0001f)
        assertEquals(1f, DurationValidator.fractionForPosition(15_000L, 10_000L), 0.0001f)
        assertTrue(!DurationValidator.fractionForPosition(0L, 0L).isNaN())

        assertEquals("0.0s", DurationValidator.formatRangeSeconds(-100L))
        assertEquals("0.0s", DurationValidator.formatRangeSeconds(0L))
        assertEquals("0.5s", DurationValidator.formatRangeSeconds(500L))
        assertEquals("5.2s", DurationValidator.formatRangeSeconds(5_200L))
        assertEquals("10.0s", DurationValidator.formatRangeSeconds(10_000L))
    }

    @Test
    fun formatTimestamp_formatsSecondsUnderThresholdAndMinutesAtOrAbove() {
        assertEquals("0.0s", DurationValidator.formatTimestamp(-500L))
        assertEquals("0.0s", DurationValidator.formatTimestamp(0L))
        assertEquals("9.5s", DurationValidator.formatTimestamp(9_500L))
        assertEquals("01:00.0", DurationValidator.formatTimestamp(60_000L))
        assertEquals("12:34.5", DurationValidator.formatTimestamp(754_500L))
        assertEquals("30:00.0", DurationValidator.formatTimestamp(1_800_000L))
        assertEquals("02:00.0", DurationValidator.formatTimestamp(119_960L))
        assertEquals("00:12.3", DurationValidator.formatTimestamp(12_300L, showMinutesThresholdMs = 0L))
    }
}
