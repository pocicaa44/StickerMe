package com.example.stickerme.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import com.example.stickerme.BuildConfig
import com.example.stickerme.native.StickerCoreBridge
import com.example.stickerme.utils.WhatsAppExportValidator
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import java.io.File
import java.io.InputStream
import java.util.Locale

enum class PackNameError {
    EMPTY,
    TOO_LONG,
    CONTROL_CHARS
}

@Immutable
data class StickerItem(
    val id: String,
    val filePath: String, // absolute path to pure silent .webp file
    val emojis: List<String> = listOf("🙂"),
    val isAnimated: Boolean = false,
    val audioPath: String? = null, // optional sidecar .opus/.m4a (NEVER == filePath)
    val audioDurationMs: Long = 0L,
    val hasAudio: Boolean = false
)

@Immutable
data class StickerPack(
    val identifier: String,
    val name: String,
    val publisher: String,
    val trayImageFile: String, // absolute path to tray icon (files/packs/<safeId>/tray.<ext>)
    val stickers: List<StickerItem> = emptyList(),
    val androidPlayStoreLink: String = "",
    val iosAppStoreLink: String = "",
    val imageDataVersion: Long = 1L,
    val animated: Boolean = false,
    val publisherEmail: String = "",
    val publisherWebsite: String = "",
    val privacyPolicyWebsite: String = "",
    val licenseAgreementWebsite: String = "",
    val updatedAtMs: Long = 0L
) {
    val isEffectivelyAnimated: Boolean
        get() = stickers.any { it.isAnimated }

    val isMixedPack: Boolean
        get() = stickers.any { it.isAnimated } && stickers.any { !it.isAnimated }
}

private data class StickerItemDto(
    val id: String? = null,
    val filePath: String? = null,
    val emojis: List<String>? = null,
    val isAnimated: Boolean? = null,
    val audioPath: String? = null,
    val audioDurationMs: Long? = null,
    val hasAudio: Boolean? = null
)

private data class StickerPackDto(
    val identifier: String? = null,
    val name: String? = null,
    val publisher: String? = null,
    val trayImageFile: String? = null,
    val stickers: List<StickerItemDto>? = null,
    val androidPlayStoreLink: String? = null,
    val iosAppStoreLink: String? = null,
    val imageDataVersion: Long? = null,
    val animated: Boolean? = null,
    val publisherEmail: String? = null,
    val publisherWebsite: String? = null,
    val privacyPolicyWebsite: String? = null,
    val licenseAgreementWebsite: String? = null,
    val updatedAtMs: Long? = null
)

class StickerRepository(
    private val context: Context,
    private val staticToAnimatedConverter: (source: File, target: File) -> Result<Unit> =
        ::defaultStaticToAnimatedConvert
) {
    private val gson = Gson()
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    var lastLoadError: String? = null
        private set

    fun getStickerPacksResult(): Result<List<StickerPack>> = synchronized(STORAGE_LOCK) {
        val rawJson = prefs.getString(KEY_STICKER_PACKS_JSON, null)
        if (rawJson.isNullOrBlank()) {
            lastLoadError = null
            return Result.success(emptyList())
        }
        return try {
            val dtoType = object : TypeToken<List<StickerPackDto>>() {}.type
            val dtos: List<StickerPackDto>? = gson.fromJson(rawJson, dtoType)
            val normalized = dtos.orEmpty().mapNotNull { normalizePack(it) }
            lastLoadError = null
            Result.success(normalized)
        } catch (e: JsonSyntaxException) {
            val msg = "Failed to parse persisted sticker packs JSON: ${e.message}"
            Log.e(TAG, msg, e)
            lastLoadError = msg
            Result.failure(e)
        } catch (e: Exception) {
            val msg = "Unexpected error reading sticker packs: ${e.message}"
            Log.e(TAG, msg, e)
            lastLoadError = msg
            Result.failure(e)
        }
    }

    fun getStickerPacks(): List<StickerPack> {
        return getStickerPacksResult().getOrElse { emptyList() }
    }

    fun getPackById(packId: String): StickerPack? = synchronized(STORAGE_LOCK) {
        return getStickerPacks().firstOrNull { it.identifier == packId }?.deepCopy()
    }

    fun saveStickerPacksResult(packs: List<StickerPack>): Result<Unit> = synchronized(STORAGE_LOCK) {
        return persistPacksLocked(packs)
    }

    fun saveStickerPacks(packs: List<StickerPack>) {
        saveStickerPacksResult(packs).onFailure { e ->
            Log.e(TAG, "saveStickerPacks failed: ${e.message}", e)
        }
    }

    fun createPack(
        name: String,
        publisher: String,
        trayImageFile: String = "",
        animated: Boolean = false
    ): Result<StickerPack> = synchronized(STORAGE_LOCK) {
        val trimmedName = name.trim()
        val trimmedPublisher = publisher.trim()
        validatePackName(name)?.let { error ->
            return Result.failure(IllegalArgumentException(error))
        }
        if (trimmedPublisher.isEmpty() || trimmedPublisher.length > MAX_METADATA_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Publisher name must be 1..$MAX_METADATA_LENGTH characters.")
            )
        }

        val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
        val existingIds = packs.map { it.identifier }.toSet()
        val baseId = sanitizePackIdentifier(trimmedName)
        val identifier = generateUniqueIdentifier(baseId, existingIds)

        // Ensure pack-scoped directory tree exists upfront.
        getStickersDir(identifier)
        getAudioDir(identifier)

        val newPack = StickerPack(
            identifier = identifier,
            name = trimmedName,
            publisher = trimmedPublisher,
            trayImageFile = trayImageFile,
            stickers = emptyList(),
            imageDataVersion = 1L,
            animated = animated,
            updatedAtMs = System.currentTimeMillis()
        )
        packs.add(newPack)
        return persistPacksLocked(packs).map { newPack.deepCopy() }
    }

    fun addStickerPack(pack: StickerPack): Result<StickerPack> = synchronized(STORAGE_LOCK) {
        if (!isValidPackIdentifier(pack.identifier)) {
            return Result.failure(
                IllegalArgumentException("Invalid pack identifier '${pack.identifier}'.")
            )
        }
        validatePackName(pack.name)?.let { error ->
            return Result.failure(IllegalArgumentException(error))
        }
        if (pack.publisher.isBlank() || pack.publisher.length > MAX_METADATA_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Publisher name must be 1..$MAX_METADATA_LENGTH characters.")
            )
        }
        val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
        if (packs.any { it.identifier == pack.identifier }) {
            return Result.failure(
                IllegalArgumentException("Pack with identifier '${pack.identifier}' already exists.")
            )
        }
        val syncedAnimated = if (pack.stickers.isNotEmpty()) {
            pack.stickers.any { it.isAnimated }
        } else {
            pack.animated
        }
        val copy = pack.deepCopy().copy(
            name = pack.name.trim(),
            publisher = pack.publisher.trim(),
            animated = syncedAnimated
        )
        packs.add(copy)
        return persistPacksLocked(packs).map { copy.deepCopy() }
    }

    fun renamePack(packId: String, newName: String): Result<StickerPack> {
        val renamed = synchronized(STORAGE_LOCK) {
            validatePackName(newName)?.let { error ->
                return Result.failure(IllegalArgumentException(error))
            }
            val trimmedName = newName.trim()
            val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
            val index = packs.indexOfFirst { it.identifier == packId }
            if (index == -1) {
                return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
            }
            val existing = packs[index]
            if (existing.name == trimmedName) {
                return Result.success(existing.deepCopy())
            }
            // Keep identifier and filesDir/packs/<safeId>/ strictly immutable for WhatsApp identity.
            val updatedPack = existing.copy(
                name = trimmedName,
                imageDataVersion = existing.imageDataVersion + 1L,
                updatedAtMs = System.currentTimeMillis()
            )
            packs[index] = updatedPack
            val persistResult = persistPacksLocked(packs)
            if (persistResult.isFailure) {
                return Result.failure(persistResult.exceptionOrNull()!!)
            }
            updatedPack.deepCopy()
        }
        notifyMetadataChanged(packId)
        return Result.success(renamed)
    }

    fun addStickerToPack(
        packId: String,
        item: StickerItem,
        trayImagePath: String? = null
    ): Result<StickerPack> = synchronized(STORAGE_LOCK) {
        val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
        val index = packs.indexOfFirst { it.identifier == packId }
        if (index == -1) {
            return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
        }
        val current = packs[index]
        if (current.stickers.size >= MAX_STICKERS_PER_PACK) {
            return Result.failure(
                IllegalStateException(
                    "Pack already has maximum $MAX_STICKERS_PER_PACK stickers " +
                        "(pack sudah mencapai batas maksimal $MAX_STICKERS_PER_PACK stiker)."
                )
            )
        }
        if (current.stickers.any { it.id == item.id }) {
            return Result.failure(
                IllegalArgumentException("Sticker with id '${item.id}' already exists in pack '$packId'.")
            )
        }
        validateStickerItem(item).onFailure { return Result.failure(it) }

        val normalizedItem = item.copy(emojis = normalizeEmojis(item.emojis))
        val updatedTray = if (trayImagePath != null) {
            if (trayImagePath.isBlank()) {
                return Result.failure(IllegalArgumentException("Tray image path cannot be blank."))
            }
            trayImagePath
        } else {
            current.trayImageFile
        }

        val updatedStickers = current.stickers + normalizedItem
        val updatedPack = current.copy(
            trayImageFile = updatedTray,
            stickers = updatedStickers,
            animated = updatedStickers.any { it.isAnimated },
            imageDataVersion = current.imageDataVersion + 1L,
            updatedAtMs = System.currentTimeMillis()
        )
        packs[index] = updatedPack
        return persistPacksLocked(packs).map { updatedPack.deepCopy() }
    }

    fun updateSticker(packId: String, updatedItem: StickerItem): Result<StickerPack> {
        var oldItemRef: StickerItem? = null
        var normalizedItemRef: StickerItem? = null
        val updatedPackResult = synchronized(STORAGE_LOCK) {
            val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
            val packIndex = packs.indexOfFirst { it.identifier == packId }
            if (packIndex == -1) {
                return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
            }
            val current = packs[packIndex]
            val stickerIndex = current.stickers.indexOfFirst { it.id == updatedItem.id }
            if (stickerIndex == -1) {
                return Result.failure(
                    NoSuchElementException("Sticker '${updatedItem.id}' not found in pack '$packId'.")
                )
            }
            validateStickerItem(updatedItem).onFailure { return Result.failure(it) }

            val oldItem = current.stickers[stickerIndex]
            val normalizedItem = updatedItem.copy(emojis = normalizeEmojis(updatedItem.emojis))
            val updatedStickers = current.stickers.toMutableList().apply {
                set(stickerIndex, normalizedItem)
            }.toList()
            val updatedPack = current.copy(
                stickers = updatedStickers,
                animated = updatedStickers.any { it.isAnimated },
                imageDataVersion = current.imageDataVersion + 1L,
                updatedAtMs = System.currentTimeMillis()
            )
            packs[packIndex] = updatedPack
            val persistResult = persistPacksLocked(packs)
            if (persistResult.isFailure) {
                return Result.failure(persistResult.exceptionOrNull()!!)
            }

            // Clean up replaced files only after metadata commit succeeds.
            if (oldItem.filePath != normalizedItem.filePath) {
                deleteManagedFileIfUnused(oldItem.filePath, packs)
            }
            if (!oldItem.audioPath.isNullOrBlank() && oldItem.audioPath != normalizedItem.audioPath) {
                deleteManagedFileIfUnused(oldItem.audioPath, packs)
            }
            oldItemRef = oldItem
            normalizedItemRef = normalizedItem
            Result.success(updatedPack.deepCopy())
        }

        val updatedPack = updatedPackResult.getOrNull() ?: return updatedPackResult
        synchronized(WA_CACHE_LOCK) {
            if (!updatedPack.isEffectivelyAnimated) {
                clearWaAnimCacheLocked(packId)
            } else {
                oldItemRef?.let { removeWaAnimCacheEntryLocked(packId, it.filePath) }
                normalizedItemRef?.let { removeWaAnimCacheEntryLocked(packId, it.filePath) }
            }
        }
        return updatedPackResult
    }

    fun deleteSticker(packId: String, stickerId: String): Result<StickerPack> {
        var removedRef: StickerItem? = null
        val updatedPackResult = synchronized(STORAGE_LOCK) {
            val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
            val packIndex = packs.indexOfFirst { it.identifier == packId }
            if (packIndex == -1) {
                return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
            }
            val current = packs[packIndex]
            val removed = current.stickers.firstOrNull { it.id == stickerId }
                ?: return Result.failure(
                    NoSuchElementException("Sticker '$stickerId' not found in pack '$packId'.")
                )

            val updatedStickers = current.stickers.filterNot { it.id == stickerId }
            val updatedPack = current.copy(
                stickers = updatedStickers,
                animated = updatedStickers.any { it.isAnimated },
                imageDataVersion = current.imageDataVersion + 1L,
                updatedAtMs = System.currentTimeMillis()
            )
            packs[packIndex] = updatedPack
            val persistResult = persistPacksLocked(packs)
            if (persistResult.isFailure) {
                return Result.failure(persistResult.exceptionOrNull()!!)
            }

            deleteManagedFileIfUnused(removed.filePath, packs)
            if (!removed.audioPath.isNullOrBlank()) {
                deleteManagedFileIfUnused(removed.audioPath, packs)
            }
            removedRef = removed
            Result.success(updatedPack.deepCopy())
        }

        val updatedPack = updatedPackResult.getOrNull() ?: return updatedPackResult
        synchronized(WA_CACHE_LOCK) {
            if (!updatedPack.isEffectivelyAnimated) {
                clearWaAnimCacheLocked(packId)
            } else {
                removedRef?.let { removeWaAnimCacheEntryLocked(packId, it.filePath) }
            }
        }
        return updatedPackResult
    }

    fun deletePack(packId: String): Result<Unit> = synchronized(STORAGE_LOCK) {
        val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
        val removed = packs.firstOrNull { it.identifier == packId }
        packs.removeAll { it.identifier == packId }
        val persistResult = persistPacksLocked(packs)
        if (persistResult.isFailure) {
            return persistResult
        }

        if (removed != null) {
            try {
                val packDir = resolvePackDirWithoutCreate(packId)
                if (packDir != null && packDir.exists()) {
                    val deleted = packDir.deleteRecursively()
                    if (!deleted) {
                        Log.w(TAG, "Failed to recursively delete pack dir: ${packDir.absolutePath}")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting pack directory for '$packId': ${e.message}", e)
            }
        }
        return Result.success(Unit)
    }

    fun deleteStickerPack(identifier: String) {
        deletePack(identifier).onFailure { e ->
            Log.e(TAG, "deleteStickerPack('$identifier') failed: ${e.message}", e)
        }
    }

    fun updateTrayImage(packId: String, trayPath: String): Result<StickerPack> =
        synchronized(STORAGE_LOCK) {
            if (trayPath.isBlank()) {
                return Result.failure(IllegalArgumentException("Tray image path cannot be blank."))
            }
            val trayFile = File(trayPath)
            if (!trayFile.exists() || !trayFile.isFile || trayFile.length() <= 0L) {
                return Result.failure(
                    IllegalArgumentException("Tray image file missing or empty at '$trayPath'.")
                )
            }
            val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
            val index = packs.indexOfFirst { it.identifier == packId }
            if (index == -1) {
                return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
            }
            val current = packs[index]
            val oldTray = current.trayImageFile
            val updatedPack = current.copy(
                trayImageFile = trayPath,
                imageDataVersion = current.imageDataVersion + 1L
            )
            packs[index] = updatedPack
            val persistResult = persistPacksLocked(packs)
            if (persistResult.isFailure) {
                return Result.failure(persistResult.exceptionOrNull()!!)
            }
            if (oldTray.isNotBlank() && oldTray != trayPath) {
                deleteManagedFileIfUnused(oldTray, packs)
            }
            return Result.success(updatedPack.deepCopy())
        }

    fun updateStickerPack(pack: StickerPack): Result<StickerPack> {
        val result = synchronized(STORAGE_LOCK) {
            validatePackName(pack.name)?.let { error ->
                return Result.failure(IllegalArgumentException(error))
            }
            val packs = loadMutablePacksLocked().getOrElse { return Result.failure(it) }
            val index = packs.indexOfFirst { it.identifier == pack.identifier }
            if (index == -1) {
                return Result.failure(
                    NoSuchElementException("Sticker pack '${pack.identifier}' not found.")
                )
            }
            val existing = packs[index]
            val normalizedStickers = pack.stickers.map { it.copy(emojis = normalizeEmojis(it.emojis)) }
            val syncedAnimated = if (normalizedStickers.isNotEmpty()) {
                normalizedStickers.any { it.isAnimated }
            } else {
                pack.animated
            }
            val normalized = pack.deepCopy().copy(
                name = pack.name.trim(),
                publisher = pack.publisher.trim(),
                stickers = normalizedStickers,
                animated = syncedAnimated
            )
            val baseVersion = maxOf(existing.imageDataVersion, normalized.imageDataVersion)
            val changed = normalized.copy(
                imageDataVersion = existing.imageDataVersion,
                updatedAtMs = existing.updatedAtMs
            ) != existing
            val updatedPack = normalized.copy(
                imageDataVersion = if (changed) baseVersion + 1L else baseVersion,
                updatedAtMs = if (changed) System.currentTimeMillis() else existing.updatedAtMs
            )
            packs[index] = updatedPack
            persistPacksLocked(packs).map { updatedPack.deepCopy() }
        }
        val updatedPack = result.getOrNull() ?: return result
        synchronized(WA_CACHE_LOCK) {
            val packDir = resolvePackDirWithoutCreate(updatedPack.identifier)
            if (packDir != null) {
                if (!updatedPack.isEffectivelyAnimated) {
                    clearWaAnimCacheLocked(updatedPack.identifier)
                } else {
                    cleanupOrphanedWaAnimCacheLocked(packDir, updatedPack)
                }
            }
        }
        return result
    }

    fun getPacksRootDir(): File {
        val dir = File(context.filesDir, PACKS_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Unable to create packs root dir: ${dir.absolutePath}")
        }
        return dir
    }

    fun getPackDir(packId: String): File {
        val dir = resolvePackDirWithoutCreate(packId)
            ?: throw IllegalArgumentException("Invalid pack identifier for directory resolution: '$packId'")
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Unable to create pack dir: ${dir.absolutePath}")
        }
        return dir
    }

    fun getStickersDir(packId: String): File {
        val dir = File(getPackDir(packId), STICKERS_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Unable to create stickers dir: ${dir.absolutePath}")
        }
        return dir
    }

    fun getAudioDir(packId: String): File {
        val dir = File(getPackDir(packId), AUDIO_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Unable to create audio dir: ${dir.absolutePath}")
        }
        return dir
    }

    fun getTrayFilePath(packId: String, ext: String = "webp"): String {
        val normalizedExt = ext.trim().trimStart('.').lowercase(Locale.ROOT)
        val safeExt = if (normalizedExt in ALLOWED_TRAY_EXTENSIONS) normalizedExt else "webp"
        return File(getPackDir(packId), "tray.$safeExt").absolutePath
    }

    fun allocateStickerFile(packId: String, stickerId: String): File {
        val safeStem = safeFileStem(stickerId)
        return File(getStickersDir(packId), "$safeStem.webp")
    }

    fun allocateAudioFile(packId: String, stickerId: String, ext: String = "m4a"): File {
        val normalizedExt = ext.trim().trimStart('.').lowercase(Locale.ROOT)
        require(normalizedExt in ALLOWED_AUDIO_EXTENSIONS) {
            "Unsupported audio extension '$ext'. Allowed: ${ALLOWED_AUDIO_EXTENSIONS.joinToString()}"
        }
        val safeStem = safeFileStem(stickerId)
        return File(getAudioDir(packId), "$safeStem.$normalizedExt")
    }

    fun getFontsDir(): File {
        val dir = File(context.filesDir, FONTS_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Unable to create fonts dir: ${dir.absolutePath}")
        }
        return dir
    }

    fun getCustomFonts(): List<File> {
        return getFontsDir()
            .listFiles()
            ?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in ALLOWED_FONT_EXTENSIONS }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            ?: emptyList()
    }

    fun saveImportedFont(fileName: String, inputStream: InputStream): Result<File> {
        val trimmed = fileName.trim()
        val ext = trimmed.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in ALLOWED_FONT_EXTENSIONS) {
            return Result.failure(
                IllegalArgumentException("Only .ttf and .otf font files are supported.")
            )
        }
        val baseName = safeFileStem(trimmed.substringBeforeLast('.', "custom_font"))
        val fontsDir = getFontsDir()
        var target = File(fontsDir, "$baseName.$ext")
        if (target.exists()) {
            target = File(fontsDir, "${baseName}_${System.currentTimeMillis()}.$ext")
        }
        val tempFile = File(fontsDir, "${target.name}.tmp")
        return try {
            inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            if (tempFile.length() <= 0L) {
                tempFile.delete()
                return Result.failure(IllegalArgumentException("Imported font file is empty."))
            }
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            Result.success(target)
        } catch (e: Exception) {
            tempFile.delete()
            Log.e(TAG, "Failed to save imported font '$fileName': ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Ensures every static sticker inside an effectively animated pack has a fresh, valid
     * adapted animated WebP in `filesDir/packs/<safePackId>/wa_anim_cache/`.
     * When the pack is static-only, clears `wa_anim_cache/` to reclaim disk space.
     * Original static sticker files are never modified.
     */
    fun preparePackForWhatsAppExport(packId: String): Result<StickerPack> {
        val pack = getPackById(packId)
            ?: return Result.failure(NoSuchElementException("Sticker pack '$packId' not found."))
        val packDir = resolvePackDirWithoutCreate(packId)
            ?: return Result.failure(IllegalArgumentException("Invalid pack identifier: '$packId'."))

        return synchronized(WA_CACHE_LOCK) {
            if (!pack.isEffectivelyAnimated) {
                clearWaAnimCacheLocked(packId)
                return@synchronized Result.success(pack)
            }
            cleanupOrphanedWaAnimCacheLocked(packDir, pack)
            for (sticker in pack.stickers) {
                if (sticker.isAnimated) continue
                val srcFile = resolveOriginalStickerFileInsidePack(packDir, sticker.filePath)
                    ?: return@synchronized Result.failure(
                        IllegalArgumentException(
                            "File stiker statis '${File(sticker.filePath).name}' tidak ditemukan atau tidak valid."
                        )
                    )
                ensureWaAnimCacheFileLocked(packDir, srcFile).onFailure { err ->
                    return@synchronized Result.failure(err)
                }
            }
            Result.success(pack)
        }
    }

    /**
     * Resolves the exact file WhatsApp should receive for [sticker] inside [pack].
     * For static stickers in an effectively animated/mixed pack, returns the cached adapted
     * animated WebP (running synchronous fallback conversion if missing/stale), and returns
     * `null` rather than ever falling back to a raw static WebP.
     */
    fun getWhatsAppServedStickerFile(pack: StickerPack, sticker: StickerItem): File? {
        val packDir = resolvePackDirWithoutCreate(pack.identifier) ?: return null
        val srcFile = resolveOriginalStickerFileInsidePack(packDir, sticker.filePath) ?: return null
        if (!pack.isEffectivelyAnimated || sticker.isAnimated) {
            return srcFile
        }
        return synchronized(WA_CACHE_LOCK) {
            ensureWaAnimCacheFileLocked(packDir, srcFile)
                .onFailure { e ->
                    Log.e(
                        TAG,
                        "Failed to adapt static sticker '${srcFile.name}' for animated pack '${pack.identifier}': ${e.message}",
                        e
                    )
                }
                .getOrNull()
        }
    }

    /**
     * Resolves a pack asset strictly inside `filesDir/packs/<safePackId>/` with canonical-path
     * traversal protection. Allows only:
     * - the pack's tray icon (`.webp` / `.png`)
     * - a pack sticker file (`.webp`), returning its cached animated adaptation when the pack
     *   is effectively animated/mixed and the sticker is static
     * - a valid audio sidecar (`.opus` / `.m4a`) where `hasAudio == true` and `audioPath != filePath`
     *
     * Never exposes `wa_anim_cache/` directly by URI path.
     */
    fun getStickerAssetFile(packId: String, fileName: String): File? {
        if (!isSafeSingleFileName(fileName)) {
            return null
        }
        val pack = getPackById(packId) ?: return null
        val packDir = resolvePackDirWithoutCreate(packId) ?: return null
        val packDirCanonical = try {
            packDir.canonicalFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to canonicalize pack dir for '$packId': ${e.message}", e)
            return null
        }
        val packPrefix = packDirCanonical.path + File.separator
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)

        if (pack.trayImageFile.isNotBlank() &&
            File(pack.trayImageFile).name == fileName &&
            ext in ALLOWED_TRAY_EXTENSIONS
        ) {
            return resolveCanonicalNonEmptyFileWithPrefix(pack.trayImageFile, packPrefix)
        }

        if (ext == "webp") {
            val sticker = pack.stickers.firstOrNull { File(it.filePath).name == fileName }
                ?: return null
            return getWhatsAppServedStickerFile(pack, sticker)
        }

        if (ext in ALLOWED_AUDIO_EXTENSIONS) {
            val audioPath = pack.stickers
                .firstOrNull {
                    it.hasAudio &&
                        !it.audioPath.isNullOrBlank() &&
                        it.audioPath != it.filePath &&
                        File(it.audioPath).name == fileName
                }
                ?.audioPath
                ?: return null
            return resolveCanonicalNonEmptyFileWithPrefix(audioPath, packPrefix)
        }

        return null
    }

    /**
     * Opt-in cleanup for orphaned root-level `.webp` files in `filesDir` not referenced by any
     * persisted sticker pack. Skips cleanup if the persisted metadata could not be loaded.
     */
    fun cleanupOrphanedLegacyFiles(): Int = synchronized(STORAGE_LOCK) {
        val packs = getStickerPacksResult().getOrElse { return 0 }
        val referencedPaths = buildSet {
            for (pack in packs) {
                if (pack.trayImageFile.isNotBlank()) add(canonicalPathOrNull(pack.trayImageFile))
                for (sticker in pack.stickers) {
                    if (sticker.filePath.isNotBlank()) add(canonicalPathOrNull(sticker.filePath))
                    if (!sticker.audioPath.isNullOrBlank()) add(canonicalPathOrNull(sticker.audioPath))
                }
            }
        }.filterNotNull().toSet()

        val rootFiles = context.filesDir.listFiles() ?: return 0
        var deletedCount = 0
        for (file in rootFiles) {
            if (!file.isFile) continue
            if (file.extension.lowercase(Locale.ROOT) != "webp") continue
            val canonical = canonicalPathOrNull(file.absolutePath) ?: continue
            if (canonical !in referencedPaths) {
                if (file.delete()) {
                    deletedCount++
                } else {
                    Log.w(TAG, "Failed to delete orphaned legacy file: ${file.absolutePath}")
                }
            }
        }
        if (deletedCount > 0) {
            Log.d(TAG, "Cleaned up $deletedCount orphaned legacy .webp file(s).")
        }
        return deletedCount
    }

    private fun loadMutablePacksLocked(): Result<MutableList<StickerPack>> {
        return getStickerPacksResult().map { it.toMutableList() }
    }

    private fun persistPacksLocked(packs: List<StickerPack>): Result<Unit> {
        return try {
            val previousJson = prefs.getString(KEY_STICKER_PACKS_JSON, null)
            val newJson = gson.toJson(packs)
            val editor = prefs.edit().putString(KEY_STICKER_PACKS_JSON, newJson)
            if (!previousJson.isNullOrBlank()) {
                editor.putString(KEY_STICKER_PACKS_JSON_BACKUP, previousJson)
            }
            val committed = editor.commit()
            if (committed) {
                lastLoadError = null
                Result.success(Unit)
            } else {
                val err = IllegalStateException("SharedPreferences commit() returned false.")
                Log.e(TAG, err.message ?: "Failed to commit sticker packs.")
                Result.failure(err)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist sticker packs: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun resolveCanonicalNonEmptyFileWithPrefix(path: String, prefix: String): File? {
        return try {
            val candidateCanonical = File(path).canonicalFile
            if (!candidateCanonical.path.startsWith(prefix)) {
                Log.w(TAG, "Blocked asset access outside pack dir: $path")
                null
            } else if (candidateCanonical.isFile && candidateCanonical.length() > 0L) {
                candidateCanonical
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving sticker asset '$path': ${e.message}", e)
            null
        }
    }

    private fun resolveOriginalStickerFileInsidePack(packDir: File, filePath: String): File? {
        if (filePath.isBlank()) return null
        val packDirCanonical = try {
            packDir.canonicalFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to canonicalize pack dir '${packDir.absolutePath}': ${e.message}", e)
            return null
        }
        val cacheDirCanonical = try {
            File(packDirCanonical, WA_ANIM_CACHE_DIR_NAME).canonicalFile
        } catch (_: Exception) {
            null
        }
        val resolved = resolveCanonicalNonEmptyFileWithPrefix(
            filePath,
            packDirCanonical.path + File.separator
        ) ?: return null
        if (cacheDirCanonical != null &&
            resolved.path.startsWith(cacheDirCanonical.path + File.separator)
        ) {
            Log.w(TAG, "Blocked direct reference to wa_anim_cache file: $filePath")
            return null
        }
        return resolved
    }

    private fun ensureWaAnimCacheFileLocked(packDir: File, srcFile: File): Result<File> {
        val stem = srcFile.nameWithoutExtension
        if (stem.isBlank() ||
            !isSafeSingleFileName("$stem.webp") ||
            !isSafeSingleFileName("$stem.stamp")
        ) {
            return Result.failure(IllegalArgumentException("Invalid sticker file stem '$stem'."))
        }
        val cacheDir = File(packDir, WA_ANIM_CACHE_DIR_NAME)
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            return Result.failure(
                IllegalStateException("Gagal membuat folder cache animasi '${cacheDir.absolutePath}'.")
            )
        }
        val cacheDirCanonical = try {
            cacheDir.canonicalFile
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val cachedWebp = File(cacheDirCanonical, "$stem.webp")
        val stampFile = File(cacheDirCanonical, "$stem.stamp")
        if (cachedWebp.canonicalFile.parentFile != cacheDirCanonical ||
            stampFile.canonicalFile.parentFile != cacheDirCanonical
        ) {
            return Result.failure(IllegalArgumentException("Invalid cache target path for '$stem'."))
        }

        if (isWaAnimCacheFresh(srcFile, cachedWebp, stampFile)) {
            return Result.success(cachedWebp.canonicalFile)
        }

        val tmpWebp = File(cacheDirCanonical, ".${stem}.tmp.webp")
        val tmpStamp = File(cacheDirCanonical, ".${stem}.tmp.stamp")
        tmpWebp.delete()
        tmpStamp.delete()

        val convertResult = try {
            staticToAnimatedConverter(srcFile, tmpWebp)
        } catch (e: Exception) {
            tmpWebp.delete()
            return Result.failure(e)
        }
        if (convertResult.isFailure) {
            tmpWebp.delete()
            return Result.failure(convertResult.exceptionOrNull()!!)
        }

        if (!tmpWebp.isFile ||
            tmpWebp.length() !in 1L..WhatsAppExportValidator.MAX_ANIMATED_WEBP_BYTES.toLong()
        ) {
            tmpWebp.delete()
            return Result.failure(
                IllegalStateException(
                    "Hasil konversi animasi untuk '${srcFile.name}' kosong atau melebihi batas 500 KB."
                )
            )
        }
        val validationError = try {
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                tmpWebp.readBytes(),
                WhatsAppExportValidator.MAX_ANIMATED_WEBP_BYTES
            )
        } catch (e: Exception) {
            tmpWebp.delete()
            return Result.failure(e)
        }
        if (validationError != null) {
            tmpWebp.delete()
            return Result.failure(
                IllegalStateException(
                    "Hasil konversi animasi untuk '${srcFile.name}' tidak valid: $validationError"
                )
            )
        }

        // Remove stale stamp before moving WebP so an interrupted move never matches an old stamp.
        if (stampFile.exists()) {
            stampFile.delete()
        }
        if (!moveFileAtomically(tmpWebp, cachedWebp)) {
            tmpWebp.delete()
            return Result.failure(
                IllegalStateException("Gagal menyimpan cache animasi '${cachedWebp.name}'.")
            )
        }

        return try {
            val expectedStamp = buildWaAnimStamp(srcFile)
            tmpStamp.writeText(expectedStamp, Charsets.UTF_8)
            if (!moveFileAtomically(tmpStamp, stampFile)) {
                tmpStamp.delete()
                stampFile.delete()
                Result.failure(
                    IllegalStateException("Gagal menyimpan stamp cache '${stampFile.name}'.")
                )
            } else {
                Result.success(cachedWebp.canonicalFile)
            }
        } catch (e: Exception) {
            tmpStamp.delete()
            stampFile.delete()
            Result.failure(e)
        }
    }

    private fun isWaAnimCacheFresh(srcFile: File, cachedWebp: File, stampFile: File): Boolean {
        if (!cachedWebp.isFile ||
            cachedWebp.length() !in 1L..WhatsAppExportValidator.MAX_ANIMATED_WEBP_BYTES.toLong() ||
            !stampFile.isFile
        ) {
            return false
        }
        val actualStamp = try {
            stampFile.readText(Charsets.UTF_8).trim()
        } catch (_: Exception) {
            return false
        }
        if (actualStamp != buildWaAnimStamp(srcFile)) {
            return false
        }
        return try {
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                cachedWebp.readBytes(),
                WhatsAppExportValidator.MAX_ANIMATED_WEBP_BYTES
            ) == null
        } catch (_: Exception) {
            false
        }
    }

    private fun buildWaAnimStamp(srcFile: File): String {
        return "${srcFile.length()}:${srcFile.lastModified()}:$WA_ANIM_STAMP_VERSION"
    }

    private fun removeWaAnimCacheEntryLocked(packId: String, stickerFilePath: String) {
        if (stickerFilePath.isBlank()) return
        val packDir = resolvePackDirWithoutCreate(packId) ?: return
        val cacheDir = File(packDir, WA_ANIM_CACHE_DIR_NAME)
        if (!cacheDir.isDirectory) return
        val stem = File(stickerFilePath).nameWithoutExtension
        if (stem.isBlank() ||
            !isSafeSingleFileName("$stem.webp") ||
            !isSafeSingleFileName("$stem.stamp")
        ) {
            return
        }
        File(cacheDir, "$stem.webp").delete()
        File(cacheDir, "$stem.stamp").delete()
        File(cacheDir, ".${stem}.tmp.webp").delete()
        File(cacheDir, ".${stem}.tmp.stamp").delete()
    }

    private fun clearWaAnimCacheLocked(packId: String) {
        val packDir = resolvePackDirWithoutCreate(packId) ?: return
        val cacheDir = File(packDir, WA_ANIM_CACHE_DIR_NAME)
        if (cacheDir.exists() && !cacheDir.deleteRecursively()) {
            Log.w(TAG, "Failed to delete wa_anim_cache dir: ${cacheDir.absolutePath}")
        }
    }

    private fun cleanupOrphanedWaAnimCacheLocked(packDir: File, pack: StickerPack) {
        val cacheDir = File(packDir, WA_ANIM_CACHE_DIR_NAME)
        if (!cacheDir.isDirectory) return
        val expectedStems = pack.stickers
            .filterNot { it.isAnimated }
            .map { File(it.filePath).nameWithoutExtension }
            .toSet()
        cacheDir.listFiles()?.forEach { file ->
            if (!file.isFile) {
                file.deleteRecursively()
                return@forEach
            }
            val name = file.name
            val stem = when {
                name.endsWith(".webp") && !name.startsWith(".") -> name.removeSuffix(".webp")
                name.endsWith(".stamp") && !name.startsWith(".") -> name.removeSuffix(".stamp")
                else -> null
            }
            if (stem == null || stem !in expectedStems) {
                file.delete()
            }
        }
    }

    private fun moveFileAtomically(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        if (dst.exists() && !dst.delete()) return false
        if (src.renameTo(dst)) return true
        return try {
            src.copyTo(dst, overwrite = true)
            src.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun notifyMetadataChanged(packId: String?) {
        try {
            val resolver = context.contentResolver ?: return
            val authority = BuildConfig.STICKER_CONTENT_PROVIDER_AUTHORITY
            Uri.parse("content://$authority/metadata")?.let { resolver.notifyChange(it, null) }
            if (!packId.isNullOrBlank()) {
                Uri.parse("content://$authority/metadata/$packId")?.let {
                    resolver.notifyChange(it, null)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to notify metadata change: ${e.message}")
        }
    }

    private fun normalizePack(dto: StickerPackDto): StickerPack? {
        val id = dto.identifier?.trim().orEmpty()
        if (id.isEmpty()) {
            Log.w(TAG, "Skipping persisted sticker pack with blank identifier.")
            return null
        }
        val stickers = dto.stickers.orEmpty().mapNotNull { normalizeSticker(it) }
        val effectiveAnimated = if (stickers.isNotEmpty()) {
            stickers.any { it.isAnimated }
        } else {
            dto.animated ?: false
        }
        return StickerPack(
            identifier = id,
            name = dto.name?.trim().orEmpty().ifEmpty { id },
            publisher = dto.publisher?.trim().orEmpty().ifEmpty { "StickerMe" },
            trayImageFile = dto.trayImageFile.orEmpty(),
            stickers = stickers,
            androidPlayStoreLink = dto.androidPlayStoreLink.orEmpty(),
            iosAppStoreLink = dto.iosAppStoreLink.orEmpty(),
            imageDataVersion = (dto.imageDataVersion ?: 1L).coerceAtLeast(1L),
            animated = effectiveAnimated,
            publisherEmail = dto.publisherEmail.orEmpty(),
            publisherWebsite = dto.publisherWebsite.orEmpty(),
            privacyPolicyWebsite = dto.privacyPolicyWebsite.orEmpty(),
            licenseAgreementWebsite = dto.licenseAgreementWebsite.orEmpty(),
            updatedAtMs = (dto.updatedAtMs ?: 0L).coerceAtLeast(0L)
        )
    }

    private fun normalizeSticker(dto: StickerItemDto): StickerItem? {
        val id = dto.id?.trim().orEmpty()
        val path = dto.filePath.orEmpty()
        if (id.isEmpty() || path.isEmpty()) {
            Log.w(TAG, "Skipping persisted sticker item missing id or filePath.")
            return null
        }
        val audioPath = dto.audioPath?.takeIf { it.isNotBlank() && it != path }
        val hasAudio = (dto.hasAudio ?: false) && audioPath != null
        return StickerItem(
            id = id,
            filePath = path,
            emojis = normalizeEmojis(dto.emojis.orEmpty()),
            isAnimated = dto.isAnimated ?: false,
            audioPath = audioPath,
            audioDurationMs = (dto.audioDurationMs ?: 0L).coerceAtLeast(0L),
            hasAudio = hasAudio
        )
    }

    private fun validateStickerItem(item: StickerItem): Result<Unit> {
        if (item.id.isBlank()) {
            return Result.failure(IllegalArgumentException("Sticker id cannot be blank."))
        }
        if (item.filePath.isBlank()) {
            return Result.failure(IllegalArgumentException("Sticker filePath cannot be blank."))
        }
        if (item.audioPath != null && item.audioPath == item.filePath) {
            return Result.failure(
                IllegalArgumentException("Sticker audioPath cannot equal image filePath.")
            )
        }
        if (item.hasAudio) {
            val audioPath = item.audioPath
            if (audioPath.isNullOrBlank()) {
                return Result.failure(
                    IllegalArgumentException("Sticker hasAudio is true but audioPath is blank.")
                )
            }
            val audioFile = File(audioPath)
            if (!audioFile.exists() || !audioFile.isFile || audioFile.length() <= 0L) {
                return Result.failure(
                    IllegalArgumentException("Sticker audio file missing or empty at '$audioPath'.")
                )
            }
        }
        return Result.success(Unit)
    }

    private fun resolvePackDirWithoutCreate(packId: String): File? {
        if (packId.isBlank()) return null
        val rootCanonical = try {
            getPacksRootDir().canonicalFile
        } catch (e: Exception) {
            Log.e(TAG, "Failed to canonicalize packs root dir: ${e.message}", e)
            return null
        }
        val segment = safeDirSegment(packId)
        val target = File(rootCanonical, segment)
        return try {
            val targetCanonical = target.canonicalFile
            if (targetCanonical.parentFile == rootCanonical) targetCanonical else null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to resolve pack dir for '$packId': ${e.message}", e)
            null
        }
    }

    private fun deleteManagedFileIfUnused(path: String, remainingPacks: List<StickerPack>) {
        if (path.isBlank()) return
        val targetCanonical = canonicalPathOrNull(path) ?: return
        val filesRootCanonical = canonicalPathOrNull(context.filesDir.absolutePath) ?: return
        if (!targetCanonical.startsWith(filesRootCanonical + File.separator)) {
            return
        }
        val stillReferenced = remainingPacks.any { pack ->
            canonicalPathOrNull(pack.trayImageFile) == targetCanonical ||
                pack.stickers.any { s ->
                    canonicalPathOrNull(s.filePath) == targetCanonical ||
                        (!s.audioPath.isNullOrBlank() && canonicalPathOrNull(s.audioPath) == targetCanonical)
                }
        }
        if (stillReferenced) return
        val file = File(targetCanonical)
        if (file.exists() && file.isFile && !file.delete()) {
            Log.w(TAG, "Failed to delete unused file: $targetCanonical")
        }
    }

    private fun generateUniqueIdentifier(baseId: String, existingIds: Set<String>): String {
        if (baseId !in existingIds && isValidPackIdentifier(baseId)) {
            return baseId
        }
        var suffix = 2
        while (suffix < 10_000) {
            val suffixStr = "_$suffix"
            val candidate = baseId.take(MAX_PACK_IDENTIFIER_LENGTH - suffixStr.length) + suffixStr
            if (candidate !in existingIds && isValidPackIdentifier(candidate)) {
                return candidate
            }
            suffix++
        }
        val fallbackSuffix = "_${System.currentTimeMillis()}"
        return baseId.take(MAX_PACK_IDENTIFIER_LENGTH - fallbackSuffix.length) + fallbackSuffix
    }

    private fun canonicalPathOrNull(path: String): String? {
        if (path.isBlank()) return null
        return try {
            File(path).canonicalPath
        } catch (e: Exception) {
            Log.w(TAG, "Failed to canonicalize path '$path': ${e.message}")
            null
        }
    }

    private fun StickerPack.deepCopy(): StickerPack = copy(
        stickers = stickers.map { it.copy(emojis = it.emojis.toList()) }
    )

    companion object {
        private const val TAG = "StickerRepository"
        private const val PREFS_NAME = "stickerme_prefs"
        private const val KEY_STICKER_PACKS_JSON = "sticker_packs_json"
        private const val KEY_STICKER_PACKS_JSON_BACKUP = "sticker_packs_json_backup"

        private const val PACKS_DIR_NAME = "packs"
        private const val STICKERS_DIR_NAME = "stickers"
        private const val AUDIO_DIR_NAME = "audio"
        private const val WA_ANIM_CACHE_DIR_NAME = "wa_anim_cache"
        private const val WA_ANIM_STAMP_VERSION = "v1"
        private const val FONTS_DIR_NAME = "custom_fonts"

        const val MIN_STICKERS_PER_PACK = 3
        const val MAX_STICKERS_PER_PACK = 30
        const val MAX_PACK_IDENTIFIER_LENGTH = 128
        const val MAX_PACK_NAME_LENGTH = 128
        const val MAX_METADATA_LENGTH = 128
        const val MAX_EMOJIS_PER_STICKER = 3

        private val PACK_IDENTIFIER_REGEX = Regex("^[a-zA-Z0-9_\\-. ]+$")
        private val ALLOWED_TRAY_EXTENSIONS = setOf("webp", "png")
        private val ALLOWED_AUDIO_EXTENSIONS = setOf("m4a", "opus")
        private val ALLOWED_FONT_EXTENSIONS = setOf("ttf", "otf")
        private val STORAGE_LOCK = Any()
        private val WA_CACHE_LOCK = Any()

        private fun defaultStaticToAnimatedConvert(source: File, target: File): Result<Unit> {
            val res = StickerCoreBridge.convertStaticToAnimatedSticker(
                source.absolutePath,
                target.absolutePath,
                WhatsAppExportValidator.MAX_ANIMATED_WEBP_BYTES
            )
            return if (res.ok) {
                Result.success(Unit)
            } else {
                Result.failure(
                    IllegalStateException(
                        res.errorMessage
                            ?: "Gagal mengonversi stiker statis '${source.name}' ke format animasi WhatsApp."
                    )
                )
            }
        }

        fun validatePackNameError(raw: String): PackNameError? {
            val trimmed = raw.trim()
            return when {
                trimmed.isEmpty() -> PackNameError.EMPTY
                trimmed.length > MAX_PACK_NAME_LENGTH -> PackNameError.TOO_LONG
                trimmed.any { it.isISOControl() } -> PackNameError.CONTROL_CHARS
                else -> null
            }
        }

        fun validatePackName(raw: String): String? = when (validatePackNameError(raw)) {
            null -> null
            PackNameError.EMPTY -> "Pack name cannot be empty."
            PackNameError.TOO_LONG -> "Pack name must be at most $MAX_PACK_NAME_LENGTH characters."
            PackNameError.CONTROL_CHARS -> "Pack name cannot contain control characters."
        }

        fun isValidPackIdentifier(identifier: String): Boolean {
            if (identifier.isBlank() || identifier.length > MAX_PACK_IDENTIFIER_LENGTH) {
                return false
            }
            if (identifier == "." || identifier == ".." || identifier.contains("..")) {
                return false
            }
            return PACK_IDENTIFIER_REGEX.matches(identifier)
        }

        fun sanitizePackIdentifier(nameOrId: String): String {
            val cleaned = nameOrId
                .trim()
                .replace(Regex("[^a-zA-Z0-9_\\-. ]"), "_")
                .replace("..", "_")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '.')
                .take(MAX_PACK_IDENTIFIER_LENGTH)
            return cleaned.ifBlank { "pack_${System.currentTimeMillis()}" }
        }

        internal fun safeDirSegment(packId: String): String {
            val cleaned = packId
                .trim()
                .replace(Regex("[\\\\/\\u0000]"), "_")
                .replace(Regex("[^a-zA-Z0-9_\\-. ]"), "_")
                .replace("..", "_")
                .trim(' ', '.')
                .take(MAX_PACK_IDENTIFIER_LENGTH)
            return cleaned.ifBlank { "pack_default" }
        }

        private fun safeFileStem(raw: String): String {
            val cleaned = raw
                .trim()
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .trim('_')
                .take(80)
            return cleaned.ifBlank { "item_${System.currentTimeMillis()}" }
        }

        private fun isSafeSingleFileName(fileName: String): Boolean {
            if (fileName.isBlank()) return false
            if (fileName == "." || fileName == ".." || fileName.contains("..")) return false
            if (fileName.contains('/') || fileName.contains('\\') || fileName.contains('\u0000')) {
                return false
            }
            return true
        }

        private fun normalizeEmojis(emojis: List<String>): List<String> {
            return emojis
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(MAX_EMOJIS_PER_STICKER)
                .ifEmpty { listOf("🙂") }
        }
    }
}
