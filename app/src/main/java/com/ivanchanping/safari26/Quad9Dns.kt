package com.ivanchanping.safari26

import android.content.Context
import android.net.Uri
import com.ivanchanping.safari26.errorpages.DefaultErrorStringsProvider
import com.ivanchanping.safari26.errorpages.ErrorPages
import com.ivanchanping.safari26.errorpages.ErrorStrings
import com.ivanchanping.safari26.errorpages.ErrorStringsProvider
import com.ivanchanping.safari26.errorpages.ErrorType
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebRequestError
import java.util.UUID

/** Purpose: fail closed with Quad9 and require explicit consent before using platform DNS for a website.
 * Invocation: Gecko runtime creation; Browser.wire's load-error and navigation callbacks.
 * Contract: UI thread only. GeckoView 162 exposes UNKNOWN_HOST, not the failed channel's TRR skip reason, so the
 * warning covers failed lookups, including refused/nonexistent names, without asserting a provider outage.
 * Exceptions use Firefox's domain exclusion API (host and subdomains, runtime-wide). ALL exceptions are memory-only,
 * including Private Browsing: the runtime setter writes Gecko's default branch, never a user pref or SharedPreferences.
 * No URI/host is logged. A random single-use action is owned and invalidated by the failed session's navigation delegate.
 * Visual: existing Firefox full-page error layout, lock image, Try Again button and Continue Anyway button below the text.
 * Verification: inspected 162 AAR RuntimeSettings.Pref.commit and GeckoViewStartup default-branch dispatch;
 * ErrorPages provider contract and Kotlin parser. Real Gecko navigation and DNS traffic require the CI-built app. */
object Quad9Dns {
    // HTTPS form submission has a defined navigation contract. Browser always denies this reserved destination;
    // the token is in the path because GET replaces the query (including an empty trailing question mark).
    const val ACTION_PREFIX = "https://safari26-dns.invalid/continue/"
    private var enabled = false
    private val exceptions = linkedSetOf<String>()
    data class Warning(val uri: String, val host: String, val private: Boolean, val action: String)

    fun configure(runtime: GeckoRuntime, on: Boolean) {
        enabled = on
        exceptions.clear()
        runtime.settings.setTrustedRecursiveResolverExcludedDomains(emptyList())
        runtime.settings.setTrustedRecursiveResolverUri("https://dns.quad9.net/dns-query")
        runtime.settings.setTrustedRecursiveResolverMode(if (on) GeckoRuntimeSettings.TRR_MODE_ONLY else GeckoRuntimeSettings.TRR_MODE_DISABLED)
    }

    fun warning(uri: String?, error: WebRequestError, private: Boolean): Warning? {
        if (!enabled || error.code != WebRequestError.ERROR_UNKNOWN_HOST || uri == null) return null
        val parsed = Uri.parse(uri)
        if (parsed.scheme != "https" && parsed.scheme != "http") return null
        val host = parsed.host?.lowercase(java.util.Locale.ROOT)?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
        if (exceptions.any { host == it || host.endsWith(".$it") }) return null
        return Warning(uri, host, private, ACTION_PREFIX + UUID.randomUUID()).also {
            Diag.log("quad9 warning private=$private code=${error.code}")
        }
    }

    fun page(context: Context, warning: Warning): String {
        val strings = object : ErrorStringsProvider by DefaultErrorStringsProvider() {
            override fun errorStringsFor(context: Context, errorType: ErrorType, uri: String?) = ErrorStrings(
                title = "Encrypted DNS lookup failed",
                message = "<p>Quad9 encrypted DNS could not look up this site. Quad9 may be unreachable on this network, or it may have refused the address.</p>" +
                    "<p>Safari26 stopped instead of quietly using unprotected DNS that the network can read.</p>" +
                    "<p>Continue Anyway lets the network see which site you visit and bypasses Quad9's blocking for this site and its subdomains, in all tabs until Safari26 restarts. This exception is kept only in memory, including in Private Browsing.</p>" +
                    "<form action=\"${warning.action}\" method=\"get\" rel=\"noreferrer\"><button type=\"submit\" class=\"buttonSecondary\">Continue Anyway</button></form>",
                refreshButton = "Try Again", imageName = "mozac_error_lock")
        }
        return ErrorPages.createUrlEncodedErrorPage(context, ErrorType.ERROR_UNKNOWN_HOST, warning.uri,
            errorStringsProvider = strings, isPrivate = warning.private)
    }

    fun continueAnyway(runtime: GeckoRuntime, warning: Warning) {
        exceptions.add(warning.host)
        runtime.settings.setTrustedRecursiveResolverExcludedDomains(exceptions.toList())
        Diag.log("quad9 continue private=${warning.private} memoryOnly=true")
    }
}
