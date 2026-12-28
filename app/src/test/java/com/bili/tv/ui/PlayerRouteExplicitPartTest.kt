package com.bili.tv.ui

import com.bili.tv.model.VideoItem
import com.bili.tv.player.nextPlaybackExplicitPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for Sol Review P1: PlayerScreen's onPlayVideo used to replace the player route
 * with explicitPart = false for every source, so a remote resume could override the exact part the
 * user requested from the collection panel or via Next. The routing helper now carries the flag
 * decided at each PlayerScreen call site: playlist/collection/Next selections pin the requested
 * part (explicitPart = true), while recommendation-like entries stay unpinned (false) so the
 * resume lookup may still pick the exact part.
 */
class PlayerRouteExplicitPartTest {

    private fun video(
        id: String = "BV1test",
        cid: Long = 0L,
        title: String = "视频",
    ) = VideoItem(
        id = id,
        title = title,
        subtitle = "",
        description = "",
        duration = "00:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        bvid = "BV1test",
        cid = cid,
    )

    // ---- collection / playlist 分P selection -> explicitPart = true ----

    @Test
    fun collectionPartSelection_buildsPinnedPlayerRoute() {
        val part = video(id = "BV1multi", cid = 200L, title = "分P 2")

        val route = playerReplacementRoute(part, explicitPart = true)

        assertTrue("collection 分P selection must pin the requested part", route.explicitPart)
        assertEquals(Route.Player(part, explicitPart = true), route)
    }

    // ---- Next / autoplay to the next playlist part -> explicitPart = true ----

    @Test
    fun nextToPlaylistPart_pinsRequestedPart() {
        val nextPart = video(id = "BV1multi", cid = 200L, title = "分P 2")

        assertTrue(
            "Next to the following playlist part is a part lock (exact cid)",
            nextPlaybackExplicitPart(nextInPlaylist = nextPart),
        )

        val route = playerReplacementRoute(nextPart, explicitPart = true)
        assertTrue("the resulting player route pins the part", route.explicitPart)
    }

    // ---- Next / autoplay to a related suggestion -> recommendation, explicitPart = false ----

    @Test
    fun nextToRelatedSuggestion_staysUnpinned() {
        assertFalse(
            "a single-part video's next target is a related suggestion, not a part lock",
            nextPlaybackExplicitPart(nextInPlaylist = null),
        )

        val suggestion = video(id = "BV1rec", cid = 100L)
        val route = playerReplacementRoute(suggestion, explicitPart = false)
        assertFalse("recommendation routes stay unpinned for remote resume", route.explicitPart)
        assertEquals(Route.Player(suggestion), route)
    }

    // ---- recommendation default -> explicitPart = false ----

    @Test
    fun recommendationRowDefault_buildsUnpinnedPlayerRoute() {
        val recommended = video(id = "BV1rec")

        // The recommendations row opens videos via onOpenVideo -> openVideo(), which builds the
        // player route with the unpinned default so a remote resume may pick the exact part.
        val route = Route.Player(recommended)
        assertFalse("recommendation entries must stay unpinned", route.explicitPart)
    }
}
