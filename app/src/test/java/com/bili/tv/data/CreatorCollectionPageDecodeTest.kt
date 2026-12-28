package com.bili.tv.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorCollectionPageDecodeTest {

    @Test
    fun `season archive page keeps server total and page metadata`() {
        val page = BiliApiClient.decodeCreatorCollectionVideosPage(
            body = response(
                page = 2,
                pageSize = 30,
                total = 61,
                archives = JSONArray()
                    .put(JSONObject().put("aid", 1001).put("bvid", "BVseason1").put("title", "合集视频1"))
                    .put(JSONObject().put("aid", 1002).put("bvid", "BVseason2").put("title", "合集视频2")),
            ),
            requestedPage = 2,
            requestedPageSize = 30,
            authorId = 42L,
            kind = "合集",
        )

        assertEquals(2, page.items.size)
        assertEquals(2, page.page)
        assertEquals(30, page.pageSize)
        assertEquals(61, page.total)
        assertTrue(page.hasMore)
        assertEquals(listOf("BVseason1", "BVseason2"), page.items.map { it.id })
        assertTrue(page.items.all { it.subtitle == "合集" })
        assertTrue(page.items.all { it.authorId == 42L })
    }

    @Test
    fun `reported final collection page stops even when response is full`() {
        val archives = JSONArray().apply {
            repeat(30) { index ->
                put(
                    JSONObject()
                        .put("aid", index + 1)
                        .put("bvid", "BVseries$index")
                        .put("title", "系列视频$index"),
                )
            }
        }
        val page = BiliApiClient.decodeCreatorCollectionVideosPage(
            body = response(page = 2, pageSize = 30, total = 60, archives = archives),
            requestedPage = 2,
            requestedPageSize = 30,
            kind = "系列",
        )

        assertEquals(30, page.items.size)
        assertFalse(page.hasMore)
    }

    @Test
    fun `known collection total keeps loading when server flag is stale`() {
        val page = BiliApiClient.decodeCreatorCollectionVideosPage(
            body = JSONObject()
                .put("code", 0)
                .put(
                    "data",
                    JSONObject()
                        .put(
                            "page",
                            JSONObject()
                                .put("page_num", 1)
                                .put("page_size", 30)
                                .put("total", 61),
                        )
                        .put("has_more", false)
                        .put("archives", JSONArray().put(
                            JSONObject().put("aid", 2001).put("bvid", "BVstale").put("title", "第一页"),
                        )),
                )
                .toString(),
        )

        assertTrue("the authoritative total must prevent an early stop", page.hasMore)
    }

    private fun response(page: Int, pageSize: Int, total: Int, archives: JSONArray): String =
        JSONObject()
            .put("code", 0)
            .put(
                "data",
                JSONObject()
                    .put(
                        "page",
                        JSONObject()
                            .put("page_num", page)
                            .put("page_size", pageSize)
                            .put("total", total),
                    )
                    .put("archives", archives),
            )
            .toString()
}
