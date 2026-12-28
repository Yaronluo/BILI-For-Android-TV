package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase-2 ten-foot focus normalization across non-player pages: ordinary buttons settle at the
 * shared ~1.04 token, poster/collection cards at ~1.03, video cards keep the shared ~1.032
 * card-scale + ~1.018 cover-zoom recipe with a 2dp white ring, and the sidebar avatar settles at
 * 1.08. The Creator submissions grid now uses the shared safe-zone BringIntoViewSpec (22%..76%
 * band + short 200ms TV-eased token, same rule Home's verified grid camera uses) with the exact
 * video restore still gated to 0 (never fighting the restore's own scroll), while the Search
 * result rows keep the Phase-1-style 22%..76% safe-zone camera with pure delta coverage for
 * in-zone and signed overflow. No pink cover halo anywhere.
 */
class TenFootFocusNormalizationTest {

    @Test
    fun sidebarNavItemsAndAvatarUseNormalizedTokensOnTheSharedSpring() {
        val sideNavigation = sourceFile("SideNavigation.kt")
        assertTrue(
            "SideNavigation must scale focus through the shared high-damping spring",
            sideNavigation.contains(
                "import com.bili.tv.ui.components.animateTvFocusFloatAsState as animateFloatAsState",
            ),
        )
        assertTrue(
            "nav item scale must use the ~1.04 button token",
            sideNavigation.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"navItemScale\""),
        )
        assertTrue(
            "avatar scale must use the 1.08 avatar token",
            sideNavigation.contains("val avatarFocusScale = TV_FOCUS_AVATAR_SCALE"),
        )
    }

    @Test
    fun creatorSubmissionsUseTheSharedVideoCardRecipeAndNormalizedButtons() {
        val source = sourceFile("CreatorProfileScreen.kt")
        val cardStart = source.indexOf("private fun CreatorVideoCard(")
        assertTrue("CreatorVideoCard must exist", cardStart >= 0)
        val cardRegion = braceRegion(source, source.indexOf('{', cardStart))
        assertTrue(
            "Creator cards must inherit the common focus motion and cover ring",
            cardRegion.contains("VideoCard(video = video, onClick = onClick, modifier = modifier, width = null)"),
        )
        assertTrue(
            "play-all button must use the ~1.04 button token",
            source.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"creatorPlayAllScale\""),
        )
        assertTrue(
            "pill buttons must use the ~1.04 button token",
            source.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"creatorPillScale\""),
        )
        assertTrue(
            "collection cards must use the ~1.03 card token",
            source.contains(".tvCardFocusMotion(focused)"),
        )
    }

    @Test
    fun creatorGridUsesSharedSafeZoneSpecAndKeepsExactRestoreGate() {
        val source = sourceFile("CreatorProfileScreen.kt")
        assertTrue(
            "the submissions grid must install a gated bring-into-view spec",
            source.contains("LocalBringIntoViewSpec provides creatorBringIntoViewSpec"),
        )
        assertTrue(
            "the spec must be the shared safe-zone factory",
            source.contains("creatorBringIntoViewSpec = rememberSafeZoneBringIntoViewSpec("),
        )
        assertTrue(
            "the spec must suppress native scrolling while the exact video restore is in flight or the follow button is focused",
            source.contains("suppressScroll = { state.restoreVideoFocus || followButtonFocused }"),
        )
        assertFalse(
            "the grid must no longer delegate distance to the platform edge-only spec",
            source.contains("platformBringIntoViewSpec.calculateScrollDistance"),
        )
        assertFalse(
            "the grid must no longer use the 210ms edge-only spec",
            source.contains("tween<Float>(210)"),
        )
    }

    @Test
    fun pgcIndexFilterChipsUseTheNormalizedButtonToken() {
        val source = sourceFile("PgcIndexScreen.kt")
        assertTrue(
            "the more-filter button must use the ~1.04 button token",
            source.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"moreFilterScale\""),
        )
        assertTrue(
            "filter chips must use the ~1.04 button token",
            source.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"pgcFilterScale\""),
        )
        assertTrue(
            "the PgcIndex transition must use the single 220ms animated viewport path",
            source.contains("PGC_INDEX_FOCUS_SCROLL_DURATION_MS = 220") &&
                source.contains("suspend fun animateVideoViewport(") &&
                source.contains("gridState.animateScrollBy("),
        )
    }

    @Test
    fun detailControlsAreNormalizedAndShelvesKeepTheSharedVideoCard() {
        val source = sourceFile("DetailScreen.kt")
        assertTrue(
            "the follow action must use the ~1.04 button token",
            source.contains("if (displayedFocus) TV_FOCUS_BUTTON_SCALE else 1f, label = \"followActionScale\""),
        )
        assertTrue(
            "the primary play button must use the ~1.04 button token",
            source.contains("if (displayedFocus) TV_FOCUS_BUTTON_SCALE else 1f, label = \"detailPlayScale\""),
        )
        assertTrue(
            "episode buttons must use the ~1.04 button token",
            source.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f, label = \"episodeScale\""),
        )
        val videoCardUsages = Regex("\\bVideoCard\\(").findAll(source).count()
        assertTrue(
            "the series and recommendations shelves must keep the shared VideoCard",
            videoCardUsages >= 2,
        )
        assertTrue(
            "the recommendations shelf must remain",
            source.contains("title = \"更多推荐\""),
        )
    }

    @Test
    fun accountCardsUseNormalizedAnimatedScales() {
        val source = sourceFile("MineComponents.kt")
        val posterStart = source.indexOf("internal fun BangumiPosterCard(")
        assertTrue("BangumiPosterCard must exist", posterStart >= 0)
        val posterRegion = braceRegion(source, source.indexOf('{', posterStart))
        assertTrue(
            "bangumi posters must animate to the ~1.03 card token through the shared spring",
            posterRegion.contains(
                ".tvCardFocusMotion(focused)",
            ),
        )
        val historyStart = source.indexOf("fun HistoryVideoCard(")
        assertTrue("HistoryVideoCard must exist", historyStart >= 0)
        val historyRegion = braceRegion(source, source.indexOf('{', historyStart))
        assertTrue(
            "history cards must keep the shared video-card scale token",
            historyRegion.contains(".tvCardFocusMotion(focus)"),
        )
        assertTrue(
            "history cards must keep the shared cover-zoom token",
            historyRegion.contains("TV_CARD_FOCUS_COVER_ZOOM"),
        )
        assertTrue(
            "history cards must retarget through the shared high-damping focus spring",
            historyRegion.contains("animateFloatAsState(if (focused) 1f else 0f, label = \"historyCardFocus\")"),
        )
        assertTrue(
            "favorite folders must reuse the dashboard cover card",
            sourceFile("MineScreen.kt").contains("DashboardFolderCard("),
        )
    }

    @Test
    fun searchResultRowsKeepTheSafeZoneViewportWiring() {
        val source = sourceFile("SearchScreen.kt")
        assertTrue(
            "search rows must keep the manual minimal bring-into-view spec around the result list",
            source.contains("LocalBringIntoViewSpec provides manualBringIntoViewSpec"),
        )
        assertTrue(
            "the manual spec must suppress automatic viewport movement via shared rememberNoOpTvBringIntoViewSpec",
            source.contains("rememberNoOpTvBringIntoViewSpec()"),
        )
        assertTrue(
            "search result moves must use the safe-zone camera helper",
            source.contains("listState.animateSearchResultRowIntoView("),
        )
        assertTrue(
            "the safe-zone delta decision must be a pure helper in SearchScreen",
            source.contains("fun searchResultRowSafeZoneScrollDelta("),
        )
        assertFalse(
            "the fixed 0.12 anchor must be removed in favor of the safe-zone policy",
            source.contains("SEARCH_RESULT_ROW_ANCHOR_FRACTION"),
        )
    }

    @Test
    fun searchResultsPageScrollsAsOneFlow() {
        val source = sourceFile("SearchScreen.kt")
        // The user asked for the whole search results page to scroll: the page header (page title +
        // search box) and the "…的搜索结果" heading are the first items of the result list, and
        // nothing on that page is pinned to the top of the list viewport.
        assertTrue(
            "the result list must lead with the page header",
            source.contains("item(key = \"search-page-header\")"),
        )
        assertTrue(
            "the result list must carry the heading as its own item",
            source.contains("item(key = \"search-heading\")"),
        )
        assertTrue(
            "the screen must pass the header into the list so the search box scrolls with the page",
            source.contains("pageHeader = {"),
        )
        assertTrue(
            "row indices must account for the leading list items",
            source.contains("var itemIndex = leadingListItems"),
        )
        assertFalse(
            "no part of the results page may be pinned to the list viewport",
            source.contains("stickyHeader"),
        )
    }

    @Test
    fun searchResultRowInsideSafeZoneReturnsNoScroll() {
        // 22%..76% of a 0..1000 viewport is 220..760; boundaries are inclusive.
        assertEquals(0, searchResultRowSafeZoneScrollDelta(400, 100, 0, 1000))
        assertEquals(0, searchResultRowSafeZoneScrollDelta(220, 100, 0, 1000))
        assertEquals(0, searchResultRowSafeZoneScrollDelta(660, 100, 0, 1000))
        assertEquals(0, searchResultRowSafeZoneScrollDelta(220, 540, 0, 1000))
    }

    @Test
    fun searchResultRowPeekingAboveZoneScrollsUpByOverflowPlusBreathingMargin() {
        // Item top is 20px above the 220 zone start -> -(20 + 36).
        assertEquals(-56, searchResultRowSafeZoneScrollDelta(200, 50, 0, 1000))
        assertEquals(
            -20,
            searchResultRowSafeZoneScrollDelta(200, 50, 0, 1000, breathingMarginPx = 0),
        )
    }

    @Test
    fun searchResultRowPeekingBelowZoneScrollsDownByOverflowPlusBreathingMargin() {
        // Item bottom is 40px below the 760 zone end -> 40 + 36.
        assertEquals(76, searchResultRowSafeZoneScrollDelta(700, 100, 0, 1000))
        assertEquals(
            40,
            searchResultRowSafeZoneScrollDelta(700, 100, 0, 1000, breathingMarginPx = 0),
        )
    }

    @Test
    fun searchResultRowTallerThanTheZoneKeepsItsTopAtTheZoneStart() {
        assertEquals(
            -(120 + SEARCH_SAFE_ZONE_BREATHING_MARGIN_PX),
            searchResultRowSafeZoneScrollDelta(100, 1000, 0, 1000),
        )
    }

    @Test
    fun searchResultSafeZoneDegenerateViewportNeverScrolls() {
        assertEquals(0, searchResultRowSafeZoneScrollDelta(100, 100, 0, 0))
    }

    @Test
    fun searchResultSafeZoneFractionsAreTwentyTwoAndSeventySixPercent() {
        assertEquals(0.22f, SEARCH_SAFE_ZONE_START_FRACTION, 0.0001f)
        assertEquals(0.76f, SEARCH_SAFE_ZONE_END_FRACTION, 0.0001f)
    }

    @Test
    fun searchMediaHorizontalFocusKeepsTheNestedCameraCorrection() {
        val source = sourceFile("SearchScreen.kt")
        assertTrue(
            "media rows must keep a page-scoped camera callback for nested action focus",
            source.contains("val ensureFocusedMediaRowVisible: (Any) -> Unit"),
        )
        assertTrue(
            "each media row must forward focus gains to the camera callback",
            source.contains("onFocusGained = { ensureFocusedMediaRowVisible(rowKey) }"),
        )
        assertTrue(
            "the action button must invoke the camera callback only on a real focus gain",
            source.contains("if (nextFocused && !focused) {") &&
                source.contains("onFocusGained()"),
        )
    }

    @Test
    fun searchSidebarReturnTargetsSavedResultFocusBeforeInputFallback() {
        val search = sourceFile("SearchScreen.kt")
        val app = sourceFile("BiliApp.kt")
        assertTrue(
            "SearchScreenState must expose result focus restoration to the TV shell",
            search.contains("internal suspend fun requestReturnContentFocus()"),
        )
        assertTrue(
            "sidebar return must restore the selected result row and viewport",
            search.contains("resultFocusState.requestSelectedItem(alignBeforeFocus = true)"),
        )
        assertTrue(
            "the shell must call result restoration instead of always focusing the input",
            app.contains("onReturnToContent = searchScreenState::requestReturnContentFocus"),
        )
    }

    private fun sourceFile(name: String): String {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/$name"),
            File("app/src/main/java/com/bili/tv/ui/screens/$name"),
            File("../src/main/java/com/bili/tv/ui/screens/$name"),
            File("../app/src/main/java/com/bili/tv/ui/screens/$name"),
            File("src/main/java/com/bili/tv/ui/$name"),
            File("app/src/main/java/com/bili/tv/ui/$name"),
            File("../src/main/java/com/bili/tv/ui/$name"),
            File("../app/src/main/java/com/bili/tv/ui/$name"),
            File("src/main/java/com/bili/tv/ui/navigation/$name"),
            File("app/src/main/java/com/bili/tv/ui/navigation/$name"),
            File("../src/main/java/com/bili/tv/ui/navigation/$name"),
            File("../app/src/main/java/com/bili/tv/ui/navigation/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?.readText()
            ?: error("Cannot locate $name from ${System.getProperty("user.dir")}")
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
        error("unbalanced braces")
    }
}
