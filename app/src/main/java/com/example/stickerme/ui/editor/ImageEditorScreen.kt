package com.example.stickerme.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.engine.StickerTextRenderer
import java.io.File
import java.util.UUID
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(
    repository: StickerRepository,
    pack: StickerPack,
    onSaveSticker: (StickerItem) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var selectedImagePath by remember { mutableStateOf<Uri?>(null) }
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var imageOffsetX by remember { mutableFloatStateOf(0f) }
    var imageOffsetY by remember { mutableFloatStateOf(0f) }
    var imageScale by remember { mutableFloatStateOf(1f) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        selectedImagePath = uri
    }

    LaunchedEffect(Unit) {
        if (selectedImagePath == null) {
            launcher.launch("image/*")
        }
    }

    LaunchedEffect(selectedImagePath) {
        if (selectedImagePath != null) {
            try {
                val inputStream = context.contentResolver.openInputStream(selectedImagePath!!)
                val rawBmp = BitmapFactory.decodeStream(inputStream)
                inputStream?.close()

                baseBitmap = rawBmp
                imageOffsetX = 0f
                imageOffsetY = 0f
                imageScale = 1f
            } catch (e: Exception) {
                e.printStackTrace()
                baseBitmap = null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Static Sticker Editor", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            val bmp = baseBitmap
                            if (bmp != null && selectedImagePath != null) {
                                try {
                                    val stickerId = UUID.randomUUID().toString()
                                    val outPath = File(context.filesDir, "${stickerId}.webp").absolutePath

                                    val targetSize = 512
                                    val outputBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
                                    val canvas = android.graphics.Canvas(outputBmp)
                                    canvas.drawColor(android.graphics.Color.TRANSPARENT)

                                    val matrix = Matrix()
                                    val minDim = min(bmp.width, bmp.height).toFloat()
                                    val scaleFactor = targetSize / minDim * imageScale
                                    matrix.postScale(scaleFactor, scaleFactor)
                                    val dx = (targetSize - bmp.width * scaleFactor) / 2f + imageOffsetX
                                    val dy = (targetSize - bmp.height * scaleFactor) / 2f + imageOffsetY
                                    matrix.postTranslate(dx, dy)

                                    val paint = android.graphics.Paint().apply {
                                        isAntiAlias = true
                                        isFilterBitmap = true
                                    }
                                    canvas.drawBitmap(bmp, matrix, paint)

                                    StickerTextRenderer.saveBitmapToWebp(outputBmp, outPath)

                                    onSaveSticker(
                                        StickerItem(
                                            id = stickerId,
                                            filePath = outPath,
                                            emojis = listOf("⭐")
                                        )
                                    )
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }
                        },
                        enabled = selectedImagePath != null && baseBitmap != null
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Save")
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save Sticker")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) {
                Text(
                    text = "Position image inside 1:1 active box",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val boxSize = 300.dp
                Box(
                    modifier = Modifier
                        .size(boxSize)
                        .background(Color.DarkGray)
                        .pointerInput(baseBitmap) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                baseBitmap?.let { bmp ->
                                    val newScale = (imageScale * zoom).coerceIn(1f, 4f)

                                    val maxOffsetX = (bmp.width * newScale - 300f).coerceAtLeast(0f) / 2f
                                    val maxOffsetY = (bmp.height * newScale - 300f).coerceAtLeast(0f) / 2f

                                    imageScale = newScale
                                    imageOffsetX = (imageOffsetX + pan.x).coerceIn(-maxOffsetX, maxOffsetX)
                                    imageOffsetY = (imageOffsetY + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (baseBitmap != null) {
                        Image(
                            bitmap = baseBitmap!!.asImageBitmap(),
                            contentDescription = "Crop Image",
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = imageScale,
                                    scaleY = imageScale,
                                    translationX = imageOffsetX,
                                    translationY = imageOffsetY
                                ),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable { launcher.launch("image/*") },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Image, contentDescription = "Select Image", modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Tap to select image", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            color = Color(0xFFD0BCFF),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
                        )
                    }
                }

                OutlinedButton(
                    onClick = { launcher.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(0.8f)
                ) {
                    Icon(Icons.Default.Image, contentDescription = "Change Image", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Choose Another Image")
                }
            }
        }
    }
}
