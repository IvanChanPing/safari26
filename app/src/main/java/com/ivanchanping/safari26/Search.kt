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

@Composable
fun SearchOverlay(b: Browser, ui: Ui, tab: Tab?) {
    // on the search engine's results page iOS opens the field with the search words (selected), not the address (sim 1566)
    val start = searchWordsOf(tab?.pageUrl, b.engineFor(b.space == SPACE_PRIVATE)) ?: tab?.url ?: ""
    // the text lives on Ui: the bar's own address pill is the field (BrowserScreen.BottomBar)
    var v by ui::query
    var touched by ui::queryTouched
    LaunchedEffect(Unit) { ui.query = TextFieldValue(start, TextRange(0, start.length)); ui.queryTouched = false }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var onPage by remember { mutableIntStateOf(0) }
    val private = b.space == SPACE_PRIVATE
    // Top tab layout: the field is at the top, so the list starts under it and the fill-in arrows point up (iOS 1188)
    val top = b.tabLayout == "Top"
    fun go(text: String) = goSearch(b, ui, text)
    LaunchedEffect(v.text, touched) {
        val q = v.text.trim()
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
        if (!touched || v.text.isBlank()) {
            StartPage(b, private, onOpen = { go(it) }, onCustomize = { ui.customize = true }, topInset = if (top) TOP_BAR_SPACE else 0.dp)
        } else {
            // typing: plain white page behind the list (iOS clip 616 f43+), not the grey Start Page background
            LazyColumn(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Color.White).statusBarsPadding().padding(top = if (top) TOP_BAR_SPACE else 0.dp, bottom = if (top) 0.dp else 90.dp).imePadding()) {
                // quickWebsiteSearchRow — Settings > Quick Website Search: "wiki einstein" -> search Wikipedia for "einstein".
                // First row of the list, above "Google Suggestions" (iOS sim 1582); only a tap uses it — the keyboard Go key
                // still searches the engine for the whole text "wiki einstein" (iOS 1585).
                val site = if (private) null else b.siteSearchFor(v.text)
                if (site != null) item {
                    SearchLinkRow(Icons.Filled.Search, "Search ${site.first.removePrefix("www.")}", "for “${v.text.trim().substringAfter(' ').trim()}”", private) {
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
                                val typed = v.text.trim()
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
                val qt = v.text.trim()
                val recent = if (private || !b.prefs.getBoolean("set:recentSearches", true)) emptyList()
                    else b.recentSearches.filter { it.contains(qt, ignoreCase = true) && !it.equals(qt, ignoreCase = true) }.take(3)
                if (recent.isNotEmpty()) {
                    item { Text("Recent Searches", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary, modifier = Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp)) }
                    recent.forEach { r -> item { SearchLinkRow(Icons.Filled.History, r, null, private) { go(r) } } }
                }
                // bookmarksHistorySection — Settings > Safari Suggestions: bookmarks then history whose title or address
                // contains the typed text (globe-style rows: title + grey address), tap opens the page
                val hits = if (!b.prefs.getBoolean("set:safariSuggest", true) || qt.length < 2) emptyList() else
                    (b.bookmarks.map { it.title to it.url } + b.history.filter { it.profile == b.profile }.map { it.title to it.url })
                        .filter { (t, u) -> t.contains(qt, true) || u.contains(qt, true) }.distinctBy { it.second }.take(4)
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
                        Row(Modifier.fillMaxWidth().height(52.dp).clickable { ui.search = false; ui.find = v.text.trim() }.padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.FindInPage, null, Modifier.size(17.dp), tint = if (private) Color.White else Color.Black)
                            Spacer(Modifier.width(11.dp))
                            Text("Find “${v.text.trim()}”", fontSize = 17.sp, color = if (private) Color.White else Color.Black)
                        }
                    }
                }
            }
        }
        // searchFieldRow — pill field + round X, floating above the keyboard
        // searchIntroCard — first use only: personalization note + Continue (iOS shows this the first time the field opens)
        if (!b.searchIntroSeen) Column(Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 80.dp)
            .rise().fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(if (private) Color(0xFF2C2C2E) else Color.White).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Search suggestions come from ${b.engineFor(private)}. Safari Suggestions also show your bookmarks, history and matches on this page. You can change this in Settings.",
                fontSize = 15.sp, color = if (private) Color.White else Color.Black, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            BluePill("Continue") { b.searchIntroSeen = true; b.save() }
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
