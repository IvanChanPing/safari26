package com.ivanchanping.safari26

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.asAndroidBitmap
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import dev.chrisbanes.haze.hazeSource

/**
 * BrowserScreen.kt — the main Safari screen (everything the user sees outside the full-screen sheets).
 *
 * Layers, bottom to top:
 *  1. pageView — one GeckoView showing the current tab's session (or the shared reader session when Reader is on).
 *  2. Start Page (StartPage.kt) when the current tab has no URL.
 *  3. tabGroupPill — small glass capsule "Test >" top-left when inside a named Tab Group; tap = tab overview.
 *  4. bottomBar — floating Back circle (or Back+Forward capsule) · address capsule · ••• circle, 34dp above the bottom.
 *     Address capsule: page-menu button (left) · domain · reload/stop (right) · thin blue progress line.
 *     Gestures on the capsule: tap = search; swipe right-to-left = next tab, left-to-right = previous tab (iOS 26, verified
 *     in the sim capture shots 0376-0381); swipe up = tab overview.
 *  5. overlays: page menu, Page Menu sheet, ••• menu, link long-press menu, search, find bar, tab overview, Tab Groups
 *     sheet, bookmarks library, Add Bookmark, alerts, website permission prompt, text-size pill, toast.
 * Status: compile target for CI; on-device behaviour UNVERIFIED until the user runs the APK.
 */
class Ui {
    var pageMenu by mutableStateOf(false)
    /** > 0 while the page menu closes into the address bar after Show/Hide Reader (ms; Anim.kt readerCollapse). */
    var readerCollapseMs by mutableIntStateOf(0)
    /** Reader state when Show/Hide Reader was tapped: the closing menu keeps its label/card (iOS keeps "Show Reader"). */
    var readerCollapseFrom = false
    /** Window rect of the visible address capsule (Compact pill / Bottom+Top AddressContent): where the closing page menu lands. */
    var addressRect by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** Window rect of the Bottom layout panel's address capsule: where the search field starts/ends its morph. */
    var panelCapRect by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    /** True while the page menu overlay is composed; the Reader wipe cover takes over its dim when it goes (ReaderWipe.kt). */
    var pageMenuOnScreen by mutableStateOf(false)
    /** Snapshot of the page taken when Show Reader was tapped (tab id, picture): Hide Reader reveals it straight away. */
    var preReaderShot: Pair<Long, androidx.compose.ui.graphics.ImageBitmap>? = null
    /** Show/Hide Reader page change in progress (ReaderWipe.kt): snapshot cover of the page being left. */
    var readerWipe by mutableStateOf<ReaderWipe?>(null)
    /** Set by BrowserScreen: snapshot the page, then Show/Hide Reader (ReaderWipe.kt). */
    var onReaderToggle: ((Tab) -> Unit)? = null
    var pageSheet by mutableStateOf(false)
    var moreMenu by mutableStateOf(false)
    var moreRect by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)   // bottom bar ••• circle, window px (MoreTip points at it)
    var search by mutableStateOf(false)
    // the address pill's text while it is the search field (the pill itself becomes the field — user 2026-12-09)
    var query by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    var queryTouched by mutableStateOf(false)
    // queryCompletion — where the inline history autofill starts in [query] (-1 = none); see Search.kt onQueryEdit
    var queryCompletion by mutableIntStateOf(-1)
    var find by mutableStateOf<String?>(null)          // non-null = find bar open (initial text)
    var selection by mutableStateOf<org.mozilla.geckoview.GeckoSession.SelectionActionDelegate.Selection?>(null)   // iOS selection bar (SelectionBar.kt)
    var overview by mutableStateOf(false)
    // pageRect — the web page's real on-screen rectangle (window px) saved when the overview opens; the page-to-card zoom
    // starts and ends exactly there so the snapshot lines up with the live page (Chromium shrink/expand offset fix 75b0d17)
    var pageRect: androidx.compose.ui.geometry.Rect? = null
    // overviewBarAlpha — while the tab overview zooms in/out, the page's own bottom bar stays on screen ABOVE it (iOS
    // 3543 f38-40: bar unchanged while the page leaves) and cross-fades with the overview toolbar: 1 - overview chrome.
    var overviewBarAlpha by mutableStateOf(1f)
    var manageGroups by mutableStateOf(false)
    var library by mutableStateOf(false)
    var settings by mutableStateOf(false)              // Safari Settings page (Settings.kt), from the ••• menu
    var settingsPage by mutableStateOf<String?>(null)  // open Settings straight on this page (search intro "Learn more…" -> "about")
    var addBookmark by mutableStateOf<BookmarkDraft?>(null)
    var alert by mutableStateOf<AlertSpec?>(null)
    var confirm by mutableStateOf<ConfirmSpec?>(null)
    var webAlert by mutableStateOf<WebAlertSpec?>(null)   // website prompt glass alert (WebPrompts.kt)
    var clearHistory by mutableStateOf(false)          // Clear History sheet (ClearHistory.kt)
    var link by mutableStateOf<LinkSpec?>(null)
    var previewOpen by mutableStateOf<PreviewOpen?>(null)   // link preview growing into the page (Menus.kt PreviewExpand)
    var extPopup by mutableStateOf<Pair<String, org.mozilla.geckoview.GeckoSession>?>(null)   // add-on popup / options sheet
    var textPill by mutableStateOf(false)
    var hideToolbar by mutableStateOf(false)
    var security by mutableStateOf(false)
    var privateIntro by mutableStateOf(false)
    var strongestAsk by mutableStateOf<((Boolean) -> Unit)?>(null)   // first-start Strongest question (Tabs.kt StrongestAskSheet)
    var permission by mutableStateOf<PermissionAsk?>(null)
    var toast by mutableStateOf<String?>(null)
    var customize by mutableStateOf(false)
    var privacy by mutableStateOf(false)               // Privacy Report sheet
    var fullscreen by mutableStateOf(false)            // a page (video) asked for full screen: hide all bars
    var barMenu by mutableStateOf(false)              // long-press the address bar: Share / Copy / Voice Search / groups / Close Tab
    var backHistory by mutableStateOf(false)          // long-press Back: back-history popover over the bar
    var barsMin by mutableStateOf(false)              // bottom bar minimized to the small domain pill (scrolled down)
    fun anyOpen() = webAlert != null || clearHistory || pageMenu || pageSheet || moreMenu || search || find != null || overview || manageGroups || library ||
        addBookmark != null || alert != null || link != null || textPill || security || privateIntro || strongestAsk != null || permission != null || customize || settings
    /** Purpose: dismiss the top UI before Back reaches Gecko history. Invocation: BrowserScreen's system Back handler.
     * Contract: preview dismissal clears its navigation owner and releases its session; the disposed grow effect cannot
     * start a late load. Visual: Back dismisses the retained page-sized preview cover. Verification: phone UNVERIFIED. */
    fun closeTop(): Boolean {
        when {
            webAlert != null -> webAlert?.onCancel?.invoke()
            alert != null -> alert = null
            permission != null -> { permission?.answer?.invoke(PermAnswer.DENY); permission = null }
            addBookmark != null -> addBookmark = null
            link != null -> { previewOpen?.releasePreview(); previewOpen = null; link = null }
            previewOpen != null -> { previewOpen?.releasePreview(); previewOpen = null }
            privateIntro -> privateIntro = false
            strongestAsk != null -> strongestAsk?.invoke(false)   // Back = Not Now
            manageGroups -> manageGroups = false
            security -> security = false
            privacy -> privacy = false
            clearHistory -> clearHistory = false
            customize -> customize = false
            pageSheet -> pageSheet = false
            library -> library = false
            overview -> overview = false
            find != null -> find = null
            search -> search = false
            pageMenu -> pageMenu = false
            moreMenu -> moreMenu = false
            textPill -> textPill = false
            else -> return false
        }
        return true
    }
}

data class AlertSpec(val title: String, val message: String?, val initial: String = "", val ok: String = "OK", val onOk: (String) -> Unit)
/** confirmSpec — two-button glass alert (Cancel | action). destructive = red action text on grey pill (iOS capture 0543, delete tab group). */
data class ConfirmSpec(val title: String, val message: String, val yes: String, val destructive: Boolean = false, val onNo: () -> Unit = {}, val onYes: () -> Unit)
data class LinkSpec(val tab: Tab, val url: String, val title: String, val isImage: Boolean, val bookmark: Bookmark? = null, val shareRow: Boolean = true,
                    val fromRight: Boolean = false)   // fromRight — pressed on the right half: the menu opens on the right (iOS 1794)
data class BookmarkDraft(val title: String, val url: String, val editing: Bookmark? = null)

private val iosEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)   // CAMediaTimingFunction default

@Composable
fun BrowserScreen(b: Browser, ui: Ui, unlockPrivate: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val tab = b.currentTab
    // pageBackend — SurfaceView (GeckoView's default) on Android 14+: its position follows view translation in step (API 24+)
    // and it takes partial alpha (API 34+), so the tab-swipe slide and the Reader cross-fade still work. TextureView only on
    // older phones: phone trace 2026-12-09 13:20 showed TextureView#draw() on the UI thread for every Gecko frame
    // (1174 draws, 6.9 s of 38 s, up to 35 ms each) — the scroll jank.
    val pageView = remember { InsetGeckoView(ctx).apply { if (android.os.Build.VERSION.SDK_INT < 34) setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); onDown = { b.lastTouchFrac = it } } }
    // pageHost — parent that owns the Top layout's top gap (TopGapHost.kt); topGapPx = how much of it shows right now
    LaunchedEffect(b.androidAutofill) { pageView.setAutofillEnabled(b.androidAutofill); Diag.log("androidAutofill ${b.androidAutofill}") }
    var topGapPx by remember { mutableIntStateOf(0) }
    // ptrOn — a pull-to-refresh reload is running (TopGapHost pullToRefresh: grey 8-spoke spinner in a band above the page)
    var ptrOn by remember { mutableStateOf(false) }
    val pageHost = remember { TopGapHost(ctx, pageView).apply {
        onGap = { topGapPx = it }
        onRefreshing = { ptrOn = it }
        onRefresh = { b.currentTab?.session?.reload(); Diag.log("ptr reload ${b.currentTab?.host}") }
    } }
    // pullToRefresh end — keep the band open until the reload has started and finished (Tab.loading), then close it
    LaunchedEffect(ptrOn) {
        if (!ptrOn) return@LaunchedEffect
        val started = kotlinx.coroutines.withTimeoutOrNull(1500) { snapshotFlow { b.currentTab?.loading == true }.first { it } }
        val done = kotlinx.coroutines.withTimeoutOrNull(20000) { snapshotFlow { b.currentTab?.loading == true }.first { !it } }
        Diag.log("ptr loaded started=${started != null} done=${done != null}")
        pageHost.endRefresh()
    }
    val fade = remember { Animatable(1f) }
    val widthPx = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    // a Reader change made from the page menu uses the wipe (ReaderWipe.kt) instead of this fade-in
    LaunchedEffect(tab?.reader) { if (ui.readerWipe != null) { fade.snapTo(1f); return@LaunchedEffect }; fade.snapTo(0f); fade.animateTo(1f, tween(Dur.READER, easing = IosEase)) }
    // DBG/jank — scrolling-jank probe (user 2026-12-09 "Scrolin jank"): counts late UI frames while the page scrolls and
    // auto-uploads one line per scroll burst via Diag, so the cause is measured, not guessed. Remove once fixed.
    val hostView = androidx.compose.ui.platform.LocalView.current
    val jank = remember { JankProbe({ hostView.display?.refreshRate ?: 60f }) { "layout=${b.tabLayout} gap=$topGapPx barsMin=${ui.barsMin} firstComposites=${b.firstComposites} surfaceChanges=${pageView.surfaceChanges} last=${pageView.lastSurface} sizeChanges=${pageView.sizeChanges} child=${pageView.getChildAt(0)?.javaClass?.simpleName}" } }
    DisposableEffect(b) {
        var lastY = 0
        b.onScroll = { t, y ->
            if (t === b.currentTab) {
                jank.poke()
                (ctx as? MainActivity)?.noteMotion()   // public ScrollDelegate also covers asynchronous/fling scrolling
                pageHost.rootAtTop = y <= 0   // Top layout: a down-drag may re-open the top gap only at the page top
                val dy = y - lastY
                if (dy > 14 && y > 80) ui.barsMin = true else if (dy < -14 || y < 24) ui.barsMin = false
                lastY = y
            }
        }
        // text selection in the current tab -> iOS selection bar (SelectionBar.kt); other tabs' callbacks ignored
        b.onSelection = { s, sel -> if (s === b.currentTab?.session) ui.selection = sel }
        onDispose { b.onScroll = null; b.onSelection = null }
    }
    LaunchedEffect(tab?.id, tab?.url) { ui.barsMin = false; ui.selection = null }
    val private = b.space == SPACE_PRIVATE

    // The GeckoView always shows the tab's own session (Firefox's Reader view loads inside the same tab).
    val shown: GeckoSession? = if (tab == null || tab.url == null) null else tab.session
    LaunchedEffect(tab?.id, tab?.url != null) { tab?.let { b.wake(it) } }
    LaunchedEffect(shown) {
        val s = shown
        Diag.log("DBG/black shown=${tab?.host} same=${pageView.session === s} open=${s?.isOpen} view=${pageView.width}x${pageView.height} att=${pageView.isAttachedToWindow}")
        if (pageView.session !== s) {
            if (pageView.session != null) pageView.releaseSession()
            if (s != null) {
                var n = 0
                while (!s.isOpen && n++ < 40) delay(50)   // onNewSession: GeckoView opens the returned session itself
                if (s.isOpen) pageView.setSession(s)
                Diag.log("DBG/black setSession open=${s.isOpen} waited=${n * 50}ms")
            }
        }
        // Purpose: include compositor-only page motion in the activity's 90 Hz/idle policy, not just touch scrolling.
        // Invocation: the displayed Gecko session's actual layer updates (flings, video and CSS animations).
        // Contract: use Gecko's public observer; unregister on session switch/composition disposal. Background events
        // are ignored by MainActivity. No forced invalidation, continuous frame polling or new page script.
        // Verification: cached Gecko API/source checked; exercise via GitHub APK and DBG/jank refresh logs on phone.
        val compositor = s?.compositorController
        val draw = Runnable { (ctx as? MainActivity)?.noteMotion() }
        compositor?.addDrawCallback(draw)
        try { kotlinx.coroutines.awaitCancellation() } finally { compositor?.removeDrawCallback(draw) }
    }
    LaunchedEffect(ui.overview) { Diag.log("DBG/black overview=${ui.overview} tab=${tab?.host} view=${pageView.width}x${pageView.height} vis=${pageView.visibility} host=${pageHost.visibility} sess=${pageView.session?.isOpen}") }
    LaunchedEffect(ui.toast) { if (ui.toast != null) { delay(2200); ui.toast = null } }

    // readerToggle — Show/Hide Reader from the page menu: snapshot the page being left (<= 250 ms, like openOverview), put it
    // over the GeckoView as the wipe cover (ReaderWipe.kt), then change the page. No snapshot -> plain change (old fade).
    ui.onReaderToggle = { t ->
        val show = !t.reader
        val go = { if (show) ReaderExt.show(t) else ReaderExt.hide(t) }
        if (t !== b.currentTab || pageView.session == null) go() else {
            var done = false
            val start: (android.graphics.Bitmap?) -> Unit = { bmp ->
                if (!done) {
                    done = true
                    val img = bmp?.asImageBitmap()
                    // Hide: the page under the Reader is the one we pictured at Show; reveal it now instead of waiting for Back
                    val under = if (!show) ui.preReaderShot?.takeIf { it.first == t.id }?.second else null
                    if (img != null) ui.readerWipe = ReaderWipe(t, img, show, t.contentPaints, android.os.SystemClock.uptimeMillis(), under)
                    ui.preReaderShot = if (show && img != null) t.id to img else null
                    Diag.log("readerWipe ${if (show) "show" else "hide"} shot=${bmp?.width}x${bmp?.height} under=${under != null}")
                    go()
                }
            }
            pageView.capturePixels().accept({ start(it) }, { start(null) })
            pageView.postDelayed({ start(null) }, 250)
        }
    }
    fun capture(t: Tab?) { if (t != null && t.url != null && pageView.session != null) pageView.capturePixels().accept({ bmp -> b.setThumb(t, bmp) }, { }) }
    // tabSwipe — one controller for the sideways drag on every layout's address bar (Layouts.kt TabSwipe, Firefox port):
    // drives the page offset below and the next/previous tab preview; snapshot of the page taken as the drag starts
    val swipeScope = rememberCoroutineScope()
    val swipe = remember { TabSwipe(b, swipeScope, ctx) { capture(b.currentTab) } }
    swipe.widthPx = widthPx; swipe.gapPx = with(LocalDensity.current) { 48.dp.toPx() }
    // startPageShot — the Start Page is Compose, not Gecko, so capturePixels cannot picture it; with no picture the overview's
    // page zoom (Tabs.kt flyingPage) had nothing to fly and the overview just appeared (user 2026-12-10: "the start page needs
    // to be an image otherwise it didn't ani when you click the tab button"). The Start Page is recorded into this layer as it
    // draws (developer.android.com "Write contents of a composable to a bitmap") and turned into a bitmap on demand; on API 28+
    // that bitmap is HARDWARE (androidx LayerSnapshotV28 builds it via Bitmap.createBitmap(Picture)), so it is copied to
    // ARGB_8888 before setThumb scales it and writes the JPEG. Diag "startPageShot" lines. Phone UNVERIFIED.
    val startLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var startRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // openOverview — take a FRESH page snapshot first, then open: the overview has no fade (user 2026-12-09 "No fad plz"),
    // so the snapshot zooming into its card must be the current page, not an old one. Never waits more than 250 ms.
    fun openOverview() {
        val loc = IntArray(2); pageView.getLocationInWindow(loc)
        ui.pageRect = if (pageView.width > 0 && pageView.height > 0) androidx.compose.ui.geometry.Rect(loc[0].toFloat(), loc[1].toFloat(),
            (loc[0] + pageView.width).toFloat(), (loc[1] + pageView.height).toFloat()) else null
        val t = tab
        if (t != null && t.url == null) {   // Start Page: picture the Compose page itself (startPageShot), same 250 ms cap
            ui.pageRect = startRect ?: ui.pageRect
            var done = false
            val open: () -> Unit = { if (!done) { done = true; ui.overview = true } }
            swipeScope.launch {
                try {
                    val shot = startLayer.toImageBitmap().asAndroidBitmap()
                    val soft = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        if (shot.config == android.graphics.Bitmap.Config.HARDWARE) shot.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else shot
                    }
                    if (soft != null) b.setThumb(t, soft)
                    Diag.log("startPageShot ${soft?.width}x${soft?.height}")
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { Diag.log("startPageShot failed $e") }
                open()
            }
            pageView.postDelayed({ open() }, 250)
            return
        }
        if (t == null || t.url == null || pageView.session == null) { ui.overview = true; return }
        var done = false
        val open: () -> Unit = { if (!done) { done = true; ui.overview = true } }
        pageView.capturePixels().accept({ bmp -> b.setThumb(t, bmp); open() }, { open() })
        pageView.postDelayed({ open() }, 250)
    }

    BackHandler(enabled = true) {
        val t = b.currentTab
        if (ui.fullscreen) { t?.session?.exitFullScreen(); return@BackHandler }
        if (ui.closeTop()) return@BackHandler
        when {
            t?.reader == true -> ReaderExt.hide(t)
            b.goBack(t) -> Unit                    // page history, else close a tab opened from another and return to it
            else -> (ctx as? android.app.Activity)?.moveTaskToBack(true)
        }
    }

    val groupName = b.groupName(b.space)
    // Settings > Tabs layout (Layouts.kt). Top: the address pill sits under the status bar, so the page, the group pill
    // and its hairline all move down by TOP_BAR_SPACE (iOS shot 1129: group pill under the top address bar).
    val layout = b.tabLayout
    // landscape: iOS uses its own one-row top bar whatever the layout setting (LandscapeBar in Layouts.kt; sim 1596), so the
    // Top layout's pill / page gap are portrait-only
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val topPill = layout == "Top" && !landscape && !ui.overview && ui.find == null && !ui.fullscreen
    val topOff = if (layout == "Top" && !landscape && !ui.fullscreen) TOP_BAR_SPACE else 0.dp
    // topPageSlide — Top layout: there is NO flat bar (user 2026-12-09 "Stil bad top"). iOS 1195/1198: the page always
    // runs under the status bar and the glass pill; only at the very top of a page does the content start below the
    // pill (a content inset). Our model: the GeckoView fills the whole screen (no status-bar padding in Top) and is
    // moved down by T = max(0, H - scrollY*density), H = status bar + pill space, so at scroll 0 content sits under
    // the pill and once scrolled past H it runs under it. setDynamicToolbarMaxHeight(H) + setVerticalClipping(T - H)
    // (Fenix EngineViewClippingBehavior model) keep the page's own layout and fixed bars right. Content moves at 2x
    // speed during the first H px of scroll (no content-inset API in GeckoView).
    val topLayout = layout == "Top" && !landscape && !ui.fullscreen
    val dens = LocalDensity.current
    val statusPx = if (topLayout) androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(dens).toFloat() else 0f
    val topOffPx = with(dens) { topOff.toPx() }
    val topH = statusPx + topOffPx
    // the gap is handed to TopGapHost (drag closes it at 1x, see TopGapHost.kt); full again on a new page / tab
    val gapH = if (topLayout && tab?.url != null) topH.toInt() else 0
    val gapKey = remember { arrayOfNulls<Any>(1) }   // plain holder: written in SideEffect, must not recompose
    // bottomInset — window Y of the top of whichever bar sits at the bottom (measured on screen, so the Bottom panel's
    // shrink to the mini pill is followed); TopGapHost.bindBottom puts a page's bottom-pinned content above it, like
    // iOS 26 (see TopGapHost bottomInset). Off while typing, in find, full screen, landscape and the tab overview.
    val barTop = remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val barPos = Modifier.onGloballyPositioned { barTop.intValue = it.boundsInWindow().top.toInt() }
    val bottomOn = androidx.compose.runtime.rememberUpdatedState(ui.find == null && !ui.fullscreen && !ui.search && !landscape && !ui.overview)
    val bottomKey = androidx.compose.runtime.rememberUpdatedState("$layout/$landscape")
    LaunchedEffect(pageHost) {
        val hold = arrayOf<Any?>(null, 0)   // [layout key, largest cover seen for it]
        androidx.compose.runtime.snapshotFlow { Triple(barTop.intValue, bottomOn.value, bottomKey.value) }.collect { (top, on, key) ->
            val loc = IntArray(2); pageHost.getLocationInWindow(loc)
            val now = if (on && top >= 0) (loc[1] + pageHost.height - top).coerceIn(0, pageHost.height / 3) else 0
            if (key != hold[0]) { hold[0] = key; hold[1] = now } else hold[1] = maxOf(hold[1] as Int, now)
            pageHost.bindBottom(if (on) hold[1] as Int else 0, now)
        }
    }
    androidx.compose.runtime.SideEffect {
        val key = Triple(tab?.id, tab?.url, gapH)
        pageHost.bind(gapH, reset = key != gapKey[0]); gapKey[0] = key
    }
    val topShown = if (gapH > 0) (topGapPx.toFloat() / gapH).coerceIn(0f, 1f) else 1f
    val topOffNow = topOff * topShown
    // landscapeTabBar — iOS Settings > Tabs > Landscape Tab Bar: in landscape a row of the space's tabs sits above the
    // page (icon + title, current tab on a light-grey capsule, tap to switch, + for a new tab); page moves down by its height
    // NOT copied from iOS on purpose: iOS 1592 hides the bar right after turning to landscape, but here the bar only comes
    // back on a scroll event (no mini pill in landscape), so a page that cannot scroll would leave it hidden for good
    val stripOn = landscape && b.landscapeTabBar && !ui.fullscreen && !topLayout && !ui.overview
    val stripH = if (stripOn) 40.dp else 0.dp
    // pageInset log — values read in composition (WindowInsets.* getters are @Composable; the first pass may read 0 and the
    // effect re-runs when the real value arrives)
    val tapBottom = WindowInsets.tappableElement.getBottom(dens)
    val navBottom = WindowInsets.navigationBars.getBottom(dens)
    LaunchedEffect(tapBottom, navBottom) { Diag.log("pageInset tappableBottom=${tapBottom}px navBottom=${navBottom}px") }
    // Purpose/Visual: every floating browser bar reads only page pixels, with Start Page captured directly by Haze.
    // Contract: one coordinator survives tab changes; source identity changes with tab/session/navigation. Source strips
    // sit behind AndroidView, and menus/overview are outside the source. Fullscreen/overview stop and clear captures.
    // Verification: API/PSI/source checks here; CI and phone cover scrolling latency, rotation, IME and gestures.
    val pageGlass = rememberPageGlass(pageView, shown, tab?.id, tab?.url, private, !ui.fullscreen && !ui.overview)
    CompositionLocalProvider(LocalPageGlass provides pageGlass) {
    Box(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else Ios.PageBg)) {
        PageGlassSources(pageGlass)
        // pageOuter/pageInner — the page's bounds; shared by the GeckoView and the Reader wipe cover drawn over it. The
        // white backing is added for the GeckoView only: on the cover it was drawn before (so outside) the wipe's
        // clipRect and painted the live Reader page white during the wipe (phone video 2026-12-15 11:50, 4.18-4.56 s).
        val pageOuter = Modifier.fillMaxSize()
                .then(if (ui.fullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)))
        val pageInner = Modifier.then(if (ui.fullscreen || topLayout) Modifier else Modifier.statusBarsPadding()).padding(top = stripH)
                // no TabGroupBanner band any more (user 2026-12-09 "Tab group pill should not have a bar"): page runs under the pill
        // 1. pageView
        AndroidView(
            factory = { pageHost },
            // pageAboveNavButtons — with 3-button navigation the page ends above the ◁ ▢ ☰ bar, so a site's bottom-pinned box
            // (user 2026-12-10: Google's "Ask a follow-up") is not covered by the buttons. Same as Chrome: it extends the page
            // only into the GESTURE bar area (Chrome blog "edge-to-edge"; Chromium 073687e: tappableElements() insets always
            // applied). Android: tappable-element insets shrink when the bar lets taps through (gesture bar), so gesture-nav
            // phones keep the full-height page. Full-screen video keeps the whole screen.
            modifier = pageOuter.background(Color.White).then(pageInner).graphicsLayer { translationX = swipe.x.value; alpha = fade.value }
        )
        // 1d. readerWipeCover — snapshot of the page being left, wiped away once the new page has painted (ReaderWipe.kt)
        ui.readerWipe?.let { w -> if (w.tab === tab && !ui.overview) ReaderWipeCover(ui, w, pageOuter.then(pageInner)) else LaunchedEffect(w) { if (ui.readerWipe === w) ui.readerWipe = null } }
        // 1c. landscapeTabBar row
        if (stripOn) LandscapeTabStrip(b, private, Modifier.statusBarsPadding().fillMaxWidth().height(stripH))
        // 1b. websiteTint — status-bar strip in the page's colour (TintExt.kt); Compact / Bottom only, not Private
        val tintC = tab?.tint
        if (b.websiteTint && tintC != null && tab.url != null && !private && !topLayout && !ui.fullscreen)
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars).background(tintC))
        // 1a. topFade — Top layout: soft page-coloured fade over the status bar + upper pill area once content runs under
        //     the pill (iOS 1195: text scrolling under the status bar fades out instead of showing a hard band)
        if (topLayout && tab?.url != null && !ui.overview && topShown < 1f) {
            val bg = if (private) Color(0xFF1C1C1E) else Color.White
            Box(Modifier.fillMaxWidth().height(with(dens) { statusPx.toDp() } + 34.dp).graphicsLayer { alpha = 1f - topShown }
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0.85f), bg.copy(alpha = 0f)))))
        }
        // 2. Start Page for an empty tab
        if (tab == null || tab.url == null) {
            if (tab == null && private) Box(Modifier.fillMaxSize().hazeSource(pageGlass.haze)) { PrivateEmpty(b, ui) } else
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = swipe.x.value }   // moves with a bar swipe like the page
                .onGloballyPositioned { startRect = it.boundsInWindow() }
                .hazeSource(pageGlass.haze)
                .drawWithContent { startLayer.record { this@drawWithContent.drawContent() }; drawLayer(startLayer) }) {   // startPageShot
            StartPage(b, private, onOpen = { url -> b.currentTab?.let { t -> b.load(t, url) } }, onCustomize = { ui.customize = true },
                onLongPress = { bm -> b.currentTab?.let { t -> ui.link = LinkSpec(t, bm.url, bm.title, false, bm) } },
                topInset = topOff)   // iOS shows no group pill over the Start Page (shot 0861): page starts under the status bar
            }
        }
        // Purpose: previewExpand sits above both Gecko AND Start Page (Favorites can also open a preview), under the bars.
        // Invocation: tap LinkMenu's big card. Contract: the source remains until PreviewExpand commits a copy frame;
        // a tab/overview change cancels motion and releases the retained preview, without navigating another tab.
        // Visual: rounded card grows into the page, no crossfade. Verification: phone status UNVERIFIED; Diag timings.
        ui.previewOpen?.let { po ->
            if (po.tab === tab && !ui.overview) {
                val pr = remember(po) {
                    val loc = IntArray(2); pageView.getLocationInWindow(loc)
                    androidx.compose.ui.geometry.Rect(loc[0].toFloat(), loc[1].toFloat(), (loc[0] + pageView.width).toFloat(), (loc[1] + pageView.height).toFloat())
                }
                PreviewExpand(b, ui, po, pr)
            } else LaunchedEffect(po) { po.releasePreview(); if (ui.previewOpen === po) ui.previewOpen = null }
        }
        // 2a. tabSwipePreview — full-page picture of the tab a bar swipe is heading to: its last snapshot (Tab.thumb, white
        //     if none yet) or the Start Page, riding one screen width + 48 dp beside the page; after the switch it sits over
        //     the new page and fades out (Firefox TabPreview). Same box as the page view so the snapshot lines up.
        val swipeTo = swipe.target
        if (swipeTo != null) {
            Box(Modifier.fillMaxSize().then(if (ui.fullscreen || topLayout) Modifier else Modifier.statusBarsPadding())
                .graphicsLayer {
                    translationX = if (swipe.committed) 0f else swipe.x.value + swipe.dir * (swipe.widthPx + swipe.gapPx)
                    alpha = swipe.previewAlpha.value
                }
                .hazeSource(pageGlass.haze)
                .onGloballyPositioned { pageGlass.preview = it }
                .background(if (swipeTo.url == null) (if (private) Color(0xFF1C1C1E) else Ios.PageBg) else Color.White)) {
                val thumb = swipeTo.thumb
                if (swipeTo.url == null) StartPage(b, private, onOpen = {}, onCustomize = {}, onLongPress = {}, topInset = topOff)
                else if (thumb != null) androidx.compose.foundation.Image(thumb, null, Modifier.fillMaxWidth(),
                    contentScale = androidx.compose.ui.layout.ContentScale.FillWidth, alignment = Alignment.TopCenter)
            }
        }
        DisposableEffect(pageGlass, swipeTo) { onDispose { pageGlass.preview = null } }
        // 3. tabGroupPill — near-white capsule "Test ›" top-left over a LOADED page in a named group (iOS TabGroupBanner,
        //    shots 0185/0247 measured at 3 px/pt: capsule x16 y72..120 (10 pt under the status bar), 77x47 pt, fill #FCFCFC,
        //    faint shadow; 17 pt semibold black name, grey chevron ~6x10 pt 7 pt after it, 16 pt side insets).
        //    Hidden on the Start Page (0861). Tap = this group's tab overview (iOS 0248 -> 0250).
        if (groupName != null && tab?.url != null && !ui.overview && !ui.fullscreen) {
            Row(
                Modifier.statusBarsPadding().padding(start = 16.dp, top = 10.dp + topOffNow).height(47.dp)
                    // pill shadow stronger now that it floats over the page itself (user 2026-12-09 "Also shadow where it goes")
                    .shadow(14.dp, CircleShape, ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
                    .clip(CircleShape).pageGlass(if (private) Ios.GlassDark else Color(0xFFFCFCFC)).clickable { openOverview() }
                    .padding(start = 16.dp, end = 9.dp),   // end 16 pt minus the 7 dp blank right of the 21 dp chevron glyph
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(groupName, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.Black))
                // 21 dp Material chevron: glyph ~6.5x10.5 dp with ~7.5 dp blank on its left = the 7 pt gap after the name
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(21.dp), tint = Ios.Secondary)
            }
        }
        // 3b. search screen (suggestions / Start Page) sits UNDER the bar: the bar's address pill is the search field
        // Start Page cross-fades in/out behind the field over the same time as the field (iOS run 50131131252)
        Overlay(ui.search, enter = fadeIn(tween(Dur.SEARCH_OPEN, easing = SearchOpenEase)), exit = fadeOut(tween(Dur.SEARCH_CLOSE, easing = SearchCloseEase))) { SearchOverlay(b, ui, tab) }
        // searchSh — ONE open/close progress for the address-bar search (0 = bar, 1 = field above the keyboard), shared by
        // the Compact bar and the Bottom panel so the Bottom panel's capsule morphs into the field instead of being swapped
        // for a field that is already full size (phone trace 2026-12-17: Bottom layout showed sh=1.00 on the first frame).
        // Timing/curves from a real iPhone 60 fps recording (WebKit bug 336037 att 482913).
        val searchSh by animateFloatAsState(if (ui.search) 1f else 0f,
            if (ui.search) tween(Dur.SEARCH_OPEN, easing = SearchOpenEase) else tween(Dur.SEARCH_CLOSE, easing = SearchCloseEase), label = "barSearch")
        // 4. bottomBar (or the hidden-toolbar domain chip) — drawn here normally, or above the tab overview while it zooms
        val bars: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        if (ui.find == null && !ui.fullscreen) {   // stays under the search field: same pill (user 2026-12-09)
            if (ui.hideToolbar && tab?.url != null) {
                Text(tab.host, style = TextStyle(fontSize = 13.sp, color = Color.Black),
                    modifier = Modifier.align(Alignment.BottomCenter).then(barPos).navigationBarsPadding().padding(bottom = 8.dp)
                        .clip(CircleShape).pageGlass(if (private) Ios.GlassDark else Ios.Glass).clickable { ui.hideToolbar = false }.padding(horizontal = 14.dp, vertical = 6.dp))
            } else {
                // bottomBar — ONE pill: scrolling down shrinks the address capsule itself into the small centred domain pill
                // (side buttons fade away); scroll up / tap grows the same pill back (iOS capture 0686-0690; user 2026-12-09
                // "it should all be the same pill").
                when {
                    // Top typing: the field is at the top (TopAddressPill -> TopSearchField), nothing at the bottom (iOS 1188)
                    layout == "Top" && !landscape && ui.search -> {}
                    // landscape: one top row (back, bookmarks | centred pill | share, +, tabs), iOS 1596; typing still uses
                    // the field above the keyboard (landscape typing not captured on iOS yet)
                    landscape && !ui.search ->
                        LandscapeBar(b, ui, tab, private, Modifier.align(Alignment.TopCenter).padding(top = stripH), swipe, onOverview = { openOverview() })
                    // Bottom (portrait): the panel fades away while its address capsule morphs into the Compact field above
                    // the keyboard (iOS 1168: Bottom uses the same field); both are composed while searchSh is between 0 and 1
                    layout == "Bottom" && !landscape -> {
                        if (searchSh < 1f) BottomPanel(b, ui, tab, private, Modifier.align(Alignment.BottomCenter).then(barPos), swipe, onOverview = { openOverview() }, hide = searchSh)
                        if (ui.search || searchSh > 0f) BottomBar(b, ui, tab, private, Modifier.align(Alignment.BottomCenter).then(barPos), swipe = swipe,
                            onOverview = { openOverview() }, sh = searchSh, fromPanel = true)
                    }
                    // typing in Compact (and landscape typing): the Compact field above the keyboard
                    layout == "Compact" || ui.search ->
                        BottomBar(b, ui, tab, private, Modifier.align(Alignment.BottomCenter).then(barPos), swipe = swipe, onOverview = { openOverview() }, sh = searchSh)
                    else -> TopToolbar(b, ui, tab, private, Modifier.align(Alignment.BottomCenter).then(barPos), onOverview = { openOverview() })
                }
            }
            if (topPill) TopAddressPill(b, ui, tab, private, Modifier.align(Alignment.TopCenter), swipe)
        }
        }
        // Compact: the long-press menu (and its dim) goes UNDER the bar so the lifted pill stays white (iOS 1483)
        if (b.tabLayout == "Compact") Overlay(tab?.takeIf { ui.barMenu && it.url != null }) { BarLongPressMenu(b, ui, it) }
        if (!ui.overview) bars()
        // moreTip — first finished page load, Compact layout only (iOS sim shot 0029): popover over the ••• circle saying
        // Bookmarks / Share / Tabs live in that menu. Gone for good after ✕ or opening the menu (Browser.moreTipSeen).
        Overlay(tab?.takeIf { b.tabLayout == "Compact" && !b.moreTipSeen && it.url != null && !it.loading && !ui.search && !ui.moreMenu && ui.moreRect != null }) { MoreTip(b, ui) }
        // 5. overlays
        // Every overlay goes through Overlay(...) (Anim.kt): layer fade + per-panel motion, kept alive while animating out.
        // after Show/Hide Reader the menu animates itself into the bar (readerCollapse) instead of the layer fade
        Overlay(tab?.takeIf { ui.pageMenu }, exit = if (ui.readerCollapseMs > 0) ExitTransition.None else fadeOut(tween(Dur.FADE, easing = IosEase))) { PageMenu(b, ui, it) }
        // no fade/scale: Mac screen recording (60 fps, run 48229520437) shows it appear and vanish in a single frame
        // every menu animates (user 2026-12-09): pops out of the Back button like the ••• menu
        Overlay(tab?.takeIf { ui.backHistory && it.backList.isNotEmpty() }) { BackHistoryPopover(ui, it) }
        if (b.tabLayout != "Compact") Overlay(tab?.takeIf { ui.barMenu && it.url != null }) { BarLongPressMenu(b, ui, it) }
        Overlay(ui.textPill) { TextSizePill(b, ui) }
        Overlay(ui.moreMenu) { MoreMenu(b, ui, tab, onAllTabs = { ui.moreMenu = false; openOverview() }) }
        Overlay(ui.find?.let { f -> tab?.session?.let { s -> f to s } }) { (f, s) -> FindBar(ui, s, f) }
        // iOS text-selection bar: pops out of the selection (Modifier.pop inside SelectionBar), fades away
        Overlay(ui.selection) { SelectionBar(b, ui, it) }
        Overlay(tab?.takeIf { ui.pageSheet }) { PageMenuSheet(b, ui, it) }
        Overlay(tab?.takeIf { ui.security }) { SecuritySheet(it) { ui.security = false } }
        Overlay(tab?.takeIf { ui.privacy }) { PrivacySheet(b, it) { ui.privacy = false } }
        // tab overview: NO layer fade (user video 2026-12-09 frames 77-80: the fade showed the live page and the shrinking
        // card at once). The page snapshot zooming into its card is the whole open/close motion (Tabs.kt pageZoom).
        Overlay(ui.overview, enter = EnterTransition.None, exit = ExitTransition.None) { TabOverview(b, ui, unlockPrivate) }
        if (ui.overview && ui.overviewBarAlpha > 0.01f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = ui.overviewBarAlpha }) { bars() }
        Overlay(ui.manageGroups) { ManageGroupsSheet(b, ui, unlockPrivate) }
        Overlay(ui.privateIntro) { PrivateIntroSheet(b, ui, unlockPrivate) }
        // strongestAsk — Strongest Protection is off by default (user 2026-12-10); ask everyone once, including people who
        // already have it on (older builds had it on by default, so "on" is not always their choice; the sheet then offers
        // Keep Protection On / Turn Off). Answer is saved, applied live and logged (Diag "strongestAsk").
        LaunchedEffect(Unit) {
            val p = b.prefs
            if (!p.getBoolean("strongestAsked", false)) {
                ui.strongestAsk = { on ->
                    p.edit().putBoolean("strongestAsked", true).putBoolean("set:strongestFp", on).commit()
                    ui.strongestAsk = null; b.applyEngineSettings(); Diag.log("strongestAsk answer on=$on")
                }
            }
        }
        Overlay(ui.strongestAsk) { StrongestAskSheet(b, b.prefs.getBoolean("set:strongestFp", false), it) }
        // Bookmarks sheet closes without a fade (user 2026-12-17): it slides down (Modifier.sheet) while only its dim
        // fades (Modifier.scrimFade). Was a whole-overlay fadeOut, except ExitTransition.None while a row preview opened.
        Overlay(ui.library, exit = ExitTransition.None) { LibrarySheet(b, ui) }
        Overlay(ui.settings) { SettingsScreen(b, ui) }    // before the alerts: its Clear History confirm draws on top
        Overlay(ui.clearHistory) { ClearHistorySheet(b, ui) }   // over History (Library) and Settings, both open it
        Overlay(ui.link) { LinkMenu(b, ui, it) }          // after the Bookmarks sheet: its rows open this menu on top
        Overlay(ui.extPopup) { ExtensionPopupSheet(ui, it.first, it.second) }   // over Settings too (Extension Settings rows)
        Overlay(ui.customize) { CustomizeSheet(b) { ui.customize = false } }
        Overlay(ui.addBookmark) { AddBookmarkSheet(b, ui, it) }
        Overlay(ui.alert) { a -> InputAlert(a.title, a.message, a.initial, a.ok, onCancel = { ui.alert = null }) { ui.alert = null; a.onOk(it) } }
        Overlay(ui.confirm) { c ->
            ConfirmAlert(c.title, c.message, "Cancel", c.yes, onNo = { ui.confirm = null; c.onNo() }, onYes = { ui.confirm = null; c.onYes() }, destructive = c.destructive)
        }
        Overlay(ui.permission) { p ->
            StackedAlert("“${p.host}” Would Like to Use Your ${p.what}", "You can change this in Website Settings in the page menu.", listOf<Pair<String, () -> Unit>>(
                "Allow" to { ui.permission = null; p.answer(PermAnswer.ALLOW) },
                "Allow This Time" to { ui.permission = null; p.answer(PermAnswer.ONCE) },   // user 2026-12-10
                "Don’t Allow" to { ui.permission = null; p.answer(PermAnswer.DENY) }))
        }
        Overlay(ui.webAlert) { WebAlert(it) }             // website alert / confirm / prompt / <select> / login (WebPrompts.kt)
        // toast — small dark capsule at the top
        AnimatedVisibility(ui.toast != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
            enter = fadeIn(tween(200, easing = iosEase)) + slideInVertically(tween(250, easing = iosEase)) { -it },
            exit = fadeOut(tween(200, easing = iosEase))) {
            Text(ui.toast ?: "", style = TextStyle(fontSize = 15.sp, color = Color.White),
                modifier = Modifier.clip(CircleShape).background(Color(0xE6202022)).padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
    }
}

/** bottomBar — the three floating controls along the bottom (see file header).
 * Purpose/Visual: page-blurred glass behind Back/Forward, every full/mini/search/reader address state and More/Cancel.
 * Invocation: Compact, plus Bottom typing. Contract: pageGlass changes background drawing only; the same pill keeps
 * its progress, clear/mic/reload, long-press lift, IME morph and swipe handlers. More-menu fade keeps its existing alpha.
 * Verification: source/PSI checks; CI/phone must exercise each control and the animated states. */
@Composable
private fun BottomBar(b: Browser, ui: Ui, tab: Tab?, private: Boolean, modifier: Modifier, swipe: TabSwipe, onOverview: () -> Unit,
                      sh: Float, fromPanel: Boolean = false) {
    val px = with(LocalDensity.current) { 70.dp.toPx() }
    val fill = if (private) Color(0xFF3A3A3C) else Ios.Glass
    val ink = if (private) Color.White else Ios.Ink
    val onPage = tab?.url != null
    // on the chosen engine's results page the pill shows "🔍 words" instead of the domain, full and mini (iOS 1557/1570)
    val words = if (onPage) searchWordsOf(tab?.pageUrl, b.engineFor(private)) else null
    // glass: 0 while the ••• menu is open — iOS (clip 4866) drops the glass + shadow of Back and the address pill and the
    // ••• circle grows into the menu; the controls' icons/text stay
    val glass by animateFloatAsState(if (ui.moreMenu) 0f else 1f, tween(Dur.FADE, easing = IosEase), label = "barGlass")
    // m: 0 = full bar, 1 = scrolled-down mini pill. One animated value drives every piece of the same pill.
    val m by animateFloatAsState(if (ui.barsMin && onPage) 1f else 0f, tween(150, easing = IosEase), label = "barMin")   // 60 fps Mac capture: collapse ≈117 ms
    // sh: address bar tapped -> Back / ••• fade away and the capsule hands over to the search field drawn on top of it
    // Timing from the slowed iOS 26 recording (sim run 50131131252, frames ff/iOS_open_frames.jpg / iOS_close_frames.jpg,
    // 2026-12-17): open ≈1.2 s slowed / 3.4 ≈ 350 ms, close ≈1.4 s slowed ≈ 410 ms. On Close the field narrows straight into
    // the pill (no narrower host-only step), so the old searchClosePinch (narrow-then-widen, run 8113) is gone.
    // sh is now hoisted (BrowserScreen searchSh). fromPanel = Bottom layout: the capsule starts/ends on the panel's capsule
    // (ui.panelCapRect) instead of the Compact pill, and the Compact-only Back circle stays hidden.
    val side = maxOf(m, sh)
    val sideShow = if (fromPanel) 0f else 1f
    var selfRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val mm = m
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(ui.search) { if (ui.search) { kotlinx.coroutines.delay(30); runCatching { fr.requestFocus() } } }
    val miniStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier.fillMaxWidth().navigationBarsPadding()
            .then(if (ui.search || sh > 0f) Modifier.imePadding() else Modifier)   // the pill rides the keyboard up, and back down while closing
            // iOS 26.5 (capture 0758 / SPEC START_PAGE): Back 34..82, pill 90..312, ••• 320..368 pt -> 34 pt side insets;
            // search field (capture 0774): field 20..338 + Close 346..394 -> insets 20 left / 8 right while searching
            .padding(start = androidx.compose.ui.unit.lerp(34.dp, 20.dp, sh), end = androidx.compose.ui.unit.lerp(34.dp, 8.dp, sh),
                bottom = androidx.compose.ui.unit.lerp(26.dp, 10.dp, maxOf(m, sh)))
    ) {
        val W = maxWidth
        val leftW = if (onPage && tab!!.canForward) 96.dp else 48.dp
        val gap = 8.dp
        val miniW = with(density) { measurer.measure((words ?: tab?.host ?: "") + if (private) " — Private" else "", miniStyle).size.width.toDp() } + 36.dp +
            if (words != null) 18.dp else 0.dp   // + the 15 dp magnifier and its 3 dp gap
        val capW0 = androidx.compose.ui.unit.lerp(W - leftW - 48.dp - gap * 2, miniW.coerceAtMost(W), mm)
        // Bottom layout: start geometry = the panel capsule's on-screen rect, measured against this bar's own row (selfRect)
        val pr = if (fromPanel) ui.panelCapRect else null
        val sr = selfRect
        val fromX = if (pr != null && sr != null) with(density) { (pr.left - sr.left).toDp() } else null
        val fromW = if (pr != null) with(density) { pr.width.toDp() } else null
        val fromDy = if (pr != null && sr != null) pr.center.y - sr.center.y else 0f   // px, panel capsule centre vs bar row centre
        val capW = androidx.compose.ui.unit.lerp(fromW ?: capW0, W - 48.dp - gap, sh)          // search: full width, X on the right
        val capH = androidx.compose.ui.unit.lerp(48.dp, 34.dp, mm)
        val capX = androidx.compose.ui.unit.lerp(fromX ?: androidx.compose.ui.unit.lerp(leftW + gap, (W - capW0) / 2, mm), 0.dp, sh)
        // DBG/searchanim (temporary, 2026-12-17): on the phone the bar showed no widening when the field opened, it "just
        // disappeared". For 900 ms after ui.search flips, log every frame: ms, progress sh, capsule x/width (dp), keyboard
        // inset (px) and the capsule's real rect on screen (px). Sent to the box by Diag (lines kept under its 500-char cap).
        val dbgSh by androidx.compose.runtime.rememberUpdatedState(sh)
        val dbgX by androidx.compose.runtime.rememberUpdatedState(capX)
        val dbgW by androidx.compose.runtime.rememberUpdatedState(capW)
        val dbgIme by androidx.compose.runtime.rememberUpdatedState(WindowInsets.ime.getBottom(density))
        LaunchedEffect(ui.search) {
            val head = "DBG/searchanim ${if (ui.search) "open" else "close"} layout=${b.tabLayout}"
            val t0 = androidx.compose.runtime.withFrameNanos { it }
            var sb = StringBuilder(head)
            while (true) {
                val ms = (androidx.compose.runtime.withFrameNanos { it } - t0) / 1_000_000
                val r = ui.addressRect
                sb.append(" | ").append(ms).append(" sh=").append("%.2f".format(dbgSh)).append(" x=").append(dbgX.value.toInt())
                    .append(" w=").append(dbgW.value.toInt()).append(" ime=").append(dbgIme)
                    .append(" r=").append(r?.let { "${it.left.toInt()},${it.top.toInt()},${it.width.toInt()}" } ?: "none")
                if (sb.length > 380) { Diag.log(sb.toString()); sb = StringBuilder(head) }
                if (ms > 900) break
            }
            if (sb.length > head.length) Diag.log(sb.toString())
        }
        // barLift — long-press menu open: pill rises + grows (below); in Compact this bar is drawn ABOVE the menu's dim
        // (BrowserScreen overlays), so the pill stays white like iOS 1483 while the side circles fade back
        val lift by animateFloatAsState(if (ui.barMenu) 1f else 0f, tween(260, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)), label = "barLift")
        Box(Modifier.fillMaxWidth().height(48.dp).onGloballyPositioned { selfRect = it.boundsInWindow() }) {
            if (onPage && tab!!.canForward) {
                // backForwardCapsule — one glass capsule holding < and > when there is forward history (grows out of the Back circle)
                Row(Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = sideShow * (1f - side) * (1f - 0.45f * lift); scaleX = 1f - 0.4f * side; scaleY = 1f - 0.4f * side }.height(48.dp)
                    // shadow + round clip BEFORE animateContentSize: it clips everything after it to its rectangle (no
                    // option to turn that off), which cut the shadow off square under the capsule (CI frame 05-tb-hist)
                    .shadow(12.dp * glass, CircleShape).clip(CircleShape).animateContentSize(tween(Dur.MENU, easing = IosEase)).pageGlass(fill, strength = glass), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).combinedClickable(enabled = b.canGoBack(tab) && m < 0.5f,
                        onLongClick = { if (tab.backList.isNotEmpty()) ui.backHistory = true }) { b.goBack(tab) }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", Modifier.size(20.dp).padding(start = 4.dp), tint = if (b.canGoBack(tab)) ink else Ios.disabledOn(ink))
                    }
                    Box(Modifier.size(48.dp).clickable(enabled = m < 0.5f) { tab.session?.goForward() }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, "Forward", Modifier.size(20.dp), tint = ink)
                    }
                }
            } else {
                // backCircle — disabled grey chevron on the Start Page / first page
                CircleButton(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = sideShow * (1f - side) * (1f - 0.45f * lift); scaleX = 1f - 0.4f * side; scaleY = 1f - 0.4f * side },
                    fill = fill, elevation = 12.dp * glass, tint = ink, enabled = b.canGoBack(tab) && m < 0.5f,
                    pageMaterial = true, materialStrength = glass,
                    onLongClick = { if (tab?.backList?.isNotEmpty() == true) ui.backHistory = true }) { b.goBack(tab) }
            }
            // addressCapsule — lifts while the long-press menu is open (iOS 1481→1483: up ~23 pt, ~12 % bigger)
            Box(
                Modifier.align(Alignment.BottomStart).offset(x = capX).width(capW).height(capH)
                    .onGloballyPositioned { ui.addressRect = it.boundsInWindow() }   // readerMorph target (Anim.kt)
                    .graphicsLayer { translationY = -23.dp.toPx() * lift + fromDy * (1f - sh); scaleX = 1f + 0.12f * lift; scaleY = 1f + 0.12f * lift }.iosShadow(IosShadow.ActiveTab, CircleShape, glass)
                    .clip(CircleShape).pageGlass(fill, strength = glass)
                    .then(if (ui.search) Modifier else Modifier.barGestures(tab?.id, px, swipe, onOverview))   // no tab swipe while typing (Firefox: not with the keyboard up)
                    .combinedClickable(enabled = !ui.search, onLongClick = { if (tab?.url != null) ui.barMenu = true }) { if (m > 0.5f) ui.barsMin = false else ui.search = true }
            ) {
                if (ui.search) {
                    // the pill IS the search field now: whole URL selected, ⊗ clear inside
                    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.text.BasicTextField(ui.query, { onQueryEdit(b, ui, it); ui.queryTouched = true }, singleLine = true,
                            textStyle = TextStyle(fontSize = 17.sp, color = ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(Ios.Blue),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                                imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { goSearch(b, ui, ui.query.text) }),
                            modifier = Modifier.weight(1f).focusRequester(fr))
                        if (ui.query.text.isNotEmpty()) Box(Modifier.size(36.dp).clickable { ui.query = androidx.compose.ui.text.input.TextFieldValue(""); ui.queryTouched = true },
                            contentAlignment = Alignment.Center) { Icon(Icons.Filled.Cancel, "Clear", Modifier.size(20.dp), tint = Color(0xFF8E8E93)) }
                    }
                } else if (!onPage) {
                    Row(Modifier.fillMaxSize().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Search, null, Modifier.size(21.dp), tint = ink)
                        Spacer(Modifier.width(10.dp))
                        Text("Search or enter website", style = TextStyle(fontSize = 17.sp, color = if (private) Color(0xFFAEAEB2) else Ios.Placeholder), maxLines = 1)
                    }
                } else {
                    // collapsed look of the same pill: just the domain, smaller, centred
                    // iOS Private mode: "en.wikipedia.org — Private" with the "— Private" part lighter (60 fps capture t≈7888.9)
                    if (mm > 0f) Row(Modifier.align(Alignment.Center).graphicsLayer { alpha = mm }, verticalAlignment = Alignment.CenterVertically) {
                        // miniSearchGlyph — small black magnifier before the search words in the mini pill (iOS 1570)
                        if (words != null) { Icon(Icons.Filled.Search, null, Modifier.size(15.dp), tint = ink); Spacer(Modifier.width(3.dp)) }
                        Text(androidx.compose.ui.text.buildAnnotatedString {
                            append(words ?: tab!!.host.ifBlank { tab.url ?: "" })
                            if (private) withStyle(androidx.compose.ui.text.SpanStyle(color = ink.copy(alpha = 0.55f))) { append(" — Private") }
                        }, style = miniStyle.copy(color = ink), maxLines = 1)
                    }
                    Row(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - mm }, verticalAlignment = Alignment.CenterVertically) {
                        // pageMenuButton — left icon; a filled blue circle with the reader glyph while Reader is on
                        Box(Modifier.size(48.dp).clickable(enabled = m < 0.5f) { ui.readerCollapseMs = 0; ui.pageMenu = true }, contentAlignment = Alignment.Center) {
                            if (tab!!.reader) Box(Modifier.size(30.dp).clip(CircleShape).background(Ios.Blue), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Outlined.ChromeReaderMode, "Page Menu", Modifier.size(18.dp), tint = Color.White)
                            } else Icon(Icons.AutoMirrored.Outlined.Subject, "Page Menu", Modifier.size(22.dp), tint = ink)
                        }
                        if (words != null && tab != null) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            // barSearchWords — magnifier + the search words in place of the domain on the engine's results page (iOS 1557)
                            Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = ink)
                            Spacer(Modifier.width(4.dp))
                            Text(words, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink), maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        // barDomain — centred between the page-menu and reload icons like iOS 1481 (was left-aligned and cut
                        // off mid-word: CI frame 01-start showed "exam" for example.com); ends in … when it doesn't fit
                        } else Text(tab!!.host.ifBlank { tab.url ?: "" }, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = ink,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        // reloadButton (↻) on ordinary pages (iOS 1578); on the engine's results page it is a microphone =
                        // Voice Search (iOS 1557/1585); a stop ✕ while loading
                        Box(Modifier.size(44.dp).clickable(enabled = m < 0.5f) {
                            if (tab.loading) tab.session?.stop() else if (words != null) b.onVoiceSearch?.invoke() else tab.session?.reload()
                        }, contentAlignment = Alignment.Center) {
                            Icon(if (tab.loading) Icons.Filled.Close else if (words != null) Icons.Filled.Mic else Icons.Filled.Refresh,
                                if (tab.loading) "Stop" else if (words != null) "Voice Search" else "Reload", Modifier.size(21.dp), tint = ink)
                        }
                    }
                    // progressLine — thin blue line along the bottom of the capsule while loading
                    val prog by animateFloatAsState(tab!!.progress.coerceIn(5, 100) / 100f, tween(250, easing = IosEase), label = "progress")
                    if (tab.loading) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp).fillMaxWidth(prog)
                        .height(2.dp).background(Ios.Blue))
                }
            }
            // ••• turns into the round X (Cancel) while the pill is the search field
            // Bottom layout: there is no ••• here, so the X only fades in/out with the search progress
            CircleButton(if (ui.search || fromPanel) Icons.Filled.Close else Icons.Filled.MoreHoriz, if (ui.search || fromPanel) "Cancel" else "More",
                Modifier.align(Alignment.BottomEnd).onGloballyPositioned { if (!fromPanel) ui.moreRect = it.boundsInWindow() }
                    .graphicsLayer { alpha = (if (fromPanel) sh else 1f) * (1f - m) * (1f - 0.45f * lift); scaleX = 1f - 0.4f * m; scaleY = 1f - 0.4f * m },
                fill = fill, tint = ink, enabled = m < 0.5f, pageMaterial = true) {
                if (ui.search) ui.search = false else { ui.moreMenu = true; if (!b.moreTipSeen) { b.moreTipSeen = true; b.save(); Diag.log("moreTip closed by menu") } }
            }
            // while the menu is open a tap anywhere on this bar just closes the menu (it sits above the menu's dim)
            if (ui.barMenu) Box(Modifier.matchParentSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { ui.barMenu = false })
        }
    }
}

/** textSizePill — floating white "A | A" capsule above the bottom bar (iOS collapses the page menu into it). */
@Composable
private fun TextSizePill(b: Browser, ui: Ui) {
    Scrim(Color.Transparent) { ui.textPill = false }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
        GlassPanel(Modifier.width(200.dp).pop(TransformOrigin(0.5f, 1f)), radius = 26.dp) {
            Row(Modifier.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight().clickable { b.setTextSize(b.fontFactor - 0.1f) }, contentAlignment = Alignment.Center) { Text("A", fontSize = 14.sp) }
                Text("${(b.fontFactor * 100).toInt()}%", style = TextStyle(fontSize = 13.sp, color = Ios.Secondary))
                Box(Modifier.weight(1f).fillMaxHeight().clickable { b.setTextSize(b.fontFactor + 0.1f) }, contentAlignment = Alignment.Center) { Text("A", fontSize = 21.sp) }
            }
        }
    }
}

/**
 * BackHistoryPopover — "long-press Back" list (iOS 26.5 capture 0696 / 0761): one white glass rounded panel that sits
 * over the bar's left part (covers Back + the address pill; the right-hand ••• stays visible), its bottom edge on the
 * bar's bottom edge, ~249 pt wide, text inset ~27 pt. Each row: page title (17 sp black, one line, …) over its grey
 * address (15 sp). Tapping a row jumps there with GeckoSession.gotoHistoryIndex; tapping anywhere else closes it.
 * Rows: most recent page nearest the bar (bottom) — UNVERIFIED: the captures only ever had one entry.
 */
@Composable
private fun BackHistoryPopover(ui: Ui, tab: Tab) {
    Scrim(Color.Transparent) { ui.backHistory = false }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 27.dp, bottom = 26.dp), contentAlignment = Alignment.BottomStart) {
        // backHistoryPanel — white glass rounded rectangle over the Back circle + pill (bottom-left); grows out of the
        // Back button (bottom-left origin) and shrinks back into it (Modifier.pop, same as the ••• menu)
        GlassPanel(Modifier.width(250.dp).heightIn(max = 440.dp).pop(TransformOrigin(0.1f, 1f)), radius = 34.dp) {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState(Int.MAX_VALUE))) {
                for (e in tab.backList) {
                    // backHistoryRow — title over grey url, full-width tap target
                    Column(Modifier.fillMaxWidth().clickable { ui.backHistory = false; tab.session?.gotoHistoryIndex(e.index) }
                        .padding(start = 27.dp, end = 20.dp, top = 17.dp, bottom = 17.dp)) {
                        Text(e.title, style = TextStyle(fontSize = 17.sp, color = Color.Black), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(e.url.removePrefix("https://").removePrefix("http://").removePrefix("www."), style = TextStyle(fontSize = 15.sp, color = Ios.Secondary),
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** DBG/jank — Choreographer probe: after each scroll event it watches frames for 0.8 s and logs frames / late frames
 *  (> 1.5 refresh intervals) / worst gap. Measures OUR UI thread only (Gecko's compositor runs elsewhere). */
private class JankProbe(private val hz: () -> Float, private val what: () -> String) : android.view.Choreographer.FrameCallback {
    private var last = 0L; private var until = 0L; private var running = false
    private var frames = 0; private var slow = 0; private var worst = 0L
    fun poke() {
        until = System.nanoTime() + 800_000_000L
        if (!running) { running = true; last = 0L; frames = 0; slow = 0; worst = 0L; android.view.Choreographer.getInstance().postFrameCallback(this) }
    }
    override fun doFrame(t: Long) {
        if (last != 0L) {
            val d = t - last; frames++
            if (d > (1.5e9 / hz()).toLong()) slow++
            if (d > worst) worst = d
        }
        last = t
        if (System.nanoTime() < until) android.view.Choreographer.getInstance().postFrameCallback(this)
        else { running = false; if (frames > 5) Diag.log("DBG/jank ${what()} hz=${hz().toInt()} frames=$frames late=$slow worst=${worst / 1_000_000}ms") }
    }
}

/** landscapeTabStrip — the iOS Landscape Tab Bar row: one chip per tab of the current space (site initial + title, max
 *  220 dp), current tab on a light-grey capsule, tap = Browser.select, trailing + = new tab. Scrolls sideways when full. */
@Composable
private fun LandscapeTabStrip(b: Browser, private: Boolean, modifier: Modifier) {
    val tabs = b.tabsIn(b.space)
    val cur = b.currentTab
    val fg = if (private) Color.White else Color.Black
    val st = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(cur?.id) { tabs.indexOfFirst { it.id == cur?.id }.takeIf { it >= 0 }?.let { st.animateScrollToItem(it) } }
    Row(modifier.background(if (private) Color(0xFF1C1C1E) else Ios.PageBg).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.lazy.LazyRow(Modifier.weight(1f), state = st, horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            items(tabs.size) { i ->
                val t = tabs[i]
                val on = t.id == cur?.id
                Row(Modifier.widthIn(max = 220.dp).height(32.dp).clip(CircleShape)
                    .background(if (on) (if (private) Color(0xFF3A3A3C) else Color(0xFFE3E3E8)) else Color.Transparent)
                    .clickable { b.select(t) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(18.dp).clip(CircleShape).background(Color(0xFFC7C7CC)), contentAlignment = Alignment.Center) {
                        Text((t.host.firstOrNull() ?: '•').uppercase(), fontSize = 10.sp, color = Color.White)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(t.title.ifBlank { t.host.ifBlank { "Start Page" } }, fontSize = 14.sp, color = fg, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.size(32.dp).clip(CircleShape).clickable { b.newTab(b.space, null) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, "New Tab", Modifier.size(20.dp), tint = fg)
        }
    }
}

/**
 * BarLongPressMenu — long-press the address bar (iOS 26.5 sim capture 1483): page dims grey, the bar stays on top, and a
 * 250 dp white glass menu sits centred just above the bar: [share] Share, [link] Copy, [mic] Voice Search | divider |
 * [two squares] Switch Tab Groups >, [arrow-out-of-box] Move to Tab Group > | divider | red [x] Close Tab. Rows 42 pt.
 * Switch / Move open a glass pull-down of the groups (same rows as the page menu). Voice Search = Android speech
 * recognizer (MainActivity.voiceLauncher) feeding Browser.load. Status: compile-checked; not seen on a phone.
 */
@Composable
private fun BarLongPressMenu(b: Browser, ui: Ui, tab: Tab) {
    val ctx = LocalContext.current
    var switchMenu by remember { mutableStateOf(false) }
    var moveMenu by remember { mutableStateOf(false) }
    val close = { ui.barMenu = false }
    Scrim { close() }
    // barMenuPlacement (iOS 1483 / 1493 / 1503): Compact = just above the pill, Bottom = just above the two-row bar block,
    // Top = just below the top bar (rows start ~18 pt under it); same rows in all three
    // landscape: the bar is the top row (LandscapeBar), so the menu drops from the top just under it
    val land = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val top = b.tabLayout == "Top" || land
    Box(Modifier.fillMaxSize().then(if (top) Modifier.statusBarsPadding().padding(top = if (land) 64.dp else 88.dp) else Modifier.navigationBarsPadding()
            .padding(bottom = if (b.tabLayout == "Bottom") 149.dp else 92.dp)),   // Bottom: bar block 13+10+48+5+48+15 = 139 dp + 10 gap (Layouts.kt)
        contentAlignment = if (top) Alignment.TopCenter else Alignment.BottomCenter) {
        // barMenuPanel — white glass rounded rectangle centred on the bar side, grows out of the bar (pop from its edge)
        GlassPanel(Modifier.width(250.dp).pop(TransformOrigin(0.5f, if (top) 0f else 1f)), radius = 34.dp) {
            Spacer(Modifier.height(6.dp))
            MenuRow("Share", Icons.Outlined.IosShare, height = 42.dp) { close(); b.share(ctx, tab.title, tab.pageUrl ?: "") }
            // on the engine's results page iOS shows "Copy Search Terms" then "Copy Link" (1587); elsewhere just "Copy"
            val words = searchWordsOf(tab.pageUrl, b.engineFor(b.space == SPACE_PRIVATE))
            if (words != null) MenuRow("Copy Search Terms", Icons.Outlined.ContentCopy, height = 42.dp) { close(); b.copy(words); ui.toast = "Copied" }
            MenuRow(if (words != null) "Copy Link" else "Copy", Icons.Filled.Link, height = 42.dp) { close(); b.copy(tab.pageUrl ?: ""); ui.toast = "Copied" }
            MenuRow("Voice Search", Icons.Filled.Mic, height = 42.dp) { close(); b.onVoiceSearch?.invoke() }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), thickness = 0.5.dp, color = Ios.Separator)
            Box {
                MenuRow("Switch Tab Groups", Icons.Outlined.FilterNone, height = 42.dp,
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp)) }) { switchMenu = true }
                GlassPullDown(switchMenu, { switchMenu = false }, offsetY = 44.dp, width = 240.dp) {
                    (listOf(b.home) + b.groups.map { it.id }).forEach { s ->
                        PullRow(b.spaceName(s), checked = b.space == s) {
                            switchMenu = false; close(); b.space = s; if (b.tabsIn(s).isEmpty()) b.newTab(s, null)
                        }
                    }
                }
            }
            Box {
                MenuRow("Move to Tab Group", Icons.AutoMirrored.Outlined.OpenInNew, height = 42.dp,
                    trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp)) }) { moveMenu = true }
                GlassPullDown(moveMenu, { moveMenu = false }, offsetY = 44.dp, width = 240.dp) {
                    (listOf(b.home) + b.groups.map { it.id }).forEach { s ->
                        PullRow(b.spaceName(s), checked = tab.groupId == s) { moveMenu = false; close(); b.moveToGroup(tab, s) }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), thickness = 0.5.dp, color = Ios.Separator)
            MenuRow("Close Tab", Icons.Filled.Close, color = Ios.Red, height = 42.dp) { close(); b.closeTab(tab) }
            Spacer(Modifier.height(6.dp))
        }
    }
}
