package com.bili.tv.ui.screens

import androidx.core.content.edit

import android.content.Context
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withLock

/** Shared by the first visible Home and successful Dynamic refreshes, even while Home is hidden. */
internal suspend fun refreshDashboardCreatorUploads(
    state: DashboardState, context: Context, auth: BiliAuthStore, session: Int,
    selection: List<Long>? = null,
) = state.uploadMutex.withLock {
    val cookie = auth.cookie
    if (cookie.isBlank() || state.session != session || !state.pageLoaded ||
        DashboardRail.Creators in state.loading || DashboardRail.Creators in state.pendingRails) return@withLock
    val token = state.updatesToken
    val creatorToken = state.creatorRefreshToken
    val revision = state.refreshToken
    if (!state.updatesPending && state.updatesHandledCreatorToken == creatorToken &&
        state.updatesHandledRevision == revision) return@withLock
    val prefs = context.getSharedPreferences("bili_dashboard", Context.MODE_PRIVATE)
    val profile = "account:${auth.currentMid}"
    val ids = selection ?: prefs.getString("$profile:creators", null)?.let(::dashboardCreatorIds)
    val chosen = dashboardChosenCreators(state.followedCreators, ids)
    val updates = coroutineScope { chosen.map { creator -> async {
        try {
            val latest = BiliApiClient.creatorVideosPage(creator.mid, pageSize = 5, cookie = cookie, order = "pubdate")
                .items.filter { it.authorId == creator.mid }.maxOfOrNull { it.publishedAt } ?: 0L
            if (latest > 0) creator.mid to latest else null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    } }.awaitAll().filterNotNull().toMap() }
    if (state.session != session || auth.cookie != cookie || state.updatesToken != token ||
        state.creatorRefreshToken != creatorToken || state.refreshToken != revision) return@withLock
    updates.forEach { (mid, latest) ->
        val key = "$profile:creatorSeen:$mid"
        if (!prefs.contains(key)) prefs.edit { putLong(key,
            dashboardCreatorBaseline(latest, System.currentTimeMillis() / 1000)) }
    }
    state.creatorUploads = state.creatorUploads + updates
    state.updatesPending = false
    state.updatesHandledCreatorToken = creatorToken
    state.updatesHandledRevision = revision
}
