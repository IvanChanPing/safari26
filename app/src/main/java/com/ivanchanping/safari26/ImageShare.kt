package com.ivanchanping.safari26

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.File
import java.io.FileOutputStream
import java.net.URLConnection
import kotlin.math.absoluteValue
import kotlin.random.Random

/**
 * ImageShare.kt — long-press an image > "Copy" / "Share…". A port of Firefox's own code (MPL 2.0, release branch):
 *  - feature-downloads temporary/TemporaryDownloadFeature: fetch the image (private flag + referrer), require a
 *    successful response, guess the extension from the bytes then the Content-Type (default "jpg"), write it to
 *    cacheDir/mozac_share_cache/<random>.<ext>; old files there are deleted on start.
 *  - support-ktx Context.copyImage / Context.shareMedia: hand the file out through a FileProvider limited to that cache
 *    folder (res/xml/share_file_paths.xml) — clipboard ClipData.newUri, or an ACTION_SEND chooser with a preview.
 * Fetching goes through Gecko (GeckoWebExecutor = what Firefox's GeckoViewFetchClient wraps), so site cookies apply.
 * Runs on Browser's io executor; results come back on the main thread. Status: compile-checked only; on-device UNVERIFIED.
 */
object ImageShare {
    private const val CACHE_DIR = "mozac_share_cache"
    private const val DEFAULT_IMAGE_EXTENSION = "jpg"
    private const val TIMEOUT_MS = 20_000L      // TemporaryDownloadFeature.operationTimeoutMs

    private fun dir(ctx: Context) = File(ctx.cacheDir, CACHE_DIR).apply { mkdirs() }

    /** TemporaryDownloadFeature.cleanupCache: called once at start-up. */
    fun cleanup(ctx: Context) { File(ctx.cacheDir, CACHE_DIR).listFiles()?.forEach { runCatching { it.deleteRecursively() } } }

    /** Blocking: call on a background thread. */
    private fun download(ctx: Context, runtime: GeckoRuntime, url: String, private: Boolean, referrer: String?): Pair<File, String?> {
        val req = WebRequest.Builder(url).apply { referrer?.let { referrer(it) } }.build()
        val r = GeckoWebExecutor(runtime).fetch(req, if (private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE).poll(TIMEOUT_MS)
            ?: error("no response")
        val body = r.body
        if (r.statusCode !in 200..299 || body == null) { body?.close(); error("Resource is not available to download (${r.statusCode})") }
        val headerType = r.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value?.substringBefore(';')?.trim()
        return body.buffered().use { input ->
            val sniffed = URLConnection.guessContentTypeFromStream(input) ?: headerType
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(sniffed)?.ifEmpty { null } ?: DEFAULT_IMAGE_EXTENSION
            val f = File(dir(ctx), Random.nextInt().absoluteValue.toString() + "." + ext)
            FileOutputStream(f).use { input.copyTo(it) }
            f to sniffed
        }
    }

    private fun uri(ctx: Context, f: File) = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)

    fun copy(b: Browser, url: String, private: Boolean, referrer: String?, onDone: (Boolean) -> Unit) = b.background {
        val ok = runCatching {
            val (f, _) = download(b.ctx, b.runtime, url, private, referrer)
            val cm = b.ctx.getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newUri(b.ctx.contentResolver, "Copied media URI", uri(b.ctx, f)))
        }.onFailure { Diag.log("copy image failed: $it") }.isSuccess
        b.onMain { onDone(ok) }
    }

    fun share(b: Browser, url: String, private: Boolean, referrer: String?, onDone: (Boolean) -> Unit) = b.background {
        val ok = runCatching {
            val (f, type) = download(b.ctx, b.runtime, url, private, referrer)
            val u = uri(b.ctx, f)
            val send = Intent(Intent.ACTION_SEND).apply {
                this.type = type ?: b.ctx.contentResolver.getType(u)
                flags = Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_GRANT_READ_URI_PERMISSION
                putExtra(Intent.EXTRA_STREAM, u)
                if (Build.VERSION.SDK_INT >= 29) clipData = ClipData.newRawUri(u.toString(), u)   // thumbnail preview
            }
            b.ctx.startActivity(Intent.createChooser(send, null).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION })
        }.onFailure { Diag.log("share image failed: $it") }.isSuccess
        b.onMain { onDone(ok) }
    }
}
