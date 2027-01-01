// Finds a database title on one provider
package com.example

import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.fixUrl
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

class Wanted(
    val names: List<String>,
    val year: Int?,
    val movie: Boolean,
    val season: Int,
    val episode: Int,
    /** Own names of this season, such as "High School DxD New" */
    val seasonNames: List<String> = emptyList()
) {
    companion object {
        fun parse(data: String): Wanted {
            val o = JSONObject(data)
            val t = o.getJSONArray("t")
            return Wanted(
                List(t.length()) { t.getString(it) }, o.optInt("y").takeIf { it > 0 },
                o.getBoolean("m"), o.getInt("s"), o.getInt("e"),
                o.optJSONArray("a")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            )
        }
    }
}

/** What to pass to the provider's loadLinks. */
class Target(val data: String, val hint: String)

private class Page(val seasons: List<Int>, val title: String, val response: LoadResponse)

private typealias Guard = suspend (String, String, Long, suspend () -> Any?) -> Any?

/** A series page's episode lists, each marked "dub" if it is the dubbed one. */
fun episodeGroups(response: LoadResponse): List<Pair<String, List<Episode>>> = when (response) {
    is TvSeriesLoadResponse -> listOf("" to response.episodes)
    is AnimeLoadResponse -> response.episodes.map { (status, list) ->
        (if (status == DubStatus.Dubbed) "dub" else "") to list
    }
    else -> emptyList()
}

private const val KEEP_PAGES = 600_000L

class Finder(
    private val guard: Guard,
    /** Provider name, whether its search answered, and the time taken in ms. */
    private val report: (String, Boolean, Long) -> Unit
) {
    // Pages are reused for the next episode, for 10 minutes
    private val cache = ConcurrentHashMap<String, Pair<Long, List<Page>>>()

    suspend fun find(api: MainAPI, wanted: Wanted): List<Target> {
        val key = "${api.name}|${wanted.names.first()}|${wanted.year}|${wanted.season}|${wanted.movie}"
        val cached = cache[key]?.takeIf { System.currentTimeMillis() - it.first < KEEP_PAGES }?.second
        val pages = cached ?: pages(api, wanted).also {
            if (it.isNotEmpty()) {
                removeExpired()
                cache[key] = System.currentTimeMillis() to it
            }
        }
        val targets = pages.flatMap { targets(it, wanted) }.distinctBy { it.data }.take(4)
        if (targets.isEmpty() && pages.isNotEmpty()) BloodLog.add(
            "FIND ${api.name}: page found but not season ${wanted.season} episode ${wanted.episode}"
        )
        return targets
    }

    // An iterator, as removeIf needs a newer Android than the app supports
    private fun removeExpired() {
        val now = System.currentTimeMillis()
        val pages = cache.values.iterator()
        while (pages.hasNext()) if (now - pages.next().first >= KEEP_PAGES) pages.remove()
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun pages(api: MainAPI, wanted: Wanted): List<Page> {
        // Main name, the season's own name, then other names in Latin letters
        val latin = { n: String -> n.all { it.code < 0x250 } }
        val first = (listOf(wanted.names.first()) + wanted.seasonNames.filter(latin).take(1))
            .distinctBy { normalize(it) }
        val others = wanted.names.drop(1).filter(latin).take(2)
            .filter { o -> first.none { normalize(it) == normalize(o) } }
        val season = wanted.season.coerceAtLeast(1)

        // Seasons to read from a page with this title, or null if it is something else
        fun seasonsOf(title: String): List<Int>? =
            if (matchSeason(title, wanted.seasonNames, 1) != null) listOf(1, season)
            else matchSeason(title, wanted.names, season)?.let { listOf(it) }

        suspend fun search(query: String): List<Pair<com.lagradost.cloudstream3.SearchResponse, List<Int>>>? {
            val results = guard(api.name, "search", 10_000) {
                api.search(query, 1)?.items ?: emptyList<Any>()
            } as List<com.lagradost.cloudstream3.SearchResponse>? ?: return null
            val kept = results.mapNotNull { r -> seasonsOf(r.name)?.let { r to it } }
            val names = if (kept.isEmpty()) results.take(5).map { it.name } else kept.map { it.first.name }
            BloodLog.add(
                "FIND ${api.name}: '$query' season $season gave ${results.size}, ${kept.size} match" +
                    if (names.isEmpty()) "" else (if (kept.isEmpty()) ", not matching: " else ": ") +
                        names.joinToString(" | ")
            )
            return kept
        }

        // The first names are searched together
        val answers = coroutineScope {
            first.map { query ->
                async {
                    val start = System.currentTimeMillis()
                    val found = search(query)
                    found to System.currentTimeMillis() - start
                }
            }.awaitAll()
        }
        val answered = answers.filter { it.first != null }
        report(api.name, answered.isNotEmpty(), (answered.ifEmpty { answers }).minOf { it.second })
        var matches = answers.flatMap { it.first ?: return emptyList() }
        for (query in others) {
            if (matches.isNotEmpty()) break
            matches = search(query) ?: return emptyList()
        }

        // Matching pages are opened together; their order is kept
        return coroutineScope {
            matches.distinctBy { it.first.url }.take(4).map { (result, seasons) ->
                async {
                    val page = guard(api.name, "open", 15_000) { api.load(api.fixUrl(result.url)) } as LoadResponse?
                        ?: return@async null
                    val year = page.year
                    // A remake with the same name has a different year
                    val wrong = year != null && wanted.year != null &&
                        if (wanted.movie) kotlin.math.abs(year - wanted.year) > 1 else year < wanted.year - 1
                    if (wrong) {
                        BloodLog.add("FIND ${api.name}: skipped '${result.name}', year $year is not ${wanted.year}")
                        null
                    } else Page(seasons, "${result.name} ${page.name}", page)
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun targets(page: Page, wanted: Wanted): List<Target> {
        val response = page.response
        if (wanted.movie) return when (response) {
            is MovieLoadResponse -> listOf(Target(response.dataUrl, page.title))
            is LiveStreamLoadResponse -> listOf(Target(response.dataUrl, page.title))
            else -> emptyList()
        }
        return episodeGroups(response).mapNotNull { (dub, list) ->
            val inSeason = page.seasons.asSequence()
                .map { number -> list.filter { (it.season ?: 1) == number } }
                .firstOrNull { it.isNotEmpty() } ?: emptyList()
            val episode = inSeason.firstOrNull { it.episode == wanted.episode }
                // Some providers give no numbers, only the order
                ?: inSeason.takeIf { l -> l.all { it.episode == null } }?.getOrNull(wanted.episode - 1)
            episode?.let { Target(it.data, "${page.title} $dub") }
        }
    }
}
