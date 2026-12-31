package com.example.stickerme.data

import android.content.Context
import android.util.Log
import java.io.File
import java.util.Locale

data class StorageUsage(
    val packsBytes: Long,
    val fontsBytes: Long,
    val cacheBytes: Long
) {
    val totalBytes: Long
        get() = packsBytes + fontsBytes + cacheBytes
}

object StorageHygiene {
    private const val TAG = "StorageHygiene"
    private const val PACKS_DIR_NAME = "packs"
    private const val FONTS_DIR_NAME = "custom_fonts"
    private const val STICKERS_DIR_NAME = "stickers"
    private const val AUDIO_DIR_NAME = "audio"
    private const val WA_ANIM_CACHE_DIR_NAME = "wa_anim_cache"
    private const val IMAGE_EDITOR_TMP_DIR = "image_editor_tmp"
    private const val VIDEO_EXPORT_DIR_PREFIX = "video_export_"
    private const val STICKER_IMAGE_CACHE_DIR = "sticker_image_cache"
    const val DEFAULT_MAX_TEMP_AGE_MS = 5 * 60_000L

    fun measureStorage(context: Context): StorageUsage {
        val filesDir = context.filesDir
        val packsBytes = measurePath(File(filesDir, PACKS_DIR_NAME))
        val fontsBytes = measurePath(File(filesDir, FONTS_DIR_NAME))
        val cacheBytes = context.cacheDir?.let { cacheDir ->
            var total = measurePath(File(cacheDir, IMAGE_EDITOR_TMP_DIR))
            total += measurePath(File(cacheDir, STICKER_IMAGE_CACHE_DIR))
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name.startsWith(VIDEO_EXPORT_DIR_PREFIX)) {
                    total += measurePath(child)
                }
            }
            total
        } ?: 0L
        return StorageUsage(
            packsBytes = packsBytes,
            fontsBytes = fontsBytes,
            cacheBytes = cacheBytes
        )
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> "${((safe + 512L) / 1024L).coerceAtLeast(1L)} KB"
            safe < 1024L * 1024L * 1024L -> {
                String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            }
            else -> {
                String.format(Locale.US, "%.1f GB", safe / (1024.0 * 1024.0 * 1024.0))
            }
        }
    }

    fun sweepOrphansAndTemps(
        context: Context,
        repository: StickerRepository,
        maxTempAgeMs: Long = DEFAULT_MAX_TEMP_AGE_MS
    ): Long {
        val cutoffMs = System.currentTimeMillis() - maxTempAgeMs.coerceAtLeast(0L)
        var bytesFreed = 0L

        // 1. Stale editor/export temp files inside cacheDir.
        context.cacheDir?.let { cacheDir ->
            val imgTmpDir = File(cacheDir, IMAGE_EDITOR_TMP_DIR)
            if (imgTmpDir.isDirectory) {
                bytesFreed += sweepStaleEntriesInDir(imgTmpDir, cutoffMs)
                if (imgTmpDir.listFiles().isNullOrEmpty() && imgTmpDir.lastModified() <= cutoffMs) {
                    imgTmpDir.delete()
                }
            }
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory &&
                    child.name.startsWith(VIDEO_EXPORT_DIR_PREFIX) &&
                    latestModifiedMs(child) <= cutoffMs
                ) {
                    bytesFreed += deleteRecursivelyMeasuring(child)
                }
            }
        }

        // 2. Stale temp files, orphaned pack dirs, orphaned sticker/audio files, and legacy root WebPs.
        bytesFreed += repository.withStorageAndCacheLock {
            var repoFreed = 0L
            val fontsDir = File(context.filesDir, FONTS_DIR_NAME)
            if (fontsDir.isDirectory) {
                repoFreed += sweepStaleTempFiles(fontsDir, cutoffMs)
            }

            val packsResult = repository.getStickerPacksResult()
            val packs = packsResult.getOrNull()
            val packsRoot = File(context.filesDir, PACKS_DIR_NAME)
            if (packs != null && packsRoot.isDirectory) {
                val referencedDirNames = packs
                    .map { StickerRepository.safeDirSegment(it.identifier) }
                    .toSet()
                val referencedFiles = buildReferencedCanonicalPaths(packs)

                packsRoot.listFiles()?.forEach { entry ->
                    if (!entry.isDirectory) {
                        if (isTempFileName(entry.name) && entry.lastModified() <= cutoffMs) {
                            repoFreed += deleteFileMeasuring(entry)
                        }
                        return@forEach
                    }

                    if (entry.name !in referencedDirNames) {
                        if (latestModifiedMs(entry) <= cutoffMs) {
                            repoFreed += deleteRecursivelyMeasuring(entry)
                        }
                        return@forEach
                    }

                    // Referenced pack: sweep stale temp files in pack root, wa_anim_cache, stickers, and audio.
                    repoFreed += sweepStaleTempFiles(entry, cutoffMs)
                    val waCacheDir = File(entry, WA_ANIM_CACHE_DIR_NAME)
                    if (waCacheDir.isDirectory) {
                        repoFreed += sweepStaleTempFiles(waCacheDir, cutoffMs)
                    }
                    repoFreed += sweepPackSubdir(File(entry, STICKERS_DIR_NAME), referencedFiles, cutoffMs)
                    repoFreed += sweepPackSubdir(File(entry, AUDIO_DIR_NAME), referencedFiles, cutoffMs)
                }
            } else if (packs == null) {
                Log.w(TAG, "Skipping orphan pack sweep because pack metadata failed to load.")
            }

            val rootWebpBefore = measureRootLegacyWebpBytes(context.filesDir)
            repository.cleanupOrphanedLegacyFiles()
            val rootWebpAfter = measureRootLegacyWebpBytes(context.filesDir)
            repoFreed += (rootWebpBefore - rootWebpAfter).coerceAtLeast(0L)
            repoFreed
        }

        return bytesFreed
    }

    fun clearTempCache(
        context: Context,
        onClearImageCache: () -> Unit = {}
    ): Long {
        var bytesFreed = 0L
        context.cacheDir?.let { cacheDir ->
            bytesFreed += deleteRecursivelyMeasuring(File(cacheDir, IMAGE_EDITOR_TMP_DIR))
            bytesFreed += deleteRecursivelyMeasuring(File(cacheDir, STICKER_IMAGE_CACHE_DIR))
            cacheDir.listFiles()?.forEach { child ->
                if (child.isDirectory && child.name.startsWith(VIDEO_EXPORT_DIR_PREFIX)) {
                    bytesFreed += deleteRecursivelyMeasuring(child)
                }
            }
        }
        onClearImageCache()
        return bytesFreed
    }

    fun resetAllData(
        context: Context,
        repository: StickerRepository,
        onStopAudio: () -> Unit = {},
        onClearCaches: () -> Unit = {}
    ): Boolean {
        onStopAudio()
        val repoCleared = repository.resetAllData()
        clearTempCache(context)
        onClearCaches()
        return repoCleared
    }

    private fun sweepPackSubdir(
        dir: File,
        referencedCanonicalPaths: Set<String>,
        cutoffMs: Long
    ): Long {
        if (!dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.lastModified() > cutoffMs) return@forEach
            if (isTempFileName(file.name)) {
                freed += deleteFileMeasuring(file)
                return@forEach
            }
            val canonical = canonicalPathOrNull(file) ?: return@forEach
            if (canonical !in referencedCanonicalPaths) {
                freed += deleteFileMeasuring(file)
            }
        }
        return freed
    }

    private fun sweepStaleTempFiles(dir: File, cutoffMs: Long): Long {
        var freed = 0L
        dir.listFiles()?.forEach { file ->
            if (file.isFile && isTempFileName(file.name) && file.lastModified() <= cutoffMs) {
                freed += deleteFileMeasuring(file)
            }
        }
        return freed
    }

    private fun sweepStaleEntriesInDir(dir: File, cutoffMs: Long): Long {
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            if (child.isFile && child.lastModified() <= cutoffMs) {
                freed += deleteFileMeasuring(child)
            } else if (child.isDirectory && latestModifiedMs(child) <= cutoffMs) {
                freed += deleteRecursivelyMeasuring(child)
            }
        }
        return freed
    }

    private fun buildReferencedCanonicalPaths(packs: List<StickerPack>): Set<String> {
        val result = HashSet<String>()
        for (pack in packs) {
            if (pack.trayImageFile.isNotBlank()) {
                canonicalPathOrNull(File(pack.trayImageFile))?.let { result.add(it) }
            }
            for (sticker in pack.stickers) {
                if (sticker.filePath.isNotBlank()) {
                    canonicalPathOrNull(File(sticker.filePath))?.let { result.add(it) }
                }
                if (!sticker.audioPath.isNullOrBlank()) {
                    canonicalPathOrNull(File(sticker.audioPath))?.let { result.add(it) }
                }
            }
        }
        return result
    }

    private fun measureRootLegacyWebpBytes(filesDir: File): Long {
        var total = 0L
        filesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.equals("webp", ignoreCase = true)) {
                total += file.length()
            }
        }
        return total
    }

    private fun measurePath(target: File): Long {
        if (!target.exists()) return 0L
        if (target.isFile) return target.length()
        var total = 0L
        target.listFiles()?.forEach { child ->
            total += measurePath(child)
        }
        return total
    }

    private fun latestModifiedMs(target: File): Long {
        var latest = target.lastModified()
        if (target.isDirectory) {
            target.listFiles()?.forEach { child ->
                val childLatest = latestModifiedMs(child)
                if (childLatest > latest) {
                    latest = childLatest
                }
            }
        }
        return latest
    }

    private fun deleteFileMeasuring(file: File): Long {
        val len = file.length()
        return if (file.delete()) len else 0L
    }

    private fun deleteRecursivelyMeasuring(target: File): Long {
        if (!target.exists()) return 0L
        if (target.isFile) return deleteFileMeasuring(target)
        var freed = 0L
        target.listFiles()?.forEach { child ->
            freed += deleteRecursivelyMeasuring(child)
        }
        target.delete()
        return freed
    }

    private fun isTempFileName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".tmp") || lower.contains(".tmp.")
    }

    private fun canonicalPathOrNull(file: File): String? {
        return try {
            file.canonicalPath
        } catch (_: Exception) {
            null
        }
    }
}
