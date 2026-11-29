package app.saathi

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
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
    private var clarification: String? = null
    private var screenBeforeScroll: Screen? = null
    private lateinit var overlay: GuideOverlay
    private var settingsPackage: String? = null
    private var homePackage: String? = null
    private var launcherLabels = emptySet<String>()
    private var homeGestureHeight = 0
    private var goal = ""
    private var unavailableSince = 0L
    private var showingUnreadable = false
    private var generation = 0L
    private var observation: Observation? = null
    private var stableSince = 0L
    private var requested = false
    private var busy = false
    private var accepted: Advice? = null
    private var editedField: Pair<Int, String>? = null
    // Only window metadata is needed while the person is signing in.
    private data class SignIn(val origin: String, var highlightedWindow: Int?)
    private var signIn: SignIn? = null
    private var pausedForPrivacy = false
    private val poll = Runnable { inspect() }

    override fun onServiceConnected() {
        val settings = packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS),
            PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        settingsPackage = settings?.packageName
        homePackage = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        overlay = GuideOverlay(this, ::end, ::retry, ::resumeGuide, ::finishedTyping) { answer ->
            // Keep the user's answer with its question even through several detours.
            val question = accepted?.message.orEmpty().take((380 - answer.length).coerceAtLeast(0))
            clarification = "Q: $question / User: $answer".take(400)
            retry()
        }
        connected = this
    }

    fun begin(userGoal: String, homeGestureHeight: Int) {
        end()
        this.homeGestureHeight = homeGestureHeight
        launcherLabels = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.loadLabel(packageManager).toString() }.toSet()
        goal = userGoal
        running = true
        schedule(100)
    }

    fun end() {
        generation++
        running = false
        unavailableSince = 0L
        showingUnreadable = false
        requested = false
        accepted = null
        signIn = null
        pausedForPrivacy = false
        editedField = null
        observation = null
        goal = ""
        history.clear()
        clarification = null
        screenBeforeScroll = null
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
        if (!running || pausedForPrivacy || event == null || event.packageName == packageName) return
        signIn?.let { handoff ->
            if (handoff.highlightedWindow != null &&
                (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    (event.windowId == handoff.highlightedWindow &&
                     event.eventType in setOf(AccessibilityEvent.TYPE_VIEW_CLICKED,
                         AccessibilityEvent.TYPE_VIEW_SCROLLED, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)))) {
                showSignInPause(handoff)
            }
            return
        }
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                // The event can carry the entire input. Use only its identity and geometry.
                val last = observation ?: return
                if (event.windowId != last.windowId || event.isPassword || overlay.editing) return
                val field = last.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states } ?: return
                val key = last.windowId to field.id
                if (editedField == key) return
                val source = event.source ?: return
                if (android.os.Build.VERSION.SDK_INT >= 34 && source.isAccessibilityDataSensitive) return
                val box = Rect().also(source::getBoundsInScreen)
                if (!source.isEditable || source.isPassword || last.bounds[field.id]?.let(box::contains) != true) return
                editedField = key
                remember("Observed editing in ${field.label}. The value and whether entry is finished are unknown.")
                schedule(150)
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && event.windowId != observation?.windowId) {
                    schedule(0)
                    return
                }
                if (!overlay.editing) {
                    if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) rememberTap(event)
                    // Invalidate the previous window even before the replacement tree is available.
                    retry()
                    overlay.hide()
                } else schedule(0)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (accepted?.kind == AdviceKind.scroll &&
                    observation?.windowId == event.windowId) {
                    screenBeforeScroll = observation?.screen
                    retry()
                    overlay.hide()
                } else schedule(0)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> schedule(0)
            else -> Unit
        }
    }

    private fun rememberTap(event: AccessibilityEvent) {
        val last = observation ?: return
        val suggestion = accepted ?: return
        if (event.windowId != last.windowId) return
        val box = Rect()
        event.source?.getBoundsInScreen(box) ?: return
        if (box.isEmpty) return
        val tapped = last.screen.controls.singleOrNull { last.bounds[it.id]?.contains(box) == true } ?: return
        if (tapped.id == suggestion.targetId) {
            remember("Observed tap on ${tapped.label} on ${last.screen.headings.firstOrNull().orEmpty()}.")
        } else {
            remember("User tapped ${tapped.label} on ${last.screen.headings.firstOrNull().orEmpty()} instead of following the last suggestion.")
        }
    }

    private fun inspect(checkAfterDone: Boolean = false) {
        if (!running) return
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) { end(); return }

        if (pausedForPrivacy && !checkAfterDone) {
            // Poll only the lock state. Private screens may change within the same window.
            schedule(350)
            return
        }
        signIn?.let { handoff ->
            val id = handoff.highlightedWindow
            if (id != null && windows.none { it.id == id && it.isActive }) showSignInPause(handoff)
            schedule(350)
            return
        }
        val visibleWindows = windows
        val front = visibleWindows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .let { apps -> apps.firstOrNull { it.isActive } ?: apps.firstOrNull { it.isFocused } ?: apps.firstOrNull() }
        val foreground = front != null && (front.isActive || (front.isFocused && visibleWindows.any {
            it.isActive && (it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                (it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && it.root?.packageName == packageName))
        }))
        val root = front?.root
        val pkg = root?.packageName?.toString()
        val metrics = getSystemService(WindowManager::class.java).currentWindowMetrics
        val keyboard = visibleWindows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val viewport = Rect(metrics.bounds)
        overlay.keyboardTop = keyboard?.let { Rect().also(it::getBoundsInScreen) }
            ?.takeIf { !it.isEmpty && it.intersects(viewport.left, viewport.top, viewport.right, viewport.bottom) }?.top
        overlay.keyboardTop?.let { viewport.bottom = minOf(viewport.bottom, it) }
        val system = visibleWindows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SYSTEM &&
            (it.isActive || it.isFocused) }?.root
        if (overlay.editing && observation?.windowId == front?.id && system == null) { schedule(180); return }
        val systemUi = system?.takeIf { it.packageName?.toString() == "com.android.systemui" }
            ?: root?.takeIf { pkg == "com.android.systemui" }
        if (systemUi != null ||
            (system == null && root != null && foreground && (pkg == packageName || pkg == homePackage))) {
            unavailableSince = 0
            showingUnreadable = false
            observe(NavigationReader.read(systemUi, root, homePackage, launcherLabels, packageName, metrics,
                visibleWindows, homeGestureHeight))
            schedule(180)
            return
        }
        if (root == null || !foreground || system != null) {
            if (pausedForPrivacy) { pauseForPrivacy(); return }
            // Android may briefly have no active root while replacing an Activity.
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
            if (!showingUnreadable && time - unavailableSince > 1500) {
                showingUnreadable = true
                overlay.present("Saathi can’t read this screen. Continue manually and guidance will resume on a readable screen.")
            }
            schedule(if (showingUnreadable) 350 else 100)
            return
        }
        unavailableSince = 0L
        showingUnreadable = false
        val now = ScreenReader.read(root, front.title?.toString().orEmpty(),
            viewport, if (pkg == settingsPackage) "settings" else "app")
        if (now == null) {
            pauseForPrivacy()
            return
        }
        observe(now)
        schedule(150)
    }

    private fun observe(now: Observation) {
        if (pausedForPrivacy) {
            pausedForPrivacy = false
            remember("The user finished a private step. Continue the original goal using the current screen.")
        }
        val last = observation
        val focused = now.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states }
        if (focused == null || editedField != (now.windowId to focused.id)) editedField = null
        if (last?.windowId != now.windowId || last.screen != now.screen) {
            if (last?.windowId == now.windowId && last.originPackage == now.originPackage &&
                last.screen.controls.any { it.role == "TextField" && "focused" in it.states }) {
                val previous = last.screen.controls.filter { it.actionable }.map { it.role to it.label }.toSet()
                val added = now.screen.controls.filter { it.actionable && (it.role to it.label) !in previous }
                if (added.isNotEmpty()) remember("Newly available after field focus: " +
                    added.take(4).joinToString { it.label })
            }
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
        val field = now.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states }
        val gestureArea = if (advice.kind == AdviceKind.scroll) now.scrollBounds else target
        overlay.present(advice.message, target, canReply = advice.kind == AdviceKind.clarify,
            gesture = advice.gesture, gestureArea = gestureArea,
            canFinishTyping = field != null && (advice.targetId == field.id || advice.kind == AdviceKind.info),
            avoidArea = now.bounds[field?.id])
    }

    private fun finishedTyping() {
        val before = observation ?: return
        val field = before.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states } ?: return
        inspect()
        val current = observation ?: return
        if (current.windowId != before.windowId || current.originPackage != before.originPackage ||
            current.screen.controls.none { it == field }) return
        remember("User confirmed they finished typing in ${field.label}. The value was not observed.")
        retry()
        overlay.hide()
    }

    private fun showSignInPause(handoff: SignIn) {
        handoff.highlightedWindow = null
        overlay.present("Choose your account and sign in privately. When you’re back in the app, tap Resume.", resumeLabel = "Resume")
    }

    private fun pauseForPrivacy() {
        val alreadyPaused = pausedForPrivacy
        if (!alreadyPaused) {
            pausedForPrivacy = true
            generation++
            requested = false
            accepted = null
            observation = null
            screenBeforeScroll = null
            overlay.hide()
        }
        val message = if (alreadyPaused) "Guidance is still paused here. Leave this screen, then tap Done to continue."
            else "Guidance is paused for privacy. When you’ve finished here, leave this screen and tap Done."
        overlay.present(message, resumeLabel = "Done")
        schedule(350)
    }

    private fun resumeGuide() {
        if (pausedForPrivacy) { inspect(checkAfterDone = true); return }
        val handoff = signIn ?: return
        val visible = windows
        val active = visible.firstOrNull { it.isActive }
        // The press on Resume can make our own non-focusable panel the active window.
        val front = when (active?.type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> active
            AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> visible.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
            }
            else -> null
        }
        val root = front?.root
        val now = if (root?.packageName?.toString() == handoff.origin && front != null) {
            ScreenReader.read(root, front.title?.toString().orEmpty(),
                getSystemService(WindowManager::class.java).currentWindowMetrics.bounds,
                if (handoff.origin == settingsPackage) "settings" else "app", resumingSignIn = true)
        } else null
        if (now == null) {
            showSignInPause(handoff)
            return
        }
        signIn = null
        remember("User resumed after handling sign-in privately. Check the current screen for progress on the original goal.")
        observe(now)
        schedule(150)
    }

    private fun request(start: Observation) {
        requested = true
        busy = true
        overlay.present("Reading this screen…")
        val ticket = generation
        val userGoal = goal
        screenBeforeScroll?.let {
            if (it == start.screen) remember("A scroll was observed, but the same controls are still visible.")
        }
        screenBeforeScroll = null
        val context = clarification?.let { listOf(it) + history.takeLast(5) } ?: history.toList()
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
                    val page = start.screen.headings.firstOrNull()?.take(60) ?: "unknown page"
                    remember("Suggested on $page (unconfirmed): " + advice.message)
                    if (advice.kind == AdviceKind.sign_in) {
                        val origin = now.originPackage ?: run { retry(); return@post }
                        // Arm the handoff before painting the entry button. A provider can open
                        // a new window without delivering a click event to accessibility services.
                        signIn = SignIn(origin, now.windowId)
                        generation++
                        accepted = null
                        observation = null
                        requested = false
                        screenBeforeScroll = null
                        overlay.present(advice.message, now.bounds[advice.targetId], gesture = Gesture.tap, resumeLabel = "Resume")
                    } else display(advice, now)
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
