package com.example.stickerme.utils

object DurationValidator {
    const val MAX_DURATION_MS = 3600000L // 1 hour max limit (3,600,000 ms)

    sealed class ValidationResult {
        object Valid : ValidationResult()
        object TooShort : ValidationResult()
        object TooLong : ValidationResult()
        object InvalidDuration : ValidationResult()
    }

    fun validate(durationMs: Long): ValidationResult {
        return when {
            durationMs <= 0L -> ValidationResult.InvalidDuration
            durationMs > MAX_DURATION_MS -> ValidationResult.TooLong
            else -> ValidationResult.Valid
        }
    }

    fun isValid(durationMs: Long): Boolean {
        return validate(durationMs) is ValidationResult.Valid
    }
}
