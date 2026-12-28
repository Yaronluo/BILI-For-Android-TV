package com.bili.tv.ui.components

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通用 FocusButton 背景回归测试：primary 未聚焦时的低饱和玻璃渐变必须是整个按钮容器的背景 brush
 * （直接画在容器自身的 .background 上），而不是在 content 内用 matchParentSize 叠加的内部
 * Box —— 后者受 padding/content 约束裁切，导致所有 primary 按钮出现中间渐变条、外圈底色
 * 不一致。同时保持 focus / visualFocused / onFocusStateChanged / 语义 / 尺寸兼容。
 */
class TvComponentsFocusButtonTest {

    @Test
    fun calmPrimaryGradientIsTheWholeContainerBackground() {
        val source = sourceFile().readText()
        val buttonStart = source.indexOf("fun FocusButton(")
        assertTrue("FocusButton must exist", buttonStart >= 0)
        val buttonRegion = braceRegion(source, source.indexOf('{', buttonStart))

        assertTrue(
            "primary resting background must be the low-saturation glass gradient",
            buttonRegion.contains("listOf(Color(0xFF3B2937), Color(0xFF292638))"),
        )
        assertTrue(
            "the gradient must be painted by the container background brush",
            buttonRegion.contains(".background(backgroundBrush)"),
        )
        assertFalse(
            "the gradient must not be layered inside the content with matchParentSize",
            buttonRegion.contains(".matchParentSize()"),
        )
        assertFalse(
            "the inner gradient Box must be deleted",
            buttonRegion.contains("if (primary && !focused) {"),
        )
        // The container is painted before the border/padding so the gradient covers the whole
        // button footprint including the outer ring.
        val backgroundIndex = buttonRegion.indexOf(".background(")
        val borderIndex = buttonRegion.indexOf(".border(")
        assertTrue(
            "the background must be applied before the border",
            backgroundIndex in 0 until borderIndex,
        )
        val paddingIndex = buttonRegion.indexOf(".padding(horizontal = 24.dp, vertical = 13.dp)")
        assertTrue(
            "the background must be applied before the content padding",
            backgroundIndex in 0 until paddingIndex,
        )
    }

    @Test
    fun focusAndSemanticsCompatibilityIsPreserved() {
        val source = sourceFile().readText()
        val buttonStart = source.indexOf("fun FocusButton(")
        val buttonRegion = braceRegion(source, source.indexOf('{', buttonStart))

        assertTrue(
            "focused primary buttons must reveal the restrained pink gradient",
            buttonRegion.contains("focused && primary") && buttonRegion.contains("Color(0xFFFF5F8F)"),
        )
        assertTrue(
            "secondary buttons must keep the dark glass gradient",
            buttonRegion.contains("listOf(Color(0xFF242C3C), Color(0xFF191F2B))"),
        )
        assertTrue("visualFocused override must be preserved", buttonRegion.contains("visualFocused"))
        assertTrue(
            "onFocusStateChanged callback must be preserved",
            buttonRegion.contains("onFocusStateChanged"),
        )
        assertTrue("focusRequester support must be preserved", buttonRegion.contains("focusRequester"))
        assertTrue(
            "semantics must keep role and contentDescription",
            buttonRegion.contains("role = Role.Button") &&
                buttonRegion.contains("contentDescription = text"),
        )
        assertTrue(
            "the button footprint (padding) must be unchanged",
            buttonRegion.contains(".padding(horizontal = 24.dp, vertical = 13.dp)"),
        )
        assertTrue(
            "the label must still be a plain Text inside the container",
            buttonRegion.contains("Text(\n            text = text,"),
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
