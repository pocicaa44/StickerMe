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

    @Test
    fun audioOnlyTrimBoundary_min500MsMax10000MsAnd20MinuteOffset() {
        val sampleRates = listOf(8_000, 16_000, 22_050, 32_000, 44_100, 48_000)
        for (sr in sampleRates) {
            val minFrames = StickerAudioProcessor.computeMaxAacFrames(sr, 500L)
            assertTrue("sr=$sr minFrames must be >= 1", minFrames >= 1)
            val minMs = StickerAudioProcessor.divCeilMs(
                duration = minFrames.toLong() * StickerAudioProcessor.AAC_SAMPLES_PER_FRAME,
                timescale = sr.toLong()
            )
            assertTrue("sr=$sr minMs=$minMs > 500", minMs <= 500L)
            val minPlusOneMs = StickerAudioProcessor.divCeilMs(
                duration = (minFrames + 1).toLong() * StickerAudioProcessor.AAC_SAMPLES_PER_FRAME,
                timescale = sr.toLong()
            )
            assertTrue("sr=$sr minPlusOneMs=$minPlusOneMs expected > 500", minPlusOneMs > 500L)

            val maxFrames = StickerAudioProcessor.computeMaxAacFrames(sr, 10_000L)
            val maxMs = StickerAudioProcessor.divCeilMs(
                duration = maxFrames.toLong() * StickerAudioProcessor.AAC_SAMPLES_PER_FRAME,
                timescale = sr.toLong()
            )
            assertTrue("sr=$sr maxMs=$maxMs > 10_000", maxMs <= 10_000L)
        }

        // 20-minute offset trim window clamps relative length to 10_000 ms -> 430 AAC frames at 44.1 kHz
        val offsetStartMs = 1_200_000L
        val offsetEndMs = 1_210_000L
        val relDurationMs = (offsetEndMs - offsetStartMs).coerceAtMost(10_000L)
        assertEquals(430, StickerAudioProcessor.computeMaxAacFrames(44_100, relDurationMs))
        assertEquals(9_985L, StickerAudioProcessor.divCeilMs(430L * 1024L, 44_100L))
    }

    @Test
    fun downmixPcmToStereoOrMono_handlesMonoStereoAndMultiChannelSafely() {
        // Mono passthrough
        val monoInput = encodePcm16(intArrayOf(1000, -2000))
        assertEquals(
            listOf(1000, -2000),
            decodePcm16(StickerAudioProcessor.downmixPcmToStereoOrMono(monoInput, sourceChannels = 1, forceMono = false))
        )

        // Stereo passthrough
        val stereoInput = encodePcm16(intArrayOf(1000, 3000, -4000, 2000))
        assertEquals(
            listOf(1000, 3000, -4000, 2000),
            decodePcm16(
                StickerAudioProcessor.downmixPcmToStereoOrMono(stereoInput, sourceChannels = 2, forceMono = false)
            )
        )

        // Stereo -> Mono average
        assertEquals(
            listOf(2000, -1000),
            decodePcm16(
                StickerAudioProcessor.downmixPcmToStereoOrMono(stereoInput, sourceChannels = 2, forceMono = true)
            )
        )

        // 5.1 (6ch) -> Stereo preserves separation and stays within Short bounds at full scale
        val surroundFullScale = encodePcm16(
            intArrayOf(
                Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt(),
                Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt(), Short.MAX_VALUE.toInt(),
                Short.MIN_VALUE.toInt(), Short.MIN_VALUE.toInt(), Short.MIN_VALUE.toInt(),
                Short.MIN_VALUE.toInt(), Short.MIN_VALUE.toInt(), Short.MIN_VALUE.toInt()
            )
        )
        val surroundStereo = decodePcm16(
            StickerAudioProcessor.downmixPcmToStereoOrMono(surroundFullScale, sourceChannels = 6, forceMono = false)
        )
        assertEquals(4, surroundStereo.size)
        assertTrue(surroundStereo[0] in Short.MIN_VALUE.toInt()..Short.MAX_VALUE.toInt())
        assertEquals(Short.MAX_VALUE.toInt(), surroundStereo[0])
        assertEquals(Short.MIN_VALUE.toInt(), surroundStereo[2])

        val leftOnly51 = encodePcm16(intArrayOf(24_140, 0, 0, 0, 0, 0))
        val leftOnlyStereo = decodePcm16(
            StickerAudioProcessor.downmixPcmToStereoOrMono(leftOnly51, sourceChannels = 6, forceMono = false)
        )
        assertEquals(listOf(10_000, 0), leftOnlyStereo)

        // 5.1 (6ch) -> Mono averages all 6 channels cleanly
        val sixChMonoIn = encodePcm16(intArrayOf(600, 1200, 1800, 2400, 3000, 3600))
        assertEquals(
            listOf(2100),
            decodePcm16(
                StickerAudioProcessor.downmixPcmToStereoOrMono(sixChMonoIn, sourceChannels = 6, forceMono = true)
            )
        )

        // 4ch -> Stereo ignores trailing partial frame bytes safely
        val fourChWithTrailing = encodePcm16(intArrayOf(10_000, 2_000, 6_000, 4_000)) + byteArrayOf(1, 2, 3)
        assertEquals(
            listOf(8_000, 3_000),
            decodePcm16(
                StickerAudioProcessor.downmixPcmToStereoOrMono(
                    fourChWithTrailing,
                    sourceChannels = 4,
                    forceMono = false
                )
            )
        )

        // Invalid channel count returns empty safely
        assertEquals(
            0,
            StickerAudioProcessor.downmixPcmToStereoOrMono(stereoInput, sourceChannels = 0, forceMono = false).size
        )
    }

    @Test
    fun normalizeWaveformBuckets_scalesToExpectedRangeAndHandlesSilence() {
        assertEquals(0, StickerAudioProcessor.normalizeWaveformBuckets(FloatArray(0)).size)

        val silent = StickerAudioProcessor.normalizeWaveformBuckets(floatArrayOf(0f, 0f, 0f))
        assertTrue(silent.all { kotlin.math.abs(it - 0.1f) < 0.0001f })

        val normalized = StickerAudioProcessor.normalizeWaveformBuckets(floatArrayOf(0f, 0.25f, 0.5f))
        assertEquals(0.1f, normalized[0], 0.0001f)
        assertEquals(0.55f, normalized[1], 0.0001f)
        assertEquals(1.0f, normalized[2], 0.0001f)
    }

    private fun encodePcm16(samples: IntArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i]
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun decodePcm16(bytes: ByteArray): List<Int> {
        val count = bytes.size / 2
        return List(count) { i ->
            ((bytes[i * 2 + 1].toInt() shl 8) or (bytes[i * 2].toInt() and 0xFF)).toShort().toInt()
        }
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
