package com.offlinemsg.transport

import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.data.Repo
import com.offlinemsg.protocol.Packet
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import com.offlinemsg.Bus
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import java.util.concurrent.ConcurrentHashMap

/**
 * Internet fallback: every phone listens on topic nearme/v1/<hex(tag of my friend code)> of an MQTT relay.
 * Payload on the wire = [12-byte sender tag][nearMe packet]. The packet is the SAME signed + AES-GCM encrypted
 * packet the radios use, so the relay only ever sees scrambled bytes and routing tags.
 * Endpoint id = "mqtt:<hex sender tag>". Needs internet on both phones, not a shared room.
 */
class InternetTransport(
    private val brokerUri: String,
    private val myBody: String,
    private val contacts: Flow<List<String>>,
    private val scope: CoroutineScope,
) : Transport {
    private val _events = MutableSharedFlow<TransportEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<TransportEvent> = _events.asSharedFlow()
    private val myTag = FriendCode.tag(myBody)
    private var client: MqttAsyncClient? = null
    private var options: MqttConnectOptions? = null
    private val known = ConcurrentHashMap<String, ByteArray>()      // endpoint id -> friend tag
    private val announced = ConcurrentHashMap.newKeySet<String>()   // endpoints we emitted Connected for
    private val jobs = mutableListOf<Job>()
    @Volatile private var up = false

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun topic(tag: ByteArray) = "nearme/v1/${hex(tag)}"
    private fun presenceTopic(tag: ByteArray) = "nearme/v1/presence/${hex(tag)}"
    override fun owns(id: String) = id.startsWith("mqtt:")

    private fun announce(ep: String) {
        if (up && announced.add(ep)) _events.tryEmit(TransportEvent.Connected(ep))
    }

    private fun connect() {
        val c = client ?: return
        val o = options ?: return
        try {
            c.connect(o, null, object : IMqttActionListener {
                override fun onSuccess(t: IMqttToken?) {}
                override fun onFailure(t: IMqttToken?, e: Throwable?) {
                    _events.tryEmit(TransportEvent.Info("internet: connect failed (${e?.message}) - retrying"))
                }
            })
        } catch (e: Exception) {
            // connect already in progress / client closed: ignore, the retry loop tries again
        }
    }

    override fun start(localName: String) {
        val c = MqttAsyncClient(brokerUri, "nearme-${hex(myTag)}", MemoryPersistence())
        client = c
        options = MqttConnectOptions().apply {
            isCleanSession = false
            isAutomaticReconnect = true
            connectionTimeout = 15
            keepAliveInterval = 30
            // if the app dies without saying goodbye, the relay publishes "offline" for us
            setWill(presenceTopic(myTag), "offline".toByteArray(), 1, true)
            if (brokerUri.startsWith("ssl")) socketFactory = javax.net.ssl.SSLSocketFactory.getDefault()
        }
        c.setCallback(object : MqttCallbackExtended {
            override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                up = true
                try {
                    c.subscribe("nearme/v1/presence/+", 0)
                    c.publish(presenceTopic(myTag), "online".toByteArray(), 1, true)
                } catch (e: Exception) { }
                try { c.subscribe(topic(myTag), 1) } catch (e: Exception) {
                    _events.tryEmit(TransportEvent.Info("internet: subscribe failed ${e.message}"))
                }
                _events.tryEmit(TransportEvent.Info("internet: connected to $serverURI"))
                known.keys.forEach { announce(it) }
            }

            override fun connectionLost(cause: Throwable?) {
                up = false
                _events.tryEmit(TransportEvent.Info("internet: connection lost ${cause?.message.orEmpty()}"))
                announced.forEach { _events.tryEmit(TransportEvent.Disconnected(it)) }
                announced.clear()
            }

            override fun messageArrived(topic: String?, message: MqttMessage?) {
                val tp = topic ?: ""
                if (tp.startsWith("nearme/v1/presence/")) {
                    val key = tp.removePrefix("nearme/v1/presence/")
                    val on = message?.payload?.let { String(it) } == "online"
                    Bus.presence.update { it + (key to on) }
                    return
                }
                val d = message?.payload ?: return
                if (d.size >= 12 && d.copyOfRange(0, 12).contentEquals(myTag)) {
                    // our own self-test echo: the relay round-trip works
                    if (String(d, 12, d.size - 12) == "PING") _events.tryEmit(TransportEvent.Info("internet self-test OK: relay round-trip works"))
                    return
                }
                if (d.size < 12 + Packet.HEADER) return
                val sender = d.copyOfRange(0, 12)
                val ep = "mqtt:${hex(sender)}"
                known.putIfAbsent(ep, sender)
                announce(ep)   // unknown sender: gives the engine a handshake state before it sees their hello
                _events.tryEmit(TransportEvent.Received(ep, d.copyOfRange(12, d.size)))
            }

            override fun deliveryComplete(token: IMqttDeliveryToken?) {}
        })

        jobs += scope.launch {
            contacts.collect { list ->
                list.filter { it.length == 16 && it != myBody && it != Repo.BOT_CODE }.forEach { code ->
                    val tag = FriendCode.tag(code)
                    val ep = "mqtt:${hex(tag)}"
                    known.putIfAbsent(ep, tag)
                    announce(ep)
                }
            }
        }
        jobs += scope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!up && client?.isConnected != true) connect()
                delay(15_000)
            }
        }
    }

    override fun stop() {
        jobs.forEach { it.cancel() }; jobs.clear()
        up = false; announced.clear()
        try { client?.publish(presenceTopic(myTag), "offline".toByteArray(), 1, true) } catch (e: Exception) { }
        try { client?.disconnect() } catch (e: Exception) { }
        try { client?.close() } catch (e: Exception) { }
        client = null
    }

    /** Publishes a PING to our own topic; the echo logs "internet self-test OK". */
    fun selfTest() {
        val c = client
        if (c == null || !up) { _events.tryEmit(TransportEvent.Info("internet self-test: not connected to relay")); return }
        try {
            c.publish(topic(myTag), myTag + "PING".toByteArray(), 1, false)
            _events.tryEmit(TransportEvent.Info("internet self-test: PING sent"))
        } catch (e: Exception) {
            _events.tryEmit(TransportEvent.Info("internet self-test failed: ${e.message}"))
        }
    }

    override fun send(id: String, bytes: ByteArray, tag: String?) {
        val c = client ?: return
        val to = known[id] ?: return
        if (!up) return
        try {
            c.publish(topic(to), myTag + bytes, 1, false, null, object : IMqttActionListener {
                override fun onSuccess(t: IMqttToken?) { if (tag != null) _events.tryEmit(TransportEvent.Sent(tag)) }
                override fun onFailure(t: IMqttToken?, e: Throwable?) {
                    _events.tryEmit(TransportEvent.Info("internet: publish failed ${e?.message}"))
                }
            })
        } catch (e: Exception) {
            _events.tryEmit(TransportEvent.Info("internet: publish error ${e.message}"))
        }
    }

    companion object {
        const val DEFAULT_RELAY = "ssl://broker.hivemq.com:8883"
    }
}
