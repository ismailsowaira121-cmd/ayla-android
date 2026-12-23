package com.ayla.assistant

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Commands {
    private var torchOn = false

    // Normalize how speech recognition actually hears sir: Bangla script,
    // Roman Bangla and English variants all map to one form before matching.
    fun normalize(raw: String): String {
        var t = raw.lowercase().trim()
        val fixes = listOf(
            "ফেইসবুক" to "ফেসবুক", "ফেস বুক" to "ফেসবুক", "face book" to "facebook",
            "fesbuk" to "facebook", "facebuk" to "facebook", "fb" to "facebook",
            "হোয়াটস অ্যাপ" to "হোয়াটসঅ্যাপ", "হোয়াটস্যাপ" to "হোয়াটসঅ্যাপ",
            "whats app" to "whatsapp", "whatsapp" to "whatsapp",
            "you tube" to "youtube", "ইউ টিউব" to "ইউটিউব", "iutub" to "youtube",
            "জি মেইল" to "জিমেইল", "g mail" to "gmail",
            "খুলো" to "খোলো", "খুলুন" to "খোলো", "kholo" to "খোলো",
            "khulo" to "খোলো", "ওপেন করো" to "খোলো", "open করো" to "খোলো",
            "ওপেন" to "open", "bondho koro" to "বন্ধ করো", "bondho" to "বন্ধ",
            "chalu koro" to "চালু করো", "chalao" to "চালাও",
            "gan" to "গান", "torch" to "টর্চ", "flashlight" to "টর্চ",
            "ফ্ল্যাশ লাইট" to "টর্চ", "ফ্ল্যাশ" to "টর্চ",
            "hey ayla" to "", "hi ayla" to "", "হেই আয়লা" to "",
            "হে আয়লা" to "", "হেই আইলা" to "", "হে আইলা" to ""
        )
        for ((a, b) in fixes) t = t.replace(a, b)
        return t.replace(Regex("[।,.!?]"), "")
            .replace(Regex("\\s+"), " ").trim()
    }

    // Returns reply (in saved language) if handled, null otherwise.
    fun handle(ctx: Context, raw: String): String? {
        val t = normalize(raw)
        if (t.isEmpty()) return null
        fun p(bn: String, en: String) = Lang.pick(ctx, bn, en)

        // Language switch by voice: saves immediately, confirms in new language.
        Lang.detectSwitchCommand(t)?.let { code ->
            Lang.set(ctx, code)
            return if (Lang.isEnglishCode(code))
                "Sure sir, I will speak English now. Language saved."
            else "ঠিক আছে sir, এখন থেকে বাংলায় কথা বলব। ভাষা সেভ হয়েছে।"
        }
        Personality.detectModeCommand(t)?.let { mode ->
            Personality.set(ctx, mode)
            return Personality.greeting(mode, Lang.current(ctx))
        }

        val closeWords = listOf("close", "বন্ধ করো", "বন্ধ করে দাও", "বন্ধ", "off করো", "exit", "বের হও")
        val openWords = listOf("open", "খোলো", "চালু করো", "start", "launch", "run", "যাও")

        if (t.contains("screenshot") || t.contains("স্ক্রিনশট") ||
            t.contains("screen shot") || t == "ss" || t.contains("ss নাও")) {
            val svc = AylaAccessibilityService.instance
            return if (svc != null && svc.screenshot())
                p("Sure sir, screenshot নিলাম", "Sure sir, screenshot taken")
            else p("sir, screenshot-এর জন্য AYLA Settings থেকে Screenshot permission চালু করো",
                "Sir, please turn on Screenshot permission in AYLA Settings")
        }
        if (t == "home" || t.contains("হোমে যাও") || t.contains("go home") ||
            t.contains("home screen") || t.contains("হোম স্ক্রিন")) {
            val svc = AylaAccessibilityService.instance
            if (svc == null || !svc.goHome()) goHome(ctx)
            return p("Sure sir, home-এ গেলাম", "Sure sir, going home")
        }
        if (t == "back" || t.contains("পেছনে যাও") || t.contains("go back") ||
            t.contains("আগের পেজ")) {
            val svc = AylaAccessibilityService.instance
            return if (svc != null && svc.goBack()) "Sure sir"
            else p("sir, back-এর জন্য Screenshot permission চালু করো",
                "Sir, please turn on Screenshot permission for back")
        }
        // Torch before generic close ("টর্চ বন্ধ করো" must not just go home).
        if (t.contains("টর্চ")) {
            val wantOn = when {
                t.contains("বন্ধ") || t.contains("off") || t.contains("নিভাও") -> false
                t.contains("জ্বালাও") || t.contains("চালু") || t.contains("on") ||
                    t.contains("দাও") -> true
                else -> !torchOn
            }
            return try {
                val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                cm.setTorchMode(cm.cameraIdList[0], wantOn)
                torchOn = wantOn
                if (wantOn) p("Sure sir, টর্চ জ্বালালাম", "Sure sir, torch on")
                else p("Sure sir, টর্চ বন্ধ করলাম", "Sure sir, torch off")
            } catch (e: Exception) {
                p("টর্চ চালু করা গেল না sir", "Could not turn on the torch, sir")
            }
        }
        if (t.contains("ব্যাটারি") || t.contains("battery") || t.contains("charge কত")) {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            return p("sir, ব্যাটারি $pct%", "Sir, battery is $pct percent")
        }
        if (t.contains("কয়টা বাজে") || t.contains("সময় কত") || t.contains("what time") ||
            t.contains("time কত") || t == "সময়" || t == "time") {
            val now = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            return p("sir, এখন সময় $now", "Sir, the time is $now")
        }
        if (t.contains("তারিখ") || t.contains("আজ কী বার") || t.contains("what date") ||
            t.contains("আজকের দিন")) {
            val fmt = if (Lang.isEnglish(ctx)) Locale.ENGLISH else Locale("bn", "BD")
            val today = SimpleDateFormat("EEEE, d MMMM yyyy", fmt).format(Date())
            return p("sir, আজ $today", "Sir, today is $today")
        }
        if (t.contains("তোমার নাম") || t.contains("নাম কী") || t.contains("your name")) {
            val mode = Personality.current(ctx)
            return p("আমি AYLA 2.0, এখন ${mode.label} mode-এ আছি sir।",
                "I am AYLA 2.0, currently in ${mode.label} mode, sir.")
        }
        if (t.contains("কেমন আছ") || t.contains("how are you")) {
            return p("আমি ভালো আছি sir। তুমি কেমন আছো?",
                "I am fine, sir. How are you?")
        }
        if (t.contains("হ্যালো") || t.contains("hello") || t.contains("সালাম") ||
            t == "hi" || t.contains("আসসালামু")) {
            return Personality.greeting(Personality.current(ctx), Lang.current(ctx))
        }
        // Volume
        if (t.contains("volume up") || t.contains("ভলিউম বাড়াও") ||
            t.contains("sound বাড়াও") || t.contains("আওয়াজ বাড়াও") ||
            t.contains("volume বাড়াও") || t.contains("louder")) {
            volume(ctx, true)
            return p("Sure sir, volume বাড়ালাম", "Sure sir, volume up")
        }
        if (t.contains("volume down") || t.contains("ভলিউম কমাও") ||
            t.contains("sound কমাও") || t.contains("আওয়াজ কমাও") ||
            t.contains("volume কমাও") || t.contains("quieter")) {
            volume(ctx, false)
            return p("Sure sir, volume কমালাম", "Sure sir, volume down")
        }
        if (t.contains("mute") || t.contains("আওয়াজ বন্ধ") || t.contains("sound off")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            return p("Sure sir, mute করলাম", "Sure sir, muted")
        }
        if (t.contains("unmute") || t.contains("আওয়াজ চালু")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            return p("Sure sir, unmute করলাম", "Sure sir, unmuted")
        }

        if (t.startsWith("search ") || t.startsWith("সার্চ ") ||
            t.contains("google-এ খুঁজ") || t.contains("গুগলে খুঁজ")) {
            val q = t.removePrefix("search ").removePrefix("সার্চ ")
                .replace("google-এ খুঁজো", "").replace("গুগলে খুঁজো", "").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.google.com/search?q=" +
                            android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    p("Sure sir, $q search করছি", "Sure sir, searching for $q")
                } catch (e: Exception) {
                    p("search করা গেল না sir", "Could not search, sir")
                }
            }
        }
        // Alarm: "alarm 7 ta", "7:30 alarm", "সকাল ৭টায় অ্যালার্ম"
        if (t.contains("alarm") || t.contains("অ্যালার্ম") ||
            t.contains("reminder") || t.contains("মনে করিয়ে")) {
            val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?").find(t)
            val hour = m?.groupValues?.get(1)?.toIntOrNull()
            val minute = m?.groupValues?.get(2)?.toIntOrNull() ?: 0
            if (hour != null && hour in 0..23 && minute in 0..59) {
                return try {
                    val i = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                        putExtra(android.provider.AlarmClock.EXTRA_MINUTES, minute)
                        putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(i)
                    p("Sure sir, $hour:$minute-এ alarm বসাচ্ছি",
                        "Sure sir, setting alarm for $hour:$minute")
                } catch (e: Exception) {
                    p("alarm বসানো গেল না sir", "Could not set the alarm, sir")
                }
            }
            return p("sir, কয়টায় alarm দেব বলো", "Sir, tell me the alarm time")
        }
        // Call
        if (t.startsWith("call") || t.contains("কল করো") || t.contains("ফোন করো") ||
            t.contains("call করো")) {
            val num = Regex("[+\\d][\\d\\s-]{5,}").find(t)?.value?.replace(" ", "")
            if (num != null) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL,
                        android.net.Uri.parse("tel:$num"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    p("Sure sir, $num-এ call করছি", "Sure sir, calling $num")
                } catch (e: Exception) {
                    p("call করা গেল না sir", "Could not call, sir")
                }
            }
            return p("sir, কোন নম্বরে call করব বলো", "Sir, which number should I call?")
        }
        // YouTube search/play (before generic open)
        if ((t.contains("youtube") || t.contains("ইউটিউব")) &&
            (t.contains("search") || t.contains("play") || t.contains("চালাও") ||
                t.contains("দেখাও") || t.contains("গান") || t.contains("video"))) {
            val q = t.replace("youtube", "").replace("ইউটিউব", "")
                .replace("search", "").replace("play", "").replace("চালাও", "")
                .replace("দেখাও", "").replace("open", "").replace("খোলো", "")
                .replace("-এ", "").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.youtube.com/results?search_query=" +
                            android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    p("Sure sir, YouTube-এ $q চালাচ্ছি", "Sure sir, playing $q on YouTube")
                } catch (e: Exception) {
                    p("YouTube খোলা গেল না sir", "Could not open YouTube, sir")
                }
            }
        }
        // Maps navigation
        if (t.contains("নিয়ে যাও") || t.startsWith("navigate") ||
            t.contains("রাস্তা দেখাও") || t.contains("direction") ||
            t.contains("কীভাবে যাব")) {
            val q = t.replace("নিয়ে যাও", "").replace("navigate", "")
                .replace("রাস্তা দেখাও", "").replace("direction", "")
                .replace("কীভাবে যাব", "").replace(" to ", " ").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("google.navigation:q=" + android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    p("Sure sir, $q-এর রাস্তা দেখাচ্ছি", "Sure sir, showing directions to $q")
                } catch (e: Exception) {
                    p("Maps খোলা গেল না sir", "Could not open Maps, sir")
                }
            }
        }
        // Media controls (before generic close so "গান বন্ধ" pauses music)
        val mediaAction = when {
            t.contains("গান বন্ধ") || t.contains("pause") || t.contains("থামাও") ||
                t.contains("music stop") || t.contains("গান থামাও") ->
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            t.contains("গান চালাও") || t.contains("play music") || t == "play" ||
                t.contains("music play") || t.contains("গান শোনাও") ->
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            t.contains("পরের গান") || t.contains("next song") || t == "next" ->
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT
            t.contains("আগের গান") || t.contains("previous song") || t == "previous" ->
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> null
        }
        if (mediaAction != null) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(android.view.KeyEvent(
                android.view.KeyEvent.ACTION_DOWN, mediaAction))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(
                android.view.KeyEvent.ACTION_UP, mediaAction))
            return "Sure sir"
        }
        // Silent / vibrate / ring (silent first: "silent" must win over "ring")
        if (t.contains("silent") || t.contains("সাইলেন্ট")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_SILENT
            return p("Sure sir, silent করলাম", "Sure sir, silent mode on")
        }
        if (t.contains("vibrate") || t.contains("ভাইব্রেট")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            return p("Sure sir, vibrate করলাম", "Sure sir, vibrate mode on")
        }
        if (t.contains("ring mode") || t.contains("রিং মোড") ||
            t.contains("ring চালু") || t.contains("সাধারণ মোড")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
            return p("Sure sir, ring mode করলাম", "Sure sir, ring mode on")
        }
        val isClose = closeWords.any { t.contains(it) }
        val isOpen = openWords.any { t.contains(it) }
        if (isClose && !isOpen) {
            val svc = AylaAccessibilityService.instance
            if (svc == null || !svc.goHome()) goHome(ctx)
            return p("Sure sir, বন্ধ করে home-এ এলাম", "Sure sir, closed and back home")
        }
        if (isOpen) {
            var name = t
            for (w in openWords + listOf("করো", "please", "app", "অ্যাপ", "টা", "টি"))
                name = name.replace(w, " ")
            name = name.replace(Regex("\\s+"), " ").trim()
            if (name.isEmpty()) return null
            val label = openAnyApp(ctx, name)
            return if (label != null)
                p("Sure sir, $label open করছি", "Sure sir, opening $label")
            else p("sir, $name নামে কোনো অ্যাপ পাইনি",
                "Sir, I could not find an app named $name")
        }
        // Bare app name ("facebook", "ফেসবুক") also opens it.
        val bareApps = setOf("facebook", "ফেসবুক", "youtube", "ইউটিউব",
            "whatsapp", "হোয়াটসঅ্যাপ", "gmail", "জিমেইল", "instagram",
            "ইনস্টাগ্রাম", "messenger", "মেসেঞ্জার", "telegram", "টেলিগ্রাম",
            "chrome", "camera", "ক্যামেরা", "settings", "সেটিংস",
            "gallery", "গ্যালারি", "maps", "ম্যাপস")
        if (t in bareApps) {
            val label = openAnyApp(ctx, t)
            if (label != null)
                return p("Sure sir, $label open করছি", "Sure sir, opening $label")
        }
        return null
    }

    private fun goHome(ctx: Context) {
        val i = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { ctx.startActivity(i) } catch (e: Exception) { }
    }

    private fun volume(ctx: Context, up: Boolean) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI
        )
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1,
                    prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun openAnyApp(ctx: Context, name: String): String? {
        val aliases = mapOf(
            "facebook" to "com.facebook.katana", "ফেসবুক" to "com.facebook.katana",
            "youtube" to "com.google.android.youtube", "ইউটিউব" to "com.google.android.youtube",
            "whatsapp" to "com.whatsapp.w4b", "হোয়াটসঅ্যাপ" to "com.whatsapp.w4b",
            "gmail" to "com.google.android.gm", "জিমেইল" to "com.google.android.gm",
            "chrome" to "com.android.chrome", "ক্রোম" to "com.android.chrome",
            "camera" to "", "ক্যামেরা" to "",
            "ইনস্টাগ্রাম" to "com.instagram.android", "instagram" to "com.instagram.android",
            "মেসেঞ্জার" to "com.facebook.orca", "messenger" to "com.facebook.orca",
            "টেলিগ্রাম" to "org.telegram.messenger", "telegram" to "org.telegram.messenger",
            "ম্যাপস" to "com.google.android.apps.maps", "maps" to "com.google.android.apps.maps",
            "গ্যালারি" to "com.miui.gallery", "gallery" to "com.miui.gallery",
            "সেটিংস" to "com.android.settings", "settings" to "com.android.settings",
            "tiktok" to "com.zhiliaoapp.musically", "টিকটক" to "com.zhiliaoapp.musically",
            "imo" to "com.imo.android.imoim", "ইমো" to "com.imo.android.imoim"
        )
        // Exact alias, then alias contained in the spoken name.
        val aliasKey = aliases.keys.firstOrNull { it == name }
            ?: aliases.keys.firstOrNull { name.contains(it) }
        if (aliasKey != null) {
            val pkg = aliases[aliasKey]!!
            if (pkg.isEmpty()) {
                return try {
                    ctx.startActivity(Intent("android.media.action.IMAGE_CAPTURE")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Camera"
                } catch (e: Exception) { null }
            }
            val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return aliasKey.replaceFirstChar { it.uppercase() }
            }
            if (aliasKey == "whatsapp" || aliasKey == "হোয়াটসঅ্যাপ") {
                val i2 = ctx.packageManager.getLaunchIntentForPackage("com.whatsapp")
                if (i2 != null) {
                    i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(i2); return "WhatsApp"
                }
            }
        }
        // Search every installed launcher app by its visible name (fuzzy).
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = ctx.packageManager.queryIntentActivities(main, 0)
        var best: Pair<String, String>? = null
        var bestScore = Int.MAX_VALUE
        for (info in apps) {
            val label = info.loadLabel(ctx.packageManager).toString()
            val low = label.lowercase()
            if (low == name) { best = label to info.activityInfo.packageName; break }
            if (low.contains(name) || name.contains(low)) {
                best = label to info.activityInfo.packageName; bestScore = 0; continue
            }
            val d = levenshtein(low, name)
            val allowed = if (name.length >= 6) 3 else 2
            if (d < bestScore && d <= allowed) {
                bestScore = d; best = label to info.activityInfo.packageName
            }
        }
        val found = best ?: return null
        val i = ctx.packageManager.getLaunchIntentForPackage(found.second) ?: return null
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return found.first
    }
}
