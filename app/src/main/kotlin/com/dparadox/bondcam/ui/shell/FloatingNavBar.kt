package com.dparadox.bondcam.ui.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dparadox.bondcam.core.designsystem.BondStatusColors

/**
 * Prototype-style floating pill bar: only the selected tab shows its label, inside a tinted capsule.
 *
 * Fixes the prototype bug where the Events label was cut to "Even" by its badge: the badge sits on the
 * icon (never in the text's row), and the label is single-line with no width cap, so the capsule grows
 * to fit the whole word while the unselected tabs share the remaining width.
 */
@Composable
fun FloatingNavBar(
    selected: (TopLevelDestination) -> Boolean,
    onSelect: (TopLevelDestination) -> Unit,
    badgeFor: (TopLevelDestination) -> Int,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(32.dp)
    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = MaterialTheme.colorScheme.background)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .padding(6.dp)
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TopLevelDestination.entries.forEach { d ->
                val isSel = selected(d)
                NavPill(d, isSel, badgeFor(d), onClick = { onSelect(d) }, modifier = if (isSel) Modifier else Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun NavPill(d: TopLevelDestination, isSelected: Boolean, badge: Int, onClick: () -> Unit, modifier: Modifier) {
    val bg by animateColorAsState(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0f), label = "navBg")
    val fg = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(d.labelRes)
    val a11y = if (badge > 0) "$label, $badge" else label
    Row(
        modifier
            .height(52.dp)
            .defaultMinSize(minWidth = 52.dp)
            .clip(CircleShape)
            .background(bg)
            .semantics { contentDescription = a11y; selected = isSelected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = if (isSelected) 18.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (isSelected) d.selectedIcon else d.icon, contentDescription = null, tint = fg, modifier = Modifier.size(24.dp))
            if (badge > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 8.dp, y = (-6).dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .background(BondStatusColors.BadgeRed, CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (badge > 99) "99+" else badge.toString(), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        AnimatedVisibility(isSelected, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
            Row {
                // Extra room when a badge hangs off the icon so it never overlaps the first letters.
                Spacer(Modifier.width(if (badge > 0) 14.dp else 8.dp))
                Text(
                    label,
                    color = fg,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Visible,
                )
            }
        }
    }
}
