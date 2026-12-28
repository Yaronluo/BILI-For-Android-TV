package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import org.junit.Assert.*
import org.junit.Test

class PlaybackNetworkRecoveryTest {
    private val video = "https://cdn.example/video?token=1"
    private val audio = "https://cdn.example/audio?token=1"
    private val videoBackup = "https://cdn.example/video?token=2"
    private val audioBackup = "https://cdn.example/audio?token=2"
    private fun source() = BiliApiClient.PlaybackSource(
        url = video, audioUrl = audio,
        videoBackupUrls = listOf(video, videoBackup),
        audioBackupUrls = listOf(audio, audioBackup),
        quality = BiliApiClient.PlaybackQuality(80, "1080P"),
        availableQualities = emptyList(),
    )

    @Test fun audioFailureKeepsHealthyVideoEvenOnTheSameHost() {
        val recovered = requireNotNull(source().backupAfterFailure(setOf(audio), emptySet()))
        assertEquals(video, recovered.url)
        assertEquals(source().videoBackupUrls, recovered.videoBackupUrls)
        assertEquals(audioBackup, recovered.audioUrl)
        assertTrue(recovered.audioBackupUrls.isEmpty())
    }

    @Test fun videoFailureKeepsHealthyAudioAndSkipsOnlyPreviouslyFailedRequests() {
        val recovered = requireNotNull(source().backupAfterFailure(setOf(video), setOf(audioBackup)))
        assertEquals(videoBackup, recovered.url)
        assertEquals(audio, recovered.audioUrl)
        assertEquals(source().audioBackupUrls, recovered.audioBackupUrls)
    }

    @Test fun httpRejectionPrefersABackupOnADifferentCdnHost() {
        val initial = source().copy(
            videoBackupUrls = listOf(videoBackup, "https://other.example/video?token=3"),
        )
        val recovered = requireNotNull(
            initial.backupAfterFailure(
                failedNow = setOf(video),
                previouslyFailed = emptySet(),
                preferDifferentHost = true,
            ),
        )
        assertEquals("https://other.example/video?token=3", recovered.url)
        assertEquals(audio, recovered.audioUrl)
    }

    @Test fun neverSwitchesToASourceStillContainingAFailedTrack() {
        val noAudioBackup = source().copy(audioBackupUrls = emptyList())
        assertNull(noAudioBackup.backupAfterFailure(setOf(video, audio), emptySet()))
        assertNull(noAudioBackup.backupAfterFailure(setOf(audio), emptySet()))
        assertNull(source().backupAfterFailure(setOf(video), setOf(videoBackup)))
    }

    @Test fun unknownFailureRefreshesWithoutGuessingTheFailedTrack() {
        assertNull(source().backupAfterFailure(emptySet(), emptySet()))
        assertNull(source().backupAfterFailure(setOf("https://other.example/segment"), emptySet()))
    }

    @Test fun refreshedSignedUrlsOnTheSameHostRemainUsable() {
        val refreshed = source().copy(url = videoBackup, audioUrl = audioBackup)
            .avoidingFailedPlaybackUrls(setOf(video, audio))
        assertEquals(videoBackup, refreshed.url)
        assertEquals(audioBackup, refreshed.audioUrl)
    }

    @Test fun allFailedCandidatesRemainAvailableForAnExplicitFreshAttempt() {
        val candidates = preferHealthyPlaybackUrls(video, listOf(videoBackup), setOf(video, videoBackup))
        assertEquals(video, candidates.primary)
        assertEquals(listOf(videoBackup), candidates.backups)
    }

    private fun liveSource(): BiliApiClient.PlaybackSource {
        val hls = BiliApiClient.PlaybackQuality(400, "蓝光")
        val flv = BiliApiClient.PlaybackQuality(250, "超清")
        return BiliApiClient.PlaybackSource(
            url = "https://cdn.example/live.m3u8", videoMimeType = "application/x-mpegURL",
            videoBackupUrls = listOf("https://cdn.example/backup.m3u8", "https://cdn.example/live.flv"),
            quality = hls, availableQualities = listOf(hls, flv),
            videoRoutes = listOf(
                BiliApiClient.PlaybackVideoRoute("https://cdn.example/live.m3u8", "application/x-mpegURL", hls),
                BiliApiClient.PlaybackVideoRoute("https://cdn.example/backup.m3u8", "application/x-mpegURL", hls),
                BiliApiClient.PlaybackVideoRoute("https://cdn.example/live.flv", "video/x-flv", flv)),
        )
    }

    @Test fun liveProtocolFallbackCarriesItsActualMimeAndQuality() {
        val initial = liveSource()
        val hlsBackup = requireNotNull(initial.backupAfterFailure(setOf(initial.url), emptySet()))
        assertEquals("application/x-mpegURL", hlsBackup.videoMimeType)
        assertEquals(400, hlsBackup.quality.id)
        val flvBackup = requireNotNull(hlsBackup.backupAfterFailure(setOf(hlsBackup.url), setOf(initial.url)))
        assertEquals("https://cdn.example/live.flv", flvBackup.url)
        assertEquals("video/x-flv", flvBackup.videoMimeType)
        assertEquals(250, flvBackup.quality.id)
        assertNull(flvBackup.audioUrl)
        assertNull(flvBackup.backupAfterFailure(setOf(flvBackup.url), setOf(initial.url, hlsBackup.url)))
    }

    @Test fun refreshedLiveSourceUsesMatchingMetadataWhenAvoidingFailedUrls() {
        val refreshed = liveSource().avoidingFailedPlaybackUrls(
            setOf("https://cdn.example/live.m3u8", "https://cdn.example/backup.m3u8"))
        assertEquals("https://cdn.example/live.flv", refreshed.url)
        assertEquals("video/x-flv", refreshed.videoMimeType)
        assertEquals(250, refreshed.quality.id)
        assertTrue(refreshed.videoBackupUrls.isEmpty())
    }
}
