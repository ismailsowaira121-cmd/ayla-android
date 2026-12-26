package com.ayla.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.os.BatteryManager
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.app.AlarmManager
import android.os.SystemClock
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
    private var ttsReady = false
    private var pendingSpeak: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var listening = false
    private var awaitingUntil = 0L
    private var lastHandledAt = 0L
    private var torchOn = false
    private var verifiedUntil = 0L
    private var verifying = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var usingOnDevice = false
    private var consecutiveErrors = 0
    private var lastStartAt = 0L
    private var suppressErrorUntil = 0L
    private var langOverride: String? = null
    @Volatile private var speaking = false

    companion object {
        @Volatile var isRunning = false
        const val ACTION_STOP = "com.ayla.assistant.WAKE_STOP"
    }

    // Only ONE restart may be pending at a time. The old code scheduled a
    // restart from onError AND from onPartialResults/onResults, so cancelling
    // after a wake word produced two startListening calls ~350ms apart.
    // That rapid loop is what triggers error 10 (ERROR_TOO_MANY_REQUESTS).
    private val restartRunnable = Runnable { startListening() }
    @Volatile private var screenOn = true
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    if (batteryMode() == "balanced") {
                        // Battery saving: pause listening while screen is off.
                        handler.removeCallbacks(restartRunnable)
                        cancelRecognizer()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    if (running) scheduleRestart(600)
                }
            }
        }
    }
    private fun batteryMode(): String =
        getSharedPreferences("ayla", MODE_PRIVATE)
            .getString("wake_battery_mode", "balanced") ?: "balanced"
    private fun batteryPercent(): Int {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }
    private val watchdogRunnable = Runnable {
        if (running && listening) {
            // Recognizer went silent without results/error (server disconnect).
            listening = false
            recordError("recognizer আটকে গেছে, আবার চালু করছি")
            recreateRecognizer()
            scheduleRestart(1500)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Lang.current(this) // migrate old Hindi value to Bangla once
        tts = TextToSpeech(this, this)
        startAsForeground()
        // No continuous wake lock in Balanced mode (battery saving);
        // only Always mode holds it so screen-off wake can work.
        if (batteryMode() == "always") acquireWakeLock()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            screenOn = pm.isInteractive
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            })
        } catch (e: Exception) { }
        running = true
        isRunning = true
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putBoolean("wake_running", true)
            .putLong("wake_started_at", System.currentTimeMillis()).apply()
        val available = SpeechRecognizer.isRecognitionAvailable(this) ||
            (Build.VERSION.SDK_INT >= 31 &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
        if (available && createRecognizer()) {
            scheduleRestart(600)
        } else {
            speak(Lang.pick(this, "sir, এই ফোনে ভয়েস শোনার ব্যবস্থা পাইনি", "Sir, voice recognition is not available on this phone"))
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("ayla", MODE_PRIVATE).edit()
                .putBoolean("wake_on", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        if (running && !listening && !verifying) scheduleRestart(500)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // HyperOS swiping AYLA away must not kill Hey AYLA for good:
        // ask the system to restart the service shortly after.
        val wakeOn = getSharedPreferences("ayla", MODE_PRIVATE)
            .getBoolean("wake_on", false)
        if (wakeOn) {
            try {
                val restart = PendingIntent.getService(
                    this, 71, Intent(this, WakeWordService::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 3000, restart)
            } catch (e: Exception) { }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        isRunning = false
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putBoolean("wake_running", false).apply()
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenReceiver) } catch (e: Exception) { }
        destroyRecognizer()
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (e: Exception) { }
        wakeLock = null
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            val lang = Lang.current(this)
            Personality.modes.forEach { m -> Personality.applyVoice(tts, m, Lang.BANGLA); Personality.applyVoice(tts, m, Lang.ENGLISH) }
            Personality.applyVoice(tts, Personality.current(this), lang)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { speaking = true }
                override fun onDone(id: String?) {
                    speaking = false
                    // Listen again right after AYLA finishes speaking, so the
                    // command window is not eaten by her own voice.
                    if (running && !verifying) scheduleRestart(350)
                }
                @Deprecated("deprecated") override fun onError(id: String?) {
                    speaking = false
                    if (running && !verifying) scheduleRestart(600)
                }
            })
            pendingSpeak?.let { pendingSpeak = null; speak(it) }
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "AYLA:WakeWord").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) { }
    }

    private fun hasMicPermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun recordError(text: String) {
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putString("wake_last_error", text).apply()
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!running) return
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delayMs)
    }

    private fun cancelRecognizer() {
        // cancel() usually fires onError(ERROR_CLIENT); that error is ours,
        // not a real failure, so ignore errors briefly after cancelling.
        suppressErrorUntil = System.currentTimeMillis() + 1500
        try { recognizer?.cancel() } catch (e: Exception) { }
        listening = false
    }

    private fun destroyRecognizer() {
        suppressErrorUntil = System.currentTimeMillis() + 1500
        try { recognizer?.cancel() } catch (e: Exception) { }
        try { recognizer?.destroy() } catch (e: Exception) { }
        recognizer = null
        listening = false
    }

    private fun createRecognizer(): Boolean {
        destroyRecognizer()
        // Prefer the on-device recognizer: it has no server quota, so the
        // continuous wake-word loop cannot hit error 10 (too many requests).
        // If its Bengali language pack is missing we get error 12/13 once and
        // fall back to Google's online service (see onError).
        val prefs = getSharedPreferences("ayla", MODE_PRIVATE)
        val onDeviceFailedAt = prefs.getLong("wake_ondevice_failed_at", 0L)
        val retryOnDevice =
            System.currentTimeMillis() - onDeviceFailedAt > 24 * 60 * 60 * 1000L
        usingOnDevice = false
        if (Build.VERSION.SDK_INT >= 31 && retryOnDevice &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            recognizer = try {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
                    .also { usingOnDevice = true }
            } catch (e: Exception) { null }
        }
        if (recognizer == null) {
            usingOnDevice = false
            recognizer = try {
                SpeechRecognizer.createSpeechRecognizer(this, ComponentName(
                    "com.google.android.googlequicksearchbox",
                    "com.google.android.voicesearch.serviceapi.GoogleRecognitionService"))
            } catch (e: Exception) {
                try { SpeechRecognizer.createSpeechRecognizer(this) }
                catch (e2: Exception) { null }
            }
        }
        recognizer?.setRecognitionListener(listener)
        return recognizer != null
    }

    private fun recreateRecognizer() {
        if (!createRecognizer()) scheduleRestart(5000)
    }

    private fun backoff(baseMs: Long, capMs: Long): Long {
        val shift = minOf(maxOf(consecutiveErrors - 1, 0), 4)
        return minOf(baseMs shl shift, capMs)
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
        val stopIntent = PendingIntent.getService(
            this, 72,
            Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification: Notification = Notification.Builder(this, channelId)
            .setContentTitle(Lang.pick(this, "AYLA শুনছে", "AYLA is listening"))
            .setContentText(Lang.pick(this, "বলো: Hey AYLA", "Say: Hey AYLA"))
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(
                null, Lang.pick(this, "বন্ধ করো", "Stop"), stopIntent).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(7, notification)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { listening = true }
        override fun onBeginningOfSpeech() { consecutiveErrors = 0 }
        override fun onRmsChanged(rmsdB: Float) { }
        override fun onBufferReceived(buffer: ByteArray?) { }
        override fun onEndOfSpeech() { /* keep listening=true until results/error */ }
        override fun onError(error: Int) {
            handler.removeCallbacks(watchdogRunnable)
            listening = false
            if (!running) return
            if (System.currentTimeMillis() < suppressErrorUntil) return
            recordError("error " + error + " (" + errorName(error) + ")")
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Normal silence. Restart gently, never in a tight loop.
                    consecutiveErrors = 0
                    scheduleRestart(1600) // duty-cycle: less battery, no tight loop
                }
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> {
                    // Error 10: Google throttled us for restarting too often.
                    // Recreate the recognizer and cool down properly.
                    consecutiveErrors++
                    recreateRecognizer()
                    scheduleRestart(backoff(12000, 60000))
                }
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                SpeechRecognizer.ERROR_SERVER,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    consecutiveErrors++
                    recreateRecognizer()
                    scheduleRestart(backoff(3000, 60000))
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    consecutiveErrors++
                    if (consecutiveErrors >= 2) recreateRecognizer()
                    else cancelRecognizer()
                    scheduleRestart(backoff(2000, 15000))
                }
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO -> {
                    consecutiveErrors++
                    recreateRecognizer()
                    scheduleRestart(backoff(2000, 30000))
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    if (!hasMicPermission()) {
                        getSharedPreferences("ayla", MODE_PRIVATE).edit()
                            .putBoolean("wake_on", false).apply()
                        recordError("মাইকের অনুমতি নেই sir, Settings থেকে Allow করো")
                        stopSelf()
                    } else {
                        // Permission is granted; mic may be held by another app.
                        consecutiveErrors++
                        recreateRecognizer()
                        scheduleRestart(backoff(5000, 30000))
                    }
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    if (usingOnDevice) {
                        // No Bengali pack on-device: use Google online instead.
                        getSharedPreferences("ayla", MODE_PRIVATE).edit()
                            .putLong("wake_ondevice_failed_at",
                                System.currentTimeMillis()).apply()
                        consecutiveErrors = 0
                        recreateRecognizer()
                        scheduleRestart(800)
                    } else if (langOverride == null) {
                        // Saved language pack missing: try close variant, then other language.
                        langOverride = if (Lang.isEnglish(this@WakeWordService)) "en-GB" else "bn-IN"
                        recreateRecognizer()
                        scheduleRestart(800)
                    } else if (langOverride == "bn-IN" || langOverride == "en-GB") {
                        langOverride = if (Lang.isEnglish(this@WakeWordService)) "bn-BD" else "en-US"
                        recreateRecognizer()
                        scheduleRestart(800)
                    } else {
                        consecutiveErrors++
                        scheduleRestart(backoff(10000, 60000))
                    }
                }
                else -> {
                    consecutiveErrors++
                    recreateRecognizer()
                    scheduleRestart(backoff(3000, 30000))
                }
            }
        }
        override fun onResults(results: Bundle?) {
            handler.removeCallbacks(watchdogRunnable)
            listening = false
            consecutiveErrors = 0
            val texts = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            if (texts.isNotEmpty()) {
                getSharedPreferences("ayla", MODE_PRIVATE).edit()
                    .putString("wake_last_heard", texts[0])
                    .putLong("wake_last_heard_at", System.currentTimeMillis())
                    .putString("wake_last_error", "").apply()
            }
            var handled = false
            for (text in texts) {
                if (process(text)) { handled = true; break }
            }
            if (running) scheduleRestart(if (handled) 1800 else 900)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val texts = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            if (texts.isNotEmpty() && texts[0].isNotBlank()) {
                getSharedPreferences("ayla", MODE_PRIVATE).edit()
                    .putString("wake_last_heard", texts[0])
                    .putLong("wake_last_heard_at", System.currentTimeMillis()).apply()
            }
            if (System.currentTimeMillis() < awaitingUntil) return
            for (text in texts) {
                val t = normalize(text)
                if (findWake(t) != null || findModeWake(t) != null) {
                    if (process(text)) {
                        cancelRecognizer()
                        if (running) scheduleRestart(1800)
                    }
                    break
                }
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) { }
    }

    private fun errorName(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
        SpeechRecognizer.ERROR_NETWORK -> "network"
        SpeechRecognizer.ERROR_AUDIO -> "audio"
        SpeechRecognizer.ERROR_SERVER -> "server"
        SpeechRecognizer.ERROR_CLIENT -> "client"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
        SpeechRecognizer.ERROR_NO_MATCH -> "no match"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "permission নেই"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "বেশি request, একটু অপেক্ষা করছি"
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "server disconnected"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "language supported না"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "language pack নেই"
        else -> "অজানা"
    }

    private fun startListening() {
        if (!running || listening || verifying) return
        if (batteryMode() == "balanced" && !screenOn) return // resumes on screen on
        val lowStop = getSharedPreferences("ayla", MODE_PRIVATE)
            .getBoolean("wake_low_battery_stop", true)
        if (lowStop && batteryPercent() in 1..19) {
            recordError("ব্যাটারি ২০%-এর নিচে sir, battery বাঁচাতে Hey AYLA থামানো আছে")
            scheduleRestart(5 * 60 * 1000L)
            return
        }
        if (speaking) { scheduleRestart(700); return }
        if (!hasMicPermission()) {
            getSharedPreferences("ayla", MODE_PRIVATE).edit()
                .putBoolean("wake_on", false).apply()
            recordError("মাইকের অনুমতি নেই sir, Settings থেকে Allow করো")
            stopSelf()
            return
        }
        // Never start sessions back-to-back; spacing prevents error 10.
        val sinceLast = System.currentTimeMillis() - lastStartAt
        if (sinceLast < 1200) {
            scheduleRestart(1200 - sinceLast)
            return
        }
        if (recognizer == null && !createRecognizer()) {
            scheduleRestart(5000)
            return
        }
        val prefs = getSharedPreferences("ayla", MODE_PRIVATE)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                langOverride ?: Lang.recognizerLang(this@WakeWordService))
            putStringArrayListExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                Lang.additionalLangs(this@WakeWordService))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            // Prefer offline/on-device recognition when a pack exists;
            // falls back to online. Avoids server quota (error 10).
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            // Longer sessions = fewer restarts = no throttling. Partial
            // results still trigger the wake word immediately.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 8000)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500)
        }
        try {
            recognizer?.startListening(intent)
            listening = true
            lastStartAt = System.currentTimeMillis()
            handler.removeCallbacks(watchdogRunnable)
            handler.postDelayed(watchdogRunnable, 25000)
        } catch (e: Exception) {
            listening = false
            consecutiveErrors++
            recreateRecognizer()
            scheduleRestart(backoff(2000, 30000))
        }
    }

    private fun normalize(raw: String): String {
        var t = raw.lowercase().trim()
        val fixes = listOf(
            "ফেইসবুক" to "ফেসবুক", "ফেস বুক" to "ফেসবুক", "face book" to "facebook",
            "হোয়াটস অ্যাপ" to "হোয়াটসঅ্যাপ", "হোয়াটস্যাপ" to "হোয়াটসঅ্যাপ",
            "whats app" to "whatsapp", "you tube" to "youtube", "ইউ টিউব" to "ইউটিউব",
            "জি মেইল" to "জিমেইল", "খুলো" to "খোলো", "খুলুন" to "খোলো",
            "ওপেন করো" to "খোলো", "open করো" to "খোলো", "ওপেন" to "খোলো"
        )
        for ((a, b) in fixes) t = t.replace(a, b)
        return t.replace(Regex("[।,.!?]"), "").replace(Regex("\\s+"), " ").trim()
    }

    // "Hey JARVIS" / "হেই ভেনম" wakes straight into that mode.
    private fun findModeWake(t: String): Pair<AylaMode, String>? {
        for (mode in Personality.modes) {
            if (mode.id == "ayla") continue
            for (alias in mode.aliases) {
                for (prefix in listOf("hey ", "hi ", "hello ", "হেই ", "হে ", "এই ")) {
                    val wake = prefix + alias
                    val idx = t.indexOf(wake)
                    if (idx >= 0) return mode to
                        t.substring(idx + wake.length).trim()
                }
            }
        }
        return null
    }

    private fun chime() {
        val on = getSharedPreferences("ayla", MODE_PRIVATE)
            .getBoolean("wake_chime", true)
        if (!on) return
        try {
            val tg = android.media.ToneGenerator(
                android.media.AudioManager.STREAM_NOTIFICATION, 60)
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 140)
            handler.postDelayed({ try { tg.release() } catch (e: Exception) { } }, 400)
        } catch (e: Exception) { }
    }

    private fun findWake(t: String): Pair<String, String>? {
        val wakes = listOf(
            "hey ayla", "hi ayla", "hello ayla", "hey aila", "hi aila",
            "হেই আয়লা", "হে আয়লা", "এই আয়লা", "হ্যালো আয়লা", "ও আয়লা",
            "হেই আইলা", "হে আইলা", "এই আইলা", "হ্যালো আইলা", "ও আইলা",
            "হেই আলা", "হে আলা", "hey ala", "হেইলা", "এইলা",
            "হেই আয় লা", "হেই আই লা", "hey ay la", "hey aila"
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

        var command: String
        if (now < awaitingUntil) {
            command = t
        } else {
            val modeWake = findModeWake(t)
            if (modeWake != null) {
                Personality.set(this, modeWake.first)
                command = modeWake.second
                if (command.isEmpty()) {
                    lastHandledAt = now
                    awaitingUntil = now + 15000
                    chime()
                    speak(Personality.greeting(modeWake.first, Lang.current(this)))
                    return true
                }
            } else {
                val wake = findWake(t) ?: return false
                command = wake.second
            }
        }

        lastHandledAt = now
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putLong("wake_last_wake_at", now).apply()
        // Owner-voice gate is opt-in (Settings toggle, default OFF) and never
        // blocks the wake reply itself: "Hey AYLA" always answers at once.
        // It only guards an actual command, with spoken feedback.
        val gateOn = getSharedPreferences("ayla", MODE_PRIVATE)
            .getBoolean("owner_gate_on", false)
        if (gateOn && command.isNotEmpty() && command != "শোনো" &&
            VoiceProfile.isEnrolled(this) && now > verifiedUntil && !verifying) {
            verifying = true
            cancelRecognizer()
            speak(Lang.pick(this, "sir, voice যাচাই করছি। বলো: Hey AYLA", "Sir, verifying your voice. Say: Hey AYLA"))
            handler.postDelayed({
                Thread {
                    val ok = VoiceProfile.verify(this)
                    handler.post {
                        verifying = false
                        if (ok) {
                            verifiedUntil = System.currentTimeMillis() + 5 * 60 * 1000
                            if (command.isEmpty()) {
                                awaitingUntil = System.currentTimeMillis() + 12000
                                speak(Lang.pick(this, "চিনেছি sir, বলো শুনছি", "Recognized you, sir. I am listening"))
                            } else {
                                execute(command)
                            }
                        } else {
                            speak(Lang.pick(this, "দুঃখিত, এই voice আমি চিনি না। শুধু sir-এর command নেব।", "Sorry, I do not recognize this voice. I only take sir's commands."))
                        }
                        if (running) scheduleRestart(1600)
                    }
                }.start()
            }, 2200)
            return true
        }
        if (command.isEmpty() || command == "শোনো" || command == "শুনছো" || command == "listen") {
            awaitingUntil = now + 15000
            chime()
            speak(Personality.listenLine(Personality.current(this), Lang.current(this)))
            return true
        }
        awaitingUntil = 0L
        execute(command)
        return true
    }

    private fun execute(command: String) {
        Commands.handle(AylaAccessibilityService.instance ?: this, command)?.let { speak(it); return }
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
                speak(if (openFirst(pkgs)) Lang.pick(this, "Sure sir, open করছি", "Sure sir, opening it") else Lang.pick(this, "অ্যাপটা পাইনি sir", "I could not find that app, sir"))
                return
            }
        }

        val reply: String? = when {
            command.contains("facebook") || command.contains("ফেসবুক") ->
                if (openFirst(listOf("com.facebook.katana"))) Lang.pick(this, "Sure sir, Facebook open করছি", "Sure sir, opening Facebook")
                else Lang.pick(this, "Facebook এই ফোনে পাইনি sir", "Facebook is not on this phone, sir")
            command.contains("youtube") || command.contains("ইউটিউব") ->
                if (openFirst(listOf("com.google.android.youtube"))) Lang.pick(this, "Sure sir, YouTube open করছি", "Sure sir, opening YouTube")
                else Lang.pick(this, "YouTube এই ফোনে পাইনি sir", "YouTube is not on this phone, sir")
            command.contains("whatsapp") || command.contains("হোয়াটসঅ্যাপ") ->
                if (openFirst(listOf("com.whatsapp.w4b", "com.whatsapp"))) Lang.pick(this, "Sure sir, WhatsApp open করছি", "Sure sir, opening WhatsApp")
                else Lang.pick(this, "WhatsApp এই ফোনে পাইনি sir", "WhatsApp is not on this phone, sir")
            command.contains("gmail") || command.contains("জিমেইল") ->
                if (openFirst(listOf("com.google.android.gm"))) Lang.pick(this, "Sure sir, Gmail open করছি", "Sure sir, opening Gmail")
                else Lang.pick(this, "Gmail এই ফোনে পাইনি sir", "Gmail is not on this phone, sir")
            command.contains("ক্যামেরা") || command.contains("camera") -> {
                try {
                    launch(Intent("android.media.action.IMAGE_CAPTURE"))
                    Lang.pick(this, "Sure sir, ক্যামেরা open করছি", "Sure sir, opening Camera")
                } catch (e: Exception) { Lang.pick(this, "ক্যামেরা খোলা গেল না sir", "Could not open Camera, sir") }
            }
            command.contains("সেটিংস") || command.contains("settings") -> {
                launch(Intent(android.provider.Settings.ACTION_SETTINGS))
                Lang.pick(this, "Sure sir, সেটিংস open করছি", "Sure sir, opening Settings")
            }
            command.contains("wifi") || command.contains("ওয়াইফাই") -> {
                launch(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
                Lang.pick(this, "Sure sir, Wi-Fi settings open করছি", "Sure sir, opening Wi-Fi settings")
            }
            command.contains("bluetooth") || command.contains("ব্লুটুথ") -> {
                launch(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                Lang.pick(this, "Sure sir, Bluetooth settings open করছি", "Sure sir, opening Bluetooth settings")
            }
            command.contains("ম্যাপ") || command.contains("maps") -> {
                try {
                    launch(Intent(Intent.ACTION_VIEW,
                        Uri.parse("geo:0,0?q=" + Uri.encode(command))))
                    Lang.pick(this, Lang.pick(this, "Sure sir, Maps open করছি", "Sure sir, opening Maps"), "Sure sir, opening Maps")
                } catch (e: Exception) { Lang.pick(this, "Maps খোলা গেল না sir", "Could not open Maps, sir") }
            }
            command.contains("টর্চ") || command.contains("ফ্ল্যাশ") || command.contains("torch") -> {
                try {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    torchOn = !torchOn
                    cm.setTorchMode(cm.cameraIdList[0], torchOn)
                    if (torchOn) Lang.pick(this, "Sure sir, টর্চ জ্বালালাম", "Sure sir, torch on") else Lang.pick(this, "Sure sir, টর্চ বন্ধ করলাম", "Sure sir, torch off")
                } catch (e: Exception) { Lang.pick(this, "টর্চ চালু করা গেল না sir", "Could not turn on the torch, sir") }
            }
            command.contains("ব্যাটারি") || command.contains("battery") -> {
                val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
                Lang.pick(this, "sir, ব্যাটারি ", "Sir, battery is ") +
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) +
                    Lang.pick(this, "%", " percent")
            }
            command.contains("কয়টা") || command.contains("সময়") || command.contains("time") ->
                Lang.pick(this, "sir, এখন সময় ", "Sir, the time is ") +
                    SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            command.contains("তারিখ") || command.contains("আজ কী বার") ->
                Lang.pick(this, "sir, আজ ", "Sir, today is ") +
                    SimpleDateFormat("EEEE, d MMMM yyyy",
                        if (Lang.isEnglish(this)) Locale.ENGLISH else Locale("bn", "BD")).format(Date())
            command.contains("হ্যালো") || command.contains("hello") || command.contains("সালাম") ->
                Personality.greeting(Personality.current(this), Lang.current(this))
            command.contains("তোমার নাম") || command.contains("নাম কী") ->
                Lang.pick(this,
                    "আমি AYLA 2.3, এখন " + Personality.current(this).label + " mode-এ আছি sir।",
                    "I am AYLA 2.0, currently in " + Personality.current(this).label + " mode, sir.")
            else -> null
        }

        if (reply != null) {
            speak(reply)
            return
        }

        val key = Gemini.cleanKey(prefs.getString("gemini_key", "") ?: "")
        if (key.isEmpty()) {
            speak(Lang.pick(this, "sir, এই কমান্ডটা বুঝিনি। AYLA অ্যাপে Gemini key বসালে উত্তর দিতে পারব।", "Sir, I did not understand that command. Add a Gemini key in the AYLA app and I can answer."))
            return
        }
        speak(Lang.pick(this, "ভাবছি sir", "Thinking, sir"))
        Thread {
            val answer = askGemini(key, command)
            handler.post { speak(answer) }
        }.start()
    }

    // Android 14+ blocks activity launches from a background service.
    // The accessibility service context is exempt; if it is off, fall back
    // to a full-screen-intent notification the user can tap.
    private fun launch(intent: Intent): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ctx: Context = AylaAccessibilityService.instance ?: this
        return try {
            ctx.startActivity(intent)
            true
        } catch (e: Exception) {
            try {
                val channelId = "ayla_launch"
                val manager = getSystemService(NotificationManager::class.java)
                manager.createNotificationChannel(NotificationChannel(
                    channelId, "AYLA open app", NotificationManager.IMPORTANCE_HIGH))
                val pending = PendingIntent.getActivity(
                    this, (System.currentTimeMillis() % 100000).toInt(), intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val n = Notification.Builder(this, channelId)
                    .setContentTitle(Lang.pick(this, "AYLA app খুলছে", "AYLA is opening the app"))
                    .setContentText(Lang.pick(this, "খুলতে tap করো sir", "Tap to open, sir"))
                    .setSmallIcon(R.drawable.ic_launcher)
                    .setContentIntent(pending)
                    .setFullScreenIntent(pending, true)
                    .setAutoCancel(true)
                    .build()
                manager.notify(88, n)
                true
            } catch (e2: Exception) { false }
        }
    }

    private fun openFirst(pkgs: List<String>): Boolean {
        for (pkg in pkgs) {
            val intent = packageManager.getLaunchIntentForPackage(pkg) ?: continue
            return launch(intent)
        }
        return false
    }

    private fun askGemini(key: String, prompt: String): String =
        Gemini.ask(this, key, prompt)

    private fun speak(text: String) {
        if (!ttsReady) { pendingSpeak = text; return }
        speaking = true
        cancelRecognizer()
        try { tts?.stop() } catch (e: Exception) { }
        Personality.applyVoice(tts, Personality.current(this), Lang.current(this))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla-wake")
    }
}
