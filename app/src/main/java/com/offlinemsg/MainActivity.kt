package com.offlinemsg

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
        setContent { com.offlinemsg.ui.NsoTheme { Root() } }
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
        if (sp.getBoolean("wasOn", false) && sp.getBoolean("autostart", true) && !Bus.running.value && Perms.missing(ctx).isEmpty()) startSvc(ctx, loopback)
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { r ->
        if (r.values.all { it }) startSvc(ctx, loopback)
        else Bus.log("denied: " + r.filterValues { !it }.keys.joinToString { it.substringAfterLast('.') })
    }

    Column(Modifier.fillMaxSize().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${ctx.getString(R.string.app_name)} v${BuildConfig.VERSION_NAME} · ${if (running) "ON" else "OFF"} · peers: ${peers.size} · friends: ${online.size}",
            style = MaterialTheme.typography.titleMedium)

        com.offlinemsg.ui.TaskManagerWindow()
        RadioCheck()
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
            OutlinedButton(onClick = {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Bus.lines.value.reversed().joinToString("\n"))
                ctx.startActivity(Intent.createChooser(i, "Share log"))
            }) { Text("Share log") }
        }

        LazyColumn(Modifier.weight(1f)) { items(lines) { Text(it, style = MaterialTheme.typography.bodySmall) } }
    }
}

@Composable
private fun Root() {
    var tab by remember { mutableIntStateOf(if (Bus.running.value) 1 else 0) }
    val rctx = LocalContext.current
    val unreadRows by remember { com.offlinemsg.data.AppDb.get(rctx).messages().unreadCounts() }.collectAsState(emptyList())
    val unreadTotal = unreadRows.sumOf { it.n }
    var chat by remember { mutableStateOf<com.offlinemsg.data.ContactEntity?>(null) }
    androidx.activity.compose.BackHandler(enabled = chat != null) { chat = null }
    Box(Modifier.fillMaxSize()) {
        com.offlinemsg.ui.PatternBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val c = chat
                if (c != null) {
                    com.offlinemsg.ui.ChatScreen(c) { chat = null }
                } else {
                    Box(Modifier.fillMaxSize().then(if (tab == 1) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 6.dp))) {
                        when (tab) {
                            0 -> RadioScreen()
                            1 -> com.offlinemsg.ui.MessagesTab()
                            2 -> com.offlinemsg.ui.PairingScreen { chat = it }
                            3 -> com.offlinemsg.ui.ThemeScreen()
                            else -> com.offlinemsg.ui.SettingsScreen()
                        }
                    }
                }
            }
            com.offlinemsg.ui.Taskbar(tab, unreadTotal) { tab = it; chat = null }
        }
    }
}

@Composable
private fun RadioRow(name: String, on: Boolean?, action: String) {
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("${if (on == true) "●" else "○"} $name ${when (on) { true -> "ON"; false -> "OFF"; null -> "?" }}",
            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (on != true) TextButton({ ctx.startActivity(Intent(action)) }) { Text("Turn on") }
    }
}

/** Nearby needs Bluetooth + Wi-Fi + Location switched on (error 8007 = one of them is off). */
@Composable
private fun RadioCheck() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); tick++ } }
    val bt = remember(tick) {
        runCatching { ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled }.getOrNull()
    }
    val wifi = remember(tick) {
        runCatching { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager).isWifiEnabled }.getOrNull()
    }
    val loc = remember(tick) {
        runCatching { ctx.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }.getOrNull()
    }
    RadioRow("Bluetooth", bt, Settings.ACTION_BLUETOOTH_SETTINGS)
    RadioRow("Wi-Fi", wifi, Settings.ACTION_WIFI_SETTINGS)
    RadioRow("Location", loc, Settings.ACTION_LOCATION_SOURCE_SETTINGS)
}
