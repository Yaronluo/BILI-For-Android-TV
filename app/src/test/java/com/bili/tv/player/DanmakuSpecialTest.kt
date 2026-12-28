package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.DanmakuExpression
import com.bili.tv.data.DanmakuExpressionPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuSpecialTest {

    @Test
    fun parsesNormalizedMode7JsonWithRotationMovementAndMultilineText() {
        val item = BiliApiClient.DanmakuItem(
            id = 101L,
            timeMs = 12_000L,
            mode = 7,
            fontSize = 36,
            color = 0xFF6699,
            text = """[0.1,0.2,"1-0.2",4.5,"第一行/n第二行",15,-20,0.8,0.6,2000,500,1,"SimHei",1]""",
        )
        val spec = requireNotNull(parseSpecialDanmaku(item))
        assertEquals(101L, spec.id)
        assertEquals(12_000L, spec.startTimeMs)
        assertEquals(4_500L, spec.durationMs)
        assertEquals(0xFF6699, spec.color)
        assertEquals(36, spec.fontSize)
        assertEquals(listOf("第一行", "第二行"), spec.lines)
        assertEquals(0.1f, spec.startX, 1e-4f)
        assertEquals(0.2f, spec.startY, 1e-4f)
        assertEquals(0.8f, spec.endX, 1e-4f)
        assertEquals(0.6f, spec.endY, 1e-4f)
        assertEquals(1f, spec.alphaStart, 1e-4f)
        assertEquals(0.2f, spec.alphaEnd, 1e-4f)
        assertEquals(15f, spec.zRotateDeg, 1e-4f)
        assertEquals(-20f, spec.yRotateDeg, 1e-4f)
        assertEquals(2_000L, spec.moveDurationMs)
        assertEquals(500L, spec.moveDelayMs)
        assertTrue(spec.outline)
        assertTrue(spec.linearSpeed)
        assertEquals("SimHei", spec.fontFamily)
    }

    @Test
    fun normalizesLegacyPixelCoordinatesAndRejectsInvalidPayloads() {
        val legacy = BiliApiClient.DanmakuItem(
            id = 2L,
            timeMs = 1_000L,
            mode = 7,
            fontSize = 25,
            color = 0xFFFFFF,
            text = """[270,192,"0.8",3,"居中字幕",0,0,540,384,3000,0,0]""",
        )
        val spec = requireNotNull(parseSpecialDanmaku(legacy))
        assertEquals(0.5f, spec.startX, 1e-3f)
        assertEquals(0.5f, spec.startY, 1e-3f)
        assertEquals(1.0f, spec.endX, 1e-3f)
        assertEquals(1.0f, spec.endY, 1e-3f)
        assertEquals(0.8f, spec.alphaStart, 1e-4f)
        assertEquals(0.8f, spec.alphaEnd, 1e-4f)
        assertFalse(spec.outline)

        assertNull(parseSpecialDanmaku(legacy.copy(mode = 1)))
        assertNull(parseSpecialDanmaku(legacy.copy(text = "not json")))
        assertNull(parseSpecialDanmaku(legacy.copy(text = """[0.1,0.2,"1-1",0,"zero duration"]""")))
        assertNull(parseSpecialDanmaku(legacy.copy(text = """[0.1,0.2,"1-1",3,"   "]""")))
    }

    @Test
    fun evaluatesDelayLinearVsEaseOutAlphaAndSvgPath() {
        val rect = computeVideoContentRect(1920, 1080, 1920, 1080)
        assertEquals(0f, rect.left, 1e-3f)
        assertEquals(0f, rect.top, 1e-3f)
        assertEquals(1920f, rect.width, 1e-3f)
        assertEquals(1080f, rect.height, 1e-3f)

        val linearSpec = requireNotNull(
            parseSpecialDanmaku(
                BiliApiClient.DanmakuItem(
                    id = 3L,
                    timeMs = 10_000L,
                    mode = 7,
                    fontSize = 25,
                    color = 0xFFFFFF,
                    text = """[0.0,0.5,"1-0",4,"移动",0,0,1.0,0.5,2000,1000,1,"",1]""",
                ),
            ),
        )
        // Before delay finishes -> stays at startX
        val beforeMove = requireNotNull(evaluateSpecialDanmaku(linearSpec, 10_500L, rect, 100))
        assertEquals(0f, beforeMove.xPx, 1e-2f)
        // Halfway through movement (t = 0.5)
        val midMove = requireNotNull(evaluateSpecialDanmaku(linearSpec, 12_000L, rect, 80))
        assertEquals(960f, midMove.xPx, 1e-1f)
        assertEquals(0.5f * 0.8f, midMove.alpha, 1e-3f)
        // Expired
        assertNull(evaluateSpecialDanmaku(linearSpec, 14_000L, rect, 100))

        // SVG path tracking
        val pathSpec = requireNotNull(
            parseSpecialDanmaku(
                BiliApiClient.DanmakuItem(
                    id = 4L,
                    timeMs = 0L,
                    mode = 7,
                    fontSize = 25,
                    color = 0xFFFFFF,
                    text = """[0,0,"1-1",2,"路径",0,0,0,0,2000,0,1,"",1,"M0,0 L0.5,0 L0.5,0.5"]""",
                ),
            ),
        )
        assertNotNull(pathSpec.path)
        val pathMid = requireNotNull(evaluateSpecialDanmaku(pathSpec, 1_000L, rect, 100))
        assertEquals(960f, pathMid.xPx, 1f)
        assertEquals(0f, pathMid.yPx, 1f)
        val pathEnd = requireNotNull(evaluateSpecialDanmaku(pathSpec, 1_999L, rect, 100))
        assertEquals(960f, pathEnd.xPx, 5f)
        assertEquals(540f, pathEnd.yPx, 5f)
    }

    @Test
    fun videoContentRectFitsPillarboxAndLetterboxVideos() {
        val pillarbox = computeVideoContentRect(1920, 1080, 4, 3)
        assertEquals(240f, pillarbox.left, 0.5f)
        assertEquals(0f, pillarbox.top, 0.5f)
        assertEquals(1440f, pillarbox.width, 0.5f)
        assertEquals(1080f, pillarbox.height, 0.5f)

        val letterbox = computeVideoContentRect(1920, 1080, 21, 9)
        assertEquals(0f, letterbox.left, 0.5f)
        assertTrue(letterbox.top > 100f)
        assertEquals(1920f, letterbox.width, 0.5f)
        assertEquals(1920f * 9f / 21f, letterbox.height, 0.5f)
    }

    @Test
    fun activeSelectionDeduplicatesMergesAndCapsConcurrentCount() {
        val segmentItems = (1..120).map { i ->
            BiliApiClient.DanmakuItem(
                id = i.toLong(),
                timeMs = 5_000L + i * 10L,
                mode = 7,
                fontSize = 25,
                color = 0xFFFFFF,
                text = """[0.1,0.1,"1-1",5,"特效$i"]""",
            )
        }
        val poolDuplicate = segmentItems.first()
        val (specs, maxDur) = parseSpecialDanmakuList(segmentItems, listOf(poolDuplicate))
        assertEquals(120, specs.size)
        assertEquals(5_000L, maxDur)

        val active = selectActiveSpecialDanmaku(specs, maxDur, positionMs = 7_000L, maxConcurrent = 50)
        assertEquals(50, active.size)
        assertEquals(71L, active.first().id)
        assertEquals(120L, active.last().id)
    }

    @Test
    fun specialDanmakuUrlNormalizationAllowsOnlyBilibiliHosts() {
        assertEquals(
            "https://i0.hdslb.com/bfs/dm/special.pb",
            BiliApiClient.normalizeSpecialDanmakuUrl("http://i0.hdslb.com/bfs/dm/special.pb"),
        )
        assertEquals(
            "https://api.bilibili.com/x/v2/dm/web/special.so",
            BiliApiClient.normalizeSpecialDanmakuUrl("//api.bilibili.com/x/v2/dm/web/special.so"),
        )
        assertNull(BiliApiClient.normalizeSpecialDanmakuUrl("https://evil.example.com/dm.pb"))
        assertNull(BiliApiClient.normalizeSpecialDanmakuUrl("file:///etc/passwd"))
    }

    @Test
    fun detectsFlamePrefixOnScrollingDanmakuOnly() {
        val ltrFlame = BiliApiClient.DanmakuItem(1L, 0L, 6, 25, 0xFFFFFF, "fff比起晴天，我更需要阳菜")
        val rtlFlame = BiliApiClient.DanmakuItem(2L, 0L, 1, 25, 0xFFFFFF, "FFF加油")
        val topFixed = BiliApiClient.DanmakuItem(3L, 0L, 5, 25, 0xFFFFFF, "fff顶部")
        val regular = BiliApiClient.DanmakuItem(4L, 0L, 1, 25, 0xFFFFFF, "普通弹幕 fff")

        assertTrue(isFlameSpecialDanmaku(ltrFlame))
        assertTrue(isFlameSpecialDanmaku(rtlFlame))
        assertFalse(isFlameSpecialDanmaku(topFixed))
        assertFalse(isFlameSpecialDanmaku(regular))
    }

    @Test
    fun matchesOfficialExpressionsByKeywordAndPeriod() {
        val gaone = DanmakuExpression(
            keywords = listOf("前方高能"),
            imageUrl = "https://i0.hdslb.com/bfs/feed-admin/gaone.png",
            periods = listOf(DanmakuExpressionPeriod(0L, 1L)),
        )
        val ohh = DanmakuExpression(
            keywords = listOf("ohh", "AHH"),
            imageUrl = "https://i0.hdslb.com/bfs/feed-admin/ohh.png",
            periods = listOf(DanmakuExpressionPeriod(60L, 120L)),
        )
        val expressions = listOf(gaone, ohh)

        assertEquals(gaone, matchDanmakuExpression("前方高能", 5_000L, expressions))
        assertEquals(gaone, matchDanmakuExpression("前方高能！", 5_000L, expressions))
        assertNull(matchDanmakuExpression("前方高能预警太帅了", 5_000L, expressions))

        assertEquals(ohh, matchDanmakuExpression("OHHHH", 90_000L, expressions))
        assertNull(matchDanmakuExpression("OHHHH", 10_000L, expressions))
    }

    @Test
    fun parsesBasMode9TextAndSetTransitionIntoSpecialSpecs() {
        val basItem = BiliApiClient.DanmakuItem(
            id = 900L,
            timeMs = 20_000L,
            mode = 9,
            fontSize = 25,
            color = 0xFFFFFF,
            text = """
                def text lyric {
                    content = "马上就能到达命运的另一边"
                    fontSize = 32px
                    x = 50%
                    y = 80%
                    anchorX = 0.5
                    anchorY = 0.5
                    color = 0xFFCC00
                    alpha = 1
                    duration = 4s
                }
                set lyric {
                    y = 70%
                    alpha = 0
                } 3s
            """.trimIndent(),
        )
        val (specs, maxDur) = parseSpecialDanmakuList(listOf(basItem), emptyList())
        assertEquals(1, specs.size)
        assertEquals(4_000L, maxDur)
        val spec = specs.single()
        assertEquals(listOf("马上就能到达命运的另一边"), spec.lines)
        assertEquals(32, spec.fontSize)
        assertEquals(0.5f, spec.startX, 1e-3f)
        assertEquals(0.8f, spec.startY, 1e-3f)
        assertEquals(0.7f, spec.endY, 1e-3f)
        assertEquals(0.5f, spec.anchorX, 1e-3f)
        assertEquals(0.5f, spec.anchorY, 1e-3f)
        assertEquals(0xFFCC00, spec.color)
        assertEquals(1f, spec.alphaStart, 1e-3f)
        assertEquals(0f, spec.alphaEnd, 1e-3f)
        assertEquals(3_000L, spec.moveDurationMs)
    }
}
