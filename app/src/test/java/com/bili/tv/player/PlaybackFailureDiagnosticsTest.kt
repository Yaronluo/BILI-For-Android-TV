package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFailureDiagnosticsTest {
    private val nowEpochMs = 1_800_000_000_000L

    private fun source(
        video: String = "https://xy1.mcdn.bilivideo.cn/v.m4s?deadline=1800000100",
        audio: String? = "https://upos-sz-mirror.bilivideo.com/a.m4s?deadline=1800000200",
    ) = BiliApiClient.PlaybackSource(
        url = video,
        audioUrl = audio,
        videoBackupUrls = listOf("https://cn-hbyc.bilivideo.com/v2.m4s"),
        audioBackupUrls = listOf("https://upos-sz-mirror2.bilivideo.com/a2.m4s"),
        quality = BiliApiClient.PlaybackQuality(80, "1080P"),
        availableQualities = emptyList(),
    )

    @Test
    fun `cdn family labels never expose a host or signed path`() {
        assertEquals("mcdn", playbackCdnFamily("https://xy1.mcdn.bilivideo.cn:8082/v.m4s"))
        assertEquals("upos", playbackCdnFamily("https://upos-sz-mirror.bilivideo.com/v.m4s"))
        assertEquals("edge", playbackCdnFamily("https://b.edge.mountaintoys.cn:4483/v.m4s"))
        assertEquals("other", playbackCdnFamily("https://example.com/v.m4s"))
        assertEquals("none", playbackCdnFamily(null))
    }

    @Test
    fun `route fingerprint is stable across signed refreshes and hides host and path`() {
        val first = playbackRouteFingerprint("https://upos-sz-mirror.bilivideo.com/a.m4s?deadline=1&sign=first")
        val refreshed = playbackRouteFingerprint("https://upos-sz-mirror.bilivideo.com/a.m4s?deadline=2&sign=second")
        val other = playbackRouteFingerprint("https://upos-sz-mirror.bilivideo.com/b.m4s?deadline=1&sign=first")

        assertEquals(first, refreshed)
        assertTrue(first.matches(Regex("[0-9a-f]{16}")))
        assertFalse(first.contains("upos"))
        assertFalse(first.contains("a.m4s"))
        assertTrue(first != other)
    }

    @Test
    fun `response kind distinguishes html waf pages from xml and json errors`() {
        assertEquals("html", playbackHttpResponseKind("text/html; charset=utf-8", null))
        assertEquals("html", playbackHttpResponseKind(null, "<!DOCTYPE html><html>".toByteArray()))
        assertEquals("xml", playbackHttpResponseKind(null, "<?xml version=\"1.0\"?>".toByteArray()))
        assertEquals("json", playbackHttpResponseKind("application/json", "{\"code\":-403}".toByteArray()))
        assertEquals("empty", playbackHttpResponseKind(null, null))
    }

    @Test
    fun `http diagnostics retain status size type and edge server only`() {
        val fields = playbackHttpDiagnosticFields(
            status = 567,
            headers = mapOf(
                "content-type" to listOf("text/html"),
                "Server" to listOf("openresty"),
            ),
            body = "<html>blocked</html>".toByteArray(),
        )
        assertEquals(567, fields["httpStatus"])
        assertEquals("html", fields["httpResponseKind"])
        assertEquals("<html>blocked</html>".toByteArray().size, fields["httpResponseBytes"])
        assertEquals("text/html", fields["httpContentType"])
        assertEquals("openresty", fields["httpServer"])
        assertEquals("blocked", fields["httpResponsePreview"])
    }

    @Test
    fun `error response preview is bounded and redacts a playback address`() {
        val fields = playbackHttpDiagnosticFields(
            status = 403,
            headers = mapOf("content-type" to listOf("text/html")),
            body = ("<html><body>Access denied at " +
                "https://cdn.example/video.m4s?token=private</body></html>").toByteArray(),
        )
        val preview = fields["httpResponsePreview"].toString()

        assertTrue(preview.contains("Access denied"))
        assertFalse(preview.contains("https://"))
        assertTrue(preview.length <= 160)
    }

    @Test
    fun `source diagnostics expose cdn families backup counts and remaining deadlines`() {
        val fields = playbackSourceDiagnosticFields(source(), nowEpochMs)
        assertEquals("mcdn", fields["videoCdn"])
        assertEquals("upos", fields["audioCdn"])
        assertEquals("mcdn", fields["videoCdn"])
        assertEquals(playbackRouteFingerprint(source().url), fields["videoRoute"])
        assertEquals(playbackRouteFingerprint(source().audioUrl), fields["audioRoute"])
        assertEquals(1, fields["videoBackupCount"])
        assertEquals(1, fields["audioBackupCount"])
        assertEquals(100L, fields["videoDeadlineSec"])
        assertEquals(200L, fields["audioDeadlineSec"])
        assertEquals(false, fields["compatibilitySource"])
        assertNull(fields["accountLoggedIn"])
        assertNull(fields["realVip"])
    }

    @Test
    fun `missing or invalid deadlines are omitted instead of guessed`() {
        assertNull(playbackDeadlineRemainingSec("https://cdn.example/v.m4s", nowEpochMs))
        assertNull(playbackDeadlineRemainingSec("https://cdn.example/v.m4s?deadline=abc", nowEpochMs))
        assertEquals(0L, playbackDeadlineRemainingSec("https://cdn.example/v.m4s?deadline=1", nowEpochMs))
    }

    @Test
    fun `failure fields include source age and remain bounded for non-http failures`() {
        val fields = playbackFailureDiagnosticFields(
            error = java.io.IOException("PRIVATE"),
            source = source(),
            sourceAgeMs = 6_900L,
            nowEpochMs = nowEpochMs,
        )
        assertEquals(6_900L, fields["sourceAgeMs"])
        assertEquals("mcdn", fields["videoCdn"])
        assertTrue(fields.values.none { it.toString().contains("PRIVATE") })
    }
}
