package com.bili.tv.player

import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.playbackMediaCdnTier
import com.bili.tv.data.prioritizePlaybackUrls
import com.bili.tv.diagnostics.DiagnosticLogger
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal const val RESILIENT_VIDEO_CHUNK_BYTES = 4L * 1024L * 1024L
internal const val RESILIENT_AUDIO_CHUNK_BYTES = 512L * 1024L
internal const val PROACTIVE_REFRESH_LEAD_SECONDS = 240L
internal const val TRANSPARENT_REFRESH_COOLDOWN_MS = 30_000L
internal const val EXPIRED_REFRESH_COOLDOWN_MS = 10_000L
internal const val TRANSPARENT_REFRESH_TIMEOUT_MS = 12_000L
private const val MAX_MID_CHUNK_FAILURES = 4
private const val MAX_PREMATURE_EOF_RETRIES = 2

internal enum class PlaybackTrackKind(val label: String) {
    VIDEO("video"),
    AUDIO("audio"),
}

internal data class TrackRouteSnapshot(
    val kind: PlaybackTrackKind,
    val url: String,
    val generation: Int,
    val chunkBytes: Long,
    val expectedTotalLength: Long,
)

/**
 * Shared transport state for one VOD playback engine. Manages CDN-ordered URLs per track,
 * single-flight silent playurl refreshes before/at URL expiration, and single-track backup
 * failover without tearing down ExoPlayer or its hardware decoders.
 */
internal class ResilientMediaTrackSession(
    private val initialSource: BiliApiClient.PlaybackSource,
    initialResolvedAtElapsedMs: Long,
    private val refreshSource: suspend () -> BiliApiClient.PlaybackSource,
    private val refreshScope: CoroutineScope,
    private val videoChunkBytes: Long = RESILIENT_VIDEO_CHUNK_BYTES,
    private val audioChunkBytes: Long = RESILIENT_AUDIO_CHUNK_BYTES,
    private val proactiveRefreshLeadSeconds: Long = PROACTIVE_REFRESH_LEAD_SECONDS,
    private val refreshCooldownMs: Long = TRANSPARENT_REFRESH_COOLDOWN_MS,
    private val expiredRefreshCooldownMs: Long = EXPIRED_REFRESH_COOLDOWN_MS,
    private val refreshTimeoutMs: Long = TRANSPARENT_REFRESH_TIMEOUT_MS,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
    private val nowElapsedMs: () -> Long = SystemClock::elapsedRealtime,
    private val onDiagnosticEvent: (String, Map<String, Any?>) -> Unit = { name, fields ->
        DiagnosticLogger.warning("player", name, fields)
    },
) {
    private class TrackState(
        val kind: PlaybackTrackKind,
        val initialPrimaryUrl: String,
        val signature: String?,
        val chunkBytes: Long,
        initialCandidates: List<String>,
    ) {
        var candidates: List<String> = prioritizePlaybackUrls(initialCandidates)
        var activeIndex: Int = 0
        val failedInGeneration: MutableSet<String> = linkedSetOf()
        val knownUrls: MutableSet<String> = linkedSetOf<String>().apply {
            add(initialPrimaryUrl)
            addAll(candidates)
        }
        var expectedTotalLength: Long = C.LENGTH_UNSET.toLong()
    }

    private val lock = Any()
    private val videoTrack = TrackState(
        kind = PlaybackTrackKind.VIDEO,
        initialPrimaryUrl = initialSource.url,
        signature = initialSource.videoTrackSignature,
        chunkBytes = videoChunkBytes,
        initialCandidates = listOf(initialSource.url) + initialSource.videoBackupUrls,
    )
    private val audioTrack = initialSource.audioUrl?.let { audioUrl ->
        TrackState(
            kind = PlaybackTrackKind.AUDIO,
            initialPrimaryUrl = audioUrl,
            signature = initialSource.audioTrackSignature,
            chunkBytes = audioChunkBytes,
            initialCandidates = listOf(audioUrl) + initialSource.audioBackupUrls,
        )
    }

    private var generation: Int = 0
    private var resolvedAtElapsedMs: Long = initialResolvedAtElapsedMs
    private var lastRefreshAttemptElapsedMs: Long = Long.MIN_VALUE
    private var inFlightRefresh: CompletableDeferred<Boolean>? = null
    private var closed: Boolean = false

    fun resolveTrack(url: String): PlaybackTrackKind? = synchronized(lock) {
        when {
            url in videoTrack.knownUrls -> PlaybackTrackKind.VIDEO
            audioTrack != null && url in audioTrack.knownUrls -> PlaybackTrackKind.AUDIO
            else -> null
        }
    }

    /** Maps any URL issued by this session (including silently refreshed ones) back to the initial track URL. */
    fun primaryTrackUrlFor(url: String): String? = synchronized(lock) {
        when {
            url in videoTrack.knownUrls -> videoTrack.initialPrimaryUrl
            audioTrack != null && url in audioTrack.knownUrls -> audioTrack.initialPrimaryUrl
            else -> null
        }
    }

    fun currentRoute(kind: PlaybackTrackKind): TrackRouteSnapshot = synchronized(lock) {
        val track = trackState(kind)
        TrackRouteSnapshot(
            kind = kind,
            url = track.candidates[track.activeIndex.coerceIn(0, track.candidates.lastIndex)],
            generation = generation,
            chunkBytes = track.chunkBytes,
            expectedTotalLength = track.expectedTotalLength,
        )
    }

    fun candidateCount(kind: PlaybackTrackKind): Int = synchronized(lock) {
        trackState(kind).candidates.size
    }

    fun recordOrVerifyTotalLength(kind: PlaybackTrackKind, observedTotalLength: Long): Boolean {
        if (observedTotalLength <= 0L) return true
        return synchronized(lock) {
            val track = trackState(kind)
            if (track.expectedTotalLength == C.LENGTH_UNSET.toLong()) {
                track.expectedTotalLength = observedTotalLength
                true
            } else {
                track.expectedTotalLength == observedTotalLength
            }
        }
    }

    fun needsProactiveRefresh(route: TrackRouteSnapshot): Boolean {
        val remainingSec = playbackDeadlineRemainingSec(route.url, nowEpochMs()) ?: return false
        if (remainingSec > proactiveRefreshLeadSeconds) return false
        return synchronized(lock) {
            if (closed || generation != route.generation) return@synchronized false
            lastRefreshAttemptElapsedMs == Long.MIN_VALUE ||
                nowElapsedMs() - lastRefreshAttemptElapsedMs >= refreshCooldownMs
        }
    }

    fun isUrlExpired(url: String): Boolean =
        playbackDeadlineRemainingSec(url, nowEpochMs()) == 0L

    /**
     * Switches only [kind] to the healthiest remaining backup URL in the current generation,
     * preferring a better CDN tier and a different host from failed URLs.
     */
    fun selectNextBackup(
        kind: PlaybackTrackKind,
        failedUrl: String,
        failedGeneration: Int,
        preferDifferentHost: Boolean = true,
        reason: String = "transport_error",
        httpStatus: Int? = null,
    ): TrackRouteSnapshot? {
        var eventFields: Map<String, Any?>? = null
        val nextSnapshot = synchronized(lock) {
            val track = trackState(kind)
            if (generation != failedGeneration) {
                return@synchronized TrackRouteSnapshot(
                    kind = kind,
                    url = track.candidates[track.activeIndex.coerceIn(0, track.candidates.lastIndex)],
                    generation = generation,
                    chunkBytes = track.chunkBytes,
                    expectedTotalLength = track.expectedTotalLength,
                )
            }
            track.failedInGeneration.add(failedUrl)
            val usable = track.candidates
                .filter { it !in track.failedInGeneration }
                .sortedBy(::playbackMediaCdnTier)
            if (usable.isEmpty()) return@synchronized null

            val blockedHosts = track.failedInGeneration.mapNotNull(::hostOf).toSet()
            val nextUrl = if (preferDifferentHost) {
                usable.firstOrNull { candidate -> hostOf(candidate)?.let { it !in blockedHosts } == true }
                    ?: usable.first()
            } else {
                usable.first()
            }
            track.activeIndex = track.candidates.indexOf(nextUrl).coerceAtLeast(0)
            eventFields = buildMap {
                put("track", kind.label)
                put("fromCdn", playbackCdnFamily(failedUrl))
                put("toCdn", playbackCdnFamily(nextUrl))
                put("fromRoute", playbackRouteFingerprint(failedUrl))
                put("toRoute", playbackRouteFingerprint(nextUrl))
                put("reason", reason)
                put("generation", generation)
                httpStatus?.let { put("httpStatus", it) }
            }
            TrackRouteSnapshot(
                kind = kind,
                url = nextUrl,
                generation = generation,
                chunkBytes = track.chunkBytes,
                expectedTotalLength = track.expectedTotalLength,
            )
        }
        eventFields?.let { onDiagnosticEvent("track_transparent_failover", it) }
        return nextSnapshot
    }

    /**
     * Single-flight silent playurl refresh shared by video and audio loader threads.
     * Returns true if [generation] advanced with byte-compatible fresh URLs.
     */
    @Throws(InterruptedIOException::class)
    fun tryRefreshBlocking(
        expectedGeneration: Int,
        forceOnExpired: Boolean,
        reason: String,
    ): Boolean {
        val deferred = synchronized(lock) {
            if (closed) return false
            if (generation > expectedGeneration) return true
            val existing = inFlightRefresh
            if (existing != null) {
                existing
            } else {
                val nowElapsed = nowElapsedMs()
                val cooldown = if (forceOnExpired) expiredRefreshCooldownMs else refreshCooldownMs
                if (lastRefreshAttemptElapsedMs != Long.MIN_VALUE &&
                    nowElapsed - lastRefreshAttemptElapsedMs < cooldown
                ) {
                    return false
                }
                lastRefreshAttemptElapsedMs = nowElapsed
                val created = CompletableDeferred<Boolean>()
                inFlightRefresh = created
                refreshScope.launch(Dispatchers.IO) {
                    val outcome = runCatching { refreshSource() }
                    val applied = outcome.getOrNull()?.let { applyRefreshedSource(it, reason) } ?: false
                    if (outcome.isFailure) {
                        onDiagnosticEvent(
                            "track_transparent_refresh",
                            mapOf(
                                "reason" to reason,
                                "result" to "fetch_failed",
                                "exception" to outcome.exceptionOrNull()?.javaClass?.simpleName,
                            ),
                        )
                    }
                    synchronized(lock) {
                        if (inFlightRefresh === created) inFlightRefresh = null
                    }
                    created.complete(applied)
                }
                created
            }
        }
        return try {
            runBlocking {
                withTimeoutOrNull(refreshTimeoutMs) { deferred.await() } ?: false
            }
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Playback source refresh interrupted").apply {
                initCause(interrupted)
            }
        }
    }

    /** Snapshot with the latest silently refreshed URLs for foreground-return freshness checks. */
    fun freshnessSnapshot(): Pair<BiliApiClient.PlaybackSource, Long> = synchronized(lock) {
        val latestVideo = videoTrack.candidates[videoTrack.activeIndex.coerceIn(0, videoTrack.candidates.lastIndex)]
        val latestAudio = audioTrack?.let { track ->
            track.candidates[track.activeIndex.coerceIn(0, track.candidates.lastIndex)]
        }
        initialSource.copy(
            url = latestVideo,
            audioUrl = latestAudio,
            videoBackupUrls = videoTrack.candidates.filterNot { it == latestVideo },
            audioBackupUrls = audioTrack?.candidates?.filterNot { it == latestAudio }.orEmpty(),
        ) to resolvedAtElapsedMs
    }

    fun close() {
        val pending = synchronized(lock) {
            closed = true
            inFlightRefresh.also { inFlightRefresh = null }
        }
        pending?.complete(false)
    }

    private fun applyRefreshedSource(
        refreshed: BiliApiClient.PlaybackSource,
        reason: String,
    ): Boolean {
        val nowEpoch = nowEpochMs()
        val nowElapsed = nowElapsedMs()
        var eventFields: Map<String, Any?>? = null
        val applied = synchronized(lock) {
            if (closed) return@synchronized false
            val compatible = isRefreshCompatible(refreshed)
            if (!compatible) {
                eventFields = mapOf(
                    "reason" to reason,
                    "result" to "incompatible",
                    "expectedQualityId" to initialSource.quality.id,
                    "refreshedQualityId" to refreshed.quality.id,
                    "expectedCodec" to initialSource.videoCodec.name,
                    "refreshedCodec" to refreshed.videoCodec.name,
                )
                return@synchronized false
            }
            val nextVideoCandidates = prioritizePlaybackUrls(listOf(refreshed.url) + refreshed.videoBackupUrls)
            val nextAudioCandidates = refreshed.audioUrl?.let { audioUrl ->
                prioritizePlaybackUrls(listOf(audioUrl) + refreshed.audioBackupUrls)
            }
            val hasExpiredPrimary = playbackDeadlineRemainingSec(nextVideoCandidates.firstOrNull(), nowEpoch) == 0L ||
                (audioTrack != null && playbackDeadlineRemainingSec(nextAudioCandidates?.firstOrNull(), nowEpoch) == 0L)
            if (nextVideoCandidates.isEmpty() || (audioTrack != null && nextAudioCandidates.isNullOrEmpty()) || hasExpiredPrimary) {
                eventFields = mapOf(
                    "reason" to reason,
                    "result" to if (hasExpiredPrimary) "already_expired" else "empty_routes",
                )
                return@synchronized false
            }

            videoTrack.candidates = nextVideoCandidates
            videoTrack.activeIndex = 0
            videoTrack.failedInGeneration.clear()
            videoTrack.knownUrls.addAll(nextVideoCandidates)

            if (audioTrack != null && nextAudioCandidates != null) {
                audioTrack.candidates = nextAudioCandidates
                audioTrack.activeIndex = 0
                audioTrack.failedInGeneration.clear()
                audioTrack.knownUrls.addAll(nextAudioCandidates)
            }

            generation++
            resolvedAtElapsedMs = nowElapsed
            eventFields = buildMap {
                put("reason", reason)
                put("result", "success")
                put("generation", generation)
                put("videoCdn", playbackCdnFamily(nextVideoCandidates.first()))
                playbackDeadlineRemainingSec(nextVideoCandidates.first(), nowEpoch)?.let {
                    put("videoDeadlineSec", it)
                }
                nextAudioCandidates?.firstOrNull()?.let { audioPrimary ->
                    put("audioCdn", playbackCdnFamily(audioPrimary))
                    playbackDeadlineRemainingSec(audioPrimary, nowEpoch)?.let {
                        put("audioDeadlineSec", it)
                    }
                }
            }
            true
        }
        eventFields?.let { onDiagnosticEvent("track_transparent_refresh", it) }
        return applied
    }

    private fun isRefreshCompatible(refreshed: BiliApiClient.PlaybackSource): Boolean {
        if ((audioTrack != null) != (refreshed.audioUrl != null)) return false
        if (refreshed.compatibilityFallback != initialSource.compatibilityFallback) return false
        if (refreshed.quality.id != initialSource.quality.id) return false
        if (refreshed.videoCodec != initialSource.videoCodec) return false
        if (videoTrack.signature != null &&
            refreshed.videoTrackSignature != null &&
            videoTrack.signature != refreshed.videoTrackSignature
        ) {
            return false
        }
        if (audioTrack != null &&
            audioTrack.signature != null &&
            refreshed.audioTrackSignature != null &&
            audioTrack.signature != refreshed.audioTrackSignature
        ) {
            return false
        }
        return true
    }

    private fun trackState(kind: PlaybackTrackKind): TrackState = when (kind) {
        PlaybackTrackKind.VIDEO -> videoTrack
        PlaybackTrackKind.AUDIO -> requireNotNull(audioTrack) { "Audio track requested on single-track source" }
    }

    private fun hostOf(url: String): String? = url.toHttpUrlOrNull()?.host
}

internal interface ChunkHttpHandle {
    val uriString: String?
    val responseHeaders: Map<String, List<String>>
    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    @Throws(IOException::class)
    fun close()
}

internal data class OpenedChunk(
    val handle: ChunkHttpHandle,
    val contentLength: Long,
)

internal fun interface ChunkHttpOpener {
    @Throws(IOException::class)
    fun open(url: String, position: Long, length: Long): OpenedChunk
}

internal class NonRetryableStreamMismatchException(message: String) : IOException(message)

/**
 * Pure JVM-testable chunked byte-range reader backed by [ResilientMediaTrackSession].
 * Converts an unbounded stream into bounded HTTP Range chunks so idle/long-lived CDN streams
 * never accumulate reset timeouts, and performs single-track backup failover and silent URL
 * refreshes transparently across chunk boundaries and mid-chunk disconnects.
 */
@OptIn(UnstableApi::class)
internal class ResilientChunkedTrackReader(
    private val session: ResilientMediaTrackSession,
    private val opener: ChunkHttpOpener,
    private val httpStatusExtractor: (Throwable) -> Int? = ::defaultHttpStatusCode,
) {
    private var activeTrack: PlaybackTrackKind? = null
    private var activeRoute: TrackRouteSnapshot? = null
    private var activeHandle: ChunkHttpHandle? = null
    private var currentPosition: Long = 0L
    private var requestedEndPosition: Long = C.LENGTH_UNSET.toLong()
    private var totalLength: Long = C.LENGTH_UNSET.toLong()
    private var chunkRemaining: Long = C.LENGTH_UNSET.toLong()
    private var chunkingEnabled: Boolean = true
    private var midChunkFailures: Int = 0
    private var prematureEofRetries: Int = 0
    private val closed = AtomicBoolean(false)

    val currentUriString: String?
        get() = activeHandle?.uriString ?: activeRoute?.url

    val responseHeaders: Map<String, List<String>>
        get() = activeHandle?.responseHeaders.orEmpty()

    @Throws(IOException::class)
    fun open(trackKind: PlaybackTrackKind, position: Long, length: Long): Long {
        closeActiveHandle()
        closed.set(false)
        activeTrack = trackKind
        activeRoute = null
        currentPosition = position
        requestedEndPosition = if (length == C.LENGTH_UNSET.toLong()) {
            C.LENGTH_UNSET.toLong()
        } else {
            position + length
        }
        totalLength = session.currentRoute(trackKind).expectedTotalLength
        chunkRemaining = C.LENGTH_UNSET.toLong()
        chunkingEnabled = true
        midChunkFailures = 0
        prematureEofRetries = 0

        if (overallRemaining() == 0L) {
            return 0L
        }
        openChunkAtCurrentPosition(allowProactiveRefresh = true)
        return overallRemaining()
    }

    @Throws(IOException::class)
    fun read(buffer: ByteArray, offset: Int, readLength: Int): Int {
        if (readLength == 0) return 0
        while (true) {
            checkNotCancelled()
            val remaining = overallRemaining()
            if (remaining == 0L) return C.RESULT_END_OF_INPUT

            if (activeHandle == null || (chunkingEnabled && chunkRemaining == 0L)) {
                closeActiveHandle()
                openChunkAtCurrentPosition(allowProactiveRefresh = true)
                if (overallRemaining() == 0L) return C.RESULT_END_OF_INPUT
            }

            val handle = activeHandle ?: return C.RESULT_END_OF_INPUT
            var toRead = readLength
            if (remaining != C.LENGTH_UNSET.toLong() && remaining < toRead) {
                toRead = remaining.toInt()
            }
            if (chunkingEnabled && chunkRemaining != C.LENGTH_UNSET.toLong() && chunkRemaining < toRead) {
                toRead = chunkRemaining.toInt()
            }
            if (toRead <= 0) return C.RESULT_END_OF_INPUT

            val bytesRead = try {
                handle.read(buffer, offset, toRead)
            } catch (error: IOException) {
                if (isCancellationError(error)) {
                    closeActiveHandle()
                    throw error
                }
                closeActiveHandle()
                if (!chunkingEnabled) throw error
                midChunkFailures++
                if (midChunkFailures > MAX_MID_CHUNK_FAILURES) throw error
                val failedRoute = activeRoute ?: throw error
                val recovered = recoverAfterFailure(failedRoute, error, refreshedAlready = false)
                if (!recovered) throw error
                continue
            }

            if (bytesRead > 0) {
                currentPosition += bytesRead
                if (chunkRemaining != C.LENGTH_UNSET.toLong()) {
                    chunkRemaining = (chunkRemaining - bytesRead).coerceAtLeast(0L)
                }
                midChunkFailures = 0
                prematureEofRetries = 0
                return bytesRead
            }

            if (bytesRead == C.RESULT_END_OF_INPUT) {
                closeActiveHandle()
                if (!chunkingEnabled) return C.RESULT_END_OF_INPUT
                val stillMore = overallRemaining().let { it == C.LENGTH_UNSET.toLong() || it > 0L }
                if (!stillMore) return C.RESULT_END_OF_INPUT
                if (chunkRemaining == 0L) {
                    continue
                }
                // Upstream closed mid-chunk before delivering the requested range.
                prematureEofRetries++
                if (prematureEofRetries > MAX_PREMATURE_EOF_RETRIES) {
                    throw EOFException("Premature EOF at byte $currentPosition/$totalLength")
                }
                val failedRoute = activeRoute
                    ?: throw EOFException("Premature EOF at byte $currentPosition/$totalLength")
                val eof = EOFException("Premature EOF at byte $currentPosition/$totalLength")
                if (!recoverAfterFailure(failedRoute, eof, refreshedAlready = false)) {
                    throw eof
                }
                continue
            }
        }
    }

    @Throws(IOException::class)
    fun close() {
        closed.set(true)
        closeActiveHandle()
        activeTrack = null
        activeRoute = null
    }

    @Throws(IOException::class)
    private fun openChunkAtCurrentPosition(allowProactiveRefresh: Boolean) {
        val kind = requireNotNull(activeTrack) { "Track reader is not open" }
        val maxAttempts = (session.candidateCount(kind) + 3).coerceIn(4, 8)
        var refreshedOnFailure = false
        var lastError: IOException? = null

        for (attempt in 0 until maxAttempts) {
            checkNotCancelled()
            var route = session.currentRoute(kind)
            if (allowProactiveRefresh && session.needsProactiveRefresh(route)) {
                if (session.tryRefreshBlocking(route.generation, forceOnExpired = false, reason = "proactive_deadline")) {
                    route = session.currentRoute(kind)
                }
            }

            val desiredLength = nextChunkLength(route.chunkBytes)
            if (desiredLength == 0L) return

            try {
                val opened = opener.open(route.url, currentPosition, desiredLength)
                val rangeInfo = parseContentRange(opened.handle.responseHeaders)
                if (rangeInfo != null) {
                    val observedTotal = rangeInfo.totalLength
                    if (observedTotal != null) {
                        if (!session.recordOrVerifyTotalLength(kind, observedTotal)) {
                            opened.handle.close()
                            throw NonRetryableStreamMismatchException(
                                "Refreshed media size changed from ${route.expectedTotalLength} to $observedTotal",
                            )
                        }
                        totalLength = observedTotal
                    }
                    chunkingEnabled = true
                    chunkRemaining = when {
                        opened.contentLength != C.LENGTH_UNSET.toLong() -> opened.contentLength
                        rangeInfo.end >= rangeInfo.start -> rangeInfo.end - rangeInfo.start + 1L
                        else -> C.LENGTH_UNSET.toLong()
                    }
                } else {
                    // Server ignored Range and returned the full stream from position 0 (200 OK).
                    chunkingEnabled = false
                    if (currentPosition == 0L && opened.contentLength != C.LENGTH_UNSET.toLong()) {
                        if (!session.recordOrVerifyTotalLength(kind, opened.contentLength)) {
                            opened.handle.close()
                            throw NonRetryableStreamMismatchException(
                                "Refreshed full stream size changed from ${route.expectedTotalLength} to ${opened.contentLength}",
                            )
                        }
                        totalLength = opened.contentLength
                    }
                    chunkRemaining = opened.contentLength
                }
                activeRoute = route
                activeHandle = opened.handle
                return
            } catch (mismatch: NonRetryableStreamMismatchException) {
                throw mismatch
            } catch (error: IOException) {
                if (isCancellationError(error)) throw error
                val status = httpStatusExtractor(error)
                if (status == 416) throw error
                lastError = error
                val recovered = recoverAfterFailure(
                    failedRoute = route,
                    error = error,
                    refreshedAlready = refreshedOnFailure,
                )
                if (!recovered) throw error
                if (session.currentRoute(kind).generation > route.generation) {
                    refreshedOnFailure = true
                }
            }
        }
        throw lastError ?: IOException("Exhausted chunk open attempts for track ${kind.label}")
    }

    @Throws(InterruptedIOException::class)
    private fun recoverAfterFailure(
        failedRoute: TrackRouteSnapshot,
        error: IOException,
        refreshedAlready: Boolean,
    ): Boolean {
        val status = httpStatusExtractor(error)
        if (status == 403 && session.isUrlExpired(failedRoute.url)) {
            return if (refreshedAlready) {
                false
            } else {
                session.tryRefreshBlocking(
                    expectedGeneration = failedRoute.generation,
                    forceOnExpired = true,
                    reason = "expired_403",
                )
            }
        }

        val reason = when {
            status != null -> "http_$status"
            error is SocketTimeoutException -> "socket_timeout"
            else -> error.javaClass.simpleName
        }
        val backup = session.selectNextBackup(
            kind = failedRoute.kind,
            failedUrl = failedRoute.url,
            failedGeneration = failedRoute.generation,
            preferDifferentHost = true,
            reason = reason,
            httpStatus = status,
        )
        if (backup != null) return true

        if (!refreshedAlready && shouldRefreshWhenBackupsExhausted(status, error)) {
            return session.tryRefreshBlocking(
                expectedGeneration = failedRoute.generation,
                forceOnExpired = false,
                reason = "backups_exhausted",
            )
        }
        return false
    }

    private fun shouldRefreshWhenBackupsExhausted(status: Int?, error: IOException): Boolean = when {
        status == 403 || status == 503 || status == 504 || status == 567 -> true
        status != null && status >= 500 -> true
        error is SocketTimeoutException || error is EOFException -> true
        else -> true
    }

    private fun nextChunkLength(chunkBytes: Long): Long {
        val remaining = overallRemaining()
        return when {
            remaining == 0L -> 0L
            remaining == C.LENGTH_UNSET.toLong() -> chunkBytes
            else -> minOf(chunkBytes, remaining)
        }
    }

    private fun overallRemaining(): Long {
        val effectiveEnd = when {
            requestedEndPosition != C.LENGTH_UNSET.toLong() && totalLength != C.LENGTH_UNSET.toLong() ->
                minOf(requestedEndPosition, totalLength)
            requestedEndPosition != C.LENGTH_UNSET.toLong() -> requestedEndPosition
            totalLength != C.LENGTH_UNSET.toLong() -> totalLength
            else -> return C.LENGTH_UNSET.toLong()
        }
        return (effectiveEnd - currentPosition).coerceAtLeast(0L)
    }

    private fun isCancellationError(error: IOException): Boolean {
        if (closed.get() || Thread.currentThread().isInterrupted) return true
        return generateSequence<Throwable>(error) { it.cause }
            .take(8)
            .any { it is InterruptedIOException && it !is SocketTimeoutException }
    }

    @Throws(InterruptedIOException::class)
    private fun checkNotCancelled() {
        if (closed.get() || Thread.currentThread().isInterrupted) {
            throw InterruptedIOException("Media data source closed or interrupted")
        }
    }

    private fun closeActiveHandle() {
        val handle = activeHandle
        activeHandle = null
        if (handle != null) {
            runCatching { handle.close() }
        }
    }
}

internal data class ContentRangeInfo(
    val start: Long,
    val end: Long,
    val totalLength: Long?,
)

internal fun parseContentRange(headers: Map<String, List<String>>): ContentRangeInfo? {
    val raw = headers.entries
        .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
        ?.value
        ?.firstOrNull()
        ?.trim()
        ?: return null
    if (!raw.startsWith("bytes ", ignoreCase = true)) return null
    val spec = raw.substring(6).trim()
    val slash = spec.indexOf('/')
    if (slash <= 0) return null
    val rangePart = spec.substring(0, slash).trim()
    val totalPart = spec.substring(slash + 1).trim()
    val dash = rangePart.indexOf('-')
    if (dash <= 0) return null
    val start = rangePart.substring(0, dash).toLongOrNull() ?: return null
    val end = rangePart.substring(dash + 1).toLongOrNull() ?: return null
    if (start < 0L || end < start) return null
    val total = if (totalPart == "*") null else totalPart.toLongOrNull()?.takeIf { it > end }
    return ContentRangeInfo(start = start, end = end, totalLength = total)
}

@OptIn(UnstableApi::class)
private fun defaultHttpStatusCode(error: Throwable): Int? =
    generateSequence(error) { it.cause }
        .take(16)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()
        ?.responseCode

/**
 * Media3 [DataSource] adapter that routes tracked VOD media URLs through [ResilientChunkedTrackReader]
 * while passing any untracked URI straight to the underlying [HttpDataSource].
 */
@OptIn(UnstableApi::class)
internal class ResilientBiliMediaDataSource(
    private val upstreamFactory: HttpDataSource.Factory,
    private val session: ResilientMediaTrackSession,
) : DataSource {
    private val transferListeners = mutableListOf<TransferListener>()
    private var passthroughDataSource: HttpDataSource? = null
    private var activeReader: ResilientChunkedTrackReader? = null

    class Factory(
        private val upstreamFactory: HttpDataSource.Factory,
        private val session: ResilientMediaTrackSession,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ResilientBiliMediaDataSource(upstreamFactory, session)
    }

    override fun addTransferListener(transferListener: TransferListener) {
        if (transferListener !in transferListeners) {
            transferListeners.add(transferListener)
        }
        passthroughDataSource?.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        val rawUri = dataSpec.uri.toString()
        val trackKind = session.resolveTrack(rawUri)
        if (trackKind == null) {
            val direct = createUpstream()
            passthroughDataSource = direct
            return direct.open(dataSpec)
        }
        val opener = ChunkHttpOpener { url, position, length ->
            val upstream = createUpstream()
            val chunkSpec = dataSpec.buildUpon()
                .setUri(url.toUri())
                .setPosition(position)
                .setLength(length)
                .build()
            try {
                val returnedLength = upstream.open(chunkSpec)
                OpenedChunk(
                    handle = Media3ChunkHttpHandle(upstream),
                    contentLength = returnedLength,
                )
            } catch (error: IOException) {
                runCatching { upstream.close() }
                throw error
            }
        }
        val reader = ResilientChunkedTrackReader(session = session, opener = opener)
        activeReader = reader
        return reader.open(trackKind, dataSpec.position, dataSpec.length)
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        passthroughDataSource?.let { return it.read(buffer, offset, length) }
        return activeReader?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
    }

    override fun getUri(): Uri? {
        passthroughDataSource?.let { return it.uri }
        return activeReader?.currentUriString?.toUri()
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        passthroughDataSource?.let { return it.responseHeaders }
        return activeReader?.responseHeaders.orEmpty()
    }

    @Throws(IOException::class)
    override fun close() {
        val direct = passthroughDataSource
        passthroughDataSource = null
        val reader = activeReader
        activeReader = null
        var firstError: IOException? = null
        if (direct != null) {
            try {
                direct.close()
            } catch (error: IOException) {
                firstError = error
            }
        }
        if (reader != null) {
            try {
                reader.close()
            } catch (error: IOException) {
                if (firstError == null) firstError = error
            }
        }
        if (firstError != null) throw firstError
    }

    private fun createUpstream(): HttpDataSource =
        upstreamFactory.createDataSource().apply {
            transferListeners.forEach(::addTransferListener)
        }

    private class Media3ChunkHttpHandle(
        private val upstream: HttpDataSource,
    ) : ChunkHttpHandle {
        override val uriString: String?
            get() = upstream.uri?.toString()

        override val responseHeaders: Map<String, List<String>>
            get() = upstream.responseHeaders

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            upstream.read(buffer, offset, length)

        override fun close() = upstream.close()
    }
}
