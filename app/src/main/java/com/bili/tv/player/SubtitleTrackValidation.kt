package com.bili.tv.player

import com.bili.tv.data.BiliApiClient.SubtitleTrack
import com.bili.tv.data.BiliApiClient.SubtitleCue
import com.bili.tv.data.SubtitleContentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class ValidatedSubtitleTrack(val track: SubtitleTrack, val cues: List<SubtitleCue>?)

/** Only confirmed unusable content is hidden. Temporary request failures remain selectable. */
internal suspend fun validateSubtitleTracks(
    tracks: List<SubtitleTrack>,
    load: suspend (SubtitleTrack) -> List<SubtitleCue>,
): List<ValidatedSubtitleTrack> = coroutineScope {
    val permits = Semaphore(2)
    tracks.map { track ->
        async {
            permits.withPermit {
                try {
                    load(track).takeIf { it.isNotEmpty() }?.let { ValidatedSubtitleTrack(track, it) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: SubtitleContentException) {
                    null
                } catch (_: Exception) {
                    ValidatedSubtitleTrack(track, null)
                }
            }
        }
    }.awaitAll().filterNotNull()
}
