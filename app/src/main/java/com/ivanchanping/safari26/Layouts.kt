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
 * Scrolling down (Ui.barsMin): the Bottom panel shrinks smoothly into the small domain pill; Top shrinks its pill to the small
 * domain and slides the toolbar away. Typing: Bottom uses the Compact field above the keyboard (iOS 1168); Top types in
 * a field at the top with a round X beside it and the suggestions running down (iOS 1188).
 */

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Mic
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.focusRequester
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

/** smoothCornerShape — rounded rectangle with Apple-style "continuous" (squircle) corners: the curve eases into the
 *  straight edges instead of a plain circular arc. Geometry = the figma-squircle algorithm (smoothing 0.6, iOS-like):
 *  each corner is cubic -> circular arc (drawn as one cubic) -> cubic, spanning p = (1+smoothing)*radius along each edge. */
class SmoothCornerShape(private val radius: androidx.compose.ui.unit.Dp, private val smoothing: Float = 0.6f) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                               density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val w = size.width; val h = size.height
        val maxP = minOf(w, h) / 2f
        var r = minOf(with(density) { radius.toPx() }, maxP)
        var s = smoothing
        var p = (1 + s) * r
        if (p > maxP) { s = (maxP / r - 1f).coerceIn(0f, s); p = (1 + s) * r }
        val rad = { deg: Float -> Math.toRadians(deg.toDouble()) }
        val arcMeasure = 90f * (1f - s)
        val arcLen = (kotlin.math.sin(rad(arcMeasure / 2f)) * r * kotlin.math.sqrt(2.0)).toFloat()
        val alpha = (90f - arcMeasure) / 2f
        val p3p4 = (r * kotlin.math.tan(rad(alpha / 2f))).toFloat()
        val beta = 45f * s
        val c = (p3p4 * kotlin.math.cos(rad(beta))).toFloat()
        val d = (c * kotlin.math.tan(rad(beta))).toFloat()
        val b = (p - arcLen - c - d) / 3f
        val a = 2f * b
        // corner points in (t = back along the incoming edge, u = forward along the outgoing edge)
        val p1 = floatArrayOf(p - a - b - c, d); val p2 = floatArrayOf(d, p - a - b - c)
        // arc p1 -> p2 on the circle centred (r, r) as one cubic: k = 4/3 * tan(theta/4) * r
        val k = (4.0 / 3.0 * kotlin.math.tan(rad(arcMeasure / 4f)) * r).toFloat()
        fun tangent(px: Float, py: Float, toward: FloatArray): FloatArray {
            val vx = px - r; val vy = py - r; val len = kotlin.math.hypot(vx, vy).coerceAtLeast(1e-3f)
            var tx = -vy / len; var ty = vx / len
            if (tx * (toward[0] - px) + ty * (toward[1] - py) < 0) { tx = -tx; ty = -ty }
            return floatArrayOf(tx, ty)
        }
        val t1 = tangent(p1[0], p1[1], p2); val t2 = tangent(p2[0], p2[1], p1)
        val seq = listOf(
            floatArrayOf(p, 0f),
            floatArrayOf(p - a, 0f), floatArrayOf(p - a - b, 0f), p1,
            floatArrayOf(p1[0] + k * t1[0], p1[1] + k * t1[1]), floatArrayOf(p2[0] + k * t2[0], p2[1] + k * t2[1]), p2,
            floatArrayOf(0f, p - a - b), floatArrayOf(0f, p - a), floatArrayOf(0f, p))
        // corner C, incoming edge direction (din), outgoing edge direction (dout): point = C - t*din + u*dout
        val corners = listOf(
            floatArrayOf(w, 0f, 1f, 0f, 0f, 1f),    // top-right
            floatArrayOf(w, h, 0f, 1f, -1f, 0f),    // bottom-right
            floatArrayOf(0f, h, -1f, 0f, 0f, -1f),  // bottom-left
            floatArrayOf(0f, 0f, 0f, -1f, 1f, 0f))  // top-left
        val path = androidx.compose.ui.graphics.Path()
        corners.forEachIndexed { i, cr ->
            val pts = seq.map { (t, u) -> androidx.compose.ui.geometry.Offset(cr[0] - t * cr[2] + u * cr[4], cr[1] - t * cr[3] + u * cr[5]) }
            if (i == 0) path.moveTo(pts[0].x, pts[0].y) else path.lineTo(pts[0].x, pts[0].y)
            path.cubicTo(pts[1].x, pts[1].y, pts[2].x, pts[2].y, pts[3].x, pts[3].y)
            path.cubicTo(pts[4].x, pts[4].y, pts[5].x, pts[5].y, pts[6].x, pts[6].y)
            path.cubicTo(pts[7].x, pts[7].y, pts[8].x, pts[8].y, pts[9].x, pts[9].y)
        }
        path.close()
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/** Height the Top layout's address pill takes under the status bar (6 pt gap + 44 pt pill + 6 pt gap). */
val TOP_BAR_SPACE = 56.dp

/** TabSwipe — sideways drag on the address bar: the page follows the finger and the next/previous tab slides in beside
 *  it. Port of Firefox's ToolbarHorizontalGesturesHandler (mozilla-firefox/firefox main, fenix/components/toolbar/
 *  gestures, read 2026-12-09): the preview sits one screen width + 48 dp (browser_fragment_gesture_preview_offset) away;
 *  the first move fixes the direction; with no tab that way the page moves at most 20%; letting go with >=25% of the
 *  preview showing, or a fling that way, finishes in 250 ms LinearOutSlowIn, otherwise it goes back in 200 ms (150 ms
 *  after a fling the other way); after the switch the preview fades out over the new page. Logs DBG/swipe via Diag. */
class TabSwipe(private val b: Browser, private val scope: kotlinx.coroutines.CoroutineScope, ctx: android.content.Context,
               private val onStart: () -> Unit) {
    val x = androidx.compose.animation.core.Animatable(0f)            // page offset, px
    val previewAlpha = androidx.compose.animation.core.Animatable(1f)
    var dir by mutableIntStateOf(0)                                   // +1 next (finger right-to-left), -1 previous
    var target by mutableStateOf<Tab?>(null)
    var committed by mutableStateOf(false)                            // switched: the preview now sits at 0 and fades
    var widthPx = 1f; var gapPx = 0f
    val minFling = android.view.ViewConfiguration.get(ctx).scaledMinimumFlingVelocity.toFloat()
    private var busy = false

    fun begin(d: Int): Boolean {
        if (busy) return false
        busy = true; dir = d; target = b.neighbour(d); committed = false; onStart()
        scope.launch { previewAlpha.snapTo(1f); x.snapTo(0f) }
        return true
    }
    fun drag(total: Float) {
        val lim = if (target != null) widthPx + gapPx else widthPx * 0.20f
        val v = if (dir > 0) total.coerceIn(-lim, 0f) else total.coerceIn(0f, lim)
        scope.launch { x.snapTo(v) }
    }
    fun end(vx: Float) {
        if (dir == 0) return
        val d = dir; val t = target
        val shown = abs(x.value) - gapPx                                // visible width of the preview
        val sameWay = if (d > 0) vx <= 0f else vx >= 0f
        val reverse = abs(vx) >= minFling && !sameWay
        val done = t != null && !reverse && (shown / widthPx >= 0.25f || abs(vx) >= minFling)
        Diag.log("DBG/swipe end dir=$d x=${x.value.toInt()} w=${widthPx.toInt()} vx=${vx.toInt()} minFling=${minFling.toInt()} done=$done to=${t?.host}")
        scope.launch {
            if (done && t != null) {
                x.animateTo(-d * (widthPx + gapPx), androidx.compose.animation.core.tween(250, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
                val paints = b.firstComposites
                committed = true; b.switchBy(d); x.snapTo(0f)
                var n = 0
                if (t.url != null) while (b.firstComposites == paints && n++ < 15) kotlinx.coroutines.delay(20)
                Diag.log("DBG/swipe switched to=${t.host} paintWait=${n * 20}ms painted=${b.firstComposites != paints}")
                previewAlpha.animateTo(0f, androidx.compose.animation.core.tween(200))
            } else {
                x.animateTo(0f, androidx.compose.animation.core.tween(if (reverse) 150 else 200, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
            }
            dir = 0; target = null; committed = false; busy = false
        }
    }
}

/** barGestures — same swipes on every address bar: sideways = TabSwipe (page follows the finger), up = tab overview. */
internal fun Modifier.barGestures(key: Any?, px: Float, swipe: TabSwipe, onOverview: (() -> Unit)?) = pointerInput(key) {
    var dx = 0f; var dy = 0f; var axis = 0                            // 0 undecided, 1 sideways (tab swipe), 2 other
    val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
    detectDragGestures(
        onDragStart = { dx = 0f; dy = 0f; axis = 0; vt.resetTracking() },
        onDragEnd = {
            if (axis == 1) swipe.end(vt.calculateVelocity().x)
            else if (axis == 2 && onOverview != null && -dy > px * 0.7f) onOverview()
        },
        onDragCancel = { if (axis == 1) swipe.end(0f) }
    ) { change, d ->
        change.consume(); dx += d.x; dy += d.y
        vt.addPosition(change.uptimeMillis, change.position)
        if (axis == 0) axis = if (abs(dx) > abs(dy)) (if (swipe.begin(if (dx < 0) 1 else -1)) 1 else 3) else 2
        if (axis == 1) swipe.drag(dx)
    }
}

/** addressContent — inside of the Bottom/Top address capsule: page menu | centred domain | reload, or the
 *  "Search or enter website" placeholder on the Start Page. Thin blue progress line while loading. */
@Composable
private fun AddressContent(ui: Ui, tab: Tab?, private: Boolean, ink: Color, words: String? = null, onVoice: () -> Unit = {}) {
    val onPage = tab?.url != null
    // addressRect — the closing page menu lands on this capsule (Anim.kt readerMorph)
    Box(Modifier.fillMaxSize().onGloballyPositioned { ui.addressRect = it.boundsInWindow() }) {
        if (!onPage) {
            // Start Page: magnifier + placeholder LEFT-aligned (iOS Bottom layout frame 1249)
            Row(Modifier.align(Alignment.CenterStart).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = if (private) Color(0xFFAEAEB2) else Ios.Placeholder)
                Spacer(Modifier.width(6.dp))
                Text("Search or enter website", style = TextStyle(fontSize = 17.sp, color = if (private) Color(0xFFAEAEB2) else Ios.Placeholder), maxLines = 1)
            }
        } else {
            Box(Modifier.align(Alignment.CenterStart).size(44.dp).clickable { ui.readerCollapseMs = 0; ui.pageMenu = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.Subject, "Page Menu", Modifier.size(22.dp), tint = ink)
            }
            // searchWordsCentre — on the chosen engine's results page "🔍 words" replaces the domain (iOS 1557, landscape 1596)
            if (words != null && tab != null) Row(Modifier.align(Alignment.Center).padding(horizontal = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = ink)
                Spacer(Modifier.width(4.dp))
                Text(words, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink), maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            } else Text(tab!!.host.ifBlank { tab.url ?: "" }, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink, textAlign = TextAlign.Center),
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,   // … instead of a mid-word cut
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 48.dp))
            // reload ↻ / stop ✕ while loading / the Voice Search microphone on the engine's results page (iOS 1557, 1596)
            Box(Modifier.align(Alignment.CenterEnd).size(44.dp).clickable { if (tab.loading) tab.session?.stop() else if (words != null) onVoice() else tab.session?.reload() }, contentAlignment = Alignment.Center) {
                Icon(if (tab.loading) Icons.Filled.Close else if (words != null) Icons.Filled.Mic else Icons.Filled.Refresh,
                    if (tab.loading) "Stop" else if (words != null) "Voice Search" else "Reload", Modifier.size(21.dp), tint = ink)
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
            Icon(icon, desc, Modifier.size(size.dp), tint = if (enabled) ink else Ios.disabledOn(ink))
        }
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Btn(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", b.canGoBack(tab), 22,
            onLong = { if (tab?.backList?.isNotEmpty() == true) ui.backHistory = true }) { b.goBack(tab) }
        Btn(Icons.AutoMirrored.Filled.ArrowForwardIos, "Forward", tab?.canForward == true, 22) { tab?.session?.goForward() }
        Btn(Icons.Outlined.IosShare, "Share", onPage) { b.share(ctx, tab!!.title, tab.pageUrl!!) }
        Btn(Icons.AutoMirrored.Outlined.MenuBook, "Show Bookmarks", true) { ui.library = true }
        // Tabs: tap = tab overview; LONG-PRESS = the ••• menu (New Tab, New Private Tab, Safari Settings…), since the
        // Bottom/Top layouts have no ••• button (user 2026-12-09: "in this mode there is no way to get to settings")
        Btn(Icons.Outlined.FilterNone, "Tabs", true, onLong = { ui.moreMenu = true }) { onOverview() }
    }
}

/** bottomPanel — the "Bottom" layout: one big glass panel, address capsule on top, toolbar row under it.
 *  Scrolling down (Ui.barsMin) shrinks the SAME panel smoothly into the small centred domain pill (iOS shot 1176:
 *  "en.wikipedia.org" pill at the bottom, same as Compact's): the panel glass and toolbar fade and fold away while the
 *  address capsule narrows to the domain's width and 34 pt height, its contents cross-fading to the small domain.
 * Purpose/Visual: the full panel, toolbar background and inner address/mini capsule use pageGlass's page blur and rim.
 * Invocation: Settings > Tabs > Bottom. Contract: the same clipping, alpha collapse, lift and gestures remain; each
 * surface reads the page source directly, so the inner address never samples or double-blurs the outer panel.
 * Verification: source/PSI checks; CI/phone covers scroll, tap, long press and swipe. */
@Composable
internal fun BottomPanel(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, swipe: TabSwipe, onOverview: () -> Unit,
                         hide: Float = 0f) {   // hide: search progress (BrowserScreen searchSh); the panel fades while its capsule morphs into the field
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val ink = if (private) Color.White else Ios.Ink
    val fill = if (private) Color(0xFF3A3A3C) else Ios.Glass
    // iOS panel corners are Apple "continuous" corners, ~45 pt (shot 1071 side by side with ours, 2026-12-09)
    val shape = SmoothCornerShape(45.dp)
    // m: 0 = full panel, 1 = scrolled-down mini pill (same 150 ms as the Compact bar's collapse)
    val m by animateFloatAsState(if (ui.barsMin && tab?.url != null) 1f else 0f, tween(150, easing = IosEase), label = "panelMin")
    val miniStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    val words = searchWordsOf(tab?.pageUrl, b.engineFor(private))   // results page: "🔍 words" instead of the domain
    val miniW = with(density) { measurer.measure((words ?: tab?.host ?: "") + if (private) " — Private" else "", miniStyle).size.width.toDp() } + 36.dp +
        if (words != null) 18.dp else 0.dp
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding()
        .padding(start = 14.dp, end = 14.dp, bottom = lerp(13.dp, 10.dp, m))) {
        val innerW = maxWidth - 33.dp
        val maxW = maxWidth   // captured here: nested Column/Box lambdas cannot reach the BoxWithConstraints scope (LayoutScopeMarker)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { alpha = 1f - hide }
            .iosShadow(IosShadow.CapsuleWithToolbar, shape, 1f - m).clip(shape)
            .pageGlass(fill, shape, strength = 1f - m, lensRadius = 45.dp)
            .padding(start = lerp(16.dp, 0.dp, m), end = lerp(17.dp, 0.dp, m), top = lerp(15.dp, 0.dp, m), bottom = lerp(10.dp, 0.dp, m)),
            horizontalAlignment = Alignment.CenterHorizontally) {
            // addressCapsule — grey capsule (panel) that narrows into the glass mini domain pill; grows ~8 % while the
            // long-press menu is open (iOS 1491→1493, Bottom layout: no rise)
            val lift by animateFloatAsState(if (ui.barMenu) 1f else 0f, tween(260, easing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)), label = "barLift")
            Box(Modifier.width(lerp(innerW, miniW.coerceAtMost(maxW), m)).height(lerp(48.dp, 34.dp, m))
                // panelCapRect: where the search field (BottomBar fromPanel) starts and ends; hidden while that field
                // sits on top of it, so there are never two capsules
                .onGloballyPositioned { ui.panelCapRect = it.boundsInWindow() }
                .graphicsLayer { scaleX = 1f + 0.08f * lift; scaleY = 1f + 0.08f * lift; if (hide > 0f) alpha = 0f }
                .iosShadow(IosShadow.ActiveTab, CircleShape, m).clip(CircleShape)
                // addressField tint (item 82): full panel = darker grey pill with no rim (iOS 1071: ~4 % darker than the
                // panel); the rim fades back in as it becomes the mini pill
                // 2026-12-12 (user's iPhone shot): the field is NOT panel-white + grey; it is the page blur + ~2.4 % black
                // (#EEF0F2 on page #F5F5F7, page colours show through), blending to the panel glass as it becomes the mini pill
                .pageGlass(androidx.compose.ui.graphics.lerp(if (private) Color(0x33FFFFFF) else Color(0x0C000000), fill, m),
                    overlay = if (private) Color(0x33FFFFFF).copy(alpha = 0.2f * (1f - m)) else Color.Transparent, rim = m,
                    fill = if (private) null else androidx.compose.ui.graphics.lerp(Color(0x06000000), BarGlassFill, m))
                .barGestures(tab?.id, px, swipe, onOverview).combinedClickable(onLongClick = { if (tab?.url != null) ui.barMenu = true }) { if (m > 0.5f) ui.barsMin = false else ui.search = true }) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - m }) { AddressContent(ui, tab, private, ink, words) { b.onVoiceSearch?.invoke() } }
                if (m > 0f) Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = m }, verticalAlignment = Alignment.CenterVertically) {
                    if (words != null) { Icon(Icons.Filled.Search, null, Modifier.size(15.dp), tint = ink); Spacer(Modifier.width(3.dp)) }
                    Text(words ?: tab?.host ?: "", style = miniStyle.copy(color = ink), maxLines = 1)
                }
            }
            Spacer(Modifier.height(lerp(5.dp, 0.dp, m)))
            if (m < 1f) ToolbarRow(b, ui, tab, ink, Modifier.fillMaxWidth().height(lerp(48.dp, 0.dp, m)).graphicsLayer { alpha = 1f - m }, onOverview)
        }
    }
}

/** topSearchField — the "Top" layout while typing (iOS dump 1188): the pill becomes the text field (x16..334, 44 pt,
 *  text from x28, ⊗ clear inside on the right) and a round white X (Close, x342..386) sits beside it; the suggestions
 *  list runs downward under it (SearchOverlay). Go on the keyboard searches/opens, X closes.
 * Purpose/Contract: pageGlass supplies only the field and X backgrounds, never filters typed text or the clear icon.
 * Verification: source/PSI; CI/phone checks focus, clear, Go and X with IME open. */
@Composable
private fun TopSearchField(b: Browser, ui: Ui, private: Boolean, modifier: Modifier) {
    val ink = if (private) Color.White else Ios.Ink
    val pillFill = if (private) Color(0xFF3A3A3C) else Color(0xFFFCFCFC)
    val fr = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(30); runCatching { fr.requestFocus() } }
    Row(modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxSize().iosShadow(IosShadow.ActiveTab, CircleShape)
            .clip(CircleShape).pageGlass(pillFill).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.text.BasicTextField(ui.query, { onQueryEdit(b, ui, it); ui.queryTouched = true }, singleLine = true,
                textStyle = TextStyle(fontSize = 17.sp, color = ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(Ios.Blue),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { goSearch(b, ui, ui.query.text) }),
                modifier = Modifier.weight(1f).focusRequester(fr))
            if (ui.query.text.isNotEmpty()) Box(Modifier.size(40.dp).clickable { ui.query = androidx.compose.ui.text.input.TextFieldValue(""); ui.queryTouched = true },
                contentAlignment = Alignment.Center) { Icon(Icons.Filled.Cancel, "Clear text", Modifier.size(20.dp), tint = Color(0xFF8E8E93)) }
        }
        Spacer(Modifier.width(8.dp))
        CircleButton(Icons.Filled.Close, "Close", size = 44.dp, fill = pillFill, tint = ink, pageMaterial = true) { ui.search = false }
    }
}

/** topAddressPill — the "Top" layout's address pill under the status bar; shrinks to the small domain on scroll and
 *  turns into the top search field (TopSearchField) while typing.
 * Purpose/Visual: pageGlass follows both the full and mini pill, including the long-press scale.
 * Contract: measured page coordinates include TopGapHost translation; no change to field, progress or gestures.
 * Verification: source/PSI; CI/phone checks Top gap, mini/full, lift, search and swipe. */
@Composable
internal fun TopAddressPill(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, swipe: TabSwipe) {
    if (ui.search) { TopSearchField(b, ui, private, modifier); return }
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val ink = if (private) Color.White else Ios.Ink
    val m by animateFloatAsState(if (ui.barsMin && tab?.url != null) 1f else 0f, tween(150, easing = IosEase), label = "topMin")
    // scrolled (m=1): the pill narrows to a small frosted glass capsule around the domain (iOS 1195), never bare text
    val miniStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val words = searchWordsOf(tab?.pageUrl, b.engineFor(private))   // results page: "🔍 words" instead of the domain
    val miniW = with(LocalDensity.current) { measurer.measure(words ?: tab?.host ?: "", miniStyle).size.width.toDp() } + 28.dp +
        if (words != null) 18.dp else 0.dp
    val fill = androidx.compose.ui.graphics.lerp(if (private) Color(0xFF3A3A3C) else Color(0xFFFCFCFC), if (private) Color(0xFF3A3A3C) else Ios.Glass, m)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp)) {
        val fullW = maxWidth
        // Top layout: same ~8 % grow while the long-press menu is open (assumed like Bottom; Top grow not measured)
        val lift by animateFloatAsState(if (ui.barMenu) 1f else 0f, tween(260, easing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)), label = "barLift")
        Box(Modifier.align(Alignment.TopCenter).width(lerp(fullW, miniW.coerceAtMost(fullW), m)).height(lerp(44.dp, 30.dp, m))
            .graphicsLayer { scaleX = 1f + 0.08f * lift; scaleY = 1f + 0.08f * lift }
            .iosShadow(IosShadow.ActiveTab, CircleShape)
            .clip(CircleShape).pageGlass(fill)
            .barGestures(tab?.id, px, swipe, null).combinedClickable(onLongClick = { if (tab?.url != null) ui.barMenu = true }) { if (m > 0.5f) ui.barsMin = false else ui.search = true }) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - m }) { AddressContent(ui, tab, private, ink, words) { b.onVoiceSearch?.invoke() } }
            if (m > 0f) Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = m }, verticalAlignment = Alignment.CenterVertically) {
                if (words != null) { Icon(Icons.Filled.Search, null, Modifier.size(15.dp), tint = ink); Spacer(Modifier.width(3.dp)) }
                Text(words ?: tab?.host ?: "", style = miniStyle, maxLines = 1)
            }
        }
    }
}

/** topToolbar — the "Top" layout's separate bottom toolbar capsule; slides away while scrolled down.
 * Purpose/Visual: pageGlass behind all five original buttons. Contract: existing slide/fade and tap targets stay intact.
 * Verification: source/PSI; CI/phone checks toolbar actions and scroll hiding. */
@Composable
internal fun TopToolbar(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, onOverview: () -> Unit) {
    val ink = if (private) Color.White else Ios.Ink
    AnimatedVisibility(!(ui.barsMin && tab?.url != null), modifier,
        enter = fadeIn(tween(150, easing = IosEase)) + slideInVertically(tween(150, easing = IosEase)) { it },
        exit = fadeOut(tween(150, easing = IosEase)) + slideOutVertically(tween(150, easing = IosEase)) { it }) {
        ToolbarRow(b, ui, tab, ink, Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 28.dp, end = 28.dp, bottom = 26.dp).height(48.dp)
            .shadow(12.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(CircleShape).pageGlass(if (private) Color(0xFF3A3A3C) else Ios.Glass).padding(horizontal = 8.dp), onOverview)
    }
}

/** landscapeBar — the iPhone LANDSCAPE toolbar (iOS sim run 48421852174, shot 1596 + its element dump; iPhone 17 Pro landscape
 *  874x402 pt, window View=Regular / UsingLoweredBar=false, so the Compact/Bottom/Top setting does not apply in landscape).
 *  ONE row at the top floating over the page (page content sits at the same place with and without it, 1592 vs 1596);
 *  every control 44 pt tall at y 10 inside the safe area:
 *   - backCircle (‹, x72) and bookmarksCircle (open book, x128): two separate white glass circles 12 pt apart;
 *   - landscapeAddressPill: white glass capsule 317.7 pt wide CENTRED on the screen (x278..596) = Page Menu | domain or
 *     "🔍 search words" | reload or the Voice Search mic (same AddressContent as the Bottom/Top pills);
 *   - actionsCapsule: ONE glass capsule (x670..802) holding Share, New Tab (+) and Tabs, 44 pt each.
 *  Hidden completely while scrolled down (1594: no mini domain pill in landscape) and right after rotating (1592); scroll
 *  up shows it again (1596). Tap pill = search, long-press = bar menu, sideways swipe = switch tab, Tabs long-press = •••.
 *  Purpose/Visual: pageGlass covers both left circles, centred address and right action capsule.
 *  Contract: all controls keep their clipping, geometry and handlers; rotation remeasures the page source strips.
 *  Verification: source/PSI; CI/phone checks rotation, search, actions, long press and swipe. */
@Composable
internal fun LandscapeBar(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, swipe: TabSwipe, onOverview: () -> Unit) {
    val ctx = LocalContext.current
    val ink = if (private) Color.White else Ios.Ink
    val fill = if (private) Color(0xFF3A3A3C) else Ios.Glass
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val onPage = tab?.url != null
    val words = searchWordsOf(tab?.pageUrl, b.engineFor(private))
    val shadow = Modifier.shadow(12.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
    AnimatedVisibility(!(ui.barsMin && onPage), modifier,
        enter = fadeIn(tween(150, easing = IosEase)) + slideInVertically(tween(150, easing = IosEase)) { -it },
        exit = fadeOut(tween(150, easing = IosEase)) + slideOutVertically(tween(150, easing = IosEase)) { -it }) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .padding(start = 10.dp, end = 10.dp, top = 10.dp).height(44.dp)) {
            // 317.7 pt on the 874 pt iPhone; narrower only when the side groups (100 / 132 dp + 12 dp gaps) would not fit
            val pillW = minOf(318.dp, maxWidth - (132.dp + 12.dp) * 2)
            Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircleButton(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", size = 44.dp, tint = ink, fill = fill, enabled = b.canGoBack(tab), pageMaterial = true,
                    onLongClick = { if (tab?.backList?.isNotEmpty() == true) ui.backHistory = true }) { b.goBack(tab) }
                CircleButton(Icons.AutoMirrored.Outlined.MenuBook, "Show Bookmarks", size = 44.dp, tint = ink, fill = fill, pageMaterial = true) { ui.library = true }
            }
            Box(Modifier.align(Alignment.Center).width(pillW).fillMaxHeight().then(shadow).clip(CircleShape).pageGlass(fill)
                .barGestures(tab?.id, px, swipe, onOverview).combinedClickable(onLongClick = { if (onPage) ui.barMenu = true }) { ui.search = true }) {
                AddressContent(ui, tab, private, ink, words) { b.onVoiceSearch?.invoke() }
            }
            Row(Modifier.align(Alignment.CenterEnd).then(shadow).clip(CircleShape).pageGlass(fill)) {
                @Composable
                fun Btn(icon: ImageVector, desc: String, enabled: Boolean = true, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
                    Box(Modifier.size(44.dp).combinedClickable(enabled = enabled, onLongClick = onLong, onClick = onClick), contentAlignment = Alignment.Center) {
                        Icon(icon, desc, Modifier.size(22.dp), tint = if (enabled) ink else Ios.disabledOn(ink))
                    }
                Btn(Icons.Outlined.IosShare, "Share", onPage) { b.share(ctx, tab!!.title, tab.pageUrl!!) }
                Btn(Icons.Filled.Add, "New Tab") { b.newTab(b.space, null) }
                Btn(Icons.Outlined.FilterNone, "Tabs", onLong = { ui.moreMenu = true }) { onOverview() }
            }
        }
    }
}
