package com.bili.tv.telemetry

import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryDimensionsTest {
    @Test fun buildChannelDoesNotDependOnRuntimeDevice() {
        assertEquals("beta", TelemetryDimensions.channel("beta"))
        assertEquals("production", TelemetryDimensions.channel("release"))
        assertEquals("debug", TelemetryDimensions.channel("debug"))
        assertEquals("debug", TelemetryDimensions.channel("benchmark"))
        assertEquals("emulator", TelemetryDimensions.environment("generic/sdk", "AOSP TV on x86", "ranchu"))
        assertEquals("physical", TelemetryDimensions.environment("vendor/tv/release", "Living Room TV", "mt5895"))
    }
    @Test fun emulatorDetectionHandlesEachExistingSignal() {
        assertEquals("emulator", TelemetryDimensions.environment("GENERIC/x86", "TV", "other"))
        assertEquals("emulator", TelemetryDimensions.environment("vendor", "SDK TV", "other"))
        assertEquals("emulator", TelemetryDimensions.environment("vendor", "TV", "GOLDFISH"))
    }
}
