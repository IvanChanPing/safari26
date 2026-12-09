package com.ivanchanping.safari26

import android.net.Uri
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import java.net.URLEncoder
import java.util.UUID

/**
 * ReaderExt.kt — Safari "Show Reader", using FIREFOX'S OWN reader view (Mozilla android-components feature-readerview,
 * release branch, MPL 2.0). The web extension in assets/extensions/readerview/ is copied unchanged from Firefox; this file
 * is a direct port of its Kotlin driver (ReaderViewFeature.kt) onto plain GeckoView (no android-components store).
 *
 * Flow (same as Firefox):
 *  1. ensureBuiltIn() installs the extension; its content script runs on every page and opens native port
 *     "mozacReaderview", answering {"action":"checkReaderState"} with {readerable, baseUrl}  -> Tab.readerable.
 *  2. Show Reader: post {"action":"cachePage","id":uuid} (the content script serializes the LIVE page DOM, so logged-in
 *     and script-built pages work), then load <baseUrl>readerview.html?url=..&id=..&colorScheme=.. in the same tab.
 *  3. The reader page opens port "mozacReaderviewActive" and sends {baseUrl, activeUrl}; we reply
 *     {"action":"show","value":{fontSize,fontType,colorScheme}}. Appearance changes use setColorScheme / setFontType /
 *     changeFontSize on that port.
 *  4. Hide Reader: goBack() if possible, else {"action":"hide"}.
 * Themes/fonts are Firefox's: light / sepia / dark, sans-serif / serif, font size steps 1..9 (default 3).
 */
object ReaderExt {
    private const val ID = "readerview@mozac.org"
    private const val URL = "resource://android/assets/extensions/readerview/"
    private const val CONTENT_PORT = "mozacReaderview"
    private const val ACTIVE_PORT = "mozacReaderviewActive"

    val schemes = listOf("light", "sepia", "dark")
    val fontTypes = listOf("sans-serif", "serif")

    private var ext: WebExtension? = null
    var baseUrl: String? = null; private set
    private val pending = ArrayList<Pair<Tab, GeckoSession>>()
    private val contentPorts = HashMap<Long, WebExtension.Port>()
    private val activePorts = HashMap<Long, WebExtension.Port>()
    private lateinit var b: Browser

    fun install(runtime: GeckoRuntime, browser: Browser) {
        b = browser
        runtime.webExtensionController.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { Diag.log("reader extension: null"); return@accept }
            ext = e; baseUrl = e.metaData.baseUrl
            pending.forEach { (t, s) -> attach(t, s) }; pending.clear()
        }, { err -> Diag.log("reader extension install failed: $err") })
    }

    /** Called for every new tab session (Browser.wire). */
    fun attach(t: Tab, s: GeckoSession) {
        val e = ext ?: run { pending.add(t to s); return }
        s.webExtensionController.setMessageDelegate(e, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                contentPorts[t.id] = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val m = message as? JSONObject ?: return
                        t.readerable = m.optBoolean("readerable", false)
                        if (t.readerable && !t.reader && b.site(t.host, "reader", "no") == "yes") show(t)
                    }
                    override fun onDisconnect(port: WebExtension.Port) { if (contentPorts[t.id] === port) contentPorts.remove(t.id) }
                })
                port.postMessage(JSONObject().put("action", "checkReaderState"))
            }
        }, CONTENT_PORT)
        s.webExtensionController.setMessageDelegate(e, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                activePorts[t.id] = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        if (message is JSONObject && message.has("activeUrl")) port.postMessage(showMessage())
                    }
                    override fun onDisconnect(port: WebExtension.Port) { if (activePorts[t.id] === port) activePorts.remove(t.id) }
                })
                port.postMessage(JSONObject().put("action", "checkReaderState"))
            }
        }, ACTIVE_PORT)
    }

    /** Ask the page's content script again whether it can be shown in Reader (Firefox's feature does this on every
     *  URL change via checkReaderState). Needed after Hide Reader: goBack() can restore the page from the back/forward
     *  cache without its content script reconnecting, so no new readerable answer would arrive. */
    fun recheck(t: Tab) { contentPorts[t.id]?.postMessage(JSONObject().put("action", "checkReaderState")) }

    fun detach(t: Tab) { contentPorts.remove(t.id); activePorts.remove(t.id) }

    /** True when [url] is Firefox's reader page. */
    // Matches any moz-extension reader page, not only ones starting with metaData.baseUrl: on the phone (2026-12-09
    // screenshot) a reader page was not recognised and its extension UUID showed in the address bar.
    fun isReaderUrl(url: String?): Boolean = url != null && url.startsWith("moz-extension://") && url.contains("/readerview.html")
    /** The article URL behind a reader page (for the address bar, history, bookmarks). */
    fun articleUrl(url: String?): String? = if (isReaderUrl(url)) Uri.parse(url).getQueryParameter("url") else url

    fun show(t: Tab) {
        val s = t.session ?: return
        val base = baseUrl ?: run { b.onToast?.invoke("Reader is still starting"); return }
        val url = t.url ?: return
        val id = UUID.randomUUID().toString()
        contentPorts[t.id]?.postMessage(JSONObject().put("action", "cachePage").put("id", id))
        val scheme = schemes[b.readerTheme.coerceIn(0, 2)]
        s.loadUri(base + "readerview.html?url=" + URLEncoder.encode(url, "UTF-8") + "&id=$id&colorScheme=$scheme")
    }

    fun hide(t: Tab) {
        val s = t.session ?: return
        if (t.canBack) s.goBack() else activePorts[t.id]?.postMessage(JSONObject().put("action", "hide"))
    }

    private fun showMessage(): JSONObject = JSONObject().put("action", "show").put("value",
        JSONObject().put("fontSize", b.readerSize).put("fontType", fontTypes[b.readerFontType.coerceIn(0, 1)])
            .put("colorScheme", schemes[b.readerTheme.coerceIn(0, 2)]))

    fun setTheme(t: Tab?, i: Int) { b.readerTheme = i; b.save(); t?.let { activePorts[it.id] }?.postMessage(JSONObject().put("action", "setColorScheme").put("value", schemes[i])) }
    fun setFont(t: Tab?, i: Int) { b.readerFontType = i; b.save(); t?.let { activePorts[it.id] }?.postMessage(JSONObject().put("action", "setFontType").put("value", fontTypes[i])) }
    fun changeSize(t: Tab?, d: Int) {
        b.readerSize = (b.readerSize + d).coerceIn(1, 9); b.save()
        t?.let { activePorts[it.id] }?.postMessage(JSONObject().put("action", "changeFontSize").put("value", d))
    }
}
