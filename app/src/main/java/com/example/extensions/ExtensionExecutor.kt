package com.example.extensions

import com.example.data.model.ExtensionApiKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class ExtensionStepResult(
    val ok: Boolean,
    val spokenMessage: String,
    val fallbackUrl: String = ""
)

/**
 * Runs real online actions for chat-built extensions (web search, YouTube API, Gemini API).
 * Never fakes answers and never logs user-provided API keys.
 */
object ExtensionExecutor {

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000

    suspend fun searchWeb(query: String): ExtensionStepResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return@withContext ExtensionStepResult(false, "Please say what you want to search for.")
        }
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val hasTelugu = clean.any { it.code in 0x0C00..0x0C7F }
        val wikiLang = if (hasTelugu) "te" else "en"

        // 1. Try Wikipedia OpenSearch API (real public search, no API key required)
        val wikiResult = runCatching {
            val url = "https://$wikiLang.wikipedia.org/w/api.php?action=opensearch&format=json&limit=3&search=$encoded"
            val raw = httpGet(url)
            val arr = JSONArray(raw)
            val titles = arr.optJSONArray(1) ?: JSONArray()
            val descs = arr.optJSONArray(2) ?: JSONArray()
            val items = mutableListOf<String>()
            for (i in 0 until titles.length().coerceAtMost(3)) {
                val title = titles.optString(i).trim()
                val desc = descs.optString(i).trim()
                if (title.isNotEmpty()) {
                    items.add(if (desc.isNotEmpty()) "$title: $desc" else title)
                }
            }
            items
        }.getOrNull()

        if (!wikiResult.isNullOrEmpty()) {
            return@withContext ExtensionStepResult(
                ok = true,
                spokenMessage = "Web results for $clean. " + wikiResult.joinToString(". ")
            )
        }

        // 2. Try DuckDuckGo Instant Answer API
        val ddgResult = runCatching {
            val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val raw = httpGet(url)
            val json = JSONObject(raw)
            val abstractText = json.optString("AbstractText").trim()
            if (abstractText.isNotEmpty()) {
                abstractText.take(360)
            } else {
                val topics = json.optJSONArray("RelatedTopics") ?: JSONArray()
                val first = (0 until topics.length()).asSequence()
                    .mapNotNull { topics.optJSONObject(it)?.optString("Text")?.trim()?.takeIf { t -> t.isNotEmpty() } }
                    .firstOrNull()
                first?.take(300).orEmpty()
            }
        }.getOrNull()

        if (!ddgResult.isNullOrBlank()) {
            return@withContext ExtensionStepResult(
                ok = true,
                spokenMessage = "Search result for $clean: $ddgResult"
            )
        }

        ExtensionStepResult(
            ok = false,
            spokenMessage = "Could not find a quick answer for $clean right now. Check your internet connection.",
            fallbackUrl = "https://duckduckgo.com/?q=$encoded"
        )
    }

    suspend fun searchYouTube(query: String, keys: ExtensionApiKeys): ExtensionStepResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return@withContext ExtensionStepResult(false, "Please say what video to search on YouTube.")
        }
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val fallbackUrl = "https://www.youtube.com/results?search_query=$encoded"
        if (!keys.hasYouTubeKey()) {
            return@withContext ExtensionStepResult(
                ok = false,
                spokenMessage = "YouTube API key is not added yet. Add your own key in My API Keys to read results inside this app. Nearest option is opening YouTube search directly.",
                fallbackUrl = fallbackUrl
            )
        }
        val encodedKey = URLEncoder.encode(keys.youtubeApiKey.trim(), "UTF-8")
        val url = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=3&q=$encoded&key=$encodedKey"
        runCatching {
            val raw = httpGet(url)
            val json = JSONObject(raw)
            val items = json.optJSONArray("items") ?: JSONArray()
            val lines = mutableListOf<String>()
            for (i in 0 until items.length().coerceAtMost(3)) {
                val snippet = items.optJSONObject(i)?.optJSONObject("snippet") ?: continue
                val title = snippet.optString("title").trim()
                val channel = snippet.optString("channelTitle").trim()
                if (title.isNotEmpty()) {
                    lines.add(if (channel.isNotEmpty()) "$title by $channel" else title)
                }
            }
            if (lines.isEmpty()) {
                ExtensionStepResult(false, "No YouTube videos found for $clean.", fallbackUrl = fallbackUrl)
            } else {
                ExtensionStepResult(true, "YouTube results for $clean: " + lines.joinToString(". "), fallbackUrl = fallbackUrl)
            }
        }.getOrElse { err ->
            val msg = err.message.orEmpty()
            val friendly = when {
                msg.contains("403") || msg.contains("400") -> "Your YouTube API key was rejected or quota ran out. Please check your key in My API Keys."
                else -> "Could not reach YouTube right now. Check your internet connection."
            }
            ExtensionStepResult(false, friendly, fallbackUrl = fallbackUrl)
        }
    }

    suspend fun askGemini(prompt: String, keys: ExtensionApiKeys): ExtensionStepResult = withContext(Dispatchers.IO) {
        val clean = prompt.trim()
        if (clean.isEmpty()) {
            return@withContext ExtensionStepResult(false, "Please say what you want to ask Gemini.")
        }
        if (!keys.hasGeminiKey()) {
            return@withContext ExtensionStepResult(
                ok = false,
                spokenMessage = "Gemini API key is not added yet. Add your own key in My API Keys, or edit this extension to use Web Search instead."
            )
        }
        val encodedKey = URLEncoder.encode(keys.geminiApiKey.trim(), "UTF-8")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$encodedKey"
        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put("text", clean)
                        )
                    )
                )
            )
        }.toString()

        runCatching {
            val raw = httpPostJson(url, bodyJson)
            val json = JSONObject(raw)
            val text = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()
            if (text.isBlank()) {
                ExtensionStepResult(false, "Gemini returned an empty reply.")
            } else {
                ExtensionStepResult(true, text.take(500))
            }
        }.getOrElse { err ->
            val msg = err.message.orEmpty()
            val friendly = when {
                msg.contains("403") || msg.contains("400") || msg.contains("401") ->
                    "Your Gemini API key was rejected. Please check it in My API Keys."
                msg.contains("429") ->
                    "Gemini rate limit reached. Please try again in a minute."
                else ->
                    "Could not reach Gemini right now. Check your internet connection."
            }
            ExtensionStepResult(false, friendly)
        }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", "MyScreenReader/1.0")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use(BufferedReader::readText) }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }
    }

    private fun httpPostJson(urlString: String, jsonBody: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", "MyScreenReader/1.0")
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(jsonBody)
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use(BufferedReader::readText) }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
