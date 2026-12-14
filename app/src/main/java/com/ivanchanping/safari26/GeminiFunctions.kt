package com.ivanchanping.safari26

import android.app.PendingIntent
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionDeniedException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * GeminiFunctions.kt — Settings > Siri "Use with Gemini" (user 2026-12-14: "make Gemini do what Siri did").
 * Android's AppFunctions (androidx.appfunctions 1.0.0, Android 16+) lets assistants such as Gemini call an app's actions
 * on the phone. Safari26 offers two safe actions that the app's own UI already has:
 *  - openWebPage(webAddress) — opens a website in a new tab
 *  - searchTheWeb(searchQuery) — searches with the user's chosen search engine in a new tab
 * Both only return a PendingIntent to MainActivity (the assistant opens the app; nothing happens in the background).
 * Setup follows developer.android.com/ai/appfunctions/add-appfunctions + android/skills implementation-configuration.md
 * (read 2026-12-14): KSP generates the concrete Safari26AppFunctionService + assets/safari26_app_function_service.xml;
 * the service and res/xml/app_metadata.xml are declared in AndroidManifest.xml. Function ids are
 * "<entry-point class>#<method>" (the format the docs' `adb shell cmd app_function execute-app-function` example uses).
 * Gemini only calls other apps' functions for apps in Google's Connected Apps preview (May 2026 docs), so until then this
 * is reachable from `adb shell cmd app_function` and other AppFunctions callers. Diag lines "gemini ...".
 * Status: CI-compile only; phone UNVERIFIED.
 */
@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "Safari26AppFunctionService",
    appFunctionXmlFileName = "safari26_app_function_service",
)
abstract class Safari26AppFunctions : AppFunctionService() {

    /**
     * Opens a website in a new Safari26 tab.
     *
     * @param webAddress The address of the website to open, for example "wikipedia.org" or "https://www.bbc.com/news".
     * @return An intent that shows the website in Safari26.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun openWebPage(webAddress: String): PendingIntent {
        GeminiFunctions.checkAllowed(this)
        val s = webAddress.trim()
        if (s.isEmpty() || s.contains(' ')) throw AppFunctionInvalidArgumentException("A website address is needed, for example wikipedia.org.")
        val url = if (s.startsWith("http://") || s.startsWith("https://")) s else "https://$s"
        Diag.log("gemini openWebPage ${hostOf(url)}")
        return GeminiFunctions.pending(this, Intent(Intent.ACTION_VIEW, Uri.parse(url), this, MainActivity::class.java), 1)
    }

    /**
     * Searches the web with the search engine chosen in Safari26 and shows the results in a new tab.
     *
     * @param searchQuery The words to search for, for example "weather in Paris".
     * @return An intent that shows the search results in Safari26.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchTheWeb(searchQuery: String): PendingIntent {
        GeminiFunctions.checkAllowed(this)
        val q = searchQuery.trim()
        if (q.isEmpty()) throw AppFunctionInvalidArgumentException("Search words are needed.")
        Diag.log("gemini searchTheWeb (${q.length} chars)")
        return GeminiFunctions.pending(this, Intent(Intent.ACTION_WEB_SEARCH).setClass(this, MainActivity::class.java).putExtra(SearchManager.QUERY, q), 2)
    }
}

/** geminiSettings — helpers shared by Safari26AppFunctions and Settings > Siri > Use with Gemini. A separate object (not the
 *  service's companion) so callers on Android below 16 never touch the @RequiresApi(36) class. */
object GeminiFunctions {
        private const val PREF = "set:gemini"
        private val IDS = listOf("openWebPage", "searchTheWeb").map { "com.ivanchanping.safari26.Safari26AppFunctions#$it" }

        fun checkAllowed(c: Context) {
            if (!c.getSharedPreferences("safari26", Context.MODE_PRIVATE).getBoolean(PREF, true))
                throw AppFunctionDeniedException("Use with Gemini is turned off in Safari26 Settings.")
        }

        // FLAG_IMMUTABLE on an explicit intent (android/skills rule 8: "locks where it leads"); one request code per action
        fun pending(c: Context, i: Intent, code: Int): PendingIntent =
            PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** Settings > Siri > Use with Gemini: tells Android the actions are on/off (AppFunctionManager is null when the
         *  phone has no AppFunctions; the index may not be ready right after install, so failures are only logged). */
        fun apply(c: Context, on: Boolean) {
            if (Build.VERSION.SDK_INT < 36) return
            val m = AppFunctionManager.getInstance(c) ?: run { Diag.log("gemini: AppFunctions not on this phone"); return }
            CoroutineScope(Dispatchers.Default).launch {
                IDS.forEach { id ->
                    runCatching { m.setAppFunctionEnabled(id, if (on) AppFunctionManager.APP_FUNCTION_STATE_ENABLED else AppFunctionManager.APP_FUNCTION_STATE_DISABLED) }
                        .onFailure { Diag.log("gemini set $id: $it") }
                }
                Diag.log("gemini functions ${if (on) "on" else "off"}")
            }
        }
}
