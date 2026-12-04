package com.offlinemsg.core

import android.content.Context
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.crypto.Verify
import com.offlinemsg.protocol.Packet
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID

/** One-tap on-device check of every piece the handshake depends on. Run off the main thread. */
object SelfTest {
    fun run(ctx: Context): List<String> {
        val out = mutableListOf<String>()
        fun step(name: String, f: () -> Boolean) {
            out += try {
                if (f()) "selftest OK: $name" else "selftest FAIL: $name ${Verify.lastError ?: ""}"
            } catch (t: Throwable) {
                "selftest FAIL: $name -> ${t.javaClass.simpleName}: ${t.message}"
            }
        }
        val id = try { Identity.get(ctx) } catch (t: Throwable) {
            out += "selftest FAIL: identity -> ${t.javaClass.simpleName}: ${t.message}"
            return out
        }
        step("identity key 32 bytes") { id.publicKey.size == 32 }
        step("friend code checksum") { FriendCode.isValid(id.friendCode) }
        step("sign + verify") { val m = "hello".toByteArray(); Verify.ok(id.publicKey, m, id.sign(m)) }
        step("rejects tampered message") {
            !Verify.ok(id.publicKey, "other".toByteArray(), id.sign("hello".toByteArray()))
        }
        step("x25519 + hkdf + aes-gcm") {
            val a = X25519.generatePrivateKey(); val b = X25519.generatePrivateKey()
            val s1 = X25519.computeSharedSecret(a, X25519.publicFromPrivate(b))
            val s2 = X25519.computeSharedSecret(b, X25519.publicFromPrivate(a))
            val g = AesGcmJce(Hkdf.computeHkdf("HMACSHA256", s1, ByteArray(32), "t".toByteArray(), 32))
            val aad = ByteArray(3)
            s1.contentEquals(s2) && String(g.decrypt(g.encrypt("hi".toByteArray(), aad), aad)) == "hi"
        }
        step("packet encode/decode") {
            val p = Packet(Packet.CHAT, UUID.randomUUID(), ByteArray(12), ByteArray(5))
            val q = Packet.decode(p.encode())
            q != null && q.id == p.id && q.payload.size == 5 && q.type == Packet.CHAT
        }
        step("loopback udp (needs INTERNET)") {
            val lo = InetAddress.getByName("127.0.0.1")
            DatagramSocket(0, lo).use { s ->
                s.soTimeout = 800
                s.send(DatagramPacket(byteArrayOf(1, 2, 3), 3, lo, s.localPort))
                val r = DatagramPacket(ByteArray(8), 8)
                s.receive(r)
                r.length == 3
            }
        }
        step("internet relay reachable") {
            val uri = java.net.URI(ctx.getSharedPreferences("radio", Context.MODE_PRIVATE)
                .getString("relay", com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
                ?: com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
            val port = if (uri.port > 0) uri.port else 8883
            java.net.Socket().use { s -> s.connect(java.net.InetSocketAddress(uri.host, port), 4000); true }
        }
        out += "selftest done"
        return out
    }
}
