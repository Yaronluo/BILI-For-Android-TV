package com.bili.tv.data

import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountCollectionsTest {
    private fun video(aid: Long) = VideoItem("BV$aid", "视频$aid", "UP", "", "2:00", "视频", "", 0, 0, "", aid = aid)
    private fun resource(aid: Long) = FavoriteResource(aid.toString(), "视频$aid", "", FavoriteResource.Kind.VIDEO,
        FavoriteResource.Status.PLAYABLE, "", video(aid))

    @Test fun dramaRetainsActualSeasonTypesAndDeduplicates() {
        val items = BiliApiClient.decodeFollowedPgcList(JSONObject("""{"list":[
            {"season_id":1,"season_type":5,"title":"电视剧"},
            {"season_id":2,"season_type":3,"title":"纪录片"},
            {"season_id":3,"season_type":2,"title":"电影"},
            {"season_id":1,"season_type":5}, {"season_id":0}]}"""), 2)
        assertEquals(listOf(5, 3, 2), items.map { it.seasonType })
        assertEquals(listOf("电视剧", "纪录片", "电影"), items.map { it.category })
    }

    @Test fun watchLaterRetainsInvalidItemsAndArchiveMetadata() {
        val items = BiliApiClient.decodeWatchLater(JSONObject("""{"list":[
            {"aid":1,"bvid":"BV1","title":"普通视频","state":0,"duration":120,"progress":25,"owner":{"name":"作者"}},
            {"aid":2,"title":"已删除","state":-100}, {"aid":1,"title":"重复"}]}"""))
        assertEquals(2, items.size)
        assertTrue(items[0].isPlayable)
        assertEquals(120L, items[0].video!!.durationSeconds)
        assertEquals("作者", items[0].video!!.subtitle)
        assertFalse(items[1].isPlayable)
        assertEquals("2", items[1].key)
    }

    @Test fun malformedWatchLaterDoesNotBecomeEmptySuccess() {
        assertThrows(Exception::class.java) { BiliApiClient.decodeWatchLater(JSONObject("{}")) }
        assertTrue(BiliApiClient.decodeWatchLater(JSONObject("""{"list":[]}""")).isEmpty())
    }

    @Test fun apiReadsAndMutatesOfficialWatchLaterPaths() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"code":0,"data":{"list":[]}}"""))
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            val previous = BiliApiClient.apiBaseOverride
            BiliApiClient.apiBaseOverride = server.url("/").toString().removeSuffix("/")
            try {
                val cookie = "SESSDATA=fixture; bili_jct=fixture"
                BiliApiClient.watchLater(cookie)
                BiliApiClient.setWatchLater(video(1), cookie, true)
                BiliApiClient.setWatchLater(video(1), cookie, false)
                assertEquals("/x/v2/history/toview", server.takeRequest().path)
                val add = server.takeRequest()
                assertEquals("POST", add.method)
                assertEquals("/x/v2/history/toview/add", add.path)
                assertEquals("aid=1&csrf=fixture", add.body.readUtf8())
                assertEquals("/x/v2/history/toview/del", server.takeRequest().path)
            } finally { BiliApiClient.apiBaseOverride = previous }
        }
    }

    @Test fun failedRefreshPreservesExistingListAndRetryRecovers() = runBlocking {
        var fail = false
        val repo = WatchLaterRepository(load = { if (fail) error("timeout") else listOf(resource(1)) })
        repo.refresh(1, "account")
        fail = true; repo.refresh(1, "account", true)
        assertEquals(listOf("1"), repo.snapshot.value.resources.map { it.key })
        assertEquals("timeout", repo.snapshot.value.error)
        fail = false; repo.refresh(1, "account", true)
        assertNull(repo.snapshot.value.error)
    }

    @Test fun lateReadCannotResurrectRemovedVideo() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val repo = WatchLaterRepository(load = { started.complete(Unit); release.await(); listOf(resource(1)) }, change = { _, _, _ -> "ok" })
        val read = launch { repo.refresh(1, "account") }
        started.await()
        repo.set(video(1), 1, "account", false)
        release.complete(Unit); read.join()
        assertTrue(repo.snapshot.value.resources.isEmpty())
        assertFalse(repo.snapshot.value.loading)
    }

    @Test fun switchAccountDiscardsOldReadAndMutation() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val repo = WatchLaterRepository(load = { started.complete(Unit); release.await(); listOf(resource(1)) })
        val read = launch { repo.refresh(1, "account1") }; started.await()
        repo.startSession(2, "account2"); release.complete(Unit); read.join()
        assertEquals(2, repo.snapshot.value.sessionRevision)
        assertFalse(repo.snapshot.value.loaded)
        assertTrue(repo.snapshot.value.resources.isEmpty())
    }

    @Test fun lateMutationCannotContaminateNewAccount() = runBlocking {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val repo = WatchLaterRepository(change = { _, _, _ -> started.complete(Unit); release.await(); "ok" })
        val change = launch { repo.set(video(1), 1, "account1", true) }; started.await()
        repo.startSession(2, "account2"); release.complete(Unit); change.join()
        assertTrue(repo.snapshot.value.resources.isEmpty())
        assertEquals(2, repo.snapshot.value.sessionRevision)
    }

    @Test fun failedMutationDoesNotRemoveExistingVideo() = runBlocking {
        val repo = WatchLaterRepository(load = { listOf(resource(1)) }, change = { _, _, _ -> error("full") })
        repo.refresh(1, "account")
        assertTrue(runCatching { repo.set(video(1), 1, "account", false) }.isFailure)
        assertEquals(listOf("1"), repo.snapshot.value.resources.map { it.key })
    }

    @Test fun forcedRefreshBypassesCacheAndGuestClearsAccount() = runBlocking {
        var calls = 0
        val repo = WatchLaterRepository(load = { calls++; listOf(resource(1)) }, clock = { 100_000L })
        repo.refresh(1, "account"); repo.refresh(1, "account")
        assertEquals(1, calls)
        repo.refresh(1, "account", true); assertEquals(2, calls)
        repo.refresh(2, ""); assertTrue(repo.snapshot.value.resources.isEmpty())
    }
}
