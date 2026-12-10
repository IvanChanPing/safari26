package com.ivanchanping.safari26

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat
import org.torproject.jni.TorService

/**
 * TorProxy.kt — Settings > Hide IP Address > "Through Tor": Tor runs INSIDE this app (Guardian Project tor-android
 * 0.4.9.18.1, Tor 0.4.9.18, Maven Central; no Orbot needed). TorService reads TorService.getTorrc(); we pin
 * "SOCKSPort 9149" there so the engine's startup prefs (startupNetPrefs, Browser.kt) can point Gecko's SOCKS5 proxy
 * at 127.0.0.1:9149 before Tor has finished starting. Pages fail to load until Tor reports ON (first start can take
 * ~10-30 s); the toast tells the user. Status broadcasts (ACTION_STATUS: STARTING / ON / STOPPING / OFF) go to the toast
 * and Diag. Switching Hide IP Address live (Browser.applyHideIp, 2026-12-10): stop() unbinds; TorService is bound-only
 * here, so Android destroys it and TorService.onDestroy asks Tor to shut down (tor-android 0.4.9.18.1 TorService.java
 * onDestroy -> shutdownTor). Status: compile-checked only; not run on a phone.
 */
object TorProxy {
    const val SOCKS_PORT = 9149
    private var started = false
    private var receiver: BroadcastReceiver? = null
    private var connection: ServiceConnection? = null

    fun start(ctx: Context, onStatus: (String) -> Unit) {
        if (started) return
        started = true
        runCatching { TorService.getTorrc(ctx).writeText("SOCKSPort $SOCKS_PORT\n") }
            .onFailure { Diag.log("tor torrc write failed: $it") }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val s = i.getStringExtra(TorService.EXTRA_STATUS) ?: return
                Diag.log("tor status $s")
                onStatus(s)
            }
        }
        receiver = r
        ContextCompat.registerReceiver(ctx.applicationContext, r, IntentFilter(TorService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) { Diag.log("tor service bound") }
            override fun onServiceDisconnected(name: ComponentName?) { Diag.log("tor service disconnected") }
        }
        connection = c
        val ok = ctx.applicationContext.bindService(Intent(ctx, TorService::class.java), c, Context.BIND_AUTO_CREATE)
        Diag.log("tor bind requested ok=$ok")
    }

    /** Hide IP Address switched away from Through Tor: unbind (Tor shuts down, see header) and stop listening. */
    fun stop(ctx: Context) {
        if (!started) return
        started = false
        connection?.let { c -> runCatching { ctx.applicationContext.unbindService(c) }.onFailure { Diag.log("tor unbind failed: $it") } }
        receiver?.let { r -> runCatching { ctx.applicationContext.unregisterReceiver(r) } }
        connection = null; receiver = null
        Diag.log("tor stop requested")
    }
}
