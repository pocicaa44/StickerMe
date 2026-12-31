package com.example.stickerme.native

import android.util.Log

enum class NativeErrorCode {
    IO_ERROR,
    DECODE_ERROR,
    ENCODE_ERROR,
    INVALID_DIMENSIONS,
    DURATION_EXCEEDED,
    SIZE_LIMIT_EXCEEDED,
    VALIDATION_ERROR,
    INVALID_ARGUMENT,
    NATIVE_UNAVAILABLE,
    PANIC_CAUGHT
}

data class NativeResult<T>(
    val ok: Boolean,
    val data: T? = null,
    val errorCode: NativeErrorCode? = null,
    val errorMessage: String? = null
)

data class NativeCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class NativeOutputMetrics(
    val outputPath: String,
    val byteSize: Long,
    val width: Int,
    val height: Int,
    val frameCount: Int,
    val durationMs: Long,
    val isAnimated: Boolean
)

object StickerCoreBridge {
    private const val TAG = "StickerCoreBridge"
    private const val PERF_TAG = "StickerMePerf"
    private const val LIB_NAME = "sticker_core"

    private val loaded: Boolean
    private val loadFailureReason: String?

    init {
        var isOk = false
        var errMsg: String? = null
        try {
            System.loadLibrary(LIB_NAME)
            isOk = true
        } catch (t: Throwable) {
            errMsg = "${t::class.java.simpleName}: ${t.message ?: "Failed to load lib$LIB_NAME.so"}"
            Log.e(TAG, "Native library $LIB_NAME failed to load: $errMsg", t)
        }
        loaded = isOk
        loadFailureReason = errMsg
    }

    fun isNativeLoaded(): Boolean = loaded

    fun loadError(): String? = loadFailureReason

    fun processStaticSticker(
        inputPath: String,
        outputPath: String,
        crop: NativeCropRect,
        overlayPngPath: String? = null,
        maxBytes: Int = 100 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeProcessStaticSticker(
                inputPath = inputPath,
                outputPath = outputPath,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropRight = crop.right,
                cropBottom = crop.bottom,
                overlayPngPath = overlayPngPath,
                maxBytes = maxBytes
            )
        }
    }

    fun processAnimatedStickerFromFrames(
        frameDir: String,
        frameDurationsMs: IntArray,
        crop: NativeCropRect,
        overlayPngPath: String? = null,
        maxBytes: Int = 500 * 1024,
        outputPath: String
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        val startNs = System.nanoTime()
        val result = invokeMetrics {
            nativeProcessAnimatedStickerFromFrames(
                frameDir = frameDir,
                frameDurationsMs = frameDurationsMs,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropRight = crop.right,
                cropBottom = crop.bottom,
                overlayPngPath = overlayPngPath,
                maxBytes = maxBytes,
                outputPath = outputPath
            )
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        Log.i(
            PERF_TAG,
            "encodeMs=$elapsedMs totalNativeMs=$elapsedMs size=${result.data?.byteSize ?: -1L}B frames=${frameDurationsMs.size} ok=${result.ok}"
        )
        return result
    }

    fun convertStaticToAnimatedSticker(
        inputPath: String,
        outputPath: String,
        maxBytes: Int = 500 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        val startNs = System.nanoTime()
        val result = invokeMetrics {
            nativeConvertStaticToAnimatedSticker(
                inputPath = inputPath,
                outputPath = outputPath,
                maxBytes = maxBytes
            )
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        Log.i(
            PERF_TAG,
            "wrapStaticMs=$elapsedMs totalNativeMs=$elapsedMs size=${result.data?.byteSize ?: -1L}B ok=${result.ok}"
        )
        return result
    }

    fun processTrayIcon(
        inputPath: String,
        outputPath: String,
        crop: NativeCropRect? = null,
        maxBytes: Int = 50 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeProcessTrayIcon(
                inputPath = inputPath,
                outputPath = outputPath,
                hasCrop = crop != null,
                cropLeft = crop?.left ?: 0f,
                cropTop = crop?.top ?: 0f,
                cropRight = crop?.right ?: 1f,
                cropBottom = crop?.bottom ?: 1f,
                maxBytes = maxBytes
            )
        }
    }

    fun validateStaticSticker(
        path: String,
        maxBytes: Int = 100 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeValidateStaticSticker(path = path, maxBytes = maxBytes)
        }
    }

    fun validateAnimatedSticker(
        path: String,
        maxBytes: Int = 500 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeValidateAnimatedSticker(path = path, maxBytes = maxBytes)
        }
    }

    fun validateTrayIcon(
        path: String,
        maxBytes: Int = 50 * 1024
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeValidateTrayIcon(path = path, maxBytes = maxBytes)
        }
    }

    fun validateSoundFile(
        path: String,
        maxBytes: Int = 256 * 1024,
        maxDurationMs: Long = 10_000L
    ): NativeResult<NativeOutputMetrics> {
        if (!loaded) return unavailable()
        return invokeMetrics {
            nativeValidateSoundFile(
                path = path,
                maxBytes = maxBytes,
                maxDurationMs = maxDurationMs
            )
        }
    }

    fun validateTrimRange(
        startMs: Long,
        endMs: Long,
        videoDurationMs: Long
    ): NativeResult<Unit> {
        if (!loaded) return unavailable()
        return try {
            parseUnitResponse(
                nativeValidateTrimRange(
                    startMs = startMs,
                    endMs = endMs,
                    videoDurationMs = videoDurationMs
                )
            )
        } catch (t: Throwable) {
            NativeResult(
                ok = false,
                errorCode = NativeErrorCode.PANIC_CAUGHT,
                errorMessage = "${t::class.java.simpleName}: ${t.message ?: "Unexpected native failure"}"
            )
        }
    }

    private fun <T> unavailable(): NativeResult<T> = NativeResult(
        ok = false,
        errorCode = NativeErrorCode.NATIVE_UNAVAILABLE,
        errorMessage = loadFailureReason ?: "Native library lib$LIB_NAME.so is unavailable"
    )

    private inline fun invokeMetrics(call: () -> String?): NativeResult<NativeOutputMetrics> = try {
        parseMetricsResponse(call())
    } catch (t: Throwable) {
        NativeResult(
            ok = false,
            errorCode = NativeErrorCode.PANIC_CAUGHT,
            errorMessage = "${t::class.java.simpleName}: ${t.message ?: "Unexpected native failure"}"
        )
    }

    private fun parseMetricsResponse(raw: String?): NativeResult<NativeOutputMetrics> {
        if (raw.isNullOrEmpty()) {
            return NativeResult(
                ok = false,
                errorCode = NativeErrorCode.PANIC_CAUGHT,
                errorMessage = "Native bridge returned an empty response"
            )
        }
        if (raw.startsWith("ERR|")) {
            return parseErrorResponse(raw)
        }
        val parts = raw.split('|', limit = 8)
        if (parts.size != 8 || parts[0] != "OK") {
            return NativeResult(
                ok = false,
                errorCode = NativeErrorCode.VALIDATION_ERROR,
                errorMessage = "Malformed native metrics response"
            )
        }
        val byteSize = parts[1].toLongOrNull()
        val width = parts[2].toIntOrNull()
        val height = parts[3].toIntOrNull()
        val frameCount = parts[4].toIntOrNull()
        val durationMs = parts[5].toLongOrNull()
        val isAnimated = when (parts[6]) {
            "1" -> true
            "0" -> false
            else -> null
        }
        if (byteSize == null || width == null || height == null ||
            frameCount == null || durationMs == null || isAnimated == null
        ) {
            return NativeResult(
                ok = false,
                errorCode = NativeErrorCode.VALIDATION_ERROR,
                errorMessage = "Invalid numeric field in native metrics response"
            )
        }
        return NativeResult(
            ok = true,
            data = NativeOutputMetrics(
                outputPath = parts[7],
                byteSize = byteSize,
                width = width,
                height = height,
                frameCount = frameCount,
                durationMs = durationMs,
                isAnimated = isAnimated
            )
        )
    }

    private fun parseUnitResponse(raw: String?): NativeResult<Unit> {
        if (raw.isNullOrEmpty()) {
            return NativeResult(
                ok = false,
                errorCode = NativeErrorCode.PANIC_CAUGHT,
                errorMessage = "Native bridge returned an empty response"
            )
        }
        if (raw == "OK_UNIT") {
            return NativeResult(ok = true, data = Unit)
        }
        if (raw.startsWith("ERR|")) {
            return parseErrorResponse(raw)
        }
        return NativeResult(
            ok = false,
            errorCode = NativeErrorCode.VALIDATION_ERROR,
            errorMessage = "Malformed native response"
        )
    }

    private fun <T> parseErrorResponse(raw: String): NativeResult<T> {
        val parts = raw.split('|', limit = 3)
        val codeName = parts.getOrNull(1).orEmpty()
        val message = parts.getOrNull(2).orEmpty().ifEmpty { "Native error: $codeName" }
        val code = NativeErrorCode.entries.firstOrNull { it.name == codeName }
            ?: NativeErrorCode.VALIDATION_ERROR
        return NativeResult(
            ok = false,
            errorCode = code,
            errorMessage = message
        )
    }

    @JvmStatic
    private external fun nativeProcessStaticSticker(
        inputPath: String,
        outputPath: String,
        cropLeft: Float,
        cropTop: Float,
        cropRight: Float,
        cropBottom: Float,
        overlayPngPath: String?,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeProcessAnimatedStickerFromFrames(
        frameDir: String,
        frameDurationsMs: IntArray,
        cropLeft: Float,
        cropTop: Float,
        cropRight: Float,
        cropBottom: Float,
        overlayPngPath: String?,
        maxBytes: Int,
        outputPath: String
    ): String?

    @JvmStatic
    private external fun nativeConvertStaticToAnimatedSticker(
        inputPath: String,
        outputPath: String,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeProcessTrayIcon(
        inputPath: String,
        outputPath: String,
        hasCrop: Boolean,
        cropLeft: Float,
        cropTop: Float,
        cropRight: Float,
        cropBottom: Float,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeValidateStaticSticker(
        path: String,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeValidateAnimatedSticker(
        path: String,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeValidateTrayIcon(
        path: String,
        maxBytes: Int
    ): String?

    @JvmStatic
    private external fun nativeValidateSoundFile(
        path: String,
        maxBytes: Int,
        maxDurationMs: Long
    ): String?

    @JvmStatic
    private external fun nativeValidateTrimRange(
        startMs: Long,
        endMs: Long,
        videoDurationMs: Long
    ): String?
}
