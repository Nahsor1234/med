// Pure text and matching logic, no Android or CloudStream types
package com.example

import java.text.Normalizer
import java.util.Locale

/** "Ranma ½", "Ranma½" and "Ranma 1/2" all become "ranma 12" */
fun normalize(title: String): String {
    val flat = Normalizer.normalize(title, Normalizer.Form.NFKC)
        .replace('×', 'x') // "D×D" is typed as "DxD"
        .lowercase(Locale.ROOT)
        .replace(Regex("(?<=\\d)[/\u2044](?=\\d)"), "")
    return Regex("[\\p{L}\\p{M}]+|\\p{N}+")
        .findAll(flat)
        .joinToString(" ") { it.value }
}

data class CleanTitle(val title: String, val year: Int?)

private const val STRONG =
    "dubbed|dub|subbed|audio|480p|720p|1080p|2160p|webrip|bluray|esubs?|web-?dl|hdrip"
private const val WEAK =
    "hindi|english|tamil|telugu|japanese|sub|dual|multi|org|hd|4k|uncensored"
private val strongWord = Regex("(?i)\\b($STRONG)\\b")
private val tagWord = Regex("(?i)\\b($STRONG|$WEAK)\\b")
private val trailingTags = Regex("(?i)(?:[\\s\\-|:+,&]+(?:$STRONG|$WEAK))+[\\s\\-|:]*$")
private val seasonOne = Regex("(?i)[\\s\\-|:(\\[•]*\\b(season\\s*0?1|s0?1)\\b[)\\]]?\\s*$")
// Everything from here on describes the file, not the title
private val releaseStart = Regex(
    "(?i)([\\[{]|\\|\\||\\b(dual|multi)[ \\-]?audio\\b|\\b(480p|720p|1080p|2160p|web-?dl|webrip|bluray|hdrip)\\b|" +
        "\\b(hindi|english|tamil|telugu)[ \\-]?(dubbed|dub)\\b|\\banime series\\b)"
)

/** Removes release tags so the same title from different providers matches. */
fun cleanTitle(raw: String): CleanTitle {
    var year: Int? = null
    var t = raw.replace(Regex("(?i)^\\s*download\\s+"), "")
    t = Regex("[\\[({]([^\\])}]*)[\\])}]").replace(t) { match ->
        val inside = match.groupValues[1].trim()
        val found = Regex("^(19|20)\\d\\d\\b").find(inside)?.value?.toInt()
        when {
            found != null -> { year = found; " " }
            tagWord.containsMatchIn(inside) -> " "
            inside.matches(Regex("(?i)(season\\s*0?1|s01)")) -> " "
            else -> match.value
        }
    }
    releaseStart.find(t)?.let {
        val before = t.substring(0, it.range.first)
        // Keep the whole name if nothing would be left
        if (before.any { c -> c.isLetterOrDigit() }) {
            t = before.replace(Regex("(?i)(\\s+(hindi|english|tamil|telugu))+[\\s\\-|:(]*$"), "")
                .trimEnd(' ', '-', '|', ':', '(', '•', '+', ',')
        }
    }
    // Cut a trailing tag run only if it has a clear release tag,
    // so names like "The English" stay whole
    trailingTags.find(t)?.let {
        if (strongWord.containsMatchIn(it.value)) t = t.substring(0, it.range.first)
    }
    t = t.replace(seasonOne, "").replace(Regex("\\s+"), " ").trim()
    return CleanTitle(t.ifBlank { raw.trim() }, year)
}

val LANGUAGES = linkedMapOf(
    "Hindi" to "hin(di)?",
    "English" to "eng(lish)?",
    "Tamil" to "tam(il)?",
    "Telugu" to "tel(ugu)?",
    "Japanese" to "japanese|jpn|jap"
)

private fun audioLanguages(text: String): Set<String> {
    // "English subtitles" says nothing about the audio
    val audio = text.replace(Regex("(?i)\\b(hin|hindi|eng|english)[ ._\\-]*sub(s|bed|title|titles)?\\b"), " ")
        .replace('_', ' ')
    return LANGUAGES.filterValues { Regex("(?i)(?<![a-z])($it)(?![a-z])").containsMatchIn(audio) }.keys
}

/** The link's own label wins; otherwise the title the provider listed. */
fun languagesOf(linkName: String, titleHint: String): Set<String> =
    audioLanguages(linkName).ifEmpty { audioLanguages(titleHint) }

private val FLAGS = mapOf("Hindi" to "🇮🇳", "English" to "🇬🇧", "Tamil" to "🇮🇳", "Telugu" to "🇮🇳", "Japanese" to "🇯🇵")

/**
 * Two lines: provider and languages, then the source's own name.
 * The app adds the quality after the name, so a trailing copy of it is removed.
 */
fun sourceLabel(provider: String, name: String, quality: Int, languages: Set<String>): String {
    val tags = languages.joinToString("+") { it + FLAGS[it].orEmpty() }
    val top = if (tags.isEmpty()) provider else "$provider · [$tags]"
    val own = if (quality < 1 || quality == 400) "" else if (quality == 2160) "4k|2160p" else "${quality}p"
    val rest = if (own.isEmpty()) name.trim()
    else name.replace(Regex("(?i)([\\s|\\-]*[\\[(]?\\b($own)\\b[\\])]?)+\\s*$"), "").trim()
    return "$top\n${rest.ifEmpty { provider }}"
}

private val camWords = Regex("(?i)(?<![a-z])(cam[ ._\\-]?rip|hd[ ._\\-]?cam|hd[ ._\\-]?ts|hdtc|tele[ ._\\-]?sync|tele[ ._\\-]?cine|pre[ ._\\-]?dvd)(?![a-z])")
private val camTag = Regex("(?<![A-Za-z])CAM(?![A-Za-z])")

/** True if the user's filters hide this link. [quality] 400 or below 1 means unknown. */
fun isHidden(name: String, quality: Int, torrent: Boolean, minQuality: Int, hideCam: Boolean, hideTorrents: Boolean): Boolean =
    (hideTorrents && torrent) ||
        (hideCam && (camWords.containsMatchIn(name) || camTag.containsMatchIn(name))) ||
        (quality > 0 && quality != 400 && quality < minQuality)

data class Numbered<T>(val season: Int, val episode: Int, val item: T)

/**
 * Groups episodes of several providers by season and episode.
 * A provider that numbers a multi-season show as one long season is cut off
 * after the first season, so wrong episodes are not attached.
 */
fun <T> mergeEpisodes(sources: List<List<Numbered<T>>>): Map<Pair<Int, Int>, List<T>> {
    fun seasons(list: List<Numbered<T>>) = list.map { it.season }.filter { it > 0 }.toSet()
    val base = sources.maxWithOrNull(
        compareBy<List<Numbered<T>>> { seasons(it).size }.thenBy { it.size }
    ) ?: return emptyMap()
    val firstSeasonEnd = base.filter { it.season == 1 }.maxOfOrNull { it.episode }

    return sources.flatMap { list ->
        val longNumbering = seasons(base).size > 1 && seasons(list) == setOf(1) && firstSeasonEnd != null
        if (longNumbering) list.filter { it.season != 1 || it.episode <= firstSeasonEnd!! } else list
    }
        .groupBy({ it.season to it.episode }, { it.item })
        .toList()
        .sortedWith(compareBy({ it.first.first }, { it.first.second }))
        .toMap()
}

/**
 * Does a provider's title mean this database title? Exact names only, so
 * "High School DxD New" is not taken for "High School DxD".
 * Returns the season to read from the provider page, or null for no match.
 */
fun matchSeason(providerTitle: String, names: List<String>, season: Int): Int? {
    val got = normalize(cleanTitle(providerTitle).title)
    val wanted = names.map { normalize(it) }.filter { it.isNotEmpty() }
    // A page for one season only, e.g. "X Season 2" or "X S2"
    if (season > 1 && wanted.any { got == "$it season $season" || got == "$it s $season" }) return 1
    return if (got in wanted) season else null
}

private val ORDINALS = listOf("second", "third", "fourth", "fifth", "sixth", "seventh", "eighth")

/**
 * Some seasons have their own name ("X New" is also listed as "X 2nd Season").
 * Returns season number to the names of the entry that says it is that season.
 */
fun seasonAliases(baseNames: List<String>, entries: List<List<String>>): Map<Int, List<String>> {
    val base = baseNames.map { normalize(it) }.filter { it.isNotEmpty() }
    val result = HashMap<Int, List<String>>()
    for (names in entries) {
        for (name in names.map { normalize(it) }) {
            val rest = base.firstOrNull { name.startsWith("$it ") }?.let { name.removePrefix("$it ") } ?: continue
            val number = Regex("^(?:season (\\d)|(\\d) ?(?:nd|rd|th) season)$").find(rest)
                ?.let { m -> m.groupValues.drop(1).first { it.isNotEmpty() }.toInt() }
                ?: ORDINALS.indexOfFirst { rest == "$it season" }.takeIf { it >= 0 }?.plus(2)
                ?: continue
            if (number > 1) result[number] = names
        }
    }
    return result
}
