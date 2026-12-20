package com.videotoolkit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/** خط زمني: مؤشر أخضر للبداية، أحمر للنهاية، أصفر لموضع التشغيل. */
class TimelineView(context: Context) : View(context) {

    interface Listener {
        fun onStartChanged(ms: Long)
        fun onEndChanged(ms: Long)
        fun onSeek(ms: Long)
    }

    var listener: Listener? = null

    var durationMs: Long = 0L
        set(v) { field = v; invalidate() }
    var startMs: Long = 0L
        set(v) { field = v; invalidate() }
    var endMs: Long = 0L
        set(v) { field = v; invalidate() }
    var posMs: Long = 0L
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val pad = 20f * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var drag = 0 // 0 لا شيء، 1 بداية، 2 نهاية، 3 موضع التشغيل

    private fun t2x(t: Long): Float {
        val w = width - 2 * pad
        return if (durationMs <= 0) pad else pad + (t.toFloat() / durationMs) * w
    }

    private fun x2t(x: Float): Long {
        val w = width - 2 * pad
        if (durationMs <= 0 || w <= 0) return 0L
        return ((x - pad) / w * durationMs).toLong().coerceIn(0L, durationMs)
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val barTop = h * 0.45f
        val barBot = h * 0.65f
        paint.style = Paint.Style.FILL
        paint.color = 0xFF404040.toInt()
        c.drawRect(pad, barTop, width - pad, barBot, paint)
        if (durationMs <= 0) return

        val xs = t2x(startMs)
        val xe = t2x(endMs)
        paint.color = 0xFF3A7BD5.toInt()
        c.drawRect(xs, barTop, xe, barBot, paint)

        paint.color = 0xFF2ECC71.toInt()
        c.drawRect(xs - 2 * d, h * 0.15f, xs + 2 * d, h * 0.9f, paint)
        path.reset()
        path.moveTo(xs, h * 0.05f)
        path.lineTo(xs + 14 * d, h * 0.05f)
        path.lineTo(xs, h * 0.3f)
        path.close()
        c.drawPath(path, paint)

        paint.color = 0xFFE74C3C.toInt()
        c.drawRect(xe - 2 * d, h * 0.15f, xe + 2 * d, h * 0.9f, paint)
        path.reset()
        path.moveTo(xe, h * 0.05f)
        path.lineTo(xe - 14 * d, h * 0.05f)
        path.lineTo(xe, h * 0.3f)
        path.close()
        c.drawPath(path, paint)

        paint.color = 0xFFFFD400.toInt()
        val xp = t2x(posMs)
        c.drawRect(xp - 1.5f * d, 0f, xp + 1.5f * d, h, paint)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (durationMs <= 0) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val xs = t2x(startMs)
                val xe = t2x(endMs)
                val slop = 24 * d
                drag = when {
                    abs(e.x - xs) <= slop && abs(e.x - xs) <= abs(e.x - xe) -> 1
                    abs(e.x - xe) <= slop -> 2
                    else -> 3
                }
                applyDrag(e.x)
            }
            MotionEvent.ACTION_MOVE -> applyDrag(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drag = 0
        }
        return true
    }

    private fun applyDrag(x: Float) {
        val t = x2t(x)
        when (drag) {
            1 -> {
                startMs = minOf(t, endMs)
                posMs = startMs
                listener?.onStartChanged(startMs)
                listener?.onSeek(startMs)
            }
            2 -> {
                endMs = maxOf(t, startMs)
                posMs = endMs
                listener?.onEndChanged(endMs)
                listener?.onSeek(endMs)
            }
            3 -> {
                posMs = t
                listener?.onSeek(t)
            }
        }
    }
}
