package com.example.stickerme.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import com.example.stickerme.ui.editor.shared.CropViewportMath
import com.example.stickerme.utils.DurationValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoMetadata(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val hasAudioTrack: Boolean
) {
    val orientedWidth: Int
        get() = CropViewportMath.getOrientedVideoSize(width, height, rotationDegrees).first

    val orientedHeight: Int
        get() = CropViewportMath.getOrientedVideoSize(width, height, rotationDegrees).second
}

data class ExtractedFrames(
    val frameDir: File,
    val durationsMs: IntArray,
    val frameCount: Int,
    val totalDurationMs: Long,
    val fps: Int,
    val firstFrameFile: File?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExtractedFrames) return false
        return frameDir == other.frameDir &&
            durationsMs.contentEquals(other.durationsMs) &&
            frameCount == other.frameCount &&
            totalDurationMs == other.totalDurationMs &&
            fps == other.fps &&
            firstFrameFile == other.firstFrameFile
    }

    override fun hashCode(): Int {
        var result = frameDir.hashCode()
        result = 31 * result + durationsMs.contentHashCode()
        result = 31 * result + frameCount
        result = 31 * result + totalDurationMs.hashCode()
        result = 31 * result + fps
        result = 31 * result + (firstFrameFile?.hashCode() ?: 0)
        return result
    }
}

object VideoThumbnailExtractor {
    private const val TAG = "VideoThumbnailExtractor"
    private const val PERF_TAG = "StickerMePerf"
    private const val MIN_FRAME_DURATION_MS = 8
    internal const val MAX_EXPORT_DURATION_MS = DurationValidator.MAX_TRIM_DURATION_MS
    private const val MAX_TOTAL_DURATION_MS = MAX_EXPORT_DURATION_MS.toInt()
    private const val EXPORT_JPEG_QUALITY = 88
    private const val IO_BUFFER_BYTES = 64 * 1024
    private const val CODEC_DEQUEUE_TIMEOUT_US = 10_000L
    private const val MAX_EMPTY_POLLS = 200
    private const val END_SAMPLE_CUSHION_US = 500_000L
    private const val FILMSTRIP_CACHE_MAX_KB = 16 * 1024
    private const val WINDOW_CACHE_BUCKET_MS = 100L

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

    private fun configureRetriever(
        retriever: MediaMetadataRetriever,
        source: MediaInputSource
    ) {
        when (source) {
            is MediaInputSource.FileSource -> retriever.setDataSource(source.file.absolutePath)
            is MediaInputSource.UriSource -> retriever.setDataSource(source.context, source.uri)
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

    // Master bitmaps stored here are never handed out directly so callers that recycle returned
    // thumbnails cannot corrupt cached entries.
    private val filmstripCache = object : LruCache<String, List<Bitmap>>(FILMSTRIP_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: List<Bitmap>): Int {
            var bytes = 0L
            for (bmp in value) {
                if (!bmp.isRecycled) {
                    bytes += bmp.allocationByteCount.toLong()
                }
            }
            return (bytes / 1024L).toInt().coerceAtLeast(1)
        }
    }

    /**
     * Evicts all cached filmstrip thumbnails (e.g., on Reset All Data or memory pressure).
     */
    fun clearCache() {
        filmstripCache.evictAll()
    }

    /**
     * Reads video duration, dimensions, rotation, and accurate audio-track presence on [Dispatchers.IO].
     */
    suspend fun extractVideoMetadata(
        context: Context,
        uri: Uri
    ): Result<VideoMetadata> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
                ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
                ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull()
                ?: 0
            val retrieverHasAudio =
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    ?.equals("yes", ignoreCase = true) == true

            val hasAudioTrack = probeAudioTrackPresence(context, uri, fallback = retrieverHasAudio)

            if (durationMs <= 0L) {
                val err = IllegalArgumentException("Durasi video tidak valid atau gagal dibaca.")
                Log.e(TAG, "Invalid metadata duration for $uri: $durationMs", err)
                return@withContext Result.failure(err)
            }
            if (width <= 0 || height <= 0) {
                val err = IllegalArgumentException("Dimensi video tidak valid (${width}x${height}).")
                Log.e(TAG, "Invalid video dimensions for $uri: ${width}x${height}", err)
                return@withContext Result.failure(err)
            }

            Result.success(
                VideoMetadata(
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    rotationDegrees = normalizeRotation(rotation),
                    hasAudioTrack = hasAudioTrack
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract video metadata for $uri: ${e.message}", e)
            Result.failure(e)
        } finally {
            safeRelease(retriever)
        }
    }

    /**
     * Extracts [count] downsampled filmstrip thumbnail bitmaps asynchronously on [Dispatchers.IO].
     * Uses a bounded in-memory [LruCache] (returning caller-owned copies so caller recycling stays
     * safe) and [MediaMetadataRetriever.getScaledFrameAtTime] with [OPTION_CLOSEST_SYNC] on API 27+.
     *
     * When provided, [onFrameReady] is invoked on [Dispatchers.IO] as each frame arrives.
     */
    suspend fun extractThumbnails(
        context: Context,
        uri: Uri,
        durationMs: Long,
        count: Int = 8,
        targetHeightPx: Int = 120,
        onFrameReady: ((index: Int, bitmap: Bitmap) -> Unit)? = null
    ): Result<List<Bitmap>> = withContext(Dispatchers.IO) {
        if (count <= 0) return@withContext Result.success(emptyList())
        if (durationMs <= 0L) {
            val err = IllegalArgumentException("Video duration must be > 0 ms, got $durationMs")
            Log.e(TAG, err.message.orEmpty(), err)
            return@withContext Result.failure(err)
        }

        val startNs = System.nanoTime()
        val safeHeight = targetHeightPx.coerceIn(48, 240)
        val cacheKey = "$uri|dur=$durationMs|cnt=$count|h=$safeHeight"

        val cached = filmstripCache.get(cacheKey)
        if (cached != null && cached.isNotEmpty() && cached.none { it.isRecycled }) {
            val copies = mutableListOf<Bitmap>()
            var copyFailed = false
            for (i in cached.indices) {
                val copy = safeCopyBitmap(cached[i])
                if (copy == null) {
                    copyFailed = true
                    break
                }
                copies.add(copy)
                onFrameReady?.invoke(i, copy)
            }
            if (!copyFailed && copies.isNotEmpty()) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                Log.i(PERF_TAG, "filmstripMs=$elapsedMs cacheHit=true frames=${copies.size}")
                return@withContext Result.success(copies)
            }
            copies.forEach { if (!it.isRecycled) it.recycle() }
            filmstripCache.remove(cacheKey)
        }

        val retriever = MediaMetadataRetriever()
        val results = mutableListOf<Bitmap>()
        val cacheEntries = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val (orientedW, orientedH) = CropViewportMath.getOrientedVideoSize(rawW, rawH, rot)
            val (thumbW, thumbH) = computeThumbnailSize(orientedW, orientedH, safeHeight)

            val maxTimeMs = (durationMs - 1L).coerceAtLeast(0L)
            val divisor = (count - 1).coerceAtLeast(1).toDouble()

            for (i in 0 until count) {
                val timeMs = if (count == 1) {
                    0L
                } else {
                    ((i.toDouble() * maxTimeMs.toDouble()) / divisor).roundToInt().toLong()
                        .coerceIn(0L, maxTimeMs)
                }
                val timeUs = timeMs * 1_000L
                val raw = extractScaledSyncFrame(retriever, timeUs, thumbW, thumbH)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (raw != null) {
                    val scaled = scaleBitmapToMaxHeight(raw, safeHeight)
                    if (scaled !== raw) {
                        raw.recycle()
                    }
                    val frameIndex = results.size
                    val cachedCopy = safeCopyBitmap(scaled)
                    if (cachedCopy != null) {
                        cacheEntries.add(cachedCopy)
                    }
                    results.add(scaled)
                    onFrameReady?.invoke(frameIndex, scaled)
                }
            }

            if (results.isEmpty()) {
                val err = IllegalStateException("Tidak ada thumbnail yang bisa diekstrak dari video.")
                Log.e(TAG, err.message.orEmpty(), err)
                return@withContext Result.failure(err)
            }

            if (cacheEntries.size == results.size) {
                filmstripCache.put(cacheKey, cacheEntries)
            }

            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.i(PERF_TAG, "filmstripMs=$elapsedMs cacheHit=false frames=${results.size}")
            Result.success(results)
        } catch (e: Exception) {
            results.forEach { if (!it.isRecycled) it.recycle() }
            results.clear()
            Log.e(TAG, "Failed to extract thumbnails for $uri: ${e.message}", e)
            Result.failure(e)
        } finally {
            safeRelease(retriever)
        }
    }

    /**
     * Extracts [count] downsampled filmstrip thumbnail bitmaps strictly within `[windowStartMs, windowEndMs]`
     * for windowed scrubbing on long videos (up to 30 min). Reuses the bounded 16 MB [LruCache]
     * keyed by URI + bucketed window bounds + count + height, returning caller-owned copies.
     */
    suspend fun extractWindowThumbnails(
        context: Context,
        uri: Uri,
        windowStartMs: Long,
        windowEndMs: Long,
        count: Int = 8,
        targetHeightPx: Int = 120
    ): Result<List<Bitmap>> = withContext(Dispatchers.IO) {
        if (count <= 0) return@withContext Result.success(emptyList())
        val safeStartMs = windowStartMs.coerceAtLeast(0L)
        if (windowEndMs <= safeStartMs) {
            val err = IllegalArgumentException(
                "Invalid thumbnail window: ${safeStartMs}..${windowEndMs}ms"
            )
            Log.e(TAG, err.message.orEmpty(), err)
            return@withContext Result.failure(err)
        }

        val startNs = System.nanoTime()
        val safeHeight = targetHeightPx.coerceIn(48, 240)
        val bucketStart = (safeStartMs / WINDOW_CACHE_BUCKET_MS) * WINDOW_CACHE_BUCKET_MS
        val bucketEnd = (windowEndMs / WINDOW_CACHE_BUCKET_MS) * WINDOW_CACHE_BUCKET_MS
        val cacheKey = "$uri|win=$bucketStart-$bucketEnd|cnt=$count|h=$safeHeight"

        val cached = filmstripCache.get(cacheKey)
        if (cached != null && cached.isNotEmpty() && cached.none { it.isRecycled }) {
            val copies = mutableListOf<Bitmap>()
            var copyFailed = false
            for (bmp in cached) {
                val copy = safeCopyBitmap(bmp)
                if (copy == null) {
                    copyFailed = true
                    break
                }
                copies.add(copy)
            }
            if (!copyFailed && copies.isNotEmpty()) {
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                Log.i(PERF_TAG, "filmstripMs=$elapsedMs window=$safeStartMs-$windowEndMs cacheHit=true frames=${copies.size}")
                return@withContext Result.success(copies)
            }
            copies.forEach { if (!it.isRecycled) it.recycle() }
            filmstripCache.remove(cacheKey)
        }

        val retriever = MediaMetadataRetriever()
        val results = mutableListOf<Bitmap>()
        val cacheEntries = mutableListOf<Bitmap>()
        try {
            retriever.setDataSource(context, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val (orientedW, orientedH) = CropViewportMath.getOrientedVideoSize(rawW, rawH, rot)
            val (thumbW, thumbH) = computeThumbnailSize(orientedW, orientedH, safeHeight)

            val maxTimeMs = (windowEndMs - 1L).coerceAtLeast(safeStartMs)
            val spanMs = (maxTimeMs - safeStartMs).coerceAtLeast(0L)
            val divisor = (count - 1).coerceAtLeast(1).toDouble()

            for (i in 0 until count) {
                val timeMs = if (count == 1) {
                    safeStartMs
                } else {
                    (safeStartMs + ((i.toDouble() * spanMs.toDouble()) / divisor).roundToInt().toLong())
                        .coerceIn(safeStartMs, maxTimeMs)
                }
                val timeUs = timeMs * 1_000L
                val raw = extractScaledSyncFrame(retriever, timeUs, thumbW, thumbH)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (raw != null) {
                    val scaled = scaleBitmapToMaxHeight(raw, safeHeight)
                    if (scaled !== raw) {
                        raw.recycle()
                    }
                    val cachedCopy = safeCopyBitmap(scaled)
                    if (cachedCopy != null) {
                        cacheEntries.add(cachedCopy)
                    }
                    results.add(scaled)
                }
            }

            if (results.isEmpty()) {
                val err = IllegalStateException("Tidak ada thumbnail yang bisa diekstrak dari rentang video.")
                Log.e(TAG, err.message.orEmpty(), err)
                return@withContext Result.failure(err)
            }

            if (cacheEntries.size == results.size) {
                filmstripCache.put(cacheKey, cacheEntries)
            }

            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.i(PERF_TAG, "filmstripMs=$elapsedMs window=$safeStartMs-$windowEndMs cacheHit=false frames=${results.size}")
            Result.success(results)
        } catch (e: Exception) {
            results.forEach { if (!it.isRecycled) it.recycle() }
            results.clear()
            Log.e(TAG, "Failed to extract window thumbnails for $uri ($safeStartMs-$windowEndMs): ${e.message}", e)
            Result.failure(e)
        } finally {
            safeRelease(retriever)
        }
    }

    /**
     * Zero-copy overload reading directly from [context] + [uri] via `MediaExtractor` /
     * `MediaMetadataRetriever` with O(1) keyframe seek to [startMs] (no full-file copy).
     * Clamps `endMs` defensively to `startMs + MAX_EXPORT_DURATION_MS`.
     */
    suspend fun extractFramesForExport(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        outDir: File,
        targetFps: Int? = null,
        maxDimensionPx: Int = 640,
        onProgress: ((Float) -> Unit)? = null
    ): Result<ExtractedFrames> = withContext(Dispatchers.IO) {
        extractFramesForExportFromSource(
            source = MediaInputSource.UriSource(context, uri),
            startMs = startMs,
            endMs = endMs,
            outDir = outDir,
            targetFps = targetFps,
            maxDimensionPx = maxDimensionPx,
            onProgress = onProgress
        )
    }

    /**
     * Extracts upright (rotation-corrected), safely downsampled JPEG frames for Rust animated WebP
     * encoding. Uses a single-pass sequential [MediaExtractor] + [MediaCodec] pipeline with automatic
     * fallback to [MediaMetadataRetriever] if a device codec fails or produces an unsupported format.
     * Guarantees every frame duration is `>= 8 ms` and total duration is `<= 10,000 ms`.
     */
    suspend fun extractFramesForExport(
        srcFile: File,
        startMs: Long,
        endMs: Long,
        outDir: File,
        targetFps: Int? = null,
        maxDimensionPx: Int = 640,
        onProgress: ((Float) -> Unit)? = null
    ): Result<ExtractedFrames> = withContext(Dispatchers.IO) {
        if (!srcFile.exists() || !srcFile.isFile || srcFile.length() <= 0L) {
            val err = IllegalArgumentException("File sumber video tidak ditemukan: ${srcFile.absolutePath}")
            Log.e(TAG, err.message.orEmpty(), err)
            return@withContext Result.failure(err)
        }
        extractFramesForExportFromSource(
            source = MediaInputSource.FileSource(srcFile),
            startMs = startMs,
            endMs = endMs,
            outDir = outDir,
            targetFps = targetFps,
            maxDimensionPx = maxDimensionPx,
            onProgress = onProgress
        )
    }

    private fun extractFramesForExportFromSource(
        source: MediaInputSource,
        startMs: Long,
        endMs: Long,
        outDir: File,
        targetFps: Int?,
        maxDimensionPx: Int,
        onProgress: ((Float) -> Unit)?
    ): Result<ExtractedFrames> {
        val safeStartMs = startMs.coerceAtLeast(0L)
        val clampedEndMs = endMs.coerceAtMost(safeStartMs + MAX_EXPORT_DURATION_MS)
        val trimDurationMs = clampedEndMs - safeStartMs
        if (trimDurationMs <= 0L) {
            val err = IllegalArgumentException(
                "Durasi trim tidak valid: ${trimDurationMs}ms (maks ${MAX_TOTAL_DURATION_MS}ms)."
            )
            Log.e(TAG, err.message.orEmpty(), err)
            return Result.failure(err)
        }

        val chosenFps = (targetFps ?: adaptiveFpsForDuration(trimDurationMs)).coerceIn(4, 15)
        val rawFrameCount = ((trimDurationMs.toDouble() * chosenFps.toDouble()) / 1000.0)
            .roundToInt()
            .coerceIn(1, 120)
        // Ensure every frame can have >= 8 ms within trimDurationMs.
        val maxFramesForMinDur = (trimDurationMs / MIN_FRAME_DURATION_MS).toInt().coerceAtLeast(1)
        val frameCount = min(rawFrameCount, maxFramesForMinDur)
        val safeMaxDim = maxDimensionPx.coerceIn(512, 1080)
        val safeEndMs = (clampedEndMs - 1L).coerceAtLeast(safeStartMs)
        val targetTimesUs = LongArray(frameCount) { i ->
            val fraction = if (frameCount == 1) 0.0 else i.toDouble() / frameCount.toDouble()
            val timeMs = (safeStartMs + (fraction * trimDurationMs.toDouble()).roundToInt().toLong())
                .coerceIn(safeStartMs, safeEndMs)
            timeMs * 1_000L
        }

        val startNs = System.nanoTime()
        return try {
            resetDirectory(outDir)

            var usedCodec = "MediaCodec"
            var frameFiles = extractFramesWithMediaCodec(
                source = source,
                startMs = safeStartMs,
                endMs = clampedEndMs,
                targetTimesUs = targetTimesUs,
                outDir = outDir,
                safeMaxDim = safeMaxDim,
                onProgress = onProgress
            )

            val minExpectedFrames = (frameCount / 2).coerceAtLeast(1)
            if (frameFiles == null || frameFiles.size < minExpectedFrames) {
                Log.w(
                    TAG,
                    "MediaCodec produced ${frameFiles?.size ?: 0}/$frameCount frames, falling back to MediaMetadataRetriever"
                )
                resetDirectory(outDir)
                usedCodec = "Retriever"
                frameFiles = extractFramesWithRetriever(
                    source = source,
                    targetTimesUs = targetTimesUs,
                    outDir = outDir,
                    safeMaxDim = safeMaxDim,
                    onProgress = onProgress
                )
            }

            if (frameFiles.isEmpty()) {
                throw IllegalStateException("Gagal mengekstrak frame dari rentang video yang dipilih.")
            }

            val durations = buildNormalizedDurations(frameFiles.size, trimDurationMs)
            val totalDur = durations.fold(0L) { acc, d -> acc + d.toLong() }
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            Log.i(
                PERF_TAG,
                "extractMs=$elapsedMs codec=$usedCodec frames=${frameFiles.size} fps=$chosenFps"
            )

            Result.success(
                ExtractedFrames(
                    frameDir = outDir,
                    durationsMs = durations,
                    frameCount = frameFiles.size,
                    totalDurationMs = totalDur,
                    fps = chosenFps,
                    firstFrameFile = frameFiles.firstOrNull()
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Frame extraction failed for ${source.label}: ${e.message}", e)
            outDir.deleteRecursively()
            Result.failure(e)
        }
    }

    private fun extractFramesWithMediaCodec(
        source: MediaInputSource,
        startMs: Long,
        endMs: Long,
        targetTimesUs: LongArray,
        outDir: File,
        safeMaxDim: Int,
        onProgress: ((Float) -> Unit)?
    ): List<File>? {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        var codec: MediaCodec? = null
        var outputBitmap: Bitmap? = null
        try {
            pfd = configureExtractor(extractor, source)
            val videoTrackIndex = findVideoTrackIndex(extractor)
            if (videoTrackIndex < 0) return null

            val format = extractor.getTrackFormat(videoTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val rawW = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
            val rawH = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
            if (rawW <= 0 || rawH <= 0) return null

            val rotation = readVideoRotationDegrees(format, source)
            val (orientedW, orientedH) = CropViewportMath.getOrientedVideoSize(rawW, rawH, rotation)
            val (dstW, dstH) = computeScaledSize(orientedW, orientedH, safeMaxDim)
            if (dstW <= 0 || dstH <= 0) return null

            format.setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            )

            extractor.selectTrack(videoTrackIndex)
            extractor.seekTo(startMs * 1_000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val endLimitUs = endMs * 1_000L + END_SAMPLE_CUSHION_US
            val frameFiles = mutableListOf<File>()
            val argbPixels = IntArray(dstW * dstH)
            val reusableBmp = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
            outputBitmap = reusableBmp
            val xMap = IntArray(dstW)
            val yMap = IntArray(dstH)
            var currentFormat = codec.outputFormat
            var crop = readCropBounds(currentFormat, rawW, rawH)
            var colorSpace = readColorSpaceParams(currentFormat)

            var inputDone = false
            var outputDone = false
            var nextTargetIdx = 0
            var emptyPolls = 0

            while (!outputDone && nextTargetIdx < targetTimesUs.size) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(CODEC_DEQUEUE_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf == null) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || sampleTimeUs > endLimitUs) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    max(0L, sampleTimeUs),
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    sampleSize,
                                    sampleTimeUs,
                                    extractor.sampleFlags
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, CODEC_DEQUEUE_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        emptyPolls++
                        if (emptyPolls >= MAX_EMPTY_POLLS) {
                            Log.w(TAG, "MediaCodec timed out after $emptyPolls empty polls")
                            return null
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        currentFormat = codec.outputFormat
                        crop = readCropBounds(currentFormat, rawW, rawH)
                        colorSpace = readColorSpaceParams(currentFormat)
                    }
                    outIdx >= 0 -> {
                        emptyPolls = 0
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val ptsUs = bufferInfo.presentationTimeUs
                        val shouldSample = bufferInfo.size > 0 &&
                            nextTargetIdx < targetTimesUs.size &&
                            ptsUs >= targetTimesUs[nextTargetIdx]

                        if (shouldSample) {
                            val image = codec.getOutputImage(outIdx)
                            if (image == null || image.format != ImageFormat.YUV_420_888 || image.planes.size < 3) {
                                image?.close()
                                codec.releaseOutputBuffer(outIdx, false)
                                Log.w(TAG, "MediaCodec output image unavailable or non-YUV_420_888")
                                return null
                            }
                            try {
                                yuv420ToScaledRotatedArgb(
                                    image = image,
                                    crop = crop,
                                    rotation = rotation,
                                    colorSpace = colorSpace,
                                    dstW = dstW,
                                    dstH = dstH,
                                    xMap = xMap,
                                    yMap = yMap,
                                    outPixels = argbPixels
                                )
                            } finally {
                                image.close()
                            }
                            reusableBmp.setPixels(argbPixels, 0, dstW, 0, 0, dstW, dstH)
                            val frameFile = File(
                                outDir,
                                String.format(Locale.US, "frame_%04d.jpg", frameFiles.size)
                            )
                            writeJpegBuffered(reusableBmp, frameFile)
                            frameFiles.add(frameFile)

                            // Advance past all target timestamps satisfied by this decoded frame.
                            while (nextTargetIdx < targetTimesUs.size && ptsUs >= targetTimesUs[nextTargetIdx]) {
                                nextTargetIdx++
                            }
                            onProgress?.invoke(nextTargetIdx.toFloat() / targetTimesUs.size.toFloat())
                        }

                        codec.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            outputDone = true
                        }
                    }
                }
            }

            return frameFiles
        } catch (e: Exception) {
            Log.w(TAG, "MediaCodec sequential extraction failed: ${e.message}")
            return null
        } finally {
            if (outputBitmap != null && !outputBitmap.isRecycled) {
                outputBitmap.recycle()
            }
            if (codec != null) {
                try {
                    codec.stop()
                } catch (_: Exception) {
                }
                try {
                    codec.release()
                } catch (_: Exception) {
                }
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            safeClose(pfd)
        }
    }

    private fun extractFramesWithRetriever(
        source: MediaInputSource,
        targetTimesUs: LongArray,
        outDir: File,
        safeMaxDim: Int,
        onProgress: ((Float) -> Unit)?
    ): List<File> {
        val retriever = MediaMetadataRetriever()
        val frameFiles = mutableListOf<File>()
        try {
            configureRetriever(retriever, source)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val (orientedW, orientedH) = CropViewportMath.getOrientedVideoSize(rawW, rawH, rot)
            val (dstW, dstH) = computeScaledSize(orientedW, orientedH, safeMaxDim)

            for (i in targetTimesUs.indices) {
                val timeUs = targetTimesUs[i]
                val decoded = extractScaledClosestFrame(retriever, timeUs, dstW, dstH)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue

                val normalized = scaleBitmapToMaxSide(decoded, safeMaxDim)
                if (normalized !== decoded) {
                    decoded.recycle()
                }

                val frameFile = File(outDir, String.format(Locale.US, "frame_%04d.jpg", frameFiles.size))
                try {
                    writeJpegBuffered(normalized, frameFile)
                    frameFiles.add(frameFile)
                } finally {
                    if (!normalized.isRecycled) {
                        normalized.recycle()
                    }
                }
                onProgress?.invoke((i + 1).toFloat() / targetTimesUs.size.toFloat())
            }
            return frameFiles
        } finally {
            safeRelease(retriever)
        }
    }

    private data class CropBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private data class YuvColorSpace(val isFullRange: Boolean, val isBt709: Boolean)

    private fun findVideoTrackIndex(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("video/", ignoreCase = true)) {
                return i
            }
        }
        return -1
    }

    private fun readVideoRotationDegrees(format: MediaFormat, source: MediaInputSource): Int {
        if (format.containsKey(MediaFormat.KEY_ROTATION)) {
            return normalizeRotation(format.getInteger(MediaFormat.KEY_ROTATION))
        }
        val retriever = MediaMetadataRetriever()
        return try {
            configureRetriever(retriever, source)
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            normalizeRotation(rot)
        } catch (_: Exception) {
            0
        } finally {
            safeRelease(retriever)
        }
    }

    private fun readCropBounds(format: MediaFormat, fallbackW: Int, fallbackH: Int): CropBounds {
        val w = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else fallbackW
        val h = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else fallbackH
        val left = if (format.containsKey("crop-left")) format.getInteger("crop-left") else 0
        val top = if (format.containsKey("crop-top")) format.getInteger("crop-top") else 0
        val right = if (format.containsKey("crop-right")) format.getInteger("crop-right") else (w - 1)
        val bottom = if (format.containsKey("crop-bottom")) format.getInteger("crop-bottom") else (h - 1)
        return CropBounds(
            left = left.coerceAtLeast(0),
            top = top.coerceAtLeast(0),
            right = right.coerceAtLeast(left),
            bottom = bottom.coerceAtLeast(top)
        )
    }

    private fun readColorSpaceParams(format: MediaFormat): YuvColorSpace {
        val fullRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            format.containsKey(MediaFormat.KEY_COLOR_RANGE)
        ) {
            format.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
        } else {
            false
        }
        val bt709 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            format.containsKey(MediaFormat.KEY_COLOR_STANDARD)
        ) {
            format.getInteger(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709
        } else {
            false
        }
        return YuvColorSpace(isFullRange = fullRange, isBt709 = bt709)
    }

    private fun yuv420ToScaledRotatedArgb(
        image: Image,
        crop: CropBounds,
        rotation: Int,
        colorSpace: YuvColorSpace,
        dstW: Int,
        dstH: Int,
        xMap: IntArray,
        yMap: IntArray,
        outPixels: IntArray
    ) {
        val imgW = image.width
        val imgH = image.height
        val cLeft = crop.left.coerceIn(0, (imgW - 1).coerceAtLeast(0))
        val cTop = crop.top.coerceIn(0, (imgH - 1).coerceAtLeast(0))
        val cRight = crop.right.coerceIn(cLeft, (imgW - 1).coerceAtLeast(cLeft))
        val cBottom = crop.bottom.coerceIn(cTop, (imgH - 1).coerceAtLeast(cTop))
        val cropW = (cRight - cLeft + 1).coerceAtLeast(1)
        val cropH = (cBottom - cTop + 1).coerceAtLeast(1)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yLimit = yBuf.limit()
        val uLimit = uBuf.limit()
        val vLimit = vBuf.limit()
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val yBase = yBuf.position()
        val uBase = uBuf.position()
        val vBase = vBuf.position()

        val swapped = rotation == 90 || rotation == 270
        when (rotation) {
            90 -> {
                for (dx in 0 until dstW) {
                    xMap[dx] = (cTop + ((dstW - 1 - dx) * cropH) / dstW).coerceIn(0, imgH - 1)
                }
                for (dy in 0 until dstH) {
                    yMap[dy] = (cLeft + (dy * cropW) / dstH).coerceIn(0, imgW - 1)
                }
            }
            180 -> {
                for (dx in 0 until dstW) {
                    xMap[dx] = (cLeft + ((dstW - 1 - dx) * cropW) / dstW).coerceIn(0, imgW - 1)
                }
                for (dy in 0 until dstH) {
                    yMap[dy] = (cTop + ((dstH - 1 - dy) * cropH) / dstH).coerceIn(0, imgH - 1)
                }
            }
            270 -> {
                for (dx in 0 until dstW) {
                    xMap[dx] = (cTop + (dx * cropH) / dstW).coerceIn(0, imgH - 1)
                }
                for (dy in 0 until dstH) {
                    yMap[dy] = (cLeft + ((dstH - 1 - dy) * cropW) / dstH).coerceIn(0, imgW - 1)
                }
            }
            else -> {
                for (dx in 0 until dstW) {
                    xMap[dx] = (cLeft + (dx * cropW) / dstW).coerceIn(0, imgW - 1)
                }
                for (dy in 0 until dstH) {
                    yMap[dy] = (cTop + (dy * cropH) / dstH).coerceIn(0, imgH - 1)
                }
            }
        }

        val yScale: Int
        val yOffset: Int
        val rv: Int
        val gu: Int
        val gv: Int
        val bu: Int
        if (colorSpace.isFullRange) {
            yScale = 256
            yOffset = 0
            rv = 359
            gu = 88
            gv = 183
            bu = 454
        } else if (colorSpace.isBt709) {
            yScale = 298
            yOffset = 16
            rv = 459
            gu = 55
            gv = 136
            bu = 541
        } else {
            yScale = 298
            yOffset = 16
            rv = 409
            gu = 100
            gv = 208
            bu = 516
        }

        var dstOffset = 0
        for (dy in 0 until dstH) {
            val mapY = yMap[dy]
            for (dx in 0 until dstW) {
                val sx = if (swapped) mapY else xMap[dx]
                val sy = if (swapped) xMap[dx] else mapY
                val uvX = sx shr 1
                val uvY = sy shr 1

                val yIdx = yBase + sy * yRowStride + sx * yPixelStride
                val uIdx = uBase + uvY * uRowStride + uvX * uPixelStride
                val vIdx = vBase + uvY * vRowStride + uvX * vPixelStride

                val yVal = if (yIdx in 0 until yLimit) (yBuf.get(yIdx).toInt() and 0xFF) else 0
                val uVal = if (uIdx in 0 until uLimit) (uBuf.get(uIdx).toInt() and 0xFF) else 128
                val vVal = if (vIdx in 0 until vLimit) (vBuf.get(vIdx).toInt() and 0xFF) else 128

                val c = (yVal - yOffset).coerceAtLeast(0)
                val d = uVal - 128
                val e = vVal - 128

                var r = (yScale * c + rv * e + 128) shr 8
                var g = (yScale * c - gu * d - gv * e + 128) shr 8
                var b = (yScale * c + bu * d + 128) shr 8

                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255

                outPixels[dstOffset++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun writeJpegBuffered(bitmap: Bitmap, targetFile: File) {
        BufferedOutputStream(FileOutputStream(targetFile), IO_BUFFER_BYTES).use { bos ->
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, EXPORT_JPEG_QUALITY, bos)
            if (!ok) {
                throw IllegalStateException("Bitmap.compress JPEG failed for ${targetFile.name}")
            }
            bos.flush()
        }
    }

    private fun resetDirectory(dir: File) {
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        if (!dir.mkdirs()) {
            throw IllegalStateException("Gagal membuat folder sementara frame: ${dir.absolutePath}")
        }
    }

    private fun adaptiveFpsForDuration(durationMs: Long): Int = when {
        durationMs <= 5_000L -> 12
        durationMs <= 8_000L -> 10
        else -> 8
    }

    internal fun buildNormalizedDurations(
        frameCount: Int,
        targetDurationMs: Long,
        minFrameMs: Int = MIN_FRAME_DURATION_MS,
        maxTotalMs: Int = MAX_TOTAL_DURATION_MS
    ): IntArray {
        require(frameCount > 0) { "frameCount must be > 0, got $frameCount" }
        require(minFrameMs > 0) { "minFrameMs must be > 0, got $minFrameMs" }
        require(maxTotalMs >= minFrameMs) { "maxTotalMs ($maxTotalMs) must be >= minFrameMs ($minFrameMs)" }

        val maxAllowedFrames = (maxTotalMs / minFrameMs).coerceAtLeast(1)
        val safeFrameCount = frameCount.coerceAtMost(maxAllowedFrames)
        if (safeFrameCount < frameCount) {
            Log.w(
                TAG,
                "buildNormalizedDurations capped frameCount $frameCount -> $safeFrameCount to stay <= ${maxTotalMs}ms (min ${minFrameMs}ms/frame)"
            )
        }
        val minTotal = safeFrameCount.toLong() * minFrameMs.toLong()
        val clampedTotal = targetDurationMs
            .coerceIn(minTotal, maxTotalMs.toLong())
            .toInt()
        val base = (clampedTotal / safeFrameCount).coerceAtLeast(minFrameMs)
        val remainder = (clampedTotal - (base * safeFrameCount)).coerceAtLeast(0)
        return IntArray(safeFrameCount) { idx ->
            base + if (idx < remainder) 1 else 0
        }
    }

    private fun extractScaledSyncFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        dstW: Int,
        dstH: Int
    ): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && dstW > 0 && dstH > 0) {
            try {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    dstW,
                    dstH
                )
            } catch (e: Exception) {
                Log.w(TAG, "getScaledFrameAtTime (sync) failed at ${timeUs}us: ${e.message}")
                null
            }
        } else {
            null
        }
    }

    private fun extractScaledClosestFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        dstW: Int,
        dstH: Int
    ): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && dstW > 0 && dstH > 0) {
            try {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    dstW,
                    dstH
                )
            } catch (e: Exception) {
                Log.w(TAG, "getScaledFrameAtTime failed at ${timeUs}us, falling back: ${e.message}")
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        }
    }

    private fun computeThumbnailSize(orientedW: Int, orientedH: Int, targetHeight: Int): Pair<Int, Int> {
        if (orientedW <= 0 || orientedH <= 0) return targetHeight to targetHeight
        val ratio = targetHeight.toFloat() / orientedH.toFloat()
        val dstW = (orientedW * ratio).roundToInt().coerceIn(48, 256)
        return dstW to targetHeight
    }

    private fun computeScaledSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxDim) return width to height
        val scale = maxDim.toFloat() / longest.toFloat()
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    private fun scaleBitmapToMaxHeight(src: Bitmap, maxHeight: Int): Bitmap {
        if (src.height <= maxHeight || src.height <= 0 || src.width <= 0) return src
        val ratio = maxHeight.toFloat() / src.height.toFloat()
        val newW = max(1, (src.width * ratio).roundToInt())
        return Bitmap.createScaledBitmap(src, newW, maxHeight, true)
    }

    private fun scaleBitmapToMaxSide(src: Bitmap, maxSide: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxSide || src.width <= 0 || src.height <= 0) return src
        val ratio = maxSide.toFloat() / longest.toFloat()
        val newW = max(1, (src.width * ratio).roundToInt())
        val newH = max(1, (src.height * ratio).roundToInt())
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }

    private fun safeCopyBitmap(src: Bitmap): Bitmap? {
        if (src.isRecycled) return null
        return try {
            val cfg = src.config ?: Bitmap.Config.ARGB_8888
            src.copy(cfg, false)
        } catch (e: Exception) {
            Log.w(TAG, "Bitmap copy failed: ${e.message}")
            null
        }
    }

    private fun normalizeRotation(rotation: Int): Int = ((rotation % 360) + 360) % 360

    private fun probeAudioTrackPresence(
        context: Context,
        uri: Uri,
        fallback: Boolean
    ): Boolean {
        val extractor = MediaExtractor()
        var pfd: ParcelFileDescriptor? = null
        return try {
            pfd = configureExtractor(extractor, MediaInputSource.UriSource(context, uri))
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/", ignoreCase = true)) {
                    return true
                }
            }
            false
        } catch (e: Exception) {
            Log.w(TAG, "MediaExtractor audio probe failed for $uri, using fallback=$fallback: ${e.message}")
            fallback
        } finally {
            try {
                extractor.release()
            } catch (e: Exception) {
                Log.w(TAG, "MediaExtractor release warning: ${e.message}")
            }
            safeClose(pfd)
        }
    }

    private fun safeRelease(retriever: MediaMetadataRetriever) {
        try {
            retriever.release()
        } catch (e: Exception) {
            Log.w(TAG, "MediaMetadataRetriever release warning: ${e.message}")
        }
    }
}
