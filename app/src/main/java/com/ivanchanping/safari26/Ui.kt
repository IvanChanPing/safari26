package com.ivanchanping.safari26

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ui.kt — shared iOS-26-style building blocks used by every Safari26 screen.
 * Colours are pixel samples from the iOS 26.5 simulator capture (coord safari-sim, run 48164766585). "Glass" = the
 * translucent white rounded panels iOS 26 uses for menus; browser bars opt into pageGlass with this fill as fallback.
 */
object Ios {
    val PageBg = Color(0xFFF3F2F8)
    val Card = Color(0xFFFFFFFF)
    val Blue = Color(0xFF0088FE)
    val Red = Color(0xFFFF3B30)
    val Secondary = Color(0xFF818183)
    val Placeholder = Color(0xFF68676C)
    val Separator = Color(0x1F3C3C43)
    val Disabled = Color(0xFFBDBCC1)
    // Ink / disabledOn (2026-12-12, user's iPhone screenshot 828x1792, page #F5F5F7): bar text + icons measure
    // #161718-#191919 (not pure black); greyed back/forward #C2C2C5 on the #FBFBFC panel = ink at 25 %.
    val Ink = Color(0xFF171819)
    fun disabledOn(ink: Color) = if (ink == Color.White) Disabled else ink.copy(alpha = 0.25f)
    val Glass = Color(0xF5FBFAFF)
    val GlassDark = Color(0xEE2C2C2E)
    val Scrim = Color(0x1F000000)
    val Fill = Color(0x14767680)    // grey control fill (segmented pill, field)
}

/** glassPanel — rounded translucent-white panel with soft shadow (menus, bars, sheets). */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, radius: Dp = 26.dp, dark: Boolean = false, contentAlpha: (() -> Float)? = null,
               content: @Composable ColumnScope.() -> Unit) {
    val tracker = remember { MenuTracker() }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    Column(
        modifier.shadow(18.dp, RoundedCornerShape(radius), ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .clip(RoundedCornerShape(radius)).background(if (dark) Ios.GlassDark else Ios.Glass)
            .onGloballyPositioned { origin = it.positionInWindow() }
            .pointerInput(tracker) { menuSlideSelect(tracker) { origin } },
    ) {
        // contentAlpha — greys out only the rows while a submenu sits on top; the glass panel itself stays solid
        // (user video 14:03: dimming the whole panel made the parent menu's rows float over the tab cards)
        CompositionLocalProvider(LocalMenuTracker provides tracker) {
            if (contentAlpha == null) content() else Column(Modifier.fillMaxWidth().graphicsLayer { alpha = contentAlpha() }, content = content)
        }
    }
}

/** menuSlideSelect — press, slide and lift in a glass menu (journal item 9): the grey row highlight follows the finger
 *  from row to row and lifting the finger on a row chooses it, wherever the press started. Rules copied from Android's own
 *  drag-to-select menu, AndroidX DropDownListView.onForwardedEvent (read 2026-12-10): every move puts the pressed state on
 *  the row under the finger, outside every row clears it, lifting clicks the pressed row, a cancel clears it; Material's
 *  gesture spec says the same ("upon lift, the highlighted menu option is selected"). Read in the Final pass, never
 *  consumed on the way down, so other clickables inside a panel keep working; if a scroll took the drag the gesture is
 *  dropped (no click after scrolling a long menu). Rows join through LocalMenuTracker (iosPressRow). Phone UNVERIFIED. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.menuSlideSelect(t: MenuTracker, origin: () -> androidx.compose.ui.geometry.Offset) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Final)
        t.hot = t.at(origin() + down.position)
        var live = true
        while (true) {
            val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
            if (!c.pressed) {
                val row = t.hot
                if (live && row != null && !c.isConsumed) { c.consume(); Diag.log("menuSlideSelect pick"); row.onClick() }
                break
            }
            if (c.isConsumed && c.position != c.previousPosition) { live = false; t.hot = null }    // a scroll owns this drag
            else if (live) t.hot = t.at(origin() + c.position)
        }
        t.hot = null
    }
}

/** menuTracker — the rows of one glass panel (window rectangle, enabled, action) and the row currently pressed. */
class MenuTracker {
    class Row { var rect = androidx.compose.ui.geometry.Rect.Zero; var enabled = true; var onClick: () -> Unit = {} }
    val rows = mutableListOf<Row>()
    var hot by mutableStateOf<Row?>(null)
    fun at(p: androidx.compose.ui.geometry.Offset): Row? = rows.lastOrNull { it.rect.contains(p) }?.takeIf { it.enabled }
}
val LocalMenuTracker = staticCompositionLocalOf<MenuTracker?> { null }

/** roundGlassButton — 48dp white circle with shadow holding one icon (Back, More, tab-overview +, search).
 * Purpose/Visual: browser Back/More/Cancel and landscape circles opt into the page's blur/lens through pageMaterial.
 * Invocation: browser layouts only; overview and menus keep their existing explicit backdrop/default fill.
 * Contract: the material draws behind the icon; size, semantics, shadow and click/long-click remain unchanged.
 * Verification: source call-site review and PSI; phone checks use the CI-built app. */
@Composable
fun CircleButton(icon: ImageVector, desc: String, modifier: Modifier = Modifier, size: Dp = 48.dp, tint: Color = Color.Black,
                 fill: Color = Ios.Glass, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, elevation: Dp = 12.dp,
                 iconScale: Float = 0.46f, rim: Color = Color.Transparent, backdrop: Modifier = Modifier,
                 pageMaterial: Boolean = false, materialStrength: Float = 1f, onClick: () -> Unit) {
    Box(
        modifier.size(size).shadow(elevation, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(CircleShape).then(backdrop)
            .then(if (pageMaterial) Modifier.pageGlass(fill, strength = materialStrength) else Modifier.background(fill))
            .border(0.75.dp, rim, CircleShape)
            .combinedClickable(enabled = enabled, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, desc, tint = if (enabled) tint else Ios.Disabled, modifier = Modifier.size(size * iconScale)) }
}

/** bluePillButton — full-width blue capsule with white semibold label (Show Reader, Customize, Turn On). */
@Composable
fun BluePill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Ios.Blue, textColor: Color = Color.White, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(CircleShape).background(color).clickable(onClick = onClick).padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, tint = textColor, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = textColor))
    }
}

/** iosPressRow — iOS 26 menu-row press look: while the finger is down the row gets a light grey rounded highlight
 *  inset 8 dp inside the menu glass, instead of Android's ripple (user 2026-12-09 "U forhohi" = you forgot highlight).
 *  Colour/inset/radius are estimates — no pressed-row frame was captured from the iOS sim (taps there are instant).
 *  Callers shrink their own horizontal padding by 8 dp so text stays where it was. */
@Composable
fun Modifier.iosPressRow(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    // inside a glass panel the panel's menuSlideSelect owns the finger: this row only reports where it is and draws the
    // highlight while it is the pressed row (TalkBack still gets a normal click action through semantics)
    val tracker = LocalMenuTracker.current
    if (tracker != null) {
        val row = remember { MenuTracker.Row() }
        row.enabled = enabled; row.onClick = onClick
        DisposableEffect(tracker, row) { tracker.rows.add(row); onDispose { tracker.rows.remove(row); if (tracker.hot === row) tracker.hot = null } }
        return this.onGloballyPositioned { row.rect = it.boundsInWindow() }.padding(horizontal = 8.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .drawBehind { if (tracker.hot === row) drawRect(Color(0x1F000000)) }
            .semantics(mergeDescendants = true) {
                role = androidx.compose.ui.semantics.Role.Button
                if (enabled) onClick { row.onClick(); true } else disabled()
            }
    }
    val src = remember { MutableInteractionSource() }
    val pressed = src.collectIsPressedAsState()
    return this.padding(horizontal = 8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
        .background(if (pressed.value) Color(0x1F000000) else Color.Transparent)
        .clickable(src, indication = null, enabled = enabled, onClick = onClick)
}

/** menuRow — one row of a glass menu: leading icon, title (optional subtitle), optional trailing chevron/check. */
@Composable
fun MenuRow(title: String, icon: ImageVector? = null, subtitle: String? = null, color: Color = Color.Black, trailing: (@Composable () -> Unit)? = null,
            height: Dp = 50.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = height).iosPressRow(enabled, onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, tint = if (enabled) color else Ios.Disabled, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, style = TextStyle(fontSize = 17.sp, color = if (enabled) color else Ios.Disabled), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = TextStyle(fontSize = 14.sp, color = Ios.Secondary), maxLines = 1)
        }
        trailing?.invoke()
    }
}

@Composable fun MenuDivider(thick: Boolean = false) {
    if (thick) Box(Modifier.fillMaxWidth().height(8.dp).background(Color(0x0F000000)))
    else HorizontalDivider(Modifier.padding(start = 18.dp), thickness = 0.5.dp, color = Ios.Separator)
}

/** dimScrim — full-screen light dim behind a menu; tap dismisses. */
@Composable
fun Scrim(color: Color = Ios.Scrim, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(color).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss))
}

/** letterFavicon — rounded square with the site's first letter (stand-in favicon, like iOS' monogram tiles). */
@Composable
fun LetterIcon(url: String, size: Dp = 28.dp, radius: Dp = 7.dp) {
    val h = hostOf(url)
    val letter = h.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(Color(0xFFEDEDF0)), contentAlignment = Alignment.Center) {
        Text(letter, style = TextStyle(fontSize = (size.value * 0.55f).sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF3A3A3C)))
    }
}

/** sectionHeader — grey small caption above a grouped list ("Page Actions", "Location"). */
@Composable fun SectionHeader(text: String) {
    Text(text, style = TextStyle(fontSize = 15.sp, color = Ios.Secondary), modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 8.dp))
}

/** whiteGroup — white rounded group of rows on the grey sheet background. */
@Composable fun WhiteGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Ios.Card), content = content)
}

/**
 * inputAlert — centered glass alert with title, message, one pill text field and Cancel (grey) / OK (blue) pills.
 * Used for "Move to New Tab Group", "Open in New Tab Group", "New Folder", "Rename Tab Group".
 */
@Composable
fun InputAlert(title: String, message: String?, initial: String = "", okLabel: String = "OK", onCancel: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val fr = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color(0x33000000)).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.alertPop().width(300.dp).imePadding(), radius = 30.dp) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))
                if (message != null) { Spacer(Modifier.height(6.dp)); Text(message, style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center, color = Color(0xFF3C3C43))) }
                Spacer(Modifier.height(14.dp))
                BasicTextField(
                    text, { text = it }, singleLine = true, textStyle = TextStyle(fontSize = 17.sp), cursorBrush = SolidColor(Ios.Blue),
                    modifier = Modifier.fillMaxWidth().height(40.dp).clip(CircleShape).background(Ios.Fill).padding(horizontal = 14.dp, vertical = 9.dp).focusRequester(fr)
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BluePill("Cancel", Modifier.weight(1f), color = Ios.Fill, textColor = Color.Black, onClick = onCancel)
                    BluePill(okLabel, Modifier.weight(1f)) { onOk(text.trim()) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { fr.requestFocus() }
}

/** confirmAlert — two-button alert (website permission prompt, delete confirmations). */
@Composable
fun ConfirmAlert(title: String, message: String, no: String, yes: String, onNo: () -> Unit, onYes: () -> Unit, destructive: Boolean = false) {
    Box(Modifier.fillMaxSize().background(Color(0x33000000)).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.alertPop().width(300.dp), radius = 30.dp) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message, style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center, color = Color(0xFF3C3C43)))
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BluePill(no, Modifier.weight(1f), color = Ios.Fill, textColor = Color.Black, onClick = onNo)
                    if (destructive) BluePill(yes, Modifier.weight(1f), color = Ios.Fill, textColor = Ios.Red, onClick = onYes)
                    else BluePill(yes, Modifier.weight(1f), onClick = onYes)
                }
            }
        }
    }
}

/** stackedAlert — iOS alert with its buttons stacked full width (iOS stacks them once there are more than two): the
 *  website permission prompt's Allow / Allow This Time / Don't Allow. [actions] top to bottom; the first is blue. */
@Composable
fun StackedAlert(title: String, message: String, actions: List<Pair<String, () -> Unit>>) {
    Box(Modifier.fillMaxSize().background(Color(0x33000000)).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.alertPop().width(300.dp), radius = 30.dp) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(message, style = TextStyle(fontSize = 14.sp, textAlign = TextAlign.Center, color = Color(0xFF3C3C43)))
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.forEachIndexed { i, (label, onClick) ->
                        if (i == 0) BluePill(label, Modifier.fillMaxWidth(), onClick = onClick)
                        else BluePill(label, Modifier.fillMaxWidth(), color = Ios.Fill, textColor = Color.Black, onClick = onClick)
                    }
                }
            }
        }
    }
}

/** glassPullDown — iOS pull-down menu: white glass panel (26 dp corners) that grows out of the control that opened it
 *  (pop from its top corner) and shrinks back into it. Used for the website permission picker (Ask / Deny / Allow), the
 *  Reader font picker, Move to Tab Group and the bookmark long-press menu (user 2026-12-09: no Android-style dropdowns). */
@Composable
fun GlassPullDown(open: Boolean, onDismiss: () -> Unit, alignment: Alignment = Alignment.TopEnd, offsetY: Dp = 46.dp,
                  width: Dp = 220.dp, content: @Composable ColumnScope.() -> Unit) {
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val right = alignment == Alignment.TopEnd
    AnimatedPopup(open, { c -> androidx.compose.ui.window.Popup(alignment = alignment,
        offset = androidx.compose.ui.unit.IntOffset(with(dens) { (if (right) -8 else 8).dp.roundToPx() }, with(dens) { offsetY.roundToPx() }),
        onDismissRequest = onDismiss, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) { c() } }) {
        GlassPanel(Modifier.padding(horizontal = 8.dp).width(width)
            .pop(androidx.compose.ui.graphics.TransformOrigin(if (right) 0.9f else 0.1f, 0f)), radius = 26.dp) {
            Spacer(Modifier.height(6.dp)); content(); Spacer(Modifier.height(6.dp))
        }
    }
}

/** pullRow — one 48 dp pull-down row: 30 dp check column on the left (✓ when [checked]), title, optional icon on the right. */
@Composable
fun PullRow(title: String, checked: Boolean = false, icon: ImageVector? = null, color: Color = Color.Black,
            fontFamily: androidx.compose.ui.text.font.FontFamily? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).iosPressRow { onClick() }.padding(start = 14.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(30.dp)) {
            if (checked) Icon(androidx.compose.material.icons.Icons.Filled.Check, null, Modifier.size(18.dp), tint = color)
        }
        Text(title, fontSize = 17.sp, color = color, fontFamily = fontFamily, maxLines = 1, modifier = Modifier.weight(1f))
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = color)
    }
}
