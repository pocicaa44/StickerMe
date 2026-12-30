package com.example.stickerme.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.example.stickerme.data.StickerRepository
import java.io.File
import java.io.FileNotFoundException

const val AUTHORITY = "com.example.stickerme.stickercontentprovider"
val AUTHORITY_URI: Uri get() = Uri.parse("content://$AUTHORITY")

private const val PACKS = 1
private const val PACK_STICKERS = 2
private const val PACK_STICKER_FILE = 3
private const val TRAY_IMAGE = 4

private val URI_MATCHER = UriMatcher(UriMatcher.NO_MATCH).apply {
    addURI(AUTHORITY, "sticker_packs", PACKS)
    addURI(AUTHORITY, "sticker_packs/*", PACK_STICKERS)
    addURI(AUTHORITY, "sticker_pack_file/*/*", PACK_STICKER_FILE)
    addURI(AUTHORITY, "tray_image/*", TRAY_IMAGE)
}

// Official WhatsApp Sticker Standard Columns
const val COLUMN_PACK_ID = "sticker_pack_identifier"
const val COLUMN_PACK_NAME = "sticker_pack_name"
const val COLUMN_PACK_PUBLISHER = "sticker_pack_publisher"
const val COLUMN_PACK_TRAY_ICON = "sticker_pack_icon"
const val COLUMN_ANDROID_PLAY_STORE_LINK = "android_play_store_link"
const val COLUMN_IOS_APP_STORE_LINK = "ios_app_store_link"
const val COLUMN_PUBLISHER_EMAIL = "sticker_pack_publisher_email"
const val COLUMN_PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
const val COLUMN_PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
const val COLUMN_LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
const val COLUMN_IMAGE_DATA_VERSION = "image_data_version"
const val COLUMN_WHATSAPP_WILL_NOT_CACHE_STICKERS = "whatsapp_will_not_cache_stickers"
const val COLUMN_ANIMATED_STICKER_PACK = "animated_sticker_pack"

const val COLUMN_STICKER_FILE_NAME = "sticker_file_name"
const val COLUMN_STICKER_EMOJI = "sticker_emoji"

class StickerContentProvider : ContentProvider() {

    private val repository: StickerRepository by lazy {
        StickerRepository(context!!)
    }

    override fun onCreate(): Boolean {
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val match = URI_MATCHER.match(uri)
        return when (match) {
            PACKS -> getStickerPacksCursor()
            PACK_STICKERS -> {
                val packId = uri.lastPathSegment
                getStickersCursor(packId)
            }
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    private fun getStickerPacksCursor(): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                COLUMN_PACK_ID,
                COLUMN_PACK_NAME,
                COLUMN_PACK_PUBLISHER,
                COLUMN_PACK_TRAY_ICON,
                COLUMN_ANDROID_PLAY_STORE_LINK,
                COLUMN_IOS_APP_STORE_LINK,
                COLUMN_PUBLISHER_EMAIL,
                COLUMN_PUBLISHER_WEBSITE,
                COLUMN_PRIVACY_POLICY_WEBSITE,
                COLUMN_LICENSE_AGREEMENT_WEBSITE,
                COLUMN_IMAGE_DATA_VERSION,
                COLUMN_WHATSAPP_WILL_NOT_CACHE_STICKERS,
                COLUMN_ANIMATED_STICKER_PACK
            )
        )
        val packs = repository.getStickerPacks()
        for (pack in packs) {
            cursor.addRow(
                arrayOf(
                    pack.identifier,
                    pack.name,
                    pack.publisher,
                    File(pack.trayImageFile).name,
                    pack.androidPlayStoreLink,
                    pack.iosAppStoreLink,
                    "",
                    "",
                    "",
                    "",
                    "1",
                    "false",
                    "false"
                )
            )
        }
        return cursor
    }

    private fun getStickersCursor(packId: String?): Cursor {
        val cursor = MatrixCursor(arrayOf(COLUMN_STICKER_FILE_NAME, COLUMN_STICKER_EMOJI))
        val packs = repository.getStickerPacks()
        val pack = packs.find { it.identifier == packId }
        pack?.stickers?.forEach { sticker ->
            val fileName = File(sticker.filePath).name
            val emojisStr = if (sticker.emojis.isNotEmpty()) sticker.emojis.joinToString(",") else "⭐"
            cursor.addRow(arrayOf(fileName, emojisStr))
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor? {
        val match = URI_MATCHER.match(uri)
        val pathSegments = uri.pathSegments

        val file = when (match) {
            PACK_STICKER_FILE -> {
                if (pathSegments.size >= 3) {
                    val packId = pathSegments[1]
                    val fileName = pathSegments[2]
                    val packs = repository.getStickerPacks()
                    val pack = packs.find { it.identifier == packId }
                    val sticker = pack?.stickers?.find { File(it.filePath).name == fileName }
                    if (sticker != null) File(sticker.filePath) else null
                } else null
            }
            TRAY_IMAGE -> {
                if (pathSegments.size >= 2) {
                    val identifier = pathSegments[1]
                    val packs = repository.getStickerPacks()
                    val pack = packs.find { it.identifier == identifier }
                    if (pack != null) File(pack.trayImageFile) else null
                } else null
            }
            else -> null
        }

        if (file != null && file.exists()) {
            return android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        }
        throw FileNotFoundException("File not found for URI: $uri")
    }

    override fun getType(uri: Uri): String {
        return when (URI_MATCHER.match(uri)) {
            PACKS -> "vnd.android.cursor.dir/vnd.com.example.stickerme.sticker_packs"
            PACK_STICKERS -> "vnd.android.cursor.item/vnd.com.example.stickerme.sticker_pack"
            PACK_STICKER_FILE -> "image/webp"
            TRAY_IMAGE -> "image/webp"
            else -> throw IllegalArgumentException("Unknown URI $uri")
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
