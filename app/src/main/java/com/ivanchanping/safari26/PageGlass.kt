package com.ivanchanping.safari26

import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Purpose: expose the compositor screenshot handle without acquiring a second display or replacing GeckoView.
 * Invocation: Browser.ensureSession, including restored and window.open tabs. Contract: GeckoView receives exactly
 * super's handle; release preserves Gecko's identity checks. No input, IME, accessibility or surface ownership changes.
 * Verification: signatures and ownership bytecode checked in cached Gecko 162; CI compiles and phone exercises it. */
internal class GlassSession(settings: GeckoSessionSettings) : GeckoSession(settings) {
    var glassDisplay: GeckoDisplay? = null
        private set
    var glassDisplayChanged: (() -> Unit)? = null
    var glassFirstComposite: (() -> Unit)? = null

    override fun acquireDisplay(): GeckoDisplay = super.acquireDisplay().also {
        glassDisplay = it
        glassDisplayChanged?.invoke()
    }

    override fun releaseDisplay(display: GeckoDisplay) {
        super.releaseDisplay(display)
        glassDisplay = null
        glassDisplayChanged?.invoke()
    }
}

// Quarter linear resolution bounds readback/allocation; 32 ms caps requests, not the live Gecko frame rate.
private const val GLASS_DOWNSAMPLE = 4
private const val GLASS_CAPTURE_INTERVAL_MS = 32L
private const val GLASS_RETRY_MS = 1000L
private const val GLASS_LOG_INTERVAL_MS = 2000L
private const val GLASS_SCROLL_STATS_MS = 1000L
private val glassBlur = HazeBlurStyle {
    blurRadius(18.dp)
    noiseFactor(0f)
    backgroundColor(Color.Transparent)
    colorEffects(emptyList())
}

/** Purpose: per-page source identity and disposable images, separate from persisted overview thumbnails.
 * Invocation: rememberPageGlass keys it by tab/session/navigation. Contract: only strips, Start Page and swipe page
 * previews join this HazeState. Menus/overview never join. Drop references on departure; never recycle a published
 * bitmap while HWUI can still read it. Verification: source ownership review; runtime image age goes through Diag. */
internal class PageGlassState(val private: Boolean, val startPage: Boolean) {
    val haze = HazeState()
    val targets = mutableMapOf<Any, LayoutCoordinates>()
    var frames by mutableStateOf<List<GlassFrame>>(emptyList())
    var viewport by mutableStateOf<GlassViewport?>(null)
    var allowed by mutableStateOf(false)
    var root by mutableStateOf(Offset.Zero)
    var preview: LayoutCoordinates? = null
    private val lastLogs = mutableMapOf<String, Long>()

    fun log(kind: String, message: () -> String) {
        val now = SystemClock.uptimeMillis()
        if (now - (lastLogs[kind] ?: -GLASS_LOG_INTERVAL_MS) >= GLASS_LOG_INTERVAL_MS) {
            lastLogs[kind] = now
            Diag.log("glass $kind ${message()}")
        }
    }

    fun clear() { frames = emptyList(); viewport = null }

    fun ready(bounds: Rect): Boolean {
        if (!allowed || Build.VERSION.SDK_INT < 31) return false
        if (startPage) return true
        if (preview?.takeIf { it.isAttached }?.boundsInWindow()?.overlaps(bounds) == true) return true
        val v = viewport ?: return false
        return frames.any { v.window(it.crop).overlaps(bounds) }
    }
}

internal data class GlassCrop(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    fun androidRect() = android.graphics.Rect(left, top, right, bottom)
}

internal data class GlassFrame(val slot: Int, val crop: GlassCrop, val bitmap: Bitmap, val started: Long)

/** Surface-local pixels map to the actual child view's window position, including TopGapHost and tab-swipe translation. */
internal data class GlassViewport(val x: Int, val y: Int, val width: Int, val height: Int, val pixelsW: Int, val pixelsH: Int) {
    fun window(crop: GlassCrop) = Rect(
        x + crop.left * width.toFloat() / pixelsW, y + crop.top * height.toFloat() / pixelsH,
        x + crop.right * width.toFloat() / pixelsW, y + crop.bottom * height.toFloat() / pixelsH,
    )

    fun crop(bounds: Rect, pad: Float): GlassCrop? {
        val l = floor((bounds.left - pad - x) * pixelsW / width).toInt().coerceIn(0, pixelsW)
        val t = floor((bounds.top - pad - y) * pixelsH / height).toInt().coerceIn(0, pixelsH)
        val r = ceil((bounds.right + pad - x) * pixelsW / width).toInt().coerceIn(0, pixelsW)
        val b = ceil((bounds.bottom + pad - y) * pixelsH / height).toInt().coerceIn(0, pixelsH)
        return GlassCrop(l, t, r, b).takeIf { r > l && b > t }
    }
}

internal val LocalPageGlass = staticCompositionLocalOf<PageGlassState?> { null }

/** Purpose: share one capture budget across every page generation, even when an old request has not completed.
 * Invocation: BrowserScreen, once for its existing page host. Contract: all calls/UI callbacks stay on main; lifecycle
 * stop/detach invalidates images, and late results cannot enter another tab. First-composite re-arms callbacks cleared
 * by Gecko compositor detach. APZ scroll/zoom notifications dirty strips even without layer updates or Android draws.
 * No frame polling: compositor motion/draws, layout pre-draws and one coalesced delayed pump drive captures.
 * Verification: exact 162 callback/capture bytecode plus PSI syntax; device timings and gestures require CI/phone. */
@Composable
internal fun rememberPageGlass(view: InsetGeckoView, session: GeckoSession?, tabId: Long?, navigation: String?,
                              private: Boolean, enabled: Boolean): PageGlassState {
    val state = remember(tabId, session, navigation, private) { PageGlassState(private, navigation == null) }
    val controller = remember(view) { GlassCapture(view) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    SideEffect { controller.bind(state, session as? GlassSession, enabled) }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) controller.foreground(true)
            if (event == Lifecycle.Event.ON_STOP) controller.foreground(false)
        }
        lifecycle.addObserver(observer)
        controller.foreground(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        controller.attach()
        onDispose { lifecycle.removeObserver(observer); controller.dispose() }
    }
    return state
}

/** Purpose: keep the glass's hidden page strips fresh during scroll, fling and pinch zoom.
 * Invocation: Gecko's UI-thread CompositorScrollDelegate plus the existing layer/geometry callbacks.
 * Contract: the displayed session's compositor-scroll delegate belongs to this controller; Browser's ordinary
 * ScrollDelegate and BrowserScreen's draw observer remain independent. Motion coalesces into dirty crops without
 * advancing generation, so in-flight images can publish while the page moves. One request and the 32 ms cap remain.
 * A one-second Diag summary compares layer/motion callbacks with actual starts/publications, latency and oldest image age, including stalled
 * requests; it stops after a quiet window or lifecycle departure. No page content or coordinates are logged.
 * Verification: exact Gecko 162 API/bytecode and Kotlin PSI; CI/phone scroll/fling/pinch checks use glass scroll lines.
 * Visual: existing address/toolbar capsules and floating circles update their backdrop; geometry/style is unchanged. */
private class GlassCapture(private val view: InsetGeckoView) : ViewTreeObserver.OnPreDrawListener,
    View.OnAttachStateChangeListener, GeckoSession.CompositorScrollDelegate {
    private val main = Handler(Looper.getMainLooper())
    private var state: PageGlassState? = null
    private var session: GlassSession? = null
    private var display: GeckoDisplay? = null
    private var enabled = false
    private var foreground = false
    private var disposed = false
    private var generation = 0L
    private var inFlight = false
    private var scheduled = false
    private var rearm = false
    private var captureReady = false
    private var lastStart = -GLASS_CAPTURE_INTERVAL_MS
    private var retryAt = 0L
    private var regions = emptyList<GlassCrop>()
    private val dirty = mutableSetOf<GlassCrop>()
    private val draw = Runnable { layerUpdates++; dirty.addAll(regions); schedule() }
    private val composite: () -> Unit = { rearm = true; dirty.addAll(regions); schedule() }
    private val changed: () -> Unit = { generation++; captureReady = false; state?.clear(); rearm = true; schedule() }
    private val pump = Runnable { scheduled = false; refresh(); capture() }
    private var statsScheduled = false
    private var statsStarted = 0L
    private var motionUpdates = 0
    private var layerUpdates = 0
    private var captureStarts = 0
    private var capturePublished = 0
    private var captureFailures = 0
    private var captureDiscarded = 0
    private var captureTotalMs = 0L
    private var captureMaxMs = 0L
    private val stats = Runnable { reportMotionStats() }

    override fun onScrollChanged(session: GeckoSession, update: GeckoSession.ScrollPositionUpdate) {
        if (session !== this.session || disposed || !enabled || !foreground || !view.isAttachedToWindow) return
        if (!statsScheduled) {
            resetStats(); statsStarted = SystemClock.uptimeMillis(); statsScheduled = true
            main.postDelayed(stats, GLASS_SCROLL_STATS_MS)
        }
        motionUpdates++ // includes compositor fling, horizontal scroll and zoom-only changes, without touch polling
        dirty.addAll(regions)
        schedule()
    }

    private fun resetStats() {
        motionUpdates = 0; layerUpdates = 0; captureStarts = 0; capturePublished = 0; captureFailures = 0; captureDiscarded = 0
        captureTotalMs = 0L; captureMaxMs = 0L
    }

    private fun stopStats() {
        main.removeCallbacks(stats); statsScheduled = false; resetStats()
    }

    private fun reportMotionStats() {
        val now = SystemClock.uptimeMillis()
        val s = state
        val moving = motionUpdates > 0
        val completed = capturePublished + captureDiscarded
        val age = s?.frames?.maxOfOrNull { now - it.started } ?: -1L
        Diag.log("glass scroll windowMs=${now - statsStarted} updates=$motionUpdates layers=$layerUpdates starts=$captureStarts " +
            "captures=$capturePublished discarded=$captureDiscarded failed=$captureFailures ageMs=$age " +
            "captureAvgMs=${if (completed > 0) captureTotalMs / completed else 0} captureMaxMs=$captureMaxMs " +
            "inFlightMs=${if (inFlight) now - lastStart else 0} regions=${regions.size} dirty=${dirty.size}")
        resetStats(); statsStarted = now
        if (moving && !disposed && enabled && foreground && s?.allowed == true && view.isAttachedToWindow) {
            main.postDelayed(stats, GLASS_SCROLL_STATS_MS)
        } else statsScheduled = false
    }

    fun attach() { disposed = false; view.addOnAttachStateChangeListener(this); addPreDraw(); rearm = true; schedule() }
    private fun addPreDraw() {
        if (view.viewTreeObserver.isAlive) {
            view.viewTreeObserver.removeOnPreDrawListener(this)
            view.viewTreeObserver.addOnPreDrawListener(this)
        }
    }

    fun bind(next: PageGlassState, nextSession: GlassSession?, on: Boolean) {
        if (state !== next || session !== nextSession) {
            main.removeCallbacks(pump); scheduled = false
            stopStats()
            unhook(); state?.allowed = false; state?.clear()
            generation++; captureReady = false; state = next; session = nextSession; display = null
            regions = emptyList(); dirty.clear(); retryAt = 0L; rearm = true
            nextSession?.glassDisplayChanged = changed
            nextSession?.glassFirstComposite = composite
            nextSession?.setCompositorScrollDelegate(this)
        }
        if (enabled != on) {
            enabled = on; generation++; captureReady = false
            if (!on) { stopStats(); next.clear(); session?.compositorController?.removeDrawCallback(draw); rearm = true }
        }
        next.allowed = on && foreground && view.isAttachedToWindow
        schedule()
    }

    fun foreground(on: Boolean) {
        if (foreground == on) return
        foreground = on; generation++; rearm = true; captureReady = false
        if (!on) { stopStats(); state?.allowed = false; state?.clear(); dirty.clear(); session?.compositorController?.removeDrawCallback(draw) }
        schedule()
    }

    private fun unhook() {
        session?.compositorController?.removeDrawCallback(draw)
        if (session?.compositorScrollDelegate === this) session?.setCompositorScrollDelegate(null)
        session?.glassDisplayChanged = null; session?.glassFirstComposite = null
    }

    fun dispose() {
        disposed = true; generation++; captureReady = false; unhook()
        stopStats()
        main.removeCallbacks(pump); scheduled = false
        view.removeOnAttachStateChangeListener(this)
        if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnPreDrawListener(this)
        state?.allowed = false; state?.clear(); state = null; session = null; dirty.clear()
        // The outstanding native request still owns the single slot until completion. Its unpublished result is dropped.
    }

    override fun onViewAttachedToWindow(v: View) { addPreDraw(); rearm = true; schedule() }
    override fun onViewDetachedFromWindow(v: View) {
        stopStats()
        generation++; captureReady = false; state?.allowed = false; state?.clear(); rearm = true
        session?.compositorController?.removeDrawCallback(draw)
        if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnPreDrawListener(this)
    }
    override fun onPreDraw(): Boolean { refresh(); schedule(); return true }

    private fun surface(v: View): View? {
        if (v is SurfaceView || v is TextureView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) surface(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun refresh() {
        // Central eligibility gate: a missing/released display must not leave the last good handle usable by capture().
        captureReady = false
        val s = state ?: return
        val active = enabled && foreground && view.isAttachedToWindow && view.windowVisibility == View.VISIBLE
        s.allowed = active
        if (!active || Build.VERSION.SDK_INT < 31 || s.startPage) {
            if (!active) { stopStats(); s.clear(); session?.compositorController?.removeDrawCallback(draw); rearm = true }
            dirty.clear()
            s.log("fallback") { if (Build.VERSION.SDK_INT < 31) "api-below-31" else if (!active) "inactive/fullscreen/overview" else "compose-start-page" }
            return
        }
        val session = session
        if (session == null || !session.isOpen || view.session !== session || session.glassDisplay == null) {
            s.clear(); s.log("skipped") { "display-unavailable" }; return
        }
        if (display !== session.glassDisplay || rearm) {
            // This executes outside notifyDrawCallbacks' iterator, including after a same-session compositor restart.
            session.compositorController.removeDrawCallback(draw)
            session.compositorController.addDrawCallback(draw)
            if (display !== session.glassDisplay) { generation++; s.clear() }
            display = session.glassDisplay; rearm = false; dirty.addAll(regions)
        }
        val child = surface(view) ?: view
        val bounds = android.graphics.Rect(); session.getSurfaceBounds(bounds)
        if (child.width <= 0 || child.height <= 0 || bounds.width() <= 0 || bounds.height() <= 0) {
            s.clear(); s.log("skipped") { "empty-surface" }; return
        }
        val loc = IntArray(2); child.getLocationInWindow(loc)
        val viewport = GlassViewport(loc[0], loc[1], child.width, child.height, bounds.width(), bounds.height())
        val old = s.viewport
        if (old != viewport) {
            generation++
            if (old == null || old.width != viewport.width || old.height != viewport.height ||
                old.pixelsW != viewport.pixelsW || old.pixelsH != viewport.pixelsH) s.frames = emptyList()
            // Translation moves existing surface-local strips with the page; mismatched in-flight geometry is discarded.
            s.viewport = viewport; dirty.addAll(regions)
        }
        // 48 dp includes the 18 dp blur's outer samples and the inward edge lens; never capture a full-page union.
        val pad = 48f * view.resources.displayMetrics.density
        val crops = s.targets.values.filter { it.isAttached }.map { it.boundsInWindow() }
            .filter { it.width > 0f && it.height > 0f }.mapNotNull { viewport.crop(it, pad) }.sortedBy { it.top }
        val merged = mutableListOf<GlassCrop>()
        for (crop in crops) {
            val last = merged.lastOrNull()
            if (last != null && crop.top <= last.bottom) merged[merged.lastIndex] = GlassCrop(
                minOf(last.left, crop.left), last.top, maxOf(last.right, crop.right), maxOf(last.bottom, crop.bottom))
            else merged.add(crop)
        }
        if (regions != merged) {
            generation++ // includes IME/bar target motion even when the surface itself was not resized
            regions = merged; dirty.retainAll(regions.toSet()); dirty.addAll(regions)
            s.frames = s.frames.filter { it.slot < regions.size }
        }
        captureReady = true
        if (regions.isEmpty()) s.log("skipped") { "no-bar-intersects-page" }
    }

    private fun schedule() {
        if (inFlight) state?.log("skipped") { "capture-in-flight" }
        if (disposed || !enabled || !foreground || !view.isAttachedToWindow || scheduled || inFlight || (!rearm && dirty.isEmpty())) return
        scheduled = true
        val at = maxOf(SystemClock.uptimeMillis(), lastStart + GLASS_CAPTURE_INTERVAL_MS, retryAt)
        main.postAtTime(pump, at)
    }

    private fun capture() {
        val s = state ?: return
        if (!captureReady || !s.allowed || s.startPage || Build.VERSION.SDK_INT < 31 || inFlight) return
        val d = display ?: return
        val crop = regions.filter { it in dirty }.minByOrNull { r -> s.frames.firstOrNull { it.slot == regions.indexOf(r) }?.started ?: Long.MIN_VALUE } ?: return
        val slot = regions.indexOf(crop)
        val ticket = generation
        val owner = session
        val width = (crop.width + GLASS_DOWNSAMPLE - 1) / GLASS_DOWNSAMPLE
        val height = (crop.height + GLASS_DOWNSAMPLE - 1) / GLASS_DOWNSAMPLE
        val started = SystemClock.uptimeMillis()
        inFlight = true; lastStart = started; dirty.remove(crop)
        captureStarts++
        s.log("capture-start") { "strip=${width}x$height source=${crop.width}x${crop.height}" }
        try {
            d.screenshot().source(crop.androidRect()).size(width, height).capture().accept({ bitmap ->
                inFlight = false
                if (state === s) {
                    val elapsed = SystemClock.uptimeMillis() - started
                    captureTotalMs += elapsed; captureMaxMs = maxOf(captureMaxMs, elapsed)
                }
                // Re-read authoritative geometry/lifecycle before publishing, even if a resize preceded its pre-draw.
                if (!disposed) refresh()
                if (bitmap != null && !disposed && captureReady && state === s && session === owner &&
                    generation == ticket && s.allowed && owner?.glassDisplay === d && crop in regions) {
                    s.frames = s.frames.filter { it.slot != slot } + GlassFrame(slot, crop, bitmap, started)
                    capturePublished++
                    s.log("capture-done") { "ms=${SystemClock.uptimeMillis() - started} strip=${width}x$height" }
                } else {
                    if (state === s) captureDiscarded++
                    bitmap?.recycle() // never published to Compose/HWUI
                    s.log("skipped") { "stale-generation ms=${SystemClock.uptimeMillis() - started}" }
                    dirty.addAll(regions)
                }
                schedule()
            }, { error -> failed(s, ticket, started, error) })
        } catch (error: Exception) { failed(s, ticket, started, error) }
    }

    private fun failed(s: PageGlassState, ticket: Long, started: Long, error: Throwable?) {
        inFlight = false
        if (state === s) captureFailures++
        if (state === s && generation == ticket) {
            s.frames = emptyList(); retryAt = SystemClock.uptimeMillis() + GLASS_RETRY_MS; dirty.addAll(regions)
        }
        // No URL, tab id, exception text or pixels: failures can contain site data in their messages.
        s.log("capture-failed") { "ms=${SystemClock.uptimeMillis() - started} reason=${error?.javaClass?.simpleName} fallback=fill" }
        schedule()
    }
}

/** Purpose/Visual: small hidden source canvases at the page's actual strip positions, behind the existing AndroidView.
 * Invocation: BrowserScreen before pageView. Contract: only these quarter-resolution compositor images enter Haze;
 * an outer recording layer is never drawn, so sources cannot flash through Reader's live-page fade. Per-page keys
 * release the recording layers on departure. No screenshot is saved or logged.
 * Verification: source-coordinate mapping review; compare numbered page lines through bars on the CI-built phone app. */
@Composable
internal fun PageGlassSources(state: PageGlassState) {
    val density = LocalDensity.current
    val viewport = state.viewport
    Box(Modifier.onGloballyPositioned { state.root = it.localToWindow(Offset.Zero) }) {
        if (state.allowed && viewport != null) state.frames.forEach { frame ->
            key(state, frame.slot) {
            val hidden = rememberGraphicsLayer()
            val rect = viewport.window(frame.crop)
            Canvas(Modifier.absoluteOffset { IntOffset((rect.left - state.root.x).roundToInt(), (rect.top - state.root.y).roundToInt()) }
                .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
                .drawWithContent { hidden.record { this@drawWithContent.drawContent() } }
                .hazeSource(state.haze)) {
                drawImage(frame.bitmap.asImageBitmap(), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            }
            }
        }
    }
}

// BarGlassFill (2026-12-12): white mix of the page glass. Solved from two iPhone references: the forest Start Page shot
// (top bar #90A288 over forest #32451E -> 0.46-0.50 white) and the light apple.com shot (#F5F5F7 -> #FBFBFC, only
// 10 levels of headroom, consistent with ~0.47 within 1 level). Was OvButtonFill 0x9E (0.62): too milky on dark pages.
internal val BarGlassFill = Color(0x78FFFFFF)

/** Purpose/Visual: bar background only: 18 dp page blur, translucent overview-white/dark tint and a 0.75 dp bright rim.
 * Invocation: every address/toolbar capsule and page-floating circle/chip. Contract: record the Haze backdrop separately
 * from foreground children; only the backdrop layer receives the API-33 lens. All original gestures, clipping, sizes,
 * shadows and explicit tweens remain with their callers. Strength preserves the existing More-menu glass fade.
 * Verification: PSI and source/API review; CI/phone must check lens edges, IME, lift, mini and tab-swipe transitions. */
@Composable
// overlay/rim (item 82, 2026-12-11): the Bottom panel's inner address field is the panel glass plus a slightly darker
// tint and NO bright rim on iOS (shot 1071 at 3 px/pt: panel 245 -> field 235, edge steps straight from 245 to 235).
// overlay is drawn over the white tint; rim scales the rim alpha (1 = every other bar, unchanged).
// fill (2026-12-12) replaces the white tint itself: the iPhone field shows the page through it (blue button
// behind it reads #D7E9FC) and sits BELOW the page tone (#EEF0F2 on page #F5F5F7) = page + ~2.4 % black, no white.
internal fun Modifier.pageGlass(fallback: Color, shape: Shape = CircleShape, strength: Float = 1f, lensRadius: Dp? = null,
                                overlay: Color = Color.Transparent, rim: Float = 1f, fill: Color? = null): Modifier {
    val state = LocalPageGlass.current ?: return background(fallback.copy(alpha = fallback.alpha * strength))
    if (Build.VERSION.SDK_INT < 31) return background(fallback.copy(alpha = fallback.alpha * strength))
    return key(state) {
    val token = remember { Any() }
    var coordinates by remember(state) { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(state, token) { onDispose { state.targets.remove(token) } }
    val backdrop = rememberGraphicsLayer()
    val foreground = rememberGraphicsLayer()
    val lens = remember(state) { if (Build.VERSION.SDK_INT >= 33) GlassLens.create(state) else null }
    val input = remember(state) { HazeInput.Sources(state.haze, retention = HazeSourceRetention.ClearWhenUnavailable) }
    onGloballyPositioned { coordinates = it; state.targets[token] = it }
        .drawWithContent {
            backdrop.record { this@drawWithContent.drawContent() }
            val bounds = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
            val ready = state.ready(bounds)
            backdrop.alpha = strength
            backdrop.renderEffect = if (ready && Build.VERSION.SDK_INT >= 33) lens?.effect(size, density, lensRadius?.toPx()) else null
            if (ready) {
                drawLayer(backdrop)
                drawRect(if (state.private) Color(0xB33A3A3C).copy(alpha = 0.70f * strength)
                    else (fill ?: BarGlassFill).let { it.copy(alpha = it.alpha * strength) })
                if (overlay.alpha > 0f) drawRect(overlay.copy(alpha = overlay.alpha * strength))
                if (rim > 0f) drawOutline(shape.createOutline(size, layoutDirection, this),
                    (if (state.private) Color(0x55FFFFFF) else OvButtonRim).copy(alpha =
                        (if (state.private) 0.33f else OvButtonRim.alpha) * strength * rim), style = Stroke(0.75.dp.toPx()))
                state.log("draw") {
                    val viewport = state.viewport
                    val age = state.frames.filter { viewport?.window(it.crop)?.overlaps(bounds) == true }
                        .maxOfOrNull { SystemClock.uptimeMillis() - it.started }
                    "mode=${if (backdrop.renderEffect != null) "lens" else "blur"} ageMs=${age ?: 0} source=${if (state.startPage) "compose" else "gecko"}"
                }
            } else {
                drawRect(fallback.copy(alpha = fallback.alpha * strength))
                state.log("fallback") { "mode=fill reason=${if (!state.allowed) "inactive" else "no-strip-at-bar"}" }
            }
            drawLayer(foreground)
        }
        .hazeBlur(input = input, style = glassBlur)
        .drawWithContent { foreground.record { this@drawWithContent.drawContent() } }
    }
}

/** Purpose: GPU displacement of the already blurred background, strongest in a narrow rounded edge band.
 * Invocation: pageGlass on API 33+. Contract: never filters labels/icons; shader construction failure degrades to blur.
 * Sampling stays inside the background layer, so a rounded rim cannot pull transparent pixels from outside its crop.
 * Android/Skia copy builder uniforms into each RenderEffect: create after setting geometry and cache by geometry,
 * never share a pre-uniform filter or mutate an already published effect. Effect failure also degrades to blur.
 * Verification: Android RuntimeShader/RenderEffect contracts read; actual GPU compilation/appearance is a phone check. */
@RequiresApi(33)
private class GlassLens private constructor(private val shader: android.graphics.RuntimeShader, private val state: PageGlassState) {
    private var renderEffect: androidx.compose.ui.graphics.RenderEffect? = null
    private var lastSize = Size.Zero
    private var lastDensity = 0f
    private var lastCorner = 0f
    private var failed = false
    fun effect(size: Size, density: Float, radius: Float?): androidx.compose.ui.graphics.RenderEffect? {
        if (failed || size.width <= 0f || size.height <= 0f) return null
        val corner = minOf(radius ?: Float.MAX_VALUE, size.width / 2f, size.height / 2f)
        if (size == lastSize && density == lastDensity && corner == lastCorner) return renderEffect
        return try {
            shader.setFloatUniform("extent", size.width, size.height)
            shader.setFloatUniform("corner", corner)
            shader.setFloatUniform("band", 10f * density)
            shader.setFloatUniform("depth", 5f * density)
            android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "page").asComposeRenderEffect().also {
                renderEffect = it; lastSize = size; lastDensity = density; lastCorner = corner
            }
        } catch (error: IllegalArgumentException) {
            failed = true; renderEffect = null
            state.log("lens-failed") { "reason=${error.javaClass.simpleName} fallback=blur" }; null
        }
    }

    companion object {
        fun create(state: PageGlassState): GlassLens? = try {
            GlassLens(android.graphics.RuntimeShader("""
                uniform shader page;
                uniform float2 extent;
                uniform float corner;
                uniform float band;
                uniform float depth;
                half4 main(float2 p) {
                    float2 halfSize = extent * 0.5;
                    float radius = corner;
                    float2 q = abs(p - halfSize) - (halfSize - radius);
                    float2 outside = max(q, float2(0.0));
                    float distance = length(outside) + min(max(q.x, q.y), 0.0) - radius;
                    float2 normal = outside / max(length(outside), 0.001);
                    normal *= sign(p - halfSize);
                    float edge = 1.0 - smoothstep(0.0, band, max(-distance, 0.0));
                    float2 sampleAt = clamp(p - normal * depth * edge * edge, float2(0.5), extent - 0.5);
                    return page.eval(sampleAt);
                }
            """.trimIndent()), state)
        } catch (error: IllegalArgumentException) {
            state.log("lens-failed") { "reason=${error.javaClass.simpleName} fallback=blur" }; null
        }
    }
}
