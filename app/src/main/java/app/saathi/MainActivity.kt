package app.saathi

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF166454))) {
                var goal by rememberSaveable { mutableStateOf("") }
                val service = GuideService.connected
                val focus = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                Surface(Modifier.fillMaxSize(), color = Color(0xFFFAF9F4)) {
                    Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("Saathi", style = MaterialTheme.typography.headlineLarge)
                        Text("What would you like to do on your phone?", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(goal, { goal = it.take(400) }, label = { Text("Your goal") },
                            placeholder = { Text("Find the stopwatch in Clock") }, modifier = Modifier.fillMaxWidth())
                        Text("While the guide is on, Saathi sends your goal, replies, visible app names, screen titles and control labels to OpenAI for each step. Labels can contain personal information. Typed field values and notification shade messages are excluded. You make every tap and swipe and can stop at any time.")
                        if (service == null) {
                            Text("Enable Saathi guidance in Accessibility, then return here.")
                            Button(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                Text("Open Accessibility settings")
                            }
                        } else if (service.running) {
                            OutlinedButton(onClick = service::end) { Text("Stop guide") }
                        } else {
                            Button(enabled = goal.isNotBlank(), onClick = {
                                focus.clearFocus()
                                keyboard?.hide()
                                val insets = window.decorView.rootWindowInsets
                                val nav = insets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
                                val tappable = insets?.getInsets(WindowInsets.Type.tappableElement())?.bottom
                                service.begin(goal.trim(), if (tappable == 0) nav else 0)
                            }) { Text("Agree and start guide") }
                        }
                    }
                }
            }
        }
    }
}
