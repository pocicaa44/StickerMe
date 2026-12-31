package com.example.stickerme.ui.editor.shared

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.stickerme.utils.DurationValidator
import java.util.IllegalFormatException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

private const val DEFAULT_AUDIO_WINDOW_MS = 30_000L
private const val LONG_AUDIO_THRESHOLD_MS = 60_000L
private const val AUDIO_NUDGE_STEP_MS = 15_000L
private const val FALLBACK_BAR_COUNT = 48
private const val FALLBACK_BAR_AMPLITUDE = 0.22f
private const val MIN_BAR_AMPLITUDE = 0.08f
private const val SECONDS_PER_MINUTE = 60L
private const val MILLIS_PER_SECOND = 1000L
private const val INACTIVE_BAR_ALPHA = 0.34f
private const val UNPLAYED_ACTIVE_BAR_ALPHA = 0.62f
private const val SELECTION_FILL_ALPHA = 0.14f
private const val SCRIM_ALPHA = 0.28f
private const val PLAYHEAD_HALO_ALPHA = 0.55f
private const val BAR_WIDTH_FRACTION = 0.58f
private const val BAR_VERTICAL_PADDING_FRACTION = 0.80f
private const val OVERVIEW_TICK_COUNT = 3
private const val OVERVIEW_DIVISOR = 4f
private const val OVERVIEW_TICK_ALPHA = 0.28f
private const val OVERVIEW_VP_FILL_ALPHA = 0.14f
private const val OVERVIEW_VP_STROKE_ALPHA = 0.72f
private const val DISABLED_ICON_ALPHA = 0.32f
private const val HANDLE_GRIP_TOP = 0.28f
private const val HANDLE_GRIP_BOTTOM = 0.72f

private enum class AudioTrimDragMode {
    NONE,
    LEFT_HANDLE,
    RIGHT_HANDLE,
    SLIDE_WINDOW
}

/**
 * Immutable UI state for an attached audio clip rendered in [AudioTrimmerBar].
 *
 * Implements explicit [equals] and [hashCode] using [FloatArray.contentEquals] and
 * [FloatArray.contentHashCode] so Compose skips recomposition accurately when waveform data
 * is unchanged.
 */
@Immutable
data class AudioClipState(
    val uri: Uri,
    val displayName: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val waveform: FloatArray = FloatArray(0),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioClipState) return false
        return uri == other.uri &&
            displayName == other.displayName &&
            sourceDurationMs == other.sourceDurationMs &&
            trimStartMs == other.trimStartMs &&
            trimEndMs == other.trimEndMs &&
            waveform.contentEquals(other.waveform) &&
            isLoading == other.isLoading &&
            errorMessage == other.errorMessage
    }

    override fun hashCode(): Int {
        var result = uri.hashCode()
        result = 31 * result + displayName.hashCode()
        result = 31 * result + sourceDurationMs.hashCode()
        result = 31 * result + trimStartMs.hashCode()
        result = 31 * result + trimEndMs.hashCode()
        result = 31 * result + waveform.contentHashCode()
        result = 31 * result + isLoading.hashCode()
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

/**
 * Localizable text labels for [AudioTrimmerBar] with concise English defaults.
 */
@Immutable
data class AudioTrimmerLabels(
    val playDescription: String = "Play audio preview",
    val pauseDescription: String = "Pause audio preview",
    val replaceLabel: String = "Replace",
    val removeLabel: String = "Remove",
    val loadingLabel: String = "Loading waveform...",
    val rangeFormat: String = "%1\$s – %2\$s (%3\$s / 10.0s max)",
    val mutedLabel: String = "Muted",
    val originalLabel: String = "Original",
    val customLabel: String = "Custom",
    val shiftLeftDescription: String = "Shift window back 15s",
    val shiftRightDescription: String = "Shift window forward 15s",
    val fallbackTrackName: String = "Audio clip"
)

/**
 * Responsive waveform audio trimmer supporting sources up to 30 minutes with a `0.5s`–`10.0s`
 * trim range.
 *
 * - Reads [playheadProvider] exclusively inside [Canvas] draw lambdas to keep playback at 0
 *   recompositions per frame.
 * - Uses a windowed `30s` viewport with an overview jump scrubber and `15s` nudge buttons when
 *   [AudioClipState.sourceDurationMs] exceeds `60s`.
 * - Pads the draggable waveform strip by `24.dp` horizontally with `systemGestureExclusion()`
 *   and `>= 48.dp` handle hit targets.
 */
@Composable
fun AudioTrimmerBar(
    state: AudioClipState,
    playheadProvider: () -> Long,
    isPlaying: Boolean,
    enabled: Boolean = true,
    windowStartMs: Long = 0L,
    windowDurationMs: Long = DEFAULT_AUDIO_WINDOW_MS,
    labels: AudioTrimmerLabels = AudioTrimmerLabels(),
    onTogglePlay: () -> Unit,
    onDragStart: () -> Unit = {},
    onRangeChanged: (startMs: Long, endMs: Long) -> Unit,
    onDragEnd: (startMs: Long, endMs: Long) -> Unit = { _, _ -> },
    onWindowJump: (newWindowStartMs: Long) -> Unit = {},
    onReplaceAudio: () -> Unit,
    onRemoveAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val sourceDurationMs = state.sourceDurationMs.coerceAtLeast(0L)
    val isLongAudio = sourceDurationMs > LONG_AUDIO_THRESHOLD_MS
    val visibleWindowDurationMs = if (sourceDurationMs > 0L) {
        windowDurationMs.coerceIn(1L, sourceDurationMs)
    } else {
        0L
    }
    val maxWindowStartMs = (sourceDurationMs - visibleWindowDurationMs).coerceAtLeast(0L)
    val clampedWindowStartMs = windowStartMs.coerceIn(0L, maxWindowStartMs)
    val clampedTrim = DurationValidator.clampTrimRange(
        startMs = state.trimStartMs,
        endMs = state.trimEndMs,
        videoDurationMs = sourceDurationMs
    )
    val canInteract = enabled && !state.isLoading && state.errorMessage == null && sourceDurationMs > 0L
    val startLabel = DurationValidator.formatTimestamp(clampedTrim.startMs, showMinutesThresholdMs = 0L)
    val endLabel = DurationValidator.formatTimestamp(clampedTrim.endMs, showMinutesThresholdMs = 0L)
    val durLabel = DurationValidator.formatRangeSeconds(clampedTrim.durationMs)
    val rangeText = formatRangeLabel(labels.rangeFormat, startLabel, endLabel, durLabel)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colorScheme.surfaceContainer,
        contentColor = colorScheme.onSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AudioControlHeader(
                trackName = state.displayName.ifBlank { labels.fallbackTrackName },
                rangeText = rangeText,
                isPlaying = isPlaying,
                canPlay = canInteract,
                labels = labels,
                onTogglePlay = onTogglePlay
            )

            WaveformTrimmer(
                sourceDurationMs = sourceDurationMs,
                windowStartMs = clampedWindowStartMs,
                windowDurationMs = visibleWindowDurationMs,
                trimStartMs = clampedTrim.startMs,
                trimEndMs = clampedTrim.endMs,
                waveform = state.waveform,
                playheadProvider = playheadProvider,
                enabled = canInteract,
                isLoading = state.isLoading,
                onDragStart = onDragStart,
                onRangeChanged = onRangeChanged,
                onDragEnd = onDragEnd,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(56.dp)
                    .systemGestureExclusion()
            )

            if (state.isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = colorScheme.primary,
                        trackColor = colorScheme.surfaceContainerHighest
                    )
                    Text(
                        text = labels.loadingLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colorScheme.errorContainer)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onErrorContainer,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isLongAudio) {
                AudioOverviewRow(
                    sourceDurationMs = sourceDurationMs,
                    windowStartMs = clampedWindowStartMs,
                    windowDurationMs = visibleWindowDurationMs,
                    maxWindowStartMs = maxWindowStartMs,
                    trimStartMs = clampedTrim.startMs,
                    trimEndMs = clampedTrim.endMs,
                    playheadProvider = playheadProvider,
                    enabled = enabled && !state.isLoading,
                    labels = labels,
                    onWindowJump = onWindowJump
                )
            }

            AudioActionRow(
                windowText = if (isLongAudio) {
                    val winEnd = (clampedWindowStartMs + visibleWindowDurationMs).coerceAtMost(sourceDurationMs)
                    "${formatOverviewClock(clampedWindowStartMs)} – ${formatOverviewClock(winEnd)}"
                } else {
                    null
                },
                enabled = enabled,
                labels = labels,
                onReplaceAudio = onReplaceAudio,
                onRemoveAudio = onRemoveAudio
            )
        }
    }
}

@Composable
private fun AudioControlHeader(
    trackName: String,
    rangeText: String,
    isPlaying: Boolean,
    canPlay: Boolean,
    labels: AudioTrimmerLabels,
    onTogglePlay: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledTonalIconButton(
            onClick = onTogglePlay,
            enabled = canPlay,
            shape = RoundedCornerShape(10.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (isPlaying) colorScheme.primaryContainer else colorScheme.surfaceContainerHigh,
                contentColor = if (isPlaying) colorScheme.onPrimaryContainer else colorScheme.onSurface
            )
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) labels.pauseDescription else labels.playDescription
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = trackName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = rangeText,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AudioOverviewRow(
    sourceDurationMs: Long,
    windowStartMs: Long,
    windowDurationMs: Long,
    maxWindowStartMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadProvider: () -> Long,
    enabled: Boolean,
    labels: AudioTrimmerLabels,
    onWindowJump: (Long) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val canShiftLeft = enabled && windowStartMs > 0L
    val canShiftRight = enabled && windowStartMs < maxWindowStartMs

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(
            onClick = { onWindowJump((windowStartMs - AUDIO_NUDGE_STEP_MS).coerceIn(0L, maxWindowStartMs)) },
            enabled = canShiftLeft
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = labels.shiftLeftDescription,
                tint = if (canShiftLeft) {
                    colorScheme.onSurface
                } else {
                    colorScheme.onSurface.copy(alpha = DISABLED_ICON_ALPHA)
                },
                modifier = Modifier.size(18.dp)
            )
        }

        Text(
            text = "00:00",
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            maxLines = 1
        )

        AudioOverviewJumpScrubber(
            sourceDurationMs = sourceDurationMs,
            windowStartMs = windowStartMs,
            windowDurationMs = windowDurationMs,
            trimStartMs = trimStartMs,
            trimEndMs = trimEndMs,
            playheadProvider = playheadProvider,
            enabled = enabled,
            onWindowJump = onWindowJump,
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .padding(horizontal = 6.dp)
                .systemGestureExclusion()
        )

        Text(
            text = formatOverviewClock(sourceDurationMs),
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant,
            fontSize = 10.sp,
            maxLines = 1
        )

        IconButton(
            onClick = { onWindowJump((windowStartMs + AUDIO_NUDGE_STEP_MS).coerceIn(0L, maxWindowStartMs)) },
            enabled = canShiftRight
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = labels.shiftRightDescription,
                tint = if (canShiftRight) {
                    colorScheme.onSurface
                } else {
                    colorScheme.onSurface.copy(alpha = DISABLED_ICON_ALPHA)
                },
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun AudioActionRow(
    windowText: String?,
    enabled: Boolean,
    labels: AudioTrimmerLabels,
    onReplaceAudio: () -> Unit,
    onRemoveAudio: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!windowText.isNullOrBlank()) {
            Text(
                text = windowText,
                style = MaterialTheme.typography.labelSmall,
                color = colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        TextButton(
            onClick = onReplaceAudio,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SwapHoriz,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = labels.replaceLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        TextButton(
            onClick = onRemoveAudio,
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = if (enabled) colorScheme.error else colorScheme.onSurface.copy(alpha = DISABLED_ICON_ALPHA),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = labels.removeLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) colorScheme.error else colorScheme.onSurface.copy(alpha = DISABLED_ICON_ALPHA),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WaveformTrimmer(
    sourceDurationMs: Long,
    windowStartMs: Long,
    windowDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    waveform: FloatArray,
    playheadProvider: () -> Long,
    enabled: Boolean,
    isLoading: Boolean,
    onDragStart: () -> Unit,
    onRangeChanged: (Long, Long) -> Unit,
    onDragEnd: (Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val handleVisualWidthPx = with(density) { 12.dp.toPx() }
    val handleTouchHalfWidthPx = with(density) { 24.dp.toPx() }
    val frameStrokePx = with(density) { 2.dp.toPx() }
    val cornerRadiusPx = with(density) { 8.dp.toPx() }
    val minBarWidthPx = with(density) { 2.dp.toPx() }
    val maxBarWidthPx = with(density) { 4.dp.toPx() }
    val minBarHeightPx = with(density) { 4.dp.toPx() }
    val playheadHaloPx = with(density) { 4.dp.toPx() }
    val playheadWidthPx = with(density) { 2.dp.toPx() }

    val currentDurationMs by rememberUpdatedState(sourceDurationMs)
    val currentWindowStartMs by rememberUpdatedState(windowStartMs)
    val currentWindowDurationMs by rememberUpdatedState(windowDurationMs)
    val currentStartMs by rememberUpdatedState(trimStartMs)
    val currentEndMs by rememberUpdatedState(trimEndMs)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnRangeChanged by rememberUpdatedState(onRangeChanged)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentHaptic by rememberUpdatedState(haptic)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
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

                    var activeStart = currentStartMs
                    var activeEnd = currentEndMs
                    val initialRangeDur = (activeEnd - activeStart).coerceAtLeast(0L)
                    val slideAnchorStartMs = activeStart
                    val mode = resolveDragMode(
                        downX = down.position.x,
                        widthPx = widthPx,
                        visStart = visStart,
                        visEnd = visEnd,
                        visDur = visDur,
                        trimStartMs = activeStart,
                        trimEndMs = activeEnd,
                        handleTouchHalfWidthPx = handleTouchHalfWidthPx
                    )
                    down.consume()

                    if (mode == AudioTrimDragMode.NONE) {
                        val tapFrac = (down.position.x / widthPx).coerceIn(0f, 1f)
                        val tapCenterMs = visStart + (tapFrac.toDouble() * visDur.toDouble()).toLong()
                        val targetStart = tapCenterMs - (initialRangeDur / 2L)
                        val localMaxStart = (visEnd - visStart - initialRangeDur).coerceAtLeast(0L)
                        val clampedLocalStart = (targetStart - visStart).coerceIn(0L, localMaxStart)
                        val jumped = DurationValidator.clampTrimRange(
                            startMs = visStart + clampedLocalStart,
                            endMs = visStart + clampedLocalStart + initialRangeDur,
                            videoDurationMs = totalDur
                        )
                        activeStart = jumped.startMs
                        activeEnd = jumped.endMs
                        currentOnDragStart()
                        currentOnRangeChanged(activeStart, activeEnd)
                        currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val stillPressed = event.changes.any { it.pressed }
                                event.changes.forEach { it.consume() }
                                if (!stillPressed) break
                            }
                        } finally {
                            currentOnDragEnd(activeStart, activeEnd)
                        }
                        return@awaitEachGesture
                    }

                    currentOnDragStart()
                    currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    var hitBoundary = false

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pointer = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            val isUp = !pointer.pressed
                            val pointerX = pointer.position.x.coerceIn(0f, widthPx)
                            val deltaX = pointerX - down.position.x
                            val pointerMs = visStart + ((pointerX / widthPx).toDouble() * visDur.toDouble()).toLong()

                            val nextRange = when (mode) {
                                AudioTrimDragMode.LEFT_HANDLE -> DurationValidator.dragLeftHandle(
                                    newStartMs = pointerMs.coerceAtLeast(visStart),
                                    currentEndMs = activeEnd,
                                    videoDurationMs = totalDur
                                )
                                AudioTrimDragMode.RIGHT_HANDLE -> DurationValidator.dragRightHandle(
                                    currentStartMs = activeStart,
                                    newEndMs = pointerMs.coerceAtMost(visEnd),
                                    videoDurationMs = totalDur
                                )
                                AudioTrimDragMode.SLIDE_WINDOW -> {
                                    val deltaMs = ((deltaX / widthPx).toDouble() * visDur.toDouble()).toLong()
                                    val localSlide = DurationValidator.slideWindow(
                                        deltaMs = deltaMs,
                                        currentStartMs = (slideAnchorStartMs - visStart).coerceAtLeast(0L),
                                        currentEndMs = (slideAnchorStartMs - visStart + initialRangeDur)
                                            .coerceAtLeast(0L),
                                        videoDurationMs = visDur
                                    )
                                    DurationValidator.clampTrimRange(
                                        startMs = visStart + localSlide.startMs,
                                        endMs = (visStart + localSlide.endMs).coerceAtMost(visEnd),
                                        videoDurationMs = totalDur
                                    )
                                }
                                AudioTrimDragMode.NONE -> DurationValidator.TrimRange(activeStart, activeEnd)
                            }

                            val minBound = min(DurationValidator.MIN_TRIM_DURATION_MS, totalDur)
                            val maxBound = min(DurationValidator.MAX_TRIM_DURATION_MS, totalDur)
                            val nowBoundary = nextRange.durationMs == minBound ||
                                nextRange.durationMs == maxBound ||
                                nextRange.startMs == visStart ||
                                nextRange.endMs == visEnd
                            if (nowBoundary && !hitBoundary) {
                                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            hitBoundary = nowBoundary

                            if (nextRange.startMs != activeStart || nextRange.endMs != activeEnd) {
                                activeStart = nextRange.startMs
                                activeEnd = nextRange.endMs
                                currentOnRangeChanged(activeStart, activeEnd)
                            }

                            pointer.consume()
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

            val visStart = windowStartMs.coerceIn(0L, (sourceDurationMs - 1L).coerceAtLeast(0L))
            val visDur = windowDurationMs.coerceIn(1L, sourceDurationMs.coerceAtLeast(1L))
            val visEnd = (visStart + visDur).coerceAtMost(sourceDurationMs)
            val isSelectionVisible = sourceDurationMs > 0L && trimEndMs > visStart && trimStartMs < visEnd

            val startX = DurationValidator.fractionForPosition(trimStartMs - visStart, visDur) * w
            val endX = (DurationValidator.fractionForPosition(trimEndMs - visStart, visDur) * w)
                .coerceAtLeast(startX)

            // Deferred playhead read strictly inside Draw scope (0 recompositions per frame).
            val rawPlayheadMs = playheadProvider()
            val isPlayheadVisible = sourceDurationMs > 0L && rawPlayheadMs in visStart..visEnd
            val playheadX = DurationValidator.fractionForPosition(rawPlayheadMs - visStart, visDur) * w

            if (isSelectionVisible) {
                drawRect(
                    color = colorScheme.primary.copy(alpha = SELECTION_FILL_ALPHA),
                    topLeft = Offset(startX, 0f),
                    size = Size((endX - startX).coerceAtLeast(1f), h)
                )
            }

            drawWaveformBars(
                waveform = waveform,
                isSelectionVisible = isSelectionVisible,
                isLoading = isLoading,
                startX = startX,
                endX = endX,
                playheadX = playheadX,
                isPlayheadVisible = isPlayheadVisible,
                activeColor = colorScheme.primary,
                inactiveColor = colorScheme.onSurfaceVariant.copy(alpha = INACTIVE_BAR_ALPHA),
                minBarWidthPx = minBarWidthPx,
                maxBarWidthPx = maxBarWidthPx,
                minBarHeightPx = minBarHeightPx
            )

            if (isSelectionVisible) {
                if (startX > 0f) {
                    drawRect(
                        color = colorScheme.scrim.copy(alpha = SCRIM_ALPHA),
                        topLeft = Offset.Zero,
                        size = Size(startX, h)
                    )
                }
                if (endX < w) {
                    drawRect(
                        color = colorScheme.scrim.copy(alpha = SCRIM_ALPHA),
                        topLeft = Offset(endX, 0f),
                        size = Size(w - endX, h)
                    )
                }

                val selW = (endX - startX).coerceAtLeast(2f)
                drawRect(
                    color = colorScheme.primary,
                    topLeft = Offset(startX, frameStrokePx / 2f),
                    size = Size(selW, h - frameStrokePx),
                    style = Stroke(width = frameStrokePx)
                )

                if (isPlayheadVisible) {
                    val clampedPhX = playheadX.coerceIn(startX, endX)
                    drawLine(
                        color = colorScheme.surface.copy(alpha = PLAYHEAD_HALO_ALPHA),
                        start = Offset(clampedPhX, 0f),
                        end = Offset(clampedPhX, h),
                        strokeWidth = playheadHaloPx
                    )
                    drawLine(
                        color = colorScheme.onSurface,
                        start = Offset(clampedPhX, 0f),
                        end = Offset(clampedPhX, h),
                        strokeWidth = playheadWidthPx
                    )
                }

                if (trimStartMs in visStart..visEnd) {
                    drawTrimHandle(
                        centerX = startX.coerceIn(handleVisualWidthPx / 2f, w - handleVisualWidthPx / 2f),
                        height = h,
                        width = handleVisualWidthPx,
                        cornerRadius = cornerRadiusPx,
                        handleColor = colorScheme.primary,
                        gripColor = colorScheme.onPrimary
                    )
                }
                if (trimEndMs in visStart..visEnd) {
                    drawTrimHandle(
                        centerX = endX.coerceIn(handleVisualWidthPx / 2f, w - handleVisualWidthPx / 2f),
                        height = h,
                        width = handleVisualWidthPx,
                        cornerRadius = cornerRadiusPx,
                        handleColor = colorScheme.primary,
                        gripColor = colorScheme.onPrimary
                    )
                }
            } else if (sourceDurationMs > 0L) {
                drawRect(
                    color = colorScheme.scrim.copy(alpha = SCRIM_ALPHA),
                    topLeft = Offset.Zero,
                    size = Size(w, h)
                )
            }
        }
    }
}

@Composable
private fun AudioOverviewJumpScrubber(
    sourceDurationMs: Long,
    windowStartMs: Long,
    windowDurationMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    playheadProvider: () -> Long,
    enabled: Boolean,
    onWindowJump: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val currentDurationMs by rememberUpdatedState(sourceDurationMs)
    val currentWindowStartMs by rememberUpdatedState(windowStartMs)
    val currentWindowDurationMs by rememberUpdatedState(windowDurationMs)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnWindowJump by rememberUpdatedState(onWindowJump)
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
                var lastSentWinStart = currentWindowStartMs

                fun applyPointerX(pointerX: Float) {
                    val frac = (pointerX / widthPx).coerceIn(0f, 1f)
                    val targetCenterMs = (frac.toDouble() * totalDur.toDouble()).toLong()
                    val candidateWinStart = (targetCenterMs - winDur / 2L).coerceIn(0L, maxWinStart)
                    if (candidateWinStart != lastSentWinStart) {
                        lastSentWinStart = candidateWinStart
                        currentOnWindowJump(candidateWinStart)
                    }
                }

                down.consume()
                currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                applyPointerX(down.position.x)

                while (true) {
                    val event = awaitPointerEvent()
                    val pointer = event.changes.firstOrNull { it.id == down.id }
                        ?: event.changes.firstOrNull()
                        ?: break
                    val isUp = !pointer.pressed
                    applyPointerX(pointer.position.x)
                    pointer.consume()
                    if (isUp) break
                }
            }
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f || sourceDurationMs <= 0L) return@Canvas

            val trackH = 8.dp.toPx().coerceAtMost(h)
            val trackTop = (h - trackH) / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            drawRoundRect(
                color = colorScheme.surfaceContainerHighest,
                topLeft = Offset(0f, trackTop),
                size = Size(w, trackH),
                cornerRadius = corner
            )

            for (i in 1..OVERVIEW_TICK_COUNT) {
                val tx = w * (i / OVERVIEW_DIVISOR)
                drawLine(
                    color = colorScheme.onSurfaceVariant.copy(alpha = OVERVIEW_TICK_ALPHA),
                    start = Offset(tx, trackTop + 1.dp.toPx()),
                    end = Offset(tx, trackTop + trackH - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val trimStartX = DurationValidator.fractionForPosition(trimStartMs, sourceDurationMs) * w
            val trimEndX = DurationValidator.fractionForPosition(trimEndMs, sourceDurationMs) * w
            val minTrimW = 6.dp.toPx().coerceAtMost(w)
            val trimW = (trimEndX - trimStartX).coerceAtLeast(minTrimW)
            val trimLeft = trimStartX.coerceIn(0f, (w - trimW).coerceAtLeast(0f))
            drawRoundRect(
                color = colorScheme.primary,
                topLeft = Offset(trimLeft, trackTop),
                size = Size(trimW, trackH),
                cornerRadius = corner
            )

            val vpStartX = DurationValidator.fractionForPosition(windowStartMs, sourceDurationMs) * w
            val vpEndX = DurationValidator.fractionForPosition(
                (windowStartMs + windowDurationMs).coerceAtMost(sourceDurationMs),
                sourceDurationMs
            ) * w
            val minVpW = 18.dp.toPx().coerceAtMost(w)
            val vpW = (vpEndX - vpStartX).coerceAtLeast(minVpW)
            val vpLeft = vpStartX.coerceIn(0f, (w - vpW).coerceAtLeast(0f))
            val vpH = (trackH + 8.dp.toPx()).coerceAtMost(h)
            val vpTop = (h - vpH) / 2f
            val vpCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            drawRoundRect(
                color = colorScheme.primary.copy(alpha = OVERVIEW_VP_FILL_ALPHA),
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner
            )
            drawRoundRect(
                color = colorScheme.onSurface.copy(alpha = OVERVIEW_VP_STROKE_ALPHA),
                topLeft = Offset(vpLeft, vpTop),
                size = Size(vpW, vpH),
                cornerRadius = vpCorner,
                style = Stroke(width = 1.5.dp.toPx())
            )

            // Deferred playhead read strictly inside Draw scope.
            val phX = DurationValidator.fractionForPosition(playheadProvider(), sourceDurationMs) * w
            drawLine(
                color = colorScheme.onSurface,
                start = Offset(phX, vpTop + 2.dp.toPx()),
                end = Offset(phX, vpTop + vpH - 2.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

private fun resolveDragMode(
    downX: Float,
    widthPx: Float,
    visStart: Long,
    visEnd: Long,
    visDur: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    handleTouchHalfWidthPx: Float
): AudioTrimDragMode {
    if (trimEndMs <= visStart || trimStartMs >= visEnd) return AudioTrimDragMode.NONE
    val startX = DurationValidator.fractionForPosition(trimStartMs - visStart, visDur) * widthPx
    val endX = DurationValidator.fractionForPosition(trimEndMs - visStart, visDur) * widthPx
    val leftVisible = trimStartMs in visStart..visEnd
    val rightVisible = trimEndMs in visStart..visEnd
    val distLeft = if (leftVisible) abs(downX - startX) else Float.MAX_VALUE
    val distRight = if (rightVisible) abs(downX - endX) else Float.MAX_VALUE

    return when {
        distLeft <= handleTouchHalfWidthPx && distRight <= handleTouchHalfWidthPx -> {
            val mid = (startX + endX) / 2f
            if (downX <= mid) AudioTrimDragMode.LEFT_HANDLE else AudioTrimDragMode.RIGHT_HANDLE
        }
        distLeft <= handleTouchHalfWidthPx -> AudioTrimDragMode.LEFT_HANDLE
        distRight <= handleTouchHalfWidthPx -> AudioTrimDragMode.RIGHT_HANDLE
        downX in startX..endX -> AudioTrimDragMode.SLIDE_WINDOW
        else -> AudioTrimDragMode.NONE
    }
}

private fun DrawScope.drawWaveformBars(
    waveform: FloatArray,
    isSelectionVisible: Boolean,
    isLoading: Boolean,
    startX: Float,
    endX: Float,
    playheadX: Float,
    isPlayheadVisible: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    minBarWidthPx: Float,
    maxBarWidthPx: Float,
    minBarHeightPx: Float
) {
    val barCount = if (waveform.isNotEmpty()) waveform.size else FALLBACK_BAR_COUNT
    val slotW = size.width / barCount.toFloat()
    val barW = (slotW * BAR_WIDTH_FRACTION).coerceIn(minBarWidthPx, maxBarWidthPx)
    val maxBarH = size.height * BAR_VERTICAL_PADDING_FRACTION
    val centerY = size.height / 2f
    val barCorner = CornerRadius(barW / 2f, barW / 2f)

    for (index in 0 until barCount) {
        val rawAmp = if (waveform.isNotEmpty()) waveform[index] else FALLBACK_BAR_AMPLITUDE
        val amp = when {
            isLoading -> FALLBACK_BAR_AMPLITUDE
            rawAmp.isFinite() -> rawAmp.coerceIn(MIN_BAR_AMPLITUDE, 1f)
            else -> MIN_BAR_AMPLITUDE
        }
        val barH = (maxBarH * amp).coerceAtLeast(minBarHeightPx)
        val cx = (index + 0.5f) * slotW
        val insideSelection = isSelectionVisible && cx in startX..endX
        val barColor = when {
            !insideSelection -> inactiveColor
            isPlayheadVisible && cx > playheadX -> activeColor.copy(alpha = UNPLAYED_ACTIVE_BAR_ALPHA)
            else -> activeColor
        }
        drawRoundRect(
            color = barColor,
            topLeft = Offset(cx - barW / 2f, centerY - barH / 2f),
            size = Size(barW, barH),
            cornerRadius = barCorner
        )
    }
}

private fun DrawScope.drawTrimHandle(
    centerX: Float,
    height: Float,
    width: Float,
    cornerRadius: Float,
    handleColor: Color,
    gripColor: Color
) {
    drawRoundRect(
        color = handleColor,
        topLeft = Offset(centerX - width / 2f, 0f),
        size = Size(width, height),
        cornerRadius = CornerRadius(cornerRadius, cornerRadius)
    )
    drawLine(
        color = gripColor.copy(alpha = 0.85f),
        start = Offset(centerX, height * HANDLE_GRIP_TOP),
        end = Offset(centerX, height * HANDLE_GRIP_BOTTOM),
        strokeWidth = 2.dp.toPx()
    )
}

private fun formatRangeLabel(
    format: String,
    startLabel: String,
    endLabel: String,
    durationLabel: String
): String {
    return try {
        String.format(Locale.US, format, startLabel, endLabel, durationLabel)
    } catch (_: IllegalFormatException) {
        "$startLabel – $endLabel ($durationLabel)"
    }
}

private fun formatOverviewClock(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / MILLIS_PER_SECOND
    val minutes = totalSeconds / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}
