package com.bili.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SectionFocusFollowTest {
    @Test fun fullyVisibleTargetsStillFollowTheFocus() {
        assertEquals(330, sectionFocusFollowDelta(600, 80, 0, 1000, 1))
        assertEquals(230, sectionFocusFollowDelta(500, 200, 0, 1000, 1))
    }

    @Test fun headersAndCardsUseTheSameAnchor() {
        assertEquals(330, sectionFocusFollowDelta(600, 80, 0, 1000, 1))
        assertEquals(330, sectionFocusFollowDelta(600, 200, 0, 1000, 1))
    }

    @Test fun downNeverReversesTheCamera() {
        assertEquals(0, sectionFocusFollowDelta(100, 200, 0, 1000, 1))
        assertEquals(335, sectionFocusFollowDelta(605, 70, 0, 1000, 1))
    }

    @Test fun upNeverReversesTheCamera() {
        assertEquals(-170, sectionFocusFollowDelta(100, 200, 0, 1000, -1))
        assertEquals(0, sectionFocusFollowDelta(600, 200, 0, 1000, -1))
    }

    @Test fun largeRowsKeepTheirSubtitlesInsideTheViewport() {
        assertEquals(100, sectionFocusFollowDelta(200, 900, 0, 1000, 1))
        assertEquals(-120, sectionFocusFollowDelta(-20, 900, 0, 1000, -1))
    }

    @Test fun alreadyAnchoredAndEmptyViewportRemainStill() {
        assertEquals(0, sectionFocusFollowDelta(270, 200, 0, 1000, 1))
        assertEquals(0, sectionFocusFollowDelta(100, 200, 20, 20, -1))
    }
}
