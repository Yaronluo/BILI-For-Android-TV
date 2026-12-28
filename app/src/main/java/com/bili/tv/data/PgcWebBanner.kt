package com.bili.tv.data

import com.bili.tv.model.VideoItem
import org.json.JSONObject
import java.net.URI
import kotlin.random.Random

internal enum class PgcBannerCategory(
    val page: String,
    val label: String,
    val seasonType: Int,
    val count: Int,
    val version: Int,
    val experimentQuery: String = "",
) {
    ANIME("anime", "番剧", 1, 4, 3, PGC_CHANNEL_BANNER_EXPERIMENT),
    GUOCHUANG("guochuang", "国创", 4, 4, 3, PGC_CHANNEL_BANNER_EXPERIMENT),
    MOVIE("movie", "电影", 2, 2, 2),
    TV("tv", "电视剧", 5, 2, 2),
    VARIETY("variety", "综艺", 7, 2, 2),
    DOCUMENTARY("documentary", "纪录片", 3, 2, 2),
}

/** The website gates the channel-page banner layout behind this experiment flag. */
private const val PGC_CHANNEL_BANNER_EXPERIMENT =
    "abtest_key=ogv_channel_page_26_9&abtest_result=1"

internal data class PgcWebBanner(
    val category: PgcBannerCategory,
    val imageUrl: String,
    val video: VideoItem,
)

/** Only official work links are accepted. Campaigns, collections and UGC need other routes. */
internal fun parsePgcWebBanners(root: JSONObject, category: PgcBannerCategory): List<PgcWebBanner> {
    require(root.optInt("code", -1) == 0) { "${category.label}横幅加载失败" }
    val modules = root.optJSONObject("data")?.optJSONArray("modules")
        ?: error("${category.label}横幅数据缺失")
    val banners = buildList {
        for (i in 0 until modules.length()) {
            val module = modules.optJSONObject(i) ?: continue
            if (!module.optString("style").startsWith("web_banner")) continue
            val items = module.optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                fun https(value: String): String = when {
                    value.startsWith("//") -> "https:$value"
                    value.startsWith("http://") -> "https://" + value.removePrefix("http://")
                    else -> value
                }
                val link = runCatching { URI(https(item.optString("link"))) }.getOrNull() ?: continue
                if (link.scheme != "https" || link.host != "www.bilibili.com") continue
                val match = Regex("^/bangumi/play/(ss|ep)([0-9]+)/?$").matchEntire(link.path) ?: continue
                val targetId = match.groupValues[2].toLongOrNull()?.takeIf { it > 0 } ?: continue
                val seasonId = if (match.groupValues[1] == "ss") targetId else item.optLong("season_id")
                val epId = if (match.groupValues[1] == "ep") targetId else 0L
                val image = https(item.optString("big_cover").ifBlank { item.optString("cover") })
                val imageUri = runCatching { URI(image) }.getOrNull() ?: continue
                if (imageUri.scheme != "https" || !imageUri.host.orEmpty().endsWith(".hdslb.com")) continue
                val title = item.optString("title").trim().takeIf { it.isNotBlank() } ?: continue
                add(PgcWebBanner(category, image, VideoItem(
                    id = if (seasonId > 0) "ss$seasonId" else "ep$epId",
                    title = title,
                    subtitle = item.optString("play_title"),
                    description = item.optString("evaluate"),
                    duration = "", category = category.label, views = "",
                    accentStart = 0xFF182133, accentEnd = 0xFF10141E, videoUrl = "",
                    epId = epId, seasonId = seasonId, seasonType = category.seasonType, isPgc = true,
                    rating = item.optString("rating"),
                )))
            }
        }
    }
    return banners.distinctBy { it.video.id }
}

/** Sample within each category first, then interleave without inventing missing entries. */
internal fun selectPgcWebBanners(groups: List<List<PgcWebBanner>>, random: Random = Random.Default): List<PgcWebBanner> {
    val selected = groups.map { group -> group.distinctBy { it.video.id }.shuffled(random)
        .take(group.firstOrNull()?.category?.count ?: 0) }
    val seen = mutableSetOf<String>()
    return buildList {
        repeat(selected.maxOfOrNull { it.size } ?: 0) { index ->
            selected.forEach { group -> group.getOrNull(index)?.let { if (seen.add(it.video.id)) add(it) } }
        }
    }
}
