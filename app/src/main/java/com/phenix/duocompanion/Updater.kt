package com.phenix.duocompanion

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Checks the GitHub repo's latest release and installs newer builds. */
object Updater {

    data class Release(val version: Int, val apkUrl: String, val notes: String)

    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    fun installedVersion(a: Activity): Long =
        a.packageManager.getPackageInfo(a.packageName, 0).longVersionCode

    suspend fun latest(repo: String): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) throw IOException("No releases found for $repo yet (the repo must be public)")
            if (!r.isSuccessful) throw IOException("GitHub error ${r.code}")
            val j = JSONObject(r.body?.string().orEmpty())
            val v = j.optString("tag_name").filter { it.isDigit() }.toIntOrNull() ?: return@withContext null
            val assets = j.optJSONArray("assets") ?: return@withContext null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    return@withContext Release(v, a.optString("browser_download_url"), j.optString("body"))
                }
            }
            null
        }
    }

    private suspend fun download(a: Activity, rel: Release): File = withContext(Dispatchers.IO) {
        val dir = File(a.cacheDir, "updates").apply { mkdirs() }
        val f = File(dir, "update.apk")
        http.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Download failed (${r.code})")
            r.body!!.byteStream().use { input -> f.outputStream().use { input.copyTo(it) } }
        }
        f
    }

    private fun install(a: Activity, f: File) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(a, "Allow Duo Companion to install apps, then tap Update again", Toast.LENGTH_LONG).show()
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", f)
        a.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /**
     * manual = true: always check and report "up to date" or errors.
     * manual = false: quiet check, at most every 6 hours.
     */
    fun check(a: AppCompatActivity, prefs: Prefs, manual: Boolean) {
        if (!manual && (!prefs.autoUpdate || System.currentTimeMillis() - prefs.lastUpdateCheck < CHECK_EVERY_MS)) return
        a.lifecycleScope.launch {
            try {
                if (manual) Toast.makeText(a, "Checking for updates…", Toast.LENGTH_SHORT).show()
                val rel = latest(prefs.updateRepo)
                prefs.lastUpdateCheck = System.currentTimeMillis()
                if (rel == null || rel.version <= installedVersion(a)) {
                    if (manual) Toast.makeText(a, "You're on the latest version", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                if (a.isFinishing) return@launch
                MaterialAlertDialogBuilder(a)
                    .setTitle("Update available (0.${rel.version})")
                    .setMessage(rel.notes.take(600).ifBlank { "A new build of Duo Companion is ready." })
                    .setPositiveButton("Update") { _, _ ->
                        a.lifecycleScope.launch {
                            try {
                                Toast.makeText(a, "Downloading update…", Toast.LENGTH_SHORT).show()
                                install(a, download(a, rel))
                            } catch (e: Exception) {
                                Toast.makeText(a, "Update failed: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    .setNegativeButton("Later", null)
                    .show()
            } catch (e: Exception) {
                if (manual) Toast.makeText(a, "Update check failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
