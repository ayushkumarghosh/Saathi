package app.saathi

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.*
import app.saathi.guide.Gesture

internal class GuideOverlay(
    private val service: AccessibilityService,
    private val stop: () -> Unit,
    private val retry: () -> Unit,
    private val reply: (String) -> Unit
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private fun dp(n: Int) = (n * service.resources.displayMetrics.density).toInt()
    private fun params(w: Int, h: Int, extraFlags: Int = 0) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or extraFlags, PixelFormat.TRANSLUCENT
    )
    private var target: Rect? = null
    private var cue: GestureCue? = null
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
        private val pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1650L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
        }

        fun refreshMotion(reset: Boolean) {
            if (reset || cue == null || !ValueAnimator.areAnimatorsEnabled()) pulse.cancel()
            if (isAttachedToWindow && cue != null && ValueAnimator.areAnimatorsEnabled() && !pulse.isStarted) pulse.start()
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            refreshMotion(false)
        }

        override fun onDetachedFromWindow() {
            pulse.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            getLocationOnScreen(screenOrigin)
            target?.let { drawSpotlight(canvas, it) }
            canvas.save()
            canvas.translate(-screenOrigin[0].toFloat(), -screenOrigin[1].toFloat())
            cue?.draw(canvas, if (pulse.isRunning) pulse.animatedFraction else .42f)
            canvas.restore()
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
    private val panel = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(4))
        background = GradientDrawable().apply { setColor(Color.rgb(23, 49, 46)); cornerRadius = dp(12).toFloat() }
        addView(label)
        addView(field)
        addView(LinearLayout(service).apply {
            addView(action)
            addView(Button(service).apply { text = "Stop"; setOnClickListener { stop() } })
        })
    }
    private val panelParams = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
    private val safeInsetTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    var editing = false
        private set

    fun present(message: String, rect: Rect? = null, canReply: Boolean = false, canRetry: Boolean = false,
                gesture: Gesture? = null, gestureArea: Rect? = null) {
        if (editing) return
        label.text = message
        field.visibility = View.GONE
        action.visibility = if (canReply || canRetry) View.VISIBLE else View.GONE
        action.text = if (canReply) "Answer" else "Retry"
        action.setOnClickListener { if (canReply) editReply() else retry() }
        target = rect?.let(::Rect)
        val previousGesture = cue?.gesture
        cue = if (gesture != null && gestureArea != null)
            GestureCue(gesture, gestureArea, wm.currentWindowMetrics.bounds, service.resources.displayMetrics.density)
            else null
        val showOutline = rect != null || cue != null
        if (showOutline && !outline.isAttachedToWindow) {
            // Keep the instruction window above the shade when a loading message becomes a highlight.
            if (panel.isAttachedToWindow) wm.removeViewImmediate(panel)
            wm.addView(outline, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN).apply {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            })
        } else if (!showOutline && outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        outline.refreshMotion(previousGesture != cue?.gesture)
        val anchor = rect?.let(::Rect)
        cue?.bounds?.let { anchor?.union(it) }
        positionPanel(anchor ?: cue?.bounds)
        if (panel.isAttachedToWindow) wm.updateViewLayout(panel, panelParams) else wm.addView(panel, panelParams)
    }

    private fun positionPanel(anchor: Rect?) {
        panelParams.fitInsetsTypes = safeInsetTypes
        if (anchor == null) {
            panelParams.gravity = Gravity.BOTTOM
            panelParams.width = WindowManager.LayoutParams.MATCH_PARENT
            panelParams.x = 0
            panelParams.y = 0
            return
        }
        val metrics = wm.currentWindowMetrics
        val insets = metrics.windowInsets.getInsets(safeInsetTypes)
        val frame = metrics.bounds
        val width = (frame.width() - insets.left - insets.right).coerceAtLeast(1)
        val height = (frame.height() - insets.top - insets.bottom).coerceAtLeast(1)
        // Window offsets are relative to the inset frame; node bounds are screen coordinates.
        val box = Rect(anchor).apply { offset(-frame.left - insets.left, -frame.top - insets.top) }
        val gap = dp(8)
        val cardWidth = minOf(dp(304), (width - 2 * gap).coerceAtLeast(1))
        panel.measure(View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
        val cardHeight = panel.measuredHeight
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
        panelParams.flags = panelParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        wm.updateViewLayout(panel, panelParams)
        field.visibility = View.VISIBLE
        field.setText("")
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
        cue = null
        if (outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        if (panel.isAttachedToWindow) wm.removeViewImmediate(panel)
        panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
