package com.example.stickerme.ui.editor

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.stickerme.R
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.engine.StickerAudioPlayer
import com.example.stickerme.engine.StickerAudioProcessor
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.native.NativeCropRect
import com.example.stickerme.native.StickerCoreBridge
import com.example.stickerme.ui.editor.shared.AudioClipState
import com.example.stickerme.ui.editor.shared.AudioTrimmerBar
import com.example.stickerme.ui.editor.shared.AudioTrimmerLabels
import com.example.stickerme.ui.editor.shared.EditorToolId
import com.example.stickerme.ui.editor.shared.EditorToolItem
import com.example.stickerme.ui.editor.shared.EditorToolsDock
import com.example.stickerme.ui.editor.shared.NormalizedCropRect
import com.example.stickerme.ui.editor.shared.SharedCropViewport
import com.example.stickerme.ui.editor.shared.applyExifOrientation
import com.example.stickerme.ui.editor.shared.readExifOrientation
import com.example.stickerme.ui.editor.shared.rememberCropViewportState
import com.example.stickerme.utils.DurationValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min

private const val TAG = "ImageEditorScreen"
private const val MAX_PREVIEW_DIMENSION_PX = 2048
private const val STICKER_OUTPUT_SIZE_PX = 512
private const val STATIC_STICKER_MAX_BYTES = 100 * 1024
private const val TRAY_ICON_MAX_BYTES = 50 * 1024
private const val AUDIO_WINDOW_DURATION_MS = 30_000L
private const val AUDIO_LONG_THRESHOLD_MS = 60_000L
private const val AUDIO_WAVEFORM_BUCKETS = 48
private const val AUDIO_WINDOW_DEBOUNCE_MS = 120L
private const val AUDIO_PLAYHEAD_POLL_MS = 33L
private const val DEFAULT_EMOJI = "🙂"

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
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val audioPlayer = remember(appContext) { StickerAudioPlayer(appContext) }

    val defaultNewText = stringResource(R.string.tool_text)
    val defaultSavingMessage = stringResource(R.string.editor_saving_image)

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

    // Modular bottom dock active tool.
    var activeTool by remember { mutableStateOf<EditorToolId?>(EditorToolId.TEXT) }

    // Interactive text layers & selection state.
    val textLayers = remember { mutableStateListOf<TextLayerState>() }
    var activeLayerId by remember { mutableStateOf<String?>(null) }
    var isDraggingText by remember { mutableStateOf(false) }

    // Optional custom audio clip (up to 30m source, trimmed to 0.5s..10s sidecar .m4a).
    var audioClip by remember { mutableStateOf<AudioClipState?>(null) }
    var audioWindowStartMs by remember { mutableLongStateOf(0L) }
    var isAudioPlaying by remember { mutableStateOf(false) }
    var audioPlayheadMs by remember { mutableLongStateOf(0L) }
    var isInspectingAudio by remember { mutableStateOf(false) }
    var audioPickGeneration by remember { mutableIntStateOf(0) }
    val audioPlayerError by audioPlayer.lastError.collectAsState()

    // Emoji metadata state (1..3 valid emojis for WhatsApp).
    val selectedEmojis = remember { mutableStateListOf(DEFAULT_EMOJI) }

    // Imported custom fonts.
    var availableFonts by remember { mutableStateOf<List<File>>(emptyList()) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Save & dialog state.
    var isSaving by remember { mutableStateOf(false) }
    var savingMessage by remember { mutableStateOf(defaultSavingMessage) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<EditorError?>(null) }

    val latestPreviewBitmap by rememberUpdatedState(previewBitmap)
    val activeLayer = textLayers.firstOrNull { it.id == activeLayerId }

    val hasCropEdits = cropViewportState.userScale > 1.001f ||
        abs(cropViewportState.panX) > 1f ||
        abs(cropViewportState.panY) > 1f
    val hasEmojiEdits = selectedEmojis.size != 1 || selectedEmojis.firstOrNull() != DEFAULT_EMOJI
    val hasUnsavedEdits = hasCropEdits || textLayers.isNotEmpty() || hasEmojiEdits || audioClip != null

    val stopAudioPreview: () -> Unit = {
        audioPlayer.stop()
        isAudioPlaying = false
        audioPlayheadMs = audioClip?.trimStartMs ?: 0L
    }
    val currentStopAudioPreview by rememberUpdatedState(stopAudioPreview)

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

    // Stop preview audio when backgrounded (matching MainActivity and VideoEditorScreen).
    DisposableEffect(lifecycleOwner, audioPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                currentStopAudioPreview()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Release preview ExoPlayer cleanly when leaving the screen.
    DisposableEffect(audioPlayer) {
        onDispose {
            audioPlayer.release()
        }
    }

    // Surface audio playback failures via snackbar.
    LaunchedEffect(audioPlayerError) {
        val msg = audioPlayerError
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(
                message = appContext.getString(R.string.sticker_audio_play_failed, msg),
                duration = SnackbarDuration.Short
            )
        }
    }

    // Poll playhead only while audio preview is actively playing (0 recompositions/frame in Canvas).
    LaunchedEffect(isAudioPlaying, audioPlayer) {
        if (!isAudioPlaying) return@LaunchedEffect
        while (isActive && isAudioPlaying) {
            audioPlayheadMs = audioPlayer.currentPositionMs()
            delay(AUDIO_PLAYHEAD_POLL_MS)
        }
    }

    // Extract real waveform amplitudes for the active window (debounced when scrubbing > 60s audio).
    LaunchedEffect(audioClip?.uri, audioClip?.sourceDurationMs, audioWindowStartMs) {
        val clip = audioClip ?: return@LaunchedEffect
        if (clip.sourceDurationMs <= 0L) return@LaunchedEffect
        val effectiveWindowDurMs = effectiveAudioWindowDurationMs(clip.sourceDurationMs)
        val maxWindowStartMs = (clip.sourceDurationMs - effectiveWindowDurMs).coerceAtLeast(0L)
        val windowStart = audioWindowStartMs.coerceIn(0L, maxWindowStartMs)
        val windowEnd = (windowStart + effectiveWindowDurMs).coerceAtMost(clip.sourceDurationMs)
        val isLongAudio = clip.sourceDurationMs > AUDIO_LONG_THRESHOLD_MS

        if (isLongAudio && clip.waveform.isNotEmpty()) {
            delay(AUDIO_WINDOW_DEBOUNCE_MS)
        }
        val currentClip = audioClip ?: return@LaunchedEffect
        if (currentClip.uri != clip.uri) return@LaunchedEffect

        audioClip = currentClip.copy(isLoading = true, errorMessage = null)
        val amplitudes = try {
            withContext(Dispatchers.IO) {
                StickerAudioProcessor.extractWaveformAmplitudes(
                    context = appContext,
                    uri = clip.uri,
                    windowStartMs = windowStart,
                    windowEndMs = windowEnd,
                    bucketCount = AUDIO_WAVEFORM_BUCKETS
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Waveform extraction failed for ${clip.uri}: ${e.message}", e)
            FloatArray(0)
        }

        if (!isActive) return@LaunchedEffect
        val latest = audioClip
        if (latest != null && latest.uri == clip.uri && latest.sourceDurationMs == clip.sourceDurationMs) {
            audioClip = latest.copy(waveform = amplitudes, isLoading = false, errorMessage = null)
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
                imageLoadError = err.message ?: appContext.getString(R.string.editor_image_load_failed)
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
                        message = appContext.getString(R.string.text_font_imported, savedFile.name),
                        duration = SnackbarDuration.Short
                    )
                }
                .onFailure { err ->
                    Log.e(TAG, "Font import failed: ${err.message}", err)
                    editorError = EditorError(
                        title = appContext.getString(R.string.text_font_import_failed),
                        message = err.message ?: appContext.getString(R.string.font_invalid_message)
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
                title = appContext.getString(R.string.font_picker_unavailable_title),
                message = e.message ?: appContext.getString(R.string.font_picker_unavailable_message)
            )
        }
    }

    // Custom audio picker (up to 30 minutes source, trimmed to 0.5s..10s sidecar .m4a).
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri: Uri? ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        stopAudioPreview()

        val requestGen = audioPickGeneration + 1
        audioPickGeneration = requestGen
        isInspectingAudio = true
        scope.launch {
            val metaResult = withContext(Dispatchers.IO) {
                StickerAudioProcessor.inspectAudioMetadata(appContext, pickedUri)
            }
            if (requestGen != audioPickGeneration) return@launch
            isInspectingAudio = false

            val meta = metaResult.getOrElse { err ->
                Log.e(TAG, "Failed to inspect audio metadata for $pickedUri: ${err.message}", err)
                editorError = EditorError(
                    title = appContext.getString(R.string.error),
                    message = appContext.getString(R.string.audio_read_error)
                )
                return@launch
            }

            when (DurationValidator.validateAudioDuration(meta.durationMs)) {
                DurationValidator.ValidationResult.TooLong -> {
                    editorError = EditorError(
                        title = appContext.getString(R.string.video_duration_exceeded_title),
                        message = appContext.getString(R.string.audio_max_duration)
                    )
                }

                DurationValidator.ValidationResult.TooShort -> {
                    editorError = EditorError(
                        title = appContext.getString(R.string.warning),
                        message = appContext.getString(R.string.audio_min_duration)
                    )
                }

                DurationValidator.ValidationResult.InvalidDuration -> {
                    editorError = EditorError(
                        title = appContext.getString(R.string.warning),
                        message = appContext.getString(R.string.audio_invalid_duration)
                    )
                }

                DurationValidator.ValidationResult.Valid -> {
                    val initialTrim = DurationValidator.defaultTrimRange(meta.durationMs)
                    val displayName = meta.displayName
                        ?.takeIf { it.isNotBlank() }
                        ?: appContext.getString(R.string.audio_source_custom)
                    audioWindowStartMs = 0L
                    audioPlayheadMs = initialTrim.startMs
                    audioClip = AudioClipState(
                        uri = pickedUri,
                        displayName = displayName,
                        sourceDurationMs = meta.durationMs,
                        trimStartMs = initialTrim.startMs,
                        trimEndMs = initialTrim.endMs,
                        waveform = FloatArray(0),
                        isLoading = true
                    )
                    activeTool = EditorToolId.AUDIO
                }
            }
        }
    }

    val launchAudioPicker: () -> Unit = {
        stopAudioPreview()
        try {
            audioPickerLauncher.launch(arrayOf("audio/*"))
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Audio picker unavailable: ${e.message}", e)
            editorError = EditorError(
                title = appContext.getString(R.string.error),
                message = appContext.getString(R.string.audio_picker_unavailable)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open audio picker: ${e.message}", e)
            editorError = EditorError(
                title = appContext.getString(R.string.error),
                message = appContext.getString(R.string.audio_picker_unavailable)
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
                    message = appContext.getString(R.string.text_layer_deleted),
                    actionLabel = appContext.getString(R.string.undo),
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
        if (!isSaving &&
            !isInspectingAudio &&
            !isLoadingImage &&
            bmp != null &&
            !bmp.isRecycled &&
            cropViewportState.boxSizePx > 0f
        ) {
            stopAudioPreview()
            isSaving = true
            savingMessage = defaultSavingMessage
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
            val audioSnapshot = audioClip

            scope.launch {
                val saveResult = withContext(Dispatchers.IO) {
                    executeSavePipeline(
                        appContext = appContext,
                        repository = repository,
                        packId = packId,
                        imageUri = imageUri,
                        normalizedCrop = normalizedCrop,
                        layersSnapshot = layersSnapshot,
                        emojisSnapshot = emojisSnapshot,
                        audioClipSnapshot = audioSnapshot,
                        onProgressMessage = { msg ->
                            withContext(Dispatchers.Main.immediate) {
                                savingMessage = msg
                            }
                        }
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
                            title = appContext.getString(R.string.editor_save_failed_image),
                            message = err.message ?: appContext.getString(R.string.editor_save_failed_generic)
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
            showDiscardDialog -> showDiscardDialog = false
            showOverflowMenu -> showOverflowMenu = false
            activeLayerId != null -> activeLayerId = null
            else -> requestExit()
        }
    }

    val textPanelLabels = rememberLocalizedTextPanelLabels()
    val audioTrimmerLabels = rememberLocalizedAudioTrimmerLabels()
    val dragToDeleteLabel = stringResource(R.string.text_drag_to_delete)
    val releaseToDeleteLabel = stringResource(R.string.text_release_to_delete)

    val canEditMedia = !isSaving && !isLoadingImage && previewBitmap != null && imageLoadError == null
    val dockTools = listOf(
        EditorToolItem(
            id = EditorToolId.TEXT,
            label = stringResource(R.string.tool_text),
            icon = Icons.Rounded.TextFields,
            badgeText = textLayers.size.takeIf { it > 0 }?.toString(),
            enabled = canEditMedia
        ),
        EditorToolItem(
            id = EditorToolId.AUDIO,
            label = stringResource(R.string.tool_audio),
            icon = Icons.Rounded.GraphicEq,
            hasActiveIndicator = audioClip != null,
            enabled = canEditMedia
        ),
        EditorToolItem(
            id = EditorToolId.EMOJI,
            label = stringResource(R.string.tool_emoji),
            icon = Icons.Rounded.Mood,
            badgeText = "${selectedEmojis.size}/${StickerRepository.MAX_EMOJIS_PER_STICKER}",
            enabled = !isSaving
        )
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.editor_image_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = requestExit, enabled = !isSaving) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.editor_close_desc)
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
                                contentDescription = stringResource(R.string.more_options)
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.custom_fonts_import_button)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.FontDownload, contentDescription = null)
                                },
                                onClick = launchFontPicker
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.editor_reset_crop)) },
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
                        enabled = canEditMedia && !isInspectingAudio && cropViewportState.boxSizePx > 0f,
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
                            Text(stringResource(R.string.editor_saving))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.save))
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
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top-anchored 1:1 preview (shrinks gently if tall dock needs vertical room).
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .fillMaxSize(),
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
                                        text = stringResource(R.string.editor_loading_image),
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
                                            text = stringResource(R.string.editor_image_open_failed),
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
                                                Text(stringResource(R.string.close))
                                            }
                                            Button(onClick = { reloadKey += 1 }) {
                                                Text(stringResource(R.string.retry))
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
                                    deleteZoneBottomPadding = 24.dp,
                                    dragToDeleteLabel = dragToDeleteLabel,
                                    releaseToDeleteLabel = releaseToDeleteLabel
                                ) { mediaModifier ->
                                    Image(
                                        bitmap = previewImageBitmap,
                                        contentDescription = stringResource(R.string.editor_image_preview_desc),
                                        modifier = mediaModifier,
                                        contentScale = ContentScale.FillBounds
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Modular dock anchored directly beneath preview (innerPadding already includes navigation bars).
                EditorToolsDock(
                    tools = dockTools,
                    activeTool = activeTool,
                    onSelectTool = { id ->
                        activeTool = if (activeTool == id) null else id
                    }
                ) { toolId ->
                    when (toolId) {
                        EditorToolId.TEXT -> {
                            TextToolWorkspace(
                                textLayers = textLayers,
                                activeLayerId = activeLayerId,
                                defaultNewText = defaultNewText,
                                enabled = canEditMedia,
                                onAddLayer = {
                                    val newLayer = TextLayerState(
                                        text = defaultNewText,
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
                                onOpenLayer = { layerId ->
                                    activeLayerId = layerId
                                }
                            )
                        }

                        EditorToolId.AUDIO -> {
                            val clip = audioClip
                            if (clip == null) {
                                EmptyAudioWorkspace(
                                    enabled = canEditMedia,
                                    isInspecting = isInspectingAudio,
                                    onPickAudio = launchAudioPicker
                                )
                            } else {
                                val effectiveWindowDurMs = effectiveAudioWindowDurationMs(clip.sourceDurationMs)
                                AudioTrimmerBar(
                                    state = clip,
                                    playheadProvider = { audioPlayheadMs },
                                    isPlaying = isAudioPlaying,
                                    enabled = canEditMedia && !isInspectingAudio,
                                    windowStartMs = audioWindowStartMs,
                                    windowDurationMs = effectiveWindowDurMs,
                                    labels = audioTrimmerLabels,
                                    onTogglePlay = {
                                        val active = audioClip ?: return@AudioTrimmerBar
                                        audioPlayer.togglePlayUri(
                                            context = appContext,
                                            uri = active.uri,
                                            startMs = active.trimStartMs,
                                            endMs = active.trimEndMs,
                                            onStateChanged = { playing ->
                                                isAudioPlaying = playing
                                                if (playing) {
                                                    audioPlayheadMs = audioPlayer.currentPositionMs()
                                                }
                                            }
                                        )
                                    },
                                    onDragStart = stopAudioPreview,
                                    onRangeChanged = { newStart, newEnd ->
                                        val active = audioClip ?: return@AudioTrimmerBar
                                        audioClip = active.copy(trimStartMs = newStart, trimEndMs = newEnd)
                                        audioPlayheadMs = newStart
                                    },
                                    onDragEnd = { newStart, newEnd ->
                                        val active = audioClip ?: return@AudioTrimmerBar
                                        audioClip = active.copy(trimStartMs = newStart, trimEndMs = newEnd)
                                        audioPlayheadMs = newStart
                                    },
                                    onWindowJump = { newWindowStartMs ->
                                        val active = audioClip ?: return@AudioTrimmerBar
                                        stopAudioPreview()
                                        val maxWinStart = (active.sourceDurationMs - effectiveWindowDurMs)
                                            .coerceAtLeast(0L)
                                        val clampedWinStart = newWindowStartMs.coerceIn(0L, maxWinStart)
                                        val winEnd = (clampedWinStart + effectiveWindowDurMs)
                                            .coerceAtMost(active.sourceDurationMs)
                                        audioWindowStartMs = clampedWinStart
                                        val selectionOutside = active.trimEndMs <= clampedWinStart ||
                                            active.trimStartMs >= winEnd
                                        if (selectionOutside) {
                                            val clipDur = (active.trimEndMs - active.trimStartMs).coerceIn(
                                                DurationValidator.MIN_TRIM_DURATION_MS,
                                                DurationValidator.MAX_TRIM_DURATION_MS
                                            )
                                            val maxStart = (active.sourceDurationMs - clipDur).coerceAtLeast(0L)
                                            val shiftedStart = clampedWinStart.coerceIn(0L, maxStart)
                                            val shifted = DurationValidator.clampTrimRange(
                                                startMs = shiftedStart,
                                                endMs = shiftedStart + clipDur,
                                                videoDurationMs = active.sourceDurationMs
                                            )
                                            audioClip = active.copy(
                                                trimStartMs = shifted.startMs,
                                                trimEndMs = shifted.endMs
                                            )
                                            audioPlayheadMs = shifted.startMs
                                        }
                                    },
                                    onReplaceAudio = launchAudioPicker,
                                    onRemoveAudio = {
                                        audioPickGeneration += 1
                                        stopAudioPreview()
                                        audioClip = null
                                        audioWindowStartMs = 0L
                                        audioPlayheadMs = 0L
                                    }
                                )
                            }
                        }

                        EditorToolId.EMOJI -> {
                            EmojiToolWorkspace(
                                selectedEmojis = selectedEmojis,
                                enabled = !isSaving,
                                onToggleEmoji = { emoji ->
                                    if (emoji in selectedEmojis) {
                                        if (selectedEmojis.size > 1) {
                                            selectedEmojis.remove(emoji)
                                        }
                                    } else if (selectedEmojis.size < StickerRepository.MAX_EMOJIS_PER_STICKER) {
                                        selectedEmojis.add(emoji)
                                    }
                                }
                            )
                        }

                        EditorToolId.TRIM, null -> Unit
                    }
                }
            }

            // Real-time text customization sheet (panel handles IME minus navigationBars inset internally).
            TextCustomizationPanel(
                visible = activeLayer != null && !isSaving,
                textLayer = activeLayer,
                onDeleteLayer = deleteLayerWithUndo,
                onDismiss = { activeLayerId = null },
                isDraggingText = isDraggingText,
                availableFonts = availableFonts,
                onImportFontClick = launchFontPicker,
                labels = textPanelLabels,
                modifier = Modifier.align(Alignment.BottomCenter)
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
                                text = savingMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            shape = RoundedCornerShape(16.dp),
            title = { Text(stringResource(R.string.editor_discard_title)) },
            text = { Text(stringResource(R.string.editor_discard_message)) },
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
                    Text(stringResource(R.string.editor_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.keep_editing))
                }
            }
        )
    }

    editorError?.let { err ->
        AlertDialog(
            onDismissRequest = { editorError = null },
            shape = RoundedCornerShape(16.dp),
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
                    Text(stringResource(R.string.got_it))
                }
            }
        )
    }
}

@Composable
private fun TextToolWorkspace(
    textLayers: List<TextLayerState>,
    activeLayerId: String?,
    defaultNewText: String,
    enabled: Boolean,
    onAddLayer: () -> Unit,
    onOpenLayer: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onAddLayer,
                enabled = enabled,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.text_add),
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (textLayers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    textLayers.forEach { layer ->
                        val label = layer.text
                            .replace('\n', ' ')
                            .trim()
                            .take(12)
                            .ifEmpty { defaultNewText }
                        FilterChip(
                            selected = activeLayerId == layer.id,
                            onClick = { onOpenLayer(layer.id) },
                            enabled = enabled,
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
        }
    }
}

@Composable
private fun EmptyAudioWorkspace(
    enabled: Boolean,
    isInspecting: Boolean,
    onPickAudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton(
            onClick = onPickAudio,
            enabled = enabled && !isInspecting,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
        ) {
            if (isInspecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.loading))
            } else {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.audio_pick_file),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            text = stringResource(R.string.audio_pick_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmojiToolWorkspace(
    selectedEmojis: List<String>,
    enabled: Boolean,
    onToggleEmoji: (String) -> Unit
) {
    val maxEmojis = StickerRepository.MAX_EMOJIS_PER_STICKER
    val selectedPreview = selectedEmojis.joinToString(" ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.editor_emoji_selected_format, selectedPreview),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${selectedEmojis.size}/$maxEmojis",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 44.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 160.dp),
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
                        .clickable(enabled = enabled) { onToggleEmoji(emoji) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(text = emoji, fontSize = 22.sp)
                    }
                }
            }
        }
        if (selectedEmojis.size >= maxEmojis) {
            Text(
                text = stringResource(R.string.editor_emoji_max_hint, maxEmojis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Text(
                text = stringResource(R.string.editor_emoji_subtitle_format, maxEmojis, selectedPreview),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun rememberLocalizedTextPanelLabels(): TextPanelLabels {
    val headerTitle = stringResource(R.string.text_style_title)
    val editTextDesc = stringResource(R.string.text_edit)
    val cancelDesc = stringResource(R.string.cancel)
    val deleteLayerDesc = stringResource(R.string.text_delete_layer_desc)
    val doneDesc = stringResource(R.string.text_done_editing_desc)
    val tabText = stringResource(R.string.tool_text)
    val tabFont = stringResource(R.string.text_font_tab)
    val tabColor = stringResource(R.string.text_color_tab)
    val tabEffects = stringResource(R.string.text_effects_tab)
    val textFieldPlaceholder = stringResource(R.string.text_placeholder)
    val weightFormat = stringResource(R.string.text_weight_format)
    val typefaceLabel = stringResource(R.string.text_typeface)
    val systemDefaultFont = stringResource(R.string.text_system_default)
    val importFont = stringResource(R.string.text_import_font)
    val importFontHint = stringResource(R.string.text_import_font_hint)
    val textColorLabel = stringResource(R.string.text_color_label)
    val borderThicknessLabel = stringResource(R.string.text_outline_width)
    val borderThicknessFormat = stringResource(R.string.text_px_format)
    val borderColorLabel = stringResource(R.string.text_outline_color)
    val dropShadowTitle = stringResource(R.string.text_drop_shadow)
    val dropShadowSubtitle = stringResource(R.string.text_drop_shadow_subtitle)
    val letterSpacingLabel = stringResource(R.string.text_letter_spacing)
    val letterSpacingFormat = stringResource(R.string.text_em_format)
    val textScaleLabel = stringResource(R.string.text_size)
    val textScaleFormat = stringResource(R.string.text_scale_format)

    return remember(
        headerTitle,
        editTextDesc,
        cancelDesc,
        deleteLayerDesc,
        doneDesc,
        tabText,
        tabFont,
        tabColor,
        tabEffects,
        textFieldPlaceholder,
        weightFormat,
        typefaceLabel,
        systemDefaultFont,
        importFont,
        importFontHint,
        textColorLabel,
        borderThicknessLabel,
        borderThicknessFormat,
        borderColorLabel,
        dropShadowTitle,
        dropShadowSubtitle,
        letterSpacingLabel,
        letterSpacingFormat,
        textScaleLabel,
        textScaleFormat
    ) {
        TextPanelLabels(
            headerTitle = headerTitle,
            editTextDesc = editTextDesc,
            cancelDesc = cancelDesc,
            deleteLayerDesc = deleteLayerDesc,
            doneDesc = doneDesc,
            tabText = tabText,
            tabFont = tabFont,
            tabColor = tabColor,
            tabEffects = tabEffects,
            textFieldLabel = tabText,
            textFieldPlaceholder = textFieldPlaceholder,
            weightFormat = weightFormat,
            typefaceLabel = typefaceLabel,
            systemDefaultFont = systemDefaultFont,
            importFont = importFont,
            importFontHint = importFontHint,
            textColorLabel = textColorLabel,
            borderThicknessLabel = borderThicknessLabel,
            borderThicknessFormat = borderThicknessFormat,
            borderColorLabel = borderColorLabel,
            dropShadowTitle = dropShadowTitle,
            dropShadowSubtitle = dropShadowSubtitle,
            letterSpacingLabel = letterSpacingLabel,
            letterSpacingFormat = letterSpacingFormat,
            textScaleLabel = textScaleLabel,
            textScaleFormat = textScaleFormat
        )
    }
}

@Composable
private fun rememberLocalizedAudioTrimmerLabels(): AudioTrimmerLabels {
    val playDescription = stringResource(R.string.audio_preview_play)
    val pauseDescription = stringResource(R.string.audio_preview_pause)
    val replaceLabel = stringResource(R.string.replace)
    val removeLabel = stringResource(R.string.remove)
    val loadingLabel = stringResource(R.string.audio_loading_waveform)
    val maxTrimLabel = remember {
        DurationValidator.formatRangeSeconds(DurationValidator.MAX_TRIM_DURATION_MS)
    }
    val rangeFormat = stringResource(
        R.string.trim_range_compact_format,
        "%1\$s",
        "%2\$s",
        "%3\$s",
        maxTrimLabel
    )
    val mutedLabel = stringResource(R.string.audio_source_none)
    val originalLabel = stringResource(R.string.audio_source_original)
    val customLabel = stringResource(R.string.audio_source_custom)
    val shiftLeftDescription = stringResource(R.string.trim_shift_left)
    val shiftRightDescription = stringResource(R.string.trim_shift_right)

    return remember(
        playDescription,
        pauseDescription,
        replaceLabel,
        removeLabel,
        loadingLabel,
        rangeFormat,
        mutedLabel,
        originalLabel,
        customLabel,
        shiftLeftDescription,
        shiftRightDescription
    ) {
        AudioTrimmerLabels(
            playDescription = playDescription,
            pauseDescription = pauseDescription,
            replaceLabel = replaceLabel,
            removeLabel = removeLabel,
            loadingLabel = loadingLabel,
            rangeFormat = rangeFormat,
            mutedLabel = mutedLabel,
            originalLabel = originalLabel,
            customLabel = customLabel,
            shiftLeftDescription = shiftLeftDescription,
            shiftRightDescription = shiftRightDescription,
            fallbackTrackName = customLabel
        )
    }
}

private fun effectiveAudioWindowDurationMs(sourceDurationMs: Long): Long {
    return if (sourceDurationMs > AUDIO_LONG_THRESHOLD_MS) {
        AUDIO_WINDOW_DURATION_MS
    } else {
        sourceDurationMs.coerceAtLeast(1L)
    }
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
            return Result.failure(
                IllegalStateException(context.getString(R.string.editor_image_stream_failed))
            )
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            return Result.failure(
                IllegalArgumentException(context.getString(R.string.editor_image_invalid_format))
            )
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
                    return Result.failure(
                        IllegalStateException(context.getString(R.string.editor_image_decode_failed))
                    )
                }
            } catch (oom: OutOfMemoryError) {
                Log.w(TAG, "OOM decoding preview with inSampleSize=$sampleSize; retrying larger sample.", oom)
                sampleSize *= 2
                attempt += 1
            }
        }

        val rawBitmap = decoded
            ?: return Result.failure(
                IllegalStateException(context.getString(R.string.editor_image_oom))
            )

        val oriented = applyExifOrientation(rawBitmap, orientation)
        if (oriented !== rawBitmap && !rawBitmap.isRecycled) {
            rawBitmap.recycle()
        }
        Result.success(oriented)
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        Result.failure(
            SecurityException(
                context.getString(R.string.editor_image_permission_denied, e.message.orEmpty()),
                e
            )
        )
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/**
 * Copies [fontUri] into `files/custom_fonts/` via [StickerRepository.saveImportedFont],
 * which validates the `.ttf`/`.otf` extension, size cap, SFNT/OTF header, and `Typeface.createFromFile`.
 */
private fun importCustomFont(
    context: Context,
    repository: StickerRepository,
    fontUri: Uri
): Result<File> {
    val displayName = resolveDocumentDisplayName(context, fontUri)
        ?: return Result.failure(
            IllegalArgumentException(context.getString(R.string.font_name_unreadable))
        )
    if (!StickerRepository.isSupportedFontExtension(displayName)) {
        return Result.failure(
            IllegalArgumentException(context.getString(R.string.font_invalid_message))
        )
    }

    val saveResult = context.contentResolver.openInputStream(fontUri)?.use { stream ->
        repository.saveImportedFont(displayName, stream)
    } ?: return Result.failure(
        IllegalStateException(context.getString(R.string.font_open_failed))
    )

    return saveResult.recoverCatching { err ->
        if (err is IllegalArgumentException) {
            throw IllegalArgumentException(context.getString(R.string.font_invalid_message), err)
        }
        throw err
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
 * 3. Process crop + Lanczos3 512x512 + alpha composite + lossy WebP (<100KB) + atomic write via [StickerCoreBridge].
 * 4. If custom audio is attached, extract trimmed AAC-LC `.m4a` (`<= 10s`), validate via
 *    [StickerCoreBridge.validateSoundFile], and persist sidecar strictly keeping `isAnimated = false`.
 * 5. Generate pack tray icon (96x96 WebP <50KB) when missing or pointing outside pack dir.
 * 6. Atomically persist via [StickerRepository.addStickerToPack].
 * 7. Clean up temp files in `finally`; remove newly created output files on failure.
 */
private suspend fun executeSavePipeline(
    appContext: Context,
    repository: StickerRepository,
    packId: String,
    imageUri: Uri,
    normalizedCrop: NormalizedCropRect,
    layersSnapshot: List<TextLayerState>,
    emojisSnapshot: List<String>,
    audioClipSnapshot: AudioClipState?,
    onProgressMessage: suspend (String) -> Unit
): Result<StickerPack> {
    if (!normalizedCrop.left.isFinite() ||
        !normalizedCrop.top.isFinite() ||
        !normalizedCrop.right.isFinite() ||
        !normalizedCrop.bottom.isFinite() ||
        normalizedCrop.right <= normalizedCrop.left ||
        normalizedCrop.bottom <= normalizedCrop.top
    ) {
        return Result.failure(
            IllegalArgumentException(appContext.getString(R.string.editor_image_crop_invalid))
        )
    }

    val pack = repository.getPackById(packId)
        ?: return Result.failure(
            NoSuchElementException(appContext.getString(R.string.pack_not_found))
        )
    if (pack.stickers.size >= StickerRepository.MAX_STICKERS_PER_PACK) {
        return Result.failure(
            IllegalStateException(
                appContext.getString(
                    R.string.pack_full_message,
                    pack.name,
                    StickerRepository.MAX_STICKERS_PER_PACK
                )
            )
        )
    }

    val stickerId = UUID.randomUUID().toString()
    val tmpDir = File(appContext.cacheDir, "image_editor_tmp").apply { mkdirs() }
    val srcTmpFile = File(tmpDir, "src_${stickerId}.bin")
    val overlayTmpFile = File(tmpDir, "overlay_${stickerId}.png")
    val tempAudioFile = File(tmpDir, "audio_${stickerId}.m4a")

    var createdStickerFile: File? = null
    var createdAudioFile: File? = null
    var createdTrayFile: File? = null

    val cleanupCreatedFiles: () -> Unit = {
        createdStickerFile?.let { deleteQuietly(it) }
        createdAudioFile?.let { deleteQuietly(it) }
        createdTrayFile?.let { deleteQuietly(it) }
    }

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
            return Result.failure(
                IllegalStateException(appContext.getString(R.string.editor_image_cache_failed))
            )
        }

        // 2. Render transparent 512x512 text overlay PNG if there are non-blank text layers.
        val overlayPngPath: String? = if (layersSnapshot.isNotEmpty()) {
            onProgressMessage(appContext.getString(R.string.editor_progress_rendering_text))
            val renderResult = StickerTextRenderer.renderLayersOverlayPng(
                context = appContext,
                layers = layersSnapshot,
                size = STICKER_OUTPUT_SIZE_PX,
                outPngPath = overlayTmpFile.absolutePath
            )
            renderResult.getOrElse { err ->
                return Result.failure(
                    IllegalStateException(
                        appContext.getString(R.string.editor_text_render_failed, err.message.orEmpty()),
                        err
                    )
                )
            }.absolutePath
        } else {
            null
        }

        // 3. Allocate final pack-scoped sticker path and delegate crop/resize/composite/encode to Rust core.
        onProgressMessage(appContext.getString(R.string.editor_saving_image))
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
            val msg = stickerResult.errorMessage ?: appContext.getString(R.string.editor_save_failed_generic)
            Log.e(TAG, "processStaticSticker failed [$code]: $msg")
            deleteQuietly(outStickerFile)
            createdStickerFile = null
            return Result.failure(
                IllegalStateException(appContext.getString(R.string.editor_sticker_process_failed, code, msg))
            )
        }

        // 4. Optional custom audio sidecar (`.m4a <= 10s`); keeps sticker strictly static (`isAnimated = false`).
        var savedAudioPath: String? = null
        var savedAudioDurationMs = 0L
        var savedHasAudio = false
        if (audioClipSnapshot != null) {
            onProgressMessage(appContext.getString(R.string.editor_progress_extracting_audio))
            val safeTrim = DurationValidator.clampTrimRange(
                startMs = audioClipSnapshot.trimStartMs,
                endMs = audioClipSnapshot.trimEndMs,
                videoDurationMs = audioClipSnapshot.sourceDurationMs
            )
            val trimResult = StickerAudioProcessor.extractTrimmedAudio(
                context = appContext,
                uri = audioClipSnapshot.uri,
                outFile = tempAudioFile,
                startMs = safeTrim.startMs,
                endMs = safeTrim.endMs
            ).getOrElse { err ->
                Log.e(TAG, "extractTrimmedAudio failed: ${err.message}", err)
                cleanupCreatedFiles()
                createdStickerFile = null
                return Result.failure(
                    IllegalStateException(
                        err.message ?: appContext.getString(R.string.audio_read_error),
                        err
                    )
                )
            }

            val soundValidation = StickerCoreBridge.validateSoundFile(tempAudioFile.absolutePath)
            if (!soundValidation.ok) {
                val baseMsg = appContext.getString(R.string.audio_validation_failed)
                val detail = soundValidation.errorMessage
                Log.e(TAG, "validateSoundFile failed [${soundValidation.errorCode}]: $detail")
                cleanupCreatedFiles()
                createdStickerFile = null
                return Result.failure(
                    IllegalStateException(if (!detail.isNullOrBlank()) "$baseMsg ($detail)" else baseMsg)
                )
            }

            val outAudioFile = repository.allocateAudioFile(packId, stickerId, "m4a")
            copyFileAtomically(tempAudioFile, outAudioFile)
            createdAudioFile = outAudioFile
            savedAudioPath = outAudioFile.absolutePath
            savedAudioDurationMs = min(trimResult.durationMs, DurationValidator.MAX_TRIM_DURATION_MS)
            savedHasAudio = true
        }

        // 5. Generate pack tray icon (96x96 WebP < 50KB) if missing or still referencing a legacy path.
        val packDirCanonical = runCatching { repository.getPackDir(packId).canonicalPath }.getOrNull()
        val existingTrayFile = pack.trayImageFile.takeIf { it.isNotBlank() }?.let { File(it) }
        val trayInsidePackDir = existingTrayFile != null &&
            existingTrayFile.isFile &&
            existingTrayFile.length() > 0L &&
            packDirCanonical != null &&
            runCatching { existingTrayFile.canonicalPath.startsWith(packDirCanonical + File.separator) }
                .getOrDefault(false)

        val trayPathForRepo: String? = if (!trayInsidePackDir) {
            onProgressMessage(appContext.getString(R.string.editor_progress_creating_tray))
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
                val msg = trayResult.errorMessage ?: appContext.getString(R.string.editor_save_failed_generic)
                Log.e(TAG, "processTrayIcon failed [$code]: $msg")
                deleteQuietly(trayFile)
                cleanupCreatedFiles()
                createdStickerFile = null
                createdAudioFile = null
                return Result.failure(
                    IllegalStateException(appContext.getString(R.string.editor_tray_create_failed, code, msg))
                )
            }
            createdTrayFile = trayFile
            trayOutPath
        } else {
            null
        }

        // 6. Commit static sticker (+ optional audio sidecar) atomically against latest pack state.
        onProgressMessage(appContext.getString(R.string.editor_progress_saving_pack))
        val stickerItem = StickerItem(
            id = stickerId,
            filePath = outStickerFile.absolutePath,
            emojis = emojisSnapshot,
            isAnimated = false,
            audioPath = savedAudioPath,
            audioDurationMs = savedAudioDurationMs,
            hasAudio = savedHasAudio
        )
        val repoResult = repository.addStickerToPack(
            packId = packId,
            item = stickerItem,
            trayImagePath = trayPathForRepo
        )
        if (repoResult.isFailure) {
            val err = repoResult.exceptionOrNull()
                ?: IllegalStateException(appContext.getString(R.string.editor_metadata_save_failed))
            Log.e(TAG, "addStickerToPack failed: ${err.message}", err)
            cleanupCreatedFiles()
            createdStickerFile = null
            createdAudioFile = null
            createdTrayFile = null
            return Result.failure(err)
        }

        createdStickerFile = null
        createdAudioFile = null
        createdTrayFile = null
        repoResult
    } catch (e: CancellationException) {
        cleanupCreatedFiles()
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Unexpected error during image sticker save: ${e.message}", e)
        cleanupCreatedFiles()
        Result.failure(e)
    } finally {
        deleteQuietly(srcTmpFile)
        deleteQuietly(overlayTmpFile)
        deleteQuietly(tempAudioFile)
    }
}

private fun copyFileAtomically(source: File, target: File) {
    val parent = target.parentFile ?: error("Missing parent directory for ${target.absolutePath}")
    if (!parent.exists()) {
        parent.mkdirs()
    }
    val tmpSibling = File(parent, "${target.name}.tmp")
    try {
        source.inputStream().use { input ->
            FileOutputStream(tmpSibling).use { output ->
                input.copyTo(output)
                output.flush()
            }
        }
        if (target.exists() && !target.delete()) {
            Log.w(TAG, "Unable to delete existing audio target before replace: ${target.absolutePath}")
        }
        if (!tmpSibling.renameTo(target)) {
            tmpSibling.copyTo(target, overwrite = true)
            deleteQuietly(tmpSibling)
        }
    } catch (e: Exception) {
        deleteQuietly(tmpSibling)
        throw e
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
