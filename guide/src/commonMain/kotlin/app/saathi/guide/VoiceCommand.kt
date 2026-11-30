package app.saathi.guide

enum class VoiceCommand { repeat, stop, stuck, resume }

/** Match a whole utterance, so a question such as “What does stop do?” remains a question. */
fun voiceCommand(transcript: String): VoiceCommand? {
    val words = transcript.lowercase().replace("’", "'").trim().trimEnd('.', '!', '?')
        .removePrefix("saathi, ").removePrefix("please ").removeSuffix(" please").trim()
    return when (words) {
        "stop", "stop guide", "stop the guide", "end guide", "end the guide" -> VoiceCommand.stop
        "repeat", "repeat that", "repeat the step", "say that again" -> VoiceCommand.repeat
        "i'm stuck", "i am stuck", "stuck" -> VoiceCommand.stuck
        "resume", "resume guide", "back to step", "continue the guide" -> VoiceCommand.resume
        else -> null
    }
}
