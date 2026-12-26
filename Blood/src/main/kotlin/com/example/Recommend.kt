// AI suggestions turned into database titles, for search and for Home topics
package com.example

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** Only suggestions found in the databases are returned. Titles are looked up while the reply arrives. */
suspend fun recommend(
    store: Store, request: String, use: String, extra: String, watched: List<String> = emptyList()
): List<Entry> {
    val limit = Semaphore(5)
    var ideas: List<Idea> = emptyList()
    val entries = coroutineScope {
        val lookups = HashMap<String, Deferred<Entry?>>()
        fun lookUp(idea: Idea) = synchronized(lookups) {
            lookups.getOrPut("${idea.title.lowercase()}|${idea.year}|${idea.movie}") {
                async(Dispatchers.IO) { limit.withPermit { withTimeoutOrNull(10_000) { Database.lookup(idea) } } }
            }
        }
        val partial = StringBuilder()
        ideas = Ai.suggest(store, request, use, extra, watched) { piece ->
            partial.append(piece)
            if ('}' in piece) parseIdeas(partial.toString()).forEach { lookUp(it) }
        }
        ideas.map { lookUp(it) }.awaitAll()
    }.filterNotNull().distinctBy { "${it.source}/${it.id}" }
    val found = entries.map { normalize(it.name) }.toSet()
    val missing = ideas.map { it.title }.filter { normalize(it) !in found }
    if (missing.isNotEmpty()) BloodLog.add("AI not shown under this name: ${missing.joinToString(" | ")}")
    BloodLog.add("DONE AI: ${ideas.size} suggested, ${entries.size} found in the database")
    return entries
}

/**
 * Fills the user's Home topics. Home never waits for the AI: it shows the saved
 * titles, and new ones are fetched in the background, all topics at the same time.
 */
object HomeTopics {
    private const val MAX_AGE = 24 * 60 * 60 * 1000L
    private const val RETRY_AFTER = 10 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val limit = Semaphore(4)
    private val running = HashSet<String>()
    private val failed = HashMap<String, Long>()

    fun ready(store: Store) = store.aiValue("key").isNotBlank() && store.aiValue("model").isNotBlank()

    fun hasFailed(topic: Topic) = synchronized(this) { topic.name in failed }

    /** Fetches new titles if the saved ones are old. [done] is called with true on success. */
    fun refresh(store: Store, topic: Topic, force: Boolean = false, done: (Boolean) -> Unit = {}) {
        if (!ready(store)) return done(false)
        val saved = store.picks(topic)
        val now = System.currentTimeMillis()
        if (!force && saved != null && now - saved.time < MAX_AGE) return
        synchronized(this) {
            if (!force && now - (failed[topic.name] ?: 0) < RETRY_AFTER) return
            if (!running.add(topic.name)) return done(false)
            failed.remove(topic.name)
        }
        scope.launch {
            var ok = false
            try {
                val entries = limit.withPermit {
                    BloodLog.add("AI HOME '${topic.name}' with ${store.aiProvider}")
                    val request = if (topic.name == RECOMMENDED) "Recommend titles I would enjoy" else topic.name
                    val (extra, watched) = topicInstructions(store, topic)
                    recommend(store, request, HOME, extra, watched)
                }
                if (entries.isNotEmpty()) {
                    store.savePicks(topic, entries)
                    ok = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                BloodLog.error("AI HOME '${topic.name}'", e)
            } finally {
                synchronized(this@HomeTopics) {
                    running.remove(topic.name)
                    if (!ok) failed[topic.name] = System.currentTimeMillis()
                }
                done(ok)
            }
        }
    }
}
