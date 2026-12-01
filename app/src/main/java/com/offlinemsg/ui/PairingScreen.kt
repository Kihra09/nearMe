package com.offlinemsg.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    val dao = remember { AppDb.get(ctx).contacts() }
    val contacts by remember { dao.all() }.collectAsState(emptyList())
    val online by Bus.online.collectAsState()
    var nick by remember { mutableStateOf(Prefs.nick(ctx)) }
    var msg by remember { mutableStateOf("") }
    val qr = remember(nick) { Pairing.qr(Pairing.payload(id.publicKey, nick)) }
    val cm = remember { ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }

    fun add(raw: String?) {
        val parsed = raw?.let(Pairing::parse)
        when {
            parsed == null -> msg = "Not a messenger code"
            parsed.first.contentEquals(id.publicKey) -> msg = "That's your own code"
            else -> scope.launch {
                val (pub, name) = parsed
                // code is derived from the key, so key and code always match
                dao.upsert(ContactEntity(FriendCode.body(pub), Base64.encodeToString(pub, Base64.NO_WRAP), name))
                msg = "Added $name"
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            // Clipboard pairing: works between Msgr A/B on one phone, or via any messenger app.
            OutlinedButton({
                cm.setPrimaryClip(ClipData.newPlainText("msgr", Pairing.payload(id.publicKey, nick)))
                msg = "Copied your pairing text"
            }) { Text("Copy mine") }
            OutlinedButton({ add(cm.primaryClip?.getItemAt(0)?.text?.toString()) }) { Text("Paste") }
        }
        if (msg.isNotEmpty()) Text(msg)

        Text("Contacts (${contacts.size}) – tap to chat", style = MaterialTheme.typography.labelMedium)
        LazyColumn(Modifier.weight(1f)) {
            items(contacts, key = { it.friendCode }) {
                Text("${if (it.friendCode in online) "● " else "○ "}${it.nickname}  ${FriendCode.format(it.friendCode)}",
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().clickable { onOpen(it) }.padding(vertical = 8.dp))
            }
        }
    }
}
