package com.bili.tv.data

import com.bili.tv.model.FavoriteFolder
import com.bili.tv.model.FollowedCreator
import com.bili.tv.model.VideoPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class AccountValueSnapshot<T>(
    val value: T? = null, val successfulAtMs: Long = 0L,
    val loading: Boolean = false, val error: String? = null,
)
internal data class SharedCreatorsSnapshot(
    val items: List<FollowedCreator> = emptyList(), val loadedPages: Int = 0,
    val complete: Boolean = false, val total: Int = 0, val successfulAtMs: Long = 0L,
)

/** An account-scoped value shared by previews and full pages. Failed reads retain usable data. */
internal class SharedAccountValue<T>(
    private val ttlMs: Long = 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val state = MutableStateFlow(AccountValueSnapshot<T>())
    val snapshot = state.asStateFlow()
    private val mutex = Mutex()
    private var generation = 0
    private var completedRead = 0

    fun clear() { generation++; state.value = AccountValueSnapshot() }
    fun invalidate() { generation++; state.value = state.value.copy(successfulAtMs = 0L, loading = false) }
    fun update(transform: (T) -> T) {
        generation++
        val cached = state.value.value ?: run { state.value = AccountValueSnapshot(); return }
        state.value = AccountValueSnapshot(transform(cached), clock())
    }

    suspend fun read(force: Boolean = false, load: suspend () -> T): T {
        val requestedGeneration = generation
        val previousRead = completedRead
        return mutex.withLock {
            if (requestedGeneration != generation) throw CancellationException("账号数据已变更")
            val cached = state.value
            val now = clock()
            if (cached.value != null && cached.error == null && cached.successfulAtMs > 0L &&
                ((completedRead != previousRead) || (!force && now >= cached.successfulAtMs && now - cached.successfulAtMs < ttlMs))) {
                return@withLock cached.value
            }
            state.value = cached.copy(loading = true, error = null)
            try {
                val value = load()
                if (requestedGeneration != generation) throw CancellationException("账号数据已变更")
                completedRead++
                state.value = AccountValueSnapshot(value, clock())
                value
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (requestedGeneration == generation) state.value = state.value.copy(error = error.message ?: "加载失败，请重试")
                throw error
            } finally {
                if (requestedGeneration == generation) state.value = state.value.copy(loading = false)
            }
        }
    }
}

/** Lifetime is the app's UI session, never disk or a process-wide singleton. */
internal class AccountLibraryRepository(
    val bangumi: FollowedBangumiRepository = FollowedBangumiRepository(),
    val drama: FollowedBangumiRepository = FollowedBangumiRepository(followType = 2),
    val watchLater: WatchLaterRepository = WatchLaterRepository(),
) {
    val history = SharedAccountValue<VideoPage>()
    val folders = SharedAccountValue<List<FavoriteFolder>>()
    private val creatorPages = mutableMapOf<Int, SharedAccountValue<BiliApiClient.FollowedCreatorsPage>>()
    private val creatorState = MutableStateFlow(SharedCreatorsSnapshot())
    val creators = creatorState.asStateFlow()
    private val folderPages = mutableMapOf<Long, SharedAccountValue<BiliApiClient.FavoriteResourcePage>>()
    private val covers = mutableMapOf<Long, SharedAccountValue<String>>()
    private val coverState = MutableStateFlow<Map<Long, String>>(emptyMap())
    val folderCovers = coverState.asStateFlow()
    private var session = -1
    private var cookie = ""

    fun startSession(revision: Int, sessionCookie: String) {
        if (session == revision && cookie == sessionCookie) return
        session = revision; cookie = sessionCookie
        history.clear(); folders.clear()
        creatorPages.values.forEach { it.clear() }; folderPages.values.forEach { it.clear() }
        covers.values.forEach { it.clear() }
        creatorState.value = SharedCreatorsSnapshot()
        coverState.value = emptyMap()
        bangumi.reset(revision); drama.reset(revision); watchLater.startSession(revision, sessionCookie)
    }

    fun creatorPage(page: Int = 1) = creatorPages.getOrPut(page) { SharedAccountValue(TV_FOLLOWED_CREATORS_REFRESH_TTL_MS) }
    fun folderPage(id: Long) = folderPages.getOrPut(id) { SharedAccountValue<BiliApiClient.FavoriteResourcePage>() }
    suspend fun readFolderPage(cookie: String, folder: FavoriteFolder, force: Boolean = false): BiliApiClient.FavoriteResourcePage {
        val result = folderPage(folder.id).read(force) {
            BiliApiClient.favoriteFolderPage(cookie, folder.id, knownTotal = folder.mediaCount)
        }
        return result
    }
    suspend fun readFolderCover(cookie: String, id: Long): String {
        val cover = covers.getOrPut(id) { SharedAccountValue<String>() }.read { BiliApiClient.favoriteFolderCover(cookie, id) }
        coverState.value = coverState.value + (id to cover)
        return cover
    }
    fun removeHistory(id: String) { history.update { it.copy(items = it.items.filterNot { video -> video.id == id }) } }
    suspend fun readCreatorPage(cookie: String, mid: Long, page: Int = 1, force: Boolean = false): BiliApiClient.FollowedCreatorsPage {
        val result = creatorPage(page).read(force) {
            if (page == 1) creatorPages.filterKeys { it > 1 }.values.forEach { it.invalidate() }
            BiliApiClient.followedCreatorsPage(cookie, mid, page, 30)
        }
        val items = mutableListOf<FollowedCreator>()
        var last: BiliApiClient.FollowedCreatorsPage? = null
        for (number in 1..100) {
            val snapshot = creatorPages[number]?.snapshot?.value ?: break
            val fresh = snapshot.value ?: break
            if (snapshot.successfulAtMs <= 0L || snapshot.error != null) break
            items += fresh.items
            last = fresh
            if (!fresh.hasMore) break
        }
        last?.let {
            creatorState.value = SharedCreatorsSnapshot(items.distinctBy(FollowedCreator::mid), it.page, !it.hasMore,
                it.total, creatorPage().snapshot.value.successfulAtMs)
        }
        return result
    }
    fun invalidate(kind: AccountDataKind) {
        when (kind) {
            AccountDataKind.Favorites -> {
                folders.invalidate(); folderPages.values.forEach { it.invalidate() }; covers.values.forEach { it.invalidate() }
            }
            AccountDataKind.Creators -> {
                creatorPages.values.forEach { it.invalidate() }
                creatorState.value = creatorState.value.copy(successfulAtMs = 0L)
            }
            // These repositories already apply successful mutations directly to their snapshots.
            AccountDataKind.Bangumi, AccountDataKind.Drama, AccountDataKind.Later -> Unit
        }
    }

    suspend fun followedCreators(cookie: String, mid: Long, force: Boolean = false): List<FollowedCreator> {
        val result = mutableListOf<FollowedCreator>()
        var page = 1
        while (page <= 100) {
            val fresh = readCreatorPage(cookie, mid, page, force)
            val before = result.size
            result += fresh.items.filterNot { item -> result.any { it.mid == item.mid } }
            if (!fresh.hasMore || result.size == before) break
            page++
        }
        return result
    }
}
