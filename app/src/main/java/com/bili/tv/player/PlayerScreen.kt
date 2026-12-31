package com.bili.tv.player

import com.bili.tv.diagnostics.diagnosticPreviewKey as onPreviewKeyEvent
import com.bili.tv.diagnostics.DiagnosticLaunchedEffect as LaunchedEffect
import com.bili.tv.ui.components.requestFocusConfirmed
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.bili.tv.data.AudioTrackMode
import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliAuthStore
import com.bili.tv.data.BiliHttpClient
import com.bili.tv.data.BiliPlaybackProgressStore
import com.bili.tv.data.PlaybackReportEventType
import com.bili.tv.data.PlaybackSyncRepository
import com.bili.tv.data.BiliSettings
import com.bili.tv.data.BiliSettingsStore
import com.bili.tv.data.PlaybackProfile
import com.bili.tv.data.SubtitleFontSize
import com.bili.tv.data.toBiliSettings
import com.bili.tv.data.DanmakuFontSize
import com.bili.tv.data.DanmakuSpeed
import com.bili.tv.data.DanmakuWindow
import com.bili.tv.data.LiveDanmakuClient
import com.bili.tv.data.LiveDanmakuEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import com.bili.tv.data.PlaybackEndBehavior
import com.bili.tv.data.VideoCodec
import com.bili.tv.diagnostics.DiagnosticLogger
import com.bili.tv.model.VideoItem
import com.bili.tv.model.usableBvid
import com.bili.tv.ui.components.BiliLoadingIndicator
import com.bili.tv.ui.components.TimeCapsule
import com.bili.tv.ui.screens.DetailScreen
import com.bili.tv.ui.theme.BiliBackground
import com.bili.tv.ui.theme.BiliPink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil

private const val PLAYER_BACK_CONFIRM_WINDOW_MS = 2_000L
private const val RESUME_RESTART_DOUBLE_LEFT_WINDOW_MS = 650L
private const val RESUME_PROMPT_DURATION_MS = 4_000L
// Hidden-controls ±10s commit-result HUD: after the KeyUp/auto-commit seek the final target
// snapshot stays on screen this long before the ~200ms fade-out begins.
private const val PREVIEW_RESULT_HOLD_MS = 1_500L
private const val PLAYBACK_STALL_OBSERVATION_MS = 10_000L
private const val PLAYBACK_STALL_BUFFER_PROGRESS_MS = 5_000L
private const val VOD_MEDIA_CONNECT_TIMEOUT_SECONDS = 6L
private const val VOD_MEDIA_READ_TIMEOUT_SECONDS = 8L
private const val LIVE_MEDIA_CONNECT_TIMEOUT_SECONDS = 8L
private const val LIVE_MEDIA_READ_TIMEOUT_SECONDS = 12L
private const val COMPATIBILITY_ROUTE_LOOKUP_MS = 8_000L
// A recovery budget is only meant to bound a burst of failures. After this much continuous
// playback the earlier failure is history, so a later independent failure must get a fresh
// backup/refresh/downgrade cycle instead of inheriting the old count.
private const val STABLE_PLAYBACK_RECOVERY_RESET_MS = 60_000L
internal const val MAX_AUTOMATIC_STALL_RECOVERIES = 3
internal const val DANMAKU_SCROLL_DURATION_MS = 9_000L
// Fixed danmaku (mode 4/5) keep a stable centered lifetime independent of the scroll speed.
internal const val DANMAKU_FIXED_DURATION_MS = 4_000L
internal const val DANMAKU_HORIZONTAL_GAP_DP = 24f
internal const val DANMAKU_VERTICAL_GAP_DP = 6f

internal enum class PlaybackStallRecoveryAction {
    SWITCH_BACKUP,
    REFRESH_SOURCE,
    DOWNGRADE_QUALITY,
    GIVE_UP,
}

internal fun playbackStallRecoveryAction(
    recoveryCount: Int,
    hasBackupUrl: Boolean,
    hasLowerQuality: Boolean,
    canUseCompatibility: Boolean = false,
    failedTrackExhausted: Boolean = false,
): PlaybackStallRecoveryAction = when {
    recoveryCount >= MAX_AUTOMATIC_STALL_RECOVERIES -> PlaybackStallRecoveryAction.GIVE_UP
    recoveryCount == 0 && hasBackupUrl -> PlaybackStallRecoveryAction.SWITCH_BACKUP
    failedTrackExhausted && canUseCompatibility && recoveryCount >= 1 ->
        PlaybackStallRecoveryAction.GIVE_UP
    recoveryCount <= 1 -> PlaybackStallRecoveryAction.REFRESH_SOURCE
    hasLowerQuality -> PlaybackStallRecoveryAction.DOWNGRADE_QUALITY
    else -> PlaybackStallRecoveryAction.GIVE_UP
}

internal fun shouldReportResolveFailure(error: Throwable): Boolean =
    error !is CancellationException

/**
 * The budget prevents rapid recovery loops; it must not leak into an unrelated failure after
 * minutes of healthy playback. READY alone is not enough because it is reached immediately after
 * a recovery; only a continuous stable interval counts.
 */
internal fun shouldResetStallRecovery(
    recoveryCount: Int,
    isPlaying: Boolean,
    buffering: Boolean,
    hasError: Boolean,
): Boolean = recoveryCount > 0 && isPlaying && !buffering && !hasError

internal fun playbackBufferMadeProgress(
    previousPositionMs: Long,
    currentPositionMs: Long,
    previousBufferedPositionMs: Long,
    currentBufferedPositionMs: Long,
): Boolean =
    currentPositionMs - previousPositionMs >= 1_000L ||
        currentBufferedPositionMs - previousBufferedPositionMs >= PLAYBACK_STALL_BUFFER_PROGRESS_MS

internal fun danmakuLaneReleaseTimeMs(
    previousStartTimeMs: Long,
    previousTextWidthPx: Float,
    nextTextWidthPx: Float,
    viewportWidthPx: Int,
    sameDirection: Boolean,
    scrollDurationMs: Long = DANMAKU_SCROLL_DURATION_MS,
    horizontalGapPx: Float = 0f,
): Long {
    val duration = scrollDurationMs.coerceAtLeast(1L)
    if (!sameDirection) return previousStartTimeMs + duration
    val viewport = viewportWidthPx.coerceAtLeast(1).toDouble()
    val previousWidth = previousTextWidthPx.coerceAtLeast(0f).toDouble()
    val nextWidth = nextTextWidthPx.coerceAtLeast(0f).toDouble()
    val gap = horizontalGapPx.coerceAtLeast(0f).toDouble()
    val previousClearsEntrance = (previousWidth + gap) / (viewport + previousWidth)
    val nextDoesNotCatchUp = (nextWidth + gap) / (viewport + nextWidth)
    val safeDelay = ceil(duration * maxOf(previousClearsEntrance, nextDoesNotCatchUp))
        .toLong()
        .coerceIn(0L, duration)
    return previousStartTimeMs + safeDelay
}

/**
 * Half-open visibility window [start, start + duration): a danmaku is drawn only while its age
 * is in [0, duration). At age == duration it is dropped — the same instant
 * [DanmakuPlacementEngine] frees the lane (fixed: startTimeMs + fixedDurationMs; scroll:
 * startTimeMs + safeDelay with safeDelay <= scrollDurationMs), so one frame never shows both the
 * outgoing danmaku and its lane replacement. age == 0 (just placed) is still visible.
 */
internal fun danmakuIsVisible(ageMs: Long, durationMs: Long): Boolean =
    ageMs in 0L until durationMs

/**
 * Real seeks are reported by Player.Listener. This fallback only catches an unreported backwards
 * jump; a large forward frame gap is ordinary dropped-frame/main-thread jank on slower TVs and
 * must not reset the danmaku timeline.
 */
internal fun danmakuNeedsFallbackTimelineReset(
    previousPositionMs: Long,
    currentPositionMs: Long,
): Boolean = previousPositionMs != Long.MIN_VALUE &&
    currentPositionMs < previousPositionMs - SEEK_RESET_THRESHOLD_MS

/**
 * Merges the archive-detail enrichment back onto the original entry. History/favorites entries
 * carry the cid of the exact part the user watched, while the detail endpoint only reports the
 * FIRST part's cid; the original cid must win so the player never silently rewinds to part 1.
 * When the entry carried no cid (feed/dynamic/search) the enriched default is kept. Progress,
 * duration, watch time, history-key and an explicit card/episode cover always come from the
 * original entry when present. PGC detail enrichment carries the season poster; replacing the
 * selected episode's landscape cover with it would make the immediate local history row differ
 * from the server history until the app is restarted.
 */
internal fun mergePlaybackEnrichment(original: VideoItem, enriched: VideoItem?): VideoItem {
    val detail = enriched ?: original
    return detail.copy(
        coverUrl = original.coverUrl.ifBlank { detail.coverUrl },
        cid = original.cid.takeIf { it > 0L } ?: detail.cid,
        progressSeconds = original.progressSeconds.takeIf { it > 0L } ?: detail.progressSeconds,
        durationSeconds = original.durationSeconds.takeIf { it > 0L } ?: detail.durationSeconds,
        watchedAt = original.watchedAt.takeIf { it > 0L } ?: detail.watchedAt,
        historyKey = original.historyKey.ifBlank { detail.historyKey },
    )
}

/**
 * Carries the calling-context playback fields from [context] onto the chosen playlist [part].
 * Playlist entries are freshly fetched and only carry part identity (cid/title/page), so without
 * this a history entry that pinned a part would silently start from 0 whenever the remote resume
 * lookup is unavailable or timed out.
 *
 * The merge is cid-aware because [context] may describe a DIFFERENT part than the one selected
 * for playback: ordinary feed/popular/dynamic entries carry only the FIRST part's cid and
 * duration, while a remote resume can point at a later part. Leaking that context onto the later
 * part would apply part 1's duration to part 2 (breaking near-end checks, the progress UI and
 * danmaku segmenting) and would replay part 1's local progress as part 2's start position.
 * History fields (progress, watch time, history key) therefore ride along only when [context]
 * describes the same part as [part]; otherwise the part keeps its own values. The sole exception
 * is [VideoItem.durationSeconds]: when the part has no usable duration of its own, the context's
 * value is still adopted as a better-than-nothing default.
 */
internal fun withPlaybackContext(part: VideoItem, context: VideoItem): VideoItem {
    val samePart = part.cid == context.cid
    val partHasDuration = part.durationSeconds > 0L
    return part.copy(
        progressSeconds = if (samePart) {
            context.progressSeconds.takeIf { it > 0L } ?: part.progressSeconds
        } else {
            part.progressSeconds
        },
        durationSeconds = if (samePart || !partHasDuration) {
            context.durationSeconds.takeIf { it > 0L } ?: part.durationSeconds
        } else {
            part.durationSeconds
        },
        watchedAt = if (samePart) {
            context.watchedAt.takeIf { it > 0L } ?: part.watchedAt
        } else {
            part.watchedAt
        },
        historyKey = if (samePart) {
            context.historyKey.ifBlank { part.historyKey }
        } else {
            part.historyKey
        },
    )
}

/**
 * Picks the exact part to play. [requestedCid] is the cid the entry carried before enrichment
 * (0 when it never pinned a part). [partPinned] is the call-site signal that the cid is a true
 * part lock — the user watched that exact part (history entry) or explicitly picked it (episode
 * tap). Ordinary feed/popular/dynamic archive entries also carry a cid, but it is only the FIRST
 * part's cid, so it must NOT veto a remote resume that points at a later part.
 *
 * When pinned, the requested cid is the strongest signal: the matching playlist entry is used
 * when present, otherwise the merged entry keeps the original cid so the playurl still resolves
 * the requested part — even when the resume lookup was unavailable or timed out. When not pinned,
 * a remote resume pointing at a later part wins over the first-part cid; without a resume the
 * entry's own cid is preferred when it exists in the playlist, otherwise the first playlist part
 * (or the merged entry when there is no playlist at all).
 *
 * The chosen playlist part supplies the playback identity (cid/title/page) while the calling
 * context's history fields (progress, duration, watch time, history key) ride along via
 * [withPlaybackContext] — but only when the context describes that same part. A part switch to a
 * different cid keeps the part's own duration and never replays the other part's local progress.
 */
internal fun selectPlaybackPart(
    requestedCid: Long,
    detailed: VideoItem,
    playlist: List<VideoItem>,
    resumeCid: Long,
    partPinned: Boolean = false,
): VideoItem = when {
    partPinned && requestedCid > 0L ->
        playlist.firstOrNull { it.cid == requestedCid }
            ?.let { withPlaybackContext(it, detailed) }
            ?: detailed
    playlist.size > 1 && resumeCid > 0L ->
        withPlaybackContext(playlist.firstOrNull { it.cid == resumeCid } ?: playlist.first(), detailed)
    requestedCid > 0L ->
        playlist.firstOrNull { it.cid == requestedCid }
            ?.let { withPlaybackContext(it, detailed) }
            ?: detailed
    playlist.isNotEmpty() -> withPlaybackContext(playlist.first(), detailed)
    else -> detailed
}

/**
 * Decides whether a "play next" target pins the requested part. The next target of the player
 * toolbar / autoplay is the following entry of the current playlist when one exists: that entry
 * carries the exact cid of the part the user asked to play next, so it must be pinned
 * (explicitPart = true) or a remote resume could jump to a different part. When the current
 * video is single-part, the next target is a related recommendation that only carries the FIRST
 * part's cid; it stays unpinned (false) so the resume lookup may still pick the exact part.
 */
internal fun nextPlaybackExplicitPart(nextInPlaylist: VideoItem?): Boolean = nextInPlaylist != null

internal fun playbackStartPositionMs(
    startFromBeginning: Boolean,
    selectedPositionMs: Long,
    localPositionMs: Long,
    remotePositionMs: Long?,
    authoritativePositionMs: Long? = null,
): Long = if (startFromBeginning) {
    0L
} else if (authoritativePositionMs != null) {
    authoritativePositionMs.coerceAtLeast(0L)
} else if (remotePositionMs != null) {
    // A smaller remote position is still newer when another device seeked backwards. Never use
    // maxOf here: position magnitude is not a freshness/version indicator, and zero is a valid
    // cloud checkpoint when the server explicitly returned it.
    remotePositionMs.coerceAtLeast(0L)
} else {
    // No cloud snapshot was available. Prefer the position carried by the selected card and use
    // the TV-local store only as a fallback for a missing/failed cloud lookup.
    selectedPositionMs.takeIf { it > 0L }?.coerceAtLeast(0L)
        ?: localPositionMs.coerceAtLeast(0L)
}

/**
 * Immutable presentation state for the "play next" status card shown during the last five
 * seconds of a video: the next item's [title] and the fixed-width [seconds] countdown (5..1).
 * The card's secondary label is the fixed "接下来播放" caption rendered structurally by the UI,
 * and the numeric countdown is stored as an Int so ticks never resize the card or re-parse text.
 */
internal data class NextUpPresentation(
    val title: String,
    val seconds: Int,
)

/**
 * Display title of the next target: the stored title trimmed only for display, falling back to
 * 下一个视频 when blank. PGC episode and UGC part titles are kept exactly as stored — no guessed
 * episode/P numbering is invented.
 */
internal fun nextUpTitle(nextVideo: VideoItem): String =
    nextVideo.title.trim().ifBlank { "下一个视频" }

/** Formats one compact line for PGC playback while keeping UGC titles unchanged. */
internal data class PlayerTitlePresentation(
    val text: String,
)

internal fun playerTitlePresentation(video: VideoItem): PlayerTitlePresentation {
    val title = video.title.trim()
    if (!video.isPgc && video.seasonId <= 0L) {
        return PlayerTitlePresentation(text = title)
    }

    val subtitle = video.subtitle.trim()
    if (subtitle.isNotBlank()) {
        val exactSuffix = " · $subtitle"
        if (title.endsWith(exactSuffix)) {
            return PlayerTitlePresentation(text = title)
        }
        return PlayerTitlePresentation(text = listOf(title, subtitle).filter(String::isNotBlank).joinToString(" · "))
    }

    return PlayerTitlePresentation(text = title)
}

/**
 * Countdown seconds (5..1, ceil) for the auto-play-next capsule, or null when the countdown must
 * stay hidden — preserving the current visibility semantics exactly: the capsule only appears
 * while playing with a valid positive duration and between 1 and 5000ms remaining.
 */
internal fun nextUpCountdownSeconds(
    remainingMs: Long,
    playing: Boolean,
    durationMs: Long,
): Int? {
    if (!playing || durationMs <= 0L) return null
    if (remainingMs <= 0L || remainingMs > 5_000L) return null
    return ((remainingMs + 999L) / 1000L).toInt().coerceIn(1, 5)
}

/**
 * Decides whether a late subtitle-cues response may still commit into player state. Returns true
 * only for the LATEST request that still belongs to the CURRENT video identity and the CURRENTLY
 * selected track: [requestToken] must equal [currentToken] (every manual selection — including
 * closing subtitles — bumps the token, so stale requests are invalidated), the requested track
 * must still be the selected one ([currentTrackId] == [requestTrackId]; null means subtitles
 * were closed), and the request must originate from the current [video.id] ([requestVideoId] ==
 * [currentVideoId]). This guards both the fast manual track switching race and the video.id
 * switch race where an old request can arrive after a newer selection / a different video has
 * already reset the state.
 */
internal fun canCommitSubtitleCues(
    requestVideoId: String,
    requestTrackId: String,
    requestToken: Int,
    currentVideoId: String,
    currentTrackId: String?,
    currentToken: Int,
): Boolean =
    requestVideoId == currentVideoId &&
        requestToken == currentToken &&
        currentTrackId == requestTrackId

/**
 * Decides whether the resolve pipeline must fetch the fallback playlist via
 * [BiliApiClient.playerPlaylist] BEFORE the first source/part selection. Returns true only when
 * the SINGLE [BiliApiClient.resolveArchive] request failed ([archiveResolveFailed]) — the part
 * collection is then empty at selection time — and a remote resume points at a part that
 * [selectPlaybackPart] could not honor without the playlist. A resume cid rides for free when a
 * pinned part ([partPinned]) already carries exactly that cid ([requestedCid]): pinned parts
 * always resolve their exact part without a playlist, and pinned priority over a DIFFERENT resume
 * cid is preserved by design, so neither case needs the fetch. Without the playlist a non-pinned
 * resume (or a pinned entry carrying no cid) would silently fall back to the original/first part,
 * and the after-ready [needsPlayerPlaylistAfterReady] retry only fills the UI list — it never
 * re-selects or restarts the resumed part — so the fallback is fetched here, before the source.
 * Successful archive resolves (and non-archive entries) never fetch: the single-request success
 * path stays untouched.
 */
internal fun needsFallbackPlaylistBeforeSource(
    archiveResolveFailed: Boolean,
    resumeCid: Long,
    requestedCid: Long,
    partPinned: Boolean,
): Boolean = archiveResolveFailed && resumeCid > 0L && (!partPinned || requestedCid <= 0L)

/**
 * Decides whether the resolved player must fetch the part playlist again once playback is
 * established. Returns false — reuse the already-resolved collection — ONLY when the entry is
 * UGC and a SINGLE [BiliApiClient.resolveArchive] request actually produced that collection
 * ([archivePlaylistResolved]), or when the pre-source fallback fetch
 * ([needsFallbackPlaylistBeforeSource]) already produced it ([fallbackPlaylistFetched]); reusing
 * it avoids a duplicate /x/web-interface/view request on the success path. Returns true — retry
 * via [BiliApiClient.playerPlaylist] — when the archive resolve FAILED without a pre-source
 * fallback (the resolved collection then collapsed to the single fallback entry, which would
 * otherwise permanently hide the 分P list), or when the entry never resolved as archive (PGC /
 * direct-URL / bvid-less), which always uses the dedicated playerPlaylist lookup.
 */
internal fun needsPlayerPlaylistAfterReady(
    isUgc: Boolean,
    archivePlaylistResolved: Boolean,
    fallbackPlaylistFetched: Boolean = false,
): Boolean = !(isUgc && archivePlaylistResolved) && !fallbackPlaylistFetched

/**
 * Unified gate deciding whether an entry resolves as an archive (UGC) through a SINGLE
 * [BiliApiClient.resolveArchive] request (detail enrichment + part playlist from one
 * /x/web-interface/view payload). It mirrors resolveArchive's own usable-bvid check
 * ([VideoItem.usableBvid]) so an entry whose [VideoItem.bvid] is blank but whose [VideoItem.id]
 * starts with "BV" is still routed into resolveArchive — never into the videoDetail fallback,
 * which returns no playlist and would silently disable multipart/resume.
 */
internal fun VideoItem.isArchiveResolvable(): Boolean =
    videoUrl.isBlank() && !isPgc && seasonId <= 0L && usableBvid.isNotBlank()

/**
 * 播放设置会话的稳定 key：由进入播放器时定格的 entryProfile 快照决定。
 *
 * 同一播放入口（video + explicitPart）内 profile 运行中变化（播放中切换账号）不改变
 * entryProfile（不热替换），因此 key 不变、会话保留；形成新入口且 profile 快照变化时
 * key 变化，PlayerScreen 以该 key 同时键控 loadedSettings 与全部会话默认状态，同步进入
 * loading/重置并用新 profile 偏好初始化，绝不短暂沿用上一个 profile。
 */
internal fun playbackSettingsSessionKey(entryProfile: PlaybackProfile): String =
    entryProfile.storageId

/**
 * Stable identity of the playback target [PlayerScreen] is asked to resolve and play. Two
 * invocations that share the same target reuse the already-resolved source/playlist/part state;
 * a target change discards that state and resolves from scratch. The identity therefore contains
 * exactly the inputs the resolve pipeline (resolveArchive / videoDetail / playerPlaylist /
 * playbackResume / playSource / selectPlaybackPart) reads off the original [VideoItem] that
 * can change the chosen source, endpoint, part or start position:
 *
 *  - [videoId], [bvid], [aid] — route identity and the bvid/aid consumed by the playurl,
 *    playlist, resume and PGC-playurl endpoints (bvid also doubles as the id fallback when the
 *    entry carries no bvid);
 *  - [cid], [explicitPart], [watchedAt], [progressSeconds], [historyKey] — the requested part and
 *    the part-lock signal: true history entries (recorded watch time / progress / history key)
 *    and user-explicit selections pin the requested cid while plain feed entries do not, so the
 *    same id/cid with a different lock must not share an identity. progress/duration also feed
 *    the resolved start position;
 *  - [videoUrl] — a direct URL rewrites every branch: no detail/playlist/resume lookup and the
 *    URL itself becomes the source;
 *  - [isPgc], [seasonId], [epId] — the PGC branch decisions: detail/playlist endpoint, playurl
 *    entitlement cookies, referer and the ep_id/season_id/avid parameters;
 *  - [durationSeconds] — rides into the resolved part's duration and the start-position clamp
 *    whenever the selected part carries no duration of its own.
 *
 * Display/metadata-only fields (title, cover, views, publish date, author, season type, ...)
 * intentionally stay OUT of the identity: they change neither source, endpoint, part nor start
 * position, and including them would needlessly discard a resolved player and re-hit the network
 * whenever the caller refreshes such metadata. [VideoItem.publishedAt] and [VideoItem.authorId]
 * are such metadata-only gates of the detail-enrichment branch — entries that already carry a
 * usable bvid/cid resolve to the same source and part with or without that enrichment.
 */
internal data class PlaybackTarget(
    val videoId: String,
    val cid: Long,
    val explicitPart: Boolean,
    val startFromBeginning: Boolean,
    val bvid: String,
    val epId: Long,
    val videoUrl: String,
    val aid: Long,
    val seasonId: Long,
    val isPgc: Boolean,
    val watchedAt: Long,
    val progressSeconds: Long,
    val historyKey: String,
    val durationSeconds: Long,
    val liveRoomId: Long,
    val authoritativePositionMs: Long?,
) {
    companion object {
        fun of(
            video: VideoItem,
            explicitPart: Boolean,
            startFromBeginning: Boolean = false,
            authoritativePositionMs: Long? = null,
        ): PlaybackTarget =
            PlaybackTarget(
                videoId = video.id,
                cid = video.cid,
                explicitPart = explicitPart,
                startFromBeginning = startFromBeginning,
                bvid = video.bvid,
                epId = video.epId,
                videoUrl = video.videoUrl,
                aid = video.aid,
                seasonId = video.seasonId,
                isPgc = video.isPgc,
                watchedAt = video.watchedAt,
                progressSeconds = video.progressSeconds,
                historyKey = video.historyKey,
                durationSeconds = video.durationSeconds,
                liveRoomId = video.liveRoomId,
                authoritativePositionMs = authoritativePositionMs,
            )
    }
}

/**
 * Complete identity of the RESOLVED playback session handed to [ResolvedPlayerScreen]. The
 * resolved screen keys its entire state (ExoPlayer instance, active source, resume/quality
 * state, ...) on this identity: a change tears the running session down and rebuilds it from
 * the new resolved source, while an unchanged identity — e.g. a metadata-only refresh of the
 * same [PlaybackTarget] that re-resolved to the same part and stream — reuses the running
 * session instead of restarting.
 *
 * The identity intentionally combines the [PlaybackTarget] the resolve ran on with the fields
 * the resolve actually produced: [resolved] is the exact part selected (it may differ from the
 * target's cid when a remote resume picked a later part) and the stream URLs are the concrete
 * source the player would open. All three participate so a same-id entry with a different
 * URL/cid/aid/target never shares an identity, and a re-resolve that lands on a different part
 * or stream still rebuilds the player even when the outer target is equal. Display-only
 * metadata (title, cover, views, ...) stays out: it changes neither the target, the selected
 * part nor the stream.
 */
internal data class ResolvedPlayerIdentity(
    val target: PlaybackTarget,
    val resolvedId: String,
    val resolvedCid: Long,
    val resolvedEpId: Long,
    val sourceUrl: String,
    val audioUrl: String?,
) {
    companion object {
        fun of(
            target: PlaybackTarget,
            resolved: VideoItem,
            source: BiliApiClient.PlaybackSource,
        ): ResolvedPlayerIdentity =
            ResolvedPlayerIdentity(
                target = target,
                resolvedId = resolved.id,
                resolvedCid = resolved.cid,
                resolvedEpId = resolved.epId,
                sourceUrl = source.url,
                audioUrl = source.audioUrl,
            )
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreen(
    video: VideoItem,
    onBack: () -> Unit,
    onPlayVideo: (
        VideoItem,
        explicitPart: Boolean,
        startFromBeginning: Boolean,
        authoritativePositionMs: Long?,
    ) -> Unit,
    onPlayVideoFromDetail: (
        VideoItem,
        explicitPart: Boolean,
        startFromBeginning: Boolean,
        authoritativePositionMs: Long?,
    ) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenCreator: (Long, String, String) -> Unit,
    onPlaybackCheckpoint: (VideoItem, Long, Long, Boolean, Long) -> Unit,
    playbackSyncRepository: PlaybackSyncRepository,
    explicitPart: Boolean = false,
    startFromBeginning: Boolean = false,
    authoritativePositionMs: Long? = null,
    profile: PlaybackProfile = PlaybackProfile.Guest,
    onFavoriteChanged: (VideoItem, Set<Long>, Set<Long>) -> Unit = { _, _, _ -> },
    onFollowChanged: (VideoItem, Boolean) -> Unit = { _, _ -> },
    watchLaterRepository: com.bili.tv.data.WatchLaterRepository? = null,
    sessionRevision: Int = 0,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val authStore = remember(context) { BiliAuthStore(context) }
    val settingsStore = remember(context) { BiliSettingsStore(context) }
    val deviceCapabilities = remember(context) { PlaybackDeviceCapabilities.detect(context) }
    // 播放器进入时定格账号 profile 快照：播放中切换账号不热替换当前会话的
    // 画质/弹幕/连播偏好，新 profile 从下一次进入播放器开始生效。
    val targetKey = remember(video, explicitPart, startFromBeginning) {
        PlaybackTarget.of(video, explicitPart, startFromBeginning)
    }
    val entryProfile = remember(targetKey) { profile }
    val progressStore = remember(context, entryProfile.storageId) {
        BiliPlaybackProgressStore(context, entryProfile)
    }
    // 播放设置会话的稳定 key：与 entryProfile 快照绑定。key 变化（离开重进或 route 替换
    // 为下一视频形成新 entryProfile）时 loadedSettings 同步清空并进入 loading，会话默认
    // 状态随后用新 profile 偏好初始化，绝不短暂继续使用旧 profile；key 不变（同一播放中
    // 账号切换）则不热替换。
    val settingsSessionKey = playbackSettingsSessionKey(entryProfile)
    var loadedSettings by remember(settingsSessionKey) { mutableStateOf<BiliSettings?>(null) }
    LaunchedEffect(settingsStore, settingsSessionKey) {
        val device = settingsStore.readDeviceSettings()
        val playback = settingsStore.readPlaybackPreferences(entryProfile)
        loadedSettings = device.toBiliSettings(playback)
    }
    val globalSettings = loadedSettings
    if (globalSettings == null) {
        BiliLoadingIndicator(message = "正在读取播放设置…")
        return
    }
    var sessionQualityId by remember(settingsSessionKey) { mutableIntStateOf(globalSettings.defaultQuality.qualityId) }
    var skipOpeningEndingEnabled by remember(settingsSessionKey) {
        mutableStateOf(globalSettings.skipOpeningEnding)
    }
    var danmakuEnabled by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuEnabled) }
    var danmakuSpecialEnabled by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuSpecialEnabled) }
    var danmakuArea by remember(settingsSessionKey) { mutableIntStateOf(globalSettings.danmakuArea) }
    var danmakuSize by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuFontSize) }
    var danmakuOpacity by remember(settingsSessionKey) { mutableIntStateOf(globalSettings.danmakuOpacity) }
    // 弹幕速度与四类屏蔽开关：默认取全局设置，仅在本次播放会话内生效，不写回全局设置。
    var danmakuSpeed by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuSpeed) }
    var danmakuFilterScroll by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuFilterScroll) }
    var danmakuFilterTop by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuFilterTop) }
    var danmakuFilterBottom by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuFilterBottom) }
    var danmakuFilterColor by remember(settingsSessionKey) { mutableStateOf(globalSettings.danmakuFilterColor) }
    // Parse state is keyed on the full playback target, not just the video id: the Player route
    // may be replaced with the same id but a different part (cid) or part-lock (explicitPart),
    // and only an identity change may discard the resolved source/state and re-resolve. Fields
    // that do not affect resolution (title, cover, progress, ...) intentionally share a target so
    // the already-resolved state is reused instead of being needlessly reset.
    val playbackTarget = PlaybackTarget.of(
        video,
        explicitPart,
        startFromBeginning,
        authoritativePositionMs,
    )
    // 播放器内的字幕样式仅在当前视频生效；换视频时从当前账号的默认设置重新初始化。
    var subtitleFontSize by remember(settingsSessionKey, playbackTarget) {
        mutableStateOf(globalSettings.subtitleFontSize)
    }
    var subtitleBackgroundEnabled by remember(settingsSessionKey, playbackTarget) {
        mutableStateOf(globalSettings.subtitleBackgroundEnabled)
    }
    var playbackVideo by remember(playbackTarget) { mutableStateOf<VideoItem?>(null) }
    var playlist by remember(playbackTarget) { mutableStateOf<List<VideoItem>>(emptyList()) }
    // Whether a SINGLE [BiliApiClient.resolveArchive] request succeeded and produced the part
    // collection. Only then may the playlist loader reuse the resolved collection after playback
    // is established; a failed archive resolve must retry playerPlaylist or the 分P list stays
    // collapsed to the single fallback entry (Sol Review P2).
    var archivePlaylistResolved by remember(playbackTarget) { mutableStateOf(false) }
    // Whether the fallback [BiliApiClient.playerPlaylist] lookup already ran inside the resolve
    // pipeline (the single archive resolve failed and a remote resume pointed at a later part).
    // Once fetched, the after-ready playlist loader must not issue a duplicate request.
    var fallbackPlaylistFetched by remember(playbackTarget) { mutableStateOf(false) }
    var playbackReady by remember(playbackTarget) { mutableStateOf(false) }
    var nextSuggestion by remember(playbackTarget) { mutableStateOf<VideoItem?>(null) }
    var relatedVideos by remember(playbackTarget) { mutableStateOf<List<VideoItem>>(emptyList()) }
    var relatedLoading by remember(playbackTarget) { mutableStateOf(false) }
    var playbackSource by remember(playbackTarget) { mutableStateOf<BiliApiClient.PlaybackSource?>(null) }
    var resolving by remember(playbackTarget) { mutableStateOf(true) }
    var resolveError by remember(playbackTarget) { mutableStateOf<String?>(null) }
    var reloadKey by remember(playbackTarget) { mutableIntStateOf(0) }
    var automaticStallRecoveryCount by remember(playbackTarget) { mutableIntStateOf(0) }
    var failedPlaybackUrls by remember(playbackTarget) { mutableStateOf<Set<String>>(emptySet()) }
    // Last-resort progressive MP4 mode. It stays active for refreshes and quality changes until
    // the user explicitly retries or leaves the playback target, otherwise a refresh would go
    // straight back to the DASH routes that just failed.
    var playbackCompatibilityMode by remember(playbackTarget) { mutableStateOf(false) }
    var compatibilityFallbackAttempted by remember(playbackTarget) { mutableStateOf(false) }
    var networkResume by remember(playbackTarget) { mutableStateOf<Pair<Long, Boolean>?>(null) }
    val liveRecoveryBudget = remember(playbackTarget) { LiveWindowRecoveryBudget() }
    val onDemandRecoveryBudget = remember(playbackTarget) { OnDemandRecoveryBudget() }
    val decoderRecoveryBudget = remember(playbackTarget) { DecoderRecoveryBudget() }
    val playbackEvidence = remember(playbackTarget) { com.bili.tv.telemetry.PlaybackRecoveryEvidence() }
    val playbackQuality = remember(playbackTarget) {
        com.bili.tv.telemetry.PlaybackQuality(SystemClock.elapsedRealtime()).apply { markIdleUnstarted() }
    }
    DisposableEffect(playbackEvidence, playbackQuality) {
        onDispose {
            playbackEvidence.finish()
            playbackQuality.finishIfActive(SystemClock.elapsedRealtime())?.let {
                com.bili.tv.telemetry.Telemetry.playback(it)
            }
        }
    }

    fun imeVisible(): Boolean? = ViewCompat.getRootWindowInsets(hostView)
        ?.isVisible(WindowInsetsCompat.Type.ime())

    DisposableEffect(video.id) {
        DiagnosticLogger.event(
            category = "screen",
            name = "player_enter",
            fields = mapOf(
                "videoId" to video.id,
                "bvid" to video.bvid,
                "cid" to video.cid,
                "imeVisible" to imeVisible(),
            ),
        )
        onDispose {
            DiagnosticLogger.event(
                category = "screen",
                name = "player_exit",
                fields = mapOf(
                    "videoId" to video.id,
                    "imeVisible" to imeVisible(),
                ),
            )
        }
    }

    LaunchedEffect(playbackTarget, reloadKey) {
        DiagnosticLogger.event(
            category = "player",
            name = "resolve_start",
            fields = mapOf(
                "videoId" to video.id,
                "bvid" to video.bvid,
                "cid" to video.cid,
                "reload" to reloadKey,
                "quality" to sessionQualityId,
                "codec" to globalSettings.videoCodec.name,
                "audioMode" to globalSettings.audioTrackMode.name,
            ) + BiliApiClient.cookieDiagnosticFields(authStore.cookie),
        )
        resolving = true
        resolveError = null
        playbackSource = null
        playbackVideo = null
        playlist = emptyList()
        archivePlaylistResolved = false
        fallbackPlaylistFetched = false
        playbackReady = false
        nextSuggestion = null

        runCatching {
            // Archive (UGC) resolves fetch the metadata enrichment AND the part playlist from a
            // SINGLE /x/web-interface/view request via resolveArchive: history/favorites entries
            // carry a valid bvid/cid but omit publish/creator metadata that the toolbar publish
            // date and UP主 panel need, and the part playlist is parsed from the same payload's
            // pages — so the two no longer run as serial duplicate view requests (a slow endpoint
            // previously could double the resolve time). The gate uses the shared usable-bvid
            // fallback ([VideoItem.usableBvid]), so entries with a blank bvid but an id starting
            // with "BV" still hit the single resolveArchive request instead of falling back to
            // videoDetail (which returns no playlist and would disable multipart/resume). PGC,
            // direct-URL and genuinely bvid-less entries keep their dedicated
            // enrichment/playlist branches below. When the lookup fails, keep the original entry
            // so playback is not blocked by metadata.
            val isArchive = video.isArchiveResolvable()
            val archiveResolve = if (isArchive) {
                runCatching { BiliApiClient.resolveArchive(video, authStore.cookie) }
                    .getOrNull()
                    ?.takeIf { it.detail.bvid.isNotBlank() || it.playlist.isNotEmpty() }
            } else {
                null
            }
            // Only a successful single-request archive resolve may later be reused as the part
            // collection; a failed resolve must fall back to playerPlaylist once playback is
            // established, otherwise the 分P list would stay hidden forever.
            archivePlaylistResolved = archiveResolve != null
            // PGC / genuinely bvid-less entries still enrich via videoDetail exactly as before;
            // direct-URL entries skip enrichment entirely.
            val needsDetailFallback = video.liveRoomId <= 0L &&
                video.videoUrl.isBlank() && archiveResolve == null && (
                video.isPgc || video.seasonId > 0L || video.usableBvid.isBlank()
            )
            val detailed = when {
                archiveResolve != null -> mergePlaybackEnrichment(video, archiveResolve.detail)
                needsDetailFallback -> {
                    val enriched = runCatching { BiliApiClient.videoDetail(video, authStore.cookie) }
                        .getOrElse { video }
                    mergePlaybackEnrichment(video, enriched)
                }
                else -> video
            }
            val playlist = archiveResolve?.playlist.orEmpty()
            coroutineScope {
                val resumeDeferred = async {
                    if (
                        startFromBeginning ||
                        detailed.liveRoomId > 0L ||
                        authStore.cookie.isBlank() ||
                        detailed.videoUrl.isNotBlank()
                    ) {
                        null
                    } else {
                        withTimeoutOrNull(800L) {
                            runCatching { BiliApiClient.playbackResume(detailed, authStore.cookie) }
                                .getOrNull()
                        }
                    }
                }
                val resume = resumeDeferred.await()
                // For multi-part videos, resume the part that Bilibili last recorded instead of
                // always starting at the first part, so progress stays in sync with the official app.
                // requestedCid alone is NOT a part lock: feed/popular/dynamic archive entries carry
                // the FIRST part's cid, so a remote resume pointing at a later part must win for
                // them. Only true history entries (watch time / progress / history key recorded) or
                // a user-explicit part selection (history play, detail-page episode tap) pin the
                // requested cid, so a missing or timed-out resume lookup still plays the right part.
                val partPinned = explicitPart ||
                    video.watchedAt > 0L ||
                    video.progressSeconds > 0L ||
                    video.historyKey.isNotBlank()
                val resumeCid = resume?.cid ?: 0L
                // When the single archive resolve failed the part collection is empty at
                // selection time: a remote resume pointing at a later part would be lost and
                // playback would start at the original/first part — the after-ready playlist
                // retry only fills the UI list and never re-selects or restarts the resumed
                // part. Fetch the fallback playlist NOW, before the first source/part selection,
                // so the resumed part is chosen before the source is created. The fetch runs
                // only when the resume cid actually needs the playlist (pinned parts already
                // resolve their exact cid without one) and never on the single-request success
                // path; a successful fetch also marks [fallbackPlaylistFetched] so the
                // after-ready loader does not duplicate the request.
                var selectedPlaylist = playlist
                if (needsFallbackPlaylistBeforeSource(
                        archiveResolveFailed = isArchive && archiveResolve == null,
                        resumeCid = resumeCid,
                        requestedCid = video.cid,
                        partPinned = partPinned,
                    )
                ) {
                    val fetched = runCatching { BiliApiClient.playerPlaylist(video, authStore.cookie) }
                        .getOrNull().orEmpty()
                    if (fetched.isNotEmpty()) {
                        selectedPlaylist = fetched
                        fallbackPlaylistFetched = true
                    }
                }
                val selected = selectPlaybackPart(
                    requestedCid = video.cid,
                    detailed = detailed,
                    playlist = selectedPlaylist,
                    resumeCid = resumeCid,
                    partPinned = partPinned,
                )
                val sourceDeferred = async {
                    when {
                        selected.liveRoomId > 0L -> BiliApiClient.livePlaySource(
                            roomId = selected.liveRoomId,
                            cookie = authStore.cookie,
                            requestedQuality = sessionQualityId,
                        )

                        selected.videoUrl.startsWith("http") -> {
                            val quality = BiliApiClient.PlaybackQuality(0, "原画")
                            BiliApiClient.PlaybackSource(
                                url = selected.videoUrl,
                                quality = quality,
                                availableQualities = listOf(quality),
                            )
                        }

                        playbackCompatibilityMode -> BiliApiClient.compatibilityPlaySource(
                            video = selected,
                            cookie = authStore.cookie,
                            requestedQuality = sessionQualityId,
                        )

                        else -> BiliApiClient.playSource(
                            video = selected,
                            cookie = authStore.cookie,
                            requestedQuality = sessionQualityId,
                            requestedCodec = globalSettings.videoCodec,
                            requestedAudioTrackMode = globalSettings.audioTrackMode,
                            representationSupported = deviceCapabilities::supports,
                        )
                    }
                }
                val remotePositionMs = if (resume != null && selected.cid == resume.cid) {
                    resume.positionSeconds * 1000L
                } else {
                    null
                }
                val localPositionMs = progressStore.positionMs(selected)
                val bestPositionMs = playbackStartPositionMs(
                    startFromBeginning = startFromBeginning,
                    selectedPositionMs = selected.progressSeconds * 1000L,
                    localPositionMs = localPositionMs,
                    remotePositionMs = remotePositionMs,
                    authoritativePositionMs = authoritativePositionMs,
                )
                val source = sourceDeferred.await()
                // Feed and search items often omit the duration. Prefer the playurl-declared
                // duration so segment-based danmaku loading and resume heuristics see a real value.
                val resolvedDurationSeconds = selected.durationSeconds.takeIf { it > 0 }
                    ?: (source.declaredDurationMs / 1000L).coerceAtLeast(0L)
                val durationMs = resolvedDurationSeconds.times(1000L)
                val resumeMs = BiliPlaybackProgressStore.resumablePositionMs(bestPositionMs, durationMs)
                DiagnosticLogger.event("history", "resume_selection", mapOf("videoId" to selected.id, "cid" to selected.cid,
                    "localMs" to localPositionMs, "remoteMs" to remotePositionMs, "selectedMs" to selected.progressSeconds * 1000L,
                    "authoritativeMs" to authoritativePositionMs, "chosenMs" to bestPositionMs, "normalizedMs" to resumeMs,
                    "reason" to when { startFromBeginning -> "explicit_beginning"; authoritativePositionMs != null -> "explicit_position";
                        remotePositionMs != null -> "remote_matching_part"; selected.progressSeconds > 0 -> "selected_progress"; else -> "local_fallback" }))
                val current = selected.copy(
                    progressSeconds = if (startFromBeginning) 0L else resumeMs / 1000L,
                    durationSeconds = resolvedDurationSeconds,
                )
                Triple(current, selectedPlaylist.ifEmpty { listOf(current) }, source)
            }
        }.onSuccess { (current, items, source) ->
            playbackVideo = current
            playlist = items
            playbackCompatibilityMode = source.compatibilityFallback
            playbackSource = source.avoidingFailedPlaybackUrls(failedPlaybackUrls)
            DiagnosticLogger.event(
                category = "player",
                name = "resolve_success",
                fields = mapOf(
                    "videoId" to current.id,
                    "cid" to current.cid,
                    "playlistSize" to items.size,
                    "qualityId" to source.quality.id,
                    "quality" to source.quality.label,
                    "codec" to source.videoCodec.name,
                    "requestedQualityId" to source.requestedQualityId,
                    "deviceQualityFallback" to source.deviceQualityFallback,
                    "separateAudio" to (source.audioUrl != null),
                    "skipSegments" to source.skipSegments.size,
                    "skipTypes" to source.skipSegments.joinToString(",") { it.type.name },
                    "skipRangesMs" to source.skipSegments.joinToString(",") {
                        "${it.type.name}:${it.startMs}-${it.endMs}"
                    },
                    "preview" to source.isPreview,
                    "declaredDurationMs" to source.declaredDurationMs,
                    "accountLoggedIn" to source.accountLoggedIn,
                    "realVip" to source.realVip,
                    "compatibilityFallback" to source.compatibilityFallback,
                ) + playbackSourceDiagnosticFields(source, System.currentTimeMillis()),
            )
        }.onFailure { error ->
            // Leaving the player cancels the composition scope. That is a normal lifecycle
            // cancellation, not a failed resolve, and must not surface as an error or hint.
            if (!shouldReportResolveFailure(error)) throw error
            resolveError = error.message ?: "无法取得播放地址"
            if (resolveError?.contains("直播已经结束") != true) {
                playbackEvidence.commitTerminalFailure(SystemClock.elapsedRealtime())
            } else {
                playbackEvidence.finish()
            }
            DiagnosticLogger.error(
                category = "player",
                name = "resolve_failed",
                throwable = error,
                fields = mapOf(
                    "videoId" to video.id,
                    "bvid" to video.bvid,
                    "cid" to video.cid,
                    "quality" to sessionQualityId,
                    "codec" to globalSettings.videoCodec.name,
                ),
            )
        }
        resolving = false
    }

    LaunchedEffect(playbackVideo?.let { PlaybackTarget.of(it, explicitPart, startFromBeginning) }, playbackReady) {
        val current = playbackVideo ?: return@LaunchedEffect
        if (!playbackReady) return@LaunchedEffect
        val startedAt = SystemClock.elapsedRealtime()
        val isUgc = !current.isPgc && current.seasonId <= 0 &&
            current.videoUrl.isBlank() && current.usableBvid.isNotBlank()
        runCatching {
            // UGC videos whose parts were resolved by a SINGLE archive request reuse that
            // collection — never a second playerPlaylist request on the success path. When the
            // archive resolve FAILED (or the entry is PGC / direct-URL / bvid-less), the
            // dedicated playerPlaylist lookup runs now that playback is established, so a failed
            // archive resolve no longer permanently collapses the 分P list to the fallback entry.
            // A failed archive resolve whose fallback playlist was ALREADY fetched during resolve
            // (the resume pointed at a later part) reuses that collection instead of fetching it
            // a second time.
            if (needsPlayerPlaylistAfterReady(isUgc, archivePlaylistResolved, fallbackPlaylistFetched)) {
                BiliApiClient.playerPlaylist(current, authStore.cookie)
            } else {
                playlist
            }
        }.onSuccess { items ->
            playlist = items.ifEmpty { listOf(current) }
            DiagnosticLogger.event(
                category = "player",
                name = "playlist_loaded",
                fields = mapOf(
                    "videoId" to current.id,
                    "items" to playlist.size,
                    "elapsedMs" to (SystemClock.elapsedRealtime() - startedAt),
                ),
            )
        }.onFailure { error ->
            DiagnosticLogger.error(
                category = "player",
                name = "playlist_load_failed",
                throwable = error,
                fields = mapOf("videoId" to current.id),
            )
        }
    }

    LaunchedEffect(playbackVideo?.let { PlaybackTarget.of(it, explicitPart, startFromBeginning) }, playbackReady) {
        val current = playbackVideo ?: return@LaunchedEffect
        if (!playbackReady) return@LaunchedEffect
        if (current.liveRoomId > 0L) {
            relatedVideos = emptyList()
            relatedLoading = false
            nextSuggestion = null
            return@LaunchedEffect
        }
        // Let playback establish its buffers before fetching recommendation metadata.
        delay(1_500L)
        if (relatedVideos.isNotEmpty()) return@LaunchedEffect
        relatedLoading = true
        val related = runCatching {
            BiliApiClient.related(current, authStore.cookie).take(12)
        }.onFailure { error ->
            DiagnosticLogger.error(
                category = "player",
                name = "related_failed",
                throwable = error,
                fields = mapOf("videoId" to current.id),
            )
        }.getOrDefault(emptyList())
        // Only the "next" autoplay target is limited to single-part videos; the recommendations
        // row stays available for PGC (bangumi/movie) as well.
        if (playlist.size <= 1) {
            nextSuggestion = related.firstOrNull()
        }
        relatedVideos = related
        relatedLoading = false
        // Hidden recommendation covers must not compete with video/danmaku startup.
        // Visible cards load through AsyncImage with their actual layout size.
    }

    val current = playbackVideo
    val source = playbackSource
    if (current != null && source != null) {
        // The resolved player screen is keyed on the COMPLETE resolved identity, not on the video
        // id: the Player route may be replaced with the same id but a different URL/cid/aid/target,
        // and the screen remembers its ExoPlayer instance, active source and resume/quality state
        // (Sol Review P1). Only an identity change tears the running session down and rebuilds it
        // from the new resolved source; a metadata-only refresh of the same target that re-resolved
        // to the same part and stream keeps the running player.
        // A retry must replace a failed player even when the API returns the same signed URLs.
        key(ResolvedPlayerIdentity.of(playbackTarget, current, source), reloadKey) {
            ResolvedPlayerScreen(
                video = current,
                profile = entryProfile,
                initialSource = source,
                liveRecoveryBudget = liveRecoveryBudget,
                decoderRecoveryBudget = decoderRecoveryBudget,
                sharedPlaybackEvidence = playbackEvidence,
                sharedPlaybackQuality = playbackQuality,
                requestCookie = authStore.cookie,
                playlist = playlist,
                nextSuggestion = nextSuggestion,
                relatedVideos = relatedVideos,
                relatedLoading = relatedLoading,
                playbackEndBehavior = globalSettings.playbackEndBehavior,
                preferredCodec = globalSettings.videoCodec,
                preferredAudioTrackMode = globalSettings.audioTrackMode,
                deviceCapabilities = deviceCapabilities,
                skipOpeningEndingEnabled = skipOpeningEndingEnabled,
                defaultPlaybackSpeed = globalSettings.defaultPlaybackSpeed.speed,
                subtitleDefaultEnabled = globalSettings.subtitleDefaultEnabled,
                subtitleFontSize = subtitleFontSize,
                onSubtitleFontSizeChanged = { subtitleFontSize = it },
                subtitleBackgroundEnabled = subtitleBackgroundEnabled,
                onSubtitleBackgroundEnabledChanged = { subtitleBackgroundEnabled = it },
                automaticStallRecoveryCount = automaticStallRecoveryCount,
                onAutomaticStallRecovery = {
                    automaticStallRecoveryCount = (automaticStallRecoveryCount + 1)
                        .coerceAtMost(MAX_AUTOMATIC_STALL_RECOVERIES)
                },
                onRecoveryBudgetReset = {
                    DiagnosticLogger.event(
                        category = "player",
                        name = "recovery_budget_reset",
                        fields = mapOf(
                            "videoId" to video.id,
                            "stableMs" to STABLE_PLAYBACK_RECOVERY_RESET_MS,
                            "clearedFailedUrls" to failedPlaybackUrls.size,
                        ),
                    )
                    automaticStallRecoveryCount = 0
                    compatibilityFallbackAttempted = false
                    liveRecoveryBudget.reset()
                    onDemandRecoveryBudget.reset()
                    decoderRecoveryBudget.reset()
                    // A URL that failed before a minute of healthy playback may be healthy again;
                    // keeping it excluded for the rest of the target would only shrink recovery.
                    failedPlaybackUrls = emptySet()
                },
                onRefreshPlaybackSource = { positionMs, playWhenReady ->
                    networkResume = positionMs to playWhenReady
                    resolving = true
                    playbackSource = null
                    reloadKey++
                },
                onCompatibilityPlaybackSource = { positionMs, playWhenReady ->
                    if (!compatibilityFallbackAttempted) {
                        compatibilityFallbackAttempted = true
                        playbackCompatibilityMode = true
                        // A stalled compatible source may try a different host once.
                        automaticStallRecoveryCount = MAX_AUTOMATIC_STALL_RECOVERIES
                        networkResume = positionMs to playWhenReady
                        resolving = true
                        playbackSource = null
                        reloadKey++
                    }
                },
                compatibilityFallbackAttempted = compatibilityFallbackAttempted,
                onRetryPlaybackSource = { positionMs, playWhenReady ->
                    networkResume = positionMs to playWhenReady
                    automaticStallRecoveryCount = 0
                    playbackCompatibilityMode = false
                    compatibilityFallbackAttempted = false
                    failedPlaybackUrls = emptySet()
                    liveRecoveryBudget.reset()
                    onDemandRecoveryBudget.reset()
                    decoderRecoveryBudget.reset()
                    resolving = true
                    playbackSource = null
                    reloadKey++
                },
                failedPlaybackUrls = failedPlaybackUrls,
                onPlaybackUrlsFailed = { failedUrls ->
                    failedPlaybackUrls = failedPlaybackUrls + failedUrls
                },
                initialNetworkResume = networkResume,
                onDemandRecoveryBudget = onDemandRecoveryBudget,
                onSkipOpeningEndingChanged = { skipOpeningEndingEnabled = it },
                danmakuEnabled = danmakuEnabled,
                danmakuSpecialEnabled = danmakuSpecialEnabled,
                danmakuArea = danmakuArea,
                danmakuSize = danmakuSize,
                danmakuOpacity = danmakuOpacity,
                danmakuSpeed = danmakuSpeed,
                danmakuFilters = DanmakuFilters(
                    hideScroll = danmakuFilterScroll,
                    hideTop = danmakuFilterTop,
                    hideBottom = danmakuFilterBottom,
                    hideColor = danmakuFilterColor,
                ),
                onDanmakuEnabledChanged = { danmakuEnabled = it },
                onDanmakuSpecialEnabledChanged = { danmakuSpecialEnabled = it },
                onDanmakuAreaChanged = { danmakuArea = it },
                onDanmakuSizeChanged = { danmakuSize = it },
                onDanmakuOpacityChanged = { danmakuOpacity = it },
                onDanmakuSpeedChanged = { danmakuSpeed = it },
                onDanmakuFilterScrollChanged = { danmakuFilterScroll = it },
                onDanmakuFilterTopChanged = { danmakuFilterTop = it },
                onDanmakuFilterBottomChanged = { danmakuFilterBottom = it },
                onDanmakuFilterColorChanged = { danmakuFilterColor = it },
                onTemporaryQualityChanged = { sessionQualityId = it },
                onPlayVideo = onPlayVideo,
                onPlayVideoFromDetail = onPlayVideoFromDetail,
                onOpenVideo = onOpenVideo,
                onOpenCreator = onOpenCreator,
                onBack = onBack,
                onPlaybackCheckpoint = onPlaybackCheckpoint,
                onFavoriteChanged = onFavoriteChanged,
                onFollowChanged = onFollowChanged,
                watchLaterRepository = watchLaterRepository,
                sessionRevision = sessionRevision,
                playbackSyncRepository = playbackSyncRepository,
                onPlaybackReady = {
                    playbackReady = true
                },
            )
        }
    } else {
        PlayerLoadingState(
            resolving = resolving,
            error = resolveError,
            onRetry = {
                automaticStallRecoveryCount = 0
                playbackCompatibilityMode = false
                compatibilityFallbackAttempted = false
                failedPlaybackUrls = emptySet()
                liveRecoveryBudget.reset()
                onDemandRecoveryBudget.reset()
                decoderRecoveryBudget.reset()
                reloadKey++
            },
            onBack = onBack,
        )
    }
}

@Composable
private fun PlayerLoadingState(
    resolving: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val liveEnded = error?.contains("直播已经结束") == true
    Box(Modifier.fillMaxSize().background(BiliBackground), contentAlignment = Alignment.Center) {
        if (resolving || error == null) {
            BiliLoadingIndicator(message = "正在获取 B 站播放地址…")
        } else {
            PlayerErrorPanel(
                message = if (liveEnded) "直播已结束" else "播放地址获取失败",
                hint = error,
                onRetry = if (liveEnded) onBack else onRetry,
                onBack = onBack,
                primaryText = if (liveEnded) "返回直播列表" else "重试",
                showBack = !liveEnded,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun ResolvedPlayerScreen(
    video: VideoItem,
    profile: PlaybackProfile,
    initialSource: BiliApiClient.PlaybackSource,
    requestCookie: String,
    playlist: List<VideoItem>,
    nextSuggestion: VideoItem?,
    relatedVideos: List<VideoItem>,
    relatedLoading: Boolean,
    playbackEndBehavior: PlaybackEndBehavior,
    preferredCodec: VideoCodec,
    preferredAudioTrackMode: AudioTrackMode,
    deviceCapabilities: PlaybackDeviceCapabilities,
    skipOpeningEndingEnabled: Boolean,
    defaultPlaybackSpeed: Float,
    subtitleDefaultEnabled: Boolean,
    subtitleFontSize: SubtitleFontSize,
    onSubtitleFontSizeChanged: (SubtitleFontSize) -> Unit,
    subtitleBackgroundEnabled: Boolean,
    onSubtitleBackgroundEnabledChanged: (Boolean) -> Unit,
    automaticStallRecoveryCount: Int,
    onAutomaticStallRecovery: () -> Unit,
    onRecoveryBudgetReset: () -> Unit,
    onCompatibilityPlaybackSource: (Long, Boolean) -> Unit,
    compatibilityFallbackAttempted: Boolean,
    onRefreshPlaybackSource: (Long, Boolean) -> Unit,
    onRetryPlaybackSource: (Long, Boolean) -> Unit,
    failedPlaybackUrls: Set<String>,
    onPlaybackUrlsFailed: (Set<String>) -> Unit,
    onSkipOpeningEndingChanged: (Boolean) -> Unit,
    danmakuEnabled: Boolean,
    danmakuSpecialEnabled: Boolean = true,
    danmakuArea: Int,
    danmakuSize: DanmakuFontSize,
    danmakuOpacity: Int,
    danmakuSpeed: DanmakuSpeed,
    danmakuFilters: DanmakuFilters,
    onDanmakuEnabledChanged: (Boolean) -> Unit,
    onDanmakuSpecialEnabledChanged: (Boolean) -> Unit = {},
    onDanmakuAreaChanged: (Int) -> Unit,
    onDanmakuSizeChanged: (DanmakuFontSize) -> Unit,
    onDanmakuOpacityChanged: (Int) -> Unit,
    onDanmakuSpeedChanged: (DanmakuSpeed) -> Unit,
    onDanmakuFilterScrollChanged: (Boolean) -> Unit,
    onDanmakuFilterTopChanged: (Boolean) -> Unit,
    onDanmakuFilterBottomChanged: (Boolean) -> Unit,
    onDanmakuFilterColorChanged: (Boolean) -> Unit,
    onTemporaryQualityChanged: (Int) -> Unit,
    onPlayVideo: (
        VideoItem,
        explicitPart: Boolean,
        startFromBeginning: Boolean,
        authoritativePositionMs: Long?,
    ) -> Unit,
    onPlayVideoFromDetail: (
        VideoItem,
        explicitPart: Boolean,
        startFromBeginning: Boolean,
        authoritativePositionMs: Long?,
    ) -> Unit,
    onOpenVideo: (VideoItem) -> Unit,
    onOpenCreator: (Long, String, String) -> Unit,
    onBack: () -> Unit,
    onPlaybackCheckpoint: (VideoItem, Long, Long, Boolean, Long) -> Unit,
    playbackSyncRepository: PlaybackSyncRepository,
    onPlaybackReady: () -> Unit,
    onFavoriteChanged: (VideoItem, Set<Long>, Set<Long>) -> Unit = { _, _, _ -> },
    onFollowChanged: (VideoItem, Boolean) -> Unit = { _, _ -> },
    watchLaterRepository: com.bili.tv.data.WatchLaterRepository? = null,
    sessionRevision: Int = 0,
    liveDanmakuStream: (Long, String) -> Flow<LiveDanmakuEvent> =
        { roomId, cookie -> LiveDanmakuClient.stream(roomId, cookie) },
    initialNetworkResume: Pair<Long, Boolean>? = null,
    liveRecoveryBudget: LiveWindowRecoveryBudget? = null,
    decoderRecoveryBudget: DecoderRecoveryBudget? = null,
    sharedPlaybackEvidence: com.bili.tv.telemetry.PlaybackRecoveryEvidence? = null,
    sharedPlaybackQuality: com.bili.tv.telemetry.PlaybackQuality? = null,
    onDemandRecoveryBudget: OnDemandRecoveryBudget? = null,
) {
    val context = LocalContext.current
    val playbackLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val progressStore = remember(context, profile.storageId) {
        BiliPlaybackProgressStore(context, profile)
    }
    // Media3 requires application-thread access, including after an IO suspension.
    val scope = rememberCoroutineScope { Dispatchers.Main.immediate }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val progressFocus = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    var playFocused by remember { mutableStateOf(false) }
    var progressFocused by remember { mutableStateOf(false) }
    var controlBarMountVersion by remember { mutableIntStateOf(0) }
    // Three-level preview scrubbing reuses the SAME parameterized PreviewSeekController: the
    // hidden-controls path keeps the untouched default instance (10s short press, fast hold
    // curve); the focused progress-bar path and fine positioning use 5s/1s short-press instances
    // with clearly slower hold curves. Each level is mutually exclusive at runtime.
    val previewSeekController = remember(video.id) { PreviewSeekController() }
    val barSeekController = remember(video.id) {
        PreviewSeekController(
            shortPressStepMs = BAR_SEEK_STEP_MS,
            holdDistanceMs = ::previewHoldDistanceMsSlow,
        )
    }
    val fineSeekController = remember(video.id) {
        PreviewSeekController(
            shortPressStepMs = FINE_SEEK_STEP_MS,
            holdDistanceMs = ::previewHoldDistanceMsFine,
        )
    }
    var previewActive by remember(video.id) { mutableStateOf(false) }
    var previewTarget by remember(video.id) { mutableLongStateOf(-1L) }
    var previewDirection by remember(video.id) { mutableIntStateOf(0) }
    // Playback position the current preview started from: used to compute the signed relative
    // movement of the hidden-controls commit result (the controller itself never seeks, so this
    // is exact even after a long hold that outran live playback).
    var previewBasePositionMs by remember(video.id) { mutableLongStateOf(0L) }
    // Hidden-controls commit "result" HUD: after the KeyUp/auto-commit seek the final target and
    // signed relative movement stay on screen (PREVIEW_RESULT_HOLD_MS, then ~200ms fade) instead
    // of the HUD zeroing to -1/±0 and vanishing. previewResultToken is an incrementing guard:
    // every fresh preview/clear bumps it so a stale delayed hide can never close a newer HUD.
    var previewResultActive by remember(video.id) { mutableStateOf(false) }
    var previewResultTargetMs by remember(video.id) { mutableLongStateOf(-1L) }
    var previewResultOffsetMs by remember(video.id) { mutableLongStateOf(0L) }
    var previewResultToken by remember(video.id) { mutableLongStateOf(0L) }
    // Fine positioning mode entered from the focused progress bar (OK): records the entry
    // position and the original play/pause state, pauses playback, and only ever moves the
    // preview target until OK commits exactly one seek — or Back restores the entry
    // position/state. The video stays paused throughout, so no auto-hide or auto-commit applies.
    var fineModeActive by remember(video.id) { mutableStateOf(false) }
    var fineModeEntryMs by remember(video.id) { mutableLongStateOf(0L) }
    var fineModeWasPlaying by remember(video.id) { mutableStateOf(false) }
    // Whether a Left/Right key is still physically held in fine mode (KeyDown seen, no KeyUp
    // yet). Only KeyDowns arriving while the key is still held are real auto-repeat events and
    // start the 2x/4x/8x hold curve; every fresh KeyDown after KeyUp is a new short press that
    // accumulates exactly +/-1s from the target retained at the previous KeyUp.
    var fineKeyHeld by remember(video.id) { mutableStateOf(false) }
    val resumeRestartDetector = remember(video.id) {
        DoublePressDetector(RESUME_RESTART_DOUBLE_LEFT_WINDOW_MS)
    }
    val initialResumePositionMs = remember(video.id) { initialNetworkResume?.first ?: video.progressSeconds * 1000L }
    val playbackStartedAtSeconds = remember(video.id) { System.currentTimeMillis() / 1000L }
    val playbackStartedAtElapsedMs = remember(video.id) { SystemClock.elapsedRealtime() }
    val playbackSessionId = remember(video.id, video.cid, video.epId) {
        UUID.randomUUID().toString()
    }
    val publishedText = remember(video.id, video.publishedAt) {
        if (video.publishedAt > 0L) {
            SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                .format(Date(video.publishedAt * 1000L))
                .let { "发布于 $it" }
        } else {
            null
        }
    }
    var activePanel by remember(video.id) { mutableStateOf<PlayerPanel?>(null) }
    var moreInitialAction by remember(video.id) { mutableStateOf(MoreAction.LIKE) }
    val watchLater = watchLaterRepository ?: remember { com.bili.tv.data.WatchLaterRepository() }
    androidx.compose.runtime.SideEffect {
        watchLater.startSession(sessionRevision, requestCookie)
    }
    val watchLaterSnapshot by watchLater.snapshot.collectAsState()
    val supportsWatchLater = video.liveRoomId == 0L && !video.isPgc && video.seasonId == 0L && video.aid > 0L
    LaunchedEffect(activePanel, video.aid, sessionRevision, requestCookie) {
        if (activePanel == PlayerPanel.MORE && supportsWatchLater) {
            watchLater.refresh(sessionRevision, requestCookie)
        }
    }
    var detailOverlayVideo by remember(video.id) { mutableStateOf<VideoItem?>(null) }
    var controlsVisible by remember(video.id) { mutableStateOf(true) }
    var controlBarHeightPx by remember(video.id) { mutableIntStateOf(0) }
    // The player opens with the toolbar focused on the play/pause button so the first
    // left/right keys navigate the toolbar instead of seeking, and the resume prompt's
    // double-left restart keeps working while it is visible.
    var toolbarNavigationActive by remember(video.id) { mutableStateOf(true) }
    // Lightweight play/pause status feedback shown while controls are hidden and OK toggles
    // playback (no full toolbar): a centered icon plus a thin bottom progress strip, no buttons
    // and no focus. playbackFeedbackToken is an incrementing guard: every OK re-toggle restarts
    // the hide timer so a stale hide can never close a newer feedback.
    var playbackFeedbackVisible by remember(video.id) { mutableStateOf(false) }
    var playbackFeedbackPaused by remember(video.id) { mutableStateOf(false) }
    var playbackFeedbackToken by remember(video.id) { mutableLongStateOf(0L) }
    var interactionVersion by remember(video.id) { mutableIntStateOf(0) }
    var errorMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var errorHint by remember(video.id) { mutableStateOf<String?>(null) }
    val liveBudget = liveRecoveryBudget ?: remember(video.id) { LiveWindowRecoveryBudget() }
    val decoderBudget = decoderRecoveryBudget ?: remember(video.id) { DecoderRecoveryBudget() }
    val onDemandBudget = onDemandRecoveryBudget ?: remember(video.id) { OnDemandRecoveryBudget() }
    val recoveryEvidence = sharedPlaybackEvidence ?: remember(video.id) { com.bili.tv.telemetry.PlaybackRecoveryEvidence() }
    DisposableEffect(recoveryEvidence) {
        onDispose { if (sharedPlaybackEvidence == null) recoveryEvidence.finish() }
    }
    var actionMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var skipCountdownMessage by remember(video.id) { mutableStateOf<String?>(null) }
    var nextUpPresentation by remember(video.id) { mutableStateOf<NextUpPresentation?>(null) }
    var lastExitBackAt by remember(video.id) { mutableLongStateOf(0L) }
    var actionBusy by remember(video.id) { mutableStateOf<MoreAction?>(null) }
    var engagementState by remember(video.id) { mutableStateOf(BiliApiClient.VideoEngagementState()) }
    var favoriteFolders by remember(video.id) {
        mutableStateOf<List<BiliApiClient.FavoriteFolderOption>>(emptyList())
    }
    var selectedFavoriteFolderIds by remember(video.id) { mutableStateOf<Set<Long>>(emptySet()) }
    // 打开收藏夹面板时从服务端捕获的初始已选集合快照：用于判断用户是否真的改动了选择，
    // 无变化时保存按钮显示“无需保存”且不可触发；保存成功后同步为该次保存的选择。
    var initialFavoriteFolderIds by remember(video.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var favoriteLoading by remember(video.id) { mutableStateOf(false) }
    var favoriteRetryKey by remember(video.id) { mutableIntStateOf(0) }
    var favoriteError by remember(video.id) { mutableStateOf<String?>(null) }
    var currentPosition by remember(video.id) { mutableLongStateOf(0L) }
    var totalDuration by remember(video.id) { mutableLongStateOf(0L) }
    var isPlaying by remember(video.id) { mutableStateOf(true) }
    var onlineViewerLabel by remember(video.cid) { mutableStateOf<String?>(null) }
    var danmakuSettingPage by remember(video.id) { mutableStateOf<DanmakuSettingPage?>(null) }
    var danmakuItems by remember(video.cid, video.liveRoomId) { mutableStateOf<List<BiliApiClient.DanmakuItem>>(emptyList()) }
    var specialDanmakuItems by remember(video.cid, video.liveRoomId) { mutableStateOf<List<BiliApiClient.DanmakuItem>>(emptyList()) }
    var expressionBitmaps by remember(video.cid, video.liveRoomId) { mutableStateOf<Map<String, android.graphics.Bitmap>>(emptyMap()) }
    var danmakuWindow by remember(video.cid, requestCookie) { mutableStateOf<DanmakuWindow?>(null) }
    var danmakuLoading by remember(video.cid) { mutableStateOf(false) }
    var danmakuError by remember(video.cid) { mutableStateOf<String?>(null) }
    var danmakuRetryKey by remember(video.cid) { mutableIntStateOf(0) }
    // 倍速/字幕状态只属于当前 video.id：换视频（id 变化）即重置，不持久化；
    // 倍速以播放设置“默认倍速”初始化，侧栏临时切换只改会话状态、绝不写回设置。
    var playbackSpeedSupported by remember(video.id) { mutableStateOf(false) }
    var playbackSpeed by remember(video.id) { mutableFloatStateOf(defaultPlaybackSpeed) }
    var subtitleTracks by remember(video.id) { mutableStateOf<List<BiliApiClient.SubtitleTrack>>(emptyList()) }
    var subtitleCueCache by remember(video.id) { mutableStateOf<Map<String, List<BiliApiClient.SubtitleCue>>>(emptyMap()) }
    var subtitleRetryableTrackIds by remember(video.id) { mutableStateOf<Set<String>>(emptySet()) }
    var subtitleCues by remember(video.id) { mutableStateOf<List<BiliApiClient.SubtitleCue>>(emptyList()) }
    var subtitleEnabled by remember(video.id) { mutableStateOf(false) }
    var activeSubtitleTrackId by remember(video.id) { mutableStateOf<String?>(null) }
    var requestedSubtitleTrackId by remember(video.id) { mutableStateOf<String?>(null) }
    var subtitleNotice by remember(video.id) { mutableStateOf<String?>(null) }
    var subtitleLoading by remember(video.id) { mutableStateOf(false) }
    var subtitleError by remember(video.id) { mutableStateOf<String?>(null) }
    var subtitleRetryKey by remember(video.id) { mutableIntStateOf(0) }
    // 字幕请求单调令牌：每次手动选择/关闭都会递增；只有携带当前 token 的最新请求才允许提交 cue 状态。
    var subtitleRequestToken by remember(video.id) { mutableIntStateOf(0) }
    var repeatEnabled by remember(video.id) { mutableStateOf(false) }
    var creatorVideos by remember(video.authorId) { mutableStateOf<List<VideoItem>>(emptyList()) }
    var creatorLoading by remember(video.authorId) { mutableStateOf(false) }
    var activeSource by remember(video.id) { mutableStateOf(initialSource) }
    var sourceResolvedAtElapsedMs by remember(initialSource) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val displayDuration = playbackDisplayDurationMs(
        video = video,
        declaredDurationMs = activeSource.declaredDurationMs,
        mediaDurationMs = totalDuration,
        isPreview = activeSource.isPreview,
    )
    var currentQuality by remember(video.id) { mutableStateOf(initialSource.quality) }
    var availableQualities by remember(video.id) { mutableStateOf(initialSource.availableQualities) }
    var qualitySwitchingId by remember(video.id) { mutableStateOf<Int?>(null) }
    var resumePosition by remember(video.id) { mutableLongStateOf(initialResumePositionMs) }
    var resumePlayWhenReady by remember(video.id) { mutableStateOf(initialNetworkResume?.second ?: true) }
    var resumePromptVisible by remember(video.id) { mutableStateOf(false) }
    var resumePromptShown by remember(video.id) { mutableStateOf(initialNetworkResume != null) }
    var hasReportedStart by remember(video.id) { mutableStateOf(false) }
    var hasReportedEnd by remember(video.id) { mutableStateOf(false) }
    var decoderRecoveryRequest by remember(video.id) { mutableStateOf<DecoderRecoveryRequest?>(null) }
    var audioRecoveryPending by remember(video.id) { mutableStateOf(false) }
    var networkFallbackQualityId by remember(video.id) { mutableStateOf<Int?>(null) }
    var playerRecoveryRevision by remember(video.id) { mutableIntStateOf(0) }
    var buffering by remember(video.id) { mutableStateOf(true) }

    LaunchedEffect(initialSource.deviceQualityFallback,
        initialSource.requestedQualityId,
        initialSource.quality.id,
    ) {
        if (
            initialSource.deviceQualityFallback &&
            initialSource.requestedQualityId > 0 &&
            initialSource.requestedQualityId != initialSource.quality.id
        ) {
            val requestedLabel = initialSource.availableQualities
                .firstOrNull { it.id == initialSource.requestedQualityId }
                ?.label
                ?: "所选画质"
            actionMessage = "电视不支持 $requestedLabel，已切换至 ${initialSource.quality.label}"
        }
    }

    val currentIndex = playlist.indexOfFirst { item ->
        (video.epId > 0 && item.epId == video.epId) ||
            (video.cid > 0 && item.cid == video.cid) ||
            item.id == video.id
    }.coerceAtLeast(0)
    val nextInPlaylist = playlist.getOrNull(currentIndex + 1)
    val nextVideo = nextInPlaylist ?: nextSuggestion
    val showCreator = !video.isPgc && video.seasonId <= 0
    val latestNextVideo by rememberUpdatedState(nextVideo)
    val latestNextInPlaylist by rememberUpdatedState(nextInPlaylist)
    val latestOnPlayVideo by rememberUpdatedState(onPlayVideo)
    val latestOnPlaybackCheckpoint by rememberUpdatedState(onPlaybackCheckpoint)
    val latestOnPlaybackReady by rememberUpdatedState(onPlaybackReady)
    val latestStallRecoveryCount by rememberUpdatedState(automaticStallRecoveryCount)
    val latestFailedPlaybackUrls by rememberUpdatedState(failedPlaybackUrls)
    val bufferBudget = remember(context) { detectPlaybackBufferBudget(context) }

    // Recomposition may create this idle instance before disposing the previous player.
    // Loading/decoder startup belongs to DisposableEffect, after the old effect releases it.
    val trackSession = remember(video.id, activeSource.url, activeSource.audioUrl, playerRecoveryRevision) {
        if (video.liveRoomId > 0L) {
            null
        } else {
            val refreshTarget = activeSource
            ResilientMediaTrackSession(
                initialSource = refreshTarget,
                initialResolvedAtElapsedMs = sourceResolvedAtElapsedMs,
                refreshSource = {
                    if (refreshTarget.compatibilityFallback) {
                        BiliApiClient.compatibilityPlaySource(
                            video = video,
                            cookie = requestCookie,
                            requestedQuality = refreshTarget.quality.id,
                        )
                    } else {
                        BiliApiClient.playSource(
                            video = video,
                            cookie = requestCookie,
                            requestedQuality = refreshTarget.quality.id,
                            requestedCodec = refreshTarget.videoCodec,
                            requestedAudioTrackMode = preferredAudioTrackMode,
                            representationSupported = deviceCapabilities::supports,
                        )
                    }
                },
                refreshScope = scope,
            )
        }
    }

    val player = remember(video.id, activeSource.url, activeSource.audioUrl, playerRecoveryRevision) {
        DiagnosticLogger.event(
            category = "player",
            name = "engine_create",
            fields = mapOf(
                "videoId" to video.id,
                "qualityId" to activeSource.quality.id,
                "codec" to activeSource.videoCodec.name,
                "videoMime" to activeSource.videoMimeType,
                        "audioMime" to activeSource.audioMimeType,
                        "resumeMs" to resumePosition,
                        "recoveryRevision" to playerRecoveryRevision,
                        "bufferTargetBytes" to bufferBudget.targetBytes,
                        "heapLimitBytes" to bufferBudget.heapLimitBytes,
                        "lowRamDevice" to bufferBudget.lowRamDevice,
                    ),
                )
        val mediaOrigin = com.bili.tv.diagnostics.DiagnosticTrace.fields()
        var diagnosticEngineId = 0
        val isLive = video.liveRoomId > 0L
        val mediaClient = BiliHttpClient.client.newBuilder()
            .connectTimeout(
                if (isLive) LIVE_MEDIA_CONNECT_TIMEOUT_SECONDS else VOD_MEDIA_CONNECT_TIMEOUT_SECONDS,
                java.util.concurrent.TimeUnit.SECONDS,
            )
            .readTimeout(
                if (isLive) LIVE_MEDIA_READ_TIMEOUT_SECONDS else VOD_MEDIA_READ_TIMEOUT_SECONDS,
                java.util.concurrent.TimeUnit.SECONDS,
            )
            .writeTimeout(
                if (isLive) LIVE_MEDIA_READ_TIMEOUT_SECONDS else VOD_MEDIA_READ_TIMEOUT_SECONDS,
                java.util.concurrent.TimeUnit.SECONDS,
            )
            .eventListenerFactory { call ->
                com.bili.tv.diagnostics.DiagnosticNetworkListener(com.bili.tv.diagnostics.DiagnosticRequestContext(
                    mediaOrigin + mapOf("requestId" to com.bili.tv.diagnostics.DiagnosticTrace.id(),
                        "engineId" to diagnosticEngineId, "videoId" to video.id, "endpoint" to "media", "method" to call.request().method)))
            }
            .build()
        val httpDataSource = OkHttpDataSource.Factory(mediaClient)
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
            )
            .setDefaultRequestProperties(
                buildMap {
                    put("Referer", BiliApiClient.playbackReferer(video))
                    put(
                        "Origin",
                        if (isLive) {
                            "https://live.bilibili.com"
                        } else {
                            "https://www.bilibili.com"
                        },
                    )
                    if (requestCookie.isNotBlank()) put("Cookie", requestCookie)
                },
            )
        val upstreamDataSourceFactory: DataSource.Factory = if (trackSession != null) {
            ResilientBiliMediaDataSource.Factory(httpDataSource, trackSession)
        } else {
            httpDataSource
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(DefaultDataSource.Factory(context, upstreamDataSourceFactory))
        if (video.liveRoomId <= 0L) {
            mediaSourceFactory.setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
                override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                    if (isExpiredPlaybackHttp403(info.exception, System.currentTimeMillis())) C.TIME_UNSET
                    else super.getRetryDelayMsFor(info)
            })
        }
        val loadControl = createPlaybackLoadControl(bufferBudget)
        var surfaceRecoveryPlayer: ExoPlayer? = null
        ExoPlayer.Builder(context, PlaybackRenderersFactory(context, decoderBudget.failures, activeSource) {
            surfaceRecoveryPlayer?.let(::restartPlaybackAfterSurfaceChange)
        })
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                surfaceRecoveryPlayer = this
                diagnosticEngineId = System.identityHashCode(this)
                setSeekParameters(SeekParameters.EXACT)
                val videoMediaItem = MediaItem.Builder()
                    .setUri(activeSource.url)
                    .apply {
                        activeSource.videoMimeType?.let(::setMimeType)
                    }
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(video.title)
                            .setArtist(video.subtitle)
                            .build(),
                    )
                    .build()
                val videoMediaSource = mediaSourceFactory.createMediaSource(videoMediaItem)
                val playbackMediaSource = activeSource.audioUrl?.let { audioUrl ->
                    val audioMediaItem = MediaItem.Builder()
                        .setUri(audioUrl)
                        .apply {
                            activeSource.audioMimeType?.let(::setMimeType)
                        }
                        .build()
                    MergingMediaSource(
                        videoMediaSource,
                        mediaSourceFactory.createMediaSource(audioMediaItem),
                    )
                } ?: videoMediaSource
                setMediaSource(playbackMediaSource)
                if (resumePosition > 0) seekTo(resumePosition)
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    // AndroidView keeps the View created by its factory across recompositions. Keep the same
    // PlayerView too, otherwise a quality switch would bind the new player to an unattached View
    // while the visible old View is cleared, resulting in audio-only playback.
    val playerView = remember(context) {
        PlaybackVideoView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(android.graphics.Color.BLACK)
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isFocusable = false
            isFocusableInTouchMode = false
        }
    }

    var engineStarted by remember(player) { mutableStateOf(false) }
    // Capture the value used as the effect key; startup changes state during effect commit.
    val engineRunning = engineStarted
    var playWhenReadyState by remember(player) { mutableStateOf(resumePlayWhenReady) }
    PlaybackScreenOnEffect(LocalView.current, playWhenReadyState, errorMessage != null)
    val playbackTail = remember(player) { PlaybackTail() }
    var pendingTailSeek by remember(player) { mutableLongStateOf(-1L) }
    var mediaEnded by remember(player) { mutableStateOf(false) }
    val tailEnabled = video.liveRoomId <= 0L && !activeSource.isPreview
    val seekDuration = playbackSeekDurationMs(
        displayDuration, totalDuration, activeSource.declaredDurationMs, tailEnabled,
    )

    val latestSeekDuration by rememberUpdatedState(seekDuration)

    fun seekPlayback(targetMs: Long) {
        val target = targetMs.coerceIn(0L, seekDuration.coerceAtLeast(0L))
        val now = SystemClock.uptimeMillis()
        hasReportedEnd = false
        if (tailEnabled && seekDuration > 0L && target >= seekDuration) {
            player.pause()
            player.seekTo(player.duration.coerceAtLeast(0L))
            playbackTail.finish(seekDuration, now)
            mediaEnded = true
            pendingTailSeek = -1L
        } else if (playbackTail.positionMs != null && target >= player.currentPosition) {
            playbackTail.seek(target, now)
        } else {
            playbackTail.reset()
            mediaEnded = false
            pendingTailSeek = if (tailEnabled && target >= maxOf(totalDuration, activeSource.declaredDurationMs)) target else -1L
            player.seekTo(target)
        }
        currentPosition = target
    }

    fun checkpointPlayback(
        eventType: PlaybackReportEventType = PlaybackReportEventType.PROGRESS,
    ) {
        if (video.liveRoomId > 0L) return
        val checkpointId = SystemClock.elapsedRealtimeNanos()
        val positionMs = playbackTail.positionMs ?: player.currentPosition.coerceAtLeast(0L)
        val durationMs = if (playbackTail.positionMs != null) maxOf(latestSeekDuration, positionMs) else player.duration.takeUnless { it == C.TIME_UNSET }
            ?.coerceAtLeast(0L)
            ?: totalDuration
        val finished = eventType == PlaybackReportEventType.END
        progressStore.save(
            video = video,
            positionMs = positionMs,
            durationMs = durationMs,
            finished = finished,
        )
        latestOnPlaybackCheckpoint(video, positionMs, durationMs, finished, checkpointId)
        playbackSyncRepository.enqueue(
            profile = profile,
            video = video,
            positionMs = positionMs,
            durationMs = durationMs,
            startedAtSeconds = playbackStartedAtSeconds,
            realtimeSeconds = ((SystemClock.elapsedRealtime() - playbackStartedAtElapsedMs) / 1000L)
                .coerceAtLeast(0L),
            eventType = eventType,
            checkpointId = checkpointId,
            sessionId = playbackSessionId,
        )
    }

    fun showPlaybackFeedback(paused: Boolean) {
        playbackFeedbackPaused = paused
        playbackFeedbackToken++
        playbackFeedbackVisible = true
    }

    fun clearPlaybackFeedback() {
        playbackFeedbackVisible = false
        playbackFeedbackToken++
    }

    fun finishPlayback() {
        if (!hasReportedEnd) {
            hasReportedEnd = true
            checkpointPlayback(PlaybackReportEventType.END)
        }
        when (if (repeatEnabled) PlaybackEndBehavior.REPLAY else playbackEndBehavior) {
            PlaybackEndBehavior.PLAY_NEXT -> {
                val upcoming = latestNextVideo
                if (upcoming != null) {
                    // Next within the playlist is a part lock (exact cid), while a
                    // related suggestion stays unpinned like any other recommendation.
                    latestOnPlayVideo(
                        upcoming,
                        nextPlaybackExplicitPart(latestNextInPlaylist),
                        true,
                        null,
                    )
                } else {
                    clearPlaybackFeedback()
                    controlsVisible = true
                    toolbarNavigationActive = true
                    actionMessage = "已经是最后一个视频"
                }
            }

            PlaybackEndBehavior.REPLAY -> {
                playbackTail.reset()
                pendingTailSeek = -1L
                hasReportedEnd = false
                player.seekTo(0L)
                player.play()
                actionMessage = "正在重新播放"
            }

            PlaybackEndBehavior.STOP -> {
                clearPlaybackFeedback()
                controlsVisible = true
                toolbarNavigationActive = true
                actionMessage = "播放已结束"
            }
        }
    }

    val performanceDiagnostics = remember(player) {
        com.bili.tv.diagnostics.DiagnosticPlayerListener(
            player = player,
            video = video.id,
            requestedQuality = activeSource.quality.id,
            recoveryEvidence = recoveryEvidence,
            live = video.liveRoomId > 0L,
            sharedQuality = sharedPlaybackQuality,
            isNetworkOffline = { isDeviceDefinitelyOffline(context) },
        )
    }
    suspend fun startCompatibilityRecovery(httpStatus: Int) {
        BiliHttpClient.evictAllConnections()
        resumePosition = player.currentPosition.coerceAtLeast(0L)
        resumePlayWhenReady = player.playWhenReady
        errorMessage = null
        errorHint = null
        actionMessage = "当前线路持续失败，正在尝试兼容播放（最高 720P）"
        DiagnosticLogger.warning("player", "compatibility_fallback", mapOf(
            "videoId" to video.id,
            "httpStatus" to httpStatus,
            "qualityId" to currentQuality.id,
            "positionMs" to resumePosition,
        ))
        onCompatibilityPlaybackSource(resumePosition, resumePlayWhenReady)
    }

    DisposableEffect(player, playerView, playbackLifecycle) {
        player.addAnalyticsListener(performanceDiagnostics)
        var networkRecoveryJob: Job? = null
        var initializedVideoDecoder: String? = null
        var initializedAudioDecoder: String? = null
        var initializedVideoMime: String? = null
        val listener = object : Player.Listener {
            private var networkRecoveryPending = false
            override fun onPlayerError(error: PlaybackException) {
                val failureFields = playbackFailureDiagnosticFields(
                    error = error,
                    source = activeSource,
                    sourceAgeMs = (SystemClock.elapsedRealtime() - sourceResolvedAtElapsedMs)
                        .coerceAtLeast(0L),
                    nowEpochMs = System.currentTimeMillis(),
                )
                val errorFields = mapOf(
                    "videoId" to video.id,
                    "errorCode" to error.errorCode,
                    "errorCodeName" to error.errorCodeName,
                    "qualityId" to currentQuality.id,
                    "quality" to currentQuality.label,
                    "codec" to activeSource.videoCodec.name,
                    "positionMs" to player.currentPosition,
                ) + failureFields
                DiagnosticLogger.incident(
                    "playback_error",
                    errorFields + mapOf("authenticated" to requestCookie.isNotBlank()),
                )
                DiagnosticLogger.error(
                    category = "player",
                    name = "playback_error",
                    throwable = error,
                    fields = errorFields,
                )
                if (video.liveRoomId > 0L && error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    val alternate = activeSource.alternateLiveWindowRoute(latestFailedPlaybackUrls)
                    val action = liveBudget.next(hasAlternateRoute = alternate != null)
                    DiagnosticLogger.warning("player", "live_window_recovery", mapOf("videoId" to video.id, "action" to action.name))
                    errorMessage = null
                    errorHint = null
                    when (action) {
                        LiveWindowRecoveryAction.CATCH_UP -> {
                            actionMessage = "直播进度已更新，正在追赶实时画面"
                            val shouldPlay = player.playWhenReady
                            player.seekToDefaultPosition()
                            player.prepare()
                            player.playWhenReady = shouldPlay
                        }
                        LiveWindowRecoveryAction.REFRESH -> {
                            actionMessage = "直播进度持续落后，正在刷新播放地址"
                            onRefreshPlaybackSource(0L, player.playWhenReady)
                        }
                        LiveWindowRecoveryAction.SWITCH_BACKUP -> {
                            actionMessage = "直播进度持续落后，正在切换备用线路"
                            resumePosition = 0L
                            resumePlayWhenReady = player.playWhenReady
                            onPlaybackUrlsFailed(setOf(activeSource.url))
                            activeSource = requireNotNull(alternate)
                            currentQuality = alternate.quality
                        }
                        LiveWindowRecoveryAction.STOP -> {
                            errorMessage = "直播进度持续落后"
                            errorHint = "自动恢复未成功，请重试或稍后再播放。"
                            performanceDiagnostics.reportTerminalFailure(error)
                        }
                    }
                    return
                }
                val failureKind = classifyPlaybackFailure(error)
                val decoderFailed = if (failureKind == PlaybackFailureKind.VIDEO_DECODER || failureKind == PlaybackFailureKind.AUDIO_DECODER) {
                    decoderBudget.failures.record(activeSource, error, failureKind == PlaybackFailureKind.AUDIO_DECODER,
                        if (failureKind == PlaybackFailureKind.AUDIO_DECODER) initializedAudioDecoder else initializedVideoDecoder)
                } else false
                val fallback = if (failureKind == PlaybackFailureKind.VIDEO_DECODER) {
                    decoderBudget.next(activeSource, decoderFailed && decoderBudget.failures.hasAlternativeVideo(activeSource,
                        (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType ?: initializedVideoMime))
                } else {
                    null
                }
                if (failureKind == PlaybackFailureKind.NETWORK || failureKind == PlaybackFailureKind.SOURCE) {
                    if (networkRecoveryPending) return
                    val httpStatus = playbackHttpStatus(error)
                    val failedUrls = if (failureKind == PlaybackFailureKind.SOURCE && activeSource.audioUrl == null) {
                        setOf(activeSource.url)
                    } else {
                        playbackFailureUrls(
                            error = error,
                            source = activeSource,
                            resolveTrackPrimaryUrl = trackSession?.let { session -> session::primaryTrackUrlFor },
                        )
                    }
                    // A signed DASH track can be rejected by the CDN edge even when the same
                    // video's progressive compatibility URL works. Once this track has no backup
                    // left, refreshing the source only retries the same route set; skip the
                    // remaining refresh/downgrade rounds and let the existing compatibility
                    // branch take over. Keep this narrow: only 403/567 HTML rejections for a
                    // non-live source with a separate audio track, after a backup was attempted.
                    val routeRejectedWithHtml = (httpStatus == 403 || httpStatus == 567) &&
                        failureFields["httpResponseKind"] == "html"
                    val canUseCompatibility = video.liveRoomId <= 0L &&
                        !compatibilityFallbackAttempted &&
                        activeSource.audioUrl != null &&
                        routeRejectedWithHtml &&
                        shouldTryCompatibilityPlayback(error, activeSource)
                    if (video.liveRoomId <= 0L && activeSource.audioUrl != null) {
                        onDemandBudget.recordDashFailure(httpStatus)
                        if (isTruncatedOrMalformedPlayback(error)) onDemandBudget.recordMalformedMedia()
                    }
                    if (video.liveRoomId <= 0L &&
                        isExpiredPlaybackHttp403(error, System.currentTimeMillis()) &&
                        onDemandBudget.claimExpiredRefresh()
                    ) {
                        networkRecoveryPending = true
                        onPlaybackUrlsFailed(failedUrls)
                        DiagnosticLogger.warning("player", "expired_source_refresh", mapOf(
                            "videoId" to video.id,
                            "positionMs" to player.currentPosition,
                            "recoveryCount" to latestStallRecoveryCount,
                        ))
                        networkRecoveryJob = scope.launch {
                            BiliHttpClient.evictAllConnections()
                            checkpointPlayback(PlaybackReportEventType.PROGRESS)
                            onAutomaticStallRecovery()
                            onRefreshPlaybackSource(player.currentPosition.coerceAtLeast(0L), player.playWhenReady)
                        }
                        return
                    }
                    val backup = activeSource.backupAfterFailure(
                        failedNow = failedUrls,
                        previouslyFailed = latestFailedPlaybackUrls,
                        // An HTTP 403/5xx usually belongs to the CDN edge; try a different host
                        // before asking the API for another signed URL on the same route.
                        preferDifferentHost = httpStatus != null,
                    )
                    val lowerQuality = decoderFallbackQuality(availableQualities, currentQuality.id)
                    val recoveryCount = latestStallRecoveryCount
                    val failedTrackExhausted = failedUrls.isNotEmpty() && backup == null
                    val action = if (failureKind == PlaybackFailureKind.SOURCE) {
                        when {
                            recoveryCount == 0 && backup != null -> PlaybackStallRecoveryAction.SWITCH_BACKUP
                            failedTrackExhausted && canUseCompatibility && recoveryCount >= 1 ->
                                PlaybackStallRecoveryAction.GIVE_UP
                            recoveryCount <= 1 -> PlaybackStallRecoveryAction.REFRESH_SOURCE
                            else -> PlaybackStallRecoveryAction.GIVE_UP
                        }
                    } else playbackStallRecoveryAction(
                        recoveryCount = recoveryCount,
                        hasBackupUrl = backup != null,
                        hasLowerQuality = lowerQuality != null,
                        canUseCompatibility = canUseCompatibility,
                        failedTrackExhausted = failedTrackExhausted,
                    )
                    DiagnosticLogger.warning("player", "network_error_recovery", mapOf(
                        "videoId" to video.id, "errorCode" to error.errorCode,
                        "recoveryCount" to recoveryCount,
                        "failedTracks" to failedUrls.size, "action" to action.name.lowercase(),
                        "failedTrackExhausted" to failedTrackExhausted,
                        "routeRejectedWithHtml" to routeRejectedWithHtml,
                    ))
                    onPlaybackUrlsFailed(failedUrls)
                    if (action == PlaybackStallRecoveryAction.GIVE_UP) {
                        if (video.liveRoomId <= 0L &&
                            !compatibilityFallbackAttempted &&
                            shouldTryCompatibilityPlayback(error, activeSource)
                        ) {
                            networkRecoveryPending = true
                            val loggedStatus = httpStatus?.takeIf { isCompatibilityPlaybackHttpStatus(it) } ?: 0
                            networkRecoveryJob = scope.launch { startCompatibilityRecovery(loggedStatus) }
                            return
                        }
                        if (failureKind == PlaybackFailureKind.SOURCE) {
                            val message = playbackFailureMessage(failureKind, error.errorCodeName)
                            errorMessage = message.title
                            errorHint = if (compatibilityFallbackAttempted) {
                                compatibilityPlaybackFailureHint(error)
                            } else {
                                message.hint
                            }
                        } else {
                            errorMessage = "视频连接持续失败"
                            errorHint = if (compatibilityFallbackAttempted) {
                                compatibilityPlaybackFailureHint(error)
                            } else {
                                playbackNetworkFailureHint(error)
                            }
                        }
                        performanceDiagnostics.reportTerminalFailure(error)
                        return
                    }
                    networkRecoveryPending = true
                    networkRecoveryJob = scope.launch {
                        BiliHttpClient.evictAllConnections()
                        resumePosition = player.currentPosition.coerceAtLeast(0L)
                        resumePlayWhenReady = player.playWhenReady
                        errorMessage = null
                        errorHint = null
                        onAutomaticStallRecovery()
                        when (action) {
                            PlaybackStallRecoveryAction.SWITCH_BACKUP -> {
                                actionMessage = "当前线路加载失败，正在切换备用线路"
                                activeSource = requireNotNull(backup)
                                currentQuality = backup.quality
                            }
                            PlaybackStallRecoveryAction.REFRESH_SOURCE -> {
                                checkpointPlayback(PlaybackReportEventType.PROGRESS)
                                actionMessage = "当前线路加载失败，正在刷新播放地址"
                                onRefreshPlaybackSource(resumePosition, resumePlayWhenReady)
                            }
                            PlaybackStallRecoveryAction.DOWNGRADE_QUALITY -> {
                                actionMessage = "线路持续不稳定，正在降低画质"
                                networkFallbackQualityId = requireNotNull(lowerQuality).id
                            }
                            PlaybackStallRecoveryAction.GIVE_UP -> Unit
                        }
                    }
                } else if (failureKind == PlaybackFailureKind.AUDIO_DECODER && decoderBudget.claimAudio()) {
                    decoderBudget.failures.useCompatibleAudioOutput()
                    resumePosition = player.currentPosition.coerceAtLeast(0L)
                    resumePlayWhenReady = player.playWhenReady
                    errorMessage = null
                    errorHint = null
                    actionMessage = "音频解码异常，正在切换兼容音轨"
                    audioRecoveryPending = true
                } else if (fallback != null && qualitySwitchingId == null) {
                    errorMessage = null
                    errorHint = null
                    actionMessage = "正在尝试兼容编码与 ${fallback.quality.label}"
                    decoderRecoveryRequest = fallback
                } else if (failureKind == PlaybackFailureKind.OTHER &&
                    (error.errorCode == PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK || isSurfaceDetachTimeout(error)) &&
                    decoderBudget.claimRuntime()) {
                    resumePosition = player.currentPosition.coerceAtLeast(0L)
                    resumePlayWhenReady = player.playWhenReady
                    errorMessage = null
                    errorHint = null
                    actionMessage = "播放器状态异常，正在恢复播放"
                    playerRecoveryRevision++
                } else {
                    val message = playbackFailureMessage(failureKind, error.errorCodeName)
                    errorMessage = message.title
                    errorHint = message.hint
                    performanceDiagnostics.reportTerminalFailure(error)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                DiagnosticLogger.event(
                    category = "player",
                    name = "state_changed",
                    fields = mapOf(
                        "videoId" to video.id,
                        "state" to playbackState.diagnosticPlayerState(),
                        "bufferedPositionMs" to player.bufferedPosition,
                        "bufferedDurationMs" to player.totalBufferedDuration,
                        "positionMs" to player.currentPosition,
                        "playWhenReady" to player.playWhenReady,
                    ),
                )
                mediaEnded = playbackState == Player.STATE_ENDED
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    errorHint = null
                    latestOnPlaybackReady()
                    if (!resumePromptShown && initialResumePositionMs > 0L) {
                        resumePromptShown = true
                        resumePromptVisible = true
                        clearPlaybackFeedback()
                        controlsVisible = true
                        toolbarNavigationActive = true
                        interactionVersion++
                    }
                    if (!hasReportedStart) {
                        hasReportedStart = true
                        checkpointPlayback(PlaybackReportEventType.START)
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    if (video.liveRoomId > 0L) {
                        clearPlaybackFeedback()
                        controlsVisible = false
                        toolbarNavigationActive = false
                        errorMessage = "直播已结束"
                        errorHint = "主播已结束本场直播，请返回直播列表。"
                        return
                    }
                    // Completion is delayed by the short official-duration tail below.
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing || (playbackTail.positionMs != null && !playbackTail.complete && player.playWhenReady)
                DiagnosticLogger.event(
                    category = "player",
                    name = "is_playing_changed",
                    fields = mapOf(
                        "videoId" to video.id,
                        "playing" to playing,
                        "positionMs" to player.currentPosition,
                    ),
                )
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playWhenReadyState = playWhenReady
                DiagnosticLogger.event(
                    category = "player",
                    name = "play_when_ready_changed",
                    fields = mapOf(
                        "videoId" to video.id,
                        "ready" to playWhenReady,
                        "reason" to reason,
                        "positionMs" to player.currentPosition,
                    ),
                )
                if (!playWhenReady && player.currentPosition > 0L) {
                    checkpointPlayback(PlaybackReportEventType.PAUSE)
                }
            }
        }

        val decoderDiagnostics = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoInputFormatChanged(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format, decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                initializedVideoMime = format.sampleMimeType
            }
            override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                initializedVideoDecoder = decoderName
                DiagnosticLogger.event("player", "video_decoder_initialized", mapOf(
                    "decoder" to decoderName, "initializationMs" to initializationDurationMs,
                ))
            }
            override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                initializedAudioDecoder = decoderName
                DiagnosticLogger.event("player", "audio_decoder_initialized", mapOf(
                    "decoder" to decoderName, "initializationMs" to initializationDurationMs,
                ))
            }
        }
        player.addAnalyticsListener(decoderDiagnostics)
        player.addListener(listener)
        val lifecycleSession = PlaybackLifecycleSession(playbackLifecycle, start = {
            playerView.player = player
            // Compose disposes the previous keyed effect before starting this one. Do not prepare
            // in remember: that lets two high-bitrate buffers/decoders run during a source switch.
            DiagnosticLogger.event(
                category = "player",
                name = "engine_prepare",
                fields = mapOf(
                    "videoId" to video.id,
                    "engineId" to System.identityHashCode(player),
                    "qualityId" to activeSource.quality.id,
                    "bufferTargetBytes" to bufferBudget.targetBytes,
                ),
            )
            if (errorMessage == null) {
                engineStarted = true
                player.setPlaybackSpeed(playbackSpeed)
                player.prepare()
                player.playWhenReady = resumePlayWhenReady
            }
        }, release = release@{ background ->
            engineStarted = false
            if (player.isReleased) {
                networkRecoveryJob?.cancel()
                if (playerView.player === player) playerView.player = null
                return@release
            }
            try {
                if (background) {
                    resumePosition = if (video.liveRoomId > 0L) 0L
                        else playbackTail.positionMs ?: player.currentPosition.coerceAtLeast(0L)
                    resumePlayWhenReady = player.playWhenReady
                    buffering = false
                    isPlaying = false
                    DiagnosticLogger.event("player", "background_release", mapOf("videoId" to video.id,
                        "positionMs" to resumePosition, "playWhenReady" to resumePlayWhenReady))
                }
                DiagnosticLogger.event(
                    category = "player",
                    name = "engine_release",
                    fields = mapOf(
                        "videoId" to video.id,
                        "engineId" to System.identityHashCode(player),
                        "state" to player.playbackState.diagnosticPlayerState(),
                        "positionMs" to player.currentPosition,
                    ),
                )
                if (player.playbackState == Player.STATE_ENDED && playbackTail.complete) {
                    if (!hasReportedEnd) {
                        hasReportedEnd = true
                        checkpointPlayback(PlaybackReportEventType.END)
                    }
                } else {
                    checkpointPlayback(PlaybackReportEventType.EXIT)
                }
            } finally {
                // A reporting/persistence failure must not leave the old decoder or buffers alive.
                networkRecoveryJob?.cancel()
                trackSession?.close()
                player.removeListener(listener)
                performanceDiagnostics.snapshot(if (background) "background_release" else "release")
                player.removeAnalyticsListener(performanceDiagnostics)
                player.removeAnalyticsListener(decoderDiagnostics)
                val releaseAt = System.nanoTime()
                releasePlaybackPlayer(player, playerView)
                DiagnosticLogger.event("player", "release_duration", mapOf("playbackInstance" to performanceDiagnostics.playbackId, "elapsedMs" to (System.nanoTime() - releaseAt) / 1_000_000))
                DiagnosticLogger.event(
                    category = "player",
                    name = "engine_release_complete",
                    fields = mapOf(
                        "videoId" to video.id,
                        "engineId" to System.identityHashCode(player),
                    ),
                )
            }
        }, restart = {
            DiagnosticLogger.event("player", "foreground_recreate", mapOf("videoId" to video.id))
            val (freshSource, freshResolvedAt) = trackSession?.freshnessSnapshot()
                ?: (activeSource to sourceResolvedAtElapsedMs)
            if (errorMessage == null && playbackSourceNeedsRefresh(freshSource,
                    freshResolvedAt, SystemClock.elapsedRealtime(), System.currentTimeMillis())) {
                DiagnosticLogger.event("player", "foreground_source_refresh", mapOf("videoId" to video.id))
                onRefreshPlaybackSource(resumePosition, resumePlayWhenReady)
            } else {
                playerRecoveryRevision++
            }
        })
        playerView.bindSurfaceCallbacks(
            onLoss = { lifecycleSession.releaseForSurfaceLoss() },
            onRestored = { lifecycleSession.restoreAfterSurfaceLoss() },
        )
        onDispose {
            trackSession?.close()
            lifecycleSession.close()
            playerView.bindSurfaceCallbacks(onLoss = null, onRestored = null)
        }
    }

    LaunchedEffect(player, engineRunning) {
        if (!engineRunning) return@LaunchedEffect
        while (true) {
            delay(if (DiagnosticLogger.isRecording) 5000 else 30000)
            if (player.isReleased) return@LaunchedEffect
            performanceDiagnostics.snapshot()
            if (DiagnosticLogger.isRecording) DiagnosticLogger.event("player", "reproduction_snapshot", mapOf(
                "state" to player.playbackState.diagnosticPlayerState(),
                "positionMs" to player.currentPosition,
                "bufferedMs" to player.totalBufferedDuration,
                "videoMime" to player.videoFormat?.sampleMimeType,
                "width" to player.videoFormat?.width, "height" to player.videoFormat?.height,
                "bitrate" to player.videoFormat?.bitrate,
                "audioMime" to player.audioFormat?.sampleMimeType,
            ))
        }
    }

    // A recovered failure must not consume the budget for a much later, independent failure.
    // Start the reset only after a full minute of continuous playback; buffering, pausing or an
    // error restarts the interval, so rapid failure loops still hit MAX_AUTOMATIC_STALL_RECOVERIES.
    LaunchedEffect(player, engineRunning, isPlaying, buffering, errorMessage, automaticStallRecoveryCount) {
        if (!engineRunning || !shouldResetStallRecovery(
                recoveryCount = automaticStallRecoveryCount,
                isPlaying = isPlaying,
                buffering = buffering,
                hasError = errorMessage != null,
            )
        ) {
            return@LaunchedEffect
        }
        delay(STABLE_PLAYBACK_RECOVERY_RESET_MS)
        if (!player.isReleased &&
            player.playbackState == Player.STATE_READY &&
            shouldResetStallRecovery(
                recoveryCount = automaticStallRecoveryCount,
                isPlaying = isPlaying,
                buffering = buffering,
                hasError = errorMessage != null,
            )
        ) {
            onRecoveryBudgetReset()
        }
    }

    // Media3 can remain in STATE_BUFFERING forever without raising onPlayerError when a CDN
    // connection is half-open or a signed media URL has gone stale. Observe both playback and
    // buffered positions; only a full 10-second interval with no meaningful progress is treated
    // as a stall. Recovery is bounded: switch to a healthy backup, refresh the signed source, then
    // lower one quality level. Failed URLs stay deprioritized for the current playback session.
    LaunchedEffect(player, engineRunning, buffering, errorMessage, automaticStallRecoveryCount) {
        if (!engineRunning) return@LaunchedEffect
        withContext(Dispatchers.Main.immediate) {
            if (player.isReleased || !buffering || errorMessage != null) return@withContext
            var observedPositionMs = player.currentPosition.coerceAtLeast(0L)
            var observedBufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
            while (buffering && errorMessage == null) {
                delay(PLAYBACK_STALL_OBSERVATION_MS)
                if (player.isReleased || !buffering || errorMessage != null) return@withContext
                if (!player.playWhenReady) {
                    observedPositionMs = player.currentPosition.coerceAtLeast(0L)
                    observedBufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
                    continue
                }
                val latestPositionMs = player.currentPosition.coerceAtLeast(0L)
                val latestBufferedPositionMs = player.bufferedPosition.coerceAtLeast(0L)
                if (
                    playbackBufferMadeProgress(
                        previousPositionMs = observedPositionMs,
                        currentPositionMs = latestPositionMs,
                        previousBufferedPositionMs = observedBufferedPositionMs,
                        currentBufferedPositionMs = latestBufferedPositionMs,
                    )
                ) {
                    observedPositionMs = latestPositionMs
                    observedBufferedPositionMs = latestBufferedPositionMs
                    continue
                }

                val failedUrls = setOfNotNull(activeSource.url, activeSource.audioUrl)
                val backup = activeSource.backupAfterFailure(
                    failedNow = failedUrls,
                    previouslyFailed = failedPlaybackUrls,
                    preferDifferentHost = true,
                )
                val lowerQuality = decoderFallbackQuality(availableQualities, currentQuality.id)
                val recoveryAction = playbackStallRecoveryAction(
                    recoveryCount = automaticStallRecoveryCount,
                    hasBackupUrl = backup != null,
                    hasLowerQuality = lowerQuality != null,
                )
                DiagnosticLogger.warning(
                    category = "player",
                    name = "buffering_stall_detected",
                    fields = mapOf(
                        "videoId" to video.id,
                        "positionMs" to latestPositionMs,
                        "bufferedPositionMs" to latestBufferedPositionMs,
                        "recoveryCount" to automaticStallRecoveryCount,
                        "action" to recoveryAction.name.lowercase(),
                    ),
                )
                when (recoveryAction) {
                    PlaybackStallRecoveryAction.SWITCH_BACKUP -> {
                        BiliHttpClient.evictAllConnections()
                        resumePosition = latestPositionMs
                        resumePlayWhenReady = true
                        actionMessage = "视频连接无响应，正在切换备用线路"
                        onPlaybackUrlsFailed(failedUrls)
                        onAutomaticStallRecovery()
                        activeSource = requireNotNull(backup)
                        currentQuality = backup.quality
                    }

                    PlaybackStallRecoveryAction.REFRESH_SOURCE -> {
                        BiliHttpClient.evictAllConnections()
                        checkpointPlayback(PlaybackReportEventType.PROGRESS)
                        actionMessage = "视频连接无响应，正在刷新播放地址"
                        onPlaybackUrlsFailed(failedUrls)
                        onAutomaticStallRecovery()
                        onRefreshPlaybackSource(latestPositionMs, player.playWhenReady)
                    }

                    PlaybackStallRecoveryAction.DOWNGRADE_QUALITY -> {
                        val fallback = lowerQuality ?: return@withContext
                        BiliHttpClient.evictAllConnections()
                        actionMessage = "线路持续不稳定，正在从 ${currentQuality.label} 降至 ${fallback.label}"
                        onPlaybackUrlsFailed(failedUrls)
                        onAutomaticStallRecovery()
                        networkFallbackQualityId = fallback.id
                    }

                    PlaybackStallRecoveryAction.GIVE_UP -> {
                        onPlaybackUrlsFailed(failedUrls)
                        val dashHttpFailure = onDemandBudget.dashHttpFailure
                        if (video.liveRoomId <= 0L && activeSource.audioUrl != null &&
                            !compatibilityFallbackAttempted &&
                            (dashHttpFailure != null || onDemandBudget.malformedMedia)
                        ) {
                            startCompatibilityRecovery(dashHttpFailure ?: 0)
                            return@withContext
                        }
                        if (activeSource.compatibilityFallback && onDemandBudget.claimCompatibilityReroute()) {
                            val stalledSource = activeSource
                            val alreadyFailed = latestFailedPlaybackUrls + failedUrls
                            actionMessage = "兼容播放连接无响应，正在查找备用线路"
                            val alternate = stalledSource.compatibilityRouteAwayFrom(stalledSource.url, alreadyFailed)
                                ?: withTimeoutOrNull(COMPATIBILITY_ROUTE_LOOKUP_MS) {
                                    try {
                                        BiliApiClient.compatibilityPlaySource(video, requestCookie, stalledSource.quality.id)
                                            .compatibilityRouteAwayFrom(stalledSource.url, alreadyFailed)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                            if (player.isReleased || errorMessage != null || !buffering || activeSource != stalledSource) {
                                return@withContext
                            }
                            if (qualitySwitchingId != null) continue
                            DiagnosticLogger.warning("player", "compatibility_stall_reroute", mapOf(
                                "videoId" to video.id,
                                "result" to if (alternate == null) "no_alternate" else "switch_backup",
                                "qualityId" to stalledSource.quality.id,
                                "positionMs" to player.currentPosition,
                            ))
                            if (alternate != null) {
                                BiliHttpClient.evictAllConnections()
                                resumePosition = player.currentPosition.coerceAtLeast(0L)
                                resumePlayWhenReady = player.playWhenReady
                                sourceResolvedAtElapsedMs = SystemClock.elapsedRealtime()
                                activeSource = alternate
                                currentQuality = alternate.quality
                                availableQualities = alternate.availableQualities
                                actionMessage = "正在切换兼容播放备用线路"
                                return@withContext
                            }
                        }
                        errorMessage = "视频连接持续无响应"
                        errorHint = if (activeSource.compatibilityFallback) {
                            "兼容播放连接未响应，请按重试重新连接。"
                        } else {
                            "已自动切换线路、刷新地址并尝试降低画质，请按重试重新连接。"
                        }
                        performanceDiagnostics.reportTerminalFailure(
                            error = java.net.SocketTimeoutException(),
                            fallbackCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                        )
                    }
                }
                return@withContext
            }
        }
    }

    LaunchedEffect(player, engineRunning, controlsVisible, mediaEnded) {
        if (!engineRunning) return@LaunchedEffect
        while (true) {
            if (player.isReleased) return@LaunchedEffect
            val latestPosition = player.currentPosition.coerceAtLeast(0L)
            val latestDuration = player.duration
                .takeUnless { it == C.TIME_UNSET }
                ?.coerceAtLeast(0L)
                ?: 0L
            val now = SystemClock.uptimeMillis()
            if (video.liveRoomId <= 0L && player.playbackState == Player.STATE_ENDED && playbackTail.positionMs == null) {
                val officialEnd = playbackDisplayDurationMs(video, activeSource.declaredDurationMs, latestDuration, activeSource.isPreview)
                playbackTail.start(latestPosition, officialEnd, now, tailEnabled)
                if (pendingTailSeek >= 0L) {
                    playbackTail.seek(maxOf(latestPosition, pendingTailSeek), now)
                    pendingTailSeek = -1L
                }
                DiagnosticLogger.event("player", "tail_started", mapOf(
                    "videoId" to video.id, "mediaEndMs" to latestPosition,
                    "officialEndMs" to playbackTail.endMs, "paddingMs" to (playbackTail.endMs - latestPosition),
                ))
            }
            val alreadyComplete = playbackTail.complete
            val virtualPosition = playbackTail.tick(now, player.playWhenReady && !fineModeActive, playbackSpeed)
            val latestIsPlaying = player.isPlaying || (virtualPosition != null && !playbackTail.complete && player.playWhenReady && !fineModeActive)
            currentPosition = virtualPosition ?: latestPosition
            if (totalDuration != latestDuration) totalDuration = latestDuration
            if (isPlaying != latestIsPlaying) isPlaying = latestIsPlaying
            // Render the official endpoint for a frame before switching/replaying. A manual
            // endpoint seek is already complete on entry, so it still finishes immediately.
            if (alreadyComplete && playbackTail.complete && !hasReportedEnd) {
                DiagnosticLogger.event("player", "tail_completed", mapOf("videoId" to video.id, "positionMs" to currentPosition))
                finishPlayback()
            }
            delay(if (virtualPosition != null) 100L else if (controlsVisible) 250L else 1_000L)
        }
    }

    LaunchedEffect(player, engineRunning, video.id) {
        if (!engineRunning) return@LaunchedEffect
        while (true) {
            delay(15_000)
            if (player.isReleased) return@LaunchedEffect
            // A paused player must keep its PAUSE checkpoint as the latest action. Sending a
            // periodic PROGRESS while it is paused would make the server treat the same position
            // as an active playback heartbeat and could replace the pause event in the outbox.
            if (player.isPlaying && player.currentPosition >= 3_000L) {
                checkpointPlayback(PlaybackReportEventType.PROGRESS)
            }
        }
    }

    // Capture the target during composition. Reading mutable navigation flags after a delay can
    // select a button from the next state before AnimatedVisibility has attached that button.
    val controlFocusTarget = when {
        activePanel != null || errorMessage != null -> null
        !controlsVisible -> rootFocus
        toolbarNavigationActive -> playFocus
        else -> rootFocus
    }
    LaunchedEffect(video.id, controlFocusTarget, controlBarMountVersion) {
        val target = controlFocusTarget ?: return@LaunchedEffect
        withFrameNanos { }
        requestFocusConfirmed(target, isFocused = {
            when (target) {
                playFocus -> playFocused
                else -> rootFocused
            }
        }, attempts = 24)
    }

    fun clearPreviewResult() {
        previewResultActive = false
        previewResultTargetMs = -1L
        previewResultOffsetMs = 0L
        previewResultToken++
    }

    fun startPreview(
        direction: Int,
        controller: PreviewSeekController = previewSeekController,
        basePositionMs: Long = (playbackTail.positionMs ?: player.currentPosition.coerceAtLeast(0L)),
    ) {
        val duration = seekDuration.takeIf { it > 0L } ?: return
        val now = SystemClock.uptimeMillis()
        controller.start(direction, basePositionMs, now)
        previewBasePositionMs = basePositionMs
        previewTarget = controller.previewTargetMs(now, duration)
        previewDirection = direction
        previewActive = true
        // A fresh preview supersedes any lingering commit-result snapshot: clear it and bump the
        // hide token so a stale delayed hide can never close this new HUD.
        clearPreviewResult()
        interactionVersion++
    }

    fun updatePreview(controller: PreviewSeekController = previewSeekController) {
        val duration = seekDuration.takeIf { it > 0L } ?: return
        // The first actual repeat KeyDown explicitly activates the hold curve (anchored at THIS
        // moment, never at the initial KeyDown, so an ordinary short press stays at the fixed
        // +/-shortPressStepMs preview); later repeats keep updating the same preview continuously.
        controller.activateHold(SystemClock.uptimeMillis())
        previewTarget = controller.previewTargetMs(SystemClock.uptimeMillis(), duration)
        interactionVersion++
    }

    fun commitPreview(controller: PreviewSeekController = previewSeekController) {
        if (!controller.isActive) return
        if (seekDuration <= 0L) return
        // Commit exactly the last rendered preview target — the value the UI displayed — never
        // extrapolating through KeyUp dwell or a lost-KeyUp inactivity interval (which previously
        // jumped the seek far past the shown preview).
        val target = controller.commitLastTarget()
        // Only the hidden-controls ±10s preview keeps a "result" snapshot on the HUD after the
        // commit seek; the focused progress bar (5s) and fine positioning (1s) never do.
        val hiddenResult = controller === previewSeekController && !controlsVisible
        val baseMs = previewBasePositionMs.coerceAtLeast(0L)
        previewActive = false
        previewTarget = -1L
        previewDirection = 0
        // Exactly one seek per press/release cycle: repeats only move the preview target.
        seekPlayback(target)
        currentPosition = target
        interactionVersion++
        if (hiddenResult) {
            // Save the final target and the signed relative movement so the HUD shows e.g.
            // "已定位到 18:42 · 前进 02:18" instead of zeroing to -1/±0 and vanishing. Bumping
            // the token (re)starts the guarded 1500ms hide; any later preview/clear bumps it
            // again so this delayed hide is cancelled before it can close a new HUD.
            previewResultTargetMs = target
            previewResultOffsetMs = target - baseMs
            previewResultActive = true
            previewResultToken++
        } else {
            clearPreviewResult()
        }
    }

    fun cancelPreview() {
        // Ends every active preview WITHOUT committing. When fine positioning is active it is
        // cancelled too, restoring the recorded entry position and original play/pause state
        // (same semantics as a Back cancel), so external routes (panels, auto-hide) never leave
        // the player paused at a stray target.
        val wasFine = fineModeActive
        if (wasFine) fineModeActive = false
        previewSeekController.reset()
        barSeekController.reset()
        // Reset unconditionally (no-op when inactive): commitFineMode/cancelFineMode already
        // cleared fineModeActive before calling here, so the fine controller must not be left
        // with stale active state after a Back cancel or OK commit.
        fineSeekController.reset()
        previewActive = false
        previewTarget = -1L
        previewDirection = 0
        // Any external route (panel open, auto-hide, Back, fine mode) also clears the hidden
        // commit-result snapshot and invalidates its pending hide.
        clearPreviewResult()
        if (wasFine) {
            seekPlayback(fineModeEntryMs)
            currentPosition = fineModeEntryMs
            if (fineModeWasPlaying) player.play()
            isPlaying = player.isPlaying
        }
    }

    /** Auto-repeat KeyDowns continue an active preview in the same direction; a direction change restarts it. */
    fun onPreviewKeyDown(
        direction: Int,
        controller: PreviewSeekController = previewSeekController,
    ) {
        if (controller.isActive && previewDirection == direction) {
            updatePreview(controller)
        } else {
            startPreview(direction, controller)
        }
    }

    fun enterFineMode() {
        if (fineModeActive) return
        val duration = seekDuration.takeIf { it > 0L } ?: return
        // Anchor the fine adjustments on the in-flight preview target when one is visible,
        // otherwise on the live playback position; the entry position is recorded separately so
        // Back can restore it exactly (previews never seek, so the player is still at entryMs).
        val base = if (previewActive && previewTarget >= 0L) {
            previewTarget
        } else {
            (playbackTail.positionMs ?: player.currentPosition.coerceAtLeast(0L))
        }
        fineModeEntryMs = (playbackTail.positionMs ?: player.currentPosition.coerceAtLeast(0L))
        fineModeWasPlaying = isPlaying
        // Cancel any pending scrub preview WITHOUT committing: fine mode re-anchors from its base.
        cancelPreview()
        fineSeekController.reset()
        // No key is held on entry: a stale fineKeyHeld from a lost KeyUp before commit/cancel
        // must not turn the first press of the new session into a hold continuation.
        fineKeyHeld = false
        // Pause while fine-positioning; the original play state is restored on OK/Back.
        if (player.isPlaying) player.pause()
        isPlaying = player.isPlaying
        fineModeActive = true
        previewTarget = base
        previewDirection = 0
        interactionVersion++
        DiagnosticLogger.event(
            category = "player",
            name = "fine_mode_enter",
            fields = mapOf(
                "videoId" to video.id,
                "entryMs" to fineModeEntryMs,
                "baseMs" to base,
                "wasPlaying" to fineModeWasPlaying,
            ),
        )
    }

    /**
     * Fine positioning Left/Right press cycle: a fresh KeyDown (no key held) previews exactly
     * +/-1s accumulated from the last fine target — the target retained at KeyUp — so rapid
     * short presses always add exactly +/-1s each and are never mistaken for a hold. Only a
     * real auto-repeat KeyDown while the key is still held starts the 2x/4x/8x hold curve
     * (anchored at that first repeat); KeyUp ends the press without seeking and keeps the last
     * target for the next press. A direction change continues from the current target instead
     * of re-anchoring at the base. Only the preview target changes — no seek happens until OK
     * commits or Back cancels.
     */
    fun finePreviewKeyDown(direction: Int) {
        if (!fineModeActive) return
        val duration = seekDuration.takeIf { it > 0L } ?: return
        val now = SystemClock.uptimeMillis()
        if (fineKeyHeld && fineSeekController.isActive && previewDirection == direction) {
            // Real auto-repeat while the key is still held: the FIRST repeat anchors the hold
            // curve at this moment (never at the initial KeyDown); later repeats extend it
            // purely by time.
            fineSeekController.activateHold(now)
        } else {
            // Fresh press (or direction change): one short +/-1s step from the last target.
            // start() resets the hold anchor, so this press cannot inherit a stale curve.
            fineSeekController.start(direction, previewTarget.coerceAtLeast(0L), now)
        }
        fineKeyHeld = true
        previewTarget = fineSeekController.previewTargetMs(now, duration)
        previewDirection = direction
        interactionVersion++
    }

    fun commitFineMode() {
        if (!fineModeActive) return
        if (seekDuration <= 0L) return
        // Exactly one seek: the last fine-preview target (or the base when no adjustment was
        // made), then exit and restore the original play/pause state.
        val target = if (fineSeekController.isActive) {
            fineSeekController.commitLastTarget()
        } else {
            previewTarget.coerceAtLeast(0L)
        }
        fineModeActive = false
        fineKeyHeld = false
        cancelPreview()
        seekPlayback(target)
        currentPosition = target
        if (fineModeWasPlaying) player.play()
        isPlaying = player.isPlaying
        interactionVersion++
        DiagnosticLogger.event(
            category = "player",
            name = "fine_mode_commit",
            fields = mapOf(
                "videoId" to video.id,
                "targetMs" to target,
                "entryMs" to fineModeEntryMs,
            ),
        )
    }

    fun cancelFineMode() {
        if (!fineModeActive) return
        fineModeActive = false
        fineKeyHeld = false
        cancelPreview()
        // Restore the recorded entry position and the original play/pause state.
        seekPlayback(fineModeEntryMs)
        currentPosition = fineModeEntryMs
        if (fineModeWasPlaying) player.play()
        isPlaying = player.isPlaying
        interactionVersion++
        DiagnosticLogger.event(
            category = "player",
            name = "fine_mode_cancel",
            fields = mapOf(
                "videoId" to video.id,
                "entryMs" to fineModeEntryMs,
            ),
        )
    }

    LaunchedEffect(interactionVersion, controlsVisible, isPlaying, activePanel) {
        if (controlsVisible && isPlaying && activePanel == null && errorMessage == null) {
            delay(6_000)
            controlsVisible = false
            toolbarNavigationActive = false
            cancelPreview()
        }
    }

    // Safe inactivity fallback: if a scrub preview stops receiving updates (a lost KeyUp, a
    // stalled repeat stream, focus/panel churn) it auto-commits exactly one seek instead of
    // leaving the preview stuck. The fallback window sits far above the normal initial long-press
    // repeat delay, so ordinary holds are never committed early. Fine positioning is excluded:
    // its single seek is driven exclusively by OK/Back, never by inactivity.
    LaunchedEffect(player, engineRunning, video.id) {
        if (!engineRunning) return@LaunchedEffect
        while (true) {
            delay(250L)
            if (player.isReleased) return@LaunchedEffect
            val now = SystemClock.uptimeMillis()
            if (previewSeekController.shouldAutoCommit(now)) {
                commitPreview(previewSeekController)
            } else if (barSeekController.shouldAutoCommit(now)) {
                commitPreview(barSeekController)
            }
        }
    }

    // Hidden-controls commit-result HUD: the final target snapshot stays PREVIEW_RESULT_HOLD_MS
    // then fades out. Keyed on the incrementing previewResultToken, so any new preview/clear
    // (and the next commit) cancels this delayed hide immediately — a stale hide can never
    // close a newer HUD, and re-pressing Left/Right during the result reuses the same bubble
    // without waiting for it to disappear.
    LaunchedEffect(previewResultToken) {
        if (!previewResultActive) return@LaunchedEffect
        delay(PREVIEW_RESULT_HOLD_MS)
        previewResultActive = false
    }

    // Lightweight feedback fade: keyed on the incrementing playbackFeedbackToken so a repeated OK
    // during the fade cancels the stale hide and restarts the matching hold (pause 1500ms /
    // resume 800ms) afresh. The fade only hides the overlay — the video keeps its toggled state.
    LaunchedEffect(playbackFeedbackToken) {
        if (!playbackFeedbackVisible) return@LaunchedEffect
        delay(playbackFeedbackHoldMs(playbackFeedbackPaused))
        playbackFeedbackVisible = false
    }

    LaunchedEffect(actionMessage) {
        if (actionMessage != null) {
            delay(3_000)
            actionMessage = null
        }
    }

    LaunchedEffect(resumePromptVisible) {
        if (!resumePromptVisible) return@LaunchedEffect
        delay(RESUME_PROMPT_DURATION_MS)
        resumePromptVisible = false
    }

    LaunchedEffect(video.aid, requestCookie) {
        engagementState = runCatching {
            BiliApiClient.videoEngagementState(video, requestCookie)
        }.getOrDefault(BiliApiClient.VideoEngagementState())
    }

    LaunchedEffect(activePanel, video.aid, requestCookie, favoriteRetryKey) {
        if (activePanel != PlayerPanel.FAVORITE) return@LaunchedEffect
        favoriteLoading = true
        try {
            val options = BiliApiClient.favoriteFolderOptions(video, requestCookie)
            favoriteFolders = options
            selectedFavoriteFolderIds = options.filter(BiliApiClient.FavoriteFolderOption::selected)
                .mapTo(linkedSetOf(), BiliApiClient.FavoriteFolderOption::id)
            initialFavoriteFolderIds = selectedFavoriteFolderIds
            engagementState = engagementState.copy(favoriteFolderIds = selectedFavoriteFolderIds)
            favoriteError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            favoriteError = error.message ?: "收藏夹加载失败"
        } finally {
            favoriteLoading = false
        }
    }

    LaunchedEffect(player, engineRunning, video.liveRoomId, requestCookie, danmakuEnabled, danmakuRetryKey) {
        if (!engineRunning) return@LaunchedEffect
        if (video.liveRoomId <= 0L) return@LaunchedEffect
        danmakuItems = emptyList()
        danmakuError = null
        danmakuLoading = danmakuEnabled
        if (!danmakuEnabled) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            val pending = ArrayDeque<BiliApiClient.DanmakuItem>()
            val connection = launch {
                liveDanmakuStream(video.liveRoomId, requestCookie).collect { event ->
                    withContext(Dispatchers.Main.immediate) {
                        when (event) {
                            LiveDanmakuEvent.Connected -> {
                                danmakuLoading = false
                                danmakuError = null
                                DiagnosticLogger.event("live_danmaku", "connected", mapOf("roomId" to video.liveRoomId))
                            }
                            is LiveDanmakuEvent.Message -> {
                                if (player.isPlaying) {
                                    pending.addLast(event.item)
                                    while (pending.size > 800) pending.removeFirst()
                                }
                            }
                            is LiveDanmakuEvent.Reconnecting -> {
                                danmakuLoading = false
                                danmakuError = event.reason
                                DiagnosticLogger.event("live_danmaku", "reconnecting", mapOf("roomId" to video.liveRoomId))
                            }
                        }
                    }
                }
            }
            try {
                while (!player.isReleased) {
                    delay(200)
                    withContext(Dispatchers.Main.immediate) {
                        val cutoff = SystemClock.elapsedRealtime() - 20_000L
                        while (pending.isNotEmpty() && pending.first().timeMs < cutoff) pending.removeFirst()
                        if (!player.isPlaying) pending.clear()
                        val snapshot = pending.toList()
                        if (snapshot != danmakuItems) danmakuItems = snapshot
                    }
                }
            } finally {
                connection.cancel()
                DiagnosticLogger.event("live_danmaku", "closed", mapOf("roomId" to video.liveRoomId))
            }
        }
    }

    LaunchedEffect(player, engineRunning, video.cid, video.liveRoomId, requestCookie, danmakuEnabled, danmakuRetryKey) {
        if (!engineRunning) return@LaunchedEffect
        if (video.liveRoomId > 0L) return@LaunchedEffect
        if (!danmakuEnabled) return@LaunchedEffect
        val loadStartedAt = SystemClock.elapsedRealtime()
        if (danmakuWindow == null) {
            danmakuWindow = BiliApiClient.danmakuWindows.get(video.cid, requestCookie, loadStartedAt)
            if (danmakuWindow != null) DiagnosticLogger.event("danmaku", "window_cache_hit", mapOf("cid" to video.cid))
        }
        danmakuItems = withContext(Dispatchers.Default) { danmakuWindow?.snapshot().orEmpty() }
        if (danmakuRetryKey == 0) danmakuError = null
        danmakuLoading = false
        if (video.cid <= 0) {
            danmakuError = "当前视频没有可用的弹幕标识"
            return@LaunchedEffect
        }
        danmakuLoading = true
        try {
            withContext(Dispatchers.Main.immediate) {
                val window = danmakuWindow ?: run {
                    val view = BiliApiClient.danmakuView(video.cid, requestCookie)
                    val durationMs = video.durationSeconds.takeIf { it > 0 }?.times(1000L)
                        ?: player.duration.takeIf { it > 0 }
                    val countByDuration = durationMs?.let { ((it - 1L) / view.pageSizeMs + 1L).toInt() }
                    val segmentCount = minOf(countByDuration ?: 720,
                        view.segmentLimit.takeIf { it > 0 } ?: 720).coerceIn(1, 720)
                    DanmakuWindow(view.pageSizeMs, segmentCount, view.totalCount, view.specialDmUrls, view.expressions).also { danmakuWindow = it }
                }
                flow {
                    while (!player.isReleased) {
                        // Until media preparation applies its resume seek, use the requested
                        // resume position rather than downloading the beginning of the video.
                        val position = if (player.playbackState == Player.STATE_IDLE && player.currentPosition == 0L)
                            resumePosition else player.currentPosition
                        emit(window.segmentAt(position))
                        delay(250)
                    }
                }.distinctUntilChanged().collectLatest { segment ->
                    val position = (segment - 1L) * window.pageSizeMs
                    while (!player.isReleased) {
                        danmakuItems = withContext(Dispatchers.Default) { window.snapshot() }
                        val requests = window.requests(position)
                        if (requests.isEmpty()) {
                            danmakuLoading = false
                            danmakuError = null
                            return@collectLatest
                        }
                        danmakuLoading = true
                        var failed = false
                        try {
                            for (index in requests) {
                                val started = SystemClock.elapsedRealtime()
                                try {
                                    val items = BiliApiClient.danmakuSegment(video.cid, index, requestCookie)
                                    window.put(index, items, position)
                                    BiliApiClient.danmakuWindows.put(video.cid, requestCookie, window, SystemClock.elapsedRealtime())
                                    danmakuItems = withContext(Dispatchers.Default) { window.snapshot() }
                                    DiagnosticLogger.event("danmaku", "window_segment_ready", mapOf(
                                        "segment" to index, "targetSegment" to segment, "items" to items.size,
                                        "sinceLoadStartMs" to SystemClock.elapsedRealtime() - loadStartedAt,
                                        "loadMs" to SystemClock.elapsedRealtime() - started))
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    failed = true
                                    DiagnosticLogger.error("danmaku", "window_segment_failed", error,
                                        mapOf("segment" to index, "targetSegment" to segment))
                                    danmakuError = com.bili.tv.data.danmakuFailureHint(error, danmakuItems.isNotEmpty())
                                    // Access/format errors will not improve with rapid requests to
                                    // adjacent segments. A seek or explicit retry can start again.
                                    if (error is com.bili.tv.data.DanmakuResponseException && !error.retryable) return@collectLatest
                                }
                            }
                            if (!failed) danmakuError = null
                        } finally {
                            danmakuLoading = false
                        }
                        if (!failed) return@collectLatest
                        // Retry only after the previous attempt finishes. A periodic upstream tick
                        // would otherwise cancel a slow request before its own timeout/retries finish.
                        delay(30_000)
                        }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLogger.error("danmaku", "window_load_failed", error, mapOf("cid" to video.cid))
            danmakuError = com.bili.tv.data.danmakuFailureHint(error, danmakuItems.isNotEmpty())
        } finally {
            danmakuLoading = false
        }
    }

    LaunchedEffect(engineRunning, danmakuWindow, video.cid, video.liveRoomId, requestCookie, danmakuEnabled, danmakuSpecialEnabled, danmakuRetryKey) {
        if (!engineRunning || video.liveRoomId > 0L) return@LaunchedEffect
        val window = danmakuWindow
        if (!danmakuEnabled || !danmakuSpecialEnabled || window == null) {
            specialDanmakuItems = emptyList()
            expressionBitmaps = emptyMap()
            return@LaunchedEffect
        }
        kotlinx.coroutines.coroutineScope {
            if (window.specialDmUrls.isNotEmpty()) {
                launch {
                    if (window.specialPoolLoaded()) {
                        specialDanmakuItems = window.specialPoolItems()
                    } else {
                        val pool = BiliApiClient.danmakuSpecialPool(window.specialDmUrls, requestCookie)
                        window.setSpecialPoolItems(pool)
                        BiliApiClient.danmakuWindows.put(video.cid, requestCookie, window, SystemClock.elapsedRealtime())
                        specialDanmakuItems = pool
                    }
                }
            } else {
                specialDanmakuItems = emptyList()
            }
            if (window.expressions.isNotEmpty()) {
                launch {
                    val loaded = HashMap<String, android.graphics.Bitmap>()
                    val urls = window.expressions.map { it.imageUrl }.distinct().take(16)
                    for (url in urls) {
                        val bytes = BiliApiClient.danmakuExpressionImageBytes(url) ?: continue
                        val bmp = withContext(Dispatchers.Default) { decodeExpressionBitmap(bytes) } ?: continue
                        loaded[url] = bmp
                    }
                    expressionBitmaps = loaded
                }
            } else {
                expressionBitmaps = emptyMap()
            }
        }
    }

    LaunchedEffect(player, engineRunning, video.id) {
        if (!engineRunning) return@LaunchedEffect
        // 仅当 ExoPlayer 对当前 VOD 支持 COMMAND_SET_SPEED_AND_PITCH 时才显示倍速入口；
        // 支持时应用当前会话档位（进入新会话为设置默认倍速，画质切换重建 player 后恢复临时档位）。
        if (video.liveRoomId > 0L) {
            playbackSpeedSupported = false
            player.setPlaybackSpeed(1f)
            return@LaunchedEffect
        }
        playbackSpeedSupported = player.availableCommands.contains(Player.COMMAND_SET_SPEED_AND_PITCH)
        if (playbackSpeedSupported) {
            player.setPlaybackSpeed(playbackSpeed)
        }
    }

    LaunchedEffect(video.id, video.cid, subtitleDefaultEnabled, subtitleRetryKey) {
        // 只读取 B 站当前视频官方返回的字幕轨道；官方列表为空则工具栏隐藏字幕按钮。
        subtitleTracks = emptyList()
        subtitleCueCache = emptyMap()
        subtitleRetryableTrackIds = emptySet()
        subtitleCues = emptyList()
        subtitleEnabled = false
        activeSubtitleTrackId = null
        requestedSubtitleTrackId = null
        subtitleNotice = null
        subtitleLoading = true
        if (subtitleRetryKey == 0) subtitleError = null
        var loadFailed = false
        // 每个加载周期独占一个 token：期间用户手动选择/关闭会递增 token 使本周期失效。
        val requestToken = ++subtitleRequestToken
        val requestVideoId = video.id
        try {
            val tracks = try {
                BiliApiClient.subtitleTracks(video, requestCookie)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLogger.error(
                    category = "subtitle",
                    name = "tracks_load_failed",
                    throwable = error,
                    fields = mapOf("cid" to video.cid),
                )
                if (requestToken == subtitleRequestToken) {
                    subtitleError = "字幕列表加载失败，请重试"
                }
                return@LaunchedEffect
            }
            val verified = validateSubtitleTracks(tracks) { track ->
                withContext(Dispatchers.IO) { BiliApiClient.subtitleCues(track, requestCookie) }
            }
            if (requestToken != subtitleRequestToken || requestVideoId != video.id) return@LaunchedEffect
            subtitleTracks = verified.map { it.track }
            subtitleCueCache = verified.mapNotNull { result -> result.cues?.let { result.track.id to it } }.toMap()
            subtitleRetryableTrackIds = verified.filter { it.cues == null }.map { it.track.id }.toSet()
            // 默认关闭时只保留官方轨道列表；明确开启默认字幕时才加载首条轨道。
            val defaultTrack = subtitleAutoEnableTrack(subtitleTracks, subtitleDefaultEnabled)
            if (defaultTrack != null) {
                for (candidate in subtitleSameLanguageTracks(subtitleTracks, defaultTrack).sortedBy { if (it.id in subtitleCueCache) 0 else 1 }) {
                    if (requestToken != subtitleRequestToken) return@LaunchedEffect
                    requestedSubtitleTrackId = candidate.id
                    val cues = try {
                        subtitleCueCache[candidate.id] ?: withContext(Dispatchers.IO) { BiliApiClient.subtitleCues(candidate, requestCookie) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        DiagnosticLogger.error("subtitle", "cues_load_failed", error,
                            mapOf("cid" to video.cid))
                        if (requestToken == subtitleRequestToken) {
                            if (error is com.bili.tv.data.SubtitleContentException) {
                                subtitleTracks = subtitleTracks.filterNot { it.id == candidate.id }
                                subtitleRetryableTrackIds = subtitleRetryableTrackIds - candidate.id
                                continue
                            }
                            loadFailed = true
                            subtitleError = "字幕内容加载失败，请重试"
                        }
                        break
                    }
                    if (requestToken != subtitleRequestToken || requestVideoId != video.id) return@LaunchedEffect
                    if (cues.isEmpty()) {
                        subtitleTracks = subtitleTracks.filterNot { it.id == candidate.id }
                        subtitleRetryableTrackIds = subtitleRetryableTrackIds - candidate.id
                        subtitleNotice = "该语言轨道暂无字幕内容，可重新加载"
                        continue
                    }
                    activeSubtitleTrackId = candidate.id
                    subtitleCues = cues
                    subtitleEnabled = true
                    subtitleNotice = null
                    break
                }
            }
            if (!loadFailed && requestToken == subtitleRequestToken) subtitleError = null
        } finally {
            if (requestToken == subtitleRequestToken) subtitleLoading = false
        }
    }

    fun selectPlaybackSpeed(speed: Float) {
        if (speed !in OFFICIAL_PLAYBACK_SPEEDS) return
        playbackSpeed = speed
        // setPlaybackSpeed 保持音调不变（pitch=1）。
        player.setPlaybackSpeed(speed)
        actionMessage = "倍速 ${officialPlaybackSpeedLabel(speed)}"
    }

    fun selectSubtitleTrack(track: BiliApiClient.SubtitleTrack?) {
        // 每次选择（含关闭）都递增 token，使所有在途旧请求立即失效。
        val requestToken = ++subtitleRequestToken
        val requestVideoId = video.id
        requestedSubtitleTrackId = track?.id
        subtitleError = null
        subtitleNotice = null
        if (track == null) {
            activeSubtitleTrackId = null
            subtitleEnabled = false
            subtitleCues = emptyList()
            subtitleLoading = false
            return
        }
        subtitleLoading = true
        scope.launch {
            val cues = try {
                subtitleCueCache[track.id] ?: withContext(Dispatchers.IO) { BiliApiClient.subtitleCues(track, requestCookie) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLogger.error(
                    category = "subtitle",
                    name = "cues_load_failed",
                    throwable = error,
                    fields = mapOf("cid" to video.cid),
                )
                if (canCommitSubtitleCues(
                        requestVideoId, track.id, requestToken,
                        video.id, requestedSubtitleTrackId, subtitleRequestToken,
                    )
                ) {
                    if (error is com.bili.tv.data.SubtitleContentException) {
                        subtitleTracks = subtitleTracks.filterNot { it.id == track.id }
                        subtitleRetryableTrackIds = subtitleRetryableTrackIds - track.id
                        subtitleNotice = if (subtitleEnabled) "此轨道不可用，已保留原字幕" else "此轨道不可用"
                    } else {
                        subtitleRetryableTrackIds = subtitleRetryableTrackIds + track.id
                        subtitleError = if (subtitleEnabled) "字幕加载失败，已保留原字幕，请重试" else "字幕内容加载失败，请重试"
                    }
                    subtitleLoading = false
                }
                return@launch
            }
            // 只有仍是当前 video.id、当前选中轨道且 token 最新的请求才能提交 cue 状态。
            if (!canCommitSubtitleCues(
                    requestVideoId = requestVideoId,
                    requestTrackId = track.id,
                    requestToken = requestToken,
                    currentVideoId = video.id,
                    currentTrackId = requestedSubtitleTrackId,
                    currentToken = subtitleRequestToken,
                )
            ) {
                return@launch
            }
            if (cues.isEmpty()) {
                subtitleTracks = subtitleTracks.filterNot { it.id == track.id }
                subtitleRetryableTrackIds = subtitleRetryableTrackIds - track.id
                subtitleNotice = if (subtitleEnabled) "此轨道暂无内容，已保留原字幕" else "该轨道暂无字幕内容"
            } else {
                subtitleCueCache = subtitleCueCache + (track.id to cues)
                subtitleRetryableTrackIds = subtitleRetryableTrackIds - track.id
                activeSubtitleTrackId = track.id
                subtitleCues = cues
                subtitleEnabled = true
            }
            subtitleError = null
            subtitleLoading = false
        }
    }

    LaunchedEffect(player, engineRunning, video.cid, requestCookie) {
        if (!engineRunning) return@LaunchedEffect
        onlineViewerLabel = null
        if (video.cid <= 0) return@LaunchedEffect
        // Refresh the "watching now" count periodically so it stays live like the official player.
        while (!player.isReleased) {
            runCatching {
                BiliApiClient.onlineViewerLabel(video, requestCookie)
            }.getOrNull()?.let { onlineViewerLabel = it }
            delay(15_000)
        }
    }

    LaunchedEffect(activePanel, video.authorId) {
        if (activePanel != PlayerPanel.CREATOR || video.authorId <= 0 || creatorVideos.isNotEmpty()) {
            return@LaunchedEffect
        }
        creatorLoading = true
        creatorVideos = runCatching {
            BiliApiClient.creatorVideos(
                mid = video.authorId,
                page = 1,
                pageSize = 5,
                cookie = requestCookie,
            )
        }.getOrDefault(emptyList())
        creatorLoading = false
    }

    fun togglePlaybackState() {
        if (video.liveRoomId > 0L && !player.playWhenReady) {
            // A fresh media source drops the paused buffer and reopens FLV at the live
            // edge (or HLS at its default live position). A seek alone cannot do that
            // for non-seekable FLV streams. Keep the player and danmaku connection alive.
            val liveItem = player.currentMediaItem ?: return
            resumePosition = 0L
            resumePlayWhenReady = true
            playbackTail.reset()
            pendingTailSeek = -1L
            hasReportedEnd = false
            player.setMediaItem(liveItem)
            player.prepare()
            player.play()
            actionMessage = "正在同步直播，追赶实时画面"
        } else if (playbackTail.complete && hasReportedEnd) {
            playbackTail.reset()
            pendingTailSeek = -1L
            hasReportedEnd = false
            player.seekTo(0L)
            player.play()
        } else {
            playbackTail.tick(SystemClock.uptimeMillis(), isPlaying, playbackSpeed)
            if (isPlaying) player.pause() else player.play()
        }
        isPlaying = player.playWhenReady && (player.isPlaying || playbackTail.positionMs != null && !playbackTail.complete)
    }

    fun togglePlayback() {
        togglePlaybackState()
        controlsVisible = true
        toolbarNavigationActive = true
        interactionVersion++
    }

    // Hidden-controls OK: toggles play/pause WITHOUT opening the toolbar. controlsVisible stays
    // false, toolbarNavigationActive stays false; the
    // lightweight feedback overlay mirrors the new state and fades after the matching hold time.
    fun togglePlaybackHidden() {
        togglePlaybackState()
        interactionVersion++
        showPlaybackFeedback(paused = if (video.liveRoomId > 0L) !player.playWhenReady else !isPlaying)
    }

    fun toggleRepeat() {
        repeatEnabled = !repeatEnabled
        player.repeatMode = Player.REPEAT_MODE_OFF
        actionMessage = if (repeatEnabled) "已开启单集循环" else "已关闭循环播放"
        controlsVisible = true
        toolbarNavigationActive = true
        interactionVersion++
    }

    fun playFromStart() {
        playbackTail.reset()
        pendingTailSeek = -1L
        hasReportedEnd = false
        player.seekTo(0L)
        currentPosition = 0L
        resumePosition = 0L
        resumePromptVisible = false
        controlsVisible = true
        toolbarNavigationActive = true
        interactionVersion++
        progressStore.save(
            video = video,
            positionMs = 0L,
            durationMs = player.duration.takeUnless { it == C.TIME_UNSET }?.coerceAtLeast(0L) ?: totalDuration,
        )
        DiagnosticLogger.event(
            category = "player",
            name = "resume_restart_from_beginning",
            fields = mapOf(
                "videoId" to video.id,
                "resumeMs" to initialResumePositionMs,
            ),
        )
    }

    fun openPanel(panel: PlayerPanel) {
        if (panel == PlayerPanel.MORE) moreInitialAction = MoreAction.LIKE
        resumePromptVisible = false
        resumeRestartDetector.reset()
        cancelPreview()
        clearPlaybackFeedback()
        if (panel == PlayerPanel.DANMAKU) danmakuSettingPage = null
        activePanel = panel
        controlsVisible = true
        interactionVersion++
    }

    fun openDetailOverlay(item: VideoItem) {
        // Show the PGC detail as a full-screen overlay inside the player so the current playback
        // stays alive and returning never re-buffers or re-creates the player.
        detailOverlayVideo = item
        activePanel = PlayerPanel.DETAIL
        controlsVisible = false
        toolbarNavigationActive = false
        cancelPreview()
        clearPlaybackFeedback()
        interactionVersion++
    }

    fun closePanel() {
        if (activePanel == PlayerPanel.FAVORITE) {
            activePanel = PlayerPanel.MORE
            controlsVisible = true
            interactionVersion++
            return
        }
        danmakuSettingPage = null
        if (activePanel == PlayerPanel.DETAIL) detailOverlayVideo = null
        activePanel = null
        controlsVisible = true
        toolbarNavigationActive = true
        cancelPreview()
        clearPlaybackFeedback()
        interactionVersion++
    }

    fun selectQuality(
        quality: BiliApiClient.PlaybackQuality,
        requestedCodec: VideoCodec = preferredCodec,
        updateSessionQuality: Boolean = true,
        networkRecovery: Boolean = false,
        decoderRecovery: Boolean = false,
        compatibleAudio: Boolean = false,
        allowSameDecoderFormat: Boolean = false,
    ) {
        if (qualitySwitchingId != null) return
        if (!decoderRecovery && (
            quality.id <= 0 ||
            (
                quality.id == currentQuality.id &&
                    (video.liveRoomId > 0L || requestedCodec == activeSource.videoCodec)
                )
        )) {
            closePanel()
            return
        }
        val position = player.currentPosition.coerceAtLeast(0L)
        val shouldKeepPlaying = player.playWhenReady
        qualitySwitchingId = quality.id
        DiagnosticLogger.event(
            category = "player",
            name = "quality_switch_start",
            fields = mapOf(
                "videoId" to video.id,
                "fromQuality" to currentQuality.id,
                "requestedQuality" to quality.id,
                "requestedCodec" to requestedCodec.name,
                "positionMs" to position,
            ),
        )
        scope.launch {
            runCatching {
                if (video.liveRoomId > 0L) {
                    BiliApiClient.livePlaySource(
                        roomId = video.liveRoomId,
                        cookie = requestCookie,
                        requestedQuality = quality.id,
                    )
                } else if (activeSource.compatibilityFallback) {
                    BiliApiClient.compatibilityPlaySource(
                        video = video,
                        cookie = requestCookie,
                        requestedQuality = quality.id,
                    )
                } else {
                    BiliApiClient.playSource(
                        video = video,
                        cookie = requestCookie,
                        requestedQuality = quality.id,
                        requestedCodec = requestedCodec,
                        requestedAudioTrackMode = if (compatibleAudio) AudioTrackMode.COMPATIBLE else preferredAudioTrackMode,
                        representationSupported = deviceCapabilities::supports,
                    )
                }
            }.onSuccess { source ->
                val preferredSource = source.avoidingFailedPlaybackUrls(failedPlaybackUrls)
                if (decoderRecovery && !compatibleAudio && !allowSameDecoderFormat && !decoderRecoveryChangesFormat(activeSource, preferredSource)) {
                    errorMessage = "未找到可用的兼容编码"
                    errorHint = "请重试或选择较低画质。"
                    performanceDiagnostics.reportTerminalFailure()
                    qualitySwitchingId = null
                    return@onSuccess
                }
                resumePosition = if (video.liveRoomId > 0L) 0L else position
                resumePlayWhenReady = shouldKeepPlaying
                currentQuality = preferredSource.quality
                availableQualities = preferredSource.availableQualities
                if ((networkRecovery || decoderRecovery) && preferredSource.url == activeSource.url &&
                    preferredSource.audioUrl == activeSource.audioUrl) playerRecoveryRevision++
                sourceResolvedAtElapsedMs = SystemClock.elapsedRealtime()
                activeSource = preferredSource
                if (updateSessionQuality) onTemporaryQualityChanged(quality.id)
                DiagnosticLogger.event(
                    category = "player",
                    name = "quality_switch_success",
                    fields = mapOf(
                        "videoId" to video.id,
                        "requestedQuality" to quality.id,
                        "actualQuality" to preferredSource.quality.id,
                        "codec" to preferredSource.videoCodec.name,
                        "deviceQualityFallback" to preferredSource.deviceQualityFallback,
                        "compatibilityFallback" to preferredSource.compatibilityFallback,
                        "positionMs" to position,
                    ),
                )
                actionMessage = if (preferredSource.deviceQualityFallback) {
                    "电视不支持 ${quality.label}，已切换至 ${preferredSource.quality.label}"
                } else if (preferredSource.compatibilityFallback) {
                    "兼容播放模式最高支持 ${preferredSource.quality.label}"
                } else if (preferredSource.quality.id == quality.id) {
                    "已切换至 ${preferredSource.quality.label}"
                } else if (video.liveRoomId > 0L) {
                    "当前直播最高支持 ${preferredSource.quality.label}"
                } else {
                    "当前账号或视频最高支持 ${preferredSource.quality.label}"
                }
                closePanel()
            }.onFailure { error ->
                if (error is CancellationException) throw error
                if (networkRecovery || decoderRecovery) {
                    errorMessage = if (decoderRecovery) "视频解码恢复失败" else "视频连接持续失败"
                    errorHint = if (decoderRecovery) {
                        "已尝试切换备用编码或清晰度，请按重试或手动切换画质。"
                    } else {
                        "自动恢复未成功，请按重试重新获取播放地址。"
                    }
                    performanceDiagnostics.reportTerminalFailure(
                        error = error,
                        fallbackCode = if (decoderRecovery) {
                            PlaybackException.ERROR_CODE_DECODING_FAILED
                        } else {
                            PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                        },
                    )
                }
                actionMessage = error.message ?: "画质切换失败，请稍后重试"
                DiagnosticLogger.error(
                    category = "player",
                    name = "quality_switch_failed",
                    throwable = error,
                    fields = mapOf(
                        "videoId" to video.id,
                        "fromQuality" to currentQuality.id,
                        "requestedQuality" to quality.id,
                        "requestedCodec" to requestedCodec.name,
                        "positionMs" to position,
                    ),
                )
            }
            qualitySwitchingId = null
        }
    }

    LaunchedEffect(decoderRecoveryRequest) {
        val request = decoderRecoveryRequest ?: return@LaunchedEffect
        decoderRecoveryRequest = null
        selectQuality(request.quality, request.codec, updateSessionQuality = false, decoderRecovery = true,
            allowSameDecoderFormat = request.allowSameFormat)
    }

    LaunchedEffect(audioRecoveryPending) {
        if (!audioRecoveryPending) return@LaunchedEffect
        audioRecoveryPending = false
        selectQuality(currentQuality, activeSource.videoCodec, updateSessionQuality = false,
            decoderRecovery = true, compatibleAudio = true)
    }

    LaunchedEffect(networkFallbackQualityId) {
        val fallbackId = networkFallbackQualityId ?: return@LaunchedEffect
        networkFallbackQualityId = null
        availableQualities.firstOrNull { it.id == fallbackId }?.let { quality ->
            selectQuality(quality = quality, updateSessionQuality = false, networkRecovery = true)
        }
    }

    fun performAction(action: MoreAction) {
        if (actionBusy != null) return
        actionBusy = action
        val nextLiked = !engagementState.liked
        scope.launch {
            val result = runCatching {
                when (action) {
                    MoreAction.LIKE -> BiliApiClient.likeVideo(video, requestCookie, nextLiked)
                    MoreAction.COIN -> BiliApiClient.coinVideo(video, requestCookie)
                    MoreAction.FAVORITE -> error("收藏操作应通过收藏夹选择器完成")
                    MoreAction.WATCH_LATER -> {
                        if (!supportsWatchLater) error("当前内容不支持稍后再看")
                        if (!watchLater.snapshot.value.loaded || watchLater.snapshot.value.error != null) {
                            watchLater.refresh(sessionRevision, requestCookie, force = true)
                            watchLater.snapshot.value.error?.let { error(it) }
                        }
                        val added = watchLater.snapshot.value.resources.none { it.key == video.aid.toString() }
                        watchLater.set(video, sessionRevision, requestCookie, added)
                    }
                }
            }
            result.onSuccess { message ->
                engagementState = when (action) {
                    MoreAction.LIKE -> engagementState.copy(liked = nextLiked)
                    MoreAction.COIN -> engagementState.copy(coinCount = maxOf(1, engagementState.coinCount))
                    MoreAction.FAVORITE, MoreAction.WATCH_LATER -> engagementState
                }
                actionMessage = message
            }.onFailure { error ->
                if (error is CancellationException) throw error
                actionMessage = error.message ?: "操作失败，请稍后重试"
            }
            actionBusy = null
        }
    }

    fun saveFavoriteFolders() {
        if (actionBusy != null) return
        actionBusy = MoreAction.FAVORITE
        val previousFolderIds = favoriteFolders
            .filter(BiliApiClient.FavoriteFolderOption::selected)
            .mapTo(linkedSetOf(), BiliApiClient.FavoriteFolderOption::id)
        scope.launch {
            runCatching {
                BiliApiClient.updateFavoriteFolders(
                    video = video,
                    cookie = requestCookie,
                    previousFolderIds = previousFolderIds,
                    selectedFolderIds = selectedFavoriteFolderIds,
                )
            }.onSuccess { message ->
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                engagementState = engagementState.copy(favoriteFolderIds = selectedFavoriteFolderIds)
                if (BiliAuthStore(context).cookie == requestCookie) onFavoriteChanged(video, previousFolderIds, selectedFavoriteFolderIds)
                favoriteFolders = favoriteFolders.map { folder ->
                    folder.copy(selected = folder.id in selectedFavoriteFolderIds)
                }
                // 保存成功后，本次保存的选择成为新的基准，按钮回到“无需保存”状态。
                initialFavoriteFolderIds = selectedFavoriteFolderIds
                actionMessage = message
                if (activePanel == PlayerPanel.FAVORITE) closePanel()
            }.onFailure { error ->
                if (error is CancellationException) throw error
                favoriteError = error.message ?: "收藏操作失败，请稍后重试"
            }
            actionBusy = null
        }
    }

    LaunchedEffect(player, engineRunning, skipOpeningEndingEnabled, activeSource.skipSegments) {
        if (!engineRunning) return@LaunchedEffect
        var handledSegment: BiliApiClient.PlaybackSkipSegment? = null
        try {
            while (!player.isReleased) {
                val position = player.currentPosition.coerceAtLeast(0L)
                val countdownMessage = skipNoticeMessageAt(
                    positionMs = position,
                    enabled = skipOpeningEndingEnabled,
                    segments = activeSource.skipSegments,
                )
                if (skipCountdownMessage != countdownMessage) {
                    skipCountdownMessage = countdownMessage
                }
                val segment = skipSegmentAt(
                    positionMs = position,
                    enabled = skipOpeningEndingEnabled,
                    segments = activeSource.skipSegments,
                )
                if (segment == null) {
                    handledSegment = null
                } else if (segment != handledSegment) {
                    handledSegment = segment
                    val durationMs = player.duration.takeUnless { it == C.TIME_UNSET }
                        ?.coerceAtLeast(0L)
                        ?: totalDuration
                    val targetMs = if (durationMs > 0L) {
                        segment.endMs.coerceAtMost(durationMs)
                    } else {
                        segment.endMs
                    }
                    seekPlayback(targetMs)
                    actionMessage = when (segment.type) {
                        BiliApiClient.PlaybackSkipType.OPENING -> "已跳过片头"
                        BiliApiClient.PlaybackSkipType.ENDING -> "已跳过片尾"
                    }
                }
                delay(150L)
            }
        } finally {
            if (skipCountdownMessage != null) skipCountdownMessage = null
        }
    }

    LaunchedEffect(player, engineRunning, playbackEndBehavior, nextVideo, video.liveRoomId) {
        if (!engineRunning) return@LaunchedEffect
        if (video.liveRoomId > 0L) {
            nextUpPresentation = null
            return@LaunchedEffect
        }
        val upcoming = nextVideo
        if (playbackEndBehavior != PlaybackEndBehavior.PLAY_NEXT || upcoming == null) {
            nextUpPresentation = null
            return@LaunchedEffect
        }
        try {
            while (true) {
                val position = currentPosition
                val duration = latestSeekDuration
                val seconds = nextUpCountdownSeconds(
                    remainingMs = duration - position,
                    playing = isPlaying,
                    durationMs = duration,
                )
                val presentation = seconds?.let {
                    NextUpPresentation(
                        title = nextUpTitle(upcoming),
                        seconds = it,
                    )
                }
                if (nextUpPresentation != presentation) nextUpPresentation = presentation
                delay(250L)
            }
        } finally {
            nextUpPresentation = null
        }
    }

    BackHandler {
        when {
            activePanel == PlayerPanel.DANMAKU && danmakuSettingPage != null -> {
                lastExitBackAt = 0L
                danmakuSettingPage = null
            }
            activePanel != null -> {
                lastExitBackAt = 0L
                closePanel()
            }
            controlsVisible -> {
                lastExitBackAt = 0L
                resumePromptVisible = false
                resumeRestartDetector.reset()
                cancelPreview()
                clearPlaybackFeedback()
                controlsVisible = false
                toolbarNavigationActive = false
            }
            else -> {
                val now = SystemClock.elapsedRealtime()
                clearPlaybackFeedback()
                if (now - lastExitBackAt <= PLAYER_BACK_CONFIRM_WINDOW_MS) {
                    onBack()
                } else {
                    lastExitBackAt = now
                    actionMessage = "再按一次返回键退出播放"
                }
            }
        }
    }

    val subtitleBarHeight = with(LocalDensity.current) { controlBarHeightPx.toDp() }
    val subtitleBottom by animateDpAsState(
        targetValue = if (controlsVisible && activePanel == null && controlBarHeightPx > 0) {
            (subtitleBarHeight - 44.dp).coerceAtLeast(36.dp)
        } else {
            36.dp
        },
        animationSpec = tween(180),
        label = "subtitleBottom",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back) return@onPreviewKeyEvent false
                // Fine positioning mode owns every key while active: Left/Right move the preview
                // target (+/-1s, very slow hold), OK commits exactly one seek and restores the
                // original play state, Up/Down are consumed so focus stays on the progress bar.
                // Back is handled by the dedicated BackHandler registered after the root one, so
                // it cancels fine mode instead of closing the control bar first.
                if (fineModeActive && errorMessage == null) {
                    if (event.type == KeyEventType.KeyUp) {
                        // KeyUp ends the current fine press WITHOUT seeking: the rendered target
                        // stays as the base for the next short press (the next fresh start()
                        // clears the hold anchor), so a new KeyDown accumulates exactly +/-1s
                        // instead of being misread as a hold continuation. Fine mode still seeks
                        // exactly once, at OK.
                        if (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) {
                            fineKeyHeld = false
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    return@onPreviewKeyEvent when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            commitFineMode()
                            true
                        }
                        Key.DirectionLeft -> {
                            finePreviewKeyDown(-1)
                            true
                        }
                        Key.DirectionRight -> {
                            finePreviewKeyDown(1)
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                }
                // Pressing UP while the recommendations row is open closes it and hands focus
                // back to the toolbar that was active before it opened.
                if (
                    activePanel == PlayerPanel.RECOMMENDATIONS &&
                    errorMessage == null &&
                    event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionUp
                ) {
                    closePanel()
                    return@onPreviewKeyEvent true
                }
                if (activePanel != null || errorMessage != null) return@onPreviewKeyEvent false
                // The resume prompt's double-left restart must work even while the toolbar is
                // focused (the player opens there), so handle it before toolbar navigation blocks
                // the remaining keys.
                if (
                    resumePromptVisible &&
                    event.type == KeyEventType.KeyDown &&
                    event.key == Key.DirectionLeft
                ) {
                    if (resumeRestartDetector.registerPress(SystemClock.uptimeMillis())) {
                        resumePromptVisible = false
                        cancelPreview()
                        playFromStart()
                        actionMessage = "已从头播放"
                    }
                    return@onPreviewKeyEvent true
                }
                if (toolbarNavigationActive) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) {
                    return@onPreviewKeyEvent when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> true
                        Key.DirectionLeft, Key.DirectionRight -> {
                            // A live edge has no seekable point. VOD commits exactly one seek
                            // when the key is released.
                            if (video.liveRoomId <= 0L) commitPreview()
                            true
                        }
                        else -> false
                    }
                }
                if (event.type == KeyEventType.KeyDown) {
                    lastExitBackAt = 0L
                    interactionVersion++
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                            resumeRestartDetector.reset()
                            cancelPreview()
                            // Hidden controls: OK only toggles playback and shows the lightweight
                            // feedback overlay — the toolbar stays hidden, toolbar navigation stays
                            // off and the direct focus is untouched. KeyUp below is consumed
                            // without toggling a second time.
                            togglePlaybackHidden()
                            true
                        }

                        Key.DirectionLeft -> {
                            resumeRestartDetector.reset()
                            if (video.liveRoomId <= 0L) {
                                // A scrub press supersedes the lightweight play feedback.
                                clearPlaybackFeedback()
                                // Hidden controls: Left/Right drives the compact scrub preview
                                // only — the full toolbar stays hidden (see PlayerScrubHud).
                                onPreviewKeyDown(-1)
                            }
                            true
                        }

                        Key.DirectionRight -> {
                            resumeRestartDetector.reset()
                            resumePromptVisible = false
                            if (video.liveRoomId <= 0L) {
                                // A scrub press supersedes the lightweight play feedback.
                                clearPlaybackFeedback()
                                onPreviewKeyDown(1)
                            }
                            true
                        }

                        Key.DirectionUp, Key.DirectionDown -> {
                            resumeRestartDetector.reset()
                            resumePromptVisible = false
                            cancelPreview()
                            // Opening the toolbar also clears the lightweight play feedback.
                            clearPlaybackFeedback()
                            controlsVisible = true
                            toolbarNavigationActive = true
                            true
                        }

                        else -> {
                            resumeRestartDetector.reset()
                            clearPlaybackFeedback()
                            controlsVisible = true
                            toolbarNavigationActive = true
                            false
                        }
                    }
                } else {
                    false
                }
            },
    ) {
        AndroidView(
            factory = { playerView },
            modifier = Modifier.fillMaxSize(),
            update = { view -> bindPlaybackPlayer(view, player) },
        )

        AnimatedVisibility(
            visible = buffering && errorMessage == null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(animationSpec = tween(100)),
            exit = fadeOut(animationSpec = tween(80)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f)),
            ) {
                BiliLoadingIndicator(message = "视频缓冲中…")
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .size(1.dp)
                .focusRequester(rootFocus)
                .onFocusChanged { rootFocused = it.isFocused }
                .focusable(),
        )

        DanmakuOverlay(
            items = danmakuItems,
            specialPoolItems = specialDanmakuItems,
            expressions = danmakuWindow?.expressions.orEmpty(),
            expressionBitmaps = expressionBitmaps,
            player = player,
            realtime = video.liveRoomId > 0L,
            enabled = danmakuEnabled,
            specialEnabled = danmakuSpecialEnabled,
            areaPercent = danmakuArea,
            size = danmakuSize,
            opacity = danmakuOpacity,
            speed = danmakuSpeed,
            filters = danmakuFilters,
        )

        AnimatedVisibility(
            visible = resumePromptVisible && activePanel == null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 164.dp),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(70)),
        ) {
            ResumePlaybackPrompt(
                positionMs = initialResumePositionMs,
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && activePanel == null && errorMessage == null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 22.dp, end = 26.dp),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(70)),
        ) {
            // 复用全局统一时间胶囊（88x38dp、12dp 圆角、深蓝黑半透明横向渐变、1dp 低透明白
            // 描边、HH:mm 19sp SemiBold、无图标），显示时机不变：仍只随控制栏
            // （controlsVisible && activePanel == null）出现，纯展示不聚焦不拦截按键。
            TimeCapsule()
        }

        AnimatedVisibility(
            visible = controlsVisible && activePanel == null && errorMessage == null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(70)),
        ) {
            Box(Modifier.onSizeChanged { controlBarHeightPx = it.height }) {
            PlayerControlBar(
                video = video,
                isLive = video.liveRoomId > 0L,
                isPlaying = isPlaying,
                currentPosition = currentPosition,
                totalDuration = seekDuration,
                displayDuration = displayDuration,
                hasCollection = playlist.size > 1,
                showCreator = showCreator,
                repeatEnabled = repeatEnabled,
                skipOpeningEndingEnabled = skipOpeningEndingEnabled,
                speedSupported = playbackSpeedSupported,
                subtitleAvailable = subtitleTracks.isNotEmpty() || subtitleError != null,
                skipSegments = activeSource.skipSegments,
                publishedText = publishedText,
                onlineViewerLabel = onlineViewerLabel,
                resumePromptVisible = resumePromptVisible,
                playFocus = playFocus,
                progressFocus = progressFocus,
                onMounted = { controlBarMountVersion++ },
                onPlayFocusChanged = { playFocused = it },
                onProgressFocusChanged = { progressFocused = it },
                onPlayPause = ::togglePlayback,
                onOpenRecommendations = { openPanel(PlayerPanel.RECOMMENDATIONS) },
                previewActive = previewActive,
                previewTargetMs = previewTarget,
                // The visible toolbar's progress bar scrubs with its own slower parameterized
                // controller (5s short press, slow hold); the hidden path keeps the default 10s.
                onPreviewKeyDown = { direction -> onPreviewKeyDown(direction, barSeekController) },
                onPreviewKeyUp = { commitPreview(barSeekController) },
                onPreviewCancel = ::cancelPreview,
                fineModeActive = fineModeActive,
                onFineMode = ::enterFineMode,
                onNext = {
                    if (nextVideo != null) {
                        // The next playlist part carries the exact cid of the part the user asked
                        // to play next — pin it so a remote resume cannot override it. For a
                        // single-part video the next target is a related suggestion instead, which
                        // stays unpinned like any other recommendation.
                        onPlayVideo(
                            nextVideo,
                            nextPlaybackExplicitPart(nextInPlaylist),
                            true,
                            null,
                        )
                    } else {
                        actionMessage = "已经是最后一个视频"
                    }
                },
                onDanmaku = { openPanel(PlayerPanel.DANMAKU) },
                onQuality = { openPanel(PlayerPanel.QUALITY) },
                onSpeed = { openPanel(PlayerPanel.SPEED) },
                onSubtitle = { openPanel(PlayerPanel.SUBTITLE) },
                onCollection = { openPanel(PlayerPanel.COLLECTION) },
                onCreator = { openPanel(PlayerPanel.CREATOR) },
                onMore = { openPanel(PlayerPanel.MORE) },
                onRepeat = ::toggleRepeat,
                onSkipOpeningEnding = {
                    val enabled = !skipOpeningEndingEnabled
                    onSkipOpeningEndingChanged(enabled)
                    actionMessage = when {
                        !enabled -> "已关闭跳过片头片尾"
                        activeSource.skipSegments.isEmpty() -> "已开启；当前视频暂无 B 站官方片头片尾范围"
                        else -> "已开启跳过片头片尾"
                    }
                },
                onExit = onBack,
            )
            }
        }

        // 官方字幕随底栏显隐移动；底栏高度来自实际测量，包含进度条聚焦时的高度变化。
        // 纯展示（无点击/焦点），最多两行，白字黑阴影，背景按当前账号设置。currentPosition 驱动纯函数
        // 二分查找当前 cue，Seek/暂停/倍速后自然同步。
        SubtitleOverlay(
            cues = subtitleCues,
            enabled = engineStarted && subtitleEnabled,
            player = player,
            fontSize = subtitleFontSize,
            backgroundEnabled = subtitleBackgroundEnabled,
            bottomPadding = subtitleBottom,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Fine positioning mode: the dedicated BackHandler is registered AFTER the root one, so
        // an enabled handler here wins and cancels fine mode (restoring entry position/state)
        // instead of letting the root BackHandler close the control bar first.
        if (fineModeActive && errorMessage == null) {
            BackHandler {
                cancelFineMode()
            }
        }
        AnimatedVisibility(
            visible = fineModeActive && errorMessage == null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 250.dp),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(70)),
        ) {
            FinePositioningOverlay(
                targetMs = previewTarget,
                entryMs = fineModeEntryMs,
                totalDurationMs = displayDuration,
            )
        }

        // Hidden-controls Left/Right shows only this compact scrub bubble (progress + time +
        // relative offset) instead of the full toolbar; Up/Down still opens the full toolbar.
        // After a commit seek the bubble switches to the "result" snapshot (final target +
        // 前进/后退 offset) for PREVIEW_RESULT_HOLD_MS, reusing the same HUD without re-popping.
        AnimatedVisibility(
            visible = (previewActive || previewResultActive) &&
                video.liveRoomId <= 0L && !controlsVisible &&
                activePanel == null && errorMessage == null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 110.dp),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(200)),
        ) {
            PlayerScrubHud(
                previewTargetMs = previewTarget,
                currentPositionMs = currentPosition,
                totalDurationMs = seekDuration,
                displayDurationMs = displayDuration,
                resultTargetMs = previewResultTargetMs,
                resultOffsetMs = previewResultOffsetMs,
            )
        }

        // Hidden-controls OK feedback: a lightweight centered play/pause icon plus a thin bottom
        // progress strip (current/total + thin bar) with a concise "↑/↓ 打开控制栏" hint. It is
        // purely informational — no toolbar buttons, no focusable elements, no input interception
        // — and fades after the matching hold time (pause 1500ms / resume 800ms) without touching
        // the toggled playback state.
        AnimatedVisibility(
            visible = playbackFeedbackVisible &&
                !controlsVisible && activePanel == null && errorMessage == null && !fineModeActive,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(240)),
        ) {
            PlaybackFeedbackOverlay(
                paused = playbackFeedbackPaused,
                currentPositionMs = currentPosition,
                totalDurationMs = seekDuration,
                displayDurationMs = displayDuration,
                showProgress = video.liveRoomId <= 0L,
            )
        }

        AnimatedVisibility(
            visible = activePanel == PlayerPanel.RECOMMENDATIONS,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(
                animationSpec = tween(140),
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = tween(100)),
            exit = slideOutVertically(
                animationSpec = tween(110),
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = tween(80)),
        ) {
            RecommendationsRow(
                loading = relatedLoading,
                videos = relatedVideos,
                onSelect = { item ->
                    if (item.isPgc || item.seasonId > 0) {
                        openDetailOverlay(item)
                    } else {
                        onOpenVideo(item)
                    }
                },
            )
        }

        val overlayMessage = skipCountdownMessage ?: actionMessage
        AnimatedVisibility(
            visible = overlayMessage != null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
            enter = fadeIn(animationSpec = tween(90)),
            exit = fadeOut(animationSpec = tween(70)),
        ) {
            Text(
                text = overlayMessage.orEmpty(),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.52f),
                                Color.Black.copy(alpha = 0.78f),
                            ),
                        ),
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 22.dp, vertical = 12.dp),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        // Auto-play-next status card pinned to the bottom-right safe area, above the bottom
        // control bar. Purely informational: compact, non-focusable, no cover/buttons/OK-Back
        // hints, no input interception, no focus request and no scrim. It shows exactly three
        // elements — the fixed secondary label "接下来播放", the next title (one line, ellipsized)
        // and a fixed-width 5..1 countdown in BiliPink — on a dark semi-transparent rounded
        // surface with a subtle 1dp border; the fixed-width countdown slot keeps the card from
        // resizing on ticks.
        val nextUp = nextUpPresentation
        AnimatedVisibility(
            visible = nextUp != null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 164.dp),
            enter = slideInHorizontally(
                animationSpec = tween(150),
                initialOffsetX = { it / 3 },
            ) + slideInVertically(
                animationSpec = tween(150),
                initialOffsetY = { it / 2 },
            ) + fadeIn(animationSpec = tween(150)),
            exit = slideOutHorizontally(
                animationSpec = tween(95),
                targetOffsetX = { it / 3 },
            ) + slideOutVertically(
                animationSpec = tween(95),
                targetOffsetY = { it / 2 },
            ) + fadeOut(animationSpec = tween(95)),
        ) {
            val presentation = nextUp ?: return@AnimatedVisibility
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .widthIn(min = 360.dp, max = 420.dp)
                    .heightIn(min = 72.dp, max = 84.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp),
                ) {
                    Text(
                        text = "接下来播放",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = presentation.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = presentation.seconds.toString(),
                    modifier = Modifier.width(28.dp),
                    color = BiliPink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }

        AnimatedVisibility(
            visible = activePanel != null,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(
                animationSpec = tween(140),
                initialOffsetX = { it },
            ) + fadeIn(animationSpec = tween(100)),
            exit = slideOutHorizontally(
                animationSpec = tween(110),
                targetOffsetX = { it },
            ) + fadeOut(animationSpec = tween(80)),
        ) {
            when (activePanel) {
                PlayerPanel.DANMAKU -> DanmakuPanel(
                    enabled = danmakuEnabled,
                    specialEnabled = danmakuSpecialEnabled,
                    areaPercent = danmakuArea,
                    size = danmakuSize,
                    opacity = danmakuOpacity,
                    speed = danmakuSpeed,
                    filters = danmakuFilters,
                    settingPage = danmakuSettingPage,
                    itemCount = danmakuItems.size + if (danmakuSpecialEnabled) specialDanmakuItems.size else 0,
                    totalCount = danmakuWindow?.reportedTotalCount ?: 0L,
                    windowComplete = danmakuWindow?.isComplete() ?: true,
                    loading = danmakuLoading,
                    error = danmakuError,
                    retryable = video.cid > 0L || video.liveRoomId > 0L,
                    realtime = video.liveRoomId > 0L,
                    onRetry = { if (!danmakuLoading) danmakuRetryKey++ },
                    onToggle = { onDanmakuEnabledChanged(!danmakuEnabled) },
                    onSpecialToggle = { onDanmakuSpecialEnabledChanged(!danmakuSpecialEnabled) },
                    onOpenSetting = { danmakuSettingPage = it },
                    onAreaSelected = {
                        onDanmakuAreaChanged(it)
                        danmakuSettingPage = null
                    },
                    onOpacitySelected = {
                        onDanmakuOpacityChanged(it)
                        danmakuSettingPage = null
                    },
                    onSizeSelected = {
                        onDanmakuSizeChanged(it)
                        danmakuSettingPage = null
                    },
                    onSpeedSelected = {
                        onDanmakuSpeedChanged(it)
                        danmakuSettingPage = null
                    },
                    onFilterScrollChanged = onDanmakuFilterScrollChanged,
                    onFilterTopChanged = onDanmakuFilterTopChanged,
                    onFilterBottomChanged = onDanmakuFilterBottomChanged,
                    onFilterColorChanged = onDanmakuFilterColorChanged,
                    onBackToSettings = { danmakuSettingPage = null },
                    onClose = ::closePanel,
                )

                PlayerPanel.QUALITY -> QualityPanel(
                    qualities = availableQualities,
                    currentQuality = currentQuality,
                    switchingId = qualitySwitchingId,
                    onSelect = { selectQuality(it) },
                    onClose = ::closePanel,
                )

                PlayerPanel.SPEED -> SpeedPanel(
                    currentSpeed = playbackSpeed,
                    onSelect = ::selectPlaybackSpeed,
                    onClose = ::closePanel,
                )

                PlayerPanel.SUBTITLE -> SubtitlePanel(
                    tracks = subtitleTracks,
                    activeTrackId = activeSubtitleTrackId,
                    retryableTrackIds = subtitleRetryableTrackIds,
                    notice = subtitleNotice,
                    enabled = subtitleEnabled,
                    loading = subtitleLoading,
                    error = subtitleError,
                    fontSize = subtitleFontSize,
                    backgroundEnabled = subtitleBackgroundEnabled,
                    onSelect = ::selectSubtitleTrack,
                    onRetry = {
                        val track = subtitleTracks.firstOrNull { it.id == requestedSubtitleTrackId }
                        if (!subtitleLoading) {
                            if (track != null) selectSubtitleTrack(track) else subtitleRetryKey++
                        }
                    },
                    onFontSizeChanged = onSubtitleFontSizeChanged,
                    onBackgroundEnabledChanged = onSubtitleBackgroundEnabledChanged,
                    onClose = ::closePanel,
                )

                PlayerPanel.COLLECTION -> CollectionPanel(
                    items = playlist,
                    currentIndex = currentIndex,
                    // Playlist parts carry the exact cid of the selected 分P: pin it so a remote
                    // resume lookup cannot override the part the user explicitly picked.
                    onSelect = { item -> onPlayVideo(item, true, false, null) },
                    onClose = ::closePanel,
                )

                PlayerPanel.CREATOR -> CreatorPanel(
                    video = video,
                    loading = creatorLoading,
                    videos = creatorVideos,
                    // Creator submissions are fresh archive-list entries carrying only the FIRST
                    // part's cid — like recommendations they stay unpinned so a remote resume may
                    // still pick the exact part.
                    onPlayVideo = { item -> onPlayVideo(item, false, false, null) },
                    onOpenCreator = {
                        onOpenCreator(video.authorId, video.subtitle, video.authorAvatarUrl)
                    },
                    onClose = ::closePanel,
                )

                PlayerPanel.MORE -> MorePanel(
                    busy = actionBusy,
                    engagementState = engagementState,
                    onAction = ::performAction,
                    onFavorite = {
                        moreInitialAction = MoreAction.FAVORITE
                        openPanel(PlayerPanel.FAVORITE)
                    },
                    watchLaterSupported = supportsWatchLater,
                    inWatchLater = watchLaterSnapshot.resources.any { it.key == video.aid.toString() },
                    watchLaterLoading = watchLaterSnapshot.loading,
                    watchLaterError = watchLaterSnapshot.error,
                    onClose = ::closePanel,
                    initialAction = moreInitialAction,
                )

                PlayerPanel.FAVORITE -> FavoritePanel(
                    folders = favoriteFolders,
                    selectedFolderIds = selectedFavoriteFolderIds,
                    initialSelectedFolderIds = initialFavoriteFolderIds,
                    loading = favoriteLoading,
                    saving = actionBusy == MoreAction.FAVORITE,
                    error = favoriteError,
                    onRetry = { if (!favoriteLoading) favoriteRetryKey++ },
                    onToggle = { folderId ->
                        selectedFavoriteFolderIds = if (folderId in selectedFavoriteFolderIds) {
                            selectedFavoriteFolderIds - folderId
                        } else {
                            selectedFavoriteFolderIds + folderId
                        }
                    },
                    onConfirm = ::saveFavoriteFolders,
                    onClose = ::closePanel,
                )

                // The recommendations panel is rendered as a bottom card row, not a side panel.
                else -> Unit
            }
        }

        if (errorMessage != null) {
            val liveEnded = video.liveRoomId > 0L && errorMessage == "直播已结束"
            PlayerErrorPanel(
                message = errorMessage.orEmpty(),
                hint = errorHint.orEmpty(),
                hintIsLocalized = true,
                onRetry = {
                    if (liveEnded) {
                        onBack()
                    } else {
                        errorMessage = null
                        errorHint = null
                        scope.launch {
                            checkpointPlayback(PlaybackReportEventType.PROGRESS)
                            BiliHttpClient.evictAllConnections()
                            onRetryPlaybackSource(player.currentPosition.coerceAtLeast(0L), player.playWhenReady)
                        }
                    }
                },
                onBack = onBack,
                primaryText = if (liveEnded) "返回直播列表" else "重新播放",
                showBack = !liveEnded,
            )
        }

        // PGC recommendation details open as a full-screen overlay so the player underneath
        // keeps running; returning just dismisses the overlay without re-buffering.
        val overlayVideo = detailOverlayVideo
        if (activePanel == PlayerPanel.DETAIL && overlayVideo != null) {
            DetailScreen(
                video = overlayVideo,
                profile = profile,
                onBack = ::closePanel,
                // Playing an episode from the detail page is an explicit part selection, mirroring
                // the main Detail route (explicitPart = true).
                onPlay = { item, positionMs ->
                    onPlayVideoFromDetail(item, true, false, positionMs)
                },
                onOpenVideo = onOpenVideo,
                onFavoriteChanged = onFavoriteChanged,
                onFollowChanged = onFollowChanged,
                watchLaterRepository = watchLaterRepository,
                sessionRevision = sessionRevision,
            )
        }
    }
}


internal fun formatPlaybackTime(milliseconds: Long): String {
    val seconds = (milliseconds.coerceAtLeast(0L) / 1000)
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val remaining = seconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, remaining)
    } else {
        "%02d:%02d".format(minutes, remaining)
    }
}

internal val DANMAKU_PERCENT_OPTIONS = intArrayOf(10, 25, 50, 75, 100)

internal data class DanmakuChoice<T>(val value: T, val label: String)

internal enum class DanmakuSettingPage {
    AREA,
    OPACITY,
    SIZE,
    SPEED,
}

internal enum class PlayerPanel {
    DANMAKU,
    QUALITY,
    SPEED,
    SUBTITLE,
    COLLECTION,
    CREATOR,
    MORE,
    FAVORITE,
    RECOMMENDATIONS,
    DETAIL,
}

internal enum class MoreAction {
    LIKE,
    COIN,
    FAVORITE,
    WATCH_LATER,
}
