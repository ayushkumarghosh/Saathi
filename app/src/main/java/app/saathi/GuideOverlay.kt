package app.saathi

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*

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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(5, 134, 109)
        strokeWidth = dp(4).toFloat()
        style = Paint.Style.STROKE
    }
    private val outline = object : View(service) {
        private val screenOrigin = IntArray(2)
        private val local = RectF()
        override fun onDraw(canvas: Canvas) {
            val box = target ?: return
            getLocationOnScreen(screenOrigin)
            local.set(box)
            local.offset(-screenOrigin[0].toFloat(), -screenOrigin[1].toFloat())
            local.inset(paint.strokeWidth / 2, paint.strokeWidth / 2)
            canvas.drawRoundRect(local, dp(9).toFloat(), dp(9).toFloat(), paint)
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
    var editing = false
        private set

    fun present(message: String, rect: Rect? = null, canReply: Boolean = false, canRetry: Boolean = false) {
        if (editing) return
        label.text = message
        field.visibility = View.GONE
        action.visibility = if (canReply || canRetry) View.VISIBLE else View.GONE
        action.text = if (canReply) "Answer" else "Retry"
        action.setOnClickListener { if (canReply) editReply() else retry() }
        target = rect?.let(::Rect)
        if (rect != null && !outline.isAttachedToWindow) {
            wm.addView(outline, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN))
        } else if (rect == null && outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        outline.invalidate()
        val gravity = if (rect != null && rect.centerY() > wm.currentWindowMetrics.bounds.centerY())
            Gravity.TOP else Gravity.BOTTOM
        if (!panel.isAttachedToWindow) {
            panelParams.gravity = gravity
            wm.addView(panel, panelParams)
        } else if (gravity != panelParams.gravity) {
            panelParams.gravity = gravity
            wm.updateViewLayout(panel, panelParams)
        }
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
        if (outline.isAttachedToWindow) wm.removeViewImmediate(outline)
        if (panel.isAttachedToWindow) wm.removeViewImmediate(panel)
        panelParams.flags = panelParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    }
}
