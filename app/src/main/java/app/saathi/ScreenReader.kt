package app.saathi

import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import app.saathi.guide.Control
import app.saathi.guide.Gesture
import app.saathi.guide.Screen

internal data class Observation(val windowId: Int, val screen: Screen, val bounds: Map<String, Rect>,
                                val scrollBounds: Rect? = null, val originPackage: String? = null, val imageMasks: List<Rect>? = null)

/** Extract a bounded semantic description. Keep the geometry local to this device. */
internal object ScreenReader {
    private val privatePage = Regex(
        "password|passcode|credential|fingerprint|face unlock|screen lock|accounts?\\b|payment|wallet|" +
            "wi.fi|^internet$|bluetooth|security|privacy|notification history|personal (info|data)|" +
            "emergency information|developer options|reset options|sim cards?|पासवर्ड|पासकोड|फ़िंगरप्रिंट|फिंगरप्रिंट|स्क्रीन लॉक|भुगतान|वॉलेट|वाई.?फ़ाई|^इंटरनेट$|ब्लूटूथ|गोपनीयता",
        RegexOption.IGNORE_CASE
    )
    private val privateLabel = Regex("""@|(?:\d[ -]?){6,}|(?:[0-9a-fA-F]{2}:){3}""")
    private val accountPrompt = Regex(
        """\b(?:choose|select|pick|use) (?:an? |your |another )?account\b|\b(?:one.time|verification) code\b""",
        RegexOption.IGNORE_CASE
    )
    private val credentialHint = Regex("""user.?name|e.?mail|password|passcode|verification|one.?time|\botp\b""",
        RegexOption.IGNORE_CASE)

    private fun safeLabel(raw: CharSequence?): String {
        val value = raw?.toString()?.trim().orEmpty()
        return value.takeIf { it.length in 1..120 && !privateLabel.containsMatchIn(it) }.orEmpty()
    }

    private val AccessibilityNodeInfo.isField: Boolean
        get() = isEditable || className == "android.widget.EditText"

    private fun textOf(node: AccessibilityNodeInfo): String {
        if (node.isPassword || node.isField || (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) return ""
        val id = node.viewIdResourceName.orEmpty().substringAfterLast('/')
        if (id.contains("summary", true) || id.contains("value", true)) return ""
        return safeLabel(node.text).ifEmpty { safeLabel(node.contentDescription) }
    }

    @Suppress("DEPRECATION")
    private fun linkedLabel(node: AccessibilityNodeInfo): String {
        val labels = if (Build.VERSION.SDK_INT >= 36) node.labeledByList else listOfNotNull(node.labeledBy)
        return labels.filter { it.windowId == node.windowId && it.isVisibleToUser }
            .map(::textOf).filter(String::isNotBlank).distinct().joinToString(" · ").take(145)
    }

    private fun credentialField(node: AccessibilityNodeInfo): Boolean {
        val variation = node.inputType and InputType.TYPE_MASK_VARIATION
        val email = (node.inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            variation in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
        return email || credentialHint.containsMatchIn(node.hintText ?: "") ||
            credentialHint.containsMatchIn(node.viewIdResourceName.orEmpty().substringAfterLast('/'))
    }

    private fun statesOf(node: AccessibilityNodeInfo) = buildList {
        if (node.isField && node.isFocused) add("focused")
        if (node.isSelected) add("selected")
        val expanded = if (Build.VERSION.SDK_INT >= 36) node.expandedState else 0
        when {
            expanded == AccessibilityNodeInfo.EXPANDED_STATE_PARTIAL -> add("partially expanded")
            expanded == AccessibilityNodeInfo.EXPANDED_STATE_FULL -> add("expanded")
            expanded == AccessibilityNodeInfo.EXPANDED_STATE_COLLAPSED -> add("collapsed")
            AccessibilityAction.ACTION_COLLAPSE in node.actionList && AccessibilityAction.ACTION_EXPAND !in node.actionList -> add("expanded")
            AccessibilityAction.ACTION_EXPAND in node.actionList && AccessibilityAction.ACTION_COLLAPSE !in node.actionList -> add("collapsed")
        }
    }

    private fun scrollGestures(node: AccessibilityNodeInfo): List<Gesture>? {
        val actions = node.actionList
        val directions = buildList {
            // Android names the movement of the content viewport. Saathi draws the finger.
            if (AccessibilityAction.ACTION_SCROLL_DOWN in actions) add(Gesture.swipe_up)
            if (AccessibilityAction.ACTION_SCROLL_UP in actions) add(Gesture.swipe_down)
            if (AccessibilityAction.ACTION_SCROLL_RIGHT in actions) add(Gesture.swipe_left)
            if (AccessibilityAction.ACTION_SCROLL_LEFT in actions) add(Gesture.swipe_right)
        }
        if (directions.isNotEmpty()) return directions
        val vertical = node.className == "android.widget.ScrollView" ||
            node.className == "android.widget.ListView" || node.collectionInfo?.columnCount == 1
        if (!vertical) return null
        return buildList {
            if (AccessibilityAction.ACTION_SCROLL_FORWARD in actions) add(Gesture.swipe_up)
            if (AccessibilityAction.ACTION_SCROLL_BACKWARD in actions) add(Gesture.swipe_down)
        }
    }

    fun isPrivateTitle(title: CharSequence?) = privatePage.containsMatchIn(title?.trim() ?: "")

    private fun canObserve(root: AccessibilityNodeInfo, windowTitle: String, resumingSignIn: Boolean): Boolean {
        if (isPrivateTitle(windowTitle)) return false
        val needsPageTitle = windowTitle.isBlank() || windowTitle.equals("Settings", ignoreCase = true)
        var visited = 0
        fun allowed(node: AccessibilityNodeInfo, insideControl: Boolean, depth: Int): Boolean {
            if (!node.isVisibleToUser) return true
            if (depth > 30 || ++visited > 650 || node.isPassword ||
                (android.os.Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) return false
            if (node.isField) return !resumingSignIn || !credentialField(node)
            val control = insideControl || (node.isEnabled && (node.isClickable || node.isCheckable ||
                node.className?.toString()?.substringAfterLast('.') == "SeekBar"))
            val pageTitle = node.isHeading || (needsPageTitle && !control) ||
                node.viewIdResourceName.orEmpty().contains("toolbar", ignoreCase = true)
            if (pageTitle || resumingSignIn) {
                val label = textOf(node)
                if ((pageTitle && privatePage.containsMatchIn(label)) ||
                    (resumingSignIn && accountPrompt.containsMatchIn(label))) return false
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                if (!allowed(child, control, depth + 1)) return false
            }
            return true
        }
        return allowed(root, false, 0)
    }

    fun read(root: AccessibilityNodeInfo, windowTitle: String, viewport: Rect, surface: String,
             resumingSignIn: Boolean = false): Observation? {
        // Classify locally before building any model input, including when the user presses Done.
        if (!canObserve(root, windowTitle, resumingSignIn)) return null
        val headings = linkedSetOf<String>()
        if (windowTitle.length in 1..120 && !privateLabel.containsMatchIn(windowTitle)) headings.add(windowTitle)
        val controls = mutableListOf<Control>()
        val bounds = mutableMapOf<String, Rect>()
        val masks = mutableListOf<Rect>()
        var allowImage = true
        var visited = 0
        var privateScreen = false
        val scrollRegions = mutableListOf<Pair<Rect, List<Gesture>?>>()

        // Clickable Settings rows often hold their label in a non-clickable child.
        fun visit(node: AccessibilityNodeInfo, ownerLabels: MutableList<String>? = null, depth: Int = 0) {
            if (privateScreen || !node.isVisibleToUser || depth > 30 || ++visited > 650) return
            if (node.isPassword || (android.os.Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) {
                privateScreen = true
                return
            }
            val viewId = node.viewIdResourceName.orEmpty().substringAfterLast('/')
            if (node.isField || viewId.contains("summary", true) || viewId.contains("value", true) ||
                privateLabel.containsMatchIn(node.text ?: "") || privateLabel.containsMatchIn(node.contentDescription ?: "")) {
                val mask = Rect().also(node::getBoundsInScreen)
                if (mask.isEmpty || (node.isField && credentialField(node))) allowImage = false
                else masks.add(mask)
            }
            if (node.isField) {
                // Field text, content descriptions, state descriptions and descendants can include the value.
                if (!node.isEditable || !node.isEnabled || controls.size >= 64 || credentialField(node)) return
                val name = linkedLabel(node).ifEmpty { safeLabel(node.hintText) }.ifEmpty { "Text field" }
                if (credentialHint.containsMatchIn(name)) return
                val rect = Rect().also(node::getBoundsInScreen)
                if (!rect.intersect(viewport)) return
                val id = "c${controls.size}"
                controls += Control(id, name, "TextField", true, statesOf(node))
                bounds[id] = rect
                return
            }
            if (node.isScrollable) {
                val visible = Rect().also(node::getBoundsInScreen)
                if (visible.intersect(viewport)) {
                    scrollRegions += visible to scrollGestures(node)
                }
            }
            val role = node.className?.toString().orEmpty().substringAfterLast('.').take(48)
            val actionable = node.isEnabled && (node.isClickable || node.isCheckable || role == "SeekBar" ||
                AccessibilityAction.ACTION_CLICK in node.actionList)
            val labels = if (actionable) mutableListOf<String>() else ownerLabels
            val label = textOf(node)
            if (label.isNotEmpty()) {
                if (labels != null) labels.add(label)
                else if (headings.size < 16 && (surface == "settings" || node.isHeading)) headings.add(label)
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, labels, depth + 1) }
            if (!actionable || controls.size >= 64) return
            val title = labels.orEmpty().distinct().joinToString(" · ").take(145).ifBlank { linkedLabel(node) }
            val rect = Rect().also(node::getBoundsInScreen)
            if (title.isBlank()) {
                // Some OEMs expose an unlabeled switch inside a labeled, clickable row.
                if (node.isCheckable) ownerLabels?.add(if (node.isChecked) "on" else "off")
                return
            }
            if (!rect.intersect(viewport)) return
            val id = "c${controls.size}"
            val state = if (node.isCheckable) (if (node.isChecked) " (on)" else " (off)") else ""
            controls += Control(id, title + state, role.ifBlank { "Control" }, true, statesOf(node))
            bounds[id] = rect
        }
        visit(root)
        if (privateScreen || visited > 650) return null
        val scrollBounds = scrollRegions.maxByOrNull { (r, _) -> r.width().toLong() * r.height() }?.first
        // A collapsing header and its child list can scroll in different directions
        // at the same touch point. Both contribute to what the user's swipe can do.
        val directions = scrollBounds?.let { region ->
            val atCue = scrollRegions.filter { (r, _) -> r.contains(region.centerX(), region.centerY()) }
            if (atCue.any { it.second == null }) null else atCue.flatMap { it.second.orEmpty() }.distinct()
        }
        return Observation(root.windowId, Screen(headings.toList(), controls, scrollBounds != null,
            surface = surface, scrollGestures = directions), bounds, scrollBounds, root.packageName?.toString(), masks.takeIf { allowImage })
    }
}
