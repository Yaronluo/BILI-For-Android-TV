package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the "我的 > 我的追番" stale-viewport bug: re-entering Mine from another root
 * page (or switching back to a previously browsed account tab) used to replay the old scroll
 * position for one frame and then jump to the top with a visible animation, because the reset ran
 * inside a LaunchedEffect after the first frame. The fix resets the target section's
 * focus/viewport state synchronously *before* the root switch / tab switch and gives the section a
 * fresh saveable identity (rootViewportRevision), so the first frame composes at index 0 and the
 * pendingTabFocus top positioning is a non-animated scrollToItem.
 */
class MineScreenStateResetTest {

    private fun dirtySection(state: MineScreenState, section: MineSection): MineSectionFocusState {
        val focusState = state.focusState(section)
        // Simulate a row selection as it exists after browsing the section.
        focusState.rowFocusState.configure(
            rowKeys = listOf("row-1", "row-2"),
            ensureRowVisible = {},
            animateRowIntoView = { _, _ -> },
        )
        focusState.rowFocusState.selectItem(key = "row-1", index = 2, itemCount = 4)
        focusState.selectedVideoId = "video-42"
        focusState.firstVisibleItemIndex = 7
        focusState.firstVisibleItemScrollOffset = 320
        focusState.restoreVideoFocus = true
        return focusState
    }

    @Test
    fun resetFocusForRootEntry_clearsSectionFocusAndBumpsViewportRevision() {
        val state = MineScreenState()
        dirtySection(state, MineSection.BANGUMI)

        state.resetFocusForRootEntry(MineSection.BANGUMI)

        val focusState = state.focusState(MineSection.BANGUMI)
        assertNull("selected video must be cleared", focusState.selectedVideoId)
        assertEquals("viewport must start at the first item", 0, focusState.firstVisibleItemIndex)
        assertEquals("viewport offset must be zero", 0, focusState.firstVisibleItemScrollOffset)
        assertFalse("restoreVideoFocus must be cleared for a root entry", focusState.restoreVideoFocus)
        assertFalse(
            "row selection must be cleared so the section composes at the top",
            focusState.rowFocusState.hasSelectedItem(),
        )
        assertEquals(
            "each root entry must produce a fresh saveable viewport identity",
            1,
            focusState.rootViewportRevision,
        )
    }

    @Test
    fun resetFocusForRootEntry_preservesOtherSectionsForVideoReturnRestore() {
        val state = MineScreenState()
        // The user is mid-video in History: restoreVideoFocus must survive so returning from the
        // player restores the exact position instead of jumping to the top.
        val history = dirtySection(state, MineSection.HISTORY)
        dirtySection(state, MineSection.BANGUMI)

        state.resetFocusForRootEntry(MineSection.BANGUMI)

        assertSame(
            "reset must not swap the focus-state instance of the other section",
            history,
            state.focusState(MineSection.HISTORY),
        )
        assertEquals("video-return target must survive", "video-42", history.selectedVideoId)
        assertEquals("video-return viewport must survive", 7, history.firstVisibleItemIndex)
        assertEquals("video-return offset must survive", 320, history.firstVisibleItemScrollOffset)
        assertTrue(
            "restoreVideoFocus must survive for the Detail/Player return path",
            history.restoreVideoFocus,
        )
        assertTrue(
            "row selection must survive for the other section",
            history.rowFocusState.hasSelectedItem(),
        )
        assertEquals(
            "untouched section keeps its own revision",
            0,
            history.rootViewportRevision,
        )
    }

    @Test
    fun resetFocusForRootEntry_eachRootEntryGetsAFreshViewportIdentity() {
        val state = MineScreenState()

        state.resetFocusForRootEntry(MineSection.BANGUMI)
        val firstRevision = state.focusState(MineSection.BANGUMI).rootViewportRevision

        state.resetFocusForRootEntry(MineSection.BANGUMI)
        val secondRevision = state.focusState(MineSection.BANGUMI).rootViewportRevision

        assertEquals(1, firstRevision)
        assertEquals(
            "a second root entry must bump the revision so rememberSaveable does not restore the old list",
            firstRevision + 1,
            secondRevision,
        )
    }

    @Test
    fun resetFocusForRootEntry_repeatedResetStaysCleanAtTop() {
        val state = MineScreenState()
        dirtySection(state, MineSection.HISTORY)

        state.resetFocusForRootEntry(MineSection.HISTORY)
        state.resetFocusForRootEntry(MineSection.HISTORY)

        val focusState = state.focusState(MineSection.HISTORY)
        assertNull(focusState.selectedVideoId)
        assertEquals(0, focusState.firstVisibleItemIndex)
        assertEquals(0, focusState.firstVisibleItemScrollOffset)
        assertFalse(focusState.restoreVideoFocus)
        assertFalse(focusState.rowFocusState.hasSelectedItem())
    }

    /**
     * The exact reported scenario: the user browses BANGUMI deep, leaves Mine for another root
     * page, returns to Mine (which composes HISTORY first, resetting only HISTORY), then selects
     * the BANGUMI tab. By the time BANGUMI composes, its focus state must already be clean at the
     * top with a fresh viewport identity — the tab switch resets the target before onSectionChanged.
     */
    @Test
    fun tabSwitchAfterRootEntry_resetsTargetBeforeComposition() {
        val state = MineScreenState()
        dirtySection(state, MineSection.BANGUMI)

        state.resetFocusForRootEntry(MineSection.HISTORY)
        state.resetFocusForTabSwitch(MineSection.BANGUMI)

        val target = state.focusState(MineSection.BANGUMI)
        assertEquals("target must compose at the first item", 0, target.firstVisibleItemIndex)
        assertEquals("target must compose with zero offset", 0, target.firstVisibleItemScrollOffset)
        assertFalse("target must have no stale row selection", target.rowFocusState.hasSelectedItem())
        assertNull("target must have no stale selected video", target.selectedVideoId)
        assertFalse(
            "target must not carry an abandoned restore marker",
            target.restoreVideoFocus,
        )
        assertEquals(
            "tab switch must bump the target revision so the composition gets a fresh viewport identity",
            1,
            target.rootViewportRevision,
        )
    }

    /**
     * Guard for the "wrong path": the section currently shown on Mine (the one that may hold a
     * live Detail/Player back-restore) must never be reset when the user switches to another tab.
     */
    @Test
    fun resetFocusForTabSwitch_neverTouchesActiveSectionVideoReturnRestore() {
        val state = MineScreenState()
        val history = dirtySection(state, MineSection.HISTORY)
        dirtySection(state, MineSection.BANGUMI)

        state.resetFocusForTabSwitch(MineSection.BANGUMI)

        assertSame(
            "tab switch must not swap the active section's focus-state instance",
            history,
            state.focusState(MineSection.HISTORY),
        )
        assertTrue("active section restore marker must survive", history.restoreVideoFocus)
        assertEquals("active section restore target must survive", "video-42", history.selectedVideoId)
        assertEquals("active section viewport must survive", 7, history.firstVisibleItemIndex)
        assertEquals("active section offset must survive", 320, history.firstVisibleItemScrollOffset)
        assertTrue("active section row selection must survive", history.rowFocusState.hasSelectedItem())
        assertEquals("active section revision must stay unchanged", 0, history.rootViewportRevision)
    }

    /**
     * Source-structure guard for the tab-switch path: AccountContent's onSelect must reset the
     * target section before onSectionChanged, and the pendingTabFocus top positioning must be a
     * non-animated scrollToItem — an animateScrollToItem would replay a visible bottom-to-top jump
     * from the stale viewport that the synchronous reset now prevents.
     */
    @Test
    fun tabSwitchPath_mustResetTargetBeforeSectionChange_andNeverAnimateToTop() {
        val source = sourceFile().readText()

        val onSelectStart = source.indexOf("onSelect = { tab ->")
        assertTrue("account tab bar onSelect must exist", onSelectStart >= 0)
        val onSelectRegion = braceRegion(source, source.indexOf('{', onSelectStart))
        val resetCall = onSelectRegion.indexOf("resetFocusForTabSwitch(section)")
        val sectionChange = onSelectRegion.indexOf("onSectionChanged(section)")
        assertTrue("tab switch must reset the target section", resetCall >= 0)
        assertTrue("tab switch must change the section", sectionChange >= 0)
        assertTrue(
            "target reset must happen before onSectionChanged so the first frame composes at the top",
            resetCall < sectionChange,
        )

        val effectStart = source.indexOf("LaunchedEffect(pendingTabFocus, selectedTab)")
        assertTrue("pendingTabFocus LaunchedEffect must exist", effectStart >= 0)
        val effectRegion = braceRegion(source, source.indexOf('{', effectStart))
        assertFalse(
            "pendingTabFocus top positioning must never animateScrollToItem",
            effectRegion.contains("animateScrollToItem"),
        )
        assertTrue(
            "pendingTabFocus top positioning must use non-animated scrollToItem(index = 0)",
            effectRegion.contains("listState.scrollToItem(index = 0)"),
        )
    }

    /**
     * 历史方案B冻结生命周期：冻结后播放已有条目必须原位更新、新条目只追加末尾，冻结期间
     * 列表顺序（也是用户可见顺序）不得改变；解除冻结后按 watchedAt 倒序，最新项到首位。
     */

    private fun historyVideo(id: String, watchedAt: Long) = VideoItem(
        id = id,
        title = id,
        subtitle = "",
        description = "",
        duration = "24:00",
        category = "观看历史",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = "BV-$id",
        isPgc = false,
        watchedAt = watchedAt,
        durationSeconds = 1_440,
    )

    private fun assertHistoryIds(state: MineScreenState, vararg ids: String) {
        assertEquals(
            "historyState 条目顺序",
            ids.toList(),
            state.historyState.value.map { it.id },
        )
    }

    @Test
    fun historyFreeze_playbackUpdatesExistingInPlaceAndAppendsNewIdentity() {
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = 100),
            historyVideo("B", watchedAt = 50),
            historyVideo("C", watchedAt = 10),
        )

        state.freezeHistoryOrder()
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        assertTrue("播放历史条目期间必须保持冻结", state.historyOrderFrozen)
        assertHistoryIds(state, "A", "B", "C")
        assertTrue("B 的 watchedAt 必须更新为当前时间", state.historyState.value[1].watchedAt > 100L)
        assertEquals("B 的进度必须原位更新", 60L, state.historyState.value[1].progressSeconds)

        state.recordPlayback(
            video = historyVideo("D", watchedAt = 0),
            positionMs = 30_000,
            durationMs = 600_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 2,
        )
        assertHistoryIds(state, "A", "B", "C", "D")
    }

    @Test
    fun historyFreeze_unfreezeSortsNewestFirst() {
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = 100),
            historyVideo("B", watchedAt = 50),
            historyVideo("C", watchedAt = 10),
        )
        state.freezeHistoryOrder()
        assertNotNull("冻结必须捕获布局快照", state.historyFrozenLayout)
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        state.unfreezeHistoryOrder()

        assertFalse("解除冻结后标记必须清除", state.historyOrderFrozen)
        assertNull("解除冻结必须清空布局快照", state.historyFrozenLayout)
        assertHistoryIds(state, "B", "A", "C")
        assertTrue("解除冻结后最新项必须到首位", state.historyState.value.first().watchedAt > 100L)
    }

    @Test
    fun historyFreeze_repeatedPlayDoesNotRecaptureUpdatedWatchedAtLayout() {
        val state = MineScreenState()
        val oldDay = localDayStart(System.currentTimeMillis() / 1000L - 86_400L)
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = oldDay + 7_200L),
            historyVideo("B", watchedAt = oldDay + 3_600L),
        )

        state.freezeHistoryOrder()
        val firstLayout = requireNotNull(state.historyFrozenLayout)
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0L),
            positionMs = 60_000L,
            durationMs = 1_200_000L,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1L,
        )

        // The second click on the same old history item must keep the original date section. A
        // second capture would see B's updated watchedAt and incorrectly classify it as today.
        state.freezeHistoryOrder()

        assertEquals("重复播放不得重捕获冻结布局", firstLayout, state.historyFrozenLayout)
        assertEquals(
            listOf("A", "B"),
            historyDateSections(state.historyState.value, state.historyFrozenLayout)
                .flatMap { it.videos }
                .map(VideoItem::id),
        )
    }

    @Test
    fun historyFreeze_releasedByResetFocusForRootEntry() {
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = 100),
            historyVideo("B", watchedAt = 50),
            historyVideo("C", watchedAt = 10),
        )
        state.freezeHistoryOrder()
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )
        assertHistoryIds(state, "A", "B", "C")

        state.resetFocusForRootEntry(MineSection.HISTORY)

        assertFalse("root 重新进入必须解除冻结", state.historyOrderFrozen)
        assertNull("root 重新进入必须清空布局快照", state.historyFrozenLayout)
        assertHistoryIds(state, "B", "A", "C")
    }

    @Test
    fun historyFreeze_releasedByTabSwitchToOtherSection() {
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = 100),
            historyVideo("B", watchedAt = 50),
            historyVideo("C", watchedAt = 10),
        )
        state.freezeHistoryOrder()
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        state.resetFocusForTabSwitch(MineSection.BANGUMI)

        assertFalse("离开 History tab 必须解除冻结", state.historyOrderFrozen)
        assertNull("离开 History tab 必须清空布局快照", state.historyFrozenLayout)
        assertHistoryIds(state, "B", "A", "C")
    }

    @Test
    fun historyFreeze_switchBackToHistoryTabKeepsFrozenState() {
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = 100),
            historyVideo("B", watchedAt = 50),
            historyVideo("C", watchedAt = 10),
        )
        state.freezeHistoryOrder()
        assertNotNull("冻结必须捕获布局快照", state.historyFrozenLayout)

        // 从其它 tab 切回 History（并非离开 History），不得释放冻结。
        state.resetFocusForTabSwitch(MineSection.HISTORY)

        assertTrue("切回 History 不得解除冻结", state.historyOrderFrozen)
        assertNotNull("切回 History 必须保留布局快照", state.historyFrozenLayout)
        assertHistoryIds(state, "A", "B", "C")
    }

    /**
     * 结构断言：History 播放前必须开启冻结；刷新分支必须保序；冻结必须随
     * root 进入 / tab 切换 / contentKey 会话切换释放；显示与焦点映射必须跟随冻结顺序。
     */
    @Test
    fun historyPlayback_enablesFreezeBeforePlaying_andRefreshPreservesOrderWhenFrozen() {
        val source = sourceFile().readText()

        // History 播放路径：先冻结，再进入播放页。
        val playStart = source.indexOf("val playHistoryVideoWithRestore: (VideoItem) -> Unit = { video ->")
        assertTrue("playHistoryVideoWithRestore 必须存在", playStart >= 0)
        val playRegion = braceRegion(source, source.indexOf('{', playStart))
        val freezeIndex = playRegion.indexOf("state.freezeHistoryOrder()")
        val playIndex = playRegion.indexOf("onPlayHistoryVideo(video)")
        assertTrue("History 播放前必须开启冻结", freezeIndex in 0 until playIndex)
        assertFalse(
            "Bangumi/Favorites 的 openVideoWithRestore 不得冻结历史顺序",
            braceRegion(source, source.indexOf('{', source.indexOf("val openVideoWithRestore: (VideoItem) -> Unit = { video ->")))
                .contains("freezeHistoryOrder"),
        )

        // recordPlayback 冻结分支必须走保序合并。
        assertTrue(
            "recordPlayback 必须使用冻结保序合并",
            source.contains("mergePlaybackIntoHistoryFrozen("),
        )
        // 统一的 History tab refresh helper 必须保序。
        val refreshStart = source.indexOf(
            "suspend fun refreshHistoryIfNeeded(force: Boolean = false) {",
        )
        assertTrue("History refresh helper 必须存在", refreshStart >= 0)
        val refreshRegion = braceRegion(source, source.indexOf('{', refreshStart))
        assertTrue(
            "刷新成功分支必须使用冻结保序合并",
            refreshRegion.contains("mergeFreshHistoryPageFrozen(currentHistory, page.items)"),
        )
        assertTrue(
            "History refresh 必须按统一的 60 秒 Tab TTL 判断",
            refreshRegion.contains("shouldRefreshMineTab"),
        )
        // 内容首次加载/会话切换必须先释放冻结（针对 MineScreen 内的 contentKey effect：
        // DynamicScreen 也有同名 effect，必须定位 MineScreen 的那一个）。
        val mineScreenStart = source.indexOf("internal fun MineScreen(")
        assertTrue("MineScreen 必须存在", mineScreenStart >= 0)
        val mineScreenRegion = braceRegion(source, source.indexOf('{', mineScreenStart))
        val contentKeyStart = mineScreenRegion.indexOf("LaunchedEffect(contentKey) {")
        assertTrue("contentKey 加载 effect 必须存在", contentKeyStart >= 0)
        val contentKeyRegion = braceRegion(mineScreenRegion, mineScreenRegion.indexOf('{', contentKeyStart))
        assertTrue(
            "contentKey 切换（账号/session）必须释放冻结",
            contentKeyRegion.contains("state.unfreezeHistoryOrder()"),
        )
    }

    @Test
    fun historyFreeze_displayAndFocusMappingFollowFrozenOrder() {
        val source = sourceFile().readText()

        // 冻结必须捕获布局快照（播放前每个 id 的 dayStart + 原 section 顺序）。
        assertTrue(
            "freezeHistoryOrder 必须捕获布局快照",
            source.contains("historyFrozenLayout = HistoryFrozenLayout.capture(historyState.value)"),
        )
        // 三条显示/焦点路径（显示列表、accountFocusRows 行表、historyFocusTarget）必须共用
        // 同一冻结快照分组，而不是各自按 watchedAt 重分组：显示层传入同一快照，
        // historyFocusTarget 的两处调用（返回恢复 + 删除后接续焦点）也传入同一快照。
        assertTrue(
            "History 列表显示必须使用冻结快照",
            source.contains("frozenLayout = state.historyFrozenLayout"),
        )
        assertTrue(
            "historyFocusTarget 必须使用同一冻结快照",
            source.contains("historyFocusTarget(loadedHistory, focusState.selectedVideoId, state.historyFrozenLayout)"),
        )
        assertTrue(
            "accountFocusRows 行表必须使用同一冻结快照",
            source.contains("accountFocusRows(") && source.contains("frozenLayout = state.historyFrozenLayout"),
        )
        // 释放冻结必须清空快照。
        assertTrue(
            "unfreezeHistoryOrder 必须清空快照",
            source.contains("historyFrozenLayout = null"),
        )
    }

    /**
     * 跨日期分组回归：只有 historyOrderFrozen 布尔不足——已有条目 watchedAt 更新后
     * historyDateSections 会把它移到“今天”等新分组，物理 row 仍变化。冻结必须捕获播放前
     * 布局：已有条目即使跨日期更新仍留在原日期 section 原行。
     */
    @Test
    fun historyFreeze_snapshotKeepsExistingRowsInOriginalSectionsAcrossDateChange() {
        val state = MineScreenState()
        val now = System.currentTimeMillis() / 1000
        val yesterdayStart = localDayStart(now - 86_400L)
        val dayBeforeStart = localDayStart(now - 2 * 86_400L)
        // 未冻结的倒序布局：昨天 [A, C]，前天 [B]。
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = yesterdayStart + 7_200),
            historyVideo("C", watchedAt = yesterdayStart + 3_600),
            historyVideo("B", watchedAt = dayBeforeStart + 3_600),
        )

        state.freezeHistoryOrder()

        val frozen = requireNotNull(state.historyFrozenLayout) { "冻结必须捕获布局快照" }
        assertEquals(
            "快照必须记录每个 id 的原 dayStart",
            mapOf("A" to yesterdayStart, "C" to yesterdayStart, "B" to dayBeforeStart),
            frozen.idToDayStart,
        )
        assertEquals(
            "快照必须保留原 section 顺序",
            listOf(yesterdayStart, dayBeforeStart),
            frozen.sections.map { it.dayStart },
        )
        assertEquals(
            "快照必须保留原 section 内行序",
            listOf("A", "C"),
            frozen.sections[0].videos.map { it.id },
        )

        // B 播放后 watchedAt 变为“今天”：物理显示必须仍留在原“前天” section 原行。
        state.recordPlayback(
            video = historyVideo("B", watchedAt = 0),
            positionMs = 60_000,
            durationMs = 1_200_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        val sections = historyDateSections(state.historyState.value, state.historyFrozenLayout)
        assertEquals("已有条目跨日期更新不得改变 section 数量", 2, sections.size)
        assertEquals("昨天 section 内容与行序不变", listOf("A", "C"), sections[0].videos.map { it.id })
        assertEquals("B 仍留在原前天 section 原行", listOf("B"), sections[1].videos.map { it.id })
        assertTrue("B 的进度必须原位更新", state.historyState.value[2].progressSeconds == 60L)

        // 对照：同一列表无快照时按 watchedAt 会把 B 重排到“今天”首位（正是要修复的推移）。
        assertEquals(
            listOf("B"),
            historyDateSections(state.historyState.value, null).first().videos.map { it.id },
        )
    }

    /**
     * 冻结后新增 identity：按末尾追加，显示在所有原 section 之后的临时追加 section——即使
     * 日期与原 section 相同也不得插入原 section 推移后续行。
     */
    @Test
    fun historyFreeze_newIdentityAppendsAfterAllOriginalSectionsEvenWhenSameDate() {
        val state = MineScreenState()
        val now = System.currentTimeMillis() / 1000
        val todayStart = localDayStart(now)
        val yesterdayStart = localDayStart(now - 86_400L)
        // 未冻结布局：今天 [A, B]，昨天 [C]。
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = todayStart + 7_200),
            historyVideo("B", watchedAt = todayStart + 3_600),
            historyVideo("C", watchedAt = yesterdayStart + 7_200),
        )
        state.freezeHistoryOrder()
        assertNotNull("冻结必须捕获布局快照", state.historyFrozenLayout)

        // 冻结后播放全新视频 D（今天）：不得插入“今天”原 section，必须追加在所有原
        // section 之后（日期与今天原 section 相同也不得插入）。
        state.recordPlayback(
            video = historyVideo("D", watchedAt = 0),
            positionMs = 30_000,
            durationMs = 600_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        val sections = historyDateSections(state.historyState.value, state.historyFrozenLayout)
        assertEquals("原 section 不得被新增条目推移", 3, sections.size)
        assertEquals("今天原 section 内容与行序不变", listOf("A", "B"), sections[0].videos.map { it.id })
        assertEquals("昨天 section 内容与行序不变", listOf("C"), sections[1].videos.map { it.id })
        assertEquals("新增条目显示在最后的临时追加 section", listOf("D"), sections[2].videos.map { it.id })
        assertEquals(
            "追加 section 日期与今天原 section 相同也不得插入原 section",
            todayStart,
            sections[2].dayStart,
        )
        assertEquals("原今天 section 仍为首个 section", todayStart, sections[0].dayStart)
    }

    /**
     * 冻结追加 section 的 LazyColumn heading key 回归：冻结后新 identity 与原 section 同一天
     * 时，historyDateSections 会返回两个相同 dayStart 的 section（原 today + 临时追加 today）。
     * heading key 若只含 dayStart 会在 LazyColumn 产生重复 key；key 必须叠加 section 首个
     * video.id，保证同 dayStart 的两个 section key 不同且稳定，普通非冻结路径也稳定。
     */
    @Test
    fun historyFreeze_sameDaySectionsHaveDistinctHeadingKeys() {
        val now = System.currentTimeMillis() / 1000
        val todayStart = localDayStart(now)
        val yesterdayStart = localDayStart(now - 86_400L)
        // 未冻结布局：今天 [A, B]，昨天 [C]。
        val state = MineScreenState()
        state.historyState.value = listOf(
            historyVideo("A", watchedAt = todayStart + 7_200),
            historyVideo("B", watchedAt = todayStart + 3_600),
            historyVideo("C", watchedAt = yesterdayStart + 7_200),
        )
        state.freezeHistoryOrder()

        // 冻结后播放全新视频 D（今天）：临时追加 section 与今天原 section 共享 dayStart。
        state.recordPlayback(
            video = historyVideo("D", watchedAt = 0),
            positionMs = 30_000,
            durationMs = 600_000,
            finished = false,
            sessionRevision = 1,
            checkpointId = 1,
        )

        val sections = historyDateSections(state.historyState.value, state.historyFrozenLayout)
        assertEquals("原 today section 存在", todayStart, sections[0].dayStart)
        assertEquals("临时追加 section 与原 section 同 dayStart", todayStart, sections[2].dayStart)

        val headingKeys = sections.map { historySectionHeadingKey(it) }
        assertNotEquals(
            "同 dayStart 的两个 section heading key 必须不同",
            headingKeys[0],
            headingKeys[2],
        )
        assertEquals(
            "heading keys 必须全局唯一",
            headingKeys.size,
            headingKeys.distinct().size,
        )
        // key 必须同时包含 dayStart 与 section 首个 video.id。
        assertTrue(
            "heading key 必须包含 dayStart",
            headingKeys[0].contains(todayStart.toString()),
        )
        assertTrue(
            "heading key 必须包含 section 首个 video.id",
            headingKeys[0].contains("A"),
        )
        assertTrue(
            "追加 section key 必须包含其首个 video.id",
            headingKeys[2].contains("D"),
        )
        // 普通非冻结路径也稳定：同一 section 的 key 不随调用变化。
        assertEquals(
            "同一 section 的 heading key 必须稳定",
            headingKeys[0],
            historySectionHeadingKey(sections[0]),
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
