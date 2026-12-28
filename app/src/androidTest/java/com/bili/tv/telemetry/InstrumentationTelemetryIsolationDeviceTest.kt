package com.bili.tv.telemetry

import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.instrumentationTelemetryDirectory
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test

class InstrumentationTelemetryIsolationDeviceTest {
    @Test fun defaultRunnerUsesSeparateQueueAndNoNetworkTransport() {
        assumeFalse(InstrumentationRegistry.getArguments().getString("telemetryLivePlaybackError") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val type = Telemetry.javaClass
        val actual = type.getDeclaredField("directory").apply { isAccessible = true }.get(Telemetry) as java.io.File
        assertEquals(instrumentationTelemetryDirectory(context), actual)
        assertTrue(actual.canonicalPath.startsWith(context.cacheDir.canonicalPath + "/"))
        @Suppress("UNCHECKED_CAST")
        val client = (type.getDeclaredField("client\$delegate").apply { isAccessible = true }.get(Telemetry) as Lazy<OkHttpClient>).value
        // A reserved .invalid address must be handled locally; no live server receives this call.
        client.newCall(Request.Builder().url("https://telemetry-test.invalid/v1/events").build()).execute().use {
            assertEquals(503, it.code)
            assertEquals("Local instrumentation transport", it.message)
        }
    }
}
