package com.offlinemsg.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge

/** Debug builds: real radios (Nearby) AND same-phone loopback at once - no toggle needed. */
class CompositeTransport(private val radio: Transport, private val loop: Transport) : Transport {
    private val own = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 16)
    override val events: Flow<TransportEvent> = merge(radio.events, loop.events, own)

    override fun start(localName: String) {
        try { loop.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("loopback start failed: ${e.message}")) }
        try { radio.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("nearby start failed: ${e.message}")) }
    }

    override fun stop() {
        try { loop.stop() } catch (e: Exception) { }
        try { radio.stop() } catch (e: Exception) { }
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        if (id == LoopbackTransport.PEER_ID) loop.send(id, bytes, tag) else radio.send(id, bytes, tag)
    }
}
