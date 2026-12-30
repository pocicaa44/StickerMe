package com.example.stickerme.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID

class TextLayerState(
    val id: String = UUID.randomUUID().toString(),
    initialText: String,
    initialColor: Int = android.graphics.Color.WHITE,
    initialSize: Float = 48f,
    initialX: Float = 100f,
    initialY: Float = 150f,
    initialScale: Float = 1f
) {
    var text by mutableStateOf(initialText)
    var color by mutableStateOf(initialColor)
    var size by mutableStateOf(initialSize)
    var x by mutableFloatStateOf(initialX)
    var y by mutableFloatStateOf(initialY)
    var scale by mutableFloatStateOf(initialScale)
}
