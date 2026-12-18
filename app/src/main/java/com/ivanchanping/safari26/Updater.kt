package com.ivanchanping.safari26

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Updater.kt — "Check for Updates" (user 2026-12-17: "automatically check for new updates from GitHub on every new open
 * with a pop-up if there was one offering to download the new one").
 *  - When the app comes to the front (MainActivity.onStart, at most once per 30 min) it asks GitHub for the newest release
 *    of IvanChanPing/safari26 (api.github.com .../releases/latest, no key; 60 requests/hour per IP is plenty).
 *  - Each CI build knows its own number (BuildConfig.BUILD_NUMBER = GITHUB_RUN_NUMBER, the N in the release tag
 *    "build-N-sha"). A higher N -> the app's glass alert: "Safari26 build N is available", the release notes, "Update".
 *  - Update downloads the matching APK (normal or -test, arm64 or -x86_64, same fixed signing key) to cache/updates and
 *    hands it to Android's installer (ACTION_VIEW + FileProvider). If "Install unknown apps" is off for Safari26, Android's
 *    setting opens first and the install continues when the user comes back. The file is deleted on the next open once
 *    that build (or a newer one) is running (updateApkCleanup in onOpen).
 *  - Local builds (BUILD_NUMBER 0) never check. Off switch: Settings > General > Check for Updates.
 * Diag lines "update ..." (test APK only). Status: compile target for CI; phone UNVERIFIED.
 */
object Updater {
    private const val API = "https://api.github.com/repos/IvanChanPing/safari26/releases/latest"
    private var lastCheck = 0L
    private var pending: File? = null

    /** Called on every open (MainActivity.onStart). */
    fun onOpen(a: MainActivity, ui: Ui) {
        // back from Android's "Install unknown apps" page with permission now granted -> continue the waiting install
        pending?.let { f -> if (a.packageManager.canRequestPackageInstalls()) { pending = null; install(a, ui, f) } }
        // updateApkCleanup (user 2026-12-18 "delete the update APK after install"): a downloaded update whose build number is
        // this build's or older is installed, so delete it (and the old fixed-name file); a newer one (install cancelled) stays
        if (pending == null) thread(name = "update-clean", isDaemon = true) {
            File(a.cacheDir, "updates").listFiles()?.forEach { f ->
                val n = Regex("^safari26-update-(\\d+)\\.apk$").find(f.name)?.groupValues?.get(1)?.toIntOrNull()
                if (n == null || n <= BuildConfig.BUILD_NUMBER) Diag.log("update: removed ${f.name} ok=${f.delete()}")
            }
        }
        if (BuildConfig.BUILD_NUMBER <= 0) return
        val prefs = a.getSharedPreferences("safari26", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("set:updateCheck", true)) return
        val now = SystemClock.elapsedRealtime()
        if (lastCheck != 0L && now - lastCheck < 30 * 60_000L) return
        lastCheck = now
        thread(name = "update-check", isDaemon = true) {
            try {
                val c = URL(API).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json"); c.setRequestProperty("User-Agent", "Safari26")
                if (c.responseCode != 200) { Diag.log("update check http ${c.responseCode}"); return@thread }
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val tag = j.optString("tag_name")
                val n = Regex("^build-(\\d+)-").find(tag)?.groupValues?.get(1)?.toIntOrNull()
                Diag.log("update check latest=$tag mine=${BuildConfig.BUILD_NUMBER}")
                if (n == null || n <= BuildConfig.BUILD_NUMBER) return@thread
                val x86 = Build.SUPPORTED_ABIS.firstOrNull() == "x86_64"
                val want = (if (BuildConfig.DIAG_HOST.isBlank()) "safari26" else "safari26-test") + (if (x86) "-x86_64" else "") + ".apk"
                val assets = j.optJSONArray("assets")
                var url: String? = null; var size = 0L
                for (i in 0 until (assets?.length() ?: 0)) {
                    val o = assets!!.getJSONObject(i)
                    if (o.optString("name") == want) { url = o.optString("browser_download_url"); size = o.optLong("size") }
                }
                val dl = url ?: run { Diag.log("update: release $tag has no $want"); return@thread }
                val notes = j.optString("body").trim().let { if (it.length > 600) it.take(600).trimEnd() + "…" else it }
                a.runOnUiThread {
                    ui.confirm = ConfirmSpec("Safari26 build $n is available",
                        (notes.ifBlank { "A new version of Safari26 is ready." }) + "\n\nDownload: ${size / 1_000_000} MB", "Update") {
                        download(a, ui, dl, n)
                    }
                }
            } catch (e: Exception) { Diag.log("update check failed ${e.javaClass.simpleName}") }
        }
    }

    private fun download(a: MainActivity, ui: Ui, url: String, n: Int) {
        ui.toast = "Downloading Safari26 build $n…"
        thread(name = "update-download", isDaemon = true) {
            try {
                val dir = File(a.cacheDir, "updates").apply { mkdirs() }
                val f = File(dir, "safari26-update-$n.apk")   // build number in the name: onOpen deletes it once installed
                val c = URL(url).openConnection() as HttpURLConnection   // GitHub redirects https -> https (followed)
                c.connectTimeout = 15000; c.readTimeout = 30000; c.setRequestProperty("User-Agent", "Safari26")
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                Diag.log("update downloaded build $n ${f.length()} bytes")
                a.runOnUiThread { install(a, ui, f) }
            } catch (e: Exception) {
                Diag.log("update download failed ${e.javaClass.simpleName}")
                a.runOnUiThread { ui.toast = "The update couldn't be downloaded" }
            }
        }
    }

    private fun install(a: MainActivity, ui: Ui, f: File) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            // Android asks once per app: Settings > Install unknown apps > Safari26; we continue in onOpen when back
            pending = f
            ui.toast = "Allow Safari26 to install the update"
            Diag.log("update: asking for install permission")
            a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(a, a.packageName + ".fileprovider", f)
        Diag.log("update: opening installer")
        a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
