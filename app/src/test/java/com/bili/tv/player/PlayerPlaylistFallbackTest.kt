package com.bili.tv.player

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for Sol Review P2: when the single archive resolve (detail enrichment + part
 * playlist from one /x/web-interface/view request) FAILED, the resolved collection collapsed to
 * the single fallback entry; the playlist loader then reused that collapsed collection for UGC
 * instead of retrying, permanently hiding the 分P list. The loader now only reuses the resolved
 * collection when [needsPlayerPlaylistAfterReady] confirms a successful single-request archive
 * resolve ([archivePlaylistResolved]) — otherwise it retries [BiliApiClient.playerPlaylist] once
 * playback is established, and the success path never issues a duplicate request.
 */
class PlayerPlaylistFallbackTest {

    @Test
    fun `ugc with failed archive resolve retries playlist after playback ready`() {
        // archivePlaylistResolved = false: resolveArchive failed (network error, empty payload,
        // ...), so the resolved collection is the single fallback entry. The loader must fall
        // back to playerPlaylist once playback is established, or the 分P list stays hidden.
        assertTrue(
            "failed archive resolve must trigger a playerPlaylist fallback for UGC",
            needsPlayerPlaylistAfterReady(isUgc = true, archivePlaylistResolved = false),
        )
    }

    @Test
    fun `ugc with successful archive resolve reuses resolved playlist without a second request`() {
        // archivePlaylistResolved = true: the single archive resolve produced the part
        // collection, so the success path must NOT issue a duplicate playerPlaylist request.
        assertFalse(
            "successful archive resolve must reuse the resolved playlist (no duplicate request)",
            needsPlayerPlaylistAfterReady(isUgc = true, archivePlaylistResolved = true),
        )
    }

    @Test
    fun `pgc always uses the dedicated playlist lookup`() {
        // PGC never resolves as archive; its part list always comes from playerPlaylist.
        assertTrue(
            "PGC must always run the dedicated playerPlaylist lookup",
            needsPlayerPlaylistAfterReady(isUgc = false, archivePlaylistResolved = false),
        )
        assertTrue(
            "the archive-resolved flag is irrelevant for non-UGC entries",
            needsPlayerPlaylistAfterReady(isUgc = false, archivePlaylistResolved = true),
        )
    }

    @Test
    fun `direct url and bvid-less entries always use the dedicated playlist lookup`() {
        // Direct-URL and genuinely bvid-less entries never resolve as archive either, so they
        // keep the dedicated playerPlaylist lookup exactly as before.
        assertTrue(
            "non-archive entries must always run the dedicated playerPlaylist lookup",
            needsPlayerPlaylistAfterReady(isUgc = false, archivePlaylistResolved = false),
        )
        assertTrue(
            "non-archive entries retry even when the flag is set",
            needsPlayerPlaylistAfterReady(isUgc = false, archivePlaylistResolved = true),
        )
    }

    // ---- Sol Review P2 follow-up: failed archive resolve + later resume part ----

    @Test
    fun `failed archive resolve with later resume part fetches fallback playlist before source`() {
        // archiveResolveFailed = true: the single resolveArchive request failed, so the part
        // collection is empty at selection time. A feed entry carries only the FIRST part's cid,
        // so a remote resume pointing at part 2 would otherwise be lost and playback would start
        // at part 1; the fallback playlist must be fetched BEFORE the first source/part selection.
        assertTrue(
            "failed archive resolve with a later resume part must fetch the fallback playlist before the source",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = true,
                resumeCid = 200L,
                requestedCid = 100L,
                partPinned = false,
            ),
        )
    }

    @Test
    fun `fallback playlist selected before source starts the resumed later part`() {
        // The full regression: archive resolve failed (playlist empty), resume points at part 2,
        // the fallback playerPlaylist lookup succeeds with the full 分P list — the selection that
        // feeds the source must be the resumed part, never the original/first part.
        val feed = video(id = "BV1fb", bvid = "BV1fb", cid = 100L, title = "feed 条目")
        val fallback = listOf(
            video(id = "BV1fb-p1", bvid = "BV1fb", cid = 100L, title = "分P 1"),
            video(id = "BV1fb-p2", bvid = "BV1fb", cid = 200L, title = "分P 2"),
            video(id = "BV1fb-p3", bvid = "BV1fb", cid = 300L, title = "分P 3"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 100L,
            detailed = feed,
            playlist = fallback,
            resumeCid = 200L,
            partPinned = false,
        )

        assertEquals("the resumed later part must win over the feed's first-part cid", 200L, selected.cid)
        assertEquals("分P 2", selected.title)
    }

    @Test
    fun `explicit part pin never triggers a pre-source fallback fetch`() {
        // Pinned parts (history/explicit) always resolve their exact cid without a playlist: the
        // requested cid rides on the merged entry, so the fallback fetch would be unnecessary.
        assertFalse(
            "pinned part equal to the resume must not fetch the fallback playlist",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = true,
                resumeCid = 200L,
                requestedCid = 200L,
                partPinned = true,
            ),
        )
        assertFalse(
            "pinned part keeps priority over a later resume without a fallback fetch",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = true,
                resumeCid = 200L,
                requestedCid = 100L,
                partPinned = true,
            ),
        )
    }

    @Test
    fun `pinned part without a cid fetches fallback playlist when resume points at a later part`() {
        // A pinned entry carrying no cid cannot ride the resume without the playlist, so the
        // fallback fetch still runs and the resume part is selected.
        assertTrue(
            "a pinned entry without a cid needs the playlist to honor a later resume",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = true,
                resumeCid = 200L,
                requestedCid = 0L,
                partPinned = true,
            ),
        )
    }

    @Test
    fun `no resume cid never triggers a pre-source fallback fetch`() {
        assertFalse(
            "without a resume there is no part to rescue, so no fallback fetch",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = true,
                resumeCid = 0L,
                requestedCid = 100L,
                partPinned = false,
            ),
        )
    }

    @Test
    fun `successful archive resolve never triggers a pre-source fallback fetch`() {
        // The single-request success path must stay untouched: the resolved collection already
        // carries the playlist, so no extra playerPlaylist request before the source.
        assertFalse(
            "successful archive resolve must not issue an extra fallback request",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = false,
                resumeCid = 200L,
                requestedCid = 100L,
                partPinned = false,
            ),
        )
    }

    @Test
    fun `non archive entries never use a pre-source fallback fetch`() {
        // PGC / direct-URL / bvid-less entries never attempt resolveArchive, so archiveResolveFailed
        // is false at the call site and their existing after-ready playlist path is preserved.
        assertFalse(
            "non-archive entries must keep their existing playlist path",
            needsFallbackPlaylistBeforeSource(
                archiveResolveFailed = false,
                resumeCid = 200L,
                requestedCid = 100L,
                partPinned = false,
            ),
        )
    }

    @Test
    fun `fallback playlist fetched during resolve is not fetched again after ready`() {
        // The pre-source fallback fetch must not be duplicated by the after-ready loader.
        assertFalse(
            "an already-fetched fallback playlist must skip the after-ready lookup",
            needsPlayerPlaylistAfterReady(
                isUgc = true,
                archivePlaylistResolved = false,
                fallbackPlaylistFetched = true,
            ),
        )
        assertTrue(
            "a failed archive resolve without a pre-source fallback still retries after ready",
            needsPlayerPlaylistAfterReady(
                isUgc = true,
                archivePlaylistResolved = false,
                fallbackPlaylistFetched = false,
            ),
        )
    }

    private fun video(
        id: String = "BV1test",
        bvid: String = "BV1test",
        cid: Long = 0L,
        title: String = "视频",
        progressSeconds: Long = 0L,
        durationSeconds: Long = 0L,
        watchedAt: Long = 0L,
        historyKey: String = "",
        videoUrl: String = "",
        aid: Long = 0L,
        seasonId: Long = 0L,
        isPgc: Boolean = false,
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
        videoUrl = videoUrl,
        bvid = bvid,
        cid = cid,
        epId = epId,
        seasonId = seasonId,
        isPgc = isPgc,
        aid = aid,
        progressSeconds = progressSeconds,
        durationSeconds = durationSeconds,
        watchedAt = watchedAt,
        historyKey = historyKey,
    )
}
