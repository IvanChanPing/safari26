package com.ivanchanping.safari26

import android.os.Handler
import android.os.Looper
import net.dankito.readability4j.Readability4J
import org.mozilla.geckoview.GeckoSession
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Reader.kt — Safari "Show Reader".
 *
 * GeckoView has no built-in reader API, so the page is fetched again (plain HTTP GET), the article is extracted with
 * Readability4J (a port of Mozilla Readability, the same algorithm Firefox Reader View uses), and a clean HTML page is
 * loaded into a separate reader GeckoSession via GeckoSession.Loader().data(html, "text/html"). The page-menu "Reader"
 * card changes theme (white / sepia / gray / black) and font; both re-render the same extracted article.
 * Limits (UNVERIFIED on device): pages behind a login or built by JavaScript may extract poorly because the re-fetch has
 * no cookies and runs no scripts.
 */
object Reader {
    data class Theme(val bg: String, val fg: String, val link: String)
    val themes = listOf(
        Theme("#FFFFFF", "#1C1C1E", "#0A66D6"),   // white
        Theme("#F8F1E3", "#4F3A23", "#9A5B13"),   // sepia
        Theme("#4A4A4D", "#E6E6E8", "#9CC3FF"),   // gray
        Theme("#121212", "#B8B8BB", "#7FB2FF"),   // black
    )
    /** Fonts that actually exist on Android (Gecko uses the system's fonts). */
    val fonts = linkedMapOf(
        "System" to "sans-serif",
        "Serif" to "serif",
        "Condensed" to "sans-serif-condensed, sans-serif",
        "Monospace" to "monospace",
    )

    private var cache: Pair<String, Pair<String, String>>? = null   // url -> (title, contentHtml)
    private val main = Handler(Looper.getMainLooper())

    fun show(url: String, session: GeckoSession, theme: Int, font: String, onFail: () -> Unit) {
        val c = cache
        if (c != null && c.first == url) { render(session, c.second.first, c.second.second, url, theme, font); return }
        thread(name = "reader") {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true; conn.connectTimeout = 10000; conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0")
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                val a = Readability4J(url, html).parse()
                val content = a.content
                if (content.isNullOrBlank()) error("no article")
                val title = a.title ?: ""
                cache = url to (title to content)
                main.post { render(session, title, content, url, theme, font) }
            } catch (e: Exception) {
                Diag.log("reader failed for $url: $e")
                main.post(onFail)
            }
        }
    }

    /** Highlights "Summary": first two sentences (<= 280 chars) of the extracted article text. */
    fun summary(url: String, done: (String?) -> Unit) {
        thread(name = "summary") {
            val text = try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10000; conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0")
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                val t = Readability4J(url, html).parse().textContent?.replace(Regex("\\s+"), " ")?.trim() ?: ""
                Regex("(.+?[.!?])(\\s|$)").findAll(t).take(2).joinToString(" ") { it.groupValues[1] }.take(280).ifBlank { null }
            } catch (e: Exception) { Diag.log("summary failed for $url: $e"); null }
            main.post { done(text) }
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun render(session: GeckoSession, title: String, content: String, url: String, theme: Int, font: String) {
        val t = themes[theme.coerceIn(0, themes.lastIndex)]
        val family = fonts[font] ?: "sans-serif"
        val html = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>
body{background:${t.bg};color:${t.fg};font-family:$family;font-size:19px;line-height:1.55;margin:0;padding:72px 22px 140px;}
h1{font-size:28px;line-height:1.2;margin:0 0 6px;font-weight:700}
.src{color:${t.fg};opacity:.6;font-size:14px;margin-bottom:22px}
a{color:${t.link}} img,video,figure{max-width:100%;height:auto} figure{margin:16px 0}
pre,code{white-space:pre-wrap;font-size:15px} table{display:block;overflow-x:auto}
</style></head><body><h1>${esc(title)}</h1><div class="src">${esc(hostOf(url))}</div>$content</body></html>"""
        session.load(GeckoSession.Loader().data(html, "text/html"))
    }
}
