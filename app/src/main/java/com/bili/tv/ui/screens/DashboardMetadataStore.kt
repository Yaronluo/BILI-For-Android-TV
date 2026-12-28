package com.bili.tv.ui.screens

import android.content.Context
import com.bili.tv.model.VideoItem
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val DASHBOARD_METADATA_TTL_MS = 24 * 60 * 60_000L

/** A whitelist of public season fields: never persist sessions, playback URLs or account progress. */
internal fun dashboardPublicMetadata(v: VideoItem) = VideoItem(
    id = "ss${v.seasonId}", title = v.title, subtitle = v.subtitle, description = v.description.take(4000),
    duration = "", category = v.category, views = v.views, accentStart = v.accentStart,
    accentEnd = v.accentEnd, videoUrl = "", coverUrl = v.coverUrl,
    landscapeCoverUrl = v.landscapeCoverUrl, seasonLandscapeCoverUrl = v.seasonLandscapeCoverUrl,
    seasonId = v.seasonId, seasonType = v.seasonType, isPgc = true,
    officialSubtitle = v.officialSubtitle, requiresVip = v.requiresVip, publishedText = v.publishedText,
    publishedAt = v.publishedAt, badge = v.badge, rating = v.rating, episodeCount = v.episodeCount,
    genreTags = v.genreTags, seasonEpisodeText = v.seasonEpisodeText, pgcSeriesId = v.pgcSeriesId,
)

/** Fresh index labels and this account's progress always win over stored season metadata. */
internal fun dashboardMergeMetadata(video: VideoItem, cached: VideoItem) = video.copy(
    title = video.title.ifBlank { cached.title }, description = cached.description.ifBlank { video.description },
    category = video.category.ifBlank { cached.category }, coverUrl = video.coverUrl.ifBlank { cached.coverUrl },
    landscapeCoverUrl = video.landscapeCoverUrl.ifBlank { cached.landscapeCoverUrl },
    seasonLandscapeCoverUrl = video.seasonLandscapeCoverUrl.ifBlank { cached.seasonLandscapeCoverUrl },
    seasonType = video.seasonType.takeIf { it > 0 } ?: cached.seasonType,
    genreTags = cached.genreTags.ifEmpty { video.genreTags }, rating = video.rating.ifBlank { cached.rating },
    episodeCount = video.episodeCount.takeIf { it > 0 } ?: cached.episodeCount,
    seasonEpisodeText = video.seasonEpisodeText.ifBlank { cached.seasonEpisodeText },
    publishedText = video.publishedText.ifBlank { cached.publishedText },
    publishedAt = video.publishedAt.takeIf { it > 0 } ?: cached.publishedAt,
    pgcSeriesId = video.pgcSeriesId.takeIf { it > 0 } ?: cached.pgcSeriesId,
    officialSubtitle = video.officialSubtitle.ifBlank { cached.officialSubtitle },
    badge = video.badge.ifBlank { cached.badge },
)

internal data class DashboardMetadataEntry(val savedAt: Long, val video: VideoItem) : java.io.Serializable {
    fun valid(now: Long) = video.seasonId > 0 && now - savedAt in 0 until DASHBOARD_METADATA_TTL_MS
}

internal class DashboardMetadataStore(context: Context) {
    // v1 could contain a query's genre label rather than confirmed season metadata.
    private val file = File(context.cacheDir, "dashboard-season-metadata-v2.bin")
    private val mutex = Mutex()
    private var entries = emptyList<DashboardMetadataEntry>()
    suspend fun read(now: Long = System.currentTimeMillis()): Map<Long, VideoItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
        entries = runCatching {
            if (!file.exists() || file.length() > 2_000_000) return@runCatching emptyList()
            ObjectInputStream(file.inputStream().buffered()).use { input ->
                (input.readObject() as? List<*>)?.filterIsInstance<DashboardMetadataEntry>().orEmpty()
                    .filter { it.valid(now) }.take(160)
            }
        }.getOrDefault(emptyList())
        entries.associate { it.video.seasonId to it.video }
        }
    }
    suspend fun update(fresh: Collection<VideoItem>, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        if (fresh.isEmpty()) return@withContext
        mutex.withLock {
        val updated = fresh.filter { it.seasonId > 0 }.map { DashboardMetadataEntry(now, dashboardPublicMetadata(it)) }
        entries = (updated + entries.filter { it.valid(now) }).distinctBy { it.video.seasonId }
            .sortedByDescending { it.savedAt }.take(160)
        runCatching {
            val temp = File(file.parentFile, "${file.name}.tmp")
            ObjectOutputStream(temp.outputStream().buffered()).use { it.writeObject(entries) }
            if (!temp.renameTo(file)) temp.delete()
        }
        Unit
        }
    }
}
