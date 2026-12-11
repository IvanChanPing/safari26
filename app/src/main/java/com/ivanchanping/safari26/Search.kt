package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.mozilla.geckoview.GeckoSession
import java.net.URLEncoder
import java.util.Locale

/**
 * Search.kt — address-bar focus ("Search or enter website") and Find on Page, from the iOS capture (NOTES.md 0114-0149):
 *  - SearchOverlay: field floats above the keyboard with the whole URL selected, clear (x) inside, separate round X right.
 *    Untouched = Start Page behind; typing = "Google Suggestions" rows (magnifier · text · ↖ fill-in arrow) +
 *    "On This Page (N matches)" → Find "q". Suggestions: suggestqueries.google.com client=firefox, JSON ["q",[...]] (read 2026-12-09).
 *  - FindBar: blue round ✓ (done) · pill field (magnifier, text, "1 of 67", clear) · up/down chevron pill; Gecko SessionFinder.
 */
/** goSearch — open [text] (URL or search words) in the current tab (or a new one) and close the search field. */
fun goSearch(b: Browser, ui: Ui, text: String) {
    if (text.isBlank()) return
    val t = b.currentTab ?: b.newTab(b.space, null)
    b.load(t, text); ui.search = false
}

/** typedQuery — what the user actually typed: [Ui.query] without the inline autofill tail (the selected part after
 *  Ui.queryCompletion). Any other selection means the tail was accepted or replaced, so the whole text counts. */
fun Ui.typedQuery(): String {
    val c = queryCompletion
    return if (c in 1..query.text.length && query.selection == TextRange(c, query.text.length)) query.text.take(c) else query.text
}

/** onQueryEdit — history autofill for the address field (both the Compact/Bottom field and the Top field call it).
 *  Copies Firefox's InlineAutocompleteEditText rules (mozilla-firefox main, components/ui/autocomplete, read 2026-12-11):
 *  complete only when text was ADDED at the end (never while deleting: backspace just drops the grey-selected tail), never
 *  for text with a space (a search), the tail is appended after the typed letters and selected so the next key replaces it,
 *  and Go uses the whole completed text. The domain comes from Browser.autofillHost (frecency of this profile's history +
 *  bookmarks). Settings > Safari Suggestions off = no autofill. The IME composing region is kept as it was. */
fun onQueryEdit(b: Browser, ui: Ui, nv: TextFieldValue) {
    val before = ui.typedQuery()
    val typed = nv.text
    val added = typed.length > before.length && typed.startsWith(before) && nv.selection.collapsed && nv.selection.end == typed.length
    val host = if (added && b.prefs.getBoolean("set:safariSuggest", true)) b.autofillHost(typed) else null
    if (host != null && host.length > typed.length) {
        val full = typed + host.substring(typed.length)
        ui.query = TextFieldValue(full, TextRange(typed.length, full.length), nv.composition)
        ui.queryCompletion = typed.length
    } else { ui.query = nv; ui.queryCompletion = -1 }
}

@Composable
fun SearchOverlay(b: Browser, ui: Ui, tab: Tab?) {
    // on the search engine's results page iOS opens the field with the search words (selected), not the address (sim 1566)
    val start = searchWordsOf(tab?.pageUrl, b.engineFor(b.space == SPACE_PRIVATE)) ?: tab?.url ?: ""
    // the text lives on Ui: the bar's own address pill is the field (BrowserScreen.BottomBar)
    var v by ui::query
    var touched by ui::queryTouched
    LaunchedEffect(Unit) { ui.query = TextFieldValue(start, TextRange(0, start.length)); ui.queryTouched = false; ui.queryCompletion = -1 }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var onPage by remember { mutableIntStateOf(0) }
    val private = b.space == SPACE_PRIVATE
    // Top tab layout: the field is at the top, so the list starts under it and the fill-in arrows point up (iOS 1188)
    val top = b.tabLayout == "Top"
    fun go(text: String) = goSearch(b, ui, text)
    val typedText = ui.typedQuery()   // without the autofill tail: suggestions, rows and Find use what was typed
    LaunchedEffect(typedText, touched) {
        val q = typedText.trim()
        if (!touched || q.isEmpty()) { suggestions = emptyList(); onPage = 0; return@LaunchedEffect }
        delay(150)
        // As Firefox (feature-awesomebar SearchSuggestionProvider.fetch + GeckoViewFetchClient): fetched through Gecko's
        // own network stack with a 2 s read timeout, non-OK replies give no suggestions, and private tabs get none
        // (Fenix Settings.shouldShowSearchSuggestionsInPrivate defaults to false).
        // Settings > Search Engine Suggestions off -> nothing is sent to the suggestion service
        suggestions = if (private || !b.prefs.getBoolean("set:engineSuggest", true)) emptyList() else withContext(Dispatchers.IO) {
            try {
                val url = suggestUrl(b.engineFor(private), URLEncoder.encode(q, "UTF-8"))
                val r = org.mozilla.geckoview.GeckoWebExecutor(b.runtime).fetch(org.mozilla.geckoview.WebRequest.Builder(url).build()).poll(2000)
                if (r == null || r.statusCode !in 200..299) { r?.body?.close(); emptyList() } else {
                    val arr = JSONArray(r.body!!.bufferedReader().use { it.readText() }).optJSONArray(1) ?: JSONArray()
                    List(minOf(arr.length(), 6)) { arr.optString(it) }.filter { it.isNotBlank() }
                }
            } catch (_: Throwable) { emptyList() }
        }
        tab?.session?.let { s ->
            if (tab.url != null && b.prefs.getBoolean("set:safariSuggest", true)) s.finder.find(q, 0).accept({ r -> onPage = r?.total ?: 0; s.finder.clear() }, { onPage = 0 })
        }
    }

    Box(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Ios.PageBg)) {
        if (!touched || typedText.isBlank()) {
            StartPage(b, private, onOpen = { go(it) }, onCustomize = { ui.customize = true }, topInset = if (top) TOP_BAR_SPACE else 0.dp)
        } else {
            // typing: plain white page behind the list (iOS clip 616 f43+), not the grey Start Page background
            LazyColumn(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Color.White).statusBarsPadding().padding(top = if (top) TOP_BAR_SPACE else 0.dp, bottom = if (top) 0.dp else 90.dp).imePadding()) {
                // quickWebsiteSearchRow — Settings > Quick Website Search: "wiki einstein" -> search Wikipedia for "einstein".
                // First row of the list, above "Google Suggestions" (iOS sim 1582); only a tap uses it — the keyboard Go key
                // still searches the engine for the whole text "wiki einstein" (iOS 1585).
                // topHitRow — iOS/Chrome-style first row: the most-visited page on the domain the field is autofilling
                // (Browser.autofillHost + frecency), title + grey address; tap opens it. Same setting as autofill.
                val qt = typedText.trim()
                val topHost = if (b.prefs.getBoolean("set:safariSuggest", true)) b.autofillHost(qt) else null
                val topHit = topHost?.let { h -> val bare = h.removePrefix("www.")
                    b.history.filter { it.profile == b.profile && hostOf(it.url) == bare }.maxByOrNull { b.frecency(it) }?.let { it.title to it.url }
                        ?: b.bookmarks.firstOrNull { hostOf(it.url) == bare }?.let { it.title to it.url } }
                if (topHit != null) {
                    item { Text("Top Hit", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 8.dp, bottom = 4.dp)) }
                    item { SearchLinkRow(Icons.Filled.Public, topHit.first.ifBlank { topHit.second }, topHit.second, private) { go(topHit.second) } }
                }
                val site = if (private) null else b.siteSearchFor(typedText)
                if (site != null) item {
                    SearchLinkRow(Icons.Filled.Search, "Search ${site.first.removePrefix("www.")}", "for “${typedText.trim().substringAfter(' ').trim()}”", private) {
                        val t = b.currentTab ?: b.newTab(b.space, null); b.load(t, site.second); ui.search = false
                    }
                }
                if (suggestions.isNotEmpty()) {
                    item { Text("${b.engineFor(private)} Suggestions", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 8.dp, bottom = 4.dp)) }
                    suggestions.forEachIndexed { i, s ->
                        item {
                            // suggestionRow (iOS clip 616): 52 pt rows; first row sits on a grey capsule (x16..386); black magnifier
                            // at x36, text from x64 — the letters you typed in black, the rest of the suggestion grey; on the right a
                            // thin grey circle with ↙ (points at the field below) fills the field without searching
                            val ink = if (private) Color.White else Color.Black
                            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp))
                                .background(if (i == 0) Ios.Fill else Color.Transparent).clickable { go(s) }.padding(start = 20.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Search, null, Modifier.size(17.dp), tint = ink)
                                Spacer(Modifier.width(11.dp))
                                val typed = typedText.trim()
                                val split = if (typed.isNotEmpty() && s.startsWith(typed, ignoreCase = true)) typed.length else 0
                                Text(androidx.compose.ui.text.buildAnnotatedString {
                                    withStyle(androidx.compose.ui.text.SpanStyle(color = ink)) { append(s.take(split)) }
                                    withStyle(androidx.compose.ui.text.SpanStyle(color = if (split == 0) ink else Ios.Secondary)) { append(s.drop(split)) }
                                }, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                Box(Modifier.size(44.dp).clickable { v = TextFieldValue(s, TextRange(s.length)) }, contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(18.dp).border(1.dp, Ios.Secondary, CircleShape), contentAlignment = Alignment.Center) {
                                        Icon(if (top) Icons.Filled.NorthWest else Icons.Filled.SouthWest, "Fill in", Modifier.size(11.dp), tint = Ios.Secondary)
                                    }
                                }
                            }
                        }
                    }
                }
                // recentSearchesSection — Settings > Show Recent Searches: earlier searches that contain the typed text
                // (clock icon rows, tap = search again). Never shown or saved in Private Browsing.
                val recent = if (private || !b.prefs.getBoolean("set:recentSearches", true)) emptyList()
                    else b.recentSearches.filter { it.contains(qt, ignoreCase = true) && !it.equals(qt, ignoreCase = true) }.take(3)
                if (recent.isNotEmpty()) {
                    item { Text("Recent Searches", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp)) }
                    recent.forEach { r -> item { SearchLinkRow(Icons.Filled.History, r, null, private) { go(r) } } }
                }
                // bookmarksHistorySection — Settings > Safari Suggestions: bookmarks then history whose title or address
                // contains the typed text (globe-style rows: title + grey address), tap opens the page
                val hits = if (!b.prefs.getBoolean("set:safariSuggest", true) || qt.length < 2) emptyList() else
                    // most-visited first (frecency); the Top Hit page is not repeated here
                    (b.bookmarks.map { it.title to it.url } + b.history.filter { it.profile == b.profile }.sortedByDescending { b.frecency(it) }.map { it.title to it.url })
                        .filter { (t, u) -> (t.contains(qt, true) || u.contains(qt, true)) && u != topHit?.second }.distinctBy { it.second }.take(4)
                // preloadTopHit — Settings > Search > Preload Top Hit: warm the connection to the top match while typing
                // (Firefox browser.urlbar.speculativeConnect model, bug 1348275); never in Private Browsing
                if (hits.isNotEmpty() && !private) b.preconnectTopHit(hits.first().second)
                if (hits.isNotEmpty()) {
                    item { Text("Bookmarks and History", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp)) }
                    hits.forEach { (t, u) -> item { SearchLinkRow(Icons.Filled.Public, t.ifBlank { u }, u, private) { go(u) } } }
                }
                if (onPage > 0) {
                    item { Text("On This Page ($onPage matches)", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp)) }
                    item {
                        Row(Modifier.fillMaxWidth().height(52.dp).clickable { ui.search = false; ui.find = typedText.trim() }.padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.FindInPage, null, Modifier.size(17.dp), tint = if (private) Color.White else Color.Black)
                            Spacer(Modifier.width(11.dp))
                            Text("Find “${typedText.trim()}”", fontSize = 17.sp, color = if (private) Color.White else Color.Black)
                        }
                    }
                }
            }
        }
        // searchFieldRow — pill field + round X, floating above the keyboard
        // searchIntroPanel — first use only, the first time the address field opens (iOS 26 sim shot 1801, item 3). Covers the
        // Start Page / results (taps don't reach them) until Continue; the field + keyboard stay usable below it. Measured on
        // 1801 (3 px/pt): grouped-grey page #F3F2F8; a row of six 43 pt light-grey circles #E4E3E9 with mid-grey #807F85
        // glyphs, 14.7 pt apart, centred, top 104 pt from the screen top (42 pt under the status bar); centred 17 pt text on
        // 20 pt lines; a blank line; "You can adjust this in Settings." then a blue "Learn more…" link; then the blue glass
        // "Continue" capsule 96 x 34 pt (#0087FD, light-cyan #86FFFF label, soft blue glow). iOS names Apple sources (iTunes
        // Store, App Store, showtimes, nearby places) with matching icons; ours names and pictures what this app really uses:
        // engine suggestions (compass), recent searches (clock), bookmarks (book), history (globe), on this page (page
        // search), Quick Website Search (magnifier). Learn more opens Settings straight on "Safari & Privacy" (ui.settingsPage).
        // Phone UNVERIFIED (compile-checked).
        if (!b.searchIntroSeen) Box(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Ios.PageBg)
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}) {
            val ink = if (private) Color.White else Color.Black
            val line = TextStyle(fontSize = 17.sp, lineHeight = 20.sp, color = ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(top = if (top) TOP_BAR_SPACE else 0.dp, bottom = if (top) 0.dp else 90.dp)
                .verticalScroll(rememberScrollState()).padding(top = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // searchIntroIcons — six light-grey round badges with grey glyphs
                Row(horizontalArrangement = Arrangement.spacedBy(14.7.dp)) {
                    listOf(Icons.Filled.Explore, Icons.Filled.History, Icons.Filled.MenuBook, Icons.Filled.Public, Icons.Filled.FindInPage, Icons.Filled.Search).forEach {
                        Box(Modifier.size(43.dp).clip(CircleShape).background(if (private) Color(0xFF2C2C2E) else Color(0xFFE4E3E9)), contentAlignment = Alignment.Center) {
                            Icon(it, null, Modifier.size(25.dp), tint = Color(0xFF807F85))
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("Safari search now shows suggestions from ${b.engineFor(private)}, your recent searches, bookmarks and history, matches on this page, and more.",
                    Modifier.padding(horizontal = 34.dp), style = line)
                Spacer(Modifier.height(20.dp))
                Text("You can adjust this in Settings.", Modifier.padding(horizontal = 34.dp), style = line)
                // searchIntroLearnMore — blue text link under the note
                Text("Learn more…", Modifier.clickable { ui.settingsPage = "about"; ui.settings = true }, style = line.copy(color = Ios.Blue))
                Spacer(Modifier.height(44.dp))
                // searchIntroContinue — blue glass capsule; hides the panel for good
                Box(Modifier.height(34.dp).shadow(12.dp, CircleShape, ambientColor = Color(0x550087FD), spotColor = Color(0x550087FD))
                    .clip(CircleShape).background(Color(0xFF0087FD)).border(0.75.dp, Color(0x55FFFFFF), CircleShape)
                    .clickable { b.searchIntroSeen = true; b.save() }.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
                    Text("Continue", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF86FFFF)))
                }
            }
        }
    }
}

/** searchLinkRow — 52 dp row: small icon at x36, black title, optional grey address under it. */
@Composable
private fun SearchLinkRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String?, private: Boolean, onClick: () -> Unit) {
    val ink = if (private) Color.White else Color.Black
    Row(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).padding(start = 36.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), tint = ink)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, color = ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (sub != null) Text(sub.removePrefix("https://").removePrefix("www."), fontSize = 13.sp, color = Ios.Secondary, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun FindBar(ui: Ui, session: GeckoSession, initial: String) {
    var q by remember { mutableStateOf(initial) }
    var cur by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    val fr = remember { FocusRequester() }
    val finder = session.finder
    LaunchedEffect(Unit) {
        finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL or GeckoSession.FINDER_DISPLAY_DIM_PAGE or GeckoSession.FINDER_DISPLAY_DRAW_LINK_OUTLINE
        fr.requestFocus()
    }
    fun step(flags: Int, text: String?) {
        finder.find(text, flags).accept({ r -> cur = r?.current ?: 0; total = r?.total ?: 0 }, { cur = 0; total = 0 })
    }
    LaunchedEffect(q) { if (q.isBlank()) { finder.clear(); cur = 0; total = 0 } else { delay(120); step(0, q) } }
    fun close() { finder.clear(); ui.find = null }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
    Row(Modifier.rise().fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // doneCheckCircle — blue round ✓
        CircleButton(Icons.Filled.Check, "Done", fill = Ios.Blue, tint = Color.White, onClick = ::close)
        Row(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(Color.White).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = Ios.Secondary)
            Spacer(Modifier.width(6.dp))
            BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
                keyboardActions = KeyboardActions(onDone = { step(0, null) }), modifier = Modifier.weight(1f).focusRequester(fr))
            if (q.isNotEmpty()) {
                Text(if (total > 0) "$cur of $total" else "0 matches", fontSize = 15.sp, color = Ios.Secondary)
                Box(Modifier.size(32.dp).clickable { q = "" }, contentAlignment = Alignment.Center) { Icon(Icons.Filled.Cancel, "Clear", Modifier.size(18.dp), tint = Color(0xFF8E8E93)) }
            }
        }
        // upDownPill — previous / next match
        Row(Modifier.height(48.dp).clip(CircleShape).background(Ios.Glass)) {
            Box(Modifier.size(44.dp, 48.dp).clickable(enabled = total > 0) { step(GeckoSession.FINDER_FIND_BACKWARDS, null) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.KeyboardArrowUp, "Previous", tint = if (total > 0) Color.Black else Ios.Disabled)
            }
            Box(Modifier.size(44.dp, 48.dp).clickable(enabled = total > 0) { step(0, null) }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.KeyboardArrowDown, "Next", tint = if (total > 0) Color.Black else Ios.Disabled)
            }
        }
    }
}
}
