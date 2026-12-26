package com.example

import android.content.Context
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

@CloudstreamPlugin
class StrictSearchPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(StrictSearchProvider())
        // Gear button on the extension
        openSettings = { showLogs(it) }
        StrictLog.add("Strict Search loaded")
    }
}

class StrictSearchProvider : MainAPI() {
    override var name = "Strict Search"
    override var mainUrl = "https://example.invalid" // no site of its own
    override val supportedTypes =
        setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AnimeMovie, TvType.OVA)

    override suspend fun search(query: String): List<SearchResponse>? {
        val wanted = normalize(query)
        if (wanted.isBlank()) return emptyList()

        // Copy under the list's own lock
        val others = APIHolder.allProviders.withLock {
            APIHolder.allProviders.toList()
        }.filter { it !== this }

        StrictLog.add("SEARCH '$query' (matching '$wanted') in ${others.size} providers")

        val results = coroutineScope {
            others.map { api -> async { searchAndFilter(api, query, wanted) } }.awaitAll()
        }.flatten()
            // Exact titles first
            .sortedBy { if (normalize(it.name) == wanted) 0 else 1 }

        StrictLog.add("DONE '$query': ${results.size} results shown")
        return results
    }

    private suspend fun searchAndFilter(
        api: MainAPI,
        query: String,
        wanted: String
    ): List<SearchResponse> {
        val start = System.currentTimeMillis()
        val found = safeSearch(api, query) ?: return emptyList()
        // Whole words only: "ran" does not match "ranma"
        val (kept, removed) = found.partition { " ${normalize(it.name)} ".contains(" $wanted ") }
        val examples = if (removed.isEmpty()) "" else
            ", removed e.g. " + removed.take(3).joinToString(" | ") { it.name }
        StrictLog.add(
            "${api.name}: got ${found.size}, kept ${kept.size}, " +
                "${System.currentTimeMillis() - start} ms$examples"
        )
        return kept
    }

    // null = the provider failed or was too slow (already logged)
    private suspend fun safeSearch(api: MainAPI, query: String): List<SearchResponse>? {
        var failed = false
        val found = withTimeoutOrNull(15_000) {
            try {
                // Paged search (as the app calls it) also covers providers
                // that only implement the old search(query)
                api.search(query, 1)?.items ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failed = true // one broken provider must not break all
                StrictLog.add("${api.name}: ERROR ${e.javaClass.simpleName}: ${e.message?.take(150)}")
                null
            }
        }
        if (found == null && !failed) StrictLog.add("${api.name}: TIMEOUT after 15 s")
        return found
    }

    // "Ranma ½", "Ranma½" and "Ranma 1/2" all become "ranma 12"
    private fun normalize(title: String): String {
        val flat = Normalizer.normalize(title, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(Regex("(?<=\\d)[/\u2044](?=\\d)"), "")
        return Regex("[\\p{L}\\p{M}]+|\\p{N}+")
            .findAll(flat)
            .joinToString(" ") { it.value }
    }
}
