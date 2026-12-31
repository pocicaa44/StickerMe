package com.example.stickerme.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import com.example.stickerme.ui.editor.CustomFontWeight
import com.example.stickerme.ui.editor.TextLayerState
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max

/**
 * Tight bounding box for a rendered [TextLayerState] in the square canvas coordinate space.
 */
data class RenderedTextBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cx: Float,
    val cy: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * Cache of resolved [Typeface] instances keyed by `(fontPath, lastModified, weightIntVal)`.
 * Uses a short stat TTL to avoid `exists()`/`lastModified()` syscalls on every draw frame.
 */
class TypefaceCache {
    private data class CacheKey(
        val resolvedPath: String?,
        val lastModified: Long,
        val weightIntVal: Int
    )

    private data class CachedStat(
        val lastModified: Long,
        val checkedAtNs: Long
    )

    private val cache = LinkedHashMap<CacheKey, Typeface>(16, 0.75f, true)
    private val statCache = HashMap<String, CachedStat>(16)

    @Synchronized
    fun get(
        fontPath: String?,
        fontWeight: CustomFontWeight,
        filesDir: File? = null
    ): Typeface {
        val file = resolveFontFile(fontPath, filesDir)
        val absPath = file?.absolutePath
        val lastModified = if (file != null && absPath != null) {
            val nowNs = System.nanoTime()
            val cachedStat = statCache[absPath]
            if (cachedStat != null && (nowNs - cachedStat.checkedAtNs) < STAT_TTL_NS) {
                cachedStat.lastModified
            } else {
                val mtime = if (file.exists()) file.lastModified() else 0L
                if (statCache.size >= MAX_STAT_ENTRIES) {
                    statCache.clear()
                }
                statCache[absPath] = CachedStat(mtime, nowNs)
                mtime
            }
        } else {
            0L
        }
        val key = CacheKey(absPath, lastModified, fontWeight.intVal)
        cache[key]?.let { return it }

        val baseTypeface = loadBaseTypeface(file)
        val styled = applyFontWeight(baseTypeface, fontWeight.intVal)
        if (cache.size >= MAX_ENTRIES) {
            val eldestKey = cache.entries.firstOrNull()?.key
            if (eldestKey != null) {
                cache.remove(eldestKey)
            }
        }
        cache[key] = styled
        return styled
    }

    /**
     * Invalidates cached stat & typeface entries for [fontPath], or clears all if null.
     */
    @Synchronized
    fun invalidate(fontPath: String? = null) {
        if (fontPath.isNullOrBlank()) {
            cache.clear()
            statCache.clear()
            return
        }
        val target = File(fontPath).absolutePath
        statCache.remove(target)
        val iter = cache.entries.iterator()
        while (iter.hasNext()) {
            if (iter.next().key.resolvedPath == target) {
                iter.remove()
            }
        }
    }

    @Synchronized
    fun clear() {
        cache.clear()
        statCache.clear()
    }

    /**
     * Evicts all cached [Typeface] instances and file-stat entries (e.g. Reset All Data or `onTrimMemory`).
     */
    @Synchronized
    fun clearCache() {
        clear()
    }

    private fun resolveFontFile(fontPath: String?, filesDir: File?): File? {
        if (fontPath.isNullOrBlank()) return null
        val direct = File(fontPath)
        if (direct.isAbsolute || filesDir == null) return direct
        return File(filesDir, fontPath)
    }

    private fun loadBaseTypeface(file: File?): Typeface {
        if (file == null || !file.exists() || !file.canRead() || file.length() <= 0L) {
            return Typeface.DEFAULT
        }
        return try {
            Typeface.createFromFile(file)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to load custom font from ${file.absolutePath}; falling back to default.", e)
            Typeface.DEFAULT
        }
    }

    private fun applyFontWeight(base: Typeface, weightIntVal: Int): Typeface {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Typeface.create(base, weightIntVal, false)
        } else {
            val legacyStyle = if (weightIntVal >= 600) Typeface.BOLD else Typeface.NORMAL
            Typeface.create(base, legacyStyle)
        }
    }

    private companion object {
        const val TAG = "StickerTextRenderer"
        const val MAX_ENTRIES = 32
        const val MAX_STAT_ENTRIES = 64
        const val STAT_TTL_NS = 2_000_000_000L
    }
}

/**
 * UI-thread LRU cache of built [StaticLayout] pairs and tight text metrics, keyed by visual
 * style/content/typeface/width (excluding `(x, y)` so dragging never rebuilds layouts).
 */
class TextLayoutCache(private val maxEntries: Int = 32) {
    internal data class Key(
        val text: String,
        val canvasSizePx: Float,
        val density: Float,
        val scale: Float,
        val baseFontSizeRatio: Float,
        val typeface: Typeface,
        val fillColorArgb: Int,
        val outlineColorArgb: Int,
        val strokeWidth512: Float,
        val letterSpacingEm: Float,
        val shadowEnabled: Boolean
    )

    internal data class Entry(
        val strokeWidthPx: Float,
        val fillLayout: StaticLayout,
        val strokeLayout: StaticLayout?,
        val halfW: Float,
        val halfH: Float
    )

    private val entries = LinkedHashMap<Key, Entry>(16, 0.75f, true)

    internal fun get(key: Key): Entry? = entries[key]

    internal fun put(key: Key, entry: Entry) {
        if (entries.size >= maxEntries) {
            val eldest = entries.entries.firstOrNull()?.key
            if (eldest != null) entries.remove(eldest)
        }
        entries[key] = entry
    }

    fun clear() {
        entries.clear()
    }

    /**
     * Evicts all cached [StaticLayout] entries (e.g. Reset All Data or `onTrimMemory`).
     */
    fun clearCache() {
        clear()
    }
}

/**
 * Single shared text rendering engine used for BOTH:
 * 1. Live Compose preview inside [com.example.stickerme.ui.editor.shared.InteractiveTextOverlay]
 * 2. Exported transparent 512x512 PNG overlay via [renderLayersOverlayPng]
 *
 * Guarantees pixel-for-pixel WYSIWYG parity (font weight, custom `.ttf`/`.otf` typeface,
 * round-join outline stroke, fill color, letter spacing, shadow, multiline centering, and emojis).
 */
object StickerTextRenderer {
    private const val TAG = "StickerTextRenderer"
    internal const val MAX_LAYOUT_WIDTH_PX = 131_072
    internal const val LAYOUT_WIDTH_SAFETY_PADDING_PX = 4L
    private const val SHADOW_RADIUS_512 = 6f
    private const val SHADOW_DY_512 = 3f
    private val SHADOW_COLOR = Color.argb(165, 0, 0, 0)

    val sharedTypefaceCache: TypefaceCache = TypefaceCache()

    fun createLayoutCache(maxEntries: Int = 32): TextLayoutCache = TextLayoutCache(maxEntries)

    /**
     * Draws all [layers] in Z-order onto [canvas] assuming a square viewport of [canvasSizePx] x [canvasSizePx].
     */
    fun drawLayersToCanvas(
        canvas: Canvas,
        layers: List<TextLayerState>,
        canvasSizePx: Float,
        typefaceCache: TypefaceCache = sharedTypefaceCache,
        filesDir: File? = null,
        layoutCache: TextLayoutCache? = null,
        density: Float = 0f
    ) {
        if (canvasSizePx <= 0f || !canvasSizePx.isFinite()) return
        canvas.save()
        try {
            canvas.clipRect(0f, 0f, canvasSizePx, canvasSizePx)
            for (layer in layers) {
                drawLayerToCanvas(canvas, layer, canvasSizePx, typefaceCache, filesDir, layoutCache, density)
            }
        } finally {
            canvas.restore()
        }
    }

    /**
     * Draws a single [layer] centered at `(layer.x * canvasSizePx, layer.y * canvasSizePx)`.
     */
    fun drawLayerToCanvas(
        canvas: Canvas,
        layer: TextLayerState,
        canvasSizePx: Float,
        typefaceCache: TypefaceCache = sharedTypefaceCache,
        filesDir: File? = null,
        layoutCache: TextLayoutCache? = null,
        density: Float = 0f
    ) {
        val entry = prepareLayer(layer, canvasSizePx, typefaceCache, filesDir, layoutCache, density) ?: return
        val cx = layer.x * canvasSizePx
        val cy = layer.y * canvasSizePx
        val left = cx - entry.fillLayout.width.toFloat() / 2f
        val top = cy - entry.fillLayout.height.toFloat() / 2f

        canvas.save()
        try {
            canvas.translate(left, top)
            entry.strokeLayout?.draw(canvas)
            entry.fillLayout.draw(canvas)
        } finally {
            canvas.restore()
        }
    }

    /**
     * Computes tight visual bounds of [layer] in the square `[0..canvasSizePx]` coordinate space.
     * Used by the interactive overlay for accurate reverse Z-order hit-testing, selection outline,
     * and corner resize handle placement.
     */
    fun measureLayerBounds(
        layer: TextLayerState,
        canvasSizePx: Float,
        typefaceCache: TypefaceCache = sharedTypefaceCache,
        filesDir: File? = null,
        layoutCache: TextLayoutCache? = null,
        density: Float = 0f
    ): RenderedTextBounds {
        val cx = layer.x * canvasSizePx
        val cy = layer.y * canvasSizePx
        val entry = prepareLayer(layer, canvasSizePx, typefaceCache, filesDir, layoutCache, density)
            ?: return RenderedTextBounds(
                left = cx,
                top = cy,
                right = cx,
                bottom = cy,
                cx = cx,
                cy = cy
            )

        return RenderedTextBounds(
            left = cx - entry.halfW,
            top = cy - entry.halfH,
            right = cx + entry.halfW,
            bottom = cy + entry.halfH,
            cx = cx,
            cy = cy
        )
    }

    /**
     * Renders [layers] onto a transparent `[size] x [size]` ARGB_8888 PNG at [outPngPath].
     * Writes atomically via a `.tmp` sibling and closes all streams safely.
     */
    fun renderLayersOverlayPng(
        context: Context,
        layers: List<TextLayerState>,
        size: Int = TextLayerState.REFERENCE_CANVAS_SIZE_PX.toInt(),
        outPngPath: String
    ): Result<File> {
        if (size <= 0) {
            val error = IllegalArgumentException("Overlay size must be positive, got $size")
            Log.e(TAG, error.message.orEmpty(), error)
            return Result.failure(error)
        }
        if (outPngPath.isBlank()) {
            val error = IllegalArgumentException("Overlay output path must not be blank")
            Log.e(TAG, error.message.orEmpty(), error)
            return Result.failure(error)
        }

        val outFile = File(outPngPath)
        val tmpFile = File("$outPngPath.tmp")
        var bitmap: Bitmap? = null
        return try {
            outFile.parentFile?.let { parent ->
                if (!parent.exists() && !parent.mkdirs()) {
                    throw IllegalStateException("Failed to create parent directory: ${parent.absolutePath}")
                }
            }
            val createdBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            bitmap = createdBitmap
            val canvas = Canvas(createdBitmap)
            drawLayersToCanvas(
                canvas = canvas,
                layers = layers,
                canvasSizePx = size.toFloat(),
                typefaceCache = sharedTypefaceCache,
                filesDir = context.filesDir
            )

            FileOutputStream(tmpFile).use { fos ->
                val ok = createdBitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                if (!ok) {
                    throw IllegalStateException("Bitmap.compress returned false for PNG overlay")
                }
                fos.flush()
            }

            if (outFile.exists() && !outFile.delete()) {
                Log.w(TAG, "Could not remove existing overlay file before rename: ${outFile.absolutePath}")
            }
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }
            if (!outFile.exists() || outFile.length() <= 0L) {
                throw IllegalStateException("Overlay PNG was not written or is empty: ${outFile.absolutePath}")
            }
            Result.success(outFile)
        } catch (e: Exception) {
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
            Log.e(TAG, "Failed to render text overlay PNG to $outPngPath", e)
            Result.failure(e)
        } finally {
            bitmap?.recycle()
        }
    }

    private fun prepareLayer(
        layer: TextLayerState,
        canvasSizePx: Float,
        typefaceCache: TypefaceCache,
        filesDir: File?,
        layoutCache: TextLayoutCache?,
        density: Float
    ): TextLayoutCache.Entry? {
        val content = layer.text
        if (content.isEmpty() || canvasSizePx <= 0f || !canvasSizePx.isFinite()) return null

        val clampedScale = layer.scale.coerceIn(TextLayerState.MIN_SCALE, TextLayerState.MAX_SCALE)
        val clampedStroke512 = layer.strokeWidth512.coerceIn(
            TextLayerState.MIN_STROKE_512,
            TextLayerState.MAX_STROKE_512
        )
        val fillColorArgb = layer.fillColor.toArgb()
        val outlineColorArgb = layer.outlineColor.toArgb()
        val resolvedTypeface = typefaceCache.get(layer.fontPath, layer.fontWeight, filesDir)

        val cacheKey = if (layoutCache != null) {
            TextLayoutCache.Key(
                text = content,
                canvasSizePx = canvasSizePx,
                density = density,
                scale = clampedScale,
                baseFontSizeRatio = layer.baseFontSizeRatio,
                typeface = resolvedTypeface,
                fillColorArgb = fillColorArgb,
                outlineColorArgb = outlineColorArgb,
                strokeWidth512 = clampedStroke512,
                letterSpacingEm = layer.letterSpacingEm,
                shadowEnabled = layer.shadowEnabled
            )
        } else {
            null
        }
        if (cacheKey != null) {
            layoutCache?.get(cacheKey)?.let { return it }
        }

        val scaleFactor = canvasSizePx / TextLayerState.REFERENCE_CANVAS_SIZE_PX
        val fontSizePx = (layer.baseFontSizeRatio * canvasSizePx * clampedScale).coerceAtLeast(1f)
        val strokeWidthPx = clampedStroke512 * scaleFactor

        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColorArgb
            textSize = fontSizePx
            typeface = resolvedTypeface
            letterSpacing = layer.letterSpacingEm
            if (layer.shadowEnabled && strokeWidthPx <= 0.01f) {
                setShadowLayer(
                    SHADOW_RADIUS_512 * scaleFactor,
                    0f,
                    SHADOW_DY_512 * scaleFactor,
                    SHADOW_COLOR
                )
            }
        }

        val strokePaint = if (strokeWidthPx > 0.01f) {
            TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeWidthPx
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = outlineColorArgb
                textSize = fontSizePx
                typeface = resolvedTypeface
                letterSpacing = layer.letterSpacingEm
                if (layer.shadowEnabled) {
                    setShadowLayer(
                        SHADOW_RADIUS_512 * scaleFactor,
                        0f,
                        SHADOW_DY_512 * scaleFactor,
                        SHADOW_COLOR
                    )
                }
            }
        } else {
            null
        }

        // Disable auto-wrap: split only on explicit '\n' newlines using the widest paint measurement.
        val layoutWidthPx = computeUnwrappedLayoutWidthPx(content, fillPaint, strokePaint, strokeWidthPx)
        val fillLayout = buildStaticLayout(content, fillPaint, layoutWidthPx)
        val strokeLayout = strokePaint?.let { buildStaticLayout(content, it, layoutWidthPx) }

        var maxLineWidth = 0f
        for (line in 0 until fillLayout.lineCount) {
            maxLineWidth = max(maxLineWidth, fillLayout.getLineWidth(line))
        }
        val halfStroke = strokeWidthPx / 2f
        val entry = TextLayoutCache.Entry(
            strokeWidthPx = strokeWidthPx,
            fillLayout = fillLayout,
            strokeLayout = strokeLayout,
            halfW = maxLineWidth / 2f + halfStroke,
            halfH = fillLayout.height / 2f + halfStroke
        )
        if (cacheKey != null) {
            layoutCache?.put(cacheKey, entry)
        }
        return entry
    }

    internal fun computeUnwrappedLayoutWidthPx(
        fillDesiredWidth: Float,
        strokeDesiredWidth: Float,
        strokeWidthPx: Float
    ): Int {
        val safeFill = if (fillDesiredWidth.isFinite()) fillDesiredWidth.coerceAtLeast(0f) else 0f
        val safeStroke = if (strokeDesiredWidth.isFinite()) strokeDesiredWidth.coerceAtLeast(0f) else 0f
        val desiredWidth = max(safeFill, safeStroke)
        val strokePadPx = if (strokeWidthPx.isFinite()) ceil(strokeWidthPx).toLong().coerceAtLeast(0L) else 0L
        val desiredCeil = ceil(desiredWidth.toDouble()).toLong().coerceAtLeast(0L)
        val maxLong = MAX_LAYOUT_WIDTH_PX.toLong()
        if (desiredCeil >= maxLong || strokePadPx >= maxLong) return MAX_LAYOUT_WIDTH_PX
        return (desiredCeil + strokePadPx + LAYOUT_WIDTH_SAFETY_PADDING_PX)
            .coerceIn(1L, maxLong)
            .toInt()
    }

    private fun computeUnwrappedLayoutWidthPx(
        text: String,
        fillPaint: TextPaint,
        strokePaint: TextPaint?,
        strokeWidthPx: Float
    ): Int {
        val fillDesired = Layout.getDesiredWidth(text, fillPaint)
        val strokeDesired = strokePaint?.let { Layout.getDesiredWidth(text, it) } ?: 0f
        return computeUnwrappedLayoutWidthPx(fillDesired, strokeDesired, strokeWidthPx)
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        widthPx: Int
    ): StaticLayout {
        val builder = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
            .setLineSpacing(0f, 1.0f)
            .setIncludePad(false)
        // API 24-28 already default to BREAK_STRATEGY_SIMPLE in StaticLayout.Builder.obtain();
        // API 29+ requires LineBreaker constants to satisfy @IntDef and NewApi lint checks.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
        }
        return builder.build()
    }
}
