package com.offlinemsg.transport

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlin.random.Random

/**
 * Debug-only: lets two nearMe installs on the SAME phone (live <-> A) talk over 127.0.0.1 UDP.
 * Datagram = [type][4-byte sender instance id][body]. A changed instance id means the peer app
 * restarted, so we drop the old session and handshake again (fixes "connected but friends: 0").
 * Keepalive every 2s; no traffic for 7s => disconnected.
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
    private val myInstance: ByteArray = ByteBuffer.allocate(4).putInt(Random.nextInt()).array()
    @Volatile private var connected = false
    @Volatile private var lastRx = 0L
    @Volatile private var peerInstance = 0

    private fun raw(type: Byte, body: ByteArray = ByteArray(0)) {
        val d = byteArrayOf(type) + myInstance + body
        runCatching { socket?.send(DatagramPacket(d, d.size, lo, peerPort)) }
    }

    private fun markConnected(announceFound: Boolean) {
        connected = true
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
                if (p.length < 5) continue
                val data = p.data.copyOf(p.length)
                val inst = ByteBuffer.wrap(data, 1, 4).int
                lastRx = System.currentTimeMillis()
                if (!connected) {
                    peerInstance = inst
                    markConnected(true)
                } else if (inst != peerInstance) {
                    // peer app restarted: drop the old session, handshake again
                    peerInstance = inst
                    _events.tryEmit(TransportEvent.Disconnected(peerId))
                    markConnected(false)
                }
                when (data[0]) {
                    HELLO -> raw(ACK)
                    DATA -> _events.tryEmit(TransportEvent.Received(peerId, data.copyOfRange(5, data.size)))
                }
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!connected) raw(HELLO)
                else {
                    raw(KEEP)
                    if (System.currentTimeMillis() - lastRx > 7000) {
                        connected = false; peerInstance = 0
                        _events.tryEmit(TransportEvent.Disconnected(peerId))
                    }
                }
                delay(2000)
            }
        }
    }

    override fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        socket?.close(); socket = null; connected = false; peerInstance = 0
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        raw(DATA, bytes)
        if (tag != null) _events.tryEmit(TransportEvent.Sent(tag))
    }

    companion object {
        const val PEER_ID = "loopback-peer"
        private const val HELLO: Byte = 0
        private const val ACK: Byte = 1
        private const val DATA: Byte = 2
        private const val KEEP: Byte = 3
    }
}
