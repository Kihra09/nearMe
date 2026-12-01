package com.offlinemsg.streak

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlin.math.abs

/**
 * Offline clock-tamper detection. Anchors (wall, elapsedRealtime, boot#) and compares on each check.
 * Same boot: wall must advance exactly like the monotonic clock. After a reboot only a backwards jump
 * is detectable (limitation: forward jump while powered off can't be proven offline).
 * Tamper => streak increments freeze 24h; trusted time keeps following the monotonic clock.
 */
object ClockGuard {
    data class Reading(val trustedWall: Long, val frozen: Boolean, val tampered: Boolean)

    private const val TOL = 10 * 60_000L
    private const val FREEZE = 24 * 3_600_000L

    @Synchronized
    fun check(ctx: Context): Reading {
        val sp = ctx.getSharedPreferences("clock_guard", Context.MODE_PRIVATE)
        val wall = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtime()
        val boot = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, 0)
        val aWall = sp.getLong("aWall", 0L)
        val aMono = sp.getLong("aMono", 0L)
        val aBoot = sp.getInt("aBoot", -1)

        var tampered = false
        var trusted = wall
        if (aWall != 0L) {
            if (boot == aBoot) {
                trusted = aWall + (mono - aMono)
                tampered = abs(wall - trusted) > TOL
            } else if (wall < aWall - TOL) {
                tampered = true; trusted = aWall
            }
        }

        var frzMono = sp.getLong("frzMono", 0L)
        var frzBoot = sp.getInt("frzBoot", -1)
        var frzWall = sp.getLong("frzWall", 0L)
        val ed = sp.edit()
        if (tampered) {
            frzMono = mono + FREEZE; frzBoot = boot; frzWall = trusted + FREEZE
            ed.putLong("frzMono", frzMono).putInt("frzBoot", frzBoot).putLong("frzWall", frzWall)
        } else {
            ed.putLong("aWall", wall).putLong("aMono", mono).putInt("aBoot", boot) // re-anchor
        }
        ed.apply()

        val frozen = (boot == frzBoot && mono < frzMono) || (boot != frzBoot && frzWall != 0L && wall < frzWall)
        return Reading(trusted, frozen, tampered)
    }
}
