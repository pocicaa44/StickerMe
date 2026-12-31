package com.example.stickerme.utils

import android.util.Log
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import java.io.File
import java.net.URI
import java.util.Locale

object WhatsAppExportValidator {
    private const val TAG = "WhatsAppExportValidator"

    const val MIN_STICKERS = 3
    const val MAX_STICKERS = StickerRepository.MAX_STICKERS_PER_PACK
    const val MAX_METADATA_LENGTH = 128
    const val STICKER_DIMENSION_PX = 512
    const val TRAY_DIMENSION_PX = 96
    const val MAX_STATIC_WEBP_BYTES = 100 * 1024
    const val MAX_ANIMATED_WEBP_BYTES = 500 * 1024
    const val MAX_TRAY_ICON_BYTES = 50 * 1024
    const val MAX_SOUND_BYTES = 256 * 1024
    const val MIN_ANIMATED_FRAME_DURATION_MS = 8L
    const val MAX_ANIMATED_DURATION_MS = 10_000L
    const val MAX_SOUND_DURATION_MS = 10_000L
    const val MIN_EMOJIS = 1
    const val MAX_EMOJIS = 3

    private val IDENTIFIER_REGEX = Regex("^[a-zA-Z0-9_\\-. ]+$")
    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val MP4_CONTAINER_BOXES = setOf(
        "moov", "trak", "mdia", "minf", "stbl", "udta", "moof", "traf"
    )
    private val META_CHILD_BOX_TYPES = setOf(
        "hdlr", "keys", "ilst", "free", "skip", "uuid", "dinf",
        "pitm", "iloc", "ipro", "iinf", "iref", "idat", "xml ",
        "bxml", "edts", "elst"
    )
    private val ALLOWED_SOUND_EXTENSIONS = setOf("opus", "m4a")

    data class ValidationResult(val isValid: Boolean, val errors: List<String>)

    fun validatePack(
        pack: StickerPack,
        servedFileResolver: ((StickerItem) -> File?)? = null
    ): ValidationResult {
        val errors = mutableListOf<String>()
        val effectiveAnimated = pack.isEffectivelyAnimated

        // 1. Metadata validation
        if (!isValidIdentifier(pack.identifier)) {
            errors += "Invalid pack identifier '${pack.identifier}'. Must be 1..$MAX_METADATA_LENGTH chars matching [a-zA-Z0-9_-. ] without '..'."
        }
        StickerRepository.validatePackName(pack.name)?.let { nameErr ->
            errors += "Pack name invalid: $nameErr"
        }
        if (pack.publisher.isBlank() || pack.publisher.length > MAX_METADATA_LENGTH) {
            errors += "Publisher name must be non-empty and at most $MAX_METADATA_LENGTH characters."
        }
        if (pack.imageDataVersion < 1L) {
            errors += "image_data_version must be >= 1 (actual: ${pack.imageDataVersion})."
        }

        validateOptionalUrl(pack.androidPlayStoreLink, "android_play_store_link", "play.google.com")
            ?.let { errors += it }
        validateOptionalUrl(pack.iosAppStoreLink, "ios_app_download_link", "itunes.apple.com")
            ?.let { errors += it }
        validateOptionalUrl(pack.publisherWebsite, "sticker_pack_publisher_website", null)
            ?.let { errors += it }
        validateOptionalUrl(pack.privacyPolicyWebsite, "sticker_pack_privacy_policy_website", null)
            ?.let { errors += it }
        validateOptionalUrl(pack.licenseAgreementWebsite, "sticker_pack_license_agreement_website", null)
            ?.let { errors += it }
        if (pack.publisherEmail.isNotBlank() && !EMAIL_REGEX.matches(pack.publisherEmail.trim())) {
            errors += "Invalid publisher email '${pack.publisherEmail}'."
        }

        // 2. Sticker count
        val count = pack.stickers.size
        if (count < MIN_STICKERS) {
            errors += "Pack '${pack.name}' has $count stickers (minimum required is $MIN_STICKERS)."
        } else if (count > MAX_STICKERS) {
            errors += "Pack '${pack.name}' has $count stickers (maximum allowed is $MAX_STICKERS)."
        }

        // 3. Tray icon
        if (pack.trayImageFile.isBlank()) {
            errors += "Tray icon path is blank."
        } else {
            val trayFile = File(pack.trayImageFile)
            when {
                !trayFile.exists() || !trayFile.isFile || !trayFile.canRead() -> {
                    errors += "Tray icon file missing or unreadable at '${pack.trayImageFile}'."
                }
                trayFile.length() <= 0L -> {
                    errors += "Tray icon file is empty (0 bytes)."
                }
                trayFile.length() > MAX_TRAY_ICON_BYTES.toLong() -> {
                    errors += "Tray icon exceeds ${MAX_TRAY_ICON_BYTES / 1024} KB (${trayFile.length()} bytes)."
                }
                else -> {
                    val trayError = try {
                        validateTrayIconBytes(trayFile.readBytes(), MAX_TRAY_ICON_BYTES)
                    } catch (e: Exception) {
                        "Failed to read tray icon: ${e.message}"
                    }
                    if (trayError != null) {
                        errors += "Invalid tray icon: $trayError"
                    }
                }
            }
        }

        // 4. Individual stickers (mixed static + animated packs allowed; served bytes validated below)
        pack.stickers.forEachIndexed { index, sticker ->
            val label = "Sticker #${index + 1} (${sticker.id.ifBlank { "blank-id" }})"
            if (sticker.id.isBlank()) {
                errors += "$label has a blank identifier."
            }

            // Emoji validation
            if (sticker.emojis.size !in MIN_EMOJIS..MAX_EMOJIS) {
                errors += "$label must have $MIN_EMOJIS..$MAX_EMOJIS emojis (actual: ${sticker.emojis.size})."
            } else {
                sticker.emojis.forEachIndexed { eIdx, emoji ->
                    if (!isValidEmoji(emoji)) {
                        errors += "$label has invalid emoji #${eIdx + 1}: '$emoji'."
                    }
                }
            }

            // Source file validation (per sticker's native type)
            var sourceValidAnimatedFile: File? = null
            if (sticker.filePath.isBlank()) {
                errors += "$label has a blank file path."
            } else {
                val stickerFile = File(sticker.filePath)
                val ext = stickerFile.extension.lowercase(Locale.ROOT)
                val maxBytes = if (sticker.isAnimated) MAX_ANIMATED_WEBP_BYTES else MAX_STATIC_WEBP_BYTES
                when {
                    ext != "webp" -> {
                        errors += "$label must be a .webp file (actual extension: '.$ext')."
                    }
                    !stickerFile.exists() || !stickerFile.isFile || !stickerFile.canRead() -> {
                        errors += "$label file missing or unreadable at '${sticker.filePath}'."
                    }
                    stickerFile.length() <= 0L -> {
                        errors += "$label file is empty (0 bytes)."
                    }
                    stickerFile.length() > maxBytes.toLong() -> {
                        errors += "$label exceeds ${maxBytes / 1024} KB (${stickerFile.length()} bytes)."
                    }
                    else -> {
                        val byteError = try {
                            val bytes = stickerFile.readBytes()
                            if (sticker.isAnimated) {
                                validateAnimatedWebPBytes(bytes, MAX_ANIMATED_WEBP_BYTES)
                            } else {
                                validateStaticWebPBytes(bytes, MAX_STATIC_WEBP_BYTES)
                            }
                        } catch (e: Exception) {
                            "Failed to read sticker file: ${e.message}"
                        }
                        if (byteError != null) {
                            errors += "$label invalid WebP: $byteError"
                        } else if (sticker.isAnimated) {
                            sourceValidAnimatedFile = stickerFile
                        }
                    }
                }
            }

            // When exporting an effectively animated/mixed pack, EVERY served file must be valid animated WebP.
            if (servedFileResolver != null && effectiveAnimated) {
                val servedFile = servedFileResolver(sticker)
                val matchesValidatedSource = sourceValidAnimatedFile != null &&
                    servedFile != null &&
                    try {
                        servedFile.canonicalPath == sourceValidAnimatedFile.canonicalPath
                    } catch (_: Exception) {
                        false
                    }
                if (!matchesValidatedSource) {
                    when {
                        servedFile == null || !servedFile.exists() || !servedFile.isFile || !servedFile.canRead() -> {
                            errors += "$label served WhatsApp animated WebP is missing or unreadable."
                        }
                        servedFile.length() <= 0L -> {
                            errors += "$label served WhatsApp animated WebP is empty (0 bytes)."
                        }
                        servedFile.length() > MAX_ANIMATED_WEBP_BYTES.toLong() -> {
                            errors += "$label served WhatsApp animated WebP exceeds ${MAX_ANIMATED_WEBP_BYTES / 1024} KB (${servedFile.length()} bytes)."
                        }
                        else -> {
                            val servedErr = try {
                                validateAnimatedWebPBytes(servedFile.readBytes(), MAX_ANIMATED_WEBP_BYTES)
                            } catch (e: Exception) {
                                "Failed to read served WebP: ${e.message}"
                            }
                            if (servedErr != null) {
                                errors += "$label served WhatsApp WebP must be valid animated WebP: $servedErr"
                            }
                        }
                    }
                }
            }

            // Sidecar audio is optional and omitted by StickerContentProvider if non-compliant.
            if (sticker.hasAudio && !sticker.audioPath.isNullOrBlank()) {
                val audioFile = File(sticker.audioPath)
                val audioExt = audioFile.extension.lowercase(Locale.ROOT)
                if (audioExt in ALLOWED_SOUND_EXTENSIONS &&
                    audioFile.exists() &&
                    audioFile.isFile &&
                    audioFile.length() in 1L..MAX_SOUND_BYTES.toLong()
                ) {
                    val soundErr = try {
                        validateSoundBytes(audioFile.readBytes(), audioExt)
                    } catch (e: Exception) {
                        "Failed to read sidecar audio: ${e.message}"
                    }
                    if (soundErr != null) {
                        Log.w(
                            TAG,
                            "$label sidecar audio '${audioFile.name}' will be omitted from WhatsApp export: $soundErr"
                        )
                    }
                } else {
                    Log.w(
                        TAG,
                        "$label sidecar audio '${sticker.audioPath}' is missing, oversized, or unsupported and will be omitted from WhatsApp export."
                    )
                }
            }
        }

        val isValid = errors.isEmpty()
        if (isValid) {
            Log.d(TAG, "Pack '${pack.name}' (${pack.identifier}) passed WhatsApp export validation.")
        } else {
            Log.e(
                TAG,
                "validation_error for pack '${pack.name}' (${errors.size} issue(s)): ${errors.joinToString(" | ")}"
            )
        }
        return ValidationResult(isValid = isValid, errors = errors)
    }

    fun validateStaticWebPBytes(
        bytes: ByteArray,
        maxBytes: Int = MAX_STATIC_WEBP_BYTES
    ): String? {
        if (bytes.isEmpty()) return "Static WebP is empty (0 bytes)."
        if (bytes.size > maxBytes) {
            return "Static WebP exceeds $maxBytes bytes (actual: ${bytes.size} bytes)."
        }
        val info = parseWebP(bytes).getOrElse { return it.message ?: "Invalid static WebP." }
        if (info.vp8xHasAnimation || info.hasAnimChunk || info.frameDurationsMs.isNotEmpty()) {
            return "Static WebP must not contain animation flags or ANIM/ANMF chunks."
        }
        if (info.width != STICKER_DIMENSION_PX || info.height != STICKER_DIMENSION_PX) {
            return "Static WebP dimensions must be ${STICKER_DIMENSION_PX}x$STICKER_DIMENSION_PX (actual: ${info.width}x${info.height})."
        }
        return null
    }

    fun validateAnimatedWebPBytes(
        bytes: ByteArray,
        maxBytes: Int = MAX_ANIMATED_WEBP_BYTES
    ): String? {
        if (bytes.isEmpty()) return "Animated WebP is empty (0 bytes)."
        if (bytes.size > maxBytes) {
            return "Animated WebP exceeds $maxBytes bytes (actual: ${bytes.size} bytes)."
        }
        val info = parseWebP(bytes).getOrElse { return it.message ?: "Invalid animated WebP." }
        if (!info.hasVp8x || !info.vp8xHasAnimation) {
            return "Animated WebP must contain a VP8X chunk with the animation flag (0x02) enabled."
        }
        if (!info.hasAnimChunk) {
            return "Animated WebP is missing required ANIM chunk."
        }
        if (info.frameDurationsMs.isEmpty()) {
            return "Animated WebP must contain at least one ANMF frame chunk."
        }
        if (info.width != STICKER_DIMENSION_PX || info.height != STICKER_DIMENSION_PX) {
            return "Animated WebP dimensions must be ${STICKER_DIMENSION_PX}x$STICKER_DIMENSION_PX (actual: ${info.width}x${info.height})."
        }

        var totalDurationMs = 0L
        info.frameDurationsMs.forEachIndexed { idx, durationMs ->
            if (durationMs < MIN_ANIMATED_FRAME_DURATION_MS) {
                return "Animated WebP frame #${idx + 1} duration ${durationMs}ms is below minimum ${MIN_ANIMATED_FRAME_DURATION_MS}ms."
            }
            totalDurationMs += durationMs
            if (totalDurationMs > MAX_ANIMATED_DURATION_MS) {
                return "Animated WebP total duration exceeds ${MAX_ANIMATED_DURATION_MS}ms (reached ${totalDurationMs}ms at frame #${idx + 1})."
            }
        }
        return null
    }

    fun validateTrayIconBytes(
        bytes: ByteArray,
        maxBytes: Int = MAX_TRAY_ICON_BYTES
    ): String? {
        if (bytes.isEmpty()) return "Tray icon is empty (0 bytes)."
        if (bytes.size > maxBytes) {
            return "Tray icon exceeds $maxBytes bytes (actual: ${bytes.size} bytes)."
        }
        return when {
            startsWithBytes(bytes, PNG_SIGNATURE) -> validateTrayPngBytes(bytes)
            isRiffWebPHeader(bytes) -> {
                val info = parseWebP(bytes).getOrElse { return it.message ?: "Invalid WebP tray icon." }
                if (info.vp8xHasAnimation || info.hasAnimChunk || info.frameDurationsMs.isNotEmpty()) {
                    return "Tray icon WebP must not be animated."
                }
                if (info.width != TRAY_DIMENSION_PX || info.height != TRAY_DIMENSION_PX) {
                    return "Tray icon dimensions must be ${TRAY_DIMENSION_PX}x$TRAY_DIMENSION_PX (actual: ${info.width}x${info.height})."
                }
                null
            }
            else -> "Tray icon must be a valid PNG or static WebP image."
        }
    }

    fun validateSoundBytes(
        bytes: ByteArray,
        extension: String,
        maxBytes: Int = MAX_SOUND_BYTES,
        maxDurationMs: Long = MAX_SOUND_DURATION_MS
    ): String? {
        if (bytes.isEmpty()) return "Sound file is empty (0 bytes)."
        if (bytes.size > maxBytes) {
            return "Sound file exceeds $maxBytes bytes (actual: ${bytes.size} bytes)."
        }
        if (maxDurationMs <= 0L) {
            return "Invalid maxDurationMs ($maxDurationMs)."
        }
        return when (extension.trim().trimStart('.').lowercase(Locale.ROOT)) {
            "m4a" -> validateM4aBytes(bytes, maxDurationMs)
            "opus" -> validateOggOpusBytes(bytes, maxDurationMs)
            else -> "Unsupported sound extension '.$extension'. Expected 'opus' or 'm4a'."
        }
    }

    private fun validateTrayPngBytes(bytes: ByteArray): String? {
        if (bytes.size < 24) {
            return "Truncated PNG tray icon (${bytes.size} bytes)."
        }
        val ihdrLength = readU32BE(bytes, 8) ?: return "Corrupt PNG header."
        val ihdrType = readAscii4(bytes, 12) ?: return "Corrupt PNG header."
        if (ihdrLength != 13L || ihdrType != "IHDR") {
            return "Invalid PNG: missing IHDR chunk at expected offset."
        }
        val width = readU32BE(bytes, 16) ?: return "Corrupt PNG width."
        val height = readU32BE(bytes, 20) ?: return "Corrupt PNG height."
        if (width != TRAY_DIMENSION_PX.toLong() || height != TRAY_DIMENSION_PX.toLong()) {
            return "Tray icon PNG dimensions must be ${TRAY_DIMENSION_PX}x$TRAY_DIMENSION_PX (actual: ${width}x${height})."
        }
        return null
    }

    private data class WebPInfo(
        val width: Int,
        val height: Int,
        val hasVp8x: Boolean,
        val vp8xHasAnimation: Boolean,
        val hasAnimChunk: Boolean,
        val frameDurationsMs: List<Long>
    )

    private fun parseWebP(bytes: ByteArray): Result<WebPInfo> {
        if (bytes.size < 12) {
            return Result.failure(IllegalArgumentException("Truncated RIFF/WEBP header (${bytes.size} bytes)."))
        }
        if (readAscii4(bytes, 0) != "RIFF" || readAscii4(bytes, 8) != "WEBP") {
            return Result.failure(IllegalArgumentException("File is not a valid RIFF/WEBP container."))
        }
        val riffPayloadSize = readU32LE(bytes, 4)
            ?: return Result.failure(IllegalArgumentException("Corrupt RIFF chunk size."))
        if (riffPayloadSize < 4L) {
            return Result.failure(IllegalArgumentException("RIFF payload size is too small ($riffPayloadSize)."))
        }
        val declaredEnd = 8L + riffPayloadSize
        if (bytes.size.toLong() < declaredEnd) {
            return Result.failure(
                IllegalArgumentException(
                    "Truncated RIFF/WEBP file (declared $declaredEnd bytes, actual ${bytes.size} bytes)."
                )
            )
        }
        val paddedEnd = declaredEnd + (riffPayloadSize and 1L)
        if (bytes.size.toLong() > paddedEnd) {
            return Result.failure(
                IllegalArgumentException(
                    "RIFF/WEBP contains trailing garbage bytes (declared $declaredEnd bytes, actual ${bytes.size} bytes)."
                )
            )
        }

        val endOffset = declaredEnd.toInt()
        var offset = 12
        var hasVp8x = false
        var vp8xHasAnimation = false
        var vp8xWidth: Int? = null
        var vp8xHeight: Int? = null
        var vp8lWidth: Int? = null
        var vp8lHeight: Int? = null
        var vp8Width: Int? = null
        var vp8Height: Int? = null
        var hasAnimChunk = false
        val frameDurationsMs = mutableListOf<Long>()

        while (offset < endOffset) {
            if (offset + 8 > endOffset || offset + 8 > bytes.size) {
                return Result.failure(IllegalArgumentException("Truncated WebP chunk header at offset $offset."))
            }
            val fourCC = readAscii4(bytes, offset)
                ?: return Result.failure(IllegalArgumentException("Invalid WebP chunk FourCC at offset $offset."))
            val chunkSize = readU32LE(bytes, offset + 4)
                ?: return Result.failure(IllegalArgumentException("Invalid WebP chunk size for '$fourCC'."))
            val payloadStart = offset + 8L
            val payloadEnd = payloadStart + chunkSize
            if (payloadEnd > endOffset.toLong() || payloadEnd > bytes.size.toLong()) {
                return Result.failure(
                    IllegalArgumentException("Truncated WebP '$fourCC' chunk (size $chunkSize at offset $offset).")
                )
            }
            val pStart = payloadStart.toInt()

            when (fourCC) {
                "VP8X" -> {
                    if (hasVp8x) {
                        return Result.failure(IllegalArgumentException("WebP contains duplicate VP8X chunks."))
                    }
                    if (chunkSize < 10L) {
                        return Result.failure(IllegalArgumentException("Truncated VP8X chunk ($chunkSize bytes)."))
                    }
                    val flags = bytes[pStart].toInt() and 0xFF
                    val wMinus1 = readU24LE(bytes, pStart + 4)
                        ?: return Result.failure(IllegalArgumentException("Invalid VP8X width."))
                    val hMinus1 = readU24LE(bytes, pStart + 7)
                        ?: return Result.failure(IllegalArgumentException("Invalid VP8X height."))
                    hasVp8x = true
                    vp8xHasAnimation = (flags and 0x02) != 0
                    vp8xWidth = wMinus1 + 1
                    vp8xHeight = hMinus1 + 1
                }
                "VP8L" -> {
                    if (chunkSize < 5L) {
                        return Result.failure(IllegalArgumentException("Truncated VP8L chunk ($chunkSize bytes)."))
                    }
                    if (bytes[pStart] != 0x2F.toByte()) {
                        return Result.failure(IllegalArgumentException("Invalid VP8L signature byte."))
                    }
                    val bits = readU32LE(bytes, pStart + 1)
                        ?: return Result.failure(IllegalArgumentException("Corrupt VP8L header."))
                    if (vp8lWidth == null) {
                        vp8lWidth = (bits and 0x3FFFL).toInt() + 1
                        vp8lHeight = ((bits shr 14) and 0x3FFFL).toInt() + 1
                    }
                }
                "VP8 " -> {
                    if (chunkSize < 10L) {
                        return Result.failure(IllegalArgumentException("Truncated VP8 chunk ($chunkSize bytes)."))
                    }
                    val isKeyFrame = (bytes[pStart].toInt() and 0x01) == 0
                    val hasStartCode = (bytes[pStart + 3].toInt() and 0xFF) == 0x9D &&
                        (bytes[pStart + 4].toInt() and 0xFF) == 0x01 &&
                        (bytes[pStart + 5].toInt() and 0xFF) == 0x2A
                    if (!isKeyFrame || !hasStartCode) {
                        return Result.failure(IllegalArgumentException("Invalid VP8 keyframe header."))
                    }
                    val rawW = readU16LE(bytes, pStart + 6)
                        ?: return Result.failure(IllegalArgumentException("Corrupt VP8 width."))
                    val rawH = readU16LE(bytes, pStart + 8)
                        ?: return Result.failure(IllegalArgumentException("Corrupt VP8 height."))
                    if (vp8Width == null) {
                        vp8Width = rawW and 0x3FFF
                        vp8Height = rawH and 0x3FFF
                    }
                }
                "ANIM" -> {
                    if (chunkSize < 6L) {
                        return Result.failure(IllegalArgumentException("Truncated ANIM chunk ($chunkSize bytes)."))
                    }
                    hasAnimChunk = true
                }
                "ANMF" -> {
                    if (chunkSize < 16L) {
                        return Result.failure(IllegalArgumentException("Truncated ANMF chunk ($chunkSize bytes)."))
                    }
                    val frameWMinus1 = readU24LE(bytes, pStart + 6)
                        ?: return Result.failure(IllegalArgumentException("Corrupt ANMF frame width."))
                    val frameHMinus1 = readU24LE(bytes, pStart + 9)
                        ?: return Result.failure(IllegalArgumentException("Corrupt ANMF frame height."))
                    val durationMs = readU24LE(bytes, pStart + 12)?.toLong()
                        ?: return Result.failure(IllegalArgumentException("Corrupt ANMF frame duration."))
                    if (frameWMinus1 + 1 <= 0 || frameHMinus1 + 1 <= 0) {
                        return Result.failure(IllegalArgumentException("Invalid ANMF frame dimensions."))
                    }
                    frameDurationsMs += durationMs
                }
            }

            val nextOffsetLong = payloadEnd + (chunkSize and 1L)
            if (nextOffsetLong <= offset.toLong()) {
                return Result.failure(IllegalArgumentException("Invalid WebP chunk progression at offset $offset."))
            }
            if (nextOffsetLong > bytes.size.toLong()) {
                if (payloadEnd == endOffset.toLong() && nextOffsetLong == bytes.size.toLong() + 1L) {
                    offset = endOffset
                } else {
                    return Result.failure(IllegalArgumentException("Truncated padding byte in WebP chunk '$fourCC'."))
                }
            } else {
                offset = nextOffsetLong.toInt()
            }
        }

        val finalWidth = vp8xWidth ?: vp8lWidth ?: vp8Width
        val finalHeight = vp8xHeight ?: vp8lHeight ?: vp8Height
        if (finalWidth == null || finalHeight == null || finalWidth <= 0 || finalHeight <= 0) {
            return Result.failure(IllegalArgumentException("WebP does not contain valid image dimensions."))
        }

        return Result.success(
            WebPInfo(
                width = finalWidth,
                height = finalHeight,
                hasVp8x = hasVp8x,
                vp8xHasAnimation = vp8xHasAnimation,
                hasAnimChunk = hasAnimChunk,
                frameDurationsMs = frameDurationsMs
            )
        )
    }

    private data class Mp4ScanState(
        var hasFtyp: Boolean = false,
        var ftypMajorBrand: String? = null,
        var hasMoov: Boolean = false,
        var hasEditList: Boolean = false,
        var mvhdDurationMs: Long? = null,
        var maxMdhdDurationMs: Long? = null
    )

    private fun validateM4aBytes(bytes: ByteArray, maxDurationMs: Long): String? {
        if (bytes.size < 8) {
            return "Truncated M4A/MP4 file (${bytes.size} bytes)."
        }
        val state = Mp4ScanState()
        val scanError = scanMp4Boxes(bytes, 0, bytes.size, depth = 0, state = state)
        if (scanError != null) {
            return scanError
        }
        if (!state.hasFtyp) {
            return "M4A file is missing required 'ftyp' box."
        }
        if (state.ftypMajorBrand != "M4A ") {
            return "M4A ftyp major_brand must be 'M4A ' for WhatsApp compatibility (actual: '${state.ftypMajorBrand ?: "unknown"}')."
        }
        if (state.hasEditList) {
            return "M4A file contains forbidden edit list ('edts'/'elst') box."
        }
        if (!state.hasMoov) {
            return "M4A file is missing required 'moov' box."
        }
        val durationMs = state.mvhdDurationMs?.takeIf { it > 0L } ?: state.maxMdhdDurationMs
        if (durationMs == null) {
            return "M4A file is missing readable duration metadata ('mvhd'/'mdhd')."
        }
        if (durationMs <= 0L) {
            return "M4A audio duration must be > 0ms (actual: ${durationMs}ms)."
        }
        if (durationMs > maxDurationMs) {
            return "M4A audio duration exceeds ${maxDurationMs}ms (actual: ${durationMs}ms)."
        }
        return null
    }

    private fun scanMp4Boxes(
        bytes: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        state: Mp4ScanState
    ): String? {
        if (depth > 8) {
            return "M4A container nesting exceeds safe depth limit."
        }
        var offset = start
        while (offset < end) {
            if (offset + 8 > end) {
                return "Truncated MP4 box header at offset $offset."
            }
            val size32 = readU32BE(bytes, offset) ?: return "Corrupt MP4 box size at offset $offset."
            val type = readAscii4(bytes, offset + 4) ?: return "Corrupt MP4 box type at offset $offset."
            val headerSize: Long
            val boxSize: Long
            when (size32) {
                0L -> {
                    headerSize = 8L
                    boxSize = (end - offset).toLong()
                }
                1L -> {
                    headerSize = 16L
                    if (offset + 16 > end) {
                        return "Truncated 64-bit MP4 box header for '$type'."
                    }
                    val largeSize = readU64BE(bytes, offset + 8)
                        ?: return "Corrupt 64-bit MP4 box size for '$type'."
                    if (largeSize < headerSize) {
                        return "Invalid 64-bit MP4 box size for '$type'."
                    }
                    boxSize = largeSize
                }
                else -> {
                    headerSize = 8L
                    if (size32 < headerSize) {
                        return "Invalid MP4 box size ($size32) for '$type'."
                    }
                    boxSize = size32
                }
            }
            val boxEndLong = offset.toLong() + boxSize
            if (boxEndLong > end.toLong()) {
                return "Truncated MP4 '$type' box (declared $boxSize bytes at offset $offset)."
            }
            val payloadStart = (offset.toLong() + headerSize).toInt()
            val payloadEnd = boxEndLong.toInt()
            val payloadSize = payloadEnd - payloadStart

            when (type) {
                "ftyp" -> {
                    if (payloadSize < 8) {
                        return "Invalid 'ftyp' box size ($payloadSize bytes)."
                    }
                    state.hasFtyp = true
                    state.ftypMajorBrand = readAscii4(bytes, payloadStart)
                }
                "edts", "elst" -> {
                    state.hasEditList = true
                }
                "moov" -> {
                    state.hasMoov = true
                    scanMp4Boxes(bytes, payloadStart, payloadEnd, depth + 1, state)
                        ?.let { return it }
                }
                "mvhd" -> {
                    val durMs = parseMp4HeaderDurationMs(bytes, payloadStart, payloadSize, isMvhd = true)
                        ?: return "Corrupt 'mvhd' duration box."
                    state.mvhdDurationMs = durMs
                }
                "mdhd" -> {
                    val durMs = parseMp4HeaderDurationMs(bytes, payloadStart, payloadSize, isMvhd = false)
                        ?: return "Corrupt 'mdhd' duration box."
                    val currentMax = state.maxMdhdDurationMs ?: 0L
                    if (durMs > currentMax) {
                        state.maxMdhdDurationMs = durMs
                    }
                }
                "meta" -> {
                    val childStart = resolveMetaChildStart(bytes, payloadStart, payloadEnd)
                    if (childStart != null) {
                        scanMp4Boxes(bytes, childStart, payloadEnd, depth + 1, state)
                            ?.let { return it }
                    }
                }
                in MP4_CONTAINER_BOXES -> {
                    scanMp4Boxes(bytes, payloadStart, payloadEnd, depth + 1, state)
                        ?.let { return it }
                }
            }
            offset = payloadEnd
        }
        return null
    }

    /**
     * Android `MediaMuxer` emits QuickTime-style headerless `meta` atoms (`'meta' + childBox...`)
     * without the 4-byte ISO BMFF FullBox `version+flags` header. Detect headerless `meta`
     * safely by verifying whether `payloadStart` already begins with a valid known child box;
     * otherwise skip the 4-byte FullBox header when enough bytes remain.
     */
    private fun resolveMetaChildStart(bytes: ByteArray, payloadStart: Int, payloadEnd: Int): Int? {
        val payloadSize = payloadEnd - payloadStart
        if (payloadSize < 8) return null
        val firstSize32 = readU32BE(bytes, payloadStart)
        val firstType = readAscii4(bytes, payloadStart + 4)
        val isHeaderlessChild = firstSize32 != null &&
            firstType != null &&
            firstType in META_CHILD_BOX_TYPES &&
            when (firstSize32) {
                0L -> false
                1L -> {
                    if (payloadStart + 16 <= payloadEnd) {
                        val largeSize = readU64BE(bytes, payloadStart + 8)
                        largeSize != null && largeSize >= 16L && payloadStart.toLong() + largeSize <= payloadEnd.toLong()
                    } else {
                        false
                    }
                }
                else -> firstSize32 >= 8L && payloadStart.toLong() + firstSize32 <= payloadEnd.toLong()
            }
        return when {
            isHeaderlessChild -> payloadStart
            payloadSize >= 12 -> payloadStart + 4
            else -> null
        }
    }

    private fun parseMp4HeaderDurationMs(
        bytes: ByteArray,
        payloadStart: Int,
        payloadSize: Int,
        isMvhd: Boolean
    ): Long? {
        if (payloadSize < 4) return null
        val version = bytes[payloadStart].toInt() and 0xFF
        val timescale: Long
        val duration: Long
        when (version) {
            0 -> {
                if (payloadSize < 20) return null
                timescale = readU32BE(bytes, payloadStart + 12) ?: return null
                duration = readU32BE(bytes, payloadStart + 16) ?: return null
            }
            1 -> {
                if (payloadSize < 32) return null
                timescale = readU32BE(bytes, payloadStart + 20) ?: return null
                val rawDur = readU64BE(bytes, payloadStart + 24) ?: return null
                if (rawDur < 0L) return null
                duration = rawDur
            }
            else -> return if (isMvhd) null else 0L
        }
        if (timescale <= 0L) return null
        return safeScaleToMillis(duration, timescale)
    }

    private fun validateOggOpusBytes(bytes: ByteArray, maxDurationMs: Long): String? {
        if (bytes.size < 27) {
            return "Truncated Ogg/Opus file (${bytes.size} bytes)."
        }
        var offset = 0
        var pageIndex = 0
        var expectedSerial: Long? = null
        var expectedSeq: Long? = null
        var hasOpusHead = false
        var preSkip = 0
        var lastGranule: Long? = null

        while (offset < bytes.size) {
            if (offset + 27 > bytes.size) {
                return "Truncated Ogg page header at offset $offset."
            }
            if (readAscii4(bytes, offset) != "OggS") {
                return "Missing 'OggS' capture pattern at offset $offset."
            }
            val version = bytes[offset + 4].toInt() and 0xFF
            if (version != 0) {
                return "Unsupported Ogg stream structure version ($version)."
            }
            val granule = readU64LE(bytes, offset + 6)
                ?: return "Corrupt Ogg granule position at offset $offset."
            val serial = readU32LE(bytes, offset + 14)
                ?: return "Corrupt Ogg bitstream serial at offset $offset."
            val pageSeq = readU32LE(bytes, offset + 18)
                ?: return "Corrupt Ogg page sequence number at offset $offset."
            val pageSegments = bytes[offset + 26].toInt() and 0xFF
            val segTableStart = offset + 27
            val bodyStart = segTableStart + pageSegments
            if (bodyStart > bytes.size) {
                return "Truncated Ogg segment table at offset $offset."
            }
            var bodySize = 0
            for (i in 0 until pageSegments) {
                bodySize += bytes[segTableStart + i].toInt() and 0xFF
            }
            val pageEnd = bodyStart + bodySize
            if (pageEnd > bytes.size) {
                return "Truncated Ogg page payload at offset $offset."
            }

            if (pageIndex == 0) {
                expectedSerial = serial
                expectedSeq = pageSeq
                if (bodySize < 19 || !matchesAscii(bytes, bodyStart, "OpusHead")) {
                    return "First Ogg page must contain a valid 'OpusHead' header."
                }
                val opusVersion = bytes[bodyStart + 8].toInt() and 0xFF
                val channelCount = bytes[bodyStart + 9].toInt() and 0xFF
                if (opusVersion != 1 || channelCount < 1) {
                    return "Invalid OpusHead metadata (version=$opusVersion, channels=$channelCount)."
                }
                preSkip = readU16LE(bytes, bodyStart + 10)
                    ?: return "Corrupt OpusHead pre-skip."
                hasOpusHead = true
            } else {
                if (serial != expectedSerial) {
                    return "Ogg/Opus must be a single logical bitstream (serial mismatch at page $pageIndex)."
                }
                if (pageSeq != expectedSeq) {
                    return "Ogg/Opus page sequence gap detected (expected $expectedSeq, actual $pageSeq)."
                }
            }

            if (granule != -1L) {
                if (granule < -1L) {
                    return "Corrupt negative Ogg/Opus granule position ($granule) at page $pageIndex."
                }
                val prev = lastGranule
                if (prev != null && granule < prev) {
                    return "Ogg/Opus granule positions must be non-decreasing (found $granule after $prev)."
                }
                lastGranule = granule
            }

            expectedSeq = pageSeq + 1L
            pageIndex++
            offset = pageEnd
        }

        if (!hasOpusHead) {
            return "Ogg file is missing 'OpusHead' header."
        }
        val finalGranule = lastGranule
            ?: return "Ogg/Opus file has no finalized audio granule position."
        val audioSamples = finalGranule - preSkip.toLong()
        if (audioSamples <= 0L) {
            return "Ogg/Opus audio duration must be > 0ms."
        }
        val durationMs = safeScaleToMillis(audioSamples, 48_000L)
        if (durationMs <= 0L) {
            return "Ogg/Opus audio duration must be > 0ms."
        }
        if (durationMs > maxDurationMs) {
            return "Ogg/Opus audio duration exceeds ${maxDurationMs}ms (actual: ${durationMs}ms)."
        }
        return null
    }

    private fun validateOptionalUrl(
        rawUrl: String,
        fieldName: String,
        requiredDomain: String?
    ): String? {
        if (rawUrl.isBlank()) return null
        val trimmed = rawUrl.trim()
        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return "$fieldName is not a valid URL: '${trimmed}'."
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT)
        if (scheme != "https" && scheme != "http") {
            return "$fieldName must use http or https scheme."
        }
        if (host.isNullOrBlank() || !host.contains('.')) {
            return "$fieldName must include a valid domain name."
        }
        if (requiredDomain != null) {
            val matches = host == requiredDomain || host.endsWith(".$requiredDomain")
            if (!matches) {
                return "$fieldName must point to domain '$requiredDomain' (actual host: '$host')."
            }
        }
        return null
    }

    internal fun isValidIdentifier(identifier: String): Boolean {
        if (identifier.isBlank() || identifier.length > MAX_METADATA_LENGTH) return false
        if (identifier == "." || identifier == ".." || identifier.contains("..")) return false
        return IDENTIFIER_REGEX.matches(identifier)
    }

    internal fun isValidEmoji(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val codePoints = trimmed.codePoints().toArray()
        if (codePoints.isEmpty()) return false
        val hasKeycap = codePoints.any { it == 0x20E3 }
        var hasPictograph = false

        for (cp in codePoints) {
            when {
                isEmojiBaseCodePoint(cp) -> hasPictograph = true
                cp == 0x200D || cp == 0xFE0E || cp == 0xFE0F || cp == 0x20E3 -> {
                    if (cp == 0x20E3) hasPictograph = true
                }
                cp in 0x1F3FB..0x1F3FF -> Unit // skin tone modifier
                cp in 0xE0020..0xE007F -> Unit // subdivision tag sequence
                hasKeycap && (cp in '0'.code..'9'.code || cp == '#'.code || cp == '*'.code) -> Unit
                else -> return false
            }
        }
        return hasPictograph
    }

    private fun isEmojiBaseCodePoint(cp: Int): Boolean {
        return cp in 0x1F000..0x1FAFF ||
            cp in 0x2600..0x27BF ||
            cp in 0x2300..0x23FF ||
            cp in 0x2B00..0x2BFF ||
            cp in 0x2190..0x21FF ||
            cp in 0x25A0..0x25FF ||
            cp in 0x203C..0x2049 ||
            cp in 0x2934..0x2935 ||
            cp in 0x3030..0x303D ||
            cp == 0x3297 ||
            cp == 0x3299 ||
            cp == 0x00A9 ||
            cp == 0x00AE ||
            cp == 0x2122
    }

    private fun safeScaleToMillis(value: Long, timescale: Long): Long {
        if (timescale <= 0L || value < 0L) return 0L
        val seconds = value / timescale
        val remainder = value % timescale
        val millisFromSeconds = if (seconds > Long.MAX_VALUE / 1000L) {
            return Long.MAX_VALUE
        } else {
            seconds * 1000L
        }
        val millisFromRemainder = ((remainder.toDouble() * 1000.0) / timescale.toDouble()).toLong()
        return millisFromSeconds + millisFromRemainder
    }

    private fun isRiffWebPHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            readAscii4(bytes, 0) == "RIFF" &&
            readAscii4(bytes, 8) == "WEBP"
    }

    private fun startsWithBytes(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, expected: String): Boolean {
        if (offset < 0 || offset + expected.length > bytes.size) return false
        for (i in expected.indices) {
            if ((bytes[offset + i].toInt() and 0xFF) != expected[i].code) return false
        }
        return true
    }

    private fun readAscii4(bytes: ByteArray, offset: Int): String? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        val chars = CharArray(4) { i -> (bytes[offset + i].toInt() and 0xFF).toChar() }
        return String(chars)
    }

    private fun readU16LE(bytes: ByteArray, offset: Int): Int? {
        if (offset < 0 || offset + 2 > bytes.size) return null
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readU24LE(bytes: ByteArray, offset: Int): Int? {
        if (offset < 0 || offset + 3 > bytes.size) return null
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
    }

    private fun readU32LE(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun readU64LE(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 8 > bytes.size) return null
        var result = 0L
        for (i in 0 until 8) {
            result = result or ((bytes[offset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return result
    }

    private fun readU32BE(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)
    }

    private fun readU64BE(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 8 > bytes.size) return null
        var result = 0L
        for (i in 0 until 8) {
            result = (result shl 8) or (bytes[offset + i].toLong() and 0xFFL)
        }
        return result
    }
}
