package com.ivanchanping.safari26

import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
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
        // highRefresh — opt in to the screen's fastest mode at the current resolution. Phone log 2026-12-09 showed the window
        // at 60 Hz on a 120 Hz OnePlus 12 while scrolling; apps must ask (Android frame-rate guide: preferredDisplayModeId /
        // preferredRefreshRate; Firefox for Android has the same 60 Hz report open, bug 1795138). The platform may still say no
        // (battery saver, heat) — the DBG/jank line reports the live rate so the result is visible.
        try {
            @Suppress("DEPRECATION") val d = if (Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
            if (d != null) {
                val cur = d.mode
                val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                    .maxByOrNull { it.refreshRate }
                if (best != null) window.attributes = window.attributes.also {
                    it.preferredDisplayModeId = best.modeId; it.preferredRefreshRate = best.refreshRate
                }
                Diag.log("DBG/jank modes=${d.supportedModes.joinToString { "${it.physicalWidth}x${it.physicalHeight}@${it.refreshRate.toInt()}" }} asked=${best?.refreshRate?.toInt()}")
            }
        } catch (e: Exception) { Diag.log("DBG/jank highRefresh failed: $e") }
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
        val url = i?.data?.toString() ?: return
        if (i.action == Intent.ACTION_VIEW && (url.startsWith("http://") || url.startsWith("https://"))) {
            browser.newTab(if (browser.space == SPACE_PRIVATE) browser.home else browser.space, url)
        }
    }

    override fun onStop() { super.onStop(); browser.onBackground() }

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
