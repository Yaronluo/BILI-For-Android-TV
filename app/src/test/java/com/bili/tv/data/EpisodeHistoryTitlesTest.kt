package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeHistoryTitlesTest {
    private fun video(cid: Long = 10) = VideoItem(
        id = "BVtest", title = "合集", subtitle = "UP主", description = "", duration = "",
        category = "", views = "", accentStart = 0, accentEnd = 0, videoUrl = "",
        bvid = "BVtest", cid = cid, watchedAt = 100,
    )

    @Test fun officialZeroAndSpecialTitlesDoNotUseListPosition() {
        assertEquals("0", BiliApiClient.pgcEpisodeIndexLabel(JSONObject().put("title", "0"), 0))
        assertEquals("", BiliApiClient.pgcEpisodeIndexLabel(JSONObject().put("title", "电影名称"), 0))
        assertEquals("第0话 · 相遇", BiliApiClient.pgcEpisodeLabel(
            JSONObject().put("title", "0").put("long_title", "相遇"), 0))
        assertEquals("第2集 · 重逢", BiliApiClient.pgcEpisodeLabel(
            JSONObject().put("index_show", "第2集").put("long_title", "重逢"), 0))
        assertEquals("SP · 番外", BiliApiClient.pgcEpisodeLabel(
            JSONObject().put("title", "SP").put("long_title", "番外"), 4))
    }

    @Test fun filmAndMissingTitlesNeverInventEpisodeNumbers() {
        assertEquals("电影名称", BiliApiClient.pgcEpisodeLabel(JSONObject().put("title", "电影名称"), 0))
        assertEquals("正片", BiliApiClient.pgcEpisodeLabel(JSONObject().put("long_title", "正片"), 0))
        assertEquals("", BiliApiClient.pgcEpisodeLabel(JSONObject(), 1))
    }

    @Test fun separateOfficialIndexKeepsDescriptiveTitleWithoutRepeatingNumericTitle() {
        assertEquals("第3集 · 相遇", BiliApiClient.pgcEpisodeLabel(
            JSONObject().put("index_show", "第3集").put("title", "相遇"), 0))
        assertEquals("第0话", BiliApiClient.pgcEpisodeLabel(
            JSONObject().put("index_show", "第0话").put("title", "0"), 0))
    }

    @Test fun cloudRefreshRetainsOnlyMatchingPartNamesInBothOrders() {
        val old = video().copy(partTitle = "败犬女主第3集", partNumber = 3)
        val same = video().copy(watchedAt = 200, progressSeconds = 42)
        for (merged in listOf(mergeFreshHistoryPage(listOf(old), listOf(same)),
            mergeFreshHistoryPageFrozen(listOf(old), listOf(same)))) {
            assertEquals("P3 · 败犬女主第3集", historyPartLabel(merged.single()))
            assertEquals(42L, merged.single().progressSeconds)
        }
        assertEquals("", mergeFreshHistoryPage(listOf(old), listOf(same.copy(cid = 20))).single().partTitle)
    }

    @Test fun playbackChangesPartWithoutDuplicatingHistoryOrKeepingOldName() {
        val old = video().copy(partTitle = "旧集", partNumber = 1)
        val next = video(20).copy(title = "合集 · 新集", archiveTitle = "合集", partTitle = "新集", partNumber = 2)
        val merged = mergePlaybackIntoHistory(listOf(old), next, 50_000, 100_000, false).single()
        assertEquals("合集", merged.title)
        assertEquals("P2 · 新集", historyPartLabel(merged))
        assertEquals("", mergePlaybackIntoHistory(listOf(old), video(20), 0, 0, false).single().partTitle)
    }

    @Test fun playlistKeepsPartNameSeparateFromAuthorAndArchiveTitle() {
        val data = JSONObject("""{"title":"合集","owner":{"name":"UP主"},"pages":[
            {"cid":10,"page":1,"part":"第一集"},{"cid":20,"page":2,"part":"第二集"}]}""")
        val part = BiliApiClient.archiveResolveFromData(data, "BVtest").playlist.last()
        assertEquals("合集", part.archiveTitle)
        assertEquals("第二集", part.partTitle)
        assertEquals(2, part.partNumber)
        assertEquals("UP主", part.subtitle)
    }
}
