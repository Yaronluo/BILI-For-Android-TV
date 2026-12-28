package com.bili.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AccountLibraryRepositoryTest {
    @Test fun successfulLocalRemovalUpdatesBothConsumersAndRejectsOldRead() = runBlocking {
        val shared = SharedAccountValue<List<Int>>()
        shared.read { listOf(1, 2, 3) }
        val gate = CompletableDeferred<Unit>()
        val old = async { shared.read(force = true) { gate.await(); listOf(1, 2, 3) } }
        yield()
        shared.update { items -> items.filterNot { it == 2 } }
        gate.complete(Unit)
        try { old.await(); fail("read before deletion must not restore the removed item") } catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(listOf(1, 3), shared.snapshot.value.value)
        assertEquals(listOf(1, 3), shared.read { fail("fresh local result should be reused"); emptyList() })
    }
    @Test fun previewAndFullPageReuseFreshResultAndRefreshAfterExpiry() = runBlocking {
        var now = 100L
        var calls = 0
        val shared = SharedAccountValue<List<Int>>(clock = { now })
        val first = shared.read { calls++; listOf(1, 2, 3) }
        assertEquals(first.take(1), shared.read { calls++; emptyList() }.take(1))
        assertEquals(1, calls)
        now += 60_000L
        assertEquals(listOf(4), shared.read { calls++; listOf(4) })
        assertEquals(2, calls)
    }

    @Test fun concurrentForcedRefreshesShareOneRequest() = runBlocking {
        val shared = SharedAccountValue<Int>()
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val preview = async { shared.read(force = true) { calls++; gate.await(); 7 } }
        yield()
        val full = async { shared.read(force = true) { calls++; 8 } }
        yield()
        gate.complete(Unit)
        assertEquals(7, preview.await())
        assertEquals(7, full.await())
        assertEquals(1, calls)
    }

    @Test fun failedRefreshRetainsVisibleContentAndCanRetry() = runBlocking {
        val shared = SharedAccountValue<List<Int>>()
        shared.read { listOf(1) }
        try { shared.read(force = true) { error("offline") } } catch (_: IllegalStateException) { }
        assertEquals(listOf(1), shared.snapshot.value.value)
        assertEquals("offline", shared.snapshot.value.error)
        assertFalse(shared.snapshot.value.loading)
        assertEquals(listOf(2), shared.read { listOf(2) })
    }

    @Test fun accountSwitchRejectsLateResponseAndClearsPersonalData() = runBlocking {
        val shared = SharedAccountValue<Int>()
        val gate = CompletableDeferred<Unit>()
        val old = async { shared.read { gate.await(); 1 } }
        yield()
        shared.clear()
        gate.complete(Unit)
        try { old.await(); fail("old account response must be rejected") } catch (_: kotlinx.coroutines.CancellationException) { }
        assertNull(shared.snapshot.value.value)
        assertEquals(2, shared.read { 2 })
    }

    @Test fun mutationInvalidatesInflightReadWithoutLosingCachedContent() = runBlocking {
        val shared = SharedAccountValue<Int>()
        shared.read { 5 }
        val gate = CompletableDeferred<Unit>()
        val old = async { shared.read(force = true) { gate.await(); 6 } }
        yield()
        shared.invalidate()
        gate.complete(Unit)
        try { old.await(); fail("pre-mutation read must be rejected") } catch (_: kotlinx.coroutines.CancellationException) { }
        assertEquals(5, shared.snapshot.value.value)
        assertEquals(7, shared.read { 7 })
    }
}
