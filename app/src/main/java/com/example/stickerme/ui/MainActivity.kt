package com.example.stickerme.ui

import android.content.ComponentCallbacks2
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.stickerme.R
import com.example.stickerme.data.AppSettings
import com.example.stickerme.data.PackNameError
import com.example.stickerme.data.StickerItem
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import com.example.stickerme.data.StorageHygiene
import com.example.stickerme.data.StorageUsage
import com.example.stickerme.engine.StickerAudioPlayer
import com.example.stickerme.engine.StickerTextRenderer
import com.example.stickerme.engine.VideoThumbnailExtractor
import com.example.stickerme.ui.components.AnimatedStickerPreview
import com.example.stickerme.ui.components.ExpressiveConfirmDialog
import com.example.stickerme.ui.components.ExpressiveValidationAlertDialog
import com.example.stickerme.ui.components.PackMetaBadge
import com.example.stickerme.ui.components.PillsUpFabMenu
import com.example.stickerme.ui.components.PillsUpOption
import com.example.stickerme.ui.components.ProvideStickerImageLoader
import com.example.stickerme.ui.components.RenamePackDialog
import com.example.stickerme.ui.components.StickerImageLoader
import com.example.stickerme.ui.editor.ImageEditorScreen
import com.example.stickerme.ui.editor.VideoEditorScreen
import com.example.stickerme.ui.settings.SettingsScreen
import com.example.stickerme.ui.theme.StickerMeTheme
import com.example.stickerme.ui.theme.tabular
import com.example.stickerme.utils.DurationValidator
import com.example.stickerme.utils.ExportResult
import com.example.stickerme.utils.InstalledWhatsAppTarget
import com.example.stickerme.utils.WhatsAppExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val TAG = "MainActivity"

private enum class StickerPickKind {
    STATIC_IMAGE,
    ANIMATED_VIDEO
}

private sealed class ActiveEditor {
    abstract val packId: String

    data class Image(override val packId: String, val imageUri: Uri) : ActiveEditor()
    data class Video(override val packId: String, val videoUri: Uri) : ActiveEditor()
}

@Immutable
private data class NoticeDialogState(
    val title: String,
    val message: String? = null,
    val reasons: List<String> = emptyList(),
    val confirmText: String? = null,
    val dismissText: String? = null,
    val onConfirm: (() -> Unit)? = null
)

@Immutable
private data class PackTypeMeta(
    val labelResId: Int,
    val isMixed: Boolean,
    val isAnimated: Boolean,
    val isEmpty: Boolean
)

private fun packTypeMeta(pack: StickerPack): PackTypeMeta = when {
    pack.stickers.isEmpty() -> PackTypeMeta(
        labelResId = R.string.pack_type_empty,
        isMixed = false,
        isAnimated = false,
        isEmpty = true
    )
    pack.isMixedPack -> PackTypeMeta(
        labelResId = R.string.pack_type_mixed,
        isMixed = true,
        isAnimated = true,
        isEmpty = false
    )
    pack.isEffectivelyAnimated -> PackTypeMeta(
        labelResId = R.string.pack_type_animated,
        isMixed = false,
        isAnimated = true,
        isEmpty = false
    )
    else -> PackTypeMeta(
        labelResId = R.string.pack_type_static,
        isMixed = false,
        isAnimated = false,
        isEmpty = false
    )
}

class MainActivity : AppCompatActivity() {
    private lateinit var repository: StickerRepository
    private lateinit var appSettings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appSettings = AppSettings(applicationContext)
        enableEdgeToEdge()
        repository = StickerRepository(this)
        StickerImageLoader.installSingleton(this)

        setContent {
            val themeMode by appSettings.themeMode.collectAsState()
            val darkTheme = themeMode.resolveDarkTheme(isSystemInDarkTheme())
            val view = LocalView.current
            if (!view.isInEditMode) {
                LaunchedEffect(darkTheme) {
                    val barStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                    enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                }
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }

            StickerMeTheme(darkTheme = darkTheme) {
                ProvideStickerImageLoader {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        MainAppNav(repository = repository, appSettings = appSettings)
                    }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        @Suppress("DEPRECATION")
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            StickerImageLoader.clearMemory(this)
            VideoThumbnailExtractor.clearCache()
            StickerTextRenderer.sharedTypefaceCache.clearCache()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppNav(
    repository: StickerRepository,
    appSettings: AppSettings
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val audioPlayer = remember(context.applicationContext) {
        StickerAudioPlayer(context.applicationContext)
    }
    val playingStickerId by audioPlayer.currentlyPlayingId.collectAsState()
    val isAudioPlaying by audioPlayer.isPlaying.collectAsState()
    val audioLastError by audioPlayer.lastError.collectAsState()

    var packs by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
    var isLoadingPacks by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedPackId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedPack = remember(packs, selectedPackId) {
        selectedPackId?.let { id -> packs.firstOrNull { it.identifier == id } }
    }
    var activeEditor by remember { mutableStateOf<ActiveEditor?>(null) }

    var isFabMenuExpanded by remember { mutableStateOf(false) }
    var showCreatePackDialog by remember { mutableStateOf(false) }
    var createPackPendingKind by remember { mutableStateOf<StickerPickKind?>(null) }

    val themeMode by appSettings.themeMode.collectAsState()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var selectedLanguage by remember { mutableStateOf(appSettings.getCurrentLanguage()) }
    var customFonts by remember { mutableStateOf<List<File>>(emptyList()) }
    var isImportingFont by remember { mutableStateOf(false) }
    var storageUsage by remember { mutableStateOf<StorageUsage?>(null) }
    var isResetting by remember { mutableStateOf(false) }
    var showPackMenu by remember { mutableStateOf(false) }
    var packToRename by remember { mutableStateOf<StickerPack?>(null) }
    var packToDelete by remember { mutableStateOf<StickerPack?>(null) }
    var stickerToDelete by remember { mutableStateOf<Pair<String, String>?>(null) }
    var viewingSticker by remember { mutableStateOf<StickerItem?>(null) }

    var pendingPickPackId by remember { mutableStateOf<String?>(null) }
    var packChooserKind by remember { mutableStateOf<StickerPickKind?>(null) }
    var isInspectingVideo by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }

    var noticeDialog by remember { mutableStateOf<NoticeDialogState?>(null) }
    var exportTargetsToChoose by remember { mutableStateOf<List<InstalledWhatsAppTarget>?>(null) }
    var packPendingExport by remember { mutableStateOf<StickerPack?>(null) }

    fun refresh() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                repository.getStickerPacksResult()
            }
            isLoadingPacks = false
            loaded.onSuccess { list ->
                packs = list
                loadError = null
                val currentPack = selectedPackId?.let { id ->
                    list.firstOrNull { it.identifier == id }
                }
                if (selectedPackId != null && currentPack == null) {
                    selectedPackId = null
                }
                viewingSticker?.let { currentSticker ->
                    viewingSticker = currentPack?.stickers?.firstOrNull { it.id == currentSticker.id }
                }
            }.onFailure { err ->
                loadError = repository.lastLoadError
                    ?: err.message
                    ?: context.getString(R.string.home_load_failed)
                Log.e(TAG, "Failed to reload sticker packs", err)
            }
        }
    }

    fun refreshStorageAndFonts() {
        scope.launch {
            val appCtx = context.applicationContext
            val (fonts, usage) = withContext(Dispatchers.IO) {
                repository.getCustomFonts() to StorageHygiene.measureStorage(appCtx)
            }
            customFonts = fonts
            storageUsage = usage
        }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            StorageHygiene.sweepOrphansAndTemps(context.applicationContext, repository)
        }
    }

    LaunchedEffect(showSettings) {
        if (showSettings) {
            selectedLanguage = appSettings.getCurrentLanguage()
            refreshStorageAndFonts()
        }
    }

    LaunchedEffect(audioLastError) {
        val err = audioLastError
        if (!err.isNullOrBlank()) {
            Log.e(TAG, "Audio preview error: $err")
            snackbarHostState.showSnackbar(
                context.getString(R.string.sticker_audio_play_failed, err)
            )
        }
    }

    DisposableEffect(lifecycleOwner, audioPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> audioPlayer.stop()
                Lifecycle.Event.ON_RESUME -> {
                    selectedLanguage = appSettings.getCurrentLanguage()
                    refresh()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            audioPlayer.release()
        }
    }

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImportingFont = true
        scope.launch {
            val appCtx = context.applicationContext
            val (updatedFonts, updatedUsage, message) = withContext(Dispatchers.IO) {
                val displayName = resolveDocumentDisplayName(appCtx, uri)
                if (displayName.isNullOrBlank() ||
                    !StickerRepository.isSupportedFontExtension(displayName)
                ) {
                    return@withContext Triple(
                        null as List<File>?,
                        null as StorageUsage?,
                        appCtx.getString(R.string.font_invalid_message)
                    )
                }
                try {
                    val result = appCtx.contentResolver.openInputStream(uri)?.use { stream ->
                        repository.saveImportedFont(displayName, stream)
                    }
                    if (result == null) {
                        Triple(null, null, appCtx.getString(R.string.font_invalid_message))
                    } else {
                        result.fold(
                            onSuccess = { savedFile ->
                                StickerTextRenderer.sharedTypefaceCache.invalidate(
                                    savedFile.absolutePath
                                )
                                Triple(
                                    repository.getCustomFonts(),
                                    StorageHygiene.measureStorage(appCtx),
                                    appCtx.getString(R.string.text_font_imported, savedFile.name)
                                )
                            },
                            onFailure = { err ->
                                Log.e(TAG, "Font import failed for '$displayName'", err)
                                Triple(null, null, appCtx.getString(R.string.font_invalid_message))
                            }
                        )
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Unexpected font import error for $uri", e)
                    Triple(null, null, appCtx.getString(R.string.font_invalid_message))
                }
            }
            isImportingFont = false
            if (updatedFonts != null) customFonts = updatedFonts
            if (updatedUsage != null) storageUsage = updatedUsage
            snackbarHostState.showSnackbar(message)
        }
    }

    val exportLauncher = WhatsAppExporter.rememberExportLauncher(repository = repository) { result ->
        isExporting = false
        when (result) {
            is ExportResult.Success -> {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.export_success))
                }
            }
            is ExportResult.ValidationFailed -> {
                noticeDialog = NoticeDialogState(
                    title = context.getString(R.string.export_not_ready_title),
                    message = context.getString(R.string.export_not_ready_message),
                    reasons = result.reasons
                )
            }
            is ExportResult.WhatsAppRejected -> {
                Log.e(TAG, "WhatsApp rejected pack: ${result.message}")
                noticeDialog = NoticeDialogState(
                    title = context.getString(R.string.export_rejected_title),
                    message = result.message
                )
            }
            is ExportResult.Cancelled -> {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.export_cancelled))
                }
            }
            is ExportResult.NoWhatsAppInstalled -> {
                noticeDialog = NoticeDialogState(
                    title = context.getString(R.string.export_no_wa_title),
                    message = context.getString(R.string.export_no_wa_installed)
                )
            }
            is ExportResult.Error -> {
                Log.e(TAG, "Export error: ${result.message}")
                noticeDialog = NoticeDialogState(
                    title = context.getString(R.string.export_failed),
                    message = result.message
                )
            }
        }
    }

    fun startExport(pack: StickerPack) {
        audioPlayer.stop()
        if (pack.stickers.size < StickerRepository.MIN_STICKERS_PER_PACK) {
            noticeDialog = NoticeDialogState(
                title = context.getString(R.string.export_failed),
                message = context.getString(R.string.export_min_stickers_message)
            )
            return
        }
        val targets = WhatsAppExporter.getInstalledTargets(context)
        when {
            targets.isEmpty() -> {
                noticeDialog = NoticeDialogState(
                    title = context.getString(R.string.export_no_wa_title),
                    message = context.getString(R.string.export_no_wa_installed)
                )
            }
            targets.size > 1 -> {
                packPendingExport = pack
                exportTargetsToChoose = targets
            }
            else -> {
                isExporting = true
                exportLauncher(pack, targets.first().packageName)
            }
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val targetPackId = pendingPickPackId
        if (uri != null && targetPackId != null) {
            audioPlayer.stop()
            activeEditor = ActiveEditor.Image(packId = targetPackId, imageUri = uri)
        }
    }

    val videoPickerHolder = remember {
        object {
            var launch: ((PickVisualMediaRequest) -> Unit)? = null
        }
    }

    fun openVideoPicker(packId: String) {
        pendingPickPackId = packId
        videoPickerHolder.launch?.invoke(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        val targetPackId = pendingPickPackId
        if (uri != null && targetPackId != null) {
            isInspectingVideo = true
            scope.launch {
                val durationResult = probeVideoDurationMs(context, uri)
                isInspectingVideo = false
                durationResult.onSuccess { durationMs ->
                    val validation = DurationValidator.validate(durationMs)
                    if (validation !is DurationValidator.ValidationResult.Valid) {
                        val errorMessage = when (validation) {
                            DurationValidator.ValidationResult.TooLong ->
                                context.getString(R.string.video_max_duration)
                            DurationValidator.ValidationResult.TooShort ->
                                context.getString(R.string.video_min_duration)
                            DurationValidator.ValidationResult.InvalidDuration ->
                                context.getString(R.string.video_invalid_duration)
                            DurationValidator.ValidationResult.Valid -> ""
                        }
                        noticeDialog = NoticeDialogState(
                            title = if (validation is DurationValidator.ValidationResult.TooLong) {
                                context.getString(R.string.video_duration_exceeded_title)
                            } else {
                                context.getString(R.string.video_unreadable_title)
                            },
                            message = errorMessage,
                            confirmText = context.getString(R.string.editor_pick_another_video),
                            dismissText = context.getString(R.string.close),
                            onConfirm = {
                                noticeDialog = null
                                openVideoPicker(targetPackId)
                            }
                        )
                    } else {
                        audioPlayer.stop()
                        activeEditor = ActiveEditor.Video(packId = targetPackId, videoUri = uri)
                    }
                }.onFailure { err ->
                    noticeDialog = NoticeDialogState(
                        title = context.getString(R.string.video_unreadable_title),
                        message = err.message ?: context.getString(R.string.video_read_error),
                        confirmText = context.getString(R.string.editor_pick_another_video),
                        dismissText = context.getString(R.string.close),
                        onConfirm = {
                            noticeDialog = null
                            openVideoPicker(targetPackId)
                        }
                    )
                }
            }
        }
    }

    SideEffect {
        videoPickerHolder.launch = { request -> videoPickerLauncher.launch(request) }
    }

    fun requestPickForPack(pack: StickerPack, kind: StickerPickKind) {
        if (pack.stickers.size >= StickerRepository.MAX_STICKERS_PER_PACK) {
            noticeDialog = NoticeDialogState(
                title = context.getString(R.string.pack_full_title),
                message = context.getString(
                    R.string.pack_full_message,
                    pack.name,
                    StickerRepository.MAX_STICKERS_PER_PACK
                )
            )
            return
        }

        pendingPickPackId = pack.identifier
        if (kind == StickerPickKind.STATIC_IMAGE) {
            imagePickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } else {
            openVideoPicker(pack.identifier)
        }
    }

    fun handleHomePickRequest(kind: StickerPickKind) {
        val availablePacks = packs.filter {
            it.stickers.size < StickerRepository.MAX_STICKERS_PER_PACK
        }
        when {
            availablePacks.isEmpty() -> {
                createPackPendingKind = kind
                showCreatePackDialog = true
            }
            availablePacks.size == 1 -> {
                val target = availablePacks.first()
                selectedPackId = target.identifier
                requestPickForPack(target, kind)
            }
            else -> {
                packChooserKind = kind
            }
        }
    }

    // Back stack: FAB menu (in PillsUpFabMenu) -> dialogs -> editors -> settings -> pack detail -> home
    BackHandler(enabled = showSettings && activeEditor == null) {
        showSettings = false
    }
    BackHandler(
        enabled = selectedPackId != null && !showSettings && activeEditor == null && !isFabMenuExpanded
    ) {
        audioPlayer.stop()
        selectedPackId = null
    }

    val isEditing = activeEditor != null
    val labelRegular = stringResource(R.string.fab_sticker_regular)
    val labelAnimated = stringResource(R.string.fab_sticker_animated)
    val fabOpenMenuHome = stringResource(R.string.fab_menu_home_desc)
    val fabOpenMenuPack = stringResource(R.string.fab_open_menu)
    val fabCloseMenu = stringResource(R.string.fab_close_menu)
    val fabStateExpanded = stringResource(R.string.fab_state_expanded)
    val fabStateCollapsed = stringResource(R.string.fab_state_collapsed)

    // Root Box wraps Scaffold so PillsUpFabMenu scrim covers TopAppBar & body completely
    Box(modifier = Modifier.fillMaxSize()) {
        if (isEditing) {
            when (val editor = activeEditor) {
                is ActiveEditor.Image -> {
                    ImageEditorScreen(
                        imageUri = editor.imageUri,
                        packId = editor.packId,
                        repository = repository,
                        onSaved = { updatedPack ->
                            activeEditor = null
                            packs = if (packs.any { it.identifier == updatedPack.identifier }) {
                                packs.map { if (it.identifier == updatedPack.identifier) updatedPack else it }
                            } else {
                                packs + updatedPack
                            }
                            selectedPackId = updatedPack.identifier
                            refresh()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.sticker_saved)
                                )
                            }
                        },
                        onCancel = { activeEditor = null }
                    )
                }
                is ActiveEditor.Video -> {
                    VideoEditorScreen(
                        videoUri = editor.videoUri,
                        packId = editor.packId,
                        repository = repository,
                        onSaved = { updatedPack ->
                            activeEditor = null
                            packs = if (packs.any { it.identifier == updatedPack.identifier }) {
                                packs.map { if (it.identifier == updatedPack.identifier) updatedPack else it }
                            } else {
                                packs + updatedPack
                            }
                            selectedPackId = updatedPack.identifier
                            refresh()
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.sticker_saved)
                                )
                            }
                        },
                        onCancel = { activeEditor = null },
                        onPickAnotherVideo = {
                            openVideoPicker(editor.packId)
                        }
                    )
                }
                null -> Unit
            }
        } else if (showSettings) {
            val usage = storageUsage
            val storageSummaryText = if (usage == null) {
                stringResource(R.string.settings_storage_calculating)
            } else {
                stringResource(
                    R.string.settings_storage_usage,
                    StorageHygiene.formatBytes(usage.totalBytes)
                )
            }
            val cacheSummaryText = if (usage == null) {
                stringResource(R.string.settings_storage_calculating)
            } else {
                StorageHygiene.formatBytes(usage.cacheBytes)
            }

            SettingsScreen(
                themeMode = themeMode,
                onThemeModeChange = { mode -> appSettings.setThemeMode(mode) },
                selectedLanguage = selectedLanguage,
                onLanguageChange = { lang ->
                    selectedLanguage = lang
                    appSettings.setLanguage(lang)
                },
                customFonts = customFonts,
                onAddFontClick = {
                    runCatching { fontPickerLauncher.launch("*/*") }
                        .onFailure { err ->
                            Log.w(TAG, "Unable to launch font picker", err)
                            noticeDialog = NoticeDialogState(
                                title = context.getString(R.string.font_picker_unavailable_title),
                                message = context.getString(R.string.font_picker_unavailable_message)
                            )
                        }
                },
                onDeleteFont = { font ->
                    scope.launch {
                        val appCtx = context.applicationContext
                        val (deleted, updatedFonts, updatedUsage) = withContext(Dispatchers.IO) {
                            val removed = repository.deleteCustomFont(font.name)
                            if (removed) {
                                StickerTextRenderer.sharedTypefaceCache.invalidate(font.absolutePath)
                            }
                            Triple(
                                removed,
                                repository.getCustomFonts(),
                                StorageHygiene.measureStorage(appCtx)
                            )
                        }
                        customFonts = updatedFonts
                        storageUsage = updatedUsage
                        if (deleted) {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.font_deleted)
                            )
                        }
                    }
                },
                storageSummaryText = storageSummaryText,
                cacheSummaryText = cacheSummaryText,
                isResetting = isResetting,
                onClearCacheClick = {
                    scope.launch {
                        val appCtx = context.applicationContext
                        val (freed, updatedUsage) = withContext(Dispatchers.IO) {
                            val bytes = StorageHygiene.clearTempCache(appCtx) {
                                StickerImageLoader.clearAll(appCtx)
                            }
                            bytes to StorageHygiene.measureStorage(appCtx)
                        }
                        storageUsage = updatedUsage
                        snackbarHostState.showSnackbar(
                            context.getString(
                                R.string.settings_cache_cleared,
                                StorageHygiene.formatBytes(freed)
                            )
                        )
                    }
                },
                onDeleteAllDataConfirm = {
                    if (isResetting) return@SettingsScreen
                    isResetting = true
                    audioPlayer.stop()
                    scope.launch {
                        val appCtx = context.applicationContext
                        val outcome = withContext(Dispatchers.IO) {
                            val cleared = StorageHygiene.resetAllData(
                                context = appCtx,
                                repository = repository,
                                onStopAudio = {},
                                onClearCaches = {
                                    StickerImageLoader.clearAll(appCtx)
                                    VideoThumbnailExtractor.clearCache()
                                    StickerTextRenderer.sharedTypefaceCache.clearCache()
                                }
                            )
                            ResetOutcome(
                                ok = cleared,
                                packs = repository.getStickerPacksResult().getOrDefault(emptyList()),
                                fonts = repository.getCustomFonts(),
                                usage = StorageHygiene.measureStorage(appCtx)
                            )
                        }
                        isResetting = false
                        selectedPackId = null
                        viewingSticker = null
                        packs = outcome.packs
                        loadError = null
                        customFonts = outcome.fonts
                        storageUsage = outcome.usage
                        snackbarHostState.showSnackbar(
                            context.getString(
                                if (outcome.ok) {
                                    R.string.settings_all_data_deleted
                                } else {
                                    R.string.settings_reset_failed
                                }
                            )
                        )
                    }
                },
                onBack = { showSettings = false },
                isImportingFont = isImportingFont,
                snackbarHostState = snackbarHostState
            )
        } else {
            val currentPack = selectedPack
            Scaffold(
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.padding(bottom = 84.dp)
                    )
                },
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    if (currentPack == null) {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    if (packs.isNotEmpty()) {
                                        Text(
                                            text = stringResource(
                                                R.string.home_pack_count_format,
                                                packs.size
                                            ),
                                            style = MaterialTheme.typography.bodySmall.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = {
                                        createPackPendingKind = null
                                        showCreatePackDialog = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CreateNewFolder,
                                        contentDescription = stringResource(R.string.home_new_pack)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        audioPlayer.stop()
                                        isFabMenuExpanded = false
                                        showSettings = true
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = stringResource(R.string.settings_desc)
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                titleContentColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    } else {
                        TopAppBar(
                            navigationIcon = {
                                IconButton(
                                    onClick = {
                                        audioPlayer.stop()
                                        isFabMenuExpanded = false
                                        selectedPackId = null
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = stringResource(R.string.back)
                                    )
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        text = currentPack.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.by_publisher_format,
                                            currentPack.publisher
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            actions = {
                                FilledTonalButton(
                                    onClick = { startExport(currentPack) },
                                    enabled = !isExporting,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.padding(end = 4.dp)
                                ) {
                                    if (isExporting) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.export_to_wa),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                Box {
                                    IconButton(onClick = { showPackMenu = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = stringResource(
                                                R.string.pack_options_desc
                                            )
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showPackMenu,
                                        onDismissRequest = { showPackMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.rename_pack)) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Edit, contentDescription = null)
                                            },
                                            onClick = {
                                                showPackMenu = false
                                                packToRename = currentPack
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    stringResource(R.string.delete),
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            onClick = {
                                                showPackMenu = false
                                                packToDelete = currentPack
                                            }
                                        )
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                titleContentColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (currentPack == null) {
                        HomeScreen(
                            packs = packs,
                            isLoading = isLoadingPacks,
                            loadError = loadError,
                            onRetryLoad = { refresh() },
                            onPackClick = { pack ->
                                audioPlayer.stop()
                                isFabMenuExpanded = false
                                selectedPackId = pack.identifier
                            },
                            onRenamePackClick = { pack -> packToRename = pack },
                            onDeletePackClick = { pack -> packToDelete = pack },
                            onCreatePackClick = {
                                createPackPendingKind = null
                                showCreatePackDialog = true
                            }
                        )
                    } else {
                        PackDetailScreen(
                            pack = currentPack,
                            playingStickerId = playingStickerId,
                            isAudioPlaying = isAudioPlaying,
                            onStickerClick = { sticker -> viewingSticker = sticker },
                            onToggleAudio = { sticker ->
                                val audioPath = sticker.audioPath
                                if (sticker.hasAudio && !audioPath.isNullOrBlank()) {
                                    audioPlayer.togglePlay(
                                        stickerId = sticker.id,
                                        audioPath = audioPath,
                                        loop = false
                                    )
                                }
                            },
                            onDeleteStickerClick = { stickerId ->
                                stickerToDelete = currentPack.identifier to stickerId
                            }
                        )
                    }
                }
            }

            // Pills Up FAB Menu overlaid directly on root Box (NEVER inside Scaffold FAB slot!)
            val fabOptions = if (currentPack == null) {
                listOf(
                    PillsUpOption(
                        id = "regular_sticker",
                        label = labelRegular,
                        icon = Icons.Rounded.Image,
                        onClick = { handleHomePickRequest(StickerPickKind.STATIC_IMAGE) }
                    ),
                    PillsUpOption(
                        id = "animated_sticker",
                        label = labelAnimated,
                        icon = Icons.Rounded.Videocam,
                        onClick = { handleHomePickRequest(StickerPickKind.ANIMATED_VIDEO) }
                    )
                )
            } else {
                listOf(
                    PillsUpOption(
                        id = "regular_sticker",
                        label = labelRegular,
                        icon = Icons.Rounded.Image,
                        onClick = { requestPickForPack(currentPack, StickerPickKind.STATIC_IMAGE) }
                    ),
                    PillsUpOption(
                        id = "animated_sticker",
                        label = labelAnimated,
                        icon = Icons.Rounded.Videocam,
                        onClick = { requestPickForPack(currentPack, StickerPickKind.ANIMATED_VIDEO) }
                    )
                )
            }

            val openDesc = if (currentPack == null) fabOpenMenuHome else fabOpenMenuPack
            PillsUpFabMenu(
                expanded = isFabMenuExpanded,
                onExpandedChange = { isFabMenuExpanded = it },
                options = fabOptions,
                fabContentDescription = openDesc,
                openMenuDescription = openDesc,
                closeMenuDescription = fabCloseMenu,
                expandedStateDescription = fabStateExpanded,
                collapsedStateDescription = fabStateCollapsed
            )
        }

        if (isInspectingVideo) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.video_checking_title)) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text(stringResource(R.string.video_checking_message))
                    }
                },
                confirmButton = {},
                shape = MaterialTheme.shapes.extraLarge,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        }
    }

    // Enlarged Sticker Detail Modal
    val detailSticker = viewingSticker
    val detailPack = selectedPack
    if (detailSticker != null && detailPack != null) {
        val isThisPlaying = isAudioPlaying && playingStickerId == detailSticker.id
        AlertDialog(
            onDismissRequest = {
                audioPlayer.stop()
                viewingSticker = null
            },
            title = {
                Text(
                    text = stringResource(R.string.sticker_detail_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val previewShape = RoundedCornerShape(12.dp)
                    val previewInnerShape = RoundedCornerShape(8.dp)
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(previewShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                shape = previewShape
                            )
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedStickerPreview(
                            filePath = detailSticker.filePath,
                            contentDescription = stringResource(
                                R.string.sticker_preview_desc,
                                detailSticker.emojis.joinToString(" ")
                            ),
                            cacheBustToken = 0L,
                            itemVersionToken = null,
                            errorLabel = stringResource(R.string.sticker_load_failed),
                            clipShape = previewInnerShape,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PackMetaBadge(
                            text = if (detailSticker.isAnimated) {
                                stringResource(R.string.pack_type_animated)
                            } else {
                                stringResource(R.string.pack_type_static)
                            },
                            containerColor = if (detailSticker.isAnimated) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (detailSticker.isAnimated) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            icon = if (detailSticker.isAnimated) {
                                Icons.Rounded.AutoAwesomeMotion
                            } else {
                                Icons.Rounded.Image
                            }
                        )
                        if (detailSticker.emojis.isNotEmpty()) {
                            PackMetaBadge(
                                text = detailSticker.emojis.joinToString(" "),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    val sizeKb by produceState<Long?>(
                        initialValue = null,
                        detailSticker.filePath,
                        detailPack.imageDataVersion
                    ) {
                        value = withContext(Dispatchers.IO) {
                            val f = File(detailSticker.filePath)
                            if (f.exists()) f.length() / 1024L else null
                        }
                    }
                    val currentSizeKb = sizeKb
                    Text(
                        text = if (currentSizeKb != null) {
                            stringResource(
                                R.string.sticker_detail_meta_pack_size_format,
                                detailPack.name,
                                currentSizeKb
                            )
                        } else {
                            stringResource(
                                R.string.sticker_detail_meta_pack_format,
                                detailPack.name
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (detailSticker.hasAudio && !detailSticker.audioPath.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = {
                                audioPlayer.togglePlay(
                                    stickerId = detailSticker.id,
                                    audioPath = detailSticker.audioPath,
                                    loop = false
                                )
                            },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isThisPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val durText = if (detailSticker.audioDurationMs > 0L) {
                                stringResource(
                                    R.string.sticker_audio_duration_format,
                                    detailSticker.audioDurationMs / 1000f
                                )
                            } else {
                                null
                            }
                            val audioBtnText = when {
                                isThisPlaying && durText != null ->
                                    stringResource(R.string.sticker_audio_stop_button_dur, durText)
                                isThisPlaying ->
                                    stringResource(R.string.sticker_audio_stop_button)
                                durText != null ->
                                    stringResource(R.string.sticker_audio_play_button_dur, durText)
                                else ->
                                    stringResource(R.string.sticker_audio_play_button)
                            }
                            Text(audioBtnText)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        audioPlayer.stop()
                        viewingSticker = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.close))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        audioPlayer.stop()
                        stickerToDelete = detailPack.identifier to detailSticker.id
                        viewingSticker = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    }

    // Delete Sticker Confirmation
    val pendingDeleteSticker = stickerToDelete
    if (pendingDeleteSticker != null) {
        ExpressiveConfirmDialog(
            title = stringResource(R.string.delete_sticker_title),
            message = stringResource(R.string.delete_sticker_message),
            confirmText = stringResource(R.string.delete),
            isDestructive = true,
            onConfirm = {
                val (packId, stickerId) = pendingDeleteSticker
                if (playingStickerId == stickerId) {
                    audioPlayer.stop()
                }
                stickerToDelete = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repository.deleteSticker(packId, stickerId)
                    }
                    result
                        .onSuccess { updatedPack ->
                            packs = packs.map {
                                if (it.identifier == updatedPack.identifier) updatedPack else it
                            }
                            selectedPackId = updatedPack.identifier
                            refresh()
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.delete_sticker_success)
                            )
                        }
                        .onFailure { err ->
                            Log.e(TAG, "Failed to delete sticker '$stickerId'", err)
                            noticeDialog = NoticeDialogState(
                                title = context.getString(R.string.delete_sticker_failed_title),
                                message = err.message
                                    ?: context.getString(R.string.delete_sticker_failed_message)
                            )
                        }
                }
            },
            onDismiss = { stickerToDelete = null }
        )
    }

    // Rename Pack Dialog
    val pendingRenamePack = packToRename
    if (pendingRenamePack != null) {
        RenamePackDialog(
            initialName = pendingRenamePack.name,
            onDismiss = { packToRename = null },
            onConfirm = { newName ->
                val trimmed = newName.trim()
                if (trimmed == pendingRenamePack.name) {
                    packToRename = null
                    return@RenamePackDialog
                }
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repository.renamePack(pendingRenamePack.identifier, trimmed)
                    }
                    result
                        .onSuccess { updatedPack ->
                            packs = packs.map {
                                if (it.identifier == updatedPack.identifier) updatedPack else it
                            }
                            packToRename = null
                            refresh()
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.rename_pack_success)
                            )
                        }
                        .onFailure { err ->
                            Log.e(TAG, "Failed to rename pack '${pendingRenamePack.identifier}'", err)
                            noticeDialog = NoticeDialogState(
                                title = context.getString(R.string.rename_pack_failed_title),
                                message = err.message
                                    ?: context.getString(R.string.rename_pack_failed_message)
                            )
                        }
                }
            }
        )
    }

    // Delete Pack Confirmation
    val pendingDeletePack = packToDelete
    if (pendingDeletePack != null) {
        ExpressiveConfirmDialog(
            title = stringResource(R.string.delete_pack_title, pendingDeletePack.name),
            message = stringResource(R.string.delete_pack_message, pendingDeletePack.stickers.size),
            confirmText = stringResource(R.string.delete),
            isDestructive = true,
            onConfirm = {
                audioPlayer.stop()
                packToDelete = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repository.deletePack(pendingDeletePack.identifier)
                    }
                    result
                        .onSuccess {
                            if (selectedPackId == pendingDeletePack.identifier) {
                                selectedPackId = null
                            }
                            refresh()
                            snackbarHostState.showSnackbar(
                                context.getString(
                                    R.string.delete_pack_success,
                                    pendingDeletePack.name
                                )
                            )
                        }
                        .onFailure { err ->
                            Log.e(TAG, "Failed to delete pack '${pendingDeletePack.identifier}'", err)
                            noticeDialog = NoticeDialogState(
                                title = context.getString(R.string.delete_pack_failed_title),
                                message = err.message
                                    ?: context.getString(R.string.delete_pack_failed_message)
                            )
                        }
                }
            },
            onDismiss = { packToDelete = null }
        )
    }

    // Create Pack Dialog
    if (showCreatePackDialog) {
        CreatePackDialog(
            onDismiss = {
                showCreatePackDialog = false
                createPackPendingKind = null
            },
            onCreate = { name, author ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repository.createPack(name = name, publisher = author, animated = false)
                    }
                    result
                        .onSuccess { newPack ->
                            val pendingKind = createPackPendingKind
                            showCreatePackDialog = false
                            createPackPendingKind = null
                            packs = if (packs.any { it.identifier == newPack.identifier }) {
                                packs.map { if (it.identifier == newPack.identifier) newPack else it }
                            } else {
                                packs + newPack
                            }
                            selectedPackId = newPack.identifier
                            refresh()
                            if (pendingKind != null) {
                                requestPickForPack(newPack, pendingKind)
                            }
                        }
                        .onFailure { err ->
                            Log.e(TAG, "Failed to create pack", err)
                            noticeDialog = NoticeDialogState(
                                title = context.getString(R.string.create_pack_failed_title),
                                message = err.message
                                    ?: context.getString(R.string.create_pack_failed_message)
                            )
                        }
                }
            }
        )
    }

    // Pack Chooser Dialog (when picking sticker from Home screen and multiple packs have space)
    val chooserKind = packChooserKind
    if (chooserKind != null) {
        val matchingPacks = packs.filter {
            it.stickers.size < StickerRepository.MAX_STICKERS_PER_PACK
        }
        AlertDialog(
            onDismissRequest = { packChooserKind = null },
            title = { Text(stringResource(R.string.choose_pack_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    matchingPacks.forEach { pack ->
                        val typeMeta = packTypeMeta(pack)
                        Surface(
                            onClick = {
                                packChooserKind = null
                                selectedPackId = pack.identifier
                                requestPickForPack(pack, chooserKind)
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pack.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.pack_count_with_type_max_format,
                                            pack.stickers.size,
                                            StickerRepository.MAX_STICKERS_PER_PACK,
                                            stringResource(typeMeta.labelResId)
                                        ),
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        packChooserKind = null
                        createPackPendingKind = chooserKind
                        showCreatePackDialog = true
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.home_create_pack))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { packChooserKind = null },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    }

    // WhatsApp Target Chooser (WhatsApp vs WhatsApp Business)
    val targets = exportTargetsToChoose
    val targetPack = packPendingExport
    if (targets != null && targetPack != null) {
        AlertDialog(
            onDismissRequest = {
                exportTargetsToChoose = null
                packPendingExport = null
            },
            title = { Text(stringResource(R.string.export_choose_wa_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    targets.forEach { target ->
                        Surface(
                            onClick = {
                                exportTargetsToChoose = null
                                packPendingExport = null
                                isExporting = true
                                exportLauncher(targetPack, target.packageName)
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = target.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        exportTargetsToChoose = null
                        packPendingExport = null
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    }

    // General Validation / Error Notice Dialog
    val activeNotice = noticeDialog
    if (activeNotice != null) {
        ExpressiveValidationAlertDialog(
            title = activeNotice.title,
            message = activeNotice.message,
            reasons = activeNotice.reasons,
            confirmText = activeNotice.confirmText ?: stringResource(R.string.ok),
            dismissText = activeNotice.dismissText,
            onConfirm = activeNotice.onConfirm,
            onDismiss = { noticeDialog = null },
            icon = Icons.Rounded.WarningAmber
        )
    }
}

@Composable
private fun PackTypeBadge(typeMeta: PackTypeMeta) {
    val containerColor = when {
        typeMeta.isEmpty -> MaterialTheme.colorScheme.surfaceContainerHigh
        typeMeta.isMixed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        typeMeta.isAnimated -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        typeMeta.isEmpty -> MaterialTheme.colorScheme.onSurfaceVariant
        typeMeta.isMixed -> MaterialTheme.colorScheme.primary
        typeMeta.isAnimated -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    PackMetaBadge(
        text = stringResource(typeMeta.labelResId),
        containerColor = containerColor,
        contentColor = contentColor
    )
}

@Composable
fun HomeScreen(
    packs: List<StickerPack>,
    isLoading: Boolean,
    loadError: String?,
    onRetryLoad: () -> Unit,
    onPackClick: (StickerPack) -> Unit,
    onRenamePackClick: (StickerPack) -> Unit,
    onDeletePackClick: (StickerPack) -> Unit,
    onCreatePackClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (!loadError.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null)
                    Text(
                        text = loadError,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRetryLoad) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.reload)
                        )
                    }
                }
            }
        }

        if (isLoading && packs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
            }
        } else if (packs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 32.dp, end = 32.dp, top = 32.dp, bottom = 104.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(80.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Collections,
                            contentDescription = null,
                            modifier = Modifier.size(38.dp),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Text(
                        text = stringResource(R.string.home_empty_title),
                        style = MaterialTheme.typography.headlineSmall,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.home_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = onCreatePackClick,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.home_create_pack))
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = 104.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = packs,
                    key = { it.identifier },
                    contentType = { "pack_card" }
                ) { pack ->
                    PackCard(
                        pack = pack,
                        onClick = { onPackClick(pack) },
                        onRenameClick = { onRenamePackClick(pack) },
                        onDeleteClick = { onDeletePackClick(pack) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PackCard(
    pack: StickerPack,
    onClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val firstStickerPath = pack.stickers.firstOrNull()?.filePath.orEmpty()
    val thumbPath by produceState(
        initialValue = pack.trayImageFile.ifBlank { firstStickerPath },
        pack.trayImageFile,
        firstStickerPath,
        pack.imageDataVersion
    ) {
        value = withContext(Dispatchers.IO) {
            val tray = pack.trayImageFile
            if (tray.isNotBlank() && File(tray).let { it.exists() && it.length() > 0L }) {
                tray
            } else {
                firstStickerPath
            }
        }
    }
    val hasAnyAudio = remember(pack.stickers) {
        pack.stickers.any { it.hasAudio && !it.audioPath.isNullOrBlank() }
    }
    val typeMeta = remember(pack.stickers) { packTypeMeta(pack) }
    val readyForWa = pack.stickers.size in StickerRepository.MIN_STICKERS_PER_PACK..StickerRepository.MAX_STICKERS_PER_PACK
    val thumbShape = RoundedCornerShape(8.dp)
    val thumbInnerShape = RoundedCornerShape(7.dp)
    var showCardMenu by remember { mutableStateOf(false) }

    ElevatedCard(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(thumbShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        shape = thumbShape
                    )
                    .padding(1.dp)
            ) {
                AnimatedStickerPreview(
                    filePath = thumbPath,
                    contentDescription = stringResource(R.string.pack_icon_desc, pack.name),
                    cacheBustToken = pack.imageDataVersion,
                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    placeholderIcon = if (typeMeta.isAnimated) Icons.Rounded.AutoAwesomeMotion else Icons.Rounded.Collections,
                    errorLabel = if (typeMeta.isEmpty || thumbPath.isBlank()) {
                        null
                    } else {
                        stringResource(R.string.sticker_load_failed)
                    },
                    clipShape = thumbInnerShape,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = pack.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.by_publisher_format, pack.publisher),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box {
                        IconButton(onClick = { showCardMenu = true }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.pack_more_options_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showCardMenu,
                            onDismissRequest = { showCardMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rename_pack)) },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Edit, contentDescription = null)
                                },
                                onClick = {
                                    showCardMenu = false
                                    onRenameClick()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showCardMenu = false
                                    onDeleteClick()
                                }
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PackMetaBadge(
                        text = stringResource(
                            R.string.pack_count_max_format,
                            pack.stickers.size,
                            StickerRepository.MAX_STICKERS_PER_PACK
                        ),
                        containerColor = if (readyForWa) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (readyForWa) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textStyle = MaterialTheme.typography.labelSmall.tabular()
                    )
                    PackTypeBadge(typeMeta = typeMeta)
                    if (hasAnyAudio) {
                        PackMetaBadge(
                            text = stringResource(R.string.pack_audio_badge),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            icon = Icons.AutoMirrored.Rounded.VolumeUp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PackDetailScreen(
    pack: StickerPack,
    playingStickerId: String?,
    isAudioPlaying: Boolean,
    onStickerClick: (StickerItem) -> Unit,
    onToggleAudio: (StickerItem) -> Unit,
    onDeleteStickerClick: (String) -> Unit
) {
    val audioCount = remember(pack.stickers) {
        pack.stickers.count { it.hasAudio && !it.audioPath.isNullOrBlank() }
    }
    val typeMeta = remember(pack.stickers) { packTypeMeta(pack) }
    val firstStickerPath = pack.stickers.firstOrNull()?.filePath.orEmpty()
    val thumbPath by produceState(
        initialValue = pack.trayImageFile.ifBlank { firstStickerPath },
        pack.trayImageFile,
        firstStickerPath,
        pack.imageDataVersion
    ) {
        value = withContext(Dispatchers.IO) {
            val tray = pack.trayImageFile
            if (tray.isNotBlank() && File(tray).let { it.exists() && it.length() > 0L }) {
                tray
            } else {
                firstStickerPath
            }
        }
    }
    val remainingForWa = (StickerRepository.MIN_STICKERS_PER_PACK - pack.stickers.size).coerceAtLeast(0)
    val thumbShape = RoundedCornerShape(8.dp)
    val thumbInnerShape = RoundedCornerShape(7.dp)
    val cellShape = RoundedCornerShape(8.dp)
    val cellInnerShape = RoundedCornerShape(7.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(thumbShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            shape = thumbShape
                        )
                        .padding(1.dp)
                ) {
                    AnimatedStickerPreview(
                        filePath = thumbPath,
                        contentDescription = stringResource(R.string.pack_tray_icon_desc, pack.name),
                        cacheBustToken = pack.imageDataVersion,
                        backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        placeholderIcon = if (typeMeta.isAnimated) Icons.Rounded.AutoAwesomeMotion else Icons.Rounded.Collections,
                        errorLabel = if (typeMeta.isEmpty || thumbPath.isBlank()) {
                            null
                        } else {
                            stringResource(R.string.sticker_load_failed)
                        },
                        clipShape = thumbInnerShape,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PackMetaBadge(
                            text = stringResource(
                                R.string.pack_count_max_format,
                                pack.stickers.size,
                                StickerRepository.MAX_STICKERS_PER_PACK
                            ),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            textStyle = MaterialTheme.typography.labelSmall.tabular()
                        )
                        PackTypeBadge(typeMeta = typeMeta)
                        if (audioCount > 0) {
                            PackMetaBadge(
                                text = stringResource(R.string.pack_audio_count_format, audioCount),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                textStyle = MaterialTheme.typography.labelSmall.tabular()
                            )
                        }
                    }
                    Text(
                        text = if (remainingForWa > 0) {
                            stringResource(R.string.pack_need_more_stickers, remainingForWa)
                        } else {
                            stringResource(R.string.pack_ready_to_export)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (pack.stickers.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 88.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Collections,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stringResource(R.string.pack_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.pack_empty_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 104.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = pack.stickers,
                    key = { it.id },
                    contentType = { "sticker_cell" }
                ) { sticker ->
                    val hasAudio = sticker.hasAudio && !sticker.audioPath.isNullOrBlank()
                    val isThisPlaying = hasAudio && isAudioPlaying && playingStickerId == sticker.id
                    val emojiText = remember(sticker.emojis) {
                        sticker.emojis.joinToString(" ")
                    }
                    val deleteDesc = stringResource(R.string.delete)
                    val audioDesc = if (isThisPlaying) {
                        stringResource(R.string.audio_mute_desc)
                    } else {
                        stringResource(R.string.audio_unmute_desc)
                    }

                    Surface(
                        onClick = { onStickerClick(sticker) },
                        shape = cellShape,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(cellShape)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AnimatedStickerPreview(
                                filePath = sticker.filePath,
                                contentDescription = stringResource(
                                    R.string.sticker_item_desc,
                                    emojiText
                                ),
                                cacheBustToken = 0L,
                                itemVersionToken = null,
                                errorLabel = stringResource(R.string.sticker_load_failed),
                                clipShape = cellInnerShape,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(1.dp)
                            )

                            // Compact corner delete icon with generous non-colliding tap region
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(42.dp)
                                    .semantics {
                                        role = Role.Button
                                        contentDescription = deleteDesc
                                    }
                                    .clickable { onDeleteStickerClick(sticker.id) },
                                contentAlignment = Alignment.TopEnd
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.56f))
                                        .border(
                                            width = 0.5.dp,
                                            color = Color.White.copy(alpha = 0.28f),
                                            shape = CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }

                            // Compact animated icon badge
                            if (sticker.isAnimated) {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.62f),
                                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.24f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesomeMotion,
                                        contentDescription = stringResource(R.string.pack_type_animated),
                                        tint = Color.White,
                                        modifier = Modifier
                                            .padding(4.dp)
                                            .size(12.dp)
                                    )
                                }
                            }

                            // Compact audio preview toggle (default muted VolumeOff <-> VolumeUp)
                            if (hasAudio) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(42.dp)
                                        .semantics {
                                            role = Role.Button
                                            contentDescription = audioDesc
                                        }
                                        .clickable { onToggleAudio(sticker) },
                                    contentAlignment = Alignment.BottomEnd
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isThisPlaying) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            Color.Black.copy(alpha = 0.62f)
                                        },
                                        contentColor = if (isThisPlaying) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            Color.White
                                        },
                                        modifier = Modifier
                                            .padding(4.dp)
                                            .size(28.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isThisPlaying) {
                                                    Icons.AutoMirrored.Rounded.VolumeUp
                                                } else {
                                                    Icons.AutoMirrored.Rounded.VolumeOff
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CreatePackDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, author: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var hasInteracted by remember { mutableStateOf(false) }
    val trimmedName = name.trim()
    val defaultPublisher = stringResource(R.string.pack_publisher_default)
    val nameValidationError = when (StickerRepository.validatePackNameError(name)) {
        PackNameError.EMPTY -> stringResource(R.string.pack_name_empty_error)
        PackNameError.TOO_LONG -> stringResource(
            R.string.pack_name_too_long_error,
            StickerRepository.MAX_PACK_NAME_LENGTH
        )
        PackNameError.CONTROL_CHARS -> stringResource(R.string.pack_name_control_chars_error)
        null -> null
    }
    val visibleError = if (hasInteracted) nameValidationError else null
    val canCreate = nameValidationError == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.create_pack_title),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        hasInteracted = true
                    },
                    label = { Text(stringResource(R.string.pack_name_label)) },
                    singleLine = true,
                    isError = visibleError != null,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    supportingText = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = visibleError.orEmpty(),
                                color = if (visibleError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    Color.Transparent
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = stringResource(
                                    R.string.pack_name_counter,
                                    trimmedName.length,
                                    StickerRepository.MAX_PACK_NAME_LENGTH
                                ),
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = if (trimmedName.length > StickerRepository.MAX_PACK_NAME_LENGTH) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text(stringResource(R.string.pack_publisher_label)) },
                    placeholder = { Text(defaultPublisher) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            hasInteracted = true
                            if (canCreate) {
                                onCreate(trimmedName, author.trim().ifBlank { defaultPublisher })
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    hasInteracted = true
                    if (canCreate) {
                        onCreate(trimmedName, author.trim().ifBlank { defaultPublisher })
                    }
                },
                enabled = canCreate,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.create_pack_submit))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    )
}

private data class ResetOutcome(
    val ok: Boolean,
    val packs: List<StickerPack>,
    val fonts: List<File>,
    val usage: StorageUsage
)

private suspend fun probeVideoDurationMs(context: Context, uri: Uri): Result<Long> =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val rawDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durationMs = rawDuration?.toLongOrNull()
            if (durationMs == null || durationMs <= 0L) {
                Result.failure(IllegalArgumentException(context.getString(R.string.video_read_error)))
            } else {
                Result.success(durationMs)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read video metadata duration for $uri", e)
            Result.failure(
                IllegalArgumentException(
                    e.message ?: context.getString(R.string.video_read_error),
                    e
                )
            )
        } finally {
            try {
                retriever.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing MediaMetadataRetriever: ${e.message}")
            }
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
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name.trim()
                }
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Failed querying DISPLAY_NAME for $uri: ${e.message}")
    }

    val lastSegment = uri.lastPathSegment?.substringAfterLast('/')?.trim()
    if (!lastSegment.isNullOrBlank() && lastSegment.contains('.')) {
        return lastSegment
    }
    val mime = context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)
    return when {
        mime?.contains("otf") == true || mime?.contains("opentype") == true -> "imported_font.otf"
        mime?.contains("ttf") == true || mime?.contains("truetype") == true -> "imported_font.ttf"
        else -> lastSegment
    }
}
