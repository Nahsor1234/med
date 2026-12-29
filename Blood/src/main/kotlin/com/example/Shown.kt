// Which built-in presets and which extensions are listed (pure logic)
package com.example

/** Built-in presets the user has not deleted. "Off" is always listed: it turns a filter off. */
fun <T> shownPresets(all: List<T>, hidden: Set<String>, name: (T) -> String): List<T> =
    all.filter { name(it) == OFF || name(it) !in hidden }

const val ALL_KINDS = "All"

/** Filter chips of "Find extensions" and the types an extension declares for each. */
val EXTENSION_KINDS = linkedMapOf(
    ALL_KINDS to emptySet(),
    "Movies" to setOf("Movie", "AnimeMovie"),
    "Series" to setOf("TvSeries", "Cartoon"),
    "Anime" to setOf("Anime", "AnimeMovie", "OVA"),
    "Asian" to setOf("AsianDrama"),
    "Live" to setOf("Live")
)

fun hasKind(types: List<String>?, kind: String): Boolean =
    kind == ALL_KINDS || types.orEmpty().any { it in EXTENSION_KINDS[kind].orEmpty() }
