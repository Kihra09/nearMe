package com.offlinemsg.data

import android.content.Context
import com.offlinemsg.Bus
import java.util.concurrent.ConcurrentHashMap

/** Settings that live only on this phone, per friend: pin, nickname, block, mute, unsent drafts. */
object Local {
    val drafts = ConcurrentHashMap<String, String>()
    private fun sp(c: Context) = c.getSharedPreferences("radio", Context.MODE_PRIVATE)

    fun pinned(c: Context, code: String) = sp(c).getBoolean("pin_$code", false)
    fun setPinned(c: Context, code: String, v: Boolean) { sp(c).edit().putBoolean("pin_$code", v).apply(); Bus.bump() }

    fun nick(c: Context, code: String, fallback: String): String =
        sp(c).getString("nick_$code", null)?.takeIf { it.isNotBlank() } ?: fallback
    fun setNick(c: Context, code: String, v: String) { sp(c).edit().putString("nick_$code", v.trim()).apply(); Bus.bump() }

    fun blocked(c: Context, code: String) = sp(c).getBoolean("block_$code", false)
    fun setBlocked(c: Context, code: String, v: Boolean) { sp(c).edit().putBoolean("block_$code", v).apply(); Bus.bump() }

    fun muted(c: Context, code: String) =
        sp(c).getBoolean("mute_$code", false) || sp(c).getLong("muteuntil_$code", 0L) > System.currentTimeMillis()

    /** ms > 0: mute for that long, ms < 0: mute until unmuted, ms == 0: unmute. */
    fun muteFor(c: Context, code: String, ms: Long) {
        sp(c).edit().putLong("muteuntil_$code", if (ms > 0) System.currentTimeMillis() + ms else 0L)
            .putBoolean("mute_$code", ms < 0).apply()
        Bus.bump()
    }

    fun archived(c: Context, code: String) = sp(c).getBoolean("arch_$code", false)
    fun setArchived(c: Context, code: String, v: Boolean) { sp(c).edit().putBoolean("arch_$code", v).apply(); Bus.bump() }
    fun setMuted(c: Context, code: String, v: Boolean) { sp(c).edit().putBoolean("mute_$code", v).apply(); Bus.bump() }
}
