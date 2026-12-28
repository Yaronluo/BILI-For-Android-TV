package com.bili.tv.player

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackDurationTest {
    @Test
    fun officialCardDurationWinsOverBothPlaybackDurations() {
        assertEquals(447_000L, display(video("07:27"), 446_800L, 446_780L))
    }

    @Test
    fun officialEpisodeDurationAlsoCoversTheTwoSecondDifference() {
        assertEquals(1_461_000L, display(video("24:21", 1461L), 1_460_094L, 1_459_624L))
    }

    @Test
    fun freshPartLabelWinsOverOldNumericHistoryDuration() {
        assertEquals(1_420_000L, display(video("23:40", 1419L), 1_419_135L, 1_419_042L))
    }

    @Test
    fun missingLabelUsesKnownOfficialNumericDuration() {
        assertEquals(1_420_000L, display(video("剧集", 1420L), 1_419_135L, 1_419_042L))
    }

    @Test
    fun unknownOfficialDurationFallsBackToDeclaredThenMedia() {
        assertEquals(446_800L, display(video("--:--"), 446_800L, 446_780L))
        assertEquals(446_780L, display(video("--:--"), 0L, 446_780L))
        assertEquals(0L, display(video("--:--"), -1L, -1L))
    }

    @Test
    fun previewNeverUsesFullEpisodeDuration() {
        assertEquals(59_624L, display(video("24:21", 1461L), 60_000L, 59_624L, true))
        assertEquals(59_624L, display(video("24:21", 1461L), 1_461_000L, 59_624L, true))
        assertEquals(59_624L, display(video("24:21", 1461L), 0L, 59_624L, true))
        assertEquals(60_000L, display(video("24:21", 1461L), 60_000L, 0L, true))
    }

    @Test
    fun switchingPartAndQualityUsesTheCurrentOfficialDuration() {
        val first = video("07:27", 447L).copy(cid = 1L)
        val second = video("08:53", 533L).copy(cid = 2L)
        assertEquals(447_000L, display(first, 446_800L, 446_780L))
        assertEquals(533_000L, display(second, 532_410L, 532_383L))
        assertEquals(533_000L, display(second, 532_500L, 532_490L))
    }

    @Test
    fun supportsLongVideosButRejectsNonTimeLabelsAndOverflow() {
        assertEquals(3_665_000L, display(video("1:01:05"), 0L, 0L))
        for (label in listOf("全13话", "正片", "-1:00", "00:60", "1:60:00", "9223372036854775807:00")) {
            assertEquals(label, 5_000L, display(video(label), 5_000L, 4_990L))
        }
    }

    private fun display(video: VideoItem, declared: Long, media: Long, preview: Boolean = false) =
        playbackDisplayDurationMs(video, declared, media, preview)

    private fun video(duration: String, seconds: Long = 0L) = VideoItem(
        id = "duration-test", title = "test", subtitle = "", description = "",
        duration = duration, category = "", views = "", accentStart = 0L, accentEnd = 0L,
        videoUrl = "", durationSeconds = seconds,
    )
}
