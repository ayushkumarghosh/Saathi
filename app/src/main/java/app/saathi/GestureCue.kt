package app.saathi

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import app.saathi.guide.Gesture
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Draws a fingertip contact and its motion in screen coordinates. */
internal class GestureCue(val gesture: Gesture, area: Rect, screen: Rect, private val density: Float) {
    private val ink = Color.rgb(0, 87, 76)
    private val contact = Color.rgb(69, 225, 191)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val startX = if (gesture == Gesture.tap && area.width() > 130 * density)
        area.left + area.width() * .82f else area.exactCenterX()
    private val startY = area.exactCenterY()
    private val travel = 64 * density
    private val endX = (startX + gesture.dx * travel).coerceIn(screen.left.toFloat(), screen.right.toFloat())
    private val endY = (startY + gesture.dy * travel).coerceIn(screen.top.toFloat(), screen.bottom.toFloat())
    private val distance = hypot(endX - startX, endY - startY)
    private val angle = Math.toDegrees(atan2(gesture.dy.toDouble(), gesture.dx.toDouble())).toFloat()
    val bounds = Rect(minOf(startX, endX).toInt(), minOf(startY, endY).toInt(),
        maxOf(startX, endX).toInt() + 1, maxOf(startY, endY).toInt() + 1).apply {
        val margin = (17 * density).roundToInt()
        inset(-margin, -margin)
        intersect(screen)
    }

    fun draw(canvas: Canvas, phase: Float) {
        canvas.save()
        canvas.translate(startX, startY)
        canvas.rotate(angle)
        canvas.scale(density, density)
        val progress = ((phase - .12f) / .62f).coerceIn(0f, 1f)
        val ease = progress * progress * (3 - 2 * progress)
        val length = distance / density
        if (gesture == Gesture.tap) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = ink
            paint.alpha = ((1f - progress) * 210).roundToInt()
            canvas.drawCircle(0f, 0f, 6f + 10f * ease, paint)
        } else {
            // A two-tone rail remains legible against both dark and light controls.
            for (stroke in 0..1) {
                paint.color = if (stroke == 0) Color.WHITE else ink
                paint.strokeWidth = if (stroke == 0) 5f else 2f
                canvas.drawLine(0f, 0f, length, 0f, paint)
                val head = minOf(6f, length / 3)
                canvas.drawLine(length - head, -head, length, 0f, paint)
                canvas.drawLine(length - head, head, length, 0f, paint)
            }
        }
        paint.style = Paint.Style.FILL
        val x = length * ease
        val radius = if (gesture == Gesture.tap) 5f + 1.5f * (1f - ease) else 6f
        paint.color = ink
        canvas.drawCircle(x, 0f, radius + 2.5f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x, 0f, radius + 1f, paint)
        paint.color = contact
        canvas.drawCircle(x, 0f, radius - 1f, paint)
        canvas.restore()
    }
}
