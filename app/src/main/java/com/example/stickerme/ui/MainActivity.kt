package com.example.stickerme.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.engine.TextConfig
import com.example.stickerme.ui.editor.VideoTrimScreen
import com.example.stickerme.ui.editor.VideoEditorScreen
import com.example.stickerme.ui.editor.TextLayerState
import java.io.File
import java.util.UUID
import kotlin.math.abs

class MainActivity : ComponentActivity() {
    private lateinit var repository: StickerRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = StickerRepository(this)

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFD0BCFF),
                    onPrimary = Color(0xFF381E72),
                    primaryContainer = Color(0xFF4F378B),
                    onPrimaryContainer = Color(0xFFEADDFF),
                    secondary = Color(0xFFCCC2DC),
                    surface = Color(0xFF121212),
                    onSurface = Color(0xFFE6E1E5),
                    background = Color(0xFF121212),
                    onBackground = Color(0xFFE6E1E5)
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainAppNav(repository)
                }
            }
        }
    }
}

enum class StickerEditorMode { IMAGE, TRIM, EDIT_VIDEO }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppNav(repository: StickerRepository) {
    var packs by remember { mutableStateOf(repository.getStickerPacks()) }
    var selectedPack by remember { mutableStateOf<StickerPack?>(null) }
    var isEditingSticker by remember { mutableStateOf(false) }
    var stickerEditorMode by remember { mutableStateOf<StickerEditorMode?>(null) }

    var draftVideoUri by remember { mutableStateOf<Uri?>(null) }
    var draftTrimStartMs by remember { mutableLongStateOf(0L) }
    var draftTrimEndMs by remember { mutableLongStateOf(10000L) }
    var draftUseAudio by remember { mutableStateOf(true) }

    var showCreatePackDialog by remember { mutableStateOf(false) }
    var showAddFontDialog by remember { mutableStateOf(false) }
    var showMediaTypeDialog by remember { mutableStateOf(false) }

    fun refresh() {
        packs = repository.getStickerPacks()
        selectedPack?.let { current ->
            selectedPack = packs.find { it.identifier == current.identifier }
        }
    }

    Scaffold(
        topBar = {
            if (!isEditingSticker) {
                TopAppBar(
                    title = { Text("Sticker Me", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    actions = {
                        IconButton(onClick = { showAddFontDialog = true }) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "Add Font",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (!isEditingSticker) {
                if (selectedPack == null) {
                    FloatingActionButton(onClick = { showCreatePackDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Create Pack")
                    }
                } else {
                    FloatingActionButton(onClick = { showMediaTypeDialog = true }) {
                        Icon(Icons.Default.Edit, contentDescription = "Add Sticker")
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(if (isEditingSticker) PaddingValues(0.dp) else padding)) {
            if (selectedPack == null) {
                HomeScreen(
                    packs = packs,
                    onPackClick = { selectedPack = it },
                    onCreatePackClick = { showCreatePackDialog = true }
                )
            } else if (!isEditingSticker) {
                PackDetailScreen(
                    pack = selectedPack!!,
                    onBack = { selectedPack = null },
                    onAddSticker = { showMediaTypeDialog = true },
                    onDeleteSticker = { stickerId ->
                        val updatedStickers = selectedPack!!.stickers.filter { it.id != stickerId }.toMutableList()
                        val updatedPack = selectedPack!!.copy(stickers = updatedStickers)
                        repository.updateStickerPack(updatedPack)
                        refresh()
                    },
                    onExportToWhatsApp = { context ->
                        exportToWhatsApp(context, selectedPack!!)
                    }
                )
            } else {
                when (stickerEditorMode) {
                    StickerEditorMode.IMAGE -> {
                        com.example.stickerme.ui.editor.ImageEditorScreen(
                            repository = repository,
                            pack = selectedPack!!,
                            onSaveSticker = { newSticker ->
                                selectedPack!!.stickers.add(newSticker)
                                repository.updateStickerPack(selectedPack!!)
                                isEditingSticker = false
                                refresh()
                            },
                            onCancel = { isEditingSticker = false }
                        )
                    }
                    StickerEditorMode.TRIM -> {
                        VideoTrimScreen(
                            onNext = { uri, startMs, endMs, audio ->
                                draftVideoUri = uri
                                draftTrimStartMs = startMs
                                draftTrimEndMs = endMs
                                draftUseAudio = audio
                                stickerEditorMode = StickerEditorMode.EDIT_VIDEO
                            },
                            onCancel = { isEditingSticker = false }
                        )
                    }
                    StickerEditorMode.EDIT_VIDEO -> {
                        VideoEditorScreen(
                            videoUri = draftVideoUri,
                            trimStartMs = draftTrimStartMs,
                            trimEndMs = draftTrimEndMs,
                            initialAudio = draftUseAudio,
                            pack = selectedPack!!,
                            onSaveSticker = { newSticker ->
                                selectedPack!!.stickers.add(newSticker)
                                repository.updateStickerPack(selectedPack!!)
                                isEditingSticker = false
                                refresh()
                            },
                            onBackToTrim = { stickerEditorMode = StickerEditorMode.TRIM },
                            onCancel = { isEditingSticker = false }
                        )
                    }
                    null -> {}
                }
            }
        }

        if (showMediaTypeDialog) {
            AlertDialog(
                onDismissRequest = { showMediaTypeDialog = false },
                title = { Text("Choose Sticker Type") },
                text = { Text("Select media type for your new WhatsApp sticker:") },
                confirmButton = {
                    Button(onClick = {
                        showMediaTypeDialog = false
                        stickerEditorMode = StickerEditorMode.IMAGE
                        isEditingSticker = true
                    }) {
                        Text("Static Image Sticker")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showMediaTypeDialog = false
                        stickerEditorMode = StickerEditorMode.TRIM
                        isEditingSticker = true
                    }) {
                        Text("Animated / Video Sticker")
                    }
                }
            )
        }

        if (showCreatePackDialog) {
            CreatePackDialog(
                onDismiss = { showCreatePackDialog = false },
                onCreate = { name, author ->
                    val id = UUID.randomUUID().toString()
                    val trayFile = File(repository.getFontsDir(), "${id}_tray.webp").absolutePath
                    val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.BLUE)
                    StickerTextRenderer.saveBitmapToWebp(bmp, trayFile)

                    val newPack = StickerPack(
                        identifier = id,
                        name = name,
                        publisher = author,
                        trayImageFile = trayFile
                    )
                    repository.addStickerPack(newPack)
                    showCreatePackDialog = false
                    refresh()
                }
            )
        }

        if (showAddFontDialog) {
            AddFontDialog(
                repository = repository,
                onDismiss = { showAddFontDialog = false }
            )
        }
    }
}

@Composable
fun HomeScreen(
    packs: List<StickerPack>,
    onPackClick: (StickerPack) -> Unit,
    onCreatePackClick: () -> Unit
) {
    if (packs.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("No Sticker Packs yet!", fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onCreatePackClick) {
                    Text("Create Your First Pack")
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(packs) { pack ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onPackClick(pack) },
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pack.name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("Author: ${pack.publisher}", fontSize = 14.sp, color = MaterialTheme.colorScheme.secondary)
                            Text("${pack.stickers.size} stickers", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "View Pack")
                    }
                }
            }
        }
    }
}

@Composable
fun PackDetailScreen(
    pack: StickerPack,
    onBack: () -> Unit,
    onAddSticker: () -> Unit,
    onDeleteSticker: (String) -> Unit,
    onExportToWhatsApp: (android.content.Context) -> Unit
) {
    val context = LocalContext.current
    var viewingSticker by remember { mutableStateOf<StickerItem?>(null) }
    var stickerToDelete by remember { mutableStateOf<String?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(pack.name, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("By ${pack.publisher}", fontSize = 14.sp)
            }
            Button(onClick = { onExportToWhatsApp(context) }) {
                Text("Export to WA")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (pack.stickers.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No stickers in this pack yet. Tap + to add!", color = Color.Gray)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(pack.stickers) { sticker ->
                    Card(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clickable { viewingSticker = sticker },
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            val bitmap = BitmapFactory.decodeFile(sticker.filePath)
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = "Sticker",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            IconButton(
                                onClick = { stickerToDelete = sticker.id },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(32.dp)
                                    .background(Color.Black.copy(alpha = 0.4f), shape = MaterialTheme.shapes.small)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (viewingSticker != null) {
        val sticker = viewingSticker!!
        AlertDialog(
            onDismissRequest = { viewingSticker = null },
            title = { Text("Sticker Detail") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val bitmap = BitmapFactory.decodeFile(sticker.filePath)
                    if (bitmap != null) {
                        Box(
                            modifier = Modifier
                                .size(200.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .background(Color.DarkGray)
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Enlarged Sticker",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    Text("Pack: ${pack.name}", fontWeight = FontWeight.Bold)
                    Text("Emojis: ${sticker.emojis.joinToString(" ")}")
                }
            },
            confirmButton = {
                Button(onClick = { viewingSticker = null }) {
                    Text("Close")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    stickerToDelete = sticker.id
                    viewingSticker = null
                }) {
                    Text("Delete Sticker", color = Color.Red)
                }
            }
        )
    }

    if (stickerToDelete != null) {
        AlertDialog(
            onDismissRequest = { stickerToDelete = null },
            title = { Text("Confirm Deletion") },
            text = { Text("Are you sure you want to delete this sticker from the pack?") },
            confirmButton = {
                Button(
                    onClick = {
                        stickerToDelete?.let { onDeleteSticker(it) }
                        stickerToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { stickerToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    repository: StickerRepository,
    pack: StickerPack,
    onSaveSticker: (StickerItem) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var selectedImagePath by remember { mutableStateOf<Uri?>(null) }
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var imageOffsetX by remember { mutableFloatStateOf(0f) }
    var imageOffsetY by remember { mutableFloatStateOf(0f) }
    var imageScale by remember { mutableFloatStateOf(1f) }
    var isCroppedToSquare by remember { mutableStateOf(true) }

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
                baseBitmap = BitmapFactory.decodeStream(inputStream)
                inputStream?.close()
                imageOffsetX = 0f
                imageOffsetY = 0f
                imageScale = 1f
            } catch (e: Exception) {
                e.printStackTrace()
                baseBitmap = null
            }
        }
    }

    fun buildFinalBitmap(): Bitmap? {
        val bmp = baseBitmap ?: return null
        val targetSize = 512
        val outputBmp = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(outputBmp)
        canvas.drawColor(android.graphics.Color.TRANSPARENT)

        val matrix = android.graphics.Matrix()
        if (isCroppedToSquare) {
            val minDim = minOf(bmp.width, bmp.height).toFloat()
            val scaleFactor = targetSize / minDim * imageScale
            matrix.postScale(scaleFactor, scaleFactor)
            val dx = (targetSize - bmp.width * scaleFactor) / 2f + imageOffsetX
            val dy = (targetSize - bmp.height * scaleFactor) / 2f + imageOffsetY
            matrix.postTranslate(dx, dy)
        } else {
            val scaleX = targetSize.toFloat() / bmp.width
            val scaleY = targetSize.toFloat() / bmp.height
            matrix.postScale(scaleX * imageScale, scaleY * imageScale)
            matrix.postTranslate(imageOffsetX, imageOffsetY)
        }

        val paint = android.graphics.Paint().apply { isAntiAlias = true; isFilterBitmap = true }
        canvas.drawBitmap(bmp, matrix, paint)

        var finalBmp = outputBmp
        for (layer in textLayers) {
            val config = TextConfig(
                text = layer.text,
                textColor = layer.color,
                textSize = layer.size * layer.scale,
                x = layer.x,
                y = layer.y
            )
            finalBmp = StickerTextRenderer.renderTextOnBitmap(finalBmp, config)
        }
        return finalBmp
    }

    var isSnappedX by remember { mutableStateOf(false) }
    var isSnappedY by remember { mutableStateOf(false) }
    var snapPullX by remember { mutableFloatStateOf(0f) }
    var snapPullY by remember { mutableFloatStateOf(0f) }

    val enterThresholdPx = 12f
    val escapeThresholdPx = 26f
    val canvasCenterX = 256f
    val canvasCenterY = 256f

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit Sticker", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            val finalBmp = buildFinalBitmap()
                            if (finalBmp != null && selectedImagePath != null) {
                                try {
                                    val stickerId = UUID.randomUUID().toString()
                                    val outPath = File(context.filesDir, "${stickerId}.webp").absolutePath
                                    StickerTextRenderer.saveBitmapToWebp(finalBmp, outPath)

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
                        .background(Color.Black)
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
                                    if (baseBitmap != null) {
                                        imageOffsetX += pan.x
                                        imageOffsetY += pan.y
                                        imageScale = (imageScale * zoom).coerceIn(0.5f, 3f)

                                        val imgCenterX = baseBitmap!!.width / 2f
                                        val imgCenterY = baseBitmap!!.height / 2f
                                        if (abs(imageOffsetX) <= 15f) imageOffsetX = 0f
                                        if (abs(imageOffsetY) <= 15f) imageOffsetY = 0f
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (baseBitmap != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RectangleShape)
                        ) {
                            Image(
                                bitmap = baseBitmap!!.asImageBitmap(),
                                contentDescription = "Base Image",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = imageScale,
                                        scaleY = imageScale,
                                        translationX = imageOffsetX,
                                        translationY = imageOffsetY
                                    ),
                                contentScale = if (isCroppedToSquare) ContentScale.Crop else ContentScale.Fit
                            )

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
                                        color = Color(0xFFFFB300),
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
                    } else {
                        Text("Select an image to begin", color = Color.LightGray)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { launcher.launch("image/*") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = "Gallery", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ganti Gambar")
                    }
                    Button(
                        onClick = {
                            currentEditText = "Sticker Me"
                            showAddTextDialog = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Text", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Teks")
                    }
                    OutlinedButton(
                        onClick = { isCroppedToSquare = !isCroppedToSquare },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Crop, contentDescription = "Crop", modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isCroppedToSquare) "Fit" else "1:1")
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
                                        Icon(Icons.Default.Close, contentDescription = "Delete", tint = Color.Red)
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
                        Icon(Icons.Default.Delete, contentDescription = "Trash", tint = MaterialTheme.colorScheme.onErrorContainer)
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
                            initialX = 120f,
                            initialY = 150f + (textLayers.size * 60f)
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
            text = { Text("Apakah kamu yakin ingin menghapus teks ini dari stiker?") },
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



@Composable
fun CreatePackDialog(onDismiss: () -> Unit, onCreate: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Sticker Pack") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Pack Name") })
                OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text("Author Name") })
            }
        },
        confirmButton = {
            Button(onClick = { if (name.isNotBlank()) onCreate(name, author.ifBlank { "Sticker Me User" }) }) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun AddFontDialog(repository: StickerRepository, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var fonts by remember { mutableStateOf(repository.getCustomFonts()) }

    val fontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                val inputStream = context.contentResolver.openInputStream(it)
                val targetFile = File(repository.getFontsDir(), "custom_${System.currentTimeMillis()}.ttf")
                inputStream?.use { input ->
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                fonts = repository.getCustomFonts()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom Fonts Manager") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { fontLauncher.launch("*/*") }) {
                    Text("Import Font File (.ttf / .otf)")
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Installed Fonts:", fontWeight = FontWeight.Bold)
                if (fonts.isEmpty()) {
                    Text("No custom fonts imported.")
                } else {
                    fonts.forEach { font ->
                        Text("• ${font.name}", fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

fun exportToWhatsApp(context: android.content.Context, pack: StickerPack) {
    try {
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", pack.identifier)
            putExtra("sticker_pack_authority", "com.example.stickerme.stickercontentprovider")
            putExtra("sticker_pack_name", pack.name)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        e.printStackTrace()
        android.widget.Toast.makeText(context, "WhatsApp is not installed or export failed", android.widget.Toast.LENGTH_LONG).show()
    }
}
