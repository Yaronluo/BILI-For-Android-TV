package com.bili.tv.player

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Focused regression tests for the approved Android TV last-5-seconds autoplay-next capsule:
 * the display-only title fallback ([nextUpTitle]) and the countdown ceil / visibility semantics
 * ([nextUpCountdownSeconds]) that drive [NextUpPresentation] — all testable without Compose.
 */
class NextUpPresentationTest {

    // ---- title ----

    @Test
    fun `blank title falls back to the generic next video label`() {
        assertEquals("下一个视频", nextUpTitle(video(title = "  ")))
        assertEquals("下一个视频", nextUpTitle(video(title = "")))
    }

    @Test
    fun `title is trimmed only for display and stored pgc part titles are retained`() {
        assertEquals("第12话 归途", nextUpTitle(video(title = "  第12话 归途  ")))
        // No guessed episode/P numbering may be appended to the stored title.
        assertEquals("P2 主线", nextUpTitle(video(title = "P2 主线")))
    }

    // ---- countdown ceil ----

    @Test
    fun `countdown uses ceil seconds`() {
        assertEquals(5, nextUpCountdownSeconds(remainingMs = 5_000L, playing = true, durationMs = 60_000L))
        assertEquals(5, nextUpCountdownSeconds(remainingMs = 4_001L, playing = true, durationMs = 60_000L))
        assertEquals(2, nextUpCountdownSeconds(remainingMs = 1_001L, playing = true, durationMs = 60_000L))
        assertEquals(1, nextUpCountdownSeconds(remainingMs = 1_000L, playing = true, durationMs = 60_000L))
        assertEquals(1, nextUpCountdownSeconds(remainingMs = 1L, playing = true, durationMs = 60_000L))
    }

    // ---- countdown null conditions (visibility semantics preserved) ----

    @Test
    fun `countdown is hidden when paused`() {
        assertNull(nextUpCountdownSeconds(remainingMs = 3_000L, playing = false, durationMs = 60_000L))
    }

    @Test
    fun `countdown is hidden without a valid duration`() {
        assertNull(nextUpCountdownSeconds(remainingMs = 3_000L, playing = true, durationMs = 0L))
        assertNull(nextUpCountdownSeconds(remainingMs = 3_000L, playing = true, durationMs = -1L))
    }

    @Test
    fun `countdown is hidden outside the last five seconds`() {
        assertNull(nextUpCountdownSeconds(remainingMs = 0L, playing = true, durationMs = 60_000L))
        assertNull(nextUpCountdownSeconds(remainingMs = -100L, playing = true, durationMs = 60_000L))
        assertNull(nextUpCountdownSeconds(remainingMs = 5_001L, playing = true, durationMs = 60_000L))
        assertNull(nextUpCountdownSeconds(remainingMs = 60_000L, playing = true, durationMs = 60_000L))
    }

    private fun video(
        id: String = "BV1test",
        bvid: String = "BV1test",
        aid: Long = 0L,
        cid: Long = 0L,
        title: String = "视频",
        isPgc: Boolean = false,
        seasonId: Long = 0L,
        epId: Long = 0L,
    ) = VideoItem(
        id = id,
        title = title,
        subtitle = "",
        description = "",
        duration = "00:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        coverUrl = "",
        bvid = bvid,
        aid = aid,
        cid = cid,
        epId = epId,
        seasonId = seasonId,
        isPgc = isPgc,
    )
}
