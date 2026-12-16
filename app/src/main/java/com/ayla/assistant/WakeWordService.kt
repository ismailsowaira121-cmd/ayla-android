package com.ayla.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var listening = false
    private var awaitingUntil = 0L
    private var lastHandledAt = 0L
    private var torchOn = false
    private var verifiedUntil = 0L
    private var verifying = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        startAsForeground()
        running = true
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(this, ComponentName(
                    "com.google.android.googlequicksearchbox",
                    "com.google.android.voicesearch.serviceapi.GoogleRecognitionService"))
            } catch (e: Exception) {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
            recognizer?.setRecognitionListener(listener)
            handler.postDelayed({ startListening() }, 600)
        } else {
            speak("sir, এই ফোনে ভয়েস শোনার ব্যবস্থা পাইনি")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel() } catch (e: Exception) { }
        recognizer?.destroy()
        recognizer = null
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale("bn", "BD")
    }

    private fun startAsForeground() {
        val channelId = "ayla_wake"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "AYLA Hey AYLA", NotificationManager.IMPORTANCE_LOW)
        )
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle("AYLA শুনছে")
            .setContentText("বলো: Hey AYLA")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(7, notification)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { listening = true }
        override fun onBeginningOfSpeech() { }
        override fun onRmsChanged(rmsdB: Float) { }
        override fun onBufferReceived(buffer: ByteArray?) { }
        override fun onEndOfSpeech() { listening = false }
        override fun onError(error: Int) {
            listening = false
            getSharedPreferences("ayla", MODE_PRIVATE).edit()
                .putString("wake_last_error", "error " + error).apply()
            if (!running) return
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                getSharedPreferences("ayla", MODE_PRIVATE).edit()
                    .putBoolean("wake_on", false).apply()
                stopSelf()
                return
            }
            val delay = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1200L else 450L
            handler.postDelayed({ startListening() }, delay)
        }
        override fun onResults(results: Bundle?) {
            listening = false
            val texts = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            if (texts.isNotEmpty()) {
                getSharedPreferences("ayla", MODE_PRIVATE).edit()
                    .putString("wake_last_heard", texts[0])
                    .putString("wake_last_error", "").apply()
            }
            var handled = false
            for (text in texts) {
                if (process(text)) { handled = true; break }
            }
            if (running) handler.postDelayed({ startListening() }, if (handled) 1600 else 350)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val texts = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            for (text in texts) {
                val t = normalize(text)
                if (findWake(t) != null) {
                    if (process(text)) {
                        try { recognizer?.cancel() } catch (e: Exception) { }
                        listening = false
                        if (running) handler.postDelayed({ startListening() }, 1800)
                    }
                    break
                }
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) { }
    }

    private fun startListening() {
        if (!running || listening) return
        val prefs = getSharedPreferences("ayla", MODE_PRIVATE)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                prefs.getString("lang", "bn-BD") ?: "bn-BD")
            putStringArrayListExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                arrayListOf("en-US", "hi-IN", "bn-BD"))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900)
        }
        try {
            recognizer?.startListening(intent)
            listening = true
        } catch (e: Exception) {
            listening = false
            handler.postDelayed({ startListening() }, 1200)
        }
    }

    private fun normalize(raw: String): String {
        var t = raw.lowercase().trim()
        val fixes = listOf(
            "ফেইসবুক" to "ফেসবুক", "ফেস বুক" to "ফেসবুক", "face book" to "facebook",
            "হোয়াটস অ্যাপ" to "হোয়াটসঅ্যাপ", "হোয়াটস্যাপ" to "হোয়াটসঅ্যাপ",
            "whats app" to "whatsapp", "you tube" to "youtube", "ইউ টিউব" to "ইউটিউব",
            "জি মেইল" to "জিমেইল", "খুলো" to "খোলো", "খুলুন" to "খোলো",
            "ওপেন করো" to "খোলো", "open করো" to "খোলো"
        )
        for ((a, b) in fixes) t = t.replace(a, b)
        return t.replace(Regex("[।,.!?]"), "").replace(Regex("\\s+"), " ").trim()
    }

    private fun findWake(t: String): Pair<String, String>? {
        val wakes = listOf(
            "hey ayla", "hi ayla", "hello ayla", "hey ala", "hey allah",
            "হেই আয়লা", "হে আয়লা", "এই আয়লা", "হ্যালো আয়লা",
            "হেই আল্লাহ", "হেই আলা", "হেইলা", "এইলা",
            "আয়লা", "আইলা", "আয় লা", "হে আইলা", "ayla", "aila", "ay la", "hey aila", "heila", "isla"
        )
        for (wake in wakes) {
            val index = t.indexOf(wake)
            if (index >= 0) {
                return wake to t.substring(index + wake.length).trim()
            }
        }
        return null
    }

    private fun commandWordIn(t: String): Boolean {
        return listOf(
            "facebook", "ফেসবুক", "youtube", "ইউটিউব", "whatsapp", "হোয়াটসঅ্যাপ",
            "gmail", "জিমেইল", "ক্যামেরা", "টর্চ", "ব্যাটারি", "সময়", "তারিখ"
        ).any { t.contains(it) }
    }

    private fun process(rawText: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastHandledAt < 2500) return false
        val t = normalize(rawText)
        if (t.isEmpty()) return false

        val command: String
        if (now < awaitingUntil) {
            command = t
        } else {
            val wake = findWake(t) ?: return false
            command = wake.second
        }

        lastHandledAt = now
        if (VoiceProfile.isEnrolled(this) && now > verifiedUntil && !verifying) {
            verifying = true
            try { recognizer?.cancel() } catch (e: Exception) { }
            listening = false
            speak("sir, voice যাচাই করছি। বলো: Hey AYLA")
            handler.postDelayed({
                Thread {
                    val ok = VoiceProfile.verify(this)
                    handler.post {
                        verifying = false
                        if (ok) {
                            verifiedUntil = System.currentTimeMillis() + 5 * 60 * 1000
                            if (command.isEmpty()) {
                                awaitingUntil = System.currentTimeMillis() + 12000
                                speak("চিনেছি sir, বলো শুনছি")
                            } else {
                                execute(command)
                            }
                        } else {
                            speak("দুঃখিত, এই voice আমি চিনি না। শুধু sir-এর command নেব।")
                        }
                        if (running) handler.postDelayed({ startListening() }, 1600)
                    }
                }.start()
            }, 2200)
            return true
        }
        if (command.isEmpty() || command == "শোনো" || command == "শুনছো") {
            awaitingUntil = now + 12000
            speak("বলো sir, শুনছি")
            return true
        }
        awaitingUntil = 0L
        execute(command)
        return true
    }

    private fun execute(command: String) {
        Commands.handle(this, command)?.let { speak(it); return }
        val prefs = getSharedPreferences("ayla", MODE_PRIVATE)
        val custom = prefs.getString("custom_cmds", "") ?: ""
        for (line in custom.split("\n")) {
            val parts = line.split("=")
            if (parts.size == 2 && normalize(parts[0]).isNotEmpty() &&
                command.contains(normalize(parts[0]))) {
                val app = parts[1].trim()
                val pkgs = when (app) {
                    "facebook" -> listOf("com.facebook.katana")
                    "youtube" -> listOf("com.google.android.youtube")
                    "whatsapp" -> listOf("com.whatsapp.w4b", "com.whatsapp")
                    "gmail" -> listOf("com.google.android.gm")
                    else -> listOf(app)
                }
                speak(if (openFirst(pkgs)) "Sure sir, open করছি" else "অ্যাপটা পাইনি sir")
                return
            }
        }

        val reply: String? = when {
            command.contains("facebook") || command.contains("ফেসবুক") ->
                if (openFirst(listOf("com.facebook.katana"))) "Sure sir, Facebook open করছি"
                else "Facebook এই ফোনে পাইনি sir"
            command.contains("youtube") || command.contains("ইউটিউব") ->
                if (openFirst(listOf("com.google.android.youtube"))) "Sure sir, YouTube open করছি"
                else "YouTube এই ফোনে পাইনি sir"
            command.contains("whatsapp") || command.contains("হোয়াটসঅ্যাপ") ->
                if (openFirst(listOf("com.whatsapp.w4b", "com.whatsapp"))) "Sure sir, WhatsApp open করছি"
                else "WhatsApp এই ফোনে পাইনি sir"
            command.contains("gmail") || command.contains("জিমেইল") ->
                if (openFirst(listOf("com.google.android.gm"))) "Sure sir, Gmail open করছি"
                else "Gmail এই ফোনে পাইনি sir"
            command.contains("ক্যামেরা") || command.contains("camera") -> {
                try {
                    startActivity(Intent("android.media.action.IMAGE_CAPTURE")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, ক্যামেরা open করছি"
                } catch (e: Exception) { "ক্যামেরা খোলা গেল না sir" }
            }
            command.contains("সেটিংস") || command.contains("settings") -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Sure sir, সেটিংস open করছি"
            }
            command.contains("wifi") || command.contains("ওয়াইফাই") -> {
                startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Sure sir, Wi-Fi settings open করছি"
            }
            command.contains("bluetooth") || command.contains("ব্লুটুথ") -> {
                startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Sure sir, Bluetooth settings open করছি"
            }
            command.contains("ম্যাপ") || command.contains("maps") -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("geo:0,0?q=" + Uri.encode(command)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Sure sir, Maps open করছি"
                } catch (e: Exception) { "Maps খোলা গেল না sir" }
            }
            command.contains("টর্চ") || command.contains("ফ্ল্যাশ") || command.contains("torch") -> {
                try {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    torchOn = !torchOn
                    cm.setTorchMode(cm.cameraIdList[0], torchOn)
                    if (torchOn) "Sure sir, টর্চ জ্বালালাম" else "Sure sir, টর্চ বন্ধ করলাম"
                } catch (e: Exception) { "টর্চ চালু করা গেল না sir" }
            }
            command.contains("ব্যাটারি") || command.contains("battery") -> {
                val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
                "sir, ব্যাটারি " +
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%"
            }
            command.contains("কয়টা") || command.contains("সময়") || command.contains("time") ->
                "sir, এখন সময় " +
                    SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            command.contains("তারিখ") || command.contains("আজ কী বার") ->
                "sir, আজ " +
                    SimpleDateFormat("EEEE, d MMMM yyyy", Locale("bn", "BD")).format(Date())
            command.contains("হ্যালো") || command.contains("hello") || command.contains("সালাম") ->
                "হ্যালো sir, আমি AYLA। কেমন আছো?"
            command.contains("তোমার নাম") || command.contains("নাম কী") ->
                "আমার নাম AYLA, তোমার ব্যক্তিগত AI সহকারী।"
            else -> null
        }

        if (reply != null) {
            speak(reply)
            return
        }

        val key = prefs.getString("gemini_key", "") ?: ""
        if (key.isEmpty()) {
            speak("sir, এই কমান্ডটা বুঝিনি। AYLA অ্যাপে Gemini key বসালে উত্তর দিতে পারব।")
            return
        }
        speak("ভাবছি sir")
        Thread {
            val answer = askGemini(key, command)
            handler.post { speak(answer) }
        }.start()
    }

    private fun openFirst(pkgs: List<String>): Boolean {
        for (pkg in pkgs) {
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                startActivity(intent)
                true
            } catch (e: Exception) {
                false
            }
        }
        return false
    }

    private fun askGemini(key: String, prompt: String): String {
        return try {
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/" +
                    "gemini-2.0-flash:generateContent?key=$key"
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.connectTimeout = 30000
            conn.readTimeout = 60000
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text",
                        "তুমি AYLA, sir-এর ব্যক্তিগত AI সহকারী। তাঁকে sir বলে ডাকবে, " +
                            "Mohammad নামে ডাকবে না। বাংলায় ছোট করে উত্তর দাও।"))))
                .put("contents", JSONArray().put(JSONObject()
                    .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val response = stream.bufferedReader().readText()
            JSONObject(response)
                .getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
                .getJSONObject(0).getString("text")
        } catch (e: Exception) {
            "sir, Gemini থেকে উত্তর পাইনি। ইন্টারনেট আর API key ঠিক আছে কিনা দেখো।"
        }
    }

    private fun speak(text: String) {
        tts?.language = Locale("bn", "BD")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla-wake")
    }
}
