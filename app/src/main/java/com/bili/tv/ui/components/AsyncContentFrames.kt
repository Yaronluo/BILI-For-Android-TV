package com.bili.tv.ui.components

import android.view.View

internal const val HOME_COVER_CACHE_KEY_PREFIX = "home-cover-v7:"
internal const val PROFILE_AVATAR_CACHE_KEY_PREFIX = "profile-avatar-v7:"

/**
 * Requests the same compatibility redraw sequence used for asynchronous images on the TV.
 *
 * The timings are intentionally unchanged: some physical TV renderers do not display an image
 * that completes behind a recently removed hardware layer until a later host-view invalidation.
 */
internal fun View.requestAsyncContentFrames() {
    postInvalidateOnAnimation()
    postDelayed({ postInvalidateOnAnimation() }, 120L)
    postDelayed({ postInvalidateOnAnimation() }, 400L)
}
