package com.bili.tv.telemetry

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlaybackErrorInfoTest {
    @Test fun distinctHttpStatusesAreNotLostToTheSameMinuteGate() {
        val gate = PlaybackErrorGate()
        for (status in listOf(403, 503, 567)) assertTrue(gate.claim(2004, "IOException", 0, status))
        assertFalse(gate.claim(2004, "IOException", 1, 403))
        assertTrue(gate.claim(2004, "IOException", 60_000, 403))
    }
    @Test fun onlyTechnicalFramesSurviveAndPrivateMessagesAreNeverRead() {
        val cause = IOException("PRIVATE cookie=secret https://example.test/video?id=private").apply {
            stackTrace = arrayOf(
                StackTraceElement("com.bili.tv.player.PlayerScreen", "prepare", "PRIVATE.kt", 24),
                StackTraceElement("private.account.Name", "secret", "x", 1),
                *Array(10) { StackTraceElement("androidx.media3.exoplayer.ExoPlayerImpl", "prepare$it", "x", 10) })
        }
        val info = PlaybackErrorInfo.from(2004, IllegalStateException("PRIVATE", cause), 403)
        assertEquals("network", info.category)
        assertEquals("java.io.IOException", info.exception)
        assertEquals(6, info.frames.size)
        assertTrue(info.frames.first().endsWith("#prepare:24"))
        assertFalse(info.toString().contains("PRIVATE"))
        assertFalse(info.toString().contains("private.account"))
        assertEquals(403, info.httpStatus)
    }

    @Test fun emptyNativeStackUsesTheRendererWrapperWithoutReadingMessages() {
        val native = object : IOException() {
            override val message: String get() = error("Messages must never be read")
        }.apply { stackTrace = emptyArray() }
        val renderer = IllegalStateException(null, native).apply { stackTrace = arrayOf(
            StackTraceElement("androidx.media3.exoplayer.audio.MediaCodecAudioRenderer", "processOutputBuffer", "PRIVATE.java", 19),
            StackTraceElement("private.account.Name", "secret", "PRIVATE.java", 1),
            StackTraceElement("android.os.Handler", "dispatchMessage", "Handler.java", 102)) }
        val info = PlaybackErrorInfo.from(4003, renderer)
        assertEquals(native.javaClass.name, info.exception)
        assertEquals(listOf("androidx.media3.exoplayer.audio.MediaCodecAudioRenderer#processOutputBuffer:19"), info.frames)
        assertFalse(info.toString().contains("PRIVATE"))
        assertFalse(info.toString().contains("private.account"))
    }

    @Test fun rootTechnicalLocationWinsOverSchedulerAndDuplicateWrapperFrames() {
        val root = IllegalArgumentException().apply { stackTrace = arrayOf(
            StackTraceElement("androidx.media3.exoplayer.audio.DefaultAudioSink", "handleBuffer", "x", 42),
            StackTraceElement("android.os.Handler", "dispatchMessage", "x", 102)) }
        val wrapper = IllegalStateException(root).apply { stackTrace = arrayOf(
            root.stackTrace[0], StackTraceElement("androidx.media3.exoplayer.ExoPlayerImplInternal", "handleMessage", "x", 9)) }
        val info = PlaybackErrorInfo.from(1004, wrapper)
        assertEquals("java.lang.IllegalArgumentException", info.exception)
        assertEquals(listOf("androidx.media3.exoplayer.audio.DefaultAudioSink#handleBuffer:42",
            "androidx.media3.exoplayer.ExoPlayerImplInternal#handleMessage:9"), info.frames)
    }

    @Test fun cyclicCauseChainsAreBoundedAndSchedulerRemainsWhenNoOtherEvidenceExists() {
        val first = IOException().apply { stackTrace = arrayOf(StackTraceElement("android.os.Handler", "dispatchMessage", "x", 1)) }
        val second = IllegalArgumentException().apply { stackTrace = emptyArray() }
        first.initCause(second)
        second.initCause(first)
        val info = PlaybackErrorInfo.from(1004, first)
        assertEquals("java.lang.IllegalArgumentException", info.exception)
        assertEquals(listOf("android.os.Handler#dispatchMessage:1"), info.frames)
    }

    @Test fun categoriesUnknownStatusAndRepeatedFailuresAreBounded() {
        for ((code, category) in listOf(3001 to "source", 4001 to "decoder", 5001 to "audio", 6001 to "drm", 1000 to "other"))
            assertEquals(category, PlaybackErrorInfo.from(code, IOException()).category)
        assertEquals(0, PlaybackErrorInfo.from(2001, IOException(), 999).httpStatus)
        val gate = PlaybackErrorGate()
        assertTrue(gate.claim(2001, "IOException", 0))
        assertFalse(gate.claim(2001, "IOException", 59_999))
        assertTrue(gate.claim(2001, "IOException", 60_000))
        repeat(4) { assertTrue(gate.claim(4000 + it, "Exception", 60_001)) }
        assertFalse(gate.claim(5000, "Exception", 120_000))
    }

    @Test fun offlineSuppressionOnlyDropsPureTransportFailuresWithoutHttpStatus() {
        val dns = PlaybackErrorInfo.from(2001, java.net.UnknownHostException(), 0)
        val http403 = PlaybackErrorInfo.from(2004, IOException(), 403)
        val decoder = PlaybackErrorInfo.from(4003, IllegalStateException(), 0)
        assertTrue(shouldSuppressOfflinePlaybackError(dns, isDeviceOffline = true))
        assertFalse(shouldSuppressOfflinePlaybackError(dns, isDeviceOffline = false))
        assertFalse(shouldSuppressOfflinePlaybackError(http403, isDeviceOffline = true))
        assertFalse(shouldSuppressOfflinePlaybackError(decoder, isDeviceOffline = true))
    }
}
