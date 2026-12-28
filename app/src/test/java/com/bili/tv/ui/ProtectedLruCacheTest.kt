package com.bili.tv.ui

import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class ProtectedLruCacheTest {
    @Test
    fun removesLeastRecentlyUsedUnprotectedEntry() {
        val cache = ProtectedLruCache<Int, Any>(maxSize = 2)
        val first = cache.getOrPut(1, emptySet()) { Any() }
        val second = cache.getOrPut(2, emptySet()) { Any() }
        assertSame(first, cache.getOrPut(1, emptySet()) { Any() })

        cache.getOrPut(3, emptySet()) { Any() }

        assertSame(first, cache.getOrPut(1, emptySet()) { Any() })
        assertNotSame(second, cache.getOrPut(2, emptySet()) { Any() })
    }

    @Test
    fun keepsProtectedBackStackEntriesUntilTheyCanBeTrimmedSafely() {
        val cache = ProtectedLruCache<Int, Any>(maxSize = 1)
        val first = cache.getOrPut(1, setOf(1)) { Any() }
        val second = cache.getOrPut(2, setOf(1, 2)) { Any() }

        assertSame(first, cache.getOrPut(1, setOf(1, 2)) { Any() })
        assertSame(second, cache.getOrPut(2, setOf(1, 2)) { Any() })

        cache.trim(setOf(2))

        assertSame(second, cache.getOrPut(2, setOf(2)) { Any() })
        assertNotSame(first, cache.getOrPut(1, setOf(1)) { Any() })
    }
}
