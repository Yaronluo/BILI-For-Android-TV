package com.bili.tv.ui.screens

import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FollowedCreator
import com.bili.tv.model.VideoItem

/** Session-local successful mutations survive delayed cloud snapshots during propagation. */
internal class DashboardLocalUpdates(private val clock: () -> Long = System::currentTimeMillis) {
    private data class Membership(val video: VideoItem, val included: Boolean, val at: Long)
    private data class Folder(val value: FavoriteFolder, val at: Long)
    private data class Creator(val value: FollowedCreator, val included: Boolean, val at: Long)
    private val memberships = mutableMapOf<DashboardRail, MutableMap<String, Membership>>()
    private val folders = mutableMapOf<Long, Folder>()
    private val creators = mutableMapOf<Long, Creator>()

    private fun key(rail: DashboardRail, video: VideoItem) = when (rail) {
        DashboardRail.Bangumi, DashboardRail.Drama -> video.seasonId.toString()
        else -> video.aid.takeIf { it > 0 }?.toString() ?: video.bvid.ifBlank { video.id }
    }
    private fun fresh(at: Long): Boolean = clock() - at < 60_000L

    fun membership(rail: DashboardRail, video: VideoItem, included: Boolean) {
        memberships.getOrPut(rail) { linkedMapOf() }[key(rail, video)] = Membership(video, included, clock())
    }

    fun videos(rail: DashboardRail, remote: List<VideoItem>): List<VideoItem> {
        val pending = memberships[rail] ?: return remote
        pending.entries.removeAll { !fresh(it.value.at) }
        val added = pending.values.filter { it.included }.asReversed().map { change ->
            remote.firstOrNull { key(rail, it) == key(rail, change.video) } ?: change.video
        }
        return added + remote.filter { key(rail, it) !in pending }
    }

    fun favorite(video: VideoItem, previous: Set<Long>, selected: Set<Long>, current: List<FavoriteFolder>) {
        ((previous - selected) + (selected - previous)).forEach { id ->
            val folder = current.firstOrNull { it.id == id } ?: return@forEach
            val added = id in selected
            val count = (folder.mediaCount + if (added) 1 else -1).coerceAtLeast(0)
            val cover = when {
                count == 0 -> ""
                added && video.coverUrl.isNotBlank() -> video.coverUrl
                !added && folder.coverUrl == video.coverUrl -> ""
                else -> folder.coverUrl
            }
            folders[id] = Folder(folder.copy(mediaCount = count, coverUrl = cover), clock())
        }
    }

    fun folders(remote: List<FavoriteFolder>): List<FavoriteFolder> {
        folders.entries.removeAll { !fresh(it.value.at) }
        return remote.map { folders[it.id]?.value ?: it }
    }

    fun creator(value: FollowedCreator, included: Boolean) {
        creators[value.mid] = Creator(value, included, clock())
    }

    fun creators(remote: List<FollowedCreator>): List<FollowedCreator> {
        creators.entries.removeAll { !fresh(it.value.at) }
        val added = creators.values.filter { it.included }.asReversed().map { change ->
            remote.firstOrNull { it.mid == change.value.mid } ?: change.value
        }
        return added + remote.filter { it.mid !in creators }
    }

    fun clear() { memberships.clear(); folders.clear(); creators.clear() }
}
