package com.offlinemsg

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.offlinemsg.core.SelfTest
import com.offlinemsg.data.AppDb
import com.offlinemsg.theme.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeStore.init(applicationContext)
        // remember the last crash so it shows in the log after restart
        val cp = getSharedPreferences("radio", MODE_PRIVATE)
        cp.getString("lastCrash", null)?.let { Bus.log("last crash: $it"); cp.edit().remove("lastCrash").apply() }
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, ex ->
            cp.edit().putString("lastCrash", "${ex.javaClass.simpleName}: ${ex.message} @ ${ex.stackTrace.firstOrNull()}").commit()
            prevHandler?.uncaughtException(th, ex)
        }
        val fontScale = cp.getFloat("fontScale", 1f)
        // Internet connects as soon as the app opens (Wi-Fi or mobile data, no radio permissions needed).
        if (!Bus.running.value) startSvc(this)
        setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fontScale)
            ) { com.offlinemsg.ui.NsoTheme { Root() } }
        }
    }

    override fun onStart() { super.onStart(); Bus.foreground.value = true }
    override fun onStop() { Bus.foreground.value = false; super.onStop() }
}

internal fun startSvc(ctx: Context, restart: Boolean = false) =
    ContextCompat.startForegroundService(
        ctx, MessengerService.intent(ctx).putExtra(MessengerService.EXTRA_RESTART, restart)
    )

@Composable
private fun Root() {
    var tab by remember { mutableIntStateOf(0) }
    val rctx = LocalContext.current
    val unreadRows by remember { AppDb.get(rctx).messages().unreadCounts() }.collectAsState(emptyList())
    val unreadTotal = unreadRows.sumOf { it.n }
    val obSp = remember { rctx.getSharedPreferences("radio", Context.MODE_PRIVATE) }
    var showWelcome by remember { mutableStateOf(!obSp.getBoolean("onboarded", false)) }
    if (showWelcome) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Welcome to nearMe") },
            text = {
                Text("1. Add friends: scan or paste each other's code (do it on both phones).\n" +
                    "2. Chats: messages go over the internet, or over Radio when it is on.\n" +
                    "3. If a friend is offline, your message waits in the mailbox until they open the app.")
            },
            confirmButton = {
                TextButton({ obSp.edit().putBoolean("onboarded", true).apply(); showWelcome = false }) { Text("Got it") }
            },
        )
    }
    Box(Modifier.fillMaxSize()) {
        com.offlinemsg.ui.PatternBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()
                .then(if (tab == 0) Modifier else Modifier.padding(horizontal = 12.dp, vertical = 6.dp))) {
                when (tab) {
                    0 -> com.offlinemsg.ui.MessagesTab()
                    1 -> com.offlinemsg.ui.PairingScreen { Bus.pendingOpen.value = it.friendCode; tab = 0 }
                    2 -> RadioScreen()
                    3 -> com.offlinemsg.ui.ThemeScreen()
                    else -> com.offlinemsg.ui.SettingsScreen()
                }
            }
            com.offlinemsg.ui.Taskbar(tab, unreadTotal) { tab = it }
        }
    }
}

@Composable
private fun RadioScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines by Bus.lines.collectAsState()
    val peers by Bus.peers.collectAsState()
    val online by Bus.online.collectAsState()
    val running by Bus.running.collectAsState()
    val sp = remember { ctx.getSharedPreferences("radio", Context.MODE_PRIVATE) }
    var radioOn by remember { mutableStateOf(sp.getBoolean("radioOn", false)) }
    var auto by remember { mutableStateOf(sp.getBoolean("autoAccept", false)) }

    fun setRadio(on: Boolean) {
        sp.edit().putBoolean("radioOn", on).apply()
        radioOn = on
        startSvc(ctx, restart = true)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) setRadio(true)
        else Bus.log("radio needs: " + r.filterValues { !it }.keys.joinToString { it.substringAfterLast('.') })
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Internet ${if (running) "ON" else "OFF"} · radio ${if (radioOn) "ON" else "OFF"} · peers ${peers.size} · friends ${online.size}",
            style = MaterialTheme.typography.titleSmall,
        )
        com.offlinemsg.ui.TaskManagerWindow()
        lines.take(2).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(radioOn, { on ->
                if (!on) setRadio(false)
                else {
                    val m = Perms.missing(ctx)
                    if (m.isEmpty()) setRadio(true) else permLauncher.launch(m)
                }
            })
            Spacer(Modifier.width(10.dp))
            Text("Radio (nearby, no internet needed)")
        }
        Text(
            "Internet connects automatically on Wi-Fi or mobile data. The radio is optional: it needs Bluetooth, Wi-Fi and Location on.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (radioOn) RadioCheck()
        var adv by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { adv = !adv }) { Text(if (adv) "Hide advanced tools" else "Advanced tools") }
        if (adv) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(auto, { auto = it; sp.edit().putBoolean("autoAccept", it).apply() })
            Spacer(Modifier.width(10.dp))
            Text("Auto-accept friend requests (testing)")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { Bus.internet?.selfTest() ?: Bus.log("internet: not connected") }) { Text("Test internet") }
            OutlinedButton(onClick = { ctx.startService(MessengerService.intent(ctx, MessengerService.ACTION_PING)) }) { Text("Ping") }
        }
        OutlinedButton(onClick = { scope.launch(Dispatchers.IO) { Bus.log(Bus.mailbox?.test() ?: "mailbox: off or not started") } }) { Text("Test mailbox") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch(Dispatchers.IO) { SelfTest.run(ctx).forEach { Bus.log(it) } }
            }) { Text("Self-test") }
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("log", Bus.lines.value.reversed().joinToString("\n")))
                Bus.log("log copied")
            }) { Text("Copy log") }
            OutlinedButton(onClick = {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, Bus.lines.value.reversed().joinToString("\n"))
                ctx.startActivity(Intent.createChooser(i, "Share log"))
            }) { Text("Share log") }
        }
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }) { Text("Battery: allow background") }
        Text("Log", style = MaterialTheme.typography.titleSmall)
        lines.take(60).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RadioRow(name: String, on: Boolean?, action: String) {
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${if (on == true) "●" else "○"} $name ${when (on) { true -> "ON"; false -> "OFF"; null -> "?" }}",
            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
        )
        if (on != true) TextButton({ ctx.startActivity(Intent(action)) }) { Text("Turn on") }
    }
}

/** Radio prerequisites. Error 8007 = one of these is off. */
@Composable
private fun RadioCheck() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); tick++ } }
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
