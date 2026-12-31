package com.example.stickerme.ui.editor

import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import com.example.stickerme.engine.StickerAudioPlayer
import com.example.stickerme.engine.StickerAudioProcessor
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.engine.VideoMetadata
import com.example.stickerme.engine.VideoThumbnailExtractor
import com.example.stickerme.native.NativeCropRect
import com.example.stickerme.native.StickerCoreBridge
import com.example.stickerme.ui.editor.shared.AudioClipState
import com.example.stickerme.ui.editor.shared.AudioTrimmerBar
import com.example.stickerme.ui.editor.shared.AudioTrimmerLabels
import com.example.stickerme.ui.editor.shared.EditorToolId
import com.example.stickerme.ui.editor.shared.EditorToolItem
import com.example.stickerme.ui.editor.shared.EditorToolsDock
import com.example.stickerme.ui.editor.shared.SharedCropViewport
import com.example.stickerme.ui.editor.shared.rememberCropViewportState
import com.example.stickerme.utils.DurationValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
private const val AUDIO_WAVEFORM_BUCKETS = 48
private const val MAX_STICKER_EMOJIS = 3
private const val DEFAULT_STICKER_EMOJI = "🙂"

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

private enum class VideoAudioMode {
    ORIGINAL,
    NONE,
    CUSTOM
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

    // Modular dock & video trim state
    var activeTool by remember(videoUri) { mutableStateOf<EditorToolId?>(EditorToolId.TRIM) }
    var trimStartMs by remember(videoUri) { mutableLongStateOf(0L) }
    var trimEndMs by remember(videoUri) { mutableLongStateOf(0L) }
    var windowStartMs by remember(videoUri) { mutableLongStateOf(0L) }
    var isTrimming by remember(videoUri) { mutableStateOf(false) }
    var currentPlayheadMs by remember(videoUri) { mutableLongStateOf(0L) }

    // Audio routing & custom audio state (<= 30m source, <= 10s trim)
    var audioMode by remember(videoUri) { mutableStateOf(VideoAudioMode.NONE) }
    var customAudioClip by remember(videoUri) { mutableStateOf<AudioClipState?>(null) }
    var customAudioWindowStartMs by remember(videoUri) { mutableLongStateOf(0L) }
    var customAudioPlayheadMs by remember(videoUri) { mutableLongStateOf(0L) }
    var isCustomAudioPlaying by remember(videoUri) { mutableStateOf(false) }
    var isCustomAudioDragging by remember(videoUri) { mutableStateOf(false) }
    val customAudioPlayer = remember(videoUri) { StickerAudioPlayer(context) }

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
    var selectedEmojis by remember { mutableStateOf(listOf(DEFAULT_STICKER_EMOJI)) }
    var showEmojiDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    // Save & error state
    var isSaving by remember { mutableStateOf(false) }
    var saveProgressText by remember { mutableStateOf("") }
    var saveProgress by remember { mutableFloatStateOf(0f) }
    var errorDialogTitle by remember { mutableStateOf<String?>(null) }
    var errorDialogMessage by remember { mutableStateOf<String?>(null) }

    // Helper to stop custom audio preview cleanly whenever routing changes or user interacts.
    val stopCustomAudioPreview: () -> Unit = {
        customAudioPlayer.stop()
        isCustomAudioPlaying = false
    }

    // Surface any StickerAudioPlayer playback errors via snackbar.
    LaunchedEffect(customAudioPlayer) {
        customAudioPlayer.lastError.collect { err ->
            if (!err.isNullOrBlank()) {
                snackbarHostState.showSnackbar(err)
            }
        }
    }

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
                    audioMode = if (meta.hasAudioTrack) {
                        VideoAudioMode.ORIGINAL
                    } else {
                        VideoAudioMode.NONE
                    }
                    viewportState.setMediaSize(meta.orientedWidth, meta.orientedHeight)
                }
            },
            onFailure = { err ->
                Log.e(VIDEO_EDITOR_TAG, "Metadata load failed: ${err.message}", err)
                metadataError = err.localizedMessage ?: context.getString(R.string.video_read_error)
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

    // Custom audio waveform extraction (debounced on window jumps when > 60s).
    val customAudioUri = customAudioClip?.uri
    val customAudioDurationMs = customAudioClip?.sourceDurationMs ?: 0L
    val isLongAudio = customAudioDurationMs > SHORT_VIDEO_THRESHOLD_MS
    val visibleAudioWindowDurationMs = if (isLongAudio) LONG_VIDEO_WINDOW_MS else customAudioDurationMs
    val maxAudioWindowStartMs = (customAudioDurationMs - visibleAudioWindowDurationMs).coerceAtLeast(0L)
    val clampedAudioWindowStartMs = customAudioWindowStartMs.coerceIn(0L, maxAudioWindowStartMs)
    val bucketedAudioWindowStartMs = if (isLongAudio) {
        val rawBucket = ((clampedAudioWindowStartMs + THUMBNAIL_BUCKET_MS / 2L) / THUMBNAIL_BUCKET_MS) *
            THUMBNAIL_BUCKET_MS
        rawBucket.coerceIn(0L, maxAudioWindowStartMs)
    } else {
        0L
    }

    LaunchedEffect(customAudioUri, customAudioDurationMs, bucketedAudioWindowStartMs) {
        val targetUri = customAudioUri ?: return@LaunchedEffect
        if (customAudioDurationMs <= 0L) return@LaunchedEffect
        val existing = customAudioClip
        if (existing != null && existing.uri == targetUri && existing.waveform.isNotEmpty() && isLongAudio) {
            delay(THUMBNAIL_DEBOUNCE_MS)
        }
        val winStart = bucketedAudioWindowStartMs
        val winEnd = if (isLongAudio) {
            (winStart + LONG_VIDEO_WINDOW_MS).coerceAtMost(customAudioDurationMs)
        } else {
            customAudioDurationMs
        }
        val bars = StickerAudioProcessor.extractWaveformAmplitudes(
            context = context,
            uri = targetUri,
            windowStartMs = winStart,
            windowEndMs = winEnd,
            bucketCount = AUDIO_WAVEFORM_BUCKETS
        )
        val latest = customAudioClip
        if (latest != null && latest.uri == targetUri) {
            customAudioClip = latest.copy(waveform = bars, isLoading = false, errorMessage = null)
        }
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
                    val detail = error.localizedMessage ?: error.errorCodeName
                    val msg = context.getString(R.string.video_preview_failed, detail)
                    Log.e(VIDEO_EDITOR_TAG, msg, error)
                    scope.launch {
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            })
        }
    }

    // Strict playback audio routing: never play video audio and custom audio simultaneously.
    LaunchedEffect(exoPlayer, audioMode, metadata?.hasAudioTrack) {
        val hasAudio = metadata?.hasAudioTrack == true
        when (audioMode) {
            VideoAudioMode.ORIGINAL -> {
                exoPlayer?.volume = if (hasAudio) 1f else 0f
                stopCustomAudioPreview()
            }
            VideoAudioMode.NONE -> {
                exoPlayer?.volume = 0f
                stopCustomAudioPreview()
            }
            VideoAudioMode.CUSTOM -> {
                exoPlayer?.volume = 0f
            }
        }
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

    // Smooth custom audio playhead polling (read strictly inside AudioTrimmerBar Canvas draw scope).
    LaunchedEffect(customAudioPlayer, isCustomAudioPlaying, isCustomAudioDragging) {
        if (!isCustomAudioPlaying || isCustomAudioDragging) return@LaunchedEffect
        while (true) {
            customAudioPlayheadMs = customAudioPlayer.currentPositionMs()
            delay(33L)
        }
    }

    // Pause on background / stop, resume cleanly on foreground, release both players on dispose.
    DisposableEffect(lifecycleOwner, exoPlayer, customAudioPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            val player = exoPlayer
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    player?.playWhenReady = false
                    stopCustomAudioPreview()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!isTrimming && !isSaving && !showDurationLimitDialog && metadataError == null) {
                        player?.playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer?.release()
            customAudioPlayer.release()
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

    // Custom audio document picker (<= 30m source, zero-copy URI inspection via MediaExtractor).
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        stopCustomAudioPreview()
        scope.launch {
            val inspectResult = withContext(Dispatchers.IO) {
                StickerAudioProcessor.inspectAudioMetadata(context, uri)
            }
            inspectResult.fold(
                onSuccess = { audioMeta ->
                    when (DurationValidator.validateAudioDuration(audioMeta.durationMs)) {
                        DurationValidator.ValidationResult.TooLong -> {
                            errorDialogTitle = context.getString(R.string.warning)
                            errorDialogMessage = context.getString(R.string.audio_max_duration)
                        }
                        DurationValidator.ValidationResult.TooShort -> {
                            errorDialogTitle = context.getString(R.string.warning)
                            errorDialogMessage = context.getString(R.string.audio_min_duration)
                        }
                        DurationValidator.ValidationResult.InvalidDuration -> {
                            errorDialogTitle = context.getString(R.string.error)
                            errorDialogMessage = context.getString(R.string.audio_invalid_duration)
                        }
                        DurationValidator.ValidationResult.Valid -> {
                            val targetClipLen = (trimEndMs - trimStartMs).coerceIn(
                                DurationValidator.MIN_TRIM_DURATION_MS,
                                DurationValidator.MAX_TRIM_DURATION_MS
                            )
                            val initEndMs = min(audioMeta.durationMs, targetClipLen)
                            val displayName = audioMeta.displayName?.takeIf { it.isNotBlank() }
                                ?: context.getString(R.string.audio_attached_label)
                            customAudioWindowStartMs = 0L
                            customAudioPlayheadMs = 0L
                            customAudioClip = AudioClipState(
                                uri = uri,
                                displayName = displayName,
                                sourceDurationMs = audioMeta.durationMs,
                                trimStartMs = 0L,
                                trimEndMs = initEndMs,
                                waveform = FloatArray(0),
                                isLoading = true
                            )
                            audioMode = VideoAudioMode.CUSTOM
                        }
                    }
                },
                onFailure = { err ->
                    Log.e(VIDEO_EDITOR_TAG, "Audio inspection failed: ${err.message}", err)
                    errorDialogTitle = context.getString(R.string.error)
                    errorDialogMessage = err.localizedMessage ?: context.getString(R.string.audio_read_error)
                }
            )
        }
    }

    val launchAudioPicker: () -> Unit = {
        try {
            audioPickerLauncher.launch(arrayOf("audio/*"))
        } catch (e: ActivityNotFoundException) {
            Log.e(VIDEO_EDITOR_TAG, "Audio picker unavailable: ${e.message}", e)
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.audio_picker_unavailable))
            }
        }
    }

    // Font import launcher (.ttf / .otf validated & stored atomically via repository.saveImportedFont)
    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { fontUri: Uri? ->
        if (fontUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val displayName = resolveDocumentDisplayName(context, fontUri)
                        ?.substringAfterLast('/')
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: return@withContext Result.failure<File>(
                            IllegalArgumentException(context.getString(R.string.font_name_unreadable))
                        )
                    if (!StickerRepository.isSupportedFontExtension(displayName)) {
                        return@withContext Result.failure<File>(
                            IllegalArgumentException(context.getString(R.string.font_invalid_message))
                        )
                    }
                    val stream = context.contentResolver.openInputStream(fontUri)
                        ?: return@withContext Result.failure<File>(
                            IllegalStateException(context.getString(R.string.font_open_failed))
                        )
                    stream.use { input ->
                        repository.saveImportedFont(displayName, input)
                    }.recoverCatching { err ->
                        if (err is IllegalArgumentException) {
                            throw IllegalArgumentException(
                                context.getString(R.string.font_invalid_message),
                                err
                            )
                        }
                        throw err
                    }
                } catch (e: CancellationException) {
                    throw e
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
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.text_font_imported, savedFont.name)
                    )
                },
                onFailure = { err ->
                    errorDialogTitle = context.getString(R.string.text_font_import_failed)
                    errorDialogMessage = err.localizedMessage
                        ?: context.getString(R.string.font_invalid_message)
                }
            )
        }
    }

    val launchFontPicker: () -> Unit = {
        try {
            fontPickerLauncher.launch(
                arrayOf(
                    "font/*",
                    "application/x-font-ttf",
                    "application/x-font-otf",
                    "application/octet-stream"
                )
            )
        } catch (e: ActivityNotFoundException) {
            Log.e(VIDEO_EDITOR_TAG, "Font picker unavailable: ${e.message}", e)
            errorDialogTitle = context.getString(R.string.font_picker_unavailable_title)
            errorDialogMessage = context.getString(R.string.font_picker_unavailable_message)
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

    val deleteLayerWithUndo: (TextLayerState) -> Unit = { layer ->
        val removeIndex = textLayers.indexOfFirst { it.id == layer.id }
        if (removeIndex >= 0) {
            val snapshot = layer.copyState(newId = layer.id)
            textLayers.removeAt(removeIndex)
            if (activeLayerId == layer.id) activeLayerId = null
            isDraggingText = false
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val action = snackbarHostState.showSnackbar(
                    message = context.getString(R.string.text_layer_deleted),
                    actionLabel = context.getString(R.string.undo),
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

    val performSave: () -> Unit = {
        val meta = metadata
        if (!isSaving && meta != null) {
            val saveStartMs = SystemClock.elapsedRealtime()
            isSaving = true
            saveProgress = 0.05f
            saveProgressText = context.getString(R.string.editor_progress_validating_video)
            exoPlayer?.playWhenReady = false
            stopCustomAudioPreview()

            val snapshotLayers = textLayers
                .filter { it.text.isNotBlank() }
                .map { it.copyState(it.id) }
            val snapshotCrop = viewportState.computeNormalizedCropRect()
            val snapshotStart = trimStartMs
            val snapshotEnd = trimEndMs
            val snapshotAudioMode = audioMode
            val snapshotCustomAudio = customAudioClip
            val snapshotEmojis = selectedEmojis.ifEmpty { listOf(DEFAULT_STICKER_EMOJI) }.take(MAX_STICKER_EMOJIS)

            val audioSourceUri: Uri?
            val audioStartMs: Long
            val audioEndMs: Long
            val audioSourceDurationMs: Long
            when (snapshotAudioMode) {
                VideoAudioMode.ORIGINAL -> if (meta.hasAudioTrack) {
                    audioSourceUri = videoUri
                    audioStartMs = snapshotStart
                    audioEndMs = snapshotEnd
                    audioSourceDurationMs = meta.durationMs
                } else {
                    audioSourceUri = null
                    audioStartMs = 0L
                    audioEndMs = 0L
                    audioSourceDurationMs = 0L
                }
                VideoAudioMode.CUSTOM -> if (snapshotCustomAudio != null && snapshotCustomAudio.errorMessage == null) {
                    audioSourceUri = snapshotCustomAudio.uri
                    audioStartMs = snapshotCustomAudio.trimStartMs
                    audioEndMs = snapshotCustomAudio.trimEndMs
                    audioSourceDurationMs = snapshotCustomAudio.sourceDurationMs
                } else {
                    audioSourceUri = null
                    audioStartMs = 0L
                    audioEndMs = 0L
                    audioSourceDurationMs = 0L
                }
                VideoAudioMode.NONE -> {
                    audioSourceUri = null
                    audioStartMs = 0L
                    audioEndMs = 0L
                    audioSourceDurationMs = 0L
                }
            }

            scope.launch {
                val saveResult = executeVideoStickerSave(
                    context = context,
                    videoUri = videoUri,
                    packId = packId,
                    repository = repository,
                    videoDurationMs = meta.durationMs,
                    startMs = snapshotStart,
                    endMs = snapshotEnd,
                    audioSourceUri = audioSourceUri,
                    audioStartMs = audioStartMs,
                    audioEndMs = audioEndMs,
                    audioSourceDurationMs = audioSourceDurationMs,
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
                        errorDialogTitle = context.getString(R.string.editor_save_failed_video)
                        errorDialogMessage = err.localizedMessage
                            ?: context.getString(R.string.editor_save_failed_generic)
                        exoPlayer?.playWhenReady = true
                    }
                )
            }
        }
    }

    val activeLayer = textLayers.firstOrNull { it.id == activeLayerId }
    val hasAudioTrack = metadata?.hasAudioTrack == true
    val maxTrimLabel = DurationValidator.formatRangeSeconds(DurationValidator.MAX_TRIM_DURATION_MS)

    val textPanelLabels = TextPanelLabels(
        headerTitle = stringResource(R.string.text_style_title),
        editTextDesc = stringResource(R.string.text_edit),
        cancelDesc = stringResource(R.string.cancel),
        deleteLayerDesc = stringResource(R.string.text_delete_layer_desc),
        doneDesc = stringResource(R.string.text_done_editing_desc),
        tabText = stringResource(R.string.tool_text),
        tabFont = stringResource(R.string.text_font_tab),
        tabColor = stringResource(R.string.text_color_tab),
        tabEffects = stringResource(R.string.text_effects_tab),
        textFieldLabel = stringResource(R.string.tool_text),
        textFieldPlaceholder = stringResource(R.string.text_placeholder),
        weightFormat = stringResource(R.string.text_weight_format),
        typefaceLabel = stringResource(R.string.text_typeface),
        systemDefaultFont = stringResource(R.string.text_system_default),
        importFont = stringResource(R.string.text_import_font),
        importFontHint = stringResource(R.string.text_import_font_hint),
        textColorLabel = stringResource(R.string.text_color_label),
        borderThicknessLabel = stringResource(R.string.text_outline_width),
        borderThicknessFormat = stringResource(R.string.text_px_format),
        borderColorLabel = stringResource(R.string.text_outline_color),
        dropShadowTitle = stringResource(R.string.text_drop_shadow),
        dropShadowSubtitle = stringResource(R.string.text_drop_shadow_subtitle),
        letterSpacingLabel = stringResource(R.string.text_letter_spacing),
        letterSpacingFormat = stringResource(R.string.text_em_format),
        textScaleLabel = stringResource(R.string.text_size),
        textScaleFormat = stringResource(R.string.text_scale_format)
    )

    val audioTrimmerRangeFormat = stringResource(
        R.string.trim_range_compact_format,
        "%1\$s",
        "%2\$s",
        "%3\$s",
        maxTrimLabel
    )
    val audioTrimmerLabels = AudioTrimmerLabels(
        playDescription = stringResource(R.string.audio_preview_play),
        pauseDescription = stringResource(R.string.audio_preview_pause),
        replaceLabel = stringResource(R.string.replace),
        removeLabel = stringResource(R.string.remove),
        loadingLabel = stringResource(R.string.audio_loading_waveform),
        rangeFormat = audioTrimmerRangeFormat,
        mutedLabel = stringResource(R.string.audio_source_none),
        originalLabel = stringResource(R.string.audio_source_original),
        customLabel = stringResource(R.string.audio_source_custom),
        shiftLeftDescription = stringResource(R.string.trim_shift_left),
        shiftRightDescription = stringResource(R.string.trim_shift_right),
        fallbackTrackName = stringResource(R.string.audio_attached_label)
    )

    val toolItems = listOf(
        EditorToolItem(
            id = EditorToolId.TRIM,
            label = stringResource(R.string.tool_trim),
            icon = Icons.Rounded.ContentCut,
            badgeText = metadata?.let { DurationValidator.formatRangeSeconds(trimEndMs - trimStartMs) },
            enabled = metadata != null && !isSaving
        ),
        EditorToolItem(
            id = EditorToolId.TEXT,
            label = stringResource(R.string.tool_text),
            icon = Icons.Rounded.TextFields,
            badgeText = textLayers.size.takeIf { it > 0 }?.toString(),
            hasActiveIndicator = textLayers.isNotEmpty(),
            enabled = metadata != null && !isSaving
        ),
        EditorToolItem(
            id = EditorToolId.AUDIO,
            label = stringResource(R.string.tool_audio),
            icon = when (audioMode) {
                VideoAudioMode.ORIGINAL -> Icons.AutoMirrored.Rounded.VolumeUp
                VideoAudioMode.NONE -> Icons.AutoMirrored.Rounded.VolumeOff
                VideoAudioMode.CUSTOM -> Icons.Rounded.MusicNote
            },
            hasActiveIndicator = (audioMode == VideoAudioMode.ORIGINAL && hasAudioTrack) ||
                (audioMode == VideoAudioMode.CUSTOM && customAudioClip != null),
            enabled = metadata != null && !isSaving
        ),
        EditorToolItem(
            id = EditorToolId.EMOJI,
            label = stringResource(R.string.tool_emoji),
            icon = Icons.Rounded.EmojiEmotions,
            badgeText = selectedEmojis.firstOrNull(),
            hasActiveIndicator = selectedEmojis.isNotEmpty(),
            enabled = !isSaving
        )
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !isSaving) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.editor_close_desc)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.editor_video_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    val isAudioActive = (audioMode == VideoAudioMode.ORIGINAL && hasAudioTrack) ||
                        (audioMode == VideoAudioMode.CUSTOM && customAudioClip != null)
                    IconButton(
                        onClick = {
                            when (audioMode) {
                                VideoAudioMode.ORIGINAL -> audioMode = VideoAudioMode.NONE
                                VideoAudioMode.CUSTOM -> {
                                    stopCustomAudioPreview()
                                    audioMode = VideoAudioMode.NONE
                                }
                                VideoAudioMode.NONE -> when {
                                    hasAudioTrack -> audioMode = VideoAudioMode.ORIGINAL
                                    customAudioClip != null -> audioMode = VideoAudioMode.CUSTOM
                                    else -> scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.audio_no_track_video)
                                        )
                                    }
                                }
                            }
                        },
                        enabled = !isSaving && metadata != null
                    ) {
                        val iconTint = when {
                            isAudioActive -> MaterialTheme.colorScheme.primary
                            !hasAudioTrack && customAudioClip == null ->
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Icon(
                            imageVector = when (audioMode) {
                                VideoAudioMode.CUSTOM -> Icons.Rounded.MusicNote
                                VideoAudioMode.ORIGINAL -> if (hasAudioTrack) {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                }
                                VideoAudioMode.NONE -> Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = stringResource(
                                when {
                                    isAudioActive -> R.string.audio_mute_desc
                                    !hasAudioTrack && customAudioClip == null -> R.string.audio_no_track_video
                                    else -> R.string.audio_unmute_desc
                                }
                            ),
                            tint = iconTint
                        )
                    }

                    Button(
                        onClick = performSave,
                        enabled = !isSaving && metadata != null && !isLoadingMetadata,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .padding(end = 4.dp)
                            .defaultMinSize(minWidth = 56.dp, minHeight = 36.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = stringResource(R.string.save),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Box {
                        IconButton(onClick = { showOverflowMenu = true }, enabled = !isSaving) {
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
                                onClick = {
                                    showOverflowMenu = false
                                    launchFontPicker()
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
        ) {
            val previewMaxHeight = maxWidth
            val showToolsDock = activeLayer == null || isDraggingText

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                // 1. Shared uncropped 1:1 viewport preview anchored tightly at the top (shrinks cleanly when dock is tall)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = previewMaxHeight)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (metadata != null && exoPlayer != null) {
                        SharedCropViewport(
                            viewportState = viewportState,
                            layers = textLayers,
                            selectedLayerId = activeLayerId,
                            onSelectLayer = { activeLayerId = it },
                            onDeleteLayer = deleteLayerWithUndo,
                            onDraggingTextChanged = { isDraggingText = it },
                            deleteZoneBottomPadding = 16.dp,
                            dragToDeleteLabel = stringResource(R.string.text_drag_to_delete),
                            releaseToDeleteLabel = stringResource(R.string.text_release_to_delete),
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
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = stringResource(R.string.video_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.8f)
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.video_unavailable),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }

                // 2. Modular EditorToolsDock anchored directly beneath the 1:1 preview (extra space stays below dock)
                if (showToolsDock) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )
                    EditorToolsDock(
                        tools = toolItems,
                        activeTool = activeTool,
                        onSelectTool = { tool ->
                            activeTool = if (activeTool == tool) null else tool
                        }
                    ) { tool ->
                        when (tool) {
                            EditorToolId.TRIM -> {
                                val meta = metadata
                                if (meta != null) {
                                    TrimToolWorkspace(
                                        meta = meta,
                                        isLongVideo = isLongVideo,
                                        clampedWindowStartMs = clampedWindowStartMs,
                                        visibleWindowDurationMs = visibleWindowDurationMs,
                                        maxWindowStartMs = maxWindowStartMs,
                                        trimStartMs = trimStartMs,
                                        trimEndMs = trimEndMs,
                                        playheadProvider = { currentPlayheadMs },
                                        thumbnails = thumbnails,
                                        audioMode = audioMode,
                                        hasCustomAudio = customAudioClip != null,
                                        maxTrimLabel = maxTrimLabel,
                                        enabled = !isSaving,
                                        onTrimGestureStart = onTrimGestureStart,
                                        onRangeChanged = { newStart, newEnd, scrubTargetMs ->
                                            trimStartMs = newStart
                                            trimEndMs = newEnd
                                            if (scrubTargetMs != null) {
                                                onTrimSeekPreview(scrubTargetMs)
                                            }
                                        },
                                        onTrimGestureCommit = onTrimGestureCommit,
                                        onWindowJump = { candidateWinStart, baseStart, baseEnd, centerIfDisjoint ->
                                            val newWinStart = candidateWinStart.coerceIn(0L, maxWindowStartMs)
                                            val newWinEnd = (newWinStart + visibleWindowDurationMs)
                                                .coerceAtMost(meta.durationMs)
                                            windowStartMs = newWinStart

                                            val minDur = min(DurationValidator.MIN_TRIM_DURATION_MS, meta.durationMs)
                                            val maxDur = min(DurationValidator.MAX_TRIM_DURATION_MS, meta.durationMs)
                                            val trimDur = (baseEnd - baseStart).coerceIn(minDur, maxDur)

                                            val nextStart: Long
                                            val nextEnd: Long
                                            when {
                                                baseStart >= newWinStart && baseEnd <= newWinEnd -> {
                                                    nextStart = baseStart
                                                    nextEnd = baseEnd
                                                }
                                                centerIfDisjoint &&
                                                    (baseEnd <= newWinStart || baseStart >= newWinEnd) -> {
                                                    val centered = newWinStart +
                                                        ((visibleWindowDurationMs - trimDur) / 2L)
                                                    nextStart = centered.coerceIn(
                                                        newWinStart,
                                                        (newWinEnd - trimDur).coerceAtLeast(newWinStart)
                                                    )
                                                    nextEnd = (nextStart + trimDur).coerceAtMost(newWinEnd)
                                                }
                                                else -> {
                                                    val maxStartInWin = (newWinEnd - trimDur)
                                                        .coerceAtLeast(newWinStart)
                                                    nextStart = baseStart.coerceIn(newWinStart, maxStartInWin)
                                                    nextEnd = (nextStart + trimDur).coerceAtMost(newWinEnd)
                                                }
                                            }
                                            trimStartMs = nextStart
                                            trimEndMs = nextEnd
                                            nextStart to nextEnd
                                        },
                                        onSeekPreview = onTrimSeekPreview
                                    )
                                }
                            }

                            EditorToolId.TEXT -> {
                                TextToolWorkspace(
                                    textLayers = textLayers,
                                    enabled = !isSaving && metadata != null,
                                    onAddText = {
                                        val newLayer = TextLayerState(
                                            text = context.getString(R.string.tool_text),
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
                                    onSelectLayer = { activeLayerId = it }
                                )
                            }

                            EditorToolId.AUDIO -> {
                                AudioToolWorkspace(
                                    audioMode = audioMode,
                                    hasVideoAudioTrack = hasAudioTrack,
                                    customAudioClip = customAudioClip,
                                    customAudioWindowStartMs = clampedAudioWindowStartMs,
                                    customAudioWindowDurationMs = if (isLongAudio) {
                                        LONG_VIDEO_WINDOW_MS
                                    } else {
                                        customAudioDurationMs
                                    },
                                    playheadProvider = { customAudioPlayheadMs },
                                    isPlaying = isCustomAudioPlaying,
                                    enabled = !isSaving,
                                    labels = audioTrimmerLabels,
                                    onSelectMode = { nextMode ->
                                        when (nextMode) {
                                            VideoAudioMode.ORIGINAL -> if (hasAudioTrack) {
                                                stopCustomAudioPreview()
                                                audioMode = VideoAudioMode.ORIGINAL
                                            } else {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.audio_no_track_video)
                                                    )
                                                }
                                            }
                                            VideoAudioMode.NONE -> {
                                                stopCustomAudioPreview()
                                                audioMode = VideoAudioMode.NONE
                                            }
                                            VideoAudioMode.CUSTOM -> {
                                                audioMode = VideoAudioMode.CUSTOM
                                            }
                                        }
                                    },
                                    onPickAudio = {
                                        stopCustomAudioPreview()
                                        launchAudioPicker()
                                    },
                                    onTogglePlay = {
                                        val clip = customAudioClip ?: return@AudioToolWorkspace
                                        if (clip.isLoading || clip.errorMessage != null) return@AudioToolWorkspace
                                        customAudioPlayer.togglePlayUri(
                                            context = context,
                                            uri = clip.uri,
                                            startMs = clip.trimStartMs,
                                            endMs = clip.trimEndMs,
                                            onStateChanged = { playing ->
                                                isCustomAudioPlaying = playing
                                                if (!playing) {
                                                    customAudioPlayheadMs = clip.trimStartMs
                                                }
                                            }
                                        )
                                    },
                                    onDragStart = {
                                        isCustomAudioDragging = true
                                        stopCustomAudioPreview()
                                    },
                                    onRangeChanged = { newStart, newEnd ->
                                        val clip = customAudioClip ?: return@AudioToolWorkspace
                                        customAudioClip = clip.copy(trimStartMs = newStart, trimEndMs = newEnd)
                                        customAudioPlayheadMs = newStart
                                    },
                                    onDragEnd = { finalStart, _ ->
                                        isCustomAudioDragging = false
                                        customAudioPlayheadMs = finalStart
                                    },
                                    onWindowJump = { candidateWinStart ->
                                        val clip = customAudioClip ?: return@AudioToolWorkspace
                                        stopCustomAudioPreview()
                                        val winDur = if (clip.sourceDurationMs > SHORT_VIDEO_THRESHOLD_MS) {
                                            LONG_VIDEO_WINDOW_MS
                                        } else {
                                            clip.sourceDurationMs
                                        }
                                        val maxStart = (clip.sourceDurationMs - winDur).coerceAtLeast(0L)
                                        val newWinStart = candidateWinStart.coerceIn(0L, maxStart)
                                        val newWinEnd = (newWinStart + winDur).coerceAtMost(clip.sourceDurationMs)
                                        customAudioWindowStartMs = newWinStart

                                        val minDur = min(
                                            DurationValidator.MIN_TRIM_DURATION_MS,
                                            clip.sourceDurationMs
                                        )
                                        val maxDur = min(
                                            DurationValidator.MAX_TRIM_DURATION_MS,
                                            clip.sourceDurationMs
                                        )
                                        val trimDur = (clip.trimEndMs - clip.trimStartMs).coerceIn(minDur, maxDur)
                                        val nextStart: Long
                                        val nextEnd: Long
                                        if (clip.trimStartMs >= newWinStart && clip.trimEndMs <= newWinEnd) {
                                            nextStart = clip.trimStartMs
                                            nextEnd = clip.trimEndMs
                                        } else {
                                            val centered = newWinStart + ((winDur - trimDur) / 2L)
                                            nextStart = centered.coerceIn(
                                                newWinStart,
                                                (newWinEnd - trimDur).coerceAtLeast(newWinStart)
                                            )
                                            nextEnd = (nextStart + trimDur).coerceAtMost(newWinEnd)
                                        }
                                        customAudioClip = clip.copy(trimStartMs = nextStart, trimEndMs = nextEnd)
                                        customAudioPlayheadMs = nextStart
                                    },
                                    onRemoveAudio = {
                                        stopCustomAudioPreview()
                                        customAudioClip = null
                                        customAudioWindowStartMs = 0L
                                        customAudioPlayheadMs = 0L
                                        audioMode = if (hasAudioTrack) {
                                            VideoAudioMode.ORIGINAL
                                        } else {
                                            VideoAudioMode.NONE
                                        }
                                    }
                                )
                            }

                            EditorToolId.EMOJI -> {
                                EmojiToolWorkspace(
                                    selectedEmojis = selectedEmojis,
                                    enabled = !isSaving,
                                    onToggleEmoji = { emoji ->
                                        selectedEmojis = when {
                                            emoji in selectedEmojis && selectedEmojis.size > 1 ->
                                                selectedEmojis - emoji
                                            emoji !in selectedEmojis && selectedEmojis.size < MAX_STICKER_EMOJIS ->
                                                selectedEmojis + emoji
                                            else -> selectedEmojis
                                        }
                                    },
                                    onOpenCustomDialog = { showEmojiDialog = true }
                                )
                            }

                            null -> Unit
                        }
                    }
                }
            }

            // 3. TextCustomizationPanel — NO .navigationBarsPadding() / .imePadding() inside Scaffold padding!
            TextCustomizationPanel(
                visible = activeLayer != null && !isSaving,
                textLayer = activeLayer,
                isDraggingText = isDraggingText,
                availableFonts = availableFonts,
                onImportFontClick = launchFontPicker,
                onDeleteLayer = deleteLayerWithUndo,
                onDismiss = { activeLayerId = null },
                labels = textPanelLabels,
                modifier = Modifier.align(Alignment.BottomCenter)
            )

            // 4. Saving progress overlay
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
                                text = stringResource(R.string.editor_saving_video),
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

    // Defensive >30m AlertDialog
    if (showDurationLimitDialog) {
        AlertDialog(
            onDismissRequest = onCancel,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = stringResource(R.string.video_duration_exceeded_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = { Text(stringResource(R.string.video_max_duration)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDurationLimitDialog = false
                        onPickAnotherVideo()
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.editor_pick_another_video))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDurationLimitDialog = false
                        onCancel()
                    }
                ) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    // Metadata error dialog
    if (metadataError != null) {
        AlertDialog(
            onDismissRequest = onCancel,
            shape = RoundedCornerShape(16.dp),
            title = {
                Text(
                    text = stringResource(R.string.video_unreadable_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = { Text(metadataError.orEmpty()) },
            confirmButton = {
                Button(
                    onClick = {
                        metadataError = null
                        onPickAnotherVideo()
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.editor_pick_another_video))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        metadataError = null
                        onCancel()
                    }
                ) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    // Generic audio / save / font validation AlertDialog
    if (errorDialogTitle != null && errorDialogMessage != null) {
        AlertDialog(
            onDismissRequest = {
                errorDialogTitle = null
                errorDialogMessage = null
            },
            shape = RoundedCornerShape(16.dp),
            title = { Text(errorDialogTitle.orEmpty(), fontWeight = FontWeight.Bold) },
            text = { Text(errorDialogMessage.orEmpty()) },
            confirmButton = {
                Button(
                    onClick = {
                        errorDialogTitle = null
                        errorDialogMessage = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.ok))
                }
            }
        )
    }

    // Full emoji picker dialog (supports custom Unicode emoji input)
    if (showEmojiDialog) {
        StickerEmojiPickerDialog(
            initialSelected = selectedEmojis,
            onDismiss = { showEmojiDialog = false },
            onConfirm = { picked ->
                selectedEmojis = picked.ifEmpty { listOf(DEFAULT_STICKER_EMOJI) }.take(MAX_STICKER_EMOJIS)
                showEmojiDialog = false
            }
        )
    }
}

@Composable
private fun TrimToolWorkspace(
    meta: VideoMetadata,
    isLongVideo: Boolean,
    clampedWindowStartMs: Long,
    visibleWindowDurationMs: Long,
    maxWindowStartMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadProvider: () -> Long,
    thumbnails: List<Bitmap>,
    audioMode: VideoAudioMode,
    hasCustomAudio: Boolean,
    maxTrimLabel: String,
    enabled: Boolean,
    onTrimGestureStart: () -> Unit,
    onRangeChanged: (Long, Long, Long?) -> Unit,
    onTrimGestureCommit: (Long, Long) -> Unit,
    onWindowJump: (Long, Long, Long, Boolean) -> Pair<Long, Long>,
    onSeekPreview: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val minMinuteThreshold = if (isLongVideo) 0L else SHORT_VIDEO_THRESHOLD_MS
    val startLabel = DurationValidator.formatTimestamp(trimStartMs, minMinuteThreshold)
    val endLabel = DurationValidator.formatTimestamp(trimEndMs, minMinuteThreshold)
    val durLabel = DurationValidator.formatRangeSeconds(trimEndMs - trimStartMs)
    val isAudioActive = (audioMode == VideoAudioMode.ORIGINAL && meta.hasAudioTrack) ||
        (audioMode == VideoAudioMode.CUSTOM && hasCustomAudio)
    val audioStatusText = when (audioMode) {
        VideoAudioMode.CUSTOM -> stringResource(
            if (hasCustomAudio) R.string.audio_source_custom else R.string.audio_source_none
        )
        VideoAudioMode.ORIGINAL -> stringResource(
            if (meta.hasAudioTrack) R.string.audio_status_on else R.string.audio_source_none
        )
        VideoAudioMode.NONE -> stringResource(R.string.audio_source_none)
    }
    val audioStatusColor = if (isAudioActive) colorScheme.primary else colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
                        text = stringResource(R.string.trim_range_format, startLabel, endLabel),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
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
                        text = stringResource(R.string.trim_window_format, durLabel, maxTrimLabel),
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    val winEndMs = (clampedWindowStartMs + visibleWindowDurationMs).coerceAtMost(meta.durationMs)
                    Text(
                        text = "${formatOverviewClock(clampedWindowStartMs)} – ${formatOverviewClock(winEndMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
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
                    text = stringResource(
                        R.string.trim_range_compact_format,
                        startLabel,
                        endLabel,
                        durLabel,
                        maxTrimLabel
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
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
            playheadProvider = playheadProvider,
            thumbnails = thumbnails,
            enabled = enabled,
            onDragStart = onTrimGestureStart,
            onRangeChanged = onRangeChanged,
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
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val canShiftLeft = enabled && clampedWindowStartMs > 0L
                val canShiftRight = enabled && clampedWindowStartMs < maxWindowStartMs
                IconButton(
                    onClick = {
                        val (nextStart, nextEnd) = onWindowJump(
                            clampedWindowStartMs - LONG_VIDEO_NUDGE_STEP_MS,
                            trimStartMs,
                            trimEndMs,
                            false
                        )
                        onTrimGestureCommit(nextStart, nextEnd)
                    },
                    enabled = canShiftLeft,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.trim_shift_left),
                        tint = if (canShiftLeft) {
                            colorScheme.onSurface
                        } else {
                            colorScheme.onSurface.copy(alpha = 0.3f)
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.time_zero),
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 10.sp
                )

                OverviewJumpScrubber(
                    videoDurationMs = meta.durationMs,
                    windowStartMs = clampedWindowStartMs,
                    windowDurationMs = visibleWindowDurationMs,
                    trimStartMs = trimStartMs,
                    trimEndMs = trimEndMs,
                    playheadProvider = playheadProvider,
                    enabled = enabled,
                    onScrubStart = onTrimGestureStart,
                    onViewportJump = { newWinStart, baseStart, baseEnd, scrubMs ->
                        val (nextStart, nextEnd) = onWindowJump(
                            newWinStart,
                            baseStart,
                            baseEnd,
                            true
                        )
                        if (scrubMs != null) {
                            onSeekPreview(nextStart)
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
                    color = colorScheme.onSurfaceVariant,
                    fontSize = 10.sp
                )

                IconButton(
                    onClick = {
                        val (nextStart, nextEnd) = onWindowJump(
                            clampedWindowStartMs + LONG_VIDEO_NUDGE_STEP_MS,
                            trimStartMs,
                            trimEndMs,
                            false
                        )
                        onTrimGestureCommit(nextStart, nextEnd)
                    },
                    enabled = canShiftRight,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.trim_shift_right),
                        tint = if (canShiftRight) {
                            colorScheme.onSurface
                        } else {
                            colorScheme.onSurface.copy(alpha = 0.3f)
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TextToolWorkspace(
    textLayers: List<TextLayerState>,
    enabled: Boolean,
    onAddText: () -> Unit,
    onSelectLayer: (String) -> Unit
) {
    val fallbackText = stringResource(R.string.tool_text)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledTonalButton(
            onClick = onAddText,
            enabled = enabled,
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.text_add),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }

        textLayers.forEach { layer ->
            val preview = layer.text.replace('\n', ' ').trim().ifBlank { fallbackText }
            FilterChip(
                selected = false,
                onClick = { onSelectLayer(layer.id) },
                enabled = enabled,
                label = {
                    Text(
                        text = preview,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(88.dp)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.TextFields,
                        contentDescription = stringResource(R.string.text_edit_layers_desc),
                        modifier = Modifier.size(16.dp)
                    )
                },
                shape = RoundedCornerShape(10.dp)
            )
        }
    }
}

@Composable
private fun AudioToolWorkspace(
    audioMode: VideoAudioMode,
    hasVideoAudioTrack: Boolean,
    customAudioClip: AudioClipState?,
    customAudioWindowStartMs: Long,
    customAudioWindowDurationMs: Long,
    playheadProvider: () -> Long,
    isPlaying: Boolean,
    enabled: Boolean,
    labels: AudioTrimmerLabels,
    onSelectMode: (VideoAudioMode) -> Unit,
    onPickAudio: () -> Unit,
    onTogglePlay: () -> Unit,
    onDragStart: () -> Unit,
    onRangeChanged: (Long, Long) -> Unit,
    onDragEnd: (Long, Long) -> Unit,
    onWindowJump: (Long) -> Unit,
    onRemoveAudio: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AudioModeChip(
                label = stringResource(R.string.audio_source_original),
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                selected = audioMode == VideoAudioMode.ORIGINAL,
                enabled = enabled && hasVideoAudioTrack,
                onClick = { onSelectMode(VideoAudioMode.ORIGINAL) }
            )
            AudioModeChip(
                label = stringResource(R.string.audio_source_none),
                icon = Icons.AutoMirrored.Rounded.VolumeOff,
                selected = audioMode == VideoAudioMode.NONE,
                enabled = enabled,
                onClick = { onSelectMode(VideoAudioMode.NONE) }
            )
            AudioModeChip(
                label = stringResource(R.string.audio_source_custom),
                icon = Icons.Rounded.MusicNote,
                selected = audioMode == VideoAudioMode.CUSTOM,
                enabled = enabled,
                onClick = { onSelectMode(VideoAudioMode.CUSTOM) }
            )
        }

        if (!hasVideoAudioTrack) {
            Text(
                text = stringResource(R.string.audio_no_track_video),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant
            )
        }

        if (audioMode == VideoAudioMode.CUSTOM) {
            if (customAudioClip == null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.audio_pick_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = onPickAudio,
                            enabled = enabled,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AudioFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.audio_pick_file),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                AudioTrimmerBar(
                    state = customAudioClip,
                    playheadProvider = playheadProvider,
                    isPlaying = isPlaying,
                    enabled = enabled,
                    windowStartMs = customAudioWindowStartMs,
                    windowDurationMs = customAudioWindowDurationMs,
                    labels = labels,
                    onTogglePlay = onTogglePlay,
                    onDragStart = onDragStart,
                    onRangeChanged = onRangeChanged,
                    onDragEnd = onDragEnd,
                    onWindowJump = onWindowJump,
                    onReplaceAudio = onPickAudio,
                    onRemoveAudio = onRemoveAudio
                )
            }
        }
    }
}

@Composable
private fun AudioModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = when {
        selected -> colorScheme.primaryContainer
        enabled -> colorScheme.surfaceContainerHigh
        else -> colorScheme.surfaceContainer
    }
    val contentColor = when {
        selected -> colorScheme.onPrimaryContainer
        enabled -> colorScheme.onSurface
        else -> colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val borderColor = when {
        selected -> colorScheme.primary
        enabled -> colorScheme.outlineVariant.copy(alpha = 0.55f)
        else -> colorScheme.outlineVariant.copy(alpha = 0.25f)
    }

    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .semantics { role = Role.Tab }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmojiToolWorkspace(
    selectedEmojis: List<String>,
    enabled: Boolean,
    onToggleEmoji: (String) -> Unit,
    onOpenCustomDialog: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(
                    R.string.editor_emoji_selected_format,
                    selectedEmojis.joinToString(" ")
                ),
                style = MaterialTheme.typography.labelLarge,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onOpenCustomDialog,
                enabled = enabled,
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.edit))
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(CURATED_STICKER_EMOJIS, key = { it }, contentType = { "emoji_cell" }) { emoji ->
                val isSelected = emoji in selectedEmojis
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isSelected) colorScheme.primaryContainer else Color.Transparent
                        )
                        .clickable(enabled = enabled) { onToggleEmoji(emoji) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 20.sp)
                }
            }
        }

        if (selectedEmojis.size >= MAX_STICKER_EMOJIS) {
            Text(
                text = stringResource(R.string.editor_emoji_max_hint, MAX_STICKER_EMOJIS),
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant
            )
        }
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
    val colorScheme = MaterialTheme.colorScheme
    val primaryColor = colorScheme.primary
    val handleIconColor = colorScheme.onPrimary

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
            .background(colorScheme.surfaceContainerHighest)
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
    val colorScheme = MaterialTheme.colorScheme
    val primaryColor = colorScheme.primary
    val trackColor = colorScheme.surfaceContainerHighest
    val tickColor = colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val viewportFillColor = colorScheme.onSurface.copy(alpha = 0.14f)
    val viewportStrokeColor = colorScheme.onSurface.copy(alpha = 0.72f)
    val playheadColor = colorScheme.onSurface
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

            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = corner
            )

            for (i in 1..3) {
                val tx = w * (i / 4f)
                drawLine(
                    color = tickColor,
                    start = Offset(tx, trackTop + 1.dp.toPx()),
                    end = Offset(tx, trackTop + trackH - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }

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
                color = viewportFillColor,
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner
            )
            drawRoundRect(
                color = viewportStrokeColor,
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner,
                style = Stroke(width = 1.5.dp.toPx())
            )

            val phX = DurationValidator.fractionForPosition(playheadProvider(), videoDurationMs) * w
            drawLine(
                color = playheadColor,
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

private fun DrawScope.drawHandle(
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
    val picked = remember {
        mutableStateListOf<String>().apply { addAll(initialSelected.take(MAX_STICKER_EMOJIS)) }
    }
    var customInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        title = {
            Text(
                text = stringResource(R.string.editor_emoji_title_range, MAX_STICKER_EMOJIS),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(
                        R.string.editor_emoji_selected_format,
                        picked.ifEmpty { listOf(DEFAULT_STICKER_EMOJI) }.joinToString(" ")
                    ),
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
                                    } else if (picked.size < MAX_STICKER_EMOJIS) {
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
                    label = { Text(stringResource(R.string.editor_emoji_custom_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalList = if (customInput.isNotBlank()) {
                        (picked + customInput.trim()).distinct().take(MAX_STICKER_EMOJIS)
                    } else {
                        picked.toList()
                    }
                    onConfirm(finalList.ifEmpty { listOf(DEFAULT_STICKER_EMOJI) })
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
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
    audioSourceUri: Uri?,
    audioStartMs: Long,
    audioEndMs: Long,
    audioSourceDurationMs: Long,
    crop: NativeCropRect,
    textLayers: List<TextLayerState>,
    emojis: List<String>,
    saveStartMs: Long = SystemClock.elapsedRealtime(),
    onProgress: (Float, String) -> Unit
): Result<StickerPack> = withContext(Dispatchers.IO) {
    if (!StickerCoreBridge.isNativeLoaded()) {
        val loadErr = StickerCoreBridge.loadError() ?: "libsticker_core.so"
        return@withContext Result.failure(
            IllegalStateException(context.getString(R.string.editor_native_unavailable, loadErr))
        )
    }

    val clampedStartMs = startMs.coerceAtLeast(0L)
    val clampedEndMs = endMs
        .coerceAtMost(clampedStartMs + DurationValidator.MAX_TRIM_DURATION_MS)
        .coerceAtMost(videoDurationMs)

    val trimValidation = StickerCoreBridge.validateTrimRange(clampedStartMs, clampedEndMs, videoDurationMs)
    if (!trimValidation.ok) {
        return@withContext Result.failure(
            IllegalArgumentException(
                trimValidation.errorMessage ?: context.getString(R.string.video_trim_invalid)
            )
        )
    }

    val pack = repository.getPackById(packId)
        ?: return@withContext Result.failure(
            NoSuchElementException(context.getString(R.string.pack_not_found))
        )
    if (pack.stickers.size >= StickerRepository.MAX_STICKERS_PER_PACK) {
        return@withContext Result.failure(
            IllegalStateException(
                context.getString(
                    R.string.pack_full_message,
                    pack.name,
                    StickerRepository.MAX_STICKERS_PER_PACK
                )
            )
        )
    }

    val stickerId = UUID.randomUUID().toString()
    val workDir = File(context.cacheDir, "video_export_$stickerId")
    val framesDir = File(workDir, "frames")
    val overlayFile = File(workDir, "overlay.png")
    val tempAudioFile = File(workDir, "audio.m4a")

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
            throw IllegalStateException(context.getString(R.string.editor_temp_dir_failed))
        }

        // 1. Extract upright downsampled frames directly from content:// URI (zero full-file copy!)
        onProgress(0.10f, context.getString(R.string.editor_progress_extracting_frames))
        val extracted = VideoThumbnailExtractor.extractFramesForExport(
            context = context,
            uri = videoUri,
            startMs = clampedStartMs,
            endMs = clampedEndMs,
            outDir = framesDir,
            onProgress = { frac ->
                val pct = (frac * 100).roundToInt()
                onProgress(
                    0.10f + frac * 0.45f,
                    context.getString(R.string.editor_progress_extracting_frames_pct, pct)
                )
            }
        ).getOrThrow()

        // 2. Render transparent 512x512 text overlay PNG (100% WYSIWYG parity!)
        val overlayPath: String? = if (textLayers.isNotEmpty()) {
            onProgress(0.58f, context.getString(R.string.editor_progress_rendering_text))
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

        // 3. Encode REAL Animated WebP < 500 KB via Rust core (with post-write self-verification)
        onProgress(0.65f, context.getString(R.string.editor_progress_encoding_webp))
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
                animResult.errorMessage ?: context.getString(
                    R.string.editor_sticker_process_failed,
                    animResult.errorCode.toString(),
                    context.getString(R.string.editor_save_failed_generic)
                )
            )
        }

        // 4. Optional zero-copy Sound Sticker sidecar extraction & validation (original OR custom audio!)
        var validAudioPath: String? = null
        var audioDurationMs = 0L
        if (audioSourceUri != null) {
            onProgress(0.82f, context.getString(R.string.editor_progress_extracting_audio))
            val clampedAudio = DurationValidator.clampTrimRange(
                startMs = audioStartMs,
                endMs = audioEndMs,
                videoDurationMs = audioSourceDurationMs
            )
            val trimAudioResult = StickerAudioProcessor.extractTrimmedAudio(
                context = context,
                uri = audioSourceUri,
                outFile = tempAudioFile,
                startMs = clampedAudio.startMs,
                endMs = clampedAudio.endMs
            ).getOrThrow()

            val nativeAudioCheck = StickerCoreBridge.validateSoundFile(tempAudioFile.absolutePath)
            if (!nativeAudioCheck.ok) {
                throw IllegalStateException(
                    nativeAudioCheck.errorMessage ?: context.getString(R.string.audio_validation_failed)
                )
            }
            val audioFile = repository.allocateAudioFile(packId, stickerId, "m4a")
            copyFileAtomically(tempAudioFile, audioFile)
            outAudioFile = audioFile
            validAudioPath = audioFile.absolutePath
            audioDurationMs = min(trimAudioResult.durationMs, DurationValidator.MAX_TRIM_DURATION_MS)
            Log.d(
                VIDEO_EDITOR_TAG,
                "Saved sound sidecar: ${trimAudioResult.byteSize} B, ${audioDurationMs}ms, edts=${trimAudioResult.hasEditList}"
            )
        }

        // 5. Generate 96x96 < 50 KB tray icon if pack has no valid pack-scoped tray icon yet
        val currentPack = repository.getPackById(packId)
            ?: throw NoSuchElementException(context.getString(R.string.pack_not_found))
        val packDirPrefix = repository.getPackDir(packId).canonicalPath + File.separator
        val existingTrayValid = currentPack.trayImageFile.isNotBlank() &&
            File(currentPack.trayImageFile).let { f ->
                f.exists() && f.length() > 0L &&
                    runCatching { f.canonicalPath.startsWith(packDirPrefix) }.getOrDefault(false)
            }

        val trayPathToSave: String? = if (!existingTrayValid) {
            onProgress(0.92f, context.getString(R.string.editor_progress_creating_tray))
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
                    trayRes.errorMessage ?: context.getString(
                        R.string.editor_tray_create_failed,
                        trayRes.errorCode.toString(),
                        context.getString(R.string.editor_save_failed_generic)
                    )
                )
            }
            createdTrayPath = trayTarget
            trayTarget
        } else {
            null
        }

        // 6. Atomically commit sticker item into repository
        onProgress(0.97f, context.getString(R.string.editor_progress_saving_pack))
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
        onProgress(1f, context.getString(R.string.done))
        Result.success(updatedPack)
    } catch (e: CancellationException) {
        cleanupPartial()
        throw e
    } catch (e: SecurityException) {
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave permission denied: ${e.message}", e)
        Result.failure(SecurityException(context.getString(R.string.video_permission_expired), e))
    } catch (e: IOException) {
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave IO error: ${e.message}", e)
        Result.failure(IOException(context.getString(R.string.video_source_read_failed), e))
    } catch (e: Exception) {
        cleanupPartial()
        Log.e(VIDEO_EDITOR_TAG, "executeVideoStickerSave failed: ${e.message}", e)
        Result.failure(e)
    } finally {
        workDir.deleteRecursively()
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
            Log.w(VIDEO_EDITOR_TAG, "Unable to delete existing audio target before replace: ${target.absolutePath}")
        }
        if (!tmpSibling.renameTo(target)) {
            tmpSibling.copyTo(target, overwrite = true)
            tmpSibling.delete()
        }
    } catch (e: Exception) {
        tmpSibling.delete()
        throw e
    }
}
