package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import com.bili.tv.ui.compactCardColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSectionRowsTest {
    private val videos = (1..12).map { number ->
        VideoItem(
            id = "ss$number", title = "番剧$number", subtitle = "", description = "",
            duration = "全12话", category = "番剧", views = "", accentStart = 0,
            accentEnd = 0, videoUrl = "", isPgc = true,
        )
    }

    @Test
    fun `phone preview cannot put five cards in a four column row`() {
        val columns = compactCardColumns(1000f, 5, compact = true)
        assertEquals(4, columns)
        val rows = homeSectionRows(HomeSection("我的追番", "", videos), columns)
        assertEquals(1, rows.size)
        assertEquals(videos.take(4), rows.single())
    }

    @Test
    fun `all phone recommendation rows fit their measured column count and retain every item`() {
        for (columns in 1..5) {
            val rows = homeSectionRows(HomeSection("猜你喜欢", "", videos), columns)
            assertTrue(rows.all { it.size in 1..columns })
            assertEquals(videos, rows.flatten())
        }
    }

    @Test
    fun `television retains five preview cards and five card recommendation rows`() {
        val columns = compactCardColumns(700f, 5, compact = false)
        assertEquals(5, columns)
        assertEquals(listOf(videos.take(5)),
            homeSectionRows(HomeSection("我的追番", "", videos), columns))
        assertEquals(listOf(5, 5, 2),
            homeSectionRows(HomeSection("猜你喜欢", "", videos), columns).map { it.size })
    }
}
