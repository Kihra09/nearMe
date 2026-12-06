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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(checked, onChange)
        Spacer(Modifier.width(10.dp))
        Text(label)
    }
}

/** Tap the title to open or close the group. */
@Composable
private fun Section(title: String, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(startOpen) }
    Column(Modifier.fillMaxWidth()) {
        NsoButton((if (open) "v  " else ">  ") + title, Modifier.fillMaxWidth()) { open = !open }
        if (open) {
            Column(Modifier.padding(top = 8.dp, start = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sp = remember { ctx.getSharedPreferences("radio", Context.MODE_PRIVATE) }
    val id = remember { Identity.get(ctx) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.titleLarge)

        Section("Profile", startOpen = true) {
            var nick by remember { mutableStateOf(Prefs.nick(ctx)) }
            OutlinedTextField(
                nick, { nick = it; Prefs.setNick(ctx, it) },
                label = { Text("Nickname (shown to friends)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("My friend code: ${id.friendCode}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }

        Section("Notifications") {
            var notify by remember { mutableStateOf(sp.getBoolean("notify", true)) }
            var vibrate by remember { mutableStateOf(sp.getBoolean("vibrate", true)) }
            var dndOn by remember { mutableStateOf(sp.getBoolean("dnd", false)) }
            var hideOn by remember { mutableStateOf(sp.getBoolean("hide_preview", false)) }
            var headOn by remember { mutableStateOf(sp.getBoolean("chathead", false)) }
            SettingSwitch("Message notifications", notify) { notify = it; sp.edit().putBoolean("notify", it).apply() }
            SettingSwitch("Vibrate on new message", vibrate) { vibrate = it; sp.edit().putBoolean("vibrate", it).apply() }
            SettingSwitch("Do not disturb 22:00-07:00", dndOn) { dndOn = it; sp.edit().putBoolean("dnd", it).apply() }
            SettingSwitch("Hide message text in notifications", hideOn) { hideOn = it; sp.edit().putBoolean("hide_preview", it).apply() }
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
        }

        Section("Connection") {
            var autostart by remember { mutableStateOf(sp.getBoolean("autostart", true)) }
            var auto by remember { mutableStateOf(sp.getBoolean("autoAccept", false)) }
            var internet by remember { mutableStateOf(sp.getBoolean("internet", true)) }
            var relay by remember {
                mutableStateOf(sp.getString("relay", com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
                    ?: com.offlinemsg.transport.InternetTransport.DEFAULT_RELAY)
            }
            var mailOn by remember { mutableStateOf(sp.getBoolean("mailbox", true)) }
            var mailUrl by remember {
                mutableStateOf(sp.getString("mailbox_url", com.offlinemsg.core.Mailbox.DEFAULT_URL) ?: com.offlinemsg.core.Mailbox.DEFAULT_URL)
            }
            SettingSwitch("Start radio automatically when app opens", autostart) { autostart = it; sp.edit().putBoolean("autostart", it).apply() }
            SettingSwitch("Auto-accept nearby friend requests", auto) { auto = it; sp.edit().putBoolean("autoAccept", it).apply() }
            SettingSwitch("Also send over the internet", internet) { internet = it; sp.edit().putBoolean("internet", it).apply() }
            OutlinedTextField(
                relay, { relay = it; sp.edit().putString("relay", it.trim()).apply() },
                label = { Text("Relay server (MQTT)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            SettingSwitch("Use the mailbox (send while friends are offline)", mailOn) { mailOn = it; sp.edit().putBoolean("mailbox", it).apply() }
            OutlinedTextField(
                mailUrl, { mailUrl = it; sp.edit().putString("mailbox_url", it.trim()).apply() },
                label = { Text("Firebase database URL") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Text("Everything stays end-to-end encrypted. The relay and the mailbox are free public services with no uptime promise. Restart the app after changing these.",
                style = MaterialTheme.typography.bodySmall)
        }

        Section("Appearance") {
            var fs by remember { mutableStateOf(sp.getFloat("fontScale", 1f)) }
            Text("Text size ${(fs * 100).toInt()}% (restart the app to apply)")
            Slider(fs, { fs = it; sp.edit().putFloat("fontScale", it).apply() }, valueRange = 0.85f..1.4f)
        }

        Section("Data") {
            var armed by remember { mutableStateOf(false) }
            var msg by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ ThemeStore.update(ctx) { ThemeSettings() }; msg = "Theme reset" }) { Text("Reset theme") }
                OutlinedButton({
                    val go = armed
                    if (go) scope.launch { AppDb.get(ctx).messages().deleteAll() }
                    armed = !go
                    msg = if (go) "All chats deleted" else "Tap again to delete ALL chats"
                }) { Text(if (armed) "Tap again to confirm" else "Delete all chats") }
            }
            OutlinedButton({
                scope.launch {
                    val all = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val db = AppDb.get(ctx)
                        val names = db.contacts().all().first().associate { it.friendCode to com.offlinemsg.data.Local.nick(ctx, it.friendCode, it.nickname) }
                        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                        db.messages().everything().joinToString("\n") { m ->
                            "${fmt.format(java.util.Date(m.senderWallTime))} | ${names[m.friendCode] ?: m.friendCode} | ${if (m.isOutgoing) "me" else "them"}: ${previewOf(m.bodyText).take(300)}"
                        }
                    }
                    ctx.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, all), "Export all chats"))
                }
            }) { Text("Export all chats") }
            if (msg.isNotEmpty()) Text(msg, style = MaterialTheme.typography.bodySmall)
        }

        Section("About") {
            Text("nearMe ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            Text("Pixel font Basiic by cinni.net. Window style inspired by POLLYGRID (public domain) and Needy Streamer Overload.",
                style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(24.dp))
    }
}
