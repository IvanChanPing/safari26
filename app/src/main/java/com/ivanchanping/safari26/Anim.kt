@file:OptIn(ExperimentalAnimationApi::class)

package com.ivanchanping.safari26

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.TransformOrigin

/**
 * Anim.kt — Safari26 motion kit (all tween + cubic-bezier, no physics animations).
 *
 * Curves: iOS CAMediaTimingFunction default (0.25,0.1,0.25,1) — Apple doc JSON, saved in memory 2026-12-08 — and a fixed
 * overshoot bezier (control-point y > 1) for the slight iOS 26 "pop" on menus/popovers.
 * Durations come from the iOS 26.5 simulator recording (run 48164766585, frame-burst lengths): glass menus ~350 ms,
 * sheets ~450 ms, tab overview ~400-900 ms, Reader cross-fade ~270 ms, tab-switch slide ~370 ms.
 *
 * Use: wrap an overlay in Overlay(value) { … } (whole layer fades in/out, content kept alive while it animates out), and
 * give the moving panel one modifier: pop(origin) for menus, sheet() for bottom sheets, alertPop() for alerts,
 * rise() for bottom bars that come up with the keyboard; the tab overview animates itself (pageZoom in Tabs.kt).
 */
val IosEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
val IosEaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
/** Address bar search open/close curves fitted to a real iPhone (iOS 26) 60 fps screen recording (WebKit bug 336037
 *  attachment 482913): the open is a fast-start glide (a third of the way in 50 ms), the close eases in a little then glides. */
val SearchOpenEase = CubicBezierEasing(0.3f, 0.8f, 0.4f, 1f)
val SearchCloseEase = CubicBezierEasing(0.2f, 0.2f, 0.2f, 1f)
val IosPop = CubicBezierEasing(0.3f, 1.3f, 0.5f, 1f)   // overshoot ~4%, settles at 1

object Dur { const val SEARCH_OPEN = 390; const val SEARCH_CLOSE = 350; const val MENU = 350; const val MENU_OUT = 220; const val SHEET = 450; const val SHEET_OUT = 340; const val FADE = 220; const val TAB = 370; const val READER = 270
    // Show/Hide Reader (ReaderWipe.kt, Anim.kt readerCollapse): iOS 26 slowed sim capture run 49570041011 divided by the
    // slow factor 3.4, measured by frame-differencing the same Hide in both recordings (unslowed run 49558971403: first
    // motion ~551.6 s, settled ~552.4 s = 0.8 s; slowed: 326.3 -> 329.0 s = 2.75 s). The earlier 0.57 s / factor 3.5 came
    // from dropped-frame gaps and made Hide too fast. Show: sheet into bar 200.5 -> 203.2 s -> 790, wipe 203.5 -> 205.2 s -> 500.
    // Hide: sheet 326.3 -> 328.9 s -> 770, reveal starts 327.2 s -> 265, reveal 327.2 -> 328.7 s -> 440.
    // 2026-12-18: all five halved together (shape kept). On the phone (video VID_20261218_174148) the values above made Show
    // ~1.3 s and Hide ~0.9 s; the user: "Ani to slo". The /3.4 slow factor was a guess, not a real-iPhone measurement.
    const val READER_COLLAPSE = 395; const val READER_COLLAPSE_OUT = 385; const val READER_WIPE = 250
    const val READER_WIPE_OUT = 220; const val READER_WIPE_DELAY = 133 }

val LocalOverlayScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** overlayLayer — fades the whole overlay (scrim + panel) in/out and remembers the last value so it can animate away.
 *  Pass EnterTransition.None / ExitTransition.None for an overlay that animates itself (tab overview: no layer fade). */
@Composable
fun <T : Any> Overlay(value: T?, enter: EnterTransition = fadeIn(tween(Dur.FADE, easing = IosEase)),
                      exit: ExitTransition = fadeOut(tween(Dur.FADE, easing = IosEase)), content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(value) }
    if (value != null) last = value
    AnimatedVisibility(value != null, enter = enter, exit = exit) {
        CompositionLocalProvider(LocalOverlayScope provides this) { last?.let { content(it) } }
    }
}

@Composable
fun Overlay(visible: Boolean, enter: EnterTransition = fadeIn(tween(Dur.FADE, easing = IosEase)),
            exit: ExitTransition = fadeOut(tween(Dur.FADE, easing = IosEase)), content: @Composable () -> Unit) =
    Overlay(if (visible) Unit else null, enter, exit) { content() }

/** animatedPopup — a Popup (anchored ••• / card / group menu) that animates like every Overlay menu. A bare Popup has no
 *  AnimatedVisibility scope, so Modifier.pop() inside it was a no-op and those menus just appeared (user 2026-12-09 "you
 *  forgot to ani those": tab-overview ••• and Bookmarks ••• menus). [popup] builds the Popup around the given content;
 *  the Popup stays mounted until the exit animation (pop shrink) has finished. */
@Composable
fun AnimatedPopup(visible: Boolean, popup: @Composable (content: @Composable () -> Unit) -> Unit, content: @Composable () -> Unit) {
    val state = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    state.targetState = visible
    if (state.currentState || state.targetState || !state.isIdle) popup {
        AnimatedVisibility(state, enter = EnterTransition.None, exit = ExitTransition.None) {
            CompositionLocalProvider(LocalOverlayScope provides this) { content() }
        }
    }
}

// SubMenu — iOS 26 submenu (user video 12:39 + iOS shots 0254/0674): the tapped row turns into the submenu's header and the
// glass panel grows out of that row, 8dp wider each side, while the chevron turns right -> down (0 -> 90 deg).
// subMenuMorph — built with Compose's own shared-bounds container transform (developer.android.com "Shared elements with
// AnimatedVisibility"; user 2026-12-09: "the built-in Android way, like ChatGPT, where they work together and move from
// one to the other"): the row (SubMenuRow) and the panel (SubMenu) share one sharedBounds key, so the row's own bounds grow
// into the panel and the panel shrinks back into exactly that row; their contents cross-fade inside the moving, clipped
// bounds. Both must sit inside one SharedTransitionLayout. Curve: near-critical, no overshoot, tween only (no physics).
val SubEase = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)
private fun subSpec(open: Boolean) = if (open) tween<Float>(340, easing = SubEase) else tween<Float>(260, easing = IosEase)
private fun subBounds(open: Boolean) = androidx.compose.animation.BoundsTransform { _, _ ->
    if (open) tween(340, easing = SubEase) else tween(260, easing = IosEase) }

/** subMenuRow — the row that opens a submenu. While the submenu is open its slot keeps its height (the row itself has
 *  moved into the panel), so the main menu does not jump. */
@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun androidx.compose.animation.SharedTransitionScope.SubMenuRow(open: Boolean, key: String, radius: androidx.compose.ui.unit.Dp,
                                                              content: @Composable () -> Unit) {
    val dens = androidx.compose.ui.platform.LocalDensity.current
    var h by remember { mutableStateOf(0) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()
        .then(if (open && h > 0) Modifier.height(with(dens) { h.toDp() }) else Modifier)) {
        AnimatedVisibility(!open, enter = fadeIn(subSpec(false)), exit = fadeOut(subSpec(true))) {
            androidx.compose.foundation.layout.Box(Modifier
                .onSizeChanged { if (!open) h = it.height }
                .sharedBounds(rememberSharedContentState(key), this, boundsTransform = subBounds(open),
                    clipInOverlayDuringTransition = OverlayClip(androidx.compose.foundation.shape.RoundedCornerShape(radius)))) { content() }
        }
    }
}

/** subMenu — the submenu panel ([width] + 8dp each side), placed at [top] (the tapped row's y in the menu box). [content]
 *  gets 0..1 (closed..open) for the header's chevron turn / boldness. */
@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun androidx.compose.animation.SharedTransitionScope.SubMenu(visible: Boolean, key: String, top: androidx.compose.ui.unit.Dp,
        radius: androidx.compose.ui.unit.Dp, width: androidx.compose.ui.unit.Dp = 250.dp,
        content: @Composable androidx.compose.foundation.layout.ColumnScope.(Float) -> Unit) {
    AnimatedVisibility(visible, Modifier.padding(top = top), enter = fadeIn(subSpec(true)), exit = fadeOut(subSpec(false))) {
        val p by transition.animateFloat(transitionSpec = { subSpec(targetState == androidx.compose.animation.EnterExitState.Visible) },
            label = "subP") { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(radius)
        androidx.compose.foundation.layout.Column(Modifier.width(width + 16.dp)
            .sharedBounds(rememberSharedContentState(key), this, boundsTransform = subBounds(visible), clipInOverlayDuringTransition = OverlayClip(shape))
            .shadow(18.dp, shape, ambientColor = androidx.compose.ui.graphics.Color(0x33000000), spotColor = androidx.compose.ui.graphics.Color(0x33000000))
            .clip(shape).background(Ios.Glass)) { content(p) }
    }
}

/** menuDim — the main menu greys back to half opacity behind an open submenu, faded instead of jumping. */
@Composable
fun menuDim(sub: Boolean, dim: Float = 0.5f): Float =
    androidx.compose.animation.core.animateFloatAsState(if (sub) dim else 1f, tween(Dur.FADE, easing = IosEase), label = "menuDim").value

/** readerCollapseProgress — 0 while the page menu is open, running to 1 over [ms] while it closes because Show/Hide Reader
 *  was tapped ([ms] > 0); stays 0 for an ordinary close so that close is not kept alive any longer. Drives readerCollapse
 *  and the scrim fade (Menus.kt PageMenu). iOS capture: see Dur.READER_COLLAPSE. */
@Composable
fun readerCollapseProgress(ms: Int): Float {
    val s = LocalOverlayScope.current ?: return 0f
    // linear: the iOS curves are applied per property in ReaderMorph (position vs size), measured from the slowed capture
    val p by s.transition.animateFloat(transitionSpec = { tween(if (ms > 0) ms else 1, easing = androidx.compose.animation.core.LinearEasing) }, label = "readerCollapse") {
        if (ms > 0 && it == androidx.compose.animation.EnterExitState.PostExit) 1f else 0f }
    return p
}

/** iOS curves for the page menu turning into the address bar, fitted 2026-12-17 to the sheet's top edge measured on every
 *  frame of the slowed sim capture (run 49570041011; brightness bbox, 151 px frames). Show: ease-in-out (0.35,0,0.55,1),
 *  rms 0.042 vs 0.165 for IosEase; the sheet's width is already ~75 % of the way by 16 % of the time, so size uses the same
 *  curve over the first 45 %. Hide: (0,0,0.975,1), rms 0.038 vs 0.194. */
val ReaderShowEase = CubicBezierEasing(0.35f, 0f, 0.55f, 1f)
val ReaderHideEase = CubicBezierEasing(0f, 0f, 0.975f, 1f)

/** readerMorph geometry — the page-menu sheet's window rect [from] turning into the address capsule's rect [to].
 *  Position (centre) follows the fitted curve over the whole time; size reaches the capsule early on Show. */
class ReaderMorph(val from: androidx.compose.ui.geometry.Rect, val to: androidx.compose.ui.geometry.Rect, val show: Boolean) {
    private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun pos(p: Float) = (if (show) ReaderShowEase else ReaderHideEase).transform(p.coerceIn(0f, 1f))
    fun size(p: Float) = if (show) ReaderShowEase.transform((p / 0.45f).coerceIn(0f, 1f)) else pos(p)
    fun rect(p: Float): androidx.compose.ui.geometry.Rect {
        val s = size(p); val e = pos(p)
        val w = lerpF(from.width, to.width, s); val h = lerpF(from.height, to.height, s)
        val cx = lerpF(from.center.x, to.center.x, e); val cy = lerpF(from.center.y, to.center.y, e)
        return androidx.compose.ui.geometry.Rect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
    }
}

/** readerMorph — the sheet moves/scales onto the address capsule ([m].rect), blurs (API 31+, decal edges) and fades out
 *  between 35 % and 60 % while the capsule-shaped ghost (Menus.kt PageMenu) fades in on the same rect. */
fun Modifier.readerMorph(m: ReaderMorph, p: () -> Float): Modifier = this.graphicsLayer {
    val t = p(); val r = m.rect(t)
    transformOrigin = TransformOrigin(0.5f, 0.5f)
    scaleX = r.width / m.from.width; scaleY = r.height / m.from.height
    translationX = r.center.x - m.from.center.x; translationY = r.center.y - m.from.center.y
    alpha = 1f - ((t - 0.35f) / 0.25f).coerceIn(0f, 1f)
    val b = 24.dp.toPx() * (t * 2.5f).coerceAtMost(1f)
    renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31 && b > 0.5f) androidx.compose.ui.graphics.BlurEffect(b, b, androidx.compose.ui.graphics.TileMode.Decal) else null
}

/** readerCollapse — fallback when the address capsule's rect is unknown. The page-menu sheet becoming the address bar (iOS slowed capture 2026-12-15): it shrinks toward its
 *  bottom centre (half size by the end), flattens into a capsule in the second half, blurs (API 31+) and fades out over
 *  the last 45 %. [p] = readerCollapseProgress. Decal edges: the default clamp blur ended in a hard rectangle (phone
 *  video 2026-12-15 3.58 s). */
fun Modifier.readerCollapse(p: () -> Float): Modifier = this.graphicsLayer {
    val e = p()
    val s = 1f - 0.5f * e
    scaleX = s; scaleY = s * (1f - 0.7f * ((e - 0.5f) / 0.5f).coerceIn(0f, 1f))
    transformOrigin = TransformOrigin(0.5f, 1f)
    alpha = 1f - ((e - 0.55f) / 0.45f).coerceIn(0f, 1f)
    renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31 && e > 0.01f) androidx.compose.ui.graphics.BlurEffect(24.dp.toPx() * e, 24.dp.toPx() * e, androidx.compose.ui.graphics.TileMode.Decal) else null
}

/** pop — menu grows from [origin] (0..1 fractions of the panel) with a small overshoot; shrinks back on close. */
@Composable
fun Modifier.pop(origin: TransformOrigin): Modifier {
    val s = LocalOverlayScope.current ?: return this
    return with(s) {
        this@pop.animateEnterExit(
            enter = scaleIn(tween(Dur.MENU, easing = IosPop), initialScale = 0.25f, transformOrigin = origin) + fadeIn(tween(Dur.MENU / 2, easing = IosEase)),
            exit = scaleOut(tween(Dur.MENU_OUT, easing = IosEase), targetScale = 0.25f, transformOrigin = origin) + fadeOut(tween(Dur.MENU_OUT, easing = IosEase)),
        )
    }
}

/** scrimFade — the grey dim behind a sheet fades out on its own while the sheet slides down, so the sheet's Overlay
 *  can close with ExitTransition.None and the sheet itself never fades (user 2026-12-17 on the Bookmarks sheet:
 *  "Closing this should have no fade"). AnimatedVisibility keeps the overlay until this and sheet() have finished. */
@Composable
fun Modifier.scrimFade(): Modifier {
    val s = LocalOverlayScope.current ?: return this
    return with(s) { this@scrimFade.animateEnterExit(enter = EnterTransition.None, exit = fadeOut(tween(Dur.SHEET_OUT, easing = IosEase))) }
}

/** sheet — slides up from the bottom edge over [inMs]; slides back down on close. */
@Composable
fun Modifier.sheet(inMs: Int = Dur.SHEET): Modifier {
    val s = LocalOverlayScope.current ?: return this
    return with(s) {
        this@sheet.animateEnterExit(
            enter = slideInVertically(tween(inMs, easing = IosEase)) { it },
            exit = slideOutVertically(tween(Dur.SHEET_OUT, easing = IosEase)) { it },
        )
    }
}

/** alertPop — centered alert settles from 115% to 100% while fading in (iOS alert). */
@Composable
fun Modifier.alertPop(): Modifier {
    val s = LocalOverlayScope.current ?: return this
    return with(s) {
        this@alertPop.animateEnterExit(
            enter = scaleIn(tween(Dur.FADE + 60, easing = IosEaseOut), initialScale = 1.15f) + fadeIn(tween(Dur.FADE)),
            exit = scaleOut(tween(Dur.FADE, easing = IosEase), targetScale = 0.95f) + fadeOut(tween(Dur.FADE)),
        )
    }
}

/** rise — bar slides up from below (search field, find bar) alongside the keyboard. */
@Composable
fun Modifier.rise(): Modifier {
    val s = LocalOverlayScope.current ?: return this
    return with(s) {
        this@rise.animateEnterExit(
            enter = slideInVertically(tween(Dur.MENU, easing = IosEase)) { it / 2 } + fadeIn(tween(Dur.MENU)),
            exit = slideOutVertically(tween(Dur.MENU_OUT, easing = IosEase)) { it / 2 } + fadeOut(tween(Dur.MENU_OUT)),
        )
    }
}

