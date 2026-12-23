package com.ayla.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// Shared Gemini client for chat + wake-word paths.
//
// Fixes for "No reply from Gemini" with a valid-looking key:
//  - Key goes in the x-goog-api-key header (required/recommended for the
//    newer AQ. auth keys), not the ?key= URL parameter.
//  - Current model gemini-3.8-flash (per Google 404 guidance Dec 23,
//    2026: gemini-2.0-flash no longer available), falling back to
//    gemini-2.5-flash only if the model is not found (404).
//  - HTTP errors are surfaced with code + Google's message instead of
//    being swallowed into one generic line, so the real problem
//    (invalid key, quota, model, no internet) is visible.
// The key itself is never logged or included in any message.
object Gemini {
    private val models = listOf("gemini-3.8-flash", "gemini-2.5-flash")

    fun cleanKey(raw: String): String = raw.filter { !it.isWhitespace() }

    fun ask(ctx: Context, rawKey: String, prompt: String): String {
        val key = cleanKey(rawKey)
        if (key.isEmpty()) return Lang.pick(ctx,
            "sir, Gemini key সেভ করা নেই। Settings-এ key বসাও।",
            "Sir, no Gemini key is saved. Add your key in Settings.")
        var lastError = ""
        for ((index, model) in models.withIndex()) {
            try {
                val result = request(ctx, key, model, prompt)
                if (result != null) return result
            } catch (e: HttpError) {
                // Only a missing model is worth retrying on the fallback.
                if (e.code == 404 && index < models.lastIndex) {
                    lastError = e.message ?: ""
                    continue
                }
                return errorLine(ctx, e.code, sanitize(e.message ?: "", key))
            } catch (e: IOException) {
                return Lang.pick(ctx,
                    "sir, ইন্টারনেটে Gemini-তে পৌঁছাতে পারিনি। নেট চালু আছে কিনা দেখো।",
                    "Sir, I could not reach Gemini. Please check your internet connection.")
            } catch (e: Exception) {
                return Lang.pick(ctx,
                    "sir, Gemini উত্তর বুঝতে পারিনি। আবার চেষ্টা করো।",
                    "Sir, I could not understand the Gemini reply. Please try again.")
            }
        }
        return errorLine(ctx, 404, sanitize(lastError, key))
    }

    private class HttpError(val code: Int, message: String) : Exception(message)

    private fun sanitize(text: String, key: String): String {
        val clean = text.replace(key, "***").trim()
        if (clean.length <= 160) return clean
        val cut = clean.take(160)
        val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(" "))
        return (if (end > 60) cut.take(end + 1) else cut).trim() + "…"
    }

    private fun errorLine(ctx: Context, code: Int, detail: String): String {
        val hint = when (code) {
            400 -> Lang.pick(ctx,
                "key ঠিক নেই মনে হচ্ছে — নতুন key বানিয়ে Settings-এ বসাও sir।",
                "the key looks invalid — create a fresh key and save it in Settings, sir.")
            401, 403 -> Lang.pick(ctx,
                "key-র অনুমতি নেই — AI Studio-তে নতুন key বানাও sir।",
                "the key has no permission — create a fresh key in AI Studio, sir.")
            404 -> Lang.pick(ctx, "model পাওয়া যায়নি sir।", "model not found, sir.")
            429 -> Lang.pick(ctx,
                "quota শেষ বা বেশি request — কিছুক্ষণ পরে চেষ্টা করো sir।",
                "quota limit hit — please try again later, sir.")
            else -> Lang.pick(ctx, "পরে আবার চেষ্টা করো sir।", "please try again later, sir.")
        }
        val base = Lang.pick(ctx, "Gemini error $code", "Gemini error $code")
        return if (detail.isBlank()) "$base: $hint" else "$base: $detail — $hint"
    }

    // Returns reply text, or null only when the response had no usable
    // candidate text. Throws HttpError for non-2xx.
    private fun request(ctx: Context, key: String, model: String, prompt: String): String? {
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key)
            conn.doOutput = true
            conn.connectTimeout = 30000
            conn.readTimeout = 60000
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text",
                        Personality.systemPrompt(
                            Personality.current(ctx), Lang.current(ctx))))))
                .put("contents", JSONArray().put(JSONObject()
                    .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
            val json = try { JSONObject(response) } catch (e: Exception) { JSONObject() }
            if (code !in 200..299) {
                val msg = json.optJSONObject("error")?.optString("message").orEmpty()
                throw HttpError(code, msg)
            }
            val candidates = json.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val parts = candidates.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                if (parts != null) {
                    val text = buildString {
                        for (i in 0 until parts.length()) {
                            append(parts.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }.trim()
                    if (text.isNotEmpty()) return text
                }
            }
            val block = json.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (block.isNotEmpty()) return Lang.pick(ctx,
                "sir, Gemini এই প্রশ্নের উত্তর দিতে চায়নি ($block)। অন্যভাবে বলো।",
                "Sir, Gemini would not answer that ($block). Please ask another way.")
            return null
        } finally {
            conn.disconnect()
        }
    }
}
