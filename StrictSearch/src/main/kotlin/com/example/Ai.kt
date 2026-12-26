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
        require(key.isNotBlank()) { "Add your ${store.aiProvider} API key in Strict Search settings" }
        StrictLog.secret(key)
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
        StrictLog.add(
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

    /** Sends the request and passes on each piece of the reply as it arrives. */
    private suspend fun stream(store: Store, path: String, body: JSONObject, onText: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val connection = open(store, path, body)
            try {
                val reply = StringBuilder()
                val start = System.currentTimeMillis()
                fun take(json: String) {
                    StrictLog.debug { "AI RAW $json" }
                    val piece = textIn(store.aiProvider, JSONObject(json))
                    if (piece.isNotEmpty()) {
                        if (reply.isEmpty()) StrictLog.add("AI first text after ${System.currentTimeMillis() - start} ms")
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

    suspend fun suggest(store: Store, request: String, onText: (String) -> Unit = {}): List<Idea> {
        val model = store.aiValue("model").removePrefix("models/")
        require(model.isNotBlank()) { "Choose a model in Strict Search AI settings" }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val system = systemPrompt(today, store.language, store.aiTaste)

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
        StrictLog.add("AI SENT to ${store.aiProvider}, model $model\n${body.toString(2)}")

        val started = System.currentTimeMillis()
        val live = StrictLog.live("AI REPLY\n")
        val reply = try {
            stream(store, path, body) {
                live.append(it)
                onText(it)
            }
        } finally {
            live.done()
        }
        StrictLog.add("AI finished: ${reply.length} characters in ${System.currentTimeMillis() - started} ms")
        return parseIdeas(reply).also {
            check(it.isNotEmpty()) { "No titles in the reply, try another model or wording" }
        }
    }
}
