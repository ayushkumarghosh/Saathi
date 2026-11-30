package app.saathi

import android.accessibilityservice.AccessibilityService
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import app.saathi.guide.Gesture
import app.saathi.guide.Source
import android.net.Uri
import android.content.Intent
import android.content.ActivityNotFoundException
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan

internal class GuideOverlay(
    private val service: AccessibilityService,
    private val stop: () -> Unit,
    private val retry: () -> Unit,
    private val resumeGuide: () -> Unit,
    private val finishedTyping: () -> Unit,
    private val stuck: () -> Unit,
    private val talk: () -> Unit,
    private val ask: (String) -> Unit,
    private val backToStep: () -> Unit,
    private val reply: (String) -> Unit,
    private val toggleMic: () -> Unit, private val repeat: () -> Unit, private val changeGoal: (String) -> Unit,
    private val satisfied: () -> Unit
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private fun dp(n: Int) = (n * service.resources.displayMetrics.density).toInt()
    private fun params(w: Int, h: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extraFlags, PixelFormat.TRANSLUCENT
    )
    private var target: Rect? = null
    // WindowManager registers a view before Android dispatches its first attach callback.
    private var outlineAdded = false
    private var panelAdded = false
    private var avoid: Rect? = null
    private val cue = GestureCue(service)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 0, 0, 0) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(135, 83, 165)
        strokeWidth = dp(4).toFloat()
        style = Paint.Style.STROKE
    }
    private val outline = object : View(service) {
        private val screenOrigin = IntArray(2)
        private val local = RectF()
        private val mask = Path()

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(screenOrigin)
            target?.let { drawSpotlight(canvas, it) }
        }

        private fun drawSpotlight(canvas: Canvas, box: Rect) {
            local.set(box)
            local.offset(-screenOrigin[0].toFloat(), -screenOrigin[1].toFloat())
            val radius = dp(9).toFloat()
            mask.rewind()
            mask.fillType = Path.FillType.EVEN_ODD
            mask.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            mask.addRoundRect(local, radius, radius, Path.Direction.CW)
            canvas.drawPath(mask, shade)
            local.inset(paint.strokeWidth / 2, paint.strokeWidth / 2)
            canvas.drawRoundRect(local, radius, radius, paint)
        }
    }
    private fun chip() = Button(service).apply {
        isAllCaps = false; textSize = 14f; minWidth = 0; minimumWidth = 0
        setTextColor(Color.rgb(57,41,71)); backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(236,223,245))
    }
    private val loader = ProgressBar(service).apply {
        isIndeterminate = true
        indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.rgb(124, 69, 154))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.rgb(250, 241, 255)) }
        setPadding(dp(13), dp(13), dp(13), dp(13))
        elevation = dp(4).toFloat()
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var loadingVisible = false
    fun showLoading(visible: Boolean) {
        if (visible == loadingVisible) return
        if (visible) wm.addView(loader, params(dp(94), dp(94), WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).apply {
            fitInsetsTypes = 0
            gravity = Gravity.CENTER
        }) else wm.removeViewImmediate(loader)
        loadingVisible = visible
    }

    private val label = TextView(service).apply { setTextColor(Color.WHITE); textSize = 16f }
    private val field = EditText(service).apply {
        hint = "Your reply"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
        filters = arrayOf(android.text.InputFilter.LengthFilter(350))
    }
    private val action = chip()
    private val cancelEdit = chip().apply {
        text = "Cancel"
        visibility = View.GONE
        setOnClickListener {
            service.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            hide()
            backToStep()
        }
    }
    private val chat = chip().apply { text = "Ask"; setOnClickListener { editReply(true) } }
    private val mic = chip().apply { text = "Speak"; setOnClickListener { talk() } }
    private val conversation = LinearLayout(service).apply { addView(chat); addView(mic) }
    private val help = chip().apply { text = "I’m stuck"; setOnClickListener { stuck() } }
    private val confirm = chip().apply { setOnClickListener { satisfied() } }
    private val move: Button = chip().apply {
        text = "Move"
        visibility = View.GONE
        setOnClickListener {
            pinned = null
            panelParams.x = 0; panelParams.y = 0
            panelParams.gravity = if (panelParams.gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.TOP) Gravity.BOTTOM else Gravity.TOP
            wm.updateViewLayout(panel, panelParams)
        }
    }
    private val stopButton = chip().apply { setOnClickListener { stop() } }
    private val micToggle = chip().apply { setOnClickListener { toggleMic() } }
    private val replay = chip().apply { setOnClickListener { repeat() } }
    private val newGoal = chip().apply { setOnClickListener { editReply(false,true) } }
    private var hasMic = false
    private var live = false
    private var privatePanel = false
    fun micState(available:Boolean, listening:Boolean) {
        hasMic=available; live=listening
        micToggle.visibility = if (available && !privatePanel && !editing) View.VISIBLE else View.GONE
        val name = SaathiLanguage.text(if (live) "Mic on · mute" else "Unmute",if (live) "माइक चालू · म्यूट" else "माइक चालू करें")
        if (micToggle.text != name) micToggle.text = name
        mic.visibility = if (available && live) View.GONE else View.VISIBLE
    }
    private fun row(vararg buttons:View) = HorizontalScrollView(service).apply {
        isHorizontalScrollBarEnabled=false
        addView(LinearLayout(service).apply { buttons.forEach { addView(it) } })
    }
    private var pinned: android.graphics.Point? = null
    fun resetPosition() { pinned=null }
    private val secondary = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(conversation)
        addView(row(help, replay))
        addView(row(micToggle, newGoal))
        addView(row(move))
    }
    private var currentMessage = ""
    private val more = chip().apply { setOnClickListener { toggleOptions() } }
    private fun options(open: Boolean) {
        secondary.visibility = if (open) View.VISIBLE else View.GONE
        more.text = if (open) SaathiLanguage.text("Less","कम") else SaathiLanguage.text("More","और")
    }
    private fun toggleOptions() {
        options(secondary.visibility != View.VISIBLE)
        positionPanel(target ?: avoid)
        if (panelAdded) wm.updateViewLayout(panel, panelParams)
    }
    private val content = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(4))

        addView(LinearLayout(service).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(cue, dp(58), dp(66))
            addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        })
        addView(field)
        addView(row(action,confirm,cancelEdit))
        addView(row(more,stopButton))
        addView(secondary)
    }
    private val panel: ScrollView = ScrollView(service).apply {
        background = GradientDrawable().apply { setColor(Color.rgb(57, 41, 71)); cornerRadius = dp(12).toFloat() }
        addView(content)
    }
    private val panelParams = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
    private val safeInsetTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    var keyboardTop: Int? = null
        set(value) {
            if (field == value) return
            field = value
            if (panelAdded && !editing) {
                positionPanel(target ?: avoid)
                wm.updateViewLayout(panel, panelParams)
            }
        }
    var editing = false
        private set

    fun present(message: String, rect: Rect? = null, canReply: Boolean = false, canRetry: Boolean = false,
                gesture: Gesture? = null, gestureArea: Rect? = null, resumeLabel: String? = null,
                canFinishTyping: Boolean = false, avoidArea: Rect? = null, canReplan: Boolean = false,
                sources: List<Source> = emptyList(), canTalk: Boolean = false, explaining: Boolean = false,
                canConfirm:Boolean = false, completed:Boolean = false, loading: Boolean = false) {
        if (editing) return
        if (currentMessage != message) options(false)
        currentMessage = message
        more.visibility = View.VISIBLE
        showLoading(loading)
        cancelEdit.visibility = View.GONE
        privatePanel = resumeLabel != null
        micState(hasMic,live)
        move.text = tr("Move"); stopButton.text = tr(if (completed) "Done" else "Stop"); replay.text = tr("Repeat")
        confirm.text = SaathiLanguage.text("Yes, that worked","हाँ, मेरा काम हो गया")
        confirm.visibility = if (canConfirm) View.VISIBLE else View.GONE
        newGoal.text = tr("Change goal"); chat.text = tr("Ask"); mic.text = tr("Speak"); help.text = tr("I’m stuck")
        cancelEdit.text = tr("Cancel")
        replay.visibility = if (canTalk) View.VISIBLE else View.GONE
        newGoal.visibility = if (privatePanel || completed) View.GONE else View.VISIBLE
        val linked = SpannableStringBuilder(tr(message))
        for (source in sources.distinctBy { it.url }) {
            val uri = Uri.parse(source.url)
            if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) continue
            linked.append("\n")
            val start = linked.length
            linked.append(source.title.ifBlank { uri.host.orEmpty() })
            linked.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    try {
                        service.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(service, "No browser available to open this source.", Toast.LENGTH_SHORT).show()
                    }
                }
            }, start, linked.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        label.text = linked
        label.setLinkTextColor(Color.WHITE)
        label.movementMethod = if (sources.isEmpty()) null else LinkMovementMethod.getInstance()
        help.visibility = if (canReplan) View.VISIBLE else View.GONE
        field.visibility = View.GONE
        conversation.visibility = if (canTalk) View.VISIBLE else View.GONE
        chat.visibility = if (completed) View.GONE else View.VISIBLE
        val buttonText = when {
            explaining -> "Back to step"
            resumeLabel != null -> resumeLabel
            canReply -> "Answer"
            canRetry -> "Retry"
            canFinishTyping -> "Finished typing"
            else -> null
        }
        action.visibility = if (buttonText != null) View.VISIBLE else View.GONE
        action.text = buttonText?.let(::tr)
        action.setOnClickListener {
            when {
                explaining -> backToStep()
                resumeLabel != null -> resumeGuide()
                canReply -> editReply(false)
                canRetry -> retry()
                canFinishTyping -> finishedTyping()
            }
        }
        move.visibility = View.VISIBLE
        cue.gesture = gesture
        target = rect?.let(::Rect) ?: gestureArea?.let(::gestureSpot)
        avoid = avoidArea
        positionPanel(target ?: avoid)
        val showOutline = target != null
        if (showOutline && !outlineAdded) {
            // Keep the instruction window above the shade when a loading message becomes a highlight.
            if (panelAdded) { wm.removeViewImmediate(panel); panelAdded = false }
            wm.addView(outline, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).apply {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            })
            outlineAdded = true
        } else if (!showOutline && outlineAdded) {
            wm.removeViewImmediate(outline)
            outlineAdded = false
        }
        outline.invalidate()
        if (panelAdded) wm.updateViewLayout(panel, panelParams) else {
            wm.addView(panel, panelParams)
            panelAdded = true
        }
    }

    private fun gestureSpot(area: Rect): Rect {
        val width = minOf(area.width(), dp(72))
        val height = minOf(area.height(), dp(48))
        val left = area.centerX() - width / 2
        val top = area.centerY() - height / 2
        return Rect(left, top, left + width, top + height)
    }

    init {
        var downX = 0f; var downY = 0f; var initialX = 0; var initialY = 0; var dragged = false
        move.setOnTouchListener { view,event ->
            val frame = wm.currentWindowMetrics
            val inset = frame.windowInsets.getInsets(safeInsetTypes)
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val location = IntArray(2); panel.getLocationOnScreen(location)
                    initialX = location[0]-frame.bounds.left-inset.left
                    initialY = location[1]-frame.bounds.top-inset.top
                    downX=event.rawX; downY=event.rawY; dragged=false
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx=(event.rawX-downX).toInt(); val dy=(event.rawY-downY).toInt()
                    if (dragged || kotlin.math.abs(dx)+kotlin.math.abs(dy)>dp(5)) {
                        dragged=true; pinned=android.graphics.Point(initialX+dx,initialY+dy)
                        positionPanel(target); wm.updateViewLayout(panel,panelParams)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragged) view.performClick()
            }
            true
        }
    }
    private fun tr(s:String) = SaathiLanguage.ui(s)
    private fun positionPanel(anchor: Rect?) {
        pinned?.takeUnless { editing }?.let { point ->
            val metrics=wm.currentWindowMetrics; val inset=metrics.windowInsets.getInsets(safeInsetTypes)
            val width=metrics.bounds.width()-inset.left-inset.right
            val height=(keyboardTop ?: (metrics.bounds.bottom-inset.bottom))-metrics.bounds.top-inset.top
            panelParams.width=minOf(dp(304),width)
            panelParams.gravity=Gravity.TOP or Gravity.LEFT
            panelParams.x=point.x.coerceIn(0,(width-panelParams.width).coerceAtLeast(0))
            panelParams.y=point.y.coerceIn(0,(height-panel.height).coerceAtLeast(0))
            return
        }
        panelParams.fitInsetsTypes = safeInsetTypes
        panelParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        if (anchor == null) {
            panelParams.gravity = if (keyboardTop == null) Gravity.BOTTOM else Gravity.TOP
            panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
            panelParams.x = 0
            panelParams.y = 0
            return
        }
        val metrics = wm.currentWindowMetrics
        val insets = metrics.windowInsets.getInsets(safeInsetTypes)
        val frame = metrics.bounds
        val width = (frame.width() - insets.left - insets.right).coerceAtLeast(1)
        val bottom = minOf(frame.bottom - insets.bottom, keyboardTop ?: frame.bottom)
        val height = (bottom - frame.top - insets.top).coerceAtLeast(1)
        // Window offsets are relative to the inset frame; node bounds are screen coordinates.
        val box = Rect(anchor).apply { offset(-frame.left - insets.left, -frame.top - insets.top) }
        val gap = dp(8)
        val cardWidth = minOf(dp(304), (width - 2 * gap).coerceAtLeast(1))
        panel.measure(View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
        var cardHeight = panel.measuredHeight
        // A full-screen clickable surface can leave no room for a separate card.
        // Mark a smaller touch spot inside it, on the side away from the card.
        if (box.bottom + gap + cardHeight > height && box.top - gap < cardHeight &&
            box.right + gap + cardWidth > width && box.left - gap < cardWidth) {
            val spot = gestureSpot(box)
            if (box.centerY() < height / 2) spot.offsetTo(spot.left, box.top)
            else spot.offsetTo(spot.left, box.bottom - spot.height())
            box.set(spot)
            target = Rect(spot).apply { offset(frame.left + insets.left, frame.top + insets.top) }
            // Large text and short landscape windows can require a scrollable card.
            val room = maxOf(box.top, height - box.bottom) - gap
            if (cardHeight > room) {
                cardHeight = room.coerceIn(1, height)
                panelParams.height = cardHeight
            }
        }
        var left = box.centerX() - cardWidth / 2
        val top = when {
            box.bottom + gap + cardHeight <= height -> box.bottom + gap
            box.top - gap >= cardHeight -> box.top - gap - cardHeight
            box.right + gap + cardWidth <= width -> {
                left = box.right + gap
                box.centerY() - cardHeight / 2
            }
            box.left - gap >= cardWidth -> {
                left = box.left - gap - cardWidth
                box.centerY() - cardHeight / 2
            }
            box.top > height - box.bottom -> 0
            else -> height - cardHeight
        }
        panelParams.gravity = Gravity.TOP or Gravity.LEFT
        panelParams.width = cardWidth
        panelParams.x = left.coerceIn(0, width - cardWidth)
        panelParams.y = top.coerceIn(0, (height - cardHeight).coerceAtLeast(0))
    }

    private fun editReply(question: Boolean, redirect:Boolean = false) {
        showLoading(false)
        editing = true
        options(false)
        more.visibility = View.GONE
        confirm.visibility=View.GONE
        micToggle.visibility=View.GONE; replay.visibility=View.GONE; newGoal.visibility=View.GONE
        conversation.visibility = View.GONE
        help.visibility = View.GONE
        // Some devices draw the IME above an accessibility overlay without resizing
        // its window. Keep the reply and its Send button away from the keyboard.
        panelParams.gravity = Gravity.TOP
        panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
        panelParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        panelParams.x = 0
        panelParams.y = 0
        panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        wm.updateViewLayout(panel, panelParams)
        field.visibility = View.VISIBLE
        field.hint = tr(if (redirect) "New goal" else if (question) "Ask about this step" else "Your reply")
        field.setText("")
        field.imeOptions = EditorInfo.IME_ACTION_SEND
        field.setOnEditorActionListener { _, id, _ ->
            id == EditorInfo.IME_ACTION_SEND && action.performClick()
        }
        field.requestFocus()
        field.post { service.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        action.text = tr("Send")
        action.visibility = View.VISIBLE
        cancelEdit.visibility = View.VISIBLE
        action.setOnClickListener {
            val answer = field.text.toString().trim()
            if (answer.isNotEmpty()) {
                service.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                hide()
                if (redirect) changeGoal(answer) else if (question) ask(answer) else reply(answer)
            }
        }
    }

    fun hide() {
        showLoading(false)
        editing = false
        currentMessage = ""
        options(false)
        target = null
        avoid = null
        cue.gesture = null
        if (outlineAdded) { wm.removeViewImmediate(outline); outlineAdded = false }
        if (panelAdded) { wm.removeViewImmediate(panel); panelAdded = false }
        panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
