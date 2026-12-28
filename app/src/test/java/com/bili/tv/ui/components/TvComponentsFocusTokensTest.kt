package com.bili.tv.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase-2 ten-foot focus tokens shared across non-player pages: ordinary buttons settle at
 * ~1.04, poster/collection cards at ~1.03, the sidebar avatar at 1.08 and large settings rows
 * gain only a subtle ~1.018 drawing-layer scale. Every token retargets through the shared
 * high-damping focus spring (never a queued tween) and never remeasures layout.
 */
class TvComponentsFocusTokensTest {

    @Test
    fun buttonAndAvatarTokensAreNormalized() {
        assertEquals(1.04f, TV_FOCUS_BUTTON_SCALE, 0.0001f)
        assertEquals(1.08f, TV_FOCUS_AVATAR_SCALE, 0.0001f)
    }

    @Test
    fun cardAndSettingsRowTokensStayInTheirRestrainedBands() {
        assertTrue(
            "poster/collection card scale must stay in 1.025..1.035",
            TV_CARD_FOCUS_SCALE in 1.025f..1.035f,
        )
        assertTrue(
            "settings row scale must stay in 1.015..1.02",
            TV_FOCUS_SETTING_ROW_SCALE in 1.015f..1.02f,
        )
    }

    @Test
    fun focusButtonUsesTheNormalizedTokenWithTheSharedSpring() {
        val source = sourceFile().readText()
        val buttonStart = source.indexOf("fun FocusButton(")
        assertTrue("FocusButton must exist", buttonStart >= 0)
        val buttonRegion = braceRegion(source, source.indexOf('{', buttonStart))
        assertTrue(
            "FocusButton must scale to the shared ~1.04 button token",
            buttonRegion.contains("if (focused) TV_FOCUS_BUTTON_SCALE else 1f"),
        )
        assertTrue(
            "FocusButton must retarget through the shared high-damping focus spring",
            buttonRegion.contains("animateTvFocusFloatAsState"),
        )
    }

    @Test
    fun settingRowKeepsStableSurfaceWithSubtleDrawingLayerScale() {
        val source = sourceFile().readText()
        val rowStart = source.indexOf("fun SettingRow(")
        assertTrue("SettingRow must exist", rowStart >= 0)
        val rowRegion = braceRegion(source, source.indexOf('{', rowStart))
        assertTrue(
            "SettingRow must gain only a subtle drawing-layer scale through the shared spring",
            rowRegion.contains("TV_FOCUS_SETTING_ROW_SCALE") &&
                rowRegion.contains("animateTvFocusFloatAsState") &&
                rowRegion.contains(".graphicsLayer"),
        )
        assertFalse(
            "SettingRow must keep its constant surface fill (no animated color — no full-surface flash)",
            rowRegion.contains("animateColorAsState"),
        )
        assertTrue(
            "SettingRow must keep the stable translucent surface fill",
            rowRegion.contains("BiliSurfaceElevated.copy(alpha = 0.88f)"),
        )
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/components/TvComponents.kt"),
            File("app/src/main/java/com/bili/tv/ui/components/TvComponents.kt"),
            File("../src/main/java/com/bili/tv/ui/components/TvComponents.kt"),
            File("../app/src/main/java/com/bili/tv/ui/components/TvComponents.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate TvComponents.kt from ${System.getProperty("user.dir")}")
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
        error("unbalanced braces in TvComponents.kt")
    }
}
