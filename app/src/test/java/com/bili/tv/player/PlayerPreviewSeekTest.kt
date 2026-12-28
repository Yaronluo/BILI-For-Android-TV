package com.bili.tv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Preview scrubbing controller: the initial KeyDown renders a fixed +/-10s preview, the FIRST
 * actual repeat KeyDown explicitly activates the tiered hold curve (measured from that moment,
 * never from the initial KeyDown), repeat events keep updating the same preview continuously at
 * ~30x/60x/120x elapsed-time tiers clamped to [0, duration], and exactly one seek of the LAST
 * RENDERED target is committed on KeyUp or inactivity (never extrapolated through dwell or a
 * stalled interval).
 */
class PlayerPreviewSeekTest {

    @Test
    fun shortPressPreviewsPlusTenSeconds() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)

        assertEquals(110_000L, controller.previewTargetMs(1_000L, 3_600_000L))
    }

    @Test
    fun shortPressPreviewsMinusTenSeconds() {
        val controller = PreviewSeekController()
        controller.start(direction = -1, positionMs = 100_000L, eventTimeMs = 1_000L)

        assertEquals(90_000L, controller.previewTargetMs(1_000L, 3_600_000L))
    }

    @Test
    fun initialKeyDownShowsFixedShortPressWhileKeyIsHeldBeforeAnyRepeat() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)

        // Ordinary key dwell before the first auto-repeat must not add any hold distance.
        assertEquals(110_000L, controller.previewTargetMs(1_400L, 3_600_000L))
    }

    @Test
    fun firstRepeatActivatesHoldAndLaterRepeatsKeepTheSameAnchor() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)

        // The first actual repeat KeyDown explicitly activates the hold curve.
        controller.activateHold(2_000L)
        // 500ms after the hold anchor: 10s base + 15s at 30x.
        assertEquals(125_000L, controller.previewTargetMs(2_500L, 3_600_000L))
        // A later repeat must NOT re-anchor the curve: still anchored at 2_000L, so 1s of
        // elapsed hold adds 30s on top of the 10s base.
        controller.activateHold(2_600L)
        assertEquals(140_000L, controller.previewTargetMs(3_000L, 3_600_000L))
    }

    @Test
    fun heldRepeatsMoveAtThirtyThenSixtyThenOneHundredTwentyTimesSpeed() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)
        controller.activateHold(1_500L)

        // 500ms into the hold at 30x adds 15s on top of the 10s short-press base.
        assertEquals(125_000L, controller.previewTargetMs(2_000L, 3_600_000L))
        // 1s boundary: 10s + 30s.
        assertEquals(140_000L, controller.previewTargetMs(2_500L, 3_600_000L))
        // 2s: 10s + 30s + 60s.
        assertEquals(200_000L, controller.previewTargetMs(3_500L, 3_600_000L))
        // 3s tier boundary: 10s + 30s + 120s.
        assertEquals(260_000L, controller.previewTargetMs(4_500L, 3_600_000L))
        // 5s: 10s + 30s + 120s + 240s.
        assertEquals(500_000L, controller.previewTargetMs(6_500L, 3_600_000L))
    }

    @Test
    fun previewTargetClampsToDuration() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 3_590_000L, eventTimeMs = 0L)
        controller.activateHold(0L)

        assertEquals(3_600_000L, controller.previewTargetMs(1_000L, 3_600_000L))
    }

    @Test
    fun previewTargetClampsToZero() {
        val controller = PreviewSeekController()
        controller.start(direction = -1, positionMs = 5_000L, eventTimeMs = 0L)
        controller.activateHold(0L)

        assertEquals(0L, controller.previewTargetMs(2_000L, 3_600_000L))
    }

    @Test
    fun shortPressDwellBeforeKeyUpCommitsExactlyShortPressStep() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)
        assertEquals(110_000L, controller.previewTargetMs(1_000L, 3_600_000L))

        // KeyUp 400ms later with no repeat in between must commit exactly the rendered +/-10s,
        // not add 400ms of hold distance.
        assertEquals(110_000L, controller.commitLastTarget())
        assertFalse(controller.isActive)
    }

    @Test
    fun shortPressMinusDwellBeforeKeyUpCommitsExactlyShortPressStep() {
        val controller = PreviewSeekController()
        controller.start(direction = -1, positionMs = 100_000L, eventTimeMs = 1_000L)
        assertEquals(90_000L, controller.previewTargetMs(1_000L, 3_600_000L))

        assertEquals(90_000L, controller.commitLastTarget())
        assertFalse(controller.isActive)
    }

    @Test
    fun inactivityAutoCommitCommitsLastRenderedTargetNotExtrapolated() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)
        controller.activateHold(1_500L)
        // Last rendered preview at 2s into the hold: 100k + 10k + 30k = 140k.
        assertEquals(140_000L, controller.previewTargetMs(2_500L, 3_600_000L))

        // A stalled preview auto-commits 3s later; it must commit the RENDERED target (140k),
        // not extrapolate 3s at 120x (+360s) into a large unseen jump.
        assertTrue(controller.shouldAutoCommit(5_500L))
        assertEquals(140_000L, controller.commitLastTarget())
        assertFalse(controller.isActive)
    }

    @Test
    fun commitReturnsLastRenderedTargetAndResets() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 0L)
        controller.activateHold(0L)
        assertEquals(140_000L, controller.previewTargetMs(1_000L, 3_600_000L))

        assertEquals(140_000L, controller.commitLastTarget())
        assertFalse(controller.isActive)
    }

    @Test
    fun resetCancelsAnActivePreview() {
        val controller = PreviewSeekController()
        controller.start(direction = -1, positionMs = 100_000L, eventTimeMs = 0L)
        assertTrue(controller.isActive)

        controller.reset()

        assertFalse(controller.isActive)
        assertEquals(0L, controller.previewTargetMs(1_000L, 3_600_000L))
    }

    @Test
    fun inactivityFallbackDoesNotFireDuringInitialLongPressDelay() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)

        // The normal initial long-press repeat delay (~500ms) and early hold stay below the
        // fallback threshold; only a genuinely stalled preview auto-commits.
        assertFalse(controller.shouldAutoCommit(1_500L))
        assertFalse(controller.shouldAutoCommit(3_000L))
        assertTrue(controller.shouldAutoCommit(3_600L))
    }

    @Test
    fun recentPreviewUpdatesKeepInactivityFallbackFromFiring() {
        val controller = PreviewSeekController()
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)
        controller.previewTargetMs(3_000L, 3_600_000L) // activity at 3s

        assertFalse(controller.shouldAutoCommit(5_000L))
        assertTrue(controller.shouldAutoCommit(5_600L))
    }

    @Test
    fun focusedProgressBarUsesFiveSecondStepAndSlowerHoldCurve() {
        val controller = PreviewSeekController(
            shortPressStepMs = BAR_SEEK_STEP_MS,
            holdDistanceMs = ::previewHoldDistanceMsSlow,
        )
        controller.start(direction = 1, positionMs = 100_000L, eventTimeMs = 1_000L)

        // Short press previews exactly +5s, never the hidden-path 10s.
        assertEquals(105_000L, controller.previewTargetMs(1_000L, 3_600_000L))
        // First repeat anchors the slower curve: 5s base + 500ms at 10x = 10s total.
        controller.activateHold(2_000L)
        assertEquals(110_000L, controller.previewTargetMs(2_500L, 3_600_000L))
        // 2s into the hold: 5s + 1s@10x + 1s@20x = +35s on top of the base.
        controller.activateHold(2_600L)
        assertEquals(135_000L, controller.previewTargetMs(4_000L, 3_600_000L))
    }

    @Test
    fun fineModeUsesOneSecondStepAndVerySlowHoldCurve() {
        val controller = PreviewSeekController(
            shortPressStepMs = FINE_SEEK_STEP_MS,
            holdDistanceMs = ::previewHoldDistanceMsFine,
        )
        controller.start(direction = -1, positionMs = 100_000L, eventTimeMs = 0L)

        // Short press previews exactly -1s.
        assertEquals(99_000L, controller.previewTargetMs(0L, 3_600_000L))
        // 1s into the very slow hold: 1s base + 1s@2x = -3s total from the base.
        controller.activateHold(1_000L)
        assertEquals(97_000L, controller.previewTargetMs(2_000L, 3_600_000L))
    }

    @Test
    fun holdCurvesFormClearlySlowerLevels() {
        val elapsed = 4_000L
        val fast = previewHoldDistanceMs(elapsed)
        val slow = previewHoldDistanceMsSlow(elapsed)
        val fine = previewHoldDistanceMsFine(elapsed)
        assertTrue("bar hold must be clearly slower than the hidden hold", slow < fast / 2)
        assertTrue("fine hold must be clearly slower than the bar hold", fine < slow / 2)
    }

    @Test
    fun resultOffsetTextUsesForwardDirectionWithPlaybackTime() {
        assertEquals("前进 02:18", formatResultOffsetText(138_000L))
    }

    @Test
    fun resultOffsetTextUsesBackwardDirectionForNegativeMovement() {
        assertEquals("后退 00:10", formatResultOffsetText(-10_000L))
    }

    @Test
    fun resultOffsetTextNeverRendersZeroMovement() {
        // A commit clamped at 0/duration moves 0ms: the result text must drop the clause
        // entirely rather than ever showing "±0".
        assertEquals(null, formatResultOffsetText(0L))
    }
}
