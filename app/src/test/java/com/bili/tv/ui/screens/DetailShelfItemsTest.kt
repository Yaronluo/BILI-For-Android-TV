package com.bili.tv.ui.screens

import com.bili.tv.model.VideoItem
import org.junit.Assert.*
import org.junit.Test

class DetailShelfItemsTest {
    @Test fun pendingLazyGenerationKeepsItsCardsAndHandlesAfterReplacement() {
        val registry = DetailShelfFocusRegistry()
        val incoming = mutableListOf(card("ss1172"))
        val old = registry.snapshot("related", incoming)
        incoming.clear()
        incoming.add(card("ss23884"))
        val fresh = registry.snapshot("related", incoming)

        assertEquals("related:ss1172", old.single().key)
        assertEquals("ss1172", old.single().video.id)
        assertEquals("related:ss23884", fresh.single().key)
        assertNotSame(old.single().focusRequester, fresh.single().focusRequester)
        assertSame(old.single().focusRequester, registry.snapshot("related", listOf(card("ss1172"))).single().focusRequester)
    }

    @Test fun enrichmentAndReorderingKeepExistingCardFocus() {
        val registry = DetailShelfFocusRegistry()
        val original = registry.snapshot("series", listOf(card("ss2"), card("ss3")))
        val enriched = registry.snapshot("series", listOf(card("ss3"), card("ss2").copy(rating = "9.5")))
        assertSame(original[0].focusRequester, enriched[1].focusRequester)
        assertSame(original[1].focusRequester, enriched[0].focusRequester)
        assertEquals("9.5", enriched[1].video.rating)
        assertEquals("", original[0].video.rating)
    }

    @Test fun shelvesAndNewCompositionsDoNotShareFocusHandles() {
        val registry = DetailShelfFocusRegistry()
        val videos = listOf(card("ss2"))
        val related = registry.snapshot("related", videos).single()
        assertNotSame(related.focusRequester, registry.snapshot("series", videos).single().focusRequester)
        assertNotSame(related.focusRequester, DetailShelfFocusRegistry().snapshot("related", videos).single().focusRequester)
        assertTrue(registry.snapshot("related", emptyList()).isEmpty())
    }

    private fun card(id: String) = VideoItem(id, id, "", "", "", "番剧", "", 0L, 0L, "", isPgc = true)
}
