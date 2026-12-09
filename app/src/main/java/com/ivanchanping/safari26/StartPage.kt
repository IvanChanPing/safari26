package com.ivanchanping.safari26

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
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

@Composable
fun StartPage() {
    var showOnboarding by remember { mutableStateOf(true) }
    Box(Modifier.fillMaxSize().background(SafariColors.PageBg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .statusBarsPadding().padding(horizontal = 16.dp)
                .padding(top = 20.dp, bottom = 140.dp)
        ) {
            if (showOnboarding) {
                OnboardingCard(onClose = { showOnboarding = false })
                Spacer(Modifier.height(30.dp))
            }
            Text("Privacy Report", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.Black),
                modifier = Modifier.height(26.3.dp))
            Spacer(Modifier.height(10.dp))
            PrivacyCard()
            Spacer(Modifier.height(30.dp))
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                Box(
                    Modifier.size(71.dp, 34.3.dp).clip(CircleShape).background(SafariColors.Card).clickable { },
                    contentAlignment = Alignment.Center
                ) { Text("Edit", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)) }
            }
        }
        BottomBar(Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun OnboardingCard(onClose: () -> Unit) {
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
                Modifier.fillMaxWidth().height(34.3.dp).clip(CircleShape).background(SafariColors.Blue).clickable { },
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
private fun PrivacyCard() {
    Row(
        Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(22.dp)).background(SafariColors.Card).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(21.dp, 38.dp)) { drawShield() }
        Spacer(Modifier.width(20.dp))
        Text("In the last seven days, Safari has prevented 0 trackers from profiling you.",
            style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, color = Color.Black))
    }
}

/** Half-filled shield (left half solid, right half outline). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawShield() {
    val w = size.width; val h = size.width * 1.15f; val top = (size.height - h) / 2f
    val p = Path().apply {
        moveTo(w / 2, top); lineTo(w * 0.95f, top + h * 0.16f); lineTo(w * 0.92f, top + h * 0.55f)
        quadraticBezierTo(w * 0.85f, top + h * 0.85f, w / 2, top + h)
        quadraticBezierTo(w * 0.15f, top + h * 0.85f, w * 0.08f, top + h * 0.55f)
        lineTo(w * 0.05f, top + h * 0.16f); close()
    }
    drawPath(p, Color.Black, style = Stroke(width = w * 0.11f))
    val left = Path().apply {
        moveTo(w / 2, top); lineTo(w * 0.05f, top + h * 0.16f); lineTo(w * 0.08f, top + h * 0.55f)
        quadraticBezierTo(w * 0.15f, top + h * 0.85f, w / 2, top + h); close()
    }
    drawPath(left, Color.Black)
}

/** Floating bottom controls: Back (disabled) · address capsule · More, 34dp from the bottom edge, 8dp apart. */
@Composable
private fun BottomBar(modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().navigationBarsPadding().padding(start = 34.dp, end = 34.dp, bottom = 34.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Circle48 {
            Canvas(Modifier.size(12.dp, 20.dp)) {
                drawLine(SafariColors.ChevronDisabled, Offset(size.width * 0.85f, 0f), Offset(size.width * 0.15f, size.height / 2), 2.2.dp.toPx(), StrokeCap.Round)
                drawLine(SafariColors.ChevronDisabled, Offset(size.width * 0.15f, size.height / 2), Offset(size.width * 0.85f, size.height), 2.2.dp.toPx(), StrokeCap.Round)
            }
        }
        Row(
            Modifier.weight(1f).height(48.dp).shadow(14.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                .clip(CircleShape).background(SafariColors.BarFill).clickable { }.padding(start = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Search, contentDescription = "Search", tint = Color.Black, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(12.dp))
            Text("Search or enter website", style = TextStyle(fontSize = 17.sp, color = SafariColors.Placeholder), maxLines = 1)
        }
        Circle48 {
            Canvas(Modifier.size(22.dp, 6.dp)) {
                for (i in 0..2) drawCircle(Color.Black, radius = 2.6.dp.toPx(), center = Offset(size.width * (0.15f + 0.35f * i), size.height / 2))
            }
        }
    }
}

@Composable
private fun Circle48(content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).shadow(14.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(CircleShape).background(SafariColors.BarFill).clickable { },
        contentAlignment = Alignment.Center
    ) { content() }
}
