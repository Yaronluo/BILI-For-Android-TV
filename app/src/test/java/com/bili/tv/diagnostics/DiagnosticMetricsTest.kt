package com.bili.tv.diagnostics

import org.junit.Assert.*
import org.junit.Test

class DiagnosticMetricsTest {
    @Test fun percentileUsesAllSamplesAndResetDoesNotRetainAnOutlier() {
        val metric = DiagnosticMetricWindow()
        repeat(95) { metric.add(10.0) }; repeat(5) { metric.add(200.0) }
        val fields = metric.fields("ms")
        assertEquals(19.5, fields["msAvg"] as Double, .0001)
        assertEquals(12.0, fields["msP95Upper"] as Double, .0001)
        assertEquals(200.0, fields["msMax"] as Double, .0001)
        metric.reset(); metric.add(1.0)
        assertEquals(1L, metric.count); assertEquals(1.0, metric.maxValue, 0.0)
    }
    @Test fun pauseAndSeekDoNotTurnTheirGapsIntoLongFrameIntervals() {
        val frame = DiagnosticFrameWindow()
        frame.frame(1_000_000_000, true, 60.0)
        frame.frame(1_016_000_000, true, 60.0)
        frame.frame(1_020_000_000, false, 60.0)
        frame.frame(9_000_000_000, true, 60.0)
        assertEquals(1L, frame.interval.count); assertEquals(0L, frame.longIntervals)
        frame.reset(); frame.frame(20_000_000_000, true, 60.0)
        assertEquals(0L, frame.interval.count)
    }
    @Test fun longIntervalsUseTheActualRefreshRate() {
        val frame = DiagnosticFrameWindow()
        frame.frame(1_000_000_000, true, 120.0); frame.frame(1_016_000_000, true, 120.0)
        assertEquals(1L, frame.longIntervals)
    }
    @Test fun invalidValuesDoNotContaminateTheReport() {
        val metric = DiagnosticMetricWindow()
        listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0).forEach(metric::add)
        assertEquals(0L, metric.count); assertEquals(0.0, metric.fields("ms")["msAvg"] as Double, 0.0)
    }
}
