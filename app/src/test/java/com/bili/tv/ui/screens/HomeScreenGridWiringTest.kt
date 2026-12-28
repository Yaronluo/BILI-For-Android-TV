package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home Recommended/Popular grid wiring invariants: four TV columns with stable video.id
 * keys, vertical safe-zone camera (not edge follow), and the restrained drawing-layer feed-card
 * focus motion.
 */
class HomeScreenGridWiringTest {

    @Test
    fun homeGridKeepsFourTvColumnsAndStableVideoIds() {
        val source = sourceFile().readText()
        assertTrue(
            "Recommended/Popular must retain four TV columns and opt in to compact columns",
            source.contains("compactCardColumns((maxWidth - 16.dp).value, 4, LocalCompactUi.current)") &&
                source.contains("columns = GridCells.Fixed(columns)"),
        )
        assertTrue(
            "grid items must keep stable video.id keys",
            source.contains("key = { _, video -> video.id }"),
        )
    }

    @Test
    fun homeGridUsesSafeZoneCameraInsteadOfEdgeOnlyFollow() {
        val source = sourceFile().readText()
        assertTrue(
            "the safe-zone helper must be imported",
            source.contains("animateItemIntoViewSafeZone"),
        )
        assertTrue(
            "vertical grid moves must use the safe-zone helper",
            source.contains("gridState.animateItemIntoViewSafeZone(nextIndex + headerItems)"),
        )
        assertTrue(
            "the edge-only grid follow must no longer drive vertical moves",
            !source.contains("gridState.animateItemIntoView(nextIndex)"),
        )
    }

    @Test
    fun homeContentSwitchesUseFreshViewportAndBoundedFocusRequests() {
        val source = sourceFile().readText()
        assertTrue(
            "Recommended and Popular must not share one LazyGridState identity",
            source.contains("key(\"\${selectedTab.name}:\${focusState.rootViewportRevision}\")"),
        )
        assertTrue(
            "video restore must wait for the initial request to finish",
            source.contains("initialLoading: Boolean") &&
                source.contains("LaunchedEffect(routeActive, focusState.restoreVideoFocus, initialLoading"),
        )
        assertTrue(
            "focus requests must be confirmed after the frame boundary",
            source.contains("requestFocusConfirmed"),
        )
        assertTrue(
            "viewport/focus restore must not spin on an immediate while loop",
            !source.contains("while (viewportJob.isActive)"),
        )
    }

    @Test
    fun sectionFeedCannotLeakTheGridOnlyFallbackMarker() {
        val home = sourceFile().readText()
        val app = sourceFile(
            "app/src/main/java/com/bili/tv/ui/BiliApp.kt",
            "../app/src/main/java/com/bili/tv/ui/BiliApp.kt",
        ).readText()
        assertTrue(home.contains("if (rowKeys.isEmpty())"))
        assertTrue(home.contains("requester = topFocusRequester"))
        assertTrue(app.contains("homeTab in setOf(HomeTab.Recommended, HomeTab.Popular)"))
        assertTrue(app.contains("homeFocusState.focusFirstVideoAfterRefresh = false"))
    }

    @Test
    fun myBangumiActionUsesConfirmedVerticalFocusTargets() {
        val source = sourceFile().readText()
        val actionStart = source.indexOf("SectionActionButton(")
        assertTrue("the My Bangumi action button must exist", actionStart >= 0)
        val actionEnd = source.indexOf("onClick = onOpenMyBangumi", actionStart)
        assertTrue("the My Bangumi action call must be complete", actionEnd > actionStart)
        val actionRegion = source.substring(actionStart, actionEnd)
        assertTrue(
            "the action button must report focus so the card-to-header request can finish",
            actionRegion.contains("focusedSectionActionTitle = section.title"),
        )
        assertTrue(
            "Up from the action must target the selected Home tab",
            actionRegion.contains("requester = topFocusRequester"),
        )
        assertTrue(
            "Down from the action must use the controlled first-row transition",
            actionRegion.contains("animateViewportAndRequestRow(firstRowKey)"),
        )

        val buttonStart = source.indexOf("private fun SectionActionButton(")
        assertTrue("SectionActionButton must exist", buttonStart >= 0)
        val buttonRegion = source.substring(buttonStart)
        assertTrue(
            "the action button must consume custom vertical keys before spatial search",
            buttonRegion.contains(".onPreviewKeyEvent") &&
                buttonRegion.contains("Key.DirectionUp -> onMoveUp") &&
                buttonRegion.contains("Key.DirectionDown -> onMoveDown"),
        )
    }

    @Test
    fun feedCardsDelegateToTheSharedCardWithoutOverridingTitleHeight() {
        val source = sourceFile().readText()
        val cardStart = source.indexOf("fun FeedVideoCard(")
        assertTrue("FeedVideoCard must exist", cardStart >= 0)
        val region = braceRegion(source, source.indexOf('{', cardStart))
        assertTrue("feed pages must inherit the same card rendering and focus motion",
            region.contains("VideoCard(video = video, onClick = onClick, modifier = modifier, width = null"))
        assertTrue("the feed must not impose a dp title height", !source.contains("titleHeight"))
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/HomeScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/HomeScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/HomeScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate HomeScreen.kt from ${System.getProperty("user.dir")}")
    }

    private fun sourceFile(name: String, projectPath: String): File {
        val candidates = listOf(
            File(projectPath),
            File(projectPath.removePrefix("app/")),
            File("../$projectPath"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate $name from ${System.getProperty("user.dir")}")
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
        error("unbalanced braces in HomeScreen.kt")
    }
}
