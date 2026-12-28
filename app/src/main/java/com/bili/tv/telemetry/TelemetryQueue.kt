package com.bili.tv.telemetry

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Small, bounded, durable queue. All ordinary calls run on the telemetry IO scope. */
internal class TelemetryQueue(private val directory: File) {
    private val file = File(directory, "state.json")
    private val backup = File(directory, "state.backup")
    private var state: JSONObject
    init {
        directory.mkdirs()
        if (!file.exists() && backup.exists()) check(backup.renameTo(file))
        state = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
        if (!state.has("install")) state.put("install", UUID.randomUUID().toString())
        if (!state.has("events")) state.put("events", JSONArray())
        save()
    }
    val install: String @Synchronized get() = state.getString("install")

    @Synchronized fun active(day: String, event: JSONObject) {
        val signature = "$day:${event.optString("channel")}:${event.optString("environment", "unknown")}"
        if (state.optString("activeSignature") == signature) return
        append(event)
        state.put("activeSignature", signature)
        save()
    }

    @Synchronized fun add(event: JSONObject) { append(event); save() }

    private fun append(event: JSONObject) {
        val events = state.getJSONArray("events")
        while (events.length() >= 200) events.remove(0)
        events.put(event)
    }

    @Synchronized fun batch(day: String, errorsOnly: Boolean = false): JSONObject {
        // Seven-day delivery window; discard stale records rather than retry forever.
        val cutoff = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.let { it.format(java.util.Date(it.parse(day)!!.time - 7 * 86_400_000L)) }
        val pending = state.getJSONArray("events")
        val kept = JSONArray()
        for (i in 0 until pending.length()) {
            val e = pending.getJSONObject(i)
            if (e.getString("day") >= cutoff && e.getString("day") <= day) kept.put(e)
        }
        state.put("events", kept)
        save()
        val batch = JSONArray()
        var bytes = 256
        for (i in 0 until kept.length()) {
            val e = kept.getJSONObject(i)
            if (errorsOnly && e.optString("kind") != "playback_error") continue
            val size = e.toString().toByteArray(Charsets.UTF_8).size + 1
            if (batch.length() >= 32 || bytes + size > 60_000) break
            batch.put(e)
            bytes += size
        }
        return JSONObject().put("schema", 1).put("install", install).put("events", batch)
    }

    @Synchronized fun acknowledge(batch: JSONObject) {
        val sent = batch.getJSONArray("events")
        val ids = (0 until sent.length()).map { sent.getJSONObject(it).getString("id") }.toSet()
        val events = state.getJSONArray("events")
        val remaining = JSONArray()
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            if (event.getString("id") !in ids) remaining.put(event)
        }
        state.put("events", remaining)
        save()
    }

    private fun save() {
        val pending = File(directory, "state.pending")
        pending.outputStream().use { output ->
            output.write(state.toString().toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (file.exists()) {
            backup.delete()
            check(file.renameTo(backup)) { "Cannot preserve telemetry queue" }
        }
        if (!pending.renameTo(file)) {
            backup.renameTo(file)
            error("Cannot persist telemetry queue")
        }
        backup.delete()
    }
}
