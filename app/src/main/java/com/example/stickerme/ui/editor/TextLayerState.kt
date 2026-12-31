package com.example.stickerme.ui.editor

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.util.UUID

/**
 * Single source of truth for a text overlay layer across Image Editor, Video Editor,
 * live preview, and exported 512x512 overlay PNG.
 *
 * Coordinate space: normalized `[0.0, 1.0]` **center-anchored** relative to the active 1:1 crop box.
 * `(0.5f, 0.5f)` places the center of the text exactly at the center of the 512x512 sticker.
 */
@Stable
class TextLayerState(
    val id: String = UUID.randomUUID().toString(),
    text: String = "Sticker",
    x: Float = 0.5f,
    y: Float = 0.5f,
    scale: Float = 1.0f,
    baseFontSizeRatio: Float = DEFAULT_BASE_FONT_SIZE_RATIO,
    fontWeight: CustomFontWeight = CustomFontWeight.Bold,
    fontPath: String? = null,
    fillColor: Color = Color.White,
    outlineColor: Color = Color.Black,
    strokeWidth512: Float = 6f,
    letterSpacingEm: Float = 0f,
    shadowEnabled: Boolean = false
) {
    var text by mutableStateOf(text)
    var x by mutableFloatStateOf(x.coerceIn(MIN_POS, MAX_POS))
    var y by mutableFloatStateOf(y.coerceIn(MIN_POS, MAX_POS))
    var scale by mutableFloatStateOf(scale.coerceIn(MIN_SCALE, MAX_SCALE))
    var baseFontSizeRatio by mutableFloatStateOf(baseFontSizeRatio.coerceIn(MIN_FONT_RATIO, MAX_FONT_RATIO))
    var fontWeight by mutableStateOf(fontWeight)
    var fontPath by mutableStateOf(fontPath)
    var fillColor by mutableStateOf(fillColor)
    var outlineColor by mutableStateOf(outlineColor)
    var strokeWidth512 by mutableFloatStateOf(strokeWidth512.coerceIn(MIN_STROKE_512, MAX_STROKE_512))
    var letterSpacingEm by mutableFloatStateOf(letterSpacingEm.coerceIn(MIN_LETTER_SPACING_EM, MAX_LETTER_SPACING_EM))
    var shadowEnabled by mutableStateOf(shadowEnabled)

    fun copyState(newId: String = UUID.randomUUID().toString()): TextLayerState = TextLayerState(
        id = newId,
        text = text,
        x = x,
        y = y,
        scale = scale,
        baseFontSizeRatio = baseFontSizeRatio,
        fontWeight = fontWeight,
        fontPath = fontPath,
        fillColor = fillColor,
        outlineColor = outlineColor,
        strokeWidth512 = strokeWidth512,
        letterSpacingEm = letterSpacingEm,
        shadowEnabled = shadowEnabled
    )

    companion object {
        const val REFERENCE_CANVAS_SIZE_PX = 512f
        const val DEFAULT_BASE_FONT_SIZE_RATIO = 0.085f
        const val MIN_FONT_RATIO = 0.03f
        const val MAX_FONT_RATIO = 0.25f
        const val MIN_POS = 0.04f
        const val MAX_POS = 0.96f
        const val MIN_SCALE = 0.3f
        const val MAX_SCALE = 4.0f
        const val MIN_STROKE_512 = 0f
        const val MAX_STROKE_512 = 16f
        const val MIN_LETTER_SPACING_EM = -0.05f
        const val MAX_LETTER_SPACING_EM = 0.35f
    }
}
