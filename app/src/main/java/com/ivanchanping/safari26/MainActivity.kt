package com.ivanchanping.safari26

import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.graphics.Color as AColor

/**
 * MainActivity — hosts the iOS 26 Safari start page (StartPage.kt). Edge-to-edge with dark status-bar icons on the
 * light grouped background, as on iOS.
 */
class MainActivity : ComponentActivity() {
    /**
     * Purpose: prefer 90 Hz during page/UI motion without pinning a display mode while reading.
     * Invocation: activity touch/draw events and BrowserScreen's Gecko compositor draw callback.
     * Contract: main-thread only; one 800 ms quiet window (the existing JankProbe burst window) after the LAST
     * real motion event, rechecked before releasing the vote. No periodic frame producer. Attribute-change redraws
     * are ignored for 100 ms so releasing a vote cannot boost itself. Gecko/touch signals bypass that UI-only guard.
     * Display and draw observers exist only between onStart/onStop; pending work is removed on stop.
     * Verification: static API/source review; GitHub builds and the phone's DBG/jank refresh lines test the result.
     * Visual: browser page scrolling and all animated Safari overlays prefer 90 Hz; idle content has no rate vote.
     */
    private val refreshHandler = Handler(Looper.getMainLooper())
    private var refreshStarted = false
    private var requestedHz = 0f
    private var lastMotion = 0L
    private var ignoreUiDrawUntil = 0L
    private val releaseRefresh = object : Runnable {
        override fun run() {
            if (!refreshStarted) return
            val remaining = REFRESH_QUIET_MS - (SystemClock.uptimeMillis() - lastMotion)
            if (remaining > 0) refreshHandler.postDelayed(this, remaining)
            else requestRefresh(0f, "idle")
        }
    }
    private val uiDrawMotion = Runnable { if (SystemClock.uptimeMillis() >= ignoreUiDrawUntil) noteMotion() }
    private val uiDraw = ViewTreeObserver.OnDrawListener {
        // Window attributes must not be changed while Android is traversing the view tree.
        refreshHandler.removeCallbacks(uiDrawMotion); refreshHandler.post(uiDrawMotion)
    }
    private val displayChanges = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            if (id == refreshDisplay()?.displayId) logRefresh("displayChanged")
        }
    }
    private companion object {
        const val MOTION_HZ = 90f
        const val REFRESH_QUIET_MS = 800L
        const val ATTRIBUTE_REDRAW_MS = 100L
    }
    // v0.2: owns the Browser (engine + data) and Ui (overlay state); provides website runtime permissions,
    // the Locked Private Browsing unlock prompt, and http(s) links opened from other apps.
    private lateinit var browser: Browser
    private val ui = Ui()
    private var permDone: ((Boolean) -> Unit)? = null
    /** Voice Search (address-bar long-press menu): Android speech recognizer; the first result is loaded like typed text. */
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        Diag.log("voiceSearch result=${text != null}")
        val into = browser.voiceInto; browser.voiceInto = null   // tab-search mic: words go into its field (cleared even on cancel)
        if (!text.isNullOrBlank()) { if (into != null) into(text) else browser.currentTab?.let { browser.load(it, text) } }
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        permDone?.invoke(r.values.all { it }); permDone = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        Diag.start()
        // Android 16 ARR stays enabled; a rate preference must not become a fixed mode/resolution request.
        if (Build.VERSION.SDK_INT >= 36) window.setFrameRatePowerSavingsBalanced(true)
        browser = Browser(this).apply {
            onLinkLongPress = { tab, el ->
                val isImage = el.linkUri == null
                ui.link = LinkSpec(tab, (el.linkUri ?: el.srcUri ?: "").toString(), (el.title ?: el.linkText ?: "").toString(), isImage,
                    fromRight = browser.lastTouchFrac > 0.5f)
                Diag.log("linkMenu side=${if (browser.lastTouchFrac > 0.5f) "right" else "left"} x=${"%.2f".format(browser.lastTouchFrac)}")
            }
            onPermissionAsk = { ui.permission = it }
            prompt.show = { ui.webAlert = it }
            prompt.toast = { ui.toast = it }               // website alert/confirm/prompt/<select> glass alert (WebPrompts.kt)
            onExtensionPopup = { title, session -> ui.extPopup = title to session }   // add-on popup / options page sheet
            onExtensionAsk = { name, what, answer -> ui.confirm = ConfirmSpec("Add “$name”?", what, "Add", onNo = { answer(false) }) { answer(true) } }
            onToast = { ui.toast = it }
            onUserScriptOffer = { s ->
                ui.confirm = ConfirmSpec("Add “${s.name}”?", (if (s.description.isNotEmpty()) s.description + "\n\n" else "") +
                    "User scripts can read and change the websites they run on. Only add scripts you trust.", "Add") {
                    ui.toast = UserScripts.add(s)
                }
            }
            onVoiceSearch = {
                runCatching { voiceLauncher.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)) }
                    .onFailure { voiceInto = null; Diag.log("voiceSearch: $it"); ui.toast = "Voice search isn't available on this phone" }
            }
            onAndroidPermissions = { perms, done -> permDone = done; permLauncher.launch(perms) }
            // Full-screen video: hide our bars (BrowserScreen) and Android's status/navigation bars.
            onFullScreen = { _, full ->
                ui.fullscreen = full
                val c = WindowCompat.getInsetsController(window, window.decorView)
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (full) c.hide(WindowInsetsCompat.Type.systemBars()) else c.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        handleIntent(intent)
        setContent {
            // Private Browsing blocks screenshots / screen recording, as Firefox does by default
            // (Fenix Settings.allowScreenshotsInPrivateMode = false -> FLAG_SECURE while in private mode).
            val private = browser.space == SPACE_PRIVATE
            androidx.compose.runtime.LaunchedEffect(private) {
                if (private) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            BrowserScreen(browser, ui, ::unlockPrivate)
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        // geminiSearch — "search the web" from Gemini/AppFunctions (GeminiFunctions.searchTheWeb): words -> chosen engine, new tab
        if (i?.action == Intent.ACTION_WEB_SEARCH) {
            val q = i.getStringExtra(android.app.SearchManager.QUERY)?.trim().orEmpty()
            if (q.isNotEmpty()) browser.newTab(if (browser.space == SPACE_PRIVATE) browser.home else browser.space, browser.toUrl(q, private = false))
            return
        }
        val url = i?.data?.toString() ?: return
        if (i.action == Intent.ACTION_VIEW && (url.startsWith("http://") || url.startsWith("https://"))) {
            browser.newTab(if (browser.space == SPACE_PRIVATE) browser.home else browser.space, url)
        }
    }

    override fun onStart() {
        super.onStart()
        Updater.onOpen(this, ui)   // Check for Updates: GitHub release newer than this build -> pop-up (Updater.kt)
        refreshStarted = true
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayChanges, refreshHandler)
        window.decorView.viewTreeObserver.addOnDrawListener(uiDraw)
        logRefresh("start")
    }

    override fun onStop() {
        refreshStarted = false
        window.decorView.viewTreeObserver.removeOnDrawListener(uiDraw)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayChanges)
        refreshHandler.removeCallbacks(uiDrawMotion); refreshHandler.removeCallbacks(releaseRefresh)
        requestRefresh(0f, "stop")
        super.onStop(); browser.onBackground()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        noteMotion()    // boost before forwarding input; never consumes or changes the gesture
        return super.dispatchTouchEvent(event)
    }

    /** Page layer updates (including flings/CSS animation) and UI input/draws renew the same quiet window. */
    fun noteMotion() {
        if (!refreshStarted) return
        lastMotion = SystemClock.uptimeMillis()
        if (requestedHz == 0f) {
            val d = refreshDisplay()
            val hz = if (Build.VERSION.SDK_INT >= 34) MOTION_HZ else d?.let {
                val mode = it.mode
                it.supportedModes.filter { m -> m.physicalWidth == mode.physicalWidth && m.physicalHeight == mode.physicalHeight }
                    .minWithOrNull(compareBy<android.view.Display.Mode> { m -> kotlin.math.abs(m.refreshRate - MOTION_HZ) }.thenBy { m -> m.refreshRate })?.refreshRate
            } ?: return
            requestRefresh(hz, "motion")
            refreshHandler.postDelayed(releaseRefresh, REFRESH_QUIET_MS)
        }
    }

    @Suppress("DEPRECATION")
    private fun refreshDisplay(): android.view.Display? = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay

    /** Rate-only vote: API 34+ is equivalent to Surface.setFrameRate(DEFAULT, ONLY_IF_SEAMLESS); zero releases it. */
    private fun requestRefresh(hz: Float, reason: String) {
        if (requestedHz == hz && window.attributes.preferredDisplayModeId == 0) return
        requestedHz = hz
        ignoreUiDrawUntil = SystemClock.uptimeMillis() + ATTRIBUTE_REDRAW_MS
        window.attributes = window.attributes.also { it.preferredDisplayModeId = 0; it.preferredRefreshRate = hz }
        logRefresh(reason)
    }

    /** The existing bounded automatic uploader records both the vote and actual display changes, including while idle. */
    private fun logRefresh(reason: String) {
        val d = refreshDisplay()
        Diag.log("DBG/jank refresh=$reason asked=$requestedHz live=${d?.refreshRate} mode=${d?.mode?.modeId} modes=${d?.supportedModes?.joinToString { "${it.physicalWidth}x${it.physicalHeight}@${it.refreshRate}" }}")
    }

    /** File upload (<input type=file>): the engine's prompt code starts the picker; hand the result back to it. */
    @Deprecated("Needed: WebPrompts uses startActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == browser.prompt.filePickerRequestCode) browser.prompt.onFileCallbackResult(resultCode, data)
        else @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    }

    /** Locked Private Browsing: biometric or device screen lock (API 28+). Below API 28 there is no system prompt -> opens directly. */
    private fun unlockPrivate(onOk: () -> Unit) {
        if (Build.VERSION.SDK_INT < 28) { onOk(); return }
        val b = BiometricPrompt.Builder(this).setTitle("Unlock Private Browsing")
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        b.build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { onOk() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL || errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT) onOk()
                else ui.toast = errString?.toString() ?: "Not unlocked"
            }
        })
    }
}
