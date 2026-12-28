package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PgcSeriesStatsTest {
    @Test fun seasonStatsAcceptPluralAndSingularFieldsAndKeepUnknownDistinctFromZero() {
        assertEquals("346.5万", BiliApiClient.pgcDanmakuText(JSONObject("""{"danmakus":3464705}""")))
        assertEquals("58", BiliApiClient.pgcDanmakuText(JSONObject("""{"danmaku":58}""")))
        assertEquals("0", BiliApiClient.pgcDanmakuText(JSONObject("""{"danmakus":0}""")))
        assertEquals("", BiliApiClient.pgcDanmakuText(JSONObject("""{"views":8000}""")))
        assertEquals("", BiliApiClient.pgcDanmakuText(null))
    }

    @Test fun seriesCardsCarryPerSeasonDanmakuAndDoNotFabricateAbsentStatistics() {
        val video = VideoItem("ss1", "test", "", "", "", "", "", 0, 0, "", isPgc = true)
        val result = JSONObject("""{"seasons":[
            {"season_id":1,"stat":{"danmakus":82}},
            {"season_id":2,"stat":{"danmaku":96}},
            {"season_id":3,"stat":{"views":1000}}
        ]}""")
        assertEquals(listOf("82", "96", ""), BiliApiClient.pgcSeriesFromResult(video, result).map { it.danmaku })
    }
}
