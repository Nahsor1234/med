package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

const val OFF = "Off"

// What an AI request is for; each has its own thinking level
const val SEARCH = "search"
const val HOME = "home"

/** A Home row the user added. [prompt] is their own instructions for the AI. */
data class Topic(val name: String, val prompt: String)

class Picks(val time: Long, val entries: List<Entry>)

data class Source(val api: String, val url: String, val name: String)
data class Title(val name: String, val year: Int?, val movie: Boolean, val sources: List<Source>)

// Last search result of a provider
const val OK = "Working"
const val FAILED = "Failed"
const val SLOW = "Too slow"

/** Settings, and which provider pages belong to each merged card. */
class Store(context: Context) {
    init {
        // Settings saved under the earlier name are copied once, including API keys
        for ((old, new) in listOf("strict" + "_search" to "blood", "strict" + "_search_status" to "blood_status")) {
            val from = context.getSharedPreferences(old, Context.MODE_PRIVATE).all
            val to = context.getSharedPreferences(new, Context.MODE_PRIVATE)
            if (from.isEmpty()) continue
            val leftover = context.getSharedPreferences(old, Context.MODE_PRIVATE)
            if (to.all.isNotEmpty()) {
                leftover.edit().clear().apply()
                continue
            }
            val edit = to.edit()
            from.forEach { (key, value) ->
                when (value) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            edit.apply()
            leftover.edit().clear().apply()
        }
    }

    private val settings = context.getSharedPreferences("blood", Context.MODE_PRIVATE)
    private val titles = context.getSharedPreferences("blood_titles", Context.MODE_PRIVATE)

    var language: String
        get() = settings.getString("language", "Hindi") ?: "Hindi"
        set(value) = settings.edit().putString("language", value).apply()

    var onlyLanguage: Boolean
        get() = settings.getBoolean("only_language", true)
        set(value) = settings.edit().putBoolean("only_language", value).apply()

    var disabled: Set<String>
        get() = settings.getStringSet("disabled", null)?.toSet() ?: emptySet()
        set(value) = settings.edit().putStringSet("disabled", value).apply()

    /** Numbered providers, first to start first. */
    var order: List<String>
        get() = runCatching {
            val a = JSONArray(settings.getString("order", "[]"))
            List(a.length()) { a.getString(it) }
        }.getOrDefault(emptyList())
        set(value) = settings.edit().putString("order", JSONArray(value).toString()).apply()

    /** Seconds before search shows what it has. */
    var waitSeconds: Int
        get() = settings.getInt("wait_seconds", 5)
        set(value) = settings.edit().putInt("wait_seconds", value).apply()

    /** Providers searched at the same time when playing. */
    var concurrency: Int
        get() = settings.getInt("concurrency", 10)
        set(value) = settings.edit().putInt("concurrency", value).apply()

    // Keys stay in this app's private storage on the phone
    var aiProvider: String
        get() = settings.getString("ai_provider", AI_PROVIDERS.first()) ?: AI_PROVIDERS.first()
        set(value) = settings.edit().putString("ai_provider", value).apply()

    fun aiValue(name: String): String = settings.getString("ai_${name}_$aiProvider", "") ?: ""
    fun setAiValue(name: String, value: String) =
        settings.edit().putString("ai_${name}_$aiProvider", value.trim()).apply()

    var verbose: Boolean
        get() = settings.getBoolean("verbose", false)
        set(value) = settings.edit().putBoolean("verbose", value).apply()

    /** Saved for each use, provider and model. Search keeps the key used before version 10. */
    private fun thinkingKey(use: String) =
        (if (use == SEARCH) "thinking_" else "thinking_${use}_") + aiValue("model")

    fun thinking(use: String): String =
        aiValue(thinkingKey(use)).takeIf { it in THINKING_LEVELS } ?: THINKING_LEVELS.first()

    fun setThinking(use: String, value: String) = setAiValue(thinkingKey(use), value)

    var aiTaste: String
        get() = settings.getString("ai_taste", "") ?: ""
        set(value) = settings.edit().putString("ai_taste", value.trim()).apply()

    // ---- source filters ----

    /** Lowest quality shown, 0 = any. Links of unknown quality are always shown. */
    var minQuality: Int
        get() = settings.getInt("min_quality", 0)
        set(value) = settings.edit().putInt("min_quality", value).apply()

    var hideCam: Boolean
        get() = settings.getBoolean("hide_cam", false)
        set(value) = settings.edit().putBoolean("hide_cam", value).apply()

    var hideTorrents: Boolean
        get() = settings.getBoolean("hide_torrents", false)
        set(value) = settings.edit().putBoolean("hide_torrents", value).apply()

    var perProvider: Int
        get() = settings.getInt("per_provider", 15)
        set(value) = settings.edit().putInt("per_provider", value).apply()

    var pinTop: Boolean
        get() = settings.getBoolean("pin_top", true)
        set(value) = settings.edit().putBoolean("pin_top", value).apply()

    // ---- Home topics ----

    var topics: List<Topic>
        get() = runCatching {
            val a = JSONArray(settings.getString("topics", "[]"))
            a.objects().map { Topic(it.getString("n"), it.optString("p")) }
        }.getOrDefault(emptyList())
        set(value) {
            val a = JSONArray()
            value.forEach { a.put(JSONObject().put("n", it.name).put("p", it.prompt)) }
            settings.edit().putString("topics", a.toString()).apply()
        }

    private val home = context.getSharedPreferences("blood_home", Context.MODE_PRIVATE)

    /** Saved titles of a topic, unless its instructions changed since. */
    fun picks(topic: Topic): Picks? = runCatching {
        val o = JSONObject(home.getString(topic.name, null)!!)
        require(o.getString("p") == topic.prompt)
        val a = o.getJSONArray("e")
        Picks(o.getLong("t"), a.objects().map { e ->
            val name = e.getString("n")
            Entry(
                e.getString("s"), e.getString("k"), e.getString("i"), name, listOf(name),
                if (e.has("y")) e.getInt("y") else null,
                if (e.has("u")) e.getString("u") else null
            )
        })
    }.getOrNull()

    fun savePicks(topic: Topic, entries: List<Entry>) {
        val a = JSONArray()
        entries.forEach {
            a.put(JSONObject().put("s", it.source).put("k", it.type).put("i", it.id).put("n", it.name)
                .put("y", it.year).put("u", it.poster))
        }
        val o = JSONObject().put("p", topic.prompt).put("t", System.currentTimeMillis()).put("e", a)
        home.edit().putString(topic.name, o.toString()).apply()
    }

    fun removePicks(name: String) = home.edit().remove(name).apply()

    // ---- video filters ----

    /** The filter in use. Settings from version 10 or older are converted on first read. */
    var look: Look
        get() {
            val saved = settings.getString("look", null)
                ?: return oldLook(
                    settings.getInt("filter_preset", 0), settings.getInt("filter_brightness", 0),
                    settings.getInt("filter_contrast", 100), settings.getInt("filter_saturation", 100)
                )
            return runCatching { own(lookFrom(JSONObject(saved))) }.getOrDefault(PRESETS.first())
        }
        set(value) = settings.edit().putString("look", value.json().toString()).apply()

    var savedLooks: List<Look>
        get() = runCatching {
            val a = JSONArray(settings.getString("saved_looks", "[]"))
            a.objects().map { own(lookFrom(it)) }
        }.getOrDefault(emptyList())
        set(value) {
            val a = JSONArray()
            value.forEach { a.put(it.json()) }
            settings.edit().putString("saved_looks", a.toString()).apply()
        }

    /** A saved filter must not be taken for a built-in one of the same name. */
    private fun own(look: Look): Look {
        val preset = PRESETS.firstOrNull { it.name.equals(look.name, true) }
        return if (preset == null || preset == look) look else look.copy(name = "${look.name} (mine)")
    }

    private fun own(look: SoundLook): SoundLook {
        val preset = SOUND_PRESETS.firstOrNull { it.name.equals(look.name, true) }
        return if (preset == null || preset == look) look else look.copy(name = "${look.name} (mine)")
    }

    // ---- deleted built-in presets (string sets, so backups include them) ----

    var hiddenLooks: Set<String>
        get() = settings.getStringSet("hidden_looks", null).orEmpty().toSet()
        set(value) = settings.edit().putStringSet("hidden_looks", value).apply()

    var hiddenSounds: Set<String>
        get() = settings.getStringSet("hidden_sounds", null).orEmpty().toSet()
        set(value) = settings.edit().putStringSet("hidden_sounds", value).apply()

    val presets: List<Look> get() = shownPresets(PRESETS, hiddenLooks) { it.name }
    val soundPresets: List<SoundLook> get() = shownPresets(SOUND_PRESETS, hiddenSounds) { it.name }

    // ---- sound filters ----

    var soundLook: SoundLook
        get() = runCatching {
            val saved = soundFrom(JSONObject(settings.getString("sound", "").orEmpty()))
            // A built-in sound follows the app's newest values, unless the user owns that name
            val mine = JSONArray(settings.getString("saved_sounds", "[]"))
            val owned = (0 until mine.length()).any { mine.getJSONObject(it).optString("name") == saved.name }
            SOUND_PRESETS.firstOrNull { it.name == saved.name && !owned } ?: own(saved)
        }.getOrDefault(SOUND_PRESETS.first())
        set(value) = settings.edit().putString("sound", value.json().toString()).apply()

    var savedSounds: List<SoundLook>
        get() = runCatching {
            val a = JSONArray(settings.getString("saved_sounds", "[]"))
            List(a.length()) { own(soundFrom(a.getJSONObject(it))) }
        }.getOrDefault(emptyList())
        set(value) {
            val a = JSONArray()
            value.forEach { a.put(it.json()) }
            settings.edit().putString("saved_sounds", a.toString()).apply()
        }

    // ---- Home rows ----

    /** Row keys in Home order. Every AI topic is always included. */
    var rows: List<String>
        get() {
            val own = topics.map { topicKey(it.name) }
            val text = settings.getString("rows", null)
                ?: return DEFAULT_TOP + own + DEFAULT_GENRES
            val list = runCatching {
                val a = JSONArray(text)
                List(a.length()) { a.getString(it) }
            }.getOrDefault(DEFAULT_TOP + DEFAULT_GENRES)
            return (list.filter { it in BUILT_IN_ROWS || it in own } + own.filter { it !in list }).distinct()
        }
        set(value) = settings.edit().putString("rows", JSONArray(value).toString()).apply()

    /** Off unless the user turns it on: watched titles go to their AI provider. */
    var sendHistory: Boolean
        get() = settings.getBoolean("send_history", false)
        set(value) = settings.edit().putBoolean("send_history", value).apply()

    private val statuses = context.getSharedPreferences("blood_status", Context.MODE_PRIVATE)
    fun status(api: String): String? = statuses.getString(api, null)
    fun setStatus(api: String, value: String) = statuses.edit().putString(api, value).apply()

    @Synchronized
    fun title(key: String): Title? = titles.getString(key, null)?.let { readTitle(it) }

    private fun readTitle(json: String): Title {
        val o = JSONObject(json)
        return Title(
            o.getString("n"),
            if (o.has("y")) o.getInt("y") else null,
            o.optBoolean("m"),
            o.getJSONArray("s").objects().map { Source(it.getString("a"), it.getString("u"), it.getString("n")) }
        )
    }

    /** Saves the cards of one search in a single write. */
    @Synchronized
    fun saveAll(found: List<Pair<String, Title>>) {
        if (found.isEmpty()) return
        val changed = HashMap<String, String>()
        for ((key, title) in found) {
            // Keep earlier sources, in case a provider was slow this time
            val previous = (changed[key] ?: titles.getString(key, null))?.let { readTitle(it) }
            val old = previous?.sources ?: emptyList()
            val sources = (title.sources + old).distinctBy { it.api to it.url }.take(40)
            val list = JSONArray()
            sources.forEach { list.put(JSONObject().put("a", it.api).put("u", it.url).put("n", it.name)) }
            val o = JSONObject().put("n", title.name).put("m", if (title.sources.size < old.size) previous!!.movie else title.movie).put("s", list).put("t", System.currentTimeMillis())
            title.year?.let { o.put("y", it) }
            changed[key] = o.toString()
        }

        val edit = titles.edit()
        changed.forEach { (key, value) -> edit.putString(key, value) }
        // Keep the 1000 most recently found titles
        val all = HashMap<String, Any?>(titles.all)
        all.putAll(changed)
        if (all.size > 1200) {
            all.entries.sortedBy { JSONObject(it.value as String).optLong("t") }
                .take(all.size - 1000)
                .forEach { edit.remove(it.key) }
        }
        edit.apply()
    }
}
