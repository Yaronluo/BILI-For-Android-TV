package com.bili.tv.telemetry

/**
 * Main-thread only, shared across automatic source/engine replacements of one playback target.
 *
 * Stages intermediate Media3 errors while automatic recovery runs and only commits a telemetry
 * error when playback reaches a user-visible terminal failure. Recovered attempts and normal exits
 * clear staged candidates silently instead of counting transient retries as playback failures.
 */
internal class PlaybackRecoveryEvidence {
    private data class Candidate(val at: Long, val report: (Long) -> Unit)
    private var latest: Candidate? = null
    private val errorGate = PlaybackErrorGate()

    fun stage(now: Long, report: (Long) -> Unit) {
        expire(now)
        latest = Candidate(now, report)
    }

    fun hasPendingCandidate(now: Long): Boolean {
        expire(now)
        return latest != null
    }

    fun claimError(code: Int, exception: String, now: Long, httpStatus: Int = 0): Boolean =
        errorGate.claim(code, exception, now, httpStatus)

    /** Commit the staged error when playback abandons recovery and shows an error panel. */
    fun commitTerminalFailure(now: Long): Boolean {
        expire(now)
        val candidate = latest ?: return false
        latest = null
        candidate.report(now)
        return true
    }

    /** Playback recovered (playing or ready again); discard any staged transient error. */
    fun resumed() {
        latest = null
    }

    fun expire(now: Long) {
        val candidate = latest ?: return
        if (now - candidate.at >= CANDIDATE_WINDOW_MS) latest = null
    }

    /** Leaving the playback target without a terminal error clears transient candidates. */
    fun finish() {
        latest = null
    }

    companion object {
        internal const val CANDIDATE_WINDOW_MS = 60_000L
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
