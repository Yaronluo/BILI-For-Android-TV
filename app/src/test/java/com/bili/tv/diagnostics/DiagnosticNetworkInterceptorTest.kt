package com.bili.tv.diagnostics

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticNetworkInterceptorTest {
    @Test
    fun `failed exchange keeps route headers and body but redacts credentials`() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(403)
                    .addHeader("Server", "MockWebServer")
                    .setBody("<html>Access denied by edge</html>"),
            )
            val events = mutableListOf<Pair<String, Map<String, Any?>>>()
            val warnings = mutableListOf<Pair<String, Map<String, Any?>>>()
            val evidence = mutableListOf<Pair<String, String>>()
            val client = OkHttpClient.Builder()
                .addInterceptor(DiagnosticNetworkInterceptor(
                    event = { name, fields -> events += name to fields },
                    warning = { name, fields -> warnings += name to fields },
                    evidence = { kind, text -> evidence += kind to text },
                ))
                .build()
            val request = Request.Builder()
                .url(server.url("/video/path?keyword=secret-search&page=2"))
                .header("Cookie", "SESSDATA=secret-cookie")
                .header("Authorization", "Bearer secret-token")
                .header("Referer", "https://www.bilibili.com/video/BV1fixture")
                .build()

            val response = client.newCall(request).execute()
            val (status, responseBody) = response.use { it.code to it.body!!.string() }

            assertEquals(403, status)
            assertEquals("<html>Access denied by edge</html>", responseBody)
            val headers = events.last { it.first == "response_headers_received" }.second
            assertEquals(request.url.host, headers["host"])
            assertEquals("/video/path", headers["path"])
            assertTrue(headers["paramNames"].toString().contains("keyword"))
            assertTrue(headers["paramNames"].toString().contains("page"))
            assertTrue(headers["requestHeaders"].toString().contains("Cookie=<redacted>"))
            assertTrue(headers["requestHeaders"].toString().contains("Authorization=<redacted>"))
            assertTrue(
                headers["responseHeaders"].toString(),
                headers["responseHeaders"].toString().contains("MockWebServer"),
            )

            val failure = warnings.last { it.first == "http_error" }.second
            assertEquals(403, failure["httpStatus"])
            assertTrue(failure["httpResponseBody"].toString().contains("Access denied by edge"))

            val captured = evidence.last { it.first == "http-error" }.second
            assertTrue(captured.contains("host=${request.url.host}"))
            assertTrue(captured.contains("path=/video/path"))
            assertTrue(captured.contains("paramNames=keyword"))
            assertTrue(captured.contains("page"))
            assertTrue(captured.contains("responseBody:"))
            assertTrue(captured.contains("Access denied by edge"))

            val allText = events.toString() + warnings.toString() + evidence.toString()
            assertFalse(allText.contains("secret-cookie"))
            assertFalse(allText.contains("secret-token"))
            assertFalse(allText.contains("secret-search"))
        }
    }
}
