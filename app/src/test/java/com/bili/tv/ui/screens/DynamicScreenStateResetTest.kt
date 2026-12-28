package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the Dynamic page's stale-viewport bug: after switching the selected UP
 * (to another creator, back to 全部动态, or revisiting an old creator) the right-side video list
 * used to replay the target's previous scroll position instead of composing its first frame at
 * the top, because rememberLazyListState under key(selectedCreatorKey) can restore the old
 * index/offset and the shared StableFocusRowState can pull back the old row. The fix makes
 * DynamicScreenState.selectCreator clear the selected/focused video, row selection and viewport
 * synchronously on every real switch AND bump a viewport identity that participates in the grid's
 * composition key, so the new target gets a fresh saveable slot and starts at index 0. Only the
 * Detail/Player return path (which never calls selectCreator) keeps the identity and restores the
 * video focus and original viewport.
 */
class DynamicScreenStateResetTest {

    private fun dirtyState(state: DynamicScreenState, key: String?): DynamicScreenState {
        state.selectedCreatorKeyState.value = key
        // Simulate a browsed feed: a row selection plus the tracked viewport/focus markers.
        state.rowFocusState.configure(
            rowKeys = listOf("row-1", "row-2"),
            ensureRowVisible = {},
            animateRowIntoView = { _, _ -> },
        )
        state.rowFocusState.selectItem(key = "row-1", index = 2, itemCount = 4)
        state.selectedVideoId = "video-42"
        state.focusedVideoId = "video-42"
        state.firstVisibleItemIndex = 7
        state.firstVisibleItemScrollOffset = 320
        state.restoreVideoFocus = true
        return state
    }

    @Test
    fun selectCreator_realSwitchClearsSelectionAndBumpsViewportRevision() {
        val state = dirtyState(DynamicScreenState(), key = null)

        state.selectCreator("upA")

        assertEquals("creator key must switch", "upA", state.selectedCreatorKeyState.value)
        assertNull("selected video must be cleared", state.selectedVideoId)
        assertNull("focused video must be cleared", state.focusedVideoId)
        assertEquals("viewport must start at the first item", 0, state.firstVisibleItemIndex)
        assertEquals("viewport offset must be zero", 0, state.firstVisibleItemScrollOffset)
        assertFalse("restoreVideoFocus must be cleared for a UP switch", state.restoreVideoFocus)
        assertFalse(
            "row selection must be cleared so the new grid composes at the top",
            state.rowFocusState.hasSelectedItem(),
        )
        assertEquals(
            "each real switch must produce a fresh saveable viewport identity",
            1,
            state.viewportRevision,
        )
    }

    @Test
    fun selectCreator_sameKeyIsNoop_preservesExistingState() {
        val state = dirtyState(DynamicScreenState(), key = "upA")

        state.selectCreator("upA")

        assertEquals("re-selecting the current UP must not re-reset", 0, state.viewportRevision)
        assertEquals("video selection must survive a same-key no-op", "video-42", state.selectedVideoId)
        assertEquals("viewport must survive a same-key no-op", 7, state.firstVisibleItemIndex)
        assertTrue("row selection must survive a same-key no-op", state.rowFocusState.hasSelectedItem())
    }

    /**
     * The exact reported scenario: the user browses UP A deep (row 7), switches to UP B, then
     * revisits UP A. The revisit is a real switch and must get a NEW viewport identity (revision
     * 2, not 1) so the grid composes under a fresh saveable slot and cannot restore UP A's old
     * index/offset on its first frame.
     */
    @Test
    fun selectCreator_revisitingOldUpGetsFreshViewportIdentity() {
        val state = dirtyState(DynamicScreenState(), key = "upA")
        val firstVisitRevision = state.viewportRevision

        state.selectCreator("upB")
        state.selectCreator("upA")

        assertEquals(0, firstVisitRevision)
        assertEquals(
            "revisiting an old UP must bump the revision so rememberSaveable cannot restore the old list",
            2,
            state.viewportRevision,
        )
        assertNull("revisit must clear the stale selected video", state.selectedVideoId)
        assertEquals("revisit must compose at the first item", 0, state.firstVisibleItemIndex)
        assertEquals("revisit must compose with zero offset", 0, state.firstVisibleItemScrollOffset)
        assertFalse("revisit must not carry an abandoned restore marker", state.restoreVideoFocus)
        assertFalse("revisit must clear the stale row selection", state.rowFocusState.hasSelectedItem())
    }

    @Test
    fun selectCreator_backToAllFeedGetsFreshViewportIdentity() {
        val state = dirtyState(DynamicScreenState(), key = "upA")

        state.selectCreator(null)

        assertEquals("全部动态 must be selected", null, state.selectedCreatorKeyState.value)
        assertEquals(
            "switching back to 全部动态 must bump the revision",
            1,
            state.viewportRevision,
        )
        assertNull("全部动态 must clear the stale selected video", state.selectedVideoId)
        assertEquals(
            "全部动态's own restore viewport must be cleared so its first frame is at the top",
            0,
            state.firstVisibleItemIndex,
        )
        assertEquals("全部动态 offset must be zero", 0, state.firstVisibleItemScrollOffset)
        assertFalse("全部动态 must not restore video focus", state.restoreVideoFocus)
    }

    /**
     * The Detail/Player return path never calls selectCreator, so every restore marker and the
     * viewport identity must survive untouched: returning from a video to the CURRENT target keeps
     * the same saveable slot and scrolls back to the exact position.
     */
    @Test
    fun selectCreator_notCalled_preservesDetailPlayerReturnRestore() {
        val state = dirtyState(DynamicScreenState(), key = "upA")

        // Returning from Detail/Player: no UP switch happened, selectCreator is never invoked.

        assertTrue("video-return restore marker must survive", state.restoreVideoFocus)
        assertEquals("video-return restore target must survive", "video-42", state.selectedVideoId)
        assertEquals("video-return viewport must survive", 7, state.firstVisibleItemIndex)
        assertEquals("video-return offset must survive", 320, state.firstVisibleItemScrollOffset)
        assertTrue("video-return row selection must survive", state.rowFocusState.hasSelectedItem())
        assertEquals(
            "the identity must stay unchanged so the grid slot is the same and restores",
            0,
            state.viewportRevision,
        )
    }

    /**
     * Source-structure guard: DynamicFeedGrid must be composed under a key that includes both the
     * selected creator and the viewport revision — a fresh revision on every real switch gives the
     * new target a fresh saveable slot, which is what fixes the stale-viewport restore.
     */
    @Test
    fun dynamicFeedGridKey_mustIncludeSelectedCreatorAndViewportRevision() {
        val source = sourceFile().readText()

        val gridIndex = source.indexOf("DynamicFeedGrid(")
        assertTrue("DynamicFeedGrid must exist", gridIndex >= 0)
        val keyStart = source.lastIndexOf("key(", gridIndex)
        assertTrue("the grid must be wrapped in a key(...) block", keyStart >= 0)
        val keyOpenBrace = source.indexOf('{', keyStart)
        assertTrue("the key call must open a block", keyOpenBrace >= 0)
        val keyCallText = source.substring(keyStart, keyOpenBrace)
        assertTrue(
            "the grid key must include the selected creator",
            keyCallText.contains("selectedCreatorKey"),
        )
        assertTrue(
            "the grid key must include the viewport revision so every UP switch gets a fresh identity",
            keyCallText.contains("state.viewportRevision"),
        )
        val keyBlock = braceRegion(source, keyOpenBrace)
        assertTrue("the key block must wrap DynamicFeedGrid", keyBlock.contains("DynamicFeedGrid("))
    }

    @Test
    fun dynamicFeedListState_mustUseFreshNonSaveableViewportInstance() {
        val source = sourceFile().readText()
        val functionStart = source.indexOf("private fun DynamicFeedGrid(")
        assertTrue("DynamicFeedGrid definition must exist", functionStart >= 0)
        val functionRegion = braceRegion(source, source.indexOf('{', functionStart))
        val listStateStart = functionRegion.indexOf("val listState = remember(")
        assertTrue(
            "the list state must use a plain remembered instance that cannot restore a stale saveable slot",
            listStateStart >= 0,
        )
        val listStateOpenBrace = functionRegion.indexOf('{', listStateStart)
        val listStateCall = functionRegion.substring(listStateStart, listStateOpenBrace)
        assertTrue("the instance must be scoped to the selected viewport", listStateCall.contains("viewportKey"))
        assertTrue(
            "the instance must be replaced by every real creator switch",
            listStateCall.contains("state.viewportRevision"),
        )
        assertTrue("the viewport must be created as a new LazyListState", functionRegion.contains("LazyListState("))
        assertFalse(
            "DynamicFeedGrid must not use rememberSaveable because restored values can predate its inputs",
            functionRegion.contains("rememberSaveable("),
        )
    }

    @Test
    fun emptyCreatorFeed_mustNotComposeLoadMoreAsInitialLazyListAnchor() {
        val source = sourceFile().readText()
        val functionStart = source.indexOf("private fun DynamicFeedGrid(")
        assertTrue("DynamicFeedGrid definition must exist", functionStart >= 0)
        val functionRegion = braceRegion(source, source.indexOf('{', functionStart))
        val emptyGuard = functionRegion.indexOf("if (rows.isEmpty())")
        val lazyColumn = functionRegion.indexOf("LazyColumn(")
        assertTrue("empty rows must have an explicit pre-list loading state", emptyGuard >= 0)
        assertTrue("DynamicFeedGrid must still compose a LazyColumn once rows exist", lazyColumn >= 0)
        assertTrue(
            "the empty guard must return before LazyColumn can anchor on dynamic-load-more",
            emptyGuard < lazyColumn,
        )
        val guardRegion = braceRegion(functionRegion, functionRegion.indexOf('{', emptyGuard))
        assertTrue("the empty loading branch must leave the composable", guardRegion.contains("return"))
        assertFalse(
            "the initial empty branch must not compose the keyed load-more item",
            guardRegion.contains("item(key = \"dynamic-load-more\")"),
        )
    }

    /** Source-structure guard: the revision bump must live inside selectCreator. */
    @Test
    fun selectCreator_mustBumpViewportRevision() {
        val source = sourceFile().readText()

        val selectStart = source.indexOf("internal fun selectCreator")
        assertTrue("selectCreator must exist", selectStart >= 0)
        val selectRegion = braceRegion(source, source.indexOf('{', selectStart))
        assertTrue(
            "selectCreator must bump the viewport revision for every real switch",
            selectRegion.contains("viewportRevision++"),
        )
    }

    @Test
    fun mineContentMustRejectOutgoingViewportWritesAfterAReset() {
        val source = sourceFile().readText() + "\n" + listOf(
            File("src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/MineScreen.kt"),
        ).first { it.isFile }.readText()
        assertTrue(source.contains("val ownedViewportRevision = focusState.rootViewportRevision"))
        assertTrue(source.contains("focusState.rootViewportRevision == ownedViewportRevision"))
        assertTrue(source.contains("if (returnFocusTarget == null)"))
        assertTrue(source.contains("val terminalWithoutAccount ="))
        assertTrue(source.contains("val terminalWithoutContent ="))
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Cannot locate DynamicScreen.kt from " +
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
