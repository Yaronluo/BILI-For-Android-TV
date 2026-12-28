package com.bili.tv.player

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.DanmakuExpression
import com.bili.tv.data.DanmakuFontSize
import com.bili.tv.data.DanmakuSpeed
import com.bili.tv.data.isSpecialDanmakuMode
import com.bili.tv.data.isTvRenderableDanmakuMode
import com.bili.tv.diagnostics.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun DanmakuOverlay(
    items: List<BiliApiClient.DanmakuItem>,
    specialPoolItems: List<BiliApiClient.DanmakuItem> = emptyList(),
    expressions: List<DanmakuExpression> = emptyList(),
    expressionBitmaps: Map<String, android.graphics.Bitmap> = emptyMap(),
    player: Player,
    realtime: Boolean = false,
    enabled: Boolean,
    specialEnabled: Boolean = true,
    areaPercent: Int,
    size: DanmakuFontSize,
    opacity: Int,
    speed: DanmakuSpeed,
    filters: DanmakuFilters,
) {
    if (!enabled || (!realtime && items.isEmpty() && (!specialEnabled || specialPoolItems.isEmpty()))) return
    val density = LocalDensity.current
    val sizeScale = when (size) {
        DanmakuFontSize.SMALL -> 0.78f
        DanmakuFontSize.NORMAL -> 0.96f
        DanmakuFontSize.LARGE -> 1.18f
    }
    AndroidView(
        factory = { DanmakuRenderView(it) },
        modifier = Modifier.fillMaxSize(),
        onRelease = { view -> view.release() },
        update = { view ->
            view.bind(
                player = player,
                realtime = realtime,
                items = items,
                specialEnabled = specialEnabled,
                specialPoolItems = specialPoolItems,
                expressions = expressions,
                expressionBitmaps = expressionBitmaps,
                areaPercent = areaPercent,
                sizeScale = sizeScale,
                opacityPercent = opacity,
                density = density.density,
                scaledDensity = density.density * density.fontScale,
                scrollDurationMs = speed.scrollDurationMs,
                filters = filters,
                normalTopInsetPx = 28f * density.density,
                normalBottomInsetPx = 126f * density.density,
            )
        },
    )
}

internal data class PreparedDanmaku(
    val item: BiliApiClient.DanmakuItem,
    val lane: Int,
    val textSizePx: Float,
    val textWidthPx: Float,
    val baselineOffsetPx: Float,
    val textCacheKey: DanmakuTextCache.Key? = null,
    val expressionUrl: String? = null,
)

/**
 * 四类弹幕屏蔽开关：开启即对应类型完全不显示。彩色弹幕以 color != 0xFFFFFF 判定，
 * 直接隐藏、不转白。滚动类包含普通滚动（mode 1/2/3）与逆向滚动（mode 6）；
 * 顶部/底部仅对应固定弹幕 mode 5/mode 4。
 */
internal data class DanmakuFilters(
    val hideScroll: Boolean = false,
    val hideTop: Boolean = false,
    val hideBottom: Boolean = false,
    val hideColor: Boolean = false,
) {
    fun hides(item: BiliApiClient.DanmakuItem): Boolean = when {
        hideScroll && (item.mode in 1..3 || item.mode == 6) -> true
        hideTop && item.mode == 5 -> true
        hideBottom && item.mode == 4 -> true
        hideColor && (item.color != 0xFFFFFFL || item.colorful > 0) -> true
        else -> false
    }
}

/** mode 4（底部固定）/ mode 5（顶部固定）：居中显示、不横向滚动。 */
internal fun BiliApiClient.DanmakuItem.isFixedDanmaku(): Boolean = mode == 4 || mode == 5

private data class DanmakuLaneOccupancy(
    val startTimeMs: Long,
    val textWidthPx: Float,
    val leftToRight: Boolean,
)

/**
 * True only when [next] is a genuine append of [previous]: strictly larger and sharing every
 * previously seen item by reference (the danmaku accumulator snapshots grow in place). This
 * gates [DanmakuRenderView]'s incremental placement fast path — a cold start, shrink or
 * replacement must fall back to a full rebuild.
 */
internal fun canAppendDanmakuIncrementally(
    previous: List<BiliApiClient.DanmakuItem>?,
    next: List<BiliApiClient.DanmakuItem>,
): Boolean {
    if (previous == null || next.size <= previous.size) return false
    for (index in previous.indices) {
        if (next[index] !== previous[index]) return false
    }
    return true
}

/**
 * Pure, JVM-testable greedy lane scheduler shared by [DanmakuRenderView]. It reproduces the
 * exact deterministic lane assignment of the original full rebuild, but keeps lane occupancy
 * state across calls so a progressive danmaku batch only lays out its NEW tail instead of
 * re-walking the whole accumulated list on the main thread (the startup jank fix). A full
 * [rebuild] is still available for geometry/settings changes; seeks reset nothing (the draw
 * pass handles them via the view's visibleFromPosition) and the result of incremental appends
 * is byte-identical to a full rebuild, preserving deterministic lane scheduling.
 *
 * Lane layers follow the B站 mode: scrolling (mode 1/2/3/6), top-fixed (mode 5) and
 * bottom-fixed (mode 4) each keep an independent logical occupancy group. They share the same
 * physical display area, so different modes may occupy the same y position; within a group the
 * same release rules still prevent same-type overlap.
 */
/** Binary search keeps a seek/settings rebuild close to the current playback window. */
internal fun danmakuItemLowerBound(items: List<BiliApiClient.DanmakuItem>, timeMs: Long): Int {
    var low = 0
    var high = items.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (items[middle].timeMs < timeMs) low = middle + 1 else high = middle
    }
    return low
}

/**
 * Keeps existing on-screen placements intact during a mid-video rebuild (e.g. when the sliding
 * window evicts an older segment or settings change) until the new background placement catches
 * up to [playbackPositionMs] or completes the first slice.
 */
internal fun shouldPublishDanmakuPlacementSlice(
    hasExistingPlacements: Boolean,
    firstLayoutSlice: Boolean,
    publishedPlacedCount: Int,
    sliceEnd: Int,
    lastProcessedTimeMs: Long?,
    playbackPositionMs: Long,
): Boolean {
    if (!hasExistingPlacements || !firstLayoutSlice) return true
    if (publishedPlacedCount >= sliceEnd) return true
    return lastProcessedTimeMs != null && lastProcessedTimeMs >= playbackPositionMs
}

internal fun danmakuPanelStatusText(
    enabled: Boolean,
    realtime: Boolean,
    loading: Boolean,
    error: String?,
    itemCount: Int,
    totalCount: Long = 0L,
    windowComplete: Boolean = true,
): String = when {
    !enabled -> "弹幕已关闭"
    realtime && loading -> "正在连接直播弹幕…"
    loading -> "正在加载弹幕…"
    error != null -> error
    realtime && itemCount > 0 -> "直播弹幕已连接"
    realtime -> "直播弹幕已连接，等待新弹幕"
    itemCount > 0 && !windowComplete && totalCount > itemCount ->
        "当前时段已加载 $itemCount 条（全片共约 $totalCount 条）"
    itemCount > 0 && !windowComplete -> "当前时段已加载 $itemCount 条弹幕"
    itemCount > 0 -> "已加载 $itemCount 条弹幕"
    else -> "该视频暂无可显示的 TV 弹幕"
}

internal class DanmakuPlacementEngine(
    private val viewportWidthPx: Int,
    private val laneCount: Int,
    private val laneHeightPx: Float,
    private val horizontalGapPx: Float,
    private val sizeScale: Float,
    private val scaledDensity: Float,
    private val measureText: (textSizePx: Float, text: String) -> Float,
    private val baselineOffsetFor: (textSizePx: Float) -> Float,
    private val scrollDurationMs: Long = DANMAKU_SCROLL_DURATION_MS,
    private val fixedDurationMs: Long = DANMAKU_FIXED_DURATION_MS,
    private val filters: DanmakuFilters = DanmakuFilters(),
    private val textCacheKeyFor: (BiliApiClient.DanmakuItem, Float) -> DanmakuTextCache.Key? = { _, _ -> null },
    private val expressionUrlFor: (BiliApiClient.DanmakuItem) -> String? = { null },
    private val specialWidthOverrideFor: (BiliApiClient.DanmakuItem, Float, Float) -> Float = { _, _, width -> width },
) {
    private val scrollLaneOccupancies = arrayOfNulls<DanmakuLaneOccupancy>(laneCount)
    private val topLaneOccupancies = arrayOfNulls<DanmakuLaneOccupancy>(laneCount)
    private val bottomLaneOccupancies = arrayOfNulls<DanmakuLaneOccupancy>(laneCount)
    val placements = ArrayList<PreparedDanmaku>()
    var unsupportedCount = 0; private set
    var filteredCount = 0; private set
    var laneRejectedCount = 0; private set

    /** Number of leading items of the last synced list already visited (placed or dropped). */
    var placedCount: Int = 0
        private set

    /** Drops all state and lays out [items] from scratch. */
    fun rebuild(items: List<BiliApiClient.DanmakuItem>) {
        scrollLaneOccupancies.indices.forEach { scrollLaneOccupancies[it] = null }
        topLaneOccupancies.indices.forEach { topLaneOccupancies[it] = null }
        bottomLaneOccupancies.indices.forEach { bottomLaneOccupancies[it] = null }
        placements.clear()
        unsupportedCount = 0; filteredCount = 0; laneRejectedCount = 0
        placedCount = 0
        appendTail(items, startIndex = 0)
    }

    /**
     * Lays out only [items][startIndex] onward, continuing the lane occupancy left by earlier
     * appends. Must only be called with a genuine prefix growth of the previously synced list
     * (see [canAppendDanmakuIncrementally]); the greedy algorithm only consults already-placed
     * items, so the result equals a full rebuild.
     */
    fun appendTail(
        items: List<BiliApiClient.DanmakuItem>,
        startIndex: Int = placedCount,
        endExclusive: Int = items.size,
        shouldYield: () -> Boolean = { false },
    ) {
        var index = startIndex
        val safeEnd = endExclusive.coerceIn(startIndex, items.size)
        while (index < safeEnd) {
            val item = items[index]
            if (!isTvRenderableDanmakuMode(item.mode)) unsupportedCount++
            else if (filters.hides(item)) filteredCount++
            if (isTvRenderableDanmakuMode(item.mode) && !filters.hides(item)) {
                val textSizePx = (item.fontSize * sizeScale)
                    .coerceIn(15f, 42f) * scaledDensity
                val baseTextWidthPx = measureText(textSizePx, item.text)
                val textWidthPx = specialWidthOverrideFor(item, textSizePx, baseTextWidthPx)
                val leftToRight = item.mode == 6
                // B站模式：滚动、顶部固定、底部固定各自维护逻辑轨道，但共用同一
                // 屏幕区域；不同类型可以落在同一 y，同一类型内部仍按释放规则避免重叠。
                val laneOccupancies = when (item.mode) {
                    5 -> topLaneOccupancies
                    4 -> bottomLaneOccupancies
                    else -> scrollLaneOccupancies
                }
                val fixedLayer = item.mode == 5 || item.mode == 4
                var lane: Int? = null
                var selectedReleaseTime = Long.MAX_VALUE
                // Preserve the original first/last/min selection while avoiding a new release-time
                // List for every message in a dense segment.
                for (candidate in laneOccupancies.indices) {
                    val occupancy = laneOccupancies[candidate]
                    val releaseTime = when {
                        occupancy == null -> Long.MIN_VALUE
                        fixedLayer -> occupancy.startTimeMs + fixedDurationMs
                        else -> danmakuLaneReleaseTimeMs(
                            previousStartTimeMs = occupancy.startTimeMs,
                            previousTextWidthPx = occupancy.textWidthPx,
                            nextTextWidthPx = textWidthPx,
                            viewportWidthPx = viewportWidthPx,
                            sameDirection = occupancy.leftToRight == leftToRight,
                            scrollDurationMs = scrollDurationMs,
                            horizontalGapPx = horizontalGapPx,
                        )
                    }
                    when {
                        item.mode == 5 && releaseTime <= item.timeMs -> {
                            lane = candidate
                            selectedReleaseTime = releaseTime
                            break
                        }
                        item.mode == 4 && releaseTime <= item.timeMs -> {
                            lane = candidate
                            selectedReleaseTime = releaseTime
                        }
                        !fixedLayer && releaseTime < selectedReleaseTime -> {
                            lane = candidate
                            selectedReleaseTime = releaseTime
                        }
                    }
                }
                if (lane != null && item.timeMs >= selectedReleaseTime) {
                    val baselineOffsetPx = baselineOffsetFor(textSizePx)
                    val exprUrl = expressionUrlFor(item)
                    placements.add(
                        PreparedDanmaku(
                            item = item,
                            lane = lane,
                            textSizePx = textSizePx,
                            textWidthPx = textWidthPx,
                            baselineOffsetPx = baselineOffsetPx,
                            textCacheKey = if (exprUrl != null) null else textCacheKeyFor(item, textSizePx),
                            expressionUrl = exprUrl,
                        ),
                    )
                    laneOccupancies[lane] = DanmakuLaneOccupancy(
                        startTimeMs = item.timeMs,
                        textWidthPx = textWidthPx,
                        leftToRight = leftToRight,
                    )
                } else laneRejectedCount++
            }
            index++
            // At least one item makes progress even if a single font measurement is slow.
            if (shouldYield()) break
        }
        placedCount = index
    }
}

internal class DanmakuRenderView(context: Context) : View(context) {
    private var realtime = false
    private fun timelinePositionMs(): Long = if (realtime) SystemClock.elapsedRealtime()
        else player?.currentPosition?.coerceAtLeast(0L) ?: 0L
    private val clock = DanmakuClock()
    private val textCache = DanmakuTextCache { postInvalidateOnAnimation() }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var firstVisibleLogged = false
    private var firstLayoutSlice = true
    private var directTextDraws = 0L
    private var cachedBitmapDraws = 0L
    private var layoutStartedAtMs = SystemClock.elapsedRealtime()
    private val renderId = com.bili.tv.diagnostics.DiagnosticTrace.id()
    private val performance = com.bili.tv.diagnostics.DiagnosticFrameWindow()
    private val placementTiming = com.bili.tv.diagnostics.DiagnosticMetricWindow()
    private val measureTiming = com.bili.tv.diagnostics.DiagnosticMetricWindow()
    private val scrollCounts = com.bili.tv.diagnostics.DiagnosticMetricWindow()
    private val topCounts = com.bili.tv.diagnostics.DiagnosticMetricWindow()
    private val bottomCounts = com.bili.tv.diagnostics.DiagnosticMetricWindow()
    private var windowAt = android.os.SystemClock.elapsedRealtime()
    private var visibleScroll = 0
    private var visibleTop = 0
    private var visibleBottom = 0
    private var cacheHitsAt = 0L
    private var cacheMissesAt = 0L
    private val performanceReporter = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (performance.draw.maxValue > 50 || performance.interval.maxValue > 100 ||
                android.os.SystemClock.elapsedRealtime() - windowAt >= if (DiagnosticLogger.isRecording) 5000 else 30000)
                reportPerformance("periodic")
            postDelayed(this, 5000)
        }
    }
    private fun reportPerformance(reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        DiagnosticLogger.event("danmaku", "render_summary", performance.interval.fields("intervalMs") +
            performance.draw.fields("drawCpuMs") + performance.visible.fields("onScreen") + placementTiming.fields("placementMs") +
            measureTiming.fields("measureMs") + scrollCounts.fields("scrollCount") + topCounts.fields("topCount") +
            bottomCounts.fields("bottomCount") + mapOf("renderInstance" to renderId,
                "engineId" to player?.let { System.identityHashCode(it) }, "windowMs" to now - windowAt,
                "reason" to reason, "longIntervals" to performance.longIntervals,
                "visibleScroll" to visibleScroll, "visibleTop" to visibleTop, "visibleBottom" to visibleBottom,
                "loaded" to items.size, "prepared" to placements.size, "backlog" to (danmakuItemLowerBound(layoutItems,
                    timelinePositionMs() + PREPARE_AHEAD_MS) -
                    maxOf(layoutStartIndex, publishedPlacedCount)).coerceAtLeast(0),
                "deferred" to layoutItems.size - danmakuItemLowerBound(layoutItems,
                    timelinePositionMs() + PREPARE_AHEAD_MS),
                "filtered" to publishedFilteredCount, "unsupported" to publishedUnsupportedCount, "laneRejected" to publishedRejectedCount,
                "textCacheHits" to textCacheHits - cacheHitsAt, "textCacheMisses" to textCacheMisses - cacheMissesAt,
                "textCacheEntries" to synchronized(textWidthCache) { textWidthCache.size }, "textCacheClears" to textCacheClears,
                "positionMs" to player?.currentPosition, "visibleFromMs" to visibleFromPosition,
                "width" to width, "height" to height, "refreshHz" to display?.refreshRate,
                "areaPercent" to areaPercent, "sizeScale" to sizeScale, "density" to density,
                "opacityPercent" to opacityPercent, "scrollDurationMs" to scrollDurationMs,
                "filters" to filters.toString(), "hardwareAccelerated" to isHardwareAccelerated,
                "textPassesPerItem" to if (hwShadowSupported) 1 else 2, "playing" to player?.isPlaying,
                "placementThread" to "background", "bitmapCacheBytes" to textCache.byteCount,
                "bitmapCacheHits" to textCache.hits, "bitmapCacheMisses" to textCache.misses,
                "bitmapPending" to textCache.pendingCount, "bitmapBuildCpuMsAvg" to textCache.buildCpuMsAvg,
                "bitmapBuildCpuMsMax" to textCache.buildCpuMsMax, "directTextDraws" to directTextDraws,
                "cachedBitmapDraws" to cachedBitmapDraws,
                "clock" to "monotonic_synced", "metricScope" to "view_cpu_not_gpu_or_presented_frames"))
        performance.reset(); placementTiming.reset(); measureTiming.reset(); windowAt = now
        scrollCounts.reset(); topCounts.reset(); bottomCounts.reset()
        cacheHitsAt = textCacheHits; cacheMissesAt = textCacheMisses
        directTextDraws = 0; cachedBitmapDraws = 0
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    // Hardware canvas only renders setShadowLayer text since API 28. On older platforms the
    // separate stroked outline pass is kept so danmaku stay readable everywhere.
    private val hwShadowSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    private var player: Player? = null
    private var items: List<BiliApiClient.DanmakuItem> = emptyList()
    private var placements: List<PreparedDanmaku> = emptyList()
    // Incremental layout state: progressive danmaku batches append only the NEW tail through
    // [DanmakuPlacementEngine] instead of re-walking the whole accumulated list on the main
    // thread, which was the startup jank when danmaku began playing.
    private var placementEngine: DanmakuPlacementEngine? = null
    // Latest list targeted by the incremental, frame-budgeted placement worker. This can grow
    // while an earlier tail is still being placed; genuine prefix growth simply extends the same
    // job instead of restarting it or blocking the UI thread.
    private var layoutItems: List<BiliApiClient.DanmakuItem> = emptyList()
    private var placementChunkScheduled = false
    private val placementScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var placementJob: Job? = null
    private var layoutGeneration = 0L
    private val specialDrawer = SpecialDanmakuDrawer()
    private val expressionDstRect = android.graphics.RectF()
    private var specialEnabled: Boolean = true
    private var specialPoolItems: List<BiliApiClient.DanmakuItem> = emptyList()
    private var expressions: List<DanmakuExpression> = emptyList()
    private var expressionBitmaps: Map<String, android.graphics.Bitmap> = emptyMap()
    private var specialSpecs: List<SpecialDanmakuSpec> = emptyList()
    private var maxSpecialDurationMs: Long = 0L
    private var specialJob: Job? = null
    private var specialGeneration = 0L
    private var normalTopInsetPx: Float = 0f
    private var normalBottomInsetPx: Float = 0f
    private var livePlacement: LiveDanmakuPlacement? = null
    private val liveIncoming = ArrayDeque<BiliApiClient.DanmakuItem>()
    private var liveLastSeenId = 0L
    private var liveNextUpdateMs = 0L
    internal fun livePlacementSnapshot(): Pair<Long, List<PreparedDanmaku>> = layoutGeneration to placements.toList()
    private var publishedPlacedCount = 0
    private var publishedFilteredCount = 0
    private var publishedUnsupportedCount = 0
    private var publishedRejectedCount = 0
    private var pendingMeasureSamples = ArrayList<Double>()
    private var areaPercent: Int = 100
    private var sizeScale: Float = 1f
    private var opacityPercent: Int = 100
    private var density: Float = 1f
    private var scaledDensity: Float = 1f
    private var scrollDurationMs: Long = DANMAKU_SCROLL_DURATION_MS
    private var filters: DanmakuFilters = DanmakuFilters()
    private var renderLaneHeightPx: Float = 1f
    private var layoutStartIndex: Int = 0
    private var laneHeightPx: Float = 1f
    private var previousPosition: Long = Long.MIN_VALUE
    private var visibleFromPosition: Long = 0L
    private var playerListenerRegistered = false
    // Measuring text is the dominant cost of every lane rebuild (font size + area changes, and
    // each incremental danmaku batch during loading). Cache widths per (size, text) so rebuilds
    // only lane-assign instead of re-measuring thousands of strings on the main thread. The cache
    // is static so a recreated player (e.g. returning from a detail page) reuses the widths from
    // its first play instead of measuring the whole episode again.
    private companion object {
        private const val TEXT_WIDTH_CACHE_LIMIT = 8_000
        // Keep text measurement + lane scheduling bounded per TV frame. A dense PGC segment can
        // contain tens of thousands of items, so laying out the full segment in AndroidView.update
        // causes a visible multi-second main-thread stall.
        private const val PLACEMENT_ITEMS_PER_FRAME = 48
        private const val PLACEMENT_BUDGET_NS = 2_000_000L
        private const val PREPARE_AHEAD_MS = 30_000L
        private val textWidthCache = HashMap<String, Float>()
        private var textCacheHits = 0L
        private var textCacheMisses = 0L
        private var textCacheClears = 0L

        private fun cachedTextWidthPx(
            paint: Paint,
            textSizePx: Float,
            text: String,
        ): Float {
            val key = "$textSizePx\u0000$text"
            synchronized(textWidthCache) {
                textWidthCache[key]?.let { textCacheHits++; return it }
                textCacheMisses++
            }
            paint.textSize = textSizePx
            val measured = paint.measureText(text)
            synchronized(textWidthCache) {
                if (textWidthCache.size >= TEXT_WIDTH_CACHE_LIMIT) {
                    textCacheClears++; textWidthCache.clear()
                }
                textWidthCache[key] = measured
            }
            return measured
        }

        private fun clearTextWidthCache() {
            synchronized(textWidthCache) { textCacheClears++; textWidthCache.clear() }
        }
    }
    private val placementChunkRunnable = Runnable {
        placementChunkScheduled = false
        if (realtime) {
            updateLivePlacement()
            return@Runnable
        }
        val engine = placementEngine ?: return@Runnable
        if (placementJob?.isActive == true) return@Runnable
        val target = layoutItems
        val generation = layoutGeneration
        val start = maxOf(publishedPlacedCount, layoutStartIndex)
        val position = timelinePositionMs()
        // Publish the first short slice before preparing the whole look-ahead window.
        val horizon = if (firstLayoutSlice) position + 1_000L else position + PREPARE_AHEAD_MS
        val end = danmakuItemLowerBound(target, horizon)
        if (start >= end) return@Runnable
        val hasExistingPlacements = placements.isNotEmpty()
        val isFirstSlice = firstLayoutSlice
        placementJob = placementScope.launch {
            val result = withContext(Dispatchers.Default) {
                val timings = ArrayList<Double>()
                var cursor = start
                val batchEnd = minOf(end, start + 96)
                val jobAt = System.nanoTime()
                while (cursor < batchEnd) {
                    ensureActive()
                    val at = System.nanoTime()
                    engine.appendTail(target, cursor, (cursor + PLACEMENT_ITEMS_PER_FRAME).coerceAtMost(batchEnd),
                        shouldYield = { System.nanoTime() - at >= PLACEMENT_BUDGET_NS })
                    timings.add((System.nanoTime() - at) / 1_000_000.0)
                    cursor = engine.placedCount
                    if (System.nanoTime() - jobAt >= 4_000_000L) break
                    yield()
                }
                val lastProcessedTimeMs = if (cursor > start) target[cursor - 1].timeMs else null
                val publishNow = shouldPublishDanmakuPlacementSlice(
                    hasExistingPlacements = hasExistingPlacements,
                    firstLayoutSlice = isFirstSlice,
                    publishedPlacedCount = cursor,
                    sliceEnd = end,
                    lastProcessedTimeMs = lastProcessedTimeMs,
                    playbackPositionMs = position,
                )
                Triple(if (publishNow) engine.placements.toList() else null, timings, publishNow)
            }
            if (generation != layoutGeneration || engine !== placementEngine) return@launch
            publishedPlacedCount = engine.placedCount
            if (publishedPlacedCount >= end) firstLayoutSlice = false
            publishedFilteredCount = engine.filteredCount
            publishedUnsupportedCount = engine.unsupportedCount
            publishedRejectedCount = engine.laneRejectedCount
            result.second.forEach { placementTiming.add(it) }
            pendingMeasureSamples.forEach { measureTiming.add(it) }
            pendingMeasureSamples.clear()
            result.first?.let { readyPlacements ->
                placements = readyPlacements
                renderLaneHeightPx = laneHeightPx
                if (hasExistingPlacements && result.third) firstLayoutSlice = false
                postInvalidateOnAnimation()
            }
            placementJob = null
            schedulePlacementChunk()
        }
    }
    private fun enqueueLiveItems() {
        for (item in items) {
            if (item.id <= liveLastSeenId) continue
            liveLastSeenId = item.id
            if (liveIncoming.size >= LiveDanmakuPlacement.MAX_PENDING) liveIncoming.removeFirst()
            liveIncoming.addLast(item)
        }
    }

    private fun updateLivePlacement() {
        val live = livePlacement ?: return
        if (placementJob?.isActive == true) return
        val generation = layoutGeneration
        val incoming = liveIncoming.toList()
        liveIncoming.clear()
        val position = timelinePositionMs()
        placementJob = placementScope.launch {
            val result = withContext(Dispatchers.Default) {
                val at = System.nanoTime()
                val snapshot = live.update(incoming, position) { System.nanoTime() - at >= PLACEMENT_BUDGET_NS }
                Triple(snapshot, live.nextUpdateMs(), (System.nanoTime() - at) / 1_000_000.0)
            }
            if (generation != layoutGeneration || live !== livePlacement) return@launch
            placements = result.first
            liveNextUpdateMs = result.second
            placementTiming.add(result.third)
            pendingMeasureSamples.forEach { measureTiming.add(it) }
            pendingMeasureSamples.clear()
            renderLaneHeightPx = laneHeightPx
            placementJob = null
            postInvalidateOnAnimation()
            schedulePlacementChunk()
        }
    }
    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            player?.let { clock.step(System.nanoTime(), timelinePositionMs(), isPlaying,
                if (realtime) 1f else it.playbackParameters.speed) }
            reportPerformance("playing_changed")
            postInvalidateOnAnimation()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            postInvalidateOnAnimation()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (realtime) return
            reportPerformance("timeline_discontinuity_$reason")
            val position = newPosition.positionMs.coerceAtLeast(0L)
            clock.reset()
            textCache.discardPending()
            placements = emptyList()
            previousPosition = position
            visibleFromPosition = position
            restartPlacementLayout()
            postInvalidateOnAnimation()
        }
    }

    fun bind(
        player: Player,
        items: List<BiliApiClient.DanmakuItem>,
        areaPercent: Int,
        sizeScale: Float,
        opacityPercent: Int,
        density: Float,
        scaledDensity: Float,
        scrollDurationMs: Long,
        filters: DanmakuFilters,
        realtime: Boolean = false,
        specialEnabled: Boolean = true,
        specialPoolItems: List<BiliApiClient.DanmakuItem> = emptyList(),
        expressions: List<DanmakuExpression> = emptyList(),
        expressionBitmaps: Map<String, android.graphics.Bitmap> = emptyMap(),
        normalTopInsetPx: Float = 0f,
        normalBottomInsetPx: Float = 0f,
    ) {
        val playerChanged = this.player !== player || this.realtime != realtime
        val opacityChanged = this.opacityPercent != opacityPercent
        val itemsChanged = this.items !== items
        val specialChanged = this.specialEnabled != specialEnabled
        val specialPoolChanged = this.specialPoolItems !== specialPoolItems
        val expressionsChanged = this.expressions != expressions || this.expressionBitmaps !== expressionBitmaps
        val insetsChanged = this.normalTopInsetPx != normalTopInsetPx ||
            this.normalBottomInsetPx != normalBottomInsetPx
        // Text widths only depend on font size/density, so keep the cache across incremental
        // danmaku batches and clear it only when the measurement context changes.
        val sizeChanged = this.sizeScale != sizeScale ||
            this.density != density ||
            this.scaledDensity != scaledDensity
        val areaChanged = this.areaPercent != areaPercent || insetsChanged
        val speedChanged = this.scrollDurationMs != scrollDurationMs
        val filtersChanged = this.filters != filters
        val layoutChanged = itemsChanged || areaChanged || sizeChanged ||
            speedChanged || filtersChanged || specialChanged || expressionsChanged
        if (playerChanged || areaChanged || sizeChanged || speedChanged || filtersChanged || specialChanged) reportPerformance("binding_changed")
        if (sizeChanged || specialChanged) {
            if (sizeChanged) clearTextWidthCache()
            textCache.clear()
        }
        if (playerChanged) unregisterPlayerListener()
        this.player = player
        this.realtime = realtime
        this.items = items
        this.specialEnabled = specialEnabled
        this.specialPoolItems = specialPoolItems
        this.expressions = expressions
        this.expressionBitmaps = expressionBitmaps
        this.normalTopInsetPx = normalTopInsetPx.coerceAtLeast(0f)
        this.normalBottomInsetPx = normalBottomInsetPx.coerceAtLeast(0f)
        this.areaPercent = areaPercent.coerceIn(10, 100)
        this.sizeScale = sizeScale
        this.opacityPercent = opacityPercent.coerceIn(10, 100)
        this.density = density
        this.scaledDensity = scaledDensity
        this.scrollDurationMs = scrollDurationMs.coerceAtLeast(1L)
        this.filters = filters
        if (playerChanged) {
            clock.reset()
            placements = emptyList()
            specialSpecs = emptyList()
            maxSpecialDurationMs = 0L
            val position = timelinePositionMs()
            previousPosition = position
            visibleFromPosition = position
            registerPlayerListener()
        }
        if (playerChanged || itemsChanged || specialChanged || specialPoolChanged) {
            rebuildSpecialSpecs()
        }
        if (layoutChanged || playerChanged) {
            val engine = placementEngine
            // Progressive snapshots may arrive faster than a low-power TV can measure them. If
            // the target is genuine prefix growth, extend the in-flight frame-budgeted job. A
            // geometry/settings/non-prefix change starts a fresh chunked rebuild.
            if (realtime && !playerChanged && !areaChanged && !sizeChanged &&
                !speedChanged && !filtersChanged && !specialChanged && !expressionsChanged && livePlacement != null) {
                enqueueLiveItems()
                schedulePlacementChunk()
            } else if (itemsChanged && !playerChanged && !areaChanged && !sizeChanged &&
                !speedChanged && !filtersChanged && !specialChanged && !expressionsChanged &&
                engine != null && canAppendDanmakuIncrementally(layoutItems, items)
            ) {
                layoutItems = items
                schedulePlacementChunk()
            } else {
                restartPlacementLayout()
            }
        }
        if (playerChanged || layoutChanged || opacityChanged || specialPoolChanged) postInvalidateOnAnimation()
    }

    private fun rebuildSpecialSpecs() {
        specialGeneration++
        specialJob?.cancel()
        specialJob = null
        if (!specialEnabled || realtime) {
            specialSpecs = emptyList()
            maxSpecialDurationMs = 0L
            return
        }
        val segItems = items
        val poolItems = specialPoolItems
        if (poolItems.isEmpty() && segItems.none { isSpecialDanmakuMode(it.mode) }) {
            specialSpecs = emptyList()
            maxSpecialDurationMs = 0L
            return
        }
        val gen = specialGeneration
        specialJob = placementScope.launch {
            val (parsed, maxDuration) = withContext(Dispatchers.Default) {
                parseSpecialDanmakuList(segItems, poolItems)
            }
            if (gen != specialGeneration) return@launch
            specialSpecs = parsed
            maxSpecialDurationMs = maxDuration
            specialJob = null
            postInvalidateOnAnimation()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        cacheHitsAt = textCacheHits; cacheMissesAt = textCacheMisses
        postDelayed(performanceReporter, 5000)
        registerPlayerListener()
        rebuildSpecialSpecs()
        restartPlacementLayout()
        postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        reportPerformance("detached")
        removeCallbacks(performanceReporter)
        removeCallbacks(placementChunkRunnable)
        placementChunkScheduled = false
        unregisterPlayerListener()
        layoutGeneration++
        placementJob?.cancel()
        placementJob = null
        specialGeneration++
        specialJob?.cancel()
        specialJob = null
        specialSpecs = emptyList()
        maxSpecialDurationMs = 0L
        placementEngine = null
        livePlacement = null
        liveIncoming.clear()
        textCache.clear()
        clock.reset()
        super.onDetachedFromWindow()
    }

    fun release() {
        textCache.release()
        placementScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        restartPlacementLayout()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val drawAt = System.nanoTime()
        super.onDraw(canvas)
        val activePlayer = player ?: return
        val rawPosition = timelinePositionMs()
        if (previousPosition != Long.MIN_VALUE && danmakuNeedsFallbackTimelineReset(previousPosition, rawPosition)) {
            clock.reset()
        }
        val position = if (realtime) rawPosition else
            clock.step(drawAt, rawPosition, activePlayer.isPlaying, activePlayer.playbackParameters.speed)
        schedulePlacementChunk()
        if ((placements.isEmpty() && specialSpecs.isEmpty()) || width <= 0 || height <= 0) {
            performance.frame(drawAt, false, 60.0)
            if (activePlayer.isPlaying && isAttachedToWindow) postInvalidateOnAnimation()
            return
        }
        performance.frame(drawAt, activePlayer.isPlaying && isShown && isAttachedToWindow,
            display?.refreshRate?.toDouble() ?: 60.0)
        visibleScroll = 0; visibleTop = 0; visibleBottom = 0
        if (
            previousPosition == Long.MIN_VALUE ||
            danmakuNeedsFallbackTimelineReset(previousPosition, rawPosition)
        ) {
            performance.reset()
            visibleFromPosition = position
        }
        previousPosition = rawPosition

        val earliestTime = maxOf(
            position - maxOf(scrollDurationMs, DANMAKU_FIXED_DURATION_MS),
            visibleFromPosition,
        )
        var index = lowerBound(earliestTime)
        val alpha = (opacityPercent / 100f * 255f).roundToInt().coerceIn(0, 255)
        if (hwShadowSupported) {
            // A single pass with a tight shadow replaces the separate stroked outline pass,
            // which is the dominant per-frame text cost and the main cause of scroll jank.
            fillPaint.setShadowLayer(
                1.5f * density,
                0f,
                0f,
                android.graphics.Color.argb(alpha, 0, 0, 0),
            )
        } else {
            outlinePaint.color = android.graphics.Color.argb(alpha, 0, 0, 0)
            outlinePaint.strokeWidth = 1.5f * density
        }
        var lastTextSize = -1f
        var cacheRequests = 0
        bitmapPaint.alpha = alpha
        while (index < placements.size) {
            val placement = placements[index++]
            val item = placement.item
            if (item.timeMs > position) break
            val isFixed = item.isFixedDanmaku()
            val duration = if (isFixed) DANMAKU_FIXED_DURATION_MS else scrollDurationMs
            val age = position - item.timeMs
            if (!danmakuIsVisible(age, duration)) continue
            val progress = (age.toFloat() / duration).coerceIn(0f, 1f)
            val x = when {
                // 顶部/底部固定弹幕始终水平居中，不随播放进度横向移动。
                isFixed -> (width - placement.textWidthPx) / 2f
                item.mode == 6 -> {
                    -placement.textWidthPx + (width + placement.textWidthPx) * progress
                }
                else -> width - (width + placement.textWidthPx) * progress
            }
            val baseline = normalTopInsetPx + renderLaneHeightPx * placement.lane + placement.baselineOffsetPx
            if (x < width && x + placement.textWidthPx > 0 && baseline > normalTopInsetPx && baseline - placement.textSizePx < height - normalBottomInsetPx) {
                when (item.mode) { 4 -> visibleBottom++; 5 -> visibleTop++; else -> visibleScroll++ }
            }
            val rgb = item.color and 0xFFFFFF
            val exprBitmap = if (specialEnabled) placement.expressionUrl?.let { expressionBitmaps[it] } else null
            if (exprBitmap != null && !exprBitmap.isRecycled) {
                val drawH = (placement.textSizePx * 1.45f).coerceAtMost(renderLaneHeightPx * 1.15f)
                val drawW = drawH * (exprBitmap.width.toFloat() / exprBitmap.height.coerceAtLeast(1).toFloat())
                val laneTop = normalTopInsetPx + renderLaneHeightPx * placement.lane
                val top = laneTop + (renderLaneHeightPx - drawH) / 2f
                expressionDstRect.set(x, top, x + drawW, top + drawH)
                canvas.drawBitmap(exprBitmap, null, expressionDstRect, bitmapPaint)
                cachedBitmapDraws++
                continue
            }
            val cached = placement.textCacheKey?.let { textCache.lookup(it) }
            if (cached != null) {
                canvas.drawBitmap(cached.bitmap, x - cached.padding, baseline - cached.baseline, bitmapPaint)
                cachedBitmapDraws++
                continue
            }
            if (cacheRequests < 8 && placement.textCacheKey?.let { textCache.request(it, visible = true) } == true) cacheRequests++
            directTextDraws++
            if (placement.textSizePx != lastTextSize) {
                fillPaint.textSize = placement.textSizePx
                lastTextSize = placement.textSizePx
            }
            val useGradient = specialEnabled && item.colorful > 0
            if (useGradient) {
                fillPaint.color = android.graphics.Color.argb(alpha, 255, 255, 255)
                fillPaint.shader = android.graphics.LinearGradient(
                    x,
                    0f,
                    x + placement.textWidthPx.coerceAtLeast(1f),
                    0f,
                    DANMAKU_COLORFUL_GRADIENT_COLORS,
                    null,
                    android.graphics.Shader.TileMode.CLAMP,
                )
                outlinePaint.textSize = placement.textSizePx
                outlinePaint.color = android.graphics.Color.argb(alpha, 0, 0, 0)
                outlinePaint.strokeWidth = 1.5f * density
                canvas.drawText(item.text, x, baseline, outlinePaint)
                canvas.drawText(item.text, x, baseline, fillPaint)
                fillPaint.shader = null
            } else {
                fillPaint.color = android.graphics.Color.argb(
                    alpha,
                    ((rgb shr 16) and 0xFF).toInt(),
                    ((rgb shr 8) and 0xFF).toInt(),
                    (rgb and 0xFF).toInt(),
                )
                if (hwShadowSupported) {
                    canvas.drawText(item.text, x, baseline, fillPaint)
                } else {
                    outlinePaint.textSize = placement.textSizePx
                    canvas.drawText(item.text, x, baseline, outlinePaint)
                    canvas.drawText(item.text, x, baseline, fillPaint)
                }
            }
        }

        var visibleSpecial = 0
        if (specialEnabled && !realtime && specialSpecs.isNotEmpty()) {
            val videoSize = activePlayer.videoSize
            val contentRect = computeVideoContentRect(
                viewWidth = width,
                viewHeight = height,
                videoWidth = videoSize.width,
                videoHeight = videoSize.height,
                pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
            )
            val activeSpecials = selectActiveSpecialDanmaku(specialSpecs, maxSpecialDurationMs, position)
            for (spec in activeSpecials) {
                val evaluated = evaluateSpecialDanmaku(spec, position, contentRect, opacityPercent) ?: continue
                specialDrawer.draw(canvas, evaluated, density)
                visibleSpecial++
            }
        }

        // Warm the next comments only after visible comments have had first choice of the
        // bounded worker queue. Alpha is applied when drawing, so opacity changes reuse images.
        var warmIndex = lowerBound(position + 1L)
        var warmScanned = 0
        while (cacheRequests < 8 && warmIndex < placements.size && warmScanned++ < 128) {
            val next = placements[warmIndex++]
            if (next.item.timeMs > position + 2_000L) break
            if (next.textCacheKey?.let { textCache.request(it, visible = false) } == true) cacheRequests++
        }

        val totalVisible = visibleScroll + visibleTop + visibleBottom + visibleSpecial
        performance.visible.add(totalVisible.toDouble())
        if (!firstVisibleLogged && totalVisible > 0) {
            firstVisibleLogged = true
            DiagnosticLogger.event("danmaku", "first_visible", mapOf(
                "renderInstance" to renderId, "positionMs" to rawPosition,
                "sinceLayoutMs" to SystemClock.elapsedRealtime() - layoutStartedAtMs,
                "onScreen" to totalVisible))
        }
        scrollCounts.add(visibleScroll.toDouble()); topCounts.add(visibleTop.toDouble()); bottomCounts.add(visibleBottom.toDouble())
        performance.draw.add((System.nanoTime() - drawAt) / 1_000_000.0)
        if (isAttachedToWindow) {
            if (activePlayer.isPlaying) postInvalidateOnAnimation()
        }
    }

    private fun restartPlacementLayout() {
        firstVisibleLogged = false
        firstLayoutSlice = true
        layoutStartedAtMs = SystemClock.elapsedRealtime()
        layoutGeneration++
        livePlacement = null
        liveIncoming.clear()
        liveLastSeenId = 0L
        liveNextUpdateMs = 0L
        placementJob?.cancel()
        placementJob = null
        publishedPlacedCount = 0
        publishedFilteredCount = 0
        publishedUnsupportedCount = 0
        publishedRejectedCount = 0
        removeCallbacks(placementChunkRunnable)
        placementChunkScheduled = false
        layoutItems = items
        if (width <= 0 || height <= 0 || items.isEmpty()) {
            placements = emptyList()
            placementEngine = null
            return
        }
        fillPaint.textSize = 42f * sizeScale * scaledDensity
        val maximumMetrics = fillPaint.fontMetrics
        laneHeightPx = maximumMetrics.descent - maximumMetrics.ascent +
            DANMAKU_VERTICAL_GAP_DP * density
        val normalAreaHeight = (height - normalTopInsetPx - normalBottomInsetPx).coerceAtLeast(1f)
        val renderHeight = normalAreaHeight * (areaPercent / 100f)
        // B站的“弹幕显示区域”是一个统一区域，不把滚动、顶部、底部硬切成三块。
        // 三类弹幕在各自逻辑轨道中独立排布，因此不同类型可以共享同一物理 y。
        val laneCount = (renderHeight / laneHeightPx).toInt().coerceIn(1, 12)
        val horizontalGapPx = DANMAKU_HORIZONTAL_GAP_DP * density
        val measurementPaint = Paint(fillPaint)
        val measurements = ArrayList<Double>()
        pendingMeasureSamples = measurements
        val measurementLaneHeight = laneHeightPx
        val cacheDensity = density
        val cacheSpecialEnabled = specialEnabled
        val cacheExpressions = expressions
        val cacheExpressionBitmaps = expressionBitmaps
        placementEngine = DanmakuPlacementEngine(
            viewportWidthPx = width,
            laneCount = laneCount,
            laneHeightPx = laneHeightPx,
            horizontalGapPx = horizontalGapPx,
            sizeScale = sizeScale,
            scaledDensity = scaledDensity,
            measureText = { textSizePx, text ->
                val at = System.nanoTime()
                cachedTextWidthPx(measurementPaint, textSizePx, text).also { measurements.add((System.nanoTime() - at) / 1_000_000.0) }
            },
            baselineOffsetFor = { textSizePx ->
                measurementPaint.textSize = textSizePx
                val metrics = measurementPaint.fontMetrics
                (measurementLaneHeight - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent
            },
            scrollDurationMs = scrollDurationMs,
            fixedDurationMs = DANMAKU_FIXED_DURATION_MS,
            filters = filters,
            textCacheKeyFor = { item, textSizePx ->
                DanmakuTextCache.Key(
                    text = item.text,
                    size = textSizePx,
                    rgb = (item.color and 0xFFFFFF).toInt(),
                    density = cacheDensity,
                    shadow = hwShadowSupported,
                    colorful = if (cacheSpecialEnabled) item.colorful else 0,
                    flame = cacheSpecialEnabled && isFlameSpecialDanmaku(item),
                    leftToRight = item.mode == 6,
                )
            },
            expressionUrlFor = { item ->
                if (!cacheSpecialEnabled || cacheExpressions.isEmpty()) null
                else matchDanmakuExpression(item.text, item.timeMs, cacheExpressions)?.imageUrl
                    ?.takeIf { cacheExpressionBitmaps.containsKey(it) }
            },
            specialWidthOverrideFor = { item, textSizePx, baseWidth ->
                if (!cacheSpecialEnabled) {
                    baseWidth
                } else {
                    val exprBmp = if (cacheExpressions.isEmpty()) null
                    else matchDanmakuExpression(item.text, item.timeMs, cacheExpressions)?.imageUrl
                        ?.let { cacheExpressionBitmaps[it] }
                    when {
                        exprBmp != null && !exprBmp.isRecycled -> {
                            val drawH = (textSizePx * 1.45f).coerceAtMost(measurementLaneHeight * 1.15f)
                            drawH * (exprBmp.width.toFloat() / exprBmp.height.coerceAtLeast(1).toFloat())
                        }
                        isFlameSpecialDanmaku(item) -> baseWidth + textSizePx * 2.2f
                        else -> baseWidth
                    }
                }
            },
        )
        // Two lifetimes of warm-up let expired lane occupancy fall away before visible time.
        // Do not measure hours of past/future comments to display the current few seconds.
        val position = timelinePositionMs()
        layoutStartIndex = danmakuItemLowerBound(items,
            (position - 2 * maxOf(scrollDurationMs, DANMAKU_FIXED_DURATION_MS)).coerceAtLeast(0L))
        placementEngine!!.rebuild(emptyList())
        if (realtime) {
            placements = emptyList()
            livePlacement = LiveDanmakuPlacement(placementEngine!!, scrollDurationMs, DANMAKU_FIXED_DURATION_MS, filters)
            enqueueLiveItems()
        }
        schedulePlacementChunk()
    }

    private fun schedulePlacementChunk() {
        if (placementEngine == null) return
        if (realtime) {
            if (livePlacement == null || placementChunkScheduled || placementJob?.isActive == true ||
                (liveIncoming.isEmpty() && timelinePositionMs() < liveNextUpdateMs)) return
            placementChunkScheduled = true
            postOnAnimation(placementChunkRunnable)
            return
        }
        val start = maxOf(publishedPlacedCount, layoutStartIndex)
        val position = timelinePositionMs()
        if (placementChunkScheduled || placementJob?.isActive == true || start >= layoutItems.size ||
            layoutItems[start].timeMs >= position + PREPARE_AHEAD_MS) return
        placementChunkScheduled = true
        postOnAnimation(placementChunkRunnable)
    }

    private fun lowerBound(timeMs: Long): Int {
        var low = 0
        var high = placements.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (placements[middle].item.timeMs < timeMs) low = middle + 1 else high = middle
        }
        return low
    }

    private fun registerPlayerListener() {
        if (playerListenerRegistered) return
        player?.addListener(playerListener) ?: return
        playerListenerRegistered = true
    }

    private fun unregisterPlayerListener() {
        if (!playerListenerRegistered) return
        player?.removeListener(playerListener)
        playerListenerRegistered = false
    }
}
