package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class MineCardPresentationTest {
    @Test
    fun unknownProgressIsNotPresentedAsUnwatchedOrZeroTime() {
        assertEquals("观看进度待同步", followedBangumiProgressText(video()))
        assertEquals("看到第5话", followedBangumiProgressText(video(watchedEpisodeLabel = "第5话")))
        assertEquals("尚未观看", followedBangumiProgressText(video().copy(watchProgressResolved = true)))
    }
    @Test
    fun followedBangumiProgress_showsEpisodeAndPlaybackPosition() {
        val video = video(
            watchedEpisodeLabel = "第5话",
            progressSeconds = 123L,
        )

        assertEquals("看到第5话 · 02:03", followedBangumiProgressText(video))
    }

    @Test
    fun followedBangumiProgress_canExtractEpisodeFromLegacySubtitle() {
        val video = video(
            subtitle = "看到第3集 · 更新至第8集",
            progressSeconds = 3_661L,
        )

        assertEquals("看到第3话 · 1:01:01", followedBangumiProgressText(video))
    }

    @Test
    fun followedBangumiEpisodeCount_prefersAuthoritativeSeasonCount() {
        assertEquals(
            "全12话",
            followedBangumiEpisodeCountText(video(episodeCount = 12, duration = "第8话")),
        )
        assertEquals(
            "全24话",
            followedBangumiEpisodeCountText(video(duration = "全24集")),
        )
    }

    private fun video(
        subtitle: String = "",
        duration: String = "剧集",
        progressSeconds: Long = 0L,
        episodeCount: Int = 0,
        watchedEpisodeLabel: String = "",
    ) = VideoItem(
        id = "ss1",
        title = "番剧",
        subtitle = subtitle,
        description = "",
        duration = duration,
        category = "番剧",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        seasonId = 1L,
        isPgc = true,
        progressSeconds = progressSeconds,
        episodeCount = episodeCount,
        watchedEpisodeLabel = watchedEpisodeLabel,
    )
}
