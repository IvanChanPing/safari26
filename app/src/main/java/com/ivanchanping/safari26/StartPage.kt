package com.ivanchanping.safari26

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * StartPage — iOS 26.5 Safari start page (fresh install, iPhone 17 Pro, light), rebuilt from the captured reference:
 * coord/safari-sim-20261207/SPEC/START_PAGE.md (screenshot + accessibility tree, run 47819071593).
 * Layout values are the iOS point frames used 1:1 as dp. Colours are pixel samples from that screenshot.
 * Known deviations: system font instead of SF Pro; the onboarding illustration is our own drawing (Apple's art is
 * not copied); corner radii are estimated from the image.
 */
private object SafariColors {
    val PageBg = Color(0xFFF3F2F8)
    val Card = Color(0xFFFFFFFF)
    val Blue = Color(0xFF0088FE)
    val CloseCircle = Color(0xFF89888D)
    val Secondary = Color(0xFF818183)
    val Placeholder = Color(0xFF68676C)
    val ChevronDisabled = Color(0xFFBDBCC1)
    val BarFill = Color(0xFFFBFAFF)
}

/**
 * Start Page (v0.2): onboarding card (closes for good) · Favorites tiles (bookmarks in the Favorites folder) ·
 * Privacy Report (real 7-day tracker count from GeckoView content blocking) · Recently Closed Tabs (+ Clear All) · Edit pill.
 * Private variant: dark rounded "Private Browsing" explainer card on top, private wording in the Privacy Report.
 * The bottom bar is drawn by BrowserScreen.
 */
@Composable
fun StartPage(b: Browser, private: Boolean, onOpen: (String) -> Unit, onCustomize: () -> Unit, topInset: androidx.compose.ui.unit.Dp,
              onLongPress: ((Bookmark) -> Unit)? = null) {
    val ink = if (private) Color.White else Color.Black
    val card = if (private) Color(0xFF2C2C2E) else SafariColors.Card
    Box(Modifier.fillMaxSize().background(if (private) Color(0xFF1C1C1E) else SafariColors.PageBg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .statusBarsPadding().padding(top = topInset).padding(horizontal = 16.dp)
                .padding(top = 20.dp, bottom = 140.dp)
        ) {
            if (private) {
                // privateExplainerCard — dark rounded card, white bold title + grey paragraph
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0xFF3A3A3C)).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Private Browsing", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White))
                    Spacer(Modifier.height(6.dp))
                    Text("Safari is designed with privacy in mind by preventing tracking by default. Private Browsing adds additional privacy protections for all your private tabs. After you close a tab, Safari won’t remember the pages you visited, your search history, or your AutoFill information.",
                        style = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, color = Color(0xFFD1D1D6), textAlign = TextAlign.Center))
                }
                Spacer(Modifier.height(30.dp))
            } else if (!b.onboardingClosed) {
                OnboardingCard(onClose = { b.onboardingClosed = true; b.save() }, onCustomize = onCustomize)
                Spacer(Modifier.height(30.dp))
            }
            // Settings > Start Page Favorites chooses which bookmark folder fills this section (iOS sim 1401)
            val favFolder = b.prefs.getString("set:favFolder", FOLDER_FAVORITES) ?: FOLDER_FAVORITES
            val favs = b.bookmarks.filter { it.folder == favFolder }
            if (b.showFavorites && favs.isNotEmpty()) {
                Text("Favorites", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink))
                Spacer(Modifier.height(12.dp))
                // favoritesGrid — 4 per row: white rounded letter tile + 2-line caption
                favs.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                        row.forEach { f ->
                            // tile long-press (iOS capture 0700-0703) -> live preview + Copy | Open in New Tab, Open in Tab Group > | Edit, Share, Delete
                            Column(Modifier.weight(1f).combinedClickable(onLongClick = onLongPress?.let { { it(f) } }) { onOpen(f.url) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(66.dp).clip(RoundedCornerShape(16.dp)).background(card), contentAlignment = Alignment.Center) {
                                    Text(hostOf(f.url).firstOrNull()?.uppercase() ?: "•", style = TextStyle(fontSize = 30.sp, color = ink))
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(f.title, style = TextStyle(fontSize = 11.sp, color = ink, textAlign = TextAlign.Center), maxLines = 2)
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            if (b.showPrivacy) {
                Text("Privacy Report", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink),
                    modifier = Modifier.height(26.3.dp))
                Spacer(Modifier.height(10.dp))
                PrivacyCard(if (private) "Safari has not blocked any connections yet in Private Browsing." else
                    "In the last seven days, Safari has prevented ${b.trackersWeek} tracker${if (b.trackersWeek == 1) "" else "s"} from profiling you.", card, ink)
                Spacer(Modifier.height(30.dp))
            }
            if (!private && b.showRecentlyClosed && b.recentlyClosed.isNotEmpty()) {
                // recentlyClosedShowAll — journal item 4, iOS 26 sim shots 1882/1916/1936/1937 (2026-12-10): the section lists 3 tabs;
                // with MORE than 3 a blue "Show All ›" sits 8 pt right of "Clear All" (the bold header then wraps to two lines) and
                // expands the list IN PLACE (no new screen, newest first); it then reads "Show Less ⌄" and folds back to 3.
                var showAllClosed by remember { mutableStateOf(false) }
                val many = b.recentlyClosed.size > 3
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recently Closed Tabs", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink), modifier = Modifier.weight(1f))
                    Text("Clear All", style = TextStyle(fontSize = 17.sp, color = SafariColors.Blue), modifier = Modifier.clickable { b.recentlyClosed.clear(); b.save() })
                    if (many) Row(Modifier.padding(start = 8.dp).clickable { showAllClosed = !showAllClosed }, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (showAllClosed) "Show Less" else "Show All", style = TextStyle(fontSize = 17.sp, color = SafariColors.Blue))
                        Icon(Icons.Filled.KeyboardArrowDown, null, tint = SafariColors.Blue,
                            modifier = Modifier.size(20.dp).rotate(if (showAllClosed) 0f else -90f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                // iOS 26.5 (sim shot 0966): every closed tab is its OWN white rounded row (~47 pt tall, 9 pt gaps), title only, no icon
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    b.recentlyClosed.take(if (showAllClosed && many) b.recentlyClosed.size else 3).forEach { r ->
                        Row(Modifier.fillMaxWidth().height(47.dp).clip(RoundedCornerShape(24.dp)).background(card).clickable { onOpen(r.url) }
                            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.title, style = TextStyle(fontSize = 17.sp, color = ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
            // News.kt: tailored stories from Mozilla Merino (Firefox New Tab), never in private tabs
            if (!private && b.showNews) NewsSection(b, onOpen, card, ink)
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.size(71.dp, 34.3.dp).clip(CircleShape).background(card).clickable(onClick = onCustomize),
                    contentAlignment = Alignment.Center
                ) { Text("Edit", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink)) }
            }
        }
    }
}

@Composable
private fun OnboardingCard(onClose: () -> Unit, onCustomize: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(SafariColors.Card)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Start Page", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.Black),
                modifier = Modifier.height(20.3.dp))
            Spacer(Modifier.height(12.dp))
            Illustration(Modifier.size(310.dp, 130.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                "Customize your wallpaper and sections that appear when creating new tabs.",
                style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, color = SafariColors.Secondary, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(34.3.dp).clip(CircleShape).background(SafariColors.Blue).clickable(onClick = onCustomize),
                contentAlignment = Alignment.Center
            ) { Text("Customize Start Page", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)) }
        }
        // close: 23pt grey circle, 16pt from the card's top and right edges
        Canvas(Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 16.dp).size(23.dp).clip(CircleShape).clickable(onClick = onClose)) {
            drawCircle(SafariColors.CloseCircle)
            val a = size.width * 0.33f; val b = size.width * 0.67f; val w = size.width * 0.09f
            drawLine(Color.White, Offset(a, a), Offset(b, b), w, StrokeCap.Round)
            drawLine(Color.White, Offset(b, a), Offset(a, b), w, StrokeCap.Round)
        }
    }
}

/** Three phone-shaped wallpaper cards (left orange, front blue with Favorites/Suggestions tiles, right pink), bottom-cropped. */
@Composable
private fun Illustration(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(0.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 310f
            fun card(x: Float, y: Float, w: Float, brush: Brush) =
                drawRoundRect(brush, Offset(x * u, y * u), Size(w * u, (130f - y + 30f) * u), CornerRadius(20f * u))
            fun tiles(x0: Float, y0: Float, color: Color) {
                for (r in 0..1) for (c in 0..3) drawRoundRect(color, Offset((x0 + c * 23f) * u, (y0 + r * 25f) * u), Size(17f * u, 17f * u), CornerRadius(5f * u))
            }
            card(9f, 25f, 110f, Brush.linearGradient(listOf(Color(0xFFF2B58A), Color(0xFFE8988A), Color(0xFFD9A0B8))))
            tiles(20f, 37f, Color.White.copy(alpha = 0.28f))
            card(198f, 25f, 102f, Brush.linearGradient(listOf(Color(0xFFE59BA6), Color(0xFFDD8E9C))))
            tiles(211f, 37f, Color.White.copy(alpha = 0.28f))
            card(102f, 7.5f, 106f, Brush.verticalGradient(listOf(Color(0xFFC3CCDF), Color(0xFFB3C3E6), Color(0xFF6E9BEF))))
            tiles(113f, 34f, Color.White.copy(alpha = 0.45f))
        }
        Text("Favorites", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color.White),
            modifier = Modifier.padding(start = 113.dp, top = 17.dp))
        Text("Suggestions", style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color.White),
            modifier = Modifier.padding(start = 113.dp, top = 93.dp))
    }
}

@Composable
private fun PrivacyCard(text: String, card: Color, ink: Color) {
    Row(
        Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(22.dp)).background(card).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(21.dp, 38.dp)) { drawShield(ink) }
        Spacer(Modifier.width(20.dp))
        Text(text, style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, color = ink))
    }
}

/** Half-filled shield (left half solid, right half outline). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawShield(ink: Color) {
    val w = size.width; val h = size.width * 1.15f; val top = (size.height - h) / 2f
    val p = Path().apply {
        moveTo(w / 2, top); lineTo(w * 0.95f, top + h * 0.16f); lineTo(w * 0.92f, top + h * 0.55f)
        quadraticBezierTo(w * 0.85f, top + h * 0.85f, w / 2, top + h)
        quadraticBezierTo(w * 0.15f, top + h * 0.85f, w * 0.08f, top + h * 0.55f)
        lineTo(w * 0.05f, top + h * 0.16f); close()
    }
    drawPath(p, ink, style = Stroke(width = w * 0.11f))
    val left = Path().apply {
        moveTo(w / 2, top); lineTo(w * 0.05f, top + h * 0.16f); lineTo(w * 0.08f, top + h * 0.55f)
        quadraticBezierTo(w * 0.15f, top + h * 0.85f, w / 2, top + h); close()
    }
    drawPath(left, ink)
}
