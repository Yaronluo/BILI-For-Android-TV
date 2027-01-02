package com.bili.tv.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import coil.request.ImageRequest

internal const val VIDEO_COVER_WIDTH = 512
internal const val VIDEO_COVER_HEIGHT = 288
internal const val HOME_POSTER_COVER_WIDTH = 384
internal const val HOME_POSTER_COVER_HEIGHT = 512

internal fun videoCoverThumbnailUrl(
    url: String,
    width: Int,
    height: Int,
): String {
    if (url.isBlank() || width <= 0 || height <= 0) return url
    val supportsBiliTransform = url.contains("hdslb.com/") || url.contains("biliimg.com/")
    if (!supportsBiliTransform || url.substringAfterLast('/').contains('@')) return url
    return "$url@${width}w_${height}h_1c.webp"
}

internal fun videoCoverRequestUrl(
    url: String,
    width: Int,
    height: Int,
): String? {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return null
    return videoCoverThumbnailUrl(trimmed, width, height)
}

private fun videoCoverImageRequest(
    context: Context,
    thumbnailUrl: String,
    width: Int,
    height: Int,
): ImageRequest {
    val cacheKey = HOME_COVER_CACHE_KEY_PREFIX + thumbnailUrl
    return ImageRequest.Builder(context)
        .data(thumbnailUrl)
        .memoryCacheKey(cacheKey)
        .diskCacheKey(cacheKey)
        // Do not wait for a later Compose measurement pass before starting the request.
        // On the physical TV that pass can be delayed until the first DPAD input, leaving every
        // cover at its gradient placeholder even though the feed data is already on screen.
        .size(width, height)
        .crossfade(false)
        .build()
}

@Composable
internal fun rememberVideoCoverImageRequest(
    url: String,
    width: Int,
    height: Int,
): ImageRequest? {
    val context = LocalContext.current
    return remember(context, url, width, height) {
        videoCoverRequestUrl(url, width, height)?.let { thumbnailUrl ->
            videoCoverImageRequest(
                context = context,
                thumbnailUrl = thumbnailUrl,
                width = width,
                height = height,
            )
        }
    }
}

@Composable
internal fun rememberRequestCoverFrame(): () -> Unit {
    val hostView = LocalView.current
    return remember(hostView) {
        { hostView.requestAsyncContentFrames() }
    }
}
