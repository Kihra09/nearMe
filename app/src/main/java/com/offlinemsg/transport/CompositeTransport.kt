package com.offlinemsg.transport

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge

/** Internet and loopback always; the radio (Nearby) only when switched on. */
class CompositeTransport(private val radio: Transport?, private val extras: List<Transport>) : Transport {
    private val own = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 16)
    override val events: Flow<TransportEvent> =
        (listOfNotNull(radio?.events, own) + extras.map { it.events }).merge()

    override fun owns(id: String) = radio?.owns(id) == true || extras.any { it.owns(id) }

    override fun start(localName: String) {
        extras.forEach {
            try { it.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("transport start failed: ${e.message}")) }
        }
        radio?.let {
            try { it.start(localName) } catch (e: Exception) { own.tryEmit(TransportEvent.Info("radio start failed: ${e.message}")) }
        }
    }

    override fun stop() {
        extras.forEach { try { it.stop() } catch (e: Exception) { } }
        radio?.let { try { it.stop() } catch (e: Exception) { } }
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        (extras.firstOrNull { it.owns(id) } ?: radio)?.send(id, bytes, tag)
    }
}
