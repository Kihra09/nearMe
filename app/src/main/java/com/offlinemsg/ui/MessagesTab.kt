package com.offlinemsg.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.ContactEntity
import com.offlinemsg.data.Repo
import com.offlinemsg.streak.ClockGuard
import com.offlinemsg.streak.StreakMath
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Messaging-only tab: dark TikTok-style inbox + chat in Needy-Streamer-Overload accent colours. */
@Composable
fun MessagesTab() {
    var open by remember { mutableStateOf<ContactEntity?>(null) }
    BackHandler(enabled = open != null) { open = null }
    val c = open
    if (c == null) InboxScreen { open = it } else TtChatScreen(c) { open = null }
}

@Composable
private fun InboxScreen(onOpen: (ContactEntity) -> Unit) {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val contacts by remember { db.contacts().all() }.collectAsState(emptyList())
    val lastMsgs by remember { db.messages().lastMessages() }.collectAsState(emptyList())
    val unread by remember { db.messages().unreadCounts() }.collectAsState(emptyList())
    val online by Bus.online.collectAsState()
    val typing by Bus.typing.collectAsState()
    val myCode = remember { Identity.get(ctx).body }
    val scope = rememberCoroutineScope()
    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val day = remember { SimpleDateFormat("d MMM", Locale.getDefault()) }
    LaunchedEffect(Unit) { Repo.ensureSelf(ctx) }
    val today = remember {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }
    val rows = contacts.sortedByDescending { c ->
        lastMsgs.firstOrNull { it.friendCode == c.friendCode }?.senderWallTime ?: 0L
    }

    Column(Modifier.fillMaxSize().background(Nso.Bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Messages", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("✓ Read all", color = Nso.Pink, fontSize = 13.sp,
                modifier = Modifier.clickable { scope.launch { rows.forEach { Repo.markRead(db, it.friendCode) } } }
                    .padding(end = 14.dp))
            Text("● ${online.size} nearby", color = Nso.Sky, fontSize = 13.sp)
        }
        val active = rows.filter { it.friendCode in online }
        if (active.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                active.forEach { c ->
                    Column(Modifier.clickable { onOpen(c) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(c.nickname, 58.dp, ring = true)
                        Text(c.nickname.take(9), color = Nso.Soft, fontSize = 11.sp)
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            Text("No chats yet. Pair a friend in the Pairing tab.", color = Nso.Soft, modifier = Modifier.padding(24.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, key = { it.friendCode }) { c ->
                val isSelf = c.friendCode == myCode
                val n = unread.firstOrNull { it.friendCode == c.friendCode }?.n ?: 0
                val last = lastMsgs.firstOrNull { it.friendCode == c.friendCode }
                val isTyping = c.friendCode in typing
                val preview = when {
                    isTyping -> "typing…"
                    last != null -> (if (last.isOutgoing) "You: " else "") + last.bodyText
                    isSelf -> "Notes to yourself"
                    else -> "Say hi 👋"
                }
                val time = last?.let {
                    val t = it.senderWallTime
                    if (abs(System.currentTimeMillis() - t) < 86_400_000L) hm.format(Date(t)) else day.format(Date(t))
                } ?: ""
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(c.nickname, 54.dp, ring = n > 0)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (isSelf) "📌 " else "") + c.nickname + (if (StreakMath.alive(c, today)) "  🔥${c.streakCount}" else ""),
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            preview,
                            color = if (isTyping) Nso.Sky else if (n > 0) Color.White else Nso.Soft,
                            fontWeight = if (n > 0) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(time, color = Nso.Soft, fontSize = 12.sp)
                        if (n > 0) {
                            Box(
                                Modifier.padding(top = 4.dp).size(20.dp).clip(CircleShape).background(Nso.HotPink),
                                contentAlignment = Alignment.Center,
                            ) { Text("$n", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        } else if (c.friendCode in online) {
                            Box(Modifier.padding(top = 8.dp).size(9.dp).clip(CircleShape).background(Nso.Sky))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TtChatScreen(c: ContactEntity, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDb.get(ctx) }
    val msgs by remember(c.friendCode) { db.messages().forContact(c.friendCode) }.collectAsState(emptyList())
    val live by remember(c.friendCode) { db.contacts().observe(c.friendCode) }.collectAsState(c)
    val online by Bus.online.collectAsState()
    val peers by Bus.peers.collectAsState()
    val typing by Bus.typing.collectAsState()
    val lines by Bus.lines.collectAsState()
    val fg by Bus.foreground.collectAsState()
    val contact = live ?: c
    val isSelf = remember(c.friendCode) { Identity.get(ctx).body == c.friendCode }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var text by remember { mutableStateOf("") }
    val today = remember(msgs.size) {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }

    DisposableEffect(c.friendCode) {
        Bus.openChat.value = c.friendCode
        onDispose { Bus.openChat.value = null }
    }
    LaunchedEffect(msgs.size, fg) { if (fg) Repo.markRead(db, c.friendCode) }

    val status = when {
        isSelf -> "Saved messages · only you"
        c.friendCode in typing -> "typing…"
        c.friendCode in online -> "Active now · encrypted"
        peers.isNotEmpty() -> "Device nearby · verifying…"
        else -> "Out of range · ${lines.firstOrNull().orEmpty().take(40)}"
    }
    val statusColor = if (c.friendCode in typing || c.friendCode in online) Nso.Sky else Nso.Soft
    val lastOut = msgs.indexOfLast { it.isOutgoing }

    Column(Modifier.fillMaxSize().background(Nso.Bg).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Color.White, fontSize = 30.sp, modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 12.dp))
            Avatar(contact.nickname, 40.dp, ring = c.friendCode in online)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(contact.nickname, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, color = statusColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (StreakMath.alive(contact, today)) {
                Text("🔥 ${contact.streakCount}", color = Nso.Yellow, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 12.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Nso.Panel))

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            itemsIndexed(msgs.asReversed(), key = { _, m -> m.messageId }) { i, m ->
                val o = msgs.lastIndex - i
                val prev = msgs.getOrNull(o - 1)
                val next = msgs.getOrNull(o + 1)
                val sameAsPrev = prev != null && prev.isOutgoing == m.isOutgoing && m.senderWallTime - prev.senderWallTime <= 60_000
                val sameAsNext = next != null && next.isOutgoing == m.isOutgoing && next.senderWallTime - m.senderWallTime <= 60_000
                val showTime = prev == null || m.senderWallTime - prev.senderWallTime > 30 * 60_000
                val r = 20.dp
                val s = 5.dp
                val shape = if (m.isOutgoing)
                    RoundedCornerShape(r, if (sameAsPrev) s else r, if (sameAsNext) s else r, r)
                else
                    RoundedCornerShape(if (sameAsPrev) s else r, r, r, if (sameAsNext) s else r)
                val bg = if (m.isOutgoing) Modifier.background(Nso.SentBrush, shape) else Modifier.background(Nso.Received, shape)

                Column(Modifier.fillMaxWidth().padding(top = if (sameAsPrev) 2.dp else 8.dp)) {
                    if (showTime) {
                        Text(hm.format(Date(m.senderWallTime)), color = Nso.Soft, fontSize = 12.sp,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = if (m.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart) {
                        Text(m.bodyText, color = Color.White, fontSize = 16.sp,
                            modifier = Modifier.widthIn(max = 290.dp).then(bg).padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                    if (m.isOutgoing && o == lastOut) {
                        val label = when (m.deliveryState) { 0 -> "Sending…"; 1 -> "Sent"; 2 -> "Delivered"; else -> "Seen" }
                        Text(label, color = Nso.Soft, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.End).padding(top = 2.dp, end = 4.dp))
                    }
                }
            }
        }

        if (text.isEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("👋", "❤️", "😂", "👍", "🔥", "😭", "🥺", "✨").forEach { e ->
                    Text(e, fontSize = 22.sp,
                        modifier = Modifier.clip(CircleShape).background(Nso.Panel)
                            .clickable { scope.launch { Repo.send(ctx, c.friendCode, e) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                text, { text = it; if (it.isNotEmpty() && !isSelf) Bus.engine?.sendTyping(c.friendCode) },
                Modifier.weight(1f),
                placeholder = { Text("Send a message...", color = Nso.Soft) },
                shape = RoundedCornerShape(26.dp), maxLines = 4,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Nso.Panel, unfocusedContainerColor = Nso.Panel,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Nso.Pink,
                ),
            )
            Spacer(Modifier.width(8.dp))
            val ready = text.isNotBlank()
            Box(
                Modifier.size(46.dp).clip(CircleShape)
                    .background(if (ready) Nso.SentBrush else SolidColor(Nso.Panel))
                    .clickable(enabled = ready) {
                        val t = text.trim(); text = ""
                        scope.launch { Repo.send(ctx, c.friendCode, t) }
                    },
                contentAlignment = Alignment.Center,
            ) { Text("➤", color = if (ready) Color.White else Nso.Soft, fontSize = 18.sp) }
        }
    }
}
