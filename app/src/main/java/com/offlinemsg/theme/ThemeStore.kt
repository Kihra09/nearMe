package com.offlinemsg.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

object ThemeStore {
    val state = MutableStateFlow(ThemeSettings())

    private fun sp(c: Context) = c.getSharedPreferences("theme", Context.MODE_PRIVATE)

    fun init(c: Context) {
        sp(c).getString("current", null)?.let { ThemeSettings.fromJson(it) }?.let { state.value = it }
    }

    fun update(c: Context, f: (ThemeSettings) -> ThemeSettings) {
        val n = f(state.value)
        state.value = n
        sp(c).edit().putString("current", n.toJson()).apply()
    }

    fun presets(c: Context): Map<String, String> {
        val o = JSONObject(sp(c).getString("presets", "{}") ?: "{}")
        return o.keys().asSequence().associateWith { k -> o.getString(k) }
    }

    fun savePreset(c: Context, name: String, t: ThemeSettings) {
        val o = JSONObject(sp(c).getString("presets", "{}") ?: "{}")
        o.put(name, t.toJson())
        sp(c).edit().putString("presets", o.toString()).apply()
    }

    fun deletePreset(c: Context, name: String) {
        val o = JSONObject(sp(c).getString("presets", "{}") ?: "{}")
        o.remove(name)
        sp(c).edit().putString("presets", o.toString()).apply()
    }
}
