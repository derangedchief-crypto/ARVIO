package tv.streamguide.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** Consistent vector strokes instead of device-dependent Unicode control glyphs. */
internal class PlaybackControlIcon(private val kind: String) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TvStyle.white
        style = Paint.Style.STROKE
        strokeWidth = 1.8f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (kind) {
            "guide" -> {
                canvas.drawRoundRect(3f, 4f, 21f, 20f, 2f, 2f, paint)
                canvas.drawLine(8f, 4f, 8f, 20f, paint)
                canvas.drawLine(3f, 10f, 21f, 10f, paint)
                canvas.drawLine(3f, 15f, 21f, 15f, paint)
            }
            "pause" -> {
                canvas.drawRoundRect(6f, 4f, 9f, 20f, 1f, 1f, paint)
                canvas.drawRoundRect(15f, 4f, 18f, 20f, 1f, 1f, paint)
            }
            "play" -> canvas.drawPath(Path().apply {
                moveTo(7f, 4f); lineTo(20f, 12f); lineTo(7f, 20f); close()
            }, paint)
            "settings" -> {
                canvas.drawCircle(12f, 12f, 7f, paint)
                canvas.drawCircle(12f, 12f, 3f, paint)
                repeat(8) {
                    canvas.drawLine(12f, 2f, 12f, 5f, paint)
                    canvas.rotate(45f, 12f, 12f)
                }
            }
            else -> {
                paint.style = if (kind == "saved") Paint.Style.FILL else Paint.Style.STROKE
                canvas.drawPath(Path().apply {
                    repeat(10) { index ->
                        val angle = Math.PI * index / 5 - Math.PI / 2
                        val radius = if (index % 2 == 0) 10.0 else 4.5
                        val x = (12 + kotlin.math.cos(angle) * radius).toFloat()
                        val y = (12 + kotlin.math.sin(angle) * radius).toFloat()
                        if (index == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }, paint)
            }
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
