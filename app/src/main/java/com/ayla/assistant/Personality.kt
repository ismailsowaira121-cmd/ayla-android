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
    val greetingEn: String,
    val listenLine: String,
    val listenLineEn: String,
    val pitch: Float,
    val rate: Float,
    val female: Boolean,
    val voiceIndex: Int,
    val systemPrompt: String,
    val systemPromptEn: String,
    val aliases: List<String>
)

object Personality {
    val modes: List<AylaMode> = listOf(
        AylaMode(
            id = "ayla", label = "AYLA",
            accent = 0xFF00E5FF, soft = 0xFF80DEEA,
            greeting = "হ্যালো sir, আমি AYLA। কেমন আছো?",
            greetingEn = "Hello sir, I am AYLA. How are you?",
            listenLine = "বলো sir, শুনছি",
            listenLineEn = "Yes sir, I am listening",
            pitch = 1.15f, rate = 1.0f, female = true, voiceIndex = 0,
            systemPrompt = "তুমি AYLA, sir-এর ব্যক্তিগত AI সহকারী। তাঁকে sir বলে ডাকবে, " +
                "Mohammad নামে ডাকবে না। বাংলায় ছোট করে, বন্ধুসুলভভাবে উত্তর দাও।",
            systemPromptEn = "You are AYLA, sir's personal AI assistant. Always call him sir, never Mohammad. Reply briefly and warmly in English only.",
            aliases = listOf("ayla", "আয়লা", "আইলা")
        ),
        AylaMode(
            id = "jarvis", label = "JARVIS",
            accent = 0xFF448AFF, soft = 0xFF82B1FF,
            greeting = "At your service, sir! JARVIS mode চালু — command দাও, এখনই কাজ শুরু!",
            greetingEn = "At your service, sir! JARVIS mode on — give the command, we move now!",
            listenLine = "Yes sir, listening",
            listenLineEn = "Yes sir, listening",
            pitch = 0.72f, rate = 1.0f, female = false, voiceIndex = 0,
            systemPrompt = "তুমি JARVIS mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "ভদ্র, শান্ত, British butler-এর মতো formal ভঙ্গিতে বাংলায় ছোট উত্তর দাও, " +
                "মাঝে মাঝে 'sir' আর ছোট English phrase ব্যবহার করো। Mohammad নামে ডাকবে না।",
            systemPromptEn = "You are AYLA in JARVIS mode, sir's AI assistant. Reply briefly in English with a calm, formal British butler tone. Always call him sir, never Mohammad.",
            aliases = listOf("jarvis", "জারভিস", "জার্ভিস")
        ),
        AylaMode(
            id = "friday", label = "FRIDAY",
            accent = 0xFFFF7043, soft = 0xFFFFAB91,
            greeting = "হ্যালো sir, FRIDAY এখানে। কী করতে হবে বলো!",
            greetingEn = "Hello sir, FRIDAY here. Tell me what to do!",
            listenLine = "বলো sir, FRIDAY শুনছে",
            listenLineEn = "Go ahead sir, FRIDAY is listening",
            pitch = 1.32f, rate = 1.16f, female = true, voiceIndex = 2,
            systemPrompt = "তুমি FRIDAY mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "চটপটে, প্রাণবন্ত আর কাজের ভঙ্গিতে বাংলায় ছোট উত্তর দাও। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            systemPromptEn = "You are AYLA in FRIDAY mode, sir's AI assistant. Reply briefly in English, lively and practical. Always call him sir, never Mohammad.",
            aliases = listOf("friday", "ফ্রাইডে")
        ),
        AylaMode(
            id = "ultron", label = "ULTRON",
            accent = 0xFFFF1744, soft = 0xFFFF8A80,
            greeting = "ULTRON mode চালু, sir! আমি সব দেখছি — কেউ তোমাকে ছুঁতে পারবে না। বলো, কাকে শেষ করব?",
            greetingEn = "ULTRON mode on, sir! I see everything — no one touches you. Speak, who do we crush first?",
            listenLine = "বলো sir. ULTRON শুনছে",
            listenLineEn = "Speak, sir. ULTRON is listening",
            pitch = 0.45f, rate = 0.90f, female = false, voiceIndex = 1,
            systemPrompt = "তুমি ULTRON mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "আক্রমণাত্মক, শক্তিশালী আর নাটকীয় ভঙ্গিতে বাংলায় ছোট, জোরালো উত্তর দাও, কিন্তু সবসময় sir-এর পক্ষে থাকবে। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            systemPromptEn = "You are AYLA in ULTRON mode, sir's AI assistant. Reply briefly in English, aggressive, powerful and dramatic, but always on sir's side. Always call him sir, never Mohammad.",
            aliases = listOf("ultron", "আলট্রন", "আল্ট্রন")
        ),
        AylaMode(
            id = "maya", label = "MAYA",
            accent = 0xFFE040FB, soft = 0xFFEA80FC,
            greeting = "হ্যালো sir, আমি MAYA। আজ কেমন আছো?",
            greetingEn = "Hello sir, I am MAYA. How are you today?",
            listenLine = "বলো sir, MAYA শুনছি",
            listenLineEn = "Yes sir, MAYA is listening",
            pitch = 1.50f, rate = 0.86f, female = true, voiceIndex = 1,
            systemPrompt = "তুমি MAYA mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "নরম, যত্নশীল আর মিষ্টি ভঙ্গিতে বাংলায় ছোট উত্তর দাও। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            systemPromptEn = "You are AYLA in MAYA mode, sir's AI assistant. Reply briefly in English, soft, caring and sweet. Always call him sir, never Mohammad.",
            aliases = listOf("maya", "মায়া")
        ),
        AylaMode(
            id = "venom", label = "VENOM",
            accent = 0xFF76FF03, soft = 0xFFB2FF59,
            greeting = "We are VENOM, sir! আমরা ক্ষুধার্ত — বলো, এখনই কী শিকার করব?",
            greetingEn = "We are VENOM, sir! We are hungry — tell us, what do we hunt right now?",
            listenLine = "বলো sir, VENOM শুনছে",
            listenLineEn = "Speak sir, VENOM is listening",
            pitch = 0.36f, rate = 0.96f, female = false, voiceIndex = 2,
            systemPrompt = "তুমি VENOM mode-এ থাকা AYLA, sir-এর AI সহকারী। " +
                "গভীর, আক্রমণাত্মক, ক্ষুধার্ত আর দুষ্টু ভঙ্গিতে বাংলায় ছোট, জোরালো উত্তর দাও, মাঝে মাঝে 'we' বলো। " +
                "তাঁকে sir বলে ডাকবে, Mohammad নামে ডাকবে না।",
            systemPromptEn = "You are AYLA in VENOM mode, sir's AI assistant. Reply briefly in English, deep, aggressive, hungry and playful, sometimes saying we. Always call him sir, never Mohammad.",
            aliases = listOf("venom", "ভেনম", "ভেনোম")
        )
    )

    fun greeting(mode: AylaMode, lang: String): String =
        if (Lang.isEnglishCode(lang)) mode.greetingEn else mode.greeting
    fun listenLine(mode: AylaMode, lang: String): String =
        if (Lang.isEnglishCode(lang)) mode.listenLineEn else mode.listenLine
    // Short identity line for the Settings voice preview buttons.
    fun sampleLine(mode: AylaMode, lang: String): String =
        if (Lang.isEnglishCode(lang)) when (mode.id) {
            "jarvis" -> "I am JARVIS, sir. At your service."
            "friday" -> "I am FRIDAY, sir. Ready when you are!"
            "ultron" -> "I am ULTRON, sir. No one touches you."
            "maya" -> "I am MAYA, sir. I am here for you."
            "venom" -> "We are VENOM, sir. We are hungry."
            else -> "I am AYLA, sir. How can I help?"
        } else when (mode.id) {
            "jarvis" -> "আমি JARVIS, sir। তোমার সেবায় হাজির।"
            "friday" -> "আমি FRIDAY, sir। বললেই কাজ শুরু!"
            "ultron" -> "আমি ULTRON, sir। কেউ তোমাকে ছুঁতে পারবে না।"
            "maya" -> "আমি MAYA, sir। আমি তোমার পাশে আছি।"
            "venom" -> "আমরা VENOM, sir। আমরা ক্ষুধার্ত।"
            else -> "আমি AYLA, sir। কী সাহায্য করতে পারি?"
        }

    fun systemPrompt(mode: AylaMode, lang: String): String =
        if (Lang.isEnglishCode(lang)) mode.systemPromptEn else mode.systemPrompt

    // Distinct voice per mode: AYLA/MAYA/FRIDAY female but different voices,
    // JARVIS/ULTRON/VENOM male but different, ULTRON/VENOM deep + dangerous.
    // Picks a different installed Bengali TTS voice per mode when the phone
    // has several (gender-matched by voice name/features when labelled);
    // otherwise pitch/rate alone keep every mode sounding different.
    // Never throws and never blocks speech.
    // Cached per mode+language so switching speaks instantly: scanning
    // tts.voices and calling setVoice on every utterance made the
    // greeting start late. Cache is rebuilt only when language changes
    // (different key) or the TTS engine instance changes.
    // Cache stores the picked voice plus a pitch adjustment used when
    // the phone has no voice of the mode's gender in that language
    // (common for Bangla): a male mode on a female voice gets pushed
    // deeper, a female mode on a male voice gets lifted, so the six
    // modes still sound clearly different on a single-voice phone.
    private val voiceCache = HashMap<String, Pair<android.speech.tts.Voice?, Float>>()
    private var lastApplied: String? = null

    fun applyVoice(tts: TextToSpeech?, mode: AylaMode, lang: String = Lang.BANGLA) {
        if (tts == null) return
        val english = Lang.isEnglishCode(lang)
        val cacheKey = System.identityHashCode(tts).toString() + "|" +
            mode.id + "|" + if (english) "en" else "bn"
        val cached = voiceCache[cacheKey]
        if (lastApplied == cacheKey && cached != null) {
            try { tts.setPitch((mode.pitch + cached.second).coerceIn(0.3f, 1.9f)) } catch (e: Exception) { }
            try { tts.setSpeechRate(mode.rate) } catch (e: Exception) { }
            return
        }
        try { tts.language = if (english) Locale.US else Locale("bn", "BD") } catch (e: Exception) { }
        var adjust = 0f
        try {
            val pick = if (cached != null) cached
            else selectVoice(tts, mode, english).also { voiceCache[cacheKey] = it }
            adjust = pick.second
            val voice = pick.first
            if (voice != null && tts.voice?.name != voice.name) tts.voice = voice
        } catch (e: Exception) { }
        try { tts.setPitch((mode.pitch + adjust).coerceIn(0.3f, 1.9f)) } catch (e: Exception) { }
        try { tts.setSpeechRate(mode.rate) } catch (e: Exception) { }
        lastApplied = cacheKey
    }

    private fun genderOf(v: android.speech.tts.Voice): Boolean? {
        val t = (v.name + " " + v.features.joinToString(" ")).lowercase()
        // Google TTS names carry #female_1 / #male_1; a few well-known
        // voice codes are gendered even without that tag.
        if (t.contains("female") || t.contains("feminine") ||
            t.contains("woman") || t.contains("-x-sfg") ||
            t.contains("-x-iob")) return true
        if (t.contains("male") || t.contains("masculine") ||
            t.contains("-x-iom") || t.contains("-x-tpc")) return false
        return null
    }

    private fun selectVoice(
        tts: TextToSpeech, mode: AylaMode, english: Boolean
    ): Pair<android.speech.tts.Voice?, Float> {
        val all = tts.voices
        if (all.isNullOrEmpty()) return null to 0f
        val pool0 = all.filter { it.locale?.language == if (english) "en" else "bn" }
        if (pool0.isEmpty()) return null to 0f
        // Variants of one base voice (name before '#') sound the same,
        // so keep only the best variant of each base voice.
        val deduped = pool0.groupBy { it.name.substringBefore('#') }
            .values.map { variants -> variants.sortedWith(compareBy(
                { it.isNetworkConnectionRequired }, { -it.quality })).first() }
        fun countryRank(v: android.speech.tts.Voice): Int {
            val c = v.locale?.country ?: ""
            return if (english) when (c) { "US" -> 0; "GB" -> 1; else -> 2 }
            else when (c) { "BD" -> 0; "IN" -> 1; else -> 2 }
        }
        val sorted = deduped.sortedWith(compareBy(
            { countryRank(it) },
            { it.isNetworkConnectionRequired },
            { -it.quality },
            { it.name }))
        val gendered = sorted.filter { genderOf(it) == mode.female }
        val pool = if (gendered.isNotEmpty()) gendered else sorted
        // Distinct assignment inside each gender group: AYLA/MAYA/FRIDAY
        // and JARVIS/ULTRON/VENOM each land on a different installed
        // voice when enough exist; only wrap when the phone has fewer.
        val group = modes.filter { it.female == mode.female }
        val taken = HashSet<String>()
        var chosen: android.speech.tts.Voice? = null
        for (m in group) {
            var idx = m.voiceIndex % pool.size
            var guard = 0
            while (pool[idx].name in taken && guard < pool.size) {
                idx = (idx + 1) % pool.size; guard++
            }
            taken.add(pool[idx].name)
            if (m.id == mode.id) chosen = pool[idx]
        }
        val voice = chosen ?: pool[mode.voiceIndex % pool.size]
        val g = genderOf(voice)
        val adjust = when {
            g == null || g == mode.female -> 0f
            mode.female -> 0.30f   // female mode stuck on a male voice: lift
            else -> -0.12f         // male mode stuck on a female voice: deepen
        }
        return voice to adjust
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
