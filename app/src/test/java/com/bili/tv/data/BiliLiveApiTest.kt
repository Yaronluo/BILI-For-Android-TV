package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliLiveApiTest {
    @Test
    fun `live recommendation maps real room metadata`() {
        val rooms = (1..12).joinToString(",") { index ->
            """{
                "roomid":$index,
                "uid":${1000 + index},
                "title":"直播 $index",
                "uname":"主播 $index",
                "cover":"https://i0.hdslb.com/live/$index.jpg",
                "online":${index * 100},
                "area_v2_parent_name":"网游",
                "area_v2_name":"主机游戏",
                "watched_show":{"text_small":"${index}千"}
            }""".trimIndent()
        }
        val page = BiliApiClient.decodeLiveRoomPage(
            """{"code":0,"data":{"recommend_room_list":[$rooms]}}""",
            requestedPage = 2,
        )

        assertEquals(12, page.items.size)
        assertEquals(2, page.page)
        assertTrue(page.hasMore)
        assertEquals("live:1", page.items.first().id)
        assertEquals(1L, page.items.first().liveRoomId)
        assertEquals("直播", page.items.first().duration)
        assertEquals("主播 1", page.items.first().subtitle)
        assertEquals("网游 · 主机游戏", page.items.first().publishedText)
    }

    @Test
    fun `live area page reads list count and user cover`() {
        val page = BiliApiClient.decodeLiveRoomPage(
            """{
                "code":0,
                "data":{"count":25,"list":[{
                    "roomid":88,"uid":99,"title":"分区直播","uname":"分区主播",
                    "user_cover":"https://i0.hdslb.com/area.jpg","online":1234,
                    "area_v2_parent_name":"单机游戏","area_v2_name":"主机游戏"
                }]}
            }""".trimIndent(),
            requestedPage = 2,
        )

        assertEquals(1, page.items.size)
        assertEquals("https://i0.hdslb.com/area.jpg", page.items.single().coverUrl)
        assertEquals("单机游戏 · 主机游戏", page.items.single().publishedText)
        assertTrue(page.hasMore)
    }

    @Test
    fun `followed live page maps its room cover and compact viewer text`() {
        val page = BiliApiClient.decodeLiveRoomPage(
            """{
                "code":0,
                "data":{"total_page":1,"list":[{
                    "roomid":66,"uid":77,"title":"关注直播","uname":"关注主播","live_status":1,
                    "face":"https://i0.hdslb.com/face.jpg",
                    "room_cover":"https://i0.hdslb.com/follow.jpg","text_small":"1.2万",
                    "area_name":"主机游戏"
                }]}
            }""".trimIndent(),
            requestedPage = 1,
            liveOnly = true,
        )

        assertEquals(66L, page.items.single().liveRoomId)
        assertEquals("关注主播", page.items.single().subtitle)
        assertEquals("https://i0.hdslb.com/follow.jpg", page.items.single().coverUrl)
        assertEquals("1.2万", page.items.single().views)
        assertEquals("主机游戏", page.items.single().publishedText)
        assertFalse(page.hasMore)
    }

    @Test
    fun `followed live page falls back to outer fields around room info`() {
        val page = BiliApiClient.decodeLiveRoomPage(
            """{
                "code":0,
                "data":{"totalPage":1,"list":[{
                    "room_info":{
                        "room_id":66,"title":"关注直播","live_status":1,
                        "area_name":"赛事"
                    },
                    "uid":77,"uname":"关注主播",
                    "room_cover":"https://i0.hdslb.com/outer-follow.jpg",
                    "text_small":"2.4万"
                }]}
            }""".trimIndent(),
            requestedPage = 1,
            liveOnly = true,
        )

        assertEquals(1, page.items.size)
        assertEquals("https://i0.hdslb.com/outer-follow.jpg", page.items.single().coverUrl)
        assertEquals("2.4万", page.items.single().views)
        assertEquals("关注主播", page.items.single().subtitle)
        assertEquals(77L, page.items.single().authorId)
    }

    @Test
    fun `live room details fill missing cover and viewer count`() {
        val room = VideoItem(
            id = "live:66",
            title = "关注直播",
            subtitle = "关注主播",
            description = "赛事",
            duration = "直播",
            category = "赛事",
            views = "0",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
            liveRoomId = 66L,
        )

        val merged = BiliApiClient.mergeLiveRoomDetails(
            room,
            """{
                "code":0,
                "data":{
                    "user_cover":"https://i0.hdslb.com/details.jpg",
                    "online":2400,
                    "watched_show":{"text_small":"2.4万"}
                }
            }""".trimIndent(),
        )

        assertEquals("https://i0.hdslb.com/details.jpg", merged.coverUrl)
        assertEquals("2.4万", merged.views)
    }

    @Test
    fun `followed live page excludes offline accounts`() {
        val page = BiliApiClient.decodeLiveRoomPage(
            """{"code":0,"data":{"total_page":1,"list":[
                {"roomid":1,"title":"未开播","uname":"主播甲","live_status":0},
                {"roomid":2,"title":"正在直播","uname":"主播乙","live_status":1}
            ]}}""",
            requestedPage = 1,
            liveOnly = true,
        )

        assertEquals(listOf(2L), page.items.map(VideoItem::liveRoomId))
    }

    @Test
    fun `live playback prefers avc hls and keeps cdn backups`() {
        val source = BiliApiClient.decodeLivePlaySource(
            body = """{
                "code":0,
                "data":{
                    "live_status":1,
                    "playurl_info":{"playurl":{"stream":[
                        {"protocol_name":"http_stream","format":[
                            {"format_name":"flv","codec":[
                                {"codec_name":"avc","current_qn":400,"accept_qn":[10000,400,250],
                                 "base_url":"/live/test.flv?","url_info":[{"host":"https://flv.example.com","extra":"token=flv"}]}
                            ]}
                        ]},
                        {"protocol_name":"http_hls","format":[
                            {"format_name":"fmp4","codec":[
                                {"codec_name":"avc","current_qn":400,"accept_qn":[10000,400,250],
                                 "base_url":"/live/index.m3u8?","url_info":[
                                    {"host":"https://hls-a.example.com","extra":"token=a"},
                                    {"host":"https://hls-b.example.com","extra":"token=b"}
                                 ]}
                            ]}
                        ]}
                    ]}}
                }
            }""".trimIndent(),
            requestedQuality = 400,
        )

        assertEquals("https://hls-a.example.com/live/index.m3u8?token=a", source.url)
        assertEquals("application/x-mpegURL", source.videoMimeType)
        assertEquals(400, source.quality.id)
        assertEquals("蓝光", source.quality.label)
        assertTrue(source.videoBackupUrls.any { it.contains("hls-b.example.com") })
        assertTrue(source.videoBackupUrls.any { it.contains("flv.example.com") })
        assertFalse(source.videoBackupUrls.contains(source.url))
        assertEquals("application/x-mpegURL", source.videoRoutes.first().mimeType)
        assertEquals("video/x-flv", source.videoRoutes.single { it.url.contains("flv.example.com") }.mimeType)
        assertEquals(400, source.videoRoutes.single { it.url.contains("flv.example.com") }.quality.id)
    }

    @Test
    fun `ended live room reports a dedicated playback error`() {
        val error = runCatching {
            BiliApiClient.decodeLivePlaySource(
                body = """{"code":0,"data":{"live_status":0}}""",
                requestedQuality = 10000,
            )
        }.exceptionOrNull()

        assertTrue(error is BiliApiException)
        assertEquals("当前直播已经结束", error?.message)
    }

    @Test
    fun `live room uses live page referer`() {
        val room = VideoItem(
            id = "live:123",
            title = "测试直播",
            subtitle = "主播",
            description = "",
            duration = "直播",
            category = "直播",
            views = "1万",
            accentStart = 0L,
            accentEnd = 0L,
            videoUrl = "",
            liveRoomId = 123L,
        )

        assertEquals("https://live.bilibili.com/123", BiliApiClient.playbackReferer(room))
    }
}
