package com.bili.tv.telemetry

import java.util.Locale

/** Build channel and runtime environment are independent dimensions. */
internal object TelemetryDimensions {
    fun channel(buildType: String): String = when (buildType) {
        "beta" -> "beta"
        "debug", "benchmark" -> "debug"
        else -> "production"
    }

    fun environment(fingerprint: String, model: String, hardware: String): String =
        if (fingerprint.contains("generic", ignoreCase = true) ||
            model.contains("sdk", ignoreCase = true) ||
            hardware.lowercase(Locale.ROOT) in setOf("goldfish", "ranchu")
        ) "emulator" else "physical"
}
