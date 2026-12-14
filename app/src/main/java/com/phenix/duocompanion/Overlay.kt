package com.phenix.duocompanion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.abs
import kotlin.math.max

/** Paints translated text over the original text boxes of a frame. */
object Overlay {

    fun render(src: Bitmap, items: List<Pair<Ocr.Block, String>>): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val fill = Paint()
        for ((b, t) in items) {
            if (t.isBlank() || t == b.text) continue
            val r = Rect(b.box).apply { inset(-3, -3) }
            if (!r.intersect(0, 0, out.width, out.height)) continue
            val bg = edgeColor(src, r)
            val fg = textColor(src, b.box, bg)
            fill.color = bg
            c.drawRect(r, fill)
            drawFitted(c, t, r, fg, b.box.height().toFloat() / b.lineCount)
        }
        return out
    }

    private fun drawFitted(c: Canvas, text: String, r: Rect, color: Int, origLineH: Float) {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            typeface = Typeface.DEFAULT_BOLD
        }
        val w = max(1, r.width() - 4)
        fun layout(size: Float): StaticLayout {
            p.textSize = size
            return StaticLayout.Builder.obtain(text, 0, text.length, p, w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.0f)
                .build()
        }
        var lo = 6f
        var hi = max(8f, origLineH * 0.95f)
        repeat(12) {
            val mid = (lo + hi) / 2
            if (layout(mid).height <= r.height()) lo = mid else hi = mid
        }
        val l = layout(lo)
        c.save()
        c.clipRect(r)
        c.translate(r.left + 2f, r.top + max(0f, (r.height() - l.height) / 2f))
        l.draw(c)
        c.restore()
    }

    /** Median colour around the box edge: usually the dialog box's fill. */
    private fun edgeColor(b: Bitmap, r: Rect): Int {
        val rs = ArrayList<Int>(); val gs = ArrayList<Int>(); val bs = ArrayList<Int>()
        fun add(x: Int, y: Int) {
            if (x !in 0 until b.width || y !in 0 until b.height) return
            val p = b.getPixel(x, y)
            rs.add(Color.red(p)); gs.add(Color.green(p)); bs.add(Color.blue(p))
        }
        val stepX = max(1, r.width() / 40)
        val stepY = max(1, r.height() / 10)
        for (x in r.left until r.right step stepX) { add(x, r.top); add(x, r.bottom - 1) }
        for (y in r.top until r.bottom step stepY) { add(r.left, y); add(r.right - 1, y) }
        if (rs.isEmpty()) return Color.BLACK
        rs.sort(); gs.sort(); bs.sort()
        return Color.rgb(rs[rs.size / 2], gs[gs.size / 2], bs[bs.size / 2])
    }

    /** The original text colour: pixels inside the box that differ most from the background. */
    private fun textColor(b: Bitmap, box: Rect, bg: Int): Int {
        var sr = 0L; var sg = 0L; var sb = 0L; var n = 0
        val step = max(1, max(box.width(), box.height()) / 60)
        for (y in box.top until box.bottom step step) for (x in box.left until box.right step step) {
            if (x !in 0 until b.width || y !in 0 until b.height) continue
            val p = b.getPixel(x, y)
            val d = abs(Color.red(p) - Color.red(bg)) + abs(Color.green(p) - Color.green(bg)) + abs(Color.blue(p) - Color.blue(bg))
            if (d > 180) { sr += Color.red(p); sg += Color.green(p); sb += Color.blue(p); n++ }
        }
        val bgLum = lum(bg)
        if (n > 0) {
            val col = Color.rgb((sr / n).toInt(), (sg / n).toInt(), (sb / n).toInt())
            if (abs(lum(col) - bgLum) > 90) return col
        }
        return if (bgLum > 128) Color.BLACK else Color.WHITE
    }

    private fun lum(c: Int) = (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
}
