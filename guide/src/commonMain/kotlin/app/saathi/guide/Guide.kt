package app.saathi.guide

data class Control(val id: String, val label: String, val role: String, val actionable: Boolean,
                   val states: List<String> = emptyList())
data class Screen(val headings: List<String>, val controls: List<Control>, val scrollable: Boolean,
                  val surface: String = "settings", val scrollGestures: List<Gesture>? = null)
enum class AdviceKind { highlight, sign_in, scroll, clarify, complete, info }
enum class Gesture(val dx: Int, val dy: Int) {
    tap(0, 0), swipe_up(0, -1), swipe_down(0, 1), swipe_left(-1, 0), swipe_right(1, 0)
}
data class Source(val title: String, val url: String)
data class Advice(val kind: AdviceKind, val targetId: String?, val message: String, val gesture: Gesture? = null,
                  val replan: Boolean = false, val confirmed: List<String> = emptyList(),
                  val sources: List<Source> = emptyList(), val confirmingCompletion: Boolean = false)

// The service can return a manual navigation instruction without a target. Illustrate
// an explicit swipe in the card without assuming where a control is on this device.
private val englishSwipe = Regex("""(?:^|[,;:.!]\s*|\bthen\s+)(?:please\s+)?swipe\s+(up|down|left|right)(?:wards?)?\b""", RegexOption.IGNORE_CASE)
private val hindiSwipe = Regex("""(ऊपर|नीचे|बाएँ|बाएं|दाएँ|दाएं)(?:\s+की\s+(?:ओर|तरफ़|तरफ))?\s+स्वाइप\s+(?:करें|कीजिए|करो)""")

fun Advice.illustratedGesture(): Gesture? {
    if (gesture != null || kind != AdviceKind.info) return gesture
    val direction = englishSwipe.find(message.trim())?.groupValues?.get(1)?.lowercase()
        ?: hindiSwipe.find(message)?.groupValues?.get(1)
    return when (direction) {
        "up", "ऊपर" -> Gesture.swipe_up
        "down", "नीचे" -> Gesture.swipe_down
        "left", "बाएँ", "बाएं" -> Gesture.swipe_left
        "right", "दाएँ", "दाएं" -> Gesture.swipe_right
        else -> null
    }
}

/** Only the client that observed the screen can authorize painting a target. */
fun Advice.validFor(request: Screen, current: Screen): Boolean {
    if (request != current || message.isBlank()) return false
    return when (kind) {
        AdviceKind.sign_in -> current.surface in setOf("app", "settings") && gesture == Gesture.tap &&
            current.controls.singleOrNull { it.id == targetId && it.actionable }?.let {
                it.role !in setOf("SwipeDownGesture", "SwipeUpGesture", "SeekBar", "TextField")
            } == true
        AdviceKind.highlight -> {
            val target = current.controls.singleOrNull { it.id == targetId && it.actionable } ?: return false
            when (target.role) {
                "SwipeDownGesture" -> gesture == Gesture.swipe_down
                "SwipeUpGesture" -> gesture == Gesture.swipe_up
                "SeekBar" -> gesture != null
                else -> gesture == Gesture.tap
            }
        }
        AdviceKind.scroll -> targetId == null && current.scrollable && gesture != null &&
            gesture != Gesture.tap && (current.scrollGestures == null || gesture in current.scrollGestures)
        else -> targetId == null && gesture == null
    }
}
