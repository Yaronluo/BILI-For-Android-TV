package com.bili.tv.data

import com.bili.tv.model.AccountInfo
import com.bili.tv.model.CreatorCollection
import com.bili.tv.model.CreatorProfile
import com.bili.tv.model.DynamicFeedItem
import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.FollowedCreator
import com.bili.tv.model.QrLoginInfo
import com.bili.tv.model.QrPollResult
import com.bili.tv.model.SearchMediaItem
import com.bili.tv.model.SearchOverview
import com.bili.tv.model.SearchUserItem
import com.bili.tv.model.VideoItem
import com.bili.tv.model.usableBvid
import com.bili.tv.model.VideoPage
import com.bili.tv.diagnostics.DiagnosticLogger
import java.io.InterruptedIOException
import java.io.IOException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

object BiliApiClient {
    internal val watchedProgressPattern by lazy {
        Regex("(?:看到|观看至|已看至|已观看至).*?(\\d{1,3}:[0-5]\\d(?::[0-5]\\d)?)")
    }
    private const val DANMAKU_REQUEST_ATTEMPTS = 3
    private const val DANMAKU_RETRY_DELAY_MS = 250L
    internal const val API_BASE = "https://api.bilibili.com"
    internal const val APP_API_BASE = "https://app.bilibili.com"
    private const val PASSPORT_BASE = "https://passport.bilibili.com"
    private const val SEARCH_BASE = "https://s.search.bilibili.com"
    internal const val LIVE_API_BASE = "https://api.live.bilibili.com"
    internal const val WEB_REFERER = "https://www.bilibili.com/"
    internal const val LIVE_REFERER = "https://live.bilibili.com/"
    internal const val SPACE_REFERER_BASE = "https://space.bilibili.com"
    private const val LIVE_ROOM_PAGE_SIZE = 12
    private const val MAX_PAGED_REQUESTS = 100
    private const val APP_KEY = "1d8b6e7d45233436"
    private const val APP_SIGNING_SECRET = "560c52ccd288fed045859ed18bffd973"
    private const val APP_BUILD = "8000000"
    private const val COMPATIBILITY_QUALITY_ID = 64
    internal const val APP_USER_AGENT = "Mozilla/5.0 BiliDroid/8.0.0 (bbcallen@gmail.com)"
    internal const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val mixinKeyEncTab = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    private const val WBI_KEY_TTL_MS = 30L * 60_000L
    private const val API_CACHE_MAX_ENTRIES = 512

    @Volatile
    private var cachedWbiKey: String? = null

    @Volatile
    private var cachedWbiKeyAtMs: Long = 0L

    @Volatile
    private var cachedGuestCookie: String = ""

    internal val creatorAppCursors = ConcurrentHashMap<CreatorAppCursorKey, Long>()
    internal val pgcRatingCache = ConcurrentHashMap<Long, String>()
    internal val pgcSeasonCardMetadataCache = ConcurrentHashMap<Long, PgcSeasonCardMetadata>()
    private val wbiKeyMutex = Mutex()
    private val guestCookieMutex = Mutex()

    internal fun <K : Any, V : Any> ConcurrentHashMap<K, V>.putBounded(key: K, value: V) {
        if (size >= API_CACHE_MAX_ENTRIES && !containsKey(key)) clear()
        this[key] = value
    }
    internal val numericHtmlEntity = Regex("&#(x[0-9A-Fa-f]+|\\d+);")

    private data class ActionSession(
        val cookie: String,
        val referer: String,
    )

    internal data class FavoriteResourceRef(
        val id: Long,
        val type: Int,
        val bvid: String,
    )

    internal data class LiveStreamVariant(
        val protocol: String,
        val format: String,
        val quality: Int,
        val acceptedQualities: List<Int>,
        val urls: List<String>,
    )

    data class PgcTabModule(
        val title: String,
        val style: String,
        val videos: List<VideoItem>,
    )

    data class PgcTabPage(
        val modules: List<PgcTabModule>,
        val nextCursor: Int,
        val hasMore: Boolean,
    )

    /** Static season metadata used by the Mine followed-Bangumi poster cards. */
    internal data class PgcSeasonCardMetadata(
        val episodeCount: Int = 0,
        val badge: String = "",
        val episodes: List<PgcSeasonCardEpisode> = emptyList(),
    )

    internal data class PgcSeasonCardEpisode(
        val epId: Long,
        val label: String,
        val durationSeconds: Long,
    )

    data class PgcIndexOption(
        val keyword: String,
        val name: String,
    )

    data class PgcIndexFilter(
        val field: String,
        val name: String,
        val options: List<PgcIndexOption>,
    )

    data class PgcIndexOrder(
        val field: String,
        val name: String,
        val sort: String,
    )

    data class PgcIndexConditions(
        val filters: List<PgcIndexFilter>,
        val orders: List<PgcIndexOrder>,
    )

    data class PgcIndexResultPage(
        val videos: List<VideoItem>,
        val page: Int,
        val hasMore: Boolean,
        val total: Int,
    )

    data class SearchVideoPage(
        val items: List<VideoItem>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val totalPages: Int,
        val hasMore: Boolean,
    )

    data class SearchMediaPage(
        val items: List<SearchMediaItem>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val totalPages: Int,
        val hasMore: Boolean,
    )

    data class FavoriteFolderListPage(
        val items: List<FavoriteFolder>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val hasMore: Boolean,
    )

    data class FavoriteResourcePage(
        val items: List<FavoriteResource>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val hasMore: Boolean,
    ) {
        val playableVideos: List<VideoItem>
            get() = items.mapNotNull { resource ->
                resource.video.takeIf { resource.isPlayable }
            }
    }

    data class DanmakuItem(
        val id: Long,
        val timeMs: Long,
        val mode: Int,
        val fontSize: Int,
        val color: Long,
        val text: String,
        val colorful: Int = 0,
    )

    data class PlaybackQuality(
        val id: Int,
        val label: String,
        val detail: String = "",
    )

    enum class PlaybackDynamicRange {
        SDR,
        HDR,
        DOLBY_VISION,
    }

    data class PlaybackRepresentation(
        val videoCodec: VideoCodec,
        val width: Int = 0,
        val height: Int = 0,
        val frameRate: Float = 0f,
        val dynamicRange: PlaybackDynamicRange = PlaybackDynamicRange.SDR,
    )

    enum class PlaybackSkipType {
        OPENING,
        ENDING,
    }

    data class PlaybackSkipSegment(
        val startMs: Long,
        val endMs: Long,
        val type: PlaybackSkipType,
    )

    /**
     * One official subtitle track as listed in the player payload's data.subtitle.subtitles
     * (UGC x/player/wbi/v2) or the PGC result.subtitle subtree. Only official tracks are ever
     * surfaced — no third-party services, OCR, recognition or translation.
     */
    data class SubtitleTrack(
        val id: String,
        val lan: String,
        val lanDoc: String,
        val url: String,
    )

    /** One official subtitle cue; the interval is half-open [fromMs, toMs). */
    data class SubtitleCue(
        val fromMs: Long,
        val toMs: Long,
        val content: String,
    )

    /** The media type and actual quality belong to a route, not just to its URL. */
    data class PlaybackVideoRoute(
        val url: String,
        val mimeType: String,
        val quality: PlaybackQuality,
    )

    data class PlaybackSource(
        val url: String,
        val audioUrl: String? = null,
        val videoBackupUrls: List<String> = emptyList(),
        val audioBackupUrls: List<String> = emptyList(),
        val videoMimeType: String? = null,
        val audioMimeType: String? = null,
        val videoCodec: VideoCodec = VideoCodec.AUTO,
        val quality: PlaybackQuality,
        val availableQualities: List<PlaybackQuality>,
        val skipSegments: List<PlaybackSkipSegment> = emptyList(),
        val isPreview: Boolean = false,
        val declaredDurationMs: Long = 0L,
        val accountLoggedIn: Boolean? = null,
        val realVip: Boolean? = null,
        val requestedQualityId: Int = 0,
        val deviceQualityFallback: Boolean = false,
        val videoRoutes: List<PlaybackVideoRoute> = emptyList(),
        /** Last-resort progressive MP4 source used when DASH routes keep returning HTTP 403/5xx. */
        val compatibilityFallback: Boolean = false,
        /** Stable byte-stream identity used to verify silent mid-playback URL refreshes. */
        val videoTrackSignature: String? = null,
        val audioTrackSignature: String? = null,
    )

    data class LiveRoomPage(
        val items: List<VideoItem>,
        val page: Int,
        val hasMore: Boolean,
    )

    data class DynamicFeedPage(
        val items: List<DynamicFeedItem>,
        val nextOffset: String,
        val hasMore: Boolean,
    )

    data class DynamicUpItem(
        val mid: Long,
        val name: String,
        val avatarUrl: String,
        val hasUpdate: Boolean,
    )

    data class FollowedCreatorsPage(
        val items: List<FollowedCreator>,
        val page: Int,
        val hasMore: Boolean,
        val total: Int,
    )

    data class CreatorVideosPage(
        val items: List<VideoItem>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val hasMore: Boolean,
    )

    data class PgcDetailStats(
        val releaseText: String = "",
        val views: String = "0",
        val favorites: String = "0",
        val rating: String = "",
        val likes: String = "0",
        val coins: String = "0",
    )

    data class VideoEngagementState(
        val liked: Boolean = false,
        val coinCount: Int = 0,
        val favoriteFolderIds: Set<Long> = emptySet(),
    ) {
        val favorited: Boolean
            get() = favoriteFolderIds.isNotEmpty()
    }

    data class FavoriteFolderOption(
        val id: Long,
        val title: String,
        val mediaCount: Int,
        val selected: Boolean,
    )

    data class PgcDetailPage(
        val video: VideoItem,
        val episodes: List<VideoItem>,
        val series: List<VideoItem>,
        val stats: PgcDetailStats,
        val isFollowing: Boolean = false,
        val resumeEpId: Long = 0L,
        val resumePositionMs: Long = 0L,
    )

    /** Cursor returned by the history endpoint; business is part of the server cursor contract. */
    internal data class HistoryCursor(
        val max: Long = 0L,
        val business: String = "",
        val viewAt: Long = 0L,
    ) {
        fun encode(): String = "$max:$business:$viewAt"

        companion object {
            fun decode(value: String): HistoryCursor {
                if (value.isBlank()) return HistoryCursor()
                val parts = value.split(':', limit = 3)
                return if (parts.size >= 3) {
                    HistoryCursor(
                        max = parts[0].toLongOrNull() ?: 0L,
                        business = parts[1],
                        viewAt = parts[2].toLongOrNull() ?: 0L,
                    )
                } else {
                    // Accept the old max:view_at format once so an already-running TV build can
                    // continue loading its retained cursor after this update.
                    HistoryCursor(
                        max = parts.getOrNull(0)?.toLongOrNull() ?: 0L,
                        viewAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L,
                    )
                }
            }
        }
    }

    data class CreatorCollectionVideosPage(
        val items: List<VideoItem>,
        val page: Int,
        val pageSize: Int,
        val total: Int,
        val hasMore: Boolean,
    )

    suspend fun recommended(page: Int = 1, pageSize: Int = 24): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "recommended", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            val body = getJsonTextWithTimeoutRetry(
                "$API_BASE/x/web-interface/index/top/feed/rcmd?ps=$pageSize&fresh_idx=$page",
                operation = "recommended",
            )
            withContext(Dispatchers.Default) { decodeRecommended(body) }
        }
    }

    suspend fun popular(page: Int = 1, pageSize: Int = 24): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "popular", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            val body = getJsonTextWithTimeoutRetry(
                "$API_BASE/x/web-interface/popular?pn=$page&ps=$pageSize",
                operation = "popular",
            )
            withContext(Dispatchers.Default) { decodePopular(body) }
        }
    }

    suspend fun popularSeries(): List<PopularSeries> {
        val root = checked(getJson("$API_BASE/x/web-interface/popular/series/list"))
        return root.getJSONObject("data").getJSONArray("list").objects().map {
            PopularSeries(it.getInt("number"), cleanText(it.optString("name")))
        }
    }

    suspend fun popularCatalog(
        section: PopularSection,
        page: Int = 1,
        series: Int = 0,
        category: PopularRankingCategory = popularRankingCategories.first(),
        cookie: String = "",
    ): PopularPage {
        val url = when (section) {
            PopularSection.All -> "$API_BASE/x/web-interface/popular?pn=$page&ps=24"
            PopularSection.Weekly -> {
                require(series > 0) { "请选择每周必看的期数" }
                "$API_BASE/x/web-interface/popular/series/one?number=$series&web_location=333.934"
            }
            PopularSection.Precious -> "$API_BASE/x/web-interface/popular/precious"
            PopularSection.Ranking -> when (category.seasonType) {
                1 -> "$API_BASE/pgc/web/rank/list?day=3&season_type=1"
                2, 3, 4, 5, 7 -> "$API_BASE/pgc/season/rank/web/list?day=3&season_type=${category.seasonType}"
                else -> "$API_BASE/x/web-interface/ranking/v2?rid=${category.rid}&type=all"
            }
        }
        // The official weekly page signs its query with WBI, including web_location.
        // Sign after session setup, which can refresh the navigation response's WBI key.
        suspend fun loadPublic(requestCookie: String): PopularPage = withPublicSession(requestCookie) { sessionCookie ->
            val requestUrl = if (section == PopularSection.Weekly) {
                "$API_BASE/x/web-interface/popular/series/one?" + signedWbiQuery(
                    mapOf("number" to series.toString(), "web_location" to "333.934"),
                    cookie = sessionCookie,
                )
            } else url
            val body = getJsonTextWithTimeoutRetry(
                requestUrl,
                cookie = sessionCookie,
                referer = if (section == PopularSection.Weekly) "${WEB_REFERER}v/popular/weekly" else WEB_REFERER,
                operation = "popularCatalog",
            )
            withContext(Dispatchers.Default) { decodePopularCatalog(body, section, category.seasonType) }
        }
        return try {
            loadPublic(cookie)
        } catch (error: Throwable) {
            // These are public, non-personalized lists. A restricted login cookie must not hide
            // a list that the official endpoint can still serve to a fresh public session.
            if (cookie.isBlank() || !error.isGuestRiskControl()) throw error
            loadPublic("")
        }
    }

    internal fun decodePopularCatalog(body: String, section: PopularSection, seasonType: Int = 0): PopularPage {
        val root = checked(JSONObject(body))
        val data = root.optJSONObject("data") ?: root.optJSONObject("result")
            ?: throw BiliApiException("热门接口未返回数据")
        val videos = data.getJSONArray("list").objects().mapIndexed { index, item ->
            val video = if (section == PopularSection.Ranking && seasonType > 0) pgcVideo(item, seasonType).copy(
                landscapeCoverUrl = secureUrl(item.optString("ss_horizontal_cover")).ifBlank {
                    secureUrl(item.optJSONObject("new_ep")?.optString("cover").orEmpty())
                },
                duration = item.optJSONObject("new_ep")?.optString("index_show").orEmpty(),
                views = formatCount(item.optJSONObject("stat")?.optLong("view") ?: 0L),
                danmaku = formatCount(item.optJSONObject("stat")?.optLong("danmaku") ?: 0L),
            ) else archiveVideo(item)
            val reason = item.optJSONObject("rcmd_reason")?.optString("content")
                ?: item.optString("rcmd_reason")
            video.copy(
                popularReason = cleanText(when (section) {
                    PopularSection.Precious -> item.optString("achievement")
                    PopularSection.Weekly -> reason
                    else -> ""
                }),
                popularRank = if (section == PopularSection.Ranking) index + 1 else 0,
            )
        }
        return PopularPage(
            videos = videos,
            hasMore = section == PopularSection.All && !data.optBoolean("no_more", videos.size < 24),
            note = cleanText(data.optString("reminder", data.optString("note", data.optString("explain")))),
            label = cleanText(data.optJSONObject("config")?.optString("label").orEmpty()),
        )
    }

    suspend fun liveRooms(page: Int = 1): LiveRoomPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "liveRooms", mapOf("pageNum" to page)) {
            val body = getJsonTextWithTimeoutRetry(
                "$LIVE_API_BASE/xlive/web-interface/v1/webMain/getMoreRecList" +
                    "?platform=web&page=${page.coerceAtLeast(1)}",
                referer = LIVE_REFERER,
                operation = "live_rooms",
            )
            decodeLiveRoomPage(body, requestedPage = page)
        }
    }

    suspend fun liveAreaRooms(
        parentAreaId: Int,
        page: Int = 1,
    ): LiveRoomPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "liveAreaRooms", mapOf("pageNum" to page)) {
            require(parentAreaId > 0) { "直播分区无效" }
            val requestedPage = page.coerceAtLeast(1)
            val body = getJsonTextWithTimeoutRetry(
                "$LIVE_API_BASE/room/v3/area/getRoomList" +
                    "?platform=web&parent_area_id=$parentAreaId&area_id=0" +
                    "&sort_type=online&page=$requestedPage&page_size=$LIVE_ROOM_PAGE_SIZE",
                referer = LIVE_REFERER,
                operation = "live_area_rooms",
            )
            decodeLiveRoomPage(body, requestedPage = requestedPage)
        }
    }

    suspend fun followedLiveRooms(cookie: String, page: Int = 1): LiveRoomPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "followedLiveRooms", mapOf("pageNum" to page)) {
            if (cookie.isBlank()) {
                return@operation LiveRoomPage(emptyList(), page.coerceAtLeast(1), hasMore = false)
            }
            val requestedPage = page.coerceAtLeast(1)
            val body = getJsonTextWithTimeoutRetry(
                "$LIVE_API_BASE/xlive/web-ucenter/user/following" +
                    "?page=$requestedPage&page_size=$LIVE_ROOM_PAGE_SIZE",
                cookie = cookie,
                referer = LIVE_REFERER,
                operation = "followed_live_rooms",
            )
            val pageResult = decodeLiveRoomPage(body, requestedPage = requestedPage, liveOnly = true)
            if (pageResult.items.none(::needsLiveRoomDetails)) return@operation pageResult

            val hydratedItems = coroutineScope {
                pageResult.items.map { room ->
                    async {
                        if (!needsLiveRoomDetails(room)) return@async room
                        runCatching {
                            val detailsBody = getJsonTextWithTimeoutRetry(
                                "$LIVE_API_BASE/room/v1/Room/get_info?room_id=${room.liveRoomId}",
                                cookie = cookie,
                                referer = "$LIVE_REFERER${room.liveRoomId}",
                                operation = "followed_live_room_info",
                            )
                            mergeLiveRoomDetails(room, detailsBody)
                        }.getOrDefault(room)
                    }
                }.awaitAll()
            }
            pageResult.copy(items = hydratedItems)
        }
    }

    internal fun decodeLiveRoomPage(
        body: String,
        requestedPage: Int = 1,
        liveOnly: Boolean = false,
    ): LiveRoomPage {
        val root = checked(JSONObject(body))
        val data = root.requiredObject("data", "直播列表")
        val roomArray = data.optJSONArray("recommend_room_list")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("items")
            ?: throw BiliApiException("直播列表接口返回数据异常，请稍后重试")
        val rooms = roomArray.objects()
            .filter { item ->
                if (!liveOnly) return@filter true
                val room = item.optJSONObject("room_info")
                room?.optInt("live_status") == 1 ||
                    item.optInt("live_status") == 1 ||
                    room?.optBoolean("status") == true ||
                    item.optBoolean("status")
            }
            .mapNotNull(::liveRoomVideo)
            .distinctBy(VideoItem::liveRoomId)
        val requested = requestedPage.coerceAtLeast(1)
        val total = data.optInt("count", data.optInt("total"))
        val totalPages = data.optInt("total_page")
        val hasMore = when {
            data.has("has_more") -> jsonFlag(data, "has_more")
            totalPages > 0 -> requested < totalPages
            total > 0 -> requested * LIVE_ROOM_PAGE_SIZE < total
            else -> roomArray.length() >= LIVE_ROOM_PAGE_SIZE
        }
        return LiveRoomPage(
            items = rooms,
            page = requested,
            hasMore = hasMore,
        )
    }

    internal fun mergeLiveRoomDetails(room: VideoItem, body: String): VideoItem {
        val data = checked(JSONObject(body)).optJSONObject("data") ?: return room
        val watched = firstNonBlank(
            data.optJSONObject("watched_show")?.optString("text_small"),
            data.optString("text_small"),
        )
        val cover = firstNonBlank(
            data.optString("cover"),
            data.optString("user_cover"),
            data.optString("cover_from_user"),
            data.optString("room_cover"),
            data.optString("keyframe"),
        )
        val online = data.optLong("online")
        return room.copy(
            coverUrl = room.coverUrl.ifBlank { secureUrl(cover) },
            views = if (room.views.isBlank() || room.views == "0") {
                watched.ifBlank { formatCount(online) }
            } else {
                room.views
            },
        )
    }

    suspend fun livePlaySource(
        roomId: Long,
        cookie: String = "",
        requestedQuality: Int = 10_000,
    ): PlaybackSource {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "livePlaySource") {
            require(roomId > 0L) { "直播房间号无效" }
            val body = getJsonTextWithTimeoutRetry(
                "$LIVE_API_BASE/xlive/web-room/v2/index/getRoomPlayInfo" +
                    "?room_id=$roomId&protocol=0,1&format=0,1,2&codec=0" +
                    "&qn=$requestedQuality&platform=web&ptype=8",
                cookie = cookie,
                referer = "$LIVE_REFERER$roomId",
                operation = "live_play_source",
            )
            decodeLivePlaySource(body, requestedQuality)
        }
    }

    internal fun decodeLivePlaySource(
        body: String,
        requestedQuality: Int = 10_000,
    ): PlaybackSource {
        val data = checked(JSONObject(body)).optJSONObject("data")
            ?: throw BiliApiException("直播接口没有返回房间信息")
        if (data.optInt("live_status") != 1) {
            throw BiliApiException("当前直播已经结束")
        }
        val variants = buildList {
            data.optJSONObject("playurl_info")
                ?.optJSONObject("playurl")
                ?.optJSONArray("stream")
                ?.objects()
                .orEmpty()
                .forEach { stream ->
                    val protocol = stream.optString("protocol_name")
                    stream.optJSONArray("format")?.objects().orEmpty().forEach { format ->
                        val formatName = format.optString("format_name")
                        format.optJSONArray("codec")?.objects().orEmpty().forEach { codec ->
                            if (codec.optString("codec_name") != "avc") return@forEach
                            val baseUrl = codec.optString("base_url")
                            if (baseUrl.isBlank()) return@forEach
                            val urls = codec.optJSONArray("url_info")
                                ?.objects()
                                .orEmpty()
                                .mapNotNull { urlInfo ->
                                    val host = secureUrl(urlInfo.optString("host"))
                                    if (host.isBlank()) return@mapNotNull null
                                    host.trimEnd('/') + baseUrl + urlInfo.optString("extra")
                                }
                                .distinct()
                            if (urls.isNotEmpty()) {
                                add(
                                    LiveStreamVariant(
                                        protocol = protocol,
                                        format = formatName,
                                        quality = codec.optInt("current_qn", requestedQuality),
                                        acceptedQualities = codec.optJSONArray("accept_qn")
                                            ?.intValues()
                                            .orEmpty(),
                                        urls = urls,
                                    ),
                                )
                            }
                        }
                    }
                }
        }.sortedWith(
            compareBy<LiveStreamVariant> { variant ->
                when {
                    variant.protocol == "http_hls" && variant.format == "fmp4" -> 0
                    variant.protocol == "http_hls" && variant.format == "ts" -> 1
                    variant.protocol == "http_stream" && variant.format == "flv" -> 2
                    else -> 3
                }
            }.thenByDescending(LiveStreamVariant::quality),
        )
        val selected = variants.firstOrNull()
            ?: throw BiliApiException("直播接口没有返回兼容的 AVC 播放地址")
        val availableQualityIds = variants
            .flatMap { it.acceptedQualities + it.quality }
            .distinct()
            .sortedDescending()
        val actualQuality = PlaybackQuality(selected.quality, liveQualityLabel(selected.quality))
        val routes = variants.flatMap { variant ->
            variant.urls.map { url ->
                PlaybackVideoRoute(
                    url = url,
                    mimeType = if (variant.protocol == "http_hls") "application/x-mpegURL" else "video/x-flv",
                    quality = PlaybackQuality(variant.quality, liveQualityLabel(variant.quality)),
                )
            }
        }.distinctBy(PlaybackVideoRoute::url)
        return PlaybackSource(
            url = selected.urls.first(),
            videoBackupUrls = routes.drop(1).map(PlaybackVideoRoute::url),
            videoMimeType = if (selected.protocol == "http_hls") {
                "application/x-mpegURL"
            } else {
                "video/x-flv"
            },
            quality = actualQuality,
            availableQualities = availableQualityIds.map { PlaybackQuality(it, liveQualityLabel(it)) },
            videoRoutes = routes,
        )
    }

    internal fun decodeRecommended(body: String): List<VideoItem> =
        checked(JSONObject(body))
            .optJSONObject("data")
            ?.optJSONArray("item")
            ?.objects()
            .orEmpty()
            .filter { it.optString("goto") == "av" && it.optString("bvid").isNotBlank() }
            .map(::archiveVideo)

    internal fun decodePopular(body: String): List<VideoItem> =
        checked(JSONObject(body))
            .optJSONObject("data")
            ?.optJSONArray("list")
            ?.objects()
            .orEmpty()
            .map(::archiveVideo)

    suspend fun searchVideoPage(
        keyword: String,
        page: Int = 1,
        cookie: String = "",
    ): SearchVideoPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "searchVideoPage", mapOf("pageNum" to page)) {
            val pageSize = 20
            if (keyword.isBlank()) {
                val items = popular(page = page, pageSize = pageSize)
                return@operation SearchVideoPage(
                    items = items,
                    page = page,
                    pageSize = pageSize,
                    total = items.size,
                    totalPages = page,
                    hasMore = items.size >= pageSize,
                )
            }
            return@operation withPublicSession(cookie) { requestCookie ->
                val signed = signedWbiQuery(
                    parameters = linkedMapOf(
                        "keyword" to keyword,
                        "search_type" to "video",
                        "page" to page.toString(),
                        "page_size" to pageSize.toString(),
                        "order" to "totalrank",
                    ),
                    cookie = requestCookie,
                )
                val body = getJsonText(
                    "$API_BASE/x/web-interface/wbi/search/type?$signed",
                    cookie = requestCookie,
                )
                decodeSearchVideoPage(body, requestedPage = page, requestedPageSize = pageSize)
            }
        }
    }

    /**
     * Decodes both the video items and Bilibili's pagination metadata. Search pages can contain
     * fewer than [requestedPageSize] usable archives even when later pages still exist, so item
     * count alone must never be treated as the authoritative end-of-results signal.
     */
    internal fun decodeSearchVideoPage(
        body: String,
        requestedPage: Int = 1,
        requestedPageSize: Int = 20,
    ): SearchVideoPage {
        val data = checked(JSONObject(body)).requiredObject("data", "视频搜索")
        val result = data.requiredArray("result", "视频搜索")
        val items = result
            .objects()
            .filter { it.optString("bvid").isNotBlank() }
            .map(::archiveVideo)
        val responsePage = data.optInt("page", requestedPage)
            .takeIf { it > 0 }
            ?: requestedPage
        val responsePageSize = data.optInt(
            "pagesize",
            data.optInt("page_size", requestedPageSize),
        ).takeIf { it > 0 } ?: requestedPageSize
        val total = data.optInt(
            "numResults",
            data.optInt("num_results", 0),
        ).coerceAtLeast(0)
        val reportedPages = data.optInt(
            "numPages",
            data.optInt("num_pages", 0),
        ).coerceAtLeast(0)
        val calculatedPages = if (total > 0) {
            (total + responsePageSize - 1) / responsePageSize
        } else {
            0
        }
        val totalPages = reportedPages.takeIf { it > 0 } ?: calculatedPages
        val hasMore = pageHasMore(
            responsePage = responsePage,
            responsePageSize = responsePageSize,
            total = total,
            totalPages = totalPages,
            reportedHasMore = data.takeIf { it.has("has_more") }
                ?.let { jsonFlag(it, "has_more") },
            itemCount = result.length(),
        )
        return SearchVideoPage(
            items = items,
            page = responsePage,
            pageSize = responsePageSize,
            total = total,
            totalPages = totalPages,
            hasMore = hasMore,
        )
    }

    suspend fun hotSearches(limit: Int = 12): List<String> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "hotSearches", mapOf("limit" to limit)) {
            val root = checked(getJson("$SEARCH_BASE/main/hotword?limit=$limit"))
            return@operation root.requiredArray("list", "热搜")
                .objects()
                .map { item ->
                    cleanText(item.optString("show_name").ifBlank { item.optString("keyword") })
                }
                .filter(String::isNotBlank)
                .distinct()
                .take(limit)
        }
    }

    suspend fun searchOverview(keyword: String, cookie: String = ""): SearchOverview {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "searchOverview") {
            val normalizedKeyword = cleanText(keyword).trim()
            if (normalizedKeyword.isBlank()) return@operation SearchOverview()
            return@operation withPublicSession(cookie) { requestCookie ->
                coroutineScope {
                    // The user overview snippet plus the two PGC category pages are fetched
                    // concurrently. Each is isolated: a failing bangumi/film request must not
                    // wipe the other category or the ordinary video results.
                    val users = async {
                        captureSearchSection { searchOverviewUsers(normalizedKeyword, requestCookie) }
                    }
                    val bangumi = async {
                        captureSearchSection {
                            searchMediaPage(normalizedKeyword, "media_bangumi", cookie = requestCookie)
                        }
                    }
                    val films = async {
                        captureSearchSection {
                            searchMediaPage(normalizedKeyword, "media_ft", cookie = requestCookie)
                        }
                    }
                    val usersResult = users.await()
                    val bangumiResult = bangumi.await()
                    val filmsResult = films.await()
                    val bangumiPage = bangumiResult.getOrElse { SearchMediaPage(emptyList(), 1, 20, 0, 0, false) }
                    val filmPage = filmsResult.getOrElse { SearchMediaPage(emptyList(), 1, 20, 0, 0, false) }
                    SearchOverview(
                        users = usersResult.getOrElse { emptyList() },
                        bangumi = bangumiPage.items,
                        films = filmPage.items,
                        usersError = usersResult.exceptionOrNull()?.userMessage("用户搜索"),
                        bangumiError = bangumiResult.exceptionOrNull()?.userMessage("番剧搜索"),
                        filmsError = filmsResult.exceptionOrNull()?.userMessage("影视搜索"),
                        bangumiPage = bangumiPage.page,
                        bangumiTotal = bangumiPage.total,
                        bangumiHasMore = bangumiPage.hasMore,
                        filmsPage = filmPage.page,
                        filmsTotal = filmPage.total,
                        filmsHasMore = filmPage.hasMore,
                    )
                }
            }
        }
    }

    /**
     * Fetches one page of a PGC search category (media_bangumi / media_ft) from the signed WBI
     * type endpoint. Relevance is decided by Bilibili's own ranking/aliases; no local keyword-title
     * filter is applied. Decoding is delegated to the pure page parser so pagination metadata is
     * retained instead of silently limiting the category to its first page.
     */
    suspend fun searchMediaPage(
        keyword: String,
        resultType: String,
        page: Int = 1,
        pageSize: Int = 20,
        cookie: String = "",
    ): SearchMediaPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "searchMediaPage", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            val normalizedKeyword = cleanText(keyword).trim()
            if (normalizedKeyword.isBlank()) return@operation SearchMediaPage(emptyList(), page, pageSize, 0, 0, false)
            return@operation withPublicSession(cookie) { requestCookie ->
                val signed = signedWbiQuery(
                    parameters = linkedMapOf(
                        "keyword" to normalizedKeyword,
                        "search_type" to resultType,
                        "page" to page.toString(),
                        "page_size" to pageSize.toString(),
                        "order" to "totalrank",
                    ),
                    cookie = requestCookie,
                )
                val body = getJsonText(
                    "$API_BASE/x/web-interface/wbi/search/type?$signed",
                    cookie = requestCookie,
                )
                decodeSearchMediaPage(body, requestedPage = page, requestedPageSize = pageSize)
            }
        }
    }

    /**
     * Pure decode of one /x/web-interface/wbi/search/type response into distinct search media
     * items, shared by every PGC category ([searchMedia]) and directly testable with fixtures.
     * Keeps every parsed season (no overview take(4), no keyword-title filter) and deduplicates
     * by seasonId.
     */
    internal fun decodeSearchMediaResult(body: String): List<SearchMediaItem> {
        return decodeSearchMediaPage(body).items
    }

    internal fun decodeSearchMediaPage(
        body: String,
        requestedPage: Int = 1,
        requestedPageSize: Int = 20,
    ): SearchMediaPage {
        val data = checked(JSONObject(body)).requiredObject("data", "搜索分类")
        val responsePage = data.optInt("page", requestedPage).takeIf { it > 0 } ?: requestedPage
        val responsePageSize = data.optInt(
            "pagesize",
            data.optInt("page_size", requestedPageSize),
        ).takeIf { it > 0 } ?: requestedPageSize
        val total = data.optInt(
            "numResults",
            data.optInt("num_results", 0),
        ).coerceAtLeast(0)
        val reportedPages = data.optInt(
            "numPages",
            data.optInt("num_pages", 0),
        ).coerceAtLeast(0)
        val reportedHasMore = data.takeIf { it.has("has_more") }
            ?.let { jsonFlag(it, "has_more") }
        // Bilibili omits result entirely for a valid zero-match category (for example an anime
        // search with only film matches). Missing result is an error only when the response also
        // lacks the metadata that proves this is an empty page.
        val result = data.optJSONArray("result") ?: if (
            total == 0 &&
            reportedPages == 0 &&
            reportedHasMore != true &&
            (data.has("numResults") || data.has("num_results") ||
                data.has("numPages") || data.has("num_pages") || data.has("has_more"))
        ) {
            JSONArray()
        } else {
            throw BiliApiException("搜索分类接口返回数据异常，请稍后重试")
        }
        val items = ArrayList<SearchMediaItem>(result.length())
        for (index in 0 until result.length()) {
            items += searchMediaItemFromJson(result.optJSONObject(index) ?: continue) ?: continue
        }
        val calculatedPages = if (total > 0) {
            (total + responsePageSize - 1) / responsePageSize
        } else {
            0
        }
        val totalPages = reportedPages.takeIf { it > 0 } ?: calculatedPages
        val hasMore = pageHasMore(
            responsePage = responsePage,
            responsePageSize = responsePageSize,
            total = total,
            totalPages = totalPages,
            reportedHasMore = reportedHasMore,
            itemCount = result.length(),
        )
        return SearchMediaPage(
            items = items.distinctBy { it.video.seasonId },
            page = responsePage,
            pageSize = responsePageSize,
            total = total,
            totalPages = totalPages,
            hasMore = hasMore,
        )
    }

    internal suspend fun searchOverviewUsers(
        normalizedKeyword: String,
        cookie: String,
    ): List<SearchUserItem> {
        val signed = signedWbiQuery(
            parameters = linkedMapOf(
                "keyword" to normalizedKeyword,
                "page" to "1",
            ),
            cookie = cookie,
        )
        val root = checked(
            getJson(
                "$API_BASE/x/web-interface/wbi/search/all/v2?$signed",
                cookie = cookie,
            ),
        )
        val data = root.requiredObject("data", "用户搜索")
        val userResult = data.requiredArray("result", "用户搜索")
            .objects()
            .firstOrNull { it.optString("result_type") == "bili_user" }
        return userResult
            ?.requiredArray("data", "用户搜索")
            ?.objects()
            .orEmpty()
            .mapNotNull { item ->
                val name = cleanText(item.optString("uname"))
                if (!name.matchesSearchName(normalizedKeyword)) return@mapNotNull null
                SearchUserItem(
                    mid = item.optLong("mid"),
                    name = name,
                    avatarUrl = secureUrl(item.optString("upic")),
                    signature = cleanText(item.optString("usign")),
                    fans = item.optLong("fans"),
                    videos = item.optInt("videos"),
                )
            }
            .take(4)
    }

    suspend fun pgcIndexConditions(seasonType: Int): PgcIndexConditions {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "pgcIndexConditions", mapOf("seasonType" to seasonType)) {
            val root = checked(
                getJson("$API_BASE/pgc/season/index/condition?season_type=$seasonType&type=1"),
            )
            val data = root.requiredObject("data", "番剧筛选条件")
            val filters = data.optJSONArray("filter")
                ?.objects()
                .orEmpty()
                .mapNotNull { filter ->
                    val field = filter.optString("field")
                    if (field.isBlank()) return@mapNotNull null
                    PgcIndexFilter(
                        field = field,
                        name = cleanText(filter.optString("name")),
                        options = filter.optJSONArray("values")
                            ?.objects()
                            .orEmpty()
                            .mapNotNull { option ->
                                val keyword = option.optString("keyword")
                                val name = cleanText(option.optString("name"))
                                if (keyword.isBlank() || name.isBlank()) null else PgcIndexOption(keyword, name)
                            },
                    )
                }
            val orders = data.optJSONArray("order")
                ?.objects()
                .orEmpty()
                .mapNotNull { order ->
                    val field = order.optString("field")
                    val name = cleanText(order.optString("name"))
                    if (field.isBlank() || name.isBlank()) return@mapNotNull null
                    PgcIndexOrder(
                        field = field,
                        name = name,
                        sort = order.optString("sort", "0").substringBefore(',').ifBlank { "0" },
                    )
                }
            PgcIndexConditions(filters = filters, orders = orders)
        }
    }

    suspend fun pgcIndexPage(
        seasonType: Int,
        page: Int = 1,
        pageSize: Int = 20,
        filters: Map<String, String> = emptyMap(),
        order: String = defaultPgcIndexOrder(seasonType),
        sort: String = "0",
        indexType: Int = defaultPgcIndexType(seasonType),
    ): PgcIndexResultPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "pgcIndexPage", mapOf("pageNum" to page, "pageSize" to pageSize, "seasonType" to seasonType)) {
            val parameters = linkedMapOf(
                "season_version" to "-1",
                "spoken_language_type" to "-1",
                "area" to "-1",
                "is_finish" to "-1",
                "copyright" to "-1",
                "season_status" to "-1",
                "season_month" to "-1",
                "year" to "-1",
                "release_date" to "-1",
                "style_id" to "-1",
                "producer_id" to "-1",
            ).apply { putAll(filters) }
            parameters["order"] = order
            parameters["st"] = indexType.toString()
            parameters["sort"] = sort
            parameters["page"] = page.toString()
            parameters["season_type"] = seasonType.toString()
            parameters["pagesize"] = pageSize.toString()
            parameters["type"] = "1"
            val query = parameters.entries.joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
            val root = checked(getJson("$API_BASE/pgc/season/index/result?$query"))
            val data = root.requiredObject("data", "番剧索引")
            val list = data.requiredArray("list", "番剧索引")
            val videos = withContext(Dispatchers.Default) {
                list.objects().map { pgcVideo(it, seasonType) }
            }
            return@operation PgcIndexResultPage(
                videos = videos,
                page = page,
                hasMore = pageHasMore(
                    responsePage = page,
                    responsePageSize = pageSize,
                    total = data.optInt("total", 0),
                    reportedHasMore = data.takeIf { it.has("has_next") }
                        ?.let { jsonFlag(it, "has_next") },
                    itemCount = list.length(),
                ),
                total = data.optInt("total", videos.size),
            )
        }
    }

    internal suspend fun pgcWebBanners(category: PgcBannerCategory): List<PgcWebBanner> {
        val experiment = category.experimentQuery
            .takeIf(String::isNotBlank)
            ?.let { "&$it" }
            .orEmpty()
        return parsePgcWebBanners(
            getJson("$API_BASE/pgc/page/web/v${category.version}?name=${category.page}$experiment"),
            category,
        ).also { require(it.isNotEmpty()) { "${category.label}暂无可用横幅" } }
    }

    /**
     * Reads the exact modules used by Bilibili's Windows desktop client.
     * The first request returns the fixed rows and the initial double-feed;
     * refresh requests continue only the vertically scrolling recommendation feed.
     */
    suspend fun pgcPcTab(
        isBangumi: Boolean,
        cursor: Int? = null,
        refresh: Boolean = false,
        cookie: String = "",
    ): PgcTabPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "pgcPcTab") {
            val tab = if (isBangumi) "bangumi" else "cinema"
            val url = buildString {
                append("$API_BASE/pgc/page/pc/$tab/tab?is_refresh=")
                append(if (refresh) 1 else 0)
                cursor?.let {
                    append("&cursor=")
                    append(it)
                }
            }
            val data = checked(getJson(url, cookie)).requiredObject("data", "番剧首页")
            val modules = data.requiredArray("modules", "番剧首页")
                .objects()
                .map { module ->
                    PgcTabModule(
                        title = cleanText(module.optString("title")),
                        style = module.optString("style"),
                        videos = module.optJSONArray("items")
                            ?.objects()
                            .orEmpty()
                            .filter { it.optLong("season_id") > 0L && it.optString("title").isNotBlank() }
                            .distinctBy { it.optLong("season_id") }
                            .map { item ->
                                pgcPcTabVideo(
                                    item = item,
                                    preferEpisodeCover = module.optString("style") in setOf(
                                        "follow",
                                        "double_feed",
                                    ),
                                    fallbackSeasonType = pgcModuleSeasonType(
                                        moduleTitle = cleanText(module.optString("title")),
                                        isBangumi = isBangumi,
                                    ),
                                )
                            },
                    )
                }
            return@operation PgcTabPage(
                modules = modules,
                nextCursor = data.optString("next_cursor").toIntOrNull()
                    ?: data.optInt("next_cursor", cursor ?: 0),
                hasMore = data.optInt("has_next", 0) == 1 || data.optBoolean("has_next", false),
            )
        }
    }

    suspend fun account(cookie: String, onIdentity: (AccountInfo) -> Unit = {}): AccountInfo? {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "account") {
            if (cookie.isBlank()) return@operation null
            val root = checked(
                JSONObject(
                    getJsonTextWithTimeoutRetry(
                        "$API_BASE/x/web-interface/nav",
                        cookie = cookie,
                        operation = "account_nav",
                    ),
                ),
            )
            val data = root.getJSONObject("data")
            if (!data.optBoolean("isLogin")) return@operation null
            val mid = data.optLong("mid")
            onIdentity(AccountInfo(mid, data.optString("uname", "B站用户"), secureUrl(data.optString("face")),
                data.optJSONObject("level_info")?.optInt("current_level") ?: 0,
                data.optJSONObject("vip_label")?.optString("text").orEmpty(), data.optDouble("money", 0.0), 0, 0, 0))
            val relation = runCatching {
                checked(getJson("$API_BASE/x/relation/stat?vmid=$mid", cookie = cookie))
                    .optJSONObject("data")
            }.getOrNull()
            val navigation = runCatching {
                checked(getJson("$API_BASE/x/space/navnum?mid=$mid", cookie = cookie))
                    .optJSONObject("data")
            }.getOrNull()
            return@operation AccountInfo(
                mid = mid,
                name = data.optString("uname", "B站用户"),
                avatarUrl = secureUrl(data.optString("face")),
                level = data.optJSONObject("level_info")?.optInt("current_level") ?: 0,
                vipLabel = data.optJSONObject("vip_label")?.optString("text").orEmpty(),
                coins = data.optDouble("money", 0.0),
                dynamicCount = navigation?.optInt("opus") ?: 0,
                following = relation?.optInt("following") ?: 0,
                followers = relation?.optInt("follower") ?: 0,
            )
        }
    }

    /** Loads every page of the user's created favorite folders. */
    suspend fun favoriteFolderCover(cookie: String, folderId: Long): String {
        if (cookie.isBlank() || folderId <= 0) return ""
        val root = checked(getJson("$API_BASE/x/v3/fav/folder/info?media_id=$folderId", cookie = cookie))
        return secureUrl(root.optJSONObject("data")?.optString("cover").orEmpty())
    }

    suspend fun favoriteFolders(cookie: String, mid: Long): List<FavoriteFolder> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "favoriteFolders") {
            if (cookie.isBlank() || mid <= 0L) return@operation emptyList()
            val folders = mutableListOf<FavoriteFolder>()
            val seenIds = mutableSetOf<Long>()
            val visitedPages = mutableSetOf<Int>()
            var page = 1
            var hasMore = true
            while (hasMore && page <= MAX_PAGED_REQUESTS && visitedPages.add(page)) {
                val result = favoriteFoldersPage(cookie, mid, page)
                if (result.items.isEmpty() && page == 1 && result.total > 0) {
                    throw BiliApiException("收藏夹接口返回内容不完整，请稍后重试")
                }
                val newFolders = result.items.filter { seenIds.add(it.id) }
                folders += newFolders
                hasMore = result.hasMore
                val nextPage = result.page + 1
                if (nextPage <= result.page) break
                page = nextPage
            }
            folders
        }
    }

    suspend fun favoriteFoldersPage(
        cookie: String,
        mid: Long,
        page: Int = 1,
        pageSize: Int = 50,
    ): FavoriteFolderListPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "favoriteFoldersPage", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            if (cookie.isBlank() || mid <= 0L) {
                return@operation FavoriteFolderListPage(emptyList(), page, pageSize, 0, hasMore = false)
            }
            val root = checked(
                getJson(
                    "$API_BASE/x/v3/fav/folder/created/list?up_mid=$mid&pn=$page&ps=$pageSize",
                    cookie = cookie,
                ),
            )
            return@operation decodeFavoriteFolderListPage(
                root = root,
                requestedPage = page,
                requestedPageSize = pageSize,
            )
        }
    }

    internal fun decodeFavoriteFolderListPage(
        body: String,
        requestedPage: Int = 1,
        requestedPageSize: Int = 50,
    ): FavoriteFolderListPage {
        return decodeFavoriteFolderListPage(
            root = checked(JSONObject(body)),
            requestedPage = requestedPage,
            requestedPageSize = requestedPageSize,
        )
    }

    private fun decodeFavoriteFolderListPage(
        root: JSONObject,
        requestedPage: Int,
        requestedPageSize: Int,
    ): FavoriteFolderListPage {
        val data = root.optJSONObject("data")
            ?: throw BiliApiException("收藏夹接口返回数据异常，请稍后重试")
        val responsePage = data.optInt("pn", data.optInt("page", requestedPage))
            .takeIf { it > 0 } ?: requestedPage
        val responsePageSize = data.optInt("ps", data.optInt("page_size", requestedPageSize))
            .takeIf { it > 0 } ?: requestedPageSize
        val total = data.optInt(
            "total",
            data.optInt("count", data.optJSONObject("info")?.optInt("total") ?: 0),
        )
            .coerceAtLeast(0)
        val list = data.requiredArray("list", "收藏夹列表")
        val items = list
            .objects()
            .map { folder ->
                FavoriteFolder(
                    id = folder.optLong("id", folder.optLong("fid")),
                    title = cleanText(folder.optString("title", "未命名收藏夹")),
                    mediaCount = folder.optInt("media_count"),
                    coverUrl = secureUrl(folder.optString("cover")),
                )
            }
            .filter { it.id > 0 }
            .distinctBy(FavoriteFolder::id)
        val hasMore = pageHasMore(
            responsePage = responsePage,
            responsePageSize = responsePageSize,
            total = total,
            reportedHasMore = data.takeIf { it.has("has_more") }
                ?.let { jsonFlag(it, "has_more") },
            itemCount = list.length(),
        )
        return FavoriteFolderListPage(items, responsePage, responsePageSize, total, hasMore)
    }

    suspend fun followedCreatorsPage(
        cookie: String,
        mid: Long,
        page: Int = 1,
        pageSize: Int = 30,
    ): FollowedCreatorsPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "followedCreatorsPage", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            if (cookie.isBlank() || mid <= 0L) {
                return@operation FollowedCreatorsPage(emptyList(), page, hasMore = false, total = 0)
            }
            val root = checked(
                getJson(
                    "$API_BASE/x/relation/followings?vmid=$mid&pn=$page&ps=$pageSize&order=desc",
                    cookie = cookie,
                ),
            )
            val data = root.requiredObject("data", "关注列表")
            val total = data.optInt("total")
            val list = data.requiredArray("list", "关注列表")
            val items = list
                .objects()
                .mapNotNull(::followedCreatorFromJson)
                .distinctBy(FollowedCreator::mid)
            return@operation FollowedCreatorsPage(
                items = items,
                page = page,
                hasMore = pageHasMore(
                    responsePage = page,
                    responsePageSize = pageSize,
                    total = total,
                    reportedHasMore = data.takeIf { it.has("has_more") }
                        ?.let { jsonFlag(it, "has_more") },
                    itemCount = list.length(),
                ),
                total = total,
            )
        }
    }

    internal fun followedCreatorFromJson(item: JSONObject): FollowedCreator? {
        val creatorMid = item.optLong("mid")
        if (creatorMid <= 0L) return null
        return FollowedCreator(
            mid = creatorMid,
            name = cleanText(item.optString("uname", "B站用户")),
            avatarUrl = secureUrl(item.optString("face")),
            signature = cleanText(item.optString("sign")),
        )
    }

    suspend fun favoriteFolderPage(
        cookie: String,
        folderId: Long,
        page: Int = 1,
        pageSize: Int = 20,
        knownKeys: Set<String> = emptySet(),
        knownTotal: Int = 0,
    ): FavoriteResourcePage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "favoriteFolderPage", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            if (cookie.isBlank() || folderId <= 0L) {
                return@operation FavoriteResourcePage(emptyList(), page, pageSize, 0, hasMore = false)
            }
            val root = checked(
                getJson(
                    "$API_BASE/x/v3/fav/resource/list?media_id=$folderId&pn=$page&ps=$pageSize&platform=web",
                    cookie = cookie,
                ),
            )
            val parsed = decodeFavoriteFolderPage(
                root = root,
                requestedPage = page,
                requestedPageSize = pageSize,
            )
            // The folder-list endpoint carries the authoritative media count even when the resource
            // endpoint omits `info.media_count` or returns a stale `has_more=false`. Use that count
            // as the pagination lower bound so a folder such as 80 items cannot stop after page one.
            // If the detail endpoint reports a different total, its page boundary is not trustworthy;
            // reconcile against the authoritative resource-id list immediately instead of allowing a
            // short page to become a false terminal snapshot.
            val needsAuthoritativeSnapshot = knownTotal > 0 && knownTotal != parsed.total
            val normalized = parsed.copy(
                total = maxOf(parsed.total, knownTotal),
                hasMore = if (needsAuthoritativeSnapshot) {
                    false
                } else if (knownTotal > 0) {
                    // Some responses report a server-default `ps` that is larger than the requested
                    // page size. Use the page size we actually requested for progress; otherwise a
                    // first page containing only a fraction of the folder can look terminal.
                    parsed.items.isNotEmpty() && parsed.page * pageSize < knownTotal
                } else {
                    parsed.hasMore
                },
            )
            val result = reconcileFavoriteFolderPage(
                cookie = cookie,
                folderId = folderId,
                page = normalized,
                knownKeys = knownKeys,
            )
            if (result.page == 1 && result.items.isEmpty() && result.total > 0) {
                throw BiliApiException("收藏夹内容接口返回不完整，请稍后重试")
            }
            result
        }
    }

    internal fun decodeFavoriteFolderPage(
        body: String,
        requestedPage: Int = 1,
        requestedPageSize: Int = 20,
    ): FavoriteResourcePage {
        return decodeFavoriteFolderPage(
            root = checked(JSONObject(body)),
            requestedPage = requestedPage,
            requestedPageSize = requestedPageSize,
        )
    }

    private fun decodeFavoriteFolderPage(
        root: JSONObject,
        requestedPage: Int,
        requestedPageSize: Int,
    ): FavoriteResourcePage {
        val data = root.requiredObject("data", "收藏夹内容")
        val responsePage = data.optInt("pn", data.optInt("page", requestedPage))
            .takeIf { it > 0 } ?: requestedPage
        val responsePageSize = data.optInt("ps", data.optInt("page_size", requestedPageSize))
            .takeIf { it > 0 } ?: requestedPageSize
        val info = data.optJSONObject("info")
        val total = info?.optInt("media_count", -1)
            ?.takeIf { it >= 0 }
            ?: data.optInt("media_count", 0)
        // An empty folder is returned by some account responses with a missing or null
        // `medias` field. That is a valid empty result, not an interface failure. Keep strict
        // validation for non-null values so a malformed non-empty payload still surfaces.
        val medias = when {
            !data.has("medias") || data.isNull("medias") -> JSONArray()
            else -> data.optJSONArray("medias")
                ?: throw BiliApiException("收藏夹内容接口返回数据异常，请稍后重试")
        }
        val resources = (0 until medias.length()).map { index ->
            // `media_count` includes deleted/unsupported records and the endpoint may encode
            // one of those records as null instead of an object. Keep the array slot as an
            // unavailable resource so pagination and the TV list never silently lose a count.
            favoriteResourceFromJson(
                media = medias.optJSONObject(index) ?: JSONObject(),
                index = index,
                page = responsePage,
            )
        }
            .distinctBy(FavoriteResource::key)
        val hasMore = pageHasMore(
            responsePage = responsePage,
            responsePageSize = responsePageSize,
            total = total,
            reportedHasMore = data.takeIf { it.has("has_more") }
                ?.let { jsonFlag(it, "has_more") },
            itemCount = medias.length(),
        )
        return FavoriteResourcePage(resources, responsePage, responsePageSize, total, hasMore)
    }

    internal fun favoriteResourceFromJson(
        media: JSONObject,
        index: Int = 0,
        page: Int = 1,
    ): FavoriteResource {
        val link = media.optString("link")
        val bvid = firstNonBlank(
            media.optString("bvid"),
            media.optString("bv_id"),
            Regex("BV[0-9A-Za-z]+", RegexOption.IGNORE_CASE).find(link)?.value,
        ).let(::normalizeBvid)
        val mediaId = media.optLong("id")
        val type = media.optInt("type", media.optInt("media_type"))
        val title = cleanText(media.optString("title")).ifBlank {
            if (type == 2 || bvid.isNotBlank()) "失效视频" else "失效内容"
        }
        val kind = when {
            type == 12 -> FavoriteResource.Kind.AUDIO
            type == 21 -> FavoriteResource.Kind.COLLECTION
            type == 2 || bvid.isNotBlank() -> FavoriteResource.Kind.VIDEO
            else -> FavoriteResource.Kind.OTHER
        }
        val invalid = media.optInt("attr") == 1 ||
            media.optInt("attr") == 9 ||
            jsonFlag(media, "invalid") ||
            jsonFlag(media, "is_invalid")
        val status = when {
            invalid -> FavoriteResource.Status.INVALID
            kind == FavoriteResource.Kind.VIDEO && bvid.isNotBlank() -> FavoriteResource.Status.PLAYABLE
            else -> FavoriteResource.Status.UNSUPPORTED
        }
        val key = when {
            mediaId > 0L -> "media:$mediaId"
            bvid.isNotBlank() -> "video:$bvid"
            link.isNotBlank() -> "link:$link"
            else -> "unknown:$page:$index:$title"
        }
        val video = if (status == FavoriteResource.Status.PLAYABLE) {
            val colors = accentColors(bvid)
            val countInfo = media.optJSONObject("cnt_info")
            VideoItem(
                id = bvid,
                title = title,
                subtitle = cleanText(
                    media.optJSONObject("upper")?.optString("name").orEmpty()
                        .ifBlank { media.optString("author") },
                ),
                description = cleanText(media.optString("intro")),
                duration = formatDuration(media.optLong("duration")),
                category = "收藏",
                views = formatViews(media.optJSONObject("cnt_info")?.optLong("play") ?: 0),
                accentStart = colors.first,
                accentEnd = colors.second,
                videoUrl = "",
                coverUrl = secureUrl(media.optString("cover")),
                bvid = bvid,
                aid = mediaId,
                danmaku = formatCount(
                    countInfo?.let { info ->
                        info.optLong("danmaku", info.optLong("dm"))
                    } ?: 0L,
                ),
                publishedAt = media.optLong("pubdate", media.optLong("ctime")),
            )
        } else {
            null
        }
        return FavoriteResource(
            key = key,
            title = title,
            coverUrl = secureUrl(media.optString("cover")),
            kind = kind,
            status = status,
            statusText = when (status) {
                FavoriteResource.Status.INVALID -> "已失效或已删除"
                FavoriteResource.Status.UNSUPPORTED -> "${kind.label}暂不支持播放"
                FavoriteResource.Status.PLAYABLE -> ""
            },
            video = video,
        )
    }

    suspend fun followedBangumi(
        cookie: String,
        mid: Long,
        type: Int = 1,
        page: Int = 1,
        pageSize: Int = 20,
    ): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "followedBangumi", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            if (cookie.isBlank() || mid == 0L) return@operation emptyList()
            val root = checked(
                getJson(
                    "$API_BASE/x/space/bangumi/follow/list?type=$type&pn=$page&ps=$pageSize&vmid=$mid",
                    cookie = cookie,
                ),
            )
            val data = root.optJSONObject("data")
                ?: root.optJSONObject("result")
                ?: throw BiliApiException("追番列表接口返回数据异常，请稍后重试")
            withContext(Dispatchers.Default) { decodeFollowedPgcList(data, type) }
        }
    }

    internal fun decodeFollowedPgcList(data: JSONObject, type: Int): List<VideoItem> =
        data.requiredArray("list", if (type == 1) "追番列表" else "追剧列表").objects()
            .filter { it.optLong("season_id") > 0L }
            .distinctBy { it.optLong("season_id") }
            .map { pgcVideo(it, it.optInt("season_type").takeIf { value -> value > 0 } ?: if (type == 1) 1 else 2) }

    suspend fun watchLater(cookie: String): List<FavoriteResource> {
        if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
        val root = checked(getJson("$API_BASE/x/v2/history/toview", cookie = cookie))
        return decodeWatchLater(root.getJSONObject("data"))
    }

    internal fun decodeWatchLater(data: JSONObject): List<FavoriteResource> =
        data.requiredArray("list", "稍后再看").objects().filter { it.optLong("aid") > 0L }
            .distinctBy { it.optLong("aid") }.map { item ->
                val aid = item.optLong("aid")
                val valid = item.optInt("state") >= 0 && item.optString("title").isNotBlank()
                val title = cleanText(item.optString("title")).ifBlank { "已失效视频" }
                val video = archiveVideo(item).copy(durationSeconds = item.optLong("duration"),
                    progressSeconds = item.optLong("progress").coerceAtLeast(0L), archiveTitle = title)
                FavoriteResource(aid.toString(), title, video.coverUrl, FavoriteResource.Kind.VIDEO,
                    if (valid) FavoriteResource.Status.PLAYABLE else FavoriteResource.Status.INVALID,
                    if (valid) "" else "已失效或暂不可播放", video.takeIf { valid })
            }

    suspend fun setWatchLater(video: VideoItem, cookie: String, added: Boolean): String {
        if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
        if (video.isPgc || video.seasonId > 0L || video.liveRoomId > 0L || video.aid <= 0L) {
            throw BiliApiException("当前内容不支持稍后再看")
        }
        checked(postForm(url = "$API_BASE/x/v2/history/toview/${if (added) "add" else "del"}",
            parameters = mapOf("aid" to video.aid.toString(), "csrf" to csrfToken(cookie)),
            cookie = cookie, referer = "${WEB_REFERER}watchlater/"))
        AccountDataChanges.changed(cookie, AccountDataKind.Later, video, added)
        return if (added) "已加入稍后再看" else "已移出稍后再看"
    }

    /**
     * Loads the complete followed PGC list in the same order as the paged endpoint. The endpoint
     * does not expose a reliable total in every response, so a short page (or an entirely repeated
     * page) is the terminal condition. Requests stay sequential to avoid creating a burst when a
     * Mine tab is re-entered.
     */
    /**
     * Completes the fields that the Mine followed-Bangumi poster needs. The follow-list payload
     * commonly has only the season poster and the latest episode; the season endpoint supplies the
     * authoritative total episode count/badge, while the account status supplies the latest
     * watched episode and its position. Static season metadata is cached, but watch progress is
     * deliberately fetched per call so one account can never leak progress into another account.
     */
    suspend fun enrichFollowedBangumiCards(
        videos: List<VideoItem>,
        cookie: String,
    ): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "enrichFollowedBangumiCards") {
            if (videos.isEmpty()) return@operation videos
            val semaphore = Semaphore(4)
            return@operation coroutineScope {
                videos.map { video ->
                    async {
                        val seasonId = video.seasonId
                        if (seasonId <= 0L) return@async video
                        val needsWatchProgress = cookie.isNotBlank() && !video.watchProgressResolved
                        val needsStaticMetadata = video.episodeCount <= 0 ||
                            video.badge.isBlank() || needsWatchProgress
                        if (!needsStaticMetadata && !needsWatchProgress) return@async video

                        val (metadata, watchProgress) = semaphore.withPermit {
                            val staticMetadata = if (needsStaticMetadata) {
                                pgcSeasonCardMetadata(seasonId, cookie)
                            } else {
                                pgcSeasonCardMetadataCache[seasonId]
                            }
                            val progress = if (needsWatchProgress) {
                                pgcSeasonCardWatchProgress(
                                    seasonId = seasonId,
                                    cookie = cookie,
                                    episodes = staticMetadata?.episodes.orEmpty(),
                                )
                            } else {
                                null
                            }
                            staticMetadata to progress
                        }
                        video.copy(
                            episodeCount = metadata?.episodeCount
                                ?.takeIf { it > 0 }
                                ?: video.episodeCount,
                            badge = video.badge.ifBlank { metadata?.badge.orEmpty() },
                            watchedEpisodeLabel = watchProgress?.episodeLabel ?: video.watchedEpisodeLabel,
                            progressSeconds = watchProgress?.positionSeconds ?: video.progressSeconds,
                            durationSeconds = watchProgress?.durationSeconds?.takeIf { it > 0L }
                                ?: video.durationSeconds,
                            watchProgressResolved = video.watchProgressResolved || watchProgress != null,
                        )
                    }
                }.awaitAll()
            }
        }
    }

    internal fun pgcSeasonCardMetadataFromResult(result: JSONObject): PgcSeasonCardMetadata {
        val episodeObjects = result.optJSONArray("episodes")?.objects().orEmpty()
        val episodes = episodeObjects.mapIndexedNotNull { index, episode ->
            val epId = episode.optLong("id")
            if (epId <= 0L) return@mapIndexedNotNull null
            PgcSeasonCardEpisode(
                epId = epId,
                label = pgcEpisodeLabel(episode, index).substringBefore(" · "),
                durationSeconds = (episode.optLong("duration") / 1_000L).coerceAtLeast(0L),
            )
        }
        val episodeCount = sequenceOf(
            episodeObjects.size,
            result.optInt("ep_size"),
            result.optInt("episode_count"),
            result.optInt("total_episodes"),
            episodeCountFromLabel(result.optString("index_show")),
        ).filterNotNull().firstOrNull { it > 0 } ?: 0
        val badge = normalizeBadge(
            firstNonBlank(
                result.optString("badge"),
                result.optJSONObject("badge_info")?.optString("text"),
                episodeObjects.asSequence().map { episode ->
                    firstNonBlank(
                        episode.optString("badge"),
                        episode.optJSONObject("badge_info")?.optString("text"),
                    )
                }.firstOrNull(String::isNotBlank),
            ),
        )
        return PgcSeasonCardMetadata(
            episodeCount = episodeCount,
            badge = badge,
            episodes = episodes,
        )
    }

    /**
     * Resolves an archive (UGC) video's metadata enrichment AND its part playlist from a SINGLE
     * /x/web-interface/view request. [ArchiveResolve.detail] and [ArchiveResolve.playlist] are
     * parsed from the same JSONObject (see [archiveResolveFromData]), so the player enrichment
     * (publish date / author) and the pages lookup never issue two serial view requests for the
     * same bvid — previously each ran its own fetch and a slow view endpoint could double the
     * resolve time (up to ~2× the 8s JSON call timeout).
     *
     * Returns null for PGC entries, direct-URL entries and entries without a usable bvid; those
     * keep their existing dedicated branches ([videoDetail] / [playerPlaylist]).
     */
    suspend fun resolveArchive(video: VideoItem, cookie: String = ""): ArchiveResolve? {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "resolveArchive") {
            if (video.videoUrl.isNotBlank() || video.isPgc || video.seasonId > 0L) return@operation null
            val bvid = video.usableBvid
            if (bvid.isBlank()) return@operation null
            val root = archiveView(bvid, cookie)
            archiveResolveFromData(root.getJSONObject("data"), bvid)
        }
    }

    /**
     * Parses the /x/web-interface/view payload's "data" object into the enriched archive
     * [ArchiveResolve.detail] plus the part [ArchiveResolve.playlist] from its "pages" array.
     * Pure parsing contract shared by [resolveArchive] (single request) and [playerPlaylist]
     * (standalone pages lookup); kept internal so tests can assert the parse without network.
     */
    internal fun archiveResolveFromData(data: JSONObject, bvid: String): ArchiveResolve {
        val detail = archiveVideo(data)
        return ArchiveResolve(detail = detail, playlist = archivePlaylist(data, detail, bvid))
    }

    /**
     * Result of [resolveArchive]: the metadata-enriched archive entry and the part playlist, both
     * produced from one /x/web-interface/view response.
     */
    data class ArchiveResolve(
        val detail: VideoItem,
        val playlist: List<VideoItem>,
    )

    suspend fun videoDetail(video: VideoItem, cookie: String = ""): VideoItem {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "videoDetail") {
            return@operation if (video.isPgc || video.seasonId > 0) {
                pgcDetail(video, cookie)
            } else {
                val bvid = video.usableBvid
                if (bvid.isBlank()) return@operation video
                val root = archiveView(bvid, cookie)
                archiveVideo(root.getJSONObject("data"))
            }
        }
    }

    suspend fun pgcDetailPage(video: VideoItem, cookie: String = ""): PgcDetailPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "pgcDetailPage") {
            val seasonId = video.seasonId
            if (seasonId <= 0L) {
                val detail = videoDetail(video, cookie)
                return@operation PgcDetailPage(
                    video = detail,
                    episodes = playerPlaylist(detail, cookie),
                    series = emptyList(),
                    stats = PgcDetailStats(views = detail.views),
                    resumeEpId = video.epId,
                    resumePositionMs = video.progressSeconds.coerceAtLeast(0L) * 1000L,
                )
            }

            val detailReferer = "${WEB_REFERER}bangumi/play/ss$seasonId"
            val root = checked(
                getJson(
                    url = "$API_BASE/pgc/view/web/season?season_id=$seasonId",
                    cookie = normalizeCookieForRequest(cookie),
                    referer = detailReferer,
                ),
            )
            val result = root.getJSONObject("result")
            val (detail, episodes, series) = withContext(Dispatchers.Default) {
                val parsedDetail = pgcDetailFromResult(video, result)
                Triple(parsedDetail, pgcEpisodesFromResult(parsedDetail, result), pgcSeriesFromResult(parsedDetail, result))
            }
            val stat = result.optJSONObject("stat")
            val rating = result.optJSONObject("rating")?.optDouble("score", 0.0) ?: 0.0
            val release = cleanText(result.optJSONObject("publish")?.optString("pub_time_show").orEmpty())
            val embeddedUserStatus = result.optJSONObject("user_status")
            val episodeIds = episodes.asSequence()
                .map(VideoItem::epId)
                .filter { it > 0L }
                .toHashSet()
            // The season payload can retain an older progress snapshot. Read the dedicated account
            // status and a bounded history window together: status is the normal PGC source, while a
            // recent history row is the useful cross-device fallback when status propagation lags.
            val (userStatus, historyResume) = if (cookie.isBlank()) {
                embeddedUserStatus to null
            } else {
                coroutineScope {
                    val statusDeferred = async {
                        runCatching {
                            val statusRoot = checked(
                                getJson(
                                    url = "$API_BASE/pgc/view/web/season/user/status?season_id=$seasonId",
                                    cookie = normalizeCookieForRequest(cookie),
                                    referer = detailReferer,
                                ),
                            )
                            statusRoot.optJSONObject("result")
                        }.getOrNull() ?: embeddedUserStatus
                    }
                    val historyDeferred = async {
                        runCatching { pgcHistoryResume(cookie, episodeIds) }.getOrNull()
                    }
                    statusDeferred.await() to historyDeferred.await()
                }
            }
            val isFollowing = pgcFollowingFromUserStatus(userStatus)
            val progress = userStatus?.optJSONObject("progress")
            val statusResumeEpId = progress?.optLong(
                "last_ep_id",
                progress.optLong("last_epid", progress.optLong("ep_id")),
            ) ?: 0L
            val rawResumePosition = progress?.optLong(
                "last_time",
                progress.optLong("progress"),
            ) ?: 0L
            val statusResumeEpisode = episodes.firstOrNull { item -> item.epId == statusResumeEpId }
            val statusResumePositionMs = when {
                rawResumePosition <= 0L -> 0L
                statusResumeEpisode?.durationSeconds?.let { rawResumePosition <= it + 5L } == true -> rawResumePosition * 1000L
                else -> rawResumePosition
            }
            val statusUpdatedAtSeconds = sequenceOf(
                progress?.optLong("last_view_at") ?: 0L,
                progress?.optLong("view_at") ?: 0L,
                progress?.optLong("updated_at") ?: 0L,
                userStatus?.optLong("last_view_at") ?: 0L,
                userStatus?.optLong("updated_at") ?: 0L,
            ).filter { it > 0L }.maxOrNull() ?: 0L
            val accountResume = selectPgcAccountResume(
                historyResume = historyResume,
                statusResumeEpId = statusResumeEpId,
                statusResumePositionMs = statusResumePositionMs,
                statusUpdatedAtSeconds = statusUpdatedAtSeconds,
            )

            return@operation PgcDetailPage(
                video = detail,
                episodes = episodes,
                // Optional shelf metadata must not delay the playable detail and full episode list.
                series = series,
                stats = PgcDetailStats(
                    releaseText = release.takeIf { it.isNotBlank() }?.let { "${it}上映" }.orEmpty(),
                    views = formatCount(stat?.optLong("views") ?: 0L),
                    favorites = formatCount(
                        stat?.optLong("favorites", stat.optLong("favorite")) ?: 0L,
                    ),
                    rating = rating.takeIf { it > 0.0 }?.let { "%.1f分".format(it) }.orEmpty(),
                    likes = formatCount(stat?.optLong("likes") ?: 0L),
                    coins = formatCount(stat?.optLong("coins") ?: 0L),
                ),
                isFollowing = isFollowing,
                resumeEpId = accountResume.epId,
                resumePositionMs = accountResume.positionMs,
            )
        }
    }

    internal data class PgcAccountResume(
        val epId: Long,
        val positionMs: Long,
    )

    internal fun selectPgcAccountResume(
        historyResume: VideoItem?,
        statusResumeEpId: Long,
        statusResumePositionMs: Long,
        statusUpdatedAtSeconds: Long = 0L,
    ): PgcAccountResume = if (
        historyResume != null &&
            historyResume.epId > 0L &&
            (statusUpdatedAtSeconds <= 0L || historyResume.watchedAt >= statusUpdatedAtSeconds)
    ) {
        PgcAccountResume(
            epId = historyResume.epId,
            positionMs = historyResume.progressSeconds.coerceAtLeast(0L) * 1000L,
        )
    } else {
        PgcAccountResume(
            epId = statusResumeEpId.coerceAtLeast(0L),
            positionMs = statusResumePositionMs.coerceAtLeast(0L),
        )
    }

    internal fun pgcFollowingFromUserStatus(userStatus: JSONObject?): Boolean =
        when (val value = userStatus?.opt("follow")) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> value == "1" || value.equals("true", ignoreCase = true)
            else -> false
        }

    suspend fun playerPlaylist(video: VideoItem, cookie: String = ""): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "playerPlaylist") {
            if (video.videoUrl.isNotBlank()) return@operation listOf(video)
            if (video.isPgc || video.seasonId > 0) {
                val seasonId = video.seasonId
                if (seasonId <= 0) return@operation listOf(video)
                val root = checked(
                    getJson(
                        url = "$API_BASE/pgc/view/web/season?season_id=$seasonId",
                        cookie = normalizeCookieForRequest(cookie),
                        referer = playbackReferer(video),
                    ),
                )
                val result = root.getJSONObject("result")
                return@operation pgcEpisodesFromResult(video, result)
            }

            val bvid = video.usableBvid
            if (bvid.isBlank()) return@operation listOf(video)
            val root = archiveView(bvid, cookie)
            val data = root.getJSONObject("data")
            // The same view payload already carries the pages; reuse the shared parse so the
            // standalone lookup and the single-request [resolveArchive] produce identical output.
            archiveResolveFromData(data, bvid).playlist
        }
    }

    /**
     * Splits the danmaku segment walk into fetch batches. The FIRST batch is intentionally small
     * ([DANMAKU_STARTUP_BATCH_SIZE]) so the player's first [danmaku] onProgress delivers a small
     * slice and the first layout pass stays cheap; subsequent batches use [DANMAKU_BATCH_SIZE].
     * Every segment from 1 up to [knownSegmentCount] (when the duration is known) — or up to
     * [maxSegments] for unknown-duration probing — is covered exactly once: no gaps, no
     * duplicates, so final item completeness is preserved. Pure and deterministic so the
     * progressive-fetch contract is unit-testable without network.
     */
    private suspend fun <T> loadDanmakuRequest(
        operation: String,
        block: suspend () -> T,
    ): T {
        var lastError: Exception? = null
        repeat(DANMAKU_REQUEST_ATTEMPTS) { attempt ->
            try {
                return com.bili.tv.diagnostics.DiagnosticTrace.operation("danmaku", "request_attempt",
                    mapOf("attempt" to attempt + 1, "requestKind" to if (operation.contains("信息")) "metadata" else "segment")) { block() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is DanmakuResponseException && !error.retryable) throw error
                lastError = error
                if (attempt + 1 < DANMAKU_REQUEST_ATTEMPTS) {
                    DiagnosticLogger.event("danmaku", "retry_scheduled", mapOf("attempt" to attempt + 1,
                        "delayMs" to DANMAKU_RETRY_DELAY_MS * (attempt + 1), "exception" to error.javaClass.simpleName))
                    delay(DANMAKU_RETRY_DELAY_MS * (attempt + 1))
                }
            }
        }
        throw BiliApiException(
            "${operation}失败，请稍后重试",
            cause = lastError,
        )
    }

    internal suspend fun danmakuView(cid: Long, cookie: String): DanmakuSegmentView =
        loadDanmakuRequest("弹幕信息请求") {
            val bytes = getBytes("$API_BASE/x/v2/dm/web/view?type=1&oid=$cid", cookie)
            withContext(Dispatchers.Default) { BiliDanmakuProto.parseView(bytes) }
        }

    internal val danmakuWindows = DanmakuWindowStore()

    internal suspend fun danmakuSegment(cid: Long, index: Int, cookie: String): List<DanmakuItem> =
        loadDanmakuRequest("弹幕第 ${index} 段请求") {
            val bytes = getBytes("$API_BASE/x/v2/dm/web/seg.so?type=1&oid=$cid&segment_index=$index", cookie)
            withContext(Dispatchers.Default) { BiliDanmakuProto.parseSegment(bytes) }
        }

    internal fun normalizeSpecialDanmakuUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return null
        val withScheme = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> return null
        }
        val host = runCatching { URI(withScheme).host?.lowercase() }.getOrNull().orEmpty()
        val allowedHost = host == "bilibili.com" || host.endsWith(".bilibili.com") ||
            host == "hdslb.com" || host.endsWith(".hdslb.com")
        return if (allowedHost) withScheme else null
    }

    internal suspend fun danmakuSpecialPool(urls: List<String>, cookie: String): List<DanmakuItem> {
        val normalized = urls.mapNotNull(::normalizeSpecialDanmakuUrl).distinct()
        if (normalized.isEmpty()) return emptyList()
        val collected = ArrayList<DanmakuItem>()
        for (url in normalized) {
            try {
                val bytes = loadDanmakuRequest("特效弹幕池请求") { getBytes(url, cookie) }
                val parsed = withContext(Dispatchers.Default) {
                    BiliDanmakuProto.parseSegment(bytes)
                        .filter { isSpecialDanmakuMode(it.mode) }
                }
                collected.addAll(parsed)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLogger.warning(
                    category = "danmaku",
                    name = "special_pool_failed",
                    fields = mapOf("exception" to error.javaClass.simpleName),
                )
            }
        }
        return collected.distinctBy(DanmakuItem::id).sortedWith(compareBy(DanmakuItem::timeMs, DanmakuItem::id))
    }

    internal suspend fun danmakuExpressionImageBytes(rawUrl: String): ByteArray? {
        val url = normalizeSpecialDanmakuUrl(rawUrl) ?: return null
        return try {
            loadDanmakuRequest("彩蛋弹幕图片请求") {
                withContext(Dispatchers.IO) {
                    val headers = requestHeaders(
                        userAgent = USER_AGENT,
                        referer = WEB_REFERER,
                        accept = "image/png, image/webp, image/*;q=0.8",
                        cookie = "",
                        origin = WEB_REFERER.removeSuffix("/"),
                    )
                    val response = BiliHttpClient.getBytesCancellable(url, headers)
                    if (response.status in 200..299 && response.body.size in 64..(2 * 1024 * 1024)) {
                        response.body
                    } else {
                        throw BiliApiException("彩蛋图片状态异常（HTTP ${response.status}）")
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    suspend fun related(video: VideoItem, cookie: String = ""): List<VideoItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "related") {
            if (video.isPgc || video.seasonId > 0) {
                val seasonId = video.seasonId
                if (seasonId <= 0L) return@operation emptyList()
                val root = checked(
                    getJson(
                        url = "$API_BASE/pgc/season/web/related/recommend?season_id=$seasonId",
                        cookie = normalizeCookieForRequest(cookie),
                        referer = playbackReferer(video),
                    ),
                )
                val data = root.optJSONObject("data") ?: return@operation emptyList()
                return@operation sequenceOf("relates", "season")
                    .flatMap { key -> data.optJSONArray(key)?.objects().orEmpty().asSequence() }
                    .mapNotNull { item -> pgcRelatedVideo(item, video.seasonType) }
                    .filterNot { item -> item.seasonId == seasonId }
                    .distinctBy(VideoItem::seasonId)
                    .take(24)
                    .toList()
            }
            val bvid = video.usableBvid
            if (bvid.isBlank()) return@operation emptyList()
            val root = checked(
                getJson("$API_BASE/x/web-interface/archive/related?bvid=${encode(bvid)}", cookie = cookie),
            )
            return@operation root.optJSONArray("data")
                ?.objects()
                .orEmpty()
                .filter { it.optString("bvid").isNotBlank() }
                .map(::archiveVideo)
        }
    }

    suspend fun playSource(
        video: VideoItem,
        cookie: String = "",
        requestedQuality: Int = 80,
        requestedCodec: VideoCodec = VideoCodec.AUTO,
        requestedAudioTrackMode: AudioTrackMode = AudioTrackMode.COMPATIBLE,
        representationSupported: ((PlaybackRepresentation) -> Boolean)? = null,
        compatibility: Boolean = false,
    ): PlaybackSource {
        suspend fun diagnosticWork(): PlaybackSource {
        val playable = if (video.cid == 0L || video.bvid.isBlank()) {
            videoDetail(video, cookie)
        } else {
            video
        }
        if (playable.cid == 0L || playable.bvid.isBlank()) {
            throw BiliApiException("没有找到可播放的视频分P")
        }
        val isPgcPlayback = playable.isPgc || playable.epId > 0
        val playbackCookie = if (isPgcPlayback) {
            // PGC entitlement checks expect the browser/device identifiers issued by the
            // bilibili web session as well as the account cookies returned by QR login.
            // Keep the account values authoritative when the two sets overlap.
            mergeCookies(existing = guestCookie(), incoming = normalizeCookieForRequest(cookie))
        } else {
            cookie
        }
        suspend fun playbackPayload(qualityId: Int): JSONObject {
            if (isPgcPlayback) {
                val parameters = pgcPlaybackParameters(playable, qualityId, compatibility)
                val signed = signedWbiQuery(parameters, playbackCookie)
                val root = checked(
                    getJson(
                        "$API_BASE/pgc/player/web/v2/playurl?$signed",
                        cookie = playbackCookie,
                        referer = playbackReferer(playable),
                    ),
                )
                return pgcPlaybackPayload(root)
            }
            val format = if (compatibility) {
                // A single progressive MP4 avoids the separate DASH audio/video CDN routes that
                // just rejected us. The web player accepts platform=html5 for this fallback.
                "&fnval=1&fourk=0&platform=html5&high_quality=1"
            } else {
                "&fnval=4048&fourk=1&high_quality=1"
            }
            val url = "$API_BASE/x/player/playurl?bvid=${encode(playable.bvid)}" +
                "&cid=${playable.cid}&qn=$qualityId&fnver=0$format"
            val root = withPublicSession(playbackCookie) { sessionCookie ->
                checked(getJson(url, cookie = sessionCookie))
            }
            return root.optJSONObject("data") ?: root.optJSONObject("result")
                ?: throw BiliApiException("播放接口没有返回媒体地址")
        }

        val initialQuality = if (compatibility) {
            requestedQuality.coerceAtMost(COMPATIBILITY_QUALITY_ID)
        } else {
            127
        }
        val payload = playbackPayload(initialQuality)
        val isPreview = payload.optBoolean("is_preview", payload.optInt("is_preview") == 1)
        val declaredDurationMs = payload.optLong("timelength").coerceAtLeast(0L)
        val accountLoggedIn = payload.optInt("_pgc_account_logged_in", -1)
            .takeIf { it >= 0 }
            ?.let { it == 1 }
        val realVip = payload.optInt("_pgc_real_vip", -1)
            .takeIf { it >= 0 }
            ?.let { it == 1 }
        val skipSegments = playbackSkipSegments(payload)
        // Compatibility mode must stay progressive even if an upstream backend ignores fnval.
        val dash = if (compatibility) null else payload.optJSONObject("dash")
        val dashVideos = buildList {
            addAll(mediaObjects(dash?.opt("video")))
            addAll(mediaObjects(dash?.optJSONObject("dolby")?.opt("video")))
        }.distinctBy { representationKey(it) }
        val advertisedQualityId = payload.optInt("quality", requestedQuality)
        val availableQualities = playbackQualities(payload, dashVideos, advertisedQualityId)
            .filter { !compatibility || it.id <= COMPATIBILITY_QUALITY_ID }
        val serverSelectedQualityId = selectPlaybackQualityId(
            availableQualityIds = dashVideos.map { it.optInt("id") },
            requestedQuality = requestedQuality,
            advertisedQuality = advertisedQualityId,
        )

        val selectedVideo = selectVideoRepresentation(
            representations = dashVideos,
            requestedQuality = requestedQuality,
            advertisedQuality = advertisedQualityId,
            requestedCodec = requestedCodec,
            representationSupported = representationSupported,
        )
        if (selectedVideo != null) {
            val audioRepresentations = buildList {
                addAll(mediaObjects(dash?.opt("audio")))
                addAll(mediaObjects(dash?.optJSONObject("flac")?.opt("audio")))
                addAll(mediaObjects(dash?.optJSONObject("dolby")?.opt("audio")))
            }.distinctBy { representationKey(it) }
                .sortedWith(
                    compareBy<JSONObject> {
                        audioTrackPriority(
                            item = it,
                            mode = requestedAudioTrackMode,
                            videoQualityId = selectedVideo.optInt("id"),
                        )
                    }
                        .thenByDescending { it.optLong("bandwidth") },
                )
            val selectedAudio = audioRepresentations.firstOrNull { mediaUrls(it).isNotEmpty() }
            if (selectedAudio != null) {
                val videoUrls = mediaUrls(selectedVideo)
                val audioUrls = mediaUrls(selectedAudio)
                val videoUrl = videoUrls.first()
                val audioUrl = audioUrls.first()
                val actualQualityId = selectedVideo.optInt("id", advertisedQualityId)
                val actualQuality = availableQualities.firstOrNull { it.id == actualQualityId }
                    ?: PlaybackQuality(actualQualityId, playbackQualityLabel(actualQualityId))
                return PlaybackSource(
                    url = videoUrl,
                    audioUrl = audioUrl,
                    videoBackupUrls = videoUrls.drop(1),
                    audioBackupUrls = audioUrls.drop(1),
                    videoMimeType = selectedVideo.optString("mimeType", selectedVideo.optString("mime_type"))
                        .takeIf(String::isNotBlank),
                    audioMimeType = selectedAudio.optString("mimeType", selectedAudio.optString("mime_type"))
                        .takeIf(String::isNotBlank),
                    videoCodec = representationVideoCodec(selectedVideo),
                    quality = actualQuality,
                    availableQualities = availableQualities,
                    skipSegments = skipSegments,
                    isPreview = isPreview,
                    declaredDurationMs = declaredDurationMs,
                    accountLoggedIn = accountLoggedIn,
                    realVip = realVip,
                    requestedQualityId = requestedQuality,
                    deviceQualityFallback = representationSupported != null &&
                        serverSelectedQualityId != null &&
                        actualQualityId != serverSelectedQualityId,
                    videoTrackSignature = trackSignature(selectedVideo),
                    audioTrackSignature = trackSignature(selectedAudio),
                )
            }
        }

        val durlPayload = if (!compatibility && requestedQuality > 0 && requestedQuality < advertisedQualityId) {
            playbackPayload(requestedQuality)
        } else {
            payload
        }
        val durl = durlPayload.optJSONArray("durl")?.optJSONObject(0)
            ?: throw BiliApiException(
                if (compatibility) "兼容播放没有返回可用的 MP4 地址，可能受账号、地区或线路限制"
                else "当前内容需要会员、地区权限或更高画质授权",
            )
        val candidates = mediaUrls(durl)
        if (candidates.isEmpty()) {
            throw BiliApiException("播放接口没有返回可用的媒体地址")
        }
        val playableUrl = candidates.first()
        val actualQualityId = durlPayload.optInt("quality", requestedQuality)
        val actualQuality = availableQualities.firstOrNull { it.id == actualQualityId }
            ?: PlaybackQuality(actualQualityId, playbackQualityLabel(actualQualityId))
        return PlaybackSource(
            url = playableUrl,
            videoBackupUrls = candidates.drop(1),
            videoMimeType = if (compatibility) "video/mp4" else null,
            videoCodec = if (compatibility) VideoCodec.AVC else VideoCodec.AUTO,
            quality = actualQuality,
            availableQualities = availableQualities,
            skipSegments = playbackSkipSegments(durlPayload).ifEmpty { skipSegments },
            isPreview = durlPayload.optBoolean(
                "is_preview",
                durlPayload.optInt("is_preview") == 1 || isPreview,
            ),
            declaredDurationMs = durlPayload.optLong("timelength", declaredDurationMs)
                .coerceAtLeast(0L),
            accountLoggedIn = accountLoggedIn,
            realVip = realVip,
            requestedQualityId = requestedQuality.coerceAtMost(if (compatibility) COMPATIBILITY_QUALITY_ID else Int.MAX_VALUE),
            compatibilityFallback = compatibility,
            videoTrackSignature = "durl:$actualQualityId:${durl.optLong("size").coerceAtLeast(0L)}",
        )

        }
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "playSource") { diagnosticWork() }
    }

    /**
     * Last-resort progressive MP4 source for an exhausted DASH recovery. It uses the web
     * player's compatibility parameters (fnval=1/platform=html5), caps quality at 720P and gives
     * Media3 one URL with muxed audio. It must only be used after normal signed routes fail.
     */
    suspend fun compatibilityPlaySource(
        video: VideoItem,
        cookie: String = "",
        requestedQuality: Int = COMPATIBILITY_QUALITY_ID,
    ): PlaybackSource = playSource(
        video = video,
        cookie = cookie,
        requestedQuality = requestedQuality.coerceAtMost(COMPATIBILITY_QUALITY_ID),
        requestedCodec = VideoCodec.AVC,
        compatibility = true,
    )

    /**
     * Official subtitle tracks Bilibili returns for the current video via the same player payload
     * the official player uses (x/player/wbi/v2, with an unsigned x/player/v2 fallback). Returns
     * an empty list when the official payload lists no subtitles, so the toolbar hides the button.
     */
    suspend fun subtitleTracks(video: VideoItem, cookie: String): List<SubtitleTrack> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "subtitleTracks") {
            if (video.cid <= 0 || (video.aid <= 0 && video.bvid.isBlank())) return@operation emptyList()
            val parameters = linkedMapOf("cid" to video.cid.toString()).apply {
                if (video.aid > 0) put("aid", video.aid.toString())
                if (video.bvid.isNotBlank()) put("bvid", video.bvid)
            }
            val root = try {
                val signed = signedWbiQuery(parameters, cookie)
                checked(getJson("$API_BASE/x/player/wbi/v2?$signed", cookie = cookie))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                val query = parameters.entries.joinToString("&") { (key, value) -> "$key=${encode(value)}" }
                checked(getJson("$API_BASE/x/player/v2?$query", cookie = cookie))
            }
            parseSubtitleTracks(root)
        }
    }

    /**
     * Loads the official subtitle JSON body for [track] (from/to/content) as millisecond cues.
     * Failures propagate so the player can distinguish them from an official empty cue list.
     */
    suspend fun subtitleCues(track: SubtitleTrack, cookie: String): List<SubtitleCue> = com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "subtitleCues") { parseSubtitleCues(JSONObject(getJsonText(track.url, cookie = cookie))) }

    /**
     * Parses the official player payload into tracks. Accepts the UGC layout
     * (data.subtitle.subtitles) and the PGC layouts (result.subtitle.subtitles and
     * result.video_info.subtitle.subtitles). Empty official lists yield no tracks.
     */
    internal fun parseSubtitleTracks(root: JSONObject): List<SubtitleTrack> {
        val subtitle = root.optJSONObject("data")?.optJSONObject("subtitle")
            ?: root.optJSONObject("result")?.optJSONObject("subtitle")
            ?: root.optJSONObject("result")?.optJSONObject("video_info")?.optJSONObject("subtitle")
            ?: return emptyList()
        val subtitles = subtitle.optJSONArray("subtitles") ?: return emptyList()
        return buildList {
            for (index in 0 until subtitles.length()) {
                val item = subtitles.optJSONObject(index) ?: continue
                val url = item.optString("subtitle_url", item.optString("url"))
                if (url.isBlank()) continue
                val lan = item.optString("lan")
                val lanDoc = item.optString("lan_doc")
                    .ifBlank { item.optString("lan_doc_old") }
                    .ifBlank { lan.ifBlank { "字幕" } }
                add(
                    SubtitleTrack(
                        id = item.optString("id").ifBlank { url },
                        lan = lan,
                        lanDoc = lanDoc,
                        url = normalizeSubtitleUrl(url),
                    ),
                )
            }
        }.distinctBy { it.id }
    }

    /** Converts protocol-relative (and http) subtitle URLs to https. */
    internal fun normalizeSubtitleUrl(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") -> "https:${url.removePrefix("http:")}"
        else -> url
    }

    /**
     * Parses the official subtitle JSON body (from/to/content in seconds) into millisecond cues
     * sorted by start time, skipping malformed entries (negative/reversed times, blank content).
     */
    internal fun parseSubtitleCues(root: JSONObject): List<SubtitleCue> {
        if (root.has("code") && root.optInt("code", -1) != 0) {
            throw BiliApiException("字幕服务返回错误（${root.optInt("code", -1)}）")
        }
        val body = root.optJSONArray("body")
            ?: throw SubtitleContentException("字幕内容格式不受支持：缺少有效 body 数组")
        return buildList {
            for (index in 0 until body.length()) {
                val item = body.optJSONObject(index) ?: continue
                val from = item.optDouble("from", -1.0)
                val to = item.optDouble("to", -1.0)
                val content = item.optString("content").trim()
                if (!from.isFinite() || !to.isFinite() || from < 0.0 || to <= from || content.isBlank()) continue
                add(
                    SubtitleCue(
                        fromMs = (from * 1_000.0).toLong(),
                        toMs = (to * 1_000.0).toLong(),
                        content = content,
                    ),
                )
            }
        }.sortedBy(SubtitleCue::fromMs).also { cues ->
            if (body.length() > 0 && cues.isEmpty()) {
                throw SubtitleContentException("字幕内容格式异常：没有可用字幕条目")
            }
        }
    }

    internal fun pgcPlaybackParameters(
        video: VideoItem,
        qualityId: Int,
        compatibility: Boolean = false,
    ): LinkedHashMap<String, String> =
        linkedMapOf(
            "avid" to video.aid.toString(),
            "bvid" to video.bvid,
            "cid" to video.cid.toString(),
            "qn" to qualityId.toString(),
            "fnver" to "0",
            "fnval" to if (compatibility) "1" else "4048",
            "fourk" to if (compatibility) "0" else "1",
            "high_quality" to "1",
            "voice_balance" to "1",
            "gaia_source" to "pre-load",
            "isGaiaAvoided" to "true",
            "web_location" to "1315873",
        ).apply {
            if (compatibility) put("platform", "html5")
            if (video.epId > 0L) put("ep_id", video.epId.toString())
            if (video.seasonId > 0L) put("season_id", video.seasonId.toString())
        }

    internal fun pgcPlaybackPayload(root: JSONObject): JSONObject {
        val result = root.optJSONObject("result") ?: root.optJSONObject("data")
            ?: throw BiliApiException("番剧播放接口没有返回结果")
        val payload = result.optJSONObject("video_info") ?: result
        val userStatus = result.optJSONObject("play_view_business_info")
            ?.optJSONObject("user_status")
        payload.put("_pgc_account_logged_in", userStatus?.optInt("is_login", -1) ?: -1)
        payload.put(
            "_pgc_real_vip",
            when (userStatus?.optJSONObject("vip_info")?.optBoolean("real_vip")) {
                true -> 1
                false -> 0
                null -> -1
            },
        )
        return payload
    }

    internal fun playbackReferer(video: VideoItem): String = when {
        video.liveRoomId > 0L -> "$LIVE_REFERER${video.liveRoomId}"
        video.epId > 0L -> "${WEB_REFERER}bangumi/play/ep${video.epId}"
        video.seasonId > 0L -> "${WEB_REFERER}bangumi/play/ss${video.seasonId}"
        else -> "${WEB_REFERER}video/${video.bvid}"
    }

    internal fun cookieDiagnosticFields(cookie: String): Map<String, Any?> {
        val names = cookie.split(';')
            .mapNotNull { pair -> pair.substringBefore('=').trim().takeIf(String::isNotBlank) }
            .distinct()
            .sorted()
        val session = cookieValue(cookie, "SESSDATA").orEmpty()
        return mapOf(
            "cookieNames" to names.joinToString(","),
            "sessEncodedPercent" to session.contains('%'),
            "sessDoubleEncoded" to session.contains("%25", ignoreCase = true),
            "sessRawComma" to session.contains(','),
            "sessRawSpace" to session.contains(' '),
        )
    }

    internal fun normalizeCookieForRequest(cookie: String): String = cookie
        .split(';')
        .mapNotNull { pair ->
            val normalized = pair.trim()
            val separator = normalized.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val name = normalized.substring(0, separator)
            val value = normalized.substring(separator + 1)
            val requestValue = if (name == "SESSDATA") value.replace(",", "%2C") else value
            "$name=$requestValue"
        }
        .joinToString("; ")

    internal fun selectPlaybackQualityId(
        availableQualityIds: Collection<Int>,
        requestedQuality: Int,
        advertisedQuality: Int,
    ): Int? {
        val available = availableQualityIds.filter { it > 0 }.distinct()
        if (available.isEmpty()) return null
        if (requestedQuality <= 0) {
            return advertisedQuality.takeIf { it in available } ?: available.maxOrNull()
        }
        return requestedQuality.takeIf { it in available }
            ?: available.filter { it <= requestedQuality }.maxOrNull()
            ?: available.minOrNull()
    }

    private val standardPlaybackQualityOrder = intArrayOf(127, 120, 116, 112, 80, 74, 64, 32, 16, 6)

    internal fun nextLowerPlaybackQualityId(
        currentQualityId: Int,
        availableQualityIds: Collection<Int>,
    ): Int? {
        val available = availableQualityIds.filter { it > 0 }.toSet()
        if (available.isEmpty()) return null
        val lowerOrder = when {
            currentQualityId == 126 -> intArrayOf(125) + standardPlaybackQualityOrder.drop(1)
            currentQualityId == 125 -> standardPlaybackQualityOrder.drop(1).toIntArray()
            else -> {
                val index = standardPlaybackQualityOrder.indexOf(currentQualityId)
                if (index >= 0) {
                    standardPlaybackQualityOrder.drop(index + 1).toIntArray()
                } else {
                    available.filter { it < currentQualityId }.sortedDescending().toIntArray()
                }
            }
        }
        return lowerOrder.firstOrNull { it in available }
    }

    suspend fun playbackProgress(video: VideoItem, cookie: String): Long? {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "playbackProgress") {
            val resume = playbackResume(video, cookie) ?: return@operation null
            if (resume.cid != video.cid) return@operation null
            resume.positionSeconds
        }
    }

    /**
     * Returns the part Bilibili last recorded for this video (its cid together with the
     * position within that part in seconds), or null when there is no recorded progress.
     */
    suspend fun playbackResume(video: VideoItem, cookie: String): PlaybackResume? {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "playbackResume") {
            if (cookie.isBlank() || video.cid <= 0 || (video.aid <= 0 && video.bvid.isBlank())) return@operation null
            val parameters = linkedMapOf(
                "cid" to video.cid.toString(),
            ).apply {
                if (video.aid > 0) put("aid", video.aid.toString())
                if (video.bvid.isNotBlank()) put("bvid", video.bvid)
            }
            val root = runCatching {
                val signed = signedWbiQuery(parameters, cookie)
                checked(getJson("$API_BASE/x/player/wbi/v2?$signed", cookie = cookie))
            }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                val query = parameters.entries.joinToString("&") { (key, value) -> "$key=${encode(value)}" }
                checked(getJson("$API_BASE/x/player/v2?$query", cookie = cookie))
            }
            val data = root.optJSONObject("data") ?: return@operation null
            val lastCid = data.optLong("last_play_cid")
            if (lastCid <= 0L) return@operation null
            return@operation PlaybackResume(
                cid = lastCid,
                positionSeconds = (data.optLong("last_play_time") / 1000L).coerceAtLeast(0L),
            )
        }
    }

    /**
     * Returns the live "watching now" label Bilibili reports for this video (for example
     * "726" or "1000+"), or null when the video hides online presence. Mirrors the count the
     * official player shows next to the title.
     */
    suspend fun onlineViewerLabel(video: VideoItem, cookie: String): String? {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "onlineViewerLabel") {
            if (video.cid <= 0 || video.aid <= 0) return@operation null
            val root = runCatching {
                checked(
                    getJson(
                        "$API_BASE/x/player/online/total?aid=${video.aid}&cid=${video.cid}",
                        cookie = cookie,
                    ),
                )
            }.getOrNull() ?: return@operation null
            val data = root.optJSONObject("data") ?: return@operation null
            val showSwitch = data.optJSONObject("show_switch")
            val showTotal = showSwitch?.optBoolean("total", true) ?: true
            val showCount = showSwitch?.optBoolean("count", true) ?: true
            val total = data.optString("total")
            val count = data.optString("count")
            // The official player displays the `total` value (already rounded to "1000+"/"2000+"
            // when large); `count` is a smaller sample. Prefer total, falling back to count.
            return@operation when {
                showTotal && total.isNotBlank() -> total
                showCount && count.isNotBlank() -> count
                else -> null
            }
        }
    }

    internal suspend fun reportPlayback(
        video: VideoItem,
        cookie: String,
        positionMs: Long,
        durationMs: Long,
        startedAtSeconds: Long,
        finished: Boolean = false,
        realtimeSeconds: Long = durationMs / 1000L,
        eventType: PlaybackReportEventType = if (finished) {
            PlaybackReportEventType.END
        } else {
            PlaybackReportEventType.PROGRESS
        },
    ) {
        if (cookie.isBlank() || video.cid <= 0 || !video.isReportablePlaybackTarget()) return
        val isPgcTarget = video.isPgc || video.seasonId > 0L || video.epId > 0L
        if (!isPgcTarget && video.aid <= 0L) return
        val csrf = csrfToken(cookie)
        if (!isPgcTarget) {
            // The normal history report is the cross-device UGC endpoint. It is smaller and
            // semantically clearer than sending every UGC checkpoint through the web heartbeat.
            checked(
                postForm(
                    "$API_BASE/x/v2/history/report",
                    archivePlaybackReportParameters(
                        video = video,
                        positionMs = positionMs,
                        finished = finished || eventType == PlaybackReportEventType.END,
                        csrf = csrf,
                    ),
                    normalizeCookieForRequest(cookie),
                ),
            )
            return
        }

        // PGC history accepts the episode/season fields through the heartbeat-style endpoint.
        // Keep the endpoint split explicit so UGC and PGC reports cannot accidentally overwrite
        // one another with different identities.
        checked(
            postForm(
                "$API_BASE/x/click-interface/web/heartbeat",
                pgcPlaybackHeartbeatParameters(
                    video = video,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    startedAtSeconds = startedAtSeconds,
                    realtimeSeconds = realtimeSeconds,
                    finished = finished || eventType == PlaybackReportEventType.END,
                    eventType = eventType,
                    csrf = csrf,
                ),
                normalizeCookieForRequest(cookie),
            ),
        )
    }

    internal fun archivePlaybackReportParameters(
        video: VideoItem,
        positionMs: Long,
        finished: Boolean,
        csrf: String,
    ): Map<String, String> = linkedMapOf(
        "cid" to video.cid.toString(),
        "progress" to if (finished) "-1" else (positionMs / 1000L).coerceAtLeast(0L).toString(),
        "platform" to "android",
        "csrf" to csrf,
        "csrf_token" to csrf,
    ).apply {
        if (video.aid > 0L) put("aid", video.aid.toString())
        if (video.bvid.isNotBlank()) put("bvid", video.bvid)
    }

    internal fun pgcPlaybackHeartbeatParameters(
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        startedAtSeconds: Long,
        realtimeSeconds: Long,
        finished: Boolean,
        eventType: PlaybackReportEventType,
        csrf: String,
    ): Map<String, String> = linkedMapOf(
        "cid" to video.cid.toString(),
        "played_time" to if (finished) "-1" else (positionMs / 1000L).coerceAtLeast(0L).toString(),
        "realtime" to realtimeSeconds.coerceAtLeast(0L).toString(),
        "video_duration" to (durationMs / 1000L).coerceAtLeast(0L).toString(),
        "start_ts" to startedAtSeconds.coerceAtLeast(0L).toString(),
        "type" to "4",
        "dt" to "2",
        "play_type" to eventType.playType.toString(),
        "csrf" to csrf,
        "csrf_token" to csrf,
    ).apply {
        if (video.aid > 0L) put("aid", video.aid.toString())
        if (video.bvid.isNotBlank()) put("bvid", video.bvid)
        if (video.epId > 0L) put("epid", video.epId.toString())
        if (video.seasonId > 0L) put("sid", video.seasonId.toString())
    }

    suspend fun videoEngagementState(video: VideoItem, cookie: String): VideoEngagementState {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "videoEngagementState") {
            if (cookie.isBlank() || video.aid <= 0) return@operation VideoEngagementState()
            val actionSession = actionSession(video, cookie)
            return@operation coroutineScope {
                val liked = async {
                    runCatching {
                        checked(
                            getJson(
                                "$API_BASE/x/web-interface/archive/has/like?aid=${video.aid}",
                                cookie = actionSession.cookie,
                                referer = actionSession.referer,
                            ),
                        ).optInt("data") == 1
                    }.getOrDefault(false)
                }
                val coinCount = async {
                    runCatching {
                        checked(
                            getJson(
                                "$API_BASE/x/web-interface/archive/coins?aid=${video.aid}",
                                cookie = actionSession.cookie,
                                referer = actionSession.referer,
                            ),
                        ).optJSONObject("data")?.optInt("multiply") ?: 0
                    }.getOrDefault(0)
                }
                val favoriteFolderIds = async {
                    runCatching {
                        favoriteFolderOptions(video, cookie)
                            .filter(FavoriteFolderOption::selected)
                            .mapTo(linkedSetOf(), FavoriteFolderOption::id)
                    }.getOrDefault(emptySet())
                }
                VideoEngagementState(
                    liked = liked.await(),
                    coinCount = coinCount.await(),
                    favoriteFolderIds = favoriteFolderIds.await(),
                )
            }
        }
    }

    suspend fun favoriteFolderOptions(video: VideoItem, cookie: String): List<FavoriteFolderOption> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "favoriteFolderOptions") {
            return@operation withActionSession(video, cookie, operation = "favorite_folders") { session ->
                val accountMid = cookieValue(cookie, "DedeUserID")?.toLongOrNull()
                    ?: account(session.cookie)?.mid
                    ?: throw BiliApiException("请先登录 B 站账号")
                val root = checked(
                    getJson(
                        "$API_BASE/x/v3/fav/folder/created/list-all" +
                            "?up_mid=$accountMid&type=2&rid=${video.aid}",
                        cookie = session.cookie,
                        referer = session.referer,
                    ),
                )
                root.optJSONObject("data")
                    ?.optJSONArray("list")
                    ?.objects()
                    .orEmpty()
                    .map { folder ->
                        FavoriteFolderOption(
                            id = folder.optLong("id", folder.optLong("fid")),
                            title = cleanText(folder.optString("title", "未命名收藏夹")),
                            mediaCount = folder.optInt("media_count"),
                            selected = folder.optInt("fav_state") == 1 || folder.optBoolean("fav_state"),
                        )
                    }
                    .filter { it.id > 0 }
            }
        }
    }

    suspend fun likeVideo(video: VideoItem, cookie: String, liked: Boolean = true): String {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "likeVideo") {
            withActionSession(video, cookie, operation = "like") { session ->
                val csrf = csrfToken(session.cookie)
                checked(
                    postForm(
                        url = "$API_BASE/x/web-interface/archive/like",
                        parameters = mapOf(
                            "aid" to video.aid.toString(),
                            "like" to if (liked) "1" else "2",
                            "csrf" to csrf,
                            "csrf_token" to csrf,
                        ),
                        cookie = session.cookie,
                        referer = session.referer,
                    ),
                )
            }
            if (liked) "点赞成功" else "已取消点赞"
        }
    }

    suspend fun setPgcFollowing(seasonId: Long, cookie: String, following: Boolean, seasonType: Int = 1): String {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "setPgcFollowing") {
            if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
            if (seasonId <= 0L) throw BiliApiException("当前番剧暂不支持追番操作")
            val csrf = csrfToken(cookie)
            val action = if (following) "add" else "del"
            val url = "$API_BASE/pgc/web/follow/$action"
            val parameters = mapOf(
                "season_id" to seasonId.toString(),
                "csrf" to csrf,
                "csrf_token" to csrf,
            )
            val referer = "${WEB_REFERER}bangumi/play/ss$seasonId"
            val requestCookie = normalizeCookieForRequest(cookie)
            val primaryResult = runCatching {
                checked(
                    postForm(
                        url = url,
                        parameters = parameters,
                        cookie = requestCookie,
                        referer = referer,
                    ),
                )
            }
            primaryResult.exceptionOrNull()?.let { error ->
                if (!error.message.orEmpty().contains("-401")) throw error
                val query = parameters.entries.joinToString("&") { (key, value) ->
                    "${encode(key)}=${encode(value)}"
                }
                checked(
                    getJson(
                        url = "$url?$query",
                        cookie = requestCookie,
                        referer = referer,
                    ),
                )
            }
            val label = if (seasonType in setOf(1, 4)) "追番" else "追剧"
            AccountDataChanges.changed(cookie, if (seasonType in setOf(1, 4)) AccountDataKind.Bangumi else AccountDataKind.Drama)
            if (following) "${label}成功" else "已取消$label"
        }
    }

    suspend fun coinVideo(video: VideoItem, cookie: String): String {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "coinVideo") {
            withActionSession(video, cookie, operation = "coin") { session ->
                val csrf = csrfToken(session.cookie)
                checked(
                    postForm(
                        url = "$API_BASE/x/web-interface/coin/add",
                        parameters = mapOf(
                            "aid" to video.aid.toString(),
                            "multiply" to "1",
                            "select_like" to "0",
                            "csrf" to csrf,
                            "csrf_token" to csrf,
                        ),
                        cookie = session.cookie,
                        referer = session.referer,
                    ),
                )
            }
            "投币成功"
        }
    }

    suspend fun updateFavoriteFolders(
        video: VideoItem,
        cookie: String,
        previousFolderIds: Set<Long>,
        selectedFolderIds: Set<Long>,
    ): String {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "updateFavoriteFolders") {
            requireActionSession(video, cookie)
            val addFolderIds = selectedFolderIds - previousFolderIds
            val removeFolderIds = previousFolderIds - selectedFolderIds
            if (addFolderIds.isEmpty() && removeFolderIds.isEmpty()) {
                return@operation if (selectedFolderIds.isEmpty()) "未收藏" else "收藏夹未发生变化"
            }
            val csrf = csrfToken(cookie)
            val parameters = linkedMapOf(
                "rid" to video.aid.toString(),
                "type" to "2",
                "csrf" to csrf,
                "csrf_token" to csrf,
            ).apply {
                if (addFolderIds.isNotEmpty()) put("add_media_ids", addFolderIds.joinToString(","))
                if (removeFolderIds.isNotEmpty()) put("del_media_ids", removeFolderIds.joinToString(","))
            }
            withActionSession(video, cookie, operation = "favorite_update") { session ->
                checked(
                    postForm(
                        url = "$API_BASE/x/v3/fav/resource/deal",
                        parameters = parameters,
                        cookie = session.cookie,
                        referer = session.referer,
                    ),
                )
            }
            AccountDataChanges.changed(cookie, AccountDataKind.Favorites)
            return@operation when {
                selectedFolderIds.isEmpty() -> "已取消收藏"
                addFolderIds.isNotEmpty() && removeFolderIds.isNotEmpty() -> "已更新收藏夹"
                addFolderIds.isNotEmpty() -> "收藏成功"
                else -> "已从所选收藏夹移除"
            }
        }
    }

    suspend fun deleteHistory(video: VideoItem, cookie: String) {
        com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "deleteHistory") {
            if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
            val historyId = when {
                (video.isPgc || video.epId > 0L) && video.seasonId > 0L -> "pgc_${video.seasonId}"
                (video.isPgc || video.epId > 0L) && video.epId > 0L -> "pgc_${video.epId}"
                video.aid > 0L -> "archive_${video.aid}"
                else -> throw BiliApiException("这条历史记录缺少可删除的标识")
            }
            val csrf = csrfToken(cookie)
            checked(
                postForm(
                    url = "$API_BASE/x/v2/history/delete",
                    parameters = mapOf(
                        "kid" to historyId,
                        "csrf" to csrf,
                        "csrf_token" to csrf,
                    ),
                    cookie = cookie,
                    referer = WEB_REFERER,
                ),
            )
        }
    }

    suspend fun historyPage(cookie: String, cursor: String = ""): VideoPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "historyPage", mapOf("hasCursor" to cursor.isNotBlank())) {
            if (cookie.isBlank()) return@operation VideoPage(emptyList(), hasMore = false)
            val historyCursor = HistoryCursor.decode(cursor)
            val root = checked(
                getJson(
                    "$API_BASE/x/web-interface/history/cursor?max=${historyCursor.max}" +
                        "&business=${encode(historyCursor.business)}" +
                        "&view_at=${historyCursor.viewAt}&type=&ps=20",
                    cookie = cookie,
                ),
            )
            val data = root.requiredObject("data", "观看历史")
            val items = data.requiredArray("list", "观看历史")
                .objects()
                .mapNotNull(::historyVideo)
                .let(::collapsePlaybackHistory)
            val next = data.optJSONObject("cursor")
            val nextCursor = HistoryCursor(
                max = next?.optLong("max") ?: 0L,
                business = next?.optString("business").orEmpty(),
                viewAt = next?.optLong("view_at") ?: 0L,
            ).encode()
            val hasMore = data.optBoolean("has_more", items.isNotEmpty()) || data.optInt("has_more") == 1
            VideoPage(items = items, nextCursor = nextCursor, hasMore = hasMore && nextCursor != cursor)
        }
    }

    internal fun historyVideo(item: JSONObject): VideoItem? {
        val history = item.optJSONObject("history") ?: return null
        val business = history.optString("business")
        val isPgc = business.equals("pgc", ignoreCase = true)
        val bvid = history.optString("bvid")
        val epId = history.optLong("epid")
        if (!isPgc && bvid.isBlank()) return null
        if (isPgc && epId <= 0L && bvid.isBlank()) return null
        val seasonId = if (isPgc) {
            sequenceOf(
                history.optLong("sid"),
                history.optLong("season_id"),
                item.optLong("sid"),
                item.optLong("season_id"),
                item.optLong("kid"),
                item.optJSONObject("bangumi")?.optJSONObject("season")?.optLong("season_id") ?: 0L,
                item.optJSONObject("cheese")?.optLong("season_id") ?: 0L,
            ).firstOrNull { it > 0L } ?: 0L
        } else {
            0L
        }
        val duration = item.optLong("duration").coerceAtLeast(0L)
        val progress = item.optLong("progress")
        val watchedAt = item.optLong("view_at")
        val title = cleanText(item.optString("title"))
        val historyKey = if (isPgc && seasonId > 0L) {
            "pgc-season:$seasonId"
        } else if (isPgc && title.isNotBlank()) {
            "pgc-title:${title.trim().lowercase(Locale.ROOT)}"
        } else {
            ""
        }
        val stableId = when {
            isPgc && seasonId > 0L -> "pgc-history:ss$seasonId"
            isPgc && title.isNotBlank() -> "pgc-history:$title"
            bvid.isNotBlank() -> bvid
            else -> "ep$epId"
        }
        val colors = accentColors(stableId)
        val showTitle = cleanText(item.optString("show_title"))
        val author = cleanText(item.optString("author_name"))
        val tagName = cleanText(item.optString("tag_name"))
        val cover = item.optString("cover").ifBlank {
            item.optJSONArray("covers")?.optString(0).orEmpty()
        }
        return VideoItem(
            id = stableId,
            title = title,
            subtitle = if (isPgc) showTitle.ifBlank { tagName.ifBlank { "番剧影视" } } else {
                author.ifBlank { "观看历史" }
            },
            description = "上次看到 ${formatDuration(progress.coerceAtLeast(0))}",
            duration = formatDuration(duration),
            category = tagName.ifBlank { if (isPgc) "番剧影视" else "观看历史" },
            views = if (progress < 0) "已看完" else "看到 ${formatDuration(progress)}",
            accentStart = colors.first,
            accentEnd = colors.second,
            videoUrl = "",
            coverUrl = secureUrl(cover),
            bvid = bvid,
            aid = if (isPgc) 0L else history.optLong("oid"),
            cid = history.optLong("cid"),
            epId = epId,
            seasonId = seasonId,
            isPgc = isPgc,
            badge = cleanText(item.optString("badge")),
            watchedAt = watchedAt,
            progressSeconds = if (progress < 0) duration else progress.coerceAtLeast(0),
            durationSeconds = duration,
            historyKey = historyKey,
            archiveTitle = if (!isPgc) title else "",
            partTitle = if (!isPgc) cleanText(item.optString("part")) else "",
            partNumber = if (!isPgc) history.optInt("page") else 0,
        )
    }

    suspend fun dynamicPage(
        cookie: String,
        offset: String = "",
        hostMid: Long = 0L,
    ): DynamicFeedPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "dynamicPage") {
            if (cookie.isBlank()) return@operation DynamicFeedPage(emptyList(), "", hasMore = false)
            val parameters = linkedMapOf(
                "timezone_offset" to "-480",
                "type" to "video",
                "platform" to "web",
                "features" to "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote," +
                    "decorationCard,onlyfansAssetsV2,forwardListHidden,ugcDelete",
            ).apply {
                if (offset.isNotBlank()) put("offset", offset)
                if (hostMid > 0L) put("host_mid", hostMid.toString())
            }
            val query = parameters.entries.joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
            val root = checked(
                getJson(
                    "$API_BASE/x/polymer/web-dynamic/v1/feed/all?$query",
                    cookie = cookie,
                ),
            )
            val data = root.requiredObject("data", "动态列表")
            val items = data.requiredArray("items", "动态列表")
                .objects()
                .mapNotNull(::dynamicFeedItemFromJson)
                .distinctBy(DynamicFeedItem::id)
            val nextOffset = data.optString("offset")
            val serverHasMore = data.optBoolean("has_more", items.isNotEmpty()) || data.optInt("has_more") == 1
            return@operation DynamicFeedPage(
                items = items,
                nextOffset = nextOffset,
                hasMore = serverHasMore && nextOffset.isNotBlank() && nextOffset != offset,
            )
        }
    }

    suspend fun dynamicFrequentCreators(cookie: String): List<DynamicUpItem> {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "dynamicFrequentCreators") {
            if (cookie.isBlank()) return@operation emptyList()
            val root = checked(
                getJson(
                    "$API_BASE/x/polymer/web-dynamic/v1/portal?up_list_more=1",
                    cookie = cookie,
                ),
            )
            dynamicUpItemsFromPortal(root.requiredObject("data", "动态 UP 列表"))
        }
    }

    internal fun dynamicUpItemsFromPortal(data: JSONObject?): List<DynamicUpItem> {
        val value = data?.opt("up_list")
        val items = when (value) {
            is JSONArray -> value.objects()
            is JSONObject -> value.optJSONArray("items")?.objects().orEmpty()
            else -> emptyList()
        }
        return items.mapNotNull { item ->
            val mid = item.optLong("mid")
            if (mid <= 0L) return@mapNotNull null
            DynamicUpItem(
                mid = mid,
                name = cleanText(item.optString("uname", item.optString("name", "B站UP主"))),
                avatarUrl = secureUrl(item.optString("face", item.optString("avatar"))),
                hasUpdate = item.optBoolean("has_update") || item.optInt("has_update") == 1,
            )
        }.distinctBy(DynamicUpItem::mid)
    }

    internal fun dynamicFeedItemFromJson(item: JSONObject): DynamicFeedItem? {
        if (!item.optBoolean("visible", true)) return null
        val id = item.optString("id_str").ifBlank { item.optLong("id").toString() }
        if (id.isBlank() || id == "0") return null
        val itemType = item.optString("type")

        val modules = item.optJSONObject("modules") ?: return null
        val author = modules.optJSONObject("module_author")
        val ownDynamic = modules.optJSONObject("module_dynamic")
        val ownDescription = dynamicDescription(ownDynamic)
        val ownMajor = ownDynamic?.optJSONObject("major")
        val original = item.optJSONObject("orig")
        val contentModules = if (ownMajor != null) modules else original?.optJSONObject("modules") ?: modules
        val contentDynamic = contentModules.optJSONObject("module_dynamic")
        val contentMajor = ownMajor ?: contentDynamic?.optJSONObject("major")
        val contentAuthor = contentModules.optJSONObject("module_author") ?: author
        val contentDescription = dynamicDescription(contentDynamic)
        val major = dynamicMajorContent(contentMajor, contentAuthor)
        if (major.playableVideo == null) return null
        val isForward = itemType == "DYNAMIC_TYPE_FORWARD"
        val title = when {
            isForward && ownDescription.isNotBlank() -> ownDescription
            major.title.isNotBlank() -> major.title
            ownDescription.isNotBlank() -> ownDescription
            contentDescription.isNotBlank() -> contentDescription
            else -> "动态"
        }.take(160)
        val description = buildList {
            if (isForward && major.title.isNotBlank() && major.title != title) add(major.title)
            if (contentDescription.isNotBlank() && contentDescription != title) add(contentDescription)
            if (major.description.isNotBlank() && major.description !in this && major.description != title) {
                add(major.description)
            }
        }.joinToString(" · ").take(320)
        val authorName = cleanText(author?.optString("name", "B站UP主").orEmpty()).ifBlank { "B站UP主" }
        val targetUrl = major.targetUrl.ifBlank {
            absoluteBiliUrl(item.optString("jump_url")).ifBlank { "https://t.bilibili.com/$id" }
        }

        return DynamicFeedItem(
            id = id,
            typeLabel = dynamicTypeLabel(itemType, contentMajor?.optString("type")),
            title = title,
            description = description,
            coverUrls = major.coverUrls,
            authorId = author?.optLong("mid") ?: 0L,
            authorName = authorName,
            authorAvatarUrl = secureUrl(author?.optString("face").orEmpty()),
            publishedText = cleanText(author?.optString("pub_time", "刚刚").orEmpty()),
            statsText = dynamicStatsText(modules.optJSONObject("module_stat")),
            targetUrl = targetUrl,
            playableVideo = major.playableVideo,
        )
    }

    internal data class DynamicMajorContent(
        val title: String = "",
        val description: String = "",
        val coverUrls: List<String> = emptyList(),
        val targetUrl: String = "",
        val playableVideo: VideoItem? = null,
    )

    suspend fun creatorVideos(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 18,
        cookie: String = "",
        order: String = "pubdate",
        keyword: String = "",
    ): List<VideoItem> = com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "creatorVideos", mapOf("pageNum" to page, "pageSize" to pageSize)) { creatorVideosPage(
        mid = mid,
        page = page,
        pageSize = pageSize,
        cookie = cookie,
        order = order,
        keyword = keyword,
    ).items }

    suspend fun creatorVideosPage(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 18,
        cookie: String = "",
        order: String = "pubdate",
        keyword: String = "",
    ): CreatorVideosPage {
        suspend fun diagnosticWork(): CreatorVideosPage {
        if (mid <= 0) return CreatorVideosPage(emptyList(), page, pageSize, 0, false)
        suspend fun loadVideos(requestCookie: String): CreatorVideosPage {
            val signed = signedWbiQuery(
                parameters = linkedMapOf(
                    "mid" to mid.toString(),
                    "pn" to page.toString(),
                    "ps" to pageSize.toString(),
                    "order" to order
                        .takeIf { it == "pubdate" || it == "click" }
                        .orEmpty()
                        .ifBlank { "pubdate" },
                    "tid" to "0",
                ).apply {
                    if (keyword.isNotBlank()) put("keyword", keyword.trim())
                },
                cookie = requestCookie,
            )
            val response = request(
                url = "$API_BASE/x/space/wbi/arc/search?$signed",
                cookie = requestCookie,
                referer = "$SPACE_REFERER_BASE/$mid/",
            )
            if (cookie.isBlank() && response.cookies.isNotBlank()) {
                guestCookieMutex.withLock {
                    cachedGuestCookie = mergeCookies(cachedGuestCookie, response.cookies)
                }
            }
            val root = checked(response.json)
            val data = root.requiredObject("data", "UP主投稿")
            val list = data.requiredObject("list", "UP主投稿")
            val vlist = list.requiredArray("vlist", "UP主投稿")
            val videos = vlist
                .objects()
                .map { item ->
                archiveVideo(item).copy(
                    authorId = mid,
                    publishedAt = item.optLong("created"),
                    publishedText = item.optLong("created")
                        .takeIf { it > 0 }
                        ?.let(::formatUnixTime)
                        .orEmpty(),
                    duration = item.optString("length").ifBlank { parseDuration(item.opt("duration")) },
                )
            }
            val pageInfo = data.optJSONObject("page")
            val responsePage = pageInfo?.optInt("pn", page).takeIf { it != null && it > 0 } ?: page
            val responsePageSize = pageInfo?.optInt("ps", pageSize)
                .takeIf { it != null && it > 0 } ?: pageSize
            val total = pageInfo?.optInt("count", 0)?.coerceAtLeast(0) ?: 0
            return CreatorVideosPage(
                items = videos.distinctBy(VideoItem::id),
                page = responsePage,
                pageSize = responsePageSize,
                total = total,
                hasMore = pageHasMore(
                    responsePage = responsePage,
                    responsePageSize = responsePageSize,
                    total = total,
                    itemCount = vlist.length(),
                ),
            )
        }

        if (cookie.isNotBlank()) return loadVideos(cookie)

        return runCatching {
            creatorVideosFromAppApi(
                mid = mid,
                page = page,
                pageSize = pageSize,
                order = order,
                keyword = keyword,
            )
        }.recoverCatching { appError ->
            runCatching {
                DiagnosticLogger.event(
                    category = "network",
                    name = "creator_guest_web_fallback",
                    fields = mapOf(
                        "mid" to mid,
                        "reason" to appError.message.orEmpty(),
                    ),
                )
            }
            loadVideos(guestCookie())
        }
            .recoverCatching { error ->
                if (!error.isGuestRiskControl()) throw error
                runCatching {
                    DiagnosticLogger.event(
                        category = "network",
                        name = "creator_guest_retry",
                        fields = mapOf("mid" to mid),
                    )
                }
                loadVideos(guestCookie(forceRefresh = true))
            }
            .recoverCatching { error ->
                if (error.isGuestRiskControl()) {
                    throw BiliApiException("游客访问触发 B 站风控，请稍后重试或登录账号")
                }
                throw error
            }
            .getOrThrow()

        }
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "creatorVideosPage", mapOf("pageNum" to page, "pageSize" to pageSize)) { diagnosticWork() }
    }

    internal suspend fun guestCookie(forceRefresh: Boolean = false): String {
        guestCookieProviderOverride?.let { return it(forceRefresh) }
        if (!forceRefresh && cachedGuestCookie.isNotBlank()) return cachedGuestCookie
        return guestCookieMutex.withLock {
            if (forceRefresh || cachedGuestCookie.isBlank()) {
                var session = requestGuestCookies()
                val navigation = request(
                    url = "$API_BASE/x/web-interface/nav",
                    cookie = session,
                ).also { response ->
                    if (response.cookies.isNotBlank()) {
                        session = mergeCookies(session, response.cookies)
                    }
                }.json
                cachedWbiKey = wbiMixinKey(navigation)
                cachedWbiKeyAtMs = System.currentTimeMillis()
                cachedGuestCookie = session
                runCatching {
                    DiagnosticLogger.event(
                        category = "network",
                        name = "guest_session_ready",
                        fields = mapOf(
                            "cookieNames" to session
                                .split(';')
                                .map { it.substringBefore('=').trim() }
                                .filter(String::isNotBlank)
                                .joinToString(","),
                        ),
                    )
                }
            }
            cachedGuestCookie
        }
    }

    suspend fun creatorProfile(mid: Long, cookie: String = ""): CreatorProfile {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "creatorProfile") {
            require(mid > 0) { "UP主 UID 无效" }
            val root = checked(
                getJson(
                    "$API_BASE/x/web-interface/card?mid=$mid&photo=true",
                    cookie = cookie,
                ),
            )
            val data = root.getJSONObject("data")
            val card = data.optJSONObject("card") ?: JSONObject()
            val space = data.optJSONObject("space")
            val officialTitle = cleanText(
                card.optJSONObject("Official")?.optString("title").orEmpty(),
            ).ifBlank {
                cleanText(card.optJSONObject("official_verify")?.optString("desc").orEmpty())
            }
            return@operation CreatorProfile(
                mid = mid,
                name = cleanText(card.optString("name", "B站UP主")),
                avatarUrl = secureUrl(card.optString("face")),
                bannerUrl = secureUrl(
                    space?.optString("l_img").orEmpty().ifBlank { space?.optString("s_img").orEmpty() },
                ),
                signature = cleanText(card.optString("sign")),
                officialTitle = officialTitle,
                level = card.optJSONObject("level_info")?.optInt("current_level") ?: 0,
                vipLabel = cleanText(
                    card.optJSONObject("vip")
                        ?.optJSONObject("label")
                        ?.optString("text")
                        .orEmpty(),
                ),
                followingCount = card.optLong("attention"),
                followerCount = data.optLong("follower", card.optLong("fans")),
                likeCount = data.optLong("like_num"),
                videoCount = data.optInt("archive_count"),
                isFollowing = data.optBoolean("following"),
            )
        }
    }

    suspend fun creatorCollections(mid: Long, cookie: String = ""): List<CreatorCollection> {
        suspend fun diagnosticWork(): List<CreatorCollection> {
        if (mid <= 0) return emptyList()
        val root = checked(
            getJson(
                "$API_BASE/x/polymer/web-space/seasons_series_list" +
                    "?mid=$mid&page_num=1&page_size=20",
                cookie = cookie,
                referer = "https://space.bilibili.com/$mid/",
            ),
        )
        val itemLists = root.requiredObject("data", "UP主合集")
            .requiredObject("items_lists", "UP主合集")

        fun parseCollections(array: JSONArray?, kind: String): List<CreatorCollection> = array
            ?.objects()
            .orEmpty()
            .mapNotNull { item ->
                val meta = item.optJSONObject("meta") ?: return@mapNotNull null
                val id = if (kind == "合集") meta.optLong("season_id") else meta.optLong("series_id")
                if (id <= 0) return@mapNotNull null
                CreatorCollection(
                    id = id,
                    title = cleanText(meta.optString("title", meta.optString("name", "未命名$kind"))),
                    description = cleanText(meta.optString("description")),
                    coverUrl = secureUrl(meta.optString("cover")).ifBlank {
                        secureUrl(item.optJSONArray("archives")?.optJSONObject(0)?.optString("pic").orEmpty())
                    },
                    videoCount = meta.optInt("total"),
                    kind = kind,
                )
            }

        return (
            parseCollections(itemLists.optJSONArray("seasons_list"), "合集") +
                parseCollections(itemLists.optJSONArray("series_list"), "系列")
            ).distinctBy { "${it.kind}-${it.id}" }

        }
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "creatorCollections") { diagnosticWork() }
    }

    suspend fun creatorCollectionVideosPage(
        mid: Long,
        collectionId: Long,
        kind: String,
        page: Int = 1,
        pageSize: Int = 30,
        cookie: String = "",
    ): CreatorCollectionVideosPage {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "creatorCollectionVideosPage", mapOf("pageNum" to page, "pageSize" to pageSize)) {
            if (mid <= 0L || collectionId <= 0L) {
                return@operation CreatorCollectionVideosPage(emptyList(), page, pageSize, 0, hasMore = false)
            }
            val url = if (kind == "合集") {
                "$API_BASE/x/polymer/web-space/seasons_archives_list" +
                    "?mid=$mid&season_id=$collectionId&sort_reverse=false&page_num=$page&page_size=$pageSize"
            } else {
                "$API_BASE/x/series/archives" +
                    "?mid=$mid&series_id=$collectionId&only_normal=true&sort=desc&pn=$page&ps=$pageSize"
            }
            val root = checked(
                getJson(
                    url,
                    cookie = cookie,
                    referer = "https://space.bilibili.com/$mid/",
                ),
            )
            return@operation decodeCreatorCollectionVideosPage(
                root = root,
                requestedPage = page,
                requestedPageSize = pageSize,
                authorId = mid,
                kind = kind,
            )
        }
    }

    internal fun decodeCreatorCollectionVideosPage(
        body: String,
        requestedPage: Int = 1,
        requestedPageSize: Int = 30,
        authorId: Long = 0L,
        kind: String = "合集",
    ): CreatorCollectionVideosPage {
        return decodeCreatorCollectionVideosPage(
            root = checked(JSONObject(body)),
            requestedPage = requestedPage,
            requestedPageSize = requestedPageSize,
            authorId = authorId,
            kind = kind,
        )
    }

    private fun decodeCreatorCollectionVideosPage(
        root: JSONObject,
        requestedPage: Int,
        requestedPageSize: Int,
        authorId: Long,
        kind: String,
    ): CreatorCollectionVideosPage {
        val data = root.requiredObject("data", "UP主合集内容")
        val pageInfo = data.optJSONObject("page")
        val responsePage = pageInfo?.optInt("page_num", 0)?.takeIf { it > 0 }
            ?: data.optInt("pn", requestedPage).takeIf { it > 0 }
            ?: requestedPage
        val responsePageSize = pageInfo?.optInt("page_size", 0)?.takeIf { it > 0 }
            ?: data.optInt("ps", requestedPageSize).takeIf { it > 0 }
            ?: requestedPageSize
        val metaTotal = data.optJSONObject("meta")?.optInt("total", 0) ?: 0
        val pageTotal = pageInfo?.optInt("total", 0) ?: 0
        val total = data.optInt("total", 0).takeIf { it > 0 }
            ?: metaTotal.takeIf { it > 0 }
            ?: pageTotal
        val archiveArray = data.requiredArray("archives", "UP主合集内容")
        val archives = archiveArray
            .objects()
            .map { archive ->
                archiveVideo(archive).copy(
                    subtitle = kind,
                    authorId = authorId,
                )
            }
            .filter { it.aid > 0L || it.bvid.isNotBlank() }
            .distinctBy(VideoItem::id)
        val hasMore = pageHasMore(
            responsePage = responsePage,
            responsePageSize = responsePageSize,
            total = total,
            reportedHasMore = data.takeIf { it.has("has_more") }
                ?.let { jsonFlag(it, "has_more") },
            itemCount = archiveArray.length(),
        )
        return CreatorCollectionVideosPage(
            items = archives,
            page = responsePage,
            pageSize = responsePageSize,
            total = total,
            hasMore = hasMore,
        )
    }

    suspend fun setCreatorFollowing(mid: Long, cookie: String, following: Boolean): String {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "setCreatorFollowing") {
            if (mid <= 0) throw BiliApiException("UP主 UID 无效")
            if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
            checked(
                postForm(
                    "$API_BASE/x/relation/modify",
                    mapOf(
                        "fid" to mid.toString(),
                        "act" to if (following) "1" else "2",
                        "re_src" to "11",
                        "csrf" to csrfToken(cookie),
                    ),
                    cookie,
                ),
            )
            AccountDataChanges.changed(cookie, AccountDataKind.Creators)
            if (following) "关注成功" else "已取消关注"
        }
    }

    suspend fun generateQrLogin(): QrLoginInfo {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "generateQrLogin") {
            val root = checked(getJson("$PASSPORT_BASE/x/passport-login/web/qrcode/generate"))
            val data = root.getJSONObject("data")
            return@operation QrLoginInfo(
                url = data.getString("url"),
                key = data.getString("qrcode_key"),
            )
        }
    }

    suspend fun pollQrLogin(key: String): QrPollResult {
        return com.bili.tv.diagnostics.DiagnosticTrace.operation("api", "pollQrLogin") {
            val response = request(
                "$PASSPORT_BASE/x/passport-login/web/qrcode/poll?qrcode_key=${encode(key)}",
            )
            val root = checked(response.json)
            val data = root.getJSONObject("data")
            return@operation when (data.optInt("code")) {
                0 -> {
                    val cookie = mergeCookies(
                        existing = response.cookies,
                        incoming = cookiesFromCallbackUrl(data.optString("url")),
                    )
                    if (!hasBiliLoginSession(cookie)) {
                        throw BiliApiException("登录成功，但账号会话不完整，请刷新二维码重试")
                    }
                    QrPollResult.Success(cookie)
                }

                86090 -> QrPollResult.Scanned
                86038 -> QrPollResult.Expired
                else -> QrPollResult.Waiting
            }
        }
    }

    internal fun pgcDetailFromResult(video: VideoItem, result: JSONObject): VideoItem {
        val seasonId = video.seasonId.takeIf { it > 0L } ?: result.optLong("season_id")
        val episodes = result.optJSONArray("episodes")?.objects().orEmpty()
        val episode = episodes.firstOrNull { candidate ->
            (video.epId > 0L && candidate.optLong("id") == video.epId) ||
                (video.cid > 0L && candidate.optLong("cid") == video.cid) ||
                (video.bvid.isNotBlank() && candidate.optString("bvid") == video.bvid)
        } ?: episodes.firstOrNull()
        val bvid = episode?.optString("bvid").orEmpty()
        val colors = accentColors("ss$seasonId")
        val durationMs = episode?.optLong("duration") ?: 0L
        val seasonType = result.optInt("type", video.seasonType)
        val episodeIndex = episodes.indexOfFirst { candidate ->
            candidate.optLong("id") == episode?.optLong("id")
        }
        val episodeLabel = pgcEpisodeLabel(episode, episodeIndex)
        val officialSubtitle = pgcOfficialSubtitle(result)
        val cardMetadata = pgcSeasonCardMetadataFromResult(result)
        return video.copy(
            id = "ss$seasonId",
            title = cleanText(result.optString("title", video.title)),
            subtitle = episodeLabel.ifBlank {
                cleanText(episode?.optString("long_title", video.subtitle).orEmpty())
            },
            description = cleanText(result.optString("evaluate", video.description)),
            duration = if (durationMs > 0) formatDuration(durationMs / 1000) else video.duration,
            category = seasonTypeName(seasonType),
            views = result.optJSONObject("stat")?.optString("views", video.views) ?: video.views,
            danmaku = pgcDanmakuText(result.optJSONObject("stat")).ifBlank { video.danmaku },
            accentStart = colors.first,
            accentEnd = colors.second,
            coverUrl = secureUrl(result.optString("cover", video.coverUrl)),
            landscapeCoverUrl = secureUrl(episode?.optString("cover").orEmpty()),
            seasonLandscapeCoverUrl = pgcSeasonLandscapeCover(result, seasonId)
                .ifBlank { video.seasonLandscapeCoverUrl },
            bvid = bvid,
            aid = episode?.optLong("aid") ?: video.aid,
            cid = episode?.optLong("cid") ?: 0L,
            epId = episode?.optLong("id") ?: 0L,
            seasonId = seasonId,
            seasonType = seasonType,
            isPgc = true,
            officialSubtitle = officialSubtitle,
            durationSeconds = (durationMs / 1000L).coerceAtLeast(0L),
            pgcSeriesId = result.optJSONObject("series")?.optLong("series_id")?.takeIf { it > 0 }
                ?: video.pgcSeriesId,
            rating = pgcRatingText(result).ifBlank { video.rating },
            episodeCount = cardMetadata.episodeCount.takeIf { it > 0 } ?: video.episodeCount,
            badge = video.badge.ifBlank { cardMetadata.badge },
            publishedText = cleanText(result.optJSONObject("publish")?.optString("pub_time_show").orEmpty())
                .ifBlank { video.publishedText },
            seasonEpisodeText = cleanText(result.optJSONObject("new_ep")?.optString("desc").orEmpty())
                .ifBlank { cleanText(result.optString("index_show")) }.ifBlank { video.seasonEpisodeText },
            genreTags = result.optJSONArray("styles")?.let { styles ->
                (0 until styles.length()).mapNotNull { index ->
                    val tag = when (val value = styles.opt(index)) {
                        is String -> cleanText(value)
                        is JSONObject -> cleanText(value.optString("name"))
                        else -> ""
                    }
                    tag.takeIf { it.isNotBlank() }
                }.distinct()
            } ?: video.genreTags,
        )
    }

    internal fun pgcEpisodeLabel(episode: JSONObject?, zeroBasedIndex: Int): String {
        if (episode == null) return ""
        val rawIndex = cleanText(
            episode.optString("index_show").ifBlank {
                episode.optString("index_title").ifBlank { episode.optString("title") }
            },
        )
        val indexLabel = when {
            rawIndex.matches(Regex("^\\d+$")) -> "第${rawIndex}话"
            rawIndex.matches(Regex("^第\\s*\\d+\\s*[话集]?$")) -> {
                rawIndex
            }
            rawIndex.isNotBlank() -> rawIndex
            else -> ""
        }
        val detail = cleanText(episode.optString("long_title")).ifBlank {
            cleanText(episode.optString("title")).takeUnless {
                it.matches(Regex("^(?:\\d+|第\\s*\\d+\\s*[话集]?)$"))
            }.orEmpty()
        }
        return listOf(indexLabel, detail)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(" · ")
    }

    internal fun pgcEpisodeIndexLabel(episode: JSONObject, zeroBasedIndex: Int): String {
        val raw = cleanText(episode.optString("index_show").ifBlank {
            episode.optString("index_title").ifBlank { episode.optString("title") }
        })
        return when {
            raw.matches(Regex("^\\d+$")) -> raw
            raw.matches(Regex("^第\\s*\\d+\\s*[话集]?$")) -> Regex("\\d+").find(raw)?.value.orEmpty()
            raw.uppercase(Locale.ROOT) in setOf("SP", "OVA", "OAD", "PV") -> raw
            else -> ""
        }
    }

    internal data class PgcSeasonCardWatchProgress(
        val episodeLabel: String = "",
        val positionSeconds: Long = 0L,
        val durationSeconds: Long = 0L,
    )

    internal fun pgcSeriesFromResult(video: VideoItem, result: JSONObject): List<VideoItem> {
        val seriesTitle = cleanText(
            result.optJSONObject("series")?.optString("series_title").orEmpty(),
        )
        return result.optJSONArray("seasons")
            ?.objects()
            .orEmpty()
            .mapNotNull { season ->
                val seasonId = season.optLong("season_id")
                if (seasonId <= 0L) return@mapNotNull null
                val seasonType = season.optInt("season_type", video.seasonType)
                val seasonName = cleanText(season.optString("season_title"))
                    .ifBlank { seasonTypeName(seasonType) }
                val newEpisode = season.optJSONObject("new_ep")
                val stat = season.optJSONObject("stat")
                val rating = pgcRatingText(season)
                val officialSubtitle = pgcOfficialSubtitle(season)
                val colors = accentColors("ss$seasonId")
                VideoItem(
                    id = "ss$seasonId",
                    title = if (seriesTitle.isBlank() || seasonName in seriesTitle) {
                        seasonName
                    } else {
                        "$seriesTitle · $seasonName"
                    },
                    subtitle = officialSubtitle,
                    description = seriesTitle,
                    duration = cleanText(newEpisode?.optString("index_show").orEmpty()).ifBlank { "剧集" },
                    category = seasonTypeName(seasonType),
                    views = formatViews(stat?.optLong("views") ?: 0L),
                    danmaku = pgcDanmakuText(stat),
                    accentStart = colors.first,
                    accentEnd = colors.second,
                    videoUrl = "",
                    coverUrl = secureUrl(season.optString("cover")),
                    // Season poster is portrait; new_ep.cover is the official horizontal keyframe
                    // used by Bilibili's TV-style rails when the season provides one.
                    landscapeCoverUrl = secureUrl(newEpisode?.optString("cover").orEmpty()),
                    epId = newEpisode?.optLong("id") ?: 0L,
                    seasonId = seasonId,
                    seasonType = seasonType,
                    isPgc = true,
                    officialSubtitle = officialSubtitle,
                    badge = normalizeBadge(
                        season.optString("badge").ifBlank {
                            season.optJSONObject("badge_info")?.optString("text").orEmpty()
                        },
                    ),
                    rating = rating,
                )
            }
            .distinctBy { item -> item.seasonId }
    }

    internal suspend fun enrichPgcSeriesRatings(
        series: List<VideoItem>,
        cookie: String,
        currentSeasonId: Long,
    ): List<VideoItem> {
        if (series.isEmpty()) return series
        val semaphore = Semaphore(4)
        return coroutineScope {
            series.map { item ->
                async {
                    if (
                        item.seasonId <= 0L ||
                            item.seasonId == currentSeasonId ||
                            (item.rating.isNotBlank() && item.officialSubtitle.isNotBlank() && item.danmaku.isNotBlank())
                    ) {
                        item
                    } else {
                        val detail = try {
                            semaphore.withPermit {
                                pgcDetail(item, cookie)
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Throwable) {
                            null
                        }
                        val rating = pgcRatingCache[item.seasonId] ?: detail?.rating.orEmpty()
                        if (rating.isNotBlank()) {
                            pgcRatingCache.putIfAbsent(item.seasonId, rating)
                        }
                        val officialSubtitle = detail?.officialSubtitle.orEmpty()
                        item.copy(
                            danmaku = detail?.danmaku.orEmpty().ifBlank { item.danmaku },
                            subtitle = officialSubtitle.ifBlank { item.subtitle },
                            description = officialSubtitle.ifBlank { item.description },
                            officialSubtitle = officialSubtitle.ifBlank { item.officialSubtitle },
                            rating = rating.ifBlank { item.rating },
                        )
                    }
                }
            }.awaitAll()
        }
    }

    internal fun pgcDanmakuText(stat: JSONObject?): String {
        if (stat == null || !stat.has("danmakus") && !stat.has("danmaku")) return ""
        val count = stat.optLong("danmakus", stat.optLong("danmaku", -1L))
        return if (count >= 0L) formatCount(count) else ""
    }

    /**
     * PGC payloads use `share_sub_title` for the short text shown under a season title. Keep the
     * older spellings as compatibility fallbacks, but never replace missing official text with
     * the season type: the card should simply have no secondary line then.
     */
    internal fun pgcOfficialSubtitle(item: JSONObject): String = sequenceOf(
        "share_sub_title",
        "subTitle",
        "sub_title",
        "subtitle",
    ).map { key -> cleanText(item.optString(key)) }
        .firstOrNull(String::isNotBlank)
        .orEmpty()

    internal fun pgcEpisodeRequiresVip(episode: JSONObject): Boolean {
        val rights = episode.optJSONObject("rights")
        val sources = sequenceOf(episode, rights).filterNotNull()

        fun flag(source: JSONObject, key: String): Boolean {
            val value = source.opt(key)
            return when (value) {
                is Boolean -> value
                is Number -> value.toInt() != 0
                else -> cleanText(value?.toString().orEmpty()).lowercase(Locale.ROOT) in
                    setOf("1", "true", "yes")
            }
        }

        val badgeText = listOf(
            episode.optString("badge"),
            episode.optJSONObject("badge_info")?.optString("text").orEmpty(),
        ).asSequence()
            .map(::cleanText)
            .firstOrNull(String::isNotBlank)
            .orEmpty()
        return badgeText.contains("会员") || sources.any { source ->
            listOf("only_vip", "vip_only", "need_vip", "is_vip").any { key ->
                flag(source, key)
            }
        }
    }

    internal fun pgcSeasonLandscapeCover(item: JSONObject, seasonId: Long): String {
        fun artwork(value: JSONObject): String = sequenceOf(
            "ss_horizontal_cover", "horizontal_cover_169", "horizontal_cover_1610",
        ).map { secureUrl(value.optString(it)) }.firstOrNull(String::isNotBlank).orEmpty()
        return artwork(item).ifBlank {
            item.optJSONArray("seasons")?.objects().orEmpty()
                .firstOrNull { it.optLong("season_id") == seasonId }
                ?.let(::artwork).orEmpty()
        }
    }

    /** Only explicit watched-time text is interpreted; unknown numeric units are not guessed. */
    internal fun followedBangumiProgressSeconds(item: JSONObject): Long? {
        val candidates = listOf(
            item.optString("progress_text"), item.optString("watch_progress"),
            item.optString("watched_text"), item.optJSONObject("progress")?.optString("text").orEmpty(),
            (item.opt("progress") as? String).orEmpty(),
        )
        val time = candidates.firstNotNullOfOrNull { text ->
            watchedProgressPattern
                .find(cleanText(text))?.groupValues?.get(1)
        } ?: return null
        return time.split(':').fold(0L) { seconds, part -> seconds * 60 + part.toLong() }
    }

    internal fun pgcRelatedVideo(item: JSONObject, fallbackSeasonType: Int): VideoItem? {
        val seasonId = item.optLong("season_id")
        if (seasonId <= 0L) return null
        val seasonType = item.optInt("season_type").takeIf { it > 0 } ?: fallbackSeasonType
        val id = "ss$seasonId"
        val colors = accentColors(id)
        val rating = item.optJSONObject("rating")
            ?.opt("score")
            ?.toString()
            .orEmpty()
            .removeSuffix(".0")
        val styles = item.optJSONArray("styles")
            ?.objects()
            .orEmpty()
            .mapNotNull { style -> cleanText(style.optString("name")).takeIf(String::isNotBlank) }
        val newEpisode = item.optJSONObject("new_ep")
        val episodeLabel = cleanText(newEpisode?.optString("index_show").orEmpty())
        val subtitle = cleanText(item.optString("subtitle"))
        val reason = cleanText(item.optString("rcmd_reason"))
        val stat = item.optJSONObject("stat")
        return VideoItem(
            id = id,
            title = cleanText(item.optString("title", "未命名影视")),
            subtitle = buildList {
                rating.takeIf(String::isNotBlank)?.let { add("${it}分") }
                addAll(styles.take(2))
            }.joinToString(" · ").ifBlank {
                reason.ifBlank { subtitle.ifBlank { seasonTypeName(seasonType) } }
            },
            description = reason.ifBlank { subtitle },
            duration = episodeLabel.ifBlank { "剧集" },
            category = seasonTypeName(seasonType),
            views = formatViews(stat?.optLong("view") ?: 0L),
            accentStart = colors.first,
            accentEnd = colors.second,
            videoUrl = "",
            coverUrl = secureUrl(item.optString("cover")),
            landscapeCoverUrl = secureUrl(newEpisode?.optString("cover").orEmpty()),
            epId = newEpisode?.optLong("id") ?: 0L,
            seasonId = seasonId,
            seasonType = seasonType,
            isPgc = true,
            officialSubtitle = subtitle,
            danmaku = formatCount(stat?.optLong("danmaku") ?: 0L),
            badge = normalizeBadge(
                item.optString("badge").ifBlank {
                    item.optJSONObject("badge_info")?.optString("text").orEmpty()
                },
            ),
            rating = rating,
        )
    }

    internal suspend fun liveDanmakuConnection(roomId: Long, cookie: String): LiveDanmakuConnection {
        val session = mergeCookies(guestCookie(), normalizeCookieForRequest(cookie))
        val referer = "$LIVE_REFERER$roomId"
        val room = checked(getJson("$LIVE_API_BASE/room/v1/Room/room_init?id=$roomId", session, referer)).getJSONObject("data")
        val actualRoomId = room.optLong("room_id", roomId)
        val query = signedWbiQuery(mapOf("id" to actualRoomId.toString(), "type" to "0",
            "web_location" to "444.8"), session)
        val data = checked(getJson("$LIVE_API_BASE/xlive/web-room/v1/index/getDanmuInfo?$query", session, referer)).getJSONObject("data")
        val token = data.optString("token")
        val hosts = data.optJSONArray("host_list")?.objects().orEmpty().mapNotNull { host ->
            val name = host.optString("host")
            val port = host.optInt("wss_port", 443)
            if (name.isBlank() || port !in 1..65535) null else "wss://$name:$port/sub"
        }.distinct()
        if (token.isBlank() || hosts.isEmpty()) throw BiliApiException("直播弹幕连接信息不完整")
        return LiveDanmakuConnection(actualRoomId, token, hosts,
            cookieValue(session, "DedeUserID")?.toLongOrNull() ?: 0L,
            cookieValue(session, "buvid3").orEmpty(), session)
    }

    internal suspend fun signedWbiQuery(
        parameters: Map<String, String>,
        cookie: String = "",
    ): String {
        val now = System.currentTimeMillis()
        val mixinKey = wbiKeyOverride
            ?: cachedWbiKey?.takeIf { now - cachedWbiKeyAtMs in 0L until WBI_KEY_TTL_MS }
            ?: wbiKeyMutex.withLock {
                val lockedNow = System.currentTimeMillis()
                cachedWbiKey?.takeIf { lockedNow - cachedWbiKeyAtMs in 0L until WBI_KEY_TTL_MS }
                    ?: fetchWbiKey(cookie).also {
                        cachedWbiKey = it
                        cachedWbiKeyAtMs = System.currentTimeMillis()
                    }
            }
        val values = parameters.toMutableMap()
        values["wts"] = (System.currentTimeMillis() / 1000).toString()
        val query = values.toSortedMap().entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value.filterNot { it in "!'()*" })}"
        }
        return "$query&w_rid=${md5(query + mixinKey)}"
    }

    internal fun signedAppQuery(parameters: Map<String, String>): String {
        val values = parameters.toMutableMap().apply {
            put("appkey", APP_KEY)
            put("build", APP_BUILD)
            put("mobi_app", "android")
            put("platform", "android")
            put("ts", (System.currentTimeMillis() / 1000).toString())
        }
        val query = values.toSortedMap().entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }
        return "$query&sign=${md5(query + APP_SIGNING_SECRET)}"
    }

    private suspend fun fetchWbiKey(cookie: String = ""): String {
        val root = getJson("$API_BASE/x/web-interface/nav", cookie = cookie)
        return wbiMixinKey(root)
    }

    // Detail enrichment, missing-cid fallback and standalone part lookup must all use the
    // same visitor session as search; an empty account cookie is not a visitor session.
    internal suspend fun archiveView(bvid: String, cookie: String): JSONObject =
        withPublicSession(cookie) { sessionCookie -> archiveViewRequest(bvid, sessionCookie) }

    // B站 answers the unsigned /x/web-interface/view with HTTP 412 "request was banned" for
    // visitor sessions, while the WBI-signed variant of the same payload keeps working, so detail
    // requests are signed exactly like search. The unsigned endpoint stays as a fallback, and a
    // rejected signature is retried once with a fresh key because WBI keys rotate every day.
    private suspend fun archiveViewRequest(bvid: String, cookie: String): JSONObject {
        var signed = signedArchiveView(bvid, cookie)
        val firstFailure = signed.exceptionOrNull()
        if (firstFailure != null && !firstFailure.isGuestRiskControl()) {
            cachedWbiKey = null
            signed = signedArchiveView(bvid, cookie)
        }
        signed.getOrNull()?.let { return it }
        val signedError = signed.exceptionOrNull()
        return try {
            checked(getJson("$API_BASE/x/web-interface/view?bvid=${encode(bvid)}", cookie = cookie))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            // The signed attempt's failure is the meaningful one: it carries the risk-control
            // status that the visitor-session renewal in [withPublicSession] reacts to.
            throw signedError ?: BiliApiException("无法取得视频详情，请稍后重试")
        }
    }

    private suspend fun signedArchiveView(bvid: String, cookie: String): Result<JSONObject> =
        try {
            val query = signedWbiQuery(mapOf("bvid" to bvid), cookie)
            Result.success(checked(getJson("$API_BASE/x/web-interface/wbi/view?$query", cookie = cookie)))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            Result.failure(error)
        }

    private suspend fun <T> withPublicSession(
        cookie: String,
        request: suspend (String) -> T,
    ): T {
        if (cookie.isNotBlank()) return request(cookie)
        return runCatching { request(guestCookie()) }
            .recoverCatching { error ->
                if (!error.isGuestRiskControl()) throw error
                request(guestCookie(forceRefresh = true))
            }
            .getOrThrow()
    }

    internal fun wbiMixinKey(root: JSONObject): String {
        val wbi = root.optJSONObject("data")?.optJSONObject("wbi_img")
            ?: throw BiliApiException("无法取得搜索签名密钥")
        val imgKey = wbi.optString("img_url").substringAfterLast('/').substringBefore('.')
        val subKey = wbi.optString("sub_url").substringAfterLast('/').substringBefore('.')
        val raw = imgKey + subKey
        if (raw.length < 64) throw BiliApiException("搜索签名密钥格式异常")
        return mixinKeyEncTab.map { raw[it] }.joinToString("").take(32)
    }

    internal suspend fun getJson(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
    ): JSONObject = JSONObject(getJsonText(url, cookie, referer, userAgent))

    private suspend fun getJsonText(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
    ): String = requestRaw(url, cookie, referer, userAgent).body

    private suspend fun getJsonTextWithTimeoutRetry(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
        operation: String,
    ): String = try {
        getJsonText(url, cookie, referer, userAgent)
    } catch (error: InterruptedIOException) {
        DiagnosticLogger.warning(
            category = "network",
            name = "json_timeout_retry",
            fields = mapOf(
                "operation" to operation,
                "host" to runCatching { URI(url).host.orEmpty() }.getOrDefault(""),
            ),
        )
        // Do not let a stalled HTTP/2 connection poison the retry.
        BiliHttpClient.evictAllConnections()
        getJsonText(url, cookie, referer, userAgent)
    }

    private suspend fun getBytes(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
    ): ByteArray = withContext(Dispatchers.IO) {
        val headers = requestHeaders(
            userAgent = userAgent,
            referer = referer,
            accept = "application/octet-stream, */*",
            cookie = cookie,
            origin = WEB_REFERER.removeSuffix("/"),
        )
        val response = BiliHttpClient.getBytesCancellable(url, headers)
        checkedDanmakuResponse(response.status, response.body, response.contentType)
    }

    private suspend fun request(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
    ): HttpResult {
        val response = requestRaw(url, cookie, referer, userAgent)
        val parseStart = System.nanoTime()
        val json = JSONObject(response.body)
        DiagnosticLogger.event("api", "json_parse", mapOf("chars" to response.body.length,
            "elapsedMs" to (System.nanoTime() - parseStart) / 1_000_000))
        return HttpResult(json, response.cookies)
    }

    private suspend fun requestRaw(
        url: String,
        cookie: String = "",
        referer: String = WEB_REFERER,
        userAgent: String = USER_AGENT,
    ): RawHttpResult =
        withContext(Dispatchers.IO) {
            if (apiNetworkGate.isBlocked()) throw apiNetworkGate.blockedException()
            val requestUrl = resolveRequestUrl(url)
            val headers = requestHeaders(
                userAgent = userAgent,
                referer = referer,
                accept = "application/json, text/plain, */*",
                cookie = cookie,
            )
            val response = try {
                BiliHttpClient.getCancellable(
                    url = requestUrl,
                    headers = headers,
                    callTimeoutMillis = JSON_CALL_TIMEOUT_MS,
                )
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (error is UnknownHostException || error.cause is UnknownHostException) {
                    apiNetworkGate.recordDnsFailure()
                }
                throw error
            }
            apiNetworkGate.clear()
            if (response.status !in 200..299) {
                throw BiliApiException("B站接口请求失败（HTTP ${response.status}）")
            }
            RawHttpResult(response.body, response.cookies)
        }

    /**
     * Test seam: when [apiBaseOverride] is set, API-base requests are redirected to that base
     * (e.g. a local MockWebServer) so unit tests can assert endpoint usage — archive resolve must
     * issue exactly one signed detail request. Production code never sets this; a null
     * override leaves every request on the real Bilibili base.
     */
    internal var apiBaseOverride: String? = null

    /** Test seam for deterministic visitor-session renewal without external network access. */
    internal var guestCookieProviderOverride: (suspend (Boolean) -> String)? = null

    /**
     * Test seam: pins the WBI signing key so signed requests (search, archive detail) need no
     * navigation round trip. Production code never sets this and signs with the cached or freshly
     * fetched key instead.
     */
    internal var wbiKeyOverride: String? = null

    private fun resolveRequestUrl(url: String): String {
        val base = apiBaseOverride ?: return url
        return if (url.startsWith(API_BASE)) base + url.removePrefix(API_BASE) else url
    }

    private suspend fun requestGuestCookies(): String = withContext(Dispatchers.IO) {
        if (apiNetworkGate.isBlocked()) throw apiNetworkGate.blockedException()
        val headers = requestHeaders(
            userAgent = USER_AGENT,
            referer = WEB_REFERER,
            accept = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            cookie = "",
        )
        val primaryError = try {
            val response = BiliHttpClient.getCancellable(
                url = WEB_REFERER,
                headers = headers,
                callTimeoutMillis = 5_000L,
            )
            apiNetworkGate.clear()
            if (response.status in 200..399 && response.cookies.isNotBlank()) {
                return@withContext response.cookies
            }
            BiliApiException(
                if (response.status !in 200..399) {
                    "无法建立 B 站游客会话（HTTP ${response.status}）"
                } else {
                    "B 站未返回游客会话标识"
                },
            )
        } catch (error: IOException) {
            currentCoroutineContext().ensureActive()
            if (error is UnknownHostException || error.cause is UnknownHostException) {
                apiNetworkGate.recordDnsFailure()
                throw error
            }
            error
        }
        try {
            val spiCookies = requestGuestCookiesFromSpi()
            if (spiCookies.isNotBlank()) {
                DiagnosticLogger.event(
                    category = "network",
                    name = "guest_session_spi_fallback",
                    fields = mapOf("primaryError" to primaryError.javaClass.simpleName),
                )
                return@withContext spiCookies
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Fall through to report the primary guest-session failure.
        }
        throw primaryError
    }

    private suspend fun requestGuestCookiesFromSpi(): String {
        val response = requestRaw("$API_BASE/x/frontend/finger/spi")
        val data = JSONObject(response.body).optJSONObject("data")
        val b3 = data?.optString("b_3").orEmpty().trim()
        val b4 = data?.optString("b_4").orEmpty().trim()
        val spiCookies = buildList {
            if (b3.isNotBlank()) add("buvid3=$b3")
            if (b4.isNotBlank()) add("buvid4=$b4")
        }.joinToString("; ")
        return mergeCookies(response.cookies, spiCookies)
    }

    private suspend fun postForm(
        url: String,
        parameters: Map<String, String>,
        cookie: String,
        referer: String = WEB_REFERER,
    ): JSONObject = withContext(Dispatchers.IO) {
        val body = okhttp3.FormBody.Builder().apply {
            parameters.forEach { (key, value) -> add(key, value) }
        }.build()
        val request = okhttp3.Request.Builder().url(resolveRequestUrl(url)).post(body).apply {
            requestHeaders(USER_AGENT, referer, "application/json, text/plain, */*", cookie)
                .forEach { (name, value) -> header(name, value) }
            header("Origin", "https://www.bilibili.com")
        }.build()
        val response = BiliHttpClient.requestCancellable(request, JSON_CALL_TIMEOUT_MS)
        if (response.status !in 200..299) throw BiliApiException("B 站接口请求失败（HTTP ${response.status}）")
        JSONObject(response.body)
    }

    private fun requestHeaders(
        userAgent: String,
        referer: String,
        accept: String,
        cookie: String,
        origin: String? = null,
    ): Map<String, String> = buildMap {
        put("User-Agent", userAgent)
        put("Referer", referer)
        origin?.let { put("Origin", it) }
        put("Accept", accept)
        put("Accept-Language", "zh-CN,zh;q=0.9")
        if (cookie.isNotBlank()) put("Cookie", cookie)
    }

    internal fun checked(root: JSONObject): JSONObject {
        val code = root.optInt("code", 0)
        val data = root.optJSONObject("data") ?: root.optJSONObject("result")
        DiagnosticLogger.event("api", "business_result", buildMap {
            put("businessCode", code)
            if (data != null) {
                for (key in listOf("result", "list", "items", "archives", "medias", "rooms"))
                    data.optJSONArray(key)?.let { put("${key}Count", it.length()) }
                for (key in listOf("has_more", "hasMore", "page", "numPages", "total", "ps", "pn"))
                    if (data.has(key) && (data.opt(key) is Number || data.opt(key) is Boolean)) put(key, data.opt(key))
            }
        })
        if (code != 0) {
            val message = root.optString("message", root.optString("msg", "接口错误"))
            throw BiliApiException("$message（$code）")
        }
        return root
    }

    internal fun mergeCookies(existing: String, incoming: String): String = linkedMapOf<String, String>()
        .apply {
            sequenceOf(existing, incoming).forEach { source ->
                source.split(';').forEach { pair ->
                    val normalized = pair.trim()
                    val separator = normalized.indexOf('=')
                    if (separator > 0) {
                        put(normalized.substring(0, separator), normalized.substring(separator + 1))
                    }
                }
            }
        }
        .entries
        .joinToString("; ") { (name, value) -> "$name=$value" }

    private fun requireActionSession(video: VideoItem, cookie: String) {
        if (cookie.isBlank()) throw BiliApiException("请先登录 B 站账号")
        if (video.aid <= 0) throw BiliApiException("当前视频暂不支持此操作")
        csrfToken(cookie)
    }

    private suspend fun actionSession(
        video: VideoItem,
        cookie: String,
        forceRefresh: Boolean = false,
    ): ActionSession {
        requireActionSession(video, cookie)
        return ActionSession(
            cookie = mergeCookies(
                existing = guestCookie(forceRefresh = forceRefresh),
                incoming = normalizeCookieForRequest(cookie),
            ),
            referer = playbackReferer(video),
        )
    }

    private suspend fun <T> withActionSession(
        video: VideoItem,
        cookie: String,
        operation: String,
        request: suspend (ActionSession) -> T,
    ): T {
        val primarySession = actionSession(video, cookie)
        return runCatching { request(primarySession) }
            .recoverCatching { error ->
                if (!error.isActionRiskControl()) throw error
                DiagnosticLogger.event(
                    category = "network",
                    name = "action_session_retry",
                    fields = mapOf(
                        "operation" to operation,
                        "videoId" to video.id,
                        "reason" to error.message.orEmpty(),
                    ),
                )
                request(actionSession(video, cookie, forceRefresh = true))
            }
            .getOrThrow()
    }

    private fun csrfToken(cookie: String): String = cookieValue(cookie, "bili_jct")
        ?: throw BiliApiException("登录状态缺少安全令牌，请重新登录")

    private fun cookieValue(cookie: String, name: String): String? = cookie
        .split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }

    internal fun cookiesFromCallbackUrl(url: String): String {
        if (url.isBlank()) return ""
        val query = runCatching { URI(url).rawQuery }.getOrNull().orEmpty()
        return query.split('&')
            .mapNotNull { pair ->
                val index = pair.indexOf('=')
                if (index <= 0) return@mapNotNull null
                val key = pair.substring(0, index)
                // Cookie values in the QR callback are already encoded for use in an HTTP Cookie
                // header. In particular, decoding SESSDATA changes the session token and can make
                // PGC entitlement checks fall back to a six-minute preview even though nav still
                // reports the account as logged in and VIP.
                val value = pair.substring(index + 1)
                if (key in setOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid")) {
                    val cookieValue = if (key == "SESSDATA") value.replace(",", "%2C") else value
                    "$key=$cookieValue"
                } else {
                    null
                }
            }
            .joinToString("; ")
    }

    private const val JSON_CALL_TIMEOUT_MS = 8_000L

    internal fun parseDuration(value: Any?): String = when (value) {
        is Number -> formatDuration(value.toLong())
        is String -> {
            val text = value.trim()
            text.toLongOrNull()?.let { return formatDuration(it) }
            val parts = text.split(':').map(String::toLongOrNull)
            val seconds = when {
                parts.size == 2 && parts.all { it != null } && parts[1]!! in 0..59 ->
                    parts[0]!! * 60L + parts[1]!!
                parts.size == 3 && parts.all { it != null } &&
                    parts[1]!! in 0..59 && parts[2]!! in 0..59 ->
                    parts[0]!! * 3_600L + parts[1]!! * 60L + parts[2]!!
                else -> null
            }
            seconds?.let(::formatDuration) ?: text.ifBlank { "--:--" }
        }
        else -> "--:--"
    }

    internal fun cleanText(value: String): String = value
        .replace(Regex("<[^>]+>"), "")
        .decodeNumericHtmlEntities()
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .trim()

    private data class HttpResult(
        val json: JSONObject,
        val cookies: String,
    )

    private data class RawHttpResult(
        val body: String,
        val cookies: String,
    )

    internal data class CreatorAppCursorKey(
        val mid: Long,
        val order: String,
        val keyword: String,
        val page: Int,
    )

    data class PlaybackResume(
        val cid: Long,
        val positionSeconds: Long,
    )
}

class BiliApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Successful response whose subtitle content cannot be used. Network errors remain retryable. */
class SubtitleContentException(message: String) : Exception(message)
