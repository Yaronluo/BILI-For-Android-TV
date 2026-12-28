package com.bili.tv.data

import androidx.core.content.edit

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class AppUpdateInfo(
    val versionName: String,
    val title: String,
    val notes: String,
    val releaseUrl: String,
    val downloadUrl: String,
    val installUrl: String = downloadUrl,
)

sealed interface AppUpdateCheckResult {
    data class Available(val update: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data object NoPublishedRelease : AppUpdateCheckResult
    /** Beta builds use a separate release channel and must never consume formal APKs. */
    data object ChannelUnavailable : AppUpdateCheckResult
}

object AppUpdateChecker {
    private const val RELEASES_API =
        "https://api.github.com/repos/Yaronluo/BILI-For-Android-TV/releases?per_page=20"
    private const val PROJECT_URL = "https://github.com/Yaronluo/BILI-For-Android-TV"

    suspend fun check(currentVersion: String): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        if (!supportsFormalReleaseUpdates(currentVersion)) {
            return@withContext AppUpdateCheckResult.ChannelUnavailable
        }
        val requestUrl = "$RELEASES_API&_=${System.currentTimeMillis()}"
        val response = BiliHttpClient.getCancellable(
            url = requestUrl,
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "Accept-Language" to "zh-CN,zh;q=0.9",
                "User-Agent" to "BILI-For-Android-TV/$currentVersion",
                "X-GitHub-Api-Version" to "2022-11-28",
                "Cache-Control" to "no-cache, no-store",
                "Pragma" to "no-cache",
            ),
            callTimeoutMillis = 12_000L,
        )
        val status = response.status
        if (status == 404) {
            return@withContext AppUpdateCheckResult.NoPublishedRelease
        }
        if (status !in 200..299) {
            val apiMessage = runCatching { JSONObject(response.body).optString("message") }.getOrNull().orEmpty()
            val message = when {
                status == 403 && apiMessage.contains("rate limit", ignoreCase = true) ->
                    "GitHub 检查次数暂时受限，请稍后重试"
                apiMessage.isNotBlank() -> "检查更新失败（HTTP $status：$apiMessage）"
                else -> "检查更新失败（HTTP $status）"
            }
            throw AppUpdateException(message)
        }
        when (val payload = JSONTokener(response.body).nextValue()) {
            is JSONArray -> parseReleases(payload, currentVersion)
            is JSONObject -> parseRelease(payload, currentVersion)
            else -> throw AppUpdateException("线上版本信息格式不正确")
        }
    }

    internal fun parseReleases(root: JSONArray, currentVersion: String): AppUpdateCheckResult {
        if (!supportsFormalReleaseUpdates(currentVersion)) {
            return AppUpdateCheckResult.ChannelUnavailable
        }
        var latestRelease: JSONObject? = null
        var latestVersion = ""
        for (index in 0 until root.length()) {
            val release = root.optJSONObject(index) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val version = normalizeVersion(
                release.optString("tag_name").ifBlank { release.optString("name") },
            )
            if (version.isBlank()) continue
            if (latestRelease == null || isNewerVersion(version, latestVersion)) {
                latestRelease = release
                latestVersion = version
            }
        }
        return latestRelease?.let { parseRelease(it, currentVersion) }
            ?: AppUpdateCheckResult.NoPublishedRelease
    }

    internal fun parseRelease(root: JSONObject, currentVersion: String): AppUpdateCheckResult {
        if (!supportsFormalReleaseUpdates(currentVersion)) {
            return AppUpdateCheckResult.ChannelUnavailable
        }
        if (root.optBoolean("draft") || root.optBoolean("prerelease")) {
            return AppUpdateCheckResult.UpToDate
        }
        val versionName = normalizeVersion(
            root.optString("tag_name").ifBlank { root.optString("name") },
        )
        if (versionName.isBlank()) throw AppUpdateException("线上版本信息格式不正确")
        if (!isNewerVersion(versionName, currentVersion)) return AppUpdateCheckResult.UpToDate

        val releaseUrl = root.optString("html_url").ifBlank { PROJECT_URL }
        val assets = root.optJSONArray("assets")
        val apkAsset = (0 until (assets?.length() ?: 0))
            .mapNotNull { assets?.optJSONObject(it) }
            .firstOrNull { asset -> asset.optString("name").endsWith(".apk", ignoreCase = true) }
        val apkDownloadUrl = apkAsset?.optString("browser_download_url").orEmpty()
        val apkInstallUrl = apkAsset?.optString("url").orEmpty()
        return AppUpdateCheckResult.Available(
            AppUpdateInfo(
                versionName = versionName,
                title = root.optString("name").ifBlank { "BILI $versionName" },
                notes = cleanReleaseNotes(root.optString("body")),
                releaseUrl = releaseUrl,
                downloadUrl = apkDownloadUrl.ifBlank { releaseUrl },
                installUrl = apkInstallUrl.ifBlank { apkDownloadUrl }.ifBlank { releaseUrl },
            ),
        )
    }

    internal fun isNewerVersion(latestVersion: String, currentVersion: String): Boolean {
        val latest = numericVersionParts(latestVersion)
        val current = numericVersionParts(currentVersion)
        if (latest.isEmpty() || current.isEmpty()) return false
        val size = maxOf(latest.size, current.size)
        repeat(size) { index ->
            val latestPart = latest.getOrElse(index) { 0L }
            val currentPart = current.getOrElse(index) { 0L }
            if (latestPart != currentPart) return latestPart > currentPart
        }
        val latestIsPrerelease = normalizeVersion(latestVersion).contains('-')
        val currentIsPrerelease = normalizeVersion(currentVersion).contains('-')
        return currentIsPrerelease && !latestIsPrerelease
    }

    /** Formal GitHub releases are only valid for the formal application package. */
    internal fun supportsFormalReleaseUpdates(currentVersion: String): Boolean =
        !normalizeVersion(currentVersion).contains('-')

    private fun numericVersionParts(version: String): List<Long> = Regex("\\d+")
        .findAll(normalizeVersion(version).substringBefore('-'))
        .mapNotNull { it.value.toLongOrNull() }
        .toList()

    private fun normalizeVersion(version: String): String {
        val trimmed = version.trim()
        return VERSION_PATTERN.find(trimmed)?.groupValues?.getOrNull(1)
            ?.trim()
            .orEmpty()
            .ifBlank {
                trimmed.removePrefix("v").removePrefix("V").trim()
            }
    }

    private fun cleanReleaseNotes(notes: String): String = notes.lineSequence()
        .map(String::trim)
        .map { line -> line.replace(Regex("^#{1,6}\\s*"), "") }
        .joinToString("\n")
        .trim()
        .take(2_000)

    private val VERSION_PATTERN = Regex(
        pattern = "(?i)(?:^|[^\\d])v?(\\d+(?:\\.\\d+)+(?:-[0-9a-z.-]+)?)",
    )
}

class AppUpdateStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun shouldCheckAutomatically(now: Long = System.currentTimeMillis()): Boolean {
        val lastCheck = preferences.getLong(LAST_CHECK_KEY, 0L)
        return lastCheck <= 0L || now < lastCheck || now - lastCheck >= AUTO_CHECK_INTERVAL_MS
    }

    fun cachedAvailable(currentVersion: String): AppUpdateInfo? {
        if (!AppUpdateChecker.supportsFormalReleaseUpdates(currentVersion)) return null
        val versionName = preferences.getString(VERSION_KEY, "").orEmpty()
        if (!AppUpdateChecker.isNewerVersion(versionName, currentVersion)) return null
        val releaseUrl = preferences.getString(RELEASE_URL_KEY, "").orEmpty()
        if (releaseUrl.isBlank()) return null
        return AppUpdateInfo(
            versionName = versionName,
            title = preferences.getString(TITLE_KEY, "").orEmpty().ifBlank { "BILI $versionName" },
            notes = preferences.getString(NOTES_KEY, "").orEmpty(),
            releaseUrl = releaseUrl,
            downloadUrl = preferences.getString(DOWNLOAD_URL_KEY, "").orEmpty().ifBlank { releaseUrl },
            installUrl = preferences.getString(INSTALL_URL_KEY, "").orEmpty()
                .ifBlank { preferences.getString(DOWNLOAD_URL_KEY, "").orEmpty() }
                .ifBlank { releaseUrl },
        )
    }

    fun record(result: AppUpdateCheckResult, checkedAt: Long = System.currentTimeMillis()) {
        preferences.edit {
            putLong(LAST_CHECK_KEY, checkedAt)
            when (result) {
                is AppUpdateCheckResult.Available -> {
                    putString(VERSION_KEY, result.update.versionName)
                    putString(TITLE_KEY, result.update.title)
                    putString(NOTES_KEY, result.update.notes)
                    putString(RELEASE_URL_KEY, result.update.releaseUrl)
                    putString(DOWNLOAD_URL_KEY, result.update.downloadUrl)
                    putString(INSTALL_URL_KEY, result.update.installUrl)
                }
                AppUpdateCheckResult.NoPublishedRelease,
                AppUpdateCheckResult.UpToDate,
                AppUpdateCheckResult.ChannelUnavailable -> {
                    remove(VERSION_KEY)
                    remove(TITLE_KEY)
                    remove(NOTES_KEY)
                    remove(RELEASE_URL_KEY)
                    remove(DOWNLOAD_URL_KEY)
                    remove(INSTALL_URL_KEY)
                }
            }
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "bili_update_check"
        const val LAST_CHECK_KEY = "last_check"
        const val VERSION_KEY = "latest_version"
        const val TITLE_KEY = "latest_title"
        const val NOTES_KEY = "latest_notes"
        const val RELEASE_URL_KEY = "latest_release_url"
        const val DOWNLOAD_URL_KEY = "latest_download_url"
        const val INSTALL_URL_KEY = "latest_install_url"
        const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1_000L
    }
}

class AppUpdateException(message: String) : Exception(message)
