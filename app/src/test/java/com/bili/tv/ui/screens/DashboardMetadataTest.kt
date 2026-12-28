package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import java.io.*
import org.junit.Assert.*
import org.junit.Test

class DashboardMetadataTest {
    private fun season() = VideoItem("ss1", "作品", "", "简介", "", "番剧", "", 0, 0, "secret-play-url",
        seasonId = 1, watchedAt = 123, progressSeconds = 42, historyKey = "private-history",
        watchedEpisodeLabel = "第3话", watchProgressResolved = true, genreTags = listOf("音乐"))

    @Test fun persistedMetadataContainsOnlyPublicFieldsAndSurvivesSerialization() {
        val entry = DashboardMetadataEntry(1000, dashboardPublicMetadata(season()))
        val bytes = ByteArrayOutputStream().also { buffer -> ObjectOutputStream(buffer).use { it.writeObject(entry) } }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as DashboardMetadataEntry }
        assertEquals("简介", restored.video.description)
        assertEquals(listOf("音乐"), restored.video.genreTags)
        assertEquals("", restored.video.videoUrl)
        assertEquals("", restored.video.historyKey)
        assertEquals("", restored.video.watchedEpisodeLabel)
        assertEquals(0L, restored.video.progressSeconds)
        assertEquals(0L, restored.video.watchedAt)
        assertFalse(restored.video.watchProgressResolved)
    }

    @Test fun cacheExpiryIsBoundedAndRejectsFutureClockEntries() {
        val entry = DashboardMetadataEntry(1000, dashboardPublicMetadata(season()))
        assertTrue(entry.valid(1000))
        assertTrue(entry.valid(1000 + DASHBOARD_METADATA_TTL_MS - 1))
        assertFalse(entry.valid(1000 + DASHBOARD_METADATA_TTL_MS))
        assertFalse(entry.valid(999))
    }

    @Test fun freshUpdateLabelsAndCurrentAccountProgressOverrideStaticCache() {
        val cached = dashboardPublicMetadata(season().copy(seasonEpisodeText = "更新至3话", episodeCount = 3,
            publishedText = "旧日期", seasonLandscapeCoverUrl = "old-cover"))
        val fresh = season().copy(seasonEpisodeText = "更新至4话", episodeCount = 4,
            publishedText = "新日期", seasonLandscapeCoverUrl = "new-cover", progressSeconds = 15,
            genreTags = emptyList())
        val merged = dashboardMergeMetadata(fresh, cached)
        assertEquals("更新至4话", merged.seasonEpisodeText)
        assertEquals(4, merged.episodeCount)
        assertEquals("新日期", merged.publishedText)
        assertEquals("new-cover", merged.seasonLandscapeCoverUrl)
        assertEquals(15L, merged.progressSeconds)
        assertEquals(listOf("音乐"), merged.genreTags)
    }
}
