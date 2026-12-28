package com.bili.tv.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSidebarAndHistoryUiTest {
    @Test
    fun `sidebar consumes left at its outer focus boundary`() {
        val source = sourceFile(
            "SideNavigation.kt",
            "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
        )
        assertTrue(source.contains("event.key == Key.DirectionLeft -> true"))
    }

    @Test
    fun `sidebar down focus continues through avatar to settings`() {
        val source = sourceFile(
            "SideNavigation.kt",
            "app/src/main/java/com/bili/tv/ui/navigation/SideNavigation.kt",
        )
        assertTrue(source.contains("mainDestinations.forEachIndexed"))
        assertTrue(source.contains("downFocusRequester = if (index == mainDestinations.lastIndex)"))
        assertTrue(source.contains("upFocusRequester = destinationFocusRequesters.getValue(RootDestination.Mine)"))
        assertTrue(source.contains("downFocusRequester = destinationFocusRequesters.getValue(RootDestination.Settings)"))
        assertTrue(source.contains("upFocusRequester = avatarFocusRequester"))
    }

    @Test
    fun `search history uses four wide columns and keeps twelve entries`() {
        val screen = sourceFile(
            "SearchScreen.kt",
            "app/src/main/java/com/bili/tv/ui/screens/SearchScreen.kt",
        )
        val store = sourceFile(
            "BiliSearchHistoryStore.kt",
            "app/src/main/java/com/bili/tv/data/BiliSearchHistoryStore.kt",
        )
        assertTrue(screen.contains("searchHistory.chunked(4)"))
        assertTrue(screen.contains("Spacer(Modifier.weight(1f))"))
        assertTrue(store.contains("MAX_HISTORY_SIZE = 12"))
    }

    @Test
    fun `search navigation and result restore have bounded fallbacks`() {
        val screen = sourceFile(
            "SearchScreen.kt",
            "app/src/main/java/com/bili/tv/ui/screens/SearchScreen.kt",
        )
        assertTrue(screen.contains("SEARCH_EDITOR_DISPOSE_TIMEOUT_MS"))
        assertTrue(screen.contains("withTimeoutOrNull(SEARCH_EDITOR_DISPOSE_TIMEOUT_MS)"))
        assertTrue(screen.contains("navigationPending = false"))
        assertTrue(screen.contains("state.resultViewportRevision++"))
        assertTrue(screen.contains("key(state.submittedQuery, sessionRevision, state.resultViewportRevision)"))
        assertTrue(screen.contains("onFallbackInputFocus"))
        assertTrue(!screen.contains("while (!imeHidden)"))
    }

    private fun sourceFile(name: String, projectPath: String): String {
        val candidates = listOf(projectPath, projectPath.removePrefix("app/"))
        val file = candidates.map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate $name from ${File(".").absolutePath}")
        return file.readText()
    }
}
