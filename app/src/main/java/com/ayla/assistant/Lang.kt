package com.ayla.assistant

import android.content.Context

// Saved reply language: only Bangla or English (Hindi removed Dec 23, 2026).
// Saved once in SharedPreferences "lang"; restored on every launch and in
// the wake-word service, so he never has to save again unless he changes it.
object Lang {
    const val BANGLA = "bn-BD"
    const val ENGLISH = "en-US"

    fun isEnglishCode(code: String?): Boolean =
        code != null && code.lowercase().startsWith("en")

    // Returns BANGLA or ENGLISH. Any old value (e.g. hi-IN) migrates to Bangla
    // and is written back so the migration happens only once.
    fun current(ctx: Context): String {
        val prefs = ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE)
        val saved = prefs.getString("lang", BANGLA) ?: BANGLA
        return when {
            saved == BANGLA || saved == ENGLISH -> saved
            isEnglishCode(saved) -> ENGLISH.also {
                prefs.edit().putString("lang", it).apply()
            }
            else -> BANGLA.also {
                prefs.edit().putString("lang", it).apply()
            }
        }
    }

    fun set(ctx: Context, code: String): String {
        val clean = if (isEnglishCode(code)) ENGLISH else BANGLA
        ctx.getSharedPreferences("ayla", Context.MODE_PRIVATE).edit()
            .putString("lang", clean).apply()
        return clean
    }

    fun isEnglish(ctx: Context): Boolean = isEnglishCode(current(ctx))

    fun label(code: String): String = if (isEnglishCode(code)) "English" else "বাংলা"

    // Pick reply text in the saved language.
    fun pick(ctx: Context, bangla: String, english: String): String =
        if (isEnglish(ctx)) english else bangla

    fun recognizerLang(ctx: Context): String = current(ctx)

    fun additionalLangs(ctx: Context): ArrayList<String> =
        if (isEnglish(ctx)) arrayListOf(BANGLA, "bn-IN")
        else arrayListOf(ENGLISH)

    // Voice language switch: "English e kotha bolo", "speak English",
    // "বাংলায় কথা বলো", "speak Bangla" -> code to save, else null.
    fun detectSwitchCommand(raw: String): String? {
        val t = raw.lowercase().trim()
            .replace(Regex("[।,.!?]"), "")
            .replace(Regex("\\s+"), " ")
        val englishWords = listOf(
            "english", "ইংরেজি", "ইংলিশ", "ingreji", "english e", "english-e")
        val banglaWords = listOf(
            "bangla", "বাংলা", "bengali", "banglay", "বাংলায়")
        val speakWords = listOf(
            "kotha bolo", "কথা বলো", "কথা বল", "speak", "bolo", "বলো",
            "language", "ভাষা", "bhasha", "change", "বদলাও", "switch", "save")
        if (speakWords.none { t.contains(it) }) return null
        if (englishWords.any { t.contains(it) }) return ENGLISH
        if (banglaWords.any { t.contains(it) }) return BANGLA
        return null
    }
}
