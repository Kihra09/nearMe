package com.offlinemsg.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Base64
import androidx.core.app.NotificationCompat
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.offlinemsg.Bus
import com.offlinemsg.MainActivity
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.crypto.Verify
import com.offlinemsg.data.*
import com.offlinemsg.protocol.Packet
import com.offlinemsg.streak.StreakEngine
import com.offlinemsg.transport.LoopbackTransport
import com.offlinemsg.transport.Transport
import com.offlinemsg.transport.TransportEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/**
 * Glue: transport events <-> packets <-> Room. Idempotent by message UUID; states only move forward.
 * E2E: per-connection ephemeral X25519 (signed by the Ed25519 identity in HELLO) -> HKDF -> AES-GCM,
 * packet header bound as associated data. Verified-but-unknown peers become friend requests.
 */
class Engine(ctx: Context, private val scope: CoroutineScope, private val transport: Transport) {
    private class Pending(val ep: String, val packet: Packet, val pub: ByteArray, val nick: String)

    private val appCtx = ctx.applicationContext
    private val id = Identity.get(appCtx)
    private val db = AppDb.get(appCtx)
    private val myTag = FriendCode.tag(id.body)
    private val codeByEp = ConcurrentHashMap<String, String>()
    private val epByCode = ConcurrentHashMap<String, String>()
    private val ephPriv = ConcurrentHashMap<String, ByteArray>()
    private val sessions = ConcurrentHashMap<String, AesGcmJce>()
    private val pending = ConcurrentHashMap<String, Pending>()
    private val myPriv = ConcurrentHashMap<String, ByteArray>()   // kept so hello can be re-sent
    private val peerEph = ConcurrentHashMap<String, ByteArray>()  // peer ephemeral key we already used

    private suspend fun guard(block: suspend () -> Unit) {
        try { block() } catch (c: CancellationException) { throw c } catch (t: Throwable) {
            Bus.log("engine error: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun publishRequests() {
        Bus.requests.value = pending.mapValues { it.value.nick }
    }

    fun onEvent(e: TransportEvent) {
        try {
            when (e) {
                is TransportEvent.Connected -> {
                    val priv = X25519.generatePrivateKey()
                    ephPriv[e.id] = priv
                    myPriv[e.id] = priv
                    scope.launch {
                        delay(15_000)
                        if (sessions[e.id] == null && myPriv.containsKey(e.id))
                            Bus.log("not verified after 15s: the friend's app is not answering - make sure nearMe is running on both phones, same build")
                    }
                    transport.send(e.id, hello(priv))
                    Bus.log("handshake: hello sent")
                    scope.launch {   // lost/early hello? retry a few times until a session exists
                        repeat(5) {
                            delay(2000)
                            if (sessions[e.id] != null || !myPriv.containsKey(e.id)) return@launch
                            transport.send(e.id, hello(priv))
                        }
                    }
                }
                is TransportEvent.Disconnected -> {
                    ephPriv.remove(e.id); sessions.remove(e.id); myPriv.remove(e.id); peerEph.remove(e.id)
                    codeByEp.remove(e.id)?.let { code ->
                        epByCode.remove(code, e.id)
                        codeByEp.entries.firstOrNull { it.value == code }?.let { epByCode[code] = it.key }
                        if (!codeByEp.containsValue(code)) Bus.online.update { s -> s - code }
                    }
                    if (pending.entries.removeIf { it.value.ep == e.id }) publishRequests()
                }
                is TransportEvent.Received -> scope.launch { guard { handle(e.id, e.bytes) } }
                is TransportEvent.Sent -> scope.launch { guard { db.messages().setState(e.tag, State.SENT) } }
                else -> {}
            }
        } catch (t: Throwable) {
            Bus.log("engine error: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun helloMsg(nonce: UUID, eph: ByteArray) =
        Packet.uuidBytes(nonce) + eph + "nearme-hello".toByteArray()

    /** HELLO payload: [32 identity pub][32 ephemeral pub][64 sig over nonce+eph][nick] */
    private fun hello(priv: ByteArray, reply: Boolean = false): ByteArray {
        val nonce = UUID.randomUUID()
        val eph = X25519.publicFromPrivate(priv)
        val sig = id.sign(helloMsg(nonce, eph))
        val nick = Prefs.nick(appCtx).toByteArray()
        return Packet(Packet.HELLO, nonce, ByteArray(12).also { if (reply) it[0] = 1 }, id.publicKey + eph + sig + nick).encode()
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
        if (p.type == Packet.HELLO) { Bus.log("handshake: hello received"); return onHello(ep, p) }
        val code = codeByEp[ep] ?: return                 // only verified, paired peers
        if (!p.target.contentEquals(myTag)) return        // not for me
        val s = sessions[ep] ?: return
        val plain = runCatching { s.decrypt(p.payload, p.header()) }.getOrNull() ?: return  // tampered/garbage
        val mid = p.id.toString()
        when (p.type) {
            Packet.CHAT -> {
                if (appCtx.getSharedPreferences("radio", Context.MODE_PRIVATE).getBoolean("block_$code", false)) return
                val text = String(plain)
                val fresh = db.messages().insert(MessageEntity(mid, code, false, text,
                    System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.DELIVERED)) != -1L
                Bus.typing.update { it - code }
                Repo.enqueueAck(db, code, mid, AckType.DELIVERED)
                flushAcks(code)
                if (fresh && StreakEngine.onMessage(appCtx, db, code, false)) sendStreak(code)
                val viewing = Bus.openChat.value == code && Bus.foreground.value
                if (viewing) Repo.markRead(db, code) else if (fresh) notifyMsg(code, text)
            }
            Packet.ACK_DELIVERED -> db.messages().setState(mid, State.DELIVERED)
            Packet.ACK_READ -> db.messages().setState(mid, State.READ)
            Packet.UNSEND -> if (plain.size >= 16) db.messages().deleteIncoming(uuidAt(plain), code)
            Packet.EDIT -> if (plain.size >= 16) db.messages().setBodyIncoming(uuidAt(plain), code, String(plain, 16, plain.size - 16))
            Packet.REACTION -> if (plain.size >= 16) {
                val bb = ByteBuffer.wrap(plain)
                val msb = bb.long; val lsb = bb.long
                val emoji = String(plain, 16, plain.size - 16)
                db.messages().setTheir(UUID(msb, lsb).toString(), emoji.ifEmpty { null })
            }
            Packet.TYPING -> {
                Bus.typing.update { it + code }
                scope.launch { delay(3500); Bus.typing.update { it - code } }
            }
            Packet.STREAK_SYNC -> if (plain.size >= 12) {
                val b = ByteBuffer.wrap(plain)
                val count = b.int; val day = b.long
                StreakEngine.merge(appCtx, db, code, count, day)
            }
        }
    }

    private suspend fun onHello(ep: String, p: Packet) {
        if (p.payload.size < 128) { Bus.log("short hello (${p.payload.size} bytes)"); return }
        val pub = p.payload.copyOfRange(0, 32)
        val eph = p.payload.copyOfRange(32, 64)
        val sig = p.payload.copyOfRange(64, 128)
        if (!Verify.ok(pub, helloMsg(p.id, eph), sig)) { Bus.log("bad hello signature (${Verify.lastError})"); return }
        val code = FriendCode.body(pub)
        val c = db.contacts().get(code)
        if (c == null) {
            val nick = String(p.payload, 128, p.payload.size - 128).ifBlank { "Someone" }
            pending[code] = Pending(ep, p, pub, nick)
            val auto = ep == LoopbackTransport.PEER_ID || appCtx.getSharedPreferences("radio", Context.MODE_PRIVATE).getBoolean("autoAccept", false)
            if (auto) { acceptRequest(code); return }
            publishRequests()
            Bus.log("friend request from $nick (${FriendCode.format(code)}) - open Pairing tab")
            return
        }
        if (c.publicKeyBase64 != Base64.encodeToString(pub, Base64.NO_WRAP)) {
            Bus.log("KEY MISMATCH for ${c.nickname} - ignored"); return
        }
        val known = peerEph[ep]
        if (known != null && known.contentEquals(eph)) {
            // duplicate hello: the peer probably missed ours - answer once (replies are flagged so no ping-pong)
            if (p.target[0].toInt() == 0) myPriv[ep]?.let { transport.send(ep, hello(it, reply = true)) }
            return
        }
        val priv = ephPriv.remove(ep) ?: run { Bus.log("hello without local handshake state"); return }
        peerEph[ep] = eph
        sessions[ep] = sessionFor(priv, eph)
        codeByEp[ep] = code; epByCode[code] = ep
        Bus.online.update { it + code }
        Bus.log("verified ${c.nickname} (encrypted)")
        flush(code, State.SENT)   // resend not-yet-delivered too; receiver dedupes by UUID
        flushAcks(code)
        sendStreak(code)
        db.messages().reactedByMe(code).forEach { m -> m.myReaction?.let { sendReaction(code, m.messageId, it) } }
    }

    /** User (or auto-accept) approves a verified stranger: save contact, then finish the stored handshake. */
    suspend fun acceptRequest(code: String) {
        val r = pending.remove(code) ?: return
        db.contacts().upsert(ContactEntity(code, Base64.encodeToString(r.pub, Base64.NO_WRAP), r.nick))
        publishRequests()
        onHello(r.ep, r.packet)
    }

    fun ignoreRequest(code: String) {
        pending.remove(code); publishRequests()
    }

    private suspend fun notifyMsg(code: String, text: String) {
        val sp = appCtx.getSharedPreferences("radio", Context.MODE_PRIVATE)
        if (sp.getBoolean("dnd", false)) {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            if (h >= 22 || h < 7) return
        }
        if (sp.getBoolean("vibrate", true)) {
            runCatching {
                val v = appCtx.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
                v.vibrate(android.os.VibrationEffect.createOneShot(45, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        if (!sp.getBoolean("notify", true) || Local.muted(appCtx, code)) return
        val nick = db.contacts().get(code)?.nickname ?: "Friend"
        val nm = appCtx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("msgs", "Messages", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(appCtx, 0, Intent(appCtx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(appCtx, "msgs")
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setGroup("nearme-$code")
            .setContentTitle(nick).setContentText(if (sp.getBoolean("hide_preview", false)) "New message" else if (text.startsWith("img:")) "Photo" else if (text.startsWith("sticker:")) "Sticker" else text.substringAfter('\u0001')).setContentIntent(pi).setAutoCancel(true).build()
        nm.notify(code.hashCode(), n)
    }

    suspend fun flush(code: String, maxState: Int = State.QUEUED) {
        val ep = epByCode[code]
        if (ep == null) { mailboxFlush(code); return }   // friend not reachable now: leave it in the mailbox
        for (m in db.messages().pendingOut(code, maxState)) {
            // SENT is set by TransportEvent.Sent (Nearby SUCCESS callback), not here
            sendEnc(ep, Packet.CHAT, UUID.fromString(m.messageId), code, m.bodyText.toByteArray(), tag = m.messageId)
        }
    }

    /** Friend offline: upload waiting messages (encrypted) to the mailbox. They show as Sent, then Delivered when the friend fetches them. */
    private suspend fun mailboxFlush(code: String) {
        if (code == Repo.BOT_CODE) return
        val mb = Bus.mailbox
        if (mb == null) {
            Bus.mailNote.update { it + (code to "mailbox is off in Settings and your friend is not connected") }
            return
        }
        val c = db.contacts().get(code) ?: return
        if (c.publicKeyBase64.isEmpty()) return
        val edPub = Base64.decode(c.publicKeyBase64, Base64.NO_WRAP)
        for (m in db.messages().pendingOut(code, State.QUEUED)) {
            val plain = byteArrayOf(1) + Packet.uuidBytes(UUID.fromString(m.messageId)) + m.bodyText.toByteArray()
            val ok = withContext(Dispatchers.IO) {
                try { mb.send(code, edPub, plain) } catch (e: Exception) {
                    mb.lastFail = "no internet, or the mailbox is unreachable (${e.javaClass.simpleName})"; false
                }
            }
            if (ok) {
                db.messages().setState(m.messageId, State.SENT)
                Bus.mailNote.update { it - code }
            } else {
                Bus.mailNote.update { it + (code to mb.lastFail) }
                break
            }
        }
    }

    /** A message that was waiting in my mailbox. */
    suspend fun onMail(code: String, plain: ByteArray) {
        if (plain.size < 17) return
        val bb = ByteBuffer.wrap(plain)
        val type = bb.get().toInt()
        val msb = bb.long; val lsb = bb.long
        val mid = UUID(msb, lsb).toString()
        when (type) {
            1 -> {
                if (appCtx.getSharedPreferences("radio", Context.MODE_PRIVATE).getBoolean("block_$code", false)) return
                val text = String(plain, 17, plain.size - 17)
                val fresh = db.messages().insert(MessageEntity(mid, code, false, text,
                    System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.DELIVERED)) != -1L
                if (!fresh) return
                StreakEngine.onMessage(appCtx, db, code, false)
                val c = db.contacts().get(code)
                val mb = Bus.mailbox
                if (c != null && mb != null && c.publicKeyBase64.isNotEmpty()) {
                    val edPub = Base64.decode(c.publicKeyBase64, Base64.NO_WRAP)
                    withContext(Dispatchers.IO) {
                        runCatching { mb.send(code, edPub, byteArrayOf(2) + Packet.uuidBytes(UUID(msb, lsb))) }
                    }
                }
                val viewing = Bus.openChat.value == code && Bus.foreground.value
                if (viewing) Repo.markRead(db, code) else notifyMsg(code, text)
            }
            2 -> db.messages().setState(mid, State.DELIVERED)
            3 -> db.messages().deleteIncoming(mid, code)
            4 -> db.messages().setBodyIncoming(mid, code, String(plain, 17, plain.size - 17))
        }
    }

    private fun uuidAt(b: ByteArray): String {
        val bb = ByteBuffer.wrap(b)
        return UUID(bb.long, bb.long).toString()
    }

    /** Unsend (3) or edit (4) of one of my messages: live if the friend is connected, otherwise through the mailbox. */
    suspend fun sendControl(code: String, type: Int, messageId: String, text: String = "") {
        val idBytes = Packet.uuidBytes(UUID.fromString(messageId))
        val ep = epByCode[code]
        if (ep != null) {
            sendEnc(ep, if (type == 3) Packet.UNSEND else Packet.EDIT, UUID.randomUUID(), code, idBytes + text.toByteArray())
            return
        }
        val mb = Bus.mailbox ?: return
        val c = db.contacts().get(code) ?: return
        if (c.publicKeyBase64.isEmpty()) return
        val edPub = Base64.decode(c.publicKeyBase64, Base64.NO_WRAP)
        withContext(Dispatchers.IO) {
            runCatching { mb.send(code, edPub, byteArrayOf(type.toByte()) + idBytes + text.toByteArray()) }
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

    /** React to a message (empty emoji = remove). Synced to the friend; re-sent on reconnect. */
    fun sendReaction(code: String, messageId: String, emoji: String) {
        val ep = epByCode[code] ?: return
        val body = Packet.uuidBytes(UUID.fromString(messageId)) + emoji.toByteArray()
        sendEnc(ep, Packet.REACTION, UUID.randomUUID(), code, body)
    }

    private var lastTyping = 0L

    /** Tell the friend we are typing (throttled). */
    fun sendTyping(code: String) {
        val ep = epByCode[code] ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTyping < 2000) return
        lastTyping = now
        sendEnc(ep, Packet.TYPING, UUID.randomUUID(), code, ByteArray(0))
    }

    suspend fun sendStreak(code: String) {
        val ep = epByCode[code] ?: return
        val c = db.contacts().get(code) ?: return
        val b = ByteBuffer.allocate(12).putInt(c.streakCount).putLong(c.lastStreakDayIndex).array()
        sendEnc(ep, Packet.STREAK_SYNC, UUID.randomUUID(), code, b)
    }
}
