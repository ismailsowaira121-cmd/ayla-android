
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
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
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

@Composable
fun JarvisCore(accent: Color = Color(0xFF00E5FF), soft: Color = Color(0xFF80DEEA)) {
    val transition = rememberInfiniteTransition(label = "jarvis")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.75f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(150.dp)) {
            val c = center
            val r = size.minDimension / 2f
            // outer glow ring
            drawCircle(accent.copy(alpha = 0.18f * pulse), radius = r, center = c)
            drawCircle(accent.copy(alpha = 0.55f), radius = r * 0.92f, center = c,
                style = Stroke(width = 3f))
            // rotating arcs
            for (i in 0 until 3) {
                drawArc(
                    color = accent,
                    startAngle = angle + i * 120f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 0.78f, c.y - r * 0.78f),
                    size = Size(r * 1.56f, r * 1.56f),
                    style = Stroke(width = 8f)
                )
            }
            for (i in 0 until 6) {
                drawArc(
                    color = soft.copy(alpha = 0.8f),
                    startAngle = -angle * 1.5f + i * 60f,
                    sweepAngle = 28f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 0.58f, c.y - r * 0.58f),
                    size = Size(r * 1.16f, r * 1.16f),
                    style = Stroke(width = 5f)
                )
            }
            // pulsing core
            drawCircle(soft, radius = r * 0.30f * pulse, center = c)
            drawCircle(Color.White, radius = r * 0.17f * pulse, center = c)
        }
    }
}

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private val messages = mutableStateListOf<Msg>()
    private val status = mutableStateOf("কথা বলতে মাইকে চাপ দাও, বা লিখে পাঠাও")
    private var torchOn = false
    private val modeState = mutableStateOf("ayla")

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull().orEmpty()
        if (text.isEmpty()) status.value = "শুনতে পাইনি, আবার চাপ দাও"
        else handle(text)
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening() else status.value = "মাইকের অনুমতি দরকার"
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
        modeState.value = Personality.current(this).id
        loadHistory()
        if (messages.isEmpty())
            messages.add(Msg(Personality.current(this).greeting, false))
        setContent { AylaScreen() }
        if (intent?.getBooleanExtra("voice", false) == true) onMic()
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
        var lang by remember { mutableStateOf(
            getSharedPreferences("ayla", MODE_PRIVATE).getString("lang", "bn-BD") ?: "bn-BD") }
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
                Text("AYLA 2.0", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = accent)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showKey = !showKey }) { Text("⚙️ Settings", color = Color(0xFF80DEEA)) }
                TextButton(onClick = { messages.clear(); saveHistory(); status.value = "হিস্ট্রি মুছে দিলাম" }) { Text("🗑 History", color = Color(0xFF80DEEA)) }
            }
            JarvisCore(accent, soft)
            Text(mode.label + " MODE • AYLA 2.0", color = accent, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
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
                            reply(m.greeting)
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
                var wakeOn = getSharedPreferences("ayla", MODE_PRIVATE)
                    .getBoolean("wake_on", false)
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
                TextButton(onClick = { showMore = !showMore }) { Text(if (showMore) "আরও setting বন্ধ করো" else "আরও setting (key, PIN, ভাষা) ▾", color = Color(0xFF80DEEA)) }
                if (showMore) {
                OutlinedTextField(
                    value = keyInput, onValueChange = { keyInput = it },
                    label = { Text("Gemini API key (ফোনেই থাকবে)") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                Button(onClick = {
                    getSharedPreferences("ayla", MODE_PRIVATE).edit()
                        .putString("gemini_key", keyInput.trim()).apply()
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
                Row {
                    listOf("bn-BD" to "বাংলা", "hi-IN" to "हिन्दी", "en-US" to "English").forEach { (code, label) ->
                        Button(onClick = {
                            lang = code
                            getSharedPreferences("ayla", MODE_PRIVATE).edit().putString("lang", code).apply()
                            status.value = "ভাষা: $label"
                        }, modifier = Modifier.padding(end = 8.dp)) { Text(label) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(8.dp))
              }
            }
            Text(status.value, color = Color(0xFF80DEEA), fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages) { m ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (m.mine) Color(0xFF7C4DFF) else Color(0xFF101B30)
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
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) { Text("🎤", fontSize = 22.sp) }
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
    private fun savedKey(): String =
        getSharedPreferences("ayla", MODE_PRIVATE).getString("gemini_key", "") ?: ""

    private fun onMic() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED) startListening()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, getSharedPreferences("ayla", MODE_PRIVATE).getString("lang", "bn-BD"))
            putExtra(RecognizerIntent.EXTRA_PROMPT, "বলো, শুনছি...")
        }
        try { status.value = "শুনছি..."; voiceLauncher.launch(intent) }
        catch (e: Exception) { status.value = "ভয়েস শোনা যাচ্ছে না" }
    }

    private fun handle(text: String) {
        messages.add(Msg(text, true)); saveHistory()
        val local = localCommand(text)
        if (local != null) { reply(local); return }
        val key = savedKey()
        if (key.isEmpty()) {
            reply("তুমি বললে: $text। পুরো AI উত্তরের জন্য ওপরে ⚙️ Gemini-তে তোমার API key বসাও।")
            return
        }
        status.value = "ভাবছি..."
        CoroutineScope(Dispatchers.IO).launch {
            val answer = askGemini(key, text)
            withContext(Dispatchers.Main) { reply(answer) }
        }
    }

    private fun reply(text: String) {
        messages.add(Msg(text, false)); saveHistory()
        status.value = "কথা বলতে মাইকে চাপ দাও, বা লিখে পাঠাও"
        speak(text)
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
            return m.greeting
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
                    if (i != null) { startActivity(i); return "Sure sir, open করছি" }
                }
                return "অ্যাপটা পাইনি sir"
            }
        }
        fun openApp(pkg: String, name: String): String {
            val i = packageManager.getLaunchIntentForPackage(pkg)
            return if (i != null) { startActivity(i); "Sure sir, $name open করছি" }
            else "$name এই ফোনে পাইনি sir"
        }
        fun openWhatsApp(): String {
            for (pkg in listOf("com.whatsapp.w4b", "com.whatsapp")) {
                val i = packageManager.getLaunchIntentForPackage(pkg)
                if (i != null) { startActivity(i); return "Sure sir, WhatsApp open করছি" }
            }
            return "WhatsApp এই ফোনে পাইনি sir"
        }
        return when {
            t.contains("হ্যালো") || t.contains("hello") || t.contains("সালাম") ->
                Personality.current(this).greeting
            t.contains("তোমার নাম") || t.contains("নাম কী") ->
                "আমি AYLA 2.0, এখন " + Personality.current(this).label +
                    " mode-এ আছি sir।"
            t.contains("কেমন আছ") -> "আমি ভালো আছি। তুমি কেমন আছো?"
            t.contains("কয়টা") || t.contains("সময়") ->
                "এখন সময় " + SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            t.contains("তারিখ") || t.contains("আজ কী বার") ->
                "আজ " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale("bn", "BD")).format(Date())
            t.contains("ব্যাটারি") -> {
                val bm = getSystemService(BATTERY_SERVICE) as BatteryManager
                "ব্যাটারি " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%"
            }
            t.contains("টর্চ") || t.contains("ফ্ল্যাশ") -> {
                try {
                    val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    torchOn = !torchOn
                    cm.setTorchMode(cm.cameraIdList[0], torchOn)
                    if (torchOn) "টর্চ জ্বালালাম" else "টর্চ বন্ধ করলাম"
                } catch (e: Exception) { "টর্চ চালু করা গেল না" }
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

    private fun askGemini(key: String, prompt: String): String {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$key")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.connectTimeout = 30000; conn.readTimeout = 60000
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("text",
                        Personality.current(this@MainActivity).systemPrompt))))
                .put("contents", JSONArray().put(JSONObject()
                    .put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val response = stream.bufferedReader().readText()
            val json = JSONObject(response)
            json.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
                .getJSONObject(0).getString("text")
        } catch (e: Exception) {
            "Gemini থেকে উত্তর পাইনি। ইন্টারনেট আর API key ঠিক আছে কিনা দেখো।"
        }
    }

    private fun speak(text: String) {
        val mode = Personality.current(this)
        tts?.language = Locale("bn", "BD")
        tts?.setPitch(mode.pitch)
        tts?.setSpeechRate(mode.rate)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts?.language = Locale("bn", "BD")
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
