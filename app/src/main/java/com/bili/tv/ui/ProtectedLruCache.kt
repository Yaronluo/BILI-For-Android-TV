package com.bili.tv.ui

internal class ProtectedLruCache<K, V>(
    private val maxSize: Int,
) {
    private val entries = LinkedHashMap<K, V>(maxSize.coerceAtLeast(1), 0.75f, true)

    fun getOrPut(key: K, protectedKeys: Set<K>, create: () -> V): V {
        entries[key]?.let { return it }
        return create().also { value ->
            entries[key] = value
            trim(protectedKeys + key)
        }
    }

    fun trim(protectedKeys: Set<K>) {
        while (entries.size > maxSize) {
            val keyToRemove = entries.keys.firstOrNull { it !in protectedKeys } ?: return
            entries.remove(keyToRemove)
        }
    }
}
