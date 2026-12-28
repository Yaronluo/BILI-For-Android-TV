package com.bili.tv.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri

internal const val UNKNOWN_SOURCES_UNAVAILABLE =
    "这台电视没有“安装未知应用”设置页。请在系统设置里允许本应用安装更新，或用电脑安装新版本。"

internal const val INSTALLER_UNAVAILABLE =
    "这台电视没有可用的安装界面。请用电脑或其他安装器安装更新包。"

/**
 * Missing settings or installer activities are common on TV and must not crash the process.
 * Do not call resolveActivity first: on API 30+ it can return null for a package the process
 * is not allowed to see, while startActivity of this implicit intent still works.
 */
internal fun startActivityIfResolved(context: Context, intent: Intent): Boolean = try {
    context.startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

internal fun openUnknownAppInstallSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    return startActivityIfResolved(
        context,
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri(),
        ),
    )
}
