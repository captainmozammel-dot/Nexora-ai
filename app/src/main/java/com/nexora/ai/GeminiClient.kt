package com.nexora.ai

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection

data class ChatMessage(val text: String, val fromUser: Boolean, val isError: Boolean = false)

class GeminiException(message: String, val httpCode: Int = 0) : Exception(message)

/** Lets the UI stop a reply mid-stream (also unblocks a pending network read). */
class StreamHandle {
    @Volatile var cancelled = false
    @Volatile private var conn: HttpURLConnection? = null
    internal fun attach(c: HttpURLConnection) { conn = c }
    fun cancel() {
        cancelled = true
        try { conn?.disconnect() } catch (_: Exception) {}
    }
}

/**
 * Streaming client for the Gemini API (streamGenerateContent over SSE).
 * Pure JVM + org.json, no Android classes, so it can be unit-tested.
 * Blocking: call from a background thread / Dispatchers.IO.
 */
object GeminiClient {
    // Verified current GA Flash model (Dec 2026). gemini-2.0-flash was shut down June 1, 2026.
    const val DEFAULT_MODEL = "gemini-3.8-flash"

    @Volatile var baseUrl = "https://generativelanguage.googleapis.com"

    private const val SYSTEM_PROMPT =
        "You are Nexora, a friendly, knowledgeable AI assistant. Be clear and concise. " +
        "Replies are shown as plain text, so avoid Markdown tables and heavy formatting; " +
        "short paragraphs and simple dash lists are fine."

    fun buildBody(history: List<ChatMessage>): String {
        val usable = history.filter { !it.isError && it.text.isNotBlank() }
            .takeLast(30)
            .dropWhile { !it.fromUser }          // conversation must start with a user turn
        val contents = JSONArray()
        usable.forEach { m ->
            contents.put(
                JSONObject()
                    .put("role", if (m.fromUser) "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text)))
            )
        }
        return JSONObject()
            .put("system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            .put("contents", contents)
            // Gemini 3.x rejects/ignores temperature/top_p/top_k; only cap output length.
            .put("generationConfig", JSONObject().put("maxOutputTokens", 4096))
            .toString()
    }

    /** Text carried by one SSE event ("thought" parts are skipped). Throws on an in-stream API error. */
    fun extractText(eventJson: String): String {
        val root = try { JSONObject(eventJson) } catch (_: JSONException) { return "" }
        root.optJSONObject("error")?.let {
            throw GeminiException(it.optString("message", "Unknown AI error"), it.optInt("code", 0))
        }
        val cands = root.optJSONArray("candidates") ?: return ""
        val parts = cands.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            if (p.optBoolean("thought", false)) continue
            sb.append(p.optString("text", ""))
        }
        return sb.toString()
    }

    fun friendlyError(code: Int, body: String, model: String): String {
        val apiMsg = try { JSONObject(body).optJSONObject("error")?.optString("message").orEmpty() }
                     catch (_: JSONException) { "" }
        val base = when {
            code == 400 && apiMsg.contains("API key", ignoreCase = true) ->
                "Your API key was rejected. Open Settings and paste a valid Gemini API key."
            code == 400 -> "The request was rejected by the AI service."
            code == 401 || code == 403 ->
                "Your API key isn't allowed to use this model. Check the key in Settings."
            code == 404 -> "Model \"$model\" wasn't found. Open Settings and choose a current model (default: $DEFAULT_MODEL)."
            code == 429 -> "Rate limit or quota reached. Wait a moment and try again."
            code >= 500 -> "The AI service is temporarily unavailable. Try again shortly."
            else -> "AI service error ($code)."
        }
        return if (apiMsg.isNotBlank() && code != 429) "$base\n\nDetails: $apiMsg" else base
    }

    /**
     * Streams a reply. [onText] receives the full text so far after every chunk.
     * Returns the final text. Throws [GeminiException] for API/network problems.
     */
    fun stream(
        apiKey: String,
        model: String,
        history: List<ChatMessage>,
        handle: StreamHandle = StreamHandle(),
        onText: (String) -> Unit
    ): String {
        val modelId = model.trim().ifEmpty { DEFAULT_MODEL }
        val conn = java.net.URI("$baseUrl/v1beta/models/$modelId:streamGenerateContent?alt=sse")
            .toURL().openConnection() as HttpURLConnection
        handle.attach(conn)
        val sb = StringBuilder()
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", apiKey)   // header, not URL (keeps key out of logs)
            conn.outputStream.use { it.write(buildBody(history).toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw GeminiException(friendlyError(code, err, modelId), code)
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (!handle.cancelled) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    val chunk = extractText(payload)
                    if (chunk.isNotEmpty()) { sb.append(chunk); onText(sb.toString()) }
                }
            }
            if (sb.isEmpty() && !handle.cancelled) {
                throw GeminiException("The model returned no text. It may have been blocked by a safety filter. Try rephrasing.")
            }
            return sb.toString()
        } catch (e: IOException) {
            if (handle.cancelled) return sb.toString()       // user pressed Stop
            throw GeminiException("Couldn't reach the AI service. Check your internet connection and try again.")
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }
}
