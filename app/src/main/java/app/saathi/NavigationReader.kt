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
    fun read(system: AccessibilityNodeInfo?, app: AccessibilityNodeInfo?, homePackage: String?,
             launcherLabels: Set<String>, ownPackage: String, metrics: WindowMetrics,
             windows: List<AccessibilityWindowInfo>, homeGestureHeight: Int): Observation {
        val shade = system?.takeIf { root ->
            listOf("notification_panel", "quick_settings_container", "qs_frame").any { id ->
                root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").any { it.isVisibleToUser }
            }
        }
        val controls = mutableListOf<Control>()
        val bounds = mutableMapOf<String, Rect>()
        var drawerBounds: Rect? = null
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
        } else if (system == null && app != null && app.packageName?.toString() == homePackage) {
            // Match visible shortcuts locally. Exclude widgets, search text and app suggestions' descriptions.
            var count = 0
            var onWorkspace = false
            fun visit(node: AccessibilityNodeInfo, depth: Int) {
                if (++count > 650 || depth > 30 || !node.isVisibleToUser || node.isEditable || node.isPassword ||
                    node.packageName?.toString() != homePackage || node.className?.endsWith("AppWidgetHostView") == true) return
                val box = Rect().also(node::getBoundsInScreen)
                val id = node.viewIdResourceName?.substringAfterLast('/')
                if (id == "workspace" || id == "hotseat" ||
                    (homePackage == "com.sec.android.app.launcher" && id in setOf("hotseat_container", "hotseat_cell_layout"))) {
                    onWorkspace = true
                }
                val label = listOf(node.text, node.contentDescription).mapNotNull { it?.toString() }
                    .firstOrNull { it in launcherLabels }
                if (node.isEnabled && node.isClickable && label != null) add(label, "App shortcut", box)
                for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it, depth + 1) }
                if (node.isScrollable && box.intersect(screen) && drawerBounds == null) drawerBounds = box
            }
            visit(app, 0)
            if (onWorkspace) {
                add("Swipe up on the Home screen to open the apps menu (app drawer)", "SwipeUpGesture",
                    Rect(screen.centerX() - screen.width()/8, screen.centerY(),
                        screen.centerX() + screen.width()/8, screen.centerY() + screen.height()/9))
            }
        } else if (system == null && app?.packageName?.toString() == ownPackage) {
            val home = windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
                .mapNotNull { it.root }.filter { it.packageName?.toString() == "com.android.systemui" }
                .flatMap { it.findAccessibilityNodeInfosByViewId("com.android.systemui:id/home").asSequence() }
                .firstOrNull { it.isClickable && it.isVisibleToUser }
            val bottom = metrics.windowInsets.getInsets(WindowInsets.Type.tappableElement()).bottom
            val navBar = metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val gestureInset = metrics.windowInsets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            val edge = if (bottom == 0) maxOf(navBar, gestureInset, homeGestureHeight) else homeGestureHeight
            if (home != null) add("Home", "Button", Rect().also(home::getBoundsInScreen))
            else if (edge > 0) add("Bottom edge Home gesture", "SwipeUpGesture",
                Rect(screen.centerX() - screen.width()/8, screen.bottom - edge, screen.centerX() + screen.width()/8, screen.bottom))
        }
        val surface = when {
            shade != null -> "Quick Settings and notification shade"
            app?.packageName?.toString() == ownPackage -> "Saathi"
            homePackage != null && app?.packageName?.toString() == homePackage -> "Home launcher"
            else -> "System navigation"
        }
        return Observation(system?.windowId ?: app?.windowId ?: -1,
            Screen(listOf(surface), controls, drawerBounds != null, "navigation"), bounds, drawerBounds,
            (system ?: app)?.packageName?.toString())
    }
}
