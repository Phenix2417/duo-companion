package com.phenix.duocompanion

import android.app.ActivityOptions
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Setup screen: API key, options, emulator choice, and the launcher for both screens. */
class MainActivity : AppCompatActivity() {

    companion object { const val EXTRA_SETTINGS_ONLY = "settingsOnly" }

    private lateinit var prefs: Prefs
    private lateinit var apiKey: EditText
    private lateinit var lang: Spinner
    private lateinit var guideLang: Spinner
    private lateinit var crop: Spinner
    private lateinit var display: Spinner
    private lateinit var interval: EditText
    private lateinit var tModel: EditText
    private lateinit var gModel: EditText
    private lateinit var emuLabel: TextView
    private lateinit var displaysInfo: TextView
    private lateinit var autoDetect: android.widget.CheckBox
    private lateinit var autoUpdate: android.widget.CheckBox
    private lateinit var updateRepo: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        apiKey = findViewById(R.id.apiKey)
        lang = findViewById(R.id.lang)
        guideLang = findViewById(R.id.guideLang)
        crop = findViewById(R.id.crop)
        display = findViewById(R.id.display)
        display.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Prefs.DISPLAY_MODES)
        display.setSelection(prefs.displayMode.coerceIn(0, Prefs.DISPLAY_MODES.size - 1))
        interval = findViewById(R.id.interval)
        tModel = findViewById(R.id.translateModel)
        gModel = findViewById(R.id.guideModel)
        emuLabel = findViewById(R.id.emuLabel)
        displaysInfo = findViewById(R.id.displaysInfo)
        autoDetect = findViewById(R.id.autoDetect)
        autoDetect.isChecked = prefs.autoDetectGame
        autoUpdate = findViewById(R.id.autoUpdate)
        autoUpdate.isChecked = prefs.autoUpdate
        updateRepo = findViewById(R.id.updateRepo)
        updateRepo.setText(prefs.updateRepo)
        val version = packageManager.getPackageInfo(packageName, 0)
        findViewById<TextView>(R.id.versionInfo).text = "Version ${version.versionName} (build ${version.longVersionCode})"
        findViewById<Button>(R.id.btnUpdate).setOnClickListener { save(); Updater.check(this, prefs, manual = true) }

        lang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Prefs.LANGUAGES)
        crop.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Prefs.CROP_MODES)

        apiKey.setText(prefs.apiKey)
        lang.setSelection(Prefs.LANGUAGES.indexOf(prefs.targetLang).coerceAtLeast(0))
        guideLang.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Prefs.LANGUAGES)
        guideLang.setSelection(Prefs.LANGUAGES.indexOf(prefs.guideLang).coerceAtLeast(0))
        crop.setSelection(prefs.cropMode.coerceIn(0, Prefs.CROP_MODES.size - 1))
        interval.setText(prefs.autoIntervalSec.toString())
        tModel.setText(prefs.translateModel)
        gModel.setText(prefs.guideModel)
        refreshEmulator()
        showDisplays()

        findViewById<Button>(R.id.btnPickEmu).setOnClickListener { pickEmulator() }
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            save()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            if (intent.getBooleanExtra(EXTRA_SETTINGS_ONLY, false)) finish()
        }
        val start = findViewById<Button>(R.id.btnStart)
        if (intent.getBooleanExtra(EXTRA_SETTINGS_ONLY, false)) start.visibility = View.GONE
        start.setOnClickListener { save(); startDuo() }
        Updater.check(this, prefs, manual = false)
    }

    private fun save() {
        prefs.apiKey = apiKey.text.toString()
        prefs.targetLang = Prefs.LANGUAGES[lang.selectedItemPosition.coerceAtLeast(0)]
        prefs.guideLang = Prefs.LANGUAGES[guideLang.selectedItemPosition.coerceAtLeast(0)]
        prefs.cropMode = crop.selectedItemPosition.coerceAtLeast(0)
        prefs.displayMode = display.selectedItemPosition.coerceAtLeast(0)
        prefs.autoIntervalSec = interval.text.toString().toIntOrNull() ?: 4
        prefs.translateModel = tModel.text.toString()
        prefs.guideModel = gModel.text.toString()
        prefs.autoDetectGame = autoDetect.isChecked
        prefs.autoUpdate = autoUpdate.isChecked
        prefs.updateRepo = updateRepo.text.toString()
    }

    private fun refreshEmulator() {
        emuLabel.text = if (prefs.emulatorPackage.isBlank()) "None (open it yourself)"
        else "${prefs.emulatorLabel}  (${prefs.emulatorPackage})"
    }

    private fun showDisplays() {
        val dm = getSystemService(DisplayManager::class.java)
        displaysInfo.text = dm.displays.joinToString("\n") { d ->
            val role = if (d.displayId == Display.DEFAULT_DISPLAY) "game (captured)" else "companion"
            "#${d.displayId} ${d.name} ${d.mode.physicalWidth}×${d.mode.physicalHeight} → $role"
        }
    }

    private fun pickEmulator() {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        MaterialAlertDialogBuilder(this)
            .setTitle("Choose the emulator for the top screen")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                prefs.emulatorPackage = apps[i].second
                prefs.emulatorLabel = apps[i].first
                refreshEmulator()
            }
            .setNeutralButton("None") { _, _ ->
                prefs.emulatorPackage = ""
                prefs.emulatorLabel = ""
                refreshEmulator()
            }
            .show()
    }

    private fun startDuo() {
        if (prefs.apiKey.isBlank()) {
            Toast.makeText(this, "Add your API key first", Toast.LENGTH_LONG).show()
            return
        }
        // A title that was auto-detected belongs to the last session; start fresh.
        if (prefs.gameAuto) prefs.gameName = ""

        val dm = getSystemService(DisplayManager::class.java)
        val secondary = dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }

        // Emulator on the main (top) display.
        val pkg = prefs.emulatorPackage
        if (pkg.isNotBlank()) {
            packageManager.getLaunchIntentForPackage(pkg)?.let { li ->
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val opts = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
                runCatching { startActivity(li, opts.toBundle()) }
                    .onFailure { Toast.makeText(this, "Couldn't open the emulator: ${it.message}", Toast.LENGTH_LONG).show() }
            }
        }

        // Companion on the second (bottom) display.
        val ci = Intent(this, CompanionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (secondary != null) {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(secondary.displayId)
            runCatching { startActivity(ci, opts.toBundle()) }.onFailure { startActivity(ci) }
        } else {
            Toast.makeText(this, "Only one screen found — running on this screen", Toast.LENGTH_LONG).show()
            startActivity(ci)
        }
        finish()
    }
}
