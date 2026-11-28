package app.saathi

import android.graphics.Rect
import android.view.WindowInsets
import android.view.WindowMetrics
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.saathi.guide.Control
import app.saathi.guide.Screen

/** Expose navigation affordances. The model selects the target and writes the instruction. */
internal object NavigationReader {
    fun read(windows: List<AccessibilityWindowInfo>, app: AccessibilityNodeInfo?,
             homePackage: String?, settingsLabel: String, ownPackage: String, metrics: WindowMetrics): Observation {
        val system = windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_SYSTEM && (it.isActive || it.isFocused)
        }?.root?.takeIf { it.packageName?.toString() == "com.android.systemui" }
        val shade = system?.takeIf { root ->
            listOf("notification_panel", "quick_settings_container", "qs_frame").any { id ->
                root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").any { it.isVisibleToUser }
            }
        }
        val controls = mutableListOf<Control>()
        val bounds = mutableMapOf<String, Rect>()
        fun add(label: String, role: String, rect: Rect) {
            if (!rect.intersect(metrics.bounds) || rect in bounds.values || controls.size >= 64) return
            val id = "c${controls.size}"
            controls += Control(id, label, role, true)
            bounds[id] = rect
        }

        val screen = metrics.bounds
        val statusHeight = metrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
        if (statusHeight > 0) {
            add("Top edge of screen", "SwipeDownGesture", Rect(screen.left + screen.width() / 4, screen.top,
                screen.right - screen.width() / 4, screen.top + statusHeight))
        }
        if (shade != null) {
            // Only OS-owned footer controls. Resource names are static, whereas tile
            // descriptions and notifications can contain account names or messages.
            fun collect(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 12 || !node.isVisibleToUser || node.packageName?.toString() != "com.android.systemui") return
                val resource = node.viewIdResourceName?.substringAfterLast('/')
                if (node.isEnabled && node.isClickable && resource != null) {
                    add(resource.removeSuffix("_container").replace('_', ' '), "Button", Rect().also(node::getBoundsInScreen))
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, depth + 1) }
            }
            for (id in listOf("qs_footer_actions", "qs_footer", "quick_settings_footer")) {
                shade.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").forEach { collect(it, 0) }
            }
        } else if (app != null && app.packageName?.toString() == homePackage && settingsLabel.isNotBlank()) {
            // Expose only the actual Settings shortcut, never a list of installed apps.
            app.findAccessibilityNodeInfosByText(settingsLabel).filter {
                it.isVisibleToUser && it.isEnabled && it.isClickable &&
                    (it.text?.toString() == settingsLabel || it.contentDescription?.toString() == settingsLabel)
            }.forEach { add(settingsLabel, "App shortcut", Rect().also(it::getBoundsInScreen)) }
        }
        val surface = when {
            shade != null -> "Quick Settings and notification shade"
            app?.packageName?.toString() == ownPackage -> "Saathi"
            homePackage != null && app?.packageName?.toString() == homePackage -> "Home launcher"
            else -> "Outside Settings"
        }
        return Observation(shade?.windowId ?: app?.windowId ?: -1,
            Screen(listOf(surface), controls, false, "navigation"), bounds)
    }
}
