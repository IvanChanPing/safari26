package com.ivanchanping.safari26

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/**
 * DownloadService.kt — saves web downloads to the phone's Downloads folder, the way Firefox does it
 * (android-components feature-downloads AbstractFetchDownloadService, release branch, read 2026-12-09):
 *  - a FOREGROUND SERVICE of type dataSync (Firefox's manifest declares FOREGROUND_SERVICE + FOREGROUND_SERVICE_DATA_SYNC
 *    + POST_NOTIFICATIONS), so a long download keeps going when the user leaves the app;
 *  - an ongoing "Downloading <name>" notification with a progress bar, updated at most once per second (Android's
 *    notification rate limit, same check as Firefox's isUnderNotificationUpdateLimit), then a "Download complete" /
 *    "Download failed" notification.
 * Input: the WebResponse body from GeckoView (ContentDelegate.onExternalResponse for page downloads, or
 * GeckoWebExecutor.fetch for "Download Linked File" — both go through Gecko's network stack, so cookies/logins apply).
 * Output: MediaStore.Downloads on API 29+ (row is IS_PENDING until the copy finishes, so other apps never see a half
 * file); the app's own Downloads folder on API 26-28. Errors go to Diag (auto-uploaded) and a toast via onDone.
 * Status: compile-checked in CI only; on-device behaviour UNVERIFIED.
 */
class DownloadService : Service() {

    class Job(val name: String, val mime: String, val length: Long?, val body: InputStream, val onDone: (Boolean, String, String?) -> Unit) {
        val id = ids.incrementAndGet()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val FG_ID = 4100
        private val ids = AtomicInteger(FG_ID)
        private val queue = LinkedBlockingQueue<Job>()

        /** Called by Browser.saveDownload on the main thread. */
        fun enqueue(ctx: Context, job: Job) {
            queue.add(job)
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        }
    }

    @Volatile private var worker: Thread? = null
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channel()
        // Must call startForeground right away (within a few seconds of startForegroundService).
        ServiceCompat.startForeground(this, FG_ID, progress("Downloading", 0, true),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (worker == null) worker = Thread({ drain() }, "safari26-download").also { it.start() }
        return START_NOT_STICKY
    }

    private fun drain() {
        while (true) {
            val job = queue.poll() ?: break
            var saved: String? = null   // content:// Uri of the finished file (Settings > Downloads list opens it)
            val ok = try { saved = save(job); true } catch (e: Exception) { Diag.log("download failed ${job.name}: $e"); false }
            nm.notify(job.id, NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(if (ok) "Download complete" else "Download failed").setContentText(job.name)
                .setAutoCancel(true).build())
            job.onDone(ok, job.name, saved)
        }
        worker = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        // A job that arrived while this worker was finishing: start the service again for it.
        if (queue.isNotEmpty()) try { ContextCompat.startForegroundService(this, Intent(this, DownloadService::class.java)) }
            catch (e: Exception) { Diag.log("download restart failed: $e") }
    }

    private fun save(job: Job): String? {
        var last = 0L
        val copy: (java.io.OutputStream) -> Unit = { out ->
            job.body.use { input ->
                val buf = ByteArray(64 * 1024); var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    val now = System.currentTimeMillis()
                    if (now - last >= 1000) { // Android allows ~1 notification update per second
                        last = now
                        val pct = job.length?.takeIf { it > 0 }?.let { (done * 100 / it).toInt().coerceIn(0, 100) }
                        nm.notify(FG_ID, progress(job.name, pct ?: 0, pct == null))
                    }
                }
            }
        }
        // Settings > Downloads > "Other…" folder (a SAF tree). Only used when creating the file there works, which happens
        // BEFORE any byte is read, so a lost grant / removed folder falls back to Downloads with the whole body intact.
        otherFolder()?.let { parent ->
            val doc = try { android.provider.DocumentsContract.createDocument(contentResolver, parent, job.mime, job.name) }
                catch (e: Exception) { Diag.log("download folder create failed ${job.name}: $e"); null }
            if (doc != null) {
                try { contentResolver.openOutputStream(doc)!!.use(copy) }
                catch (e: Exception) { runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, doc) }; throw e }
                Diag.log("download saved to chosen folder ${job.name}")
                return doc.toString()
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, job.name); put(MediaStore.Downloads.MIME_TYPE, job.mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS); put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("no MediaStore row")
            try {
                contentResolver.openOutputStream(uri)!!.use(copy)
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { contentResolver.delete(uri, null, null); throw e }
            return uri.toString()
        } else {
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
            File(dir, job.name).outputStream().use(copy)
            return null
        }
    }

    /** otherFolder — the folder picked in Settings > Downloads > "Other…" as a parent document Uri, or null when "On My
     *  Phone" is selected or the persisted write grant is gone (folder moved/deleted, or the grant was revoked). */
    private fun otherFolder(): android.net.Uri? {
        val p = getSharedPreferences("safari26", MODE_PRIVATE)
        if (!p.getBoolean("set:dlTreeOn", false)) return null
        val tree = p.getString("set:dlTree", null)?.let(android.net.Uri::parse) ?: return null
        if (contentResolver.persistedUriPermissions.none { it.uri == tree && it.isWritePermission }) {
            Diag.log("download folder grant gone -> Downloads"); return null
        }
        return android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
    }

    /** downloadProgressNotification — ongoing system notification: download arrow icon, file name, horizontal progress bar. */
    private fun progress(title: String, pct: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, pct, indeterminate).build()

    private fun channel() {
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
    }
}
