package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

const val OFF = "Off"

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
            if (from.isEmpty() || to.all.isNotEmpty()) continue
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

    /** Saved for each provider and model. */
    var thinking: String
        get() = aiValue("thinking_" + aiValue("model"))
            .takeIf { it in THINKING_LEVELS } ?: THINKING_LEVELS.first()
        set(value) = setAiValue("thinking_" + aiValue("model"), value)

    var aiTaste: String
        get() = settings.getString("ai_taste", "") ?: ""
        set(value) = settings.edit().putString("ai_taste", value.trim()).apply()

    fun filterValue(name: String, default: Int) = settings.getInt("filter_$name", default)
    fun setFilterValue(name: String, value: Int) = settings.edit().putInt("filter_$name", value).apply()

    private val statuses = context.getSharedPreferences("blood_status", Context.MODE_PRIVATE)
    fun status(api: String): String? = statuses.getString(api, null)
    fun setStatus(api: String, value: String) = statuses.edit().putString(api, value).apply()

    @Synchronized
    fun title(key: String): Title? {
        val json = titles.getString(key, null) ?: return null
        val o = JSONObject(json)
        val list = o.getJSONArray("s")
        return Title(
            o.getString("n"),
            if (o.has("y")) o.getInt("y") else null,
            o.optBoolean("m"),
            List(list.length()) {
                val s = list.getJSONObject(it)
                Source(s.getString("a"), s.getString("u"), s.getString("n"))
            }
        )
    }

    @Synchronized
    fun save(key: String, title: Title) {
        // Keep earlier sources, in case a provider was slow this time
        val previous = title(key)
        val old = previous?.sources ?: emptyList()
        val sources = (title.sources + old).distinctBy { it.api to it.url }.take(40)
        val list = JSONArray()
        sources.forEach { list.put(JSONObject().put("a", it.api).put("u", it.url).put("n", it.name)) }
        val o = JSONObject().put("n", title.name).put("m", if (title.sources.size < old.size) previous!!.movie else title.movie).put("s", list).put("t", System.currentTimeMillis())
        title.year?.let { o.put("y", it) }

        val edit = titles.edit().putString(key, o.toString())
        // Keep the 1000 most recently found titles
        val all = titles.all
        if (all.size > 1200) {
            all.entries.sortedBy { JSONObject(it.value as String).optLong("t") }
                .take(all.size - 1000)
                .forEach { edit.remove(it.key) }
        }
        edit.apply()
    }
}
