package com.ivanchanping.safari26

import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.positionInParent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.flow.first
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Tabs.kt — tab overview + tab groups + Private, rebuilt from the iOS 26.5 capture (NOTES.md 0234-0301):
 *  - TabOverview: soft blue gradient, ••• (top-left) and search (top-right) circles, big group title, 2-column tab cards
 *    (thumbnail, close x, caption), bottom bar [+] [segmented group pill: Private | N Tabs | groups…] [blue ✓].
 *  - Overview ••• menu: Manage Tab Groups, Rename Tab Group, Arrange Tabs By > Title/Website, Copy N Links, Add Bookmarks for N Tabs.
 *  - ManageGroupsSheet: bottom "Tab Groups" sheet (Edit / ✓), rows N Tabs, groups (checked = current), Private; "New Empty Tab Group".
 *    Edit mode: each group gets a ••• menu with Copy Links / Rename / Delete.
 *  - PrivateIntroSheet: dark "Locked Private Browsing" sheet shown the first time Private is opened (Turn On / Not Now).
 *  - PrivateEmpty: grey hand + "Private Browsing" explainer when Private has no tabs.
 */
// overviewBg — iOS overview background sampled from the user's crop (centre column, 2026-12-10): blue at the top, pale
// lavender in the middle, aqua lower down, sky blue at the bottom
private val overviewBg = Brush.verticalGradient(0f to Color(0xFFC8D7F6), 0.15f to Color(0xFFC9DCFC), 0.3f to Color(0xFFD0DFFC),
    0.45f to Color(0xFFD9E8FB), 0.6f to Color(0xFFE1F2F9), 0.75f to Color(0xFFDCF4F8), 0.9f to Color(0xFFCBEFFB), 1f to Color(0xFFC4EBFC))
// overviewGlass — iOS 0445 measured: round buttons (228,240,255) over bg (191,206,229) = ~62% white; pill track black ~7%;
// selected segment (209,237,255) light-blue glass with a bright rim; "Private" label (107,124,134). User crops 2026-12-10.
// Shared by pageGlass as well: the overview and browser bars use the same translucent white tint and thin bright rim.
internal val OvButtonFill = Color(0x9EFFFFFF)
internal val OvButtonRim = Color(0x99FFFFFF)
private val OvTrack = Color(0x12000000)
private val OvSelected = Color(0xFFD1EDFF)
private val OvLabel = Color(0xFF6B7C86)
// magnifierGlyph — SF-style outline magnifier (ring + round-capped handle), larger than Material's filled search icon
private val MagnifierGlyph: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("magnifier", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString("M10,3.6 a6.4,6.4 0 1,0 0.01,0 Z").toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 2.0f)
        addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString("M14.9,14.9 L20.2,20.2").toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 2.5f, strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round)
    }.build()
}

fun enterSpace(b: Browser, ui: Ui, s: String, unlockPrivate: (() -> Unit) -> Unit, then: () -> Unit = {}) {
    if (s != SPACE_PRIVATE) { b.space = s; then(); return }
    if (!b.privateIntroSeen) { ui.privateIntro = true; return }
    if (b.lockPrivate && !b.privateUnlocked) unlockPrivate { b.privateUnlocked = true; b.space = SPACE_PRIVATE; then() }
    else { b.space = SPACE_PRIVATE; then() }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun TabOverview(b: Browser, ui: Ui, unlockPrivate: (() -> Unit) -> Unit) {
    var tipSeen by remember { mutableStateOf(b.prefs.getBoolean("overviewTipSeen", false)) }
    var menu by remember { mutableStateOf(false) }
    var arrange by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    var liftedId by remember { mutableStateOf<Long?>(null) }   // card whose long-press menu is open (others dim)
    var closeAllConfirm by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // pageZoom — opening: the page snapshot shrinks from full screen into the current tab's card while the blue background is
    // already there and the rest (cards, title, toolbar) fades in late; closing (tap a card / ✓): the card grows back to full
    // screen, then the overview goes. Mac 60 fps capture run 48229520437: open t≈8130.8→8131.45 (≈0.5-0.6 s), close
    // t≈8148.0→8148.2 (≈0.2 s). fly: 0 = page full screen, 1 = card sitting in its slot.
    val fly = remember { Animatable(0f) }
    var curRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var rootRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val flyScope = rememberCoroutineScope()
    val flyThumb = b.currentTab?.thumb
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withTimeoutOrNull(150) { snapshotFlow { curRect }.first { it != null } }
        // the card overshoots past its slot (≈0.8x its size, frames t≈8131.28 / 1473.65) then settles: overshoot ease, no physics
        fly.animateTo(1f, tween(560, easing = CubicBezierEasing(0.3f, 0.9f, 0.25f, 1.6f)))
    }
    fun closeOverview(then: () -> Unit = {}) {
        flyScope.launch { then(); kotlinx.coroutines.delay(32); fly.animateTo(0f, tween(220, easing = IosEase)); ui.overview = false }
    }
    val chrome = ((fly.value - 0.55f) / 0.45f).coerceIn(0f, 1f)
    SideEffect { ui.overviewBarAlpha = 1f - chrome }   // page bar cross-fades with the overview toolbar (BrowserScreen)
    val flying = fly.isRunning || fly.value < 1f
    // overviewReady — no layer fade any more, so stay see-through (live page shows) until the page snapshot can be drawn
    // in place; a tab with no snapshot (Start Page) shows at once.
    val overviewReady = !flying || flyThumb == null || (curRect != null && rootRect != null)
    val list = b.tabsIn(b.space).filter { query.isBlank() || it.title.contains(query, true) || (it.url ?: "").contains(query, true) }
    var dragId by remember { mutableStateOf<Long?>(null) }                 // card being dragged to a new place
    var dragOff by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var dragLive by remember { mutableStateOf(false) }                     // finger still down (glide after drop does not auto-scroll)
    // overviewHaze — the card grid is the blur source; the glass pill and round buttons blur the cards passing behind them
    // (iOS: content under the bottom pill / top buttons is blurred, never sharp; user crops 2026-12-10)
    val hazeState = rememberHazeState()
    val glassStyle = remember { HazeBlurStyle { blurRadius(18.dp) } }
    val glass = Modifier.hazeBlur(input = HazeInput.Sources(hazeState), style = glassStyle)
    // searchBlurIn — "Fade into blur" (user 2026-12-10, screenshot 1000751308): opening Search Tabs eases the cards into the
    // blur + half contrast instead of switching it on in one frame; typing (matches shown sharp) eases back out.
    val searchBlur by animateFloatAsState(if (searching && query.isBlank()) 1f else 0f, tween(Dur.FADE + 80, easing = IosEase), label = "searchBlur")
    // searchMorph — 0 = round magnifier at the top right, 1 = Search Tabs bar above the keyboard (searchMorphCapsule below)
    val morph = remember { androidx.compose.animation.core.Animatable(if (searching) 1f else 0f) }
    var circleRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }   // magnifier circle, window px
    var pillRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }     // Search Tabs field, window px
    var chromeRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }   // overviewChrome box, window px
    var xRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }        // round X, window px
    val searchDensity = LocalDensity.current
    val imeTarget = WindowInsets.imeAnimationTarget
    val searchInsets = WindowInsets.ime.union(imeTarget).union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)
    var pillInset by remember { mutableIntStateOf(0) }
    var xInset by remember { mutableIntStateOf(0) }
    var capsuleRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var splitRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Purpose/Visual: Search Tabs' glass magnifier grows to the resting field, not the live keyboard position.
    // User: "It should simply grow and go to its final position, not overshoot it and have to go back up."
    // Invocation/Contract: tap/long-press Search Tabs; X reverses from the current rectangles. One shared tween
    // drives position/size/glyphs; a changed endpoint rebases at the last drawn rectangles, using only the remaining
    // eased progress. Close freezes its starting field/X so keyboard dismissal cannot pull them down mid-flight.
    // Wait up to the open duration for a late IME target before flying; zero afterwards supports no-IME keyboards.
    // Verification: compare open/close frame sequences and the real-field handoff; no local Gradle run for this patch.
    // Flash fix: retain cc7bc80's shared geometry/glyph progress. Accelerating size, horizontal travel and glyph tint
    // together finished them before vertical travel, producing a sideways snap and rapid dark-to-grey shrink.
    // Diag uses the existing background uploader; IME wait, endpoint rebase and frozen close stay unchanged.
    // Easing (user 2026-12-10 "add easing"): open uses FastOutSlowInEasing (0.4, 0, 0.2, 1) = Material's standard curve for
    // growing/shrinking surfaces (m1.material.io duration-easing) and MaterialContainerTransform's fallback interpolator.
    // SubEase (0.2, 0.9, 0.3, 1) had 82 % of the move done by 126 ms of 380-420 ms, so the growth read as a jump.
    LaunchedEffect(searching) {
        val cr = circleRect ?: return@LaunchedEffect
        if (!searching && morph.value == 0f) return@LaunchedEffect
        val openMs = 380
        if (searching) {
            // Hold the original circle while focus starts the IME; don't fly towards a provisional bottom field.
            kotlinx.coroutines.withTimeoutOrNull(openMs.toLong()) {
                snapshotFlow { imeTarget.getBottom(searchDensity) }.first { it > 0 }
            }
            snapshotFlow { pillRect != null && xRect != null }.first { it }
        }
        fun fieldTarget(): Pair<androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect> {
            val bottom = searchInsets.getBottom(searchDensity)
            // Convert the last measured bounds to this frame's final inset even before the next layout callback.
            return (pillRect ?: cr).translate(0f, (pillInset - bottom).toFloat()) to
                (xRect ?: cr).translate(0f, (xInset - bottom).toFloat())
        }
        var target = if (searching) fieldTarget() else cr to cr
        var fromPill = if (morph.value >= 0.999f) pillRect ?: cr else capsuleRect ?: cr
        var fromX = if (morph.value >= 0.999f) xRect ?: cr else splitRect ?: cr
        capsuleRect = fromPill; splitRect = fromX
        var segment = morph.value
        val end = if (searching) 1f else 0f
        Diag.log("searchMorph ${if (searching) "open" else "close"} circle=$cr target=$target imeTarget=${imeTarget.getBottom(searchDensity)}px")
        morph.animateTo(end, if (searching) tween(openMs, easing = androidx.compose.animation.core.FastOutSlowInEasing) else tween(300, easing = IosEase)) {
            val next = if (searching) fieldTarget() else target
            if (next != target) {
                fromPill = capsuleRect ?: fromPill; fromX = splitRect ?: fromX
                segment = value
                Diag.log("searchMorph retarget from=$fromPill x=$fromX target=$next imeTarget=${imeTarget.getBottom(searchDensity)}px")
                target = next
            }
            val fraction = if (segment == end) 1f else ((value - segment) / (end - segment)).coerceIn(0f, 1f)
            capsuleRect = androidx.compose.ui.geometry.lerp(fromPill, target.first, fraction)
            splitRect = androidx.compose.ui.geometry.lerp(fromX, target.second, fraction)
        }
        Diag.log("searchMorph end capsule=$capsuleRect x=$splitRect imeTarget=${imeTarget.getBottom(searchDensity)}px")
        if (!searching) Diag.log("searchMorph closeEnd m=${morph.value} capsule=$capsuleRect circle=$circleRect x=$splitRect")
    }
    // the real field takes over only once the capsule sits exactly on it (user video 21:25:14: at 80 % the half-faded field and
    // the still-travelling capsule showed as two pills while the keyboard pushed the field up); the round X fades in at the end
    // searching guard: on close the real bar leaves this frame while morph is still 1 -> the capsule must already be showing
    val barShown = if (searching && morph.value >= 0.999f) 1f else 0f
    // user 2026-12-10 "frame by frame it slowly fades away as the real search field fades in rather than becoming the search
    // field": no fades left. The real X takes over in the same frame as the field; on the way it is its own travelling glass
    // circle (searchMorphX below).
    val xShown = barShown
    // Purpose/Visual: hand the closing top-right magnifier back without a blank frame or two glass layers.
    // Invocation: Search Tabs X closes the field. Contract: composition owns BOTH visibility decisions;
    // the draw-layer alpha must not read a newer morph value before composition removes the overlay.
    // Verification: check (0, 0.001] and zero ownership; compare the closeEnd upload with phone frames.
    val searchCircleShown = !searching && morph.value == 0f
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(initialFirstVisibleItemIndex = (list.indexOf(b.currentTab).coerceAtLeast(0) +
        (if (b.space != b.home && b.space != SPACE_PRIVATE) 1 else 0) + (if (b.space != SPACE_PRIVATE && !tipSeen) 1 else 0)))
    // dragReorder — when the dragged card's centre is over another card, swap them in the list and shift the
    // drag offset by the slot change so the card stays under the finger
    fun dragHit(t: Tab) {
        val info = gridState.layoutInfo.visibleItemsInfo
        val me = info.firstOrNull { it.key == t.id } ?: return
        val cx = me.offset.x + me.size.width / 2f + dragOff.x; val cy = me.offset.y + me.size.height / 2f + dragOff.y
        val over = info.firstOrNull { it.key != t.id && cx >= it.offset.x && cx <= it.offset.x + it.size.width &&
            cy >= it.offset.y && cy <= it.offset.y + it.size.height }
        val ot = over?.let { o -> list.firstOrNull { it.id == o.key } }
        if (over != null && ot != null && ot.pinned == t.pinned) {
            b.moveTab(t, ot)
            dragOff += androidx.compose.ui.geometry.Offset((me.offset.x - over.offset.x).toFloat(), (me.offset.y - over.offset.y).toFloat())
        }
    }
    // dragAutoScroll — while a dragged card is within 48 dp of the grid's top edge or of the toolbar (bottom content
    // padding), scroll the grid every frame; speed grows quadratically to 1500 px/s at the edge (compose-dnd
    // DragAutoScroll defaults). The scrolled amount is added to dragOff so the card stays under the finger.
    val edgePx = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(dragId) {
        val id = dragId ?: return@LaunchedEffect
        var last = androidx.compose.runtime.withFrameMillis { it }
        while (dragId == id && dragLive) {
            val now = androidx.compose.runtime.withFrameMillis { it }
            val dt = (now - last).coerceAtMost(50L); last = now
            val li = gridState.layoutInfo
            val me = li.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val top = me.offset.y + dragOff.y - li.viewportStartOffset
            val bottom = li.viewportEndOffset - li.afterContentPadding - (me.offset.y + me.size.height + dragOff.y)
            val speed = when {
                top < edgePx -> -1500f * ((edgePx - top) / edgePx).coerceIn(0f, 1f).let { it * it }
                bottom < edgePx -> 1500f * ((edgePx - bottom) / edgePx).coerceIn(0f, 1f).let { it * it }
                else -> 0f
            }
            if (speed == 0f) continue
            val used = gridState.scrollBy(speed * dt / 1000f)
            if (used != 0f) { dragOff += androidx.compose.ui.geometry.Offset(0f, used); list.firstOrNull { it.id == id }?.let { dragHit(it) } }
        }
    }
    val single = list.size == 1 && (b.space == b.home || b.space == SPACE_PRIVATE)   // 1-tab Private also big (capture 0714)
    val title = when (b.space) { b.home -> null; SPACE_PRIVATE -> null; else -> b.groupName(b.space) }
    // singleGrow — iOS run 48252101113 t≈449.6: when the second-last tab closes, the last card moves to the big centred slot
    // and grows from its 2-column size (~0.68x) to full in ~0.45 s (tween; animateItem only moves it, it can't resize it).
    val grow = remember { Animatable(1f) }
    var wasSingle by remember { mutableStateOf(single) }
    LaunchedEffect(single) {
        if (single && !wasSingle && query.isBlank()) { grow.snapTo(0.68f); grow.animateTo(1f, tween(450, easing = IosEase)) }
        wasSingle = single
    }
    // Private keeps the same light blue gradient as the normal tab screen (iOS capture 0714, light mode).
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (overviewReady) 1f else 0f }.background(overviewBg)
        .onGloballyPositioned { rootRect = it.boundsInWindow() }) {
      Box(Modifier.fillMaxSize().graphicsLayer { alpha = chrome }.onGloballyPositioned { chromeRect = it.boundsInWindow() }) {   // overviewChrome — everything except the background
        val topInset = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 56.dp
        Box(Modifier.fillMaxSize()) {
            // topRow — floats over the cards (drawn last, below); hidden while searching (iOS capture 0552: only the blurred cards + bottom search pill remain)
            @Composable fun TopRow() = Row(Modifier.statusBarsPadding().fillMaxWidth().height(56.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!searching) Box {
                    CircleButton(Icons.Filled.MoreHoriz, "More", size = 44.dp, fill = OvButtonFill, rim = OvButtonRim, elevation = 0.dp, backdrop = glass) { menu = true }
                    // overviewMoreMenu — iOS captures 0251/0254/0259 + clip 3668: glass panel 250 pt wide at x8 y62 (covers the •••),
                    // 42 pt rows (icon centred 43 pt in, title from 67 pt, 17 pt), 10 pt top inset, 21 pt hairline gap:
                    // [Manage Tab Groups, Select Tabs] | [Rename Tab Group (named group only), Arrange Tabs By >, Copy N Links,
                    // Add Bookmarks for N Tabs]. Arrange Tabs By opens a second panel on top (main menu greys out):
                    // bold "Arrange Tabs By ⌄" header, hairline, "Arrange Tabs By Title" (⇅) / "Arrange Tabs By Website" (globe).
                    AnimatedPopup(menu, { c -> androidx.compose.ui.window.Popup(alignment = Alignment.TopStart, offset = androidx.compose.ui.unit.IntOffset(-with(LocalDensity.current) { 14.dp.roundToPx() }, 0),
                        onDismissRequest = { menu = false; arrange = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
                        val urls = list.mapNotNull { it.url }
                        val arrangeDim = menuDim(arrange)
                        // arrangeRow — y + height of the tapped row, so the submenu header opens exactly on it (user video 12:54)
                        var arrangeRow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                        androidx.compose.animation.SharedTransitionLayout { Box {
                            GlassPanel(Modifier.padding(horizontal = 8.dp).width(250.dp).pop(androidx.compose.ui.graphics.TransformOrigin(0.1f, 0f)), contentAlpha = { arrangeDim }, radius = 34.dp) {
                                Spacer(Modifier.height(10.dp))
                                TabMenuRow("Manage Tab Groups", Icons.AutoMirrored.Outlined.List) { menu = false; ui.manageGroups = true }
                                TabMenuRow("Select Tabs", Icons.Outlined.CheckCircle) { menu = false; selecting = true; selected.clear() }
                                Box(Modifier.fillMaxWidth().height(21.dp), contentAlignment = Alignment.Center) {
                                    androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 27.dp, end = 22.dp), thickness = 0.5.dp, color = Ios.Separator)
                                }
                                if (title != null) TabMenuRow("Rename Tab Group", Icons.Outlined.Edit) {
                                    menu = false; val id = b.space
                                    ui.alert = AlertSpec("Rename Tab Group", null, initial = title) { b.renameGroup(id, it) }
                                }
                                Box(Modifier.onGloballyPositioned { c -> arrangeRow = androidx.compose.ui.geometry.Offset(c.positionInParent().y, c.size.height.toFloat()) }) { SubMenuRow(arrange, "arrange", 34.dp) { TabMenuRow("Arrange Tabs By", Icons.Outlined.SwapVert, trailing = Icons.AutoMirrored.Filled.KeyboardArrowRight) { arrange = true } } }
                                TabMenuRow("Copy ${urls.size} Links", Icons.Outlined.Link) { menu = false; b.copy(urls.joinToString("\n")); ui.toast = "Copied ${urls.size} links" }
                                TabMenuRow("Add Bookmarks for ${urls.size} Tabs", Icons.AutoMirrored.Outlined.MenuBook) {
                                    menu = false; val folder = title ?: "Tabs"; b.addFolder(folder)
                                    list.filter { it.url != null }.forEach { b.addBookmark(it.title, it.url!!, folder) }; ui.toast = "Added ${urls.size} bookmarks to “$folder”"
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            // arrangeSubmenu — second glass panel stacked over the main one, starting over the Rename row
                            SubMenu(arrange, "arrange", top = with(LocalDensity.current) { arrangeRow.x.toDp() }, radius = 34.dp) { p ->
                                TabMenuRow("Arrange Tabs By", Icons.Outlined.SwapVert, trailing = Icons.AutoMirrored.Filled.KeyboardArrowRight, trailingRot = 90f * p, boldFrac = p) { arrange = false }
                                androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 24.dp, end = 22.dp, top = 6.dp, bottom = 6.dp), thickness = 0.5.dp, color = Ios.Separator)
                                TabMenuRow("Arrange Tabs By Title", Icons.Outlined.SwapVert) { b.arrange(true); menu = false; arrange = false }
                                TabMenuRow("Arrange Tabs By Website", Icons.Outlined.Language) { b.arrange(false); menu = false; arrange = false }
                                Spacer(Modifier.height(8.dp))
                            }
                        } }
                    }
                }
                // profilePill — top centre when profiles exist (iOS 1475/1477), not in Private
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { if (!searching && b.profiles.isNotEmpty() && b.space != SPACE_PRIVATE) ProfilePill(b) }
                // searchCircle — round glass magnifier, top right; hidden while its capsule travels to / from the bar
                if (!searching) CircleButton(MagnifierGlyph, "Search Tabs", size = 44.dp,
                    modifier = Modifier.onGloballyPositioned { circleRect = it.boundsInWindow() }.graphicsLayer { alpha = if (searchCircleShown) 1f else 0f }, fill = OvButtonFill, rim = OvButtonRim, elevation = 0.dp, iconScale = 0.66f, tint = Color(0xFF17202C), backdrop = glass, onLongClick = { searching = true }) { searching = true }
            }
            if (b.space == SPACE_PRIVATE && list.isEmpty()) Box(Modifier.fillMaxSize().padding(top = topInset)) { PrivateEmptyBody() }
            // singleCard — one tab in the plain tab list = one big card centred (capture 0529: 268x400pt at x67 on 402pt).
            // A named group with one tab keeps the small 2-column card (clip 3543, group "Second").
            // gridStart — the grid OPENS on the current tab's row (user video 13:05: it opened at the top, so the page snapshot
            // had no card to zoom into and the list then visibly scrolled down to it). Lazy grids clamp at the end.
            else LazyVerticalGrid(GridCells.Fixed(if (single) 1 else 2), Modifier.fillMaxSize().hazeSource(hazeState).padding(horizontal = 10.dp)
                // searchTabsBlur — iOS 1627 vs 1618 fit (sharp card blurred and compared): best Gaussian sigma ~6 pt and the cards at
                // ~half contrast (fit gain 0.47). Android blur radius -> sigma = 0.57735*r + 0.5 (AOSP hwui Blur.cpp, used by
                // RenderEffect.createBlurEffect), so 10 dp ~ sigma 6. Was 24 dp (sigma ~14, user screenshot: cards a white blob).
                .then(if (searchBlur > 0f) Modifier.blur((10f * searchBlur).dp).alpha(1f - 0.5f * searchBlur) else Modifier),
                state = gridState,
                contentPadding = if (single) PaddingValues(start = 51.dp, end = 51.dp, top = topInset + 16.dp, bottom = 110.dp) else PaddingValues(top = topInset, bottom = 110.dp)) {
                // groupTitle — large bold group name above the cards (iOS 0237); scrolls with the cards
                if (title != null) item(key = "groupTitle", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(title, style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 8.dp))
                }
                // quickAccessTipCard — iOS 26 sim 1420: first-run tip above the cards: white rounded card, grey hand-swipe glyph on
                // the left, bold "Quickly Access All Tabs", grey explanation, small round grey ✕ top-right. Shown until closed
                // (pref overviewTipSeen); swiping up on our bar really opens this overview (Layouts.barGestures onOverview).
                if (b.space != SPACE_PRIVATE && !tipSeen) item(key = "quickAccessTip", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(horizontal = 6.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White)
                        .padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 18.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Filled.TouchApp, null, Modifier.padding(top = 2.dp).size(44.dp), tint = Color(0xFF8E8E93))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f).padding(end = 26.dp)) {
                                Text("Quickly Access All Tabs", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold))
                                Spacer(Modifier.height(4.dp))
                                Text("While viewing a web page, you can swipe up from the search field to quickly view all open tabs.",
                                    style = TextStyle(fontSize = 17.sp, color = Color(0xFF8E8E93), lineHeight = 22.sp))
                            }
                        }
                        Box(Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(Color(0x1F787880))
                            .clickable { tipSeen = true; b.prefs.edit().putBoolean("overviewTipSeen", true).apply() },
                            contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, "Close", Modifier.size(15.dp), tint = Color(0xFF8E8E93)) }
                    }
                }
                items(list, key = { it.id }) { t ->
                    TabCard(b, t, current = t === b.currentTab, selected = if (selecting) t.id in selected else null, ui = ui,
                        onThumbBounds = if (t === b.currentTab) ({ r -> curRect = r }) else null,
                        hideForFly = t === b.currentTab && t.thumb != null && flying,
                        onSelectTabs = { selecting = true; selected.add(t.id) },
                        dimmed = liftedId != null && liftedId != t.id,
                        // cardReflow — iOS run 48252101113 t≈439.1: a closed card is gone at once and the rest slide into the
                        // freed slot in ~0.2 s (tween, no physics: animateItem's defaults are bounce specs, so all three are set).
                        // dragged card follows the finger (no slot animation on it); the others keep animateItem so they slide aside
                        modifier = (if (dragId == t.id) Modifier.graphicsLayer { translationX = dragOff.x; translationY = dragOff.y }
                            else Modifier.animateItem(fadeInSpec = tween(220, easing = IosEase), placementSpec = tween(220, easing = IosEase), fadeOutSpec = null))
                            .then(if (single) Modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value } else Modifier)
                            .zIndex(if (dragId == t.id) 2f else if (liftedId == t.id) 1f else 0f),
                        onDragStart = { dragId = t.id; dragLive = true; dragOff = androidx.compose.ui.geometry.Offset.Zero },
                        onDrag = { d -> dragOff += d; dragHit(t) },
                        onDragEnd = {
                            dragLive = false
                            b.save()
                            flyScope.launch {   // dragDrop — glide into the new slot, then hand the card back to the grid
                                val a = Animatable(dragOff, androidx.compose.ui.geometry.Offset.VectorConverter)
                                a.animateTo(androidx.compose.ui.geometry.Offset.Zero, tween(200, easing = IosEase)) { dragOff = value }
                                dragId = null
                            }
                        },
                        onLift = { up -> if (up) liftedId = t.id else if (liftedId == t.id) liftedId = null }) {
                        if (selecting) { if (t.id in selected) selected.remove(t.id) else selected.add(t.id) } else closeOverview { b.select(t) }
                    }
                }
            }
            TopRow()   // drawn after the grid so the cards scroll underneath it
        }
        // searchMorphCapsule — the glass magnifier circle grows and TRAVELS from the top-right corner down into the Search Tabs
        // bar (and back when the bar closes). User 2026-12-10: "I either want the icon to expand and travel to become the
        // search bar or to just expand like the vid" (their video: a tab-bar search circle stretches sideways into the field in
        // ~0.2-0.3 s). Container transform (Material: "a search bar into expanded search"): one capsule, rectangle tweened from
        // the circle to the field's resting rectangle above the IME target, magnifier sliding from the
        // centre to the field's left inset; the X splits off as its own circle. No fades (user 2026-12-10). Phone UNVERIFIED.
        run {
            val m = morph.value; val cr = circleRect; val hr = chromeRect
            if (!searchCircleShown && barShown < 1f && cr != null && hr != null) {
                val pr = pillRect ?: cr
                val capsule = capsuleRect ?: cr; val split = splitRect ?: cr
                fun mix(a: Float, z: Float) = a + (z - a) * m
                val dens = LocalDensity.current
                // searchMorphX — the round X is a second glass circle that splits off the magnifier circle and travels to its own
                // place (Liquid Glass morph: glassEffectID elements "morph smoothly into each other instead of simply appearing or
                // disappearing", createwithswift 2025-07-15). Drawn under the capsule; its X grows in (scale, no fade) once it is
                // out from under the capsule (the haze glass only blurs the cards, so a glyph under it could show through gaps).
                val xs = with(dens) { split.width.toDp() }
                Box(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset((split.left - hr.left).toInt(), (split.top - hr.top).toInt()) }
                    .size(xs).drawWithContent {
                        // Purpose/Visual: the closing X lobe merges into ONE translucent magnifier surface.
                        // Contract: subtract the capsule from the lower lobe on close only; preserve open drawing.
                        // Use the same integer placement and rounded size as layout, so the mask meets its edge.
                        // Verification: at coincident endpoint rectangles no X glass remains under the capsule.
                        if (searching) drawContent() else {
                            val left = (capsule.left - hr.left).toInt() - (split.left - hr.left).toInt()
                            val top = (capsule.top - hr.top).toInt() - (split.top - hr.top).toInt()
                            val w = with(dens) { capsule.width.toDp().roundToPx() }.toFloat()
                            val h = with(dens) { capsule.height.toDp().roundToPx() }.toFloat()
                            val path = androidx.compose.ui.graphics.Path().apply {
                                addRoundRect(androidx.compose.ui.geometry.RoundRect(
                                    androidx.compose.ui.geometry.Rect(left.toFloat(), top.toFloat(), left + w, top + h), h / 2f, h / 2f))
                            }
                            clipPath(path, androidx.compose.ui.graphics.ClipOp.Difference) { this@drawWithContent.drawContent() }
                        }
                    }.clip(CircleShape).then(glass).background(OvButtonFill).border(0.75.dp, OvButtonRim, CircleShape),
                    contentAlignment = Alignment.Center) {
                    val k = IosEaseOut.transform(((m - 0.4f) / 0.6f).coerceIn(0f, 1f))
                    Icon(Icons.Filled.Close, null, tint = Color.Black, modifier = Modifier.size(xs * 0.46f).graphicsLayer { scaleX = k; scaleY = k })
                }
                val w = capsule.width; val h = capsule.height
                // magnifierFlightGlyph — dark central ring becomes the grey left-inset field icon over the whole flight,
                // using cc7bc80's progress rather than accelerated measured width; no early tint/size snap.
                // Close lands at CircleButton's exact 44 dp * 0.66 glyph size; keep the liked open interpolation.
                val circleIcon = if (searching) 29f else 44f * 0.66f
                val iconPx = with(dens) { (circleIcon + (20f - circleIcon) * m).dp.toPx() }
                val iconStart = mix((cr.width - iconPx) / 2f, with(dens) { 14.dp.toPx() })
                Box(Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset((capsule.left - hr.left).toInt(), (capsule.top - hr.top).toInt()) }
                    .size(with(dens) { w.toDp() }, with(dens) { h.toDp() })
                    .clip(CircleShape).then(glass).background(OvButtonFill).border(0.75.dp, OvButtonRim, CircleShape),
                    contentAlignment = Alignment.CenterStart) {
                    // capsuleBecomesField — the capsule IS the field the whole way, nothing fades: ONE magnifier glyph shrinks and
                    // turns from the circle's dark to the field's grey; the field's row ("Search Tabs" / typed words + mic or ⊗) is
                    // laid out at the field's final width from the first frame and the widening capsule uncovers it (its clip),
                    // so at the end the capsule and the real field are pixel-identical and the swap is invisible.
                    Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(with(dens) { pr.width.toDp() }).fillMaxHeight()
                        .padding(start = with(dens) { iconStart.toDp() }, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(MagnifierGlyph, null, tint = androidx.compose.ui.graphics.lerp(Color(0xFF17202C), Ios.Placeholder, m),
                            modifier = Modifier.size(with(dens) { iconPx.toDp() }))
                        Spacer(Modifier.width(8.dp))
                        Text(query.ifEmpty { "Search Tabs" }, Modifier.weight(1f), maxLines = 1, softWrap = false,
                            style = TextStyle(fontSize = 17.sp, color = if (query.isEmpty()) Ios.Placeholder else Color.Black))
                        if (query.isEmpty()) Icon(Icons.Filled.Mic, null, tint = Ios.Placeholder, modifier = Modifier.size(20.dp))
                        else Icon(Icons.Filled.Cancel, null, tint = Ios.Disabled, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        // searchDismissLayer — invisible full-screen layer over the blurred cards while Search Tabs is open and nothing is typed
        // (user 2026-12-14, screenshot 1000753094: "tap out of search bar should close it", "tabs should not be tappable"): a tap
        // anywhere outside the field closes search, same as the X; the blurred cards can't be opened. Once words are typed the
        // matching cards are sharp and tappable again. Drawn before the search bar so the field and X stay on top.
        if (searching && query.isBlank()) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { Diag.log("searchTabs closed by tap outside"); searching = false }
        })
        // searchBar — iOS capture 0552-0577: glass pill "Search Tabs" (magnifier, ⊗ clear when typed) + round glass X, sitting
        // just above the keyboard. Cards stay blurred until something is typed; then only matches show, sharp.
        // X: first tap with text clears the query (keyboard stays), tap with empty field closes search.
        if (searching) {
            val fr = remember { FocusRequester() }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(searchInsets).padding(horizontal = 16.dp, vertical = 10.dp),
                // iOS 1627 dump: field x16..333 h45, X x341..386 45 pt -> 8 pt gap, 16 pt right margin
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // searchPillGlass — "make the search bar more liquid glass" (user 2026-12-10): same glass as the overview's
                // round buttons (haze blur of the cards behind + 62 % white + 0.75 dp bright rim, no drop shadow) instead
                // of the flat 96 % white pill with a shadow.
                Row(Modifier.weight(1f).height(45.dp).onGloballyPositioned { pillRect = it.boundsInWindow(); pillInset = searchInsets.getBottom(searchDensity) }.graphicsLayer { alpha = barShown }.clip(CircleShape).then(glass).background(OvButtonFill).border(0.75.dp, OvButtonRim, CircleShape).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(MagnifierGlyph, null, tint = Ios.Placeholder, modifier = Modifier.size(20.dp))   // same glyph the capsule carries in
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("Search Tabs", style = TextStyle(fontSize = 17.sp, color = Ios.Placeholder))
                        BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
                            modifier = Modifier.fillMaxWidth().focusRequester(fr))
                    }
                    if (query.isNotEmpty()) Icon(Icons.Filled.Cancel, "Clear", tint = Ios.Disabled,
                        modifier = Modifier.size(20.dp).clip(CircleShape).clickable { query = "" })
                    // searchTabsMic — small grey microphone at the right end of the EMPTY field (iOS 1627 'Dictate'); the spoken
                    // words fill the field (Browser.voiceInto), they don't open a page. Typing swaps it for the ⊗ clear (1630).
                    else Icon(Icons.Filled.Mic, "Dictate", tint = Ios.Placeholder,
                        modifier = Modifier.size(20.dp).clip(CircleShape).clickable { b.voiceInto = { query = it }; b.onVoiceSearch?.invoke() })
                }
                CircleButton(Icons.Filled.Close, "Close search", Modifier.onGloballyPositioned { xRect = it.boundsInWindow(); xInset = searchInsets.getBottom(searchDensity) }.graphicsLayer { alpha = xShown }, size = 45.dp, fill = OvButtonFill, rim = OvButtonRim, elevation = 0.dp, backdrop = glass) { if (query.isNotEmpty()) query = "" else searching = false }
            }
            LaunchedEffect(Unit) { fr.requestFocus() }
        } else {
        // overviewBars — the normal bar and the Select Tabs bar cross-fade + slide (user 2026-12-09: Select Tabs switched instantly)
        val barIn = androidx.compose.animation.fadeIn(tween(Dur.FADE, easing = IosEase)) + androidx.compose.animation.slideInVertically(tween(Dur.FADE + 80, easing = IosEase)) { it / 3 }
        val barOut = androidx.compose.animation.fadeOut(tween(Dur.FADE, easing = IosEase)) + androidx.compose.animation.slideOutVertically(tween(Dur.FADE, easing = IosEase)) { it / 3 }
        // selectBar — Select Tabs mode: "Done" + red "Close N Tabs"
        androidx.compose.animation.AnimatedVisibility(selecting, Modifier.align(Alignment.BottomCenter), enter = barIn, exit = barOut) { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BluePill("Done", Modifier.weight(1f), color = Ios.Glass, textColor = Color.Black) { selecting = false; selected.clear() }
            BluePill(if (selected.isEmpty()) "Close Tabs" else "Close ${selected.size} Tab${if (selected.size == 1) "" else "s"}", Modifier.weight(1f), color = Ios.Red) {
                b.tabs.filter { it.id in selected }.forEach { b.closeTab(it) }; selected.clear(); selecting = false
            }
        } }
        // overviewBottomBar — [+] [segmented space pill] [blue ✓]; 38 pt in from each edge (iOS 1618: bar x38..364 on 402 pt,
        // + 48 pt at x38, Done 48 pt at x316; user 2026-12-10 iOS-vs-ours crops)
        androidx.compose.animation.AnimatedVisibility(!selecting, Modifier.align(Alignment.BottomCenter), enter = barIn, exit = barOut) { Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 38.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // plusButton — round glass +. Long-press (iOS capture 0578-0580): glass menu, grey header "Recently Closed Tabs",
            // rows = favicon + title; tapping a row reopens that page in a new tab. No menu when nothing was closed / in Private.
            var recentMenu by remember { mutableStateOf(false) }
            Box {
                CircleButton(Icons.Filled.Add, "New Tab", fill = OvButtonFill, rim = OvButtonRim, elevation = 0.dp, backdrop = glass,
                    onLongClick = { if (b.space != SPACE_PRIVATE && b.recentlyClosed.isNotEmpty()) recentMenu = true }) {
                    b.newTab(b.space, null); ui.overview = false
                }
                // recentlyClosedMenu (captures 0578-0580): 250 pt glass panel covering the + (x29.7, bottom = bar bottom),
                // grey "Recently Closed Tabs" header 28 pt in, then 42 pt rows: favicon + one-line title.
                AnimatedPopup(recentMenu, { c -> androidx.compose.ui.window.Popup(alignment = Alignment.BottomStart,
                    offset = androidx.compose.ui.unit.IntOffset(-with(LocalDensity.current) { 8.dp.roundToPx() }, 0),
                    onDismissRequest = { recentMenu = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
                    GlassPanel(Modifier.width(250.dp).heightIn(max = 460.dp).pop(androidx.compose.ui.graphics.TransformOrigin(0.15f, 1f)), radius = 34.dp) {
                        Text("Recently Closed Tabs", style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ios.Secondary),
                            modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 8.dp))
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            b.recentlyClosed.take(10).forEach { r ->
                                Row(Modifier.fillMaxWidth().height(42.dp).clickable {
                                    recentMenu = false; b.recentlyClosed.remove(r); b.newTab(b.space, r.url); ui.overview = false
                                }.padding(start = 20.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LetterIcon(r.url, 26.dp, 6.dp); Spacer(Modifier.width(14.dp))
                                    Text(r.title, style = TextStyle(fontSize = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
            // spacePill — iOS 0445 + user crops: grey translucent track (no white glass, no shadow); selected segment = light-blue
            // glass capsule with a bright rim; both labels semibold 17, unselected slate grey
            // spacePillHug — only as wide as its names and centred between + and ✓ (user 2026-12-10 "smaller when no tab group,
            // there's empty space"; iOS 1618: pill 163.7 pt = 4 + (12+label+12) + 8 + (12+label+12) + 4, centred in the bar).
            // Once tab groups no longer fit it takes the whole gap and scrolls (iOS ScrollingCapsuleCollectionView).
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Row(Modifier.height(48.dp).clip(CircleShape).then(glass).background(OvTrack).horizontalScroll(rememberScrollState()).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(SPACE_PRIVATE, b.home) + b.groups.map { it.id }).forEach { s ->
                    val sel = s == b.space
                    Box(Modifier.fillMaxHeight().clip(CircleShape).background(if (sel) OvSelected else Color.Transparent)
                        .border(if (sel) 1.dp else 0.dp, if (sel) Color(0xCCFFFFFF) else Color.Transparent, CircleShape)
                        .clickable { enterSpace(b, ui, s, unlockPrivate) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text(b.spaceName(s), style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Color.Black else OvLabel))
                    }
                }
            }
            }
            // doneCheck — blue round ✓. Long-press (iOS capture 0452-0460): one-row glass menu with red ✕ "Close All N Tabs",
            // then a confirm "Are you sure you want to close all open tabs?" -> all tabs in this group closed, fresh Start Page.
            // The confirm is a glass popover over the ✓ with only the red button; tapping outside cancels (capture 0455-0457).
            var closeAllMenu by remember { mutableStateOf(false) }
            val count = b.tabsIn(b.space).size
            Box {
                CircleButton(Icons.Filled.Check, "Done", fill = Ios.Blue, tint = Color.White,
                    onLongClick = { if (count > 0) closeAllMenu = true }) {
                    if (b.currentTab == null) { b.newTab(b.space, null); ui.overview = false } else closeOverview()
                }
                // closeAllMenu (captures 0452-0454): one-row 250 pt glass panel covering the ✓ (x122.7..372.7, bottom = bar
                // bottom), red × "Close All N Tabs".
                AnimatedPopup(closeAllMenu, { c -> androidx.compose.ui.window.Popup(alignment = Alignment.BottomEnd,
                    offset = androidx.compose.ui.unit.IntOffset(with(LocalDensity.current) { 9.dp.roundToPx() }, 0),
                    onDismissRequest = { closeAllMenu = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
                    GlassPanel(Modifier.width(250.dp).pop(androidx.compose.ui.graphics.TransformOrigin(0.9f, 1f)), radius = 34.dp) {
                        Spacer(Modifier.height(10.dp))
                        TabMenuRow("Close All $count Tab${if (count == 1) "" else "s"}", Icons.Filled.Close, color = Ios.Red) { closeAllMenu = false; closeAllConfirm = true }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        } }
        }
        // closeAllPopover — "Are you sure you want to close all open tabs?" + red "Close All N Tabs", anchored bottom-right
        if (closeAllConfirm) {
            val n = b.tabsIn(b.space).size
            Scrim(Color.Transparent) { closeAllConfirm = false }
            GlassPanel(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 84.dp).width(270.dp).alertPop(), radius = 26.dp) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Are you sure you want to close all open tabs?", style = TextStyle(fontSize = 15.sp, textAlign = TextAlign.Center, color = Ios.Secondary))
                    Spacer(Modifier.height(12.dp))
                    BluePill("Close All $n Tab${if (n == 1) "" else "s"}", Modifier.fillMaxWidth(), color = Ios.Red) {
                        closeAllConfirm = false; b.tabsIn(b.space).toList().forEach { b.closeTab(it) }
                        // iOS capture 0458-0459: confirming lands straight on the fresh Start Page (overview gone, Recently
                        // Closed Tabs lists what was just closed)
                        if (b.space != SPACE_PRIVATE) ui.overview = false
                    }
                }
            }
        }
      }
        // flyingPage — the current page's snapshot travelling between full screen and its card's thumbnail slot (pageZoom)
        val cr = curRect; val rr = rootRect
        if (flying && flyThumb != null && cr != null && rr != null) {
            val f = fly.value
            fun mix(a: Float, z: Float) = a + (z - a) * f
            // f = 0 end = the live page's own rectangle (ui.pageRect), not the whole screen, so the snapshot covers the page
            // exactly with no scale/shift jump at hand-over; falls back to the full overview box if it was never measured
            val pr = ui.pageRect ?: rr
            val x = mix(pr.left - rr.left, cr.left - rr.left); val y = mix(pr.top - rr.top, cr.top - rr.top)
            val w = mix(pr.width, cr.width); val h = mix(pr.height, cr.height)
            val dens = LocalDensity.current
            // flyCorner — iOS gives the page the SCREEN's corner radius while it travels (NOTES 5055 f31-32), so the corners
            // go from the phone's real display radius (RoundedCorner, API 31+; 0 if the screen is square) down to the card's 22dp.
            val view = androidx.compose.ui.platform.LocalView.current
            val screenR = remember(view) {
                if (android.os.Build.VERSION.SDK_INT >= 31) (view.rootWindowInsets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0)
                    .let { with(dens) { it.toDp().value } } else 0f
            }
            val corner = screenR + (22f - screenR) * f.coerceIn(0f, 1f)
            Image(flyThumb, null, Modifier.absoluteOffset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) }
                .size(with(dens) { w.toDp() }, with(dens) { h.toDp() }).clip(RoundedCornerShape(corner.dp)),
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        }
    }
}

/** tabCard — white rounded card: page thumbnail (or Start Page placeholder), close (x) top-right, favicon + title caption below. */
@Composable
private fun TabCard(b: Browser, t: Tab, current: Boolean, selected: Boolean? = null, ui: Ui? = null, onSelectTabs: () -> Unit = {},
                    dimmed: Boolean = false, modifier: Modifier = Modifier, onLift: (Boolean) -> Unit = {},
                    onThumbBounds: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null, hideForFly: Boolean = false,
                    onDragStart: () -> Unit = {}, onDrag: (androidx.compose.ui.geometry.Offset) -> Unit = {}, onDragEnd: () -> Unit = {},
                    onOpen: () -> Unit) {
    // cardMenu — long-press a card (iOS capture 0581-0587): glass menu Copy Link / Pin Tab / Duplicate Tab / Select Tabs /
    // Move Tab > (stacked submenu: groups with ✓ on the current one + New Tab Group) / red Close Tab.
    // cardLift — while its menu is open the card grows a little and loses its X; every other card dims (capture 0581-0585).
    var menu by remember { mutableStateOf(false) }
    var moveMenu by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    // swipeToClose — drag a card left (iOS capture 0449-0451): it follows the finger and fades; let go past ~35% of its
    // width and it slides off and the tab closes (other cards reflow), otherwise it slides back. Off in Select Tabs mode.
    val swipeX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val ease = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
    val lifted = menu || moveMenu
    // closeCard — close this card; closing the LAST tab of a named group deletes the group (Browser.closeTab), overview stays
    val closeCard: () -> Unit = { if (b.closeTab(t)) ui?.overview = false }
    LaunchedEffect(lifted) { onLift(lifted) }
    DisposableEffect(Unit) { onDispose { onLift(false) } }   // card closed from its own menu -> un-dim the rest
    val liftScale by animateFloatAsState(if (lifted) 1.06f else 1f, tween(220, easing = ease), label = "lift")
    val dimAlpha by animateFloatAsState(if (dimmed) 0.35f else 1f, tween(220, easing = ease), label = "dim")
    Column(modifier
        .graphicsLayer {
            translationX = swipeX.value; scaleX = liftScale; scaleY = liftScale
            alpha = dimAlpha * (1f - (-swipeX.value / (size.width * 1.5f)).coerceIn(0f, 0.8f))
        }
        .pointerInput(t.id, selected) {
            if (selected == null) detectHorizontalDragGestures(
                onDragEnd = {
                    scope.launch {
                        if (swipeX.value < -size.width * 0.35f) { swipeX.animateTo(-size.width * 1.3f, tween(200, easing = ease)); closeCard() }
                        else swipeX.animateTo(0f, tween(220, easing = ease))
                    }
                },
                onDragCancel = { scope.launch { swipeX.animateTo(0f, tween(220, easing = ease)) } }
            ) { change, dx -> change.consume(); scope.launch { swipeX.snapTo((swipeX.value + dx).coerceAtMost(0f)) } }
        }
        .padding(6.dp)) {
        Box(Modifier.graphicsLayer { alpha = if (hideForFly) 0f else 1f }.onGloballyPositioned { c -> onThumbBounds?.invoke(c.boundsInWindow()) }
            .fillMaxWidth().aspectRatio(0.72f).shadow(if (current) 10.dp else 4.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp)).background(Color.White)
            // cardGesture — tap opens; hold lifts the card + opens its menu (as before); moving after the hold closes the menu
            // and DRAGS the card to a new place (user 2026-12-09 "long press ... drag and reposition", iOS does the same).
            // A move before the hold is left unconsumed so the sideways swipe-to-close and the grid's scroll still work.
            .pointerInput(t.id, selected == null && ui != null) {
                val canLift = selected == null && ui != null
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = viewConfiguration.touchSlop
                    var moved = false
                    val up = withTimeoutOrNull(if (canLift) viewConfiguration.longPressTimeoutMillis else Long.MAX_VALUE) {
                        var r: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (c.changedToUp()) { r = c; break }
                            if (c.isConsumed || (c.position - down.position).getDistance() > slop) { moved = true; break }
                        }
                        r
                    }
                    if (up != null) { if (!up.isConsumed) { up.consume(); onOpen() }; return@awaitEachGesture }
                    if (moved || !canLift) return@awaitEachGesture
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    menu = true
                    var dragging = false
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (c.changedToUp()) { c.consume(); break }
                        if (!dragging && (c.position - down.position).getDistance() > slop) {
                            dragging = true; menu = false; moveMenu = false; onDragStart()
                        }
                        if (dragging) onDrag(c.positionChange())
                        c.consume()
                    }
                    if (dragging) onDragEnd()
                }
            }) {
            // cardMenu (iOS captures 0583/0586): 250 pt glass panel centred under the lifted card, just below its caption,
            // 42 pt rows (no separators): Copy Link, Pin Tab, Duplicate Tab, Select Tabs, Move Tab >, red Close Tab.
            // Move Tab > stacks a second panel over the lower rows (header "Move Tab ⌄", ✓ current group, New Tab Group);
            // the first panel greys out behind it.
            AnimatedPopup(ui != null && (menu || moveMenu), { c -> androidx.compose.ui.window.Popup(popupPositionProvider = CardMenuPosition(with(LocalDensity.current) { 34.dp.roundToPx() }),
                onDismissRequest = { menu = false; moveMenu = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
                if (ui == null) return@AnimatedPopup   // keeps the smart cast the old `if (ui != null && …)` gave
                val moveDim = menuDim(moveMenu)
                var moveRow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }   // tapped row y + height
                androidx.compose.animation.SharedTransitionLayout { Box {
                    GlassPanel(Modifier.padding(horizontal = 8.dp).width(250.dp).alertPop(), contentAlpha = { moveDim }, radius = 34.dp) {
                        Spacer(Modifier.height(10.dp))
                        if (t.url != null) TabMenuRow("Copy Link", Icons.Outlined.Link) { menu = false; b.copy(t.pageUrl!!); ui.toast = "Link copied" }
                        TabMenuRow(if (t.pinned) "Unpin Tab" else "Pin Tab", Icons.Outlined.PushPin) { menu = false; t.pinned = !t.pinned; b.save() }
                        TabMenuRow("Duplicate Tab", Icons.Outlined.LibraryAdd) { menu = false; b.newTab(t.groupId, t.url); ui.overview = false }
                        TabMenuRow("Select Tabs", Icons.Outlined.CheckCircle) { menu = false; onSelectTabs() }
                        if (!t.private) Box(Modifier.onGloballyPositioned { c -> moveRow = androidx.compose.ui.geometry.Offset(c.positionInParent().y, c.size.height.toFloat()) }) { SubMenuRow(moveMenu, "move", 34.dp) { TabMenuRow("Move Tab", Icons.AutoMirrored.Outlined.ArrowForward, trailing = Icons.AutoMirrored.Filled.KeyboardArrowRight) { moveMenu = true } } }
                        TabMenuRow("Close Tab", Icons.Filled.Close, color = Ios.Red) { menu = false; closeCard() }
                        Spacer(Modifier.height(10.dp))
                    }
                    SubMenu(moveMenu, "move", top = with(LocalDensity.current) { moveRow.x.toDp() }, radius = 34.dp) { p ->
                        TabMenuRow("Move Tab", Icons.AutoMirrored.Outlined.ArrowForward, trailing = Icons.AutoMirrored.Filled.KeyboardArrowRight, trailingRot = 90f * p, boldFrac = p) { moveMenu = false }
                        androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 24.dp, end = 22.dp, top = 6.dp, bottom = 6.dp), thickness = 0.5.dp, color = Ios.Separator)
                        (listOf(b.home) + b.groups.map { it.id }).forEach { s ->
                            TabMenuRow((if (t.groupId == s) "✓  " else "") + b.spaceName(s), if (s == b.home) Icons.Outlined.PhoneAndroid else Icons.Outlined.FilterNone) {
                                moveMenu = false; menu = false; t.groupId = s; b.save()
                            }
                        }
                        TabMenuRow("New Tab Group", Icons.Outlined.LibraryAdd) {
                            moveMenu = false; menu = false
                            ui.alert = AlertSpec("New Tab Group", "This will create a new Tab Group from “${t.host}”.", ok = "Save") { name ->
                                t.groupId = b.createGroup(name).id; b.save()
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                } }
            }
            val th = t.thumb
            when {
                th != null -> Image(th, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                t.url == null -> Column(Modifier.fillMaxSize().background(Ios.PageBg).padding(12.dp)) {
                    Text("Start Page", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)); Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFF2B58A), Color(0xFF8FB0EE), Color(0xFFE59BA6)))))
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LetterIcon(t.url ?: "", 44.dp, 10.dp) }
            }
            if (!lifted) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Color(0x33000000)).clickable { closeCard() },
                contentAlignment = Alignment.Center) { Icon(Icons.Filled.Close, "Close Tab", Modifier.size(15.dp), tint = Color.White) }
            // selectCheck — Select Tabs mode: blue filled check circle (selected) or empty ring, top-left
            if (selected != null) Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(26.dp).clip(CircleShape)
                .background(if (selected) Ios.Blue else Color(0x55FFFFFF)), contentAlignment = Alignment.Center) {
                if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = Color.White)
            }
            if (t.pinned) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.align(Alignment.TopStart).padding(10.dp).size(16.dp), tint = Ios.Secondary)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (t.url != null) LetterIcon(t.url!!, 14.dp, 3.dp) else Icon(Icons.Outlined.StarBorder, null, Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(if (t.url == null) "Start Page" else t.title.ifBlank { t.host }, style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** manageGroupsSheet — bottom glass "Tab Groups" sheet (see file header). */
@Composable
fun ManageGroupsSheet(b: Browser, ui: Ui, unlockPrivate: (() -> Unit) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    Scrim(Color(0x33000000)) { ui.manageGroups = false }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // Tab Groups sheet rise ≈0.33 s, no overshoot (run 48164766585 screen.mov t≈3985.5-3985.9)
        GlassPanel(Modifier.sheet(330).fillMaxWidth().padding(8.dp).navigationBarsPadding(), radius = 34.dp) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                if (edit) CircleButton(Icons.Filled.Check, "Done Editing", size = 40.dp) { edit = false }
                else Text("Edit", style = TextStyle(fontSize = 17.sp), modifier = Modifier.align(Alignment.CenterStart).clickable { edit = true }.padding(8.dp))
                Text("Tab Groups", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
                CircleButton(Icons.Filled.Check, "Done", size = 40.dp, fill = Ios.Blue, tint = Color.White, modifier = Modifier.align(Alignment.CenterEnd)) { ui.manageGroups = false }
            }
            Column(Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x0D000000))) {
                GroupRow(b.spaceName(b.home), Icons.Outlined.PhoneAndroid, b.space == b.home, null) {
                    if (!edit) { enterSpace(b, ui, b.home, unlockPrivate); ui.manageGroups = false }
                }
                b.groups.toList().forEach { g ->
                    GroupRow(g.name, Icons.Outlined.FilterNone, b.space == g.id, if (edit) g else null, b, ui) {
                        if (!edit) { enterSpace(b, ui, g.id, unlockPrivate); ui.manageGroups = false }
                    }
                }
                GroupRow("Private", Icons.Outlined.FrontHand, b.space == SPACE_PRIVATE, null) {
                    if (!edit) { ui.manageGroups = false; enterSpace(b, ui, SPACE_PRIVATE, unlockPrivate) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x0D000000))) {
                Column {
                MenuRow("New Empty Tab Group", Icons.Filled.Add, color = Ios.Blue) {
                    ui.alert = AlertSpec("New Tab Group", null) { name -> val g = b.createGroup(name); b.newTab(g.id, null); ui.manageGroups = false; ui.overview = false }
                }
                // newGroupWithTabs — capture 0505-0516: "New Tab Group with 1 Tab" -> alert "This will create a new Tab Group from
                // “open.spotify.com”." -> the open tabs move into the new group, which becomes the current one. Message for 2+ tabs
                // was not captured, so none is shown then.
                val open = if (b.space == SPACE_PRIVATE) emptyList() else b.tabsIn(b.space)
                if (open.isNotEmpty()) {
                    MenuDivider()
                    MenuRow("New Tab Group with ${open.size} Tab${if (open.size == 1) "" else "s"}", Icons.Outlined.LibraryAdd, color = Ios.Blue) {
                        val msg = open.singleOrNull()?.takeIf { it.url != null }?.let { "This will create a new Tab Group from “${it.host}”." }
                        ui.alert = AlertSpec("New Tab Group", msg, ok = "Save") { name ->
                            val g = b.createGroup(name); open.forEach { it.groupId = g.id }; b.save()
                            ui.manageGroups = false; enterSpace(b, ui, g.id, unlockPrivate)
                        }
                    }
                }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GroupRow(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, checked: Boolean, editGroup: Group?, b: Browser? = null, ui: Ui? = null, onClick: () -> Unit) {
    var more by remember { mutableStateOf(false) }
    MenuRow(name, icon, trailing = {
        if (editGroup != null && b != null && ui != null) Box {
            Icon(Icons.Outlined.MoreHoriz, "More", Modifier.size(26.dp).clip(CircleShape).clickable { more = true }, tint = Ios.Blue)
            // groupMoreMenu (iOS capture 0273): 250 pt glass panel, right edge on the •••, centred on it vertically:
            // [Copy Links] | [Rename, red Delete]
            AnimatedPopup(more, { c -> androidx.compose.ui.window.Popup(popupPositionProvider = GroupMenuPosition, onDismissRequest = { more = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
              GlassPanel(Modifier.width(250.dp).alertPop(), radius = 34.dp) {
                Spacer(Modifier.height(10.dp))
                TabMenuRow("Copy Links", Icons.Outlined.Link) {
                    more = false; b.copy(b.tabsIn(editGroup.id).mapNotNull { it.url }.joinToString("\n")); ui.toast = "Links copied"
                }
                Box(Modifier.fillMaxWidth().height(21.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 27.dp, end = 22.dp), thickness = 0.5.dp, color = Ios.Separator)
                }
                TabMenuRow("Rename", Icons.Outlined.Edit) {
                    more = false; ui.alert = AlertSpec("Rename Tab Group", null, initial = editGroup.name) { b.renameGroup(editGroup.id, it) }
                }
                TabMenuRow("Delete", Icons.Outlined.Delete, color = Ios.Red) {
                    more = false
                    // iOS (capture 0539-0546): a group holding only an empty Start Page tab is deleted at once; a group with real
                    // pages asks first. Wording for exactly 1 tab / 3+ tabs not captured yet — "one other tab" is the verified case.
                    val real = b.tabsIn(editGroup.id).filter { it.url != null }
                    if (real.isEmpty()) b.deleteGroup(editGroup.id)
                    else {
                        val first = "“${real.first().host}”"
                        val others = real.size - 1
                        val what = when (others) { 0 -> "$first will"; 1 -> "$first and one other tab will"; else -> "$first and $others other tabs will" }
                        ui.confirm = ConfirmSpec("Are you sure you want to permanently delete “${editGroup.name}”?",
                            "$what be closed immediately when you delete this Tab Group.", "Delete", destructive = true) { b.deleteGroup(editGroup.id) }
                    }
                }
                Spacer(Modifier.height(10.dp))
              }
            }
        } else if (checked) Icon(Icons.Filled.Check, null, tint = Ios.Blue)
    }, onClick = onClick)
}

/** lockedPrivateSheet — full dark sheet: hand + Face ID glyph, 3 paragraphs, blue "Turn On Locked Private Browsing", outlined "Not Now". */
@Composable
fun PrivateIntroSheet(b: Browser, ui: Ui, unlockPrivate: (() -> Unit) -> Unit) {
    fun finish(lock: Boolean) {
        b.privateIntroSeen = true; b.lockPrivate = lock; b.privateUnlocked = true; b.save(); ui.privateIntro = false
        b.space = SPACE_PRIVATE
    }
    Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.sheet().fillMaxWidth().statusBarsPadding().padding(top = 40.dp).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
            .background(Color(0xFF1C1C1E)).navigationBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // 2026-12-10 (CI uitest b4c6caf: on a 320x640 screen the longer text pushed "Not Now" below the edge and the
            // sheet blocked every later tap): text scrolls in weight(1f, fill = false), buttons stay pinned below it
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.FrontHand, null, Modifier.size(64.dp), tint = Color.White)
            Spacer(Modifier.height(18.dp))
            Text("Locked Private Browsing", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White))
            Spacer(Modifier.height(12.dp))
            listOf(
                "Private Browsing will lock when you leave Safari, leave Private Browsing, or lock your phone.",
                "You can unlock Private Browsing with your fingerprint, face or screen lock.",
                "You can change this later in Settings."
            ).forEach { Text(it, style = TextStyle(fontSize = 15.sp, color = Color(0xFFD1D1D6), textAlign = TextAlign.Center), modifier = Modifier.padding(bottom = 10.dp)) }
            }
            Spacer(Modifier.height(24.dp))
            BluePill("Turn On Locked Private Browsing", Modifier.fillMaxWidth()) { finish(true) }
            Spacer(Modifier.height(10.dp))
            BluePill("Not Now", Modifier.fillMaxWidth(), color = Color(0xFF2C2C2E)) { finish(false) }
        }
    }
}

/** strongestAskSheet — first-start question (user 2026-12-10: Strongest "off by default ... an iOS style notice like some of
 *  the other ones from the first start, asking the user if they want to turn it on"; then "the tooltip should have the
 *  toggle" + "tell you exactly where in settings to change it"). Layout: PrivateIntroSheet's icon / title / paragraphs, then
 *  the exact Settings path, then a blue "Enable Protection" pill and a grey "Not Now" pill (user: the first two-button
 *  version was right; the buttons say what they save). White in normal browsing, dark in Private Browsing.
 *  Invocation: BrowserScreen Overlay(ui.strongestAsk), once (pref strongestAsked); Back = leave it off (Ui.closeTop).
 *  Diag: "strongestAsk shown" / "strongestAsk answer on=". Phone UNVERIFIED (CI emulator screenshot only). */
@Composable
fun StrongestAskSheet(b: Browser, alreadyOn: Boolean, answer: (Boolean) -> Unit) {
    val dark = b.space == SPACE_PRIVATE
    LaunchedEffect(Unit) { Diag.log("strongestAsk shown alreadyOn=$alreadyOn") }
    val body = TextStyle(fontSize = 15.sp, color = if (dark) Color(0xFFD1D1D6) else Color(0xFF3C3C43), textAlign = TextAlign.Center)
    Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.sheet().fillMaxWidth().statusBarsPadding().padding(top = 40.dp).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp))
            .background(if (dark) Color(0xFF1C1C1E) else Color.White).navigationBarsPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // 2026-12-10 (CI uitest b4c6caf: on a 320x640 screen the longer text pushed "Not Now" below the edge and the
            // sheet blocked every later tap): text scrolls in weight(1f, fill = false), buttons stay pinned below it
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Shield, null, Modifier.size(64.dp), tint = if (dark) Color.White else Ios.Blue)
            Spacer(Modifier.height(18.dp))
            Text("Strongest Fingerprint Protection", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (dark) Color.White else Color.Black, textAlign = TextAlign.Center))
            Spacer(Modifier.height(12.dp))
            listOf(
                "Safari26 already hides many details that websites use to recognise your phone.",
                "Strongest Protection hides more by turning on more of the browser engine's fingerprinting protections for all browsing. It also turns off video calls, camera and microphone on websites. Some websites may look or work differently, such as photo editors and 3D sites."
            ).forEach { Text(it, style = body, modifier = Modifier.padding(bottom = 10.dp)) }
            Spacer(Modifier.height(12.dp))
            Text("You can change this later in Settings > Advanced > Advanced Tracking and Fingerprinting Protection > Strongest Protection.",
                style = body.copy(fontSize = 13.sp), modifier = Modifier.padding(bottom = 10.dp))
            }
            Spacer(Modifier.height(16.dp))
            // user 2026-12-10: two buttons like the first version - "Enable Protection" turns it on, "Not Now" leaves it off
            // alreadyOn (2026-12-10): asked once even when Strongest is already on, so the buttons name what they keep
            BluePill(if (alreadyOn) "Keep Protection On" else "Enable Protection", Modifier.fillMaxWidth()) { answer(true) }
            Spacer(Modifier.height(10.dp))
            BluePill(if (alreadyOn) "Turn Off" else "Not Now", Modifier.fillMaxWidth(), color = if (dark) Color(0xFF2C2C2E) else Ios.Fill, textColor = if (dark) Color.White else Color.Black) { answer(false) }
        }
    }
}

/** privateEmpty — grey raised hand + "Private Browsing" explainer (Private space with no tabs). */
@Composable fun PrivateEmpty(b: Browser, ui: Ui) { Box(Modifier.fillMaxSize().background(Color(0xFF1C1C1E))) { PrivateEmptyBody() } }

@Composable
private fun PrivateEmptyBody() {
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.FrontHand, null, Modifier.size(56.dp), tint = Color(0xFF8E8E93))
        Spacer(Modifier.height(12.dp))
        Text("Private Browsing", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8E8E93)))
        Spacer(Modifier.height(6.dp))
        Text("Private Browsing adds additional privacy protections for all your private tabs. After you close a tab, Safari won’t remember the pages you visited, your search history, or your AutoFill information.",
            style = TextStyle(fontSize = 14.sp, color = Color(0xFF8E8E93), textAlign = TextAlign.Center))
    }
}

/** tabMenuRow — one row of the tab-overview ••• menu (iOS: icon centred 43 pt in, title from 67 pt, 17 pt, ≥42 pt tall, wraps). */
@Composable
private fun TabMenuRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, trailing: androidx.compose.ui.graphics.vector.ImageVector? = null,
                       bold: Boolean = false, color: Color = Color.Black, trailingRot: Float = 0f, boldFrac: Float = -1f, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).iosPressRow(onClick = onClick).padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = color); Spacer(Modifier.width(21.dp))
        Text(title, style = TextStyle(fontSize = 17.sp, color = color, fontWeight = if (boldFrac >= 0f) FontWeight((400 + 200 * boldFrac).toInt().coerceIn(400, 600))   // submenu header: weight follows the open/close (no bold->regular pop at the end of closing)
            else if (bold) FontWeight.SemiBold else FontWeight.Normal), modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        if (trailing != null) Icon(trailing, null, Modifier.size(20.dp).graphicsLayer { rotationZ = trailingRot })
    }
}

/** cardMenuPosition — puts the card menu centred under its card (below the caption, [gapPx]), kept 8 px inside the window;
 *  flips above the card when there is no room below. */
private class CardMenuPosition(private val gapPx: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                                   layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8))
        val below = anchorBounds.bottom + gapPx
        val y = if (below + popupContentSize.height <= windowSize.height) below else (anchorBounds.top - popupContentSize.height - 8).coerceAtLeast(8)
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

/** groupMenuPosition — Tab Groups ••• menu: right edge on the button's right edge, vertically centred on it, kept on screen. */
private object GroupMenuPosition : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                                   layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(8, (windowSize.width - popupContentSize.width - 8).coerceAtLeast(8))
        val y = (anchorBounds.center.y - popupContentSize.height / 2).coerceIn(8, (windowSize.height - popupContentSize.height - 8).coerceAtLeast(8))
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}
