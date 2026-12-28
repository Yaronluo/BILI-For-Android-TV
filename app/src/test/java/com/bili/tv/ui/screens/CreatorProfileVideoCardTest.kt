package com.bili.tv.ui.screens

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The UP submissions grid shares the ordinary landscape video card. */
class CreatorProfileVideoCardTest {

    @Test
    fun submissionsDelegateToTheSharedCard() {
        val source = sourceFile().readText()
        val cardStart = source.indexOf("private fun CreatorVideoCard(")
        assertTrue("CreatorVideoCard must exist", cardStart >= 0)
        val cardRegion = braceRegion(source, source.indexOf('{', cardStart))
        assertTrue("submissions must use the same card as recommendation grids",
            cardRegion.contains("VideoCard(video = video, onClick = onClick, modifier = modifier, width = null)"))
        assertFalse("the UP page must not keep its own title renderer", cardRegion.contains("Text("))
    }

    private fun sourceFile(): File {
        val candidates = listOf(
            File("src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("app/src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("../src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
            File("../app/src/main/java/com/bili/tv/ui/screens/CreatorProfileScreen.kt"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate CreatorProfileScreen.kt from ${System.getProperty("user.dir")}")
    }

    /** Returns the brace-balanced function body. */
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
