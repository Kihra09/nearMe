package com.offlinemsg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.offlinemsg.Bus
import com.offlinemsg.crypto.FriendCode
import com.offlinemsg.crypto.Identity
import com.offlinemsg.crypto.Pairing
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.ContactEntity
import com.offlinemsg.data.Prefs
import kotlinx.coroutines.launch

@Composable
fun PairingScreen(onOpen: (ContactEntity) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = remember { Identity.get(ctx) }
    val db = remember { AppDb.get(ctx) }
    val dao = remember { db.contacts() }
    val contacts by remember { dao.all() }.collectAsState(emptyList())
    val unread by remember { db.messages().unreadCounts() }.collectAsState(emptyList())
    val lastMsgs by remember { db.messages().lastMessages() }.collectAsState(emptyList())
    val online by Bus.online.collectAsState()
    val requests by Bus.requests.collectAsState()
    var nick by remember { mutableStateOf(Prefs.nick(ctx)) }
    var msg by remember { mutableStateOf("") }
    val qr = remember(nick) { Pairing.qr(Pairing.payload(id.publicKey, nick)) }
    val cm = remember { ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }

    suspend fun ensureSelf() {
        if (dao.get(id.body) == null)
            dao.upsert(ContactEntity(id.body, Base64.encodeToString(id.publicKey, Base64.NO_WRAP), "Saved messages"))
    }
    LaunchedEffect(Unit) { ensureSelf() }

    fun add(raw: String?) {
        val parsed = raw?.let(Pairing::parse)
        when {
            parsed == null -> msg = "Not a messenger code"
            parsed.first.contentEquals(id.publicKey) -> scope.launch { ensureSelf(); msg = "Saved messages is ready - tap it below" }
            else -> scope.launch {
                val (pub, name) = parsed
                // code is derived from the key, so key and code always match
                dao.upsert(ContactEntity(FriendCode.body(pub), Base64.encodeToString(pub, Base64.NO_WRAP), name))
                msg = "Added $name"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(nick, { nick = it; Prefs.setNick(ctx, it) },
            label = { Text("Nickname") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("Your friend code", style = MaterialTheme.typography.labelMedium)
        Text(id.friendCode, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
        Image(qr.asImageBitmap(), "My QR", Modifier.size(200.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({
                val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                GmsBarcodeScanning.getClient(ctx, opts).startScan()
                    .addOnSuccessListener { add(it.rawValue) }
                    .addOnFailureListener { msg = "Scan failed: ${it.message}" }
            }) { Text("Scan") }
            OutlinedButton({
                cm.setPrimaryClip(ClipData.newPlainText("msgr", Pairing.payload(id.publicKey, nick)))
                msg = "Copied your pairing text"
            }) { Text("Copy mine") }
            OutlinedButton({ add(cm.primaryClip?.getItemAt(0)?.text?.toString()) }) { Text("Paste") }
        }
        if (msg.isNotEmpty()) Text(msg)

        if (requests.isNotEmpty()) {
            Text("Friend requests (identity verified)", style = MaterialTheme.typography.labelMedium)
            requests.forEach { (code, nm) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(nm)
                        Text(FriendCode.format(code), fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton({ scope.launch { Bus.engine?.acceptRequest(code) } }) { Text("Accept") }
                    TextButton({ Bus.engine?.ignoreRequest(code) }) { Text("Ignore") }
                }
            }
        }

        Text("Contacts (${contacts.size}) – tap to chat, ✕ to remove", style = MaterialTheme.typography.labelMedium)
        contacts.sortedBy { if (it.friendCode == id.body) 0 else 1 }.forEach { c ->
            val isSelf = c.friendCode == id.body
            val n = unread.firstOrNull { it.friendCode == c.friendCode }?.n ?: 0
            val preview = lastMsgs.firstOrNull { it.friendCode == c.friendCode }
                ?.let { m -> (if (m.isOutgoing) "You: " else "") + m.bodyText.take(40) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { onOpen(c) }.padding(vertical = 6.dp)) {
                    Text(
                        "${if (isSelf) "📌 " else if (c.friendCode in online) "● " else "○ "}${c.nickname}${if (n > 0) "  ✉$n" else ""}" +
                            (if (isSelf) "" else "  ${FriendCode.format(c.friendCode)}"),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    )
                    if (preview != null) Text(preview, style = MaterialTheme.typography.labelSmall)
                }
                if (!isSelf) {
                    TextButton({ scope.launch { db.messages().deleteFor(c.friendCode); dao.delete(c.friendCode) } }) { Text("✕") }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
