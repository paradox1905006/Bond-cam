package com.dparadox.bondcam.data

import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.database.CameraEntity
import com.dparadox.bondcam.core.model.Camera
import com.dparadox.bondcam.core.security.SecretStore
import com.dparadox.bondcam.rtsp.RtspTestResult
import com.dparadox.bondcam.rtsp.RtspTester
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Cameras live in Room; their passwords live only in the encrypted secret store. */
@Singleton
class CameraRepository @Inject constructor(
    private val dao: CameraDao,
    private val secrets: SecretStore,
    private val tester: RtspTester,
    private val time: TimeSource,
) {
    fun observeAll(): Flow<List<Camera>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }
    fun observe(id: Long): Flow<Camera?> = dao.observe(id).map { it?.toModel() }
    suspend fun get(id: Long): Camera? = dao.get(id)?.toModel()

    /** A blank [password] on an existing camera keeps the stored one. */
    suspend fun save(camera: Camera, password: String?): Long {
        val existing = if (camera.id != 0L) dao.get(camera.id) else null
        val id = if (existing == null) {
            dao.insert(camera.toEntity(0, time.nowMillis(), needsPassword = false))
        } else {
            dao.update(camera.toEntity(existing.id, existing.createdAt, existing.needsPassword))
            existing.id
        }
        if (!password.isNullOrEmpty()) secrets.put(Camera.passwordSecretName(id), password)
        val hasPassword = runCatching { secrets.contains(Camera.passwordSecretName(id)) }.getOrDefault(false)
        val needs = camera.username.isNotEmpty() && !hasPassword
        dao.get(id)?.let { dao.update(it.copy(needsPassword = needs)) }
        return id
    }

    /** Quick audio switch. The recorder notices the change and restarts that camera's session without audio or with it. */
    suspend fun setAudio(id: Long, enabled: Boolean) = dao.setAudio(id, enabled)

    /** Switches a camera on or off. The recorder notices and starts or stops that camera. */
    suspend fun setEnabled(id: Long, enabled: Boolean) = dao.setEnabled(id, enabled)

    suspend fun delete(id: Long) {
        dao.delete(id)
        secrets.remove(Camera.passwordSecretName(id))
    }

    fun password(id: Long): String? = runCatching { secrets.get(Camera.passwordSecretName(id)) }.getOrNull()

    suspend fun test(camera: Camera, password: String?): RtspTestResult = tester.test(camera, password)

    private fun CameraEntity.toModel() = Camera(
        id = id, name = name, host = host, port = port, path = path, username = username,
        transport = transport, enabled = enabled, audioEnabled = audioEnabled, needsPassword = needsPassword,
        secure = secure,
    )

    private fun Camera.toEntity(id: Long, createdAt: Long, needsPassword: Boolean) = CameraEntity(
        id = id, name = name.trim(), host = host.trim(), port = port, path = path.trim(), username = username.trim(),
        transport = transport, enabled = enabled, audioEnabled = audioEnabled, needsPassword = needsPassword,
        createdAt = createdAt, secure = secure,
    )
}
