package com.bili.tv.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.brotli.dec.BrotliInputStream
import org.json.JSONObject

internal data class LiveDanmakuConnection(val roomId: Long, val token: String, val hosts: List<String>,
    val uid: Long, val buvid: String, val cookie: String)

internal sealed interface LiveDanmakuEvent {
    data object Connected : LiveDanmakuEvent
    data class Message(val item: BiliApiClient.DanmakuItem) : LiveDanmakuEvent
    data class Reconnecting(val reason: String) : LiveDanmakuEvent
}

/** Decode nested compressed binary packets with limits on size and recursion. */
internal object LiveDanmakuProtocol {
    private const val MAX_BYTES = 4 * 1024 * 1024

    fun packet(operation: Int, body: ByteArray = byteArrayOf()): ByteArray =
        ByteBuffer.allocate(16 + body.size).order(ByteOrder.BIG_ENDIAN)
            .putInt(16 + body.size).putShort(16).putShort(1).putInt(operation).putInt(1).put(body).array()

    fun auth(connection: LiveDanmakuConnection): ByteArray = packet(7, JSONObject()
        .put("uid", connection.uid).put("roomid", connection.roomId).put("protover", 3)
        .put("platform", "web").put("type", 2).put("key", connection.token)
        .put("buvid", connection.buvid).toString().toByteArray(Charsets.UTF_8))

    fun decode(bytes: ByteArray, depth: Int = 0): List<Pair<Int, JSONObject?>> {
        require(bytes.size <= MAX_BYTES && depth <= 4) { "直播弹幕数据过大" }
        val result = mutableListOf<Pair<Int, JSONObject?>>()
        var offset = 0
        while (offset < bytes.size) {
            require(bytes.size - offset >= 16) { "直播弹幕包头不完整" }
            val header = ByteBuffer.wrap(bytes, offset, 16).order(ByteOrder.BIG_ENDIAN)
            val length = header.int
            val headerLength = header.short.toInt() and 0xffff
            val version = header.short.toInt() and 0xffff
            val operation = header.int
            require(headerLength >= 16 && length >= headerLength && length <= bytes.size - offset)
            val body = bytes.copyOfRange(offset + headerLength, offset + length)
            if (operation == 5 && version in 2..3) {
                val stream = if (version == 2) InflaterInputStream(ByteArrayInputStream(body))
                    else BrotliInputStream(ByteArrayInputStream(body))
                val expanded = stream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= MAX_BYTES) { "直播弹幕解压数据过大" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                result += decode(expanded, depth + 1)
            } else if (operation == 5 || operation == 8) {
                result += operation to JSONObject(body.toString(Charsets.UTF_8))
            } else {
                result += operation to null
            }
            offset += length
        }
        return result
    }

    fun message(json: JSONObject, id: Long, timeMs: Long): BiliApiClient.DanmakuItem? {
        if (json.optString("cmd").substringBefore(':') != "DANMU_MSG") return null
        val info = json.optJSONArray("info") ?: return null
        val metadata = info.optJSONArray(0) ?: return null
        val text = info.optString(1).trim().take(300)
        if (text.isEmpty()) return null
        return BiliApiClient.DanmakuItem(id, timeMs, metadata.optInt(1, 1),
            metadata.optInt(2, 25).coerceIn(12, 64), metadata.optLong(3, 0xFFFFFFL) and 0xFFFFFFL, text)
    }
}

internal object LiveDanmakuClient {
    private data class ReceivedPacket(val bytes: ByteArray, val receivedAtMs: Long)
    fun stream(roomId: Long, cookie: String,
        client: OkHttpClient = BiliHttpClient.client,
        connectionProvider: suspend () -> LiveDanmakuConnection = { BiliApiClient.liveDanmakuConnection(roomId, cookie) },
        nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
        retryDelayMs: Long = 1_000L,
    ): Flow<LiveDanmakuEvent> = channelFlow {
        var attempt = 0
        var sequence = 0L
        while (kotlin.coroutines.coroutineContext.isActive) {
            try {
                val connection = connectionProvider()
                val host = connection.hosts[attempt % connection.hosts.size]
                coroutineScope {
                    // Prefer current live messages under load; overflow must not reconnect
                    // an otherwise healthy socket and replay a delayed burst.
                    val incoming = Channel<ReceivedPacket>(128, BufferOverflow.DROP_OLDEST)
                    val authentication = Channel<ReceivedPacket>(1)
                    val listener = object : WebSocketListener() {
                        private fun closeIncoming(error: IOException) {
                            incoming.close(error)
                            authentication.close(error)
                        }
                        override fun onOpen(webSocket: WebSocket, response: Response) {
                            if (!webSocket.send(LiveDanmakuProtocol.auth(connection).toByteString()))
                                closeIncoming(IOException("直播弹幕认证发送失败"))
                        }
                        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                            val packet = ReceivedPacket(bytes.toByteArray(), nowMs())
                            if (packet.bytes.size >= 16 && ByteBuffer.wrap(packet.bytes).getInt(8) == 8)
                                authentication.trySend(packet)
                            else incoming.trySend(packet)
                        }
                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                            closeIncoming(IOException("直播弹幕连接已断开"))
                        }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                            webSocket.close(code, null)
                            closeIncoming(IOException("直播弹幕连接已断开"))
                        }
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                            closeIncoming(IOException("直播弹幕连接失败", t))
                        }
                    }
                    val socket = client.newWebSocket(Request.Builder().url(host)
                        .header("User-Agent", "Mozilla/5.0")
                        .header("Origin", "https://live.bilibili.com")
                        .header("Referer", "https://live.bilibili.com/${connection.roomId}")
                        .apply { if (connection.cookie.isNotBlank()) header("Cookie", connection.cookie) }.build(), listener)
                    var authenticated = false
                    val heartbeat = launch {
                        while (isActive) {
                            delay(25_000)
                            socket.send(LiveDanmakuProtocol.packet(2).toByteString())
                        }
                    }
                    try {
                        while (isActive) {
                            val received = withTimeout(if (authenticated) 65_000L else 12_000L) {
                                if (authenticated) incoming.receive() else authentication.receive()
                            }
                            val packets = withContext(Dispatchers.Default) { LiveDanmakuProtocol.decode(received.bytes) }
                            for ((operation, json) in packets) {
                                if (operation == 8) {
                                    if (json?.optInt("code", -1) != 0) throw IOException("直播弹幕认证失败")
                                    authenticated = true
                                    attempt = 0
                                    socket.send(LiveDanmakuProtocol.packet(2).toByteString())
                                    send(LiveDanmakuEvent.Connected)
                                } else if (operation == 5 && authenticated && json != null) {
                                    if (nowMs() - received.receivedAtMs > 1_200L) continue
                                    LiveDanmakuProtocol.message(json, ++sequence, received.receivedAtMs + 200L)?.let {
                                        send(LiveDanmakuEvent.Message(it))
                                    }
                                }
                            }
                        }
                    } finally {
                        heartbeat.cancel()
                        incoming.cancel()
                        authentication.cancel()
                        socket.close(1000, "Leaving room")
                        socket.cancel()
                    }
                }
            } catch (cancelled: CancellationException) {
                if (cancelled !is TimeoutCancellationException || !kotlin.coroutines.coroutineContext.isActive) throw cancelled
                send(LiveDanmakuEvent.Reconnecting("直播弹幕连接超时，正在重连"))
            } catch (error: Exception) {
                val reason = if (error is BiliApiException) error.message.orEmpty() else "直播弹幕暂时断开"
                send(LiveDanmakuEvent.Reconnecting("$reason，正在重连"))
            }
            attempt++
            delay((retryDelayMs * (1L shl attempt.coerceAtMost(5))).coerceAtMost(30_000L))
        }
    }.flowOn(Dispatchers.IO)
}
