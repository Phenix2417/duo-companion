package com.phenix.duocompanion

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.abs

object Frames {
    fun crop(b: Bitmap, mode: Int): Bitmap = when (mode) {
        1 -> Bitmap.createBitmap(b, 0, b.height / 2, b.width, b.height - b.height / 2)
        2 -> Bitmap.createBitmap(b, 0, b.height * 2 / 3, b.width, b.height - b.height * 2 / 3)
        else -> b
    }

    /** Tiny grayscale fingerprint used to notice when the picture changes. */
    fun signature(b: Bitmap): IntArray {
        val w = 32; val h = 18
        val s = Bitmap.createScaledBitmap(b, w, h, true)
        val px = IntArray(w * h)
        s.getPixels(px, 0, w, 0, 0, w, h)
        return IntArray(px.size) {
            val c = px[it]
            ((c shr 16 and 255) * 30 + (c shr 8 and 255) * 59 + (c and 255) * 11) / 100
        }
    }

    /** Mean absolute difference, 0..255. */
    fun diff(a: IntArray?, b: IntArray?): Double {
        if (a == null || b == null || a.size != b.size) return 255.0
        var s = 0L
        for (i in a.indices) s += abs(a[i] - b[i])
        return s.toDouble() / a.size
    }

    /**
     * The part of a frame to show: the read area (rows from [top] down), or, with [zoom],
     * just around the text boxes, widened to the shape of the picture area (paneW × paneH)
     * so it fills it, and kept inside the frame.
     */
    fun displayRegion(w: Int, h: Int, top: Int, boxes: List<Rect>, zoom: Boolean, paneW: Int, paneH: Int): Rect {
        val whole = Rect(0, top, w, h)
        if (!zoom || boxes.isEmpty()) return whole
        val u = Rect(boxes[0])
        boxes.forEach { u.union(it) }
        val m = (maxOf(u.width(), u.height()) * 0.08f).toInt() + 12
        u.inset(-m, -m)
        val shape = paneW.coerceAtLeast(1).toFloat() / paneH.coerceAtLeast(1)
        if (u.width().toFloat() / u.height() < shape) {
            val nw = (u.height() * shape).toInt(); val cx = u.centerX(); u.left = cx - nw / 2; u.right = u.left + nw
        } else {
            val nh = (u.width() / shape).toInt(); val cy = u.centerY(); u.top = cy - nh / 2; u.bottom = u.top + nh
        }
        // Too big for the frame: shrink to the frame's own size in the pane's shape.
        if (u.width() > w) { val nh = (w / shape).toInt(); u.set(0, u.centerY() - nh / 2, w, u.centerY() - nh / 2 + nh) }
        if (u.height() > h) { val nw = (h * shape).toInt(); u.set(u.centerX() - nw / 2, 0, u.centerX() - nw / 2 + nw, h) }
        if (u.left < 0) u.offset(-u.left, 0)
        if (u.right > w) u.offset(w - u.right, 0)
        if (u.top < 0) u.offset(0, -u.top)
        if (u.bottom > h) u.offset(0, h - u.bottom)
        if (!u.intersect(0, 0, w, h)) return whole
        return u
    }
}
