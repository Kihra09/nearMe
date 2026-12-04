package com.offlinemsg.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Taskbar window tabs (like the POLLYGRID taskbar): colour square + label, active tab is pressed-in. */
@Composable
private fun WinTab(label: String, color: Color, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.padding(end = 6.dp).background(if (active) Nso.WinBody else Nso.Header)
            .border(2.dp, Nso.Border).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(color).border(1.dp, Nso.Border))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Nso.Ink, fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
    }
}

/** Tabs: 0 Chats, 1 Add friends, 2 Radio, 3 Theme, 4 Settings. */
@Composable
fun Taskbar(tab: Int, unread: Int, onTab: (Int) -> Unit) {
    var clock by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    LaunchedEffect(Unit) { while (true) { clock = fmt.format(Date()); delay(20_000) } }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Nso.Shadow))
        Box(Modifier.fillMaxWidth().height(2.dp).background(Nso.Border))
        Row(
            Modifier.fillMaxWidth().background(Nso.Container).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                WinTab(if (unread > 0) "Chats +$unread" else "Chats", Nso.Pink, tab == 0) { onTab(0) }
                WinTab("Add friends", Nso.Sky, tab == 1) { onTab(1) }
                WinTab("Radio", Nso.Yellow, tab == 2) { onTab(2) }
                WinTab("Theme", Nso.Purple, tab == 3) { onTab(3) }
                WinTab("Settings", Nso.HotPink, tab == 4) { onTab(4) }
            }
            Box(Modifier.padding(start = 4.dp).background(Nso.Header).border(2.dp, Nso.Border).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(clock, color = Nso.Ink, fontSize = 12.sp)
            }
        }
    }
}
