// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (C) 2026 Michele Salerno e i contributori di EduWISP
package org.eduwisp.dpc.sync

import android.app.admin.DeviceAdminService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import org.eduwisp.dpc.protocol.ProtocolClient
import org.eduwisp.dpc.protocol.Result
import org.eduwisp.dpc.store.PrefsAgentStore

/**
 * Android tiene attivo questo servizio da solo quando il DPC è device owner. A schermo acceso
 * chiede ogni 30 secondi se la policy è cambiata, così lo sblocco del docente arriva subito;
 * a schermo spento non fa nulla e resta la sincronizzazione periodica.
 */
class NewsService : DeviceAdminService() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private val check = NewsCheck()

    private val poll = object : Runnable {
        override fun run() {
            if (!getSystemService(PowerManager::class.java).isInteractive) return
            ask()
            handler.postDelayed(this, NewsCheck.INTERVAL_MS)
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = restart()
    }

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("eduwisp-novita").apply { start() }
        handler = Handler(thread.looper)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON)) // solo avvisi del sistema
        restart()
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        thread.quitSafely()
        super.onDestroy()
    }

    private fun restart() {
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    private fun ask() {
        val store = PrefsAgentStore(this)
        val server = store.serverUrl ?: return
        val token = store.deviceToken ?: return
        if (store.retired) return
        val result = ProtocolClient(server).news(token)
        if (result is Result.Ok && check.shouldSync(result.value, store.policyVersionApplied, SystemClock.elapsedRealtime())) {
            Sync.runNow(this)
        }
    }
}
