package com.example.stickerme.utils

import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import org.junit.Assert.*
import org.junit.Test

class WhatsAppExportValidatorTest {

    @Test
    fun testTooFewStickers() {
        val pack = StickerPack(
            identifier = "pack1",
            name = "Test Pack",
            publisher = "Author",
            trayImageFile = "tray.png",
            stickers = mutableListOf(
                StickerItem("1", "path1"),
                StickerItem("2", "path2")
            )
        )
        val result = WhatsAppExportValidator.validatePack(pack)
        assertTrue(result is WhatsAppExportValidator.ExportValidationResult.TooFewStickers)
        assertFalse(WhatsAppExportValidator.canExport(pack))
    }

    @Test
    fun testValidStickerCount() {
        val pack = StickerPack(
            identifier = "pack1",
            name = "Test Pack",
            publisher = "Author",
            trayImageFile = "tray.png",
            stickers = mutableListOf(
                StickerItem("1", "path1"),
                StickerItem("2", "path2"),
                StickerItem("3", "path3")
            )
        )
        val result = WhatsAppExportValidator.validatePack(pack)
        assertEquals(WhatsAppExportValidator.ExportValidationResult.Valid, result)
        assertTrue(WhatsAppExportValidator.canExport(pack))
    }

    @Test
    fun testTooManyStickers() {
        val stickers = (1..35).map { StickerItem("$it", "path$it") }.toMutableList()
        val pack = StickerPack(
            identifier = "pack1",
            name = "Test Pack",
            publisher = "Author",
            trayImageFile = "tray.png",
            stickers = stickers
        )
        val result = WhatsAppExportValidator.validatePack(pack)
        assertTrue(result is WhatsAppExportValidator.ExportValidationResult.TooManyStickers)
        assertFalse(WhatsAppExportValidator.canExport(pack))
    }
}
