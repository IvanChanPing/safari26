package com.ivanchanping.safari26

import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * FpNoiseExt.kt — owner of the Safari noise PREVIEW extension (assets/extensions/fpnoise/: WebKit canvas noise port +
 * Web Audio noise, page world only). Follows FingerprintPolicy (package A of the peer design SAFARI_FP_IMPLEMENTATION_DESIGN.md §4):
 *  UNINITIALIZED -> INSTALLING -> PRIVATE_PERMISSION_READY -> PORT_CONNECTED -> CONFIG_SENT(gen) -> READY(gen)
 *  disconnect -> NOT_READY (desired policy kept; reconnect re-sends it; an old acknowledgement can't make READY).
 * Port "safari26Fp" messages: app -> {"type":"configure","generation","mode","canvasOwner","relayOnly","schema":1};
 * relayOnly = Strongest's WebRTC relay-only choice, applied live by the add-on's privileged experiment API
 * (experiment/prefs.js); the add-on answers {"type":"relayOnly","requested","value"|"error"} (logged as "fpnoise bg:").
 * "libreWolf" (sent once Browser.applyEngineSettings has given it) = Settings > Extra Hardening (LibreWolf), applied live
 * by the same experiment API (prefs.js LIBREWOLF list); "tor" = Hide IP Address > Through Tor (prefs.js setTorProxy,
 * answer {"type":"tor","requested","mismatched","changed"|"error"}); "torHardening" = Strongest Protection's Tor Browser prefs
 * (prefs.js TOR_ADVANCED, 2026-12-10), sent with every configure, answer {"type":"torHardening","requested","count","mismatched",
 * "changed","restartNeeded"|"error"}; libreWolf answer {"type":"libreWolf","requested","count","mismatched","changed"|"error"}.
 * extension -> {"type":"ready","generation","capabilities","extensionVersion"} or {"type":"error","generation","stage","code"}.
 * "ready" only means the content scripts are registered; pages already open keep their old policy until they reload.
 * [status] is shown under Settings > ... > Noise Engine. Diag lines "fpnoise ...". Status: compile-checked; phone UNVERIFIED.
 */
object FpNoiseExt {
    enum class State { UNINITIALIZED, INSTALLING, PRIVATE_PERMISSION_READY, PORT_CONNECTED, CONFIG_SENT, READY, NOT_READY, ERROR }
    private const val ID = "fpnoise@safari26"
    private const val URL = "resource://android/assets/extensions/fpnoise/"
    private var port: WebExtension.Port? = null
    private var desired: FingerprintPolicy.Resolved? = null
    private var installedVersion: String? = null
    var state = State.UNINITIALIZED; private set
    /** Human-readable state for Settings ("Ready", "Starting…", "Error: …"). */
    val status = mutableStateOf("Starting…")
    var readyGeneration = -1; private set
    /** True while the add-on's native port is open, i.e. a configure (relay / LibreWolf / Tor proxy) can reach it now. */
    val connected: Boolean get() = port != null
    /** Called on every accepted "ready" (content scripts + per-visit profile observer are in place). Browser uses it to
     *  reload tabs that were restored at app start before the add-on was ready (user 2026-12-14: first page after start
     *  got no per-visit profile, phone Lab 13:51:40Z "applied":0). */
    var onReady: (() -> Unit)? = null

    fun install(runtime: GeckoRuntime, policy: FingerprintPolicy.Resolved) {
        desired = policy
        state = State.INSTALLING
        val c = runtime.webExtensionController
        c.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { fail("install", "null extension"); return@accept }
            // private-browsing permission must be finished BEFORE the delegate and the first configuration
            c.setAllowedInPrivateBrowsing(e, true).accept({ allowed ->
                state = State.PRIVATE_PERMISSION_READY
                installedVersion = (allowed ?: e).metaData.version
                (allowed ?: e).setMessageDelegate(delegate, "safari26Fp")
                Diag.log("fpnoise installed v${(allowed ?: e).metaData.version}, private allowed")
            }, { err -> fail("private-permission", "$err") })
        }, { err -> fail("install", "$err") })
    }

    private val delegate = object : WebExtension.MessageDelegate {
        override fun onConnect(p: WebExtension.Port) {
            port = p; state = State.PORT_CONNECTED
            p.setDelegate(object : WebExtension.PortDelegate {
                // Only the current connection may acknowledge or fail the current configuration.
                override fun onPortMessage(message: Any, p: WebExtension.Port) {
                    if (port === p) onMessage(message as? JSONObject ?: return)
                }
                override fun onDisconnect(p: WebExtension.Port) {
                    if (port === p) { port = null; state = State.NOT_READY; status.value = "Not ready (reconnecting)"; Diag.log("fpnoise port disconnected") }
                }
            })
            send()
        }
    }

    /** Extra Hardening (LibreWolf) switch; null until Browser.applyEngineSettings sets it, and then not sent. */
    private var libreWolf: Boolean? = null
    /** Hide IP Address > Through Tor; null until Browser.applyEngineSettings sets it, and then not sent. */
    private var tor: Boolean? = null

    fun configure(policy: FingerprintPolicy.Resolved, libreWolf: Boolean, tor: Boolean) {
        desired = policy; this.libreWolf = libreWolf; this.tor = tor; send()
    }

    private fun send() {
        val p = port ?: return; val d = desired ?: return
        p.postMessage(JSONObject().put("type", "configure").put("generation", d.generation).put("mode", d.extensionMode.wire)
            .put("canvasOwner", d.canvasOwner.name.lowercase()).put("relayOnly", d.strongest).put("torHardening", d.strongest).put("schema", 1)
            .apply { libreWolf?.let { put("libreWolf", it) }; tor?.let { put("tor", it) } })
        state = State.CONFIG_SENT; status.value = "Applying…"
        Diag.log("fpnoise configure gen=${d.generation} mode=${d.extensionMode.wire} libreWolf=$libreWolf tor=$tor")
    }

    /** Purpose: validate the producer contract before marking the Noise Engine ready.
     * Invocation: current native port messages. Contract: generation, schema, installed version and exact capabilities
     * must match background.js; incompatible replies do not grant readiness. Verification: producer read + parser. */
    private fun onMessage(m: JSONObject) {
        val gen = m.optInt("generation", -1)
        val want = desired?.generation ?: -1
        when (m.optString("type")) {
            "ready" -> if (gen == want) {
                val mode = desired?.extensionMode?.wire ?: return
                val expected = when {
                    mode.endsWith("preview") -> setOf("page-canvas-preview", "page-audio-preview")
                    mode.endsWith("audio") -> setOf("page-audio-preview")
                    else -> emptySet()
                }
                val caps = m.optJSONArray("capabilities")
                val actual = if (caps == null) null else (0 until caps.length()).map { caps.optString(it) }.toSet()
                if (m.optInt("schema", -1) != 1 || installedVersion == null || m.optString("extensionVersion") != installedVersion || actual != expected) {
                    Diag.log("fpnoise incompatible ready ignored gen=$gen")
                    return
                }
                readyGeneration = gen; state = State.READY
                status.value = if (desired?.extensionMode == FingerprintPolicy.ExtensionMode.OFF) "Off" else "Ready (page preview, applies to pages you open or reload)"
                Diag.log("fpnoise ready gen=$gen caps=${m.optJSONArray("capabilities")} v=${m.optString("extensionVersion")}")
                onReady?.invoke()
            } else Diag.log("fpnoise stale ready gen=$gen (want $want) ignored")
            "error" -> if (gen == want) fail(m.optString("stage"), m.optString("code") + " " + m.optString("detail")) else Diag.log("fpnoise stale error gen=$gen")
            else -> Diag.log("fpnoise bg: $m")
        }
    }

    private fun fail(stage: String, why: String) { state = State.ERROR; status.value = "Error ($stage)"; Diag.log("fpnoise error stage=$stage $why") }
}
