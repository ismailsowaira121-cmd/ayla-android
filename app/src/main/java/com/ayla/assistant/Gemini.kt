package com.ayla.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// Shared Gemini client for chat + wake-word paths.
//
// Model names keep changing (gemini-2.0-flash retired Dec 2026 gave a
// persistent 404), so the model is DISCOVERED from the user's own key:
// GET /v1beta/models, keep models supporting generateContent, prefer
// flash models, cache the winner in prefs. On a 404 from
// generateContent the cache is dropped, models are re-listed once, and
// the next candidate is tried — a retired model can no longer stick.
// Static aliases are only a fallback if listing itself fails.
// Key goes in the x-goog-api-key header; the key is never logged or
// included in any message.
object Gemini {
    private val staticFallback = listOf(
        "gemini-3.8-flash", "gemini-flash-latest", "gemini-2.5-flash")
    private const val PREFS = "ayla"
    private const val PREF_MODEL = "gemini_model"

    fun cleanKey(raw: String): String = raw.filter { !it.isWhitespace() }

    // Settings "Test key" button: verifies the saved key against the
    // model list and reports the model that will be used. The key is
    // never shown, logged, or included in the result.
    fun testKey(ctx: Context, rawKey: String): String {
        val key = cleanKey(rawKey)
        if (key.isEmpty()) return Lang.pick(ctx,
            "sir, আগে key বসিয়ে সেভ করো।", "Sir, save a key first.")
        return try {
            val models = discoverModels(key)
            val model = models.firstOrNull() ?: staticFallback.first()
            cacheModel(ctx, model)
            Lang.pick(ctx,
                "✅ Gemini key কাজ করছে sir (model: $model)",
                "✅ Gemini key is working, sir (model: $model)")
        } catch (e: HttpError) {
            errorLine(ctx, e.code, "-", sanitize(e.message ?: "", key))
        } catch (e: IOException) {
            Lang.pick(ctx,
                "sir, ইন্টারনেটে Gemini-তে পৌঁছাতে পারিনি। নেট চালু আছে কিনা দেখো।",
                "Sir, I could not reach Gemini. Please check your internet connection.")
        } catch (e: Exception) {
            Lang.pick(ctx,
                "sir, key test করা গেল না। আবার চেষ্টা করো।",
                "Sir, could not test the key. Please try again.")
        }
    }

    fun ask(ctx: Context, rawKey: String, prompt: String): String {
        val key = cleanKey(rawKey)
        if (key.isEmpty()) return Lang.pick(ctx,
            "sir, Gemini key সেভ করা নেই। Settings-এ key বসাও।",
            "Sir, no Gemini key is saved. Add your key in Settings.")

        // Candidate order: cached winner first, then discovered models,
        // then static aliases. Discovery failure (bad key etc.) surfaces
        // its own error instead of a misleading model 404.
        val tried = mutableListOf<String>()
        var last404 = ""
        var relisted = false
        val (firstCandidates, firstError) = candidateModels(ctx, key, useCache = true)
        var candidates = firstCandidates
            ?: return firstError ?: errorLine(ctx, 404, "-", "")

        while (true) {
            var progressed = false
            for (model in candidates) {
                if (model in tried) continue
                tried.add(model)
                progressed = true
                try {
                    val result = request(ctx, key, model, prompt)
                    if (result != null) {
                        cacheModel(ctx, model)
                        return result
                    }
                    // Empty/blocked handled inside request; null = no text.
                    cacheModel(ctx, model)
                    return Lang.pick(ctx,
                        "sir, Gemini উত্তর দেয়নি। অন্যভাবে বলো।",
                        "Sir, Gemini gave no answer. Please ask another way.")
                } catch (e: HttpError) {
                    if (e.code == 404) {
                        last404 = sanitize(e.message ?: "", key)
                        continue // next candidate
                    }
                    return errorLine(ctx, e.code, model, sanitize(e.message ?: "", key))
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
            // All candidates 404'd. Drop cache, re-list once, retry fresh.
            if (!relisted) {
                relisted = true
                clearCachedModel(ctx)
                val fresh = candidateModels(ctx, key, useCache = false).first
                if (fresh != null && fresh.any { it !in tried }) {
                    candidates = fresh
                    continue
                }
            }
            break
        }
        return errorLine(ctx, 404, tried.lastOrNull() ?: "-", last404)
    }

    // Ordered candidate models, or null + ready-to-show error line if
    // discovery failed with a non-model error (invalid key, quota,
    // no internet).
    private fun candidateModels(
        ctx: Context, key: String, useCache: Boolean
    ): Pair<List<String>?, String?> {
        val discovered = try {
            discoverModels(key)
        } catch (e: HttpError) {
            // Listing failed: bad key/quota is the real problem, say so.
            // Other codes fall through to static aliases.
            if (e.code == 400 || e.code == 401 || e.code == 403 || e.code == 429) {
                return null to errorLine(ctx, e.code, "-", sanitize(e.message ?: "", key))
            }
            emptyList()
        } catch (e: IOException) {
            return null to Lang.pick(ctx,
                "sir, ইন্টারনেটে Gemini-তে পৌঁছাতে পারিনি। নেট চালু আছে কিনা দেখো।",
                "Sir, I could not reach Gemini. Please check your internet connection.")
        } catch (e: Exception) {
            emptyList()
        }
        val ordered = mutableListOf<String>()
        if (useCache) cachedModel(ctx)?.let { ordered.add(it) }
        ordered.addAll(discovered)
        ordered.addAll(staticFallback)
        return ordered.distinct() to null
    }

    // GET /v1beta/models → names (without "models/") that support
    // generateContent, best first.
    private fun discoverModels(key: String): List<String> {
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("x-goog-api-key", key)
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
            val json = try { JSONObject(response) } catch (e: Exception) { JSONObject() }
            if (code !in 200..299) {
                throw HttpError(code, json.optJSONObject("error")?.optString("message").orEmpty())
            }
            val models = json.optJSONArray("models") ?: return emptyList()
            val names = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val m = models.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods")
                var canGenerate = false
                if (methods != null) for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") canGenerate = true
                }
                if (!canGenerate) continue
                val name = m.optString("name").removePrefix("models/").trim()
                if (name.isEmpty()) continue
                val lower = name.lowercase()
                // Skip non-chat variants even if they claim generateContent.
                if ("embedding" in lower || "tts" in lower || "image" in lower ||
                    "live" in lower || "audio" in lower || "veo" in lower ||
                    "imagen" in lower || "aqa" in lower) continue
                names.add(name)
            }
            return names.sortedWith(compareBy({ rank(it) }, { it }))
        } finally {
            conn.disconnect()
        }
    }

    // Lower rank = try earlier.
    private fun rank(name: String): Int {
        val n = name.lowercase()
        return when {
            n == "gemini-3.8-flash" -> 0
            n == "gemini-flash-latest" -> 1
            n == "gemini-2.5-flash" -> 2
            n.startsWith("gemini-") && "flash" in n && "lite" !in n ->
                10 - versionScore(n) // newer flash first
            n.startsWith("gemini-") && "flash" in n -> 20
            n.startsWith("gemini-") -> 30 - versionScore(n)
            else -> 40
        }
    }

    // "gemini-3.8-flash" -> 38, "gemini-2.5-flash" -> 25; 0 if none.
    private fun versionScore(n: String): Int {
        val m = Regex("""gemini-(\d+)(?:\.(\d+))?""").find(n) ?: return 0
        val major = m.groupValues[1].toIntOrNull() ?: 0
        val minor = m.groupValues[2].toIntOrNull() ?: 0
        return (major * 10 + minor).coerceAtMost(9)
    }

    private fun cachedModel(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PREF_MODEL, "")?.takeIf { it.isNotBlank() }

    private fun cacheModel(ctx: Context, model: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(PREF_MODEL, model).apply()
    }

    private fun clearCachedModel(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(PREF_MODEL).apply()
    }

    private class HttpError(val code: Int, message: String) : Exception(message)

    private fun sanitize(text: String, key: String): String {
        val clean = text.replace(key, "***").trim()
        if (clean.length <= 160) return clean
        val cut = clean.take(160)
        val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(" "))
        return (if (end > 60) cut.take(end + 1) else cut).trim() + "…"
    }

    private fun errorLine(ctx: Context, code: Int, model: String, detail: String): String {
        val hint = when (code) {
            400 -> Lang.pick(ctx,
                "key ঠিক নেই মনে হচ্ছে — নতুন key বানিয়ে Settings-এ বসাও sir।",
                "the key looks invalid — create a fresh key and save it in Settings, sir.")
            401, 403 -> Lang.pick(ctx,
                "key-র অনুমতি নেই — AI Studio-তে নতুন key বানাও sir।",
                "the key has no permission — create a fresh key in AI Studio, sir.")
            404 -> Lang.pick(ctx,
                "কোনো model-ই কাজ করল না sir, নতুন key বানিয়ে দেখো।",
                "no model worked, sir — try a fresh key.")
            429 -> Lang.pick(ctx,
                "quota শেষ বা বেশি request — কিছুক্ষণ পরে চেষ্টা করো sir।",
                "quota limit hit — please try again later, sir.")
            else -> Lang.pick(ctx, "পরে আবার চেষ্টা করো sir।", "please try again later, sir.")
        }
        val base = "Gemini error $code (model: $model)"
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
            // Conversation memory: last turns from saved chat history so
            // follow-ups ("আর ওটা?") make sense. Sir's own phone only.
            val contents = JSONArray()
            try {
                val rawHist = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString("history", "") ?: ""
                val turns = rawHist.split("\n").filter { it.length > 2 }.takeLast(8)
                for (line in turns) {
                    val mine = line.startsWith("M|")
                    val text = line.substring(2).trim()
                    if (text.isEmpty() || text == prompt) continue
                    if (text.startsWith("Gemini error")) continue
                    contents.put(JSONObject()
                        .put("role", if (mine) "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", text))))
                }
            } catch (e: Exception) { }
            contents.put(JSONObject().put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            val persona = Personality.systemPrompt(
                Personality.current(ctx), Lang.current(ctx)) +
                Lang.pick(ctx,
                    " উত্তর ছোট রাখো (১-৩ লাইন), যাতে শুনতে সহজ হয়। আগের কথার ধারাবাহিকতা মনে রাখো।",
                    " Keep replies short (1-3 lines) so they are easy to hear. Remember the conversation context.")
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text", persona))))
                .put("contents", contents)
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
