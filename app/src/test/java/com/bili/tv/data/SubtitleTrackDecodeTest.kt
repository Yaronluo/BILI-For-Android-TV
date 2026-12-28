package com.bili.tv.data

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 官方字幕模型解析回归测试（RED→GREEN）：只读取 B 站官方 player 载荷
 * （x/player/wbi/v2 的 data.subtitle.subtitles，兼容 PGC 的 result 布局）中的官方轨道；
 * 协议相对 URL 转 https；官方列表为空则无轨道（工具栏隐藏字幕按钮）；
 * 字幕 JSON body 的 from/to/content 解析为毫秒 cue，坏条目跳过。
 */
class SubtitleTrackDecodeTest {

    private fun subtitleItem(
        id: String,
        lan: String,
        lanDoc: String,
        url: String,
    ) = JSONObject()
        .put("id", id)
        .put("lan", lan)
        .put("lan_doc", lanDoc)
        .put("subtitle_url", url)

    private fun wbiRoot(subtitles: JSONArray) = JSONObject().put(
        "data",
        JSONObject().put("subtitle", JSONObject().put("subtitles", subtitles)),
    )

    @Test
    fun `official wbi v2 subtitle payload is decoded into tracks`() {
        val root = wbiRoot(
            JSONArray()
                .put(subtitleItem("1", "ai-zh", "中文（自动生成）", "//i0.hdslb.com/bfs/subtitle/abc.json"))
                .put(subtitleItem("2", "zh", "中文", "http://i0.hdslb.com/bfs/subtitle/def.json")),
        )

        val tracks = BiliApiClient.parseSubtitleTracks(root)

        assertEquals(2, tracks.size)
        assertEquals("1", tracks[0].id)
        assertEquals("中文（自动生成）", tracks[0].lanDoc)
        assertEquals("https://i0.hdslb.com/bfs/subtitle/abc.json", tracks[0].url)
        assertEquals("https://i0.hdslb.com/bfs/subtitle/def.json", tracks[1].url)
    }

    @Test
    fun `pgc playurl payload is decoded from the result subtree`() {
        val root = JSONObject().put(
            "result",
            JSONObject().put(
                "subtitle",
                JSONObject().put(
                    "subtitles",
                    JSONArray().put(subtitleItem("9", "zh", "中文", "//i0.hdslb.com/bfs/subtitle/pgc.json")),
                ),
            ),
        )

        val tracks = BiliApiClient.parseSubtitleTracks(root)

        assertEquals(1, tracks.size)
        assertEquals("中文", tracks[0].lanDoc)
        assertEquals("https://i0.hdslb.com/bfs/subtitle/pgc.json", tracks[0].url)
    }

    @Test
    fun `empty official subtitle list yields no tracks so the toolbar hides the button`() {
        assertTrue(BiliApiClient.parseSubtitleTracks(wbiRoot(JSONArray())).isEmpty())
        assertTrue(BiliApiClient.parseSubtitleTracks(JSONObject().put("data", JSONObject())).isEmpty())
        assertTrue(BiliApiClient.parseSubtitleTracks(JSONObject()).isEmpty())
    }

    @Test
    fun `protocol relative url is normalized to https`() {
        assertEquals(
            "https://i0.hdslb.com/bfs/subtitle/x.json",
            BiliApiClient.normalizeSubtitleUrl("//i0.hdslb.com/bfs/subtitle/x.json"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/subtitle/x.json",
            BiliApiClient.normalizeSubtitleUrl("http://i0.hdslb.com/bfs/subtitle/x.json"),
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/subtitle/x.json",
            BiliApiClient.normalizeSubtitleUrl("https://i0.hdslb.com/bfs/subtitle/x.json"),
        )
    }

    @Test
    fun `official subtitle json body becomes millisecond cues`() {
        val root = JSONObject().put(
            "body",
            JSONArray()
                .put(JSONObject().put("from", 0.0).put("to", 2.5).put("content", "第一句"))
                .put(JSONObject().put("from", 2.5).put("to", 5.0).put("content", "第二句")),
        )

        val cues = BiliApiClient.parseSubtitleCues(root)

        assertEquals(2, cues.size)
        assertEquals(0L, cues[0].fromMs)
        assertEquals(2_500L, cues[0].toMs)
        assertEquals("第一句", cues[0].content)
        assertEquals(2_500L, cues[1].fromMs)
        assertEquals(5_000L, cues[1].toMs)
    }

    @Test
    fun `malformed subtitle body entries are skipped`() {
        val root = JSONObject().put(
            "body",
            JSONArray()
                .put(JSONObject().put("from", -1.0).put("to", 2.0).put("content", "负起点"))
                .put(JSONObject().put("from", 3.0).put("to", 2.0).put("content", "倒置"))
                .put(JSONObject().put("from", 1.0).put("to", 4.0).put("content", "   "))
                .put(JSONObject().put("from", 5.0).put("to", 8.0).put("content", "正常")),
        )

        val cues = BiliApiClient.parseSubtitleCues(root)

        assertEquals(1, cues.size)
        assertEquals("正常", cues[0].content)
        assertEquals(5_000L, cues[0].fromMs)
    }

    @Test
    fun `subtitle body request failure is not reported as an empty official track`() = runBlocking {
        val invalidTrack = BiliApiClient.SubtitleTrack(
            id = "invalid",
            lan = "zh",
            lanDoc = "中文",
            url = "not-a-valid-url",
        )
        assertTrue(runCatching { BiliApiClient.subtitleCues(invalidTrack, "") }.isFailure)
    }

    @Test
    fun `only an explicit empty body is an empty subtitle track`() {
        assertTrue(BiliApiClient.parseSubtitleCues(JSONObject().put("body", JSONArray())).isEmpty())
        for (root in listOf(JSONObject(), JSONObject().put("body", "invalid"),
            JSONObject().put("code", -403).put("body", JSONArray()),
            JSONObject().put("body", JSONArray().put(JSONObject().put("content", "missing times"))))) {
            assertTrue(runCatching { BiliApiClient.parseSubtitleCues(root) }.isFailure)
        }
    }
}
