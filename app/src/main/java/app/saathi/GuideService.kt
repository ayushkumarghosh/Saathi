package app.saathi

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.compose.runtime.*
import app.saathi.guide.*
import java.util.concurrent.Executors

class GuideService : AccessibilityService() {
    companion object {
        var connected by mutableStateOf<GuideService?>(null)
            private set
    }
    var running by mutableStateOf(false)
        private set
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val history = ArrayDeque<String>()
    private lateinit var overlay: GuideOverlay
    private var settingsPackage: String? = null
    private var homePackage: String? = null
    private var settingsLabel = ""
    private var goal = ""
    private var entered = false
    private var unavailableSince = 0L
    private var generation = 0L
    private var observation: Observation? = null
    private var stableSince = 0L
    private var requested = false
    private var busy = false
    private var accepted: Advice? = null
    private val poll = Runnable { inspect() }

    override fun onServiceConnected() {
        val settings = packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS),
            PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        settingsPackage = settings?.packageName
        settingsLabel = settings?.applicationInfo?.loadLabel(packageManager)?.toString().orEmpty()
        homePackage = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        overlay = GuideOverlay(this, ::end, ::retry) { answer ->
            remember("User: " + answer)
            retry()
        }
        connected = this
    }

    fun begin(userGoal: String) {
        end()
        if (settingsPackage == null) {
            Toast.makeText(this, "System Settings could not be identified.", Toast.LENGTH_LONG).show()
            return
        }
        goal = userGoal
        running = true
        schedule(100)
    }

    fun end() {
        generation++
        running = false
        entered = false
        unavailableSince = 0L
        requested = false
        accepted = null
        observation = null
        goal = ""
        history.clear()
        handler.removeCallbacks(poll)
        if (::overlay.isInitialized) overlay.hide()
    }

    private fun remember(text: String) {
        if (history.size == 6) history.removeFirst()
        history.addLast(text.take(400))
    }

    private fun retry() {
        generation++
        requested = false
        accepted = null
        observation = null
        schedule(150)
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(poll)
        if (running) handler.postDelayed(poll, delay)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!running || event == null || event.packageName == packageName) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (entered && !overlay.editing && event.packageName?.toString() == settingsPackage) {
                    // Invalidate the previous window even before the replacement tree is available.
                    retry()
                    overlay.hide()
                } else schedule(0)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> schedule(0)
            else -> Unit
        }
    }

    private fun inspect() {
        if (!running) return
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) { end(); return }

        // A reply editor belongs to Saathi. Verify Settings is still the foreground
        // application even while the overlay or IME has input focus.
        val visibleWindows = windows
        val front = visibleWindows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = front?.root
        if (!entered && (root?.packageName?.toString() != settingsPackage || front?.isActive != true)) {
            if (!overlay.editing) observe(NavigationReader.read(visibleWindows, root, homePackage,
                settingsLabel, packageName, getSystemService(WindowManager::class.java).currentWindowMetrics))
            schedule(180)
            return
        }
        if (root != null && root.packageName?.toString() != settingsPackage) {
            end()
            return
        }
        if (root == null || (!overlay.editing && !front.isActive)) {
            // Settings may briefly have no active root while replacing an Activity.
            // Drop all pending advice immediately, then allow the window to settle.
            val time = SystemClock.elapsedRealtime()
            if (unavailableSince == 0L) unavailableSince = time
            if (observation != null) {
                generation++
                observation = null
                accepted = null
                requested = false
                overlay.hide()
            }
            if (time - unavailableSince > 1500) end()
            else schedule(100)
            return
        }
        unavailableSince = 0L
        entered = true
        if (overlay.editing) { schedule(180); return }
        val now = ScreenReader.read(root, front.title?.toString().orEmpty(),
            getSystemService(WindowManager::class.java).currentWindowMetrics.bounds)
        if (now == null) {
            end()
            Toast.makeText(this, "Guide stopped on a private or unreadable screen.", Toast.LENGTH_LONG).show()
            return
        }
        observe(now)
        schedule(150)
    }

    private fun observe(now: Observation) {
        val last = observation
        if (last?.windowId != now.windowId || last.screen != now.screen) {
            generation++
            accepted = null
            requested = false
            stableSince = SystemClock.elapsedRealtime()
            overlay.hide()
        } else if (last.bounds != now.bounds || last.scrollBounds != now.scrollBounds) {
            stableSince = SystemClock.elapsedRealtime()
            accepted?.let { display(it, now) }
        }
        observation = now
        if (!requested && !busy && SystemClock.elapsedRealtime() - stableSince >= 450) request(now)
    }

    private fun display(advice: Advice, now: Observation) {
        val target = now.bounds[advice.targetId]
        val gestureArea = if (advice.kind == AdviceKind.scroll) now.scrollBounds else target
        overlay.present(advice.message, target, canReply = advice.kind == AdviceKind.clarify,
            gesture = advice.gesture, gestureArea = gestureArea)
    }

    private fun request(start: Observation) {
        requested = true
        busy = true
        overlay.present("Reading this screen…")
        val ticket = generation
        val userGoal = goal
        val context = history.toList()
        worker.execute {
            val result = runCatching { GuideApi.next(userGoal, context, start.screen) }
            handler.post {
                // Read again on the UI thread before displaying any model response.
                if (running) inspect()
                busy = false
                if (!running || ticket != generation) return@post
                val now = observation ?: return@post
                if (now != start) { retry(); return@post }
                val advice = result.getOrNull()
                if (advice == null || !advice.validFor(start.screen, now.screen)) {
                    overlay.present("Guidance unavailable. Check the pilot server connection and retry.", canRetry = true)
                } else {
                    accepted = advice
                    remember("Previous suggestion (unconfirmed): " + advice.message)
                    display(advice, now)
                }
            }
        }
    }

    override fun onInterrupt() = end()
    override fun onDestroy() {
        end()
        connected = null
        worker.shutdownNow()
        super.onDestroy()
    }
}
