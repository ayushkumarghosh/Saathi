package app.saathi

import android.accessibilityservice.AccessibilityService
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import app.saathi.guide.Gesture

internal class GuideOverlay(
    private val service: AccessibilityService,
    private val stop: () -> Unit,
    private val retry: () -> Unit,
    private val resumeGuide: () -> Unit,
    private val finishedTyping: () -> Unit,
    private val reply: (String) -> Unit
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private fun dp(n: Int) = (n * service.resources.displayMetrics.density).toInt()
    private fun params(w: Int, h: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extraFlags, PixelFormat.TRANSLUCENT
    )
    private var target: Rect? = null
    private var avoid: Rect? = null
    private val cue = GestureCue(service)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(26, 0, 0, 0) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(5, 134, 109)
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
    private val label = TextView(service).apply { setTextColor(Color.WHITE); textSize = 16f }
    private val field = EditText(service).apply {
        hint = "Your reply"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
        filters = arrayOf(android.text.InputFilter.LengthFilter(350))
    }
    private val action = Button(service)
    private val move: Button = Button(service).apply {
        text = "Move"
        visibility = View.GONE
        setOnClickListener {
            panelParams.gravity = if (panelParams.gravity == Gravity.TOP) Gravity.BOTTOM else Gravity.TOP
            wm.updateViewLayout(panel, panelParams)
        }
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
        addView(LinearLayout(service).apply {
            addView(action)
            addView(move)
            addView(Button(service).apply { text = "Stop"; setOnClickListener { stop() } })
        })
    }
    private val panel: ScrollView = ScrollView(service).apply {
        background = GradientDrawable().apply { setColor(Color.rgb(23, 49, 46)); cornerRadius = dp(12).toFloat() }
        addView(content)
    }
    private val panelParams = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
    private val safeInsetTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    var keyboardTop: Int? = null
        set(value) {
            if (field == value) return
            field = value
            if (panel.isAttachedToWindow && !editing) {
                positionPanel(target ?: avoid)
                wm.updateViewLayout(panel, panelParams)
            }
        }
    var editing = false
        private set

    fun present(message: String, rect: Rect? = null, canReply: Boolean = false, canRetry: Boolean = false,
                gesture: Gesture? = null, gestureArea: Rect? = null, resumeLabel: String? = null,
                canFinishTyping: Boolean = false, avoidArea: Rect? = null) {
        if (editing) return
        label.text = message
        field.visibility = View.GONE
        val buttonText = when {
            resumeLabel != null -> resumeLabel
            canReply -> "Answer"
            canRetry -> "Retry"
            canFinishTyping -> "Finished typing"
            else -> null
        }
        action.visibility = if (buttonText != null) View.VISIBLE else View.GONE
        action.text = buttonText
        action.setOnClickListener {
            when {
                resumeLabel != null -> resumeGuide()
                canReply -> editReply()
                canRetry -> retry()
                canFinishTyping -> finishedTyping()
            }
        }
        move.visibility = if (resumeLabel != null && rect == null) View.VISIBLE else View.GONE
        cue.gesture = gesture
        target = rect?.let(::Rect) ?: gestureArea?.let(::gestureSpot)
        avoid = avoidArea
        positionPanel(target ?: avoid)
        val showOutline = target != null
        if (showOutline && !outline.isAttachedToWindow) {
            // Keep the instruction window above the shade when a loading message becomes a highlight.
            if (panel.isAttachedToWindow) wm.removeViewImmediate(panel)
            wm.addView(outline, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).apply {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            })
        } else if (!showOutline && outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        outline.invalidate()
        if (panel.isAttachedToWindow) wm.updateViewLayout(panel, panelParams) else wm.addView(panel, panelParams)
    }

    private fun gestureSpot(area: Rect): Rect {
        val width = minOf(area.width(), dp(72))
        val height = minOf(area.height(), dp(48))
        val left = area.centerX() - width / 2
        val top = area.centerY() - height / 2
        return Rect(left, top, left + width, top + height)
    }

    private fun positionPanel(anchor: Rect?) {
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

    private fun editReply() {
        editing = true
        // Some devices draw the IME above an accessibility overlay without resizing
        // its window. Keep the reply and its Send button away from the keyboard.
        panelParams.gravity = Gravity.TOP
        panelParams.x = 0
        panelParams.y = 0
        panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        wm.updateViewLayout(panel, panelParams)
        field.visibility = View.VISIBLE
        field.setText("")
        field.imeOptions = EditorInfo.IME_ACTION_SEND
        field.setOnEditorActionListener { _, id, _ ->
            id == EditorInfo.IME_ACTION_SEND && action.performClick()
        }
        field.requestFocus()
        field.post { service.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        action.text = "Send"
        action.setOnClickListener {
            val answer = field.text.toString().trim()
            if (answer.isNotEmpty()) {
                service.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                hide()
                reply(answer)
            }
        }
    }

    fun hide() {
        editing = false
        target = null
        avoid = null
        cue.gesture = null
        if (outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        if (panel.isAttachedToWindow) wm.removeViewImmediate(panel)
        panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
