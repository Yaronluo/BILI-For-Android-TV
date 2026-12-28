package com.bili.tv.ui.screens

import kotlinx.coroutines.delay

/** A successful show request is not proof that the IME created a visible input window. */
internal suspend fun showSearchImeWhenReady(
    prepareEditor: () -> Boolean,
    stillFocused: () -> Boolean,
    isVisible: () -> Boolean,
    requestShow: () -> Unit,
    pause: suspend (Long) -> Unit = { delay(it) },
): Boolean {
    repeat(30) {
        if (prepareEditor()) {
            repeat(3) {
                if (!stillFocused()) return false
                if (isVisible()) return true
                requestShow()
                pause(180L)
            }
            return stillFocused() && isVisible()
        }
        pause(32L)
    }
    return false
}
