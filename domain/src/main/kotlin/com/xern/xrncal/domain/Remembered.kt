package com.xern.xrncal.domain

import java.util.concurrent.ConcurrentHashMap

/** What [make] gives for a text, kept for the next time it is asked. Past [max] texts it starts over. */
internal class Remembered<V : Any>(private val max: Int = 5_000, private val make: (String) -> V) {
    private val kept = ConcurrentHashMap<String, V>()

    operator fun get(text: String): V = kept[text] ?: make(text).also {
        if (kept.size >= max) kept.clear()
        kept[text] = it
    }
}
