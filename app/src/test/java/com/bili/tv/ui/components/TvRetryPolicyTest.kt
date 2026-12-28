package com.bili.tv.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRetryPolicyTest {
    @Test fun failedNextPageCanBeRequestedAgainWhenInitialContentIsValid() {
        assertTrue(canRequestNextPage(loading = false, hasMore = true, initialError = null))
    }
    @Test fun busyExhaustedOrFailedInitialContentCannotStartPagination() {
        assertFalse(canRequestNextPage(true, true, null))
        assertFalse(canRequestNextPage(false, false, null))
        assertFalse(canRequestNextPage(false, true, "initial request failed"))
    }
}
