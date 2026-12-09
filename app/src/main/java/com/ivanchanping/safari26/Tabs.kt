package com.ivanchanping.safari26

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
private val overviewBg = Brush.verticalGradient(listOf(Color(0xFFDDE7F6), Color(0xFFE8EEF8), Color(0xFFD6E2F3)))

fun enterSpace(b: Browser, ui: Ui, s: String, unlockPrivate: (() -> Unit) -> Unit, then: () -> Unit = {}) {
    if (s != SPACE_PRIVATE) { b.space = s; then(); return }
    if (!b.privateIntroSeen) { ui.privateIntro = true; return }
    if (b.lockPrivate && !b.privateUnlocked) unlockPrivate { b.privateUnlocked = true; b.space = SPACE_PRIVATE; then() }
    else { b.space = SPACE_PRIVATE; then() }
}

@Composable
fun TabOverview(b: Browser, ui: Ui, unlockPrivate: (() -> Unit) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var arrange by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    var query by remember { mutableStateOf("") }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val list = b.tabsIn(b.space).filter { query.isBlank() || it.title.contains(query, true) || (it.url ?: "").contains(query, true) }
    val title = when (b.space) { SPACE_DEFAULT -> null; SPACE_PRIVATE -> null; else -> b.groupName(b.space) }
    Box(Modifier.zoom().fillMaxSize().background(if (b.space == SPACE_PRIVATE) Brush.verticalGradient(listOf(Color(0xFF2C2C30), Color(0xFF1C1C1E))) else overviewBg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    CircleButton(Icons.Filled.MoreHoriz, "More", size = 44.dp) { menu = true }
                    // overviewMoreMenu
                    DropdownMenu(menu, { menu = false; arrange = false }) {
                        DropdownMenuItem(text = { Text("Manage Tab Groups") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.List, null) }, onClick = { menu = false; ui.manageGroups = true })
                        DropdownMenuItem(text = { Text("Select Tabs") }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) }, onClick = { menu = false; selecting = true; selected.clear() })
                        if (title != null) DropdownMenuItem(text = { Text("Rename Tab Group") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = {
                            menu = false; val id = b.space
                            ui.alert = AlertSpec("Rename Tab Group", null, initial = title) { b.renameGroup(id, it) }
                        })
                        DropdownMenuItem(text = { Text("Arrange Tabs By") }, leadingIcon = { Icon(Icons.Outlined.SwapVert, null) },
                            trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }, onClick = { arrange = !arrange })
                        if (arrange) {
                            DropdownMenuItem(text = { Text("    Arrange Tabs By Title") }, onClick = { b.arrange(true); menu = false; arrange = false })
                            DropdownMenuItem(text = { Text("    Arrange Tabs By Website") }, onClick = { b.arrange(false); menu = false; arrange = false })
                        }
                        val urls = list.mapNotNull { it.url }
                        DropdownMenuItem(text = { Text("Copy ${urls.size} Links") }, leadingIcon = { Icon(Icons.Outlined.Link, null) }, onClick = {
                            menu = false; b.copy(urls.joinToString("\n")); ui.toast = "Copied ${urls.size} links"
                        })
                        DropdownMenuItem(text = { Text("Add Bookmarks for ${urls.size} Tabs") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) }, onClick = {
                            menu = false; val folder = title ?: "Tabs"; b.addFolder(folder)
                            list.filter { it.url != null }.forEach { b.addBookmark(it.title, it.url!!, folder) }; ui.toast = "Added ${urls.size} bookmarks to “$folder”"
                        })
                    }
                }
                Spacer(Modifier.weight(1f))
                if (searching) {
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
                        modifier = Modifier.weight(4f).height(40.dp).clip(CircleShape).background(Ios.Glass).padding(horizontal = 14.dp, vertical = 9.dp))
                    Spacer(Modifier.width(8.dp))
                    CircleButton(Icons.Filled.Close, "Close search", size = 44.dp) { searching = false; query = "" }
                } else CircleButton(Icons.Filled.Search, "Search Tabs", size = 44.dp) { searching = true }
            }
            if (title != null) Text(title, style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 8.dp))
            if (b.space == SPACE_PRIVATE && list.isEmpty()) Box(Modifier.weight(1f)) { PrivateEmptyBody() }
            else LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f).padding(horizontal = 10.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
                items(list, key = { it.id }) { t ->
                    TabCard(b, t, current = t === b.currentTab, selected = if (selecting) t.id in selected else null) {
                        if (selecting) { if (t.id in selected) selected.remove(t.id) else selected.add(t.id) } else { b.select(t); ui.overview = false }
                    }
                }
            }
        }
        // selectBar — Select Tabs mode: "Done" + red "Close N Tabs"
        if (selecting) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BluePill("Done", Modifier.weight(1f), color = Ios.Glass, textColor = Color.Black) { selecting = false; selected.clear() }
            BluePill(if (selected.isEmpty()) "Close Tabs" else "Close ${selected.size} Tab${if (selected.size == 1) "" else "s"}", Modifier.weight(1f), color = Ios.Red) {
                b.tabs.filter { it.id in selected }.forEach { b.closeTab(it) }; selected.clear(); selecting = false
            }
        } else
        // overviewBottomBar — [+] [segmented space pill] [blue ✓]
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircleButton(Icons.Filled.Add, "New Tab") { b.newTab(b.space, null); ui.overview = false }
            Row(Modifier.weight(1f).height(48.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(Ios.Glass).horizontalScroll(rememberScrollState()).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                (listOf(SPACE_PRIVATE, SPACE_DEFAULT) + b.groups.map { it.id }).forEach { s ->
                    val sel = s == b.space
                    Box(Modifier.fillMaxHeight().clip(CircleShape).background(if (sel) Color.White else Color.Transparent)
                        .clickable { enterSpace(b, ui, s, unlockPrivate) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                        Text(b.spaceName(s), style = TextStyle(fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, color = if (sel) Color.Black else Ios.Secondary))
                    }
                }
            }
            CircleButton(Icons.Filled.Check, "Done", fill = Ios.Blue, tint = Color.White) {
                if (b.currentTab == null) b.newTab(b.space, null)
                ui.overview = false
            }
        }
    }
}

/** tabCard — white rounded card: page thumbnail (or Start Page placeholder), close (x) top-right, favicon + title caption below. */
@Composable
private fun TabCard(b: Browser, t: Tab, current: Boolean, selected: Boolean? = null, onOpen: () -> Unit) {
    Column(Modifier.padding(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.72f).shadow(if (current) 10.dp else 4.dp, RoundedCornerShape(22.dp))
            .clip(RoundedCornerShape(22.dp)).background(Color.White).clickable(onClick = onOpen)) {
            val th = t.thumb
            when {
                th != null -> Image(th, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                t.url == null -> Column(Modifier.fillMaxSize().background(Ios.PageBg).padding(12.dp)) {
                    Text("Start Page", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold)); Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(8.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFF2B58A), Color(0xFF8FB0EE), Color(0xFFE59BA6)))))
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LetterIcon(t.url ?: "", 44.dp, 10.dp) }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Color(0x33000000)).clickable { b.closeTab(t) },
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
        GlassPanel(Modifier.sheet().fillMaxWidth().padding(8.dp).navigationBarsPadding(), radius = 34.dp) {
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                if (edit) CircleButton(Icons.Filled.Check, "Done Editing", size = 40.dp) { edit = false }
                else Text("Edit", style = TextStyle(fontSize = 17.sp), modifier = Modifier.align(Alignment.CenterStart).clickable { edit = true }.padding(8.dp))
                Text("Tab Groups", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
                CircleButton(Icons.Filled.Check, "Done", size = 40.dp, fill = Ios.Blue, tint = Color.White, modifier = Modifier.align(Alignment.CenterEnd)) { ui.manageGroups = false }
            }
            Column(Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp)).background(Color(0x0D000000))) {
                GroupRow(b.spaceName(SPACE_DEFAULT), Icons.Outlined.PhoneAndroid, b.space == SPACE_DEFAULT, null) {
                    if (!edit) { enterSpace(b, ui, SPACE_DEFAULT, unlockPrivate); ui.manageGroups = false }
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
                MenuRow("New Empty Tab Group", Icons.Filled.Add, color = Ios.Blue) {
                    ui.alert = AlertSpec("New Tab Group", null) { name -> val g = b.createGroup(name); b.newTab(g.id, null); ui.manageGroups = false; ui.overview = false }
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
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem(text = { Text("Copy Links") }, leadingIcon = { Icon(Icons.Outlined.Link, null) }, onClick = {
                    more = false; b.copy(b.tabsIn(editGroup.id).mapNotNull { it.url }.joinToString("\n")); ui.toast = "Links copied"
                })
                DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = {
                    more = false; ui.alert = AlertSpec("Rename Tab Group", null, initial = editGroup.name) { b.renameGroup(editGroup.id, it) }
                })
                DropdownMenuItem(text = { Text("Delete", color = Ios.Red) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = Ios.Red) }, onClick = {
                    more = false; b.deleteGroup(editGroup.id)
                })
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
            Icon(Icons.Outlined.FrontHand, null, Modifier.size(64.dp), tint = Color.White)
            Spacer(Modifier.height(18.dp))
            Text("Locked Private Browsing", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White))
            Spacer(Modifier.height(12.dp))
            listOf(
                "Private Browsing will lock when you leave Safari, leave Private Browsing, or lock your phone.",
                "You can unlock Private Browsing with your fingerprint, face or screen lock.",
                "You can change this later in Settings."
            ).forEach { Text(it, style = TextStyle(fontSize = 15.sp, color = Color(0xFFD1D1D6), textAlign = TextAlign.Center), modifier = Modifier.padding(bottom = 10.dp)) }
            Spacer(Modifier.weight(1f, fill = false).height(24.dp))
            BluePill("Turn On Locked Private Browsing", Modifier.fillMaxWidth()) { finish(true) }
            Spacer(Modifier.height(10.dp))
            BluePill("Not Now", Modifier.fillMaxWidth(), color = Color(0xFF2C2C2E)) { finish(false) }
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
