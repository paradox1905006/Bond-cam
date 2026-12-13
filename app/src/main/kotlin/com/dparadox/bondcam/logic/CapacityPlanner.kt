package com.dparadox.bondcam.logic

import kotlin.math.ceil

data class CapacityInput(
    val cameras: Int,
    val avgBitrateKbpsPerCamera: Int,
    val recordHoursPerDay: Double = 24.0,
    val uplinkMbps: Double,
    val localStorageGb: Double,
)

data class CapacityResult(
    val gbPerDay: Double,
    val uploadHoursPerDay: Double,
    val backlogGrowsDaily: Boolean,
    val backlogGbPerDay: Double,
    /** Days until local storage fills when nothing can be cleaned up. Null if the backlog does not grow. */
    val daysUntilLocalFull: Double?,
    val topicsNote: String,
)

/**
 * Estimates storage and upload needs (spec section 38). Numbers are estimates: real bitrate and
 * real upload speed vary, so the app should re-run this with measured values.
 */
object CapacityPlanner {
    fun plan(input: CapacityInput): CapacityResult {
        val bitsPerDay = input.cameras.toDouble() * input.avgBitrateKbpsPerCamera * 1000.0 * input.recordHoursPerDay * 3600.0
        val gbPerDay = bitsPerDay / 8.0 / 1_000_000_000.0
        val uploadBitsPerSecond = (input.uplinkMbps * 1_000_000.0).coerceAtLeast(1.0)
        val uploadHours = bitsPerDay / uploadBitsPerSecond / 3600.0
        // Telegram uploads rarely reach the line rate. Assume 70% efficiency.
        val effectiveUploadHours = uploadHours / 0.7
        val grows = effectiveUploadHours > 24.0
        val uploadedGbPerDay = (24.0 * 3600.0 * uploadBitsPerSecond * 0.7) / 8.0 / 1_000_000_000.0
        val backlog = (gbPerDay - uploadedGbPerDay).coerceAtLeast(0.0)
        val days = if (grows && backlog > 0.0) input.localStorageGb / backlog else null
        return CapacityResult(
            gbPerDay = gbPerDay,
            uploadHoursPerDay = effectiveUploadHours,
            backlogGrowsDaily = grows,
            backlogGbPerDay = backlog,
            daysUntilLocalFull = days?.let { ceil(it * 10) / 10 },
            topicsNote = "Topic count depends on the selected strategy.",
        )
    }
}
