package com.ivanchanping.safari26

/*
 * tabLayouts — the "Bottom" and "Top" tab-bar layouts picked in Settings > Apps > Safari > Tabs (Browser.tabLayout,
 * pref "set:tabLayout"). "Compact" stays in BrowserScreen.BottomBar.
 *
 * Measured from the iOS 26.5 simulator (402 x 874 pt screen, element dumps safrc-1071 Bottom / safrc-1081 Top):
 *   Bottom: ONE glass panel x14..388 y732..858 (big round corners) holding
 *             - an address capsule x30..371 y747..795 (48 pt tall, slightly darker fill): page-menu icon, centred
 *               domain, reload;
 *             - a toolbar row y800..848: Back x30, Forward x103, Share x176, Bookmarks x246, Tabs x320 (48 pt boxes).
 *   Top:    a white address pill x16..386 y62..106 (44 pt tall, soft shadow) at the top + a separate glass toolbar
 *           capsule x28..374 y797..845 at the bottom with the same five buttons.
 *   The Tabs button shows NO tab count (checked with 2-3 tabs open).
 * Scrolling down (Ui.barsMin): Bottom hands over to the Compact mini domain pill; Top shrinks its pill to the small
 * domain and slides the toolbar away. Typing (Ui.search) uses the Compact search field for now (see CHANGELOG 0.9).
 */

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Height the Top layout's address pill takes under the status bar (6 pt gap + 44 pt pill + 6 pt gap). */
val TOP_BAR_SPACE = 56.dp

/** barGestures — same swipes as the Compact address pill: sideways = previous/next tab, up = tab overview. */
private fun Modifier.barGestures(key: Any?, px: Float, onSwitch: (Int) -> Unit, onOverview: (() -> Unit)?) = pointerInput(key) {
    var dx = 0f; var dy = 0f
    detectDragGestures(onDragStart = { dx = 0f; dy = 0f }, onDragEnd = {
        if (abs(dx) > abs(dy) && abs(dx) > px) onSwitch(if (dx < 0) 1 else -1)
        else if (onOverview != null && -dy > px * 0.7f) onOverview()
    }) { change, d -> change.consume(); dx += d.x; dy += d.y }
}

/** addressContent — inside of the Bottom/Top address capsule: page menu | centred domain | reload, or the
 *  "Search or enter website" placeholder on the Start Page. Thin blue progress line while loading. */
@Composable
private fun AddressContent(ui: Ui, tab: Tab?, private: Boolean, ink: Color) {
    val onPage = tab?.url != null
    Box(Modifier.fillMaxSize()) {
        if (!onPage) {
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = if (private) Color(0xFFAEAEB2) else Ios.Placeholder)
                Spacer(Modifier.width(6.dp))
                Text("Search or enter website", style = TextStyle(fontSize = 17.sp, color = if (private) Color(0xFFAEAEB2) else Ios.Placeholder), maxLines = 1)
            }
        } else {
            Box(Modifier.align(Alignment.CenterStart).size(44.dp).clickable { ui.pageMenu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Subject, "Page Menu", Modifier.size(22.dp), tint = ink)
            }
            Text(tab!!.host.ifBlank { tab.url ?: "" }, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink, textAlign = TextAlign.Center),
                maxLines = 1, modifier = Modifier.align(Alignment.Center).padding(horizontal = 48.dp))
            Box(Modifier.align(Alignment.CenterEnd).size(44.dp).clickable { if (tab.loading) tab.session?.stop() else tab.session?.reload() }, contentAlignment = Alignment.Center) {
                Icon(if (tab.loading) Icons.Filled.Close else Icons.Filled.Refresh, if (tab.loading) "Stop" else "Reload", Modifier.size(21.dp), tint = ink)
            }
            val prog by animateFloatAsState(tab.progress.coerceIn(5, 100) / 100f, tween(250, easing = IosEase), label = "progress")
            if (tab.loading) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp).fillMaxWidth(prog).height(2.dp).background(Ios.Blue))
        }
    }
}

/** toolbarRow — Back / Forward / Share / Bookmarks / Tabs, spread across the row (iOS x 30/103/176/246/320). */
@Composable
private fun ToolbarRow(b: Browser, ui: Ui, tab: Tab?, ink: Color, modifier: Modifier, onOverview: () -> Unit) {
    val ctx = LocalContext.current
    val onPage = tab?.url != null
    @Composable
    fun Btn(icon: ImageVector, desc: String, enabled: Boolean, size: Int = 24, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
        Box(Modifier.size(48.dp).clip(CircleShape).combinedClickable(enabled = enabled, onLongClick = onLong, onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, desc, Modifier.size(size.dp), tint = if (enabled) ink else Ios.Disabled)
        }
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Btn(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", tab?.canBack == true, 22,
            onLong = { if (tab?.backList?.isNotEmpty() == true) ui.backHistory = true }) { tab?.session?.goBack() }
        Btn(Icons.AutoMirrored.Filled.ArrowForwardIos, "Forward", tab?.canForward == true, 22) { tab?.session?.goForward() }
        Btn(Icons.Outlined.IosShare, "Share", onPage) { b.share(ctx, tab!!.title, tab.url!!) }
        Btn(Icons.AutoMirrored.Outlined.MenuBook, "Show Bookmarks", true) { ui.library = true }
        Btn(Icons.Outlined.FilterNone, "Tabs", true) { onOverview() }
    }
}

/** bottomPanel — the "Bottom" layout: one big glass panel, address capsule on top, toolbar row under it. */
@Composable
internal fun BottomPanel(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, onSwitch: (Int) -> Unit, onOverview: () -> Unit) {
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val ink = if (private) Color.White else Color.Black
    val fill = if (private) Color(0xFF3A3A3C) else Ios.Glass
    val shape = RoundedCornerShape(40.dp)
    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 13.dp)
        .shadow(14.dp, shape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000)).clip(shape).background(fill)
        .padding(start = 16.dp, end = 17.dp, top = 15.dp, bottom = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(if (private) Color(0x33FFFFFF) else Color(0x0F000000))
            .barGestures(tab?.id, px, onSwitch, onOverview).clickable { ui.search = true }) { AddressContent(ui, tab, private, ink) }
        Spacer(Modifier.height(5.dp))
        ToolbarRow(b, ui, tab, ink, Modifier.fillMaxWidth().height(48.dp), onOverview)
    }
}

/** topAddressPill — the "Top" layout's address pill under the status bar; shrinks to the small domain on scroll. */
@Composable
internal fun TopAddressPill(ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, onSwitch: (Int) -> Unit) {
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val ink = if (private) Color.White else Color.Black
    val m by animateFloatAsState(if (ui.barsMin && tab?.url != null) 1f else 0f, tween(150, easing = IosEase), label = "topMin")
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp).height(lerp(44.dp, 30.dp, m))
        .shadow(12.dp * (1f - m), CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
        .clip(CircleShape).background((if (private) Color(0xFF3A3A3C) else Color(0xFFFCFCFC)).copy(alpha = 1f - m))
        .barGestures(tab?.id, px, onSwitch, null).clickable { if (m > 0.5f) ui.barsMin = false else ui.search = true }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - m }) { AddressContent(ui, tab, private, ink) }
        if (m > 0f) Text(tab?.host ?: "", style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink), maxLines = 1,
            modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = m })
    }
}

/** topToolbar — the "Top" layout's separate bottom toolbar capsule; slides away while scrolled down. */
@Composable
internal fun TopToolbar(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, onOverview: () -> Unit) {
    val ink = if (private) Color.White else Color.Black
    AnimatedVisibility(!(ui.barsMin && tab?.url != null), modifier,
        enter = fadeIn(tween(150, easing = IosEase)) + slideInVertically(tween(150, easing = IosEase)) { it },
        exit = fadeOut(tween(150, easing = IosEase)) + slideOutVertically(tween(150, easing = IosEase)) { it }) {
        ToolbarRow(b, ui, tab, ink, Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 28.dp, end = 28.dp, bottom = 26.dp).height(48.dp)
            .shadow(12.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(CircleShape).background(if (private) Color(0xFF3A3A3C) else Ios.Glass).padding(horizontal = 8.dp), onOverview)
    }
}
