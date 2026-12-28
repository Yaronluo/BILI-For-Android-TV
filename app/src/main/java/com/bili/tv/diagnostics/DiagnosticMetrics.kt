package com.bili.tv.diagnostics

/** Fixed storage, no allocation on the draw path. Percentiles are histogram upper bounds. */
internal class DiagnosticMetricWindow {
    private val bounds = doubleArrayOf(.25, .5, 1.0, 2.0, 4.0, 8.0, 12.0, 16.0, 20.0, 25.0, 33.4, 50.0, 100.0, 250.0, 500.0, 1000.0)
    private val buckets = LongArray(bounds.size + 1)
    var count = 0L; private set
    private var sum = 0.0
    private var maximum = 0.0
    val maxValue: Double get() = maximum
    fun add(value: Double) {
        if (!value.isFinite() || value < 0) return
        count++; sum += value; maximum = maxOf(maximum, value)
        var index = 0
        while (index < bounds.size && value > bounds[index]) index++
        buckets[index]++
    }
    fun fields(prefix: String): Map<String, Any?> {
        val target = kotlin.math.ceil(count * .95).toLong()
        var seen = 0L
        var p95 = 0.0
        if (count > 0) for (i in buckets.indices) {
            seen += buckets[i]
            if (seen >= target) { p95 = if (i < bounds.size) bounds[i] else maximum; break }
        }
        return mapOf("${prefix}Samples" to count, "${prefix}Avg" to if (count == 0L) 0.0 else sum / count,
            "${prefix}P95Upper" to p95, "${prefix}Max" to maximum)
    }
    fun reset() { count = 0; sum = 0.0; maximum = 0.0; buckets.fill(0) }
}

/** Pause, seek, detach and settings changes begin a new timing epoch. */
internal class DiagnosticFrameWindow {
    val interval = DiagnosticMetricWindow()
    val draw = DiagnosticMetricWindow()
    val visible = DiagnosticMetricWindow()
    var longIntervals = 0L; private set
    private var previousNs = 0L
    fun frame(nowNs: Long, continuous: Boolean, refreshHz: Double) {
        if (continuous && previousNs > 0 && nowNs > previousNs) {
            val elapsed = (nowNs - previousNs) / 1_000_000.0
            interval.add(elapsed)
            if (elapsed > 1.5 * 1000.0 / refreshHz.coerceAtLeast(1.0)) longIntervals++
        }
        previousNs = if (continuous) nowNs else 0
    }
    fun reset() { previousNs = 0; interval.reset(); draw.reset(); visible.reset(); longIntervals = 0 }
}
