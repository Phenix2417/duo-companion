package com.phenix.duocompanion

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("duo", Context.MODE_PRIVATE)

    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()

    var apiKey: String
        get() = str("apiKey", "")
        set(v) = put("apiKey", v.trim())

    var translateModel: String
        get() = str("translateModel", "claude-haiku-5-5")
        set(v) = put("translateModel", v.trim().ifEmpty { "claude-haiku-5-5" })

    var guideModel: String
        get() = str("guideModel", "claude-sonnet-5-5")
        set(v) = put("guideModel", v.trim().ifEmpty { "claude-sonnet-5-5" })

    var targetLang: String
        get() = str("targetLang", LANGUAGES[0])
        set(v) = put("targetLang", v)

    /** 0 = picture (game screen with translated text painted in), 1 = text cards only */
    var displayMode: Int
        get() = sp.getInt("displayMode", 0)
        set(v) = sp.edit().putInt("displayMode", v).apply()

    /** Show only the part of the screen around the text, as big as it fits. */
    var zoomToText: Boolean
        get() = sp.getBoolean("zoomToText", true)
        set(v) = sp.edit().putBoolean("zoomToText", v).apply()

    /** The translated picture fills the whole bottom screen (controls hidden). */
    var picFullscreen: Boolean
        get() = sp.getBoolean("picFullscreen", false)
        set(v) = sp.edit().putBoolean("picFullscreen", v).apply()

    /** Language for Game info and Ask answers (translations use targetLang). */
    var guideLang: String
        get() = str("guideLang", "English")
        set(v) = put("guideLang", v)

    /** 0 = whole screen, 1 = bottom half, 2 = bottom third */
    var cropMode: Int
        get() = sp.getInt("cropMode", 0)
        set(v) = sp.edit().putInt("cropMode", v).apply()

    /** Minimum seconds between automatic translations. */
    var autoIntervalSec: Int
        get() = sp.getInt("autoInterval", 4)
        set(v) = sp.edit().putInt("autoInterval", v.coerceIn(1, 120)).apply()

    var emulatorPackage: String
        get() = str("emuPkg", "")
        set(v) = put("emuPkg", v)

    var emulatorLabel: String
        get() = str("emuLabel", "")
        set(v) = put("emuLabel", v)

    var gameName: String
        get() = str("game", "")
        set(v) = put("game", v)

    var updateRepo: String
        get() = str("updateRepo", "Phenix2417/duo-companion")
        set(v) = put("updateRepo", v.trim().removePrefix("https://github.com/").trim('/').ifEmpty { "Phenix2417/duo-companion" })

    var autoUpdate: Boolean
        get() = sp.getBoolean("autoUpdate", true)
        set(v) = sp.edit().putBoolean("autoUpdate", v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0L)
        set(v) = sp.edit().putLong("lastUpdateCheck", v).apply()

    var autoDetectGame: Boolean
        get() = sp.getBoolean("autoDetectGame", true)
        set(v) = sp.edit().putBoolean("autoDetectGame", v).apply()

    /** true when the title was filled in automatically, not typed by the user */
    var gameAuto: Boolean
        get() = sp.getBoolean("gameAuto", true)
        set(v) = sp.edit().putBoolean("gameAuto", v).apply()

    companion object {
        val LANGUAGES = listOf("简体中文 (Simplified Chinese)", "繁體中文 (Traditional Chinese)", "English", "日本語 (Japanese)")
        val DISPLAY_MODES = listOf("Picture: copy of the game screen with the text replaced", "Text only")
        val CROP_MODES = listOf("Whole top screen", "Bottom half (dialog boxes)", "Bottom third")
    }
}
