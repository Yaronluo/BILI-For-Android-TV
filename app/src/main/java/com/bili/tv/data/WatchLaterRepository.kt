package com.bili.tv.data

import com.bili.tv.model.FavoriteResource
import com.bili.tv.model.VideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class WatchLaterSnapshot(
    val sessionRevision: Int = -1,
    val resources: List<FavoriteResource> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val successfulAtMs: Long = 0L,
)

/** Shared membership for Mine and detail. Late reads cannot overwrite a completed mutation. */
internal class WatchLaterRepository(
    private val load: suspend (String) -> List<FavoriteResource> = BiliApiClient::watchLater,
    private val change: suspend (VideoItem, String, Boolean) -> String = BiliApiClient::setWatchLater,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableSnapshot = MutableStateFlow(WatchLaterSnapshot())
    val snapshot = mutableSnapshot.asStateFlow()
    private val readMutex = Mutex()
    private val mutationMutex = Mutex()
    private var cookie = ""
    private var generation = 0

    fun startSession(sessionRevision: Int, sessionCookie: String) {
        if (mutableSnapshot.value.sessionRevision == sessionRevision && cookie == sessionCookie) return
        generation++
        cookie = sessionCookie
        mutableSnapshot.value = WatchLaterSnapshot(sessionRevision = sessionRevision)
    }

    suspend fun refresh(sessionRevision: Int, sessionCookie: String, force: Boolean = false) {
        startSession(sessionRevision, sessionCookie)
        if (sessionCookie.isBlank()) return
        readMutex.withLock {
            if (cookie != sessionCookie || mutableSnapshot.value.sessionRevision != sessionRevision) return
            val cached = mutableSnapshot.value
            val elapsed = clock() - cached.successfulAtMs
            if (!force && cached.loaded && cached.error == null && elapsed in 0L until 60_000L) return
            val token = generation
            mutableSnapshot.value = cached.copy(loading = true, error = null)
            try {
                val resources = load(sessionCookie)
                if (token == generation) mutableSnapshot.value = cached.copy(
                    resources = resources, loaded = true, loading = false, error = null, successfulAtMs = clock(),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (token == generation) mutableSnapshot.value = mutableSnapshot.value.copy(
                    loading = false, error = error.message ?: "稍后再看加载失败，请重试",
                )
            } finally {
                if (token == generation) mutableSnapshot.value = mutableSnapshot.value.copy(loading = false)
            }
        }
    }

    suspend fun set(video: VideoItem, sessionRevision: Int, sessionCookie: String, added: Boolean): String {
        startSession(sessionRevision, sessionCookie)
        mutationMutex.withLock {
            if (cookie != sessionCookie || mutableSnapshot.value.sessionRevision != sessionRevision) throw CancellationException("账号已切换")
            val token = generation
            val message = change(video, sessionCookie, added)
            if (token == generation) {
                generation++
                val current = mutableSnapshot.value
                val key = video.aid.toString()
                val next = if (!added) current.resources.filterNot { it.key == key }
                else if (current.resources.any { it.key == key }) current.resources
                else current.resources + FavoriteResource(key, video.title, video.coverUrl, FavoriteResource.Kind.VIDEO,
                    FavoriteResource.Status.PLAYABLE, "", video)
                mutableSnapshot.value = current.copy(resources = next, loading = false, error = null,
                    successfulAtMs = 0L)
            }
            return message
        }
    }
}
