package com.dparadox.bondcam.logic

import com.dparadox.bondcam.core.database.RecordingFileEntity
import com.dparadox.bondcam.core.model.RecordingEngine
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TopicStrategy
import com.dparadox.bondcam.core.model.TransferStatus
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoliciesTest {

    private val utc: ZoneId = ZoneOffset.UTC

    // ---- segment naming ----
    @Test
    fun segmentNameRoundTrip() {
        val parsed = SegmentNaming.parse("cam7_20261123_235959.ts", utc)
        assertNotNull(parsed)
        assertEquals(7L, parsed!!.cameraId)
        assertEquals(1_795_478_399_000L, parsed.startMillis)
        assertNull(SegmentNaming.parse("random.ts", utc))
        assertEquals("cam7_20261123_235959_p2.mp4", SegmentNaming.finalName(7, parsed.startMillis, 2, utc))
    }

    // ---- topics ----
    @Test
    fun topicNamesAndKeys() {
        val start = 1_795_478_399_000L // 2026-11-23 23:59:59 UTC
        assertEquals("2026-11-23 \u2022 Gate", TopicNaming.name(TopicStrategy.CAMERA_DAY, "Gate", start, utc))
        assertEquals("2026-11 \u2022 Gate", TopicNaming.name(TopicStrategy.CAMERA_MONTH, "Gate", start, utc))
        assertEquals("Gate", TopicNaming.name(TopicStrategy.CAMERA_PERMANENT, "Gate", start, utc))
        assertEquals("2026-11-23", TopicNaming.bucket(TopicStrategy.DAY_ALL_CAMERAS, start, utc))
        assertEquals(0L, TopicNaming.keyCameraId(TopicStrategy.DAY_ALL_CAMERAS, 5))
        assertEquals("PRIMARY|-100|5|2026-11-23", TopicNaming.key(TopicRole.PRIMARY, -100, 5, "2026-11-23"))
        assertEquals(366 * 2, TopicNaming.estimatedTopicsPerYear(TopicStrategy.CAMERA_DAY, 2))
        assertEquals(366, TopicNaming.estimatedTopicsPerYear(TopicStrategy.DAY_ALL_CAMERAS, 4))
    }

    // ---- captions ----
    private val info = CaptionInfo(
        fileId = "11111111-2222-3333-4444-555555555555",
        cameraId = 7,
        cameraName = "Front Gate",
        startMillis = 1_795_478_399_000L,
        endMillis = 1_795_482_000_000L,
        partIndex = 1,
        width = 1920,
        height = 1080,
        codec = "H264",
        sizeBytes = 123_456_789,
        sha256 = "abcdef0123456789".repeat(4),
        zone = ZoneOffset.UTC,
    )

    @Test
    fun captionContainsMachineLineAndNoSecrets() {
        val caption = CaptionBuilder.build(info)
        assertTrue(caption.contains("#bondcam"))
        assertTrue(caption.contains("#frontgate"))
        assertFalse(caption.contains("#cam_"))
        assertTrue(caption.contains("Start: 2026-11-23 23:59:59"))
        assertTrue(caption.contains("End: 2026-11-24 01:00:00"))
        assertTrue(caption.contains("Duration: 1:00:01"))
        assertFalse(caption.contains("rtsp", ignoreCase = true))
        val parsed = CaptionBuilder.parseMachineLine(caption)
        assertNotNull(parsed)
        assertEquals(info.fileId, parsed!!.fileId)
        assertEquals(7L, parsed.cameraId)
        assertEquals(info.startMillis, parsed.startMillis)
        assertEquals(1, parsed.partIndex)
    }

    @Test
    fun cameraTagIsTheLowerCaseSavedNameWithoutSpaces() {
        assertEquals("frontgate", CaptionBuilder.cameraTag("Front Gate", 1))
        assertEquals("backyard", CaptionBuilder.cameraTag("  Back-Yard ", 2))
        assertEquals("camera9", CaptionBuilder.cameraTag("!!!", 9))
        assertEquals("cam101", CaptionBuilder.cameraTag("101", 3))
    }

    @Test
    fun captionKeepsStartEndDurationAndTagWhenShortened() {
        val caption = CaptionBuilder.build(info, maxLength = 260)
        assertTrue(caption.length <= 260)
        assertTrue(caption.contains("#frontgate"))
        assertTrue(caption.contains("Duration: 1:00:01"))
        assertNotNull(CaptionBuilder.parseMachineLine(caption))
    }

    @Test
    fun captionRespectsLengthLimitAndKeepsMachineLine() {
        val caption = CaptionBuilder.build(info, maxLength = 160)
        assertTrue(caption.length <= 160)
        assertNotNull(CaptionBuilder.parseMachineLine(caption))
    }

    // ---- capacity ----
    @Test
    fun capacityPlannerDetectsGrowingBacklog() {
        val ok = CapacityPlanner.plan(CapacityInput(2, 2000, 24.0, uplinkMbps = 50.0, localStorageGb = 64.0))
        assertFalse(ok.backlogGrowsDaily)
        val bad = CapacityPlanner.plan(CapacityInput(4, 4000, 24.0, uplinkMbps = 5.0, localStorageGb = 64.0))
        assertTrue(bad.backlogGrowsDaily)
        assertNotNull(bad.daysUntilLocalFull)
        assertTrue(bad.gbPerDay > 100)
    }

    // ---- safety policy ----
    private fun sample(battery: Int = 80, charging: Boolean = true, thermal: Int = 0, free: Long = 10L shl 30) =
        HealthSample(battery, charging, thermal, free, 64L shl 30)

    @Test
    fun safetyEscalatesImmediatelyAndRecoversWithHysteresis() {
        val policy = SafetyPolicy(recoverSamples = 3)
        assertEquals(SafetyLevel.NORMAL, policy.evaluate(sample()))
        assertEquals(SafetyLevel.EMERGENCY, policy.evaluate(sample(thermal = 4)))
        assertEquals(SafetyLevel.EMERGENCY, policy.evaluate(sample()))
        assertEquals(SafetyLevel.EMERGENCY, policy.evaluate(sample()))
        assertEquals(SafetyLevel.NORMAL, policy.evaluate(sample()))
    }

    @Test
    fun lowBatteryThrottlesAndCriticalStorageIsEmergency() {
        val policy = SafetyPolicy()
        assertEquals(SafetyLevel.THROTTLE_UPLOADS, policy.evaluate(sample(battery = 10, charging = false)))
        assertEquals(SafetyLevel.EMERGENCY, policy.evaluate(sample(free = 100L * 1024 * 1024)))
    }

    @Test
    fun missingStorageIsNotAnEmergencyAndReasonsAreSpecific() {
        // -1 free bytes means "storage unknown/missing": reported separately, never as a full or hot phone.
        assertEquals(SafetyLevel.NORMAL, SafetyPolicy().evaluate(sample(free = -1L)))
        assertEquals(listOf("the phone is too hot"), SafetyPolicy().emergencyReasons(sample(thermal = 4)))
        assertTrue(SafetyPolicy().emergencyReasons(sample(free = 100L * 1024 * 1024)).single().startsWith("free storage is below"))
        assertTrue(SafetyPolicy().emergencyReasons(sample()).isEmpty())
    }

    @Test
    fun engineDecisionPausesWhenNoEngineB() {
        assertEquals(EngineDecision.PAUSE_RECORDING, EnginePolicy.decide(SafetyLevel.EMERGENCY, false))
        assertEquals(EngineDecision.USE_ENGINE_B, EnginePolicy.decide(SafetyLevel.EMERGENCY, true))
        assertEquals(EngineDecision.RECORD_ENGINE_A, EnginePolicy.decide(SafetyLevel.THROTTLE_UPLOADS, false))
    }

    // ---- cleanup ----
    private fun file(id: String, start: Long, status: TransferStatus = TransferStatus.BACKUP_DONE, size: Long = 100) =
        RecordingFileEntity(
            fileId = id, cameraId = 1, cameraName = "c", sessionId = "s", startMillis = start, endMillis = start + 1,
            zoneId = "UTC", partIndex = 0, engine = RecordingEngine.ENGINE_A, status = status, tempPath = null,
            finalPath = "/x/$id.mp4", thumbnailPath = null, sizeBytes = size, sha256 = "aa", codec = "H264",
            width = 1, height = 1, durationMs = 1, clockJump = false, partialRecovered = false, pinned = false,
            localDeleted = false, primaryChatId = 1, primaryTopicId = 1, primaryMessageId = 1,
            primaryRemoteFileId = null, backupChatId = 2, backupTopicId = 2, backupMessageId = 2,
            backupRemoteFileId = null, createdAt = 0,
        )

    @Test
    fun cleanupNeverTouchesUnbackedOrPinnedOrLeasedFiles() {
        val files = listOf(
            file("old-done", 1),
            file("uploading", 2, TransferStatus.UPLOADING),
            file("pinned", 3).copy(pinned = true),
            file("leased", 4),
            file("no-backup-id", 5).copy(backupMessageId = null),
            file("newer-done", 6),
        )
        val chosen = CleanupPolicy.select(files, bytesToFree = 1_000, leasedFileIds = setOf("leased"))
        assertEquals(listOf("old-done", "newer-done"), chosen.map { it.fileId })
    }

    @Test
    fun cleanupStopsOnceEnoughIsFreed() {
        val files = listOf(file("a", 1, size = 500), file("b", 2, size = 500), file("c", 3, size = 500))
        assertEquals(listOf("a"), CleanupPolicy.select(files, 400, emptySet()).map { it.fileId })
    }

    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(15_000L, Backoff.delayMillis(0))
        assertEquals(30_000L, Backoff.delayMillis(1))
        assertEquals(15L * 60 * 1000, Backoff.delayMillis(20))
    }
}
