package app.saathi

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import app.saathi.guide.Control
import app.saathi.guide.Screen

internal data class Observation(val windowId: Int, val screen: Screen, val bounds: Map<String, Rect>,
                                val scrollBounds: Rect? = null)

/** Extract a bounded semantic description. Keep the geometry local to this device. */
internal object ScreenReader {
    private val privatePage = Regex(
        "password|passcode|credential|fingerprint|face unlock|screen lock|accounts?\\b|payment|wallet|" +
            "wi.fi|^internet$|bluetooth|security|privacy|notification history|personal (info|data)|" +
            "emergency information|developer options|reset options|sim cards?",
        RegexOption.IGNORE_CASE
    )
    private val privateLabel = Regex("""@|(?:\d[ -]?){6,}|(?:[0-9a-fA-F]{2}:){3}""")

    private fun textOf(node: AccessibilityNodeInfo): String {
        if (node.isPassword || node.isEditable) return ""
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/')
        if (id.contains("summary", true) || id.contains("value", true)) return ""
        val value = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
        return value.takeIf { it.length in 1..120 && !privateLabel.containsMatchIn(it) }.orEmpty()
    }

    fun read(root: AccessibilityNodeInfo, windowTitle: String, viewport: Rect): Observation? {
        if (privatePage.containsMatchIn(windowTitle)) return null
        val headings = linkedSetOf<String>()
        if (windowTitle.length in 1..120 && !privateLabel.containsMatchIn(windowTitle)) headings.add(windowTitle)
        val needsPageTitle = windowTitle.isBlank() || windowTitle.equals("Settings", ignoreCase = true)
        val controls = mutableListOf<Control>()
        val bounds = mutableMapOf<String, Rect>()
        var visited = 0
        var privateScreen = false
        var scrollBounds: Rect? = null
        var scrollArea = 0L

        // Clickable Settings rows often hold their label in a non-clickable child.
        fun visit(node: AccessibilityNodeInfo, ownerLabels: MutableList<String>? = null, depth: Int = 0) {
            if (!node.isVisibleToUser || depth > 30 || ++visited > 650) return
            if (node.isPassword || node.isEditable || (android.os.Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) {
                privateScreen = true
                return
            }
            if (node.isScrollable) {
                val visible = Rect().also(node::getBoundsInScreen)
                if (visible.intersect(viewport)) {
                    val area = visible.width().toLong() * visible.height()
                    if (area > scrollArea) {
                        scrollArea = area
                        scrollBounds = visible
                    }
                }
            }
            val role = node.className?.toString().orEmpty().substringAfterLast('.').take(48)
            val actionable = node.isEnabled && (node.isClickable || node.isCheckable || role == "SeekBar")
            val labels = if (actionable) mutableListOf<String>() else ownerLabels
            val label = textOf(node)
            if (label.isNotEmpty()) {
                if (labels != null) labels.add(label)
                else if (headings.size < 16) headings.add(label)
                val pageTitle = node.viewIdResourceName.orEmpty().contains("toolbar", ignoreCase = true) ||
                    (needsPageTitle && (node.isHeading || labels == null))
                if (pageTitle && privatePage.containsMatchIn(label)) privateScreen = true
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, labels, depth + 1) }
            if (!actionable || controls.size >= 64) return
            val title = labels.orEmpty().distinct().joinToString(" · ").take(145)
            val rect = Rect().also(node::getBoundsInScreen)
            if (title.isBlank()) {
                // Some OEMs expose an unlabeled switch inside a labeled, clickable row.
                if (node.isCheckable) ownerLabels?.add(if (node.isChecked) "on" else "off")
                return
            }
            if (!rect.intersect(viewport)) return
            val id = "c${controls.size}"
            val state = if (node.isCheckable) (if (node.isChecked) " (on)" else " (off)") else ""
            controls += Control(id, title + state, role.ifBlank { "Control" }, true)
            bounds[id] = rect
        }
        visit(root)
        if (privateScreen || visited > 650) return null
        return Observation(root.windowId, Screen(headings.toList(), controls, scrollBounds != null), bounds, scrollBounds)
    }
}
