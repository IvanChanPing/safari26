package com.ivanchanping.safari26

import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * SiteSearchExt.kt — Quick Website Search learning (Settings > Search > Quick Website Search, iOS sim 1395: visiting
 * en.wikipedia.org/wiki/Safari added "en.wikipedia.org" to Website shortcuts without searching). Safari finds a site's
 * own search through its OpenSearch description (<link rel="search" type="application/opensearchdescription+xml">,
 * ctrl.blog "Become a search provider in Safari Quick Website Search"). assets/extensions/sitesearch reads that link on
 * normal pages, fetches the XML through Gecko and sends {host, template}; Browser.learnSiteTemplate stores it.
 * Not allowed in Private Browsing, so private pages never teach a site. Diag lines "qws ...".
 */
object SiteSearchExt {
    private const val ID = "sitesearch@safari26"
    private const val URL = "resource://android/assets/extensions/sitesearch/"

    fun install(runtime: GeckoRuntime, onLearn: (host: String, template: String) -> Unit) {
        runtime.webExtensionController.ensureBuiltIn(URL, ID).accept({ e ->
            if (e == null) { Diag.log("qws ext install: null"); return@accept }
            e.setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onConnect(p: WebExtension.Port) {
                    p.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, p: WebExtension.Port) {
                            val m = message as? JSONObject ?: return
                            val host = m.optString("host")
                            when (m.optString("type")) {
                                "osd" -> onLearn(host, m.optString("template"))
                                "error" -> Diag.log("qws osd error $host ${m.optString("code")} ${m.optString("detail").take(120)}")
                            }
                        }
                        override fun onDisconnect(p: WebExtension.Port) { Diag.log("qws port disconnected") }
                    })
                }
            }, "safari26Sites")
            Diag.log("qws ext installed v${e.metaData.version}")
        }, { err -> Diag.log("qws ext install failed: $err") })
    }
}
