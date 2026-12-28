package com.bili.tv.data

import com.bili.tv.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException
import com.bili.tv.data.BiliApiClient.PgcSeasonCardEpisode
import com.bili.tv.data.BiliApiClient.PgcSeasonCardMetadata
import com.bili.tv.data.BiliApiClient.PgcSeasonCardWatchProgress


internal fun BiliApiClient.episodeCountFromLabel(value: String): Int? =
    Regex("""(?:全|共)\s*(\d+)\s*[话集]""")
        .find(cleanText(value))
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()

internal suspend fun BiliApiClient.pgcDetail(video: VideoItem, cookie: String): VideoItem {
    val seasonId = video.seasonId
    val epId = video.epId
    if (seasonId <= 0L && epId <= 0L) return video
    val query = if (seasonId > 0L) "season_id=$seasonId" else "ep_id=$epId"
    val root = checked(
        getJson(
            url = "$API_BASE/pgc/view/web/season?$query",
            cookie = normalizeCookieForRequest(cookie),
            referer = playbackReferer(video),
        ),
    )
    return withContext(Dispatchers.Default) {
        pgcDetailFromResult(video, root.getJSONObject("result"))
    }
}

internal fun BiliApiClient.pgcEpisodesFromResult(video: VideoItem, result: JSONObject): List<VideoItem> {
    val seasonId = video.seasonId.takeIf { it > 0L } ?: result.optLong("season_id")
    val seasonTitle = cleanText(result.optString("title", video.title))
    val seasonType = result.optInt("type", video.seasonType)
    val episodeCount = result.optJSONArray("episodes")?.length()?.takeIf { it > 0 }
        ?: video.episodeCount
    return result.optJSONArray("episodes")
        ?.objects()
        .orEmpty()
        .mapIndexedNotNull { index, episode ->
            val cid = episode.optLong("cid")
            val epId = episode.optLong("id")
            val bvid = episode.optString("bvid")
            if (cid <= 0 || bvid.isBlank()) return@mapIndexedNotNull null
            val episodeLabel = pgcEpisodeLabel(episode, index)
            val durationSeconds = (episode.optLong("duration") / 1000).coerceAtLeast(0)
            video.copy(
                id = "ss$seasonId-ep-$epId",
                title = listOf(seasonTitle, episodeLabel).filter(String::isNotBlank).distinct().joinToString(" · "),
                subtitle = episodeLabel.ifBlank { "正片" },
                episodeIndexLabel = pgcEpisodeIndexLabel(episode, index),
                duration = if (durationSeconds > 0) formatDuration(durationSeconds) else video.duration,
                category = seasonTypeName(seasonType),
                videoUrl = "",
                coverUrl = secureUrl(episode.optString("cover", video.coverUrl)),
                bvid = bvid,
                aid = episode.optLong("aid"),
                cid = cid,
                epId = epId,
                seasonId = seasonId,
                seasonType = seasonType,
                isPgc = true,
                requiresVip = pgcEpisodeRequiresVip(episode),
                durationSeconds = durationSeconds,
                episodeCount = episodeCount,
            )
        }
        .ifEmpty { listOf(video) }
}

internal suspend fun BiliApiClient.pgcHistoryResume(
    cookie: String,
    episodeIds: Set<Long>,
    maxPages: Int = 3,
): VideoItem? {
    if (episodeIds.isEmpty()) return null
    var cursor = ""
    repeat(maxPages.coerceAtLeast(1)) {
        val page = historyPage(cookie, cursor)
        page.items.firstOrNull { it.epId in episodeIds }?.let { return it }
        if (!page.hasMore || page.nextCursor == cursor) return null
        cursor = page.nextCursor
    }
    return null
}

internal fun BiliApiClient.pgcPcTabVideo(
    item: JSONObject,
    preferEpisodeCover: Boolean,
    fallbackSeasonType: Int,
): VideoItem {
    val seasonId = item.optLong("season_id")
    val seasonType = item.optInt("season_type").takeIf { it > 0 } ?: fallbackSeasonType
    val id = "ss$seasonId"
    val colors = accentColors(id)
    val stat = item.optJSONObject("stat")
    val newEpisode = item.optJSONObject("new_ep")
    val episodeLabel = cleanText(
        item.optJSONObject("bottom_right_badge")?.optString("text").orEmpty(),
    ).ifBlank {
        cleanText(newEpisode?.optString("index_show").orEmpty())
    }
    val description = cleanText(item.optString("desc"))
    return VideoItem(
        id = id,
        title = cleanText(item.optString("title", "未命名影视")),
        subtitle = description,
        description = description,
        duration = episodeLabel,
        category = seasonTypeName(seasonType),
        views = formatViews(stat?.optLong("view") ?: 0L),
        accentStart = colors.first,
        accentEnd = colors.second,
        videoUrl = "",
        coverUrl = secureUrl(
            if (preferEpisodeCover) {
                newEpisode?.optString("cover").orEmpty().ifBlank { item.optString("cover") }
            } else {
                item.optString("cover")
            },
        ),
        landscapeCoverUrl = secureUrl(newEpisode?.optString("cover").orEmpty()),
        epId = newEpisode?.optLong("id") ?: 0L,
        seasonId = seasonId,
        seasonType = seasonType,
        isPgc = true,
        officialSubtitle = description,
        danmaku = formatCount(stat?.optLong("danmaku") ?: 0L),
        badge = normalizeBadge(
            item.optJSONObject("badge_info")?.optString("text").orEmpty(),
        ),
    )
}

internal fun BiliApiClient.pgcRatingText(item: JSONObject): String {
    val raw = when (val value = item.opt("rating")) {
        is JSONObject -> value.opt("score")?.toString().orEmpty()
        is Number -> value.toString()
        is String -> value
        else -> item.optString("score")
    }
    return cleanText(raw)
        .removeSuffix("分")
        .takeUnless { it.isBlank() || it == "0" || it == "0.0" }
        .orEmpty()
}

internal suspend fun BiliApiClient.pgcSeasonCardMetadata(
    seasonId: Long,
    cookie: String,
): PgcSeasonCardMetadata {
    pgcSeasonCardMetadataCache[seasonId]?.let { return it }
    val metadata = try {
        val result = checked(
            getJson(
                url = "$API_BASE/pgc/view/web/season?season_id=$seasonId",
                cookie = normalizeCookieForRequest(cookie),
                referer = "${WEB_REFERER}bangumi/play/ss$seasonId",
            ),
        ).optJSONObject("result") ?: JSONObject()
        pgcSeasonCardMetadataFromResult(result)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        PgcSeasonCardMetadata()
    }
    if (
        metadata.episodeCount > 0 ||
            metadata.badge.isNotBlank() ||
            metadata.episodes.isNotEmpty()
    ) {
        pgcSeasonCardMetadataCache.putBounded(seasonId, metadata)
    }
    return metadata
}

internal suspend fun BiliApiClient.pgcSeasonCardWatchProgress(
    seasonId: Long,
    cookie: String,
    episodes: List<PgcSeasonCardEpisode>,
): PgcSeasonCardWatchProgress? {
    val status = try {
        checked(
            getJson(
                url = "$API_BASE/pgc/view/web/season/user/status?season_id=$seasonId",
                cookie = normalizeCookieForRequest(cookie),
                referer = "${WEB_REFERER}bangumi/play/ss$seasonId",
            ),
        ).optJSONObject("result")
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    } ?: return null

    val progress = status.optJSONObject("progress")
    val episodeId = buildList {
        if (progress != null) {
            add(progress.optLong("last_ep_id", progress.optLong("last_epid", progress.optLong("ep_id"))))
        }
        add(status.optLong("last_ep_id", status.optLong("last_epid", status.optLong("ep_id"))))
    }.firstOrNull { it > 0L } ?: 0L
    val rawEpisodeIndex = if (progress != null) {
        progress.optInt("last_ep_index", progress.optInt("ep_index", -1))
    } else {
        status.optInt("last_ep_index", status.optInt("ep_index", -1))
    }
    val episode = episodes.firstOrNull { it.epId == episodeId }
        ?: episodes.getOrNull(rawEpisodeIndex - 1)
    val rawPosition = if (progress != null) {
        progress.optLong("last_time", progress.optLong("progress"))
    } else {
        status.optLong("last_time", status.optLong("progress"))
    }
    val durationSeconds = episode?.durationSeconds ?: 0L
    val positionSeconds = when {
        rawPosition < 0L -> durationSeconds
        rawPosition <= 0L -> 0L
        durationSeconds > 0L && rawPosition <= durationSeconds + 5L -> rawPosition
        else -> rawPosition / 1_000L
    }
    return PgcSeasonCardWatchProgress(
        episodeLabel = episode?.label.orEmpty(),
        positionSeconds = positionSeconds.coerceAtLeast(0L),
        durationSeconds = durationSeconds,
    )
}

internal fun BiliApiClient.pgcVideo(item: JSONObject, seasonType: Int): VideoItem {
    val seasonId = item.optLong("season_id")
    val listedProgress = followedBangumiProgressSeconds(item)
    val id = "ss$seasonId"
    val newEpisode = item.optJSONObject("new_ep")
    val episodeCount = sequenceOf(
        item.optInt("ep_size"),
        item.optInt("episode_count"),
        item.optInt("total_episodes"),
        episodeCountFromLabel(item.optString("index_show")),
        episodeCountFromLabel(newEpisode?.optString("index_show").orEmpty()),
    ).filterNotNull().firstOrNull { it > 0 } ?: 0
    val rating = cleanText(item.optString("score"))
        .removeSuffix("分")
        .takeUnless { it == "0" || it == "0.0" }
        .orEmpty()
    val newEpisodeText = cleanText(
        newEpisode?.optString("index_show").orEmpty(),
    )
    val officialSubtitle = pgcOfficialSubtitle(item)
    val colors = accentColors(id)
    return VideoItem(
        id = id,
        title = cleanText(item.optString("title", "未命名剧集")),
        subtitle = officialSubtitle,
        description = cleanText(item.optString("evaluate")).ifBlank { officialSubtitle },
        duration = newEpisodeText.ifBlank { "剧集" },
        category = seasonTypeName(seasonType),
        views = newEpisodeText.ifBlank {
            cleanText(item.optString("badge", "B站热播"))
        },
        accentStart = colors.first,
        accentEnd = colors.second,
        videoUrl = "",
        coverUrl = secureUrl(item.optString("cover")),
        // The official Home Bangumi rail uses the current episode's landscape keyframe while
        // Mine keeps the season poster in coverUrl. Keep both representations on one model
        // so the two surfaces can share the complete followed-list snapshot without making
        // Mine cards portrait-crop the Home artwork.
        landscapeCoverUrl = secureUrl(newEpisode?.optString("cover").orEmpty()),
        seasonLandscapeCoverUrl = pgcSeasonLandscapeCover(item, seasonId),
        seasonId = seasonId,
        seasonType = seasonType,
        isPgc = true,
        badge = normalizeBadge(
            item.optString("badge").ifBlank {
                item.optJSONObject("badge_info")?.optString("text").orEmpty()
            },
        ),
        rating = rating,
        episodeCount = episodeCount,
        watchedEpisodeLabel = pgcWatchedEpisodeLabel(item),
        progressSeconds = listedProgress ?: 0L,
        watchProgressResolved = listedProgress != null && pgcWatchedEpisodeLabel(item).isNotBlank(),
    )
}

internal fun BiliApiClient.pgcWatchedEpisodeLabel(item: JSONObject): String {
    val progressObject = item.optJSONObject("progress")
    val raw = firstNonBlank(
        item.optString("progress_text"),
        item.optString("watch_progress"),
        item.optString("watched_text"),
        item.optString("progress"),
        progressObject?.optString("text"),
        progressObject?.optString("index_show"),
        item.optString("last_ep_index_show"),
        item.optJSONObject("last_ep")?.optString("index_show"),
        item.optJSONObject("last_ep")?.optString("index_title"),
    )
    return Regex("第\\s*\\d+\\s*[话集]?")
        .find(cleanText(raw))
        ?.value
        ?.replace(Regex("\\s+"), "")
        ?.let { label -> if (label.endsWith("集")) label.dropLast(1) + "话" else label }
        .orEmpty()
}
