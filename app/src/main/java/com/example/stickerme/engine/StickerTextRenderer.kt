package com.example.stickerme.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream

data class TextConfig(
    val text: String,
    val textColor: Int = android.graphics.Color.WHITE,
    val outlineColor: Int = android.graphics.Color.BLACK,
    val strokeWidth: Float = 8f,
    val textSize: Float = 48f,
    val isBold: Boolean = true,
    val fontPath: String? = null,
    val x: Float = 50f,
    val y: Float = 100f
)

object StickerTextRenderer {

    fun renderTextOnBitmap(sourceBitmap: Bitmap, config: TextConfig): Bitmap {
        val mutableBitmap = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(mutableBitmap)

        val typeface = if (!config.fontPath.isNullOrEmpty() && File(config.fontPath).exists()) {
            try {
                Typeface.createFromFile(config.fontPath)
            } catch (e: Exception) {
                Typeface.DEFAULT
            }
        } else {
            Typeface.DEFAULT
        }

        val style = if (config.isBold) Typeface.BOLD else Typeface.NORMAL
        val styledTypeface = Typeface.create(typeface, style)

        val textPaint = TextPaint().apply {
            isAntiAlias = true
            textSize = config.textSize
            color = config.textColor
            this.typeface = styledTypeface
        }

        val strokePaint = TextPaint().apply {
            isAntiAlias = true
            textSize = config.textSize
            color = config.outlineColor
            this.typeface = styledTypeface
            setStyle(Paint.Style.STROKE)
            strokeWidth = config.strokeWidth
            strokeJoin = Paint.Join.ROUND
        }

        val width = canvas.width
        val staticLayout = StaticLayout.Builder.obtain(
            config.text,
            0,
            config.text.length,
            textPaint,
            width - 100
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1f)
            .setIncludePad(false)
            .build()

        canvas.save()
        canvas.translate(config.x, config.y)

        val strokeStaticLayout = StaticLayout.Builder.obtain(
            config.text,
            0,
            config.text.length,
            strokePaint,
            width - 100
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1f)
            .setIncludePad(false)
            .build()
        strokeStaticLayout.draw(canvas)

        staticLayout.draw(canvas)
        canvas.restore()

        return mutableBitmap
    }

    fun saveBitmapToWebp(bitmap: Bitmap, outputPath: String): Boolean {
        return try {
            val file = File(outputPath)
            val fos = FileOutputStream(file)
            @Suppress("DEPRECATION")
            bitmap.compress(Bitmap.CompressFormat.WEBP, 90, fos)
            fos.flush()
            fos.close()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
