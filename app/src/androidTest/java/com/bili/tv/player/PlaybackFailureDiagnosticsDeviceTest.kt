package com.bili.tv.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bili.tv.data.BiliApiClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackFailureDiagnosticsDeviceTest {
    @Test
    fun httpResponseFieldsAreExtractedWithoutTheSignedUrl() {
        val nowEpochMs = 1_800_000_000_000L
        val source = BiliApiClient.PlaybackSource(
            url = "https://xy1.mcdn.bilivideo.cn/v.m4s?deadline=1800000100",
            audioUrl = "https://upos-sz-mirror.bilivideo.com/a.m4s?deadline=1800000200",
            quality = BiliApiClient.PlaybackQuality(80, "1080P"),
            availableQualities = emptyList(),
        )
        val http = HttpDataSource.InvalidResponseCodeException(
            /* responseCode = */ 567,
            /* responseMessage = */ "blocked",
            /* cause = */ null,
            /* headerFields = */ mapOf(
                "Content-Type" to listOf("text/html"),
                "Server" to listOf("openresty"),
            ),
            /* dataSpec = */ DataSpec(Uri.parse(source.url)),
            /* responseBody = */ "<html>blocked</html>".toByteArray(),
        )
        val error = ExoPlaybackException.createForSource(
            http,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        )

        val fields = playbackFailureDiagnosticFields(
            error = error,
            source = source,
            sourceAgeMs = 1_234L,
            nowEpochMs = nowEpochMs,
        )

        assertEquals(567, fields["httpStatus"])
        assertEquals("html", fields["httpResponseKind"])
        assertEquals("<html>blocked</html>".toByteArray().size, fields["httpResponseBytes"])
        assertEquals("text/html", fields["httpContentType"])
        assertEquals("openresty", fields["httpServer"])
        assertEquals("mcdn", fields["failedCdn"])
        assertEquals("mcdn", fields["videoCdn"])
        assertEquals("upos", fields["audioCdn"])
        assertEquals(1_234L, fields["sourceAgeMs"])
        assertEquals(100L, fields["videoDeadlineSec"])
        assertEquals(200L, fields["audioDeadlineSec"])
        assertEquals(false, fields.values.any { it.toString().contains("https://") })
        assertTrue(shouldTryCompatibilityPlayback(error, source))
        assertFalse(shouldTryCompatibilityPlayback(error, source.copy(audioUrl = null)))
        assertTrue(compatibilityPlaybackFailureHint(error).contains("兼容播放"))
        assertTrue(compatibilityPlaybackFailureHint(error).contains("567"))
    }
}
