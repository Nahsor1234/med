// Calls the AI provider chosen in settings
package com.example

import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object Ai {
    private fun base(store: Store): String = when (store.aiProvider) {
        "Gemini" -> "https://generativelanguage.googleapis.com/v1beta"
        "OpenAI" -> "https://api.openai.com/v1"
        "Claude" -> "https://api.anthropic.com/v1"
        "OpenRouter" -> "https://openrouter.ai/api/v1"
        "Groq" -> "https://api.groq.com/openai/v1"
        else -> store.aiValue("url").trimEnd('/').also {
            require(it.startsWith("https://")) { "Set a custom address starting with https://" }
        }
    }

    /** Opens a request and checks the status. The key only goes into a header. */
    private fun open(store: Store, path: String, body: JSONObject?): HttpURLConnection {
        val key = store.aiValue("key")
        require(key.isNotBlank()) { "Add your ${store.aiProvider} API key in Blood settings" }
        BloodLog.secret(key)
        val url = base(store) + path
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = false // the key goes only to this address
        when (store.aiProvider) {
            "Gemini" -> connection.setRequestProperty("x-goog-api-key", key)
            "Claude" -> {
                connection.setRequestProperty("x-api-key", key)
                connection.setRequestProperty("anthropic-version", "2023-06-01")
            }
            else -> connection.setRequestProperty("Authorization", "Bearer $key")
        }
        val start = System.currentTimeMillis()
        if (body != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = connection.responseCode
        BloodLog.add(
            "AI HTTP $code from $url in ${System.currentTimeMillis() - start} ms, ${connection.contentType}"
        )
        if (code !in 200..299) {
            val text = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            throw IllegalStateException("HTTP $code ${text.replace(key, "***").replace(Regex("\\s+"), " ").take(500)}")
        }
        return connection
    }

    private suspend fun call(store: Store, path: String): JSONObject = withContext(Dispatchers.IO) {
        val connection = open(store, path, null)
        try {
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    /** Adds the chosen thinking level to a request. "Default" adds nothing. */
    private fun addThinking(provider: String, model: String, level: String, body: JSONObject) {
        if (level == "Default") {
            // Nemotron can spend a small default limit on thinking and never reach the answer
            if (provider !in listOf("Gemini", "Claude") && "nemotron" in model.lowercase(Locale.ROOT)) {
                body.put("max_tokens", 8192)
            }
            return
        }
        val off = level == "Off"
        val effort = level.lowercase(Locale.ROOT)
        val budget = when (level) { "Low" -> 1024; "Medium" -> 4096; "High" -> 16384; else -> 0 }
        when (provider) {
            "Gemini" -> {
                val config = JSONObject().put("includeThoughts", !off)
                if ("gemini-3" in model) config.put("thinkingLevel", if (off) "minimal" else effort)
                else config.put("thinkingBudget", budget)
                body.put("generationConfig", JSONObject().put("thinkingConfig", config))
            }
            "Claude" -> {
                if (off) body.put("thinking", JSONObject().put("type", "disabled"))
                else body.put("max_tokens", 16000)
                    .put("thinking", JSONObject().put("type", "adaptive").put("display", "summarized"))
                    .put("output_config", JSONObject().put("effort", effort))
            }
            "OpenRouter" -> body.put("reasoning", JSONObject().put("effort", if (off) "none" else effort))
            else -> if ("nemotron" in model.lowercase(Locale.ROOT)) {
                body.put("chat_template_kwargs", JSONObject().put("enable_thinking", !off))
                if (!off) body.put("reasoning_budget", budget).put("max_tokens", budget + 4096)
            } else body.put("reasoning_effort", if (off) "none" else effort)
        }
    }

    /** The model's thinking in one message, if the provider sends it. */
    private fun thoughtIn(provider: String, o: JSONObject): String {
        fun JSONObject.string(name: String) = if (isNull(name)) "" else optString(name)
        return when (provider) {
            "Gemini" -> o.optJSONArray("candidates").objects().firstOrNull()
                ?.optJSONObject("content")?.optJSONArray("parts").objects()
                .filter { it.optBoolean("thought") }.joinToString("") { it.string("text") }
            "Claude" -> o.optJSONObject("delta")?.string("thinking")
                ?: o.optJSONArray("content").objects().joinToString("") { it.string("thinking") }
            else -> {
                val choice = o.optJSONArray("choices").objects().firstOrNull()
                val message = choice?.optJSONObject("delta") ?: choice?.optJSONObject("message")
                message?.string("reasoning_content").orEmpty().ifEmpty { message?.string("reasoning").orEmpty() }
            }
        }
    }

    /** The reply text in one message, whether a stream piece or a whole answer. */
    private fun textIn(provider: String, o: JSONObject): String {
        if (o.has("error") && !o.isNull("error")) throw IllegalStateException(o.get("error").toString().take(300))
        fun JSONObject.string(name: String) = if (isNull(name)) "" else optString(name)
        return when (provider) {
            "Gemini" -> o.optJSONArray("candidates").objects().firstOrNull()
                ?.optJSONObject("content")?.optJSONArray("parts").objects()
                .filter { !it.optBoolean("thought") }.joinToString("") { it.string("text") }
            "Claude" -> o.optJSONObject("delta")?.string("text")
                ?: o.optJSONArray("content").objects().joinToString("") { it.string("text") }
            else -> {
                val choice = o.optJSONArray("choices").objects().firstOrNull()
                (choice?.optJSONObject("delta") ?: choice?.optJSONObject("message"))?.string("content").orEmpty()
            }
        }
    }

    /** Why the model stopped, for the log. */
    private fun stopIn(o: JSONObject): String? {
        val choice = o.optJSONArray("choices").objects().firstOrNull()
            ?: o.optJSONArray("candidates").objects().firstOrNull()
        return listOfNotNull(
            choice?.opt("finish_reason"), choice?.opt("finishReason"),
            o.optJSONObject("delta")?.opt("stop_reason"), o.opt("stop_reason")
        ).firstOrNull { it != JSONObject.NULL }?.toString()
    }

    /** Sends the request and passes on each piece of the reply as it arrives. */
    private suspend fun stream(
        store: Store,
        path: String,
        body: JSONObject,
        onThought: (String) -> Unit,
        onText: (String) -> Unit,
        onStop: (String) -> Unit
    ): String =
        withContext(Dispatchers.IO) {
            val connection = open(store, path, body)
            try {
                val reply = StringBuilder()
                val start = System.currentTimeMillis()
                fun take(json: String) {
                    val message = JSONObject(json)
                    stopIn(message)?.let(onStop)
                    val piece = textIn(store.aiProvider, message)
                    val thought = thoughtIn(store.aiProvider, message)
                    if (thought.isNotEmpty()) onThought(thought)
                    if (piece.isNotEmpty()) {
                        if (reply.isEmpty()) BloodLog.add("AI first text after ${System.currentTimeMillis() - start} ms")
                        reply.append(piece)
                        onText(piece)
                    }
                }
                val reader = connection.inputStream.bufferedReader()
                if (connection.contentType?.contains("event-stream") == true) {
                    reader.useLines { lines ->
                        for (line in lines) {
                            ensureActive()
                            if (!line.startsWith("data:")) continue
                            val data = line.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            if (data.isNotEmpty()) take(data)
                        }
                    }
                } else {
                    // This server ignored the streaming request
                    take(reader.use { it.readText() })
                }
                reply.toString()
            } finally {
                connection.disconnect()
            }
        }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }

    /** Model names offered by the provider right now. */
    suspend fun models(store: Store): List<String> {
        return if (store.aiProvider == "Gemini") {
            call(store, "/models?pageSize=200").optJSONArray("models").objects()
                .filter { "generateContent" in it.optJSONArray("supportedGenerationMethods").toString() }
                .map { it.getString("name").removePrefix("models/") }
        } else {
            val path = if (store.aiProvider == "Claude") "/models?limit=100" else "/models"
            call(store, path).optJSONArray("data").objects().map { it.getString("id") }
        }.sorted()
    }

    private fun message(role: String, text: String) = JSONObject().put("role", role).put("content", text)

    /** The provider's address and body for one instruction and one message. */
    private fun requestFor(store: Store, model: String, system: String, request: String): Pair<String, JSONObject> {
        val path: String
        val body: JSONObject
        when (store.aiProvider) {
            "Gemini" -> {
                fun parts(text: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
                path = "/models/$model:streamGenerateContent?alt=sse"
                body = JSONObject()
                    .put("systemInstruction", parts(system))
                    .put("contents", JSONArray().put(parts(request).put("role", "user")))
            }
            "Claude" -> {
                path = "/messages"
                body = JSONObject().put("model", model).put("max_tokens", 2000).put("system", system)
                    .put("stream", true)
                    .put("messages", JSONArray().put(message("user", request)))
            }
            else -> {
                path = "/chat/completions"
                body = JSONObject().put("model", model).put("stream", true).put(
                    "messages", JSONArray().put(message("system", system)).put(message("user", request))
                )
            }
        }
        return path to body
    }

    /** One plain question to the chosen AI. Returns its whole reply. */
    suspend fun ask(store: Store, system: String, request: String): String {
        val model = store.aiValue("model").removePrefix("models/")
        require(model.isNotBlank()) { "Choose a model in Blood AI settings" }
        val (path, body) = requestFor(store, model, system, request)
        addThinking(store.aiProvider, model, "Default", body)
        BloodLog.add("AI SENT to ${store.aiProvider}, model $model\nRequest: filter settings")
        return stream(store, path, body, onThought = {}, onText = {}, onStop = {})
    }

    suspend fun suggest(
        store: Store,
        request: String,
        use: String = SEARCH,
        extra: String = store.aiTaste,
        watched: List<String> = emptyList(),
        onThought: (String) -> Unit = {},
        onText: (String) -> Unit = {}
    ): List<Idea> {
        val model = store.aiValue("model").removePrefix("models/")
        require(model.isNotBlank()) { "Choose a model in Blood AI settings" }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val system = systemPrompt(today, store.language, extra, watched)

        val (path, body) = requestFor(store, model, system, request)
        val level = store.thinking(use)
        val plain = body.toString()
        addThinking(store.aiProvider, model, level, body)
        BloodLog.add("AI SENT to ${store.aiProvider}, model $model, thinking $level\nRequest: $request")
        BloodLog.debug { "AI instructions\n$system" }

        val started = System.currentTimeMillis()
        // Entries are created when the first text of each kind arrives
        var thoughts: BloodLog.Live? = null
        var answer: BloodLog.Live? = null
        var stopped = "not given"
        suspend fun send(content: JSONObject) = stream(store, path, content, onText = {
            (answer ?: BloodLog.live("AI REPLY\n").also { live -> answer = live }).append(it)
            onText(it)
        }, onStop = { stopped = it }, onThought = {
            (thoughts ?: BloodLog.live("AI THINKING\n").also { live -> thoughts = live }).append(it)
            onThought(it)
        })
        val reply = try {
            var text = try {
                send(body)
            } catch (e: IllegalStateException) {
                val refused = e.message?.let { it.startsWith("HTTP 400") || it.startsWith("HTTP 422") } == true
                if (!refused || body.toString() == plain) throw e
                BloodLog.add("AI skipped extra settings: the model refused them. ${e.message?.take(300)}")
                send(JSONObject(plain))
            }
            if (parseIdeas(text).isEmpty() && !isNoMatch(text)) {
                BloodLog.add("AI no titles (stop: $stopped, ${text.length} characters), trying once more")
                val again = JSONObject(plain)
                // For Nemotron the retry also turns thinking off, so the answer fits
                if (store.aiProvider !in listOf("Gemini", "Claude") && "nemotron" in model.lowercase(Locale.ROOT)) {
                    again.put("chat_template_kwargs", JSONObject().put("enable_thinking", false))
                        .put("max_tokens", 4096)
                }
                answer?.done()
                answer = null
                text = send(again)
            }
            text
        } finally {
            thoughts?.done()
            answer?.done()
        }
        BloodLog.add("AI finished: ${reply.length} characters in ${System.currentTimeMillis() - started} ms")
        return parseIdeas(reply).also {
            check(it.isNotEmpty() || isNoMatch(reply)) {
                "No titles in the reply (stop: $stopped, ${reply.length} characters): " +
                    reply.take(200).ifBlank { "empty reply" }
            }
        }
    }
}
