package com.bili.tv.data

import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.SearchMediaItem
import com.bili.tv.model.VideoItem
import com.bili.tv.diagnostics.DiagnosticLogger
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException
import com.bili.tv.data.BiliApiClient.CreatorAppCursorKey
import com.bili.tv.data.BiliApiClient.CreatorVideosPage
import com.bili.tv.data.BiliApiClient.DynamicMajorContent
import com.bili.tv.data.BiliApiClient.FavoriteResourcePage
import com.bili.tv.data.BiliApiClient.FavoriteResourceRef


internal fun BiliApiClient.archiveVideo(item: JSONObject): VideoItem {
    val bvid = item.optString("bvid")
    val id = bvid.ifBlank { item.optLong("aid", item.optLong("id")).toString() }
    val owner = item.optJSONObject("owner")?.optString("name")
        ?: item.optString("author", item.optString("up_name", "B站UP主"))
    val views = item.optJSONObject("stat")?.optLong("view")
        ?: item.optLong("play", item.optLong("view"))
    val danmaku = item.optJSONObject("stat")?.optLong("danmaku")
        ?: item.optLong("video_review", item.optLong("danmaku"))
    val colors = accentColors(id)
    return VideoItem(
        id = id,
        title = cleanText(item.optString("title", "未命名视频")),
        subtitle = cleanText(owner),
        description = cleanText(item.optString("desc", item.optString("description", ""))),
        duration = parseDuration(item.opt("duration")),
        category = cleanText(item.optString("tname", "视频")).ifBlank { "视频" },
        views = formatViews(views),
        accentStart = colors.first,
        accentEnd = colors.second,
        videoUrl = "",
        coverUrl = secureUrl(item.optString("pic", item.optString("cover"))),
        bvid = bvid,
        aid = item.optLong("aid", item.optLong("id")),
        cid = item.optLong("cid"),
        authorId = item.optJSONObject("owner")?.optLong("mid")
            ?: item.optLong("mid"),
        authorAvatarUrl = secureUrl(
            item.optJSONObject("owner")?.optString("face")
                ?: item.optString("upic"),
        ),
        danmaku = formatCount(danmaku),
        publishedAt = item.optLong("pubdate", item.optLong("created")),
    )
}

internal suspend fun <T> BiliApiClient.captureSearchSection(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    Result.failure(error)
}

internal suspend fun BiliApiClient.creatorVideosFromAppApi(
    mid: Long,
    page: Int,
    pageSize: Int,
    order: String,
    keyword: String,
): CreatorVideosPage {
    val normalizedOrder = order.takeIf { it == "pubdate" || it == "click" } ?: "pubdate"
    val normalizedKeyword = keyword.trim()
    val cursorKey = CreatorAppCursorKey(mid, normalizedOrder, normalizedKeyword.lowercase(), page)
    if (page <= 1) {
        creatorAppCursors.keys
            .filter { key ->
                key.mid == mid &&
                    key.order == normalizedOrder &&
                    key.keyword == normalizedKeyword.lowercase()
            }
            .forEach(creatorAppCursors::remove)
    }
    var cursorAid = if (page <= 1) 0L else creatorAppCursors[cursorKey] ?: 0L
    if (page > 1 && cursorAid <= 0L) {
        return CreatorVideosPage(emptyList(), page, pageSize, 0, hasMore = false)
    }

    val requestedSize = pageSize.coerceIn(1, 30)
    val batchSize = if (normalizedKeyword.isBlank()) requestedSize else 30
    val videos = mutableListOf<VideoItem>()
    var hasNext = true
    var scannedBatches = 0

    while (videos.size < requestedSize && hasNext && scannedBatches < 8) {
        val parameters = linkedMapOf(
            "vmid" to mid.toString(),
            "ps" to batchSize.toString(),
            "order" to normalizedOrder,
            "tid" to "0",
        ).apply {
            if (cursorAid > 0L) put("aid", cursorAid.toString())
        }
        val signed = signedAppQuery(parameters)
        val root = checked(
            getJson(
                url = "$APP_API_BASE/x/v2/space/archive/cursor?$signed",
                userAgent = APP_USER_AGENT,
            ),
        )
        val data = root.requiredObject("data", "UP主投稿")
        val items = data.requiredArray("item", "UP主投稿").objects()
        if (items.isEmpty()) break

        for (item in items) {
            val aid = item.optString("param").toLongOrNull()
                ?: item.optLong("aid")
            if (aid > 0L) cursorAid = aid
            val title = cleanText(item.optString("title"))
            if (
                normalizedKeyword.isBlank() ||
                title.contains(normalizedKeyword, ignoreCase = true)
            ) {
                val publishedAt = item.optLong("ctime")
                videos += archiveVideo(item).copy(
                    aid = aid,
                    cid = item.optLong("first_cid"),
                    authorId = mid,
                    publishedAt = publishedAt,
                    publishedText = cleanText(item.optString("publish_time_text")).ifBlank {
                        publishedAt.takeIf { it > 0L }?.let(::formatUnixTime).orEmpty()
                    },
                )
                if (videos.size >= requestedSize) break
            }
        }
        hasNext = data.optBoolean("has_next", false) && cursorAid > 0L
        scannedBatches++
    }

    val nextKey = cursorKey.copy(page = page + 1)
    if (hasNext && cursorAid > 0L) {
        creatorAppCursors.putBounded(nextKey, cursorAid)
    } else {
        creatorAppCursors.remove(nextKey)
    }
    return CreatorVideosPage(
        items = videos.distinctBy(VideoItem::id),
        page = page,
        pageSize = requestedSize,
        total = 0,
        hasMore = hasNext,
    )
}

internal fun BiliApiClient.dynamicDescription(dynamic: JSONObject?): String = cleanText(
    dynamic?.optJSONObject("desc")?.optString("text")
        .orEmpty()
        .ifBlank { dynamic?.optJSONObject("major")?.optJSONObject("opus")
            ?.optJSONObject("summary")?.optString("text").orEmpty() },
)

internal fun BiliApiClient.dynamicMajorContent(major: JSONObject?, author: JSONObject?): DynamicMajorContent {
    if (major == null) return DynamicMajorContent()
    major.optJSONObject("archive")?.let { archive ->
        val bvid = archive.optString("bvid")
        val title = cleanText(archive.optString("title"))
        val cover = secureUrl(archive.optString("cover"))
        val stat = archive.optJSONObject("stat")
        val colors = accentColors(bvid.ifBlank { archive.optString("aid") })
        val video = bvid.takeIf(String::isNotBlank)?.let {
            VideoItem(
                id = bvid,
                title = title,
                subtitle = cleanText(author?.optString("name", "B站UP主").orEmpty()),
                description = cleanText(archive.optString("desc")),
                duration = archive.optString("duration_text", "--:--"),
                category = "动态视频",
                views = stat?.optString("play", "动态").orEmpty(),
                accentStart = colors.first,
                accentEnd = colors.second,
                videoUrl = "",
                coverUrl = cover,
                bvid = bvid,
                aid = archive.optLong("aid"),
                cid = archive.optLong("cid"),
                authorId = author?.optLong("mid") ?: 0L,
                authorAvatarUrl = secureUrl(author?.optString("face").orEmpty()),
                danmaku = stat?.optString("danmaku").orEmpty(),
                publishedAt = author?.optLong("pub_ts") ?: 0L,
            )
        }
        return DynamicMajorContent(
            title = title,
            description = cleanText(archive.optString("desc")),
            coverUrls = listOf(cover).filter(String::isNotBlank),
            targetUrl = absoluteBiliUrl(archive.optString("jump_url")),
            playableVideo = video,
        )
    }

    major.optJSONObject("pgc")?.let { pgc ->
        val seasonId = pgc.optLong("season_id")
        val epId = pgc.optLong("epid")
        val seasonType = pgc.optInt("sub_type")
        val title = cleanText(pgc.optString("title"))
        val cover = secureUrl(pgc.optString("cover"))
        val stat = pgc.optJSONObject("stat")
        val colors = accentColors("ss$seasonId")
        val video = seasonId.takeIf { it > 0L }?.let {
            VideoItem(
                id = "ss$seasonId",
                title = title,
                subtitle = cleanText(author?.optString("name", "番剧影视").orEmpty()),
                description = "",
                duration = "剧集",
                category = seasonTypeName(seasonType),
                views = stat?.optString("play", "动态").orEmpty(),
                accentStart = colors.first,
                accentEnd = colors.second,
                videoUrl = "",
                coverUrl = cover,
                epId = epId,
                seasonId = seasonId,
                seasonType = seasonType,
                isPgc = true,
                danmaku = stat?.optString("danmaku").orEmpty(),
            )
        }
        return DynamicMajorContent(
            title = title,
            coverUrls = listOf(cover).filter(String::isNotBlank),
            targetUrl = absoluteBiliUrl(pgc.optString("jump_url")),
            playableVideo = video,
        )
    }

    return DynamicMajorContent()
}

internal fun BiliApiClient.dynamicStatsText(stat: JSONObject?): String = buildList {
    stat?.optJSONObject("forward")?.optString("count")?.takeIf { it.isNotBlank() && it != "0" }
        ?.let { add("转发 $it") }
    stat?.optJSONObject("comment")?.optString("count")?.takeIf { it.isNotBlank() && it != "0" }
        ?.let { add("评论 $it") }
    stat?.optJSONObject("like")?.optString("count")?.takeIf { it.isNotBlank() && it != "0" }
        ?.let { add("点赞 $it") }
}.joinToString(" · ")

internal fun BiliApiClient.dynamicTypeLabel(itemType: String, majorType: String?): String = when {
    itemType == "DYNAMIC_TYPE_FORWARD" -> "转发动态"
    majorType == "MAJOR_TYPE_ARCHIVE" || itemType == "DYNAMIC_TYPE_AV" -> "视频动态"
    majorType == "MAJOR_TYPE_PGC" || itemType == "DYNAMIC_TYPE_PGC" -> "番剧影视"
    majorType == "MAJOR_TYPE_ARTICLE" || itemType == "DYNAMIC_TYPE_ARTICLE" -> "专栏动态"
    majorType == "MAJOR_TYPE_LIVE" || majorType == "MAJOR_TYPE_LIVE_RCMD" -> "直播动态"
    majorType == "MAJOR_TYPE_DRAW" || majorType == "MAJOR_TYPE_OPUS" ||
        itemType == "DYNAMIC_TYPE_DRAW" || itemType == "DYNAMIC_TYPE_WORD" -> "图文动态"
    else -> "动态"
}

internal suspend fun BiliApiClient.favoriteFolderResourceIds(
    cookie: String,
    folderId: Long,
): List<FavoriteResourceRef> {
    val root = checked(
        getJson(
            "$API_BASE/x/v3/fav/resource/ids?media_id=$folderId&platform=web",
            cookie = cookie,
        ),
    )
    return root.requiredArray("data", "收藏夹内容索引")
        .objects()
        .mapNotNull { resource ->
            val id = resource.optLong("id")
            if (id <= 0L) return@mapNotNull null
            FavoriteResourceRef(
                id = id,
                type = resource.optInt("type", 2),
                bvid = normalizeBvid(
                    firstNonBlank(
                        resource.optString("bvid"),
                        resource.optString("bv_id"),
                    ),
                ),
            )
        }
        .distinctBy { it.id to it.type }
}

internal suspend fun BiliApiClient.favoriteFolderResourceInfos(
    cookie: String,
    refs: List<FavoriteResourceRef>,
    page: Int,
): List<FavoriteResource> = refs
    .chunked(20)
    .flatMap { batch ->
        val resources = batch.joinToString(",") { ref -> "${ref.id}:${ref.type}" }
        val root = checked(
            getJson(
                "$API_BASE/x/v3/fav/resource/infos?resources=${encode(resources)}&platform=web",
                cookie = cookie,
            ),
        )
        root.requiredArray("data", "收藏夹内容详情")
            .objects()
            .mapIndexed { index, media ->
                favoriteResourceFromJson(media, index = index, page = page)
            }
    }

internal fun BiliApiClient.favoriteResourcePlaceholder(
    ref: FavoriteResourceRef,
    index: Int,
    page: Int,
): FavoriteResource = favoriteResourceFromJson(
    media = JSONObject()
        .put("id", ref.id)
        .put("type", ref.type)
        .put("bvid", ref.bvid)
        // The resource id still belongs to the folder, but its detail record is gone or
        // unavailable. Keep the slot visible as an invalid video instead of presenting a
        // misleading generic title that looks like a real saved video.
        .put("title", "失效视频")
        .put("invalid", true),
    index = index,
    page = page,
)

internal fun BiliApiClient.liveRoomVideo(item: JSONObject): VideoItem? {
    val room = item.optJSONObject("room_info")
    val anchor = item.optJSONObject("anchor_info")
        ?.optJSONObject("base_info")
    val roomId = room?.optLong("roomid")?.takeIf { it > 0L }
        ?: room?.optLong("room_id")?.takeIf { it > 0L }
        ?: item.optLong("roomid").takeIf { it > 0L }
        ?: item.optLong("room_id").takeIf { it > 0L }
        ?: 0L
    if (roomId <= 0L) return null
    val title = cleanText(firstNonBlank(
        room?.optString("title"),
        item.optString("title"),
    ))
    if (title.isBlank()) return null
    val colors = accentColors("live:$roomId")
    val area = listOf(
        cleanText(firstNonBlank(
            room?.optString("parent_area_name"),
            room?.optString("area_v2_parent_name"),
            item.optString("parent_area_name"),
            item.optString("area_v2_parent_name"),
        )),
        cleanText(firstNonBlank(
            room?.optString("area_name"),
            room?.optString("area_v2_name"),
            room?.optString("area_name_v2"),
            item.optString("area_name"),
            item.optString("area_v2_name"),
            item.optString("area_name_v2"),
        )),
    ).filter(String::isNotBlank).distinct().joinToString(" · ")
    val watched = firstNonBlank(
        room?.optJSONObject("watched_show")?.optString("text_small"),
        item.optJSONObject("watched_show")?.optString("text_small"),
        room?.optString("text_small"),
        item.optString("text_small"),
        room?.optString("watched_show"),
        item.optString("watched_show"),
    )
    // The following endpoint has returned both a flat item and an item with room_info over
    // time. Keep the nested room authoritative, but fall back to the outer item for fields
    // that newer responses leave outside room_info (notably room_cover and text_small).
    val cover = firstNonBlank(
        room?.optString("cover"),
        room?.optString("user_cover"),
        room?.optString("cover_from_user"),
        room?.optString("room_cover"),
        room?.optString("keyframe"),
        room?.optString("system_cover"),
        item.optString("cover"),
        item.optString("user_cover"),
        item.optString("cover_from_user"),
        item.optString("room_cover"),
        item.optString("keyframe"),
        item.optString("system_cover"),
    )
    val uname = firstNonBlank(
        room?.optString("uname"),
        anchor?.optString("uname"),
        item.optString("uname"),
    )
    val uid = room?.optLong("uid")?.takeIf { it > 0L }
        ?: anchor?.optLong("mid")?.takeIf { it > 0L }
        ?: item.optLong("uid")
    val face = firstNonBlank(
        room?.optString("face"),
        anchor?.optString("face"),
        item.optString("face"),
    )
    val online = room?.optLong("online")?.takeIf { it > 0L }
        ?: item.optLong("online")
    return VideoItem(
        id = "live:$roomId",
        title = title,
        subtitle = cleanText(uname),
        description = area,
        duration = "直播",
        category = area.ifBlank { "直播" },
        views = watched.ifBlank { formatCount(online) },
        accentStart = colors.first,
        accentEnd = colors.second,
        videoUrl = "",
        coverUrl = secureUrl(cover),
        authorId = uid,
        authorAvatarUrl = secureUrl(face),
        publishedText = area,
        badge = "直播",
        liveRoomId = roomId,
    )
}

internal fun BiliApiClient.needsLiveRoomDetails(room: VideoItem): Boolean =
    room.coverUrl.isBlank() || room.views.isBlank() || room.views == "0"

/**
 * The detail-list endpoint can return fewer rows than `info.media_count` (especially when a
 * deleted resource is between two pages). The ids endpoint is the authoritative membership
 * list, so reconcile only the missing ids at the final page and keep a placeholder if the
 * detail endpoint cannot hydrate one. This keeps the TV count and list positions complete
 * without turning every page request into an all-folder download.
 */
internal suspend fun BiliApiClient.reconcileFavoriteFolderPage(
    cookie: String,
    folderId: Long,
    page: FavoriteResourcePage,
    knownKeys: Set<String>,
): FavoriteResourcePage {
    if ((page.hasMore && page.items.isNotEmpty()) || page.total <= 0) return page
    val presentKeys = buildSet {
        addAll(knownKeys)
        page.items.forEach { add(it.key) }
    }
    if (presentKeys.size >= page.total) return page

    val refs = try {
        favoriteFolderResourceIds(cookie, folderId)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        DiagnosticLogger.error(
            category = "favorites",
            name = "folder_ids_reconcile_failed",
            throwable = error,
        )
        throw BiliApiException("收藏夹内容索引加载失败，请稍后重试", error)
    }
    if (refs.isEmpty()) {
        throw BiliApiException("收藏夹内容索引为空，请稍后重试")
    }

    val missingRefs = refs.filterNot { ref -> "media:${ref.id}" in presentKeys }
    if (missingRefs.isEmpty()) return page
    val hydrated = try {
        favoriteFolderResourceInfos(cookie, missingRefs, page.page)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        // A resource can disappear between the ids and infos calls. Keep its slot visible as
        // an explicit "失效视频" placeholder; this is a known business outcome, not an empty
        // response fallback that would hide the folder's membership count.
        DiagnosticLogger.warning(
            category = "favorites",
            name = "folder_infos_reconcile_failed",
            fields = mapOf("exception" to error.javaClass.simpleName),
        )
        emptyList()
    }
    val hydratedByKey = hydrated.associateBy(FavoriteResource::key)
    val additions = missingRefs.mapIndexed { index, ref ->
        hydratedByKey["media:${ref.id}"]
            ?: favoriteResourcePlaceholder(ref, index = index, page = page.page)
    }
    return page.copy(
        items = (page.items + additions).distinctBy(FavoriteResource::key),
        total = maxOf(page.total, presentKeys.size + additions.size),
    )
}

internal fun BiliApiClient.searchMediaItemFromJson(item: JSONObject): SearchMediaItem? {
    val seasonId = item.optLong("season_id")
    if (seasonId <= 0) return null
    val episodeObjects = item.optJSONArray("eps")?.objects().orEmpty()
    val firstEpisode = episodeObjects.firstOrNull()
    val seasonTypeName = cleanText(item.optString("season_type_name", "影视"))
    val scoreData = item.optJSONObject("media_score")
    val score = scoreData?.optDouble("score", 0.0) ?: 0.0
    val badge = item.optJSONArray("badges")?.optJSONObject(0)?.optString("text").orEmpty()
    val colors = accentColors(seasonId.toString())
    val seasonType = item.optInt("season_type", item.optInt("media_type"))
    val areas = cleanText(item.optString("areas"))
    val styles = cleanText(item.optString("styles"))
    val description = cleanText(item.optString("desc"))
    val title = cleanText(item.optString("title"))
    val coverUrl = secureUrl(item.optString("cover").ifBlank {
        firstEpisode?.optString("cover").orEmpty()
    })
    val episodeCount = item.optInt("ep_size")
    val mainVideo = VideoItem(
        id = "search-media-$seasonId",
        title = title,
        subtitle = listOf(
            seasonTypeName,
            areas,
        ).filter(String::isNotBlank).joinToString(" · "),
        description = description,
        duration = cleanText(item.optString("index_show")).ifBlank {
            episodeCount.takeIf { it > 0 }?.let { "共${it}话" } ?: "立即观看"
        },
        category = seasonTypeName,
        views = if (score > 0) "%.1f分".format(score) else seasonTypeName,
        accentStart = colors.first,
        accentEnd = colors.second,
        videoUrl = "",
        coverUrl = coverUrl,
        epId = firstEpisode?.optLong("id") ?: 0,
        seasonId = seasonId,
        seasonType = seasonType,
        isPgc = true,
        officialSubtitle = description,
        badge = cleanText(badge),
        episodeCount = episodeCount,
    )
    val episodes = episodeObjects.mapNotNull { episode ->
        val episodeId = episode.optLong("id")
        if (episodeId <= 0) return@mapNotNull null
        val episodeLabel = cleanText(
            episode.optString("index_title").ifBlank { episode.optString("title") },
        ).ifBlank { (episodeObjects.indexOf(episode) + 1).toString() }
        mainVideo.copy(
            id = "search-media-$seasonId-ep-$episodeId",
            title = "$title $episodeLabel",
            duration = episodeLabel,
            coverUrl = secureUrl(episode.optString("cover")).ifBlank { coverUrl },
            epId = episodeId,
        )
    }
    return SearchMediaItem(
        video = mainVideo,
        typeLabel = seasonTypeName,
        areas = areas,
        styles = styles,
        releaseText = cleanText(item.optString("fix_pubtime_str")).ifBlank {
            item.optLong("pubtime").takeIf { it > 0 }?.let(::formatSearchReleaseDate).orEmpty()
        },
        episodeCount = episodeCount,
        cast = cleanText(item.optString("cv")).replace(Regex("\\s+"), " "),
        score = score,
        scoreUserCount = scoreData?.optLong("user_count") ?: 0,
        episodes = episodes,
    )
}
