package com.bili.tv.telemetry

import org.junit.Assert.*
import org.junit.Test

class TelemetryBackoffTest {
    @Test fun serverDelaySurvivesForegroundChecksAndSuccessResets() {
        val backoff = TelemetryBackoff()
        backoff.result(429, "600", 1000)
        assertFalse(backoff.ready(600999))
        assertTrue(backoff.ready(601000))
        backoff.result(200, null, 601000)
        assertTrue(backoff.ready(601001))
    }
    @Test fun failuresBackOffAndMalformedRetryCannotDisableSendingForever() {
        val backoff = TelemetryBackoff()
        backoff.result(503, "invalid", 0)
        assertFalse(backoff.ready(59999))
        backoff.result(0, null, 60000)
        assertFalse(backoff.ready(179999))
        assertTrue(backoff.ready(180000))
        backoff.result(507, "999999999", 180000)
        assertTrue(backoff.ready(180000 + 86400000))
    }
}
