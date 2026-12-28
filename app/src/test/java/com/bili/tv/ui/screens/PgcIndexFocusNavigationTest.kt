package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PgcIndexFocusNavigationTest {
    @Test
    fun bangumiCategoriesUseTheUnifiedIndexTitle() {
        assertEquals("番剧索引", PgcIndexCategory.BANGUMI.title)
        assertEquals("番剧索引", PgcIndexCategory.GUOCHUANG.title)
    }

    @Test
    fun verticalTarget_movesWithinTheSameColumn() {
        assertEquals(7, pgcIndexVerticalTarget(videoIndex = 2, videoCount = 20, direction = 1))
        assertEquals(2, pgcIndexVerticalTarget(videoIndex = 7, videoCount = 20, direction = -1))
    }

    @Test
    fun verticalTarget_stopsAtTheFirstAndIncompleteLastRows() {
        assertNull(pgcIndexVerticalTarget(videoIndex = 3, videoCount = 12, direction = -1))
        assertNull(pgcIndexVerticalTarget(videoIndex = 8, videoCount = 12, direction = 1))
        assertEquals(11, pgcIndexVerticalTarget(videoIndex = 6, videoCount = 12, direction = 1))
    }

    @Test
    fun horizontalTarget_staysWithinTheSameRow() {
        assertEquals(1, pgcIndexHorizontalTarget(videoIndex = 2, videoCount = 20, direction = -1))
        assertEquals(3, pgcIndexHorizontalTarget(videoIndex = 2, videoCount = 20, direction = 1))
        assertNull(pgcIndexHorizontalTarget(videoIndex = 0, videoCount = 20, direction = -1))
        assertNull(pgcIndexHorizontalTarget(videoIndex = 4, videoCount = 20, direction = 1))
    }

    @Test
    fun horizontalTarget_stopsAtTheIncompleteLastRow() {
        assertEquals(11, pgcIndexHorizontalTarget(videoIndex = 10, videoCount = 12, direction = 1))
        assertNull(pgcIndexHorizontalTarget(videoIndex = 10, videoCount = 12, direction = -1))
        assertEquals(10, pgcIndexHorizontalTarget(videoIndex = 11, videoCount = 12, direction = -1))
        assertNull(pgcIndexHorizontalTarget(videoIndex = 11, videoCount = 12, direction = 1))
    }

    @Test
    fun adjacentFilterOption_keepsTheSameColumnOrClampsToTheLastOption() {
        assertEquals(0, pgcIndexAdjacentFilterOptionIndex(sourceOptionIndex = 0, targetOptionCount = 12))
        assertEquals(3, pgcIndexAdjacentFilterOptionIndex(sourceOptionIndex = 3, targetOptionCount = 6))
        assertEquals(2, pgcIndexAdjacentFilterOptionIndex(sourceOptionIndex = 8, targetOptionCount = 3))
        assertNull(pgcIndexAdjacentFilterOptionIndex(sourceOptionIndex = 0, targetOptionCount = 0))
    }

    @Test
    fun contentSwitchesRecreateTheGridViewportAndConfirmFilterFocus() {
        val source = sourceFile().readText()
        assertTrue(source.contains("val gridState = remember(contentKey, state.viewportRevision)"))
        assertTrue(source.contains("LazyGridState("))
        assertTrue(source.contains("fun resetResultViewport()"))
        assertTrue(source.contains("state.viewportRevision++"))
        assertTrue(source.contains("requestFocusConfirmed"))
        assertTrue(source.contains("Key.DirectionLeft -> handleVideoHorizontalKey"))
        assertTrue(source.contains("Key.DirectionRight -> handleVideoHorizontalKey"))
        assertTrue(source.contains("videoHorizontalMoveInProgress"))
        assertTrue(source.contains("focusedVideoForNavigation != null"))
    }

    @Test
    fun verticalMovesUseOneAnimatedViewportTransitionAndBoundedCardTitles() {
        val source = sourceFile().readText()
        assertTrue(source.contains("suspend fun animateVideoViewport("))
        assertTrue(source.contains("gridState.animateScrollBy("))
        assertTrue(source.contains("gridState.animateScrollToItem(targetItemIndex, -targetOffset)"))
        assertTrue(source.contains("PGC_INDEX_FOCUS_SCROLL_DURATION_MS = 220"))
        assertTrue(source.contains("titleMaxLines = 1"))
        assertTrue(source.contains("posterAspectRatio = 4f / 5f"))
        assertFalse(source.contains("scrollBy(direction * rowStep"))
        assertFalse(source.contains("repeat(8) { attempt ->"))
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/PgcIndexScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/PgcIndexScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/PgcIndexScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/PgcIndexScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate PgcIndexScreen.kt from ${System.getProperty("user.dir")}")
    }
}
