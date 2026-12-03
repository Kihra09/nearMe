package com.offlinemsg.data

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("msgr_prefs", Context.MODE_PRIVATE)
    fun nick(c: Context): String = sp(c).getString("nick", null) ?: c.getString(com.offlinemsg.R.string.app_name)
    fun setNick(c: Context, v: String) = sp(c).edit().putString("nick", v).apply()
}
