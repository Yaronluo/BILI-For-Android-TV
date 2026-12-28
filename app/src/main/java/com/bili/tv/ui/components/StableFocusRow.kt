package com.bili.tv.ui.components

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.diagnosticFocus
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bili.tv.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch

@Stable
class StableFocusRowState internal constructor() {
    private var rowOrder: List<Any> = emptyList()
    private var ensureRowVisible: suspend (Any) -> Unit = {}
    private var animateRowIntoView: suspend (fromKey: Any, targetKey: Any) -> Unit = { _, _ -> }
    private val rowRequesters = mutableMapOf<Any, List<FocusRequester>>()
    private var selectedRowKey: Any? = null
    private var selectedItemIndex: Int = 0
    // Stable cross-row column anchor for vertical navigation: the column the user actually chose.
    // Only genuine selections update it — explicit selectItem calls and focus gains that are not
    // the (possibly coerced) landing of a vertical move — so short/boundary rows can never drift
    // it back to column 0 while long-pressing up/down across rows.
    internal var preferredColumnIndex: Int = 0
    // Rows whose current focus was delivered by a vertical-move landing. Their own landing index
    // may have been coerced to the row's bounds and must never rewrite [preferredColumnIndex].
    // Entries are removed only by definitive events — focus leaving the row, a user horizontal
    // selection in the row, [unregisterRow], or [clearSelection] — never by move/cancel coroutine
    // timing, so a focus event still in flight can always be classified correctly.
    private val verticalTargetRows = mutableSetOf<Any>()
    private var focusedRowKey: Any? = null
    private var focusedItemIndex: Int = -1
    private var activeVerticalMove: Job? = null
    private var pendingVerticalStep: Int? = null

    internal fun configure(
        rowKeys: List<Any>,
        ensureRowVisible: suspend (Any) -> Unit,
        animateRowIntoView: suspend (fromKey: Any, targetKey: Any) -> Unit,
    ) {
        rowOrder = rowKeys
        this.ensureRowVisible = ensureRowVisible
        this.animateRowIntoView = animateRowIntoView
    }

    internal fun registerRow(key: Any, requesters: List<FocusRequester>) {
        rowRequesters[key] = requesters
    }

    internal fun unregisterRow(key: Any, requesters: List<FocusRequester>) {
        if (rowRequesters[key] === requesters) {
            rowRequesters.remove(key)
            verticalTargetRows.remove(key)
            if (focusedRowKey == key) {
                focusedRowKey = null
                focusedItemIndex = -1
            }
        }
    }

    /**
     * Explicit, deliberate selection (restore, refresh reset, direct targeting): always adopts
     * [index] as the preferred column. Vertical-move landings never arrive here — they go
     * through [updateItemFocus], which preserves the preferred column for rows in
     * [verticalTargetRows].
     */
    internal fun selectItem(key: Any?, index: Int, itemCount: Int) {
        if (key != null) {
            selectedRowKey = key
            selectedItemIndex = index
            preferredColumnIndex = index
        }
    }

    /**
     * Called on every real focus change of an item. A focus gain that is the landing of a
     * vertical move (row in [verticalTargetRows]) must not rewrite [preferredColumnIndex]: its
     * index may have been coerced to a short row's bounds, and the user's chosen column must
     * survive until they return to a row long enough to hold it. Losing focus is the definitive
     * end of the landing-row preserve-anchor lifetime, so the row is cleaned up here — an
     * event, not move/cancel coroutine timing.
     */
    internal fun updateItemFocus(key: Any?, index: Int, itemCount: Int, focused: Boolean) {
        if (key == null) return
        if (focused) {
            focusedRowKey = key
            focusedItemIndex = index
            selectedRowKey = key
            selectedItemIndex = index
            if (key !in verticalTargetRows) {
                preferredColumnIndex = index
            }
        } else if (focusedRowKey == key && focusedItemIndex == index) {
            focusedRowKey = null
            focusedItemIndex = -1
            verticalTargetRows.remove(key)
        }
    }

    /**
     * Records that [key] is (about to be) focused as the landing of a vertical move. The landing
     * must not rewrite [preferredColumnIndex] even when the target row is shorter than the
     * anchor column.
     */
    internal fun markVerticalTarget(key: Any) {
        verticalTargetRows.add(key)
    }

    /**
     * Ends the preserve-anchor lifetime of [key] — called when the user makes a genuine
     * horizontal selection in the row, so that focus gain adopts the new column.
     */
    internal fun clearVerticalTarget(key: Any?) {
        if (key != null) verticalTargetRows.remove(key)
    }

    private fun isItemFocused(key: Any, index: Int): Boolean =
        focusedRowKey == key && focusedItemIndex == index

    internal suspend fun requestFirstItem(alignBeforeFocus: Boolean = false): Boolean {
        val firstKey = rowOrder.firstOrNull() ?: return false
        selectedRowKey = firstKey
        selectedItemIndex = 0
        preferredColumnIndex = 0
        return requestSelectedItem(alignBeforeFocus)
    }

    internal fun hasSelectedItem(): Boolean =
        selectedRowKey != null && selectedRowKey in rowOrder

    internal fun clearSelection() {
        cancelVerticalMoves()
        verticalTargetRows.clear()
        selectedRowKey = null
        selectedItemIndex = 0
        preferredColumnIndex = 0
        focusedRowKey = null
        focusedItemIndex = -1
    }

    internal suspend fun requestSelectedItem(alignBeforeFocus: Boolean = false): Boolean {
        val targetKey = selectedRowKey ?: rowOrder.firstOrNull() ?: return false
        if (rowOrder.isNotEmpty() && targetKey !in rowOrder) return false
        if (alignBeforeFocus || rowRequesters[targetKey] == null) ensureRowVisible(targetKey)

        var lastFailure: Throwable? = null
        repeat(12) { attempt ->
            withFrameNanos { }
            val requesters = rowRequesters[targetKey]
            if (!requesters.isNullOrEmpty()) {
                val targetIndex = selectedItemIndex.coerceIn(0, requesters.lastIndex)
                lastFailure = runCatching { requesters[targetIndex].requestFocus() }
                    .exceptionOrNull()
                withFrameNanos { }
                if (isItemFocused(targetKey, targetIndex)) {
                    DiagnosticLogger.event(
                        category = "focus",
                        name = "stable_focus_restore_confirmed",
                        fields = mapOf("attempt" to (attempt + 1)),
                    )
                    return true
                }
            }
        }
        DiagnosticLogger.warning(
            category = "focus",
            name = "stable_focus_restore_failed",
            fields = mapOf(
                "rowRegistered" to (rowRequesters[targetKey] != null),
                "failure" to lastFailure?.javaClass?.simpleName.orEmpty(),
            ),
        )
        return false
    }

    internal fun hasAdjacentRow(key: Any, step: Int): Boolean {
        val currentIndex = rowOrder.indexOf(key)
        return currentIndex >= 0 && currentIndex + step in rowOrder.indices
    }

    internal fun enqueueVerticalMove(
        scope: CoroutineScope,
        key: Any,
        step: Int,
    ) {
        if (activeVerticalMove?.isActive == true) {
            pendingVerticalStep = step
            return
        }
        activeVerticalMove = scope.launch { drainVerticalMoves(key, step) }
    }

    internal fun cancelVerticalMoves() {
        pendingVerticalStep = null
        activeVerticalMove?.cancel()
        activeVerticalMove = null
    }

    internal suspend fun drainVerticalMoves(initialKey: Any, initialStep: Int) {
        var request = initialKey to initialStep
        try {
            while (true) {
                pendingVerticalStep = null
                val movedTo = requestAdjacentRow(request.first, request.second) ?: break
                val queuedStep = pendingVerticalStep ?: break
                request = movedTo to queuedStep
            }
        } finally {
            if (activeVerticalMove === currentCoroutineContext()[Job]) {
                pendingVerticalStep = null
                activeVerticalMove = null
            }
        }
    }

    private suspend fun requestAdjacentRow(key: Any, step: Int): Any? {
        val currentIndex = rowOrder.indexOf(key)
        if (currentIndex < 0) return null
        val targetKey = rowOrder.getOrNull(currentIndex + step) ?: return null
        // The landing on the adjacent row is a vertical move: its (possibly coerced) index must
        // never rewrite the stable preferred column.
        markVerticalTarget(targetKey)
        // Hand focus over immediately when the adjacent row is already composed. The hosting
        // list suppresses Compose's automatic bring-into-view and performs one controlled scroll,
        // so the key press feels instant without two scroll animations fighting each other.
        val composedRequesters = rowRequesters[targetKey]
        if (!composedRequesters.isNullOrEmpty()) {
            val targetIndex = verticalTargetIndex(composedRequesters.size)
            runCatching { composedRequesters[targetIndex].requestFocus() }
            withFrameNanos { }
        }
        // Prefetched rows can register one frame after the key event. Give that registration two
        // frames to complete so focus can move before scrolling starts in the common case.
        if (rowRequesters[targetKey].isNullOrEmpty()) {
            repeat(2) {
                withFrameNanos { }
                val requesters = rowRequesters[targetKey]
                if (!requesters.isNullOrEmpty()) {
                    val targetIndex = verticalTargetIndex(requesters.size)
                    runCatching { requesters[targetIndex].requestFocus() }
                    withFrameNanos { }
                    if (isItemFocused(targetKey, targetIndex)) return@repeat
                }
            }
        }
        // An off-screen LazyColumn item is not focusable until it has been composed. Do not wait
        // for the entire scroll animation before handing focus over: poll once per frame while the
        // row is entering the viewport and transfer focus on the first frame it becomes available.
        // This keeps the focus highlight visually attached to the moving content.
        coroutineScope {
            val scrollJob = launch { animateRowIntoView(key, targetKey) }
            while (scrollJob.isActive) {
                withFrameNanos { }
                val requesters = rowRequesters[targetKey]
                if (!requesters.isNullOrEmpty()) {
                    val targetIndex = verticalTargetIndex(requesters.size)
                    runCatching { requesters[targetIndex].requestFocus() }
                    withFrameNanos { }
                    if (isItemFocused(targetKey, targetIndex)) break
                }
            }
            scrollJob.join()
        }

        repeat(4) {
            withFrameNanos { }
            val requesters = rowRequesters[targetKey]
            if (!requesters.isNullOrEmpty()) {
                val targetIndex = verticalTargetIndex(requesters.size)
                runCatching { requesters[targetIndex].requestFocus() }
                withFrameNanos { }
                if (isItemFocused(targetKey, targetIndex)) return targetKey
            }
        }
        return null
    }

    internal suspend fun requestRow(key: Any): Boolean {
        // A LazyColumn row can be registered several frames after its scroll animation starts.
        // Returning immediately here is safe only for a caller that already knows the row is
        // composed. Restore/landing callers do not have that guarantee, so poll on frame
        // boundaries instead of letting them build a tight loop on the main dispatcher.
        repeat(60) {
            withFrameNanos { }
            val requesters = rowRequesters[key]
            if (!requesters.isNullOrEmpty()) {
                val targetIndex = verticalTargetIndex(requesters.size)
                selectItem(key, targetIndex, requesters.size)
                if (requestFocusConfirmed(
                    requester = requesters[targetIndex],
                    isFocused = { isItemFocused(key, targetIndex) },
                    attempts = 1,
                    retryDelayMs = 0L,
                )) return true
            }
        }
        return false
    }

    /**
     * Column-preserving target index for a row with [itemCount] items, based on the stable
     * last-focused column. Coerces only to the real row bounds so short/boundary rows can never
     * distort the column while chaining vertical moves.
     */
    internal fun verticalTargetIndex(itemCount: Int): Int =
        verticalTargetIndex(preferredColumnIndex, itemCount)
}

/**
 * Pure column decision for vertical navigation between rows. Returns the item index in a target
 * row of [targetItemCount] items that preserves [lastFocusedColumn] — the stable last-focused
 * column — coercing only when the target row is shorter. This deliberately ignores transient
 * row-center measurements and any item-count-relative fraction: both can temporarily disappear
 * or be overwritten (e.g. by a 1/2-item boundary row) and drift the column back to the first
 * one while long-pressing up/down across rows.
 */
internal fun verticalTargetIndex(
    lastFocusedColumn: Int,
    targetItemCount: Int,
): Int {
    if (targetItemCount <= 1) return 0
    return lastFocusedColumn.coerceIn(0, targetItemCount - 1)
}

@Composable
fun rememberStableFocusRowState(): StableFocusRowState = remember { StableFocusRowState() }

@Composable
fun rememberStableFocusRowState(
    rowKeys: List<Any>,
    ensureRowVisible: suspend (Any) -> Unit,
): StableFocusRowState {
    val state = remember { StableFocusRowState() }
    SideEffect {
        state.configure(
            rowKeys,
            ensureRowVisible,
            { _, targetKey -> ensureRowVisible(targetKey) },
        )
    }
    return state
}

@Composable
fun rememberStableFocusRowState(
    state: StableFocusRowState,
    rowKeys: List<Any>,
    animateRowIntoView: (suspend (fromKey: Any, targetKey: Any) -> Unit)? = null,
    ensureRowVisible: suspend (Any) -> Unit,
): StableFocusRowState {
    SideEffect {
        state.configure(
            rowKeys = rowKeys,
            ensureRowVisible = ensureRowVisible,
            animateRowIntoView = animateRowIntoView
                ?: { _, targetKey -> ensureRowVisible(targetKey) },
        )
    }
    return state
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
fun StableFocusRow(
    itemCount: Int,
    state: StableFocusRowState,
    rowKey: Any? = null,
    modifier: Modifier = Modifier,
    spacing: Dp = 18.dp,
    upFocusRequester: FocusRequester? = null,
    onUpFocusRequested: (suspend () -> Unit)? = null,
    downFocusRequester: FocusRequester? = null,
    onDownFocusRequested: (suspend () -> Unit)? = null,
    leftFocusRequester: FocusRequester? = null,
    onHorizontalFocusMoved: (() -> Unit)? = null,
    content: @Composable RowScope.(index: Int, focusModifier: Modifier) -> Unit,
) {
    if (itemCount <= 0) return
    val requesters = remember(rowKey, itemCount) { List(itemCount) { FocusRequester() } }
    val coroutineScope = rememberCoroutineScope()
    if (rowKey != null) {
        DisposableEffect(state, rowKey, requesters) {
            state.registerRow(rowKey, requesters)
            onDispose { state.unregisterRow(rowKey, requesters) }
        }
    }
    val targetIndex = state.verticalTargetIndex(itemCount)

    Row(
        modifier = modifier
            .focusProperties {
                enter = { direction ->
                    when (direction) {
                        FocusDirection.Up,
                        FocusDirection.Down -> {
                            // Up/Down entering this row is a vertical move: keep the anchor.
                            if (rowKey != null) state.markVerticalTarget(rowKey)
                            requesters[targetIndex]
                        }

                        else -> FocusRequester.Default
                    }
                }
            }
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        repeat(itemCount) { index ->
            var focused by remember(rowKey, index) { mutableStateOf(false) }
            val focusModifier = Modifier
                .focusProperties {
                    left = if (index == 0 && leftFocusRequester != null) {
                        leftFocusRequester
                    } else {
                        FocusRequester.Default
                    }
                }
                .onPreviewKeyEvent { event ->
                    val horizontalStep = when (event.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> 0
                    }
                    if (horizontalStep != 0 && index + horizontalStep in requesters.indices) {
                        if (event.type == KeyEventType.KeyDown) {
                            // A horizontal decision supersedes held/repeated vertical input and ends
                            // this row's preserve-anchor lifetime: the neighbour focus gain is a
                            // genuine user column choice. Request the neighbour directly: Compose
                            // spatial search can drop or misroute this key during the exact frame a
                            // list animation is cancelled.
                            state.clearVerticalTarget(rowKey)
                            state.cancelVerticalMoves()
                            runCatching { requesters[index + horizontalStep].requestFocus() }
                            onHorizontalFocusMoved?.invoke()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyDown && horizontalStep != 0) {
                        // At a row edge we still cancel stale vertical work, then allow the normal
                        // edge destination (such as side navigation) to handle the key.
                        state.cancelVerticalMoves()
                    }
                    if (
                        event.key == Key.DirectionUp &&
                        (upFocusRequester != null || onUpFocusRequested != null)
                    ) {
                        if (event.type == KeyEventType.KeyDown) {
                            state.cancelVerticalMoves()
                            if (onUpFocusRequested != null) {
                                coroutineScope.launch { onUpFocusRequested() }
                            } else if (upFocusRequester != null) {
                                runCatching { upFocusRequester.requestFocus() }
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (
                        event.key == Key.DirectionDown &&
                        (downFocusRequester != null || onDownFocusRequested != null)
                    ) {
                        if (event.type == KeyEventType.KeyDown) {
                            state.cancelVerticalMoves()
                            if (onDownFocusRequested != null) {
                                coroutineScope.launch { onDownFocusRequested() }
                            } else if (downFocusRequester != null) {
                                runCatching { downFocusRequester.requestFocus() }
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                    val step = when (event.key) {
                        Key.DirectionUp -> -1
                        Key.DirectionDown -> 1
                        else -> 0
                    }
                    if (rowKey != null && step != 0) {
                        if (
                            event.type == KeyEventType.KeyDown &&
                            state.hasAdjacentRow(rowKey, step)
                        ) {
                            state.enqueueVerticalMove(coroutineScope, rowKey, step)
                        }
                        // A vertical key must never fall back to Compose's spatial search,
                        // which can choose the card on the right while rows are loading.
                        true
                    } else {
                        false
                    }
                }
                .focusRequester(requesters[index])
                .diagnosticFocus("StableFocusRow:2").onFocusChanged { focusState ->
                    focused = focusState.hasFocus
                    state.updateItemFocus(rowKey, index, itemCount, focusState.hasFocus)
                }
            content(index, focusModifier)
        }
    }
}
