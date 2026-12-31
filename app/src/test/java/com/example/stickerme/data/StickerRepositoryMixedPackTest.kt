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

internal class TestRepoEnv(private val rootDir: File) {
    private val prefs = InMemorySharedPreferences()
    val context: Context = object : ContextWrapper(null) {
        override fun getFilesDir(): File = rootDir
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        override fun getContentResolver(): ContentResolver? = null
    }

    fun putRawPrefsJson(json: String) {
        prefs.edit().putString("sticker_packs_json", json).commit()
    }

    companion object {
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
}
