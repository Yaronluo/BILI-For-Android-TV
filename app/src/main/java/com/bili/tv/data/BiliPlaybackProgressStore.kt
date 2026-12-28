package com.bili.tv.data

import android.content.Context
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import com.bili.tv.model.VideoItem

private const val PLAYBACK_PROGRESS_PREFERENCES = "bili_playback_progress"
private const val PROFILE_KEY_PREFIX = "profile:"
private const val LEGACY_PROGRESS_MIGRATION_VERSION_KEY = "profile_migration_version"
private const val LEGACY_PROGRESS_MIGRATION_VERSION = 1

internal class BiliPlaybackProgressStore(
    context: Context,
    private val profile: PlaybackProfile = PlaybackProfile.Guest,
) {
    data class ResumeEntry(
        val video: VideoItem,
        val positionMs: Long,
        val updatedAt: Long,
    )

    private val preferences = context.applicationContext.getSharedPreferences(
        PLAYBACK_PROGRESS_PREFERENCES,
        Context.MODE_PRIVATE,
    )

    fun positionMs(video: VideoItem): Long = preferences.getLong(key(video), 0L)
        .coerceAtLeast(0L)

    fun latestResume(videos: List<VideoItem>): ResumeEntry? = videos
        .mapNotNull { video ->
            val positionMs = positionMs(video)
            if (positionMs <= 0L) return@mapNotNull null
            ResumeEntry(
                video = video,
                positionMs = positionMs,
                updatedAt = preferences.getLong(updatedKey(video), 0L),
            )
        }
        .maxWithOrNull(compareBy<ResumeEntry> { it.updatedAt }.thenBy { it.positionMs })

    fun save(
        video: VideoItem,
        positionMs: Long,
        durationMs: Long,
        finished: Boolean = false,
    ) {
        val normalizedPosition = resumablePositionMs(positionMs, durationMs, finished)
        com.bili.tv.diagnostics.DiagnosticLogger.event("history", "local_checkpoint", mapOf("profile" to profile.storageId,
            "videoId" to video.id, "cid" to video.cid, "positionMs" to positionMs, "savedPositionMs" to normalizedPosition,
            "durationMs" to durationMs, "finished" to finished, "persistence" to "apply_scheduled"))
        preferences.edit {
            if (normalizedPosition > 0L) {
                putLong(key(video), normalizedPosition)
                putLong(updatedKey(video), System.currentTimeMillis())
            } else {
                remove(key(video))
                remove(updatedKey(video))
            }
        }
    }

    private fun key(video: VideoItem): String = playbackProgressStorageKey(profile, video)

    private fun updatedKey(video: VideoItem): String = "${key(video)}:updated"

    companion object {
        /**
         * Migrate the pre-profile progress keys exactly once. The old preference file only
         * contained playback positions, so copying every legacy Long value is safe; new keys
         * already start with [PROFILE_KEY_PREFIX] and are intentionally left untouched.
         *
         * Legacy keys are kept for downgrade compatibility. New code reads and writes only the
         * profile namespace, so a later account switch can never see another account's progress.
         */
        // Startup awaits this atomic migration on Dispatchers.IO before publishing the UI.
        @WorkerThread
        fun migrateLegacy(context: Context, activeProfile: PlaybackProfile) {
            val preferences = context.applicationContext.getSharedPreferences(
                PLAYBACK_PROGRESS_PREFERENCES,
                Context.MODE_PRIVATE,
            )
            if (
                preferences.getInt(
                    LEGACY_PROGRESS_MIGRATION_VERSION_KEY,
                    0,
                ) >= LEGACY_PROGRESS_MIGRATION_VERSION
            ) {
                return
            }

            val targetPrefix = playbackProgressProfilePrefix(activeProfile)
            preferences.edit(commit = true) {
                preferences.all.forEach { (legacyKey, value) ->
                    if (
                        legacyKey == LEGACY_PROGRESS_MIGRATION_VERSION_KEY ||
                        legacyKey.startsWith(PROFILE_KEY_PREFIX)
                    ) {
                        return@forEach
                    }
                    val targetKey = targetPrefix + legacyKey
                    if (preferences.contains(targetKey) || value !is Long) return@forEach
                    putLong(targetKey, value)
                }
                putInt(
                    LEGACY_PROGRESS_MIGRATION_VERSION_KEY,
                    LEGACY_PROGRESS_MIGRATION_VERSION,
                )
            }
        }

        /** Move the temporary mid-unknown namespace to the resolved account namespace. */
        // Account resolution awaits this on Dispatchers.IO before publishing the resolved profile.
        @WorkerThread
        fun migratePending(context: Context, accountMid: Long) {
            require(accountMid > 0) { "pending migration requires a positive mid, was $accountMid" }
            val preferences = context.applicationContext.getSharedPreferences(
                PLAYBACK_PROGRESS_PREFERENCES,
                Context.MODE_PRIVATE,
            )
            val pendingPrefix = playbackProgressProfilePrefix(PlaybackProfile.LegacyPending)
            val targetPrefix = playbackProgressProfilePrefix(PlaybackProfile.Account(accountMid))
            val pendingEntries = preferences.all.filterKeys { it.startsWith(pendingPrefix) }
            if (pendingEntries.isEmpty()) return

            preferences.edit(commit = true) {
                pendingEntries.forEach { (pendingKey, value) ->
                    val targetKey = targetPrefix + pendingKey.removePrefix(pendingPrefix)
                    if (!preferences.contains(targetKey)) {
                        when (value) {
                            is Boolean -> putBoolean(targetKey, value)
                            is Float -> putFloat(targetKey, value)
                            is Int -> putInt(targetKey, value)
                            is Long -> putLong(targetKey, value)
                            is String -> putString(targetKey, value)
                            is Set<*> -> {
                                @Suppress("UNCHECKED_CAST")
                                putStringSet(targetKey, value as Set<String>)
                            }
                        }
                    }
                    remove(pendingKey)
                }
            }
        }

        fun resumablePositionMs(
            positionMs: Long,
            durationMs: Long,
            finished: Boolean = false,
        ): Long {
            if (finished || positionMs < 3_000L) return 0L
            if (durationMs > 0L) {
                val remainingMs = durationMs - positionMs
                if (remainingMs <= 15_000L || positionMs >= durationMs * 95 / 100) return 0L
            }
            return positionMs.coerceAtLeast(0L)
        }
    }
}

internal fun playbackProgressProfilePrefix(profile: PlaybackProfile): String =
    "$PROFILE_KEY_PREFIX${profile.storageId}:"

internal fun playbackProgressStorageKey(profile: PlaybackProfile, video: VideoItem): String =
    buildString {
        append(playbackProgressProfilePrefix(profile))
        append(video.bvid.ifBlank { video.id })
        append(':')
        append(video.cid)
        append(':')
        append(video.epId)
    }
