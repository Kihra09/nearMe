package com.offlinemsg.data

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.streak.StreakEngine
import java.util.UUID

object Repo {
    /** Pinned "Saved messages" contact (chat with yourself, no radio needed). */
    suspend fun ensureSelf(ctx: Context) {
        val id = Identity.get(ctx.applicationContext)
        val dao = AppDb.get(ctx).contacts()
        if (dao.get(id.body) == null)
            dao.upsert(ContactEntity(id.body, Base64.encodeToString(id.publicKey, Base64.NO_WRAP), "Saved messages"))
    }

    suspend fun send(ctx: Context, code: String, text: String) {
        val db = AppDb.get(ctx)
        // Notes to self ("Saved messages"): no radio, no receipts, instantly read.
        if (Identity.get(ctx.applicationContext).body == code) {
            db.messages().insert(
                MessageEntity(UUID.randomUUID().toString(), code, true, text,
                    System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.READ))
            return
        }
        db.messages().insert(
            MessageEntity(UUID.randomUUID().toString(), code, true, text,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.QUEUED))
        val changed = StreakEngine.onMessage(ctx.applicationContext, db, code, true)
        Bus.engine?.flush(code)
        if (changed) Bus.engine?.sendStreak(code)
    }

    suspend fun enqueueAck(db: AppDb, code: String, msgId: String, type: Int) =
        db.acks().insert(PendingAckEntity(UUID.randomUUID().toString(), code, msgId, type, System.currentTimeMillis()))

    /** Mark incoming messages read and queue ACK_READ (flushed now if peer in range, else on reconnect). */
    suspend fun markRead(db: AppDb, code: String) {
        val unread = db.messages().unreadIncoming(code)
        if (unread.isEmpty()) return
        unread.forEach {
            db.messages().setState(it.messageId, State.READ)
            enqueueAck(db, code, it.messageId, AckType.READ)
        }
        Bus.engine?.flushAcks(code)
    }
}
