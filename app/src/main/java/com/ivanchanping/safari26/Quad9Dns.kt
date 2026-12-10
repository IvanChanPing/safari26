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
 * Visual: iOS Safari warning-page look (ios=true -> errorPageScripts.js applyIosLayout + error_style.css body.ios): grey
 * gradient, red slashed lock (s26_lock_slash.svg) left of a bold title, short text, right-aligned underlined "Show Details"
 * (grey) and "Try Again" (blue); Show Details opens the details under a hairline with the inline "visit this website"
 * link (= Continue Anyway). Content centred above the floating bottom bar. Dark version in Private Browsing.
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
        val host = android.text.Html.escapeHtml(warning.host)   // goes into innerHTML
        // iOS layout (user 2026-12-10 "make it iOS styl", sim shots 1942/1943): short text + Show Details / Try Again;
        // the way past it ("visit this website") sits in the details like iOS. The <form> wraps the whole <p>: a <form>
        // start tag inside an open <p> would close the paragraph in the HTML parser.
        val strings = object : ErrorStringsProvider by DefaultErrorStringsProvider() {
            override fun errorStringsFor(context: Context, errorType: ErrorType, uri: String?) = ErrorStrings(
                title = "Encrypted DNS Lookup Failed",
                message = "<p>Safari26 couldn’t look up “$host” using Quad9 encrypted DNS. Quad9 may have blocked this website as dangerous, or it may be unreachable on this network.</p>" +
                    "<div id=\"iosDetails\"><p>Safari26 stops here instead of quietly using unprotected DNS that the network can read.</p>" +
                    "<form action=\"${warning.action}\" method=\"get\" rel=\"noreferrer\"><p>If you understand the risks involved, you can " +
                    "<button type=\"submit\" class=\"iosLink\">visit this website</button>. The network will see that you visit “$host”, and Quad9’s blocking is skipped for this website and its subdomains in all tabs until Safari26 restarts. This exception is kept only in memory, including in Private Browsing.</p></form></div>",
                refreshButton = "Try Again", imageName = null)
        }
        return ErrorPages.createUrlEncodedErrorPage(context, ErrorType.ERROR_UNKNOWN_HOST, warning.uri,
            errorStringsProvider = strings, isPrivate = warning.private) + "&ios=true&detailsButton=" + Uri.encode("Show Details")
    }

    fun continueAnyway(runtime: GeckoRuntime, warning: Warning) {
        exceptions.add(warning.host)
        runtime.settings.setTrustedRecursiveResolverExcludedDomains(exceptions.toList())
        Diag.log("quad9 continue private=${warning.private} memoryOnly=true")
    }
}
