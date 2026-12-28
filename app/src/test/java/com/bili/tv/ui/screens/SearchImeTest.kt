package com.bili.tv.ui.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SearchImeTest {
    @Test fun waitsForEditorConnectionBeforeShowingAndStopsWhenVisible() = runBlocking {
        var preparations = 0
        var shows = 0
        var visible = false
        val result = showSearchImeWhenReady(
            prepareEditor = { ++preparations >= 4 }, stillFocused = { true },
            isVisible = { visible }, requestShow = { shows++ },
            pause = { if (shows > 0) visible = true },
        )
        assertTrue(result)
        assertEquals(4, preparations)
        assertEquals(1, shows)
    }

    @Test fun acceptedButInvisibleRequestGetsOnlyBoundedRetries() = runBlocking {
        var shows = 0
        assertFalse(showSearchImeWhenReady(
            prepareEditor = { true }, stillFocused = { true },
            isVisible = { false }, requestShow = { shows++ }, pause = {},
        ))
        assertEquals(3, shows)
    }

    @Test fun delayedWindowGetsAnotherRequestThenStops() = runBlocking {
        var shows = 0
        assertTrue(showSearchImeWhenReady(
            prepareEditor = { true }, stillFocused = { true },
            isVisible = { shows == 2 }, requestShow = { shows++ }, pause = {},
        ))
        assertEquals(2, shows)
    }

    @Test fun unavailableWindowTimesOutWithoutShowing() = runBlocking {
        var preparations = 0
        var shows = 0
        assertFalse(showSearchImeWhenReady(
            prepareEditor = { preparations++; false }, stillFocused = { true },
            isVisible = { false }, requestShow = { shows++ }, pause = {},
        ))
        assertEquals(30, preparations)
        assertEquals(0, shows)
    }

    @Test fun focusLeavingEditorStopsRetries() = runBlocking {
        var focused = true
        var shows = 0
        assertFalse(showSearchImeWhenReady(
            prepareEditor = { true }, stillFocused = { focused },
            isVisible = { false }, requestShow = { shows++ }, pause = { focused = false },
        ))
        assertEquals(1, shows)
    }

    @Test fun alreadyVisibleKeyboardDoesNotGetAnotherShowRequest() = runBlocking {
        var shows = 0
        assertTrue(showSearchImeWhenReady(
            prepareEditor = { true }, stillFocused = { true },
            isVisible = { true }, requestShow = { shows++ }, pause = {},
        ))
        assertEquals(0, shows)
    }

    @Test fun cancelledEditingDoesNotRetryOrSwallowCancellation() = runBlocking {
        var shows = 0
        val error = runCatching {
            showSearchImeWhenReady(
                prepareEditor = { true }, stillFocused = { true },
                isVisible = { false }, requestShow = { shows++ },
                pause = { throw CancellationException("editor dismissed") },
            )
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(1, shows)
    }
}
