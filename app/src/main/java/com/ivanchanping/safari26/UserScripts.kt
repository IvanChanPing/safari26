package com.ivanchanping.safari26

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import java.io.File

/** One installed user script (Greasemonkey / Tampermonkey format, "// ==UserScript==" header). */
data class UserScript(val id: String, val name: String, val description: String, val version: String, val code: String,
                      val matches: List<String>, val includes: List<String>, val excludes: List<String>,
                      val excludeMatches: List<String>, val runAt: String, val noframes: Boolean, val source: String,
                      val enabled: Boolean)

/**
 * UserScripts.kt — Safari26's own user script engine for Settings > User Scripts (user 2026-12-09: the page should look
 * like AdGuard's "Userscripts" screen; replaces the earlier Violentmonkey add-on).
 *  - Scripts are kept in filesDir/userscripts.json and listed on the User Scripts page with a switch each.
 *  - Add: from a web address (fetched here), a local file (Browse = system file picker) or by tapping a .user.js link
 *    in a page (Browser.onLoadRequest -> fetchAndOffer -> "Add “name”?" confirm).
 *  - Running: built-in extension assets/extensions/userscripts/ gets the enabled list over native port "safari26US"
 *    (only while the master switch "set:userScripts" is on) and registers one content script per user script.
 *  - Supported helpers: unsafeWindow, GM_info, GM_addStyle, GM_getValue / GM_setValue / GM_deleteValue / GM_listValues and GM.*.
 *    The built-in AdGuard engine resolves its pinned Preact @require locally; arbitrary @require, GM_xmlhttpRequest,
 *    @resource and regex @include rules are not supported.
 * Diag lines "userscripts ...". Status: compile-checked; phone UNVERIFIED.
 */
object UserScripts {
    val list = mutableStateListOf<UserScript>()
    val master = mutableStateOf(false)
    val status = mutableStateOf("Starting…")
    private var adguard = false
    private var port: WebExtension.Port? = null
    private lateinit var file: File
    private lateinit var appCtx: Context
    private lateinit var runtime: GeckoRuntime
    private val main = Handler(Looper.getMainLooper())

    fun install(runtime: GeckoRuntime, ctx: Context) {
        this.runtime = runtime
        appCtx = ctx.applicationContext
        file = File(appCtx.filesDir, "userscripts.json")
        master.value = appCtx.getSharedPreferences("safari26", Context.MODE_PRIVATE).getBoolean("set:userScripts", false)
        load()
        val c = runtime.webExtensionController
        c.ensureBuiltIn("resource://android/assets/extensions/userscripts/", "userscripts@safari26").accept({ e ->
            if (e == null) { Diag.log("userscripts: null extension"); return@accept }
            c.setAllowedInPrivateBrowsing(e, true).accept({ allowed ->
            (allowed ?: e).setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onConnect(p: WebExtension.Port) {
                    port = p
                    p.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, p: WebExtension.Port) {
                            val m = message as? JSONObject
                            if (m?.has("error") == true) status.value = "Error: ${m.optString("error")}"
                            else if (m?.has("ready") == true) status.value = "Ready (reload open pages)"
                            Diag.log("userscripts bg: $message")
                        }
                        override fun onDisconnect(p: WebExtension.Port) { if (port === p) { port = null; status.value = "Disconnected" } }
                    })
                    push()
                }
            }, "safari26US")
            }, { err -> status.value = "Private permission error"; Diag.log("userscripts private allow: $err") })
        }, { err -> status.value = "Install error"; Diag.log("userscripts install failed: $err") })
    }

    /** Purpose: select the bundled AdGuard script without modifying the user's installed script list.
     * Invocation: Browser.applyEngineSettings, including startup before install initializes appCtx.
     * Contract: push only a boolean; the extension loads local assets. Master switch controls user scripts only.
     * Verification: desktop registration tests and lab injection; Android compilation delegated by the task spec. */
    fun configure(policy: FingerprintPolicy.Resolved) { adguard = policy.engine == FingerprintPolicy.Engine.ADGUARD; push() }

    fun setMaster(on: Boolean) {
        master.value = on
        appCtx.getSharedPreferences("safari26", Context.MODE_PRIVATE).edit().putBoolean("set:userScripts", on).apply()
        push()
    }

    fun setEnabled(id: String, on: Boolean) {
        val i = list.indexOfFirst { it.id == id }; if (i < 0) return
        list[i] = list[i].copy(enabled = on); save(); push()
    }

    fun remove(id: String) { list.removeAll { it.id == id }; save(); push() }

    /** Parse a script's metadata block; null when it has no "// ==UserScript==" header or no @name. */
    fun parse(code: String, source: String): UserScript? {
        val block = Regex("""//\s*==UserScript==([\s\S]*?)//\s*==/UserScript==""").find(code)?.groupValues?.get(1) ?: return null
        val meta = Regex("""//\s*@([\w:-]+)[ \t]*(.*)""").findAll(block).map { it.groupValues[1] to it.groupValues[2].trim() }.toList()
        fun all(k: String) = meta.filter { it.first == k }.map { it.second }.filter { it.isNotEmpty() }
        val name = all("name").firstOrNull() ?: return null
        val ns = all("namespace").firstOrNull() ?: ""
        return UserScript(id = Integer.toHexString((ns + "\n" + name).hashCode()), name = name,
            description = all("description").firstOrNull() ?: "", version = all("version").firstOrNull() ?: "", code = code,
            matches = all("match"), includes = all("include"), excludes = all("exclude"), excludeMatches = all("exclude-match"),
            runAt = all("run-at").firstOrNull() ?: "document-end", noframes = meta.any { it.first == "noframes" },
            source = source, enabled = true)
    }

    /** Add or replace (same @namespace + @name = update). Returns the message for a toast. */
    fun add(s: UserScript): String {
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0) list[i] = s.copy(enabled = list[i].enabled) else list.add(s)
        save(); push(); Diag.log("userscripts add ${s.name} from ${s.source.take(80)}")
        return if (i >= 0) "Updated “${s.name}”" else "Added “${s.name}”"
    }

    /** Purpose: fetch scripts through the browser's proxy/DNS stack instead of bypassing it with Java networking.
     * Invocation: User Scripts > Add, or a .user.js link. Contract: use the installed runtime, private fetch flag for
     * private links, read/close bodies off-main, and deliver errors on main; local-file paths stay unchanged.
     * Verification: GeckoView 162 AAR signatures and syntax checks; Tor traffic needs the CI-built app. */
    fun load(address: String, private: Boolean = false, done: (code: String?, error: String?) -> Unit) {
        Thread {
            val r = runCatching {
                when {
                    address.startsWith("http://") || address.startsWith("https://") -> {
                        val response = org.mozilla.geckoview.GeckoWebExecutor(runtime)
                            .fetch(org.mozilla.geckoview.WebRequest.Builder(address).build(),
                                if (private) org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_PRIVATE
                                else org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_NONE).poll(15000)
                            ?: throw java.io.IOException("User script request timed out")
                        if (response.statusCode !in 200..299) {
                            response.body?.close()
                            throw java.io.IOException("User script HTTP ${response.statusCode}")
                        }
                        val body = response.body ?: throw java.io.IOException("Empty user script response")
                        body.bufferedReader().use { it.readText() }
                    }
                    address.startsWith("content://") -> appCtx.contentResolver.openInputStream(Uri.parse(address))!!.bufferedReader().readText()
                    else -> File(address.removePrefix("file://")).readText()
                }
            }
            main.post { r.fold({ done(it, null) }, { done(null, it.message ?: it.toString()) }) }
        }.start()
    }

    /** A .user.js link was opened in a page: fetch it and hand the parsed script to [offer] (confirm dialog). */
    fun fetchAndOffer(url: String, offer: (UserScript) -> Unit, toast: (String) -> Unit, private: Boolean = false) = load(url, private) { code, err ->
        val s = code?.let { parse(it, url) }
        if (s == null) toast(if (err != null) "Could not load the user script" else "That file is not a user script") else offer(s)
    }

    private fun push() {
        val p = port ?: return
        val arr = JSONArray()
        if (master.value) list.filter { it.enabled }.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("version", s.version).put("code", s.code)
                .put("matches", JSONArray(s.matches)).put("includes", JSONArray(s.includes)).put("excludes", JSONArray(s.excludes))
                .put("excludeMatches", JSONArray(s.excludeMatches)).put("runAt", s.runAt).put("noframes", s.noframes))
        }
        status.value = "Applying…"
        p.postMessage(JSONObject().put("scripts", arr).put("adguard", adguard))
        Diag.log("userscripts push ${arr.length()} master=${master.value}")
    }

    private fun save() {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("description", s.description).put("version", s.version)
                .put("code", s.code).put("source", s.source).put("enabled", s.enabled))
        }
        runCatching { file.writeText(arr.toString()) }.onFailure { Diag.log("userscripts save: $it") }
    }

    private fun load() {
        list.clear()
        runCatching {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                parse(o.getString("code"), o.optString("source"))?.let { list.add(it.copy(enabled = o.optBoolean("enabled", true))) }
            }
        }.onFailure { Diag.log("userscripts load: $it") }
    }
}
