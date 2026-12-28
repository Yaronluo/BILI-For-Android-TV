package com.bili.tv.ui

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRoutingTest {
    @Test
    fun archiveVideo_opensPlayerDirectly() {
        assertFalse(video(id = "BV1test").opensDetailPage())
    }

    @Test
    fun pgcVideo_opensDetailPage() {
        assertTrue(video(id = "ep1", isPgc = true).opensDetailPage())
    }

    @Test
    fun seasonVideo_opensDetailPage() {
        assertTrue(video(id = "ss1", seasonId = 1L).opensDetailPage())
    }

    private fun video(
        id: String,
        isPgc: Boolean = false,
        seasonId: Long = 0L,
    ) = VideoItem(
        id = id,
        title = "Test",
        subtitle = "",
        description = "",
        duration = "00:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        isPgc = isPgc,
        seasonId = seasonId,
    )
}
