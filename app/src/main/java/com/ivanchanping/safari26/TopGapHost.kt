package com.ivanchanping.safari26

/*
 * TopGapHost.kt — the Top tab layout's "content inset": the page starts below the floating address pill at the top of
 * a page, and the first upward drag closes that gap at normal 1x finger speed before the page itself scrolls (iOS shots
 * 1195/1198: page runs under the glass pill once scrolled). GeckoView has no content-inset API (Mozilla bug 1921331),
 * so this uses the nested-scrolling route Firefox Android itself uses for its toolbar:
 *  - InsetGeckoView = Mozilla's NestedGeckoView (vendored, MPL-2.0, mozilla/components/...). On each touch move it first
 *    offers the drag to its parent (dispatchNestedPreScroll), measures how far the parent moved it, and only hands the
 *    rest of the movement to Gecko.
 *  - TopGapHost = that parent. While the gap is open it consumes the drag by moving the GeckoView up (translationY) and
 *    keeps Gecko's clipping in step (setVerticalClipping = visible - height, setDynamicToolbarMaxHeight = height), like
 *    Firefox's EngineViewClippingBehavior. Dragging down while the page is at its very top re-opens the gap.
 * Result: content moves exactly with the finger (old build moved it 2x for the first gap height).
 * Known limits (Codex review 2026-12-09, from Mozilla source) -> 2026-12-10: half-open gap now snaps on lift (gapSnap);
 * re-opening uses the root scroll callback (pageAtTop), not Gecko's toolbar-aware touch directions. Still:
 * multi-finger and text-selection drags are left to Gecko.
 * 2026-12-10 (user: "the top of the page goes under the status bar and it's hard to see the top of the page"; phone Diag
 * showed re-open drags of 13-35 px snapping shut, "topGap snap 35->0 of 288" ... "13->0", on a page too short to scroll):
 *  - pageScrolls: an up-drag closes the gap only if the page can scroll (Mozilla EngineViewScrollingGesturesBehavior
 *    .shouldScroll, GV 162 tree 28eab01: "We will do nothing if the website is not scrollable"; bug 876743).
 *  - backToTop: when the page reaches its very top on its own (fling, scroll-to-top, the page itself) the gap re-opens,
 *    like iOS's content inset where momentum stops with the content below the bar.
 *  - a down-drag that re-opens the gap at the page top snaps fully open on lift instead of shut.
 * 2026-12-10 (CPH2583 trace: backToTop 0->288 stops at 40; repeated pulls blocked at the document top):
 *  - Purpose/Contract: APZ AxisY::ScrollableDirectionsWithDynamicToolbar adds TOP while the toolbar is hidden.
 *    That is permission to reveal the toolbar, not proof the document is below its top. Use rootAtTop instead;
 *    finger-distance accumulation is not a document scroll offset (APZ can clamp or consume it elsewhere).
 *  - Invocation/Visual: Top layout pulls at the page top restore the space below the floating address pill, including
 *    a return-to-top callback during the drag. Keep the touch result through lift; NestedGeckoView resets its copy first.
 *  - bind is idempotent for unchanged inputs: onGap recomposes BrowserScreen, whose SideEffect calls bind on every
 *    animation frame. Only a new page/layout/height cancels the 150 ms easing animation, not that feedback.
 * Verification: source/phone-trace review only; compile and gesture tests belong in GitHub CI.
 */

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.NestedScrollingParent3
import androidx.core.view.NestedScrollingParentHelper
import androidx.core.view.ViewCompat
import mozilla.components.browser.engine.gecko.NestedGeckoView

/** insetGeckoView — NestedGeckoView that remembers whether the current gesture is single-finger (pinch = Gecko only). */
class InsetGeckoView(context: Context) : NestedGeckoView(context) {
    var singlePointer = true
        private set

    /** onDown — finger-down x as a 0..1 fraction of the page width (the link menu opens on that side, iOS 1794/1602). */
    var onDown: ((Float) -> Unit)? = null

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        singlePointer = ev.pointerCount == 1
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && width > 0) onDown?.invoke(ev.x / width)
        return super.onTouchEvent(ev)
    }

    // DBG/jank — Gecko forces a FIRST_PAINT on every compositor resume/resize (UiCompositorControllerParent::
    // RecvResumeAndResize), and the phone log showed 30-60 of those per second. GeckoView only resizes the compositor from
    // its surface's surfaceChanged, so count those (and our own size changes) to see what keeps resizing the page.
    var sizeChanges = 0; var surfaceChanges = 0; var lastSurface = ""
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); sizeChanges++ }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // keep the page surface while attached (API 34+), so hiding the page under the tab overview doesn't destroy it
        if (android.os.Build.VERSION.SDK_INT >= 34) for (i in 0 until childCount)
            (getChildAt(i) as? android.view.SurfaceView)?.setSurfaceLifecycle(android.view.SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        for (i in 0 until childCount) (getChildAt(i) as? android.view.SurfaceView)?.holder?.addCallback(object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(holder: android.view.SurfaceHolder) {}
            override fun surfaceChanged(holder: android.view.SurfaceHolder, format: Int, width: Int, height: Int) { surfaceChanges++; lastSurface = "${width}x$height" }
            override fun surfaceDestroyed(holder: android.view.SurfaceHolder) {}
        })
    }
}

/** topGapHost — FrameLayout around the page that owns the Top layout's top gap (see file header). */
class TopGapHost(context: Context, val page: InsetGeckoView) : FrameLayout(context), NestedScrollingParent3 {
    private val helper = NestedScrollingParentHelper(this)
    private var height = 0          // full gap, px (status bar + pill space); 0 = no gap (Compact / Bottom layouts)
    private var visible = 0         // how much of the gap is showing now, px
    private var appliedHeight = -1
    /** Page is scrolled to its very top (from GeckoSession.ScrollDelegate) — only then may a down-drag re-open the gap.
     *  backToTop: arriving at the top with no finger down re-opens the gap (see file header). */
    var rootAtTop = true
        set(v) {
            val arrived = v && !field
            field = v
            if (arrived && !dragging && height > 0 && visible < height) {
                Diag.log("DBG/topgap backToTop visible=$visible -> $height")
                snapAnim.cancel(); snapAnim.setIntValues(visible, height); snapAnim.start()
            }
        }
    /** A nested scroll (finger drag) is in progress: between onNestedScrollAccepted and onStopNestedScroll. */
    private var dragging = false
    /** Gap showing when the current drag started, retained for the lift diagnostic. */
    private var startVisible = 0
    /** A downward pull must finish open if the root reaches its top before lift, even after the last move. */
    private var pulledDown = false
    // DBG/topgap — per-drag counters for the one summary line logged on lift (remove once the phone confirms the fix)
    private var dbgDownDy = 0; private var dbgUpDy = 0; private var dbgBlockedReopen = 0; private var dbgBlockedClose = 0
    /** Called with the visible gap (px) whenever it changes; BrowserScreen fades the top fade / group pill with it. */
    var onGap: (Int) -> Unit = {}
    // gapSnap — journal item 8: a gap left half-open when the finger lifts (or after a fling) snaps to the nearer edge,
    // exactly like Firefox's own toolbar (android-components ViewYTranslationStrategy.snapWithAnimation: nearer edge at
    // the half-height mark, ValueAnimator 150 ms DecelerateInterpolator; EngineViewScrollingGesturesBehavior snaps in
    // stopNestedScroll after a touch scroll; Mozilla bug 1991654 "snap ... when the scroll ends to avoid leaving the
    // toolbar shown in half"). Diag "topGap snap ..." lines. Phone UNVERIFIED.
    private val snapAnim = android.animation.ValueAnimator().apply {
        interpolator = android.view.animation.DecelerateInterpolator(); duration = 150L
        addUpdateListener { visible = it.animatedValue as Int; apply() }
    }
    private var snapAfter = false
    /** Touch capability captured when the nested drag starts, before NestedGeckoView clears it on lift. */
    private var dragInput = page.inputResultDetail

    /** pageAtTop — document position from ScrollDelegate. APZ's TOP flag also includes a hidden dynamic toolbar,
     *  so using its absence here would prevent the very movement needed to reveal the gap. The async callback can
     *  arrive during a drag; onStopNestedScroll also honours a pull that reached the top before lift. */
    private fun pageAtTop(): Boolean = rootAtTop

    /** pageScrolls — may an up-drag close the gap? Only if Gecko says the page can scroll (Mozilla's shouldScroll:
     *  canScrollToBottom || canScrollToTop). While Gecko has not answered for this touch yet, allow it as before; the lift
     *  then re-opens the gap if the answer turned out to be "cannot scroll". Retain the accepted touch's answer for
     *  that lift decision: the child resets its public result to unknown before stopping the nested scroll. */
    private fun pageScrolls(): Boolean {
        val d = if (dragging) dragInput else page.inputResultDetail
        return d.isTouchHandlingUnknown() || d.canScrollToBottom() || d.canScrollToTop()
    }

    init { addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    /** bind — set the gap height for the current layout/tab. [reset] opens it fully (new page / tab switch).
     *  Unchanged Compose SideEffects must not cancel the animation whose onGap callback caused recomposition. */
    fun bind(h: Int, reset: Boolean) {
        if (!reset && appliedHeight == h.coerceAtLeast(0)) return
        snapAnim.cancel()
        val wasOpen = visible >= height
        height = h.coerceAtLeast(0)
        visible = if (reset || wasOpen) height else visible.coerceIn(0, height)
        if (appliedHeight != height) { page.setDynamicToolbarMaxHeight(height); appliedHeight = height }
        apply()
    }

    private fun apply() {
        page.translationY = visible.toFloat()
        page.setVerticalClipping(visible - height)
        onGap(visible)
    }

    override fun onStartNestedScroll(child: View, target: View, axes: Int, type: Int): Boolean =
        height > 0 && target === page && axes and ViewCompat.SCROLL_AXIS_VERTICAL != 0

    override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) {
        helper.onNestedScrollAccepted(child, target, axes, type)
        snapAnim.cancel(); dragInput = page.inputResultDetail; snapAfter = type == ViewCompat.TYPE_TOUCH
        dragging = true; startVisible = visible
        pulledDown = false
        dbgDownDy = 0; dbgUpDy = 0; dbgBlockedReopen = 0; dbgBlockedClose = 0
    }

    override fun onStopNestedScroll(target: View, type: Int) {
        helper.onStopNestedScroll(target, type)
        if ((snapAfter || type == ViewCompat.TYPE_NON_TOUCH) && height > 0 && visible < height) {
            val scrolls = pageScrolls()
            val atTop = pageAtTop()
            val reopening = pulledDown && atTop
            // a page that cannot scroll keeps its content below the pill; a pull-down at the top ends fully open;
            // even if the root callback arrived after the last move; otherwise the nearer edge, as before
            // (Firefox ViewYTranslationStrategy.snapWithAnimation)
            val to = if (!scrolls || reopening || visible >= height / 2f) height else 0
            if (startVisible > 0 || visible > 0 || atTop || dbgBlockedClose > 0) Diag.log("DBG/topgap stop start=$startVisible visible=$visible scrolls=$scrolls atTop=$atTop reopening=$reopening down=$dbgDownDy up=$dbgUpDy blockedReopen=$dbgBlockedReopen blockedClose=$dbgBlockedClose input=${dragInput.inputResult} dirs=${dragInput.scrollDirections} -> $to")
            if (to != visible) {
                com.ivanchanping.safari26.Diag.log("topGap snap $visible->$to of $height")
                snapAnim.setIntValues(visible, to); snapAnim.start()
            }
        }
        snapAfter = false; dragging = false
    }

    override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray, type: Int) {
        if (height <= 0 || target !== page || !page.singlePointer || page.shouldPinOnScreen()) return
        if (dy < 0) pulledDown = true
        if (dy > 0) dbgUpDy += dy else dbgDownDy -= dy
        val c = when {
            dy > 0 && pageScrolls() -> minOf(dy, visible)             // finger up: close the gap first (scrollable page only)
            dy < 0 && pageAtTop() -> maxOf(dy, visible - height)      // finger down at page top: re-open it
            else -> { if (dy > 0) dbgBlockedClose++ else if (dy < 0) dbgBlockedReopen++; 0 }
        }
        if (c != 0) {
            visible -= c
            consumed[1] = c
            apply()   // move the view NOW so NestedGeckoView's offsetInWindow sees it before Gecko gets the event
        }
    }

    override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, type: Int, consumed: IntArray) {}
    override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, type: Int) {}
    override fun getNestedScrollAxes(): Int = helper.nestedScrollAxes
}
