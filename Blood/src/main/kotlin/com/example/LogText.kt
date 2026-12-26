// Sorting log entries (no Android types)
package com.example

val LOG_FILTERS = listOf("All", "Problems", "AI", "Search", "Sources", "Video")

/** 'E' error, 'W' warning, 'I' normal */
fun logLevel(message: String): Char {
    val first = message.substringBefore('\n')
    return when {
        " ERROR" in first || first.startsWith("ERROR") || "Cannot" in first -> 'E'
        "TIMEOUT" in first || "skipped" in first || "Skipped" in first -> 'W'
        else -> 'I'
    }
}

fun matchesLog(message: String, filter: String, text: String): Boolean {
    if (text.isNotBlank() && !message.contains(text.trim(), ignoreCase = true)) return false
    val first = message.substringBefore('\n')
    fun starts(vararg words: String) = words.any { first.startsWith(it, ignoreCase = it == "VIDEO") }
    return when (filter) {
        "Problems" -> logLevel(message) != 'I'
        "AI" -> starts("AI")
        "Search" -> starts("SEARCH", "DONE", "OPEN", "Database", "HOME") || ": search " in first || ": open " in first
        "Sources" -> starts("PLAY", "FIND", "LINK", "SOURCES") || ": sources " in first
        "Video" -> starts("VIDEO")
        else -> true
    }
}

/** The newest part of a long text. The Android clipboard cannot hold very large text. */
fun newest(text: String, limit: Int): String =
    if (text.length <= limit) text
    else "(older lines left out, use Save file for all)\n" + text.takeLast(limit).substringAfter('\n')

/**
 * Adds [piece] to a growing entry and hides [secrets], looking only at the new end.
 * The look-back is long enough to catch a secret split between two pieces.
 */
fun appendHidden(text: StringBuilder, piece: String, secrets: Collection<String>, max: Int) {
    if (text.length >= max) return
    val from = maxOf(0, text.length - (secrets.maxOfOrNull { it.length } ?: 0))
    text.append(piece)
    if (secrets.isNotEmpty()) {
        var end = text.substring(from)
        secrets.forEach { end = end.replace(it, "***") }
        text.replace(from, text.length, end)
    }
    if (text.length > max) text.setLength(max)
}
