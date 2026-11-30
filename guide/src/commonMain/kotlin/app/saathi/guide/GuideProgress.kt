package app.saathi.guide

/** Compare settled screens only after an observed interaction, never on a timer. */
class GuideProgress {
    val confirmed = linkedSetOf<String>()
    private data class Attempt(val from: Screen, val action: String, val to: Screen)
    private var pending: Pair<Screen, String>? = null
    private val attempts = ArrayDeque<Attempt>()
    private val recovered = mutableSetOf<Screen>()

    fun attempted(screen: Screen, action: String) { pending = screen to action }

    fun settled(screen: Screen): Boolean {
        val (from, action) = pending ?: return false
        pending = null
        val latest = Attempt(from, action, screen)
        val repeated = from == screen && attempts.lastOrNull() == latest
        if (attempts.size == 12) attempts.removeFirst()
        attempts.addLast(latest)
        return repeated
    }

    fun repeatsRoute(screen: Screen, action: String): Boolean {
        if (attempts.lastOrNull()?.to != screen) return false
        return attempts.any { it.from == screen && it.to != screen && it.action == action }
    }

    fun recentAttempts(): String = attempts.takeLast(3).joinToString("; ") {
        "${it.from.headings.firstOrNull().orEmpty().take(32)}: ${it.action.take(32)} → ${it.to.headings.firstOrNull().orEmpty().take(32)}"
    }

    fun allowRecovery(screen: Screen): Boolean {
        val fresh = recovered.add(screen)
        if (fresh) attempts.forEach { recovered.add(it.from) }
        discardAttempts()
        return fresh
    }

    fun discardAttempts() {
        pending = null
        attempts.clear()
    }

    fun newEvidence() {
        discardAttempts()
        recovered.clear()
    }
}
