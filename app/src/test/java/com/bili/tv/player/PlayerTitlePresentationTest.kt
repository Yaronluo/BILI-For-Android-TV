package com.bili.tv.player

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerTitlePresentationTest {
    @Test
    fun `pgc title shows season and official episode label`() {
        val presentation = playerTitlePresentation(video(title = "番剧总名", subtitle = "第 3 话 · 分集标题", pgc = true))

        assertEquals("番剧总名 · 第 3 话 · 分集标题", presentation.text)
    }

    @Test
    fun `combined legacy title does not duplicate its episode suffix`() {
        val presentation = playerTitlePresentation(
            video(title = "番剧总名 · 第 3 话 · 分集标题", subtitle = "第 3 话 · 分集标题", pgc = true),
        )

        assertEquals("番剧总名 · 第 3 话 · 分集标题", presentation.text)
    }

    @Test
    fun `ugc subtitle remains hidden`() {
        val presentation = playerTitlePresentation(video(title = "普通视频", subtitle = "UP主", pgc = false))

        assertEquals("普通视频", presentation.text)
    }

    private fun video(title: String, subtitle: String, pgc: Boolean) = VideoItem(
        id = "test",
        title = title,
        subtitle = subtitle,
        description = "",
        duration = "",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        isPgc = pgc,
        seasonId = if (pgc) 1L else 0L,
    )
}
