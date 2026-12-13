package com.dparadox.bondcam.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dparadox.bondcam.core.designsystem.BondStatusColors
import com.dparadox.bondcam.core.designsystem.MonoFamily
import com.dparadox.bondcam.runtime.CameraRecState
import com.dparadox.bondcam.ui.dashboard.camStateText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The prototype's card: raised surface, hairline border, optional tap. Content is a column. */
@Composable
fun ProtoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassPanel(modifier, shape = MaterialTheme.shapes.medium, tint = tint, onClick = onClick) {
        Column(content = content)
    }
}

/** Small caps section label such as "CAMERAS" or "DEVICE HEALTH". */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.padding(start = 6.dp, top = 10.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
    )
}

/** Rounded status chip with an optional leading dot: Recording, Reconnecting, Standby, Disabled, Uploaded... */
@Composable
fun StatusPill(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier, dot: Boolean = false) {
    Row(
        modifier.background(bg, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot) Box(Modifier.size(6.dp).background(fg, CircleShape))
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
    }
}

/** The state chip of one camera, coloured like the prototype: red Recording, amber Reconnecting, blue Standby, grey Disabled. */
@Composable
fun CameraStatePill(state: CameraRecState?, enabled: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (fg, bg) = when {
        !enabled -> scheme.onSurfaceVariant to scheme.surfaceContainerHighest
        state is CameraRecState.Recording -> BondStatusColors.Live to BondStatusColors.LiveContainer
        state == null || state == CameraRecState.Idle -> scheme.primary to scheme.primaryContainer
        else -> BondStatusColors.Warning to BondStatusColors.WarningContainer
    }
    StatusPill(stringResource(camStateText(state, enabled)), fg, bg, modifier, dot = enabled && state is CameraRecState.Recording)
}

/** A round tinted tile holding one icon: the leading mark of rows and tiles. */
@Composable
fun IconCircle(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).background(tint.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** Progress ring with "done/total" in the middle, as on the dashboard's "Finish setting up" card. */
@Composable
fun RingProgress(done: Int, total: Int, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val arc = MaterialTheme.colorScheme.primary
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2
            val d = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), d, style = Stroke(stroke))
            val sweep = if (total > 0) 360f * done / total else 0f
            drawArc(arc, -90f, sweep, false, Offset(inset, inset), d, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$done", style = MaterialTheme.typography.titleMedium)
            Text("/$total", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The picture of a camera: the thumbnail of its latest recording on a dark scene, with the prototype's small mono labels
 * over it. [topLabel] sits top left ("REC · HOME CAMERA"), [centerLabel] in the middle ("RECONNECTING…"), [bottomRight] bottom right (a timer).
 */
@Composable
fun CameraPicture(
    thumbnailPath: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 14.dp,
    dim: Float = 0f,
    topLabel: String? = null,
    centerLabel: String? = null,
    bottomRight: String? = null,
    live: Boolean = false,
) {
    val bitmap by produceState<Bitmap?>(null, thumbnailPath) {
        value = thumbnailPath?.let { p -> withContext(Dispatchers.IO) { if (File(p).exists()) BitmapFactory.decodeFile(p) else null } }
    }
    Box(
        modifier.clip(RoundedCornerShape(corner)).background(Brush.verticalGradient(listOf(Color(0xFF1B2733), Color(0xFF0A0F15)))),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        if (topLabel != null) {
            Row(Modifier.align(Alignment.TopStart).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (live) Box(Modifier.size(6.dp).background(BondStatusColors.Live, CircleShape))
                Text(topLabel, color = Color.White, fontFamily = MonoFamily, fontSize = 10.sp, maxLines = 1)
            }
        }
        if (centerLabel != null) {
            Text(
                centerLabel,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                color = Color.White, fontFamily = MonoFamily, fontSize = 10.sp, maxLines = 1,
            )
        }
        if (bottomRight != null) {
            Text(
                bottomRight,
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                color = Color.White, fontFamily = MonoFamily, fontSize = 11.sp, maxLines = 1,
            )
        }
    }
}

/** "27.4" and "GB" for a byte count, so the number can be large and the unit small. */
fun splitBytes(bytes: Long): Pair<String, String> = when {
    bytes >= 1L shl 30 -> "%.1f".format(bytes / (1L shl 30).toDouble()) to "GB"
    bytes >= 1L shl 20 -> "%.0f".format(bytes / (1L shl 20).toDouble()) to "MB"
    bytes >= 1L shl 10 -> "%.0f".format(bytes / 1024.0) to "KB"
    else -> "$bytes" to "B"
}

/** Title block of a bottom-bar tab: big title, muted subtitle, and an optional action pill on the right. */
@Composable
fun TabHeader(title: String, subtitle: String?, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        action?.invoke()
    }
}

/** The tinted pill beside a tab title: "+ Add", "All". */
@Composable
fun HeaderPill(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
    }
}

/** One labelled row inside a card: icon circle, title, value (optionally mono) and a divider above all but the first. */
@Composable
fun InfoRow(icon: ImageVector, tint: Color, title: String, value: String, mono: Boolean = false, divider: Boolean = true) {
    Column {
        if (divider) HorizontalDivider(Modifier.padding(start = 70.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconCircle(icon, tint, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = if (mono) MonoFamily else null,
                )
            }
        }
    }
}

/** The prototype's switch: the thumb carries a check mark while on. */
@Composable
fun ProtoSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        thumbContent = if (checked) {
            { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SwitchDefaults.IconSize)) }
        } else null,
    )
}

/** A settings row: icon circle, title, one-line summary, and a chevron (when tappable) or a custom trailing control. */
@Composable
fun SettingsRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier) {
        if (divider) HorizontalDivider(Modifier.padding(start = 70.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconCircle(icon, tint, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (trailing != null) trailing()
            else if (onClick != null) Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Pill-shaped choice bar (15 / 30 / 45 / 60 min, Light / Dark / AMOLED). The chosen option is filled with the accent colour.
 *
 * Every label stays fully readable: the widest label is measured with the real font (so the system font size counts), and
 * when all options do not fit on one row they wrap into two (or more) equal rows instead of being squeezed and cut.
 * The fill is drawn by each option itself, so nothing slides or overlaps the neighbouring labels.
 */
@Composable
fun SegmentedControl(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = 4.dp
        val inner = 4.dp
        val cellPad = 14.dp
        val gapPx = with(density) { gap.roundToPx() }
        val innerPx = with(density) { (inner * 2).roundToPx() }
        val cellPadPx = with(density) { (cellPad * 2).roundToPx() }
        val widest = options.maxOfOrNull { measurer.measure(text = it, style = style, maxLines = 1, softWrap = false).size.width } ?: 0
        val cell = widest + cellPadPx
        val avail = constraints.maxWidth - innerPx
        var cols = options.size.coerceAtLeast(1)
        while (cols > 1 && cols * cell + (cols - 1) * gapPx > avail) cols--
        // Balance the rows: 4 options that do not fit in one row become 2 + 2, not 3 + 1.
        val rowCount = (options.size + cols - 1) / cols
        cols = ((options.size + rowCount - 1) / rowCount).coerceAtLeast(1)
        val rows = options.withIndex().toList().chunked(cols)
        Column(
            Modifier.fillMaxWidth()
                .clip(if (rows.size == 1) CircleShape else RoundedCornerShape(26.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(inner),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { (i, label) ->
                        val on = i == selected
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                                .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(i) })
                                .padding(horizontal = cellPad),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                style = style,
                                textAlign = TextAlign.Center,
                                // One line while it fits; only at an extreme font size one column may wrap rather than cut.
                                maxLines = if (cols == 1) 2 else 1,
                                softWrap = cols == 1,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // Keep the cells of a shorter last row the same width as the rows above it.
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A tinted note box: used for safety notes and "read before switching it on" warnings. */
@Composable
fun NoteBox(text: String, icon: ImageVector, tint: Color, modifier: Modifier = Modifier, title: String? = null) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(tint.copy(alpha = 0.14f)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
        }
    }
}
