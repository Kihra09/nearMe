package com.offlinemsg.core

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.offlinemsg.BuildConfig
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.crypto.Verify
import com.offlinemsg.data.ContactEntity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Store-and-forward over a FREE Firebase Realtime Database (plain REST, no SDK, no login).
 *  /keys/<tag>  : my long-term X25519 key, signed by my identity key (friends verify it)
 *  /mail/<tag>  : encrypted messages waiting for me; I download, decrypt, delete
 * Each message = ephemeral X25519 + AES-GCM, signed by the sender. The database only holds scrambled bytes.
 * Plaintext = [type][16-byte message id][text]   type 1 = chat, 2 = delivered ack
 */
class Mailbox(ctx: Context, private val baseUrl: String) {
    private val id = Identity.get(ctx.applicationContext)
    private val sp = ctx.applicationContext.getSharedPreferences("mail", Context.MODE_PRIVATE)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
    private val myHex = hex(FriendCode.tag(id.body))

    /** Plain-words reason for the last failed upload (shown in the chat). */
    @Volatile var lastFail: String = ""
    /** friend code -> app build the friend published (0 = old build without a version). */
    val friendBuilds = ConcurrentHashMap<String, Int>()

    private val staticPriv: ByteArray = run {
        val s = sp.getString("priv", null)
        if (s != null) unb64(s)
        else X25519.generatePrivateKey().also { sp.edit().putString("priv", b64(it)).apply() }
    }
    private val staticPub = X25519.publicFromPrivate(staticPriv)

    private fun http(method: String, path: String, body: String? = null): Pair<Int, String> {
        val c = URL("$baseUrl$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 8000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun keyJson(): String {
        val sig = id.sign("nearme-prekey".toByteArray() + staticPub)
        return JSONObject().put("pub", b64(staticPub)).put("sig", b64(sig)).put("v", BuildConfig.VERSION_CODE).toString()
    }

    fun publishKey(): Boolean = http("PUT", "/keys/$myHex.json", keyJson()).first in 200..299

    fun test(): String = try {
        val (st, body) = http("PUT", "/keys/$myHex.json", keyJson())
        if (st in 200..299) "mailbox OK ($baseUrl)" else "mailbox HTTP $st: ${body.take(80)} - check the URL and the rules"
    } catch (e: Exception) {
        "mailbox error: ${e.javaClass.simpleName} ${e.message}"
    }

    private fun salt(a: ByteArray, b: ByteArray) = a + b
    private fun derive(shared: ByteArray, salt: ByteArray) =
        AesGcmJce(Hkdf.computeHkdf("HMACSHA256", shared, salt, "nearMe-mail-v1".toByteArray(), 32))

    /** Friend's mailbox key, accepted only if it is signed by the friend's identity key. */
    private fun friendKey(friendCode: String, friendEd: ByteArray): ByteArray? {
        val (st, body) = http("GET", "/keys/${hex(FriendCode.tag(friendCode))}.json")
        if (st !in 200..299) {
            lastFail = "mailbox database refused us (HTTP $st) - check the Firebase rules and URL"
            return null
        }
        if (body.isBlank() || body == "null") {
            lastFail = "friend has not set up their mailbox - they need the newest nearMe build opened once"
            return null
        }
        val o = JSONObject(body)
        val pub = unb64(o.getString("pub"))
        val sig = unb64(o.getString("sig"))
        friendBuilds[friendCode] = o.optInt("v", 0)
        if (!Verify.ok(friendEd, "nearme-prekey".toByteArray() + pub, sig)) {
            lastFail = "friend's mailbox key did not verify (wrong friend code?)"
            return null
        }
        return pub
    }

    /** Uploads one encrypted message for an offline friend. false = could not (friend never published a key, or no internet). */
    fun send(friendCode: String, friendEd: ByteArray, plain: ByteArray): Boolean {
        val friendPub = friendKey(friendCode, friendEd) ?: return false
        val ephPriv = X25519.generatePrivateKey()
        val ephPub = X25519.publicFromPrivate(ephPriv)
        val key = derive(X25519.computeSharedSecret(ephPriv, friendPub), salt(ephPub, friendPub))
        val ct = key.encrypt(plain, myHex.toByteArray())
        val sig = id.sign(ephPub + ct)
        val j = JSONObject().put("from", myHex).put("eph", b64(ephPub)).put("ct", b64(ct))
            .put("sig", b64(sig)).put("t", System.currentTimeMillis())
        val st = http("POST", "/mail/${hex(FriendCode.tag(friendCode))}.json", j.toString()).first
        if (st !in 200..299) { lastFail = "upload failed (HTTP $st) - check the Firebase rules"; return false }
        return true
    }

    /** Downloads my mailbox, hands each valid message to [onMessage], deletes everything it read. */
    suspend fun poll(contacts: List<ContactEntity>, onMessage: suspend (String, ByteArray) -> Unit) {
        val (st, body) = http("GET", "/mail/$myHex.json")
        if (st !in 200..299) throw IllegalStateException("HTTP $st ${body.take(60)}")
        if (body.isBlank() || body == "null") return
        val root = JSONObject(body)
        for (k in root.keys()) {
            val o = root.optJSONObject(k)
            if (o != null) {
                val from = o.optString("from")
                val c = contacts.firstOrNull { it.publicKeyBase64.isNotEmpty() && hex(FriendCode.tag(it.friendCode)) == from }
                if (c != null) {
                    try {
                        val eph = unb64(o.getString("eph"))
                        val ct = unb64(o.getString("ct"))
                        val sig = unb64(o.getString("sig"))
                        if (Verify.ok(unb64(c.publicKeyBase64), eph + ct, sig)) {
                            val key = derive(X25519.computeSharedSecret(staticPriv, eph), salt(eph, staticPub))
                            val plain = runCatching { key.decrypt(ct, from.toByteArray()) }.getOrNull()
                            if (plain != null) onMessage(c.friendCode, plain)
                        }
                    } catch (e: Exception) { }
                }
            }
            http("DELETE", "/mail/$myHex/$k.json")
        }
    }

    companion object {
        const val DEFAULT_URL = "https://nearme-ef2e0-default-rtdb.firebaseio.com"
    }
}
