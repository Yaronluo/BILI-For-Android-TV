package com.bili.tv.data

import com.bili.tv.model.VideoItem
import com.bili.tv.model.usableBvid
import com.bili.tv.player.isArchiveResolvable
import com.bili.tv.player.mergePlaybackEnrichment
import com.bili.tv.player.selectPlaybackPart
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the player resolve duplication: history/favorites archive entries used to
 * trigger TWO serial detail requests — one for metadata enrichment (videoDetail) and one for the
 * part pages (playerPlaylist) — which could double the resolve time when the endpoint was slow.
 * The fix resolves detail + playlist from a SINGLE WBI-signed view request via
 * [BiliApiClient.resolveArchive] and reuses the same JSONObject for both parses.
 *
 * Sol Review P2: entries with a BLANK [VideoItem.bvid] but an [VideoItem.id] starting with "BV"
 * (history rows, search suggestions) must still route through the archive gate — the unified
 * [usableBvid] fallback keeps PlayerScreen and the API layer on the same decision, so the
 * bvid-less entry gets detail + playlist from one view request instead of a playlist-less
 * videoDetail fallback that disabled multipart/resume.
 */
class BiliArchiveResolveTest {

    private val viewPayload = """
        {
          "code": 0,
          "data": {
            "bvid": "BV1xx411c7mD",
            "aid": 123456,
            "title": "测试视频",
            "desc": "视频简介",
            "tname": "科技",
            "duration": 300,
            "pic": "https://i0.hdslb.com/bfs/archive/cover.jpg",
            "pubdate": 1700000000,
            "owner": {"mid": 456789, "name": "测试UP主", "face": "https://i0.hdslb.com/bfs/face/up.jpg"},
            "stat": {"view": 12345, "danmaku": 67},
            "cid": 100,
            "pages": [
              {"cid": 100, "page": 1, "part": "第一P", "duration": 100},
              {"cid": 200, "page": 2, "part": "第二P", "duration": 200},
              {"cid": 300, "page": 3, "part": "第三P", "duration": 300}
            ]
          }
        }
    """.trimIndent()

    private fun video(
        bvid: String = "BV1xx411c7mD",
        cid: Long = 0L,
        publishedAt: Long = 0L,
        authorId: Long = 0L,
        progressSeconds: Long = 0L,
        durationSeconds: Long = 0L,
        watchedAt: Long = 0L,
        historyKey: String = "",
        videoUrl: String = "",
        isPgc: Boolean = false,
        seasonId: Long = 0L,
        id: String = bvid,
    ) = VideoItem(
        id = id,
        title = "历史条目",
        subtitle = "",
        description = "",
        duration = "00:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = videoUrl,
        bvid = bvid,
        cid = cid,
        seasonId = seasonId,
        isPgc = isPgc,
        authorId = authorId,
        publishedAt = publishedAt,
        progressSeconds = progressSeconds,
        durationSeconds = durationSeconds,
        watchedAt = watchedAt,
        historyKey = historyKey,
    )

    /** Pinned WBI signing key: detail requests are signed, so tests need no /nav stub. */
    private val wbiTestKey = "0123456789abcdef0123456789abcdef"

    private suspend fun <T> withMockBase(server: MockWebServer, block: suspend () -> T): T {
        val previous = BiliApiClient.apiBaseOverride
        val previousGuest = BiliApiClient.guestCookieProviderOverride
        val previousWbiKey = BiliApiClient.wbiKeyOverride
        BiliApiClient.guestCookieProviderOverride = { "buvid3=archive-test" }
        BiliApiClient.wbiKeyOverride = wbiTestKey
        BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
        return try {
            block()
        } finally {
            BiliApiClient.apiBaseOverride = previous
            BiliApiClient.guestCookieProviderOverride = previousGuest
            BiliApiClient.wbiKeyOverride = previousWbiKey
        }
    }

    @Test
    fun `usableBvid falls back to BV id when bvid is blank`() {
        assertEquals("BV1xx411c7mD", video(bvid = "", id = "BV1xx411c7mD").usableBvid)
        assertEquals("", video(bvid = "", id = "12345").usableBvid)
        assertEquals("BV1xx411c7mD", video(bvid = "BV1xx411c7mD", id = "whatever").usableBvid)
    }

    @Test
    fun `player archive gate accepts bvid-less entries whose id starts with BV`() {
        val bvidLess = video(bvid = "", id = "BV1xx411c7mD", cid = 100L)
        assertTrue("blank bvid + BV id must still resolve as archive", bvidLess.isArchiveResolvable())
        assertFalse("pure numeric id is not an archive", video(bvid = "", id = "12345").isArchiveResolvable())
        assertFalse(
            "pgc never resolves as archive",
            video(bvid = "", id = "BV1xx411c7mD", isPgc = true, seasonId = 2).isArchiveResolvable(),
        )
        assertFalse(
            "direct URL never resolves as archive",
            video(bvid = "", id = "BV1xx411c7mD", videoUrl = "http://example.com/stream.m3u8").isArchiveResolvable(),
        )
    }

    @Test
    fun `bvid-less entry with BV id resolves detail and full playlist from one view request`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(viewPayload))
            server.start()
            // History/search rows often carry a BLANK bvid with the bvid embedded in id: the
            // player's archive gate must accept it (via usableBvid) so resolveArchive is called
            // exactly once and returns detail + playlist together — never the playlist-less
            // videoDetail fallback that would disable multipart/resume.
            val bvidLess = video(bvid = "", id = "BV1xx411c7mD", cid = 100L)
            assertTrue(
                "gate must route blank-bvid/BV-id entries into resolveArchive",
                bvidLess.isArchiveResolvable(),
            )

            val resolved = withMockBase(server) {
                BiliApiClient.resolveArchive(bvidLess, cookie = "")
            }!!

            // ONE view request serves detail + pages; a videoDetail -> playerPlaylist fallback
            // would have been two serial view requests.
            assertEquals("resolveArchive must issue a single signed detail request", 1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("/x/web-interface/wbi/view", request.requestUrl?.encodedPath)
            assertEquals("BV1xx411c7mD", request.requestUrl?.queryParameter("bvid"))
            assertFalse("signed detail request carries a w_rid signature", request.requestUrl?.queryParameter("w_rid").isNullOrEmpty())

            // Detail enrichment parsed from the same payload, bvid recovered from the response.
            assertEquals("测试视频", resolved.detail.title)
            assertEquals("BV1xx411c7mD", resolved.detail.bvid)

            // The full multi-part playlist is available for the multipart UI.
            assertEquals(3, resolved.playlist.size)
            assertEquals(listOf(100L, 200L, 300L), resolved.playlist.map { it.cid })

            // A remote resume can still pick a LATER part from the resolved playlist: with the
            // playlist present and resumeCid = 200, the second part wins over the entry's
            // first-part cid (partPinned = false).
            val merged = mergePlaybackEnrichment(bvidLess, resolved.detail)
            val selected = selectPlaybackPart(
                requestedCid = 100L,
                detailed = merged,
                playlist = resolved.playlist,
                resumeCid = 200L,
                partPinned = false,
            )
            assertEquals(200L, selected.cid)
            assertEquals("BV1xx411c7mD-p2", selected.id)

            // The merged entry keeps a usable bvid, so the player's playlist-reuse gate (which
            // checks usableBvid, not the raw bvid) reuses the resolved playlist instead of
            // issuing a second playerPlaylist request.
            assertEquals("BV1xx411c7mD", merged.usableBvid)
        }
    }

    @Test
    fun `archive resolve sends exactly one view request for detail and pages`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(viewPayload))
            server.start()
            // A history entry: carries a real bvid/cid but no publish/creator metadata, so the
            // player must enrich it AND resolve the part pages.
            val history = video(
                cid = 300L,
                progressSeconds = 120L,
                durationSeconds = 900L,
                watchedAt = 99L,
                historyKey = "archive",
            )

            val resolved = withMockBase(server) {
                BiliApiClient.resolveArchive(history, cookie = "")
            }!!

            // The whole point of the fix: ONE view request serves both consumers.
            assertEquals("resolveArchive must issue a single signed detail request", 1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("/x/web-interface/wbi/view", request.requestUrl?.encodedPath)
            assertEquals("BV1xx411c7mD", request.requestUrl?.queryParameter("bvid"))
            assertFalse("signed detail request carries a w_rid signature", request.requestUrl?.queryParameter("w_rid").isNullOrEmpty())

            // Detail enrichment: publish date and creator metadata now present.
            assertEquals("测试视频", resolved.detail.title)
            assertEquals(1_700_000_000L, resolved.detail.publishedAt)
            assertEquals(456_789L, resolved.detail.authorId)
            assertEquals("测试UP主", resolved.detail.subtitle)
            assertEquals("1.2万播放", resolved.detail.views)

            // Pages parsed from the SAME payload into the playlist.
            assertEquals(3, resolved.playlist.size)
            val second = resolved.playlist[1]
            assertEquals(200L, second.cid)
            assertEquals("BV1xx411c7mD-p2", second.id)
            assertEquals("测试视频 · 第二P", second.title)
            assertEquals(200L, second.durationSeconds)
            assertEquals("03:20", second.duration)
        }
    }

    @Test
    fun `archive resolve keeps history cid and history fields after enrichment merge`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(viewPayload))
            server.start()
            // The view API only reports the FIRST part's cid (100); the history entry pinned 300.
            val history = video(
                cid = 300L,
                progressSeconds = 120L,
                durationSeconds = 900L,
                watchedAt = 99L,
                historyKey = "archive",
            )

            val resolved = withMockBase(server) {
                BiliApiClient.resolveArchive(history, cookie = "")
            }!!
            val merged = mergePlaybackEnrichment(history, resolved.detail)

            assertEquals("enrichment must not overwrite the requested part's cid", 300L, merged.cid)
            assertEquals("enriched metadata is still applied", "测试视频", merged.title)
            assertEquals("history progress survives", 120L, merged.progressSeconds)
            assertEquals("history duration survives", 900L, merged.durationSeconds)
            assertEquals("history watch time survives", 99L, merged.watchedAt)
            assertEquals("history key survives", "archive", merged.historyKey)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `archiveResolveFromData parses detail and pages from one payload`() {
        val data = JSONObject(viewPayload).getJSONObject("data")
        val resolved = BiliApiClient.archiveResolveFromData(data, "BV1xx411c7mD")

        assertEquals("BV1xx411c7mD", resolved.detail.id)
        assertEquals(100L, resolved.detail.cid)
        assertEquals(1_700_000_000L, resolved.detail.publishedAt)
        assertEquals(456_789L, resolved.detail.authorId)
        assertEquals(listOf(100L, 200L, 300L), resolved.playlist.map { it.cid })
        assertEquals(listOf("BV1xx411c7mD-p1", "BV1xx411c7mD-p2", "BV1xx411c7mD-p3"), resolved.playlist.map { it.id })
    }

    @Test
    fun `archiveResolveFromData skips invalid pages and falls back to single part`() {
        val data = JSONObject(
            """
            {
              "bvid": "BV1single",
              "aid": 7,
              "title": "单P视频",
              "tname": "音乐",
              "duration": 120,
              "pubdate": 1000000,
              "owner": {"mid": 11, "name": "UP主"},
              "stat": {"view": 1},
              "cid": 500,
              "pages": [
                {"cid": 0, "page": 1, "part": "坏页", "duration": 10},
                {"cid": 500, "page": 1, "part": "唯一P", "duration": 120}
              ]
            }
            """.trimIndent(),
        )
        val resolved = BiliApiClient.archiveResolveFromData(data, "BV1single")

        assertEquals(1, resolved.playlist.size)
        assertEquals(500L, resolved.playlist.single().cid)
        assertEquals("BV1single-p1", resolved.playlist.single().id)
        assertEquals("单P视频 · 唯一P", resolved.playlist.single().title)
    }

    @Test
    fun `archiveResolveFromData returns the detail itself when payload has no pages`() {
        val data = JSONObject(
            """
            {
              "bvid": "BV1nopages",
              "aid": 9,
              "title": "无分P",
              "duration": 60,
              "pubdate": 2000000,
              "owner": {"mid": 13, "name": "UP主"},
              "stat": {"view": 3},
              "cid": 600
            }
            """.trimIndent(),
        )
        val resolved = BiliApiClient.archiveResolveFromData(data, "BV1nopages")

        assertEquals(1, resolved.playlist.size)
        assertEquals(600L, resolved.playlist.single().cid)
        assertEquals("无分P", resolved.playlist.single().title)
    }

    @Test
    fun `resolveArchive returns null for pgc direct-url and blank-bvid entries`() = runBlocking {
        // No network should be touched for these branches, so no MockWebServer is needed.
        assertNull(BiliApiClient.resolveArchive(video(isPgc = true, seasonId = 2), cookie = ""))
        assertNull(BiliApiClient.resolveArchive(video(videoUrl = "http://example.com/stream.m3u8"), cookie = ""))
        assertNull(BiliApiClient.resolveArchive(video(bvid = "", id = "12345"), cookie = ""))
    }

    @Test
    fun `playerPlaylist standalone still parses pages from one view request`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(viewPayload))
            server.start()

            val playlist = withMockBase(server) {
                BiliApiClient.playerPlaylist(video(cid = 100L), cookie = "")
            }

            assertEquals(1, server.requestCount)
            assertEquals(listOf(100L, 200L, 300L), playlist.map { it.cid })
            assertEquals("BV1xx411c7mD-p2", playlist[1].id)
            assertEquals("03:20", playlist[1].duration)
            assertTrue(playlist.none { it.title == "测试视频" })
        }
    }
}
