package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情选集方案一回归测试：不加区间栏、不改变布局，保留现有横向选集。详情完整 episodes 与
 * resumeVideo 确定后，选集 LazyRow 无动画定位到目标索引，firstShelfFocus 挂到目标集而非第一集
 * （因此从顶部向下进入选集时聚焦目标集）；无记录仍第一集。目标索引选择为纯函数
 * [detailEpisodeTargetIndex]：优先稳定 epId，必要时退回 id，目标缺失回 0，空列表安全。
 */
class DetailEpisodeFocusTest {

    private fun episode(id: String, epId: Long, title: String = "第${epId}话") = VideoItem(
        id = id,
        title = title,
        subtitle = title,
        description = "",
        duration = "24:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = "",
        epId = epId,
        seasonId = 1173,
        isPgc = true,
        watchedAt = 0L,
        durationSeconds = 1_440,
    )

    @Test
    fun detailEpisodeTargetIndex_prefersStableEpId() {
        val episodes = listOf(episode("e1", epId = 5), episode("e2", epId = 7), episode("e3", epId = 9))

        assertEquals(
            "resume 集的稳定 epId 必须命中对应索引",
            1,
            detailEpisodeTargetIndex(episodes, resumeVideo = episode("e2", epId = 7)),
        )
    }

    @Test
    fun detailEpisodeTargetIndex_fallsBackToIdWhenEpIdDoesNotMatch() {
        val episodes = listOf(episode("e1", epId = 5), episode("e2", epId = 7))
        // resume 记录来自旧数据：epId 不再匹配任何集，但 id 匹配。
        val staleResume = episode("e2", epId = 99)
        assertEquals(
            "epId 失配时必须退回 id 匹配",
            1,
            detailEpisodeTargetIndex(episodes, resumeVideo = staleResume),
        )
        // resume 记录本身没有稳定 epId（epId == 0），必须按 id 匹配。
        val zeroEpResume = episode("e2", epId = 0)
        assertEquals(
            "epId == 0 的 resume 必须按 id 匹配",
            1,
            detailEpisodeTargetIndex(episodes, resumeVideo = zeroEpResume),
        )
    }

    @Test
    fun detailEpisodeTargetIndex_missingTargetReturnsZero() {
        val episodes = listOf(episode("e1", epId = 5), episode("e2", epId = 7))

        assertEquals(
            "目标缺失必须回到第一集",
            0,
            detailEpisodeTargetIndex(episodes, resumeVideo = episode("missing", epId = 42)),
        )
    }

    @Test
    fun detailEpisodeTargetIndex_emptyListIsSafe() {
        assertEquals(0, detailEpisodeTargetIndex(emptyList(), resumeVideo = episode("e1", epId = 5)))
        assertEquals(0, detailEpisodeTargetIndex(emptyList(), resumeVideo = null))
    }

    @Test
    fun detailEpisodeTargetIndex_noResumeRecordTargetsFirstEpisode() {
        val episodes = listOf(episode("e1", epId = 5), episode("e2", epId = 7))

        assertEquals(
            "无记录仍第一集",
            0,
            detailEpisodeTargetIndex(episodes, resumeVideo = null),
        )
    }

    @Test
    fun detailResume_serverEpisodeOverridesDifferentTvLocalEpisode() {
        val episodes = (1L..10L).map { episode("e$it", epId = it) }

        val selection = selectDetailResume(
            episodes = episodes,
            localResumeVideo = episodes[9],
            localResumePositionMs = 600_000L,
            serverResumeEpId = 7L,
            serverResumePositionMs = 240_000L,
            fallbackVideo = episodes.first(),
        )

        assertEquals("其它设备的云端集数必须覆盖电视本地旧集数", 7L, selection.video.epId)
        assertEquals(240_000L, selection.positionMs)
    }

    @Test
    fun detailResume_sameEpisodeUsesServerPositionEvenWhenItMovesBackward() {
        val episodes = listOf(episode("e7", epId = 7L))

        val selection = selectDetailResume(
            episodes = episodes,
            localResumeVideo = episodes.single(),
            localResumePositionMs = 360_000L,
            serverResumeEpId = 7L,
            serverResumePositionMs = 240_000L,
            fallbackVideo = episodes.single(),
        )

        assertEquals(7L, selection.video.epId)
        assertEquals("手机回拉后的云端进度必须覆盖电视本地较后进度", 240_000L, selection.positionMs)
    }

    @Test
    fun detailResume_localEpisodeRemainsFallbackWithoutServerProgress() {
        val episodes = listOf(episode("e1", epId = 1L), episode("e10", epId = 10L))

        val selection = selectDetailResume(
            episodes = episodes,
            localResumeVideo = episodes[1],
            localResumePositionMs = 180_000L,
            serverResumeEpId = 0L,
            serverResumePositionMs = 0L,
            fallbackVideo = episodes.first(),
        )

        assertEquals(10L, selection.video.epId)
        assertEquals(180_000L, selection.positionMs)
    }

    /**
     * 结构断言：选集 LazyRow 无动画定位到目标索引，firstShelfFocus 挂到目标集而非第一集，
     * 且不改变布局（不加区间栏、保留现有横向选集）。
     */
    @Test
    fun episodesShelf_positionsToTargetWithoutAnimation_andFocusesTargetEpisode() {
        val source = sourceFile().readText()

        assertTrue(
            "详情必须解析选集目标索引",
            source.contains("detailEpisodeTargetIndex(episodes, resumeVideo)"),
        )
        assertTrue(
            "详情续播集数必须通过云端优先选择器解析",
            source.contains("selectDetailResume("),
        )
        assertTrue(
            "选集 shelf 必须传入自己的 LazyRow state",
            source.contains("listState = episodeListState"),
        )
        assertTrue(
            "firstShelfFocus 必须挂到目标集而非第一集",
            source.contains("episodes.getOrNull(episodeTargetIndex)"),
        )
        // 无动画定位：使用 scrollToItem 而非 animateScrollToItem。键必须含 video.id /
        // episodeListState（及 episodes.size）：切换两个目标索引相同的详情时，新视频的
        // episodeListState 也必须重新执行定位，而不是因索引未变而跳过。
        val effectStart = source.indexOf("LaunchedEffect(video.id, episodeListState, episodeTargetIndex, episodes.size)")
        assertTrue("选集定位 effect 必须存在且键含视频身份", effectStart >= 0)
        assertFalse(
            "选集定位 effect 键不得只剩目标索引（同索引详情切换会跳过新 LazyListState 定位）",
            source.contains("LaunchedEffect(episodeTargetIndex)"),
        )
        val effectRegion = braceRegion(source, source.indexOf('{', effectStart))
        assertTrue(
            "选集必须无动画定位到目标索引",
            effectRegion.contains("episodeListState.scrollToItem(episodeTargetIndex)"),
        )
        assertFalse(
            "选集定位不得使用动画滚动",
            effectRegion.contains("animateScrollToItem"),
        )
        // 不加区间栏：不得出现分集区间/分页结构。
        assertFalse(
            "不得引入 20 集分区区间栏",
            source.contains("interval") || source.contains("分区"),
        )
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/DetailScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/DetailScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/DetailScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/DetailScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Cannot locate DetailScreen.kt from " +
                    System.getProperty("user.dir"),
            )
    }

    /** Returns the brace-balanced region starting at [openBraceIndex] (inclusive). */
    private fun braceRegion(source: String, openBraceIndex: Int): String {
        var depth = 0
        var i = openBraceIndex
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(openBraceIndex, i + 1)
                }
                '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\') i++
                        i++
                    }
                }
            }
            i++
        }
        error("unbalanced braces in DetailScreen.kt")
    }
}
