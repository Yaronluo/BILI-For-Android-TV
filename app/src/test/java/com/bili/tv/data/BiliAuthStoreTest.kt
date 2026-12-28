package com.bili.tv.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Focused unit tests for the multi-account session store. All cookie fixtures are synthetic; no
 * real cookie is ever printed to logs or test output.
 */
class BiliAuthStoreTest {

    // ---- legacy single-cookie migration / decode ----

    @Test
    fun legacySingleCookie_isMigratedIntoAccountSessionLosslessly() {
        val legacyCookie = "buvid3=guest; SESSDATA=legacy-session; bili_jct=csrf"
        val preferences = FakePreferences().apply {
            edit().putString("cookie", legacyCookie).apply()
        }
        val store = BiliAuthStore(preferences)

        val accounts = store.accounts
        assertEquals(1, accounts.size)
        assertEquals(0L, accounts[0].mid)
        assertEquals(legacyCookie, accounts[0].cookie)
        assertEquals(0L, store.currentMid)
        assertTrue(store.isLoggedIn)
        assertFalse("legacy cookie key must be consumed by migration", preferences.contains("cookie"))
    }

    @Test
    fun migratedAndSavedSessions_roundTripThroughEncoding() {
        val accounts = listOf(
            SavedAccount(mid = 42L, name = "测试用户", avatarUrl = "https://avatar", cookie = "SESSDATA=round-trip; bili_jct=csrf"),
            SavedAccount(mid = 0L, name = "", avatarUrl = "", cookie = "SESSDATA=placeholder; bili_jct=csrf"),
        )

        assertEquals(accounts, decodeAccounts(encodeAccounts(accounts)))
    }

    @Test
    fun decodeAccounts_dropsSessionsWithoutSessdata() {
        val json = encodeAccounts(
            listOf(
                SavedAccount(mid = 0L, name = "", avatarUrl = "", cookie = "SESSDATA=live; bili_jct=csrf"),
                SavedAccount(mid = 0L, name = "", avatarUrl = "", cookie = "buvid3=guest; sid=visitor"),
            ),
        )

        assertEquals(1, decodeAccounts(json).size)
    }

    // ---- multi-account dedupe by mid ----

    @Test
    fun saveAccount_deduplicatesByMid() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 42L, name = "甲", avatarUrl = "a1", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 42L, name = "乙", avatarUrl = "a2", cookie = "SESSDATA=two; bili_jct=csrf"))

        assertEquals(1, store.accounts.size)
        assertEquals("乙", store.accounts[0].name)
        assertEquals(42L, store.currentMid)
    }

    @Test
    fun saveAccount_appendsDistinctAccounts() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        assertEquals(listOf(1L, 2L), store.accounts.map { it.mid })
        assertEquals(2L, store.currentMid)
    }

    @Test
    fun legacyPlaceholder_isCompletedByResolvedMetadata() {
        val legacyCookie = "buvid3=guest; SESSDATA=legacy-session; bili_jct=csrf"
        val preferences = FakePreferences().apply {
            edit().putString("cookie", legacyCookie).apply()
        }
        val store = BiliAuthStore(preferences)

        store.updateAccountMetadata(mid = 42L, name = "补全", avatarUrl = "https://avatar")

        assertEquals(1, store.accounts.size)
        val completed = store.accounts[0]
        assertEquals(42L, completed.mid)
        assertEquals("补全", completed.name)
        assertEquals("https://avatar", completed.avatarUrl)
        assertEquals(legacyCookie, completed.cookie)
        assertEquals(42L, store.currentMid)
    }

    // ---- current account selection ----

    @Test
    fun switchAccount_selectsKnownAccountAndIgnoresUnknown() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        store.switchAccount(1L)
        assertEquals(1L, store.currentMid)
        assertTrue(store.cookie.contains("SESSDATA=one"))
        assertEquals(1L, store.currentAccount?.mid)

        store.switchAccount(99L)
        assertEquals("unknown mid must be ignored", 1L, store.currentMid)
    }

    @Test
    fun saveAccount_doesNotOverwriteOtherAccountsWhenAddingNew() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))

        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        assertEquals(listOf(1L, 2L), store.accounts.map { it.mid })
        assertEquals("甲", store.accounts[0].name)
        assertEquals("乙", store.accounts[1].name)
    }

    // ---- delete current account falls back ----

    @Test
    fun removeCurrentAccount_fallsBackToRemainingAccount() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))
        store.switchAccount(1L)

        store.removeCurrentAccount()

        assertEquals(listOf(2L), store.accounts.map { it.mid })
        assertEquals(2L, store.currentMid)
        assertTrue(store.isLoggedIn)
        assertTrue(store.cookie.contains("SESSDATA=two"))
    }

    @Test
    fun removeCurrentAccount_lastAccountLogsOut() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))

        store.removeCurrentAccount()

        assertTrue(store.accounts.isEmpty())
        assertFalse(store.isLoggedIn)
        assertEquals("", store.cookie)
        assertEquals(0L, store.currentMid)
    }

    @Test
    fun clear_removesAllAccountsAndSessions() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        store.clear()

        assertTrue(store.accounts.isEmpty())
        assertFalse(store.isLoggedIn)
    }

    // ---- guest mode ----

    @Test
    fun selectGuest_keepsBothAccountsClearsSessionAndPersistsAcrossReopen() {
        val preferences = FakePreferences()
        val store = BiliAuthStore(preferences)
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        store.selectGuest()

        // 保留所有已保存账号，不清理任何 Cookie。
        assertEquals(listOf(1L, 2L), store.accounts.map { it.mid })
        assertEquals("", store.cookie)
        assertFalse(store.isLoggedIn)
        assertTrue(store.isGuest)
        assertEquals(GUEST_MID, store.currentMid)
        assertNull(store.currentAccount)

        // 访客模式冷启动保持：同一 preferences 重新打开仍是访客，账号原样保留。
        val reopened = BiliAuthStore(preferences)
        assertTrue(reopened.isGuest)
        assertEquals(GUEST_MID, reopened.currentMid)
        assertEquals("", reopened.cookie)
        assertFalse(reopened.isLoggedIn)
        assertEquals(listOf(1L, 2L), reopened.accounts.map { it.mid })
    }

    @Test
    fun switchAccount_exitsGuestMode() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.selectGuest()
        assertTrue(store.isGuest)

        store.switchAccount(1L)

        assertFalse(store.isGuest)
        assertEquals(1L, store.currentMid)
        assertTrue(store.isLoggedIn)
        assertTrue(store.cookie.contains("SESSDATA=one"))
    }

    @Test
    fun saveAccount_exitsGuestModeWithoutDroppingSavedAccounts() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.selectGuest()

        store.saveAccount(SavedAccount(mid = 2L, name = "乙", avatarUrl = "", cookie = "SESSDATA=two; bili_jct=csrf"))

        assertFalse(store.isGuest)
        assertEquals(2L, store.currentMid)
        assertEquals(listOf(1L, 2L), store.accounts.map { it.mid })
    }

    @Test
    fun clear_clearsGuestModeAlongWithAccounts() {
        val store = BiliAuthStore(FakePreferences())
        store.saveAccount(SavedAccount(mid = 1L, name = "甲", avatarUrl = "", cookie = "SESSDATA=one; bili_jct=csrf"))
        store.selectGuest()
        assertTrue(store.isGuest)

        store.clear()

        assertFalse(store.isGuest)
        assertEquals(0L, store.currentMid)
        assertTrue(store.accounts.isEmpty())
    }

    /** In-memory SharedPreferences so the real store can be exercised without Android. */
    private class FakePreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()
        private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = HashMap(values)

        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues

        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {
            listeners += listener
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) {
            listeners -= listener
        }

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putStringSet(
                key: String,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor {
                pending[key] = values
                return this
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun remove(key: String): SharedPreferences.Editor {
                removals += key
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) values.clear()
                removals.forEach(values::remove)
                val changedKeys = pending.keys.toList()
                pending.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                clearAll = false
                removals.clear()
                pending.clear()
                listeners.forEach { listener ->
                    changedKeys.forEach { listener.onSharedPreferenceChanged(this@FakePreferences, it) }
                }
            }
        }
    }
}
