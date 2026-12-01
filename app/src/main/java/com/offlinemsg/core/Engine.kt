package com.offlinemsg.core

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.google.crypto.tink.aead.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.offlinemsg.Bus
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.crypto.Verify
import com.offlinemsg.data.*
import com.offlinemsg.protocol.Packet
import com.offlinemsg.streak.StreakEngine
import com.offlinemsg.transport.Transport
import com.offlinemsg.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Glue: transport events <-> packets <-> Room. Idempotent by message UUID; states only move forward.
 * E2E: per-connection ephemeral X25519 (signed by the Ed25519 identity in HELLO) -> HKDF -> AES-GCM,
 * packet header bound as associated data. Forward secret per connection.
 */
class Engine(ctx: Context, private val scope: CoroutineScope, private val transport: Transport) {
    private val appCtx = ctx.applicationContext
    private val id = Identity.get(appCtx)
    private val db = AppDb.get(appCtx)
    private val myTag = FriendCode.tag(id.body)
    private val codeByEp = ConcurrentHashMap<String, String>()
    private val epByCode = ConcurrentHashMap<String, String>()
    private val ephPriv = ConcurrentHashMap<String, ByteArray>()
    private val sessions = ConcurrentHashMap<String, AesGcmJce>()

    fun onEvent(e: TransportEvent) {
        when (e) {
            is TransportEvent.Connected -> {
                val priv = X25519.generatePrivateKey()
                ephPriv[e.id] = priv
                transport.send(e.id, hello(priv))
            }
            is TransportEvent.Disconnected -> {
                ephPriv.remove(e.id); sessions.remove(e.id)
                codeByEp.remove(e.id)?.let { code ->
                    epByCode.remove(code); Bus.online.update { s -> s - code }
                }
            }
            is TransportEvent.Received -> scope.launch { handle(e.id, e.bytes) }
            is TransportEvent.Sent -> scope.launch { db.messages().setState(e.tag, State.SENT) }
            else -> {}
        }
    }

    private fun helloMsg(nonce: UUID, eph: ByteArray) =
        Packet.uuidBytes(nonce) + eph + "nearme-hello".toByteArray()

    /** HELLO payload: [32 identity pub][32 ephemeral pub][64 sig over nonce+eph][nick] */
    private fun hello(priv: ByteArray): ByteArray {
        val nonce = UUID.randomUUID()
        val eph = X25519.publicFromPrivate(priv)
        val sig = id.sign(helloMsg(nonce, eph))
        val nick = Prefs.nick(appCtx).toByteArray()
        return Packet(Packet.HELLO, nonce, ByteArray(12), id.publicKey + eph + sig + nick).encode()
    }

    private fun cmp(x: ByteArray, y: ByteArray): Int {
        for (i in x.indices) {
            val d = (x[i].toInt() and 255) - (y[i].toInt() and 255)
            if (d != 0) return d
        }
        return 0
    }

    private fun sessionFor(priv: ByteArray, theirEph: ByteArray): AesGcmJce {
        val shared = X25519.computeSharedSecret(priv, theirEph)
        val mine = X25519.publicFromPrivate(priv)
        val salt = if (cmp(mine, theirEph) <= 0) mine + theirEph else theirEph + mine
        return AesGcmJce(Hkdf.computeHkdf("HMACSHA256", shared, salt, "nearMe-v1".toByteArray(), 32))
    }

    private fun sendEnc(ep: String, type: Int, mid: UUID, code: String, plain: ByteArray, tag: String? = null) {
        val s = sessions[ep] ?: return
        val target = FriendCode.tag(code)
        val ct = s.encrypt(plain, Packet(type, mid, target, ByteArray(0)).header())
        transport.send(ep, Packet(type, mid, target, ct).encode(), tag)
    }

    private suspend fun handle(ep: String, bytes: ByteArray) {
        val p = Packet.decode(bytes) ?: return
        if (p.type == Packet.HELLO) return onHello(ep, p)
        val code = codeByEp[ep] ?: return                 // only verified, paired peers
        if (!p.target.contentEquals(myTag)) return        // not for me
        val s = sessions[ep] ?: return
        val plain = runCatching { s.decrypt(p.payload, p.header()) }.getOrNull() ?: return  // tampered/garbage
        val mid = p.id.toString()
        when (p.type) {
            Packet.CHAT -> {
                val fresh = db.messages().insert(MessageEntity(mid, code, false, String(plain),
                    System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.DELIVERED)) != -1L
                Repo.enqueueAck(db, code, mid, AckType.DELIVERED)
                flushAcks(code)
                if (fresh && StreakEngine.onMessage(appCtx, db, code, false)) sendStreak(code)
                if (Bus.openChat.value == code && Bus.foreground.value) Repo.markRead(db, code)
            }
            Packet.ACK_DELIVERED -> db.messages().setState(mid, State.DELIVERED)
            Packet.ACK_READ -> db.messages().setState(mid, State.READ)
            Packet.STREAK_SYNC -> if (plain.size >= 12) {
                val b = ByteBuffer.wrap(plain)
                val count = b.int; val day = b.long
                StreakEngine.merge(appCtx, db, code, count, day)
            }
        }
    }

    private suspend fun onHello(ep: String, p: Packet) {
        if (p.payload.size < 128) return
        val pub = p.payload.copyOfRange(0, 32)
        val eph = p.payload.copyOfRange(32, 64)
        val sig = p.payload.copyOfRange(64, 128)
        if (!Verify.ok(pub, helloMsg(p.id, eph), sig)) { Bus.log("bad hello signature"); return }
        val code = FriendCode.body(pub)
        val c = db.contacts().get(code)
        if (c == null) { Bus.log("unpaired peer ignored: ${String(p.payload, 128, p.payload.size - 128)}"); return }
        if (c.publicKeyBase64 != Base64.encodeToString(pub, Base64.NO_WRAP)) return
        val priv = ephPriv.remove(ep) ?: return           // one handshake per connection
        sessions[ep] = sessionFor(priv, eph)
        codeByEp[ep] = code; epByCode[code] = ep
        Bus.online.update { it + code }
        Bus.log("verified ${c.nickname} (encrypted)")
        flush(code, State.SENT)   // resend not-yet-delivered too; receiver dedupes by UUID
        flushAcks(code)
        sendStreak(code)
    }

    suspend fun flush(code: String, maxState: Int = State.QUEUED) {
        val ep = epByCode[code] ?: return
        for (m in db.messages().pendingOut(code, maxState)) {
            // SENT is set by TransportEvent.Sent (Nearby SUCCESS callback), not here
            sendEnc(ep, Packet.CHAT, UUID.fromString(m.messageId), code, m.bodyText.toByteArray(), tag = m.messageId)
        }
    }

    suspend fun flushAcks(code: String) {
        val ep = epByCode[code] ?: return
        for (a in db.acks().forContact(code)) {
            val t = if (a.ackType == AckType.READ) Packet.ACK_READ else Packet.ACK_DELIVERED
            sendEnc(ep, t, UUID.fromString(a.targetMessageId), code, ByteArray(0))
            db.acks().delete(a.ackId)
        }
    }

    suspend fun sendStreak(code: String) {
        val ep = epByCode[code] ?: return
        val c = db.contacts().get(code) ?: return
        val b = ByteBuffer.allocate(12).putInt(c.streakCount).putLong(c.lastStreakDayIndex).array()
        sendEnc(ep, Packet.STREAK_SYNC, UUID.randomUUID(), code, b)
    }
}
