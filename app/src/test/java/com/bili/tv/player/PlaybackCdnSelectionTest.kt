package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.playbackMediaCdnTier
import com.bili.tv.data.prioritizePlaybackUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCdnSelectionTest {
    @Test
    fun `prioritizePlaybackUrls puts official upos before third-party and pcdn edge nodes`() {
        val edge = "https://b.edge.mountaintoys.cn:4483/audio.m4s?deadline=100"
        val mcdn = "https://xy123.mcdn.bilivideo.cn:8082/audio.m4s?os=mcdn&deadline=100"
        val szbdyd = "https://node1.szbdyd.com:443/audio.m4s?deadline=100"
        val akamai = "https://upos-hz-mirrorakam.akamaized.net/audio.m4s?deadline=100"
        val uposCos = "https://upos-sz-mirrorcos.bilivideo.com/audio.m4s?os=upos&deadline=100"
        val uposAli = "https://cn-sh-fx-01-02.bilivideo.com/audio.m4s?deadline=100"

        val ordered = prioritizePlaybackUrls(listOf(edge, mcdn, akamai, szbdyd, uposCos, uposAli))

        assertEquals(listOf(uposCos, uposAli, akamai, edge, mcdn, szbdyd), ordered)
        assertEquals(0, playbackMediaCdnTier(uposCos))
        assertEquals(0, playbackMediaCdnTier(uposAli))
        assertEquals(1, playbackMediaCdnTier(akamai))
        assertEquals(2, playbackMediaCdnTier(edge))
        assertEquals(2, playbackMediaCdnTier(mcdn))
        assertEquals(2, playbackMediaCdnTier(szbdyd))
    }

    @Test
    fun `os=mcdn or non-standard port on bilivideo is deprioritized as pcdn`() {
        val mcdnQuery = "https://upos-sz-mirrorcos.bilivideo.com/v.m4s?os=mcdn"
        val highPort = "https://cn-hb-01.bilivideo.cn:4483/v.m4s"
        val standardUpos = "https://upos-sz-mirrorhw.bilivideo.com/v.m4s?os=upos"

        val ordered = prioritizePlaybackUrls(listOf(mcdnQuery, highPort, standardUpos))

        assertEquals(listOf(standardUpos, mcdnQuery, highPort), ordered)
        assertEquals(2, playbackMediaCdnTier(mcdnQuery))
        assertEquals(2, playbackMediaCdnTier(highPort))
    }

    @Test
    fun `backupAfterFailure skips another edge node when a healthy upos backup exists`() {
        val failedEdge = "https://a.edge.mountaintoys.cn:4483/a.m4s"
        val secondEdge = "https://b.edge.mountaintoys.cn:4483/a.m4s"
        val uposBackup = "https://upos-sz-mirrorcos.bilivideo.com/a.m4s"
        val source = BiliApiClient.PlaybackSource(
            url = "https://upos-sz-mirrorhw.bilivideo.com/v.m4s",
            audioUrl = failedEdge,
            audioBackupUrls = listOf(secondEdge, uposBackup),
            quality = BiliApiClient.PlaybackQuality(120, "4K"),
            availableQualities = emptyList(),
        )

        val recovered = requireNotNull(
            source.backupAfterFailure(
                failedNow = setOf(failedEdge),
                previouslyFailed = emptySet(),
                preferDifferentHost = true,
            ),
        )

        assertEquals(uposBackup, recovered.audioUrl)
        assertEquals(listOf(secondEdge), recovered.audioBackupUrls)
        assertEquals("edge", playbackCdnFamily("https://node.szbdyd.com/a.m4s"))
        assertTrue(playbackMediaCdnTier("http://127.0.0.1:18080/test.m4s") == 1)
    }
}
