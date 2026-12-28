package com.bili.tv.data

import com.bili.tv.model.VideoItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class FollowedBangumiRepositoryTest {
    @Test
    fun explicitRefreshDoesNotWaitForOptionalMetadata() = runBlocking<Unit> {
        var calls = 0
        val repository = FollowedBangumiRepository(loadPage = { _, _, _, _ ->
            calls++; listOf(card(1))
        }, enrich = { _, _ -> awaitCancellation() })
        repository.refresh(this, "account", 42, 1)
        withTimeout(1_000) { repository.snapshot.first { it.complete } }
        yield()
        repository.refresh(this, "account", 42, 1, force = true)
        yield()
        assertEquals(2, calls)
        repository.reset(2)
    }

    @Test
    fun previewStopsAtFirstPageAndNextPageDoesNotWaitForMetadata() = runBlocking<Unit> {
        val calls = arrayListOf<Int>()
        val nextPage = CompletableDeferred<Unit>()
        val metadata = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(pageSize = 2,
            loadPage = { _, _, page, _ ->
                calls += page
                if (page == 1) listOf(card(1), card(2)) else {
                    nextPage.await()
                    listOf(card(3))
                }
            }, enrich = { items, _ -> metadata.await(); items })
        repository.refresh(this, "account", 42, 1)
        yield()
        assertEquals(listOf("ss1", "ss2"), repository.snapshot.value.videos.map { it.id })
        assertFalse(repository.snapshot.value.loading)
        assertTrue(repository.snapshot.value.complete)
        assertTrue(repository.snapshot.value.hasMore)
        assertEquals(listOf(1), calls)
        repository.refresh(this, "account", 42, 1)
        yield()
        assertEquals(listOf(1), calls)
        repository.loadMore(this, "account", 42, 1)
        yield()
        assertTrue(repository.snapshot.value.loadingMore)
        nextPage.complete(Unit)
        withTimeout(1_000) { repository.snapshot.first { !it.loadingMore } }
        assertEquals(3, repository.snapshot.value.videos.size)
        assertFalse(repository.snapshot.value.loading)
        assertFalse(repository.snapshot.value.hasMore)
        assertEquals(listOf(1, 2), calls)
        metadata.complete(Unit)
    }

    @Test
    fun homeAndMineShareInFlightAndFreshRequests() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val repository = FollowedBangumiRepository(loadPage = { _, _, _, _ ->
            calls++; gate.await(); listOf(card(1))
        }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        repository.refresh(this, "account", 42, 1)
        yield()
        assertEquals(1, calls)
        gate.complete(Unit)
        coroutineContext[Job]!!.children.toList().joinAll()
        repository.refresh(this, "account", 42, 1)
        yield()
        assertEquals(1, calls)
        repository.refresh(this, "account", 42, 1, force = true)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(2, calls)
    }

    @Test
    fun failedRefreshPreservesTheExistingFullListAndProgress() = runBlocking<Unit> {
        var fail = false
        val old = card(1).copy(progressSeconds = 123, watchedEpisodeLabel = "第5话")
        val repository = FollowedBangumiRepository(loadPage = { _, _, _, _ ->
            if (fail) error("offline") else listOf(old)
        }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        fail = true
        repository.refresh(this, "account", 42, 1, force = true)
        yield()
        assertEquals(listOf(old), repository.snapshot.value.videos)
        assertEquals("offline", repository.snapshot.value.error)
        assertFalse(repository.snapshot.value.loading)
    }

    @Test
    fun stalledEnrichmentKeepsCompletedEarlyBatchesAndNeverBlocksList() = runBlocking<Unit> {
        val repository = FollowedBangumiRepository(enrichmentBudgetMs = 30,
            loadPage = { _, _, _, _ -> (1L..5L).map(::card) },
            enrich = { items, _ ->
                if (items.first().seasonId == 5L) awaitCancellation()
                items.map { it.copy(progressSeconds = 12, watchProgressResolved = true) }
            })
        repository.refresh(this, "account", 42, 1)
        val snapshot = withTimeout(1_000) {
            repository.snapshot.first { it.videos.count { card -> card.progressSeconds == 12L } == 4 }
        }
        assertTrue(snapshot.complete)
        assertFalse(snapshot.loading)
        assertEquals(5, snapshot.videos.size)
        assertEquals(listOf(12L, 12L, 12L, 12L, 0L), snapshot.videos.map { it.progressSeconds })
    }

    @Test
    fun accountSwitchCancelsOldWorkAndClearsCachedProgress() = runBlocking<Unit> {
        val oldAccount = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(loadPage = { _, mid, _, _ ->
            if (mid == 42L) { oldAccount.await(); listOf(card(1)) } else listOf(card(2))
        }, enrich = { items, _ -> items })
        repository.refresh(this, "old", 42, 1)
        yield()
        repository.refresh(this, "new", 43, 2)
        yield()
        oldAccount.complete(Unit)
        yield()
        assertEquals(43L, repository.snapshot.value.mid)
        assertEquals(listOf("ss2"), repository.snapshot.value.videos.map { it.id })
    }

    @Test
    fun refreshDoesNotRemoveLaterCardsUntilMembershipIsConfirmed() = runBlocking<Unit> {
        var refresh = false
        val lastPage = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(pageSize = 2,
            loadPage = { _, _, page, _ ->
                if (page == 1) listOf(card(1), card(2)) else {
                    if (refresh) { lastPage.await(); emptyList() } else listOf(card(3))
                }
            }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        repository.loadMore(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        refresh = true
        repository.refresh(this, "account", 42, 1, force = true)
        yield()
        assertEquals(3, repository.snapshot.value.videos.size)
        assertFalse(repository.snapshot.value.complete)
        lastPage.complete(Unit)
        yield()
        assertEquals(listOf("ss1", "ss2"), repository.snapshot.value.videos.map { it.id })
    }

    @Test
    fun nextPageFailureKeepsCardsAndCursorAndRetryIsShared() = runBlocking<Unit> {
        var fail = true
        val calls = arrayListOf<Int>()
        val gate = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(pageSize = 2,
            loadPage = { _, _, page, _ ->
                calls += page
                if (page == 1) listOf(card(1), card(2)) else {
                    if (fail) error("offline")
                    gate.await(); listOf(card(2), card(3))
                }
            }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        repository.loadMore(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(1, repository.snapshot.value.loadedPage)
        assertEquals("offline", repository.snapshot.value.loadMoreError)
        assertNull(repository.snapshot.value.error)
        assertEquals(2, repository.snapshot.value.videos.size)
        fail = false
        repository.loadMore(this, "account", 42, 1)
        repository.loadMore(this, "account", 42, 1)
        yield()
        gate.complete(Unit)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf(1, 2, 2), calls)
        assertEquals(listOf("ss1", "ss2", "ss3"), repository.snapshot.value.videos.map { it.id })
        assertEquals(2, repository.snapshot.value.loadedPage)
        assertNull(repository.snapshot.value.loadMoreError)
    }

    @Test
    fun accountSwitchDuringNextPageNeverPublishesOldAccountCards() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(pageSize = 2,
            loadPage = { _, mid, page, _ ->
                if (mid == 43L) listOf(card(9)) else if (page == 1) listOf(card(1), card(2)) else {
                    gate.await(); listOf(card(3))
                }
            }, enrich = { items, _ -> items })
        repository.refresh(this, "old", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        repository.loadMore(this, "old", 42, 1)
        yield()
        repository.refresh(this, "new", 43, 2)
        gate.complete(Unit)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf("ss9"), repository.snapshot.value.videos.map { it.id })
        assertEquals(1, repository.snapshot.value.loadedPage)
        assertFalse(repository.snapshot.value.loadingMore)
    }

    @Test
    fun cancelledNextPageCanBeRequestedAgainWithoutLosingCursor() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        val repository = FollowedBangumiRepository(pageSize = 2,
            loadPage = { _, _, page, _ ->
                if (page == 1) listOf(card(1), card(2)) else { gate.await(); listOf(card(3)) }
            }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        val pageJob = Job()
        val pageScope = kotlinx.coroutines.CoroutineScope(coroutineContext + pageJob)
        repository.loadMore(pageScope, "account", 42, 1)
        yield()
        assertTrue(repository.snapshot.value.loadingMore)
        pageJob.cancel()
        pageJob.join()
        assertFalse(repository.snapshot.value.loadingMore)
        assertEquals(1, repository.snapshot.value.loadedPage)
        gate.complete(Unit)
        repository.loadMore(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf("ss1", "ss2", "ss3"), repository.snapshot.value.videos.map { it.id })
        assertFalse(repository.snapshot.value.hasMore)
    }

    @Test
    fun dramaStopsAtFirstPageAndRefreshesOnlyBrowsedRange() = runBlocking<Unit> {
        val calls = arrayListOf<Int>()
        var failNextPage = true
        val repository = FollowedBangumiRepository(followType = 2, pageSize = 2,
            loadPage = { _, _, page, _ ->
                calls += page
                if (page == 2 && failNextPage) error("offline")
                ((page * 2 - 1).toLong()..(page * 2).toLong()).map(::card)
            }, enrich = { items, _ -> items })
        repository.refresh(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf(1), calls)
        assertTrue(repository.snapshot.value.hasMore)
        repository.loadMore(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(1, repository.snapshot.value.loadedPage)
        assertEquals(2, repository.snapshot.value.videos.size)
        assertEquals("offline", repository.snapshot.value.loadMoreError)
        failNextPage = false
        repository.loadMore(this, "account", 42, 1)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(4, repository.snapshot.value.videos.size)
        assertEquals(2, repository.snapshot.value.loadedPage)
        repository.refresh(this, "account", 42, 1, force = true)
        coroutineContext[Job]!!.children.toList().joinAll()
        assertEquals(listOf(1, 2, 2, 1, 2), calls)
        assertEquals(4, repository.snapshot.value.videos.size)
        assertTrue(repository.snapshot.value.hasMore)
        assertNull(repository.snapshot.value.loadMoreError)
    }

    private fun card(id: Long) = VideoItem(
        id = "ss$id", title = "番剧$id", subtitle = "", description = "", duration = "剧集",
        category = "番剧", views = "", accentStart = 0, accentEnd = 0, videoUrl = "",
        seasonId = id, isPgc = true,
    )
}
