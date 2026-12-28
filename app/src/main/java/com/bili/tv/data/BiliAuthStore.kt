package com.bili.tv.data

import androidx.core.content.edit

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * A saved B 站 account session: the raw cookie plus any metadata resolved from the account API.
 * [mid] is 0 while the session's metadata is unknown (legacy single-cookie migration or a QR
 * login whose account fetch failed); it is completed the first time the account API resolves it.
 * Cookie values are persisted locally and must never be written to logs or test output.
 */
data class SavedAccount(
    val mid: Long,
    val name: String,
    val avatarUrl: String,
    val cookie: String,
)

/**
 * Sentinel mid identifying guest mode. B 站 mids are always positive, so this negative value can
 * never collide with a real account; it is stored only under `current_mid` and never written into
 * the accounts JSON.
 */
internal const val GUEST_MID = -1L

/**
 * Persists multiple B 站 account sessions in `bili_account_session`, deduplicating by mid,
 * keeping the currently active account and remembering the guest mode. A legacy single-cookie
 * layout (`cookie` key) is migrated losslessly into the multi-account layout on first access.
 */
class BiliAuthStore(
    private val preferences: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(
            "bili_account_session",
            Context.MODE_PRIVATE,
        ),
    )

    /** All saved accounts, oldest first. Sessions that lost their SESSDATA are dropped on read. */
    val accounts: List<SavedAccount>
        get() {
            migrateLegacyCookieIfNeeded()
            return decodeAccounts(preferences.getString(KEY_ACCOUNTS, "").orEmpty())
        }

    val currentMid: Long
        get() = preferences.getLong(KEY_CURRENT_MID, 0L)

    val currentAccount: SavedAccount?
        get() = accounts.firstOrNull { it.mid == currentMid }

    /** True while the active mode is guest (no session cookie, saved accounts untouched). */
    val isGuest: Boolean
        get() = currentMid == GUEST_MID

    val cookie: String
        get() = currentAccount?.cookie?.takeIf(::hasBiliLoginSession).orEmpty()

    val isLoggedIn: Boolean
        get() = cookie.isNotBlank()

    /** Saves (or updates by mid) an account session and makes it the current one. */
    fun saveAccount(account: SavedAccount) {
        com.bili.tv.diagnostics.DiagnosticTrace.measure("account", "saveAccount") {
            migrateLegacyCookieIfNeeded()
            val updated = mergeAccount(accounts, account)
            preferences.edit { putString(KEY_ACCOUNTS, encodeAccounts(updated)); putLong(KEY_CURRENT_MID, account.mid) }
        }
    }

    /**
     * Completes the metadata (mid/name/avatar) of the account carrying the current session. Used
     * when the account API resolves the currently logged-in account (e.g. the first load after a
     * legacy migration or a QR login whose account fetch failed).
     */
    fun updateAccountMetadata(mid: Long, name: String, avatarUrl: String) {
        if (mid <= 0) return
        migrateLegacyCookieIfNeeded()
        val list = accounts.toMutableList()
        val currentCookie = cookie
        val byMid = list.indexOfFirst { it.mid == mid }
        val index = if (byMid >= 0) {
            byMid
        } else {
            list.indexOfFirst { it.mid <= 0 && it.cookie == currentCookie }
        }
        if (index < 0) return
        list[index] = list[index].copy(mid = mid, name = name, avatarUrl = avatarUrl)
        val updatedCurrent = list[index]
        val current = currentMid
        preferences.edit {
            putString(KEY_ACCOUNTS, encodeAccounts(list))
            if (current <= 0 || updatedCurrent.mid == current || updatedCurrent.cookie == currentCookie) {
                putLong(KEY_CURRENT_MID, mid)
            }
        }
    }

    /** Switches the current account to [mid]; unknown mids are ignored. */
    fun switchAccount(mid: Long) {
        com.bili.tv.diagnostics.DiagnosticTrace.measure("account", "switchAccount") {
            migrateLegacyCookieIfNeeded()
            if (accounts.any { it.mid == mid }) {
                preferences.edit { putLong(KEY_CURRENT_MID, mid) }
            }
        }
    }

    /**
     * Switches to guest mode: keeps every saved account and cookie intact but clears the active
     * session (cookie blank, isLoggedIn false). Selecting a saved account or a successful login
     * ([switchAccount]/[saveAccount]) leaves guest mode automatically; [clear] wipes it with all
     * accounts. The mode is persisted, so a cold start reopens in guest mode.
     */
    fun selectGuest() {
        com.bili.tv.diagnostics.DiagnosticTrace.measure("account", "selectGuest") {
            migrateLegacyCookieIfNeeded()
            preferences.edit { putLong(KEY_CURRENT_MID, GUEST_MID) }
        }
    }

    /** Removes the current account and falls back to a remaining account (or logs out). */
    fun removeCurrentAccount() {
        com.bili.tv.diagnostics.DiagnosticTrace.measure("account", "removeCurrentAccount") {
            migrateLegacyCookieIfNeeded()
            val current = accounts
            val updated = removeAccount(current, currentMid)
            if (updated.size == current.size) return@measure
            preferences.edit { putString(KEY_ACCOUNTS, encodeAccounts(updated)); putLong(KEY_CURRENT_MID, nextCurrentMid(updated)) }
        }
    }

    /** Removes every saved account session. */
    fun clear() {
        com.bili.tv.diagnostics.DiagnosticTrace.measure("account", "clear") {
            preferences.edit { clear() }
        }
    }

    private fun migrateLegacyCookieIfNeeded() {
        if (preferences.contains(KEY_ACCOUNTS)) return
        val legacyCookie = preferences.getString(KEY_LEGACY_COOKIE, null)
        if (legacyCookie.isNullOrBlank() || !hasBiliLoginSession(legacyCookie)) return
        preferences.edit { putString(
                KEY_ACCOUNTS,
                encodeAccounts(
                    listOf(
                        SavedAccount(mid = 0L, name = "", avatarUrl = "", cookie = legacyCookie),
                    ),
                ),
            ); putLong(KEY_CURRENT_MID, 0L); remove(KEY_LEGACY_COOKIE) }
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
        const val KEY_CURRENT_MID = "current_mid"
        const val KEY_LEGACY_COOKIE = "cookie"
    }
}

/**
 * Decodes the persisted account list. Entries that no longer carry a live SESSDATA session are
 * dropped so expired sessions never show up in the account picker.
 */
internal fun decodeAccounts(json: String): List<SavedAccount> {
    if (json.isBlank()) return emptyList()
    val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    val result = mutableListOf<SavedAccount>()
    for (index in 0 until array.length()) {
        val entry = array.optJSONObject(index) ?: continue
        val cookie = entry.optString("cookie", "")
        if (!hasBiliLoginSession(cookie)) continue
        result += SavedAccount(
            mid = entry.optLong("mid", 0L),
            name = entry.optString("name", ""),
            avatarUrl = entry.optString("avatar_url", ""),
            cookie = cookie,
        )
    }
    return result
}

internal fun encodeAccounts(accounts: List<SavedAccount>): String {
    val array = JSONArray()
    accounts.forEach { account ->
        array.put(
            JSONObject()
                .put("mid", account.mid)
                .put("name", account.name)
                .put("avatar_url", account.avatarUrl)
                .put("cookie", account.cookie),
        )
    }
    return array.toString()
}

/**
 * Merges [incoming] into [accounts] deduplicating by mid: an entry with the same mid is updated,
 * otherwise a single legacy placeholder with an unknown mid (mid <= 0) carrying the same cookie is
 * completed, otherwise the account is appended. Accounts with different mids are never overwritten.
 */
internal fun mergeAccount(accounts: List<SavedAccount>, incoming: SavedAccount): List<SavedAccount> {
    val updated = accounts.toMutableList()
    val index = when {
        incoming.mid > 0 -> updated.indexOfFirst { it.mid == incoming.mid }
            .takeIf { it >= 0 }
            ?: updated.indexOfFirst { it.mid <= 0 && it.cookie == incoming.cookie }

        else -> updated.indexOfFirst { it.mid <= 0 && it.cookie == incoming.cookie }
    }
    if (index >= 0) updated[index] = incoming else updated += incoming
    return updated
}

/** Removes the entry with [mid]. */
internal fun removeAccount(accounts: List<SavedAccount>, mid: Long): List<SavedAccount> =
    accounts.filterNot { it.mid == mid }

/** Mid of the account that should become current after a removal; 0 when none remain. */
internal fun nextCurrentMid(accounts: List<SavedAccount>): Long = accounts.firstOrNull()?.mid ?: 0L

internal fun hasBiliLoginSession(cookie: String): Boolean = cookie
    .split(';')
    .any { pair ->
        val separator = pair.indexOf('=')
        separator > 0 &&
            pair.substring(0, separator).trim() == "SESSDATA" &&
            pair.substring(separator + 1).trim().isNotBlank()
    }
