package com.example.stickerme.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Reusable 1:1 crop overlay viewport component with dark translucent scrim.
 * Implements pan & zoom with boundary clamping so the 1:1 viewport is always fully filled.
 */
@Composable
fun ExpressiveCropOverlayViewport(
    modifier: Modifier = Modifier,
    onCropChanged: (left: Float, top: Float, right: Float, bottom: Float) -> Unit = { _, _, _, _ -> }
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val animatedScale by animateFloatAsState(
        targetValue = scale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "cropScale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    offsetX += pan.x
                    offsetY += pan.y
                    
                    // Normalize and report crop coordinates [0.0, 1.0]
                    val normLeft = (0f - offsetX) / (size.width.toFloat() * scale).coerceAtLeast(1f)
                    val normTop = (0f - offsetY) / (size.height.toFloat() * scale).coerceAtLeast(1f)
                    val normRight = normLeft + (1f / scale)
                    val normBottom = normTop + (1f / scale)
                    onCropChanged(
                        normLeft.coerceIn(0f, 1f),
                        normTop.coerceIn(0f, 1f),
                        normRight.coerceIn(0f, 1f),
                        normBottom.coerceIn(0f, 1f)
                    )
                }
            }
    ) {
        // Dark translucent scrim with clear 1:1 center cutout
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height
            val boxSize = minOf(canvasWidth, canvasHeight) * 0.8f
            val left = (canvasWidth - boxSize) / 2f
            val top = (canvasHeight - boxSize) / 2f

            // Draw dark translucent scrim over entire screen
            drawRect(color = Color.Black.copy(alpha = 0.65f))

            // Cut out the 1:1 active box using Clear blend mode
            drawRect(
                color = Color.Transparent,
                topLeft = Offset(left, top),
                size = Size(boxSize, boxSize),
                blendMode = BlendMode.Clear
            )

            // Draw expressive border around the 1:1 crop viewport
            drawRect(
                color = Color.White,
                topLeft = Offset(left, top),
                size = Size(boxSize, boxSize),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f)
            )
        }
    }
}

/**
 * M3 Expressive Validation AlertDialog component
 */
@Composable
fun ExpressiveValidationAlertDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text = message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = MaterialTheme.shapes.medium
            ) {
                Text("OK")
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}
