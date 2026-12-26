package app.sakixi.telephone

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

/** Scroll a long text to its end and back, or cut it when Android's animations are off. */
object Marquee {
    private const val START_PAUSE = 1800L
    private const val END_PAUSE = 1400L
    private const val SPEED_DP_S = 26f
    /** Start time per text, so that it stays in phase between frames. */
    private val startTimes = HashMap<String, Long>()
    private val eraser = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT) }

    /** Draw a text: x = left, base = baseline. */
    fun draw(c: Canvas, v: View, t: String, p: Paint, x: Float, base: Float, space: Float) {
        val w = p.measureText(t)
        if (w <= space) { c.drawText(t, x, base, p); return }
        if (!ValueAnimator.areAnimatorsEnabled()) { c.drawText(ellipsize(t, p, space), x, base, p); return }
        val now = SystemClock.uptimeMillis()
        if (startTimes.size > 64) startTimes.clear()
        val start = startTimes.getOrPut(t) { now }
        val travel = w - space
        val travelMs = (travel / (SPEED_DP_S * v.resources.displayMetrics.density) * 1000f).toLong().coerceAtLeast(400L)
        val cycle = START_PAUSE + travelMs + END_PAUSE + travelMs
        val k = (now - start) % cycle
        fun smooth(f: Float) = f * f * (3 - 2 * f)
        var offset = 0f
        var next = 16L
        when {
            k < START_PAUSE -> next = START_PAUSE - k
            k < START_PAUSE + travelMs -> offset = travel * smooth((k - START_PAUSE) / travelMs.toFloat())
            k < START_PAUSE + travelMs + END_PAUSE -> { offset = travel; next = START_PAUSE + travelMs + END_PAUSE - k }
            else -> offset = travel * (1f - smooth((k - START_PAUSE - travelMs - END_PAUSE) / travelMs.toFloat()))
        }
        val top = base - p.textSize * 1.3f; val bottom = base + p.textSize * 0.5f
        val n = c.saveLayer(x, top, x + space, bottom, null)
        c.drawText(t, x - offset, base, p)
        val edge = 14f * v.resources.displayMetrics.density
        if (offset < travel) eraser.shader = android.graphics.LinearGradient(x + space - edge, 0f, x + space, 0f, 0, 0xFF000000.toInt(), android.graphics.Shader.TileMode.CLAMP)
            .also { c.drawRect(x + space - edge, top, x + space, bottom, eraser) }
        if (offset > 0f) eraser.shader = android.graphics.LinearGradient(x, 0f, x + edge, 0f, 0xFF000000.toInt(), 0, android.graphics.Shader.TileMode.CLAMP)
            .also { c.drawRect(x, top, x + edge, bottom, eraser) }
        c.restoreToCount(n)
        v.postInvalidateDelayed(next.coerceAtLeast(16L))
    }

    fun ellipsize(t: String, p: Paint, space: Float): String {
        if (p.measureText(t) <= space) return t
        return t.take(p.breakText(t, true, space - p.measureText("…"), null)).trimEnd() + "…"
    }
}
