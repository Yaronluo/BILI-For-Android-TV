package com.bili.tv.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.bili.tv.model.SearchUserItem
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchErrorDeviceTest {
    @get:Rule val compose = createComposeRule()
    private fun remote(key: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key)
        compose.waitForIdle()
        Thread.sleep(220)
        compose.waitForIdle()
    }

    @Test fun retainedUserRefreshErrorKeepsBoundsFocusAndCorrectRetrySection() {
        var error by mutableStateOf<String?>(null)
        var retried = ""
        val users = listOf(SearchUserItem(7, "保留UP", "", "签名", 1, 2))
        compose.setContent { ErrorSearch(false, onRetrySection = { retried = it }, users = users, usersError = error) }
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        val card = compose.onNode(hasText("保留UP") and hasClickAction())
        card.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        card.assertIsFocused()
        val bounds = card.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { error = "timeout" }
        card.assertIsFocused()
        assertEquals(bounds, card.fetchSemanticsNode().boundsInRoot)
        compose.onAllNodesWithText("用户").assertCountEquals(1)
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused().assertIsDisplayed()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("users", retried)
    }

    @Test fun allFailuresProduceOneCardAndInputDownReturnsToRetry() {
        var retries = 0
        compose.setContent { ErrorSearch(allFailed = true, onRetryAll = { retries++ }) }
        compose.mainClock.advanceTimeBy(300)
        compose.onAllNodesWithText("重试").assertCountEquals(1)
        compose.onNodeWithText("用户").assertDoesNotExist()
        compose.onNodeWithText("番剧").assertDoesNotExist()
        repeat(3) {
            compose.onNodeWithText("重试").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_UP)
            compose.onNodeWithText("java").assertIsFocused()
            remote(KeyEvent.KEYCODE_DPAD_DOWN)
            compose.onNodeWithText("重试").assertIsFocused()
        }
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun partialFailureKeepsItsOwnRetryAndInputRoundTrip() {
        var retried = ""
        compose.setContent { ErrorSearch(allFailed = false, onRetrySection = { retried = it }) }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("重试").assertIsFocused()
        compose.onNodeWithText("用户").assertExists()
        compose.onAllNodesWithText("重试").assertCountEquals(1)
        remote(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText("java").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithText("重试").assertIsFocused()
        remote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.runOnIdle { assertEquals("users", retried) }
    }

    @Composable private fun ErrorSearch(allFailed: Boolean, onRetryAll: () -> Unit = {},
        onRetrySection: (String) -> Unit = {}, users: List<SearchUserItem> = emptyList(), usersError: String? = "timeout") {
        val state = remember { SearchScreenState().apply { submittedQuery = "java" } }
        val initial = remember { FocusRequester() }
        var requestInitialFocus by remember { mutableStateOf(true) }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize()) {
            SearchInput(query = "java", focusRequester = state.inputFocusRequester, focusEnabled = true,
                onMoveDown = { scope.launch { state.requestReturnContentFocus() } }, editing = false,
                onEditingChange = {}, onEditorMountedChange = {},
                onFocusedChange = { state.inputFocused = it }, onEditingStarted = {},
                onQueryChange = {}, onSubmit = {})
            SearchResultsContent(modifier = Modifier.weight(1f), keyword = "java", users = users,
                usersError = usersError, retryingSections = emptySet(), onRetrySection = onRetrySection,
                bangumi = emptyList(), bangumiError = if (allFailed) "timeout" else null,
                bangumiTotal = 0, bangumiHasMore = false, bangumiLoadingMore = false, bangumiLoadMoreError = null,
                films = emptyList(), filmsError = if (allFailed) "timeout" else null,
                filmsTotal = 0, filmsHasMore = false, filmsLoadingMore = false, filmsLoadMoreError = null,
                results = emptyList(), loading = false, loadingMore = false, hasMore = false,
                loadMoreError = null, errorMessage = if (allFailed) "timeout" else null,
                persistedFocusState = state.resultFocusState, initialFirstVisibleItemIndex = 0,
                initialFirstVisibleItemScrollOffset = 0, restoreFocus = false, requestInitialFocus = requestInitialFocus,
                initialFocusRequester = initial, searchInputFocusRequester = state.inputFocusRequester,
                onErrorFocusRequestChanged = { state.requestErrorContentFocus = it },
                onFallbackInputFocus = { false }, onFocusRestoreHandled = {},
                onInitialFocusHandled = { requestInitialFocus = false },
                onListPositionChanged = { _, _ -> }, onOpenVideo = {}, onOpenCreator = {},
                onRetry = {}, onRetryAll = onRetryAll, onLoadMore = {}, onLoadMoreBangumi = {}, onLoadMoreFilms = {})
        }
    }
}
