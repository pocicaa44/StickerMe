package com.example.stickerme.provider

import com.example.stickerme.BuildConfig
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.data.TestRepoEnv
import com.example.stickerme.utils.WhatsAppExportValidator
import com.example.stickerme.utils.WhatsAppExporter
import org.junit.Assert.assertArrayEquals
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

class StickerContentProviderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testSingleAuthoritySource() {
        assertEquals(BuildConfig.STICKER_CONTENT_PROVIDER_AUTHORITY, StickerContentProvider.AUTHORITY)
        assertEquals(BuildConfig.STICKER_CONTENT_PROVIDER_AUTHORITY, WhatsAppExporter.AUTHORITY)
        assertEquals("com.example.stickerme.stickercontentprovider", StickerContentProvider.AUTHORITY)
    }

    @Test
    fun testExact13MetadataColumnsInOfficialOrder() {
        val expected = arrayOf(
            "sticker_pack_identifier",
            "sticker_pack_name",
            "sticker_pack_publisher",
            "sticker_pack_icon",
            "android_play_store_link",
            "ios_app_download_link",
            "sticker_pack_publisher_email",
            "sticker_pack_publisher_website",
            "sticker_pack_privacy_policy_website",
            "sticker_pack_license_agreement_website",
            "image_data_version",
            "whatsapp_will_not_cache_stickers",
            "animated_sticker_pack"
        )
        assertEquals(13, StickerContentProvider.METADATA_COLUMNS.size)
        assertArrayEquals(expected, StickerContentProvider.METADATA_COLUMNS)
        assertEquals("ios_app_download_link", StickerContentProvider.METADATA_COLUMNS[5])
    }

    @Test
    fun testBuildMetadataRowUsesFilenameOnlyAndExactTypes() {
        val pack = StickerPack(
            identifier = "pack_01",
            name = "My Pack",
            publisher = "Dewanto",
            trayImageFile = "/data/user/0/com.example.stickerme/files/packs/pack_01/tray.webp",
            stickers = listOf(
                StickerItem(
                    id = "a1",
                    filePath = "/data/user/0/com.example.stickerme/files/packs/pack_01/stickers/a1.webp",
                    isAnimated = true
                )
            ),
            androidPlayStoreLink = "https://play.google.com/store/apps/details?id=com.example.stickerme",
            iosAppStoreLink = "https://itunes.apple.com/app/id123456",
            imageDataVersion = 7L,
            animated = true,
            publisherEmail = "dev@example.com",
            publisherWebsite = "https://example.com",
            privacyPolicyWebsite = "https://example.com/privacy",
            licenseAgreementWebsite = "https://example.com/license"
        )
        val row = StickerContentProvider.buildMetadataRow(pack)
        assertEquals(13, row.size)
        assertEquals("pack_01", row[0])
        assertEquals("My Pack", row[1])
        assertEquals("Dewanto", row[2])
        assertEquals("tray.webp", row[3])
        assertEquals("https://play.google.com/store/apps/details?id=com.example.stickerme", row[4])
        assertEquals("https://itunes.apple.com/app/id123456", row[5])
        assertEquals("dev@example.com", row[6])
        assertEquals("https://example.com", row[7])
        assertEquals("https://example.com/privacy", row[8])
        assertEquals("https://example.com/license", row[9])
        assertEquals("7", row[10])
        assertEquals(0, row[11])
        assertEquals(1, row[12])
    }

    @Test
    fun testBuildMetadataRowWindowsPathAndStaticPack() {
        val pack = StickerPack(
            identifier = "static_pack",
            name = "Static",
            publisher = "Author",
            trayImageFile = "C:\\app\\files\\packs\\static_pack\\tray.png",
            imageDataVersion = 2L,
            animated = false
        )
        val row = StickerContentProvider.buildMetadataRow(pack)
        assertEquals("tray.png", row[3])
        assertEquals("2", row[10])
        assertEquals(0, row[11])
        assertEquals(0, row[12])
    }

    @Test
    fun testAllFourOfficialRoutesAndRejectLegacyOrTraversal() {
        assertEquals(
            StickerProviderRoute.MetadataAll,
            StickerContentProvider.resolveRouteFromSegments(listOf("metadata"))
        )
        assertEquals(
            StickerProviderRoute.MetadataPack("pack_1"),
            StickerContentProvider.resolveRouteFromSegments(listOf("metadata", "pack_1"))
        )
        assertEquals(
            StickerProviderRoute.Stickers("pack_1"),
            StickerContentProvider.resolveRouteFromSegments(listOf("stickers", "pack_1"))
        )
        assertEquals(
            StickerProviderRoute.StickersAsset("pack_1", "01.webp"),
            StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "pack_1", "01.webp"))
        )

        // Legacy routes removed
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("sticker_packs")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("sticker_pack_file", "pack_1", "01.webp")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("tray_image", "pack_1")))

        // Traversal & malformed routes rejected
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "pack_1", "../secret")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "..", "01.webp")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "pack_1", "sub/01.webp")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "pack_1", "a\\b.webp")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("stickers_asset", "pack_1", "bad\u0000.webp")))
        assertNull(StickerContentProvider.resolveRouteFromSegments(listOf("metadata", "   ")))
    }

    @Test
    fun testExactOfficialMimeTypes() {
        val auth = StickerContentProvider.AUTHORITY
        assertEquals(
            "vnd.android.cursor.dir/vnd.$auth.metadata",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.MetadataAll, auth)
        )
        assertEquals(
            "vnd.android.cursor.item/vnd.$auth.metadata",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.MetadataPack("p1"), auth)
        )
        assertEquals(
            "vnd.android.cursor.dir/vnd.$auth.stickers",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.Stickers("p1"), auth)
        )
        assertEquals(
            "image/webp",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.StickersAsset("p1", "01.webp"), auth)
        )
        assertEquals(
            "image/png",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.StickersAsset("p1", "tray.png"), auth)
        )
        assertEquals(
            "audio/ogg",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.StickersAsset("p1", "s1.opus"), auth)
        )
        assertEquals(
            "audio/mp4",
            StickerContentProvider.resolveMimeType(StickerProviderRoute.StickersAsset("p1", "s1.m4a"), auth)
        )
        assertNull(
            StickerContentProvider.resolveMimeType(StickerProviderRoute.StickersAsset("p1", "notes.txt"), auth)
        )
        assertNull(StickerContentProvider.resolveMimeType(null, auth))
    }

    @Test
    fun testStickersTableSilentAndEmptyEmojiNotHidden() {
        val pack = StickerPack(
            identifier = "silent_pack",
            name = "Silent",
            publisher = "Dev",
            trayImageFile = "/files/packs/silent_pack/tray.webp",
            stickers = mutableListOf(
                StickerItem("1", "/files/packs/silent_pack/stickers/01.webp", emojis = listOf("🙂", "🔥", "❤️", "😂")),
                StickerItem("2", "/files/packs/silent_pack/stickers/02.webp", emojis = emptyList())
            )
        )
        val table = StickerContentProvider.buildStickersTable(pack) { _, _ -> null }
        assertArrayEquals(arrayOf("sticker_file_name", "sticker_emoji"), table.columns)
        assertEquals(2, table.rows.size)
        assertArrayEquals(arrayOf<Any?>("01.webp", "🙂,🔥,❤️"), table.rows[0])
        assertArrayEquals(arrayOf<Any?>("02.webp", ""), table.rows[1])
    }

    @Test
    fun testStickersTableIncludesValidSoundAndOmitsInvalidSound() {
        val validOpus = tempFolder.newFile("s1.opus").apply {
            writeBytes(buildMinimalValidOpus(durationMs = 2000L))
        }
        val badM4aWithEditList = tempFolder.newFile("s2.m4a").apply {
            writeBytes(buildM4aWithEditList(durationMs = 2000L))
        }
        val files = mapOf(
            "s1.opus" to validOpus,
            "s2.m4a" to badM4aWithEditList
        )

        val pack = StickerPack(
            identifier = "sound_pack",
            name = "Sound Pack",
            publisher = "Dev",
            trayImageFile = "/files/packs/sound_pack/tray.webp",
            stickers = mutableListOf(
                StickerItem(
                    id = "1",
                    filePath = "/files/packs/sound_pack/stickers/01.webp",
                    emojis = listOf("🔊"),
                    audioPath = validOpus.absolutePath,
                    audioDurationMs = 2000L,
                    hasAudio = true
                ),
                StickerItem(
                    id = "2",
                    filePath = "/files/packs/sound_pack/stickers/02.webp",
                    emojis = listOf("🎵"),
                    audioPath = badM4aWithEditList.absolutePath,
                    audioDurationMs = 2000L,
                    hasAudio = true
                ),
                StickerItem(
                    id = "3",
                    filePath = "/files/packs/sound_pack/stickers/03.webp",
                    emojis = listOf("🙂"),
                    hasAudio = false
                )
            )
        )

        val table = StickerContentProvider.buildStickersTable(pack) { _, name -> files[name] }
        assertArrayEquals(
            arrayOf("sticker_file_name", "sticker_emoji", "sticker_sound_file_name"),
            table.columns
        )
        assertArrayEquals(arrayOf<Any?>("01.webp", "🔊", "s1.opus"), table.rows[0])
        assertArrayEquals(arrayOf<Any?>("02.webp", "🎵", null), table.rows[1])
        assertArrayEquals(arrayOf<Any?>("03.webp", "🙂", null), table.rows[2])
    }

    @Test
    fun testStickersTableDropsSoundColumnWhenOnlyInvalidSoundExists() {
        val badM4a = tempFolder.newFile("bad.m4a").apply {
            writeBytes(buildM4aWithEditList(durationMs = 1500L))
        }
        val pack = StickerPack(
            identifier = "bad_sound_pack",
            name = "Bad Sound",
            publisher = "Dev",
            trayImageFile = "/files/packs/bad_sound_pack/tray.webp",
            stickers = mutableListOf(
                StickerItem(
                    id = "1",
                    filePath = "/files/packs/bad_sound_pack/stickers/01.webp",
                    emojis = listOf("🙂"),
                    audioPath = badM4a.absolutePath,
                    audioDurationMs = 1500L,
                    hasAudio = true
                )
            )
        )
        val table = StickerContentProvider.buildStickersTable(pack) { _, _ -> badM4a }
        assertArrayEquals(arrayOf("sticker_file_name", "sticker_emoji"), table.columns)
        assertArrayEquals(arrayOf<Any?>("01.webp", "🙂"), table.rows[0])
    }

    @Test
    fun testReadOnlyModeAndCanonicalPathTraversalGuard() {
        assertTrue(StickerContentProvider.isReadOnlyMode("r"))
        assertFalse(StickerContentProvider.isReadOnlyMode("w"))
        assertFalse(StickerContentProvider.isReadOnlyMode("rw"))
        assertFalse(StickerContentProvider.isReadOnlyMode("rwt"))
        assertFalse(StickerContentProvider.isReadOnlyMode(""))

        val packDir = tempFolder.newFolder("packs", "pack_a")
        val insideFile = File(packDir, "01.webp").apply { writeText("ok") }
        val outsideFile = tempFolder.newFile("secret.txt").apply { writeText("nope") }
        val traversalFile = File(packDir, "../../secret.txt")

        assertNotNull(insideFile)
        assertTrue(StickerContentProvider.isWithinCanonicalDirectory(packDir, insideFile))
        assertFalse(StickerContentProvider.isWithinCanonicalDirectory(packDir, outsideFile))
        assertFalse(StickerContentProvider.isWithinCanonicalDirectory(packDir, traversalFile))
    }

    @Test
    fun testBuildMetadataRowUsesEffectiveAnimatedNotStaleFlag() {
        val mixedStaleFalse = StickerPack(
            identifier = "mixed_false",
            name = "Mixed",
            publisher = "Dev",
            trayImageFile = "/files/packs/mixed_false/tray.webp",
            stickers = listOf(
                StickerItem("1", "/files/packs/mixed_false/stickers/s1.webp", isAnimated = false),
                StickerItem("2", "/files/packs/mixed_false/stickers/v1.webp", isAnimated = true)
            ),
            animated = false
        )
        assertEquals(1, StickerContentProvider.buildMetadataRow(mixedStaleFalse)[12])

        val staticStaleTrue = StickerPack(
            identifier = "static_true",
            name = "Static",
            publisher = "Dev",
            trayImageFile = "/files/packs/static_true/tray.webp",
            stickers = listOf(
                StickerItem("1", "/files/packs/static_true/stickers/s1.webp", isAnimated = false)
            ),
            animated = true
        )
        assertEquals(0, StickerContentProvider.buildMetadataRow(staticStaleTrue)[12])

        val emptyStaleTrue = StickerPack(
            identifier = "empty_true",
            name = "Empty",
            publisher = "Dev",
            trayImageFile = "/files/packs/empty_true/tray.webp",
            stickers = emptyList(),
            animated = true
        )
        assertEquals(0, StickerContentProvider.buildMetadataRow(emptyStaleTrue)[12])
    }

    @Test
    fun testMixedPackServesFromWaAnimCacheInvalidatesAndNeverServesRawStatic() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_cache"))
        val staticBytes = TestRepoEnv.buildStaticVp8lWebP(512, 512)
        val animBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(100, 200))
        val adaptedBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(500, 500))

        var convertCalls = 0
        var shouldFail = false
        val repo = StickerRepository(env.context) { _, target ->
            convertCalls++
            if (shouldFail) {
                Result.failure(IllegalStateException("forced conversion error"))
            } else {
                target.writeBytes(adaptedBytes)
                Result.success(Unit)
            }
        }

        val pack = repo.createPack("Campuran Test", "Dewanto").getOrThrow()
        val trayFile = File(repo.getTrayFilePath(pack.identifier)).apply {
            writeBytes(TestRepoEnv.buildStaticVp8lWebP(96, 96))
        }
        val staticFile = repo.allocateStickerFile(pack.identifier, "s1").apply {
            writeBytes(staticBytes)
            setLastModified(1_700_000_000_000L)
        }
        val videoFile = repo.allocateStickerFile(pack.identifier, "v1").apply {
            writeBytes(animBytes)
        }

        repo.addStickerToPack(
            pack.identifier,
            StickerItem("s1", staticFile.absolutePath, isAnimated = false),
            trayImagePath = trayFile.absolutePath
        ).getOrThrow()
        val mixed = repo.addStickerToPack(
            pack.identifier,
            StickerItem("v1", videoFile.absolutePath, isAnimated = true)
        ).getOrThrow()

        // Metadata emits animated_sticker_pack = 1
        assertEquals(1, StickerContentProvider.buildMetadataRow(mixed)[12])

        // First asset resolution converts and caches into wa_anim_cache/s1.webp
        val served1 = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(served1)
        assertEquals(1, convertCalls)
        assertTrue(served1!!.path.contains("wa_anim_cache"))
        assertNull(WhatsAppExportValidator.validateAnimatedWebPBytes(served1.readBytes()))
        // Original static file remains untouched
        assertArrayEquals(staticBytes, staticFile.readBytes())

        // Second call is a cache hit (no extra conversion)
        val served2 = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(served2)
        assertEquals(1, convertCalls)
        assertEquals(served1.canonicalPath, served2!!.canonicalPath)

        // Direct URI access to wa_anim_cache files is blocked
        assertNull(repo.getStickerAssetFile(pack.identifier, "wa_anim_cache/s1.webp"))
        assertNull(repo.getStickerAssetFile(pack.identifier, "s1.stamp"))

        // Changing mtime invalidates stamp -> re-converts
        staticFile.setLastModified(1_700_000_010_000L)
        val served3 = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(served3)
        assertEquals(2, convertCalls)

        // Converter failure on stale cache NEVER serves raw static WebP
        shouldFail = true
        staticFile.setLastModified(1_700_000_020_000L)
        val servedOnFail = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNull(servedOnFail)
        assertEquals(3, convertCalls)

        // Animated sticker continues serving original file directly
        val servedAnim = repo.getStickerAssetFile(pack.identifier, "v1.webp")
        assertNotNull(servedAnim)
        assertEquals(videoFile.canonicalPath, servedAnim!!.canonicalPath)

        // Deleting last video sticker reverts animated_sticker_pack to 0 and cleans wa_anim_cache
        val reverted = repo.deleteSticker(pack.identifier, "v1").getOrThrow()
        assertFalse(reverted.animated)
        assertFalse(reverted.isEffectivelyAnimated)
        assertEquals(0, StickerContentProvider.buildMetadataRow(reverted)[12])
        assertFalse(File(repo.getPackDir(pack.identifier), "wa_anim_cache").exists())

        val servedStaticAgain = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(servedStaticAgain)
        assertEquals(staticFile.canonicalPath, servedStaticAgain!!.canonicalPath)
        assertArrayEquals(staticBytes, servedStaticAgain.readBytes())
    }

    @Test
    fun testRenamePackKeepsIdentifierImmutableBumpsVersionAndReflectsInMetadata() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_rename"))
        val repo = StickerRepository(env.context)
        val created = repo.createPack("Pack Awal", "Dewanto").getOrThrow()
        val initialId = created.identifier
        val initialVersion = created.imageDataVersion

        // Reject invalid names
        assertTrue(repo.renamePack(initialId, "   ").isFailure)
        assertTrue(repo.renamePack(initialId, "x".repeat(129)).isFailure)
        assertTrue(repo.renamePack(initialId, "Bad\nName").isFailure)

        // No-op rename keeps version unchanged
        val unchanged = repo.renamePack(initialId, "  Pack Awal  ").getOrThrow()
        assertEquals(initialVersion, unchanged.imageDataVersion)

        // Valid Unicode/emoji rename bumps version + updatedAtMs and preserves identifier
        val renamed = repo.renamePack(initialId, "  Stiker Baru 🔥😊  ").getOrThrow()
        assertEquals(initialId, renamed.identifier)
        assertEquals("Stiker Baru 🔥😊", renamed.name)
        assertEquals(initialVersion + 1L, renamed.imageDataVersion)
        assertTrue(renamed.updatedAtMs > 0L)

        // Metadata immediately reflects new name and bumped version
        val reloaded = repo.getStickerPacks().single { it.identifier == initialId }
        val row = StickerContentProvider.buildMetadataRow(reloaded)
        assertEquals(initialId, row[0])
        assertEquals("Stiker Baru 🔥😊", row[1])
        assertEquals((initialVersion + 1L).toString(), row[10])
    }

    @Test
    fun testEmptyPackStickersTableReturnsZeroRows() {
        val emptyPack = StickerPack(
            identifier = "empty_after_reset",
            name = "Empty",
            publisher = "Dev",
            trayImageFile = "",
            stickers = emptyList()
        )
        val table = StickerContentProvider.buildStickersTable(emptyPack) { _, _ -> null }
        assertArrayEquals(StickerContentProvider.BASE_STICKER_COLUMNS, table.columns)
        assertTrue(table.rows.isEmpty())
    }

    @Test
    fun test30StickerTableResolvesWithoutNPlusOneJsonParses() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_30_provider"))
        val repo = StickerRepository(env.context)
        val staticBytes = TestRepoEnv.buildStaticVp8lWebP(512, 512)
        val opusBytes = buildMinimalValidOpus(durationMs = 1500L)
        val packId = "pack_30_audio"
        val trayFile = File(repo.getTrayFilePath(packId, "webp")).apply {
            writeBytes(TestRepoEnv.buildStaticVp8lWebP(96, 96))
        }

        // WhatsApp 2.26.49.97 hard-caps packs at 30 stickers.
        val items = (1..30).map { i ->
            val stickerFile = repo.allocateStickerFile(packId, "st_$i").apply {
                writeBytes(staticBytes)
            }
            val audioFile = repo.allocateAudioFile(packId, "st_$i", "opus").apply {
                writeBytes(opusBytes)
            }
            StickerItem(
                id = "st_$i",
                filePath = stickerFile.absolutePath,
                emojis = listOf("🔥"),
                audioPath = audioFile.absolutePath,
                audioDurationMs = 1500L,
                hasAudio = true
            )
        }
        repo.addStickerPack(
            StickerPack(
                identifier = packId,
                name = "Pack 30 Audio",
                publisher = "Dev",
                trayImageFile = trayFile.absolutePath,
                stickers = items
            )
        ).getOrThrow()

        // Fresh read parses JSON once; repeated reads and 30 asset lookups reuse cache & pre-resolved pack.
        val resolvedPack = repo.getPackById(packId)
        assertNotNull(resolvedPack)
        val parsesAfterLoad = repo.jsonParseCount
        assertEquals(1, parsesAfterLoad)

        // Repeated getStickerPacks() reuses in-memory cache (no re-parse)
        assertEquals(1, repo.getStickerPacks().size)
        assertEquals(parsesAfterLoad, repo.jsonParseCount)

        val table = StickerContentProvider.buildStickersTable(resolvedPack!!) { _, fileName ->
            repo.getStickerAssetFile(resolvedPack, fileName)
        }
        assertEquals(30, table.rows.size)
        assertArrayEquals(StickerContentProvider.STICKER_COLUMNS_WITH_SOUND, table.columns)
        assertEquals(parsesAfterLoad, repo.jsonParseCount)
        assertEquals("st_1.opus", table.rows[0][2])
        assertEquals("st_30.opus", table.rows[29][2])
    }

    @Test
    fun testWaAnimCacheV2StampFastHitAndFullValidationOnPrepare() {
        val env = TestRepoEnv(tempFolder.newFolder("repo_v2_stamp"))
        val staticBytes = TestRepoEnv.buildStaticVp8lWebP(512, 512)
        val animBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(100, 100))
        val adaptedBytes = TestRepoEnv.buildAnimatedWebP(512, 512, listOf(500, 500))

        var convertCalls = 0
        val repo = StickerRepository(env.context) { _, target ->
            convertCalls++
            target.writeBytes(adaptedBytes)
            Result.success(Unit)
        }

        val pack = repo.createPack("Stamp Pack", "Dev").getOrThrow()
        val staticFile = repo.allocateStickerFile(pack.identifier, "s1").apply {
            writeBytes(staticBytes)
            setLastModified(1_700_000_000_000L)
        }
        val videoFile = repo.allocateStickerFile(pack.identifier, "v1").apply {
            writeBytes(animBytes)
        }
        repo.addStickerToPack(pack.identifier, StickerItem("s1", staticFile.absolutePath)).getOrThrow()
        repo.addStickerToPack(
            pack.identifier,
            StickerItem("v1", videoFile.absolutePath, isAnimated = true)
        ).getOrThrow()

        val cached = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(cached)
        assertEquals(1, convertCalls)

        val stampFile = File(repo.getPackDir(pack.identifier), "wa_anim_cache/s1.stamp")
        val stampParts = stampFile.readText(Charsets.UTF_8).trim().split(':')
        assertEquals(5, stampParts.size)
        assertEquals("v2", stampParts[4])
        assertEquals(staticFile.length().toString(), stampParts[0])
        assertEquals(cached!!.length().toString(), stampParts[2])

        // Overwrite cached file with same length & mtime: fast stamp hit skips full WebP decode on read path
        val cachedMtime = cached.lastModified()
        cached.writeBytes(ByteArray(adaptedBytes.size) { 0x55 })
        cached.setLastModified(cachedMtime)
        assertEquals(adaptedBytes.size.toLong(), cached.length())

        val fastHit = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(fastHit)
        assertEquals(1, convertCalls)

        // preparePackForWhatsAppExport performs full validation, detects corruption, and re-converts
        repo.preparePackForWhatsAppExport(pack.identifier).getOrThrow()
        assertEquals(2, convertCalls)
        assertNull(WhatsAppExportValidator.validateAnimatedWebPBytes(cached.readBytes()))

        // Legacy v1 stamp remains backwards-compatible and passes full validation
        stampFile.writeText("${staticFile.length()}:${staticFile.lastModified()}:v1", Charsets.UTF_8)
        val legacyHit = repo.getStickerAssetFile(pack.identifier, "s1.webp")
        assertNotNull(legacyHit)
        assertEquals(2, convertCalls)
    }

    private fun buildMinimalValidOpus(durationMs: Long): ByteArray {
        val preSkip = 312
        val out = ByteArrayOutputStream()
        val opusHead = ByteArray(19).apply {
            "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(this, 0)
            this[8] = 1
            this[9] = 1
            this[10] = (preSkip and 0xFF).toByte()
            this[11] = ((preSkip shr 8) and 0xFF).toByte()
        }
        val opusTags = "OpusTags".toByteArray(Charsets.US_ASCII) + ByteArray(8)
        val audioSamples = preSkip.toLong() + (durationMs * 48L)
        out.write(oggPage(0x02, 0L, 42L, 0L, opusHead))
        out.write(oggPage(0x00, 0L, 42L, 1L, opusTags))
        out.write(oggPage(0x04, audioSamples, 42L, 2L, byteArrayOf(0x01, 0x02, 0x03, 0x04)))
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

    private fun buildM4aWithEditList(durationMs: Long): ByteArray {
        val ftyp = mp4Box("ftyp", "M4A ".toByteArray() + ByteArray(4))
        val mvhd = mp4Box(
            "mvhd",
            ByteArray(20).apply {
                writeU32BE(this, 12, 1000L)
                writeU32BE(this, 16, durationMs)
            }
        )
        val elst = mp4Box("elst", ByteArray(16))
        val edts = mp4Box("edts", elst)
        val trak = mp4Box("trak", edts)
        val moov = mp4Box("moov", mvhd + trak)
        return ftyp + moov
    }

    private fun mp4Box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        writeU32BE(out, 0, out.size.toLong())
        type.toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun writeU32BE(buf: ByteArray, off: Int, value: Long) {
        buf[off] = ((value shr 24) and 0xFFL).toByte()
        buf[off + 1] = ((value shr 16) and 0xFFL).toByte()
        buf[off + 2] = ((value shr 8) and 0xFFL).toByte()
        buf[off + 3] = (value and 0xFFL).toByte()
    }
}
