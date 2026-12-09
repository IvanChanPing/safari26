package com.ivanchanping.safari26

/*
 * ImportExport.kt — Settings > History and Website Data > Import / Export (iOS: "Safari Export.zip" in Downloads with
 * bookmarks + history; Import takes a file exported from another browser).
 *  - exportTo: writes a zip with Bookmarks.html (Netscape bookmark format — the format Chrome, Firefox, Edge and Safari
 *    all export and import) and History.json ({"history":[{"url","title","time_usec"}]}).
 *  - importFrom: accepts that zip, a bare bookmarks .html from any browser, or a History.json; folders in the HTML
 *    become our bookmark folders, history entries are merged (newest first, duplicates by url+time skipped).
 * Parsing runs off the main thread (Settings.kt launches it on Dispatchers.IO); applying to Browser lists happens on
 * the main thread. Returns a one-line summary for the toast. Status: compile/CI only, device UNVERIFIED.
 */

import android.content.Context
import android.net.Uri
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Parsed import: (folder, title, url) bookmarks and (title, url, timeMs) history. */
class ImportData(val bookmarks: List<Triple<String, String, String>>, val history: List<Visit>)

object ImportExport {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun bookmarksHtml(b: Browser): String = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        b.bookmarks.groupBy { it.folder }.forEach { (folder, list) ->
            val inner = folder.isNotBlank()
            if (inner) append("    <DT><H3>${esc(folder)}</H3>\n    <DL><p>\n")
            list.forEach { append(if (inner) "        " else "    ").append("<DT><A HREF=\"${esc(it.url)}\" ADD_DATE=\"${it.added / 1000}\">${esc(it.title)}</A>\n") }
            if (inner) append("    </DL><p>\n")
        }
        append("</DL><p>\n")
    }

    fun historyJson(b: Browser): String = JSONObject().put("history", JSONArray().apply {
        b.history.forEach { put(JSONObject().put("url", it.url).put("title", it.title).put("time_usec", it.time * 1000)) }
    }).toString(1)

    fun exportTo(ctx: Context, uri: Uri, b: Browser): String {
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            ZipOutputStream(out).use { z ->
                z.putNextEntry(ZipEntry("Bookmarks.html")); z.write(bookmarksHtml(b).toByteArray()); z.closeEntry()
                z.putNextEntry(ZipEntry("History.json")); z.write(historyJson(b).toByteArray()); z.closeEntry()
            }
        } ?: return "Could not save the file"
        return "Exported ${b.bookmarks.size} bookmarks and ${b.history.size} history items"
    }

    /** parseFile — runs on a background thread; never touches Browser state. */
    fun parseFile(ctx: Context, uri: Uri): ImportData {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return ImportData(emptyList(), emptyList())
        val marks = ArrayList<Triple<String, String, String>>(); val hist = ArrayList<Visit>()
        fun take(name: String, data: ByteArray) {
            val text = String(data)
            when {
                name.endsWith(".json", true) || text.trimStart().startsWith("{") -> hist += parseHistory(text)
                text.contains("<A ", true) -> marks += parseBookmarks(text)
            }
        }
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { z ->
                generateSequence { z.nextEntry }.forEach { e ->
                    if (!e.isDirectory) { val buf = ByteArrayOutputStream(); z.copyTo(buf); take(e.name, buf.toByteArray()) }
                }
            }
        } else take(uri.lastPathSegment ?: "", bytes)
        return ImportData(marks, hist)
    }

    /** Netscape bookmark HTML: <H3> opens a folder for the following <DL>, </DL> closes it; nested folders are
     *  flattened to their innermost name (our bookmarks have one folder level). Bookmarks bar/toolbar root -> no folder. */
    fun parseBookmarks(html: String): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        val stack = ArrayDeque<String>(); var pending: String? = null
        val tok = Regex("<H3[^>]*>(.*?)</H3>|<DL>|</DL>|<A\\s[^>]*HREF=\"([^\"]*)\"[^>]*>(.*?)</A>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        fun unesc(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        tok.findAll(html).forEach { m ->
            val t = m.value
            when {
                t.startsWith("<H3", true) -> pending = unesc(m.groupValues[1])
                t.equals("<DL>", true) -> { stack.addLast(pending ?: ""); pending = null }
                t.equals("</DL>", true) -> stack.removeLastOrNull()
                else -> {
                    val url = unesc(m.groupValues[2]); if (!url.startsWith("http")) return@forEach
                    val folder = stack.lastOrNull { it.isNotBlank() && !it.contains("toolbar", true) && !it.contains("bookmarks bar", true) && !it.equals("Bookmarks Menu", true) } ?: ""
                    out += Triple(folder, unesc(m.groupValues[3]), url)
                }
            }
        }
        return out
    }

    fun parseHistory(json: String): List<Visit> = runCatching {
        val a = JSONObject(json).optJSONArray("history") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i); val url = o.optString("url")
            if (url.isBlank()) null else Visit(o.optString("title"), url, o.optLong("time_usec") / 1000)
        }
    }.getOrDefault(emptyList())

    /** apply — main thread: merges parsed data into Browser and saves. */
    fun apply(b: Browser, d: ImportData): String {
        var nb = 0; var nh = 0
        d.bookmarks.forEach { (folder, title, url) ->
            if (b.bookmarks.none { it.url == url && it.folder == folder }) {
                if (folder.isNotBlank()) b.addFolder(folder)
                b.bookmarks.add(Bookmark(System.nanoTime(), title.ifBlank { url }, url, folder)); nb++
            }
        }
        val seen = b.history.map { it.url to it.time }.toHashSet()
        d.history.filter { (it.url to it.time) !in seen }.forEach { b.history.add(it); nh++ }
        b.history.sortByDescending { it.time }
        b.save()
        return if (nb + nh == 0) "Nothing new to import" else "Imported $nb bookmarks and $nh history items"
    }
}
