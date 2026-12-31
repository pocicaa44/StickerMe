package com.example.stickerme.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min
import kotlin.math.roundToInt

class DurationMathTest {

    @Test
    fun computeMaxAacFrames_allStandardRatesStayWithin10sAndPlusOneExceeds() {
        val expected = listOf(
            16_000 to 156,
            22_050 to 215,
            32_000 to 312,
            44_100 to 430,
            48_000 to 468
        )

        for ((sampleRateHz, expectedFrames) in expected) {
            val frames = StickerAudioProcessor.computeMaxAacFrames(sampleRateHz, 10_000L)
            assertEquals("sampleRate=$sampleRateHz", expectedFrames, frames)

            val actualMs = StickerAudioProcessor.divCeilMs(
                duration = frames.toLong() * StickerAudioProcessor.AAC_SAMPLES_PER_FRAME,
                timescale = sampleRateHz.toLong()
            )
            assertTrue(
                "sampleRate=$sampleRateHz frames=$frames gave ${actualMs}ms (> 10_000ms)",
                actualMs <= 10_000L
            )

            val overshootMs = StickerAudioProcessor.divCeilMs(
                duration = (frames + 1).toLong() * StickerAudioProcessor.AAC_SAMPLES_PER_FRAME,
                timescale = sampleRateHz.toLong()
            )
            assertTrue(
                "sampleRate=$sampleRateHz frames+1=${frames + 1} gave ${overshootMs}ms (expected > 10_000ms)",
                overshootMs > 10_000L
            )
        }
    }

    @Test
    fun divCeilMs_reproducesExact44100OvershootProof() {
        // 431 * 1024 / 44_100 = 10_007.80045 ms -> div_ceil = 10_008 ms (the exact bug!)
        assertEquals(
            10_008L,
            StickerAudioProcessor.divCeilMs(431L * 1024L, 44_100L)
        )
        // 430 * 1024 / 44_100 = 9_984.5805 ms -> div_ceil = 9_985 ms (fixed!)
        assertEquals(
            9_985L,
            StickerAudioProcessor.divCeilMs(430L * 1024L, 44_100L)
        )
    }

    @Test
    fun buildNormalizedDurations_exact10sAcrossFps4Through30() {
        val fpsList = listOf(4, 8, 10, 12, 14, 15, 20, 24, 30)
        val targetMs = 10_000L
        val minFrameMs = 8

        for (fps in fpsList) {
            val rawFrameCount = ((targetMs.toDouble() * fps.toDouble()) / 1000.0)
                .roundToInt()
                .coerceAtLeast(1)
            val maxFramesForMin = (targetMs / minFrameMs).toInt()
            val frameCount = min(rawFrameCount, maxFramesForMin)

            val durations = VideoThumbnailExtractor.buildNormalizedDurations(
                frameCount = frameCount,
                targetDurationMs = targetMs,
                minFrameMs = minFrameMs,
                maxTotalMs = 10_000
            )
            assertEquals("fps=$fps length mismatch", frameCount, durations.size)
            val sum = durations.fold(0L) { acc, d -> acc + d.toLong() }
            assertTrue("fps=$fps sum=${sum}ms exceeds 10_000ms", sum <= 10_000L)
            assertEquals("fps=$fps expected exact 10_000ms sum", 10_000L, sum)
            assertTrue(
                "fps=$fps contained frame < ${minFrameMs}ms: ${durations.minOrNull()}",
                durations.all { it >= minFrameMs }
            )
        }
    }

    @Test
    fun buildNormalizedDurations_guardsFrameCountExceedingMaxDivMin() {
        // 1_500 * 8 = 12_000 > 10_000 -> previously threw empty-range IllegalArgumentException
        val durations = VideoThumbnailExtractor.buildNormalizedDurations(
            frameCount = 1_500,
            targetDurationMs = 10_000L,
            minFrameMs = 8,
            maxTotalMs = 10_000
        )
        assertEquals(1_250, durations.size)
        assertEquals(10_000L, durations.fold(0L) { acc, d -> acc + d.toLong() })
        assertTrue(durations.all { it >= 8 })
    }

    @Test
    fun parseMvhdDurationMs_parsesV0AndV1WithDivCeil() {
        val v0 = buildMinimalMoovMvhdV0(timescale = 44_100, duration = 431 * 1024)
        assertEquals(10_008L, StickerAudioProcessor.parseMvhdDurationMs(v0))

        val v0Fixed = buildMinimalMoovMvhdV0(timescale = 44_100, duration = 430 * 1024)
        assertEquals(9_985L, StickerAudioProcessor.parseMvhdDurationMs(v0Fixed))

        val v1 = buildMinimalMoovMvhdV1(timescale = 44_100L, duration = 430L * 1024L)
        assertEquals(9_985L, StickerAudioProcessor.parseMvhdDurationMs(v1))
    }

    private fun buildMinimalMoovMvhdV0(timescale: Int, duration: Int): ByteArray {
        val mvhdPayload = ByteArray(100)
        writeU32Be(mvhdPayload, 12, timescale.toLong())
        writeU32Be(mvhdPayload, 16, duration.toLong())
        return wrapBox("moov", wrapBox("mvhd", mvhdPayload))
    }

    private fun buildMinimalMoovMvhdV1(timescale: Long, duration: Long): ByteArray {
        val mvhdPayload = ByteArray(112)
        mvhdPayload[0] = 1
        writeU32Be(mvhdPayload, 20, timescale)
        writeU64Be(mvhdPayload, 24, duration)
        return wrapBox("moov", wrapBox("mvhd", mvhdPayload))
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        writeU32Be(out, 0, out.size.toLong())
        out[4] = type[0].code.toByte()
        out[5] = type[1].code.toByte()
        out[6] = type[2].code.toByte()
        out[7] = type[3].code.toByte()
        payload.copyInto(out, destinationOffset = 8)
        return out
    }

    private fun writeU32Be(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeU64Be(buf: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            buf[offset + i] = ((value ushr ((7 - i) * 8)) and 0xFF).toByte()
        }
    }
}
