package com.bili.tv.data

import com.bili.tv.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

internal data class FollowedBangumiSnapshot(
    val sessionRevision: Int = -1,
    val mid: Long = 0L,
    val videos: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    // The requested/browsed range is reconciled; hasMore separately describes unseen pages.
    val complete: Boolean = false,
    val error: String? = null,
    val successfulAtMs: Long = 0L,
    val resolvedProgress: List<VideoItem> = emptyList(),
    val progressFetchedAtMs: Long = 0L,
    val loadedPage: Int = 0,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val loadMoreError: String? = null,
)

/** One account-scoped list shared by Home and Mine. List requests never wait for card enrichment. */
internal class FollowedBangumiRepository(
    private val followType: Int = 1,
    private val pageSize: Int = 20,
    private val enrichmentBudgetMs: Long = 6_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val loadPage: suspend (String, Long, Int, Int) -> List<VideoItem> = { cookie, mid, page, size ->
        BiliApiClient.followedBangumi(cookie, mid, type = followType, page = page, pageSize = size)
    },
    private val enrich: suspend (List<VideoItem>, String) -> List<VideoItem> = { videos, cookie ->
        BiliApiClient.enrichFollowedBangumiCards(videos, cookie)
    },
) {
    private val mutableSnapshot = MutableStateFlow(FollowedBangumiSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private var request: Job? = null
    private var generation = 0
    private var activeCookie = ""

    fun reset(sessionRevision: Int) {
        generation++
        request?.cancel()
        request = null
        activeCookie = ""
        mutableSnapshot.value = FollowedBangumiSnapshot(sessionRevision = sessionRevision)
    }

    fun applyFollowChange(video: VideoItem, following: Boolean) {
        generation++
        request?.cancel()
        request = null
        val current = mutableSnapshot.value
        val next = if (following) {
            if (current.videos.any { it.seasonId == video.seasonId }) current.videos
            else listOf(video) + current.videos
        } else current.videos.filterNot { it.seasonId == video.seasonId }
        mutableSnapshot.value = current.copy(videos = next, loading = false, loadingMore = false,
            loadMoreError = null, complete = false, successfulAtMs = 0L,
            resolvedProgress = emptyList())
    }

    fun refresh(scope: CoroutineScope, cookie: String, mid: Long, sessionRevision: Int, force: Boolean = false) {
        if (cookie.isBlank() || mid <= 0L) return
        val current = mutableSnapshot.value
        if (current.sessionRevision != sessionRevision || current.mid != mid || activeCookie != cookie) {
            reset(sessionRevision)
            activeCookie = cookie
            mutableSnapshot.value = FollowedBangumiSnapshot(sessionRevision = sessionRevision, mid = mid)
        }
        if (request?.isActive == true) {
            // An active list request already provides fresh membership. Optional metadata must
            // not swallow an explicit reload once that list has finished.
            if (!force || mutableSnapshot.value.loading || mutableSnapshot.value.loadingMore) return
            request?.cancel()
        }
        val cached = mutableSnapshot.value
        val elapsed = clock() - cached.successfulAtMs
        if (!force && cached.complete && cached.error == null && cached.successfulAtMs > 0L &&
            elapsed in 0L until 60_000L) return
        // Previews need only the first page. Refresh an already browsed range atomically so
        // a preview refresh cannot discard the full page's retained cards or viewport.
        val lastPage = maxOf(1, cached.loadedPage)
        readPages(scope, 1, lastPage, append = false)
    }

    fun loadMore(scope: CoroutineScope, cookie: String, mid: Long, sessionRevision: Int) {
        val cached = mutableSnapshot.value
        if (activeCookie != cookie || cached.mid != mid || cached.sessionRevision != sessionRevision ||
            cached.loading || cached.loadingMore || !cached.hasMore) return
        request?.cancel() // Optional card metadata must not delay the next usable page.
        readPages(scope, cached.loadedPage + 1, cached.loadedPage + 1, append = true)
    }

    private fun readPages(scope: CoroutineScope, firstPage: Int, lastPage: Int, append: Boolean) {
        val cached = mutableSnapshot.value
        val cookie = activeCookie
        val mid = cached.mid
        val token = ++generation
        mutableSnapshot.value = cached.copy(loading = !append, loadingMore = append,
            complete = if (append) cached.complete else false, error = null,
            loadMoreError = null, resolvedProgress = emptyList())
        request = scope.launch {
            val fresh = if (append) ArrayList(cached.videos) else arrayListOf<VideoItem>()
            val seen = fresh.mapTo(hashSetOf(), VideoItem::id)
            val newlyLoaded = arrayListOf<VideoItem>()
            val previous = cached.videos.associateBy(VideoItem::id)
            try {
                var terminal = false
                for (page in firstPage..lastPage) {
                    val items = loadPage(cookie, mid, page, pageSize)
                    if (generation != token) return@launch
                    val before = seen.size
                    items.forEach { item ->
                        if (seen.add(item.id)) {
                            val card = item.withCachedCardFields(previous[item.id])
                            fresh += card
                            newlyLoaded += card
                        }
                    }
                    terminal = items.size < pageSize || seen.size == before
                    // Cold entry publishes each page immediately. A refresh retains the old full
                    // list until every page confirms membership, so later pages cannot disappear.
                    val finished = terminal || page == lastPage
                    if (cached.videos.isEmpty() || finished) {
                        mutableSnapshot.value = mutableSnapshot.value.copy(videos = fresh.toList(),
                            complete = finished, loading = !finished && !append, loadingMore = !finished && append,
                            loadedPage = page, hasMore = !terminal,
                            successfulAtMs = if (append) cached.successfulAtMs else if (finished) clock() else 0L)
                    }
                    if (terminal) break
                }
            } catch (error: CancellationException) {
                if (generation == token) mutableSnapshot.value = mutableSnapshot.value.copy(
                    loading = false, loadingMore = false)
                throw error
            } catch (error: Throwable) {
                if (generation == token) mutableSnapshot.value = mutableSnapshot.value.copy(
                    loading = false, loadingMore = false,
                    error = if (append) null else error.message ?: "追番列表加载失败，请重试",
                    loadMoreError = if (append) error.message ?: "加载下一页失败" else null)
                return@launch
            }
            // Publish each successful card independently, even if another card stalls.
            // This budget belongs to optional metadata, never to the usable list.
            val progressStartedAt = clock()
            try {
                withTimeoutOrNull(enrichmentBudgetMs) {
                    val permits = Semaphore(4)
                    coroutineScope {
                        newlyLoaded.map { video -> async {
                            permits.withPermit {
                                val cards = enrich(listOf(video), cookie)
                                if (generation != token) return@withPermit
                                val byId = cards.associateBy(VideoItem::id)
                                mutableSnapshot.value = mutableSnapshot.value.copy(
                                    videos = mutableSnapshot.value.videos.map { byId[it.id] ?: it },
                                    resolvedProgress = mutableSnapshot.value.resolvedProgress +
                                        cards.filter(VideoItem::watchProgressResolved),
                                    progressFetchedAtMs = progressStartedAt,
                                )
                            }
                        } }.awaitAll()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                com.bili.tv.diagnostics.DiagnosticLogger.error("bangumi", "card_enrichment_failed", error)
            }
        }
    }
}

private fun VideoItem.withCachedCardFields(cached: VideoItem?): VideoItem = if (cached == null) this else copy(
    episodeCount = episodeCount.takeIf { it > 0 } ?: cached.episodeCount,
    badge = badge.ifBlank { cached.badge },
    watchedEpisodeLabel = watchedEpisodeLabel.ifBlank { cached.watchedEpisodeLabel },
    progressSeconds = if (watchProgressResolved) progressSeconds else cached.progressSeconds,
    durationSeconds = durationSeconds.takeIf { it > 0 } ?: cached.durationSeconds,
)
