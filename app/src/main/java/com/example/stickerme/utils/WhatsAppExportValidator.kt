package com.example.stickerme.utils

import com.example.stickerme.data.StickerPack

object WhatsAppExportValidator {
    sealed class ExportValidationResult {
        object Valid : ExportValidationResult()
        data class TooFewStickers(val count: Int) : ExportValidationResult()
        data class TooManyStickers(val count: Int) : ExportValidationResult()
        data class InvalidTrayIcon(val reason: String) : ExportValidationResult()
    }

    fun validatePack(pack: StickerPack): ExportValidationResult {
        val stickerCount = pack.stickers.size
        if (stickerCount < 3) {
            return ExportValidationResult.TooFewStickers(stickerCount)
        }
        if (stickerCount > 30) {
            return ExportValidationResult.TooManyStickers(stickerCount)
        }
        if (pack.trayImageFile.isBlank()) {
            return ExportValidationResult.InvalidTrayIcon("Tray icon path is blank")
        }
        return ExportValidationResult.Valid
    }

    fun canExport(pack: StickerPack): Boolean {
        return validatePack(pack) is ExportValidationResult.Valid
    }
}
