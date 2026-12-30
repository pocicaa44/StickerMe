package com.example.stickerme.ui.editor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.ui.TextLayerState
import kotlinx.coroutines.delay
import java.io.File
import java.util.UUID
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoTrimScreen(
    onNext: (Uri, Long, Long, Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var useAudio by remember { mutableStateOf(true) }

    var videoDurationMs by remember { mutableLongStateOf(10000L) }
    var trimStartMs by remember { mutableLongStateOf(0L) }
    var trimEndMs by remember { mutableLongStateOf(10000L) }

    var showDurationErrorDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    val videoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val duration = getVideoDurationMs(context, uri)
            if (duration > 60000L) {
                errorMessage = "Video maksimal 1 menit"
                showDurationErrorDialog = true
            } else {
                videoUri = uri
                videoDurationMs = if (duration > 0) duration else 10000L
                trimStartMs = 0L
                trimEndMs = minOf(videoDurationMs, 10000L)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (videoUri == null) {
            videoLauncher.launch("video/*")
        }
    }

    val exoPlayer = remember(videoUri) {
        videoUri?.let { uri ->
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
                playWhenReady = true
                repeatMode = ExoPlayer.REPEAT_MODE_OFF
                volume = if (useAudio) 1f else 0f
            }
        }
    }

    LaunchedEffect(exoPlayer, trimStartMs, trimEndMs) {
        exoPlayer?.let { player ->
            player.seekTo(trimStartMs)
            while (true) {
                delay(50L)
                if (player.isPlaying) {
                    if (player.currentPosition >= trimEndMs) {
                        player.seekTo(trimStartMs)
                    }
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer?.release()
        }
    }

    LaunchedEffect(useAudio, exoPlayer) {
        exoPlayer?.volume = if (useAudio) 1f else 0f
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trim Video (Max 10s)", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            if (videoUri != null) {
                                onNext(videoUri!!, trimStartMs, trimEndMs, useAudio)
                            }
                        },
                        enabled = videoUri != null
                    ) {
                        Text("Next")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF121212))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(Color.Black, shape = MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center
            ) {
                if (videoUri != null && exoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = exoPlayer
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(2.dp, Color.White.copy(alpha = 0.3f), MaterialTheme.shapes.medium)
                    )
                } else {
                    Text("Select a video file", color = Color.LightGray)
                }

                FilledTonalIconToggleButton(
                    checked = useAudio,
                    onCheckedChange = { useAudio = it },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = if (useAudio) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = "Audio Toggle"
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val startSec = String.format("%.1fs", trimStartMs / 1000f)
                val endSec = String.format("%.1fs", trimEndMs / 1000f)
                val durSec = String.format("%.1fs", (trimEndMs - trimStartMs) / 1000f)
                Text("Trim: $startSec - $endSec", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Range: $durSec / 10.0s max", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(Color.DarkGray, shape = MaterialTheme.shapes.small)
                    .pointerInput(videoDurationMs) {
                        detectTransformGestures { _, pan, _, _ ->
                            val deltaMs = (pan.x / size.width * videoDurationMs).toLong()
                            val maxRangeMs = minOf(10000L, videoDurationMs)
                            var newStart = (trimStartMs + deltaMs).coerceIn(0L, videoDurationMs - maxRangeMs)
                            var newEnd = newStart + maxRangeMs
                            if (newEnd > videoDurationMs) {
                                newEnd = videoDurationMs
                                newStart = maxOf(0L, newEnd - maxRangeMs)
                            }
                            trimStartMs = newStart
                            trimEndMs = newEnd
                            exoPlayer?.seekTo(trimStartMs)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val startFraction = (trimStartMs.toFloat() / videoDurationMs.toFloat()).coerceIn(0f, 1f)
                    val endFraction = (trimEndMs.toFloat() / videoDurationMs.toFloat()).coerceIn(0f, 1f)

                    val startX = startFraction * size.width
                    val endX = endFraction * size.width

                    if (startX > 0f) {
                        drawRect(color = Color.Black.copy(alpha = 0.75f), topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(startX, size.height))
                    }
                    if (endX < size.width) {
                        drawRect(color = Color.Black.copy(alpha = 0.75f), topLeft = Offset(endX, 0f), size = androidx.compose.ui.geometry.Size(size.width - endX, size.height))
                    }

                    drawRect(color = Color.White, topLeft = Offset(startX, 0f), size = androidx.compose.ui.geometry.Size(endX - startX, size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f))
                    drawRect(color = Color.White, topLeft = Offset(startX - 8f, 0f), size = androidx.compose.ui.geometry.Size(16f, size.height))
                    drawRect(color = Color.White, topLeft = Offset(endX - 8f, 0f), size = androidx.compose.ui.geometry.Size(16f, size.height))
                }
            }

            Spacer(modifier = Modifier.weight(1f))
        }
    }

    if (showDurationErrorDialog) {
        AlertDialog(
            onDismissRequest = {
                showDurationErrorDialog = false
                onCancel()
            },
            title = { Text("Video Terlalu Panjang", fontWeight = FontWeight.Bold) },
            text = { Text(errorMessage) },
            confirmButton = {
                Button(onClick = {
                    showDurationErrorDialog = false
                    onCancel()
                }) {
                    Text("OK")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditorScreen(
    videoUri: Uri?,
    trimStartMs: Long,
    trimEndMs: Long,
    initialAudio: Boolean,
    pack: StickerPack,
    onSaveSticker: (StickerItem) -> Unit,
    onBackToTrim: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var useAudio by remember { mutableStateOf(initialAudio) }

    val exoPlayer = remember(videoUri) {
        videoUri?.let { uri ->
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
                playWhenReady = true
                repeatMode = ExoPlayer.REPEAT_MODE_OFF
                volume = if (useAudio) 1f else 0f
            }
        }
    }

    LaunchedEffect(exoPlayer, trimStartMs, trimEndMs) {
        exoPlayer?.let { player ->
            player.seekTo(trimStartMs)
            while (true) {
                delay(50L)
                if (player.isPlaying) {
                    if (player.currentPosition >= trimEndMs) {
                        player.seekTo(trimStartMs)
                    }
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer?.release()
        }
    }

    LaunchedEffect(useAudio, exoPlayer) {
        exoPlayer?.volume = if (useAudio) 1f else 0f
    }

    val textLayers = remember { mutableStateListOf<TextLayerState>() }
    var activeLayerId by remember { mutableStateOf<String?>(null) }
    var isDraggingLayer by remember { mutableStateOf(false) }

    var showAddTextDialog by remember { mutableStateOf(false) }
    var currentEditText by remember { mutableStateOf("") }
    var currentColorIndex by remember { mutableStateOf(0) }
    var layerToDelete by remember { mutableStateOf<TextLayerState?>(null) }

    val colors = listOf(
        android.graphics.Color.WHITE to "White",
        android.graphics.Color.YELLOW to "Yellow",
        android.graphics.Color.CYAN to "Cyan",
        android.graphics.Color.MAGENTA to "Magenta",
        android.graphics.Color.RED to "Red",
        android.graphics.Color.GREEN to "Green",
        android.graphics.Color.BLACK to "Black"
    )

    var videoScale by remember { mutableFloatStateOf(1f) }
    var videoOffsetX by remember { mutableFloatStateOf(0f) }
    var videoOffsetY by remember { mutableFloatStateOf(0f) }

    var isSnappedX by remember { mutableStateOf(false) }
    var isSnappedY by remember { mutableStateOf(false) }
    var snapPullX by remember { mutableFloatStateOf(0f) }
    var snapPullY by remember { mutableFloatStateOf(0f) }

    val enterThresholdPx = 12f
    val escapeThresholdPx = 26f
    val canvasCenterX = 160f
    val canvasCenterY = 160f

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Video Sticker Editor", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            if (videoUri != null) {
                                try {
                                    val stickerId = UUID.randomUUID().toString()
                                    val outPath = File(context.filesDir, "${stickerId}.mp4").absolutePath
                                    context.contentResolver.openInputStream(videoUri)?.use { input ->
                                        File(outPath).outputStream().use { output ->
                                            input.copyTo(output)
                                        }
                                    }

                                    onSaveSticker(
                                        StickerItem(
                                            id = stickerId,
                                            filePath = outPath,
                                            emojis = listOf("🎬"),
                                            audioPath = if (useAudio) outPath else null
                                        )
                                    )
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }
                        },
                        enabled = videoUri != null
                    ) {
                        Text("Save")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF121212))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(320.dp)
                        .background(Color.Black, shape = MaterialTheme.shapes.medium)
                        .pointerInput(activeLayerId) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                isDraggingLayer = true
                                activeLayerId?.let { id ->
                                    val layer = textLayers.find { it.id == id }
                                    layer?.let {
                                        if (!isSnappedX) {
                                            it.x += pan.x * 1.5f
                                            if (abs(it.x - canvasCenterX) <= enterThresholdPx) {
                                                isSnappedX = true
                                                it.x = canvasCenterX
                                                snapPullX = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        } else {
                                            snapPullX += pan.x * 1.5f
                                            if (abs(snapPullX) >= escapeThresholdPx) {
                                                isSnappedX = false
                                                it.x = canvasCenterX + snapPullX
                                                snapPullX = 0f
                                            } else {
                                                it.x = canvasCenterX
                                            }
                                        }

                                        if (!isSnappedY) {
                                            it.y += pan.y * 1.5f
                                            if (abs(it.y - canvasCenterY) <= enterThresholdPx) {
                                                isSnappedY = true
                                                it.y = canvasCenterY
                                                snapPullY = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        } else {
                                            snapPullY += pan.y * 1.5f
                                            if (abs(snapPullY) >= escapeThresholdPx) {
                                                isSnappedY = false
                                                it.y = canvasCenterY + snapPullY
                                                snapPullY = 0f
                                            } else {
                                                it.y = canvasCenterY
                                            }
                                        }

                                        it.scale = (it.scale * zoom).coerceIn(0.4f, 4f)
                                    }
                                } ?: run {
                                    videoOffsetX += pan.x
                                    videoOffsetY += pan.y
                                    videoScale = (videoScale * zoom).coerceIn(0.5f, 3f)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (videoUri != null && exoPlayer != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = videoScale,
                                    scaleY = videoScale,
                                    translationX = videoOffsetX,
                                    translationY = videoOffsetY
                                )
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        player = exoPlayer
                                        layoutParams = FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(280.dp)
                                    .align(Alignment.Center)
                                    .border(2.dp, Color.White, MaterialTheme.shapes.small)
                            )
                        }

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            if (isSnappedX) {
                                drawLine(
                                    color = Color(0xFF00E5FF),
                                    start = Offset(size.width / 2f, 0f),
                                    end = Offset(size.width / 2f, size.height),
                                    strokeWidth = 3f
                                )
                            }
                            if (isSnappedY) {
                                drawLine(
                                    color = Color(0xFF00E5FF),
                                    start = Offset(0f, size.height / 2f),
                                    end = Offset(size.width, size.height / 2f),
                                    strokeWidth = 3f
                                )
                            }
                        }

                        Box(modifier = Modifier.fillMaxSize()) {
                            textLayers.forEach { layer ->
                                val isSelected = activeLayerId == layer.id
                                Box(
                                    modifier = Modifier
                                        .offset(layer.x.dp, layer.y.dp)
                                        .clickable { activeLayerId = layer.id }
                                        .then(
                                            if (isSelected) Modifier.border(2.dp, Color.Cyan, MaterialTheme.shapes.small)
                                            else Modifier
                                        )
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        text = layer.text,
                                        color = Color(layer.color),
                                        fontSize = (layer.size * layer.scale).sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    FilledTonalIconToggleButton(
                        checked = useAudio,
                        onCheckedChange = { useAudio = it },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (useAudio) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Audio Toggle"
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            currentEditText = "Sticker Me"
                            showAddTextDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add Text", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Teks")
                    }
                    OutlinedButton(
                        onClick = onBackToTrim,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Crop, contentDescription = "Trim", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Trim Ulang")
                    }
                }

                if (textLayers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Layers:", fontSize = 12.sp, color = Color.Gray)
                        textLayers.forEach { layer ->
                            FilterChip(
                                selected = activeLayerId == layer.id,
                                onClick = { activeLayerId = layer.id },
                                label = { Text(layer.text.take(8)) },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { layerToDelete = layer },
                                        modifier = Modifier.size(16.dp)
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Delete", tint = Color.Red)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isDraggingLayer,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.extraLarge,
                    tonalElevation = 8.dp,
                    modifier = Modifier
                        .clickable {
                            activeLayerId?.let { id ->
                                textLayers.find { it.id == id }?.let { layerToDelete = it }
                            }
                            isDraggingLayer = false
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Trash", tint = MaterialTheme.colorScheme.onErrorContainer)
                        Text("Drag to delete", color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showAddTextDialog) {
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            title = { Text("Add Text Layer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentEditText,
                        onValueChange = { currentEditText = it },
                        label = { Text("Text content") }
                    )
                    Text("Color Palette:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        colors.forEachIndexed { idx, pair ->
                            FilterChip(
                                selected = currentColorIndex == idx,
                                onClick = { currentColorIndex = idx },
                                label = { Text(pair.second, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (currentEditText.isNotBlank()) {
                        val newLayer = TextLayerState(
                            initialText = currentEditText,
                            initialColor = colors[currentColorIndex].first,
                            initialX = 100f,
                            initialY = 120f + (textLayers.size * 50f)
                        )
                        textLayers.add(newLayer)
                        activeLayerId = newLayer.id
                        showAddTextDialog = false
                    }
                }) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (layerToDelete != null) {
        AlertDialog(
            onDismissRequest = { layerToDelete = null },
            title = { Text("Hapus Teks?") },
            text = { Text("Apakah kamu yakin ingin menghapus teks ini dari stiker video?") },
            confirmButton = {
                Button(
                    onClick = {
                        layerToDelete?.let { layer ->
                            textLayers.remove(layer)
                            if (activeLayerId == layer.id) activeLayerId = textLayers.lastOrNull()?.id
                        }
                        layerToDelete = null
                        isDraggingLayer = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { layerToDelete = null }) {
                    Text("Batal")
                }
            }
        )
    }
}

fun getVideoDurationMs(context: Context, uri: Uri): Long {
    return try {
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, uri)
        val durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        retriever.release()
        durationStr?.toLongOrNull() ?: 0L
    } catch (e: Exception) {
        e.printStackTrace()
        0L
    }
}
