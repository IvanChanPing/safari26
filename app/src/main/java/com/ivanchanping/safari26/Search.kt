package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
    val start = tab?.url ?: ""
    // the text lives on Ui: the bar's own address pill is the field (BrowserScreen.BottomBar)
    var v by ui::query
    var touched by ui::queryTouched
    LaunchedEffect(Unit) { ui.query = TextFieldValue(start, TextRange(0, start.length)); ui.queryTouched = false }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var onPage by remember { mutableIntStateOf(0) }
    val private = b.space == SPACE_PRIVATE
    fun go(text: String) = goSearch(b, ui, text)
    LaunchedEffect(v.text, touched) {
        val q = v.text.trim()
        if (!touched || q.isEmpty()) { suggestions = emptyList(); onPage = 0; return@LaunchedEffect }
        delay(150)
        // As Firefox (feature-awesomebar SearchSuggestionProvider.fetch + GeckoViewFetchClient): fetched through Gecko's
        // own network stack with a 2 s read timeout, non-OK replies give no suggestions, and private tabs get none
        // (Fenix Settings.shouldShowSearchSuggestionsInPrivate defaults to false).
        suggestions = if (private) emptyList() else withContext(Dispatchers.IO) {
            try {
                val url = "https://suggestqueries.google.com/complete/search?client=firefox&hl=${Locale.getDefault().language}&q=" + URLEncoder.encode(q, "UTF-8")
                val r = org.mozilla.geckoview.GeckoWebExecutor(b.runtime).fetch(org.mozilla.geckoview.WebRequest.Builder(url).build()).poll(2000)
                if (r == null || r.statusCode !in 200..299) { r?.body?.close(); emptyList() } else {
                    val arr = JSONArray(r.body!!.bufferedReader().use { it.readText() }).optJSONArray(1) ?: JSONArray()
                    List(minOf(arr.length(), 6)) { arr.optString(it) }.filter { it.isNotBlank() }
                }
            } catch (_: Throwable) { emptyList() }
        }
        tab?.session?.let { s ->
            if (tab.url != null) s.finder.find(q, 0).accept({ r -> onPage = r?.total ?: 0; s.finder.clear() }, { onPage = 0 })
        }
    }

    Box(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Ios.PageBg)) {
        if (!touched || v.text.isBlank()) {
            StartPage(b, private, onOpen = { go(it) }, onCustomize = { ui.customize = true }, topInset = 0.dp)
        } else {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 90.dp).imePadding()) {
                if (suggestions.isNotEmpty()) {
                    item { Text("Google Suggestions", fontSize = 13.sp, color = Ios.Secondary, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp)) }
                    suggestions.forEachIndexed { i, s ->
                        item {
                            // suggestionRow — first row highlighted grey pill; ↖ fills the field without searching
                            Row(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp))
                                .background(if (i == 0) Ios.Fill else Color.Transparent).clickable { go(s) }.padding(start = 12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = Ios.Secondary)
                                Spacer(Modifier.width(12.dp))
                                Text(s, fontSize = 17.sp, modifier = Modifier.weight(1f), color = if (private) Color.White else Color.Black)
                                Box(Modifier.size(44.dp).clickable { v = TextFieldValue(s, TextRange(s.length)) }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.NorthWest, "Fill in", Modifier.size(16.dp), tint = Ios.Secondary)
                                }
                            }
                        }
                    }
                }
                if (onPage > 0) {
                    item { Text("On This Page ($onPage matches)", fontSize = 13.sp, color = Ios.Secondary, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp)) }
                    item {
                        Row(Modifier.fillMaxWidth().height(46.dp).clickable { ui.search = false; ui.find = v.text.trim() }.padding(start = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.FindInPage, null, Modifier.size(18.dp), tint = Ios.Secondary)
                            Spacer(Modifier.width(12.dp))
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
            Text("Search suggestions come from Google. Safari Suggestions also show your bookmarks, history and matches on this page. You can change this in Settings.",
                fontSize = 15.sp, color = if (private) Color.White else Color.Black, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            BluePill("Continue") { b.searchIntroSeen = true; b.save() }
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
