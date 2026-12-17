package com.ivanchanping.safari26

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * ReaderWipe.kt — the page change for Show Reader / Hide Reader, copied from the iOS 26 Safari simulator (slowed capture,
 * run 49570041011, 2026-12-15; frames in tmp/reader-frames2):
 *  - Show: the menu sheet shrinks into the address bar first (Anim.kt readerCollapse), THEN the Reader page wipes in from
 *    the TOP down over the old page.
 *  - Hide: the old page is uncovered from the BOTTOM up while the menu is still shrinking.
 * iOS shows an empty white Reader background during the wipe and fills the text in later. The user asked us not to
 * (2026-12-15 "We can avoid the empty white we show"), so the wipe only starts once the new page has painted:
 * a snapshot of the page we are leaving (GeckoView.capturePixels) covers the GeckoView, and is cut away by the wipe edge
 * only after ContentDelegate.onFirstContentfulPaint (Tab.contentPaints) for Show, or after the Back navigation has left
 * the Reader page and stopped loading for Hide (a page restored from the back/forward cache may not report a new paint).
 * The cover never waits more than WIPE_WAIT_MS; Diag lines "readerWipe ..." record the waits and whether the page was ready.
 * Status: compile target for CI; phone UNVERIFIED.
 */
/** [under] (Hide only): picture of the page taken at Show Reader; revealed under the wipe at once, live page swaps in when ready. */
class ReaderWipe(val tab: Tab, val shot: ImageBitmap, val show: Boolean, val paints0: Int, val t0: Long, val under: ImageBitmap? = null)

private const val WIPE_WAIT_MS = 1500L

/** readerWipeCover — the snapshot of the page we are leaving, drawn over the GeckoView ([modifier] = the page's bounds),
 *  clipped by the moving wipe edge: Show keeps only the part below the edge (edge moves top -> bottom), Hide keeps only the
 *  part above it (edge moves bottom -> top). Removed (ui.readerWipe = null) when the wipe ends. */
@Composable
fun ReaderWipeCover(ui: Ui, w: ReaderWipe, modifier: Modifier) {
    val edge = remember(w) { Animatable(0f) }
    LaunchedEffect(w) {
        val dir = if (w.show) "show" else "hide"
        val readyNow = { w.tab.contentPaints > w.paints0 || (!w.show && !w.tab.reader && !w.tab.loading) }
        // Hide with the Show-time picture: no wait, the picture stands in for the page until it is ready (after the wipe)
        val ready = if (w.under != null) true else withTimeoutOrNull(WIPE_WAIT_MS) { snapshotFlow { readyNow() }.first { it } }
        val waited = android.os.SystemClock.uptimeMillis() - w.t0
        // iOS order: Show waits for the sheet to land in the bar; Hide starts the reveal a little after the tap
        val minStart = (if (w.show) Dur.READER_COLLAPSE else Dur.READER_WIPE_DELAY).toLong()
        if (waited < minStart) delay(minStart - waited)
        Diag.log("readerWipe $dir ready=${ready != null} paintWait=${waited}ms start=+${android.os.SystemClock.uptimeMillis() - w.t0}ms")
        edge.animateTo(1f, tween(if (w.show) Dur.READER_WIPE else Dur.READER_WIPE_OUT, easing = IosEase))
        if (w.under != null) {
            val live = withTimeoutOrNull(WIPE_WAIT_MS) { snapshotFlow { readyNow() }.first { it } }
            Diag.log("readerWipe $dir under-picture held, live ready=${live != null} +${android.os.SystemClock.uptimeMillis() - w.t0}ms")
        }
        Diag.log("readerWipe $dir done +${android.os.SystemClock.uptimeMillis() - w.t0}ms")
        if (ui.readerWipe === w) ui.readerWipe = null
    }
    // Hide: the Show-time picture of the page lies under the Reader picture and is uncovered from the bottom up
    w.under?.let { Image(it, null, modifier, contentScale = ContentScale.FillBounds) }
    val dimOn = w.show && !ui.pageMenuOnScreen   // Show: old page stays dimmed until wiped (iOS), once the menu's own dim is gone
    Image(w.shot, null, modifier.drawWithContent {
        val e = edge.value * size.height
        if (w.show) clipRect(top = e) { this@drawWithContent.drawContent(); if (dimOn) drawRect(Ios.Scrim) }
        else clipRect(bottom = size.height - e) { this@drawWithContent.drawContent() }
    }, contentScale = ContentScale.FillBounds)
}
