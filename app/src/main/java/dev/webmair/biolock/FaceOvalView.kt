package dev.webmair.biolock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Draws a dark scrim with a clear oval "window" in the middle and a coloured ring,
 * like the NADRA face-capture screen. The ring colour shows progress:
 * red = not ready, amber = almost, green = good.
 */
class FaceOvalView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : View(context, attrs, defStyle) {

    enum class RingState { BAD, WARN, GOOD }

    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC000000.toInt() }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f
        color = Color.RED
    }

    private val oval = RectF()
    var ringState: RingState = RingState.BAD
        set(value) { field = value; invalidate() }

    /** The oval rectangle in view pixels (so the camera math can match the UI). */
    fun ovalRect(): RectF = RectF(oval)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val ovalW = w * 0.72f
        val ovalH = ovalW * 1.3f
        val cx = w / 2f
        val cy = h * 0.42f
        oval.set(cx - ovalW / 2f, cy - ovalH / 2f, cx + ovalW / 2f, cy + ovalH / 2f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        canvas.drawOval(oval, clearPaint)
        canvas.restoreToCount(layer)

        ringPaint.color = when (ringState) {
            RingState.BAD -> 0xFFDC2626.toInt()
            RingState.WARN -> 0xFFF59E0B.toInt()
            RingState.GOOD -> 0xFF16A34A.toInt()
        }
        canvas.drawOval(oval, ringPaint)
    }
}
