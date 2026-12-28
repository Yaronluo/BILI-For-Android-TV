package com.bili.tv.ui.screens

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import com.bili.tv.model.VideoItem

/**
 * Normalizes a detail-page item into the season-level identity used by followed Bangumi cards.
 * Detail pages carry the selected episode's cid/epId; the Home/Mine card must remain a season
 * entry so a local checkpoint can never change list identity or order.
 */
internal fun asFollowedBangumiCard(video: VideoItem): VideoItem {
    val seasonId = video.seasonId.takeIf { it > 0L } ?: return video
    return video.copy(
        id = "ss$seasonId",
        videoUrl = "",
        aid = 0L,
        cid = 0L,
        epId = 0L,
        seasonId = seasonId,
        isPgc = true,
        category = video.category.ifBlank { "番剧" },
        duration = video.duration.ifBlank { "剧集" },
    )
}

internal data class PgcPlaybackOverlay(
    val seasonId: Long,
    val episodeId: Long,
    val episodeLabel: String,
    val episodeCount: Int,
    val positionSeconds: Long,
    val durationSeconds: Long,
    val checkpointId: Long,
    val pendingReport: Boolean = true,
    val reconcileAfterMs: Long = 0L,
)

/**
 * App-scoped optimistic PGC snapshot shared by Home and Mine.
 *
 * A local checkpoint remains visible while its report is pending. After the report is accepted,
 * the next remote snapshot after a short propagation grace period is authoritative and replaces
 * the overlay verbatim. There is intentionally no episode-number comparison: watching episode 5
 * after episode 7 is a valid newer action, not stale data.
 */
@Stable
internal class PgcPlaybackState(
    internal val followedBangumiScope: kotlinx.coroutines.CoroutineScope? = null,
    internal val followedBangumiRepository: com.bili.tv.data.FollowedBangumiRepository = com.bili.tv.data.FollowedBangumiRepository(),
    internal val followedDramaRepository: com.bili.tv.data.FollowedBangumiRepository = com.bili.tv.data.FollowedBangumiRepository(followType = 2),
) {
    internal val accountLibrary by lazy {
        com.bili.tv.data.AccountLibraryRepository(bangumi = followedBangumiRepository, drama = followedDramaRepository)
    }
    private var activeSessionRevision: Int? = null
    private val overlaysState = mutableStateOf<Map<Long, PgcPlaybackOverlay>>(emptyMap())

    internal fun startSession(sessionRevision: Int) {
        if (activeSessionRevision == sessionRevision) return
        activeSessionRevision = sessionRevision
        followedBangumiRepository.reset(sessionRevision)
        followedDramaRepository.reset(sessionRevision)
        overlaysState.value = emptyMap()
    }

    internal fun recordPlayback(
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        sessionRevision: Int,
        checkpointId: Long,
    ) {
        startSession(sessionRevision)
        val seasonId = video.seasonId.takeIf { it > 0L } ?: return
        val episodeLabel = playbackEpisodeLabel(video)
        if (episodeLabel.isBlank() && video.epId <= 0L) return

        val previous = overlaysState.value[seasonId]
        if (previous != null && previous.checkpointId > checkpointId) return
        overlaysState.value = overlaysState.value + (
            seasonId to PgcPlaybackOverlay(
                seasonId = seasonId,
                episodeId = video.epId,
                episodeLabel = episodeLabel,
                episodeCount = video.episodeCount,
                positionSeconds = (positionMs / 1_000L).coerceAtLeast(0L),
                durationSeconds = (durationMs / 1_000L).coerceAtLeast(0L),
                checkpointId = checkpointId,
            )
        )
    }

    /** Marks the latest matching local checkpoint as accepted by the server. */
    internal fun acknowledgeReport(
        checkpointId: Long,
        sessionRevision: Int,
        acknowledgedAtMs: Long = System.currentTimeMillis(),
    ) {
        if (activeSessionRevision != sessionRevision) return
        val current = overlaysState.value
        val next = current.mapValues { (_, overlay) ->
            if (overlay.checkpointId == checkpointId) {
                overlay.copy(
                    pendingReport = false,
                    reconcileAfterMs = acknowledgedAtMs + PGC_REMOTE_PROPAGATION_GRACE_MS,
                )
            } else {
                overlay
            }
        }
        if (next != current) overlaysState.value = next
    }

    /** Applies only playback fields, preserving the server card identity and order. */
    internal fun applyTo(
        videos: List<VideoItem>,
        sessionRevision: Int,
    ): List<VideoItem> {
        if (activeSessionRevision != sessionRevision || overlaysState.value.isEmpty()) return videos
        val overlays = overlaysState.value
        return videos.map { video ->
            overlays[video.seasonId]?.let { overlay -> overlay.applyTo(video) } ?: video
        }
    }

    /**
     * Reconciles a complete or targeted remote snapshot. Absence is not treated as confirmation:
     * a paged response may simply not contain this season. Presence after the grace period is
     * enough because the remote item itself is then the single shared source of truth.
     */
    internal fun reconcileRemote(
        videos: List<VideoItem>,
        sessionRevision: Int,
        fetchedAtMs: Long = System.currentTimeMillis(),
    ) {
        if (activeSessionRevision != sessionRevision || overlaysState.value.isEmpty()) return
        val remoteSeasons = videos.asSequence()
            .filter { it.seasonId > 0L }
            .map(VideoItem::seasonId)
            .toSet()
        val current = overlaysState.value
        val next = current.filterValues { overlay ->
            overlay.pendingReport ||
                fetchedAtMs < overlay.reconcileAfterMs ||
                overlay.seasonId !in remoteSeasons
        }
        if (next != current) overlaysState.value = next
    }

    private fun playbackEpisodeLabel(video: VideoItem): String = video.subtitle
        .trim()
        .ifBlank {
            video.title.substringAfterLast('·', missingDelimiterValue = "").trim()
        }

    private fun PgcPlaybackOverlay.applyTo(video: VideoItem): VideoItem = video.copy(
        subtitle = episodeLabel.ifBlank { video.subtitle },
        progressSeconds = positionSeconds,
        durationSeconds = durationSeconds.takeIf { it > 0L } ?: video.durationSeconds,
        episodeCount = maxOf(video.episodeCount, episodeCount),
        watchedEpisodeLabel = episodeLabel.ifBlank { video.watchedEpisodeLabel },
    )

    private companion object {
        const val PGC_REMOTE_PROPAGATION_GRACE_MS = 1_500L
    }
}
