package app.saathi

import android.content.Context

internal object SaathiLanguage {
    @Volatile var code = "en"
        private set
    fun load(context: Context) { code = context.getSharedPreferences("saathi", 0).getString("language", "en") ?: "en" }
    fun choose(context: Context, language: String) {
        code = if (language == "hi") "hi" else "en"
        context.getSharedPreferences("saathi", 0).edit().putString("language", code).apply()
    }
    fun text(en: String, hi: String) = if (code == "hi") hi else en
    fun ui(s:String) = if (code == "hi") hindi[s] ?: s else s
    private val hindi = mapOf(
        "Ask" to "सवाल पूछें",
        "Speak" to "बोलें",
        "Stop" to "रोकें",
        "Repeat" to "दोहराएँ",
        "Move" to "जगह बदलें",
        "New goal" to "नया लक्ष्य",
        "Change goal" to "लक्ष्य बदलें",
        "I’m stuck" to "मुझे मदद चाहिए",
        "Cancel" to "रद्द करें",
        "Answer" to "जवाब दें",
        "Resume" to "जारी रखें",
        "Done" to "हो गया",
        "Back to step" to "चरण पर लौटें",
        "Finished typing" to "लिख लिया",
        "Retry" to "फिर कोशिश करें",
        "Send" to "भेजें",
        "Your reply" to "आपका जवाब",
        "Ask about this step" to "इस चरण के बारे में पूछें",
        "Finding another way…" to "दूसरा रास्ता ढूँढ रहा हूँ…",
        "Reading this screen…" to "स्क्रीन पढ़ रहा हूँ…",
        "Preparing your guide…" to "गाइड तैयार हो रही है…",
        "Thinking about your question…" to "आपके सवाल का जवाब ढूँढ रहा हूँ…",
        "Choose your account and sign in privately. When you’re back in the app, tap Resume." to "अपना खाता चुनें और निजी तौर पर साइन इन करें। ऐप में लौटकर जारी रखें पर टैप करें।",
        "Guidance is still paused here. Leave this screen, then tap Done to continue." to "गाइड अभी रुकी हुई है। इस स्क्रीन से बाहर आकर हो गया पर टैप करें।",
        "Guidance is paused for privacy. When you’ve finished here, leave this screen and tap Done." to "गोपनीयता के लिए गाइड रुकी है। काम पूरा होने पर इस स्क्रीन से बाहर आकर हो गया पर टैप करें।",
        "Guidance unavailable. Check your internet connection and try again." to "गाइड उपलब्ध नहीं है। इंटरनेट कनेक्शन जाँचें और फिर कोशिश करें।",
        "Couldn’t prepare the guide. Tap Retry to try again." to "गाइड तैयार नहीं हुई। फिर कोशिश करें पर टैप करें।",
        "Saathi can’t read this screen. Continue manually and guidance will resume on a readable screen." to "साथी इस स्क्रीन को पढ़ नहीं सकता। खुद आगे बढ़ें, अगली उपलब्ध स्क्रीन पर गाइड फिर शुरू होगी।",
        "I couldn’t get an answer. You can ask again or return to the step." to "जवाब नहीं मिल सका। फिर से पूछें या चरण पर लौटें।",
        "Speak your goal" to "अपना लक्ष्य बोलें",
        "Talk to Saathi" to "साथी से बात करें",
        "Finish speaking" to "बोलना पूरा हुआ",
        "Try microphone" to "माइक फिर आज़माएँ",
        "Ready to listen" to "सुनने के लिए तैयार हूँ",
        "Microphone permission is needed to speak. You can still type in Saathi." to "बोलने के लिए माइक की अनुमति दें। आप साथी में लिखकर भी बता सकते हैं।",
        "Listening… Pause when you’re finished." to "सुन रहा हूँ… अपनी बात पूरी करके रुकें।",
        "Processing your request…" to "आपकी बात समझ रहा हूँ…",
        "Couldn’t process that voice turn. Try again or type your message." to "आपकी बात समझ नहीं आई। फिर से बोलें या लिखें।",
        "Ask a question, or say “repeat”, “I’m stuck”, or “stop”." to "सवाल पूछें या कहें “दोहराएँ”, “मुझे मदद चाहिए” या “गाइड रोकें”।"
    )
}
