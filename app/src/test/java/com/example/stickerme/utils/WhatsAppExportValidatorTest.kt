package com.example.stickerme.utils

import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class WhatsAppExportValidatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testValidStaticPackWithPngTray() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val s1 = writeFile("s1.webp", buildStaticVp8lWebP(512, 512))
        val s2 = writeFile("s2.webp", buildStaticVp8xWebP(512, 512))
        val s3 = writeFile("s3.webp", buildStaticVp8WebP(512, 512))

        val pack = StickerPack(
            identifier = "valid_static.pack-1",
            name = "Valid Static Pack",
            publisher = "StickerMe",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", s1.absolutePath, emojis = listOf("🙂")),
                StickerItem("2", s2.absolutePath, emojis = listOf("⭐", "❤️")),
                StickerItem("3", s3.absolutePath, emojis = listOf("👍🏽", "1️⃣", "🇮🇩"))
            ),
            androidPlayStoreLink = "https://play.google.com/store/apps/details?id=com.example.stickerme",
            iosAppStoreLink = "https://itunes.apple.com/app/id123456",
            publisherEmail = "hello@example.com",
            publisherWebsite = "https://example.com",
            animated = false
        )

        val result = WhatsAppExportValidator.validatePack(pack)
        assertTrue("Expected valid pack but got: ${result.errors}", result.isValid)
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun testValidAnimatedPackWithWebpTray() {
        val tray = writeFile("tray.webp", buildStaticVp8lWebP(96, 96))
        val animBytes = buildAnimatedWebP(512, 512, listOf(100, 200, 300))
        val s1 = writeFile("a1.webp", animBytes)
        val s2 = writeFile("a2.webp", animBytes)
        val s3 = writeFile("a3.webp", animBytes)

        val pack = StickerPack(
            identifier = "anim_pack",
            name = "Anim Pack",
            publisher = "StickerMe",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", s1.absolutePath, emojis = listOf("🔥"), isAnimated = true),
                StickerItem("2", s2.absolutePath, emojis = listOf("😂"), isAnimated = true),
                StickerItem("3", s3.absolutePath, emojis = listOf("👨‍👩‍👧‍👦"), isAnimated = true)
            ),
            animated = true
        )

        val result = WhatsAppExportValidator.validatePack(pack)
        assertTrue("Expected valid animated pack but got: ${result.errors}", result.isValid)
    }

    @Test
    fun testCountTooFewAndTooMany() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val s = writeFile("s.webp", buildStaticVp8lWebP(512, 512))

        val tooFew = StickerPack(
            identifier = "p1",
            name = "Too Few",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", s.absolutePath),
                StickerItem("2", s.absolutePath)
            )
        )
        val resFew = WhatsAppExportValidator.validatePack(tooFew)
        assertFalse(resFew.isValid)
        assertTrue(resFew.errors.any { it.contains("minimum required is 3") })

        assertEquals(30, StickerRepository.MAX_STICKERS_PER_PACK)
        assertEquals(StickerRepository.MAX_STICKERS_PER_PACK, WhatsAppExportValidator.MAX_STICKERS)

        val maxAllowed = tooFew.copy(
            stickers = (1..30).map { StickerItem("$it", s.absolutePath) }.toMutableList()
        )
        val resMax = WhatsAppExportValidator.validatePack(maxAllowed)
        assertTrue("Expected 30-sticker pack to be valid, got: ${resMax.errors}", resMax.isValid)

        val tooMany = tooFew.copy(
            stickers = (1..31).map { StickerItem("$it", s.absolutePath) }.toMutableList()
        )
        val resMany = WhatsAppExportValidator.validatePack(tooMany)
        assertFalse(resMany.isValid)
        assertTrue(resMany.errors.any { it.contains("maximum allowed is 30") })
    }

    @Test
    fun testMixedStaticAndAnimatedPackAcceptedWithValidServedAnimatedFiles() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val stat = writeFile("stat.webp", buildStaticVp8lWebP(512, 512))
        val anim = writeFile("anim.webp", buildAnimatedWebP(512, 512, listOf(100, 100)))
        val adaptedStat = writeFile("stat_adapted.webp", buildAnimatedWebP(512, 512, listOf(500, 500)))

        val pack = StickerPack(
            identifier = "mixed_pack",
            name = "Mixed",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = listOf(
                StickerItem("1", stat.absolutePath, isAnimated = false),
                StickerItem("2", stat.absolutePath, isAnimated = false),
                StickerItem("3", anim.absolutePath, isAnimated = true)
            ),
            animated = false // intentionally stale to verify effectiveAnimated drives validation
        )

        assertTrue(pack.isEffectivelyAnimated)
        assertTrue(pack.isMixedPack)

        // Source-only validation accepts mixed pack
        val sourceOnly = WhatsAppExportValidator.validatePack(pack)
        assertTrue("Expected mixed pack to pass source validation: ${sourceOnly.errors}", sourceOnly.isValid)

        // Post-prep validation accepts when every served file is valid animated WebP
        val servedResult = WhatsAppExportValidator.validatePack(pack) { sticker ->
            if (sticker.isAnimated) anim else adaptedStat
        }
        assertTrue("Expected mixed pack with valid served animated WebP to pass: ${servedResult.errors}", servedResult.isValid)
    }

    @Test
    fun testMixedPackRejectedWhenServedFileIsRawStaticOrMissing() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val stat = writeFile("stat_raw.webp", buildStaticVp8lWebP(512, 512))
        val anim = writeFile("anim_ok.webp", buildAnimatedWebP(512, 512, listOf(100, 100)))

        val pack = StickerPack(
            identifier = "mixed_bad_served",
            name = "Mixed Bad Served",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = listOf(
                StickerItem("1", stat.absolutePath, isAnimated = false),
                StickerItem("2", stat.absolutePath, isAnimated = false),
                StickerItem("3", anim.absolutePath, isAnimated = true)
            ),
            animated = false
        )

        val rawStaticRes = WhatsAppExportValidator.validatePack(pack) { sticker ->
            File(sticker.filePath)
        }
        assertFalse(rawStaticRes.isValid)
        assertTrue(
            "Expected raw static served file rejection, got: ${rawStaticRes.errors}",
            rawStaticRes.errors.any { it.contains("must be valid animated WebP") }
        )

        val missingServedRes = WhatsAppExportValidator.validatePack(pack) { sticker ->
            if (sticker.isAnimated) anim else null
        }
        assertFalse(missingServedRes.isValid)
        assertTrue(
            "Expected missing served file rejection, got: ${missingServedRes.errors}",
            missingServedRes.errors.any { it.contains("missing or unreadable") }
        )
    }

    @Test
    fun testPackNameValidationRules() {
        // Direct repository validation helper
        assertNotNull(StickerRepository.validatePackName(""))
        assertNotNull(StickerRepository.validatePackName("   \t  "))
        assertNull(StickerRepository.validatePackName("A".repeat(128)))
        assertNull(StickerRepository.validatePackName("  ${"A".repeat(128)}  "))
        assertNotNull(StickerRepository.validatePackName("A".repeat(129)))
        assertNotNull(StickerRepository.validatePackName("Pack\nLine"))
        assertNotNull(StickerRepository.validatePackName("Pack\rReturn"))
        assertNotNull(StickerRepository.validatePackName("Pack\tTab"))
        assertNotNull(StickerRepository.validatePackName("Pack\u0000Null"))
        assertNull(StickerRepository.validatePackName("Stiker Lucu 🔥😊 日本語"))

        // Validator enforces identical rule
        val tray = writeFile("tray_name.png", buildPng(96, 96))
        val stat = writeFile("stat_name.webp", buildStaticVp8lWebP(512, 512))
        val basePack = StickerPack(
            identifier = "name_test",
            name = "Valid",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = listOf(
                StickerItem("1", stat.absolutePath),
                StickerItem("2", stat.absolutePath),
                StickerItem("3", stat.absolutePath)
            )
        )

        assertTrue(WhatsAppExportValidator.validatePack(basePack.copy(name = "A".repeat(128))).isValid)
        assertTrue(WhatsAppExportValidator.validatePack(basePack.copy(name = "Stiker Lucu 🔥😊 日本語")).isValid)
        assertFalse(WhatsAppExportValidator.validatePack(basePack.copy(name = "   ")).isValid)
        assertFalse(WhatsAppExportValidator.validatePack(basePack.copy(name = "A".repeat(129))).isValid)
        assertFalse(WhatsAppExportValidator.validatePack(basePack.copy(name = "Bad\nName")).isValid)
        assertFalse(WhatsAppExportValidator.validatePack(basePack.copy(name = "Bad\u0000Name")).isValid)
    }

    @Test
    fun testZeroByteFilesRejected() {
        val tray = writeFile("tray.png", ByteArray(0))
        val empty = writeFile("empty.webp", ByteArray(0))

        val pack = StickerPack(
            identifier = "empty_pack",
            name = "Empty",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", empty.absolutePath),
                StickerItem("2", empty.absolutePath),
                StickerItem("3", empty.absolutePath)
            )
        )

        val result = WhatsAppExportValidator.validatePack(pack)
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("Tray icon file is empty") })
        assertTrue(result.errors.any { it.contains("file is empty") })
    }

    @Test
    fun testInvalidMetadataUrlsAndEmojisRejected() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val stat = writeFile("stat.webp", buildStaticVp8lWebP(512, 512))

        val pack = StickerPack(
            identifier = "bad/../id",
            name = "x".repeat(129),
            publisher = "   ",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", stat.absolutePath, emojis = listOf("abc")),
                StickerItem("2", stat.absolutePath, emojis = emptyList()),
                StickerItem("3", stat.absolutePath, emojis = listOf("🙂", "🔥", "⭐", "❤️"))
            ),
            androidPlayStoreLink = "https://example.com/not-play",
            iosAppStoreLink = "https://example.com/not-itunes",
            publisherEmail = "not-an-email",
            imageDataVersion = 0L
        )

        val result = WhatsAppExportValidator.validatePack(pack)
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("Invalid pack identifier") })
        assertTrue(result.errors.any { it.contains("Pack name") })
        assertTrue(result.errors.any { it.contains("Publisher name") })
        assertTrue(result.errors.any { it.contains("image_data_version") })
        assertTrue(result.errors.any { it.contains("play.google.com") })
        assertTrue(result.errors.any { it.contains("itunes.apple.com") })
        assertTrue(result.errors.any { it.contains("publisher email") })
        assertTrue(result.errors.any { it.contains("invalid emoji") })
        assertTrue(result.errors.any { it.contains("1..3 emojis") })
    }

    @Test
    fun testStaticWebPByteRules() {
        assertNull(WhatsAppExportValidator.validateStaticWebPBytes(buildStaticVp8lWebP(512, 512)))
        assertNull(WhatsAppExportValidator.validateStaticWebPBytes(buildStaticVp8xWebP(512, 512)))
        assertNull(WhatsAppExportValidator.validateStaticWebPBytes(buildStaticVp8WebP(512, 512)))

        // Wrong dimensions
        assertNotNull(WhatsAppExportValidator.validateStaticWebPBytes(buildStaticVp8lWebP(511, 512)))
        // Oversized (> 100 KB)
        val oversized = ByteArray(100 * 1024 + 1)
        assertNotNull(WhatsAppExportValidator.validateStaticWebPBytes(oversized))
        // Animated WebP rejected by static validator
        assertNotNull(WhatsAppExportValidator.validateStaticWebPBytes(buildAnimatedWebP(512, 512, listOf(100))))
        // Trailing garbage bytes rejected
        val trailing = buildStaticVp8lWebP(512, 512) + byteArrayOf(0x01, 0x02, 0x03, 0x04)
        assertNotNull(WhatsAppExportValidator.validateStaticWebPBytes(trailing))
        // Truncated input never throws
        for (len in 0..20) {
            assertNotNull(WhatsAppExportValidator.validateStaticWebPBytes(ByteArray(len)))
        }
    }

    @Test
    fun testAnimatedWebPByteRules() {
        assertNull(WhatsAppExportValidator.validateAnimatedWebPBytes(buildAnimatedWebP(512, 512, listOf(8, 9992))))

        // Missing VP8X anim flag
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(512, 512, listOf(100), includeVp8xAnimFlag = false)
            )
        )
        // Missing ANIM chunk
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(512, 512, listOf(100), includeAnimChunk = false)
            )
        )
        // Zero ANMF frames
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(512, 512, emptyList())
            )
        )
        // Frame duration < 8ms
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(512, 512, listOf(7, 100))
            )
        )
        // Total duration > 10_000ms
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(512, 512, listOf(5000, 5001))
            )
        )
        // Wrong dimensions
        assertNotNull(
            WhatsAppExportValidator.validateAnimatedWebPBytes(
                buildAnimatedWebP(256, 256, listOf(100))
            )
        )
        // Oversized (> 500 KB)
        assertNotNull(WhatsAppExportValidator.validateAnimatedWebPBytes(ByteArray(500 * 1024 + 1)))
    }

    @Test
    fun testTrayIconByteRules() {
        assertNull(WhatsAppExportValidator.validateTrayIconBytes(buildPng(96, 96)))
        assertNull(WhatsAppExportValidator.validateTrayIconBytes(buildStaticVp8lWebP(96, 96)))
        assertNotNull(WhatsAppExportValidator.validateTrayIconBytes(buildPng(95, 96)))
        assertNotNull(WhatsAppExportValidator.validateTrayIconBytes(buildStaticVp8lWebP(100, 100)))
        assertNotNull(WhatsAppExportValidator.validateTrayIconBytes(buildAnimatedWebP(96, 96, listOf(100))))
        assertNotNull(WhatsAppExportValidator.validateTrayIconBytes(ByteArray(50 * 1024 + 1)))
        assertNotNull(WhatsAppExportValidator.validateTrayIconBytes(byteArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun testM4aAndOpusSoundByteRules() {
        // Valid M4A (version 0 and version 1 mvhd)
        assertNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L), "m4a"))
        assertNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(10_000L, useV1 = true), "m4a"))
        // Invalid M4A: edit list, >10s, missing ftyp, non-'M4A ' brand, oversized, truncated
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, includeEdts = true), "m4a"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(10_001L), "m4a"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(0L), "m4a"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, includeFtyp = false), "m4a"))
        val mp42Err = WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, majorBrand = "mp42"), "m4a")
        assertNotNull("Expected ftyp major_brand 'mp42' to be rejected", mp42Err)
        assertTrue("Expected message mentioning 'M4A ', got: $mp42Err", mp42Err!!.contains("M4A "))
        val isomErr = WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, majorBrand = "isom"), "m4a")
        assertNotNull("Expected ftyp major_brand 'isom' to be rejected", isomErr)
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(ByteArray(256 * 1024 + 1), "m4a"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(byteArrayOf(0, 0, 0, 4), "m4a"))

        // Valid Opus
        assertNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(3000L), "opus"))
        assertNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(10_000L), "opus"))
        // Invalid Opus: missing OpusHead, sequence gap, decreasing granule, serial mismatch, >10s
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(3000L, validOpusHead = false), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(3000L, audioPageSeq = 5L), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(3000L, decreasingGranule = true), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(3000L, audioSerial = 99L), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(10_001L), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(ByteArray(256 * 1024 + 1), "opus"))
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(ByteArray(10), "opus"))

        // Unsupported extension
        assertNotNull(WhatsAppExportValidator.validateSoundBytes(buildOpus(1000L), "mp3"))
    }

    @Test
    fun testM4aHeaderlessQuickTimeMetaAndFullBoxMeta() {
        // Exact Android MediaMuxer layout: 'meta' immediately followed by 'hdlr' ('mdta') with NO 4-byte version+flags
        val qtHdlrPayload = ByteArray(25).apply {
            // version/flags (4) + pre_defined (4) + handler_type 'mdta' (4) + reserved (12) + name terminator (1)
            "mdta".toByteArray(Charsets.US_ASCII).copyInto(this, 8)
        }
        val qtKeysPayload = ByteArray(8)
        val qtIlstPayload = ByteArray(8)
        val qtMeta = mp4Box(
            "meta",
            mp4Box("hdlr", qtHdlrPayload) + mp4Box("keys", qtKeysPayload) + mp4Box("ilst", qtIlstPayload)
        )
        assertNull(
            "Headerless QuickTime meta box written by Android MediaMuxer must be accepted",
            WhatsAppExportValidator.validateSoundBytes(buildM4a(4713L, extraMoovBoxes = qtMeta), "m4a")
        )

        // Standard ISO BMFF FullBox 'meta' (4-byte version+flags = 0x00000000 before child 'hdlr')
        val fullBoxMeta = mp4Box("meta", ByteArray(4) + mp4Box("hdlr", qtHdlrPayload))
        assertNull(
            "Standard ISO BMFF FullBox meta box must continue to be accepted",
            WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, extraMoovBoxes = fullBoxMeta), "m4a")
        )

        // Forbidden edts/elst nested inside headerless QuickTime meta MUST still be rejected
        val qtMetaWithEdts = mp4Box(
            "meta",
            mp4Box("hdlr", qtHdlrPayload) + mp4Box("edts", mp4Box("elst", ByteArray(16)))
        )
        assertNotNull(
            "Headerless meta box containing edts/elst must still be rejected",
            WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, extraMoovBoxes = qtMetaWithEdts), "m4a")
        )

        // Forbidden edts/elst nested inside FullBox meta MUST still be rejected
        val fullBoxMetaWithEdts = mp4Box(
            "meta",
            ByteArray(4) + mp4Box("hdlr", qtHdlrPayload) + mp4Box("edts", mp4Box("elst", ByteArray(16)))
        )
        assertNotNull(
            "FullBox meta box containing edts/elst must still be rejected",
            WhatsAppExportValidator.validateSoundBytes(buildM4a(2500L, extraMoovBoxes = fullBoxMetaWithEdts), "m4a")
        )
    }

    @Test
    fun testInvalidOptionalSidecarAudioDoesNotBlockPackExport() {
        val tray = writeFile("tray.png", buildPng(96, 96))
        val stat = writeFile("stat.webp", buildStaticVp8lWebP(512, 512))
        val badM4a = writeFile("bad.m4a", buildM4a(2000L, includeEdts = true))

        val pack = StickerPack(
            identifier = "pack_with_bad_sidecar",
            name = "Sidecar Pack",
            publisher = "Author",
            trayImageFile = tray.absolutePath,
            stickers = mutableListOf(
                StickerItem("1", stat.absolutePath, audioPath = badM4a.absolutePath, hasAudio = true, audioDurationMs = 2000L),
                StickerItem("2", stat.absolutePath),
                StickerItem("3", stat.absolutePath)
            )
        )
        val result = WhatsAppExportValidator.validatePack(pack)
        assertTrue("Non-compliant optional sidecar should be omitted, not block pack: ${result.errors}", result.isValid)
        assertEquals(0, result.errors.size)
    }

    // --- Real minimal binary builders ---

    private fun writeFile(name: String, bytes: ByteArray): File {
        return tempFolder.newFile(name).apply { writeBytes(bytes) }
    }

    private fun buildPng(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        out.write(u32BE(13L))
        out.write("IHDR".toByteArray(Charsets.US_ASCII))
        out.write(u32BE(width.toLong()))
        out.write(u32BE(height.toLong()))
        out.write(byteArrayOf(8, 6, 0, 0, 0)) // 8-bit RGBA
        out.write(byteArrayOf(0, 0, 0, 0)) // dummy CRC
        return out.toByteArray()
    }

    private fun buildStaticVp8lWebP(width: Int, height: Int): ByteArray {
        val wMinus1 = width - 1
        val hMinus1 = height - 1
        val bits = (wMinus1 and 0x3FFF) or ((hMinus1 and 0x3FFF) shl 14)
        val payload = ByteArray(5).apply {
            this[0] = 0x2F
            writeU32LE(this, 1, bits.toLong() and 0xFFFFFFFFL)
        }
        return wrapRiffWebP(webpChunk("VP8L", payload))
    }

    private fun buildStaticVp8WebP(width: Int, height: Int): ByteArray {
        val payload = ByteArray(10).apply {
            this[0] = 0x00 // keyframe bit 0
            this[3] = 0x9D.toByte()
            this[4] = 0x01
            this[5] = 0x2A
            writeU16LE(this, 6, width and 0x3FFF)
            writeU16LE(this, 8, height and 0x3FFF)
        }
        return wrapRiffWebP(webpChunk("VP8 ", payload))
    }

    private fun buildStaticVp8xWebP(width: Int, height: Int): ByteArray {
        val vp8x = ByteArray(10).apply {
            this[0] = 0x10 // alpha bit only, no animation bit
            writeU24LE(this, 4, width - 1)
            writeU24LE(this, 7, height - 1)
        }
        val dummyVp8l = ByteArray(5).apply {
            this[0] = 0x2F
            val bits = ((width - 1) and 0x3FFF) or (((height - 1) and 0x3FFF) shl 14)
            writeU32LE(this, 1, bits.toLong() and 0xFFFFFFFFL)
        }
        return wrapRiffWebP(webpChunk("VP8X", vp8x) + webpChunk("VP8L", dummyVp8l))
    }

    private fun buildAnimatedWebP(
        width: Int,
        height: Int,
        frameDurationsMs: List<Int>,
        includeVp8xAnimFlag: Boolean = true,
        includeAnimChunk: Boolean = true
    ): ByteArray {
        val chunks = ByteArrayOutputStream()
        val vp8x = ByteArray(10).apply {
            this[0] = if (includeVp8xAnimFlag) 0x02 else 0x00
            writeU24LE(this, 4, width - 1)
            writeU24LE(this, 7, height - 1)
        }
        chunks.write(webpChunk("VP8X", vp8x))
        if (includeAnimChunk) {
            chunks.write(webpChunk("ANIM", ByteArray(6)))
        }
        for (duration in frameDurationsMs) {
            val anmfHeader = ByteArray(16).apply {
                writeU24LE(this, 0, 0)
                writeU24LE(this, 3, 0)
                writeU24LE(this, 6, width - 1)
                writeU24LE(this, 9, height - 1)
                writeU24LE(this, 12, duration)
                this[15] = 0
            }
            chunks.write(webpChunk("ANMF", anmfHeader))
        }
        return wrapRiffWebP(chunks.toByteArray())
    }

    private fun wrapRiffWebP(bodyChunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(u32LE((4 + bodyChunks.size).toLong()))
        out.write("WEBP".toByteArray(Charsets.US_ASCII))
        out.write(bodyChunks)
        return out.toByteArray()
    }

    private fun webpChunk(fourCC: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(fourCC.toByteArray(Charsets.US_ASCII))
        out.write(u32LE(payload.size.toLong()))
        out.write(payload)
        if ((payload.size and 1) != 0) {
            out.write(0)
        }
        return out.toByteArray()
    }

    private fun buildM4a(
        durationMs: Long,
        timescale: Long = 1000L,
        includeFtyp: Boolean = true,
        includeEdts: Boolean = false,
        useV1: Boolean = false,
        extraMoovBoxes: ByteArray = ByteArray(0),
        majorBrand: String = "M4A "
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (includeFtyp) {
            out.write(mp4Box("ftyp", majorBrand.toByteArray(Charsets.US_ASCII) + ByteArray(4)))
        }
        val mvhdPayload = if (useV1) {
            ByteArray(32).apply {
                this[0] = 1
                writeU32BE(this, 20, timescale)
                writeU64BE(this, 24, (durationMs * timescale) / 1000L)
            }
        } else {
            ByteArray(20).apply {
                this[0] = 0
                writeU32BE(this, 12, timescale)
                writeU32BE(this, 16, (durationMs * timescale) / 1000L)
            }
        }
        val moovChildren = ByteArrayOutputStream().apply {
            write(mp4Box("mvhd", mvhdPayload))
            if (includeEdts) {
                write(mp4Box("trak", mp4Box("edts", mp4Box("elst", ByteArray(16)))))
            }
            if (extraMoovBoxes.isNotEmpty()) {
                write(extraMoovBoxes)
            }
        }
        out.write(mp4Box("moov", moovChildren.toByteArray()))
        return out.toByteArray()
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        writeU32BE(out, 0, out.size.toLong())
        type.toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun buildOpus(
        durationMs: Long,
        preSkip: Int = 312,
        validOpusHead: Boolean = true,
        audioPageSeq: Long = 2L,
        decreasingGranule: Boolean = false,
        audioSerial: Long = 77L
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val headPayload = ByteArray(19).apply {
            (if (validOpusHead) "OpusHead" else "NotOpusH").toByteArray(Charsets.US_ASCII).copyInto(this, 0)
            this[8] = 1
            this[9] = 1
            writeU16LE(this, 10, preSkip)
        }
        val tagsPayload = "OpusTags".toByteArray(Charsets.US_ASCII) + ByteArray(8)
        val samples = preSkip.toLong() + (durationMs * 48L)
        out.write(oggPage(0x02, 0L, 77L, 0L, headPayload))
        if (decreasingGranule) {
            out.write(oggPage(0x00, 100_000L, 77L, 1L, tagsPayload))
            out.write(oggPage(0x04, 50_000L, audioSerial, audioPageSeq, byteArrayOf(1, 2, 3)))
        } else {
            out.write(oggPage(0x00, 0L, 77L, 1L, tagsPayload))
            out.write(oggPage(0x04, samples, audioSerial, audioPageSeq, byteArrayOf(1, 2, 3)))
        }
        return out.toByteArray()
    }

    private fun oggPage(
        headerType: Int,
        granule: Long,
        serial: Long,
        pageSeq: Long,
        payload: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray(Charsets.US_ASCII))
        out.write(0)
        out.write(headerType)
        for (i in 0 until 8) out.write(((granule shr (i * 8)) and 0xFFL).toInt())
        for (i in 0 until 4) out.write(((serial shr (i * 8)) and 0xFFL).toInt())
        for (i in 0 until 4) out.write(((pageSeq shr (i * 8)) and 0xFFL).toInt())
        out.write(byteArrayOf(0, 0, 0, 0))
        out.write(1)
        out.write(payload.size)
        out.write(payload)
        return out.toByteArray()
    }

    private fun u32LE(value: Long): ByteArray = ByteArray(4).also { writeU32LE(it, 0, value) }
    private fun u32BE(value: Long): ByteArray = ByteArray(4).also { writeU32BE(it, 0, value) }

    private fun writeU16LE(buf: ByteArray, off: Int, value: Int) {
        buf[off] = (value and 0xFF).toByte()
        buf[off + 1] = ((value shr 8) and 0xFF).toByte()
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

    private fun writeU32BE(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value shr 24) and 0xFFL).toByte()
        buf[off + 1] = ((value shr 16) and 0xFFL).toByte()
        buf[off + 2] = ((value shr 8) and 0xFFL).toByte()
        buf[off + 3] = (value and 0xFFL).toByte()
    }

    private fun writeU64BE(buf: ByteArray, off: Int, value: Long) {
        for (i in 0 until 8) {
            buf[off + i] = ((value shr ((7 - i) * 8)) and 0xFFL).toByte()
        }
    }
}
