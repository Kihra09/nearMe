package com.offlinemsg.protocol

import java.nio.ByteBuffer
import java.util.UUID

/** [1 type][16 uuid][12 target tag][N payload] */
class Packet(val type: Int, val id: UUID, val target: ByteArray, val payload: ByteArray) {
    fun encode(): ByteArray {
        val b = ByteBuffer.allocate(HEADER + payload.size)
        b.put(type.toByte()); b.putLong(id.mostSignificantBits); b.putLong(id.leastSignificantBits)
        b.put(target.copyOf(12)); b.put(payload)
        return b.array()
    }

    /** First 29 bytes (type, uuid, target) - bound into AES-GCM as associated data. */
    fun header(): ByteArray = encode().copyOf(HEADER)

    companion object {
        const val HELLO = 1
        const val CHAT = 2
        const val ACK_DELIVERED = 3
        const val ACK_READ = 4
        const val STREAK_SYNC = 5
        const val TYPING = 6
        const val REACTION = 7
        const val UNSEND = 8
        const val EDIT = 9
        const val HEADER = 29

        fun decode(bytes: ByteArray): Packet? {
            if (bytes.size < HEADER) return null
            val b = ByteBuffer.wrap(bytes)
            val type = b.get().toInt()
            val msb = b.long; val lsb = b.long
            val t = ByteArray(12); b.get(t)
            val p = ByteArray(b.remaining()); b.get(p)
            return Packet(type, UUID(msb, lsb), t, p)
        }

        fun uuidBytes(id: UUID): ByteArray =
            ByteBuffer.allocate(16).putLong(id.mostSignificantBits).putLong(id.leastSignificantBits).array()
    }
}
