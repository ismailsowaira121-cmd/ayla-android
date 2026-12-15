package com.ayla.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val status = mutableStateOf("কথা বলতে মাইকে চাপ দাও")
    private val heard = mutableStateOf("")
    private val listening = mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening() else status.value = "মাইকের অনুমতি দরকার"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent {
            var splash by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(2000); splash = false }
            Box(
                Modifier.fillMaxSize().background(Color(0xFF050B18)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("AYLA", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E5FF))
                    Spacer(Modifier.height(12.dp))
                    if (splash) {
                        Text("PERSONAL AI ASSISTANT", color = Color.White, fontSize = 14.sp)
                    } else {
                        Text(status.value, color = Color.White, fontSize = 18.sp)
                        if (heard.value.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text("তুমি বললে: " + heard.value, color = Color(0xFF80DEEA), fontSize = 16.sp)
                        }
                        Spacer(Modifier.height(28.dp))
                        Button(
                            onClick = { onMic() },
                            shape = CircleShape,
                            modifier = Modifier.size(96.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (listening.value) Color.Red else Color(0xFF7C4DFF)
                            )
                        ) { Text("🎤", fontSize = 36.sp) }
                    }
                }
            }
        }
    }

    private fun onMic() {
        if (listening.value) { recognizer?.stopListening(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED) startListening()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.value = "এই ফোনে ভয়েস শোনা যাচ্ছে না"; return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { listening.value = true; status.value = "শুনছি..." }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { listening.value = false; status.value = "ভাবছি..." }
            override fun onError(e: Int) {
                listening.value = false
                status.value = "শুনতে পাইনি, আবার চাপ দাও"
            }
            override fun onResults(r: Bundle?) {
                listening.value = false
                val text = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                heard.value = text
                if (text.isEmpty()) { status.value = "শুনতে পাইনি, আবার চাপ দাও"; return }
                val reply = replyFor(text)
                status.value = reply
                speak(reply)
            }
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer?.startListening(intent)
    }

    private fun replyFor(text: String): String {
        val t = text.lowercase()
        return when {
            t.contains("হ্যালো") || t.contains("hello") || t.contains("সালাম") ->
                "হ্যালো Mohammad, আমি AYLA। কেমন আছো?"
            t.contains("নাম") -> "আমার নাম AYLA, তোমার ব্যক্তিগত AI সহকারী।"
            t.contains("কেমন আছ") -> "আমি ভালো আছি। তুমি কেমন আছো?"
            t.contains("সময়") || t.contains("কয়টা") -> {
                val time = java.text.SimpleDateFormat("h:mm a", Locale.ENGLISH)
                    .format(java.util.Date())
                "এখন সময় $time"
            }
            else -> "তুমি বললে: $text। Gemini AI যোগ হলে আমি পুরো উত্তর দিতে পারব।"
        }
    }

    private fun speak(text: String) {
        tts?.language = Locale("bn", "BD")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayla")
    }

    override fun onInit(statusCode: Int) {
        if (statusCode == TextToSpeech.SUCCESS) tts?.language = Locale("bn", "BD")
    }

    override fun onDestroy() {
        recognizer?.destroy(); tts?.shutdown(); super.onDestroy()
    }
}
