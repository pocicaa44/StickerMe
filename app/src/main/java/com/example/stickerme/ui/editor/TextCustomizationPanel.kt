package com.example.stickerme.ui.editor

import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatColorFill
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

val M3ExpressiveColorSwatches = listOf(
    Color.White,
    Color.Black,
    Color(0xFFFFD800), // Yellow
    Color(0xFFFF5252), // Red
    Color(0xFF00E676), // Green
    Color(0xFF00B0FF), // Cyan
    Color(0xFFFF4081), // Pink
    Color(0xFFFF9100), // Orange
    Color(0xFF9575CD), // Soft Violet
    Color(0xFF6750A4)  // M3 Primary
)

val M3ExpressiveOutlinePresets = listOf(
    Color.Black,
    Color.White,
    Color(0xFF1C1B1F),
    Color(0xFF6750A4),
    Color(0xFFD32F2F),
    Color(0xFF00695C),
    Color(0xFFFFD800),
    Color(0xFF00B0FF)
)

/**
 * Localized strings for [TextCustomizationPanel] with concise English defaults so callers can
 * pass `stringResource(R.string.*)` without coupling this panel to fixed resource IDs.
 */
@Immutable
data class TextPanelLabels(
    val headerTitle: String = "Text Style",
    val editTextDesc: String = "Edit text",
    val cancelDesc: String = "Cancel",
    val deleteLayerDesc: String = "Delete text layer",
    val doneDesc: String = "Done",
    val tabText: String = "Text",
    val tabFont: String = "Font",
    val tabColor: String = "Color",
    val tabEffects: String = "Effects",
    val textFieldLabel: String = "Text",
    val textFieldPlaceholder: String = "Type text (Enter for new line)",
    val weightFormat: String = "Weight: %1\$s",
    val typefaceLabel: String = "Typeface",
    val systemDefaultFont: String = "System Default",
    val importFont: String = "Import Font",
    val importFontHint: String = "Import .ttf or .otf fonts to customize sticker typography.",
    val textColorLabel: String = "Text Color",
    val borderThicknessLabel: String = "Border Thickness",
    val borderThicknessFormat: String = "%1\$d px",
    val borderColorLabel: String = "Border Color",
    val dropShadowTitle: String = "Drop Shadow",
    val dropShadowSubtitle: String = "Adds soft contrast behind text",
    val letterSpacingLabel: String = "Letter Spacing",
    val letterSpacingFormat: String = "%.2f em",
    val textScaleLabel: String = "Text Scale",
    val textScaleFormat: String = "%.2fx"
)

private data class TextLayerSnapshot(
    val layerId: String,
    val text: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val baseFontSizeRatio: Float,
    val fontWeight: CustomFontWeight,
    val fontPath: String?,
    val fillColor: Color,
    val outlineColor: Color,
    val strokeWidth512: Float,
    val letterSpacingEm: Float,
    val shadowEnabled: Boolean
) {
    fun restoreInto(target: TextLayerState) {
        if (target.id != layerId) return
        target.text = text
        target.x = x
        target.y = y
        target.scale = scale
        target.baseFontSizeRatio = baseFontSizeRatio
        target.fontWeight = fontWeight
        target.fontPath = fontPath
        target.fillColor = fillColor
        target.outlineColor = outlineColor
        target.strokeWidth512 = strokeWidth512
        target.letterSpacingEm = letterSpacingEm
        target.shadowEnabled = shadowEnabled
    }

    companion object {
        fun from(layer: TextLayerState): TextLayerSnapshot = TextLayerSnapshot(
            layerId = layer.id,
            text = layer.text,
            x = layer.x,
            y = layer.y,
            scale = layer.scale,
            baseFontSizeRatio = layer.baseFontSizeRatio,
            fontWeight = layer.fontWeight,
            fontPath = layer.fontPath,
            fillColor = layer.fillColor,
            outlineColor = layer.outlineColor,
            strokeWidth512 = layer.strokeWidth512,
            letterSpacingEm = layer.letterSpacingEm,
            shadowEnabled = layer.shadowEnabled
        )
    }
}

private enum class TextPanelTab(val icon: ImageVector) {
    TEXT(Icons.Rounded.TextFields),
    FONT(Icons.Rounded.FontDownload),
    COLOR(Icons.Rounded.FormatColorFill),
    EFFECTS(Icons.Rounded.AutoAwesome);

    fun label(labels: TextPanelLabels): String = when (this) {
        TEXT -> labels.tabText
        FONT -> labels.tabFont
        COLOR -> labels.tabColor
        EFFECTS -> labels.tabEffects
    }
}

private const val AUTO_FOCUS_DELAY_MS = 150L

/**
 * Compact Material 3 Expressive (`material3:1.5.0` stable APIs) text customization sheet.
 *
 * Automatically collapses while [isDraggingText] is true so it never collides with the
 * dynamic `Drag to delete` pill at the bottom of the viewport.
 *
 * **IME / Window Insets caller invariant:**
 * This panel applies `Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))`
 * internally. Callers mounted inside a `Scaffold` whose `innerPadding` already includes
 * `WindowInsets.navigationBars` (the default `ScaffoldDefaults.contentWindowInsets`) **MUST NOT**
 * stack `.navigationBarsPadding()` or `.imePadding()` on [modifier], or the sheet will float above
 * the keyboard by an extra navigation-bar height. Total bottom offset evaluates to:
 * - keyboard closed: `navBar + 0 = navBar`
 * - keyboard open: `navBar + (ime - navBar) = ime` (0.dp gap)
 *
 * If mounted outside `Scaffold` `innerPadding` (or with `contentWindowInsets = WindowInsets(0)`),
 * pass `Modifier.navigationBarsPadding()` only (never `.imePadding()`).
 */
@Composable
fun TextCustomizationPanel(
    visible: Boolean,
    textLayer: TextLayerState?,
    onDeleteLayer: (TextLayerState) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isDraggingText: Boolean = false,
    availableFonts: List<File> = emptyList(),
    onImportFontClick: () -> Unit = {},
    onCancel: (() -> Unit)? = null,
    autoFocusOnOpen: Boolean = true,
    labels: TextPanelLabels = TextPanelLabels()
) {
    var activeTab by remember { mutableStateOf(TextPanelTab.TEXT) }
    var focusRequestTick by remember { mutableIntStateOf(0) }
    val textFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val configuration = LocalConfiguration.current
    val currentLocale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.ROOT
    }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    val isPanelOpen = visible && textLayer != null
    val isPanelVisible = isPanelOpen && !isDraggingText
    var wasPanelVisible by remember { mutableStateOf(false) }

    // Snapshot layer state per editing session (not reset by transient drags) so Cancel reverts cleanly.
    val sessionSnapshot = remember(isPanelOpen, textLayer?.id) {
        if (isPanelOpen && textLayer != null) TextLayerSnapshot.from(textLayer) else null
    }

    val closeKeyboardAndClearFocus: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    // Dismiss IME cleanly on visible -> hidden transition (panel close or drag start).
    LaunchedEffect(isPanelVisible) {
        if (wasPanelVisible && !isPanelVisible) {
            closeKeyboardAndClearFocus()
        }
        wasPanelVisible = isPanelVisible
    }

    // Auto-focus when opening on the Text tab; short delay avoids flashing IME when immediately dragging.
    LaunchedEffect(isPanelVisible, textLayer?.id, autoFocusOnOpen) {
        if (isPanelVisible && autoFocusOnOpen && activeTab == TextPanelTab.TEXT) {
            delay(AUTO_FOCUS_DELAY_MS)
            withFrameNanos { }
            try {
                textFocusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: IllegalStateException) {
                // Node was detached before focus could be applied.
            }
        }
    }

    // Explicit Edit button tap focuses immediately without delay.
    LaunchedEffect(focusRequestTick) {
        if (focusRequestTick > 0 && isPanelVisible && activeTab == TextPanelTab.TEXT) {
            withFrameNanos { }
            try {
                textFocusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: IllegalStateException) {
                // Node was detached before focus could be applied.
            }
        }
    }

    AnimatedVisibility(
        visible = isPanelVisible,
        modifier = modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = spatialSpec
        ) + fadeIn(animationSpec = effectsSpec),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = spatialSpec
        ) + fadeOut(animationSpec = effectsSpec)
    ) {
        val layer = textLayer ?: return@AnimatedVisibility
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Header row with title + Cancel, Edit, Delete, and Done/Apply actions.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = labels.headerTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = {
                            closeKeyboardAndClearFocus()
                            if (onCancel != null) {
                                onCancel()
                            } else {
                                sessionSnapshot?.restoreInto(layer)
                                onDismiss()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = labels.cancelDesc
                        )
                    }
                    IconButton(
                        onClick = {
                            activeTab = TextPanelTab.TEXT
                            focusRequestTick += 1
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = labels.editTextDesc
                        )
                    }
                    IconButton(
                        onClick = {
                            closeKeyboardAndClearFocus()
                            onDeleteLayer(layer)
                        },
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = labels.deleteLayerDesc
                        )
                    }
                    FilledTonalIconButton(
                        onClick = {
                            closeKeyboardAndClearFocus()
                            onDismiss()
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = labels.doneDesc
                        )
                    }
                }

                // Compact M3 tab strip keeping canvas generous on smaller screens.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextPanelTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = {
                                if (tab != TextPanelTab.TEXT) {
                                    closeKeyboardAndClearFocus()
                                }
                                activeTab = tab
                            },
                            label = { Text(tab.label(labels)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }

                when (activeTab) {
                    TextPanelTab.TEXT -> TextAndWeightSection(
                        layer = layer,
                        focusRequester = textFocusRequester,
                        labels = labels,
                        locale = currentLocale
                    )

                    TextPanelTab.FONT -> FontPickerSection(
                        layer = layer,
                        availableFonts = availableFonts,
                        onImportFontClick = onImportFontClick,
                        labels = labels
                    )

                    TextPanelTab.COLOR -> ColorAndBorderSection(
                        layer = layer,
                        labels = labels,
                        locale = currentLocale
                    )

                    TextPanelTab.EFFECTS -> EffectsSection(
                        layer = layer,
                        labels = labels,
                        locale = currentLocale
                    )
                }
            }
        }
    }
}

@Composable
private fun TextAndWeightSection(
    layer: TextLayerState,
    focusRequester: FocusRequester,
    labels: TextPanelLabels,
    locale: Locale
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = layer.text,
            onValueChange = { layer.text = it },
            label = { Text(labels.textFieldLabel) },
            placeholder = {
                Text(
                    text = labels.textFieldPlaceholder,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            shape = RoundedCornerShape(12.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
            singleLine = false,
            minLines = 1,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
            )
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = String.format(locale, labels.weightFormat, stringResource(layer.fontWeight.labelRes)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CustomFontWeight.entries.forEach { fw ->
                    FilterChip(
                        selected = layer.fontWeight == fw,
                        onClick = { layer.fontWeight = fw },
                        label = { Text(stringResource(fw.labelRes), fontWeight = fw.weight) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FontPickerSection(
    layer: TextLayerState,
    availableFonts: List<File>,
    onImportFontClick: () -> Unit,
    labels: TextPanelLabels
) {
    val validFonts = remember(availableFonts) {
        availableFonts.filter {
            it.exists() && it.extension.lowercase(Locale.ROOT) in listOf("ttf", "otf")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = labels.typefaceLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = layer.fontPath == null,
                onClick = { layer.fontPath = null },
                label = { Text(labels.systemDefaultFont) },
                shape = RoundedCornerShape(10.dp)
            )

            validFonts.forEach { fontFile ->
                val fontPath = fontFile.absolutePath
                val fontMtime = runCatching { fontFile.lastModified() }.getOrDefault(0L)
                val displayName = remember(fontPath) {
                    fontFile.nameWithoutExtension
                        .replace('_', ' ')
                        .replace('-', ' ')
                        .trim()
                        .ifEmpty { fontFile.name }
                }
                val previewFontFamily = remember(fontPath, fontMtime) {
                    runCatching {
                        if (fontFile.isFile && fontFile.canRead() && fontFile.length() > 0L) {
                            FontFamily(Typeface.createFromFile(fontFile))
                        } else {
                            null
                        }
                    }.getOrNull() ?: FontFamily.Default
                }
                FilterChip(
                    selected = layer.fontPath == fontPath,
                    onClick = { layer.fontPath = fontPath },
                    label = {
                        Text(
                            text = displayName,
                            fontFamily = previewFontFamily,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 180.dp)
                        )
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            }

            AssistChip(
                onClick = onImportFontClick,
                label = { Text(labels.importFont) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                shape = RoundedCornerShape(10.dp)
            )
        }
        if (validFonts.isEmpty()) {
            Text(
                text = labels.importFontHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ColorAndBorderSection(
    layer: TextLayerState,
    labels: TextPanelLabels,
    locale: Locale
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorSwatchRow(
            label = labels.textColorLabel,
            colors = M3ExpressiveColorSwatches,
            selectedColor = layer.fillColor,
            swatchSizeDp = 32,
            onSelect = { layer.fillColor = it }
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = labels.borderThicknessLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(locale, labels.borderThicknessFormat, layer.strokeWidth512.toInt()),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Slider(
                value = layer.strokeWidth512,
                onValueChange = {
                    layer.strokeWidth512 = it.coerceIn(
                        TextLayerState.MIN_STROKE_512,
                        TextLayerState.MAX_STROKE_512
                    )
                },
                valueRange = TextLayerState.MIN_STROKE_512..TextLayerState.MAX_STROKE_512,
                modifier = Modifier.fillMaxWidth()
            )
        }

        ColorSwatchRow(
            label = labels.borderColorLabel,
            colors = M3ExpressiveOutlinePresets,
            selectedColor = layer.outlineColor,
            swatchSizeDp = 28,
            onSelect = { layer.outlineColor = it }
        )
    }
}

@Composable
private fun EffectsSection(
    layer: TextLayerState,
    labels: TextPanelLabels,
    locale: Locale
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = labels.dropShadowTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = layer.shadowEnabled,
                onCheckedChange = { layer.shadowEnabled = it }
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = labels.letterSpacingLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(locale, labels.letterSpacingFormat, layer.letterSpacingEm),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Slider(
                value = layer.letterSpacingEm,
                onValueChange = {
                    layer.letterSpacingEm = it.coerceIn(
                        TextLayerState.MIN_LETTER_SPACING_EM,
                        TextLayerState.MAX_LETTER_SPACING_EM
                    )
                },
                valueRange = TextLayerState.MIN_LETTER_SPACING_EM..TextLayerState.MAX_LETTER_SPACING_EM,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = labels.textScaleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(locale, labels.textScaleFormat, layer.scale),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Slider(
                value = layer.scale,
                onValueChange = {
                    layer.scale = it.coerceIn(TextLayerState.MIN_SCALE, TextLayerState.MAX_SCALE)
                },
                valueRange = TextLayerState.MIN_SCALE..TextLayerState.MAX_SCALE,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ColorSwatchRow(
    label: String,
    colors: List<Color>,
    selectedColor: Color,
    swatchSizeDp: Int,
    onSelect: (Color) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            colors.forEach { color ->
                val isSelected = selectedColor == color
                Box(
                    modifier = Modifier
                        .size(swatchSizeDp.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (isSelected) 3.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            shape = CircleShape
                        )
                        .clickable { onSelect(color) },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        val checkColor = if (color == Color.White || color == Color(0xFFFFD800) || color == Color(0xFF00E676)) {
                            Color.Black
                        } else {
                            Color.White
                        }
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = checkColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(2.dp))
        }
    }
}
