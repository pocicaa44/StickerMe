package com.example.stickerme.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

data class StickerItem(
    val id: String,
    val filePath: String, // absolute path to webp file
    val emojis: List<String> = listOf("⭐"),
    val audioPath: String? = null
)

data class StickerPack(
    val identifier: String,
    val name: String,
    val publisher: String,
    val trayImageFile: String, // absolute path to tray icon webp/png
    val stickers: MutableList<StickerItem> = mutableListOf(),
    val androidPlayStoreLink: String = "",
    val iosAppStoreLink: String = ""
)

class StickerRepository(private val context: Context) {
    private val gson = Gson()
    private val prefs = context.getSharedPreferences("stickerme_prefs", Context.MODE_PRIVATE)

    fun getStickerPacks(): List<StickerPack> {
        val json = prefs.getString("sticker_packs_json", "[]") ?: "[]"
        val type = object : TypeToken<List<StickerPack>>() {}.type
        return gson.fromJson(json, type) ?: emptyList()
    }

    fun saveStickerPacks(packs: List<StickerPack>) {
        val json = gson.toJson(packs)
        prefs.edit().putString("sticker_packs_json", json).apply()
    }

    fun addStickerPack(pack: StickerPack) {
        val packs = getStickerPacks().toMutableList()
        packs.add(pack)
        saveStickerPacks(packs)
    }

    fun updateStickerPack(pack: StickerPack) {
        val packs = getStickerPacks().toMutableList()
        val index = packs.indexOfFirst { it.identifier == pack.identifier }
        if (index != -1) {
            packs[index] = pack
            saveStickerPacks(packs)
        }
    }

    fun deleteStickerPack(identifier: String) {
        val packs = getStickerPacks().toMutableList()
        packs.removeAll { it.identifier == identifier }
        saveStickerPacks(packs)
    }

    fun getFontsDir(): File {
        val dir = File(context.filesDir, "custom_fonts")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCustomFonts(): List<File> {
        return getFontsDir().listFiles()?.filter { it.extension.lowercase() in listOf("ttf", "otf") } ?: emptyList()
    }
}
