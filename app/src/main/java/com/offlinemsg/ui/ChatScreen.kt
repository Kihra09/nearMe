package com.offlinemsg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.*
import com.offlinemsg.streak.ClockGuard
import com.offlinemsg.streak.StreakMath
import com.offlinemsg.theme.ThemeStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private fun status(s: Int) = when (s) { 0 -> "…"; 1 -> "✓"; 2 -> "✓✓"; else -> "✓✓ read" }

@Composable
fun ChatScreen(c: ContactEntity, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }
    val msgs by remember(c.friendCode) { db.messages().forContact(c.friendCode) }.collectAsState(emptyList())
    val live by remember(c.friendCode) { db.contacts().observe(c.friendCode) }.collectAsState(c)
    val online by Bus.online.collectAsState()
    val peers by Bus.peers.collectAsState()
    val fg by Bus.foreground.collectAsState()
    val theme by ThemeStore.state.collectAsState()
    var text by remember { mutableStateOf("") }
    val contact = live ?: c
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var toast by remember { mutableStateOf("") }
    var armed by remember { mutableStateOf(false) }
    val isSelf = remember(c.friendCode) { Identity.get(ctx).body == c.friendCode }
    val cm = remember { ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    fun copyText(label: String, s: String) { cm.setPrimaryClip(ClipData.newPlainText(label, s)) }
    fun chatText() = msgs.joinToString("\n") {
        "${fmt.format(Date(it.senderWallTime))} ${if (it.isOutgoing) "me" else contact.nickname}: ${it.bodyText}"
    }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(1600); toast = ""; armed = false } }
    val today = remember(msgs.size) {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }

    DisposableEffect(c.friendCode) {
        Bus.openChat.value = c.friendCode
        onDispose { Bus.openChat.value = null }
    }
    // Read only while this screen is open AND app is in foreground.
    LaunchedEffect(msgs.size, fg) { if (fg) Repo.markRead(db, c.friendCode) }

    Box(Modifier.fillMaxSize()) {
        ChatBackground(theme, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onBack) {
                    OutlinedText("‹ Back", Color.White, theme.outline, theme.strokeWidth, MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.weight(1f)) {
                    OutlinedText(contact.nickname, Color.White, theme.outline, theme.strokeWidth, MaterialTheme.typography.titleMedium)
                    OutlinedText(when {
                        isSelf -> "notes to self · no radio needed"
                        c.friendCode in online -> "in range · encrypted"
                        peers.isNotEmpty() -> "device nearby · verifying…"
                        else -> "out of range"
                    }, Color.White,
                        theme.outline, theme.strokeWidth, MaterialTheme.typography.labelSmall)
                }
                if (StreakMath.alive(contact, today)) {
                    OutlinedText("🔥 ${contact.streakCount}", Color.White, theme.outline, theme.strokeWidth,
                        MaterialTheme.typography.titleMedium, Modifier.padding(end = 12.dp))
                }
                TextButton({ copyText("chat", chatText()); toast = "Chat copied" }) {
                    OutlinedText("⧉", Color.White, theme.outline, theme.strokeWidth, MaterialTheme.typography.titleMedium)
                }
                TextButton({
                    val go = armed
                    if (go) scope.launch { db.messages().deleteFor(c.friendCode) }
                    armed = !go
                    toast = if (go) "Chat cleared" else "Tap 🗑 again to clear this chat"
                }) {
                    OutlinedText("🗑", Color.White, theme.outline, theme.strokeWidth, MaterialTheme.typography.titleMedium)
                }
            }
            LazyColumn(Modifier.weight(1f), reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp)) {
                itemsIndexed(msgs.asReversed(), key = { _, m -> m.messageId }) { i, m ->
                    val o = msgs.lastIndex - i
                    fun near(x: MessageEntity?) =
                        x != null && x.isOutgoing == m.isOutgoing && abs(x.senderWallTime - m.senderWallTime) <= 60_000
                    MessageBubble(
                        m.bodyText, m.isOutgoing, fmt.format(Date(m.senderWallTime)),
                        if (m.isOutgoing) status(m.deliveryState) else null, theme,
                        near(msgs.getOrNull(o - 1)), near(msgs.getOrNull(o + 1)),
                        onClick = { copyText("message", m.bodyText); toast = "Message copied" },
                    )
                }
            }
            if (toast.isNotEmpty()) OutlinedText(toast, Color.White, theme.outline, theme.strokeWidth,
                MaterialTheme.typography.labelMedium, Modifier.align(Alignment.CenterHorizontally).padding(4.dp))
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it }, Modifier.weight(1f), placeholder = { Text("Message") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedContainerColor = Color(0x66000000), unfocusedContainerColor = Color(0x66000000),
                        cursorColor = Color.White,
                    ),
                )
                Button({
                    val t = text.trim()
                    if (t.isNotEmpty()) { text = ""; scope.launch { Repo.send(ctx, c.friendCode, t) } }
                }) { Text("Send") }
            }
        }
    }
}
