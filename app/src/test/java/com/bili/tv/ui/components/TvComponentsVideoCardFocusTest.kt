package com.bili.tv.ui.components

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase-1 landscape video-card focus regression: drawing-layer card scale ~1.03-1.035, crisp
 * ~2dp white ring, subtle pink halo/elevation, cover-only zoom ~1.015-1.02, all retargetable with
 * the shared high-damping focus motion and never a layout remeasure.
 */
class TvComponentsVideoCardFocusTest {

    @Test
    fun sharedCardScaleStaysBetweenOnePointZeroThreeAndOnePointZeroThreeFive() {
        assertTrue(
            "card scale $TV_CARD_FOCUS_SCALE must stay in 1.03..1.035",
            TV_CARD_FOCUS_SCALE in 1.03f..1.035f,
        )
    }

    @Test
    fun coverOnlyZoomStaysBetweenOnePointZeroOneFiveAndOnePointZeroTwo() {
        assertTrue(
            "cover zoom $TV_CARD_FOCUS_COVER_ZOOM must stay in 1.015..1.02",
            TV_CARD_FOCUS_COVER_ZOOM in 1.015f..1.02f,
        )
    }

    @Test
    fun videoCardFocusIsADrawingLayerTransformWithSharedHighDampingMotion() {
        val source = sourceFile().readText()
        val cardStart = source.indexOf("fun VideoCard(")
        assertTrue("VideoCard must exist", cardStart >= 0)
        val region = braceRegion(source, source.indexOf('{', cardStart))

        assertTrue(
            "card scale/zoom must use the shared high-damping focus motion",
            region.contains("animateTvFocusFloatAsState"),
        )
        assertTrue(
            "focus must be a drawing-layer transform so layout is never remeasured",
            region.contains(".graphicsLayer"),
        )
        assertTrue(
            "the cover must zoom independently of the card footprint",
            region.contains(TV_CARD_FOCUS_COVER_ZOOM.toString()),
        )
        assertTrue(
            "ordinary cards must not add a colored surface behind the title",
            !region.contains("BiliPink"),
        )
    }

    @Test
    fun videoCardOuterColumnMustNotApplyShadow() {
        val source = sourceFile().readText()
        val cardStart = source.indexOf("fun VideoCard(")
        assertTrue("VideoCard must exist", cardStart >= 0)
        val columnStart = source.indexOf("Column(", cardStart)
        assertTrue("VideoCard must use an outer Column", columnStart >= 0)
        val chainEnd = source.indexOf(") {", columnStart)
        assertTrue("outer Column modifier chain must be locatable", chainEnd >= 0)
        val outerChain = source.substring(columnStart, chainEnd)
        assertTrue(
            "the outer Column must not apply .shadow: MiTV renders the whole-card shadow " +
                "as a translucent rectangle over the title metadata",
            !outerChain.contains(".shadow"),
        )
    }

    @Test
    fun videoCardRingIsScopedToTheCoverFrame() {
        val source = sourceFile().readText()
        val cardStart = source.indexOf("fun VideoCard(")
        assertTrue("VideoCard must exist", cardStart >= 0)
        val columnStart = source.indexOf("Column(", cardStart)
        val chainEnd = source.indexOf(") {", columnStart)
        val outerChain = source.substring(columnStart, chainEnd)
        val coverBoxStart = source.indexOf("Box(", cardStart)
        assertTrue("the cover frame Box must be the first child of the outer Column", coverBoxStart >= 0)
        val coverRegion = braceRegion(source, source.indexOf('{', coverBoxStart))
        assertTrue(
            "the cover must not add a pink halo",
            !coverRegion.contains("BiliPink"),
        )
        assertTrue(
            "the outer Column must not carry the BiliPink halo (no whole-card surface under title text)",
            !outerChain.contains("BiliPink"),
        )
        assertTrue(
            "the cover frame must keep its shared focus ring overlay",
            coverRegion.contains("FocusRingOverlay"),
        )
    }

    @Test
    fun focusRingOverlayDefaultsToACrispTwoDpWhiteRing() {
        val source = sourceFile().readText()
        val ringStart = source.indexOf("fun FocusRingOverlay(")
        assertTrue("FocusRingOverlay must exist", ringStart >= 0)
        // Start at the fun keyword so the signature (including the 2dp border default) is inside
        // the brace-balanced region, not just the function body.
        val region = braceRegion(source, ringStart)

        assertTrue(
            "the shared ring must default to a crisp ~2dp white stroke",
            region.contains("borderWidth: Dp = 2.dp"),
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
