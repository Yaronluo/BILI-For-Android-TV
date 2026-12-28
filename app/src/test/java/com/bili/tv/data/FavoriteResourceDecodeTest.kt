package com.bili.tv.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoriteResourceDecodeTest {

    @Test
    fun `decoder keeps every raw favorite entry and only marks valid videos playable`() {
        val body = response(
            total = 4,
            hasMore = true,
            resources = JSONArray()
                .put(JSONObject().put("id", 101).put("type", 2).put("bvid", "BV1normal").put("title", "正常"))
                .put(JSONObject().put("id", 102).put("type", 2).put("bv_id", "BV1fallback").put("title", "字段回退"))
                .put(JSONObject().put("id", 103).put("type", 2).put("bvid", "BV1invalid").put("attr", 9).put("title", "已失效"))
                .put(JSONObject().put("id", 104).put("type", 12).put("title", "音频")),
        )

        val page = BiliApiClient.decodeFavoriteFolderPage(body)

        assertEquals(4, page.items.size)
        assertEquals(4, page.total)
        assertTrue(page.hasMore)
        assertEquals(2, page.playableVideos.size)
        assertEquals(
            listOf("BV1normal", "BV1fallback", null, null),
            page.items.map { it.video?.id },
        )
        assertEquals("已失效或已删除", page.items[2].statusText)
        assertEquals("音频暂不支持播放", page.items[3].statusText)
        assertTrue(page.items[2].status == com.bili.tv.model.FavoriteResource.Status.INVALID)
        assertTrue(page.items[3].status == com.bili.tv.model.FavoriteResource.Status.UNSUPPORTED)
    }

    @Test
    fun `has more comes from server even when usable video count is short`() {
        val resources = JSONArray().put(
            JSONObject()
                .put("id", 201)
                .put("type", 12)
                .put("title", "音频条目"),
        )
        val page = BiliApiClient.decodeFavoriteFolderPage(
            response(total = 40, hasMore = true, resources = resources),
            requestedPage = 1,
            requestedPageSize = 20,
        )

        assertEquals(1, page.items.size)
        assertTrue("raw entries must not be mistaken for a terminal page", page.hasMore)
        assertTrue(page.playableVideos.isEmpty())
    }

    @Test
    fun `explicit final flag wins over a full page`() {
        val resources = JSONArray().apply {
            repeat(20) { index ->
                put(
                    JSONObject()
                        .put("id", index + 1)
                        .put("type", 2)
                        .put("bvid", "BV1full$index")
                        .put("title", "视频$index"),
                )
            }
        }
        val page = BiliApiClient.decodeFavoriteFolderPage(
            response(total = 20, hasMore = false, resources = resources),
            requestedPage = 1,
            requestedPageSize = 20,
        )

        assertEquals(20, page.items.size)
        assertFalse(page.hasMore)
    }

    @Test
    fun `known media count keeps favorite pagination open when server flag is stale`() {
        val page = BiliApiClient.decodeFavoriteFolderPage(
            response(
                total = 40,
                hasMore = false,
                resources = JSONArray().put(
                    JSONObject().put("id", 301).put("type", 2).put("bvid", "BVstale").put("title", "第一页"),
                ),
            ),
            requestedPage = 1,
            requestedPageSize = 20,
        )

        assertTrue("the authoritative count must prevent an early stop", page.hasMore)
    }

    @Test
    fun `playable favorite video carries the Home overlay metadata`() {
        val page = BiliApiClient.decodeFavoriteFolderPage(
            response(
                total = 1,
                hasMore = false,
                resources = JSONArray().put(
                    JSONObject()
                        .put("id", 401)
                        .put("type", 2)
                        .put("bvid", "BVhomecard")
                        .put("title", "首页卡片")
                        .put("duration", 95)
                        .put("pubdate", 1_700_000_000L)
                        .put(
                            "cnt_info",
                            JSONObject().put("play", 12_345L).put("danmaku", 678L),
                        ),
                ),
            ),
        )

        val video = page.items.single().video!!
        assertEquals("1.2万", video.views.removeSuffix("播放"))
        assertEquals("678", video.danmaku)
        assertEquals(1_700_000_000L, video.publishedAt)
        assertEquals("01:35", video.duration)
    }

    private fun response(total: Int, hasMore: Boolean, resources: JSONArray): String =
        JSONObject()
            .put("code", 0)
            .put(
                "data",
                JSONObject()
                    .put("info", JSONObject().put("media_count", total))
                    .put("has_more", hasMore)
                    .put("medias", resources),
            )
            .toString()
}
