@file:OptIn(ExperimentalAnimationApi::class)

package com.ivanchanping.safari26

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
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
val IosPop = CubicBezierEasing(0.3f, 1.3f, 0.5f, 1f)   // overshoot ~4%, settles at 1

object Dur { const val MENU = 350; const val MENU_OUT = 220; const val SHEET = 450; const val SHEET_OUT = 340; const val FADE = 220; const val TAB = 370; const val READER = 270 }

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

// SubMenu — iOS 26 submenu (user video 12:39 + iOS shots 0254/0674; same model as HeroUI Native's iOS-style SubMenu):
// the tapped row turns into the submenu's header and the glass panel GROWS OUT OF THAT ROW — 8dp wider on each side and
// down to its full height — while its chevron turns right -> down (0 -> 90 deg). Closing runs it back into the row.
// [top] = y of the tapped row inside the menu box; callers pad the parent menu 8dp each side so the wider panel fits.
// Curve: near-critical, no overshoot (HeroUI damping 100 / stiffness 950 / mass 3 ~ 0.3 s), as a tween (no physics).
val SubEase = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)
@Composable
fun SubMenu(visible: Boolean, top: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp, width: androidx.compose.ui.unit.Dp = 250.dp,
            rowH: androidx.compose.ui.unit.Dp = 50.dp, content: @Composable androidx.compose.foundation.layout.ColumnScope.(Float) -> Unit) {
    val p = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(visible) {
        p.animateTo(if (visible) 1f else 0f, tween(if (visible) 340 else 260, easing = if (visible) SubEase else IosEase))
    }
    if (!visible && p.value == 0f) return
    val inset = 8.dp
    androidx.compose.foundation.layout.Box(Modifier.padding(top = top).width(width + inset * 2).graphicsLayer {
        // subMenuEdges — closed (p=0) the panel sits exactly on the main menu's edges (inset 8dp = its side padding) and
        // grows 8dp past them on each side as it opens (user: keep the grow, but match up when it closes)
        val f = p.value; val ins = inset.toPx() * (1f - f); val r = radius.toPx(); val rh = rowH.toPx()
        shape = object : androidx.compose.ui.graphics.Shape {
            override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                                       density: androidx.compose.ui.unit.Density) = androidx.compose.ui.graphics.Outline.Rounded(
                androidx.compose.ui.geometry.RoundRect(ins, 0f, size.width - ins, (rh + (size.height - rh) * f).coerceAtMost(size.height),
                    androidx.compose.ui.geometry.CornerRadius(r)))
        }
        clip = true; shadowElevation = 18.dp.toPx() * f
        ambientShadowColor = androidx.compose.ui.graphics.Color(0x33000000); spotShadowColor = androidx.compose.ui.graphics.Color(0x33000000)
    }) {
        // rows move with the edges: inset 8dp when closed (header exactly on the main menu's row), 0 when fully open
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().background(Ios.Glass).padding(horizontal = inset * (1f - p.value))) { content(p.value) }
    }
}

/** menuDim — the main menu greys back to half opacity behind an open submenu, faded instead of jumping. */
@Composable
fun menuDim(sub: Boolean, dim: Float = 0.5f): Float =
    androidx.compose.animation.core.animateFloatAsState(if (sub) dim else 1f, tween(Dur.FADE, easing = IosEase), label = "menuDim").value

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

