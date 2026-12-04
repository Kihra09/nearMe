package com.offlinemsg.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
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
import com.offlinemsg.data.MessageEntity
import com.offlinemsg.data.Repo
import com.offlinemsg.streak.ClockGuard
import com.offlinemsg.streak.StreakMath
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** Messaging-only tab: Needy-Streamer "JINE" style inbox + chat windows. */
@Composable
fun MessagesTab() {
    var open by remember { mutableStateOf<ContactEntity?>(null) }
    val pctx = LocalContext.current
    val pending by Bus.pendingOpen.collectAsState()
    LaunchedEffect(pending) {
        val code = pending ?: return@LaunchedEffect
        Bus.pendingOpen.value = null
        AppDb.get(pctx).contacts().get(code)?.let { open = it }
    }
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
    val pres by Bus.presence.collectAsState()
    val myCode = remember { Identity.get(ctx).body }
    val scope = rememberCoroutineScope()
    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val day = remember { SimpleDateFormat("d MMM", Locale.getDefault()) }
    LaunchedEffect(Unit) { Repo.ensureSelf(ctx); Repo.ensureBot(ctx) }
    val today = remember {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }
    val rows = contacts.sortedByDescending { c ->
        lastMsgs.firstOrNull { it.friendCode == c.friendCode }?.senderWallTime ?: 0L
    }

    NsoWindow("JINE - Messages", Modifier.fillMaxSize().padding(8.dp), fillHeight = true) {
        Row(Modifier.fillMaxWidth().background(Nso.Header).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("* ${online.size} nearby", color = Nso.Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
            NsoButton("Read all") { scope.launch { rows.forEach { Repo.markRead(db, it.friendCode) } } }
        }
        val active = rows.filter { it.friendCode in online }
        if (active.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                active.forEach { c ->
                    Column(Modifier.clickable { onOpen(c) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(c.nickname, 52.dp, ring = true)
                        Text(c.nickname.take(9), color = Nso.Ink, fontSize = 11.sp)
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            Text("No chats yet. Pair a friend in the Friends window.", color = Nso.Ink, modifier = Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(rows, key = { it.friendCode }) { c ->
                val isSelf = c.friendCode == myCode
                val n = unread.firstOrNull { it.friendCode == c.friendCode }?.n ?: 0
                val last = lastMsgs.firstOrNull { it.friendCode == c.friendCode }
                val isTyping = c.friendCode in typing
                val preview = when {
                    isTyping -> "typing..."
                    last != null -> (if (last.isOutgoing) "You: " else "") + previewOf(last.bodyText)
                    isSelf -> "Notes to yourself"
                    else -> "Say hi!"
                }
                val time = last?.let {
                    val t = it.senderWallTime
                    if (abs(System.currentTimeMillis() - t) < 86_400_000L) hm.format(Date(t)) else day.format(Date(t))
                } ?: ""
                Column {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(c.nickname, 46.dp, ring = n > 0)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (isSelf) "[pin] " else "") + c.nickname +
                                (if (StreakMath.alive(c, today)) "  \uD83D\uDD25${c.streakCount}" else ""),
                            color = Nso.Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            preview,
                            color = if (isTyping) Nso.TitleBar else Nso.Ink.copy(alpha = if (n > 0) 1f else 0.7f),
                            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(time, color = Nso.Ink.copy(alpha = 0.6f), fontSize = 11.sp)
                        if (n > 0) {
                            Box(
                                Modifier.padding(top = 4.dp).background(Nso.HotPink).border(1.dp, Nso.Border)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) { Text("$n", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        } else if (c.friendCode in online || pres[Bus.keyOf(c.friendCode)] == true) {
                            Box(Modifier.padding(top = 8.dp).size(9.dp).background(Nso.Sky).border(1.dp, Nso.Border))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Nso.Border.copy(alpha = 0.25f)))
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
    val pres by Bus.presence.collectAsState()
    val lines by Bus.lines.collectAsState()
    val fg by Bus.foreground.collectAsState()
    val contact = live ?: c
    val isSelf = remember(c.friendCode) { Identity.get(ctx).body == c.friendCode }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dayFmt = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    var text by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf<MessageEntity?>(null) }
    val sp = remember { ctx.getSharedPreferences("radio", android.content.Context.MODE_PRIVATE) }
    var muted by remember(c.friendCode) { mutableStateOf(sp.getBoolean("mute_${c.friendCode}", false)) }
    var armedRemove by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    val photoPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b64 = withContext(Dispatchers.IO) { encodePhoto(ctx, uri) }
            if (b64 != null) Repo.send(ctx, c.friendCode, "img:$b64")
            else Bus.log("photo too large or unreadable")
        }
    }
    val today = remember(msgs.size) {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }

    fun stamp(t: Long): String {
        val now = System.currentTimeMillis()
        val d = Math.floorDiv(t + TimeZone.getDefault().getOffset(t), 86_400_000L)
        val n = Math.floorDiv(now + TimeZone.getDefault().getOffset(now), 86_400_000L)
        return when (n - d) {
            0L -> hm.format(Date(t))
            1L -> "Yesterday ${hm.format(Date(t))}"
            else -> "${dayFmt.format(Date(t))} ${hm.format(Date(t))}"
        }
    }

    fun react(m: MessageEntity, e: String) {
        val next = if (m.myReaction == e) null else e
        scope.launch {
            db.messages().setMy(m.messageId, next)
            Bus.engine?.sendReaction(c.friendCode, m.messageId, next ?: "")
        }
    }

    DisposableEffect(c.friendCode) {
        Bus.openChat.value = c.friendCode
        onDispose { Bus.openChat.value = null }
    }
    LaunchedEffect(msgs.size, fg) { if (fg) Repo.markRead(db, c.friendCode) }
    val listState = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) listState.animateScrollToItem(0) }

    val status = when {
        c.friendCode == Repo.BOT_CODE -> "Demo friend - replies automatically"
        isSelf -> "Saved messages - only you"
        c.friendCode in typing -> "typing..."
        c.friendCode in online -> "Active now - encrypted"
        pres[Bus.keyOf(c.friendCode)] == true -> "Active now"
        peers.isNotEmpty() -> "Device nearby - verifying..."
        else -> "Friend offline - messages send when they're back"
    }
    val lastOut = msgs.indexOfLast { it.isOutgoing }

    Column(Modifier.fillMaxSize().padding(8.dp).imePadding()) {
        NsoWindow(contact.nickname, Modifier.weight(1f).fillMaxWidth(), body = Nso.ChatPink, fillHeight = true) {
            Row(Modifier.fillMaxWidth().background(Nso.Header).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NsoButton("< Back", onClick = onBack)
                Spacer(Modifier.width(4.dp))
                NsoButton(if (muted) "Unmute" else "Mute") {
                    muted = !muted; sp.edit().putBoolean("mute_${c.friendCode}", muted).apply()
                }
                Spacer(Modifier.width(4.dp))
                NsoButton(if (armedRemove) "Sure?" else "Remove") {
                    if (armedRemove) {
                        scope.launch { db.messages().deleteFor(c.friendCode); db.contacts().delete(c.friendCode) }
                        onBack()
                    } else armedRemove = true
                }
                Spacer(Modifier.width(8.dp))
                Text(status, color = Nso.Ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (StreakMath.alive(contact, today)) {
                    Text("\uD83D\uDD25 ${contact.streakCount}", color = Nso.Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = listState, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                itemsIndexed(msgs.asReversed(), key = { _, m -> m.messageId }) { i, m ->
                    val o = msgs.lastIndex - i
                    val prev = msgs.getOrNull(o - 1)
                    val next = msgs.getOrNull(o + 1)
                    val sameAsPrev = prev != null && prev.isOutgoing == m.isOutgoing && m.senderWallTime - prev.senderWallTime <= 60_000
                    val sameAsNext = next != null && next.isOutgoing == m.isOutgoing && next.senderWallTime - m.senderWallTime <= 60_000
                    val showTime = prev == null || m.senderWallTime - prev.senderWallTime > 30 * 60_000
                    val shape = RoundedCornerShape(10.dp)
                    val bubbleMod = Modifier.widthIn(max = 250.dp)
                        .background(if (m.isOutgoing) Nso.BubbleOut else Nso.BubbleIn, shape)
                        .pointerInput(m.messageId) {
                            detectTapGestures(onDoubleTap = { react(m, "\u2764\uFE0F") }, onLongPress = { picking = m })
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)

                    Column(Modifier.fillMaxWidth().padding(top = if (sameAsPrev) 3.dp else 10.dp)) {
                        if (showTime) {
                            Text(stamp(m.senderWallTime), color = Nso.Ink.copy(alpha = 0.7f), fontSize = 11.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                        }
                        if (m.isOutgoing) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
                                if (o == lastOut) {
                                    val label = when (m.deliveryState) { 0 -> "Sending..."; 1 -> "Sent"; 2 -> "Delivered"; else -> "Read" }
                                    Text(label, color = Nso.Ink.copy(alpha = 0.75f), fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
                                }
                                MsgBody(m.bodyText, Nso.BubbleOutInk, bubbleMod)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                if (!sameAsNext) Avatar(contact.nickname, 28.dp) else Spacer(Modifier.width(28.dp))
                                Spacer(Modifier.width(6.dp))
                                MsgBody(m.bodyText, Nso.Ink, bubbleMod)
                            }
                        }
                        val rx = listOfNotNull(m.theirReaction, m.myReaction).joinToString(" ")
                        if (rx.isNotEmpty()) {
                            Box(
                                Modifier.fillMaxWidth().padding(horizontal = if (m.isOutgoing) 4.dp else 38.dp),
                                contentAlignment = if (m.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart,
                            ) {
                                Text(rx, fontSize = 13.sp,
                                    modifier = Modifier.background(Nso.Header, RoundedCornerShape(8.dp))
                                        .border(1.dp, Nso.Border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        }
                    }
                }
            }

            if (showStickers) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    STICKERS.forEach { st ->
                        Text(st, fontSize = 30.sp,
                            modifier = Modifier.background(Nso.Header).border(2.dp, Nso.Border)
                                .clickable { showStickers = false; scope.launch { Repo.send(ctx, c.friendCode, "sticker:$st") } }
                                .padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
            picking?.let { pm ->
                Row(
                    Modifier.fillMaxWidth().background(Nso.Header).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("React:", color = Nso.Ink, fontSize = 12.sp)
                    listOf("\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDC4D", "\uD83D\uDE2D", "\uD83D\uDD25", "\u2728").forEach { e ->
                        Text(e, fontSize = 22.sp,
                            modifier = Modifier.background(Nso.WinBody).border(2.dp, Nso.Border)
                                .clickable { react(pm, e); picking = null }.padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    NsoButton("Del") { val gone = pm; picking = null; scope.launch { db.messages().deleteOne(gone.messageId) } }
                    NsoButton("X") { picking = null }
                }
            }
            if (text.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("\uD83D\uDC4B", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDC4D", "\uD83D\uDD25", "\uD83D\uDE2D", "\uD83E\uDD7A", "\u2728").forEach { e ->
                        Text(e, fontSize = 20.sp,
                            modifier = Modifier.background(Nso.Header).border(2.dp, Nso.Border)
                                .clickable { scope.launch { Repo.send(ctx, c.friendCode, e) } }
                                .padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Nso.Header).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NsoButton("IMG") { photoPick.launch("image/*") }
                Spacer(Modifier.width(4.dp))
                NsoButton("Stk") { showStickers = !showStickers }
                Spacer(Modifier.width(4.dp))
                TextField(
                    text, { text = it; if (it.isNotEmpty() && !isSelf) Bus.engine?.sendTyping(c.friendCode) },
                    Modifier.weight(1f).border(2.dp, Nso.Border),
                    placeholder = { Text("type a message...", color = Nso.Ink.copy(alpha = 0.5f)) },
                    shape = RectangleShape, maxLines = 4,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = Nso.Ink, unfocusedTextColor = Nso.Ink, cursorColor = Nso.TitleBar,
                    ),
                )
                Spacer(Modifier.width(6.dp))
                val ready = text.isNotBlank()
                Box(
                    Modifier.background(if (ready) Nso.BubbleOut else Nso.WinBody).border(2.dp, Nso.Border)
                        .clickable(enabled = ready) {
                            val t = text.trim(); text = ""
                            scope.launch { Repo.send(ctx, c.friendCode, t) }
                        }.padding(horizontal = 12.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("SEND", color = Nso.BubbleOutInk, fontSize = 13.sp) }
            }
        }
    }
}


val STICKERS = listOf("\uD83D\uDC31", "\uD83D\uDC36", "\uD83E\uDD7A", "\uD83D\uDC96", "\uD83C\uDF38",
    "\uD83C\uDF80", "\uD83D\uDC7E", "\uD83C\uDF53", "\uD83C\uDFAE", "\uD83C\uDF1F", "\uD83E\uDDF8", "\uD83C\uDF69")

fun previewOf(t: String) = when {
    t.startsWith("img:") -> "[Photo]"
    t.startsWith("sticker:") -> t.removePrefix("sticker:")
    else -> t
}

/** Shrinks a photo until it fits in one small message (under ~20 KB). Returns base64 JPEG or null. */
fun encodePhoto(ctx: Context, uri: Uri): String? {
    val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    val steps = listOf(320 to 60, 280 to 50, 240 to 45, 200 to 40, 160 to 35)
    for ((side, q) in steps) {
        val scale = minOf(1f, side / maxOf(raw.width, raw.height).toFloat())
        val w = (raw.width * scale).toInt().coerceAtLeast(1)
        val h = (raw.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createScaledBitmap(raw, w, h, true)
        val os = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, q, os)
        if (os.size() <= 20_000) return Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP)
    }
    return null
}

/** Text bubble, photo, or big sticker. */
@Composable
private fun MsgBody(text: String, ink: Color, bubble: Modifier) {
    when {
        text.startsWith("sticker:") -> Text(text.removePrefix("sticker:"), fontSize = 48.sp)
        text.startsWith("img:") -> {
            val bmp = remember(text) {
                runCatching {
                    val bytes = Base64.decode(text.removePrefix("img:"), Base64.NO_WRAP)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            if (bmp != null) Image(bmp, "photo",
                Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, Nso.Border, RoundedCornerShape(10.dp)))
            else Text("[photo unavailable]", color = ink, fontSize = 13.sp)
        }
        else -> Text(text, color = ink, fontSize = 15.sp, modifier = bubble)
    }
}
