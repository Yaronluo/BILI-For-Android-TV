package com.bili.tv.data

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Uses private test preferences so account data in the installed application is untouched. */
class PlaybackProgressMigrationDeviceTest {
    private fun isolatedPreferences(test: (Context, SharedPreferences, File) -> Unit) {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "progress-migration-check-${System.nanoTime()}"
        val preferences = target.getSharedPreferences(name, Context.MODE_PRIVATE)
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = preferences
        }
        val file = File(target.applicationInfo.dataDir, "shared_prefs/$name.xml")
        try {
            test(context, preferences, file)
        } finally {
            preferences.edit(commit = true) { clear() }
        }
    }

    @Test fun legacyMigrationIsDurableIdempotentAndScopedToTheActiveAccount() = isolatedPreferences { context, prefs, file ->
        val account = PlaybackProfile.Account(7)
        val prefix = playbackProgressProfilePrefix(account)
        val guest = playbackProgressProfilePrefix(PlaybackProfile.Guest)
        prefs.edit(commit = true) {
            putLong("video", 1_000L)
            putLong("video:updated", 2_000L)
            putLong(prefix + "video", 3_000L)
            putLong(guest + "video", 4_000L)
        }
        BiliPlaybackProgressStore.migrateLegacy(context, account)
        assertEquals(3_000L, prefs.getLong(prefix + "video", 0))
        assertEquals(2_000L, prefs.getLong(prefix + "video:updated", 0))
        assertEquals(4_000L, prefs.getLong(guest + "video", 0))
        assertEquals(1_000L, prefs.getLong("video", 0)) // Kept for downgrade compatibility.
        val durable = file.readText()
        assertTrue(durable.contains(prefix + "video:updated"))
        assertTrue(durable.contains("profile_migration_version"))
        prefs.edit(commit = true) { putLong("video:updated", 9_000L) }
        BiliPlaybackProgressStore.migrateLegacy(context, account)
        assertEquals(2_000L, prefs.getLong(prefix + "video:updated", 0))
    }

    @Test fun resolvingPendingAccountCommitsCopiesAndRemovalTogether() = isolatedPreferences { context, prefs, file ->
        val pending = playbackProgressProfilePrefix(PlaybackProfile.LegacyPending)
        val account = playbackProgressProfilePrefix(PlaybackProfile.Account(7))
        val other = playbackProgressProfilePrefix(PlaybackProfile.Account(8))
        prefs.edit(commit = true) {
            putLong(pending + "video", 1_000L)
            putLong(pending + "existing", 2_000L)
            putLong(account + "existing", 3_000L)
            putLong(other + "video", 4_000L)
            putBoolean(pending + "flag", true)
            putStringSet(pending + "tags", setOf("a", "b"))
        }
        BiliPlaybackProgressStore.migratePending(context, 7)
        assertEquals(1_000L, prefs.getLong(account + "video", 0))
        assertEquals(3_000L, prefs.getLong(account + "existing", 0))
        assertEquals(4_000L, prefs.getLong(other + "video", 0))
        assertTrue(prefs.getBoolean(account + "flag", false))
        assertEquals(setOf("a", "b"), prefs.getStringSet(account + "tags", emptySet()))
        assertFalse(prefs.all.keys.any { it.startsWith(pending) })
        val durable = file.readText()
        assertTrue(durable.contains(account + "video"))
        assertFalse(durable.contains(pending))
        BiliPlaybackProgressStore.migratePending(context, 7)
        assertEquals(1_000L, prefs.getLong(account + "video", 0))
    }
}
