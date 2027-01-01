package com.example

import android.content.Context
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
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
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

@CloudstreamPlugin
class BloodPlugin : Plugin() {
    override fun load(context: Context) {
        BloodLog.init(context.applicationContext)
        val store = Store(context.applicationContext)
        BloodLog.verbose = store.verbose
        VideoFilter.start(context, store)
        removeOldName(context.applicationContext)
        pinBlood(store.pinTop)
        registerMainAPI(BloodProvider(store))
        // Gear button on the extension
        openSettings = { showMenu(it, store) }
        BloodLog.add("Blood $VERSION loaded")
    }

    override fun beforeUnload() {
        VideoFilter.stop()
    }
}

// Name used before version 9. An old install can leave it in the app's saved lists.
const val OLD_NAME = "Strict Search"

private fun removeOldName(context: Context) {
    try {
        val selected = DataStoreHelper.searchPreferenceProviders
        if (OLD_NAME in selected) DataStoreHelper.searchPreferenceProviders = selected - OLD_NAME
        val pinned = DataStoreHelper.pinnedProviders
        if (OLD_NAME in pinned) DataStoreHelper.pinnedProviders = pinned.filter { it != OLD_NAME }.toTypedArray()
        val prefs = context.getSharedPreferences("blood", Context.MODE_PRIVATE)
        prefs.getStringSet("previous_providers", null)?.takeIf { OLD_NAME in it }?.let {
            prefs.edit().putStringSet("previous_providers", it - OLD_NAME).apply()
        }
    } catch (e: Throwable) {
        BloodLog.add("Cannot remove the old name: ${e.javaClass.simpleName}")
    }
}

/** Grouped search results show pinned providers first; the last pinned one is on top. */
fun pinBlood(on: Boolean) {
    try {
        val pinned = DataStoreHelper.pinnedProviders.toList()
        val wanted = pinned.filter { it != "Blood" } + if (on) listOf("Blood") else emptyList()
        if (wanted != pinned) DataStoreHelper.pinnedProviders = wanted.toTypedArray()
    } catch (e: Throwable) {
        BloodLog.add("Cannot pin Blood: ${e.javaClass.simpleName}")
    }
}

private val MOVIE_TYPES = setOf(TvType.Movie, TvType.AnimeMovie, TvType.Documentary)
private val MERGED_TYPES = MOVIE_TYPES +
    setOf(null, TvType.TvSeries, TvType.Anime, TvType.OVA, TvType.Cartoon, TvType.AsianDrama)

private class Found(val api: String, val result: SearchResponse, val clean: CleanTitle, val year: Int?)
private class Loaded(val source: Source, val response: LoadResponse)
private class EpisodeSource(val episode: Episode, val data: JSONObject)

private fun linkData(api: String, data: String, hint: String) =
    JSONObject().put("a", api).put("d", data).put("h", hint)

class BloodProvider(private val store: Store) : MainAPI() {
    override var name = "Blood"
    override var mainUrl = "https://blood.invalid" // no site of its own
    override val supportedTypes =
        setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override val hasMainPage = true
    // Read each time, so new topics appear without a restart
    override val mainPage
        get() = mainPageOf(
            *store.rows.map { it to (BUILT_IN_ROWS[it] ?: it.removePrefix("ai|")) }.toTypedArray()
        )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.startsWith("ai|")) return topicRow(request.name, request.data.removePrefix("ai|"))
        val (source, type, path) = request.data.split("|", limit = 3)
        val cards = Database.row(source, type, path).map { databaseCard(it) }
        BloodLog.add("HOME ${request.name}: ${cards.size} titles")
        return newHomePageResponse(request.name, cards, false)
    }

    /** Never waits for the AI: saved titles now, new ones in the background. */
    private fun topicRow(row: String, name: String): HomePageResponse {
        val topic = store.topics.firstOrNull { it.name == name }
            ?: return newHomePageResponse(row, emptyList<SearchResponse>(), false)
        val cards = store.picks(topic)?.entries?.map { databaseCard(it) }.orEmpty()
        HomeTopics.refresh(store, topic)
        BloodLog.add("HOME $row: ${cards.size} saved titles")
        if (cards.isNotEmpty()) return newHomePageResponse(row, cards, false)
        val text = when {
            !HomeTopics.ready(store) -> "Set up AI search first"
            HomeTopics.hasFailed(topic) -> "No AI picks, see Blood logs"
            else -> "Loading AI picks\u2026"
        }
        val card = newMovieSearchResponse(text, "$mainUrl/wait/${name.hashCode()}", TvType.Movie) {}
        return newHomePageResponse(row, listOf(card), false)
    }

    private fun providers(): List<MainAPI> {
        // Copy under the list's own lock
        val all = APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
        val off = store.disabled
        return all.filter { it !== this && it.name != OLD_NAME && it.name !in off }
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
                BloodLog.error("$api: $step", e)
                null
            }
        }
        if (value == null && !finished) BloodLog.add("$api: $step TIMEOUT after ${ms / 1000} s")
        return value
    }

    // ---- search: one card per title ----

    // Outlives search(), so slow providers can still add their sources
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Provider searches of the latest query; a new query stops the older ones
    private var latestQuery = ""
    private var searches = SupervisorJob()

    @Synchronized
    private fun searchGroup(query: String): Job {
        if (query != latestQuery) {
            latestQuery = query
            searches.cancel()
            searches = SupervisorJob()
        }
        return searches
    }

    override suspend fun search(query: String): List<SearchResponse>? = SearchHint.during { results(query) }

    private suspend fun results(query: String): List<SearchResponse>? {
        val group = searchGroup(query)
        if (query.trim().startsWith("ai:", ignoreCase = true)) {
            return aiSearch(query.trim().substring(3).trim())
        }
        val wanted = normalize(query)
        if (wanted.isBlank()) return emptyList()

        val entries = withTimeoutOrNull(8_000) { Database.search(query) }.orEmpty()
        if (entries.isNotEmpty()) {
            BloodLog.add("DONE '$query': ${entries.size} titles from the database")
            return entries.map { databaseCard(it) }
        }
        BloodLog.add("Nothing in the database for '$query', asking providers")
        val others = providers()
        val wait = store.waitSeconds
        BloodLog.add("SEARCH '$query' in ${others.size} providers, waiting $wait s")

        val lock = Any()
        val early = ArrayList<Found>()
        var closed = false
        val jobs = others.map { api ->
            background.launch(group) {
                val found = searchOne(api, query, wanted)
                val late = synchronized(lock) {
                    if (!closed) early.addAll(found)
                    closed
                }
                if (late && found.isNotEmpty()) {
                    cardsOf(found)
                    BloodLog.add("${api.name}: added late, open the title to use its sources")
                }
            }
        }
        withTimeoutOrNull(wait * 1000L) { jobs.joinAll() }
        // Nothing yet: keep waiting for the first match
        while (synchronized(lock) { early.isEmpty() } && jobs.any { it.isActive }) delay(200)
        val found = synchronized(lock) {
            closed = true
            early.toList()
        }

        val results = cardsOf(found)
            .sortedBy { if (normalize(cleanTitle(it.name).title) == wanted) 0 else 1 }
        val pending = jobs.count { it.isActive }
        BloodLog.add("DONE '$query': ${found.size} matches as ${results.size} cards, $pending still searching")
        return results
    }

    /** The AI suggests titles; only those found in the databases are shown. */
    private suspend fun aiSearch(request: String): List<SearchResponse> {
        if (request.isBlank()) return emptyList()
        BloodLog.add("AI SEARCH '$request' with ${store.aiProvider}")
        return try {
            recommend(store, request, SEARCH, store.aiTaste).map { databaseCard(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            BloodLog.error("AI", e)
            throw ErrorLoadingException("AI: ${e.message?.take(150)}")
        }
    }

    private fun databaseCard(entry: Entry): SearchResponse {
        val url = "$mainUrl/db/${entry.source}/${entry.type}/${entry.id}"
        return if (entry.type == "movie") newMovieSearchResponse(entry.name, url, TvType.Movie) {
            posterUrl = entry.poster
            year = entry.year
        } else newTvSeriesSearchResponse(entry.name, url, TvType.TvSeries) {
            posterUrl = entry.poster
            year = entry.year
        }
    }

    private suspend fun loadFromDatabase(url: String): LoadResponse {
        val parts = url.removePrefix("$mainUrl/db/").split("/", limit = 3)
        val info = Database.details(parts[0], parts[1], parts[2])
            ?: throw ErrorLoadingException("Could not read the title database, try again")
        fun data(season: Int, episode: Int) = JSONObject()
            .put("t", JSONArray(info.names))
            .put("a", JSONArray(info.seasonNames[season].orEmpty()))
            .put("y", info.year ?: 0)
            .put("m", info.movie)
            .put("s", season)
            .put("e", episode)
            .toString()

        fun LoadResponse.details() {
            posterUrl = info.poster
            backgroundPosterUrl = info.background
            plot = info.plot
            tags = info.genres
            year = info.year
        }

        BloodLog.add("OPEN '${info.names.first()}': ${info.episodes.size} episodes, names: ${info.names.joinToString(" | ")}")
        return if (info.movie) newMovieLoadResponse(info.names.first(), url, TvType.Movie, data(0, 0)) {
            details()
        } else newTvSeriesLoadResponse(
            info.names.first(), url, if (info.anime) TvType.Anime else TvType.TvSeries,
            info.episodes.map { e ->
                newEpisode(data(e.season, e.episode), {
                    season = e.season
                    episode = e.episode
                    name = e.name
                    posterUrl = e.poster
                    description = e.plot
                }, false)
            }
        ) { details() }
    }

    /** Groups results by title and remembers the provider pages of each card. */
    private fun cardsOf(found: List<Found>): List<SearchResponse> {
        // Live, torrent and similar results are not merged
        val (mergeable, rest) = found.partition { it.result.type in MERGED_TYPES }
        val pages = ArrayList<Pair<String, Title>>()
        val cards = mergeable
            .groupBy { normalize(it.clean.title) }
            .flatMap { (title, group) ->
                // Different years are different titles (remakes)
                val years = group.mapNotNull { it.year }.distinct()
                if (years.size < 2) listOf(card(title, group, years.firstOrNull(), pages))
                else group.groupBy { it.year }.map { (year, same) ->
                    card("$title ${year ?: ""}".trim(), same, year, pages)
                }
            }
        store.saveAll(pages)
        return cards + rest.map { it.result }
    }

    private suspend fun searchOne(api: MainAPI, query: String, wanted: String): List<Found> {
        val start = System.currentTimeMillis()
        // Paged search (as the app calls it) also covers providers with only the old one
        val all = guarded(api.name, "search", 15_000) { api.search(query, 1)?.items ?: emptyList() }
        val time = System.currentTimeMillis() - start
        if (all == null) {
            store.setStatus(api.name, if (time >= 15_000) SLOW else FAILED)
            return emptyList()
        }
        // Whole words only: "ran" does not match "ranma"
        val (kept, removed) = all.partition { " ${normalize(it.name)} ".contains(" $wanted ") }
        val examples = if (removed.isEmpty()) "" else
            ", removed e.g. " + removed.take(3).joinToString(" | ") { it.name }
        BloodLog.add("SEARCH ${api.name}: got ${all.size}, kept ${kept.size}, $time ms$examples")
        BloodLog.debug { "SEARCH ${api.name} all titles: ${all.joinToString(" | ") { it.name }}" }
        store.setStatus(api.name, "$OK, ${time / 1000}.${time % 1000 / 100} s")
        return kept.map {
            val clean = cleanTitle(it.name)
            Found(api.name, it, clean, yearOf(it) ?: clean.year)
        }
    }

    private fun yearOf(result: SearchResponse): Int? = when (result) {
        is com.lagradost.cloudstream3.MovieSearchResponse -> result.year
        is com.lagradost.cloudstream3.TvSeriesSearchResponse -> result.year
        is com.lagradost.cloudstream3.AnimeSearchResponse -> result.year
        else -> null
    }

    private fun card(
        key: String, group: List<Found>, year: Int?, pages: MutableList<Pair<String, Title>>
    ): SearchResponse {
        // Stable per title, so watch progress stays with the card
        val url = "$mainUrl/title/${key.replace(' ', '-')}"
        val title = group.map { it.clean.title }.minByOrNull { it.length }!!
        val poster = group.firstOrNull { !it.result.posterUrl.isNullOrBlank() }?.result
        // Providers often mislabel the type, so the majority decides
        val movie = group.count { it.result.type in MOVIE_TYPES } * 2 > group.size
        pages.add(url to Title(title, year, movie, group.map { Source(it.api, it.result.url, it.result.name) }))

        return if (movie) newMovieSearchResponse(title, url, TvType.Movie) {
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
        if (url.startsWith("$mainUrl/wait/")) throw ErrorLoadingException("Not ready yet, open Home again in a moment")
        if (url.startsWith("$mainUrl/db/")) return loadFromDatabase(url)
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
        wrong.forEach { BloodLog.add("${it.source.api}: skipped, year ${it.response.year} is not $year") }

        val movies = same.filter { it.response is MovieLoadResponse || it.response is LiveStreamLoadResponse }
        val series = same.filter { it.response is TvSeriesLoadResponse || it.response is AnimeLoadResponse }
        BloodLog.add("OPEN '${title.name}': ${movies.size} movie pages, ${series.size} series pages")

        return when {
            movies.isNotEmpty() && (title.movie || series.isEmpty()) -> movie(url, title.name, year, movies)
            series.isNotEmpty() -> show(url, title.name, year, series)
            else -> throw ErrorLoadingException("No provider could open this, see Blood logs")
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
            episodeGroups(page.response).flatMap { (dub, list) ->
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
        if (used < before) BloodLog.add("Skipped ${before - used} episodes with unclear numbering")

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

    private val finder = Finder({ api, step, ms, block -> guarded(api, step, ms, block) }) { api, answered, time ->
        store.setStatus(
            api, when {
                answered -> "$OK, ${time / 1000}.${time % 1000 / 100} s"
                time >= 10_000 -> SLOW
                else -> FAILED
            }
        )
    }

    /** The same for every episode of a title. */
    private fun showKey(data: String): String = runCatching {
        if (data.startsWith("{")) Wanted.parse(data).let { normalize(it.names.first()) + it.year }
        else normalize(cleanTitle(JSONArray(data).getJSONObject(0).getString("h")).title)
    }.getOrDefault(data)

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val show = showKey(data)
        val previous = SameSource.wanted(show)
        val matched = java.util.concurrent.atomic.AtomicBoolean(false)
        val active = providers()
        val collector = Collector(store.language, store.onlyLanguage, callback, store.perProvider)
        // Numbered providers go first, then working ones
        val numbered = store.order
        val working = active.map { it.name }.filter { store.status(it)?.startsWith(OK) == true }.toSet()
        val ordered = startOrder(active, numbered, { it.name in working }) { it.name }
        val limit = Semaphore(store.concurrency)
        val started = System.currentTimeMillis()
        BloodLog.add(
            "PLAY ${if (data.startsWith("{")) data else "from provider cards"}\n" +
                "${ordered.size} providers, ${store.concurrency} at once, language ${store.language}"
        )

        // Stay within the app's two minute limit
        withTimeoutOrNull(100_000) {
            coroutineScope {
                val release = launch {
                    delay(8_000)
                    collector.releaseIfNothingPreferred()
                }
                // A place is taken before starting, so providers start in this order
                suspend fun queued(block: suspend () -> Unit): Job {
                    limit.acquire()
                    return launch {
                        try { block() } finally { limit.release() }
                    }
                }
                val jobs = if (data.startsWith("{")) {
                    val wanted = Wanted.parse(data)
                    ordered.map { api ->
                        queued {
                            // Two link loads at a time, so a site is not flooded
                            val two = Semaphore(2)
                            coroutineScope {
                                finder.find(api, wanted).forEach {
                                    launch {
                                        two.withPermit {
                                            loadFrom(api, it.data, it.hint, isCasting, subtitleCallback, collector, show, previous, matched)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Cards made from provider results already hold the pages
                    val apis = active.associateBy { it.name }
                    val entries = JSONArray(data).objects()
                        .mapNotNull { entry -> apis[entry.getString("a")]?.let { it to entry } }
                    startOrder(entries, numbered, { it.first.name in working }) { it.first.name }.map { (api, entry) ->
                        queued {
                            loadFrom(api, entry.getString("d"), entry.getString("h"), isCasting, subtitleCallback, collector, show, previous, matched)
                        }
                    }
                }
                jobs.joinAll()
                release.cancel()
            }
        }
        collector.finish()
        BloodLog.add("SOURCES took ${(System.currentTimeMillis() - started) / 1000} s")
        return collector.sent > 0
    }

    private suspend fun loadFrom(
        api: MainAPI,
        data: String,
        titleHint: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        collector: Collector<ExtractorLink>,
        show: String,
        previous: SourceId?,
        matched: java.util.concurrent.atomic.AtomicBoolean
    ) {
        var count = 0
        var hidden = 0
        val started = System.currentTimeMillis()
        guarded(api.name, "sources", 40_000) {
            api.loadLinks(data, isCasting, subtitleCallback) { link ->
                count++
                val found = languagesOf(link.name, titleHint)
                if (count <= 15) {
                    // Only the server name, full links can carry tokens
                    val host = runCatching { java.net.URI(link.url).host }.getOrNull()
                    BloodLog.add(
                        "LINK ${api.name}: ${link.name} | quality ${link.quality} | " +
                            "${found.joinToString("+").ifEmpty { "no language" }} | $host"
                    )
                }
                BloodLog.debug {
                    "LINK detail ${api.name}: ${link.name} | type ${link.type} | headers ${link.headers.keys.joinToString()}"
                }
                val torrent = link.type == ExtractorLinkType.MAGNET || link.type == ExtractorLinkType.TORRENT
                if (isHidden(link.name, link.quality, torrent, store.minQuality, store.hideCam, store.hideTorrents)) {
                    hidden++
                } else {
                    val id = SameSource.id(api.name, link, found)
                    SameSource.offer(link.url, show, id)
                    val same = id == previous && link.javaClass == ExtractorLink::class.java &&
                        SameSource.canRename(link) && matched.compareAndSet(false, true) && SameSource.prioritise()
                    if (same) BloodLog.add("PLAY same source as last episode: ${api.name} ${link.source}")
                    collector.add(
                        api.name, link.url.ifEmpty { link.name },
                        label(link, api.name, found, if (same) SAME_SOURCE else link.source), found, same
                    )
                }
            }
        }
        BloodLog.add("${api.name}: sources $count, $hidden hidden by filters, in ${System.currentTimeMillis() - started} ms")
    }

    // Only plain links are renamed; special kinds (DRM, playlist) stay untouched
    @Suppress("DEPRECATION")
    private fun label(link: ExtractorLink, provider: String, languages: Set<String>, source: String): ExtractorLink {
        if (link.javaClass != ExtractorLink::class.java) return link
        return ExtractorLink(
            source = source,
            name = sourceLabel(provider, link.name, link.quality, languages),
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
