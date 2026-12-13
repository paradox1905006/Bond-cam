package com.dparadox.bondcam.logic

enum class SafetyLevel { NORMAL, THROTTLE_UPLOADS, EMERGENCY }

enum class EngineDecision { RECORD_ENGINE_A, USE_ENGINE_B, PAUSE_RECORDING }

data class HealthSample(
    val batteryPercent: Int,
    val charging: Boolean,
    /** PowerManager thermal status, 0 none .. 6 shutdown. */
    val thermalStatus: Int,
    val freeBytes: Long,
    val totalBytes: Long,
)

data class SafetyThresholds(
    val minBatteryPercent: Int = 15,
    val emergencyBatteryPercent: Int = 5,
    val criticalFreeBytes: Long = 500L * 1024 * 1024,
)

/**
 * Turns health samples into a safety level with hysteresis: it escalates immediately and only
 * de-escalates after [recoverSamples] consecutive better samples, so it cannot flap
 * (spec section 8, Engine switching).
 */
class SafetyPolicy(private val recoverSamples: Int = 3) {
    var level: SafetyLevel = SafetyLevel.NORMAL
        private set
    private var betterStreak = 0

    fun raw(sample: HealthSample, t: SafetyThresholds): SafetyLevel = when {
        sample.thermalStatus >= 4 -> SafetyLevel.EMERGENCY
        !sample.charging && sample.batteryPercent <= t.emergencyBatteryPercent -> SafetyLevel.EMERGENCY
        sample.freeBytes in 0 until t.criticalFreeBytes -> SafetyLevel.EMERGENCY
        sample.thermalStatus == 3 -> SafetyLevel.THROTTLE_UPLOADS
        !sample.charging && sample.batteryPercent < t.minBatteryPercent -> SafetyLevel.THROTTLE_UPLOADS
        else -> SafetyLevel.NORMAL
    }

    /** Plain-language reasons behind an EMERGENCY, so the message never blames the wrong thing. */
    fun emergencyReasons(sample: HealthSample, t: SafetyThresholds = SafetyThresholds()): List<String> = buildList {
        if (sample.thermalStatus >= 4) add("the phone is too hot")
        if (!sample.charging && sample.batteryPercent <= t.emergencyBatteryPercent) add("the battery is almost empty (${sample.batteryPercent}%)")
        if (sample.freeBytes in 0 until t.criticalFreeBytes) add("free storage is below ${t.criticalFreeBytes / (1024 * 1024)} MB")
    }

    fun evaluate(sample: HealthSample, t: SafetyThresholds = SafetyThresholds()): SafetyLevel {
        val r = raw(sample, t)
        when {
            r.ordinal > level.ordinal -> { level = r; betterStreak = 0 }
            r.ordinal < level.ordinal -> {
                betterStreak++
                if (betterStreak >= recoverSamples) { level = r; betterStreak = 0 }
            }
            else -> betterStreak = 0
        }
        return level
    }
}

/**
 * Chooses which recording engine should run. Engine B (pulling from the camera's own storage)
 * only exists for cameras whose adapter supports it. Today no adapter does, so an emergency
 * means pausing recording to protect the device, and the UI says so.
 */
object EnginePolicy {
    fun decide(level: SafetyLevel, engineBAvailable: Boolean): EngineDecision = when (level) {
        SafetyLevel.EMERGENCY -> if (engineBAvailable) EngineDecision.USE_ENGINE_B else EngineDecision.PAUSE_RECORDING
        else -> EngineDecision.RECORD_ENGINE_A
    }
}
