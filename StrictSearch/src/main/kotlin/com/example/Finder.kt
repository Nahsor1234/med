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
import org.json.JSONObject

class Wanted(val names: List<String>, val year: Int?, val movie: Boolean, val season: Int, val episode: Int) {
    companion object {
        fun parse(data: String): Wanted {
            val o = JSONObject(data)
            val t = o.getJSONArray("t")
            return Wanted(
                List(t.length()) { t.getString(it) }, o.optInt("y").takeIf { it > 0 },
                o.getBoolean("m"), o.getInt("s"), o.getInt("e")
            )
        }
    }
}

/** What to pass to the provider's loadLinks. */
class Target(val data: String, val hint: String)

private class Page(val season: Int, val title: String, val response: LoadResponse)

private typealias Guard = suspend (String, String, Long, suspend () -> Any?) -> Any?

class Finder(private val guard: Guard) {
    // Pages are reused for the next episode, for 10 minutes
    private val cache = ConcurrentHashMap<String, Pair<Long, List<Page>>>()

    suspend fun find(api: MainAPI, wanted: Wanted): List<Target> {
        val key = "${api.name}|${wanted.names.first()}|${wanted.year}|${wanted.season}|${wanted.movie}"
        val cached = cache[key]?.takeIf { System.currentTimeMillis() - it.first < 600_000 }?.second
        val pages = cached ?: pages(api, wanted).also {
            if (it.isNotEmpty()) cache[key] = System.currentTimeMillis() to it
        }
        return pages.flatMap { targets(it, wanted) }.distinctBy { it.data }.take(4)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun pages(api: MainAPI, wanted: Wanted): List<Page> {
        // Main name first, then up to two other names written in Latin letters
        val queries = (listOf(wanted.names.first()) +
            wanted.names.drop(1).filter { n -> n.all { it.code < 0x250 } }.take(2))
            .distinctBy { normalize(it) }
        val names = wanted.names

        for (query in queries) {
            val results = guard(api.name, "search", 10_000) {
                api.search(query, 1)?.items ?: emptyList<Any>()
            } as List<com.lagradost.cloudstream3.SearchResponse>? ?: return emptyList()

            val matches = results.mapNotNull { r ->
                matchSeason(r.name, names, wanted.season.coerceAtLeast(1))?.let { r to it }
            }.take(3)
            if (matches.isEmpty()) continue

            return matches.mapNotNull { (result, season) ->
                val page = guard(api.name, "open", 15_000) { api.load(api.fixUrl(result.url)) } as LoadResponse?
                    ?: return@mapNotNull null
                val year = page.year
                // A remake with the same name has a different year
                val wrong = year != null && wanted.year != null &&
                    if (wanted.movie) kotlin.math.abs(year - wanted.year) > 1 else year < wanted.year - 1
                if (wrong) {
                    StrictLog.add("${api.name}: skipped '${result.name}', year $year is not ${wanted.year}")
                    null
                } else Page(season, "${result.name} ${page.name}", page)
            }
        }
        return emptyList()
    }

    private fun targets(page: Page, wanted: Wanted): List<Target> {
        val response = page.response
        if (wanted.movie) return when (response) {
            is MovieLoadResponse -> listOf(Target(response.dataUrl, page.title))
            is LiveStreamLoadResponse -> listOf(Target(response.dataUrl, page.title))
            else -> emptyList()
        }
        val groups: List<Pair<String, List<Episode>>> = when (response) {
            is TvSeriesLoadResponse -> listOf("" to response.episodes)
            is AnimeLoadResponse -> response.episodes.map { (status, list) ->
                (if (status == DubStatus.Dubbed) "dub" else "") to list
            }
            else -> emptyList()
        }
        return groups.mapNotNull { (dub, list) ->
            val inSeason = list.filter { (it.season ?: 1) == page.season }
            val episode = inSeason.firstOrNull { it.episode == wanted.episode }
                // Some providers give no numbers, only the order
                ?: inSeason.takeIf { l -> l.all { it.episode == null } }?.getOrNull(wanted.episode - 1)
            episode?.let { Target(it.data, "${page.title} $dub") }
        }
    }
}
