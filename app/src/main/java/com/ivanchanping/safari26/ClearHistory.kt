package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.mozilla.geckoview.StorageController
import java.time.LocalDate
import java.time.ZoneId

/**
 * clearHistorySheet — iOS 26 Safari "Clear History" sheet (iOS sim capture 0064-0065, coord/safari-sim-20261207/NOTES.md):
 * a rounded sheet rising from the bottom with "Clear History" centred and a round ✕ on the right; "Clear Timeframe" group
 * (Last hour ✓ by default, Today, Today and yesterday, All history; blue check on the chosen row); "Additional Options"
 * group with a "Close All Tabs" switch and the footer "This will close your N tab(s)."; a full-width red "Clear History"
 * pill at the bottom.
 *
 * Opened from History's "Clear" (Library.kt) and Settings > "Clear History and Website Data" (Settings.kt) via
 * Ui.clearHistory. What it clears: the visits inside the chosen timeframe, plus cookies / site data / caches of every site
 * visited in that window (GeckoView StorageController.clearDataFromHost — GeckoView has no time-range clear, checked with
 * javap on GV 162 and Mozilla bug 1489669); "All history" clears all website data (ClearFlags.ALL). Close All Tabs closes
 * every normal (non-private) tab the same way the tab overview's Close All does (Browser.closeTab).
 * Status: compile-checked; not yet seen on a phone.
 */
@Composable
fun ClearHistorySheet(b: Browser, ui: Ui) {
    val ranges = listOf("Last hour", "Today", "Today and yesterday", "All history")
    var range by remember { mutableIntStateOf(0) }
    var closeTabs by remember { mutableStateOf(false) }
    val tabCount = b.tabs.count { !it.private }
    Scrim(Color(0x33000000)) { ui.clearHistory = false }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.BottomCenter).sheet().navigationBarsPadding().padding(8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(40.dp)).background(Ios.PageBg).padding(bottom = 16.dp)) {
            // header: centred title, round ✕ on the right
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                Text("Clear History", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold), modifier = Modifier.align(Alignment.Center))
                CircleButton(Icons.Filled.Close, "Close", Modifier.align(Alignment.CenterEnd), size = 44.dp) { ui.clearHistory = false }
            }
            SectionHeader("Clear Timeframe")
            WhiteGroup {
                ranges.forEachIndexed { i, r ->
                    MenuRow(r, trailing = { if (range == i) Icon(Icons.Filled.Check, null, Modifier.size(22.dp), tint = Ios.Blue) }) { range = i }
                    if (i < ranges.lastIndex) MenuDivider()
                }
            }
            SectionHeader("Additional Options")
            WhiteGroup {
                MenuRow("Close All Tabs", trailing = { IosToggle(closeTabs) { closeTabs = it } }) { closeTabs = !closeTabs }
            }
            Text("This will close your $tabCount tab${if (tabCount == 1) "" else "s"}.",
                style = TextStyle(fontSize = 13.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 32.dp, top = 8.dp))
            // clearHistoryRedPill — full-width red capsule at the bottom
            BluePill("Clear History", Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp).fillMaxWidth(), color = Ios.Red) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val from = when (range) {
                    0 -> System.currentTimeMillis() - 60 * 60 * 1000L
                    1 -> today.atStartOfDay(zone).toInstant().toEpochMilli()
                    2 -> today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                    else -> Long.MIN_VALUE
                }
                val gone = b.history.filter { it.time >= from && it.profile == b.profile }
                b.history.removeAll(gone)
                val sc = b.runtime.storageController
                if (range == ranges.lastIndex && b.profile.isNotEmpty()) sc.clearDataForSessionContext(b.profile)
                else if (range == ranges.lastIndex) sc.clearData(StorageController.ClearFlags.ALL)
                else gone.mapNotNull { android.net.Uri.parse(it.url).host }.distinct()
                    .forEach { sc.clearDataFromHost(it, StorageController.ClearFlags.ALL) }
                if (closeTabs) b.tabs.filter { !it.private }.toList().forEach { b.closeTab(it) }
                b.save()
                Diag.log("clearHistory range=${ranges[range]} visits=${gone.size} closeTabs=$closeTabs")
                ui.clearHistory = false
                ui.toast = "History cleared"
            }
        }
    }
}
