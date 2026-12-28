package com.bili.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoCoverThumbnailUrlTest {
    @Test
    fun `adds compact webp transform to bili cover`() {
        assertEquals(
            "https://i1.hdslb.com/bfs/archive/cover.jpg@672w_378h_1c.webp",
            videoCoverThumbnailUrl(
                "https://i1.hdslb.com/bfs/archive/cover.jpg",
                width = 672,
                height = 378,
            ),
        )
    }

    @Test
    fun `keeps an existing bili transform`() {
        val url = "https://i0.hdslb.com/bfs/archive/cover.jpg@320w_180h.webp"
        assertEquals(url, videoCoverThumbnailUrl(url, width = 672, height = 378))
    }

    @Test
    fun `does not rewrite an unrelated image host`() {
        val url = "https://example.com/cover.jpg"
        assertEquals(url, videoCoverThumbnailUrl(url, width = 672, height = 378))
    }
}
