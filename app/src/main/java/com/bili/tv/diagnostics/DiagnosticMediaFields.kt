package com.bili.tv.diagnostics

import java.util.Locale

/**
 * A bounded CDN-family label. Keep the full host, path and query out of diagnostics: the family is
 * enough to tell a PCDN/edge problem from a standard upos problem without collecting a playback URL.
 */
internal fun diagnosticCdnFamily(host: String): String = host.lowercase(Locale.ROOT).let {
    when {
        it.contains("mcdn") -> "mcdn"
        it.endsWith("mountaintoys.cn") || it.endsWith("szbdyd.com") -> "edge"
        it.endsWith("bilivideo.com") || it.endsWith("bilivideo.cn") -> "upos"
        it.contains("akamaized") -> "akamai"
        it.isBlank() -> "none"
        else -> "other"
    }
}
