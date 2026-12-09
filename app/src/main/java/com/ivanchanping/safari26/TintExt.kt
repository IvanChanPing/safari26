package com.ivanchanping.safari26

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * TintExt.kt — Settings > Tabs > "Allow Website Tinting". Safari 26 colours the area above the page with the colour of a
 * fixed or sticky element touching the top edge, else the page background (WebKit bug 301756, engineer comment 2).
 * The built-in web extension assets/extensions/tint/ (content script tint.js) works that colour out on every page and
 * sends {"color":"rgb(r, g, b)"} on native port "safari26Tint" when it changes; this file stores it in Tab.tint, and
 * BrowserScreen paints the status-bar strip with it (Compact / Bottom layouts, not Private, switch on).
 * Same ensureBuiltIn + per-session MessageDelegate model as ReaderExt.kt. Status: compile-checked; phone UNVERIFIED.
 */
object TintExt {
    private const val ID = "tint@safari26"
    private const val URL = "resource://android/assets/extensions/tint/"
    private const val PORT = "safari26Tint"
    private var ext: WebExtension? = null
    private val pending = ArrayList<Pair<Tab, GeckoSession>>()

    fun install(runtime: GeckoRuntime) {
        runtime.webExtensionController.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { Diag.log("tint extension: null"); return@accept }
            ext = e
            pending.forEach { (t, s) -> attach(t, s) }; pending.clear()
        }, { err -> Diag.log("tint extension install failed: $err") })
    }

    fun attach(t: Tab, s: GeckoSession) {
        val e = ext ?: run { pending.add(t to s); return }
        s.webExtensionController.setMessageDelegate(e, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val c = parse((message as? JSONObject)?.optString("color")) ?: return
                        if (t.tint != c) { t.tint = c; Diag.log("tint ${t.host} $c") }
                    }
                    override fun onDisconnect(port: WebExtension.Port) {}
                })
            }
        }, PORT)
    }

    fun detach(t: Tab) { pending.removeAll { it.first === t }; t.tint = null }

    /** "rgb(r, g, b)" / "rgba(r, g, b, a)" from getComputedStyle -> opaque Color. */
    internal fun parse(css: String?): Color? {
        val m = Regex("""rgba?\(([^)]+)\)""").find(css ?: return null) ?: return null
        val p = m.groupValues[1].split(',').mapNotNull { it.trim().toFloatOrNull() }
        if (p.size < 3) return null
        return Color(p[0].coerceIn(0f, 255f) / 255f, p[1].coerceIn(0f, 255f) / 255f, p[2].coerceIn(0f, 255f) / 255f)
    }
}
