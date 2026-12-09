package com.ivanchanping.safari26

import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * FpNoiseExt.kt — Safari's Web Audio fingerprinting noise (WebKit AudioUtilities::applyNoise, OfflineAudioContext /
 * AnalyserNode call sites; audit tmp/safari-fp-re/codex/answer.md), which Gecko does not have. Built-in extension
 * assets/extensions/fpnoise/: background.js asks this object for the mode over the native port "safari26Fp" and
 * registers noise.js (page-world wrappers via exportFunction) for: "all" = Settings > Advanced Tracking and
 * Fingerprinting Protection = All Browsing or Strongest Protection; "private" = Private Browsing only; "off" = nothing.
 * update() is called from Browser.applyEngineSettings whenever those settings change. Allowed in Private Browsing.
 * Diag lines "fpnoise ...". Status: compile-checked; phone UNVERIFIED (check with the safari26-fp test page: audio noisy).
 */
object FpNoiseExt {
    private const val ID = "fpnoise@safari26"
    private const val URL = "resource://android/assets/extensions/fpnoise/"
    private var port: WebExtension.Port? = null
    private var mode = "private"

    fun install(runtime: GeckoRuntime, initialMode: String) {
        mode = initialMode
        val c = runtime.webExtensionController
        c.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { Diag.log("fpnoise: null extension"); return@accept }
            c.setAllowedInPrivateBrowsing(e, true).accept({ }, { err -> Diag.log("fpnoise private allow: $err") })
            e.setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onConnect(p: WebExtension.Port) {
                    port = p
                    p.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, p: WebExtension.Port) { Diag.log("fpnoise bg: $message") }
                        override fun onDisconnect(p: WebExtension.Port) { if (port === p) port = null }
                    })
                    send()
                }
            }, "safari26Fp")
        }, { err -> Diag.log("fpnoise install failed: $err") })
    }

    fun update(newMode: String) { if (newMode != mode) { mode = newMode; send() } }

    private fun send() {
        val p = port ?: return
        p.postMessage(JSONObject().put("mode", mode))
        Diag.log("fpnoise mode=$mode")
    }
}
