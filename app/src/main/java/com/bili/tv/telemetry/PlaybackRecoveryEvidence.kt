package com.bili.tv.telemetry

/** Main-thread only, shared across automatic source replacements of one playback target. */
internal class PlaybackRecoveryEvidence {
    private data class Pending(val at: Long, val report: (String) -> Unit)
    private val pending = mutableListOf<Pending>()
    fun error(now: Long, report: (String) -> Unit) {
        expire(now)
        if (pending.size >= 12) pending.removeAt(0).report("unconfirmed")
        pending.add(Pending(now, report))
    }
    fun resumed() { drain("resumed") }
    fun expire(now: Long) {
        val expired = pending.filter { now - it.at >= 30_000 }
        pending.removeAll(expired.toSet())
        expired.forEach { it.report("unconfirmed") }
    }
    fun finish() { drain("unconfirmed") }
    private fun drain(outcome: String) {
        val reports = pending.toList()
        pending.clear()
        reports.forEach { it.report(outcome) }
    }
}

/** Allowlisted technical enums only; original exception messages and media identifiers are excluded. */
internal data class PlaybackTechnicalEvidence(
    val build: String,
    val previousState: Int,
    val renderer: String,
    val video: String,
    val audio: String,
    val timeout: Int,
    val live: Boolean,
    val recovery: String = "unconfirmed",
) {
    fun json() = org.json.JSONObject().put("build", build).put("previousState", previousState)
        .put("renderer", renderer).put("video", video).put("audio", audio)
        .put("timeout", timeout).put("live", live).put("recovery", recovery)

    companion object {
        fun mime(value: String?): String = when (value) {
            "video/avc" -> "avc"
            "video/hevc" -> "hevc"
            "video/av01" -> "av1"
            "audio/mp4a-latm" -> "aac"
            "audio/eac3", "audio/eac3-joc" -> "eac3"
            "audio/ac3" -> "ac3"
            "audio/flac" -> "flac"
            "audio/opus" -> "opus"
            else -> "unknown"
        }
    }
}

/** Wire compatibility: an older server must continue receiving the original strict schema. */
internal fun telemetryWireBatch(batch: org.json.JSONObject, evidenceSupported: Boolean): org.json.JSONObject {
    val copy = org.json.JSONObject(batch.toString())
    if (!evidenceSupported) {
        val events = copy.getJSONArray("events")
        for (i in 0 until events.length()) events.getJSONObject(i).remove("evidence")
    }
    return copy
}
