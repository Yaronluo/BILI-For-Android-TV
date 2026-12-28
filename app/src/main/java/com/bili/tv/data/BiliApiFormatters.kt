package com.bili.tv.data

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal fun absoluteBiliUrl(url: String): String = when {
    url.isBlank() -> ""
    url.startsWith("//") -> "https:$url"
    url.startsWith("/") -> "https://www.bilibili.com$url"
    else -> url.replace("http://", "https://")
}

internal fun accentColors(seed: String): Pair<Long, Long> {
    val palettes = arrayOf(
        0xFF4F46E5 to 0xFFEC4899,
        0xFF0F766E to 0xFF22C55E,
        0xFFB45309 to 0xFFEF4444,
        0xFF0369A1 to 0xFF06B6D4,
        0xFF4338CA to 0xFF8B5CF6,
        0xFFBE123C to 0xFFF97316,
    )
    val index = ((seed.hashCode().toLong() and 0x7fffffff) % palettes.size).toInt()
    return palettes[index]
}

internal fun String.decodeNumericHtmlEntities(): String = replace(BiliApiClient.numericHtmlEntity) { match ->
    val raw = match.groupValues[1]
    val codePoint = if (raw.startsWith('x', ignoreCase = true)) {
        raw.drop(1).toIntOrNull(16)
    } else {
        raw.toIntOrNull()
    }
    codePoint?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: match.value
}

internal fun defaultPgcIndexOrder(seasonType: Int): String = when (seasonType) {
    1, 4 -> "3"
    else -> "2"
}

internal fun defaultPgcIndexType(seasonType: Int): Int = when (seasonType) {
    1, 4 -> 1
    else -> 2
}

internal fun encode(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

internal fun firstNonBlank(vararg values: String?): String = values
    .firstOrNull { !it.isNullOrBlank() }
    .orEmpty()

internal fun formatCount(count: Long): String = when {
    count >= 100_000_000 -> "%.1f亿".format(count / 100_000_000.0)
    count >= 10_000 -> "%.1f万".format(count / 10_000.0)
    count > 0 -> count.toString()
    else -> "0"
}

internal fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "--:--"
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val remaining = seconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, remaining)
    } else {
        "%02d:%02d".format(minutes, remaining)
    }
}

internal fun formatMonthDayWithYear(timestampSeconds: Long): String {
    val timestampMillis = timestampSeconds * 1000
    val calendar = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    val nowYear = Calendar.getInstance().get(Calendar.YEAR)
    val pattern = if (calendar.get(Calendar.YEAR) == nowYear) {
        "MM-dd"
    } else {
        "yyyy-MM-dd"
    }
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(timestampMillis))
}

internal fun formatSearchReleaseDate(seconds: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(seconds * 1000))

internal fun formatUnixTime(seconds: Long): String {
    val elapsed = (System.currentTimeMillis() / 1000 - seconds).coerceAtLeast(0)
    return when {
        elapsed < 60 -> "刚刚"
        elapsed < 3_600 -> "${elapsed / 60}分钟前"
        elapsed < 86_400 -> "${elapsed / 3_600}小时前"
        elapsed < 604_800 -> "${elapsed / 86_400}天前"
        else -> formatMonthDayWithYear(seconds)
    }
}

internal fun formatViews(views: Long): String = when {
    views >= 100_000_000 -> "%.1f亿播放".format(views / 100_000_000.0)
    views >= 10_000 -> "%.1f万播放".format(views / 10_000.0)
    views > 0 -> "${views}播放"
    else -> "B站视频"
}

internal fun JSONArray.intValues(): List<Int> =
    (0 until length()).mapNotNull { index -> optInt(index).takeIf { it > 0 } }

internal fun Throwable.isActionRiskControl(): Boolean = message.orEmpty().let { text ->
    isGuestRiskControl() ||
        text.contains("-403") ||
        text.contains("账号异常")
}

internal fun Throwable.isGuestRiskControl(): Boolean = message.orEmpty().let { text ->
    text.contains("风控") ||
        text.contains("-101") ||
        text.contains("-352") ||
        text.contains("-412") ||
        text.contains("HTTP 412")
}

internal fun jsonFlag(value: JSONObject, key: String): Boolean =
    value.optBoolean(key, false) || value.optInt(key, 0) == 1

internal fun liveQualityLabel(quality: Int): String = when {
    quality >= 10_000 -> "原画"
    quality >= 400 -> "蓝光"
    quality >= 250 -> "超清"
    quality >= 150 -> "高清"
    else -> "流畅"
}

internal fun String.matchesSearchName(keyword: String): Boolean {
    val candidate = lowercase(Locale.CHINA).replace(Regex("\\s+"), "")
    val target = keyword.lowercase(Locale.CHINA).replace(Regex("\\s+"), "")
    return candidate.contains(target) || target.contains(candidate)
}

internal fun md5(value: String): String = MessageDigest.getInstance("MD5")
    .digest(value.toByteArray(StandardCharsets.UTF_8))
    .joinToString("") { "%02x".format(it) }

internal fun normalizeBadge(value: String): String {
    val badge = BiliApiClient.cleanText(value)
    return when {
        badge == "会员" -> "大会员"
        badge == "独家" -> "独播"
        badge == "限时免费" -> "限免"
        badge == "会员特价" -> "大特价"
        badge.contains("大会员") -> "大会员"
        else -> badge
    }
}

internal fun normalizeBvid(value: String): String =
    value.trim().takeIf { it.length >= 2 && it.startsWith("BV", ignoreCase = true) }
        ?.let { "BV${it.substring(2)}" }
        .orEmpty()

internal fun JSONArray.objects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

/**
 * Bilibili occasionally returns a stale `has_more` flag. A known total is an independent
 * lower-bound signal, so either signal may keep pagination open; only two end signals stop it.
 */
internal fun pageHasMore(
    responsePage: Int,
    responsePageSize: Int,
    total: Int = 0,
    totalPages: Int = 0,
    reportedHasMore: Boolean? = null,
    itemCount: Int,
): Boolean {
    val countHasMore = when {
        totalPages > 0 -> responsePage < totalPages
        total > 0 -> responsePage * responsePageSize < total
        else -> null
    }
    return when {
        reportedHasMore == true || countHasMore == true -> true
        reportedHasMore != null || countHasMore != null -> false
        else -> itemCount >= responsePageSize
    }
}

internal fun pgcModuleSeasonType(moduleTitle: String, isBangumi: Boolean): Int = when {
    moduleTitle.contains("国创") -> 4
    moduleTitle.contains("电影") -> 2
    moduleTitle.contains("电视剧") -> 5
    moduleTitle.contains("纪录片") -> 3
    moduleTitle.contains("综艺") -> 7
    isBangumi -> 1
    else -> 0
}

internal fun JSONObject.requiredArray(key: String, operation: String): JSONArray =
    optJSONArray(key)
        ?: throw BiliApiException("${operation}接口返回数据异常，请稍后重试")

internal fun JSONObject.requiredObject(key: String, operation: String): JSONObject =
    optJSONObject(key)
        ?: throw BiliApiException("${operation}接口返回数据异常，请稍后重试")

internal fun seasonTypeName(type: Int): String = when (type) {
    1 -> "番剧"
    2 -> "电影"
    3 -> "纪录片"
    4 -> "国创"
    5 -> "电视剧"
    7 -> "综艺"
    else -> "影视"
}

internal fun secureUrl(url: String): String = when {
    url.startsWith("//") -> "https:$url"
    url.startsWith("http://") -> "https://${url.removePrefix("http://")}"
    else -> url
}

internal fun JSONArray.strings(): List<String> =
    (0 until length()).mapNotNull { index -> optString(index).takeIf(String::isNotBlank) }

internal fun Throwable.userMessage(operation: String): String =
    message?.takeIf(String::isNotBlank)
        ?: "${operation}暂时不可用，请稍后重试"
