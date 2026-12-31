package com.example.stickerme.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.stickerme.utils.DurationValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

data class AudioTrimResult(
    val file: File,
    val durationMs: Long,
    val byteSize: Long,
    val hasEditList: Boolean
)

@Immutable
data class AudioSourceMetadata(
    val durationMs: Long,
    val sampleRateHz: Int,
    val channelCount: Int,
    val mimeType: String,
    val displayName: String?
)

/**
 * Sound Sticker sidecar processor using Android `MediaExtractor` + `MediaMuxer` + `MediaCodec`
 * (API 24+ compatible, zero FFmpeg bloat).
 *
 * Outputs clean ISO-BMFF AAC-LC `.m4a` files matching WhatsApp `2.26.48.10+` requirements:
 * - `ftyp` major_brand = `"M4A "`, minor_version = `0`, compat = `["M4A ", "isom", "iso2"]`
 * - No headerless QuickTime `moov/meta`, no `edts`/`elst` edit list, no `'0'`-filled `free` padding
 * - 32-bit `stco` chunk offsets (never `co64`), 8-byte `mdat` header, `ES_ID = 1`
 * - AAC-LC (`aot == 2`) only (HE-AACv1/v2 streams are transcoded, never passed through blindly)
 * - Strictly `<= 10,000 ms` and `<= 256,000` bytes (safe under WhatsApp's `256 * 1024` byte limit)
 */
object StickerAudioProcessor {
    private const val TAG = "StickerAudioProcessor"
    private const val DEFAULT_MAX_BYTES = 256_000
    private const val MAX_DURATION_MS = DurationValidator.MAX_TRIM_DURATION_MS
    private const val AAC_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
    private const val AAC_OBJECT_TYPE_LC = 2
    private const val AAC_OBJECT_TYPE_SBR = 5
    private const val AAC_OBJECT_TYPE_PS = 29
    internal const val AAC_SAMPLES_PER_FRAME = 1024L
    private const val CODEC_TIMEOUT_US = 10_000L
    private const val MAX_TRANSCODE_IDLE_LOOPS = 800
    private const val MAX_BOX_DEPTH = 12
    private const val WAVEFORM_FALLBACK_LEVEL = 0.35f
    private const val WAVEFORM_MIN_NORMALIZED = 0.1f
    private const val WAVEFORM_TIME_BUDGET_MS = 450L
    private const val WAVEFORM_SHORT_STEP_MS = 150L
    private const val WAVEFORM_DECODE_TIMEOUT_US = 4_000L
    private const val WAVEFORM_MAX_PACKETS_SEQUENTIAL = 240
    private const val WAVEFORM_MAX_PACKETS_PER_BUCKET = 4
    private const val WAVEFORM_MAX_DEQUEUE_PER_BUCKET = 8
    private const val WAVEFORM_MAX_EOS_IDLE_LOOPS = 6
    private const val WAVEFORM_MAX_BUCKETS = 256
    private const val WAVEFORM_SILENCE_EPSILON = 1e-5f
    private val AAC_SAMPLE_RATE_TABLE = intArrayOf(
        96_000, 88_200, 64_000, 48_000, 44_100, 32_000,
        24_000, 22_050, 16_000, 12_000, 11_025, 8_000, 7_350
    )

    private val CONTAINER_BOXES = setOf("moov", "trak", "mdia", "minf", "stbl", "udta")
    private val DROPPED_BOXES = setOf("meta", "edts", "elst", "free", "skip")
    private val BRAND_M4A = byteArrayOf('M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte())
    private val BRAND_ISOM = byteArrayOf('i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
    private val BRAND_ISO2 = byteArrayOf('i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), '2'.code.toByte())

    /**
     * Maximum number of AAC-LC frames (1024 samples/frame) such that
     * `ceil(frames * 1024 * 1000 / sampleRateHz) <= maxDurationMs`.
     */
    internal fun computeMaxAacFrames(
        sampleRateHz: Int,
        maxDurationMs: Long = MAX_DURATION_MS
    ): Int {
        require(sampleRateHz > 0) { "sampleRateHz must be > 0, got $sampleRateHz" }
        require(maxDurationMs > 0L) { "maxDurationMs must be > 0, got $maxDurationMs" }
        return ((maxDurationMs * sampleRateHz.toLong()) / (1000L * AAC_SAMPLES_PER_FRAME))
            .toInt()
            .coerceAtLeast(1)
    }

    /**
     * Upper-bound duration in microseconds of a single 1024-sample AAC-LC frame.
     */
    internal fun computeAacFrameDurationUs(sampleRateHz: Int): Long {
        require(sampleRateHz > 0) { "sampleRateHz must be > 0, got $sampleRateHz" }
        return (AAC_SAMPLES_PER_FRAME * 1_000_000L + sampleRateHz.toLong() - 1L) / sampleRateHz.toLong()
    }

    /**
     * Exact integer `ceil(duration * 1000 / timescale)` matching Rust `validators.rs` (`div_ceil`).
     */
    internal fun divCeilMs(duration: Long, timescale: Long): Long {
        require(timescale > 0L) { "timescale must be > 0, got $timescale" }
        if (duration <= 0L) return 0L
        val numer = BigInteger.valueOf(duration).multiply(BigInteger.valueOf(1000L))
        val (quotient, remainder) = numer.divideAndRemainder(BigInteger.valueOf(timescale))
        val ceilVal = if (remainder.signum() > 0) quotient.add(BigInteger.ONE) else quotient
        return ceilVal.longValueExact()
    }

    /**
     * Parses `moov/mvhd` (version 0 or 1) from an MP4/M4A buffer and computes exact `div_ceil` ms.
     */
    internal fun parseMvhdDurationMs(bytes: ByteArray): Long? {
        var pos = 0
        while (pos + 8 <= bytes.size) {
            val (boxSize, hdrSize) = readByteBoxBounds(bytes, pos, bytes.size) ?: return null
            val boxEnd = (pos.toLong() + boxSize).toInt()
            if (String(bytes, pos + 4, 4, Charsets.ISO_8859_1) == "moov") {
                var childPos = pos + hdrSize
                while (childPos + 8 <= boxEnd) {
                    val (cSize, cHdr) = readByteBoxBounds(bytes, childPos, boxEnd) ?: return null
                    val cEnd = (childPos.toLong() + cSize).toInt()
                    if (String(bytes, childPos + 4, 4, Charsets.ISO_8859_1) == "mvhd") {
                        val p = childPos + cHdr
                        if (p >= cEnd) return null
                        val version = bytes[p].toInt() and 0xFF
                        val timescale: Long
                        val rawDuration: Long
                        when (version) {
                            0 -> {
                                if (p + 20 > cEnd) return null
                                timescale = readUInt32Be(bytes, p + 12)
                                rawDuration = readUInt32Be(bytes, p + 16)
                            }
                            1 -> {
                                if (p + 32 > cEnd) return null
                                timescale = readUInt32Be(bytes, p + 20)
                                rawDuration = readUInt64Be(bytes, p + 24)
                                if (rawDuration < 0L) return null
                            }
                            else -> return null
                        }
                        if (timescale <= 0L) return null
                        return divCeilMs(rawDuration, timescale)
                    }
                    childPos = cEnd
                }
                return null
            }
            pos = boxEnd
        }
        return null
    }

    private sealed interface MediaInputSource {
        val label: String

        data class FileSource(val file: File) : MediaInputSource {
            override val label: String get() = file.absolutePath
        }

        data class UriSource(val context: Context, val uri: Uri) : MediaInputSource {
            override val label: String get() = uri.toString()
        }
    }

    private fun configureExtractor(
        extractor: MediaExtractor,
        source: MediaInputSource
    ): ParcelFileDescriptor? {
        return when (source) {
            is MediaInputSource.FileSource -> {
                extractor.setDataSource(source.file.absolutePath)
                null
            }
            is MediaInputSource.UriSource -> {
                try {
                    extractor.setDataSource(source.context, source.uri, null)
                    null
                } catch (e: Exception) {
                    val pfd = source.context.contentResolver.openFileDescriptor(source.uri, "r")
                        ?: throw e
                    try {
                        val statSize = pfd.statSize
                        if (statSize > 0L) {
                            extractor.setDataSource(pfd.fileDescriptor, 0L, statSize)
                        } else {
                            extractor.setDataSource(pfd.fileDescriptor)
                        }
                        pfd
                    } catch (inner: Exception) {
                        try {
                            pfd.close()
                        } catch (_: Exception) {
                        }
                        throw inner
                    }
                }
            }
        }
    }

    private fun safeClose(pfd: ParcelFileDescriptor?) {
        if (pfd == null) return
        try {
            pfd.close()
        } catch (e: Exception) {
            Log.w(TAG, "ParcelFileDescriptor close warning: ${e.message}")
        }
    }

    /**
     * Zero-copy inspection of an audio/video URI's first audio track metadata and display name.
     * Always releases native extractors, retrievers, descriptors, and cursors in `finally`.
     */
    fun inspectAudioMetadata(context: Context, uri: Uri): Result<AudioSourceMetadata> {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        return try {
            pfd = configureExtractor(extractor, MediaInputSource.UriSource(context, uri))
            var audioFormat: MediaFormat? = null
            var audioMime: String? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    audioFormat = format
                    audioMime = mime
                    break
                }
            }
            if (audioFormat == null || audioMime == null) {
                return Result.failure(IllegalStateException("No supported audio track found."))
            }

            val sampleRateHz = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 }
                    ?: resolveSampleRateHz(audioFormat)
            } else {
                resolveSampleRateHz(audioFormat)
            }
            val channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else {
                1
            }
            val extractorDurationMs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                (audioFormat.getLong(MediaFormat.KEY_DURATION) / 1_000L).coerceAtLeast(0L)
            } else {
                0L
            }
            val durationMs = if (extractorDurationMs > 0L) {
                extractorDurationMs
            } else {
                measureAudioDurationMs(context, uri).coerceAtLeast(0L)
            }
            val displayName = queryDisplayName(context, uri)
            Result.success(
                AudioSourceMetadata(
                    durationMs = durationMs,
                    sampleRateHz = sampleRateHz,
                    channelCount = channelCount,
                    mimeType = audioMime,
                    displayName = displayName
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "inspectAudioMetadata failed for $uri: ${e.message}", e)
            Result.failure(e)
        } finally {
            safeRelease(extractor)
            safeClose(pfd)
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val colIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (colIdx >= 0 && !cursor.isNull(colIdx)) {
                            cursor.getString(colIdx)?.trim()?.takeIf { it.isNotEmpty() }
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
        } catch (e: Exception) {
            Log.w(TAG, "DISPLAY_NAME lookup warning for $uri: ${e.message}")
            null
        }
    }

    /**
     * Extracts normalized waveform bars (`0.1f..1.0f`) across `[windowStartMs, windowEndMs]`
     * on `Dispatchers.IO` using bounded sparse seeks so 30-minute audio completes quickly.
     * Falls back to a flat `0.35f` array if codec decoding fails, is unsupported, or yields no PCM.
     */
    suspend fun extractWaveformAmplitudes(
        context: Context,
        uri: Uri,
        windowStartMs: Long,
        windowEndMs: Long,
        bucketCount: Int = 48
    ): FloatArray = withContext(Dispatchers.IO) {
        val safeBuckets = bucketCount.coerceIn(1, WAVEFORM_MAX_BUCKETS)
        val safeStartMs = windowStartMs.coerceAtLeast(0L)
        val safeEndMs = windowEndMs.coerceAtLeast(safeStartMs)
        if (safeEndMs <= safeStartMs) {
            return@withContext flatWaveform(safeBuckets)
        }

        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        var decoder: MediaCodec? = null
        try {
            pfd = configureExtractor(extractor, MediaInputSource.UriSource(context, uri))
            val trackInfo = findAudioTrack(extractor) ?: return@withContext flatWaveform(safeBuckets)
            extractor.selectTrack(trackInfo.index)
            val format = trackInfo.format
            val totalDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                0L
            }
            val startUs = safeStartMs * 1_000L
            val requestedEndUs = safeEndMs * 1_000L
            val endUs = if (totalDurationUs > startUs) {
                min(requestedEndUs, totalDurationUs)
            } else {
                requestedEndUs
            }
            val windowUs = (endUs - startUs).coerceAtLeast(1_000L)
            val deadlineMs = SystemClock.elapsedRealtime() + WAVEFORM_TIME_BUDGET_MS
            val rawPeaks = FloatArray(safeBuckets)
            val sampled = BooleanArray(safeBuckets)

            val pcmEncoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            if (trackInfo.mime.equals(MediaFormat.MIMETYPE_AUDIO_RAW, ignoreCase = true)) {
                sampleRawWaveform(
                    extractor = extractor,
                    startUs = startUs,
                    endUs = endUs,
                    windowUs = windowUs,
                    pcmEncoding = pcmEncoding,
                    deadlineMs = deadlineMs,
                    rawPeaks = rawPeaks,
                    sampled = sampled
                )
            } else {
                decoder = MediaCodec.createDecoderByType(trackInfo.mime).apply {
                    configure(format, null, null, 0)
                    start()
                }
                val bucketStepMs = (windowUs / 1_000L) / safeBuckets.toLong()
                if (bucketStepMs < WAVEFORM_SHORT_STEP_MS) {
                    sampleCompressedSequential(
                        extractor = extractor,
                        decoder = decoder,
                        startUs = startUs,
                        endUs = endUs,
                        windowUs = windowUs,
                        initialPcmEncoding = pcmEncoding,
                        deadlineMs = deadlineMs,
                        rawPeaks = rawPeaks,
                        sampled = sampled
                    )
                } else {
                    sampleCompressedSparse(
                        extractor = extractor,
                        decoder = decoder,
                        startUs = startUs,
                        windowUs = windowUs,
                        initialPcmEncoding = pcmEncoding,
                        deadlineMs = deadlineMs,
                        rawPeaks = rawPeaks,
                        sampled = sampled
                    )
                }
            }

            if (sampled.none { it }) {
                return@withContext flatWaveform(safeBuckets)
            }
            val filled = fillMissingWaveformSamples(rawPeaks, sampled)
            normalizeWaveformBuckets(filled)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "extractWaveformAmplitudes fallback for $uri: ${e.message}")
            flatWaveform(safeBuckets)
        } finally {
            safeRelease(decoder)
            safeRelease(extractor)
            safeClose(pfd)
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): AudioTrackInfo? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/", ignoreCase = true)) {
                return AudioTrackInfo(i, mime, format)
            }
        }
        return null
    }

    private fun flatWaveform(bucketCount: Int): FloatArray {
        return FloatArray(bucketCount) { WAVEFORM_FALLBACK_LEVEL }
    }

    private suspend fun sampleRawWaveform(
        extractor: MediaExtractor,
        startUs: Long,
        endUs: Long,
        windowUs: Long,
        pcmEncoding: Int,
        deadlineMs: Long,
        rawPeaks: FloatArray,
        sampled: BooleanArray
    ) {
        val bucketCount = rawPeaks.size
        val bucketStepMs = (windowUs / 1_000L) / bucketCount.toLong()
        val buf = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
        if (bucketStepMs < WAVEFORM_SHORT_STEP_MS) {
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var packets = 0
            while (packets < WAVEFORM_MAX_PACKETS_SEQUENTIAL && SystemClock.elapsedRealtime() < deadlineMs) {
                coroutineContext.ensureActive()
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val ptsUs = extractor.sampleTime
                if (ptsUs > endUs) break
                if (ptsUs >= startUs) {
                    buf.position(0)
                    buf.limit(size)
                    val rms = computePcmRms(buf, pcmEncoding)
                    val bucket = (((ptsUs - startUs) * bucketCount.toLong()) / windowUs)
                        .toInt()
                        .coerceIn(0, bucketCount - 1)
                    if (rms > rawPeaks[bucket] || !sampled[bucket]) {
                        rawPeaks[bucket] = maxOf(rawPeaks[bucket], rms)
                        sampled[bucket] = true
                    }
                }
                packets++
                extractor.advance()
            }
        } else {
            for (b in 0 until bucketCount) {
                coroutineContext.ensureActive()
                if (SystemClock.elapsedRealtime() >= deadlineMs) break
                val targetUs = startUs + ((b.toLong() * windowUs) / bucketCount.toLong())
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size > 0) {
                    buf.position(0)
                    buf.limit(size)
                    rawPeaks[b] = computePcmRms(buf, pcmEncoding)
                    sampled[b] = true
                }
            }
        }
    }

    private suspend fun sampleCompressedSequential(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        startUs: Long,
        endUs: Long,
        windowUs: Long,
        initialPcmEncoding: Int,
        deadlineMs: Long,
        rawPeaks: FloatArray,
        sampled: BooleanArray
    ) {
        val bucketCount = rawPeaks.size
        val decInfo = MediaCodec.BufferInfo()
        var pcmEncoding = initialPcmEncoding
        var inputDone = false
        var outputDone = false
        var packets = 0
        var idleAfterInputDone = 0
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        while (!outputDone && SystemClock.elapsedRealtime() < deadlineMs) {
            coroutineContext.ensureActive()
            if (!inputDone) {
                val inIdx = decoder.dequeueInputBuffer(WAVEFORM_DECODE_TIMEOUT_US)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        val size = extractor.readSampleData(inBuf, 0)
                        val ptsUs = extractor.sampleTime
                        if (size < 0 || ptsUs > endUs || packets >= WAVEFORM_MAX_PACKETS_SEQUENTIAL) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, size, ptsUs.coerceAtLeast(0L), 0)
                            packets++
                            extractor.advance()
                        }
                    }
                }
            }

            val outIdx = decoder.dequeueOutputBuffer(decInfo, WAVEFORM_DECODE_TIMEOUT_US)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    idleAfterInputDone = 0
                    val outFormat = decoder.outputFormat
                    if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                }
                outIdx >= 0 -> {
                    idleAfterInputDone = 0
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (outBuf != null && decInfo.size > 0 && decInfo.presentationTimeUs >= startUs) {
                        outBuf.position(decInfo.offset)
                        outBuf.limit(decInfo.offset + decInfo.size)
                        val rms = computePcmRms(outBuf, pcmEncoding)
                        val bucket = (((decInfo.presentationTimeUs - startUs) * bucketCount.toLong()) / windowUs)
                            .toInt()
                            .coerceIn(0, bucketCount - 1)
                        rawPeaks[bucket] = maxOf(rawPeaks[bucket], rms)
                        sampled[bucket] = true
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if (isEos || decInfo.presentationTimeUs > endUs) outputDone = true
                }
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                    idleAfterInputDone++
                    if (idleAfterInputDone >= WAVEFORM_MAX_EOS_IDLE_LOOPS) outputDone = true
                }
            }
        }
    }

    private suspend fun sampleCompressedSparse(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        startUs: Long,
        windowUs: Long,
        initialPcmEncoding: Int,
        deadlineMs: Long,
        rawPeaks: FloatArray,
        sampled: BooleanArray
    ) {
        val bucketCount = rawPeaks.size
        val decInfo = MediaCodec.BufferInfo()
        var pcmEncoding = initialPcmEncoding

        for (b in 0 until bucketCount) {
            coroutineContext.ensureActive()
            if (SystemClock.elapsedRealtime() >= deadlineMs) break
            val targetUs = startUs + ((b.toLong() * windowUs) / bucketCount.toLong())
            if (b > 0) decoder.flush()
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            var fed = 0
            var gotSample = false
            var attempts = 0
            while (!gotSample && attempts < WAVEFORM_MAX_DEQUEUE_PER_BUCKET &&
                SystemClock.elapsedRealtime() < deadlineMs
            ) {
                attempts++
                if (fed < WAVEFORM_MAX_PACKETS_PER_BUCKET) {
                    val inIdx = decoder.dequeueInputBuffer(WAVEFORM_DECODE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                fed = WAVEFORM_MAX_PACKETS_PER_BUCKET
                            } else {
                                decoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    size,
                                    extractor.sampleTime.coerceAtLeast(0L),
                                    0
                                )
                                fed++
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(decInfo, WAVEFORM_DECODE_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && decInfo.size > 0) {
                            outBuf.position(decInfo.offset)
                            outBuf.limit(decInfo.offset + decInfo.size)
                            rawPeaks[b] = computePcmRms(outBuf, pcmEncoding)
                            sampled[b] = true
                            gotSample = true
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                    }
                }
            }
        }
    }

    private fun computePcmRms(buffer: ByteBuffer, pcmEncoding: Int): Float {
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        var sumSq = 0.0
        var count = 0
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                while (dup.remaining() >= 4 && count < 512) {
                    val sample = dup.float.toDouble()
                    if (sample.isFinite()) {
                        val clamped = sample.coerceIn(-1.0, 1.0)
                        sumSq += clamped * clamped
                        count++
                    }
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                while (dup.hasRemaining() && count < 1024) {
                    val sample = ((dup.get().toInt() and 0xFF) - 128) / 128.0
                    sumSq += sample * sample
                    count++
                }
            }
            else -> {
                while (dup.remaining() >= 2 && count < 1024) {
                    val sample = dup.short.toDouble() / 32768.0
                    sumSq += sample * sample
                    count++
                }
            }
        }
        if (count == 0) return 0f
        return sqrt(sumSq / count.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    private fun fillMissingWaveformSamples(rawPeaks: FloatArray, sampled: BooleanArray): FloatArray {
        val filled = rawPeaks.copyOf()
        var lastValid = -1
        for (i in filled.indices) {
            if (sampled[i]) {
                lastValid = i
            } else if (lastValid >= 0) {
                filled[i] = filled[lastValid]
            }
        }
        var nextValid = -1
        for (i in filled.indices.reversed()) {
            if (sampled[i]) {
                nextValid = i
            } else if (!sampled[i] && nextValid >= 0 && filled[i] == 0f) {
                filled[i] = filled[nextValid]
            }
        }
        return filled
    }

    /**
     * Normalizes decoded waveform RMS buckets into `[0.1f, 1.0f]` for UI rendering.
     * Truly silent decoded inputs (`max <= 1e-5f`) map cleanly to minimum bars (`0.1f`).
     */
    internal fun normalizeWaveformBuckets(raw: FloatArray): FloatArray {
        if (raw.isEmpty()) return FloatArray(0)
        var maxPeak = 0f
        for (value in raw) {
            if (value.isFinite() && value > maxPeak) {
                maxPeak = value
            }
        }
        if (maxPeak <= WAVEFORM_SILENCE_EPSILON) {
            return FloatArray(raw.size) { WAVEFORM_MIN_NORMALIZED }
        }
        val scale = 1f - WAVEFORM_MIN_NORMALIZED
        return FloatArray(raw.size) { i ->
            val v = raw[i].takeIf { it.isFinite() } ?: 0f
            WAVEFORM_MIN_NORMALIZED + scale * (abs(v) / maxPeak).coerceIn(0f, 1f)
        }
    }

    /**
     * Zero-copy overload reading directly from [context] + [uri] via `MediaExtractor` (no full-file copy).
     * Writes atomically via a `.tmp` sibling and enforces `mvhd div_ceil <= 10,000 ms`.
     */
    suspend fun extractTrimmedAudio(
        context: Context,
        uri: Uri,
        outFile: File,
        startMs: Long,
        endMs: Long,
        maxBytes: Int = DEFAULT_MAX_BYTES
    ): Result<AudioTrimResult> = withContext(Dispatchers.IO) {
        extractTrimmedAudioFromSource(
            source = MediaInputSource.UriSource(context, uri),
            outFile = outFile,
            startMs = startMs,
            endMs = endMs,
            maxBytes = maxBytes
        )
    }

    /**
     * Extracts and trims `[startMs, endMs]` audio from [srcFile] into [outFile] (`.m4a`).
     * Writes atomically via a `.tmp` sibling and cleans up all native codecs in `finally`.
     */
    suspend fun extractTrimmedAudio(
        srcFile: File,
        outFile: File,
        startMs: Long,
        endMs: Long,
        maxBytes: Int = DEFAULT_MAX_BYTES
    ): Result<AudioTrimResult> = withContext(Dispatchers.IO) {
        if (!srcFile.exists() || !srcFile.isFile || srcFile.length() <= 0L) {
            val err = IllegalArgumentException("File video sumber tidak ditemukan: ${srcFile.absolutePath}")
            Log.e(TAG, err.message.orEmpty(), err)
            return@withContext Result.failure(err)
        }
        extractTrimmedAudioFromSource(
            source = MediaInputSource.FileSource(srcFile),
            outFile = outFile,
            startMs = startMs,
            endMs = endMs,
            maxBytes = maxBytes
        )
    }

    private fun extractTrimmedAudioFromSource(
        source: MediaInputSource,
        outFile: File,
        startMs: Long,
        endMs: Long,
        maxBytes: Int
    ): Result<AudioTrimResult> {
        val trimDurationMs = endMs - startMs
        if (startMs < 0L || trimDurationMs <= 0L || trimDurationMs > MAX_DURATION_MS) {
            val err = IllegalArgumentException(
                "Rentang trim audio tidak valid: ${startMs}..${endMs}ms (maks ${MAX_DURATION_MS}ms)."
            )
            Log.e(TAG, err.message.orEmpty(), err)
            return Result.failure(err)
        }

        val safeMaxBytes = maxBytes.coerceIn(16_384, 256 * 1024)
        val tmpFile = File("${outFile.absolutePath}.tmp")
        return try {
            outFile.parentFile?.let { parent ->
                if (!parent.exists() && !parent.mkdirs()) {
                    throw IllegalStateException("Gagal membuat folder audio: ${parent.absolutePath}")
                }
            }
            if (tmpFile.exists()) tmpFile.delete()

            val trackInfo = inspectAudioTrack(source)
                ?: throw IllegalStateException("Video tidak memiliki track audio yang didukung.")

            val aacPassthroughCheck = inspectAacLcEligibility(trackInfo.format)
            val canTryPassthrough = trackInfo.mime.equals(AAC_MIME, ignoreCase = true) && aacPassthroughCheck.first
            if (trackInfo.mime.equals(AAC_MIME, ignoreCase = true) && !aacPassthroughCheck.first) {
                Log.d(TAG, "Skipping AAC pass-through (${aacPassthroughCheck.second}); transcoding to AAC-LC.")
            }
            var wroteFile = false

            if (canTryPassthrough) {
                val passThroughDur = trimAacPassthrough(source, tmpFile, trackInfo.index, startMs, endMs)
                if (passThroughDur > 0L && tmpFile.exists() && tmpFile.length() in 1L..safeMaxBytes.toLong()) {
                    wroteFile = true
                    Log.d(TAG, "AAC-LC pass-through succeeded: ${tmpFile.length()} B, ${passThroughDur}ms")
                } else {
                    Log.d(
                        TAG,
                        "Pass-through output unsuitable (${tmpFile.length()} B / ${passThroughDur}ms), transcoding to AAC-LC"
                    )
                    tmpFile.delete()
                }
            }

            if (!wroteFile) {
                val bitrateLadder = listOf(64_000, 48_000, 32_000)
                var lastErr: Exception? = null
                for (bitrate in bitrateLadder) {
                    tmpFile.delete()
                    try {
                        val forceMono = bitrate <= 32_000
                        val durMs = transcodeToAacM4a(
                            source = source,
                            outFile = tmpFile,
                            trackIndex = trackInfo.index,
                            inputFormat = trackInfo.format,
                            startMs = startMs,
                            endMs = endMs,
                            targetBitrateBps = bitrate,
                            forceMono = forceMono
                        )
                        if (durMs > 0L && tmpFile.exists() && tmpFile.length() in 1L..safeMaxBytes.toLong()) {
                            wroteFile = true
                            Log.d(
                                TAG,
                                "AAC-LC transcode succeeded @ ${bitrate}bps (mono=$forceMono): ${tmpFile.length()} B, ${durMs}ms"
                            )
                            break
                        }
                        lastErr = IllegalStateException(
                            "Output audio ${tmpFile.length()} B melebihi batas $safeMaxBytes B pada ${bitrate}bps."
                        )
                    } catch (e: Exception) {
                        lastErr = e
                        Log.w(TAG, "AAC-LC transcode @ ${bitrate}bps failed: ${e.message}")
                    }
                }
                if (!wroteFile) {
                    throw lastErr ?: IllegalStateException("Gagal memproses track audio ke AAC-LC.")
                }
            }

            // Rewrite MediaMuxer's `mp42` container into clean WhatsApp-compliant `M4A ` container:
            // ftyp='M4A ' ['M4A ','isom','iso2'], no moov/meta, no edts/elst, no free, stco, 8B mdat, ES_ID=1.
            val cleanResult = remuxToCleanM4a(tmpFile)
            cleanResult.getOrElse { remuxErr ->
                throw IllegalStateException(
                    "Gagal membersihkan container MP4 ke M4A: ${remuxErr.message}",
                    remuxErr
                )
            }
            val hasEditListAfter = hasMp4EditList(tmpFile)
            if (hasEditListAfter) {
                throw IllegalStateException("File M4A masih mengandung edts/elst setelah clean remux.")
            }

            // Self-check exact mvhd duration with div_ceil (never mask overshoot!).
            val cleanBytes = tmpFile.readBytes()
            val mvhdDurationMs = parseMvhdDurationMs(cleanBytes)
                ?: throw IllegalStateException("Header mvhd tidak ditemukan pada file M4A hasil remux.")
            if (mvhdDurationMs <= 0L) {
                throw IllegalStateException("Durasi mvhd tidak valid: ${mvhdDurationMs}ms.")
            }
            if (mvhdDurationMs > MAX_DURATION_MS) {
                throw IllegalStateException(
                    "Durasi audio hasil trim melebihi batas: max_ms=$MAX_DURATION_MS, actual_ms=$mvhdDurationMs."
                )
            }
            val byteSize = tmpFile.length()
            if (byteSize <= 0L || byteSize > safeMaxBytes.toLong()) {
                throw IllegalStateException("Ukuran audio hasil trim tidak valid: $byteSize B (maks $safeMaxBytes B).")
            }

            if (outFile.exists() && !outFile.delete()) {
                Log.w(TAG, "Failed to delete existing audio file before rename: ${outFile.absolutePath}")
            }
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }

            Result.success(
                AudioTrimResult(
                    file = outFile,
                    durationMs = mvhdDurationMs,
                    byteSize = outFile.length(),
                    hasEditList = hasEditListAfter
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "extractTrimmedAudio failed for ${source.label}: ${e.message}", e)
            Result.failure(e)
        } finally {
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
        }
    }

    /**
     * Pure-Kotlin MP4 container inspector checking whether any `edts` or `elst` edit-list box
     * exists inside [file]. Never throws on truncated or malformed inputs.
     */
    fun hasMp4EditList(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 8L) return false
        return try {
            RandomAccessFile(file, "r").use { raf ->
                scanEditListBoxes(raf, 0L, raf.length(), depth = 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "hasMp4EditList scan warning for ${file.name}: ${e.message}")
            false
        }
    }

    /**
     * In-memory variant of [hasMp4EditList] for unit tests and byte inspection.
     */
    fun hasMp4EditList(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return scanEditListBytes(bytes, 0, bytes.size, depth = 0)
    }

    private data class AudioTrackInfo(
        val index: Int,
        val mime: String,
        val format: MediaFormat
    )

    private fun inspectAudioTrack(source: MediaInputSource): AudioTrackInfo? {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        return try {
            pfd = configureExtractor(extractor, source)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    return AudioTrackInfo(i, mime, format)
                }
            }
            null
        } finally {
            safeRelease(extractor)
            safeClose(pfd)
        }
    }

    private fun resolveSampleRateHz(format: MediaFormat): Int {
        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (sr > 0) return sr.coerceIn(7_350, 96_000)
        }
        val csdBuf = format.getByteBuffer("csd-0")
        if (csdBuf != null) {
            val dup = csdBuf.duplicate()
            if (dup.remaining() >= 2) {
                val csd = ByteArray(dup.remaining())
                dup.get(csd)
                val reader = BitReader(csd)
                var aot = reader.readBits(5)
                if (aot == 31) {
                    val ext = reader.readBits(6)
                    if (ext != null) aot = 32 + ext
                }
                val freqIdx = reader.readBits(4)
                if (freqIdx != null && freqIdx in AAC_SAMPLE_RATE_TABLE.indices) {
                    return AAC_SAMPLE_RATE_TABLE[freqIdx]
                }
            }
        }
        return 44_100
    }

    /**
     * Parses ISO 14496-3 `AudioSpecificConfig` bytes (`csd-0`) to detect the effective AAC object
     * type and whether SBR/PS extensions are actively enabled.
     */
    internal data class AacConfigInfo(
        val audioObjectType: Int,
        val sbrPresent: Boolean,
        val psPresent: Boolean
    ) {
        val isPureAacLc: Boolean
            get() = audioObjectType == AAC_OBJECT_TYPE_LC && !sbrPresent && !psPresent
    }

    internal fun parseAacAudioSpecificConfig(csd0: ByteArray): AacConfigInfo? {
        if (csd0.size < 2) return null
        val reader = BitReader(csd0)
        var aot = reader.readBits(5) ?: return null
        if (aot == 31) {
            val ext = reader.readBits(6) ?: return null
            aot = 32 + ext
        }
        val freqIdx = reader.readBits(4) ?: return null
        if (freqIdx == 15) {
            reader.readBits(24) ?: return null
        }
        reader.readBits(4) ?: return null // channelConfiguration

        var sbrPresent = aot == AAC_OBJECT_TYPE_SBR || aot == AAC_OBJECT_TYPE_PS
        var psPresent = aot == AAC_OBJECT_TYPE_PS

        if (aot == AAC_OBJECT_TYPE_SBR || aot == AAC_OBJECT_TYPE_PS) {
            val extFreqIdx = reader.readBits(4) ?: return AacConfigInfo(aot, sbrPresent, psPresent)
            if (extFreqIdx == 15) {
                reader.readBits(24) ?: return AacConfigInfo(aot, sbrPresent, psPresent)
            }
            val extAot = reader.readBits(5) ?: return AacConfigInfo(aot, sbrPresent, psPresent)
            if (extAot == 22) {
                reader.readBits(4) // extChannelConfig
            }
            return AacConfigInfo(aot, sbrPresent, psPresent)
        }

        // GASpecificConfig (minimum 3 bits for standard AAC-LC)
        if (aot == AAC_OBJECT_TYPE_LC && reader.remainingBits() >= 3) {
            reader.readBits(1) // frameLengthFlag
            val dependsOnCore = reader.readBits(1) ?: 0
            if (dependsOnCore == 1) {
                reader.readBits(14)
            }
            val extensionFlag = reader.readBits(1) ?: 0
            if (extensionFlag == 0 && reader.remainingBits() >= 16) {
                val syncExt = reader.readBits(11)
                if (syncExt == 0x2B7) {
                    val extAot = reader.readBits(5)
                    if (extAot == AAC_OBJECT_TYPE_SBR) {
                        val sbrFlag = reader.readBits(1) ?: 0
                        sbrPresent = sbrFlag == 1
                        if (sbrPresent) {
                            val extFreqIdx = reader.readBits(4)
                            if (extFreqIdx == 15) {
                                reader.readBits(24)
                            }
                            if (reader.remainingBits() >= 12) {
                                val psSyncExt = reader.readBits(11)
                                if (psSyncExt == 0x548) {
                                    psPresent = (reader.readBits(1) ?: 0) == 1
                                }
                            }
                        }
                    }
                }
            }
        }
        return AacConfigInfo(aot, sbrPresent, psPresent)
    }

    private fun inspectAacLcEligibility(format: MediaFormat): Pair<Boolean, String> {
        if (format.containsKey(MediaFormat.KEY_AAC_PROFILE)) {
            val profile = format.getInteger(MediaFormat.KEY_AAC_PROFILE)
            if (profile != MediaCodecInfo.CodecProfileLevel.AACObjectLC) {
                return false to "profile=$profile != AACObjectLC(2)"
            }
        }
        val csdBuf = format.getByteBuffer("csd-0")
            ?: return false to "missing csd-0 AudioSpecificConfig"
        val dup = csdBuf.duplicate()
        val csdBytes = ByteArray(dup.remaining())
        dup.get(csdBytes)
        val info = parseAacAudioSpecificConfig(csdBytes)
            ?: return false to "unparseable csd-0 (${csdBytes.size} B)"
        return if (info.isPureAacLc) {
            true to "AAC-LC (aot=${info.audioObjectType})"
        } else {
            false to "aot=${info.audioObjectType}, sbr=${info.sbrPresent}, ps=${info.psPresent}"
        }
    }

    private class BitReader(private val data: ByteArray) {
        private var bitPos = 0

        fun remainingBits(): Int = (data.size * 8) - bitPos

        fun readBits(count: Int): Int? {
            if (count <= 0 || count > 31 || remainingBits() < count) return null
            var result = 0
            repeat(count) {
                val byteIdx = bitPos ushr 3
                val shift = 7 - (bitPos and 7)
                val bit = (data[byteIdx].toInt() ushr shift) and 1
                result = (result shl 1) or bit
                bitPos++
            }
            return result
        }
    }

    private fun trimAacPassthrough(
        source: MediaInputSource,
        outFile: File,
        trackIndex: Int,
        startMs: Long,
        endMs: Long
    ): Long {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        val startUs = startMs * 1_000L
        val clampedEndUs = min(endMs * 1_000L, startUs + MAX_DURATION_MS * 1_000L)
        val clampedRangeUs = (clampedEndUs - startUs).coerceAtLeast(0L)
        val clampedRangeMs = (clampedRangeUs / 1_000L).coerceAtLeast(1L)
        var firstSamplePtsUs = -1L
        var lastWrittenUs = 0L
        var writtenFrames = 0
        var frameDurationUs = computeAacFrameDurationUs(44_100)

        return try {
            pfd = configureExtractor(extractor, source)
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val (eligible, reason) = inspectAacLcEligibility(format)
            if (!eligible) {
                Log.w(TAG, "trimAacPassthrough rejected non-AAC-LC stream: $reason")
                return 0L
            }
            val sampleRate = resolveSampleRateHz(format)
            val maxAacFrames = computeMaxAacFrames(sampleRate, min(clampedRangeMs, MAX_DURATION_MS))
            frameDurationUs = computeAacFrameDurationUs(sampleRate)
            val maxInputSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 512 * 1024)
            } else {
                256 * 1024
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxerTrack = muxer.addTrack(format)
            muxer.start()
            muxerStarted = true

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val buffer = ByteBuffer.allocate(maxInputSize)
            val info = MediaCodec.BufferInfo()

            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs < 0L) break
                if (sampleTimeUs > clampedEndUs) break

                if (firstSamplePtsUs < 0L) {
                    // Accept a slight sync-frame lead-in (<= 1 AAC frame) so short clips or end trims
                    // do not lose their opening frame, while staying strictly capped by maxAacFrames.
                    if (sampleTimeUs < (startUs - frameDurationUs).coerceAtLeast(0L)) {
                        extractor.advance()
                        continue
                    }
                    firstSamplePtsUs = sampleTimeUs
                }

                val relPtsUs = (sampleTimeUs - firstSamplePtsUs).coerceAtLeast(0L)
                if (writtenFrames >= maxAacFrames || (relPtsUs + frameDurationUs) > clampedRangeUs) {
                    break
                }

                if (relPtsUs >= lastWrittenUs) {
                    info.presentationTimeUs = relPtsUs
                    info.flags = mapExtractorFlagsToCodecFlags(extractor.sampleFlags)
                    muxer.writeSampleData(muxerTrack, buffer, info)
                    lastWrittenUs = relPtsUs
                    writtenFrames++
                }
                extractor.advance()
            }

            if (writtenFrames == 0) 0L else ((lastWrittenUs + frameDurationUs) / 1_000L).coerceAtLeast(1L)
        } catch (e: Exception) {
            Log.w(TAG, "trimAacPassthrough failed: ${e.message}")
            0L
        } finally {
            safeRelease(muxer, muxerStarted)
            safeRelease(extractor)
            safeClose(pfd)
        }
    }

    private fun transcodeToAacM4a(
        source: MediaInputSource,
        outFile: File,
        trackIndex: Int,
        inputFormat: MediaFormat,
        startMs: Long,
        endMs: Long,
        targetBitrateBps: Int,
        forceMono: Boolean
    ): Long {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrackIndex = -1

        val startUs = startMs * 1_000L
        val clampedEndUs = min(endMs * 1_000L, startUs + MAX_DURATION_MS * 1_000L)
        val clampedRangeUs = (clampedEndUs - startUs).coerceAtLeast(0L)
        val clampedRangeMs = (clampedRangeUs / 1_000L).coerceAtLeast(1L)
        var inputDone = false
        var decoderDone = false
        var encoderInputDone = false
        var encoderDone = false
        var firstPcmUs = -1L
        var firstEncPtsUs = -1L
        var lastMuxedUs = 0L
        var writtenAacFrames = 0
        var fedPcmFrames = 0L
        var idleLoops = 0

        val decoderMime = inputFormat.getString(MediaFormat.KEY_MIME)
            ?: throw IllegalArgumentException("Missing audio MIME type")
        var sampleRate = resolveSampleRateHz(inputFormat).coerceIn(8_000, 48_000)
        var sourceChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        } else {
            1
        }
        var outputChannels = if (forceMono || sourceChannels == 1) 1 else 2
        var maxPcmFrames = (clampedRangeMs * sampleRate.toLong()) / 1_000L
        var maxAacFrames = computeMaxAacFrames(sampleRate, min(clampedRangeMs, MAX_DURATION_MS))
        var encFrameDurationUs = computeAacFrameDurationUs(sampleRate)

        return try {
            pfd = configureExtractor(extractor, source)
            extractor.selectTrack(trackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            decoder = MediaCodec.createDecoderByType(decoderMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var pendingPcmBytes: ByteArray? = null
            var pendingPcmOffset = 0
            var pendingPcmTimeUs = 0L

            fun ensureEncoderStarted(): MediaCodec {
                encoder?.let { return it }
                val encodeFormat = MediaFormat.createAudioFormat(AAC_MIME, sampleRate, outputChannels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, targetBitrateBps)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                }
                return MediaCodec.createEncoderByType(AAC_MIME).apply {
                    configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }.also { encoder = it }
            }

            while (!encoderDone && idleLoops < MAX_TRANSCODE_IDLE_LOOPS) {
                var progressed = false

                // 1. Feed extractor samples -> decoder (strictly capped at clampedEndUs)
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        progressed = true
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || sampleTimeUs > clampedEndUs || fedPcmFrames >= maxPcmFrames) {
                                decoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    sampleSize,
                                    sampleTimeUs.coerceAtLeast(0L),
                                    0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                // 2. Drain decoder PCM -> pending chunk (strictly capped to [startUs, clampedEndUs] and maxPcmFrames)
                if (!decoderDone && pendingPcmBytes == null) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, CODEC_TIMEOUT_US)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        progressed = true
                        val decFormat = decoder.outputFormat
                        if (decFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = decFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 48_000)
                            maxPcmFrames = (clampedRangeMs * sampleRate.toLong()) / 1_000L
                            maxAacFrames = computeMaxAacFrames(sampleRate, min(clampedRangeMs, MAX_DURATION_MS))
                            encFrameDurationUs = computeAacFrameDurationUs(sampleRate)
                        }
                        if (decFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            sourceChannels = decFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            outputChannels = if (forceMono || sourceChannels == 1) 1 else 2
                        }
                        Log.d(TAG, "Decoder output format: ${sampleRate}Hz, ${sourceChannels}ch -> out ${outputChannels}ch")
                    } else if (outIdx >= 0) {
                        progressed = true
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (outBuf != null && decInfo.size > 0 && fedPcmFrames < maxPcmFrames) {
                            val chunkPtsUs = decInfo.presentationTimeUs
                            if (chunkPtsUs >= startUs && chunkPtsUs <= clampedEndUs) {
                                if (firstPcmUs < 0L) firstPcmUs = chunkPtsUs
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val rawPcm = ByteArray(decInfo.size)
                                outBuf.get(rawPcm)
                                val converted = downmixPcmToStereoOrMono(
                                    pcm = rawPcm,
                                    sourceChannels = sourceChannels,
                                    forceMono = forceMono
                                )
                                val bytesPerSample = 2 * outputChannels
                                val chunkFrames = (converted.size / bytesPerSample).toLong()
                                val remainingPcmFrames = (maxPcmFrames - fedPcmFrames).coerceAtLeast(0L)
                                val keptFrames = min(chunkFrames, remainingPcmFrames)
                                if (keptFrames > 0L) {
                                    val keptBytes = (keptFrames * bytesPerSample.toLong()).toInt()
                                    pendingPcmBytes = if (keptBytes < converted.size) {
                                        converted.copyOfRange(0, keptBytes)
                                    } else {
                                        converted
                                    }
                                    pendingPcmOffset = 0
                                    pendingPcmTimeUs = (chunkPtsUs - firstPcmUs).coerceAtLeast(0L)
                                    fedPcmFrames += keptFrames
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos || fedPcmFrames >= maxPcmFrames) decoderDone = true
                    }
                }

                // 3. Feed pending PCM -> AAC-LC encoder (never enqueue empty 0-byte frames!)
                if (!encoderInputDone && (pendingPcmBytes != null || decoderDone)) {
                    if (pendingPcmBytes == null && encoder == null) {
                        // Nothing decoded inside [startUs, clampedEndUs].
                        encoderInputDone = true
                        encoderDone = true
                    } else {
                        val enc = ensureEncoderStarted()
                        val encInIdx = enc.dequeueInputBuffer(CODEC_TIMEOUT_US)
                        if (encInIdx >= 0) {
                            val encInBuf = enc.getInputBuffer(encInIdx)
                            if (encInBuf != null) {
                                val pending = pendingPcmBytes
                                if (pending != null) {
                                    progressed = true
                                    encInBuf.clear()
                                    val remaining = pending.size - pendingPcmOffset
                                    val toCopy = min(remaining, encInBuf.remaining())
                                    encInBuf.put(pending, pendingPcmOffset, toCopy)
                                    enc.queueInputBuffer(
                                        encInIdx,
                                        0,
                                        toCopy,
                                        pendingPcmTimeUs,
                                        0
                                    )
                                    pendingPcmOffset += toCopy
                                    if (pendingPcmOffset >= pending.size) {
                                        pendingPcmBytes = null
                                        pendingPcmOffset = 0
                                    } else {
                                        val bytesPerSample = 2 * outputChannels
                                        val frames = toCopy / bytesPerSample
                                        pendingPcmTimeUs += (frames * 1_000_000L) / sampleRate
                                    }
                                } else if (decoderDone) {
                                    progressed = true
                                    enc.queueInputBuffer(
                                        encInIdx,
                                        0,
                                        0,
                                        lastMuxedUs,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    encoderInputDone = true
                                }
                            }
                        }
                    }
                }

                // 4. Drain AAC-LC encoder -> MediaMuxer (strictly capped by maxAacFrames & clampedRangeUs
                //    so encoder priming/EOS trailing packets can never push mvhd past 10,000 ms).
                val activeEncoder = encoder
                if (activeEncoder != null) {
                    val encOutIdx = activeEncoder.dequeueOutputBuffer(encInfo, CODEC_TIMEOUT_US)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            progressed = true
                            val outFormat = activeEncoder.outputFormat
                            val (isLc, reason) = inspectAacLcEligibility(outFormat)
                            if (!isLc) {
                                throw IllegalStateException("Encoder emitted non-AAC-LC output: $reason")
                            }
                            val encSampleRate = resolveSampleRateHz(outFormat)
                            maxAacFrames = computeMaxAacFrames(encSampleRate, min(clampedRangeMs, MAX_DURATION_MS))
                            encFrameDurationUs = computeAacFrameDurationUs(encSampleRate)
                            if (!muxerStarted) {
                                muxerTrackIndex = muxer.addTrack(outFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            progressed = true
                            val encOutBuf = activeEncoder.getOutputBuffer(encOutIdx)
                            val isCodecConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                            if (!isCodecConfig && muxerStarted && encOutBuf != null && encInfo.size > 0) {
                                if (firstEncPtsUs < 0L) {
                                    firstEncPtsUs = encInfo.presentationTimeUs
                                }
                                val relPtsUs = (encInfo.presentationTimeUs - firstEncPtsUs).coerceAtLeast(0L)
                                if (writtenAacFrames < maxAacFrames && (relPtsUs + encFrameDurationUs) <= clampedRangeUs) {
                                    encOutBuf.position(encInfo.offset)
                                    encOutBuf.limit(encInfo.offset + encInfo.size)
                                    val pts = relPtsUs.coerceAtLeast(lastMuxedUs)
                                    encInfo.presentationTimeUs = pts
                                    muxer.writeSampleData(muxerTrackIndex, encOutBuf, encInfo)
                                    lastMuxedUs = pts
                                    writtenAacFrames++
                                }
                            }
                            activeEncoder.releaseOutputBuffer(encOutIdx, false)
                            if (isEos) encoderDone = true
                        }
                    }
                }

                idleLoops = if (progressed) 0 else idleLoops + 1
            }

            if (!muxerStarted || firstPcmUs < 0L || writtenAacFrames == 0) {
                0L
            } else {
                ((lastMuxedUs + encFrameDurationUs) / 1_000L).coerceAtLeast(1L)
            }
        } finally {
            safeRelease(muxer, muxerStarted)
            safeRelease(encoder)
            safeRelease(decoder)
            safeRelease(extractor)
            safeClose(pfd)
        }
    }

    /**
     * Downmixes interleaved signed 16-bit little-endian PCM from [sourceChannels] to
     * mono (when [forceMono] or `sourceChannels == 1`) or stereo (2 channels).
     * Handles `> 2` channel layouts safely (including standard 5.1 channel order) without
     * stride corruption or integer overflow/clipping.
     */
    internal fun downmixPcmToStereoOrMono(
        pcm: ByteArray,
        sourceChannels: Int,
        forceMono: Boolean
    ): ByteArray {
        if (sourceChannels <= 0 || pcm.size < sourceChannels * 2) return ByteArray(0)
        val targetChannels = if (forceMono || sourceChannels == 1) 1 else 2
        val srcBytesPerFrame = sourceChannels * 2
        val frameCount = pcm.size / srcBytesPerFrame
        if (sourceChannels == targetChannels) {
            val alignedLen = frameCount * srcBytesPerFrame
            return if (alignedLen == pcm.size) pcm else pcm.copyOfRange(0, alignedLen)
        }

        val out = ByteArray(frameCount * targetChannels * 2)
        for (frame in 0 until frameCount) {
            val base = frame * srcBytesPerFrame
            if (targetChannels == 1) {
                var sum = 0L
                for (ch in 0 until sourceChannels) {
                    sum += readPcm16Le(pcm, base + ch * 2).toLong()
                }
                val mono = (sum / sourceChannels.toLong())
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                writePcm16Le(out, frame * 2, mono)
            } else {
                val (left, right) = mixFrameToStereo(pcm, base, sourceChannels)
                val outIdx = frame * 4
                writePcm16Le(out, outIdx, left)
                writePcm16Le(out, outIdx + 2, right)
            }
        }
        return out
    }

    private fun mixFrameToStereo(pcm: ByteArray, base: Int, sourceChannels: Int): Pair<Int, Int> {
        if (sourceChannels == 6) {
            // ISO/Android standard 5.1 order: FL(0), FR(1), FC(2), LFE(3), BL/SL(4), BR/SR(5)
            val fl = readPcm16Le(pcm, base)
            val fr = readPcm16Le(pcm, base + 2)
            val fc = readPcm16Le(pcm, base + 4)
            val bl = readPcm16Le(pcm, base + 8)
            val br = readPcm16Le(pcm, base + 10)
            val left = ((fl * 1000L + fc * 707L + bl * 707L) / 2414L)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val right = ((fr * 1000L + fc * 707L + br * 707L) / 2414L)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            return left to right
        }
        var leftSum = 0L
        var rightSum = 0L
        var leftCount = 0L
        var rightCount = 0L
        val hasCenter = sourceChannels >= 3 && (sourceChannels % 2 == 1)
        for (ch in 0 until sourceChannels) {
            val sample = readPcm16Le(pcm, base + ch * 2).toLong()
            when {
                hasCenter && ch == 2 -> {
                    leftSum += sample
                    rightSum += sample
                    leftCount++
                    rightCount++
                }
                ch % 2 == 0 -> {
                    leftSum += sample
                    leftCount++
                }
                else -> {
                    rightSum += sample
                    rightCount++
                }
            }
        }
        val left = if (leftCount > 0L) (leftSum / leftCount).toInt() else 0
        val right = if (rightCount > 0L) (rightSum / rightCount).toInt() else 0
        return left.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()) to
            right.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
    }

    private fun readPcm16Le(buf: ByteArray, offset: Int): Int {
        return ((buf[offset + 1].toInt() shl 8) or (buf[offset].toInt() and 0xFF)).toShort().toInt()
    }

    private fun writePcm16Le(buf: ByteArray, offset: Int, sample: Int) {
        buf[offset] = (sample and 0xFF).toByte()
        buf[offset + 1] = ((sample ushr 8) and 0xFF).toByte()
    }

    private data class StcoPatch(
        val offsetInBytes: Int,
        val relOffsetInMdat: Long
    )

    private class RebuiltBox(
        val bytes: ByteArray,
        val stcoPatches: List<StcoPatch>
    )

    /**
     * Rewrites an Android `MediaMuxer` MP4 output atomically into a WhatsApp-compliant clean M4A:
     * - `ftyp`: `major_brand = "M4A "`, `minor_version = 0`, `compat = ["M4A ", "isom", "iso2"]`
     * - Strips `moov/meta`, `edts`/`elst`, and `free`/`skip` padding boxes
     * - Converts `co64` -> 32-bit `stco` with exact recomputed chunk offsets
     * - Emits an 8-byte standard `mdat` header
     * - Sets `esds` `ES_ID = 1` when `ES_ID == 0`
     * - Self-verifies every chunk offset, `stsz` total payload sum, brand, and absence of banned boxes
     */
    internal fun remuxToCleanM4a(file: File): Result<Unit> {
        val cleanTmp = File("${file.absolutePath}.clean.tmp")
        return try {
            val rawBytes = file.readBytes()
            val cleanBytes = remuxToCleanM4aBytes(rawBytes).getOrThrow()
            cleanTmp.writeBytes(cleanBytes)
            verifyCleanM4aBytes(cleanBytes).getOrThrow()
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Unable to delete pre-remux file before rename: ${file.absolutePath}")
            }
            if (!cleanTmp.renameTo(file)) {
                cleanTmp.copyTo(file, overwrite = true)
                cleanTmp.delete()
            }
            Log.d(TAG, "Clean M4A remux verified: ${rawBytes.size} B -> ${file.length()} B (ftyp='M4A ', stco, 8B mdat, no meta/free/edts)")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "remuxToCleanM4a failed for ${file.name}: ${e.message}", e)
            Result.failure(e)
        } finally {
            if (cleanTmp.exists()) {
                cleanTmp.delete()
            }
        }
    }

    internal fun remuxToCleanM4aBytes(src: ByteArray): Result<ByteArray> = runCatching {
        require(src.size >= 16) { "Input MP4 too small (${src.size} B)." }

        var moovStart = -1
        var moovEnd = -1
        var mdatPayloadStart = -1
        var mdatPayloadEnd = -1
        var mdatCount = 0

        var pos = 0
        while (pos + 8 <= src.size) {
            val (boxSizeLong, headerSize) = readByteBoxBounds(src, pos, src.size)
                ?: error("Corrupt top-level MP4 box at offset $pos.")
            val boxEnd = (pos.toLong() + boxSizeLong).toInt()
            val type = String(src, pos + 4, 4, Charsets.ISO_8859_1)
            when (type) {
                "moov" -> {
                    require(moovStart < 0) { "Multiple moov boxes found." }
                    moovStart = pos
                    moovEnd = boxEnd
                }
                "mdat" -> {
                    mdatCount++
                    mdatPayloadStart = pos + headerSize
                    mdatPayloadEnd = boxEnd
                }
            }
            pos = boxEnd
        }

        require(moovStart >= 0 && moovEnd > moovStart + 8) { "Missing moov box." }
        require(mdatCount == 1 && mdatPayloadStart >= 0 && mdatPayloadEnd >= mdatPayloadStart) {
            "Expected single valid mdat box, found $mdatCount."
        }
        val mdatPayloadLen = mdatPayloadEnd - mdatPayloadStart
        require(mdatPayloadLen > 0) { "Empty mdat payload." }

        val ftypBytes = buildCleanFtypBox()
        val rebuiltMoov = rebuildBox(
            src = src,
            boxStart = moovStart,
            boxEnd = moovEnd,
            mdatPayloadStart = mdatPayloadStart.toLong(),
            mdatPayloadLen = mdatPayloadLen.toLong(),
            depth = 0
        ) ?: error("Failed to rebuild moov box.")

        val moovBytes = rebuiltMoov.bytes.copyOf()
        val newMdatHeaderStart = ftypBytes.size.toLong() + moovBytes.size.toLong()
        val newMdatPayloadStart = newMdatHeaderStart + 8L
        require(newMdatPayloadStart + mdatPayloadLen.toLong() <= 0xFFFF_FFFFL) {
            "Remuxed M4A exceeds 32-bit stco/mdat size limit."
        }

        // Patch every stco entry with exact recomputed chunk offset inside [ftyp][moov][mdat].
        for (patch in rebuiltMoov.stcoPatches) {
            val newOffset = newMdatPayloadStart + patch.relOffsetInMdat
            require(newOffset in newMdatPayloadStart until (newMdatPayloadStart + mdatPayloadLen.toLong())) {
                "Patched stco offset $newOffset outside mdat payload."
            }
            writeUInt32Be(moovBytes, patch.offsetInBytes, newOffset)
        }

        val out = ByteArrayOutputStream(ftypBytes.size + moovBytes.size + 8 + mdatPayloadLen)
        out.write(ftypBytes)
        out.write(moovBytes)
        val mdatHeader = ByteArray(8)
        writeUInt32Be(mdatHeader, 0, (8L + mdatPayloadLen.toLong()))
        mdatHeader[4] = 'm'.code.toByte()
        mdatHeader[5] = 'd'.code.toByte()
        mdatHeader[6] = 'a'.code.toByte()
        mdatHeader[7] = 't'.code.toByte()
        out.write(mdatHeader)
        out.write(src, mdatPayloadStart, mdatPayloadLen)

        val result = out.toByteArray()
        verifyCleanM4aBytes(result).getOrThrow()
        result
    }

    internal fun verifyCleanM4aBytes(bytes: ByteArray): Result<Unit> = runCatching {
        require(bytes.size >= 36) { "Remuxed M4A too small (${bytes.size} B)." }

        // 1. Verify ftyp major_brand == "M4A " and compat includes "M4A ", "isom", "iso2".
        val (ftypSize, ftypHdr) = readByteBoxBounds(bytes, 0, bytes.size)
            ?: error("Missing or corrupt ftyp box.")
        require(String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp") { "First box is not ftyp." }
        require(ftypSize >= 24L && ftypHdr == 8) { "Invalid ftyp box size $ftypSize." }
        val majorBrand = String(bytes, 8, 4, Charsets.ISO_8859_1)
        require(majorBrand == "M4A ") { "ftyp major_brand is '$majorBrand', expected 'M4A '." }
        val compatBrands = mutableSetOf<String>()
        var bp = 16
        val ftypEnd = ftypSize.toInt()
        while (bp + 4 <= ftypEnd) {
            compatBrands.add(String(bytes, bp, 4, Charsets.ISO_8859_1))
            bp += 4
        }
        require("M4A " in compatBrands && "isom" in compatBrands && "iso2" in compatBrands) {
            "ftyp compatible_brands missing expected entries: $compatBrands"
        }

        // 2. Scan top-level boxes: only ftyp, moov, mdat allowed; mdat must have 8B header.
        var moovRange: Pair<Int, Int>? = null
        var mdatPayloadStart = -1L
        var mdatPayloadLen = -1L
        var pos = 0
        while (pos + 8 <= bytes.size) {
            val (sz, hdr) = readByteBoxBounds(bytes, pos, bytes.size)
                ?: error("Corrupt box at offset $pos during self-verification.")
            val end = (pos.toLong() + sz).toInt()
            val type = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            when (type) {
                "ftyp" -> require(pos == 0) { "Unexpected duplicate ftyp at $pos." }
                "moov" -> {
                    require(moovRange == null) { "Duplicate moov box." }
                    moovRange = (pos + hdr) to end
                }
                "mdat" -> {
                    require(hdr == 8) { "Expected 8-byte mdat header, got $hdr." }
                    require(mdatPayloadStart < 0L) { "Duplicate mdat box." }
                    mdatPayloadStart = (pos + hdr).toLong()
                    mdatPayloadLen = sz - hdr.toLong()
                }
                else -> error("Unexpected top-level box '$type' in clean M4A.")
            }
            pos = end
        }
        require(pos == bytes.size) { "Trailing bytes after last MP4 box." }
        val (moovBodyStart, moovBodyEnd) = moovRange ?: error("Missing moov box after remux.")
        require(mdatPayloadStart > 0L && mdatPayloadLen > 0L) { "Missing mdat payload after remux." }

        // 3. Verify no banned boxes inside moov, exact stsz sum, valid stco offsets, ES_ID != 0.
        var foundStco = false
        var stszTotal: Long? = null
        val stcoOffsets = mutableListOf<Long>()

        fun walkVerify(start: Int, end: Int, depth: Int) {
            require(depth <= MAX_BOX_DEPTH) { "MP4 nesting exceeded max depth." }
            var p = start
            while (p + 8 <= end) {
                val (sz, hdr) = readByteBoxBounds(bytes, p, end)
                    ?: error("Corrupt child box at $p.")
                val bEnd = (p.toLong() + sz).toInt()
                val type = String(bytes, p + 4, 4, Charsets.ISO_8859_1)
                require(type !in DROPPED_BOXES) { "Forbidden box '$type' remained in clean M4A." }
                require(type != "co64") { "co64 box remained in clean M4A." }
                when (type) {
                    "stco" -> {
                        foundStco = true
                        require(bEnd - (p + hdr) >= 8) { "Truncated stco box." }
                        val count = readUInt32Be(bytes, p + hdr + 4).toInt()
                        require(count > 0 && p + hdr + 8 + count * 4 <= bEnd) { "Invalid stco entry count $count." }
                        for (i in 0 until count) {
                            stcoOffsets.add(readUInt32Be(bytes, p + hdr + 8 + i * 4))
                        }
                    }
                    "stsz" -> {
                        require(bEnd - (p + hdr) >= 12) { "Truncated stsz box." }
                        val defaultSize = readUInt32Be(bytes, p + hdr + 4)
                        val count = readUInt32Be(bytes, p + hdr + 8).toInt()
                        stszTotal = if (defaultSize > 0L) {
                            defaultSize * count.toLong()
                        } else {
                            require(p + hdr + 12 + count * 4 <= bEnd) { "Truncated stsz table." }
                            var sum = 0L
                            for (i in 0 until count) {
                                sum += readUInt32Be(bytes, p + hdr + 12 + i * 4)
                            }
                            sum
                        }
                    }
                    "esds" -> {
                        val esId = readEsdsEsId(bytes, p + hdr, bEnd)
                        if (esId != null) {
                            require(esId != 0) { "esds ES_ID remained 0 after remux." }
                        }
                    }
                    "stsd" -> walkVerify(p + hdr + 8, bEnd, depth + 1)
                    "mp4a" -> {
                        val preamble = audioSampleEntryPreambleSize(bytes, p + hdr, bEnd)
                        walkVerify(p + hdr + preamble, bEnd, depth + 1)
                    }
                    in CONTAINER_BOXES -> walkVerify(p + hdr, bEnd, depth + 1)
                }
                p = bEnd
            }
            require(p == end) { "Container box length mismatch." }
        }

        walkVerify(moovBodyStart, moovBodyEnd, 0)
        require(foundStco && stcoOffsets.isNotEmpty()) { "Missing stco chunk offsets after remux." }
        require(stcoOffsets.first() == mdatPayloadStart) {
            "First stco offset (${stcoOffsets.first()}) != mdat payload start ($mdatPayloadStart)."
        }
        val mdatPayloadEnd = mdatPayloadStart + mdatPayloadLen
        for (off in stcoOffsets) {
            require(off in mdatPayloadStart until mdatPayloadEnd) {
                "stco offset $off outside mdat [$mdatPayloadStart, $mdatPayloadEnd)."
            }
        }
        if (stszTotal != null) {
            require(stszTotal == mdatPayloadLen) {
                "stsz sample byte sum ($stszTotal) != mdat payload length ($mdatPayloadLen)."
            }
        }
    }

    private fun buildCleanFtypBox(): ByteArray {
        val out = ByteArray(28)
        writeUInt32Be(out, 0, 28L)
        out[4] = 'f'.code.toByte()
        out[5] = 't'.code.toByte()
        out[6] = 'y'.code.toByte()
        out[7] = 'p'.code.toByte()
        BRAND_M4A.copyInto(out, destinationOffset = 8)
        writeUInt32Be(out, 12, 0L) // minor_version = 0
        BRAND_M4A.copyInto(out, destinationOffset = 16)
        BRAND_ISOM.copyInto(out, destinationOffset = 20)
        BRAND_ISO2.copyInto(out, destinationOffset = 24)
        return out
    }

    private fun rebuildBox(
        src: ByteArray,
        boxStart: Int,
        boxEnd: Int,
        mdatPayloadStart: Long,
        mdatPayloadLen: Long,
        depth: Int
    ): RebuiltBox? {
        require(depth <= MAX_BOX_DEPTH) { "MP4 container nesting exceeded max depth." }
        val (sizeLong, headerSize) = readByteBoxBounds(src, boxStart, boxEnd) ?: return null
        val actualEnd = (boxStart.toLong() + sizeLong).toInt()
        val type = String(src, boxStart + 4, 4, Charsets.ISO_8859_1)
        val contentStart = boxStart + headerSize

        if (type in DROPPED_BOXES) {
            return null
        }

        if (type == "co64" || type == "stco") {
            return rebuildAsStco(src, contentStart, actualEnd, is64Bit = (type == "co64"), mdatPayloadStart, mdatPayloadLen)
        }

        if (type == "esds") {
            val payload = src.copyOfRange(contentStart, actualEnd)
            patchEsdsEsIdToOne(payload)
            return wrapBox(type, ByteArray(0), payload, emptyList())
        }

        val preambleSize = when {
            type == "stsd" -> 8
            type == "mp4a" -> audioSampleEntryPreambleSize(src, contentStart, actualEnd)
            type in CONTAINER_BOXES -> 0
            else -> -1
        }

        if (preambleSize < 0) {
            // Leaf box copied verbatim.
            val payload = src.copyOfRange(contentStart, actualEnd)
            return wrapBox(type, ByteArray(0), payload, emptyList())
        }

        val childStart = contentStart + preambleSize
        require(childStart <= actualEnd) { "Truncated container preamble in '$type'." }
        val preamble = if (preambleSize > 0) src.copyOfRange(contentStart, childStart) else ByteArray(0)
        val childrenOut = ByteArrayOutputStream()
        val childPatches = mutableListOf<StcoPatch>()

        var p = childStart
        while (p + 8 <= actualEnd) {
            val (cSize, _) = readByteBoxBounds(src, p, actualEnd)
                ?: error("Corrupt child box inside '$type' at $p.")
            val cEnd = (p.toLong() + cSize).toInt()
            val rebuiltChild = rebuildBox(src, p, cEnd, mdatPayloadStart, mdatPayloadLen, depth + 1)
            if (rebuiltChild != null) {
                val baseOffset = childrenOut.size()
                childrenOut.write(rebuiltChild.bytes)
                for (patch in rebuiltChild.stcoPatches) {
                    childPatches.add(StcoPatch(baseOffset + patch.offsetInBytes, patch.relOffsetInMdat))
                }
            }
            p = cEnd
        }
        return wrapBox(type, preamble, childrenOut.toByteArray(), childPatches)
    }

    private fun rebuildAsStco(
        src: ByteArray,
        contentStart: Int,
        boxEnd: Int,
        is64Bit: Boolean,
        mdatPayloadStart: Long,
        mdatPayloadLen: Long
    ): RebuiltBox {
        require(boxEnd - contentStart >= 8) { "Truncated chunk offset box." }
        val entryCountLong = readUInt32Be(src, contentStart + 4)
        require(entryCountLong in 1L..100_000L) { "Invalid chunk offset entry count: $entryCountLong." }
        val entryCount = entryCountLong.toInt()
        val entryWidth = if (is64Bit) 8 else 4
        require(contentStart + 8 + entryCount * entryWidth <= boxEnd) {
            "Chunk offset table exceeds box bounds."
        }

        val payload = ByteArray(8 + entryCount * 4)
        // version = 0, flags = 0
        writeUInt32Be(payload, 4, entryCountLong)
        val patches = mutableListOf<StcoPatch>()
        val mdatEnd = mdatPayloadStart + mdatPayloadLen

        for (i in 0 until entryCount) {
            val rawOffset = if (is64Bit) {
                readUInt64Be(src, contentStart + 8 + i * 8)
            } else {
                readUInt32Be(src, contentStart + 8 + i * 4)
            }
            require(rawOffset in mdatPayloadStart until mdatEnd) {
                "Source chunk offset $rawOffset outside mdat payload [$mdatPayloadStart, $mdatEnd)."
            }
            val rel = rawOffset - mdatPayloadStart
            // Byte offset inside the full wrapped box = 8 (header) + 8 (ver/flags + count) + i*4.
            patches.add(StcoPatch(offsetInBytes = 8 + 8 + i * 4, relOffsetInMdat = rel))
        }

        // wrapBox prepends 8-byte header; pass patches shifted by -8 so wrapBox lands them at 8+8+i*4.
        return wrapBox(
            type = "stco",
            preamble = ByteArray(0),
            childrenPayload = payload,
            rawPatches = patches.map { StcoPatch(it.offsetInBytes - 8, it.relOffsetInMdat) }
        )
    }

    private fun wrapBox(
        type: String,
        preamble: ByteArray,
        childrenPayload: ByteArray,
        rawPatches: List<StcoPatch>
    ): RebuiltBox {
        val totalSize = 8 + preamble.size + childrenPayload.size
        val out = ByteArray(totalSize)
        writeUInt32Be(out, 0, totalSize.toLong())
        out[4] = type[0].code.toByte()
        out[5] = type[1].code.toByte()
        out[6] = type[2].code.toByte()
        out[7] = type[3].code.toByte()
        if (preamble.isNotEmpty()) {
            preamble.copyInto(out, destinationOffset = 8)
        }
        if (childrenPayload.isNotEmpty()) {
            childrenPayload.copyInto(out, destinationOffset = 8 + preamble.size)
        }
        val shift = 8 + preamble.size
        val shifted = rawPatches.map { StcoPatch(shift + it.offsetInBytes, it.relOffsetInMdat) }
        return RebuiltBox(out, shifted)
    }

    private fun audioSampleEntryPreambleSize(bytes: ByteArray, contentStart: Int, boxEnd: Int): Int {
        // AudioSampleEntry v0 = 28 B, v1 = 44 B, v2 = 64 B.
        if (contentStart + 10 > boxEnd) return 28.coerceAtMost((boxEnd - contentStart).coerceAtLeast(0))
        val version = ((bytes[contentStart + 8].toInt() and 0xFF) shl 8) or
            (bytes[contentStart + 9].toInt() and 0xFF)
        val size = when (version) {
            1 -> 44
            2 -> 64
            else -> 28
        }
        return size.coerceAtMost((boxEnd - contentStart).coerceAtLeast(0))
    }

    private fun patchEsdsEsIdToOne(esdsPayload: ByteArray) {
        // FullBox: 4 bytes version/flags, then ES_Descriptor (tag 0x03).
        var p = 4
        if (p >= esdsPayload.size || (esdsPayload[p].toInt() and 0xFF) != 0x03) return
        p++
        var lenBytes = 0
        while (lenBytes < 4 && p < esdsPayload.size) {
            val b = esdsPayload[p].toInt() and 0xFF
            p++
            lenBytes++
            if ((b and 0x80) == 0) break
        }
        if (p + 2 <= esdsPayload.size) {
            val esId = ((esdsPayload[p].toInt() and 0xFF) shl 8) or (esdsPayload[p + 1].toInt() and 0xFF)
            if (esId == 0) {
                esdsPayload[p] = 0
                esdsPayload[p + 1] = 1
            }
        }
    }

    private fun readEsdsEsId(bytes: ByteArray, contentStart: Int, boxEnd: Int): Int? {
        var p = contentStart + 4
        if (p >= boxEnd || (bytes[p].toInt() and 0xFF) != 0x03) return null
        p++
        var lenBytes = 0
        while (lenBytes < 4 && p < boxEnd) {
            val b = bytes[p].toInt() and 0xFF
            p++
            lenBytes++
            if ((b and 0x80) == 0) break
        }
        if (p + 2 > boxEnd) return null
        return ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
    }

    private fun readByteBoxBounds(bytes: ByteArray, pos: Int, end: Int): Pair<Long, Int>? {
        if (pos + 8 > end) return null
        val size32 = readUInt32Be(bytes, pos)
        val headerSize: Int
        val boxSize: Long
        when (size32) {
            0L -> {
                headerSize = 8
                boxSize = (end - pos).toLong()
            }
            1L -> {
                if (pos + 16 > end) return null
                headerSize = 16
                boxSize = readUInt64Be(bytes, pos + 8)
            }
            else -> {
                headerSize = 8
                boxSize = size32
            }
        }
        if (boxSize < headerSize.toLong() || pos.toLong() + boxSize > end.toLong()) return null
        return boxSize to headerSize
    }

    private fun writeUInt32Be(buf: ByteArray, offset: Int, value: Long) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun scanEditListBoxes(raf: RandomAccessFile, start: Long, end: Long, depth: Int): Boolean {
        if (depth > MAX_BOX_DEPTH || start >= end) return false
        var pos = start
        val header = ByteArray(8)
        while (pos + 8L <= end) {
            raf.seek(pos)
            if (raf.read(header) != 8) return false
            val size32 = readUInt32Be(header, 0)
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            val (boxSize, headerSize) = resolveBoxBounds(raf, pos, end, size32) ?: return false
            if (type == "edts" || type == "elst") return true
            if (type in CONTAINER_BOXES) {
                if (scanEditListBoxes(raf, pos + headerSize, pos + boxSize, depth + 1)) {
                    return true
                }
            }
            pos += boxSize
        }
        return false
    }

    private fun resolveBoxBounds(
        raf: RandomAccessFile,
        pos: Long,
        end: Long,
        size32: Long
    ): Pair<Long, Long>? {
        return when (size32) {
            0L -> (end - pos) to 8L
            1L -> {
                if (pos + 16L > end) return null
                raf.seek(pos + 8L)
                val ext = ByteArray(8)
                if (raf.read(ext) != 8) return null
                val size64 = readUInt64Be(ext, 0)
                if (size64 < 16L || pos + size64 > end) null else size64 to 16L
            }
            else -> if (size32 < 8L || pos + size32 > end) null else size32 to 8L
        }
    }

    private fun scanEditListBytes(bytes: ByteArray, start: Int, end: Int, depth: Int): Boolean {
        if (depth > 8 || start >= end) return false
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readUInt32Be(bytes, pos)
            val type = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            val headerSize: Int
            val boxSize: Long
            when (size32) {
                0L -> {
                    headerSize = 8
                    boxSize = (end - pos).toLong()
                }
                1L -> {
                    if (pos + 16 > end) return false
                    headerSize = 16
                    boxSize = readUInt64Be(bytes, pos + 8)
                }
                else -> {
                    headerSize = 8
                    boxSize = size32
                }
            }
            if (boxSize < headerSize.toLong() || pos.toLong() + boxSize > end.toLong()) return false
            if (type == "edts" || type == "elst") return true
            if (type in CONTAINER_BOXES) {
                if (scanEditListBytes(bytes, pos + headerSize, (pos.toLong() + boxSize).toInt(), depth + 1)) {
                    return true
                }
            }
            pos = (pos.toLong() + boxSize).toInt()
        }
        return false
    }

    private fun readUInt32Be(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
    }

    private fun readUInt64Be(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 56) or
            ((buf[offset + 1].toLong() and 0xFF) shl 48) or
            ((buf[offset + 2].toLong() and 0xFF) shl 40) or
            ((buf[offset + 3].toLong() and 0xFF) shl 32) or
            ((buf[offset + 4].toLong() and 0xFF) shl 24) or
            ((buf[offset + 5].toLong() and 0xFF) shl 16) or
            ((buf[offset + 6].toLong() and 0xFF) shl 8) or
            (buf[offset + 7].toLong() and 0xFF)
    }

    private fun mapExtractorFlagsToCodecFlags(sampleFlags: Int): Int {
        var flags = 0
        if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            flags = flags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
        ) {
            flags = flags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return flags
    }

    private fun measureAudioDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        var pfd: ParcelFileDescriptor? = null
        return try {
            try {
                retriever.setDataSource(context, uri)
            } catch (e: Exception) {
                pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: throw e
                val statSize = pfd.statSize
                if (statSize > 0L) {
                    retriever.setDataSource(pfd.fileDescriptor, 0L, statSize)
                } else {
                    retriever.setDataSource(pfd.fileDescriptor)
                }
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "Failed to measure audio duration for $uri: ${e.message}")
            0L
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                Log.w(TAG, "MediaMetadataRetriever release warning: ${e.message}")
            }
            safeClose(pfd)
        }
    }

    private fun measureAudioDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "Failed to measure audio duration for ${file.name}: ${e.message}")
            0L
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                Log.w(TAG, "MediaMetadataRetriever release warning: ${e.message}")
            }
        }
    }

    private fun safeRelease(extractor: MediaExtractor) {
        try {
            extractor.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaExtractor release warning: ${e.message}")
        }
    }

    private fun safeRelease(codec: MediaCodec?) {
        if (codec == null) return
        try {
            codec.stop()
        } catch (_: Exception) {
            // Safe when codec wasn't started or already stopped.
        }
        try {
            codec.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaCodec release warning: ${e.message}")
        }
    }

    private fun safeRelease(muxer: MediaMuxer?, started: Boolean) {
        if (muxer == null) return
        if (started) {
            try {
                muxer.stop()
            } catch (e: Exception) {
                Log.w(TAG, "MediaMuxer stop warning: ${e.message}")
            }
        }
        try {
            muxer.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaMuxer release warning: ${e.message}")
        }
    }
}

/**
 * Shared single-instance Sound Sticker audio preview player backed by `media3-exoplayer:1.5.0`.
 * Manages `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_MUSIC)` with automatic audio focus handling,
 * optional clipping & looping, and explicit error reporting via [lastError].
 */
class StickerAudioPlayer(context: Context) {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null
    private var activeStateCallback: ((Boolean) -> Unit)? = null
    private var activeClipStartMs: Long = 0L
    private var activeClipEndMs: Long? = null

    private val _currentlyPlayingId = MutableStateFlow<String?>(null)
    val currentlyPlayingId: StateFlow<String?> = _currentlyPlayingId.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            activeStateCallback?.invoke(isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                val cb = activeStateCallback
                activeStateCallback = null
                _isPlaying.value = false
                _currentlyPlayingId.value = null
                cb?.invoke(false)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val msg = "Failed to play sticker audio: ${error.localizedMessage ?: error.errorCodeName}"
            Log.e(TAG, msg, error)
            val cb = activeStateCallback
            activeStateCallback = null
            _lastError.value = msg
            _isPlaying.value = false
            _currentlyPlayingId.value = null
            cb?.invoke(false)
        }
    }

    fun togglePlay(
        stickerId: String,
        audioPath: String,
        startMs: Long = 0L,
        endMs: Long? = null,
        loop: Boolean = false
    ) {
        if (_currentlyPlayingId.value == stickerId && (_isPlaying.value || player?.playWhenReady == true)) {
            stop()
            return
        }

        val file = File(audioPath)
        if (audioPath.isBlank() || !file.exists() || !file.isFile || file.length() <= 0L) {
            val msg = "Sticker audio file is missing or empty."
            Log.e(TAG, "$msg Path='$audioPath', stickerId='$stickerId'")
            clearActiveCallback(notifyStopped = true)
            _lastError.value = msg
            _isPlaying.value = false
            _currentlyPlayingId.value = null
            return
        }

        try {
            clearActiveCallback(notifyStopped = true)
            val exo = ensurePlayer()
            val mediaItemBuilder = MediaItem.Builder().setUri(Uri.fromFile(file))
            if (endMs != null) {
                val safeStart = startMs.coerceAtLeast(0L)
                val safeEnd = endMs.coerceAtLeast(safeStart + 1L)
                activeClipStartMs = safeStart
                activeClipEndMs = safeEnd
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(safeStart)
                        .setEndPositionMs(safeEnd)
                        .build()
                )
            } else {
                activeClipStartMs = 0L
                activeClipEndMs = null
            }

            _lastError.value = null
            _currentlyPlayingId.value = stickerId
            exo.stop()
            exo.clearMediaItems()
            exo.setMediaItem(mediaItemBuilder.build())
            exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            exo.volume = 1f
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) {
            val msg = "Failed to start sticker audio: ${e.localizedMessage ?: e.javaClass.simpleName}"
            Log.e(TAG, "$msg (stickerId='$stickerId')", e)
            _lastError.value = msg
            _isPlaying.value = false
            _currentlyPlayingId.value = null
        }
    }

    /**
     * Toggles looping preview playback of a pre-save `content://` (or file) [uri] clipped to
     * `[startMs, endMs]`. Releases the underlying player cleanly when toggled off or stopped.
     */
    fun togglePlayUri(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        onStateChanged: (Boolean) -> Unit = {}
    ) {
        val uriKey = uri.toString()
        if (_currentlyPlayingId.value == uriKey && (_isPlaying.value || player?.playWhenReady == true)) {
            val prev = activeStateCallback
            stop()
            if (prev !== onStateChanged) {
                onStateChanged(false)
            }
            return
        }

        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 1L)
        try {
            clearActiveCallback(notifyStopped = true)
            activeStateCallback = onStateChanged
            activeClipStartMs = safeStart
            activeClipEndMs = safeEnd
            val exo = ensurePlayer(context.applicationContext)
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(safeStart)
                        .setEndPositionMs(safeEnd)
                        .build()
                )
                .build()

            _lastError.value = null
            _currentlyPlayingId.value = uriKey
            exo.stop()
            exo.clearMediaItems()
            exo.setMediaItem(mediaItem)
            exo.repeatMode = Player.REPEAT_MODE_ONE
            exo.volume = 1f
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) {
            val msg = "Failed to preview audio URI: ${e.localizedMessage ?: e.javaClass.simpleName}"
            Log.e(TAG, "$msg (uri='$uri')", e)
            val cb = activeStateCallback
            activeStateCallback = null
            activeClipStartMs = 0L
            activeClipEndMs = null
            _lastError.value = msg
            _isPlaying.value = false
            _currentlyPlayingId.value = null
            cb?.invoke(false)
        }
    }

    /**
     * Seeks playback to [ms] in the source audio timeline (accounting for active trim clipping).
     */
    fun seekTo(ms: Long) {
        val exo = player ?: return
        try {
            val clipEnd = activeClipEndMs
            if (clipEnd != null) {
                val clamped = ms.coerceIn(activeClipStartMs, clipEnd)
                exo.seekTo((clamped - activeClipStartMs).coerceAtLeast(0L))
            } else {
                exo.seekTo(ms.coerceAtLeast(0L))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error seeking audio player to ${ms}ms: ${e.message}")
        }
    }

    /**
     * Returns the current playback position in the source audio timeline (milliseconds).
     */
    fun currentPositionMs(): Long {
        val exo = player ?: return 0L
        return try {
            val rawPos = exo.currentPosition.coerceAtLeast(0L)
            val clipEnd = activeClipEndMs
            if (clipEnd != null) {
                (activeClipStartMs + rawPos).coerceIn(activeClipStartMs, clipEnd)
            } else {
                rawPos
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error reading audio player position: ${e.message}")
            0L
        }
    }

    fun stop() {
        val cb = activeStateCallback
        activeStateCallback = null
        activeClipStartMs = 0L
        activeClipEndMs = null
        try {
            player?.let { exo ->
                exo.playWhenReady = false
                exo.stop()
                exo.clearMediaItems()
                exo.removeListener(playerListener)
                exo.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping audio player: ${e.message}")
        } finally {
            player = null
            _isPlaying.value = false
            _currentlyPlayingId.value = null
            cb?.invoke(false)
        }
    }

    fun release() {
        stop()
    }

    private fun clearActiveCallback(notifyStopped: Boolean) {
        val cb = activeStateCallback
        activeStateCallback = null
        if (notifyStopped) {
            cb?.invoke(false)
        }
    }

    private fun ensurePlayer(ctx: Context = appContext): ExoPlayer {
        player?.let { return it }
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(ctx)
            .build()
            .apply {
                setAudioAttributes(audioAttributes, true)
                addListener(playerListener)
            }
            .also { player = it }
    }

    private companion object {
        const val TAG = "StickerAudioPlayer"
    }
}
