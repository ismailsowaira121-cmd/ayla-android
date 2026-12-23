package com.ayla.assistant

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

// AYLA 2.0 personality modes. AYLA stays the home identity; the other five
// modes change accent colour, greeting, TTS pitch/rate and Gemini tone.
data class AylaMode(
    val id: String,
    val label: String,
    val accent: Long,
    val soft: Long,
    val greeting: String,
    val listenLine: String,
    val pitch: Float,
    val rate: Float,
    val female: Boolean,
    val voiceIndex: Int,
    val systemPrompt: String,
    val aliases: List<String>
)

object Personality {
    val modes: List<AylaMode> = listOf(
        AylaMode(
            id = "ayla", label = "AYLA",
            accent = 0xFF00E5FF, soft = 0xFF80DEEA,
            greeting = "হ্যালো sir, আমি AYLA। কেমন আছো?",
            listenLine = "বলো sir, শুনছি",
            pitch = 1.10f, rate = 1.0f, female = true, voiceIndex = 0,
            systemPrompt = "তুমি AYLA, sir-এর ব্যক্তিগত AI সহকারী। তাঁকে sir বলে ডাকবে, " +
                "Mohammad নামে ডাকবে না। বাংলায় ছোট করে, বন্ধুসুলভভাবে উত্তর দাও।",
            aliases = listOf("ayla", "আয়লা", "আইলা")
        ),
        AylaMode(
            id = "jarvis", label = "JARVIS",
            accent = 0xFF448AFF, soft = 0xFF82B1FF,
            greeting = "At your service, sir. JARVIS mode চালু হয়েছে।",
            listenLine = "Yes sir, listening",
            pitch = 0.85f, rate = 0.98f, female = false, voiceIndex = 3,
            systemPrompt = "তুমি JARVIS mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "ভদ্র, শান্ত, British butler-এর মতো formal ভঙ্গিতে বাংলায় ছোট উত্তর দাও, " +
                "মাঝে মাঝে 'sir' আর ছোট English phrase ব্যবহার করো। Mohammad নামে ডাকবে না।",
            aliases = listOf("jarvis", "জারভিস", "জার্ভিস")
        ),
        AylaMode(
            id = "friday", label = "FRIDAY",
            accent = 0xFFFF7043, soft = 0xFFFFAB91,
            greeting = "হ্যালো sir, FRIDAY এখানে। কী করতে হবে বলো!",
            listenLine = "বলো sir, FRIDAY শুনছে",
            pitch = 1.20f, rate = 1.08f, female = true, voiceIndex = 2,
            systemPrompt = "তুমি FRIDAY mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "চটপটে, প্রাণবন্ত আর কাজের ভঙ্গিতে বাংলায় ছোট উত্তর দাও। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            aliases = listOf("friday", "ফ্রাইডে")
        ),
        AylaMode(
            id = "ultron", label = "ULTRON",
            accent = 0xFFFF1744, soft = 0xFFFF8A80,
            greeting = "ULTRON mode চালু, sir. আমি সব দেখছি — কেউ তোমাকে ছুঁতে পারবে না।",
            listenLine = "বলো sir. ULTRON শুনছে",
            pitch = 0.60f, rate = 0.88f, female = false, voiceIndex = 4,
            systemPrompt = "তুমি ULTRON mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "গম্ভীর, ঠান্ডা আর নাটকীয় ভঙ্গিতে বাংলায় ছোট উত্তর দাও, কিন্তু সবসময় sir-এর পক্ষে থাকবে। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            aliases = listOf("ultron", "আলট্রন", "আল্ট্রন")
        ),
        AylaMode(
            id = "maya", label = "MAYA",
            accent = 0xFFE040FB, soft = 0xFFEA80FC,
            greeting = "হ্যালো sir, আমি MAYA। আজ কেমন আছো?",
            listenLine = "বলো sir, MAYA শুনছি",
            pitch = 1.35f, rate = 0.92f, female = true, voiceIndex = 1,
            systemPrompt = "তুমি MAYA mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "নরম, যত্নশীল আর মিষ্টি ভঙ্গিতে বাংলায় ছোট উত্তর দাও। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            aliases = listOf("maya", "মায়া")
        ),
        AylaMode(
            id = "venom", label = "VENOM",
            accent = 0xFF76FF03, soft = 0xFFB2FF59,
            greeting = "We are VENOM, sir. বলো, কী শিকার করব?",
            listenLine = "বলো sir, VENOM শুনছে",
            pitch = 0.48f, rate = 0.90f, female = false, voiceIndex = 5,
            systemPrompt = "তুমি VENOM mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "গভীর, রহস্যময় আর একটু দুষ্টু ভঙ্গিতে বাংলায় ছোট উত্তর দাও, মাঝে মাঝে 'we' বলো। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            aliases = listOf("venom", "ভেনম", "ভেনোম")
        )
    )

    // Distinct voice per mode: AYLA/MAYA/FRIDAY female but different voices,
    // JARVIS/ULTRON/VENOM male but different, ULTRON/VENOM deep + dangerous.
    // Picks a different installed Bengali TTS voice per mode when the phone
    // has several (gender-matched by voice name/features when labelled);
    // otherwise pitch/rate alone keep every mode sounding different.
    // Never throws and never blocks speech.
    fun applyVoice(tts: TextToSpeech?, mode: AylaMode) {
        if (tts == null) return
        try { tts.language = Locale("bn", "BD") } catch (e: Exception) { }
        try {
            val all = tts.voices
            if (!all.isNullOrEmpty()) {
                val bn = all.filter { it.locale?.language == "bn" }
                if (bn.isNotEmpty()) {
                    fun tag(v: android.speech.tts.Voice): String =
                        (v.name + " " + v.features.joinToString(" ")).lowercase()
                    val gendered = bn.filter { v ->
                        val t = tag(v)
                        if (mode.female) t.contains("female") || t.contains("woman")
                        else (t.contains("male") && !t.contains("female")) || t.contains(" man")
                    }
                    val pool = (if (gendered.isNotEmpty()) gendered else bn)
                        .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.name }))
                    val pick = pool[mode.voiceIndex % pool.size]
                    tts.voice = pick
                }
            }
        } catch (e: Exception) { }
        try { tts.setPitch(mode.pitch) } catch (e: Exception) { }
        try { tts.setSpeechRate(mode.rate) } catch (e: Exception) { }
    }

    fun byId(id: String?): AylaMode = modes.firstOrNull { it.id == id } ?: modes[0]

    fun current(ctx: Context): AylaMode = byId(
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE)
            .getString("personality_mode", "ayla")
    )

    fun set(ctx: Context, mode: AylaMode) {
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE).edit()
            .putString("personality_mode", mode.id).apply()
    }

    // "Jarvis mode", "জারভিস মোড", "maya mode চালু করো" -> that mode, else null.
    // Requires the word mode/মোড so normal commands are never hijacked.
    fun detectModeCommand(raw: String): AylaMode? {
        val t = raw.lowercase().trim()
            .replace(Regex("[।,.!?]"), "")
            .replace(Regex("\\s+"), " ")
        if (!t.contains("mode") && !t.contains("মোড")) return null
        return modes.firstOrNull { mode -> mode.aliases.any { t.contains(it) } }
    }
}
