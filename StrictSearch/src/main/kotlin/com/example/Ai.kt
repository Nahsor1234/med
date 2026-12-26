// Calls the AI provider chosen in settings
package com.example

import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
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

    private suspend fun call(store: Store, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val key = store.aiValue("key")
            require(key.isNotBlank()) { "Add your ${store.aiProvider} API key in Strict Search settings" }
            val connection = URL(base(store) + path).openConnection() as HttpURLConnection
            try {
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
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    // Never let the key reach the logs
                    throw IllegalStateException("HTTP $code ${text.replace(key, "***").replace(Regex("\\s+"), " ").take(250)}")
                }
                JSONObject(text)
            } finally {
                connection.disconnect()
            }
        }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { getJSONObject(it) }

    /** Model names offered by the provider right now. */
    suspend fun models(store: Store): List<String> {
        return if (store.aiProvider == "Gemini") {
            call(store, "/models?pageSize=200", null).optJSONArray("models").objects()
                .filter { "generateContent" in it.optJSONArray("supportedGenerationMethods").toString() }
                .map { it.getString("name").removePrefix("models/") }
        } else {
            val path = if (store.aiProvider == "Claude") "/models?limit=100" else "/models"
            call(store, path, null).optJSONArray("data").objects().map { it.getString("id") }
        }.sorted()
    }

    private fun message(role: String, text: String) = JSONObject().put("role", role).put("content", text)

    suspend fun suggest(store: Store, request: String): List<Idea> {
        val model = store.aiValue("model").removePrefix("models/")
        require(model.isNotBlank()) { "Choose a model in Strict Search AI settings" }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val system = systemPrompt(today, store.language, store.aiTaste)

        val reply = when (store.aiProvider) {
            "Gemini" -> {
                fun parts(text: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
                val body = JSONObject()
                    .put("systemInstruction", parts(system))
                    .put("contents", JSONArray().put(parts(request).put("role", "user")))
                call(store, "/models/$model:generateContent", body)
                    .optJSONArray("candidates").objects().firstOrNull()
                    ?.optJSONObject("content")?.optJSONArray("parts").objects()
                    .orEmpty().joinToString("") { it.optString("text") }
            }
            "Claude" -> {
                val body = JSONObject().put("model", model).put("max_tokens", 2000).put("system", system)
                    .put("messages", JSONArray().put(message("user", request)))
                call(store, "/messages", body).optJSONArray("content").objects()
                    .joinToString("") { it.optString("text") }
            }
            else -> {
                val body = JSONObject().put("model", model).put(
                    "messages", JSONArray().put(message("system", system)).put(message("user", request))
                )
                call(store, "/chat/completions", body).optJSONArray("choices").objects().firstOrNull()
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }
        }
        return parseIdeas(reply).also {
            check(it.isNotEmpty()) { "No titles in the reply, try another model or wording" }
        }
    }
}
