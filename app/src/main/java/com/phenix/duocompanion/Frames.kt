package com.phenix.duocompanion

import android.graphics.Bitmap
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
}
