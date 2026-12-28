package com.bili.tv.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState

@Composable
internal fun rememberDiagnosticLazyListState(initialFirstVisibleItemIndex: Int = 0, initialFirstVisibleItemScrollOffset: Int = 0): LazyListState {
    val state = rememberLazyListState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
    DiagnosticScrollState("lazy_list", state, initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset) {
        Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, state.isScrollInProgress)
    }
    return state
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun rememberDiagnosticLazyListState(initialFirstVisibleItemIndex: Int = 0, initialFirstVisibleItemScrollOffset: Int = 0,
    prefetchStrategy: androidx.compose.foundation.lazy.LazyListPrefetchStrategy): LazyListState {
    val state = rememberLazyListState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset, prefetchStrategy)
    DiagnosticScrollState("lazy_list", state, initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset) {
        Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, state.isScrollInProgress)
    }
    return state
}

@Composable
internal fun rememberDiagnosticLazyGridState(initialFirstVisibleItemIndex: Int = 0, initialFirstVisibleItemScrollOffset: Int = 0): LazyGridState {
    val state = rememberLazyGridState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
    DiagnosticScrollState("lazy_grid", state, initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset) {
        Triple(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset, state.isScrollInProgress)
    }
    return state
}

@Composable
private fun DiagnosticScrollState(site: String, state: Any, requestedIndex: Int, requestedOffset: Int, read: () -> Triple<Int, Int, Boolean>) {
    val origin = remember(state) { DiagnosticTrace.fields() + mapOf("scrollInstance" to DiagnosticTrace.id(), "site" to site) }
    DisposableEffect(state) {
        DiagnosticLogger.event("scroll", "mounted", origin + mapOf("requestedIndex" to requestedIndex, "requestedOffset" to requestedOffset))
        onDispose {
            val (index, offset, _) = read()
            DiagnosticLogger.event("scroll", "unmounted", origin + mapOf("actualIndex" to index, "actualOffset" to offset))
        }
    }
    LaunchedEffect(state) {
        var lastAt = 0L
        var previousMoving = false
        snapshotFlow { read() }.collect { (index, offset, moving) ->
            val now = System.nanoTime()
            if (moving != previousMoving || lastAt == 0L || (DiagnosticLogger.isRecording && now - lastAt > 500_000_000)) {
                DiagnosticLogger.event("scroll", "position", origin + mapOf("index" to index, "offset" to offset, "moving" to moving))
                lastAt = now
            }
            previousMoving = moving
        }
    }
}

@Composable
internal fun DiagnosticLaunchedEffect(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    LaunchedEffect(*keys) {
        DiagnosticTrace.operation("page", block.javaClass.name.substringAfter("com.bili.tv.")) { coroutineScope { block() } }
    }
}

/** Record loading/empty/error component lifetime, without titles, messages or search input. */
@Composable
internal fun DiagnosticVisibleState(component: String, state: String) {
    val instance = remember { DiagnosticTrace.id() }
    DisposableEffect(state) {
        val fields = DiagnosticTrace.fields() + mapOf("component" to component, "componentInstance" to instance, "state" to state)
        val at = System.nanoTime()
        DiagnosticLogger.event("page", "state_visible", fields)
        onDispose { DiagnosticLogger.event("page", "state_hidden", fields + mapOf("visibleMs" to (System.nanoTime() - at) / 1_000_000)) }
    }
}
