package com.bili.tv.player

import com.bili.tv.data.BiliApiClient.SubtitleTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleFallbackTest {
    @Test
    fun `default fallback stays in selected language and preserves order`() {
        val tracks = listOf(
            SubtitleTrack("1", "zh-CN", "中文", "https://example.com/1"),
            SubtitleTrack("2", "en", "English", "https://example.com/2"),
            SubtitleTrack("3", "ai-zh", "中文自动", "https://example.com/3"),
        )
        assertEquals(listOf("1", "3"), subtitleSameLanguageTracks(tracks, tracks[0]).map { it.id })
        assertEquals(listOf("2"), subtitleSameLanguageTracks(tracks, tracks[1]).map { it.id })
        assertEquals(listOf("3", "1"), subtitleSameLanguageTracks(tracks, tracks[2]).map { it.id })
    }
}
