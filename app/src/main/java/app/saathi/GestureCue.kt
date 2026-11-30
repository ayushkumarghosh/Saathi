package app.saathi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import app.saathi.guide.Gesture
import kotlin.math.min

/** An instruction-card illustration. Its canvas never extends over the highlighted control. */
internal class GestureCue(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val mint = Color.rgb(218, 177, 243)
    private val hand = Path().apply {
        moveTo(-3f, 1f)
        cubicTo(-3f, -3f, 3f, -3f, 3f, 1f)
        lineTo(3f, 7f)
        lineTo(9f, 8f)
        quadTo(13f, 9f, 12f, 14f)
        lineTo(11f, 19f)
        lineTo(1f, 19f)
        lineTo(-6f, 11f)
        quadTo(-8f, 7f, -5f, 7f)
        lineTo(-3f, 9f)
        close()
    }
    private var epoch = 0L
    var gesture: Gesture? = null
        set(value) {
            if (field != value) epoch = SystemClock.uptimeMillis()
            field = value
            visibility = if (value == null) GONE else VISIBLE
            contentDescription = value?.name?.replace('_', ' ')
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val move = gesture ?: return
        val animate = ValueAnimator.areAnimatorsEnabled()
        val phase = if (animate) ((SystemClock.uptimeMillis() - epoch) % 1400L) / 1400f else .55f
        val progress = (phase / .78f).coerceIn(0f, 1f)
        val ease = progress * progress * (3f - 2f * progress)
        canvas.save()
        canvas.translate(width / 2f, height / 2f - 4 * resources.displayMetrics.density)
        val scale = min(width / 58f, height / 66f)
        canvas.scale(scale, scale)
        paint.style = Paint.Style.STROKE
        paint.color = mint
        paint.strokeWidth = 2.6f
        if (move == Gesture.tap) {
            canvas.drawCircle(0f, 0f, 5f + 9f * ease, paint)
            canvas.translate(0f, 4f * (1 - ease))
        } else {
            val dx = move.dx.toFloat()
            val dy = move.dy.toFloat()
            val x = dx * 15f
            val y = dy * 15f
            canvas.drawLine(-x, -y, x, y, paint)
            canvas.drawLine(x, y, x - 6*dx + 5*dy, y - 6*dy - 5*dx, paint)
            canvas.drawLine(x, y, x - 6*dx - 5*dy, y - 6*dy + 5*dx, paint)
            canvas.translate(x * (2*ease - 1), y * (2*ease - 1))
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawPath(hand, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.rgb(89, 54, 110)
        canvas.drawPath(hand, paint)
        canvas.restore()
        if (animate && isShown) postInvalidateOnAnimation()
    }
}
