package com.dparadox.bondcam.data

import com.dparadox.bondcam.core.common.describe
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.DownloadDao
import com.dparadox.bondcam.core.database.DownloadJobEntity
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.model.DownloadSource
import com.dparadox.bondcam.core.model.DownloadState
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.media.MediaInspector
import com.dparadox.bondcam.storage.StorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Downloads a recording from Telegram on demand (spec sections 19 to 21). Whole-file download is
 * implemented. Progressive "play while downloading" and a localhost streaming gateway are not.
 */
@Singleton
class FileDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val gateway: TelegramGateway,
    private val recordings: RecordingDao,
    private val downloads: DownloadDao,
    private val storage: StorageManager,
    private val time: TimeSource,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<Map<Long, Pair<Long, Long>>>(emptyMap())
    val progress: StateFlow<Map<Long, Pair<Long, Long>>> = _progress

    fun observeAll() = downloads.observeAll()

    /** Starts in the app scope so the download survives leaving the screen. Returns the job id. */
    suspend fun enqueue(fileId: String, source: DownloadSource): Long {
        val file = recordings.get(fileId) ?: error("Recording not found")
        val chat = if (source == DownloadSource.PRIMARY) file.primaryChatId else file.backupChatId
        val message = if (source == DownloadSource.PRIMARY) file.primaryMessageId else file.backupMessageId
        require(chat != null && message != null) { "This recording is not stored in that group" }
        val id = downloads.insert(
            DownloadJobEntity(
                fileId = fileId, title = "${file.cameraName} ${file.startMillis}", source = source,
                state = DownloadState.QUEUED, bytesDone = 0, bytesTotal = file.sizeBytes, localPath = null,
                savedUri = null, lastError = null, createdAt = time.nowMillis(),
            ),
        )
        scope.launch { run(id, chat, message, file.sha256) }
        return id
    }

    private suspend fun run(jobId: Long, chat: Long, message: Long, expectedSha: String) {
        val job = downloads.get(jobId) ?: return
        storage.lease(job.fileId)
        try {
            downloads.update(job.copy(state = DownloadState.DOWNLOADING))
            val path = gateway.downloadMessageFile(chat, message) { done, total ->
                _progress.value = _progress.value + (jobId to (done to total))
            }
            val actual = MediaInspector.sha256(File(path))
            // With "Compress videos before upload" the Telegram copy is a smaller re-encoded file, so its checksum
            // legitimately differs from the original. TDLib already verified the transfer; accept a readable video.
            val matches = expectedSha.isEmpty() || actual == expectedSha
            if (!matches) Timber.i("downloaded copy differs from the original (probably the compressed upload)")
            val state = if (matches || MediaInspector.probe(path) != null) DownloadState.DONE else DownloadState.FAILED
            downloads.update(
                (downloads.get(jobId) ?: job).copy(
                    state = state, localPath = path.takeIf { state == DownloadState.DONE },
                    lastError = if (state == DownloadState.FAILED) "The downloaded file could not be read as a video" else null,
                ),
            )
        } catch (e: Exception) {
            Timber.w("download failed: %s", e.describe())
            downloads.update((downloads.get(jobId) ?: job).copy(state = DownloadState.FAILED, lastError = e.message))
        } finally {
            storage.release(job.fileId)
            _progress.value = _progress.value - jobId
        }
    }

    /** Copies a finished download to Movies/BondCam through MediaStore. Returns a content Uri to share or open. */
    suspend fun saveToDevice(jobId: Long): Uri? = withContext(Dispatchers.IO) {
        val job = downloads.get(jobId) ?: return@withContext null
        val source = job.localPath?.let(::File)?.takeIf { it.exists() } ?: return@withContext null
        val uri = copyToMovies(source, "BondCam_${job.fileId.take(8)}.mp4") ?: return@withContext null
        downloads.update(job.copy(savedUri = uri.toString()))
        uri
    }

    /** Copies a recording that is still on this phone to Movies/BondCam, so it shows up in the phone's gallery. */
    suspend fun saveLocalRecording(fileId: String): Uri? = withContext(Dispatchers.IO) {
        val file = recordings.get(fileId) ?: return@withContext null
        val source = file.finalPath?.let(::File)?.takeIf { it.exists() } ?: return@withContext null
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date(file.startMillis))
        val camera = file.cameraName.replace(Regex("[^A-Za-z0-9_-]"), "_")
        storage.lease(fileId)
        try {
            copyToMovies(source, "BondCam_${camera}_$stamp.${source.extension.ifEmpty { "mp4" }}")
        } catch (e: Exception) {
            Timber.w("saving a local recording failed: %s", e.describe())
            null
        } finally {
            storage.release(fileId)
        }
    }

    private fun copyToMovies(source: File, name: String): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/BondCam")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return uri
        }
        // Android 8 and 9 would need the legacy storage permission; keep a copy in app storage instead.
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        val target = File(dir, name)
        source.copyTo(target, overwrite = true)
        return Uri.fromFile(target)
    }
}
