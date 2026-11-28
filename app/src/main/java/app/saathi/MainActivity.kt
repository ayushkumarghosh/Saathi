package app.saathi

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF166454))) {
                var goal by rememberSaveable { mutableStateOf("") }
                val service = GuideService.connected
                var notice by rememberSaveable { mutableStateOf("") }
                Surface(Modifier.fillMaxSize(), color = Color(0xFFFAF9F4)) {
                    Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("Saathi", style = MaterialTheme.typography.headlineLarge)
                        Text("What would you like to do in Settings?", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(goal, { goal = it.take(400) }, label = { Text("Your goal") },
                            placeholder = { Text("Make text easier to read") }, modifier = Modifier.fillMaxWidth())
                        Text("During a guide, Saathi sends your goal, replies, and visible Settings labels and control types to OpenAI through the pilot server. Saathi outlines one suggested step. You make every tap and scroll.")
                        if (service == null) {
                            Text("Enable Saathi guidance in Accessibility, then return here.")
                            Button(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                Text("Open Accessibility settings")
                            }
                        } else {
                            Button(enabled = goal.isNotBlank(), onClick = {
                                service.begin(goal.trim())
                                notice = "Guide started. Open your phone’s Settings within a minute."
                            }) { Text("Agree and start guide") }
                            if (service.running) {
                                OutlinedButton(onClick = { service.end(); notice = "" }) { Text("Stop guide") }
                            }
                        }
                        if (notice.isNotBlank() && service?.running == true) Text(notice)
                        Text("Open Settings yourself after starting. Leaving Settings ends the guide.")
                    }
                }
            }
        }
    }
}
