package com.offlinemsg.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge

/** Runs the radio (Nearby) plus any extra transports (same-phone loopback, internet relay) at once. */
class CompositeTransport(private val radio: Transport, private val extras: List<Transport>) : Transport {
    private val own = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 16)
    override val events: Flow<TransportEvent> = (listOf(radio.events, own) + extras.map { it.events }).merge()

    override fun owns(id: String) = radio.owns(id) || extras.any { it.owns(id) }

    override fun start(localName: String) {
        extras.forEach {
            try { it.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("transport start failed: ${e.message}")) }
        }
        try { radio.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("nearby start failed: ${e.message}")) }
    }

    override fun stop() {
        extras.forEach { try { it.stop() } catch (e: Exception) { } }
        try { radio.stop() } catch (e: Exception) { }
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        (extras.firstOrNull { it.owns(id) } ?: radio).send(id, bytes, tag)
    }
}
