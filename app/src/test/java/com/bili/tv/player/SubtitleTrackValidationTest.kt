package com.bili.tv.player

import com.bili.tv.data.BiliApiClient.SubtitleTrack
import com.bili.tv.data.BiliApiClient.SubtitleCue
import com.bili.tv.data.SubtitleContentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SubtitleTrackValidationTest {
    private fun track(id: String) = SubtitleTrack(id, "zh", id, "https://example.com/$id")

    @Test fun `only usable and temporarily failed tracks survive in original order`() = runBlocking {
        val cues = listOf(SubtitleCue(0, 1000, "text"))
        val verified = validateSubtitleTracks((1..4).map { track(it.toString()) }) {
            when (it.id) {
                "1" -> cues
                "2" -> emptyList()
                "3" -> throw SubtitleContentException("invalid body")
                else -> throw IOException("temporary")
            }
        }
        assertEquals(listOf("1", "4"), verified.map { it.track.id })
        assertSame(cues, verified[0].cues)
        assertNull(verified[1].cues)
    }

    @Test fun `all confirmed invalid tracks hide the subtitle entry`() = runBlocking {
        assertTrue(validateSubtitleTracks(listOf(track("1"), track("2"))) { emptyList() }.isEmpty())
    }

    @Test fun `validation is bounded and cancellation propagates`() = runBlocking {
        var active = 0
        var peak = 0
        validateSubtitleTracks((1..6).map { track(it.toString()) }) {
            active++; peak = maxOf(peak, active)
            delay(10)
            active--
            listOf(SubtitleCue(0, 1000, "text"))
        }
        assertEquals(2, peak)
        assertTrue(runCatching {
            validateSubtitleTracks(listOf(track("1"))) { throw CancellationException("cancel") }
        }.exceptionOrNull() is CancellationException)
    }
}
