package com.offlinemsg.theme

import org.json.JSONObject

data class ThemeSettings(
    val wallpaperMode: Int = 0,                         // 0 solid, 1 gradient, 2 image
    val wallpaperColor: Int = 0xFF101826.toInt(),
    val gradientStart: Int = 0xFF1E3A8A.toInt(),
    val gradientEnd: Int = 0xFF7C3AED.toInt(),
    val wallpaperRev: Int = 0,                          // bumps when a new image is saved
    val blur: Int = 8,                                  // 0..25 dp
    val dim: Int = 20,                                  // 0..60 %
    val outgoingColor: Int = 0xFF2563EB.toInt(),
    val incomingColor: Int = 0xFF374151.toInt(),
    val bubbleOpacity: Int = 90,                        // 65..100
    val cornerRadius: Int = 16,                         // 4..24 dp
    val bubbleStyle: Int = 0,                           // 0 solid, 1 glass, 2 bordered
    val textMode: Int = 0,                              // 0 auto, 1 white, 2 dark
    val outline: Boolean = true,
    val strokeWidth: Float = 2f,                        // 1.5..3.5 dp
) {
    fun toJson(): String = JSONObject().apply {
        put("wallpaperMode", wallpaperMode); put("wallpaperColor", wallpaperColor)
        put("gradientStart", gradientStart); put("gradientEnd", gradientEnd)
        put("wallpaperRev", wallpaperRev); put("blur", blur); put("dim", dim)
        put("outgoingColor", outgoingColor); put("incomingColor", incomingColor)
        put("bubbleOpacity", bubbleOpacity); put("cornerRadius", cornerRadius)
        put("bubbleStyle", bubbleStyle); put("textMode", textMode)
        put("outline", outline); put("strokeWidth", strokeWidth.toDouble())
    }.toString()

    companion object {
        fun fromJson(s: String): ThemeSettings? = runCatching {
            val o = JSONObject(s); val d = ThemeSettings()
            ThemeSettings(
                wallpaperMode = o.optInt("wallpaperMode", d.wallpaperMode).coerceIn(0, 2),
                wallpaperColor = o.optInt("wallpaperColor", d.wallpaperColor),
                gradientStart = o.optInt("gradientStart", d.gradientStart),
                gradientEnd = o.optInt("gradientEnd", d.gradientEnd),
                wallpaperRev = o.optInt("wallpaperRev", d.wallpaperRev),
                blur = o.optInt("blur", d.blur).coerceIn(0, 25),
                dim = o.optInt("dim", d.dim).coerceIn(0, 60),
                outgoingColor = o.optInt("outgoingColor", d.outgoingColor),
                incomingColor = o.optInt("incomingColor", d.incomingColor),
                bubbleOpacity = o.optInt("bubbleOpacity", d.bubbleOpacity).coerceIn(65, 100),
                cornerRadius = o.optInt("cornerRadius", d.cornerRadius).coerceIn(4, 24),
                bubbleStyle = o.optInt("bubbleStyle", d.bubbleStyle).coerceIn(0, 2),
                textMode = o.optInt("textMode", d.textMode).coerceIn(0, 2),
                outline = o.optBoolean("outline", d.outline),
                strokeWidth = o.optDouble("strokeWidth", d.strokeWidth.toDouble()).toFloat().coerceIn(1.5f, 3.5f),
            )
        }.getOrNull()
    }
}
