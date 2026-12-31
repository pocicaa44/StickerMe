package com.example.stickerme.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.native.NativeCropRect
import com.example.stickerme.native.StickerCoreBridge
import com.example.stickerme.ui.editor.shared.NormalizedCropRect
import com.example.stickerme.ui.editor.shared.SharedCropViewport
import com.example.stickerme.ui.editor.shared.applyExifOrientation
import com.example.stickerme.ui.editor.shared.readExifOrientation
import com.example.stickerme.ui.editor.shared.rememberCropViewportState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

private const val TAG = "ImageEditorScreen"
private const val MAX_PREVIEW_DIMENSION_PX = 2048
private const val STICKER_OUTPUT_SIZE_PX = 512
private const val STATIC_STICKER_MAX_BYTES = 100 * 1024
private const val TRAY_ICON_MAX_BYTES = 50 * 1024
private const val DEFAULT_EMOJI = "🙂"
private const val DEFAULT_NEW_TEXT = "Teks"
private val SUPPORTED_FONT_EXTENSIONS = setOf("ttf", "otf")

private val CURATED_EMOJIS = listOf(
    "🙂", "😀", "😂", "🤣", "😍", "🥰", "😎", "🤩",
    "😭", "😡", "😱", "🤔", "😅", "😇", "🙄", "🥳",
    "😴", "🤯", "👍", "👎", "🙏", "👏", "🤝", "💪",
    "🔥", "❤️", "💔", "✨", "🎉", "💯", "⭐", "🐱"
)

private data class EditorError(
    val title: String,
    val message: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(
    imageUri: Uri,
    packId: String,
    repository: StickerRepository,
    onSaved: (StickerPack) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Preview bitmap state (loaded & EXIF-corrected on Dispatchers.IO).
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoadingImage by remember { mutableStateOf(true) }
    var imageLoadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    // Shared 1:1 uncropped viewport state.
    val cropViewportState = rememberCropViewportState(
        mediaWidth = previewBitmap?.width ?: 0,
        mediaHeight = previewBitmap?.height ?: 0
    )

    // Interactive text layers & selection state.
    val textLayers = remember { mutableStateListOf<TextLayerState>() }
    var activeLayerId by remember { mutableStateOf<String?>(null) }
    var isDraggingText by remember { mutableStateOf(false) }

    // Emoji metadata state (1..3 valid emojis for WhatsApp).
    val selectedEmojis = remember { mutableStateListOf(DEFAULT_EMOJI) }
    var showEmojiDialog by remember { mutableStateOf(false) }

    // Imported custom fonts.
    var availableFonts by remember { mutableStateOf<List<File>>(emptyList()) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Save & dialog state.
    var isSaving by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<EditorError?>(null) }

    val latestPreviewBitmap by rememberUpdatedState(previewBitmap)
    val activeLayer = textLayers.firstOrNull { it.id == activeLayerId }

    val hasCropEdits = cropViewportState.userScale > 1.001f ||
        abs(cropViewportState.panX) > 1f ||
        abs(cropViewportState.panY) > 1f
    val hasEmojiEdits = selectedEmojis.size != 1 || selectedEmojis.firstOrNull() != DEFAULT_EMOJI
    val hasUnsavedEdits = hasCropEdits || textLayers.isNotEmpty() || hasEmojiEdits

    val requestExit: () -> Unit = {
        when {
            isSaving -> Unit
            hasUnsavedEdits -> showDiscardDialog = true
            else -> onCancel()
        }
    }

    // Safely recycle the preview bitmap when leaving composition.
    DisposableEffect(Unit) {
        onDispose {
            latestPreviewBitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    // Load available custom fonts off the main thread.
    LaunchedEffect(Unit) {
        val loadedFonts = withContext(Dispatchers.IO) {
            runCatching { repository.getCustomFonts() }
                .onFailure { Log.e(TAG, "Failed to list custom fonts: ${it.message}", it) }
                .getOrDefault(emptyList())
        }
        availableFonts = loadedFonts
    }

    // Decode downsampled EXIF-corrected preview bitmap on Dispatchers.IO.
    LaunchedEffect(imageUri, reloadKey) {
        val previous = previewBitmap
        previewBitmap = null
        isLoadingImage = true
        imageLoadError = null
        cropViewportState.reset()

        val loadResult = withContext(Dispatchers.IO) {
            decodePreviewBitmap(appContext, imageUri, MAX_PREVIEW_DIMENSION_PX)
        }
        if (!isActive) {
            loadResult.getOrNull()?.takeUnless { it.isRecycled }?.recycle()
            if (previous != null && !previous.isRecycled) {
                previous.recycle()
            }
            return@LaunchedEffect
        }

        loadResult
            .onSuccess { decoded ->
                previewBitmap = decoded
                cropViewportState.setMediaSize(decoded.width, decoded.height)
                isLoadingImage = false
                if (previous != null && previous !== decoded && !previous.isRecycled) {
                    previous.recycle()
                }
            }
            .onFailure { err ->
                if (err is CancellationException) throw err
                if (previous != null && !previous.isRecycled) {
                    previous.recycle()
                }
                Log.e(TAG, "Failed to load preview bitmap for $imageUri: ${err.message}", err)
                imageLoadError = err.message ?: "Gagal memuat gambar dari perangkat."
                isLoadingImage = false
            }
    }

    // Custom font (.ttf / .otf) importer.
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fontUri: Uri? ->
        if (fontUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val importResult = withContext(Dispatchers.IO) {
                importCustomFont(appContext, repository, fontUri)
            }
            importResult
                .onSuccess { savedFile ->
                    StickerTextRenderer.sharedTypefaceCache.invalidate(savedFile.absolutePath)
                    availableFonts = withContext(Dispatchers.IO) { repository.getCustomFonts() }
                    activeLayer?.fontPath = savedFile.absolutePath
                    snackbarHostState.showSnackbar(
                        message = "Font '${savedFile.name}' berhasil diimpor.",
                        duration = SnackbarDuration.Short
                    )
                }
                .onFailure { err ->
                    Log.e(TAG, "Font import failed: ${err.message}", err)
                    editorError = EditorError(
                        title = "Gagal Mengimpor Font",
                        message = err.message ?: "File font tidak dapat dibaca atau rusak."
                    )
                }
        }
    }

    val launchFontPicker: () -> Unit = {
        showOverflowMenu = false
        try {
            fontPickerLauncher.launch(
                arrayOf(
                    "font/ttf",
                    "font/otf",
                    "application/x-font-ttf",
                    "application/x-font-otf",
                    "application/octet-stream",
                    "*/*"
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open font picker: ${e.message}", e)
            editorError = EditorError(
                title = "Pemilih File Tidak Tersedia",
                message = e.message ?: "Tidak dapat membuka pemilih file font."
            )
        }
    }

    val deleteLayerWithUndo: (TextLayerState) -> Unit = { layer ->
        val removeIndex = textLayers.indexOfFirst { it.id == layer.id }
        if (removeIndex >= 0) {
            val snapshot = layer.copyState(newId = layer.id)
            textLayers.removeAt(removeIndex)
            if (activeLayerId == layer.id) {
                activeLayerId = null
            }
            isDraggingText = false
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val action = snackbarHostState.showSnackbar(
                    message = "Layer teks dihapus",
                    actionLabel = "Batal",
                    duration = SnackbarDuration.Short
                )
                if (action == SnackbarResult.ActionPerformed && textLayers.none { it.id == snapshot.id }) {
                    val insertAt = removeIndex.coerceIn(0, textLayers.size)
                    textLayers.add(insertAt, snapshot)
                    activeLayerId = snapshot.id
                }
            }
        }
    }

    val triggerSave: () -> Unit = {
        val bmp = previewBitmap
        if (!isSaving && !isLoadingImage && bmp != null && !bmp.isRecycled && cropViewportState.boxSizePx > 0f) {
            isSaving = true
            activeLayerId = null
            showOverflowMenu = false

            val normalizedCrop = cropViewportState.computeNormalizedCropRect()
            val layersSnapshot = textLayers
                .filter { it.text.isNotBlank() }
                .map { it.copyState(newId = it.id) }
            val emojisSnapshot = selectedEmojis.toList()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(StickerRepository.MAX_EMOJIS_PER_STICKER)
                .ifEmpty { listOf(DEFAULT_EMOJI) }

            scope.launch {
                val saveResult = withContext(Dispatchers.IO) {
                    executeSavePipeline(
                        appContext = appContext,
                        repository = repository,
                        packId = packId,
                        imageUri = imageUri,
                        normalizedCrop = normalizedCrop,
                        layersSnapshot = layersSnapshot,
                        emojisSnapshot = emojisSnapshot
                    )
                }
                isSaving = false
                saveResult
                    .onSuccess { updatedPack ->
                        onSaved(updatedPack)
                    }
                    .onFailure { err ->
                        Log.e(TAG, "Save pipeline failed: ${err.message}", err)
                        editorError = EditorError(
                            title = "Gagal Menyimpan Stiker",
                            message = err.message ?: "Terjadi kesalahan saat memproses stiker gambar."
                        )
                    }
            }
        }
    }

    // Strict back-navigation priority stack.
    BackHandler(enabled = true) {
        when {
            isSaving -> Unit
            editorError != null -> editorError = null
            showEmojiDialog -> showEmojiDialog = false
            showDiscardDialog -> showDiscardDialog = false
            showOverflowMenu -> showOverflowMenu = false
            activeLayerId != null -> activeLayerId = null
            else -> requestExit()
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Image Sticker",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = requestExit, enabled = !isSaving) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup editor"
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            enabled = !isSaving
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Menu lainnya"
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import Font (.ttf/.otf)") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.FontDownload, contentDescription = null)
                                },
                                onClick = launchFontPicker
                            )
                            DropdownMenuItem(
                                text = { Text("Reset Crop") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.CropFree, contentDescription = null)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    cropViewportState.reset()
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Button(
                        onClick = triggerSave,
                        enabled = !isSaving &&
                            !isLoadingImage &&
                            previewBitmap != null &&
                            imageLoadError == null &&
                            cropViewportState.boxSizePx > 0f,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving...")
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.Black)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Full-viewport uncropped canvas region.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBitmap
                    when {
                        isLoadingImage -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = "Memuat gambar...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }

                        imageLoadError != null -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BrokenImage,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(40.dp)
                                    )
                                    Text(
                                        text = "Gagal Membuka Gambar",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = imageLoadError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = onCancel) {
                                            Text("Tutup")
                                        }
                                        Button(onClick = { reloadKey += 1 }) {
                                            Text("Coba Lagi")
                                        }
                                    }
                                }
                            }
                        }

                        bmp != null && !bmp.isRecycled -> {
                            val previewImageBitmap = remember(bmp) { bmp.asImageBitmap() }
                            SharedCropViewport(
                                viewportState = cropViewportState,
                                modifier = Modifier.fillMaxSize(),
                                layers = textLayers,
                                selectedLayerId = activeLayerId,
                                onSelectLayer = { id ->
                                    if (!isSaving) activeLayerId = id
                                },
                                onDeleteLayer = deleteLayerWithUndo,
                                onDraggingTextChanged = { dragging -> isDraggingText = dragging },
                                deleteZoneBottomPadding = 24.dp
                            ) { mediaModifier ->
                                Image(
                                    bitmap = previewImageBitmap,
                                    contentDescription = "Preview gambar stiker",
                                    modifier = mediaModifier,
                                    // mediaModifier is already sized to exact aspect-ratio displayedW x displayedH.
                                    contentScale = ContentScale.FillBounds
                                )
                            }
                        }
                    }
                }

                // Compact bottom contextual action bar (zero wasted black space).
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 3.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (textLayers.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                textLayers.forEach { layer ->
                                    val label = layer.text
                                        .replace('\n', ' ')
                                        .trim()
                                        .take(12)
                                        .ifEmpty { "Teks" }
                                    FilterChip(
                                        selected = activeLayerId == layer.id,
                                        onClick = {
                                            activeLayerId = if (activeLayerId == layer.id) null else layer.id
                                        },
                                        enabled = !isSaving,
                                        label = {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.TextFields,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val newLayer = TextLayerState(
                                        text = DEFAULT_NEW_TEXT,
                                        x = 0.5f,
                                        y = 0.5f,
                                        scale = 1.0f,
                                        fontWeight = CustomFontWeight.Bold,
                                        fillColor = Color.White,
                                        outlineColor = Color.Black,
                                        strokeWidth512 = 6f,
                                        letterSpacingEm = 0f,
                                        shadowEnabled = false
                                    )
                                    textLayers.add(newLayer)
                                    activeLayerId = newLayer.id
                                },
                                enabled = !isSaving && !isLoadingImage && previewBitmap != null,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Teks", fontWeight = FontWeight.SemiBold)
                            }

                            AssistChip(
                                onClick = { showEmojiDialog = true },
                                enabled = !isSaving,
                                label = {
                                    Text(
                                        text = selectedEmojis.joinToString(" "),
                                        fontSize = 18.sp
                                    )
                                },
                                trailingIcon = {
                                    Text(
                                        text = "${selectedEmojis.size}/${StickerRepository.MAX_EMOJIS_PER_STICKER}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            )

                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Real-time text customization sheet (auto-hides while dragging text so Drag to delete is unobstructed).
            TextCustomizationPanel(
                visible = activeLayer != null && !isSaving,
                textLayer = activeLayer,
                onDeleteLayer = deleteLayerWithUndo,
                onDismiss = { activeLayerId = null },
                isDraggingText = isDraggingText,
                availableFonts = availableFonts,
                onImportFontClick = launchFontPicker,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
            )

            // Non-blocking scrim while saving so controls stay locked.
            AnimatedVisibility(
                visible = isSaving,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 8.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = "Memproses stiker WebP...",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEmojiDialog) {
        EmojiPickerDialog(
            selectedEmojis = selectedEmojis.toList(),
            onToggleEmoji = { emoji ->
                if (emoji in selectedEmojis) {
                    if (selectedEmojis.size > 1) {
                        selectedEmojis.remove(emoji)
                    }
                } else if (selectedEmojis.size < StickerRepository.MAX_EMOJIS_PER_STICKER) {
                    selectedEmojis.add(emoji)
                }
            },
            onDismiss = { showEmojiDialog = false }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Buang perubahan?") },
            text = { Text("Crop, teks, atau emoji yang belum disimpan akan hilang jika kamu keluar sekarang.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onCancel()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Buang")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Lanjut Edit")
                }
            }
        )
    }

    editorError?.let { err ->
        AlertDialog(
            onDismissRequest = { editorError = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(err.title) },
            text = { Text(err.message) },
            confirmButton = {
                Button(onClick = { editorError = null }) {
                    Text("Mengerti")
                }
            }
        )
    }
}

@Composable
private fun EmojiPickerDialog(
    selectedEmojis: List<String>,
    onToggleEmoji: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Emoji Stiker") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pilih 1–${StickerRepository.MAX_EMOJIS_PER_STICKER} emoji untuk WhatsApp (${selectedEmojis.joinToString(" ")})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(CURATED_EMOJIS, key = { it }, contentType = { "emoji_cell" }) { emoji ->
                        val isSelected = emoji in selectedEmojis
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onToggleEmoji(emoji) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
                if (selectedEmojis.size >= StickerRepository.MAX_EMOJIS_PER_STICKER) {
                    Text(
                        text = "Maksimal ${StickerRepository.MAX_EMOJIS_PER_STICKER} emoji terpilih. Ketuk emoji aktif untuk mengganti.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Selesai")
            }
        }
    )
}

/**
 * Decodes [uri] with safe power-of-two `inSampleSize` so max dimension stays <= [maxDimensionPx],
 * then applies exact EXIF orientation correction. Never leaks intermediate bitmaps.
 */
private fun decodePreviewBitmap(
    context: Context,
    uri: Uri,
    maxDimensionPx: Int
): Result<Bitmap> {
    return try {
        val orientation = readExifOrientation(context, uri)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val openedBounds = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
            true
        } ?: false
        if (!openedBounds) {
            return Result.failure(IllegalStateException("Tidak dapat membuka aliran data gambar."))
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            return Result.failure(IllegalArgumentException("Format gambar tidak valid atau file rusak."))
        }

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDimensionPx ||
            boundsOpts.outHeight / sampleSize > maxDimensionPx
        ) {
            sampleSize *= 2
        }

        var decoded: Bitmap? = null
        var attempt = 0
        while (decoded == null && attempt < 3) {
            try {
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
                if (decoded == null) {
                    return Result.failure(IllegalStateException("Decoder gagal membaca piksel gambar."))
                }
            } catch (oom: OutOfMemoryError) {
                Log.w(TAG, "OOM decoding preview with inSampleSize=$sampleSize; retrying larger sample.", oom)
                sampleSize *= 2
                attempt += 1
            }
        }

        val rawBitmap = decoded
            ?: return Result.failure(IllegalStateException("Memori tidak cukup untuk memuat preview gambar."))

        val oriented = applyExifOrientation(rawBitmap, orientation)
        if (oriented !== rawBitmap && !rawBitmap.isRecycled) {
            rawBitmap.recycle()
        }
        Result.success(oriented)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        Result.failure(SecurityException("Izin akses gambar ditolak: ${e.message}", e))
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * Copies [fontUri] into `files/custom_fonts/` via [StickerRepository.saveImportedFont],
 * preserving `.ttf`/`.otf` extension and verifying the font loads with [Typeface.createFromFile].
 */
private fun importCustomFont(
    context: Context,
    repository: StickerRepository,
    fontUri: Uri
): Result<File> {
    val displayName = resolveDocumentDisplayName(context, fontUri)
        ?: return Result.failure(IllegalArgumentException("Tidak dapat menentukan nama file font."))
    val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    if (ext !in SUPPORTED_FONT_EXTENSIONS) {
        return Result.failure(
            IllegalArgumentException("File '$displayName' bukan font .ttf atau .otf.")
        )
    }

    val saveResult = context.contentResolver.openInputStream(fontUri)?.use { stream ->
        repository.saveImportedFont(displayName, stream)
    } ?: return Result.failure(IllegalStateException("Tidak dapat membuka file font '$displayName'."))

    val savedFile = saveResult.getOrElse { return Result.failure(it) }
    return try {
        Typeface.createFromFile(savedFile)
        Result.success(savedFile)
    } catch (e: RuntimeException) {
        savedFile.delete()
        Log.e(TAG, "Imported font failed Typeface verification: ${savedFile.absolutePath}", e)
        Result.failure(IllegalArgumentException("File font '$displayName' rusak atau tidak didukung Android."))
    }
}

private fun resolveDocumentDisplayName(context: Context, uri: Uri): String? {
    try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)?.trim()
                    if (!name.isNullOrEmpty()) return name
                }
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Failed querying DISPLAY_NAME for $uri: ${e.message}")
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Full deferred WYSIWYG save pipeline executed strictly on `Dispatchers.IO`:
 * 1. Copy original [imageUri] stream to a temp file in `cacheDir` (full resolution for Rust).
 * 2. Render text layers (if any) to a transparent 512x512 PNG via [StickerTextRenderer.renderLayersOverlayPng].
 * 3. Process crop + Lanczos3 512x512 + alpha composite + lossy WebP (<100KB) + atomic write + verify via [StickerCoreBridge].
 * 4. Generate pack tray icon (96x96 WebP <50KB) when missing or pointing outside pack dir.
 * 5. Atomically persist via [StickerRepository.addStickerToPack].
 * 6. Clean up temp files in `finally`; remove newly created output files on failure.
 */
private fun executeSavePipeline(
    appContext: Context,
    repository: StickerRepository,
    packId: String,
    imageUri: Uri,
    normalizedCrop: NormalizedCropRect,
    layersSnapshot: List<TextLayerState>,
    emojisSnapshot: List<String>
): Result<StickerPack> {
    if (!normalizedCrop.left.isFinite() ||
        !normalizedCrop.top.isFinite() ||
        !normalizedCrop.right.isFinite() ||
        !normalizedCrop.bottom.isFinite() ||
        normalizedCrop.right <= normalizedCrop.left ||
        normalizedCrop.bottom <= normalizedCrop.top
    ) {
        return Result.failure(IllegalArgumentException("Area crop tidak valid. Coba sesuaikan ulang gambar."))
    }

    val pack = repository.getPackById(packId)
        ?: return Result.failure(NoSuchElementException("Pack stiker '$packId' tidak ditemukan."))
    if (pack.stickers.size >= StickerRepository.MAX_STICKERS_PER_PACK) {
        return Result.failure(
            IllegalStateException("Pack sudah penuh (maksimal ${StickerRepository.MAX_STICKERS_PER_PACK} stiker).")
        )
    }

    val stickerId = UUID.randomUUID().toString()
    val tmpDir = File(appContext.cacheDir, "image_editor_tmp").apply { mkdirs() }
    val srcTmpFile = File(tmpDir, "src_${stickerId}.bin")
    val overlayTmpFile = File(tmpDir, "overlay_${stickerId}.png")

    var createdStickerFile: File? = null
    var createdTrayFile: File? = null

    return try {
        // 1. Copy full-resolution input stream safely into cacheDir.
        val copiedOk = appContext.contentResolver.openInputStream(imageUri)?.use { input ->
            FileOutputStream(srcTmpFile).use { output ->
                input.copyTo(output)
                output.flush()
            }
            true
        } ?: false
        if (!copiedOk || !srcTmpFile.exists() || srcTmpFile.length() <= 0L) {
            return Result.failure(IllegalStateException("Gagal menyalin file gambar sumber ke cache sementara."))
        }

        // 2. Render transparent 512x512 text overlay PNG if there are non-blank text layers.
        val overlayPngPath: String? = if (layersSnapshot.isNotEmpty()) {
            val renderResult = StickerTextRenderer.renderLayersOverlayPng(
                context = appContext,
                layers = layersSnapshot,
                size = STICKER_OUTPUT_SIZE_PX,
                outPngPath = overlayTmpFile.absolutePath
            )
            renderResult.getOrElse { err ->
                return Result.failure(
                    IllegalStateException("Gagal merender overlay teks: ${err.message}", err)
                )
            }.absolutePath
        } else {
            null
        }

        // 3. Allocate final pack-scoped sticker path and delegate crop/resize/composite/encode to Rust core.
        val outStickerFile = repository.allocateStickerFile(packId, stickerId)
        createdStickerFile = outStickerFile
        val nativeCrop = NativeCropRect(
            left = normalizedCrop.left,
            top = normalizedCrop.top,
            right = normalizedCrop.right,
            bottom = normalizedCrop.bottom
        )

        val stickerResult = StickerCoreBridge.processStaticSticker(
            inputPath = srcTmpFile.absolutePath,
            outputPath = outStickerFile.absolutePath,
            crop = nativeCrop,
            overlayPngPath = overlayPngPath,
            maxBytes = STATIC_STICKER_MAX_BYTES
        )
        if (!stickerResult.ok || stickerResult.data == null) {
            val code = stickerResult.errorCode?.name ?: "UNKNOWN"
            val msg = stickerResult.errorMessage ?: "Rust native core gagal memproses gambar."
            Log.e(TAG, "processStaticSticker failed [$code]: $msg")
            deleteQuietly(outStickerFile)
            createdStickerFile = null
            return Result.failure(IllegalStateException("Proses stiker gagal [$code]: $msg"))
        }

        // 4. Generate pack tray icon (96x96 WebP < 50KB) if missing or still referencing a legacy path.
        val packDirCanonical = runCatching { repository.getPackDir(packId).canonicalPath }.getOrNull()
        val existingTrayFile = pack.trayImageFile.takeIf { it.isNotBlank() }?.let { File(it) }
        val trayInsidePackDir = existingTrayFile != null &&
            existingTrayFile.isFile &&
            existingTrayFile.length() > 0L &&
            packDirCanonical != null &&
            runCatching { existingTrayFile.canonicalPath.startsWith(packDirCanonical + File.separator) }
                .getOrDefault(false)

        val trayPathForRepo: String? = if (!trayInsidePackDir) {
            val trayOutPath = repository.getTrayFilePath(packId, "webp")
            val trayFile = File(trayOutPath)
            val trayResult = StickerCoreBridge.processTrayIcon(
                inputPath = outStickerFile.absolutePath,
                outputPath = trayOutPath,
                crop = null,
                maxBytes = TRAY_ICON_MAX_BYTES
            )
            if (!trayResult.ok || trayResult.data == null) {
                val code = trayResult.errorCode?.name ?: "UNKNOWN"
                val msg = trayResult.errorMessage ?: "Gagal membuat ikon tray 96x96."
                Log.e(TAG, "processTrayIcon failed [$code]: $msg")
                deleteQuietly(trayFile)
                deleteQuietly(outStickerFile)
                createdStickerFile = null
                return Result.failure(IllegalStateException("Pembuatan ikon tray gagal [$code]: $msg"))
            }
            createdTrayFile = trayFile
            trayOutPath
        } else {
            null
        }

        // 5. Commit sticker & optional tray atomically against latest persisted pack state.
        val stickerItem = StickerItem(
            id = stickerId,
            filePath = outStickerFile.absolutePath,
            emojis = emojisSnapshot,
            isAnimated = false,
            audioPath = null,
            audioDurationMs = 0L,
            hasAudio = false
        )
        val repoResult = repository.addStickerToPack(
            packId = packId,
            item = stickerItem,
            trayImagePath = trayPathForRepo
        )
        if (repoResult.isFailure) {
            val err = repoResult.exceptionOrNull()
                ?: IllegalStateException("Gagal menyimpan metadata stiker.")
            Log.e(TAG, "addStickerToPack failed: ${err.message}", err)
            deleteQuietly(outStickerFile)
            createdTrayFile?.let { deleteQuietly(it) }
            return Result.failure(err)
        }

        createdStickerFile = null
        createdTrayFile = null
        repoResult
    } catch (e: CancellationException) {
        createdStickerFile?.let { deleteQuietly(it) }
        createdTrayFile?.let { deleteQuietly(it) }
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Unexpected error during image sticker save: ${e.message}", e)
        createdStickerFile?.let { deleteQuietly(it) }
        createdTrayFile?.let { deleteQuietly(it) }
        Result.failure(e)
    } finally {
        deleteQuietly(srcTmpFile)
        deleteQuietly(overlayTmpFile)
    }
}

private fun deleteQuietly(file: File) {
    try {
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete file: ${file.absolutePath}")
        }
    } catch (e: Exception) {
        Log.w(TAG, "Error deleting file ${file.absolutePath}: ${e.message}")
    }
}
