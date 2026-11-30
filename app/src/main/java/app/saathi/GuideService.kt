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
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

class GuideService : AccessibilityService(), LiveVoiceCall.Turns {
    companion object {
        var connected by mutableStateOf<GuideService?>(null)
            private set
    }
    var running by mutableStateOf(false)
        private set
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newFixedThreadPool(2)
    private val voiceWorker = Executors.newFixedThreadPool(2)
    private val history = ArrayDeque<String>()
    private var clarification: String? = null
    private var screenBeforeScroll: Screen? = null
    private data class ScrollOffer(val window: Int, val screen: Screen, val gesture: Gesture)
    private var scrollOffer: ScrollOffer? = null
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
    private var guideId = ""
    private var progress = GuideProgress()
    private var route: JSONObject? = null
    private var planReason: String? = null
    private var passId = ""
    private var passScreen: Pair<Int, Screen>? = null
    private var researchDraft: JSONObject? = null
    private var planQuestion: Advice? = null
    private val speaker by lazy { GuideSpeaker(this) }
    private var shareImages = false
    private var readAloud = false
    private var muted = false
    private var closing: String? = null
    private var voiceSerial = 0L
    private var conversationBusy = false
    private var liveItem: String? = null
    private var interruptedPlayback = false
    private fun t(en:String, hi:String) = SaathiLanguage.text(en,hi)
    private val discussion = ArrayDeque<String>()
    private class Dialogue(val answer: String? = null)
    private var dialogue: Dialogue? = null
    private enum class InputKind { spoken, question, clarification }
    private data class InputTurn(val token: String, val screen: Observation, val step: Advice, val kind: InputKind,
                                 val discussionState: Dialogue?,
                                 var returnedAt: Long? = null, var text: String? = null, var opened: Boolean = false,
                                 var voice: GuideApi.VoiceTurn? = null)
    private var inputTurn: InputTurn? = null
    private val poll = Runnable { inspect() }

    override fun onServiceConnected() {
        SaathiLanguage.load(this)
        val settings = packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS),
            PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        settingsPackage = settings?.packageName
        homePackage = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        overlay = GuideOverlay(this, ::end, ::retry, ::resumeGuide, ::finishedTyping,
            { recover("The user says they are stuck.") }, ::openVoice, { submitTyped(it, InputKind.question) },
            ::backToStep, { submitTyped(it, InputKind.clarification) },
            ::toggleMic, ::repeatLine, ::replaceGoal, { complete(t("You reached your goal.","आपका काम हो गया।")) })
        connected = this
    }

    private fun answerClarification(answer: String) {
        val question = (planQuestion ?: accepted)?.message.orEmpty().take((380 - answer.length).coerceAtLeast(0))
        clarification = "Q: $question / User: $answer".take(400)
        progress.discardAttempts()
        if (planQuestion != null) startPass("The user answered the guide's clarification. Use the answer to revise the route.")
        retry()
    }

    fun begin(userGoal: String, homeGestureHeight: Int, readAloud: Boolean, deviceVoice: Boolean, shareImages: Boolean) {
        end()
        muted = false
        this.shareImages = shareImages
        this.readAloud = readAloud
        speaker.useDeviceVoice = deviceVoice
        this.homeGestureHeight = homeGestureHeight
        launcherLabels = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.loadLabel(packageManager).toString() }.toSet()
        goal = userGoal
        guideId = UUID.randomUUID().toString()
        startPass("Start the guide.")
        running = true
        schedule(100)
    }

    fun end() {
        closing = null
        cancelConversation()
        LiveMicService.active?.let { it.capture(false); it.stopSelf() }
        inputTurn = null
        dialogue = null
        discussion.clear()
        speaker.endGuide()
        generation++
        running = false
        busy = false
        unavailableSince = 0L
        showingUnreadable = false
        requested = false
        accepted = null
        signIn = null
        pausedForPrivacy = false
        guideId = ""
        route = null
        progress = GuideProgress()
        startPass(null)
        editedField = null
        observation = null
        goal = ""
        history.clear()
        clarification = null
        screenBeforeScroll = null
        scrollOffer = null
        handler.removeCallbacks(poll)
        if (::overlay.isInitialized) { overlay.resetPosition(); overlay.hide() }
    }

    private fun remember(text: String) {
        if (history.size == 6) history.removeFirst()
        history.addLast(text.take(400))
    }

    private fun startPass(reason: String?) {
        planReason = reason
        passId = UUID.randomUUID().toString()
        passScreen = null
        researchDraft = null
        planQuestion = null
    }

    private fun recover(reason: String) {
        val now = observation ?: return
        if (!running || signIn != null || pausedForPrivacy || planReason != null) return
        val attempts = progress.recentAttempts()
        if (!progress.allowRecovery(now.screen)) {
            generation++
            askPlanQuestion(Advice(AdviceKind.clarify, null,
                t("What happened when you tried the last step?", "पिछला चरण आज़माने पर क्या हुआ?")))
            return
        }
        startPass(if (attempts.isBlank()) reason else "$reason Observed attempts: $attempts".take(300))
        retry()
        overlay.present("Finding another way…", loading = true)
    }

    private fun retry() {
        dialogue = null
        speaker.stop()
        generation++
        requested = false
        accepted = null
        observation = null
        schedule(150)
    }

    private fun askPlanQuestion(question: Advice) {
        planQuestion = question
        accepted = question
        requested = true
        observation?.let { display(question,it) }
    }

    private fun schedule(delay: Long) {
        handler.removeCallbacks(poll)
        if (running) handler.postDelayed(poll, delay)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!running || inputTurn != null || pausedForPrivacy || event == null || event.packageName == packageName) return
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
        if (closing != null || conversationBusy) { schedule(0); return }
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
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Android can announce the same page again after a microphone or overlay window closes.
                // inspect() invalidates on a new screen and also handles unreadable and private windows.
                inspect()
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (event.windowId != observation?.windowId) {
                    schedule(0)
                    return
                }
                if (!overlay.editing) {
                    rememberTap(event)
                    retry()
                    overlay.hide()
                } else schedule(0)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // Content updates can invalidate the painted arrow before the scroll event arrives.
                val offered = scrollOffer
                if (offered != null && offered.window == event.windowId) {
                    scrollOffer = null
                    screenBeforeScroll = offered.screen
                    progress.attempted(offered.screen, offered.gesture.name)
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
        if (tapped.role != "TextField") progress.attempted(last.screen, tapped.label)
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

        inputTurn?.let { turn ->
            val returned = turn.returnedAt
            if (returned == null) { schedule(150); return }
            val elapsed = SystemClock.elapsedRealtime() - returned
            val original = windows.any { (it.isActive || it.isFocused) && (it.id == turn.screen.windowId ||
                (it.type == AccessibilityWindowInfo.TYPE_APPLICATION && turn.screen.originPackage != null &&
                    it.root?.packageName?.toString() == turn.screen.originPackage)) }
            // Give Android time to dismiss the input window and restore the underlying viewport.
            if (elapsed < 450 || (!original && elapsed < 1800)) { schedule(100); return }
            inputTurn = null
            inspect()
            val now = observation
            // Android can recreate the original application's accessibility window after microphone input.
            // Rebind only after the ordinary privacy check and an exact semantic match on the fresh tree.
            if (original && now != null && now.originPackage == turn.screen.originPackage && now.screen == turn.screen.screen &&
                !pausedForPrivacy && signIn == null) {
                accepted = turn.step
                dialogue = turn.discussionState
                requested = true
                val text = turn.text
                val voice = turn.voice
                if (voice != null) handleSpeech(voice, turn.step, now)
                else if (text == null) display(turn.step, now)
                else when (turn.kind) {
                    InputKind.question, InputKind.clarification -> processText(text,turn.kind == InputKind.question)
                    InputKind.spoken -> display(turn.step, now)
                }
            }
            return
        }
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
        val activeWindow = visibleWindows.firstOrNull { it.isActive }
        val ourPanel = activeWindow?.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
            activeWindow.root?.packageName == packageName
        val foreground = front != null && (front.isActive || ourPanel ||
            (front.isFocused && activeWindow?.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD))
        if (front != null && ScreenReader.isPrivateTitle(front.title)) {
            pauseForPrivacy()
            return
        }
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
            LiveMicService.active?.capture(false)
            overlay.micState(false, false)
            cancelConversation()
            if (pausedForPrivacy) { pauseForPrivacy(); return }
            // Android may briefly have no active root while replacing an Activity.
            // Drop all pending advice immediately, then allow the window to settle.
            val time = SystemClock.elapsedRealtime()
            if (unavailableSince == 0L) unavailableSince = time
            if (observation != null) {
                dialogue = null
                speaker.stop()
                generation++
                observation = null
                if (closing == null) accepted = null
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
        LiveMicService.active?.capture(!muted && inputTurn == null)
        overlay.micState(LiveMicService.active != null, !muted)
        if (overlay.editing && !pausedForPrivacy && observation?.windowId == now.windowId) return
        val returning = pausedForPrivacy || observation == null
        if (pausedForPrivacy) {
            pausedForPrivacy = false
            remember("The user finished a private step. Continue the original goal using the current screen.")
        }
        val last = observation
        if (closing != null) {
            observation = now
            if (returning) showClosing()
            return
        }
        val focused = now.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states }
        if (focused == null || editedField != (now.windowId to focused.id)) editedField = null
        if (last?.windowId != now.windowId || last.screen != now.screen) {
            dialogue = null
            speaker.stop()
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
            if (!conversationBusy) overlay.hide()
        } else if (last.bounds != now.bounds || last.scrollBounds != now.scrollBounds) {
            stableSince = SystemClock.elapsedRealtime()
            if (!conversationBusy) accepted?.let { display(it, now) }
        }
        observation = now
        if (!requested && !busy && !conversationBusy && dialogue == null && SystemClock.elapsedRealtime() - stableSince >= 260) {
            planQuestion?.let(::askPlanQuestion) ?: request(now)
        }
    }

    private fun display(advice: Advice, now: Observation, narrate: Boolean = true) {
        if (closing != null) { showClosing(narrate); return }
        if (advice.kind == AdviceKind.complete) { complete(advice.message); return }
        val target = now.bounds[advice.targetId]
        dialogue?.let { chat ->
            val message = chat.answer
            if (message == null) overlay.present("Thinking about your question…", explaining=true, loading=true)
            else {
                val render = { overlay.present(message, rect=target, explaining=true, canTalk=true) }
                if (readAloud && narrate) speaker.say(message,validNow={ running && dialogue === chat &&
                    !pausedForPrivacy && signIn == null && !conversationBusy },onPrepare=::preparingNarration,onStart=render) else render()
            }
            return
        }
        val field = now.screen.controls.singleOrNull { it.role == "TextField" && "focused" in it.states }
        val gestureArea = if (advice.kind == AdviceKind.scroll) now.scrollBounds else target
        val render = { overlay.present(advice.message, target, canReply = advice.kind == AdviceKind.clarify,
            gesture = advice.illustratedGesture(), gestureArea = gestureArea,
            canFinishTyping = field != null && (advice.targetId == field.id || advice.kind == AdviceKind.info),
            avoidArea = now.bounds[field?.id], sources = advice.sources,
            canReplan = planQuestion == null, canTalk = true, canConfirm = advice.confirmingCompletion) }
        if (narrate && readAloud) {
            val ticket = generation
            speaker.say(advice.message, verifyScript = advice.confirmingCompletion, validNow = { running && generation == ticket && !pausedForPrivacy &&
                signIn == null && !conversationBusy && accepted == advice }, onPrepare = ::preparingNarration, onStart = render)
        } else render()
    }

    private fun say(text: String, repeat: Boolean = false) {
        if (readAloud) speaker.say(SaathiLanguage.ui(text), repeat, deviceOnly = pausedForPrivacy || signIn != null)
    }

    private fun samePage(a: Observation, b: Observation) =
        a.windowId == b.windowId && a.originPackage == b.originPackage && a.screen == b.screen

    private fun backToStep() {
        dialogue = null
        speaker.stop()
        val step = accepted ?: return retry()
        observation?.let { display(step, it) }
    }

    private fun imageWindow(page: Observation): Rect? {
        if (!shareImages || !running || pausedForPrivacy || signIn != null || page.imageMasks == null ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        val visible = windows
        val app = visible.firstOrNull { it.id == page.windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
            it.displayId == android.view.Display.DEFAULT_DISPLAY && (it.isActive || it.isFocused) } ?: return null
        if (visible.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            (it.isActive && it.id != app.id && !(it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
                it.root?.packageName == packageName)) }) return null
        val root = app.root ?: return null
        if (root.packageName?.toString() != page.originPackage) return null
        val frame = Rect().also(app::getBoundsInScreen)
        val current = ScreenReader.read(root, app.title?.toString().orEmpty(),
            getSystemService(WindowManager::class.java).currentWindowMetrics.bounds, page.screen.surface) ?: return null
        return frame.takeIf { samePage(current, page) && current.bounds == page.bounds && current.imageMasks == page.imageMasks }
    }

    private fun modelWork(page: Observation, current: () -> Boolean, work: (String?) -> Unit) {
        val frame = if (android.os.Build.VERSION.SDK_INT >= 34 && current()) imageWindow(page) else null
        if (frame == null || android.os.Build.VERSION.SDK_INT < 34) { worker.execute { work(null) }; return }
        var delivered = false
        fun deliver(image: String?) {
            if (delivered || worker.isShutdown) return
            delivered = true
            val verified = image?.takeIf { current() && frame == imageWindow(page) }
            if (verified != null && (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                android.util.Log.d("SaathiGuide", "Attaching verified app window image")
            worker.execute { work(verified) }
        }
        handler.postDelayed({ deliver(null) }, 1200)
        runCatching {
            takeScreenshotOfWindow(page.windowId, worker, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val image = result.hardwareBuffer.use { buffer ->
                        runCatching { WindowImage.encode(buffer, result.colorSpace, frame, page) }.getOrNull()
                    }
                    handler.post { deliver(image) }
                }
                override fun onFailure(errorCode: Int) { handler.post { deliver(null) } }
            })
        }.onFailure { deliver(null) }
    }

    private fun ask(text: String) {
        val now = observation ?: return
        val step = accepted ?: pendingStep()
        if (!running || pausedForPrivacy || signIn != null) return
        speaker.stop()
        val pending = Dialogue()
        dialogue = pending
        display(step, now)
        val sessionGoal = goal
        val context = recentContext()
        val plan = route
        val confirmed = progress.confirmed.toList()
        val chat = discussion.toList()
        modelWork(now, { dialogue === pending }) { image ->
            val answer = runCatching { GuideApi.question(sessionGoal, context, now.screen, plan, confirmed,
                step.message, text, chat, image) }.getOrNull()
            handler.post {
                if (dialogue !== pending) return@post
                inspect()
                val current = observation ?: return@post
                if (dialogue !== pending || !samePage(current, now)) return@post
                val message = answer ?: SaathiLanguage.ui("I couldn’t get an answer. You can ask again or return to the step.")
                if (answer != null) {
                    rememberDiscussion("User: $text", answer)
                }
                dialogue = Dialogue(message)
                display(step, current)
            }
        }
    }

    private fun rememberDiscussion(prompt: String, answer: String) {
        if (discussion.size >= 4) { discussion.removeFirst(); discussion.removeFirst() }
        discussion.addLast(prompt)
        discussion.addLast("Saathi: $answer")
    }

    private fun openVoice() {
        val now = observation ?: return
        val step = accepted ?: return
        if (!running || inputTurn != null || pausedForPrivacy || signIn != null) return
        val token = UUID.randomUUID().toString()
        LiveMicService.active?.capture(false)
        inputTurn = InputTurn(token, now, step, InputKind.spoken, dialogue)
        speaker.stop()
        overlay.hide()
        try {
            startActivity(Intent(this, VoiceActivity::class.java).putExtra("guideVoice", token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            handler.postDelayed({
                val turn = inputTurn
                if (turn?.token == token && !turn.opened && turn.returnedAt == null) finishVoice(token, null)
            }, 3500)
        } catch (_: android.content.ActivityNotFoundException) {
            finishVoice(token, null)
        }
    }

    private fun submitTyped(text: String, kind: InputKind) {
        val now = observation ?: return
        val step = accepted ?: return
        inputTurn = InputTurn("", now, step, kind, dialogue, SystemClock.elapsedRealtime(), text)
        schedule(100)
    }

    fun voiceOpened(token: String?): Boolean {
        val turn = inputTurn ?: return false
        if (token == null || turn.token != token || turn.returnedAt != null || !running) return false
        turn.opened = true
        return true
    }

    internal fun manualVoiceAllowed(token: String) = running && !pausedForPrivacy && signIn == null &&
        inputTurn?.let { it.token == token && it.opened && it.returnedAt == null } == true

    internal fun finishVoice(token: String, reply: GuideApi.VoiceTurn?) {
        val turn = inputTurn?.takeIf { it.token == token && running } ?: return
        if (turn.returnedAt != null) return
        if (reply?.kind == "command" && voiceCommand(reply.text) == VoiceCommand.stop) { end(); return }
        turn.returnedAt = SystemClock.elapsedRealtime()
        turn.voice = reply
        schedule(120)
    }

    private fun handleSpeech(reply: GuideApi.VoiceTurn, step: Advice, now: Observation) {
        if (closing != null && reply.kind == "command") {
            when (reply.text) {
                "stop" -> end()
                "repeat" -> { showClosing(false); repeatLine() }
                else -> showClosing()
            }
            return
        }
        when (reply.kind) {
            "statement", "question" -> { processText(reply.text,reply.kind == "question"); return }
            "answer" -> {
                rememberDiscussion("Spoken follow-up on: ${step.message}", reply.text)
                dialogue = Dialogue(reply.text)
                speaker.cacheAnswer(reply.text,reply.audio)
                display(step, now)
                return
            }
            "clarification" -> {
                if (step.kind == AdviceKind.clarify && dialogue == null) answerClarification(reply.text)
                else display(step, now)
                return
            }
            "navigation" -> {
                processText(reply.text,false)
                return
            }
        }
        when (voiceCommand(reply.text)) {
            VoiceCommand.stop -> end()
            VoiceCommand.repeat -> {
                if (accepted == null && dialogue == null) overlay.present(step.message)
                else display(step, now, narrate = false)
                speaker.say(dialogue?.answer ?: step.message, repeat = true, verifyScript = dialogue == null && step.confirmingCompletion)
            }
            VoiceCommand.resume -> backToStep()
            VoiceCommand.stuck -> {
                if (planReason == null) recover("The user says they are stuck.")
                else if (accepted == null) askPlanQuestion(Advice(AdviceKind.clarify, null,
                    t("Which part would you like help with?", "आपको किस हिस्से में मदद चाहिए?")))
                else {
                    display(step, now, narrate = false)
                    speaker.say(step.message, repeat = true, verifyScript = step.confirmingCompletion)
                }
            }
            null -> {
                display(step, now, narrate = false)
                android.widget.Toast.makeText(this, t("Try saying repeat, back to step, I’m stuck, or stop.",
                    "आप कह सकते हैं “दोहराएँ”, “चरण पर वापस जाएँ”, “मैं अटक गया हूँ” या “गाइड रोकें”।"),
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun recentContext() = clarification?.let { listOf(it) + history.takeLast(5) } ?: history.toList()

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
        val message = "Choose your account and sign in privately. When you’re back in the app, tap Resume."
        overlay.present(message, resumeLabel = "Resume")
        say(message)
    }

    private fun pauseForPrivacy() {
        LiveMicService.active?.capture(false)
        overlay.micState(false, false)
        cancelConversation()
        val alreadyPaused = pausedForPrivacy
        if (!alreadyPaused) {
            dialogue = null
            speaker.stop()
            pausedForPrivacy = true
            generation++
            requested = false
            if (closing == null) accepted = null
            observation = null
            screenBeforeScroll = null
            scrollOffer = null
            progress.discardAttempts()
            if (planReason != null) startPass(planReason)
            overlay.hide()
        }
        val message = if (alreadyPaused) "Guidance is still paused here. Leave this screen, then tap Done to continue."
            else "Guidance is paused for privacy. When you’ve finished here, leave this screen and tap Done."
        overlay.present(message, resumeLabel = "Done")
        say(message)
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
        if (progress.settled(start.screen) && planReason == null) {
            recover("The user attempted the same action twice without changing the screen.")
            return
        }
        requested = true
        busy = true
        val reason = planReason
        if (reason != null && passScreen != (start.windowId to start.screen)) {
            startPass(reason)
            passScreen = start.windowId to start.screen
        }
        overlay.present(if (reason == null) "Reading this screen…" else if (route == null)
            "Preparing your guide…" else "Finding another way…", loading = true)
        val ticket = generation
        val userGoal = goal
        screenBeforeScroll?.let {
            if (it == start.screen) remember("A scroll was observed, but the same controls are still visible.")
        }
        screenBeforeScroll = null
        val context = recentContext()
        val draftRoute = researchDraft?.getJSONObject("route")
        val continuation = researchDraft?.getString("continuation")
        val currentRoute = route
        val verified = progress.confirmed.toList()
        val guide = guideId
        val pass = passId
        modelWork(start, { generation == ticket && continuation == null }) { image ->
            val plan = if (reason != null) runCatching { GuideApi.plan(userGoal, context, start.screen,
                draftRoute ?: currentRoute, verified, guide, pass, reason, continuation, image) } else null
            val result = if (plan == null && currentRoute != null) runCatching {
                GuideApi.next(userGoal, context, start.screen, currentRoute, verified, image)
            } else null
            handler.post {
                if (!running || guide != guideId) return@post
                // Read again on the UI thread before displaying any model response.
                if (running) inspect()
                busy = false
                if (!running || ticket != generation) return@post
                val now = observation ?: return@post
                if (plan != null) {
                    val reply = plan.getOrNull()
                    val planned = reply?.optJSONObject("route") ?: draftRoute
                    if (reply != null && !reply.isNull("question")) {
                        askPlanQuestion(Advice(AdviceKind.clarify, null, reply.getString("question")))
                    } else if (planned == null) {
                        overlay.present("Couldn’t prepare the guide. Tap Retry to try again.", canRetry = true)
                    } else {
                        if (draftRoute == null && reply?.optBoolean("researchPending") == true &&
                            !reply.isNull("continuation") && reply.getString("continuation").isNotBlank()) {
                            researchDraft = reply
                        } else {
                            if (currentRoute != null) planned.put("recoveryReason", reason)
                            route = planned
                            startPass(null)
                        }
                        requested = false
                        schedule(0)
                    }
                    return@post
                }
                if (!samePage(start, now)) { retry(); return@post }
                val advice = result?.getOrNull()
                if (advice == null || !advice.validFor(start.screen, now.screen)) {
                    overlay.present("Guidance unavailable. Check your internet connection and try again.", canRetry = true)
                } else {
                    if (progress.confirmed.addAll(advice.confirmed)) progress.newEvidence()
                    val action = now.screen.controls.firstOrNull { it.id == advice.targetId }?.label ?: advice.gesture.toString()
                    if (!advice.confirmingCompletion && (advice.replan || progress.repeatsRoute(now.screen, action))) {
                        recover(if (advice.replan) "No grounded next action on the current screen."
                            else "The attempted route returned to the same screen and action.")
                        return@post
                    }
                    accepted = advice
                    scrollOffer = if (advice.kind == AdviceKind.scroll && advice.gesture != null)
                        ScrollOffer(now.windowId, now.screen, requireNotNull(advice.gesture)) else null
                    val page = start.screen.headings.firstOrNull()?.take(60) ?: "unknown page"
                    remember("Suggested on $page (unconfirmed): " + advice.message)
                    if (advice.kind == AdviceKind.sign_in) {
                        val origin = now.originPackage ?: run { retry(); return@post }
                        // Arm the handoff before painting the entry button. A provider can open
                        // a new window without delivering a click event to accessibility services.
                        signIn = SignIn(origin, now.windowId)
                        LiveMicService.active?.capture(false)
                        overlay.micState(false, false)
                        cancelConversation()
                        generation++
                        accepted = null
                        observation = null
                        requested = false
                        screenBeforeScroll = null
                        overlay.present(advice.message, now.bounds[advice.targetId], gesture = Gesture.tap, resumeLabel = "Resume")
                        say(advice.message)
                    } else display(advice, now)
                }
            }
        }
    }

    private fun cancelConversation() {
        voiceSerial++
        liveItem = null
        conversationBusy = false
    }

    private fun toggleMic() {
        val mic = LiveMicService.active ?: return
        muted = !muted
        cancelConversation()
        mic.capture(!muted && running && observation != null && !pausedForPrivacy && signIn == null)
        overlay.micState(true,!muted)
        if (closing != null) showClosing(false)
        else observation?.let { page -> accepted?.let { display(it,page,false) } }
    }

    internal fun micFailed() {
        cancelConversation()
        muted = true
        overlay.micState(false,false)
        android.widget.Toast.makeText(this,t("Microphone unavailable. You can still type.","माइक उपलब्ध नहीं है। आप लिखकर बता सकते हैं।"),android.widget.Toast.LENGTH_LONG).show()
        if (closing != null) showClosing(false) else retry()
    }

    override fun canHearLive(): Boolean {
        inspect()
        return running && observation != null && !muted && !pausedForPrivacy && signIn == null && inputTurn == null
    }

    override fun liveStarted(id: String): String? {
        if (!canHearLive()) return null
        liveItem = id
        interruptedPlayback = speaker.audibleLine() != null
        if (interruptedPlayback) {
            takeSpeakingTurn()
            overlay.present(t("Listening…","साथी सुन रहा है…"))
        }
        return speaker.lastLine()
    }

    private fun takeSpeakingTurn() {
        voiceSerial++
        generation++
        if (accepted == null) requested = false
        conversationBusy = true
        speaker.stop()
    }

    override fun liveProcessing(id: String) {
        if (liveItem != id || !canHearLive()) return
        if (interruptedPlayback) overlay.present(t("Processing your recording…","आपकी बात समझ रहा हूँ…"), loading = true)
        else if (accepted != null && !conversationBusy) overlay.showLoading(true)
    }

    internal fun liveDisconnected() {
        if (liveItem == null) return
        liveItem = null
        if (interruptedPlayback) {
            conversationBusy = false
            if (running && !pausedForPrivacy && signIn == null && observation != null) restoreGuide()
        } else if (accepted != null && !conversationBusy) overlay.showLoading(false)
    }

    override fun liveHeard(id: String, kind: String, text: String, narration: String) {
        if (liveItem != id || !canHearLive() || liveItem != id) return
        liveItem = null
        if (kind !in setOf("statement","question") || text.isBlank() ||
            (interruptedPlayback && Conversation.isNarration(text,narration))) {
            if (interruptedPlayback) { conversationBusy = false; restoreGuide() }
            else if (accepted != null && !conversationBusy) overlay.showLoading(false)
            return
        }
        if (!interruptedPlayback) takeSpeakingTurn()
        conversationBusy = false
        val command = if (kind == "statement") Conversation.command(text) else null
        if (command == null) processText(text, kind == "question")
        else handleSpeech(GuideApi.VoiceTurn("command", command.name), accepted ?: pendingStep(), observation ?: return)
    }

    private fun pendingStep() = Advice(AdviceKind.info, null, t("Preparing your guide…","गाइड तैयार हो रही है…"))

    private fun preparingNarration() {
        overlay.present(t("Preparing narration…","आवाज़ तैयार हो रही है…"), loading = true)
    }

    private fun restoreGuide() {
        if (closing != null) showClosing(false)
        else {
            val step = accepted
            val now = observation
            if (step != null && now != null) display(step,now,false) else retry()
        }
    }

    private fun repeatLine() {
        val line = closing ?: dialogue?.answer ?: accepted?.message ?: return
        speaker.say(line, repeat = true, deviceOnly = pausedForPrivacy || signIn != null,
            verifyScript = closing != null || (dialogue == null && accepted?.confirmingCompletion == true))
    }

    private fun complete(result:String) {
        if (closing != null) return
        cancelConversation(); generation++
        speaker.stop(); dialogue = null; planQuestion = null; requested = true
        closing = result + " " + t("Can I help with anything else?","क्या मैं किसी और काम में आपकी मदद करूँ?")
        showClosing()
    }

    private fun showClosing(narrate:Boolean = true) {
        val message = closing ?: return
        accepted = Advice(AdviceKind.complete,null,message)
        val render = { overlay.present(message,canReply=true,canTalk=true,completed=true) }
        if (readAloud && narrate) speaker.say(message, verifyScript = true, validNow={ running && closing == message &&
            !pausedForPrivacy && observation != null && !conversationBusy },onPrepare=::preparingNarration,onStart=render) else render()
    }

    private fun replaceGoal(value:String) {
        if (!running || value.isBlank() || pausedForPrivacy || signIn != null) return
        cancelConversation(); generation++; busy=false
        speaker.endGuide()
        goal=value.trim().take(400); guideId=UUID.randomUUID().toString()
        closing=null; dialogue=null; inputTurn=null; clarification=null
        discussion.clear(); history.clear(); route=null; progress=GuideProgress()
        editedField=null; scrollOffer=null; screenBeforeScroll=null
        startPass("Start the user's new goal from the current screen.")
        retry()
    }

    private fun processText(value:String,isQuestion:Boolean) {
        if (!running || pausedForPrivacy || signIn != null) return
        if (closing != null) {
            when {
                Conversation.decline(value) -> end()
                Conversation.yes(value) -> { closing=t("What would you like help with?","आपको किस काम में मदद चाहिए?"); showClosing() }
                else -> replaceGoal(value)
            }
            return
        }
        val step = accepted
        val success = t("You reached your goal.","आपका काम हो गया।")
        if (step?.confirmingCompletion == true && Conversation.yes(value)) { complete(success); return }
        overlay.present(t("Thinking…","सोच रहा हूँ…"), loading = true)
        val sessionGoal = goal
        val ticket = ++voiceSerial
        conversationBusy=true
        voiceWorker.execute {
            val result = runCatching { GuideApi.intent(sessionGoal,step,value) }.getOrNull()
            handler.post {
                if (!running || ticket != voiceSerial) return@post
                inspect()
                if (ticket != voiceSerial || pausedForPrivacy || signIn != null) return@post
                conversationBusy=false
                when (result?.optString("intent")) {
                    "satisfied" -> complete(success)
                    "redirect" -> replaceGoal(result.optString("newGoal").takeIf { it.isNotBlank() && it != "null" } ?: value)
                    else -> when {
                        accepted?.kind == AdviceKind.clarify && !isQuestion -> answerClarification(value)
                        isQuestion || accepted != null -> ask(value)
                        else -> { clarification=value.take(400); startPass("Use the user's latest clarification."); retry() }
                    }
                }
            }
        }
    }

    override fun onInterrupt() {
        speaker.stop()
        if (running && !conversationBusy && !pausedForPrivacy && signIn == null)
            observation?.let { now -> accepted?.let { display(it, now, narrate = false) } }
    }
    override fun onDestroy() {
        end()
        speaker.close()
        connected = null
        worker.shutdownNow()
        voiceWorker.shutdownNow()
            super.onDestroy()
    }
}
