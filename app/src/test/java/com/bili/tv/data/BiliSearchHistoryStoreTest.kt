package com.bili.tv.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BiliSearchHistoryStoreTest {
    @Test
    fun history_isIsolatedPerAccountAndGuest() {
        val store = BiliSearchHistoryStore(FakePreferences())
        val firstAccount = SearchHistoryProfile.account(101L)
        val secondAccount = SearchHistoryProfile.account(202L)
        val guest = SearchHistoryProfile.guest()

        store.add(firstAccount, "第一账号")
        store.add(secondAccount, "第二账号")
        store.add(guest, "游客搜索")

        assertEquals(listOf("第一账号"), store.load(firstAccount))
        assertEquals(listOf("第二账号"), store.load(secondAccount))
        assertEquals(listOf("游客搜索"), store.load(guest))

        store.clear(secondAccount)

        assertEquals(listOf("第一账号"), store.load(firstAccount))
        assertEquals(emptyList<String>(), store.load(secondAccount))
        assertEquals(listOf("游客搜索"), store.load(guest))
    }

    @Test
    fun legacyHistory_isMigratedOnlyToTheFirstLoadedProfile() {
        val preferences = FakePreferences().apply {
            edit()
                .putString("history", JSONArray().apply { put("旧搜索") }.toString())
                .apply()
        }
        val store = BiliSearchHistoryStore(preferences)
        val firstAccount = SearchHistoryProfile.account(101L)
        val secondAccount = SearchHistoryProfile.account(202L)

        assertEquals(listOf("旧搜索"), store.load(firstAccount))
        assertEquals(emptyList<String>(), store.load(secondAccount))
        assertFalse(preferences.contains("history"))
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
