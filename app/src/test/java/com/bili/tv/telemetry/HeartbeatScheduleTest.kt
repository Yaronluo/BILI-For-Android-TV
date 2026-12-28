package com.bili.tv.telemetry

import org.junit.Assert.*
import org.junit.Test

class HeartbeatScheduleTest {
    @Test fun immediateThenOncePerMinuteIncludingFailedAttempt() {
        val schedule = HeartbeatSchedule()
        assertTrue(schedule.claim(0))
        assertFalse(schedule.claim(59_999))
        assertTrue(schedule.claim(60_000))
        assertFalse(schedule.claim(60_001))
    }
    @Test fun rapidForegroundReentryCannotFloodAndLongAbsenceIsImmediate() {
        val schedule = HeartbeatSchedule()
        assertTrue(schedule.claim(5_000))
        repeat(20) { assertFalse(schedule.claim(5_100 + it.toLong())) }
        assertTrue(schedule.claim(200_000))
    }
    @Test fun monotonicClockResetDoesNotSuppressForever() {
        val schedule = HeartbeatSchedule()
        assertTrue(schedule.claim(100_000))
        assertTrue(schedule.claim(1))
        assertFalse(schedule.claim(2))
    }
}
