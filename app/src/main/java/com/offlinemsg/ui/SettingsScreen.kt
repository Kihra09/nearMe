package com.offlinemsg.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.offlinemsg.BuildConfig
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb
import com.offlinemsg.data.Prefs
import com.offlinemsg.theme.ThemeSettings
import com.offlinemsg.theme.ThemeStore
import kotlinx.coroutines.launch

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked, onChange)
        Spacer(Modifier.width(10.dp))
        Text(label)
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sp = remember { ctx.getSharedPreferences("radio", Context.MODE_PRIVATE) }
    val id = remember { Identity.get(ctx) }
    var nick by remember { mutableStateOf(Prefs.nick(ctx)) }
    var notify by remember { mutableStateOf(sp.getBoolean("notify", true)) }
    var vibrate by remember { mutableStateOf(sp.getBoolean("vibrate", true)) }
    var autostart by remember { mutableStateOf(sp.getBoolean("autostart", true)) }
    var auto by remember { mutableStateOf(sp.getBoolean("autoAccept", false)) }
    var internet by remember { mutableStateOf(sp.getBoolean("internet", true)) }
    var relay by remember {
        mutableStateOf(sp.getString("relay", com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
            ?: com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
    }
    var armed by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.titleLarge)

        OutlinedTextField(
            nick, { nick = it; Prefs.setNick(ctx, it) },
            label = { Text("Nickname (shown to friends)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )

        Text("Messages", style = MaterialTheme.typography.titleSmall)
        SettingSwitch("Message notifications", notify) { notify = it; sp.edit().putBoolean("notify", it).apply() }
        SettingSwitch("Vibrate on new message", vibrate) { vibrate = it; sp.edit().putBoolean("vibrate", it).apply() }

        Text("Radio", style = MaterialTheme.typography.titleSmall)
        SettingSwitch("Start radio automatically when app opens", autostart) {
            autostart = it; sp.edit().putBoolean("autostart", it).apply()
        }
        SettingSwitch("Auto-accept nearby friend requests", auto) {
            auto = it; sp.edit().putBoolean("autoAccept", it).apply()
        }

        Text("Internet relay (works when Bluetooth / Wi-Fi Direct fails)", style = MaterialTheme.typography.titleSmall)
        SettingSwitch("Also send over the internet", internet) { internet = it; sp.edit().putBoolean("internet", it).apply() }
        OutlinedTextField(
            relay, { relay = it; sp.edit().putString("relay", it.trim()).apply() },
            label = { Text("Relay server (MQTT)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Text("Messages stay end-to-end encrypted and signed; the relay only sees scrambled bytes and a routing tag. It is a free public server with no uptime promise. Stop and Start the radio after changing.",
            style = MaterialTheme.typography.bodySmall)

        Text("Mailbox (send while friends are offline)", style = MaterialTheme.typography.titleSmall)
        var mailOn by remember { mutableStateOf(sp.getBoolean("mailbox", true)) }
        SettingSwitch("Use the mailbox", mailOn) { mailOn = it; sp.edit().putBoolean("mailbox", it).apply() }
        var mailUrl by remember {
            mutableStateOf(sp.getString("mailbox_url", com.offlinemsg.core.Mailbox.DEFAULT_URL) ?: com.offlinemsg.core.Mailbox.DEFAULT_URL)
        }
        OutlinedTextField(
            mailUrl, { mailUrl = it; sp.edit().putString("mailbox_url", it.trim()).apply() },
            label = { Text("Firebase database URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Text("Encrypted messages wait here until your friend opens the app (free Firebase plan). Restart the app after changing.",
            style = MaterialTheme.typography.bodySmall)
        var headOn by remember { mutableStateOf(sp.getBoolean("chathead", false)) }
        SettingSwitch("Chat head bubble (needs 'display over other apps')", headOn) {
            headOn = it; sp.edit().putBoolean("chathead", it).apply()
            if (it) {
                if (android.provider.Settings.canDrawOverlays(ctx)) com.offlinemsg.ChatHeadService.start(ctx)
                else {
                    headOn = false; sp.edit().putBoolean("chathead", false).apply()
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:${ctx.packageName}")))
                }
            } else com.offlinemsg.ChatHeadService.stop(ctx)
        }

        Text("Data", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ ThemeStore.update(ctx) { ThemeSettings() }; msg = "Theme reset" }) { Text("Reset theme") }
            OutlinedButton({
                val go = armed
                if (go) scope.launch { AppDb.get(ctx).messages().deleteAll() }
                armed = !go
                msg = if (go) "All chats deleted" else "Tap again to delete ALL chats"
            }) { Text(if (armed) "Tap again to confirm" else "Delete all chats") }
        }
        if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)

        Text("About", style = MaterialTheme.typography.titleSmall)
        Text("nearMe ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
        Text("My friend code: ${id.friendCode}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Text("Pixel font Basiic by cinni.net. Window style inspired by POLLYGRID (public domain) and Needy Streamer Overload.", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}
