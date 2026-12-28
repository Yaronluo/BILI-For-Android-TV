package com.bili.tv.diagnostics

import android.content.Context
import java.io.File

/** A server-enforced quota also gets a persistent local cooldown, before ZIP creation. */
internal object UploadAdmission {
    private fun file(context: Context) = File(context.noBackupFilesDir, "diagnostic-upload-after")
    fun remainingSeconds(context: Context): Long =
        ((runCatching { file(context).readText().toLong() }.getOrDefault(0) - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0)
    fun defer(context: Context, seconds: Long) {
        runCatching { file(context).writeText((System.currentTimeMillis() + seconds.coerceIn(1, 86_400) * 1000).toString()) }
    }
}
