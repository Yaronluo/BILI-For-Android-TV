package com.bili.tv.data

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveDanmakuClientTest {
    private val message = """{"cmd":"DANMU_MSG:4:0:2:2:2:0","info":[[0,1,25,16777215],"hello"]}"""
    private fun packet(json: String) = LiveDanmakuProtocol.packet(5, json.toByteArray())
    private fun compressed(bytes: ByteArray, version: Int) = LiveDanmakuProtocol.packet(5, bytes).also {
        ByteBuffer.wrap(it).putShort(6, version.toShort())
    }

    @Test fun coalescedMessagesIgnoreGiftsAndKeepStyleAndArrivalTime() {
        val decoded = LiveDanmakuProtocol.decode(packet(message) + packet("""{"cmd":"SEND_GIFT"}"""))
        val items = decoded.mapNotNull { LiveDanmakuProtocol.message(it.second!!, 7, 42_000) }
        assertEquals(1, items.size)
        assertEquals("hello", items.single().text)
        assertEquals(42_000L, items.single().timeMs)
        assertEquals(0xFFFFFFL, items.single().color)
        assertEquals(1, items.single().mode)
    }

    @Test fun zlibDecodesNestedPackets() {
        val buffer = ByteArrayOutputStream()
        DeflaterOutputStream(buffer).use { it.write(packet(message) + packet(message)) }
        assertEquals(2, LiveDanmakuProtocol.decode(compressed(buffer.toByteArray(), 2)).size)
    }

    @Test fun brotliDecodesRealBinaryFixture() {
        val bytes = Base64.getDecoder().decode("G04A+I3THTHLPEyNcHE/mMcWQpdPzPtUdy9PbnMCk/2RmnQkUnWxyYI1giKH4RqhwzYCP2/81AOJNuhFwZIcyUskJyuKwnNSRaL/Pv9zI0D1")
        val decoded = LiveDanmakuProtocol.decode(compressed(bytes, 3))
        assertEquals("brotli message", LiveDanmakuProtocol.message(decoded.single().second!!, 1, 0)!!.text)
    }

    @Test fun malformedAndOversizedFramesAreRejected() {
        val bytes = packet(message)
        for (bad in listOf(bytes.copyOf(10), bytes.also { ByteBuffer.wrap(it).putInt(Int.MAX_VALUE) }, ByteArray(4 * 1024 * 1024 + 1))) {
            assertTrue(runCatching { LiveDanmakuProtocol.decode(bad) }.isFailure)
        }
    }

    @Test fun authenticationUsesCanonicalRoomAndCurrentSession() {
        val connection = LiveDanmakuConnection(123, "test-token", listOf("ws://localhost"), 456, "test-buvid", "")
        val bytes = LiveDanmakuProtocol.auth(connection)
        assertEquals(7, ByteBuffer.wrap(bytes).getInt(8))
        val json = JSONObject(bytes.copyOfRange(16, bytes.size).toString(Charsets.UTF_8))
        assertEquals(123L, json.getLong("roomid"))
        assertEquals(456L, json.getLong("uid"))
        assertEquals("test-buvid", json.getString("buvid"))
        assertEquals(3, json.getInt("protover"))
    }

    @Test fun reconnectRefreshesTokenAndCancellationStopsFurtherConnections() = runBlocking {
        val server = MockWebServer()
        val client = OkHttpClient()
        val configs = AtomicInteger()
        repeat(2) { index ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    if (ByteBuffer.wrap(bytes.toByteArray()).getInt(8) != 7) return
                    webSocket.send(LiveDanmakuProtocol.packet(8, """{"code":0}""".toByteArray()).toByteString())
                    if (index == 0) webSocket.close(1000, "reconnect test")
                    else webSocket.send(packet(message).toByteString())
                }
            }))
        }
        try {
            val events = withTimeout(8000) {
                LiveDanmakuClient.stream(1, "", client, connectionProvider = {
                    LiveDanmakuConnection(1, "token-${configs.incrementAndGet()}", listOf(server.url("/sub").toString()), 0, "", "")
                }, nowMs = { 1000 }, retryDelayMs = 10).take(4).toList()
            }
            assertEquals(2, configs.get())
            assertEquals(2, events.count { it is LiveDanmakuEvent.Connected })
            assertEquals(1200L, (events.last() as LiveDanmakuEvent.Message).item.timeMs)
            assertEquals(2, server.requestCount)
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
            server.shutdown()
        }
    }
    @Test fun burstWithSlowConsumerKeepsSocketAndDeliversNewestMessage() = runBlocking {
        val server = MockWebServer()
        val client = OkHttpClient()
        val configs = AtomicInteger()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (ByteBuffer.wrap(bytes.toByteArray()).getInt(8) != 7) return
                webSocket.send(LiveDanmakuProtocol.packet(8, """{"code":0}""".toByteArray()).toByteString())
                repeat(2000) { index ->
                    webSocket.send(packet("""{"cmd":"DANMU_MSG","info":[[0,1,25,16777215],"burst-$index"]}""").toByteString())
                }
            }
        }))
        try {
            val last = withTimeout(8000) {
                LiveDanmakuClient.stream(1, "", client, connectionProvider = {
                    configs.incrementAndGet()
                    LiveDanmakuConnection(1, "fixture", listOf(server.url("/sub").toString()), 0, "", "")
                }, nowMs = { 1000 }, retryDelayMs = 10).onEach {
                    assertFalse("Buffer overflow must not disconnect", it is LiveDanmakuEvent.Reconnecting)
                    if (it is LiveDanmakuEvent.Message) delay(2)
                }.first { it is LiveDanmakuEvent.Message && it.item.text == "burst-1999" }
            }
            assertTrue(last is LiveDanmakuEvent.Message)
            assertEquals(1, configs.get())
            assertEquals(1, server.requestCount)
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
            server.shutdown()
        }
    }

}
