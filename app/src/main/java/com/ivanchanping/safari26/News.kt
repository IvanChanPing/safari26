package com.ivanchanping.safari26

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * News.kt — Start Page "News" section (user 2026-12-17: news items at the bottom of the Start Page like Chrome, tailored to
 * what people want to read, not fixed RSS sources; "Use Merino").
 * Stories come from Mozilla Merino, the service behind Firefox's New Tab stories:
 *   POST https://merino.services.mozilla.com/api/v1/curated-recommendations  (no key; contract read with curl 2026-12-17)
 *   body {locale, region, count, feeds:["sections"], sections:[{sectionId,isFollowed,isBlocked,followedAt}]}
 *   reply feeds.<sectionId> = {title, receivedFeedRank, followable, isBlocked, recommendations:[{corpusItemId, url, title,
 *   excerpt, publisher, imageUrl, topic, features:{s_<section>:1, t_<topic>:1}}]}
 * Tailoring, the way Firefox does it:
 *  - Followed topics are sent to Merino, which moves them up (probe: followed "nba" came back at rank 1). Blocked topics are
 *    sent too; Merino still returns them marked isBlocked, so they are hidden here.
 *  - What you read is learned on this phone only: opening a story adds 1 to each of its features, "Not Interested" takes 1
 *    off and hides the story. Topics and stories are re-ordered by those weights (nothing about it is sent anywhere).
 *    Firefox's own inferredInterests upload needs a server-issued model (inferredLocalModel was null), so it is not used.
 * Stored in prefs: news:w (feature weights), news:sec (follow/block per topic), news:hide (dismissed story ids);
 * the last reply is cached in filesDir/news.json so the section shows at once. Fetched at most every 30 min.
 * Tor on (Hide IP Address > Through Tor): the request and the pictures go through Tor (2026-12-17; first version paused
 * News instead, user's phone showed the pause note).
 * Private tabs never show News. Diag lines "news ...". Status: compile target for CI; phone UNVERIFIED.
 */
class NewsStory(val id: String, val url: String, val title: String, val excerpt: String, val publisher: String,
                val image: String?, val features: Map<String, Double>)
class NewsTopic(val id: String, val title: String, val rank: Int, val followable: Boolean, val stories: List<NewsStory>)

object News {
    private const val API = "https://merino.services.mozilla.com/api/v1/curated-recommendations"
    private const val TOP = "top_stories_section"
    // Merino's Locale enum (openapi.json, 2026-12-17)
    private val LOCALES = setOf("fr", "fr-BE", "fr-FR", "es", "es-ES", "es-AR", "es-CL", "es-MX", "it", "it-IT", "en", "en-CA",
        "en-GB", "en-IE", "en-US", "de", "de-DE", "de-AT", "de-CH", "pl", "pl-PL")
    private val main = Handler(Looper.getMainLooper())

    var topics by mutableStateOf<List<NewsTopic>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** bumped when follow/block/weights change so the Start Page re-ranks */
    var version by mutableIntStateOf(0)
        private set
    private var lastFetch = 0L
    private var cacheLoaded = false

    fun torOn(p: SharedPreferences) = p.getString("set:hideIp", "Off")?.startsWith(HIDE_IP_TOR) == true

    // With Tor on, the story request and the pictures go through Tor's SOCKS port (TorProxy.SOCKS_PORT). OkHttp hands the
    // host name to the SOCKS proxy unresolved (RouteSelector: Proxy.Type.SOCKS -> InetSocketAddress.createUnresolved), so
    // DNS is done by Tor too. Before Tor reports ON the request fails and the section offers "Tap to try again".
    private val direct by lazy { OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build() }
    private val viaTor by lazy {
        OkHttpClient.Builder().proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", TorProxy.SOCKS_PORT)))
            .callTimeout(60, TimeUnit.SECONDS).build()
    }
    private fun client(tor: Boolean) = if (tor) viaTor else direct
    private var torImages: ImageLoader? = null
    /** story pictures: Coil's shared loader, or with Tor on a loader whose OkHttp goes through Tor */
    fun images(ctx: Context, tor: Boolean): ImageLoader = if (!tor) SingletonImageLoader.get(ctx)
        else torImages ?: ImageLoader.Builder(ctx).components { add(OkHttpNetworkFetcherFactory(callFactory = viaTor)) }.build().also { torImages = it }

    fun refresh(ctx: Context, p: SharedPreferences, force: Boolean = false) {
        val cache = File(ctx.filesDir, "news.json")
        if (!cacheLoaded) {
            cacheLoaded = true
            if (cache.exists()) runCatching { topics = parse(JSONObject(cache.readText())) }
                .onFailure { Diag.log("news cache unreadable ${it.javaClass.simpleName}") }
        }
        val tor = torOn(p)
        val now = SystemClock.elapsedRealtime()
        if (loading || (!force && lastFetch != 0L && now - lastFetch < 30 * 60_000L)) return
        lastFetch = now; loading = true; failed = false
        val l = Locale.getDefault()
        val tag = "${l.language}-${l.country}"
        val locale = when { tag in LOCALES -> tag; l.language in LOCALES -> l.language; else -> "en-US" }
        val body = JSONObject().put("locale", locale).put("count", 100).put("feeds", JSONArray().put("sections"))
            .put("sections", sectionsJson(p))
        if (l.country.isNotEmpty()) body.put("region", l.country)
        thread(name = "news-fetch", isDaemon = true) {
            val t0 = SystemClock.elapsedRealtime()
            try {
                val req = Request.Builder().url(API).header("User-Agent", "Safari26")
                    .post(body.toString().toRequestBody("application/json".toMediaType())).build()
                val text = client(tor).newCall(req).execute().use { r ->
                    if (r.code != 200) throw IllegalStateException("http ${r.code}")
                    r.body?.string() ?: throw IllegalStateException("empty body")
                }
                val t = parse(JSONObject(text))
                if (t.isNotEmpty()) cache.writeText(text)
                Diag.log("news fetch ok tor=$tor locale=$locale topics=${t.size} stories=${t.sumOf { it.stories.size }} ${SystemClock.elapsedRealtime() - t0}ms")
                main.post { if (t.isNotEmpty()) topics = t; loading = false; failed = t.isEmpty() && topics.isEmpty() }
            } catch (e: Exception) {
                Diag.log("news fetch failed tor=$tor ${e.javaClass.simpleName} ${e.message}")
                main.post { loading = false; failed = topics.isEmpty(); lastFetch = 0L }
            }
        }
    }

    private fun parse(j: JSONObject): List<NewsTopic> {
        val feeds = j.optJSONObject("feeds") ?: return emptyList()
        return feeds.keys().asSequence().mapNotNull { id ->
            val s = feeds.optJSONObject(id) ?: return@mapNotNull null
            if (s.optBoolean("isBlocked")) return@mapNotNull null
            val recs = s.optJSONArray("recommendations") ?: return@mapNotNull null
            val stories = (0 until recs.length()).mapNotNull { i ->
                val o = recs.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url"); val title = o.optString("title")
                if (url.isBlank() || title.isBlank()) return@mapNotNull null
                // org.json on Android returns the text "null" for a JSON null, so nulls are checked explicitly
                fun str(k: String) = if (o.isNull(k)) "" else o.optString(k)
                val f = o.optJSONObject("features")
                NewsStory(str("corpusItemId").ifBlank { url }, cleanUrl(url), title, str("excerpt"), str("publisher"),
                    str("imageUrl").ifBlank { null }, f?.keys()?.asSequence()?.associateWith { f.optDouble(it, 0.0) } ?: emptyMap())
            }
            if (stories.isEmpty()) null
            else NewsTopic(id, if (s.isNull("title")) id else s.optString("title", id), s.optInt("receivedFeedRank", 99),
                s.optBoolean("followable", true), stories)
        }.sortedBy { it.rank }.toList()
    }

    /** drops the utm_* tags Merino adds ("utm_source=firefox-newtab-en-us") */
    private fun cleanUrl(u: String): String = runCatching {
        val uri = Uri.parse(u)
        val keep = uri.queryParameterNames.filterNot { it.startsWith("utm_") }
        if (keep.size == uri.queryParameterNames.size) u
        else uri.buildUpon().clearQuery().apply { keep.forEach { n -> uri.getQueryParameters(n).forEach { v -> appendQueryParameter(n, v) } } }.build().toString()
    }.getOrDefault(u)

    // ---------------------------------------------------------------- on-phone interests
    class Sec(val followed: Boolean, val blocked: Boolean, val at: String?, val title: String)

    private fun weights(p: SharedPreferences): MutableMap<String, Double> = runCatching {
        val o = JSONObject(p.getString("news:w", "{}") ?: "{}"); o.keys().asSequence().associateWith { o.optDouble(it, 0.0) }.toMutableMap()
    }.getOrDefault(mutableMapOf())

    fun secs(p: SharedPreferences): Map<String, Sec> = runCatching {
        val o = JSONObject(p.getString("news:sec", "{}") ?: "{}")
        o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { Sec(it.optBoolean("f"), it.optBoolean("b"), it.optString("at").ifBlank { null }, it.optString("t", k)) } }
    }.getOrDefault(emptyMap())

    private fun hidden(p: SharedPreferences): Set<String> = p.getStringSet("news:hide", emptySet()) ?: emptySet()

    private fun sectionsJson(p: SharedPreferences) = JSONArray().apply {
        secs(p).forEach { (id, s) ->
            if (s.followed || s.blocked) put(JSONObject().put("sectionId", id).put("isFollowed", s.followed).put("isBlocked", s.blocked)
                .apply { if (s.followed && s.at != null) put("followedAt", s.at) })
        }
    }

    private fun setSec(p: SharedPreferences, t: NewsTopic, followed: Boolean, blocked: Boolean) {
        val o = runCatching { JSONObject(p.getString("news:sec", "{}") ?: "{}") }.getOrDefault(JSONObject())
        if (!followed && !blocked) o.remove(t.id)
        else o.put(t.id, JSONObject().put("f", followed).put("b", blocked).put("t", t.title)
            .apply { if (followed) put("at", java.time.Instant.now().toString()) })
        p.edit().putString("news:sec", o.toString()).apply()
        version++; lastFetch = 0L   // next refresh asks Merino with the new choice
    }

    fun follow(ctx: Context, p: SharedPreferences, t: NewsTopic, on: Boolean) {
        setSec(p, t, on, false); Diag.log("news ${if (on) "follow" else "unfollow"} ${t.id}"); refresh(ctx, p, force = true)
    }
    fun block(ctx: Context, p: SharedPreferences, t: NewsTopic) {
        setSec(p, t, false, true); Diag.log("news block ${t.id}"); refresh(ctx, p, force = true)
    }
    fun unblock(ctx: Context, p: SharedPreferences, id: String, title: String) {
        setSec(p, NewsTopic(id, title, 0, true, emptyList()), false, false); Diag.log("news unblock $id"); refresh(ctx, p, force = true)
    }

    private fun learn(p: SharedPreferences, s: NewsStory, by: Double) {
        val w = weights(p)
        s.features.forEach { (k, v) -> w[k] = (w[k] ?: 0.0) + by * v }
        p.edit().putString("news:w", JSONObject(w as Map<*, *>).toString()).apply()
        version++
    }
    fun opened(p: SharedPreferences, s: NewsStory) { learn(p, s, 1.0); Diag.log("news open ${s.features.keys.joinToString(",")}") }
    fun notInterested(p: SharedPreferences, s: NewsStory) {
        learn(p, s, -1.0)
        p.edit().putStringSet("news:hide", (hidden(p) + s.id).toList().takeLast(300).toSet()).apply()
        Diag.log("news notInterested ${s.features.keys.joinToString(",")}")
    }

    /** Top stories first, then followed topics, then the rest by how much you read them; stories inside a topic likewise. */
    fun ranked(p: SharedPreferences): List<NewsTopic> {
        val w = weights(p); val sec = secs(p); val hide = hidden(p)
        fun score(s: NewsStory) = s.features.entries.sumOf { (w[it.key] ?: 0.0) * it.value }
        val list = topics.filter { sec[it.id]?.blocked != true }.map { t ->
            NewsTopic(t.id, t.title, t.rank, t.followable, t.stories.filter { it.id !in hide }.sortedByDescending { score(it) })
        }.filter { it.stories.isNotEmpty() }
        val (top, rest) = list.partition { it.id == TOP }
        return top + rest.sortedWith(compareByDescending<NewsTopic> { sec[it.id]?.followed == true }
            .thenByDescending { (w["s_${it.id}"] ?: 0.0) + it.stories.take(4).sumOf { score(it) } / 4 }
            .thenBy { it.rank })
    }
}

/** newsSection — "News" on the Start Page: topic blocks (header with Following / ••• menu) of story cards. */
@Composable
fun NewsSection(b: Browser, onOpen: (String) -> Unit, card: Color, ink: Color) {
    val ctx = LocalContext.current
    val p = b.prefs
    LaunchedEffect(Unit) { News.refresh(ctx, p) }
    val list = remember(News.topics, News.version) { News.ranked(p) }
    val secs = remember(News.version) { News.secs(p) }
    var all by remember { mutableStateOf(false) }
    val tor = News.torOn(p)
    val loader = remember(tor) { News.images(ctx, tor) }
    Text("News", style = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink))
    Spacer(Modifier.height(10.dp))
    when {
        list.isEmpty() && News.loading -> NewsNote(if (tor) "Loading stories through Tor…" else "Loading stories…", card, ink)
        list.isEmpty() -> NewsNote(if (News.failed) "Stories couldn’t be loaded. Tap to try again." else "No stories right now.", card, ink) {
            News.refresh(ctx, p, force = true)
        }
        else -> {
            list.take(if (all) list.size else 7).forEachIndexed { i, t ->
                NewsTopicBlock(t, loader, top = i == 0, followed = secs[t.id]?.followed == true, card = card, ink = ink,
                    onOpen = { s -> News.opened(p, s); onOpen(s.url) },
                    onNotInterested = { News.notInterested(p, it) },
                    onFollow = { on -> News.follow(ctx, p, t, on) },
                    onBlock = { News.block(ctx, p, t) })
            }
            if (list.size > 7) Text(if (all) "Show Fewer Topics" else "Show More Topics",
                style = TextStyle(fontSize = 17.sp, color = Color(0xFF0088FE)),
                modifier = Modifier.padding(vertical = 4.dp).clickable { all = !all })
        }
    }
    Spacer(Modifier.height(30.dp))
}

@Composable
private fun NewsNote(text: String, card: Color, ink: Color, onClick: (() -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(card)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(20.dp)) {
        Text(text, style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, color = ink))
    }
}

@Composable
private fun NewsTopicBlock(t: NewsTopic, loader: ImageLoader, top: Boolean, followed: Boolean, card: Color, ink: Color, onOpen: (NewsStory) -> Unit,
                           onNotInterested: (NewsStory) -> Unit, onFollow: (Boolean) -> Unit, onBlock: () -> Unit) {
    val grey = Color(0xFF818183)
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t.title, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink), modifier = Modifier.weight(1f))
        if (followed) Text("Following", style = TextStyle(fontSize = 15.sp, color = Color(0xFF0088FE)), modifier = Modifier.padding(end = 8.dp))
        if (!top) Box {
            var menu by remember { mutableStateOf(false) }
            Text("•••", style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = grey),
                modifier = Modifier.clickable { menu = true }.padding(horizontal = 6.dp, vertical = 2.dp))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (t.followable) DropdownMenuItem(text = { Text(if (followed) "Unfollow" else "Follow “${t.title}”") },
                    onClick = { menu = false; onFollow(!followed) })
                DropdownMenuItem(text = { Text("Block “${t.title}”") }, onClick = { menu = false; onBlock() })
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        t.stories.take(if (top) 6 else 4).forEachIndexed { i, s ->
            Box {
                var menu by remember { mutableStateOf(false) }
                val m = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(card)
                    .combinedClickable(onLongClick = { menu = true }) { onOpen(s) }
                if (i == 0) Column(m) {
                    if (s.image != null) AsyncImage(model = s.image, contentDescription = null, imageLoader = loader, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentScale = ContentScale.Crop)
                    Column(Modifier.padding(14.dp)) {
                        Text(s.publisher, style = TextStyle(fontSize = 13.sp, color = grey), maxLines = 1)
                        Text(s.title, style = TextStyle(fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = ink),
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (s.excerpt.isNotBlank()) Text(s.excerpt, style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, color = grey),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                } else Row(m.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.publisher, style = TextStyle(fontSize = 13.sp, color = grey), maxLines = 1)
                        Text(s.title, style = TextStyle(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = ink),
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (s.image != null) AsyncImage(model = s.image, contentDescription = null, imageLoader = loader, modifier = Modifier.padding(start = 12.dp).size(72.dp).clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Not Interested") }, onClick = { menu = false; onNotInterested(s) })
                }
            }
        }
    }
    Spacer(Modifier.height(20.dp))
}
