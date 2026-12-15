package com.phenix.duocompanion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Every map of a game with its missions, kept on the device per game, and which ones are done. */
class Missions(ctx: Context) {
    data class GameMap(val name: String, val missions: List<String>)

    private val dir = File(ctx.filesDir, "missions").apply { mkdirs() }
    private val sp = ctx.getSharedPreferences("missions", Context.MODE_PRIVATE)

    private fun slug(game: String) = game.lowercase().replace(Regex("[^a-z0-9\\u4e00-\\u9fff]+"), "-").trim('-').ifEmpty { "game" }

    fun load(game: String): List<GameMap>? {
        val f = File(dir, slug(game) + ".json")
        if (!f.exists()) return null
        return runCatching { parse(JSONObject(f.readText())) }.getOrNull()
    }

    fun save(game: String, maps: List<GameMap>) {
        val arr = JSONArray()
        maps.forEach { m -> arr.put(JSONObject().put("name", m.name).put("missions", JSONArray(m.missions))) }
        File(dir, slug(game) + ".json").writeText(JSONObject().put("maps", arr).toString())
    }

    private fun key(map: String, mission: String) = "$map|$mission"

    fun done(game: String): MutableSet<String> = sp.getStringSet("done:" + slug(game), emptySet())!!.toMutableSet()

    fun isDone(game: String, map: String, mission: String) = key(map, mission) in done(game)

    fun setDone(game: String, map: String, mission: String, on: Boolean) {
        val d = done(game)
        if (on) d.add(key(map, mission)) else d.remove(key(map, mission))
        sp.edit().putStringSet("done:" + slug(game), d).apply()
    }

    var lastMap: String
        get() = sp.getString("lastMap", "") ?: ""
        set(v) = sp.edit().putString("lastMap", v).apply()

    companion object {
        fun parse(j: JSONObject): List<GameMap> {
            val arr = j.optJSONArray("maps") ?: return emptyList()
            return List(arr.length()) { i ->
                val m = arr.getJSONObject(i)
                val ms = m.optJSONArray("missions") ?: JSONArray()
                GameMap(m.optString("name"), List(ms.length()) { k -> ms.optString(k) }.filter { it.isNotBlank() })
            }.filter { it.name.isNotBlank() }
        }
    }
}
