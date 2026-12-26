// Title information from the public Cinemeta and Kitsu catalogs (no videos)
package com.example

import com.lagradost.cloudstream3.app
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

class Entry(
    val source: String,
    val type: String,
    val id: String,
    val name: String,
    val names: List<String>,
    val year: Int?,
    val poster: String?
)

class EpisodeInfo(val season: Int, val episode: Int, val name: String?, val poster: String?, val plot: String?)

class Details(
    val names: List<String>,
    val year: Int?,
    val movie: Boolean,
    val anime: Boolean,
    val poster: String?,
    val background: String?,
    val plot: String?,
    val genres: List<String>,
    val episodes: List<EpisodeInfo>,
    val seasonNames: Map<Int, List<String>> = emptyMap()
)

object Database {
    private const val CINEMETA = "https://v3-cinemeta.strem.io"
    private const val KITSU = "https://anime-kitsu.strem.fun"

    private fun base(source: String) = if (source == "kitsu") KITSU else CINEMETA

    private suspend fun json(url: String): JSONObject? = withTimeoutOrNull(7_000) {
        try {
            val start = System.currentTimeMillis()
            val text = app.get(url).text
            BloodLog.debug { "Database GET $url: ${text.length} characters in ${System.currentTimeMillis() - start} ms" }
            JSONObject(text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            BloodLog.add("Database ERROR ${e.javaClass.simpleName}: ${e.message?.take(150)}")
            null
        }
    }

    private fun JSONObject.text(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else List(length()) { optString(it) }.filter { it.isNotBlank() }

    private fun yearIn(o: JSONObject): Int? =
        Regex("(19|20)\\d\\d").find(o.text("releaseInfo") ?: o.text("year") ?: "")?.value?.toInt()

    private suspend fun catalog(source: String, type: String, path: String, query: String): List<Entry> {
        val q = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return entries(source, type, "${base(source)}/catalog/$path/search=$q.json")
    }

    /** One home page row. */
    suspend fun row(source: String, type: String, path: String): List<Entry> =
        entries(source, type, "${base(source)}/catalog/$path.json").take(40)

    private suspend fun entries(source: String, type: String, url: String): List<Entry> {
        val metas = json(url)?.optJSONArray("metas") ?: return emptyList()
        return List(metas.length()) { metas.getJSONObject(it) }.mapNotNull { m ->
            val name = m.text("name") ?: return@mapNotNull null
            Entry(
                source, m.text("type") ?: type, m.text("id") ?: return@mapNotNull null, name,
                (listOf(name) + m.optJSONArray("aliases").strings()).distinct(),
                yearIn(m), m.text("poster")
            )
        }
    }

    /** Titles that contain the query as whole words, one per title and kind. */
    suspend fun search(query: String): List<Entry> = coroutineScope {
        val wanted = " ${normalize(query)} "
        val all = listOf(
            async { catalog("cinemeta", "series", "series/top", query) },
            async { catalog("cinemeta", "movie", "movie/top", query) },
            async { catalog("kitsu", "series", "anime/kitsu-anime-airing", query) }
        ).awaitAll().flatten()
        val matching = all.filter { e -> e.names.any { " ${normalize(it)} ".contains(wanted) } }

        val kept = ArrayList<Entry>()
        for (entry in matching) {
            // Cinemeta comes first, so it wins over the same title from Kitsu
            val double = kept.any { old ->
                old.type == entry.type &&
                    old.names.any { a -> entry.names.any { normalize(a) == normalize(it) } } &&
                    (old.year == null || entry.year == null || kotlin.math.abs(old.year - entry.year) <= 1)
            }
            if (!double) kept.add(entry)
        }
        BloodLog.add("Database: ${all.size} results, ${matching.size} match, ${kept.size} titles")
        kept.sortedBy { if (" ${normalize(it.name)} " == wanted) 0 else 1 }
    }

    /** The database entry for a title the AI suggested, or null. */
    suspend fun lookup(idea: Idea): Entry? {
        val name = normalize(idea.title)
        val found = search(idea.title).filter { e -> e.names.any { normalize(it) == name } }
        val sameYear = found.filter {
            idea.year == null || it.year == null || kotlin.math.abs(it.year - idea.year) <= 1
        }
        return sameYear.firstOrNull { (it.type == "movie") == idea.movie } ?: sameYear.firstOrNull()
    }

    suspend fun details(source: String, type: String, id: String): Details? {
        val m = json("${base(source)}/meta/$type/$id.json")?.optJSONObject("meta") ?: return null
        val name = m.text("name") ?: return null
        val year = yearIn(m)
        val genres = (m.optJSONArray("genres") ?: m.optJSONArray("genre")).strings()
        val anime = source == "kitsu" ||
            ("Animation" in genres && (m.text("country") ?: "").contains("Japan"))

        // Other names (often Japanese) help to find the title on providers
        var names = (listOf(name) + m.optJSONArray("aliases").strings()).distinct()
        var seasonNames = emptyMap<Int, List<String>>()
        if (source == "cinemeta" && anime) {
            val own = names.map { normalize(it) }.toSet()
            val related = catalog("kitsu", "series", "anime/kitsu-anime-airing", name)
            val match = related.firstOrNull { e ->
                (year == null || e.year == null || kotlin.math.abs(e.year - year) <= 1) &&
                    e.names.any { normalize(it) in own }
            }
            if (match != null) names = (names + match.names).distinct()
            seasonNames = seasonAliases(names, related.map { it.names })
        }

        val videos = m.optJSONArray("videos")
        val episodes = if (videos == null) emptyList() else
            List(videos.length()) { videos.getJSONObject(it) }.mapNotNull { v ->
                val season = v.optInt("season", 1)
                val episode = v.optInt("episode", v.optInt("number", 0))
                if (season < 1 || episode < 1) null else EpisodeInfo(
                    season, episode, v.text("name") ?: v.text("title"),
                    v.text("thumbnail"), v.text("overview") ?: v.text("description")
                )
            }.distinctBy { it.season to it.episode }

        return Details(
            names, year, type == "movie", anime, m.text("poster"), m.text("background"),
            m.text("description"), genres, episodes, seasonNames
        )
    }
}
