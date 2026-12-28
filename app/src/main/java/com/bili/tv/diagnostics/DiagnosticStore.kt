package com.bili.tv.diagnostics

import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Caller serializes access. Files remain bounded even during a long reproduction. */
internal class DiagnosticStore(val directory: File, val session: String) {
    private var part = 0
    private var prunedFiles = 0L
    private var prunedBytes = 0L
    private var deleteFailures = 0L
    private var errorPart = 0
    private var lastPrune = 0L
    private val started = System.currentTimeMillis()
    private var current = File(directory, "session-$started-$session-${part}.log")
    val reports = File(directory, "reports").apply { mkdirs() }
    private val recording = File(directory, "recording.log")
    val isRecording: Boolean get() = recording.exists()

    init {
        directory.mkdirs()
        if (recording.exists()) preserveRecording("interrupted")
        prune()
        pruneReports()
    }

    fun logs(): List<File> = directory.listFiles().orEmpty()
        .filter { it.extension == "log" && it != recording }.sortedBy { it.name }

    fun append(line: String) {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (current.length() + bytes.size > 1024 * 1024) {
            current = File(directory, "session-$started-$session-${++part}.log")
        }
        current.appendBytes(bytes)
        if (isRecording) {
            if (recording.length() + bytes.size <= 8 * 1024 * 1024) recording.appendBytes(bytes)
            else {
                recording.appendText("\n[Recording stopped at 8 MiB limit]\n")
                preserveRecording("limit")
            }
        }
        if (System.currentTimeMillis() - lastPrune > 60_000) { prune(); lastPrune = System.currentTimeMillis() }
    }

    fun startRecording() {
        check(!isRecording) { "已经在记录问题" }
        // Include recent context before the user presses Start.
        val context = logs().takeLast(2).flatMap { tail(it, 150) }.takeLast(150)
        recording.writeText("BILI reproduction; session=$session\n" + context.joinToString("\n") + "\n")
    }

    fun preserveRecording(reason: String): File {
        check(recording.exists()) { "没有正在进行的记录" }
        val target = File(reports, "reproduction-${System.currentTimeMillis()}-${UUID.randomUUID()}.txt")
        recording.appendText("\n[Recording ended: $reason]\n")
        check(recording.renameTo(target)) { "保存复现记录失败" }
        pruneReports()
        return target
    }

    fun saveEvidence(kind: String, text: String): File {
        if (kind == "error") {
            val bytes = "\n--- ${System.currentTimeMillis()} ---\n$text\n".toByteArray(Charsets.UTF_8)
            var file = File(reports, "errors-$started-$session-$errorPart.txt")
            if (file.length() + bytes.size > 1024 * 1024) file = File(reports, "errors-$started-$session-${++errorPart}.txt")
            file.appendBytes(bytes)
            pruneReports()
            return file
        }
        val file = File(reports, "$kind-${System.currentTimeMillis()}-${UUID.randomUUID()}.txt")
        file.writeText(text)
        pruneReports()
        return file
    }

    fun export(destination: File, summary: String, includeEvidence: Boolean = true): File {
        destination.parentFile?.mkdirs()
        val pending = File(destination.parentFile, destination.name + ".partial")
        try {
            ZipOutputStream(pending.outputStream().buffered()).use { zip ->
                val safeSummary = DiagnosticPrivacy.text(summary).toByteArray(Charsets.UTF_8)
                zip.putNextEntry(ZipEntry("summary.txt"))
                zip.write(safeSummary)
                zip.closeEntry()
                val files = logs() + reports.listFiles().orEmpty().filter { includeEvidence && it.isFile } +
                    listOf(recording).filter { it.exists() }
                val manifest = StringBuilder("BILI archive manifest v2\nHashes and sizes refer to sanitized ZIP entry contents.\n")
                manifest.append("entry=summary.txt bytes=${safeSummary.size} sha256=${java.security.MessageDigest.getInstance("SHA-256").digest(safeSummary).joinToString("") { "%02x".format(it) }}\n")
                for (file in files) {
                    val entry = if (file.parentFile == reports) "evidence/${file.name}" else "logs/${file.name}"
                    zip.putNextEntry(ZipEntry(entry))
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    var bytes = 0L
                    var lines = 0L
                    var first = ""
                    var last = ""
                    fun write(data: ByteArray, length: Int = data.size) {
                        digest.update(data, 0, length); bytes += length; zip.write(data, 0, length)
                    }
                    if (file.extension in listOf("txt", "log")) {
                        file.bufferedReader().useLines { source -> source.forEach { line ->
                            val safe = DiagnosticPrivacy.text(line)
                            write((safe + "\n").toByteArray(Charsets.UTF_8))
                            lines++; if (first.isEmpty()) first = safe.take(23); last = safe.take(23)
                        } }
                    } else file.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) { val n = input.read(buffer); if (n < 0) break; write(buffer, n) }
                    }
                    zip.closeEntry()
                    manifest.append("entry=$entry bytes=$bytes lines=$lines sha256=${digest.digest().joinToString("") { "%02x".format(it) }} first=$first last=$last\n")
                }
                zip.putNextEntry(ZipEntry("manifest.txt"))
                zip.write(manifest.toString().toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            check(pending.renameTo(destination)) { "完成诊断包失败" }
            return destination
        } finally { pending.delete() }
    }

    fun storageBytes(): Long = (logs() + reports.listFiles().orEmpty() + recording).sumOf { it.length() }
    fun evidenceCount(): Int = reports.listFiles().orEmpty().count { it.isFile }
    fun crashCount(): Int = reports.listFiles().orEmpty().count { it.name.startsWith("crash-") || it.name.startsWith("exit-") }
    fun health(): String = "parts=$part;errorParts=$errorPart;prunedFiles=$prunedFiles;prunedBytes=$prunedBytes;deleteFailures=$deleteFailures;recording=${isRecording}"

    fun clearRegularLogs() { logs().forEach { if (it != current) it.delete() }; current.delete() }
    fun clearAllLogs() {
        try {
            checkNotNull(directory.listFiles()) { "无法读取诊断记录目录" }.forEach { file ->
                check(file.deleteRecursively()) { "部分诊断记录未能删除，请重试" }
            }
        } finally {
            // Keep the store usable after clearing, including a partially failed deletion.
            reports.mkdirs()
        }
    }
    fun pruneEvidence() = pruneReports()

    fun recent(maxLines: Int): List<String> {
        val selected = mutableListOf<String>()
        for (file in logs().asReversed()) {
            selected.addAll(0, tail(file, maxLines - selected.size))
            if (selected.size >= maxLines) break
        }
        return selected
    }

    private fun tail(file: File, count: Int): List<String> {
        val result = java.util.ArrayDeque<String>()
        file.bufferedReader().useLines { lines -> lines.forEach { line ->
            if (result.size == count) result.removeFirst()
            result.addLast(line)
        } }
        return result.toList()
    }

    private fun prune() {
        val files = logs()
        var total = files.sumOf { it.length() }
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        for (file in files.sortedBy { it.lastModified() }) {
            if (file == current) continue
            if (file.lastModified() < cutoff || total > 16L * 1024 * 1024) {
                val size = file.length()
                if (file.delete()) { total -= size; prunedFiles++; prunedBytes += size } else deleteFailures++
            }
        }
    }

    private fun pruneReports() {
        val recent = reports.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        // Keep the latest cause chain as well as its context. A pile of old reproductions must
        // not immediately evict a newly captured nonfatal stack or a previous crash.
        val protected = listOfNotNull(
            recent.firstOrNull { it.name.startsWith("crash-") && it.extension == "txt" },
            recent.firstOrNull { it.name.startsWith("crash-context-") },
            recent.firstOrNull { it.name.startsWith("exit-") },
            recent.firstOrNull { it.name.startsWith("reproduction-") },
            recent.firstOrNull { it.name.startsWith("errors-") },
            recent.firstOrNull { it.name.startsWith("http-error-") },
        )
        val files = (protected + recent).distinct()
        var bytes = 0L
        var kept = 0
        files.forEach { file ->
            if (kept >= 8 || bytes + file.length() > 32L * 1024 * 1024) {
                val size = file.length()
                if (file.delete()) { prunedFiles++; prunedBytes += size } else deleteFailures++
            } else { bytes += file.length(); kept++ }
        }
    }
}
