package com.offlinemsg.transport

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Debug-only: lets two nearMe installs on the SAME phone (live <-> A) talk over 127.0.0.1 UDP.
 * Tests protocol/ACK/streak/chat logic, not the radios. Has keepalive + restart detection,
 * so stopping/restarting either app shows "out of range" / reconnects by itself.
 */
class LoopbackTransport(
    private val listenPort: Int,
    private val peerPort: Int,
    private val scope: CoroutineScope,
) : Transport {
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()
    private val lo = InetAddress.getByName("127.0.0.1")
    private val peerId = PEER_ID
    private var socket: DatagramSocket? = null
    private val jobs = mutableListOf<Job>()
    @Volatile private var connected = false
    @Volatile private var lastRx = 0L
    @Volatile private var connectedAt = 0L

    private fun raw(type: Byte, body: ByteArray = ByteArray(0)) {
        val d = byteArrayOf(type) + body
        runCatching { socket?.send(DatagramPacket(d, d.size, lo, peerPort)) }
    }

    private fun markConnected(announceFound: Boolean) {
        connected = true; connectedAt = System.currentTimeMillis()
        if (announceFound) _events.tryEmit(TransportEvent.Found(peerId, "loopback"))
        _events.tryEmit(TransportEvent.Connected(peerId))
    }

    override fun start(localName: String) {
        val s = try {
            DatagramSocket(listenPort, lo)
        } catch (e: Exception) {
            _events.tryEmit(TransportEvent.Info("loopback port $listenPort busy: ${e.message}"))
            return
        }
        socket = s
        jobs += scope.launch(Dispatchers.IO) {
            val buf = ByteArray(8192)
            while (isActive) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: Exception) { break }
                if (p.length == 0) continue
                val data = p.data.copyOf(p.length)
                val now = System.currentTimeMillis()
                lastRx = now
                if (!connected) {
                    markConnected(true)
                } else if (data[0] == HELLO && now - connectedAt > 3000) {
                    // peer app restarted: drop old session and re-handshake
                    _events.tryEmit(TransportEvent.Disconnected(peerId))
                    markConnected(false)
                }
                when (data[0]) {
                    HELLO -> raw(ACK)
                    DATA -> _events.tryEmit(TransportEvent.Received(peerId, data.copyOfRange(1, data.size)))
                }
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!connected) raw(HELLO)
                else {
                    raw(KEEP)
                    if (System.currentTimeMillis() - lastRx > 7000) {
                        connected = false
                        _events.tryEmit(TransportEvent.Disconnected(peerId))
                    }
                }
                delay(2000)
            }
        }
    }

    override fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        socket?.close(); socket = null; connected = false
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        raw(DATA, bytes)
        if (tag != null) _events.tryEmit(TransportEvent.Sent(tag))
    }

    companion object {
        const val PEER_ID = "loopback-peer"
        private const val HELLO: Byte = 0; private const val ACK: Byte = 1; private const val DATA: Byte = 2; private const val KEEP: Byte = 3
    }
}
