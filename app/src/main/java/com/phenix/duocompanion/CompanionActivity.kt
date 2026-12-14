package com.phenix.duocompanion

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Runs on the bottom screen: translations, game info and Q&A. */
class CompanionActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var claude: ClaudeClient

    private lateinit var feed: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var status: TextView
    private lateinit var gameEdit: EditText
    private lateinit var autoSwitch: MaterialSwitch
    private lateinit var askEdit: EditText
    private lateinit var includeScreen: CheckBox

    private var busy = false
    private var autoJob: Job? = null
    private var watchJob: Job? = null
    private var lastOriginal = ""
    private val recent = ArrayDeque<String>()
    private var afterCapture: (() -> Unit)? = null
    private var settingGameFromCode = false
    private lateinit var shot: android.widget.ImageView
    private lateinit var tabs: com.google.android.material.tabs.TabLayout
    private lateinit var chat: LinearLayout
    private lateinit var chatScroll: ScrollView
    private var shotOriginal: Bitmap? = null
    private var shotTranslated: Bitmap? = null
    private var showingOriginal = false
    private var historyOpen = false
    private var shotPairs: List<Pair<Ocr.Block, String>> = emptyList()
    private var shotRegion = android.graphics.Rect()
    private lateinit var zoom: ZoomLayout
    /** true: the picture shows the top screen live; false: a translated picture is pinned until the screen changes */
    private var live = true
    private var pinnedSig: IntArray? = null
    private var lastLiveFrame: Bitmap? = null
    private lateinit var selBubble: SelectionBubble
    private val blockCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 500
    }

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                val i = Intent(this, CaptureService::class.java)
                    .putExtra(CaptureService.EXTRA_CODE, res.resultCode)
                    .putExtra(CaptureService.EXTRA_DATA, data)
                ContextCompat.startForegroundService(this, i)
                lifecycleScope.launch {
                    repeat(50) {
                        if (CaptureService.instance?.ready == true) {
                            delay(400) // let the first frame arrive
                            if (prefs.autoDetectGame) startGameWatcher()
                            afterCapture?.invoke()
                            afterCapture = null
                            return@launch
                        }
                        delay(100)
                    }
                    setStatus("Screen reading didn't start. Try again.")
                    autoSwitch.isChecked = false
                }
            } else {
                afterCapture = null
                autoSwitch.isChecked = false
                setStatus("Screen reading permission was declined")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_companion)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Prefs(this)
        claude = ClaudeClient(prefs)
        selBubble = SelectionBubble(this, claude, { gameEdit.text.toString() }) { sel ->
            runAsk("What does \"$sel\" mean here?", "What does \"$sel\" mean in this game, at this point?",
                gameEdit.text.toString(), currentFullFrame())
        }

        feed = findViewById(R.id.feed)
        scroll = findViewById(R.id.scroll)
        status = findViewById(R.id.status)
        gameEdit = findViewById(R.id.gameEdit)
        autoSwitch = findViewById(R.id.autoSwitch)
        askEdit = findViewById(R.id.askEdit)
        includeScreen = findViewById(R.id.includeScreen)
        shot = findViewById(R.id.shot)
        chat = findViewById(R.id.chat)
        findViewById<Button>(R.id.btnHistory).setOnClickListener {
            historyOpen = !historyOpen
            layoutTranslatePane()
        }
        chatScroll = findViewById(R.id.chatScroll)
        tabs = findViewById(R.id.tabs)
        tabs.addTab(tabs.newTab().setText("Translation"))
        tabs.addTab(tabs.newTab().setText("Game info"))
        tabs.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) {
                val guide = tab.position == 1
                findViewById<View>(R.id.translatePane).visibility = if (guide) View.GONE else View.VISIBLE
                chatScroll.visibility = if (guide) View.VISIBLE else View.GONE
                if (guide) scrollChatToEnd()
            }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
        })
        zoom = findViewById(R.id.translatePane)
        zoom.target = findViewById(R.id.shotFrame)
        findViewById<Button>(R.id.btnOriginal).setOnClickListener {
            showingOriginal = !showingOriginal
            refreshShot()
            layoutTranslatePane()
        }
        findViewById<Button>(R.id.btnZoomText).setOnClickListener {
            prefs.zoomToText = !prefs.zoomToText
            zoom.reset()
            refreshShot()
            layoutTranslatePane()
        }
        findViewById<Button>(R.id.btnFull).setOnClickListener { setFullscreen(!prefs.picFullscreen) }
        findViewById<Button>(R.id.btnFsTranslate).setOnClickListener { withCapture { translateNow(fromAuto = false) } }
        findViewById<View>(R.id.shotTexts).addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) shot.post { refreshShot() }
        }

        gameEdit.setText(prefs.gameName)
        gameEdit.doAfterTextChanged {
            prefs.gameName = it?.toString().orEmpty()
            if (!settingGameFromCode) prefs.gameAuto = false // the user typed it: keep it
        }
        findViewById<Button>(R.id.btnClearGame).setOnClickListener { setGame("", auto = true); setStatus("Game title cleared") }
        findViewById<Button>(R.id.btnDetect).setOnClickListener { withCapture { detectGame() } }

        findViewById<Button>(R.id.btnTranslate).setOnClickListener {
            withCapture { translateNow(fromAuto = false) }
        }
        autoSwitch.setOnCheckedChangeListener { _, on -> if (on) startAuto() else stopAuto() }
        findViewById<Button>(R.id.btnGuide).setOnClickListener { gameGuide() }
        findViewById<Button>(R.id.btnAsk).setOnClickListener { askQuestion() }
        askEdit.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) { askQuestion(); true } else false
        }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_SETTINGS_ONLY, true))
        }

        if (prefs.apiKey.isBlank()) {
            setStatus("Add your Anthropic API key in Settings (⚙) first")
        } else {
            setStatus("Tap Translate, or turn on Auto")
            // Start reading the screen right away so the game can be detected automatically.
            if (savedInstanceState == null && prefs.autoDetectGame) withCapture { startGameWatcher() }
        }
        lifecycleScope.launch { delay(8000); Updater.check(this@CompanionActivity, prefs, manual = false) }
        startPreview()
    }

    /** Re-identifies the game every minute while the title is auto-filled. */
    private fun startGameWatcher() {
        if (watchJob?.isActive == true) return
        watchJob = lifecycleScope.launch {
            delay(1500)
            while (isActive) {
                val canUpdate = prefs.gameAuto || gameEdit.text.isNullOrBlank()
                if (prefs.autoDetectGame && canUpdate) {
                    val f = currentFullFrame()
                    if (f != null) {
                        val d = runCatching { claude.detectGame(f) }.getOrNull()
                        if (d != null) applyDetection(d, forced = false)
                    }
                }
                delay(60_000)
            }
        }
    }

    private fun applyDetection(d: ClaudeClient.Detected, forced: Boolean): Boolean {
        if (d.game.isBlank()) return false
        val current = gameEdit.text.toString().trim()
        val differs = !d.game.equals(current, ignoreCase = true)
        val ok = forced || current.isEmpty() ||
            (prefs.gameAuto && differs && !d.confidence.equals("low", ignoreCase = true))
        if (ok && differs) {
            setGame(d.game, auto = true)
            if (!forced) setStatus("Game detected: ${d.game}")
        }
        return ok
    }

    private fun setStatus(s: String) {
        status.text = s
        // In full screen the status line is hidden: still show problems.
        if (prefs.picFullscreen && (s.startsWith("Error") || s.startsWith("No "))) {
            android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun withCapture(action: () -> Unit) {
        if (CaptureService.instance?.ready == true) { action(); return }
        afterCapture = action
        setStatus("Choose \"Entire screen\" in the next dialog")
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun currentFrame(): Bitmap? =
        CaptureService.instance?.latestFrame()?.let { Frames.crop(it, prefs.cropMode) }

    private fun translateNow(fromAuto: Boolean) {
        if (prefs.displayMode == 0) { translatePicture(fromAuto); return }
        if (busy) return
        val frame = currentFrame()
        if (frame == null) { setStatus("No picture yet — is the game on the top screen?"); return }
        busy = true
        setStatus(if (fromAuto) "Auto: new text, translating…" else "Translating…")
        lifecycleScope.launch {
            try {
                val t = claude.translate(frame, gameEdit.text.toString(), recent.toList())
                val current = gameEdit.text.toString().trim()
                if (t.game.isNotBlank() &&
                    (current.isEmpty() || (prefs.gameAuto && !t.game.equals(current, ignoreCase = true)))
                ) setGame(t.game, auto = true)
                when {
                    !t.hasText || t.translation.isBlank() ->
                        setStatus(if (fromAuto) "Auto: watching…" else "No text found on screen")
                    fromAuto && t.original.isNotBlank() && t.original == lastOriginal ->
                        setStatus("Auto: watching…")
                    else -> {
                        lastOriginal = t.original
                        val title = t.speaker.ifBlank { "Translation" }
                        addCard(title, t.translation, t.original, big = true)
                        recent.addLast("${t.original.take(120)} → ${t.translation.take(120)}")
                        while (recent.size > 4) recent.removeFirst()
                        setStatus(if (fromAuto) "Auto: watching…" else "Done")
                    }
                }
            } catch (e: Exception) {
                setStatus("Error: ${e.message}")
            } finally {
                busy = false
            }
        }
    }

    private fun norm(t: String) = t.lowercase().replace(Regex("\\s+"), " ").trim()

    /** Copy of the top screen with the text replaced by the translation. */
    private fun translatePicture(fromAuto: Boolean) {
        if (busy) return
        val full = currentFullFrame()
        if (full == null) { setStatus("No picture yet — is the game on the top screen?"); return }
        busy = true
        setStatus(if (fromAuto) "Auto: reading new text…" else "Reading text…")
        lifecycleScope.launch {
            try {
                val blocks = Ocr.read(full, prefs.cropMode)
                if (blocks.isEmpty()) {
                    setStatus(if (fromAuto) "Auto: watching…" else "No text found on screen")
                    return@launch
                }
                val key = blocks.joinToString("\n") { it.text }
                if (fromAuto && key == lastOriginal) { setStatus("Auto: watching…"); return@launch }

                // Only pay for text we haven't translated before (menus, HUD labels repeat a lot).
                val missing = blocks.map { it.text }.filter { blockCache[norm(it)] == null }.distinct()
                if (missing.isNotEmpty()) {
                    setStatus("Translating ${missing.size} text block(s)…")
                    val tr = claude.translateBlocks(full, missing, gameEdit.text.toString(), recent.toList())
                    missing.forEachIndexed { i, s -> blockCache[norm(s)] = tr[i] }
                }
                val pairs = blocks.map { it to (blockCache[norm(it.text)] ?: it.text) }
                val out = Overlay.render(full, pairs)
                shotOriginal = full
                shotTranslated = out
                showingOriginal = false
                shotPairs = pairs
                live = false
                pinnedSig = Frames.signature(Frames.crop(full, prefs.cropMode))
                historyOpen = false
                zoom.reset()
                if (prefs.picFullscreen) setFullscreen(true)
                shot.post { refreshShot() }
                findViewById<View>(R.id.emptyHint)?.visibility = View.GONE

                lastOriginal = key
                val changedPairs = pairs.filter { it.second != it.first.text }
                if (changedPairs.isNotEmpty()) {
                    val joinedT = changedPairs.joinToString("\n") { it.second }
                    val joinedO = changedPairs.joinToString("\n") { it.first.text }
                    addCard("Screen text", joinedT, joinedO, big = false)
                    recent.addLast("${joinedO.take(120)} → ${joinedT.take(120)}")
                    while (recent.size > 4) recent.removeFirst()
                }
                layoutTranslatePane()
                setStatus(if (fromAuto) "Auto: watching…" else "Done — long-press text to select it")
            } catch (e: Exception) {
                setStatus("Error: ${e.message}")
            } finally {
                busy = false
            }
        }
    }

    /** Sets the title from code; auto = true means later detections may replace it. */
    private fun setGame(title: String, auto: Boolean) {
        val changed = !title.equals(gameEdit.text.toString().trim(), ignoreCase = true)
        settingGameFromCode = true
        gameEdit.setText(title)
        settingGameFromCode = false
        prefs.gameAuto = auto
        if (changed) { recent.clear(); lastOriginal = ""; blockCache.clear() } // new game: forget old dialog context
    }

    private fun detectGame() {
        if (busy) return
        val frame = currentFullFrame()
        if (frame == null) { setStatus("No picture yet — is the game on the top screen?"); return }
        busy = true
        setStatus("Detecting game…")
        lifecycleScope.launch {
            try {
                val d = claude.detectGame(frame)
                if (d.game.isBlank()) {
                    setStatus("Couldn't tell which game this is. Try the title screen, or type it.")
                } else {
                    applyDetection(d, forced = true)
                    setStatus("Detected: ${d.game} (${d.confidence.ifBlank { "?" }} confidence). Edit it if wrong.")
                }
            } catch (e: Exception) {
                setStatus("Error: ${e.message}")
            } finally {
                busy = false
            }
        }
    }

    private fun startAuto() {
        withCapture {
            autoJob?.cancel()
            setStatus("Auto: watching…")
            autoJob = lifecycleScope.launch {
                var prev: IntArray? = null
                var lastSent: IntArray? = null
                var lastCall = 0L
                while (isActive) {
                    delay(600)
                    val f = currentFrame() ?: continue
                    val sig = Frames.signature(f)
                    // Wait until the picture has settled (typewriter text finished)
                    // and differs from the last frame we translated.
                    val stable = prev != null && Frames.diff(sig, prev) < 2.0
                    val changed = Frames.diff(sig, lastSent) > 5.0
                    prev = sig
                    val now = System.currentTimeMillis()
                    if (stable && changed && !busy && now - lastCall >= prefs.autoIntervalSec * 1000L) {
                        lastSent = sig
                        lastCall = now
                        translateNow(fromAuto = true)
                    }
                }
            }
        }
    }

    private fun stopAuto() {
        autoJob?.cancel()
        autoJob = null
        if (!busy) setStatus("Auto off")
    }

    private fun gameGuide() {
        val game = gameEdit.text.toString().trim()
        val frame = if (CaptureService.instance?.ready == true) currentFullFrame() else null
        if (game.isBlank() && frame == null) {
            setStatus("Type the game's name, or tap Translate once so it can be detected")
            return
        }
        runAsk(
            if (game.isBlank()) "Game info" else "Game info: $game",
            "Give me a quick overview of this game (what it is, platform, year, roughly how long it takes) " +
                "and the most useful tips. If the screenshot shows where I am, add specific advice for this part.",
            game, frame
        )
    }

    private fun askQuestion() {
        val q = askEdit.text.toString().trim()
        if (q.isEmpty()) return
        askEdit.setText("")
        val game = gameEdit.text.toString().trim()
        if (includeScreen.isChecked) {
            withCapture { runAsk(q, q, game, currentFullFrame()) }
        } else {
            runAsk(q, q, game, null)
        }
    }

    private fun currentFullFrame(): Bitmap? = CaptureService.instance?.latestFrame()

    private fun runAsk(shown: String, question: String, game: String, frame: Bitmap?) {
        if (busy) { setStatus("Still working on the last request…"); return }
        busy = true
        tabs.getTabAt(1)?.select()
        addBubble(shown, mine = true)
        val answer = addBubble("Looking it up…", mine = false, pending = true)
        setStatus("Looking it up…")
        lifecycleScope.launch {
            try {
                val a = claude.ask(question, game, frame)
                answer.text = a
                answer.setTextColor(0xFFDEE4E2.toInt())
                answer.setTypeface(null, Typeface.NORMAL)
                setStatus("Done")
            } catch (e: Exception) {
                answer.text = "Couldn't get an answer: ${e.message}"
                setStatus("Error: ${e.message}")
            } finally {
                busy = false
                scrollChatToEnd()
            }
        }
    }

    /** The screen copy fills the tab; the History button swaps it for the list of past translations. */
    private fun layoutTranslatePane() {
        val hasShot = prefs.displayMode == 0 &&
            ((!live && shotTranslated != null) || (live && CaptureService.instance?.ready == true))
        val showShot = hasShot && !historyOpen
        val pinned = showShot && !live
        findViewById<View>(R.id.shotFrame).visibility = if (showShot) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnOriginal).apply {
            visibility = if (pinned) View.VISIBLE else View.GONE
            text = if (showingOriginal) "Translated" else "Original"
        }
        findViewById<Button>(R.id.btnZoomText).apply {
            visibility = if (pinned) View.VISIBLE else View.GONE
            text = if (prefs.zoomToText) "Whole screen" else "Zoom to text"
        }
        findViewById<Button>(R.id.btnFull).apply {
            visibility = if (showShot) View.VISIBLE else View.GONE
            text = if (prefs.picFullscreen) "Exit full screen" else "⛶"
        }
        findViewById<Button>(R.id.btnFsTranslate).visibility = if (showShot && prefs.picFullscreen) View.VISIBLE else View.GONE
        scroll.visibility = if (showShot) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.btnHistory).apply {
            visibility = if (hasShot) View.VISIBLE else View.GONE
            text = if (historyOpen) "Back to screen" else "History"
        }
    }

    /** Which part of the frame to show: the read area, or just around the text, shaped like the pane. */
    private fun displayRegion(full: Bitmap): android.graphics.Rect {
        val top = when (prefs.cropMode) { 1 -> full.height / 2; 2 -> full.height * 2 / 3; else -> 0 }
        val whole = android.graphics.Rect(0, top, full.width, full.height)
        val blocks = shotPairs.map { it.first }
        if (!prefs.zoomToText || blocks.isEmpty()) return whole
        val u = android.graphics.Rect(blocks[0].box)
        blocks.forEach { u.union(it.box) }
        val m = (maxOf(u.width(), u.height()) * 0.08f).toInt() + 12
        u.inset(-m, -m)
        val pw = zoom.width.coerceAtLeast(1); val ph = zoom.height.coerceAtLeast(1)
        val shape = pw.toFloat() / ph
        if (u.width().toFloat() / u.height() < shape) {
            val nw = (u.height() * shape).toInt(); val cx = u.centerX(); u.left = cx - nw / 2; u.right = u.left + nw
        } else {
            val nh = (u.width() / shape).toInt(); val cy = u.centerY(); u.top = cy - nh / 2; u.bottom = u.top + nh
        }
        if (u.left < 0) u.offset(-u.left, 0)
        if (u.right > full.width) u.offset(full.width - u.right, 0)
        if (u.top < 0) u.offset(0, -u.top)
        if (u.bottom > full.height) u.offset(0, full.height - u.bottom)
        if (!u.intersect(0, 0, full.width, full.height)) return whole
        return u
    }

    /** Shows the current picture (translated or original) cut to the display region, with its selectable texts. */
    private fun refreshShot() {
        if (live) return
        val full = shotOriginal ?: return
        val out = shotTranslated ?: return
        val r = displayRegion(full)
        shotRegion = r
        val src = if (showingOriginal) full else out
        shot.setImageBitmap(Bitmap.createBitmap(src, r.left, r.top, r.width(), r.height()))
        buildShotTexts()
    }

    /**
     * Live preview: the Translation tab shows the top screen as it is (5 times a second).
     * A translated picture stays up until the screen changes, then the live view returns
     * (not while text in it is selected).
     */
    private fun startPreview() {
        lifecycleScope.launch {
            var wasShowing = false
            while (isActive) {
                delay(200)
                if (prefs.displayMode != 0) continue
                val f = currentFullFrame() ?: continue
                if (!live) {
                    val sig = pinnedSig
                    val changed = sig != null && Frames.diff(Frames.signature(Frames.crop(f, prefs.cropMode)), sig) > 8.0
                    if (!changed || selBubble.isOpen || showingOriginal) continue
                    live = true
                    zoom.reset()
                    lastLiveFrame = null
                }
                val visible = tabs.selectedTabPosition == 0 && !historyOpen
                if (!wasShowing || !visible) { layoutTranslatePane(); wasShowing = visible }
                if (!visible || f === lastLiveFrame) continue
                lastLiveFrame = f
                val top = when (prefs.cropMode) { 1 -> f.height / 2; 2 -> f.height * 2 / 3; else -> 0 }
                shotRegion = android.graphics.Rect(0, top, f.width, f.height)
                shot.setImageBitmap(if (top == 0) f else Bitmap.createBitmap(f, 0, top, f.width, f.height - top))
                findViewById<android.widget.FrameLayout>(R.id.shotTexts).removeAllViews()
            }
        }
    }

    /** The picture fills the whole bottom screen: controls and system bars hidden. */
    private fun setFullscreen(on: Boolean) {
        prefs.picFullscreen = on
        val v = if (on) View.GONE else View.VISIBLE
        for (id in intArrayOf(R.id.topBar, R.id.gameRow, R.id.status, R.id.tabs, R.id.askBar)) findViewById<View>(id).visibility = v
        if (on) tabs.getTabAt(0)?.select()
        val ctl = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            findViewById<View>(android.R.id.content).let { (it.parent as? View)?.setPadding(0, 0, 0, 0) }
        } else {
            ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        zoom.reset()
        layoutTranslatePane()
        zoom.post { refreshShot() }
    }

    /**
     * Lays an invisible, selectable copy of each text block exactly over its box on the
     * picture, so a long press selects the words (the translation, or the original
     * when the original picture is shown) and they can be copied.
     */
    private fun buildShotTexts() {
        val layer = findViewById<android.widget.FrameLayout>(R.id.shotTexts)
        layer.removeAllViews()
        if (shotTranslated == null || shotRegion.isEmpty) return
        val w = layer.width.toFloat(); val h = layer.height.toFloat()
        if (w <= 0 || h <= 0) return
        val reg = shotRegion
        val scale = minOf(w / reg.width(), h / reg.height())
        val dx = (w - reg.width() * scale) / 2f - reg.left * scale
        val dy = (h - reg.height() * scale) / 2f - reg.top * scale
        for ((b, t) in shotPairs) {
            if (!android.graphics.Rect.intersects(b.box, reg)) continue
            val text = if (showingOriginal || t.isBlank()) b.text else t
            val tv = TextView(this).apply {
                this.text = text
                setTextColor(android.graphics.Color.TRANSPARENT)
                highlightColor = 0x668AB4F8
                setTextIsSelectable(true)
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
                setAutoSizeTextTypeUniformWithConfiguration(4, 48, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            selBubble.attach(tv) { "Original: ${b.text}\nTranslation: $t" }
            val lp = android.widget.FrameLayout.LayoutParams(
                maxOf(1, (b.box.width() * scale).toInt()), maxOf(1, (b.box.height() * scale).toInt())
            ).apply {
                leftMargin = (dx + b.box.left * scale).toInt()
                topMargin = (dy + b.box.top * scale).toInt()
            }
            layer.addView(tv, lp)
        }
    }

    private fun scrollChatToEnd() = chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }

    /**
     * A chat bubble in the style of the Bible app's chat (.chat-line / .chat-bubble):
     * the player's questions on the right, answers on the left beside an avatar,
     * every corner rounded 16dp except the one by the speaker (4dp).
     */
    private fun addBubble(text: String, mine: Boolean, pending: Boolean = false): TextView {
        findViewById<View>(R.id.chatHint)?.visibility = View.GONE
        val r = dp(16).toFloat(); val k = dp(4).toFloat()
        val corners = if (mine) floatArrayOf(r, r, k, k, r, r, r, r) else floatArrayOf(k, k, r, r, r, r, r, r)
        val bubble = TextView(this).apply {
            this.text = text
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadii = corners
                setColor(if (mine) 0xFF2F6B45.toInt() else 0xFF252B2A.toInt())
            }
            setPadding(dp(13), dp(9), dp(13), dp(9))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setLineSpacing(0f, 1.4f)
            setTextColor(if (pending) 0xFF9AA0A6.toInt() else 0xFFDEE4E2.toInt())
            if (pending) setTypeface(null, Typeface.ITALIC)
            setTextIsSelectable(true)
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        }
        selBubble.attach(bubble)
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(dp(4), 0, dp(4), dp(10))
        }
        if (!mine) {
            val avatar = TextView(this).apply {
                this.text = "🎮"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFF33547D.toInt())
                }
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) }
            }
            line.addView(avatar)
        }
        line.addView(bubble, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        chat.addView(line)
        while (chat.childCount > 80) chat.removeViewAt(0)
        scrollChatToEnd()
        return bubble
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun addCard(title: String, body: String, original: String?, big: Boolean) {
        val card = MaterialCardView(this).apply {
            radius = dp(10).toFloat()
            setCardBackgroundColor(0xFF1F2430.toInt())
            strokeWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        col.addView(TextView(this).apply {
            text = title
            setTextColor(0xFF8AB4F8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            selBubble.attach(this)
            text = body
            setTextColor(0xFFF1F1F1.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (big) 20f else 15f)
            setLineSpacing(0f, 1.15f)
            setTextIsSelectable(true)
            setPadding(0, dp(4), 0, 0)
        })
        if (!original.isNullOrBlank()) {
            col.addView(TextView(this).apply {
                selBubble.attach(this)
                text = original
                setTextColor(0xFF9AA0A6.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextIsSelectable(true)
                setPadding(0, dp(6), 0, 0)
                gravity = Gravity.START
            })
        }
        card.addView(col)
        feed.addView(card, 0)
        while (feed.childCount > 40) feed.removeViewAt(feed.childCount - 1)
        scroll.post { scroll.smoothScrollTo(0, 0) }
        findViewById<View>(R.id.emptyHint)?.visibility = View.GONE
    }

    override fun onDestroy() {
        selBubble.hide()
        autoJob?.cancel()
        watchJob?.cancel()
        if (isFinishing) stopService(Intent(this, CaptureService::class.java))
        super.onDestroy()
    }
}
