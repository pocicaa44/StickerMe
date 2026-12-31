package com.example.stickerme.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.stickerme.BuildConfig
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.utils.WhatsAppExportValidator
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

// Official WhatsApp Sticker ContentProvider Metadata Columns (exact order)
const val COLUMN_PACK_ID = "sticker_pack_identifier"
const val COLUMN_PACK_NAME = "sticker_pack_name"
const val COLUMN_PACK_PUBLISHER = "sticker_pack_publisher"
const val COLUMN_PACK_TRAY_ICON = "sticker_pack_icon"
const val COLUMN_ANDROID_PLAY_STORE_LINK = "android_play_store_link"
const val COLUMN_IOS_APP_DOWNLOAD_LINK = "ios_app_download_link"
const val COLUMN_PUBLISHER_EMAIL = "sticker_pack_publisher_email"
const val COLUMN_PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
const val COLUMN_PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
const val COLUMN_LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
const val COLUMN_IMAGE_DATA_VERSION = "image_data_version"
const val COLUMN_WHATSAPP_WILL_NOT_CACHE_STICKERS = "whatsapp_will_not_cache_stickers"
const val COLUMN_ANIMATED_STICKER_PACK = "animated_sticker_pack"

// Official WhatsApp Sticker ContentProvider Sticker Columns
const val COLUMN_STICKER_FILE_NAME = "sticker_file_name"
const val COLUMN_STICKER_EMOJI = "sticker_emoji"
const val COLUMN_STICKER_SOUND_FILE_NAME = "sticker_sound_file_name"

internal sealed class StickerProviderRoute {
    data object MetadataAll : StickerProviderRoute()
    data class MetadataPack(val packId: String) : StickerProviderRoute()
    data class Stickers(val packId: String) : StickerProviderRoute()
    data class StickersAsset(val packId: String, val fileName: String) : StickerProviderRoute()
}

internal data class StickersCursorTable(
    val columns: Array<String>,
    val rows: List<Array<Any?>>
)

class StickerContentProvider : ContentProvider() {

    private val repository: StickerRepository by lazy {
        StickerRepository(requireNotNull(context) { "StickerContentProvider context is null" })
    }

    override fun onCreate(): Boolean {
        Log.d(TAG, "onCreate initialized with authority=$AUTHORITY")
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        Log.d(TAG, "query uri=$uri")
        val route = matchUri(uri)
        return when (route) {
            is StickerProviderRoute.MetadataAll -> buildMetadataCursor(repository.getStickerPacks())
            is StickerProviderRoute.MetadataPack -> {
                val pack = repository.getPackById(route.packId)
                buildMetadataCursor(listOfNotNull(pack))
            }
            is StickerProviderRoute.Stickers -> {
                val pack = repository.getPackById(route.packId)
                val table = if (pack != null) {
                    buildStickersTable(
                        pack = pack,
                        soundFileResolver = { _, fileName ->
                            repository.getStickerAssetFile(pack, fileName)
                        }
                    )
                } else {
                    StickersCursorTable(BASE_STICKER_COLUMNS, emptyList())
                }
                MatrixCursor(table.columns).apply {
                    for (row in table.rows) {
                        addRow(row)
                    }
                }
            }
            is StickerProviderRoute.StickersAsset, null -> {
                Log.w(TAG, "query rejected unsupported URI: $uri")
                throw IllegalArgumentException("Unknown URI: $uri")
            }
        }
    }

    override fun getType(uri: Uri): String {
        Log.d(TAG, "getType uri=$uri")
        val route = matchUri(uri)
        return resolveMimeType(route, AUTHORITY)
            ?: run {
                Log.w(TAG, "getType rejected unsupported URI: $uri")
                throw IllegalArgumentException("Unknown or unsupported URI: $uri")
            }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        Log.d(TAG, "openFile uri=$uri mode=$mode")
        val file = resolveValidatedAssetFile(uri, mode)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        Log.d(TAG, "openAssetFile uri=$uri mode=$mode")
        val file = resolveValidatedAssetFile(uri, mode)
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0L, file.length())
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    private fun resolveValidatedAssetFile(uri: Uri, mode: String): File {
        if (!isReadOnlyMode(mode)) {
            Log.w(TAG, "Rejected non-read-only mode '$mode' for URI: $uri")
            throw SecurityException("StickerContentProvider is read-only; mode '$mode' is forbidden.")
        }
        val route = matchUri(uri)
        if (route !is StickerProviderRoute.StickersAsset) {
            Log.e(TAG, "openAssetFile/openFile rejected non-asset URI: $uri")
            throw FileNotFoundException("Asset URI not supported: $uri")
        }
        if (!isSafeSingleFileName(route.fileName)) {
            Log.e(TAG, "Blocked unsafe asset file name '${route.fileName}' for URI: $uri")
            throw FileNotFoundException("Invalid sticker asset name for URI: $uri")
        }
        val ext = route.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in ALLOWED_ASSET_EXTENSIONS) {
            Log.e(TAG, "Blocked unsupported asset extension '.$ext' for URI: $uri")
            throw FileNotFoundException("Unsupported sticker asset extension '.$ext'")
        }
        val file = repository.getStickerAssetFile(route.packId, route.fileName)
        if (file == null || !file.exists() || !file.isFile || file.length() <= 0L) {
            Log.e(
                TAG,
                "Asset missing or empty for URI='$uri' (packId='${route.packId}', fileName='${route.fileName}')"
            )
            throw FileNotFoundException(
                "Sticker asset not found or empty: ${route.packId}/${route.fileName}"
            )
        }
        return file
    }

    private fun buildMetadataCursor(packs: List<StickerPack>): Cursor {
        return MatrixCursor(METADATA_COLUMNS).apply {
            for (pack in packs) {
                addRow(buildMetadataRow(pack))
            }
        }
    }

    private fun matchUri(uri: Uri): StickerProviderRoute? {
        val code = URI_MATCHER.match(uri)
        if (code == UriMatcher.NO_MATCH) {
            return null
        }
        val segments = uri.pathSegments ?: return null
        return resolveRouteFromSegments(segments)
    }

    companion object {
        private const val TAG = "StickerContentProvider"

        const val AUTHORITY: String = BuildConfig.STICKER_CONTENT_PROVIDER_AUTHORITY
        val AUTHORITY_URI: Uri get() = Uri.parse("content://$AUTHORITY")

        private const val CODE_METADATA = 1
        private const val CODE_METADATA_PACK = 2
        private const val CODE_STICKERS = 3
        private const val CODE_STICKERS_ASSET = 4

        private const val PATH_METADATA = "metadata"
        private const val PATH_STICKERS = "stickers"
        private const val PATH_STICKERS_ASSET = "stickers_asset"

        private val ALLOWED_ASSET_EXTENSIONS = setOf("webp", "png", "opus", "m4a")
        private val ALLOWED_SOUND_EXTENSIONS = setOf("opus", "m4a")

        val METADATA_COLUMNS: Array<String> = arrayOf(
            COLUMN_PACK_ID,
            COLUMN_PACK_NAME,
            COLUMN_PACK_PUBLISHER,
            COLUMN_PACK_TRAY_ICON,
            COLUMN_ANDROID_PLAY_STORE_LINK,
            COLUMN_IOS_APP_DOWNLOAD_LINK,
            COLUMN_PUBLISHER_EMAIL,
            COLUMN_PUBLISHER_WEBSITE,
            COLUMN_PRIVACY_POLICY_WEBSITE,
            COLUMN_LICENSE_AGREEMENT_WEBSITE,
            COLUMN_IMAGE_DATA_VERSION,
            COLUMN_WHATSAPP_WILL_NOT_CACHE_STICKERS,
            COLUMN_ANIMATED_STICKER_PACK
        )

        val BASE_STICKER_COLUMNS: Array<String> = arrayOf(
            COLUMN_STICKER_FILE_NAME,
            COLUMN_STICKER_EMOJI
        )

        val STICKER_COLUMNS_WITH_SOUND: Array<String> = arrayOf(
            COLUMN_STICKER_FILE_NAME,
            COLUMN_STICKER_EMOJI,
            COLUMN_STICKER_SOUND_FILE_NAME
        )

        private val URI_MATCHER = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, PATH_METADATA, CODE_METADATA)
            addURI(AUTHORITY, "$PATH_METADATA/*", CODE_METADATA_PACK)
            addURI(AUTHORITY, "$PATH_STICKERS/*", CODE_STICKERS)
            addURI(AUTHORITY, "$PATH_STICKERS_ASSET/*/*", CODE_STICKERS_ASSET)
        }

        internal fun resolveRouteFromSegments(segments: List<String>): StickerProviderRoute? {
            return when {
                segments.size == 1 && segments[0] == PATH_METADATA -> {
                    StickerProviderRoute.MetadataAll
                }
                segments.size == 2 && segments[0] == PATH_METADATA -> {
                    val packId = segments[1]
                    if (isSafePathSegment(packId)) StickerProviderRoute.MetadataPack(packId) else null
                }
                segments.size == 2 && segments[0] == PATH_STICKERS -> {
                    val packId = segments[1]
                    if (isSafePathSegment(packId)) StickerProviderRoute.Stickers(packId) else null
                }
                segments.size == 3 && segments[0] == PATH_STICKERS_ASSET -> {
                    val packId = segments[1]
                    val fileName = segments[2]
                    if (isSafePathSegment(packId) && isSafeSingleFileName(fileName)) {
                        StickerProviderRoute.StickersAsset(packId, fileName)
                    } else {
                        null
                    }
                }
                else -> null
            }
        }

        internal fun resolveMimeType(
            route: StickerProviderRoute?,
            authority: String = AUTHORITY
        ): String? {
            return when (route) {
                is StickerProviderRoute.MetadataAll -> "vnd.android.cursor.dir/vnd.$authority.metadata"
                is StickerProviderRoute.MetadataPack -> "vnd.android.cursor.item/vnd.$authority.metadata"
                is StickerProviderRoute.Stickers -> "vnd.android.cursor.dir/vnd.$authority.stickers"
                is StickerProviderRoute.StickersAsset -> {
                    when (route.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                        "webp" -> "image/webp"
                        "png" -> "image/png"
                        "opus" -> "audio/ogg"
                        "m4a" -> "audio/mp4"
                        else -> null
                    }
                }
                null -> null
            }
        }

        internal fun buildMetadataRow(pack: StickerPack): Array<Any?> {
            return arrayOf(
                pack.identifier,
                pack.name,
                pack.publisher,
                extractFileNameOnly(pack.trayImageFile),
                pack.androidPlayStoreLink,
                pack.iosAppStoreLink,
                pack.publisherEmail,
                pack.publisherWebsite,
                pack.privacyPolicyWebsite,
                pack.licenseAgreementWebsite,
                pack.imageDataVersion.toString(),
                0,
                if (pack.isEffectivelyAnimated) 1 else 0
            )
        }

        internal fun buildStickersTable(
            pack: StickerPack,
            soundFileResolver: (packId: String, fileName: String) -> File?
        ): StickersCursorTable {
            data class RowData(
                val fileName: String,
                val emojis: String,
                val soundFileName: String?
            )

            val rowItems = pack.stickers.map { sticker ->
                val stickerFileName = extractFileNameOnly(sticker.filePath)
                val emojis = sticker.emojis
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .take(3)
                    .joinToString(",")

                val soundFileName: String? = resolveValidatedSoundFileName(
                    packId = pack.identifier,
                    stickerId = sticker.id,
                    stickerFilePath = sticker.filePath,
                    hasAudio = sticker.hasAudio,
                    audioPath = sticker.audioPath,
                    soundFileResolver = soundFileResolver
                )

                RowData(
                    fileName = stickerFileName,
                    emojis = emojis,
                    soundFileName = soundFileName
                )
            }

            val includeSoundColumn = rowItems.any { it.soundFileName != null }
            return if (includeSoundColumn) {
                StickersCursorTable(
                    columns = STICKER_COLUMNS_WITH_SOUND,
                    rows = rowItems.map { arrayOf<Any?>(it.fileName, it.emojis, it.soundFileName) }
                )
            } else {
                StickersCursorTable(
                    columns = BASE_STICKER_COLUMNS,
                    rows = rowItems.map { arrayOf<Any?>(it.fileName, it.emojis) }
                )
            }
        }

        private fun resolveValidatedSoundFileName(
            packId: String,
            stickerId: String,
            stickerFilePath: String,
            hasAudio: Boolean,
            audioPath: String?,
            soundFileResolver: (packId: String, fileName: String) -> File?
        ): String? {
            if (!hasAudio || audioPath.isNullOrBlank() || audioPath == stickerFilePath) {
                return null
            }
            val fileName = extractFileNameOnly(audioPath)
            if (!isSafeSingleFileName(fileName)) {
                Log.w(
                    TAG,
                    "Excluding sidecar audio with unsafe file name '$fileName' for sticker '$stickerId' in pack '$packId'"
                )
                return null
            }
            val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in ALLOWED_SOUND_EXTENSIONS) {
                Log.w(
                    TAG,
                    "Excluding sidecar audio '$fileName' with unsupported extension '.$ext' for sticker '$stickerId' in pack '$packId'"
                )
                return null
            }
            val resolvedFile = soundFileResolver(packId, fileName)
            if (resolvedFile == null || !resolvedFile.exists() || !resolvedFile.isFile) {
                Log.w(
                    TAG,
                    "Excluding missing or unresolvable sidecar audio '$fileName' for sticker '$stickerId' in pack '$packId'"
                )
                return null
            }
            val fileLength = resolvedFile.length()
            if (fileLength <= 0L || fileLength > WhatsAppExportValidator.MAX_SOUND_BYTES.toLong()) {
                Log.w(
                    TAG,
                    "Excluding sidecar audio '$fileName' ($fileLength bytes) for sticker '$stickerId' in pack '$packId': invalid size"
                )
                return null
            }
            val soundError = try {
                val bytes = StickerRepository.readCappedBytes(
                    resolvedFile,
                    WhatsAppExportValidator.MAX_SOUND_BYTES
                ) ?: return null
                WhatsAppExportValidator.validateSoundBytes(bytes, ext)
            } catch (e: Exception) {
                "Failed to read audio sidecar: ${e.message}"
            }
            return if (soundError == null) {
                fileName
            } else {
                Log.w(
                    TAG,
                    "Excluding non-compliant sidecar audio '$fileName' for sticker '$stickerId' in pack '$packId' from WhatsApp export: $soundError"
                )
                null
            }
        }

        internal fun isReadOnlyMode(mode: String): Boolean = mode == "r"

        internal fun extractFileNameOnly(path: String): String {
            return path.substringAfterLast('/').substringAfterLast('\\')
        }

        internal fun isSafePathSegment(segment: String): Boolean {
            if (segment.isBlank()) return false
            if (segment == "." || segment == ".." || segment.contains("..")) return false
            if (segment.contains('/') || segment.contains('\\') || segment.contains('\u0000')) {
                return false
            }
            return true
        }

        internal fun isSafeSingleFileName(fileName: String): Boolean {
            return isSafePathSegment(fileName)
        }

        internal fun isWithinCanonicalDirectory(directory: File, candidate: File): Boolean {
            return try {
                val dirCanonical = directory.canonicalFile
                val candidateCanonical = candidate.canonicalFile
                val prefix = dirCanonical.path + File.separator
                candidateCanonical.path.startsWith(prefix)
            } catch (_: Exception) {
                false
            }
        }
    }
}
