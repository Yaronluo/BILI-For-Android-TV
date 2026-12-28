package com.bili.tv.ui.screens

import androidx.compose.ui.focus.FocusRequester
import com.bili.tv.model.VideoItem

/** One lazy-list generation carries its own cards and focus handles together. */
internal data class DetailShelfItem(
    val video: VideoItem,
    val key: String,
    val focusRequester: FocusRequester,
)

/** Composition-local: never retain attached focus handles across detail navigation. */
internal class DetailShelfFocusRegistry {
    private val requesters = mutableMapOf<String, FocusRequester>()

    fun snapshot(shelf: String, videos: List<VideoItem>): List<DetailShelfItem> = videos.map { video ->
        val key = "$shelf:${video.id}"
        DetailShelfItem(video, key, requesters.getOrPut(key) { FocusRequester() })
    }
}
