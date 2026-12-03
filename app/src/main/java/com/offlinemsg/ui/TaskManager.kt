package com.offlinemsg.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.offlinemsg.Bus
import com.offlinemsg.crypto.Identity
import com.offlinemsg.data.AppDb

/** "Task Manager" window with NSO-style stat bars, fed by real app data. */
@Composable
fun TaskManagerWindow() {
    val ctx = LocalContext.current
    val db = remember { AppDb.get(ctx) }
    val contacts by remember { db.contacts().all() }.collectAsState(emptyList())
    val total by remember { db.messages().countAll() }.collectAsState(0)
    val unread by remember { db.messages().unreadCounts() }.collectAsState(emptyList())
    val online by Bus.online.collectAsState()
    val me = remember { Identity.get(ctx).body }
    val friends = contacts.count { it.friendCode != me }
    val best = contacts.maxOfOrNull { it.streakCount } ?: 0
    val unreadN = unread.sumOf { it.n }
    NsoWindow("Task Manager", Modifier.fillMaxWidth(), body = Color.White) {
        Column(Modifier.padding(10.dp)) {
            StatBar("Friends online", "${online.size}/$friends", if (friends == 0) 0f else online.size / friends.toFloat())
            StatBar("Unread", "$unreadN", unreadN / 20f)
            StatBar("Messages", "$total", total / 200f)
            StatBar("Best streak", "$best", best / 30f)
        }
    }
}
