package com.offlinemsg.transport

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Debug-only: lets app A and app B on the SAME phone talk over 127.0.0.1 UDP.
 * Tests protocol/ACK/streak logic, not the radios. No peer-loss detection.
 */
class LoopbackTransport(
    private val listenPort: Int,
    private val peerPort: Int,
    private val scope: CoroutineScope,
) : Transport {
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()
    private val lo = InetAddress.getByName("127.0.0.1")
    private val peerId = "loopback-peer"
    private var socket: DatagramSocket? = null
    private val jobs = mutableListOf<Job>()
    @Volatile private var connected = false

    private fun raw(type: Byte, body: ByteArray = ByteArray(0)) {
        val d = byteArrayOf(type) + body
        runCatching { socket?.send(DatagramPacket(d, d.size, lo, peerPort)) }
    }

    override fun start(localName: String) {
        val s = DatagramSocket(listenPort, lo).also { socket = it }
        jobs += scope.launch(Dispatchers.IO) {
            val buf = ByteArray(4096)
            while (isActive) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (e: Exception) { break }
                if (p.length == 0) continue
                val data = p.data.copyOf(p.length)
                if (!connected) {
                    connected = true
                    _events.tryEmit(TransportEvent.Found(peerId, "loopback"))
                    _events.tryEmit(TransportEvent.Connected(peerId))
                }
                when (data[0]) {
                    HELLO -> raw(ACK)
                    DATA -> _events.tryEmit(TransportEvent.Received(peerId, data.copyOfRange(1, data.size)))
                }
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) { if (!connected) raw(HELLO); delay(2000) }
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

    private companion object { const val HELLO: Byte = 0; const val ACK: Byte = 1; const val DATA: Byte = 2 }
}
