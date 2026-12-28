package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for the official danmaku enhancement:
 * 1) mode 4 (bottom) / mode 5 (top) are FIXED centered danmaku with a stable lifetime and no
 *    same-lane overlap — never horizontally scrolling;
 * 2) four block switches (scroll/top/bottom/color) fully hide the matching type;
 * 3) the scroll speed changes ONLY the rolling duration, never the fixed danmaku lifetime;
 * 4) incremental tail placement stays byte-identical to a full rebuild when fixed danmaku and
 *    filters are involved.
 */
class DanmakuFilterAndFixedPlacementTest {

    @Test
    fun slowTvForwardFrameGapDoesNotResetDanmakuTimeline() {
        assertFalse(danmakuNeedsFallbackTimelineReset(2_000L, 3_500L))
        assertFalse(danmakuNeedsFallbackTimelineReset(2_000L, 22_000L))
        assertTrue(danmakuNeedsFallbackTimelineReset(22_000L, 20_000L))
    }

    // ---------- four block switches ----------

    @Test
    fun scrollFilterHidesScrollModesButKeepsFixedModes() {
        val filters = DanmakuFilters(hideScroll = true)

        assertTrue(filters.hides(item(mode = 1)))
        assertTrue(filters.hides(item(mode = 2)))
        assertTrue(filters.hides(item(mode = 3)))
        assertTrue(filters.hides(item(mode = 6))) // reverse scroll is still scroll
        assertFalse(filters.hides(item(mode = 4)))
        assertFalse(filters.hides(item(mode = 5)))
    }

    @Test
    fun topFilterHidesOnlyMode5() {
        val filters = DanmakuFilters(hideTop = true)

        assertTrue(filters.hides(item(mode = 5)))
        assertFalse(filters.hides(item(mode = 1)))
        assertFalse(filters.hides(item(mode = 4)))
    }

    @Test
    fun bottomFilterHidesOnlyMode4() {
        val filters = DanmakuFilters(hideBottom = true)

        assertTrue(filters.hides(item(mode = 4)))
        assertFalse(filters.hides(item(mode = 5)))
        assertFalse(filters.hides(item(mode = 1)))
    }

    @Test
    fun colorFilterHidesOnlyNonWhiteText() {
        val filters = DanmakuFilters(hideColor = true)

        assertTrue(filters.hides(item(mode = 1, color = 0xFFFF0000)))
        assertTrue(filters.hides(item(mode = 5, color = 0xFF00FF00)))
        assertTrue(filters.hides(item(mode = 1, color = 0xFFFFFF).copy(colorful = 60_001)))
        assertFalse(filters.hides(item(mode = 1, color = 0xFFFFFF)))
        assertFalse(filters.hides(item(mode = 5, color = 0xFFFFFF)))
    }

    @Test
    fun combinedFiltersHideAnyMatchingType() {
        val filters = DanmakuFilters(hideScroll = true, hideColor = true)

        assertTrue(filters.hides(item(mode = 1, color = 0xFFFFFF)))
        assertTrue(filters.hides(item(mode = 1, color = 0xFFFF0000)))
        assertTrue(filters.hides(item(mode = 5, color = 0xFFFF0000)))
        assertFalse(filters.hides(item(mode = 5, color = 0xFFFFFF)))
    }

    @Test
    fun allFiltersOffHideNothing() {
        val filters = DanmakuFilters()

        assertFalse(filters.hides(item(mode = 1)))
        assertFalse(filters.hides(item(mode = 6)))
        assertFalse(filters.hides(item(mode = 4)))
        assertFalse(filters.hides(item(mode = 5)))
        assertFalse(filters.hides(item(mode = 1, color = 0xFFFF0000)))
    }

    @Test
    fun filteredDanmakuAreNeverPlaced() {
        val (e, _) = engine(filters = DanmakuFilters(hideScroll = true, hideColor = true))
        e.rebuild(
            listOf(
                item(id = 1, timeMs = 0L, mode = 1),
                item(id = 2, timeMs = 0L, mode = 6),
                item(id = 3, timeMs = 0L, mode = 5),
                item(id = 4, timeMs = 0L, mode = 4, color = 0xFFFF0000),
                item(id = 5, timeMs = 0L, mode = 5, color = 0xFFFFFF),
            ),
        )

        assertEquals(listOf(3L, 5L), e.placements.map { it.item.id })
    }

    // ---------- top / bottom fixed layout ----------

    @Test
    fun topFixedDanmakuFillLanesTopToBottom() {
        val (e, _) = engine(laneCount = 4)
        e.rebuild(
            (0 until 3).map { index -> item(id = index.toLong(), timeMs = 0L, mode = 5) },
        )

        assertEquals(listOf(0, 1, 2), e.placements.map { it.lane })
    }

    @Test
    fun bottomFixedDanmakuFillLanesBottomToTop() {
        val (e, _) = engine(laneCount = 4)
        e.rebuild(
            (0 until 3).map { index -> item(id = index.toLong(), timeMs = 0L, mode = 4) },
        )

        assertEquals(listOf(3, 2, 1), e.placements.map { it.lane })
    }

    @Test
    fun fixedDanmakuAreCenteredAndNeverScroll() {
        // Fixed placement is carried on the occupancy; the draw pass derives centered x from the
        // mode. This asserts the engine never misclassifies fixed modes as scrolling: fixed danmaku
        // live in their own logical occupancy group with exactly the fixed lifetime, so a scroll
        // danmaku at the same moment does not wait for the fixed text to exit.
        val (e, _) = engine(laneCount = 1, scrollDurationMs = 9_000L, fixedDurationMs = 4_000L)
        e.rebuild(
            listOf(
                item(id = 1, timeMs = 0L, mode = 5, text = "a".repeat(5)),
                item(id = 2, timeMs = 3_999L, mode = 1, text = "b".repeat(5)),
            ),
        )

        // 逻辑轨道独立：即使 laneCount=1，滚动弹幕也不必等待顶部固定弹幕释放。
        assertEquals(listOf(1L, 2L), e.placements.map { it.item.id })
        assertEquals(listOf(0, 0), e.placements.map { it.lane })
    }

    // ---------- independent layer modes ----------

    @Test
    fun differentModesSharePhysicalLaneWithIndependentOccupancy() {
        // B站模式：滚动、顶部固定、底部固定各有独立逻辑轨道；即使 laneCount=1，
        // 同一时刻三种模式各一条也必须全部可以放置，并允许共享同一个物理 y。
        val (e, _) = engine(laneCount = 1)
        e.rebuild(
            listOf(
                item(id = 1, timeMs = 0L, mode = 1, text = "scroll"),
                item(id = 2, timeMs = 0L, mode = 5, text = "top"),
                item(id = 3, timeMs = 0L, mode = 4, text = "bottom"),
            ),
        )

        assertEquals(listOf(1L, 2L, 3L), e.placements.map { it.item.id })
        assertEquals(listOf(0, 0, 0), e.placements.map { it.lane })
        assertEquals(listOf(10f, 10f, 10f), e.placements.map { it.baselineOffsetPx })
    }

    @Test
    fun unsupportedModesNeverReachTvPlacement() {
        val (e, _) = engine()
        e.rebuild(
            listOf(
                item(id = 7L, mode = 7),
                item(id = 8L, mode = 8),
                item(id = 9L, mode = 9),
            ),
        )

        assertTrue(e.placements.isEmpty())
    }

    @Test
    fun sameTypeDanmakuStillBlockTheirOwnLayer() {
        // 独立层只隔离不同模式：同一类型内部依旧避免重叠。滚动层被占住时下一条滚动
        // 弹幕必须等滚动释放；顶部层内部按固定生存期阻塞；底部层同理。
        fun scrollPlacedAt(nextTimeMs: Long): Boolean {
            val (e, _) = engine(laneCount = 1, horizontalGapPx = 0f)
            e.rebuild(
                listOf(
                    item(id = 1, timeMs = 0L, mode = 1, text = "x".repeat(10)),
                    item(id = 2, timeMs = nextTimeMs, mode = 1, text = "x".repeat(10)),
                ),
            )
            return e.placements.any { it.item.id == 2L }
        }
        // 100px 宽滚动文本在 1920 视口下约 446ms 释放；400ms 仍在阻塞，500ms 已释放。
        assertFalse("same-layer scroll still blocks until its release", scrollPlacedAt(400L))
        assertTrue(scrollPlacedAt(500L))

        fun topPlacedAt(nextTimeMs: Long): Boolean {
            val (e, _) = engine(laneCount = 1, fixedDurationMs = 4_000L)
            e.rebuild(
                listOf(
                    item(id = 1, timeMs = 0L, mode = 5),
                    item(id = 2, timeMs = nextTimeMs, mode = 5),
                ),
            )
            return e.placements.any { it.item.id == 2L }
        }
        assertFalse("fixed lifetime still blocks the fixed layer", topPlacedAt(3_999L))
        assertTrue(topPlacedAt(4_000L))

        // 不同模式互不影响：滚动层被长弹幕占住时，同一时刻的顶部固定弹幕照常放置。
        val (mixed, _) = engine(laneCount = 1, horizontalGapPx = 0f, fixedDurationMs = 4_000L)
        mixed.rebuild(
            listOf(
                item(id = 1, timeMs = 0L, mode = 1, text = "x".repeat(10)),
                item(id = 2, timeMs = 400L, mode = 5),
            ),
        )
        assertEquals(listOf(1L, 2L), mixed.placements.map { it.item.id })
    }

    @Test
    fun incrementalWithIndependentLayersMatchesFullRebuild() {
        // 独立轨道层重构后，增量放置仍必须与全量重建逐条一致（含轨道号），
        // 且三种模式在同一时刻可共存。
        val all = (0 until 60).map { index ->
            item(
                id = index.toLong(),
                timeMs = (index / 3) * 1_000L,
                mode = when (index % 3) {
                    0 -> 1
                    1 -> 5
                    else -> 4
                },
                text = "w".repeat(1 + index % 9),
            )
        }
        val (full, _) = engine(laneCount = 2)
        full.rebuild(all)

        val (incremental, _) = engine(laneCount = 2)
        incremental.rebuild(all.take(21))
        incremental.appendTail(all.take(45))
        incremental.appendTail(all)

        assertEquals(
            full.placements.map { it.item.id },
            incremental.placements.map { it.item.id },
        )
        assertEquals(
            full.placements.map { it.lane },
            incremental.placements.map { it.lane },
        )
    }

    @Test
    fun fixedDanmakuBlockTheirLaneForExactlyTheFixedLifetime() {
        fun placedAt(timeMs: Long): Boolean {
            val (e, _) = engine(laneCount = 1, fixedDurationMs = 4_000L)
            e.rebuild(
                listOf(
                    item(id = 1, timeMs = 0L, mode = 5),
                    item(id = 2, timeMs = timeMs, mode = 5),
                ),
            )
            return e.placements.any { it.item.id == 2L }
        }

        assertFalse("before lifetime ends the lane is blocked", placedAt(3_999L))
        assertTrue("exactly at lifetime end the lane is free", placedAt(4_000L))
        assertTrue(placedAt(4_500L))
    }

    @Test
    fun scrollSpeedChangesScrollReleaseButNeverFixedLifetime() {
        fun scrollRelease(speedMs: Long, nextTimeMs: Long): Boolean {
            val (e, _) = engine(
                laneCount = 1,
                scrollDurationMs = speedMs,
                fixedDurationMs = 4_000L,
                horizontalGapPx = 0f,
            )
            e.rebuild(
                listOf(
                    item(id = 1, timeMs = 0L, mode = 1, text = "x".repeat(10)),
                    item(id = 2, timeMs = nextTimeMs, mode = 1, text = "x".repeat(10)),
                ),
            )
            return e.placements.any { it.item.id == 2L }
        }

        // Entrance-clearing delay grows with the selected scroll duration: at t=400 the fast
        // speed already frees the lane while the slow speed still blocks it.
        assertTrue("fast speed frees the lane earlier", scrollRelease(6_000L, 400L))
        assertFalse("slow speed still blocks the lane", scrollRelease(12_000L, 400L))
        assertTrue(scrollRelease(12_000L, 800L))

        // The fixed danmaku lifetime is identical regardless of the scroll speed: a second fixed
        // danmaku appears at t=4000 under both speeds and is blocked at t=3999 under both.
        fun fixedPlacedAt(speedMs: Long, timeMs: Long): Boolean {
            val (e, _) = engine(
                laneCount = 1,
                scrollDurationMs = speedMs,
                fixedDurationMs = 4_000L,
            )
            e.rebuild(
                listOf(
                    item(id = 1, timeMs = 0L, mode = 5),
                    item(id = 2, timeMs = timeMs, mode = 5),
                ),
            )
            return e.placements.any { it.item.id == 2L }
        }
        assertTrue(fixedPlacedAt(6_000L, 4_000L))
        assertTrue(fixedPlacedAt(12_000L, 4_000L))
        assertFalse(fixedPlacedAt(6_000L, 3_999L))
        assertFalse(fixedPlacedAt(12_000L, 3_999L))
    }

    // ---------- half-open visibility window boundary (draw pass) ----------

    @Test
    fun fixedDanmakuIsVisibleAtAge3999AndHiddenAtAge4000() {
        val durationMs = 4_000L

        assertTrue("just before the lifetime ends it is still drawn", danmakuIsVisible(3_999L, durationMs))
        assertFalse("exactly at the lifetime end it is no longer drawn", danmakuIsVisible(4_000L, durationMs))
        assertFalse(danmakuIsVisible(4_500L, durationMs))
    }

    @Test
    fun scrollDanmakuBoundaryMirrorsFixedAtTheScrollDuration() {
        val durationMs = 9_000L

        assertTrue(danmakuIsVisible(8_999L, durationMs))
        assertFalse("exactly at the scroll duration it is no longer drawn", danmakuIsVisible(9_000L, durationMs))
        assertFalse(danmakuIsVisible(9_001L, durationMs))
    }

    @Test
    fun ageZeroIsStillVisible() {
        assertTrue(danmakuIsVisible(0L, 4_000L))
        assertTrue(danmakuIsVisible(0L, 9_000L))
    }

    @Test
    fun fixedLaneReleaseAgreesWithDrawBoundaryAtExactlyTheFixedDuration() {
        // 轨道释放与绘制边界必须一致：固定弹幕在第 fixedDurationMs 毫秒时既释放轨道（引擎
        // 允许同轨新弹幕进入），又停止绘制旧弹幕（半开区间），否则该帧出现一帧重叠。
        val fixedDurationMs = 4_000L
        val (e, _) = engine(laneCount = 1, fixedDurationMs = fixedDurationMs)
        e.rebuild(
            listOf(
                item(id = 1, timeMs = 0L, mode = 5),
                item(id = 2, timeMs = fixedDurationMs, mode = 5),
            ),
        )

        // The lane is free at exactly start + fixedDuration: the replacement can be placed...
        assertTrue("lane released at exactly the fixed duration", e.placements.any { it.item.id == 2L })
        // ...and that same instant the outgoing danmaku must no longer be drawn.
        assertFalse(
            "draw deadline equals the lane release instant",
            danmakuIsVisible(fixedDurationMs, fixedDurationMs),
        )
    }

    @Test
    fun scrollLaneReleaseNeverExceedsTheDrawDeadline() {
        // 滚动轨道释放时机可以早于（进入口清空即释放）但绝不能晚于绘制截止：
        // release - start <= scrollDuration，否则新弹幕入场时旧弹幕仍在绘制。
        val scrollDurationMs = 9_000L
        val releases = listOf(
            danmakuLaneReleaseTimeMs(
                previousStartTimeMs = 0L,
                previousTextWidthPx = 100f,
                nextTextWidthPx = 100f,
                viewportWidthPx = 1_920,
                sameDirection = true,
                scrollDurationMs = scrollDurationMs,
                horizontalGapPx = 24f,
            ),
            danmakuLaneReleaseTimeMs(
                previousStartTimeMs = 0L,
                previousTextWidthPx = 800f,
                nextTextWidthPx = 100f,
                viewportWidthPx = 1_920,
                sameDirection = true,
                scrollDurationMs = scrollDurationMs,
                horizontalGapPx = 24f,
            ),
            danmakuLaneReleaseTimeMs(
                previousStartTimeMs = 0L,
                previousTextWidthPx = 100f,
                nextTextWidthPx = 800f,
                viewportWidthPx = 1_920,
                sameDirection = false,
                scrollDurationMs = scrollDurationMs,
                horizontalGapPx = 24f,
            ),
        )

        releases.forEach { release ->
            assertTrue("release $release must not exceed the draw deadline", release <= scrollDurationMs)
        }
        // And the draw deadline itself: visible strictly before duration, hidden at duration.
        assertTrue(danmakuIsVisible(scrollDurationMs - 1L, scrollDurationMs))
        assertFalse(danmakuIsVisible(scrollDurationMs, scrollDurationMs))
    }

    // ---------- incremental placement with fixed danmaku and filters ----------

    @Test
    fun incrementalAppendWithFixedAndFiltersMatchesFullRebuild() {
        val filters = DanmakuFilters(hideColor = true)
        val all = (0 until 90).map { index ->
            item(
                id = index.toLong(),
                timeMs = index * 1_500L,
                mode = when (index % 4) {
                    0 -> 1
                    1 -> 5
                    2 -> 6
                    else -> 4
                },
                color = if (index % 9 == 0) 0xFFFF0000 else 0xFFFFFF,
                text = "z".repeat(1 + index % 13),
            )
        }
        val (full, _) = engine(filters = filters)
        full.rebuild(all)

        val (incremental, _) = engine(filters = filters)
        incremental.rebuild(all.take(40))
        incremental.appendTail(all.take(70))
        incremental.appendTail(all)

        assertEquals(
            full.placements.map { it.item.id },
            incremental.placements.map { it.item.id },
        )
        assertEquals(
            full.placements.map { it.lane },
            incremental.placements.map { it.lane },
        )
    }

    // ---------- helpers ----------

    private fun item(
        id: Long = 1L,
        timeMs: Long = 0L,
        mode: Int = 1,
        color: Long = 0xFFFFFF,
        text: String = "t",
    ) = BiliApiClient.DanmakuItem(
        id = id,
        timeMs = timeMs,
        mode = mode,
        fontSize = 25,
        color = color,
        text = text,
    )

    private fun engine(
        laneCount: Int = 4,
        scrollDurationMs: Long = 9_000L,
        fixedDurationMs: Long = 4_000L,
        horizontalGapPx: Float = 24f,
        filters: DanmakuFilters = DanmakuFilters(),
    ): Pair<DanmakuPlacementEngine, IntArray> {
        val measures = IntArray(1)
        val engine = DanmakuPlacementEngine(
            viewportWidthPx = 1_920,
            laneCount = laneCount,
            laneHeightPx = 40f,
            horizontalGapPx = horizontalGapPx,
            sizeScale = 1f,
            scaledDensity = 1f,
            measureText = { _, text ->
                measures[0]++
                text.length * 10f
            },
            baselineOffsetFor = { 10f },
            scrollDurationMs = scrollDurationMs,
            fixedDurationMs = fixedDurationMs,
            filters = filters,
        )
        return engine to measures
    }
}
