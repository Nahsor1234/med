// Decides which sources reach the player, and when
package com.example

/**
 * Preferred language sources go out at once. Others wait, and are released
 * if no preferred one has arrived after a while. Each provider is capped unless perProvider <= 0.
 */
class Collector<T>(
    private val wanted: String,
    private val onlyWanted: Boolean,
    private val out: (T) -> Unit,
    private val perProvider: Int = 15
) {
    private val seen = HashSet<String>()
    private val used = HashMap<String, Int>()
    private val waiting = ArrayList<Pair<String, T>>()
    private var released = false
    private var preferred = 0
    var sent = 0
        private set

    private fun send(provider: String, item: T) {
        val count = used[provider] ?: 0
        if (perProvider > 0 && count >= perProvider) return
        used[provider] = count + 1
        sent++
        out(item)
    }

    @Synchronized
    fun add(provider: String, key: String, item: T, languages: Set<String>, chosen: Boolean = false) {
        if (!seen.add(key)) return
        if (chosen) {
            // The source used for the last episode: never held back or capped
            sent++
            out(item)
        } else if (wanted in languages) {
            preferred++
            send(provider, item)
        } else if (wanted == OFF || released) send(provider, item)
        else waiting.add(provider to item)
    }

    private fun flush() {
        waiting.forEach { send(it.first, it.second) }
        waiting.clear()
    }

    @Synchronized
    fun releaseIfNothingPreferred() {
        if (preferred == 0) {
            released = true
            flush()
        }
    }

    /** "Only" mode drops the rest, unless nothing matched the language. */
    @Synchronized
    fun finish() {
        if (!onlyWanted || preferred == 0) flush()
        BloodLog.add("SOURCES: $preferred $wanted, ${waiting.size} hidden, $sent shown")
    }
}
