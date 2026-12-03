package com.offlinemsg.crypto

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** QR payload: msgr1|<pubkey b64url>|<nickname> */
object Pairing {
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    fun payload(pub: ByteArray, nick: String) = "msgr1|${Base64.encodeToString(pub, FLAGS)}|$nick"

    fun parse(s: String): Pair<ByteArray, String>? = runCatching {
        val p = s.split("|", limit = 3)
        if (p.size != 3 || p[0] != "msgr1") return null
        val pub = Base64.decode(p[1], FLAGS)
        if (pub.size != 32) return null
        pub to p[2].ifBlank { "Friend" }
    }.getOrNull()

    fun qr(text: String, px: Int = 600): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        for (x in 0 until px) for (y in 0 until px) bmp.setPixel(x, y, if (m[x, y]) Color.BLACK else Color.WHITE)
        return bmp
    }
}
