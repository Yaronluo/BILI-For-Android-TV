package com.bili.tv.player

import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import org.junit.Assert.*
import org.junit.Test

class PlaybackFailureClassificationDeviceTest {
    @Test fun audioRendererFormatOverridesGenericDecodingCodeAndEmptyNativeStack() {
        val native = Exception().apply { stackTrace = emptyArray() }
        val error = ExoPlaybackException.createForRenderer(native, "redacted", 0,
            Format.Builder().setSampleMimeType("audio/mp4a-latm").build(), 4, false,
            PlaybackException.ERROR_CODE_DECODING_FAILED)
        assertEquals(PlaybackFailureKind.AUDIO_DECODER, classifyPlaybackFailure(error))
    }

    @Test fun audioSinkAndParserCodesHaveSeparateRecoveryPolicies() {
        assertEquals(PlaybackFailureKind.AUDIO_DECODER, classifyPlaybackFailure(PlaybackException("fixture", null, 5001)))
        assertEquals(PlaybackFailureKind.SOURCE, classifyPlaybackFailure(PlaybackException("fixture", null, 3003)))
    }

    @Test fun cyclicCauseAndUntrustedMessageCannotHangOrMisclassifyFailure() {
        val root = object : Exception() { override val message: String get() = error("must not inspect message") }
        val other = Exception()
        root.initCause(other); other.initCause(root)
        assertEquals(PlaybackFailureKind.OTHER, classifyPlaybackFailure(PlaybackException(null, root, 1004)))
    }
}
