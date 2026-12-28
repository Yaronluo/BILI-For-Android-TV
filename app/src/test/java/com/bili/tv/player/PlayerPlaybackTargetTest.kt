package com.bili.tv.player

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Regression tests for the history-entry part-selection bug: the archive detail endpoint only
 * reports the FIRST part's cid, so enriching a history entry used to silently rewind playback to
 * part 1 — even when the user tapped part 3 and the resume lookup was unavailable or timed out.
 *
 * The fix introduces an explicit [partPinned] signal: only true history entries (recorded watch
 * time / progress / history key) and user-explicit part selections pin the requested cid. Plain
 * feed/popular/dynamic entries also carry the first part's cid, but that must NOT veto a remote
 * resume that points at a later part.
 */
class PlayerPlaybackTargetTest {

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
        coverUrl: String = "",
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
        coverUrl = coverUrl,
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

    // ---- mergePlaybackEnrichment ----

    @Test
    fun mergeKeepsOriginalPartCidWhenHistoryCarriedOne() {
        val history = video(
            cid = 300L,
            progressSeconds = 120L,
            durationSeconds = 900L,
            watchedAt = 99L,
            historyKey = "archive",
        )
        // The view API reports only the first part's cid (100) — this must NOT win.
        val enriched = video(cid = 100L, title = "分P 1")

        val merged = mergePlaybackEnrichment(history, enriched)

        assertEquals("enrichment must not overwrite the requested part's cid", 300L, merged.cid)
        assertEquals("enriched metadata is still applied", "分P 1", merged.title)
        assertEquals("history progress survives", 120L, merged.progressSeconds)
        assertEquals("history duration survives", 900L, merged.durationSeconds)
        assertEquals("history watch time survives", 99L, merged.watchedAt)
        assertEquals("history key survives", "archive", merged.historyKey)
    }

    @Test
    fun mergeKeepsEnrichedCidWhenOriginalHadNone() {
        val feed = video(cid = 0L)
        val enriched = video(cid = 100L)

        val merged = mergePlaybackEnrichment(feed, enriched)

        assertEquals("feed entries without a cid adopt the detail default", 100L, merged.cid)
    }

    @Test
    fun mergeKeepsSelectedEpisodeCoverForImmediateHistory() {
        val episode = video(
            id = "ss1173-ep-13",
            epId = 13L,
            seasonId = 1173L,
            isPgc = true,
            coverUrl = "https://i0.hdslb.com/episode-13.jpg",
        )
        val seasonDetail = video(
            id = "ss1173",
            epId = 13L,
            seasonId = 1173L,
            isPgc = true,
            coverUrl = "https://i0.hdslb.com/season.jpg",
        )

        val merged = mergePlaybackEnrichment(episode, seasonDetail)

        assertEquals(
            "the checkpoint must retain the episode landscape cover instead of the season poster",
            episode.coverUrl,
            merged.coverUrl,
        )
    }

    @Test
    fun mergeUsesEnrichedCoverWhenOriginalHasNone() {
        val enriched = video(coverUrl = "https://i0.hdslb.com/enriched.jpg")

        assertEquals(enriched.coverUrl, mergePlaybackEnrichment(video(), enriched).coverUrl)
    }

    @Test
    fun mergeFallsBackToOriginalWhenEnrichmentMissing() {
        val history = video(cid = 300L, title = "历史分P 3")

        val merged = mergePlaybackEnrichment(history, null)

        assertEquals("detail failure must keep the original entry playable", 300L, merged.cid)
        assertEquals("历史分P 3", merged.title)
    }

    // ---- selectPlaybackPart ----

    @Test
    fun selectKeepsHistoryFieldsWhenRequestedPartMatched() {
        // History entry pinned part 3 with its own recorded state (the P1 regression).
        val requested = video(
            cid = 300L,
            progressSeconds = 120L,
            durationSeconds = 900L,
            watchedAt = 99L,
            historyKey = "archive",
        )
        // Playlist entries are freshly fetched: part identity only, no history fields.
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
            video(cid = 300L, title = "分P 3", durationSeconds = 300L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 300L,
            detailed = requested,
            playlist = playlist,
            resumeCid = 0L, // remote resume unavailable or timed out
            partPinned = true, // history entry pinned the exact watched part
        )

        assertEquals("part identity (cid) comes from the playlist match", 300L, selected.cid)
        assertEquals("part title comes from the playlist match", "分P 3", selected.title)
        assertEquals("history progress survives the part switch", 120L, selected.progressSeconds)
        assertEquals("history duration survives the part switch", 900L, selected.durationSeconds)
        assertEquals("history watch time survives the part switch", 99L, selected.watchedAt)
        assertEquals("history key survives the part switch", "archive", selected.historyKey)
    }

    @Test
    fun selectResumePartKeepsItsOwnDurationAndProgress() {
        // The context describes part 1 (cid 100) while resume picks part 2 (cid 200): part 2
        // keeps its own duration and part 1's progress never becomes part 2's start position
        // (the remote resume position is applied separately, only when cids match).
        val detailed = video(
            cid = 100L,
            progressSeconds = 60L,
            durationSeconds = 700L,
            watchedAt = 11L,
            historyKey = "k",
        )
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
            video(cid = 300L, title = "分P 3", durationSeconds = 300L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 0L,
            detailed = detailed,
            playlist = playlist,
            resumeCid = 200L,
            partPinned = true,
        )

        assertEquals("resume picks the part from the playlist", 200L, selected.cid)
        assertEquals("分P 2", selected.title)
        assertEquals("part 2 keeps its own duration", 200L, selected.durationSeconds)
        assertEquals("part 1 progress never rides along to part 2", 0L, selected.progressSeconds)
        assertEquals("part 1 watch time never rides along to part 2", 0L, selected.watchedAt)
        assertEquals("part 1 history key never rides along to part 2", "", selected.historyKey)
    }

    @Test
    fun selectKeepsHistoryFieldsWhenFallingBackToFirstPart() {
        val detailed = video(
            cid = 100L,
            progressSeconds = 60L,
            durationSeconds = 700L,
            watchedAt = 11L,
            historyKey = "k",
        )
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 0L,
            detailed = detailed,
            playlist = playlist,
            resumeCid = 0L,
            partPinned = true,
        )

        assertEquals("no cid and no resume: first playlist part", 100L, selected.cid)
        assertEquals("分P 1", selected.title)
        assertEquals("context progress rides along with the first part", 60L, selected.progressSeconds)
        assertEquals("context duration rides along with the first part", 700L, selected.durationSeconds)
        assertEquals("context watch time rides along with the first part", 11L, selected.watchedAt)
        assertEquals("context history key rides along with the first part", "k", selected.historyKey)
    }

    @Test
    fun withPlaybackContextKeepsPartDurationWhenContextDescribesAnotherPart() {
        // A feed entry carries the FIRST part's cid/duration while resume points at part 2:
        // part 2 must keep its own duration instead of adopting part 1's, and part 1's local
        // history state must never leak onto part 2.
        val part = video(cid = 200L, title = "分P 2", durationSeconds = 200L)
        val context = video(
            cid = 100L,
            title = "feed part1",
            progressSeconds = 120L,
            durationSeconds = 900L,
            watchedAt = 99L,
            historyKey = "archive",
        )

        val merged = withPlaybackContext(part, context)

        assertEquals("part cid is kept", 200L, merged.cid)
        assertEquals("part title is kept", "分P 2", merged.title)
        assertEquals("part 2 keeps its own duration", 200L, merged.durationSeconds)
        assertEquals("part 1 progress never leaks onto part 2", 0L, merged.progressSeconds)
        assertEquals("part 1 watch time never leaks onto part 2", 0L, merged.watchedAt)
        assertEquals("part 1 history key never leaks onto part 2", "", merged.historyKey)
    }

    @Test
    fun withPlaybackContextKeepsHistoryFieldsWhenSameCidLocked() {
        // History entry pinned part 3: the playlist match has the same cid, so the recorded
        // progress/duration/watch-time/history-key must ride along (the original regression).
        val part = video(cid = 300L, title = "分P 3", durationSeconds = 300L)
        val context = video(
            cid = 300L,
            title = "历史分P 3",
            progressSeconds = 120L,
            durationSeconds = 900L,
            watchedAt = 99L,
            historyKey = "archive",
        )

        val merged = withPlaybackContext(part, context)

        assertEquals("part identity is kept", 300L, merged.cid)
        assertEquals("history progress survives the same-cid lock", 120L, merged.progressSeconds)
        assertEquals("history duration survives the same-cid lock", 900L, merged.durationSeconds)
        assertEquals("history watch time survives the same-cid lock", 99L, merged.watchedAt)
        assertEquals("history key survives the same-cid lock", "archive", merged.historyKey)
    }

    @Test
    fun withPlaybackContextAdoptsContextDurationWhenPartHasNone() {
        // A part without a usable duration still adopts the context default (better than
        // nothing), even when the context describes another part.
        val part = video(cid = 200L, title = "分P 2", durationSeconds = 0L)
        val context = video(cid = 100L, durationSeconds = 900L, progressSeconds = 120L)

        val merged = withPlaybackContext(part, context)

        assertEquals("part without duration adopts the context duration", 900L, merged.durationSeconds)
        assertEquals("cross-part progress still never leaks", 0L, merged.progressSeconds)
    }

    @Test
    fun withPlaybackContextKeepsPartFieldsWhenContextHasNone() {
        val part = video(cid = 300L, title = "分P 3", durationSeconds = 300L, progressSeconds = 5L)
        val context = video(cid = 300L) // no history fields recorded

        val merged = withPlaybackContext(part, context)

        assertEquals("zero context values never clobber the part", 300L, merged.cid)
        assertEquals(300L, merged.durationSeconds)
        assertEquals(5L, merged.progressSeconds)
    }

    @Test
    fun selectPrefersRequestedPartOverResumeAndFirstPart() {
        val requested = video(cid = 300L, title = "历史分P 3")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
            video(cid = 300L, title = "分P 3"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 300L,
            detailed = requested,
            playlist = playlist,
            resumeCid = 200L,
            partPinned = true, // history entry: the tapped part must win over the resume hint
        )

        assertEquals("the part the user tapped must win over the resume hint", 300L, selected.cid)
    }

    @Test
    fun selectPlaysRequestedPartWhenResumeUnavailableOrTimedOut() {
        val requested = video(cid = 300L, title = "历史分P 3")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
            video(cid = 300L, title = "分P 3"),
        )

        // Resume lookup missing (not logged in) or timed out surfaces as resumeCid == 0.
        val selected = selectPlaybackPart(
            requestedCid = 300L,
            detailed = requested,
            playlist = playlist,
            resumeCid = 0L,
            partPinned = true,
        )

        assertEquals("missing resume must not rewind to the first part", 300L, selected.cid)
        assertEquals("分P 3", selected.title)
    }

    @Test
    fun selectKeepsRequestedCidWhenPartMissingFromPlaylist() {
        val requested = video(cid = 300L, title = "历史分P 3")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 300L,
            detailed = requested,
            playlist = playlist,
            resumeCid = 200L,
            partPinned = true,
        )

        assertEquals("merged entry keeps the original cid instead of falling to part 1", 300L, selected.cid)
        assertSame(requested, selected)
    }

    @Test
    fun selectResumesLastRecordedPartWhenNoCidWasPinned() {
        val detailed = video(cid = 100L) // cid came from enrichment default, entry pinned none
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
            video(cid = 300L, title = "分P 3"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 0L,
            detailed = detailed,
            playlist = playlist,
            resumeCid = 200L,
            partPinned = false,
        )

        assertEquals("no pinned cid: resume the last recorded part", 200L, selected.cid)
    }

    @Test
    fun selectStartsAtFirstPartWhenNoCidAndNoResume() {
        val detailed = video(cid = 100L)
        val playlist = listOf(
            video(cid = 100L, title = "分P 1"),
            video(cid = 200L, title = "分P 2"),
        )

        val selected = selectPlaybackPart(
            requestedCid = 0L,
            detailed = detailed,
            playlist = playlist,
            resumeCid = 0L,
            partPinned = false,
        )

        assertEquals("no cid, no resume: first playlist part gives danmaku a real cid target", 100L, selected.cid)
    }

    @Test
    fun selectKeepsDetailedWhenPlaylistEmpty() {
        val detailed = video(cid = 300L, title = "历史分P 3")

        val selected = selectPlaybackPart(
            requestedCid = 300L,
            detailed = detailed,
            playlist = emptyList(),
            resumeCid = 0L,
            partPinned = true,
        )

        assertSame(detailed, selected)
    }

    @Test
    fun selectResumesLaterPartWhenFeedCarriesOnlyFirstPartCid() {
        // Ordinary feed/popular/dynamic entries carry the FIRST part's cid and no history fields.
        val feed = video(cid = 100L, title = "feed 条目")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
            video(cid = 300L, title = "分P 3", durationSeconds = 300L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 100L, // first-part cid, NOT a part lock
            detailed = feed,
            playlist = playlist,
            resumeCid = 200L, // Bilibili last recorded part 2
            partPinned = false,
        )

        assertEquals("resume must win over the feed's first-part cid", 200L, selected.cid)
        assertEquals("分P 2", selected.title)
        assertEquals("part 2 keeps its own duration, not part 1's", 200L, selected.durationSeconds)
        assertEquals("feed entry never leaks progress onto part 2", 0L, selected.progressSeconds)
    }

    @Test
    fun selectKeepsFeedFirstPartCidWhenNoResumeAvailable() {
        val feed = video(cid = 100L, title = "feed 条目")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 100L,
            detailed = feed,
            playlist = playlist,
            resumeCid = 0L,
            partPinned = false,
        )

        assertEquals("no resume: first part matching the feed cid", 100L, selected.cid)
        assertEquals("分P 1", selected.title)
    }

    @Test
    fun selectFeedResumeFallsBackToFirstPartWhenResumeCidMissingFromPlaylist() {
        val feed = video(cid = 100L, title = "feed 条目")
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 100L,
            detailed = feed,
            playlist = playlist,
            resumeCid = 999L, // stale resume cid
            partPinned = false,
        )

        assertEquals("stale resume cid falls back to the first playlist part", 100L, selected.cid)
        assertEquals("分P 1", selected.title)
    }

    @Test
    fun selectPinnedHistoryFirstPartStillWinsOverLaterResume() {
        // A history entry that recorded part 1 keeps its pin even when resume points at part 2:
        // only non-pinned (feed-like) first-part cids may be overridden by resume.
        val requested = video(
            cid = 100L,
            progressSeconds = 30L,
            durationSeconds = 900L,
            watchedAt = 99L,
            historyKey = "archive",
        )
        val playlist = listOf(
            video(cid = 100L, title = "分P 1", durationSeconds = 100L),
            video(cid = 200L, title = "分P 2", durationSeconds = 200L),
        )

        val selected = selectPlaybackPart(
            requestedCid = 100L,
            detailed = requested,
            playlist = playlist,
            resumeCid = 200L,
            partPinned = true,
        )

        assertEquals("pinned history part wins over the later resume", 100L, selected.cid)
        assertEquals("分P 1", selected.title)
        assertEquals("history progress survives", 30L, selected.progressSeconds)
        assertEquals("history duration survives the same-cid lock", 900L, selected.durationSeconds)
    }

    // ---- playback target identity (Sol Review P2) ----

    @Test
    fun playbackTargetIdentityDistinguishesCidForSameVideoId() {
        // The Player route may be replaced with the same video id but a different 分P (cid):
        // the old resolved source must be discarded and the new part must re-resolve, so the
        // identity must differ even though the video id is identical.
        val part1 = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)
        val part2 = video(id = "BV1multi", bvid = "BV1multi", cid = 200L)

        val target1 = PlaybackTarget.of(part1, explicitPart = false)
        val target2 = PlaybackTarget.of(part2, explicitPart = false)

        assertNotEquals("same id but a different cid must not share an identity", target1, target2)
    }

    @Test
    fun playbackTargetIdentityDistinguishesExplicitPartForSameIdAndCid() {
        // Same id/cid but a different part lock (explicitPart): a pinned selection must discard
        // the state of an unpinned one (and vice versa) so the new lock is actually applied.
        val part = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)

        val unpinned = PlaybackTarget.of(part, explicitPart = false)
        val pinned = PlaybackTarget.of(part, explicitPart = true)

        assertNotEquals(
            "same id/cid but a different part lock must not share an identity",
            unpinned,
            pinned,
        )
    }

    @Test
    fun playbackTargetIdentityIsEqualForIdenticalTargets() {
        // Completely identical resolution inputs share one identity: a recomposition with the
        // same target reuses the already-resolved source/playlist/part state. (Display fields
        // like title are covered separately; progress/watch-time/history-key DO participate
        // because they feed the part-pin signal.)
        val part = video(id = "BV1multi", bvid = "BV1multi", cid = 100L, title = "分P 1")
        val same = video(id = "BV1multi", bvid = "BV1multi", cid = 100L, title = "分P 1")

        val first = PlaybackTarget.of(part, explicitPart = false)
        val second = PlaybackTarget.of(same, explicitPart = false)

        assertEquals("completely identical targets share one identity", first, second)
        assertEquals("hash codes agree with equality", first.hashCode(), second.hashCode())
    }

    @Test
    fun playbackTargetIdentityIncludesBvidAndEpId() {
        // bvid is consumed by the playurl/playlist/resume endpoints and epId by the PGC playurl,
        // so both must participate in the identity even when id/cid/explicitPart stay the same.
        val base = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)

        assertNotEquals(
            "a different bvid must re-resolve",
            PlaybackTarget.of(base, explicitPart = false),
            PlaybackTarget.of(base.copy(bvid = "BV1other"), explicitPart = false),
        )
        assertNotEquals(
            "a different PGC episode (epId) must re-resolve",
            PlaybackTarget.of(base, explicitPart = false),
            PlaybackTarget.of(base.copy(epId = 42L), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesDirectVideoUrl() {
        // A direct videoUrl rewrites the resolution: no detail/playlist/resume lookup and the URL
        // itself becomes the source, so the URL must participate in the identity.
        val direct = video(id = "direct-1", bvid = "", cid = 0L, videoUrl = "https://cdn.example.com/a.mp4")

        assertNotEquals(
            "a different direct URL must re-resolve",
            PlaybackTarget.of(direct, explicitPart = false),
            PlaybackTarget.of(direct.copy(videoUrl = "https://cdn.example.com/b.mp4"), explicitPart = false),
        )
        assertNotEquals(
            "flipping between archive and direct URL must re-resolve",
            PlaybackTarget.of(direct, explicitPart = false),
            PlaybackTarget.of(direct.copy(videoUrl = ""), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesAid() {
        // aid is sent by the resume endpoint and as the PGC playurl's avid parameter.
        val base = video(id = "BV1aid", bvid = "BV1aid", cid = 100L, aid = 12345L)

        assertNotEquals(
            "a different aid must re-resolve",
            PlaybackTarget.of(base, explicitPart = false),
            PlaybackTarget.of(base.copy(aid = 67890L), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesSeasonId() {
        // seasonId selects the PGC detail/playlist endpoint and the ss season referer.
        val base = video(id = "ss123", bvid = "", cid = 0L, seasonId = 123L)

        assertNotEquals(
            "a different seasonId must re-resolve",
            PlaybackTarget.of(base, explicitPart = false),
            PlaybackTarget.of(base.copy(seasonId = 456L), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesIsPgc() {
        // isPgc switches detail/playlist/playurl onto the PGC endpoints and entitlement cookies.
        val archive = video(id = "BV1pgc", bvid = "BV1pgc", cid = 100L)

        assertNotEquals(
            "the same id/cid treated as PGC instead of archive must re-resolve",
            PlaybackTarget.of(archive, explicitPart = false),
            PlaybackTarget.of(archive.copy(isPgc = true), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesHistoryPartLockFields() {
        // watchedAt / progressSeconds / historyKey feed partPinned: true history entries pin the
        // requested cid while plain feed entries do not, so the same id/cid with different history
        // state must not share an identity (the pinned resolution could pick another part and
        // start position).
        val feedLike = video(id = "BV1hist", bvid = "BV1hist", cid = 100L)

        assertNotEquals(
            "a recorded watch time must re-resolve",
            PlaybackTarget.of(feedLike, explicitPart = false),
            PlaybackTarget.of(feedLike.copy(watchedAt = 99L), explicitPart = false),
        )
        assertNotEquals(
            "a recorded progress must re-resolve",
            PlaybackTarget.of(feedLike, explicitPart = false),
            PlaybackTarget.of(feedLike.copy(progressSeconds = 120L), explicitPart = false),
        )
        assertNotEquals(
            "a recorded history key must re-resolve",
            PlaybackTarget.of(feedLike, explicitPart = false),
            PlaybackTarget.of(feedLike.copy(historyKey = "archive"), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIncludesDuration() {
        // durationSeconds rides into the resolved part's duration and the start-position clamp
        // when the selected part carries no duration of its own.
        val base = video(id = "BV1dur", bvid = "BV1dur", cid = 100L)

        assertNotEquals(
            "a different recorded duration must re-resolve",
            PlaybackTarget.of(base, explicitPart = false),
            PlaybackTarget.of(base.copy(durationSeconds = 900L), explicitPart = false),
        )
    }

    @Test
    fun playbackTargetIdentityIgnoresDisplayOnlyFields() {
        // The minimal contract: display/metadata-only fields must not change the identity, or a
        // recomposition with refreshed metadata would discard the resolved player and re-resolve.
        val base = video(
            id = "BV1disp",
            bvid = "BV1disp",
            cid = 100L,
            title = "标题",
            progressSeconds = 60L,
            durationSeconds = 600L,
            watchedAt = 11L,
            historyKey = "k",
        )
        val refreshed = base.copy(
            title = "新标题",
            subtitle = "新副标题",
            description = "新简介",
            duration = "10:00",
            category = "影视",
            views = "999",
            accentStart = 1L,
            accentEnd = 2L,
            coverUrl = "https://i0.hdslb.com/bfs/archive/new.jpg",
            seasonType = 2,
            authorId = 999L,
            authorAvatarUrl = "https://i0.hdslb.com/avatar/new.jpg",
            publishedText = "刚刚",
            danmaku = "1.2万",
            publishedAt = 1_700_000_000L,
            badge = "热门",
            rating = "9.8",
        )

        val first = PlaybackTarget.of(base, explicitPart = true)
        val second = PlaybackTarget.of(refreshed, explicitPart = true)

        assertEquals("refreshed display metadata shares one identity", first, second)
        assertEquals("hash codes agree with equality", first.hashCode(), second.hashCode())
    }
}
