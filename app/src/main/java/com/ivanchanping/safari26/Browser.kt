package com.ivanchanping.safari26

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import android.app.Activity
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebResponse
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.SlowScriptResponse
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.OrientationController
import com.ivanchanping.safari26.errorpages.ErrorPages
import com.ivanchanping.safari26.errorpages.GeckoErrors

import java.io.File
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Browser.kt — the engine + data layer of Safari26.
 *
 * - One process-wide GeckoRuntime (Firefox engine, GeckoView 162) with strict privacy defaults:
 *   Enhanced Tracking Protection STRICT, strict social tracking, cookies isolated per site (Total Cookie Protection),
 *   cookie purging, query-parameter stripping, Global Privacy Control. Text size = runtime fontSizeFactor (the A/A buttons).
 * - Tabs live in "spaces": the unnamed default set ("N Tabs"), user Tab Groups, and Private. Each Tab owns one GeckoSession,
 *   created lazily the first time it loads a page (a tab with url == null shows the Start Page).
 * - Bookmarks (folders: Favorites + user folders), Reading List, History, Recently Closed, per-site settings and the
 *   7-day tracker count are saved as JSON in SharedPreferences. Private tabs/history are never saved.
 */
/** Address of Firefox's error page (errorpages/ErrorPages.kt -> assets/error_page_js.html). */
private const val ERROR_PAGE = "resource://android/assets/error_page_js.html"

object Gecko {
    @Volatile private var rt: GeckoRuntime? = null
    fun runtime(ctx: Context, fontFactor: Float): GeckoRuntime = rt ?: synchronized(this) {
        rt ?: run {
            val isolate = ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            val blocking = ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.STRICT or ContentBlocking.AntiTracking.STP)
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                .strictSocialTrackingProtection(true)
                .cookieBehavior(isolate)
                .cookieBehaviorPrivateMode(isolate)
                .cookiePurging(true)
                .queryParameterStrippingEnabled(true)
                .queryParameterStrippingPrivateBrowsingEnabled(true)
                .build()
            // iOS selection highlight: Gecko reads system-colour overrides from "ui.<color>" prefs first
            // (nsXPLookAndFeel::GetColorFromPref, parsed as CSS). iOS = systemBlue at 20% (#CCE4FC on white, sim shot 0219);
            // Android Gecko default = accent at alpha 78. Prefs reach Gecko via the runtime config YAML (GeckoRuntime reads an
            // explicit configFilePath on every build type; DebugConfig "prefs" map is merged into the runtime prefs).
            val cfg = java.io.File(ctx.filesDir, "geckoview-config.yaml")
            // always_tilt: start selection handle = ".left", end = ".right", so the iOS handle CSS patched into omni.ja
            // (app/build.gradle.kts iosSelectionHandles) can put the dot above the start and below the end.
            // privacyPrefs (box red-team 2026-12-09, safari26-fp/): WebRTC showed the public IP to CreepJS via STUN; no_host +
            // default_address_only hide local addresses, proxy_only_if_behind_proxy keeps WebRTC inside a proxy (LibreWolf),
            // relay_only (Strongest mode) blocked every candidate. Settings > Extra Hardening (LibreWolf) is NOT in this file:
            // these lines become Gecko DEFAULT values (GeckoLoader MOZ_DEFAULT_PREFS -> Preferences.cpp PrefValueKind::Default),
            // which a live switch could not undo, so FpNoiseExt applies it live as user values (fpnoise/experiment/prefs.js).
            val relayOnly = ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE).getBoolean("set:strongestFp", false)
            runCatching { cfg.writeText("prefs:\n  ui.highlight: \"rgba(0, 122, 255, 0.2)\"\n  layout.accessiblecaret.always_tilt: true\n" +
                "  media.peerconnection.ice.no_host: true\n  media.peerconnection.ice.default_address_only: true\n" +
                "  media.peerconnection.ice.proxy_only_if_behind_proxy: true\n  media.peerconnection.ice.relay_only: $relayOnly\n" +
                startupNetPrefs(ctx)) }
            val settings = GeckoRuntimeSettings.Builder()
                .configFilePath(if (cfg.exists()) cfg.absolutePath else "")
                .contentBlocking(blocking)
                // about:config = Firefox's "flags" page (like chrome://flags); GeckoView ships it off
                // (GeckoRuntimeSettings: general.aboutConfig.enable = false). Opened from Settings > Feature Flags.
                .aboutConfigEnabled(true)
                .globalPrivacyControlEnabled(true)
                // Safari exposes only the primary language in navigator.languages (WebKit NavigatorBase.cpp:143-151);
                // GeckoView would otherwise send the phone's whole language list (also in Accept-Language)
                .locales(arrayOf(java.util.Locale.getDefault().toLanguageTag()))
                .automaticFontSizeAdjustment(false)
                .fontSizeFactor(fontFactor)
                .consoleOutput(false)
                .build()
            GeckoRuntime.create(ctx.applicationContext, settings).also {
                Quad9Dns.configure(it, ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE).getBoolean("set:quad9", false))
                rt = it
            }
        }
    }
}

const val SPACE_DEFAULT = ""
const val SPACE_PRIVATE = "private"
const val FOLDER_FAVORITES = "Favorites"

class Tab(val id: Long, groupId: String, val private: Boolean, url: String?) {
    var groupId by mutableStateOf(groupId)
    var url by mutableStateOf(url)                 // null = Start Page
    var title by mutableStateOf("")
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    /** Pages behind the current one (GeckoView HistoryDelegate.onHistoryStateChange), oldest first — the long-press Back list. */
    val backList = mutableStateListOf<HistEntry>()
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var secure by mutableStateOf<GeckoSession.ProgressDelegate.SecurityInformation?>(null)
    var blocked by mutableIntStateOf(0)            // trackers blocked on the current page
    var desktop by mutableStateOf(false)
    var reader by mutableStateOf(false)
    var pinned by mutableStateOf(false)
    /** Tab this one was opened from (a link opening a new tab, or Open in New Tab). Back with no history left closes
     *  this tab and returns to that one, like iOS Safari (user 2026-12-10). Saved with the tabs. */
    var openerId by mutableStateOf<Long?>(null)
    var thumb by mutableStateOf<ImageBitmap?>(null)
    /** Count of ContentDelegate.onFirstContentfulPaint ("first content paint after a page has been loaded, or after a
     *  onPaintStatusReset", GeckoSession.java 162) — the link-preview expand hands over to the live page when it rises. */
    var contentPaints by mutableIntStateOf(0)
    var readerable by mutableStateOf(false)        // Firefox reader extension says this page can be shown in Reader
    var tint by mutableStateOf<androidx.compose.ui.graphics.Color?>(null)   // Website Tinting colour (TintExt.kt)
    val blockedHosts = mutableStateListOf<String>() // tracker hosts blocked on the current page (Privacy Report)
    /** Add-on buttons changed for this tab only (browserAction.setTitle/setBadgeText/... with a tabId), keyed by add-on
     *  id; only the changed fields are set, Menus merges them over the add-on's normal button (Action.withDefault). */
    val extActions = androidx.compose.runtime.mutableStateMapOf<String, org.mozilla.geckoview.WebExtension.Action>()
    var lastUsed = System.currentTimeMillis()
    var session: GeckoSession? = null
    /** Gecko's back/forward history + scroll/form state, from ProgressDelegate.onSessionStateChange (as Firefox's
     *  GeckoEngineSessionState). Saved to disk for normal tabs and handed to restoreState() when the tab comes back. */
    var state: GeckoSession.SessionState? = null
    /** The page's real address: for Firefox reader pages (moz-extension://…/readerview.html?url=…) the article URL. */
    val pageUrl: String? get() = ReaderExt.articleUrl(url) ?: url
    val host: String get() = hostOf(pageUrl)
}

class Group(val id: String, name: String) { var name by mutableStateOf(name) }
/** One back-history entry: [index] is its slot in Gecko's history list, passed to GeckoSession.gotoHistoryIndex. */
data class HistEntry(val title: String, val url: String, val index: Int)
data class Bookmark(val id: Long, val title: String, val url: String, val folder: String, val added: Long = System.currentTimeMillis())
/** visits — the last visit times of this URL, newest first, at most 10 (Firefox places.frecency.pages.numSampledVisits = 10);
 *  older saves had one time per URL, so they load as listOf(time). Feeds Browser.frecency (history autofill, Top Hit). */
data class Visit(val title: String, val url: String, val time: Long, val profile: String = "", val visits: List<Long> = listOf(time))

/** A Safari Profile (ProfileUi.kt): own tabs (space "p:<id>"), own cookies/storage (GeckoView contextId = id), own history.
 *  id "" = Personal, created automatically with the first extra profile. icon / color index profileIcons / profileColors. */
class Profile(val id: String, name: String, icon: Int, color: Int) {
    var name by mutableStateOf(name); var icon by mutableIntStateOf(icon); var color by mutableIntStateOf(color)
}

/** Known tracking query parameters (PrivacyTests.org "Tracking query parameter tests", the list Apple's Link Tracking
 *  Protection was taken from; read 2026-12-09). Stripped by Gecko per Browser.applyEngineSettings. */
/** AMP cache / viewer address -> the publisher's own address, or null. Formats: AMP Toolbox cache-url README
 *  ("https://www-example-com.cdn.ampproject.org/c/s/www.example.com/" = https://www.example.com/, no "s/" = http) and
 *  Google's AMP viewer google.<tld>/amp/s/<host>/<path>. */
/** openInApp — "open apps from links" (user 2026-12-13: an x.com link should open the X app, "straight away").
 * Web links: Android 11+ FLAG_ACTIVITY_REQUIRE_NON_BROWSER (developer.android.com package-visibility use cases) starts the
 * link only in a non-browser app; ActivityNotFoundException = no app, so the page loads here as before (Android 8-10: always
 * here). Only a link the user TAPS on a page (hasUserGesture, has a triggerUri, not our own load / typed address / redirect)
 * to ANOTHER site; same-site navigation and Private tabs stay in the browser.
 * App-only links (intent:, tel:, mailto:, market:, twitter://, ...) go to their app after a tap or an HTTP redirect (sign-in
 * callbacks); intent: falls back to its S.browser_fallback_url. Like Chrome/Firefox, a page cannot pick an explicit app
 * component or grant URI permissions: component/selector cleared, flags reset to NEW_TASK, BROWSABLE added.
 * Returns null = load normally, "" = handled (cancel the load), otherwise an http(s) address to load instead. */
internal fun openInApp(ctx: Context, req: GeckoSession.NavigationDelegate.LoadRequest, private: Boolean, toast: (String) -> Unit): String? {
    val uri = req.uri
    val scheme = uri.substringBefore(':', "").lowercase()
    if (scheme == "http" || scheme == "https") {
        if (private || !req.hasUserGesture || req.isDirectNavigation || req.isRedirect || Build.VERSION.SDK_INT < 30) return null
        val from = req.triggerUri?.let { hostOf(it) }?.removePrefix("www.") ?: return null
        val to = hostOf(uri).removePrefix("www.")
        if (to.isBlank() || from == to || from.endsWith(".$to") || to.endsWith(".$from")) return null
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER))
            Diag.log("openInApp web $to -> app"); ""
        } catch (_: android.content.ActivityNotFoundException) { null }
    }
    if (scheme.isEmpty() || scheme in setOf("about", "data", "blob", "javascript", "file", "resource", "chrome", "jar",
            "moz-extension", "moz-icon", "view-source", "ws", "wss", "ftp")) return null
    if (!req.hasUserGesture && !req.isRedirect) { Diag.log("openInApp $scheme: blocked (no tap)"); return "" }
    val intent = runCatching {
        if (scheme == "intent") Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
    }.getOrNull() ?: run { Diag.log("openInApp $scheme: unparsable"); return "" }
    val fallback = intent.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    intent.component = null; intent.selector = null
    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
    intent.addCategory(Intent.CATEGORY_BROWSABLE)
    return try {
        ctx.startActivity(intent); Diag.log("openInApp $scheme -> app"); ""
    } catch (_: android.content.ActivityNotFoundException) {
        Diag.log("openInApp $scheme: no app, fallback=${fallback != null}")
        fallback ?: run { toast("No app can open this link"); "" }
    }
}

fun deAmp(url: String): String? {
    val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
    val host = u.host ?: return null
    val path = u.encodedPath ?: return null
    val rest: String = when {
        host.endsWith(".cdn.ampproject.org") && (path.startsWith("/c/") || path.startsWith("/v/")) -> path.substring(3)
        (host.startsWith("www.google.") || host.startsWith("google.")) && path.startsWith("/amp/") -> path.substring(5)
        else -> return null
    }
    val (scheme, target) = if (rest.startsWith("s/")) "https" to rest.substring(2) else "http" to rest
    if (target.isBlank() || !target.contains('.')) return null
    return "$scheme://$target" + (u.encodedQuery?.let { "?$it" } ?: "")
}

const val UBO_ID = "uBlock0@raymondhill.net"
const val UBO_URL = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"

/** startupNetPrefs — prefs written into the engine's startup YAML (Gecko DEFAULT values); both are also switched live
 *  without a restart: Tor by FpNoiseExt (fpnoise/experiment/prefs.js setTorProxy), Quad9 by Quad9Dns.configure:
 *  - Hide IP Address "Through Tor": SOCKS5 127.0.0.1:9149 = the Tor built into this app (TorProxy.kt) with remote DNS so address
 *    lookups go through Tor too (Firefox/Tor Browser prefs network.proxy.type 1 + socks_remote_dns).
 *  - "Block Dangerous Sites" (Quad9): encrypted DNS through https://dns.quad9.net/dns-query, Quad9's malware/phishing-
 *    blocking resolver (no Google), TRR mode 3 = encrypted DNS only; Quad9Dns owns explicit session exceptions. */
fun startupNetPrefs(ctx: Context): String {
    val p = ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE)
    val sb = StringBuilder()
    if (p.getString("set:hideIp", "Off")?.startsWith("Through Tor") == true) sb.append("  network.proxy.type: 1\n  network.proxy.socks: \"127.0.0.1\"\n" +
        "  network.proxy.socks_port: ${TorProxy.SOCKS_PORT}\n  network.proxy.socks_version: 5\n  network.proxy.socks_remote_dns: true\n")
    if (p.getBoolean("set:quad9", false)) sb.append("  network.trr.mode: 3\n  network.trr.uri: \"https://dns.quad9.net/dns-query\"\n")
    return sb.toString()
}
const val HIDE_IP_TOR = "Through Tor"

/** Gecko fingerprinting targets matching Safari 26's protected APIs (see applyEngineSettings).
 *  Safari parity (WebKit source + iOS 27.2.1 WebCore audit, tmp/safari-fp-re/codex/answer.md, 2026-12-09):
 *  screen/avail = frame size, outer = inner, screenX/Y 0 -> Screen and Window targets; protected CPU count fixed (Gecko
 *  NavigatorHWConcurrency = 4; everyone else Safari buckets <8 cores -> 4 else 8 = Gecko NavigatorHWConcurrencyTiered,
 *  RuntimeService::ClampedHardwareConcurrency, on by default); no speech voices; audio latency fixed; canvas noise;
 *  unmasked WebGL renderer/vendor fixed ("Apple GPU"/"Apple Inc." in Safari) -> WebGLRendererConstant/VendorConstant
 *  ("Mozilla", ClientWebGLContext.cpp). Canvas noise = WebKit's own algorithm (CanvasNoiseInjection.cpp, exact port in
 *  assets/extensions/fpnoise/canvasnoise.js) so Gecko's Canvas/EfficientCanvasRandomization are switched OFF here.
 *  Web Audio noise + fixed outputLatency (Gecko has none) = FpNoiseExt.kt; navigator.languages = primary
 *  language only = runtime locales (init). Not built (no Gecko hook): AudioWorklet input noise, form-control value
 *  hiding and localStorage blocking for tracker scripts, Apple Pay card hiding (no Apple Pay on Android). */
// SAFARI_FP_TARGETS moved to FingerprintPolicy.COMMON (single policy owner, package A).
val TRACKING_PARAMS = arrayOf("__hsfp", "__hssc", "__hstc", "__s", "_hsenc", "_openstat", "dclid", "fbclid", "gclid",
    "hsCtaTracking", "mc_eid", "mkt_tok", "ml_subscriber", "ml_subscriber_hash", "msclkid", "oly_anon_id", "oly_enc_id",
    "rb_clickid", "s_cid", "vero_conv", "vero_id", "wickedid", "yclid",
    // also in Brave's query_filter list (brave-core read 2026-11-23): Google app/iOS, TikTok, X, Instagram click IDs
    "wbraid", "ttclid", "twclid", "igshid")

/** A pending website permission question (Website Settings "Ask"). [answer] gets ALLOW (saved for the website), ONCE
 *  ("Allow This Time", user 2026-12-10: not saved, ends when the tab leaves the website) or DENY (saved). */
class PermissionAsk(val host: String, val what: String, val answer: (PermAnswer) -> Unit)
enum class PermAnswer { ALLOW, ONCE, DENY }

fun hostOf(url: String?): String = try { Uri.parse(url ?: "").host?.removePrefix("www.") ?: "" } catch (_: Exception) { "" }

/** searchWordsOf — the search words when [url] is the MAIN results page of [engine] (the Settings engine), else null.
 *  iOS 26 Safari shows these words instead of the address in the bar, collapsed ("🔍 einstein") and in the focused
 *  field (selected), on its search engine's results page (sim shots 1557/1566, 2026-12-09). Firefox's
 *  showSearchTerms does the same "on a default search engine results page" only, and keeps the full address on
 *  vertical tabs like Images (bug 1986295), so other engines and Images/News/etc. pages return null here. */
fun searchWordsOf(url: String?, engine: String?): String? {
    val u = try { Uri.parse(url ?: return null) } catch (_: Exception) { return null }
    if (u.scheme != "https" && u.scheme != "http") return null
    val host = u.host?.removePrefix("www.") ?: return null
    val path = u.path ?: ""
    val words = try {
        when (engine) {
            "Yahoo" -> if ((host == "search.yahoo.com" || host.endsWith(".search.yahoo.com")) && path.startsWith("/search"))
                u.getQueryParameter("p") else null   // regional sites too (mx.search.yahoo.com, Settings.kt YAHOO_HOSTS)
            "Bing" -> if (host == "bing.com" && path == "/search") u.getQueryParameter("q") else null
            "DuckDuckGo" -> if (host == "duckduckgo.com" && (path.isEmpty() || path == "/") &&
                (u.getQueryParameter("ia") ?: "web") == "web") u.getQueryParameter("q") else null
            "Ecosia" -> if (host == "ecosia.org" && path == "/search") u.getQueryParameter("q") else null
            else -> if (host.startsWith("google.") && path == "/search" && u.getQueryParameter("tbm") == null &&
                u.getQueryParameter("udm") == null) u.getQueryParameter("q") else null   // tbm/udm = Images, News, AI Mode…
        }
    } catch (_: Exception) { null }   // getQueryParameter throws on opaque URIs
    return words?.trim()?.takeIf { it.isNotEmpty() }
}

class Browser(val ctx: Context) {
    internal val prefs = ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE)
    /** Saved passwords, addresses and cards (Logins.kt); Settings > AutoFill lists and deletes them. */
    val logins = Logins(ctx)
    /** downloadList — finished downloads shown in Settings > Downloads; trimmed by "Remove Download List Items"
     *  (iOS: After one day [default] / Upon successful download / Manually). Removing an entry never deletes the file. */
    class DownloadRec(val name: String, val uri: String?, val mime: String, val time: Long)
    val downloads = mutableStateListOf<DownloadRec>()
    /** Settings > AutoFill > "Use Phone AutoFill Service": lets Android's autofill service (Google, Bitwarden, 1Password…)
     *  fill web forms through GeckoView.setAutofillEnabled (Chrome's "Autofill using another service"). Default on. */
    var androidAutofill by mutableStateOf(prefs.getBoolean("set:androidAutofill", true))
    /** Settings > Tabs > "Allow Website Tinting" (default on, as iOS). */
    var websiteTint by mutableStateOf(prefs.getBoolean("set:websiteTint", true))
    /** Settings > Tabs > "Landscape Tab Bar" (default on, as iOS): row of tabs above the page in landscape. */
    var landscapeTabBar by mutableStateOf(prefs.getBoolean("set:landscapeTabBar", true))
    /** Settings > Tabs > Open Links (iOS safrc-1009): "In Background" = a tab opened from a link (long-press "Open in New Tab"
     *  or a link that opens a new window) is added without switching to it. Default "In Background" (user 2026-12-10: "I don't
     *  want it to automatically open that tab"); iOS's own default is "In New Tab". */
    val openLinksInBackground get() = prefs.getString("set:openLinks", "In Background") == "In Background"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newFixedThreadPool(2)
    /** Run [block] on the I/O pool / on the main thread (used by ImageShare). */
    fun background(block: () -> Unit) = io.execute(block)
    fun onMain(block: () -> Unit) { main.post(block) }
    private val thumbDir by lazy { File(ctx.noBackupFilesDir, "thumbnails").apply { mkdirs() } }
    private val stateFile by lazy { android.util.AtomicFile(File(ctx.filesDir, "tab_session_state.json")) }

    var fontFactor by mutableFloatStateOf(prefs.getFloat("fontFactor", 1f))
    /** Settings > Tabs layout: "Compact" / "Bottom" / "Top" (pref "set:tabLayout"); BrowserScreen picks the bar from it. */
    var tabLayout by mutableStateOf(prefs.getString("set:tabLayout", "Compact") ?: "Compact")
    /** Settings > "iOS Text Selection Bar": iOS edit bar (SelectionBar.kt) vs Android's own selection menu. */
    // backing-state pattern: a `by mutableStateOf` property can't have a custom setter, and a separate
    // setIosSelectionBar() fun clashed with the generated JVM setter (build 52 "Platform declaration clash")
    private var iosSelectionBarState by mutableStateOf(prefs.getBoolean("iosSelectionBar", true))
    var iosSelectionBar: Boolean
        get() = iosSelectionBarState
        set(on) { iosSelectionBarState = on; prefs.edit().putBoolean("iosSelectionBar", on).apply() }
    /** Text selection shown (Selection) or hidden (null) in [GeckoSession]; BrowserScreen shows SelectionBar for it. */
    var onSelection: ((GeckoSession, GeckoSession.SelectionActionDelegate.Selection?) -> Unit)? = null
    val runtime: GeckoRuntime = Gecko.runtime(ctx, fontFactor)
    init {
        // adguardFp — AdGuard moved from a Noise Engine choice to its own switch (user 2026-12-10 "optional toggle like the
        // u block"); an old "AdGuard" engine choice becomes Safari + the switch on, before the first policy is resolved.
        if (prefs.getString("set:noiseEngine", "Safari") == "AdGuard") {
            prefs.edit().putString("set:noiseEngine", "Safari").putBoolean("set:adguardFp", true).commit()
            Diag.log("noiseEngine AdGuard moved to adguardFp switch")
        }
        applyEngineSettings()
    }

    /** applyEngineSettings — pushes the Safari Settings switches (prefs "set:<key>", written by Settings.kt) into the
     *  live Gecko runtime, no restart. Called at startup and whenever one of these switches is flipped.
     *  - Prevent Cross-Site Tracking -> anti-tracking + ETP STRICT (off: NONE) and cookies isolated per site (off: accept all)
     *  - Block All Cookies (Advanced) -> cookie behaviour ACCEPT_NONE (wins over the above)
     *  - Fraudulent Website Warning -> Safe Browsing DEFAULT (off: NONE)
     *  - Not Secure Connection Warning -> HTTPS-Only mode (Gecko shows a warning page before loading plain http)
     *  - Advanced Tracking and Fingerprinting Protection (Off / Private Browsing / All Browsing) -> Gecko fingerprinting
     *    protection for private tabs / all tabs
     *  - JavaScript -> javaScriptEnabled
     *  - Hide IP Address "From Trackers" -> anti-tracking STRICT ("Block all known trackers", ContentBlocking.AntiTracking)
     *    even when Prevent Cross-Site Tracking is off: Gecko cancels every request to a known tracker, so the tracker
     *    never receives a connection and never sees the IP address. (iOS does it by relaying tracker traffic through
     *    Apple's servers; blocking the request is what Firefox can do without a relay.)
     *  Constants verified in GeckoView ContentBlocking.java / GeckoRuntimeSettings.java (tmp/gv). */
    /** Resolved fingerprinting policy (FingerprintPolicy.kt): the single source for engine targets, extension mode and
     *  Settings status. A new generation number each time the settings are applied. */
    private var fpGeneration = 0
    var fpPolicy: FingerprintPolicy.Resolved = resolveFpPolicy(); private set
    private fun resolveFpPolicy() = FingerprintPolicy.resolve(FingerprintPolicy.scopeOf(prefs.getString("set:fpProtect", "All Browsing")),
        FingerprintPolicy.engineOf(prefs.getString("set:noiseEngine", "Safari")), prefs.getBoolean("set:strongestFp", false), ++fpGeneration,
        adguard = prefs.getBoolean("set:adguardFp", false))   // AdGuard = add-on on top of the engine (user 2026-12-10)

    /** Settings > Hide IP Address changed, live (user 2026-12-10 "should not have to fix anything"): engine settings (tracker
     *  level + FpNoiseExt pointing Gecko's proxy at the app's Tor or back), then start or stop the built-in Tor. Pages
     *  wait until Tor reports ON, as at app start. Diag "tor ..." and "fpnoise bg: {type:tor ...}". */
    fun applyHideIp() {
        applyEngineSettings()
        // The proxy switch travels through the fpnoise add-on; if its port is not open right now, FpNoiseExt re-sends on
        // reconnect, but until then Gecko is not on Tor, so say so instead of failing silently.
        if (prefs.getString("set:hideIp", "Off")?.startsWith(HIDE_IP_TOR) == true && !FpNoiseExt.connected) {
            Diag.log("tor live: fpnoise not connected, proxy waits for reconnect"); onToast?.invoke("Reopen Safari26 to finish turning on Tor")
        }
        if (prefs.getString("set:hideIp", "Off")?.startsWith(HIDE_IP_TOR) == true) TorProxy.start(ctx, ::torStatus) else TorProxy.stop(ctx)
    }
    private fun torStatus(s: String) {
        main.post { onToast?.invoke(when (s) { "ON" -> "Connected to Tor"; "STARTING" -> "Connecting to Tor…"; else -> "Tor: $s" }) }
    }
    fun applyEngineSettings() {
        val hideIp = prefs.getString("set:hideIp", "Off") != "Off"
        val track = prefs.getBoolean("set:preventTracking", true) || hideIp
        val noCookies = prefs.getBoolean("set:blockAllCookies", false)
        val cb = runtime.settings.contentBlocking
        // Session builders enable the classifier; keep known fingerprint lists even when general tracking is off.
        cb.setAntiTracking(if (track) ContentBlocking.AntiTracking.STRICT or ContentBlocking.AntiTracking.STP
            else ContentBlocking.AntiTracking.FINGERPRINTING)
        cb.setEnhancedTrackingProtectionLevel(if (track) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.NONE)
        val cookie = when {
            noCookies -> ContentBlocking.CookieBehavior.ACCEPT_NONE
            track -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            else -> ContentBlocking.CookieBehavior.ACCEPT_ALL
        }
        cb.setCookieBehavior(cookie); cb.setCookieBehaviorPrivateMode(cookie)
        cb.setSafeBrowsing(if (prefs.getBoolean("set:fraudWarning", true)) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE)
        val s = runtime.settings
        s.setAllowInsecureConnections(if (prefs.getBoolean("set:insecureWarning", false)) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
        val fp = prefs.getString("set:fpProtect", "All Browsing")
        val pol = resolveFpPolicy().also { fpPolicy = it }
        s.setFingerprintingProtection(pol.fullNormal)
        s.setFingerprintingProtectionPrivateBrowsing(pol.fullPrivate)
        // safariFpTargets — where ATFP applies, protect the same APIs WebKit lists for Safari 26 (webkit.org blog 16993:
        // screen dimensions, hardware concurrency, SpeechSynthesis voices, web audio readback, 2D canvas) plus the noise
        // Safari adds to WebGL readback, as Gecko RFPTargets (RFPTargets.inc) added on top of Firefox's defaults.
        // Apple Pay has no Gecko equivalent. Format: comma list of +Target (nsRFPService::CreateOverridesFromText).
        // strongestFp — Settings > Advanced > Strongest Fingerprinting Protection: every Gecko target everywhere (same result as
        // Firefox resistFingerprinting / LibreWolf: box test 2026-12-09, CreepJS ID identical across sessions = everyone looks
        // alike); WebRTC relay-only is set live by FpNoiseExt (fpnoise/experiment/prefs.js setRelayOnly)
        // noiseEngine (Settings > ... > Noise Engine, user 2026-12-09 "a switch to compare"): FingerprintPolicy decides the
        // full and baseline target lists and the single canvas / audio noise owner; FpNoiseExt follows the same policy.
        s.setFingerprintingProtectionOverrides(pol.fullOverrides)
        s.setBaselineFingerprintingProtectionOverrides(pol.baselineOverrides)
        // + Extra Hardening (LibreWolf) and the Tor proxy, both live (fpnoise/experiment/prefs.js)
        FpNoiseExt.configure(pol, prefs.getBoolean("set:libreWolf", false), prefs.getString("set:hideIp", "Off")?.startsWith(HIDE_IP_TOR) == true)
        // AdGuard uses the existing userscript engine independently of the optional User Scripts master switch.
        UserScripts.configure(pol)
        Diag.log("fpPolicy gen=${pol.generation} scope=${pol.scope} engine=${pol.engine} strongest=${pol.strongest} adguard=${pol.adguard} canvas=${pol.canvasOwner} ext=${pol.extensionMode.wire} full=${pol.fullOverrides}")
        s.setJavaScriptEnabled(prefs.getBoolean("set:javascript", true))
        s.setForceUserScalableEnabled(prefs.getBoolean("set:forceZoom", true))   // Settings > Force Enable Zoom
        // phoneTextSize — Settings > General > Accessibility > Use Phone Text Size, wired like Firefox 162's
        // AccessibilityFragment "Automatic font sizing": Gecko follows the phone's font scale and inflates text on pages
        // without a mobile viewport; off = our own Text Size again. GeckoRuntimeSettings.setFontSizeFactor THROWS while
        // automatic adjustment is on (GV 162 source), so the factor is only written when it is off.
        val phoneText = prefs.getBoolean("set:phoneTextSize", false)
        s.setAutomaticFontSizeAdjustment(phoneText)
        s.setFontInflationEnabled(phoneText)
        if (!phoneText) s.setFontSizeFactor(fontFactor)
        // Safari anti-tracking (user 2026-12-09 "safari anti tracking"), mapped to Gecko's own protections:
        //  - Link Tracking Protection (iOS 17+): strips known click-ID query parameters in Private Browsing, or in all
        //    browsing when Advanced Tracking and Fingerprinting Protection = All Browsing (MacRumors / mjtsai 2023).
        //    Apple's list (QUERY_PARAM.wplist, 25 names) came from PrivacyTests.org; TRACKING_PARAMS = that site's list.
        //  - Prevent Cross-Site Tracking (ITP): bounce-tracking protection, purge tracker cookies, strict social
        //    tracker blocking, email-tracker blocking in Private Browsing.
        // Safari 26 (WebKit "Features in Safari 26.0"): known fingerprinting scripts are kept from screen size, CPU count,
        // voices, audio/canvas readback, storage, query params and referrer in ALL browsing; the ATFP setting (above) adds the
        // full noise on top. Gecko: ETP strict already blocks the fingerprinting-script list; baseline fingerprinting
        // protection = Gecko's always-on minimal randomisation. Global Privacy Control (Brave sends it by default) rides on
        // Prevent Cross-Site Tracking.
        s.setBaselineFingerprintingProtection(true)
        s.setGlobalPrivacyControl(track)
        cb.setQueryParameterStrippingEnabled(fp == "All Browsing")
        cb.setQueryParameterStrippingPrivateBrowsingEnabled(fp != "Off")
        cb.setQueryParameterStrippingStripList(*TRACKING_PARAMS)
        cb.setBounceTrackingProtectionMode(if (track) ContentBlocking.BounceTrackingProtectionMode.BOUNCE_TRACKING_PROTECTION_MODE_ENABLED
            else ContentBlocking.BounceTrackingProtectionMode.BOUNCE_TRACKING_PROTECTION_MODE_DISABLED)
        cb.setCookiePurging(track)
        cb.setStrictSocialTrackingProtection(track)
        cb.setEmailTrackerBlockingPrivateBrowsing(track)
        Diag.log("engineSettings track=$track fp=$fp cookies=$cookie popups=${prefs.getBoolean("set:blockPopups", true)}")
    }

    val tabs = mutableStateListOf<Tab>()
    val groups = mutableStateListOf<Group>()
    var space by mutableStateOf(SPACE_DEFAULT)
    /** Profiles (empty = profiles not used) and the current one ("" = Personal). */
    val profiles = mutableStateListOf<Profile>().apply {
        runCatching { JSONArray(prefs.getString("profiles", "[]")).let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let {
            add(Profile(it.getString("id"), it.getString("n"), it.optInt("i", 1), it.optInt("c", 0))) } } }
    }
    var profile by mutableStateOf(prefs.getString("profile", "")?.takeIf { id -> profiles.any { it.id == id } } ?: "")
    /** The current profile's main tab list ("" for Personal, "p:<id>" otherwise). */
    val home: String get() = if (profile.isEmpty()) SPACE_DEFAULT else "p:$profile"
    fun profileOfSpace(s: String) = if (s.startsWith("p:")) s.removePrefix("p:") else ""
    fun saveProfiles() {
        prefs.edit().putString("profiles", JSONArray().apply { profiles.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("i", it.icon).put("c", it.color)) } }.toString())
            .putString("profile", profile).apply()
    }
    fun addProfile(name: String, icon: Int, color: Int): Profile {
        if (profiles.isEmpty()) profiles.add(Profile("", "Personal", 0, 0))
        val p = Profile(System.currentTimeMillis().toString(36), name, icon, color)
        profiles.add(p); saveProfiles(); Diag.log("profile add ${p.id}"); return p
    }
    fun switchProfile(id: String) {
        profile = id; space = home
        if (tabsIn(home).isEmpty()) newTab(home, null)
        saveProfiles(); onCurrentChanged?.invoke(); Diag.log("profile switch '$id'")
    }
    fun deleteProfile(p: Profile) {
        if (p.id.isEmpty()) return
        tabs.filter { it.groupId == "p:${p.id}" }.forEach { it.session?.close() }
        tabs.removeAll { it.groupId == "p:${p.id}" }
        endOnce("profile deleted") { g -> tabs.none { it.id == g.tabId } }
        history.removeAll { it.profile == p.id }
        runtime.storageController.clearDataForSessionContext(p.id)
        profiles.remove(p)
        if (profiles.size == 1) profiles.clear()   // only Personal left = profiles off again
        if (profile == p.id) switchProfile("") else saveProfiles()
        save(); Diag.log("profile delete ${p.id}")
    }
    private val currentId = mutableStateMapOf<String, Long>()
    val bookmarks = mutableStateListOf<Bookmark>()
    val folders = mutableStateListOf<String>()
    val readingList = mutableStateListOf<Bookmark>()
    val history = mutableStateListOf<Visit>()
    val recentlyClosed = mutableStateListOf<Bookmark>()
    var readerTheme by mutableIntStateOf(prefs.getInt("readerTheme", 0).coerceIn(0, 2))   // Firefox: light/sepia/dark
    var readerFontType by mutableIntStateOf(prefs.getInt("readerFontType", 0))           // Firefox: sans-serif/serif
    var readerSize by mutableIntStateOf(prefs.getInt("readerSize", 3))                   // Firefox: 1..9, default 3
    var lockPrivate by mutableStateOf(prefs.getBoolean("lockPrivate", false))
    var privateIntroSeen by mutableStateOf(prefs.getBoolean("privateIntroSeen", false))
    var privateUnlocked by mutableStateOf(false)
    var showFavorites by mutableStateOf(prefs.getBoolean("showFavorites", true))
    var showPrivacy by mutableStateOf(prefs.getBoolean("showPrivacy", true))
    var showRecentlyClosed by mutableStateOf(prefs.getBoolean("showRecentlyClosed", true))
    var showNews by mutableStateOf(prefs.getBoolean("showNews", true))   // Start Page News (News.kt)
    var onboardingClosed by mutableStateOf(prefs.getBoolean("onboardingClosed", false))
    var foldersOnTop by mutableStateOf(prefs.getBoolean("foldersOnTop", true))
    var compactRows by mutableStateOf(prefs.getBoolean("compactRows", true))
    var trackersWeek by mutableIntStateOf(0)
    private val trackerDays = HashMap<String, Int>()

    /** UI hooks, set by BrowserScreen. */
    var onLinkLongPress: ((Tab, GeckoSession.ContentDelegate.ContextElement) -> Unit)? = null
    /** lastTouchFrac — where the last finger went down on the page, 0 = left edge .. 1 = right edge (set by the page view). */
    var lastTouchFrac = 0f
    var onPermissionAsk: ((PermissionAsk) -> Unit)? = null
    var onAndroidPermissions: ((Array<String>, (Boolean) -> Unit) -> Unit)? = null
    var onToast: ((String) -> Unit)? = null
    /** A .user.js link was opened: MainActivity shows "Add “name”?" (UserScripts.fetchAndOffer). */
    var onUserScriptOffer: ((UserScript) -> Unit)? = null
    /** Address-bar long-press > Voice Search: MainActivity starts Android's speech recognizer and loads the result. */
    var onVoiceSearch: (() -> Unit)? = null
    /** One-shot target for the NEXT Voice Search result: the tab overview "Search Tabs" mic sets it so the words fill that
     *  field instead of loading a page. MainActivity clears it on every result, cancel or launch failure. */
    var voiceInto: ((String) -> Unit)? = null
    var onCurrentChanged: (() -> Unit)? = null
    var onFullScreen: ((Tab, Boolean) -> Unit)? = null
    /** Website prompts (alert/confirm/text, <select>, file upload, date/time/color, login, auth, repost, pop-ups) —
     *  WebPrompts.kt (Kotlin port of Mozilla's geckoview_example BasicGeckoViewPrompt, drawn as glass alerts). */
    val prompt = WebPrompts(ctx as Activity)
    private val activity = ctx as Activity
    var firstComposites = 0                             // DBG/black: GeckoSession FIRST_PAINT count (reported on DBG/jank lines)
    var onScroll: ((Tab, Int) -> Unit)? = null           // page scroll Y -> bottom bar minimizes (iOS 26)
    var searchIntroSeen by mutableStateOf(prefs.getBoolean("searchIntroSeen", false))
    var moreTipSeen by mutableStateOf(prefs.getBoolean("moreTipSeen", false))   // first-page-load "View Bookmarks, Share Menu, and Open Tabs" tip (Menus.kt MoreTip)
    init {
        load()
        endOnceLeftovers()                                    // "Allow This Time" grants from before a restart end now
        runtime.setAutocompleteStorageDelegate(logins)   // saved passwords (encrypted on the phone)
        ReaderExt.install(runtime, this)                      // Firefox's reader view extension
        // Hide IP Address > Through Tor: start the built-in Tor (TorProxy.kt); Gecko already points at its SOCKS port
        if (prefs.getString("set:hideIp", "Off")?.startsWith("Through Tor") == true) TorProxy.start(ctx, ::torStatus)
        TintExt.install(runtime)                              // Allow Website Tinting colour reporter
        FpNoiseExt.install(runtime, fpPolicy)                 // Safari audio noise + Strongest WebRTC relay (live), FpNoiseExt.kt
        // fpReadyReload (user 2026-12-14): tabs restored before the fingerprint add-on was ready loaded without its page scripts
        // and per-visit profile; reload them once it is ready. Diag "fp-ready reload <host>".
        FpNoiseExt.onReady = { main.post {
            val l = wokeBeforeFpReady.toList(); wokeBeforeFpReady.clear()
            l.forEach { t -> t.session?.let { it.reload(); Diag.log("fp-ready reload ${t.host}") } }
        } }
        UserScripts.install(runtime, ctx)                     // Settings > User Scripts engine (UserScripts.kt)
        SiteSearchExt.install(runtime) { host, tmpl -> main.post { learnSiteTemplate(host, tmpl) } }   // Quick Website Search (OpenSearch)
        // Firefox add-ons (Settings > Extensions): ask before an install, then refresh the list
        runtime.webExtensionController.promptDelegate = object : org.mozilla.geckoview.WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(ext: org.mozilla.geckoview.WebExtension, permissions: Array<String>, origins: Array<String>,
                                                dataCollectionPermissions: Array<String>): GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse> {
                val r = GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse>()
                val what = buildList {
                    if (permissions.isNotEmpty()) add("use: " + permissions.take(6).joinToString(", "))
                    if (origins.isNotEmpty()) add("read and change data on " + (if (origins.any { it.contains("<all_urls>") || it.startsWith("*://*/") }) "all websites" else "${origins.size} website(s)"))
                }.joinToString("; ").ifBlank { "It doesn't ask for any extra access." }.let { if (it.startsWith("It")) it else "It will be able to $it." }
                main.post {
                    val ask = onExtensionAsk
                    if (ask == null) r.complete(org.mozilla.geckoview.WebExtension.PermissionPromptResponse(false, false, false))
                    else ask(ext.metaData.name ?: "this extension", what) { ok -> r.complete(org.mozilla.geckoview.WebExtension.PermissionPromptResponse(ok, false, false)) }
                }
                return r
            }
        }
        refreshExtensions()
        io.execute { ImageShare.cleanup(ctx) }                // Firefox clears its share cache on start
        // Full-screen video asking for landscape (screen.orientation.lock): geckoview_example ExampleOrientationDelegate.
        runtime.orientationController.delegate = object : OrientationController.OrientationDelegate {
            override fun onOrientationLock(aOrientation: Int): GeckoResult<AllowOrDeny> { activity.requestedOrientation = aOrientation; return GeckoResult.allow() }
            override fun onOrientationUnlock() { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        }
        if (tabsIn(home).isEmpty()) newTab(home, null)
    }

    // ---------------------------------------------------------------- tabs
    fun tabsIn(s: String): List<Tab> = tabs.filter { it.groupId == s }.sortedByDescending { it.pinned }
    val currentTab: Tab? get() = tabs.firstOrNull { it.id == currentId[space] } ?: tabsIn(space).lastOrNull()
    fun spaceName(s: String): String = when (s) {
        SPACE_PRIVATE -> "Private"
        home -> tabsIn(home).size.let { if (it == 1) "1 Tab" else "$it Tabs" }
        else -> groups.firstOrNull { it.id == s }?.name ?: ""
    }
    fun groupName(s: String): String? = groups.firstOrNull { it.id == s }?.name

    /** addTab — a tab opened from a link goes right after the tab it came from (user 2026-12-10 "make that tab right next to
     *  the tab you opened from"); without an opener in the same space it goes at the end, as before. */
    private fun addTab(t: Tab, opener: Tab?) {
        val i = opener?.takeIf { it.groupId == t.groupId }?.let { tabs.indexOf(it) } ?: -1
        if (i >= 0) tabs.add(i + 1, t) else tabs.add(t)
    }

    fun newTab(inSpace: String, url: String?, select: Boolean = true, opener: Tab? = null): Tab {
        val t = Tab(System.nanoTime(), inSpace, inSpace == SPACE_PRIVATE, null)
        t.openerId = opener?.id
        addTab(t, opener)
        if (url != null) load(t, url)
        if (select) select(t)
        save(); return t
    }

    fun select(t: Tab) {
        if (t.groupId != space) space = t.groupId
        currentId[t.groupId] = t.id; t.lastUsed = System.currentTimeMillis()
        tabs.forEach { it.session?.setActive(it === t) }
        onCurrentChanged?.invoke()
    }

    /** Closes [t]. Closing the last tab of a named Tab Group deletes that group (user request 2026-12-09) and returns
     *  false; returns true only if a fresh Start Page had to be made in a named group (no longer happens, kept for callers). */
    fun closeTab(t: Tab): Boolean {
        var refilled = false
        if (!t.private && t.url != null) {
            recentlyClosed.add(0, Bookmark(System.nanoTime(), t.title.ifBlank { t.host }, t.url!!, ""))
            while (recentlyClosed.size > 10) recentlyClosed.removeAt(recentlyClosed.lastIndex)
        }
        ReaderExt.detach(t); TintExt.detach(t)
        t.session?.close(); t.session = null
        if (!t.private) io.execute { File(thumbDir, "${t.id}.jpg").delete() }
        val wasCurrent = currentTab === t
        tabs.remove(t)
        endOnce("tab closed") { it.tabId == t.id }
        // closing the LAST tab of a named Tab Group deletes the whole group (user 2026-12-09: "Delete a tab group also by
        // just closing the last tab in it"); deleteGroup moves back to the normal tabs if this group was showing
        if (groupName(t.groupId) != null && tabsIn(t.groupId).isEmpty()) { deleteGroup(t.groupId); currentTab?.let { select(it) }; save(); return false }
        if (wasCurrent) {
            val rest = tabsIn(t.groupId)
            if (rest.isNotEmpty()) select(rest.maxBy { it.lastUsed })
            else if (t.groupId != SPACE_PRIVATE) { newTab(t.groupId, null); refilled = groupName(t.groupId) != null }
            else { currentId.remove(SPACE_PRIVATE); onCurrentChanged?.invoke() }
        }
        save()
        return refilled
    }

    /** Back (system Back and every on-screen Back button): page history first; with none left, a tab that was opened
     *  from another still-open tab closes and that tab comes back (iOS Safari; user 2026-12-10 "back all the way out
     *  past where it had history it should close the tab and go back to the tab that it was created from"). */
    fun opener(t: Tab?): Tab? = t?.openerId?.let { id -> tabs.firstOrNull { it.id == id && it !== t } }
    fun canGoBack(t: Tab?): Boolean = t != null && (t.canBack || opener(t) != null)
    fun goBack(t: Tab?): Boolean {
        if (t == null) return false
        if (t.canBack) { t.session?.goBack(); return true }
        val o = opener(t) ?: return false
        val before = tabs.size
        closeTab(t); select(o); save()
        // logged AFTER the close, so it shows the result: child gone, one tab fewer, opener selected (CI uitest t_tabback)
        Diag.log("back closed tab: tabs $before->${tabs.size} childGone=${tabs.none { it === t }} openerSelected=${currentTab === o}")
        return true
    }

    /** Swipe on the address bar: +1 = next tab, -1 = previous tab, within the current space. */
    fun switchBy(dir: Int) {
        val list = tabsIn(space); val cur = currentTab ?: return
        val i = list.indexOf(cur) + dir
        if (i in list.indices) select(list[i])
    }
    /** Tab a bar swipe in [dir] would switch to (same rule as switchBy), or null at the end of the list. */
    fun neighbour(dir: Int): Tab? {
        val list = tabsIn(space); val cur = currentTab ?: return null
        return list.getOrNull(list.indexOf(cur) + dir)
    }

    fun moveToGroup(t: Tab, groupId: String) { t.groupId = groupId; select(t); save() }

    fun createGroup(name: String): Group = Group("g" + System.nanoTime(), name.ifBlank { "Untitled" }).also { groups.add(it); save() }
    fun renameGroup(id: String, name: String) { groups.firstOrNull { it.id == id }?.name = name; save() }
    fun deleteGroup(id: String) {
        tabsIn(id).forEach { it.session?.close() }
        tabs.removeAll { it.groupId == id }; groups.removeAll { it.id == id }
        endOnce("tab group deleted") { g -> tabs.none { it.id == g.tabId } }
        if (space == id) { space = home; if (tabsIn(home).isEmpty()) newTab(home, null) }
        save()
    }

    /** moveTab — drag-to-reorder in the tab overview: puts [t] where [over] is (after it when moving down, before it when
     *  moving up) in the one shared tab list; callers save() once the drag ends. */
    fun moveTab(t: Tab, over: Tab) {
        val from = tabs.indexOf(t); val to = tabs.indexOf(over)
        if (from < 0 || to < 0 || from == to) return
        tabs.removeAt(from); tabs.add(to, t)
    }

    fun arrange(byTitle: Boolean) {
        val inSpace = tabsIn(space); tabs.removeAll(inSpace)
        tabs.addAll(if (byTitle) inSpace.sortedBy { it.title.lowercase() } else inSpace.sortedBy { it.host })
        save()
    }

    // ---------------------------------------------------------------- loading
    fun load(t: Tab, input: String) {
        val url = toUrl(input, t.private)
        t.url = url; t.reader = false
        val s = ensureSession(t)
        s.loadUri(url)
        if (!t.private) save()
    }

    // ---------------------------------------------------------------- history autofill (Search.kt onQueryEdit / Top Hit)
    /** frecency — Firefox's current page score: each of the last 10 visits counts 100 x 0.5^(age / 30 days)
     *  (StaticPrefList places.frecency.pages.halfLifeDays = 30, numSampledVisits = 10; the older bucket scheme 100/70/50/30/10
     *  is in browser/components/urlbar/docs/ranking-legacy.md). So a site visited often and lately ranks first. */
    fun frecency(v: Visit, now: Long = System.currentTimeMillis()): Double =
        v.visits.take(10).sumOf { 100.0 * Math.pow(0.5, (now - it).coerceAtLeast(0L) / 86_400_000.0 / 30.0) }

    /** autofillHost — the domain to complete inline for [typed] (Firefox InlineAutocompleteEditText model: only a
     *  domain prefix, no space, no "/"). Scores add up per domain over this profile's history; a bookmarked domain gets
     *  +75 (our stand-in for Firefox's bookmarkVisitBonus 75). "www." stays only if the user typed it. null = no match. */
    fun autofillHost(typed: String): String? {
        val t = typed.trim().lowercase()
        if (t.isEmpty() || t.contains(' ') || t.contains('/')) return null
        val www = t.startsWith("www.")
        val now = System.currentTimeMillis()
        val score = HashMap<String, Double>()
        history.filter { it.profile == profile }.forEach { v -> hostOf(v.url).takeIf { it.isNotBlank() }?.let { h -> score[h] = (score[h] ?: 0.0) + frecency(v, now) } }
        bookmarks.forEach { bm -> hostOf(bm.url).takeIf { it.isNotBlank() }?.let { h -> score[h] = (score[h] ?: 0.0) + 75.0 } }
        val best = score.entries.filter { (h, _) -> (if (www) "www.$h" else h).startsWith(t) }.maxByOrNull { it.value }?.key ?: return null
        return if (www) "www.$best" else best
    }

    fun toUrl(input: String, private: Boolean = space == SPACE_PRIVATE): String {
        val s = input.trim()
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(s) || s.startsWith("about:")) return s
        if (!s.contains(' ') && Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(:\\d+)?(/.*)?$").matches(s)) return "https://$s"
        // a search: remember it for Settings > Show Recent Searches (never in Private Browsing)
        if (!private) { recentSearches.remove(s); recentSearches.add(0, s); while (recentSearches.size > 20) recentSearches.removeAt(recentSearches.lastIndex)
            prefs.edit().putString("recentSearches", JSONArray(recentSearches.toList()).toString()).apply() }
        // Settings > Search Engine; "Also Use in Private Browsing" off -> Private Browsing uses Private Search Engine
        return engineUrl(engineFor(private), URLEncoder.encode(s, "UTF-8"))
    }

    /** Searches typed into the address field (newest first, max 20), shown by Search.kt when Show Recent Searches is on. */
    val recentSearches by lazy {   // lazy: toUrl can run from the init block, before this line's initializer would
        mutableStateListOf<String>().apply {
            runCatching { JSONArray(prefs.getString("recentSearches", "[]")).let { a -> for (i in 0 until a.length()) add(a.getString(i)) } }
        }
    }

    /** Purpose: retain GeckoView's own acquired display for page-only glass screenshots (GlassSession).
     * Invocation: load/wake and window.open, including private/restored tabs. Contract: settings/delegates/open order
     * stay unchanged; extension popup/preview sessions are not glass sources. Verification: exact 162 API checked;
     * compilation and real page/IME/accessibility use run through CI and the phone. */
    fun ensureSession(t: Tab, open: Boolean = true): GeckoSession {
        t.session?.let { return it }
        val settings = GeckoSessionSettings.Builder()
            // Gecko's Android classifier also requires this per-session gate (including restored/new-window tabs).
            .useTrackingProtection(true)
            // Profiles: each non-Personal profile has its own cookie jar / storage / cache (GeckoView session context)
            .apply { profileOfSpace(t.groupId).takeIf { it.isNotEmpty() }?.let { contextId(it) } }
            .usePrivateMode(t.private)
            .userAgentMode(if (t.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (t.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build()
        val s = GlassSession(settings)
        wire(t, s)
        if (open) s.open(runtime)
        t.session = s
        return s
    }

    private fun wire(t: Tab, s: GeckoSession) {
        extensions.forEach { hookSession(t, s, it) }      // add-on per-tab buttons / tabs.update / tabs.remove
        // Purpose: bind DNS consent to one failed navigation, never an arbitrary website-supplied action.
        // Invocation: Quad9 error page Continue Anyway. Contract: consume a random token with a user gesture;
        // navigation invalidates it, and a delayed action cannot affect a replaced session. See Quad9Dns.
        // Verification: source/API and syntax checks; phone click path requires the CI-built app.
        var dnsWarning: Quad9Dns.Warning? = null
        s.setNavigationDelegate(object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                if (url == null || url.startsWith("data:")) return
                if (url.startsWith(ERROR_PAGE)) return                // Firefox error page: keep the failed address in the bar
                val reader = ReaderExt.isReaderUrl(url)
                if (url.startsWith("moz-extension:")) Diag.log("reader loc reader=$reader base=${ReaderExt.baseUrl} url=${url.take(120)}")
                t.reader = reader
                val page = ReaderExt.articleUrl(url) ?: url       // Reader pages keep the article's address
                val newHost = hostOf(page) != t.host
                // "Allow This Time" lasts while the tab stays on that website (Chrome: until the page is navigated away from)
                if (newHost) endOnce("tab left the website") { it.tabId == t.id && it.pageHost != hostOf(page) }
                t.url = page
                if (!reader) { t.readerable = false; t.blockedHosts.clear(); t.blocked = 0 }
                // Website Settings > Request Desktop Website is per site: apply it whenever we arrive on that site.
                if (!reader && newHost) { val want = site(hostOf(page), "desktop", "no") == "yes"; if (want != t.desktop) setDesktop(t, want) }
                if (!t.private) { save(); learnSiteSearch(page) }
            }
            // De-AMP (Brave "Auto-redirect AMP pages", user 2026-12-09 "all Brave stuff"; on with Prevent Cross-Site Tracking):
            // an AMP cache / Google AMP viewer address is turned into the publisher's own page before anything loads.
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                if (request.uri.startsWith(Quad9Dns.ACTION_PREFIX)) {
                    val warning = dnsWarning
                    if (warning != null && request.uri.removeSuffix("?") == warning.action && request.hasUserGesture) main.post {
                        if (dnsWarning === warning && t.session === session) {
                            dnsWarning = null
                            Quad9Dns.continueAnyway(runtime, warning)
                            session.loadUri(warning.uri)
                        }
                    } else Diag.log("quad9 continue ignored gesture=${request.hasUserGesture} warning=${warning != null}")
                    return GeckoResult.deny()
                }
                if (!request.uri.startsWith(ERROR_PAGE)) {
                    if (dnsWarning?.uri == request.uri) Diag.log("quad9 retry private=${t.private}")
                    dnsWarning = null
                }
                // userScriptLink — Greasy Fork "Install" and other .user.js links: offer to add it (UserScripts.kt)
                val path = runCatching { Uri.parse(request.uri).path ?: "" }.getOrDefault("")
                if ((request.uri.startsWith("https://") || request.uri.startsWith("http://")) && path.endsWith(".user.js")) {
                    main.post { UserScripts.fetchAndOffer(request.uri, { s -> onUserScriptOffer?.invoke(s) }, { m -> onToast?.invoke(m) }, t.private) }
                    return GeckoResult.deny()
                }
                // openInApp — a tapped link that an installed app handles opens that app (see openInApp above)
                openInApp(ctx, request, t.private) { m -> onToast?.invoke(m) }?.let { next ->
                    if (next.isNotEmpty()) main.post { session.loadUri(next) }
                    return GeckoResult.deny()
                }
                // quickWebsiteSearchFallback — a site search the user started (form submit) is learned here, before the site
                // redirects (Wikipedia answers /w/index.php?search=einstein with a 302 to /wiki/Einstein, so onLocationChange
                // never sees the search address). Safari Mobile learns a site after one search on it (ctrl.blog 2014).
                if (request.hasUserGesture && !request.isRedirect && !t.private) main.post { learnSiteSearch(request.uri) }
                val real = if (prefs.getBoolean("set:preventTracking", true) && prefs.getBoolean("set:deAmp", true)) deAmp(request.uri) else null
                if (real == null) return GeckoResult.allow()
                Diag.log("deAmp ${hostOf(request.uri)} -> ${hostOf(real)}")
                main.post { session.loadUri(real) }
                return GeckoResult.deny()
            }
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { t.canBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { t.canForward = canGoForward }
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                // target=_blank / window.open: new tab in the same space; GeckoView opens the returned (unopened) session.
                // linkNewTab — placed right after this tab; Settings > Tabs > Open Links "In Background" keeps this tab
                // showing and says so in a short toast (otherwise a tap on such a link would look like nothing happened).
                val nt = Tab(System.nanoTime(), t.groupId, t.private, uri)
                nt.openerId = t.id
                addTab(nt, t)
                val ns = ensureSession(nt, open = false)
                val bg = openLinksInBackground
                if (bg) onToast?.invoke("Opened in a new tab") else select(nt)
                Diag.log("link newTab background=$bg at=${tabs.indexOf(nt)} opener=${tabs.indexOf(t)}")
                return GeckoResult.fromValue(ns)
            }
            // Failed page loads show FIREFOX'S OWN error page (android-components browser-errorpages, copied into
            // errorpages/ with its strings in every language, images and script), as Firefox's GeckoEngineSession does.
            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String> {
                dnsWarning = Quad9Dns.warning(uri, error, t.private)
                dnsWarning?.let { return GeckoResult.fromValue(Quad9Dns.page(ctx, it)) }
                Diag.log("load error ${error.category}/${error.code} on ${hostOf(uri)}")
                val type = GeckoErrors.geckoErrorToErrorType(error.code)
                return GeckoResult.fromValue(ErrorPages.createUrlEncodedErrorPage(ctx, type, uri, isPrivate = t.private))
            }
        })
        s.setProgressDelegate(object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) { t.loading = true; t.progress = 5 }
            override fun onPageStop(session: GeckoSession, success: Boolean) { t.loading = false; t.progress = 100; if (!t.reader) ReaderExt.recheck(t) }
            override fun onProgressChange(session: GeckoSession, progress: Int) { t.progress = progress }
            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) { t.state = sessionState }
            override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) { t.secure = securityInfo }
        })
        s.setContentDelegate(object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { t.title = title ?: "" }
            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement) {
                if (element.linkUri != null || element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE) onLinkLongPress?.invoke(t, element)
            }
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) { saveDownload(response) }
            override fun onCloseRequest(session: GeckoSession) { closeTab(t) }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { onFullScreen?.invoke(t, fullScreen) }
            // DBG/black: counted, not logged per call — phone log 17:01Z showed 30-60 calls/s while painting (flooded Diag)
            // Gecko clears draw observers on compositor detach; re-arm glass outside its callback-list iteration.
            override fun onFirstComposite(session: GeckoSession) { firstComposites++; (session as? GlassSession)?.glassFirstComposite?.invoke() }
            override fun onFirstContentfulPaint(session: GeckoSession) { t.contentPaints++ }
            override fun onPaintStatusReset(session: GeckoSession) { Diag.log("DBG/black paintReset ${t.host} cur=${t === currentTab}") }
            override fun onCrash(session: GeckoSession) { recover(t, "crash") }
            override fun onKill(session: GeckoSession) { recover(t, "kill") }
            // From Mozilla's geckoview_example (GeckoViewActivity.ExampleContentDelegate): "page is slow" Wait / Stop
            // dialog, and pages that ask to draw under the camera cutout (viewport-fit=cover).
            private var slowAlert = false
            override fun onSlowScript(session: GeckoSession, scriptFileName: String): GeckoResult<SlowScriptResponse>? {
                val r = GeckoResult<SlowScriptResponse>()
                if (!slowAlert) { slowAlert = true; prompt.onSlowScriptPrompt(session, ctx.getString(R.string.slow_script), r) }
                return r.then { v -> slowAlert = false; GeckoResult.fromValue(v) }
            }
            override fun onMetaViewportFitChange(session: GeckoSession, viewportFit: String) {
                if (Build.VERSION.SDK_INT < 28) return
                val lp = activity.window.attributes
                lp.layoutInDisplayCutoutMode = when (viewportFit) {
                    "cover" -> android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    "contain" -> android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
                    else -> android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
                activity.window.attributes = lp
            }
        })
        s.setContentBlockingDelegate(object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                val h = hostOf(event.uri)
                main.post {
                    if (h.isNotBlank() && h !in t.blockedHosts) {
                        t.blockedHosts.add(h); t.blocked = t.blockedHosts.size; if (!t.private) countTracker()
                        Diag.log("contentBlocked host=$h")   // once per tracker host per page: shows what the lists stopped
                    }
                }
            }
        })
        s.setHistoryDelegate(object : GeckoSession.HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
                // Firefox GeckoEngineSession.onVisited: never private visits, iframes, or error pages.
                if ((flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL) == 0 ||
                    (flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR) != 0) return GeckoResult.fromValue(false)
                if (t.private || url.startsWith("data:") || url.startsWith("about:") || url.startsWith("moz-extension:") || url.startsWith("resource:")) return GeckoResult.fromValue(false)
                main.post {
                    // keep this URL's earlier visit times (up to 10) so often-visited sites rank first in autofill
                    val prev = history.firstOrNull { it.url == url }
                    history.removeAll { it.url == url }
                    val now = System.currentTimeMillis()
                    history.add(0, Visit(t.title.ifBlank { hostOf(url) }, url, now, profileOfSpace(t.groupId), (listOf(now) + (prev?.visits ?: emptyList())).take(10)))
                    while (history.size > 300) history.removeAt(history.lastIndex)
                    save()
                }
                return GeckoResult.fromValue(true)
            }
            // Tab back/forward list changed: keep the entries before the current one for the long-press Back popover.
            override fun onHistoryStateChange(session: GeckoSession, historyList: GeckoSession.HistoryDelegate.HistoryList) {
                val cur = historyList.currentIndex
                val items = (0 until cur.coerceAtMost(historyList.size)).map { i ->
                    val h = historyList[i]; HistEntry(h.title.ifBlank { hostOf(h.uri) }, h.uri, i)
                }
                main.post { t.backList.clear(); t.backList.addAll(items) }
            }
            // Visited-link colouring (geckoview_example ExampleHistoryDelegate.getVisited), backed by our History list.
            override fun getVisited(session: GeckoSession, urls: Array<out String>): GeckoResult<BooleanArray>? {
                if (t.private) return GeckoResult.fromValue(BooleanArray(urls.size))
                val seen = history.map { it.url }.toHashSet()
                return GeckoResult.fromValue(BooleanArray(urls.size) { seen.contains(urls[it]) })
            }
        })
        s.setPromptDelegate(prompt)
        // selection menu: the iOS bar (SelectionBar.kt via onSelection) when Settings > "iOS Text Selection Bar" is on,
        // otherwise Gecko's stock Android floating toolbar (BasicSelectionActionDelegate). Hide is sent to both.
        val basicSel = BasicSelectionActionDelegate(activity)
        s.setSelectionActionDelegate(object : GeckoSession.SelectionActionDelegate {
            override fun onShowActionRequest(session: GeckoSession, selection: GeckoSession.SelectionActionDelegate.Selection) {
                if (iosSelectionBar && onSelection != null) onSelection?.invoke(session, selection)
                else basicSel.onShowActionRequest(session, selection)
            }
            override fun onHideAction(session: GeckoSession, reason: Int) {
                onSelection?.invoke(session, null); basicSel.onHideAction(session, reason)
            }
            override fun onShowClipboardPermissionRequest(session: GeckoSession, permission: GeckoSession.SelectionActionDelegate.ClipboardPermission) =
                basicSel.onShowClipboardPermissionRequest(session, permission)
            override fun onDismissClipboardPermissionRequest(session: GeckoSession) = basicSel.onDismissClipboardPermissionRequest(session)
        })
        ReaderExt.attach(t, s)
        TintExt.attach(t, s)
        s.setScrollDelegate(object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) { onScroll?.invoke(t, scrollY) }
        })
        s.setPermissionDelegate(object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: GeckoSession.PermissionDelegate.Callback) {
                val p = permissions ?: return callback.grant()
                val ask = onAndroidPermissions ?: return callback.reject()
                ask(arrayOf(*p)) { ok -> if (ok) callback.grant() else callback.reject() }
            }
            override fun onContentPermissionRequest(session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>? {
                val allow = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                val deny = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                return when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> {
                        val host = hostOf(perm.uri)
                        val r = GeckoResult<Int>()
                        decide(t, host, "location", "Location", perm) { ok -> r.complete(if (ok) allow else deny) }
                        r
                    }
                    // autoPlay — Settings for Websites > Auto-Play (site value, else the default, else "stop" = Safari's
                    // "Stop Media with Sound": silent video may play, video with sound may not)
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                        GeckoResult.fromValue(if (site(hostOf(perm.uri), "autoplay", "stop") == "never") deny else allow)
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                        GeckoResult.fromValue(if (site(hostOf(perm.uri), "autoplay", "stop") == "all") allow else deny)
                    // The remaining types as geckoview_example's ExamplePermissionDelegate: ask the user for storage,
                    // cross-site cookie access, protected-video (DRM) and VR; anything else is denied.
                    // Site notifications stay off: iOS Safari only allows them for Home Screen web apps.
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                    GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_XR,
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> {
                        val (key, label) = when (perm.permission) {
                            // GeckoView docs: LOCAL_NETWORK = devices on your network; LOCAL_DEVICE = loopback (this phone)
                            GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "localnet" to "Local Network"
                            GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> "loopback" to "Apps on This Phone"
                            GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "storage" to "Device Storage"
                            GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> "cookies" to "Cookies and Website Data"
                            GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "drm" to "Protected Media Playback"
                            else -> "xr" to "Virtual Reality"
                        }
                        val r = GeckoResult<Int>()
                        decide(t, hostOf(perm.uri), key, label, perm) { ok -> r.complete(if (ok) allow else deny) }
                        r
                    }
                    else -> GeckoResult.fromValue(deny)
                }
            }
            override fun onMediaPermissionRequest(
                session: GeckoSession, uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?, audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback
            ) {
                // geckoview_example: if Android's camera/mic permission was refused, the site gets a refusal straight away.
                if ((audio != null && ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) ||
                    (video != null && ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED)) {
                    callback.reject(); return
                }
                val host = hostOf(uri)
                val v = video?.firstOrNull(); val a = audio?.firstOrNull()
                val key = if (v != null) "camera" else "microphone"
                decide(t, host, key, if (v != null) "Camera" else "Microphone", null) { ok -> if (ok) callback.grant(v, a) else callback.reject() }
            }
        })
    }

    private fun recover(t: Tab, why: String) {
        Diag.log("content process $why on ${t.host}")
        main.post {
            // Firefox (CrashMiddleware) keeps the crashed tab's last session state and rebuilds the tab from it.
            ReaderExt.detach(t); TintExt.detach(t)
            t.session?.close(); t.session = null
            wake(t)
        }
    }

    // ---------------------------------------------------------------- site settings (Website Settings)
    /** Per-site value; a site with none falls back to the Settings > "Settings for Websites" default
     *  ("siteDefault:<key>", Settings.kt WebDefaultPage), then to [def]. */
    fun site(host: String, key: String, def: String = "ask"): String =
        prefs.getString("site:$host:$key", null) ?: prefs.getString("siteDefault:$key", null) ?: def
    fun setSite(host: String, key: String, value: String) {
        prefs.edit().putString("site:$host:$key", value).apply()
        // GeckoView stores content-permission answers itself and never asks again (GeckoView docs, "Working with Site
        // Permissions"), so a Website Settings change must also go into Gecko's store, as Firefox does via
        // StorageController.setPermission. Camera/microphone are media permissions Gecko does not store.
        if (key == "location") {
            val v = when (value) {
                "allow" -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                "deny" -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT
            }
            runtime.storageController.allPermissions.accept({ list ->
                list?.filter { it.permission == GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION && hostOf(it.uri) == host }
                    ?.forEach { runtime.storageController.setPermission(it, v) }
            }, { e -> Diag.log("setPermission: $e") })
        }
    }

    /** decide — a site's saved answer, else the "Would Like to Use" alert, whose answer is now saved per website (user
     *  2026-12-10: "things like this should save your choice per website"). Normal tabs write it to Website Settings
     *  (prefs "site:<host>:<key>", listed under each permission's page in Settings); Private Browsing keeps it in memory
     *  only until the app closes, as Firefox gives private-window permissions session expiry, so a private visit leaves
     *  no website name on disk. The diag line names the permission and answer, never the website. */
    private fun decide(t: Tab, host: String, key: String, label: String, perm: GeckoSession.PermissionDelegate.ContentPermission?, done: (Boolean) -> Unit) {
        val inPrivate = t.private
        main.post {
            // an "Allow This Time" grant still running in this tab answers yes without asking again (camera and microphone
            // come here on every use; for the other kinds Gecko does not ask while its stored allow stands)
            if (onceGrants.any { it.tabId == t.id && it.host == host && it.key == key }) { done(true); return@post }
            when ((if (inPrivate) privateAnswers["$host:$key"] else null) ?: site(host, key)) {
                "allow" -> done(true)
                "deny" -> done(false)
                else -> onPermissionAsk?.invoke(PermissionAsk(host, label) { a ->
                    if (a == PermAnswer.ONCE) {
                        // "Allow This Time": not saved in Website Settings; endOnce puts Gecko's own stored copy back to ask
                        onceGrants.add(OnceGrant(t.id, t.host, host, key, perm?.permission ?: -1, perm?.uri ?: "", perm?.thirdPartyOrigin, inPrivate))
                        saveOnce()
                        Diag.log("permission $key allowed this time only, until the tab leaves the website or closes")
                        done(true)
                    } else {
                        val ok = a == PermAnswer.ALLOW
                        val answer = if (ok) "allow" else "deny"
                        if (inPrivate) privateAnswers["$host:$key"] = answer else setSite(host, key, answer)
                        Diag.log("permission $key answered $answer, remembered ${if (inPrivate) "for this private session" else "in Website Settings"}")
                        done(ok)
                    }
                }) ?: done(false)
            }
        }
    }
    /** privateAnswers — Private Browsing permission answers ("<host>:<key>" -> allow/deny), memory only. */
    private val privateAnswers = HashMap<String, String>()

    /** OnceGrant — one "Allow This Time" answer (user 2026-12-10 "can we also add allow this time"). It lasts while tab
     *  [tabId] stays on [pageHost] and ends when that tab goes to another website or closes, or when the app restarts:
     *  Chrome's one-time permission ends when the page is closed or navigated away from, "This includes closing Chrome"
     *  (developer.chrome.com/blog/one-time-permissions). [permission]/[uri]/[thirdParty] come from Gecko's request;
     *  -1 = camera/microphone, which Gecko does not store. */
    private class OnceGrant(val tabId: Long, val pageHost: String, val host: String, val key: String,
                            val permission: Int, val uri: String, val thirdParty: String?, val priv: Boolean) {
        /** Gecko's stored entry for this grant: storage access is stored as "3rdPartyFrameStorage^<origin>" (GeckoView's
         *  ContentPermission reads it back as STORAGE_ACCESS + thirdPartyOrigin), every other kind on the page address. */
        fun matches(p: GeckoSession.PermissionDelegate.ContentPermission): Boolean =
            p.permission == permission && p.privateMode == priv &&
                (if (permission == GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS)
                    thirdParty != null && (p.thirdPartyOrigin == thirdParty || hostOf(p.thirdPartyOrigin) == hostOf(thirdParty))
                else hostOf(uri).isNotEmpty() && hostOf(p.uri) == hostOf(uri))
    }
    private val onceGrants = mutableListOf<OnceGrant>()

    /** endOnce — ends the one-time grants [which] picks. GeckoViewPermission.sys.mjs stores every content-permission
     *  answer with EXPIRE_NEVER, so the ended ones go back to "ask" (VALUE_PROMPT) in Gecko's store, as setSite does. */
    private fun endOnce(why: String, which: (OnceGrant) -> Boolean) {
        val gone = onceGrants.filter(which)
        if (gone.isEmpty()) return
        onceGrants.removeAll(gone); saveOnce()
        Diag.log("permission one-time grants ended ($why): ${gone.joinToString { it.key }}")
        resetGecko(gone, why)
    }

    /** resetGecko — puts Gecko's stored entries for [list] back to VALUE_PROMPT. getAllPermissions must run on the main
     *  thread (StorageController @HandlerThread); events sent before Gecko is up are queued until it is. */
    private fun resetGecko(list: List<OnceGrant>, why: String) {
        val stored = list.filter { it.permission >= 0 }
        if (stored.isEmpty()) return
        runtime.storageController.allPermissions.accept({ all ->
            val hits = all.orEmpty().filter { p -> stored.any { it.matches(p) } }
            hits.forEach { runtime.storageController.setPermission(it, GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT) }
            Diag.log("permission one-time reset ($why): ${hits.size} stored Gecko entries back to ask for ${stored.size} grant(s)")
        }, { e -> Diag.log("permission one-time reset failed ($why): $e") })
    }

    /** saveOnce — normal-tab one-time grants are kept in prefs so that after the app was killed endOnceLeftovers can
     *  still put them back to ask; private ones stay in memory only, like privateAnswers. */
    private fun saveOnce() {
        val a = JSONArray()
        onceGrants.filter { !it.priv && it.permission >= 0 }.forEach { a.put(JSONObject().put("p", it.permission).put("u", it.uri).put("t", it.thirdParty ?: "")) }
        prefs.edit().putString("onceGrants", a.toString()).apply()
    }

    /** endOnceLeftovers — at start-up, one-time grants still in prefs (app was closed or killed) end. */
    private fun endOnceLeftovers() {
        val s = prefs.getString("onceGrants", null) ?: return
        prefs.edit().remove("onceGrants").apply()
        val a = try { JSONArray(s) } catch (_: Exception) { return }
        val left = (0 until a.length()).map { a.getJSONObject(it) }
            .map { o -> OnceGrant(0, "", "", "", o.optInt("p", -1), o.optString("u"), o.optString("t").ifEmpty { null }, false) }
        if (left.isNotEmpty()) resetGecko(left, "app restarted")
    }

    fun setDesktop(t: Tab, on: Boolean) {
        t.desktop = on
        val s = t.session ?: return
        s.settings.setUserAgentMode(if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        s.settings.setViewportMode(if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        s.reload()
    }

    // ---------------------------------------------------------------- Firefox extensions (add-ons, Settings > Extensions)
    /** Installed add-ons (built-ins like our Reader helper are hidden). Filled by refreshExtensions(). */
    val extensions = mutableStateListOf<org.mozilla.geckoview.WebExtension>()
    /** Install confirmation: (name, what it can do, answer). Set by MainActivity -> iOS-style alert. */
    var onExtensionAsk: ((String, String, (Boolean) -> Unit) -> Unit)? = null
    fun refreshExtensions() {
        runtime.webExtensionController.list().accept({ l -> main.post {
            extensions.clear(); l?.filter { !it.isBuiltIn }?.let { extensions.addAll(it) }
            Diag.log("extensions: " + extensions.joinToString { "${it.id} '${it.metaData.name}' on=${it.metaData.enabled}" })
            extensions.forEach { hookActions(it) }
            val on = extensions.filter { it.metaData.enabled }.map { it.id }.toSet()
            extActions.keys.toList().filter { it !in on }.forEach { extActions.remove(it) }   // disabled / removed add-ons
        } }, { e -> Diag.log("ext list: $e") })
    }
    /** extensionButtons — each add-on's toolbar button (WebExtension browserAction / pageAction: title, icon, badge,
     *  enabled), keyed by add-on id; listed in the Page Menu (Menus.kt ExtActionRow). GeckoView sends the default action as
     *  soon as the delegate is set ("This delegate will receive the default action when registered", ActionDelegate doc). */
    val extActions = androidx.compose.runtime.mutableStateMapOf<String, Pair<org.mozilla.geckoview.WebExtension, org.mozilla.geckoview.WebExtension.Action>>()
    /** Shows an add-on popup or options page: (title, OPEN GeckoSession) -> MainActivity -> Ui.extPopup (ExtensionPopupSheet). */
    var onExtensionPopup: ((String, GeckoSession) -> Unit)? = null
    /** extensionActions — wires an add-on's button + popup. GeckoView 162 WebExtension.Action.openPopup (source read
     *  2026-12-10) only calls setIsExtensionPopup(true) + loadUri(popupUri) on the session we return and never opens it, so
     *  the popup gets an already OPEN session (Firefox's engine-gecko GeckoWebExtension.onTogglePopup returns its opened
     *  GeckoEngineSession the same way). Private tabs get a private popup (Mozilla bug 1748526).
     *  extensionTabs — tabs.create / runtime.openOptionsPage (TabDelegate, here) and per-tab button changes, tabs.update,
     *  tabs.remove (hookSession, per tab session). */
    private fun hookActions(e: org.mozilla.geckoview.WebExtension) {
        e.setTabDelegate(object : org.mozilla.geckoview.WebExtension.TabDelegate {
            // tabs.create: GeckoView 162 opens the session we return itself and throws if it is already open
            // (WebExtensionController.lambda$newTab$0 checks isOpen, bytecode read 2026-12-14), so it stays unopened here.
            override fun onNewTab(ext: org.mozilla.geckoview.WebExtension, d: org.mozilla.geckoview.WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                val opener = currentTab
                val nt = Tab(System.nanoTime(), opener?.groupId ?: space, opener?.private == true, d.url)
                addTab(nt, opener)
                val ns = ensureSession(nt, open = false)
                if (d.active != false) select(nt)
                save()
                Diag.log("ext newTab '${ext.metaData.name}' active=${d.active} ${hostOf(d.url)}")
                return GeckoResult.fromValue(ns)
            }
            // runtime.openOptionsPage with options_ui.open_in_tab = false: same sheet as Settings > Extensions > Extension Settings
            override fun onOpenOptionsPage(ext: org.mozilla.geckoview.WebExtension) {
                val url = ext.metaData.optionsPageUrl ?: run { Diag.log("ext options '${ext.id}': no options page"); return }
                openExtPopup(ext.metaData.name ?: ext.id, url)
            }
        })
        tabs.forEach { t -> t.session?.let { hookSession(t, it, e) } }
        e.setActionDelegate(object : org.mozilla.geckoview.WebExtension.ActionDelegate {
            override fun onBrowserAction(ext: org.mozilla.geckoview.WebExtension, session: GeckoSession?, action: org.mozilla.geckoview.WebExtension.Action) { extActions[ext.id] = ext to action }
            override fun onPageAction(ext: org.mozilla.geckoview.WebExtension, session: GeckoSession?, action: org.mozilla.geckoview.WebExtension.Action) { extActions[ext.id] = ext to action }
            override fun onTogglePopup(ext: org.mozilla.geckoview.WebExtension, action: org.mozilla.geckoview.WebExtension.Action): GeckoResult<GeckoSession>? =
                openExtPopup(ext.metaData.name ?: ext.id)
            override fun onOpenPopup(ext: org.mozilla.geckoview.WebExtension, action: org.mozilla.geckoview.WebExtension.Action): GeckoResult<GeckoSession>? =
                openExtPopup(ext.metaData.name ?: ext.id)
        })
    }
    /** hookSession — one add-on on one tab: its button changed for this tab only (stored in Tab.extActions), tabs.update
     *  (selects the tab when asked; GeckoView loads any new address itself after ALLOW) and tabs.remove (we close the tab
     *  and answer ALLOW, as the SessionTabDelegate javadoc requires). Called from wire() and when an add-on is listed. */
    private fun hookSession(t: Tab, s: GeckoSession, e: org.mozilla.geckoview.WebExtension) {
        val c = s.webExtensionController
        c.setActionDelegate(e, object : org.mozilla.geckoview.WebExtension.ActionDelegate {
            override fun onBrowserAction(ext: org.mozilla.geckoview.WebExtension, session: GeckoSession?, action: org.mozilla.geckoview.WebExtension.Action) { t.extActions[ext.id] = action }
            override fun onPageAction(ext: org.mozilla.geckoview.WebExtension, session: GeckoSession?, action: org.mozilla.geckoview.WebExtension.Action) { t.extActions[ext.id] = action }
        })
        c.setTabDelegate(e, object : org.mozilla.geckoview.WebExtension.SessionTabDelegate {
            override fun onUpdateTab(ext: org.mozilla.geckoview.WebExtension, session: GeckoSession, d: org.mozilla.geckoview.WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> {
                if (d.active == true && tabs.contains(t)) select(t)
                Diag.log("ext updateTab '${ext.metaData.name}' active=${d.active} url=${d.url != null}")
                return GeckoResult.allow()
            }
            override fun onCloseTab(ext: org.mozilla.geckoview.WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
                if (!tabs.contains(t) || t.session !== session) return GeckoResult.deny()
                Diag.log("ext closeTab '${ext?.metaData?.name}'")
                closeTab(t)
                return GeckoResult.allow()
            }
        })
    }
    /** openExtPopup — new OPEN session for an add-on popup ([url] null: GeckoView loads the popup) or options page ([url]). */
    fun openExtPopup(title: String, url: String? = null): GeckoResult<GeckoSession>? {
        val show = onExtensionPopup ?: run { Diag.log("ext popup '$title': no sheet"); return null }
        val s = GeckoSession(GeckoSessionSettings.Builder().useTrackingProtection(true)
            .apply { currentTab?.let { profileOfSpace(it.groupId) }?.takeIf { it.isNotEmpty() }?.let { contextId(it) } }
            .usePrivateMode(currentTab?.private == true).build())
        s.open(runtime)
        if (url != null) s.loadUri(url)
        Diag.log("ext popup '$title' options=${url != null} private=${currentTab?.private == true}")
        show(title, s)
        return GeckoResult.fromValue(s)
    }
    /** install — an add-on page/link (.xpi). Gecko downloads it, onInstallPromptRequest asks the user, then it runs. */
    fun installExtension(url: String) {
        onToast?.invoke("Getting extension…")
        runtime.webExtensionController.install(url, org.mozilla.geckoview.WebExtensionController.INSTALLATION_METHOD_MANAGER).accept(
            { e -> main.post { refreshExtensions(); onToast?.invoke("Added ${e?.metaData?.name ?: "extension"}") } },
            { err -> Diag.log("ext install: $err"); main.post { onToast?.invoke("Extension not added") } })
    }
    fun setExtensionEnabled(e: org.mozilla.geckoview.WebExtension, on: Boolean) {
        val c = runtime.webExtensionController
        val src = org.mozilla.geckoview.WebExtensionController.EnableSource.USER
        (if (on) c.enable(e, src) else c.disable(e, src)).accept({ main.post { refreshExtensions() } }, { err -> Diag.log("ext enable: $err") })
    }
    /** Settings > Block Ads (Android-only row, user 2026-12-09 "all Brave stuff"): Brave Shields' ad blocking = uBlock Origin
     *  (same filter lists: EasyList / EasyPrivacy / uBO; also does CNAME uncloaking on Firefox). On: install it from
     *  addons.mozilla.org (the usual "Add …?" confirmation appears) or re-enable it; Off: disable it. Safari itself does not
     *  block ads (iOS sim 1355 showed the BBC ad), so this is off by default. */
    fun setBlockAds(on: Boolean) = setAmoAddon(UBO_ID, UBO_URL, on, "blockAds")
    private fun setAmoAddon(id: String, url: String, on: Boolean, tag: String) {
        runtime.webExtensionController.list().accept({ l -> main.post {
            val e = l?.firstOrNull { it.id == id }
            when {
                on && e == null -> installExtension(url)
                e != null -> setExtensionEnabled(e, on)
            }
            Diag.log("$tag on=$on installed=${e != null}")
        } }, { err -> Diag.log("$tag list: $err") })
    }

    fun removeExtension(e: org.mozilla.geckoview.WebExtension) {
        runtime.webExtensionController.uninstall(e).accept({ main.post { refreshExtensions(); onToast?.invoke("Extension removed") } }, { err -> Diag.log("ext remove: $err") })
    }

    fun setTextSize(f: Float) {
        // Use Phone Text Size on -> Gecko owns the size and setFontSizeFactor would throw IllegalStateException (GV 162)
        if (prefs.getBoolean("set:phoneTextSize", false)) {
            Diag.log("a11y textSize blocked: phone text size on"); onToast?.invoke("Text size follows your phone. Change it in Settings > Accessibility."); return
        }
        fontFactor = f.coerceIn(0.5f, 3f)
        runtime.settings.setFontSizeFactor(fontFactor)
        prefs.edit().putFloat("fontFactor", fontFactor).apply()
    }

    // ---------------------------------------------------------------- trackers (Privacy Report)
    private fun countTracker() {
        val d = LocalDate.now().toString()
        trackerDays[d] = (trackerDays[d] ?: 0) + 1
        recountWeek()
        prefs.edit().putString("trackerDays", JSONObject(trackerDays as Map<*, *>).toString()).apply()
    }
    private fun recountWeek() {
        val cutoff = LocalDate.now().minusDays(6)
        trackerDays.keys.filter { LocalDate.parse(it).isBefore(cutoff) }.forEach { trackerDays.remove(it) }
        trackersWeek = trackerDays.values.sum()
    }

    // ---------------------------------------------------------------- bookmarks / reading list
    fun addBookmark(title: String, url: String, folder: String) {
        bookmarks.add(Bookmark(System.nanoTime(), title.ifBlank { hostOf(url) }, url, folder)); save()
    }
    fun updateBookmark(old: Bookmark, title: String, url: String, folder: String) {
        val i = bookmarks.indexOfFirst { it.id == old.id }
        if (i >= 0) bookmarks[i] = old.copy(title = title, url = url, folder = folder); save()
    }
    fun deleteBookmark(b: Bookmark) { bookmarks.removeAll { it.id == b.id }; readingList.removeAll { it.id == b.id }; offlineFile(b.id).delete(); save() }
    fun addToReadingList(title: String, url: String) {
        readingList.filter { it.url == url }.forEach { offlineFile(it.id).delete() }
        readingList.removeAll { it.url == url }
        val bm = Bookmark(System.nanoTime(), title.ifBlank { hostOf(url) }, url, "")
        readingList.add(0, bm); save()
        // Settings > Reading List > Automatically Save Offline: keep a PDF copy of the page being added (the current tab)
        val t = currentTab
        if (prefs.getBoolean("set:saveOffline", false) && t != null && !t.private && t.url == url) t.session?.let { saveOffline(bm, it) }
        onToast?.invoke("Added to Reading List")
    }

    /** Reading List offline copies: filesDir/offline/<bookmark id>.pdf, made with GeckoSession.saveAsPdf (GeckoView's
     *  Save to PDF), shared to a PDF viewer through the FileProvider "offline" path when there is no connection. */
    private val offlineDir by lazy { File(ctx.filesDir, "offline").apply { mkdirs() } }
    fun offlineFile(id: Long) = File(offlineDir, "$id.pdf")
    private fun saveOffline(bm: Bookmark, s: GeckoSession) {
        s.saveAsPdf().accept({ input ->
            if (input == null) { Diag.log("offline ${bm.id}: no pdf"); return@accept }
            io.execute {
                runCatching { input.use { i -> offlineFile(bm.id).outputStream().use { i.copyTo(it) } } }
                    .onSuccess { Diag.log("offline saved ${bm.id} ${offlineFile(bm.id).length()} bytes") }
                    .onFailure { offlineFile(bm.id).delete(); Diag.log("offline save failed ${bm.id}: $it") }
            }
        }, { e -> Diag.log("offline saveAsPdf failed ${bm.id}: $e") })
    }
    /** Preload Top Hit: GeckoWebExecutor.speculativeConnect (DNS + TLS warm-up) to the top typed match, once per host. */
    private var preconnected = ""
    fun preconnectTopHit(url: String) {
        // Extra Hardening also covers app-initiated speculative connections, not only Gecko's own prefetches.
        if (prefs.getBoolean("set:libreWolf", false)) return
        if (!prefs.getBoolean("set:preloadTopHit", true)) return
        val h = hostOf(url); if (h.isEmpty() || h == preconnected) return
        preconnected = h
        runCatching { org.mozilla.geckoview.GeckoWebExecutor(runtime).speculativeConnect(url) }
            .onSuccess { Diag.log("preconnect $h") }.onFailure { Diag.log("preconnect failed $h: $it") }
    }
    /** Settings > Search Engine; "Also Use in Private Browsing" off -> Private Browsing uses Private Search Engine. Also picks
     *  where search suggestions come from (Search.kt). */
    fun engineFor(private: Boolean): String = (if (private && !prefs.getBoolean("set:privateEngine", true)) prefs.getString("privateSearchEngine", "DuckDuckGo")
        else prefs.getString("searchEngine", "Google")) ?: "Google"
    /** True when Android reports a validated internet connection. */
    fun isOnline(): Boolean {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
    fun addFolder(name: String) { if (name.isNotBlank() && name !in folders && name != FOLDER_FAVORITES) { folders.add(name); save() } }

    fun copy(text: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
    }
    fun share(ctxActivity: Context, title: String, url: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, title)
        ctxActivity.startActivity(Intent.createChooser(i, null))
    }

    // ---------------------------------------------------------------- downloads
    private fun fileName(url: String, headers: Map<String, String>?, mime: String): String {
        val cd = headers?.entries?.firstOrNull { it.key.equals("content-disposition", true) }?.value
        Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?").find(cd ?: "")?.groupValues?.get(1)?.let { return Uri.decode(it) }
        // No header name: Android's URLUtil.guessFileName adds the extension from the MIME type (a Google image
        // thumbnail ".../images?q=..." was saved as "images" with no extension; now "images.jpg")
        return android.webkit.URLUtil.guessFileName(url, null, mime)
    }

    private fun saveDownload(r: WebResponse) {
        val body = r.body ?: return
        val mime = r.headers?.entries?.firstOrNull { it.key.equals("content-type", true) }?.value?.substringBefore(';')?.trim() ?: "application/octet-stream"
        val name = fileName(r.uri, r.headers, mime)
        if (r.statusCode >= 400) { body.close(); onToast?.invoke("Download failed (${r.statusCode})"); return }
        // A Firefox add-on file (e.g. "Add to Firefox" on addons.mozilla.org) is installed, not saved
        if (name.endsWith(".xpi", true) || mime == "application/x-xpinstall") { body.close(); installExtension(r.uri); return }
        val length = r.headers?.entries?.firstOrNull { it.key.equals("content-length", true) }?.value?.trim()?.toLongOrNull()
        // Firefox runs downloads in a foreground service with a progress notification (DownloadService.kt).
        // Android 13+: the notification needs POST_NOTIFICATIONS; ask once, the download runs either way.
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            && !prefs.getBoolean("askedNotif", false)) {
            prefs.edit().putBoolean("askedNotif", true).apply()
            onAndroidPermissions?.invoke(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)) {}
        }
        onToast?.invoke("Downloading $name")
        DownloadService.enqueue(ctx, DownloadService.Job(name, mime, length, body) { ok, n, uri ->
            main.post {
                if (ok && prefs.getString("set:dlExpire", "After one day") != "Upon successful download") {
                    downloads.add(0, DownloadRec(n, uri, mime, System.currentTimeMillis())); save()
                }
                onToast?.invoke(if (ok) "Downloaded $n" else "Download failed")
            }
        })
    }

    /** "Download Linked File": fetched through Gecko's own network stack (GeckoWebExecutor, as Firefox's
     *  GeckoViewFetchClient) so the site's cookies/login apply; private tabs use FETCH_FLAGS_PRIVATE. */
    fun downloadLink(url: String, private: Boolean = currentTab?.private == true, referrer: String? = currentTab?.url) {
        val req = org.mozilla.geckoview.WebRequest.Builder(url).apply { referrer?.let { referrer(it) } }.build()
        org.mozilla.geckoview.GeckoWebExecutor(runtime)
            .fetch(req, if (private) org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_PRIVATE else org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_NONE)
            .accept({ r -> main.post { if (r != null) saveDownload(r) else onToast?.invoke("Download failed") } },
                { e -> Diag.log("downloadLink: $e"); main.post { onToast?.invoke("Download failed") } })
    }

    fun setThumb(t: Tab, bmp: Bitmap?) {
        if (bmp == null) return
        val w = 360; val h = (bmp.height * w / bmp.width.coerceAtLeast(1)).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(bmp, w, h, true)
        t.thumb = small.asImageBitmap()
        // thumbDisk — tab snapshots survive an app restart (Fenix ThumbnailDiskCache: JPEG q90 in noBackupFilesDir, one file
        // per tab id, deleted with the tab); private tabs are never written. Written off the main thread, tmp + rename.
        if (!t.private) io.execute {
            try {
                val tmp = File(thumbDir, "${t.id}.tmp")
                tmp.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                if (!tmp.renameTo(File(thumbDir, "${t.id}.jpg"))) Diag.log("thumb rename failed ${t.id}")
            } catch (e: Exception) { Diag.log("thumb write failed: $e") }
        }
    }
    /** Restored tabs get their last snapshot back from disk; files of tabs that no longer exist are removed. */
    private fun loadThumbs() {
        val keep = tabs.filter { !it.private }.toList()
        io.execute {
            try {
                val ids = keep.map { "${it.id}.jpg" }.toSet()
                thumbDir.listFiles()?.forEach { f -> if (f.name !in ids) f.delete() }
                keep.forEach { t ->
                    val f = File(thumbDir, "${t.id}.jpg")
                    if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path)?.let { b -> main.post { if (t.thumb == null) t.thumb = b.asImageBitmap() } }
                }
            } catch (e: Exception) { Diag.log("thumb load failed: $e") }
        }
    }

    // ---------------------------------------------------------------- persistence
    fun save() {
        val o = JSONObject()
        o.put("tabs", JSONArray().apply {
            tabs.filter { !it.private }.forEach { t ->
                put(JSONObject().put("id", t.id).put("url", t.url ?: "").put("title", t.title).put("group", t.groupId).put("pinned", t.pinned).put("used", t.lastUsed).put("opener", t.openerId ?: 0L))
            }
        })
        o.put("groups", JSONArray().apply { groups.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) } })
        o.put("current", JSONObject().apply { currentId.forEach { (k, v) -> tabs.indexOfFirst { it.id == v }.takeIf { it >= 0 }?.let { put(k, it) } } })
        o.put("space", if (space == SPACE_PRIVATE) home else space)
        fun list(l: List<Bookmark>) = JSONArray().apply { l.forEach { put(JSONObject().put("t", it.title).put("u", it.url).put("f", it.folder).put("a", it.added)) } }
        o.put("bookmarks", list(bookmarks)); o.put("reading", list(readingList)); o.put("closed", list(recentlyClosed))
        o.put("folders", JSONArray(folders.toList()))
        o.put("history", JSONArray().apply { history.forEach { put(JSONObject().put("t", it.title).put("u", it.url).put("w", it.time).put("p", it.profile).put("v", JSONArray(it.visits))) } })
        o.put("downloads", JSONArray().apply { downloads.forEach { put(JSONObject().put("n", it.name).put("u", it.uri ?: "").put("m", it.mime).put("t", it.time)) } })
        // Tab session states go to their own file, written atomically off the main thread (Firefox SessionStorage uses
        // AtomicFile too). Same order as the saved "tabs" list; private tabs are never written.
        val states = JSONArray().apply { tabs.filter { !it.private }.forEach { put(it.state?.toString() ?: "") } }.toString()
        io.execute {
            synchronized(stateFile) {
                val f = stateFile; var out: java.io.FileOutputStream? = null
                try { out = f.startWrite(); out.write(states.toByteArray(Charsets.UTF_8)); f.finishWrite(out) }
                catch (e: Exception) { out?.let { f.failWrite(it) }; Diag.log("tab state write failed: $e") }
            }
        }
        prefs.edit().putString("state", o.toString())
            .putInt("readerTheme", readerTheme).putInt("readerFontType", readerFontType).putInt("readerSize", readerSize)
            .putBoolean("lockPrivate", lockPrivate).putBoolean("privateIntroSeen", privateIntroSeen)
            .putBoolean("showFavorites", showFavorites).putBoolean("showPrivacy", showPrivacy).putBoolean("showRecentlyClosed", showRecentlyClosed).putBoolean("showNews", showNews)
            .putBoolean("onboardingClosed", onboardingClosed)
            .putBoolean("searchIntroSeen", searchIntroSeen).putBoolean("moreTipSeen", moreTipSeen).putBoolean("foldersOnTop", foldersOnTop).putBoolean("compactRows", compactRows)
            .apply()
    }

    private fun load() {
        try {
            JSONObject(prefs.getString("trackerDays", "{}")!!).let { j -> j.keys().forEach { trackerDays[it] = j.getInt(it) } }
            recountWeek()
            val o = JSONObject(prefs.getString("state", null) ?: return)
            o.optJSONArray("groups")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { groups.add(Group(it.getString("id"), it.getString("name"))) } }
            val ids = ArrayList<Long>()
            o.optJSONArray("tabs")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { j ->
                    val t = Tab(j.optLong("id", System.nanoTime() + i), j.optString("group"), false, j.optString("url").ifBlank { null })
                    t.title = j.optString("title"); t.pinned = j.optBoolean("pinned"); t.lastUsed = j.optLong("used", t.lastUsed)
                    t.openerId = j.optLong("opener", 0L).takeIf { it != 0L }
                    if (t.groupId != SPACE_DEFAULT && !(t.groupId.startsWith("p:") && profiles.any { "p:" + it.id == t.groupId }) && groups.none { it.id == t.groupId }) t.groupId = SPACE_DEFAULT
                    tabs.add(t); ids.add(t.id)
                }
            }
            try {
                val st = JSONArray(String(stateFile.readFully(), Charsets.UTF_8))
                ids.forEachIndexed { i, id -> st.optString(i).takeIf { it.isNotEmpty() }?.let { s ->
                    tabs.firstOrNull { it.id == id }?.state = GeckoSession.SessionState.fromString(s) } }
            } catch (_: java.io.FileNotFoundException) {} catch (e: Exception) { Diag.log("tab state read failed: $e") }
            o.optJSONObject("current")?.let { c -> c.keys().forEach { k -> ids.getOrNull(c.getInt(k))?.let { currentId[k] = it } } }
            space = o.optString("space", home).takeIf { s -> s == home || groups.any { it.id == s } } ?: home
            fun read(key: String, into: MutableList<Bookmark>) = o.optJSONArray(key)?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { into.add(Bookmark(System.nanoTime() + i, it.optString("t"), it.optString("u"), it.optString("f"), it.optLong("a"))) }
            }
            read("bookmarks", bookmarks); read("reading", readingList); read("closed", recentlyClosed)
            // closeTabsAfter — Settings > Close Tabs (iOS safrc-1012): at start, close tabs not viewed for a day / week /
            // month (never pinned tabs or a group's current tab); they go to Recently Closed. loadThumbs() then deletes
            // their thumbnails as orphans.
            val maxAge = when (prefs.getString("set:closeTabs", "Manually")) {
                "After One Day" -> 86_400_000L; "After One Week" -> 7 * 86_400_000L; "After One Month" -> 30 * 86_400_000L; else -> 0L }
            if (maxAge > 0) {
                val now = System.currentTimeMillis()
                val old = tabs.filter { !it.pinned && now - it.lastUsed > maxAge && currentId[it.groupId] != it.id }
                old.forEach { t -> t.url?.let { recentlyClosed.add(0, Bookmark(System.nanoTime(), t.title.ifBlank { t.host }, it, "")) } }
                while (recentlyClosed.size > 10) recentlyClosed.removeAt(recentlyClosed.lastIndex)
                if (old.isNotEmpty()) { tabs.removeAll(old.toSet()); Diag.log("closeTabs: closed ${old.size} tabs older than ${maxAge / 86_400_000L} d") }
            }
            loadThumbs()
            o.optJSONArray("folders")?.let { a -> for (i in 0 until a.length()) folders.add(a.getString(i)) }
            o.optJSONArray("history")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { history.add(Visit(it.optString("t"), it.optString("u"), it.optLong("w"), it.optString("p"), it.optJSONArray("v")?.let { v -> List(v.length()) { i -> v.optLong(i) } }?.takeIf { v -> v.isNotEmpty() } ?: listOf(it.optLong("w")))) } }
            val dayAgo = System.currentTimeMillis() - 86_400_000L
            val keepDay = prefs.getString("set:dlExpire", "After one day") == "After one day"
            o.optJSONArray("downloads")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let {
                val d = DownloadRec(it.optString("n"), it.optString("u").ifBlank { null }, it.optString("m"), it.optLong("t"))
                if (!keepDay || d.time > dayAgo) downloads.add(d) } }
        } catch (e: Exception) { Diag.log("state load failed: $e") }
    }

    /** Tabs restored from disk get their session (and page) when first shown. */
    private val wokeBeforeFpReady = mutableListOf<Tab>()   // reloaded by FpNoiseExt.onReady (fpReadyReload)
    fun wake(t: Tab) {
        if (t.url == null || t.session != null) return
        val s = ensureSession(t)
        if (FpNoiseExt.state != FpNoiseExt.State.READY) wokeBeforeFpReady.add(t)
        // As Firefox GeckoEngineSession.restoreState: an empty state is skipped (bug 1687523), then fall back to the URL.
        val st = t.state
        if (!st.isNullOrEmpty()) s.restoreState(st) else s.loadUri(t.url!!)
    }

    fun onBackground() { privateUnlocked = false; save(); updateSuggestedShortcuts() }

    // ---------------------------------------------------------------- Quick Website Search (iOS 26 sim 1395)
    /** host -> search URL with {q} where the words go, learned when you search inside a website (iOS: "Quick website search
     *  shortcuts are added automatically by searching within a website"). Typing "wiki einstein" then offers Wikipedia's
     *  own search for "einstein" (Search.kt). Never learned in Private Browsing or for the search engines themselves. */
    val siteSearches by lazy {
        mutableStateMapOf<String, String>().apply {
            runCatching { JSONObject(prefs.getString("siteSearches", "{}")!!).let { o -> o.keys().forEach { k -> put(k, o.getString(k)) } } }
        }
    }
    private val searchKeys = listOf("q", "query", "search", "search_query", "s", "k", "p", "text", "term")
    private val engineHosts = listOf("google.", "bing.com", "duckduckgo.com", "yahoo.com", "ecosia.org")
    fun learnSiteSearch(url: String) {
        if (!prefs.getBoolean("set:qws", true)) return
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return
        if (u.scheme != "https" && u.scheme != "http") return
        val host = u.host?.removePrefix("www.") ?: return
        if (engineHosts.any { host.contains(it) }) return
        val key = searchKeys.firstOrNull { k -> runCatching { u.getQueryParameter(k) }.getOrNull()?.isNotBlank() == true } ?: return
        val tmpl = "${u.scheme}://${u.host}${u.path ?: ""}?$key={q}"
        if (siteSearches[host] == tmpl) return
        siteSearches[host] = tmpl
        saveSiteSearches()
        Diag.log("qws learned $host -> $tmpl")
    }
    /** OpenSearch route (SiteSearchExt): store the site's own text/html search template, {searchTerms} -> {q}. */
    fun learnSiteTemplate(host0: String, template: String) {
        if (!prefs.getBoolean("set:qws", true)) return
        val host = host0.removePrefix("www.")
        if (host.isBlank() || engineHosts.any { host.contains(it) }) return
        if (!template.startsWith("https://") && !template.startsWith("http://")) return
        val tmpl = template.replace("{searchTerms}", "{q}").replace(Regex("\\{[a-zA-Z:]+\\?\\}"), "")
        if (siteSearches[host] == tmpl) return
        siteSearches[host] = tmpl; saveSiteSearches()
        Diag.log("qws learned (opensearch) $host -> $tmpl")
    }
    fun saveSiteSearches() = prefs.edit().putString("siteSearches", JSONObject(siteSearches.toMap()).toString()).apply()
    /** "wiki einstein" -> (en.wikipedia.org, URL) when a learned site's name contains the first word. */
    fun siteSearchFor(text: String): Pair<String, String>? {
        if (!prefs.getBoolean("set:qws", true)) return null
        val word = text.trim().substringBefore(' ').lowercase(); val rest = text.trim().substringAfter(' ', "").trim()
        if (word.length < 2 || rest.isEmpty()) return null
        val host = siteSearches.keys.firstOrNull { h -> h.split('.').any { it.startsWith(word) } } ?: return null
        return host to siteSearches[host]!!.replace("{q}", URLEncoder.encode(rest, "UTF-8"))
    }

    // ---------------------------------------------------------------- Siri page -> Android app suggestions (iOS sim 1387)
    /** Settings > Siri "Suggest App" / "Show on Home Screen": Android's equivalent of Siri app suggestions is the launcher's
     *  dynamic shortcuts (long-press the app icon; launchers also rank them). We publish the 4 most visited sites;
     *  "Learn from this App" off = stop learning and remove them. */
    fun updateSuggestedShortcuts() {
        val sm = ctx.getSystemService(android.content.pm.ShortcutManager::class.java) ?: return
        // Siri "Show in App" (long-press menu / in-app suggestions) and Search "Show Content in Search" (launcher search)
        // use the same most-visited-site shortcuts as Show on Home Screen / Suggest App
        val on = (prefs.getBoolean("set:siriLearn", true) && (prefs.getBoolean("set:siriSuggest", true) || prefs.getBoolean("set:siriHome", true) ||
            prefs.getBoolean("set:siriShowInApp", true))) || prefs.getBoolean("set:searchShowContent", true)
        if (!on) { sm.removeAllDynamicShortcuts(); Diag.log("shortcuts cleared"); return }
        val top = history.groupBy { runCatching { Uri.parse(it.url).host }.getOrNull() ?: "" }.filterKeys { it.isNotBlank() }
            .entries.sortedByDescending { it.value.size }.take(minOf(4, sm.maxShortcutCountPerActivity))
        val list = top.map { (host, visits) ->
            val v = visits.maxBy { it.time }
            android.content.pm.ShortcutInfo.Builder(ctx, "site:$host")
                .setShortLabel(host.removePrefix("www.").take(24)).setLongLabel((v.title.ifBlank { host }).take(40))
                .setIcon(android.graphics.drawable.Icon.createWithResource(ctx, R.drawable.ic_launcher))
                .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(v.url), ctx, MainActivity::class.java)).build()
        }
        runCatching { sm.dynamicShortcuts = list }.onFailure { Diag.log("shortcuts failed: $it") }
        Diag.log("shortcuts ${list.size}")
    }

}
