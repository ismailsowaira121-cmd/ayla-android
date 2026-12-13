
package com.ayla.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            AYLAApp()
        }
    }
}

@Composable
fun AYLAApp() {

    val aylaColors = darkColorScheme(
        primary = Color(0xFF00E5FF),
        secondary = Color(0xFF7C4DFF),
        background = Color(0xFF050B18),
        surface = Color(0xFF101B30)
    )

    MaterialTheme(
        colorScheme = aylaColors
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF050B18)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF050B18))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {

                Text(
                    text = "AYLA",
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00E5FF)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "PERSONAL AI ASSISTANT",
                    fontSize = 14.sp,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(32.dp))

                Text(
                    text = "Your AI Assistant is Initializing...",
                    fontSize = 16.sp,
                    color = Color(0xFF80DEEA)
                )
            }
        }
    }
}
