package com.bili.tv.telemetry

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryEvidenceTest {
    @Test fun recoveredAndNormallyExitedAttemptsNeverEmitTelemetryErrors() {
        val evidence = PlaybackRecoveryEvidence()
        val committed = mutableListOf<String>()
        evidence.stage(0) { committed.add("first") }
        evidence.stage(5_000) { committed.add("second") }
        assertTrue(evidence.hasPendingCandidate(5_000))
        evidence.resumed()
        assertFalse(evidence.hasPendingCandidate(5_001))
        assertFalse(evidence.commitTerminalFailure(5_002))
        assertTrue(committed.isEmpty())

        evidence.stage(10_000) { committed.add("exit") }
        evidence.finish()
        assertFalse(evidence.commitTerminalFailure(10_001))
        assertTrue(committed.isEmpty())
    }

    @Test fun terminalFailureCommitsLatestStagedErrorAndExpiryDropsStaleCandidates() {
        val evidence = PlaybackRecoveryEvidence()
        val committed = mutableListOf<Pair<String, Long>>()
        evidence.stage(0) { at -> committed.add("first" to at) }
        evidence.stage(1_000) { at -> committed.add("second" to at) }
        assertTrue(evidence.commitTerminalFailure(2_000))
        assertFalse(evidence.commitTerminalFailure(2_001))
        assertEquals(listOf("second" to 2_000L), committed)

        evidence.stage(10_000) { at -> committed.add("expired" to at) }
        assertTrue(evidence.hasPendingCandidate(69_999))
        evidence.expire(70_000)
        assertFalse(evidence.hasPendingCandidate(70_000))
        assertFalse(evidence.commitTerminalFailure(70_001))
        assertEquals(1, committed.size)
    }

    @Test fun sharedErrorGateDeduplicatesAcrossReplacementEngines() {
        val evidence = PlaybackRecoveryEvidence()
        assertTrue(evidence.claimError(2004, "java.io.IOException", 1_000, 403))
        assertFalse(evidence.claimError(2004, "java.io.IOException", 30_000, 403))
        assertTrue(evidence.claimError(2004, "java.io.IOException", 30_001, 503))
        assertTrue(evidence.claimError(2004, "java.io.IOException", 61_000, 403))
    }

    @Test fun oldServerReceivesLegacyFieldsAndNewServerReceivesOnlyAllowlistedEvidence() {
        val extra = PlaybackTechnicalEvidence("a".repeat(40)+"-"+"b".repeat(16), 3, "audio", "hevc", "aac", 3, false).json()
        val batch = JSONObject().put("events", JSONArray().put(JSONObject().put("id", "same").put("evidence", extra)))
        assertFalse(telemetryWireBatch(batch, false).getJSONArray("events").getJSONObject(0).has("evidence"))
        assertEquals(extra.toString(), telemetryWireBatch(batch, true).getJSONArray("events").getJSONObject(0).getJSONObject("evidence").toString())
        assertTrue(batch.getJSONArray("events").getJSONObject(0).has("evidence"))
        assertEquals("unknown", PlaybackTechnicalEvidence.mime("https://private.example/token"))
    }
}
