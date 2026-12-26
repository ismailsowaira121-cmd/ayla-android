
package com.ayla.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.Handler
import android.os.Looper
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

data class Msg(val text: String, val mine: Boolean)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeak: String? = null
    private val messages = mutableStateListOf<Msg>()
    private val status = mutableStateOf("কথা বলতে মাইকে চাপ দাও, বা লিখে পাঠাও")
    private var torchOn = false
    private val modeState = mutableStateOf("ayla")
    // Continuous in-app conversation: tap mic once, AYLA keeps listening,
    // auto-recovers from recognizer errors/silence, pauses while she
    // speaks and resumes after. Tap mic again to stop manually.
    private val voiceOn = mutableStateOf(false)
    private var recognizer: SpeechRecognizer? = null
    private var recognizerBusy = false
    private var speakingNow = false
    private var voiceErrors = 0
    private var lastVoiceStartAt = 0L
    private val voiceHandler = Handler(Looper.getMainLooper())
    private val voiceRestart = Runnable { startVoiceSession() }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoice() else status.value = "মাইকের অনুমতি দরকার"
    }

    private val wakePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startWakeWord()
        else status.value = "Hey AYLA-র জন্য মাইকের অনুমতি দরকার"
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private fun startWakeWord() {
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putBoolean("wake_on", true).apply()
        ContextCompat.startForegroundService(
            this, Intent(this, WakeWordService::class.java))
        status.value = "Hey AYLA চালু হয়েছে — বলো: Hey AYLA, ফেসবুক খোলো"
    }

    private fun stopWakeWord() {
        getSharedPreferences("ayla", MODE_PRIVATE).edit()
            .putBoolean("wake_on", false).apply()
        stopService(Intent(this, WakeWordService::class.java))
        status.value = "Hey AYLA বন্ধ করা হয়েছে"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        Lang.current(this) // migrate old Hindi value to Bangla once
        modeState.value = Personality.current(this).id
        loadHistory()
        if (messages.isEmpty())
            messages.add(Msg(Personality.greeting(Personality.current(this), Lang.current(this)), false))
        setContent { AylaScreen() }
        if (intent?.getBooleanExtra("voice", false) == true) onMic()
        // If Hey AYLA was left ON, make sure the service is actually
        // running whenever sir opens the app (HyperOS may have killed it).
        if (getSharedPreferences("ayla", MODE_PRIVATE).getBoolean("wake_on", false) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) {
            try { ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java)) }
            catch (e: Exception) { }
        }
        if (intent?.getBooleanExtra("start_wake", false) == true &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) startWakeWord()
    }

    @Composable
    fun AylaScreen() {
        var input by remember { mutableStateOf("") }
        var showKey by remember { mutableStateOf(false) }
        var showMore by remember { mutableStateOf(false) }
        var keyInput by remember { mutableStateOf(savedKey()) }
        var cmdPhrase by remember { mutableStateOf("") }
        var cmdApp by remember { mutableStateOf("") }
        var pinInput by remember { mutableStateOf("") }
        var unlocked by remember { mutableStateOf(
            (getSharedPreferences("ayla", MODE_PRIVATE).getString("pin", "") ?: "").isEmpty()) }
        var lang by remember { mutableStateOf(Lang.current(this@MainActivity)) }
        var pendingLang by remember { mutableStateOf(lang) }
        var modeId by modeState
        val mode = Personality.byId(modeId)
        val accent = Color(mode.accent)
        val soft = Color(mode.soft)
        Column(
            Modifier.fillMaxSize().background(Color(0xFF050B18)).padding(start=16.dp,end=16.dp,top=96.dp,bottom=16.dp)
        ) {
            if (!unlocked) {
                Spacer(Modifier.height(80.dp))
                Text("🔒 AYLA লক করা", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(value = pinInput, onValueChange = { pinInput = it },
                    label = { Text("PIN দাও") }, modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                Button(onClick = {
                    val saved = getSharedPreferences("ayla", MODE_PRIVATE).getString("pin", "") ?: ""
                    if (pinInput == saved) { unlocked = true; status.value = "স্বাগতম sir" }
                    else status.value = "ভুল PIN"
                }, modifier = Modifier.fillMaxWidth()) { Text("খোলো") }
                Text(status.value, color = Color(0xFF80DEEA))
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("AYLA 2.3", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = accent)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showKey = !showKey }) { Text("⚙️ Settings", color = Color(0xFF80DEEA)) }
                TextButton(onClick = { messages.clear(); saveHistory(); status.value = "হিস্ট্রি মুছে দিলাম" }) { Text("🗑 History", color = Color(0xFF80DEEA)) }
            }
            PersonalityCore(mode)
            Text(mode.label + " MODE • AYLA 2.3", color = accent, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
            Text(if (Lang.isEnglishCode(lang)) "Language: English ✓ saved" else "ভাষা: বাংলা ✓ সেভ করা",
                color = Color.Gray, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Personality.modes.forEach { m ->
                    val selected = m.id == modeId
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) Color(m.accent) else Color(0xFF101B30),
                        modifier = Modifier.weight(1f).clickable {
                            Personality.set(this@MainActivity, m)
                            modeId = m.id
                            reply(Personality.greeting(m, Lang.current(this@MainActivity)))
                        }
                    ) {
                        Text(m.label, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                            color = if (selected) Color.Black else Color(m.soft),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (showKey) {
              Column(Modifier.heightIn(max = 560.dp)
                  .verticalScroll(rememberScrollState())) {
                Text("শুধু এই ৩টা ধাপ করো sir, বাকি সব নিচে।", color = Color(0xFF80DEEA), fontWeight = FontWeight.Bold)
                val pkgInfo = try { packageManager.getPackageInfo(packageName, 0) } catch (e: Exception) { null }
                Text("AYLA Build " + (pkgInfo?.versionCode ?: 7) +
                    " · version " + (pkgInfo?.versionName ?: "2.3"),
                    color = Color(0xFF80DEEA), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(if (Lang.isEnglishCode(lang)) "🔊 AI voices — tap to hear each one"
                    else "🔊 AI voice — চাপ দিলে শুনতে পাবে",
                    color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (Lang.isEnglishCode(lang))
                        "Each AI has its own voice in English and Bangla. Tap a name to hear it in the saved language."
                    else "প্রতিটা AI-র নিজস্ব voice, English আর বাংলায়। নামে চাপ দিলে সেভ করা ভাষায় শুনতে পাবে।",
                    color = Color.Gray, fontSize = 12.sp)
                Personality.modes.chunked(3).forEach { rowModes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowModes.forEach { m ->
                            Button(onClick = { speakAs(m, Personality.sampleLine(m, Lang.current(this@MainActivity))) },
                                modifier = Modifier.weight(1f)) {
                                Text("🔊 " + m.label, fontSize = 11.sp)
                            }
                        }
                    }
                }
                Button(onClick = {
                    try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("ধাপ ৩ — 📸 Screenshot permission (Accessibility → AYLA)")
                }
                Text("Screenshot, back, close command-এর জন্য একবার চালু করলেই হবে।",
                    color = Color.Gray, fontSize = 12.sp)
                Text("ধাপ ১ — শুধু আমার voice (Owner Voice)", color = Color.White,
                    fontWeight = FontWeight.Bold)
                Text("চালু করলে AYLA শুধু তোমার voice-এ command নেবে। " +
                    "বাটনে চাপ দিয়ে ৩ বার বলো: Hey AYLA, আমি sir (প্রতিবার ২ সেকেন্ড)",
                    color = Color.Gray, fontSize = 12.sp)
                Button(onClick = {
                    status.value = "তৈরি হও sir..."
                    Thread {
                        val ok = VoiceProfile.enroll(this@MainActivity) { n ->
                            runOnUiThread { status.value = "$n/৩ — এখন বলো: Hey AYLA, আমি sir" }
                        }
                        runOnUiThread {
                            status.value = if (ok)
                                "✅ তোমার voice সেভ হয়েছে। এখন শুধু তোমার voice-এ কাজ করবে।"
                            else "voice শুনতে পাইনি, mic permission দিয়ে আবার চেষ্টা করো"
                        }
                    }.start()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("🎙️ আমার voice সেভ করো")
                }
                TextButton(onClick = {
                    VoiceProfile.clear(this@MainActivity)
                    status.value = "Owner voice বন্ধ করা হয়েছে, এখন সবার voice-এ কাজ করবে"
                }) { Text("Owner voice বন্ধ করো", color = Color(0xFFFF8A80)) }
                Text("ধাপ ২ — Hey AYLA চালু করো (অ্যাপ বন্ধ থাকলেও শুনবে)", color = Color.White,
                    fontWeight = FontWeight.Bold)
                var wakeOn by remember { mutableStateOf(
                    getSharedPreferences("ayla", MODE_PRIVATE)
                        .getBoolean("wake_on", false)) }
                Button(onClick = {
                    if (wakeOn) {
                        stopWakeWord(); wakeOn = false
                    } else {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED) {
                            notificationPermissionLauncher.launch(
                                Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (ContextCompat.checkSelfPermission(this@MainActivity,
                                Manifest.permission.RECORD_AUDIO) ==
                                PackageManager.PERMISSION_GRANTED) {
                            startWakeWord(); wakeOn = true
                        } else {
                            wakePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (wakeOn) "Hey AYLA বন্ধ করো" else "Hey AYLA চালু করো")
                }
                Text("চালু থাকলে ওপরে AYLA শুনছে নোটিফিকেশন থাকবে। " +
                    "HyperOS-এ AYLA-র ব্যাটারি No restrictions করে দিও।",
                    color = Color.Gray, fontSize = 12.sp)
                val wakePrefs = getSharedPreferences("ayla", MODE_PRIVATE)
                val lastHeard = wakePrefs.getString("wake_last_heard", "") ?: ""
                val lastError = wakePrefs.getString("wake_last_error", "") ?: ""
                if (lastHeard.isNotEmpty())
                    Text("শেষ শোনা: $lastHeard", color = Color(0xFF80DEEA), fontSize = 12.sp)
                if (lastError.isNotEmpty())
                    Text("শেষ সমস্যা: $lastError", color = Color(0xFFFF8A80), fontSize = 12.sp)
                // Hey AYLA status card: screenshot this if wake word fails.
                val micOk = ContextCompat.checkSelfPermission(this@MainActivity,
                    Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val notifOk = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)
                val accessOk = AylaAccessibilityService.instance != null
                val heardAt = wakePrefs.getLong("wake_last_heard_at", 0L)
                val heardTime = if (heardAt > 0)
                    SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date(heardAt)) else "—"
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF101B30),
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Hey AYLA status", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Service চলছে: " + if (WakeWordService.isRunning) "হ্যাঁ ✅" else "না ❌",
                            color = Color(0xFF80DEEA), fontSize = 13.sp)
                        Text("Mic permission: " + if (micOk) "Allow ✅" else "নেই ❌" +
                            "  ·  Notification: " + if (notifOk) "Allow ✅" else "নেই ❌",
                            color = Color(0xFF80DEEA), fontSize = 13.sp)
                        Text("Battery No restrictions: " + if (batteryOk) "হ্যাঁ ✅" else "না ❌" +
                            "  ·  Accessibility: " + if (accessOk) "চালু ✅" else "বন্ধ ❌",
                            color = Color(0xFF80DEEA), fontSize = 13.sp)
                        Text("শেষ শোনা ($heardTime): " +
                            if (lastHeard.isEmpty()) "কিছু শোনেনি" else lastHeard,
                            color = Color(0xFF80DEEA), fontSize = 13.sp)
                        if (lastError.isNotEmpty())
                            Text("শেষ সমস্যা: $lastError", color = Color(0xFFFF8A80), fontSize = 13.sp)
                        var battMode by remember { mutableStateOf(
                            wakePrefs.getString("wake_battery_mode", "balanced") ?: "balanced") }
                        Text("Battery mode: " + when (battMode) {
                            "always" -> "Always (screen বন্ধ থাকলেও শুনবে, battery বেশি লাগবে)"
                            else -> "Balanced ✅ (screen চালু থাকলে শুনবে, battery কম লাগবে)"
                        }, color = Color(0xFF80DEEA), fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = {
                                battMode = "balanced"
                                wakePrefs.edit().putString("wake_battery_mode", "balanced").apply()
                                if (wakeOn) { stopWakeWord(); startWakeWord() }
                            }, modifier = Modifier.weight(1f)) {
                                Text((if (battMode == "balanced") "✓ " else "") + "Balanced", fontSize = 12.sp)
                            }
                            Button(onClick = {
                                battMode = "always"
                                wakePrefs.edit().putString("wake_battery_mode", "always").apply()
                                if (wakeOn) { stopWakeWord(); startWakeWord() }
                            }, modifier = Modifier.weight(1f)) {
                                Text((if (battMode == "always") "✓ " else "") + "Always", fontSize = 12.sp)
                            }
                        }
                        Text("ব্যাটারি ২০%-এর নিচে গেলে Hey AYLA নিজে থামবে, battery বাঁচাতে।",
                            color = Color.Gray, fontSize = 12.sp)
                        Text("Outside test: ১) উপরের সব ✅ কিনা দেখো  ২) Facebook খোলো  ৩) বলো: Hey AYLA  ৪) beep/উত্তর শুনে বলো: YouTube খোলো / home যাও / screenshot নাও",
                            color = Color.White, fontSize = 12.sp)
                        Text("কাজ না করলে এই status-এর screenshot পাঠাও sir।",
                            color = Color.Gray, fontSize = 12.sp)
                    }
                }
                Button(onClick = {
                    if (!wakeOn && micOk) { startWakeWord(); wakeOn = true }
                    reply(Lang.pick(this@MainActivity,
                        "sir, এখন home screen-এ যাও, তারপর বলো: Hey AYLA",
                        "Sir, go to the home screen now, then say: Hey AYLA"))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("🎙️ Hey AYLA test করো")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        try {
                            startActivity(Intent(
                                AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + packageName)))
                        } catch (e: Exception) {
                            try { startActivity(Intent(
                                AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                            catch (e2: Exception) { }
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Battery: No restrictions", fontSize = 12.sp) }
                    Button(onClick = {
                        // HyperOS autostart screen; fall back to app settings.
                        val auto = Intent().setClassName(
                            "com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity")
                        try { startActivity(auto) } catch (e: Exception) {
                            try { startActivity(Intent(
                                AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + packageName))) }
                            catch (e2: Exception) { }
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Autostart চালু করো", fontSize = 12.sp) }
                }
                var gateOn by remember { mutableStateOf(
                    wakePrefs.getBoolean("owner_gate_on", false)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("শুধু আমার voice-এ command (বন্ধ থাকলে সবার voice-এ চলবে)",
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = gateOn, onCheckedChange = {
                        gateOn = it
                        wakePrefs.edit().putBoolean("owner_gate_on", it).apply()
                        status.value = if (it)
                            "শুধু তোমার voice-এ command নেবে sir"
                        else "সবার voice-এ command নেবে sir"
                    })
                }
                var chimeOn by remember { mutableStateOf(
                    wakePrefs.getBoolean("wake_chime", true)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Hey AYLA শুনলে ছোট beep শব্দ",
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = chimeOn, onCheckedChange = {
                        chimeOn = it
                        wakePrefs.edit().putBoolean("wake_chime", it).apply()
                    })
                }
                TextButton(onClick = { showMore = !showMore }) { Text(if (showMore) "আরও setting বন্ধ করো" else "আরও setting (key, PIN, ভাষা) ▾", color = Color(0xFF80DEEA)) }
                if (showMore) {
                var showKeyText by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = keyInput, onValueChange = { keyInput = it },
                    label = { Text("Gemini API key (ফোনেই থাকবে)") },
                    singleLine = true,
                    visualTransformation = if (showKeyText) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    trailingIcon = {
                        TextButton(onClick = { showKeyText = !showKeyText }) {
                            Text(if (showKeyText) "লুকাও" else "দেখাও",
                                color = Color(0xFF80DEEA), fontSize = 12.sp)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                Text("Key কারো সঙ্গে share কোরো না sir, screenshot-এও দেখিও না।",
                    color = Color(0xFFFF8A80), fontSize = 12.sp)
                Button(onClick = {
                    val k = Gemini.cleanKey(keyInput)
                    keyInput = k
                    getSharedPreferences("ayla", MODE_PRIVATE).edit()
                        .putString("gemini_key", k).apply()
                    status.value = Lang.pick(this@MainActivity,
                        "key test করছি sir...", "Testing key, sir...")
                    Thread {
                        val result = Gemini.testKey(this@MainActivity, k)
                        runOnUiThread { status.value = result }
                    }.start()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("✅ Key test করো (কাজ করে কিনা দেখো)")
                }
                Button(onClick = {
                    keyInput = Gemini.cleanKey(keyInput)
                    getSharedPreferences("ayla", MODE_PRIVATE).edit()
                        .putString("gemini_key", keyInput).apply()
                    status.value = "Gemini key সেভ হয়েছে"
                    showKey = false
                }, modifier = Modifier.fillMaxWidth()) { Text("Key সেভ করো") }
                Spacer(Modifier.height(8.dp))
                Text("নিজের ভয়েস কমান্ড যোগ করো", color = Color.White, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = cmdPhrase, onValueChange = { cmdPhrase = it },
                    label = { Text("যা বলবে, যেমন: আমার দোকান খোলো") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                OutlinedTextField(value = cmdApp, onValueChange = { cmdApp = it },
                    label = { Text("কোন অ্যাপ খুলবে: facebook / youtube / whatsapp / gmail") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                Button(onClick = {
                    if (cmdPhrase.isNotBlank() && cmdApp.isNotBlank()) {
                        val prefs = getSharedPreferences("ayla", MODE_PRIVATE)
                        val old = prefs.getString("custom_cmds", "") ?: ""
                        prefs.edit().putString("custom_cmds",
                            (old + "\n" + cmdPhrase.trim().lowercase() + "=" + cmdApp.trim().lowercase())).apply()
                        status.value = "কমান্ড যোগ হয়েছে: " + cmdPhrase
                        cmdPhrase = ""; cmdApp = ""
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("ভয়েস কমান্ড যোগ করো") }
                val savedCmds = (getSharedPreferences("ayla", MODE_PRIVATE)
                    .getString("custom_cmds", "") ?: "").split("\n").filter { it.isNotBlank() }
                if (savedCmds.isNotEmpty()) {
                    Text("যোগ করা কমান্ড: " + savedCmds.joinToString(", "),
                        color = Color(0xFF80DEEA), fontSize = 13.sp)
                    TextButton(onClick = {
                        getSharedPreferences("ayla", MODE_PRIVATE).edit()
                            .remove("custom_cmds").apply()
                        status.value = "নিজের সব কমান্ড মুছে দিলাম"
                    }) { Text("নিজের সব কমান্ড মুছুন", color = Color(0xFFFF8A80)) }
                }
                Spacer(Modifier.height(8.dp))
                Text("PIN লক ও ভাষা", color = Color.White, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = pinInput, onValueChange = { pinInput = it },
                    label = { Text("নতুন PIN (খালি রাখলে লক বন্ধ)") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White))
                Button(onClick = {
                    getSharedPreferences("ayla", MODE_PRIVATE).edit().putString("pin", pinInput.trim()).apply()
                    status.value = if (pinInput.isBlank()) "PIN লক বন্ধ" else "PIN লক চালু"
                }, modifier = Modifier.fillMaxWidth()) { Text("PIN সেভ করো") }
                Text("ভাষা / Language — একবার সেভ করলেই থাকবে, আবার সেভ করতে হবে না। শুধু বদলালে সেভ করো।",
                    color = Color(0xFF80DEEA), fontSize = 13.sp)
                Text(if (Lang.isEnglishCode(lang)) "Saved language: English ✓" else "সেভ করা ভাষা: বাংলা ✓",
                    color = Color.White, fontWeight = FontWeight.Bold)
                Row {
                    listOf(Lang.BANGLA to "বাংলা", Lang.ENGLISH to "English").forEach { (code, label) ->
                        Button(onClick = { pendingLang = code },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (pendingLang == code) accent else Color(0xFF101B30)),
                            modifier = Modifier.padding(end = 8.dp)) {
                            Text((if (pendingLang == code) "✓ " else "") + label,
                                color = if (pendingLang == code) Color.Black else Color.White)
                        }
                    }
                }
                Button(onClick = {
                    lang = Lang.set(this@MainActivity, pendingLang)
                    reply(if (Lang.isEnglishCode(lang))
                        "Sure sir, language saved. I will speak English now."
                        else "ঠিক আছে sir, ভাষা সেভ হয়েছে। এখন থেকে বাংলায় কথা বলব।")
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (pendingLang == lang) "ভাষা সেভ করা আছে ✓ / Language saved ✓"
                        else "ভাষা সেভ করো / Save language")
                }
                Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(8.dp))
              }
            }
            val listeningNow = status.value.contains("শুনছি") ||
                status.value.contains("Listening") || status.value.contains("ভাবছি") ||
                status.value.contains("Thinking")
            if (listeningNow) {
                val wave = rememberInfiniteTransition(label = "wave")
                Row(Modifier.align(Alignment.CenterHorizontally),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    for (i in 0 until 7) {
                        val h by wave.animateFloat(
                            initialValue = 6f, targetValue = 26f,
                            animationSpec = infiniteRepeatable(
                                tween(420 + i * 90), RepeatMode.Reverse),
                            label = "bar$i")
                        Box(Modifier.width(5.dp).height(h.dp)
                            .background(accent, RoundedCornerShape(3.dp)))
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Text(status.value, color = Color(0xFF80DEEA), fontSize = 14.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(8.dp))
            // Quick command chips: tap = say it.
            val suggestions = if (Lang.isEnglishCode(lang)) listOf(
                "Open Facebook", "Torch on", "Battery", "What time",
                "Play music", "Screenshot")
            else listOf(
                "ফেসবুক খোলো", "টর্চ জ্বালাও", "ব্যাটারি কত", "কয়টা বাজে",
                "গান চালাও", "স্ক্রিনশট নাও")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { sug ->
                    Surface(shape = RoundedCornerShape(50),
                        color = Color(0xFF101B30),
                        modifier = Modifier.clickable { handle(sug) }) {
                        Text(sug, color = soft, fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages) { m ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                        Surface(
                            shape = RoundedCornerShape(
                                topStart = 18.dp, topEnd = 18.dp,
                                bottomStart = if (m.mine) 18.dp else 4.dp,
                                bottomEnd = if (m.mine) 4.dp else 18.dp),
                            color = if (m.mine) Color(0xFF1B2A4A) else Color(0xFF101B30),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp, if (m.mine) accent else Color(0xFF1E2C47))
                        ) {
                            Text(m.text, color = Color.White, fontSize = 16.sp,
                                modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input, onValueChange = { input = it },
                    placeholder = { Text("এখানে লেখো...", color = Color.Gray) },
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (input.isNotBlank()) { handle(input.trim()); input = "" }
                }, shape = CircleShape, modifier = Modifier.size(56.dp)) { Text("➤") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onMic() }, shape = CircleShape,
                    modifier = Modifier.size(56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (voiceOn.value) Color(0xFFD32F2F) else accent)
                ) { Text(if (voiceOn.value) "⏹" else "🎤", fontSize = 22.sp) }
            }
        }
    }

    private fun loadHistory() {
        val raw = getSharedPreferences("ayla", MODE_PRIVATE).getString("history", "") ?: ""
        raw.split("\n").filter { it.isNotBlank() }.forEach {
            messages.add(Msg(it.substring(2), it.startsWith("M|")))
        }
    }
    private fun saveHistory() {
        val raw = messages.takeLast(100).joinToString("\n") {
            (if (it.mine) "M|" else "A|") + it.text.replace("\n", " ")
        }
        getSharedPreferences("ayla", MODE_PRIVATE).edit().putString("history", raw).apply()
    }
    private fun savedKey(): String = Gemini.cleanKey(
        getSharedPreferences("ayla", MODE_PRIVATE).getString("gemini_key", "") ?: "")

    private fun onMic() {
        if (voiceOn.value) { stopVoice(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED) startVoice()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startVoice() {
        voiceOn.value = true
        voiceErrors = 0
        status.value = Lang.pick(this, "শুনছি sir... বলো (বন্ধ করতে মাইকে আবার চাপ দাও)",
            "Listening sir... speak (tap mic again to stop)")
        startVoiceSession()
    }

    private fun stopVoice() {
        voiceOn.value = false
        voiceHandler.removeCallbacks(voiceRestart)
        try { recognizer?.cancel() } catch (e: Exception) { }
        recognizerBusy = false
        status.value = Lang.pick(this, "Voice বন্ধ sir. চালু করতে মাইকে চাপ দাও",
            "Voice off sir. Tap the mic to start")
    }

    private fun scheduleVoiceRestart(delayMs: Long) {
        if (!voiceOn.value) return
        voiceHandler.removeCallbacks(voiceRestart)
        voiceHandler.postDelayed(voiceRestart, delayMs)
    }

    private fun createRecognizer(): Boolean {
        try { recognizer?.destroy() } catch (e: Exception) { }
        recognizer = try {
            if (Build.VERSION.SDK_INT >= 31 &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            else SpeechRecognizer.createSpeechRecognizer(this)
        } catch (e: Exception) {
            try { SpeechRecognizer.createSpeechRecognizer(this) }
            catch (e2: Exception) { null }
        }
        recognizer?.setRecognitionListener(voiceListener)
        return recognizer != null
    }

    private fun startVoiceSession() {
        if (!voiceOn.value || recognizerBusy || speakingNow) return
        val since = System.currentTimeMillis() - lastVoiceStartAt
        if (since < 900) { scheduleVoiceRestart(900 - since); return }
        if (recognizer == null && !createRecognizer()) {
            status.value = Lang.pick(this, "ভয়েস শোনা যাচ্ছে না sir, আবার চেষ্টা করছি...",
                "Voice unavailable sir, retrying...")
            scheduleVoiceRestart(3000); return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Lang.recognizerLang(this@MainActivity))
            putStringArrayListExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
                Lang.additionalLangs(this@MainActivity))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            // Long silence tolerance: do not cut sir off mid-sentence.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 8000)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500)
        }
        try {
            recognizer?.startListening(intent)
            recognizerBusy = true
            lastVoiceStartAt = System.currentTimeMillis()
            status.value = Lang.pick(this, "শুনছি sir... বলো", "Listening sir... speak")
        } catch (e: Exception) {
            recognizerBusy = false
            voiceErrors++
            createRecognizer()
            scheduleVoiceRestart(minOf(1500L * voiceErrors, 8000L))
        }
    }

    private val voiceListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { }
        override fun onBeginningOfSpeech() { voiceErrors = 0 }
        override fun onRmsChanged(rmsdB: Float) { }
        override fun onBufferReceived(buffer: ByteArray?) { }
        override fun onEndOfSpeech() { }
        override fun onEvent(eventType: Int, params: Bundle?) { }
        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (t.isNotBlank())
                status.value = Lang.pick(this@MainActivity, "শুনছি: ", "Hearing: ") + t
        }
        override fun onResults(results: Bundle?) {
            recognizerBusy = false
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isBlank()) { scheduleVoiceRestart(700); return }
            handle(text) // reply() speaks, then listening resumes after TTS
        }
        override fun onError(error: Int) {
            recognizerBusy = false
            if (!voiceOn.value || speakingNow) return
            // Silence / no-match is normal: keep listening, never auto-stop.
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleVoiceRestart(800)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    voiceErrors++; createRecognizer()
                    scheduleVoiceRestart(minOf(1500L * voiceErrors, 8000L))
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    voiceOn.value = false
                    status.value = Lang.pick(this@MainActivity,
                        "মাইকের অনুমতি দরকার sir", "Microphone permission needed, sir")
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    // On-device pack missing: fall back to online recognizer.
                    try { recognizer?.destroy() } catch (e: Exception) { }
                    recognizer = try { SpeechRecognizer.createSpeechRecognizer(this@MainActivity) }
                        catch (e: Exception) { null }
                    recognizer?.setRecognitionListener(this)
                    scheduleVoiceRestart(800)
                }
                else -> {
                    voiceErrors++
                    if (voiceErrors >= 3) createRecognizer()
                    status.value = Lang.pick(this@MainActivity,
                        "শুনছি sir... (আবার চেষ্টা করছি)", "Listening sir... (retrying)")
                    scheduleVoiceRestart(minOf(1500L * voiceErrors, 10000L))
                }
            }
        }
    }

    private fun handle(text: String) {
        messages.add(Msg(text, true)); saveHistory()
        val local = localCommand(text)
        if (local != null) { reply(local); return }
        val key = savedKey()
        if (key.isEmpty()) {
            reply(Lang.pick(this, "তুমি বললে: $text। পুরো AI উত্তরের জন্য ওপরে ⚙️ Settings-এ তোমার Gemini API key বসাও।", "You said: $text. For full AI replies, add your Gemini API key in ⚙️ Settings above, sir."))
            return
        }
        status.value = Lang.pick(this, "ভাবছি...", "Thinking...")
        CoroutineScope(Dispatchers.IO).launch {
            val answer = askGemini(key, text)
            withContext(Dispatchers.Main) { reply(answer) }
        }
    }

    private fun reply(text: String) {
        // Speak FIRST so a mode switch talks back instantly; chat list
        // and history persistence must not delay the greeting.
        speak(text)
        messages.add(Msg(text, false)); saveHistory()
        status.value = Lang.pick(this, "কথা বলতে মাইকে চাপ দাও, বা লিখে পাঠাও", "Tap the mic to talk, or type a message")
    }

    private fun normalizeCmd(raw: String): String {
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

    private fun localCommand(text: String): String? {
        Personality.detectModeCommand(normalizeCmd(text))?.let { m ->
            Personality.set(this, m)
            modeState.value = m.id
            return Personality.greeting(m, Lang.current(this))
        }
        Commands.handle(this, normalizeCmd(text))?.let { return it }
        val t = normalizeCmd(text)
        val custom = getSharedPreferences("ayla", MODE_PRIVATE).getString("custom_cmds", "") ?: ""
        for (line in custom.split("\n")) {
            val parts = line.split("=")
            if (parts.size == 2 && normalizeCmd(parts[0]).isNotEmpty() &&
                t.contains(normalizeCmd(parts[0]))) {
                val app = parts[1].trim()
                val pkgs = when (app) {
                    "facebook" -> listOf("com.facebook.katana")
                    "youtube" -> listOf("com.google.android.youtube")
                    "whatsapp" -> listOf("com.whatsapp.w4b", "com.whatsapp")
                    "gmail" -> listOf("com.google.android.gm")
                    else -> listOf(app)
                }
                for (pkg in pkgs) {
                    val i = packageManager.getLaunchIntentForPackage(pkg)
                    if (i != null) { startActivity(i); return Lang.pick(this, "Sure sir, open করছি", "Sure sir, opening it") }
                }
                return Lang.pick(this, "অ্যাপটা পাইনি sir", "I could not find that app, sir")
            }
        }
        fun openApp(pkg: String, name: String): String {
            val i = packageManager.getLaunchIntentForPackage(pkg)
            return if (i != null) { startActivity(i); Lang.pick(this@MainActivity, "Sure sir, $name open করছি", "Sure sir, opening $name") }
            else Lang.pick(this@MainActivity, "$name এই ফোনে পাইনি sir", "$name is not on this phone, sir")
        }
        fun openWhatsApp(): String {
            for (pkg in listOf("com.whatsapp.w4b", "com.whatsapp")) {
                val i = packageManager.getLaunchIntentForPackage(pkg)
                if (i != null) { startActivity(i); return Lang.pick(this@MainActivity, "Sure sir, WhatsApp open করছি", "Sure sir, opening WhatsApp") }
            }
            return Lang.pick(this, "WhatsApp এই ফোনে পাইনি sir", "WhatsApp is not on this phone, sir")
        }
        return when {
            t.contains("হ্যালো") || t.contains("hello") || t.contains("সালাম") ->
                Personality.greeting(Personality.current(this), Lang.current(this))
            t.contains("তোমার নাম") || t.contains("নাম কী") || t.contains("your name") ->
                Lang.pick(this,
                    "আমি AYLA 2.3, এখন " + Personality.current(this).label + " mode-এ আছি sir।",
                    "I am AYLA 2.3, currently in " + Personality.current(this).label + " mode, sir.")
            t.contains("কেমন আছ") || t.contains("how are you") ->
                Lang.pick(this, "আমি ভালো আছি sir। তুমি কেমন আছো?", "I am fine, sir. How are you?")
            t.contains("কয়টা") || t.contains("সময়") || t.contains("what time") ->
                Lang.pick(this, "এখন সময় ", "The time is ") +
                    SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            t.contains("তারিখ") || t.contains("আজ কী বার") || t.contains("what date") ->
                Lang.pick(this, "আজ ", "Today is ") + SimpleDateFormat("EEEE, d MMMM yyyy",
                    if (Lang.isEnglish(this)) Locale.ENGLISH else Locale("bn", "BD")).format(Date())
            t.contains("ব্যাটারি") || t.contains("battery") -> {
                val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
                Lang.pick(this, "ব্যাটারি ", "Battery ") +
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%"
            }
            t.contains("টর্চ") || t.contains("ফ্ল্যাশ") -> {
                try {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    torchOn = !torchOn
                    cm.setTorchMode(cm.cameraIdList[0], torchOn)
                    if (torchOn) Lang.pick(this, "টর্চ জ্বালালাম", "Torch on, sir") else Lang.pick(this, "টর্চ বন্ধ করলাম", "Torch off, sir")
                } catch (e: Exception) { Lang.pick(this, "টর্চ চালু করা গেল না", "Could not turn on the torch, sir") }
            }
            t.contains("youtube") || t.contains("ইউটিউব") -> openApp("com.google.android.youtube", "YouTube")
            t.contains("whatsapp") || t.contains("হোয়াটসঅ্যাপ") -> openWhatsApp()
            t.contains("facebook") || t.contains("ফেসবুক") -> openApp("com.facebook.katana", "Facebook")
            t.contains("gmail") || t.contains("জিমেইল") -> openApp("com.google.android.gm", "Gmail")
            t.contains("ক্যামেরা") -> {
                try { startActivity(Intent("android.media.action.IMAGE_CAPTURE")); "Sure sir, ক্যামেরা open করছি" }
                catch (e: Exception) { "ক্যামেরা খোলা গেল না" }
            }
            t.contains("সেটিংস") -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)); "Sure sir, সেটিংস open করছি"
            }
            t.contains("wifi") || t.contains("ওয়াইফাই") -> {
                startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); "Sure sir, Wi-Fi settings open করছি"
            }
            t.contains("bluetooth") || t.contains("ব্লুটুথ") -> {
                startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); "Sure sir, Bluetooth settings open করছি"
            }
            t.contains("ম্যাপ") || t.contains("maps") -> {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(text))))
                    "Sure sir, Maps open করছি"
                } catch (e: Exception) { "Maps খোলা গেল না" }
            }
            t.contains("মনে রাখ") || t.contains("নোট") -> {
                val note = text.replace("মনে রাখো", "").replace("নোট করো", "").trim()
                getSharedPreferences("ayla", MODE_PRIVATE).edit().putString("note", note).apply()
                "Sure sir, মনে রাখলাম: $note"
            }
            t.contains("কী মনে রেখেছ") || t.contains("নোট দেখাও") -> {
                val note = getSharedPreferences("ayla", MODE_PRIVATE).getString("note", "") ?: ""
                if (note.isEmpty()) "কোনো নোট সেভ নেই sir" else "তোমার নোট: $note"
            }
            t.contains("হিস্ট্রি মুছ") || t.contains("চ্যাট মুছ") -> {
                messages.clear(); saveHistory(); "Sure sir, চ্যাট হিস্ট্রি মুছে দিলাম"
            }
            else -> null
        }
    }

    private fun askGemini(key: String, prompt: String): String =
        Gemini.ask(this, key, prompt)

    // Speaks immediately with the current mode voice. If TTS is still
    // initializing (e.g. mode tapped right after opening), the latest
    // line is queued and spoken as soon as the engine is ready, so a
    // mode switch always talks back right away.
    // Voice preview: speak one line in another mode's voice without
    // switching mode or adding to chat history.
    private fun speakAs(mode: AylaMode, text: String) {
        if (!ttsReady) { pendingSpeak = text; return }
        try { tts?.stop() } catch (e: Exception) { }
        Personality.applyVoice(tts, mode, Lang.current(this))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla-preview")
        status.value = mode.label + " voice"
    }

    private fun speak(text: String) {
        if (!ttsReady) { pendingSpeak = text; return }
        speakingNow = true
        voiceHandler.removeCallbacks(voiceRestart)
        try { recognizer?.cancel() } catch (e: Exception) { }
        recognizerBusy = false
        try { tts?.stop() } catch (e: Exception) { }
        Personality.applyVoice(tts, Personality.current(this), Lang.current(this))
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) {
            ttsReady = true
            // Pre-warm: cache every mode's voice now so the first switch
            // to any mode speaks with zero voice-scan delay.
            val lang = Lang.current(this)
            Personality.modes.forEach { m ->
                Personality.applyVoice(tts, m, Lang.BANGLA)
                Personality.applyVoice(tts, m, Lang.ENGLISH)
            }
            Personality.applyVoice(tts, Personality.current(this), lang)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { speakingNow = true }
                override fun onDone(id: String?) {
                    speakingNow = false
                    // Conversation mode: listen again after AYLA replies.
                    if (voiceOn.value) scheduleVoiceRestart(400)
                }
                @Deprecated("deprecated") override fun onError(id: String?) {
                    speakingNow = false
                    if (voiceOn.value) scheduleVoiceRestart(600)
                }
            })
            pendingSpeak?.let { pendingSpeak = null; speak(it) }
        }
    }

    override fun onDestroy() { voiceOn.value = false; voiceHandler.removeCallbacks(voiceRestart); try { recognizer?.destroy() } catch (e: Exception) { }; tts?.shutdown(); super.onDestroy() }
}
