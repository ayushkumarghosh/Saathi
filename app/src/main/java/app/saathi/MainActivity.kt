package app.saathi

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.toggleable

private val plum = Color(0xFF533667)
private val paper = Color(0xFFFAF8F4)
private val lavender = Color(0xFFF0E6F6)
private val ink = Color(0xFF2D2338)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("saathi", MODE_PRIVATE)
        SaathiLanguage.load(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = plum, surface = paper, onSurface = ink,
                secondaryContainer = lavender, onSecondaryContainer = ink)) {
                var language by remember { mutableStateOf(prefs.getString("language", null)) }
                var choosing by rememberSaveable { mutableStateOf(language == null) }
                var goal by rememberSaveable { mutableStateOf("") }
                var typed by rememberSaveable { mutableStateOf(false) }
                var options by rememberSaveable { mutableStateOf(false) }
                var read by remember { mutableStateOf(prefs.getBoolean("read",true)) }
                var device by remember { mutableStateOf(prefs.getBoolean("device",false)) }
                var screenshots by remember { mutableStateOf(android.os.Build.VERSION.SDK_INT >= 34 && prefs.getBoolean("screenshots", true)) }
                var hands by remember { mutableStateOf(prefs.getBoolean("hands",true)) }
                val guide = GuideService.connected
                val focus = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                fun t(en:String,hi:String) = if (language == "hi") hi else en
                fun start(listen:Boolean) {
                    focus.clearFocus(); keyboard?.hide()
                    val insets = window.decorView.rootWindowInsets
                    val nav = insets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
                    val height = if (insets?.getInsets(WindowInsets.Type.tappableElement())?.bottom == 0) nav else 0
                    guide?.begin(goal.trim(),height,read,device,screenshots)
                    if (listen && guide?.running == true) startForegroundService(Intent(this,LiveMicService::class.java))
                }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> start(granted) }
                fun consent() {
                    if (hands && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                        permission.launch(Manifest.permission.RECORD_AUDIO) else start(hands)
                }
                val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                    val heard = result.data?.getStringExtra("goal")
                    if (result.resultCode == RESULT_OK && !heard.isNullOrBlank()) { goal = heard; consent() }
                    else typed = true
                }
                Surface(Modifier.fillMaxSize(),color=paper) {
                    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                        val availableHeight = maxHeight
                        val scrollable = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        if (choosing) {
                            androidx.activity.compose.BackHandler(enabled = language != null) { choosing = false }
                            LanguagePicker(availableHeight) { id ->
                                SaathiLanguage.choose(this@MainActivity, id)
                                language = id
                                choosing = false
                            }
                        } else Column(scrollable.heightIn(min = availableHeight).padding(24.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.saathi_mark),null,Modifier.size(40.dp))
                                Text(t("Saathi","साथी"),Modifier.weight(1f).padding(start=8.dp),fontSize=26.sp,fontWeight=FontWeight.Bold)
                                if (guide?.running != true) OutlinedButton({choosing=true}) {Text(t("English","हिन्दी"))}
                            }
                            if (guide?.running == true) {
                                Text(t("Your current guide","आपकी मौजूदा गाइड"),style=MaterialTheme.typography.headlineMedium)
                                Button(guide::end) { Text(t("Stop guide","गाइड बंद करें")) }
                            } else {
                                Spacer(Modifier.weight(1f))
                                Text(t("How can I help?","मैं कैसे मदद करूँ?"),Modifier.align(Alignment.CenterHorizontally),style=MaterialTheme.typography.headlineLarge)
                                if (guide == null) {
                                    Text(t("Enable Saathi guidance in Accessibility, then return here.","सुलभता सेटिंग में साथी गाइड चालू करके यहाँ लौटें।"))
                                    Button({startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}) { Text(t("Open Accessibility settings","सुलभता सेटिंग खोलें")) }
                                }
                                if (typed) {
                                    OutlinedTextField(goal,{goal=it.take(400)},Modifier.fillMaxWidth(),label={Text(t("Your goal","आपका लक्ष्य"))},
                                        placeholder={Text(t("Find the stopwatch in Clock","घड़ी में स्टॉपवॉच ढूँढो"))})
                                    Button(::consent,Modifier.fillMaxWidth(),enabled=guide!=null && goal.isNotBlank()) {Text(t("Agree and start guide","सहमत हूँ, गाइड शुरू करें"))}
                                } else {
                                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                                        Box(Modifier.size(124.dp).background(lavender,CircleShape),contentAlignment=Alignment.Center) {
                                            Button({voice.launch(Intent(this@MainActivity,VoiceActivity::class.java))},Modifier.size(96.dp),
                                                enabled=guide!=null,shape=CircleShape,contentPadding=PaddingValues(24.dp)) {
                                                Icon(painterResource(R.drawable.ic_mic),t("Tap to speak","बोलने के लिए टैप करें"),Modifier.fillMaxSize())
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(t("Tap to speak","बोलने के लिए टैप करें"),fontWeight=FontWeight.Bold,fontSize=21.sp)
                                        Text(t("Try “Find the stopwatch in Clock.”","कहकर देखें “घड़ी में स्टॉपवॉच ढूँढो।”"))
                                    }
                                }
                                OutlinedButton({typed=!typed},Modifier.align(Alignment.CenterHorizontally)) {
                                    Text(if(typed) t("Use microphone","बोलकर बताएँ") else t("Type instead","लिखकर बताएँ"))
                                }
                                Spacer(Modifier.weight(1f))
                                HorizontalDivider()
                                Option(t("Hands-free microphone during guide","गाइड के दौरान बिना बटन दबाए बोलें"),hands){hands=it;prefs.edit().putBoolean("hands",it).apply()}
                                Text(if (screenshots) t("Saathi shares your goal, screen labels and app screenshots with OpenAI.",
                                    "साथी आपका लक्ष्य, स्क्रीन पर दिखने वाले नाम और ऐप के स्क्रीनशॉट OpenAI को भेजता है।")
                                    else t("Saathi shares your goal and screen labels with OpenAI.",
                                    "साथी आपका लक्ष्य और स्क्रीन पर दिखने वाले नाम OpenAI को भेजता है।"),style=MaterialTheme.typography.bodySmall)
                                Text(t("With hands-free on, your microphone streams to OpenAI during the guide. You make every tap and swipe.",
                                    "हैंड्स-फ़्री चालू होने पर गाइड के दौरान आपके माइक की आवाज़ सीधे OpenAI को जाती है। हर टैप और स्वाइप आप करते हैं।"),style=MaterialTheme.typography.bodySmall)
                                TextButton({options=!options}) {Text(t("Voice & privacy","आवाज़ और गोपनीयता"))}
                                if(options) {
                                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                                        Option(t("Share app screenshots with Luna","ऐप के स्क्रीनशॉट Luna को भेजें"),screenshots){
                                            screenshots = it
                                            prefs.edit().putBoolean("screenshots", it).apply()
                                        }
                                        if (screenshots) Text(t("Sent to OpenAI when choosing or explaining a step. Images may include personal details such as saved addresses.",
                                            "अगला चरण चुनते या समझाते समय तस्वीर OpenAI को जाती है। इसमें सहेजे गए पतों जैसी निजी जानकारी दिख सकती है।"),style=MaterialTheme.typography.bodySmall)
                                    }
                                    Option(t("Read instructions aloud","निर्देश सुनें"),read){read=it;prefs.edit().putBoolean("read",it).apply()}
                                    if(read) Option(t("Use device voice instead of OpenAI","OpenAI की जगह फ़ोन की आवाज़ इस्तेमाल करें"),device){device=it;prefs.edit().putBoolean("device",it).apply()}
                                    Text(t("Labels can contain personal information. Field values and notifications stay private. Saathi may look up public documentation.",
                                        "दिखने वाले नामों में निजी जानकारी हो सकती है। फ़ॉर्म के मान और सूचनाएँ निजी रहती हैं। साथी सार्वजनिक सहायता सामग्री देख सकता है।"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun LanguagePicker(availableHeight: Dp, select: (String) -> Unit) {
    val background = Brush.verticalGradient(listOf(Color(0xFFF1E8F5), paper, paper))
    Column(
        Modifier.fillMaxSize().background(background).verticalScroll(rememberScrollState())
            .heightIn(min = availableHeight).padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(96.dp).background(Color(0xFFE8DAED), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(82.dp).background(Color(0xFFFFFAFC), CircleShape), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.saathi_mark), null, Modifier.size(62.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Saathi · साथी", color = plum, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(32.dp))
        Column(Modifier.semantics { heading() }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Choose your language", fontSize = 27.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text("अपनी भाषा चुनें", fontSize = 27.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        for ((id, name) in listOf("en" to "English", "hi" to "हिन्दी")) {
            if (id == "hi") Spacer(Modifier.height(12.dp))
            Surface(onClick = { select(id) }, modifier = Modifier.widthIn(max = 412.dp).fillMaxWidth(),
                shape = RoundedCornerShape(18.dp), color = Color.White, border = BorderStroke(1.dp, Color(0xFFD8CCDC))) {
                Row(Modifier.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(lavender, RoundedCornerShape(12.dp)).clearAndSetSemantics {},
                        contentAlignment = Alignment.Center) {
                        Text(if (id == "en") "A" else "अ", color = plum, fontSize = 22.sp)
                    }
                    Text(name, Modifier.weight(1f).padding(start = 15.dp), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text("›", Modifier.clearAndSetSemantics {}, color = plum, fontSize = 24.sp)
                }
            }
        }
    }
}

@Composable private fun Option(label:String,value:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(value=value,onValueChange=change),verticalAlignment=Alignment.CenterVertically) {
        Checkbox(value,null); Text(label,Modifier.padding(start=12.dp))
    }
}
