package com.bili.tv.data

import androidx.core.content.edit

import android.content.Context

class FirstRunNoticeStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun isAcknowledged(): Boolean = preferences.getBoolean(ACKNOWLEDGED_KEY, false)

    fun acknowledge() {
        preferences.edit { putBoolean(ACKNOWLEDGED_KEY, true) }
    }

    private companion object {
        const val PREFERENCES_NAME = "bili_first_run_notice"
        // Bump when the notice changes so existing installs must read it again.
        const val ACKNOWLEDGED_KEY = "acknowledged_telemetry_v6"
    }
}
