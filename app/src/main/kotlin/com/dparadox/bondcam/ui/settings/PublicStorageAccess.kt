package com.dparadox.bondcam.ui.settings

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.storage.PublicStorage
import com.dparadox.bondcam.storage.StorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Whether BondCam may use the visible "BondCam" folder, and how to ask for it. [granted] updates when the person comes back from the system screen. */
class PublicStorageAccess(val granted: Boolean, val request: () -> Unit)

@Composable
fun rememberPublicStorageAccess(): PublicStorageAccess {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(PublicStorage.hasAccess(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = PublicStorage.hasAccess(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = PublicStorage.hasAccess(context) }
    return remember(granted) {
        PublicStorageAccess(granted) {
            val intent = PublicStorage.settingsIntent(context)
            if (intent == null) {
                legacy.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } else {
                runCatching { context.startActivity(intent) }.onFailure {
                    runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                }
            }
        }
    }
}

/** Tells the Storage settings page where recordings are saved right now. */
@HiltViewModel
class StorageInfoViewModel @Inject constructor(private val storage: StorageManager) : ViewModel() {
    fun folderPath(settings: AppSettings): String? = storage.resolveRoot(settings)?.let { storage.baseDir(it).path }
}
