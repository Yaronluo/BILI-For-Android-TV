package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHistorySyncTest {
    @Test
    fun historyRefresh_isDueOnlyAtTheCloudTtl() {
        assertTrue(
            shouldRefreshMineTab(
                lastCloudSyncAtMs = 0L,
                nowMs = 1_000L,
                intervalMs = 60_000L,
            ),
        )
        assertFalse(
            shouldRefreshMineTab(
                lastCloudSyncAtMs = 100_000L,
                nowMs = 159_999L,
                intervalMs = 60_000L,
            ),
        )
        assertTrue(
            shouldRefreshMineTab(
                lastCloudSyncAtMs = 100_000L,
                nowMs = 160_000L,
                intervalMs = 60_000L,
            ),
        )
    }

    @Test
    fun pgcEpisodesWithSameTitleCollapseToLatestEpisode() {
        val history = collapsePlaybackHistory(
            listOf(
                video(id = "ep12", title = "轻音少女 第二季", epId = 12, watchedAt = 100),
                video(id = "ep13", title = "轻音少女 第二季", epId = 13, watchedAt = 200),
            ),
        )

        assertEquals(1, history.size)
        assertEquals(13L, history.single().epId)
    }

    @Test
    fun pgcSeasonsWithSameTitleRemainSeparateWhenSeasonIdsAreKnown() {
        val history = collapsePlaybackHistory(
            listOf(
                video(
                    id = "ss1-ep13",
                    title = "同名番剧",
                    epId = 13,
                    seasonId = 1,
                    watchedAt = 200,
                ),
                video(
                    id = "ss2-ep4",
                    title = "同名番剧",
                    epId = 4,
                    seasonId = 2,
                    watchedAt = 100,
                ),
            ),
        )

        assertEquals(2, history.size)
        assertEquals(setOf(1L, 2L), history.map(VideoItem::seasonId).toSet())
    }

    @Test
    fun historyCursor_preservesBusinessAndAcceptsLegacyFormat() {
        val cursor = BiliApiClient.HistoryCursor(max = 10L, business = "pgc", viewAt = 20L)
        assertEquals(cursor, BiliApiClient.HistoryCursor.decode(cursor.encode()))
        assertEquals(
            BiliApiClient.HistoryCursor(max = 10L, viewAt = 20L),
            BiliApiClient.HistoryCursor.decode("10:20"),
        )
    }

    @Test
    fun newPgcEpisodeReplacesPreviousEpisodeInLocalHistory() {
        val current = video(
            id = "pgc-history:轻音少女 第二季",
            title = "轻音少女 第二季",
            subtitle = "第12话",
            epId = 12,
            historyKey = "pgc-title:轻音少女 第二季",
            watchedAt = 100,
        )
        val nextEpisode = video(
            id = "ss1173",
            title = "轻音少女 第二季 · 13 残暑慰问！",
            subtitle = "第13话",
            epId = 13,
            seasonId = 1173,
            watchedAt = 0,
        )

        val history = mergePlaybackIntoHistory(
            currentHistory = listOf(current),
            video = nextEpisode,
            positionMs = 75_000,
            durationMs = 1_400_000,
            finished = false,
            watchedAtSeconds = 200,
        )

        assertEquals(1, history.size)
        assertEquals(13L, history.single().epId)
        assertEquals("轻音少女 第二季", history.single().title)
        assertEquals("第13话", history.single().subtitle)
        assertEquals(75L, history.single().progressSeconds)
    }

    @Test
    fun serverPgcHistoryAndLocalEpisodeCollapseByNormalizedTitle() {
        val serverHistory = video(
            id = "pgc-history:轻音少女 第二季",
            title = "轻音少女 第二季",
            subtitle = "第13话",
            epId = 13,
            historyKey = "pgc-title:轻音少女 第二季",
            watchedAt = 200,
        )
        val localEpisode = video(
            id = "ss1173",
            title = "轻音少女 第二季 · 13 残暑慰问！",
            subtitle = "第13话",
            epId = 13,
            seasonId = 1173,
            watchedAt = 199,
        )

        val history = mergeFreshHistoryPage(
            currentHistory = listOf(localEpisode),
            freshPage = listOf(serverHistory),
        )

        assertEquals(1, history.size)
        assertEquals("pgc-history:轻音少女 第二季", history.single().id)
        assertEquals(13L, history.single().epId)
    }

    // ---------- 冻结保序（历史方案B）：播放已有条目原位更新，新条目只追加末尾 ----------

    @Test
    fun frozenRecordPlayback_existingIdentityUpdatesInPlace() {
        val current = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
            ugc(id = "C", bvid = "BV-C", watchedAt = 10),
        )

        val history = mergePlaybackIntoHistoryFrozen(
            currentHistory = current,
            video = ugc(id = "B", bvid = "BV-B", title = "B 新标题", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            watchedAtSeconds = 200,
        )

        assertEquals("[A,B,C] 播放 B 后条目顺序必须保持", listOf("A", "B", "C"), history.map { it.id })
        assertEquals("进度必须原位更新", 60L, history[1].progressSeconds)
        assertEquals("watchedAt 必须原位更新", 200L, history[1].watchedAt)
        assertEquals("原位更新必须合并新标题", "B 新标题", history[1].title)
        assertEquals("其它条目必须逐字保持", current[0], history[0])
        assertEquals("其它条目必须逐字保持", current[2], history[2])
    }

    @Test
    fun frozenRecordPlayback_newIdentityAppendsAtEnd() {
        val current = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
            ugc(id = "C", bvid = "BV-C", watchedAt = 10),
        )

        val history = mergePlaybackIntoHistoryFrozen(
            currentHistory = current,
            video = ugc(id = "D", bvid = "BV-D", watchedAt = 0),
            positionMs = 30_000,
            durationMs = 600_000,
            finished = false,
            watchedAtSeconds = 300,
        )

        assertEquals("新 identity 必须只追加到末尾", listOf("A", "B", "C", "D"), history.map { it.id })
        assertEquals(300L, history[3].watchedAt)
        assertEquals("已有条目索引不得改变", 0, history.indexOfFirst { it.id == "A" })
        assertEquals(1, history.indexOfFirst { it.id == "B" })
        assertEquals(2, history.indexOfFirst { it.id == "C" })
    }

    @Test
    fun frozenRecordPlayback_repeatedCheckpointsKeepOrder() {
        var history = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
            ugc(id = "C", bvid = "BV-C", watchedAt = 10),
        )

        history = mergePlaybackIntoHistoryFrozen(
            currentHistory = history,
            video = ugc(id = "A", bvid = "BV-A", watchedAt = 0),
            positionMs = 10_000,
            durationMs = 600_000,
            finished = false,
            watchedAtSeconds = 150,
        )
        history = mergePlaybackIntoHistoryFrozen(
            currentHistory = history,
            video = ugc(id = "B", bvid = "BV-B", watchedAt = 0),
            positionMs = 20_000,
            durationMs = 600_000,
            finished = false,
            watchedAtSeconds = 200,
        )
        history = mergePlaybackIntoHistoryFrozen(
            currentHistory = history,
            video = ugc(id = "A", bvid = "BV-A", watchedAt = 0),
            positionMs = 30_000,
            durationMs = 600_000,
            finished = false,
            watchedAtSeconds = 250,
        )

        assertEquals("多个 checkpoint 后顺序仍必须保持", listOf("A", "B", "C"), history.map { it.id })
        assertEquals("A 的 watchedAt 必须原位更新", 250L, history[0].watchedAt)
        assertEquals("B 的 watchedAt 必须原位更新", 200L, history[1].watchedAt)
    }

    @Test
    fun frozenFreshMerge_preservesOrderAndAppendsNewIdentitiesInFreshOrderDeduped() {
        val current = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
            ugc(id = "C", bvid = "BV-C", watchedAt = 10),
        )
        // fresh 中先出现 B 的新服务端记录，然后是全新 X，再是 B 的重复项，最后是全新 Y。
        val fresh = listOf(
            ugc(id = "B", bvid = "BV-B", title = "B 服务端标题", watchedAt = 300),
            ugc(id = "X", bvid = "BV-X", watchedAt = 200),
            ugc(id = "B", bvid = "BV-B", title = "B 重复项", watchedAt = 310),
            ugc(id = "Y", bvid = "BV-Y", watchedAt = 150),
        )

        val history = mergeFreshHistoryPageFrozen(current, fresh)

        assertEquals(
            "已有条目保序原位更新，全新条目按 fresh 顺序去重后追加末尾",
            listOf("A", "B", "C", "X", "Y"),
            history.map { it.id },
        )
        assertEquals("B 必须原位更新为 fresh 的最新记录", "B 重复项", history[1].title)
        assertEquals(310L, history[1].watchedAt)
        assertEquals("fresh 中的重复 identity 不得追加第二份", 1, history.count { it.id == "B" })
        assertEquals("X 在 Y 之前（fresh 顺序）", 3, history.indexOfFirst { it.id == "X" })
        assertEquals(4, history.indexOfFirst { it.id == "Y" })
    }

    @Test
    fun frozenFreshMerge_freshOlderThanExistingKeepsExistingEntryInPlace() {
        val current = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
        )
        // 本地刚播放过 B（watchedAt 已是最新），服务端刷新记录更旧，必须保留本地数据、原位不动。
        val fresh = listOf(ugc(id = "B", bvid = "BV-B", title = "旧记录", watchedAt = 40))

        val history = mergeFreshHistoryPageFrozen(current, fresh)

        assertEquals(listOf("A", "B"), history.map { it.id })
        assertEquals("更旧的 fresh 记录不得覆盖本地播放进度", 50L, history[1].watchedAt)
        assertEquals("B 原标题必须保留", "B", history[1].title)
    }

    @Test
    fun frozenFreshMerge_emptyFreshKeepsListUnchanged() {
        val current = listOf(
            ugc(id = "A", bvid = "BV-A", watchedAt = 100),
            ugc(id = "B", bvid = "BV-B", watchedAt = 50),
        )

        val history = mergeFreshHistoryPageFrozen(current, emptyList())

        assertEquals("空 fresh 页必须原样返回", current, history)
    }

    @Test
    fun ordinaryVideosWithSameTitleRemainSeparate() {
        val history = collapsePlaybackHistory(
            listOf(
                video(id = "BV1", title = "同名投稿", bvid = "BV1", isPgc = false, watchedAt = 200),
                video(id = "BV2", title = "同名投稿", bvid = "BV2", isPgc = false, watchedAt = 100),
            ),
        )

        assertEquals(2, history.size)
    }

    @Test
    fun multipartPlayback_keepsOnlyLatestPartInOrdinaryAndFrozenHistory() {
        val first = ugc("BV-p1", "BV", watchedAt = 100).copy(cid = 11, durationSeconds = 1_440)
        val second = ugc("BV-p2", "BV", title = "合集 · 第二集", watchedAt = 0)
            .copy(cid = 22, durationSeconds = 600)
        for (frozen in listOf(false, true)) {
            val history = if (frozen) {
                mergePlaybackIntoHistoryFrozen(listOf(first), second, 30_000, 600_000, false, 200)
            } else {
                mergePlaybackIntoHistory(listOf(first), second, 30_000, 600_000, false, 200)
            }
            assertEquals(1, history.size)
            assertEquals(22L, history.single().cid)
            assertEquals("合集 · 第二集", history.single().title)
            assertEquals(30L, history.single().progressSeconds)
            assertEquals(600L, history.single().durationSeconds)
        }
    }

    @Test
    fun multipartCloudRefresh_removesOldPartDuplicatesAndKeepsNewestRecord() {
        val first = ugc("BV-p1", "BV", watchedAt = 100).copy(cid = 11)
        val second = ugc("BV-p2", "BV", watchedAt = 300).copy(cid = 22)
        val other = ugc("other", "BV-other", watchedAt = 200)
        val staleCloud = first.copy(id = "BV", watchedAt = 250)
        val current = listOf(other, first, second)
        for (frozen in listOf(false, true)) {
            val history = if (frozen) mergeFreshHistoryPageFrozen(current, listOf(staleCloud))
                else mergeFreshHistoryPage(current, listOf(staleCloud))
            assertEquals(2, history.size)
            assertEquals(22L, history.single { it.bvid == "BV" }.cid)
            if (frozen) assertEquals("other", history.first().id)
        }
        assertEquals(2, collapsePlaybackHistory(current).size)
        assertEquals(22L, collapsePlaybackHistory(current).first().cid)
    }

    @Test
    fun multipartPlayback_frozenHistoryRemovesDuplicatesWithoutMovingOtherCards() {
        val first = ugc("BV-p1", "BV", watchedAt = 100).copy(cid = 11)
        val second = first.copy(id = "BV-p2", cid = 22, watchedAt = 200)
        val other = ugc("other", "BV-other", watchedAt = 150)
        val history = mergePlaybackIntoHistoryFrozen(
            listOf(other, first, second), second.copy(cid = 33), 10_000, 600_000, false, 300,
        )
        assertEquals(2, history.size)
        assertEquals(other, history.first())
        assertEquals(33L, history.last().cid)
    }

    @Test
    fun multipartArchives_matchByAidWhenBvidIsMissing() {
        val first = ugc("av1-p1", "", watchedAt = 100).copy(aid = 1, cid = 11)
        val second = first.copy(id = "av1-p2", cid = 22, watchedAt = 200)
        val other = second.copy(id = "av2", aid = 2, watchedAt = 150)
        val history = collapsePlaybackHistory(listOf(first, second, other))
        assertEquals(listOf(second, other), history)
    }

    private fun ugc(
        id: String,
        bvid: String,
        title: String = id,
        watchedAt: Long,
    ) = VideoItem(
        id = id,
        title = title,
        subtitle = "",
        description = "",
        duration = "24:00",
        category = "观看历史",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = bvid,
        isPgc = false,
        watchedAt = watchedAt,
        durationSeconds = 1_440,
    )

    private fun video(
        id: String,
        title: String,
        subtitle: String = "",
        bvid: String = "",
        epId: Long = 0L,
        seasonId: Long = 0L,
        historyKey: String = "",
        isPgc: Boolean = true,
        watchedAt: Long,
    ) = VideoItem(
        id = id,
        title = title,
        subtitle = subtitle,
        description = "",
        duration = "24:00",
        category = "观看历史",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = bvid,
        epId = epId,
        seasonId = seasonId,
        historyKey = historyKey,
        isPgc = isPgc,
        watchedAt = watchedAt,
        durationSeconds = 1_440,
    )
}
