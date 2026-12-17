package com.ivanchanping.safari26

import kotlin.math.roundToInt
import android.content.Context
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import kotlin.concurrent.thread
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.outlined.Extension

/**
 * Menus.kt — Safari's menus, rebuilt from the iOS 26.5 capture (NOTES.md shots 0099-0214, 0369-0374):
 *  - PageMenu: small glass sheet from the address-bar page button: [Reader card when in Reader] · row [find | A A | •••] ·
 *    blue "Show Reader"/"Hide Reader".
 *  - PageMenuSheet: full "Page Menu" sheet (••• in the page menu): Page Actions, Tab Actions, Website Settings for <host>.
 *  - MoreMenu: bottom-right ••• menu (Share, Add to Favorites, Add Bookmark to… | New Tab, New Private Tab | Bookmarks, All Tabs).
 *  - LinkMenu: long-press on a link: live preview card + Open / Open in New Tab / Open in Tab Group > / Download Linked File /
 *    Add to Reading List / Copy Link / Share.
 * Not built (iOS-only features with no engine equivalent): Highlights card, Hide Distracting Items, the Page Menu "Edit".
 */

/** pageMenu — compact glass sheet above the bottom bar, page dimmed behind. */
@Composable
fun PageMenu(b: Browser, ui: Ui, tab: Tab) {
    // readerCollapse — after Show/Hide Reader the sheet turns into the address bar and the dim lifts with it (Anim.kt)
    val collapseMs = ui.readerCollapseMs
    val cp = readerCollapseProgress(collapseMs)
    // readerMorph — sheet rect (frozen when the close starts) -> address capsule rect; null = old shrink fallback
    var panelRect by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var rootPos by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val morph = remember(collapseMs > 0) {
        val f = panelRect; val to = ui.addressRect
        if (collapseMs > 0 && f != null && to != null && f.width > 0f && f.height > 0f) ReaderMorph(f, to, !ui.readerCollapseFrom) else null
    }
    DisposableEffect(Unit) { ui.pageMenuOnScreen = true; onDispose { ui.pageMenuOnScreen = false } }
    // r — Reader state the menu shows; frozen while it closes into the bar (phone video 2026-12-15: label flipped to
    // "Hide Reader" and the Reader card could pop in mid-close once the page switched)
    val r = if (collapseMs > 0) ui.readerCollapseFrom else tab.reader
    // dim: Show keeps it until the Reader page wipes in (the wipe cover takes it over, ReaderWipe.kt); Hide lifts it now
    val keepDim = collapseMs > 0 && !ui.readerCollapseFrom
    Box(Modifier.fillMaxSize().onGloballyPositioned { rootPos = it.boundsInWindow().topLeft }
        .graphicsLayer { alpha = if (keepDim) 1f else 1f - cp }) { Scrim { ui.pageMenu = false } }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
        // pageMenuPanel — grows out of the page-menu button (bottom-left)
        GlassPanel(Modifier.fillMaxWidth().onGloballyPositioned { if (collapseMs == 0) panelRect = it.boundsInWindow() }
            .then(when { morph != null -> Modifier.readerMorph(morph) { cp }; collapseMs > 0 -> Modifier.readerCollapse { cp }
                else -> Modifier.pop(TransformOrigin(0.15f, 1f)) }), radius = 32.dp) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r) ReaderCard(b, tab)
                // controlRow — [find] [A | A] [•••], each a grey rounded tile
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ios.Fill).clickable { ui.pageMenu = false; ui.find = "" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.FindInPage, "Find on Page", Modifier.size(24.dp))
                    }
                    Row(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp)).background(Ios.Fill)) {
                        // smaller / larger text: Reader's own size steps while Reader is on, else the engine's text zoom
                        Box(Modifier.weight(1f).fillMaxHeight().clickable { if (tab.reader) ReaderExt.changeSize(tab, -1) else { b.setTextSize(b.fontFactor - 0.1f); ui.pageMenu = false } }, contentAlignment = Alignment.Center) { Text("A", fontSize = 14.sp) }
                        Box(Modifier.weight(1f).fillMaxHeight().clickable { if (tab.reader) ReaderExt.changeSize(tab, 1) else { b.setTextSize(b.fontFactor + 0.1f); ui.pageMenu = false; ui.textPill = true } }, contentAlignment = Alignment.Center) { Text("A", fontSize = 22.sp) }
                    }
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ios.Fill).clickable { ui.pageMenu = false; ui.pageSheet = true }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MoreHoriz, "Page Menu", Modifier.size(24.dp))
                    }
                }
                // showReaderPill — blue when Firefox's reader says the page is readable; grey "Reader Not Available" otherwise
                val canRead = r || tab.readerable
                BluePill(if (r) "Hide Reader" else if (canRead) "Show Reader" else "Reader Not Available", Modifier.fillMaxWidth(),
                    icon = Icons.AutoMirrored.Outlined.ChromeReaderMode, color = if (canRead) Ios.Blue else Color(0x1F767680), textColor = if (canRead) Color.White else Ios.Secondary) {
                    if (!canRead || collapseMs > 0) return@BluePill
                    ui.readerCollapseFrom = tab.reader
                    ui.readerCollapseMs = if (tab.reader) Dur.READER_COLLAPSE_OUT else Dur.READER_COLLAPSE
                    // BrowserScreen readerToggle snapshots the page first (ReaderWipe.kt); plain toggle if it is not there
                    ui.onReaderToggle?.invoke(tab) ?: run { if (tab.reader) ReaderExt.hide(tab) else ReaderExt.show(tab) }
                    ui.pageMenu = false
                }
            }
        }
    }
    // addressGhost — capsule-shaped copy of the address bar (page icon / blue Reader icon, domain, reload) riding the same
    // rect as the closing sheet and fading in from 35 % to 60 %, so the sheet visibly becomes the bar (iOS 202.2 s frame);
    // at the end it sits exactly on the real capsule and the overlay goes.
    if (morph != null && cp > 0.3f) {
        val r = morph.rect(cp); val d = LocalDensity.current
        val ga = ((cp - 0.35f) / 0.25f).coerceIn(0f, 1f)
        Box(Modifier.offset { IntOffset((r.left - rootPos.x).roundToInt(), (r.top - rootPos.y).roundToInt()) }
            .size(with(d) { r.width.toDp() }, with(d) { r.height.toDp() }).graphicsLayer { alpha = ga }
            .clip(CircleShape).background(Ios.Glass)) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (morph.show) Box(Modifier.size(30.dp).clip(CircleShape).background(Ios.Blue), contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Outlined.ChromeReaderMode, null, Modifier.size(18.dp), tint = Color.White)
                    } else Icon(Icons.AutoMirrored.Outlined.Subject, null, Modifier.size(22.dp), tint = Color.Black)
                }
                Text(tab.host, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = Color.Black,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 1, modifier = Modifier.weight(1f))
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Refresh, null, Modifier.size(21.dp), tint = Color.Black) }
            }
        }
    }
}

/** readerCard — "Reader" label, font popup (Firefox: Sans-serif / Serif) and 3 theme circles (Firefox: light / sepia / dark). */
@Composable
private fun ReaderCard(b: Browser, tab: Tab) {
    var fontMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ios.Fill).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Reader", style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            Box {
                Row(Modifier.clip(CircleShape).clickable { fontMenu = true }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (b.readerFontType == 1) "Serif" else "Sans-serif", fontSize = 15.sp); Icon(Icons.Filled.UnfoldMore, null, Modifier.size(16.dp))
                }
                // readerFontPullDown — glass pull-down under the "Sans-serif ⌃⌄" pill
                GlassPullDown(fontMenu, { fontMenu = false }, offsetY = 32.dp, width = 200.dp) {
                    listOf("Sans-serif" to FontFamily.SansSerif, "Serif" to FontFamily.Serif).forEachIndexed { i, (name, fam) ->
                        PullRow(name, checked = b.readerFontType == i, fontFamily = fam) { ReaderExt.setFont(tab, i); fontMenu = false }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
            listOf(Color.White, Color(0xFFF4ECD8), Color(0xFF1C1B22)).forEachIndexed { i, c ->
                Box(Modifier.size(56.dp).clip(CircleShape).background(c).border(1.dp, Color(0x22000000), CircleShape)
                    .clickable { ReaderExt.setTheme(tab, i) }, contentAlignment = Alignment.Center) {
                    if (b.readerTheme == i) Icon(Icons.Filled.Check, null, tint = if (i == 2) Color.White else Color.Black)
                }
            }
        }
    }
}

/** pageMenuSheet — full-height "Page Menu" sheet: round X left, title centered; grouped white lists on grey. */
@Composable
fun PageMenuSheet(b: Browser, ui: Ui, tab: Tab) {
    val ctx = LocalContext.current
    var moveMenu by remember { mutableStateOf(false) }
    val host = tab.host
    Scrim(Color(0x33000000)) { ui.pageSheet = false }
    Column(Modifier.sheet().fillMaxSize().statusBarsPadding().padding(top = 10.dp).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Ios.PageBg)) {
        Box(Modifier.fillMaxWidth().padding(14.dp)) {
            CircleButton(Icons.Filled.Close, "Close", size = 44.dp) { ui.pageSheet = false }
            Text("Page Menu", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            SectionHeader("Page Actions")
            WhiteGroup {
                MenuRow("Privacy Report", Icons.Outlined.Shield, subtitle = if (tab.blocked == 0) "No Trackers Contacted" else "${tab.blocked} Trackers Blocked") {
                    ui.privacy = true
                }
                MenuDivider()
                MenuRow("Hide Toolbar", Icons.Outlined.OpenInFull) { ui.hideToolbar = true; ui.pageSheet = false }
                MenuDivider()
                MenuRow(if (tab.desktop) "Request Mobile Website" else "Request Desktop Website", Icons.Outlined.DesktopWindows) {
                    b.setDesktop(tab, !tab.desktop); ui.pageSheet = false
                }
                MenuDivider()
                MenuRow("Print", Icons.Outlined.Print) { ui.pageSheet = false; tab.session?.let { printPage(ctx, it, tab.title.ifBlank { host }, ui) } }
                MenuDivider()
                MenuRow("Report a Website Issue", Icons.Outlined.Report) {
                    ui.pageSheet = false; b.newTab(b.space, "https://webcompat.com/issues/new?url=" + java.net.URLEncoder.encode(tab.url ?: "", "UTF-8"))
                }
                MenuDivider()
                // safariSettingsRow (page menu) — Bottom/Top tab layouts have no ••• button, so Settings is also here
                MenuRow("Safari Settings", Icons.Outlined.Settings) { ui.pageSheet = false; ui.settings = true }
                MenuDivider()
                MenuRow("Connection Security Details", if (tab.secure?.isSecure == true) Icons.Outlined.Lock else Icons.Outlined.LockOpen) { ui.security = true }
            }
            // extensionButtons — one row per add-on toolbar button (its icon, title, red badge); tap = the add-on's own click:
            // its popup opens in ExtensionPopupSheet, or its action just runs. Listed only when an add-on has a button.
            if (b.extActions.isNotEmpty()) {
                SectionHeader("Extensions")
                WhiteGroup {
                    b.extActions.values.toList().forEachIndexed { i, (ext, global) ->
                        if (i > 0) MenuDivider()
                        // this tab's own button changes (badge, title, ...) over the add-on's normal button
                        val action = tab.extActions[ext.id]?.withDefault(global) ?: global
                        ExtActionRow(ext, action) { ui.pageSheet = false; action.click() }
                    }
                }
            }
            SectionHeader("Tab Actions")
            WhiteGroup {
                MenuRow("Add to Favorites", Icons.Outlined.StarBorder) { b.addBookmark(tab.title, tab.url ?: "", FOLDER_FAVORITES); ui.toast = "Added to Favorites"; ui.pageSheet = false }
                MenuDivider()
                MenuRow("Add Bookmark", Icons.AutoMirrored.Outlined.MenuBook) { ui.pageSheet = false; ui.addBookmark = BookmarkDraft(tab.title, tab.url ?: "") }
                MenuDivider()
                MenuRow("Add to Reading List", Icons.Outlined.Visibility) { b.addToReadingList(tab.title, tab.url ?: ""); ui.pageSheet = false }
                MenuDivider()
                Box {
                    MenuRow("Move to Tab Group", Icons.AutoMirrored.Outlined.DriveFileMove) { moveMenu = true }
                    // moveToTabGroupPopover — "New Tab Group" + every space, current one checked
                    GlassPullDown(moveMenu, { moveMenu = false }, offsetY = 50.dp, width = 240.dp) {
                        PullRow("New Tab Group", icon = Icons.Outlined.AddBox) {
                            moveMenu = false
                            ui.alert = AlertSpec("Move to New Tab Group", "This will move “$host” into a new Tab Group.", ok = "Move") { name ->
                                b.moveToGroup(tab, b.createGroup(name).id); ui.pageSheet = false
                            }
                        }
                        (listOf(b.home) + b.groups.map { it.id }).forEach { s ->
                            PullRow(b.spaceName(s), checked = tab.groupId == s) { moveMenu = false; b.moveToGroup(tab, s); ui.pageSheet = false }
                        }
                    }
                }
                MenuDivider()
                MenuRow(if (tab.pinned) "Unpin Tab" else "Pin Tab", Icons.Outlined.PushPin) { tab.pinned = !tab.pinned; b.save(); ui.pageSheet = false }
            }
            SectionHeader("Website Settings for $host")
            WhiteGroup {
                ToggleRow("Request Desktop Website", b.site(host, "desktop", "no") == "yes") { on -> b.setSite(host, "desktop", if (on) "yes" else "no"); b.setDesktop(tab, on) }
                MenuDivider()
                ToggleRow("Use Reader Automatically", b.site(host, "reader", "no") == "yes") { on -> b.setSite(host, "reader", if (on) "yes" else "no") }
                MenuDivider()
                AskRow(b, host, "Camera", "camera"); MenuDivider()
                AskRow(b, host, "Microphone", "microphone"); MenuDivider()
                AskRow(b, host, "Location", "location")
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Switch(on, { on = it; onChange(it) }, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF34C759), checkedThumbColor = Color.White))
    }
}

/** askRow — "Camera   Ask ⌃⌄" row; tapping opens Ask / Deny / Allow. */
@Composable
private fun AskRow(b: Browser, host: String, title: String, key: String) {
    var v by remember { mutableStateOf(b.site(host, key)) }
    var open by remember { mutableStateOf(false) }
    Box {
        MenuRow(title, trailing = {
            Text(v.replaceFirstChar { it.uppercase() }, fontSize = 17.sp, color = Ios.Secondary)
            Icon(Icons.Filled.UnfoldMore, null, Modifier.size(16.dp), tint = Ios.Secondary)
        }) { open = true }
        // askPullDown — iOS glass pull-down that grows out of the value on the right (user screenshot 14:01: the Material
        // dropdown was purple and pinned to the left): ✓ column, then Ask / Deny / Allow; same pop animation as every menu.
        GlassPullDown(open, { open = false }, width = 200.dp) {
            listOf("ask", "deny", "allow").forEach { opt ->
                PullRow(opt.replaceFirstChar { it.uppercase() }, checked = v == opt) { v = opt; b.setSite(host, key, opt); open = false }
            }
        }
    }
}

/** Print: Gecko renders the page to PDF (saveAsPdf), then Android's print dialog prints that PDF. */
private fun printPage(ctx: Context, session: GeckoSession, title: String, ui: Ui) {
    session.saveAsPdf().accept({ stream ->
        if (stream == null) { ui.toast = "Can’t print this page"; return@accept }
        thread {
            val bytes = stream.use { it.readBytes() }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(title, object : PrintDocumentAdapter() {
                    override fun onLayout(o: PrintAttributes?, n: PrintAttributes?, c: CancellationSignal?, cb: PrintDocumentAdapter.LayoutResultCallback, e: Bundle?) {
                        cb.onLayoutFinished(PrintDocumentInfo.Builder("$title.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
                    }
                    override fun onWrite(pages: Array<out PageRange>?, dest: ParcelFileDescriptor, c: CancellationSignal?, cb: PrintDocumentAdapter.WriteResultCallback) {
                        ParcelFileDescriptor.AutoCloseOutputStream(dest).use { it.write(bytes) }
                        cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }
                }, null)
            }
        }
    }, { e -> Diag.log("print failed: $e"); ui.toast = "Can’t print this page" })
}

/** privacySheet — Privacy Report: trackers blocked this week + every tracker host the engine blocked on this page. */
@Composable
fun PrivacySheet(b: Browser, tab: Tab, onClose: () -> Unit) {
    Scrim(Color(0x33000000), onClose)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.sheet().fillMaxWidth().fillMaxHeight(0.8f).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Ios.PageBg)) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                CircleButton(Icons.Filled.Close, "Close", size = 44.dp, onClick = onClose)
                Text("Privacy Report", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
            }
            // notEnoughDataRow — iOS 1359: with nothing blocked yet the report is one white full-width row of plain text
            if (b.trackersWeek == 0 && tab.blockedHosts.isEmpty()) Text("Not enough data to generate a report", fontSize = 17.sp,
                modifier = Modifier.padding(top = 30.dp).fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 14.dp))
            else Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
                WhiteGroup {
                    MenuRow("Trackers prevented in the last 7 days", Icons.Outlined.Shield, trailing = { Text("${b.trackersWeek}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }) {}
                }
                SectionHeader("Blocked on ${tab.host}")
                WhiteGroup {
                    if (tab.blockedHosts.isEmpty()) MenuRow("No trackers contacted", enabled = false) {}
                    tab.blockedHosts.forEachIndexed { i, h -> if (i > 0) MenuDivider(); MenuRow(h, Icons.Outlined.Block) {} }
                }
            }
        }
    }
}

/** securitySheet — Connection Security Details: secure/not secure, host, certificate issuer + validity. */
@Composable
fun SecuritySheet(tab: Tab, onClose: () -> Unit) {
    val s = tab.secure
    val cert = s?.certificate
    Scrim(Color(0x33000000), onClose)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.alertPop().padding(24.dp).fillMaxWidth(), radius = 30.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (s?.isSecure == true) "Connection Secure" else "Connection Not Secure", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                Text(tab.host, color = Ios.Secondary)
                if (cert != null) {
                    Text("Issued by: " + (cert.issuerX500Principal.name.split(",").firstOrNull { it.trim().startsWith("O=") }?.substringAfter("O=") ?: cert.issuerX500Principal.name), fontSize = 15.sp)
                    Text("Valid until: ${java.text.DateFormat.getDateInstance().format(cert.notAfter)}", fontSize = 15.sp)
                }
                if (s?.isSecure != true) Text("Information you send to this website could be read by others.", fontSize = 15.sp)
                BluePill("Done", Modifier.fillMaxWidth(), onClick = onClose)
            }
        }
    }
}

/** moreMenu — bottom-right glass menu from the ••• circle. */
@Composable
fun MoreMenu(b: Browser, ui: Ui, tab: Tab?, onAllTabs: () -> Unit) {
    val ctx = LocalContext.current
    Scrim(Color.Transparent) { ui.moreMenu = false }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(end = 34.dp, bottom = 26.dp), contentAlignment = Alignment.BottomEnd) {
        // moreMenuPanel — 250x329 pt glass panel that COVERS the ••• circle (iOS capture 0694: x118..368, y511..840 = bar bottom),
        // grows out of it; rows 42 pt, 10 pt top inset, 21 pt hairline gap between groups, 11 pt gap + 77 pt tile row
        GlassPanel(Modifier.width(250.dp).pop(TransformOrigin(0.9f, 1f)), radius = 28.dp) {
            Spacer(Modifier.height(10.dp))
            if (tab?.url != null) {
                MenuRow("Share", Icons.Outlined.IosShare, height = 42.dp) { ui.moreMenu = false; b.share(ctx, tab.title, tab.pageUrl!!) }
                MenuRow("Add to Favorites", Icons.Outlined.BookmarkBorder, height = 42.dp) { ui.moreMenu = false; b.addBookmark(tab.title, tab.url!!, FOLDER_FAVORITES); ui.toast = "Added to Favorites" }
                MenuRow("Add Bookmark to…", Icons.AutoMirrored.Outlined.MenuBook, height = 42.dp) { ui.moreMenu = false; ui.addBookmark = BookmarkDraft(tab.title, tab.url!!) }
                MoreMenuGap(21.dp)
            }
            MenuRow("New Tab", Icons.Filled.Add, height = 42.dp) { ui.moreMenu = false; b.newTab(if (b.space == SPACE_PRIVATE) b.home else b.space, null) }
            MenuRow("New Private Tab", Icons.Outlined.FrontHand, height = 42.dp) { ui.moreMenu = false; b.newTab(SPACE_PRIVATE, null) }
            // safariSettingsRow — gear row that opens Settings.kt (Android-only entry; user choice 2026-12-09, iOS has it in the Settings app)
            MenuRow("Safari Settings", Icons.Outlined.Settings, height = 42.dp) { ui.moreMenu = false; ui.settings = true }
            MoreMenuGap(11.dp)
            // bookmarksTile + allTabsTile — two icon-over-label tiles side by side
            Row(Modifier.fillMaxWidth().height(77.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().clickable { ui.moreMenu = false; ui.library = true }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, null); Text("Bookmarks", fontSize = 12.sp)
                }
                Column(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onAllTabs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Outlined.FilterNone, null); Text("All Tabs", fontSize = 12.sp)
                }
            }
        }
    }
}

/** moreMenuGap — empty band between menu groups with one hairline across its middle (iOS 26 menu group separator). */
@Composable
private fun MoreMenuGap(h: androidx.compose.ui.unit.Dp) {
    Box(Modifier.fillMaxWidth().height(h), contentAlignment = Alignment.Center) { MenuDivider() }
}

/** moreTip — one-time "View Bookmarks, Share Menu, and Open Tabs" popover (iOS 26 sim shot 0029, first page load, Compact
 *  layout; item 3 of the journal list). Measured at 3 px/pt: light rounded panel x73..392 pt (319 wide, 10 pt from the right
 *  edge), radius ~34, soft shadow, a small pointer under it aiming at the ••• circle's top; left a cluster of three blue
 *  circles with white rims (Tabs 38 pt at (48,40), Share 30 pt at (36,70), Bookmarks 23 pt at (48,94) from the panel's
 *  top-left); text column from x 80 pt: bold 17 pt title on 22 pt lines (kept clear of the ✕), then grey 17 pt body on
 *  20 pt lines with a circled ••• glyph inline; round grey ✕ (26 pt) 27 pt in from the top-right corner.
 *  True for this app: the ••• menu holds Share, Bookmarks and All Tabs, and Settings > Tabs switches the layout.
 *  Shown by BrowserScreen (Overlay "moreTip"); ✕ or opening the ••• menu sets Browser.moreTipSeen. The page under it stays
 *  usable (no scrim). Diag "moreTip ..." lines. Phone UNVERIFIED (compile-checked). */
@Composable
fun MoreTip(b: Browser, ui: Ui) {
    val r = ui.moreRect ?: return
    val dens = LocalDensity.current
    var root by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    LaunchedEffect(Unit) { Diag.log("moreTip shown") }
    val tipBg = Color(0xFFF1F1F3)
    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow() }) {
        val rt = root ?: return@Box
        val tipY = r.top - rt.top - with(dens) { 2.dp.toPx() }          // pointer tip just above the ••• circle
        val arrowX = r.center.x - rt.left
        Box(Modifier.fillMaxWidth().height(with(dens) { tipY.toDp() }).pop(TransformOrigin(1f, 1f))) {
            // moreTipPanel — the light rounded card
            Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 12.dp).width(319.dp)
                .shadow(18.dp, RoundedCornerShape(34.dp), ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
                .clip(RoundedCornerShape(34.dp)).background(tipBg)) {
                Box(Modifier.fillMaxWidth()) {
                    // moreTipIcons — Tabs (big), Share, Bookmarks: blue circles with white rims, overlapping down the left edge
                    @Composable fun dot(icon: androidx.compose.ui.graphics.vector.ImageVector, cx: Int, cy: Int, d: Int) =
                        Box(Modifier.offset((cx - d / 2).dp, (cy - d / 2).dp).size(d.dp).clip(CircleShape).background(Color.White).padding(2.dp)
                            .clip(CircleShape).background(Ios.Blue), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size((d * 0.5f).dp), tint = Color.White)
                        }
                    dot(Icons.AutoMirrored.Outlined.MenuBook, 48, 94, 23)
                    dot(Icons.Outlined.IosShare, 36, 70, 30)
                    dot(Icons.Outlined.FilterNone, 48, 40, 38)
                    Column(Modifier.padding(start = 80.dp, top = 16.dp, end = 23.dp, bottom = 15.dp)) {
                        Text("View Bookmarks, Share Menu, and Open Tabs", Modifier.padding(end = 24.dp),
                            style = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.Black))
                        Spacer(Modifier.height(4.dp))
                        // moreTipBody — grey text; the menu's own glyph (••• in a thin circle) sits inline in the sentence
                        Text(androidx.compose.ui.text.buildAnnotatedString {
                            append("You can now view these items in the ")
                            appendInlineContent("more", "•••")
                            append(" menu.\nYou can change this at any time in Safari settings.")
                        }, style = TextStyle(fontSize = 17.sp, lineHeight = 20.sp, color = Ios.Secondary), inlineContent = mapOf("more" to
                            androidx.compose.foundation.text.InlineTextContent(androidx.compose.ui.text.Placeholder(17.sp, 17.sp,
                                androidx.compose.ui.text.PlaceholderVerticalAlign.Center)) {
                                Box(Modifier.fillMaxSize().border(1.2.dp, Ios.Secondary, CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.MoreHoriz, null, Modifier.fillMaxSize(0.8f), tint = Ios.Secondary)
                                }
                            }))
                    }
                    // moreTipClose — round grey ✕, top right
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).size(26.dp).clip(CircleShape).background(Color(0xFFD9D9DC))
                        .clickable { b.moreTipSeen = true; b.save(); Diag.log("moreTip closed by x") }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Close, "Close", Modifier.size(15.dp), tint = Color(0xFF6E6E73))
                    }
                }
            }
            // moreTipPointer — small triangle under the card, tip on the ••• circle's top centre
            androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomStart).absoluteOffset { IntOffset((arrowX - with(dens) { 14.dp.toPx() }).toInt(), 0) }
                .size(28.dp, 13.dp)) {
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close()
                }, tipBg)
            }
        }
    }
}

/** linkMenu — long-press on a link: live preview card (domain + "Hide preview") above a glass action menu. */
@Composable
@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
fun LinkMenu(b: Browser, ui: Ui, spec: LinkSpec) {
    val ctx = LocalContext.current
    var showPreview by remember { mutableStateOf(!spec.isImage) }
    var groupsOpen by remember { mutableStateOf(false) }
    val previewSession = remember {
        // The live website preview uses the same tracker gate and profile cookie jar as its source tab.
        GeckoSession(GeckoSessionSettings.Builder().useTrackingProtection(true)
            .apply { b.profileOfSpace(spec.tab.groupId).takeIf { it.isNotEmpty() }?.let { contextId(it) } }
            .usePrivateMode(spec.tab.private).build()).also { s ->
            // DBG/preview — user screenshot 2026-12-10 7:44: the preview card stayed blank white (hollandholsteinshow.nl).
            // Trace load + first paint of the preview session; remove once the cause is known.
            val t0 = android.os.SystemClock.uptimeMillis()
            fun dbg(m: String) = Diag.log("DBG/preview +${android.os.SystemClock.uptimeMillis() - t0}ms $m host=${hostOf(spec.url)}")
            s.setProgressDelegate(object : GeckoSession.ProgressDelegate {
                override fun onPageStart(session: GeckoSession, url: String) = dbg("pageStart")
                override fun onPageStop(session: GeckoSession, success: Boolean) = dbg("pageStop ok=$success")
            })
            s.setContentDelegate(object : GeckoSession.ContentDelegate {
                override fun onFirstComposite(session: GeckoSession) = dbg("firstComposite")
                override fun onCrash(session: GeckoSession) = dbg("crash")
                override fun onKill(session: GeckoSession) = dbg("kill")
            })
            s.open(b.runtime); s.loadUri(spec.url); dbg("open+load private=${spec.tab.private}")
        }
    }
    // Purpose: previewTapExpand implements "the preview would expand to fill the screen and that would become the web page".
    // Invocation: tap the large linkPreviewCard. Contract: keep the source until the copy commits a frame; capture/prewarm
    // before motion, load/close Gecko only afterward. A dismissed/replaced menu cannot navigate from a late callback.
    // Visual: no pressed darkening; rounded card/header move as one. Verification: phone status UNVERIFIED; Diag timings.
    val geo = remember { object { var view: GeckoView? = null; var card: androidx.compose.ui.geometry.Rect? = null; var webTop = 0f; var handled = false; var tapped = false; var captured = false } }
    val scope = rememberCoroutineScope()
    var openPo by remember { mutableStateOf<PreviewOpen?>(null) }   // held here: ui.previewOpen clears later, the dim must not flash back
    DisposableEffect(previewSession) { onDispose { if (openPo == null) previewSession.close() } }
    fun done() {
        // Dismissing before the copy is ready cancels the queued navigation; the copy-ready callback keeps its owner.
        if (openPo?.copyReady != true) { openPo?.releasePreview(); if (ui.previewOpen === openPo) ui.previewOpen = null }
        ui.link = null
    }
    fun openFromPreview() {
        if (geo.tapped) return; geo.tapped = true
        val tapAt = android.os.SystemClock.uptimeMillis()
        Diag.log("previewOpen tap host=${hostOf(spec.url)}")
        fun finish(po: PreviewOpen?, why: String) {
            if (geo.handled) return; geo.handled = true
            if (ui.link !== spec || spec.tab !== b.currentTab) { po?.releasePreview(); return }
            Diag.log("previewOpen ${if (po != null) "expand" else "plain ($why)"} host=${hostOf(spec.url)}")
            if (po != null) { ui.previewOpen = po; openPo = po; ui.library = false }
            else {
                Diag.log("previewOpen load call plain +${android.os.SystemClock.uptimeMillis() - tapAt}ms")
                b.load(spec.tab, spec.url); done()
            }
        }
        val gv = geo.view; val card = geo.card
        if (gv == null || card == null || spec.tab !== b.currentTab) return finish(null, "no view/rect or other tab")
        val webTop = geo.webTop
        val captureAt = android.os.SystemClock.uptimeMillis()
        gv.capturePixels().accept({ bmp ->
            geo.captured = true
            Diag.log("previewOpen capture done +${android.os.SystemClock.uptimeMillis() - tapAt}ms shot=${bmp?.width}x${bmp?.height}")
            if (geo.handled || ui.link !== spec) return@accept
            if (bmp == null) { finish(null, "no pixels"); return@accept }
            scope.launch {
                val prepared = try {
                    withContext(Dispatchers.Default) {
                        // Hardware pixels cannot be sampled directly. Convert only that case, before first use by Compose.
                        val pixels = if (bmp.config == android.graphics.Bitmap.Config.HARDWARE)
                            checkNotNull(bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)) else bmp
                        val bg = Color(pixels.getPixel(pixels.width - 1, pixels.height - 1))
                        pixels.prepareToDraw()
                        pixels.asImageBitmap() to bg
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { finish(null, "prepare failed $e"); return@launch }
                Diag.log("previewOpen prepare done +${android.os.SystemClock.uptimeMillis() - tapAt}ms")
                finish(PreviewOpen(prepared.first, card, webTop, spec.tab, spec.url, prepared.second,
                    onCopyReady = { if (ui.link === spec) done() }, closePreview = { previewSession.close() },
                    t0 = tapAt, host = hostOf(spec.url)), "prepared")
            }
        },
            { e -> finish(null, "capture failed $e") })
        Diag.log("previewOpen capture call returned duration=${android.os.SystemClock.uptimeMillis() - captureAt}ms")
        gv.postDelayed({ if (!geo.captured) finish(null, "capture timeout") }, 600)
    }
    // linkMenuDimWithHole — once the preview is tapped the dark dim fades out with the menu but leaves the growing card's
    // own rounded rectangle (PreviewOpen.hole, drawn under this overlay by PreviewExpand) undimmed. User 2026-12-10: "you
    // didn't see the borders of it expanding to fill the screen": the card used to drop under this 33 % dim at the tap
    // (darker jump, edges lost against the equally dimmed page); now it stays as bright as in the menu and its edges stand
    // out against the dimmed page while they move out to the screen edges.
    val heldPo = openPo
    if (heldPo != null && heldPo.copyReady) {
        var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }.drawBehind {
            val c = heldPo.holeCorner.dp.toPx()
            drawPath(androidx.compose.ui.graphics.Path().apply {
                fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                addRect(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size))
                addRoundRect(androidx.compose.ui.geometry.RoundRect(heldPo.hole.translate(-origin), c, c))
            }, Color(0x55000000))
        })
    } else Scrim(Color(0x55000000), ::done)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.Bottom) {
        if (showPreview) {
            // linkPreviewCard — white rounded source remains visible until its zero-progress copy frame is committed.
            // clickable keeps accessibility/keyboard activation; indication=null removes the finger-down dark overlay.
            Column(Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = if (openPo?.copyReady == true) 0f else 1f }.pop(TransformOrigin(0.5f, 1f))
                .clip(RoundedCornerShape(24.dp)).background(Color.White).onGloballyPositioned { geo.card = it.boundsInWindow() }
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { openFromPreview() }) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text(hostOf(spec.url), fontSize = 12.sp, color = Ios.Secondary, modifier = Modifier.weight(1f))
                    Text("Hide preview", fontSize = 12.sp, color = Ios.Secondary, modifier = Modifier.clickable { showPreview = false })
                }
                AndroidView({ GeckoView(it).apply {
                    geo.view = this
                    // previewTextureBackend — the preview is a 2nd GeckoView over the page's own SurfaceView, inside the scrim and
                    // the pop() graphicsLayer. A SurfaceView sits behind the window, peers with equal order have UNDEFINED order
                    // (Android SurfaceView reference) and it doesn't take part in graphicsLayer effects (Compose
                    // AndroidEmbeddedExternalSurface reference); the blank-white card logged firstComposite +118 ms with a
                    // MagnifiableSurfaceView child, i.e. Gecko painted but the picture wasn't seen. TextureView draws inside the
                    // view tree, so clip/scale/scrim order apply (Mozilla bug 1549943 points to the same backend).
                    setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
                    setSession(previewSession)
                    // DBG/preview — size the preview view really got + which surface child GeckoView made
                    addOnLayoutChangeListener { v, l, t, r, bt, _, _, _, _ ->
                        Diag.log("DBG/preview layout ${r - l}x${bt - t} child=${(v as? android.view.ViewGroup)?.getChildAt(0)?.javaClass?.simpleName} host=${hostOf(spec.url)}")
                    }
                } }, Modifier.fillMaxSize().onGloballyPositioned { geo.webTop = it.boundsInWindow().top })
            }
            Spacer(Modifier.height(12.dp))
        }
        // 250 pt wide like iOS (sim dump 1602: every link-menu row x16, w250, 42 pt; "Download Linked File" wraps, 62 pt)
        // linkGroupsSubmenu — Open in Tab Group opens the SAME stacked submenu as the tab page's Move Tab (Anim.kt SubMenu /
        // SubMenuRow / menuDim): the row grows into the header of a second glass panel, every other row stays and greys
        // behind it, so the menu and the preview card never change size. User 2026-12-10 "Sub menu like the one in the tab
        // page"; iOS screenshot the same day: preview and menu stay put, the list opens over the rows.
        val groupsDim = menuDim(groupsOpen)
        var groupsRow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }   // tapped row y + height
        // the submenu panel is 8 dp wider each side, so the stack starts 8 dp outside the menu's 16 dp margin (same as the tab
        // menu). linkMenuSide — iOS opens the menu on the side the link was pressed: 1794 link on the right -> menu x136..386,
        // 1602 link on the left -> menu x16 (sim dumps 2026-12-10).
        val right = spec.fromRight
        androidx.compose.animation.SharedTransitionLayout(Modifier.align(if (right) Alignment.End else Alignment.Start).offset(x = if (right) 8.dp else (-8).dp)) { Box {
        GlassPanel(Modifier.padding(horizontal = 8.dp).width(250.dp).pop(TransformOrigin(if (right) 0.8f else 0.2f, 0f)), radius = 26.dp, contentAlpha = { groupsDim }) {
            if (spec.isImage) {
                MenuRow("Open Image in New Tab", Icons.Outlined.Image) { b.newTab(spec.tab.groupId, spec.url, select = !b.openLinksInBackground, opener = spec.tab); done() }
                MenuRow("Download Image", Icons.Outlined.Download) { b.downloadLink(spec.url); done() }
                // Copy / Share… the picture itself: Firefox's copy-image / share-image (ImageShare.kt).
                MenuRow("Copy", Icons.Outlined.ContentCopy) {
                    ImageShare.copy(b, spec.url, spec.tab.private, spec.tab.url) { ok -> b.onToast?.invoke(if (ok) "Image copied" else "Couldn’t copy image") }; done()
                }
                MenuRow("Share…", Icons.Outlined.IosShare) {
                    ImageShare.share(b, spec.url, spec.tab.private, spec.tab.url) { ok -> if (!ok) b.onToast?.invoke("Couldn’t share image") }; done()
                }
                MenuRow("Copy Image Address", Icons.Outlined.ContentCopy) { b.copy(spec.url); done() }
                return@GlassPanel
            }
            // favoriteMenu — long-press a Start Page Favorites tile (iOS capture 0700-0703): Copy | Open in New Tab,
            // Open in Tab Group > | Edit, Share, red Delete. Same preview card + group submenu as a link.
            val fav = spec.bookmark
            if (fav != null) MenuRow("Copy", Icons.Outlined.ContentCopy, enabled = !groupsOpen) { b.copy(spec.url); done() }
            if (fav != null) MenuDivider()
            if (fav == null) MenuRow("Open", Icons.Outlined.Explore, enabled = !groupsOpen) { b.load(spec.tab, spec.url); done() }
            // Settings > Open Links: "In Background" adds the tab without switching to it
            MenuRow("Open in New Tab", Icons.Outlined.AddBox, enabled = !groupsOpen) { b.newTab(spec.tab.groupId, spec.url, select = !b.openLinksInBackground, opener = spec.tab); ui.library = false; done() }
            Box(Modifier.onGloballyPositioned { c -> groupsRow = androidx.compose.ui.geometry.Offset(c.positionInParent().y, c.size.height.toFloat()) }) {
                SubMenuRow(groupsOpen, "linkGroups", 26.dp) {
                    MenuRow("Open in Tab Group", Icons.Outlined.FilterNone, trailing = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Ios.Secondary)
                    }) { groupsOpen = true; Diag.log("linkMenu openInTabGroup expanded=true url=${hostOf(spec.url)}") }
                }
            }
            if (fav != null) {
                MenuDivider()
                MenuRow("Edit", Icons.Outlined.Edit, enabled = !groupsOpen) { done(); ui.addBookmark = BookmarkDraft(fav.title, fav.url, editing = fav) }
                if (spec.shareRow) MenuRow("Share", Icons.Outlined.IosShare, enabled = !groupsOpen) { b.share(ctx, spec.title, spec.url); done() }
                MenuRow("Delete", Icons.Outlined.Delete, color = Ios.Red, enabled = !groupsOpen) { b.deleteBookmark(fav); done() }
            } else {
                MenuRow("Download Linked File", Icons.Outlined.Download, enabled = !groupsOpen) { b.downloadLink(spec.url); done() }
                MenuRow("Add to Reading List", Icons.Outlined.Visibility, enabled = !groupsOpen) { b.addToReadingList(spec.title, spec.url); done() }
                MenuRow("Copy Link", Icons.Outlined.ContentCopy, enabled = !groupsOpen) { b.copy(spec.url); done() }
                MenuRow("Share…", Icons.Outlined.IosShare, enabled = !groupsOpen) { b.share(ctx, spec.title, spec.url); done() }
            }
        }
        // groupsPanel — header "Open in Tab Group" (chevron turns down as it opens; tap closes), thin line, then New Tab Group
        // and the user's tab groups only (iOS with no groups: just New Tab Group; the ungrouped "1 Tab" space is not listed)
        SubMenu(groupsOpen, "linkGroups", top = with(androidx.compose.ui.platform.LocalDensity.current) { groupsRow.x.toDp() }, radius = 26.dp) { p ->
            MenuRow("Open in Tab Group", Icons.Outlined.FilterNone, trailing = {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.graphicsLayer { rotationZ = 90f * p }, tint = Ios.Secondary)
            }) { groupsOpen = false }
            androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 24.dp, end = 22.dp, top = 6.dp, bottom = 6.dp), thickness = 0.5.dp, color = Ios.Separator)
            MenuRow("New Tab Group", Icons.Outlined.AddBox) {
                Diag.log("linkMenu newTabGroup url=${hostOf(spec.url)}")
                done()
                ui.alert = AlertSpec("Open in New Tab Group", "This will open “${hostOf(spec.url)}” in a new Tab Group.") { name ->
                    b.newTab(b.createGroup(name).id, spec.url)
                }
            }
            b.groups.map { it.id }.forEach { s ->
                MenuRow(b.spaceName(s), Icons.Outlined.FilterNone) {
                    val t = b.newTab(s, spec.url); ui.library = false; done()
                    Diag.log("linkMenu openInGroup space='${b.spaceName(s)}' url=${hostOf(spec.url)} tab=${t.id} current=${b.currentTab?.id == t.id}")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        } }
    }
}

/** customizeSheet — Start Page sections on/off (opened by "Customize Start Page" and the Start Page "Edit" pill). */
@Composable
fun CustomizeSheet(b: Browser, onClose: () -> Unit) {
    Scrim(Color(0x33000000), onClose)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.sheet().fillMaxWidth().clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Ios.PageBg).navigationBarsPadding().padding(bottom = 20.dp)) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                CircleButton(Icons.Filled.Close, "Close", size = 44.dp, onClick = onClose)
                Text("Customize Start Page", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
            }
            WhiteGroup {
                ToggleRow("Favorites", b.showFavorites) { b.showFavorites = it; b.save() }
                MenuDivider()
                ToggleRow("Privacy Report", b.showPrivacy) { b.showPrivacy = it; b.save() }
                MenuDivider()
                ToggleRow("Recently Closed Tabs", b.showRecentlyClosed) { b.showRecentlyClosed = it; b.save() }
                MenuDivider()
                ToggleRow("News", b.showNews) { b.showNews = it; b.save() }
            }
            // News.kt: topics blocked from a topic's ••• menu, tap to show them again
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val blocked = remember(News.version) { News.secs(b.prefs).filter { it.value.blocked } }
            if (b.showNews && blocked.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                WhiteGroup {
                    blocked.entries.forEachIndexed { i, (id, s) ->
                        if (i > 0) MenuDivider()
                        MenuRow("Unblock “${s.title}”") { News.unblock(ctx, b.prefs, id, s.title) }
                    }
                }
            }
        }
    }
}

@Suppress("unused") private val keepStar = Icons.Filled.Star

/** Purpose: previewOpen owns one captured preview and the first/final copy-frame fences for PreviewExpand.
 * Invocation: LinkMenu.openFromPreview publishes this only after bitmap preparation.
 * Contract: copyReady gates BOTH source hiding and the dim hole; closing the preview is idempotent and deferred out of
 * the grow. Frame commit (API 29+ hardware) fences submitted buffers; older/software paths wait until the next traversal.
 * Verification: phone status UNVERIFIED; first-copy and grow/load timings go through the existing Diag uploader. */
class PreviewOpen(val shot: androidx.compose.ui.graphics.ImageBitmap, val card: androidx.compose.ui.geometry.Rect, val webTop: Float,
                  val tab: Tab, val url: String, val background: Color, val onCopyReady: () -> Unit, private val closePreview: () -> Unit,
                  val t0: Long = android.os.SystemClock.uptimeMillis(), val host: String = "") {
    var copyReady by mutableStateOf(false)
    val firstFrame = kotlinx.coroutines.CompletableDeferred<Unit>()
    val finalFrame = kotlinx.coroutines.CompletableDeferred<Unit>()
    private var firstQueued = false
    private var finalQueued = false
    private var closed = false
    fun releasePreview() { if (!closed) { closed = true; closePreview() } }
    fun frameDrawn(view: android.view.View, expanded: Boolean) {
        val fence = if (expanded) finalFrame else firstFrame
        if (if (expanded) finalQueued else firstQueued) return
        if (expanded) finalQueued = true else firstQueued = true
        if (android.os.Build.VERSION.SDK_INT >= 29 && view.isHardwareAccelerated) {
            view.viewTreeObserver.registerFrameCommitCallback { fence.complete(Unit) }
            view.invalidate()   // also covers a callback registered after this traversal collected its commit callbacks
        } else view.postOnAnimation { fence.complete(Unit) }
    }
    /** the growing card's live window rectangle + corner radius (dp), written by PreviewExpand after every layout; the link
     *  menu's fading dim leaves this hole (linkMenuDimWithHole) */
    var hole by mutableStateOf(card)
    var holeCorner by mutableFloatStateOf(24f)
}

private const val PREVIEW_OPEN_MS = 420
private const val PREVIEW_PAINT_REPORT_MS = 10000L   // longest the cover may stay up waiting for paint / load end

/** previewExpand — tap the big link preview and the card itself grows into the full page (user 2026-12-10: "the preview would
 *  expand to fill the screen and that would become the web page"; the iOS shrink-then-swap looked "ugly").
 *  Built as Material's container transform (MaterialContainerTransform + FitModeEvaluators source, read 2026-12-10): one
 *  rounded container moves from the card's rectangle to the page's, its corners reach 0 by 75 % of the way (shape mask
 *  0-0.75), and its snapshot stays width-fit, top aligned; the domain row collapses without fading.
 *  Purpose/Invocation: tap the big preview; "you didn't see the borders of it expanding to fill the screen".
 *  Contract: first committed zero-progress frame precedes source removal and the 420 ms FastOutSlowIn tween. Final frame
 *  precedes Browser.load and preview-session teardown. Keep the tab's own session/history; adopting the separate preview
 *  would lose Back. Snapshot background is its captured bottom-right pixel, not the unrelated tab's theme colour.
 *  Wait for contentful paint; a timeout reports but does not remove the cover. Handover is a cut, never a crossfade.
 *  Visual: same card/header at zero; moving shadow/edges; captured edge colour fills below the snapshot. Do not cover-scale
 *  a short preview into a tall screen: that crops/zooms the text and adds another scale jump when the live page appears.
 *  Verification: phone status UNVERIFIED; Diag logs stages, geometry quartiles, frame gaps, load duration and handover. */
@Composable
fun PreviewExpand(b: Browser, ui: Ui, p: PreviewOpen, page: androidx.compose.ui.geometry.Rect) {
    val grow = remember(p) { androidx.compose.animation.core.Animatable(0f) }
    val view = LocalView.current
    DisposableEffect(p) { onDispose { p.releasePreview() } }
    LaunchedEffect(p) {
        Diag.log("previewOpen start card=${p.card} page=$page shot=${p.shot.width}x${p.shot.height}")
        p.firstFrame.await()
        if (b.currentTab !== p.tab || ui.previewOpen !== p) return@LaunchedEffect
        Diag.log("previewOpen first copy frame +${android.os.SystemClock.uptimeMillis() - p.t0}ms")
        p.copyReady = true
        p.onCopyReady()
        withFrameNanos { }   // source/hole changes settle at zero progress before motion starts
        val started = android.os.SystemClock.uptimeMillis()
        var previous = started
        var maxGap = 0L
        var quartile = 25
        // Easing (user 2026-12-10 "add easing"): FastOutSlowInEasing (0.4, 0, 0.2, 1), Material's standard curve for growing
        // surfaces and MaterialContainerTransform's fallback. SubEase had 82 % of the growth done by 126 ms of 420, so the
        // card's edges were barely seen moving; this one is at 37 % by 126 ms and 78 % by 210 ms.
        grow.animateTo(1f, tween(PREVIEW_OPEN_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing)) {
            val now = android.os.SystemClock.uptimeMillis()
            maxGap = maxOf(maxGap, now - previous); previous = now
            while (quartile <= 100 && value * 100f >= quartile) {
                Diag.log("previewOpen grow $quartile% elapsed=${now - started}ms maxGap=${maxGap}ms +${now - p.t0}ms")
                quartile += 25
            }
        }
        p.finalFrame.await()
        if (b.currentTab !== p.tab || ui.previewOpen !== p) return@LaunchedEffect
        val paints0 = p.tab.contentPaints
        val loadAt = android.os.SystemClock.uptimeMillis()
        Diag.log("previewOpen load call +${loadAt - p.t0}ms grow=${loadAt - started}ms")
        b.load(p.tab, p.url)
        Diag.log("previewOpen load returned duration=${android.os.SystemClock.uptimeMillis() - loadAt}ms")
        val closeAt = android.os.SystemClock.uptimeMillis()
        p.releasePreview()
        Diag.log("previewOpen preview close duration=${android.os.SystemClock.uptimeMillis() - closeAt}ms")
        // coverEnd — the cover blocks touches, so it must never wait forever. It ends on the first of: contentful paint; the
        // load ending without one (GeckoView architecture doc: onPageStart/onPageStop always come in pairs; a download is
        // answered by onExternalResponse with no new document, so no paint ever comes); PREVIEW_PAINT_REPORT_MS.
        val wasLoading = p.tab.loading
        var sawStart = false
        val why = kotlinx.coroutines.withTimeoutOrNull(PREVIEW_PAINT_REPORT_MS) {
            snapshotFlow { (p.tab.contentPaints > paints0) to p.tab.loading }.first { (painted, loading) ->
                if (loading && !wasLoading) sawStart = true
                painted || (sawStart && !loading)
            }.let { (painted, _) -> if (painted) "painted" else "load ended without paint" }
        } ?: "timeout"
        Diag.log("previewOpen handover $why +${android.os.SystemClock.uptimeMillis() - p.t0}ms")
        withFrameNanos { }   // let the painted target participate in a frame before uncovering it
        if (ui.previewOpen === p) ui.previewOpen = null
    }
    var root by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val dens = LocalDensity.current
    // The retained picture is a cover, so pointer input cannot scroll/click the real page before the painted handover.
    // Back remains handled by Ui.closeTop; bars above this layer keep their existing controls.
    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it.boundsInWindow() }.pointerInput(p) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }) {
        val r = root ?: return@Box
        val f = grow.value
        fun mix(a: Float, z: Float) = a + (z - a) * f
        // pageToBottom — grow to the bottom of the page box, not just the GeckoView's own rectangle (phone log 01:25Z:
        // page=0..2148 px while the screen goes lower; user video 21:25:56 showed the old page in a strip below the bar)
        val tgt = androidx.compose.ui.geometry.Rect(page.left, page.top, page.right, maxOf(page.bottom, r.bottom))
        val x = mix(p.card.left, tgt.left) - r.left; val y = mix(p.card.top, tgt.top) - r.top
        val w = mix(p.card.width, tgt.width); val h = mix(p.card.height, tgt.height)
        val head = (p.webTop - p.card.top).coerceAtLeast(0f) * (1f - f)      // the domain row collapses as the card grows
        val corner = 24f * (1f - (f / 0.75f).coerceAtMost(1f))
        // growingPreviewCard — the whole white rounded card (domain / "Hide preview" header + the preview's picture) moving
        // from the card's place to the full page, with a soft shadow round its edges that thins as it lands, so the card's
        // borders are seen travelling out to the screen edges together with the picture (user 2026-12-10). At 0 it is
        // pixel-for-pixel the menu's card; the header is squeezed out upward (clipped), not faded.
        Box(Modifier.absoluteOffset { IntOffset(x.toInt(), y.toInt()) }.size(with(dens) { w.toDp() }, with(dens) { h.toDp() })
            .onGloballyPositioned { p.hole = it.boundsInWindow(); p.holeCorner = corner }
            .shadow((14f * (1f - f)).dp, RoundedCornerShape(corner.dp), ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .clip(RoundedCornerShape(corner.dp)).background(p.background)
            .drawWithContent { drawContent(); p.frameDrawn(view, f >= 1f) }) {
            Column(Modifier.fillMaxSize()) {
                // previewHeaderStrip — the card's grey domain + "Hide preview" row, collapsing to 0 height as the card grows
                Box(Modifier.fillMaxWidth().height(with(dens) { head.toDp() }).clipToBounds().background(Color.White)) {
                    Row(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Bottom, unbounded = true).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(p.host, fontSize = 12.sp, color = Ios.Secondary, modifier = Modifier.weight(1f))
                        Text("Hide preview", fontSize = 12.sp, color = Ios.Secondary)
                    }
                }
                Image(p.shot, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
            }
        }
    }
}

/** extActionRow — one add-on button in the Page Menu "Extensions" section: the add-on's own icon (22 dp, from
 *  WebExtension.Action.icon, puzzle piece until it loads), its title, and its badge as a small red capsule on the right
 *  (the add-on's own badge colours when it sets them). Greyed when the add-on disabled its button for now. */
@Composable
private fun ExtActionRow(ext: org.mozilla.geckoview.WebExtension, action: org.mozilla.geckoview.WebExtension.Action, onClick: () -> Unit) {
    val dens = LocalDensity.current
    var icon by remember(action) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(action) {
        val px = with(dens) { 22.dp.roundToPx() }
        action.icon?.getBitmap(px)?.accept({ bmp -> if (bmp != null) icon = bmp.asImageBitmap() }, { e -> Diag.log("ext icon ${ext.id}: $e") })
    }
    val enabled = action.enabled != false
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).iosPressRow(enabled, onClick).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val ic = icon
        if (ic != null) Image(ic, null, Modifier.size(22.dp)) else Icon(Icons.Outlined.Extension, null, Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(action.title ?: ext.metaData.name ?: ext.id, Modifier.weight(1f).padding(vertical = 8.dp),
            style = TextStyle(fontSize = 17.sp, color = if (enabled) Color.Black else Ios.Disabled), maxLines = 2)
        val badge = action.badgeText
        if (!badge.isNullOrEmpty()) Box(Modifier.clip(CircleShape).background(action.badgeBackgroundColor?.let { Color(it) } ?: Ios.Red)
            .padding(horizontal = 7.dp, vertical = 2.dp)) {
            Text(badge, style = TextStyle(fontSize = 13.sp, color = action.badgeTextColor?.let { Color(it) } ?: Color.White, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** extensionPopupSheet — an add-on's popup (its button in the Page Menu) or its options page (Settings > Extensions >
 *  Extension Settings): white sheet with rounded top corners sliding up over a light dim, title centred + blue "Done" on
 *  the right, the add-on's page underneath (GeckoView, TextureView backend so it slides with the sheet). The page can close
 *  itself (window.close -> onCloseRequest). Closing the sheet closes its GeckoSession. Phone UNVERIFIED (compile-checked);
 *  Diag "ext popup ..." lines show each open. */
@Composable
fun ExtensionPopupSheet(ui: Ui, title: String, session: GeckoSession) {
    DisposableEffect(session) {
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(s: GeckoSession) { if (ui.extPopup?.second === session) ui.extPopup = null }
        }
        onDispose { runCatching { session.close() } }
    }
    Scrim(Color(0x33000000)) { ui.extPopup = null }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
        Column(Modifier.sheet().fillMaxWidth().fillMaxHeight(0.66f).clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(Color.White)) {
            Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)) {
                Text(title, Modifier.align(Alignment.Center).padding(horizontal = 64.dp), maxLines = 1,
                    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                Text("Done", Modifier.align(Alignment.CenterEnd).clickable { ui.extPopup = null },
                    style = TextStyle(fontSize = 17.sp, color = Ios.Blue, fontWeight = FontWeight.SemiBold))
            }
            AndroidView({ GeckoView(it).apply { setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW); setSession(session) } },
                Modifier.fillMaxSize().navigationBarsPadding())
        }
    }
}
