package com.offlinemsg.transport

import kotlinx.coroutines.flow.Flow

sealed interface TransportEvent {
    data class Found(val id: String, val name: String) : TransportEvent
    data class Lost(val id: String) : TransportEvent
    data class Connected(val id: String) : TransportEvent
    data class Disconnected(val id: String) : TransportEvent
    data class Received(val id: String, val bytes: ByteArray) : TransportEvent
    data class Sent(val tag: String) : TransportEvent   // outgoing payload fully transferred
    data class Info(val text: String) : TransportEvent
}

/** Swap-able radio layer: Nearby in production, Loopback for one-phone tests. */
interface Transport {
    val events: Flow<TransportEvent>
    /** Which endpoint ids belong to this transport (used by CompositeTransport to route sends). */
    fun owns(id: String): Boolean = false
    fun start(localName: String)
    fun stop()
    /** tag (e.g. message id) is echoed back in TransportEvent.Sent once the bytes left the radio. */
    fun send(id: String, bytes: ByteArray, tag: String? = null)
}
