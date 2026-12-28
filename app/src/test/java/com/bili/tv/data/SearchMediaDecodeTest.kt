package com.bili.tv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索页 PGC 分类完整结果回归测试：/x/web-interface/wbi/search/type 的 media_bangumi /
 * media_ft 响应必须通过共享纯解析器 [BiliApiClient.decodeSearchMediaResult] 返回完整第一页
 * （不套用概览的 take(4)，也不因标题不含关键词而本地丢弃），并按 seasonId 去重、保留全部
 * 元数据/分集/PGC 播放目标。
 */
class SearchMediaDecodeTest {

    private fun season(
        id: Long,
        title: String,
        score: Double = 9.6,
        epIds: List<Long> = listOf(200001L, 200002L),
    ): JSONObject {
        val eps = JSONObject().apply {
            put("eps", org.json.JSONArray().apply {
                epIds.forEach { epId ->
                    put(
                        JSONObject()
                            .put("id", epId)
                            .put("title", "第${epIds.indexOf(epId) + 1}话 集数${epIds.indexOf(epId) + 1}")
                            .put("cover", "//i0.hdslb.com/bfs/bangumi/ep/$epId.jpg"),
                    )
                }
            })
        }
        return JSONObject()
            .put("type", "media_bangumi")
            .put("season_id", id)
            .put("title", title)
            .put("cover", "//i0.hdslb.com/bfs/bangumi/cover/$id.jpg")
            .put("areas", "日本")
            .put("styles", "热血,战斗")
            .put("season_type_name", "番剧")
            .put("season_type", 1)
            .put("ep_size", epIds.size)
            .put("eps", eps.getJSONArray("eps"))
            .put("media_score", JSONObject().put("score", score).put("user_count", 23456L))
            .put("index_show", "全${epIds.size}话")
            .put("desc", "描述 $title")
            .put("badges", org.json.JSONArray().put(JSONObject().put("text", "会员专享")))
            .put("cv", "梶裕贵 / 石川由依")
            .put("pubtime", 1600000000L)
            .put("fix_pubtime_str", "2020-09-14")
    }

    private fun typeResponse(vararg seasons: JSONObject): String = JSONObject()
        .put("code", 0)
        .put("message", "0")
        .put("data", JSONObject().put("result", org.json.JSONArray().apply { seasons.forEach { put(it) } }))
        .toString()

    @Test
    fun `type payload with 6 distinct seasons returns all 6 including alias title without keyword`() {
        val alias = "钢炼FA别称"
        val keyword = "钢之炼金术师"
        // alias 既不包含关键词、也不被关键词包含：旧实现会因标题不含关键词而本地丢弃。
        assertTrue(alias.contains(keyword).not())
        assertTrue(keyword.contains(alias).not())

        val seasons = listOf(
            season(30001, "进击的巨人 最终季"),
            season(30002, "鬼灭之刃"),
            season(30003, "咒术回战"),
            season(30004, "石纪元"),
            season(30005, alias),
            season(30006, "刀剑神域"),
        )
        val decoded = BiliApiClient.decodeSearchMediaResult(
            typeResponse(*seasons.toTypedArray()),
        )

        assertEquals("all 6 seasons must survive, no overview take(4)", 6, decoded.size)
        assertEquals(
            listOf(30001L, 30002L, 30003L, 30004L, 30005L, 30006L),
            decoded.map { it.video.seasonId },
        )
        assertTrue(
            "alias title that does not contain the keyword must not be locally rejected",
            decoded.any { it.video.title == alias },
        )
    }

    @Test
    fun `duplicate season ids are deduplicated keeping the first occurrence`() {
        val decoded = BiliApiClient.decodeSearchMediaResult(
            typeResponse(
                season(30001, "第一次出现"),
                season(30002, "独立条目"),
                season(30001, "重复条目"),
            ),
        )

        assertEquals(2, decoded.size)
        assertEquals(listOf(30001L, 30002L), decoded.map { it.video.seasonId })
        assertEquals(
            "first occurrence of a season id wins",
            "第一次出现",
            decoded.first { it.video.seasonId == 30001L }.video.title,
        )
    }

    @Test
    fun `media fields and episodes are preserved with pgc playback targets`() {
        val decoded = BiliApiClient.decodeSearchMediaResult(
            typeResponse(season(30001, "进击的巨人 最终季")),
        )
        assertEquals(1, decoded.size)

        val item = decoded.single()
        val video = item.video
        assertEquals("search-media-30001", video.id)
        assertEquals("进击的巨人 最终季", video.title)
        assertEquals("番剧 · 日本", video.subtitle)
        assertEquals("描述 进击的巨人 最终季", video.description)
        assertEquals("全2话", video.duration)
        assertEquals("番剧", video.category)
        assertEquals("9.6分", video.views)
        assertTrue("cover must be upgraded to https", video.coverUrl.startsWith("https://"))
        assertEquals(200001L, video.epId)
        assertEquals(30001L, video.seasonId)
        assertEquals(1, video.seasonType)
        assertTrue("PGC playback target must be preserved", video.isPgc)
        assertEquals("会员专享", video.badge)
        assertEquals("", video.videoUrl)

        assertEquals("番剧", item.typeLabel)
        assertEquals("日本", item.areas)
        assertEquals("热血,战斗", item.styles)
        assertEquals("2020-09-14", item.releaseText)
        assertEquals(2, item.episodeCount)
        assertEquals("梶裕贵 / 石川由依", item.cast)
        assertEquals(9.6, item.score, 0.0001)
        assertEquals(23456L, item.scoreUserCount)

        assertEquals(2, item.episodes.size)
        val firstEpisode = item.episodes[0]
        assertEquals("search-media-30001-ep-200001", firstEpisode.id)
        assertEquals("进击的巨人 最终季 第1话 集数1", firstEpisode.title)
        assertEquals("第1话 集数1", firstEpisode.duration)
        assertEquals(200001L, firstEpisode.epId)
        assertTrue(firstEpisode.coverUrl.startsWith("https://"))
    }

    @Test
    fun `pagination metadata is preserved for category load more`() {
        val body = JSONObject()
            .put("code", 0)
            .put(
                "data",
                JSONObject()
                    .put("page", 2)
                    .put("pagesize", 20)
                    .put("numResults", 45)
                    .put("numPages", 3)
                    .put("has_more", true)
                    .put("result", org.json.JSONArray().put(season(30009, "第二页番剧"))),
            )
            .toString()

        val page = BiliApiClient.decodeSearchMediaPage(
            body = body,
            requestedPage = 2,
            requestedPageSize = 20,
        )

        assertEquals(2, page.page)
        assertEquals(20, page.pageSize)
        assertEquals(45, page.total)
        assertEquals(3, page.totalPages)
        assertTrue(page.hasMore)
        assertEquals(1, page.items.size)
    }

    @Test
    fun `known total keeps category pagination open when server flag is stale`() {
        val body = JSONObject()
            .put("code", 0)
            .put(
                "data",
                JSONObject()
                    .put("page", 1)
                    .put("pagesize", 20)
                    .put("numResults", 45)
                    .put("numPages", 3)
                    .put("has_more", false)
                    .put("result", org.json.JSONArray().put(season(30010, "第一页番剧"))),
            )
            .toString()

        val page = BiliApiClient.decodeSearchMediaPage(body)

        assertTrue("the authoritative total must prevent an early stop", page.hasMore)
    }

    @Test
    fun `empty result is valid but missing response data is an error`() {
        val emptyBody = JSONObject()
            .put("code", 0)
            .put("message", "0")
            .put("data", JSONObject().put("result", org.json.JSONArray()))
            .toString()
        assertTrue(BiliApiClient.decodeSearchMediaResult(emptyBody).isEmpty())

        val noData = JSONObject().put("code", 0).put("message", "0").toString()
        assertThrows(BiliApiException::class.java) {
            BiliApiClient.decodeSearchMediaResult(noData)
        }
    }

    @Test
    fun `bilibili may omit result array for a category with zero matches`() {
        val body = JSONObject()
            .put("code", 0)
            .put(
                "data",
                JSONObject()
                    .put("page", 1)
                    .put("pagesize", 20)
                    .put("numResults", 0)
                    .put("numPages", 0),
            )
            .toString()

        val page = BiliApiClient.decodeSearchMediaPage(body)

        assertTrue(page.items.isEmpty())
        assertEquals(0, page.total)
        assertTrue(!page.hasMore)
    }
}
