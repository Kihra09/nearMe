package com.offlinemsg

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.offlinemsg.theme.ThemeStore.init(applicationContext)
        setContent { MaterialTheme { Root() } }
    }

    override fun onStart() { super.onStart(); Bus.foreground.value = true }
    override fun onStop() { Bus.foreground.value = false; super.onStop() }
}

private fun startSvc(ctx: Context, loopback: Boolean) =
    ContextCompat.startForegroundService(
        ctx, MessengerService.intent(ctx).putExtra(MessengerService.EXTRA_LOOPBACK, loopback)
    )

@Composable
private fun RadioScreen() {
    val ctx = LocalContext.current
    val lines by Bus.lines.collectAsState()
    val running by Bus.running.collectAsState()
    val peers by Bus.peers.collectAsState()
    val online by Bus.online.collectAsState()
    val scope = rememberCoroutineScope()
    val sp = remember { ctx.getSharedPreferences("radio", Context.MODE_PRIVATE) }
    var loopback by remember { mutableStateOf(sp.getBoolean("loopback", false)) }
    // restart the radio automatically if it was on last time
    LaunchedEffect(Unit) {
        if (sp.getBoolean("wasOn", false) && !Bus.running.value && Perms.missing(ctx).isEmpty()) startSvc(ctx, loopback)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { r ->
        if (r.values.all { it }) startSvc(ctx, loopback)
        else Bus.log("denied: " + r.filterValues { !it }.keys.joinToString { it.substringAfterLast('.') })
    }

    Column(Modifier.fillMaxSize().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${ctx.getString(R.string.app_name)} · ${if (running) "ON" else "OFF"} · peers: ${peers.size} · friends: ${online.size}",
            style = MaterialTheme.typography.titleMedium)

        Text("Same phone? Install nearMe + nearMe A, tap Start in both. They find each other automatically (loopback is built in). Two phones: just Start.", style = MaterialTheme.typography.bodySmall)
        var auto by remember { mutableStateOf(sp.getBoolean("autoAccept", false)) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(auto, { auto = it; sp.edit().putBoolean("autoAccept", it).apply() })
            Spacer(Modifier.width(8.dp)); Text("Auto-accept nearby friend requests (testing)")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                sp.edit().putBoolean("wasOn", true).apply()
                val m = Perms.missing(ctx)
                if (m.isEmpty()) startSvc(ctx, loopback) else permLauncher.launch(m)
            }, enabled = !running) { Text("Start") }
            Button(onClick = { sp.edit().putBoolean("wasOn", false).apply(); ctx.startService(MessengerService.intent(ctx, MessengerService.ACTION_STOP)) },
                enabled = running) { Text("Stop") }
            Button(onClick = { ctx.startService(MessengerService.intent(ctx, MessengerService.ACTION_PING)) },
                enabled = peers.isNotEmpty()) { Text("Ping") }
        }

        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }) { Text("Battery: allow background") }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    com.offlinemsg.core.SelfTest.run(ctx).forEach { Bus.log(it) }
                }
            }) { Text("Self-test") }
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("log", Bus.lines.value.reversed().joinToString("\n")))
                Bus.log("log copied to clipboard")
            }) { Text("Copy log") }
        }

        LazyColumn(Modifier.weight(1f)) { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
    }
}

@Composable
private fun Root() {
    var tab by remember { mutableIntStateOf(0) }
    val rctx = LocalContext.current
    val unreadRows by remember { com.offlinemsg.data.AppDb.get(rctx).messages().unreadCounts() }.collectAsState(emptyList())
    val unreadTotal = unreadRows.sumOf { it.n }
    var chat by remember { mutableStateOf<com.offlinemsg.data.ContactEntity?>(null) }
    androidx.activity.compose.BackHandler(enabled = chat != null) { chat = null }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        val c = chat
        if (c != null) {
            com.offlinemsg.ui.ChatScreen(c) { chat = null }
        } else {
            Row(Modifier.padding(horizontal = 8.dp)) {
                listOf("Radio", "Pairing", "Theme").forEachIndexed { i, s ->
                    val label = if (i == 1 && unreadTotal > 0) "$s ✉$unreadTotal" else s
                    TextButton({ tab = i }) { Text(if (tab == i) "● $label" else label) }
                }
            }
            Box(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                when (tab) {
                    0 -> RadioScreen()
                    1 -> com.offlinemsg.ui.PairingScreen { chat = it }
                    else -> com.offlinemsg.ui.ThemeScreen()
                }
            }
        }
    }
}
