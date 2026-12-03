package com.offlinemsg.transport

import android.content.Context
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentHashMap

class NearbyTransport(ctx: Context) : Transport {
    private val client = Nearby.getConnectionsClient(ctx)
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()
    private var localName = ""
    private val tags = ConcurrentHashMap<Long, String>()

    private fun emit(e: TransportEvent) { _events.tryEmit(e) }

    private fun hint(m: String?) =
        if (m?.contains("8007") == true) " -> turn ON Bluetooth, Wi-Fi and Location (Radio tab shows which is off)" else ""

    private val payloadCb = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, p: Payload) {
            p.asBytes()?.let { emit(TransportEvent.Received(id, it)) }
        }
        override fun onPayloadTransferUpdate(id: String, u: PayloadTransferUpdate) {
            when (u.status) {
                PayloadTransferUpdate.Status.SUCCESS -> tags.remove(u.payloadId)?.let { emit(TransportEvent.Sent(it)) }
                PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED -> tags.remove(u.payloadId)
                else -> {}
            }
        }
    }

    private val connCb = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            client.acceptConnection(id, payloadCb) // Phase 2: verify public key vs friend code here
        }
        override fun onConnectionResult(id: String, r: ConnectionResolution) {
            if (r.status.isSuccess) emit(TransportEvent.Connected(id))
            else emit(TransportEvent.Info("conn fail ${r.status.statusCode}"))
        }
        override fun onDisconnected(id: String) = emit(TransportEvent.Disconnected(id))
    }

    private val discCb = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            emit(TransportEvent.Found(id, info.endpointName))
            // Both sides discover each other: only the smaller name initiates, avoiding collisions.
            if (localName < info.endpointName) {
                client.requestConnection(localName, id, connCb)
                    .addOnFailureListener { emit(TransportEvent.Info("request fail: ${it.message}")) }
            }
        }
        override fun onEndpointLost(id: String) = emit(TransportEvent.Lost(id))
    }

    override fun start(localName: String) {
        this.localName = localName
        val s = Strategy.P2P_CLUSTER
        client.startAdvertising(localName, SERVICE_ID, connCb,
            AdvertisingOptions.Builder().setStrategy(s).build())
            .addOnFailureListener { emit(TransportEvent.Info("advertise fail: ${it.message}${hint(it.message)}")) }
        client.startDiscovery(SERVICE_ID, discCb,
            DiscoveryOptions.Builder().setStrategy(s).build())
            .addOnFailureListener { emit(TransportEvent.Info("discover fail: ${it.message}${hint(it.message)}")) }
    }

    override fun stop() {
        client.stopAdvertising(); client.stopDiscovery(); client.stopAllEndpoints()
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        val p = Payload.fromBytes(bytes)
        if (tag != null) tags[p.id] = tag
        client.sendPayload(id, p)
    }

    companion object { const val SERVICE_ID = "com.offlinemsg.service" }
}
