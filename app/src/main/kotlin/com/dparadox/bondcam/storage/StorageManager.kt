package com.dparadox.bondcam.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.model.AppSettings
import com.dparadox.bondcam.logic.CleanupPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

data class StorageStatus(
    val root: File?,
    val removable: Boolean,
    val sdPresent: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
    val bondcamBytes: Long,
)

/**
 * Local buffer on internal storage or the SD card (spec section 12). Uses app-specific external
 * directories, which need no storage permission and survive on the SD card. A user-selected SAF
 * directory is not implemented.
 */
@Singleton
class StorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recordings: RecordingDao,
) {
    private val leases: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Marks a file as in use (player, download, upload) so cleanup never removes it. */
    fun lease(fileId: String) { leases += fileId }
    fun release(fileId: String) { leases -= fileId }
    fun leasedIds(): Set<String> = leases.toSet()

    private fun mountedDirs(): List<File> =
        context.getExternalFilesDirs(null).filterNotNull().filter {
            Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED
        }

    private fun sdCardDir(): File? = mountedDirs().firstOrNull { Environment.isExternalStorageRemovable(it) }

    /** Null means "recording must not start": the SD card was required but is missing. */
    fun resolveRoot(settings: AppSettings): File? {
        val sd = sdCardDir()
        val internal = mountedDirs().firstOrNull { !Environment.isExternalStorageRemovable(it) }
            ?: context.filesDir
        val root = when {
            settings.preferSdCard && sd != null -> sd
            settings.preferSdCard && settings.sdFallbackToInternal -> internal
            settings.preferSdCard -> null
            else -> internal
        } ?: return null
        val chosen = publicRootFor(root)
        if (chosen.path != lastLogged) {
            lastLogged = chosen.path
            Timber.tag("Storage").i("recordings are saved in %s", base(chosen).path)
        }
        return chosen.also { base(it).mkdirs() }
    }

    @Volatile private var lastLogged: String? = null

    /**
     * With "All files access" the folder goes to the top of the volume (for example /storage/1234-ABCD/BondCam), where file
     * managers show it. Without it, or when that folder cannot be written, the app's own hidden folder is used.
     */
    private fun publicRootFor(appDir: File): File {
        if (!PublicStorage.hasAccess(context)) return appDir
        val volume = appDir.path.substringBefore("/Android/data/", "").takeIf { it.startsWith("/storage/") }?.let(::File) ?: return appDir
        val target = File(volume, PublicStorage.FOLDER_NAME)
        val ok = (target.isDirectory || target.mkdirs()) && target.canWrite()
        if (!ok) Timber.tag("Storage").w("cannot write %s, using the app folder instead", target.path)
        return if (ok) volume else appDir
    }

    /** Roots on a storage volume (not inside Android/data, not the app's private files) hold the visible "BondCam" folder. */
    private fun isPublicRoot(root: File) = root.path.startsWith("/storage/") && !root.path.contains("/Android/")

    /** The folder BondCam keeps all its files in below [root]. */
    fun baseDir(root: File): File = base(root)

    private fun base(root: File) = File(root, if (isPublicRoot(root)) PublicStorage.FOLDER_NAME else "bondcam")
    private fun noMedia(dir: File) = dir.also { runCatching { File(it, ".nomedia").createNewFile() } }
    fun inProgressDir(root: File, cameraId: Long) = File(base(root), "recording/cam$cameraId").apply { mkdirs(); noMedia(parentFile ?: this) }
    fun finalDir(root: File, cameraId: Long) = File(base(root), "videos/cam$cameraId").apply { mkdirs() }
    fun thumbDir(root: File) = File(base(root), "thumbs").apply { mkdirs(); noMedia(this) }
    fun downloadsDir(root: File) = File(base(root), "downloads").apply { mkdirs() }

    suspend fun status(settings: AppSettings): StorageStatus {
        val root = resolveRoot(settings)
        val sd = sdCardDir()
        val used = recordings.localUsageBytes()
        if (root == null) return StorageStatus(null, false, sd != null, 0, 0, used)
        return try {
            val stat = StatFs(root.path)
            StorageStatus(
                root = root,
                removable = Environment.isExternalStorageRemovable(root),
                sdPresent = sd != null,
                totalBytes = stat.totalBytes,
                freeBytes = stat.availableBytes,
                bondcamBytes = used,
            )
        } catch (e: IllegalArgumentException) {
            StorageStatus(null, false, sd != null, 0, 0, used)
        }
    }

    /**
     * Deletes the oldest local files that are fully backed up and verified until [bytesToFree] is freed.
     * Anything not BACKUP_DONE, pinned, or in use is never touched (spec section 12).
     */
    suspend fun reclaim(bytesToFree: Long): Long {
        val victims = CleanupPolicy.select(recordings.cleanupCandidates(500), bytesToFree, leasedIds())
        var freed = 0L
        for (file in victims) {
            val path = file.finalPath ?: continue
            val f = File(path)
            val size = if (f.exists()) f.length() else 0L
            if (!f.exists() || f.delete()) {
                recordings.markLocalDeleted(file.fileId)
                freed += size
                Timber.i("reclaimed local file %s", file.fileId.take(8))
            }
        }
        return freed
    }
}
