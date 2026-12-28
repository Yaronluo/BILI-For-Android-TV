package com.bili.tv.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListPrefetchScope
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlin.math.roundToInt

private const val TV_VERTICAL_KEY_MIN_INTERVAL_MS = 160L
private const val TV_FOCUS_SCROLL_DURATION_MS = 210

// Home four-column grid vertical safe-zone policy: the camera stays still while the complete
// target item sits inside the 22%..76% band of the usable viewport, otherwise it scrolls by only
// the overflow plus a small breathing margin in one short ~200ms motion.
internal const val GRID_SAFE_ZONE_START_FRACTION = 0.22f
internal const val GRID_SAFE_ZONE_END_FRACTION = 0.76f
internal const val GRID_SAFE_ZONE_BREATHING_MARGIN_PX = 36
internal const val GRID_SAFE_ZONE_SCROLL_DURATION_MS = 200
private const val TV_CONTENT_ROW_ANCHOR_FRACTION = 0.27f
private const val TV_BANGUMI_FIRST_ROW_SCROLL_DURATION_MS = 280
private val TvFocusScrollEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Appends only previously unseen items while preserving the same first-item-wins ordering as
 * `(existing + incoming).distinctBy(keySelector)`. The existing list instance is reused when the
 * page is empty or contains only duplicates, and no temporary combined list is created.
 */
internal inline fun <T, K> appendDistinctBy(
    existing: List<T>,
    incoming: List<T>,
    keySelector: (T) -> K,
): List<T> {
    if (existing.isEmpty()) return incoming.distinctBy(keySelector)
    if (incoming.isEmpty()) return existing

    val seen = HashSet<K>(existing.size + incoming.size)
    var merged: ArrayList<T>? = null
    existing.forEachIndexed { index, item ->
        if (seen.add(keySelector(item))) {
            merged?.add(item)
        } else if (merged == null) {
            merged = ArrayList<T>(existing.size + incoming.size).apply {
                addAll(existing.subList(0, index))
            }
        }
    }
    incoming.forEach { item ->
        if (seen.add(keySelector(item))) {
            val target = merged ?: ArrayList<T>(existing.size + incoming.size).also {
                it.addAll(existing)
                merged = it
            }
            target.add(item)
        }
    }
    return merged ?: existing
}

/**
 * Keeps the next section's header and poster row composed before a remote-control key press.
 *
 * Compose's default list prefetch normally prepares one item in the scroll direction. Home feeds
 * place a section header between poster rows, so that only prepares the cheap title while the five
 * poster cards are still created in the middle of the focus animation. Preparing a small window on
 * both sides removes that first-entry hitch without retaining the entire feed.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class TvSectionPrefetchStrategy : LazyListPrefetchStrategy {
    private val handles = mutableMapOf<Int, LazyLayoutPrefetchState.PrefetchHandle>()
    private var enabled = false

    fun enable() {
        enabled = true
    }

    override fun LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyListLayoutInfo) {
        if (!enabled) {
            handles.values.forEach(LazyLayoutPrefetchState.PrefetchHandle::cancel)
            handles.clear()
            return
        }
        val visible = layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) return
        val wanted = ((visible.first().index - 2)..(visible.last().index + 3))
            .filter { it in 0 until layoutInfo.totalItemsCount }
            .toSet()
        handles.keys.filterNot(wanted::contains).forEach { index ->
            handles.remove(index)?.cancel()
        }
        wanted.forEach { index ->
            if (index !in handles && visible.none { it.index == index }) {
                handles[index] = schedulePrefetch(index)
            }
        }
    }

    override fun LazyListPrefetchScope.onScroll(
        delta: Float,
        layoutInfo: LazyListLayoutInfo,
    ) {
        onVisibleItemsUpdated(layoutInfo)
    }

    override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit
}

/** Smoothly reveals only the clipped part of an item, leaving fully visible rows stationary. */
internal suspend fun LazyListState.animateItemIntoView(index: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        animateScrollToItem(index)
        return
    }
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val delta = when {
        item.offset < start -> item.offset - start
        item.offset + item.size > end -> item.offset + item.size - end
        else -> 0
    }
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(TV_FOCUS_SCROLL_DURATION_MS, easing = TvFocusScrollEasing),
        )
    }
}

/** Header and card targets share one camera anchor; navigation may never reverse the camera. */
internal fun sectionFocusFollowDelta(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
    direction: Int,
    anchorFraction: Float = TV_CONTENT_ROW_ANCHOR_FRACTION,
): Int {
    if (viewportEnd <= viewportStart) return 0
    val anchor = (viewportStart + ((viewportEnd - viewportStart) * anchorFraction).roundToInt())
        .coerceAtMost((viewportEnd - itemSize).coerceAtLeast(viewportStart))
    val delta = itemOffset - anchor
    return when {
        direction > 0 -> delta.coerceAtLeast(0)
        direction < 0 -> delta.coerceAtMost(0)
        else -> delta
    }
}

/** One smooth, directional camera movement for both Home section headers and complete card rows. */
internal suspend fun LazyListState.animateSectionFocusIntoView(index: Int, direction: Int, edgePaddingPx: Int = 0) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset
    if (item == null) {
        val anchor = start + ((end - start) * TV_CONTENT_ROW_ANCHOR_FRACTION).roundToInt()
        animateScrollToItem(index, scrollOffset = -anchor)
        return
    }
    val delta = sectionFocusFollowDelta(item.offset, item.size, start + edgePaddingPx, end - edgePaddingPx, direction)
    if (delta != 0) animateScrollBy(delta.toFloat(), tween(300, easing = TvFocusScrollEasing))
}

/**
 * Places every focused content row at one deterministic anchor. Navigation history must not alter
 * the final viewport for the same focused item; route restoration is handled by the screen state.
 */
internal suspend fun LazyListState.scrollContentRowIntoView(
    index: Int,
    anchorFraction: Float = TV_CONTENT_ROW_ANCHOR_FRACTION,
) {
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val anchoredOffset = start +
        ((end - start).coerceAtLeast(1) * anchorFraction.coerceIn(0f, 1f)).roundToInt()
    scrollToItem(index = index, scrollOffset = -anchoredOffset)
}

/** Animates D-pad row changes to the same anchor used by instant route restoration. */
internal suspend fun LazyListState.animateContentRowIntoView(
    index: Int,
    anchorFraction: Float = TV_CONTENT_ROW_ANCHOR_FRACTION,
) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val anchoredOffset = start +
        ((end - start).coerceAtLeast(1) * anchorFraction.coerceIn(0f, 1f)).roundToInt()
    if (item == null) {
        animateScrollToItem(index = index, scrollOffset = -anchoredOffset)
        return
    }
    val delta = item.offset - anchoredOffset
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(320, easing = TvFocusScrollEasing),
        )
    }
}

/**
 * Pure scroll-delta decision for landing the Bangumi first poster row (追番第一行).
 *
 * The account screen's absolute top stacks the profile card, the tab bar, the section heading
 * and a tall 2:3 poster row, so an absolute-top landing both teleports the viewport and clips
 * the first row's bottom subtitle ("看到…") below the screen. The hard constraint is therefore
 * the whole first-row item — poster, title and subtitle — ending at or above [viewportEnd]; the
 * bottom-aligned stop is also the position that reveals as much of the profile/tabs above as
 * physically possible, since scrolling any further would push the row's bottom past the
 * viewport end and clip the subtitle again.
 *
 * Offsets are LazyList container-relative (see [androidx.compose.foundation.lazy.LazyListItemInfo]):
 * [itemOffset] is the row's top edge, [itemSize] its full measured height (which already includes
 * the BangumiPosterCard subtitle), [viewportStart] the content viewport start and [viewportEnd]
 * the content viewport end (viewport height minus bottom content padding).
 *
 * Returns a single delta for [androidx.compose.foundation.gestures.animateScrollBy]: positive when
 * the card bottom overflows the viewport end (scroll down so the content moves up until the
 * whole card is visible again), negative when the card is above the viewport (scroll up until
 * its bottom rests exactly on the viewport end), and 0 when the whole card already fits.
 */
internal fun bangumiFirstRowLandingDelta(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
): Int {
    val itemBottom = itemOffset + itemSize
    // The whole row (poster + title + "看到…" subtitle) already fits inside the viewport.
    if (itemOffset >= viewportStart && itemBottom <= viewportEnd) return 0
    return itemBottom - viewportEnd
}

/**
 * Smoothly lands the Bangumi first poster row from a second-row Up without the beta05
 * regression: no [LazyListState.scrollToItem] to item 0 (which both flashed the viewport and
 * clipped the first row's subtitle at the screen bottom) and no two-phase animation. Computes a
 * single delta from the row's real measured layout — or, when the row is above the viewport and
 * not composed yet, from the next visible row's measured top minus the item spacing — and
 * applies it with one [animateScrollBy] using the project's TV focus easing.
 */
internal suspend fun LazyListState.animateBangumiFirstRowIntoView(index: Int) {
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    val delta = if (item != null) {
        bangumiFirstRowLandingDelta(item.offset, item.size, start, end)
    } else {
        // The row is above the viewport and not composed yet: its bottom edge sits exactly one
        // item-spacing above the next visible row's top, so the same single bottom-aligned delta
        // is computable from the next row's measured position without a two-phase scroll. The
        // "already fully visible" branch never fires here (the row is fully above the viewport),
        // so size contributes nothing and the bottom edge alone drives the delta.
        val nextRow = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index + 1 } ?: return
        bangumiFirstRowLandingDelta(
            itemOffset = nextRow.offset - layoutInfo.mainAxisItemSpacing,
            itemSize = 0,
            viewportStart = start,
            viewportEnd = end,
        )
    }
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(TV_BANGUMI_FIRST_ROW_SCROLL_DURATION_MS, easing = TvFocusScrollEasing),
        )
    }
}

internal suspend fun LazyGridState.animateItemIntoView(index: Int) {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        animateScrollToItem(index)
        return
    }
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val itemStart = item.offset.y
    val itemEnd = itemStart + item.size.height
    val delta = when {
        itemStart < start -> itemStart - start
        itemEnd > end -> itemEnd - end
        else -> 0
    }
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(TV_FOCUS_SCROLL_DURATION_MS, easing = TvFocusScrollEasing),
        )
    }
}

/**
 * Pure safe-zone overflow decision shared by the Home grid camera ([gridSafeZoneScrollDelta]) and
 * the BringIntoViewSpec single-axis variant ([safeZoneBringIntoViewScrollDistance]): returns 0
 * while the complete item sits inside the [zoneStart]..[zoneEnd] band and otherwise the single
 * scroll delta (positive scrolls content up) that brings it back — the overflow plus
 * [breathingMarginPx]. An item taller than the band keeps its top edge at the zone start.
 */
private fun safeZoneOverflowDistance(
    itemStart: Float,
    itemEnd: Float,
    zoneStart: Float,
    zoneEnd: Float,
    breathingMarginPx: Float,
): Float {
    if (itemStart >= zoneStart && itemEnd <= zoneEnd) return 0f
    val overflowAbove = zoneStart - itemStart
    val overflowBelow = itemEnd - zoneEnd
    return when {
        overflowAbove > 0f -> -(overflowAbove + breathingMarginPx)
        overflowBelow > 0f -> overflowBelow + breathingMarginPx
        else -> 0f
    }
}

/**
 * Pure vertical scroll-delta decision for the Home four-column grid safe-zone camera.
 *
 * The usable viewport is split into a "safe zone" band from [safeZoneStartFraction] to
 * [safeZoneEndFraction] (22%..76% of the viewport). While the complete target item falls inside
 * that band the camera must not move (delta 0); as soon as the item peeks outside, the camera
 * scrolls by only the overflow plus a small [breathingMarginPx] in the direction that brings the
 * item back inside the band. Deltas follow [androidx.compose.foundation.gestures.animateScrollBy]
 * semantics: positive scrolls content upward (item moves down), negative scrolls content down
 * (item moves up). A degenerate zero-height viewport never scrolls. Shares its overflow decision
 * with the BringIntoViewSpec variant through [safeZoneOverflowDistance].
 */
internal fun gridSafeZoneScrollDelta(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
    safeZoneStartFraction: Float = GRID_SAFE_ZONE_START_FRACTION,
    safeZoneEndFraction: Float = GRID_SAFE_ZONE_END_FRACTION,
    breathingMarginPx: Int = GRID_SAFE_ZONE_BREATHING_MARGIN_PX,
): Int {
    val usable = (viewportEnd - viewportStart).coerceAtLeast(0)
    if (usable <= 0) return 0
    val zoneStart = viewportStart + (usable * safeZoneStartFraction).roundToInt()
    val zoneEnd = viewportStart + (usable * safeZoneEndFraction).roundToInt()
    return safeZoneOverflowDistance(
        itemStart = itemOffset.toFloat(),
        itemEnd = (itemOffset + itemSize).toFloat(),
        zoneStart = zoneStart.toFloat(),
        zoneEnd = zoneEnd.toFloat(),
        breathingMarginPx = breathingMarginPx.toFloat(),
    ).roundToInt()
}

/**
 * Pure single-axis safe-zone scroll distance in
 * [androidx.compose.foundation.gestures.BringIntoViewSpec] coordinates: [offset] is the focused
 * item's top inside the scrolling container, [size] its full height and [containerSize] the
 * container's viewport height, so the usable viewport is `0..containerSize`. Applies the exact
 * same 22%..76% band, overflow-only movement and breathing margin as the Home grid camera
 * ([gridSafeZoneScrollDelta]) through the shared [safeZoneOverflowDistance]: positive scrolls
 * content up, negative scrolls content down, and 0 keeps the camera still while the complete item
 * is inside the band. This is the shared rule the Dynamic creator rail and Creator profile grid
 * BringIntoViewSpecs delegate to.
 */
internal fun safeZoneBringIntoViewScrollDistance(
    offset: Float,
    size: Float,
    containerSize: Float,
    safeZoneStartFraction: Float = GRID_SAFE_ZONE_START_FRACTION,
    safeZoneEndFraction: Float = GRID_SAFE_ZONE_END_FRACTION,
    breathingMarginPx: Float = GRID_SAFE_ZONE_BREATHING_MARGIN_PX.toFloat(),
): Float {
    val usable = containerSize.coerceAtLeast(0f)
    if (usable <= 0f) return 0f
    val zoneStart = (usable * safeZoneStartFraction).roundToInt().toFloat()
    val zoneEnd = (usable * safeZoneEndFraction).roundToInt().toFloat()
    return safeZoneOverflowDistance(
        itemStart = offset,
        itemEnd = offset + size,
        zoneStart = zoneStart,
        zoneEnd = zoneEnd,
        breathingMarginPx = breathingMarginPx,
    )
}

/**
 * Shared safe-zone BringIntoViewSpec for TV focus navigation: the viewport stays still while the
 * complete focused item sits inside the 22%..76% band and crossing a boundary animates only the
 * overflow plus a small breathing margin with the same short ~200ms TV-eased, retargetable scroll
 * token Home's verified grid camera uses. [suppressScroll] lets a caller return 0 while a manual
 * focus restore owns the viewport, so the restore's own single positioning is never fought by a
 * focus-driven second correction.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun rememberSafeZoneBringIntoViewSpec(
    suppressScroll: () -> Boolean = { false },
): BringIntoViewSpec = remember {
    object : BringIntoViewSpec {
        override val scrollAnimationSpec = tween<Float>(
            GRID_SAFE_ZONE_SCROLL_DURATION_MS,
            easing = TvFocusScrollEasing,
        )

        override fun calculateScrollDistance(
            offset: Float,
            size: Float,
            containerSize: Float,
        ): Float {
            if (suppressScroll()) return 0f
            return safeZoneBringIntoViewScrollDistance(offset, size, containerSize)
        }
    }
}

/** Suppresses automatic Compose bring-into-view when the screen owns focus camera motion explicitly. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun rememberNoOpTvBringIntoViewSpec(): BringIntoViewSpec = remember {
    object : BringIntoViewSpec {
        override val scrollAnimationSpec = tween<Float>(1)

        override fun calculateScrollDistance(
            offset: Float,
            size: Float,
            containerSize: Float,
        ): Float = 0f
    }
}

/**
 * Moves a Home grid row with the safe-zone camera: focus transfers immediately and the viewport
 * only moves when the complete target item leaves the 22%..76% band. One short ~200ms
 * [animateScrollBy] covers exactly the overflow plus breathing margin, so held Up/Down moves
 * retarget to the latest focused row through the caller's coalescing mover.
 */
internal suspend fun LazyGridState.animateItemIntoViewSafeZone(
    index: Int,
    durationMs: Int = GRID_SAFE_ZONE_SCROLL_DURATION_MS,
) {
    val start = layoutInfo.viewportStartOffset.coerceAtLeast(0)
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        // Target row is not composed yet: land it deterministically at the zone start instead of
        // the viewport top so the safe-zone policy still governs the resting camera.
        val usable = (end - start).coerceAtLeast(0)
        animateScrollToItem(
            index = index,
            scrollOffset = -(usable * GRID_SAFE_ZONE_START_FRACTION).roundToInt(),
        )
        return
    }
    val delta = gridSafeZoneScrollDelta(
        itemOffset = item.offset.y,
        itemSize = item.size.height,
        viewportStart = start,
        viewportEnd = end,
    )
    if (delta != 0) {
        animateScrollBy(
            value = delta.toFloat(),
            animationSpec = tween(durationMs, easing = TvFocusScrollEasing),
        )
    }
}

/**
 * Coalesces repeated remote-control prefetch requests into one in-flight page load.
 * All calls are made from the Compose main thread.
 */
internal class LoadMoreRequestGate {
    private var pending = false

    fun tryRequest(canLoad: Boolean): Boolean {
        if (!canLoad || pending) return false
        pending = true
        return true
    }

    fun complete() {
        pending = false
    }

    fun reset() {
        pending = false
    }

    internal fun isPendingForTest(): Boolean = pending
}

/**
 * Keeps a held or rapidly tapped D-pad key from enqueueing more focus/layout work than a
 * low-power TV can render. Direction changes are accepted immediately so navigation remains
 * responsive rather than feeling rate-limited.
 */
@Stable
internal class TvVerticalKeyThrottle(
    private val minimumIntervalMs: Long = TV_VERTICAL_KEY_MIN_INTERVAL_MS,
) {
    private var lastAcceptedAtMs = Long.MIN_VALUE
    private var lastDirection = 0

    fun shouldConsume(direction: Int, eventTimeMs: Long): Boolean {
        if (direction == 0) return false
        val elapsed = eventTimeMs - lastAcceptedAtMs
        if (
            lastAcceptedAtMs == Long.MIN_VALUE ||
            direction != lastDirection ||
            elapsed < 0L ||
            elapsed >= minimumIntervalMs
        ) {
            lastDirection = direction
            lastAcceptedAtMs = eventTimeMs
            return false
        }
        return true
    }
}

@Composable
internal fun rememberTvVerticalKeyThrottle(): TvVerticalKeyThrottle =
    remember { TvVerticalKeyThrottle() }

internal fun Modifier.throttleTvVerticalKeys(
    throttle: TvVerticalKeyThrottle,
): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    val direction = when (event.key) {
        Key.DirectionUp -> -1
        Key.DirectionDown -> 1
        else -> 0
    }
    throttle.shouldConsume(direction, SystemClock.uptimeMillis())
}

/**
 * Keeps focus requesters stable for the lifetime of the screen. Old keys are intentionally
 * retained because Lazy layouts can still measure a departing item during the same frame in
 * which a filter or page update replaces the backing list.
 */
@Composable
internal fun rememberStableFocusRequesters(keys: List<String>): MutableMap<String, FocusRequester> {
    val requesterStore = remember { mutableMapOf<String, FocusRequester>() }
    keys.forEach { key -> requesterStore.getOrPut(key) { FocusRequester() } }
    return requesterStore
}
