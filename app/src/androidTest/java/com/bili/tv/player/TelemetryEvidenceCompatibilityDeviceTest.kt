package com.bili.tv.player

import com.bili.tv.telemetry.Telemetry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TelemetryEvidenceCompatibilityDeviceTest {
    @Test fun capabilityNegotiationAndServerRollbackKeepTheSameEventIds() {
        val type = Telemetry.javaClass
        val client = type.getDeclaredField("client\$delegate").apply { isAccessible = true }
        val capability = type.getDeclaredField("evidenceSupported").apply { isAccessible = true }
        val original = client.get(Telemetry)
        val originalCapability = capability.getBoolean(Telemetry)
        val sent = mutableListOf<JSONObject>()
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            sent.add(JSONObject(buffer.readUtf8()))
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (sent.size == 2) 400 else 200).message("fixture")
                .body((if (sent.size == 1) """{"accepted":true,"playbackEvidence":2}""" else """{"accepted":true}""").toResponseBody()).build()
        }.build()
        val send = type.getDeclaredMethod("sendEvents", JSONObject::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
        fun batch(id: String) = JSONObject().put("events", JSONArray().put(JSONObject().put("id", id).put("evidence", JSONObject().put("build", "fixture"))))
        try {
            client.set(Telemetry, lazyOf(fake)); capability.setBoolean(Telemetry, false)
            assertTrue(send.invoke(Telemetry, batch("probe"), true) as Boolean)
            assertTrue(capability.getBoolean(Telemetry))
            val error = batch("unchanged-id")
            assertTrue(send.invoke(Telemetry, error, true) as Boolean)
            assertEquals(3, sent.size)
            assertFalse(sent[0].getJSONArray("events").getJSONObject(0).has("evidence"))
            assertTrue(sent[1].getJSONArray("events").getJSONObject(0).has("evidence"))
            assertFalse(sent[2].getJSONArray("events").getJSONObject(0).has("evidence"))
            assertEquals("unchanged-id", sent[2].getJSONArray("events").getJSONObject(0).getString("id"))
            assertTrue(error.getJSONArray("events").getJSONObject(0).has("evidence"))
            assertFalse(capability.getBoolean(Telemetry))
        } finally {
            client.set(Telemetry, original); capability.setBoolean(Telemetry, originalCapability)
        }
    }
}
