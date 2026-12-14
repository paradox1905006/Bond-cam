package com.dparadox.bondcam.ui.shell

import androidx.compose.foundation.layout.Row
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NamedNavArgument
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExitTransition
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dparadox.bondcam.ui.cameras.CameraDetailScreen
import com.dparadox.bondcam.ui.cameras.CameraEditScreen
import com.dparadox.bondcam.ui.cameras.CameraListScreen
import com.dparadox.bondcam.ui.cameras.LivePreviewScreen
import com.dparadox.bondcam.ui.dashboard.DashboardScreen
import com.dparadox.bondcam.ui.diagnostics.DiagnosticsScreen
import com.dparadox.bondcam.ui.logs.LogScreen
import com.dparadox.bondcam.ui.events.EventsScreen
import com.dparadox.bondcam.ui.gallery.DownloadsScreen
import com.dparadox.bondcam.ui.gallery.GalleryScreen
import com.dparadox.bondcam.ui.gallery.PlayerScreen
import com.dparadox.bondcam.ui.stream.StreamScreen
import com.dparadox.bondcam.ui.components.LocalOnBack
import com.dparadox.bondcam.ui.queue.QueueScreen
import com.dparadox.bondcam.ui.settings.SettingsScreen
import com.dparadox.bondcam.ui.settings.SettingsSection
import com.dparadox.bondcam.ui.settings.SettingsSectionScreen
import com.dparadox.bondcam.ui.setup.BotScreen
import com.dparadox.bondcam.ui.setup.GroupsScreen
import com.dparadox.bondcam.ui.setup.SetupScreen
import com.dparadox.bondcam.ui.setup.TelegramLoginScreen
import com.dparadox.bondcam.ui.backup.BackupScreen

/** Width in dp at which the bottom bar becomes a navigation rail (Material compact/medium split). */
private const val RAIL_MIN_WIDTH_DP = 600

private object Routes {
    const val SETUP = "setup"
    const val TELEGRAM = "telegram"
    const val GROUPS = "groups"
    const val QUEUE = "queue"
    const val DOWNLOADS = "downloads"
    const val DIAGNOSTICS = "diagnostics"
    const val LOGS = "logs"
    const val BACKUP = "backup"
    const val BOT = "bot"
    const val SETTINGS_SECTION = "settings/{section}"
    const val CAMERA = "camera/{id}"
    const val CAMERA_EDIT = "camera_edit/{id}"
    const val CAMERA_PREVIEW = "camera_preview/{id}"
    const val PLAYER = "player/{fileId}"
    const val STREAM = "stream/{fileId}"
    fun settingsSection(s: SettingsSection) = "settings/${s.name}"
    fun camera(id: Long) = "camera/$id"
    fun cameraEdit(id: Long) = "camera_edit/$id"
    fun cameraPreview(id: Long) = "camera_preview/$id"
    fun player(fileId: String) = "player/$fileId"
    fun stream(fileId: String) = "stream/$fileId"
}

private const val NAV_FADE_MS = 140

/**
 * A destination whose root is always an opaque, full-size surface. A screen with a see-through root shows whatever is
 * underneath it (the previous screen while the transition runs), which reads as leftover text.
 */
private fun NavGraphBuilder.screen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit,
) = composable(route, arguments) { entry ->
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content(entry) }
}

/** Gives a sub-screen a back arrow in its title bar. */
@Composable
private fun WithBack(nav: NavHostController, content: @Composable () -> Unit) {
    val back: () -> Unit = { nav.popBackStack() }
    CompositionLocalProvider(LocalOnBack provides back) { content() }
}

@Composable
fun MainShell(shellViewModel: ShellViewModel = hiltViewModel()) {
    val unread by shellViewModel.unreadEvents.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val useRail = LocalConfiguration.current.screenWidthDp >= RAIL_MIN_WIDTH_DP

    val navigateTop: (TopLevelDestination) -> Unit = { d ->
        nav.navigate(d.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val isSelected: (TopLevelDestination) -> Boolean = { d ->
        currentDestination?.hierarchy?.any { it.route == d.route } == true
    }
    val idArg = listOf(navArgument("id") { type = NavType.LongType })
    // Only the five tabs show the navigation bar; every other screen is full screen with a back arrow.
    val showBars = currentDestination == null || TopLevelDestination.entries.any { isSelected(it) }

    // The bar slides away while the list is scrolled down and comes back when it is scrolled up (or on another screen).
    var barHidden by remember { mutableStateOf(false) }
    val hideThresholdPx = with(LocalDensity.current) { 16.dp.toPx() }
    val barScroll = remember(hideThresholdPx) {
        object : NestedScrollConnection {
            private var travelled = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                // A change of direction starts counting again, so a small wobble does not flip the bar.
                if ((dy < 0f) != (travelled < 0f)) travelled = 0f
                travelled += dy
                // The finger moves up (negative) while the list goes down.
                if (travelled < -hideThresholdPx) barHidden = true else if (travelled > hideThresholdPx) barHidden = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(currentDestination?.route) { barHidden = false }

    Row(Modifier.fillMaxSize()) {
        if (useRail && showBars) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                TopLevelDestination.entries.forEach { d ->
                    NavigationRailItem(
                        selected = isSelected(d), onClick = { navigateTop(d) },
                        icon = { Icon(if (isSelected(d)) d.selectedIcon else d.icon, contentDescription = null) },
                        label = { Text(stringResource(d.labelRes), style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        }
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail && showBars) {
                    AnimatedVisibility(
                        visible = !barHidden,
                        enter = slideInVertically { it } + expandVertically() + fadeIn(),
                        exit = slideOutVertically { it } + shrinkVertically() + fadeOut(),
                    ) {
                        FloatingNavBar(
                            selected = isSelected,
                            onSelect = navigateTop,
                            badgeFor = { if (it == TopLevelDestination.Events) unread else 0 },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(
                nav,
                startDestination = TopLevelDestination.Dashboard.route,
                modifier = Modifier.padding(padding).nestedScroll(barScroll),
                // The default is a 700 ms cross-fade in which the old and the new screen are both half transparent and
                // drawn on top of each other: that is the faint "ghost" of the previous screen's text. Instead the new
                // screen fades in quickly over the old one, which stays solid underneath until it is gone.
                enterTransition = { fadeIn(tween(NAV_FADE_MS)) },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { fadeIn(tween(NAV_FADE_MS)) },
                popExitTransition = { ExitTransition.None },
            ) {
                screen(TopLevelDestination.Dashboard.route) {
                    DashboardScreen(
                        onOpenSetup = { nav.navigate(Routes.SETUP) },
                        onOpenQueue = { nav.navigate(Routes.QUEUE) },
                        onOpenCamera = { nav.navigate(Routes.camera(it)) },
                        onAddCamera = { nav.navigate(Routes.cameraEdit(0)) },
                    )
                }
                screen(TopLevelDestination.Cameras.route) {
                    CameraListScreen(onAdd = { nav.navigate(Routes.cameraEdit(0)) }, onOpen = { nav.navigate(Routes.camera(it)) })
                }
                screen(TopLevelDestination.Gallery.route) { GalleryScreen(onOpen = { nav.navigate(Routes.player(it)) }, onStream = { nav.navigate(Routes.stream(it)) }) }
                screen(TopLevelDestination.Events.route) { EventsScreen() }
                screen(TopLevelDestination.Settings.route) {
                    SettingsScreen(
                        onTelegram = { nav.navigate(Routes.TELEGRAM) },
                        onGroups = { nav.navigate(Routes.GROUPS) },
                        onBot = { nav.navigate(Routes.BOT) },
                        onBackup = { nav.navigate(Routes.BACKUP) },
                        onDownloads = { nav.navigate(Routes.DOWNLOADS) },
                        onDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) },
                        onLogs = { nav.navigate(Routes.LOGS) },
                        onQueue = { nav.navigate(Routes.QUEUE) },
                        onSetup = { nav.navigate(Routes.SETUP) },
                        onSection = { nav.navigate(Routes.settingsSection(it)) },
                    )
                }
                screen(Routes.SETTINGS_SECTION, listOf(navArgument("section") { type = NavType.StringType })) { entry ->
                    val section = SettingsSection.entries.firstOrNull { it.name == entry.arguments?.getString("section") }
                    if (section != null) WithBack(nav) { SettingsSectionScreen(section) }
                }
                screen(Routes.SETUP) {
                    WithBack(nav) {
                        SetupScreen(
                            onTelegram = { nav.navigate(Routes.TELEGRAM) },
                            onGroups = { nav.navigate(Routes.GROUPS) },
                            onCameras = { navigateTop(TopLevelDestination.Cameras) },
                        )
                    }
                }
                screen(Routes.TELEGRAM) { WithBack(nav) { TelegramLoginScreen(onGroups = { nav.navigate(Routes.GROUPS) }) } }
                screen(Routes.GROUPS) { WithBack(nav) { GroupsScreen(onBot = { nav.navigate(Routes.BOT) }) } }
                screen(Routes.BOT) { WithBack(nav) { BotScreen() } }
                screen(Routes.QUEUE) { WithBack(nav) { QueueScreen() } }
                screen(Routes.DOWNLOADS) { WithBack(nav) { DownloadsScreen() } }
                screen(Routes.DIAGNOSTICS) { WithBack(nav) { DiagnosticsScreen() } }
                screen(Routes.LOGS) { WithBack(nav) { LogScreen() } }
                screen(Routes.BACKUP) { WithBack(nav) { BackupScreen() } }
                screen(Routes.CAMERA, idArg) {
                    WithBack(nav) {
                        CameraDetailScreen(
                            onEdit = { nav.navigate(Routes.cameraEdit(it)) },
                            onPreview = { nav.navigate(Routes.cameraPreview(it)) },
                            onOpenFile = { nav.navigate(Routes.player(it)) },
                            onDeleted = { nav.popBackStack() },
                        )
                    }
                }
                screen(Routes.CAMERA_EDIT, idArg) { WithBack(nav) { CameraEditScreen(onDone = { nav.popBackStack() }) } }
                screen(Routes.CAMERA_PREVIEW, idArg) { WithBack(nav) { LivePreviewScreen() } }
                screen(Routes.PLAYER, listOf(navArgument("fileId") { type = NavType.StringType })) { WithBack(nav) { PlayerScreen() } }
                screen(Routes.STREAM, listOf(navArgument("fileId") { type = NavType.StringType })) { WithBack(nav) { StreamScreen() } }
            }
        }
    }
}
