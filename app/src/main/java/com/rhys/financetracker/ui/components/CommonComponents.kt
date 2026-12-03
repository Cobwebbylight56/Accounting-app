package com.rhys.financetracker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rhys.financetracker.ui.theme.FinanceTheme

/**
 * The building blocks every screen is made of.
 *
 * Keeping them here means a change to, say, how an empty screen looks happens
 * once rather than in a dozen places, and it keeps each screen file short
 * enough to read in one sitting.
 */

/**
 * A titled card. The standard container for a block of related information.
 *
 * Vision 2: a very round card with a hairline edge, and a small bubble in
 * the bottom bar's colours beside its title.
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CARD_RADIUS),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, FinanceTheme.colors.cardEdge),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .padding(end = 10.dp)
                        .size(10.dp)
                        .background(FinanceTheme.colors.navSelected.brush, CircleShape),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                action?.invoke()
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

/**
 * A tab drawn as a pill: the chosen one a little gradient bubble, the rest
 * quiet. [dot] is a person's colour, when the tab is a person. Choosing one
 * fades its bubble in, with a little bounce, as the last one's fades out.
 */
@Composable
fun PillTab(label: String, selected: Boolean, onClick: () -> Unit, dot: Color? = null) {
    val colors = FinanceTheme.colors
    val on by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 420f),
        label = "pill tab",
    )
    val shown = on.coerceIn(0f, 1f)
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick,
        modifier = Modifier.semantics {
            // Says which one is chosen: whose money, which account.
            this.selected = selected
            role = Role.Tab
        }.graphicsLayer {
            // The spring overshoots: a touch bigger as it's chosen, smaller as it's left.
            val scale = 1f + 0.5f * (on - shown)
            scaleX = scale
            scaleY = scale
        },
    ) {
        Row(
            modifier = Modifier
                .background(colors.navSelected.brush, alpha = shown)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dot != null) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(dot, CircleShape),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.onSurface, colors.onNavSelected, shown),
            )
        }
    }
}

/** How round a card is: a bubble, not a box. */
val CARD_RADIUS = 26.dp

/**
 * A bubble: a gradient in [bubble]'s two colours, glowing softly in them,
 * with two translucent circles drifting off its edges — the Home tiles, a
 * card's balance. Text on it is [com.rhys.financetracker.ui.theme.FinanceColors.onTile].
 */
@Composable
fun BubbleSurface(
    bubble: com.rhys.financetracker.ui.theme.Bubble,
    modifier: Modifier = Modifier,
    radius: androidx.compose.ui.unit.Dp = 28.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            // A soft glow in the bubble's own colours, not a grey shadow.
            .shadow(elevation = 14.dp, shape = shape, ambientColor = bubble.start, spotColor = bubble.end)
            .clip(shape)
            .background(bubble.brush)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .drawBehind {
                // Two bubbles drifting off the edges, and light across the top.
                drawCircle(
                    color = Color.White.copy(alpha = 0.13f),
                    radius = size.minDimension * 0.62f,
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.98f, size.height * 0.02f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.08f),
                    radius = size.minDimension * 0.34f,
                    center = androidx.compose.ui.geometry.Offset(size.width * 0.08f, size.height * 1.02f),
                )
                drawRect(
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                        endY = size.height * 0.55f,
                    ),
                )
            },
        content = content,
    )
}

/**
 * Shown when a list has nothing in it.
 *
 * An empty screen is a chance to explain the next step, not a dead end, so this
 * always takes a message and usually an action.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(actionLabel)
            }
        }
    }
}

/** Full-screen spinner, used only while the first load is in flight. */
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/**
 * A headline figure — the shape used all over the dashboard.
 *
 * @param emphasis tints the value; used to make a negative balance obvious
 *   without relying on the reader noticing a minus sign.
 */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    emphasis: StatEmphasis = StatEmphasis.NEUTRAL,
    onClick: (() -> Unit)? = null,
) {
    val colors = FinanceTheme.colors
    val valueColor = when (emphasis) {
        StatEmphasis.POSITIVE -> colors.positive
        StatEmphasis.NEGATIVE -> colors.negative
        StatEmphasis.WARNING -> colors.warning
        StatEmphasis.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick ?: {},
        enabled = onClick != null,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, FinanceTheme.colors.cardEdge),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            caption?.let {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

enum class StatEmphasis { NEUTRAL, POSITIVE, NEGATIVE, WARNING }

/** A small round colour swatch, used beside categories, people and accounts. */
@Composable
fun ColorDot(color: Color, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 12.dp) {
    Surface(modifier = modifier.size(size), shape = CircleShape, color = color) {}
}

/**
 * The confirmation shown before anything irreversible.
 *
 * Deletion in this app is genuinely permanent, so the wording always says what
 * will be lost and offers archiving where that is the better answer.
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    isDestructive: Boolean = false,
    alternativeLabel: String? = null,
    onAlternative: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        },
        dismissButton = {
            Row {
                if (alternativeLabel != null && onAlternative != null) {
                    TextButton(onClick = { onAlternative(); onDismiss() }) {
                        Text(alternativeLabel)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** An inline error message with a retry action. */
@Composable
fun ErrorBanner(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        // Said aloud when it appears, wherever on the page it is.
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (onRetry != null || onDismiss != null) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    onRetry?.let {
                        OutlinedButton(onClick = it) { Text("Try again") }
                    }
                    onDismiss?.let {
                        TextButton(onClick = it) { Text("Dismiss") }
                    }
                }
            }
        }
    }
}

/**
 * A label with a switch, filling the width.  Used by every form that has an
 * on/off option, so the alignment and tap target are identical everywhere.
 */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    // The whole row is the switch: one stop that says its name and state.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge)
            description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** Standard page padding, so every screen breathes the same way. */
val ScreenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
