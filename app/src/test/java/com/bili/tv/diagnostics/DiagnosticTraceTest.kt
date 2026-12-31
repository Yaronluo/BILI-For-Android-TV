package com.bili.tv.diagnostics

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class DiagnosticTraceTest {
    @Test fun redactionStillCoversSecretsUrlsAndQuotedValuesInASinglePass() {
        val raw = "SESSDATA=secret-one cookie='secret-two with spaces' password=secret-three " +
            "Bearer secret-four https://example.test/private?token=secret-five query=secret-six"
        val safe = DiagnosticPrivacy.text(raw)
        for (secret in listOf("secret-one", "secret-two", "secret-three", "secret-four", "secret-five", "secret-six"))
            assertFalse(safe, safe.contains(secret))
        assertEquals("<redacted>", DiagnosticPrivacy.field("authorization", raw))
        assertEquals("<redacted>", DiagnosticPrivacy.field("playbackUrl", raw))
        assertEquals(safe, DiagnosticPrivacy.text(safe))
    }

    @Test fun emptyPagedResultsKeepTheirPaginationAndDoNotExposeCursorText() {
        val fields = diagnosticResultFields(com.bili.tv.model.VideoPage(emptyList(), "secret-cursor", false))
        assertEquals(0, fields["items"]); assertEquals(false, fields["hasMore"])
        assertFalse(fields.toString().contains("secret-cursor"))
    }

    @Test fun pagedResultsUsePageNumSoRoutePageFieldIsPreserved() = runBlocking {
        val resultFields = diagnosticResultFields(
            com.bili.tv.data.BiliApiClient.LiveRoomPage(
                items = emptyList(),
                page = 7,
                hasMore = true,
            ),
        )
        assertEquals(7, resultFields["pageNum"])
        assertFalse(resultFields.containsKey("page"))

        DiagnosticTrace.pageEntered("home")
        DiagnosticTrace.operation("api", "pgcIndexPage", mapOf("pageNum" to 42)) {
            assertEquals("home", DiagnosticTrace.fields()["page"])
            assertEquals(42, DiagnosticTrace.fields()["pageNum"])
        }
    }
    @Test fun operationIdentitySurvivesWorkerSwitchAndNestedOperationsRestoreParent() = runBlocking {
        DiagnosticTrace.pageEntered("test")
        DiagnosticTrace.operation("api", "parent") {
            val parent = DiagnosticTrace.fields()["operationId"]
            withContext(Dispatchers.IO) { assertEquals(parent, DiagnosticTrace.fields()["operationId"]) }
            DiagnosticTrace.operation("api", "child") {
                assertEquals(parent, DiagnosticTrace.fields()["parentOperation"])
                assertNotEquals(parent, DiagnosticTrace.fields()["operationId"])
            }
            assertEquals(parent, DiagnosticTrace.fields()["operationId"])
        }
        assertNull(DiagnosticTrace.fields()["operationId"])
    }
    @Test fun anonymousAccountsKeepIsolationWithoutExposingTheirNamespace() {
        val first = DiagnosticPrivacy.field("profile", "account:123456")
        assertNotEquals(first, DiagnosticPrivacy.field("profile", "account:456789"))
        assertFalse(first.contains("123456"))
        assertEquals("profile=$first", DiagnosticPrivacy.text("profile=$first"))
        assertFalse(DiagnosticPrivacy.text("profile=account:123456").contains("123456"))
    }
}
