package com.offlinemsg.streak

import android.content.Context
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.ContactEntity
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max

/** Pure streak rules. A = me, B = them. Times are trusted wall ms (receiver's own clock for incoming). */
object StreakMath {
    const val DAY = 86_400_000L
    const val GRACE = 12 * 3_600_000L

    fun dayOf(t: Long, tz: Long) = Math.floorDiv(t + tz, DAY)
    fun tzOffset(t: Long) = TimeZone.getDefault().getOffset(t).toLong()

    fun apply(c: ContactEntity, tz: Long): ContactEntity {
        val a = c.lastUserASentTime; val b = c.lastUserBSentTime
        if (a == 0L || b == 0L) return c
        // both messaged the same local day, or within the 12h grace buffer (late-night / offline meetups)
        if (!(dayOf(a, tz) == dayOf(b, tz) || abs(a - b) <= GRACE)) return c
        val done = dayOf(max(a, b), tz)
        if (done <= c.lastStreakDayIndex) return c
        val next = if (c.lastStreakDayIndex != 0L && done - c.lastStreakDayIndex == 1L) c.streakCount + 1 else 1
        return c.copy(streakCount = next, lastStreakDayIndex = done)
    }

    fun alive(c: ContactEntity, today: Long) = c.streakCount > 0 && today - c.lastStreakDayIndex <= 1
}

object StreakEngine {
    /** Returns true if streak numbers changed (caller should send STREAK_SYNC). */
    suspend fun onMessage(ctx: Context, db: AppDb, code: String, outgoing: Boolean): Boolean {
        val r = ClockGuard.check(ctx)
        val c = db.contacts().get(code) ?: return false
        var n = if (outgoing) c.copy(lastUserASentTime = r.trustedWall) else c.copy(lastUserBSentTime = r.trustedWall)
        if (!r.frozen) n = StreakMath.apply(n, StreakMath.tzOffset(r.trustedWall))
        if (n != c) db.contacts().upsert(n)
        return n.streakCount != c.streakCount || n.lastStreakDayIndex != c.lastStreakDayIndex
    }

    /** Adopt the peer's streak if it is further along (and not from the future). */
    suspend fun merge(ctx: Context, db: AppDb, code: String, count: Int, day: Long) {
        val r = ClockGuard.check(ctx)
        if (r.frozen || count < 0) return
        val c = db.contacts().get(code) ?: return
        val today = StreakMath.dayOf(r.trustedWall, StreakMath.tzOffset(r.trustedWall))
        if (day > today + 1) return
        val n = when {
            day > c.lastStreakDayIndex -> c.copy(streakCount = count, lastStreakDayIndex = day)
            day == c.lastStreakDayIndex && count > c.streakCount -> c.copy(streakCount = count)
            else -> return
        }
        db.contacts().upsert(n)
    }
}
