package com.example.stickerme.data

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

internal class TestRepoEnv(
    private val rootDir: File,
    private val testCacheDir: File = File(rootDir.parentFile, "${rootDir.name}_cache").apply { mkdirs() }
) {
    private val prefsByName = LinkedHashMap<String, InMemorySharedPreferences>()
    val context: Context = object : ContextWrapper(null) {
        override fun getFilesDir(): File = rootDir
        override fun getCacheDir(): File = testCacheDir
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val key = name ?: "default"
            return prefsByName.getOrPut(key) { InMemorySharedPreferences() }
        }
        override fun getContentResolver(): ContentResolver? = null
    }

    fun putRawPrefsJson(json: String) {
        prefsByName.getOrPut("stickerme_prefs") { InMemorySharedPreferences() }
            .edit()
            .putString("sticker_packs_json", json)
            .commit()
    }

    fun getPrefs(name: String): SharedPreferences =
        prefsByName.getOrPut(name) { InMemorySharedPreferences() }

    companion object {
        fun buildMinimalTtfBytes(): ByteArray = byteArrayOf(
            0x00, 0x01, 0x00, 0x00, // SFNT TrueType header
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )

        fun buildStaticVp8lWebP(width: Int, height: Int): ByteArray {
            val bits = ((width - 1) and 0x3FFF) or (((height - 1) and 0x3FFF) shl 14)
            val payload = ByteArray(5).apply {
                this[0] = 0x2F
                writeU32LE(this, 1, bits.toLong() and 0xFFFFFFFFL)
            }
            return wrapRiffWebP(webpChunk("VP8L", payload))
        }

        fun buildAnimatedWebP(width: Int, height: Int, frameDurationsMs: List<Int>): ByteArray {
            val chunks = ByteArrayOutputStream()
            val vp8x = ByteArray(10).apply {
                this[0] = 0x02
                writeU24LE(this, 4, width - 1)
                writeU24LE(this, 7, height - 1)
            }
            chunks.write(webpChunk("VP8X", vp8x))
            chunks.write(webpChunk("ANIM", ByteArray(6)))
            for (dur in frameDurationsMs) {
                val anmf = ByteArray(16).apply {
                    writeU24LE(this, 6, width - 1)
                    writeU24LE(this, 9, height - 1)
                    writeU24LE(this, 12, dur)
                }
                chunks.write(webpChunk("ANMF", anmf))
            }
            return wrapRiffWebP(chunks.toByteArray())
        }

        private fun wrapRiffWebP(body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write("RIFF".toByteArray(Charsets.US_ASCII))
            out.write(ByteArray(4).also { writeU32LE(it, 0, (4 + body.size).toLong()) })
            out.write("WEBP".toByteArray(Charsets.US_ASCII))
            out.write(body)
            return out.toByteArray()
        }

        private fun webpChunk(fourCC: String, payload: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(fourCC.toByteArray(Charsets.US_ASCII))
            out.write(ByteArray(4).also { writeU32LE(it, 0, payload.size.toLong()) })
            out.write(payload)
            if ((payload.size and 1) != 0) out.write(0)
            return out.toByteArray()
        }

        private fun writeU24LE(buf: ByteArray, off: Int, value: Int) {
            buf[off] = (value and 0xFF).toByte()
            buf[off + 1] = ((value shr 8) and 0xFF).toByte()
            buf[off + 2] = ((value shr 16) and 0xFF).toByte()
        }

        private fun writeU32LE(buf: ByteArray, off: Int, value: Long) {
            buf[off] = (value and 0xFFL).toByte()
            buf[off + 1] = ((value shr 8) and 0xFFL).toByte()
            buf[off + 2] = ((value shr 16) and 0xFFL).toByte()
            buf[off + 3] = ((value shr 24) and 0xFFL).toByte()
        }
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val data = LinkedHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)
    override fun getString(key: String?, defValue: String?): String? =
        (data[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (data[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (data[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = EditorImpl()
    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removed = LinkedHashSet<String>()
        private var clearAll = false

        override fun putString(key: String?, value: String?) = apply {
            if (key != null) {
                pending[key] = value
                removed.remove(key)
            }
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
            if (key != null) {
                pending[key] = values?.toSet()
                removed.remove(key)
            }
        }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply {
            if (key != null) {
                removed.add(key)
                pending.remove(key)
            }
        }
        override fun clear() = apply {
            clearAll = true
            pending.clear()
        }
        override fun commit(): Boolean {
            if (clearAll) data.clear()
            removed.forEach { data.remove(it) }
            data.putAll(pending)
            return true
        }
        override fun apply() {
            commit()
        }
    }
}

class StickerRepositoryMixedPackTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testMixStaticAndAnimatedKeepOriginalAndAudioAndRevertOnDelete() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_mix"))
        val staticBytes = TestRepoEnv.buildStaticVp8lWebP(512, 512)
        val animBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(100, 100))
        val adaptedBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(500, 500))

        val repo = StickerRepository(env.context) { _, target ->
            target.writeBytes(adaptedBytes)
            Result.success(Unit)
        }

        val pack = repo.createPack("Campuran", "Dewanto").getOrThrow()
        val staticFile = repo.allocateStickerFile(pack.identifier, "st1").apply {
            writeBytes(staticBytes)
        }
        val animFile = repo.allocateStickerFile(pack.identifier, "an1").apply {
            writeBytes(animBytes)
        }
        val audioFile = repo.allocateAudioFile(pack.identifier, "st1", "m4a").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        val withStatic = repo.addStickerToPack(
            pack.identifier,
            StickerItem(
                id = "st1",
                filePath = staticFile.absolutePath,
                isAnimated = false,
                audioPath = audioFile.absolutePath,
                audioDurationMs = 1500L,
                hasAudio = true
            )
        ).getOrThrow()
        assertFalse(withStatic.animated)
        assertFalse(withStatic.isEffectivelyAnimated)
        assertFalse(withStatic.isMixedPack)

        // Adding animated sticker into static pack succeeds
        val mixed = repo.addStickerToPack(
            pack.identifier,
            StickerItem(
                id = "an1",
                filePath = animFile.absolutePath,
                isAnimated = true
            )
        ).getOrThrow()
        assertTrue(mixed.animated)
        assertTrue(mixed.isEffectivelyAnimated)
        assertTrue(mixed.isMixedPack)
        // Sidecar audio on static sticker preserved intact
        assertTrue(mixed.stickers.first { it.id == "st1" }.hasAudio)
        assertEquals(audioFile.absolutePath, mixed.stickers.first { it.id == "st1" }.audioPath)

        // Prepare populates cache
        repo.preparePackForWhatsAppExport(pack.identifier).getOrThrow()
        val cacheDir = File(repo.getPackDir(pack.identifier), "wa_anim_cache")
        assertTrue(File(cacheDir, "st1.webp").isFile)
        assertTrue(File(cacheDir, "st1.stamp").isFile)
        assertArrayEquals(staticBytes, staticFile.readBytes())

        // Deleting last video sticker reverts animated = false, cleans cache, keeps original static
        val reverted = repo.deleteSticker(pack.identifier, "an1").getOrThrow()
        assertFalse(reverted.animated)
        assertFalse(reverted.isEffectivelyAnimated)
        assertFalse(reverted.isMixedPack)
        assertFalse(cacheDir.exists())
        assertTrue(staticFile.isFile)
        assertArrayEquals(staticBytes, staticFile.readBytes())
        assertTrue(audioFile.isFile)
    }

    @Test
    fun testUpdateStickerAndNormalizeLegacyJsonSyncAnimatedFlag() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_legacy"))
        val repo = StickerRepository(env.context)

        // Legacy JSON missing updatedAtMs and with stale animated=true on static-only pack
        env.putRawPrefsJson(
            """
            [
              {
                "identifier": "legacy_static",
                "name": "Legacy",
                "publisher": "Dewanto",
                "trayImageFile": "",
                "animated": true,
                "stickers": [
                  {"id": "s1", "filePath": "/tmp/s1.webp", "isAnimated": false}
                ]
              },
              {
                "identifier": "legacy_mixed",
                "name": "Legacy Mixed",
                "publisher": "Dewanto",
                "trayImageFile": "",
                "animated": false,
                "stickers": [
                  {"id": "s1", "filePath": "/tmp/s1.webp", "isAnimated": false},
                  {"id": "v1", "filePath": "/tmp/v1.webp", "isAnimated": true}
                ]
              }
            ]
            """.trimIndent()
        )

        val packs = repo.getStickerPacks()
        val legacyStatic = packs.single { it.identifier == "legacy_static" }
        assertEquals(0L, legacyStatic.updatedAtMs)
        assertFalse(legacyStatic.animated)
        assertFalse(legacyStatic.isEffectivelyAnimated)

        val legacyMixed = packs.single { it.identifier == "legacy_mixed" }
        assertEquals(0L, legacyMixed.updatedAtMs)
        assertTrue(legacyMixed.animated)
        assertTrue(legacyMixed.isEffectivelyAnimated)
        assertTrue(legacyMixed.isMixedPack)

        // Updating animated sticker to static inside multi-sticker pack succeeds & syncs flag
        val flipped = repo.updateSticker(
            "legacy_mixed",
            legacyMixed.stickers.first { it.id == "v1" }.copy(isAnimated = false)
        ).getOrThrow()
        assertFalse(flipped.animated)
        assertFalse(flipped.isEffectivelyAnimated)
        assertFalse(flipped.isMixedPack)
        assertTrue(flipped.updatedAtMs > 0L)
    }

    @Test
    fun testAddStickerAllows30AndRejects31AndReplacesOldTray() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_30"))
        val repo = StickerRepository(env.context)
        val staticBytes = TestRepoEnv.buildStaticVp8lWebP(512, 512)
        val pack = repo.createPack("Thirty Pack", "Dewanto").getOrThrow()

        val oldTray = File(repo.getTrayFilePath(pack.identifier, "png")).apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val newTray = File(repo.getTrayFilePath(pack.identifier, "webp")).apply {
            writeBytes(byteArrayOf(4, 5, 6))
        }

        for (i in 1..30) {
            val f = repo.allocateStickerFile(pack.identifier, "s_$i").apply {
                writeBytes(staticBytes)
            }
            val trayArg = when (i) {
                1 -> oldTray.absolutePath
                2 -> newTray.absolutePath
                else -> null
            }
            val updated = repo.addStickerToPack(
                pack.identifier,
                StickerItem("s_$i", f.absolutePath),
                trayImagePath = trayArg
            ).getOrThrow()
            assertEquals(i, updated.stickers.size)
        }

        // Overwritten tray with changed filename was removed
        assertFalse(oldTray.exists())
        assertTrue(newTray.isFile)

        // 31st sticker must be rejected (WhatsApp hard-caps packs at 30 stickers)
        val extraFile = repo.allocateStickerFile(pack.identifier, "s_31").apply {
            writeBytes(staticBytes)
        }
        val overflow = repo.addStickerToPack(
            pack.identifier,
            StickerItem("s_31", extraFile.absolutePath)
        )
        assertTrue(overflow.isFailure)
        assertTrue(overflow.exceptionOrNull()?.message?.contains("30") == true)
        assertEquals(30, repo.getPackById(pack.identifier)?.stickers?.size)
    }

    @Test
    fun testCustomFontImportReplaceDeleteAndGuards() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_fonts"))
        val repo = StickerRepository(env.context)

        assertTrue(StickerRepository.isSupportedFontExtension("Roboto.TTF"))
        assertTrue(StickerRepository.isSupportedFontExtension("Poppins.otf"))
        assertFalse(StickerRepository.isSupportedFontExtension("notes.txt"))

        val ttfBytes = TestRepoEnv.buildMinimalTtfBytes()
        val saved1 = repo.saveImportedFont("MyFont.ttf", ttfBytes.inputStream()).getOrThrow()
        assertEquals("MyFont.ttf", saved1.name)
        assertTrue(StickerRepository.validateFontFile(saved1))
        assertEquals(1, repo.getCustomFonts().size)

        // Re-importing same name replaces in place instead of creating timestamped duplicates
        val updatedBytes = ttfBytes + byteArrayOf(1, 2, 3, 4)
        val saved2 = repo.saveImportedFont("MyFont.ttf", updatedBytes.inputStream()).getOrThrow()
        assertEquals(saved1.canonicalPath, saved2.canonicalPath)
        assertEquals(1, repo.getCustomFonts().size)
        assertArrayEquals(updatedBytes, saved2.readBytes())

        // Corrupt font and unsupported extension are rejected
        assertTrue(repo.saveImportedFont("bad.ttf", "not-a-font".toByteArray().inputStream()).isFailure)
        assertTrue(repo.saveImportedFont("bad.txt", ttfBytes.inputStream()).isFailure)
        assertEquals(1, repo.getCustomFonts().size)

        // Traversal and wrong extension deletions are blocked
        val outsideFile = File(env.context.filesDir, "outside.ttf").apply { writeBytes(ttfBytes) }
        assertFalse(repo.deleteCustomFont("../outside.ttf"))
        assertFalse(repo.deleteCustomFont("sub/MyFont.ttf"))
        assertFalse(repo.deleteCustomFont("MyFont.txt"))
        assertTrue(outsideFile.isFile)
        assertTrue(saved2.isFile)

        // Valid deletion removes only target file
        assertTrue(repo.deleteCustomFont("MyFont.ttf"))
        assertFalse(saved2.exists())
        assertTrue(repo.getCustomFonts().isEmpty())
    }

    @Test
    fun testDeletePackRemovesOrphanDirAndBlocksUnsafeId() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_del"))
        val repo = StickerRepository(env.context)

        val orphanDir = File(repo.getPacksRootDir(), "ghost_pack").apply { mkdirs() }
        File(orphanDir, "leftover.webp").writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(orphanDir.isDirectory)

        // Safe unreferenced pack id still cleans up its directory
        assertTrue(repo.deletePack("ghost_pack").isSuccess)
        assertFalse(orphanDir.exists())

        // Unsafe traversal id must not sanitize and delete unrelated pack dir
        val innocentDir = File(repo.getPacksRootDir(), "__evil").apply { mkdirs() }
        assertTrue(repo.deletePack("../evil").isSuccess)
        assertTrue(innocentDir.isDirectory)
    }

    @Test
    fun testStorageHygieneSweepMeasureClearAndResetPreservesSettings() {
        val rootDir = tempFolder.newFolder("repo_hygiene")
        val cacheDir = tempFolder.newFolder("repo_hygiene_cache")
        val env = TestRepoEnv(rootDir, cacheDir)
        val repo = StickerRepository(env.context)

        val settingsPrefs = env.getPrefs("stickerme_settings")
        settingsPrefs.edit().putString("theme_mode", "dark").commit()

        val staleTime = System.currentTimeMillis() - 10 * 60_000L
        val freshTime = System.currentTimeMillis()

        val pack = repo.createPack("Active", "Dewanto").getOrThrow()
        val refSticker = repo.allocateStickerFile(pack.identifier, "keep").apply {
            writeBytes(ByteArray(120))
            setLastModified(staleTime)
        }
        val refAudio = repo.allocateAudioFile(pack.identifier, "keep", "m4a").apply {
            writeBytes(ByteArray(80))
            setLastModified(staleTime)
        }
        val refTray = File(repo.getTrayFilePath(pack.identifier, "webp")).apply {
            writeBytes(ByteArray(40))
            setLastModified(staleTime)
        }
        repo.addStickerToPack(
            pack.identifier,
            StickerItem(
                id = "keep",
                filePath = refSticker.absolutePath,
                audioPath = refAudio.absolutePath,
                hasAudio = true
            ),
            trayImagePath = refTray.absolutePath
        ).getOrThrow()

        // Stale orphans & temps (should be swept)
        val staleOrphanSticker = File(repo.getStickersDir(pack.identifier), "orphan.webp").apply {
            writeBytes(ByteArray(100))
            setLastModified(staleTime)
        }
        val staleOrphanAudio = File(repo.getAudioDir(pack.identifier), "orphan.m4a.clean.tmp").apply {
            writeBytes(ByteArray(50))
            setLastModified(staleTime)
        }
        val waCacheDir = File(repo.getPackDir(pack.identifier), "wa_anim_cache").apply { mkdirs() }
        val staleWaTmp = File(waCacheDir, ".keep.tmp.webp").apply {
            writeBytes(ByteArray(30))
            setLastModified(staleTime)
        }
        val staleFontTmp = File(repo.getFontsDir(), "font.ttf.tmp").apply {
            writeBytes(ByteArray(25))
            setLastModified(staleTime)
        }
        val stalePackDir = File(repo.getPacksRootDir(), "orphan_pack").apply { mkdirs() }
        val stalePackFile = File(stalePackDir, "a.webp").apply {
            writeBytes(ByteArray(60))
            setLastModified(staleTime)
        }
        stalePackDir.setLastModified(staleTime)

        val staleLegacy = File(rootDir, "legacy_orphan.webp").apply {
            writeBytes(ByteArray(70))
            setLastModified(staleTime)
        }
        val imgTmpDir = File(cacheDir, "image_editor_tmp").apply { mkdirs() }
        val staleImgTmp = File(imgTmpDir, "src_old.bin").apply {
            writeBytes(ByteArray(90))
            setLastModified(staleTime)
        }
        val staleVidExport = File(cacheDir, "video_export_old").apply { mkdirs() }
        File(staleVidExport, "frame_0000.jpg").apply {
            writeBytes(ByteArray(110))
            setLastModified(staleTime)
        }
        staleVidExport.setLastModified(staleTime)

        // Fresh unreferenced files (should be spared by sweep)
        val freshOrphan = File(repo.getStickersDir(pack.identifier), "in_progress.webp").apply {
            writeBytes(ByteArray(45))
            setLastModified(freshTime)
        }
        val freshImgTmp = File(imgTmpDir, "src_active.bin").apply {
            writeBytes(ByteArray(55))
            setLastModified(freshTime)
        }

        // Valid custom font (should survive sweep, wiped by reset)
        val font = repo.saveImportedFont(
            "KeepFont.ttf",
            TestRepoEnv.buildMinimalTtfBytes().inputStream()
        ).getOrThrow()

        // Measure + formatBytes sanity
        val usageBefore = StorageHygiene.measureStorage(env.context)
        assertTrue(usageBefore.packsBytes > 0L)
        assertEquals(font.length() + staleFontTmp.length(), usageBefore.fontsBytes)
        assertEquals(90L + 110L + 55L, usageBefore.cacheBytes)
        assertEquals("0 B", StorageHygiene.formatBytes(0L))
        assertEquals("12 KB", StorageHygiene.formatBytes(12L * 1024L))
        assertEquals("4.2 MB", StorageHygiene.formatBytes((4.2 * 1024.0 * 1024.0).toLong()))

        // Sweep deletes stale orphans/temps while sparing referenced & fresh files
        val freed = StorageHygiene.sweepOrphansAndTemps(env.context, repo)
        assertEquals(100L + 50L + 30L + 25L + 60L + 70L + 90L + 110L, freed)
        assertFalse(staleOrphanSticker.exists())
        assertFalse(staleOrphanAudio.exists())
        assertFalse(staleWaTmp.exists())
        assertFalse(staleFontTmp.exists())
        assertFalse(stalePackFile.exists())
        assertFalse(stalePackDir.exists())
        assertFalse(staleLegacy.exists())
        assertFalse(staleImgTmp.exists())
        assertFalse(staleVidExport.exists())
        assertTrue(refSticker.isFile)
        assertTrue(refAudio.isFile)
        assertTrue(refTray.isFile)
        assertTrue(freshOrphan.isFile)
        assertTrue(freshImgTmp.isFile)
        assertTrue(font.isFile)

        // Clear temp cache removes image_editor_tmp & sticker_image_cache and triggers callback
        val coilCache = File(cacheDir, "sticker_image_cache").apply { mkdirs() }
        File(coilCache, "entry").writeBytes(ByteArray(35))
        var imageCacheCleared = false
        val cacheFreed = StorageHygiene.clearTempCache(env.context) { imageCacheCleared = true }
        assertTrue(imageCacheCleared)
        assertEquals(55L + 35L, cacheFreed)
        assertFalse(imgTmpDir.exists())
        assertFalse(coilCache.exists())

        // Seed backup key + root tmp file, then resetAllData
        env.getPrefs("stickerme_prefs").edit()
            .putString("sticker_packs_json_backup", "[{\"identifier\":\"old\"}]")
            .commit()
        val rootTmp = File(rootDir, "crash.tmp").apply { writeBytes(ByteArray(10)) }
        var stoppedAudio = false
        var clearedCaches = false
        val resetOk = StorageHygiene.resetAllData(
            context = env.context,
            repository = repo,
            onStopAudio = { stoppedAudio = true },
            onClearCaches = { clearedCaches = true }
        )
        assertTrue(resetOk)
        assertTrue(stoppedAudio)
        assertTrue(clearedCaches)
        assertTrue(repo.getStickerPacks().isEmpty())
        assertTrue(env.getPrefs("stickerme_prefs").all.isEmpty())
        assertFalse(File(rootDir, "packs").exists())
        assertFalse(File(rootDir, "custom_fonts").exists())
        assertFalse(rootTmp.exists())
        // App settings prefs remain completely untouched
        assertEquals("dark", settingsPrefs.getString("theme_mode", null))
    }
}
