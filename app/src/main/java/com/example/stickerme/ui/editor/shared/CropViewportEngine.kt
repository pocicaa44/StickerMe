package com.example.stickerme.ui.editor.shared

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import com.example.stickerme.ui.editor.TextLayerState
import com.example.stickerme.utils.SnapHysteresisCalculator
import com.example.stickerme.utils.SnapResult
import kotlin.math.max
import kotlin.math.min

/**
 * Normalized `[0.0, 1.0]` crop rectangle relative to the upright (EXIF/rotation-corrected) media.
 *
 * Callers convert directly to the native bridge's crop type without cross-module coupling:
 * `NativeCropRect(crop.left, crop.top, crop.right, crop.bottom)`.
 */
data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * Result of clamping zoom/pan values so media ALWAYS fills the 1:1 crop box with zero black gaps.
 */
data class ClampedTransform(
    val userScale: Float,
    val panX: Float,
    val panY: Float,
    val baseFillScale: Float,
    val effectiveScale: Float,
    val displayedW: Float,
    val displayedH: Float,
    val maxPanX: Float,
    val maxPanY: Float
)

/**
 * Pure-Kotlin 1:1 crop viewport math (zero Android framework dependency for fast JVM unit tests).
 */
object CropViewportMath {
    const val MIN_USER_SCALE = 1.0f
    const val MAX_USER_SCALE = 5.0f
    const val DEFAULT_BOX_FRACTION = 0.82f

    fun computeBoxSizePx(
        viewportW: Float,
        viewportH: Float,
        fraction: Float = DEFAULT_BOX_FRACTION
    ): Float {
        if (!viewportW.isFinite() || !viewportH.isFinite() || viewportW <= 0f || viewportH <= 0f) {
            return 0f
        }
        val safeFraction = if (fraction.isFinite()) fraction.coerceIn(0.1f, 1.0f) else DEFAULT_BOX_FRACTION
        return min(viewportW, viewportH) * safeFraction
    }

    fun computeBaseFillScale(
        boxSizePx: Float,
        mediaW: Int,
        mediaH: Int
    ): Float {
        if (!boxSizePx.isFinite() || boxSizePx <= 0f || mediaW <= 0 || mediaH <= 0) {
            return 1f
        }
        return max(boxSizePx / mediaW.toFloat(), boxSizePx / mediaH.toFloat())
    }

    fun clampTransform(
        boxSizePx: Float,
        mediaW: Int,
        mediaH: Int,
        userScale: Float,
        panX: Float,
        panY: Float
    ): ClampedTransform {
        val safeBox = if (boxSizePx.isFinite() && boxSizePx > 0f) boxSizePx else 0f
        val safeScale = if (userScale.isFinite()) {
            userScale.coerceIn(MIN_USER_SCALE, MAX_USER_SCALE)
        } else {
            MIN_USER_SCALE
        }
        if (safeBox <= 0f || mediaW <= 0 || mediaH <= 0) {
            return ClampedTransform(
                userScale = safeScale,
                panX = 0f,
                panY = 0f,
                baseFillScale = 1f,
                effectiveScale = safeScale,
                displayedW = 0f,
                displayedH = 0f,
                maxPanX = 0f,
                maxPanY = 0f
            )
        }
        val baseFill = computeBaseFillScale(safeBox, mediaW, mediaH)
        val effectiveScale = baseFill * safeScale
        val displayedW = mediaW.toFloat() * effectiveScale
        val displayedH = mediaH.toFloat() * effectiveScale
        val maxPanX = max(0f, (displayedW - safeBox) / 2f)
        val maxPanY = max(0f, (displayedH - safeBox) / 2f)
        val clampedPanX = if (panX.isFinite()) panX.coerceIn(-maxPanX, maxPanX) else 0f
        val clampedPanY = if (panY.isFinite()) panY.coerceIn(-maxPanY, maxPanY) else 0f

        return ClampedTransform(
            userScale = safeScale,
            panX = clampedPanX,
            panY = clampedPanY,
            baseFillScale = baseFill,
            effectiveScale = effectiveScale,
            displayedW = displayedW,
            displayedH = displayedH,
            maxPanX = maxPanX,
            maxPanY = maxPanY
        )
    }

    /**
     * Exact inverse transform from the centered 1:1 viewport box back to upright normalized `[0, 1]`
     * media coordinates. Guaranteed `0 <= left < right <= 1`, `0 <= top < bottom <= 1`, and square in
     * pixel space (up to 1px rounding downstream).
     */
    fun computeNormalizedCropRect(
        boxSizePx: Float,
        mediaW: Int,
        mediaH: Int,
        userScale: Float,
        panX: Float,
        panY: Float
    ): NormalizedCropRect {
        if (!boxSizePx.isFinite() || boxSizePx <= 0f || mediaW <= 0 || mediaH <= 0) {
            return NormalizedCropRect(0f, 0f, 1f, 1f)
        }
        val t = clampTransform(boxSizePx, mediaW, mediaH, userScale, panX, panY)
        val mediaLeftInBox = (boxSizePx - t.displayedW) / 2f + t.panX
        val mediaTopInBox = (boxSizePx - t.displayedH) / 2f + t.panY

        val maxSide = min(mediaW.toFloat(), mediaH.toFloat())
        val minSide = min(1f, maxSide)
        val srcSidePx = (boxSizePx / t.effectiveScale).coerceIn(minSide, maxSide)

        val maxLeftPx = (mediaW.toFloat() - srcSidePx).coerceAtLeast(0f)
        val maxTopPx = (mediaH.toFloat() - srcSidePx).coerceAtLeast(0f)

        val srcLeftPx = ((0f - mediaLeftInBox) / t.effectiveScale).coerceIn(0f, maxLeftPx)
        val srcTopPx = ((0f - mediaTopInBox) / t.effectiveScale).coerceIn(0f, maxTopPx)

        val left = (srcLeftPx / mediaW.toFloat()).coerceIn(0f, 1f)
        val top = (srcTopPx / mediaH.toFloat()).coerceIn(0f, 1f)
        val right = ((srcLeftPx + srcSidePx) / mediaW.toFloat()).coerceIn(left, 1f)
        val bottom = ((srcTopPx + srcSidePx) / mediaH.toFloat()).coerceIn(top, 1f)

        return NormalizedCropRect(
            left = left,
            top = top,
            right = right,
            bottom = bottom
        )
    }

    /**
     * Returns upright video dimensions after accounting for rotation metadata.
     */
    fun getOrientedVideoSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return if (normalized == 90 || normalized == 270) {
            height to width
        } else {
            width to height
        }
    }
}

private const val CROP_ENGINE_TAG = "CropViewportEngine"

/**
 * Reads the EXIF orientation tag for [uri], returning [ExifInterface.ORIENTATION_NORMAL] on error.
 */
fun readExifOrientation(context: Context, uri: Uri): Int {
    return try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (e: Exception) {
        Log.e(CROP_ENGINE_TAG, "Failed to read EXIF orientation for $uri", e)
        ExifInterface.ORIENTATION_NORMAL
    }
}

/**
 * Loads the upright `(width, height)` of an image [uri] without decoding its full pixel buffer.
 */
fun loadExifOrientedSize(context: Context, uri: Uri): Pair<Int, Int> {
    return try {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
        val rawW = options.outWidth
        val rawH = options.outHeight
        if (rawW <= 0 || rawH <= 0) {
            Log.w(CROP_ENGINE_TAG, "Decoded invalid bounds (${rawW}x${rawH}) for $uri")
            return 0 to 0
        }
        when (readExifOrientation(context, uri)) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> rawH to rawW
            else -> rawW to rawH
        }
    } catch (e: Exception) {
        Log.e(CROP_ENGINE_TAG, "Failed to load EXIF-oriented size for $uri", e)
        0 to 0
    }
}

/**
 * Applies all 8 EXIF orientation transforms to [bitmap].
 * Does NOT recycle [bitmap]; callers should recycle [bitmap] if `result !== bitmap`.
 */
fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
            matrix.setRotate(180f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return try {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (e: OutOfMemoryError) {
        Log.e(CROP_ENGINE_TAG, "OOM while applying EXIF orientation $orientation", e)
        bitmap
    }
}

/**
 * Shared zoom/pan/snap state for the uncropped 1:1 viewport in both Image and Video editors.
 */
@Stable
class CropViewportState(
    mediaWidth: Int = 0,
    mediaHeight: Int = 0,
    val boxFraction: Float = CropViewportMath.DEFAULT_BOX_FRACTION
) {
    var mediaWidth by mutableIntStateOf(mediaWidth.coerceAtLeast(0))
        private set
    var mediaHeight by mutableIntStateOf(mediaHeight.coerceAtLeast(0))
        private set

    var viewportWidthPx by mutableFloatStateOf(0f)
        private set
    var viewportHeightPx by mutableFloatStateOf(0f)
        private set

    var userScale by mutableFloatStateOf(CropViewportMath.MIN_USER_SCALE)
        private set
    var panX by mutableFloatStateOf(0f)
        private set
    var panY by mutableFloatStateOf(0f)
        private set

    var isSnappedX by mutableStateOf(false)
        private set
    var isSnappedY by mutableStateOf(false)
        private set
    var isInteracting by mutableStateOf(false)
        private set

    // Unsnapped accumulator so hysteresis escape threshold works smoothly across small frames.
    private var rawPanX = 0f
    private var rawPanY = 0f

    val boxSizePx: Float
        get() = CropViewportMath.computeBoxSizePx(viewportWidthPx, viewportHeightPx, boxFraction)

    val boxLeftPx: Float
        get() = (viewportWidthPx - boxSizePx) / 2f

    val boxTopPx: Float
        get() = (viewportHeightPx - boxSizePx) / 2f

    val currentTransform: ClampedTransform
        get() = CropViewportMath.clampTransform(
            boxSizePx = boxSizePx,
            mediaW = mediaWidth,
            mediaH = mediaHeight,
            userScale = userScale,
            panX = panX,
            panY = panY
        )

    fun setMediaSize(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(0)
        val safeH = height.coerceAtLeast(0)
        if (mediaWidth == safeW && mediaHeight == safeH) return
        mediaWidth = safeW
        mediaHeight = safeH
        reclamp()
    }

    fun updateViewportSize(widthPx: Float, heightPx: Float) {
        if (!widthPx.isFinite() || !heightPx.isFinite()) return
        if (viewportWidthPx == widthPx && viewportHeightPx == heightPx) return
        viewportWidthPx = widthPx
        viewportHeightPx = heightPx
        reclamp()
    }

    fun beginInteraction() {
        isInteracting = true
        rawPanX = panX
        rawPanY = panY
    }

    fun applyTransformDelta(
        zoomChange: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        snapCalculator: SnapHysteresisCalculator? = null
    ): SnapResult {
        val safeZoom = if (zoomChange.isFinite() && zoomChange > 0f) zoomChange else 1f
        val safeDx = if (panDeltaX.isFinite()) panDeltaX else 0f
        val safeDy = if (panDeltaY.isFinite()) panDeltaY else 0f

        val unclamped = CropViewportMath.clampTransform(
            boxSizePx = boxSizePx,
            mediaW = mediaWidth,
            mediaH = mediaHeight,
            userScale = userScale * safeZoom,
            panX = rawPanX + safeDx,
            panY = rawPanY + safeDy
        )
        rawPanX = unclamped.panX
        rawPanY = unclamped.panY
        userScale = unclamped.userScale

        val snap = snapCalculator?.evaluate(
            x = rawPanX,
            y = rawPanY,
            targetX = 0f,
            targetY = 0f
        ) ?: SnapResult(
            x = rawPanX,
            y = rawPanY,
            snappedX = false,
            snappedY = false,
            enteredSnapX = false,
            enteredSnapY = false
        )

        panX = snap.x.coerceIn(-unclamped.maxPanX, unclamped.maxPanX)
        panY = snap.y.coerceIn(-unclamped.maxPanY, unclamped.maxPanY)
        isSnappedX = snap.snappedX
        isSnappedY = snap.snappedY
        return snap
    }

    fun endInteraction() {
        isInteracting = false
        isSnappedX = false
        isSnappedY = false
        rawPanX = panX
        rawPanY = panY
    }

    fun reset() {
        userScale = CropViewportMath.MIN_USER_SCALE
        panX = 0f
        panY = 0f
        rawPanX = 0f
        rawPanY = 0f
        isSnappedX = false
        isSnappedY = false
        isInteracting = false
    }

    fun computeNormalizedCropRect(): NormalizedCropRect =
        CropViewportMath.computeNormalizedCropRect(
            boxSizePx = boxSizePx,
            mediaW = mediaWidth,
            mediaH = mediaHeight,
            userScale = userScale,
            panX = panX,
            panY = panY
        )

    private fun reclamp() {
        val clamped = CropViewportMath.clampTransform(
            boxSizePx = boxSizePx,
            mediaW = mediaWidth,
            mediaH = mediaHeight,
            userScale = userScale,
            panX = panX,
            panY = panY
        )
        userScale = clamped.userScale
        panX = clamped.panX
        panY = clamped.panY
        rawPanX = clamped.panX
        rawPanY = clamped.panY
    }
}

@Composable
fun rememberCropViewportState(
    mediaWidth: Int = 0,
    mediaHeight: Int = 0,
    boxFraction: Float = CropViewportMath.DEFAULT_BOX_FRACTION
): CropViewportState {
    return remember(boxFraction) {
        CropViewportState(
            mediaWidth = mediaWidth,
            mediaHeight = mediaHeight,
            boxFraction = boxFraction
        )
    }.also { state ->
        SideEffect {
            if (mediaWidth > 0 && mediaHeight > 0) {
                state.setMediaSize(mediaWidth, mediaHeight)
            }
        }
    }
}

/**
 * Full-viewport uncropped 1:1 crop stage shared by both Image and Video sticker editors.
 *
 * - Renders the full media uncropped (portrait or landscape) centered at `(displayedW, displayedH)`
 *   so outer cropped-out regions remain clearly visible behind the dark translucent scrim.
 * - Never applies `ContentScale.Crop`, `aspectRatio(1f)` clipping, or `clipToBounds()` on the 1:1 square.
 * - Draws a subtle `1.dp` hairline border, thin corner ticks, and magnetic center-snap guide lines.
 * - Mounts [InteractiveTextOverlay] as the single unified gesture router + dynamic `Drag to delete` pill.
 */
@Composable
fun SharedCropViewport(
    viewportState: CropViewportState,
    modifier: Modifier = Modifier,
    layers: List<TextLayerState> = emptyList(),
    selectedLayerId: String? = null,
    onSelectLayer: (String?) -> Unit = {},
    onDeleteLayer: (TextLayerState) -> Unit = {},
    onDraggingTextChanged: (Boolean) -> Unit = {},
    textSnapState: TextSnapState = remember { TextSnapState() },
    scrimColor: Color = Color.Black.copy(alpha = 0.55f),
    borderColor: Color = Color.White.copy(alpha = 0.35f),
    cornerTickColor: Color = Color.White.copy(alpha = 0.65f),
    snapGuideColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
    cornerTickLength: Dp = 14.dp,
    deleteZoneBottomPadding: Dp = 24.dp,
    dragToDeleteLabel: String = "Drag to delete",
    releaseToDeleteLabel: String = "Release to delete",
    mediaContent: @Composable (Modifier) -> Unit
) {
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
    ) {
        val viewportW = constraints.maxWidth.toFloat()
        val viewportH = constraints.maxHeight.toFloat()
        SideEffect {
            viewportState.updateViewportSize(viewportW, viewportH)
        }

        val boxSizePx = viewportState.boxSizePx
        val boxLeftPx = viewportState.boxLeftPx
        val boxTopPx = viewportState.boxTopPx

        // Layer 1: Fixed base-size uncropped media; zoom/pan deferred to draw-layer graphicsLayer.
        val mediaW = viewportState.mediaWidth
        val mediaH = viewportState.mediaHeight
        if (boxSizePx > 0f && mediaW > 0 && mediaH > 0) {
            val baseFill = CropViewportMath.computeBaseFillScale(boxSizePx, mediaW, mediaH)
            val baseWidthDp = with(density) { (mediaW.toFloat() * baseFill).toDp() }
            val baseHeightDp = with(density) { (mediaH.toFloat() * baseFill).toDp() }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                mediaContent(
                    Modifier
                        .requiredSize(width = baseWidthDp, height = baseHeightDp)
                        .graphicsLayer {
                            val scale = viewportState.userScale
                            scaleX = scale
                            scaleY = scale
                            translationX = viewportState.panX
                            translationY = viewportState.panY
                        }
                )
            }
        }

        // Layer 2: 4 non-overlapping edge scrim rects (guaranteed clear 1:1 interior) + hairline border + ticks + snap guides.
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (boxSizePx <= 0f) return@Canvas

            val boxRightPx = boxLeftPx + boxSizePx
            val boxBottomPx = boxTopPx + boxSizePx

            // Draw 4 exact, non-overlapping bands strictly outside the active 1:1 crop square
            // (avoids EvenOdd path fill quirks on some Android GPUs and prevents corner double-alpha seams).
            val clampedLeft = boxLeftPx.coerceIn(0f, size.width)
            val clampedTop = boxTopPx.coerceIn(0f, size.height)
            val clampedRight = boxRightPx.coerceIn(clampedLeft, size.width)
            val clampedBottom = boxBottomPx.coerceIn(clampedTop, size.height)
            val centerBandHeight = clampedBottom - clampedTop

            if (clampedTop > 0f) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset.Zero,
                    size = Size(size.width, clampedTop)
                )
            }
            if (clampedBottom < size.height) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(0f, clampedBottom),
                    size = Size(size.width, size.height - clampedBottom)
                )
            }
            if (clampedLeft > 0f && centerBandHeight > 0f) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(0f, clampedTop),
                    size = Size(clampedLeft, centerBandHeight)
                )
            }
            if (clampedRight < size.width && centerBandHeight > 0f) {
                drawRect(
                    color = scrimColor,
                    topLeft = Offset(clampedRight, clampedTop),
                    size = Size(size.width - clampedRight, centerBandHeight)
                )
            }

            // Subtle 1.dp hairline frame — NO thick white border.
            val hairlinePx = 1.dp.toPx()
            drawRect(
                color = borderColor,
                topLeft = Offset(boxLeftPx, boxTopPx),
                size = Size(boxSizePx, boxSizePx),
                style = Stroke(width = hairlinePx)
            )

            // Tasteful ultra-thin corner ticks.
            val tickLen = min(cornerTickLength.toPx(), boxSizePx * 0.2f)
            val tickStroke = 1.5.dp.toPx()
            drawLine(cornerTickColor, Offset(boxLeftPx, boxTopPx), Offset(boxLeftPx + tickLen, boxTopPx), tickStroke, StrokeCap.Round)
            drawLine(cornerTickColor, Offset(boxLeftPx, boxTopPx), Offset(boxLeftPx, boxTopPx + tickLen), tickStroke, StrokeCap.Round)

            drawLine(cornerTickColor, Offset(boxRightPx, boxTopPx), Offset(boxRightPx - tickLen, boxTopPx), tickStroke, StrokeCap.Round)
            drawLine(cornerTickColor, Offset(boxRightPx, boxTopPx), Offset(boxRightPx, boxTopPx + tickLen), tickStroke, StrokeCap.Round)

            drawLine(cornerTickColor, Offset(boxLeftPx, boxBottomPx), Offset(boxLeftPx + tickLen, boxBottomPx), tickStroke, StrokeCap.Round)
            drawLine(cornerTickColor, Offset(boxLeftPx, boxBottomPx), Offset(boxLeftPx, boxBottomPx - tickLen), tickStroke, StrokeCap.Round)

            drawLine(cornerTickColor, Offset(boxRightPx, boxBottomPx), Offset(boxRightPx - tickLen, boxBottomPx), tickStroke, StrokeCap.Round)
            drawLine(cornerTickColor, Offset(boxRightPx, boxBottomPx), Offset(boxRightPx, boxBottomPx - tickLen), tickStroke, StrokeCap.Round)

            // Magnetic center-snap guide hairlines (media pan OR text drag).
            if (viewportState.isSnappedX || textSnapState.isSnappedX) {
                val centerX = boxLeftPx + boxSizePx / 2f
                drawLine(
                    color = snapGuideColor,
                    start = Offset(centerX, boxTopPx),
                    end = Offset(centerX, boxBottomPx),
                    strokeWidth = hairlinePx
                )
            }
            if (viewportState.isSnappedY || textSnapState.isSnappedY) {
                val centerY = boxTopPx + boxSizePx / 2f
                drawLine(
                    color = snapGuideColor,
                    start = Offset(boxLeftPx, centerY),
                    end = Offset(boxRightPx, centerY),
                    strokeWidth = hairlinePx
                )
            }
        }

        // Layer 3: Unified WYSIWYG text overlay + gesture router + dynamic Drag to delete pill.
        InteractiveTextOverlay(
            viewportState = viewportState,
            boxLeftPx = boxLeftPx,
            boxTopPx = boxTopPx,
            boxSizePx = boxSizePx,
            layers = layers,
            selectedLayerId = selectedLayerId,
            onSelectLayer = onSelectLayer,
            onDeleteLayer = onDeleteLayer,
            onDraggingTextChanged = onDraggingTextChanged,
            textSnapState = textSnapState,
            deleteZoneBottomPadding = deleteZoneBottomPadding,
            dragToDeleteLabel = dragToDeleteLabel,
            releaseToDeleteLabel = releaseToDeleteLabel,
            modifier = Modifier.fillMaxSize()
        )
    }
}
