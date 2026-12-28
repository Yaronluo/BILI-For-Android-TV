package com.bili.tv.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home four-column grid vertical safe-zone policy: the camera stays still while the complete
 * target item sits inside the 22%..76% band of the usable viewport and otherwise scrolls by only
 * the overflow plus a small breathing margin. Pure-function regression tests for
 * [gridSafeZoneScrollDelta].
 */
class PagingSupportSafeZoneTest {

    @Test
    fun completeItemInsideSafeZoneReturnsNoScroll() {
        assertEquals(
            0,
            gridSafeZoneScrollDelta(
                itemOffset = 400,
                itemSize = 100,
                viewportStart = 0,
                viewportEnd = 1000,
            ),
        )
    }

    @Test
    fun itemExactlyOnZoneBoundariesReturnsNoScroll() {
        // 22%..76% of a 0..1000 viewport is 220..760; boundaries are inclusive.
        assertEquals(0, gridSafeZoneScrollDelta(220, 100, 0, 1000))
        assertEquals(0, gridSafeZoneScrollDelta(220, 540, 0, 1000))
        assertEquals(0, gridSafeZoneScrollDelta(660, 100, 0, 1000))
    }

    @Test
    fun itemPeekingAboveZoneScrollsUpByOverflowPlusBreathingMargin() {
        // Item top is 20px above the 220 zone start -> -(20 + 36).
        assertEquals(-56, gridSafeZoneScrollDelta(200, 50, 0, 1000))
    }

    @Test
    fun itemPeekingBelowZoneScrollsDownByOverflowPlusBreathingMargin() {
        // Item bottom is 40px below the 760 zone end -> 40 + 36.
        assertEquals(76, gridSafeZoneScrollDelta(700, 100, 0, 1000))
    }

    @Test
    fun zeroBreathingMarginScrollsExactlyTheOverflow() {
        assertEquals(-20, gridSafeZoneScrollDelta(200, 50, 0, 1000, breathingMarginPx = 0))
        assertEquals(40, gridSafeZoneScrollDelta(700, 100, 0, 1000, breathingMarginPx = 0))
    }

    @Test
    fun itemTallerThanTheZoneKeepsItsTopAtTheZoneStart() {
        assertEquals(
            -(120 + GRID_SAFE_ZONE_BREATHING_MARGIN_PX),
            gridSafeZoneScrollDelta(100, 1000, 0, 1000),
        )
    }

    @Test
    fun degenerateViewportNeverScrolls() {
        assertEquals(0, gridSafeZoneScrollDelta(100, 100, 0, 0))
    }

    @Test
    fun zoneFractionsAreTwentyTwoAndSeventySixPercent() {
        assertEquals(0.22f, GRID_SAFE_ZONE_START_FRACTION, 0.0001f)
        assertEquals(0.76f, GRID_SAFE_ZONE_END_FRACTION, 0.0001f)
    }

    // ------------------------------------------------------------------
    // Safe-zone BringIntoViewSpec distance (the shared rule the Dynamic
    // creator rail and the Creator profile grid specs delegate to, in
    // BringIntoViewSpec single-axis coordinates: viewport 0..containerSize).
    // ------------------------------------------------------------------

    @Test
    fun safeZoneBringIntoView_completeItemInsideSafeZoneReturnsNoScroll() {
        assertEquals(0f, safeZoneBringIntoViewScrollDistance(400f, 100f, 1000f), 0.001f)
    }

    @Test
    fun safeZoneBringIntoView_itemExactlyOnZoneBoundariesReturnsNoScroll() {
        // 22%..76% of a 0..1000 viewport is 220..760; boundaries are inclusive.
        assertEquals(0f, safeZoneBringIntoViewScrollDistance(220f, 100f, 1000f), 0.001f)
        assertEquals(0f, safeZoneBringIntoViewScrollDistance(220f, 540f, 1000f), 0.001f)
        assertEquals(0f, safeZoneBringIntoViewScrollDistance(660f, 100f, 1000f), 0.001f)
    }

    @Test
    fun safeZoneBringIntoView_itemPeekingAboveZoneScrollsUpByOverflowPlusBreathingMargin() {
        // Negative distance scrolls content down (item moves up): -(20 + 36).
        assertEquals(-56f, safeZoneBringIntoViewScrollDistance(200f, 50f, 1000f), 0.001f)
    }

    @Test
    fun safeZoneBringIntoView_itemPeekingBelowZoneScrollsDownByOverflowPlusBreathingMargin() {
        // Positive distance scrolls content up (item moves down): 40 + 36.
        assertEquals(76f, safeZoneBringIntoViewScrollDistance(700f, 100f, 1000f), 0.001f)
    }

    @Test
    fun safeZoneBringIntoView_zeroBreathingMarginScrollsExactlyTheOverflow() {
        assertEquals(
            -20f,
            safeZoneBringIntoViewScrollDistance(200f, 50f, 1000f, breathingMarginPx = 0f),
            0.001f,
        )
        assertEquals(
            40f,
            safeZoneBringIntoViewScrollDistance(700f, 100f, 1000f, breathingMarginPx = 0f),
            0.001f,
        )
    }

    @Test
    fun safeZoneBringIntoView_itemTallerThanTheZoneKeepsItsTopAtTheZoneStart() {
        assertEquals(
            -(120f + GRID_SAFE_ZONE_BREATHING_MARGIN_PX),
            safeZoneBringIntoViewScrollDistance(100f, 1000f, 1000f),
            0.001f,
        )
    }

    @Test
    fun safeZoneBringIntoView_degenerateContainerNeverScrolls() {
        assertEquals(0f, safeZoneBringIntoViewScrollDistance(100f, 100f, 0f), 0.001f)
    }

    /**
     * Source-wiring guard for the shared spec factory: both TV surfaces consume the factory, so
     * the factory itself must keep delegating to the pure safe-zone distance and must keep using
     * the short ~200ms TV-eased scroll token (not the platform default easing or another
     * duration). Reads the production source so a regression that swaps the rule or the token
     * fails here even while the pure function stays correct.
     */
    @Test
    fun sharedSpecFactoryWiresTheSafeZoneRuleAndTvScrollToken() {
        val source = pagingSupportSource()
        val factoryStart = source.indexOf("fun rememberSafeZoneBringIntoViewSpec(")
        assertTrue("the shared safe-zone spec factory must exist", factoryStart >= 0)
        val rememberBrace = source.indexOf("= remember {", factoryStart)
        assertTrue("the factory must build the spec with remember", rememberBrace >= 0)
        val factoryRegion = braceRegion(source, source.indexOf('{', rememberBrace))
        assertTrue(
            "the factory must delegate to the pure safe-zone distance",
            factoryRegion.contains("safeZoneBringIntoViewScrollDistance"),
        )
        assertTrue(
            "the factory must reuse the Home safe-zone duration token",
            factoryRegion.contains("GRID_SAFE_ZONE_SCROLL_DURATION_MS"),
        )
        assertTrue(
            "the factory must reuse the TV focus easing token",
            factoryRegion.contains("TvFocusScrollEasing"),
        )
        assertTrue(
            "the factory must keep the restore-suppression gate",
            factoryRegion.contains("suppressScroll"),
        )
    }

    private fun pagingSupportSource(): String {
        val candidates = listOf(
            "src/main/java/com/bili/tv/ui/components/PagingSupport.kt",
            "app/src/main/java/com/bili/tv/ui/components/PagingSupport.kt",
        )
        val file = candidates.map(::File).firstOrNull { it.exists() }
            ?: error("PagingSupport.kt not found (tests must run from the app module)")
        return file.readText()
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
        error("unbalanced braces in PagingSupport.kt")
    }
}
