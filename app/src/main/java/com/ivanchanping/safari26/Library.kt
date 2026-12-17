package com.ivanchanping.safari26

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

/**
 * Library.kt — Bookmarks library + Add Bookmark, rebuilt from the iOS 26.5 capture (NOTES.md 0165-0168, 0302-0319):
 *  - LibrarySheet: ••• + X circles top-right; 3-segment pill (open book = Bookmarks | glasses = Reading List | clock = History).
 *    Bookmarks: "Recently Saved >" card, "Folders" (Favorites ★ + user folders, with counts) → folder page; rows long-press →
 *    Copy / Open in New Tab / Open in Tab Group > / Edit / Delete. ••• menu: Sort By, Show Folders on Top, Large/Compact, New Folder.
 *  - AddBookmarkSheet: round X, "Add Bookmark", blue "Save" pill; card with favicon + title field + URL; "Location" list.
 */
@Composable
fun LibrarySheet(b: Browser, ui: Ui) {
    var seg by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sortMode by remember { mutableIntStateOf(0) }   // 0 None, 1 Date Added, 2 Name, 3 Address (iOS Sort By submenu, capture 0674)
    var sortOpen by remember { mutableStateOf(false) }
    // selectMode — iOS "Select Bookmarks" (capture 0677-0678): circles on bookmark rows, top-left round button = New Folder
    // (nothing picked) or red trash (something picked), top-right blue ✓ ends it; folder rows lose count + chevron.
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<Long>() }
    Box(Modifier.fillMaxSize().scrimFade()) { Scrim(Color(0x33000000)) { ui.library = false } }   // dim fades, sheet only slides
    Column(Modifier.sheet().fillMaxSize().statusBarsPadding().padding(top = 10.dp).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Ios.PageBg)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (selecting) CircleButton(if (selected.isEmpty()) Icons.Outlined.CreateNewFolder else Icons.Outlined.Delete,
                if (selected.isEmpty()) "New Folder" else "Delete", size = 44.dp, tint = if (selected.isEmpty()) Color.Black else Ios.Red) {
                if (selected.isEmpty()) ui.alert = AlertSpec("New Folder", null) { b.addFolder(it) }
                else { b.bookmarks.filter { it.id in selected }.forEach { b.deleteBookmark(it) }; selected.clear() }
            }
            else if (folder != null) CircleButton(Icons.AutoMirrored.Filled.ArrowBackIos, "Back", size = 44.dp) { folder = null }
            Text(folder ?: "", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            if (selecting) CircleButton(Icons.Filled.Check, "Done", size = 44.dp, fill = Ios.Blue, tint = Color.White) { selecting = false; selected.clear() }
            else Box {
                CircleButton(Icons.Filled.MoreHoriz, "More", size = 44.dp) { menu = true; sortOpen = false }
                // libraryMoreMenu — iOS capture (run 48164766585 clip 4055 / NOTES 0307-0314): white glass menu dropping from the
                // •••, three groups split by hairlines: [Sort By (grey current value under it) >, ✓ Show Folders on Top],
                // [Large, ✓ Compact], [New Folder]. Left column holds the check, then an icon, then the title.
                // iOS also has "Select Bookmarks" and a Sort By submenu; neither was opened in a capture yet, so they are not built.
                AnimatedPopup(menu, { c -> androidx.compose.ui.window.Popup(alignment = Alignment.TopEnd, offset = androidx.compose.ui.unit.IntOffset(with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }, 0), onDismissRequest = { menu = false },
                    properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
                    val sortNames = listOf("None", "Date Added", "Name", "Address")
                    val sortDim = menuDim(sortOpen, 0.45f)
                    var sortRow by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }   // tapped row y + height
                    androidx.compose.animation.SharedTransitionLayout { Box {
                        GlassPanel(Modifier.padding(horizontal = 8.dp).width(250.dp).pop(androidx.compose.ui.graphics.TransformOrigin(0.85f, 0f)), contentAlpha = { sortDim }, radius = 26.dp) {
                            Box(Modifier.onGloballyPositioned { c -> sortRow = androidx.compose.ui.geometry.Offset(c.positionInParent().y, c.size.height.toFloat()) }) { SubMenuRow(sortOpen, "sort", 26.dp) { LibMenuRow("Sort By", Icons.Outlined.SwapVert, sub = sortNames[sortMode], chevron = true) { sortOpen = true } } }
                            LibMenuRow("Show Folders on Top", Icons.Outlined.Folder, checked = b.foldersOnTop) { b.foldersOnTop = !b.foldersOnTop; b.save() }
                            LibMenuDivider()
                            LibMenuRow("Large", Icons.Outlined.ViewAgenda, checked = !b.compactRows) { b.compactRows = false; b.save() }
                            LibMenuRow("Compact", Icons.AutoMirrored.Outlined.List, checked = b.compactRows) { b.compactRows = true; b.save() }
                            LibMenuDivider()
                            LibMenuRow("New Folder", Icons.Outlined.CreateNewFolder) { menu = false; ui.alert = AlertSpec("New Folder", null) { b.addFolder(it) } }
                            LibMenuRow("Select Bookmarks", Icons.Outlined.CheckCircle) { menu = false; selecting = true; selected.clear() }
                            Spacer(Modifier.height(6.dp))
                        }
                        // sortSubmenu — second glass panel stacked over the first (capture 0674): header ⇅ Sort By / current +
                        // chevron-down (tap folds it back), hairline, ✓ None / Date Added / Name / Address.
                        SubMenu(sortOpen, "sort", top = with(androidx.compose.ui.platform.LocalDensity.current) { sortRow.x.toDp() }, radius = 26.dp) { p ->
                            LibMenuRow("Sort By", Icons.Outlined.SwapVert, sub = sortNames[sortMode], chevronRot = 90f * p) { sortOpen = false }
                            LibMenuDivider()
                            sortNames.forEachIndexed { i, n -> LibMenuRow(n, null, checked = sortMode == i) { sortMode = i; sortOpen = false; menu = false } }
                            Spacer(Modifier.height(6.dp))
                        }
                    } }
                }
            }
            if (!selecting) CircleButton(Icons.Filled.Close, "Close", size = 44.dp) { ui.library = false }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            if (folder == null) {
                if (seg == 0) b.bookmarks.lastOrNull()?.let { last ->
                    Row(Modifier.padding(start = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recently Saved", style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    }
                    // recentlySavedCard — large white card: favicon tile, title, domain, folder
                    Column(Modifier.padding(horizontal = 16.dp).width(170.dp).clip(RoundedCornerShape(20.dp)).background(Ios.Card)
                        .clickable { open(b, ui, last.url) }.padding(12.dp)) {
                        Box(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(12.dp)).background(Ios.Fill), contentAlignment = Alignment.Center) { LetterIcon(last.url, 44.dp, 10.dp) }
                        Spacer(Modifier.height(8.dp))
                        Text(last.title, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(hostOf(last.url), style = TextStyle(fontSize = 12.sp, color = Ios.Secondary), maxLines = 1)
                    }
                }
                // segmentedPill — book | glasses | clock
                Row(Modifier.padding(16.dp).fillMaxWidth().height(40.dp).clip(CircleShape).background(Ios.Fill).padding(3.dp)) {
                    listOf(Icons.AutoMirrored.Outlined.MenuBook, Icons.Outlined.Visibility, Icons.Outlined.History).forEachIndexed { i, ic ->
                        Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(if (seg == i) Color.White else Color.Transparent).clickable { seg = i },
                            contentAlignment = Alignment.Center) { Icon(ic, null, Modifier.size(20.dp)) }
                    }
                }
            }
            when {
                folder != null -> {
                    val items = b.bookmarks.filter { it.folder == folder }.let { sortBookmarks(it, sortMode) }
                    SectionHeader("Bookmarks")
                    WhiteGroup { if (items.isEmpty()) MenuRow("No Bookmarks", enabled = false) {} ; items.forEach { bm -> BookmarkRow(b, ui, bm, sel = if (selecting) bm.id in selected else null) { if (bm.id in selected) selected.remove(bm.id) else selected.add(bm.id) } } }
                }
                seg == 0 -> {
                    val loose = b.bookmarks.filter { it.folder.isBlank() }.let { sortBookmarks(it, sortMode) }
                    val folders: @Composable () -> Unit = {
                        SectionHeader("Folders")
                        WhiteGroup {
                            (listOf(FOLDER_FAVORITES) + b.folders).forEachIndexed { i, f ->
                                if (i > 0) MenuDivider()
                                MenuRow(f, if (f == FOLDER_FAVORITES) Icons.Filled.Star else Icons.Outlined.Folder, color = if (f == FOLDER_FAVORITES) Ios.Blue else Color.Black, trailing = {
                                    if (!selecting) { Text("${b.bookmarks.count { it.folder == f }}", color = Ios.Secondary); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Ios.Secondary) }
                                }) { if (!selecting) folder = f }
                            }
                        }
                    }
                    if (b.foldersOnTop) folders()
                    if (loose.isNotEmpty()) { SectionHeader("Bookmarks"); WhiteGroup { loose.forEach { bm -> BookmarkRow(b, ui, bm, sel = if (selecting) bm.id in selected else null) { if (bm.id in selected) selected.remove(bm.id) else selected.add(bm.id) } } } }
                    if (!b.foldersOnTop) folders()
                }
                seg == 1 -> {
                    SectionHeader("Reading List")
                    WhiteGroup { if (b.readingList.isEmpty()) MenuRow("Add pages with “Add to Reading List”", enabled = false) {}; b.readingList.forEach { BookmarkRow(b, ui, it, reading = true) } }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader("History"); Spacer(Modifier.weight(1f))
                        Text("Clear", color = Ios.Blue, fontSize = 17.sp, modifier = Modifier.padding(end = 24.dp, top = 14.dp).clickable { ui.clearHistory = true })
                    }
                    WhiteGroup {
                        b.history.filter { it.profile == b.profile }.take(200).forEach { v ->
                            MenuRow(v.title.ifBlank { hostOf(v.url) }, subtitle = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(v.time)),
                                trailing = { LetterIcon(v.url, 22.dp, 5.dp) }) { open(b, ui, v.url) }
                        }
                    }
                }
            }
        }
    }
}

/** openOffline — no connection and an offline copy exists: show the saved PDF in the phone's PDF viewer. */
private fun openOffline(b: Browser, bm: Bookmark) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(b.ctx, b.ctx.packageName + ".fileprovider", b.offlineFile(bm.id))
        b.ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        Diag.log("offline open ${bm.id}")
    }.onFailure { Diag.log("offline open failed ${bm.id}: $it"); b.onToast?.invoke("No app can open the saved copy") }
}

private fun open(b: Browser, ui: Ui, url: String) {
    val t = b.currentTab
    if (t != null && t.url == null) b.load(t, url) else b.newTab(if (b.space == SPACE_PRIVATE) SPACE_PRIVATE else b.space, url)
    ui.library = false
}

/** bookmarkRow — favicon + title; tap opens, long-press opens Copy / Open in New Tab / Open in Tab Group / Edit / Delete. */
@Composable
private fun BookmarkRow(b: Browser, ui: Ui, bm: Bookmark, reading: Boolean = false, sel: Boolean? = null, onToggle: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().heightIn(min = if (b.compactRows) 50.dp else 64.dp)
            .background(if (sel == true) Color(0x1F000000) else Color.Transparent)
            .combinedClickable(onClick = { if (sel != null) onToggle() else if (reading && !b.isOnline() && b.offlineFile(bm.id).exists()) openOffline(b, bm) else open(b, ui, bm.url) }, onLongClick = if (sel != null) null else ({
                // bookmark rows: the same live-preview + glass menu as iOS (clip 4107: Copy | Open in New Tab, Open in Tab Group |
                // Edit, Delete — no Share); Reading List rows keep their own small menu
                val t = b.currentTab
                if (!reading && t != null) ui.link = LinkSpec(t, bm.url, bm.title, false, bm, shareRow = false) else menu = true
            })).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (sel != null) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (sel) Ios.Blue else Color.Transparent)
                    .then(if (sel) Modifier else Modifier.border(1.5.dp, Ios.Disabled, CircleShape)), contentAlignment = Alignment.Center) {
                    if (sel) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = Color.White)
                }
                Spacer(Modifier.width(14.dp))
            }
            LetterIcon(bm.url, if (b.compactRows) 28.dp else 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(bm.title, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!b.compactRows || reading) Text(hostOf(bm.url), fontSize = 13.sp, color = Ios.Secondary, maxLines = 1)
            }
        }
        // bookmarkPullDown — glass pull-down under the long-pressed row (iOS: icons on the right, red Delete last)
        GlassPullDown(menu, { menu = false; groups = false }, offsetY = 50.dp, width = 250.dp) {
            PullRow("Copy", icon = Icons.Outlined.ContentCopy) { b.copy(bm.url); menu = false }
            PullRow("Open in New Tab", icon = Icons.Outlined.AddBox) {
                b.newTab(if (b.space == SPACE_PRIVATE) b.home else b.space, bm.url); menu = false; ui.library = false
            }
            PullRow("Open in Tab Group", icon = Icons.Outlined.FilterNone) { groups = !groups }
            if (groups) (listOf(b.home) + b.groups.map { it.id }).forEach { s ->
                PullRow("    " + b.spaceName(s)) { b.newTab(s, bm.url); menu = false; ui.library = false }
            }
            if (!reading) PullRow("Edit", icon = Icons.Outlined.Edit) { menu = false; ui.addBookmark = BookmarkDraft(bm.title, bm.url, editing = bm) }
            PullRow("Delete", icon = Icons.Outlined.Delete, color = Ios.Red) { b.deleteBookmark(bm); menu = false }
        }
    }
}

/** addBookmarkSheet — see file header. Location defaults to Favorites (as on iOS). */
@Composable
fun AddBookmarkSheet(b: Browser, ui: Ui, draft: BookmarkDraft) {
    var title by remember { mutableStateOf(draft.title.ifBlank { hostOf(draft.url) }) }
    var url by remember { mutableStateOf(draft.url) }
    var folder by remember { mutableStateOf(draft.editing?.folder?.ifBlank { null } ?: FOLDER_FAVORITES) }
    val fr = remember { FocusRequester() }
    Scrim(Color(0x33000000)) { ui.addBookmark = null }
    Column(Modifier.sheet().fillMaxSize().statusBarsPadding().padding(top = 10.dp).clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).background(Ios.PageBg).imePadding()) {
        Box(Modifier.fillMaxWidth().padding(14.dp)) {
            CircleButton(Icons.Filled.Close, "Cancel", size = 44.dp) { ui.addBookmark = null }
            Text(if (draft.editing != null) "Edit Bookmark" else "Add Bookmark", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
            // saveBluePill — small blue capsule "Save" top-right
            Text("Save", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White),
                modifier = Modifier.align(Alignment.CenterEnd).clip(CircleShape).background(Ios.Blue).clickable {
                    val e = draft.editing
                    if (e != null) b.updateBookmark(e, title, url, folder) else b.addBookmark(title, url, folder)
                    ui.addBookmark = null; ui.toast = "Bookmark saved"
                }.padding(horizontal = 16.dp, vertical = 9.dp))
        }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ios.Card).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LetterIcon(url, 56.dp, 12.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    BasicTextField(title, { title = it }, singleLine = true, textStyle = TextStyle(fontSize = 15.sp), cursorBrush = SolidColor(Ios.Blue),
                        modifier = Modifier.fillMaxWidth().focusRequester(fr))
                    MenuDivider()
                    BasicTextField(url, { url = it }, singleLine = true, textStyle = TextStyle(fontSize = 15.sp, color = Ios.Secondary), cursorBrush = SolidColor(Ios.Blue),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
            SectionHeader("Location")
            WhiteGroup {
                (listOf(FOLDER_FAVORITES) + b.folders + listOf("")).forEachIndexed { i, f ->
                    if (i > 0) MenuDivider()
                    MenuRow(if (f.isBlank()) "Bookmarks" else f, if (f == FOLDER_FAVORITES) Icons.Outlined.StarBorder else Icons.Outlined.Folder,
                        color = if (f == FOLDER_FAVORITES) Ios.Blue else Color.Black,
                        trailing = { if (folder == f) Icon(Icons.Filled.Check, null, tint = Ios.Blue) }) { folder = f }
                }
            }
        }
    }
    LaunchedEffect(Unit) { fr.requestFocus() }
}

/** libMenuRow — one row of the Bookmarks ••• glass menu: check column, icon, title (+ grey sub line), optional chevron. */
@Composable
private fun LibMenuRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, checked: Boolean = false, sub: String? = null,
                       chevron: Boolean = false, chevronRot: Float? = null, onClick: () -> Unit) {
    // iOS clip 4055 (panel x84..333): check centred 27 pt in, icon centred 54 pt, title from 78 pt, 17 pt text, 42 pt rows
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).iosPressRow(onClick = onClick).padding(start = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) { if (checked) Icon(Icons.Filled.Check, null, Modifier.size(15.dp)) }
        Spacer(Modifier.width(8.dp))
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(14.dp)) } else Spacer(Modifier.width(34.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = TextStyle(fontSize = 17.sp))
            if (sub != null) Text(sub, style = TextStyle(fontSize = 13.sp, color = Ios.Secondary))
        }
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = Ios.Secondary)
        if (chevronRot != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp).graphicsLayer { rotationZ = chevronRot })
    }
}

/** libMenuDivider — hairline between Bookmarks-menu groups, inset 46 pt left / 25 pt right like iOS (clip 4055). */
@Composable
private fun LibMenuDivider() {
    androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 46.dp, end = 25.dp, top = 4.dp, bottom = 4.dp), thickness = 0.5.dp, color = Ios.Separator)
}

/** sortBookmarks — iOS Sort By choices: None (as saved), Date Added (newest first), Name, Address. */
private fun sortBookmarks(list: List<Bookmark>, mode: Int): List<Bookmark> = when (mode) {
    1 -> list.sortedByDescending { it.added }
    2 -> list.sortedBy { it.title.lowercase() }
    3 -> list.sortedBy { it.url.substringAfter("://").removePrefix("www.").lowercase() }
    else -> list
}
