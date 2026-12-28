package com.bili.tv.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CacheMaintenanceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun oldestFilesAreDeletedFirst() {
        val root = tempFolder.newFolder("cache")
        val oldest = File(root, "old.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(1_000L)
        }
        val newest = File(root, "new.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(2_000L)
        }

        val result = CacheMaintenance.trimToLimit(root, 1000L)

        assertEquals(1000L, result.deletedBytes)
        assertEquals(1000L, result.remainingBytes)
        assertFalse(oldest.exists())
        assertTrue(newest.exists())
    }

    @Test
    fun nothingDeletedWhenUnderLimit() {
        val root = tempFolder.newFolder("cache")
        val fileA = File(root, "a.bin").apply {
            writeBytes(ByteArray(500))
            setLastModified(1_000L)
        }
        val fileB = File(root, "b.bin").apply {
            writeBytes(ByteArray(500))
            setLastModified(2_000L)
        }

        val result = CacheMaintenance.trimToLimit(root, 2000L)

        assertEquals(0L, result.deletedBytes)
        assertEquals(1000L, result.remainingBytes)
        assertTrue(fileA.exists())
        assertTrue(fileB.exists())
    }

    @Test
    fun stopsDeletingOnceAtOrBelowLimit() {
        val root = tempFolder.newFolder("cache")
        val file1 = File(root, "1.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(1_000L)
        }
        val file2 = File(root, "2.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(2_000L)
        }
        val file3 = File(root, "3.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(3_000L)
        }

        val result = CacheMaintenance.trimToLimit(root, 1500L)

        assertEquals(2000L, result.deletedBytes)
        assertEquals(1000L, result.remainingBytes)
        assertFalse(file1.exists())
        assertFalse(file2.exists())
        assertTrue(file3.exists())
    }

    @Test
    fun emptyDirectoriesAreRemovedAfterTrim() {
        val root = tempFolder.newFolder("cache")
        val sub = File(root, "nested").apply { mkdirs() }
        val file = File(sub, "old.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(1_000L)
        }

        CacheMaintenance.trimToLimit(root, 0L)

        assertFalse(file.exists())
        assertFalse(sub.exists())
        assertTrue(root.exists())
    }

    @Test
    fun failedDeletionIsSkippedAndResultReflectsRealSize() {
        val root = tempFolder.newFolder("cache")
        val removable = File(root, "removable.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(1_000L)
        }
        val blocked = File(root, "blocked.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(2_000L)
        }

        val result = CacheMaintenance.trimToLimit(root, 500L) { file ->
            if (file == blocked) false else file.delete()
        }

        assertEquals(1000L, result.deletedBytes)
        assertEquals(1000L, result.remainingBytes)
        assertFalse(removable.exists())
        assertTrue(blocked.exists())
    }

    @Test
    fun updateCleanupRemovesOnlyStaleApkAndPartFiles() {
        val updateDir = tempFolder.newFolder("app-updates")
        val staleApk = File(updateDir, "BILI-1.0.0.apk").apply { writeBytes(ByteArray(100)) }
        val stalePart = File(updateDir, "BILI-1.0.0.apk.part").apply { writeBytes(ByteArray(50)) }
        val unrelated = File(updateDir, "README.txt").apply { writeBytes(ByteArray(30)) }

        val deletedBytes = AppUpdateInstaller.cleanupUpdateFiles(updateDir)

        assertEquals(150L, deletedBytes)
        assertFalse(staleApk.exists())
        assertFalse(stalePart.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun trimProtectsCurrentApkInAppUpdatesWhileEvictingOldCache() {
        val root = tempFolder.newFolder("cache")
        val updateDir = File(root, "app-updates").apply { mkdirs() }
        // 刚交给系统安装的当前 APK 是目录里最旧的文件，若参与淘汰会被最先删除。
        val currentApk = File(updateDir, "BILI-2.0.0.apk").apply {
            writeBytes(ByteArray(3000))
            setLastModified(1_000L)
        }
        val oldCache = File(root, "old.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(2_000L)
        }
        val newCache = File(root, "new.bin").apply {
            writeBytes(ByteArray(1000))
            setLastModified(3_000L)
        }

        val result = CacheMaintenance.trimToLimit(root, 1500L)

        // 即使磁盘整体超限，受保护的当前 APK 也绝不被通用 trim 删除。
        assertTrue(currentApk.exists())
        // 普通旧缓存仍按最旧优先规则被淘汰。
        assertFalse(oldCache.exists())
        assertTrue(newCache.exists())
        assertEquals(1000L, result.deletedBytes)
        // remainingBytes 为清理后重新扫描磁盘得到的真实剩余大小（含受保护 APK）。
        assertEquals(4000L, result.remainingBytes)
    }
}
