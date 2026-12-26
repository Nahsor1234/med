package com.example

import android.content.Context
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

@CloudstreamPlugin
class StrictSearchPlugin : Plugin() {
    override fun load(context: Context) {
        val store = Store(context.applicationContext)
        registerMainAPI(StrictSearchProvider(store))
        // Gear button on the extension
        openSettings = { showSettings(it, store) }
        StrictLog.add("Strict Search loaded")
    }
}

private const val MOVIE = "movie"
private const val SERIES = "series"

private class Found(val api: String, val result: SearchResponse, val clean: CleanTitle, val year: Int?)
private class Loaded(val source: Source, val response: LoadResponse)
private class EpisodeSource(val episode: Episode, val data: JSONObject)

private fun linkData(api: String, data: String, hint: String) =
    JSONObject().put("a", api).put("d", data).put("h", hint)

class StrictSearchProvider(private val store: Store) : MainAPI() {
    override var name = "Strict Search"
    override var mainUrl = "https://strictsearch.invalid" // no site of its own
    override val supportedTypes =
        setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    private fun providers(): List<MainAPI> {
        // Copy under the list's own lock
        val all = APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
        val off = store.disabled
        return all.filter { it !== this && it.name !in off }
    }

    // null = failed or too slow (already logged)
    private suspend fun <T> guarded(api: String, step: String, ms: Long, block: suspend () -> T): T? {
        var finished = false
        val value = withTimeoutOrNull(ms) {
            try {
                block().also { finished = true }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                finished = true // one broken provider must not break all
                StrictLog.add("$api: $step ERROR ${e.javaClass.simpleName}: ${e.message?.take(150)}")
                null
            }
        }
        if (value == null && !finished) StrictLog.add("$api: $step TIMEOUT after ${ms / 1000} s")
        return value
    }

    // ---- search: one card per title ----

    override suspend fun search(query: String): List<SearchResponse>? {
        val wanted = normalize(query)
        if (wanted.isBlank()) return emptyList()
        val others = providers()
        StrictLog.add("SEARCH '$query' (matching '$wanted') in ${others.size} providers")

        val found = coroutineScope {
            others.map { api -> async { searchOne(api, query, wanted) } }.awaitAll()
        }.flatten()

        // Live, torrent and similar results are not merged
        val (mergeable, others2) = found.partition { kindOf(it.result.type) != null }
        val cards = mergeable
            .groupBy { kindOf(it.result.type)!! to normalize(it.clean.title) }
            .flatMap { (key, group) ->
                // Different years are different titles (remakes)
                val years = group.mapNotNull { it.year }.distinct()
                if (years.size < 2) listOf(card(key.first, key.second, group, years.firstOrNull()))
                else group.groupBy { it.year }.map { (year, same) ->
                    card(key.first, "${key.second} ${year ?: ""}".trim(), same, year)
                }
            }
        val results = (cards + others2.map { it.result })
            .sortedBy { if (normalize(cleanTitle(it.name).title) == wanted) 0 else 1 }

        StrictLog.add("DONE '$query': ${found.size} matches shown as ${results.size} cards")
        return results
    }

    private suspend fun searchOne(api: MainAPI, query: String, wanted: String): List<Found> {
        val start = System.currentTimeMillis()
        // Paged search (as the app calls it) also covers providers with only the old one
        val all = guarded(api.name, "search", 15_000) { api.search(query, 1)?.items ?: emptyList() }
            ?: return emptyList()
        // Whole words only: "ran" does not match "ranma"
        val (kept, removed) = all.partition { " ${normalize(it.name)} ".contains(" $wanted ") }
        val examples = if (removed.isEmpty()) "" else
            ", removed e.g. " + removed.take(3).joinToString(" | ") { it.name }
        StrictLog.add(
            "${api.name}: got ${all.size}, kept ${kept.size}, " +
                "${System.currentTimeMillis() - start} ms$examples"
        )
        return kept.map {
            val clean = cleanTitle(it.name)
            Found(api.name, it, clean, yearOf(it) ?: clean.year)
        }
    }

    private fun kindOf(type: TvType?): String? = when (type) {
        TvType.Movie, TvType.AnimeMovie, TvType.Documentary -> MOVIE
        null, TvType.TvSeries, TvType.Anime, TvType.OVA, TvType.Cartoon, TvType.AsianDrama -> SERIES
        else -> null
    }

    private fun yearOf(result: SearchResponse): Int? = when (result) {
        is com.lagradost.cloudstream3.MovieSearchResponse -> result.year
        is com.lagradost.cloudstream3.TvSeriesSearchResponse -> result.year
        is com.lagradost.cloudstream3.AnimeSearchResponse -> result.year
        else -> null
    }

    private fun card(kind: String, key: String, group: List<Found>, year: Int?): SearchResponse {
        // Stable per title, so watch progress stays with the card
        val url = "$mainUrl/$kind/${key.replace(' ', '-')}"
        val title = group.map { it.clean.title }.minByOrNull { it.length }!!
        val poster = group.firstOrNull { !it.result.posterUrl.isNullOrBlank() }?.result
        store.save(url, Title(title, year, group.map { Source(it.api, it.result.url, it.result.name) }))

        return if (kind == MOVIE) newMovieSearchResponse(title, url, TvType.Movie) {
            posterUrl = poster?.posterUrl
            posterHeaders = poster?.posterHeaders
            this.year = year
        } else newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
            posterUrl = poster?.posterUrl
            posterHeaders = poster?.posterHeaders
            this.year = year
        }
    }

    // ---- load: combine the title pages ----

    override suspend fun load(url: String): LoadResponse? {
        val title = store.title(url) ?: throw ErrorLoadingException("Search for this title again")
        val apis = providers().associateBy { it.name }

        val loaded = coroutineScope {
            title.sources.map { source ->
                async {
                    val api = apis[source.api] ?: return@async null
                    guarded(api.name, "open", 20_000) { api.load(api.fixUrl(source.url)) }
                        ?.let { Loaded(source, it) }
                }
            }.awaitAll()
        }.filterNotNull()

        // Drop remakes that only showed their year on the title page
        val year = title.year
            ?: loaded.mapNotNull { it.response.year }.groupingBy { it }.eachCount()
                .maxByOrNull { it.value }?.key
        val (same, wrong) = loaded.partition {
            val own = it.response.year
            own == null || year == null || kotlin.math.abs(own - year) <= 1
        }
        wrong.forEach { StrictLog.add("${it.source.api}: skipped, year ${it.response.year} is not $year") }

        val movies = same.filter { it.response is MovieLoadResponse || it.response is LiveStreamLoadResponse }
        val series = same.filter { it.response is TvSeriesLoadResponse || it.response is AnimeLoadResponse }
        val wantsMovie = url.startsWith("$mainUrl/$MOVIE/")
        StrictLog.add("OPEN '${title.name}': ${movies.size} movie pages, ${series.size} series pages")

        return when {
            movies.isNotEmpty() && (wantsMovie || series.isEmpty()) -> movie(url, title.name, year, movies)
            series.isNotEmpty() -> show(url, title.name, year, series)
            else -> throw ErrorLoadingException("No provider could open this, see Strict Search logs")
        }
    }

    private fun LoadResponse.copyDetails(all: List<Loaded>, year: Int?) {
        val pages = all.map { it.response }
        val poster = pages.firstOrNull { !it.posterUrl.isNullOrBlank() }
        posterUrl = poster?.posterUrl
        posterHeaders = poster?.posterHeaders
        backgroundPosterUrl = pages.firstNotNullOfOrNull { it.backgroundPosterUrl }
        plot = pages.firstNotNullOfOrNull { p -> p.plot?.takeIf { it.isNotBlank() } }
        tags = pages.firstNotNullOfOrNull { p -> p.tags?.takeIf { it.isNotEmpty() } }
        actors = pages.firstNotNullOfOrNull { p -> p.actors?.takeIf { it.isNotEmpty() } }
        score = pages.firstNotNullOfOrNull { it.score }
        duration = pages.firstNotNullOfOrNull { it.duration }
        this.year = year
    }

    private fun hint(loaded: Loaded) = "${loaded.source.name} ${loaded.response.name}"

    private suspend fun movie(url: String, title: String, year: Int?, pages: List<Loaded>): LoadResponse {
        val links = JSONArray()
        pages.forEach {
            val data = when (val r = it.response) {
                is MovieLoadResponse -> r.dataUrl
                is LiveStreamLoadResponse -> r.dataUrl
                else -> return@forEach
            }
            links.put(linkData(it.source.api, data, hint(it)))
        }
        return newMovieLoadResponse(title, url, TvType.Movie, links.toString()) {
            copyDetails(pages, year)
        }
    }

    private suspend fun show(url: String, title: String, year: Int?, pages: List<Loaded>): LoadResponse {
        val lists = pages.map { page ->
            val groups: List<Pair<String, List<Episode>>> = when (val r = page.response) {
                is TvSeriesLoadResponse -> listOf("" to r.episodes)
                is AnimeLoadResponse -> r.episodes.map { (status, list) ->
                    (if (status == DubStatus.Dubbed) "dub" else "") to list
                }
                else -> emptyList()
            }
            groups.flatMap { (dub, list) ->
                val counts = HashMap<Int, Int>()
                list.map { episode ->
                    val season = episode.season ?: 1
                    val position = (counts[season] ?: 0) + 1
                    counts[season] = position
                    val data = linkData(page.source.api, episode.data, "${hint(page)} $dub")
                    Numbered(season, episode.episode ?: position, EpisodeSource(episode, data))
                }
            }
        }
        val before = lists.sumOf { it.size }
        val merged = mergeEpisodes(lists)
        val used = merged.values.sumOf { it.size }
        if (used < before) StrictLog.add("Skipped ${before - used} episodes with unclear numbering")

        val episodes = merged.map { (number, sources) ->
            val data = JSONArray()
            sources.forEach { data.put(it.data) }
            val info = sources.map { it.episode }
            newEpisode(data.toString(), {
                season = number.first
                episode = number.second
                name = info.firstNotNullOfOrNull { it.name }
                posterUrl = info.firstNotNullOfOrNull { it.posterUrl }
                description = info.firstNotNullOfOrNull { it.description }
            }, false)
        }
        val type = if (pages.any { it.response.type == TvType.Anime }) TvType.Anime else TvType.TvSeries
        return newTvSeriesLoadResponse(title, url, type, episodes) { copyDetails(pages, year) }
    }

    // ---- sources: all providers, preferred language first ----

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = JSONArray(data).let { array -> List(array.length()) { array.getJSONObject(it) } }
        val apis = providers().associateBy { it.name }
        val wanted = store.language
        val onlyWanted = store.onlyLanguage
        val seen = Collections.synchronizedSet(HashSet<String>())
        val others = Collections.synchronizedList(ArrayList<ExtractorLink>())
        var preferred = 0
        var sent = 0
        val lock = Any()

        fun send(link: ExtractorLink) = synchronized(lock) {
            sent++
            callback(link)
        }

        coroutineScope {
            entries.map { entry ->
                async {
                    val api = apis[entry.getString("a")] ?: return@async
                    val titleHint = entry.getString("h")
                    var count = 0
                    guarded(api.name, "sources", 45_000) {
                        api.loadLinks(entry.getString("d"), isCasting, subtitleCallback) { link ->
                            if (seen.add(link.url.ifEmpty { link.name })) {
                                count++
                                val found = languagesOf(link.name, titleHint)
                                val labelled = label(link, found)
                                if (wanted in found) {
                                    synchronized(lock) { preferred++ }
                                    send(labelled)
                                } else if (wanted == OFF) send(labelled)
                                else others.add(labelled)
                            }
                        }
                    }
                    StrictLog.add("${api.name}: $count sources")
                }
            }.awaitAll()
        }

        // "Only" mode still shows everything when nothing matches the language
        val rest = synchronized(others) { others.toList() }
        if (!onlyWanted || preferred == 0) rest.forEach { send(it) }
        StrictLog.add("SOURCES: $preferred $wanted, ${rest.size} other or unknown, $sent shown")
        return sent > 0
    }

    // Only plain links are copied; special kinds (DRM, playlist) stay untouched
    @Suppress("DEPRECATION")
    private fun label(link: ExtractorLink, languages: Set<String>): ExtractorLink {
        if (languages.isEmpty() || link.javaClass != ExtractorLink::class.java) return link
        return ExtractorLink(
            source = link.source,
            name = "[${languages.joinToString("+")}] ${link.name}",
            url = link.url,
            referer = link.referer,
            quality = link.quality,
            headers = link.headers,
            extractorData = link.extractorData,
            type = link.type,
            audioTracks = link.audioTracks
        )
    }
}
