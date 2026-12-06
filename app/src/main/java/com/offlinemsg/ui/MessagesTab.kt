package com.offlinemsg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.ContactEntity
import com.offlinemsg.data.Local
import com.offlinemsg.data.MessageEntity
import com.offlinemsg.data.Repo
import com.offlinemsg.streak.ClockGuard
import com.offlinemsg.streak.StreakMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

val STICKERS = listOf("\uD83D\uDC31", "\uD83D\uDC36", "\uD83E\uDD7A", "\uD83D\uDC96", "\uD83C\uDF38",
    "\uD83C\uDF80", "\uD83D\uDC7E", "\uD83C\uDF53", "\uD83C\uDFAE", "\uD83C\uDF1F", "\uD83E\uDDF8", "\uD83C\uDF69")

/** Reply bodies are "re:<quoted message id>\u0001<text>". Returns (quoted id or null, text). */
fun splitReply(t: String): Pair<String?, String> {
    val i = t.indexOf('\u0001')
    return if (t.startsWith("re:") && i > 3) t.substring(3, i) to t.substring(i + 1) else null to t
}

fun previewOf(t: String): String {
    val body = splitReply(t).second
    return when {
        body.startsWith("img:") -> "[Photo]"
        body.startsWith("sticker:") -> body.removePrefix("sticker:")
        else -> body
    }
}

fun ago(t: Long): String {
    val d = (System.currentTimeMillis() - t) / 1000
    return when {
        d < 60 -> "now"
        d < 3600 -> "${d / 60}m"
        d < 86400 -> "${d / 3600}h"
        d < 7 * 86400 -> "${d / 86400}d"
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t))
    }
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

/** Text bubble (with optional quoted reply), photo, or big sticker. */
@Composable
private fun MsgBody(raw: String, quote: String?, ink: Color, bubble: Modifier, onQuote: () -> Unit = {}) {
    val body = splitReply(raw).second
    when {
        body.startsWith("sticker:") -> Text(body.removePrefix("sticker:"), fontSize = 48.sp)
        body.startsWith("img:") -> {
            val bmp = remember(body) {
                runCatching {
                    val bytes = Base64.decode(body.removePrefix("img:"), Base64.NO_WRAP)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
            if (bmp != null) Image(bmp, "photo",
                Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(10.dp)).border(2.dp, Nso.Border, RoundedCornerShape(10.dp)))
            else Text("[photo unavailable]", color = ink, fontSize = 13.sp)
        }
        else -> Column(bubble) {
            if (quote != null) {
                Text("\u21A9 " + quote.take(60), color = ink.copy(alpha = 0.65f), fontSize = 11.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(onClick = onQuote).padding(bottom = 3.dp))
            }
            Text(body, color = ink, fontSize = 15.sp)
        }
    }
}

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
    val tick by Bus.tick.collectAsState()
    val myCode = remember { Identity.get(ctx).body }
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(0) }   // 0 all, 1 unread, 2 archived
    LaunchedEffect(Unit) { Repo.ensureSelf(ctx); Repo.ensureBot(ctx) }
    val today = remember {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }
    val rows = remember(contacts, lastMsgs, unread, query, mode, tick) {
        contacts.filter { c ->
            val nm = Local.nick(ctx, c.friendCode, c.nickname)
            val last = lastMsgs.firstOrNull { it.friendCode == c.friendCode }
            val n = unread.firstOrNull { it.friendCode == c.friendCode }?.n ?: 0
            (when (mode) {
                1 -> n > 0 && !Local.archived(ctx, c.friendCode)
                2 -> Local.archived(ctx, c.friendCode)
                else -> !Local.archived(ctx, c.friendCode)
            }) &&
                (query.isBlank() || nm.contains(query, true) || (last != null && previewOf(last.bodyText).contains(query, true)))
        }.sortedWith(
            compareByDescending<ContactEntity> { Local.pinned(ctx, it.friendCode) }
                .thenByDescending { c -> lastMsgs.firstOrNull { it.friendCode == c.friendCode }?.senderWallTime ?: 0L }
        )
    }

    NsoWindow("JINE - Messages", Modifier.fillMaxSize().padding(8.dp), fillHeight = true) {
        Row(Modifier.fillMaxWidth().background(Nso.Header).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("* ${online.size} nearby", color = Nso.Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
            NsoButton(listOf("All", "Unread", "Archived")[mode]) { mode = (mode + 1) % 3 }
            if (unread.any { it.n > 0 }) {
                Spacer(Modifier.width(6.dp))
                NsoButton("Read all") { scope.launch { rows.forEach { Repo.markRead(db, it.friendCode) } } }
            }
        }
        TextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).border(2.dp, Nso.Border),
            placeholder = { Text("search chats", color = Nso.Ink.copy(alpha = 0.5f)) },
            singleLine = true, shape = RectangleShape,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedTextColor = Nso.Ink, unfocusedTextColor = Nso.Ink, cursorColor = Nso.TitleBar,
            ),
        )
        val active = rows.filter { it.friendCode in online || pres[Bus.keyOf(it.friendCode)] == true }
        if (active.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                active.forEach { c ->
                    Column(Modifier.clickable { onOpen(c) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(Local.nick(ctx, c.friendCode, c.nickname), 52.dp, ring = true)
                        Text(Local.nick(ctx, c.friendCode, c.nickname).take(9), color = Nso.Ink, fontSize = 11.sp)
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            Text("No chats here. Pair a friend in Add friends.", color = Nso.Ink, modifier = Modifier.padding(20.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(rows, key = { it.friendCode }) { c ->
                val isSelf = c.friendCode == myCode
                val nm = Local.nick(ctx, c.friendCode, c.nickname)
                val pinned = isSelf || Local.pinned(ctx, c.friendCode)
                val n = unread.firstOrNull { it.friendCode == c.friendCode }?.n ?: 0
                val last = lastMsgs.firstOrNull { it.friendCode == c.friendCode }
                val isTyping = c.friendCode in typing
                val draft = Local.drafts[c.friendCode]?.takeIf { it.isNotBlank() }
                val preview = when {
                    isTyping -> "typing..."
                    draft != null -> "Draft: $draft"
                    last != null -> (if (last.isOutgoing) "You: " else "") + previewOf(last.bodyText)
                    isSelf -> "Notes to yourself"
                    else -> "Say hi!"
                }
                Column {
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(c) }.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(nm, 46.dp, ring = n > 0)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                (if (pinned) "[pin] " else "") + nm +
                                    (if (StreakMath.alive(c, today)) "  \uD83D\uDD25${c.streakCount}" else "") +
                                    (if (Local.blocked(ctx, c.friendCode)) "  [blocked]" else ""),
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
                            Text(last?.let { ago(it.senderWallTime) } ?: "", color = Nso.Ink.copy(alpha = 0.6f), fontSize = 11.sp)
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
    val haptic = LocalHapticFeedback.current
    val db = remember { AppDb.get(ctx) }
    val msgs by remember(c.friendCode) { db.messages().forContact(c.friendCode) }.collectAsState(emptyList())
    val live by remember(c.friendCode) { db.contacts().observe(c.friendCode) }.collectAsState(c)
    val online by Bus.online.collectAsState()
    val peers by Bus.peers.collectAsState()
    val typing by Bus.typing.collectAsState()
    val pres by Bus.presence.collectAsState()
    val fg by Bus.foreground.collectAsState()
    val tick by Bus.tick.collectAsState()
    val notes by Bus.mailNote.collectAsState()
    val contact = live ?: c
    val isSelf = remember(c.friendCode) { Identity.get(ctx).body == c.friendCode }
    val name = remember(tick, contact.nickname) { Local.nick(ctx, c.friendCode, contact.nickname) }
    val pinned = remember(tick) { Local.pinned(ctx, c.friendCode) }
    val archived = remember(tick) { Local.archived(ctx, c.friendCode) }
    val muted = remember(tick) { Local.muted(ctx, c.friendCode) }
    val blocked = remember(tick) { Local.blocked(ctx, c.friendCode) }
    val wallColor = remember(tick) { Local.wallColor(ctx, c.friendCode)?.let { Color(it) } }
    val wallImg = remember(tick) { Local.wallImage(ctx, c.friendCode)?.let { f -> BitmapFactory.decodeFile(f.path)?.asImageBitmap() } }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dayFmt = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    var text by remember(c.friendCode) { mutableStateOf(Local.drafts[c.friendCode] ?: "") }
    val latestText by rememberUpdatedState(text)
    var picking by remember { mutableStateOf<MessageEntity?>(null) }
    var replyTo by remember { mutableStateOf<MessageEntity?>(null) }
    var editing by remember { mutableStateOf<MessageEntity?>(null) }
    var forwarding by remember { mutableStateOf<MessageEntity?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showSafety by remember { mutableStateOf(false) }
    var showWall by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var armedRemove by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var dots by remember { mutableIntStateOf(0) }
    val isTyping = c.friendCode in typing
    val today = remember(msgs.size) {
        val t = ClockGuard.check(ctx).trustedWall
        StreakMath.dayOf(t, StreakMath.tzOffset(t))
    }
    val shown = if (query.isBlank()) msgs else msgs.filter { previewOf(it.bodyText).contains(query, ignoreCase = true) }
    val cm = remember { ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }

    val photoPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b64 = withContext(Dispatchers.IO) { encodePhoto(ctx, uri) }
            if (b64 != null) Repo.send(ctx, c.friendCode, "img:$b64") else Bus.log("photo too large or unreadable")
        }
    }

    val wallPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            withContext(Dispatchers.IO) { saveChatWallpaper(ctx, uri, c.friendCode) }
            Local.setWallImage(ctx, c.friendCode)
        }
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

    fun chatText() = msgs.joinToString("\n") {
        "${stamp(it.senderWallTime)} ${if (it.isOutgoing) "me" else name}: ${previewOf(it.bodyText)}"
    }

    fun doSend() {
        val t = text.trim()
        if (t.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        text = ""
        val ed = editing
        val rp = replyTo
        editing = null; replyTo = null
        scope.launch {
            if (ed != null) {
                val old = ed.bodyText
                val prefix = if (old.startsWith("re:") && old.indexOf('\u0001') > 3) old.substring(0, old.indexOf('\u0001') + 1) else ""
                db.messages().setBody(ed.messageId, prefix + t)
                Bus.engine?.sendControl(c.friendCode, 4, ed.messageId, prefix + t)
            } else {
                Repo.send(ctx, c.friendCode, if (rp != null) "re:${rp.messageId}\u0001$t" else t)
            }
        }
    }

    LaunchedEffect(isTyping) { while (isTyping) { delay(400); dots = (dots + 1) % 4 } }
    DisposableEffect(c.friendCode) {
        Bus.openChat.value = c.friendCode
        onDispose { Bus.openChat.value = null; Local.drafts[c.friendCode] = latestText }
    }
    LaunchedEffect(msgs.size, fg) { if (fg) Repo.markRead(db, c.friendCode) }
    val listState = rememberLazyListState()
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) listState.animateScrollToItem(0) }

    val status = when {
        blocked -> "Blocked - their messages are ignored"
        c.friendCode == Repo.BOT_CODE -> "Demo friend - replies automatically"
        isSelf -> "Saved messages - only you"
        isTyping -> "typing" + ".".repeat(dots)
        c.friendCode in online -> "Active now - encrypted"
        pres[Bus.keyOf(c.friendCode)] == true -> "Active now"
        peers.isNotEmpty() -> "Device nearby - verifying..."
        else -> "Friend offline - messages send when they're back"
    }
    val waiting = msgs.count { it.isOutgoing && it.deliveryState == 0 }
    val lastOut = msgs.indexOfLast { it.isOutgoing }

    if (showSafety) {
        val mine = Identity.get(ctx).publicKey
        val theirs = runCatching { android.util.Base64.decode(contact.publicKeyBase64, android.util.Base64.NO_WRAP) }.getOrNull()
        val fb = Bus.mailbox?.friendBuilds?.get(c.friendCode)
        AlertDialog(
            onDismissRequest = { showSafety = false },
            title = { Text("Safety number") },
            text = {
                Text(
                    if (theirs == null || theirs.size != 32) "No key stored for this chat."
                    else safetyNumber(mine, theirs) +
                        "\n\nYour friend's phone must show exactly the same numbers. Compare them in person or on a call." +
                        "\n\nFriend's app build: ${fb ?: "unknown"} (yours: ${com.offlinemsg.BuildConfig.VERSION_CODE})"
                )
            },
            confirmButton = { TextButton({ showSafety = false }) { Text("Close") } },
        )
    }
    if (renaming) {
        var nv by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Nickname (only you see it)") },
            text = { TextField(nv, { nv = it }, singleLine = true) },
            confirmButton = { TextButton({ Local.setNick(ctx, c.friendCode, nv); renaming = false }) { Text("Save") } },
            dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } },
        )
    }
    forwarding?.let { fm ->
        val others by remember { db.contacts().all() }.collectAsState(emptyList())
        AlertDialog(
            onDismissRequest = { forwarding = null },
            title = { Text("Forward to") },
            text = {
                Column {
                    others.filter { it.friendCode != c.friendCode }.forEach { o ->
                        Text(Local.nick(ctx, o.friendCode, o.nickname),
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch { Repo.send(ctx, o.friendCode, splitReply(fm.bodyText).second) }
                                forwarding = null
                            }.padding(vertical = 10.dp))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ forwarding = null }) { Text("Cancel") } },
        )
    }

    Column(Modifier.fillMaxSize().padding(8.dp).imePadding()) {
        NsoWindow(name, Modifier.weight(1f).fillMaxWidth(), body = wallColor ?: Nso.ChatPink, fillHeight = true) {
            Row(Modifier.fillMaxWidth().background(Nso.Header).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NsoButton("< Back", onClick = onBack)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(status, color = Nso.Ink, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (waiting > 0) {
                        val why = if (c.friendCode in online) "connecting..." else (notes[c.friendCode] ?: "waiting for your friend or the mailbox")
                        Text("$waiting waiting: $why", color = Nso.Ink.copy(alpha = 0.85f), fontSize = 10.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (StreakMath.alive(contact, today)) {
                    Text("\uD83D\uDD25 ${contact.streakCount}", color = Nso.Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Spacer(Modifier.width(6.dp))
                }
                if (waiting > 0) {
                    NsoButton("Resend") { scope.launch { Bus.engine?.flush(c.friendCode) } }
                    Spacer(Modifier.width(4.dp))
                }
                NsoButton("...") { showMenu = !showMenu }
            }
            if (showMenu) {
                Row(
                    Modifier.fillMaxWidth().background(Nso.Header).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NsoButton("Search") { searching = !searching; if (!searching) query = "" }
                    NsoButton(if (pinned) "Unpin" else "Pin") { Local.setPinned(ctx, c.friendCode, !pinned) }
                    NsoButton(if (archived) "Unarchive" else "Archive") { Local.setArchived(ctx, c.friendCode, !archived) }
                    if (muted) {
                        NsoButton("Unmute") { Local.muteFor(ctx, c.friendCode, 0L) }
                    } else {
                        NsoButton("Mute 1h") { Local.muteFor(ctx, c.friendCode, 3_600_000L) }
                        NsoButton("Mute 8h") { Local.muteFor(ctx, c.friendCode, 8 * 3_600_000L) }
                        NsoButton("Mute") { Local.muteFor(ctx, c.friendCode, -1L) }
                    }
                    NsoButton("Rename") { renaming = true }
                    if (!isSelf && c.friendCode != Repo.BOT_CODE) NsoButton("Safety #") { showSafety = true }
                    NsoButton("Wallpaper") { showWall = !showWall }
                    if (!isSelf && c.friendCode != Repo.BOT_CODE) {
                        NsoButton(if (blocked) "Unblock" else "Block") { Local.setBlocked(ctx, c.friendCode, !blocked) }
                    }
                    NsoButton("Export") {
                        ctx.startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, chatText()), "Export chat"))
                    }
                    if (!isSelf) {
                        NsoButton(if (armedRemove) "Sure?" else "Remove") {
                            if (armedRemove) {
                                scope.launch { db.messages().deleteFor(c.friendCode); db.contacts().delete(c.friendCode) }
                                onBack()
                            } else armedRemove = true
                        }
                    }
                }
            }
            if (showWall) {
                Row(
                    Modifier.fillMaxWidth().background(Nso.Header).horizontalScroll(rememberScrollState()).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    NsoButton("Default") { Local.setWallColor(ctx, c.friendCode, null) }
                    listOf("#F09AEB", "#CCE2FF", "#C8F5D0", "#FFE9A8", "#D9C8F5", "#FFC1DE", "#2A2670").forEach { hx ->
                        Box(Modifier.size(30.dp).background(Color(android.graphics.Color.parseColor(hx))).border(2.dp, Nso.Border)
                            .clickable { Local.setWallColor(ctx, c.friendCode, hx) })
                    }
                    NsoButton("Photo") { wallPick.launch("image/*") }
                }
            }
            if (searching) {
                TextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(6.dp).border(2.dp, Nso.Border),
                    placeholder = { Text("search this chat", color = Nso.Ink.copy(alpha = 0.5f)) },
                    singleLine = true, shape = RectangleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        focusedTextColor = Nso.Ink, unfocusedTextColor = Nso.Ink, cursorColor = Nso.TitleBar,
                    ),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
            if (wallImg != null) Image(wallImg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            LazyColumn(
                Modifier.fillMaxSize(), state = listState, reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            ) {
                itemsIndexed(shown.asReversed(), key = { _, m -> m.messageId }) { i, m ->
                    val o = shown.lastIndex - i
                    val prev = shown.getOrNull(o - 1)
                    val next = shown.getOrNull(o + 1)
                    val sameAsPrev = prev != null && prev.isOutgoing == m.isOutgoing && m.senderWallTime - prev.senderWallTime <= 60_000
                    val sameAsNext = next != null && next.isOutgoing == m.isOutgoing && next.senderWallTime - m.senderWallTime <= 60_000
                    val showTime = prev == null || m.senderWallTime - prev.senderWallTime > 30 * 60_000
                    val quote = splitReply(m.bodyText).first?.let { id ->
                        msgs.firstOrNull { it.messageId == id }?.let { previewOf(it.bodyText) } ?: "(deleted message)"
                    }
                    val shape = RoundedCornerShape(10.dp)
                    val bubbleMod = Modifier.widthIn(max = 250.dp)
                        .background(if (m.isOutgoing) Nso.BubbleOut else Nso.BubbleIn, shape)
                        .pointerInput(m.messageId) {
                            detectTapGestures(onDoubleTap = { react(m, "\u2764\uFE0F") }, onLongPress = { picking = m })
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)

                    val jump: () -> Unit = {
                        splitReply(m.bodyText).first?.let { qid ->
                            val ix = shown.asReversed().indexOfFirst { it.messageId == qid }
                            if (ix >= 0) scope.launch { listState.animateScrollToItem(ix) }
                        }
                    }
                    Column(Modifier.fillMaxWidth().animateItem().padding(top = if (sameAsPrev) 3.dp else 10.dp)) {
                        if (showTime) {
                            Text(stamp(m.senderWallTime), color = Nso.Ink.copy(alpha = 0.7f), fontSize = 11.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                        }
                        if (m.isOutgoing) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
                                if (m.messageId == msgs.getOrNull(lastOut)?.messageId) {
                                    val label = when (m.deliveryState) {
                                        0 -> if (System.currentTimeMillis() - m.senderWallTime > 120_000) "! Not sent - tap Resend" else "... Sending"; 1 -> "\u2713 Sent"; 2 -> "\u2713\u2713 Delivered"; else -> "\u2713\u2713 Seen"
                                    }
                                    Text(label, color = Nso.Ink.copy(alpha = 0.75f), fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
                                }
                                MsgBody(m.bodyText, quote, Nso.BubbleOutInk, bubbleMod, onQuote = jump)
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                                if (!sameAsNext) Avatar(name, 28.dp) else Spacer(Modifier.width(28.dp))
                                Spacer(Modifier.width(6.dp))
                                MsgBody(m.bodyText, quote, Nso.Ink, bubbleMod, onQuote = jump)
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
                val mine = pm.isOutgoing
                val plain = !splitReply(pm.bodyText).second.let { it.startsWith("img:") || it.startsWith("sticker:") }
                val fresh = System.currentTimeMillis() - pm.senderWallTime < 15 * 60_000
                Row(
                    Modifier.fillMaxWidth().background(Nso.Header).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDC4D", "\uD83D\uDE2D", "\uD83D\uDD25", "\u2728").forEach { e ->
                        Text(e, fontSize = 22.sp,
                            modifier = Modifier.background(Nso.WinBody).border(2.dp, Nso.Border)
                                .clickable { react(pm, e); picking = null }.padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    NsoButton("Reply") { replyTo = pm; editing = null; picking = null }
                    NsoButton("Fwd") { forwarding = pm; picking = null }
                    if (plain) NsoButton("Copy") {
                        cm.setPrimaryClip(ClipData.newPlainText("message", splitReply(pm.bodyText).second)); picking = null
                    }
                    if (mine && plain && fresh) NsoButton("Edit") {
                        editing = pm; replyTo = null; text = splitReply(pm.bodyText).second; picking = null
                    }
                    if (mine) NsoButton("Unsend") {
                        val gone = pm; picking = null
                        scope.launch { db.messages().deleteOne(gone.messageId); Bus.engine?.sendControl(c.friendCode, 3, gone.messageId) }
                    }
                    NsoButton("Del") { val gone = pm; picking = null; scope.launch { db.messages().deleteOne(gone.messageId) } }
                    NsoButton("X") { picking = null }
                }
            }
            replyTo?.let { rp ->
                Row(Modifier.fillMaxWidth().background(Nso.WinBody).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("\u21A9 " + previewOf(rp.bodyText).take(50), color = Nso.Ink, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    NsoButton("X") { replyTo = null }
                }
            }
            editing?.let {
                Row(Modifier.fillMaxWidth().background(Nso.WinBody).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Editing message", color = Nso.Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    NsoButton("X") { editing = null; text = "" }
                }
            }
            if (text.isEmpty() && editing == null) {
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
                        .clickable(enabled = ready) { doSend() }.padding(horizontal = 12.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (editing != null) "SAVE" else "SEND", color = Nso.BubbleOutInk, fontSize = 13.sp) }
            }
        }
    }
}


/** Saves a chat wallpaper photo (shrunk to about 1280 px) as wall_<friendCode>.jpg. */
fun saveChatWallpaper(ctx: Context, uri: Uri, code: String) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var s = 1
    while (bounds.outWidth / s > 1280 || bounds.outHeight / s > 1280) s *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
    } ?: return
    java.io.File(ctx.filesDir, "wall_$code.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
}
