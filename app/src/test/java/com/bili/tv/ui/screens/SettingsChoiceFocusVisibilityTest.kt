package com.bili.tv.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RED→GREEN 目标（Sol Review Medium）：设置选择弹窗 moveFocus 用
 * visibleItemsInfo.any { it.index == target } 判定“可见”，但 visibleItemsInfo 会把
 * 只露出顶部一条的 item 也列为可见而不滚动，导致聚焦白卡在实体电视上被裁切。
 *
 * 本测试锁定纯函数 isChoiceItemFullyVisible：item 必须完整落在
 * [viewportStartOffset, viewportEndOffset] 内（考虑 item.offset 与 item.size）
 * 才算完全可见；任何一端越界都判为不完整，从而触发 scrollToItem。
 */
class SettingsChoiceFocusVisibilityTest {

    private val viewportStart = 0
    private val viewportEnd = 310

    @Test
    fun itemEntirelyInsideViewport_isFullyVisible() {
        assertTrue(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = 0, itemSize = 59),
        )
    }

    @Test
    fun itemExactlyFillingViewport_isFullyVisible() {
        assertTrue(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = 0, itemSize = 310),
        )
    }

    @Test
    fun itemClippedAtTop_isNotFullyVisible() {
        // 0.5x 聚焦卡只露出顶部一条（offset 为负）时，visibleItemsInfo 仍判 visible，
        // 纯函数必须判为“不完整”以触发滚动修复裁切。
        assertFalse(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = -50, itemSize = 59),
        )
    }

    @Test
    fun itemClippedAtBottom_isNotFullyVisible() {
        assertFalse(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = 300, itemSize = 59),
        )
    }

    @Test
    fun itemBelowViewport_isNotFullyVisible() {
        assertFalse(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = 350, itemSize = 59),
        )
    }

    @Test
    fun itemAboveViewport_isNotFullyVisible() {
        assertFalse(
            isChoiceItemFullyVisible(viewportStart, viewportEnd, itemOffset = -59, itemSize = 59),
        )
    }
}
