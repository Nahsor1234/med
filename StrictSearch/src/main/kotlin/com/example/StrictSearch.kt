// UNTESTED: not compiled or run.
package com.example

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

@CloudstreamPlugin
class StrictSearchPlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(StrictSearchProvider())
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

        return coroutineScope {
            others.map { api -> async { safeSearch(api, query) } }.awaitAll()
        }.flatten()
            // Whole words only: "ran" does not match "ranma"
            .filter { " ${normalize(it.name)} ".contains(" $wanted ") }
            // Exact titles first
            .sortedBy { if (normalize(it.name) == wanted) 0 else 1 }
    }

    private suspend fun safeSearch(api: MainAPI, query: String): List<SearchResponse> =
        withTimeoutOrNull(15_000) {
            try {
                // Paged search (as the app calls it) also covers providers
                // that only implement the old search(query)
                api.search(query, 1)?.items ?: emptyList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                emptyList<SearchResponse>() // one broken provider must not break all
            }
        } ?: emptyList()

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
