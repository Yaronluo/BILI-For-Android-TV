package com.bili.tv.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class AppUpdateDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
) {
    val percent: Int
        get() = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            -1
        }
}

object AppUpdateInstaller {
    suspend fun downloadAndInstall(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (AppUpdateDownloadProgress) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        require(update.installUrl.isNotBlank()) {
            "线上版本没有可直接下载的 APK 文件"
        }

        val updateDir = File(context.cacheDir, "app-updates").apply { mkdirs() }
        val apkFile = File(updateDir, "BILI-${update.versionName}.apk")
        val tempFile = File(updateDir, "${apkFile.name}.part")

        if (apkFile.exists()) {
            try {
                validateApk(context, apkFile)
            } catch (error: IOException) {
                apkFile.delete()
            }
            if (apkFile.exists()) {
                withContext(Dispatchers.Main) { install(context, apkFile) }
                return@withContext
            }
        }
        cleanupUpdateFiles(updateDir)
        try {
            download(update.installUrl, tempFile, onProgress)
            validateApk(context, tempFile)
            if (!tempFile.renameTo(apkFile)) {
                throw IOException("无法保存下载的 APK 文件")
            }
            withContext(Dispatchers.Main) { install(context, apkFile) }
        } catch (error: Throwable) {
            tempFile.delete()
            throw error
        }
    }

    /**
     * 应用启动时清理上次会话遗留的更新文件。只删除 app-updates 目录内的
     * .apk/.part，绝不触碰封面缓存或其它目录；交给系统安装后的当前 APK
     * 不会在安装流程内被删除，留待下次启动清理。
     */
    fun cleanupStaleUpdates(context: Context): Long =
        cleanupUpdateFiles(File(context.cacheDir, "app-updates"))

    /** 删除 [updateDir] 内遗留的 .apk 与 .part 文件，返回实际释放的字节数。 */
    fun cleanupUpdateFiles(updateDir: File): Long {
        if (!updateDir.exists()) return 0L
        var deletedBytes = 0L
        updateDir.listFiles().orEmpty().forEach { file ->
            if (file.isFile) {
                val name = file.name
                if (name.endsWith(".apk") || name.endsWith(".part")) {
                    val size = file.length()
                    if (file.delete()) deletedBytes += size
                }
            }
        }
        return deletedBytes
    }

    private suspend fun download(
        url: String,
        target: File,
        onProgress: (AppUpdateDownloadProgress) -> Unit,
    ) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BILI-For-Android-TV/update")
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("下载 APK 失败（HTTP ${connection.responseCode}）")
            }
            val total = connection.contentLength.toLong()
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(AppUpdateDownloadProgress(downloaded, total))
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun validateApk(context: Context, apk: File) {
        val packageInfo = context.packageManager.getPackageArchiveInfo(
            apk.absolutePath,
            PackageManager.GET_META_DATA,
        ) ?: throw IOException("下载的文件不是有效 APK")
        if (packageInfo.packageName != context.packageName) {
            throw IOException("下载的 APK 不是 BILI 正式版")
        }
        val downloadedVersionCode = PackageInfoCompat.getLongVersionCode(packageInfo)
        val currentVersionCode = PackageInfoCompat.getLongVersionCode(
            context.packageManager.getPackageInfo(context.packageName, 0),
        )
        if (downloadedVersionCode <= currentVersionCode) {
            throw IOException("下载的 APK 版本号没有高于当前版本")
        }
    }

    private fun install(context: Context, apk: File) {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (!startActivityIfResolved(context, installIntent)) {
            throw IOException(INSTALLER_UNAVAILABLE)
        }
    }
}

private const val DEFAULT_BUFFER_SIZE = 32 * 1024
