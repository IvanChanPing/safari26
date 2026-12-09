package com.ivanchanping.safari26

/*
 * SelectionBar.kt — iOS-style text-selection edit bar ("Copy | Find Selection | Look Up | ›") shown when you select
 * text on a web page, instead of Android's own floating "Copy / Select all / …" toolbar.
 *
 * iOS reference (sim dump safrc-0219, iPhone 402 pt wide): one translucent glass capsule 44 pt tall just above the
 * selection, items Copy (x20..88) | Find Selection (88..217) | Look Up (217..306), thin vertical dividers, and a round
 * "›" button (x304..340, 36 pt) that pages to more items. The second page was NOT captured yet — its items here
 * (Select All / Share / Search Web) are our own choice and still need checking against iOS.
 *
 * Wiring: Browser.onSelection gets GeckoSession.SelectionActionDelegate callbacks (Browser.kt per-session delegate)
 * when Settings > "iOS Text Selection Bar" is on (Browser.iosSelectionBar, default on); when off, Gecko's stock
 * BasicSelectionActionDelegate (Android menu) is used. Animation: the capsule pops out of the selection with the same
 * Modifier.pop as every other menu (Anim.kt).
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mozilla.geckoview.GeckoSession.SelectionActionDelegate
import kotlin.math.roundToInt

private typealias Sel = SelectionActionDelegate.Selection

/** One item of the bar: label + what it does (null action = item hidden). */
private class SelItem(val label: String, val run: () -> Unit)

/** selectionBar — the glass "Copy | Find Selection | Look Up | ›" capsule floating just above the selected text. */
@Composable
fun SelectionBar(b: Browser, ui: Ui, sel: Sel) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    var page by remember(sel) { mutableIntStateOf(0) }
    var barW by remember { mutableIntStateOf(0) }
    val text = sel.text.trim()
    fun done() { ui.selection = null; if (sel.isActionAvailable(SelectionActionDelegate.ACTION_HIDE)) runCatching { sel.hide() } }
    fun act(a: String, f: () -> Unit) = if (sel.isActionAvailable(a)) f else null
    val editable = sel.flags and SelectionActionDelegate.FLAG_IS_EDITABLE != 0
    // page 1 = iOS (dump 0219); page 2 = our pick for "›" (UNVERIFIED vs iOS)
    val first = buildList {
        act(SelectionActionDelegate.ACTION_CUT) { sel.cut(); done() }?.let { add(SelItem("Cut", it)) }
        act(SelectionActionDelegate.ACTION_COPY) { sel.copy(); done() }?.let { add(SelItem("Copy", it)) }
        act(SelectionActionDelegate.ACTION_PASTE) { sel.paste(); done() }?.let { add(SelItem("Paste", it)) }
        if (!editable && text.isNotEmpty()) {
            add(SelItem("Find Selection") { done(); ui.find = text })
            add(SelItem("Look Up") { done(); b.newTab(b.space, b.toUrl("define $text")) })
        }
    }
    val second = buildList {
        act(SelectionActionDelegate.ACTION_SELECT_ALL) { sel.selectAll() }?.let { add(SelItem("Select All", it)) }
        if (text.isNotEmpty()) {
            add(SelItem("Share…") {
                done()
                ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null))
            })
            add(SelItem("Search Web") { done(); b.newTab(b.space, b.toUrl(text)) })
        }
    }
    val items = if (page == 0 || second.isEmpty()) first.ifEmpty { second } else second
    val r = sel.screenRect ?: return
    // selection rect is in SCREEN px; our root composable sits at the view's screen position
    val loc = IntArray(2).also { view.getLocationOnScreen(it) }
    val gap = with(density) { 10.dp.toPx() }; val h = with(density) { 44.dp.toPx() }; val margin = with(density) { 12.dp.toPx() }
    val topLimit = with(density) { 60.dp.toPx() }
    val above = r.top - loc[1] - gap - h
    val y = if (above > topLimit) above else r.bottom - loc[1] + gap + with(density) { 22.dp.toPx() }   // below the handles
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxW = with(density) { maxWidth.toPx() }
        val x = (r.centerX() - loc[0] - barW / 2f).coerceIn(margin, (maxW - barW - margin).coerceAtLeast(margin))
        val ink = Color.Black
        Row(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.onSizeChanged { barW = it.width }
            .pop(TransformOrigin(((r.centerX() - loc[0] - x) / barW.coerceAtLeast(1)).coerceIn(0f, 1f), if (above > topLimit) 1f else 0f))
            .height(44.dp).shadow(16.dp, CircleShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .clip(CircleShape).background(Ios.Glass), verticalAlignment = Alignment.CenterVertically) {
            if (page == 1) Box(Modifier.size(44.dp).clickable { page = 0 }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", Modifier.size(22.dp), tint = ink)
            }
            items.forEachIndexed { i, item ->
                if (i > 0) Box(Modifier.width(0.5.dp).height(22.dp).background(Color(0x33000000)))
                Box(Modifier.fillMaxHeight().clickable { item.run() }.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Text(item.label, style = TextStyle(fontSize = 15.sp, color = ink), maxLines = 1)
                }
            }
            // moreButton — round "›" at the right end, pages to the second set of items
            if (page == 0 && second.isNotEmpty() && first.isNotEmpty()) Box(Modifier.padding(end = 4.dp).size(36.dp).clip(CircleShape)
                .background(Color(0x14000000)).clickable { page = 1 }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Forward", Modifier.size(22.dp), tint = ink)
            }
        }
    }
}
