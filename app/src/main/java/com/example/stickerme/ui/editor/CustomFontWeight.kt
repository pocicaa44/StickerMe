package com.example.stickerme.ui.editor

import androidx.annotation.StringRes
import androidx.compose.ui.text.font.FontWeight
import com.example.stickerme.R

enum class CustomFontWeight(
    val label: String,
    @get:StringRes val labelRes: Int,
    val weight: FontWeight,
    val intVal: Int
) {
    Light("Light", R.string.font_weight_light, FontWeight.Light, 300),
    Regular("Regular", R.string.font_weight_regular, FontWeight.Normal, 400),
    Medium("Medium", R.string.font_weight_medium, FontWeight.Medium, 500),
    SemiBold("SemiBold", R.string.font_weight_semibold, FontWeight.SemiBold, 600),
    Bold("Bold", R.string.font_weight_bold, FontWeight.Bold, 700),
    ExtraBold("ExtraBold", R.string.font_weight_extrabold, FontWeight.ExtraBold, 800),
    Black("Black", R.string.font_weight_black, FontWeight.Black, 900)
}
