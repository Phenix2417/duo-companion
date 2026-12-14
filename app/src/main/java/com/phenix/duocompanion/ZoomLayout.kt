package com.phenix.duocompanion

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout

/**
 * Two fingers pinch-zoom and pan [target] (one finger still reaches the children,
 * so text can be selected). Zoom stays between 1× and 5×, and the picture can't be
 * dragged off its frame.
 */
class ZoomLayout @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    var target: View? = null
        set(v) { field = v; v?.pivotX = 0f; v?.pivotY = 0f }
    private var scale = 1f
    private var lastFx = Float.NaN
    private var lastFy = Float.NaN

    private val detector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val t = target ?: return false
            val ns = (scale * d.scaleFactor).coerceIn(1f, 5f)
            val fx = d.focusX - t.left; val fy = d.focusY - t.top
            t.translationX = fx - (fx - t.translationX) * ns / scale
            t.translationY = fy - (fy - t.translationY) * ns / scale
            scale = ns
            t.scaleX = ns; t.scaleY = ns
            clamp()
            return true
        }
    })

    fun reset() {
        scale = 1f
        target?.apply { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f }
    }

    private fun clamp() {
        val t = target ?: return
        val w = t.width.toFloat(); val h = t.height.toFloat()
        t.translationX = t.translationX.coerceIn(w - w * scale, 0f)
        t.translationY = t.translationY.coerceIn(h - h * scale, 0f)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.pointerCount >= 2 && target?.visibility == View.VISIBLE) {
            lastFx = Float.NaN
            detector.onTouchEvent(ev)
            return true
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        detector.onTouchEvent(ev)
        val t = target ?: return true
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount >= 2) {
                var sx = 0f; var sy = 0f
                for (i in 0 until ev.pointerCount) { sx += ev.getX(i); sy += ev.getY(i) }
                val fx = sx / ev.pointerCount; val fy = sy / ev.pointerCount
                if (!lastFx.isNaN() && !detector.isInProgress) {
                    t.translationX += fx - lastFx; t.translationY += fy - lastFy
                    clamp()
                }
                lastFx = fx; lastFy = fy
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> lastFx = Float.NaN
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> lastFx = Float.NaN
        }
        return true
    }
}
