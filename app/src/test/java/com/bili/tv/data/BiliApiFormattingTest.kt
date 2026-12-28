package com.bili.tv.data

import com.bili.tv.ui.components.LoadMoreRequestGate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliApiFormattingTest {
    @Test
    fun minuteSecondDuration_isNormalized() {
        assertEquals("04:05", BiliApiClient.parseDuration("4:5"))
    }

    @Test
    fun longMinuteDuration_isConvertedToHours() {
        assertEquals("4:05:08", BiliApiClient.parseDuration("245:8"))
    }

    @Test
    fun numericDuration_isFormatted() {
        assertEquals("01:05", BiliApiClient.parseDuration(65))
    }

    @Test
    fun nonDurationText_isPreserved() {
        assertEquals("直播", BiliApiClient.parseDuration("直播"))
    }

    @Test
    fun decimalAndHexHtmlEntities_areDecoded() {
        assertEquals(
            "标题😱💰&",
            BiliApiClient.cleanText("标题&#128561;&#x1F4B0;&amp;"),
        )
    }

    @Test
    fun requestedPlaybackQuality_isSelectedWhenAvailable() {
        assertEquals(
            64,
            BiliApiClient.selectPlaybackQualityId(
                availableQualityIds = listOf(80, 64, 32, 16),
                requestedQuality = 64,
                advertisedQuality = 80,
            ),
        )
    }

    @Test
    fun unavailablePlaybackQuality_fallsBackBelowRequestedLimit() {
        assertEquals(
            64,
            BiliApiClient.selectPlaybackQualityId(
                availableQualityIds = listOf(80, 64, 32, 16),
                requestedQuality = 74,
                advertisedQuality = 80,
            ),
        )
    }

    @Test
    fun requestedQualityBelowAllStreams_usesLowestAvailableStream() {
        assertEquals(
            16,
            BiliApiClient.selectPlaybackQualityId(
                availableQualityIds = listOf(80, 64, 32, 16),
                requestedQuality = 6,
                advertisedQuality = 80,
            ),
        )
    }

    @Test
    fun highestPlaybackQuality_usesHighestAvailableStream() {
        assertEquals(
            80,
            BiliApiClient.selectPlaybackQualityId(
                availableQualityIds = listOf(80, 64, 32, 16),
                requestedQuality = 127,
                advertisedQuality = 80,
            ),
        )
    }

    @Test
    fun qualityFallback_usesTheNextStandardStep() {
        assertEquals(
            120,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 127,
                availableQualityIds = listOf(127, 120, 116, 112, 80, 64),
            ),
        )
        assertEquals(
            116,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 120,
                availableQualityIds = listOf(120, 116, 112, 80),
            ),
        )
        assertEquals(
            112,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 116,
                availableQualityIds = listOf(116, 112, 80),
            ),
        )
    }

    @Test
    fun qualityFallback_skipsMissingIntermediateStepsButNeverJumpsByNumericCeiling() {
        assertEquals(
            116,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 127,
                availableQualityIds = listOf(127, 116, 80),
            ),
        )
        assertEquals(
            80,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 116,
                availableQualityIds = listOf(116, 80),
            ),
        )
    }

    @Test
    fun qualityFallback_treatsHdrAsLowerThanDolbyBeforeStandardQuality() {
        assertEquals(
            125,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 126,
                availableQualityIds = listOf(126, 125, 120),
            ),
        )
        assertEquals(
            120,
            BiliApiClient.nextLowerPlaybackQualityId(
                currentQualityId = 125,
                availableQualityIds = listOf(125, 120),
            ),
        )
    }

    @Test
    fun repeatedLoadMoreRequests_areCoalescedUntilCompletion() {
        val gate = LoadMoreRequestGate()

        assertTrue(gate.tryRequest(canLoad = true))
        assertFalse(gate.tryRequest(canLoad = true))
        assertTrue(gate.isPendingForTest())

        gate.complete()

        assertFalse(gate.isPendingForTest())
        assertTrue(gate.tryRequest(canLoad = true))
    }

    @Test
    fun cancelledLoadMoreRequest_canBeReset() {
        val gate = LoadMoreRequestGate()

        assertTrue(gate.tryRequest(canLoad = true))
        gate.reset()

        assertTrue(gate.tryRequest(canLoad = true))
    }

    @Test
    fun pgcFollowingState_acceptsNumericBooleanAndStringValues() {
        assertTrue(BiliApiClient.pgcFollowingFromUserStatus(JSONObject("""{"follow":1}""")))
        assertTrue(BiliApiClient.pgcFollowingFromUserStatus(JSONObject("""{"follow":true}""")))
        assertTrue(BiliApiClient.pgcFollowingFromUserStatus(JSONObject("""{"follow":"1"}""")))
    }

    @Test
    fun pgcFollowingState_defaultsToFalse() {
        assertFalse(BiliApiClient.pgcFollowingFromUserStatus(JSONObject("""{"follow":0}""")))
        assertFalse(BiliApiClient.pgcFollowingFromUserStatus(JSONObject()))
        assertFalse(BiliApiClient.pgcFollowingFromUserStatus(null))
    }

    @Test
    fun pgcIndexSubtitle_readsOfficialSubTitleAndCompatibilitySpellings() {
        assertEquals(
            "羁绊连结，传承信念",
            BiliApiClient.pgcOfficialSubtitle(JSONObject().put("share_sub_title", "羁绊连结，传承信念")),
        )
        assertEquals(
            "兼容字段",
            BiliApiClient.pgcOfficialSubtitle(JSONObject().put("subTitle", "兼容字段")),
        )
        assertEquals(
            "旧字段",
            BiliApiClient.pgcOfficialSubtitle(JSONObject().put("sub_title", "旧字段")),
        )
    }

    @Test
    fun pgcIndexSubtitle_doesNotFallbackToSeasonTypeWhenOfficialTextIsMissing() {
        assertEquals(
            "",
            BiliApiClient.pgcOfficialSubtitle(JSONObject().put("season_type", 1)),
        )
    }

    @Test
    fun pgcEpisodeRequiresVip_readsBadgeAndRightsFlagsWithoutMarkingOtherBadges() {
        assertTrue(BiliApiClient.pgcEpisodeRequiresVip(JSONObject().put("badge", "会员")))
        assertTrue(
            BiliApiClient.pgcEpisodeRequiresVip(
                JSONObject().put(
                    "badge_info",
                    JSONObject().put("text", "大会员"),
                ),
            ),
        )
        assertTrue(
            BiliApiClient.pgcEpisodeRequiresVip(
                JSONObject().put("rights", JSONObject().put("only_vip", "1")),
            ),
        )
        assertFalse(BiliApiClient.pgcEpisodeRequiresVip(JSONObject().put("badge", "独家")))
        assertFalse(BiliApiClient.pgcEpisodeRequiresVip(JSONObject()))
    }

    @Test
    fun dynamicPortalCreators_followOfficialOrderAndObjectShape() {
        val data = JSONObject(
            """{"up_list":{"items":[
                {"mid":22,"uname":"第二位","face":"//i0.hdslb.com/2.jpg","has_update":1},
                {"mid":11,"uname":"第一位","face":"//i0.hdslb.com/1.jpg","has_update":0}
            ],"has_more":true}}""",
        )

        val creators = BiliApiClient.dynamicUpItemsFromPortal(data)

        assertEquals(listOf(22L, 11L), creators.map { it.mid })
        assertTrue(creators.first().hasUpdate)
        assertFalse(creators.last().hasUpdate)
    }

    @Test
    fun officialVideoDynamic_filtersOutNonVideoItems() {
        val videoDynamic = JSONObject(
            """{
                "id_str":"1001","type":"DYNAMIC_TYPE_AV","visible":true,
                "modules":{
                    "module_author":{"mid":7,"name":"测试UP","face":"//i0.hdslb.com/a.jpg","pub_time":"1小时前"},
                    "module_dynamic":{"major":{"type":"MAJOR_TYPE_ARCHIVE","archive":{
                        "aid":"123","bvid":"BV1TEST","title":"视频标题","desc":"视频简介",
                        "cover":"//i0.hdslb.com/c.jpg","duration_text":"03:20",
                        "jump_url":"//www.bilibili.com/video/BV1TEST","stat":{"play":"1万","danmaku":"20"}
                    }}},
                    "module_stat":{"like":{"count":"8"}}
                }
            }""",
        )
        val textDynamic = JSONObject(
            """{
                "id_str":"1002","type":"DYNAMIC_TYPE_WORD","visible":true,
                "modules":{
                    "module_author":{"mid":8,"name":"文字UP","pub_time":"刚刚"},
                    "module_dynamic":{"desc":{"text":"这是一条纯文字动态"}}
                }
            }""",
        )

        val video = BiliApiClient.dynamicFeedItemFromJson(videoDynamic)
        val text = BiliApiClient.dynamicFeedItemFromJson(textDynamic)

        assertNotNull(video)
        assertEquals("BV1TEST", video?.playableVideo?.bvid)
        assertEquals("视频动态", video?.typeLabel)
        assertNull(text)
    }

    @Test
    fun followedCreator_includesSignature() {
        val creator = BiliApiClient.followedCreatorFromJson(
            JSONObject("""{"mid":42,"uname":"UP主","face":"//i0.hdslb.com/a.jpg","sign":"个人签名"}"""),
        )

        assertEquals(42L, creator?.mid)
        assertEquals("个人签名", creator?.signature)
    }
}
