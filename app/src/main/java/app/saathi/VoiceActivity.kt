package app.saathi

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Collects the initial spoken goal or one turn when hands-free listening is off. */
class VoiceActivity : ComponentActivity(), LiveVoiceCall.Turns {
    private var status by mutableStateOf("Ready to listen")
    private var listening by mutableStateOf(false)
    private var uploading by mutableStateOf(false)
    private var delivered = false
    private var askingPermission = false
    private var cancelled = false
    private var session: LiveVoiceCall? = null
    private var item: String? = null
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())
    private val token get() = intent.getStringExtra("guideVoice")
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        askingPermission = false
        if (granted) record() else status = "Microphone permission is needed to speak. You can still type in Saathi."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SaathiLanguage.load(this)
        if (savedInstanceState != null || (token != null && GuideService.connected?.voiceOpened(token) != true)) {
            finish()
            return
        }
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=androidx.compose.ui.graphics.Color(0xFF533667))) {
                Surface(Modifier.fillMaxWidth().wrapContentHeight()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(SaathiLanguage.ui(if (token == null) "Speak your goal" else "Talk to Saathi"), style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(16.dp))
                        Text(SaathiLanguage.ui(status))
                        if (uploading) {
                            Spacer(Modifier.height(12.dp))
                            CircularProgressIndicator(Modifier.size(80.dp), strokeWidth = 6.dp)
                        }
                        if (token != null && listening) Text(SaathiLanguage.ui("Ask a question, or say “repeat”, “I’m stuck”, or “stop”."))
                        Spacer(Modifier.height(16.dp))
                        if (listening) Button(onClick = ::finishInput) { Text(SaathiLanguage.ui("Finish speaking")) }
                        else if (!uploading) Button(onClick = ::requestMic) { Text(SaathiLanguage.ui("Try microphone")) }
                        TextButton(onClick = { finish() }) { Text(SaathiLanguage.ui("Cancel")) }
                    }
                }
            }
        }
        requestMic()
    }

    private fun requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) record()
        else {
            askingPermission = true
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun record() {
        if (session != null || isFinishing || cancelled) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (!canHearLive()) { finish(); return }
        uploading = true
        status = SaathiLanguage.text("Connecting microphone…","माइक जोड़ा जा रहा है…")
        session = LiveVoiceCall(this, this) { reset() }.also { it.start() }
    }

    override fun canHearLive() = !isFinishing && !cancelled &&
        (token == null || token?.let { GuideService.connected?.manualVoiceAllowed(it) } == true)

    override fun liveReady() {
        uploading = false
        listening = true
        status = "Listening… Pause when you’re finished."
        timer.postDelayed(::finishInput, 30000)
    }

    override fun liveStarted(id: String): String? {
        if (item != null || !canHearLive()) return null
        item = id
        return ""
    }

    private fun finishInput() {
        if (item == null) { reset(); return }
        session?.finishInput()
        liveProcessing(item ?: return)
    }

    override fun liveProcessing(id: String) {
        if (id != item) return
        timer.removeCallbacksAndMessages(null)
        session?.finishInput()
        listening = false
        uploading = true
        status = "Processing your request…"
        timer.postDelayed(::reset, 20000)
    }

    override fun liveHeard(id: String, kind: String, text: String, narration: String) {
        if (id != item || !canHearLive()) return
        if (kind !in setOf("question","statement") || text.isBlank()) { reset(); return }
        if (token == null) setResult(Activity.RESULT_OK, Intent().putExtra("goal", text))
        else token?.let {
            val command = if (kind == "statement") app.saathi.guide.Conversation.command(text) else null
            GuideService.connected?.finishVoice(it, GuideApi.VoiceTurn(if (command == null) kind else "command", command?.name ?: text))
        }
        delivered = true
        finish()
    }

    private fun reset() {
        timer.removeCallbacksAndMessages(null)
        session?.close()
        session = null
        item = null
        listening = false
        uploading = false
        status = "Couldn’t understand that. Try again or type your message."
    }

    override fun onPause() {
        super.onPause()
        if (listening || uploading) { cancelled = true; finish() }
    }

    override fun onStop() {
        super.onStop()
        if (!askingPermission && !isFinishing) { cancelled = true; finish() }
    }

    override fun onDestroy() {
        cancelled = true
        if (!delivered) token?.let { GuideService.connected?.finishVoice(it, null) }
        timer.removeCallbacksAndMessages(null)
        session?.close()
        super.onDestroy()
    }
}
