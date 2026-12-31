package com.example.stickerme.utils

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Single source of truth for video source duration limits and animated/sound sticker trim bounds.
 *
 * - Source video limit: 1,800,000 ms (30 minutes).
 * - Source audio limit: 1,800,000 ms (30 minutes), minimum 500 ms.
 * - Exported animated WebP & WhatsApp sound sticker limit: 500..10,000 ms (0.5s..10s).
 */
object DurationValidator {
    const val MAX_SOURCE_VIDEO_DURATION_MS = 1_800_000L
    const val MAX_SOURCE_VIDEO_ERROR_MESSAGE = "Maximum video duration is 30 minutes"
    const val MAX_SOURCE_AUDIO_DURATION_MS = 1_800_000L
    const val MIN_AUDIO_DURATION_MS = 500L
    const val MAX_SOURCE_AUDIO_ERROR_MESSAGE = "Maximum audio duration is 30 minutes"
    const val MIN_TRIM_DURATION_MS = 500L
    const val MAX_TRIM_DURATION_MS = 10_000L

    data class TrimRange(
        val startMs: Long,
        val endMs: Long
    ) {
        val durationMs: Long
            get() = (endMs - startMs).coerceAtLeast(0L)
    }

    sealed class ValidationResult {
        data object Valid : ValidationResult()
        data object TooShort : ValidationResult()
        data object TooLong : ValidationResult()
        data object InvalidDuration : ValidationResult()
    }

    fun validate(durationMs: Long): ValidationResult {
        return when {
            durationMs <= 0L -> ValidationResult.InvalidDuration
            durationMs > MAX_SOURCE_VIDEO_DURATION_MS -> ValidationResult.TooLong
            else -> ValidationResult.Valid
        }
    }

    fun isValid(durationMs: Long): Boolean = validate(durationMs) is ValidationResult.Valid

    fun isSourceVideoAllowed(durationMs: Long): Boolean =
        durationMs in 1L..MAX_SOURCE_VIDEO_DURATION_MS

    fun validateAudioDuration(durationMs: Long): ValidationResult {
        return when {
            durationMs <= 0L -> ValidationResult.InvalidDuration
            durationMs < MIN_AUDIO_DURATION_MS -> ValidationResult.TooShort
            durationMs > MAX_SOURCE_AUDIO_DURATION_MS -> ValidationResult.TooLong
            else -> ValidationResult.Valid
        }
    }

    fun validationErrorMessage(result: ValidationResult): String? = when (result) {
        ValidationResult.Valid -> null
        ValidationResult.TooLong -> MAX_SOURCE_VIDEO_ERROR_MESSAGE
        ValidationResult.TooShort -> "Video duration is too short"
        ValidationResult.InvalidDuration -> "Invalid video duration"
    }

    fun audioValidationErrorMessage(result: ValidationResult): String? = when (result) {
        ValidationResult.Valid -> null
        ValidationResult.TooLong -> MAX_SOURCE_AUDIO_ERROR_MESSAGE
        ValidationResult.TooShort -> "Audio duration is too short"
        ValidationResult.InvalidDuration -> "Invalid audio duration"
    }

    fun defaultTrimRange(videoDurationMs: Long): TrimRange {
        if (videoDurationMs <= 0L) return TrimRange(0L, 0L)
        return TrimRange(0L, min(videoDurationMs, MAX_TRIM_DURATION_MS))
    }

    /**
     * Clamps any candidate trim range `[startMs, endMs]` strictly within `[0, videoDurationMs]`
     * and enforces `500..10,000 ms` (or `[0, videoDurationMs]` for ultra-short videos `< 500 ms`).
     */
    fun clampTrimRange(startMs: Long, endMs: Long, videoDurationMs: Long): TrimRange {
        if (videoDurationMs <= 0L) return TrimRange(0L, 0L)
        if (videoDurationMs <= MIN_TRIM_DURATION_MS) return TrimRange(0L, videoDurationMs)

        val maxDur = min(MAX_TRIM_DURATION_MS, videoDurationMs)
        val clampedStart = startMs.coerceIn(0L, videoDurationMs - MIN_TRIM_DURATION_MS)
        val minEnd = clampedStart + MIN_TRIM_DURATION_MS
        val maxEnd = min(videoDurationMs, clampedStart + maxDur)
        val clampedEnd = endMs.coerceIn(minEnd, maxEnd)
        val finalStart = if (clampedEnd - clampedStart < MIN_TRIM_DURATION_MS) {
            max(0L, clampedEnd - MIN_TRIM_DURATION_MS)
        } else {
            clampedStart
        }
        return TrimRange(finalStart, clampedEnd)
    }

    /**
     * Adjusts the left trim handle while keeping [currentEndMs] anchored.
     * Guarantees `MIN_TRIM_DURATION_MS <= end - start <= MAX_TRIM_DURATION_MS` (unless video `< 500 ms`).
     */
    fun dragLeftHandle(
        newStartMs: Long,
        currentEndMs: Long,
        videoDurationMs: Long
    ): TrimRange {
        if (videoDurationMs <= 0L) return TrimRange(0L, 0L)
        if (videoDurationMs <= MIN_TRIM_DURATION_MS) return TrimRange(0L, videoDurationMs)

        val maxDur = min(MAX_TRIM_DURATION_MS, videoDurationMs)
        val anchoredEnd = currentEndMs.coerceIn(MIN_TRIM_DURATION_MS, videoDurationMs)
        val minAllowedStart = max(0L, anchoredEnd - maxDur)
        val maxAllowedStart = max(0L, anchoredEnd - MIN_TRIM_DURATION_MS)
        val clampedStart = newStartMs.coerceIn(minAllowedStart, maxAllowedStart)
        return TrimRange(clampedStart, anchoredEnd)
    }

    /**
     * Adjusts the right trim handle while keeping [currentStartMs] anchored.
     * Guarantees `MIN_TRIM_DURATION_MS <= end - start <= MAX_TRIM_DURATION_MS` (unless video `< 500 ms`).
     */
    fun dragRightHandle(
        currentStartMs: Long,
        newEndMs: Long,
        videoDurationMs: Long
    ): TrimRange {
        if (videoDurationMs <= 0L) return TrimRange(0L, 0L)
        if (videoDurationMs <= MIN_TRIM_DURATION_MS) return TrimRange(0L, videoDurationMs)

        val maxDur = min(MAX_TRIM_DURATION_MS, videoDurationMs)
        val anchoredStart = currentStartMs.coerceIn(0L, videoDurationMs - MIN_TRIM_DURATION_MS)
        val minAllowedEnd = min(videoDurationMs, anchoredStart + MIN_TRIM_DURATION_MS)
        val maxAllowedEnd = min(videoDurationMs, anchoredStart + maxDur)
        val clampedEnd = newEndMs.coerceIn(minAllowedEnd, maxAllowedEnd)
        return TrimRange(anchoredStart, clampedEnd)
    }

    /**
     * Translates the active trim window by [deltaMs] while preserving its duration and clamping
     * safely within `[0, videoDurationMs]` without integer overflow.
     */
    fun slideWindow(
        deltaMs: Long,
        currentStartMs: Long,
        currentEndMs: Long,
        videoDurationMs: Long
    ): TrimRange {
        if (videoDurationMs <= 0L) return TrimRange(0L, 0L)
        if (videoDurationMs <= MIN_TRIM_DURATION_MS) return TrimRange(0L, videoDurationMs)

        val clampedCurrent = clampTrimRange(currentStartMs, currentEndMs, videoDurationMs)
        val windowDuration = clampedCurrent.durationMs
        val maxStart = max(0L, videoDurationMs - windowDuration)
        val candidateStart = clampedCurrent.startMs.toDouble() + deltaMs.toDouble()
        val newStart = candidateStart.coerceIn(0.0, maxStart.toDouble()).toLong()
        return TrimRange(newStart, newStart + windowDuration)
    }

    /**
     * Safely maps a timestamp to `[0f, 1f]` with zero division-by-zero or NaN risk.
     */
    fun fractionForPosition(positionMs: Long, videoDurationMs: Long): Float {
        if (videoDurationMs <= 0L) return 0f
        return (positionMs.toDouble() / videoDurationMs.toDouble())
            .coerceIn(0.0, 1.0)
            .toFloat()
    }

    /**
     * Formats milliseconds as compact seconds with 1 decimal place (e.g., `"5.2s"`).
     */
    fun formatRangeSeconds(ms: Long): String {
        val safeMs = ms.coerceAtLeast(0L)
        return String.format(Locale.US, "%.1fs", safeMs / 1000.0)
    }

    /**
     * Formats milliseconds as `"%.1fs"` below [showMinutesThresholdMs] (e.g. `"9.5s"`),
     * and `"MM:SS.s"` at or above it (e.g. `"12:34.5"`, `"30:00.0"`).
     */
    fun formatTimestamp(ms: Long, showMinutesThresholdMs: Long = 60_000L): String {
        val safeMs = ms.coerceAtLeast(0L)
        if (safeMs < showMinutesThresholdMs) {
            return formatRangeSeconds(safeMs)
        }
        val totalTenths = (safeMs + 50L) / 100L
        val tenths = totalTenths % 10L
        val totalSeconds = totalTenths / 10L
        val seconds = totalSeconds % 60L
        val minutes = totalSeconds / 60L
        return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
    }
}
