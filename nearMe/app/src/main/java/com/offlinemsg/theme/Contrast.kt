package com.offlinemsg.theme

object Contrast {
    fun luminance(argb: Int): Double {
        val r = ((argb shr 16) and 255) / 255.0
        val g = ((argb shr 8) and 255) / 255.0
        val b = (argb and 255) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    const val WHITE = 0xFFFFFFFF.toInt()
    const val CHARCOAL = 0xFF0F172A.toInt()

    /** White on dark bubbles (L < 0.45), charcoal on light ones. */
    fun autoText(bubbleArgb: Int): Int = if (luminance(bubbleArgb) < 0.45) WHITE else CHARCOAL

    /** Outline colour opposite to the text colour. */
    fun inverse(textArgb: Int): Int = if (luminance(textArgb) >= 0.45) CHARCOAL else WHITE
}
