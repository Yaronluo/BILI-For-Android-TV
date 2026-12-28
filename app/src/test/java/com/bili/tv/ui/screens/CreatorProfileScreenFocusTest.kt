package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首次进入 UP 主详情时的焦点回归测试（源结构级）：资料加载效果命中已缓存 profileKey
 * 提前 return，不能再负责请求焦点；必须有一个独立的新进入效果，结合 LocalRouteActive/
 * 恢复标记在非视频返回时可靠请求关注按钮焦点（有限重试），而视频返回仍走原卡片恢复。
 * 「播放全部」使用页面专用按钮（专用样式保持），通用 FocusButton 已修复为整容器渐变背景，
 * 不再被视为坏组件。
 */
class CreatorProfileScreenFocusTest {

    @Test
    fun followFocus_requestMustNotLiveBehindTheLoadedProfileShortCircuit() {
        val source = sourceFile().readText()

        val loadEffectStart = source.indexOf("LaunchedEffect(profileKey) {")
        assertTrue("profile load effect must exist", loadEffectStart >= 0)
        val loadEffectRegion = braceRegion(source, source.indexOf('{', loadEffectStart))
        assertTrue(
            "cached profile key must still short-circuit the data load",
            loadEffectRegion.contains("loadedProfileKey"),
        )
        assertFalse(
            "the follow-focus request must NOT sit inside the cached-profile short-circuit",
            loadEffectRegion.contains("followFocus.requestFocus()"),
        )
    }

    @Test
    fun followFocus_isRequestedByASeparateNewEntryEffectWithRouteAndRestoreGuards() {
        val source = sourceFile().readText()

        val entryStart = source.indexOf("LaunchedEffect(entryRouteActive, mid, state.restoreVideoFocus)")
        assertTrue("a dedicated new-entry focus effect must exist", entryStart >= 0)
        val entryRegion = braceRegion(source, source.indexOf('{', entryStart))
        assertTrue("entry effect must bail when the route is inactive", entryRegion.contains("entryRouteActive"))
        assertTrue(
            "entry effect must never fight a video return (restoreVideoFocus)",
            entryRegion.contains("state.restoreVideoFocus"),
        )
        assertTrue(
            "entry effect must request the follow-button focus",
            entryRegion.contains("requestFocusConfirmed") && entryRegion.contains("followFocus"),
        )
        assertTrue(
            "entry effect must switch back to keyboard input for clickable focus targets",
            entryRegion.contains("requestInputMode(InputMode.Keyboard)"),
        )
        assertTrue(
            "entry effect must confirm with bounded retries",
            entryRegion.contains("for (attempt in 0 until 6)") &&
                entryRegion.contains("requestFocusConfirmed") &&
                entryRegion.contains("followButtonFocused"),
        )
    }

    @Test
    fun playAll_keepsItsDedicatedPageButtonAndExplicitAppearance() {
        val source = sourceFile().readText()

        val playAllStart = source.indexOf("CreatorPlayAllButton(")
        assertTrue("dedicated play-all button composable must exist", playAllStart >= 0)

        // The dedicated button keeps its own explicit appearance (full 48dp height and calm
        // glass-to-pink focus transition) while matching the global FocusButton language.
        val buttonDefStart = source.indexOf("private fun CreatorPlayAllButton")
        val buttonRegion = braceRegion(source, source.indexOf('{', buttonDefStart))
        assertTrue(
            "play-all button must fill the full 48dp height without internal padding clipping",
            buttonRegion.contains(".height(48.dp)") && buttonRegion.contains(".padding(horizontal = 24.dp)"),
        )
        assertTrue(
            "play-all resting background must use the low-saturation glass gradient",
            buttonRegion.contains("listOf(Color(0xFF3B2937), Color(0xFF292638))"),
        )
        assertTrue(
            "play-all button must have a clear pink TV focus state",
            buttonRegion.contains("if (focused)") && buttonRegion.contains("Color(0xFFFF5F8F)"),
        )
    }

    @Test
    fun contentSwitchesOwnFreshGridViewportAndGuardOutgoingWrites() {
        val source = sourceFile().readText()
        assertTrue(source.contains("internal var viewportRevision by mutableIntStateOf(0)"))
        assertTrue(source.contains("val gridState = remember(viewportKey)"))
        assertTrue(source.contains("LazyGridState("))
        assertTrue(source.contains("val ownedViewportRevision = state.viewportRevision"))
        assertTrue(source.contains("state.viewportRevision == ownedViewportRevision"))
        assertTrue(source.contains("requestFocusConfirmed"))
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error(
                "Cannot locate CreatorProfileScreen.kt from " +
                    System.getProperty("user.dir"),
            )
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
        error("unbalanced braces in CreatorProfileScreen.kt")
    }
}
