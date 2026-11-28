package app.saathi.guide

data class Control(val id: String, val label: String, val role: String, val actionable: Boolean)
data class Screen(val headings: List<String>, val controls: List<Control>, val scrollable: Boolean,
                  val surface: String = "settings")
enum class AdviceKind { highlight, scroll, clarify, complete, info }
data class Advice(val kind: AdviceKind, val targetId: String?, val message: String)

/** Only the client that observed the screen can authorize painting a target. */
fun Advice.validFor(request: Screen, current: Screen): Boolean {
    if (request != current || message.isBlank()) return false
    return when (kind) {
        AdviceKind.highlight -> current.controls.singleOrNull { it.id == targetId }?.actionable == true
        AdviceKind.scroll -> targetId == null && current.scrollable
        else -> targetId == null
    }
}
