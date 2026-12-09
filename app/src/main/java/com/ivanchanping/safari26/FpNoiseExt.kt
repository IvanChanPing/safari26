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
 * Port "safari26Fp" messages: app -> {"type":"configure","generation","mode","canvasOwner","schema":1};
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
    var state = State.UNINITIALIZED; private set
    /** Human-readable state for Settings ("Ready", "Starting…", "Error: …"). */
    val status = mutableStateOf("Starting…")
    var readyGeneration = -1; private set

    fun install(runtime: GeckoRuntime, policy: FingerprintPolicy.Resolved) {
        desired = policy
        state = State.INSTALLING
        val c = runtime.webExtensionController
        c.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { fail("install", "null extension"); return@accept }
            // private-browsing permission must be finished BEFORE the delegate and the first configuration
            c.setAllowedInPrivateBrowsing(e, true).accept({ allowed ->
                state = State.PRIVATE_PERMISSION_READY
                (allowed ?: e).setMessageDelegate(delegate, "safari26Fp")
                Diag.log("fpnoise installed v${(allowed ?: e).metaData.version}, private allowed")
            }, { err -> fail("private-permission", "$err") })
        }, { err -> fail("install", "$err") })
    }

    private val delegate = object : WebExtension.MessageDelegate {
        override fun onConnect(p: WebExtension.Port) {
            port = p; state = State.PORT_CONNECTED
            p.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, p: WebExtension.Port) { onMessage(message as? JSONObject ?: return) }
                override fun onDisconnect(p: WebExtension.Port) {
                    if (port === p) { port = null; state = State.NOT_READY; status.value = "Not ready (reconnecting)"; Diag.log("fpnoise port disconnected") }
                }
            })
            send()
        }
    }

    fun configure(policy: FingerprintPolicy.Resolved) { desired = policy; send() }

    private fun send() {
        val p = port ?: return; val d = desired ?: return
        p.postMessage(JSONObject().put("type", "configure").put("generation", d.generation).put("mode", d.extensionMode.wire)
            .put("canvasOwner", d.canvasOwner.name.lowercase()).put("schema", 1))
        state = State.CONFIG_SENT; status.value = "Applying…"
        Diag.log("fpnoise configure gen=${d.generation} mode=${d.extensionMode.wire}")
    }

    private fun onMessage(m: JSONObject) {
        val gen = m.optInt("generation", -1)
        val want = desired?.generation ?: -1
        when (m.optString("type")) {
            "ready" -> if (gen == want) {
                readyGeneration = gen; state = State.READY
                status.value = if (desired?.extensionMode == FingerprintPolicy.ExtensionMode.OFF) "Off" else "Ready (page preview, applies to pages you open or reload)"
                Diag.log("fpnoise ready gen=$gen caps=${m.optJSONArray("capabilities")} v=${m.optString("extensionVersion")}")
            } else Diag.log("fpnoise stale ready gen=$gen (want $want) ignored")
            "error" -> if (gen == want) fail(m.optString("stage"), m.optString("code") + " " + m.optString("detail")) else Diag.log("fpnoise stale error gen=$gen")
            "geo" -> Diag.log("DBG/geo $m")   // page geometry from geo.js (item 65)
            else -> Diag.log("fpnoise bg: $m")
        }
    }

    private fun fail(stage: String, why: String) { state = State.ERROR; status.value = "Error ($stage)"; Diag.log("fpnoise error stage=$stage $why") }
}
