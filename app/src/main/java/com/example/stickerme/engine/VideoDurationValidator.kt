package com.example.stickerme.engine

object VideoDurationValidator {
    private const val MAX_DURATION_MS = 3600000L // 1 hour max limit (3,600,000 ms)

    fun isValidDuration(durationMs: Long): Boolean {
        return durationMs in 1..MAX_DURATION_MS
    }

    fun getMaxDurationMs(): Long = MAX_DURATION_MS
}
