package com.example.stickerme.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.min

data class PillsUpOption(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val containerColor: Color? = null,
    val contentColor: Color? = null,
    val iconContainerColor: Color? = null,
    val iconTint: Color? = null,
    val onClick: () -> Unit
)

/**
 * Full-screen Material 3 Expressive "Pills Up" FAB Menu overlay.
 *
 * Placement rule:
 * MUST be rendered inside a root `Box(Modifier.fillMaxSize())` overlaid ON TOP of `Scaffold`
 * (NEVER inside `Scaffold`'s `floatingActionButton` slot and NEVER inside a `Popup`), so the
 * dimmed scrim covers the TopAppBar and body content completely.
 *
 * Layout rule:
 * The main `+` button stays fixed at the exact bottom-right anchor coordinate; it keeps
 * `Icons.Default.Add` at all times and rotates smoothly from `0f` to `45f` with spring physics.
 */
@Composable
fun PillsUpFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    options: List<PillsUpOption>,
    modifier: Modifier = Modifier,
    fabContentDescription: String = "Open menu",
    openMenuDescription: String = fabContentDescription,
    closeMenuDescription: String = "Close menu",
    expandedStateDescription: String = "Expanded",
    collapsedStateDescription: String = "Collapsed"
) {
    BackHandler(enabled = expanded) {
        onExpandedChange(false)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Full-screen scrim covering TopAppBar and content
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = fadeOut(animationSpec = tween(durationMillis = 160)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = closeMenuDescription,
                        onClick = { onExpandedChange(false) }
                    )
            )
        }

        // Fixed bottom-end anchor column: pills expand UPWARD above the stationary '+' button
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.End
        ) {
            val total = options.size
            options.forEachIndexed { index, option ->
                // Items closer to the bottom '+' animate in slightly sooner (bottom-to-top stagger)
                val orderFromBottom = (total - 1 - index).coerceAtLeast(0)
                val enterDelay = orderFromBottom * 38
                val exitDelay = index * 24

                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(
                        animationSpec = tween(durationMillis = 160, delayMillis = enterDelay)
                    ) + slideInVertically(
                        initialOffsetY = { it / 2 },
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ) + scaleIn(
                        initialScale = 0.88f,
                        transformOrigin = TransformOrigin(1f, 1f),
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    ),
                    exit = fadeOut(
                        animationSpec = tween(durationMillis = 110, delayMillis = exitDelay)
                    ) + slideOutVertically(
                        targetOffsetY = { it / 3 },
                        animationSpec = tween(durationMillis = 130, delayMillis = exitDelay)
                    ) + scaleOut(
                        targetScale = 0.9f,
                        transformOrigin = TransformOrigin(1f, 1f),
                        animationSpec = tween(durationMillis = 120, delayMillis = exitDelay)
                    )
                ) {
                    val pillContainer = option.containerColor
                        ?: MaterialTheme.colorScheme.secondaryContainer
                    val pillContent = option.contentColor
                        ?: MaterialTheme.colorScheme.onSecondaryContainer
                    val badgeBg = option.iconContainerColor
                        ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    val badgeTint = option.iconTint
                        ?: MaterialTheme.colorScheme.primary

                    Surface(
                        onClick = {
                            onExpandedChange(false)
                            option.onClick()
                        },
                        shape = RoundedCornerShape(50),
                        color = pillContainer,
                        contentColor = pillContent,
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .heightIn(min = 52.dp)
                            .semantics {
                                role = Role.Button
                                contentDescription = option.label
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = 20.dp,
                                end = 10.dp,
                                top = 8.dp,
                                bottom = 8.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = pillContent
                            )
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(color = badgeBg, shape = CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = option.icon,
                                    contentDescription = null,
                                    tint = badgeTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Main '+' FAB pinned strictly to fixed 56.dp bounding box so it never shifts 1 px
            PillsUpMainFab(
                expanded = expanded,
                onClick = { onExpandedChange(!expanded) },
                openMenuDescription = openMenuDescription,
                closeMenuDescription = closeMenuDescription,
                expandedStateDescription = expandedStateDescription,
                collapsedStateDescription = collapsedStateDescription
            )
        }
    }
}

@Composable
private fun PillsUpMainFab(
    expanded: Boolean,
    onClick: () -> Unit,
    openMenuDescription: String,
    closeMenuDescription: String,
    expandedStateDescription: String,
    collapsedStateDescription: String
) {
    val rotationState = animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        animationSpec = spring(
            dampingRatio = 0.6f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pillsUpFabRotation"
    )
    val cornerRadiusState = animateDpAsState(
        targetValue = if (expanded) 28.dp else 18.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pillsUpFabCorner"
    )
    val fabShape = remember(cornerRadiusState) {
        AnimatedRoundedCornerShape(cornerRadiusState)
    }
    val containerColor by animateColorAsState(
        targetValue = if (expanded) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        label = "pillsUpFabContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (expanded) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onPrimaryContainer
        },
        label = "pillsUpFabContent"
    )

    FloatingActionButton(
        onClick = onClick,
        containerColor = containerColor,
        contentColor = contentColor,
        shape = fabShape,
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 6.dp,
            pressedElevation = 8.dp
        ),
        modifier = Modifier
            .size(56.dp)
            .semantics {
                contentDescription = if (expanded) closeMenuDescription else openMenuDescription
                stateDescription = if (expanded) expandedStateDescription else collapsedStateDescription
            }
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer { rotationZ = rotationState.value }
        )
    }
}

private class AnimatedRoundedCornerShape(
    private val cornerRadiusState: State<Dp>
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val radiusPx = with(density) {
            cornerRadiusState.value.toPx().coerceIn(0f, min(size.width, size.height) / 2f)
        }
        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(radiusPx, radiusPx)
            )
        )
    }
}
