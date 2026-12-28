package com.bili.tv.diagnostics

/**
 * A short label for the upload confirmation and summary. The latest incident file itself is
 * written by DiagnosticLogger with sanitized fields; this helper only classifies its kind.
 */
internal fun diagnosticProblemLabel(incidentText: String?): String {
    if (incidentText.isNullOrBlank()) return "问题反馈"
    val kind = incidentText.lineSequence().firstOrNull { it.startsWith("kind=") }
        ?.substringAfter("=").orEmpty()
    val status = incidentText.lineSequence().firstOrNull { it.startsWith("httpStatus=") }
        ?.substringAfter("=").orEmpty()
    return when (kind) {
        "playback_error" -> "问题反馈 · 最近：播放失败" +
            if (status.isNotBlank()) "（HTTP $status）" else ""
        "image_load_failed" -> "问题反馈 · 最近：图片加载失败"
        else -> "问题反馈"
    }
}
