package com.bili.tv.ui.screens

import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.components.bangumiFirstRowLandingDelta
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mine 各 section 视频返回回归测试：进入播放页后返回必须保持进入前完全相同的列表视口与卡片
 * 焦点，去掉从上到下的可见滑动。history/bangumi/favorites 三个 section 的视频返回都必须
 * 原子保留/恢复保存的 list index+offset（favoriteResourceFocusTarget / bangumiFocusTarget /
 * historyFocusTarget 把选中的视频映射回对应行），恢复路径在请求焦点前后用非动画
 * scrollToItem 钉住保存的 index/offset，且从第一行按 Up 回 tab 时同样先非动画 scrollToItem(0)
 * 再请求 tab focus。收藏夹视频在播放页往返之间不得被清空重载（首帧与点击播放时一致）。
 *
 * beta06 回归修复：追番从第二行 Up 落回第一行不再 scrollToItem(0) 瞬移到绝对顶部（绝对顶部
 * 叠加 profile/tabs/标题和高海报会把第一行 BangumiPosterCard 底部 subtitle 裁掉），而是通过
 * 基于实际 layoutInfo 的专用平滑 helper 单次动画对齐 item bottom 到 viewportEnd。
 *
 * 两条首行进入路径（第二行 Up、从"我的追番"tab/标题按 Down）统一走同一个 bottom-aligned
 * landing helper（landPosterFirstRowIntoView），保证动画与最终视口完全一致、subtitle 完整可见。
 */
class FavoritesRestoreFocusTest {

    @Test
    fun cachedReturnTargetDoesNotWaitForBackgroundLoading() {
        assertTrue(mineReturnFocusReady(targetAvailable = true, contentLoading = true))
        assertTrue(mineReturnFocusReady(targetAvailable = true, contentLoading = false))
        assertFalse(mineReturnFocusReady(targetAvailable = false, contentLoading = true))
        assertTrue(mineReturnFocusReady(targetAvailable = false, contentLoading = false))
    }

    @Test
    fun bangumiMetadataAndPaginationDoNotChangeExistingReturnTarget() {
        val firstPage = (0 until 10).map { video("b$it") }
        val target = bangumiFocusTarget(firstPage, "b8")
        val enriched = firstPage.map { it.copy(subtitle = "已补充进度", progressSeconds = 120, coverUrl = "新封面") }
        assertEquals(target, bangumiFocusTarget(enriched, "b8"))
        assertEquals(target, bangumiFocusTarget(enriched + (10 until 20).map { video("b$it") }, "b8"))
    }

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

    private fun resource(id: String) = FavoriteResource(
        key = "video:$id",
        title = "视频 $id",
        coverUrl = "",
        kind = FavoriteResource.Kind.VIDEO,
        status = FavoriteResource.Status.PLAYABLE,
        statusText = "",
        video = video(id),
    )

    @Test
    fun favoriteResourceFocusTarget_mapsSelectedVideoBackToItsGridRow() {
        val resources = (0 until 5).map { resource("v$it") } // 5 items -> rows [v0..v3], [v4]

        val firstRow = favoriteResourceFocusTarget(
            folderId = 7L,
            resources = resources,
            selectedVideoId = "v3",
        )
        assertEquals("favorite-7-row-video:v0", firstRow?.rowKey)
        assertEquals(3, firstRow?.itemIndex)
        assertEquals(4, firstRow?.itemCount)

        val secondRow = favoriteResourceFocusTarget(
            folderId = 7L,
            resources = resources,
            selectedVideoId = "v4",
        )
        assertEquals("favorite-7-row-video:v4", secondRow?.rowKey)
        assertEquals(0, secondRow?.itemIndex)
        assertEquals(1, secondRow?.itemCount)
    }

    @Test
    fun favoriteResourceFocusTarget_returnsNullForUnknownOrBlankVideo() {
        val resources = listOf(resource("v0"), resource("v1"))
        assertNull(favoriteResourceFocusTarget(7L, resources, "missing"))
        assertNull(favoriteResourceFocusTarget(7L, resources, null))
        assertNull(favoriteResourceFocusTarget(7L, emptyList(), "v0"))
    }

    @Test
    fun bangumiFocusTarget_mapsSelectedVideoBackToItsPosterRow() {
        val videos = (0 until 6).map { video("b$it") } // 6 items -> rows [b0..b4], [b5]

        val firstRow = bangumiFocusTarget(videos = videos, selectedVideoId = "b3")
        assertEquals("bangumi-row-b0", firstRow?.rowKey)
        assertEquals(3, firstRow?.itemIndex)
        assertEquals(5, firstRow?.itemCount)

        val secondRow = bangumiFocusTarget(videos = videos, selectedVideoId = "b5")
        assertEquals("bangumi-row-b5", secondRow?.rowKey)
        assertEquals(0, secondRow?.itemIndex)
        assertEquals(1, secondRow?.itemCount)

        assertNull(bangumiFocusTarget(videos, "missing"))
        assertNull(bangumiFocusTarget(videos, null))
        assertNull(bangumiFocusTarget(emptyList(), "b0"))
    }

    @Test
    fun allMineSections_pinSavedViewportBeforeAndAfterFocusRequest() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        // No favorites-only flag remains: the restore is unconditional for every section.
        assertFalse(
            "the restore must not special-case Favorites with a favorites-only preserveViewport flag",
            source.contains("preserveViewport = selectedTab == AccountTab.Favorites"),
        )
        assertTrue(
            "the restore must call the unconditional requestSelectedContentFocus",
            source.contains("requestSelectedContentFocus()"),
        )

        val functionStart = source.indexOf("suspend fun requestSelectedContentFocus(): Boolean")
        assertTrue("requestSelectedContentFocus must exist", functionStart >= 0)
        val functionRegion = braceRegion(source, source.indexOf('{', functionStart))
        val firstPin = functionRegion.indexOf("listState.scrollToItem(restoreIndex, restoreOffset)")
        val lastPin = functionRegion.lastIndexOf("listState.scrollToItem(restoreIndex, restoreOffset)")
        assertTrue("saved viewport must be pinned before the focus request", firstPin >= 0)
        assertTrue(
            "saved viewport must be pinned after the focus request too",
            lastPin > firstPin &&
                functionRegion.indexOf("rowFocusState.requestSelectedItem()") in (firstPin + 1) until lastPin,
        )
        assertFalse(
            "the viewport-preserving restore path must never animate",
            functionRegion.contains("animateScrollToItem"),
        )
        // The no-selection fallback must also be non-animated (same as the Up-from-first-row path).
        assertTrue(
            "the no-selection fallback must scroll to the top non-animated before tab focus",
            functionRegion.contains("listState.scrollToItem(index = 0)"),
        )
    }

    @Test
    fun favoriteVideoCards_reuseTheHomeFeedCardRecipe() {
        val source = listOf(
            File("src/main/java/com/bili/tv/ui/screens/MineComponents.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/MineComponents.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/MineComponents.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/MineComponents.kt"),
        ).first { it.isFile }.readText().replace("\r\n", "\n")
        val gridStart = source.indexOf("internal fun LazyListScope.accountFavoriteResourceGrid")
        assertTrue("favorite resource grid must exist", gridStart >= 0)
        val gridRegion = braceRegion(source, source.indexOf('{', gridStart))

        assertTrue(
            "playable favorite resources must use the same FeedVideoCard as Home recommendations",
            gridRegion.contains("FeedVideoCard(") && !gridRegion.contains("titleHeight"),
        )
        assertFalse(
            "the old VideoCard-only duration badge options must not remain in the favorite grid",
            gridRegion.contains("showCornerLabelBackground = false"),
        )
    }

    @Test
    fun restoreEffect_selectsTheTargetRowForEveryMineSection() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        // History, bangumi and favorites each map the selected video back to its grid row inside
        // the same restore effect, so the saved viewport and the re-selected row key agree.
        assertTrue(source.contains("historyFocusTarget(loadedHistory, focusState.selectedVideoId, state.historyFrozenLayout)"))
        assertTrue(source.contains("bangumiFocusTarget(loadedBangumi, focusState.selectedVideoId)"))
        assertTrue(
            source.contains(
                "favoriteResourceFocusTarget(folder.id, favoriteResources, focusState.selectedVideoId)",
            ),
        )
        // A newly available target restarts restoration, while metadata-only updates do not.
        assertTrue(
            "the restore effect must key on target availability and row identity",
            source.contains("returnFocusTarget,\n        returnFocusReady,"),
        )
    }

    @Test
    fun upFromFirstRowScrollsToTopBeforeRequestingTabFocus() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        val functionStart = source.indexOf("suspend fun focusSelectedTabAtTop()")
        assertTrue("focusSelectedTabAtTop must exist", functionStart >= 0)
        val functionRegion = braceRegion(source, source.indexOf('{', functionStart))
        val scrollIndex = functionRegion.indexOf("listState.scrollToItem(index = 0)")
        val focusIndex = functionRegion.indexOf("requestFocusConfirmed(")
        assertTrue(
            "pressing Up from the first row must first scroll to the top non-animated, then request tab focus",
            scrollIndex in 0 until focusIndex,
        )
        assertTrue(
            "the tab fallback must confirm that focus actually landed",
            functionRegion.contains("focusedTab == selectedTab"),
        )
        assertFalse(
            "the Up-from-first-row path must never animate",
            functionRegion.contains("animateScrollToItem"),
        )
        assertTrue(
            "the tab bar must be wired to the first row of every section",
            source.contains("onFirstRowUpFocusRequested = ::focusSelectedTabAtTop"),
        )
    }

    @Test
    fun secondRowUpToBangumiFirstRowUsesSmoothBottomAlignedHelperWithoutScrollToItemZero() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        // AccountContent's row-transition wiring must special-case an Up landing on the Bangumi
        // first row WITHOUT teleporting to item 0: the beta05 scrollToItem(0) both flashed the
        // viewport and clipped the first row's subtitle at the screen bottom. The landing must
        // instead delegate to the dedicated bottom-aligned smooth helper. History/Favorites keep
        // the animated content-anchor transition.
        val wiringStart = source.indexOf("animateRowIntoView = { fromKey, rowKey ->")
        assertTrue("AccountContent row-transition wiring must exist", wiringStart >= 0)
        val wiringRegion = braceRegion(source, source.indexOf('{', wiringStart))

        assertTrue(
            "second-row Up landing on the Bangumi first row must use the smooth bottom-aligned helper",
            wiringRegion.contains("landPosterFirstRowIntoView(targetIndex)"),
        )
        assertTrue(
            "the smooth-landing boundary must be wired for both poster tabs",
            wiringRegion.contains("posterTab"),
        )
        assertTrue(
            "the boundary must fire only when the target row is the first focus row",
            wiringRegion.contains("rowKey == firstRowKey"),
        )
        assertFalse(
            "the Bangumi first-row landing must never teleport with scrollToItem(index = 0)",
            wiringRegion.contains("listState.scrollToItem(index = 0)"),
        )
        assertFalse(
            "the Bangumi first-row landing must never be a two-phase animated scroll",
            wiringRegion.contains("animateScrollToItem"),
        )
        assertTrue(
            "History/Favorites cross-row moves must keep the animated content-anchor transition",
            wiringRegion.contains("listState.animateContentRowIntoView(targetIndex)"),
        )
    }

    @Test
    fun bothBangumiFirstRowEntryPathsShareTheSameBottomAlignedLanding() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        // One shared landing helper must exist for both ways focus can enter the Bangumi first
        // poster row. It must delegate to the dedicated bottom-aligned animateBangumiFirstRowIntoView
        // and must never use the generic content-anchor scroll or the beta05 scrollToItem(0) teleport.
        val helperStart = source.indexOf("suspend fun landPosterFirstRowIntoView")
        assertTrue("the shared Bangumi first-row landing helper must exist", helperStart >= 0)
        val helperRegion = braceRegion(source, source.indexOf('{', helperStart))
        assertTrue(
            "the shared helper must delegate to the dedicated bottom-aligned scroll helper",
            helperRegion.contains("listState.animateBangumiFirstRowIntoView(targetIndex)"),
        )
        assertFalse(
            "the shared helper must never use the generic content-anchor scroll",
            helperRegion.contains("scrollContentRowIntoView"),
        )
        assertFalse(
            "the shared helper must never teleport to the absolute top",
            helperRegion.contains("scrollToItem(index = 0)"),
        )

        // Second-row Up (row-transition wiring) must route through the same helper.
        val wiringStart = source.indexOf("animateRowIntoView = { fromKey, rowKey ->")
        assertTrue("AccountContent row-transition wiring must exist", wiringStart >= 0)
        val wiringRegion = braceRegion(source, source.indexOf('{', wiringStart))
        assertTrue(
            "second-row Up must call the shared Bangumi first-row landing helper",
            wiringRegion.contains("landPosterFirstRowIntoView(targetIndex)"),
        )
        assertTrue(
            "the Up wiring must fire only for the shared poster first row",
            wiringRegion.contains("posterTab") &&
                wiringRegion.contains("rowKey == firstRowKey") &&
                wiringRegion.contains("fromIndex > targetIndex"),
        )

        // Tab/标题 Down must route through the same helper: animate the identical landing, then
        // hand focus to the first card (never the generic content-anchor or transition scrolls).
        val downHandlerStart = source.indexOf("suspend fun focusPosterFirstRowFromTabDown")
        assertTrue("the Bangumi tab-Down handler must exist", downHandlerStart >= 0)
        val downHandlerRegion = braceRegion(source, source.indexOf('{', downHandlerStart))
        assertTrue(
            "tab Down must call the same shared Bangumi first-row landing helper",
            downHandlerRegion.contains("landPosterFirstRowIntoView(targetIndex)"),
        )
        assertFalse(
            "tab Down must never use the generic content-anchor scroll",
            downHandlerRegion.contains("scrollContentRowIntoView"),
        )
        assertFalse(
            "tab Down must never use the generic animated content transition",
            downHandlerRegion.contains("animateContentRowIntoView"),
        )
        assertTrue(
            "tab Down must hand focus to the first row card after the landing",
            downHandlerRegion.contains("rowFocusState.requestRow(firstRowKey)"),
        )

        // The tab bar must be wired to the handler, Bangumi-only, and the handler must resolve
        // the first focus row from the same row index table as the Up wiring.
        assertTrue(
            "the tab bar must route a Down into the Bangumi first row",
            source.contains("::focusPosterFirstRowFromTabDown"),
        )
        assertTrue(
            "the Bangumi Down wiring must be active only when the Bangumi tab has rows",
            source.contains("selectedTab == AccountTab.Bangumi") &&
                source.contains("focusRows.keys.firstOrNull() != null"),
        )
        assertTrue(
            "the Down handler must resolve the first row through focusRows.itemIndices",
            downHandlerRegion.contains("focusRows.itemIndices[firstRowKey]"),
        )
    }

    @Test
    fun bangumiFirstRowLandingDelta_cardBottomOverflowScrollsUpToFullyVisible() {
        // The first-row card bottom overflows the content viewport end (the exact beta05 state:
        // absolute top stacks profile/tabs/heading above the tall poster row). The single delta
        // must scroll the content up by exactly the overflow so the whole card — poster, title
        // and the "看到…" subtitle — becomes fully visible again.
        assertEquals(
            120,
            bangumiFirstRowLandingDelta(
                itemOffset = 300,
                itemSize = 470,
                viewportStart = 0,
                viewportEnd = 650,
            ),
        )
    }

    @Test
    fun bangumiFirstRowLandingDelta_enoughSpaceReturnsZero() {
        // The whole first row (title + subtitle) is already inside the viewport: no scroll at
        // all — the viewport must never be touched when the card fits.
        assertEquals(
            0,
            bangumiFirstRowLandingDelta(
                itemOffset = 40,
                itemSize = 470,
                viewportStart = 0,
                viewportEnd = 650,
            ),
        )
        // Bottom exactly on the viewport end is still "enough space".
        assertEquals(
            0,
            bangumiFirstRowLandingDelta(
                itemOffset = 180,
                itemSize = 470,
                viewportStart = 0,
                viewportEnd = 650,
            ),
        )
    }

    @Test
    fun bangumiFirstRowLandingDelta_rowAboveViewportScrollsUpToBottomAlignedReveal() {
        // Second-row Up: the first row is still above the viewport. One negative delta scrolls
        // up until the row bottom rests exactly on the viewport end — the position that shows
        // the whole card while revealing as much of the profile/tabs above as physically
        // possible (scrolling further would push the card bottom past the viewport and clip the
        // subtitle again).
        assertEquals(
            -680,
            bangumiFirstRowLandingDelta(
                itemOffset = -500,
                itemSize = 470,
                viewportStart = 0,
                viewportEnd = 650,
            ),
        )
    }

    @Test
    fun bangumiFirstRowHelper_animatesOnceWithTvEasingAndNeverScrollsToItemZero() {
        val source = pagingSourceFile().readText()

        val helperStart = source.indexOf(
            "internal suspend fun LazyListState.animateBangumiFirstRowIntoView",
        )
        assertTrue("the smooth Bangumi first-row helper must exist", helperStart >= 0)
        val helperRegion = braceRegion(source, source.indexOf('{', helperStart))

        assertEquals(
            "the helper must move the viewport with exactly one animateScrollBy",
            1,
            Regex("animateScrollBy").findAll(helperRegion).count(),
        )
        assertFalse(
            "the helper must never teleport with scrollToItem(index = 0)",
            helperRegion.contains("scrollToItem(index = 0)"),
        )
        assertFalse(
            "the helper must never fall back to a second animated scroll (no two-phase animation)",
            helperRegion.contains("animateScrollToItem"),
        )
        assertTrue(
            "the helper must animate with the fixed 280ms Bangumi duration and the project TV focus easing",
            helperRegion.contains(
                "tween(TV_BANGUMI_FIRST_ROW_SCROLL_DURATION_MS, easing = TvFocusScrollEasing)",
            ),
        )
        assertTrue(
            "the Bangumi first-row scroll duration constant must stay pinned at 280ms",
            source.contains("TV_BANGUMI_FIRST_ROW_SCROLL_DURATION_MS = 280"),
        )
    }

    @Test
    fun favoriteFolderContent_isCachedAcrossPlayerReturn() {
        val source = sourceFile().readText().replace("\r\n", "\n")

        val effectStart = source.indexOf(
            "suspend fun refreshFavoriteFolderIfNeeded(folder: FavoriteFolder, force: Boolean = false) {",
        )
        assertTrue("folder-videos refresh helper must exist", effectStart >= 0)
        val effectRegion = braceRegion(source, source.indexOf('{', effectStart))
        assertTrue(
            "already-loaded folder videos must skip the reload so the first frame matches click-to-play",
            effectRegion.contains("!force && sameFolder && !shouldRefreshMineTab"),
        )
        assertTrue(
            "the loaded folder id must be recorded after a successful load",
            effectRegion.contains("state.loadedFavoriteFolderId = folder.id"),
        )
        assertTrue(
            "refreshing the same folder must keep the old cards on screen",
            effectRegion.contains("if (!sameFolder) {\n                state.favoriteResourcesState.value = emptyList()"),
        )
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Cannot locate MineScreen.kt from " +
                    System.getProperty("user.dir"),
            )
    }

    private fun pagingSourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/components/PagingSupport.kt"),
            File("app/src/main/java/com/bili/tv/ui/components/PagingSupport.kt"),
            File("../src/main/java/com/bili/tv/ui/components/PagingSupport.kt"),
            File("../app/src/main/java/com/bili/tv/ui/components/PagingSupport.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Cannot locate PagingSupport.kt from " +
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
        error("unbalanced braces in AccountPlaceholderScreens.kt")
    }
}
