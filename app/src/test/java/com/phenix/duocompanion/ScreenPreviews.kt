package com.phenix.duocompanion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test

/** Previews of the bottom screen (Retroid Pocket Duo: 1280 × 960, 4:3). Run: gradle recordPaparazziDebug */
class ScreenPreviews {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 1280, screenHeight = 960,
            xdpi = 356, ydpi = 356, density = Density.XHIGH,
            orientation = ScreenOrientation.LANDSCAPE,
        ),
        theme = "Theme.Duo",
        maxPercentDifference = 1.0,
    )

    /** A made-up game frame: a scene and a dialog box with English text. */
    private fun sampleFrame(): Pair<Bitmap, List<Ocr.Block>> {
        val w = 1280; val h = 720
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF3B6EA5.toInt(); c.drawRect(0f, 0f, w.toFloat(), 420f, p)          // sky
        p.color = 0xFF4E8F3A.toInt(); c.drawRect(0f, 420f, w.toFloat(), h.toFloat(), p)  // grass
        p.color = 0xFF7A5230.toInt(); c.drawRect(560f, 250f, 720f, 430f, p)             // house
        p.color = 0xFFB23A2E.toInt(); c.drawRect(540f, 210f, 740f, 260f, p)
        p.color = 0xFFF2D16B.toInt(); c.drawCircle(1120f, 110f, 55f, p)                 // sun
        // dialog box
        p.color = 0xFF14213D.toInt(); c.drawRoundRect(RectF(60f, 470f, 1220f, 690f), 18f, 18f, p)
        p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 6f
        c.drawRoundRect(RectF(60f, 470f, 1220f, 690f), 18f, 18f, p); p.style = Paint.Style.FILL
        p.typeface = Typeface.MONOSPACE; p.textSize = 40f; p.color = Color.WHITE
        val name = "ELDER:"; val l1 = "The sword you seek lies beyond"; val l2 = "the frozen pass. Take this map."
        c.drawText(name, 100f, 530f, p); c.drawText(l1, 100f, 590f, p); c.drawText(l2, 100f, 650f, p)
        // HUD
        p.textSize = 34f; c.drawText("HP 42/50", 40f, 50f, p)
        val blocks = listOf(
            Ocr.Block(name, Rect(98, 498, 250, 540), 1),
            Ocr.Block("$l1 $l2", Rect(98, 558, 860, 662), 2),
        )
        return b to blocks
    }

    private fun dp(v: View, x: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, x.toFloat(), v.resources.displayMetrics).toInt()

    private fun companion(): View {
        val root = paparazzi.inflate<View>(R.layout.activity_companion)
        root.findViewById<TextView>(R.id.status).text = "Done — long-press text to select it"
        (root.findViewById<View>(R.id.gameEdit) as TextView).text = "Crystal Quest (SNES)"
        val tabs = root.findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabs)
        tabs.addTab(tabs.newTab().setText("Translation"))
        tabs.addTab(tabs.newTab().setText("Game info"))
        return root
    }

    /** paneW × paneH: the picture area in px (measured from the earlier previews). */
    private fun showPicture(root: View, zoom: Boolean, paneW: Int = 1250, paneH: Int = 720) {
        val (frame, blocks) = sampleFrame()
        val region: Rect? = Frames.displayRegion(frame.width, frame.height, 0, blocks.map { it.box }, zoom, paneW, paneH)
        val pairs = listOf(blocks[0] to "长老：", blocks[1] to "你要找的剑就在冰封山口的另一边。拿上这张地图吧。")
        val out = Overlay.render(frame, pairs)
        val r = region ?: Rect(0, 0, frame.width, frame.height)
        root.findViewById<ImageView>(R.id.shot).setImageBitmap(Bitmap.createBitmap(out, r.left, r.top, r.width(), r.height()))
        root.findViewById<View>(R.id.shotFrame).visibility = View.VISIBLE
        root.findViewById<View>(R.id.scroll).visibility = View.GONE
        for (id in intArrayOf(R.id.btnZoomText, R.id.btnOriginal, R.id.btnHistory, R.id.btnFull)) root.findViewById<View>(id).visibility = View.VISIBLE
    }

    @Test fun translation_whole_screen() {
        val root = companion()
        showPicture(root, zoom = false)
        root.findViewById<TextView>(R.id.btnZoomText).text = "Zoom to text"
        paparazzi.snapshot(root)
    }

    @Test fun translation_zoom_to_text() {
        val root = companion()
        // around the text, shaped like the picture area (about 1264 × 520 px here)
        showPicture(root, zoom = true)
        paparazzi.snapshot(root)
    }

    @Test fun translation_full_screen() {
        val root = companion()
        showPicture(root, zoom = true, paneW = 1264, paneH = 944)
        for (id in intArrayOf(R.id.topBar, R.id.tabRow)) root.findViewById<View>(id).visibility = View.GONE
        root.findViewById<View>(R.id.btnFsTranslate).visibility = View.VISIBLE
        root.findViewById<TextView>(R.id.btnFull).text = "Exit full screen"
        paparazzi.snapshot(root)
    }

    @Test fun game_info_chat() {
        val root = companion()
        root.findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabs).getTabAt(1)?.select()
        root.findViewById<View>(R.id.translatePane).visibility = View.GONE
        root.findViewById<View>(R.id.guidePane).visibility = View.VISIBLE
        val chat = root.findViewById<LinearLayout>(R.id.chat)
        root.findViewById<View>(R.id.chatHint).visibility = View.GONE
        fun bubble(text: String, mine: Boolean) {
            val r = dp(root, 16).toFloat(); val k = dp(root, 4).toFloat()
            val tv = TextView(root.context).apply {
                this.text = text
                background = GradientDrawable().apply {
                    cornerRadii = if (mine) floatArrayOf(r, r, k, k, r, r, r, r) else floatArrayOf(k, k, r, r, r, r, r, r)
                    setColor(if (mine) 0xFF2F6B45.toInt() else 0xFF252B2A.toInt())
                }
                setPadding(dp(root, 13), dp(root, 9), dp(root, 13), dp(root, 9))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setLineSpacing(0f, 1.4f)
                setTextColor(0xFFDEE4E2.toInt())
                maxWidth = (1280 * 0.78f).toInt()
            }
            val line = LinearLayout(root.context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = if (mine) Gravity.END else Gravity.START
                setPadding(dp(root, 4), 0, dp(root, 4), dp(root, 10))
            }
            if (!mine) line.addView(TextView(root.context).apply {
                this.text = "🎮"; gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF33547D.toInt()) }
                layoutParams = LinearLayout.LayoutParams(dp(root, 36), dp(root, 36)).apply { marginEnd = dp(root, 8) }
            })
            line.addView(tv)
            chat.addView(line)
        }
        bubble("Game info: Crystal Quest (SNES)", true)
        bubble("Crystal Quest is a 1994 SNES action RPG, about 20 hours long.\n\n1. Talk to everyone in town first; the Elder gives you the map.\n2. Buy two Warm Cloaks before the frozen pass, or you lose HP every few steps.\n3. The sword is in the ice cave at the top of the pass.\n\nSources: GameFAQs walkthrough, Crystal Quest Wiki", false)
        bubble("How do I get through the frozen pass?", true)
        bubble("Looking it up…", false)
        paparazzi.snapshot(root)
    }

    @Test fun missions() {
        val root = companion()
        root.findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabs).apply {
            addTab(newTab().setText("Missions")); getTabAt(2)?.select()
        }
        root.findViewById<View>(R.id.translatePane).visibility = View.GONE
        root.findViewById<View>(R.id.missionsPane).visibility = View.VISIBLE
        root.findViewById<TextView>(R.id.status).text = "You are in Frostpeak Pass"
        val maps = listOf(
            Missions.GameMap("Willow Village", listOf("Talk to the Elder", "Find the lost cat (side)", "Deliver bread to the inn (side)")),
            Missions.GameMap("Frostpeak Pass", listOf("Cross the frozen bridge", "Defeat the Ice Golem", "Rescue the trapped miner (side)", "Collect 5 frost lilies (side)")),
            Missions.GameMap("Ice Cave", listOf("Find the Crystal Sword", "Open the sealed door")),
            Missions.GameMap("Royal Castle", listOf("Report to the King", "Train with the guard captain (side)")),
        )
        val done = setOf("Willow Village|Talk to the Elder", "Willow Village|Find the lost cat (side)", "Frostpeak Pass|Cross the frozen bridge")
        val st = MissionsView.State("Crystal Quest (SNES)", maps, done, "Frostpeak Pass", setOf("Frostpeak Pass", "Willow Village"))
        MissionsView(root.context).render(root.findViewById(R.id.missionsList), root.findViewById(R.id.missionsTitle), st,
            object : MissionsView.Actions {
                override fun toggleMap(map: String) {}
                override fun setDone(map: String, mission: String, on: Boolean) {}
                override fun askAbout(map: String, mission: String) {}
            })
        paparazzi.snapshot(root)
    }
}
