package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ProfileUi.kt — Safari Profiles (iOS 26 sim captures 1407 / 1466 / 1475 / 1477, coord/safari-sim-20261207/NOTES.md).
 *  - profileIcons / profileColors: the 5 icon choices (person-badge, graduation cap, briefcase, hammer + Personal's person)
 *    and colour choices (default half dark/half white, cyan, purple, peach) shown in the New Profile sheet.
 *  - ProfilePill: top-centre glass pill in the tab overview "[icon] Name ⌄"; tap opens a glass pull-down listing every
 *    profile (✓ on the current one, its icon, its name); picking one switches profile (Browser.switchProfile).
 *  - ProfileEditPage: Settings page for New Profile / an existing profile: "Name and Icon" group (name field, icon row,
 *    colour row) and "Settings" group (Open New Tabs: On Start Page); blue Create / Done pill; red Delete Profile.
 * What a profile separates (Browser): its own tabs (tab space "p:<id>"), its own cookies / storage / cache (GeckoView
 * contextId = profile id), its own History. Tab Groups, Bookmarks and Recently Closed are still shared (iOS keeps
 * Favorites per profile; not built yet). Differences from iOS: New Profile is a Settings page, not a sheet; the Start
 * Page does not show the profile icon pattern yet. Status: compile-checked; not seen on a phone.
 */
val profileIcons = listOf(Icons.Filled.Person, Icons.Filled.Badge, Icons.Filled.School, Icons.Filled.Work, Icons.Filled.Build)
val profileColors = listOf(Color.Unspecified, Color(0xFF4FC8E8), Color(0xFFCF5CF5), Color(0xFFF8A57D))

/** profilePill — glass capsule "[icon] Name ⌄" (iOS 1477) with the profile pull-down under it (iOS 1475). */
@Composable
fun ProfilePill(b: Browser) {
    var open by remember { mutableStateOf(false) }
    val cur = b.profiles.firstOrNull { it.id == b.profile } ?: b.profiles.firstOrNull() ?: return
    Box {
        Row(Modifier.height(40.dp).clip(CircleShape).background(Ios.Glass).clickable { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(profileIcons.getOrElse(cur.icon) { profileIcons[1] }, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(cur.name, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = Color(0xFF6E6E73))
        }
        GlassPullDown(open, { open = false }, alignment = Alignment.TopCenter, offsetY = 0.dp, width = 260.dp) {
            b.profiles.forEach { p ->
                // profileRow — 48 dp: ✓ column, profile icon, name (iOS 1475)
                Row(Modifier.fillMaxWidth().height(52.dp).iosPressRow { open = false; b.switchProfile(p.id) }.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(26.dp)) { if (p.id == b.profile) Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                    Icon(profileIcons.getOrElse(p.icon) { profileIcons[1] }, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(p.name, fontSize = 17.sp)
                }
            }
        }
    }
}

/** profileEditPage — Settings > New Profile / a profile (iOS 1407 layout). [p] null = new profile. */
@Composable
fun ProfileEditPage(b: Browser, ui: Ui, p: Profile?, done: () -> Unit) {
    var name by remember(p) { mutableStateOf(p?.name ?: "") }
    var icon by remember(p) { mutableIntStateOf(p?.icon ?: 1) }
    var color by remember(p) { mutableIntStateOf(p?.color ?: 0) }
    val personal = p != null && p.id.isEmpty()
    Text("Name and Icon", style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 36.dp, top = 22.dp, bottom = 8.dp))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ios.Card)) {
        // nameField — placeholder "Name"
        BasicTextField(name, { name = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
            decorationBox = { inner -> Box { if (name.isEmpty()) Text("Name", fontSize = 17.sp, color = Color(0xFFC4C4C6)); inner() } },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp))
        androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 20.dp), thickness = 0.5.dp, color = Ios.Separator)
        // iconRow — 5 round choices; chosen = blue ring + light blue fill, blue glyph
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            profileIcons.forEachIndexed { i, ic ->
                if (personal || i > 0) Box(Modifier.size(50.dp).clip(CircleShape)
                    .then(if (icon == i) Modifier.background(Color(0xFFE5F1FF)).border(3.dp, Ios.Blue, CircleShape) else Modifier)
                    .clickable { icon = i }, contentAlignment = Alignment.Center) {
                    Icon(ic, null, Modifier.size(26.dp), tint = if (icon == i) Ios.Blue else Color(0xFF8E8E93))
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 20.dp), thickness = 0.5.dp, color = Ios.Separator)
        // colourRow — default = half dark / half white disc; then cyan, purple, peach; chosen has a blue ring
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            profileColors.forEachIndexed { i, c ->
                Box(Modifier.size(50.dp).clip(CircleShape).then(if (color == i) Modifier.border(3.dp, Ios.Blue, CircleShape) else Modifier)
                    .clickable { color = i }.padding(6.dp).clip(CircleShape)
                    .background(if (c == Color.Unspecified) Brush.linearGradient(0.5f to Color(0xFF4A4A4A), 0.5f to Color(0xFFF2F2F2)) else Brush.linearGradient(listOf(c, c))))
            }
        }
    }
    Text("Settings", style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 36.dp, top = 22.dp, bottom = 8.dp))
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Ios.Card).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text("Open New Tabs", fontSize = 17.sp, modifier = Modifier.weight(1f))
        Text("On Start Page", fontSize = 17.sp, color = Ios.Secondary)
    }
    Spacer(Modifier.height(24.dp))
    BluePill(if (p == null) "Create Profile" else "Done", Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        val n = name.trim()
        if (n.isEmpty()) { ui.toast = "Enter a name"; return@BluePill }
        if (p == null) b.addProfile(n, icon, color) else { p.name = n; p.icon = icon; p.color = color; b.saveProfiles() }
        done()
    }
    if (p != null && !personal) {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Ios.Card)
            .clickable {
                ui.confirm = ConfirmSpec("Delete “${p.name}”?", "Its tabs, history, cookies and website data will be deleted.", "Delete", destructive = true) {
                    b.deleteProfile(p); done()
                }
            }, contentAlignment = Alignment.Center) { Text("Delete Profile", fontSize = 17.sp, color = Ios.Red) }
    }
}
