package com.bili.tv.telemetry

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryEvidenceTest {
    @Test fun replacementEngineCanConfirmRecoveryWithoutASecondErrorEvent() {
        val evidence = PlaybackRecoveryEvidence()
        val outcomes = mutableListOf<String>()
        evidence.error(0) { outcomes.add(it) }
        evidence.error(10) { outcomes.add(it) }
        evidence.resumed(); evidence.finish()
        assertEquals(listOf("resumed", "resumed"), outcomes)
    }
    @Test fun expiryAndExitRemainUnconfirmedRatherThanCountingFinalFailures() {
        val evidence = PlaybackRecoveryEvidence()
        val outcomes = mutableListOf<String>()
        evidence.error(0) { outcomes.add(it) }
        evidence.expire(29_999); assertTrue(outcomes.isEmpty())
        evidence.expire(30_000); evidence.resumed()
        evidence.error(40_000) { outcomes.add(it) }; evidence.finish(); evidence.finish()
        assertEquals(listOf("unconfirmed", "unconfirmed"), outcomes)
    }
    @Test fun pendingErrorsAreBounded() {
        val evidence = PlaybackRecoveryEvidence()
        val outcomes = mutableListOf<String>()
        repeat(20) { evidence.error(it.toLong()) { outcomes.add(it) } }
        assertEquals(8, outcomes.size)
        evidence.finish(); assertEquals(20, outcomes.size)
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
