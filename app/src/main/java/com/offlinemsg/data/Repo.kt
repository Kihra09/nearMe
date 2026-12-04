package com.offlinemsg.data

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.streak.StreakEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

object Repo {
    /** Built-in demo friend: lets you test the whole chat UI on one phone, no radio needed. */
    const val BOT_CODE = "DEMOBOT000000000"
    private val botScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    suspend fun ensureBot(ctx: Context) {
        val dao = AppDb.get(ctx).contacts()
        if (dao.get(BOT_CODE) == null) dao.upsert(ContactEntity(BOT_CODE, "", "Demo Friend"))
    }

    private fun pickReply(t: String): String {
        val s = t.lowercase()
        return when {
            Regex("\\b(hi|hello|hey|yo)\\b").containsMatchIn(s) -> "hii!! welcome to nearMe \u2728"
            "?" in s -> listOf("hmm good question...", "ask me again tomorrow~", "idk but i like it!").random()
            "love" in s || "\u2764" in s -> "aww \uD83D\uDC97 same!!"
            else -> listOf("omg same", "tell me more~", "wait really?!", "ok ok ok", "tehe \u2728", "did you drink water today?").random()
        }
    }

    private fun botReply(db: AppDb, userMsgId: String, text: String) {
        botScope.launch {
            delay(400); db.messages().setState(userMsgId, State.DELIVERED)
            delay(700); db.messages().setState(userMsgId, State.READ)
            if (kotlin.random.Random.nextInt(100) < 35) db.messages().setTheir(userMsgId, "\u2764\uFE0F")
            Bus.typing.update { it + BOT_CODE }
            delay(1300)
            Bus.typing.update { it - BOT_CODE }
            db.messages().insert(MessageEntity(UUID.randomUUID().toString(), BOT_CODE, false, pickReply(text),
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.DELIVERED))
            if (Bus.openChat.value == BOT_CODE && Bus.foreground.value) markRead(db, BOT_CODE)
        }
    }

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
        if (code == BOT_CODE) {
            val id = UUID.randomUUID().toString()
            db.messages().insert(MessageEntity(id, code, true, text,
                System.currentTimeMillis(), SystemClock.elapsedRealtime(), State.QUEUED))
            botReply(db, id, text)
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
            if (code != BOT_CODE) enqueueAck(db, code, it.messageId, AckType.READ)
        }
        Bus.engine?.flushAcks(code)
    }
}
