package com.example.stickerme.ui.editor.shared

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val WORKSPACE_FADE_IN_MS = 180
private const val WORKSPACE_FADE_OUT_MS = 120
private const val DISABLED_CONTENT_ALPHA = 0.38f
private const val DIVIDER_ALPHA = 0.45f
private const val UNSELECTED_BORDER_ALPHA = 0.55f
private const val DISABLED_BORDER_ALPHA = 0.25f
private const val WORKSPACE_BORDER_ALPHA = 0.4f

/**
 * Identifiers for contextual tools hosted inside [EditorToolsDock].
 *
 * Future editor tools (such as `DRAW` or `FILTER`) can be added directly to this enum
 * and passed in via the `tools` list without changing the dock layout structure.
 */
enum class EditorToolId {
    TRIM,
    TEXT,
    AUDIO,
    EMOJI
}

/**
 * Immutable descriptor for a single tool item rendered in [EditorToolsDock]'s selector strip.
 */
@Immutable
data class EditorToolItem(
    val id: EditorToolId,
    val label: String,
    val icon: ImageVector,
    val badgeText: String? = null,
    val hasActiveIndicator: Boolean = false,
    val enabled: Boolean = true
)

/**
 * Modular, extensible two-row tool dock positioned directly beneath the 1:1 sticker preview.
 *
 * - Row 1 renders a horizontally scrollable strip of crisp Material 3 Expressive tool chips
 *   (`10.dp`–`12.dp` corners, `>= 48.dp` touch target height, active dot or badge indicator).
 * - Row 2 renders [workspaceContent] inside an [AnimatedContent] slot framed with a subtle
 *   surface container when [activeTool] is non-null.
 */
@Composable
fun EditorToolsDock(
    tools: List<EditorToolItem>,
    activeTool: EditorToolId?,
    onSelectTool: (EditorToolId) -> Unit,
    modifier: Modifier = Modifier,
    workspaceContent: @Composable (EditorToolId?) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        color = colorScheme.surfaceContainerLow,
        contentColor = colorScheme.onSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HorizontalDivider(
                thickness = 1.dp,
                color = colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tools.forEach { item ->
                    EditorToolChip(
                        item = item,
                        selected = item.id == activeTool,
                        onClick = { onSelectTool(item.id) }
                    )
                }
            }

            AnimatedContent(
                targetState = activeTool,
                transitionSpec = {
                    val enter = fadeIn(animationSpec = tween(WORKSPACE_FADE_IN_MS)) +
                        expandVertically(
                            animationSpec = spring(
                                stiffness = Spring.StiffnessMediumLow,
                                dampingRatio = Spring.DampingRatioNoBouncy
                            )
                        )
                    val exit = fadeOut(animationSpec = tween(WORKSPACE_FADE_OUT_MS)) +
                        shrinkVertically(
                            animationSpec = spring(
                                stiffness = Spring.StiffnessMedium,
                                dampingRatio = Spring.DampingRatioNoBouncy
                            )
                        )
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                },
                label = "editor_tools_workspace",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) { targetTool ->
                if (targetTool != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surfaceContainer,
                        contentColor = colorScheme.onSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = colorScheme.outlineVariant.copy(alpha = WORKSPACE_BORDER_ALPHA)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                    ) {
                        workspaceContent(targetTool)
                    }
                } else {
                    workspaceContent(null)
                }
            }
        }
    }
}

@Composable
private fun EditorToolChip(
    item: EditorToolItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 12.dp else 10.dp,
        animationSpec = spring(
            stiffness = Spring.StiffnessMedium,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "tool_chip_corner"
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            selected -> colorScheme.primaryContainer
            item.enabled -> colorScheme.surfaceContainerHigh
            else -> colorScheme.surfaceContainer
        },
        label = "tool_chip_container"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> colorScheme.onPrimaryContainer
            item.enabled -> colorScheme.onSurface
            else -> colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)
        },
        label = "tool_chip_content"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> colorScheme.primary
            item.enabled -> colorScheme.outlineVariant.copy(alpha = UNSELECTED_BORDER_ALPHA)
            else -> colorScheme.outlineVariant.copy(alpha = DISABLED_BORDER_ALPHA)
        },
        label = "tool_chip_border"
    )

    Surface(
        selected = selected,
        onClick = onClick,
        enabled = item.enabled,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .semantics { role = Role.Tab }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor
            )
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val badge = item.badgeText
            when {
                !badge.isNullOrBlank() -> ToolBadge(
                    text = badge,
                    selected = selected,
                    enabled = item.enabled
                )
                item.hasActiveIndicator -> ToolActiveDot(
                    color = if (item.enabled) {
                        colorScheme.primary
                    } else {
                        colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)
                    }
                )
            }
        }
    }
}

@Composable
private fun ToolBadge(
    text: String,
    selected: Boolean,
    enabled: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val background = when {
        !enabled -> colorScheme.onSurface.copy(alpha = 0.12f)
        selected -> colorScheme.primary
        else -> colorScheme.secondaryContainer
    }
    val foreground = when {
        !enabled -> colorScheme.onSurface.copy(alpha = DISABLED_CONTENT_ALPHA)
        selected -> colorScheme.onPrimary
        else -> colorScheme.onSecondaryContainer
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(background)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = foreground,
            maxLines = 1
        )
    }
}

@Composable
private fun ToolActiveDot(color: Color) {
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color)
    )
}
