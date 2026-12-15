package com.phenix.duocompanion

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

/** Draws the Missions list: one section per map (tap to open or close), a checkbox per mission. */
class MissionsView(private val ctx: Context) {
    data class State(
        val game: String,
        val maps: List<Missions.GameMap>,
        val done: Set<String>,
        val current: String,
        val expanded: Set<String>,
    )

    interface Actions {
        fun toggleMap(map: String)
        fun setDone(map: String, mission: String, on: Boolean)
        fun askAbout(map: String, mission: String)
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    /** Fills [list]; returns the view of the current map's section (to scroll to), if any. */
    fun render(list: LinearLayout, title: TextView, st: State, act: Actions): View? {
        list.removeAllViews()
        val total = st.maps.sumOf { it.missions.size }
        val doneCount = st.maps.sumOf { m -> m.missions.count { "${m.name}|$it" in st.done } }
        title.text = "${st.game}  ·  $doneCount / $total done"
        var currentView: View? = null
        for (m in st.maps) {
            val open = m.name in st.expanded
            val mDone = m.missions.count { "${m.name}|$it" in st.done }
            val here = m.name == st.current
            val head = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(if (here) 0xFF22406B.toInt() else 0xFF1F2430.toInt())
                }
                setOnClickListener { act.toggleMap(m.name) }
            }
            head.addView(TextView(ctx).apply {
                text = (if (open) "▾  " else "▸  ") + m.name
                setTextColor(0xFFF1F1F1.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (here) head.addView(TextView(ctx).apply {
                text = "You are here"
                setTextColor(0xFF0B1B33.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF8AB4F8.toInt()) }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10) })
            head.addView(TextView(ctx).apply {
                text = "$mDone/${m.missions.size}"
                setTextColor(if (mDone == m.missions.size && m.missions.isNotEmpty()) 0xFF8FDCC4.toInt() else 0xFF9AA0A6.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
            list.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            if (here) currentView = head
            if (!open) continue
            for (mission in m.missions) {
                val on = "${m.name}|$mission" in st.done
                list.addView(CheckBox(ctx).apply {
                    text = mission
                    isChecked = on
                    setTextColor(if (on) 0xFF7D858C.toInt() else 0xFFDEE4E2.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    paintFlags = if (on) paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                        else paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                    setOnCheckedChangeListener { _, v -> act.setDone(m.name, mission, v) }
                    setOnLongClickListener { act.askAbout(m.name, mission); true }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(16) })
            }
        }
        return currentView
    }
}
