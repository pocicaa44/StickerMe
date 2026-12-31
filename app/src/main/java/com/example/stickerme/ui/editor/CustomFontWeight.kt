package com.example.stickerme.ui.editor

import androidx.compose.ui.text.font.FontWeight

enum class CustomFontWeight(
    val label: String,
    val weight: FontWeight,
    val intVal: Int
) {
    Light("Light", FontWeight.Light, 300),
    Regular("Regular", FontWeight.Normal, 400),
    Medium("Medium", FontWeight.Medium, 500),
    SemiBold("SemiBold", FontWeight.SemiBold, 600),
    Bold("Bold", FontWeight.Bold, 700),
    ExtraBold("ExtraBold", FontWeight.ExtraBold, 800),
    Black("Black", FontWeight.Black, 900)
}
