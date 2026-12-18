package com.nexora.ai

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** App-private settings and chat history (backup is disabled in the manifest so the key never leaves the device). */
object Store {
    private var sp: SharedPreferences? = null

    fun init(context: Context) {
        if (sp == null) sp = context.applicationContext.getSharedPreferences("nexora", Context.MODE_PRIVATE)
    }

    private fun prefs(): SharedPreferences = sp ?: error("Store.init() must be called first")

    var apiKey: String
        get() = prefs().getString("api_key", "").orEmpty()
        set(value) { prefs().edit().putString("api_key", value.trim()).apply() }

    var model: String
        get() = prefs().getString("model", "").orEmpty().ifBlank { GeminiClient.DEFAULT_MODEL }
        set(value) { prefs().edit().putString("model", value.trim()).apply() }

    /** Key typed in Settings wins; otherwise the key baked in at build time (may be blank). */
    fun effectiveKey(): String = apiKey.ifBlank { BuildConfig.GEMINI_API_KEY }

    fun loadMessages(): List<ChatMessage> = try {
        val arr = JSONArray(prefs().getString("messages", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val text = o.optString("t", "")
            if (text.isBlank()) null else ChatMessage(text, o.optBoolean("u"), o.optBoolean("e"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun saveMessages(messages: List<ChatMessage>) {
        val arr = JSONArray()
        messages.filter { it.text.isNotBlank() }.takeLast(200).forEach {
            arr.put(JSONObject().put("t", it.text).put("u", it.fromUser).put("e", it.isError))
        }
        prefs().edit().putString("messages", arr.toString()).apply()
    }
}
