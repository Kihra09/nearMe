package com.offlinemsg.crypto

import java.security.MessageDigest
import java.util.zip.CRC32

/** 80-bit id = SHA-256(pubkey)[0..10] -> 16 base32 chars (no 0/O/1/I) + 2-char CRC. XXXX-XXXX-XXXX-XXXX-CC */
object FriendCode {
    private const val A = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** 16-char body; this is the DB primary key. */
    fun body(pub: ByteArray): String {
        val h = MessageDigest.getInstance("SHA-256").digest(pub).copyOf(10)
        val sb = StringBuilder(); var buf = 0; var bits = 0
        for (x in h) {
            buf = (buf shl 8) or (x.toInt() and 0xFF); bits += 8
            while (bits >= 5) { sb.append(A[(buf shr (bits - 5)) and 31]); bits -= 5 }
            buf = buf and ((1 shl bits) - 1)
        }
        return sb.toString()
    }

    private fun check(body: String): String {
        val v = (CRC32().apply { update(body.toByteArray()) }.value and 1023).toInt()
        return "${A[v shr 5]}${A[v and 31]}"
    }

    fun format(body: String) = body.chunked(4).joinToString("-") + "-" + check(body)

    /** 12-byte routing tag put in packet headers. */
    fun tag(body: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).copyOf(12)

    fun forKey(pub: ByteArray) = format(body(pub))

    /** Typo check for manually typed codes (full key verification happens at handshake). */
    fun isValid(input: String): Boolean {
        val n = input.uppercase().filter { it != '-' && !it.isWhitespace() }
        return n.length == 18 && n.all { it in A } && check(n.take(16)) == n.drop(16)
    }
}
