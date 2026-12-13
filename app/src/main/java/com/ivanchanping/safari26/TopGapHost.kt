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
 * 2026-12-11 pullToRefresh (journal item 84, user "pull down to refresh"): a down-drag at the page top (after the Top
 * layout's gap is fully open) pulls the page further down, an iOS-style 8-spoke activity indicator appears in the band
 * above it, and lifting past ARM reloads; the band stays open with a spinning indicator until BrowserScreen sees the reload
 * finish (Tab.loading) and calls endRefresh. Gate (Mozilla NestedGeckoView/SwipeRefreshFeature + bugs 1807072/1917935):
 * only a drag that STARTS at the top may pull, Gecko must say the touch can overscroll the top (respects page touch
 * handlers and CSS overscroll-behavior), and not within PULL_COOLDOWN_MS of a fling arriving at the top (Chrome's
 * cooldown). Not copied from iOS on purpose: the page moves 1:1 with the finger, no rubber-band resistance — Gecko gets
 * every touch offset by how far the view moved, so moving less than the finger would make Gecko draw its own overscroll
 * at the same time. ARM/HOLD sizes are ours, not measured from iOS. Diag "ptr ..." lines. Phone UNVERIFIED.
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
    // bottomInset (2026-12-13, user: a button pinned to the bottom of a page must not sit under our bottom bar). iOS 26
    // lays position:fixed bottom:0 out ABOVE its floating bar (WebKit bug 297779, Simon Fraser: "we chose to have
    // bottom:0 be above the controls"). Gecko does the same for its dynamic toolbar: we use Firefox's own two-toolbar
    // EngineViewClippingBehavior model, max = top gap + bottom bar, clipping = (top shown - top) - (bottom hidden);
    // GeckoDisplay.setVerticalClipping = setFixedBottomOffset ("Tells gecko where to put bottom fixed elements so they
    // are fully visible"). bottomNow < bottomMax while the bar is minimised, so pinned content follows it down.
    private var bottomMax = 0       // px the full bottom bar covers at the bottom of the page view
    private var bottomNow = 0       // px it covers right now
    private var appliedTotal = -1
    /** Page is scrolled to its very top (from GeckoSession.ScrollDelegate) — only then may a down-drag re-open the gap.
     *  backToTop: arriving at the top with no finger down re-opens the gap (see file header). */
    var rootAtTop = true
        set(v) {
            val arrived = v && !field
            field = v
            if (arrived) atTopSince = android.os.SystemClock.uptimeMillis()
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

    // ---- pullToRefresh state (see file header)
    private val dp = context.resources.displayMetrics.density
    private val armPx = (64 * dp).toInt()        // pulled this far when the finger lifts = reload
    private val holdPx = (52 * dp).toInt()       // band kept open under the indicator while the page reloads
    private var pull = 0                         // px the page sits below its normal place
    private var pullOk = false                   // this drag may pull (decided when it starts)
    private var armed = false
    private var atTopSince = 0L                  // uptime when the page last arrived at its top on its own
    /** A pull-to-refresh reload is running (band held open until endRefresh). */
    var refreshing = false
        private set
    var onRefresh: () -> Unit = {}
    var onRefreshing: (Boolean) -> Unit = {}
    private var spin = 0f
    private val pullAnim = android.animation.ValueAnimator().apply {
        interpolator = android.view.animation.DecelerateInterpolator(); duration = 250L
        addUpdateListener { pull = it.animatedValue as Int; apply() }
    }
    private val spinAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 800L; repeatCount = android.animation.ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { spin = it.animatedValue as Float; invalidate() }
    }
    private val spoke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = android.graphics.Paint.Cap.ROUND; strokeWidth = 2.2f * dp; color = 0xFF8E8E93.toInt()
    }

    init {
        addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setWillNotDraw(false)
    }

    /** drawIndicator — iOS-style 8-spoke activity indicator centred in the band above the pulled page. Drawn before the
     *  page, so where they overlap the page covers it. Pulling reveals spokes one by one; refreshing spins them. */
    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        if (pull > 0) {
            val cx = width / 2f
            val cy = visible + minOf(pull, holdPx) / 2f
            val shown = if (refreshing) 8 else ((pull.toFloat() / armPx) * 8).toInt().coerceIn(0, 8)
            val fade = (pull / (holdPx * 0.6f)).coerceIn(0f, 1f)
            val head = (spin * 8).toInt() % 8
            for (i in 0 until shown) {
                val a = Math.toRadians(-90.0 + i * 45.0)
                val c = Math.cos(a).toFloat(); val s = Math.sin(a).toFloat()
                val tone = if (refreshing) 1f - ((head - i + 8) % 8) / 8f * 0.75f else 1f
                spoke.alpha = (255 * fade * tone).toInt()
                canvas.drawLine(cx + c * 5f * dp, cy + s * 5f * dp, cx + c * 9.5f * dp, cy + s * 9.5f * dp, spoke)
            }
        }
        super.dispatchDraw(canvas)
    }

    private fun animatePull(to: Int) {
        pullAnim.cancel()
        if (to == pull) return
        pullAnim.setIntValues(pull, to); pullAnim.start()
    }

    /** pullStep — finger down: the page follows 1:1; finger up: the pull is given back first. */
    private fun pullStep(dy: Int, consumed: IntArray): Boolean {
        if (dy == 0 || (dy > 0 && pull == 0)) return false
        pullAnim.cancel()
        val c = if (dy < 0) dy else minOf(dy, pull)
        pull -= c
        consumed[1] = c
        if (!armed && !refreshing && pull >= armPx) {
            armed = true
            performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 34) android.view.HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            Diag.log("ptr armed pull=$pull")
        } else if (armed && pull < armPx) armed = false
        apply()
        return true
    }

    /** endRefresh — the reload finished (or gave up): close the band. */
    fun endRefresh() {
        if (!refreshing) return
        refreshing = false; spinAnim.cancel(); onRefreshing(false)
        Diag.log("ptr end pull=$pull dragging=$dragging")
        if (!dragging) animatePull(0)
    }

    private fun cancelPull() {
        pullAnim.cancel(); pull = 0; armed = false
        if (refreshing) { refreshing = false; spinAnim.cancel(); onRefreshing(false) }
    }

    /** bind — set the gap height for the current layout/tab. [reset] opens it fully (new page / tab switch).
     *  Unchanged Compose SideEffects must not cancel the animation whose onGap callback caused recomposition. */
    fun bind(h: Int, reset: Boolean) {
        if (!reset && appliedHeight == h.coerceAtLeast(0)) return
        snapAnim.cancel()
        if (reset) cancelPull()   // new page / tab: drop any pull-to-refresh band
        val wasOpen = visible >= height
        height = h.coerceAtLeast(0)
        visible = if (reset || wasOpen) height else visible.coerceIn(0, height)
        applyMax()
        apply()
    }

    /** bindBottom — how much of the page view the bottom bar covers: [max] with the bar full size, [now] at this moment
     *  (0 = no bottom bar: landscape, typing, find, full screen). Called by BrowserScreen from the measured bar top. */
    fun bindBottom(max: Int, now: Int) {
        val m = max.coerceAtLeast(0); val n = now.coerceIn(0, m)
        if (m == bottomMax && n == bottomNow) return
        val maxChanged = m != bottomMax
        bottomMax = m; bottomNow = n
        if (maxChanged) { applyMax(); Diag.log("DBG/bottomInset max=$m now=$n top=$height") }
        apply()
    }

    /** applyMax — GeckoView's dynamic toolbar = top gap + bottom bar. GeckoView resets the clipping to 0 on every change,
     *  so callers apply() right after. */
    private fun applyMax() {
        val total = height + bottomMax
        if (appliedTotal != total) { page.setDynamicToolbarMaxHeight(total); appliedTotal = total }
        appliedHeight = height
    }

    private fun apply() {
        page.translationY = (visible + pull).toFloat()
        // Firefox EngineViewClippingBehavior: "almost fully hidden" (within 2 px) counts as fully hidden (bug 2005988)
        val total = height + bottomMax
        val clip = (visible - height) - (bottomMax - bottomNow)
        page.setVerticalClipping(if (total > 0 && kotlin.math.abs(total + clip) <= 2) -total else clip)
        onGap(visible)
        invalidate()
    }

    // height 0 (Compact / Bottom layouts) still accepts the drag: pull-to-refresh works in every layout
    override fun onStartNestedScroll(child: View, target: View, axes: Int, type: Int): Boolean =
        target === page && axes and ViewCompat.SCROLL_AXIS_VERTICAL != 0

    override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) {
        helper.onNestedScrollAccepted(child, target, axes, type)
        snapAnim.cancel(); dragInput = page.inputResultDetail; snapAfter = type == ViewCompat.TYPE_TOUCH
        dragging = true; startVisible = visible
        pulledDown = false
        pullAnim.cancel(); armed = false
        // Firefox/Chrome rule: decided at the start of the drag (see file header)
        pullOk = rootAtTop && dragInput.canOverscrollTop() &&
            android.os.SystemClock.uptimeMillis() - atTopSince >= PULL_COOLDOWN_MS
        dbgDownDy = 0; dbgUpDy = 0; dbgBlockedReopen = 0; dbgBlockedClose = 0
    }

    override fun onStopNestedScroll(target: View, type: Int) {
        helper.onStopNestedScroll(target, type)
        if (pull > 0 && !pullAnim.isRunning) {
            val to = when {
                armed && !refreshing -> {
                    refreshing = true; spinAnim.start(); onRefreshing(true); onRefresh(); holdPx
                }
                refreshing && pull >= holdPx / 2 -> holdPx
                else -> 0
            }
            Diag.log("ptr lift pull=$pull armed=$armed refreshing=$refreshing input=${dragInput.inputResult} -> $to")
            animatePull(to)
        }
        armed = false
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
        if (target !== page || !page.singlePointer || page.shouldPinOnScreen()) return
        // pullToRefresh first: an existing pull is given back before anything else; a new one needs the gap fully open
        if ((pull > 0 || (dy < 0 && pullOk && visible >= height && pageAtTop())) && pullStep(dy, consumed)) return
        if (height <= 0) return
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

    private companion object {
        /** No pull for this long after the page arrived at its top on its own (Chrome-style cooldown, bug 1807072). */
        const val PULL_COOLDOWN_MS = 400L
    }
}
