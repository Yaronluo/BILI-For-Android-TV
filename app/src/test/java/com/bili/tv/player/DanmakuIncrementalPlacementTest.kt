package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for startup jank when danmaku begins playing: progressive danmaku batches
 * must NOT re-process the whole accumulated list on the main thread. [DanmakuPlacementEngine]
 * appends only the NEW tail (reusing deterministic lane state) and must reproduce placements
 * identical to a full rebuild; [canAppendDanmakuIncrementally] gates that fast path to genuine
 * prefix growth only.
 */
class DanmakuIncrementalPlacementTest {

    @Test fun yieldingPreservesLaneStateAndAlwaysMakesProgress() {
        val all = (0 until 50).map { item(id = it.toLong(), timeMs = it * 250L, text = "budget-$it") }
        val (chunked, _) = engine()
        var checks = 0
        chunked.appendTail(all, shouldYield = { ++checks >= 3 })
        assertEquals(3, chunked.placedCount)
        while (chunked.placedCount < all.size) chunked.appendTail(all, shouldYield = { true })
        val (full, _) = engine()
        full.rebuild(all)
        assertEquals(full.placements, chunked.placements)
    }

    @Test fun playbackWindowSearchIncludesBoundaryAndSkipsPastAndFuture() {
        val all = (0 until 100).map { item(id = it.toLong(), timeMs = it * 1000L, text = "window") }
        assertEquals(0, danmakuItemLowerBound(all, -1))
        assertEquals(42, danmakuItemLowerBound(all, 42000))
        assertEquals(43, danmakuItemLowerBound(all, 42001))
        assertEquals(100, danmakuItemLowerBound(all, 100000))
        assertEquals(0, danmakuItemLowerBound(emptyList(), 10))
        val (window, measures) = engine()
        window.appendTail(all, startIndex = danmakuItemLowerBound(all, 42000),
            endExclusive = danmakuItemLowerBound(all, 72000))
        assertEquals(30, measures[0])
        assertTrue(window.placements.all { it.item.timeMs in 42000 until 72000 })
    }

    @Test
    fun incrementalAppendMeasuresOnlyTheTailAndMatchesFullRebuild() {
        val all = (0 until 150).map { index ->
            item(
                id = index.toLong(),
                timeMs = index * 2_000L,
                mode = if (index % 7 == 0) 6 else 1,
                text = "x".repeat(1 + index % 17),
            )
        }
        val (fullEngine, _) = engine()
        fullEngine.rebuild(all)

        val (incremental, measures) = engine()
        incremental.rebuild(all.take(100))
        val beforeTail = measures[0]
        incremental.appendTail(all)
        val tailMeasures = measures[0] - beforeTail

        // Only the 50 new items were measured: the 100-item prefix was NOT reprocessed.
        assertEquals(50, tailMeasures)
        // Incremental placement is identical to a full rebuild (deterministic lane scheduling).
        assertEquals(
            fullEngine.placements.map { it.item.id },
            incremental.placements.map { it.item.id },
        )
        assertEquals(
            fullEngine.placements.map { it.lane },
            incremental.placements.map { it.lane },
        )
        assertEquals(
            fullEngine.placements.map { it.textWidthPx },
            incremental.placements.map { it.textWidthPx },
        )
    }

    @Test
    fun multipleProgressiveAppendsRemainDeterministic() {
        val all = (0 until 120).map { index ->
            item(
                id = index.toLong(),
                timeMs = index * 2_500L,
                mode = if (index % 5 == 0) 6 else 1,
                text = "y".repeat(1 + index % 11),
            )
        }
        val (fullEngine, _) = engine()
        fullEngine.rebuild(all)

        val (incremental, measures) = engine()
        incremental.rebuild(all.take(40))
        incremental.appendTail(all.take(80))
        val beforeTail = measures[0]
        incremental.appendTail(all)

        assertEquals(40, measures[0] - beforeTail)
        assertEquals(
            fullEngine.placements.map { it.item.id },
            incremental.placements.map { it.item.id },
        )
        assertEquals(
            fullEngine.placements.map { it.lane },
            incremental.placements.map { it.lane },
        )
    }

    @Test
    fun frameBudgetedChunksMeasureOnlyTheirBoundedSlice() {
        val all = (0 until 1_000).map { index ->
            item(index.toLong(), index * 1_000L, "chunk-$index")
        }
        val (chunked, measures) = engine()

        chunked.appendTail(all, endExclusive = 192)
        assertEquals(192, chunked.placedCount)
        assertEquals(192, measures[0])

        chunked.appendTail(all, endExclusive = 384)
        assertEquals(384, chunked.placedCount)
        assertEquals(384, measures[0])

        val (full, _) = engine()
        full.rebuild(all)
        while (chunked.placedCount < all.size) {
            chunked.appendTail(
                all,
                endExclusive = (chunked.placedCount + 192).coerceAtMost(all.size),
            )
        }
        assertEquals(full.placements, chunked.placements)
    }

    @Test
    fun rebuildIsIdempotentAndEmptyListResetsState() {
        val list = (0 until 40).map { index ->
            item(id = index.toLong(), timeMs = index * 1_000L, text = "t$index")
        }
        val (engine, _) = engine()
        engine.rebuild(emptyList())
        assertTrue(engine.placements.isEmpty())

        engine.rebuild(list)
        val firstPass = engine.placements.map { it.item.id }
        assertTrue(firstPass.isNotEmpty())
        engine.rebuild(list)
        assertEquals(firstPass, engine.placements.map { it.item.id })

        engine.rebuild(emptyList())
        assertTrue(engine.placements.isEmpty())
    }

    @Test
    fun incrementalGateAcceptsOnlyGenuinePrefixGrowth() {
        val prefix = (0 until 10).map { item(it.toLong(), it * 1_000L, "t$it") }
        val grown = prefix + (10 until 20).map { item(it.toLong(), it * 1_000L, "t$it") }

        assertTrue(canAppendDanmakuIncrementally(prefix, grown))
        assertFalse(canAppendDanmakuIncrementally(grown, grown)) // nothing new
        assertFalse(canAppendDanmakuIncrementally(grown, prefix)) // shrank
        assertFalse(canAppendDanmakuIncrementally(null, prefix)) // cold start -> full rebuild
        val replaced = prefix.map { it.copy(text = "changed-${it.id}") } // same size, new refs
        assertFalse(canAppendDanmakuIncrementally(prefix, replaced))
        val different = (100 until 110).map { item(it.toLong(), it * 1_000L, "t$it") }
        assertFalse(canAppendDanmakuIncrementally(prefix, different + grown))
    }

    @Test
    fun denseMixedModesKeepTheOriginalPlacedIdsAndLanes() {
        val filters = DanmakuFilters(hideColor = true)
        val all = (0 until 5_000).map { index ->
            item(
                id = index.toLong(),
                timeMs = (index / 7) * 80L,
                mode = (index % 6) + 1,
                text = "x".repeat(1 + index % 27),
            ).copy(color = if (index % 9 == 0) 0xFF0000 else 0xFFFFFF)
        }
        val laneCount = 12
        val engine = DanmakuPlacementEngine(
            viewportWidthPx = 1_920,
            laneCount = laneCount,
            laneHeightPx = 40f,
            horizontalGapPx = 24f,
            sizeScale = 1f,
            scaledDensity = 1f,
            measureText = { _, text -> text.length * 10f },
            baselineOffsetFor = { 10f },
            filters = filters,
        )
        engine.rebuild(all)

        // Independent copy of the former List-based lane selection. The optimization may remove
        // its per-message allocations, but not a single placement or its chosen lane.
        data class Occupancy(val startMs: Long, val widthPx: Float, val reverse: Boolean)
        val scroll = arrayOfNulls<Occupancy>(laneCount)
        val top = arrayOfNulls<Occupancy>(laneCount)
        val bottom = arrayOfNulls<Occupancy>(laneCount)
        val expected = buildList {
            all.forEach { dm ->
                if (filters.hides(dm)) return@forEach
                val width = dm.text.length * 10f
                val occupancies = when (dm.mode) {
                    5 -> top
                    4 -> bottom
                    else -> scroll
                }
                val fixed = dm.mode == 4 || dm.mode == 5
                val releases = occupancies.map { previous ->
                    when {
                        previous == null -> Long.MIN_VALUE
                        fixed -> previous.startMs + 4_000L
                        else -> danmakuLaneReleaseTimeMs(
                            previousStartTimeMs = previous.startMs,
                            previousTextWidthPx = previous.widthPx,
                            nextTextWidthPx = width,
                            viewportWidthPx = 1_920,
                            sameDirection = previous.reverse == (dm.mode == 6),
                            scrollDurationMs = 9_000L,
                            horizontalGapPx = 24f,
                        )
                    }
                }
                val lane = when (dm.mode) {
                    5 -> releases.indices.firstOrNull { releases[it] <= dm.timeMs }
                    4 -> releases.indices.lastOrNull { releases[it] <= dm.timeMs }
                    else -> releases.indices.minByOrNull(releases::get)
                }
                if (lane != null && dm.timeMs >= releases[lane]) {
                    add(dm.id to lane)
                    occupancies[lane] = Occupancy(dm.timeMs, width, dm.mode == 6)
                }
            }
        }
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, engine.placements.map { it.item.id to it.lane })
    }

    @Test
    fun midVideoRebuildDelaysPublishUntilWarmupCatchesPlaybackPosition() {
        // Cold start / after seek (no existing placements): publish immediately for fast first frame.
        assertTrue(
            shouldPublishDanmakuPlacementSlice(
                hasExistingPlacements = false,
                firstLayoutSlice = true,
                publishedPlacedCount = 96,
                sliceEnd = 240,
                lastProcessedTimeMs = 1_068_000L,
                playbackPositionMs = 1_080_000L,
            ),
        )
        // Mid-video rebuild (e.g. window segment eviction) still in warm-up behind current position:
        // keep old on-screen placements instead of flashing blank.
        assertFalse(
            shouldPublishDanmakuPlacementSlice(
                hasExistingPlacements = true,
                firstLayoutSlice = true,
                publishedPlacedCount = 96,
                sliceEnd = 240,
                lastProcessedTimeMs = 1_074_000L,
                playbackPositionMs = 1_080_000L,
            ),
        )
        // Once the new layout reaches current playback position (or completes the slice), swap atomically.
        assertTrue(
            shouldPublishDanmakuPlacementSlice(
                hasExistingPlacements = true,
                firstLayoutSlice = true,
                publishedPlacedCount = 192,
                sliceEnd = 240,
                lastProcessedTimeMs = 1_080_000L,
                playbackPositionMs = 1_080_000L,
            ),
        )
        assertTrue(
            shouldPublishDanmakuPlacementSlice(
                hasExistingPlacements = true,
                firstLayoutSlice = true,
                publishedPlacedCount = 240,
                sliceEnd = 240,
                lastProcessedTimeMs = 1_075_000L,
                playbackPositionMs = 1_080_000L,
            ),
        )
        // Steady-state incremental chunks after first slice always publish.
        assertTrue(
            shouldPublishDanmakuPlacementSlice(
                hasExistingPlacements = true,
                firstLayoutSlice = false,
                publishedPlacedCount = 300,
                sliceEnd = 500,
                lastProcessedTimeMs = 1_070_000L,
                playbackPositionMs = 1_080_000L,
            ),
        )
    }

    @Test
    fun panelStatusTextDistinguishesSlidingWindowFromCompleteVideo() {
        assertEquals(
            "当前时段已加载 4800 条（全片共约 15200 条）",
            danmakuPanelStatusText(
                enabled = true,
                realtime = false,
                loading = false,
                error = null,
                itemCount = 4800,
                totalCount = 15200,
                windowComplete = false,
            ),
        )
        assertEquals(
            "当前时段已加载 4800 条弹幕",
            danmakuPanelStatusText(
                enabled = true,
                realtime = false,
                loading = false,
                error = null,
                itemCount = 4800,
                totalCount = 0,
                windowComplete = false,
            ),
        )
        assertEquals(
            "已加载 3200 条弹幕",
            danmakuPanelStatusText(
                enabled = true,
                realtime = false,
                loading = false,
                error = null,
                itemCount = 3200,
                totalCount = 3200,
                windowComplete = true,
            ),
        )
        assertEquals(
            "弹幕已关闭",
            danmakuPanelStatusText(
                enabled = false,
                realtime = false,
                loading = false,
                error = null,
                itemCount = 4800,
                totalCount = 15200,
                windowComplete = false,
            ),
        )
    }

    private fun item(id: Long, timeMs: Long, text: String, mode: Int = 1) =
        BiliApiClient.DanmakuItem(
            id = id,
            timeMs = timeMs,
            mode = mode,
            fontSize = 25,
            color = 0xFFFFFF,
            text = text,
        )

    private fun engine(): Pair<DanmakuPlacementEngine, IntArray> {
        val measures = IntArray(1)
        val engine = DanmakuPlacementEngine(
            viewportWidthPx = 1_920,
            laneCount = 4,
            laneHeightPx = 40f,
            horizontalGapPx = 24f,
            sizeScale = 1f,
            scaledDensity = 1f,
            measureText = { _, text ->
                measures[0]++
                text.length * 10f
            },
            baselineOffsetFor = { 10f },
        )
        return engine to measures
    }
}
