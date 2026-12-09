package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
@Composable
fun SearchOverlay(b: Browser, ui: Ui, tab: Tab?) {
    val start = tab?.url ?: ""
    var v by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    var touched by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var onPage by remember { mutableIntStateOf(0) }
    val fr = remember { FocusRequester() }
    val private = b.space == SPACE_PRIVATE

    fun go(text: String) {
        if (text.isBlank()) return
        val t = b.currentTab ?: b.newTab(b.space, null)
        b.load(t, text); ui.search = false
    }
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
        // fieldMorph — iOS capture (run 48164766585 clip 470, frames 43-50 @15fps ≈ 0.45 s): the URL pill (≈222 of 402pt)
        // widens into the full-width field showing the whole URL; the field rides up on top of the keyboard (imePadding,
        // no slide of its own); the round X fades in at the right as it widens.
        val morph = remember { Animatable(0f) }
        LaunchedEffect(Unit) { morph.animateTo(1f, tween(450, easing = IosEase)) }
        // starts exactly on the address pill (bar bottom padding 26dp, pill ≈ 79% of the field width) and rides up with the keyboard
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = androidx.compose.ui.unit.lerp(26.dp, 10.dp, morph.value)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).graphicsLayer { scaleX = 0.79f + 0.21f * morph.value }.height(48.dp).clip(CircleShape).background(if (private) Color(0xFF3A3A3C) else Color.White).padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(v, { v = it; touched = true }, singleLine = true,
                    textStyle = TextStyle(fontSize = 17.sp, color = if (private) Color.White else Color.Black), cursorBrush = SolidColor(Ios.Blue),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go(v.text) }),
                    modifier = Modifier.weight(1f).focusRequester(fr))
                if (v.text.isNotEmpty()) Box(Modifier.size(36.dp).clickable { v = TextFieldValue(""); touched = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Cancel, "Clear", Modifier.size(20.dp), tint = Color(0xFF8E8E93))
                }
            }
            CircleButton(Icons.Filled.Close, "Cancel", Modifier.graphicsLayer { alpha = morph.value; scaleX = morph.value; scaleY = morph.value },
                fill = if (private) Color(0xFF3A3A3C) else Ios.Glass, tint = if (private) Color.White else Color.Black) { ui.search = false }
        }
    }
    LaunchedEffect(Unit) { fr.requestFocus() }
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
