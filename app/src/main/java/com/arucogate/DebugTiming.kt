package com.arucogate

import java.util.UUID

/** One still capture. Passed through the capture executor, detector, and ViewModel in sequence. */
internal class DebugCaptureTiming {
    val id: String = UUID.randomUUID().toString()
    val stages = DebugStageTimes()
    var shutterNs = 0L

    fun snapshot() = DebugTimingReport(id, stages.snapshot())
}

internal class DebugStageTimes {
    private val durations = linkedMapOf<String, Long>()

    fun record(stage: String, nanos: Long) {
        durations[stage] = nanos
    }

    fun snapshot(): Map<String, Long> = durations.toMap()
}

/** With no debug recorder, invoke the original operation without reading the clock. */
internal inline fun <T> DebugStageTimes?.measure(stage: String, block: () -> T): T {
    if (this == null) return block()
    val start = System.nanoTime()
    val result = block()
    record(stage, System.nanoTime() - start)
    return result
}

internal data class DebugTimingReport(
    val captureId: String,
    val captureStages: Map<String, Long>,
    val resultAttempt: Int? = null,
    val entityName: String? = null,
    val outcome: String? = null,
    val resultStages: Map<String, Long> = emptyMap()
) {
    fun text(): String = buildString {
        appendLine("== DEVICE TIMING (still capture; elapsed nanoseconds) ==")
        appendLine("timing_version=1")
        appendLine("capture_id=$captureId")
        resultAttempt?.let { appendLine("result_attempt=$it") }
        entityName?.let { appendLine("entity_name=$it") }
        outcome?.let { appendLine("result_outcome=$it") }
        for ((stage, elapsed) in captureStages + resultStages) {
            appendLine("timing_ns.$stage=$elapsed")
        }
    }
}
