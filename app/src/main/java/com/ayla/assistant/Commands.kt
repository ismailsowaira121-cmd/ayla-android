package com.ayla.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager

object Commands {
    // Returns reply if handled, null otherwise. Direct JARVIS-style commands.
    fun handle(ctx: Context, raw: String): String? {
        val t = raw.lowercase().trim()
            .replace(Regex("[।,.!?]"), "")
            .replace(Regex("\\s+"), " ")
        Personality.detectModeCommand(t)?.let { mode ->
            Personality.set(ctx, mode)
            return mode.greeting
        }
        val closeWords = listOf("close", "বন্ধ করো", "বন্ধ করে দাও", "বন্ধ", "off করো")
        val openWords = listOf("open", "খোলো", "খুলো", "চালু করো", "start")

        if (t.contains("screenshot") || t.contains("স্ক্রিনশট") || t.contains("screen shot")) {
            val svc = AylaAccessibilityService.instance
            return if (svc != null && svc.screenshot()) "Sure sir, screenshot নিলাম"
            else "sir, screenshot-এর জন্য AYLA Settings থেকে Screenshot permission চালু করো"
        }
        if (t == "home" || t.contains("হোমে যাও") || t.contains("go home")) {
            val svc = AylaAccessibilityService.instance
            if (svc != null && svc.goHome()) return "Sure sir, home-এ গেলাম"
            goHome(ctx); return "Sure sir, home-এ গেলাম"
        }
        if (t == "back" || t.contains("পেছনে যাও") || t.contains("go back")) {
            val svc = AylaAccessibilityService.instance
            return if (svc != null && svc.goBack()) "Sure sir" else "sir, back-এর জন্য Screenshot permission চালু করো"
        }
        if (t.contains("volume up") || t.contains("ভলিউম বাড়াও") || t.contains("sound বাড়াও")) {
            volume(ctx, true); return "Sure sir, volume বাড়ালাম"
        }
        if (t.contains("volume down") || t.contains("ভলিউম কমাও") || t.contains("sound কমাও")) {
            volume(ctx, false); return "Sure sir, volume কমালাম"
        }

        if (t.startsWith("search ") || t.startsWith("সার্চ ")) {
            val q = t.removePrefix("search ").removePrefix("সার্চ ").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.google.com/search?q=" +
                            android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, $q search করছি"
                } catch (e: Exception) { "search করা গেল না sir" }
            }
        }
        // Alarm / reminder: "alarm 7 ta" / "7 টায় alarm দাও"
        if (t.contains("alarm") || t.contains("অ্যালার্ম") || t.contains("reminder") || t.contains("মনে করিয়ে")) {
            val hour = Regex("(\\d{1,2})").find(t)?.groupValues?.get(1)?.toIntOrNull()
            if (hour != null && hour in 0..23) {
                return try {
                    val i = Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                        putExtra(android.provider.AlarmClock.EXTRA_MINUTES, 0)
                        putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(i)
                    "Sure sir, $hour টায় alarm বসাচ্ছি"
                } catch (e: Exception) { "alarm বসানো গেল না sir" }
            }
        }
        // Call: "call 017..." opens dialer with number
        if (t.startsWith("call ") || t.contains("কল করো") || t.contains("ফোন করো")) {
            val num = Regex("[+\\d][\\d\\s-]{5,}").find(t)?.value?.replace(" ", "")
            if (num != null) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL,
                        android.net.Uri.parse("tel:$num"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, $num-এ call করছি"
                } catch (e: Exception) { "call করা গেল না sir" }
            }
            return "sir, কোন নম্বরে call করব বলো"
        }
        // YouTube search/play
        if ((t.contains("youtube") || t.contains("ইউটিউব")) &&
            (t.contains("search") || t.contains("play") || t.contains("চালাও") || t.contains("দেখাও"))) {
            val q = t.replace("youtube", "").replace("ইউটিউব", "")
                .replace("search", "").replace("play", "").replace("চালাও", "")
                .replace("দেখাও", "").replace("open", "").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://www.youtube.com/results?search_query=" +
                            android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, YouTube-এ $q চালাচ্ছি"
                } catch (e: Exception) { "YouTube খোলা গেল না sir" }
            }
        }
        // Maps navigation
        if (t.contains("নিয়ে যাও") || t.startsWith("navigate") || t.contains("রাস্তা দেখাও")) {
            val q = t.replace("নিয়ে যাও", "").replace("navigate", "")
                .replace("রাস্তা দেখাও", "").replace("to", "").trim()
            if (q.isNotEmpty()) {
                return try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        android.net.Uri.parse("google.navigation:q=" + android.net.Uri.encode(q)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, $q-এর রাস্তা দেখাচ্ছি"
                } catch (e: Exception) { "Maps খোলা গেল না sir" }
            }
        }
        // Media controls
        val mediaAction = when {
            t.contains("গান বন্ধ") || t.contains("pause") || t.contains("থামাও") ->
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            t.contains("গান চালাও") || t.contains("play music") || t == "play" ->
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            t.contains("পরের গান") || t.contains("next song") ->
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT
            t.contains("আগের গান") || t.contains("previous song") ->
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
        // Silent / vibrate / normal
        if (t.contains("silent") || t.contains("সাইলেন্ট")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_SILENT
            return "Sure sir, silent করলাম"
        }
        if (t.contains("vibrate") || t.contains("ভাইব্রেট")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            return "Sure sir, vibrate করলাম"
        }
        if (t.contains("ring") || t.contains("রিং মোড")) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.ringerMode = AudioManager.RINGER_MODE_NORMAL
            return "Sure sir, ring mode করলাম"
        }
        val isClose = closeWords.any { t.contains(it) }
        val isOpen = openWords.any { t.contains(it) }
        if (isClose) {
            // Android does not let one app force-close another; go home like assistants do.
            val svc = AylaAccessibilityService.instance
            if (svc == null || !svc.goHome()) goHome(ctx)
            return "Sure sir, বন্ধ করে home-এ এলাম"
        }
        if (isOpen) {
            var name = t
            for (w in openWords + listOf("করো", "please", "app", "অ্যাপ")) name = name.replace(w, " ")
            name = name.replace(Regex("\\s+"), " ").trim()
            if (name.isEmpty()) return null
            val label = openAnyApp(ctx, name)
            return if (label != null) "Sure sir, $label open করছি"
            else "sir, $name নামে কোনো অ্যাপ পাইনি"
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
            "chrome" to "com.android.chrome", "camera" to "", "ক্যামেরা" to "",
            "ইনস্টাগ্রাম" to "com.instagram.android", "instagram" to "com.instagram.android",
            "মেসেঞ্জার" to "com.facebook.orca", "messenger" to "com.facebook.orca",
            "টেলিগ্রাম" to "org.telegram.messenger", "telegram" to "org.telegram.messenger",
            "ম্যাপস" to "com.google.android.apps.maps", "maps" to "com.google.android.apps.maps",
            "গ্যালারি" to "com.miui.gallery", "gallery" to "com.miui.gallery",
            "সেটিংস" to "com.android.settings", "settings" to "com.android.settings"
        )
        aliases[name]?.let { pkg ->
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
                return name.replaceFirstChar { it.uppercase() }
            }
            if (name == "whatsapp" || name == "হোয়াটসঅ্যাপ") {
                val i2 = ctx.packageManager.getLaunchIntentForPackage("com.whatsapp")
                if (i2 != null) {
                    i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i2); return "WhatsApp"
                }
            }
        }
        // Search every installed launcher app by its visible name.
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
            if (d < bestScore && d <= 2) {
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
