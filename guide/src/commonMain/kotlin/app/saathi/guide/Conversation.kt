package app.saathi.guide

object Conversation {
    private val word = Regex("""[\p{L}\p{M}\p{N}]+""")

    /** The mic may hear a fragment, and Hindi ASR can spell spoken English labels
     * in Devanagari. Match the closest stretch of the script in word order. */
    fun isNarration(heard: String, line: String): Boolean {
        fun tokens(text: String) = word.findAll(text.lowercase().replace('ँ', 'ं').replace("़", "")).map { it.value }.toList()
        val input = tokens(heard)
        val script = tokens(line)
        if (input.isEmpty()) return true
        if (input == script) return true
        if (command(heard) != null || yes(heard) || decline(heard)) return false
        if (input.size == 1) return input.single() in script
        if (input.last() !in script && (command(input.last()) != null || yes(input.last()) || decline(input.last()))) return false
        val row = IntArray(script.size + 1)
        var closest = input.size
        for ((i, token) in input.withIndex()) {
            var diagonal = row[0]
            row[0] = i + 1
            closest = row[0]
            for (j in script.indices) {
                val above = row[j + 1]
                row[j + 1] = minOf(above + 1, row[j] + 1, diagonal + if (token == script[j]) 0 else 1)
                diagonal = above
                closest = minOf(closest, row[j + 1])
            }
        }
        return closest <= input.size / 3 && input.size <= script.size + 1
    }
    fun words(text: String) = text.trim().lowercase().replace('’', '\'').trimEnd('.', '!', '।', '॥')
        .replace(",", "").replace(Regex("\\s+"), " ")
    fun yes(text: String) = words(text) in setOf(
        "yes", "yeah", "yep", "yes i did", "i did", "yes please", "yes thanks", "sure", "okay",
        "हाँ", "हां", "हाँ जी", "हां जी", "जी हाँ", "जी हां", "जी", "हाँ हो गया", "हाँ मिल गया"
    )
    fun decline(text: String) = words(text) in setOf(
        "no", "nope", "no thanks", "no thank you", "nothing else", "that's all", "i'm done",
        "no that's all", "no i'm good", "नहीं", "नहीं धन्यवाद", "और कुछ नहीं", "बस इतना ही", "नहीं और कुछ नहीं चाहिए"
    )
    fun command(text:String): VoiceCommand? = voiceCommand(text) ?: when(words(text).removePrefix("साथी ").removePrefix("कृपया ")) {
        "गाइड रोकें","गाइड बंद करें","गाइड बंद करो","गाइड रोको","बंद करो","बंद करें","मार्गदर्शन बंद करें","मार्गदर्शन रोकें" -> VoiceCommand.stop
        "दोहराएँ","दोहराएं","दोहराओ","फिर से बताइए","फिर से बताएं","फिर से बताओ","दोबारा बताइए","दोबारा बताएं","फिर से कहें","यह चरण दोहराएँ" -> VoiceCommand.repeat
        "मैं अटक गया हूँ","मैं अटक गई हूँ","मैं अटक गया हूं","मैं अटक गई हूं","मैं फँस गया हूँ","मैं फँस गई हूँ" -> VoiceCommand.stuck
        "चरण पर वापस जाएँ","चरण पर वापस जाएं","चरण पर वापस जाओ","निर्देश पर वापस जाएँ","वापस चरण पर जाएँ","वापस चलें","मार्गदर्शन जारी रखें","गाइड जारी रखें" -> VoiceCommand.resume
        else -> null
    }
}
