package com.bili.tv.telemetry

import androidx.test.platform.app.InstrumentationRegistry
import com.bili.tv.diagnostics.DiagnosticUploader
import com.bili.tv.diagnostics.UploadAdmission
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AdmissionDeviceTest {
    @Test fun localUploadCooldownPersistsBeforePackaging() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.noBackupFilesDir, "diagnostic-upload-after")
        val original = file.takeIf { it.exists() }?.readBytes()
        try {
            UploadAdmission.defer(context, 600)
            assertTrue(UploadAdmission.remainingSeconds(context) in 1..600)
            assertTrue(file.readText().toLong() > System.currentTimeMillis())
            file.writeText((System.currentTimeMillis() - 1_000).toString())
            assertEquals(0L, UploadAdmission.remainingSeconds(context))
        } finally {
            if (original == null) file.delete() else file.writeBytes(original)
        }
    }

    @Test fun server429HasRetryDelayAndReadableClientMessage() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("diagnosticLiveUpload") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "quota-acceptance.zip")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("summary.txt"))
                zip.write("BILI DIAGNOSTIC REPORT v1\napp=1.30.1-debug\ndevice=Synthetic quota acceptance\n".toByteArray())
                zip.closeEntry()
            }
            val installation = UUID.randomUUID().toString()
            val id = DiagnosticUploader.upload(file, installation = installation)
            var seconds = 0L
            val second = runCatching { DiagnosticUploader.upload(file, installation = installation, onDeferred = { seconds = it }) }
            assertTrue(second.isFailure)
            assertTrue(second.exceptionOrNull()!!.message!!.contains("达到限制"))
            assertTrue(seconds in 1..600)
            assertTrue(file.exists())
            println("Quota acceptance report: $id; second upload limited for $seconds seconds")
        } finally { file.delete() }
    }
}
