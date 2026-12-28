package com.bili.tv.data

import androidx.core.content.edit

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/** Local search-history namespace for one active Bilibili session. */
internal class SearchHistoryProfile private constructor(
    val storageKey: String,
) {
    companion object {
        fun forSession(
            currentMid: Long,
            isGuest: Boolean,
            isLoggedIn: Boolean = currentMid > 0L,
        ): SearchHistoryProfile =
            if (isGuest || (!isLoggedIn && currentMid <= 0L)) {
                SearchHistoryProfile("guest")
            } else {
                SearchHistoryProfile("mid_${currentMid.coerceAtLeast(0L)}")
            }

        fun account(mid: Long): SearchHistoryProfile =
            SearchHistoryProfile("mid_${mid.coerceAtLeast(0L)}")

        fun guest(): SearchHistoryProfile = SearchHistoryProfile("guest")
    }
}

internal class BiliSearchHistoryStore(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(
            "bili_search_history",
            Context.MODE_PRIVATE,
        ),
    )

    fun load(profile: SearchHistoryProfile): List<String> {
        migrateLegacyHistoryIfNeeded(profile)
        return decode(preferences.getString(historyKey(profile), "[]").orEmpty())
    }

    fun add(profile: SearchHistoryProfile, keyword: String): List<String> {
        val normalized = keyword.trim()
        if (normalized.isBlank()) return load(profile)
        val updated = (listOf(normalized) + load(profile).filterNot { it == normalized })
            .take(MAX_HISTORY_SIZE)
        save(profile, updated)
        return updated
    }

    fun clear(profile: SearchHistoryProfile) {
        migrateLegacyHistoryIfNeeded(profile)
        preferences.edit { remove(historyKey(profile)) }
    }

    private fun save(profile: SearchHistoryProfile, history: List<String>) {
        val array = JSONArray()
        history.forEach(array::put)
        preferences.edit { putString(historyKey(profile), array.toString()) }
    }

    private fun migrateLegacyHistoryIfNeeded(profile: SearchHistoryProfile) {
        if (preferences.getBoolean(KEY_PROFILE_MIGRATION_DONE, false)) return

        val legacyHistory = decode(preferences.getString(KEY_LEGACY_HISTORY, "[]").orEmpty())
        val profileKey = historyKey(profile)
        preferences.edit {
            if (!preferences.contains(profileKey) && legacyHistory.isNotEmpty()) {
                val array = JSONArray()
                legacyHistory.forEach(array::put)
                putString(profileKey, array.toString())
            }
            remove(KEY_LEGACY_HISTORY)
            putBoolean(KEY_PROFILE_MIGRATION_DONE, true)
        }
    }

    private fun decode(raw: String): List<String> = runCatching {
        val array = JSONArray(raw)
        (0 until array.length())
            .map { array.optString(it).trim() }
            .filter(String::isNotBlank)
            .distinct()
            .take(MAX_HISTORY_SIZE)
    }.getOrDefault(emptyList())

    private fun historyKey(profile: SearchHistoryProfile): String =
        "$KEY_HISTORY_PREFIX${profile.storageKey}"

    private companion object {
        const val KEY_HISTORY_PREFIX = "history_"
        const val KEY_LEGACY_HISTORY = "history"
        const val KEY_PROFILE_MIGRATION_DONE = "profile_migration_done_v1"
        const val MAX_HISTORY_SIZE = 12
    }
}
