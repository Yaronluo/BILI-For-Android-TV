package com.bili.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiNetworkGateTest {
    @Test
    fun `dns failure short circuits api requests for five seconds`() {
        var now = 1_000L
        val gate = ApiNetworkGate(nowMs = { now })

        assertFalse(gate.isBlocked())
        gate.recordDnsFailure()
        assertTrue(gate.isBlocked())

        now += 4_999
        assertTrue(gate.isBlocked())
        now += 1
        assertFalse(gate.isBlocked())
    }

    @Test
    fun `a successful request clears the gate`() {
        var now = 1_000L
        val gate = ApiNetworkGate(nowMs = { now })
        gate.recordDnsFailure()
        assertTrue(gate.isBlocked())
        gate.clear()
        assertFalse(gate.isBlocked())
    }
}
