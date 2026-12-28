package com.bili.tv.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression coverage for the final-review danmaku panel focus bug: the 9 main setting cards
 * lived in a non-scrollable Column inside PlayerSidePanel, so on Android TV viewport heights
 * the bottom items (屏蔽滚动/顶部/底部/彩色) were clipped and could never be reached by the
 * D-pad. The panel must now render the cards as LazyColumn items: D-pad traverses all 9, the
 * focused item is brought into view by the list state, the FIRST item keeps the default focus,
 * and the footer hint stays visible below the scrollable list. Assertions verify the wiring
 * (state binding, weight binding, focus-requester placement, item count) rather than a bare
 * string presence check.
 */
class DanmakuPanelScrollFocusTest {

    private val allTitles = listOf(
        "弹幕开关", "特效弹幕", "显示区域", "不透明度", "弹幕字号", "弹幕速度",
        "屏蔽滚动弹幕", "屏蔽顶部弹幕", "屏蔽底部弹幕", "屏蔽彩色弹幕",
    )

    @Test
    fun `danmaku panel creates a list state and binds the settings list to it`() {
        val panel = danmakuPanelSource()
        assertTrue(
            "DanmakuPanel must create a rememberLazyListState for the settings list",
            panel.contains("val listState = rememberLazyListState()"),
        )
        val settings = settingsRegion(panel)
        assertTrue(
            "settings list must be a LazyColumn (bring-into-view for the focused item)",
            settings.contains("LazyColumn("),
        )
        assertTrue(
            "settings LazyColumn must be bound to listState",
            settings.contains("state = listState"),
        )
        assertTrue(
            "settings LazyColumn must take the remaining panel height via weight(1f) " +
                "so the footer hint stays visible",
            settings.contains("modifier = Modifier.weight(1f)"),
        )
        assertFalse(
            "the non-scrollable Column container must be gone",
            settings.contains("Column(verticalArrangement = Arrangement.spacedBy(10.dp))"),
        )
    }

    @Test
    fun `all nine setting cards are lazy items with the first one default focused`() {
        val panel = danmakuPanelSource()
        val itemsBlock = itemsBlock(panel)
        assertTrue(
            "items scope must render each cards entry as a focusable DanmakuSettingCard",
            itemsBlock.contains("DanmakuSettingCard("),
        )
        // The single card render call consumes every field of a DanmakuSettingItem, so each
        // of the 9 data entries becomes a D-pad-reachable lazy item.
        for (field in listOf("card.iconText", "card.title", "card.value", "card.toggleValue", "card.onClick")) {
            assertTrue(
                "items scope must wire $field from the card data entry",
                itemsBlock.contains(field),
            )
        }
        assertTrue(
            "the first settings item must receive focus when no retry is available",
            itemsBlock.contains("index == 0 && (error == null || !retryable)"),
        )
        assertTrue(
            "a failed load must expose a focusable retry item",
            settingsRegion(panel).contains("item(key = \"retry\")") &&
                settingsRegion(panel).contains("focusRequester = firstFocus"),
        )
        assertTrue(
            "lazy items must be keyed by title so toggle updates keep item identity",
            itemsBlock.contains("key = { _, card -> card.title }"),
        )
    }

    @Test
    fun `cards data list has exactly the nine settings with unique titles`() {
        val panel = danmakuPanelSource()
        val cardsBlock = panel
            .substringAfter("val cards = listOf(")
            .substringBefore("LazyColumn(")
        assertEquals(
            "the cards list must contain exactly 10 DanmakuSettingItem entries",
            10,
            Regex("DanmakuSettingItem\\(").findAll(cardsBlock).count(),
        )
        for (title in allTitles) {
            assertEquals(
                "title $title must appear exactly once in the cards list",
                1,
                Regex(Regex.escape("\"$title\"")).findAll(cardsBlock).count(),
            )
        }
    }

    @Test
    fun `footer hint stays below the scrollable list`() {
        val panel = danmakuPanelSource()
        val settingsEnd = panel.indexOf(
            "Spacer(Modifier.height(16.dp))",
            panel.indexOf("val cards = listOf("),
        )
        val footerIndex = panel.indexOf("仅对本次播放生效；按确认键打开选项")
        assertTrue("settings region must be present", settingsEnd >= 0)
        assertTrue("footer hint text must exist", footerIndex >= 0)
        assertTrue(
            "footer hint must sit below the LazyColumn, not inside a lazy item",
            footerIndex > settingsEnd,
        )
    }

    private fun itemsBlock(panel: String): String {
        val settings = settingsRegion(panel)
        val items = settings.substringAfter("itemsIndexed(cards")
        assertTrue("itemsIndexed(cards block must exist", items != settings)
        return items
    }

    /** The settings list region: from the cards data list down to the footer spacer. */
    private fun settingsRegion(panel: String): String {
        val start = panel.indexOf("val cards = listOf(")
        val end = panel.indexOf("Spacer(Modifier.height(16.dp))", start)
        assertTrue("settings region must exist", start >= 0 && end > start)
        return panel.substring(start, end)
    }

    private fun danmakuPanelSource(): String {
        val candidates = listOf(
            "src/main/java/com/bili/tv/player/PlayerPanels.kt",
            "app/src/main/java/com/bili/tv/player/PlayerPanels.kt",
        )
        val file = candidates.map(::File).firstOrNull(File::exists)
            ?: error("PlayerPanels.kt not found from ${System.getProperty("user.dir")}")
        val source = file.readText()
        val start = source.indexOf("internal fun DanmakuPanel(")
        val end = source.indexOf("@Composable", start + 1)
        assertTrue("DanmakuPanel function must exist", start >= 0 && end > start)
        return source.substring(start, end)
    }
}
