package com.ivanchanping.safari26

import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingDeque
import kotlin.concurrent.thread

/**
 * Diag.kt — error/crash reporter so problems reach the developer without the user copying logs.
 * Lines go to <DIAG_HOST>/imelog/safari26 on a background thread with a bounded queue (max 200 lines, 500 chars each,
 * oldest dropped). DIAG_HOST comes from the build (CI secret SAFARI26_DIAG_HOST); when blank, nothing is sent.
 * Logged: uncaught crashes (stack), engine content-process crash/kill, reader/download/state-load failures.
 */
object Diag {
    private val q = LinkedBlockingDeque<String>()
    private const val MAX = 200

    fun start() {
        if (BuildConfig.DIAG_HOST.isBlank()) return
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { post("CRASH ${t.name}: ${e.stackTraceToString().take(4000)}") } catch (_: Throwable) {}
            prev?.uncaughtException(t, e)
        }
        thread(name = "diag", isDaemon = true) {
            while (true) {
                val first = q.take(); val batch = StringBuilder(first)
                while (q.isNotEmpty()) batch.append('\n').append(q.poll())
                try { post(batch.toString()) } catch (_: Exception) {}
            }
        }
        log("start ${BuildConfig.VERSION_NAME} sdk=${Build.VERSION.SDK_INT}")
    }

    fun log(line: String) {
        if (BuildConfig.DIAG_HOST.isBlank()) return
        while (q.size >= MAX) q.pollFirst()
        q.offer("${System.currentTimeMillis()} ${line.take(500)}")
    }

    private fun post(body: String) {
        val c = URL(BuildConfig.DIAG_HOST + "/imelog/safari26").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("X-Device", Build.MODEL)
        c.outputStream.use { it.write(body.toByteArray()) }
        c.responseCode; c.disconnect()
    }
}
