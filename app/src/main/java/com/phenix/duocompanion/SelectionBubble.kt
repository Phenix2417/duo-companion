package com.phenix.duocompanion

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The Bible app's dictionary bubble (features/words/bubble.tsx, styles.css .sel-toolbar / .dict),
 * for text selected anywhere in Duo Companion: a rounded card 36dp above the selection
 * (below it when there's no room) with a pointer at the words, a row of buttons, then the
 * selection, its pronunciation, the meaning in Chinese and a short English note.
 */
class SelectionBubble(
    private val act: AppCompatActivity,
    private val claude: ClaudeClient,
    private val game: () -> String,
    private val onAsk: (String) -> Unit,
) {
    // The Bible app's dark colours (theme.ts / styles.css)
    private val surface = 0xFF252B2A.toInt()
    private val textCol = 0xFFDEE4E2.toInt()
    private val muted = 0xFF9AA5A2.toInt()
    private val primary = 0xFF8FDCC4.toInt()
    private val divider = 0xFF3A4241.toInt()

    private var popup: PopupWindow? = null
    private var watch: Job? = null
    private var lookupJob: Job? = null
    private val cache = HashMap<String, ClaudeClient.Lookup>()

    private lateinit var root: FrameLayout
    private lateinit var bubble: LinearLayout
    private lateinit var arrow: View
    private lateinit var scroll: ScrollView
    private lateinit var panel: LinearLayout
    private lateinit var head: TextView
    private lateinit var phon: TextView
    private lateinit var zh: TextView
    private lateinit var en: TextView
    private var selected = ""
    private var anchor = Triple(0f, 0, 0) // x, top, bottom (in the window)

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), act.resources.displayMetrics).toInt()

    /** Shows the bubble for whatever gets selected in this TextView. */
    fun attach(tv: TextView, context: () -> String = { tv.text.toString() }) {
        tv.customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.clear() // the bubble replaces the system's Copy / Select all bar
                startWatching(tv, context)
                return true
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean { menu.clear(); return true }
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false
            override fun onDestroyActionMode(mode: ActionMode) { hide() }
        }
    }

    private fun startWatching(tv: TextView, context: () -> String) {
        watch?.cancel()
        watch = act.lifecycleScope.launch {
            var last = ""; var since = 0L; var shown = ""
            while (isActive) {
                val s = minOf(tv.selectionStart, tv.selectionEnd)
                val e = maxOf(tv.selectionStart, tv.selectionEnd)
                val sel = if (s >= 0 && e > s && e <= tv.text.length) tv.text.substring(s, e).trim() else ""
                val now = System.currentTimeMillis()
                if (sel != last) { last = sel; since = now }
                else if (sel.isNotEmpty() && sel != shown && now - since > 350) { // the finger has settled
                    shown = sel
                    show(tv, s, e, sel, context())
                }
                delay(120)
            }
        }
    }

    /** True while something is selected and the bubble is up. */
    val isOpen: Boolean get() = popup != null

    fun hide() {
        watch?.cancel(); watch = null
        lookupJob?.cancel()
        popup?.dismiss(); popup = null
    }

    private fun build() {
        val panelW = minOf(dp(340), act.resources.displayMetrics.widthPixels - dp(40))
        root = FrameLayout(act).apply { setPadding(dp(8), dp(8), dp(8), dp(8)); clipToPadding = false; clipChildren = false }
        bubble = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(surface) }
            setPadding(dp(12), dp(10), dp(12), dp(6))
            elevation = dp(8).toFloat()
        }
        // Row of buttons (.sel-toolbar .row)
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun btn(label: String, onClick: () -> Unit) = TextView(act).apply {
            text = label
            setTextColor(primary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            val tv = TypedValue()
            act.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
        }
        row.addView(btn("Copy") {
            act.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", selected))
            Toast.makeText(act, "Copied", Toast.LENGTH_SHORT).show()
        })
        row.addView(btn("Ask") { val q = selected; hide(); onAsk(q) })
        row.addView(btn("✕") { hide() })
        bubble.addView(row)
        // The dictionary panel (.dict): a line above, min(340, screen − 40) wide, up to 42% of the screen tall
        bubble.addView(View(act).apply { setBackgroundColor(divider) },
            LinearLayout.LayoutParams(panelW, 1).apply { topMargin = dp(4) })
        panel = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(6), dp(8), dp(6), dp(2)) }
        head = TextView(act).apply {
            setTextColor(textCol); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); setTextIsSelectable(true)
        }
        phon = TextView(act).apply { setTextColor(muted); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        zh = TextView(act).apply {
            setTextColor(textCol); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setLineSpacing(0f, 1.5f)
            setPadding(0, dp(4), 0, dp(6)); setTextIsSelectable(true)
        }
        en = TextView(act).apply {
            setTextColor(muted); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setLineSpacing(0f, 1.45f)
            setPadding(0, 0, 0, dp(6)); setTextIsSelectable(true)
        }
        panel.addView(head); panel.addView(phon); panel.addView(zh); panel.addView(en)
        scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = true; addView(panel) }
        bubble.addView(scroll, LinearLayout.LayoutParams(panelW, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bubble, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(7); bottomMargin = dp(7)
        })
        // The pointer: a 14dp square turned 45°, half out of the bubble's edge
        arrow = View(act).apply {
            background = GradientDrawable().apply { cornerRadius = dp(2).toFloat(); setColor(surface) }
            rotation = 45f
            elevation = dp(8).toFloat()
        }
        root.addView(arrow, FrameLayout.LayoutParams(dp(14), dp(14)))
    }

    private fun show(tv: TextView, s: Int, e: Int, sel: String, context: String) {
        val layout = tv.layout ?: return
        val loc = IntArray(2); tv.getLocationInWindow(loc)
        val l1 = layout.getLineForOffset(s); val l2 = layout.getLineForOffset(e)
        val x = loc[0] + tv.totalPaddingLeft - tv.scrollX +
            if (l1 == l2) (layout.getPrimaryHorizontal(s) + layout.getPrimaryHorizontal(e)) / 2f
            else (tv.width - tv.totalPaddingLeft - tv.totalPaddingRight) / 2f
        val top = loc[1] + tv.totalPaddingTop - tv.scrollY + layout.getLineTop(l1)
        val bottom = loc[1] + tv.totalPaddingTop - tv.scrollY + layout.getLineBottom(l2)
        anchor = Triple(x, top, bottom)
        selected = sel

        if (popup == null) build()
        head.text = sel.take(80)
        phon.text = ""; phon.visibility = View.GONE
        en.text = ""; en.visibility = View.GONE
        zh.text = "Looking up…"; zh.setTextColor(muted); zh.setTypeface(null, Typeface.ITALIC)
        place()

        lookupJob?.cancel()
        lookupJob = act.lifecycleScope.launch {
            val r = try {
                cache[sel] ?: claude.lookup(sel, context.take(800), game()).also { cache[sel] = it }
            } catch (ex: Exception) {
                ClaudeClient.Lookup(sel, "", "Couldn't look it up: ${ex.message}", "")
            }
            if (selected != sel || popup == null) return@launch
            head.text = r.head.ifBlank { sel }.take(80)
            phon.text = r.phonetic; phon.visibility = if (r.phonetic.isBlank()) View.GONE else View.VISIBLE
            zh.text = r.zh; zh.setTextColor(textCol); zh.setTypeface(null, Typeface.NORMAL)
            en.text = r.en; en.visibility = if (r.en.isBlank()) View.GONE else View.VISIBLE
            place()
        }
    }

    /** placePopup: 36dp above the words, else below them; kept on the screen; the pointer at the words. */
    private fun place() {
        val dm = act.resources.displayMetrics
        val decor = act.window.decorView
        val screenW = decor.width.takeIf { it > 0 } ?: dm.widthPixels
        val screenH = decor.height.takeIf { it > 0 } ?: dm.heightPixels
        val pad = dp(8); val half = dp(7); val gap = dp(36)

        // Panel at most 42% of the screen tall (it scrolls past that)
        scroll.layoutParams = scroll.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        panel.measure(View.MeasureSpec.makeMeasureSpec(scroll.layoutParams.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val maxPanel = (screenH * 0.42f).toInt()
        if (panel.measuredHeight > maxPanel) scroll.layoutParams = scroll.layoutParams.apply { height = maxPanel }

        root.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val w = root.measuredWidth; val h = root.measuredHeight
        val bubbleH = bubble.measuredHeight
        val (ax, top, bottom) = anchor

        var below = false
        var y = top - gap - h + pad + half
        if (y + pad + half < dp(4)) { y = bottom + gap - pad - half; below = true }
        y = y.coerceIn(dp(4) - pad, maxOf(dp(4) - pad, screenH - h + pad - dp(4)))
        val x = (ax - w / 2f).toInt().coerceIn(dp(8) - pad, maxOf(dp(8) - pad, screenW - w + pad - dp(8)))
        val arrowX = (ax - x).toInt().coerceIn(pad + dp(16), w - pad - dp(16))

        arrow.layoutParams = (arrow.layoutParams as FrameLayout.LayoutParams).apply {
            leftMargin = arrowX - pad - dp(7)
            topMargin = if (below) 0 else bubbleH
        }
        val p = popup
        if (p == null) {
            popup = PopupWindow(root, w, h, false).apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                isOutsideTouchable = false
                isClippingEnabled = false
                showAtLocation(decor, Gravity.NO_GRAVITY, x, y)
            }
        } else {
            p.update(x, y, w, h)
        }
    }
}
