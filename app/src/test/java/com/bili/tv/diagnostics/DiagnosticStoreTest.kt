package com.bili.tv.diagnostics

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class DiagnosticStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun aFullErrorPartRotatesInsteadOfSilentlyDiscardingNewCauseChains() {
        val store = DiagnosticStore(temp.newFolder(), "parts")
        repeat(6) { store.saveEvidence("error", "$it " + "frame\n".repeat(40000)) }
        val newest = store.saveEvidence("error", "newest cause chain")
        assertTrue(newest.readText().contains("newest cause chain"))
        assertTrue(store.reports.listFiles()!!.count { it.name.startsWith("errors-") } >= 2)
    }

    @Test fun oldReproductionsCannotStarveTheNewestErrorCauseChain() {
        val store = DiagnosticStore(temp.newFolder(), "error")
        repeat(8) { store.saveEvidence("reproduction", "old") }
        val error = store.saveEvidence("error", "new cause chain")
        assertTrue(error.exists()); assertTrue(error.readText().contains("new cause chain")); assertEquals(8, store.evidenceCount())
    }

    @Test fun manifestHashesMatchTheSanitizedContentsAndNeverRepeatRawSecrets() {
        val store = DiagnosticStore(temp.newFolder(), "manifest")
        store.append("Cookie=manifest-secret\nprofile=account:987654")
        val file = store.export(File(temp.root, "manifest.zip"), "cookie=summary-secret")
        ZipFile(file).use { zip ->
            val manifest = zip.getInputStream(zip.getEntry("manifest.txt")).reader().readText()
            assertFalse(manifest.contains("manifest-secret")); assertFalse(manifest.contains("987654"))
            manifest.lineSequence().filter { it.startsWith("entry=") }.forEach { line ->
                val name = line.substringAfter("entry=").substringBefore(' ')
                val bytes = zip.getInputStream(zip.getEntry(name)).readBytes()
                val sha = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                assertTrue(line.contains("bytes=${bytes.size}")); assertTrue(line.contains("sha256=$sha"))
                assertFalse(String(bytes).contains("manifest-secret")); assertFalse(String(bytes).contains("summary-secret"))
            }
        }
    }

    @Test fun completeExportIncludesLegacyLogsFullEvidenceAndAllSessionParts() {
        val dir = temp.newFolder()
        File(dir, "diagnostic-previous.log").writeText("legacy\n")
        val store = DiagnosticStore(dir, "one")
        repeat(1100) { store.append("$it " + "x".repeat(1000)) }
        val full = "root\n" + " at stack.frame\n".repeat(400)
        store.saveEvidence("crash", full)
        val zip = store.export(File(temp.root, "report.zip"), "summary")
        ZipFile(zip).use { archive ->
            val entries = archive.entries().toList()
            assertTrue(entries.count { it.name.startsWith("logs/session-") } >= 2)
            val logs = entries.filter { it.name.startsWith("logs/") }.joinToString { archive.getInputStream(it).reader().readText() }
            assertTrue(logs.contains("legacy")); assertTrue(logs.contains("0 xxx")); assertTrue(logs.contains("1099 xxx"))
            assertEquals(full.trimEnd(), archive.getInputStream(entries.first { it.name.startsWith("evidence/crash-") }).reader().readText().trimEnd())
        }
    }

    @Test fun interruptedRecordingSurvivesRestartAndRegularClear() {
        val dir = temp.newFolder()
        val first = DiagnosticStore(dir, "one")
        first.append("before"); first.startRecording(); first.append("failure")
        val second = DiagnosticStore(dir, "two")
        assertFalse(second.isRecording)
        second.clearRegularLogs()
        val report = second.reports.listFiles()!!.single().readText()
        assertTrue(report.contains("before")); assertTrue(report.contains("failure")); assertTrue(report.contains("interrupted"))
    }

    @Test fun allClearDeletesEvidenceActiveRecordingAndPendingArchivesAndCanLogAgain() {
        val dir = temp.newFolder()
        val store = DiagnosticStore(dir, "clear")
        store.append("old context")
        store.saveEvidence("crash", "old crash")
        store.saveEvidence("exit", "old exit")
        store.saveEvidence("error", "old error")
        store.saveEvidence("reproduction", "old reproduction")
        store.startRecording()
        store.append("active recording")
        File(dir, "crash-pending.zip").writeText("old archive")
        store.clearAllLogs()
        assertFalse(store.isRecording)
        assertEquals(0, store.evidenceCount())
        assertEquals(0L, store.storageBytes())
        assertFalse(File(dir, "crash-pending.zip").exists())
        val restarted = DiagnosticStore(dir, "restart")
        assertEquals(0, restarted.evidenceCount())
        restarted.append("new context")
        assertEquals(listOf("new context"), restarted.recent(10))
        restarted.saveEvidence("error", "new error")
        restarted.startRecording()
        assertTrue(restarted.preserveRecording("user").exists())
        assertEquals(2, restarted.evidenceCount())
    }

    @Test fun errorsCannotDisplaceSavedCrashWithRequestFlood() {
        val store = DiagnosticStore(temp.newFolder(), "one")
        val crash = store.saveEvidence("crash", "important")
        repeat(100) { store.saveEvidence("error", "network failure") }
        assertTrue(crash.exists()); assertEquals(2, store.evidenceCount())
    }

    @Test fun oldLogsExpireAndReportsHaveBoundedCount() {
        val dir = temp.newFolder()
        val old = File(dir, "old.log").apply { writeText("old"); setLastModified(1) }
        val store = DiagnosticStore(dir, "one")
        assertFalse(old.exists())
        repeat(12) { store.saveEvidence("reproduction", "report $it") }
        assertEquals(8, store.evidenceCount())
    }

    @Test fun secretsAreRedactedFromFieldsAndNestedExceptionText() {
        assertEquals("<redacted>", DiagnosticPrivacy.field("requestCookie", "secret"))
        assertEquals("<redacted>", DiagnosticPrivacy.field("query", "private search"))
        val safe = DiagnosticPrivacy.text("SESSDATA=secret; cookie: \"a=123; b=456\" Authorization=Bearer abc.def https://a/b?token=xyz\n{\"access_token\":\"hidden\"}")
        listOf("secret", "123", "456", "abc.def", "xyz", "hidden").forEach { assertFalse(safe, safe.contains(it)) }
        assertEquals("1920", DiagnosticPrivacy.field("width", "1920"))
    }
}
