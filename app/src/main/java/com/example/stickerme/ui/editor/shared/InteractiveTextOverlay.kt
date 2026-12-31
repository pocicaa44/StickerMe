package com.example.stickerme.ui.editor.shared

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.ui.editor.TextLayerState
import com.example.stickerme.utils.SnapHysteresisCalculator
import kotlin.math.max
import kotlin.math.min

/**
 * Shared observable snap-guide state for text layer dragging inside [SharedCropViewport].
 */
@Stable
class TextSnapState {
    var isSnappedX by mutableStateOf(false)
        internal set
    var isSnappedY by mutableStateOf(false)
        internal set

    fun reset() {
        isSnappedX = false
        isSnappedY = false
    }
}

private enum class GestureMode {
    NONE,
    MEDIA_TRANSFORM,
    TEXT_DRAG,
    TEXT_RESIZE
}

/**
 * Unified WYSIWYG text rendering layer, single-router gesture handler, and dynamic
 * `Drag to delete` zone for both Image and Video sticker editors.
 *
 * - Renders via [StickerTextRenderer.drawLayersToCanvas] so preview matches exported
 *   512x512 PNG pixel-for-pixel.
 * - Uses ONE `pointerInput` gesture router with `rememberUpdatedState` (zero competing
 *   `clickable` vs `detectTransformGestures`, zero stale closures).
 * - Hit-tests text layers in reverse Z-order with >= 48.dp touch target; drags 1:1
 *   (`deltaPx / boxSizePx`).
 * - Guarantees `isDraggingText`, `isOverDeleteZone`, and snap guides reset in `finally`.
 */
@Composable
fun InteractiveTextOverlay(
    viewportState: CropViewportState,
    boxLeftPx: Float,
    boxTopPx: Float,
    boxSizePx: Float,
    layers: List<TextLayerState>,
    selectedLayerId: String?,
    onSelectLayer: (String?) -> Unit,
    onDeleteLayer: (TextLayerState) -> Unit,
    modifier: Modifier = Modifier,
    onDraggingTextChanged: (Boolean) -> Unit = {},
    textSnapState: TextSnapState = remember { TextSnapState() },
    deleteZoneBottomPadding: Dp = 24.dp,
    dragToDeleteLabel: String = "Drag to delete",
    releaseToDeleteLabel: String = "Release to delete"
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val typefaceCache = StickerTextRenderer.sharedTypefaceCache
    val layoutCache = remember { StickerTextRenderer.createLayoutCache() }
    val filesDir = remember(context) { context.applicationContext.filesDir }

    DisposableEffect(layoutCache) {
        onDispose { layoutCache.clear() }
    }

    val selectionColor = MaterialTheme.colorScheme.primary
    val deleteHighlightColor = MaterialTheme.colorScheme.error

    var isDraggingText by remember { mutableStateOf(false) }
    var draggedLayerId by remember { mutableStateOf<String?>(null) }
    var isOverDeleteZone by remember { mutableStateOf(false) }
    var overlayOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var deleteZoneBoundsInRoot by remember { mutableStateOf<Rect?>(null) }

    // Latest-value holders so pointerInput(Unit) never captures stale state or callbacks.
    val currentLayers by rememberUpdatedState(layers)
    val currentSelectedId by rememberUpdatedState(selectedLayerId)
    val currentViewportState by rememberUpdatedState(viewportState)
    val currentBoxLeft by rememberUpdatedState(boxLeftPx)
    val currentBoxTop by rememberUpdatedState(boxTopPx)
    val currentBoxSize by rememberUpdatedState(boxSizePx)
    val currentOnSelect by rememberUpdatedState(onSelectLayer)
    val currentOnDelete by rememberUpdatedState(onDeleteLayer)
    val currentOnDraggingChanged by rememberUpdatedState(onDraggingTextChanged)
    val currentTextSnap by rememberUpdatedState(textSnapState)
    val currentHaptic by rememberUpdatedState(haptic)
    val currentDensity by rememberUpdatedState(density)

    val minTouchTargetPx = with(density) { 48.dp.toPx() }
    val handleTouchRadiusPx = with(density) { 26.dp.toPx() }
    val textHitPaddingPx = with(density) { 8.dp.toPx() }
    val deleteZoneHaloPx = with(density) { 12.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayOriginInRoot = coords.positionInRoot()
            }
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val curLayers = currentLayers
                    val curBoxLeft = currentBoxLeft
                    val curBoxTop = currentBoxTop
                    val curBoxSize = currentBoxSize
                    val curViewport = currentViewportState

                    val downPos = down.position
                    val boxLocalDown = Offset(downPos.x - curBoxLeft, downPos.y - curBoxTop)

                    var mode = GestureMode.NONE
                    var activeLayer: TextLayerState? = null
                    var rawTextX = 0f
                    var rawTextY = 0f
                    var resizeStartDist = 1f
                    var resizeStartScale = 1f
                    var movedBeyondSlop = false
                    var hadMultiTouch = false
                    var textDragActive = false
                    var wasOverDelete = false
                    var completedNormally = false

                    val mediaSnap = SnapHysteresisCalculator.fromDensity(currentDensity.density)
                    val textSnap = SnapHysteresisCalculator.fromDensity(currentDensity.density)

                    // 1. Check corner resize handle of currently selected text layer first.
                    val selectedLayer = curLayers.firstOrNull { it.id == currentSelectedId }
                    if (selectedLayer != null && curBoxSize > 0f) {
                        val bounds = StickerTextRenderer.measureLayerBounds(
                            layer = selectedLayer,
                            canvasSizePx = curBoxSize,
                            typefaceCache = typefaceCache,
                            filesDir = filesDir,
                            layoutCache = layoutCache,
                            density = currentDensity.density
                        )
                        val handleCenter = Offset(bounds.right, bounds.bottom)
                        if ((boxLocalDown - handleCenter).getDistance() <= handleTouchRadiusPx) {
                            mode = GestureMode.TEXT_RESIZE
                            activeLayer = selectedLayer
                            val center = Offset(bounds.cx, bounds.cy)
                            resizeStartDist = max((boxLocalDown - center).getDistance(), 12f)
                            resizeStartScale = selectedLayer.scale
                        }
                    }

                    // 2. Hit-test text layers in reverse Z-order with >= 48.dp touch target.
                    if (mode == GestureMode.NONE && curBoxSize > 0f) {
                        val hit = curLayers.asReversed().firstOrNull { layer ->
                            val bounds = StickerTextRenderer.measureLayerBounds(
                                layer = layer,
                                canvasSizePx = curBoxSize,
                                typefaceCache = typefaceCache,
                                filesDir = filesDir,
                                layoutCache = layoutCache,
                                density = currentDensity.density
                            )
                            val halfMin = minTouchTargetPx / 2f
                            val hitLeft = min(bounds.left, bounds.cx - halfMin) - textHitPaddingPx
                            val hitRight = max(bounds.right, bounds.cx + halfMin) + textHitPaddingPx
                            val hitTop = min(bounds.top, bounds.cy - halfMin) - textHitPaddingPx
                            val hitBottom = max(bounds.bottom, bounds.cy + halfMin) + textHitPaddingPx
                            val isSelectedLayer = layer.id == currentSelectedId
                            val effectiveLeft = if (isSelectedLayer) hitLeft else max(hitLeft, 0f)
                            val effectiveRight = if (isSelectedLayer) hitRight else min(hitRight, curBoxSize)
                            val effectiveTop = if (isSelectedLayer) hitTop else max(hitTop, 0f)
                            val effectiveBottom = if (isSelectedLayer) hitBottom else min(hitBottom, curBoxSize)
                            effectiveLeft <= effectiveRight &&
                                effectiveTop <= effectiveBottom &&
                                boxLocalDown.x in effectiveLeft..effectiveRight &&
                                boxLocalDown.y in effectiveTop..effectiveBottom
                        }
                        if (hit != null) {
                            mode = GestureMode.TEXT_DRAG
                            activeLayer = hit
                            rawTextX = hit.x
                            rawTextY = hit.y
                            // Seed snap state silently so starting centered avoids an immediate buzz.
                            val centerPx = curBoxSize / 2f
                            textSnap.evaluate(rawTextX * curBoxSize, rawTextY * curBoxSize, centerPx, centerPx)
                            currentOnSelect(hit.id)
                        }
                    }

                    // 3. Empty space -> pan/zoom background media via shared CropViewportState.
                    if (mode == GestureMode.NONE) {
                        mode = GestureMode.MEDIA_TRANSFORM
                        curViewport.beginInteraction()
                        mediaSnap.evaluate(curViewport.panX, curViewport.panY, 0f, 0f)
                    }

                    var prevCentroid = downPos
                    var prevSpan = 0f
                    var prevPressedCount = 1
                    var accumulatedTravel = 0f

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                completedNormally = true
                                break
                            }

                            val centroid = calculateCentroid(pressed)
                            val span = if (pressed.size >= 2) calculateSpan(pressed, centroid) else 0f
                            if (pressed.size >= 2) {
                                hadMultiTouch = true
                            }

                            // Re-anchor centroid/span when pointer count changes to prevent jump glitches.
                            if (pressed.size != prevPressedCount) {
                                prevCentroid = centroid
                                prevSpan = span
                                prevPressedCount = pressed.size
                                pressed.forEach { it.consume() }
                                continue
                            }

                            val pan = centroid - prevCentroid
                            val zoomFactor = if (pressed.size >= 2 && prevSpan > 1f && span > 1f) {
                                span / prevSpan
                            } else {
                                1f
                            }
                            accumulatedTravel += pan.getDistance()
                            if (!movedBeyondSlop && (accumulatedTravel > touchSlop || pressed.size >= 2)) {
                                movedBeyondSlop = true
                            }

                            when (mode) {
                                GestureMode.TEXT_DRAG -> {
                                    val layer = activeLayer
                                    if (layer != null && curBoxSize > 0f) {
                                        if (movedBeyondSlop && !textDragActive) {
                                            textDragActive = true
                                            isDraggingText = true
                                            draggedLayerId = layer.id
                                            currentOnDraggingChanged(true)
                                        }

                                        if (zoomFactor != 1f) {
                                            layer.scale = (layer.scale * zoomFactor).coerceIn(
                                                TextLayerState.MIN_SCALE,
                                                TextLayerState.MAX_SCALE
                                            )
                                        }

                                        if (movedBeyondSlop) {
                                            rawTextX = (rawTextX + pan.x / curBoxSize).coerceIn(
                                                TextLayerState.MIN_POS,
                                                TextLayerState.MAX_POS
                                            )
                                            rawTextY = (rawTextY + pan.y / curBoxSize).coerceIn(
                                                TextLayerState.MIN_POS,
                                                TextLayerState.MAX_POS
                                            )

                                            val centerPx = curBoxSize / 2f
                                            val snap = textSnap.evaluate(
                                                x = rawTextX * curBoxSize,
                                                y = rawTextY * curBoxSize,
                                                targetX = centerPx,
                                                targetY = centerPx
                                            )
                                            layer.x = (snap.x / curBoxSize).coerceIn(
                                                TextLayerState.MIN_POS,
                                                TextLayerState.MAX_POS
                                            )
                                            layer.y = (snap.y / curBoxSize).coerceIn(
                                                TextLayerState.MIN_POS,
                                                TextLayerState.MAX_POS
                                            )
                                            currentTextSnap.isSnappedX = snap.snappedX
                                            currentTextSnap.isSnappedY = snap.snappedY
                                            if (snap.enteredSnapX || snap.enteredSnapY) {
                                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }

                                            // Check actual finger position against root delete pill bounds.
                                            val pointerInRoot = overlayOriginInRoot + centroid
                                            val deleteRect = deleteZoneBoundsInRoot
                                            val overDelete = deleteRect != null &&
                                                deleteRect.inflate(deleteZoneHaloPx).contains(pointerInRoot)
                                            if (overDelete != wasOverDelete) {
                                                wasOverDelete = overDelete
                                                isOverDeleteZone = overDelete
                                                if (overDelete) {
                                                    currentHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            }
                                        }
                                    }
                                }

                                GestureMode.TEXT_RESIZE -> {
                                    val layer = activeLayer
                                    if (layer != null && curBoxSize > 0f) {
                                        val layerCenter = Offset(layer.x * curBoxSize, layer.y * curBoxSize)
                                        val pointerInBox = Offset(centroid.x - curBoxLeft, centroid.y - curBoxTop)
                                        val curDist = (pointerInBox - layerCenter).getDistance()
                                        val ratio = curDist / max(resizeStartDist, 12f)
                                        layer.scale = (resizeStartScale * ratio).coerceIn(
                                            TextLayerState.MIN_SCALE,
                                            TextLayerState.MAX_SCALE
                                        )
                                    }
                                }

                                GestureMode.MEDIA_TRANSFORM -> {
                                    if (movedBeyondSlop || zoomFactor != 1f) {
                                        val snap = curViewport.applyTransformDelta(
                                            zoomChange = zoomFactor,
                                            panDeltaX = pan.x,
                                            panDeltaY = pan.y,
                                            snapCalculator = mediaSnap
                                        )
                                        if (snap.enteredSnapX || snap.enteredSnapY) {
                                            currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                }

                                GestureMode.NONE -> Unit
                            }

                            prevCentroid = centroid
                            prevSpan = span
                            pressed.forEach { it.consume() }
                        }

                        if (completedNormally) {
                            if (mode == GestureMode.TEXT_DRAG && textDragActive && wasOverDelete && activeLayer != null) {
                                currentHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnDelete(activeLayer)
                            } else if (mode == GestureMode.MEDIA_TRANSFORM && !hadMultiTouch && !movedBeyondSlop) {
                                currentOnSelect(null)
                            }
                        }
                    } finally {
                        // ALWAYS reset transient drag/delete/snap states on release or cancellation.
                        isDraggingText = false
                        draggedLayerId = null
                        isOverDeleteZone = false
                        currentOnDraggingChanged(false)
                        currentTextSnap.reset()
                        if (mode == GestureMode.MEDIA_TRANSFORM) {
                            curViewport.endInteraction()
                        }
                    }
                }
            }
    ) {
        // Text render canvas using the exact same StickerTextRenderer pipeline as 512x512 export.
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (boxSizePx <= 0f) return@Canvas

            // Read reactive layer state explicitly so Compose tracks every property edit.
            layers.forEach { layer ->
                layer.text
                layer.x
                layer.y
                layer.scale
                layer.baseFontSizeRatio
                layer.fontWeight
                layer.fontPath
                layer.fillColor
                layer.outlineColor
                layer.strokeWidth512
                layer.letterSpacingEm
                layer.shadowEnabled
            }

            val nativeCanvas = drawContext.canvas.nativeCanvas
            nativeCanvas.save()
            try {
                nativeCanvas.translate(boxLeftPx, boxTopPx)
                // Clip strictly to the 1:1 active box so overflowing text, strokes, and shadows
                // never bleed onto the dark outer area and match the 512x512 export bounds.
                nativeCanvas.clipRect(0f, 0f, boxSizePx, boxSizePx)
                StickerTextRenderer.drawLayersToCanvas(
                    canvas = nativeCanvas,
                    layers = layers,
                    canvasSizePx = boxSizePx,
                    typefaceCache = typefaceCache,
                    filesDir = filesDir,
                    layoutCache = layoutCache,
                    density = density.density
                )
            } finally {
                nativeCanvas.restore()
            }

            // Draw selection box & corner resize handle outside crop clip so handles remain usable.
            val selected = layers.firstOrNull { it.id == selectedLayerId }
            if (selected != null && selected.text.isNotEmpty()) {
                val bounds = StickerTextRenderer.measureLayerBounds(
                    layer = selected,
                    canvasSizePx = boxSizePx,
                    typefaceCache = typefaceCache,
                    filesDir = filesDir,
                    layoutCache = layoutCache,
                    density = density.density
                )
                val pad = 6.dp.toPx()
                val left = boxLeftPx + bounds.left - pad
                val top = boxTopPx + bounds.top - pad
                val right = boxLeftPx + bounds.right + pad
                val bottom = boxTopPx + bounds.bottom + pad
                val frameColor = if (isOverDeleteZone && draggedLayerId == selected.id) {
                    deleteHighlightColor
                } else {
                    selectionColor.copy(alpha = 0.9f)
                }

                drawRoundRect(
                    color = frameColor,
                    topLeft = Offset(left, top),
                    size = Size((right - left).coerceAtLeast(1f), (bottom - top).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    style = Stroke(
                        width = 1.25.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                )

                // Bottom-right visual resize handle (invisible touch radius is 26.dp).
                if (!isDraggingText) {
                    val handleCenter = Offset(boxLeftPx + bounds.right, boxTopPx + bounds.bottom)
                    val radius = 9.dp.toPx()
                    drawCircle(color = frameColor, radius = radius, center = handleCenter)
                    drawCircle(
                        color = Color.White,
                        radius = radius,
                        center = handleCenter,
                        style = Stroke(width = 1.75.dp.toPx())
                    )
                    val iconHalf = 3.5.dp.toPx()
                    drawLine(
                        color = Color.White,
                        start = Offset(handleCenter.x - iconHalf, handleCenter.y - iconHalf),
                        end = Offset(handleCenter.x + iconHalf, handleCenter.y + iconHalf),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Dynamic `Drag to delete` pill — IMPOSSIBLE to appear while idle.
        AnimatedVisibility(
            visible = isDraggingText && draggedLayerId != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = deleteZoneBottomPadding),
            enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                slideInVertically(
                    initialOffsetY = { it / 2 },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ),
            exit = fadeOut(animationSpec = spring(stiffness = Spring.StiffnessMedium)) +
                slideOutVertically(
                    targetOffsetY = { it / 2 },
                    animationSpec = spring(stiffness = Spring.StiffnessMedium)
                )
        ) {
            DisposableEffect(Unit) {
                onDispose {
                    deleteZoneBoundsInRoot = null
                }
            }

            DeleteZonePill(
                isOverDeleteZone = isOverDeleteZone,
                dragToDeleteLabel = dragToDeleteLabel,
                releaseToDeleteLabel = releaseToDeleteLabel,
                onBoundsChanged = { deleteZoneBoundsInRoot = it }
            )
        }
    }
}

@Composable
private fun DeleteZonePill(
    isOverDeleteZone: Boolean,
    dragToDeleteLabel: String,
    releaseToDeleteLabel: String,
    onBoundsChanged: (Rect) -> Unit
) {
    val pillScaleState = animateFloatAsState(
        targetValue = if (isOverDeleteZone) 1.12f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "deleteZoneScale"
    )
    val pillContainerColor by animateColorAsState(
        targetValue = if (isOverDeleteZone) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f)
        },
        label = "deleteZoneContainer"
    )
    val pillContentColor by animateColorAsState(
        targetValue = if (isOverDeleteZone) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        label = "deleteZoneContent"
    )

    Surface(
        modifier = Modifier
            .graphicsLayer {
                val s = pillScaleState.value
                scaleX = s
                scaleY = s
            }
            .onGloballyPositioned { coords ->
                onBoundsChanged(coords.boundsInRoot())
            },
        shape = RoundedCornerShape(50),
        color = pillContainerColor,
        contentColor = pillContentColor,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isOverDeleteZone) Icons.Rounded.Delete else Icons.Rounded.DeleteOutline,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = if (isOverDeleteZone) releaseToDeleteLabel else dragToDeleteLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private fun calculateCentroid(changes: List<androidx.compose.ui.input.pointer.PointerInputChange>): Offset {
    var sumX = 0f
    var sumY = 0f
    for (c in changes) {
        sumX += c.position.x
        sumY += c.position.y
    }
    return Offset(sumX / changes.size, sumY / changes.size)
}

private fun calculateSpan(
    changes: List<androidx.compose.ui.input.pointer.PointerInputChange>,
    centroid: Offset
): Float {
    var total = 0f
    for (c in changes) {
        total += (c.position - centroid).getDistance()
    }
    return total / changes.size
}
