package app.saathi.guide

data class Control(val id: String, val label: String, val role: String, val actionable: Boolean,
                   val states: List<String> = emptyList())
data class Screen(val headings: List<String>, val controls: List<Control>, val scrollable: Boolean,
                  val surface: String = "settings", val scrollGestures: List<Gesture>? = null)
enum class AdviceKind { highlight, sign_in, scroll, clarify, complete, info }
enum class Gesture(val dx: Int, val dy: Int) {
    tap(0, 0), swipe_up(0, -1), swipe_down(0, 1), swipe_left(-1, 0), swipe_right(1, 0)
}
data class Advice(val kind: AdviceKind, val targetId: String?, val message: String, val gesture: Gesture? = null)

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
