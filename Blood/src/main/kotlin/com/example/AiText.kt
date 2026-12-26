// AI prompt and reply reading (no network here)
package com.example

val AI_PROVIDERS = listOf("Gemini", "OpenAI", "Claude", "OpenRouter", "Groq", "Custom")

val THINKING_LEVELS = listOf("Default", "Off", "Low", "Medium", "High")

class Idea(val title: String, val year: Int?, val movie: Boolean)

fun systemPrompt(today: String, language: String, extra: String): String = buildString {
    appendLine("You recommend movies, series and anime inside a streaming search app. Today is $today.")
    appendLine("Rules:")
    appendLine("1. Suggest only real, released titles you are sure exist. Never invent or guess a title.")
    appendLine("2. Use the official title as listed on IMDb or Kitsu (English, or romaji for anime without an English title). No season numbers, years or notes inside the title.")
    appendLine("3. Follow every condition in the request: genre, mood, style, era, country, length, and titles to be similar to. Do not list the titles the user says they have already seen or compares against.")
    appendLine("4. Order by how well each fits. Mix well known picks with a few less obvious good ones. Give each franchise once.")
    appendLine("5. Never suggest content that sexualizes minors.")
    if (language != OFF) appendLine("6. The user mostly watches in $language. When fit is equal, prefer titles with an official $language dub.")
    if (extra.isNotBlank()) appendLine("Instructions from the user, to follow unless they conflict with rule 5 or the reply format: $extra")
    append("Reply with only a JSON array of at most 15 objects, no other text: ")
    append("[{\"title\": \"...\", \"year\": 2014, \"type\": \"movie\" or \"series\"}]")
}

private val ITEM = Regex("\\{[^{}]*\\}")
private val TITLE = Regex("\"title\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
private val YEAR = Regex("\"year\"\\s*:\\s*\"?(\\d{4})")
private val TYPE = Regex("\"type\"\\s*:\\s*\"(\\w+)")

/** Reads the titles even if the reply has extra text or is cut off. */
fun parseIdeas(reply: String): List<Idea> = ITEM.findAll(reply).mapNotNull { match ->
    val item = match.value
    val title = TITLE.find(item)?.groupValues?.get(1)
        ?.replace("\\\"", "\"")?.replace("\\\\", "\\")?.trim()
    if (title.isNullOrBlank()) null else Idea(
        title,
        YEAR.find(item)?.groupValues?.get(1)?.toInt(),
        TYPE.find(item)?.groupValues?.get(1).equals("movie", ignoreCase = true)
    )
}.distinctBy { it.title.lowercase() }.take(15).toList()
