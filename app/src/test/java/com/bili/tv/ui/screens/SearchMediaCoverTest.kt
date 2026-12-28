package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMediaCoverTest {
    @Test
    fun `media poster fills portrait frame without black letterbox bars`() {
        val source = sourceFile().readText()
        val start = source.indexOf("private fun SearchMediaCard(")
        assertTrue("SearchMediaCard must exist", start >= 0)
        val region = braceRegion(source, source.indexOf('{', start))

        assertTrue(region.contains(".width(138.dp)") && region.contains(".height(194.dp)"))
        assertTrue("poster must fill its portrait frame", region.contains("contentScale = ContentScale.Crop"))
        assertTrue("loading area must use the page surface", region.contains(".background(BiliSurface)"))
        assertFalse("poster must not letterbox with Fit", region.contains("contentScale = ContentScale.Fit"))
        assertFalse("poster frame must not expose a black backing", region.contains(".background(Color.Black)"))
    }

    private fun sourceFile(): File = listOf(
        File("src/main/java/com/bili/tv/ui/screens/SearchScreen.kt"),
        File("app/src/main/java/com/bili/tv/ui/screens/SearchScreen.kt"),
        File("../src/main/java/com/bili/tv/ui/screens/SearchScreen.kt"),
        File("../app/src/main/java/com/bili/tv/ui/screens/SearchScreen.kt"),
    ).firstOrNull(File::isFile) ?: error("Cannot locate SearchScreen.kt")

    private fun braceRegion(source: String, openBraceIndex: Int): String {
        var depth = 0
        var index = openBraceIndex
        while (index < source.length) {
            when (source[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(openBraceIndex, index + 1)
                }
                '"' -> {
                    index++
                    while (index < source.length && source[index] != '"') {
                        if (source[index] == '\\') index++
                        index++
                    }
                }
            }
            index++
        }
        error("unbalanced braces")
    }
}
