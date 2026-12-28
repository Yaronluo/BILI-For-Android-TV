package com.bili.tv.model

data class VideoItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String,
    val duration: String,
    val category: String,
    val views: String,
    val accentStart: Long,
    val accentEnd: Long,
    val videoUrl: String,
    val coverUrl: String = "",
    val landscapeCoverUrl: String = "",
    /** Whole-season promotional artwork; never an episode still or a page banner. */
    val seasonLandscapeCoverUrl: String = "",
    val bvid: String = "",
    val aid: Long = 0,
    val cid: Long = 0,
    val epId: Long = 0,
    val seasonId: Long = 0,
    val seasonType: Int = 0,
    val isPgc: Boolean = false,
    /** Official short PGC copy shown below the title on Home/index/detail pages. */
    val officialSubtitle: String = "",
    /** Whether Bilibili marks this PGC episode as requiring membership to play. */
    val requiresVip: Boolean = false,
    val authorId: Long = 0,
    val authorAvatarUrl: String = "",
    val publishedText: String = "",
    val danmaku: String = "",
    val publishedAt: Long = 0,
    val badge: String = "",
    val rating: String = "",
    val watchedAt: Long = 0,
    val progressSeconds: Long = 0,
    val durationSeconds: Long = 0,
    val historyKey: String = "",
    val liveRoomId: Long = 0,
    /** Total episode count used by the Mine followed-Bangumi poster overlay. */
    val episodeCount: Int = 0,
    /** Latest watched episode label, kept separate from the official card subtitle. */
    val watchedEpisodeLabel: String = "",
    /** True only when an account progress response succeeded; cached fields are not confirmation. */
    val watchProgressResolved: Boolean = false,
    /** Official PGC index; empty for films or episodes without an official number. */
    val episodeIndexLabel: String = "",
    /** Archive and current part titles are separate from the author subtitle. */
    val archiveTitle: String = "",
    val partTitle: String = "",
    val partNumber: Int = 0,
    /** Official popular/weekly copy and precious achievement, independent of the video description. */
    val popularReason: String = "",
    val popularRank: Int = 0,
    /** Official season genres, used for local preference matching. */
    val genreTags: List<String> = emptyList(),
    /** Official season update/total label; not an individual episode's playback duration. */
    val seasonEpisodeText: String = "",
    /** Official PGC series identity; zero means the endpoint did not provide one. */
    val pgcSeriesId: Long = 0,
) : java.io.Serializable

/**
 * The bvid the Bilibili endpoints actually consume. Entries normally carry [VideoItem.bvid];
 * some sources (history rows, search suggestions, favorites imported without the field, ...)
 * only expose the bvid through [VideoItem.id] while keeping [VideoItem.bvid] blank. Every layer
 * that decides archive-vs-fallback or builds a view/playurl request must agree on this single
 * fallback: the player's resolve gate and [BiliApiClient.resolveArchive] / [videoDetail] /
 * [playerPlaylist] all read it, so an entry with blank [VideoItem.bvid] but an id starting with
 * "BV" is still treated as a real archive instead of being misrouted into the detail fallback
 * (which would silently lose the part playlist and disable multipart/resume).
 */
val VideoItem.usableBvid: String
    get() = bvid.ifBlank { id.takeIf { it.startsWith("BV") }.orEmpty() }
