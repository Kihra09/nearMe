package com.offlinemsg.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun TaskBtn(label: String, pressed: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.padding(end = 6.dp).background(if (pressed) Nso.WinBody else Nso.Header)
            .border(2.dp, Nso.Border).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    ) { Text(label, color = Nso.Ink, fontSize = 13.sp) }
}

/** POLLYGRID-style taskbar: START menu, open "windows", clock. tabs: 0 Radio, 1 Chats, 2 Friends, 3 Theme, 4 Settings */
@Composable
fun Taskbar(tab: Int, unread: Int, onTab: (Int) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    LaunchedEffect(Unit) { while (true) { clock = fmt.format(Date()); delay(20_000) } }
    val names = listOf("Radio", "Chats", "Friends", "Theme", "Settings")

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(4.dp).background(Nso.Shadow))
        Box(Modifier.fillMaxWidth().height(2.dp).background(Nso.Border))
        Row(
            Modifier.fillMaxWidth().background(Nso.Container).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TaskBtn("* START", menu) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    listOf(0, 3, 4).forEach { i ->
                        DropdownMenuItem(text = { Text(names[i]) }, onClick = { onTab(i); menu = false })
                    }
                }
            }
            TaskBtn(if (unread > 0) "Chats +$unread" else "Chats", tab == 1) { onTab(1) }
            TaskBtn("Friends", tab == 2) { onTab(2) }
            if (tab == 0 || tab == 3 || tab == 4) TaskBtn(names[tab], true) { }
            Spacer(Modifier.weight(1f))
            Box(Modifier.background(Nso.Header).border(2.dp, Nso.Border).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(clock, color = Nso.Ink, fontSize = 12.sp)
            }
        }
    }
}
