package com.bili.tv.data

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BiliHttpClientTest {
    @Test
    fun cancelledRequestFinishesPromptlyAndFollowingRetrySucceeds() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("slow").setBodyDelay(3, java.util.concurrent.TimeUnit.SECONDS))
            server.enqueue(MockResponse().setBody("retry"))
            server.start()
            val request = async(kotlinx.coroutines.Dispatchers.Default) {
                BiliHttpClient.getCancellable(server.url("/slow").toString(), emptyMap())
            }
            org.junit.Assert.assertNotNull(server.takeRequest(2, java.util.concurrent.TimeUnit.SECONDS))
            kotlinx.coroutines.withTimeout(1_000) { request.cancel(); request.join() }
            org.junit.Assert.assertTrue(request.isCancelled)
            assertEquals("retry", BiliHttpClient.getCancellable(server.url("/retry").toString(), emptyMap()).body)
        }
    }

    @Test
    fun cancellableTransportEnforcesWholeCallTimeout() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("slow").setBodyDelay(2, java.util.concurrent.TimeUnit.SECONDS))
            server.start()
            val result = runCatching {
                BiliHttpClient.getCancellable(server.url("/timeout").toString(), emptyMap(), 150)
            }
            org.junit.Assert.assertTrue(result.exceptionOrNull() is java.io.IOException)
        }
    }

    @Test
    fun connectionEvictionRunsOffTheCallerThread() = runBlocking {
        val callerThread = Thread.currentThread()
        var evictionThread: Thread? = null

        BiliHttpClient.evictAllConnections {
            evictionThread = Thread.currentThread()
        }

        assertNotEquals(callerThread, evictionThread)
    }

    @Test
    fun getReturnsBodyStatusAndMergedCookies() {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("{\"code\":0}")
                    .addHeader("Set-Cookie", "SESSDATA=session-token; Path=/; HttpOnly")
                    .addHeader("Set-Cookie", "bili_jct=csrf-token; Path=/"),
            )
            server.start()

            val response = BiliHttpClient.get(
                url = server.url("/x/web-interface/nav").toString(),
                headers = mapOf("User-Agent" to "BILI-Test"),
            )

            assertEquals(200, response.status)
            assertEquals("{\"code\":0}", response.body)
            assertEquals("SESSDATA=session-token; bili_jct=csrf-token", response.cookies)
            assertEquals("BILI-Test", server.takeRequest().getHeader("User-Agent"))
        }
    }

    @Test
    fun getDoesNotLeakCookiesBetweenCalls() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            server.enqueue(MockResponse().setBody("{}"))
            server.start()

            BiliHttpClient.get(
                url = server.url("/authenticated").toString(),
                headers = mapOf("Cookie" to "SESSDATA=private"),
            )
            BiliHttpClient.get(
                url = server.url("/public").toString(),
                headers = emptyMap(),
            )

            assertEquals("SESSDATA=private", server.takeRequest().getHeader("Cookie"))
            assertEquals(null, server.takeRequest().getHeader("Cookie"))
        }
    }

    @Test
    fun getDecodesRawDeflateBodies() {
        assertDeflateBodyDecoded(nowrap = true)
    }

    @Test
    fun getDecodesZlibWrappedDeflateBodies() {
        assertDeflateBodyDecoded(nowrap = false)
    }

    private fun assertDeflateBodyDecoded(nowrap: Boolean) {
        val xml = """<?xml version="1.0"?><i><d p="2.1,1,25,16777215">弹幕恢复</d></i>"""
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/xml; charset=utf-8")
                    .setHeader("Content-Encoding", "deflate")
                    .setBody(deflate(xml, nowrap)),
            )
            server.start()

            val response = BiliHttpClient.get(
                url = server.url("/x/v1/dm/list.so").toString(),
                headers = mapOf("Accept" to "text/xml"),
            )

            assertEquals(xml, response.body)
        }
    }

    private fun deflate(text: String, nowrap: Boolean): Buffer {
        val output = ByteArrayOutputStream()
        DeflaterOutputStream(output, Deflater(Deflater.DEFAULT_COMPRESSION, nowrap)).use { stream ->
            stream.write(text.toByteArray(StandardCharsets.UTF_8))
        }
        return Buffer().write(output.toByteArray())
    }
}
