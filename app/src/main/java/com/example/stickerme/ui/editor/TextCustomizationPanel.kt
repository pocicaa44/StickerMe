package com.example.stickerme.ui.editor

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.Locale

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

private enum class TextPanelTab(val label: String, val icon: ImageVector) {
    TEXT("Text", Icons.Rounded.TextFields),
    FONT("Font", Icons.Rounded.FontDownload),
    COLOR("Color", Icons.Rounded.FormatColorFill),
    EFFECTS("Effects", Icons.Rounded.AutoAwesome)
}

/**
 * Compact Material 3 Expressive (`material3:1.5.0` stable APIs) text customization sheet.
 *
 * Automatically collapses while [isDraggingText] is true so it never collides with the
 * dynamic `Drag to delete` pill at the bottom of the viewport.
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
    onImportFontClick: () -> Unit = {}
) {
    var activeTab by remember { mutableStateOf(TextPanelTab.TEXT) }
    var focusRequestTick by remember { mutableIntStateOf(0) }
    val textFocusRequester = remember { FocusRequester() }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    LaunchedEffect(focusRequestTick, activeTab) {
        if (focusRequestTick > 0 && activeTab == TextPanelTab.TEXT) {
            runCatching { textFocusRequester.requestFocus() }
        }
    }

    AnimatedVisibility(
        visible = visible && textLayer != null && !isDraggingText,
        modifier = modifier,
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header row with quick edit, delete, and done actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Text Style",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                activeTab = TextPanelTab.TEXT
                                focusRequestTick += 1
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit text"
                            )
                        }
                        IconButton(
                            onClick = { onDeleteLayer(layer) },
                            colors = IconButtonDefaults.iconButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete text layer"
                            )
                        }
                        FilledTonalIconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Done editing text"
                            )
                        }
                    }
                }

                // Compact M3 tab strip keeping canvas generous on smaller screens
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextPanelTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tab.label) },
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
                        focusRequester = textFocusRequester
                    )

                    TextPanelTab.FONT -> FontPickerSection(
                        layer = layer,
                        availableFonts = availableFonts,
                        onImportFontClick = onImportFontClick
                    )

                    TextPanelTab.COLOR -> ColorAndBorderSection(layer = layer)

                    TextPanelTab.EFFECTS -> EffectsSection(layer = layer)
                }

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun TextAndWeightSection(
    layer: TextLayerState,
    focusRequester: FocusRequester
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = layer.text,
            onValueChange = { layer.text = it },
            label = { Text("Text (supports multiple lines)") },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            shape = RoundedCornerShape(12.dp),
            singleLine = false,
            minLines = 1,
            maxLines = 3
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Weight: ${layer.fontWeight.label}",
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
                        label = { Text(fw.label, fontWeight = fw.weight) },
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
    onImportFontClick: () -> Unit
) {
    val validFonts = remember(availableFonts) {
        availableFonts.filter {
            it.exists() && it.extension.lowercase(Locale.ROOT) in listOf("ttf", "otf")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Typeface",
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
                label = { Text("System Default") },
                shape = RoundedCornerShape(10.dp)
            )

            validFonts.forEach { fontFile ->
                val displayName = fontFile.nameWithoutExtension
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .trim()
                    .ifEmpty { fontFile.name }
                FilterChip(
                    selected = layer.fontPath == fontFile.absolutePath,
                    onClick = { layer.fontPath = fontFile.absolutePath },
                    label = { Text(displayName) },
                    shape = RoundedCornerShape(10.dp)
                )
            }

            AssistChip(
                onClick = onImportFontClick,
                label = { Text("Import Font") },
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
        if (availableFonts.isEmpty()) {
            Text(
                text = "Import .ttf or .otf fonts to customize sticker typography.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ColorAndBorderSection(layer: TextLayerState) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ColorSwatchRow(
            label = "Text Color",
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
                    text = "Border Thickness",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${layer.strokeWidth512.toInt()} px",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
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
            label = "Border Color",
            colors = M3ExpressiveOutlinePresets,
            selectedColor = layer.outlineColor,
            swatchSizeDp = 28,
            onSelect = { layer.outlineColor = it }
        )
    }
}

@Composable
private fun EffectsSection(layer: TextLayerState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Drop Shadow",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Adds soft contrast behind text",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
                    text = "Letter Spacing",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(Locale.US, "%.2f em", layer.letterSpacingEm),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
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
                    text = "Text Scale",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = String.format(Locale.US, "%.2fx", layer.scale),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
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
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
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
