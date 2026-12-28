package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Regression tests for Sol Review P1: ResolvedPlayerScreen used to remember its ExoPlayer
 * instance, active source and resume/quality state keyed on [VideoItem.id] only, so a Player
 * route replacement with the SAME id but a different URL/cid/aid/target kept streaming the old
 * source — the newly resolved initialSource was ignored. The resolved screen is now keyed on the
 * complete resolved identity ([ResolvedPlayerIdentity]): the [PlaybackTarget] the resolve ran
 * on, the exact part it selected and the concrete stream URLs. Any identity change tears the
 * session down and rebuilds it; a metadata-only refresh of the same target keeps the running
 * player.
 */
class ResolvedPlayerIdentityTest {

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

    private fun source(
        url: String = "https://upos.example.com/stream.mp4",
        audioUrl: String? = null,
    ) = BiliApiClient.PlaybackSource(
        url = url,
        audioUrl = audioUrl,
        quality = BiliApiClient.PlaybackQuality(64, "1080P"),
        availableQualities = listOf(BiliApiClient.PlaybackQuality(64, "1080P")),
    )

    private fun identity(
        targetVideo: VideoItem = video(),
        resolved: VideoItem = targetVideo,
        source: BiliApiClient.PlaybackSource = source(),
        explicitPart: Boolean = false,
    ) = ResolvedPlayerIdentity.of(PlaybackTarget.of(targetVideo, explicitPart), resolved, source)

    // ---- a target change with the SAME video id must rebuild the resolved player ----

    @Test
    fun resolvedIdentityChangesWhenDirectUrlChangesForSameId() {
        val direct = video(id = "direct-1", bvid = "", cid = 0L, videoUrl = "https://cdn.example.com/a.mp4")

        val first = identity(targetVideo = direct)
        val second = identity(targetVideo = direct.copy(videoUrl = "https://cdn.example.com/b.mp4"))

        assertNotEquals("same id, different direct URL must rebuild the resolved player", first, second)
    }

    @Test
    fun resolvedIdentityChangesWhenCidChangesForSameId() {
        val part1 = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)
        val part2 = video(id = "BV1multi", bvid = "BV1multi", cid = 200L)

        assertNotEquals(
            "same id, different 分P (cid) must rebuild the resolved player",
            identity(targetVideo = part1),
            identity(targetVideo = part2),
        )
    }

    @Test
    fun resolvedIdentityChangesWhenAidChangesForSameId() {
        val base = video(id = "BV1aid", bvid = "BV1aid", cid = 100L, aid = 12345L)

        assertNotEquals(
            "same id, different aid must rebuild the resolved player",
            identity(targetVideo = base),
            identity(targetVideo = base.copy(aid = 67890L)),
        )
    }

    @Test
    fun resolvedIdentityChangesWhenTargetChangesForSameId() {
        // Same id/cid but a different target semantics (pinned vs unpinned part lock) must not
        // share an identity: the pinned resolution keeps the history resume position, the
        // unpinned one may pick another part.
        val part = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)

        assertNotEquals(
            "same id, different part-lock must rebuild the resolved player",
            identity(targetVideo = part, explicitPart = false),
            identity(targetVideo = part, explicitPart = true),
        )
    }

    // ---- the RESOLVED output participates even when the outer target is equal ----

    @Test
    fun resolvedIdentityChangesWhenResolvedPartDiffersForSameTarget() {
        // The outer target is identical, but the resolve selected a DIFFERENT part (e.g. a
        // remote resume now points at part 2): the running player must still be rebuilt because
        // the resolved part — and with it the source — changed.
        val target = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)
        val resolvedPart1 = video(id = "BV1multi-p1", bvid = "BV1multi", cid = 100L, title = "分P 1")
        val resolvedPart2 = video(id = "BV1multi-p2", bvid = "BV1multi", cid = 200L, title = "分P 2")

        assertNotEquals(
            "same target, different resolved part must rebuild the resolved player",
            identity(targetVideo = target, resolved = resolvedPart1),
            identity(targetVideo = target, resolved = resolvedPart2),
        )
    }

    @Test
    fun resolvedIdentityChangesWhenSourceStreamChangesForSameTarget() {
        val target = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)
        val resolved = video(id = "BV1multi-p1", bvid = "BV1multi", cid = 100L)

        assertNotEquals(
            "same target/part, different stream URL must rebuild the resolved player",
            identity(targetVideo = target, resolved = resolved, source = source(url = "https://upos.example.com/a.mp4")),
            identity(targetVideo = target, resolved = resolved, source = source(url = "https://upos.example.com/b.mp4")),
        )
        assertNotEquals(
            "same target/part, different audio track must rebuild the resolved player",
            identity(targetVideo = target, resolved = resolved, source = source()),
            identity(targetVideo = target, resolved = resolved, source = source(audioUrl = "https://upos.example.com/audio.m4a")),
        )
    }

    // ---- an unchanged identity must NOT rebuild ----

    @Test
    fun resolvedIdentityIsEqualForMetadataOnlyRefresh() {
        // A refreshed entry that resolves to the same part and stream keeps the SAME identity, so
        // the running player is NOT torn down for a metadata-only refresh (title, cover, views,
        // publish date, author ... are display-only and stay out of the identity).
        val target = video(
            id = "BV1disp",
            bvid = "BV1disp",
            cid = 100L,
            title = "标题",
            progressSeconds = 60L,
            durationSeconds = 600L,
            watchedAt = 11L,
            historyKey = "k",
        )
        val refreshedTarget = target.copy(title = "新标题")
        val resolved = video(id = "BV1disp-p1", bvid = "BV1disp", cid = 100L, title = "分P 1")
        val refreshedResolved = resolved.copy(
            title = "新分P 1",
            subtitle = "新副标题",
            coverUrl = "https://i0.hdslb.com/bfs/archive/new.jpg",
            views = "999",
        )
        val stream = source()

        val first = ResolvedPlayerIdentity.of(PlaybackTarget.of(target, true), resolved, stream)
        val second = ResolvedPlayerIdentity.of(PlaybackTarget.of(refreshedTarget, true), refreshedResolved, stream)

        assertEquals("metadata-only refresh shares one resolved identity", first, second)
        assertEquals("hash codes agree with equality", first.hashCode(), second.hashCode())
    }

    @Test
    fun resolvedIdentityIsEqualForIdenticalSessions() {
        val target = video(id = "BV1multi", bvid = "BV1multi", cid = 100L)
        val resolved = video(id = "BV1multi-p1", bvid = "BV1multi", cid = 100L, title = "分P 1")
        val stream = source(url = "https://upos.example.com/stream.mp4", audioUrl = "https://upos.example.com/audio.m4a")

        val first = ResolvedPlayerIdentity.of(PlaybackTarget.of(target, false), resolved, stream)
        val second = ResolvedPlayerIdentity.of(PlaybackTarget.of(target, false), resolved, stream)

        assertEquals("identical resolved sessions share one identity", first, second)
        assertEquals("hash codes agree with equality", first.hashCode(), second.hashCode())
    }
}
