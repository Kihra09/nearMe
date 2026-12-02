package com.offlinemsg.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Needy-Streamer-Overload-style accents (approximation: pink / sky-blue / purple pastels, neon yellow) on a TikTok-dark base. */
object Nso {
    val Bg = Color(0xFF0E0B16)
    val Panel = Color(0xFF1B1626)
    val Received = Color(0xFF2B2438)
    val Pink = Color(0xFFFF6EB4)
    val HotPink = Color(0xFFFF3D9A)
    val Sky = Color(0xFF6EC9FF)
    val Purple = Color(0xFFA678FF)
    val Yellow = Color(0xFFFFE45C)
    val Soft = Color(0xFFB9B0CC)
    val SentBrush: Brush = Brush.horizontalGradient(listOf(Pink, Purple))
    val RingBrush: Brush = Brush.sweepGradient(listOf(Pink, Purple, Sky, Pink))
}

@Composable
fun Avatar(name: String, size: Dp, ring: Boolean = false) {
    val tints = listOf(Nso.Pink, Nso.Purple, Nso.Sky, Nso.HotPink)
    val tint = tints[(name.hashCode() and 0x7fffffff) % tints.size]
    val base = Modifier.size(size)
    val framed = if (ring) base.border(2.dp, Nso.RingBrush, CircleShape).padding(4.dp) else base
    Box(framed.clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
        Text(
            name.take(1).uppercase().ifEmpty { "?" },
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.4f).sp,
        )
    }
}
