package com.offlinemsg.ui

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
import com.offlinemsg.data.*
import com.offlinemsg.streak.ClockGuard
import com.offlinemsg.streak.StreakMath
import com.offlinemsg.theme.ThemeStore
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
                    )
                }
            }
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
