package com.bili.tv.diagnostics

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class DiagnosticNetworkListenerTest {
    @Test fun fullBodyTimingAndByteCountAreRecordedWithoutSecrets() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("hello").setBodyDelay(50, TimeUnit.MILLISECONDS))
            val events = mutableListOf<Pair<String, Map<String, Any?>>>()
            val client = OkHttpClient.Builder().eventListenerFactory { call ->
                DiagnosticNetworkListener(DiagnosticRequestContext.capture(call.request())) { name, fields -> events += name to fields }
            }.build()
            val request = Request.Builder().url(server.url("/private?keyword=secret-search"))
                .header("Cookie", "SESSDATA=secret-cookie").build()
            client.newCall(request).execute().use { assertEquals("hello", it.body!!.string()) }
            val end = events.last { it.first == "request_end" }.second
            assertEquals(5L, end["bytes"]); assertEquals("success", end["result"])
            assertTrue(end.containsKey("connectMs")); assertTrue(end.containsKey("bodyMs")); assertTrue(end.containsKey("waitHeadersMs"))
            assertEquals(events.first().second["requestId"], end["requestId"])
            assertFalse(events.toString().contains("secret-search")); assertFalse(events.toString().contains("secret-cookie"))
        }
    }
    @Test fun failureWhileReadingTheBodyIsNotReportedAsCompletedDownload() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(4096)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            val ends = mutableListOf<Map<String, Any?>>()
            val client = OkHttpClient.Builder().eventListenerFactory { call ->
                DiagnosticNetworkListener(DiagnosticRequestContext.capture(call.request())) { name, fields -> if (name == "request_end") ends += fields }
            }.build()
            val result = runCatching { client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { it.body!!.bytes() } }
            assertTrue(result.isFailure); assertEquals("failed", ends.last()["result"]); assertEquals("body", ends.last()["failurePhase"])
        }
    }
}
