package com.dparadox.bondcam.ui.shell

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import com.dparadox.bondcam.R

enum class TopLevelDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Dashboard("dashboard", R.string.nav_dashboard, Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    Cameras("cameras", R.string.nav_cameras, Icons.Outlined.Videocam, Icons.Filled.Videocam),
    Gallery("gallery", R.string.nav_gallery, Icons.Outlined.VideoLibrary, Icons.Filled.VideoLibrary),
    Events("events", R.string.nav_events, Icons.Outlined.Notifications, Icons.Filled.Notifications),
    Settings("settings", R.string.nav_settings, Icons.Outlined.Settings, Icons.Filled.Settings),
}
