package com.bili.tv.ui.screens

import com.bili.tv.ui.components.StableFocusRowState
import com.bili.tv.ui.components.verticalTargetIndex
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for dynamic-grid focus navigation.
 *
 * Symptom A: in the 4-column dynamic video grid, long-pressing up/down from the second column
 * used to drift the column selection back to the first column while scrolling across rows,
 * because the vertical target index depended on transient row-center measurements (or an
 * item-count-relative fraction that boundary rows overwrote). The fix anchors every vertical
 * decision on a stable last-focused column index, and treats a row that was focused by a
 * vertical-move landing as a preserve-anchor row: its (possibly coerced) landing index never
 * rewrites the anchor, so short/boundary rows cannot distort it. The preserve-anchor marker is
 * cleared by definitive events only (focus leaving the row, a user horizontal selection,
 * unregistering the row, or a full selection reset) — never by move/cancel coroutine timing.
 *
 * Symptom B: pressing right from the global SideNavigation's Dynamic item must always enter the
 * spatially adjacent creator rail — the currently selected UP's item, or 全部动态 when none is
 * selected — and never the video grid. [DynamicScreenState.restoreCreatorRailFocusFromNav] is
 * the single suspend entry for that routing: it deterministically calls
 * [DynamicScreenState.requestSelectedCreatorFocus] with the selected creator key and never
 * consults [DynamicScreenState.requestSelectedVideoFocus] or the persisted selectedVideoId /
 * focusedVideoId (which survive grid browsing and used to make the right-from-nav target depend
 * on history). A selected UP targets exactly its own rail item — scrolling it into view first
 * when needed — and a null selected creator is passed through unchanged so the rail resolves it
 * to 全部动态. selectedVideoId is deliberately left untouched for the Detail/Player return
 * path. Returning from "查看全部已关注 UP" ([DynamicScreenState.restoreViewAllButtonFocus])
 * restores the view-all button instead of letting the sidebar grab focus.
 */
class DynamicFocusNavigationTest {

    // ------------------------------------------------------------------
    // Symptom A: pure column decision + StableFocusRowState column tracking
    // ------------------------------------------------------------------

    @Test
    fun verticalTargetIndex_keepsSecondColumnAcrossFourItemRows() {
        assertEquals(1, verticalTargetIndex(lastFocusedColumn = 1, targetItemCount = 4))
        // Any number of consecutive vertical steps on 4-item rows must stay in column 1.
        var column = 1
        repeat(100) { column = verticalTargetIndex(column, 4) }
        assertEquals(1, column)
    }

    @Test
    fun verticalTargetIndex_preservesColumnAcrossDifferentRowLengths() {
        // A 4-item row's column 1 stays column 1 in shorter rows too (until the row is too short).
        assertEquals(1, verticalTargetIndex(1, 4))
        assertEquals(1, verticalTargetIndex(1, 3))
        assertEquals(1, verticalTargetIndex(1, 2))
        assertEquals(0, verticalTargetIndex(1, 1))
    }

    @Test
    fun verticalTargetIndex_coercesOnlyToRealShortRowBoundary() {
        assertEquals(3, verticalTargetIndex(3, 4))
        assertEquals(2, verticalTargetIndex(3, 3))
        assertEquals(1, verticalTargetIndex(3, 2))
        assertEquals(0, verticalTargetIndex(3, 1))
        assertEquals(0, verticalTargetIndex(0, 0))
    }

    /**
     * State-level simulation of the reported scenario: second column (index 1), consecutive
     * vertical moves across several rows. The rows never measure their centers (exactly the
     * transient measurement gap that used to trigger the fraction fallback), so the target must
     * be derived purely from the stable last-focused column.
     */
    @Test
    fun consecutiveVerticalMoves_keepSecondColumnAcrossRows() {
        val state = StableFocusRowState()
        state.configure(
            rowKeys = listOf("r0", "r1", "r2", "r3", "r4"),
            ensureRowVisible = {},
            animateRowIntoView = { _, _ -> },
        )
        state.updateItemFocus("r0", index = 1, itemCount = 4, focused = true)
        assertEquals("first vertical target after focusing column 1", 1, state.verticalTargetIndex(4))

        state.updateItemFocus("r1", 1, 4, true)
        assertEquals(1, state.verticalTargetIndex(4))
        state.updateItemFocus("r2", 1, 4, true)
        assertEquals(1, state.verticalTargetIndex(4))
        state.updateItemFocus("r3", 1, 4, true)
        assertEquals(1, state.verticalTargetIndex(4))
        state.updateItemFocus("r4", 1, 4, true)
        assertEquals("after chained down moves the column must still be 1", 1, state.verticalTargetIndex(4))

        // And back up across the same rows.
        state.updateItemFocus("r3", 1, 4, true)
        assertEquals(1, state.verticalTargetIndex(4))
        state.updateItemFocus("r2", 1, 4, true)
        assertEquals(1, state.verticalTargetIndex(4))
        state.updateItemFocus("r1", 1, 4, true)
        assertEquals("after chained up moves the column must still be 1", 1, state.verticalTargetIndex(4))
    }

    /**
     * A temporarily unmeasured target row must never reset the column to 0: with no center
     * available the decision still keeps the last-focused column (coerced to real bounds).
     */
    @Test
    fun temporaryMissingCenterMeasurement_neverZerosColumn() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1"), {}, { _, _ -> })
        // r0 focuses column 1; r1 is registered but no onGloballyPositioned has run yet, so its
        // center list is entirely null — the state that used to drive the fraction fallback.
        state.updateItemFocus("r0", 1, 4, true)
        state.registerRow("r1", emptyList())
        assertEquals(1, state.verticalTargetIndex(4))
        assertEquals(1, state.verticalTargetIndex(4))
    }

    /**
     * Landing on a short boundary row coerces to its last index but must not distort the column
     * for the following full row: after row1 (2 items) at column 1, the next 4-item row must
     * still target column 1 (the old item-count-relative fraction turned this into 3, and a
     * reversed order into the reported drift back to 0).
     */
    @Test
    fun verticalMove_throughShortRow_doesNotDistortColumnForNextFullRow() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1", "r2"), {}, { _, _ -> })
        state.updateItemFocus("r0", 1, 4, true)
        state.updateItemFocus("r1", 1, 2, true)
        assertEquals("short row must coerce column 1 to its own boundary", 1, state.verticalTargetIndex(2))
        assertEquals("the following 4-item row must keep column 1", 1, state.verticalTargetIndex(4))
    }

    /**
     * The exact review repro: from a 4-item row's column 1 the user moves down onto a 1-item
     * row. The landing index (0) is the coerced landing of a vertical move — it must NOT rewrite
     * the stable preferred column — so moving back up to the 4-item row still targets column 1
     * instead of drifting back to the first column.
     */
    @Test
    fun verticalLanding_onSingleItemRow_preservesColumnForReturnToFullRow() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1"), {}, { _, _ -> })
        // User genuinely chose column 1 of the 4-item row.
        state.updateItemFocus("r0", index = 1, itemCount = 4, focused = true)
        assertEquals(1, state.verticalTargetIndex(4))

        // Down onto the 1-item row: the vertical move targets it and focus lands on its only item.
        state.markVerticalTarget("r1")
        state.updateItemFocus("r1", index = 0, itemCount = 1, focused = true)
        assertEquals(
            "a coerced vertical landing must not change the preferred column",
            1,
            state.verticalTargetIndex(4),
        )

        // Up back to the 4-item row: still targets column 1 and lands there.
        state.markVerticalTarget("r0")
        state.updateItemFocus("r0", index = 1, itemCount = 4, focused = true)
        assertEquals(
            "returning to the full row must restore column 1",
            1,
            state.verticalTargetIndex(4),
        )
    }

    /**
     * The second review repro: from a 4-item row's last column (3) down onto a 2-item row
     * (landing coerced to index 1), then back to the 4-item row must still target column 3.
     */
    @Test
    fun verticalLanding_onTwoItemRow_preservesLastColumnForReturnToFullRow() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1"), {}, { _, _ -> })
        state.updateItemFocus("r0", index = 3, itemCount = 4, focused = true)
        assertEquals(3, state.verticalTargetIndex(4))

        state.markVerticalTarget("r1")
        state.updateItemFocus("r1", index = 1, itemCount = 2, focused = true)
        assertEquals("the coerced short-row landing must keep column 3", 3, state.verticalTargetIndex(4))

        state.markVerticalTarget("r0")
        state.updateItemFocus("r0", index = 3, itemCount = 4, focused = true)
        assertEquals(
            "the last column must survive the short-row round trip",
            3,
            state.verticalTargetIndex(4),
        )
    }

    /**
     * Chained (queued) vertical moves: down through a 4-item row onto a 1-item row and then onto
     * the next 4-item row. Every landing is a vertical move, so the anchor must survive the
     * whole chain and the following full row must still target column 1.
     */
    @Test
    fun chainedVerticalMoves_throughShortRow_keepAnchorForFollowingFullRow() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1", "r2"), {}, { _, _ -> })
        state.updateItemFocus("r0", index = 1, itemCount = 4, focused = true)

        state.markVerticalTarget("r1")
        state.updateItemFocus("r1", index = 0, itemCount = 1, focused = true)
        state.markVerticalTarget("r2")
        state.updateItemFocus("r2", index = 1, itemCount = 4, focused = true)

        assertEquals(
            "the full row after the short row must still target column 1",
            1,
            state.verticalTargetIndex(4),
        )
    }

    /**
     * The preserve-anchor marker must end with definitive events, not coroutine timing: once
     * focus leaves the landing row (e.g. into the sidebar or another row), a later genuine focus
     * gain on the same row is a real column choice again and is adopted.
     */
    @Test
    fun verticalLandingMarker_isClearedWhenFocusLeavesTheRow() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1"), {}, { _, _ -> })
        state.updateItemFocus("r0", 1, 4, true)
        state.markVerticalTarget("r1")
        state.updateItemFocus("r1", 0, 1, true)
        assertEquals(1, state.verticalTargetIndex(4))

        // Focus leaves the landing row.
        state.updateItemFocus("r1", 0, 1, false)
        // A later genuine focus gain on that row is adopted as the new column.
        state.updateItemFocus("r1", 0, 1, true)
        assertEquals(0, state.verticalTargetIndex(4))
    }

    /**
     * A user horizontal selection inside the landing row ends its preserve-anchor lifetime too:
     * the neighbour focus gain is a genuine column choice and is adopted.
     */
    @Test
    fun verticalLandingMarker_isClearedByHorizontalSelection() {
        val state = StableFocusRowState()
        state.configure(listOf("r0", "r1"), {}, { _, _ -> })
        state.updateItemFocus("r0", 1, 4, true)
        state.markVerticalTarget("r1")
        state.updateItemFocus("r1", 0, 1, true)
        assertEquals(1, state.verticalTargetIndex(4))

        state.clearVerticalTarget("r1")
        state.updateItemFocus("r1", 0, 1, true)
        assertEquals(0, state.verticalTargetIndex(4))
    }

    // ------------------------------------------------------------------
    // Symptom B: right-from-sidebar focus must always enter the creator rail.
    // DynamicScreenState.restoreCreatorRailFocusFromNav deterministically
    // routes to the single selected-creator callback: a selected UP targets
    // its own rail item, and a null selected creator (全部动态) is passed
    // through the same callback for the rail to resolve. selectedVideoId /
    // focusedVideoId / requestSelectedVideoFocus are deliberately ignored —
    // they persist after grid browsing and would make the right-from-nav
    // target depend on history — and are never called or mutated here; the
    // grid's own restore path owns Detail/Player return restoration. The
    // selected UP is never degraded to 全部动态.
    // ------------------------------------------------------------------

    /**
     * The red-capable priority inversion: a stale selectedVideoId plus a video callback that
     * would succeed must NOT divert right-from-nav into the grid. The creator rail callback is
     * the only path, targeting the selected UP, and selectedVideoId stays untouched for the
     * Detail/Player return path.
     */
    @Test
    fun restoreCreatorRailFocusFromNav_videoPresentAndSucceeding_stillTargetsSelectedCreatorRail() {
        val state = DynamicScreenState()
        state.selectedVideoId = "video-1"
        state.selectedCreatorKeyState.value = "up-1"
        var videoCalls = 0
        state.requestSelectedVideoFocus = {
            videoCalls++
            true
        }
        var creatorCalls = 0
        var requestedKey: String? = "unset"
        state.requestSelectedCreatorFocus = { key ->
            creatorCalls++
            requestedKey = key
            true
        }

        val result = runBlocking { state.restoreCreatorRailFocusFromNav() }

        assertTrue("the rail restore must report the creator callback's success", result)
        assertEquals(
            "right-from-nav must never consult the video callback, even when it would succeed",
            0,
            videoCalls,
        )
        assertEquals("the creator callback must be the only path taken", 1, creatorCalls)
        assertEquals("the request must target the selected UP", "up-1", requestedKey)
        assertEquals(
            "selectedVideoId must remain for the Detail/Player return path",
            "video-1",
            state.selectedVideoId,
        )
    }

    /**
     * Same priority inversion for the null-creator case: a stale selectedVideoId must not divert
     * right-from-nav into the grid; the null key goes through the creator callback unchanged so
     * the rail resolves it to 全部动态, and selectedVideoId stays untouched.
     */
    @Test
    fun restoreCreatorRailFocusFromNav_videoPresentAndSucceeding_nullCreator_stillTargetsAllDynamics() {
        val state = DynamicScreenState()
        state.selectedVideoId = "video-1"
        var videoCalls = 0
        state.requestSelectedVideoFocus = {
            videoCalls++
            true
        }
        var creatorCalls = 0
        var requestedKey: String? = "unset"
        state.requestSelectedCreatorFocus = { key ->
            creatorCalls++
            requestedKey = key
            true
        }

        assertTrue(runBlocking { state.restoreCreatorRailFocusFromNav() })
        assertEquals("the video callback must never run", 0, videoCalls)
        assertEquals("the null (全部动态) case must use the creator callback", 1, creatorCalls)
        assertNull("a null selected creator is passed through unchanged for the rail to resolve", requestedKey)
        assertEquals(
            "selectedVideoId must remain for the Detail/Player return path",
            "video-1",
            state.selectedVideoId,
        )
    }

    @Test
    fun restoreCreatorRailFocusFromNav_noSelectedVideo_nullCreator_targetsAllDynamics() {
        val state = DynamicScreenState()
        state.selectedVideoId = null
        var videoCalls = 0
        state.requestSelectedVideoFocus = {
            videoCalls++
            true
        }
        var creatorCalls = 0
        var requestedKey: String? = "unset"
        state.requestSelectedCreatorFocus = { key ->
            creatorCalls++
            requestedKey = key
            true
        }

        assertTrue(runBlocking { state.restoreCreatorRailFocusFromNav() })
        assertEquals("video restore must not be attempted without a selected video", 0, videoCalls)
        assertEquals("the null (全部动态) case must use the creator callback", 1, creatorCalls)
        assertNull("the rail resolves the null key to 全部动态", requestedKey)
    }

    @Test
    fun restoreCreatorRailFocusFromNav_selectedCreator_requestsThatCreatorRailItem() {
        val state = DynamicScreenState()
        state.selectedVideoId = "video-1"
        state.selectedCreatorKeyState.value = "up-1"
        var videoCalls = 0
        state.requestSelectedVideoFocus = {
            videoCalls++
            false
        }
        var creatorCalls = 0
        var requestedKey: String? = "unset"
        state.requestSelectedCreatorFocus = { key ->
            creatorCalls++
            requestedKey = key
            true
        }

        val result = runBlocking { state.restoreCreatorRailFocusFromNav() }

        assertTrue("the selected creator rail item restore must report success", result)
        assertEquals("the video callback must not be consulted for right-from-nav", 0, videoCalls)
        assertEquals("the creator callback must be the only rail path taken", 1, creatorCalls)
        assertEquals("the request must target the selected UP", "up-1", requestedKey)
    }

    @Test
    fun restoreCreatorRailFocusFromNav_selectedCreator_railItemFailureDoesNotFallBackToAllDynamics() {
        val state = DynamicScreenState()
        state.selectedVideoId = "video-1"
        state.selectedCreatorKeyState.value = "up-1"
        state.requestSelectedVideoFocus = { false }
        var creatorCalls = 0
        state.requestSelectedCreatorFocus = { key ->
            creatorCalls++
            false
        }

        assertFalse(
            "a failed selected-UP restore must keep its own result, not degrade to all-dynamics",
            runBlocking { state.restoreCreatorRailFocusFromNav() },
        )
        assertEquals("only the creator callback runs, once", 1, creatorCalls)
    }

    @Test
    fun restoreCreatorRailFocusFromNav_noSelectedVideo_selectedCreator_requestsThatCreatorRailItem() {
        val state = DynamicScreenState()
        state.selectedVideoId = null
        state.selectedCreatorKeyState.value = "up-2"
        var videoCalls = 0
        state.requestSelectedVideoFocus = {
            videoCalls++
            true
        }
        var requestedKey: String? = null
        state.requestSelectedCreatorFocus = { key ->
            requestedKey = key
            true
        }

        assertTrue(runBlocking { state.restoreCreatorRailFocusFromNav() })
        assertEquals("video restore must not be attempted without a selected video", 0, videoCalls)
        assertEquals("the selected UP must be the direct target", "up-2", requestedKey)
    }

    @Test
    fun restoreCreatorRailFocusFromNav_selectedCreator_withoutCallback_reportsFalse() {
        val state = DynamicScreenState()
        state.selectedVideoId = null
        state.selectedCreatorKeyState.value = "up-1"
        // requestSelectedCreatorFocus keeps its default { false } stub (rail not composed).
        assertFalse(runBlocking { state.restoreCreatorRailFocusFromNav() })
    }

    /**
     * The review race in the creator rail focus confirmation: when focus moves from an old UP to
     * a target UP, the target's `true` onFocusChanged can arrive before the old UP's `false`.
     * A lost-callback must only clear the key while the current value still names that same key,
     * so the stale `false` from the old UP never overwrites the newly focused UP and the restore
     * confirmation cannot intermittently fail.
     */
    @Test
    fun focusedCreatorKey_staleLostCallbackFromOldUp_doesNotOverwriteNewlyFocusedUp() {
        val state = DynamicScreenState()
        state.updateFocusedCreatorKey("up-old", focused = true)
        assertEquals("up-old", state.focusedCreatorKeyState.value)

        // New UP gains focus before the old UP's lost callback arrives.
        state.updateFocusedCreatorKey("up-new", focused = true)
        assertEquals("up-new", state.focusedCreatorKeyState.value)

        // The delayed lost callback for the old UP must not clear the new key.
        state.updateFocusedCreatorKey("up-old", focused = false)
        assertEquals("up-new", state.focusedCreatorKeyState.value)

        // A lost callback for the currently focused key does clear it.
        state.updateFocusedCreatorKey("up-new", focused = false)
        assertNull(state.focusedCreatorKeyState.value)
    }

    // ------------------------------------------------------------------
    // Symptom C: pending view-all return focus lifecycle
    // ------------------------------------------------------------------

    @Test
    fun restoreViewAllButtonFocus_confirmedSuccess_clearsPendingImmediately() {
        val state = DynamicScreenState()
        state.pendingViewAllReturnFocus = true
        var buttonCalls = 0
        state.requestViewAllButtonFocus = {
            buttonCalls++
            true
        }

        val restored = runBlocking { state.restoreViewAllButtonFocus() }

        assertTrue("a confirmed view-all button restore must report success", restored)
        assertEquals(
            "the confirmed restore must consume the pending flag",
            false,
            state.pendingViewAllReturnFocus,
        )
        assertEquals("a confirmed restore must not keep retrying", 1, buttonCalls)
    }

    @Test
    fun restoreViewAllButtonFocus_unconfirmedThenConfirmed_retriesUntilSuccess() {
        val state = DynamicScreenState()
        state.pendingViewAllReturnFocus = true
        var buttonCalls = 0
        state.requestViewAllButtonFocus = {
            buttonCalls++
            buttonCalls >= 3
        }

        val restored = runBlocking { state.restoreViewAllButtonFocus() }

        assertTrue(restored)
        assertEquals(false, state.pendingViewAllReturnFocus)
        assertEquals("retries must stop exactly at the confirmed attempt", 3, buttonCalls)
    }

    @Test
    fun restoreViewAllButtonFocus_unconfirmed_keepsPendingForNextActivation() {
        val state = DynamicScreenState()
        state.pendingViewAllReturnFocus = true
        var buttonCalls = 0
        state.requestViewAllButtonFocus = {
            buttonCalls++
            false
        }

        val restored = runBlocking { state.restoreViewAllButtonFocus() }

        assertFalse("an unconfirmed restore must report failure", restored)
        assertEquals(
            "an unconfirmed restore must keep pending so the next Dynamic activation retries",
            true,
            state.pendingViewAllReturnFocus,
        )
        assertTrue("the restore must retry briefly before giving up", buttonCalls > 1)
    }

    // ------------------------------------------------------------------
    // Symptom D: creator-rail focus restore must not scroll a fully visible
    // selected UP. The restore decides visibility first and routes every
    // scroll through that decision: a composed, completely visible item gets
    // no scroll at all, and an absent or partially visible item gets exactly
    // one positioning. The source-wiring guard at the bottom proves the
    // production call site still routes scrollToItem through the decision
    // instead of calling it unconditionally.
    // ------------------------------------------------------------------

    @Test
    fun creatorRailRestoreNeedsScroll_completelyVisibleItem_isNoScroll() {
        val visibleItems = listOf(
            CreatorRailItemBounds("all", 0, 56),
            CreatorRailItemBounds("up-1", 60, 56),
            CreatorRailItemBounds("up-2", 120, 56),
        )
        assertFalse(
            "a fully visible selected UP must restore with no scroll",
            creatorRailRestoreNeedsScroll("up-1", visibleItems, viewportSize = 400),
        )
    }

    @Test
    fun creatorRailRestoreNeedsScroll_itemExactlyAtViewportEdges_isNoScroll() {
        val visibleItems = listOf(
            CreatorRailItemBounds("up-top", 0, 56),
            CreatorRailItemBounds("up-bottom", 344, 56),
        )
        assertFalse(creatorRailRestoreNeedsScroll("up-top", visibleItems, 400))
        assertFalse(creatorRailRestoreNeedsScroll("up-bottom", visibleItems, 400))
    }

    @Test
    fun creatorRailRestoreNeedsScroll_partiallyVisibleItem_needsScroll() {
        val visibleItems = listOf(
            CreatorRailItemBounds("up-clipped-top", -20, 56),
            CreatorRailItemBounds("up-clipped-bottom", 380, 56),
        )
        assertTrue("a top-clipped item must be positioned before focus", creatorRailRestoreNeedsScroll("up-clipped-top", visibleItems, 400))
        assertTrue("a bottom-clipped item must be positioned before focus", creatorRailRestoreNeedsScroll("up-clipped-bottom", visibleItems, 400))
    }

    @Test
    fun creatorRailRestoreNeedsScroll_itemNotYetComposed_needsScroll() {
        assertTrue(
            "an item outside the composed window must be positioned before focus is requested",
            creatorRailRestoreNeedsScroll("up-3", emptyList(), 400),
        )
        assertTrue(
            "a key with no composed bounds must never be treated as visible",
            creatorRailRestoreNeedsScroll("up-2", listOf(CreatorRailItemBounds("up-1", 0, 56)), 400),
        )
    }

    /**
     * Source-wiring guard for the rail restore. The restore must compute a needs-scroll decision
     * and route every `creatorRailListState.scrollToItem(index)` call through it — a fully
     * visible selected UP restores with no scroll at all, and there must never be an
     * unconditional `scrollToItem(index)`. Reads the production source so a regression that
     * reintroduces the unconditional scroll fails here even if the decision function itself stays
     * correct.
     */
    @Test
    fun requestCreatorRailItemFocus_sourceWiring_hasNoUnconditionalScrollToItem() {
        val source = accountPlaceholderScreensSource()
        val decisionLine = source.lineSequence()
            .indexOfFirst { it.contains("val needsScroll = creatorRailRestoreNeedsScroll(") }
        assertTrue(
            "the rail restore must compute a needs-scroll decision before scrolling",
            decisionLine >= 0,
        )
        val guardLine = source.lineSequence()
            .withIndex()
            .filter { it.index > decisionLine && it.value.contains("if (needsScroll)") }
            .map { it.index }
            .firstOrNull()
        assertTrue(
            "the scroll must be guarded by the needs-scroll decision",
            guardLine != null,
        )
        val scrollLines = source.lineSequence()
            .withIndex()
            .filter { it.value.contains("creatorRailListState.scrollToItem(index)") }
            .map { it.index }
            .toList()
        assertTrue(
            "the restore must still perform one positioning when the item is not visible",
            scrollLines.isNotEmpty(),
        )
        scrollLines.forEach { scrollLine ->
            assertTrue(
                "scrollToItem(index) must only appear inside the needs-scroll branch (line ${scrollLine + 1})",
                scrollLine > guardLine!!,
            )
        }
    }

    /**
     * Source-wiring guard for the rail's normal Up/Down BringIntoViewSpec. The rail must use the
     * shared safe-zone factory (22%..76% band + 200ms TV-eased token, same as Home's verified
     * grid camera) instead of the old edge-only minimal distance with the default ~300ms tween
     * that made the viewport drag per item. The selected-UP restore suppression stays wired to
     * the shared spec's suppress flag.
     */
    @Test
    fun creatorRailBringIntoViewSpec_usesSharedSafeZoneRuleNotEdgeOnlyMotion() {
        val source = accountPlaceholderScreensSource()
        assertTrue(
            "the rail spec must come from the shared safe-zone factory",
            source.contains("railBringIntoViewSpec = rememberSafeZoneBringIntoViewSpec("),
        )
        assertTrue(
            "the rail spec must keep the restore suppression wired",
            source.contains("suppressScroll = { suppressRailBringIntoView.value }"),
        )
        assertFalse(
            "the edge-only minimal distance must no longer drive rail navigation",
            source.contains("offset + size > containerSize"),
        )
        assertFalse(
            "the default ~300ms tween must no longer drive rail navigation",
            source.contains("override val scrollAnimationSpec = tween<Float>()"),
        )
    }

    private fun accountPlaceholderScreensSource(): String {
        val candidates = listOf(
            "src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt",
            "app/src/main/java/com/bili/tv/ui/screens/DynamicScreen.kt",
        )
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: error("DynamicScreen.kt not found (tests must run from the app module)")
        return file.readText()
    }
}
