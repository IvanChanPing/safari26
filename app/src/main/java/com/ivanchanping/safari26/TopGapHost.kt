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
 * Known limits (Codex review 2026-12-09, from Mozilla source): no fling continuation through a half-open gap; re-opening
 * relies on the async scroll callback (rootAtTop); multi-finger and text-selection drags are left to Gecko.
 * Status: compile/CI only, on-device feel UNVERIFIED.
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
    /** Page is scrolled to its very top (from GeckoSession.ScrollDelegate) — only then may a down-drag re-open the gap. */
    var rootAtTop = true
    /** Called with the visible gap (px) whenever it changes; BrowserScreen fades the top fade / group pill with it. */
    var onGap: (Int) -> Unit = {}

    init { addView(page, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    /** bind — set the gap height for the current layout/tab. [reset] opens it fully (new page / tab switch). */
    fun bind(h: Int, reset: Boolean) {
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

    override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) =
        helper.onNestedScrollAccepted(child, target, axes, type)

    override fun onStopNestedScroll(target: View, type: Int) = helper.onStopNestedScroll(target, type)

    override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray, type: Int) {
        if (height <= 0 || target !== page || !page.singlePointer || page.shouldPinOnScreen()) return
        val c = when {
            dy > 0 -> minOf(dy, visible)                              // finger up: close the gap first
            dy < 0 && rootAtTop -> maxOf(dy, visible - height)        // finger down at page top: re-open it
            else -> 0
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
