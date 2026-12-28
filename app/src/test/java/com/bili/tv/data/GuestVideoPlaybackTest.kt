package com.bili.tv.data

import com.bili.tv.model.VideoItem
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class GuestVideoPlaybackTest {
    private val server = MockWebServer()
    private var previousBase: String? = null
    private var previousGuest: (suspend (Boolean) -> String)? = null
    private var previousWbiKey: String? = null
    private val sessionRequests = mutableListOf<Boolean>()
    private val video = VideoItem(
        id = "BV1xx411c7mD", title = "搜索结果", subtitle = "", description = "",
        duration = "", category = "", views = "", accentStart = 0, accentEnd = 0,
        videoUrl = "", bvid = "BV1xx411c7mD",
    )
    private val view = """{"code":0,"data":{"bvid":"BV1xx411c7mD","aid":1,"cid":100,
        "title":"搜索结果","owner":{"mid":2,"name":"UP"},"pages":[{"cid":100,"page":1,"part":"第一P"}]}}"""
    private val source = """{"code":0,"data":{"quality":16,"timelength":10000,
        "durl":[{"url":"https://example.com/video.mp4"}]}}"""

    @Before fun setup() {
        server.start()
        previousBase = BiliApiClient.apiBaseOverride
        previousGuest = BiliApiClient.guestCookieProviderOverride
        previousWbiKey = BiliApiClient.wbiKeyOverride
        BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
        BiliApiClient.guestCookieProviderOverride = { refresh ->
            sessionRequests += refresh
            if (refresh) "buvid3=renewed" else "buvid3=visitor"
        }
        // Archive detail requests are WBI-signed, so pin the signing key: tests must not need a
        // /x/web-interface/nav round trip (and must not depend on the process-wide cached key).
        BiliApiClient.wbiKeyOverride = WBI_KEY
    }

    @After fun cleanup() {
        BiliApiClient.apiBaseOverride = previousBase
        BiliApiClient.guestCookieProviderOverride = previousGuest
        BiliApiClient.wbiKeyOverride = previousWbiKey
        server.shutdown()
    }

    private fun respond(body: String, status: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(status).setBody(body))
    }

    private fun requestCookie(path: String): String? {
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals(path, request.requestUrl?.encodedPath)
        return request.getHeader("Cookie")
    }

    @Test fun searchResultWithoutCidResolvesAndPlaysWithVisitorSession() = runBlocking {
        respond(view)
        respond(source)
        val resolved = requireNotNull(BiliApiClient.resolveArchive(video))
        assertEquals(100L, resolved.detail.cid)
        assertEquals(1, resolved.playlist.size)
        assertEquals("https://example.com/video.mp4", BiliApiClient.playSource(resolved.detail).url)
        assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH))
        assertEquals("buvid3=visitor", requestCookie("/x/player/playurl"))
        assertEquals(2, server.requestCount)
        assertEquals(listOf(false, false), sessionRequests)
    }

    @Test fun compatibilityPlaybackRequestsProgressiveMp4AndMarksTheSource() = runBlocking {
        respond(source)
        val compatible = BiliApiClient.compatibilityPlaySource(video.copy(cid = 100))
        assertEquals("https://example.com/video.mp4", compatible.url)
        assertNull(compatible.audioUrl)
        assertTrue(compatible.compatibilityFallback)
        assertEquals("video/mp4", compatible.videoMimeType)
        assertEquals(VideoCodec.AVC, compatible.videoCodec)
        val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/x/player/playurl", request.requestUrl?.encodedPath)
        val url = requireNotNull(request.requestUrl)
        assertEquals("1", url.queryParameter("fnval"))
        assertEquals("html5", url.queryParameter("platform"))
        assertEquals("0", url.queryParameter("fourk"))
        assertEquals("64", url.queryParameter("qn"))
    }

    @Test fun pgcCompatibilityParametersRequestProgressiveMp4() {
        val parameters = BiliApiClient.pgcPlaybackParameters(video.copy(cid = 100), 64, compatibility = true)
        assertEquals("1", parameters["fnval"])
        assertEquals("0", parameters["fourk"])
        assertEquals("html5", parameters["platform"])
        assertEquals("64", parameters["qn"])
    }

    @Test fun missingCidPlaybackFallbackUsesVisitorSessionForBothRequests() = runBlocking {
        respond(view)
        respond(source)
        assertEquals("https://example.com/video.mp4", BiliApiClient.playSource(video).url)
        assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH))
        assertEquals("buvid3=visitor", requestCookie("/x/player/playurl"))
    }

    @Test fun standaloneDetailAndPartsUseVisitorSession() = runBlocking {
        respond(view)
        respond(view)
        assertEquals(100L, BiliApiClient.videoDetail(video).cid)
        assertEquals(100L, BiliApiClient.playerPlaylist(video).single().cid)
        repeat(2) { assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH)) }
    }

    @Test fun detailHttp412RenewsVisitorSessionOnce() = runBlocking {
        respond("blocked", 412)
        respond("blocked", 412)
        respond(view)
        assertNotNull(BiliApiClient.resolveArchive(video))
        assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH))
        assertEquals("buvid3=visitor", requestCookie(UNSIGNED_DETAIL_PATH))
        assertEquals("buvid3=renewed", requestCookie(DETAIL_PATH))
        assertEquals(listOf(false, true), sessionRequests)
        assertEquals(3, server.requestCount)
    }

    @Test fun signedDetailBanFallsBackToUnsignedViewWithoutRenewingSession() = runBlocking {
        respond("blocked", 412)
        respond(view)
        val resolved = requireNotNull(BiliApiClient.resolveArchive(video))
        assertEquals(100L, resolved.detail.cid)
        assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH))
        assertEquals("buvid3=visitor", requestCookie(UNSIGNED_DETAIL_PATH))
        assertEquals(listOf(false), sessionRequests)
        assertEquals(2, server.requestCount)
    }

    @Test fun rejectedSignatureRetriesSignedDetailOnceBeforeFallingBack() = runBlocking {
        respond("""{"code":-403,"message":"签名错误"}""")
        respond(view)
        assertNotNull(BiliApiClient.resolveArchive(video))
        repeat(2) { assertEquals("buvid3=visitor", requestCookie(DETAIL_PATH)) }
        assertEquals(listOf(false), sessionRequests)
        assertEquals(2, server.requestCount)
    }

    @Test fun detailRiskCodeRenewsVisitorSessionOnce() = runBlocking {
        respond("""{"code":-412,"message":"request was banned"}""")
        respond("""{"code":-412,"message":"request was banned"}""")
        respond(view)
        assertNotNull(BiliApiClient.resolveArchive(video))
        assertEquals(3, server.requestCount)
        assertEquals(listOf(false, true), sessionRequests)
    }

    @Test fun playbackRiskCodeRenewsVisitorSessionOnce() = runBlocking {
        respond("""{"code":-352,"message":"risk"}""")
        respond(source)
        assertEquals("https://example.com/video.mp4", BiliApiClient.playSource(video.copy(cid = 100)).url)
        assertEquals("buvid3=visitor", requestCookie("/x/player/playurl"))
        assertEquals("buvid3=renewed", requestCookie("/x/player/playurl"))
        assertEquals(listOf(false, true), sessionRequests)
    }

    @Test fun repeatedPlaybackRestrictionStopsAfterOneRetry() = runBlocking {
        repeat(2) { respond("blocked", 412) }
        val error = runCatching { BiliApiClient.playSource(video.copy(cid = 100)) }.exceptionOrNull()
        assertTrue(error is BiliApiException)
        assertTrue(error?.message.orEmpty().contains("HTTP 412"))
        assertEquals(2, server.requestCount)
        assertEquals(listOf(false, true), sessionRequests)
    }

    @Test fun permissionFailureDoesNotRenewOrHideOriginalError() = runBlocking {
        respond("""{"code":-403,"message":"需要登录或会员权限"}""")
        val error = runCatching { BiliApiClient.playSource(video.copy(cid = 100)) }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("需要登录或会员权限"))
        assertEquals(1, server.requestCount)
        assertEquals(listOf(false), sessionRequests)
    }

    @Test fun loggedInDetailAndPlaybackKeepAccountCookie() = runBlocking {
        respond(view)
        respond(source)
        val cookie = "SESSDATA=test-account; bili_jct=test-csrf"
        val detail = BiliApiClient.videoDetail(video, cookie)
        BiliApiClient.playSource(detail, cookie)
        assertEquals(cookie, requestCookie(DETAIL_PATH))
        assertEquals(cookie, requestCookie("/x/player/playurl"))
        assertTrue(sessionRequests.isEmpty())
    }

    @Test fun loggedInRestrictionDoesNotReplaceAccountWithVisitor() = runBlocking {
        respond("blocked", 412)
        respond("blocked", 412)
        val error = runCatching {
            BiliApiClient.resolveArchive(video, "SESSDATA=test-account")
        }.exceptionOrNull()
        assertTrue(error is BiliApiException)
        assertEquals(2, server.requestCount)
        assertTrue(sessionRequests.isEmpty())
        assertEquals("SESSDATA=test-account", requestCookie(DETAIL_PATH))
        assertEquals("SESSDATA=test-account", requestCookie(UNSIGNED_DETAIL_PATH))
    }

    private companion object {
        const val WBI_KEY = "0123456789abcdef0123456789abcdef"
        const val DETAIL_PATH = "/x/web-interface/wbi/view"
        const val UNSIGNED_DETAIL_PATH = "/x/web-interface/view"
    }
}
