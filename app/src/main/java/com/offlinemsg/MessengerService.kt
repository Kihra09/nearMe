package com.offlinemsg

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.offlinemsg.core.Engine
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb
import com.offlinemsg.transport.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Always-on internet link (starts with the app). Radio is optional and started from the Radio tab. */
class MessengerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var transport: Transport? = null
    private var collectJob: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); return START_NOT_STICKY }
            ACTION_PING -> {
                val msg = "ping@${System.currentTimeMillis() % 100000}".toByteArray()
                Bus.peers.value.forEach { transport?.send(it, msg) }
                Bus.log("sent ping to ${Bus.peers.value.size} peer(s)")
                return START_STICKY
            }
        }
        startFg()
        // already running and nobody asked for a restart: keep the live links
        if (transport != null && intent?.getBooleanExtra(EXTRA_RESTART, false) != true) return START_STICKY
        try {
            collectJob?.cancel()
            transport?.stop()
            val sp = getSharedPreferences("radio", MODE_PRIVATE)
            val radioOn = sp.getBoolean("radioOn", false)
            val extras = mutableListOf<Transport>()
            if (BuildConfig.DEBUG) extras += LoopbackTransport(BuildConfig.LISTEN_PORT, BuildConfig.PEER_PORT, scope)
            if (sp.getBoolean("internet", true)) {
                extras += InternetTransport(
                    sp.getString("relay", InternetTransport.DEFAULT_RELAY) ?: InternetTransport.DEFAULT_RELAY,
                    Identity.get(applicationContext).body,
                    AppDb.get(applicationContext).contacts().all().map { l -> l.map { it.friendCode } },
                    scope,
                )
            }
            Bus.internet = extras.filterIsInstance<InternetTransport>().firstOrNull()
            val radio: Transport? = if (radioOn) NearbyTransport(this) else null
            val t = CompositeTransport(radio, extras)
            transport = t
            val eng = Engine(applicationContext, scope, t)
            Bus.engine = eng
            collectJob = scope.launch { t.events.collect { onEvent(it); eng.onEvent(it) } }
            val name = "${Build.MODEL}-${(1000..9999).random()}"
            t.start(name)
            Bus.running.value = true
            Bus.log("started $name: internet ${if (Bus.internet != null) "on" else "off"}, radio ${if (radioOn) "on" else "off"}")
        } catch (e: Throwable) {
            Bus.log("START FAILED: ${e.javaClass.simpleName}: ${e.message}")
            shutdown()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun onEvent(e: TransportEvent) {
        when (e) {
            is TransportEvent.Found -> Bus.log("found ${e.name}")
            is TransportEvent.Lost -> Bus.log("lost ${e.id}")
            is TransportEvent.Connected -> { Bus.peers.update { it + e.id }; Bus.log("connected ${e.id}") }
            is TransportEvent.Disconnected -> { Bus.peers.update { it - e.id }; Bus.log("disconnected ${e.id}") }
            is TransportEvent.Received ->
                if (e.bytes.size < com.offlinemsg.protocol.Packet.HEADER) Bus.log("rx: ${String(e.bytes)}")
            is TransportEvent.Sent -> {}
            is TransportEvent.Info -> Bus.log(e.text)
        }
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Messenger", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("nearMe is on")
            .setContentText("Connected for messages")
            .setOngoing(true).build()
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun shutdown() {
        collectJob?.cancel(); transport?.stop(); transport = null; Bus.engine = null; Bus.internet = null
        Bus.online.value = emptySet(); Bus.requests.value = emptyMap()
        Bus.running.value = false; Bus.peers.value = emptySet(); Bus.log("stopped")
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    override fun onDestroy() { Bus.engine = null; transport?.stop(); scope.cancel(); super.onDestroy() }

    companion object {
        private const val CH = "msgr"
        const val ACTION_STOP = "com.offlinemsg.STOP"
        const val ACTION_PING = "com.offlinemsg.PING"
        const val EXTRA_RESTART = "restart"

        fun intent(ctx: Context, action: String? = null) =
            Intent(ctx, MessengerService::class.java).setAction(action)
    }
}
