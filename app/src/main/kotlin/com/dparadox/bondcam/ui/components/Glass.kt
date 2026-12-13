package com.dparadox.bondcam.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The prototype's card: a flat raised surface with a hairline border and a faint wash of [tint] in the
 * corner. Replaces the old animated "liquid glass" so cards are calm and cheap to draw on old phones.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val fill = MaterialTheme.colorScheme.surfaceContainer
    var m = modifier.clip(shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(
        m
            .background(fill)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.06f), Color.Transparent)))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        content = content,
    )
}
