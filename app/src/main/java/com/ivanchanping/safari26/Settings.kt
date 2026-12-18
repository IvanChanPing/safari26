package com.ivanchanping.safari26

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mozilla.geckoview.StorageController
import kotlin.math.roundToInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateListOf

/**
 * Settings.kt — the "Safari" settings screen, opened from the ••• menu row "Safari Settings" (user choice 2026-12-09;
 * on iPhone it lives in Settings > Apps > Safari, there is no in-app entry).
 *
 * Layout + wording copied from the iOS 26.5 simulator shots 0346-0363 (coord/safari-sim-20261207/shots): grouped white
 * cards (radius 26) on #F3F2F8, 52 pt rows, grey 15 sp section headers, grey 13 sp footers, iOS 26 pill toggles in green,
 * blue action rows, chevron rows with grey values.
 *
 * WIRED to real behaviour:
 *  - Search Engine -> pref "searchEngine", read by Browser.toUrl (engineUrl below).
 *  - Default Browser App -> Android default-apps settings.
 *  - Require Passcode to Unlock Private Browsing -> Browser.lockPrivate (saved by Browser.save()).
 *  - Clear History and Website Data -> Browser.history + GeckoView StorageController.clearData(ClearFlags.ALL).
 * NOT yet wired (saved as pref "set:<key>" only, the engine ignores them): the other toggles, tab layout choice,
 * Open Links / Close Tabs / Hide IP values, chevron rows without a page (AutoFill, Extensions, Settings for Websites,
 * Advanced, Siri, Search) — those iOS sub-pages were not captured.
 * Clear-history confirm wording is NOT from a capture (guess).
 */

private val SetGreen = Color(0xFF34C759)
val SEARCH_ENGINES = listOf("Google", "Yahoo", "Bing", "DuckDuckGo", "Ecosia")
/** Each engine's OpenSearch suggestion endpoint (query appended). All answer ["q",["s1","s2",...]] — checked with a real
 *  request on 2026-12-09 (user: "suggestions should come from the search engine you chose"). */
fun suggestUrl(engine: String?, q: String) = when (engine) {
    "Yahoo" -> "https://search.yahoo.com/sugg/ff?output=fxjson&command="
    "Bing" -> "https://www.bing.com/osjson.aspx?query="
    "DuckDuckGo" -> "https://duckduckgo.com/ac/?type=list&q="
    "Ecosia" -> "https://ac.ecosia.org/autocomplete?type=list&q="
    else -> "https://suggestqueries.google.com/complete/search?client=firefox&hl=${java.util.Locale.getDefault().language}&q="
} + q

/** Yahoo's regional search sites by country (copied from SearXNG searx/engines/yahoo.py region2domain, 2026-12-18). */
private val YAHOO_HOSTS = mapOf("co" to "co", "th" to "th", "ve" to "ve", "cl" to "cl", "pe" to "pe", "ca" to "ca", "de" to "de",
    "fr" to "fr", "gb" to "uk", "br" to "br", "in" to "in", "es" to "espanol", "ph" to "ph", "ar" to "ar", "mx" to "mx",
    "sg" to "sg", "au" to "au", "nz" to "nz", "ie" to "ie", "za" to "za", "it" to "it", "nl" to "nl", "be" to "be", "ch" to "ch",
    "at" to "at", "se" to "se", "no" to "no", "dk" to "dk", "fi" to "fi", "gr" to "gr", "tr" to "tr", "my" to "malaysia",
    "id" to "id", "vn" to "vn", "pl" to "pl", "ro" to "ro").mapValues { "${it.value}.search.yahoo.com" }

/** engineUrl — search URL for the chosen engine (iOS Safari's engine list).
 *  Every engine is told the phone's own language and country (read at each search, so it follows Android's language setting):
 *  engines pick result language/country from the IP they see, and through Tor that is a random exit country (user 2026-12-18:
 *  Estonian Google results, "it needs to work for whatever language the user uses ... also Bing and other engines").
 *  Google hl/gl; Bing setlang/cc (checked from the box: setlang=es&cc=mx gave a Spanish page); DuckDuckGo kl=<country>-<lang>
 *  (duckduckgo.com params help page; kl=mx-es gave Mexican sites); Yahoo regional site + vl=lang_<lang>&fl=1 (SearXNG / SerpApi;
 *  Yahoo answered the box with 500, so phone UNVERIFIED). Ecosia has no documented URL setting (region is an in-site setting,
 *  support.ecosia.org 349), so it is unchanged. Country parts are left out when the phone has no region set. */
fun engineUrl(name: String?, encodedQuery: String): String {
    val loc = java.util.Locale.getDefault()
    val lang = loc.language
    val cc = loc.country.lowercase()
    return when (name) {
        "Yahoo" -> "https://${YAHOO_HOSTS[cc] ?: "search.yahoo.com"}/search?vl=lang_$lang&fl=1&p="
        "Bing" -> "https://www.bing.com/search?setlang=$lang" + (if (cc.isNotEmpty()) "&cc=$cc" else "") + "&q="
        "DuckDuckGo" -> "https://duckduckgo.com/?" + (if (cc.isNotEmpty()) "kl=$cc-$lang&" else "") + "q="
        "Ecosia" -> "https://www.ecosia.org/search?q="
        else -> "https://www.google.com/search?hl=$lang" + (if (cc.isNotEmpty()) "&gl=$cc" else "") + "&q="
    } + encodedQuery
}

/** settingsScreen — full-screen page: round glass Back circle top-left, centred title, scrolling grouped list. */
@Composable
fun SettingsScreen(b: Browser, ui: Ui) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("safari26", Context.MODE_PRIVATE) }
    // settingsDeepLink — opened on a given page (search intro "Learn more…" -> "about"); Back from that page closes Settings
    val deepLink = remember { ui.settingsPage }
    LaunchedEffect(Unit) { ui.settingsPage = null }
    var page by remember { mutableStateOf(deepLink ?: "main") }
    var editing by remember(page) { mutableStateOf(false) }   // Settings for Websites "Edit" (per-site list delete mode)
    // subPageParent — AutoFill / Downloads have their own sub-pages; Back goes up one level (iOS navigation stack)
    fun parentOf(p: String) = when (p) { "myinfo", "cards" -> "autofill"; "dlexpire" -> "downloads"; "fp", "webdata" -> "advanced"; "userscripts" -> "main"; "usadd" -> "userscripts"; "main" -> null; else -> "main" }
    val back: () -> Unit = { if (page != "main" && page != deepLink) { page = parentOf(page) ?: "main" } else { ui.settings = false } }
    BackHandler(onBack = back)
    // settingsScrollMemory — every page keeps its scroll position while Settings is open, so Back lands where you were
    // (user video 2026-12-10 19:57: Safari page jumped to the top after AutoFill > Back, and again after Advanced > Back).
    // The per-page state used to live inside AnimatedContent and died with the outgoing page. A page opened FORWARD starts
    // at the top (iOS pushes a fresh page). shownPage is a plain holder (no state write during composition).
    val scrolls = remember { mutableMapOf<String, androidx.compose.foundation.ScrollState>() }
    val shownPage = remember { arrayOf(page) }
    if (shownPage[0] != page) {
        if (parentOf(page) == shownPage[0] || (shownPage[0] == "main" && page != "main")) scrolls.remove(page)
        shownPage[0] = page
    }
    // settingsHeaderOverlay — the round back chevron (and Edit) stay FIXED on top while pages slide under them; each page
    // carries its own centred title (iOS 26 sim run 48421852174, 4697.9-4698.5 s: chevron fixed at x19, "Safari" leaves with
    // its page, "AutoFill" arrives centred on the new page; Kodeco nav-transition chapter: the new view covers the old one
    // and the titles change over with them). Was one shared header whose title text swapped before anything moved.
    fun titleOf(p: String): String = when (p) { "engine" -> "Search Engine"; "advanced" -> "Advanced"; "fp" -> "Advanced Tracking and Fingerprinting Protection"
        "hideip" -> "Hide IP Address"; "webdata" -> "Website Data"; "siri" -> "Siri"; "spotlight" -> "Search"; "qws" -> "Quick Website Search"; "favfolder" -> "Start Page Favorites"; "about" -> "Safari & Privacy"; "extensions" -> "Extensions"; "openlinks" -> "Open Links"; "closetabs" -> "Close Tabs"
        "autofill" -> "AutoFill"; "accessibility" -> "Accessibility"; "myinfo" -> "My Info"; "cards" -> "Saved Credit Cards"; "downloads" -> "Downloads"
        "dlexpire" -> "Remove Download List Items"; "userscripts" -> "User Scripts"; "usadd" -> "Add userscript"
        else -> if (p == "newprofile") "New Profile" else if (p.startsWith("profile:")) (b.profiles.firstOrNull { "profile:${it.id}" == p }?.name ?: "Profile")
            else WEB_SETTINGS.firstOrNull { "web:${it.second}" == p }?.first ?: "Safari" }
    val pushStack = remember { arrayOf("main", "main") }      // [previous page, current page] — plain holder, no state write
    if (pushStack[1] != page) { pushStack[0] = pushStack[1]; pushStack[1] = page }
    fun pageDepth(p: String): Int { var d = 0; var q: String? = p; while (q != null && q != "main") { q = parentOf(q); d++ }; return d }
    val sView = androidx.compose.ui.platform.LocalView.current; val sDens = androidx.compose.ui.platform.LocalDensity.current
    val screenR = if (android.os.Build.VERSION.SDK_INT >= 31) with(sDens) {   // phone's display corner radius (0 on square screens)
        (sView.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0).toDp().value } else 0f
    Box(Modifier.fillMaxSize().sheet().background(Ios.PageBg)) {
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(56.dp).zIndex(1f)) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", Modifier.align(Alignment.CenterStart).padding(start = 16.dp), size = 44.dp, onClick = back)
            // editButton — top right on Settings for Websites pages (iOS dumps: "Edit" button at x328 y66)
            if ((page.startsWith("web:") && page != "web:zoom") || page == "webdata" || page == "qws") Text(if (editing) "Done" else "Edit",
                Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).clickable { editing = !editing },
                style = TextStyle(fontSize = 17.sp, color = Ios.Blue, fontWeight = if (editing) FontWeight.SemiBold else FontWeight.Normal))
        }
        // settingsPagePush — sub-page slides in from the right over the main page (which drifts left a third), and back
        // out to the right, like an iPhone navigation push (user 2026-12-09: every menu must animate)
        androidx.compose.animation.AnimatedContent(page, transitionSpec = {
            val fwd = parentOf(targetState) == initialState || (initialState == "main" && targetState != "main")
            // settingsPageZ — the deeper page is always drawn on top, forward AND back (user video 2026-12-10: on Back the
            // Safari page slid in OVER AutoFill). AnimatedContent puts the incoming page on top when z-indexes match
            // (ContentTransform.targetContentZIndex doc), so each page gets its depth: main 0, Safari's pages 1, AutoFill's 2.
            // A fixed -1 on Back would tie on a second Back in a row and put the parent on top again.
            fun depth(p: String): Int { var d = 0; var q: String? = p; while (q != null && q != "main") { q = parentOf(q); d++ }; return d }
            (androidx.compose.animation.slideInHorizontally(tween(350, easing = IosEase)) { if (fwd) it else -it / 3 } togetherWith
                androidx.compose.animation.slideOutHorizontally(tween(350, easing = IosEase)) { if (fwd) -it / 3 else it })
                .apply { targetContentZIndex = depth(targetState).toFloat() }
        }, label = "settingsPush") { p ->
          // settingsPageCard — while it slides, the page on top (the deeper one) gets the screen's corner radius and a soft
          // edge shadow, square again the moment it lands (iOS 26 sim frames; Apple forum thread 792662: iOS 26 push/pop
          // "shows a rounded corner effect during transition" that "disappears at the final moment"). The status-bar strip
          // and the page's title slide with it; the old page drifts a third left underneath, not dimmed (none seen in frames).
          val moving = transition.currentState != transition.targetState
          val topPage = if (pageDepth(pushStack[1]) > pageDepth(pushStack[0])) pushStack[1] else pushStack[0]
          val card = if (moving && p == topPage && screenR > 0f) RoundedCornerShape(screenR.dp) else null
          Column(Modifier.fillMaxSize().then(if (card != null) Modifier.shadow(16.dp, card, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)).clip(card) else Modifier)
              .background(Ios.PageBg).statusBarsPadding()) {
            // pageTitle — centred bold title belonging to this page (moves with it)
            Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                Text(titleOf(p), Modifier.padding(horizontal = 72.dp), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
            }
            Column(Modifier.fillMaxSize().verticalScroll(scrolls.getOrPut(p) { androidx.compose.foundation.ScrollState(0) })
                .navigationBarsPadding().padding(bottom = 40.dp)) {
                when (p) {
                    "engine" -> EnginePage(prefs)
                    "privengine" -> EnginePage(prefs, "privateSearchEngine", "DuckDuckGo")
                    "advanced" -> AdvancedPage(b, ui, prefs) { page = it }
                    "fp" -> FingerprintPage(b, prefs)
                    "userscripts" -> UserScriptsPage(ui) { page = it }
                    "usadd" -> UserScriptAddPage(ui) { page = "userscripts" }
                    "webdata" -> WebsiteDataPage(b, ui, editing)
                    "siri" -> SiriPage(b, prefs)
                    "spotlight" -> SpotlightPage(b, prefs)
                    "qws" -> QuickWebsiteSearchPage(b, prefs, editing)
                    "about" -> AboutPrivacyPage()
                    // startPageFavoritesPage — iOS sim 1401: one group of bookmark folders (blue folder icon + name), blue ✓ on the
                    // chosen one; the Start Page "Favorites" section then shows that folder's bookmarks (StartPage.kt)
                    "favfolder" -> {
                        var sel by remember { mutableStateOf(prefs.getString("set:favFolder", FOLDER_FAVORITES) ?: FOLDER_FAVORITES) }
                        val all = listOf(FOLDER_FAVORITES) + b.folders
                        Group {
                            all.forEachIndexed { i, f ->
                                SRow(f, chevron = false, divider = i < all.lastIndex,
                                    icon = { Icon(Icons.Filled.Folder, null, Modifier.size(26.dp), tint = Ios.Blue) },
                                    trailing = { if (sel == f) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                                    sel = f; prefs.edit().putString("set:favFolder", f).apply()
                                }
                            }
                        }
                    }
                    "extensions" -> ExtensionsPage(b, ui)
                    "hideip" -> ChoicePage(prefs, "set:hideIp", listOf("From Trackers", HIDE_IP_TOR, "Off"), "Off") {
                        val v = prefs.getString("set:hideIp", "Off")
                        // Tor option, live (user 2026-12-10 "should not have to fix anything"): Browser.applyHideIp starts or
                        // stops the built-in Tor and FpNoiseExt points Gecko's proxy at it or back; no reopen needed.
                        b.applyHideIp()
                        Diag.log("hideIp -> $v")
                    }
                    // openLinks / closeTabs — iOS dumps safrc-1009 / safrc-1012 (same check-mark list look)
                    "openlinks" -> ChoicePage(prefs, "set:openLinks", listOf("In New Tab", "In Background"), "In Background")   // default: user 2026-12-10
                    "closetabs" -> ChoicePage(prefs, "set:closeTabs", listOf("Manually", "After One Day", "After One Week", "After One Month"), "Manually")
                    "autofill" -> AutoFillPage(b, prefs) { page = it }
                    "accessibility" -> AccessibilityPage(b, prefs)
                    "myinfo" -> SavedAutofillPage(b, ui, cards = false)
                    "cards" -> SavedAutofillPage(b, ui, cards = true)
                    "downloads" -> DownloadsPage(b, prefs) { page = it }
                    // iOS options (MacRumors "customize when Safari download list clears"); default After one day (dump safrc-1004)
                    "dlexpire" -> ChoicePage(prefs, "set:dlExpire", listOf("After one day", "Upon successful download", "Manually"), "After one day")
                    in WEB_SETTINGS.map { "web:${it.second}" } -> WebDefaultPage(b, prefs, p.removePrefix("web:"), editing)
                    "newprofile" -> ProfileEditPage(b, ui, null) { page = "main" }
                    else -> if (p.startsWith("profile:")) ProfileEditPage(b, ui, b.profiles.firstOrNull { "profile:${it.id}" == p }) { page = "main" }
                        else MainPage(b, ui, prefs) { page = it }
                }
            }
          }
        }
    }
}

@Composable
private fun EnginePage(prefs: SharedPreferences, key: String = "searchEngine", def: String = "Google") {
    var sel by remember { mutableStateOf(prefs.getString(key, def) ?: def) }
    Group {
        SEARCH_ENGINES.forEachIndexed { i, name ->
            SRow(name, chevron = false, divider = i < SEARCH_ENGINES.lastIndex,
                trailing = { if (sel == name) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                sel = name; prefs.edit().putString(key, name).apply()
            }
        }
    }
}

@Composable
private fun MainPage(b: Browser, ui: Ui, prefs: SharedPreferences, open: (String) -> Unit) {
    val ctx = LocalContext.current
    Group("Allow Safari to Access") {
        SRow("Siri", onClick = { open("siri") }, icon = { AppIcon(Brush.linearGradient(listOf(Color(0xFF1E7BFF), Color(0xFFB04BFF), Color(0xFFFF4F7A))), Icons.Filled.GraphicEq) })
        SRow("Search", divider = false, onClick = { open("spotlight") }, icon = { AppIcon(Brush.linearGradient(listOf(Color(0xFF8E8E93), Color(0xFF8E8E93))), Icons.Filled.Search) })
    }
    Group {
        SRow("Default Browser App", value = "Safari", divider = false) {
            runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
    Group("Search", footer = "Private Browsing uses on-device information to provide search suggestions. No data is shared with the service provider.",
        link = "About Search & Privacy…", onLink = { open("about") }) {
        SRow("Search Engine", value = prefs.getString("searchEngine", "Google")) { open("engine") }
        // privateEngineRow — "Also Use in Private Browsing" off -> a "Private Search Engine" row appears under it
        // (default DuckDuckGo); Browser.toUrl uses it for searches typed in Private Browsing.
        var privSame by remember { mutableStateOf(prefs.getBoolean("set:privateEngine", true)) }
        Flag(prefs, "Also Use in Private Browsing", "privateEngine", true) { privSame = it }
        if (!privSame) SRow("Private Search Engine", value = prefs.getString("privateSearchEngine", "DuckDuckGo")) { open("privengine") }
        Flag(prefs, "Search Engine Suggestions", "engineSuggest", true)
        Flag(prefs, "Safari Suggestions", "safariSuggest", true)
        Flag(prefs, "Show Recent Searches", "recentSearches", true)
        SRow("Quick Website Search", value = if (prefs.getBoolean("set:qws", true)) "On" else "Off") { open("qws") }
        Flag(prefs, "Preload Top Hit", "preloadTopHit", true, divider = false)
    }
    Group("General") {
        SRow("AutoFill") { open("autofill") }
        SRow("Start Page Favorites", value = prefs.getString("set:favFolder", FOLDER_FAVORITES)) { open("favfolder") }
        Flag(prefs, "Block Pop-ups", "blockPopups", true)   // read by WebPrompts.onPopupPrompt (Gecko asks for unrequested pop-ups)
        // iosSelectionBarToggle — Android-only row (user 2026-12-09): off = Android's own Copy / Select all menu
        SRow("iOS Text Selection Bar", chevron = false, trailing = {
            IosToggle(b.iosSelectionBar) { b.iosSelectionBar = it }
        })
        SRow("Extensions", value = b.extensions.size.takeIf { it > 0 }?.toString()) { open("extensions") }
        SRow("Downloads", value = (if (prefs.getBoolean("set:dlTreeOn", false)) prefs.getString("set:dlTreeName", null) else null) ?: "On My Phone") { open("downloads") }
        // checkForUpdatesToggle — Android-only (user 2026-12-17): on every open, offer a newer GitHub build (Updater.kt)
        Flag(prefs, "Check for Updates", "updateCheck", true)
        // accessibilityRow — Android-only (journal item 48, the user's Chrome Accessibility screenshots): text size page
        SRow("Accessibility", divider = false) { open("accessibility") }
    }
    Group("Tabs", footer = "Allow Safari to automatically close tabs that haven't recently been viewed.") {
        TabLayoutPicker(prefs) { b.tabLayout = it }
        Flag(prefs, "Landscape Tab Bar", "landscapeTabBar", true) { b.landscapeTabBar = it }
        Flag(prefs, "Allow Website Tinting", "websiteTint", true) { b.websiteTint = it }
        SRow("Open Links", value = prefs.getString("set:openLinks", "In Background")) { open("openlinks") }
        SRow("Close Tabs", value = prefs.getString("set:closeTabs", "Manually"), divider = false) { open("closetabs") }
    }
    // profilesGroup — iOS 1466: one row per profile (Personal first) then blue "New Profile"; before any profile exists only
    // "New Profile" and the longer explanation (iOS settings dump)
    Group("Profiles", footer = if (b.profiles.isEmpty()) "Profiles allow you to keep your browsing separated. You may want to set up a profile for work or school. Your history, cookies, and website data will be distinct per profile.\n\nWhen you start using profiles, a default Personal profile will automatically be created based on your current settings. You can create additional profiles, add a name and an icon to each, and also set custom Favorites to personalize the experience."
        else "Profiles allow you to keep your browsing separated. You may want to set up a profile for work or school. Your history, cookies, and website data will be separated per profile.") {
        b.profiles.forEach { p -> SRow(p.name) { open("profile:${p.id}") } }
        SRow("New Profile", chevron = false, color = Ios.Blue, divider = false) { open("newprofile") }
    }
    // Quad9's restart/consent boundary uses the standard grey group footer beside the existing privacy link.
    Group("Privacy & Security", footer = "Quad9 uses encrypted DNS only. If a lookup fails, a warning lets you try again or continue using network DNS for that site and its subdomains in all tabs until restart. Continuing lets the network see the site's name.",
        link = "About Safari & Privacy…", onLink = { open("about") }) {
        Flag(prefs, "Prevent Cross-Site Tracking", "preventTracking", true) { b.applyEngineSettings() }
        // deAmpRow — Android-only (user 2026-12-09 "AMP redirect should be optional"): Google AMP links open the publisher page
        Flag(prefs, "Open AMP Links as Original Page", "deAmp", true)
        // blockAdsRow — the toggle reflects installed/enabled uBlock, never an unconfirmed install request.
        // Browser.refreshExtensions updates this observable list after install, enable, disable and removal.
        val adsEnabled = b.extensions.any { it.id == UBO_ID && it.metaData.enabled }
        SRow("Block Ads", value = if (adsEnabled) "Normal browsing" else null, chevron = false, trailing = {
            IosToggle(adsEnabled) { b.setBlockAds(it) }
        })
        // userScriptsRow — Android-only (user 2026-12-09): opens the User Scripts page (UserScriptsPage)
        SRow("User Scripts", value = if (UserScripts.master.value) "On" else "Off") { open("userscripts") }
        // libreWolfRow — Android-only, off by default (user 2026-12-09 "LibreWolf is a little too aggressive"): no link
        // prefetching + other sites only get the site name of the page you came from + more librewolf.cfg engine prefs
        // (0-RTT off, safe renegotiation, punycode, no WebGPU…; list in fpnoise/experiment/prefs.js LIBREWOLF); applied live
        // through Browser.applyEngineSettings -> FpNoiseExt, no restart (user 2026-12-10 "should not have to fix anything")
        Flag(prefs, "Extra Hardening (LibreWolf)", "libreWolf", false) { b.applyEngineSettings() }
        SRow("Hide IP Address", value = prefs.getString("set:hideIp", "Off")) { open("hideip") }
        SRow("Require Passcode to Unlock Private Browsing", chevron = false, trailing = {
            IosToggle(b.lockPrivate) { b.lockPrivate = it; b.save() }
        })
        Flag(prefs, "Fraudulent Website Warning", "fraudWarning", true) { b.applyEngineSettings() }
        // quad9Row — Android-only (user 2026-12-09 "is there a better service"): Quad9 encrypted DNS blocks malware/phishing
        // domains without Google; read at engine start (startupNetPrefs)
        // applied live (user 2026-12-10 "The user should not have to fix anything themselves"): Quad9Dns.configure sets the
        // runtime TRR mode/URI through GeckoRuntimeSettings; the startup YAML keeps the same choice for the next launch
        Flag(prefs, "Block Dangerous Sites (Quad9)", "quad9", false) { Quad9Dns.configure(b.runtime, it); Diag.log("quad9 switch on=$it applied live") }
        Flag(prefs, "Not Secure Connection Warning", "insecureWarning", false) { b.applyEngineSettings() }
        Flag(prefs, "Highlights", "highlights", false, divider = false)
    }
    Group("History and Website Data") {
        // import / export — system file picker; formats in ImportExport.kt (bookmark HTML from any browser, history JSON, zip)
        val scope = rememberCoroutineScope()
        val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                val d = withContext(Dispatchers.IO) { runCatching { ImportExport.parseFile(ctx, uri) }.getOrNull() }
                ui.toast = if (d == null) "Could not read that file" else ImportExport.apply(b, d)
            }
        }
        val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) scope.launch {
                ui.toast = withContext(Dispatchers.IO) { runCatching { ImportExport.exportTo(ctx, uri, b) }.getOrDefault("Could not save the file") }
            }
        }
        SRow("Import", chevron = false, color = Ios.Blue) { importer.launch(arrayOf("text/html", "application/zip", "application/json", "*/*")) }
        SRow("Export", chevron = false, color = Ios.Blue) { exporter.launch("Safari Export.zip") }
        SRow("Clear History and Website Data", chevron = false, color = Ios.Blue, divider = false) {
            ui.clearHistory = true   // iOS Clear History sheet (ClearHistory.kt)
        }
    }
    Group("Settings for Websites") {
        WEB_SETTINGS.forEachIndexed { i, (title, key) -> SRow(title, divider = i < WEB_SETTINGS.lastIndex) { open("web:$key") } }
    }
    // saveOffline — iOS text names iCloud; here pages you add are kept on the phone as PDF (Browser.saveOffline)
    Group("Reading List", footer = "Automatically save Reading List pages on this phone for offline reading. With no connection, a saved page opens from the phone.") {
        Flag(prefs, "Automatically Save Offline", "saveOffline", false, divider = false)
    }
    Group {
        SRow("Advanced") { open("advanced") }
        // featureFlagsRow — iOS Advanced has "Feature Flags"; ours opens the engine's about:config (all prefs, editable)
        SRow("Feature Flags", divider = false) { b.newTab(b.space, "about:config"); ui.settings = false }
    }
}

/** advancedPage — iOS Settings > Apps > Safari > Advanced (sim dump safrc-1061): [Website Data >] | "Privacy" header:
 *  Advanced Tracking and Fingerprinting Protection (grey value under the title, e.g. "Private Browsing") >, Block All
 *  Cookies (off), Privacy Preserving Ad Measurement (on), Check for Apple Pay (on) | [JavaScript (on)] | [Feature Flags >].
 *  Wired: Block All Cookies, ATFP, JavaScript -> Browser.applyEngineSettings(); Feature Flags -> about:config.
 *  Ad Measurement / Apple Pay have no Gecko equivalent (Apple-only features) and only remember their switch. */
@Composable
private fun AdvancedPage(b: Browser, ui: Ui, prefs: SharedPreferences, open: (String) -> Unit) {
    Group {
        SRow("Website Data", divider = false) { open("webdata") }
    }
    // privacyFooter — Ad Measurement and Apple Pay are Apple-only: Firefox removed its PPA ad-measurement experiment (Mozilla
    // support "Privacy-Preserving Attribution": "never activated and was later removed"; Android had it off, bug 1909729)
    // and GeckoView has no Apple Pay, so the footer says plainly that neither switch changes anything here.
    Group("Privacy", footer = "Allow websites to check if Apple Pay is enabled and if you have an Apple Card account.\n\nPrivacy Preserving Ad Measurement and Apple Pay are Apple services. This browser has neither, so no ad measurement or Apple Pay information is ever shared, whichever way these switches are set.",
        link = "About Safari & Privacy…", onLink = { open("about") }) {
        val fp = prefs.getString("set:fpProtect", "All Browsing") ?: "All Browsing"
        Column(Modifier.fillMaxWidth().clickable { open("fp") }) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Advanced Tracking and Fingerprinting Protection", style = TextStyle(fontSize = 17.sp))
                    Text(fp, style = TextStyle(fontSize = 17.sp, color = Ios.Secondary))
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = Color(0xFFC4C4C6))
            }
            HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Ios.Separator)
        }
        Flag(prefs, "Block All Cookies", "blockAllCookies", false) { b.applyEngineSettings() }
        Flag(prefs, "Privacy Preserving Ad Measurement", "adMeasurement", true)
        Flag(prefs, "Check for Apple Pay", "applePay", true, divider = false)
    }
    Group { Flag(prefs, "JavaScript", "javascript", true, divider = false) { b.applyEngineSettings() } }
    Group { SRow("Feature Flags", divider = false) { b.newTab(b.space, "about:config"); ui.settings = false } }
}

/** siriPage — Settings > Safari > Siri (iOS 26 sim 1387): "Learn from this App" + footer; "Suggestions" header with Show in
 *  App / Show on Home Screen / Suggest App / Suggestion Notifications + footer. Android meaning: Learn + Suggest App + Show
 *  on Home Screen drive the launcher's app shortcuts (Browser.updateSuggestedShortcuts, most-visited sites). Show in App and
 *  Suggestion Notifications have no Android equivalent here and only keep their switch. */
@Composable
private fun SiriPage(b: Browser, prefs: SharedPreferences) {
    Group(footer = "Allow Siri to learn from how you use “Safari” to make suggestions across apps.") {
        Flag(prefs, "Learn from this App", "siriLearn", true, divider = false) { b.updateSuggestedShortcuts() }
    }
    Group("Suggestions", footer = "Allow suggestions and content from “Safari” and Shortcuts for the app to appear in the app, in Search, in widgets, and as notifications. These suggestions and Shortcuts are based on how you use the app.") {
        Flag(prefs, "Show in App", "siriShowInApp", true) { b.updateSuggestedShortcuts() }
        Flag(prefs, "Show on Home Screen", "siriHome", true) { b.updateSuggestedShortcuts() }
        Flag(prefs, "Suggest App", "siriSuggest", true) { b.updateSuggestedShortcuts() }
        Flag(prefs, "Suggestion Notifications", "siriNotify", true, divider = false)
    }
    // useWithGemini — Android counterpart of Siri: lets Gemini (and other AppFunctions assistants, Android 16+) open
    // websites and search in Safari26 (GeminiFunctions.kt)
    val gctx = androidx.compose.ui.platform.LocalContext.current
    Group("Gemini", footer = "Allow Gemini to open websites and search the web in “Safari26”. Needs Android 16 or later.") {
        Flag(prefs, "Use with Gemini", "gemini", true, divider = false) { GeminiFunctions.apply(gctx, it) }
    }
}

/** spotlightPage — Settings > Safari > Search (iOS sim 1391): two switches, Show App in Search / Show Content in Search.
 *  Show Content in Search: your most-visited sites are app shortcuts (Browser.updateSuggestedShortcuts), which launcher
 *  search lists (Pixel Launcher search indexes app shortcuts); off removes them unless a Siri switch still wants them.
 *  Show App in Search: Android launchers always list installed apps; there is no API to hide yourself, so it only keeps its
 *  switch (stated honestly here). */
@Composable
private fun SpotlightPage(b: Browser, prefs: SharedPreferences) {
    Group {
        Flag(prefs, "Show App in Search", "searchShowApp", true)
        Flag(prefs, "Show Content in Search", "searchShowContent", true, divider = false) { b.updateSuggestedShortcuts() }
    }
}

/** quickWebsiteSearchPage — iOS sim 1395: switch + two-paragraph footer; "Website shortcuts" header with the learned sites
 *  (Browser.siteSearches) + footer; Edit/Done top right removes sites (red minus). */
@Composable
private fun QuickWebsiteSearchPage(b: Browser, prefs: SharedPreferences, editing: Boolean) {
    Group(footer = "Use the Smart Search field to search within websites by typing the website name as part of your search.\n\nFor example, type “wiki einstein” to show Wikipedia search results for “einstein”.") {
        Flag(prefs, "Quick Website Search", "qws", true, divider = false)
    }
    val sites = b.siteSearches.keys.sorted()
    if (sites.isNotEmpty()) Group("Website shortcuts", footer = "Quick website search shortcuts are added automatically by searching within a website.") {
        sites.forEachIndexed { i, host ->
            SRow(host, chevron = false, divider = i < sites.lastIndex, icon = if (editing) ({
                Box(Modifier.padding(end = 4.dp).size(22.dp).clip(CircleShape).background(Ios.Red).clickable {
                    b.siteSearches.remove(host); b.saveSiteSearches()
                }, contentAlignment = Alignment.Center) { Box(Modifier.size(10.dp, 2.dp).background(Color.White)) }
            }) else null)
        }
    }
}

/** aboutPrivacyPage — opened by the blue "About Safari & Privacy…" / "About Search & Privacy…" footer links (iOS 1349:
 *  a sheet titled "Safari & Privacy" with one section per privacy setting). Same sections as iOS, but the text is ours and
 *  says what THIS app does (iOS's text describes Apple services we do not have: Private Relay, Apple's servers). */
@Composable
private fun AboutPrivacyPage() {
    val sections = listOf(
        null to "Safari is designed to protect your information and enable you to choose what you share. Use Safari settings to remove and block data that websites can use to track you.",
        "Prevent Cross-Site Tracking" to "Some websites use third-party content providers that can follow you from site to site. With this option on, known trackers are blocked, third-party cookies are kept separate for each site, tracker cookies are cleared regularly, bounce trackers are stopped, known tracking codes are removed from links in Private Browsing, and websites are asked not to sell or share your data.",
        "Advanced Tracking and Fingerprinting Protection" to "Known fingerprinting scripts are blocked, some device details are always hidden, and your local IP address is never shown to video-call code. In Private Browsing (or everywhere, if you choose All Browsing) websites also get Safari-style protections from the browser engine: fixed screen and window size, processor count and font list, no list of speech voices, small per-site changes to canvas and WebGL drawing, small changes to audio readings with the Safari noise engine, and tracking codes removed from links. Some details are hidden, some report common values and some get small changes, so Safari26 does not look identical to Safari on an iPhone, and a test ID that changes between visits does not by itself mean your visits can't be linked. Strongest Protection, off unless you turn it on, hides more, but some websites may look or work differently.",
        "Hide IP Address" to "From Trackers turns on the strongest tracker blocking so known trackers never receive your connection; websites you visit directly still see your IP address. Through Tor sends all browsing through the Tor network, built into this app, so no website sees your IP address (slower, and the first connection takes a little while).",
        "Fraudulent Website Warning" to "When this is on, Safari checks the websites you visit against Google Safe Browsing lists and warns you about suspected phishing or malware sites.",
        "Private Browsing" to "When Private Browsing is on, Safari doesn’t remember the pages you visit, your searches or AutoFill information, and the tabs are not saved. Cookies and website data are thrown away when the tabs close. Screenshots are blocked while Private Browsing is on.",
    )
    Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sections.forEach { (h, t) ->
            if (h != null) Text(h, style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 10.dp))
            Text(t, style = TextStyle(fontSize = 17.sp, lineHeight = 23.sp))
        }
    }
}

/**
 * websiteDataPage — Settings > Advanced > Website Data (iOS 26 sim 1338 / 1344, coord/safari-sim-20261207/NOTES.md):
 * grey caption row "Website Data"; a white group with one row per site (domain left); a separate white row "Remove All
 * Website Data" in red, centred. Top-right Edit -> Done (same Edit machinery as Settings for Websites): each row gets the
 * red minus circle and removes that site's cookies / storage / cache (StorageController.clearDataFromHost).
 * Differences from iOS, on purpose: GeckoView cannot list which sites hold data or how big it is (no such API in GV 162,
 * checked with javap 2026-12-09), so the list is the sites in History (www. dropped, newest first) and there is no size
 * column (iOS shows e.g. "0 bytes"); iOS also lists third-party domains (piano.io) we cannot know about.
 * iOS: Edit is a glass pill / Done a blue pill (1344); ours is the existing blue text button. Status: compile-checked only.
 */
@Composable
private fun WebsiteDataPage(b: Browser, ui: Ui, editing: Boolean) {
    val removed = remember { mutableStateListOf<String>() }
    val sites = b.history.filter { it.profile == b.profile }.mapNotNull { runCatching { android.net.Uri.parse(it.url).host }.getOrNull()?.removePrefix("www.") }
        .filter { it.isNotBlank() }.distinct().filter { it !in removed }
    Text("Website Data", style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 36.dp, top = 18.dp, bottom = 8.dp))
    if (sites.isNotEmpty()) Group {
        sites.forEachIndexed { i, host ->
            SRow(host, chevron = false, divider = i < sites.lastIndex, icon = if (editing) ({
                Box(Modifier.padding(end = 4.dp).size(22.dp).clip(CircleShape).background(Ios.Red).clickable {
                    b.runtime.storageController.clearDataFromHost(host, StorageController.ClearFlags.ALL)
                    b.runtime.storageController.clearDataFromHost("www.$host", StorageController.ClearFlags.ALL)
                    removed += host
                    Diag.log("websiteData remove $host")
                }, contentAlignment = Alignment.Center) { Box(Modifier.size(10.dp, 2.dp).background(Color.White)) }
            }) else null)
        }
    }
    Spacer(Modifier.height(24.dp))
    // removeAllRow — white rounded row, red centred "Remove All Website Data" (faded while editing, iOS 1344)
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Ios.Card)
        .clickable(enabled = !editing) {
            ui.confirm = ConfirmSpec("Remove All Website Data?", "This will remove cookies and other website data.", "Remove Now", destructive = true) {
                b.runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES or StorageController.ClearFlags.COOKIES or
                    StorageController.ClearFlags.DOM_STORAGES or StorageController.ClearFlags.SITE_DATA)
                removed += sites
                Diag.log("websiteData removeAll ${sites.size}")
                ui.toast = "Website data removed"
            }
        }, contentAlignment = Alignment.Center) {
        Text("Remove All Website Data", style = TextStyle(fontSize = 17.sp, color = if (editing) Ios.Red.copy(alpha = 0.45f) else Ios.Red))
    }
}

/** Settings for Websites rows: title -> key used by Browser.site() ("zoom" is the global text/page zoom instead). */
// siteSettingsMore — Android-only rows after iOS's six (user 2026-12-10: the Chrome site settings, "I just want those
// settings", not Chrome's look). Only what GeckoView 162 can ask about (GeckoSession.PermissionDelegate PERMISSION_*):
// Auto-Play (Safari for Mac's three choices), DRM, VR, storage, cross-site cookies, local network, loopback ("apps on
// this phone"). Chrome's NFC / USB / Serial / motion sensors / file editing have no GeckoView permission.
private val WEB_SETTINGS = listOf("Page Zoom" to "zoom", "Request Desktop Website" to "desktop", "Reader" to "reader",
    "Camera" to "camera", "Microphone" to "microphone", "Location" to "location",
    "Auto-Play" to "autoplay", "Protected Media Playback" to "drm", "Virtual Reality" to "xr", "Device Storage" to "storage",
    "Cookies and Website Data" to "cookies", "Local Network" to "localnet", "Apps on This Phone" to "loopback")

/** webDefaultPage — the default for ALL websites, iOS dumps safrc-1031..1056: Page Zoom "Page Zoom On All Websites"
 *  50%..300% (check on the chosen one; ours = Browser.setTextSize, the same zoom the page "A 100% A" control uses);
 *  Request Desktop Website / Reader: header "... On" + "All Websites" switch; Camera / Microphone / Location:
 *  "<X> Access On All Websites" Ask / Deny / Allow. Saved as "siteDefault:<key>", read by Browser.site() whenever a
 *  site has no own setting (page ••• > Website Settings). iOS's per-site list under it (Edit) is not built. */
@Composable
private fun WebDefaultPage(b: Browser, prefs: SharedPreferences, key: String, editing: Boolean) {
    val title = WEB_SETTINGS.first { it.second == key }.first
    when (key) {
        "zoom" -> {
            val opts = listOf(50, 75, 85, 100, 115, 125, 150, 175, 200, 250, 300)
            var sel by remember { mutableStateOf((b.fontFactor * 100).roundToInt()) }
            Group("Page Zoom On All Websites") {
                opts.forEachIndexed { i, pct ->
                    SRow("$pct%", chevron = false, divider = i < opts.lastIndex,
                        trailing = { if (sel == pct) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                        sel = pct; b.setTextSize(pct / 100f)
                    }
                }
            }
            // forceZoomRow — Android-only (user 2026-12-09, moved here from General): pinch-zoom every page even if it sets
            // user-scalable=no, like iOS Safari always does. Gecko: GeckoRuntimeSettings.forceUserScalableEnabled.
            Group(footer = "Lets you pinch to zoom on every website, even ones that try to turn zooming off.") {
                Flag(prefs, "Force Enable Zoom", "forceZoom", true, divider = false) { b.applyEngineSettings() }
            }
        }
        "desktop", "reader" -> Group(if (key == "desktop") "Request Desktop Website On" else "Automatically Use Reader On") {
            var on by remember { mutableStateOf(prefs.getString("siteDefault:$key", "no") == "yes") }
            SRow("All Websites", chevron = false, divider = false, trailing = {
                IosToggle(on) { on = it; prefs.edit().putString("siteDefault:$key", if (it) "yes" else "no").apply() }
            })
        }
        // autoPlayPage — Safari for Mac Websites > Auto-Play (Apple Safari User Guide): Allow All Auto-Play / Stop Media
        // with Sound (default, what we always did) / Never Auto-Play. Read by Browser (PERMISSION_AUTOPLAY_*).
        "autoplay" -> Group("Auto-Play On All Websites") {
            val opts = listOf("Allow All Auto-Play" to "all", "Stop Media with Sound" to "stop", "Never Auto-Play" to "never")
            var sel by remember { mutableStateOf(prefs.getString("siteDefault:autoplay", "stop") ?: "stop") }
            opts.forEachIndexed { i, (label, v) ->
                SRow(label, chevron = false, divider = i < opts.lastIndex,
                    trailing = { if (sel == v) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                    sel = v; prefs.edit().putString("siteDefault:autoplay", v).apply()
                }
            }
        }
        else -> Group("$title Access On All Websites") {
            val opts = listOf("Ask" to "ask", "Deny" to "deny", "Allow" to "allow")
            var sel by remember { mutableStateOf(prefs.getString("siteDefault:$key", "ask") ?: "ask") }
            opts.forEachIndexed { i, (label, v) ->
                SRow(label, chevron = false, divider = i < opts.lastIndex,
                    trailing = { if (sel == v) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                    sel = v; prefs.edit().putString("siteDefault:$key", v).apply()
                }
            }
        }
    }
    if (key != "zoom") SiteList(b, prefs, key, editing)
}

/** siteList — iOS "Other Websites" list under a Settings for Websites page: every site with its own setting (set from
 *  the page ••• > Website Settings), its value on the right. Tap cycles the value; in Edit mode a red minus removes
 *  the site's own setting so it follows the default again. Values live in prefs "site:<host>:<key>" (Browser.site). */
@Composable
private fun SiteList(b: Browser, prefs: SharedPreferences, key: String, editing: Boolean) {
    val opts = when (key) { "desktop", "reader" -> listOf("yes", "no"); "autoplay" -> listOf("all", "stop", "never"); else -> listOf("ask", "deny", "allow") }
    fun label(v: String) = when (v) { "yes" -> "On"; "no" -> "Off"; "all" -> "Allow All"; "stop" -> "Stop Media with Sound"; "never" -> "Never"
        else -> v.replaceFirstChar { it.uppercase() } }
    val sites = remember(key) {
        mutableStateListOf<Pair<String, String>>().apply {
            prefs.all.forEach { (k, v) -> if (k.startsWith("site:") && k.endsWith(":$key") && v is String) add(k.removePrefix("site:").removeSuffix(":$key") to v) }
            sortBy { it.first }
        }
    }
    if (sites.isEmpty()) return
    Group("Other Websites") {
        sites.forEachIndexed { i, (host, v) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = !editing) {
                val nv = opts[(opts.indexOf(v) + 1) % opts.size]; b.setSite(host, key, nv); sites[i] = host to nv
            }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (editing) Box(Modifier.padding(end = 12.dp).size(22.dp).clip(CircleShape).background(Ios.Red).clickable {
                    prefs.edit().remove("site:$host:$key").apply(); sites.removeAt(i)
                }, contentAlignment = Alignment.Center) { Box(Modifier.size(10.dp, 2.dp).background(Color.White)) }
                Text(host, Modifier.weight(1f), style = TextStyle(fontSize = 17.sp), maxLines = 1)
                Text(label(v), style = TextStyle(fontSize = 17.sp, color = Ios.Secondary))
            }
            if (i < sites.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Ios.Separator)
        }
    }
}

/** extensionsPage — iOS Settings > Safari > Extensions (dump safrc: header "No Extensions Installed", footer
 *  "Extensions customize the way Safari works…", [More Extensions >]). Ours runs real Firefox add-ons through
 *  GeckoView: each installed add-on is a row with an on/off switch (tap the name to remove it); More Extensions opens
 *  addons.mozilla.org, where "Add to Firefox" installs (Browser.installExtension, after the Add “name”? alert).
 *  Add-on buttons and popups are in the Page Menu (Menus.kt extensionButtons); add-on tabs.create / update / remove and
 *  runtime.openOptionsPage are handled in Browser.kt (extensionTabs). */
@Composable
private fun ExtensionsPage(b: Browser, ui: Ui) {
    LaunchedEffect(Unit) { b.refreshExtensions() }
    val list = b.extensions
    Group(if (list.isEmpty()) "No Extensions Installed" else null,
        footer = "Extensions customize the way Safari works. Extensions can change the appearance or behavior of web content, add buttons to Safari, and more.") {
        list.forEachIndexed { i, e ->
            val name = e.metaData.name ?: e.id
            val opts = e.metaData.optionsPageUrl
            SRow(name, chevron = false, divider = i < list.lastIndex || opts != null, trailing = {
                IosToggle(e.metaData.enabled) { on -> b.setExtensionEnabled(e, on) }
            }) { ui.confirm = ConfirmSpec("Remove “$name”?", "The extension and its data will be removed.", "Remove", destructive = true) { b.removeExtension(e) } }
            // extensionSettingsRow — the add-on's own options page (manifest options_ui): in the add-on sheet over Settings,
            // or in a new tab when the add-on asks for that (openOptionsPageInTab)
            if (opts != null) SRow("Extension Settings", divider = i < list.lastIndex) {
                if (e.metaData.openOptionsPageInTab) { b.newTab(b.space, opts); ui.settings = false } else b.openExtPopup(name, opts)
            }
        }
    }
    Group { SRow("More Extensions", divider = false) { b.newTab(b.space, "https://addons.mozilla.org/android/"); ui.settings = false } }
}

/** choicePage — plain check-mark list stored in one pref (Hide IP Address: From Trackers / Off, iOS dump safrc-1024).
 *  Hide IP "From Trackers" -> Browser.applyEngineSettings blocks every known tracker request (no Apple relay here). */
@Composable
private fun ChoicePage(prefs: SharedPreferences, pref: String, opts: List<String>, def: String, onPick: () -> Unit = {}) {
    var sel by remember { mutableStateOf(prefs.getString(pref, def) ?: def) }
    Group {
        opts.forEachIndexed { i, name ->
            SRow(name, chevron = false, divider = i < opts.lastIndex,
                trailing = { if (sel == name) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                sel = name; prefs.edit().putString(pref, name).commit(); onPick()
            }
        }
    }
}

/** autoFillPage — iOS shot 0981: intro text; card 1 "Use Contact Info" switch + "My Info" (greyed while off); card 2
 *  "Credit Cards" switch + "Saved Credit Cards". Firefox model behind it: Gecko's address / card autofill reads the
 *  encrypted lists in Logins.kt and gets nothing while a switch is off. iOS "My Info" picks a Contacts card; here it
 *  lists the addresses saved from forms (Firefox "Manage addresses"). Footer replaces iOS's Wallet line. */
@Composable
private fun AutoFillPage(b: Browser, prefs: SharedPreferences, open: (String) -> Unit) {
    var contact by remember { mutableStateOf(prefs.getBoolean("set:autofillContact", false)) }
    val me = remember { b.logins.savedAddresses().firstOrNull()?.first?.second }
    Group("Automatically fill out web forms using your contact or credit card info.") {
        SRow("Use Contact Info", chevron = false, trailing = {
            IosToggle(contact) { contact = it; prefs.edit().putBoolean("set:autofillContact", it).commit() }
        })
        SRow("My Info", value = me ?: "None", color = if (contact) Color.Black else Ios.Secondary, divider = false) { if (contact) open("myinfo") }
    }
    Group(footer = "Cards you choose to save when you pay on a website are kept encrypted on this phone.") {
        Flag(prefs, "Credit Cards", "autofillCards", true)
        SRow("Saved Credit Cards", divider = false) { open("cards") }
    }
    // phoneAutofill — Android autofill service (Chrome "Autofill using another service"); pick the service in Android Settings
    Group(footer = "Let your phone’s AutoFill service, such as Google or another password manager, fill passwords and forms on websites. Choose the service in Android Settings > Passwords & accounts.") {
        Flag(prefs, "Use Phone AutoFill Service", "androidAutofill", true, divider = false) { b.androidAutofill = it }
    }
}

/** savedAutofillPage — the saved addresses (My Info) or cards; tap one to delete it after a confirm. */
@Composable
private fun SavedAutofillPage(b: Browser, ui: Ui, cards: Boolean) {
    var tick by remember { mutableStateOf(0) }
    val items = remember(tick) { if (cards) b.logins.savedCards() else b.logins.savedAddresses() }
    val kind = if (cards) "cards" else "addr"
    Group(if (items.isEmpty()) (if (cards) "No Saved Cards" else "No Saved Addresses") else null,
        footer = if (cards) "Safari asks to save a card when you submit a payment form." else "Safari asks to save an address when you submit a form with “Use Contact Info” on.") {
        items.forEachIndexed { i, (head, sub) ->
            val (guid, title) = head
            Column(Modifier.fillMaxWidth().clickable {
                ui.confirm = ConfirmSpec("Delete “$title”?", "It will no longer be filled into forms.", "Delete", destructive = true) {
                    b.logins.delete(kind, guid); tick++ }
            }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(title, style = TextStyle(fontSize = 17.sp))
                if (sub.isNotBlank()) Text(sub, style = TextStyle(fontSize = 15.sp, color = Ios.Secondary))
            }
            if (i < items.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Ios.Separator)
        }
    }
}

/** downloadsPage — iOS dump safrc-1004: "Store Downloaded Files On:" with the checked local Downloads folder (Android
 *  saves to the phone's Downloads via MediaStore; no iCloud row), then the picked folder's row (blue check when chosen)
 *  and "Other…" (system folder picker; 2026-12-10, item 48 — the iOS order of a picked folder row is from memory, sim
 *  capture UNVERIFIED), its footer, then
 *  "Remove Download List Items". Below: the download list itself (Firefox Downloads screen) — tap to open a file. */
@Composable
private fun DownloadsPage(b: Browser, prefs: SharedPreferences, open: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // otherFolder — iOS "Other…" (Settings > Apps > Safari > Downloads opens the Files folder picker). Android's equivalent is
    // the system folder picker (ACTION_OPEN_DOCUMENT_TREE) with a persistable read+write grant (developer.android.com
    // "Access documents and other files from shared storage", read 2026-12-10). DownloadService writes into it.
    var treeOn by remember { mutableStateOf(prefs.getBoolean("set:dlTreeOn", false)) }
    var treeName by remember { mutableStateOf(prefs.getString("set:dlTreeName", null)) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, flags)
            // apps can hold only a limited number of grants: give back the previous folder's
            prefs.getString("set:dlTree", null)?.let(android.net.Uri::parse)?.takeIf { it != uri }
                ?.let { old -> runCatching { ctx.contentResolver.releasePersistableUriPermission(old, flags) } }
            val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
            val guess = docId.substringAfterLast(':').substringAfterLast('/').ifEmpty { "Folder" }
            prefs.edit().putString("set:dlTree", uri.toString()).putBoolean("set:dlTreeOn", true).putString("set:dlTreeName", guess).apply()
            treeOn = true; treeName = guess
            Diag.log("downloads folder picked id=$docId")
            scope.launch {   // the provider's own display name (cloud folders have opaque ids)
                val n = withContext(Dispatchers.IO) { runCatching {
                    ctx.contentResolver.query(android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, docId),
                        arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() }
                if (!n.isNullOrBlank()) { treeName = n; prefs.edit().putString("set:dlTreeName", n).apply() }
            }
        } catch (e: Exception) { Diag.log("downloads folder pick failed: $e") }
    }
    val check: @Composable () -> Unit = { Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }
    Group("Store Downloaded Files On:", footer = "Store downloads only on this device, and do not make them available on other devices.") {
        SRow("On My Phone", value = "Downloads", chevron = false, trailing = if (!treeOn) check else null) {
            treeOn = false; prefs.edit().putBoolean("set:dlTreeOn", false).apply()
        }
        treeName?.let { n -> SRow(n, chevron = false, trailing = if (treeOn) check else null) {
            treeOn = true; prefs.edit().putBoolean("set:dlTreeOn", true).apply()
        } }
        SRow("Other…", chevron = false, divider = false) { folderPicker.launch(null) }
    }
    Group { SRow("Remove Download List Items", value = prefs.getString("set:dlExpire", "After one day"), divider = false) { open("dlexpire") } }
    if (b.downloads.isNotEmpty()) Group("Downloads") {
        b.downloads.forEachIndexed { i, d ->
            SRow(d.name, chevron = false, divider = i < b.downloads.lastIndex) {
                val u = d.uri ?: return@SRow
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(u), d.mime.ifBlank { "*/*" })
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { Diag.log("open download failed: $it") }
            }
        }
    }
}

/** userScriptsPage — Settings > User Scripts, laid out like AdGuard's "Userscripts" screen (user screenshots 2026-12-09):
 *  big blue puzzle-piece icon, title and one-line explanation centred at the top; a card with the master "User Scripts"
 *  switch; a card with the blue "+ Add userscript" row (opens UserScriptAddPage) and one row per installed script (name,
 *  grey description up to 3 lines, thin vertical divider, its own switch; tap the text to delete it). Engine: UserScripts.kt. */
@Composable
private fun UserScriptsPage(ui: Ui, open: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Extension, null, Modifier.size(64.dp), tint = Ios.Blue)
        Text("User Scripts", style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 12.dp))
        Text("Add user scripts to change how websites look and work. They run on the websites each script names.",
            style = TextStyle(fontSize = 17.sp, color = Ios.Secondary, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            modifier = Modifier.padding(top = 8.dp))
    }
    Group {
        SRow("User Scripts", chevron = false, divider = false,
            icon = { Icon(Icons.Outlined.Extension, null, Modifier.size(26.dp), tint = Ios.Blue) },
            trailing = { IosToggle(UserScripts.master.value) { UserScripts.setMaster(it) } })
    }
    Group(footer = "Only add scripts from developers you trust. A script can read and change everything on the websites it runs on.") {
        SRow("Add userscript", chevron = false, color = Ios.Blue, divider = UserScripts.list.isNotEmpty(),
            icon = { Icon(Icons.Filled.Add, null, Modifier.size(26.dp), tint = Ios.Blue) }) { open("usadd") }
        UserScripts.list.forEachIndexed { i, s ->
            // userScriptRow — name, grey description, thin vertical divider, switch (AdGuard layout)
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable {
                    ui.confirm = ConfirmSpec("Delete “${s.name}”?", "The script is removed from Safari26.", "Delete", destructive = true) { UserScripts.remove(s.id) }
                }) {
                    Text(s.name, fontSize = 17.sp)
                    if (s.description.isNotEmpty()) Text(s.description, style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                Box(Modifier.padding(horizontal = 12.dp).width(0.5.dp).height(44.dp).background(Ios.Separator))
                IosToggle(s.enabled) { UserScripts.setEnabled(s.id, it) }
            }
            if (i < UserScripts.list.lastIndex) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 20.dp), thickness = 0.5.dp, color = Ios.Separator)
        }
    }
}

/** userScriptAddPage — "Add userscript" (AdGuard's add sheet as a Settings page): warning lines (black, then orange),
 *  "Userscript address" field (web address or local file path), blue Add pill, outlined Browse button (system file
 *  picker). Loads + parses the script (UserScripts.load / parse) and goes back to the list on success. */
@Composable
private fun UserScriptAddPage(ui: Ui, done: () -> Unit) {
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val finish: (String?, String?, String) -> Unit = { code, err, src ->
        busy = false
        val s = code?.let { UserScripts.parse(it, src) }
        when {
            s != null -> { ui.toast = UserScripts.add(s); done() }
            err != null -> ui.toast = "Could not load: $err"
            else -> ui.toast = "That file is not a user script"
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; UserScripts.load(uri.toString()) { c, e -> finish(c, e, uri.toString()) } }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("User scripts can access your data on the websites they run on", style = TextStyle(fontSize = 17.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center))
        Text("Use only user scripts from trusted developers", style = TextStyle(fontSize = 17.sp, color = Color(0xFFFF9500),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center), modifier = Modifier.padding(top = 16.dp))
    }
    Text("Userscript address", style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 36.dp, top = 16.dp, bottom = 8.dp))
    androidx.compose.foundation.text.BasicTextField(address, { address = it }, singleLine = true,
        textStyle = TextStyle(fontSize = 17.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(Ios.Blue),
        decorationBox = { inner -> Box { if (address.isEmpty()) Text("Enter URL or a local file path", fontSize = 17.sp, color = Color(0xFFC4C4C6)); inner() } },
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ios.Card).padding(horizontal = 20.dp, vertical = 16.dp))
    Spacer(Modifier.height(24.dp))
    BluePill(if (busy) "Adding…" else "Add", Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        val a = address.trim()
        if (a.isEmpty()) { ui.toast = "Enter an address"; return@BluePill }
        if (!busy) { busy = true; UserScripts.load(a) { c, e -> finish(c, e, a) } }
    }
    Spacer(Modifier.height(12.dp))
    // browseButton — white pill with a thin dark outline (AdGuard "Browse")
    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
        .border(1.dp, Color(0xFF1C1C1E), RoundedCornerShape(26.dp)).clickable { picker.launch(arrayOf("*/*")) },
        contentAlignment = Alignment.Center) { Text("Browse", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}

/** fingerprintPage — Off / Private Browsing / All Browsing, check mark on the chosen one (same look as EnginePage). */
@Composable
private fun FingerprintPage(b: Browser, prefs: SharedPreferences) {
    val opts = listOf("Off", "Private Browsing", "All Browsing")
    var sel by remember { mutableStateOf(prefs.getString("set:fpProtect", "All Browsing") ?: "All Browsing") }
    Group {
        opts.forEachIndexed { i, name ->
            SRow(name, chevron = false, divider = i < opts.lastIndex,
                trailing = { if (sel == name) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                sel = name; prefs.edit().putString("set:fpProtect", name).commit(); b.applyEngineSettings()
            }
        }
    }
    // noiseEngineGroup — Android-only (user 2026-12-09 "a comparison between Gecko's noise and Safari… maybe a switch"):
    // Purpose: choose whose style the protection follows (Safari / Firefox), also for Strongest, via Browser.applyEngineSettings.
    // Invocation/Visual: two white check rows Safari / Firefox, blue check beside selection.
    // Contract: the AdGuard switch below ADDS to the engine chosen here (user 2026-12-10); only Safari audio pauses for it.
    // Verification: resolver and desktop lab; Compose screen is not exercised by the desktop rig.
    var engine by remember { mutableStateOf(prefs.getString("set:noiseEngine", "Safari") ?: "Safari") }
    var adguard by remember { mutableStateOf(prefs.getBoolean("set:adguardFp", false)) }
    Group("Noise Engine", footer = (if (adguard) "AdGuard Fingerprint Blocker is on: it adds its own canvas changes on top of the engine chosen here and handles page audio. " else "") +
        "Canvas and WebGL pictures get small per-site changes from the browser engine, so most images and codes should keep working. " +
        (if (adguard) "Safari's audio changes are paused while AdGuard runs."
        else "Both engines add Safari-style changes to audio readings in pages and their frames; audio processed inside audio worklets is not covered. Canvas, WebGL and audio readings change on every page load. Status: ${FpNoiseExt.status.value}.") + " With Strongest on, Firefox returns random data for canvas reads, like Tor Browser; Safari keeps the small per-site changes. Changes apply to pages you open or reload.") {
        listOf("Safari", "Firefox").forEachIndexed { i, name ->
            SRow(name, chevron = false, divider = i < 1,
                trailing = { if (engine == name) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Ios.Blue) }) {
                engine = name; prefs.edit().putString("set:noiseEngine", name).commit(); b.applyEngineSettings()
                Diag.log("noiseEngine -> $name")
            }
        }
    }
    // adguardFpRow — AdGuard moved from a Noise Engine choice to its own optional switch (user 2026-12-10 "Adguard I thought
    // could be an optional toggle like the u block"); same row look as Block Ads. On = an ADD-ON: AdGuard's page script adds
    // canvas changes on top of the engine and owns page audio (FingerprintPolicy adguard); the engine targets stay as they are. An old
    // "AdGuard" engine choice is moved to this switch at start-up (Browser init).
    Group(footer = "AdGuard FingerprintingBlocker (LGPL-3.0) fakes canvas readings in all pages and frames (its audio faking did not change our test page's audio reading), with a key per domain renewed after 24 hours. Notifications are off. It adds to the browser engine's protection, which stays on (including Strongest); only Safari's audio changes pause while it runs. In tests it moved saved canvas pictures by 2 pixels, so photo tools may misbehave. Page scripts only; workers are not covered. Status: ${UserScripts.status.value}.") {
        SRow("AdGuard Fingerprint Blocker", chevron = false, divider = false, trailing = {
            IosToggle(adguard) { adguard = it; prefs.edit().putBoolean("set:adguardFp", it).commit(); b.applyEngineSettings(); Diag.log("adguardFp -> $it") }
        })
    }
    // strongestFp — Android-only extra (user 2026-12-09 "I want the strongest fingerprint protection"); OFF by default since
    // 2026-12-10 (user: everyday protection that keeps sites working by default, the real strongest as an opt-in; asked once
    // at first start by Tabs.kt StrongestAskSheet). Supersedes "Make Strongest on by default" from earlier the same day.
    // Per Noise Engine since 2026-12-10 (user: "advanced protection do different things depending on ... Firefox or Safari"):
    // FingerprintPolicy "+AllTargets" for Firefox, SAFARI_STRONGEST for Safari.
    Group(footer = "Off by default. When on, the browser engine's fingerprinting protections apply in all browsing, in the style of the Noise Engine above: with Firefox, all of them, and canvas reads return random data, like Tor Browser; with Safari, all except the ones that would replace pictures with random data, so pictures keep small per-site changes, and pictures inside frames from other websites can't be read. It hides more but does not make everyone look alike. It also adds Tor Browser's settings: no WebGL2, no shared-memory timers, no video calls, camera or microphone on websites, Mozilla's per-site fixes switched off, and one emoji font. Some websites may look or work differently, such as photo editors with Firefox and sites that use 3D or calls. Changes apply right away, except shared memory, which follows at the next app start. Safari-style screen sizes are still planned.") {
        Flag(prefs, "Strongest Protection", "strongestFp", false, divider = false) { b.applyEngineSettings() }
    }
}

/** tabLayoutPicker — three phone outlines Compact / Bottom / Top with a round check under the chosen one. */
@Composable
private fun TabLayoutPicker(prefs: SharedPreferences, onPick: (String) -> Unit) {
    var sel by remember { mutableStateOf(prefs.getString("set:tabLayout", "Compact") ?: "Compact") }
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Compact", "Bottom", "Top").forEach { name ->
                val on = sel == name
                Column(Modifier.clickable { sel = name; prefs.edit().putString("set:tabLayout", name).apply(); onPick(name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(36.dp, 64.dp).border(2.dp, if (on) Ios.Blue else Color(0xFF8E8E93), RoundedCornerShape(9.dp))) {
                        val barAlign = if (name == "Top") Alignment.TopCenter else Alignment.BottomCenter
                        Box(Modifier.align(barAlign).padding(5.dp).fillMaxWidth().height(if (name == "Compact") 4.dp else 6.dp)
                            .clip(RoundedCornerShape(2.dp)).background(if (on) Ios.Blue else Color(0xFF8E8E93)))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(name, style = TextStyle(fontSize = 13.sp))
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.size(22.dp).clip(CircleShape).then(if (on) Modifier.background(Ios.Blue) else Modifier.border(1.dp, Color(0xFFC4C4C6), CircleShape)),
                        contentAlignment = Alignment.Center) { if (on) Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = Color.White) }
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Ios.Separator)
    }
}

/** group — optional grey header, white rounded card, optional grey footer. */
@Composable
private fun Group(header: String? = null, footer: String? = null, link: String? = null, onLink: (() -> Unit)? = null,
                  content: @Composable ColumnScope.() -> Unit) {
    if (header != null) Text(header, Modifier.padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp), style = TextStyle(fontSize = 15.sp, color = Ios.Secondary))
    else Spacer(Modifier.height(24.dp))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ios.Card), content = content)
    // footerLink — grey footer text with a blue "About … & Privacy…" link at its end (iOS 1385 / 1301); tap opens the About page
    if (footer != null || link != null) Text(androidx.compose.ui.text.buildAnnotatedString {
        if (footer != null) append(footer)
        if (link != null) { if (footer != null) append(" "); pushStyle(androidx.compose.ui.text.SpanStyle(color = Ios.Blue)); append(link); pop() }
    }, Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp).then(if (onLink != null) Modifier.clickable(onClick = onLink) else Modifier),
        style = TextStyle(fontSize = 13.sp, color = Ios.Secondary, lineHeight = 17.sp))
}

/** settingsRow — 52 pt row: optional app icon, title, grey value, chevron or a custom trailing control, inset hairline. */
@Composable
private fun SRow(title: String, value: String? = null, chevron: Boolean = true, color: Color = Color.Black, divider: Boolean = true,
                 icon: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { icon(); Spacer(Modifier.width(14.dp)) }
            Text(title, Modifier.weight(1f).padding(vertical = 8.dp), style = TextStyle(fontSize = 17.sp, color = color))
            if (value != null) Text(value, Modifier.padding(start = 8.dp), style = TextStyle(fontSize = 17.sp, color = Ios.Secondary), maxLines = 1)
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
            else if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = Color(0xFFC4C4C6))
        }
        if (divider) HorizontalDivider(Modifier.padding(start = if (icon != null) 60.dp else 16.dp), thickness = 0.5.dp, color = Ios.Separator)
    }
}

/** accessibilityPage — Settings > General > Accessibility (Android-only; journal item 48, the user's Chrome screenshots).
 *  Each row is mapped to GeckoView 162 (api.txt + GeckoRuntimeSettings.java read 2026-12-10) and wired like Firefox 162's
 *  AccessibilityFragment:
 *   - "Use Phone Text Size" switch = automaticFontSizeAdjustment + fontInflation (Firefox "Automatic font sizing"). Off by
 *     default so pages keep our own size; turning it off puts that size back (Browser.applyEngineSettings).
 *   - Text Size: a sample sentence drawn at the chosen size + percent, then a slider between a small and a large "A"
 *     (iOS Display & Text Size layout). Same value as the page menu's A buttons (runtime fontSizeFactor); greyed while
 *     the phone size is used. The open page reloads when the finger lifts (GeckoView: size changes need a reload).
 *  Not in GeckoView 162: Chrome's Text Contrast and Caret Browsing. Chrome's zoom rows live in Settings for Websites >
 *  Page Zoom (with Force Enable Zoom); Simplified View = Reader. Logs "a11y ..." to Diag. Status: compile-checked only. */
@Composable
private fun AccessibilityPage(b: Browser, prefs: SharedPreferences) {
    var phone by remember { mutableStateOf(prefs.getBoolean("set:phoneTextSize", false)) }
    val reload: () -> Unit = { Diag.log("a11y textSize=${b.fontFactor} phone=$phone"); b.currentTab?.session?.reload() }
    Group(footer = "Text on websites follows the text size in your phone's settings. Turn this off to choose the size below.") {
        SRow("Use Phone Text Size", chevron = false, divider = false, trailing = {
            IosToggle(phone) { phone = it; prefs.edit().putBoolean("set:phoneTextSize", it).commit(); b.applyEngineSettings(); reload() }
        })
    }
    val ink = if (phone) Ios.Secondary else Color.Black
    Group("Text Size", footer = "Makes text on websites larger or smaller. The A buttons in the page menu change the same size.") {
        // textSizePreview — one black sample sentence at the chosen size, grey percent at the right (all grey when the phone size is used)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Text on websites will be this size.", Modifier.weight(1f), style = TextStyle(fontSize = (17f * b.fontFactor).sp, color = ink))
            Text("${(b.fontFactor * 100).roundToInt()}%", Modifier.padding(start = 8.dp), style = TextStyle(fontSize = 17.sp, color = Ios.Secondary))
        }
        HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = Ios.Separator)
        // textSizeSlider — small "A" at the left, iOS slider in the middle, large "A" at the right
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("A", style = TextStyle(fontSize = 14.sp, color = ink))
            IosSlider(b.fontFactor, 0.5f..3f, 0.1f, enabled = !phone, modifier = Modifier.weight(1f).padding(horizontal = 12.dp), onEnd = reload) { b.setTextSize(it) }
            Text("A", style = TextStyle(fontSize = 24.sp, color = ink))
        }
    }
}

/** iosSlider — iOS UISlider look: thin 4 dp grey track, blue fill up to the thumb, 28 dp white round thumb with a soft
 *  shadow. Press or drag along it; the value snaps to [step]; grey and inert when not [enabled]. [onEnd] runs once when
 *  the finger lifts. */
@Composable
private fun IosSlider(value: Float, range: ClosedFloatingPointRange<Float>, step: Float, enabled: Boolean, modifier: Modifier = Modifier,
                      onEnd: () -> Unit = {}, onChange: (Float) -> Unit) {
    val thumb = 28.dp
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    val span = range.endInclusive - range.start
    BoxWithConstraints(modifier.height(44.dp).then(if (!enabled) Modifier else Modifier.pointerInput(range, step) {
        awaitEachGesture {
            val t = thumb.toPx()
            fun pick(x: Float) {
                val f = ((x - t / 2) / (size.width - t)).coerceIn(0f, 1f)
                val v = (range.start + Math.round(f * span / step) * step).coerceIn(range.start, range.endInclusive)
                if (v != cur) change(v)
            }
            val down = awaitFirstDown(); down.consume(); pick(down.position.x)
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                c.consume(); pick(c.position.x)
            }
            end()
        }
    }), contentAlignment = Alignment.CenterStart) {
        val frac = ((value - range.start) / span).coerceIn(0f, 1f)
        val travel = maxWidth - thumb
        Box(Modifier.padding(horizontal = thumb / 2).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x29787880)))
        Box(Modifier.padding(start = thumb / 2).width(travel * frac).height(4.dp).clip(CircleShape).background(if (enabled) Ios.Blue else Color(0xFFC4C4C6)))
        Box(Modifier.offset(x = travel * frac).size(thumb).shadow(3.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** flagRow — toggle row saved as pref "set:<key>". */
@Composable
private fun Flag(prefs: SharedPreferences, title: String, key: String, def: Boolean, divider: Boolean = true, onChange: (Boolean) -> Unit = {}) {
    var v by remember { mutableStateOf(prefs.getBoolean("set:$key", def)) }
    // commit() (not apply()) so onChange -> Browser.applyEngineSettings() reads the new value
    SRow(title, chevron = false, divider = divider, trailing = { IosToggle(v) { v = it; prefs.edit().putBoolean("set:$key", it).commit(); onChange(it) } })
}

/** iosToggle — iOS 26 pill switch (64x28 track, 38x24 pill knob), green when on; tween slide, no physics. */
@Composable
internal fun IosToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 24.dp else 2.dp, tween(200, easing = IosEase), label = "toggleX")
    val c by animateColorAsState(if (on) SetGreen else Color(0x29787880), tween(200, easing = IosEase), label = "toggleC")
    Box(Modifier.size(64.dp, 28.dp).clip(CircleShape).background(c).clickable { onChange(!on) }) {
        Box(Modifier.offset(x = x, y = 2.dp).size(38.dp, 24.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** appIcon — 30 pt rounded square app icon with a white glyph (Siri / Search rows). */
@Composable
private fun AppIcon(brush: Brush, glyph: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(brush), contentAlignment = Alignment.Center) {
        Icon(glyph, null, Modifier.size(18.dp), tint = Color.White)
    }
}
