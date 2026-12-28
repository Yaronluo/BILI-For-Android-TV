package com.bili.tv.ui.screens

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DashboardRecommendationsTest {
    private val day = System.currentTimeMillis() / 86_400_000
    private fun card(id: Int, type: Int = 1, vararg tags: String) = VideoItem(
        "ss$id", "作品$id", "", "", "", "", "", 0, 0, "", seasonId = id.toLong(), seasonType = type,
        seasonLandscapeCoverUrl = "official-$id", genreTags = tags.toList(),
        progressSeconds = 300, durationSeconds = 1000, watchedAt = day * 86_400,
    )
    private fun select(pool: List<VideoItem>, history: List<VideoItem> = emptyList(), followed: List<VideoItem> = emptyList(),
        shown: Map<Long, Long> = emptyMap(), series: Map<Long, Long> = emptyMap(), round: Long = 2) =
        dashboardRecommendations(pool, history, followed, shown, round, day, series)

    @Test fun grandBlueAndEsportsDocumentaryCannotMatchThroughSports() {
        val grandBlue = card(99, 1, "漫画改", "搞笑", "社团", "运动").copy(title = "碧蓝之海 第二季")
        val documentary = card(1, 3, "人文", "运动", "社会").copy(title = "此志无双", rating = "9.9")
        val comedy = card(2, 1, "搞笑", "社团")
        val result = select(listOf(documentary, comedy), followed = listOf(grandBlue))
        assertEquals(listOf(2L, 1L), result.map { it.video.seasonId })
        assertEquals(DashboardHighlightReasonKind.Taste, result.first().reason.kind)
        assertEquals(setOf("搞笑", "社团"), result.first().reason.matchedGenres.toSet())
        assertFalse(dashboardHighlightReasonText(result.first().reason).contains("同类型"))
        assertEquals(DashboardHighlightReasonKind.Discovery, result.last().reason.kind)
        assertEquals(0L, result.last().reason.seedSeasonId)
        assertEquals("纪录片新发现", dashboardHighlightReasonText(result.last().reason))
    }

    @Test fun broadTagWithinAnimeOnlyQualifiesForExplicitDiscovery() {
        val result = select(listOf(card(1, 1, "运动", "日常")), followed = listOf(card(99, 1, "运动")))
        assertEquals(DashboardHighlightReasonKind.Discovery, result.single().reason.kind)
        assertEquals("番剧新发现", dashboardHighlightReasonText(result.single().reason))
        assertEquals(0L, result.single().reason.seedSeasonId)
    }

    @Test fun severalBroadTagsDoNotBecomeAConfidentMatch() {
        val result = select(listOf(card(1, 1, "运动", "日常", "励志")), followed = listOf(card(99, 1, "运动", "日常", "励志")))
        assertEquals(DashboardHighlightReasonKind.Discovery, result.single().reason.kind)
    }

    @Test fun singleSpecificGenreCanBeUsefulButAdaptationCannot() {
        val result = select(listOf(card(1, 1, "音乐"), card(2, 1, "漫画改", "战斗")),
            followed = listOf(card(99, 1, "漫画改", "音乐")))
        assertEquals(1L, result.first().video.seasonId)
        assertEquals(DashboardHighlightReasonKind.Taste, result.first().reason.kind)
        assertEquals(DashboardHighlightReasonKind.Discovery, result.last().reason.kind)
    }

    @Test fun fiveSecondOpenDoesNotCreateTasteOrBlockPublicDiscovery() {
        val result = select(listOf(card(1, 3, "人文"), card(2, 1, "社团")),
            history = listOf(card(99, 3, "人文").copy(progressSeconds = 5)))
        assertTrue(result.all { it.reason.kind == DashboardHighlightReasonKind.Discovery })
        assertEquals(2, result.size)
    }

    @Test fun oldHistoryExpiresAndMissingTimestampsAreNotTreatedAsRecent() {
        val fresh = card(99, 1, "音乐")
        val unknown = card(98, 3, "人文").copy(watchedAt = 0)
        val old = card(97, 2, "推理").copy(watchedAt = (day - 91) * 86_400)
        val signals = dashboardPreferenceSignals(listOf(fresh, unknown, old), emptyList(), day)
        assertFalse(signals.any { it.video.seasonId == 97L })
        assertTrue(signals.first { it.video.seasonId == 99L }.weight > signals.first { it.video.seasonId == 98L }.weight)
    }

    @Test fun oldKnownFollowLosesWeightWithoutInventingAFollowDate() {
        val followed = card(99, 1, "音乐")
        val old = followed.copy(watchedAt = (day - 120) * 86_400, progressSeconds = 5)
        val knownOld = dashboardPreferenceSignals(listOf(old), listOf(followed), day).single().weight
        val undated = dashboardPreferenceSignals(emptyList(), listOf(followed), day).single().weight
        assertTrue(knownOld < undated)
    }

    @Test fun sixSeatsCarryOneUpdateFourMatchesAndOneSameFamilyDiscovery() {
        val seed = card(99, 1, "音乐")
        val follow = card(98, 1, "推理").copy(watchedEpisodeLabel = "第3话")
        val update = follow.copy(seasonEpisodeText = "更新至4话")
        val matches = (1..8).map { card(it, 1, "音乐") }
        val unknown = card(10, 1, "战斗").copy(rating = "9.9")
        val result = select(matches + update + unknown + card(11, 3, "音乐"), listOf(seed), listOf(follow))
        assertEquals(6, result.size)
        assertEquals(DashboardHighlightReasonKind.Update, result.first().reason.kind)
        assertEquals(4, result.count { it.reason.kind == DashboardHighlightReasonKind.Taste })
        assertEquals(1, result.count { it.reason.kind == DashboardHighlightReasonKind.Discovery })
        assertTrue(result.all { it.video.seasonType == 1 })
    }

    @Test fun fourMatchesWithoutAnUpdateFillSixWithTwoSameFamilyDiscoveries() {
        val result = select((1..4).map { card(it, 1, "音乐") } +
            (5..12).map { card(it, 1, "战斗") } + card(13, 3, "音乐"),
            history = listOf(card(99, 1, "音乐")))
        assertEquals(6, result.size)
        assertEquals(4, result.count { it.reason.kind == DashboardHighlightReasonKind.Taste })
        assertEquals(2, result.count { it.reason.kind == DashboardHighlightReasonKind.Discovery })
        assertTrue(result.all { it.video.seasonType == 1 })
    }

    @Test fun emptySeatsUseDiscoveryAndNeverInventMissingWorks() {
        val seed = card(99, 1, "音乐")
        val result = select(listOf(card(1, 1, "音乐"), card(2, 1, "战斗"), card(3, 1, "悬疑"), card(4, 3, "人文")), listOf(seed))
        assertEquals(4, result.size)
        assertEquals(1, result.count { it.reason.kind == DashboardHighlightReasonKind.Taste })
        assertEquals(3, result.count { it.reason.kind == DashboardHighlightReasonKind.Discovery })
        assertEquals(6, select((1..10).map { card(it, 1, "音乐") }, listOf(seed)).size)
    }

    @Test fun crossFamilyFallbackFillsSixWithoutInventingPersonalRelations() {
        val result = select(listOf(card(1, 1, "战斗")) + (2..8).map { card(it, 3, "人文") },
            followed = listOf(card(99, 1, "音乐")))
        assertEquals(6, result.size)
        assertEquals(1L, result.first().video.seasonId)
        assertTrue(result.all { it.reason.kind == DashboardHighlightReasonKind.Discovery && it.reason.seedSeasonId == 0L })
    }

    @Test fun knownSeasonsAndOneFranchiseCanFillSixButSeasonIdsNeverRepeat() {
        val pool = (1..6).map { card(it, 1, "音乐").copy(pgcSeriesId = 8) }
        val result = select(pool + pool, history = pool)
        assertEquals(6, result.size)
        assertEquals(6, result.map { it.video.seasonId }.distinct().size)
        assertTrue(result.all { it.reason.kind == DashboardHighlightReasonKind.Discovery && it.reason.seedSeasonId == 0L })
    }

    @Test fun exposureCannotReplaceRelevantAnimeWithAnUnrelatedFilm() {
        val matches = (1..8).map { card(it, 1, "音乐") }
        val result = select(matches + card(10, 2, "动作").copy(rating = "9.9"), listOf(card(99, 1, "音乐")),
            shown = matches.associate { it.seasonId to 1L })
        assertEquals(6, result.size)
        assertTrue(result.all { it.video.seasonType == 1 })
    }

    @Test fun freshEquallyRelevantWorksLeadAndSeriesCannotOccupyMultipleSeats() {
        val pool = (1..10).map { card(it, 1, "音乐").copy(pgcSeriesId = if (it <= 3) 10L else 0L) }
        val result = select(pool, listOf(card(99, 1, "音乐")), shown = mapOf(1L to 1L, 4L to 1L), series = mapOf(10L to 1L))
        assertTrue(result.take(4).none { it.video.seasonId <= 4L })
        assertTrue(result.count { it.video.pgcSeriesId == 10L } <= 1)
    }

    @Test fun officialSeriesRelationHasItsOwnReasonAndNeverCrossesFamilies() {
        val seed = card(99, 1, "搞笑").copy(pgcSeriesId = 7)
        val sibling = card(1, 4).copy(pgcSeriesId = 7)
        val wrong = card(2, 3, "搞笑").copy(pgcSeriesId = 7)
        val result = select(listOf(wrong, sibling), followed = listOf(seed))
        assertEquals(listOf(1L, 2L), result.map { it.video.seasonId })
        assertEquals(DashboardHighlightReasonKind.Series, result.first().reason.kind)
        assertEquals(seed.seasonId, result.first().reason.seedSeasonId)
        assertEquals(DashboardHighlightReasonKind.Discovery, result.last().reason.kind)
    }

    @Test fun unknownMetadataNeverGetsAPersonalizedReason() {
        val result = select(listOf(card(1), card(2, 0, "音乐")), followed = listOf(card(99, 1, "音乐")))
        assertEquals(listOf(1L, 2L), result.map { it.video.seasonId })
        assertTrue(result.all { it.reason.kind == DashboardHighlightReasonKind.Discovery })
    }

    @Test fun profileInputsCannotReuseAnotherProfilesReasons() {
        val pool = listOf(card(1, 1, "音乐"), card(2, 3, "历史"))
        val anime = select(pool, followed = listOf(card(99, 1, "音乐")))
        val doc = select(pool, followed = listOf(card(98, 3, "历史")))
        val guest = select(pool)
        assertEquals(1L, anime.first().video.seasonId)
        assertEquals(2L, doc.first().video.seasonId)
        assertEquals(99L, anime.first().reason.seedSeasonId)
        assertEquals(98L, doc.first().reason.seedSeasonId)
        assertEquals(DashboardHighlightReasonKind.Discovery, anime.last().reason.kind)
        assertEquals(DashboardHighlightReasonKind.Discovery, doc.last().reason.kind)
        assertTrue(guest.all { it.reason.kind == DashboardHighlightReasonKind.Discovery && it.reason.seedSeasonId == 0L })
    }

    @Test fun discoveryReasonIsNotRewrittenEvenIfTheWorkHasMatchingTags() {
        val result = select((1..8).map { card(it, 1, "音乐") }, followed = listOf(card(99, 1, "音乐")))
        assertEquals(DashboardHighlightReasonKind.Discovery, result[4].reason.kind)
        assertEquals(0L, result[4].reason.seedSeasonId)
        assertEquals("番剧新发现", dashboardHighlightReasonText(result[4].reason))
    }

    @Test fun genreRetrievalDoesNotBorrowSportsAcrossMediaFamilies() {
        val conditions = BiliApiClient.PgcIndexConditions(listOf(BiliApiClient.PgcIndexFilter("style_id", "风格",
            listOf(BiliApiClient.PgcIndexOption("1", "运动"), BiliApiClient.PgcIndexOption("2", "人文")))), emptyList())
        val grandBlue = card(99, 1, "搞笑", "社团", "运动")
        assertNull(dashboardCatalogGenreFilter(conditions, emptyList(), listOf(grandBlue), 3))
        assertEquals("1", dashboardCatalogGenreFilter(conditions, emptyList(), listOf(grandBlue), 1)!!.second.keyword)
    }

    @Test fun profileResetClearsPersonalReasonsWhileKeepingOnlyPublicArtwork() {
        val state = DashboardState()
        state.reset(1)
        val selection = select(listOf(card(1, 1, "音乐")), followed = listOf(card(99, 1, "音乐"))).single()
        state.highlights = listOf(selection.video)
        state.highlightReasons = mapOf(1L to selection.reason)
        state.bannerSucceeded("account:1")
        state.reset(2)
        assertTrue(state.highlightReasons.isEmpty())
        assertEquals(0L, state.highlights.single().progressSeconds)
        assertEquals("account:1", state.bannerProfile) // Forces reselection for the new owner.
    }

    @Test fun futureHistoryDoesNotBecomeARecentInterestSignal() {
        assertTrue(dashboardPreferenceSignals(listOf(card(99, 3, "人文").copy(watchedAt = (day + 30) * 86_400)), emptyList(), day).isEmpty())
    }

    @Test fun missingOfficialRankDoesNotGetTheNumberOneBonus() {
        val result = select(listOf(card(1).copy(rating = "9.0"), card(2).copy(rating = "9.0", popularRank = 1)))
        assertEquals(2L, result.first().video.seasonId)
    }

    @Test fun manualRefreshCanReplaceASuccessfulBatchButReturningDoesNot() {
        assertTrue(dashboardBannerNeedsLoad(true, true, "account:1", "account:1", manual = true))
        assertFalse(dashboardBannerNeedsLoad(true, true, "account:1", "account:1", genuineEntry = true))
    }
}
