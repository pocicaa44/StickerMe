package com.example.stickerme.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.example.stickerme.R
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.engine.StickerAudioProcessor
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.engine.VideoMetadata
import com.example.stickerme.engine.VideoThumbnailExtractor
import com.example.stickerme.native.NativeCropRect
import com.example.stickerme.native.StickerCoreBridge
import com.example.stickerme.ui.editor.shared.SharedCropViewport
import com.example.stickerme.ui.editor.shared.rememberCropViewportState
import com.example.stickerme.utils.DurationValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val VIDEO_EDITOR_TAG = "VideoEditorScreen"
private const val SCRUB_THROTTLE_MS = 50L
private const val SHORT_VIDEO_THRESHOLD_MS = 60_000L
private const val LONG_VIDEO_WINDOW_MS = 30_000L
private const val LONG_VIDEO_NUDGE_STEP_MS = 15_000L
private const val THUMBNAIL_DEBOUNCE_MS = 120L
private const val THUMBNAIL_BUCKET_MS = 1_000L

private val CURATED_STICKER_EMOJIS = listOf(
    "🙂", "😂", "🤣", "😍", "🔥", "❤️", "😭", "👍",
    "😎", "🤔", "😱", "🎉", "💯", "✨", "🙏", "😤",
    "🥳", "👀", "💀", "🤡", "🎬", "🎵", "⚡", "🤩"
)

private enum class TrimmerDragMode {
    NONE,
    LEFT_HANDLE,
    RIGHT_HANDLE,
    SLIDE_WINDOW
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoEditorScreen(
    videoUri: Uri,
    packId: String,
    repository: StickerRepository,
    onSaved: (StickerPack) -> Unit,
    onCancel: () -> Unit,
    onPickAnotherVideo: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Metadata & validation state
    var isLoadingMetadata by remember(videoUri) { mutableStateOf(true) }
    var metadata by remember(videoUri) { mutableStateOf<VideoMetadata?>(null) }
    var showDurationLimitDialog by remember(videoUri) { mutableStateOf(false) }
    var metadataError by remember(videoUri) { mutableStateOf<String?>(null) }

    // Trim, viewport window & audio state
    var trimStartMs by remember(videoUri) { mutableLongStateOf(0L) }
    var trimEndMs by remember(videoUri) { mutableLongStateOf(0L) }
    var windowStartMs by remember(videoUri) { mutableLongStateOf(0L) }
    var useAudio by remember(videoUri) { mutableStateOf(true) }
    var isTrimming by remember(videoUri) { mutableStateOf(false) }
    var currentPlayheadMs by remember(videoUri) { mutableLongStateOf(0L) }

    // Filmstrip thumbnails (ownership stays with VideoThumbnailExtractor's LRU cache; do not recycle here).
    var thumbnails by remember(videoUri) { mutableStateOf<List<Bitmap>>(emptyList()) }

    // Shared 1:1 crop viewport state (portrait or landscape fills square cleanly with zero gaps)
    val viewportState = rememberCropViewportState()

    // Text layers & customization
    val textLayers = remember { mutableStateListOf<TextLayerState>() }
    var activeLayerId by remember { mutableStateOf<String?>(null) }
    var isDraggingText by remember { mutableStateOf(false) }
    var availableFonts by remember { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(Unit) {
        availableFonts = withContext(Dispatchers.IO) {
            runCatching { repository.getCustomFonts() }
                .onFailure { Log.e(VIDEO_EDITOR_TAG, "Failed to load custom fonts: ${it.message}", it) }
                .getOrDefault(emptyList())
        }
    }

    // Emoji & menu state
    var selectedEmojis by remember { mutableStateOf(listOf("🙂")) }
    var showEmojiDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Save & error state
    var isSaving by remember { mutableStateOf(false) }
    var saveProgressText by remember { mutableStateOf("") }
    var saveProgress by remember { mutableFloatStateOf(0f) }
    var errorDialogTitle by remember { mutableStateOf<String?>(null) }
    var errorDialogMessage by remember { mutableStateOf<String?>(null) }

    // Load video metadata asynchronously on IO (defensive >30m check!)
    LaunchedEffect(videoUri) {
        isLoadingMetadata = true
        metadataError = null
        showDurationLimitDialog = false
        thumbnails = emptyList()
        windowStartMs = 0L

        val metaResult = VideoThumbnailExtractor.extractVideoMetadata(context, videoUri)
        metaResult.fold(
            onSuccess = { meta ->
                if (!DurationValidator.isSourceVideoAllowed(meta.durationMs)) {
                    Log.w(VIDEO_EDITOR_TAG, "Rejected video over 30m limit: ${meta.durationMs}ms")
                    metadata = null
                    showDurationLimitDialog = true
                } else {
                    metadata = meta
                    val defaultRange = DurationValidator.defaultTrimRange(meta.durationMs)
                    trimStartMs = defaultRange.startMs
                    trimEndMs = defaultRange.endMs
                    windowStartMs = 0L
                    currentPlayheadMs = defaultRange.startMs
                    useAudio = meta.hasAudioTrack
                    viewportState.setMediaSize(meta.orientedWidth, meta.orientedHeight)
                }
            },
            onFailure = { err ->
                Log.e(VIDEO_EDITOR_TAG, "Metadata load failed: ${err.message}", err)
                metadataError = err.localizedMessage ?: "Video tidak dapat dibaca atau format tidak didukung."
            }
        )
        isLoadingMetadata = false
    }

    val metaDurationMs = metadata?.durationMs ?: 0L
    val isLongVideo = metaDurationMs > SHORT_VIDEO_THRESHOLD_MS
    val visibleWindowDurationMs = if (isLongVideo) LONG_VIDEO_WINDOW_MS else metaDurationMs
    val maxWindowStartMs = (metaDurationMs - visibleWindowDurationMs).coerceAtLeast(0L)
    val clampedWindowStartMs = windowStartMs.coerceIn(0L, maxWindowStartMs)
    val bucketedWindowStartMs = if (isLongVideo) {
        val rawBucket = ((clampedWindowStartMs + THUMBNAIL_BUCKET_MS / 2L) / THUMBNAIL_BUCKET_MS) *
            THUMBNAIL_BUCKET_MS
        rawBucket.coerceIn(0L, maxWindowStartMs)
    } else {
        0L
    }

    // Load 8 downsampled thumbnails: full video for <=60s, on-demand 30s window for >60s (up to 30m).
    LaunchedEffect(videoUri, metadata?.durationMs, bucketedWindowStartMs) {
        val meta = metadata ?: return@LaunchedEffect
        val result = if (meta.durationMs > SHORT_VIDEO_THRESHOLD_MS) {
            if (thumbnails.isNotEmpty()) {
                delay(THUMBNAIL_DEBOUNCE_MS)
            }
            val winStart = bucketedWindowStartMs
            val winEnd = (winStart + LONG_VIDEO_WINDOW_MS).coerceAtMost(meta.durationMs)
            VideoThumbnailExtractor.extractWindowThumbnails(
                context = context,
                uri = videoUri,
                windowStartMs = winStart,
                windowEndMs = winEnd,
                count = 8,
                targetHeightPx = 120
            )
        } else {
            VideoThumbnailExtractor.extractThumbnails(
                context = context,
                uri = videoUri,
                durationMs = meta.durationMs,
                count = 8,
                targetHeightPx = 120
            )
        }
        result.fold(
            onSuccess = { bitmaps ->
                thumbnails = bitmaps
            },
            onFailure = { err ->
                Log.w(VIDEO_EDITOR_TAG, "Thumbnail extraction warning: ${err.message}")
            }
        )
    }

    // Single ExoPlayer instance with AudioAttributes + automatic audio focus
    val exoPlayer = remember(videoUri, metadata != null) {
        val meta = metadata ?: return@remember null
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(audioAttrs, true)
            setSeekParameters(SeekParameters.EXACT)
            val initRange = DurationValidator.defaultTrimRange(meta.durationMs)
            setMediaItem(MediaItem.fromUri(videoUri))
            repeatMode = Player.REPEAT_MODE_OFF
            volume = if (meta.hasAudioTrack) 1f else 0f
            seekTo(initRange.startMs)
            prepare()
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    val msg = "Gagal memutar pratinjau video: ${error.localizedMessage ?: error.errorCodeName}"
                    Log.e(VIDEO_EDITOR_TAG, msg, error)
                    scope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            })
        }
    }

    // Keep volume synced immediately with audio toggle without re-preparing!
    LaunchedEffect(exoPlayer, useAudio, metadata?.hasAudioTrack) {
        val hasAudio = metadata?.hasAudioTrack == true
        exoPlayer?.volume = if (useAudio && hasAudio) 1f else 0f
    }

    // Smooth real-time playhead polling & [trimStartMs, trimEndMs] looping without re-preparing ExoPlayer.
    LaunchedEffect(exoPlayer, isTrimming, trimStartMs, trimEndMs) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (true) {
            if (!isTrimming) {
                val safeEnd = max(trimStartMs, trimEndMs)
                val pos = player.currentPosition
                if (player.playWhenReady && (pos >= safeEnd || player.playbackState == Player.STATE_ENDED)) {
                    player.seekTo(trimStartMs)
                    if (player.playbackState == Player.STATE_ENDED) {
                        player.play()
                    }
                    currentPlayheadMs = trimStartMs
                } else if (player.isPlaying) {
                    currentPlayheadMs = pos.coerceIn(trimStartMs, safeEnd)
                }
            }
            delay(33L)
        }
    }

    // Pause on background / stop, resume cleanly on foreground, release on dispose.
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            val player = exoPlayer ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    player.playWhenReady = false
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!isTrimming && !isSaving && !showDurationLimitDialog && metadataError == null) {
                        player.playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer?.release()
        }
    }

    // Helper: keyframe-fast scrub during drag, exact seek on release (no setMediaItem/prepare hitch).
    val onTrimGestureStart: () -> Unit = {
        isTrimming = true
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        }
    }

    val onTrimSeekPreview: (Long) -> Unit = { positionMs ->
        currentPlayheadMs = positionMs
        exoPlayer?.seekTo(positionMs.coerceAtLeast(0L))
    }

    val onTrimGestureCommit: (Long, Long) -> Unit = { startMs, _ ->
        isTrimming = false
        exoPlayer?.let { player ->
            player.setSeekParameters(SeekParameters.EXACT)
            player.seekTo(startMs.coerceAtLeast(0L))
            player.playWhenReady = !isSaving
            currentPlayheadMs = startMs
        }
    }

    // Font import launcher (.ttf / .otf preserved via repository.saveImportedFont)
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fontUri: Uri? ->
        if (fontUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val displayName = resolveDocumentDisplayName(context, fontUri) ?: "custom_font.ttf"
                    val stream = context.contentResolver.openInputStream(fontUri)
                        ?: return@withContext Result.failure<File>(
                            IllegalStateException("Tidak dapat membuka file font.")
                        )
                    stream.use { input ->
                        repository.saveImportedFont(displayName, input)
                    }
                } catch (e: Exception) {
                    Log.e(VIDEO_EDITOR_TAG, "Font import failed: ${e.message}", e)
                    Result.failure(e)
                }
            }
            result.fold(
                onSuccess = { savedFont ->
                    StickerTextRenderer.sharedTypefaceCache.invalidate(savedFont.absolutePath)
                    availableFonts = withContext(Dispatchers.IO) { repository.getCustomFonts() }
                    activeLayerId?.let { id ->
                        textLayers.firstOrNull { it.id == id }?.fontPath = savedFont.absolutePath
                    }
                    snackbarHostState.showSnackbar("Font diimpor: ${savedFont.name}")
                },
                onFailure = { err ->
                    errorDialogTitle = "Gagal Mengimpor Font"
                    errorDialogMessage = err.localizedMessage ?: "Gunakan file .ttf atau .otf yang valid."
                }
            )
        }
    }

    // Back stack inside editor: deselect text -> cancel
    BackHandler(enabled = !isSaving) {
        if (activeLayerId != null) {
            activeLayerId = null
        } else {
            onCancel()
        }
    }

    val performSave: () -> Unit = {
        val meta = metadata
        if (!isSaving && meta != null) {
            val saveStartMs = SystemClock.elapsedRealtime()
            isSaving = true
            saveProgress = 0.05f
            saveProgressText = "Memvalidasi video..."
            exoPlayer?.playWhenReady = false

            val snapshotLayers = textLayers.map { it.copyState(it.id) }
            val snapshotCrop = viewportState.computeNormalizedCropRect()
            val snapshotStart = trimStartMs
            val snapshotEnd = trimEndMs
            val snapshotUseAudio = useAudio && meta.hasAudioTrack
            val snapshotEmojis = selectedEmojis.ifEmpty { listOf("🙂") }.take(3)

            scope.launch {
                val saveResult = executeVideoStickerSave(
                    context = context,
                    videoUri = videoUri,
                    packId = packId,
                    repository = repository,
                    videoDurationMs = meta.durationMs,
                    startMs = snapshotStart,
                    endMs = snapshotEnd,
                    useAudio = snapshotUseAudio,
                    crop = NativeCropRect(
                        left = snapshotCrop.left,
                        top = snapshotCrop.top,
                        right = snapshotCrop.right,
                        bottom = snapshotCrop.bottom
                    ),
                    textLayers = snapshotLayers,
                    emojis = snapshotEmojis,
                    saveStartMs = saveStartMs,
                    onProgress = { progress, label ->
                        saveProgress = progress
                        saveProgressText = label
                    }
                )
                isSaving = false
                saveResult.fold(
                    onSuccess = { updatedPack ->
                        onSaved(updatedPack)
                    },
                    onFailure = { err ->
                        Log.e(VIDEO_EDITOR_TAG, "Video sticker save failed: ${err.message}", err)
                        errorDialogTitle = "Gagal Menyimpan Stiker Video"
                        errorDialogMessage = err.localizedMessage
                            ?: "Terjadi kesalahan saat memproses stiker video."
                        exoPlayer?.playWhenReady = true
                    }
                )
            }
        }
    }

    val activeLayer = textLayers.firstOrNull { it.id == activeLayerId }
    val hasAudioTrack = metadata?.hasAudioTrack == true

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF101014),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !isSaving) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                    }
                },
                title = {
                    Text(
                        text = "Video Sticker",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    // Clean Top App Bar audio toggle — NEVER floating over the 1:1 preview!
                    IconButton(
                        onClick = {
                            if (!hasAudioTrack) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Video ini tidak memiliki track audio.")
                                }
                            } else {
                                useAudio = !useAudio
                            }
                        },
                        enabled = !isSaving && metadata != null
                    ) {
                        val iconTint = when {
                            !hasAudioTrack -> Color.White.copy(alpha = 0.35f)
                            useAudio -> MaterialTheme.colorScheme.primary
                            else -> Color.White.copy(alpha = 0.72f)
                        }
                        Icon(
                            imageVector = if (useAudio && hasAudioTrack) {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = if (useAudio && hasAudioTrack) {
                                "Gunakan Audio"
                            } else {
                                "Tanpa Audio"
                            },
                            tint = iconTint
                        )
                    }

                    Button(
                        onClick = performSave,
                        enabled = !isSaving && metadata != null && !isLoadingMetadata,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text("Save", fontWeight = FontWeight.SemiBold)
                    }

                    Box {
                        IconButton(onClick = { showOverflowMenu = true }, enabled = !isSaving) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Menu lainnya")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import Font (.ttf / .otf)") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.FontDownload, contentDescription = null)
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    fontPickerLauncher.launch(
                                        arrayOf(
                                            "font/*",
                                            "application/x-font-ttf",
                                            "application/x-font-otf",
                                            "application/octet-stream"
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                // 1. Shared uncropped 1:1 viewport preview + WYSIWYG text overlay + Drag to delete
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (metadata != null && exoPlayer != null) {
                        SharedCropViewport(
                            viewportState = viewportState,
                            layers = textLayers,
                            selectedLayerId = activeLayerId,
                            onSelectLayer = { activeLayerId = it },
                            onDeleteLayer = { layer ->
                                textLayers.removeAll { it.id == layer.id }
                                if (activeLayerId == layer.id) activeLayerId = null
                            },
                            onDraggingTextChanged = { isDraggingText = it },
                            deleteZoneBottomPadding = 16.dp,
                            modifier = Modifier.fillMaxSize()
                        ) { mediaModifier ->
                            AndroidView(
                                factory = { ctx ->
                                    TextureView(ctx).apply {
                                        isOpaque = false
                                        layoutParams = FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        tag = exoPlayer
                                        exoPlayer.setVideoTextureView(this)
                                    }
                                },
                                update = { view ->
                                    if (view.tag !== exoPlayer) {
                                        (view.tag as? ExoPlayer)?.clearVideoTextureView(view)
                                        view.tag = exoPlayer
                                        exoPlayer.setVideoTextureView(view)
                                    }
                                },
                                onRelease = { view ->
                                    (view.tag as? ExoPlayer)?.clearVideoTextureView(view)
                                    view.tag = null
                                },
                                modifier = mediaModifier
                            )
                        }
                    } else if (isLoadingMetadata) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Memuat video...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    } else {
                        Text(
                            text = "Video tidak tersedia",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }

                // 2. Integrated Filmstrip Video Trimmer (compact <=60s strip; windowed 30s + overview scrubber for >60s up to 30m)
                metadata?.let { meta ->
                    val jumpViewportTo: (Long, Long, Long, Boolean) -> Pair<Long, Long> =
                        { candidateWinStart, baseTrimStart, baseTrimEnd, centerIfDisjoint ->
                            val newWinStart = candidateWinStart.coerceIn(0L, maxWindowStartMs)
                            val newWinEnd = (newWinStart + visibleWindowDurationMs).coerceAtMost(meta.durationMs)
                            windowStartMs = newWinStart

                            val minDur = min(DurationValidator.MIN_TRIM_DURATION_MS, meta.durationMs)
                            val maxDur = min(DurationValidator.MAX_TRIM_DURATION_MS, meta.durationMs)
                            val trimDur = (baseTrimEnd - baseTrimStart).coerceIn(minDur, maxDur)

                            val nextStart: Long
                            val nextEnd: Long
                            when {
                                baseTrimStart >= newWinStart && baseTrimEnd <= newWinEnd -> {
                                    nextStart = baseTrimStart
                                    nextEnd = baseTrimEnd
                                }
                                centerIfDisjoint && (baseTrimEnd <= newWinStart || baseTrimStart >= newWinEnd) -> {
                                    val centered = newWinStart + ((visibleWindowDurationMs - trimDur) / 2L)
                                    nextStart = centered.coerceIn(
                                        newWinStart,
                                        (newWinEnd - trimDur).coerceAtLeast(newWinStart)
                                    )
                                    nextEnd = (nextStart + trimDur).coerceAtMost(newWinEnd)
                                }
                                else -> {
                                    val maxStartInWin = (newWinEnd - trimDur).coerceAtLeast(newWinStart)
                                    nextStart = baseTrimStart.coerceIn(newWinStart, maxStartInWin)
                                    nextEnd = (nextStart + trimDur).coerceAtMost(newWinEnd)
                                }
                            }
                            trimStartMs = nextStart
                            trimEndMs = nextEnd
                            nextStart to nextEnd
                        }

                    Surface(
                        color = Color(0xFF141418),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val startLabel = DurationValidator.formatTimestamp(trimStartMs)
                            val endLabel = DurationValidator.formatTimestamp(trimEndMs)
                            val durLabel = DurationValidator.formatRangeSeconds(trimEndMs - trimStartMs)
                            val audioStatusText = when {
                                !meta.hasAudioTrack -> "No Audio"
                                useAudio -> "Audio ON"
                                else -> "Muted"
                            }
                            val audioStatusColor = if (useAudio && meta.hasAudioTrack) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.White.copy(alpha = 0.55f)
                            }

                            if (isLongVideo) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Trim: $startLabel – $endLabel",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = audioStatusText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = audioStatusColor,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(start = 8.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Range: $durLabel / 10.0s max",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.72f),
                                            maxLines = 1
                                        )
                                        val winEndMs = (clampedWindowStartMs + visibleWindowDurationMs)
                                            .coerceAtMost(meta.durationMs)
                                        Text(
                                            text = "${formatOverviewClock(clampedWindowStartMs)} – ${formatOverviewClock(winEndMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.55f),
                                            maxLines = 1
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Trim: $startLabel – $endLabel ($durLabel / maks 10s)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = audioStatusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = audioStatusColor,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(start = 8.dp)
                                    )
                                }
                            }

                            IntegratedFilmstripTrimmer(
                                videoDurationMs = meta.durationMs,
                                windowStartMs = clampedWindowStartMs,
                                windowDurationMs = visibleWindowDurationMs,
                                trimStartMs = trimStartMs,
                                trimEndMs = trimEndMs,
                                playheadProvider = { currentPlayheadMs },
                                thumbnails = thumbnails,
                                enabled = !isSaving,
                                onDragStart = onTrimGestureStart,
                                onRangeChanged = { newStart, newEnd, scrubTargetMs ->
                                    trimStartMs = newStart
                                    trimEndMs = newEnd
                                    if (scrubTargetMs != null) {
                                        onTrimSeekPreview(scrubTargetMs)
                                    }
                                },
                                onDragEnd = onTrimGestureCommit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .height(64.dp)
                                    .systemGestureExclusion()
                            )

                            if (isLongVideo) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    IconButton(
                                        onClick = {
                                            val (nextStart, nextEnd) = jumpViewportTo(
                                                clampedWindowStartMs - LONG_VIDEO_NUDGE_STEP_MS,
                                                trimStartMs,
                                                trimEndMs,
                                                false
                                            )
                                            onTrimGestureCommit(nextStart, nextEnd)
                                        },
                                        enabled = !isSaving && clampedWindowStartMs > 0L,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                            contentDescription = "Geser 15 detik mundur",
                                            tint = if (clampedWindowStartMs > 0L) {
                                                Color.White.copy(alpha = 0.85f)
                                            } else {
                                                Color.White.copy(alpha = 0.25f)
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }

                                    Text(
                                        text = "00:00",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.55f),
                                        fontSize = 10.sp
                                    )

                                    OverviewJumpScrubber(
                                        videoDurationMs = meta.durationMs,
                                        windowStartMs = clampedWindowStartMs,
                                        windowDurationMs = visibleWindowDurationMs,
                                        trimStartMs = trimStartMs,
                                        trimEndMs = trimEndMs,
                                        playheadProvider = { currentPlayheadMs },
                                        enabled = !isSaving,
                                        onScrubStart = onTrimGestureStart,
                                        onViewportJump = { newWinStart, baseStart, baseEnd, scrubMs ->
                                            val (nextStart, nextEnd) = jumpViewportTo(
                                                newWinStart,
                                                baseStart,
                                                baseEnd,
                                                true
                                            )
                                            if (scrubMs != null) {
                                                onTrimSeekPreview(nextStart)
                                            }
                                            nextStart to nextEnd
                                        },
                                        onScrubEnd = onTrimGestureCommit,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(28.dp)
                                            .padding(horizontal = 6.dp)
                                            .systemGestureExclusion()
                                    )

                                    Text(
                                        text = formatOverviewClock(meta.durationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.55f),
                                        fontSize = 10.sp
                                    )

                                    IconButton(
                                        onClick = {
                                            val (nextStart, nextEnd) = jumpViewportTo(
                                                clampedWindowStartMs + LONG_VIDEO_NUDGE_STEP_MS,
                                                trimStartMs,
                                                trimEndMs,
                                                false
                                            )
                                            onTrimGestureCommit(nextStart, nextEnd)
                                        },
                                        enabled = !isSaving && clampedWindowStartMs < maxWindowStartMs,
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Geser 15 detik maju",
                                            tint = if (clampedWindowStartMs < maxWindowStartMs) {
                                                Color.White.copy(alpha = 0.85f)
                                            } else {
                                                Color.White.copy(alpha = 0.25f)
                                            },
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Bottom contextual bar (collapses cleanly when TextCustomizationPanel is open)
                if (activeLayer == null || isDraggingText) {
                    Surface(
                        color = Color(0xFF101014),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val newLayer = TextLayerState(
                                        text = "Teks",
                                        x = 0.5f,
                                        y = (0.5f + (textLayers.size % 3 - 1) * 0.14f)
                                            .coerceIn(TextLayerState.MIN_POS, TextLayerState.MAX_POS),
                                        fillColor = Color.White,
                                        outlineColor = Color.Black,
                                        strokeWidth512 = 6f
                                    )
                                    textLayers.add(newLayer)
                                    activeLayerId = newLayer.id
                                },
                                enabled = !isSaving && metadata != null,
                                shape = RoundedCornerShape(12.dp)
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
                                        fontSize = 16.sp
                                    )
                                },
                                shape = RoundedCornerShape(10.dp)
                            )

                            if (textLayers.isNotEmpty()) {
                                Spacer(modifier = Modifier.weight(1f))
                                FilterChip(
                                    selected = false,
                                    onClick = { activeLayerId = textLayers.lastOrNull()?.id },
                                    label = { Text("${textLayers.size}") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.TextFields,
                                            contentDescription = "Edit text layers",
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

            // 4. TextCustomizationPanel — auto-collapses while dragging text so Drag to delete never collides!
            TextCustomizationPanel(
                visible = activeLayer != null && !isSaving,
                textLayer = activeLayer,
                isDraggingText = isDraggingText,
                availableFonts = availableFonts,
                onImportFontClick = {
                    fontPickerLauncher.launch(
                        arrayOf(
                            "font/*",
                            "application/x-font-ttf",
                            "application/x-font-otf",
                            "application/octet-stream"
                        )
                    )
                },
                onDeleteLayer = { layer ->
                    textLayers.removeAll { it.id == layer.id }
                    if (activeLayerId == layer.id) activeLayerId = null
                },
                onDismiss = { activeLayerId = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )

            // 5. Saving progress overlay
            if (isSaving) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .pointerInput(Unit) {},
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 8.dp,
                        modifier = Modifier.padding(horizontal = 32.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 24.dp, vertical = 20.dp)
                                .fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Menyimpan Stiker Video",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            LinearWavyProgressIndicator(
                                progress = { saveProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = saveProgressText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // Defensive >30m AlertDialog — exact required copy & actions
    if (showDurationLimitDialog) {
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text("Perhatian", fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.video_max_duration)) },
            confirmButton = {
                Button(onClick = {
                    showDurationLimitDialog = false
                    onPickAnotherVideo()
                }) {
                    Text(stringResource(R.string.pick_another_video))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDurationLimitDialog = false
                    onCancel()
                }) {
                    Text("Tutup")
                }
            }
        )
    }

    // Metadata error dialog
    if (metadataError != null) {
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text("Video Tidak Dapat Dibuka", fontWeight = FontWeight.Bold) },
            text = { Text(metadataError.orEmpty()) },
            confirmButton = {
                Button(onClick = {
                    metadataError = null
                    onPickAnotherVideo()
                }) {
                    Text("Pilih Video Lain")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    metadataError = null
                    onCancel()
                }) {
                    Text("Tutup")
                }
            }
        )
    }

    // Generic save/font error dialog (never silent!)
    if (errorDialogTitle != null && errorDialogMessage != null) {
        AlertDialog(
            onDismissRequest = {
                errorDialogTitle = null
                errorDialogMessage = null
            },
            title = { Text(errorDialogTitle.orEmpty(), fontWeight = FontWeight.Bold) },
            text = { Text(errorDialogMessage.orEmpty()) },
            confirmButton = {
                Button(onClick = {
                    errorDialogTitle = null
                    errorDialogMessage = null
                }) {
                    Text("OK")
                }
            }
        )
    }

    // Compact emoji picker dialog (1..3 emojis for WhatsApp sticker metadata)
    if (showEmojiDialog) {
        StickerEmojiPickerDialog(
            initialSelected = selectedEmojis,
            onDismiss = { showEmojiDialog = false },
            onConfirm = { picked ->
                selectedEmojis = picked.ifEmpty { listOf("🙂") }.take(3)
                showEmojiDialog = false
            }
        )
    }
}

@Composable
private fun IntegratedFilmstripTrimmer(
    videoDurationMs: Long,
    windowStartMs: Long = 0L,
    windowDurationMs: Long = videoDurationMs,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadProvider: () -> Long,
    thumbnails: List<Bitmap>,
    enabled: Boolean,
    onDragStart: () -> Unit,
    onRangeChanged: (newStartMs: Long, newEndMs: Long, scrubTargetMs: Long?) -> Unit,
    onDragEnd: (finalStartMs: Long, finalEndMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val handleIconColor = MaterialTheme.colorScheme.onPrimary

    val handleVisualWidthPx = with(density) { 14.dp.toPx() }
    val handleTouchHalfWidthPx = with(density) { 24.dp.toPx() } // 48.dp touch target!
    val frameStrokePx = with(density) { 2.5.dp.toPx() }
    val cornerRadiusPx = with(density) { 10.dp.toPx() }

    val currentDurationMs by rememberUpdatedState(videoDurationMs)
    val currentWindowStartMs by rememberUpdatedState(windowStartMs)
    val currentWindowDurationMs by rememberUpdatedState(windowDurationMs)
    val currentStartMs by rememberUpdatedState(trimStartMs)
    val currentEndMs by rememberUpdatedState(trimEndMs)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnRangeChanged by rememberUpdatedState(onRangeChanged)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentHaptic by rememberUpdatedState(haptic)
    val thumbnailBitmaps = remember(thumbnails) {
        thumbnails.mapNotNull { bmp ->
            if (!bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                bmp to bmp.asImageBitmap()
            } else {
                null
            }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF1E1E24))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val totalDur = currentDurationMs
                    val widthPx = size.width.toFloat()
                    if (!currentEnabled || totalDur <= 0L || widthPx <= 0f) return@awaitEachGesture

                    val visStart = currentWindowStartMs.coerceIn(0L, (totalDur - 1L).coerceAtLeast(0L))
                    val visDur = currentWindowDurationMs.coerceIn(1L, totalDur)
                    val visEnd = (visStart + visDur).coerceAtMost(totalDur)

                    val startFrac = DurationValidator.fractionForPosition(currentStartMs - visStart, visDur)
                    val endFrac = DurationValidator.fractionForPosition(currentEndMs - visStart, visDur)
                    val startX = startFrac * widthPx
                    val endX = endFrac * widthPx
                    val downX = down.position.x

                    val distLeft = abs(downX - startX)
                    val distRight = abs(downX - endX)
                    val mode = when {
                        distLeft <= handleTouchHalfWidthPx && distRight <= handleTouchHalfWidthPx -> {
                            val mid = (startX + endX) / 2f
                            if (downX <= mid) TrimmerDragMode.LEFT_HANDLE else TrimmerDragMode.RIGHT_HANDLE
                        }
                        distLeft <= handleTouchHalfWidthPx -> TrimmerDragMode.LEFT_HANDLE
                        distRight <= handleTouchHalfWidthPx -> TrimmerDragMode.RIGHT_HANDLE
                        downX in startX..endX -> TrimmerDragMode.SLIDE_WINDOW
                        else -> TrimmerDragMode.NONE
                    }

                    down.consume()

                    var activeStart = currentStartMs
                    var activeEnd = currentEndMs
                    val initialWindowDuration = (activeEnd - activeStart).coerceAtLeast(0L)
                    val slideAnchorStartMs = activeStart
                    var lastSeekClockMs = 0L
                    var hitBoundary = false

                    // If user taps outside the current range, jump the selection smoothly inside the visible window.
                    if (mode == TrimmerDragMode.NONE) {
                        val tapFraction = (downX / widthPx).coerceIn(0f, 1f)
                        val tapCenterMs = visStart + (tapFraction.toDouble() * visDur.toDouble()).toLong()
                        val targetStart = tapCenterMs - (initialWindowDuration / 2L)
                        val jumpedLocal = DurationValidator.slideWindow(
                            deltaMs = (targetStart - visStart) - (activeStart - visStart).coerceAtLeast(0L),
                            currentStartMs = (activeStart - visStart).coerceAtLeast(0L),
                            currentEndMs = (activeStart - visStart + initialWindowDuration).coerceAtLeast(0L),
                            videoDurationMs = visDur
                        )
                        activeStart = visStart + jumpedLocal.startMs
                        activeEnd = (visStart + jumpedLocal.endMs).coerceAtMost(visEnd)
                        currentOnDragStart()
                        currentOnRangeChanged(activeStart, activeEnd, activeStart)
                        currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                event.changes.forEach { it.consume() }
                                if (pressed.isEmpty()) break
                            }
                        } finally {
                            currentOnDragEnd(activeStart, activeEnd)
                        }
                        return@awaitEachGesture
                    }

                    currentOnDragStart()
                    currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val activePointer = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break

                            val isUp = !activePointer.pressed
                            val pointerX = activePointer.position.x.coerceIn(0f, widthPx)
                            val deltaX = pointerX - downX
                            val pointerMs = visStart + ((pointerX / widthPx).toDouble() * visDur.toDouble()).toLong()

                            val nextRange: DurationValidator.TrimRange
                            val scrubTargetMs: Long

                            when (mode) {
                                TrimmerDragMode.LEFT_HANDLE -> {
                                    nextRange = DurationValidator.dragLeftHandle(
                                        newStartMs = pointerMs.coerceAtLeast(visStart),
                                        currentEndMs = activeEnd,
                                        videoDurationMs = totalDur
                                    )
                                    scrubTargetMs = nextRange.startMs
                                }
                                TrimmerDragMode.RIGHT_HANDLE -> {
                                    nextRange = DurationValidator.dragRightHandle(
                                        currentStartMs = activeStart,
                                        newEndMs = pointerMs.coerceAtMost(visEnd),
                                        videoDurationMs = totalDur
                                    )
                                    scrubTargetMs = nextRange.endMs
                                }
                                TrimmerDragMode.SLIDE_WINDOW -> {
                                    val deltaMs = ((deltaX / widthPx).toDouble() * visDur.toDouble()).toLong()
                                    val localSlide = DurationValidator.slideWindow(
                                        deltaMs = deltaMs,
                                        currentStartMs = (slideAnchorStartMs - visStart).coerceAtLeast(0L),
                                        currentEndMs = (slideAnchorStartMs - visStart + initialWindowDuration)
                                            .coerceAtLeast(0L),
                                        videoDurationMs = visDur
                                    )
                                    nextRange = DurationValidator.TrimRange(
                                        startMs = visStart + localSlide.startMs,
                                        endMs = (visStart + localSlide.endMs).coerceAtMost(visEnd)
                                    )
                                    scrubTargetMs = nextRange.startMs
                                }
                                TrimmerDragMode.NONE -> {
                                    nextRange = DurationValidator.TrimRange(activeStart, activeEnd)
                                    scrubTargetMs = activeStart
                                }
                            }

                            val nowBoundary = nextRange.durationMs == DurationValidator.MIN_TRIM_DURATION_MS ||
                                nextRange.durationMs == min(DurationValidator.MAX_TRIM_DURATION_MS, totalDur) ||
                                nextRange.startMs == visStart ||
                                nextRange.endMs == visEnd
                            if (nowBoundary && !hitBoundary) {
                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            hitBoundary = nowBoundary

                            activeStart = nextRange.startMs
                            activeEnd = nextRange.endMs

                            val nowMs = System.currentTimeMillis()
                            val throttledScrubMs = if (nowMs - lastSeekClockMs >= SCRUB_THROTTLE_MS || isUp) {
                                lastSeekClockMs = nowMs
                                scrubTargetMs
                            } else {
                                null
                            }
                            currentOnRangeChanged(activeStart, activeEnd, throttledScrubMs)

                            activePointer.consume()
                            if (isUp) break
                        }
                    } finally {
                        currentOnDragEnd(activeStart, activeEnd)
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val visStart = windowStartMs.coerceIn(0L, (videoDurationMs - 1L).coerceAtLeast(0L))
            val visDur = windowDurationMs.coerceIn(1L, videoDurationMs.coerceAtLeast(1L))

            // 1. Filmstrip frames (center-cropped per cell so aspect ratio never squishes)
            if (thumbnailBitmaps.isNotEmpty()) {
                val cellW = w / thumbnailBitmaps.size.toFloat()
                thumbnailBitmaps.forEachIndexed { idx, (bmp, imageBmp) ->
                    if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return@forEachIndexed
                    val targetRatio = cellW / h
                    val srcRatio = bmp.width.toFloat() / bmp.height.toFloat()
                    val srcOffset: IntOffset
                    val srcSize: IntSize
                    if (srcRatio > targetRatio) {
                        val cropW = max(1, (bmp.height * targetRatio).roundToInt())
                        val left = ((bmp.width - cropW) / 2).coerceAtLeast(0)
                        srcOffset = IntOffset(left, 0)
                        srcSize = IntSize(cropW, bmp.height)
                    } else {
                        val cropH = max(1, (bmp.width / targetRatio).roundToInt())
                        val top = ((bmp.height - cropH) / 2).coerceAtLeast(0)
                        srcOffset = IntOffset(0, top)
                        srcSize = IntSize(bmp.width, cropH)
                    }
                    val dstLeft = (idx * cellW).roundToInt()
                    val dstRight = ((idx + 1) * cellW).roundToInt()
                    drawImage(
                        image = imageBmp,
                        srcOffset = srcOffset,
                        srcSize = srcSize,
                        dstOffset = IntOffset(dstLeft, 0),
                        dstSize = IntSize((dstRight - dstLeft + 1).coerceAtLeast(1), h.roundToInt())
                    )
                }
            }

            val startX = DurationValidator.fractionForPosition(trimStartMs - visStart, visDur) * w
            val endX = (DurationValidator.fractionForPosition(trimEndMs - visStart, visDur) * w)
                .coerceAtLeast(startX)

            // 2. Dark translucent scrim outside selected range [startX, endX]
            if (startX > 0f) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.68f),
                    topLeft = Offset.Zero,
                    size = Size(startX, h)
                )
            }
            if (endX < w) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.68f),
                    topLeft = Offset(endX, 0f),
                    size = Size(w - endX, h)
                )
            }

            // 3. Active window top & bottom border
            val selW = (endX - startX).coerceAtLeast(2f)
            drawRect(
                color = primaryColor,
                topLeft = Offset(startX, frameStrokePx / 2f),
                size = Size(selW, h - frameStrokePx),
                style = Stroke(width = frameStrokePx)
            )

            // 4. Real-time playhead bar (read deferred strictly to Draw phase)
            val playheadX = (DurationValidator.fractionForPosition(playheadProvider() - visStart, visDur) * w)
                .coerceIn(startX, endX)
            drawLine(
                color = Color.Black.copy(alpha = 0.55f),
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, h),
                strokeWidth = 5.dp.toPx()
            )
            drawLine(
                color = Color.White,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, h),
                strokeWidth = 2.5.dp.toPx()
            )

            // 5. Left & right tactile drag handles (visual pill + grip line)
            drawHandle(
                centerX = startX.coerceIn(handleVisualWidthPx / 2f, w - handleVisualWidthPx / 2f),
                height = h,
                width = handleVisualWidthPx,
                cornerRadius = cornerRadiusPx,
                handleColor = primaryColor,
                gripColor = handleIconColor
            )
            drawHandle(
                centerX = endX.coerceIn(handleVisualWidthPx / 2f, w - handleVisualWidthPx / 2f),
                height = h,
                width = handleVisualWidthPx,
                cornerRadius = cornerRadiusPx,
                handleColor = primaryColor,
                gripColor = handleIconColor
            )
        }
    }
}

@Composable
private fun OverviewJumpScrubber(
    videoDurationMs: Long,
    windowStartMs: Long,
    windowDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadProvider: () -> Long,
    enabled: Boolean,
    onScrubStart: () -> Unit,
    onViewportJump: (
        newWindowStartMs: Long,
        baseTrimStartMs: Long,
        baseTrimEndMs: Long,
        scrubTriggerMs: Long?
    ) -> Pair<Long, Long>,
    onScrubEnd: (finalStartMs: Long, finalEndMs: Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val haptic = LocalHapticFeedback.current

    val currentDurationMs by rememberUpdatedState(videoDurationMs)
    val currentWindowDurationMs by rememberUpdatedState(windowDurationMs)
    val currentTrimStartMs by rememberUpdatedState(trimStartMs)
    val currentTrimEndMs by rememberUpdatedState(trimEndMs)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnViewportJump by rememberUpdatedState(onViewportJump)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentHaptic by rememberUpdatedState(haptic)

    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val totalDur = currentDurationMs
                val widthPx = size.width.toFloat()
                if (!currentEnabled || totalDur <= 0L || widthPx <= 0f) return@awaitEachGesture

                val winDur = currentWindowDurationMs.coerceIn(1L, totalDur)
                val maxWinStart = (totalDur - winDur).coerceAtLeast(0L)
                var activeStart = currentTrimStartMs
                var activeEnd = currentTrimEndMs
                var lastSeekClockMs = 0L

                fun applyPointerX(pointerX: Float, forceSeek: Boolean) {
                    val frac = (pointerX / widthPx).coerceIn(0f, 1f)
                    val targetCenterMs = (frac.toDouble() * totalDur.toDouble()).toLong()
                    val candidateWinStart = (targetCenterMs - winDur / 2L).coerceIn(0L, maxWinStart)
                    val nowMs = System.currentTimeMillis()
                    val scrubTrigger = if (forceSeek || nowMs - lastSeekClockMs >= SCRUB_THROTTLE_MS) {
                        lastSeekClockMs = nowMs
                        targetCenterMs
                    } else {
                        null
                    }
                    val updated = currentOnViewportJump(candidateWinStart, activeStart, activeEnd, scrubTrigger)
                    activeStart = updated.first
                    activeEnd = updated.second
                }

                down.consume()
                currentOnScrubStart()
                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyPointerX(down.position.x, forceSeek = true)

                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id }
                            ?: event.changes.firstOrNull()
                            ?: break
                        val isUp = !pointer.pressed
                        applyPointerX(pointer.position.x, forceSeek = isUp)
                        pointer.consume()
                        if (isUp) break
                    }
                } finally {
                    currentOnScrubEnd(activeStart, activeEnd)
                }
            }
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f || videoDurationMs <= 0L) return@Canvas

            val trackH = 8.dp.toPx().coerceAtMost(h)
            val trackTop = (h - trackH) / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            // Base full-video track
            drawRoundRect(
                color = Color(0xFF2B2B36),
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = corner
            )

            // Subtle quarter guide ticks for long videos
            for (i in 1..3) {
                val tx = w * (i / 4f)
                drawLine(
                    color = Color.White.copy(alpha = 0.16f),
                    start = Offset(tx, trackTop + 1.dp.toPx()),
                    end = Offset(tx, trackTop + trackH - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Trim range pill
            val trimStartX = DurationValidator.fractionForPosition(trimStartMs, videoDurationMs) * w
            val trimEndX = DurationValidator.fractionForPosition(trimEndMs, videoDurationMs) * w
            val minTrimW = 6.dp.toPx().coerceAtMost(w)
            val trimW = (trimEndX - trimStartX).coerceAtLeast(minTrimW)
            val trimLeft = trimStartX.coerceIn(0f, (w - trimW).coerceAtLeast(0f))
            drawRoundRect(
                color = primaryColor.copy(alpha = 0.92f),
                topLeft = Offset(trimLeft, trackTop),
                size = Size(trimW, trackH),
                cornerRadius = corner
            )

            // Active 30s viewport indicator rectangle
            val vpStartX = DurationValidator.fractionForPosition(windowStartMs, videoDurationMs) * w
            val vpEndX = DurationValidator.fractionForPosition(
                (windowStartMs + windowDurationMs).coerceAtMost(videoDurationMs),
                videoDurationMs
            ) * w
            val minVpW = 18.dp.toPx().coerceAtMost(w)
            val vpW = (vpEndX - vpStartX).coerceAtLeast(minVpW)
            val vpLeft = vpStartX.coerceIn(0f, (w - vpW).coerceAtLeast(0f))
            val vpH = (trackH + 8.dp.toPx()).coerceAtMost(h)
            val vpTop = (h - vpH) / 2f
            val vpCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            drawRoundRect(
                color = Color.White.copy(alpha = 0.18f),
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.78f),
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Real-time playhead marker (read deferred to Draw phase)
            val phX = DurationValidator.fractionForPosition(playheadProvider(), videoDurationMs) * w
            drawLine(
                color = Color.White,
                start = Offset(phX, vpTop + 2.dp.toPx()),
                end = Offset(phX, vpTop + vpH - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

private fun formatOverviewClock(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHandle(
    centerX: Float,
    height: Float,
    width: Float,
    cornerRadius: Float,
    handleColor: Color,
    gripColor: Color
) {
    val left = centerX - width / 2f
    drawRoundRect(
        color = handleColor,
        topLeft = Offset(left, 0f),
        size = Size(width, height),
        cornerRadius = CornerRadius(cornerRadius, cornerRadius)
    )
    drawLine(
        color = gripColor.copy(alpha = 0.85f),
        start = Offset(centerX, height * 0.28f),
        end = Offset(centerX, height * 0.72f),
        strokeWidth = 2.dp.toPx()
    )
}

@Composable
private fun StickerEmojiPickerDialog(
    initialSelected: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val picked = remember { mutableStateListOf<String>().apply { addAll(initialSelected.take(3)) } }
    var customInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Emoji (1–3)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Terpilih: ${picked.ifEmpty { listOf("🙂") }.joinToString(" ")}",
                    style = MaterialTheme.typography.bodyLarge
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(6),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(CURATED_STICKER_EMOJIS, key = { it }, contentType = { "emoji_cell" }) { emoji ->
                        val isSelected = emoji in picked
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        Color.Transparent
                                    }
                                )
                                .clickable {
                                    if (isSelected) {
                                        picked.remove(emoji)
                                    } else if (picked.size < 3) {
                                        picked.add(emoji)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(text = emoji, fontSize = 22.sp)
                        }
                    }
                }
                OutlinedTextField(
                    value = customInput,
                    onValueChange = { customInput = it.take(8) },
                    label = { Text("Atau ketik emoji custom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val finalList = if (customInput.isNotBlank()) {
                    (picked + customInput.trim()).distinct().take(3)
                } else {
                    picked.toList()
                }
                onConfirm(finalList.ifEmpty { listOf("🙂") })
            }) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

private fun resolveDocumentDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0) cursor.getString(col) else null
            } else {
                null
            }
        } ?: uri.lastPathSegment
    } catch (e: Exception) {
        Log.w(VIDEO_EDITOR_TAG, "Failed to resolve display name for $uri: ${e.message}")
        uri.lastPathSegment
    }
}

private suspend fun executeVideoStickerSave(
    context: Context,
    videoUri: Uri,
    packId: String,
    repository: StickerRepository,
    videoDurationMs: Long,
    startMs: Long,
    endMs: Long,
    useAudio: Boolean,
    crop: NativeCropRect,
    textLayers: List<TextLayerState>,
    emojis: List<String>,
    saveStartMs: Long = SystemClock.elapsedRealtime(),
    onProgress: (Float, String) -> Unit
): Result<StickerPack> = withContext(Dispatchers.IO) {
    if (!StickerCoreBridge.isNativeLoaded()) {
        return@withContext Result.failure(
            IllegalStateException(
                "Engine media native tidak tersedia: ${StickerCoreBridge.loadError() ?: "libsticker_core.so gagal dimuat"}"
            )
        )
    }

    val clampedStartMs = startMs.coerceAtLeast(0L)
    val clampedEndMs = endMs
        .coerceAtMost(clampedStartMs + DurationValidator.MAX_TRIM_DURATION_MS)
        .coerceAtMost(videoDurationMs)

    val trimValidation = StickerCoreBridge.validateTrimRange(clampedStartMs, clampedEndMs, videoDurationMs)
    if (!trimValidation.ok) {
        return@withContext Result.failure(
            IllegalArgumentException(trimValidation.errorMessage ?: "Rentang trim video tidak valid.")
        )
    }

    val stickerId = UUID.randomUUID().toString()
    val workDir = File(context.cacheDir, "video_export_$stickerId")
    val framesDir = File(workDir, "frames")
    val overlayFile = File(workDir, "overlay.png")

    var outStickerFile: File? = null
    var outAudioFile: File? = null
    var createdTrayPath: String? = null

    fun cleanupPartial() {
        outStickerFile?.takeIf { it.exists() }?.delete()
        outAudioFile?.takeIf { it.exists() }?.delete()
        createdTrayPath?.let { p -> File(p).takeIf { it.exists() }?.delete() }
    }

    try {
        if (!workDir.mkdirs() && !workDir.exists()) {
            throw IllegalStateException("Gagal membuat folder kerja sementara.")
        }

        // 1. Extract upright downsampled frames directly from content:// URI (zero full-file copy!)
        onProgress(0.10f, "Mengekstrak frame animasi...")
        val extracted = VideoThumbnailExtractor.extractFramesForExport(
            context = context,
            uri = videoUri,
            startMs = clampedStartMs,
            endMs = clampedEndMs,
            outDir = framesDir,
            onProgress = { frac ->
                onProgress(0.10f + frac * 0.45f, "Mengekstrak frame ${(frac * 100).roundToInt()}%...")
            }
        ).getOrThrow()

        // 3. Render transparent 512x512 text overlay PNG (100% WYSIWYG parity!)
        val overlayPath: String? = if (textLayers.isNotEmpty()) {
            onProgress(0.58f, "Merender layer teks...")
            val overlayResult = StickerTextRenderer.renderLayersOverlayPng(
                context = context,
                layers = textLayers,
                size = TextLayerState.REFERENCE_CANVAS_SIZE_PX.toInt(),
                outPngPath = overlayFile.absolutePath
            )
            overlayResult.getOrThrow().absolutePath
        } else {
            null
        }

        // 4. Encode REAL Animated WebP < 500 KB via Rust core (with post-write self-verification)
        onProgress(0.65f, "Membuat stiker WebP animasi...")
        val stickerFile = repository.allocateStickerFile(packId, stickerId)
        outStickerFile = stickerFile

        val animResult = StickerCoreBridge.processAnimatedStickerFromFrames(
            frameDir = extracted.frameDir.absolutePath,
            frameDurationsMs = extracted.durationsMs,
            crop = crop,
            overlayPngPath = overlayPath,
            maxBytes = 500 * 1024,
            outputPath = stickerFile.absolutePath
        )
        if (!animResult.ok || animResult.data == null) {
            throw IllegalStateException(
                animResult.errorMessage ?: "Gagal membuat stiker WebP animasi (${animResult.errorCode})."
            )
        }

        // 5. Optional Sound Sticker sidecar extraction & validation (NEVER fake audioPath = outStickerPath!)
        var validAudioPath: String? = null
        var audioDurationMs = 0L
        if (useAudio) {
            onProgress(0.82f, "Mengekstrak audio stiker...")
            val audioFile = repository.allocateAudioFile(packId, stickerId, "m4a")
            outAudioFile = audioFile
            val trimAudioResult = StickerAudioProcessor.extractTrimmedAudio(
                context = context,
                uri = videoUri,
                outFile = audioFile,
                startMs = clampedStartMs,
                endMs = clampedEndMs
            ).getOrThrow()

            val nativeAudioCheck = StickerCoreBridge.validateSoundFile(audioFile.absolutePath)
            if (!nativeAudioCheck.ok) {
                throw IllegalStateException(
                    nativeAudioCheck.errorMessage
                        ?: "File audio hasil trim tidak memenuhi syarat WhatsApp (${nativeAudioCheck.errorCode})."
                )
            }
            validAudioPath = trimAudioResult.file.absolutePath
            audioDurationMs = trimAudioResult.durationMs
            Log.d(
                VIDEO_EDITOR_TAG,
                "Saved sound sidecar: ${trimAudioResult.byteSize} B, ${audioDurationMs}ms, edts=${trimAudioResult.hasEditList}"
            )
        }

        // 6. Generate 96x96 < 50 KB tray icon if pack has no valid pack-scoped tray icon yet
        val currentPack = repository.getPackById(packId)
            ?: throw NoSuchElementException("Pack stiker tidak ditemukan.")
        val packDirPrefix = repository.getPackDir(packId).canonicalPath + File.separator
        val existingTrayValid = currentPack.trayImageFile.isNotBlank() &&
            File(currentPack.trayImageFile).let { f ->
                f.exists() && f.length() > 0L &&
                    runCatching { f.canonicalPath.startsWith(packDirPrefix) }.getOrDefault(false)
            }

        val trayPathToSave: String? = if (!existingTrayValid) {
            onProgress(0.92f, "Membuat ikon tray pack...")
            val trayTarget = repository.getTrayFilePath(packId, "webp")
            var trayRes = StickerCoreBridge.processTrayIcon(
                inputPath = stickerFile.absolutePath,
                outputPath = trayTarget,
                crop = null,
                maxBytes = 50 * 1024
            )
            if (!trayRes.ok && extracted.firstFrameFile != null) {
                Log.w(
                    VIDEO_EDITOR_TAG,
                    "Tray from animated WebP failed (${trayRes.errorMessage}); falling back to first frame + crop."
                )
                trayRes = StickerCoreBridge.processTrayIcon(
                    inputPath = extracted.firstFrameFile.absolutePath,
                    outputPath = trayTarget,
                    crop = crop,
                    maxBytes = 50 * 1024
                )
            }
            if (!trayRes.ok) {
                throw IllegalStateException(
                    trayRes.errorMessage ?: "Gagal membuat ikon tray pack (${trayRes.errorCode})."
                )
            }
            createdTrayPath = trayTarget
            trayTarget
        } else {
            null
        }

        // 7. Atomically commit sticker item into repository
        onProgress(0.97f, "Menyimpan ke pack...")
        val item = StickerItem(
            id = stickerId,
            filePath = stickerFile.absolutePath,
            emojis = emojis,
            isAnimated = true,
            audioPath = validAudioPath,
            audioDurationMs = audioDurationMs,
            hasAudio = validAudioPath != null
        )
        val updatedPack = repository.addStickerToPack(packId, item, trayPathToSave).getOrThrow()
        val totalSaveMs = SystemClock.elapsedRealtime() - saveStartMs
        Log.i(
            "StickerMePerf",
            "totalSaveMs=$totalSaveMs frames=${extracted.frameCount} webpBytes=${stickerFile.length()} audio=${validAudioPath != null}"
        )
        onProgress(1f, "Selesai!")
        Result.success(updatedPack)
    } catch (e: SecurityException) {
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave permission denied: ${e.message}", e)
        Result.failure(
            SecurityException(
                "Izin akses video telah berakhir. Silakan pilih ulang video dari galeri.",
                e
            )
        )
    } catch (e: IOException) {
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave IO error: ${e.message}", e)
        Result.failure(
            IOException(
                "Gagal membaca video sumber atau ruang penyimpanan penuh. Silakan coba lagi.",
                e
            )
        )
    } catch (e: Exception) {
        // Delete partial artifacts so zero corrupt/orphan files remain!
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave failed: ${e.message}", e)
        Result.failure(e)
    } finally {
        workDir.deleteRecursively()
    }
}
