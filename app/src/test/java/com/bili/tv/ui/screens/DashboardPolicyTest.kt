package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DashboardPolicyTest {
    @Test fun allBannerSelectorsExcludeWorksWithOnlyEpisodeArtwork() {
        val episodeOnly = card(1).copy(seasonLandscapeCoverUrl = "")
        val wholeSeason = card(2)
        val candidates = listOf(episodeOnly, wholeSeason)
        assertEquals(listOf(2L), dashboardTasteHighlights(candidates, emptyList(), emptyList(), emptyMap(), 1).map { it.seasonId })
        assertTrue(dashboardTasteHighlights(listOf(episodeOnly), emptyList(), emptyList(), emptyMap(), 1).isEmpty())
    }
    private fun card(id: Int) = VideoItem("ss$id", "作品$id", "", "", "", "番剧", "", 0, 0, "",
        seasonId = id.toLong(), isPgc = true, coverUrl = "poster", landscapeCoverUrl = "episode", seasonLandscapeCoverUrl = "landscape", durationSeconds = 100, progressSeconds = 30)

    @Test fun shownHistoryIgnoresInvalidEntriesAndDoesNotShareProfiles() {
        assertEquals(mapOf(1L to 100L, 2L to 200L), dashboardShownHistory("1:100,broken,2:200,0:3,3:-4,4:abc"))
        assertTrue(dashboardShownHistory(null).isEmpty())

    }
    @Test fun updateRequiresKnownWatchedIndexAndTasteDemotesFinishedSeries() {
        val finished = card(1).copy(seasonType = 1, progressSeconds = 99, episodeCount = 12,
            watchedEpisodeLabel = "第12话", seasonEpisodeText = "已完结，全12话")
        val updated = finished.copy(seasonEpisodeText = "更新至13话")
        assertTrue(dashboardHasUnwatchedUpdate(updated, listOf(finished)))
        assertFalse(dashboardHasUnwatchedUpdate(updated, listOf(finished.copy(watchedEpisodeLabel = ""))))
        val result = dashboardTasteHighlights(listOf(finished, card(2).copy(seasonType = 1)),
            listOf(finished), emptyList(), emptyMap(), 1)
        assertEquals(2L, result.first().seasonId)
    }
    @Test fun bannerLoadsOncePerLaunchIncludingAnEmptyOrFailedAttempt() {
        assertTrue(dashboardBannerShouldRefresh(hasContent = false, loadFinished = false))
        assertFalse(dashboardBannerShouldRefresh(hasContent = true, loadFinished = false))
        assertFalse(dashboardBannerShouldRefresh(hasContent = true, loadFinished = true))
        assertFalse(dashboardBannerShouldRefresh(hasContent = false, loadFinished = true))
    }

    @Test fun bannerReloadsInBackgroundOnlyForAnotherProfile() {
        // First attempt of a launch always loads.
        assertTrue(dashboardBannerNeedsLoad(false, false, null, "guest"))
        // The current profile's own batch is never re-selected by re-entry or refresh.
        assertFalse(dashboardBannerNeedsLoad(true, true, "guest", "guest"))
        assertFalse(dashboardBannerNeedsLoad(true, true, "account:1", "account:1"))
        // A batch belonging to another profile is re-selected in the background.
        assertTrue(dashboardBannerNeedsLoad(true, true, "account:1", "guest"))
        assertTrue(dashboardBannerNeedsLoad(true, true, "guest", "account:1"))
        // A failed first attempt still waits for the manual retry, as before.
        assertFalse(dashboardBannerNeedsLoad(false, true, "guest", "guest"))
        // A state without a recorded profile keeps the once-per-launch behavior.
        assertFalse(dashboardBannerNeedsLoad(true, true, null, "guest"))
    }

    @Test fun bannerWaitsThroughInitialFrameCancellationAndRetryUntilARealFailure() {
        val state = DashboardState()
        assertFalse(state.bannerRetryVisible) // Before the first LaunchedEffect starts.
        val initial = state.beginBannerLoad()
        assertTrue(state.bannerLoading)
        assertFalse(state.bannerRetryVisible)
        state.finishBannerLoad(initial) // Cancelling a request does not create a failure.
        assertFalse(state.bannerRetryVisible)

        val failed = state.beginBannerLoad()
        state.bannerError = "网络请求失败"
        state.bannerFailed("guest")
        assertFalse(state.bannerRetryVisible) // Wait for the failing request to finish.
        state.finishBannerLoad(failed)
        assertTrue(state.bannerRetryVisible)

        val retry = state.beginBannerLoad()
        assertNull(state.bannerError)
        assertFalse(state.bannerRetryVisible)
        state.highlights = listOf(card(1))
        state.bannerSucceeded("guest")
        state.finishBannerLoad(retry)
        assertFalse(state.bannerLoading)
        assertFalse(state.bannerRetryVisible)
    }

    @Test fun oldBannerCompletionCannotClearReplacementLoadingAfterSessionReset() {
        val state = DashboardState().apply { reset(1) }
        val previous = state.beginBannerLoad()
        state.reset(2)
        val replacement = state.beginBannerLoad()
        state.finishBannerLoad(previous)
        assertTrue(state.bannerLoading)
        assertFalse(state.bannerRetryVisible)
        state.finishBannerLoad(replacement)
        assertFalse(state.bannerLoading)
        assertFalse(state.bannerRetryVisible)
    }

    @Test fun sessionChangeKeepsPublicBannerButClearsAccountRailsAndProgress() {
        val state = DashboardState().apply {
            reset(1)
            highlights = listOf(card(1).copy(watchedAt = 100, watchedEpisodeLabel = "第2话",
                watchProgressResolved = true, historyKey = "account-history"))
            bannerLoadFinished = true
            bannerProfile = "account:1"
            rails = mapOf(DashboardRail.Continue to listOf(card(2)))
        }
        state.reset(2)
        assertEquals(listOf(1L), state.highlights.map { it.seasonId })
        assertEquals(0L, state.highlights.single().progressSeconds)
        assertEquals(0L, state.highlights.single().watchedAt)
        assertEquals("", state.highlights.single().watchedEpisodeLabel)
        assertFalse(state.highlights.single().watchProgressResolved)
        assertTrue(state.rails.isEmpty())
        assertTrue(state.bannerLoadFinished)
        assertFalse(dashboardBannerShouldRefresh(state.highlights.isNotEmpty(), state.bannerLoadFinished))
        // The previous batch stays on screen, yet its owner survives reset so the new profile
        // triggers a background re-selection instead of inheriting the other profile's picks.
        assertEquals("account:1", state.bannerProfile)
        assertTrue(dashboardBannerNeedsLoad(state.highlights.isNotEmpty(), state.bannerLoadFinished,
            state.bannerProfile, "guest"))
        assertFalse(dashboardBannerNeedsLoad(state.highlights.isNotEmpty(), state.bannerLoadFinished,
            state.bannerProfile, "account:1"))
    }

    @Test fun failedReselectionKeepsBatchOwnerAndRetriesOnlyOnEligibleEntry() {
        val state = DashboardState().apply {
            highlights = listOf(card(1))
            bannerSucceeded("account:1")
            bannerFailed("account:2", 1_000L)
        }
        fun needs(now: Long, entry: Boolean = false, manual: Boolean = false) =
            dashboardBannerNeedsLoad(true, state.bannerLoadFinished, state.bannerProfile, "account:2",
                state.bannerFailedProfile, state.bannerFailedAtMs, manual, entry, now)
        assertEquals("account:1", state.bannerProfile)
        assertEquals(listOf(1L), state.highlights.map { it.seasonId })
        assertFalse(needs(60_999L, entry = true))
        assertTrue(needs(61_000L, entry = true))
        assertFalse(needs(120_000L)) // Staying on Home never polls, even after the cooldown.
        assertTrue(needs(1_001L, manual = true))
        state.bannerFailed("account:2", 61_000L)
        assertFalse(needs(61_001L, entry = true)) // Another failure starts a new cooldown.
    }

    @Test fun returningToSuccessfulOwnerSkipsRetryAndAnotherProfileLoadsImmediately() {
        assertTrue(dashboardBannerNeedsLoad(true, true, "account:1", "account:1",
            "account:2", 1_000L, manual = true, genuineEntry = true, nowMs = 1_001L))
        assertTrue(dashboardBannerNeedsLoad(true, true, "account:1", "guest",
            "account:2", 1_000L, nowMs = 1_001L))
    }

    @Test fun failedFirstLoadCanRetryWithoutContentAndDoesNotThrottleAnotherProfile() {
        assertFalse(dashboardBannerNeedsLoad(false, true, null, "guest", "guest", 1_000L,
            genuineEntry = true, nowMs = 60_999L))
        assertTrue(dashboardBannerNeedsLoad(false, true, null, "guest", "guest", 1_000L,
            genuineEntry = true, nowMs = 61_000L))
        assertTrue(dashboardBannerNeedsLoad(false, true, null, "guest", "guest", 1_000L,
            manual = true, nowMs = 1_001L))
        assertTrue(dashboardBannerNeedsLoad(false, true, null, "account:1", "guest", 1_000L,
            nowMs = 1_001L))
    }

    @Test fun successClearsFailureAndSessionResetPreservesRetryCooldown() {
        val state = DashboardState().apply {
            reset(1)
            highlights = listOf(card(1))
            bannerSucceeded("account:1")
            bannerFailed("guest", 1_000L)
        }
        state.reset(2)
        assertEquals("account:1", state.bannerProfile)
        assertEquals("guest", state.bannerFailedProfile)
        assertEquals(1_000L, state.bannerFailedAtMs)
        state.bannerSucceeded("guest")
        assertNull(state.bannerFailedProfile)
        assertEquals(0L, state.bannerFailedAtMs)
        assertTrue(dashboardBannerNeedsLoad(true, true, state.bannerProfile, "guest",
            state.bannerFailedProfile, state.bannerFailedAtMs, manual = true, genuineEntry = true))
    }

    @Test fun pageWaitsForSlowestModuleIncludingFailureCompletion() {
        val batch = DashboardLoadBatch(waitForPage = true, signedIn = true, banner = true)
        batch.complete("banner")
        DashboardRail.entries.filterNot { it == DashboardRail.Favorites }.forEach { batch.complete(it.name) }
        assertEquals(setOf("Favorites"), batch.pending)
        // A failure is also a completed request: show its retry control instead of spinning forever.
        batch.complete("Favorites")
        assertTrue(batch.pending.isEmpty())
    }

    @Test fun guestHiddenBannerAndDetailReturnDoNotWaitForUnavailableModules() {
        assertEquals(setOf("banner"), DashboardLoadBatch(true, false, true).pending)
        assertTrue(DashboardLoadBatch(true, false, false).pending.isEmpty())
        assertTrue(DashboardLoadBatch(false, true, true).pending.isEmpty())
    }
    @Test fun shortlistRetainsFreshPagesAndEveryCatalogSource() {
        val groups = (0..14).map { group -> (1..20).map { card(group * 20 + it) } }
        val old = groups.flatten().filter { it.seasonId % 20 <= 10 }.associate { it.seasonId to 1L }
        val shortlist = dashboardWeightedBannerCandidates(groups.map { DashboardCandidateSource(it) }, old)
        assertEquals(DASHBOARD_SHORTLIST_SIZE, shortlist.size)
        assertTrue(shortlist.none { it.seasonId in old })
        assertEquals(15, shortlist.map { (it.seasonId - 1) / 20 }.distinct().size)
        assertEquals(1, dashboardWeightedBannerCandidates(listOf(DashboardCandidateSource(listOf(card(1).copy(landscapeCoverUrl = "")))), emptyMap()).size)
    }
    @Test fun tasteShelvesLeadTheShortlistAndFixedRankingsOnlyFillTheTail() {
        val taste = (1..200).map { card(it) }
        val ranking = (1000..1199).map { card(it) }
        val shortlist = dashboardWeightedBannerCandidates(listOf(
            DashboardCandidateSource(taste, DASHBOARD_TASTE_SOURCE_WEIGHT),
            DashboardCandidateSource(ranking, DASHBOARD_RANKING_SOURCE_WEIGHT)), emptyMap())
        assertEquals(DASHBOARD_SHORTLIST_SIZE, shortlist.size)
        assertEquals(listOf(1L, 2L, 3L), shortlist.take(3).map { it.seasonId })
        assertEquals(DASHBOARD_SHORTLIST_SIZE / 4, shortlist.count { it.seasonId > 999 })
    }
    @Test fun shortlistSinksSiblingSeasonsOfRecentlyExposedSeries() {
        val neverSeen = (1..4).map { card(it) }
        val newerSeries = listOf(card(11).copy(pgcSeriesId = 900), card(12).copy(pgcSeriesId = 900))
        val olderSeries = listOf(card(21).copy(pgcSeriesId = 800))
        val shortlist = dashboardWeightedBannerCandidates(
            listOf(DashboardCandidateSource(neverSeen + newerSeries + olderSeries)),
            emptyMap(), mapOf(900L to 5L, 800L to 3L))
        // Never-seen works lead; among exposed franchises the older one still comes first.
        assertEquals(listOf(1L, 2L, 3L, 4L, 21L, 11L, 12L), shortlist.map { it.seasonId })
    }
    @Test fun malformedSavedLayoutStillContainsEveryRailExactlyOnce() {
        val layout = dashboardLayout("Drama,Drama,obsolete,Continue", setOf("obsolete", "Later"), false)
        assertEquals(listOf(DashboardRail.Drama, DashboardRail.Continue, DashboardRail.Bangumi, DashboardRail.Later, DashboardRail.Creators, DashboardRail.Favorites), layout.order)
        assertEquals(setOf(DashboardRail.Later), layout.hidden)
        assertFalse(layout.banner)
    }
    @Test fun freshAndResetDashboardLayoutsShowOnlyTheBanner() {
        val fresh = dashboardLayout(null, null, true)
        assertEquals(DashboardRail.entries.toSet(), fresh.hidden)
        assertTrue(fresh.banner)
        assertEquals(fresh, DashboardLayout())

        val explicitlyVisible = dashboardLayout("Continue", emptySet(), true)
        assertTrue(explicitlyVisible.hidden.isEmpty())
    }
    @Test fun continueKeepsLatestEpisodeAndExcludesFinishedUnstartedAndLive() {
        val result = continueWatching(listOf(card(1).copy(watchedAt = 1, epId = 10),
            card(1).copy(watchedAt = 2, epId = 11), card(2).copy(progressSeconds = 0),
            card(3).copy(progressSeconds = 98), card(4).copy(liveRoomId = 4)))
        assertEquals(1, result.size)
        assertEquals(11L, result.single().epId)
    }
    @Test fun switchingAccountClearsPersonalContentFocusAndScroll() {
        val state = DashboardState()
        state.highlights = listOf(card(1)); state.rails = mapOf(DashboardRail.Drama to listOf(card(2)))
        state.selectedKey = "Drama:ss2"; state.columnIndex = 4
        state.reset(9)
        assertEquals(9, state.session)
        assertEquals(listOf(1L), state.highlights.map { it.seasonId }); assertTrue(state.rails.isEmpty())
        assertNull(state.selectedKey); assertEquals(0, state.columnIndex)
    }
    @Test fun backUpdatesProgressWithoutReorderingAndDropsRemovedCards() {
        val fresh = listOf(card(3).copy(progressSeconds = 70), card(1), card(4))
        val result = dashboardRetainedOrder(listOf(card(1), card(2), card(3)), fresh)
        assertEquals(listOf(1L, 3L, 4L), result.map { it.seasonId })
        assertEquals(70L, result[1].progressSeconds)
    }
    @Test fun continuePlaybackKeepsArchiveIdentityAfterResolvingPart() {
        val archive = card(1).copy(id = "BVarchive", bvid = "BVarchive", isPgc = false, cid = 11)
        val other = card(2).copy(id = "BVother", bvid = "BVother", isPgc = false)
        val resolved = archive.copy(id = "BVarchive-p2", cid = 12, partNumber = 2, progressSeconds = 65, watchedAt = 100)
        val fresh = continueWatching(listOf(resolved, other), listOf(other, archive))
        val retained = dashboardRetainedOrder(listOf(other, archive), fresh)
        assertEquals(listOf("BVother", "BVarchive"), retained.map { it.id })
        assertEquals(12L, retained[1].cid)
        assertEquals(2, retained[1].partNumber)
        assertEquals(65L, retained[1].progressSeconds)
    }
    @Test fun continuePlaybackKeepsSeasonIdentityWhenEpisodeChanges() {
        val previous = card(1).copy(epId = 11)
        val next = previous.copy(id = "ep12", epId = 12, progressSeconds = 50, watchedAt = 100)
        val fresh = continueWatching(listOf(next, previous, card(2)), listOf(previous, card(2)))
        assertEquals("ss1", fresh.first().id)
        assertEquals(12L, fresh.first().epId)
        assertEquals(2, fresh.size)
        assertTrue(continueWatching(listOf(next.copy(progressSeconds = 100)), listOf(previous)).isEmpty())
    }
    @Test fun preferencesPromoteMatchingGenresAndAvoidRecentlyWatchedSeasons() {
        val history = listOf(card(1).copy(seasonType = 1, genreTags = listOf("音乐"), watchedAt = System.currentTimeMillis() / 1000))
        val candidates = listOf(card(1).copy(seasonType = 1, genreTags = listOf("音乐")),
            card(2).copy(seasonType = 2, popularRank = 1, rating = "9.9"),
            card(3).copy(seasonType = 1, genreTags = listOf("战斗"), popularRank = 1),
            card(4).copy(seasonType = 1, genreTags = listOf("音乐"), popularRank = 10))
        val result = dashboardTasteHighlights(candidates, history, emptyList(), emptyMap(), 1).take(6)
        assertEquals(listOf(4L, 3L, 2L, 1L), result.map { it.seasonId })
    }
    @Test fun followsPersonalizeAndEmptyProfileKeepsSixBalancedWorks() {
        val groups = listOf((1..6).map { card(it).copy(seasonType = 1) },
            (7..12).map { card(it).copy(seasonType = 5) })
        assertEquals(7L, dashboardTasteHighlights(groups.flatten(), emptyList(), listOf(card(99).copy(seasonType = 5)), emptyMap(), 1).first().seasonId)
        assertEquals(listOf(1L, 7L, 2L, 8L, 3L, 9L), dashboardTasteHighlights(groups.flatten(), emptyList(), emptyList(), emptyMap(), 1).take(6).map { it.seasonId })
        assertEquals(6, dashboardTasteHighlights(groups[0], emptyList(), emptyList(), emptyMap(), 1).take(6).size)
    }
    @Test fun episodeLabelsUseOfficialCountAndDoNotTreatFilmsAsSeries() {
        assertEquals("12话", dashboardEpisodeText(card(1).copy(seasonType = 1, episodeCount = 12)))
        assertEquals("20集", dashboardEpisodeText(card(1).copy(seasonType = 5, episodeCount = 20)))
        assertEquals("更新至10话", dashboardEpisodeText(card(1).copy(seasonType = 1, episodeCount = 10, seasonEpisodeText = "更新至10话")))
        assertEquals("12话  ·  每周四更新", dashboardEpisodeText(card(1).copy(seasonType = 1, episodeCount = 12, seasonEpisodeText = "每周四更新")))
        assertEquals("", dashboardEpisodeText(card(1).copy(seasonType = 2, episodeCount = 1)))
        assertEquals("", dashboardEpisodeText(card(1)))
    }
}
