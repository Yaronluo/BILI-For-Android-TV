package com.bili.tv.ui.screens

import com.bili.tv.model.SearchMediaItem
import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 番剧/影视搜索卡片回归测试：播放按钮右侧不再显示任何分集按钮/省略号，
 * 只保留「立即观看」一个主操作，方向键/焦点逻辑随之简化为单个可聚焦按钮。
 */
class SearchMediaActionTargetsTest {

    private fun video(id: String) = VideoItem(
        id = id,
        title = "视频 $id",
        subtitle = "",
        description = "",
        duration = "24:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = id,
    )

    private fun mediaItem(episodeIds: List<String>) = SearchMediaItem(
        video = video("main-video"),
        typeLabel = "番剧",
        areas = "",
        styles = "",
        releaseText = "",
        episodeCount = episodeIds.size,
        cast = "",
        score = 9.2,
        scoreUserCount = 1234L,
        episodes = episodeIds.map(::video),
    )

    @Test
    fun mediaCard_withManyEpisodes_onlyExposesImmediatePlay() {
        val targets = searchMediaActionTargets(mediaItem((1..12).map { "ep-$it" }))

        assertEquals("only the single primary action may remain", 1, targets.size)
        assertEquals("立即观看", targets[0].text)
        assertTrue("the play action must stay primary", targets[0].primary)
        assertEquals(
            "立即观看 must open the main media video",
            "main-video",
            targets[0].video?.id,
        )
    }

    @Test
    fun mediaCard_withFewOrNoEpisodes_onlyExposesImmediatePlay() {
        listOf(emptyList(), listOf("ep-1"), listOf("ep-1", "ep-2", "ep-3")).forEach { episodeIds ->
            val targets = searchMediaActionTargets(mediaItem(episodeIds))
            assertEquals("only one action for $episodeIds", 1, targets.size)
            assertEquals("立即观看", targets[0].text)
            assertNull("episode shortcuts must not be emitted", targets.getOrNull(1))
        }
    }

    @Test
    fun mediaCard_neverEmitsEllipsisOrEpisodeDurationButtons() {
        val targets = searchMediaActionTargets(mediaItem((1..9).map { "ep-$it" }))

        assertTrue("no ellipsis overflow entry", targets.none { it.text == "…" })
        assertTrue(
            "no per-episode duration buttons",
            targets.none { it.video != null && it.video?.id != "main-video" },
        )
    }
}
