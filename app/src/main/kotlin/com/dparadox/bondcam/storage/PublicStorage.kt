package com.dparadox.bondcam.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Recordings can live in a normal folder named "BondCam" at the top of the SD card (or internal storage), where every file
 * manager shows it. That needs "All files access" (Android 11 and newer) or the storage permission (older). Without it the app
 * keeps its files in its own folder under Android/data, which file managers hide on Android 11 and newer.
 */
object PublicStorage {
    const val FOLDER_NAME = "BondCam"

    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** The system screen where the person switches "All files access" on for this app; null before Android 11 (a normal permission dialog is used). */
    fun settingsIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName))
        } else null
}
