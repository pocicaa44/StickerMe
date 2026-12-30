package com.example.stickerme.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DurationValidatorTest {

    @Test
    fun testZeroDuration() {
        assertEquals(DurationValidator.ValidationResult.InvalidDuration, DurationValidator.validate(0L))
        assertFalse(DurationValidator.isValid(0L))
    }

    @Test
    fun testNegativeDuration() {
        assertEquals(DurationValidator.ValidationResult.InvalidDuration, DurationValidator.validate(-500L))
        assertFalse(DurationValidator.isValid(-500L))
    }

    @Test
    fun testValidDuration() {
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(1000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(5000L))
        assertEquals(DurationValidator.ValidationResult.Valid, DurationValidator.validate(3600000L)) // 1 hour max
        assertTrue(DurationValidator.isValid(5000L))
        assertTrue(DurationValidator.isValid(3600000L))
    }

    @Test
    fun testTooLongDuration() {
        assertEquals(DurationValidator.ValidationResult.TooLong, DurationValidator.validate(3600001L))
        assertEquals(DurationValidator.ValidationResult.TooLong, DurationValidator.validate(4000000L))
        assertFalse(DurationValidator.isValid(3600001L))
    }
}
