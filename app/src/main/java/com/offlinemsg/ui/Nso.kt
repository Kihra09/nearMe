package com.offlinemsg.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinemsg.R

/** Pixel font "Basiic" by cinni.net (bundled with the public-domain POLLYGRID template). */
val PixelFont = FontFamily(Font(R.font.basiic))

/**
 * Needy-Streamer-Overload / POLLYGRID look: pastel checker desktop, purple window title bars,
 * 2dp plum borders, hard lilac shadows, JINE chat colours (light-blue incoming, neon-green outgoing on pink).
 */
object Nso {
    // desktop + window chrome (from POLLYGRID's CSS variables)
    val Border = Color(0xFF805980)
    val Shadow = Color(0x4DBE7BBE)
    val Header = Color(0xFFFCE0EE)
    val Container = Color(0xFFE1ECF8)
    val TitleBar = Color(0xFF5B3FD6)
    val WinBody = Color(0xFFDCCBF7)
    val PatBase = Color(0xFFF6F6FF)
    val PatTile = Color(0xFFFFF1FA)
    val Ink = Color(0xFF2A2670)
    // JINE chat
    val ChatPink = Color(0xFFF09AEB)
    val BubbleIn = Color(0xFFCCE2FF)
    val BubbleOut = Color(0xFF52E85C)
    val BubbleOutInk = Color(0xFF123318)
    // accents
    val Pink = Color(0xFFFF6EB4)
    val HotPink = Color(0xFFFF3D9A)
    val Sky = Color(0xFF6EC9FF)
    val Purple = Color(0xFFA678FF)
    val Yellow = Color(0xFFFFE45C)
    // kept for older screens
    val Bg = Color(0xFF0E0B16)
    val Panel = Color(0xFF1B1626)
    val Received = Color(0xFF2B2438)
    val Soft = Color(0xFFB9B0CC)
    val SentBrush: Brush = Brush.horizontalGradient(listOf(Pink, Purple))
    val RingBrush: Brush = Brush.sweepGradient(listOf(Pink, Purple, Sky, Pink))
}

@Composable
fun NsoTheme(content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = Nso.TitleBar, onPrimary = Color.White,
        secondary = Nso.Pink, onSecondary = Color.White,
        tertiary = Nso.Sky,
        background = Nso.PatBase, onBackground = Nso.Ink,
        surface = Nso.Header, onSurface = Nso.Ink,
        surfaceVariant = Nso.Container, onSurfaceVariant = Nso.Ink,
        primaryContainer = Nso.WinBody, onPrimaryContainer = Nso.Ink,
        outline = Nso.Border,
    )
    val b = Typography()
    val f = PixelFont
    val typo = b.copy(
        displayLarge = b.displayLarge.copy(fontFamily = f), displayMedium = b.displayMedium.copy(fontFamily = f),
        displaySmall = b.displaySmall.copy(fontFamily = f), headlineLarge = b.headlineLarge.copy(fontFamily = f),
        headlineMedium = b.headlineMedium.copy(fontFamily = f), headlineSmall = b.headlineSmall.copy(fontFamily = f),
        titleLarge = b.titleLarge.copy(fontFamily = f), titleMedium = b.titleMedium.copy(fontFamily = f),
        titleSmall = b.titleSmall.copy(fontFamily = f), bodyLarge = b.bodyLarge.copy(fontFamily = f),
        bodyMedium = b.bodyMedium.copy(fontFamily = f), bodySmall = b.bodySmall.copy(fontFamily = f),
        labelLarge = b.labelLarge.copy(fontFamily = f), labelMedium = b.labelMedium.copy(fontFamily = f),
        labelSmall = b.labelSmall.copy(fontFamily = f),
    )
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}

/** Pastel checker "desktop" behind everything. */
@Composable
fun PatternBackground(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cell = 28.dp.toPx()
        drawRect(Nso.PatBase)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(Nso.PatTile, Offset(x, y), Size(cell, cell))
                x += cell * 2
            }
            y += cell
            row++
        }
    }
}

@Composable
private fun WinBtn(label: String) {
    Box(
        Modifier.size(16.dp).background(Nso.Header).border(2.dp, Nso.Border),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.Black, fontSize = 8.sp) }
}

/** Retro window: purple title bar with 3 buttons, plum border, hard lilac shadow. */
@Composable
fun NsoWindow(
    title: String,
    modifier: Modifier = Modifier,
    body: Color = Nso.WinBody,
    fillHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.padding(end = 4.dp, bottom = 4.dp)) {
        Box(Modifier.matchParentSize().offset(4.dp, 4.dp).background(Nso.Shadow))
        Column(
            Modifier.fillMaxWidth().then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
                .border(2.dp, Nso.Border).background(body),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Nso.TitleBar)
                    .padding(start = 6.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(Nso.Pink))
                Spacer(Modifier.width(6.dp))
                Text(title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                WinBtn("_"); Spacer(Modifier.width(2.dp)); WinBtn("O"); Spacer(Modifier.width(2.dp)); WinBtn("X")
            }
            content()
        }
    }
}

@Composable
fun NsoButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.background(Nso.Header).border(2.dp, Nso.Border).clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) { Text(label, color = Nso.Ink, fontSize = 12.sp) }
}

/** Task-Manager style stat bar. */
@Composable
fun StatBar(label: String, value: String, fraction: Float) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row {
            Text(label, color = Nso.Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(value, color = Nso.TitleBar, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(10.dp).background(Nso.WinBody).border(1.dp, Nso.Border)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Nso.Sky))
        }
    }
}

@Composable
fun Avatar(name: String, size: Dp, ring: Boolean = false) {
    val tints = listOf(Nso.Pink, Nso.Purple, Nso.Sky, Nso.HotPink)
    val tint = tints[(name.hashCode() and 0x7fffffff) % tints.size]
    val shape = RoundedCornerShape(6.dp)
    val frame = if (ring) Modifier.border(3.dp, Nso.RingBrush, shape) else Modifier.border(2.dp, Nso.Border, shape)
    Box(Modifier.size(size).then(frame).padding(2.dp).clip(shape).background(tint), contentAlignment = Alignment.Center) {
        Text(
            name.take(1).uppercase().ifEmpty { "?" },
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.4f).sp,
        )
    }
}
