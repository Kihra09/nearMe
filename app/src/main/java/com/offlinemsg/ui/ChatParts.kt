package com.offlinemsg.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.offlinemsg.theme.Contrast
import com.offlinemsg.theme.ThemeSettings
import java.io.File

/** Dual-pass outlined text: pass 1 round-joined stroke in the inverse colour, pass 2 fill on top. */
@Composable
fun OutlinedText(
    text: String, color: Color, outline: Boolean, strokeDp: Float,
    style: TextStyle = LocalTextStyle.current, modifier: Modifier = Modifier,
) {
    Box(modifier) {
        if (outline) {
            val px = with(LocalDensity.current) { strokeDp.dp.toPx() }
            Text(text, color = Color(Contrast.inverse(color.toArgb())),
                style = style.copy(drawStyle = Stroke(width = px, join = StrokeJoin.Round)))
        }
        Text(text, color = color, style = style)
    }
}

/** Layer 1: wallpaper (solid / gradient / image) + blur + dim scrim. */
@Composable
fun ChatBackground(t: ThemeSettings, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val bmp = remember(t.wallpaperMode, t.wallpaperRev) {
        if (t.wallpaperMode == 2)
            BitmapFactory.decodeFile(File(ctx.filesDir, "wallpaper.jpg").path)?.asImageBitmap()
        else null
    }
    Box(modifier.clipToBounds()) {
        val fill = Modifier.fillMaxSize().blur(t.blur.dp, BlurredEdgeTreatment.Unbounded)
        when {
            t.wallpaperMode == 2 && bmp != null ->
                Image(bmp, null, fill, contentScale = ContentScale.Crop)
            t.wallpaperMode == 1 ->
                Box(fill.background(Brush.verticalGradient(listOf(Color(t.gradientStart), Color(t.gradientEnd)))))
            else -> Box(fill.background(Color(t.wallpaperColor)))
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = t.dim / 100f)))
    }
}

/** Layers 2+3: adaptive bubble (opacity/style/radius/grouped tail) with outlined text. */
@Composable
fun MessageBubble(
    text: String, outgoing: Boolean, time: String, status: String?, t: ThemeSettings,
    sameAsPrev: Boolean, sameAsNext: Boolean,
    onClick: () -> Unit = {},
) {
    val base = if (outgoing) t.outgoingColor else t.incomingColor
    val alpha = t.bubbleOpacity / 100f
    val fill = when (t.bubbleStyle) {
        1 -> Color(base).copy(alpha = alpha * 0.55f)
        2 -> Color(base).copy(alpha = alpha * 0.25f)
        else -> Color(base).copy(alpha = alpha)
    }
    val border = when (t.bubbleStyle) {
        1 -> BorderStroke(1.dp, Color.White.copy(alpha = 0.35f))
        2 -> BorderStroke(2.dp, Color(base).copy(alpha = alpha))
        else -> null
    }
    val r = t.cornerRadius.dp
    val innerTop = if (sameAsPrev) 4.dp else r
    val tail = if (sameAsNext) 4.dp else 2.dp
    val shape = if (outgoing) RoundedCornerShape(r, innerTop, tail, r) else RoundedCornerShape(innerTop, r, r, tail)
    val txt = Color(when (t.textMode) { 1 -> Contrast.WHITE; 2 -> Contrast.CHARCOAL; else -> Contrast.autoText(base) })

    Box(
        Modifier.fillMaxWidth().padding(top = if (sameAsPrev) 2.dp else 8.dp),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(shape = shape, color = fill, border = border, modifier = Modifier.widthIn(max = 300.dp).clickable(onClick = onClick)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                OutlinedText(text, txt, t.outline, t.strokeWidth, MaterialTheme.typography.bodyLarge)
                if (!sameAsNext) {
                    OutlinedText(
                        listOfNotNull(time, status).joinToString("  "), txt.copy(alpha = 0.85f),
                        t.outline, t.strokeWidth, MaterialTheme.typography.labelSmall,
                        Modifier.align(Alignment.End),
                    )
                }
            }
        }
    }
}
