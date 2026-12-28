package com.bili.tv.player

import androidx.media3.common.ParserException
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.VideoCodec
import org.junit.Assert.*
import org.junit.Test
import java.io.EOFException
import java.net.ProtocolException
import java.net.UnknownHostException

class PlaybackRecoveryPolicyTest {
    @Test fun liveBudgetSurvivesReadyAndSourceReplacementUntilManualRetry() {
        val budget = LiveWindowRecoveryBudget()
        assertEquals(LiveWindowRecoveryAction.CATCH_UP, budget.next())
        assertEquals(LiveWindowRecoveryAction.REFRESH, budget.next())
        repeat(20) { assertEquals(LiveWindowRecoveryAction.STOP, budget.next()) }
        budget.reset()
        assertEquals(LiveWindowRecoveryAction.CATCH_UP, budget.next())
    }

    @Test fun onDemandBudgetRetainsCdnsAcrossSourceReplacementAndResetsAfterRecovery() {
        val budget = OnDemandRecoveryBudget()
        budget.recordDashFailure(567)
        budget.recordDashFailure(null)
        assertEquals(567, budget.dashHttpFailure)
        assertTrue(budget.claimExpiredRefresh())
        assertFalse(budget.claimExpiredRefresh())
        assertTrue(budget.claimCompatibilityReroute())
        assertFalse(budget.claimCompatibilityReroute())
        budget.recordMalformedMedia()
        assertTrue(budget.malformedMedia)
        budget.reset()
        assertNull(budget.dashHttpFailure)
        assertFalse(budget.malformedMedia)
        assertTrue(budget.claimExpiredRefresh())
        assertTrue(budget.claimCompatibilityReroute())
    }

    @Test fun malformedDashSegmentTriesCompatibilityWhileDnsDoesNot() {
        val dash = source(VideoCodec.AVC).copy(audioUrl = "https://fixture.example/audio")
        val malformed = ParserException.createForMalformedContainer("Invalid NAL length", EOFException("unexpected end of stream"))
        assertTrue(isTruncatedOrMalformedPlayback(malformed))
        assertTrue(shouldTryCompatibilityPlayback(malformed, dash))
        assertFalse(shouldTryCompatibilityPlayback(malformed, source(VideoCodec.AVC)))
        assertTrue(compatibilityPlaybackFailureHint(malformed).contains("视频数据不完整"))
        assertTrue(shouldTryCompatibilityPlayback(ProtocolException("unexpected end of stream"), dash))
        assertFalse(isTruncatedOrMalformedPlayback(UnknownHostException("fixture")))
        assertFalse(shouldTryCompatibilityPlayback(UnknownHostException("fixture"), dash))
        assertFalse(isTruncatedOrMalformedPlayback(java.util.concurrent.TimeoutException("fixture")))
        assertFalse(shouldTryCompatibilityPlayback(java.util.concurrent.TimeoutException("fixture"), dash))
    }

    @Test fun compositionCancellationIsNotReportedAsAResolveFailure() {
        assertFalse(shouldReportResolveFailure(java.util.concurrent.CancellationException("left the composition")))
        assertTrue(shouldReportResolveFailure(IllegalStateException("network failure")))
    }

    private fun source(codec: VideoCodec, id: Int = 80) = BiliApiClient.PlaybackSource(
        url = "https://fixture.example/video", quality = BiliApiClient.PlaybackQuality(id, "q$id"),
        availableQualities = listOf(80, 64, 32).map { BiliApiClient.PlaybackQuality(it, "q$it") }, videoCodec = codec)

    @Test fun hevcFailureTriesSameQualityAvcThenOneLowerAndStops() {
        val budget = DecoderRecoveryBudget()
        assertEquals(DecoderRecoveryRequest(source(VideoCodec.HEVC).quality, VideoCodec.AVC), budget.next(source(VideoCodec.HEVC)))
        assertEquals(64, budget.next(source(VideoCodec.AVC))?.quality?.id)
        assertNull(budget.next(source(VideoCodec.AVC, 64)))
    }

    @Test fun avcFailureIsBoundedEvenWhenMoreLowerQualitiesExist() {
        val budget = DecoderRecoveryBudget()
        assertEquals(64, budget.next(source(VideoCodec.AVC))?.quality?.id)
        assertEquals(32, budget.next(source(VideoCodec.AVC, 64))?.quality?.id)
        assertNull(budget.next(source(VideoCodec.AVC, 32)))
    }

    @Test fun unavailableFallbackCannotRebuildTheSameFailingFormatAndQuality() {
        assertFalse(decoderRecoveryChangesFormat(source(VideoCodec.AVC), source(VideoCodec.AVC)))
        assertFalse(decoderRecoveryChangesFormat(source(VideoCodec.HEVC), source(VideoCodec.HEVC)))
        assertTrue(decoderRecoveryChangesFormat(source(VideoCodec.HEVC), source(VideoCodec.AVC)))
        assertTrue(decoderRecoveryChangesFormat(source(VideoCodec.AUTO), source(VideoCodec.AUTO, 64)))
        val budget = DecoderRecoveryBudget()
        assertTrue(budget.claimAudio()); assertFalse(budget.claimAudio())
        budget.reset(); assertTrue(budget.claimAudio())
    }

    @Test fun failedDecoderGetsOneAlternativeWithoutRefillingTheFormatBudget() {
        val budget = DecoderRecoveryBudget()
        val current = source(VideoCodec.HEVC)
        assertEquals(DecoderRecoveryRequest(current.quality, VideoCodec.HEVC, true), budget.next(current, true))
        assertEquals(DecoderRecoveryRequest(current.quality, VideoCodec.AVC), budget.next(current, true))
        assertEquals(64, budget.next(source(VideoCodec.AVC), true)?.quality?.id)
        assertNull(budget.next(source(VideoCodec.AVC, 64), true))
        budget.reset()
        assertTrue(budget.next(current, true)!!.allowSameFormat)
    }

    @Test fun multiplexedLiveSourceGoesDirectlyToLowerQualityAndRuntimeRecoveryIsTargetWide() {
        val budget = DecoderRecoveryBudget()
        assertEquals(64, budget.next(source(VideoCodec.AUTO))!!.quality.id)
        assertEquals(32, budget.next(source(VideoCodec.AUTO, 64))!!.quality.id)
        assertNull(budget.next(source(VideoCodec.AUTO, 32)))
        assertTrue(budget.claimRuntime())
        repeat(5) { assertFalse(budget.claimRuntime()) }
        budget.reset()
        assertTrue(budget.claimRuntime())
    }

}
