package com.bili.tv.player

import androidx.media3.common.C
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.VideoCodec
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ResilientBiliMediaDataSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var scope: CoroutineScope

    private class TestHttpStatusException(
        val statusCode: Int,
        val requestUrl: String,
    ) : IOException("HTTP $statusCode for $requestUrl")

    private fun okHttpOpener(): ChunkHttpOpener = ChunkHttpOpener { url, position, length ->
        val rangeHeader = if (length == C.LENGTH_UNSET.toLong()) {
            "bytes=$position-"
        } else {
            "bytes=$position-${position + length - 1}"
        }
        val request = Request.Builder()
            .url(url)
            .header("Range", rangeHeader)
            .get()
            .build()
        val response: Response = client.newCall(request).execute()
        if (response.code !in 200..299) {
            val code = response.code
            response.close()
            throw TestHttpStatusException(code, url)
        }
        val body = response.body ?: run {
            response.close()
            throw IOException("Empty response body")
        }
        val stream = body.byteStream()
        val contentLength = body.contentLength().let { if (it >= 0L) it else C.LENGTH_UNSET.toLong() }
        val headers = response.headers.toMultimap()
        OpenedChunk(
            handle = object : ChunkHttpHandle {
                override val uriString: String = url
                override val responseHeaders: Map<String, List<String>> = headers
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = stream.read(buffer, offset, length)
                    return if (count == -1) C.RESULT_END_OF_INPUT else count
                }
                override fun close() {
                    response.close()
                }
            },
            contentLength = contentLength,
        )
    }

    private fun testStatusExtractor(error: Throwable): Int? =
        generateSequence(error) { it.cause }
            .take(8)
            .filterIsInstance<TestHttpStatusException>()
            .firstOrNull()
            ?.statusCode

    private fun rangeResponse(payload: ByteArray, rangeHeader: String?): MockResponse {
        val match = rangeHeader?.let { Regex("bytes=(\\d+)-(\\d*)").matchEntire(it.trim()) }
            ?: return MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        val start = match.groupValues[1].toInt()
        val requestedEnd = match.groupValues[2].toIntOrNull() ?: (payload.size - 1)
        if (start >= payload.size) {
            return MockResponse().setResponseCode(416)
        }
        val end = minOf(requestedEnd, payload.size - 1)
        val slice = payload.copyOfRange(start, end + 1)
        return MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $start-$end/${payload.size}")
            .setBody(Buffer().write(slice))
    }

    private fun readAll(
        reader: ResilientChunkedTrackReader,
        track: PlaybackTrackKind = PlaybackTrackKind.VIDEO,
        position: Long = 0L,
        length: Long = C.LENGTH_UNSET.toLong(),
    ): Pair<Long, ByteArray> {
        val openedLength = reader.open(track, position, length)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (true) {
            val n = reader.read(buf, 0, buf.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buf, 0, n)
        }
        reader.close()
        return openedLength to out.toByteArray()
    }

    private fun samplePayload(size: Int): ByteArray = ByteArray(size) { index ->
        ((index * 31 + 7) and 0xFF).toByte()
    }

    private fun playbackSource(
        videoUrl: String,
        videoBackups: List<String> = emptyList(),
        audioUrl: String? = null,
        audioBackups: List<String> = emptyList(),
        qualityId: Int = 120,
        codec: VideoCodec = VideoCodec.AVC,
        videoSignature: String? = "dash:120:avc1.640033",
        audioSignature: String? = "dash:30280:mp4a.40.2",
    ) = BiliApiClient.PlaybackSource(
        url = videoUrl,
        audioUrl = audioUrl,
        videoBackupUrls = videoBackups,
        audioBackupUrls = audioBackups,
        videoCodec = codec,
        quality = BiliApiClient.PlaybackQuality(qualityId, "4K"),
        availableQualities = emptyList(),
        videoTrackSignature = videoSignature,
        audioTrackSignature = audioSignature,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun `reads full media and mid-file seeks across bounded range chunks`() {
        val payload = samplePayload(10_000)
        val rangeHeaders = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                request.getHeader("Range")?.let(rangeHeaders::add)
                return rangeResponse(payload, request.getHeader("Range"))
            }
        }
        val url = server.url("/video.m4s?deadline=2000000000").toString()
        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(url),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = { error("Should not refresh") },
            refreshScope = scope,
            videoChunkBytes = 4_096L,
            nowEpochMs = { 1_800_000_000_000L },
            nowElapsedMs = { 1_000L },
            onDiagnosticEvent = { _, _ -> },
        )
        val reader = ResilientChunkedTrackReader(session, okHttpOpener(), ::testStatusExtractor)

        val (openedLength, fullBytes) = readAll(reader)
        assertEquals(payload.size.toLong(), openedLength)
        assertArrayEquals(payload, fullBytes)
        assertEquals(listOf("bytes=0-4095", "bytes=4096-8191", "bytes=8192-9999"), rangeHeaders)

        rangeHeaders.clear()
        val (seekLength, tailBytes) = readAll(reader, position = 5_000L)
        assertEquals(5_000L, seekLength)
        assertArrayEquals(payload.copyOfRange(5_000, payload.size), tailBytes)
        assertEquals(listOf("bytes=5000-9095", "bytes=9096-9999"), rangeHeaders)
    }

    @Test
    fun `mid-chunk disconnect transparently switches only the failed track to backup without error`() {
        val payload = samplePayload(10_000)
        val events = CopyOnWriteArrayList<Pair<String, Map<String, Any?>>>()
        val backupRequests = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val range = request.getHeader("Range")
                if (path.startsWith("/primary") && range == "bytes=4096-8191") {
                    // Send only 1000 bytes of the second chunk and abruptly sever the socket.
                    val partial = payload.copyOfRange(4_096, 5_096)
                    return MockResponse()
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes 4096-8191/${payload.size}")
                        .setHeader("Content-Length", "4096")
                        .setBody(Buffer().write(partial))
                        .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                }
                if (path.startsWith("/backup")) {
                    backupRequests.add(range.orEmpty())
                }
                return rangeResponse(payload, range)
            }
        }
        val primaryUrl = server.url("/primary.m4s?token=secret1&deadline=2000000000").toString()
        val backupUrl = server.url("/backup.m4s?token=secret2&deadline=2000000000").toString()
        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(videoUrl = primaryUrl, videoBackups = listOf(backupUrl)),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = { error("Should not refresh while backup succeeds") },
            refreshScope = scope,
            videoChunkBytes = 4_096L,
            nowEpochMs = { 1_800_000_000_000L },
            nowElapsedMs = { 1_000L },
            onDiagnosticEvent = { name, fields -> events.add(name to fields) },
        )
        val reader = ResilientChunkedTrackReader(session, okHttpOpener(), ::testStatusExtractor)

        val (_, bytes) = readAll(reader)
        assertArrayEquals(payload, bytes)
        // MockWebServer DISCONNECT_DURING_RESPONSE_BODY cuts halfway through the 1000-byte body
        // (4096 + 500 = 4596); reader resumes seamlessly from that exact byte on backup!
        assertEquals(listOf("bytes=4596-8691", "bytes=8692-9999"), backupRequests)
        assertTrue(events.any { it.first == "track_transparent_failover" })
        // Privacy check: diagnostic events must never leak raw URLs, paths, or query tokens.
        events.forEach { (_, fields) ->
            val serialized = fields.values.joinToString(" ")
            assertFalse(serialized.contains("secret1"))
            assertFalse(serialized.contains("secret2"))
            assertFalse(serialized.contains("primary.m4s"))
            assertFalse(serialized.contains("http://"))
        }
    }

    @Test
    fun `proactive refresh seamlessly rotates expiring signed url between chunks`() {
        val payload = samplePayload(10_000)
        val clockEpochSec = AtomicLong(1_800_000_000L)
        val elapsedMs = AtomicLong(1_000L)
        val refreshCalls = AtomicInteger(0)
        val requestedPaths = CopyOnWriteArrayList<String>()

        val oldDeadline = clockEpochSec.get() + 7_200L
        val newDeadline = oldDeadline + 7_200L
        val oldUrl = server.url("/v-old.m4s?deadline=$oldDeadline").toString()
        val freshUrl = server.url("/v-fresh.m4s?deadline=$newDeadline").toString()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requestedPaths.add(path.substringBefore('?'))
                // Advance clock near deadline right after the first chunk is served.
                if (path.startsWith("/v-old.m4s")) {
                    clockEpochSec.set(oldDeadline - 120L)
                    elapsedMs.addAndGet(60_000L)
                }
                return rangeResponse(payload, request.getHeader("Range"))
            }
        }

        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(oldUrl),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = {
                refreshCalls.incrementAndGet()
                playbackSource(freshUrl)
            },
            refreshScope = scope,
            videoChunkBytes = 4_096L,
            nowEpochMs = { clockEpochSec.get() * 1_000L },
            nowElapsedMs = { elapsedMs.get() },
            onDiagnosticEvent = { _, _ -> },
        )
        val reader = ResilientChunkedTrackReader(session, okHttpOpener(), ::testStatusExtractor)

        val (_, bytes) = readAll(reader)
        assertArrayEquals(payload, bytes)
        assertEquals(1, refreshCalls.get())
        assertEquals(listOf("/v-old.m4s", "/v-fresh.m4s", "/v-fresh.m4s"), requestedPaths)
        assertEquals(oldUrl, session.primaryTrackUrlFor(freshUrl))
    }

    @Test
    fun `expired 403 refreshes transparently without wasting retries on expired backups`() {
        val payload = samplePayload(8_192)
        val nowSec = 1_800_010_000L
        val expiredDeadline = nowSec - 5L
        val freshDeadline = nowSec + 7_200L
        val oldPrimary = server.url("/old-1.m4s?deadline=$expiredDeadline").toString()
        val oldBackup = server.url("/old-2.m4s?deadline=$expiredDeadline").toString()
        val freshUrl = server.url("/fresh.m4s?deadline=$freshDeadline").toString()
        val pathsHit = CopyOnWriteArrayList<String>()
        val refreshCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                pathsHit.add(path)
                if (path.startsWith("/old-")) {
                    return MockResponse().setResponseCode(403).setBody("403 Forbidden")
                }
                return rangeResponse(payload, request.getHeader("Range"))
            }
        }

        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(oldPrimary, videoBackups = listOf(oldBackup)),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = {
                refreshCalls.incrementAndGet()
                playbackSource(freshUrl)
            },
            refreshScope = scope,
            videoChunkBytes = 4_096L,
            proactiveRefreshLeadSeconds = -1L, // Force hitting actual 403 path
            nowEpochMs = { nowSec * 1_000L },
            nowElapsedMs = { 100_000L },
            onDiagnosticEvent = { _, _ -> },
        )
        val reader = ResilientChunkedTrackReader(session, okHttpOpener(), ::testStatusExtractor)

        val (_, bytes) = readAll(reader)
        assertArrayEquals(payload, bytes)
        assertEquals(1, refreshCalls.get())
        assertFalse(pathsHit.contains("/old-2.m4s"))
        assertEquals(listOf("/old-1.m4s", "/fresh.m4s", "/fresh.m4s"), pathsHit)
    }

    @Test
    fun `concurrent video and audio refresh triggers only one playurl fetch`() {
        val nowSec = 1_800_000_000L
        val oldDeadline = nowSec + 60L
        val freshDeadline = nowSec + 7_200L
        val refreshCalls = AtomicInteger(0)
        val started = CountDownLatch(2)

        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(
                videoUrl = "https://upos-1.bilivideo.com/v.m4s?deadline=$oldDeadline",
                audioUrl = "https://upos-1.bilivideo.com/a.m4s?deadline=$oldDeadline",
            ),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = {
                refreshCalls.incrementAndGet()
                kotlinx.coroutines.delay(100L)
                playbackSource(
                    videoUrl = "https://upos-2.bilivideo.com/v2.m4s?deadline=$freshDeadline",
                    audioUrl = "https://upos-2.bilivideo.com/a2.m4s?deadline=$freshDeadline",
                )
            },
            refreshScope = scope,
            nowEpochMs = { nowSec * 1_000L },
            nowElapsedMs = { 60_000L },
            onDiagnosticEvent = { _, _ -> },
        )

        val results = CopyOnWriteArrayList<Boolean>()
        val t1 = Thread {
            started.countDown()
            started.await(2, TimeUnit.SECONDS)
            results.add(session.tryRefreshBlocking(0, forceOnExpired = false, reason = "video"))
        }
        val t2 = Thread {
            started.countDown()
            started.await(2, TimeUnit.SECONDS)
            results.add(session.tryRefreshBlocking(0, forceOnExpired = false, reason = "audio"))
        }
        t1.start()
        t2.start()
        t1.join(3_000L)
        t2.join(3_000L)

        assertEquals(listOf(true, true), results)
        assertEquals(1, refreshCalls.get())
        assertEquals(
            "https://upos-2.bilivideo.com/v2.m4s?deadline=$freshDeadline",
            session.currentRoute(PlaybackTrackKind.VIDEO).url,
        )
        assertEquals(
            "https://upos-2.bilivideo.com/a2.m4s?deadline=$freshDeadline",
            session.currentRoute(PlaybackTrackKind.AUDIO).url,
        )
    }

    @Test
    fun `incompatible refreshed quality or size refuses silent splice`() {
        val nowSec = 1_800_000_000L
        val oldPayload = samplePayload(8_192)
        val wrongSizePayload = samplePayload(9_000)

        // 1. Quality / codec mismatch refused at session level
        val mismatchSession = ResilientMediaTrackSession(
            initialSource = playbackSource(
                videoUrl = "https://upos-1.bilivideo.com/v.m4s?deadline=${nowSec + 30}",
                qualityId = 120,
                codec = VideoCodec.AVC,
                videoSignature = "dash:120:avc1.640033",
            ),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = {
                playbackSource(
                    videoUrl = "https://upos-2.bilivideo.com/v1080.m4s?deadline=${nowSec + 7200}",
                    qualityId = 80,
                    codec = VideoCodec.AVC,
                    videoSignature = "dash:80:avc1.640028",
                )
            },
            refreshScope = scope,
            nowEpochMs = { nowSec * 1_000L },
            nowElapsedMs = { 60_000L },
            onDiagnosticEvent = { _, _ -> },
        )
        assertFalse(mismatchSession.tryRefreshBlocking(0, forceOnExpired = true, reason = "test"))

        // 2. Same signature but different file size on CDN rejected before splicing bytes
        val clockSec = AtomicLong(nowSec)
        val oldUrl = server.url("/old.m4s?deadline=${nowSec + 7200}").toString()
        val mismatchedSizeUrl = server.url("/new-size.m4s?deadline=${nowSec + 14400}").toString()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return if (path.startsWith("/old.m4s")) {
                    clockSec.set(nowSec + 7_100L)
                    rangeResponse(oldPayload, request.getHeader("Range"))
                } else {
                    rangeResponse(wrongSizePayload, request.getHeader("Range"))
                }
            }
        }
        val sizeSession = ResilientMediaTrackSession(
            initialSource = playbackSource(oldUrl),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = { playbackSource(mismatchedSizeUrl) },
            refreshScope = scope,
            videoChunkBytes = 4_096L,
            nowEpochMs = { clockSec.get() * 1_000L },
            nowElapsedMs = { 100_000L },
            onDiagnosticEvent = { _, _ -> },
        )
        val reader = ResilientChunkedTrackReader(sizeSession, okHttpOpener(), ::testStatusExtractor)
        try {
            readAll(reader)
            fail("Expected NonRetryableStreamMismatchException when total file size changes")
        } catch (_: NonRetryableStreamMismatchException) {
            // Expected: refuses to splice mismatched file bytes.
        } finally {
            reader.close()
        }
    }

    @Test
    fun `falls back cleanly when server returns 200 OK without Content-Range`() {
        val payload = samplePayload(6_000)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(200).setBody(Buffer().write(payload))
        }
        val url = server.url("/progressive.mp4").toString()
        val session = ResilientMediaTrackSession(
            initialSource = playbackSource(url),
            initialResolvedAtElapsedMs = 0L,
            refreshSource = { error("Should not refresh") },
            refreshScope = scope,
            videoChunkBytes = 2_048L,
            nowEpochMs = { 1_800_000_000_000L },
            nowElapsedMs = { 1_000L },
            onDiagnosticEvent = { _, _ -> },
        )
        val reader = ResilientChunkedTrackReader(session, okHttpOpener(), ::testStatusExtractor)

        val (openedLength, bytes) = readAll(reader)
        assertEquals(payload.size.toLong(), openedLength)
        assertArrayEquals(payload, bytes)
    }
}
