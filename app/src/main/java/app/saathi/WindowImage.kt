package app.saathi

import android.graphics.*
import android.hardware.HardwareBuffer
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

internal object WindowImage {
    fun encode(buffer: HardwareBuffer, colors: ColorSpace, frame: Rect, page: Observation): String? {
        val masks = page.imageMasks ?: return null
        if (buffer.width != frame.width() || buffer.height != frame.height()) return null
        val source = Bitmap.wrapHardwareBuffer(buffer, colors) ?: return null
        val pixels = try { source.copy(Bitmap.Config.ARGB_8888, true) } finally { source.recycle() }
        try {
            val canvas = Canvas(pixels)
            canvas.translate(-frame.left.toFloat(), -frame.top.toFloat())
            val paint = Paint().apply { color = Color.DKGRAY }
            for (mask in masks) canvas.drawRect(mask, paint)
            val scale = minOf(1f, 1200f / maxOf(pixels.width, pixels.height))
            val scaled = Bitmap.createBitmap((pixels.width * scale).roundToInt().coerceAtLeast(1),
                (pixels.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            try {
                val marked = Canvas(scaled)
                marked.drawBitmap(pixels, null, Rect(0, 0, scaled.width, scaled.height), Paint(Paint.FILTER_BITMAP_FLAG))
                paint.isAntiAlias = true
                paint.textSize = 14f
                for ((id, rect) in page.bounds) {
                    val x = ((rect.left - frame.left) * scale).coerceAtLeast(0f)
                    val y = ((rect.top - frame.top) * scale).coerceAtLeast(0f)
                    paint.color = Color.rgb(76, 43, 95)
                    marked.drawRoundRect(x, y, x + paint.measureText(id) + 6, y + 18, 3f, 3f, paint)
                    paint.color = Color.WHITE
                    marked.drawText(id, x + 3, y + 14, paint)
                }
                val bytes = ByteArrayOutputStream()
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 76, bytes) || bytes.size() > 600000) return null
                return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
            } finally { scaled.recycle() }
        } finally { pixels.recycle() }
    }
}
