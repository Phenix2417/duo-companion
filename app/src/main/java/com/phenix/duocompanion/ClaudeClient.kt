package com.phenix.duocompanion

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class ClaudeClient(private val prefs: Prefs) {

    data class Translation(
        val hasText: Boolean,
        val speaker: String,
        val original: String,
        val translation: String,
        val game: String,
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private fun lang() = prefs.targetLang

    private fun imageBlock(b: Bitmap): JSONObject {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val data = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return JSONObject()
            .put("type", "image")
            .put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", data))
    }

    private fun textBlock(t: String) = JSONObject().put("type", "text").put("text", t)

    private fun post(body: JSONObject): JSONObject {
        if (prefs.apiKey.isBlank()) throw IOException("Add your Anthropic API key in Settings")
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", prefs.apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }
                    .getOrDefault(txt.take(300))
                throw IOException("API ${r.code}: $msg")
            }
            return JSONObject(txt)
        }
    }

    private fun textOf(resp: JSONObject): String {
        val c = resp.optJSONArray("content") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until c.length()) {
            val b = c.getJSONObject(i)
            if (b.optString("type") == "text") sb.append(b.optString("text"))
        }
        return sb.toString().trim()
    }

    suspend fun translate(frame: Bitmap, game: String, recent: List<String>): Translation =
        withContext(Dispatchers.IO) {
            val system = """
                You read screenshots of video games running in an emulator on a handheld.
                Find the text the player needs to read: dialog boxes, subtitles, story text, menus, item or quest descriptions.
                Ignore HUD numbers, scores and button prompts unless they matter.
                Translate it naturally into ${lang()}. If the game has an official localization in that language, use its names for characters, places and items.
                Keep names consistent with the recent lines you are given.
                Reply with JSON only, no other text:
                {"has_text": true/false, "speaker": "speaker name or empty", "original": "the text exactly as on screen", "translation": "your translation", "game": "best guess of the game's title, or empty"}
            """.trimIndent()
            val ctx = buildString {
                if (game.isNotBlank()) append("Game: ").append(game).append('\n')
                if (recent.isNotEmpty()) {
                    append("Recent lines:\n")
                    recent.forEach { append("- ").append(it).append('\n') }
                }
                append("Translate the text in this screenshot into ${lang()}. JSON only.")
            }
            val body = JSONObject()
                .put("model", prefs.translateModel)
                .put("max_tokens", 1200)
                .put("system", system)
                .put("messages", JSONArray().put(
                    JSONObject().put("role", "user").put("content", JSONArray().put(imageBlock(frame)).put(textBlock(ctx)))
                ))
            val out = textOf(post(body))
            val s = out.indexOf('{')
            val e = out.lastIndexOf('}')
            if (s < 0 || e <= s) return@withContext Translation(out.isNotBlank(), "", "", out, "")
            val j = runCatching { JSONObject(out.substring(s, e + 1)) }.getOrNull()
                ?: return@withContext Translation(true, "", "", out, "")
            Translation(
                j.optBoolean("has_text", true),
                j.optString("speaker"),
                j.optString("original"),
                j.optString("translation"),
                j.optString("game"),
            )
        }

    /** Translates OCR'd text blocks; returns one translation per block, same order. */
    suspend fun translateBlocks(frame: Bitmap, blocks: List<String>, game: String, recent: List<String>): List<String> =
        withContext(Dispatchers.IO) {
            val system = """
                You translate the text of a video game screen so it can be painted over the original text.
                You get the screenshot and a numbered list of text blocks found by OCR. OCR can make mistakes: use the screenshot to read them correctly.
                Translate each block naturally into ${lang()}. Keep each translation about as compact as the original so it fits in the same space.
                If the game has an official localization in that language, use its names. Keep names consistent with the recent lines.
                Leave a block unchanged if it should not be translated (logos, names of buttons like A/B, stats).
                Reply with JSON only: {"t": ["translation of block 1", "translation of block 2", ...]} with exactly one entry per block, in order.
            """.trimIndent()
            val list = buildString {
                if (game.isNotBlank()) append("Game: ").append(game).append('\n')
                if (recent.isNotEmpty()) {
                    append("Recent lines:\n"); recent.forEach { append("- ").append(it).append('\n') }
                }
                append("Blocks:\n")
                blocks.forEachIndexed { i, b -> append(i + 1).append(". ").append(b).append('\n') }
                append("JSON only.")
            }
            val body = JSONObject()
                .put("model", prefs.translateModel)
                .put("max_tokens", 2000)
                .put("system", system)
                .put("messages", JSONArray().put(
                    JSONObject().put("role", "user").put("content", JSONArray().put(imageBlock(frame)).put(textBlock(list)))
                ))
            val out = textOf(post(body))
            val s = out.indexOf('{'); val e = out.lastIndexOf('}')
            val arr = (if (s >= 0 && e > s) runCatching { JSONObject(out.substring(s, e + 1)).getJSONArray("t") }.getOrNull() else null)
                ?: throw IOException("Unexpected reply from the model")
            List(blocks.size) { i -> if (i < arr.length()) arr.optString(i, blocks[i]) else blocks[i] }
        }

    /** Every map / area of the game and the missions in each, from walkthroughs and wikis (web search). */
    suspend fun listMissions(game: String): List<Missions.GameMap> = withContext(Dispatchers.IO) {
        val system = """
            You build mission checklists for video games.
            Use web search on walkthroughs and wikis for the game you are given.
            List every map, area, region, level or chapter where missions happen, in the order the player reaches them,
            and under each one every mission there: main story missions, side quests, sub-quests and optional tasks.
            Write main missions first, then side ones marked with " (side)" at the end of the name.
            Use the names as they appear in the English version of the game. Names only, no descriptions.
            Reply with JSON only, nothing before or after it:
            {"maps": [{"name": "map name", "missions": ["mission", "mission"]}]}
        """.trimIndent()
        val tools = JSONArray().put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 6))
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", "Game: $game\nAll maps and all their missions. JSON only."))
        val text = StringBuilder()
        for (round in 0 until 4) {
            val body = JSONObject()
                .put("model", prefs.guideModel)
                .put("max_tokens", 12000)
                .put("system", system)
                .put("tools", tools)
                .put("messages", messages)
            val resp = post(body)
            text.append(textOf(resp))
            if (resp.optString("stop_reason") != "pause_turn") break
            // Long searches can pause; send the partial turn back so it continues.
            messages.put(JSONObject().put("role", "assistant").put("content", resp.getJSONArray("content")))
        }
        val out = text.toString()
        val s = out.indexOf("{\"maps\"").let { if (it >= 0) it else out.indexOf('{') }
        val e = out.lastIndexOf('}')
        if (s < 0 || e <= s) throw IOException("Couldn't find a mission list for this game")
        val maps = runCatching { Missions.parse(JSONObject(out.substring(s, e + 1))) }.getOrNull()
        if (maps.isNullOrEmpty()) throw IOException("Couldn't find a mission list for this game")
        maps
    }

    /** Which of these maps is on screen right now ("" when it can't tell). */
    suspend fun whereAmI(frame: Bitmap, game: String, maps: List<String>): String = withContext(Dispatchers.IO) {
        val system = """
            You look at a screenshot of a video game and say which map or area the player is in.
            Choose only from the list you are given. Use place names on screen, the map screen, the scenery and other visual cues.
            Reply with JSON only: {"map": "exact name from the list, or empty if you can't tell"}
        """.trimIndent()
        val q = "Game: $game\nMaps:\n" + maps.joinToString("\n") { "- $it" } + "\nWhich map is this? JSON only."
        val body = JSONObject()
            .put("model", prefs.translateModel)
            .put("max_tokens", 100)
            .put("system", system)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", JSONArray().put(imageBlock(frame)).put(textBlock(q)))
            ))
        val out = textOf(post(body))
        val s = out.indexOf('{'); val e = out.lastIndexOf('}')
        val name = if (s >= 0 && e > s) runCatching { JSONObject(out.substring(s, e + 1)).optString("map") }.getOrDefault("") else ""
        maps.firstOrNull { it.equals(name.trim(), ignoreCase = true) } ?: ""
    }

    data class Lookup(val head: String, val phonetic: String, val zh: String, val en: String)

    /** A dictionary-style explanation of selected text (the selection bubble). */
    suspend fun lookup(selected: String, context: String, game: String): Lookup = withContext(Dispatchers.IO) {
        val system = """
            You are the dictionary in a game companion app. The player selected some text and wants to understand it.
            Explain it for a reader of ${lang()}, briefly, like a pocket dictionary.
            - One English word: its dictionary form, IPA, part of speech and meanings in ${lang()} (e.g. "n. 剑；刀"), and a short English definition.
            - An English phrase or sentence: a natural translation into ${lang()}, and a one-line English note on any idiom or game term (or empty).
            - Chinese text: pinyin, its meaning, and the English original or an English translation.
            Use the meaning that fits the context and the game.
            Reply with JSON only: {"head": "...", "phonetic": "IPA or pinyin, or empty", "zh": "...", "en": "..."}
        """.trimIndent()
        val q = buildString {
            if (game.isNotBlank()) append("Game: ").append(game).append('\n')
            if (context.isNotBlank() && context.trim() != selected.trim()) append("Context: ").append(context).append('\n')
            append("Selected: ").append(selected)
        }
        val body = JSONObject()
            .put("model", prefs.translateModel)
            .put("max_tokens", 500)
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", q)))
        val out = textOf(post(body))
        val s = out.indexOf('{'); val e = out.lastIndexOf('}')
        val j = if (s >= 0 && e > s) runCatching { JSONObject(out.substring(s, e + 1)) }.getOrNull() else null
        if (j == null) Lookup(selected, "", out, "")
        else Lookup(j.optString("head"), j.optString("phonetic"), j.optString("zh"), j.optString("en"))
    }

    data class Detected(val game: String, val confidence: String)

    suspend fun detectGame(frame: Bitmap): Detected = withContext(Dispatchers.IO) {
        val system = """
            You identify video games from emulator screenshots (title screens, gameplay, menus, maps).
            Use art style, characters, fonts, HUD and any visible text.
            Reply with JSON only: {"game": "official title with platform, or empty if you can't tell", "confidence": "high" | "medium" | "low"}
        """.trimIndent()
        val body = JSONObject()
            .put("model", prefs.translateModel)
            .put("max_tokens", 200)
            .put("system", system)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", JSONArray().put(imageBlock(frame)).put(textBlock("Which game is this? JSON only.")))
            ))
        val out = textOf(post(body))
        val s = out.indexOf('{'); val e = out.lastIndexOf('}')
        val j = if (s >= 0 && e > s) runCatching { JSONObject(out.substring(s, e + 1)) }.getOrNull() else null
        Detected(j?.optString("game").orEmpty(), j?.optString("confidence").orEmpty())
    }

    /** Game info / strategy, with web search so answers come from real guides. */
    suspend fun ask(question: String, game: String, frame: Bitmap?): String =
        withContext(Dispatchers.IO) {
            val system = """
                You are a video game guide shown on the second screen of a dual-screen handheld while the player is playing.
                Answer in ${prefs.guideLang}.
                Use web search to check walkthroughs, wikis and guides so the facts (locations, items, boss patterns, requirements) are right, and briefly name the sites you used.
                If a screenshot is attached, work out where the player is and tailor the advice to that spot.
                The screen is small: plain text only, no markdown symbols or tables, short paragraphs or numbered steps, about 250 words unless the player asks for more.
                Avoid spoilers beyond what the question needs.
            """.trimIndent()
            val content = JSONArray()
            if (frame != null) content.put(imageBlock(frame))
            val q = buildString {
                if (game.isNotBlank()) append("Game: ").append(game).append('\n')
                append(question)
            }
            content.put(textBlock(q))
            val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
            val tools = JSONArray().put(
                JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 5)
            )
            val answer = StringBuilder()
            repeat(4) {
                val body = JSONObject()
                    .put("model", prefs.guideModel)
                    .put("max_tokens", 2000)
                    .put("system", system)
                    .put("tools", tools)
                    .put("messages", messages)
                val resp = post(body)
                answer.append(textOf(resp))
                if (resp.optString("stop_reason") != "pause_turn") return@withContext answer.toString().trim()
                // Long searches can pause; send the partial turn back so it continues.
                messages.put(JSONObject().put("role", "assistant").put("content", resp.getJSONArray("content")))
                answer.clear()
            }
            answer.toString().trim().ifEmpty { "No answer — try asking again." }
        }
}
