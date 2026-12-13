package com.dparadox.bondcam.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dparadox.bondcam.core.model.FeatureStatus

/** Shows implemented / partially implemented / planned / not supported (spec rule 25), as a pill with a status dot. */
@Composable
fun FeatureStatusChip(status: FeatureStatus, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val dot = when (status) {
        FeatureStatus.IMPLEMENTED -> BondStatusColors.Healthy
        FeatureStatus.PARTIAL -> BondStatusColors.Warning
        FeatureStatus.PLANNED -> BondStatusColors.Idle
        FeatureStatus.NOT_SUPPORTED -> BondStatusColors.Live
    }
    val label = stringResource(
        when (status) {
            FeatureStatus.IMPLEMENTED -> R.string.status_implemented
            FeatureStatus.PARTIAL -> R.string.status_partial
            FeatureStatus.PLANNED -> R.string.status_planned
            FeatureStatus.NOT_SUPPORTED -> R.string.status_not_supported
        },
    )
    Surface(
        modifier = modifier,
        color = dot.copy(alpha = 0.14f),
        contentColor = colors.onSurface,
        shape = CircleShape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Text(text = label, style = MaterialTheme.typography.labelMedium)
        }
    }
}
