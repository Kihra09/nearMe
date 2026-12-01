package com.offlinemsg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.offlinemsg.theme.ThemeSettings
import com.offlinemsg.theme.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val PALETTE = listOf(
    0xFF101826, 0xFF000000, 0xFF1E3A8A, 0xFF7C3AED, 0xFF2563EB, 0xFF0EA5E9, 0xFF10B981,
    0xFF22C55E, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899, 0xFF374151, 0xFFE5E7EB, 0xFFFFFFFF,
).map { it.toInt() }

@Composable
private fun Swatches(selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PALETTE.forEach { c ->
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                    .border(
                        if (c == selected) 3.dp else 1.dp,
                        if (c == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    )
                    .clickable { onPick(c) }
            )
        }
    }
}

@Composable
private fun Slide(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium)
    Slider(value, onChange, valueRange = range)
}

@Composable
private fun Chips(options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, s ->
            FilterChip(selected = selected == i, onClick = { onPick(i) }, label = { Text(s) })
        }
    }
}

private fun saveWallpaper(ctx: Context, uri: Uri) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var s = 1
    while (bounds.outWidth / s > 1600 || bounds.outHeight / s > 1600) s *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
    } ?: return
    File(ctx.filesDir, "wallpaper.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
}

@Composable
fun ThemeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val t by ThemeStore.state.collectAsState()
    var presets by remember { mutableStateOf(ThemeStore.presets(ctx)) }
    var name by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    val cm = remember { ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    fun upd(f: (ThemeSettings) -> ThemeSettings) = ThemeStore.update(ctx, f)

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { saveWallpaper(ctx, uri) }
            upd { it.copy(wallpaperMode = 2, wallpaperRev = it.wallpaperRev + 1) }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(12.dp))) {
            ChatBackground(t, Modifier.fillMaxSize())
            Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                MessageBubble("Hey, are you nearby?", false, "10:41", null, t, false, true)
                MessageBubble("Two minutes away", false, "10:41", null, t, true, false)
                MessageBubble("Perfect 👋", true, "10:42", "✓✓ read", t, false, false)
            }
        }

        Text("Wallpaper", style = MaterialTheme.typography.titleSmall)
        Chips(listOf("Solid", "Gradient", "Image"), t.wallpaperMode) { m -> upd { it.copy(wallpaperMode = m) } }
        when (t.wallpaperMode) {
            0 -> Swatches(t.wallpaperColor) { c -> upd { it.copy(wallpaperColor = c) } }
            1 -> {
                Swatches(t.gradientStart) { c -> upd { it.copy(gradientStart = c) } }
                Swatches(t.gradientEnd) { c -> upd { it.copy(gradientEnd = c) } }
            }
            else -> Button({ pick.launch("image/*") }) { Text("Pick image") }
        }
        Slide("Blur ${t.blur} dp", t.blur.toFloat(), 0f..25f) { v -> upd { it.copy(blur = v.roundToInt()) } }
        Slide("Dim ${t.dim}%", t.dim.toFloat(), 0f..60f) { v -> upd { it.copy(dim = v.roundToInt()) } }

        Text("Bubbles", style = MaterialTheme.typography.titleSmall)
        Text("Outgoing colour", style = MaterialTheme.typography.labelMedium)
        Swatches(t.outgoingColor) { c -> upd { it.copy(outgoingColor = c) } }
        Text("Incoming colour", style = MaterialTheme.typography.labelMedium)
        Swatches(t.incomingColor) { c -> upd { it.copy(incomingColor = c) } }
        Slide("Opacity ${t.bubbleOpacity}%", t.bubbleOpacity.toFloat(), 65f..100f) { v -> upd { it.copy(bubbleOpacity = v.roundToInt()) } }
        Slide("Corner radius ${t.cornerRadius} dp", t.cornerRadius.toFloat(), 4f..24f) { v -> upd { it.copy(cornerRadius = v.roundToInt()) } }
        Chips(listOf("Solid", "Glass", "Bordered"), t.bubbleStyle) { s -> upd { it.copy(bubbleStyle = s) } }

        Text("Text", style = MaterialTheme.typography.titleSmall)
        Chips(listOf("Auto", "White", "Dark"), t.textMode) { m -> upd { it.copy(textMode = m) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(t.outline, { v -> upd { it.copy(outline = v) } })
            Spacer(Modifier.width(8.dp)); Text("Outline")
        }
        Slide("Stroke ${"%.1f".format(t.strokeWidth)} dp", t.strokeWidth, 1.5f..3.5f) { v -> upd { it.copy(strokeWidth = v) } }

        Text("Presets", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text("Preset name") })
            Button({
                if (name.isNotBlank()) {
                    ThemeStore.savePreset(ctx, name.trim(), t); presets = ThemeStore.presets(ctx); name = ""
                }
            }) { Text("Save") }
        }
        presets.forEach { (n, json) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n, Modifier.weight(1f))
                TextButton({
                    ThemeSettings.fromJson(json)?.let { s -> upd { cur -> s.copy(wallpaperRev = cur.wallpaperRev) } }
                }) { Text("Load") }
                TextButton({ ThemeStore.deletePreset(ctx, n); presets = ThemeStore.presets(ctx) }) { Text("Delete") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                cm.setPrimaryClip(ClipData.newPlainText("theme", t.toJson())); msg = "Theme copied"
            }) { Text("Copy theme") }
            OutlinedButton({
                val s = cm.primaryClip?.getItemAt(0)?.text?.toString()?.let { ThemeSettings.fromJson(it) }
                if (s != null) { upd { cur -> s.copy(wallpaperRev = cur.wallpaperRev) }; msg = "Theme imported" }
                else { msg = "No theme in clipboard" }
            }) { Text("Paste theme") }
        }
        if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
    }
}
